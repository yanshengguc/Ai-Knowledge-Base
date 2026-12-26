# Round 78B 任务契约：P3-5 RAG 检索量化评测基准（离线真算法消融 + 在线复用 CLI）

- 状态：[ ] 待实施
- 对应路线图：`docs/ROADMAP-V2-OPTIMIZATION.md` -> `P3-5`（量化评测基准部分）
- 负责角色：Round 78B RAG Eval Benchmark Implementer（单写者）
- 允许新增文件（严禁修改既有生产代码或 `scripts/test-offline.py`）：
  - `scripts/fixtures/rag-eval-followups.json`（新增）
  - `scripts/evaluate-rag.py`（新增）
  - `scripts/tests/test_rag_evaluation.py`（新增）
  - `src/test/java/com/yansheng/aiknowledgebase/RagOfflineEvalTest.java`（新增，待主控审查后纳入 `scripts/test-offline.py`）
- 严禁触碰：`src/main/**`、`frontend/**`、`pom.xml`、`scripts/test-offline.py`、`src/test/resources/eval/retrieval-cases.json`（保留原基准不动）、真实数据库、任何 `git commit` / `git push` 或外网真实模型调用。
- **核心并发约束**：本任务执行期间**严禁运行 `mvn` / 写入 `target/`**（避免与 78A 并发冲突）；Java 评测单测编写完后由主控统一注册并执行编译与离线测试。

---

## 1. 诚实与严谨性铁律（严禁造假数据）

1. **绝不伪造任何线上模型指标**：离线向量路使用确定性本地 TF-IDF / 字符 n-gram 余弦相似度，报告 `meta.engine` 必须明确标注 `"offline-local-proxy"` 并写明说明（`BM25=chinese-bigram-proxy`, `Vector=local-tfidf-ngram-proxy`, 不代表真实 DashScope `text-embedding-v3` 或 SiliconFlow `bge-reranker-v2-m3` 得分）。
2. **绝不混淆现网算法与候选算法**：必须如实区分：
   - `hybrid_merge_prod`：复刻当前 `RetrievalServiceImpl` 真实混合逻辑（向量距离过滤 + BM25 有序段 `putIfAbsent` 顺序拼接）；
   - `hybrid_rrf_k60`：标注为候选对照实验（Reciprocal Rank Fusion `1 / (60 + rank)`），便于数据驱动评估下一步是否把现网拼接升级为 RRF。
3. **复用项目真实 Golden Dataset**：默认读取 `src/test/resources/eval/retrieval-cases.json`（15 篇文档 + 21 题）并支持通过 `--followups scripts/fixtures/rag-eval-followups.json` 合并多轮追问用例（共 31 题）。

---

## 2. 详细实现规格

### 2.1 `scripts/fixtures/rag-eval-followups.json`
- `schemaVersion: 1`，新增 **10 道多轮追问指代消解用例**（每道题绑定 `src/test/resources/eval/retrieval-cases.json` 中**真实存在**的文档 ID 与关键词，严禁引用不存在文档）。
- 字段：`id`、`task: "followup"`、`history`（1–2 轮 `[{role, content}]`）、`query`（含短问句/指代词的原始追问，如“它和无状态刷新有什么区别？”）、`rewrittenQuery`（人工标注的消解后独立问句，用于离线对比改写前/后检索增益）、`expectDocs`、`expectChunks: [{doc, any: [...]}]`。
- 必须确保每道 `expectChunks` 中的 `any` 关键词在对应文档正文中至少真实命中 1 次。

