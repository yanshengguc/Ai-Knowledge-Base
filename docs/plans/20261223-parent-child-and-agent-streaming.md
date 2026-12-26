# Round 75A 任务契约：零成本父子上下文回填（P1-3）与 Agent 模式真流式输出（P1-5）

- **任务身份**：`run_id=sprint-20261223-75a-dev` / `task_id=FEAT-75A` / `revision=1` / `dispatch_id=75a-parent-child-agent-stream-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`（当前唯一写者）
- **状态**：`[x]` 已完成（独立复核 PASS，纳入全量 82 类 / 760 项离线回归）

## 用户目标与验收边界

### A. P1-3 零成本父子上下文回填（不重切库、不破坏高亮与缓存）
1. **`SearchResult.java`**：
   - 新增 `@JsonIgnore private String expandedContent;`（带 getter/setter），确保 `/api/chat` 与 SSE `event:refs` JSON 序列化仍只输出原始 `content`（不破坏前端引用面板与原文高亮），而 Prompt 构造层可使用扩展上下文。
2. **`ChunkMapper.java` & `ChunkMapper.xml`**：
   - 新增批量按 `(file_id, chunk_index)` 查询用户归属相邻切片的方法（如 `selectByFileChunkPairs(@Param("userId") Long userId, @Param("pairs") List<...> pairs)` 或按 `fileId` 查相邻下标范围）；
   - SQL 必须 `JOIN knowledge_file f ON c.file_id = f.id JOIN knowledge k ON f.knowledge_id = k.id WHERE f.user_id = #{userId} AND k.user_id = #{userId}`（严格用户隔离），且 XML 对空入参有防御保护（如 `<choose><when test="pairs != null and !pairs.isEmpty()">...</when><otherwise>1 = 0</otherwise></choose>`）。
3. **`RetrievalServiceImpl.java`**：
   - 新增 `hydrateParentChildContext(List<SearchResult> results, Long userId)`：
     - **短路零查库约束**：`results == null || results.isEmpty() || userId == null` 或无任何 `(fileId != null && chunkIndex != null)` 条目时直接 return（绝不调用 `chunkMapper`，保障 `RetrievalCacheVisibilityTest` 与 `RetrievalServiceImplTest` 零破坏）；
     - 收集所有合法条目的 `(fileId, chunkIndex - 1)`（当 `chunkIndex > 0`）与 `(fileId, chunkIndex + 1)` 去重后**一次批量查库**；查库返回 null/空或抛异常时静默降级保留 `expandedContent = null`；
     - 对每条结果以原始 `current = content` 为中心，拼接相邻 `prev` 尾部与 `next` 头部（单条上限 `1100` 字符，保留完整 `current`，有邻接时设置 `expandedContent`，且 `SearchResult.content` 原封不动）；
   - 在 **冷检索路径**（`fillFileNames` 之后、`writeCache` 之前）以及 **Redis 缓存命中路径**（`fillFileNames` 之后）均调用 `hydrateParentChildContext(results, userId)`，解决 `@JsonIgnore` 导致缓存命中丢 `expandedContent` 的问题。
4. **`PromptServiceImpl.java` & `PromptServiceImplTest.java`**：
   - `MAX_CONTEXT_LENGTH` 从 `3000` 放宽至 `4500` 以容纳父子上下文；
   - 拼接 `【参考资料】` 时优先取 `expandedContent`（非空且非 blank），否则回退 `content`；
   - 同步更新 `PromptServiceImplTest.shouldStopAppendingWhenAccumulatedLengthExceedsLimit` 测试数据长度与上界断言，并新增 `expandedContent` 优先与 `null` 回退 `content` 断言。

