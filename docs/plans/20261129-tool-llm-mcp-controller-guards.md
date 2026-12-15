# R68 后端工具、模型空响应、MCP、图谱与控制器空体护栏

## 背景与根因
存档后后端深度巡检未发现新的 P1 高危漏洞，但定位了 5 类可离线复现的 P2/P3 边缘空值与边界缺口：
1. **工具空参数与适配器空输入（P2）**：`FileTraceServiceImpl`、`WebSearchTool` 未判空 `params`（`WebSearchTool` 且未拦截 `count <= 0`）；`ToolCallbackAdapter.call` 对 `null`/`""`/`"null"` 触发 Jackson 异常或透传 `null` Map。
2. **模型空响应 NPE 与步数误报（P2）**：`FunctionCallingServiceImpl` 未判空 `ChatResponse`/`getResult()`/`getOutput()`，且无工具调用但 `text == null` 时误报达到最大步数；`GenerationServiceImpl.generate` 与 `ChatServiceImpl.ask` 在模型返回 `null` 文本时写入空历史并触发 `answer.length()` NPE。
3. **MCP 工具空值兜底缺口（P2）**：`KnowledgeMcpTools` 缺少与 `FileSearchServiceImpl`/`KnowledgeStatsTool` 对等的 `userId <= 0` 与 `results`/`counts`/`statusRows` 判空保护。
4. **控制器空 DTO NPE（P2）**：`AdminController`（`updateUserRole`/`resetUserPassword`）、`RetrievalController.locate` 与 `KnowledgeController.createNote` 直接解引用可能为 `null` 的 `@RequestBody` DTO。
5. **图谱空列表与知识正文 `TEXT` 字节上限（P3）**：`GraphServiceImpl.getGraph()` 缺少 `userId <= 0` 及 mapper 空列表保护；`KnowledgeServiceImpl` 的 `addKnowledge`/`updateKnowledge` 未限制清洗后 `content` 不超 MySQL `TEXT`（65,535 UTF-8 字节）。

## 最小安全修复方案
- 统一补齐上述 12 个生产文件的空值与边界校验，所有异常转化为语义明确的 `BusinessException` 或安全空值降级，不改变任何正常路径行为。
- 新增离线单测 `ToolLlmMcpAndControllerGuardTest` 纳入 `scripts/test-offline.py` 白名单（76 → 77 类），执行先红后绿 TDD、聚焦 10 套与全量 77 套离线回归及独立复核。
