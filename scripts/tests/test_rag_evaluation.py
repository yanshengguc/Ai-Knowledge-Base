"""Unit tests for scripts/evaluate-rag.py (pure offline, zero external network)."""
from contextlib import redirect_stderr, redirect_stdout
import importlib.util
import io
import json
import math
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import urllib.error

ROOT = Path(__file__).resolve().parents[2]
EVAL_SCRIPT = ROOT / "scripts/evaluate-rag.py"
DATASET_PATH = ROOT / "src/test/resources/eval/retrieval-cases.json"
FOLLOWUPS_PATH = ROOT / "scripts/fixtures/rag-eval-followups.json"

spec = importlib.util.spec_from_file_location("evaluate_rag", EVAL_SCRIPT)
eval_rag = importlib.util.module_from_spec(spec)
spec.loader.exec_module(eval_rag)


class _FakeHttpResponse:
    def __init__(self, payload_obj):
        self._raw = json.dumps(payload_obj, ensure_ascii=False).encode("utf-8")

    def read(self):
        return self._raw

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        return False


class RagEvaluationTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.tmp_dir = Path(self.tmp.name)

    def test_duplicate_json_keys_are_rejected(self):
        with self.assertRaises(ValueError):
            eval_rag.strict_json_loads('{"a": 1, "a": 2}')
        with self.assertRaises(ValueError):
            eval_rag.strict_json_loads('{"outer": {"k": 1, "k": 2}}')

        dup_file = self.tmp_dir / "dup.json"
        dup_file.write_text('{"docs": [], "docs": []}', encoding="utf-8")
        out_file = self.tmp_dir / "out.json"
        err = io.StringIO()
        with redirect_stderr(err):
            code = eval_rag.main(["--dataset", str(dup_file), "--output", str(out_file)])
        self.assertNotEqual(0, code)
        self.assertFalse(out_file.exists())

    def test_refuses_to_overwrite_existing_output_and_markdown_output(self):
        existing_json = self.tmp_dir / "existing.json"
        existing_json.write_text('{"keep": true}', encoding="utf-8")
        err = io.StringIO()
        with redirect_stderr(err):
            code = eval_rag.main(["--output", str(existing_json)])
        self.assertNotEqual(0, code)
        self.assertEqual('{"keep": true}', existing_json.read_text(encoding="utf-8"))

        fresh_json = self.tmp_dir / "fresh.json"
        existing_md = self.tmp_dir / "existing.md"
        existing_md.write_text("# keep\n", encoding="utf-8")
        err2 = io.StringIO()
        with redirect_stderr(err2):
            code2 = eval_rag.main(["--output", str(fresh_json), "--markdown-output", str(existing_md)])
        self.assertNotEqual(0, code2)
        self.assertFalse(fresh_json.exists())
        self.assertEqual("# keep\n", existing_md.read_text(encoding="utf-8"))

    def test_offline_mode_reads_no_token_makes_no_http_and_validates_followups(self):
        dataset = eval_rag.strict_json_loads(DATASET_PATH.read_text(encoding="utf-8"))
        followups = eval_rag.strict_json_loads(FOLLOWUPS_PATH.read_text(encoding="utf-8"))
        docs_by_id = {d["id"]: d for d in dataset["docs"]}

        self.assertEqual(15, len(docs_by_id))
        self.assertEqual(21, len(dataset["cases"]))
        self.assertEqual(10, len(followups["cases"]))

        # Verify every follow-up case references real docs & verbatim keywords in doc content
        for fc in followups["cases"]:
            self.assertEqual("followup", fc["task"])
            self.assertTrue(1 <= len(fc["history"]) <= 4)
            self.assertTrue(fc["rewrittenQuery"].strip())
            for doc_id in fc["expectDocs"]:
                self.assertIn(doc_id, docs_by_id)
            for ec in fc["expectChunks"]:
                content = docs_by_id[ec["doc"]]["content"]
                for kw in ec["any"]:
                    self.assertIn(kw, content, f"{fc['id']} keyword {kw!r} missing in {ec['doc']}")

        out_json = self.tmp_dir / "offline-report.json"
        out_md = self.tmp_dir / "offline-report.md"
        out = io.StringIO()
        err = io.StringIO()
        with patch.dict(os.environ, {}, clear=True), \
             patch("urllib.request.urlopen", side_effect=AssertionError("Offline mode must not call urlopen")):
            with redirect_stdout(out), redirect_stderr(err):
                code = eval_rag.main([
                    "--mode", "offline",
                    "--dataset", str(DATASET_PATH),
                    "--followups", str(FOLLOWUPS_PATH),
                    "--output", str(out_json),
                    "--markdown-output", str(out_md),
                    "--top-k", "5",
                ])

        self.assertEqual(0, code, err.getvalue())
        report = eval_rag.strict_json_loads(out_json.read_text(encoding="utf-8"))
        meta = report["meta"]
        self.assertEqual("offline", meta["mode"])
        self.assertEqual("offline-local-proxy", meta["engine"])
        self.assertIn("chinese-bigram-proxy", meta["engineNote"])
        self.assertIn("local-tfidf-ngram-proxy", meta["engineNote"])
        self.assertIn("hybrid_merge_prod", meta["algorithms"])
        self.assertIn("hybrid_rrf_k60", meta["algorithms"])
        self.assertNotEqual(meta["algorithms"]["hybrid_merge_prod"], meta["algorithms"]["hybrid_rrf_k60"])
        self.assertEqual(31, meta["caseCount"])
        self.assertEqual(10, meta["followupCount"])

        for strat in ("bm25_only", "vector_proxy_only", "hybrid_merge_prod", "hybrid_rrf_k60", "hybrid_rrf_k60_tree_boost"):
            self.assertIn(strat, report["strategies"])
            self.assertEqual(31, report["strategies"][strat]["overall"]["caseCount"])
            self.assertIn("md", report["strategies"][strat]["byFormat"])
            self.assertIn("pdf", report["strategies"][strat]["byFormat"])
            self.assertIn("followup", report["strategies"][strat]["byTask"])

        self.assertIn("hybrid_merge_prod", report["parentChildExpansionGain"])
        self.assertIn("hybrid_rrf_k60", report["parentChildExpansionGain"])
        fc_cmp = report["followupComparison"]
        self.assertEqual(10, fc_cmp["caseCount"])
        self.assertEqual(1.0, fc_cmp["cueTriggerRate"])
        self.assertTrue(out_md.exists())
        self.assertIn("hybrid_merge_prod", out_md.read_text(encoding="utf-8"))

    def test_hand_calculated_metrics_and_rrf_math(self):
        # 1) Hand-calculated doc & chunk metrics (K=3)
        # Case expects doc_a and doc_b; returned chunks are [doc_x, doc_a(hit1), doc_b(hit2)]
        case = {
            "id": "m_test",
            "expectDocs": ["doc_a", "doc_b"],
            "expectChunks": [
                {"doc": "doc_a", "any": ["alpha"]},
                {"doc": "doc_b", "any": ["beta"]},
            ],
        }
        hits = [
            {"doc": "doc_x", "content": "unrelated"},
            {"doc": "doc_a", "content": "contains alpha"},
            {"doc": "doc_b", "content": "missing keyword"},
        ]
        m = eval_rag.compute_case_metrics(case, hits, top_k=3)
        self.assertEqual(1.0, m["hitAny"])
        self.assertAlmostEqual(1.0, m["docRecall"], places=6)
        self.assertAlmostEqual(0.5, m["mrr"], places=6)  # first expected doc at rank 2 -> 1/2
        expected_dcg = (1.0 / math.log2(2 + 1)) + (1.0 / math.log2(3 + 1))
        expected_idcg = (1.0 / math.log2(1 + 1)) + (1.0 / math.log2(2 + 1))
        self.assertAlmostEqual(expected_dcg / expected_idcg, m["ndcg"], places=6)
        self.assertAlmostEqual(0.5, m["chunkRecall"], places=6)  # 1 of 2 expectChunks hit
        self.assertAlmostEqual(0.5, m["chunkMrr"], places=6)  # chunk 2 hits doc_a/alpha -> 1/2

        # 2) Hand-calculated RRF k=60 math
        c1 = {"chunkId": 1, "doc": "d1", "content": "c1"}
        c2 = {"chunkId": 2, "doc": "d2", "content": "c2"}
        c3 = {"chunkId": 3, "doc": "d3", "content": "c3"}
        vec_list = [(c1, 0.1), (c2, 0.2)]
        bm25_list = [(c2, 10.0), (c3, 8.0), (c1, 5.0)]
        fused = eval_rag.rrf_fuse(vec_list, bm25_list, k=60, limit=3)
        self.assertEqual([2, 1, 3], [c["chunkId"] for c, _ in fused])
        self.assertAlmostEqual(1.0 / 62.0 + 1.0 / 61.0, fused[0][1], places=10)
        self.assertAlmostEqual(1.0 / 61.0 + 1.0 / 63.0, fused[1][1], places=10)
        self.assertAlmostEqual(1.0 / 62.0, fused[2][1], places=10)

        # 3) Parent-child context cap <= 1100
        expanded = eval_rag.build_expanded_content("P" * 700, "C" * 500, "N" * 700, max_len=1100)
        self.assertIsNotNone(expanded)
        self.assertLessEqual(len(expanded), 1100)
        self.assertIn("C" * 500, expanded)

    def test_online_locate_and_chat_inject_bearer_keep_token_secret_and_enforce_rate_limit(self):
        secret_token = "SECRET-JWT-TOKEN-DO-NOT-LEAK-98765"
        mini_dataset = self.tmp_dir / "mini.json"
        mini_dataset.write_text(json.dumps({
            "meta": {"name": "mini"},
            "docs": [
                {"id": "doc_1", "format": "md", "title": "Doc One", "content": "Redis mutex lock"},
                {"id": "doc_2", "format": "md", "title": "Doc Two", "content": "MySQL explain"},
            ],
            "cases": [
                {"id": "c1", "task": "keyword", "query": "Redis?", "expectDocs": ["doc_1"],
                 "expectChunks": [{"doc": "doc_1", "any": ["mutex"]}]},
                {"id": "c2", "task": "keyword", "query": "MySQL?", "expectDocs": ["doc_2"],
                 "expectChunks": [{"doc": "doc_2", "any": ["explain"]}]},
            ],
        }, ensure_ascii=False), encoding="utf-8")

        # Validate --base-url rejects userinfo and non-http schemes
        bad_out = self.tmp_dir / "bad.json"
        with patch.dict(os.environ, {"AKB_TOKEN": secret_token}):
            err_buf = io.StringIO()
            with redirect_stderr(err_buf):
                self.assertNotEqual(0, eval_rag.main([
                    "--mode", "locate", "--dataset", str(mini_dataset),
                    "--base-url", "http://user:pass@127.0.0.1:8080", "--output", str(bad_out),
                ]))
                self.assertNotIn(secret_token, err_buf.getvalue())

        # Test locate mode
        locate_requests = []

        def locate_opener(req, timeout=60):
            locate_requests.append((req.full_url, dict(req.header_items()), json.loads(req.data.decode("utf-8"))))
            if len(locate_requests) == 1:
                return _FakeHttpResponse({
                    "code": 200,
                    "data": [{"fileId": 10, "fileName": "Doc One", "chunkIndex": 0, "content": "Redis mutex lock", "score": 0.1}],
                })
            raise urllib.error.HTTPError(req.full_url, 500, "Server Error", {}, None)

        locate_out = self.tmp_dir / "locate.json"
        locate_stdout = io.StringIO()
        locate_stderr = io.StringIO()
        with patch.dict(os.environ, {"AKB_TOKEN": secret_token}), \
             redirect_stdout(locate_stdout), redirect_stderr(locate_stderr):
            code = eval_rag.main([
                "--mode", "locate",
                "--dataset", str(mini_dataset),
                "--base-url", "http://127.0.0.1:8080",
                "--output", str(locate_out),
                "--top-k", "3",
            ], http_opener=locate_opener)

        self.assertEqual(0, code)
        self.assertEqual(2, len(locate_requests))
        self.assertTrue(locate_requests[0][0].endswith("/api/retrieval/locate"))
        self.assertEqual(f"Bearer {secret_token}", locate_requests[0][1]["Authorization"])
        self.assertEqual({"query": "Redis?", "topK": 3}, locate_requests[0][2])
        locate_text = locate_out.read_text(encoding="utf-8")
        self.assertNotIn(secret_token, locate_text)
        self.assertNotIn(secret_token, locate_stdout.getvalue())
        self.assertNotIn(secret_token, locate_stderr.getvalue())
        locate_report = eval_rag.strict_json_loads(locate_text)
        self.assertEqual(1, locate_report["meta"]["errorCount"])
        self.assertEqual("HTTPError:500", locate_report["errors"][0]["errorType"])

        # Test chat mode with rate limit sleeper verification
        chat_requests = []
        sleep_calls = []
        fake_now = [100.0]

        def fake_clock():
            return fake_now[0]

        def fake_sleeper(seconds):
            sleep_calls.append(seconds)
            fake_now[0] += seconds

        def chat_opener(req, timeout=60):
            chat_requests.append((req.full_url, dict(req.header_items()), json.loads(req.data.decode("utf-8"))))
            idx = len(chat_requests)
            doc_title = "Doc One" if idx == 1 else "Doc Two"
            snippet = "Redis mutex lock" if idx == 1 else "MySQL explain"
            return _FakeHttpResponse({
                "code": 200,
                "data": {
                    "answer": "ok",
                    "references": [{"fileId": idx, "fileName": doc_title, "chunkIndex": 0, "content": snippet, "score": 0.2}],
                    "retrievalMeta": {
                        "vectorHits": 2,
                        "bm25Hits": 1,
                        "reranked": True,
                        "treeBoostHits": 0,
                        "finalCount": 1,
                        "cacheHit": False,
                        "scopedCount": 0,
                        "elapsedMs": 15,
                        "rewrittenQuery": None,
                    },
                },
            })

        chat_out = self.tmp_dir / "chat.json"
        chat_stdout = io.StringIO()
        chat_stderr = io.StringIO()
        with patch.dict(os.environ, {"CUSTOM_JWT": secret_token}), \
             redirect_stdout(chat_stdout), redirect_stderr(chat_stderr):
            code = eval_rag.main([
                "--mode", "chat",
                "--dataset", str(mini_dataset),
                "--base-url", "https://example.local",
                "--token-env", "CUSTOM_JWT",
                "--output", str(chat_out),
            ], http_opener=chat_opener, sleeper=fake_sleeper, clock=fake_clock)

        self.assertEqual(0, code)
        self.assertEqual(2, len(chat_requests))
        self.assertEqual("Redis?", chat_requests[0][2]["message"])
        self.assertEqual(f"Bearer {secret_token}", chat_requests[0][1]["Authorization"])
        self.assertEqual(1, len(sleep_calls))
        self.assertGreaterEqual(sleep_calls[0], 6.2)

        chat_text = chat_out.read_text(encoding="utf-8")
        self.assertNotIn(secret_token, chat_text)
        self.assertNotIn(secret_token, chat_stdout.getvalue())
        self.assertNotIn(secret_token, chat_stderr.getvalue())
        chat_report = eval_rag.strict_json_loads(chat_text)
        self.assertEqual(1.0, chat_report["results"]["overall"]["hitRateAtK"])
        self.assertEqual(2.0, chat_report["chatRetrievalMeta"]["avgVectorHits"])
        self.assertEqual(1.0, chat_report["chatRetrievalMeta"]["rerankedRate"])


if __name__ == "__main__":
    unittest.main()
