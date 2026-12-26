# Round 73A 任务契约：多轮追问指代消解（P1-1 Query Rewrite）与检索透明元数据（P1-4 RetrievalMeta）后端实现

- **任务身份**：`run_id=sprint-20261222-73a-dev` / `task_id=FEAT-73A` / `revision=1` / `dispatch_id=73a-query-rewrite-meta-backend-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`（当前唯一写者）
- **状态**：`[x]` 已完成（独立复核 PASS + 主控全量离线 80 类 / 735 项回归通过）

## 用户目标与验收边界

1. **P1-1 多轮追问指代消解（Query Rewrite）**：
   - 在 `GenerationService` 新增 `default String generateWithSystem(String systemPrompt, String userPrompt, BiConsumer<Long, Long> onUsage)`，在 `GenerationServiceImpl` 中使用独立 `systemPrompt` 替代 RAG `SYSTEM_PROMPT`（避免 RAG 拒答规则劫持改写），且改写调用不走 3 次长退避重试（仅单次轻量请求或最小重试），保障追问响应迅速。
   - 在 `ChatServiceImpl` 中调整顺序：**先取 `historyService.getHistory(userId)`**，再判断是否触发轻量改写：
     - **触发启发式**：`history` 非空且至少含一条非空内容，AND 原问题非空且长度 `<= 120`，AND（原问题长度 `<= 28` OR 命中常见中英文指代/追问词，如 `它/他/她/这个/那个/这些/那些/上述/上面/前面/刚才/刚刚/继续/展开/再说说/第二个/第一个/前者/后者/区别/对比/为什么/详细/举个例子/举例/补充` 或英文词边界 `it/this/that/they/them/former/latter/above/more/further/elaborate/example`）；
     - 仅截取最近 2 轮（至多 4 条）历史消息拼入极简改写 prompt，要求只输出 1 句独立检索问句、不回答问题、不加引号或解释；
     - **取消与异常安全**：改写前先调 `run.checkActive()`；捕获异常时，若为 `CancellationException` 或 `Thread.currentThread().isInterrupted()` 或 `"stopped".equals(run.status())`，直接抛出 `CancellationException` 中断本轮；其他异常（含 `generateWithSystem` 返回 `null`）静默降级回退原 `question`；
     - **结果兜底**：去除首尾空白/引号/换行后，若为空、长度 `> 200`、或含明显拒答串（如 `"未找到相关信息"`），回退原 `question`；
     - 改写成功的 `retrievalQuery` 仅用于本次 `retrievalService` 检索与 `appendWebSearchContext`；`promptService.buildChatPrompt`、`historyService.append` 与 `longTermMemoryService.remember` **一律保留原始 `question`**；
     - 同步通过 `(p, c) -> { if (userId != null) tokenUsageService.recordChat(userId, p, c); }` 计入 Token 用量；不修改 `ChatServiceImpl` 8 参构造器签名。

