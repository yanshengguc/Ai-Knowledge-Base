#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""DashVector 集群迁移脚本（预写 · 到期应对 · 2026-10-05）

用途：DashVector 免费集群 aikb-free-2026（2026-10-11 19:37:08 到期，到期即释放、数据全删）
     到期后，在 PO 重新申请的免费试用集群上重建两个集合并回灌全部向量。

依赖（执行前先安装）：
    pip install requests pymysql

用法：
    python dashvector-migrate.py \
        --endpoint <新集群endpoint> \
        --api-key <新集群api-key> \
        --dashscope-key <DashScope api-key> \
        --mysql-host <host> --mysql-port 3306 --mysql-user <user> \
        --mysql-password <pwd> --mysql-db ai_knowledge_base \
        --memory-backup <long_term_memory-2026-10-05.json>

    # 先空跑：本地备份预检 + 指定 MySQL 的只读查询，不调用 embedding 或向量 API
    python dashvector-migrate.py ... --dry-run

    # 密钥优先由 DASHVECTOR_API_KEY / DASHSCOPE_API_KEY / MYSQL_PASSWORD 环境变量提供
    # 离线回归（不连接服务）：python -m unittest discover -s scripts/tests -v

范围：
    1) 建集合 knowledge_chunk_vector（1024 维 cosine）+ long_term_memory（1024 维 cosine）
    2) 从 MySQL knowledge_chunk 读全部 chunk，用 DashScope text-embedding-v3 重嵌入，
       以 chunk.id 为主键 upsert（fields: file_id / content）
    3) 从备份 JSON 恢复长期记忆（按 content 重嵌入，fields: user_id / content / created_at）

对齐口径（与线上一致，勿改）：
    - 集合名 / 维度 / metric：knowledge_chunk_vector 1024 cosine；long_term_memory 1024 cosine
    - 向量主键：chunk 用 str(chunk.id)；记忆用备份里的 id（形如 <userId>_<timestamp>）
    - 向量文本：chunk.content（原样）；embedding 用 text-embedding-v3 + text_type=document + 1024 维
    - DashVector REST：upsert = POST /v1/collections/{c}/docs/upsert；建集合 = POST /v1/collections；
      鉴权 header = dashvector-auth-token

注意：
    - 全程只写新集群，不触碰旧集群、不改生产库 / 生产配置。
    - 回灌完成后须人工改 /etc/aikb/aikb.env 的 DASHVECTOR_ENDPOINT / DASHVECTOR_API_KEY 并重启 aikb。
    - upsert 按主键覆盖；部分失败可核对后使用同一份源快照重跑。
      若目标包含源快照之外的旧 ID，总数校验会失败，不自动删除；需人工确认迁移范围。
    - 先预检全部源数据，再创建集合；任何失败退出非零，禁止切换生产配置。
    - 仅统计/源 ID/fields 一致不足以证明召回质量，真实召回与跨用户隔离须另外验证。

已核对官方 REST 契约（2026-10-07；未连接真实服务）：
    https://help.aliyun.com/zh/document_detail/2510298.html  list collections
    https://help.aliyun.com/zh/document_detail/2510294.html  describe collection
    https://help.aliyun.com/zh/document_detail/2510320.html  upsert / DocOpResult
    https://help.aliyun.com/zh/document_detail/2510324.html  get docs by IDs
    https://help.aliyun.com/zh/document_detail/2510262.html  stats / status 数据类型
    https://help.aliyun.com/zh/model-studio/text-embedding-synchronous-api  v3 batch <= 10
