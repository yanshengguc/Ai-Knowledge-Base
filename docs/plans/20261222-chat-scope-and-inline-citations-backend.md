# Round 72A 任务契约：聊天限定书目范围（P1-2）与句内引用角标提示（P1-4）后端实现

- **任务身份**：`run_id=sprint-20261222-72a-dev` / `task_id=FEAT-72A` / `revision=1` / `dispatch_id=72a-chat-scope-citations-backend-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`（后端 `src/` 与 `scripts/test-offline.py` 唯一写者）
- **状态**：`[x]` 已完成（独立复核 PASS + 主控全量离线 79 类 / 728 项回归通过）

## 用户目标与验收边界

1. **P1-2 聊天限定书目范围（`ChatDTO.knowledgeIds`，借鉴 NotebookLM）**：
   - `ChatDTO` 新增可选字段 `List<Long> knowledgeIds`；当 `knowledgeIds == null || knowledgeIds.isEmpty()` 时，行为与现有全库检索 100% 一致（完全向后兼容所有调用方与既有测试）。
   - **Fail-Closed 归属校验**：当传入非空 `knowledgeIds` 时：
     - 含 `null` 或 `<= 0` 元素、或去重后超过 50 个，立即抛 `BusinessException`（绝不静默跳过并回退全库）；
     - 校验全部去重后的 `knowledgeIds` 均属于当前登录 `userId`（`knowledge.user_id = userId`），只要有任意一条不存在或归属他人，立即抛 `BusinessException("无权访问指定知识条目")`；
     - 合法书目下若尚无文件（`scopedFileIds` 为空），**直接返回 `List.of()`**，绝不可回退全库检索。
   - **全链路范围隔离**：
     - 向量检索（`VectorSearchService` / `VectorSearchServiceImpl`）：保留原 3 参 `searchForUser(query, topK, userId)` 不动，新增 4 参 `searchForUser(query, topK, userId, List<Long> scopedFileIds)`；`scopedFileIds != null` 时为空直接返回 `List.of()`，非空时用 `scopedFileIds` 拼 DashVector `file_id` 过滤条件，并在 MySQL 回表后再做 `scopedFileSet.contains(row.getFileId())` 纵深过滤；
     - MySQL 全文检索（`ChunkMapper` / `ChunkMapper.xml`）：保留既有 `selectByFullText(userId, queryText, limit)` 不动，新增 `selectByFullTextInFiles(userId, queryText, limit, fileIds)`（限定 `c.file_id IN (...)` 且 `f.user_id = #{userId}`）；
     - 标题树路由（`OutlineMapper` / `OutlineMapper.xml` + `RetrievalServiceImpl`）：当限定范围且开启 `treeBoostEnabled` 时，同步按 `knowledgeIds` 过滤树锚点候选（或在回表后仅保留 `scopedFileSet` 中的切片）；
     - **检索缓存隔离（`RetrievalServiceImpl.resultCacheKey`）**：未限定范围拼 `:sc=all`，限定范围先去重升序排序（保证 `[20,10]` 与 `[10,20]` 共享缓存）再拼 `:sc=` + `md5(sortedIds)`，杜绝局部结果与全库缓存互污染；
     - **Agent 模式 `file_search` 与目录注入**：新增线程局部 `RetrievalScopeContext`（仅保存已校验的 `scopedFileIds`），在 `ChatServiceImpl.streamAskWithAgent` 调用 `functionCallingService.execute(...)` 前绑定、`finally` 必清理；`FileSearchServiceImpl` 仅在 `RetrievalScopeContext.getScopedFileIds() != null` 时切走 4 参 `searchForUser`（未限定时保持调用 3 参原方法，不破坏 `FileSearchServiceIsolationTest`）；`prependKnowledgeCatalog` 限定范围时仅展示已勾选书目。
   - **接口与向后兼容**：`RetrievalService` 与 `ChatService` 原有签名保留为委托默认实现/重载，新增带 `List<Long> knowledgeIds` 的重载；`ChatController.chat` 与 `ChatController.stream` 透传 `dto.getKnowledgeIds()`。

2. **P1-4 句内引用角标 Prompt 温和引导（`PromptServiceImpl`）**：
   - 当 `retrievedResults` 非空时，`PromptServiceImpl` 将输出规则第 3 条更新为引导模型在引用资料事实时标注紧凑编号 `[1]`、`[2]`（与 1-based `资料1：`、`资料2：` 一致，禁止输出 `[来源:资料N]` 等冗长格式，禁止编造超出资料总数的编号）；
   - 当 `retrievedResults` 为空时，明确禁止生成 `[1]`、`[来源:...]` 等任何引用标记，防止幻觉角标；
   - 调整 `ChatServiceImpl.appendWebSearchContext` 措辞，确保联网搜索说明不与知识库 `[1][2]` 角标指令冲突；
   - 核查并更新 `PromptServiceImplTest`（保持原有效断言，并补充有引用/无引用两条角标规则断言）。

3. **新增专项离线单测并纳入白名单**：
   - 新增 `src/test/java/com/yansheng/aiknowledgebase/ChatScopeAndInlineCitationTest.java` 并加入 `scripts/test-offline.py` 的 `OFFLINE_TESTS`；
   - 覆盖：非法 `knowledgeIds`（null/<=0/>50）、跨用户 IDOR 拒绝、合法空文件书目返回空而不回退全库、规范化缓存 key 隔离（`[20,10]`==`[10,20]`!=`sc=all`）、`VectorSearchServiceImpl` 4 参范围过滤、`FileSearchServiceImpl` 通过 `RetrievalScopeContext` 范围隔离与清理、`PromptServiceImpl` 有/无检索结果时的角标规则。

## 允许写入文件

- `src/main/java/com/yansheng/aiknowledgebase/dto/ChatDTO.java`
- `src/main/java/com/yansheng/aiknowledgebase/util/RetrievalScopeContext.java`（新增）
- `src/main/java/com/yansheng/aiknowledgebase/mapper/KnowledgeMapper.java` & `src/main/resources/mapper/KnowledgeMapper.xml`
- `src/main/java/com/yansheng/aiknowledgebase/mapper/FileMapper.java` & `src/main/resources/mapper/FileMapper.xml`
- `src/main/java/com/yansheng/aiknowledgebase/mapper/ChunkMapper.java` & `src/main/resources/mapper/ChunkMapper.xml`
- `src/main/java/com/yansheng/aiknowledgebase/service/VectorSearchService.java` & `src/main/java/com/yansheng/aiknowledgebase/service/impl/VectorSearchServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/RetrievalService.java` & `src/main/java/com/yansheng/aiknowledgebase/service/impl/RetrievalServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/impl/FileSearchServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/impl/PromptServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/ChatService.java` & `src/main/java/com/yansheng/aiknowledgebase/service/impl/ChatServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/controller/ChatController.java`
- `src/test/java/com/yansheng/aiknowledgebase/ChatScopeAndInlineCitationTest.java`（新增）
- `src/test/java/com/yansheng/aiknowledgebase/PromptServiceImplTest.java`（如需适配/补充）
- `scripts/test-offline.py`

## 验证命令

- `python scripts/test-offline.py --test ChatScopeAndInlineCitationTest,PromptServiceImplTest,RetrievalServiceImplTest,RetrievalCacheVisibilityTest,RetrievalServiceTreeBoostTest,ChatAndRetrievalAuthGuardTest,FileSearchServiceIsolationTest,ChatCancellationTest`
- 不修改任何 `frontend/` 文件、数据库或线上环境，不执行 git commit。