2. **P1-4 检索透明元数据（`RetrievalMeta` + `RetrievalOutcome` + SSE `event:meta`）**：
   - 新增 `src/main/java/com/yansheng/aiknowledgebase/vo/RetrievalMeta.java`（字段：`vectorHits`, `bm25Hits`, `reranked`, `treeBoostHits`, `finalCount`, `cacheHit`, `scopedCount`, `elapsedMs`, `rewrittenQuery`）与 `RetrievalOutcome.java`（含 `List<SearchResult> results` + `RetrievalMeta meta`）。
   - `RetrievalService` 保留原 `retrieveTopK(String)` 与 `retrieveTopK(String, List<Long>)` 100% 兼容，新增 `default RetrievalOutcome retrieveWithMeta(String queryText, List<Long> knowledgeIds)`；`RetrievalServiceImpl` 覆写 `retrieveWithMeta` 采集真实耗时、向量命中数、BM25 命中数、重排标记、树锚定命中数、缓存命中标记、范围书目数与最终条数，`retrieveTopK` 委托 `retrieveWithMeta(...).results()`。
   - **Mockito 兼容性**：`ChatServiceImpl` 调用 `retrievalService.retrieveWithMeta(...)` 时若返回 `null`（既有单测只 stub 了 `retrieveTopK`），自动回退调 `retrieveTopK(...)` 并基于结果数与耗时构建基础 `RetrievalMeta`，保证所有既有单测零破坏。
   - **零破坏 SSE `event:meta` 透传**：
     - 在 `ChatRun` 上新增可选 `onMeta(Consumer<Object>)` / `emitMeta(Object)` 回调（不改动 `ChatService` 既有 6 参/7 参签名，100% 兼容 `ChatRunControllerTest`）；
     - `ChatController.stream` 注册 `scope.onMeta(meta -> safeSend(emitter, scope, SseEmitter.event().name("meta").data(meta)))`；
     - `ChatServiceImpl` 在 `buildChatContext` 完成并写入 `rewrittenQuery`（仅当与原问题不同时设置）后，开流/进入 Agent 执行前通过 `run.commit(() -> run.emitMeta(ctx.meta()))` 推送 `event:meta`；
     - `ChatResponse` 保留原 2 参构造器，新增可选字段 `retrievalMeta`（getter/setter），在 `ChatServiceImpl.ask` 中填充。

3. **新增专项离线单测并纳入白名单**：
   - 新增 `src/test/java/com/yansheng/aiknowledgebase/QueryRewriteAndMetaTest.java` 并加入 `scripts/test-offline.py` 的 `OFFLINE_TESTS`；
   - 覆盖：
     - 独立清晰长问题 / 无历史时不触发 `generateWithSystem`（0 额外 LLM 开销）；
     - 有历史 + 短追问/指代词触发 `generateWithSystem`，用改写问句检索、原文建 Prompt 与存历史，并把 `rewrittenQuery` 写入 `RetrievalMeta`；
     - 改写抛出普通异常 / 返回空白 / 返回拒答串 / 超长时静默回退原问句且 `rewrittenQuery == null`；
     - 改写前或改写中被取消/中断抛出 `CancellationException`，不启动主生成且不写历史；
     - `RetrievalServiceImpl.retrieveWithMeta` 真实统计 `vectorHits`、`bm25Hits`、`reranked`、`cacheHit`、`scopedCount`、`finalCount`、`elapsedMs`（含缓存命中 `cacheHit=true` 与空文件书目 `finalCount=0`）；
     - `ChatController.stream` SSE 推送 `event:meta` 且不破坏 `event:refs` 与取消守卫。

## 允许写入文件

- `src/main/java/com/yansheng/aiknowledgebase/vo/RetrievalMeta.java`（新增）
- `src/main/java/com/yansheng/aiknowledgebase/vo/RetrievalOutcome.java`（新增）
- `src/main/java/com/yansheng/aiknowledgebase/vo/ChatResponse.java`
- `src/main/java/com/yansheng/aiknowledgebase/common/chat/ChatRun.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/GenerationService.java` & `src/main/java/com/yansheng/aiknowledgebase/service/impl/GenerationServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/RetrievalService.java` & `src/main/java/com/yansheng/aiknowledgebase/service/impl/RetrievalServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/impl/ChatServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/controller/ChatController.java`
- `src/test/java/com/yansheng/aiknowledgebase/QueryRewriteAndMetaTest.java`（新增）
- `scripts/test-offline.py`

## 验证命令

- `python scripts/test-offline.py --test QueryRewriteAndMetaTest,ChatScopeAndInlineCitationTest,ChatCancellationTest,ChatRunControllerTest,RetrievalServiceImplTest,RetrievalCacheVisibilityTest,RetrievalServiceTreeBoostTest,ChatAndRetrievalAuthGuardTest,ToolLlmMcpAndControllerGuardTest`
- 不触碰 `frontend/`、数据库或线上环境，不执行 git commit。