"""
import argparse
import json
import math
import os
import re
import sys
import time

import pymysql
import requests

DASHSCOPE_EMBED_URL = "https://dashscope.aliyuncs.com/api/v1/services/embeddings/text-embedding/text-embedding"
EMBED_MODEL = "text-embedding-v3"
EMBED_DIM = 1024
CHUNK_COLLECTION = "knowledge_chunk_vector"
MEMORY_COLLECTION = "long_term_memory"
UPSERT_SUB_BATCH = 20  # 单次 REST upsert 条数
MAX_EMBED_BATCH = 10  # text-embedding-v3 官方单次最多 10 条
READY_ATTEMPTS = 12


def validate_chunks(chunks):
    if not isinstance(chunks, (list, tuple)):
        raise ValueError("chunk 源记录必须是列表")
    seen = set()
    for index, row in enumerate(chunks):
        if (not isinstance(row, dict) or type(row.get("id")) is not int or row["id"] <= 0
                or type(row.get("file_id")) is not int or row["file_id"] <= 0
                or not isinstance(row.get("content"), str) or not row["content"].strip()):
            raise ValueError("chunk 第 %d 条必需字段缺失或类型错误" % index)
        if row["id"] in seen:
            raise ValueError("chunk 存在重复 ID")
        seen.add(row["id"])
    return chunks


def load_memories(path):
    with open(path, "r", encoding="utf-8") as backup_file:
        try:
            backup = json.load(backup_file)
        except (ValueError, UnicodeError):
            raise ValueError("长期记忆备份不是有效 UTF-8 JSON") from None
    if not isinstance(backup, dict) or not isinstance(backup.get("docs"), list):
        raise ValueError("长期记忆备份必须包含 docs 列表（允许显式空列表）")
    if "code" in backup and (type(backup["code"]) is not int or backup["code"] != 0):
        raise ValueError("长期记忆备份标记为导出失败")
    src = backup["docs"]
    if "count" in backup and (type(backup["count"]) is not int or backup["count"] != len(src)):
        raise ValueError("长期记忆备份 count 与 docs 数量不符")
    seen = set()
    for index, doc in enumerate(src):
        if not isinstance(doc, dict):
            raise ValueError("长期记忆第 %d 条结构错误" % index)
        identifier, fields = doc.get("id"), doc.get("fields")
        if (not isinstance(identifier, str) or not identifier.strip()
                or identifier != identifier.strip() or "," in identifier
                or not isinstance(fields, dict)
                or type(fields.get("user_id")) is not int or fields["user_id"] <= 0
                or type(fields.get("created_at")) is not int or fields["created_at"] < 0
                or not isinstance(fields.get("content"), str) or not fields["content"].strip()):
            raise ValueError("长期记忆第 %d 条必需字段缺失或类型错误" % index)
        if identifier in seen:
            raise ValueError("长期记忆备份存在重复 ID")
        seen.add(identifier)
    return src


def validate_batch(batch):
    if type(batch) is not int or not 1 <= batch <= MAX_EMBED_BATCH:
        raise ValueError("embed-batch 必须为 1 到 10")


def dv_headers(api_key):
    return {"dashvector-auth-token": api_key, "Content-Type": "application/json"}


def response_json(response, label):
    """Fail without echoing request credentials or provider response bodies."""
    if not 200 <= response.status_code < 300:
        raise RuntimeError("%s HTTP 失败: status=%s" % (label, response.status_code))
    try:
        data = response.json()
    except ValueError:
        raise RuntimeError("%s 返回非 JSON" % label) from None
    if not isinstance(data, dict):
        raise RuntimeError("%s 返回 JSON 结构错误" % label)
    return data


def require_dv_success(data, label):
    if type(data.get("code")) is not int or data["code"] != 0:
        raise RuntimeError("%s 顶层失败或缺失 code" % label)
    return data


def dv_create_collection(endpoint, api_key, name, dimension):
    url = "https://%s/v1/collections" % endpoint
    data = require_dv_success(response_json(requests.get(url, headers=dv_headers(api_key), timeout=60), "list"), "list")
    names = data.get("output")
    if not isinstance(names, list) or any(not isinstance(item, str) for item in names):
        raise RuntimeError("list Collection 结果结构错误")
    if name not in names:
        body = {"name": name, "dimension": dimension, "metric": "cosine", "dtype": "FLOAT"}
        require_dv_success(response_json(requests.post(url, headers=dv_headers(api_key), json=body, timeout=60), "create"), "create")
    # Official REST describe schema: dimension/dtype/metric/status, default partition.
    for attempt in range(READY_ATTEMPTS):
        data = require_dv_success(response_json(requests.get(url + "/" + name, headers=dv_headers(api_key), timeout=60), "describe"), "describe")
        meta = data.get("output")
        if (not isinstance(meta, dict) or meta.get("name") != name
                or type(meta.get("dimension")) is not int or meta["dimension"] != dimension
                or meta.get("metric") != "cosine" or meta.get("dtype") != "FLOAT"):
            raise RuntimeError("Collection schema 不匹配；禁止自动删除或重建")
        partitions = meta.get("partitions")
        partition_status = partitions.get("default") if isinstance(partitions, dict) else None
        if meta.get("status") == "SERVING" and partition_status == "SERVING":
            print("[create] %s schema 匹配且 SERVING" % name)
            return True
        if (meta.get("status") not in ("INITIALIZED", "SERVING")
                or partition_status not in ("INITIALIZED", "SERVING")):
            raise RuntimeError("Collection 或默认分区不在可服务/初始化状态")
        if attempt + 1 < READY_ATTEMPTS:
            time.sleep(2)
    raise RuntimeError("Collection 在有限等待内未达到 SERVING")


def dv_upsert_batch(endpoint, api_key, collection, docs):
    url = "https://%s/v1/collections/%s/docs/upsert" % (endpoint, collection)
    data = response_json(requests.post(url, headers=dv_headers(api_key), json={"docs": docs}, timeout=120), "upsert")
    require_dv_success(data, "upsert")
    out = data.get("output")
    if not isinstance(out, list) or len(out) != len(docs):
        raise RuntimeError("upsert 逐条结果缺失或数量不符")
    expected = {d["id"] for d in docs}
    acknowledged = set()
    for item in out:
        if (not isinstance(item, dict) or type(item.get("code")) is not int
                or item["code"] != 0 or not isinstance(item.get("id"), str)
                or item["id"] not in expected or item["id"] in acknowledged):
            raise RuntimeError("upsert 逐条结果失败、重复或 ID 不符")
        acknowledged.add(item["id"])
    return data


def dv_stats(endpoint, api_key, collection):
    url = "https://%s/v1/collections/%s/stats" % (endpoint, collection)
    return require_dv_success(response_json(requests.get(url, headers=dv_headers(api_key), timeout=60), "stats"), "stats")


def verify_collection(endpoint, api_key, collection, docs):
    """Exact total plus every source ID and field, using official stats/get-docs APIs.

    A mismatch fails safely; this does not establish semantic recall quality.
    """
    stats = dv_stats(endpoint, api_key, collection)
    output = stats.get("output")
    count = output.get("total_doc_count") if isinstance(output, dict) else None
    if not ((type(count) is int and count >= 0) or (isinstance(count, str) and re.fullmatch(r"[0-9]+", count))):
        raise RuntimeError("stats total_doc_count 缺失或类型错误")
    if int(count) != len(docs):
        raise RuntimeError("%s 数量不符：期望 %d，实际 %d" % (collection, len(docs), int(count)))
    url = "https://%s/v1/collections/%s/docs" % (endpoint, collection)
    for offset in range(0, len(docs), UPSERT_SUB_BATCH):
        batch = docs[offset:offset + UPSERT_SUB_BATCH]
        ids = [doc["id"] for doc in batch]
        data = require_dv_success(response_json(requests.get(url, headers=dv_headers(api_key),
                                   params={"ids": ",".join(ids)}, timeout=60), "get-docs"), "get-docs")
        retrieved = data.get("output")
        if not isinstance(retrieved, dict) or set(retrieved) != set(ids):
            raise RuntimeError("%s 回读 ID 缺失或不符" % collection)
        for expected in batch:
            actual = retrieved[expected["id"]]
            if (not isinstance(actual, dict) or actual.get("id") != expected["id"]
                    or not isinstance(actual.get("fields"), dict)
                    or any(actual["fields"].get(key) != value or type(actual["fields"].get(key)) is not type(value)
                           for key, value in expected["fields"].items())):
                raise RuntimeError("%s 回读字段与源数据不一致" % collection)
    print("[verify] %s 数量、全部源 ID 与 fields 核对通过 (%d 条)" % (collection, len(docs)))


def embed_texts(dashscope_key, texts, text_type="document"):
    if not texts:
        return []
    validate_batch(len(texts))
    headers = {"Authorization": "Bearer %s" % dashscope_key, "Content-Type": "application/json"}
    body = {
        "model": EMBED_MODEL,
        "input": {"texts": texts},
        "parameters": {"text_type": text_type, "dimension": EMBED_DIM},
    }
    data = response_json(requests.post(DASHSCOPE_EMBED_URL, headers=headers, json=body, timeout=120), "embedding")
    if data.get("code"):
        raise RuntimeError("embedding 顶层失败")
    output = data.get("output")
    out = output.get("embeddings") if isinstance(output, dict) else None
    if not isinstance(out, list) or len(out) != len(texts):
        raise RuntimeError("embedding 结果数量不符")
    vectors = [None] * len(texts)
    for item in out:
        if not isinstance(item, dict):
            raise RuntimeError("embedding 条目结构错误")
        index = item.get("text_index")
        if type(index) is not int or not 0 <= index < len(texts) or vectors[index] is not None:
            raise RuntimeError("embedding text_index 缺失、重复或越界")
        value = item.get("embedding")
        if (not isinstance(value, list) or len(value) != EMBED_DIM
                or any(type(x) not in (int, float) or not math.isfinite(x) for x in value)):
            raise RuntimeError("embedding 向量维度错误或包含非有限数字")
        vectors[index] = value
    return vectors


def embed_in_batches(dashscope_key, texts, batch):
    validate_batch(batch)
    vectors = []
    for i in range(0, len(texts), batch):
        vectors.extend(embed_texts(dashscope_key, texts[i:i + batch]))
    return vectors


def fetch_chunks(cfg):
    conn = pymysql.connect(host=cfg["host"], port=cfg["port"], user=cfg["user"],
                           password=cfg["password"], database=cfg["db"],
                           charset="utf8mb4", cursorclass=pymysql.cursors.DictCursor)
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT id, file_id, content FROM knowledge_chunk ORDER BY id")
            return cur.fetchall()
    finally:
        conn.close()


def write_docs(endpoint, api_key, collection, docs, dry_run, label):
    if dry_run:
        print("[dry-run] %s: 跳过写入 %d 条" % (label, len(docs)))
        return
    for i in range(0, len(docs), UPSERT_SUB_BATCH):
        dv_upsert_batch(endpoint, api_key, collection, docs[i:i + UPSERT_SUB_BATCH])
    print("[%s] 已写入 %d 条" % (label, len(docs)))


def restore_chunks(args, chunks):
    validate_batch(args.embed_batch)
    validate_chunks(chunks)
    if args.dry_run:
        print("[dry-run] chunk: 本地检查 %d 条，跳过 embedding 和写入" % len(chunks))
        return
    expected = []
    for i in range(0, len(chunks), args.embed_batch):
        batch = chunks[i:i + args.embed_batch]
        texts = [c["content"] for c in batch]
        vectors = embed_texts(args.dashscope_key, texts)
        docs = []
        for index, c in enumerate(batch):
            docs.append({
                "id": str(c["id"]),
                "vector": vectors[index],
                "fields": {"file_id": c["file_id"], "content": c["content"]},
            })
        write_docs(args.endpoint, args.api_key, CHUNK_COLLECTION, docs, False, "chunk")
        expected.extend({"id": doc["id"], "fields": doc["fields"]} for doc in docs)
        print("[chunk] 已嵌入 %d/%d" % (min(i + args.embed_batch, len(chunks)), len(chunks)))
    return expected


def restore_memories(args, src=None):
    validate_batch(args.embed_batch)
    if src is None:
        src = load_memories(args.memory_backup)
    if args.dry_run:
        print("[dry-run] memory: 本地检查 %d 条，跳过 embedding 和写入" % len(src))
        return
    if not src:
        print("[memory] 备份无 docs，跳过")
        return []
    expected = []
    for offset in range(0, len(src), args.embed_batch):
        batch = src[offset:offset + args.embed_batch]
        vectors = embed_texts(args.dashscope_key, [d["fields"]["content"] for d in batch])
        docs = [{"id": d["id"], "vector": vectors[index],
                 "fields": {key: d["fields"][key] for key in ("user_id", "content", "created_at")}}
                for index, d in enumerate(batch)]
        write_docs(args.endpoint, args.api_key, MEMORY_COLLECTION, docs, False, "memory")
        expected.extend({"id": doc["id"], "fields": doc["fields"]} for doc in docs)
    return expected


def main():
    p = argparse.ArgumentParser(description="DashVector 集群迁移（建集合 + 回灌 chunk 向量 + 恢复长期记忆）")
    p.add_argument("--endpoint", required=True, help="新集群 endpoint（不含 https://）")
    p.add_argument("--api-key", default=os.getenv("DASHVECTOR_API_KEY"), help="新集群 key（优先用环境变量 DASHVECTOR_API_KEY）")
    p.add_argument("--dashscope-key", default=os.getenv("DASHSCOPE_API_KEY"), help="DashScope key（优先用环境变量 DASHSCOPE_API_KEY）")
    p.add_argument("--mysql-host", required=True)
    p.add_argument("--mysql-port", type=int, default=3306)
    p.add_argument("--mysql-user", required=True)
    p.add_argument("--mysql-password", default=os.getenv("MYSQL_PASSWORD"), help="MySQL 密码（可用环境变量 MYSQL_PASSWORD）")
    p.add_argument("--mysql-db", default="ai_knowledge_base")
    p.add_argument("--memory-backup", required=True, help="长期记忆备份 JSON 路径")
    p.add_argument("--embed-batch", type=int, default=10, help="单次 embedding 文本数，1 到 10（默认 10）")
    p.add_argument("--dry-run", action="store_true", help="本地预检与 MySQL 只读查询，不调用 embedding/向量服务")
    args = p.parse_args()
    try:
        validate_batch(args.embed_batch)
    except ValueError as error:
        p.error(str(error))
    if (not re.fullmatch(r"[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?", args.endpoint)
            or ".." in args.endpoint):
        p.error("endpoint 只能填写集群主机名，不含协议、端口、路径、凭据")
    if not 1 <= args.mysql_port <= 65535:
        p.error("mysql-port 必须为 1 到 65535")
    if args.mysql_password is None:
        p.error("请提供 --mysql-password 或 MYSQL_PASSWORD")
    if not args.dry_run and (not args.api_key or not args.dashscope_key):
        p.error("真实恢复需要 DashVector 和 DashScope API key（可用环境变量）")

    print("== 1/4 源数据预检 ==")
    memories = load_memories(args.memory_backup)
    chunks = fetch_chunks({
        "host": args.mysql_host, "port": args.mysql_port, "user": args.mysql_user,
        "password": args.mysql_password, "db": args.mysql_db,
    })
    validate_chunks(chunks)
    print("[source] chunk=%d，memory=%d（唯一 ID 与必需字段已校验）" % (len(chunks), len(memories)))
    if args.dry_run:
        print("[dry-run] 完成源预检，未调用 embedding 或任何 DashVector API")
        return

    print("== 2/4 建集合 ==")
    if not dv_create_collection(args.endpoint, args.api_key, CHUNK_COLLECTION, EMBED_DIM):
        sys.exit(1)
    if not dv_create_collection(args.endpoint, args.api_key, MEMORY_COLLECTION, EMBED_DIM):
        sys.exit(1)

    print("== 3/4 回灌 chunk 向量 ==")
    chunk_docs = restore_chunks(args, chunks)

    print("== 4/4 恢复长期记忆 ==")
    memory_docs = restore_memories(args, memories)

    print("== 复核 ==")
    verify_collection(args.endpoint, args.api_key, CHUNK_COLLECTION, chunk_docs)
    verify_collection(args.endpoint, args.api_key, MEMORY_COLLECTION, memory_docs)
    print("恢复与源数据核对完成。后续先验证向量/记忆召回与用户隔离，再保存配置回滚点并切换生产。")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, RuntimeError, OSError, requests.RequestException, pymysql.MySQLError) as error:
        # Some provider/DB exceptions include secrets or text: only our validation errors are safe to print.
        detail = str(error) if type(error) in (ValueError, RuntimeError) else type(error).__name__
        print("[失败] %s；恢复未完成，禁止切换生产配置。可核对后按原 ID 重跑。" % detail, file=sys.stderr)
        sys.exit(1)