### 2.2 `scripts/evaluate-rag.py`（纯 Python 标准库，严格对齐 `scripts/evaluate-learning-feedback.py`）
- **安全与工程规范**：
  - 仅用 Python 标准库；`strict_json_loads()` 使用 `object_pairs_hook` 拒绝重复 JSON key。
  - `--output <Path>`：若文件已存在则抛错退出（防止意外覆盖历史评测基准，除非未来显式传 `--overwrite`？按现有 `evaluate-learning-feedback.py` 规则保持**拒绝覆盖**！）。
  - Token 读取：在线模式仅从环境变量 `AKB_TOKEN`（或 `--token-env <VAR>` 指定环境变量名）读取 JWT，**严禁在命令行参数中传明文 JWT，严禁在日志/异常/报告 JSON 中打印或落盘 token**。
  - `--mode`: `offline`（默认，零网络、零凭证读取） | `locate`（调用 `POST {base_url}/api/retrieval/locate`） | `chat`（调用 `POST {base_url}/api/chat`，强制最小间隔限速 `>= 6.2s` 对齐 `10/min` 限流，或测试注入 sleeper）。
- **核心参数**：
  - `--dataset`（默认 `src/test/resources/eval/retrieval-cases.json`）
  - `--followups`（可选，默认空或支持传入 `scripts/fixtures/rag-eval-followups.json`）
  - `--output`（必填，JSON 报告输出路径）
  - `--markdown-output`（可选，同时生成 Markdown 对比汇总表，若已存在同样拒绝覆盖）
  - `--base-url`（在线模式使用，默认 `http://127.0.0.1:8080`，校验 `http://` 或 `https://` 且禁含凭据 userinfo）
  - `--token-env`（默认 `AKB_TOKEN`）
  - `--top-k`（整数 1..10，默认 5）
- **离线评测引擎（`--mode offline`）**：
  - 真实切分文档（对齐 `StructureAwareSplitter` 默认 `chunk_size=500`, `overlap=100` 按段落/标题/句子切块，记录 `doc`, `title`, `chunkIndex`, `content`）。
  - **5 组检索消融 + 父子上下文覆盖增益**：
    1. `bm25_only`：中文 2-gram + 英文/数字词 token BM25（`k1=1.5, b=0.75`）。
    2. `vector_proxy_only`：本地 TF-IDF（word + char 2/3-gram）余弦相似度向量代理（记录距离 `1 - cos`，按升序）。
    3. `hybrid_merge_prod`：对齐现网 `RetrievalServiceImpl`（向量距离 `<= 0.5` 若无则按较低代理阈值或如实记录 `similarityThreshold`，并与 BM25 前 `topK*3` 按 `chunkKey` `putIfAbsent` 拼接）。
    4. `hybrid_rrf_k60`：向量 Top `3K` 与 BM25 Top `3K` 按 Reciprocal Rank Fusion `score = sum(1 / (60 + rank))` 融合降序截断 `topK`。
    5. `hybrid_rrf_k60_tree_boost`：对齐 `RetrievalServiceImpl` 的 `extractKeywords`（长度 ≥ 2，最多 5 词）匹配文档/章节标题作为锚定 chunk，按 `TREE_FALLBACK_ANCHOR_QUOTA = 1` 提权前置。
  - **父子上下文扩展增益（单独指标 `expandedChunkRecall` / `expandedFactHitRate`）**：对 `hybrid_merge_prod` 和 `hybrid_rrf_k60` 的 Top-K 结果分别按 `(doc, chunkIndex ± 1)` 扩展并截断至 `1100` 字（复刻 `MAX_EXPANDED_CONTEXT_LENGTH = 1100`），度量扩展前后 `expectChunks` 命中率与平均上下文字符数。
  - **多轮追问对比（传入 `--followups` 时）**：单独对比 `followup_raw_query` vs `followup_rewritten_query` 在 `hybrid_merge_prod` 与 `hybrid_rrf_k60` 下的指标增益，并统计线索词触发率。
  - **严格指标计算（全部为真数学公式）**：
    - `hitRateAtK`（至少命中 1 个期望文档的题数 / 总题数）
    - `docRecallAtK`（每题命中期望文档数 / 期望文档总数 的宏平均）
    - `mrrAtK`（首个命中期望文档的 `1/rank` 平均）
    - `ndcgAtK`（二元相关性，按 `expectDocs` 计算 `DCG@K / IDCG@K` 平均）
    - `chunkRecallAtK`（仅针对含 `expectChunks` 的题：命中的 `expectChunks` 条数 / 总条数）
    - `chunkMrrAtK`（首个命中任一 `expectChunks` 的 `1/rank` 平均）
    - `avgElapsedMs`、`p95ElapsedMs`
    - 同时按 `format`（`md`/`pdf`）和 `task`（`semantic`/`keyword`/`multi`/`section-locate`/`followup`）输出分组明细。