### B. P1-5 Agent 模式真逐字流式输出（零重复 LLM 费用 + 秒级断流取消）
5. **`FunctionCallingService.java` & `FunctionCallingServiceImpl.java`**：
   - 保留既有 1/3/4 参 `execute(...)` 同步 `openAiChatModel.call(...)` 实现不变（100% 兼容 `AgentCancellationTest` 与 `ToolLlmMcpAndControllerGuardTest`）；
   - 新增 5 参流式方法 `String execute(Long userId, String prompt, Consumer<String> onToken, Consumer<ToolTraceEvent> onTool, ChatRun run)`（接口提供 `default` 降级调用 4 参并回调 `onToken`）：
     - `FunctionCallingServiceImpl` 实现中每轮调用 `openAiChatModel.stream(new Prompt(messages, options))`（Spring AI 1.1.2 `OpenAiStreamFunctionCallingHelper` 原生自动合并流式 `tool_calls` delta，同时在纯文本回复轮次即时逐 chunk 发射，零重复 LLM 费用！）；
     - 使用 `BaseSubscriber<ChatResponse>` + `CountDownLatch` + `run.onCancel(subscriber::dispose)` 支持停止按钮秒级断流；
     - 每轮安全收集 `AssistantMessage` 文本与 `toolCalls`、累积最后一条非空 `Usage` 并在本轮流结束后一次性 `recordUsage`；遇到非空 `text` 即时通过 `run.commit(() -> onToken.accept(text))` 推给前端；
     - 本轮流结束后若 `toolCalls` 非空，则依次执行工具、回调 `onTool`、回填 `ToolResponseMessage` 进入下一轮；若无工具调用则结束并返回累积全文（空响应兜底 `"模型未返回有效回答，请稍后重试。"`）；
     - 若流在 `run.isCancelled()` 或线程中断下终止，抛出 `CancellationException`。
6. **`ChatServiceImpl.java` & `ChatScopeAndInlineCitationTest.java`**：
   - `streamAskWithAgent` 中通过 `partial` 累积已吐出片段，调用 5 参 `functionCallingService.execute(userId, prompt, token -> { partial.append(token); onToken.accept(token); }, onTool, run)`（若在测试中 `FunctionCallingService` 被 mock 且只 stub 了 4 参导致 5 参返回 `null` 且 `partial` 为空，注意同步更新 `ChatScopeAndInlineCitationTest` 或做清晰接口适配）；
   - 流式期间已通过 `onToken` 逐字推送时，收尾阶段**不要**再次重复 `onToken.accept(output)`（仅在未曾推过任何 token 时兜底推送一次最终文本），并正常调用 `finishTurn` 保存历史/记忆与推 `refs`。

### C. 新增专项离线单测并纳入白名单
7. 新增 `src/test/java/com/yansheng/aiknowledgebase/ParentChildAndAgentStreamTest.java` 并纳入 `scripts/test-offline.py` 的 `OFFLINE_TESTS`：
   - 覆盖 P1-3：冷检索与 Redis 缓存命中均正确拼接 `prev + current + next` 到 `expandedContent`、`content` 保持原始 500 字切片、`ObjectMapper` 序列化 `SearchResult` 不含 `expandedContent`、单条超 1100 字裁剪保留完整 `current`、空结果与 `chunkIndex == null` 零邻居查库、邻居查库异常静默降级；
   - 覆盖 P1-5：0 轮工具直答逐 chunk 实时回调 `onToken` + 记账；1 轮工具调用合并 `toolCalls` 执行并回调 `onTool` 后第 2 轮逐 chunk 流式吐字；`ChatRun.cancel()` 触发上游 `Flux` 立即 cancel 并抛 `CancellationException`；`ChatServiceImpl.streamAskWithAgent` 不重复推送已流式吐出的 token 且取消后保留半截文本。

## 允许写入文件

- `src/main/java/com/yansheng/aiknowledgebase/entity/SearchResult.java`
- `src/main/java/com/yansheng/aiknowledgebase/mapper/ChunkMapper.java` & `src/main/resources/mapper/ChunkMapper.xml`
- `src/main/java/com/yansheng/aiknowledgebase/service/impl/RetrievalServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/impl/PromptServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/FunctionCallingService.java` & `src/main/java/com/yansheng/aiknowledgebase/service/impl/FunctionCallingServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/impl/ChatServiceImpl.java`
- `src/test/java/com/yansheng/aiknowledgebase/PromptServiceImplTest.java`
- `src/test/java/com/yansheng/aiknowledgebase/ChatScopeAndInlineCitationTest.java`
- `src/test/java/com/yansheng/aiknowledgebase/ParentChildAndAgentStreamTest.java`（新增）
- `scripts/test-offline.py`

## 验证命令

- `python scripts/test-offline.py --test ParentChildAndAgentStreamTest,PromptServiceImplTest,RetrievalServiceImplTest,RetrievalCacheVisibilityTest,RetrievalServiceTreeBoostTest,AgentCancellationTest,ChatCancellationTest,ChatScopeAndInlineCitationTest,QueryRewriteAndMetaTest,ToolLlmMcpAndControllerGuardTest`
- 不修改任何 `frontend/` 文件、数据库或线上环境，不执行 git commit。
