#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""RAG quantitative evaluation CLI (offline local proxy ablation + online locate/chat reuse).

Strict honesty contract:
- Offline mode runs zero network calls and reads zero credentials.
- Offline vector search uses a deterministic local TF-IDF (word + char 2/3-gram) cosine
  similarity proxy ("local-tfidf-ngram-proxy"), paired with a Chinese 2-gram + alphanumeric
  BM25 proxy ("chinese-bigram-proxy"). These DO NOT represent production DashScope
  text-embedding-v3 or SiliconFlow bge-reranker-v2-m3 scores.
- Production merge (`hybrid_merge_prod`) is kept strictly distinct from the candidate
  Reciprocal Rank Fusion experiment (`hybrid_rrf_k60`).
"""
import argparse
from collections import Counter, defaultdict
import json
import math
import os
from pathlib import Path
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_DATASET = ROOT / "src/test/resources/eval/retrieval-cases.json"
DEFAULT_BASE_URL = "http://127.0.0.1:8080"

PROD_SIMILARITY_THRESHOLD = 0.5
PROXY_FALLBACK_DISTANCE_THRESHOLD = 0.85
MAX_EXPANDED_CONTEXT_LENGTH = 1100
TREE_MIN_KEYWORD_LENGTH = 2
TREE_MAX_KEYWORDS = 5
TREE_MAX_NODES = 50
TREE_FALLBACK_ANCHOR_QUOTA = 1
MIN_CHAT_INTERVAL_SECONDS = 6.2

HEADING_RE = re.compile(r"^#{1,6}\s.*")
OUTLINE_HEADING_RE = re.compile(r"^ {0,3}(#{1,6})[ \t]+(.+?)\s*$")
FENCE_RE = re.compile(r"^ {0,3}([`~]{3,})(.*)$")
SENTENCE_END_RE = re.compile(r"[。！？!?；;]|\.(?=\s|$)")
CJK_RUN_RE = re.compile(r"[\u4e00-\u9fff]+")
ALNUM_TOKEN_RE = re.compile(r"[a-z0-9]+")

# Exact cue rules aligned with ChatServiceImpl.shouldRewriteQuery
MAX_REWRITE_QUESTION_LENGTH = 120
SHORT_FOLLOW_UP_LENGTH = 28
CHINESE_FOLLOW_UP_CUES = (
    "它", "他", "她", "这个", "那个", "这些", "那些", "上述", "上面", "前面",
    "刚才", "刚刚", "继续", "展开", "再说说", "第二个", "第一个", "前者", "后者",
    "区别", "对比", "为什么", "详细", "举个例子", "举例", "补充",
)
ENGLISH_FOLLOW_UP_RE = re.compile(
    r"\b(it|this|that|they|them|former|latter|above|more|further|elaborate|example)\b",
    re.IGNORECASE,
)


def strict_json_loads(text):
    """Parse JSON while rejecting duplicate keys anywhere in the object tree."""
    def unique_object(pairs):
        result = {}
        for key, value in pairs:
            if key in result:
                raise ValueError(f"Duplicate JSON key rejected: {key}")
            result[key] = value
        return result

    return json.loads(text, object_pairs_hook=unique_object)


def validate_base_url(base_url):
    """Validate online endpoint base URL (http/https only, no userinfo credentials)."""
    parsed = urllib.parse.urlparse(base_url)
    if parsed.scheme not in ("http", "https") or not parsed.netloc:
        raise ValueError("Invalid --base-url: only http:// or https:// with host is allowed")
    if parsed.username is not None or parsed.password is not None:
        raise ValueError("Invalid --base-url: credentials userinfo is forbidden")
    if parsed.query or parsed.fragment:
        raise ValueError("Invalid --base-url: query or fragment is not allowed")
    return base_url.rstrip("/")


def load_dataset(dataset_path, followups_path=None):
    """Load Golden Dataset and optional follow-up cases, validating doc references."""
    dataset = strict_json_loads(Path(dataset_path).read_text(encoding="utf-8"))
    docs = dataset.get("docs") or []
    cases = list(dataset.get("cases") or [])
    if not docs:
        raise ValueError("Dataset contains no docs")
    doc_ids = {d["id"] for d in docs}

    followups = []
    if followups_path is not None:
        f_data = strict_json_loads(Path(followups_path).read_text(encoding="utf-8"))
        followups = list(f_data.get("cases") or [])
        for fc in followups:
            for exp_doc in fc.get("expectDocs") or []:
                if exp_doc not in doc_ids:
                    raise ValueError(f"Follow-up case {fc.get('id')} references unknown doc: {exp_doc}")
            for ec in fc.get("expectChunks") or []:
                if ec.get("doc") not in doc_ids:
                    raise ValueError(f"Follow-up case {fc.get('id')} expectChunks references unknown doc: {ec.get('doc')}")
        cases.extend(followups)

    return dataset, docs, cases, followups


# ---------------------------------------------------------------------------
# StructureAwareSplitter + MarkdownOutlineParser (aligned with Java production)
# ---------------------------------------------------------------------------

def _is_uniform_fence(marker):
    return len(marker) > 0 and all(ch == marker[0] for ch in marker)


def _split_sentences(text):
    sentences = []
    start = 0
    for match in SENTENCE_END_RE.finditer(text):
        segment = text[start:match.end()].strip()
        if segment:
            sentences.append(segment)
        start = match.end()
    if start < len(text):
        tail = text[start:].strip()
        if tail:
            sentences.append(tail)
    return sentences


def _hard_split(text, chunk_size, overlap):
    result = []
    start = 0
    while start < len(text):
        end = min(start + chunk_size, len(text))
        result.append(text[start:end])
        if end == len(text):
            break
        start += chunk_size - overlap
    return result


def _split_long_paragraph(paragraph, chunk_size, overlap):
    sentences = _split_sentences(paragraph)
    result = []
    buf = []
    buffered_sentences = []

    for s in sentences:
        if len(s) > chunk_size:
            if buf:
                result.append("".join(buf))
                buf.clear()
            buffered_sentences.clear()
            result.extend(_hard_split(s, chunk_size, overlap))
            continue

        cur_len = sum(len(x) for x in buf)
        if buf and cur_len + len(s) > chunk_size:
            result.append("".join(buf))
            budget = min(overlap, chunk_size - len(s))
            carry_start = len(buffered_sentences)
            for i in range(len(buffered_sentences) - 1, -1, -1):
                if budget <= 0:
                    break
                prev = buffered_sentences[i]
                if len(prev) <= budget:
                    carry_start = i
                    budget -= len(prev)
                else:
                    break
            buffered_sentences = buffered_sentences[carry_start:]
            buf = list(buffered_sentences)

        buf.append(s)
        buffered_sentences.append(s)

    if buf:
        result.append("".join(buf))
    return result


def split_structure_aware(text, chunk_size=500, overlap=100):
    """Port of com.yansheng.aiknowledgebase.service.splitter.StructureAwareSplitter."""
    if chunk_size <= 0:
        raise ValueError("chunkSize must be > 0")
    if overlap < 0 or overlap >= chunk_size:
        raise ValueError("invalid overlap")
    if not text or not text.strip():
        return []

    lines = re.split(r"\r\n|\n|\r", text)
    sections = []
    current_heading = None
    current_body = []
    fence_marker = None

    for line in lines:
        fence_match = FENCE_RE.match(line)
        if fence_match and _is_uniform_fence(fence_match.group(1)):
            marker = fence_match.group(1)
            suffix = fence_match.group(2)
            if fence_marker is None:
                fence_marker = marker
            elif marker[0] == fence_marker[0] and len(marker) >= len(fence_marker) and not suffix.strip():
                fence_marker = None
            current_body.append(line)
        elif fence_marker is None and HEADING_RE.match(line):
            if current_body:
                sections.append((current_heading, current_body))
            current_heading = line.strip()
            current_body = []
        else:
            current_body.append(line)

    if current_body or current_heading is not None:
        sections.append((current_heading, current_body))

    chunks = []
    for heading, body_lines in sections:
        header = (heading + "\n") if heading is not None else ""
        paragraphs = []
        para_lines = []
        for line in body_lines:
            if not line.strip():
                if para_lines:
                    paragraphs.append("\n".join(para_lines).strip())
                    para_lines.clear()
            else:
                para_lines.append(line.strip())
        if para_lines:
            paragraphs.append("\n".join(para_lines).strip())

        packed = []
        buf = ""
        for p in paragraphs:
            if len(p) > chunk_size:
                if buf:
                    packed.append(buf)
                    buf = ""
                packed.extend(_split_long_paragraph(p, chunk_size, overlap))
                continue
            if buf and len(header) + len(buf) + len(p) + 1 > chunk_size:
                packed.append(buf)
                buf = ""
            buf = (buf + "\n" + p) if buf else p
        if buf:
            packed.append(buf)

        for body in packed:
            chunks.append((header + body).rstrip())

    return chunks


def parse_markdown_outline_headings(text):
    """Return ordered list of (heading_line, title, heading_path) matching MarkdownOutlineParser."""
    if not text or not text.strip():
        return []
    lines = re.split(r"\r\n|\n|\r", text)
    stack = []
    fence_marker = None
    nodes = []
    for line in lines:
        fence_match = FENCE_RE.match(line)
        if fence_match:
            marker = fence_match.group(1)
            suffix = fence_match.group(2)
            if fence_marker is None:
                if marker[0] == "~" or "`" not in suffix:
                    fence_marker = marker
            elif marker[0] == fence_marker[0] and len(marker) >= len(fence_marker) and not suffix.strip():
                fence_marker = None
            continue
        heading_match = OUTLINE_HEADING_RE.match(line)
        if heading_match:
            level = len(heading_match.group(1))
            raw_title = heading_match.group(2).strip()
            title = re.sub(r"[ \t]+#+[ \t]*$", "", raw_title).strip()
            if title:
                while stack and stack[-1][0] >= level:
                    stack.pop()
                path = [item[1] for item in stack] + [title]
                heading_path = " / ".join(path)
                nodes.append((line.strip(), title, heading_path))
                stack.append((level, title))
    return nodes


def build_corpus_chunks(docs, chunk_size=500, overlap=100):
    """Split all docs with StructureAwareSplitter and attach outline metadata."""
    corpus = []
    chunk_lookup = {}
    next_id = 1
    for doc in docs:
        doc_id = doc["id"]
        doc_format = doc.get("format") or "md"
        doc_title = doc.get("title") or doc_id
        outline_nodes = parse_markdown_outline_headings(doc["content"])
        heading_to_node = {line: (idx, title, hpath) for idx, (line, title, hpath) in enumerate(outline_nodes)}

        split_texts = split_structure_aware(doc["content"], chunk_size=chunk_size, overlap=overlap)
        for chunk_index, content in enumerate(split_texts):
            first_line = content.split("\n", 1)[0].strip()
            node_info = heading_to_node.get(first_line)
            chunk = {
                "chunkId": next_id,
                "doc": doc_id,
                "title": doc_title,
                "format": doc_format,
                "chunkIndex": chunk_index,
                "content": content,
                "outlineNodeId": f"{doc_id}#n{node_info[0]}" if node_info else None,
                "outlineTitle": node_info[1] if node_info else None,
                "outlineHeadingPath": node_info[2] if node_info else None,
            }
            corpus.append(chunk)
            chunk_lookup[(doc_id, chunk_index)] = chunk
            next_id += 1
    return corpus, chunk_lookup


# ---------------------------------------------------------------------------
# Offline retrieval proxies (BM25 + TF-IDF n-gram vector + RRF + TreeBoost)
# ---------------------------------------------------------------------------

def tokenize_bm25(text):
    """Chinese bigram + lowercase alphanumeric tokenizer (chinese-bigram-proxy)."""
    if not text:
        return []
    lowered = text.lower()
    tokens = []
    tokens.extend(ALNUM_TOKEN_RE.findall(lowered))
    for run in CJK_RUN_RE.findall(lowered):
        if len(run) == 1:
            tokens.append(run)
        else:
            for i in range(len(run) - 1):
                tokens.append(run[i:i + 2])
    return tokens


def tokenize_tfidf_ngram(text):
    """Word + character 2/3-gram features for local-tfidf-ngram-proxy."""
    if not text:
        return []
    lowered = re.sub(r"\s+", " ", text.lower()).strip()
    features = []
    for tok in tokenize_bm25(lowered):
        features.append("w:" + tok)
    compact = lowered.replace(" ", "")
    for n in (2, 3):
        if len(compact) >= n:
            for i in range(len(compact) - n + 1):
                features.append(f"c{n}:" + compact[i:i + n])
    return features


class BM25Index:
    """In-memory Okapi BM25 over chinese-bigram-proxy tokens."""

    def __init__(self, chunks, k1=1.5, b=0.75):
        self.chunks = chunks
        self.k1 = k1
        self.b = b
        self.doc_freqs = Counter()
        self.doc_term_counts = []
        self.doc_lengths = []
        for chunk in chunks:
            tokens = tokenize_bm25(chunk["content"])
            tf = Counter(tokens)
            self.doc_term_counts.append(tf)
            self.doc_lengths.append(len(tokens))
            for term in tf:
                self.doc_freqs[term] += 1
        self.n_docs = len(chunks)
        self.avg_len = (sum(self.doc_lengths) / self.n_docs) if self.n_docs else 0.0
        self.idf = {
            term: math.log((self.n_docs - df + 0.5) / (df + 0.5) + 1.0)
            for term, df in self.doc_freqs.items()
        }

    def search(self, query, limit):
        q_tokens = tokenize_bm25(query)
        if not q_tokens or not self.chunks or limit <= 0:
            return []
        q_counts = Counter(q_tokens)
        scored = []
        for idx, chunk in enumerate(self.chunks):
            tf_map = self.doc_term_counts[idx]
            dl = self.doc_lengths[idx]
            if dl == 0:
                continue
            norm = 1.0 - self.b + self.b * (dl / self.avg_len if self.avg_len > 0 else 1.0)
            score = 0.0
            for term, q_tf in q_counts.items():
                tf = tf_map.get(term, 0)
                if tf <= 0:
                    continue
                idf = self.idf.get(term, 0.0)
                denom = tf + self.k1 * norm
                score += idf * (tf * (self.k1 + 1.0)) / denom * (1.0 + 0.1 * (q_tf - 1))
            if score > 0.0:
                scored.append((chunk, score))
        scored.sort(key=lambda item: (-item[1], item[0]["chunkId"]))
        return scored[:limit]


class VectorProxyIndex:
    """Deterministic local TF-IDF (word + char 2/3-gram) cosine distance proxy."""

    def __init__(self, chunks):
        self.chunks = chunks
        self.df = Counter()
        raw_tfs = []
        for chunk in chunks:
            feats = tokenize_tfidf_ngram(chunk["content"])
            tf = Counter(feats)
            raw_tfs.append(tf)
            for feat in tf:
                self.df[feat] += 1
        self.n_docs = len(chunks)
        self.idf = {
            feat: math.log((self.n_docs + 1.0) / (df + 1.0)) + 1.0
            for feat, df in self.df.items()
        }
        self.doc_vectors = []
        for tf in raw_tfs:
            vec = {}
            norm_sq = 0.0
            for feat, count in tf.items():
                weight = (1.0 + math.log(count)) * self.idf[feat]
                vec[feat] = weight
                norm_sq += weight * weight
            norm = math.sqrt(norm_sq)
            if norm > 0.0:
                for feat in vec:
                    vec[feat] /= norm
            self.doc_vectors.append(vec)

    def _encode_query(self, query):
        tf = Counter(tokenize_tfidf_ngram(query))
        vec = {}
        norm_sq = 0.0
        for feat, count in tf.items():
            if feat not in self.idf:
                continue
            weight = (1.0 + math.log(count)) * self.idf[feat]
            vec[feat] = weight
            norm_sq += weight * weight
        norm = math.sqrt(norm_sq)
        if norm > 0.0:
            for feat in vec:
                vec[feat] /= norm
        return vec

    def search(self, query, limit):
        if not self.chunks or limit <= 0:
            return []
        q_vec = self._encode_query(query)
        scored = []
        for idx, chunk in enumerate(self.chunks):
            d_vec = self.doc_vectors[idx]
            cos = 0.0
            if q_vec and d_vec:
                for feat, q_w in q_vec.items():
                    d_w = d_vec.get(feat)
                    if d_w is not None:
                        cos += q_w * d_w
            cos = max(0.0, min(1.0, cos))
            distance = 1.0 - cos
            scored.append((chunk, distance))
        scored.sort(key=lambda item: (item[1], item[0]["chunkId"]))
        return scored[:limit]


def extract_tree_keywords(query):
    """Exact port of RetrievalServiceImpl.extractKeywords (len >= 2, distinct, limit 5)."""
    if not query or not query.strip():
        return []
    parts = re.split(r"[\s\W_]+", query)
    seen = set()
    keywords = []
    for part in parts:
        w = part.strip()
        if len(w) >= TREE_MIN_KEYWORD_LENGTH and w not in seen:
            seen.add(w)
            keywords.append(w)
            if len(keywords) >= TREE_MAX_KEYWORDS:
                break
    return keywords


def rrf_fuse(vector_results, bm25_results, k=60, limit=5):
    """Reciprocal Rank Fusion: score = sum(1 / (k + rank)) across non-empty lists."""
    scores = defaultdict(float)
    best_rank = {}
    chunk_by_id = {}
    for ranked_list in (vector_results, bm25_results):
        for rank, (chunk, _) in enumerate(ranked_list, start=1):
            cid = chunk["chunkId"]
            chunk_by_id[cid] = chunk
            scores[cid] += 1.0 / (k + rank)
            if cid not in best_rank or rank < best_rank[cid]:
                best_rank[cid] = rank
    ordered_ids = sorted(
        scores.keys(),
        key=lambda cid: (-scores[cid], best_rank[cid], cid),
    )
    return [(chunk_by_id[cid], scores[cid]) for cid in ordered_ids[:limit]]


def apply_tree_boost(chunks, rrf_top_k, query, top_k):
    """Port of RetrievalServiceImpl.enrichPoolWithTreeAnchors + applyTreeBoost."""
    keywords = extract_tree_keywords(query)
    if not keywords:
        return rrf_top_k[:top_k], 0

    matched_nodes = []
    seen_nodes = set()
    for chunk in chunks:
        node_id = chunk.get("outlineNodeId")
        if not node_id or node_id in seen_nodes:
            continue
        title = (chunk.get("outlineTitle") or "").lower()
        hpath = (chunk.get("outlineHeadingPath") or "").lower()
        if any(kw.lower() in title or kw.lower() in hpath for kw in keywords):
            seen_nodes.add(node_id)
            matched_nodes.append(node_id)
            if len(matched_nodes) >= TREE_MAX_NODES:
                break

    if not matched_nodes:
        return rrf_top_k[:top_k], 0

    matched_node_set = set(matched_nodes)
    anchor_chunks = [c for c in chunks if c.get("outlineNodeId") in matched_node_set]
    anchor_ids = {c["chunkId"] for c in anchor_chunks}
    if not anchor_ids:
        return rrf_top_k[:top_k], 0

    ordered = {}
    for chunk, score in rrf_top_k:
        cid = chunk["chunkId"]
        if cid in anchor_ids and cid not in ordered:
            ordered[cid] = (chunk, score)

    fallback_quota = TREE_FALLBACK_ANCHOR_QUOTA
    for chunk in anchor_chunks:
        if fallback_quota <= 0:
            break
        cid = chunk["chunkId"]
        if cid not in ordered:
            ordered[cid] = (chunk, 0.0)
            fallback_quota -= 1

    for chunk, score in rrf_top_k:
        cid = chunk["chunkId"]
        if cid not in ordered:
            ordered[cid] = (chunk, score)

    final_items = list(ordered.values())[:top_k]
    boost_hits = sum(1 for c, _ in final_items if c["chunkId"] in anchor_ids)
    return final_items, boost_hits


class OfflineRetrievalRunner:
    """Runs the 5 retrieval strategies over a pre-split corpus."""

    def __init__(self, chunks):
        self.chunks = chunks
        self.bm25 = BM25Index(chunks)
        self.vector = VectorProxyIndex(chunks)
        self.prod_threshold_fallback_count = 0

    def retrieve(self, strategy, query, top_k):
        pool_limit = top_k * 3
        if strategy == "bm25_only":
            return self.bm25.search(query, top_k), {}
        if strategy == "vector_proxy_only":
            return self.vector.search(query, top_k), {}
        if strategy == "hybrid_merge_prod":
            vec_raw = self.vector.search(query, pool_limit)
            filtered = [(c, d) for c, d in vec_raw if d <= PROD_SIMILARITY_THRESHOLD]
            used_fallback = False
            if not filtered:
                proxy_filtered = [(c, d) for c, d in vec_raw if d <= PROXY_FALLBACK_DISTANCE_THRESHOLD]
                if proxy_filtered:
                    filtered = proxy_filtered
                    used_fallback = True
                    self.prod_threshold_fallback_count += 1
            bm25_raw = self.bm25.search(query, pool_limit)
            merged = {}
            for chunk, score in filtered:
                merged[chunk["chunkId"]] = (chunk, score)
            for chunk, score in bm25_raw:
                merged.setdefault(chunk["chunkId"], (chunk, score))
            return list(merged.values())[:top_k], {"usedProxyThresholdFallback": used_fallback}
        if strategy == "hybrid_rrf_k60":
            vec_raw = self.vector.search(query, pool_limit)
            bm25_raw = self.bm25.search(query, pool_limit)
            return rrf_fuse(vec_raw, bm25_raw, k=60, limit=top_k), {}
        if strategy == "hybrid_rrf_k60_tree_boost":
            vec_raw = self.vector.search(query, pool_limit)
            bm25_raw = self.bm25.search(query, pool_limit)
            rrf_top = rrf_fuse(vec_raw, bm25_raw, k=60, limit=top_k)
            boosted, boost_hits = apply_tree_boost(self.chunks, rrf_top, query, top_k)
            return boosted, {"treeBoostHits": boost_hits}
        raise ValueError(f"Unknown retrieval strategy: {strategy}")


# ---------------------------------------------------------------------------
# Parent-child context expansion + Follow-up cue detection + Metrics
# ---------------------------------------------------------------------------

def build_expanded_content(prev_text, current_text, next_text, max_len=MAX_EXPANDED_CONTEXT_LENGTH):
    """Exact port of RetrievalServiceImpl.buildExpandedContent."""
    p = prev_text.strip() if prev_text and prev_text.strip() else None
    n = next_text.strip() if next_text and next_text.strip() else None
    if p is None and n is None:
        return None
    cur = current_text or ""
    sep_count = (1 if p is not None else 0) + (1 if n is not None else 0)
    remaining = max_len - len(cur) - sep_count
    if remaining <= 0:
        return None

    p_slice = ""
    n_slice = ""
    if p is not None and n is not None:
        if len(p) + len(n) <= remaining:
            p_slice = p
            n_slice = n
        else:
            half = remaining // 2
            p_alloc = min(len(p), half)
            n_alloc = min(len(n), remaining - p_alloc)
            if p_alloc + n_alloc < remaining:
                p_alloc = min(len(p), remaining - n_alloc)
            p_slice = p[len(p) - p_alloc:] if p_alloc > 0 else ""
            n_slice = n[:n_alloc] if n_alloc > 0 else ""
    elif p is not None:
        p_alloc = min(len(p), remaining)
        p_slice = p[len(p) - p_alloc:] if p_alloc > 0 else ""
    else:
        n_alloc = min(len(n), remaining)
        n_slice = n[:n_alloc] if n_alloc > 0 else ""

    parts = []
    if p_slice:
        parts.append(p_slice)
    parts.append(cur)
    if n_slice:
        parts.append(n_slice)
    return "\n".join(parts)


def should_rewrite_query(question, history):
    """Exact port of ChatServiceImpl.shouldRewriteQuery."""
    if not question or not question.strip() or not history:
        return False
    has_non_empty = any(
        msg is not None and msg.get("content") is not None and bool(str(msg.get("content")).strip())
        for msg in history
    )
    if not has_non_empty:
        return False
    trimmed = question.strip()
    if len(trimmed) > MAX_REWRITE_QUESTION_LENGTH:
        return False
    if len(trimmed) <= SHORT_FOLLOW_UP_LENGTH:
        return True
    for cue in CHINESE_FOLLOW_UP_CUES:
        if cue in trimmed:
            return True
    return bool(ENGLISH_FOLLOW_UP_RE.search(trimmed))


def ranked_unique_docs(hits):
    """Deduplicate doc IDs preserving order of first appearance."""
    seen = set()
    ordered = []
    for hit in hits:
        doc_id = hit.get("doc")
        if doc_id and doc_id not in seen:
            seen.add(doc_id)
            ordered.append(doc_id)
    return ordered


def compute_case_metrics(case, hits, top_k):
    """Compute per-case retrieval metrics over Top-K hits."""
    top_hits = hits[:top_k]
    ranked_docs = ranked_unique_docs(top_hits)[:top_k]
    expected_docs = list(dict.fromkeys(case.get("expectDocs") or []))
    expected_set = set(expected_docs)

    hit_docs = [d for d in ranked_docs if d in expected_set]
    hit_any = 1.0 if hit_docs else 0.0
    doc_recall = (len(hit_docs) / len(expected_set)) if expected_set else 0.0

    first_doc_rank = 0
    for idx, d in enumerate(ranked_docs, start=1):
        if d in expected_set:
            first_doc_rank = idx
            break
    doc_mrr = (1.0 / first_doc_rank) if first_doc_rank > 0 else 0.0

    dcg = 0.0
    for idx, d in enumerate(ranked_docs, start=1):
        if d in expected_set:
            dcg += 1.0 / math.log2(idx + 1)
    ideal_hits = min(len(expected_set), top_k)
    idcg = sum(1.0 / math.log2(idx + 1) for idx in range(1, ideal_hits + 1))
    ndcg = (dcg / idcg) if idcg > 0.0 else 0.0

    expect_chunks = case.get("expectChunks") or []
    chunk_recall = None
    chunk_mrr = None
    satisfied_expect_chunks = 0
    if expect_chunks:
        for ec in expect_chunks:
            target_doc = ec["doc"]
            keywords = ec.get("any") or []
            if any(h.get("doc") == target_doc and any(kw in (h.get("content") or "") for kw in keywords)
                   for h in top_hits):
                satisfied_expect_chunks += 1
        chunk_recall = satisfied_expect_chunks / len(expect_chunks)

        first_chunk_rank = 0
        for idx, h in enumerate(top_hits, start=1):
            content = h.get("content") or ""
            doc_id = h.get("doc")
            if any(doc_id == ec["doc"] and any(kw in content for kw in (ec.get("any") or []))
                   for ec in expect_chunks):
                first_chunk_rank = idx
                break
        chunk_mrr = (1.0 / first_chunk_rank) if first_chunk_rank > 0 else 0.0

    return {
        "hitAny": hit_any,
        "docRecall": doc_recall,
        "mrr": doc_mrr,
        "ndcg": ndcg,
        "chunkRecall": chunk_recall,
        "chunkMrr": chunk_mrr,
        "expectChunksTotal": len(expect_chunks),
        "expectChunksHit": satisfied_expect_chunks,
        "rankedDocs": ranked_docs,
    }


def _percentile_95(values):
    if not values:
        return 0.0
    ordered = sorted(values)
    idx = max(0, min(len(ordered) - 1, math.ceil(0.95 * len(ordered)) - 1))
    return ordered[idx]


def aggregate_metrics(case_records):
    """Aggregate per-case metric dicts into summary + group breakdowns."""
    def summarize(records):
        n = len(records)
        if n == 0:
            return {
                "caseCount": 0,
                "hitRateAtK": 0.0,
                "docRecallAtK": 0.0,
                "mrrAtK": 0.0,
                "ndcgAtK": 0.0,
                "chunkCaseCount": 0,
                "chunkRecallAtK": 0.0,
                "chunkMrrAtK": 0.0,
                "avgElapsedMs": 0.0,
                "p95ElapsedMs": 0.0,
            }
        chunk_recs = [r for r in records if r["chunkRecall"] is not None]
        elapsed_vals = [r["elapsedMs"] for r in records]
        return {
            "caseCount": n,
            "hitRateAtK": round(sum(r["hitAny"] for r in records) / n, 4),
            "docRecallAtK": round(sum(r["docRecall"] for r in records) / n, 4),
            "mrrAtK": round(sum(r["mrr"] for r in records) / n, 4),
            "ndcgAtK": round(sum(r["ndcg"] for r in records) / n, 4),
            "chunkCaseCount": len(chunk_recs),
            "chunkRecallAtK": round(sum(r["chunkRecall"] for r in chunk_recs) / len(chunk_recs), 4) if chunk_recs else 0.0,
            "chunkMrrAtK": round(sum(r["chunkMrr"] for r in chunk_recs) / len(chunk_recs), 4) if chunk_recs else 0.0,
            "avgElapsedMs": round(sum(elapsed_vals) / n, 3),
            "p95ElapsedMs": round(_percentile_95(elapsed_vals), 3),
        }

    by_format_groups = defaultdict(list)
    by_task_groups = defaultdict(list)
    misses = []
    for rec in case_records:
        by_format_groups[rec["format"]].append(rec)
        by_task_groups[rec["task"]].append(rec)
        if rec["docRecall"] < 1.0 or rec["mrr"] == 0.0:
            misses.append({
                "id": rec["id"],
                "task": rec["task"],
                "format": rec["format"],
                "expectDocs": rec["expectDocs"],
                "actualTopDocs": rec["rankedDocs"],
            })

    return {
        "overall": summarize(case_records),
        "byFormat": {fmt: summarize(recs) for fmt, recs in sorted(by_format_groups.items())},
        "byTask": {task: summarize(recs) for task, recs in sorted(by_task_groups.items())},
        "misses": misses,
    }


def case_format_of(case, doc_formats):
    formats = {doc_formats.get(d, "md") for d in (case.get("expectDocs") or [])}
    return next(iter(formats)) if len(formats) == 1 else "mixed"


def evaluate_parent_child_gain(cases, raw_hits_by_case, chunk_lookup, top_k):
    """Measure raw vs expanded (chunkIndex ± 1, capped at 1100 chars) expectChunks hit rate."""
    raw_recalls = []
    exp_recalls = []
    raw_total_facts = 0
    raw_hit_facts = 0
    exp_hit_facts = 0
    raw_char_lengths = []
    exp_char_lengths = []
    expanded_chunk_count = 0

    for case in cases:
        expect_chunks = case.get("expectChunks") or []
        hits = raw_hits_by_case[case["id"]][:top_k]
        expanded_hits = []
        for hit in hits:
            doc_id = hit["doc"]
            c_idx = hit.get("chunkIndex")
            raw_text = hit.get("content") or ""
            raw_char_lengths.append(len(raw_text))
            prev_c = chunk_lookup.get((doc_id, c_idx - 1)) if c_idx is not None and c_idx > 0 else None
            next_c = chunk_lookup.get((doc_id, c_idx + 1)) if c_idx is not None else None
            expanded = build_expanded_content(
                prev_c["content"] if prev_c else None,
                raw_text,
                next_c["content"] if next_c else None,
            )
            effective_text = expanded if expanded is not None else raw_text
            if expanded is not None:
                expanded_chunk_count += 1
            exp_char_lengths.append(len(effective_text))
            expanded_hits.append({**hit, "content": effective_text})

        if not expect_chunks:
            continue
        raw_m = compute_case_metrics(case, hits, top_k)
        exp_m = compute_case_metrics(case, expanded_hits, top_k)
        raw_recalls.append(raw_m["chunkRecall"])
        exp_recalls.append(exp_m["chunkRecall"])
        raw_total_facts += raw_m["expectChunksTotal"]
        raw_hit_facts += raw_m["expectChunksHit"]
        exp_hit_facts += exp_m["expectChunksHit"]

    raw_chunk_recall = (sum(raw_recalls) / len(raw_recalls)) if raw_recalls else 0.0
    exp_chunk_recall = (sum(exp_recalls) / len(exp_recalls)) if exp_recalls else 0.0
    raw_fact_rate = (raw_hit_facts / raw_total_facts) if raw_total_facts else 0.0
    exp_fact_rate = (exp_hit_facts / raw_total_facts) if raw_total_facts else 0.0
    raw_avg_chars = (sum(raw_char_lengths) / len(raw_char_lengths)) if raw_char_lengths else 0.0
    exp_avg_chars = (sum(exp_char_lengths) / len(exp_char_lengths)) if exp_char_lengths else 0.0

    return {
        "maxExpandedContextLength": MAX_EXPANDED_CONTEXT_LENGTH,
        "chunkCaseCount": len(raw_recalls),
        "rawChunkRecallAtK": round(raw_chunk_recall, 4),
        "expandedChunkRecallAtK": round(exp_chunk_recall, 4),
        "expandedChunkRecallDelta": round(exp_chunk_recall - raw_chunk_recall, 4),
        "rawFactHitRate": round(raw_fact_rate, 4),
        "expandedFactHitRate": round(exp_fact_rate, 4),
        "expandedFactHitRateDelta": round(exp_fact_rate - raw_fact_rate, 4),
        "rawAvgChars": round(raw_avg_chars, 1),
        "expandedAvgChars": round(exp_avg_chars, 1),
        "expandedChunksCount": expanded_chunk_count,
    }


def evaluate_offline(dataset, docs, cases, followups, top_k):
    """Run deterministic offline ablation over the 5 strategies + parent-child + followups."""
    chunks, chunk_lookup = build_corpus_chunks(docs, chunk_size=500, overlap=100)
    doc_formats = {d["id"]: (d.get("format") or "md") for d in docs}
    runner = OfflineRetrievalRunner(chunks)

    strategies = (
        "bm25_only",
        "vector_proxy_only",
        "hybrid_merge_prod",
        "hybrid_rrf_k60",
        "hybrid_rrf_k60_tree_boost",
    )

    strategy_reports = {}
    raw_hits_by_strategy = {}

    for strategy in strategies:
        records = []
        hits_by_case = {}
        for case in cases:
            t0 = time.perf_counter()
            ranked_items, _ = runner.retrieve(strategy, case["query"], top_k)
            elapsed_ms = (time.perf_counter() - t0) * 1000.0
            hits = [chunk for chunk, _ in ranked_items]
            hits_by_case[case["id"]] = hits
            metrics = compute_case_metrics(case, hits, top_k)
            metrics.update({
                "id": case["id"],
                "task": case.get("task") or "unknown",
                "format": case_format_of(case, doc_formats),
                "expectDocs": case.get("expectDocs") or [],
                "elapsedMs": elapsed_ms,
            })
            records.append(metrics)
        raw_hits_by_strategy[strategy] = hits_by_case
        strategy_reports[strategy] = aggregate_metrics(records)

    parent_child_gain = {
        strategy: evaluate_parent_child_gain(cases, raw_hits_by_strategy[strategy], chunk_lookup, top_k)
        for strategy in ("hybrid_merge_prod", "hybrid_rrf_k60")
    }

    followup_comparison = None
    if followups:
        cue_triggered = sum(1 for fc in followups if should_rewrite_query(fc["query"], fc.get("history") or []))
        followup_comparison = {
            "caseCount": len(followups),
            "cueTriggeredCount": cue_triggered,
            "cueTriggerRate": round(cue_triggered / len(followups), 4),
            "strategies": {},
        }
        for strategy in ("hybrid_merge_prod", "hybrid_rrf_k60"):
            raw_recs = []
            rewritten_recs = []
            for fc in followups:
                fmt = case_format_of(fc, doc_formats)
                for q_field, target in (("query", raw_recs), ("rewrittenQuery", rewritten_recs)):
                    t0 = time.perf_counter()
                    ranked_items, _ = runner.retrieve(strategy, fc[q_field], top_k)
                    elapsed_ms = (time.perf_counter() - t0) * 1000.0
                    hits = [chunk for chunk, _ in ranked_items]
                    m = compute_case_metrics(fc, hits, top_k)
                    m.update({
                        "id": fc["id"],
                        "task": fc.get("task") or "followup",
                        "format": fmt,
                        "expectDocs": fc.get("expectDocs") or [],
                        "elapsedMs": elapsed_ms,
                    })
                    target.append(m)
            raw_summary = aggregate_metrics(raw_recs)["overall"]
            rewritten_summary = aggregate_metrics(rewritten_recs)["overall"]
            followup_comparison["strategies"][strategy] = {
                "followup_raw_query": raw_summary,
                "followup_rewritten_query": rewritten_summary,
                "delta": {
                    "hitRateAtK": round(rewritten_summary["hitRateAtK"] - raw_summary["hitRateAtK"], 4),
                    "docRecallAtK": round(rewritten_summary["docRecallAtK"] - raw_summary["docRecallAtK"], 4),
                    "mrrAtK": round(rewritten_summary["mrrAtK"] - raw_summary["mrrAtK"], 4),
                    "ndcgAtK": round(rewritten_summary["ndcgAtK"] - raw_summary["ndcgAtK"], 4),
                    "chunkRecallAtK": round(rewritten_summary["chunkRecallAtK"] - raw_summary["chunkRecallAtK"], 4),
                    "chunkMrrAtK": round(rewritten_summary["chunkMrrAtK"] - raw_summary["chunkMrrAtK"], 4),
                },
            }

    return {
        "meta": {
            "mode": "offline",
            "engine": "offline-local-proxy",
            "engineNote": (
                "BM25=chinese-bigram-proxy, Vector=local-tfidf-ngram-proxy; "
                "does NOT represent production DashScope text-embedding-v3 or SiliconFlow bge-reranker-v2-m3 scores."
            ),
            "algorithms": {
                "bm25_only": "Chinese 2-gram + alphanumeric token BM25 (k1=1.5, b=0.75)",
                "vector_proxy_only": "Local TF-IDF (word + char 2/3-gram) cosine distance (1 - cos, ascending)",
                "hybrid_merge_prod": (
                    "Production RetrievalServiceImpl merge: vector distance filtering + BM25 top 3K putIfAbsent concatenation"
                ),
                "hybrid_rrf_k60": (
                    "Candidate experiment (NOT production): Reciprocal Rank Fusion 1/(60 + rank) over vector 3K and BM25 3K"
                ),
                "hybrid_rrf_k60_tree_boost": (
                    "Candidate RRF k=60 + RetrievalServiceImpl extractKeywords outline heading boost (TREE_FALLBACK_ANCHOR_QUOTA=1)"
                ),
            },
            "datasetName": (dataset.get("meta") or {}).get("name"),
            "topK": top_k,
            "prodSimilarityThreshold": PROD_SIMILARITY_THRESHOLD,
            "proxyFallbackDistanceThreshold": PROXY_FALLBACK_DISTANCE_THRESHOLD,
            "prodThresholdFallbackCases": runner.prod_threshold_fallback_count,
            "docCount": len(docs),
            "chunkCount": len(chunks),
            "caseCount": len(cases),
            "followupCount": len(followups),
        },
        "strategies": strategy_reports,
        "parentChildExpansionGain": parent_child_gain,
        "followupComparison": followup_comparison,
    }


# ---------------------------------------------------------------------------
# Online evaluation (--mode locate | --mode chat)
# ---------------------------------------------------------------------------

def _map_hit_to_doc(hit, title_to_doc, doc_ids):
    """Map online ChunkHitVO / SearchResult back to Golden Dataset doc ID by fileName."""
    file_name = (hit.get("fileName") or "").strip()
    if file_name in title_to_doc:
        return title_to_doc[file_name]
    if file_name in doc_ids:
        return file_name
    stem = Path(file_name).stem if file_name else ""
    if stem in title_to_doc:
        return title_to_doc[stem]
    return file_name or f"file:{hit.get('fileId')}"


def evaluate_online(mode, base_url, token, dataset, docs, cases, followups, top_k,
                    http_opener=None, sleeper=time.sleep, clock=time.monotonic):
    """Execute online locate or chat evaluation against a running server."""
    if not token:
        raise ValueError("Missing authentication token in configured environment variable")
    opener = http_opener or urllib.request.urlopen
    title_to_doc = {d["title"]: d["id"] for d in docs}
    doc_ids = {d["id"] for d in docs}
    doc_formats = {d["id"]: (d.get("format") or "md") for d in docs}

    endpoint = f"{base_url}/api/retrieval/locate" if mode == "locate" else f"{base_url}/api/chat"
    records = []
    errors = []
    last_chat_ts = None

    chat_meta_stats = {
        "metaCount": 0,
        "vectorHitsSum": 0,
        "bm25HitsSum": 0,
        "rerankedCount": 0,
        "cacheHitCount": 0,
        "serverElapsedMsSum": 0,
        "rewrittenCount": 0,
    }

    for case in cases:
        if mode == "chat" and last_chat_ts is not None:
            elapsed_since_last = clock() - last_chat_ts
            wait_seconds = MIN_CHAT_INTERVAL_SECONDS - elapsed_since_last
            if wait_seconds > 0:
                sleeper(wait_seconds)

        payload = (
            {"query": case["query"], "topK": top_k}
            if mode == "locate"
            else {"message": case["query"], "enableWebSearch": False, "enableAgent": False}
        )
        req = urllib.request.Request(
            endpoint,
            data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
            headers={
                "Authorization": f"Bearer {token}",
                "Content-Type": "application/json",
            },
            method="POST",
        )

        t0 = clock()
        raw_hits = []
        error_kind = None
        try:
            if mode == "chat":
                last_chat_ts = clock()
            with opener(req, timeout=60) as resp:
                body = strict_json_loads(resp.read().decode("utf-8"))
            if body.get("code") != 200:
                error_kind = f"ApiCode:{body.get('code')}"
            else:
                data = body.get("data")
                if mode == "locate":
                    if not isinstance(data, list):
                        error_kind = "InvalidDataType"
                    else:
                        raw_hits = data
                else:
                    if not isinstance(data, dict):
                        error_kind = "InvalidDataType"
                    else:
                        raw_hits = data.get("references") or []
                        rmeta = data.get("retrievalMeta")
                        if isinstance(rmeta, dict):
                            chat_meta_stats["metaCount"] += 1
                            chat_meta_stats["vectorHitsSum"] += int(rmeta.get("vectorHits") or 0)
                            chat_meta_stats["bm25HitsSum"] += int(rmeta.get("bm25Hits") or 0)
                            if rmeta.get("reranked"):
                                chat_meta_stats["rerankedCount"] += 1
                            if rmeta.get("cacheHit"):
                                chat_meta_stats["cacheHitCount"] += 1
                            chat_meta_stats["serverElapsedMsSum"] += int(rmeta.get("elapsedMs") or 0)
                            if rmeta.get("rewrittenQuery"):
                                chat_meta_stats["rewrittenCount"] += 1
        except urllib.error.HTTPError as err:
            error_kind = f"HTTPError:{err.code}"
        except Exception as err:
            error_kind = type(err).__name__

        elapsed_ms = max(0.0, (clock() - t0) * 1000.0)
        if error_kind is not None:
            errors.append({"id": case["id"], "errorType": error_kind})

        mapped_hits = [
            {
                "doc": _map_hit_to_doc(item, title_to_doc, doc_ids),
                "content": item.get("content") or "",
                "chunkIndex": item.get("chunkIndex"),
                "score": item.get("score"),
            }
            for item in raw_hits
        ]
        m = compute_case_metrics(case, mapped_hits, top_k)
        m.update({
            "id": case["id"],
            "task": case.get("task") or "unknown",
            "format": case_format_of(case, doc_formats),
            "expectDocs": case.get("expectDocs") or [],
            "elapsedMs": elapsed_ms,
        })
        records.append(m)

    report = {
        "meta": {
            "mode": mode,
            "engine": f"online-{mode}",
            "baseUrl": base_url,
            "datasetName": (dataset.get("meta") or {}).get("name"),
            "topK": top_k,
            "docCount": len(docs),
            "caseCount": len(cases),
            "followupCount": len(followups),
            "errorCount": len(errors),
            "minChatIntervalSeconds": MIN_CHAT_INTERVAL_SECONDS if mode == "chat" else None,
        },
        "results": aggregate_metrics(records),
        "errors": errors,
    }
    if mode == "chat":
        mc = chat_meta_stats["metaCount"]
        report["chatRetrievalMeta"] = {
            "metaCount": mc,
            "avgVectorHits": round(chat_meta_stats["vectorHitsSum"] / mc, 3) if mc else 0.0,
            "avgBm25Hits": round(chat_meta_stats["bm25HitsSum"] / mc, 3) if mc else 0.0,
            "rerankedRate": round(chat_meta_stats["rerankedCount"] / mc, 4) if mc else 0.0,
            "cacheHitRate": round(chat_meta_stats["cacheHitCount"] / mc, 4) if mc else 0.0,
            "avgServerElapsedMs": round(chat_meta_stats["serverElapsedMsSum"] / mc, 2) if mc else 0.0,
            "rewrittenRate": round(chat_meta_stats["rewrittenCount"] / mc, 4) if mc else 0.0,
        }
    return report


# ---------------------------------------------------------------------------
# Markdown formatting + CLI entrypoint
# ---------------------------------------------------------------------------

def render_markdown_report(report):
    """Render a concise Markdown summary table from an evaluation report dict."""
    meta = report["meta"]
    lines = [
        f"# RAG Evaluation Summary (`{meta['mode']}` / `{meta['engine']}`)",
        "",
        f"- Dataset: `{meta.get('datasetName')}` | Docs: {meta.get('docCount')} | Cases: {meta.get('caseCount')} | Top-K: {meta.get('topK')}",
    ]
    if meta["mode"] == "offline":
        lines.append(f"- Engine Note: {meta['engineNote']}")
        lines.extend([
            "",
            "## Strategy Ablation",
            "",
            "| Strategy | HitRate@K | DocRecall@K | MRR@K | nDCG@K | ChunkRecall@K | ChunkMRR@K | Avg ms |",
            "| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
        ])
        for name, block in report["strategies"].items():
            ov = block["overall"]
            lines.append(
                f"| `{name}` | {ov['hitRateAtK']:.4f} | {ov['docRecallAtK']:.4f} | {ov['mrrAtK']:.4f} | "
                f"{ov['ndcgAtK']:.4f} | {ov['chunkRecallAtK']:.4f} | {ov['chunkMrrAtK']:.4f} | {ov['avgElapsedMs']:.3f} |"
            )

        lines.extend([
            "",
            "## Parent-Child Context Expansion Gain (<= 1100 chars)",
            "",
            "| Strategy | Raw ChunkRecall | Expanded ChunkRecall | Raw FactHitRate | Expanded FactHitRate | Avg Chars (Raw -> Expanded) |",
            "| --- | ---: | ---: | ---: | ---: | ---: |",
        ])
        for name, gain in report["parentChildExpansionGain"].items():
            lines.append(
                f"| `{name}` | {gain['rawChunkRecallAtK']:.4f} | {gain['expandedChunkRecallAtK']:.4f} | "
                f"{gain['rawFactHitRate']:.4f} | {gain['expandedFactHitRate']:.4f} | "
                f"{gain['rawAvgChars']:.1f} -> {gain['expandedAvgChars']:.1f} |"
            )

        if report.get("followupComparison"):
            fc = report["followupComparison"]
            lines.extend([
                "",
                f"## Multi-Turn Follow-up Comparison (cases={fc['caseCount']}, cueTriggerRate={fc['cueTriggerRate']:.4f})",
                "",
                "| Strategy | Query Mode | HitRate@K | DocRecall@K | MRR@K | nDCG@K | ChunkRecall@K | ChunkMRR@K |",
                "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |",
            ])
            for name, block in fc["strategies"].items():
                for mode_name in ("followup_raw_query", "followup_rewritten_query"):
                    ov = block[mode_name]
                    lines.append(
                        f"| `{name}` | `{mode_name}` | {ov['hitRateAtK']:.4f} | {ov['docRecallAtK']:.4f} | "
                        f"{ov['mrrAtK']:.4f} | {ov['ndcgAtK']:.4f} | {ov['chunkRecallAtK']:.4f} | {ov['chunkMrrAtK']:.4f} |"
                    )
    else:
        ov = report["results"]["overall"]
        lines.extend([
            f"- Base URL: `{meta.get('baseUrl')}` | Errors: {meta.get('errorCount')}",
            "",
            "| Metric | Value |",
            "| --- | ---: |",
            f"| HitRate@K | {ov['hitRateAtK']:.4f} |",
            f"| DocRecall@K | {ov['docRecallAtK']:.4f} |",
            f"| MRR@K | {ov['mrrAtK']:.4f} |",
            f"| nDCG@K | {ov['ndcgAtK']:.4f} |",
            f"| ChunkRecall@K | {ov['chunkRecallAtK']:.4f} |",
            f"| ChunkMRR@K | {ov['chunkMrrAtK']:.4f} |",
            f"| Avg Elapsed ms | {ov['avgElapsedMs']:.3f} |",
        ])
    return "\n".join(lines) + "\n"


def main(argv=None, http_opener=None, sleeper=time.sleep, clock=time.monotonic):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path, default=DEFAULT_DATASET)
    parser.add_argument("--followups", type=Path, default=None)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--markdown-output", type=Path, default=None)
    parser.add_argument("--mode", choices=("offline", "locate", "chat"), default="offline")
    parser.add_argument("--base-url", default=DEFAULT_BASE_URL)
    parser.add_argument("--token-env", default="AKB_TOKEN")
    parser.add_argument("--top-k", type=int, default=5)

    try:
        args = parser.parse_args(argv)
    except SystemExit as err:
        return err.code

    try:
        if not 1 <= args.top_k <= 10:
            raise ValueError("--top-k must be between 1 and 10")
        if args.output.exists():
            raise ValueError(f"Output file already exists; refusing to overwrite: {args.output}")
        if args.markdown_output is not None and args.markdown_output.exists():
            raise ValueError(f"Markdown output file already exists; refusing to overwrite: {args.markdown_output}")

        dataset, docs, cases, followups = load_dataset(args.dataset, args.followups)

        if args.mode == "offline":
            report = evaluate_offline(dataset, docs, cases, followups, args.top_k)
        else:
            base_url = validate_base_url(args.base_url)
            token = os.environ.get(args.token_env, "").strip()
            report = evaluate_online(
                args.mode,
                base_url,
                token,
                dataset,
                docs,
                cases,
                followups,
                args.top_k,
                http_opener=http_opener,
                sleeper=sleeper,
                clock=clock,
            )

        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        if args.markdown_output is not None:
            args.markdown_output.parent.mkdir(parents=True, exist_ok=True)
            args.markdown_output.write_text(render_markdown_report(report), encoding="utf-8")

        print(f"RAG evaluation ({args.mode}) wrote report to {args.output}")
        return 0
    except Exception as exc:
        print(f"Evaluation failed: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