- **在线模式（`--mode locate` 与 `--mode chat`）**：
  - `locate`：逐题 `POST /api/retrieval/locate` (`{ query, topK }`)，解析 `Result<List<ChunkHitVO>>`（检查 `code == 200`）。
  - `chat`：逐题 `POST /api/chat` (`{ question: query }`)，解析 `Result<ChatResponse>` 中的 `references` 与 `retrievalMeta`（汇总平均 `vectorHits`, `bm25Hits`, `rerankedRate`, `cacheHitRate`, `elapsedMs`）。
  - 输出真实耗时与异常计数（单题失败记录错误类别，绝不泄露 JWT）。

### 2.3 `scripts/tests/test_rag_evaluation.py`（纯 Python `unittest`，零网络）
必须包含真断言覆盖：
1. 重复 JSON key 被 `strict_json_loads` 拒绝；
2. `--output` / `--markdown-output` 文件已存在时拒绝覆盖（exit != 0）；
3. `offline` 模式不读取 `AKB_TOKEN`、不发任何 HTTP 请求，完整跑通 `retrieval-cases.json` + `rag-eval-followups.json`（确认 10 道追问用例的 `expectDocs` 与 `expectChunks` 全部能在语料中真实定位）；
4. 精确手算校验 `hitRateAtK`、`docRecallAtK`、`mrrAtK`、`ndcgAtK`、`chunkRecallAtK`、`chunkMrrAtK` 与 RRF `1/(60+rank)` 排序数学公式；
5. `--mode locate` 与 `--mode chat` 使用 mock HTTP handler 验证 `Authorization: Bearer ...` 头注入、JWT 绝不出现在输出报告/stdout/stderr、`chat` 模式限速参数生效；
6. 报告 `meta.engine` 明确标识 `"offline-local-proxy"` 且包含 `hybrid_merge_prod` 与 `hybrid_rrf_k60` 区分说明。

### 2.4 `src/test/java/com/yansheng/aiknowledgebase/RagOfflineEvalTest.java`（纯离线 Java 探针单测，不运行 `mvn`）
- **禁止** `@SpringBootTest`、`@Tag("integration"|"e2e"|"maintenance")`。
- 直接复用生产类：`StructureAwareSplitter`（真实切分 `retrieval-cases.json`）、`RetrievalServiceImpl`（注入内存 bigram BM25 `ChunkMapper` stub 与确定性代理 `VectorSearchService` stub）、`ChatServiceImpl.shouldRewriteQuery`（反射或同包调用）验证：
  1. `retrieval-cases.json` 15 篇文档经真实 `StructureAwareSplitter` 切分后产出有效切片与 `chunkIndex`；
  2. 真实 `RetrievalServiceImpl.retrieveWithMeta` 在 `hybridEnabled=true`、`treeBoostEnabled=false/true` 下完成检索、`hydrateParentChildContext` 填充 `expandedContent`（长度 `<= 1100`）且 `RetrievalMeta` 字段准确；
  3. 对 `scripts/fixtures/rag-eval-followups.json` 10 道追问用例统计真实 `ChatServiceImpl.shouldRewriteQuery` 触发率（需核对 `ChatServiceImpl.java` 包可见性或通过 `ReflectionTestUtils` 调用真实私有方法，不改生产代码！）。
- 注意：**本任务严禁运行 `mvn` 命令，严禁改动 `scripts/test-offline.py`**；由主控在 78A 完成后统一注册到 `OFFLINE_TESTS` 并执行编译验证。
