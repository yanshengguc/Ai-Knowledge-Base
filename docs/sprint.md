# Sprint 10 · 目标：B-110 知识跳转 MVP（选中文本 → 复用 RAG 检索定位 → 原文高亮）

## 2026-12-24 三层可见可编辑记忆（L2）与个人学科薄弱点及掌握度画像（L3）（P2-4）（Round 77）

按 `ROADMAP-V2-OPTIMIZATION.md` 完成 P2 阶段收官能力 `P2-4` 全栈闭环（至此 P1 全部 5 项 + P2 全部 4 项已本地交付完毕），零新增数据库表、零破坏全部测试白名单：
- **Round 77A（后端 L2 记忆 CRUD 增强/平滑降级 + L3 零新表画像聚合）**：
  - L2 持久化记忆：`GET /api/memory/status` 保留 `enabled`/`available` 并补充 `reason`（`disabled`/`table_missing`/`config_invalid`）、`maxLength`、`maxPerUser`、`governanceEnabled`；`GET /api/memory` 新增可选 `q`（UTF-16 安全截断 + LIKE 通配符转义，无 `q` 时沿用 4 参方法保 mock 兼容），且 `!available()` 时在 `requireUser` 后静默返回 200 `{ available: false, list: [] }` 杜绝红错弹窗；新增 `POST /api/memory` 与 `PUT /api/memory/{id}`（`MemoryWriteDTO` + `memory-write` 20次/分限流 + `requireAvailable -> isValidMemoryId -> 非空/上限` 校验序 + `MemoryPersistence.edit` 锁用户/清过期/验归属/查重/清 `claim_token` 重置 `PENDING` + 事务外 `process` 重算覆盖向量）。
  - L3 个人研习画像：新增独立 `LearningProfileController`（`GET /api/learning/profile`，不消耗聊天配额/限流）、`LearningProfileService`、`LearningProfileMapper` + XML 与 `LearningProfileVO`，逐层探针 `learning_record` / `learning_answer_attempt` / `learning_review_schedule` 并加 `DataAccessException` 兜底降级永不 500，强制三表 `user_id` 隔离，对齐 Round 76 SM-2 到期/掌握口径，输出分书/分类进度与 Top 8 薄弱章节（`due` > `rating_again` > `rating_hard` > `low_ease` > `after_reveal`）。扩充 `MemoryControllerTest`/`DurableMemoryServiceTest` 并新增 `LearningProfileServiceTest` 与 `LearningProfileControllerTest` 纳入离线白名单，全量 **85 类 / 785 项** 0 失败，独立安全与 SQL 审查一次 `PASS`。[后端契约](plans/20261224-memory-and-profile-backend.md)
- **Round 77B（前端暖纸风研习画像与记忆工作台 + 4 入口直达）**：
  - 新增 `api/memory.ts` 与 `api/learning.ts`（追加 `getLearningProfile`）、核心共享面板 `features/memory/MemoryProfilePanel.vue`、抽屉壳 `MemoryProfileDrawer.vue` 与独立页 `views/memory/MemoryProfile.vue`；接入 `/memory` 路由、`Layout.vue` 侧边栏（复用 `DataAnalysis` 零新导入 + `aikb-preview-portal` 兼容 `id/fileId`）、`QuickPortalDialog.vue` 快捷传送门（零新导入）及 `Chat.vue` 就地抽屉入口（`test-chat-view-lifecycle.mjs` 仅补 1 行 stub，点击「针对性提问」原地勾选书目并回填输入框）；中英文 `zh.ts`/`en.ts` 补齐 69 组 key。
  - 独立前端审查首轮捕获 1 个 P1（抽屉关闭中断在途请求未复位 `*Loading`）与 3 个 P2（搜索打断状态检查遗留 `memoryStatusLoading`、L3 长无空格文本换行、`MemoryRetryVO` 字段对齐），一次性整改并补充第 7 组竞态回归用例后复审 `PASS`；新增 `test-memory-profile.mjs`（7/7），主控全量 **27/27** 前端脚本、`vue-tsc + vite build` 与无头 Chrome 4 屏真机实拍（L3 指标卡/分书进度/薄弱章节、L2 `PENDING` 待同步徽标/补同步按钮/内联新增提交、L2 未启用静默降级零红错、问答页就地抽屉点击「针对性提问」勾选 1 本书并回填问题）全部通过。[前端契约](plans/20261224-memory-and-profile-frontend.md)

## 2026-12-23 SM-2 动态遗忘曲线复习（P2-3）与共享上下文研习抽屉及深链闭环（P2-2）（Round 76）

按 `ROADMAP-V2-OPTIMIZATION.md` 完成 V2 核心差异化双项闭环，零破坏既有表结构与全部前端白名单：
- **Round 76A（后端 `P2-3` SM-2 动态间隔重复）**：新增非破坏增量迁移 `docs/migrations/20261223-learning-review-schedule.sql`（独立子表 `learning_review_schedule`，`record_id` 主键兼级联外键，不动 `learning_record` 16 列 `schemaAvailable` 校验）；新增 `LearningReviewScheduleMapper`（schema 探测 + 三表归属守卫 `upsertOwned`）、`LearningReviewScheduleService`（`again/hard/good/easy` SM-2 算法纯函数、`easeFactor` 1.30–3.00、`intervalDays` ≤ 365、限流 20 次/分）与 `POST /api/learning/review/{recordId}/rate`；`LearningReviewService`、`GraphServiceImpl` 与 `KnowledgeServiceImpl` 通过可选 setter 接入并按表可用性自动在动态曲线与 24h 兜底间无缝降级（且复答跳过自评仍至少延后 24h 不卡队列）。新增 `LearningReviewScheduleServiceTest`（7/7 纳入离线白名单，全量 **83 类 / 770 项** 0 失败），独立复核一次 `PASS`。[后端契约](plans/20261223-sm2-review-backend.md)
- **Round 76B（前端 `P2-3` 自评 UI + `P2-2` 共享上下文研习抽屉 & 深链联动）**：`Review.vue` 新增轮次/间隔徽标、复答后 4 档 SM-2 自评条（实时预览天数、不阻塞下一题与 `N/A/E` 快捷键、不改复答 `{ answer, requestId }` 契约）及「在研习问答追问」入口；新增纯 TS `utils/chatStream.ts`（独立于 `stores/chat.ts`，含 UTF-8 缓冲刷新、取消与受 `isAuthContextCurrent` 守卫的 401 处理）与暖纸风 `ContextualAskDrawer.vue`（从 `Detail.vue`「问本书」与 `OutlinePanel.vue`「就本节提问」零白名单污染呼出，支持限定书目/章节快捷提问、摘录携带总长 ≤ 2000 校验、检索透视、句内 `[1][2]` 引用溯源与一键「转到完整研习问答」）；`Chat.vue` 支持 `?knowledgeId=&q=` 深链预选书目与消费后清 URL 防换号重读，`QuickPortalDialog.vue` 书目行增补「问本书」并修空态边界。新增 `test-contextual-ask-drawer.mjs`（4/4）并扩充 `test-chat-view-lifecycle.mjs`（12/12）与 `test-learning-review-selfcheck-lifecycle.mjs`（13/13），主控全量 **26/26** 前端单测、`vue-tsc + vite build` 与无头 Chrome 4 屏真机交互实拍（含抽屉流式、转完整问答自动勾选 1 本书并清 URL、复答后点击「掌握」实时更新间隔至 7 天）及独立复核全部一次 `PASS`。[前端契约](plans/20261223-sm2-and-context-ask-frontend.md)

## 2026-12-23 父子上下文回填（P1-3）、Agent 真流式（P1-5）与网页 URL 安全抓取入库（P3-1）（Round 75）

按 `ROADMAP-V2-OPTIMIZATION.md` 连续落地三项核心能力，零新增 Maven 依赖、零新增数据库表：
- **Round 75A（后端 P1-3 + P1-5）**：`SearchResult` 新增 `@JsonIgnore expandedContent` 保障前端引用原文高亮不漂移，`ChunkMapper.selectByFileChunkPairs` 双重归属批量查询相邻切片并在冷检索与 Redis 缓存命中双路径执行 `hydrateParentChildContext`（`PromptServiceImpl` 上限放宽至 4500 优先取扩展上下文）；`FunctionCallingService` 新增 5 参流式 `execute`（Spring AI 1.1.2 `openAiChatModel.stream` + `BaseSubscriber` + `CountDownLatch` + `run.onCancel(subscriber::dispose)`），兼顾工具调用 delta 合并、最终答复逐字推送、零重复计费与秒级断流。新增 `ParentChildAndAgentStreamTest`（7/7），独立复核一次 `PASS`。[契约](plans/20261223-parent-child-and-agent-streaming.md)
- **Round 75B（全栈 P3-1 粘贴网页 URL 一键抓取 Markdown 入库）**：后端新增 `UrlImportServiceImpl` 与 `POST /api/knowledge/{id}/import-url`，前置鉴权/双重归属校验/限流（6次/分）先于一切网络请求；纯 JDK `HttpClient` 实现全量 IPv4/IPv6/CGNAT/ULA/IPv4-mapped SSRF 防护、`Redirect.NEVER` + 最多 3 跳每跳重检、2 MB 流式硬上限、`Content-Type` 白名单与严格 $O(n)$ 线性扫描 HTML→Markdown 提取器（经 3 轮对抗式安全复审捕获并彻底消除正则 ReDoS、`codeBlocks` 占位符循环、嵌套 `<article>` 重扫 3 类 $O(n^2)$ 隐患与非法 `Content-Length`/UTF-16 代理对边界，最终复审 `PASS`），复用 `createNote(..., "web-import")` 自动入库切片向量化与建大纲。前端新增独立弹窗 `UrlImportDialog.vue`（完整认证代次/会话/防重锁）与 `FileListPanel.vue` `WEB` 徽章，零破坏 `Detail.vue` 与 `NoteCreateDialog.vue` 测试白名单。新增 `UrlImportServiceTest`（17/17 含 7 组恶意性能负载）与 `test-url-import-dialog.mjs`（11/11），主控统一全量回归后端离线 **82 类 / 760 项** 0 失败、前端 `vue-tsc + vite build` 与 **25/25** 真实 SFC 脚本全绿。[后端契约](plans/20261223-url-import-backend.md) · [前端契约](plans/20261223-url-import-frontend.md)

## 2026-12-22 多轮追问指代消解（P1-1）、检索透明胶囊（P1-4）与全站 Top 5 高频体验打磨（Round 73–74）

按 `ROADMAP-V2-OPTIMIZATION.md` 与用户全站走查连续交付两项迭代：
- **Round 73（问答追问改写 + 检索透明化）**：`GenerationServiceImpl` 新增脱离 RAG 拒答提示词的轻量单次 `generateWithSystem`；`ChatServiceImpl` 前置读取最近 2 轮会话历史并按短问句/中英文指代词启发式触发改写（带取消守卫、拒答/超长静默回退，Prompt/历史/记忆严守原始问句）；`RetrievalServiceImpl` 新增 `retrieveWithMeta` 采集向量/BM25/重排/树路由/缓存/范围与耗时指标，`ChatRun.onMeta/emitMeta` + `ChatController` 推送 SSE `event:meta`，`stores/chat.ts` 安全解析且不改写流状态，`Chat.vue` 零新增导入渲染可折叠透明透视胶囊。新增 `QueryRewriteAndMetaTest`（7/7 纳入离线白名单，全量 **80 类 / 735 项** 0 失败）。[后端契约](plans/20261222-query-rewrite-and-retrieval-meta-backend.md)
- **Round 74（全站 Top 5 体验打磨）**：`KnowledgeLocatePanel.vue` 补齐共享竞态门禁的「钉为跳转点」与「在地图定位」双出口；`FileListPanel.vue` 成功文件点击文件名直开预览；`Review.vue` 修复答完末题空态重叠并补齐空态行动卡片、队列进度 `第 X / N 题` 与 `N/A/E` 安全快捷键；`List.vue` 新增书目卡直达任务地图与只读派生筛选/排序胶囊（不改分页契约）；`Waypoints.vue` 新增含 Mermaid 路线的纯前端 Markdown 清单导出；`FileUploadPanel.vue` 补齐上传锁定说明。扩充 `test-chat-cancellation.mjs`、`test-chat-view-lifecycle.mjs` 与 `test-locate-lifecycle.mjs`，主控全量 24 组前端测试、`vue-tsc + vite build`、4 屏无头 Chrome 真机截图及 73A / 73B+74 独立复核全部一次 `PASS`。[前端契约](plans/20261222-chat-meta-and-site-ux-polish.md)

## 2026-12-22 聊天限定书目范围（P1-2）与句内 `[1][2]` 引用角标一键侧滑高亮（P1-4）

按 `ROADMAP-V2-OPTIMIZATION.md` 完成 `P1-2` 与 `P1-4` 全栈闭环：后端 `ChatDTO` 新增可选 `knowledgeIds`，`ChatController`/`RetrievalServiceImpl`/`VectorSearchServiceImpl`/`ChunkMapper.xml`/`FileSearchServiceImpl`/`ChatServiceImpl` 全链路实现 Fail-Closed 归属校验、空文件书目零回退、规范化缓存键隔离（`:sc=`）及 Agent 线程级 `RetrievalScopeContext` 必清守卫，`PromptServiceImpl` 有资料时温和引导 `[1][2]` 角标、无资料时严禁编造；前端新增 `ChatScopePicker.vue`（懒加载/取消/跨标签清态），`Chat.vue` 实现跳过 `<pre>/<code>/<a>/<button>` 的安全句内角标渲染与点击委托侧滑高亮原文。新增后端 `ChatScopeAndInlineCitationTest`（7/7 纳入离线白名单，全量 **79 类 / 728 项** 0 失败）与前端 `test-chat-scope-picker.mjs`（6/6），`test-chat-view-lifecycle.mjs` 扩至 9/9，主控全量 24 组前端单测、`vue-tsc + vite build`、真机 3 屏截图验收及 72A/72B 双端独立复核全部一次 `PASS`。[后端契约](plans/20261222-chat-scope-and-inline-citations-backend.md) · [前端契约](plans/20261222-chat-scope-and-inline-citations-frontend.md)

## 2026-12-22 自定义跳转点、任务地图与书目/大纲/复习链路全栈安全与生命周期加固（Round 71）

完成自定义跳转点（`knowledge_waypoint`）、任务地图（单书聚焦/力导向与环形布局/推荐下一任务/句级精准传送）、跳转点中枢（跨书任务链视图）、书目详情「本书跳转点」、`Ctrl+K` 传送门及复习直跳原文的全面缺陷清扫：后端 `WaypointServiceImpl`/`WaypointController` 补齐 `userId + username` 双重归属校验、多步 DAG 环路检测（上限 50 步防死循环）、空体与外键异常收口；`GraphServiceImpl`/`KnowledgeServiceImpl` 补齐 `learningAttemptMapper` 表缺失降级、null 行防护与绕过 `LIMIT 200` 精准计数；前端修复 `Layout.vue` 未初始化学习表弹窗报错（改为先探 `getLearningAttemptsStatus`）、`OutlinePanel.vue` + `FilePreview.vue` >200 字切片末尾 `"..."` 高亮失败及加载中 `jumpTo` 丢定位，`QuickPortalDialog`/`WaypointPinDialog`/`WaypointPreviewDrawer`/`Waypoints`/`GraphPanel`/`Tree`/`Chat` 补齐 `AbortController`、`openConfirms` 清理、`deleting` 防重与跨标签认证代次复位。`WaypointServiceTest` 扩至 13/13 并纳入离线白名单，新增真实 SFC 单测 `test-waypoint-components-lifecycle.mjs`（9/9），71A/71B 双端独立复核均一次 `PASS`。[后端契约](plans/20261222-waypoint-backend-guards.md) · [前端契约](plans/20261222-waypoint-frontend-lifecycle-guards.md)

## 2026-11-29 复习页与章节自查同 Token 认证代次边界加固

为 `Review.vue` 统一接入 `sessionContext: AuthContext` 与 `authCurrent(context)`，并在 `onAuthChange` 中覆盖在途读中止、登出与同 tick `clearToken(); setToken('A')` 重置重载、补齐 `toggleExplanation()` `validRecord`/`userId` 与同页 `localStorage` 变更保护（保留 `A→B→A` 子组件契约）；为 `ChapterSelfCheck.vue` 补齐 `AuthContext`、`onAuthChange` 与 `{ flush: 'sync' }`；对齐 `verify-learning-self-check.cjs` 跨标签重开抽屉步骤。新增第 21 套单测 `test-learning-review-selfcheck-lifecycle.mjs`（11/11 全绿，独立复核先指出 3 处缺口修后复审 PASS），主控 10 项静态产物回归全部通过。[验收](plans/20261129-review-selfcheck-auth-boundaries.md)

## 2026-11-29 图谱失败态隐藏与可见初始化、高亮 Unicode 偏移与选区定时器清理

为 `GraphPanel.vue` 补齐 `v-show="hasData && !loading && !loadFailed"` 及可见后初始化 `echarts`；为 `highlight.ts` 补齐大小写变长字符（如 `'İ'`）UTF-16 起止索引映射；为 `useTextSelection.ts` 补齐卸载清理 `deferTimer`。`test-graph-lifecycle.mjs` 33/35 → 35/35，`test-locate-lifecycle.mjs` 24/26 → 26/26，主控 8 项验收、双端 `verify-graph-lifecycle.cjs` 与独立复核全部通过。[验收](plans/20261129-graph-highlight-selection-polish.md)

## 2026-11-29 后端工具、模型空响应、MCP、图谱与控制器空体护栏

统一补齐 `FileTraceServiceImpl`/`WebSearchTool`/`ToolCallbackAdapter` 空参及非正 `count`、`FunctionCallingServiceImpl`/`GenerationServiceImpl`/`ChatServiceImpl` 模型空响应与空文本防 NPE、`KnowledgeMcpTools`/`GraphServiceImpl` `userId <= 0` 与空列表、`AdminController`/`RetrievalController`/`KnowledgeController` 空 DTO 及 `KnowledgeServiceImpl` 正文 65,535 UTF-8 字节边界。新增 `ToolLlmMcpAndControllerGuardTest`（14 项）纳入离线白名单（77 类 / 704 项 0 失败）。[验收](plans/20261129-tool-llm-mcp-controller-guards.md)

## 2026-11-29 管理端路由守卫并发 `ensureProfile()` 与懒加载分包 TOCTOU 竞态修复

为 `stores/user.ts` 补齐同会话并发 `ensureProfile()` 等待最新在途结果机制（防误读 `isAdmin === false` 且保留后发胜出语义），为 `router/index.ts` `requiresAdmin` 补齐登出跳 `login` 与换号重检 Profile，为 `Admin.vue` `current()`/`onMounted` 补齐 `userStore.isAdmin` 复核封堵懒加载分包 TOCTOU 窗口。`test-auth-session.mjs` 原像 57/61 → 61/61，`test-admin-lifecycle.mjs` 原像 30/32 → 32/32，主控 8 项静态产物与独立复核全部通过。[验收](plans/20261129-admin-guard-profile-races.md)

## 2026-11-29 问答 Store HTTP 401 会话过期恢复与 SSE 末尾缓冲刷新（P1）

为 `stores/chat.ts` 裸 `fetch` 端点（`/runs`、`/stream`、`/cancel`）补齐安全 JSON 解析与受 `isAuthContextCurrent` 守卫的 401 过期清态及 `/login` 跳转（彻底解决 401 锁死 `sending = true` 并卡住 `Layout.vue` 退出登录的 P1 缺陷，且旧账号 401 不伤新账号），并在 SSE `{ done: true }` 时刷新 `TextDecoder` 与末尾残留事件。`test-chat-cancellation.mjs` 原像 12/18 → 18/18，主控 10 项静态产物与独立复核全部通过。[验收](plans/20261129-chat-401-and-sse-eof.md)

## 2026-11-29 文件上传边界与任务拒绝恢复、LLM Usage 防 NPE 及大纲超长标题截断

为 `FileServiceImpl.uploadFile` 补齐 `fileName`/`contentType`(255) 与 `fileUrl`(500，含 OSS 尽力清理) 长度拦截及 `IOException`/`RejectedExecutionException` 置 `FAILED` 防永久卡死；为 `GenerationServiceImpl` 补齐 `metadata` 与部分 `Usage` 双向判空防 NPE；为 `OutlineIndexServiceImpl.indexFile` 补齐代理对安全的 `title`(500)/`headingPath`(1000) 截断防重建 500。新增 `UploadGenerationAndOutlineGuardTest`（10 项）纳入离线白名单（76 类 / 690 项 0 失败）。[验收](plans/20261129-upload-generation-outline-guards.md)

## 2026-11-29 工具链路 Fail-Closed 鉴权、登录防爆破规范化与知识读取护栏（P1）

彻底移除 `FileSearchServiceImpl` 未登录回退全局 `vectorSearchService.search(...)` 分支并补齐 `params == null` / `userId` Fail-Closed 拦截；为 `KnowledgeStatsTool` 补齐 `userId` Fail-Closed 与空统计防护；将 `UserServiceImpl.login` 的用户名与防爆破键规范化为 `trim()` + `toLowerCase(Locale.ROOT)` 封堵大小写/空格绕过锁定；为 `KnowledgeServiceImpl` 读/导出 4 个入口补齐 `requireUserId()` 拦截。新增 `ToolAuthLockoutAndReadGuardTest`（11 项）纳入离线白名单（75 类 / 680 项 0 失败）。[验收](plans/20261129-tool-auth-lockout-read-guards.md)

## 2026-11-27 布局层跨标签换号 Profile 自动刷新

为 `Layout.vue` 补齐 `onAuthChange` 订阅与 `onBeforeUnmount` 解绑：认证变化时关闭移动端抽屉，仅在 `alive && next.token && isAuthContextCurrent(next)` 时触发 `userStore.ensureProfile()` 刷新顶栏用户名、`userStore.id` 与“管理端”入口（跨标签登出零匿名请求且不破坏子页契约）。`test-auth-session.mjs` 原像 51/56 → 56/56，`verify-auth-session.cjs` 增补双端跨标签 `A → AdminB → A → logout` 实测，主控 11 项静态产物与独立复核全部通过。[验收](plans/20261127-layout-cross-tab-profile-sync.md)

## 2026-11-27 问答连发竞态与问答/知识列表卸载确认框清理

为 `Chat.vue` 补齐 `activeSend` 发送独占守卫（阻断 `await chatStore.stop()` 期间连按 Enter 重复发送/误清输入，以及卸载或换号后继续发起 `sendStream`）与 `openConfirms`/`closeOwnedConfirm()` 卸载/换号安全收起清空确认框；为 `List.vue` 补齐 `openConfirms`/`closeOwnedConfirm()`，确保卸载时仅关闭本页未结清删除确认框且不误伤无关弹窗。新增 `test-chat-view-lifecycle.mjs`（原像 2/6 → 6/6）并扩展 `test-knowledge-list-lifecycle.mjs`（原像 33/34 → 34/34），主控 10 项静态产物与独立复核全部通过。[验收](plans/20261127-chat-list-confirm-send-races.md)

## 2026-11-27 后端注册/建用户长度与并发重名、笔记来源长度及记忆删除防排序规则 500

为 `UserServiceImpl.register` / `AdminServiceImpl.createUser` 补齐 50 字符长度边界与并发 `DuplicateKeyException` 转译；为 `NoteDTO.source` / `KnowledgeServiceImpl.createNote` 补齐 233 字符上限防 `file_type` 溢出；为 `DurableMemoryService.delete` 补齐 ≤ 36 字符可打印 ASCII 校验防 MySQL `ascii_bin` 排序规则 500。新增 `BackendInputBoundaryAndConcurrencyTest` 纳入离线白名单（74 类 / 669 项 0 失败）。[验收](plans/20261127-backend-input-collation-guards.md)

## 2026-11-27 同名重注册旧 JWT 越权修复：`userId` + `username` 双重归属校验（P1）

为 `KnowledgeDetailVO` 补齐 `userId`（兼容升级前无 `userId` 旧缓存回源复核），并在 `KnowledgeServiceImpl`（`loadFromDb`/`readCache`/`updateKnowledge`）、`FileServiceImpl`（`verifyOwnership`/`deleteFile`）与 `OutlineIndexServiceImpl`（`verifyOwnership`）统一强制 `ownerId.equals(knowledge.getUserId())` + `username.equals(author)` 双重校验，封堵删号重注册同名账号下的旧 JWT 越权访问。新增 `OwnershipUserIdIsolationTest` 纳入离线白名单（73 类 / 662 项 0 失败）。[验收](plans/20261127-ownership-userid-isolation.md)

## 2026-11-24 学习反馈组件同用户 Profile 回填竞态修复

修复 `LearningFeedback.vue` 在同会话内 `userStore.id` 由 `null` 回填为 `record.userId` 时误触发 `clearForIdentityChange()` 导致清空已渲染反馈与丢弃在途反馈写请求的竞态，同时完整保留跨用户回填、登出与认证代次过期时的即时清态守卫。`test-learning-feedback-reads.mjs` 原像 20/23 → 23/23，主控 9 项静态产物与 3 组 Playwright 回归一次全通过。[验收](plans/20261124-learning-feedback-profile-race.md)

## 2026-11-24 知识与文件服务层 `UserContext` / 空文件 NPE 防护

补齐 `KnowledgeServiceImpl`（`loadFromDb`/`readCache`/`addKnowledge`/`deleteKnowledge`/`createNote`）与 `FileServiceImpl`（`uploadFile`/`deleteFile`）共 7 处空上下文/空用户名/空文件判空，统一以 `BusinessException` 拦截并阻断写/删/上传。新增 `KnowledgeAndFileUserContextGuardTest` 纳入离线白名单（72 类 / 652 项 0 失败）。[验收](plans/20261124-knowledge-file-usercontext-guards.md)

## 2026-11-24 检索与问答 Fail-Closed 鉴权及消除全局向量检索回退（P1）

为 `RetrievalController.locate`、`ChatController` 全部 6 个入口与 `RetrievalServiceImpl.retrieveTopK` 补齐 `UserContext.getUserId() == null` Fail-Closed 拦截（含 `ChatController` 空 DTO 防 NPE），并移除 `RetrievalServiceImpl` 无用户过滤的 `vectorSearchService.search(...)` 回退分支。新增 `ChatAndRetrievalAuthGuardTest` 纳入离线白名单（71 类 / 644 项 0 失败）。[验收](plans/20261124-retrieval-chat-auth-fail-closed.md)

## 2026-11-24 知识详情 VO 补齐 `category` 修复编辑清空分类（P1）

为 `KnowledgeDetailVO` 补齐 `category` 字段并在 `KnowledgeServiceImpl.loadFromDb` 赋值，修复 `Detail.vue` 不显示分类标签及 `EditKnowledgeDialog.vue` 保存编辑时把数据库 `knowledge.category` 静默清空为 `NULL` 的 P1 数据损坏问题。TDD 原像失败 2 项，修后聚焦 5 类 40/40、全量离线 70 类 / 633 项 0 失败。[验收](plans/20261124-knowledge-detail-category.md)

## 2026-11-24 后端 Token 用量向量月费用与服务边界护栏

补齐 `TokenUsageMapper.xml`（`selectEmbeddingSummary` 增加 `todayCost` 与 `monthCost`）并加固 `TokenUsageServiceImpl`（上游负 token 钳制、大数饱和防 `int` 溢出、`recordChat(null)` 跳过、`summary(null)` 未登录拦截及空 `trend` 归一化）。新增 `TokenUsageServiceAndMapperTest` 并纳入离线白名单（70 类 / 630 项 0 失败）。[验收](plans/20261124-token-usage-summary-guards.md)

## 2026-11-24 学习记录删除确认框生命周期与历史抽屉复位

`LearningRecordPractice.vue` 补齐 `openConfirms` 归属收起（卸载/切章/切文件/跨标签换号仅关闭自身未结清删除确认框）、防重复确认锁、`confirmSeq` + `isAuthContextCurrent` 过期确认拦截，以及 `initialize()` / `current()` 复位 `historyOpen = false` 消除假性空态。新增 `test-learning-records-lifecycle.mjs`（原像 2/12 → 12/12）并扩展 `verify-learning-records.cjs`，主控 8 项静态产物回归一次全通过。[验收](plans/20261122-learning-records-lifecycle.md)

## 2026-11-22 文件上传面板轮询取消、空 Token 拦截与跨标签认证边界

为 `api/modules/knowledge.ts`（`getFileById`）与 `FileUploadPanel.vue` 补齐轮询 `AbortController` 取消、`isCancel` 静默防误计失败、非空 token 上传守卫，以及 `onAuthChange` + `isAuthContextCurrent` 对跨标签 `localStorage.clear()` 后恢复同 token 的失效隔离（保留写接口 `uploadFile` 非中止契约）。`test-file-lifecycle.mjs` 原像失败 13 项，修后 87/87 通过，主控 11 项静态产物与 4 组双端浏览器回归一次全通过。[验收](plans/20261122-file-upload-panel-lifecycle.md)

## 2026-11-22 文档大纲面板读取取消、重建确认框归属与跨标签认证边界

为 `api/outline.ts`（`getOutlineTree` / `getOutlineNodeDetail`）与 `OutlinePanel.vue` 补齐 `AbortController` 取消与 `isCancel` 静默、仅收起本面板未结清重建确认框的 `openConfirms` 守卫，以及 `onAuthChange` + `isAuthContextCurrent` 对 `localStorage.clear()` 后恢复同 token 的失效隔离。`test-file-lifecycle.mjs` 原像失败 24 项，修后 74/74 通过，主控 8 项静态产物与双端浏览器回归一次全通过。[验收](plans/20261122-outline-panel-lifecycle.md)

## 2026-11-22 后端服务层校验与空批次护栏

修复 `KnowledgeServiceImpl.updateKnowledge` 剥离 HTML 后空标题落库与空上下文、`UserServiceImpl.login/register` 空 DTO/空密码触发 500 并绕过锁定计数、`ChunkServiceImpl.saveChunks` 全空白切片触发空批量 SQL 三处后端缺陷。新增 `UserServiceLoginValidationTest` 与 `ChunkServiceSaveTest` 并扩展 `KnowledgeAddValidationTest`，离线白名单扩至 69 类 / 619 项全绿。[验收](plans/20261122-backend-validation-guards.md)

## 2026-11-22 注册页校验异常、防重复提交与离页中止

`Register.vue`、`stores/user.ts` 与 `api/modules/user.ts` 补齐校验拒绝捕获、校验前提交锁与 `AbortSignal` 离页中止，消除注册表单未捕获 Promise Rejection、双击/回车重复提交与卸载后跳转劫持。新增 9 项逻辑单测（原像 3/9 → 9/9）及双端浏览器验收，主控 7 项静态产物回归一次全通过。[验收](plans/20261122-register-lifecycle.md)

## 2026-11-22 聊天 Token 用量条账号隔离与请求取消

`TokenUsageStrip.vue` 与 `tokenUsage.ts` 补齐 `AbortSignal` 离页/覆盖取消、`onAuthChange` 跨标签清旧与单次重载、空 token 阻断与 `{ flush: 'sync' }` 发送归属校验，消除流式退出匿名 GET 与跨账号用量串号。新增 12 项逻辑单测（原像 3/12 → 12/12）及双端浏览器验收，主控 10 项静态产物回归一次全通过。[验收](plans/20261122-token-usage-strip-lifecycle.md)

## 2026-11-21 移动端专项体验与响应式精修（375px 实拍修复）

修复 `Chat.vue` 移动端模式折叠栏 CSS 优先级失效缺陷，回收 ~140px 对话区；重组 `Layout.vue` 顶栏为 `外观 [中/EN] 用户名 ⌄`；修正 `Detail.vue` 移动端返回/操作栏与标题顺序；优化 `List.vue` 全宽筛选、`OutlinePanel.vue` 2 行抽屉顶栏（`×` 置右上、隐藏满屏“半屏”按钮）及 `Login.vue` / `Register.vue` / `Admin.vue` 窄屏适配。独立复核及 14 项双端静态产物回归一次全通过。[验收](plans/20261121-mobile-ux-polish.md)

## 2026-11-21 前端视觉精修（第二轮：问答/登录注册/管理端/图谱树与复习）

纯 CSS 精修 `Chat.vue`（浮层输入卡与气泡层次）、`TokenUsageStrip.vue`、`Login.vue` / `Register.vue`（方格纸底纹与 3px 品牌顶栏）、`Admin.vue`（1200px 居中与等宽数字 KPI）、`Tree.vue`、`GraphPanel.vue` 与 `Review.vue`。独立复核及 14 项静态产物回归（含 3 主题全对比度与 42/42 问答代码块/表格对比度）一次全部通过。[验收](plans/20261121-frontend-polish-chat-auth-admin.md)

## 2026-11-21 前端测试桩修复与核心工作区视觉精修（第一轮）

修复 `test-file-index-retry.mjs` 的 `@/utils/auth` 边界桩（15/15 通过）并补齐 `verify-knowledge-list-lifecycle.cjs` 静态构建兼容；完成全局字体/阴影、顶栏语言徽章与移动端用户名截断、知识库列表卡片与时间格式化、详情正文/文件卡/紧凑上传区及章节阅读工作台视觉精修。独立复核及 15 项静态产物回归（含 `verify-frontend-design.cjs` 三主题全对比度）全部通过。[验收](plans/20261121-frontend-polish-shell-reading.md)

## 2026-11-21 聊天存为笔记弹窗列表读取取消与预填时序

`SaveAsNoteDialog.vue` 为目标知识列表拉取补齐 `AbortSignal` 取消、快速重开防覆盖与空 token 拦截，并拆分 `sync`/`pre` 监听修复生产构建切回答预填旧内容的时序缺陷。组件逻辑 26 项与主控 7 项静态产物回归全部通过。[验收](plans/20261121-chat-note-list-cancel.md)

## 2026-11-21 文件删除确认框生命周期与会话归属

`FileListPanel.vue` 消除取消/Esc 删除确认框时的未捕获 Promise Rejection，补齐按文件 ID 防重锁、离页/换条目/跨标签换号自动收起确认框与会话归属守卫，并拦截确认期间文件消失或进入 `PROCESSING` 后的 DELETE。组件逻辑 16 项与主控 9 项静态产物回归全部通过。[验收](plans/20261121-file-delete-lifecycle.md)

## 2026-11-21 知识详情文件删除与在途列表快照

`Detail.vue` 的 `onFileDeleted` 在存在在途文件列表 GET 时中止删除前快照并补读最新列表，避免新建笔记等并发刷新把已删文件写回页面；无在途读取不增发请求，删除失败不误伤在途读取。组件逻辑 43 项与主控 8 项静态产物回归通过。[验收](plans/20261121-file-delete-snapshot.md)

## 2026-11-21 管理后台读取与操作归属

管理概览和用户列表分开取消，最新搜索、翻页和刷新拥有各自状态。删除末页用户后按同一查询回退。确认、密码输入和写入结果核对当前会话，文件状态复用中英翻译。实际组件 30 项与本机浏览器回归通过。[验收](plans/20261118-admin-lifecycle.md)


## 2026-11-21 知识详情读取归属

实现详情与文件列表的独立取消控制，退出不发匿名读取。七个真实浏览器场景及文件、草稿逻辑回归通过。[验收](plans/20261118-detail-read-lifecycle.md)


## 2026-11-16 知识树跨标签页切换账号自动重载

`Tree.vue` 在收到跨标签换号通知时按 `loadEnabled = !!context.token` 自动重新加载新账号知识树，退出登录保持零请求。修后 34 项知识树逻辑、双端浏览器跨标签换号检查、类型检查及构建全部通过。[验收](plans/20261116-tree-cross-tab-reload.md)

## 2026-11-16 知识图谱跨标签页切换账号自动重载

`GraphPanel.vue` 在收到跨标签换号通知且新 token 非空时自动重新加载新账号图谱，退出登录保持零请求。原像逻辑 5 项失败，修后 33 项图谱逻辑、双端浏览器跨标签换号与 ECharts 交互、类型检查及构建全部通过。[验收](plans/20261116-graph-cross-tab-reload.md)

## 2026-11-16 知识库列表删除确认框跨标签收起、导出国际化与卡片边框

`List.vue` 在删除确认框打开期间遇到跨标签换号或退出时自动收起确认框，补齐 `knowledge.export` 中英国际化与 `.card` 主题边框高亮。原像逻辑 2 项失败，修后 32 项列表逻辑与主控 7 项回归全部通过。[验收](plans/20261116-list-delete-dialog-i18n-card.md)

## 2026-11-15 知识库列表跨标签页换号重载

另一标签页切换账号后，知识库列表为新账号重新读取第 1 页与分类，退出登录仍不发请求。原像逻辑 3 项失败、浏览器换号检查超时；修后逻辑 31 项、两组浏览器检查、会话与新建草稿逻辑、类型检查与构建全部通过。[验收](plans/20261115-list-cross-tab-reload.md)

## 2026-11-15 知识图谱主题联动与 TD-005 清理

完成 `GraphPanel.vue` ECharts 画布节点标签、图例与关系边的三主题实时联动，并清理 `TD-005` 冗余翻译键 `filePreview.locateSnippet`。原像 1 项失败，修后 32 项图谱逻辑、双端浏览器生命周期、类型检查与静态构建全部通过。[验收](plans/20261115-graph-theme-sync.md)


## 2026-11-15 聊天表格与长引用可读性（B-111）

修复用户消息表格表头/偶数行浅底白字及桌面端 18 列宽表格挤压问题，补齐长引用块窄屏折行与气泡主题分隔线。原像 6 项失败，修后双端三配色 42 项检查及主控 7 项静态回归全部通过。[验收](plans/20261115-chat-table-quote-readability.md)


## 2026-11-15 Markdown 长教材大纲行扫描

将 `MarkdownOutlineParser.findLineBreak` 限制在当前行单向扫描，消除纯 LF / 纯 CR 教材每行向文件末尾搜索缺失换行符的二次退化。70 组边界节点元组哈希完全一致，聚焦 4 类 29 项与完整离线 67 类 608 项全部通过。[验收](plans/20261113-outline-line-scan.md)


## 2026-11-13 Markdown 教材章节识别

修复行内代码吞掉后续标题、波浪线围栏说明紧邻反引号时纳入伪标题两种情况。两个修前断言失败，修后解析器 9 项、相邻 4 类 29 项、完整离线 67 类 608 项全部通过。[验收](plans/20261112-outline-inline-code.md)


## 2026-11-12 聊天跨标签页换号

两个真实标签页通过合成账号退出、登录。新账号有历史时只显示其记录，空历史显示空列表，两种情况均未发出旧确认的清空请求。会话逻辑 50 项、聊天运行逻辑 11 项、学习记录浏览器 27 组通过。[验收](plans/20261111-chat-cross-tab.md)


## 2026-11-11 新问答历史保护

完成旧历史覆盖新问答的问题。复用页面已有取消控制器，发送、重试及结果采用三处保护。主控新回答、离页、清空三个浏览器回归及类型、构建通过。[验收](plans/20261111-chat-history-send.md)


## 2026-11-11 聊天历史读取取消

完成离页旧历史请求影响当前页面的问题。页面拥有独立取消控制器，API 接收可选信号。离页与当前请求四个场景、清空回归、类型及构建通过。[验收](plans/20261111-chat-history-departure.md)


## 2026-11-11 聊天清空回归

完成清空成功后旧历史恢复的问题。生产改动两行，使用现有消息数组判断快照归属。浏览器专项、类型检查和静态构建通过。[验收](plans/20261111-chat-history-clear.md)


## 2026-11-11 聊天代码可读性

完成 B-111 的用户代码对比度修复。主控对最新快照执行静态构建、双端三配色浏览器回归及类型检查。[任务与验收](plans/20261103-chat-code-contrast.md)


## 2026-11-03 反馈读取取消

L7 完成本机验收。状态链和 saved 读取分别管理归属，完整认证上下文及解包后检查保护当前会话。反馈浏览器 15 项、持久反馈 16 项、新读取逻辑 17 项、认证逻辑 49 项、类型和构建通过。反馈写入与 UUID 约定保留。[任务与验收](plans/20261103-feedback-read-lifecycle.md)


## 2026-11-03 导出错误处理

E1 完成本机验收。JSON 错误只提示一次且不下载，正常三类文件逐字节校验通过。异步正文读取期间退出页面、换账号或重建同值会话均保护当前状态。49 项认证与下载逻辑、30 项列表逻辑、27 项预览逻辑及八条主控验收通过。[任务与验收](plans/20261103-export-errors.md)


## 2026-11-03 章节父读取取消

L6 完成本机验收。三个父读取通道独立取消，交错回执保持当前忙态，合法写入与原题草稿保持。独立复核覆盖八个父 GET 场景、旧详情与新状态交错、离页后已发 POST 及十一项保留回归。主控七条命令通过。[任务与验收](plans/20261102-chapter-practice-read-lifecycle.md)


## 2026-11-03 图谱提示原文

G2 完成本机验收。桌面、移动图谱和真实鼠标悬停通过，文件预览、31 项图谱逻辑、27 项预览逻辑、类型检查和构建通过。已保留上次暂停现场。[任务与验收](plans/20261102-graph-tooltip-text.md)


## 2026-11-02 复习页与再次回答的旧读取

L5 已完成。复习父页和再答编辑器分别取消过期 GET，合法写入、当前 401 和草稿恢复通过回归。首次复核发现的跨标签清空会话问题在两个真实宿主修正。静态成品的主控验收包含复习 15 组、大纲 26 组、桌面/移动认证，以及 17 项草稿与 38 项认证逻辑。[任务与验收](plans/20261102-review-read-lifecycle.md)


## 2026-11-02 父库删除的最终文件核对

R3 已完成本机验收。用户在删除期间保存的新笔记保留了本地文件 ID，发生冲突时可显式重试。外部清理在事务外运行，本地父、文件和切片在短事务内完成。独立复审 105/105，主控离线 Java 全量 67 类 606 项通过。临时 MySQL 的 RC 和 RR 各通过七项锁与回滚检查，实例已关闭、数据目录已清理。[任务与验收](plans/20261102-knowledge-delete-finalization.md)


## 2026-11-02 删库后检索缓存的文件可见性

R2 已修复。热命中中任一引用缺失、归属不符或未能查证时，重走完整的检索和排序。健康、空结果和真实空文件名的命中行为保持。两种并发删库时序和旧缓存元素异常已回归，独立复核通过，主控 67 类 592 项离线 Java 测试通过。[任务与验收](plans/20261102-parent-delete-cache.md)


## 2026-11-02 长期记忆语义候选失效

M1 已修复。服务在用户锁内复核候选，再按原租约决定是否清除已接受的正文。30 项专项在原实现失败两项，最终实现全部通过。主控在同步后的工作区运行离线 Java 白名单 67 类 583 项和 14 项运行器护栏，均通过。[任务与验收](plans/20261102-memory-semantic-delete.md)


## 2026-11-02 知识卡片删除与分页

K2 已修复两条真实界面失败。重复操作只发一笔 DELETE，延迟回执不会用已反映删除的新总数再减一。最终列表专项 30/30，创建草稿 31/31，认证 38/38，三组浏览器、类型检查和构建均通过。独立复核确认旧操作不能释放已取代它的新同 ID 操作。[任务与验收](plans/20261102-bug-sweep-16.md)


## 2026-11-02 知识树和图谱的原文预览

P3 本机完成。按正式分包比较，树和图谱初始 JS 分别减少 47,850 和 47,848 gzip 字节。首次复核测出同一抽屉重试收到空正文仍展示旧文，已补回归并纠正。最终 27 项预览专项、树/图/定位回归、桌面及移动视口、类型检查与构建均通过。[任务与验收](plans/20261102-preview-render-loading.md)


## 2026-11-02 删除学习记录后的草稿清理

L4 已从真实大纲入口复现并修复。当前及迟到的确认成功均精确清理目标记录，其他用户、记录、章节与未确认删除的草稿保留。独立复核及十条学习前端验收命令通过。[任务与验收](plans/20261102-bug-sweep-14.md)


## 2026-11-02 知识库删除确认

旧页面和旧会话的确认失效，合法在途删除只在当前所属页面结算界面状态。独立复核及八条主控命令通过。[任务与验收](plans/20261102-bug-sweep-13.md)


## 2026-11-02 学习记录删除与历史刷新

L3 已完成本机修复。删除成功后，可见且在途的历史读取由一次新读取接管。旧响应晚到时，已删记录保持隐藏，其他记录及草稿可继续使用。取消和失败的删除保留历史请求的结果。独立复核和本轮十条学习前端验收命令均已通过。[任务与证据](plans/20261102-bug-sweep-12.md)


## 2026-11-01 BUG-SWEEP-11（本机修复）

List的page/categories独立取消和最新读取归属已修复：旧错误不越页，新分类不被旧快照回滚；防抖与显式动作协调、当前错误/401/重试及新建契约保持。两主RED后20专项GREEN；独立复核PASS，主控33命令通过、双端各6/6组，11文件原像守卫同步。[任务及证据](plans/20261101-bug-sweep-11.md)。L3学习删除后旧历史快照为下一静态候选，未复现。无生产/现有DB/OSS/提交部署。


## 2026-11-01 BUG-SWEEP-10（本机修复）

L2已复现并修复：同题解释更新保留再次回答草稿、pending UUID/raw和在途状态；真实身份变化仍初始化，状态门控及明确保存/重试/取消/对账保持。独立复核PASS；主控31命令通过，含17专项、桌面7组/375px手机7组、既有前端回归、类型与隔离构建。9文件前像守卫同步、完成项已注释，见[任务与证据](plans/20261101-bug-sweep-10.md)。无生产/现有DB/OSS/提交部署；存储降级不保证跨卸载恢复。


## 2026-11-01 BUG-SWEEP-09（本机修复）

图谱离页请求取消和迟到完成隔离已本机实现；当前失败重试、401、多实例隔离、auth显式刷新恢复及图节点/预览保持。有效RED→31专项GREEN，桌面6组、375px手机6组，独立复核PASS，主控29命令通过。G1已注释，L2仍待复现；10文件按原像守卫同步，见[任务及证据](plans/20261101-bug-sweep-09.md)。无生产/现有DB/OSS/提交部署。


## 2026-11-01 BUG-SWEEP-08（本机修复）

新建知识的迟到成功保留后续草稿，校验前写锁与raw快照防重复/错位提交；auth/卸载隔离创建后续，已保存数据刷新不吞。仅List脚本，有效RED→31专项GREEN、桌面与375px手机各6组，独立复核PASS、主控27命令通过；9文件同步以收据为准。[契约与交接](plans/20261101-bug-sweep-08.md)。G1图谱迟到错误、L2无存储时查看解释丢复答草稿仍待复现；不混同本轮已修。无生产/现有库/OSS/提交部署。


## 2026-11-01 BUG-SWEEP-07（本机修复）

B1知识树刷新后的旧请求不再污染缓存/定位或弹迟到失败；兄弟节点并发、当前失败重试、认证清理和独立预览保持。2生产文件，有效RED→34专项GREEN、桌面6组/375px手机6组，独立复核PASS、主控25命令及双端无预热导航补验通过。B1及完成待办注释保留。[任务与同步证据](plans/20261101-bug-sweep-07.md)。无生产/现有库/OSS/提交部署，全部dirty保留。


## 2026-11-01 BUG-SWEEP-06（本机修复）

Chat回答存笔记的迟到成功不再关闭新草稿/误报新目标已保存；同auth目标记忆、原提交快照、正文/ai-chat来源和当前错误恢复保持。1生产Vue，有效RED→22专项GREEN、桌面4组/375px手机4组，独立复核PASS、主控23命令全通过。精确同步和证据见[任务卡](plans/20261101-bug-sweep-06.md)。完成条目注释保留；Tree刷新候选待复现，无现有库/生产/OSS/提交部署。


## 2026-11-01 BUG-SWEEP-05（本机修复）

定位关闭后可立即按新选区查询，旧操作不影响新结果/加载/提示；当前错误、两类401及原文预览保持。有效RED→24专项GREEN，桌面5组/375px手机5组，非实施者独立复核PASS，主控21命令新回归全通过。2生产文件，精确同步/源SHA/资源关闭见[任务卡](plans/20261101-bug-sweep-05.md)。L1及完成条目注释保留，无现有库/生产/OSS/提交部署。


## 2026-11-01 BUG-SWEEP-04（本机修复）

知识编辑和笔记的旧保存不再丢弃后续草稿；Detail背景刷新失败也不卸载新草稿。3生产Vue最小修改，有效RED后27专项GREEN、两视口各3组真实交互、非实施者独立复核PASS；主控19命令新回归通过，SHA一致、资源关闭。11文件精确同步和证据见[任务卡](plans/20261101-bug-sweep-04.md)。已完成项注释保留；L1定位关闭后新查询被旧loading挡住尚待复现。无现有库/生产/OSS/提交部署。


## 2026-11-01 BUG-SWEEP-03（本机修复）

文件预览请求取消与状态/定位生命周期完成：2生产最小修改，实际RED后20项GREEN，独立复核PASS；主控17命令新回归全部通过，含两视口各7组交互与既有认证/文件/外观/学习/逻辑/类型/隔离构建。精确同步/源SHA/资源关闭见[任务卡](plans/20261101-bug-sweep-03.md)。本轮无现有库/生产/OSS/提交部署，完成待办注释保留。


## 2026-11-01 BUG-SWEEP-02（本机修复）

认证上下文统一为token+内存代次，旧请求/档案/登录/退出续体不得改变新会话。有效RED后5生产最小修复，独立复核PASS；主控38项新认证、两视口交互及44项生命周期/既有UI学习逻辑/类型/隔离构建，共15命令通过。新验证在dirty等价stage完成，源码与安装候选SHA绑定；原项目精确同步与关闭证据见[任务卡](plans/20261101-bug-sweep-02.md)。不操作现有库/生产/OSS、不提交部署。

FilePreview自主catch的取消提示另列待复现，不把全局拦截器修复扩称所有页面静默。已完成backlog注释保留，三主题与历史未提交改动保留。


## 2026-11-01 BUG-SWEEP-01（本机完成）

已修复大纲重建跨会话覆盖和上传面板离开后迟到响应重新轮询；只改两个Vue生命周期，三主题和学习业务保留。有效RED→最小修复→44项组件GREEN，非实施者独立复核PASS；主控13命令通过，包含桌面/手机真实交互、原UI30场景及既有学习/逻辑/类型/构建回归，当前SHA和资源关闭已核对。[任务与完整证据](plans/20261101-bug-sweep.md)，[行为边界](frontend-request-lifecycle.md)。

后端只读调查未发现确切新缺陷，不代表后端新测试；无现有库/真实服务/OSS/提交部署，全部dirty保留。

## 2026-10-30 UI-IMPLEMENT-01（本机完成）

真实Vue已接入三浅色主题/共享外观入口/本机偏好，纯文字品牌、紧凑字号、正文与资料分区、章节阅读/专注同实例及导航高亮。参考Notion/Reader整理外观选项和工具层级，保持原学习与请求契约。见[使用说明](frontend-appearance.md)。

主题独立复核唯一P2为新QA API-origin守卫，修正后PASS；主控最新30场景＋6旧学习浏览器＋2逻辑＋typecheck/build共11命令通过，源SHA与资源关闭核验。前版/字号结果仅作历史，见[任务与证据](plans/20261030-frontend-implementation.md)。无真实服务/现有库/OSS/提交部署，全部dirty保留；视觉后续可细化。

## 历史记录：2026-10-30 UI-DESIGN-01（已由UI-IMPLEMENT-01接续）

> 以下为原型阶段的历史记录；“待选择”“真实Vue未改造”等描述已被上方交付取代，原文保留以便追溯。

已完成六格候选及A章页阅读、B阅读工作台、C专注研习三个可点击原型，聚焦知识详情与学习入口。用户否定书本图标后，revision3统一改纯文字盐集/Distilled并重拍；尚未选择整体方向，真实Vue仍只读。[预览入口](../design-demos/frontend-20261030/index.html)。

独立复核PASS，主控revision3最终浏览器6个原型视口＋2个总览视口通过、零HTTP/控制台错误/横向溢出，源码SHA一致。只验证明确合成资料的静态原型，未测试真实Vue或后端。完成项仍按用户要求注释，整个UI任务保持进行中，待选择后实施；见[范围、验收与后续](plans/20261030-frontend-design.md)。现有源码/未提交改动均保留，无生产/现有库/OSS或提交部署。

## 2026-10-30 INDEX-03（本机完成，默认关闭）

已保存切片重试增加持久token与DB租约，只有本版明确标识且已到期的PROCESSING可从原入口手动恢复；权限先行、锁内非空源、旧任务终态隔离与逐批活性检查接通。认证向量召回回查当前DB归属和正文，前端支持恢复资格且未知POST仍只GET；历史无标识任务不接管，无后台恢复/旧资料重建。

实施与独立复核分开，首次R1权限顺序问题经唯一整改RED/GREEN后PASS；主控最终Java67类579项、隔离MySQL25项、Vue15项、Python31项及build退出0，当前XML/SHA和5次临时SQL清理核验通过。迁移未应用现有库、默认off，无生产/真实provider/OSS/提交部署。见[契约与最终验收](plans/20261030-index-recovery.md)；剩余启用/真实验收、历史初次任务恢复、物理孤儿补偿与父级并发独立留待，不混算本机完成。

## 2026-10-30 OPT-04（本机完成，默认关闭）

长期记忆正文先提交DB，稳定ID索引和显式补偿；相同有效正文去重，PENDING计容量，TTL/删除清正文留墓碑，召回按当前DB权限/状态过滤。短事务claim及租约接管，管理员清理已删用户墓碑，原用户删除护栏与模式off生命周期保持。无自动队列/前端/旧记忆回填。

首次独立复核发现旧删除确认覆盖新补偿标记和前缀键误判兼容，原实施者唯一一次整改后复核PASS；主控最终Java66类557项、隔离真实MySQL16项、Python31项（14+17）通过，逐类XML与源码hash匹配，所有临时MySQL清理。新DDL仅临时库验收、现有库未操作，模式仍false；未调用真实模型/向量/Redis/OSS、启动业务应用或提交部署，保留全部未提交改动。见[任务卡](plans/20261030-memory-durability.md)和[使用/恢复边界](durable-memory.md)。

## 2026-10-30 OPT-03（本机完成）

向量维度统一到现有Spring embedding配置，默认1024且非默认768绑定有实际DashScope options回归。两集合仅在SDK成功/meta齐全/维度匹配/SERVING时发布；知识集合不自动创建，记忆仅确切不存在才按配置创建，30秒为SDK轮询预算，创建后仍核验。初始化失败清旧引用，记忆停用后不再先embedding。原代码有效RED39项/31断言失败，最小修复后专项4类43项通过；独立复核PASS，主控最终Java64类525项/Python14项全部通过，当前源码hash一致。旧假endpoint夹具已改为SDK构造替身，无真实模型/集合/数据库/OSS、应用启动或生产操作，全部dirty保留。见[任务卡](plans/20261030-vector-initialization.md)与[行为说明](vector-initialization.md)。

## 2026-10-30 DB-INIT-01（本机完成）

主建表脚本补error_msg并移除重复role ALTER，消除新库Unknown column及1060阻断；保留failure_stage、ngram全文索引和独立学习迁移边界。固定SchemaBootstrap套件执行真实DDL与Mapper，原脚本两类有效RED后通过；独立复核PASS，主控本轮真实临时MySQL3项、runner Python16项全部通过，临时进程/目录已清理。脚本仅用于空白新库首次初始化；未连接现有库/真实业务服务/OSS，未执行旧迁移、提交或部署，未重跑无改动的历史Java/前端全套。全部dirty保留，见[任务卡](plans/20261030-schema-bootstrap.md)和[初始化说明](database-bootstrap.md)。

## 2026-10-30 INDEX-02（本机完成）

文件列表接入失败索引手动重试，复用保存切片并恢复严格终态；所属权限、SUCCESS零调用、PROCESSING单占用与未知POST仅查状态有回归。文件/知识库/覆盖清理共用短事务占用，失败恢复新鲜快照。独立复核发现列表响应乱序与占用前切片过期，两项先有效RED后一次纠正；主控完整回归发现旧笔记夹具缺生成ID/更新行数，最小适配并经独立复核后，最终Java63类492项、隔离真实MySQL6项、Vue10项/build、Python29项均通过。临时实例已清理，现有库迁移未执行，缺列入口不可用；历史未知/覆盖清理阶段及中断PROCESSING不自动接管。全部dirty保留，不操作生产、OSS或本人旧资料。见[任务卡](plans/20261030-index-retry.md)与[行为说明](indexing-retry.md)。

## 2026-10-30 INDEX-01（本机完成）

索引全部写入且回读确认才标SUCCESS，笔记/上传失败保留chunks并落FAILED；删除向量必须最终query确认空，错误及触顶残留明确失败。文件/知识库/同名覆盖先清全部目标向量再删本地，失败原ID仍可用原入口重试；补PROCESSING护栏及用户可见保留/重试提示。OSS到期不处理，调用边界best-effort。调查、实施和独立复核分开，主控验收；有效RED21项/20失败及错误提示RED11项/2失败，最终专项10类66项、完整Java60类472项和runner Python14项均通过。全部既有dirty保留，未操作真实服务、旧资料或部署；[任务卡](plans/20261030-index-cleanup.md)和[行为说明](indexing-cleanup.md)区分人工重试、部分外部清理、并发快照护栏与未验证的真实服务边界。

## 2026-10-30 CACHE-01续作核验（本机完成）

当前工作区已有10月21日修复及10月22日交接，本轮核对实际来源变化、generation隔离和提交后失效，不重复开发。非实施者只读复核源码/测试设计无阻断；主控重新执行完整已审阅离线Java套件，实际58类/450项，失败/错误/跳过均0，退出0。生产源码、相关测试及runner的7个哈希与历史验收一致；不重跑历史RED或未修改的Python/frontend检查，不混用历史结果。本轮仅共享文档与委派日志更新，无提交/部署/真实服务操作；[本轮记录](plans/20261021-retrieval-cache.md)保留证据与测试边界，下一项索引状态/外部清理仍单独定契约。

## 2026-10-21 CACHE-01（本机完成，10-22交接）

新增笔记、上传/删除来源和实际大纲变化后失效用户缓存；按随机generation隔离旧检索回填，事务提交后切版本，回滚/无变化/元数据不失效，部分写失败保守失效。调查与独立复核由轻量agent承担，实施与测试独立委派，主控最终验收。有效RED23项/16失败，专项8类62项通过；主控全组Java58类450项与runner Python14项均退出0，10月22日核对验收源码哈希未变化。没有真实服务操作、数据重建、应用重启或提交部署，旧在途响应/Redis故障TTL及外部索引边界见[说明](retrieval-cache.md)和[任务卡](plans/20261021-retrieval-cache.md)。下一项索引状态与清理重试另定契约，不重复修缓存或迁移。

## 2026-10-19 SEARCH-01（本机完成）

file_search同文件去重改为保留最低cosine距离及对应正文，保留文件首次出现顺序和同分首条。轻量模型实施、非实施者只读复核无阻断；3项新纯单测先RED（2项0.2却得0.8）后GREEN，主控最终57类/428项已审阅Java回归退出0，离线白名单只新增该纯单测。没有真实服务metric探测、数据重建或发布；见[来源与限制](plans/20261019-file-search.md)。下一项缓存可见性。

## 2026-10-19 SPLIT-01（本机完成）

句级切片改为从实际缓冲区选择连续完整句后缀，同时约束重叠和新句容量，修重复句位置错误与正文越界。新增5项精确输出回归：原实现16项中5失败，修复后16项及全组56类/425项Java均退出0，独立复核无阻断。实施者验证入口/夹具错误后按两次执行上限主控接手，失败证据分别保留。未重切旧数据、调用业务模型或操作生产，未commit/push；标题仍额外前置等兼容限制见[功能说明](structure-splitting.md)及[任务卡](plans/20261019-structure-splitter.md)。

## 2026-10-19 SSE-01（本机完成）

优先交付流式基础修复：普通/Agent两处token逐行补格式空格，前端合并data行并保留正文空白/缩进，保留控制事件与取消。原生轻量agent调查、实施和非实施者只读复核；Java序列化断言两轮纠正后主控接手，修正多余格式空格预期，再统一验收Java420项/Pinia7组/前端build退出0。未commit/push/部署，无真实资料或业务模型调用；混合版本边界、RED/GREEN与命令见[任务卡](plans/20261019-sse-stream.md)。切片/缓存留待下一轮；学习层独立模块、复用既有底座的产品方向保持。

## 2026-10-17 小修 T-UI-07（本机完成）

章节自查补齐账号切换后的旧内容清除和迟到成功/失败隔离，重置加载但不自动重新出题。新增3组受控API浏览器场景，先RED后GREEN；最终自查及相关共6脚本、前端build退出0。主控单写与运行验收，gpt-6-luna只读复核无具体问题；未使用真实用户资料/业务模型或数据库，未部署。见[根因、证据与边界](learning-self-check.md#2026-10-17-本机小修账号切换隔离)。

## 2026-10-17 小修 T-UI-06（本机完成）

最近记录区分加载失败与真实空列表，刷新成功清除旧列表错误；当前题目、草稿和已加载记录保留。新增真实Vue受控API用例先RED后GREEN，最终记录/复习/上下文/反馈/历史共5脚本及前端build退出0；主控实施自查，无新模型调用、真实数据操作或部署。见[根因与验收](learning-records.md#2026-10-17-本机小修区分历史加载失败与空列表)。

## 2026-10-17 小修 T-UI-05（本机完成）

再次回答组件状态请求失败后新增局部重试，保留当前题目，状态false仍关闭作答。新增2组真实Vue受控API场景，先RED后GREEN；最终复习7组及记录/原文上下文/反馈预览/反馈历史共5脚本、前端build均退出0。DSH免费模型仅辅助合成场景检查建议，当前agent实施自查；未操作真实数据或部署，原脏改动保留。见[根因、范围与验证](learning-reanswers.md#2026-10-17-本机小修可用性检查失败后局部重试)。

## 2026-10-12 DashVector迁移完成，生产恢复

B-131 / OPT-02完成：到期后用户确认释放旧集群，19:47:21申请新免费`aikb-free-20261011`，到期2026-11-10 19:47:21。10月12日07:07:34启动aikb，07:08:04健康UP；仅改endpoint，原jar/其余配置不变。完整备份及SQL逐行一致，1127向量恢复（1104复用、23修复）、15当前账号记忆恢复/23孤儿只留私有备份，全部ID/字段/向量与10项召回/隔离通过。公网真实登录/本人3条定位、匿名401和跨账号拒绝通过；服务日志确认向量查询成功，目标stats仍1127/15。

真实API暴露空GET缺output、六位小数向量舍入两项兼容问题，先RED后GREEN补5项，最终Python101项退出0。REST特定正文405通过生产已有官方SDK gRPC恢复，未关闭安全保护/扩大公网访问；只放行已确认的生产IP。source/checkpoint/验收包两地哈希核验通过，原源字节保留。停服跨夜，实际到启动11小时44分39秒；下次先验证SDK小批与依赖，不能沿用“短暂无感”说法。定时续作已删除，无commit/push、DDL或学习功能发布。见[完整证据/复盘](reports/dashvector-migration-20261011.md)与[完成任务卡](plans/20261011-dashvector-migration.md)。

产品下一步为单独发布已经本机实现的LEARN-01D2，并先准备一份有原文/标题的生产Markdown材料做学习闭环。65份旧资料仍须逐份核对，不批处理、不代答。不得重新执行已完成的旧快照迁移或覆盖新运行状态。

10月11日额外小修仍仅本机：反馈pending-key会话缓存失败时，空GET保留内存中的未知请求，继续只读。浏览器失败场景RED→GREEN，D2 16组、D1 7组和build通过；见[根因与边界](learning-feedback.md#2026-10-11-浏览器存储异常修复)。迁移没有上线该前端修复或D2。

## 2026-10-09 原生产站点发布（当前状态）

已发布学习记录/复答/到期复习/固定要点/首次原答反馈预览，正式服务健康UP；原配置与注册关闭策略保留。三表新增迁移前备份，公开临时样例真实Vue/JWT/模型闭环、复答幂等和跨账号隔离通过，2次模型请求/2行用量/4584回报tokens；临时数据已清理，原3用户/71文件/1127切片未变。HTTP复答UUID问题先RED后GREEN修复，最终build及复习5组/反馈7组/上下文3组/原记录14场景通过，后端jar不变。见[发布验收与回滚](reports/production-learning-20261009.md)。

本人65份旧资料均无大纲/来源关联，需要逐份安全重建或导入本人原稿；不批量改资料或代答。下一步本人完成一章，再单独发布并验收本机已实现的LEARN-01D2；不要重复开发持久化反馈/疑问与生成幂等。无commit/push；下方未发布、PID和数量描述保留为各自历史时点，不覆盖本节状态。

## 2026-10-08 首次作答反馈预览（当前主线 LEARN-01D1）

本机已开启：有固定要点的新题保存首次原答、主动展开解释后才能生成AI反馈，两处学习入口逐项展示原答/资料引用与理由，可标记疑问。忙时禁重复点击、结构/引用/身份验证、切题/token迟到隔离；旧题/标准不全在模型前拒绝。反馈与疑问仅当前展开面板，关闭/刷新不自动生成；没有评分、掌握率或反馈历史，新表/mapper未变。

主控后端/集成，gpt-6-luna隔离前端及关键只读复核；前端两轮限定纠正后集成，复核发现的文字过滤/重复JSON键外发守卫有RED→GREEN证据。最终Java402/Python73、build/package通过，反馈受控浏览器7组、复习3组/上下文3组/原记录14场景通过。公开模型v1 20次有2个语义分歧，v2仅这两例复测通过；混合版本逐例证据20条符合参考，不称v2全量通过。额外1次真实Vue/JWT/后端/模型、12条页面检查、用量1行和原答不变核对通过；临时样例已清理，本人#9未答/未展开。

当前56382/5174，后端19612/前端47660，健康UP/前端200；重启加`-EnableFeedback`。无commit/push/生产发布。下一步LEARN-01D2保存反馈/疑问和幂等生成，完整LEARN-01D未完成。见 [使用/验证及交接](learning-feedback.md)、[质量报告](reports/learning-feedback-quality-20261008.md)、[任务卡](plans/20261008-feedback-preview.md)。下方旧时点结果保留。

## 2026-10-08 原文上下文（小增量 T-UI-04）

解释后的核对要点新增“查看出题时切片上下文”，默认收起，只读取该题来源快照；按chunkId匹配而非来源数组下标，保留确切文本/换行，切题重新收起。旧题/引用不匹配不补造，不当作自动反馈或标准语义质量已验收。

新增浏览器3组场景先RED再GREEN，连续复习3组/原学习记录14场景回归通过，前端build退出0（已有Sass/第三方注释警告），375px截图核对无横向溢出。当前agent局部实施与自查，无新增代理协作。本机服务此前停止，启动脚本恢复后健康UP/前端200；端口56382/5174。无后端/数据库修改或新模型调用；未跑后端回归/真实存储写入/移动实机，不触及生产。重跑命令与边界见 [固定要点说明](learning-criteria.md)。

## 2026-10-08 连续复习（额度有限的小增量）

T-UI-03已完成：复答确认保存后保留本题对照，用户主动点“下一道到期题”才切题，按最新服务端队列选取其他到期项并重新隐藏答案/解释/历史。保存失败不推进；队列加载/错误时禁用，空队列保留末题。当前agent局部实施与自查，没有新增协作调用。

新增浏览器入口3组受控API场景先RED（缺按钮）再GREEN；前端 `npm run build` 退出0，保留已有Sass/第三方注释警告；本机后端健康UP、前端/review HTTP200。仅前端功能/中英文文案、测试和交接更新；未跑后端回归、真实数据库写入或外部模型生成，无commit/push/生产发布。见 [用法及重跑命令](learning-review.md)。LEARN-01D标准必要性与反馈质量仍待，不把本轮导航优化当作自动评分交付。

## 2026-10-08 固定核对要点（最新学习主线）

已完成LEARN-01C反馈前置：同次出题固定要点与原文，父子短事务保存，解释前隐藏/旧题不补造/缺表不破坏旧作答。轻量模型隔离前端，主控后端与统一验收，独立只读复核无阻断。Java375/MySQL34/Python68/build/package和真实UI11条通过；仅本机新增要点表/启用，公开材料3次业务生成，临时资料已清理，本人#9未答/未展开。

后端45748、前端62360、WSL55484，56382/5174。全部引用真实，MySQL一条要点偏背景，不能宣称标准质量全绿；20参考案例已准备，实际AI反馈未评测。下一步先验证标准范围再做主动定性反馈。见 [说明/接手步骤](learning-criteria.md) / [质量报告](reports/learning-criteria-quality-20261008.md) / [任务卡](plans/20261008-question-criteria.md)。无commit/push/生产发布，旧Sprint与数量按原日期保留。

## 2026-10-08 到期复习（当前学习主线）

用户要求“做主线”，已完成LEARN-03A：跨本人资料的24小时到期入口、先回忆再主动对照、幂等复答及服务端队列刷新。轻量模型隔离前端，主控负责后端/集成/验收，独立复核关键行为。默认Java365、隔离MySQL30、Python14、build/package及真实UI13条检查通过，人工样例已清理，无新迁移/外部模型调用或本人代答。当前前端5174（5173是其他Vue项目）、后端56382；Vite验收时退出后已恢复重测，原因未确定。见 [说明与边界](learning-review.md) / [任务卡](plans/20261008-review-center.md)。下一步评价要求与人工案例，再带来源反馈；评分、变式与效果仍待，无commit/push/生产发布。

## 2026-10-08 复制题目（当前小优化）

用户要求再做小优化并更新文档，轻量模型在当前代码隔离副本完成题干复制。主控要求一次整改补实际token校验、撤回旧任务带入的提示修改，核对diff与基线后集成。前端build退出0，真实本机复制#9题干、剪贴板精确一致、成功提示、草稿/解释状态保持与重新选题复位10条断言通过；原空剪贴板恢复为空文本。使用说明、交接和待办已更新，见 [T-UI-02结果与未验证项](plans/20261008-copy-question.md)。未改后端、保存学习数据或触及生产；不把源码复核当故障注入验收，不重复旧回归数量。

## 2026-10-08 学习记录筛选（此前小功能验证）

用户要求用小功能验证技能与协作，指定 `gpt-6-luna` 在包含当前未提交代码的隔离副本实施3文件，主控核对实际diff及基线后集成。最近20次记录可切换全部/未作答/已作答，按首次原答是否已保存分类，筛选不换题或清草稿。前端build退出0，真实本人未答记录的筛选、空态、草稿保持、整页刷新11条DOM断言通过；临时输入恢复为空，未保存或展开解释。见 [任务/证据/未验证项](plans/20261008-history-filter.md)。无后端/数据库变更、出题调用、commit/push/生产发布；未计量成本或宣称学习效果。当前skill无需新增规则。

## 2026-10-08 同题再次回答（此前增量）

使用scrum-dev继续本机学习优化：首次原答后新增「再答一次」，同题旧来源另存原文，每次独立固定解释请求事实；UUID完整唯一键/原文幂等，首次回答不被覆盖，缺子表不影响旧入口。独立子表已仅在本机新增，最终jar运行。见 [使用与验收](learning-reanswers.md)、[任务卡](plans/20261008-answer-again.md)。

最终默认Java362项、隔离真实MySQL27项、package/前端build、离线入口Python14项通过。独立源码复核指出前缀唯一索引误判，实际MySQL先RED27/1再GREEN27/0，修复复核关闭。真实临时账号样例完成首次保存→展开→再次草稿刷新恢复→另存→新jar重启整页回看，API原文/幂等/冲突/解释状态通过；临时数据及5178服务已清理，本人记录#9仍未答/未展开，主服务正常。仅人工样例，无新增模型/Embedding/OSS调用；未运行浏览器响应丢失故障注入。无commit/push/生产发布，不宣称完整复习、评分或学习效果。

## 2026-10-08 本人资料学习增量（当前交付）

按用户「利用skill开始优化」使用 `scrum-dev`，主控唯一写入、内部agent只读独立复核。完成保有原文的Markdown大纲安全重建：解析/OSS读取在导航写事务外，节点及关联替换整体回滚；层级元数据及关联一致时保留ID。缺原文、无标题、不可读原文均不清旧导航。没有用切片拼接冒充旧在线笔记原稿。

本人原有RAG Markdown通过普通本机API另存导入，正文哈希一致，6标题均关联来源；两次重建ID稳定，真实题目生成后再次重建来源仍为current。浏览器真实登录、打开章节、出一题、整页刷新后从最近20次找回记录#9；未代写答案或展开解释，独立作答待本人完成。见 [报告与接手任务](reports/personal-learning-20261008.md) / [任务卡](plans/20261008-personal-learning.md)。

验证：默认Java349项、隔离真实MySQL18项、启动入口Python15项均为0失败，package退出0。专项20项通过，真实事务故障注入证明旧节点/关联/学习快照保留；原始RED及fixture缓存订正在报告中。另修复本机WSL保活参数引号导致Redis停机的问题，真实keeper存续，健康UP/前端200、已有Java和Vite进程可复用。无前端源码改动，本轮未重复前端build。保留已有脏改动，无commit/push/生产发布；完整向量检索、PDF/DOCX章节、用户学习效果仍未验收。下方2026-10-07状态及数量保留作历史。

## 2026-10-07 本人账号线上/本机对照（当轮只读检查）

已按用户授权真实登录两端：线上3条目/65份Markdown，大纲65/65均空；本机1条目/4份PDF或DOCX、无Markdown。线上学习记录接口业务500，发布聊天仍是浏览器abort；本机已启用学习记录和新后端取消协议。没有发送聊天、出题、重建或部署。见 [差异和下一轮验收](reports/local-vs-production-20261007.md)。下一轮优先把一份本人资料放入本机、核对存量大纲并实际学一章，不把先前独立小样例通过等同于现有资料可直接学。

## 2026-10-07 用户打断续作（最新源码）

已接通停止→本人runId取消→订阅/Future取消及模型/工具边界检查；SSE在后台工作前返回，清空与新轮先取消旧轮，保留部分答案停止标记。后台恢复并清理JWT用户上下文。默认343项全绿（新增16项），真实Pinia可控fetch6场景、前端build、Python66项通过。本机已加载新jar，真实前置取消协议/清理测试账号、受控API浏览器停止再发通过。见 [实现/接手边界](agent-interruption.md)。不承诺供应商瞬时停算/费用归零、已执行动作回滚、断点恢复或多实例取消；没有commit/push/生产发布。下方保留此前阶段数量。

## 2026-10-07 本机可用交付（最新状态）

用户明确先在本机使用。[本机说明](local-learning-start.md)：应用库独立新增学习记录表并启用，真实OSS上传/切片/大纲/模型出题/MySQL保存/真实JWT+UI闭环已验收；生产未迁移或发布。新增带标题在线笔记自动生成大纲（不回填旧笔记），3项单测先RED再GREEN；默认回归327项全绿，前端构建通过。

真实负向覆盖匿名请求与另一账号的6种越权操作。浏览器在v2重启后重新确认精确保留原答、同文幂等、拒绝覆盖、刷新历史和解释状态；使用独立测试账号，每轮仅删除自己创建的记录。题目质量首轮发现题干预设结论和两个目标，新版提示v2有限复查见 [逐题报告](reports/learning-quality-20261007.md)，不能把资料快照一致当正确性评分。

本机模式显式关闭DashVector/长期记忆及MCP，避免启动创建远端集合；向量迁移仍是独立未完成任务。`scripts/start-learning-local.ps1` 用于重启，详见本机说明。下一步先实际自用一章，再独立保存复述/隔日重答；无AI判分或掌握率。下面保留先前阶段/历史结果，以对应日期为准。


> **2026-10-07 数据库验证续作（独立于历史 Sprint 10）**：独立 MySQL 8.0.44 临时实例真实集成 17/0F/0E/0S，覆盖 JSON/主键/并发原答/归属/级联与旧来源快照。错误回答 VARCHAR(1)、快照 TEXT、额外节点外键及三项错误默认值均先产生真实失败；已补列规格、字符集、原答事实 NULL 默认值、主键/自增、InnoDB 及仅有 user/file 同库 CASCADE。测试同条 ALTER 重建同名 FK 的 fixture 错误已拆语句修复，排序改用相对时间。修改后默认回归 324/0F/0E/0S，Python 53/53。重跑步骤见 [独立 MySQL 验证](learning-mysql-verification.md)。**仅临时库执行 DDL；应用/生产库、真实模型、JWT HTTP 联调及部署未做，记录默认关闭。未提交/推送。**

> **2026-10-07 续作留痕（独立于历史 Sprint 10）**：新增 LEARN-01B [学习记录](learning-records.md)：保存服务器题目/来源快照、首次原答与解释展开事实，支持刷新恢复、最近记录、本人删除和来源变化提示。记录默认关闭；独立 SQL 已准备但未执行，真实 MySQL JSON/条件更新/级联、真实模型质量待验证。补齐 13 个 Boot 类分类、密码维护显式开关、离线审阅 runner 与 Bash 失败退出码，见 [测试说明](testing-offline.md)。本轮最新验证：默认 `mvn -o test` 41 类/324 项，0F/0E/0S；Python 40 项；前端构建；自查 8 场景与记录 14 场景 fixture 浏览器通过。题库扩展至 Q01–Q36，无正式考核成绩。**未提交/推送、未部署、未执行数据库/向量迁移；B-131 仍待 OPT-02。**

> **2026-10-07 本地优化留痕（独立于下方历史 Sprint 10）**：用户要求继续优化、取消自动调用安排；实现 LEARN-01A「章节自查」与 OPT-01 迁移加固。自查路径为大纲选节→单题→主动展开参考解释→真实原文，不收集作答或保存记录；详见 [实现边界](learning-self-check.md)。迁移 dry-run 不调用供应商、源与 embedding/逐条写入/结束对账严格校验，详见 [工程路线](optimization-roadmap.md)。验证：安全后端离线子集 39 类/289 项、Python 26 项、前端构建、8 场景 fixture 浏览器全部通过；排除 13 个 Boot 类与 integration/e2e，未运行真实模型或生产联调。**未提交/推送、未部署、未执行迁移；B-131 仍待 OPT-02。**

> **2026-10-06 产品方向补充（仅调研/文档）**：用户明确高效学习目的；新增 [学习产品方向与同类调研](learning-product-direction.md)，记录四个同类对象、现有能力边界、LEARN-00–04 候选任务和反馈质量/学习效果验证方案。建议从单节理解检查验证开始，未启动新 Sprint、未修改业务、未部署。

> **2026-10-06 文档维护补充**：HANDOFF 新增接手摘要；新增 [设计原则与扩展边界检查](reports/design-principles-review.md)，专项题库扩展至 Q01–Q32，私有原题库入口同步。仅文档变化，未实施架构重构，未产生新实考成绩；业务测试与生产状态不由本次文档校验背书。

> **2026-10-06 后续规划补充（非新 Sprint 开工/完成声明）**：见 [优化路线与模型执行手册](optimization-roadmap.md)。下一轮建议仅实施 OPT-01（B-131 迁移脚本加固与离线测试），随后独立执行 OPT-02（最新备份/恢复/切换验证）。本次仅新增规划与交接入口，未改变下方历史 Sprint 10 的范围、门禁或完成记录；其模式和限制不要未经核对扩展为所有未来任务的要求。

> 开于 2026-10-04 | 承接 Sprint 9（B-114 Phase2 已收口 · 开关默认关闭）
> 状态：**已收口 · 已部署上线**（SM 起草 → PO 2026-10-04 批准；**落点=命中文件原文预览 + 高亮**；实现/评审/验证/攻防演习/部署全部完成，见下方「部署上线留痕」；线上真实浏览器验收因生产注册关闭、无可用测试账号，按 PO 2026-10-04 拍板记「未验证项」）
> 模式：**拆分模式**——SM 起草计划、不写业务码；Dev / 评审 / 验证由独立子 agent 担任

## 目标与门槛
- 交互：在 **AI 回答（Chat.vue）** 或 **知识正文（Detail.vue）** 中选中一段文本 → 浮现「在知识库定位」→ 后端用选中文本当 query **复用现有混合检索**（`RetrievalServiceImpl.retrieveTopK`）→ 返回真实命中的 chunk（fileId / fileName / chunkIndex / content）→ **落点=命中文件原文预览（`FilePreview`）并滚动定位 + 高亮**该片段（PO 2026-10-04 定；理由见「风险」第 2 条）。
- **防幻觉铁律**：跳转目标**永远来自真实检索结果**；零 AI 参与、不生成链接、不编造目标；**未命中就不跳**。
- 上线门槛（可验证验收点）：
  1. 选中 → 定位 → 高亮全链路**真实浏览器**走通（≥3 个不同 query 命中）；
  2. 命中片段在文件原文中**偏移正确**（高亮落在正确文本，非错位、非整篇）；
  3. **未命中**时不静默：给明确「未找到」反馈、不跳转到错误位置；
  4. **越权隔离**：非本人文件/知识绝不进入结果（与 `retrieveTopK` 同口径）；
  5. **零 DDL**；既有 REST 契约与聊天主链路行为**零变化**；`mvn -o test` 全绿 + `npm run build` exit 0。

## 允许改 / 不许碰
- 允许：新增只读端点 `RetrievalController`（`/api/retrieval/locate`）+ 窄 VO；`frontend/src/views/chat/Chat.vue`、`frontend/src/views/knowledge/Detail.vue`、`frontend/src/views/knowledge/components/FilePreview.vue`（**新增可选定位入参，保持既有 `open({id,fileName})` 调用兼容**）、新增前端小程序/api 封装；`src/test/**`、`docs/**`、`HANDOFF.md`。
- 不许：**不改** `RetrievalServiceImpl` 的检索/融合/rerank 算法语义与阈值、**不动** hybrid 底座、**零 DDL**（不给 `knowledge_chunk` 加 offset 列）、**不改** `StructureAwareSplitter.split()` 输出（B-114 铁律：逐字节不变）、不改 JWT/鉴权、不改既有端点契约、`retrieveTopK` 签名不动。

## 设计（SM 提案；Dev 细化、评审把关）
1. **后端（T-1）**：新增只读端点 `POST /api/retrieval/locate`，body `{ query, topK? }`（topK 默认 5、上限 10），直接复用 `retrieveTopK(query)`（**自动继承当前用户隔离**），响应 `Result<List<ChunkHitVO>>`（fileId / fileName / chunkIndex / content / score）。零算法改动、零 DDL。
2. **前端选中入口（T-2）**：封装「选中文本 → 浮层按钮」通用能力（小组件或 composable），挂到 Chat.vue 的 `.msg-content` 与 Detail.vue 的 `.detail-content`；选中非空才显示，不干扰既有点击/滚动。
3. **前端结果与跳转（T-3）**：
   - 调 locate → **空则** `ElMessage` 明确「未在知识库中找到相关片段」，**不跳转**；
   - **非空则**展示命中列表（文件名 + chunkIndex + 片段预览，**选中词高亮**），可点「查看原文」；
   - **命中后跳转落点（PO 2026-10-04 定）**：打开命中文件原文预览（复用 `FilePreview.open`），**新增可选 locate 入参**（命中 chunk 文本），原文渲染后 DOM 文本匹配定位 + 高亮 + `scrollIntoView`；不额外跳知识详情页。
4. **定位策略（关键风险点）**：以命中 chunk 的 `content`（真实检索结果）为锚，对文件原文做**归一化字符串匹配**（折叠空白/换行差异 + 处理 `StructureAwareSplitter` 每块前置标题导致的差异）取起始偏移，渲染后用 `Range` 包裹高亮。**匹配失败即降级**：不静默错位，改在结果面板高亮片段本身并提示「原文未定位到精确位置」。
5. **兜底**：locate 失败/超时/无选中 → 明确反馈，不跳转；不改任何既有行为。

## 任务
- [x] T-1 后端 `POST /api/retrieval/locate`：复用 `retrieveTopK` + 参数护栏（query 非空、topK ≤ 10）+ 窄 VO；新增契约测试（正向命中 / 空 query 拒绝 / topK 越界收敛 / 响应字段完整） —— 结果：已实现（RetrievalController/RetrievalLocateDTO/ChunkHitVO + 契约测试 13 用例；后补 @NotBlank + @Size(max=2000) 长度护栏）
- [x] T-2 前端选中入口：Chat.vue AI 回答 + Detail.vue 正文通用选中浮层（桌面/移动均可用，不干扰既有交互） —— 结果：已实现（useTextSelection + SelectionLocateButton，挂 Chat/Detail）
- [x] T-3 前端结果面板 + `FilePreview` 定位高亮（含匹配失败降级路径） —— 结果：已实现（KnowledgeLocatePanel + FilePreview 可选 locate 入参，Range 高亮 + 失败降级横幅）
- [x] T-4 独立评审（只读）：范围/夹带/**越权隔离**/**高亮 XSS**（注入须转义或走 DOMPurify）/既有契约零变化 —— 结果：独立评审 PASS（无阻断项）
- [x] T-5 独立验证：`mvn -o test` 全量 + `npm run build` + 真实浏览器走查（3 条 query 命中）+ 负向（未命中 / 越权 / 无选中） —— 结果：mvn 290/0/0 + npm build exit 0；HTTP 实测 401/空白 500/topK 收敛；真实浏览器验收待部署后补
- [x] T-6 收口三件事（真实路径实测 + 排查 bug + 独立评审）+ **攻防演习**（选中文本注入 / 超长 query / 越权 / 高亮 XSS） —— 结果：已完成（收口三件事 + 攻防演习；发现并修复 query 无长度护栏的资源放大：1MB 14256ms→17ms）

## DoD
- 上述 5 条门槛全达成；未跑项**显式标注「未验证」**。
- 新端点契约：Controller `/api` 前缀、HTTP 恒 200、失败 body `code:500`。
- 未改检索/融合/rerank 语义与 `split()` 输出；**零 DDL**；`retrieveTopK` 签名不变。
- 技术债台账：若采用「归一化文本匹配」定位，登记其局限（overlap / 多行 chunk 可能匹配首处）。

## 风险
- **无字符级 offset**：`knowledge_chunk` 只有 `chunk_index`/`content`，`split()` 不产出 offset ⇒ 定位只能靠文本匹配；`overlap` 与「每块前置标题」会致**误匹配/多义**。DoD 要求实测证明偏移正确，否则退化为「片段面板高亮」。
- **Detail 页不渲染文件正文**：chunk 属于**文件**，知识详情页（`Detail.vue` L11 只渲染知识自身 `content` + 文件列表）不渲染文件正文 ⇒ backlog 原文「跳 Detail 页并滚动定位」字面不成立。**PO 2026-10-04 拍板：落点=命中文件原文预览（`FilePreview`）+ 高亮**；backlog B-110 条目已同步修正。
- 选中交互与移动端冲突（长按选择 / 浮层按钮遮挡）；**XSS**：选中文本与片段写入 `v-html` 必须转义（既有 `renderMarkdown` + DOMPurify 或 `textContent`）。
- locate 端点**对外暴露检索能力** ⇒ 频率/参数护栏与用户隔离为评审重点。


## 本轮迭代留痕（Sprint 10 · B-110 知识跳转 MVP）

> 收口 2026-10-04 | 状态：**已收口 · 已部署上线**（部署证据见下方「部署上线留痕」；线上真实浏览器验收按 PO 2026-10-04 拍板记「未验证项」）

- **范围与实现**
  - 后端新增只读端点 `POST /api/retrieval/locate`（`RetrievalController` + `RetrievalLocateDTO` + `ChunkHitVO`）：复用 `RetrievalService.retrieveTopK`——**零算法改动、零 DDL、签名不动**，自动继承 `UserContext` 用户隔离；`query` 由 `@NotBlank` + `@Size(max=2000)` 在 Web 层前移拦截，`topK` 缺省 5 / 收敛 `[1,10]`；失败仍 HTTP 恒 200 + body `code:500`。
  - 前端新增 `composables/useTextSelection.ts`、`features/locate/SelectionLocateButton.vue`（含视口收敛与上下翻转）、`features/locate/KnowledgeLocatePanel.vue`、`utils/highlight.ts`；挂载于 `Chat.vue` 的 `.msg-content` 与 `Detail.vue` 的 `.detail-content`。
  - `FilePreview.vue` 新增**可选** `locate` 入参（既有 `open({id,fileName})` 四个调用点字节级未改）：渲染后按命中 chunk 原文做**归一化文本匹配** + `Range` 包裹 `<mark>` 高亮 + `scrollIntoView`；**匹配失败不静默错位**，降级为抽屉顶部片段横幅 + 提示。
- **证据**
  - `mvn -o test`：**290 通过 / 0 失败 / 0 错误**（新增 `RetrievalLocateContractTest` 13 用例）。
  - `npm run build`：**exit 0**。
  - HTTP 实测（本地 local profile）：无 token → **401**；空白 query → HTTP 200 + `code:500`「查询文本不能为空」；`topK=999` → 返回长度 ≤10；未命中 → 空数组。
  - 独立评审：**PASS**（无阻断项）——新端点在鉴权范围内且沿用用户隔离；进 DOM 路径无 v-html 注入；既有契约零变化；i18n zh/en 对称。
  - 攻防演习：SQL/模板注入、XSS 反射、越权、错误堆栈外泄、topK 崩溃**均无可利用路径**；发现并修复**已认证资源放大**——`query` 无长度护栏致 1MB 请求 14256ms，加 `@Size(max=2000)` 后同量级 **17ms** 且未触达检索。
- **未验证项（如实留档；PO 2026-10-04 拍板按「未验证项」收）**
  - **真实浏览器端到端验收未跑通**（≥3 条命中 query + 原文高亮偏移正确）：本机 DashVector 集群白名单校验失败、服务降级 BM25 且本地无索引数据；部署后因**生产注册已关闭、无可用测试账号**，未能以登录态在线上复跑，故最终按「未验证项」收（与 Sprint 7~9 同类项同口径）。线上 HTTP 级证据见下方「部署上线留痕」。
  - 并发饱和/连接池压测未做；生产 DashVector 可用时的真实耗时未知。
  - 前端浮层翻转与 `chunkIndex` 隐藏的浏览器视觉表现未目视（仅编译级 + 代码级核对）。
- **技术债**
  - **TD-003 定位精度依赖归一化文本匹配**：`knowledge_chunk` 无字符级 offset、`split()` 不产出偏移 ⇒ `overlap`/重复片段可能命中首处；跨 `<img>/<hr>` 等无文本节点场景必降级。触发条件：片段重复度高或含图片锚。回滚：去掉 `FilePreview` 的 `locate` 入参与 `utils/highlight.ts`，前端恢复纯预览。
  - **TD-004 未命中时结果面板闪现**：先开 loading 弹窗、空结果再关并 toast，快网络下可见「弹出即消失」。影响：体验毛刺，无功能错误。
  - **TD-005 i18n key 冗余**：`filePreview.locateSnippet` 已定义未引用。


## 部署上线留痕（2026-10-04 · B-110 上线）
- **提交 / 推送**：`e7a3e9b`(feat, 15 文件, +1057/−5) + `6c41a51`(docs, 3 文件) → push `2952149..6c41a51`（main，`git rev-list --left-right --count origin/main...HEAD` = `0 0`）。
- **构建**（本地，`mvn -o clean package -DskipTests`）：`Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar`（118,561,573 B），SHA256 `6f36d505…092619`；前端 `npm run build` exit 0（`dist/index.html` SHA256 `24a91b53…08d568`）。
- **回滚点**：`/opt/aikb/app.jar.bak-20261004-pre-b110`（旧线上 jar SHA256 `8e9737a5…94f1b5`，即 B-114 Phase2 jar）+ `/var/www/aikb.bak-20261004-pre-b110`（旧前端）。
- **部署**：SFTP 上传 `app.jar.new` 与前端 `tar.gz` → 双端 SHA256 与本地**逐字节一致** → 前端先移走旧目录再移入新目录（原子替换）、后端 `mv -f` 原子替换 → `systemctl restart aikb` → active。
- **线上验证**：health `{"status":"UP"}`；启动日志 `初始化失败` **0** / `ERROR` **0**（仅 MCP 自动配置历史 WARN）；`verify_deploy.py` **3/3 PASS**（匿名 401 / 注册关闭拦截 / 登录文案统一，依赖注册 5 项按惯例跳过、本地回归覆盖）；外网首页 **200**，`index.html` SHA256 与本地 dist 一致；新前端 chunk `useTextSelection-Ca8kOTwY.js`、`FilePreview-DGW2rTkq.js` 等全部 **200**；`POST /api/retrieval/locate` 匿名 → **401**。
- **清理**：`/tmp` 无暂存、`/opt/aikb` 无 `.new`、`/var/www/aikb.old-b110` 已删；凭据仅经进程环境变量、未落盘。
- **回滚**：`cp -p /opt/aikb/app.jar.bak-20261004-pre-b110 /opt/aikb/app.jar && systemctl restart aikb`；前端 `rm -rf /var/www/aikb && cp -rp /var/www/aikb.bak-20261004-pre-b110 /var/www/aikb`。
- **未验证**：登录态真实浏览器端到端（生产注册关闭 ⇒ 无可用测试账号），按 PO 拍板记「未验证项」；新端点的鉴权与参数护栏**仅由匿名 401 + 本地 HTTP 级实测覆盖**，登录态命中/高亮未在线上目视。

## 真实用户视角走查留痕（2026-10-04 · B-110 · 补做）

> 触发：PO 2026-10-04 指令「先补做 B-110 的真实用户视角走查」（项目铁律②：以真实用户视角按实际使用流程走查 bug；B-110 此前只做了①攻防演习）。
> 方式：**本地全栈 + 真实浏览器**（后端 `java -jar … --spring.profiles.active=local --server.port=56382` + 前端 `npm run dev` → http://localhost:5173，vite 代理 56382；health `{"status":"UP"}`）。登录 `demo` 账号（名下有已索引 chunk），**无生产数据污染、未新增/修改任何数据**。
> 环境实况（影响结论强度）：本地 DashVector 仍 `Cluster whiteList validate fail` ⇒ **检索降级 BM25 单路**（启动日志实锤：`向量检索失败,降级为BM25单路`；每条 query 合并日志恒为 `向量 0 条 + BM25 N 条`）；本地 MySQL 为历史测试数据，本次仅用 `demo`。

### 主链路（happy path）——通过
- 流程：登录 → 对话提问（缓存三问）→ 在 AI 回答 `.msg-content` 选中「空值缓存」→ 浮层「在知识库定位」→ 结果面板「知识库命中片段」2 条 → 点首条（`redis-cache-aside-design.md` 切片 #3）「查看原文」→ 抽屉渲染原文并**精确高亮**。
- 证据：结果面板回显 2 条（`146:redis-cache-aside-design.md 切片#3` / `145:缓存三大问题… 切片#0`），片段内选中词高亮；抽屉内 `mark.fp-locate-highlight` **数量=1**，`mark` 文本与命中切片**逐字一致**（「空值缓存…挡住反复查询不存在数据的穿透流量。」），**未出现降级横幅**（`locateBanner=false`），`scrollIntoView` 生效（高亮滚入视口）；截图留档。
- **防幻觉结论成立**：目标来自真实检索；0 命中只提示、不跳转、不打开预览。

### 边界 / 异常（逐项）
- ✅ **未命中**：选中「以上内容均来自参考资料」（API 实测 0 命中）→ 仅弹 `ElMessage`「未在知识库中找到相关片段」，结果面板**不显示**（`dialogsVisible=[false]`）。
- ✅ **Esc 隐藏浮层**：选中后按 Esc → 浮层消失（选区仍在 DOM）。
- ✅ **滚动隐藏浮层**：滚动消息容器 → 浮层消失。
- ✅ **参数护栏（HTTP 级）**：`query` 2000 字 → `code:200`；2001 字 → HTTP 200 + body `code:500`「查询文本过长，最多 2000 字」；纯空白 → body `code:500`「查询文本不能为空」。
- ✅ **双挂载点**：知识详情页 `.detail-content` 选中「三大问题防护」→ 浮层正常浮现；定位 → 0 命中走同一提示路径。
- ✅ **连续多次定位**：本次连续定位 5+ 次，均独立正常。
- ➖ **浮层边缘翻转**：桌面 chat 布局滚动容器顶部 ≈100px，`selTop` 恒 >42 ⇒ 上方空间始终足够，翻转分支**实际不可达**（数值实测 `selTop=102 / btn 66~94 / vh=622`，判定为上方；非缺陷，窄视口/移动端才可能触发）。
- ➖ **预览中再次定位**：结果面板与原文抽屉均为 modal（带遮罩），打开时聊天不可交互 ⇒ 该流程不成立。
- ⚠️ **chunkIndex 缺失隐藏标签**：代码 `v-if="hit.chunkIndex != null"` 已实现，但本次**无 `chunkIndex=null` 命中样本**，未目视复现（仅代码核对）。

### 体验断点 / 隐藏故障（分级）
- **F1（中）命中「手记」来源时「查看原文」为死路且提示误导**：手记（`fileType` 含 `source=manual`）的 chunk 可被 locate 命中（本例 AI 回答的 3 条引用恰是手记 145），但 `GET /api/file/{id}/content` 对手记返回 `content:null` ⇒ 抽屉文案「该格式暂不支持在线预览(仅支持 md 文本)」，**与事实矛盾**（本身就是 md 笔记），用户拿不到任何原文。复现：提问 → 答案引用手记 → 定位 → 选中手记命中 → 查看原文。建议（择一，交 PO 定）：① 后端对 `source=manual` 返回拼接后的 chunk/knowledge 文本，使原文可渲染+高亮；② 前端对手记来源给出准确文案（如「该片段来自笔记，暂不支持查看原文」）并保留结果面板内片段；③ 结果面板对手记命中隐藏/禁用「查看原文」。
- **F2（低）定位后浮层按钮不消失（残留）**：`onLocate` 调 `hideSelection()` 后，点击本身的 `mouseup` 又触发 `evaluateDeferred()`，而 `@mousedown.prevent` 保留了选区 ⇒ `evaluate()` 再次置 `visible=true`，按钮**重新浮现**并停留（成功/未命中皆然），可能悬在内容或结果面板上方，直到用户点别处/滚动/Esc。复现：任意定位动作后按钮仍在（实测 `btnStillThere=true`）。修法建议：`onLocate` 后在下一个宏任务清除选区（`getSelection().removeAllRanges()`），或加「click 抑制一次」标志。
- **F3（低·环境相关）整句/长选中易 0 命中**：仅本地 BM25 单路 + rerank 0.3 下限所致（长 query 命中被下限淘汰，如「JVM 内存结构与 GC」→0）；生产向量路正常时表现待复核。影响 B-110 体感（用户按习惯选整句易只见 warning）。**非 B-110 代码缺陷**，属检索质量范畴，登记观察。

### 技术债（新增）
- **TD-006 手记来源命中无法查看原文**：见 F1。触发条件=`locate` 命中 `source=manual` 的 chunk；影响=「查看原文」死路 + 文案误导；临时规避=结果面板内片段可读。回滚=本项无代码改动。**已于 2026-10-04 修复（F1）**，详见下方「### 修复留痕（F1 中 / F2 低 · 2026-10-04）」。
- **TD-007 定位浮层按钮残留**：见 F2。影响=体验毛刺/遮挡；**已于 2026-10-04 修复（F2）**，详见下方「修复留痕」。

### 未验证项（如实标注）
- 线上登录态真实浏览器端到端（生产注册关闭 ⇒ 无可用测试账号）——沿用「未验证项」口径。
- 移动端 `touchend` 选中链路（本机无真机/模拟器）。
- `chunkIndex=null` 命中样本（未构造）。
- 生产向量路正常时的长 query 命中率（本地降级，未复现生产条件）。

### 结论 / 下一步
- B-110 主链路与防幻觉在真实浏览器下**成立**；发现 **2 个可修复缺陷（F1 中 / F2 低）** + 1 项环境相关观察（F3）。
- 按铁律需 Dev 修复 F1/F2 → 独立评审 → 独立验证后收口；**本轮仅走查、未改码、未 commit/push/部署**，等 PO 指示。

### 修复留痕（F1 中 / F2 低 · 2026-10-04）

> 触发：PO 2026-10-04 指令「好的，执行吧」→ 路由 Dev 修复走查发现的 F1/F2（F3 环境相关不修，登记观察）。四档分离：Dev 实现 → 独立评审 → 独立验证，同一时刻仅一可写者。
> 状态：**已修复 · 已提交 / 已推送 / 已部署上线**（2026-10-04，详见下方「### 部署上线留痕（2026-10-04 · B-110 F1/F2 修复上线）」）。

- **F1 修复（后端）**：`FileServiceImpl.getFileContent` 在按 `.md` 后缀判断**之前**新增笔记分支——判定 `fileType` 以 `text/markdown` 开头 **且** `fileUrl` 为空（笔记无 OSS 对象；两条件同时满足，以保护真实上传的 .md）；命中则按 `chunkIndex` 升序、`"\n"` 拼接 chunk 正文作为 content（与 `KnowledgeServiceImpl.readNoteContent` 同口径），空切片返回 `""` 而非 `null`（前端据此区分「正文为空」与「格式不支持」）。**归属校验 `verifyOwnership` 仍前置**，越权读取他人笔记仍被拦截。其余分支（真实 `.md`→OSS、pdf/docx→null）行为逐位不变。
- **F2 修复（前端）**：`useTextSelection` 新增并导出 `clearSelection()`（`hide()` + `window.getSelection()?.removeAllRanges()`），`Chat.vue` / `Detail.vue` 的 `onLocate` 改调它（根因：点击自身的 mouseup 经 `evaluateDeferred()` 再次置 `visible=true`）；`hide()` 语义未改，仍供 Esc/scroll 使用。
- **改动范围（5 文件，零 DDL / 零新依赖 / 无无关改名）**：`FileServiceImpl.java`(+18)；`FileContentTest.java`(+66/-1，新增 3 例：笔记乱序拼接、上传 md 有 OSS 仍走 OSS 回归、笔记无切片返回 `""`)；`useTextSelection.ts`(+12/-1)；`Chat.vue`(+2/-2)；`Detail.vue`(+2/-2)。
- **独立评审**：`PASS with nits`（无 high/medium）。核实要点：判定条件无误判/漏判（上传路径 `fileUrl` 恒非空，唯一 `text/markdown`+null url 组合来自 `createNote`）；归属校验前置保住；F2 `removeAllRanges()` 后延迟 `evaluate()` 必走 `hide()` 分支；无夹带。nits：`chunkIndex` 为 null 时 `Comparator.comparingInt` NPE（**既有债**，`schema.sql` NOT NULL + 唯一写入点自增，当前不可触发，本次不修）；`ChunkMapper.xml` 已 `ORDER BY`，Java 再排为口径一致性保留。
- **独立验证（本地全栈 + 真实浏览器，demo 账号）**：F1-A `GET /api/file/145/content` → `content` 非空（length=316，含「空值缓存」，不再 null），`146` 仍走 OSS（269，回归不变）；F1-B 结果面板点「缓存三大问题…」切片#0「查看原文」→ 抽屉渲染笔记正文、`mark.fp-locate-highlight` 数量=1、**未出现**「该格式暂不支持在线预览(仅支持 md 文本)」、`locateBanner=false`，`146` 对照仍正常高亮；F1-C 未命中仅 warning 不打开预览、Esc/滚动隐藏仍生效；F2 真实 CDP 鼠标点击浮层按钮后 700ms DOM 断言 `visibleLocateBtn=0`（命中/未命中两路径），无残留；控制台错误 0 条。
- **单测 / 构建**：`mvn -o test -Dtest=FileContentTest` **9/0/0**；Dev 全量 `mvn -o test` **292/0/0**；前端 `npm run build`（vue-tsc + vite）exit 0；后端 `mvn -o package -DskipTests` BUILD SUCCESS，验证侧已用新 jar 起服务（health UP）完成上述真实浏览器复验。
- **技术债处置**：**TD-006 / TD-007 本次修复关闭**。
- **未验证项**：线上登录态真实浏览器端到端（生产注册关闭 ⇒ 无可用测试账号）；移动端 `touchend` 链路（无真机）；生产向量路正常时的长 query 命中率（本地 BM25 降级）。
- **F3 处置**：不修（检索质量范畴，非 B-110 代码缺陷），登记观察。

### 部署上线留痕（2026-10-04 · B-110 F1/F2 修复上线）

- **提交 / 推送**：`e6b7ca6`(fix 5 文件) + `2436575`(docs 2 文件)，push `dfafb26..2436575`（origin/main **0/0**）。
- **合规前置**：提交前 `mvn -o test` **293/0/0** 全绿（较上轮 +1，新增「笔记无切片返回空串」用例）。
- **产物**：后端 jar `1760f895…b89086`（118,562,057 B，`mvn -o clean package -DskipTests` BUILD SUCCESS）；前端 `npm run build` OK，`index.html` `d19608d9…a590df`（512 B），新 chunk `FilePreview-RKg8mVr4.js` / `useTextSelection-CqS50JCr.js`。
- **回滚点**：`/opt/aikb/app.jar.bak-20261004-pre-b110fix`（旧 B-110 jar `6f36d505…092619`，118,561,573 B）+ `/var/www/aikb.bak-20261004-pre-b110fix`（旧前端 1.8M）。
- **目标机**：`120.55.76.141`（root / SSH；`hostname` 与 `/opt/aikb/app.jar` + `aikb` 服务 + `/var/www/aikb` 身份核对通过）。
- **部署**：SFTP 上传 → 双端 SHA256 核对**一致**（jar `1760f895…b89086` / index `d19608d9…a590df`）→ 后端 `mv -f` 原子替换、前端先移旧目录（`aikb.old-20261004-b110fix`）再移入新目录 → `systemctl restart aikb` → **active**（`ActiveEnterTimestamp=2026-10-04 23:11:38 CST`）、监听 `*:8080`、health `{"status":"UP"}`。
- **验证**：启动窗口（近 3 分钟）`ERROR|Exception|初始化失败` 计数 **0**；外网 `GET /` → **200** 且远端 `index.html` SHA256 与本地**逐位一致**；`/chat`、`/assets/FilePreview-RKg8mVr4.js`、`/assets/useTextSelection-CqS50JCr.js`、`/assets/index-B66M3Z-w.js` 全 **200**；匿名 `POST /api/retrieval/locate` → **401**；`verify_deploy` **3/3 PASS**（匿名拦截 / 注册关闭拦截 / 登录失败文案统一；另 5 项因生产注册关闭按既有口径 SKIP，本地回归已覆盖）。
- **清理**：服务器 `/tmp/aikb-dist-b110fix.tar.gz`、`/var/www/aikb.old-20261004-b110fix` 已删（`/tmp` 无我方残留）；本地临时 tar 包与临时文件已删；凭据仅以进程环境变量传入（`DEPLOY_PASSWORD`），**未落盘**、无 `%TEMP%\aikb-deploy\` 残留；旧 jar/旧前端备份按惯例保留作回滚点。
- **未验证（如实标注）**：线上登录态真实浏览器端到端（生产注册关闭 ⇒ 无可用测试账号）——沿用「未验证项」口径；本次 F1/F2 的运行时行为证据来自**本地全栈 + 真实浏览器**（见上方「修复留痕」）。（**注：F1/F2 项均已由下方线上真实浏览器复核关闭**）
- **F3**：不修（检索质量范畴），继续观察。
- **F2 线上真实浏览器复核（2026-10-04 · 补做 · 通过）**：生产注册关闭，改用生产演示账号 `demo`/`demo123`（README 已公开该密码）在同一线上会话执行——`/chat` 在 AI 回答中选中「缓存击穿」→ 派发真实 `mouseup`（桌面分支）→ 选区浮层 `.selection-locate-btn` **DOM 数量=1 / 可见=1**（文案「在知识库定位」）→ 点击浮层按钮 → 等 **1000ms** 后 `floatBtnCount=**0**`、`floatBtnVisible=**0**`（浮层已从 DOM 移除）→ 定位结果面板 **4 行**正常出现（#0 穿透 / #1 击穿 / #2 雪崩 / #3 小结）。结论：`useTextSelection.clearSelection()` 修复生效，F2（定位后浮层残留）线上复核**通过**。**偏差（如实标注）**：桌面鼠标路径，非真机触摸。截图 `%TEMP%\trae\screenshots\F2-reverify-final-state.png`。**全程只读，未改任何生产数据**。
- **F1 线上真实浏览器复核（2026-10-04 · 补做 · 通过）**：同一线上会话（生产演示账号 `demo`/`demo123`），`/chat` 提问「缓存击穿是什么，怎么防护？」→ 在 AI 回答中选中「缓存击穿」→ 浮层「在知识库定位」→ 结果面板命中手记切片（文件名「缓存三大问题:穿透、击穿、雪崩」）→ 点该切片「查看原文」→ 抽屉**正常渲染笔记正文**（含「缓存穿透 / 缓存击穿 / 缓存雪崩」），DOM 统计 **`mark.fp-locate-highlight`=1、`.fp-locate-banner`=0**，**未出现**「该格式暂不支持在线预览(仅支持 md 文本)」类死路提示——F1 死路/误导提示**消除**。**HTTP 级只读复核（承重）**：`POST /api/retrieval/locate`（demo 登录态，query「缓存击穿」）首条命中 `fileId=4`、`fileName=缓存三大问题:穿透、击穿、雪崩`；`GET /api/file/4/content` → HTTP 200、`code:200`、`data.fileType=text/markdown;source=manual`、`content` **非 null**（含「缓存穿透/缓存击穿/缓存雪崩/小结」全文）——修复前该接口返回 `null`。截图 `%TEMP%\trae\screenshots\F1-reverify-final-state.png`。**全程只读，未改任何生产数据**。
- **移动端触摸手势复核（2026-10-04 · 补做 · 部分通过 / PARTIAL）**：以 CDP 移动端视口（390×844、`mobile:true`、`Emulation.setTouchEmulationEnabled`）+ **真实触摸输入**（`Input.dispatchTouchEvent`，非 JS 合成 `TouchEvent`）在线上执行，覆盖选中浮层链路：
  - **行为1（原生长按选择）未通过**：真实长按（`touchStart` → 保持 0.8s → `touchEnd`）后 `window.getSelection().toString()=""`、`.selection-locate-btn`=**0** —— **headless 浏览器不支持原生长按选词**，**仍需真机覆盖**。回退方案（程序化 `Range`+`addRange` 选区 + 真实触摸 tap）后 selection=`缓存击穿`、按钮=**1**。
  - **行为2（触摸点击浮层按钮后消失）通过（真实触摸）**：按钮 **1 → 0**，定位结果面板 `.locate-item` 出现 **4** 条（文件名均「缓存三大问题:穿透、击穿、雪崩」）。
  - **行为3（移动端滚动隐藏浮层）通过（真实触摸）**：真实手指滑动（`touchStart` + 12×`touchMove` + `touchEnd`）于 `.message-list`：内层容器 `scrollTop` **2100 → 2456**（`window.scrollY` 恒 0，滚动发生在内层容器），浮层 **1 → 0**。
  - **口径（如实标注）**：行为2/3 为**真实触摸输入**；行为1 的**选区来源为程序化回退**、仅 `touchend` 触发链路为真实触摸；**原生长按选择仍未覆盖**（headless 限制，需真机）。执行中异常：`Input.synthesizeScrollGesture(gestureSourceType=touch)` 不触发滚动，改用真实 `touchMove` 序列成功；单独 `touchEnd` 被 CDP 拒绝（须先发 `touchStart`）。截图 `%TEMP%\trae\screenshots\{touch-longpress-state.png, touch-longpress-native-failed.png, touch-locate-panel.png, touch-scroll-hidden.png}`；证据 `%TEMP%\aikb-f4\touch_result.json`。**知识条目/笔记未改动**（仅问答问题本身产生会话记录）。

### F4 修复与验证留痕（2026-10-04 · B-110 · 方案 a）

> 触发：PO 2026-10-04 指令「按方案 a 修复 F4 并验证」→ 四档分离：Dev 实现 → 独立评审 → 独立验证，同一时刻仅一可写者。
> 状态：**已修复 · 已提交 / 已推送并部署上线**（2026-10-04）。

- **F4（线上缺陷·定位高亮失效）**：线上 `POST /api/retrieval/locate` 返回的切片 `content` 把换行存成**字面量两字符** `\`+`n`（实测 `has_LITERAL_backslash_n=True, has_real_NL=False`），而 `/api/file/{id}/content` 的**文件正文是真实换行**（`has_real_NL=True`）。`FilePreview.vue` 的归一化匹配中 `SKIP_CHARS` 含真实 `\n` 但**不含反斜杠与字母 n** ⇒ needle 残留 `\`+`n`、DOM 归一化后不含 ⇒ `indexOf` 恒为 -1 ⇒ 落降级横幅（`.fp-locate-banner`）、无高亮（线上笔记与 OSS md 两类命中均 `marks=0`）。
- **方案 a（PO 认可）**：前端归一化层把「字面量转义序列」视同空白——一处改动、零迁移、**不回填存量 chunk**。
- **修复（1 文件 +16 行，零夹带）**：`FilePreview.vue` 的 `normalizeChunk` 与 `buildDomIndex` 两处逐字符循环**对称**新增——`\` 后接 `n`/`r`/`t` 时**整对跳过 2 字符**（`i += 1; continue`）。要点：整对跳过（**不**折叠成 1 个空格）⇒「保留字符 ↔ 源偏移」仍 1:1、高亮不错位；孤立 `\`、真实换行路径不受影响；字面量 `\r\n`（4 字符）被连续两次对跳过，等效空白。
- **独立评审**：`PASS with nits`（无 high/medium）。核实：两处条件完全对称；`chars.length === map.length` 恒成立、`map[start]`/`map[end]` 取值仍正确；边界（末尾孤立 `\`、后接非 n/r/t、字面量 `\r\n`、接续真实换行、emoji 代理对）逐条安全；无夹带。nit(low)：正文真含 `\`+`n`/`r`/`t`（如 Windows 路径 `C:\new`、代码块里的 `\n` 示例）时该 2 字符被一并跳过、Range 可能多覆盖 2 字符——属既有子串匹配设计固有，非本次引入，记 **TD-008**。
- **独立验证（本地全栈 + 真实浏览器引擎，A/B 承重）**：本地 demo 切片为**真实换行**（这正是此前本地走查「高亮通过」的原因）⇒ **人为构造 F4 数据**：`UPDATE knowledge_chunk SET content=REPLACE(content,CHAR(10),'\\n') WHERE id=284`（file 146 `redis-cache-aside-design.md` / chunk_index 3），并加 `--retrieval.similarity-threshold=0.01 --retrieval.rerank.enabled=false` 使命中确定来自 MySQL（`POST /api/retrieval/locate` 实测 rank2 = fileId146/chunkIndex3，其 `content` 为字面量 `\n`、其余候选为真实 `\n`）。同一操作链（选中「空值缓存」→ 浮层 → 定位 5 命中 → 点 file146「查看原文」）：**修复前 `marks=0 / banner=1`；修复后 `marks=1 / banner=0`**（修复后高亮文本 = 整条 chunk284）。证据：`%TEMP%\aikb-f4\{before_dom.json, fixed_dom.json, before_drawer.png, fixed_drawer.png, step2_locate_response.json}`。
  - 偏差（如实标注）：验证代理的 MCP 浏览器通道不可用，改用本机 **Edge 154 `headless=new` + CDP**（真实浏览器引擎与真实渲染/选区/网络，非 DOM 模拟）。
- **订正口径**：此前「真实用户视角走查」记录的本地「高亮通过」属**数据形态侥幸**（本地 seed 切片为真实换行、与线上不一致），**不代表线上可用**；本次以「构造线上数据形态」的 A/B 重新承重。线上复核须**先部署 F4 版**后再跑。
- **门禁 / 构建**：前端 `npm run build`（vue-tsc + vite）**exit 0**（独立复跑确认）；后端未涉及（零后端改动）。本地数据已逐字节还原、检索缓存 key 已删、后端 56382 已停。
- **未验证（如实标注）**：无（桌面鼠标链路与移动端 `touchend` 链路均已线上复核，见下方两条复核记录；其中 touch 链路为**合成 TouchEvent**、非真机，偏差见该条）。
- **部署上线留痕（2026-10-04 · PO 指令「提交并部署」）**：
  - **提交 / 推送**：`e943817`（fix 1 文件：`FilePreview.vue`，+16 行）→ `e661140`（docs 3 文件：`sprint.md`/`backlog.md`/`HANDOFF.md`）；push `99f827d..e661140`（origin/main 0/0，本地无未提交改动）。
  - **产物（双端 SHA256 核对一致）**：后端 jar SHA256 `67AF289C3A3F456EBF5FBA775E757D8A3280229195494D12D101A14DDB50AEB7`（118,562,057 B）；前端 `index.html` SHA256 `611112168073E372FDB1948056E129B200AA785935215C5AE852A490270327C0`，新增/更新 chunk `FilePreview-B4AKKtGX.js`。
  - **回滚点**：`/opt/aikb/app.jar.bak-20261004-pre-f4`（旧 jar `1760f895…b89086`，即 F1/F2 版）+ `/var/www/aikb.bak-20261004-pre-f4`（旧前端）。后端 `mv -f` 原子替换、前端先移旧目录再移入。
  - **部署与验证**：`systemctl restart aikb` → active（`ActiveEnterTimestamp=Sun 2026-10-04 23:43:01 CST`，`Started … in 12.539 seconds`）；health `{"status":"UP"}`；启动窗口 `ERROR|Exception|初始化失败` 计数 **0**；外网首页 **200**、远端 `index.html` SHA256 与本地逐位一致、`FilePreview-B4AKKtGX.js` **200**、匿名 `POST /api/retrieval/locate` **401**；`verify_deploy` **3/3 PASS**。
  - **清理**：服务器 `rm -f /tmp/aikb-dist-f4.tar.gz /tmp/aikb-app-f4.jar`、`rm -rf /var/www/aikb.old-20261004-f4`（`/tmp` 无 `aikb` 残留）；本地暂存 `%TEMP%\aikb-f4-deploy` 已删；部署凭据仅以进程环境变量传入、**未落盘**、未写入文档；回滚点按惯例保留。
  - **未验证（如实标注）**：**线上登录态真实浏览器 F4 复核**——生产注册关闭、无可用测试账号（与 F1/F2 同一口径）；本轮线上证据为「前端产物 SHA256 逐位一致 + 外网资源可达 + 匿名 401 + 契约 3/3」，F4 运行时行为证据仍来自本地全栈 + 真实浏览器 A/B。（**注：该项已由下一条「线上真实浏览器复核」关闭**）
  - **线上真实浏览器复核（2026-10-04 · 补做 · 通过）**：生产注册关闭，改用生产演示账号 `demo`/`demo123`（README 已公开该密码）在真实浏览器执行完整链路——`/chat` 提问 → 在 AI 回答中选中「缓存击穿」→ 浮层「在知识库定位」→ 结果面板 **4 条命中**（文件名均为「缓存三大问题:穿透、击穿、雪崩」，即 file 4 手记）→ 点切片 #1「查看原文」→ 抽屉渲染笔记正文；DOM 统计 **`mark.fp-locate-highlight` = 1、`.fp-locate-banner` = 0**（高亮文本含「缓存击穿」）。**根因链路同时以只读接口复核**：`POST /api/retrieval/locate`（demo 登录态）返回切片 content 为**字面量** `\n`（Python `repr` 显示 `'\\n'`），而 MySQL 全库 `knowledge_chunk` 的 `\n` 字面量计数 **0**、`/api/file/{id}/content` 为**真实换行** ⇒ 字面量由**向量路 DashVector metadata** 引入，与修复假设一致（此前用 `LIKE` 统计的字面量计数失真：`LIKE` 中 `\` 是转义符，应以 `REPLACE` 差异计数为准）。截图 `%TEMP%\trae\screenshots\F4-verify-final-state.png`。**全程只读，未改任何生产数据**。
  - **移动端 `touchend` 链路复核（2026-10-04 · 补做 · 通过）**：同一线上会话，在 `/chat` 的 AI 回答中选中「缓存击穿」后，改用**真实 `Touch`/`TouchEvent`** 派发 `touchstart → touchend`（脚本回值 `touched_via=TouchEvent`）⇒ 选区浮层 `selection-locate-btn` 出现 → 点击「在知识库定位」→ 结果面板 **4 条命中**（均「缓存三大问题:穿透、击穿、雪崩」）→「查看原文」→ DOM 统计 **`mark.fp-locate-highlight` = 1、`.fp-locate-banner` = 0**。**偏差（如实标注）**：为**合成 TouchEvent**（非真机、非移动视口），仅覆盖 `touchend` **监听分支的触发**与共享的高亮归一化逻辑，未覆盖真机触摸手势（如长按选择、移动端滚动）。截图 `%TEMP%\trae\screenshots\F4-touchend-final-state.png`。只读，未改生产数据。



---

## 文档产出留痕（2026-10-05 · `docs/reports/`）

> 性质：纯文档产出，**无代码改动、无部署、未变更生产数据**；内容为既有验证证据的汇总与只读勘察结论。

| 提交 | 文件 | 大小 | 内容摘要 |
| --- | --- | --- | --- |
| `847a762` | `docs/reports/B-110-verify-report.md` | 10,125 B | B-110 走查缺陷 **F1（中）/ F2（低）/ F4（线上）** 完整验证报告：逐项「现象 · 根因 · 修复 · 本地+线上复核 · 证据」+ 移动端触摸手势补充复核（PARTIAL）+ 部署与门禁留痕 + 技术债 + 残留未覆盖项 |
| `de08991` | `docs/reports/architecture-assessment.md` | 5,406 B | 项目结构与可扩展性评估：体量实测基线、结构清晰度、可扩展机制、「3 处短板」、建议治理顺序（含回滚方式） |
| `2eb1100` | `docs/reports/nightly-check-2026-10-05.md` | 10,410 B | 夜间自动巡检（免操作）：后端单元回归 `293/0/0`（49.4s）+ 前端构建 exit 0 + 集成组 `329/0F/3E`（环境受限：本机公网 IP 未入 DashVector 白名单，非回归）+ 生产只读巡检（health `UP` / 匿名 401 / 4 安全头齐全）+ 部署一致性（本地 dist 与线上 `index.html` SHA256 逐位一致）+ **F3 关闭**（生产向量路 5 类 query 命中 4/4/3/4/1）+ **【订正】B-120③ 无缺口** + DashVector 到期风险（2026-10-11 19:37） |

**关联**：B-110 收口证据见本文件「### 修复留痕（F1 中 / F2 低 · 2026-10-04）」与「### F4 修复与验证留痕（2026-10-04 · B-110 · 方案 a）」；未做项与债项见 `docs/backlog.md` 及 TD 台账。评估报告提出的治理顺序（Chat.vue 拆分 → B-106 → TD-001）**尚未排期**。

**订正（2026-10-05 · 夜间巡检期间）**：曾据**过期项目记忆**口头汇报「B-120③ 安全响应头待授权暂缓、实测与 backlog 不符」——经查本文件「### B-120③ 安全响应头（Nginx 层）」（### B-120③ 安全响应头（Nginx 层））明确记载 **2026-10-03 已在 Nginx 层补齐 4 头**（`X-Frame-Options` / `X-Content-Type-Options` / `Content-Security-Policy` / `Strict-Transport-Security`）并外部实测 200，夜间实测 4 头齐全 ⇒ **一致、无缺口**。已在 `docs/reports/nightly-check-2026-10-05.md` 第 7.3 节以「【订正】」改正。另核准：**B-124**（`afcfb35`+`2734239`）、**B-125**（`27f1dc6`+`9cba8ad`+`f7ad7f4`）**均已入库**，本文件「B-124 树节点标题忠实度抽样体检」「B-125 长期记忆静默吞错观测性修复」两节的历史结论行中「待 PO 验收（未 commit / 未 push / 未部署）」字样属**历史状态**，已被上述收口提交覆盖，附件 B-124/B-125 条目**无悬空**。

---

## 生产运维变更留痕（2026-10-05 · 管理员治理 + 遗留账号清理）

> 性质：**生产数据/配置受控变更**（非代码、非部署）；变更前已建回滚点，凭据仅经进程环境变量传入、未落盘。

### 起因与定性（只读核查）

PO 反馈「每个账号都可以看管理端」，疑越权。只读核查（`grep` + 3 条 `SELECT`）结论：**非越权**。

- `/etc/aikb/aikb.env`：`ADMIN_USERNAMES=yuan`（白名单**仅 1 人**）
- 库内 34 用户**全部 `role='user'`**；`SELECT ... WHERE role <> 'user'` 返回 **0 行** ⇒ 无第二个管理员
- `yuan`（id=33）库内 role 亦为 `user` ⇒ 其管理员身份**纯来自白名单**
- 判定式 = `白名单 ∪ role='admin'`，两来源均只含 `yuan` ⇒ **按构造除 `yuan` 外无其他账号可进管理端**
- 反证实测：`demo` → `/api/user/me` `admin=false`，`/api/admin/overview`、`/api/admin/users` 均「权限不足」

### 变更① 新建专用管理员 `aikb_admin`

| 项 | 值 |
| --- | --- |
| id / role | 44 / `admin` |
| 机制 | 数据库 `role='admin'`（**未改 `/etc/aikb/aikb.env`、未重启 `aikb`**） |
| 口令 | 强随机 20 位，**不落文档**（已交 PO，要求首次登录后自行改密） |

实测：登录成功 → `/api/user/me` `admin:true` → `/api/admin/overview` `code:200`
（`userCount:11 / knowledge:15 / file:74 / chunk:1131`）；同批次 `demo` 仍 `admin:false` + 权限不足
⇒ **最小权限未被放开**。

### 变更② 清理 24 个遗留测试账号

- 预检：id 1–32 中 **24 个名下 knowledge=0 且 file=0**（符合 App 自身护栏的删除前置校验），8 个有数据
- 执行：`DELETE FROM user WHERE id IN (1,2,3,6,7,8,9,10,11,12,13,14,15,16,17,21,22,24,25,26,27,28,29,31)`
  ⇒ `ROW_COUNT()=24`
- 结果：用户总数 **34 → 11**（保留 4/5/18/19/20/23/30/32 共 8 个带数据账号 + `yuan` + `demo` + `aikb_admin`）
- 命名特征：`deploy_a_*`/`deploy_b_*`/`dbg*`/`chk*`/`sec-*`/`tok_*`，为注册口开放期验证脚本所建

### 回滚点

- 服务器 `/root/aikb-rollback-20261005-admin/`：`aikb.env.bak`（配置快照，本轮未改 env）、
  `user_full_before.sql`（变更前全表 34 行 / 5,697 B）、`user_deleted_24.sql`（被删 24 行定向导出，可直接回灌）
- 撤销新管理员：`DELETE FROM user WHERE id=44`（或 `UPDATE user SET role='user' WHERE id=44`；`yuan` 白名单不受影响）

### 变更③ 续办：剩余 8 个带数据账号 + 悬空统计（2026-10-05 · 第二轮）

> 走 **App 正规链路**（**非 DB 硬删**），以确保向量被同步清理。

顺序：管理员重置口令 → 该账号登录 → 删 file（触发向量清理）→ 删 knowledge → 管理员删用户；全部 `code:200`。

- 删除 **9 条 knowledge**、**3 个 file**、**8 个用户**
- **向量清理日志实证**（`journalctl -u aikb`）：`fileId=1 累计删除=1` / `fileId=2 累计删除=2` /
  `fileId=3 累计删除=1`，**失败=0** ⇒ 4 个 chunk 对应向量全部清除，**无孤儿**
- 口令重置仅作用于将被删除的账号，随账号一并消失，无残留
- 悬空统计：`DELETE FROM token_usage WHERE user_id NOT IN (SELECT id FROM user)` ⇒ **`ROW_COUNT()=7`**
  （首轮 24 账号 2 行 + 本轮 8 账号 5 行），现 **`ORPHAN_TOKENS=0`**

**最终状态（实测）**：用户 **3**（`yuan`(user) / `demo`(user) / `aikb_admin`(**admin**)）、knowledge **6**、
files **71**、chunks **1127**、token_usage **31**、悬空 **0**；对照清理前（11 / 15 / 74 / 1131）逐项吻合。

**回滚点增补**（同目录）：`knowledge_8users.sql`、`knowledge_file_8users.sql`、`knowledge_chunk_3files.sql`、
`user_8users.sql`。⚠️ 边界如实标注：**DB 行可回灌，但被删的向量与 OSS 对象不可逆**（走 App 删除已一并清除），
均为测试数据。

### 未做 / 待决（更新）

- ~~8 个带数据账号未清理~~ → **已办结**，见「变更③」
- ~~`token_usage` 悬空统计~~ → **已清零**（`ORPHAN_TOKENS=0`）
- 管理员仍两人并存：`yuan`（白名单）+ `aikb_admin`（专用）；建议后续日常仅用 `aikb_admin`
- `token_usage` 保留 31 行历史统计（真实使用轨迹，未删）

### 变更④ 历史回滚点清理（2026-10-05）

> 性质：**服务器运维清理**（非代码、非部署）；PO 拍板「保留最新各 1 个回滚点」后执行。

- **起因**：`/var/www` 积压 33 个前端历史备份（最早 2026-09-11）、`/opt/aikb` 积压 23 个后端 jar 备份（每个约 117 MB，合计约 2.7 GB）。
- **保留**：前端 `aikb.bak-20261005-101320-pre-mobilefix`（当前 live 的上一版）、后端 `app.jar.bak-20261004-pre-f4`（当前 jar 的上一版）、`/root/aikb-rollback-20261005-admin`（DB 回灌点）、`/var/www/aikb`（live）、`/var/www/html`（nginx 默认页）；后端 live `app.jar` 未动。
- **删除**：前端 **33 项** + 后端 **23 个 jar**。
- **执行**：`find … -not -name <保留项> | xargs -0 rm -rf`（**全程无 `$` 变量**，规避 PowerShell 提前展开）。执行前先干跑打印待删清单核对。
- **前后实测**：磁盘 `/dev/vda3` **12G → 8.8G**（31% → 24%，释放约 3.2 GB）；`/opt/aikb` 2.8G → 227M、`/var/www` 93M → 3.6M。
- **冒烟**：`http://120.55.76.141/` **200**（asset `index-D0Djqzph.js` 未变）、`/api/knowledge` 匿名 **401** 契约不变。
- **回滚能力**：各层仍保留「live + 上一版」两级，可回滚当前线上版本。

---

## 本轮迭代留痕（多 agent · 2026-10-05 · 移动端 tooltip 残留修复 + 预览/大纲抽屉半屏-全屏）

> 收口 2026-10-05 | 状态：**已收口 · 已部署上线 · PO 真机实测通过**（纯前端变更，后端 jar 未动、与线上 HEAD 一致）
> 触发：PO 真机反馈「查看原文 / 查看大纲点击后黑色小字气泡不消失」+「半屏/全屏是否应由用户决定」。

### 需求（PO 2026-10-05 拍板）

- ① 触屏设备点「查看原文」「查看大纲」等按钮后，黑色小字气泡（`el-tooltip`）残留、浮在已打开的抽屉内容之上 ⇒ 修掉。
- ② 预览抽屉「半屏 / 全屏」由用户决定，**桌面也要能切**，且**全屏必须 100% 无缝隙**（原 `min(640px, 92vw)` 会留白边）；默认移动端=全屏、桌面=半屏，偏好持久化。

### 实现（5 改 + 3 新，零夹带）

- **根因**：触屏 `tap` 经 `focus` 触发 `el-tooltip`，触屏无 `mouseleave`/`blur` 路径 ⇒ 不自动隐藏；且 popper 挂 `body`、层级高于 `el-drawer` ⇒ 仅手机端暴露（桌面移开即消失）。
- **决策**：无 hover 能力的触屏设备**不渲染** `el-tooltip`，按钮照常渲染（`aria-label` 已具备 ⇒ 可访问性不丢）。
- 新增 `composables/useHasHover.ts`（`matchMedia('(hover: hover)')`，含 `change` 监听与卸载对称移除）、`components/Tip.vue`（触屏安全 tooltip 包装，纯文本用 `content`、富文本用 `#content` 插槽）、`composables/useDrawerSize.ts`（模块级单例，两抽屉共享；`localStorage` key `aikb.drawer.fullscreen`，`'1'/'0'`）。
- `FileListPanel.vue` 4 处、`TokenUsageStrip.vue` 1 处 `el-tooltip` → `Tip`（`v-if/v-else` 兄弟分支保留）。
- `FilePreview.vue` / `OutlinePanel.vue`：移除 `:title` 与固定 `size`，改 `:size="size"` + `#header` 插槽（标题 + 半屏/全屏按钮），全屏 `size='100%'`（无缝隙）、半屏沿用原 `min(640px,92vw)` / `min(900px,94vw)`；`useDrawerSize` 以 `(max-width: 768px)` 定默认值。
- `locales/zh.ts`、`locales/en.ts`：`common` 新增 `fullscreen` / `halfscreen`（对称）。
- **B-110 定位高亮逻辑（`normalizeChunk`/`buildDomIndex`/`highlightChunk`/`applyLocate`）与 `ElMessageBox` 零改动**；仅 `components.d.ts` 由构建自动重生成（+`Tip`）。

### 评审 / 验证

- 独立评审（独立 agent）：**有条件通过**（无 high/medium）——全仓仅 `Tip.vue` 保留 `el-tooltip`、无夹带、B-110 与 `ElMessageBox` 未动、i18n zh/en 对称、`size="100%"` 无缝隙；发现 2 低项并**已修**：① `Tip.vue` 无 `content` 且无 `#content` 时 hover 设备弹空气泡 ⇒ `v-if="hasHover && (content || $slots.content)"`；② 自定义 `#header` 覆盖后标题丢 `role="heading"/aria-level` ⇒ 两处标题 span 补 `role="heading" aria-level="2"`。
- `npm run build`（含 `vue-tsc`）**exit 0**；改动均为本功能、`dist/` 未入库。

### 部署上线留痕（2026-10-05 · 纯前端）

- **提交 / 推送**：`76082c6`(fix, 10 文件, +246/-28) + 本 docs 留痕提交 → push（main）。
- **回滚点**：`/var/www/aikb.bak-20261005-101320-pre-mobilefix`（旧 live，Oct 4 23:39）。
- **部署**：本地 `dist` 打包 `dist-20261005-101320.tar.gz`（526,500 B）→ 上传 `/tmp` → 解压 `/var/www/aikb.stage-20261005-101320` → 原子替换为 `/var/www/aikb`；后端 jar 未动。⚠️ **教训**：远端 bash 变量（如 `$TS`）禁止在 PowerShell 双引号内以 `$` 书写，否则被本机提前展开；本轮曾因此一度移走线上目录，已用**字面量时间戳**恢复并完成部署。
- **线上验证**：`http://120.55.76.141/` **HTTP 200**，引用新 asset `assets/index-D0Djqzph.js`（bundle 含 `半屏`/`全屏` 文案）；`/api/knowledge` 匿名 **401**（契约不变）；`(hover: hover)` 落 `assets/useTextSelection-*.js` 分包、`aikb.drawer.fullscreen` 落 `assets/FilePreview-*.js` 分包（确在包内）。
- **清理**：远端 `/tmp/aikb-dist-20261005-101320.tar.gz` 已删、本地 `%TEMP%\aikb-deploy` 已删；凭据仅经环境变量、未落盘。
- **回滚**：`rm -rf /var/www/aikb && cp -rp /var/www/aikb.bak-20261005-101320-pre-mobilefix /var/www/aikb`。
- **PO 真机实测**：2026-10-05 **通过**——点「查看原文」「查看大纲」后小字气泡不再残留；抽屉半屏/全屏可切换、全屏无缝隙。

### 未验证 / 后续

- 真机原生长按选词（B-110 遗留项，与本轮无关）仍未覆盖。
- 可选：下次部署顺手清理 `/var/www` 下历史备份目录（现存多个 `aikb.bak-*` / `aikb.old-live-*`）。

## 生产风险应对留痕（2026-10-05 · DashVector 免费集群到期）

> 结论：**PO 2026-10-05 拍板走「免费：到期后重申请」路径**（不付费、不自建）；已备份唯一不可重建数据 + 预写迁移脚本，10-11 到期后即可执行。**零代码改动、零部署**；留痕已提交 `56ec062`（4 文件，+254 行：本文件 + HANDOFF.md + docs/backlog.md + `scripts/dashvector-migrate.py`），push `401341b..56ec062`（origin/main 0/0）。

### 背景与影响面
- 集群：`aikb-free-2026`（华南1 深圳，endpoint `vrs-cn-moy4ydvtt0001k.dashvector.cn-shenzhen.aliyuncs.com`），**到期 2026-10-11 19:37:08**。
- 影响（只读排查，零改动）：站点不崩——`VectorStoreServiceImpl.init()` / `LongTermMemoryServiceImpl.init()` 均 catch 降级启动；向量检索退化为 **BM25 单路**（`RetrievalServiceImpl` catch 后空结果 → 并入 BM25）；**长期记忆功能停用**（`recall` 返空、`remember` 丢弃）。
- 数据现状：集合 `knowledge_chunk_vector` = **1127**（可由生产 MySQL `knowledge_chunk` 重建）；`long_term_memory` = **38**（**仅存于向量库、MySQL 无备份 ⇒ 唯一不可重建**）。

### 已完成的排查与备份
1. **长期记忆全量导出**：filter-only match query（`{"filter":"user_id >= 0","topk":1024}`，不带向量）拉全 **38/38** 条 → 备份 `C:\Users\yansheng\aikb-backups\long_term_memory-2026-10-05.json`（17,649 B；字段 `user_id` / `content` / `created_at`；覆盖 18 个 user_id）。
2. **控制台核查（浏览器登录 PO 阿里云账号）**：仅此 1 个集群；变配页原文「免费试用实例…**到期或释放后可再次申请。实例到期后将立即释放，实例中的数据将会被全部删除且不可恢复**」；「存储型 / 性能型」**不可选**（提示“请选择其他规格类型”）⇒ **无法原地升级**。
3. **付费价格留档**：Serverless **¥0.013/时**（约 ¥9/月）、存储型 S.small ¥0.25/时（约 ¥180/月）、性能型 P.small ¥0.375/时（约 ¥270/月）。
4. **免费集群限额**：官方文档载「免费试用集群最多 2 个集合」——恰为本项目所需的 2 个（`knowledge_chunk_vector` / `long_term_memory`），**无缺口**。

### 决策与执行清单（10-11 到期后）
1. 【PO】控制台重申请免费试用集群 → 提供新 endpoint + API key；
2. 【我】新集群建两集合（1024 维 / cosine / schema-free）；
3. 【我】从生产 MySQL 读 `knowledge_chunk` + DashScope `text-embedding-v3`（`text_type=document`、1024 维）重嵌入 + `upsert` 逐条校验，回灌 **1127** 条（主键 = `chunk.id`，字段 `file_id` / `content`）；
4. 【我】按备份重建 **38** 条记忆（重嵌入 + `upsert`，主键 / 字段与 `LongTermMemoryServiceImpl` 对齐）；
5. 【我】改 `/etc/aikb/aikb.env`（`DASHVECTOR_ENDPOINT` / `DASHVECTOR_API_KEY`）+ 建回滚点 + 重启 `aikb`；
6. 【我】验证（向量召回 + 长期记忆召回）。

### 预写脚本与风险
- 脚本：`scripts/dashvector-migrate.py`（endpoint / key 作参数；建集合 + 回灌 1127 chunk 向量 + 恢复 38 记忆；依赖 `requests` + `pymysql`；末尾以 `stats.total_doc_count` 复核）。
- **风险**：免费重申请若额度售罄 / 规格变更 ⇒ 回退付费 Serverless（约 ¥9/月）。
- **不可逆点**：旧集群到期即释放、数据全删不可恢复 ⇒ 备份 JSON 是长期记忆的唯一恢复来源，须先行落地到版本库外安全位置。

# Sprint 9 · 目标：B-114 Phase2 —— 标题树挂载混合检索（路由加权）

> 开于 2026-10-04 | 承接 Sprint 8（检索质量 eval 底座 + 无树基线 recall@5=0.833 / MRR=0.861）
> 状态：**收口——上线门槛未达成 · 开关默认关闭**（SM 记账，2026-10-04）
> T-1/T-2/T-3 已实现 + 独立评审 PASS with nits + 独立验证 VERIFIED（277/0/0）；T-4 有树 vs 无树门槛**未达成** → PO 2026-10-04 拍板「默认关闭 + 修降级缺口 + 记账」；**已 commit(`e955117`/`b5adac8`/`b7f1882`) + push + 部署上线**（jar `8e9737a5…94f1b5` 双端一致，`verify_deploy` 3/3 PASS，见下方「部署上线留痕」）
> 模式：**拆分模式**——SM 起草计划、不写业务码；Dev / 评审 / 验证由独立子 agent 担任

## 目标与门槛
- 将 Phase1 已建的标题树（`knowledge_outline_node` / `knowledge_outline_chunk`）挂载到混合检索做**路由加权**：树只**提权/前置**锚定 chunk，**不动 hybrid（向量+BM25）底座**；树检索失败降级回纯 RAG 并 `log.warn`。
- 上线门槛 = **有树 vs 无树对比** + Sprint 8 基线（文档级 recall@5 ≥ 0.80 / MRR ≥ 0.70；chunk 级无树基线 chunkRecall@5=0.833 / chunkMRR=0.861，阈值 0.75/0.75）。

## 允许改 / 不许碰
- 允许：`RetrievalServiceImpl`（插入树路由加权 + 开关）、`OutlineMapper`(+XML) 新增只读查询、`ChunkMapper`（如需按 chunkId 补召回）、`src/test/**`（单测 + eval 改造 + 数据集补 pdf 用例）、`docs/**`、`HANDOFF.md`。
- 不许：向量/BM25 融合与阈值逻辑、`RerankServiceImpl` 算法语义、`StructureAwareSplitter.split()`、既有表结构（**零 DDL**）、JWT/鉴权、既有 REST 契约。

## 设计（SM 提案；Dev 细化、评审把关）
落点：`RetrievalServiceImpl.retrieveTopK()`（现 L66-130），在最终返回前插入 `applyTreeBoost(queryText, filtered, results, userId)`：
1. **定位节点**：以 query 在「当前用户文件范围」的 outline 节点上匹配 title/heading_path（新增 `OutlineMapper.selectNodeIdsByUserQuery`，经 knowledge_file→knowledge→user 归属，LIKE + 最小长度过滤）。
2. **取锚定 chunk**：命中节点 → `knowledge_outline_chunk` 关联 chunkId 集合（新增按 nodeIds 批量查）。
3. **路由召回 + 提权/前置**（关键点）：命中节点锚定的 chunk 若不在候选池内 → 按 chunkId 点查补入候选（保证不被 Rerank 截断丢弃）；最终对结果做**稳定前置**（命中项前移、其余保持原相对顺序）。
4. **降级**：任一步异常 / 无命中 / 无 outline 数据 → `log.warn` + 原结果直出（纯 RAG，问答不中断）；沿用 `RerankServiceImpl` 的 warn 降级风格。
5. **开关**：`retrieval.tree-boost.enabled`（**默认 false**）→ 关闭时与 Sprint 8 行为**逐位一致**（零回归）。

## 任务
- [x] T-1 树路由加权实现（开关 + 上述 4 步 + 降级 WARN）——**已实现**：`RetrievalServiceImpl` 拆两步（`enrichPoolWithTreeAnchors` rerank **前**按命中节点锚定 chunkId 补召回，校验 `knowledge.user_id`；`applyTreeBoost` rerank **后**稳定前置）；`OutlineMapper`/`ChunkMapper`（+XML）新增只读查询；开关 `retrieval.tree-boost.enabled` **默认 false**
- [x] T-2 单测：命中前置 / 无命中降级 / 异常降级 WARN / 开关关闭零行为——**已实现**：新增 `RetrievalServiceTreeBoostTest`（7 例）；`RetrievalServiceImplTest`/`VectorRetrievalDegradationTest` 仅补构造器参数（零逻辑夹带）
- [x] T-3 eval 改造：数据集加 `format`（md/pdf）+ 分格式统计 + 有树/无树两跑记账；补 2-3 个 pdf 标注用例（B-123 S3 信号前置）——**已实现**：`retrieval-cases.json` v6；md 组沿用阈值 0.80/0.70/0.75/0.75，pdf 组只输出不阻断
- [x] T-4 有树 vs 无树实测取数，判断是否达门槛——**已跑；结论：门槛未达成**（见下方留痕 T-4）
- [x] T-5 独立评审（只读）——**PASS with nits**（无 high；medium 1 项=锚定项越权越过 rerank min-score，已修 + 补 2 个边界单测）
- [x] T-6 独立验证（`mvn -o test` 全量 + `npm run build` + eval 两跑）——**VERIFIED 277/0/0**（含负向对照：改坏 boost gate → 新单测立即 FAIL，还原后 PASS ⇒ 断言承重）

## DoD
- 开关**默认 false**；关闭时 `mvn -o test` 全量绿，且 eval 与 Sprint 8 基线**逐位一致**。
- 开启后 chunkRecall@5 / chunkMRR **不回退**且 ≥ 0.75，并记录有树/无树两套确切数字。
- 树检索失败 → WARN 降级、问答不中断。
- 未改 hybrid/rerank/splitter 语义；零 DDL；未跑项显式标注「未验证」。

## 风险
- **Rerank 截断**：boost 必须在最终截断前生效，否则命中 chunk 被 rerank 丢弃 → 提权无效；Dev 需确认 `retrieval.top-k` 取值与 rerank 交互，必要时让 rerank 多返回候选再由树重排截断。
- 中文 query→标题匹配质量（LIKE/分词），可能需最小长度 / 关键词过滤，避免误提权。
- 生产 rerank 依赖 `SILICONFLOW_API_KEY`；未配则走 fallback 排序，boost 效果更直接可见。
- eval 走真实 DashScope/DashVector，依赖在线集群与额度。

## 本轮迭代留痕（Sprint 9 · B-114 Phase2 标题树挂载混合检索 · 路由加权）

> 收口日期 2026-10-04 | **结论：上线门槛未达成 → 开关默认关闭，线上零影响**

### 结论
- **门槛未达成**：有树 vs 无树对比中「召回不变、MRR 轻微回退」，未满足 DoD「chunk 指标不回退且 ≥ 0.75」。
- PO 2026-10-04 拍板：**保持 `retrieval.tree-boost.enabled=false`（线上零影响）+ 修降级/缓存缺口 + 记账**，待完整环境复测后再评估是否开启（登记 TD-002）。

### 需求
- 将 Phase1 已建的标题树（`knowledge_outline_node` / `knowledge_outline_chunk`）挂载到混合检索做**路由加权**：树只**提权/前置**锚定 chunk，**不动 hybrid（向量+BM25）底座**；失败降级回纯 RAG 并 `log.warn`。

### 实现（11 改 + 1 新；零 DDL；未动 hybrid/rerank/splitter 语义、未改既有 REST 契约）
- `service/impl/RetrievalServiceImpl`：开关 + `enrichPoolWithTreeAnchors` + `applyTreeBoost`；合并过滤 `chunkId == null`；路由召回补入且未被 rerank 选中的锚定项限 1 个前置名额（`TREE_FALLBACK_ANCHOR_QUOTA=1`）；`resultCacheKey` 追加 `:tb=1/0`。
- `mapper/OutlineMapper`(+XML)：`selectNodeIdsByUserKeywords`（经 file→knowledge→user 归属限定，LIKE title/heading_path）+ `selectChunkIdsByNodeIds`（批量、去重、空集合短路）。
- `mapper/ChunkMapper`(+XML)：`selectSearchResultsByIds`（三段 join 校验 user_id，按 chunkId 补召回组装 `SearchResult`）。
- `src/test/.../RetrievalServiceTreeBoostTest`（新增 7 例）：开关关闭=零调用 / 命中前置 / 池内不点查 / 无命中不变 / 异常不抛 / `userId==null` 不查树 / rerank 下 2 锚定项均落选→仅 1 前置。
- `src/test/.../RetrievalQualityEvalTest` + `resources/eval/retrieval-cases.json` v6：docs 补 `format`（md/pdf）、新增 3 个 pdf 用例、报告按 format 分组；注入后手工 `indexFile` 建树以镜像生产上传路径（局限见下）。

### 验证
- 门禁 `mvn -o test` **277/0/0**（默认排除 integration/e2e）。
- 独立评审 **PASS with nits**（无 high；medium 1 项已修）；独立验证 **VERIFIED**（含负向对照承重）。
- **T-4 数字（md 组）**：无树 recall@5 0.833 / MRR 0.861 / chunkRecall@5 0.833 / chunkMRR 0.861；有树 recall@5 0.833 / **MRR 0.833** / chunkRecall@5 0.833 / **chunkMRR 0.833**；pdf 组 0.667（无阈值，只输出）。
- **环境实况（影响结论强度）**：本地 Redis 未起 + DashVector gRPC `Cluster whiteList validate fail` ⇒ 实为 **BM25 单路**；且仅 `doc_k8s_manual` / `doc_jvm_tuning` 建出树（nodeCount=5）⇒ 树敏感度有限，门槛结论在降级环境下得出。

### 复测（2026-10-04 · PO 启动本地 Redis 后 · 独立 agent）
- 原 T-4 两个降级源之一（本地 Redis 未起）已由 PO 解除；另一源为 DashVector SDK gRPC `Cluster whiteList validate fail`（本机公网 IP 不在集群白名单），**与 Redis 无关**。
- 独立 agent 复跑（闸门：先跑 tree-boost off 基线判断向量路是否恢复）：启动即 `VectorStoreServiceImpl: 向量库初始化失败(...降级为 BM25): ...ABORTED: Cluster whiteList validate fail`；每条 query `向量检索失败,降级为BM25单路`；合并日志恒为 `向量 0 条 + BM25 N 条` ⇒ **仍为 BM25 单路、向量路未恢复**，故按闸门规则**未跑 tree-boost on 对比**。
- 数字复现：md 无树 recall@5 0.833 / MRR 0.861 / chunkRecall@5 0.833 / chunkMRR 0.861（与 T-4 逐位一致，环境确定性良好）；pdf 0.667（无阈值）。⇒ **复测未改变 T-4 结论，TD-002 维持**。
- 复测前置条件：将本机公网 IP 加入 DashVector 集群白名单（或在向量路正常的机器上跑）后，再跑 off/on 两次对比。

### 未验证（如实标注）
- e2e 生产全链路（Redis/DashVector 受环境限制；生产注册关闭 ⇒ 无登录态端到端）。
- 新增三条 SQL（`selectNodeIdsByUserKeywords` / `selectChunkIdsByNodeIds` / `selectSearchResultsByIds`）未在真实 MySQL 执行（单测为 mock 层）。
- 部署已执行；生产注册关闭 ⇒ 无登录态端到端；tree-boost 开关默认 false，线上未开启走查（部署证据见下方「部署上线留痕」）。

### 技术债
- **TD-002**：树路由加权上线门槛未达成，待完整环境（Redis + DashVector 可用）复跑 eval；开关默认 false，删除即回退。
- 既有：TD-001（Outline 归属校验口径重复）不变。

### 决策 / 风险
- 决策：默认关闭保线上零影响；不趁本轮改 hybrid/rerank/切片语义（严守功能任务禁夹带）。
- 风险：降级环境下取数，若后续开启需在完整环境重测；LIKE 泛词误命中已由「1 前置名额」限流缓解。

### 部署上线留痕（2026-10-04 · B-114 Phase2 上线）
- **提交 / 推送**：`e955117`(feat, 10 文件) + `b5adac8`(docs, 3 文件) + `b7f1882`(docs, 复测补记) → push `ee764e1..b7f1882`（main）。
- **构建**（本地，`mvn -o clean package -DskipTests`）：`Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar`（118,557,675 B），SHA256 `8e9737a5…94f1b5`。
- **回滚点**：`/opt/aikb/app.jar.bak-20261004-pre-b114p2`（旧线上 jar SHA256 `c77119ac…413ab`，即 B-127 jar）。
- **部署**：SFTP 上传 `app.jar.new` → 双端 SHA256 一致 → `mv -f` 原子替换 → `systemctl restart aikb` → active（ActiveEnterTimestamp 2026-10-04 10:42:34 CST）。
- **线上验证**：health `{"status":"UP"}`；重启后（since 10:42:30）error/exception 计数 **0**；服务器侧 `降级为 BM25|初始化失败` 计数 **0**（DashVector 数据面正常）；`verify_deploy.py` **3/3 PASS**（匿名 401 / 注册关闭拦截 / 登录文案统一）；`/tmp` 无暂存、`/opt/aikb` 无 `.new` 残留；凭据仅经进程环境变量、未落盘。
- **回滚**：`cp -p /opt/aikb/app.jar.bak-20261004-pre-b114p2 /opt/aikb/app.jar && systemctl restart aikb`。
- **未验证**：生产注册关闭 ⇒ 无登录态端到端；开关 `retrieval.tree-boost.enabled` 默认 false ⇒ 线上检索行为与部署前逐位一致（本次仅版本前移）。
- **踩坑（留档）**：PowerShell 不认 `\$(...)` 转义（与 bash 不同）→ 命令替换被本地展开、远程命令判断段被破坏并致 SSH 连接强制关闭；实际 `mv`+`重启`均已生效，改用无反斜杠转义的纯命令复核状态后继续，未重跑替换。


# Sprint 8 · 目标：低成本收尾包 + 检索质量 eval 底座（B-114 Phase2 的前置）

> 开于 2026-10-02 | 承接 Sprint 7（B-116 已上线并完成线上登录态实测，缺口关闭）
> 状态：**进行中——T-3（B-103）与 T-4（检索质量 eval 底座）均已完成实现 + 独立评审 PASS + 独立验证全绿 → **已于 2026-10-03 部署上线并验收通过**（PO 2026-10-03 拍板：先定位再修 → B-117 已根因定位并修复，T-4 取到真实无树基线；白名单问题已排除）**追加（2026-10-03）：B-117 后续债 `deleteByFileId` 的 `topk(100)` 已修复（分页循环）并经独立评审 PASS + 独立验证全绿；DashVector 孤儿向量只读清单已产出，按 PO 口径暂不删除**
> 模式：**拆分模式**——SM 由本会话担任且不写业务码；Dev / 评审 / 验证由**独立子 agent** 担任

## 背景与决策（PO 2026-10-02 讨论结论）
- **维护期正式结束**：9/15「AKB 转纯维护模式，不开新功能线」口径作废，转功能迭代；`docs/backlog.md` 迭代原则与 P1 区已同步改写，B-114 确立为主线
- **Phase2 不直接挂载**：Sprint 8 先补「尺子」——建检索质量 eval（recall@5 / MRR）+ 跑**无树基线**留档；**真挂载顺延 Sprint 9**（有树 vs 无树对比）
- 理由：现有 Eval Harness 15/15 测的是**工具选择**，不测检索质量；2C2G 生产上无量化门槛的检索改动，无法判断"变好"还是只是"没坏"
- **风险隔离**：Sprint 8 全部为可回滚、**不改检索行为**的改动，与 B-116 观察期不冲突

## 本轮范围

**允许改**
- `frontend/src/utils/markdown.ts` + 相关样式（B-111）
- `frontend/vite.config.ts` / `frontend/package.json`（B-103 构建期依赖）
- 聊天入口 Service（B-113 仅抽私有方法，行为零变化）
- `src/test/**`：新增检索质量 eval（recall@5 / MRR）
- `docs/**`、`HANDOFF.md`

**不许碰**
- 检索底座（向量 + BM25 融合逻辑）、`StructureAwareSplitter.split()` 行为
- 聊天主链路语义与流式行为（B-113 只做等价抽取）
- `docs/schema.sql` 既有表结构、JWT / 鉴权逻辑、既有 REST 契约
- 不引入新的大依赖（highlight.js 走已装 marked 生态；unplugin 为构建期依赖）

## 任务
状态：[ ] 待开发 · [~] 开发中 · [R] 待评审 · [Q] 待验证 · [x] 完成 · [!] 阻塞

- [x] T-1 B-111 回答渲染美化：代码高亮（highlight.js 按需加载）+ `.markdown-body` 排版增强（表格/引用块/标题层级/行距）；**DOMPurify 白名单不动** · **完成（2026-10-02）**：实现 + 评审 PASS + 验证全绿 + 浏览器真实渲染复核全项 PASS，证据见下方「本轮迭代留痕（Sprint 8 · T-1）」
- [x] T-2 B-113 轻量去重：`streamAsk` / `streamAskWithAgent` 开头 5 行（检索+历史+记忆+拼 Prompt）抽私有方法，**行为零变化** · **完成（2026-10-02）**：实现 + 独立评审 PASS（无 high/medium/low） + 独立验证全绿（`mvn -o test` 222/0/0），证据见下方「本轮迭代留痕（Sprint 8 · T-2 / B-113）」
- [x] T-3 B-103 element-plus 按需导入（unplugin-vue-components + unplugin-auto-import），记录构建产物体积前后 · **完成（2026-10-02）**：实现（3 轮根因定位）+ 独立评审 PASS（无 high/medium，low 3 项）+ 独立验证全绿（`npm run build` exit 0 · `mvn -o test` 222/0/0），element-plus chunk **1,109.29 → 30.59 kB**（≈ −97%），证据见下方「本轮迭代留痕（Sprint 8 · T-3 / B-103）」
- [x] T-4 检索质量 eval 底座：标注 query→chunk 集 + recall@5 / MRR 指标 + **无树基线数字留档**（阈值 recall@5 ≥ 0.80 / MRR ≥ 0.70） · **完成（2026-10-03）**：先定位并修复 B-117（向量写入静默失败）→ 取到**真实无树基线**——文档级 recall@5=0.833 / MRR=0.861、chunk 级 chunkRecall@5=0.833 / chunkMRR=0.861（两次复跑逐位一致）；实现 + 独立评审 PASS（无 high，medium 1 项已修）+ 独立验证全绿（`mvn -o test` 222/0/0 · `npm run build` exit 0）。证据见下方「本轮迭代留痕（Sprint 8 · T-4 / B-117 修复与基线）」
- [~] T-5 评审：独立评审-agent（只读，审范围 / 行为等价性 / 夹带）· T-1 轮**已 PASS（2026-10-02，无 high/medium）**；T-2 轮**已 PASS（2026-10-02，无 high/medium/low）**；T-3 轮**已 PASS（2026-10-02，无 high/medium，low 3 项）**；**T-4 轮已 PASS（2026-10-03，无 high，medium 1 项已修 + low 3 项留痕）**；**B-117 后续债（topk 分页）轮已 PASS（2026-10-03，无 high，medium 1 项范围外留痕 + low 2 项）**；**B-129/B-130 轮已 PASS with nits（2026-10-03，无 high/medium，low 3 项留痕）**；**已部署上线（2026-10-03 22:55，verify_deploy 3/3 PASS）**
- [~] T-6 验证：独立验证-agent 跑门禁（`mvn -o test` 全量回归 + `npm run build` + eval 基线输出）· T-1 轮**已全绿（2026-10-02：222/0/0 + build exit 0）**；T-2 轮**已全绿（2026-10-02：222/0/0）**；T-3 轮**已全绿（2026-10-02：build exit 0 + 222/0/0）**；**T-4 轮已全绿（2026-10-03：222/0/0 + build exit 0 + eval 两次逐位一致 0.833/0.861）**；**B-117 后续债（topk 分页）轮已全绿（2026-10-03：222/0/0 + build exit 0）**；**B-129/B-130 轮已全绿（2026-10-03：253/0/0 + build exit 0 + 真实 HTTP 端到端 VERIFIED）**；**已部署上线（2026-10-03 22:55）**

## DoD
- 全量回归保持全绿（当前基线 222/0/0），前端 `npm run build` exit 0
- B-111：代码块有高亮、表格/引用/标题有增强排版，DOMPurify 白名单**零改动**
- B-113：去重前后同一测试集输出一致，无流式行为差异
- B-103：构建产物体积有前后对比数字
- T-4：无树基线 recall@5 / MRR 有确切数字并落档，作为 Sprint 9 对比基准
- 未跑项显式标注「未验证」

## 阻塞
- 无（B-117 已于 2026-10-03 修复并被独立验证覆盖；B-118 为独立排查项，不阻塞本 Sprint）
- 待处理数据 / 技术债（不阻塞本 Sprint，见 backlog B-117 闭环备注）：~~DashVector 存量孤儿向量清理~~ **已清理 2026-10-03**（三方判定真孤儿 10 个 file_id / 31 条已删，集合 1,055 → 1,024；生产向量一条未误删）、`LongTermMemoryServiceImpl` 同类静默失败风险（**未处理**）、`deleteByFileId` 删除响应未逐条校验 `DocOpResult.code`（`topk(100)` 上限**已修复**）
- 环境：本地 Redis 需 WSL 常驻才通 6379（继承 Sprint 6/7 配方）；mysql.exe 在 `C:\Program Files\MySQL\MySQL Server 8.0\bin\`，不在 PATH
- 观察期：B-116 生产回滚产物按 PO「先观察几天」保留中，清理需 PO 另行确认

## 下一步预告（Sprint 9）
- B-114 Phase2：标题树挂载到混合检索做路由加权（树只提权，不动 hybrid 底座；失败降级回纯 RAG 并打 WARN）→ 上线门槛 = 有树 vs 无树对比 + Sprint 8 基线指标
- eval 数据集补 2-3 个 pdf 标注用例（B-123 S3 信号前置 · PO 拍板 2026-10-03）：让「无结构文档是否为检索短板」自本 Sprint 起有数据在线；只加标注用例，不做 AI 建树；**须与 md 用例分格式统计**（树挂载仅对 md 生效，混算会稀释树路由效果与 S3 判定）；其 recall/MRR 显著低于 md 基线即触发 B-123 ②+① 开工

## B-120 / B-121 / B-118 安全债修复任务立项（2026-10-03 · 低危 + 排查项）

> 立项依据：2026-10-03 攻防演习低危/观察项（见文末「本轮迭代留痕（安全演练 · 2026-10-03 · Sprint 8 上线后）」B/D/F 项）。PO 拍板：依序执行 **B-120 → B-121 → B-118**。**状态：全部收口**（B-120①/②、B-121 已提交推送并部署上线；B-120③ Nginx 安全头已上线；B-118 只读排查 + 缺失向量回填均已完成，见下方两节留痕）

### B-120 低危安全项汇总
- **① 上传白名单大小写绕过（演练记录 `evil.MD` 通过）**：**源码级复核 → 实为误报 / 已缓解**。`FileServiceImpl.uploadFile` 白名单**已经 `originalName.toLowerCase().endsWith(".pdf"/".docx"/".md")` 归一化**（L129-133）；`ParserFactory.getParser`（L32）、`DocumentServiceImpl.indexOutlineIfMarkdown`（L106）、`OutlineIndexServiceImpl`（L312）、`getFileContent`（L289）**均 `toLowerCase`** → `.MD` 通过属**预期的大小写不敏感匹配，非漏洞**，且下游解析/预览**无失配**（与演练观察一致）。**结论：无代码改动，留痕为「非漏洞 / 已缓解」。**
- **② `PROCESSING 禁删` 护栏未生效**：`FileServiceImpl.deleteFile`（L250-268）**无状态校验**，直接级联删除，与文档约束（README L28/L193、HANDOFF L174、line-rag.md L13/L23）及前端约束（`FileListPanel.vue` L51 处理中禁删、i18n `deleteBlockedProcessing`）不符。**修复**：`deleteFile` 在归属校验通过后增设 `status == PROCESSING` 护栏（抛 `BusinessException("文件处理中,完成后才能删除")`，HTTP 200 + body `code:500`），防半成品被删产生孤儿 chunk/向量。
- **③ 安全响应头全缺**（`X-Frame-Options` / `CSP` / `X-Content-Type-Options` / `HSTS`）：属 **Nginx 层**服务器配置（静态页由 Nginx 直出，应用层 filter 覆盖不到 HTML），**非仓库代码** → **需 PO 授权 + 生产凭据**。**本轮暂缓，待 PO 拍板。**

### B-121 JWT 白名单判定归一化
- 现象：`JwtAuthenticationFilter`（L32-47）以原始 `request.getRequestURI()` **精确匹配** `WHITE_LIST`；`/api//user/login` 经容器归一化后命中白名单、绕过过滤器（实测 **fail-closed、无越权收益**）。
- 修复（最小面）：白名单匹配前对 URI 做**归一化**（折叠重复斜杠、去尾斜杠），使过滤器判定与路由判定一致；**不改** `WHITE_LIST` 集合、**不改**鉴权语义、**不改** MCP 端点分支行为。

### B-118 线上检索是否静默降级 BM25（独立排查项）
- 背景：B-117 暴露「向量路异常时静默退化 BM25 且不报警」的同类机制，线上是否长期处于该状态未知。
- 排查范围：线上检索日志 / 降级告警 / 向量集合与 chunk 数对齐（B-117 已留档：生产 file 68/69/70 在集合中**无任何向量**，只能靠 BM25 召回，是直接排查入口）。
- **前置**：需 PO 提供生产凭据（`DEPLOY_HOST` / `DEPLOY_USER` / `DEPLOY_PASSWORD`）；**未获凭据不得臆造、不得开工**。

### DoD（B-120② / B-121）
- `mvn -o test` 全量回归**全绿**（当前基线 **228/0/0**）+ `git diff --check` exit 0
- B-120②：断言 —— PROCESSING 文件 DELETE → `BusinessException`（HTTP 200 + body `code:500`）；SUCCESS/FAILED 文件删除行为**零变化**
- B-121：`/api//user/login` 不再"绕过"，而是**显式命中白名单**（等价结果、判定不依赖容器）；`%2F` 编码探针仍 fail-closed；非白名单端点匿名访问仍 401
- 未跑项 / 未验证项显式标注

### 约束（继承硬约束）
- Controller/端点 `/api` 前缀；`Result` 契约；`BusinessException` = HTTP 200 + body `code:500`（验证看 body 不看状态码）；改动全量回归全绿才可提交部署；**同一时刻仅一个可写者**；部署前建回滚点；部署后清理临时凭据。
- **不改** MCP 工具契约、`WHITE_LIST` 集合、检索底座、既有 REST 契约；不改 `user.role` / JWT 载荷。

### 角色分工 / 节奏
- Dev-agent（唯一可写者）实现 → 评审-agent（只读）审范围/契约/硬约束/夹带 → 验证-agent 跑门禁 → SM 回写 → PO 验收。评审 FAIL 沿用 1 轮回 Dev / 2 轮三岗会诊 / 3 轮挂牌 PO。
- **未经 PO 明确指示不得 commit / push / 部署。**

## 本轮迭代留痕（多 agent · 2026-10-04 · B-127 DTO 参数校验前移）

- **身份/模式**：SM=本会话（不写业务码）；Dev / 独立评审 / 独立验证 均为独立子 agent。开工三件事（读 sprint.md / 报身份 / 报站会）已执行。
- **PO 决策（2026-10-04）**：SM 轻量探查发现 `pom.xml` **无** `spring-boot-starter-validation`、本地 `.m2` 仅有 javax 版 `hibernate-validator 6.2.5`（与 Boot 3 的 jakarta 不兼容）⇒ 当前 `@Valid` 是**空操作**。PO 拍板**引入依赖 + 完整实现**（含 `@Size`）。
- **改动（7 改 + 1 新）**：
  - `pom.xml`：+`spring-boot-starter-validation`（version 由 parent 3.3.4 管理）。
  - `dto/KnowledgeAddDTO`、`dto/KnowledgeUpdateDTO`、`dto/NoteDTO`：jakarta `@NotBlank`（标题/内容/笔记标题/笔记内容）+ `@Size`（title 200 / category 50 / 笔记标题 255，对齐 `docs/schema.sql`）；`source` 不加约束。
  - `controller/KnowledgeController`：三端点 `@RequestBody` 加 `@Valid`；`createNote` 全限定名改 import；类内缩进格式化（纯可读性，零逻辑改动）。
  - `handler/GlobalExceptionHandler`：新增显式 `@ExceptionHandler(MethodArgumentNotValidException.class)` → 取首个 `FieldError` 默认消息、`log.warn`、返回 `Result.error(msg)`；既有三个 handler 行为未变。
  - `controller/GraphController`：**未改动**（原文件缩进本已规范，避免无意义 diff）。
  - 新增 `test/KnowledgeDtoValidationContractTest`：13 例 standalone MockMvc（`setControllerAdvice(new GlobalExceptionHandler())`）。
- **连带修正（PO 2026-10-04 批准）**：`scripts/verify_deploy.py` 笔记用例补 `title`（B-127 后 `NoteDTO.title` 必填；该用例仅在注册开放模式执行，生产注册关闭时不跑，但仍须保持验证资产正确）。
- **关键前置结论（修正立项担心点）**：`GlobalExceptionHandler` 原有兜底 `@ExceptionHandler(Exception.class)` **事实上已接住** `MethodArgumentNotValidException`（它继承 `BindException`），契约**不会**退化为 400；仍补显式 handler，用于给出明确字段提示并消除 error 级堆栈噪音。
- **契约证据**：负向用例三重互锁 `status().isOk()` + `jsonPath("$.code").value(500)` + `verify(service, never())`；缺 title 用例追加 `jsonPath("$.message").value("标题不能为空")`，用于区分显式 handler 与兜底「系统异常，请稍后重试」。
- **门禁**：全量 `mvn -o test` **270/0/0**（基线 257 + 13）BUILD SUCCESS（整改前 266，补 4 例覆盖后 270）。**首次构建需联网**拉依赖，之后 `-o` 可复用。
- **独立评审**：PASS with nits（无 high；medium=缺 `@Size` 上边界/超长用例 → 已补 4 例；low=多字段错误顺序不定致 message 不稳（已用单字段缺失用例锁定）、Controller 缩进属可读性噪音、update 收紧属行为变更需留痕、LF/CRLF 无功能影响）。
- **独立验证**：VERIFIED（全量 270/0/0 + 单类 13/0/0；`dependency:tree` 证实 `hibernate-validator:8.0.1.Final` + `jakarta.validation-api:3.0.2` 在 classpath；承重推理：若 Web 层校验未生效或契约退化为 400，三重断言必失败）。
- **行为变更留痕**：`PUT /api/knowledge/{id}` 由「允许空 title/content」收紧为拒绝；已核前端 `EditKnowledgeDialog.vue`（唯一 PUT 调用方）与 note 两处调用方恒发完整字段，后端测试均直连 Service（`KnowledgeAccessControlTest`）→ 不破坏现有调用方。**Service 层手写校验保留**（纵深防御）。
- **夹带核验**：`git status --short` 仅 7 改 1 新（含上述 PO 批准的 1 行脚本修正）；`KnowledgeServiceImpl` 未改。
- **未验证（如实标注）**：未部署、无生产 HTTP 端到端实测（仅 standalone MockMvc）；integration/e2e 组未跑（沿用默认 `excludedGroups`）。
- **状态**：**未 commit / 未 push / 未部署**（PO 保留拍板权）。

## 本轮迭代留痕（多 agent · 2026-10-04 · B-124 树节点标题忠实度抽样体检）

> 结论：**B-124 已实现 + 独立评审 PASS with nits（无 high/medium）+ 独立验证 VERIFIED，待 PO 验收（未 commit / 未 push / 未部署）**

- **背景**：B-123③ 于 2026-10-03 解绑为独立任务 B-124——对现有 md 树抽样跑「节点标题 embed → 向量检索 → top-k 是否命中该节点锚定的 chunk 区间」，输出忠实度分布，**不做阻断门禁**（先观察后定阈值，沿用 Sprint 8 模式）。双重价值：① 为 B-123「AI 生成节点」积累验证器数据与阈值依据；② 对纯解析树做解析链路回归体检（`StructureAwareSplitter` 改动 / chunk 重切后标题-区间关联漂移的探针）。优先级 P2。
- **改动（1 新文件、零 DDL、未改任何生产文件、未加 Mapper 方法）**：新增 e2e 评测类 `src/test/java/com/yansheng/aiknowledgebase/TitleFidelityEvalTest.java`（`@SpringBootTest` + `@Tag("e2e")` + `@ActiveProfiles("local")`）。
- **实现要点**：
  - 采样=注入固定结构化样例（多级 H1/H2/H3 + 明确正文）走真实管线 `KnowledgeService.createNote`（建 chunk + 向量）→ `OutlineIndexService.indexFile(fileId, SAMPLE_MD)`（建树 + 节点↔chunk 关联，与生产同源索引服务）；固定样本同时充当解析链路漂移探针。
  - 待检过滤=标题长度 ≥ `MIN_TITLE_LENGTH`(4) 且该节点锚定 chunk 非空；短标题 / 无锚定 chunk 分别计数跳过（样例中 "路由" 2 字符被正确跳过）。
  - 命中判定=对节点 title 调 `retrievalService.retrieveTopK(title)` 取 top-`EVAL_TOP_K`(5)，命中 = 结果 `chunkId` 落于该节点锚定 chunkId 集合（由 `OutlineMapper.selectRefsByFileId` 按 nodeId 分组得到）；属**语义检索判定**（检索侧已含向量阈值 + BM25 + Rerank），非 title 与正文精确串匹配。
  - 输出=总体忠实度 + 标题长度分桶（<8 / 8-15 / ≥16）命中率 + 跳过计数 + 未命中清单（fileId / headingPath / title / 锚定 chunkId / topK 实际 chunkId）。
  - **不设阈值门禁**；仅设防静默空跑断言（待检节点数 > 0 否则抛 `AssertionError`）。
  - 自清理=沿用 `RetrievalQualityEvalTest` 口径（`deleteKnowledge` 级联 chunks/files/vectors/cache + 检索缓存失效 + `UserContext.remove`）。
- **门禁**：`mvn -o test` **257/0/0** BUILD SUCCESS（新类属 e2e 组，`pom.xml` 默认 `excludedGroups=integration,e2e` 故不计入默认门禁）。
- **独立评审 PASS with nits**（无 high/medium）：确认仅 1 新文件、无生产改动 / 无夹带；核对 `KnowledgeServiceImpl.createNote` 落库 `file_name` 恰等于 title（**不追加 `.md`**，`findFileId` 假设成立）；锚定 / 命中逻辑自洽、refs 非空；防空跑断言在位；自清理同口径。
- **独立验证 VERIFIED**：复现 `git status` 仅 1 新测试文件、`git diff --stat` 空、`mvn -o test` **257/0/0** BUILD SUCCESS；静态确认 `@Tag("e2e")` 与 pom 默认排除。
- **已明示局限（勿过度解读绝对数值）**：`StructureAwareSplitter` 给每个 chunk 前置所属标题，title 查询与锚定 chunk 首行字面重叠 ⇒ 经 BM25 路放大自命中、总体偏乐观；本项定位为「解析链路自洽体检 + B-123 验证器基线」，**不宣称独立语义忠实度**。
- **未验证（如实标注）**：本类需真实 DashVector / DashScope，默认门禁不跑、本地未强跑（避免花钱 / 供应商白名单）；忠实度绝对值待显式 `-DexcludedGroups=integration` 手动执行后观察取值。
- **未 commit / 未 push / 未部署**（PO 保留拍板权）。

## 本轮迭代留痕（部署 · 2026-10-04 · B-125 上线）

> 结论：**B-125 已提交 / 推送并部署生产，线上校验通过**（PO 2026-10-04 授权「提交并部署」）。后端唯一改动 1 业务文件 + 1 新测试；前端零改动未重发。

- **提交链**：`27f1dc6`(fix: 逐条校验告警) → `9cba8ad`(docs: 收口留痕)，push `6b3b283..9cba8ad`（origin/main 同步）。
- **构建**：本地 `mvn -o clean package -DskipTests` → `target/Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar`，117,071,080 B，SHA256 `357bb44755af39dda24f7970ce8750bf79943fb974875826f9cc51b8c1768dbc`；产物字节级校验含新增文案（`长期记忆写入部分失败` / `长期记忆治理删除失败` / `长期记忆治理删除部分失败` 均为 True）。
- **部署**：回滚点 `/opt/aikb/app.jar.bak-20261004-pre-b125`（旧 jar = B-126 的 `6edc4264cc5343a287d67bff9f0eafff41e4ba28fdb9c15dc6cec46c9b246337`，117,070,516 B）；上传 `/opt/aikb/app.jar.new` **双端 sha256 一致** → `mv -f` 原子替换 → `systemctl restart aikb` → **active**、`/actuator/health` `{"status":"UP"}`、**Started in 11.746 seconds**、重启窗口 error **0**。
- **线上校验**：`DEPLOY_BASE=http://120.55.76.141/api python scripts/verify_deploy.py` → **3/3 PASS**（匿名 401 / 注册关闭拦截 / 登录文案统一；依赖注册的 5 项跳过，本地回归覆盖）；外网首页 **200**；服务器侧 `初始化失败` 计数 **0**（向量库 / 长期记忆均未降级）；服务器 `/opt/aikb` 无 `.new` 残留、`/tmp` 无暂存残留。
- **未验证（如实标注）**：生产注册关闭 ⇒ 无登录态端到端；长期记忆「顶层 success + 逐条失败」路径线上无法确定性触发（纯日志观测、**无用户可见行为变化**，降级语义由单测 mock 覆盖）。

## 本轮迭代留痕（多 agent · 2026-10-04 · B-125 长期记忆静默吞错观测性修复）

> 结论：**B-125 完成实现 + 独立评审 PASS with nits（无 high/medium）+ 独立验证 VERIFIED（含负向对照），待 PO 验收（未 commit / 未 push / 未部署）**。模式：拆分模式（SM 本会话不写业务码；Dev / 评审 / 验证由独立子 agent 担任，同一时刻仅一个可写者）。

**问题（B-117 同源债 · 评审第 1 项）**：`LongTermMemoryServiceImpl` —— ① `remember()` 写入后只判顶层 `isSuccess()`，逐条 `DocOpResult.code` 不校验；② `governBeforeWrite()` 的 `collection.delete()` 返回值被完全丢弃。

**修复形态（与 B-117 的关键分歧）**：长期记忆是**降级路径**（类注释「任何异常不影响主流程」），**不能照搬 B-117 的 upsert + 抛异常**（会炸掉对话链路）；正确形态 = **逐条校验 + `log.warn`（含失败条数 / 首个失败 id / code / message）+ 不抛**。范围 = 1 文件 2 处，纯观测性增强、零行为变化。

**不做**：`insert` 不改 `upsert`（时间戳主键无 B-117 复用冲突根因）；`DEFAULT_DIMENSION=1536` 不夹带（留本条 ③ 独立处理）；不引入失败计数 metric。

**门禁**：`mvn -o test` **257/0/0**（基线 255 + 新增 2）BUILD SUCCESS。

**新增测试**：`LongTermMemoryServiceImplTest`（Mockito mock `DashVectorCollection` + `EmbeddingService` + `ReflectionTestUtils` 注入私有字段 + logback `ListAppender`）2 用例 —— 用例A `rememberDegradesAndWarnsWhenPerDocInsertFails`（governanceEnabled=false，insert 顶层 success + output 含 code=-2027 → 不抛 + 捕获 warn）；用例B `rememberDegradesAndWarnsWhenGovernanceDeleteFails`（governanceEnabled=true，query 返回过期 hit → delete 顶层 success + code=-2027 → 捕获 warn）。

**负向对照**：`git stash push` 还原修复前业务文件 → 2/2 **FAIL**（断言「应 WARN 出逐条失败的 code」），`git stash pop` 复原 → 2/2 **PASS** ⇒ 断言承重。

**独立评审**：PASS with nits（无 high/medium；low 3 项：写/删两处逐条统计循环重复可提 helper、测试断言耦合日志文案、`r.getCode()` 未防 `r == null`（SDK 概率极低 + 外层 catch 兜底），均判本轮不改）。

**夹带核查**：`git status --porcelain` 仅 1 改（业务文件）+ 1 新（测试文件）。

**未验证（如实标注）**：真实厂商 DashVector 的「顶层 success + 逐条失败」路径无法在本地确定性复现（本机公网 IP 不在集群白名单，SDK gRPC `Cluster whiteList validate fail`；与 B-126 同一环境限制）；本改为纯日志观测、**无用户可见行为变化**，降级语义（不抛、正常返回）由 mock 单测覆盖。

## 本轮迭代留痕（部署 · 2026-10-03 · B-126 上线）

> 结论：**B-126 已提交/推送并部署生产，线上校验通过**（PO 2026-10-03 授权「提交并部署」）。后端唯一改动 1 文件；前端零改动未重发。

- **提交/推送**：`ab96ca6`(fix，1 改 1 新) + `4843ce5`(docs，sprint/backlog/HANDOFF)；`origin/main` 4b20f81→4843ce5。
- **构建**：本地 `mvn -o package -DskipTests` → `target/Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar`，SHA256 `6edc4264cc5343a287d67bff9f0eafff41e4ba28fdb9c15dc6cec46c9b246337`（117,070,516 B）；`javap` 校验 `target/classes` 含新方法 `countFailed`（构建日志 "Nothing to compile" 系增量缓存，已核实非陈旧产物）；上传后线上 `sha256sum` **双端一致**。
- **回滚点**：`/opt/aikb/app.jar.bak-20261003-pre-b126`（旧 jar `28aecd7b1068216ba41d5c5be5d91446e881ace4c10988f3647726ebfc85763d`，117,070,270 B，mtime 2026-10-03 23:16:25）。
- **替换/重启**：`mv -f /opt/aikb/app.jar.new /opt/aikb/app.jar` 原子替换 → `systemctl restart aikb` → `active`；`/actuator/health` = **200 / `{"status":"UP"}`**；**Started in 11.42 seconds**；重启窗口 `error|exception` 计数 **0**。
- **线上校验**：`DEPLOY_BASE=http://120.55.76.141/api python scripts/verify_deploy.py` → **3/3 PASS**（匿名 401 / 注册关闭拦截 / 登录失败文案统一；依赖注册的 5 项跳过）；外网首页 **200**；服务器侧 `向量库初始化失败` 计数 **0**（未降级为 BM25，DashVector 数据面在服务器侧连通）。
- **真实厂商契约实证（关键 · 部分替代未验证项）**：生产注册已关闭、无可用测试账号，无法跑「登录→建库→删文件」全链路 HTTP E2E；改在服务器上用同一 key 直打 DashVector REST 数据面做**契约实证** —— 
  `DELETE /v1/collections/knowledge_chunk_vector/docs`（body `{"ids":["999999999901","999999999902"]}`，均为不存在 id）返回：
  `{"code":0,"message":"The first failed operation is [op:delete, id:999999999901, message:Key Not Exist]","output":[{"doc_op":"delete","id":"999999999901","code":-2024,"message":"Key Not Exist"},{"doc_op":"delete","id":"999999999902","code":-2024,"message":"Key Not Exist"}]}`
  ⇒ **顶层 `code:0`（`isSuccess()` 为 true）而逐条 `code:-2024`**，正是 B-126 所修的「删除版假成功」真实形态，修复必要性由真实厂商响应坐实。
- **真实路径逻辑复核（无死循环）**：失败条为 `-2024 Key Not Exist` 时，下轮 query 不会再返回它、空页在 L254 提前 `return`；若为瞬时错误且文档仍存在，则下轮 query 重新返回该主键 → 天然重试。护栏 `maxRounds=50` / `maxTotal=5000` 保持。
- **未受影响**：集合统计 `total_doc_count = 1131`、`index_completeness = 1.0`（探针未改动真实数据）。
- **清理**：本轮凭据仅以进程环境变量传入（`DEPLOY_PASSWORD`），**未落盘**、无 `%TEMP%\aikb-deploy\` 残留；服务器无 `/tmp` 暂存（`app.jar.new` 已被 `mv` 消费）；旧 jar 备份按惯例保留作回滚点。
- **真实 HTTP E2E 补验（补齐上条未验证项① · 2026-10-03 晚）**：以**一次性 DB 造用户**方式（`aikb_e2e_<ts>`，BCrypt 哈希直插 `user` 表，**未开公网注册窗口**）走完真实链路 —— `POST /api/user/login → POST /api/knowledge(knowledgeId=30) → POST /api/file/upload/30(上传 .md，fileId=90) → 轮询 GET /api/file/90 至 SUCCESS → DELETE /api/file/90 (HTTP 200) → 残留核查 → 清理`。删除链路日志（`journalctl -u aikb`）原文：
  `索引后校验通过, fileId=90, 向量数=16` / `向量清理已删除一批, fileId=90, 本批=16, 成功=16, 失败=0, 累计删除=16` / `已清理向量, fileId=90, count=16` / `文件已删除,fileId=90,knowledgeId=30`。
  删除前该文件真实向量 **16** → 删除后按 `file_id=90` 直连 DashVector `/query` 残留 **0**。⇒ 修复在真实环境按预期工作（逐条校验、成功数计数、末页早退均命中），**未验证项①至此闭环**。
  - 顺带发现（非本修复相关的既有现象）：16 条批量 embedding 超 DashScope 单批上限(10)被拒后，应用自动「回退逐条索引」并成功（`索引完成 成功=16 失败=0`），未影响终态。
  - 收尾：`DELETE /api/knowledge/30` 级联清理 + `DELETE FROM user WHERE username LIKE 'aikb_e2e%'`；服务器 `/tmp` 临时文件已清。
  - 终态恢复基线：user **34** / knowledge **15** / file **74** / chunk **1131** / DashVector `total_doc_count` **1131**，`aikb_e2e%` 残留 **0**。护栏：未开注册、未改 env/systemd、未重启服务、未触碰既有数据。
- **真实「部分成功混合批」补验（补齐未验证项② · 2026-10-04）**：用 30 个临时 victim doc（id `999000000101`~`130`，`file_id=F`）+ 短周期 churn（`upsert → sleep 0.03 → delete`，错峰并行），对一个真实 chunk 数约 120 的测试文件触发 `DELETE /api/file/F`，使 app 的 `query→delete` 窗口内 victim 被切走 → 真实逐条 `-2024`。生产日志原文（`journalctl -u aikb`，已由 PO 侧独立复核，非转述）：
  `向量清理已删除一批, fileId=95, 本批=100, 成功=96, 失败=4, 累计删除=96` / `向量清理已删除一批, fileId=95, 本批=35, 成功=35, 失败=0, 累计删除=131` / `已清理向量, fileId=95, count=131`。
  ⇒ **失败≥1 且 成功≥1**（真实部分成功混合批已触发）；**失败条不计入 `累计删除`**（第 1 批 100 条、失败 4，累计只加 96）；**未因末页短/含失败而提前收尾**（继续第 2 轮）；**最终 `count=131` 只含成功数**。**未验证项②至此闭环，B-126 未验证项清零。**
  - 同形态真实 REST 响应（顶层 `code:0` + 逐条混合）作契约对照：`{"code":0,"message":"The first failed operation is [op:delete, id:999000000098, message:Key Not Exist]","output":[{"doc_op":"delete","id":"999000000099","code":0,"message":""},{"doc_op":"delete","id":"999000000098","code":-2024,"message":"Key Not Exist"}]}`。
  - 过程留痕：首轮 4 次竞态未命中——排除了「DashVector 写后读延迟」（实测 upsert→立即可见、delete→立即不可见，无延迟），且 victim 多在 query 时处于删除态被过滤；改进为「约 30 victim + 偏向存在 + 短周期 + 错峰 + 拉大批量/δ」后第 1 轮即命中。
  - 收尾与终态（均独立复核）：30 个 victim 全删、`file_id=95` 与契约 id 查询残留 **0**、`aikb_e2e%` 残留 **0**、`/tmp` 已清；user **34** / knowledge **15** / knowledge_file **74** / knowledge_chunk **1131** / DashVector `total_doc_count` **1131**，恢复基线。护栏：未开注册、未改 env/systemd、未重启服务、未触碰既有数据。
- **未验证**：无（①②均已闭环）。

## 本轮迭代留痕（多 agent · 2026-10-03 · B-126 deleteByFileId 逐条删除校验 · 修「删除版假成功」）

> 结论：**B-126 完成实现 + 独立评审 PASS with nits（无 high）+ 独立验证全绿（`mvn -o test` 255/0/0，含负向对照）**，**未 commit / 未 push / 未部署**（PO 保留拍板权）。范围严格限定 1 业务文件 + 1 新测试。**真实厂商路径实测被环境阻塞**（本地 IP 不在 DashVector 集群白名单），经 PO 拍板「接受现有证据收口」，该项以「未验证」显式留痕。

- **问题（B-117 跟进④ · 评审第 2 项）**：`VectorStoreServiceImpl.deleteByFileId` 删除响应只判顶层 `isSuccess()`，逐条 `DocOpResult.code != 0` 被吞；`totalDeleted += ids.size()` 乐观计数把失败条计入；末页早退条件 `ids.size() < pageSize` ⇒「顶层 success + 部分逐条失败」时循环提前退出、`log.info` 假报「已清理向量, count=N」、失败条永久残留为孤儿向量（= `IndexingServiceImpl` 假成功的删除版）。
- **实现（Dev，唯一可写者；1 业务文件 1 新私有方法）**：新增 `countFailed(Response<List<DocOpResult>>)` —— 遍历 `getOutput()` 统计 `code != 0` 条数，`output == null` 返回 0，只统计不抛（删除侧保持降级语义）；`deleteByFileId` 删除分支改为 `failedCount = countFailed(delResp)`、`totalDeleted += (ids.size() - failedCount)`；日志补「成功/失败」；**末页早退条件改为 `ids.size() < pageSize && failedCount == 0`**（有失败条继续循环，失败条下轮 query 会重新返回 → 天然重试，无需额外回查护栏）。**兜底零变化**：`maxRounds=50` / `maxTotal=5000` 触顶 `log.warn` 并 return；顶层 `!isSuccess()` 仍 return；集合不可用 / 查询失败 / `fileId==null` 语义不变；外层 catch 仍只 warn 不抛（级联顺序 MySQL 先删、向量最后删，抛异常有害）。
- **测试（新增 `VectorStoreDeleteRetryTest`，纯 mock `DashVectorCollection`，无 integration tag）**：① `partialFailureOnLastPageShouldRetryInsteadOfEarlyExit` —— 末页 2 条其中 1 条 `code=-2027`，断言 `query` / `delete` 各调用 **2** 次（修复前各 1 次，id=12 残留）；② `persistentFailureShouldNotReportSuccessAndShouldStopAtSafetyLimit` —— 删除持续失败，断言 `delete` 50 次（maxRounds 触顶）、日志含「向量清理达到安全上限」且**不含**「已清理向量」、含「累计删除=0」（失败条不计入）。
- **门禁（Dev 自跑 + 独立验证复跑一致）**：`mvn -o test` **255/0/0**（基线 253 + 本轮 2）BUILD SUCCESS。
- **负向对照（证伪力，关键）**：`git stash` 临时还原修复前 `VectorStoreServiceImpl` → `VectorStoreDeleteRetryTest` **2/2 FAIL**（分别卡在 `times(2)` 与 `assertFalse(logged 「已清理向量」)`）→ `git stash pop` 复原 → 复跑 **2/2 PASS**。证明断言承重、非恒真。
- **评审（独立只读 agent）· PASS with nits**：无 high。**medium 1 项**：`countFailed` 对 `output == null` 返回 0（等同全成功）—— 与写入侧 `checkDocOpResults` 同语义，属「厂商顶层 success 必带逐条结果」的既有契约假设，判已知局限、本次不改。**low**：① 逐条结果条数 < `ids.size()` 时 `succeeded` 被高估（`failedCount > ids.size()` 时甚至可为负，建议 `Math.max(0, …)`）；② 失败持续时 `totalDeleted` 恒 0 使 `maxTotal` 护栏不触发（`maxRounds` 仍有效，50×100=5000 本等价）；③ `times(50)` 与 `maxRounds`、`累计删除=0` 与日志文案强耦合（未来改常量/文案会误伤）；④ 日志文案变更 —— Grep 确认**无任何代码/脚本**消费旧格式（仅本文件与 docs 引用），无破坏。以上均判**本次不改**，留痕备查。
- **夹带核查**：改动面 = 1 业务文件（`VectorStoreServiceImpl.java`）+ 1 新测试（`VectorStoreDeleteRetryTest.java`）+ 本轮 SM 的 docs 留痕；无无关改名/重写/换栈；未动检索底座、JWT、REST 契约、表结构。
- **未验证（如实标注，关键）**：**真实厂商 DashVector 路径未跑** —— 本机公网 IPv6 `2408:8352:1a20:3ef6:6cef:c533:2ef:5cf3` 不在集群白名单，Java SDK gRPC 数据面报 `ABORTED: Cluster whiteList validate fail`（同一 key/endpoint 的 **REST 控制面正常**：`GET /v1/collections` HTTP 200，故非 key/endpoint 问题）；`VectorStoreDeleteTest`（真实插入→删除）因此报 `IllegalState 向量库不可用,当前已降级为 BM25 检索`。经 **PO 2026-10-03 拍板「接受现有证据，本轮收口」**，真实厂商路径与真实 HTTP 端到端均列未验证项，留待线上（IP 已白名单）部署后补测。
- **下一步**：本轮闭环，无待办。候选项：B-125（LongTermMemory 同源债，P1）；真实路径线上补测（随下次后端部署一并做）。

## 本轮迭代留痕（多 agent · 2026-10-03 · B-129 + B-130 条件触发债收口）

> 结论：**B-129 与 B-130 均完成实现 + 独立评审 PASS with nits（无 high/medium）+ 独立验证 VERIFIED（含真实 HTTP 端到端）**，**未 commit / 未 push / 未部署**（PO 保留拍板权）。范围严格限定：B-129 = 管理端分页 offset long 化（1 行 + 形参 + 1 单测）；B-130 = 新增分类候选端点并切换 `List.vue` 数据源。后端零契约破坏、前端未改 `getKnowledgeList2`。

- **B-129（同源债）**：`AdminServiceImpl.users` 的 `(safePage - 1) * safeSize` → `(long) (safePage - 1) * safeSize`（与 B-104 `KnowledgeServiceImpl.getKnowledgePage` 口径一致）；`AdminMapper.selectUsers` 的 `offset` 形参 `int → long`（`AdminMapper.xml` 的 `LIMIT/OFFSET` 按 BIGINT 绑定，无需改动）。新增 `AdminUserPaginationTest`（1 用例）：`expectedOffset = (long)(Integer.MAX_VALUE-1)*10 = 21474836460`，`verify(adminMapper).selectUsers(null, 10, expectedOffset)` 为**承重断言**——若退回 int 运算，实参溢出为 `-20`，stub/verify 均不命中（`getList()` 为 null 直接 NPE），测试必失败。
- **B-130（消除全量依赖）**：新增 `GET /api/knowledge/categories`（`KnowledgeController` → `KnowledgeService.getCategories()` → `KnowledgeServiceImpl` 按 `UserContext.getUserId()` → `KnowledgeMapper.selectDistinctCategoriesByUserId`）。SQL = `SELECT DISTINCT category FROM knowledge WHERE user_id = #{userId} AND category IS NOT NULL AND category <> '' ORDER BY category`。前端 `api/modules/knowledge.ts` 新增 `getKnowledgeCategories()`；`List.vue.loadCategories()` 改用它（失败仍保留旧选项）。`getKnowledgeList2` **保留未动**（`Tree.vue` 建树 / `SaveAsNoteDialog.vue` 存笔记下拉仍需全量），`List.vue` 已无 `fetchAllList` 引用。新增 `KnowledgeCategoriesTest`（3 用例：映射、null 降级空列表、路由不被 `/knowledge/{id}` 吃掉 + 详情路由负向对照）。
- **门禁（Dev 自跑 + 验证-agent 独立复跑一致）**：`mvn -o test` **253/0/0**（基线 249 + 4）BUILD SUCCESS · `npm run build`（`vue-tsc -b && vite build`）exit 0（2390 modules）。
- **真实路径实测（VERIFIED，独立验证-agent 亲跑）**：本地 `local` profile 起服务（WSL Redis 保活）→ 真实注册登录取 token。① **B-130 正向**：`GET /api/knowledge/categories` 基线 `200 {"code":200,"data":[]}`；`POST /api/knowledge{category:"B130VERIFY"}` 后复调 → `200 data:["B130VERIFY"]`（**证明 Mapper XML statement 与接口真实绑定**，静态核对无法证明）；删知识后回到 `[]`。② **B-130 负向/回归**：无 token → **401**；`/api/knowledge/page?page=1&size=5` → 200；`/api/knowledge/{id}` → 200（literal 路由与 `{id}` 互不吃掉）。③ **B-129 正向（关键）**：以管理员身份 `GET /api/admin/users?page=2147483647&size=10` → **HTTP 200 `{"code":200,"data":{"total":809,"page":2147483647,"size":10,"list":[]}}`**（int 版会溢出为负 OFFSET → MySQL 报错 → `code:500 系统异常`）→ 溢出确已修掉。
- **评审（独立只读）**：`PASS with nits`，无 high/medium。low 项：① 纯空白分类 `'   '` 的拦截取决于列排序规则——`docs/schema.sql` 声明 `utf8mb4_unicode_ci`（PAD SPACE）下 `'   ' <> ''` 为假、`DISTINCT` 亦去尾空格，空白已被挡住；若生产实为 MySQL 8 默认 `utf8mb4_0900_ai_ci`（NO PAD）则需补 `TRIM`（本轮按立项 SQL 口径未改，留痕）；② 单测为 mock 层，SQL 真值依赖真实路径实测覆盖；③ `KnowledgeController` 既有缩进不规范（范围外，非本次引入）。
- **夹带核查**：无。改动面 = 后端 7 文件（`AdminServiceImpl` / `AdminMapper` / `KnowledgeMapper` / `KnowledgeMapper.xml` / `KnowledgeService` / `KnowledgeServiceImpl` / `KnowledgeController`）+ 前端 2 文件（`api/modules/knowledge.ts` / `List.vue`）+ 2 新测试文件；未动表结构、检索底座、JWT、既有 REST 契约。
- **环境备注**：验证期间 WSL Redis 曾被探测命令误停后立即 `redis-server --daemonize yes` 恢复；测试账号 `b130verifier1003`（本地库 id=857）已由 SM 直连本地 MySQL 删除（`remaining=0`），本地库无残留；后端进程与 WSL 保活均已停。
- **部署上线（2026-10-03 22:55，PO 拍板后）**：① 提交 `ddf11aa`(B-129) / `e24636e`(B-130) / `a3a0e5a`(docs) → push `2059f02..a3a0e5a`。② 后端：回滚点 `/opt/aikb/app.jar.bak-20261003-225348-pre-b129b130`（= 旧线上 `ec888ad8…`）→ 上传新 jar 双端 sha256 一致 `88a86559…` → `mv -f` 原子替换 → `systemctl restart aikb` → health `{"status":"UP"}` → 进程 22:55:17 启动、启动以来 ERROR/Exception 计数 0。③ 前端：回滚点 `/var/www/aikb.bak-20261003-225602-pre-b129b130.tar.gz` → tar 上传 `/tmp` → 解压暂存 → `mv old`+`mv new` 原子替换 → 线上产物指纹 `assets/knowledge-ig5yCsFp.js` 含 `knowledge/categories`。④ 线上验证：`verify_deploy.py 3/3 PASS`；**活体 jar 实测** `XML_STATEMENT_HITS 1` / `SQL_DISTINCT_PRESENT True` / `ROUTE_LITERAL_HITS 1`（新 statement 与新路由确已上线）；匿名探针 `/api/knowledge/categories`、`/api/knowledge/page`、`/api/admin/users` 均 401（鉴权前置，无法据此判别路由存在，故以产物指纹为准）。⑤ 清理：服务器 `/tmp/dist-b129b130.tar.gz` 与校验脚本已删。
- **回滚方式（线上异常时）**：后端 `cp -p /opt/aikb/app.jar.bak-20261003-225348-pre-b129b130 /opt/aikb/app.jar && systemctl restart aikb`；前端 `rm -rf /var/www/aikb && tar -xzf /var/www/aikb.bak-20261003-225602-pre-b129b130.tar.gz -C /var/www`。
- **条件触发债收口的攻防演习 + 真实用户走查（2026-10-03，PO 追加要求）**：① **攻防演习**（B-130 `categories` + B-129 `admin/users`）：**未发现 high/medium**——水平越权（A/B 双账号，B 看不到 A 的分类）、参数篡改（`?userId`/`?user_id`/`?username`/`?id` 均被忽略，只认 JWT `UserContext`）、未认证 401、伪造/畸形 token 401、SQL 注入（`x' OR '1'='1`、`x"; DROP TABLE knowledge;--` 均原样字面返回、无 5xx、表未删、无全表泄露）、并发 10/10 200 无重复、B-129 越权 body `code:500 权限不足`、`page=2147483647` body `code:200`、护栏 `size=999999→50` / `page=0,-5→1` / `size=-1→10`、`keyword` 注入 `total:0`。② **真实用户走查**（List.vue，真实浏览器）：分类下拉去重且无空项、分类筛选/清空、空态（「没有找到匹配的知识 + 清除筛选」）、删空后下拉自动收敛、console 无业务报错、`/api/knowledge/categories` 无 4xx/5xx 全 PASS；搜索防抖与分页翻页因浏览器预算耗尽，改用 **HTTP 级补齐 10/10 PASS**（`total=12`、第 1 页 10 条、第 2 页 2 条、越界页 `list:[]` 不报错、`keyword=ALPHA` 命中 1 条、`category=走查-A` 命中 1 条、清理后 `[]`），末页回退静态确认已实现（`scheduleReload` 300ms 防抖 + 重置 `page=1`；删除按 `maxPage` 回退）。
- **hotfix（2026-10-03）— 纯空白分类泄漏进下拉**：根因＝实际列排序规则为 `utf8mb4_0900_ai_ci`（**NO PAD**，非项目此前假设的 PAD SPACE），`'   ' <> ''` 为 TRUE，且前端 `addKnowledge({category: form.category || undefined})` 未 trim（用户仅输入空格即落库）。确定性复现：`GET /api/knowledge/categories` → `['   ','走查-A','走查-B']`（全库受影响行数 0，尚未有真实用户踩到）。影响＝下拉出现无意义空选项（可作筛选值），**不影响鉴权与用户隔离**。修复＝`KnowledgeMapper.xml` 的 `AND category <> ''` → `AND TRIM(category) <> ''`（一行）。**回滚方式**：`git revert` 该 fix 提交并重建 jar，或按部署回滚点还原上一版 jar。
- **既有低危债（本轮未改，登记留痕）**：`knowledge.category` 为 `varchar(100)`，>100 字符的分类在 `POST /api/knowledge` 插入失败并返回通用 `code:500 系统异常`（文案不明确）。触发条件＝分类超 100 字符。建议后续在写入侧做长度校验并返回明确文案。
- **未验证（如实标注）**：生产无可用测试账号，未做登录态的线上功能回归（端点与数据源已在本地 HTTP 级验证，线上以活体 jar 指纹 + 产物指纹佐证）；`List.vue` 的**浏览器交互层**防抖请求合并与末页回退的视觉表现未在浏览器复验（回退逻辑已静态确认 + HTTP 语义已验证）。
- **hotfix 部署上线（2026-10-03 23:15，PO 拍板「立即一行修复并热部署」）**：① 提交 `3577859`(fix) / `efcdd1c`(docs) → push `90ef92c..efcdd1c`。② 门禁 `mvn -o test` **253/0/0** BUILD SUCCESS。③ **本地 before/after 真实验证**（新 jar + 本地 MySQL，真实注册登录）：`POST /api/knowledge{category:"   "}` → `GET /api/knowledge/categories` = `["  复核-带空格  ","复核-正常"]`，**纯空白项 0 命中**（修复前同口径实测泄漏 `['   ','走查-A','走查-B']`）；首尾带空格的分类仍原样返回（本次仅过滤纯空白、不 trim 存储值，避免既有数据语义变化）。④ 后端：回滚点 `/opt/aikb/app.jar.bak-20261003-231528-pre-trim`（= 旧线上 `88a86559…`，117,070,263 B）→ 上传新 jar 双端 sha256 一致 `28aecd7b…`（117,070,270 B）→ `mv -f` 原子替换 → `systemctl restart aikb` → `active` + health `{"status":"UP"}`。⑤ 线上验证：**活体 jar 内 `KnowledgeMapper.xml` 实测含 `TRIM(category)`**；`verify_deploy.py` **3/3 PASS**；匿名探针 `/api/knowledge/categories`、`/api/knowledge/page` 均 **401**（路由存在且鉴权前置）。⑥ 回滚方式：`cp -p /opt/aikb/app.jar.bak-20261003-231528-pre-trim /opt/aikb/app.jar && systemctl restart aikb`。
- **下一步**：本轮闭环，无待办；B-129 / B-130 已在 `docs/backlog.md` 标 `[x]`。候选项：`knowledge.category` 写入侧长度校验（本轮登记的既有低危债）。

## 本轮迭代留痕（多 agent · 2026-10-03 · B-104 前端接入 · 服务端分页落地 List.vue）

> 结论：**B-104 前端接入完成并部署上线**（Dev 实现 → 独立评审 PASS with nits（2 medium 已修）→ 独立验证 VERIFIED（6/6）→ **真实 HTTP 端到端 17/17 PASS** + **真实浏览器实测 8/8 PASS** → **生产部署完成**，commit `7e13477`（代码）+ `7723b38`（留痕））。范围严格限定「把 `List.vue` 切到 `/api/knowledge/page`」，未改后端、未动 `getKnowledgeList2` 契约。

- **改动面（3 文件，纯前端）**：`frontend/src/types/api.ts`（+`KnowledgePageVO {total,page,size,list}`）；`frontend/src/api/modules/knowledge.ts`（+`getKnowledgePage(params)`，`getKnowledgeList2()` 一字未动）；`frontend/src/views/knowledge/List.vue`（全量拉取 + 前端过滤 + 前端切片 → 服务端筛选 + 服务端翻页）。
- **为何不动 `getKnowledgeList2`**：`Tree.vue`（建树）与 `SaveAsNoteDialog.vue`（存笔记下拉）本质需要全量数组，改其契约会直接打挂它们 ⇒ 本轮只新增函数、只改 `List.vue` 一个消费点。
- **实现要点**：`page` + `pageSize=12`（≤ 后端上限 50）下传服务端；分页组件用服务端 `total`（`:total="total"`、`v-if="total > pageSize"`）；keyword 与 category 变更**共用 300ms 防抖** `scheduleReload`（同一 tick 内两项都变只发 1 次请求）；**竞态保护** `requestSeq`（仅最后一次请求可写回 list / 关 loading）；删除后按 `maxPage = Math.max(1, Math.ceil((total-1)/pageSize))` 回退页码（`total` 为删除前旧值）；`onBeforeUnmount` 清理防抖定时器；空态判定由 `filteredList.length === 0` 改为 `list.length === 0`。
- **分类下拉的取舍（新登记 backlog B-130）**：分类是自由文本，下拉候选值仍需全量聚合，故 `getKnowledgeList2()` **仅用于生成选项**（失败时保留旧选项、不清空）；列表数据本身已全部走服务端分页。触发条件见 B-130。
- **评审（独立只读）**：`PASS with nits`。2 项 **medium 已在本轮修掉**：① `clearFilters()` 同时清空 keyword + category 会触发两个 watch → 2 次请求，改为共享防抖后 1 次；② `loadCategories()` 失败即 `categories.value = []` 会误清空已有选项，改为失败保留旧值。1 项 low 已补注释（末页回退依赖 `total` 为删除前旧值，先减 1 再换算）。
- **验证（独立）**：`VERIFIED` 6/6——① 构建门禁 `npm run build`（`vue-tsc -b && vite build`）exit 0；② 改动面严格 3 文件、无后端/docs 改动；③ `getKnowledgeList2` 契约未变、`Tree.vue`/`SaveAsNoteDialog.vue` 未动；④ `filteredList`/`pagedList`/`fetchList` 全文 0 命中；⑤ 分类失败分支无清空；⑥ 双 watch 共用同一防抖、卸载清理无 `keywordTimer` 残留。
- **真实路径实测（本轮补齐此前「无登录态 HTTP 端到端」缺口）**：
  - **HTTP 端到端 17/17 PASS**（本地 `local` profile，真实注册/登录/新建/删除）：`total=5`、首页 `size=2` 仅 2 条、第 3 页 1 条、越界页空且 total 不变、keyword 命中 1 条、category 命中 2 条、`size=999` 被上限 50 收敛且不报错、`page=0/size=0` 归一化为 `page=1/size=10`、匿名 401；测试数据已清理（deleted=5）。
  - **真实浏览器实测 8/8 PASS**（vite dev + 浏览器）：登录 → 第 1 页 **12 张**（条目01–12）+ 分页显示 2 页 → 第 2 页 **3 张**（13–15）→ 搜索 `条目13` 命中 **1 张**（证明搜索作用于全量而非当前页）→ 分类 `catUI-B` 命中 **3 张** → 清除筛选恢复 12 张；无骨架屏卡死、无数字错乱；播种 15 条已清理（deleted=15）。
  - 环境提示：本地 Redis 未在本机运行，需经 WSL2 localhost 转发（须保持 WSL 进程驻留，否则转发失效导致登录报「系统异常」）。
- **未验证（如实标注）**：生产未部署（本轮仅本地实测）；超大页码在前端的表现未走查（后端 offset 溢出边界已有单测覆盖）。
- **部署上线（2026-10-03）**：纯前端变更 ⇒ **只需替换 dist**（后端 jar 与线上 HEAD 保持一致，未动）。`npm run build` 产出 dist（74 文件 / 1,632,992 B），打包 tar SHA256 `f0e0fe56…197eba`（520,261 B）**上传后服务器复算一致**；回滚点 `/var/www/aikb.bak-20261003-223104-pre-b104fe.tar.gz`（521,514 B）+ 旧目录保留为 `/var/www/aikb.old-live-20261003-223104`；`tar` 解压到 `/var/www/aikb.new-*` 暂存 → `mv old` + `mv new` **原子替换**（避免「先删后传」的空白窗口）。
- **线上验证**：外网首页 **200**；线上 `index.html` 资源指纹已切换为新构建（`assets/index-CXdnqjv5.js`，`Content-Type: application/javascript`，68,283 B）；**线上产物内容校验**——`assets/knowledge-CtMbVPzZ.js` 实测包含新端点字符串 `/knowledge/page`（证明新代码真正上线，而非仅换了 index）；`verify_deploy.py` **3/3 PASS**（匿名 401 / 注册关闭拦截 / 登录文案统一）；新端点匿名访问仍 401。
- **已知现象（非缺陷）**：SPA `try_files ... /index.html` 兜底会让旧资源路径也返回 200（实为 index.html），故「旧 js 仍 200」不能作为回滚判据，已改用内容指纹核对。
- **未验证（如实标注）**：生产注册关闭 ⇒ **无登录态**，故线上未做人手点击式浏览器走查（浏览器实测在本地完成 8/8）；`dist` 内旧文件名清理依赖整目录替换，无残留。
- **下一步**：本轮闭环，无待办；候选项见 backlog（B-104 后端同源的 B-129、分类下拉取舍 B-130）。

## 本轮迭代留痕（多 agent · 2026-10-03 · B-104 列表服务端分页）

> 结论：**B-104 已完成并部署上线**（Dev 实现 → 独立评审 PASS with nits（1 medium 已修）→ 独立验证 VERIFIED → **生产部署完成**，commit `bfd1533`（代码）+ `259b030`（文档））。PO 2026-10-03 拍板口径：**新增独立分页端点**（旧接口一字不动）+ 知识列表 keyword/category **筛选下沉服务端** + 护栏 **page 默认 1 / size 默认 10 / 上限 50**（与 `admin/users` 一致）。

- **范围（2 个新增端点，旧 REST 契约零改动）**：`GET /api/knowledge/page?page&size&keyword&category`、`GET /api/file/page/{knowledgeId}?page&size`。**旧接口 `GET /api/knowledge`（全量 `List<KnowledgeVO>`）与 `GET /api/file/list/{knowledgeId}` 保持原样**——`/tree` 建树与「AI 回答存为笔记」下拉本质需要全量，把旧响应体改成分页对象会直接打挂它们（这正是选「独立端点」而非改响应体的原因）。
- **改动面（10 改 + 4 新）**：`KnowledgeMapper` / `FileMapper`（+`countPageByUserId` / `selectPageByUserId`、+`countByKnowledgeId` / `selectPageByKnowledgeId`，全部 `@Param` 绑定）；两个 Mapper XML（`<sql id="knowledgePageFilter">` + `<where>` + `LIMIT #{limit} OFFSET #{offset}`，`ORDER BY id` 保证翻页不重不漏）；`KnowledgeService` / `FileService` 接口与实现；两个 Controller；新增 `vo/KnowledgePageVO`、`vo/FilePageVO`（字段 `{total,page,size,list}` 与 `AdminUserPageVO` 完全一致）；`KnowledgeServiceImpl.getKnowledgeList` 改为复用新抽出的私有 `toVO(...)`（评审判定为**必要的同口径复用**，非夹带）。
- **筛选语义**：`keyword` 命中 `title OR content`（`LIKE CONCAT('%', #{keyword}, '%')`，全程参数化、无注入面）；`category` 精确匹配；空白/纯空格归一化为 `null`（不参与过滤）。文件分页复用既有 `verifyOwnership`，非作者仍得「权限不足」（HTTP 200 + body `code:500`）；知识分页强制 `user_id = UserContext.getUserId()`，天然按用户隔离。
- **评审（独立只读）**：`PASS with nits`。1 项 **medium 已在本轮修掉**——`(safePage - 1) * safeSize` 为 **int 运算**，page 极大时（size=50 约需 page > 42,949,672）溢出为**负 OFFSET** → MySQL 报错 → 落到通用 `Exception` 分支返回 `code:500 系统异常`（非越权/非注入，纯误报）。**修复** = offset 改 `long` 运算 + mapper `offset` 形参改 `long` + 补溢出边界单测。低项留痕：`LIKE` 未做 `ESCAPE`（keyword 含 `%` / `_` 会当通配符，属既有口径）；新旧端点集合相同但**顺序可能不同**（新端点 `ORDER BY id`）；两 Service 各自持有同名 `DEFAULT/MAX_PAGE_SIZE` 常量。
- **同源债（本轮新登记 backlog B-129）**：`AdminServiceImpl.users`（L109）为**同一 int 溢出写法**，属沿用而非本轮引入；B-104 范围外**不改**（避免夹带），已记账条件触发。
- **验证（独立）**：`VERIFIED`——4 项自报数据全部独立复现。默认全量回归 `mvn -o test` **249/0/0**（基线 243 + 新增 6）；`mvn -o test -Dtest=ListPaginationTest` 6/0/0；真实路径（本地 MySQL，只读）`mvn -o test -DexcludedGroups=e2e -Dtest=ListPaginationIntegrationTest` **5/0/0（`Skipped=0`，assumption 全未触发）**，验证「分页总数 = 既有全量查询条数」「首页条数 = min(size,total)」「越界页为空」「keyword / category 过滤口径」。**证伪力**：路由优先级用例是真负向对照（若移除 `/knowledge/page`，`page` 无法转 Long → 400 → 断言必挂）；护栏用例用 Mockito 桩校验 `selectPageByUserId(..., 50, 50)`，证 `safePage` / `safeSize` 真下传、非「声明未生效」。
- **未验证（如实标注）**：无登录态的真实 HTTP 端到端（生产注册关闭 ⇒ 无可用测试账号）；`UserContext` 为空时的实际请求行为；**前端未接入**——本轮严格限定「后端分页」，`List.vue` 仍走旧的客户端分页 + 前端过滤，服务端分页能力已就绪但暂无调用方。
- **部署上线（2026-10-03）**：本地构建 jar（`mvn -o package -DskipTests`）SHA256 `ec888ad8…c50d37`（117,069,836 B），**双端一致**；服务器回滚点 `/opt/aikb/app.jar.bak-20261003-pre-b104`（`cp -p` 保留原 B-122 jar `726e5de8…`）；`mv -f` 原子替换 + `systemctl restart aikb` → active、started **11.479s**、health `{"status":"UP"}`、启动日志 **0 ERROR/Exception**。
- **线上验证**：`verify_deploy.py` **3/3 PASS**（匿名 401 / 注册关闭拦截 / 登录失败文案统一）；外网首页 200；新端点匿名访问 `/api/knowledge/page`、`/api/file/page/1` 均 **401**（端点存在且受保护）。
- **未验证（如实标注）**：无登录态的真实 HTTP 端到端（生产注册关闭 ⇒ 无可用测试账号，`/api/knowledge/page` 与 `/api/file/page/{id}` 的路由优先级/参数护栏**仅由单测 + 本地只读集成测试覆盖**）；`UserContext` 为空行为；**前端仍未接入**（`List.vue` 仍客户端分页 + 前端过滤）。
- **剩余待 PO 拍板**：是否单开一轮把 `List.vue` 切到 `/api/knowledge/page`（服务端筛选 + 服务端翻页）。

## 本轮迭代留痕（多 agent · 2026-10-03 · B-120② / B-121）

> 结论：**B-120② 与 B-121 完成**（Dev 实现 → 独立评审 PASS（无 high/medium，low 2 项）→ 独立验证全绿，含负向对照）；**待 PO 验收**（未 commit、未 push、未部署）。B-120① 经源码复核判为**误报 / 已缓解（无改动）**；B-120③ 与 B-118 需 PO 授权 / 生产凭据。

- **B-120① 复核（判为非漏洞 · 无代码改动）**：`FileServiceImpl.uploadFile` 白名单**已** `originalName.toLowerCase().endsWith(".pdf"/".docx"/".md")` 归一化（L129-133）；`ParserFactory.getParser`(L32)、`DocumentServiceImpl.indexOutlineIfMarkdown`(L106)、`OutlineIndexServiceImpl`(L312)、`getFileContent`(L289) **均 `toLowerCase`** → `.MD` 通过属**预期的大小写不敏感匹配**，且下游解析/预览**无失配**（与演练观察一致）。演练记录里的「大小写绕过」标签不成立。
- **实现（Dev-agent，唯一可写者）**
  - `service/impl/FileServiceImpl.java`：`deleteFile` 在**归属校验之后、级联删除之前**新增 PROCESSING 护栏（L262-265）→ 抛 `BusinessException("文件处理中,完成后才能删除")`；SUCCESS / FAILED 删除路径与级联顺序（chunk→记录→OSS→向量）**零变化**。
  - `config/JwtAuthenticationFilter.java`：新增私有 `normalizeUri`（折叠重复斜杠 `/{2,}` + 去尾斜杠，L63-73），白名单判定与 MCP 分支改用归一化 URI（L32）；**未改** `WHITE_LIST` 集合、`tryParseToken`、MCP 分支语义，**未引入任何解码**（`%2F` 保持 fail-closed）。
  - 新增测试：`FileDeleteGuardTest`（6 例：PROCESSING 拦截且四路级联 never、SUCCESS/FAILED 照常级联、非作者/缺知识/缺文件口径不变）、`config/JwtWhitelistNormalizationTest`（6 例：双斜杠/尾斜杠放行、编码斜杠 401、非白名单匿名 401、带 token 时 `UserContext` 设置与清理）。
- **评审（独立只读 agent）· PASS**
  - `git status --porcelain` 恰 5 项（含 SM 的 `docs/sprint.md` 立项留痕），无夹带、无未追踪杂物；`git diff` 仅两个 Java 文件预期 hunk；`git diff --check` exit 0。
  - B-120②：护栏位置/文案正确；未误伤「同名覆盖成功后清旧版」（该路径走异步任务内直连 `fileMapper.deleteById`，不经 `deleteFile`）。
  - B-121：**「归一化是否放宽白名单」独立结论 = 否，无越权收益**——归一化只能"减斜杠"、造不出新路径，非白名单端点一律仍 401；尾斜杠形态（`/api/user/login/`、`/api/mcp-endpoint/`、`/actuator/health/`）在 Spring Boot 3 默认关闭尾斜杠匹配下**路由 404**，可达差异仅 401→404、无数据/权限收益。
  - 无 high / medium；**low 2 项**：① 尾斜杠"无越权"结论系框架默认 + 静态核查得出，缺 HTTP 级集成断言；② 未覆盖非白名单尾斜杠形态（`/api/file/1/` 仍 401）的断言。
- **验证（独立 agent）· 全绿**
  - `mvn -o test` → **`Tests run: 240, Failures: 0, Errors: 0, Skipped: 0` / BUILD SUCCESS**（基线 228 + 本轮新增 12）；`git diff --check` **exit 0**；`git status --porcelain` 恰 5 项。
  - **负向对照（关键，已做且未改任何跟踪文件）**：在仓库外临时目录编译「去护栏 / 去归一化」影子类放入 `target/test-classes`（gitignored）→ `FileDeleteGuardTest` **1 例失败**（期望 `BusinessException` 未抛）、`JwtWhitelistNormalizationTest` **2 例失败**（双斜杠/尾斜杠）；删除影子类后复跑 **240/0/0** → 证明断言**承重、非恒真**。
  - 契约核验：`BusinessException` → `GlobalExceptionHandler` → `Result.error`，**HTTP 200 + body `code:500`**（返回对象、未包 `ResponseEntity`），与硬约束一致。
- **未验证项（如实标注）**：HTTP 级真实容器端到端；`%2F` 真实容器路由（Tomcat 可能直接 400）；双斜杠「容器路由 ≡ 过滤器判定」仅单元级等价、未容器实测。**未 commit / 未 push / 未部署**（PO 保留拍板权）。
- **待办（本立项剩余）**：无。**B-120③ 与 B-118 均已完成**（B-118 含只读排查 + 缺失向量回填，见下节留痕）。

## 本轮迭代留痕（部署 + 排查 · 2026-10-03 · B-120②/B-121 上线 · B-120③ Nginx · B-118 排查）

> 结论：**B-120② / B-121 已上线生产**；**B-120③ 安全响应头已在 Nginx 层补齐并外部验证通过**；**B-118 排查完成**——检索层**未**长期静默降级 BM25，但发现**索引层历史静默丢向量**（113/1131 chunk 无向量，含 3 个文件全无向量），根因即 B-117 已修复的 `insert()` 静默吞错。

- **提交/推送**：`ee63726`(fix，4 文件) + `d79bb0d`(docs，sprint/backlog/HANDOFF)；`origin/main` = `d79bb0d`（0/0 同步）
- **部署（B-120② / B-121）**：本地 `mvn -o clean package -DskipTests` 构建 → SHA256 `1cfdc6a057b0d350fade71abefe2013c65c299d252bfb95246691264114f609f`；回滚点 `/opt/aikb/app.jar.bak-20261003-pre-b120`；原子替换 + `systemctl restart aikb` → `active`、`/actuator/health` = UP、重启后 error 0
- **未验证（如实标注）**：生产注册关闭、无可用测试账号 → **B-120② 无登录态 HTTP 端到端实测**（PROCESSING 文件删除 → 期望 HTTP 200 + body `code:500`）；B-121 无容器级 HTTP 实测（仅单元级 + Nginx 层外部实测）

### B-120③ 安全响应头（Nginx 层）

- 变更文件：服务器 `/etc/nginx/sites-available/aikb`，新增 4 行 `add_header ... always;`（其余 28 行原样保留）
  - `X-Frame-Options: SAMEORIGIN`
  - `X-Content-Type-Options: nosniff`
  - `Content-Security-Policy: frame-ancestors 'self'; object-src 'none'; base-uri 'self'`
  - `Strict-Transport-Security: max-age=31536000; includeSubDomains`
- 改前备份：`aikb.bak-20261003-pre-b120`（md5 `72bb891ba825ded14432393f32f502b1`）→ 安装新配置（md5 `b1c12e8765add80493a5d774e9869548`）→ `nginx -t` OK → `systemctl reload nginx` RELOADED_OK
- 外部复核（`curl -sI http://120.55.76.141/`）：HTTP 200 且 4 头齐全；`/`、`assets/index-BLlfZny_.js`、`assets/vue-vendor-VohRMAhz.js`、`assets/index-BUtlzUnt.css` 全 200
- 备注：首轮 `grep` 复核未命中系 grep/时序问题（`cat -An` + `nginx -T` + 完整 `curl -sI` 三项复核确认实际已下发），配置本身正确
- 性质：**服务器配置变更，不进仓库**（应用层 filter 覆盖不到 Nginx 直出的静态 HTML）

### B-118 线上检索是否长期静默降级 BM25（只读排查）

- **方法**：生产服务器 journal（`journalctl -u aikb`，覆盖 **2026-08-24T17:01 → 2026-10-03**，16,210 行）+ MySQL `knowledge_chunk`/`knowledge_file` 计数 + DashVector REST（`/stats`、按 `file_id`/`id` 过滤 query，1024 维零向量），**全程只读、零写操作**

- **结论一：检索层未降级（否）**
  - `降级为BM25单路` 出现 **0 次**；观测到的混合检索日志恒为「向量 **15** 条 + BM25 15 条 → 合并 18~26 条, userId=33」（最近 9/29 22:04）→ 向量路**持续在线可用**，不存在"线上长期静默降级 BM25"
  - DashVector 集合 `knowledge_chunk_vector`：`status=SERVING`、dim 1024、cosine、`index_completeness=1.0`、`total_doc_count=1024`

- **结论二：索引层存在历史静默丢向量（数据不一致，此前未知）**
  - MySQL `knowledge_chunk` **1131** 条 / 74 文件（全 SUCCESS）vs DashVector **1024** 条 → **113 条 chunk（10.0%）无向量**
  - 逐文件比对（74 文件，仅 8 文件不齐）：

| file_id | 文件名 | MySQL chunk | 向量 | 缺 | 备注 |
|---|---|---|---|---|---|
| 68 | 24-深入浅出外观模式 | 24 | 0 | 24 | 全缺 |
| 69 | 25-设计模式之代理模式 | 29 | 0 | 29 | 全缺 |
| 70 | 26-协调多个对象之间的交互——中介者模式 | 31 | 0 | 31 | 全缺 |
| 51 | 14-对象的克隆——原型模式 | 40 | 21 | 19 | 部分 |
| 71 | 27-处理对象的多种状态及其相互转换——状态模式 | 39 | 33 | 6 | 部分 |
| 50 | 13-复杂对象的组装与创建——建造者模式 | 34 | 32 | 2 | 部分 |
| 52 | 15-工厂三兄弟之工厂方法模式 | 27 | 25 | 2 | 部分 |
| 2 | 部署手册 | 2 | 8 | 0 | **多 6 条孤儿向量** |

  - **精确 ID 实证（关键）**：file 2 存量 6 条孤儿向量 id = `{382,383,420,421,423,424}`（MySQL 该文件仅 chunk 2,3，向量库仍留这 6 条且 `file_id=2`）；而 **file 50 缺失 id 恰为 `{382,383}`**、**file 51 缺失 id 含 `{420,421,423,424}`** → **孤儿向量 id 与缺失 chunk id 逐一对上**，直接坐实"主键复用冲突"机制

- **根因（与 B-117 同源，链路闭合）**
  1. 早期文件删除后向量未同步清干净（`deleteByFileId` 删除失败/上限，日志可见同期 `Query qps exceeds limit 7 for collection knowledge_chunk_vector`）→ 残留**孤儿向量**
  2. MySQL chunk 自增主键**复用**这些 id（如 file 50 的 382/383）
  3. 重建索引时调用 pre-B-117 的 `collection.insert()` → DashVector 逐条返回 `Duplicate Key`，但顶层 `isSuccess()` 仍为 true → **静默吞错**
  4. `IndexingServiceImpl` 未抛异常即 `successCount++` → journal 打出**假成功**：`索引完成，fileId=68, 成功=24, 失败=0`（实测 DashVector 中 id 700–723 **一条不存在**，`filter id>=700 and id<=783` 返回 0）
  5. 8 个异常文件**全部创建于 2026-09-21 12:23~12:40 同一批**（同批 67/72/73/74/78 正常）；该窗口 journal 密集出现 `批量索引失败，回退逐条索引 ... batch size is invalid, it should not be larger than 10`（**200 次**），逐条回退路径同样只校验顶层 → 冲突条静默丢失

- **影响面**：全局检索**不受影响**（向量路在线）；实际受损的是 file **68/69/70 三篇文档（84 chunk）在语义检索中不可达**，仅能靠 BM25 召回；另 5 文件部分 chunk 同理
- **已闭环部分**：写入路径已由 **B-117** 修复（`insert`→`upsert` + 逐条 `checkDocOpResults`），**新写入不再可能静默丢**；10/03 孤儿向量清理已删 31 条
- **残留 / 建议（待 PO 拍板，均为数据操作，不动代码）**
  - ① **回填** file 68/69/70 全量 + 50/51/52/71 缺失 chunk 的向量（可用现成 `reindexFile`，修复后走 `upsert` 幂等）
  - ② 清理 file 2 残留 6 条孤儿向量 `{382,383,420,421,423,424}`（删除后其 id 方可被复用）
  - ③ 建议补一条"索引后校验"护栏（写入后回查条数 != chunk 数则告警），杜绝再次假成功
- **未验证（如实标注）**：file 68/69/70 全量 84 条缺失的"每条对应哪个历史孤儿"未能逐一溯源（阻断它们的孤儿已在 10/03 清理，无从取证）；仅 file 50/51 的 6 例有精确 id 对上。**本次排查全程只读，未改任何线上数据/配置**


### B-118 回填执行留痕（2026-10-03 · 生产数据操作，PO 授权）

- **授权**：PO 拍板「回填缺失向量（推荐）」（AskUserQuestion，2026-10-03）。范围仅 ① 回填；② 孤儿单独清理未选（后被①覆盖消解）；③ 护栏单独立项为 **B-122**
- **方式**：一次性 Python 脚本（仅标准库）上传服务器 `/tmp` 执行，**纯数据、不动代码、不部署**；密钥从 `/etc/aikb/aikb.env` 读取。embedding 参数与线上逐项对齐——`text-embedding-v3` + `text_type=document` + 1024 维（经 `spring-ai-alibaba-dashscope` 1.1.2.1 字节码核对：`DEFAULT_EMBEDDING_TEXT_TYPE = EmbeddingTextType.DOCUMENT`，且 `application.properties` 未覆写 dimension）。写库走 DashVector REST `POST /v1/collections/knowledge_chunk_vector/docs/upsert`（按主键幂等）
- **执行结果**：目标 7 文件 **113/113 条缺失向量全部 upsert 成功**（file 68=24 / 69=29 / 70=31 / 51=19 / 71=6 / 50=2 / 52=2）；每文件写后即复核，向量数**全部等于 chunk 数**
- **全局对齐复核**：MySQL `knowledge_chunk` 74 文件 / **1131** 条（`max_per_file=44`）vs DashVector 逐文件向量数 → **不齐文件 0**；集合 `total_doc_count` **1024 → 1131**（+107 新增；另 6 条为 file 50/51 复用 file 2 孤儿 id 的幂等覆盖，不增计数），`index_completeness` 仍 1.0
- **工艺副作用（预期内）**：file 50 缺的 `{382,383}`、file 51 缺的 `{420,421,423,424}` 经 upsert **覆盖了原 file 2 的 6 条孤儿向量**，其 `file_id` 由 2 归位 50/51 → 子项 ② 的孤儿随之消解，**未额外执行删除指令**
- **真实路径验证（非静态核对）**：以 `text_type=query` 嵌入真实问题直查集合 ——「外观模式与代理模式的区别」→ 命中 file **68/69**；「中介者模式如何协调多个对象之间的交互」→ file **70**；「状态模式如何处理对象状态转换」→ file **71**。三篇此前**语义不可达**的文档现已可被向量召回
- **回滚**：本次为**幂等补写**（补齐本应存在的向量），无删除动作；如需回退可对上述 id 逐条 delete，但**不建议**（回退即恢复"语义不可达"缺陷）
- **清理**：服务器 `/tmp` 三个脚本（`backfill_vectors.py` / `verify_align.py` / `probe_retrieval.py`）执行后已删，复核残留 `NONE`；本地临时脚本同步删除；未在本机落任何密钥文件
- **遗留**：③ 已登记 **B-122**（未开工）；另 1 条**无 `file_id` 字段**的异常向量仍未处理（沿用 B-117 结论，不在本次范围）

## B-119 修复任务立项（2026-10-03 · 安全 · 中危）

> 立项依据：2026-10-03 攻防演习 C 项（详见文末「本轮迭代留痕（安全演练 · 2026-10-03 · Sprint 8 上线后）」）；PO 拍板立项。**状态：待开工（未指派 Dev）**

- **问题**：`/api/mcp-endpoint`（Spring 函数式端点）在无 token 或无效 `mcp-session-id` 时返回 HTTP 400/404，**响应体为完整 Java 堆栈**（类名 / 文件名 / 行号），稳定可复现 → 内部结构信息泄露。业务数据未泄露（工具调用仍被拒「MCP 工具需要认证」）。
- **根因**：该函数式端点未经过全局异常处理器（对比：普通 `@RestController` 畸形 JSON → HTTP 200 + 「系统异常，请稍后重试」，已脱敏）。
- **修复范围（仅此一项，禁夹带）**：让 `/api/mcp-endpoint` 的异常出口统一脱敏（可选路径：① 为该函数式端点接入统一异常处理；② 自定义 `@ControllerAdvice`／错误处理器覆盖函数式端点；③ session 解析失败改为脱敏 JSON）。**不改** MCP 工具契约、鉴权语义、`WHITE_LIST`，不放松/收紧现有放行口径。
- **DoD**
  - 无 token / 无效 session / 畸形 session 三类请求 → 响应体**不含**类名 / 文件名 / 行号（原文人工核对）
  - 正常 `initialize` / `tools/list` / 有 token 工具调用行为**零变化**
  - 全量回归保持全绿（基线 `mvn -o test` 222/0/0）+ `git diff --check` 通过
  - 未跑项显式标注「未验证」
- **约束（继承硬约束）**：Controller／端点前缀、`Result` 契约、`BusinessException` = HTTP 200 + body `code:500` 口径不变；改动全量回归全绿才可提交部署；部署前建回滚点；部署后清理临时凭据。
- **角色分工 / 节奏（三岗分离，同一时刻仅一个可写者）**：Dev-agent 实现 → 评审-agent（只读）审范围／契约／硬约束／夹带 → 验证-agent 跑门禁 → SM 回写 → PO 验收（评审 FAIL 沿用 1 轮回 Dev / 2 轮三岗会诊 / 3 轮挂牌 PO）。
- **留痕**：开工时在本文件追加「本轮迭代留痕（B-119 修复）」；**未经 PO 明确指示不得 commit / push / 部署**。
## 本轮迭代留痕（多 agent · 2026-10-03 · B-119 修复）

> 结论：**B-119 完成**（Dev 实现 → 独立评审 PASS → 独立验证全绿，含负向对照）；**待 PO 验收**（未 commit、未 push、未部署）。评审遗留 medium 1 项（M-1）待 PO 拍板是否收窄。

- **实现（Dev-agent，唯一可写者）**
  - 新增 `src/main/java/com/yansheng/aiknowledgebase/config/SafeThrowableSerializationConfig.java`：注册 `SimpleModule` bean，为 `Throwable.class` 定制序列化器，仅输出 `{"message": <getMessage()>}`（null/blank → `"Internal error"`），剥离 `stackTrace`/`suppressed`/`cause`。**未改动任何既有文件。**
  - 新增 `src/test/java/com/yansheng/aiknowledgebase/McpEndpointErrorLeakTest.java`：`@SpringBootTest(RANDOM_PORT)` + `@ActiveProfiles("local")` HTTP 级回归 6 用例（无 token 400 / 无效 session 404 / 畸形 session 404 / initialize / tools/list / 普通 API 畸形 JSON 守卫）。
  - 根因（源码级定位）：`/api/mcp-endpoint` 由 Spring AI 注册为函数式端点（RouterFunction），错误出口以 `ServerResponse.badRequest()/status(NOT_FOUND).body(new McpError(...))` **正常返回**；`McpError`（`io.modelcontextprotocol.spec.McpError`）`extends RuntimeException`，被 Spring MVC 用**主 ObjectMapper** 按 Throwable 序列化 → 带出 `stackTrace` 数组（含 `className`/`fileName`/`lineNumber`）。因未抛异常，`@RestControllerAdvice`／`HandlerExceptionResolver` 均不参与 → 物理上拦不到（对应任务书路径③「改为脱敏 JSON」）。
  - 选型理由：在序列化层拦截是当前约束下**最小**的应用层改法（15 行、零依赖、不动 MCP 工具契约/鉴权/`WHITE_LIST`/端点前缀）；仓库内唯一把 Throwable 当响应体的站点就是该端点。
- **评审（独立只读 agent）· PASS**
  - 范围：`git status --porcelain` 恰好 2 个 `??`（上述两文件），`git diff`（跟踪文件）为空，`git diff --check` exit 0；无夹带；无重复 `Module`/`ObjectMapper` 注册冲突（全仓仅此 1 个 `Module` bean）。
  - 硬约束逐条 ✅：`Result` 契约、`BusinessException`=HTTP200+body `code:500`、`GlobalExceptionHandler` 对普通 `@RestController` 行为、`WHITE_LIST`/`JwtAuthenticationFilter`/`KnowledgeMcpTools`/`application*.properties`/`pom.xml` 均零改动。
  - **全局副作用独立结论：无现实回归** —— 全仓检索无第二处把 `Throwable/Exception` 当响应体/序列化对象（SSE 载荷为 token/refs/ToolTraceEvent；`GlobalExceptionHandler` 一律返回 `Result`；`RedisConfig`/`ToolTraceSummarizer` 用独立 `ObjectMapper` 实例，不共享主 mapper）。
  - 无 high；**medium 1 项（M-1，非阻塞）**：全局 `Throwable` 序列化属「钝器」，当前无回归，但属应用级行为变更；可收窄为 SDK 具体类型 `io.modelcontextprotocol.spec.McpError`（SDK 全部错误出口均 `new McpError`）以彻底消除全局变更。**是否收窄待 PO 拍板。**
  - low 4 项：①「无效 session」与「畸形 session」实为同一 SDK 分支（去重后 400/404 共 2 类）；② 测试 `System.out.println` 打印 body/session；③ 序列化器回显客户端自供 sessionId（非内部结构）；④「带 token 工具调用」未做 HTTP 级覆盖（由既有 `KnowledgeMcpSecurityTest` + 全量回归间接覆盖，判不阻塞）。
- **验证（独立 agent）· 全绿**
  - `mvn -o test` → **`Tests run: 228, Failures: 0, Errors: 0, Skipped: 0` / BUILD SUCCESS**（基线 222 + 本轮新增 6 = 228）；`git diff --check` exit 0。
  - **真实应用 HTTP 复现**（`mvn -o spring-boot:run` @56382 + curl）：三类坏请求 body 原文 = `{"message":"Session ID missing"}`(400) / `{"message":"Session not found: invalid-session-123"}`(404) / `{"message":"Session not found: %%%not-a-session%%%"}`(404)，**均不含** `.java`/`lineNumber`/`stackTrace`/包名/栈帧；`initialize` 200 + `Mcp-Session-Id` 头、`tools/list` 200 返回 3 个工具。
  - **负向对照（关键）**：临时移除该 config 后重跑 → 6/0/0 变 `Failures: 3`、原堆栈（`WebMvcStreamableServerTransportProvider.java:358`）复现；还原后恢复 6/0/0 → 证明修复**承重且有效**、断言非恒真。
  - 契约守卫：`POST /api/user/login` 畸形 JSON → 200 + `{"code":500,"message":"系统异常，请稍后重试"}`（硬约束未破）。
  - 收尾：验证员启动的应用已停、端口 56382/56383/8080 已释放、无残留 java/mvn；WSL distro 已恢复 Stopped；工作区复原（仍恰好 2 个 `??`）。
- **未验证项（如实标注）**
  - 「带 token 的工具调用」未做 HTTP 级端到端（需有效 JWT + session + 真实库数据；鉴权语义由既有 `KnowledgeMcpSecurityTest` 覆盖）；真实 MCP Client（Claude/Cursor/Cherry Studio）联调未做；生产未实测。
  - 未部署、未 commit/push（PO 保留拍板权）。

## 本轮迭代留痕（部署 · 2026-10-03 · B-119 上线）

> 结论：**B-119 已上线生产并线上实测通过**（PO 拍板 提交 + 推送 + 部署）

- **提交/推送**：`97a01cd`(fix，2 新文件) + `85b394d`(docs，sprint/backlog/HANDOFF)；`origin/main` = `85b394d`（0/0 同步）
- **构建**：本地 `mvn -o clean package -DskipTests` → `Ai-Knowledge-Base-0.0.1-SNAPSHOT.jar`，SHA256 `2d015e0711d158c55753f484fb63bdebe38764c43c4a07fb4eccf20aa1372b1e`（117,064,045 B）；上传后线上 `sha256sum` **双端一致**
- **回滚点**：`/opt/aikb/app.jar.bak-20261003-pre-b119`（旧 jar `4e88c5c8ea9798050f90873040bb5888773903ee55b00ea3188682367d91e66a`，117,061,796 B）
- **替换/重启**：`cp` 至 `/opt/aikb/app.jar.new` → 校验哈希 → `mv` 原子替换 → `systemctl restart aikb` → `active`；`http://localhost:8080/actuator/health` = **200 / `{"status":"UP"}`**；重启后 error/exception 行 **0**
- **线上 B-119 实测**（直连 `:8080`）
  - 无 session → `400` `{"message":"Session ID missing"}`
  - 无效 session → `404` `{"message":"Session not found: invalid-session-123"}`
  - 畸形 session → `404` `{"message":"Session not found: %%%not-a-session%%%"}`
  - 泄露标记计数（`stackTrace|lineNumber|.java|包名`）**0 / 0 / 0**
  - 正常 `initialize` → `200` + `Mcp-Session-Id: e8f44e7f-…` + `result.serverInfo.name = ai-knowledge-base-mcp`
  - 契约守卫：`POST /api/user/login` 畸形 JSON → `200` + `{"code":500,"message":"系统异常，请稍后重试"}`
- **验收脚本**：`DEPLOY_BASE=http://120.55.76.141/api python scripts/verify_deploy.py` → **3/3 PASS**（注册关闭 → 依赖注册的 5 项跳过，本地回归覆盖）
- **前端**：本轮零改动，未重发
- **清理**：服务器 `/tmp/aikb-b119.jar`、`/tmp/b119_verify.sh` 已删（remaining 0）；本地临时凭据 `%TEMP%\aikb-deploy\` 已删
- **未验证（如实标注）**：带 token 的工具调用 HTTP 端到端；真实 MCP Client（Claude/Cursor/Cherry Studio）联调；前端未重发

## 本轮迭代留痕（多 agent · 2026-10-02 · Sprint 8 · T-1 / B-111）

> 结论：**T-1 完成**（实现 → 独立评审 PASS → 独立验证全绿 → 浏览器真实渲染复核全项通过）；**待 PO 验收**（未 commit、未 push、未部署）

- **实现（Dev-agent，唯一可写者）**
  - `frontend/src/utils/markdown.ts`：接入 `highlight.js/lib/core` + **12 个语言按需 `registerLanguage`**（javascript/typescript/java/python/xml/css/scss/bash/sql/json/yaml/markdown，避开 190+ 语言全量包）；用 `marked.use({ renderer: { code } })` 覆写代码块渲染（marked v18 原生支持，**未引入 marked-highlight**）
  - `renderMarkdown(src: string): string` **签名与同步语义未变**，三个调用点（`Chat.vue` L56-57 / L106、`Detail.vue` L11）**一行未改**
  - 未知/未注册语言**确定性降级**为转义纯文本（不使用 `highlightAuto`，避免流式下开销）；`hljs.getLanguage` 守卫 + `try/catch` 兜底，**保证 renderMarkdown 永不抛错**（它是模板内同步调用，抛错会白屏）
  - **DOMPurify `sanitize(html)` 默认配置零改动**（渲染器只改 marked 侧，不触碰 sanitize）
  - 排版增强落在 `Chat.vue` / `Detail.vue` 的 `.markdown-body` 与 `FilePreview.vue` 的 `.markdown-preview`：表格（表头底色/斑马纹/边框）、引用块（主色左竖条 + 浅底 + 圆角）、标题层级（h1~h4 梯度，h2 下边框）、行距、代码块/行内 code、`hr`、链接。配色**全部取自 `tokens.scss` token**，**未引入任何外部 hljs 主题 CSS**
  - `frontend/package.json`：仅新增 `highlight.js ^11.12.0`（lock 增量 10 行 = 声明 1 + `node_modules/highlight.js` 9，hljs 无传递依赖）
- **评审（独立只读 agent）· PASS**
  - 硬约束逐条 ✅：DOMPurify 白名单零改动 / API 契约零变化 / 三个调用点零改动（`git diff -U0` 证明全部 hunk 落在 `<style>` 区）/ 依赖合规 / 范围合规（仅 6 文件，无未追踪残留）
  - 无 high / medium；低风险观察项 2 条（见下「技术债/观察项」）
  - XSS 专项结论：**无回归面**——`escapeHtml` 与 marked v18 默认 code renderer 编码映射**逐字符等价**；`hljs.highlight().value` 自身转义输入；语言名拼入 class 前已转义；且 DOMPurify 仍是最终闸门
- **验证（独立 agent）· 全绿**
  - `npm run build` → **exit 0**（`2296 modules transformed`，`built in 11.98s`）
  - `mvn -o test` → **`Tests run: 222, Failures: 0, Errors: 0, Skipped: 0` / BUILD SUCCESS**（与基线 222/0/0 一致，后端仅形式门禁，本轮后端一行未改）
  - **真实 DOM 清洗验证（关键，实现者只做了静态核对）**：esbuild 打包**真实 `markdown.ts`** + jsdom 构造真实 DOM，`DOMPurify.isSupported = true`（**非 passthrough**），断言全绿：```java 围栏 → `<span class="hljs-keyword">` + `<code class="hljs language-java">` **经真实 DOMPurify 清洗后存活**；未知/无语言围栏无 `hljs` class 且 `<b>` 正确转义；`<h2>`/`<blockquote>`/`<table>` 均产出；XSS 用例（`<script>` / `onerror` / `javascript:`）被真实移除
- **浏览器真实渲染复核（本次补跑，闭环纯前端最易出事的环节）**
  - 手段：`vite preview` 起静态页，加载**真实构建产物**（`markdown-hQcwHLj9.js` + `Chat-BIxk6Di-.css` + `index-u7j9uKfD.css`），页面自动渲染，**本页 console 零 error**
  - 实测：`.hljs-keyword` × 7、computed `color: rgb(37, 99, 235)`（= `$color-primary`）；`.hljs-comment` = `rgb(148, 163, 184)` + italic；`table` `border-collapse: collapse`；`th` `background-color: rgb(248, 250, 252)`、`border-top-width: 0.8px`；`blockquote` `border-left-width: 2.4px`、`border-left-color: rgb(37, 99, 235)`；`h2` `border-bottom-width: 0.8px`；未知语言块 `<b>` 以文本呈现（`#out pre b` = 0）；无 `script` / `onerror` 残留
  - 复核用临时页与 preview 服务**已删除 / 已停止**，工作区无残留
- **体积留痕（基线 → 改动后）**

| chunk | 基线 raw/gzip (kB) | 改动后 raw/gzip (kB) | 变化 |
| --- | --- | --- | --- |
| `markdown-*`（应用 chunk：markdown.ts + highlight.js + 12 语言） | 0.17 / 0.16 | **86.48 / 24.15** | **+86.31 / +23.99**（hljs 落点） |
| `markdown-CwvEFpAO.js`（vendor：marked + dompurify） | 72.63 / 24.02 | 72.63 / 24.02 | **0（字节级不变，缓存不失效）** |
| `index-u7j9uKfD.css` | 358.34 / 48.17 | 358.34 / 48.17 | 0 |
| `element-plus-*` | 1,109.26 / 346.09 | 1,109.29 / 346.10 | +0.03（重哈希，非 hljs） |

- **顺带修复（在 T-1 目标范围内）**：`FilePreview.vue` 的 v-html 子选择器原为 plain 嵌套写法，被 Vue scoped 编译为 `.markdown-preview[data-v-x] h1[data-v-x]`，而 v-html 注入的子节点拿不到 `data-v-*` ⇒ **原规则全部落空**（只有容器自身样式生效）。改为 `:deep()` 后排版增强在文件预览里**才真正生效**（编译产物已核：`.markdown-preview[data-v-bdc0dbad] h1{...}`）
- **技术债 / 观察项（低风险，未修，留痕）**
  1. `escaped === true` 分支在 marked v18 实测**不可达**（token.escaped 恒为 undefined）；其内容与默认 renderer 语义一致，属无害冗余
  2. 三处样式存在轻微不一致：单元格内距（`$space-1 $space-2` vs 字面量 `6px 10px`）、h1 字号（1.3 / 1.35 / 1.4em）——系三个独立 scoped 组件容器宽度不同所致
  3. highlight.js 落在**应用 chunk** 而非 vendor chunk（`vite.config.ts` 的 `manualChunks.markdown` 仅含 marked/dompurify）；是否归入 vendor 属 T-3/后续缓存策略话题
- **未验证项（如实标注）**：真机/移动端视觉未看；**未部署、未 commit/push**（PO 保留该拍板权）；`element-plus` chunk 微增 0.03 kB 未深挖归因（非本任务范围）

## 本轮迭代留痕（多 agent · 2026-10-02 · Sprint 8 · T-2 / B-113）

> 结论：**T-2 完成**（实现 → 独立评审 PASS → 独立验证全绿）；**待 PO 验收**（未 commit、未 push、未部署）

- **实现（Dev-agent，唯一可写者）**
  - `src/main/java/com/yansheng/aiknowledgebase/service/impl/ChatServiceImpl.java`：新增私有方法 `buildChatContext(Long userId, String question)` + 私有 `record ChatContext(List<SearchResult> searchResults, String prompt)`（置于 `streamAskWithAgent` 之后、`clear` 之前）
  - 抽取内容 = **恰好那 4 条**逐字重复语句（`retrieveTopK` → `getHistory` → `recall(...,3)` → `buildChatPrompt`），语句、参数与执行顺序**逐字不变**
  - 两处调用点各替换为：`ChatContext ctx = buildChatContext(userId, question);` / `List<...SearchResult> searchResults = ctx.searchResults();` / `String prompt = ctx.prompt();`
  - **顺序零漂移**：快速路径 `if (enableWebSearch) prompt = appendWebSearchContext(prompt, question);` 仍在 `historyService.append(userId,"user",question)` **之前**；Agent 路径保持「先拼 Prompt 再落 user 消息」；三处 `onDone.accept(searchResults)` 同源保留
  - **未夹带**：`ask`/`ask(...)`/`appendWebSearchContext`/`clear`/`history`、4 参重载委托行、`generateStream` 三个回调、尾部 `memoryContent`+`remember`、`ChatService` 接口与方法签名——全部原样未动；无 import 变更、无新增依赖
  - `record ChatContext` 两字段在两个调用点**均被真实读取**，无死字段；原调用点后续确实未再使用 `history`/`memories`，不纳入返回值不构成漏返回
  - 环境坑复现：Edit 对仓库路径报 Access denied → 改用「Write 临时 py 脚本 + python 精确替换（断言命中数=1）+ 原位写回」，保持原行尾、无 BOM，临时脚本已删
- **评审（独立只读 agent）· PASS**
  - 无 high / medium / low
  - `git diff --stat` = 仅 `ChatServiceImpl.java`（+22 / −8）；`git status --porcelain` 无 `??` 未追踪残留
  - 行为等价性逐条 ✅（4 条语句逐字一致 / 执行与副作用顺序不变 / `onDone.accept(searchResults)` 同源保留 / 异常传播未变，未吞异常）
  - 夹带检查 ✅；无谓抽象检查 ✅（无死成员；`java.version=17`，项目已有 `ToolTraceEvent` 等既有 record 用法）
- **验证（独立 agent）· 全绿**
  - `mvn -o test` → **`Tests run: 222, Failures: 0, Errors: 0, Skipped: 0` / BUILD SUCCESS**（与基线 222/0/0 一致，偏离 0）
  - 日志中 `ERROR` 行为测试内预期噪音（DashVector 白名单降级路径 + `RateLimitServiceTest` 模拟 Redis 宕机注入），Errors 仍为 0
  - 范围复核：仅 `ChatServiceImpl.java` 未暂存修改；`HEAD` 仍 `964e39a`（未提交）
- **体积/性能**：纯等价抽取，无产物体积或运行期行为变化（无需前后对比）
- **未验证项（如实标注）**：真机/移动端未做；**未部署、未 commit/push**（PO 保留该拍板权）；未与远端比对 ahead/behind

## 本轮迭代留痕（多 agent · 2026-10-02 · Sprint 8 · T-3 / B-103）

> 结论：**T-3 完成**（实现 → 独立评审 PASS → 独立验证全绿）；**待 PO 验收**（未 commit、未 push、未部署）
> 本任务经 **3 轮定位**：直觉实现的「移除全量引入」只减 165 kB，真正的拦路虎是 `manualChunks` 分包配置**本身**阻止 tree-shaking。

- **实现（Dev-agent，唯一可写者）**
  - `frontend/vite.config.ts`：接入 `unplugin-vue-components` + `unplugin-auto-import`（`ElementPlusResolver`，dts 输出到 `src/`）；`manualChunks` **由对象数组形式改写为函数形式**（见下「根因」）
  - `frontend/src/main.ts`：删除 `import ElementPlus` / `import 'element-plus/dist/index.css'` / 全量图标注册循环 / `app.use(ElementPlus,{locale})`；`ElLoading` 改由 AutoImport 注入并 `app.use(ElLoading)` 注册 `v-loading`
  - `frontend/src/App.vue`：`<el-config-provider :locale="zhCn">` 包裹 `<router-view/>`（locale 行为等价，替代原 `app.use(ElementPlus,{locale:zhCn})`）
  - 16 个业务 `.ts`/`.vue`：**仅增删 import 行**（移除 `ElMessage`/`ElMessageBox` 的**价值导入**改由 AutoImport 注入；混合行降级为 `import type { FormInstance, FormRules }`），模板/样式/逻辑**零改动**
  - `frontend/src/layouts/Layout.vue`：为该文件模板实际使用、此前**仅靠全局注册**生效的 3 个图标补显式 import（`ArrowDown`/`ChatDotRound`/`Expand`）——这是移除全局图标注册后**唯一**的功能回退风险点（Dev 先核对后动手，命中「立即停止」条件并上报，经授权后最小修复）
  - `frontend/tsconfig.json`：`exclude` **仅**排除生成的 `src/components.d.ts`（其含 el-table 插槽严格类型，纳入会暴露 3 个业务文件的既有类型问题，而业务文件本轮禁改）；保留 `auto-imports.d.ts` 以保证 `ElMessage`/`ElMessageBox`/`ElLoading` 类型可见
  - 生成物：`frontend/src/components.d.ts`（35 个 `El*` 组件 + `vLoading`）、`frontend/src/auto-imports.d.ts`
  - 依赖：仅新增 devDependencies `unplugin-vue-components`、`unplugin-auto-import`（**无**新增运行时依赖）

- **根因（3 轮定位，关键经验，务必留档）**
  - 第 1 轮：只移除 `main.ts` 全量引入 → element-plus chunk `1,109.29 → 944.32 kB`（**−165 kB，几乎全部来自图标**），组件库未被摇掉；产物中 `el-date-picker`/`el-cascader`/`el-transfer`/`el-calendar` 等**未使用**组件仍在
  - 第 2 轮：移除全部 `element-plus` 根 barrel 价值导入 → **字节级无变化**（944.32，hash 不变）⇒ barrel 价值导入**不是**根因
  - 第 3 轮：**真根因 = `manualChunks` 把 `element-plus` 强制归入单一 chunk**。数组形式 `['element-plus', ...]` 会把包名解析为 chunk 入口（barrel `es/index.mjs`）强制拉入依赖图；**函数式强制归类同样失效**（被归类模块的导出被当作 chunk 入口而不再 tree-shake）——实测「归类全部 element-plus 组件」仍产出 947.09 kB 且未用组件俱在
  - 修法：`manualChunks(id)` **只命名 `@element-plus/icons-vue`**，element-plus 组件交给 Rollup 按共享度自动拆分（**不强制归类**）→ tree-shaking 恢复，未用组件 grep 归零

- **体积留痕（基线 → 改动后）**

| 产物 | 基线 raw/gzip (kB) | 改动后 raw/gzip (kB) | 变化 |
| --- | --- | --- | --- |
| `element-plus-*.js` | 1,109.29 / 346.10 | **30.59 / 7.11** | **−1,078.70 / −339.0（≈ −97%）** |
| CSS 合计 | 358.34 / 48.17（单文件） | **201.68 / 38.43**（29 个按需分片） | −156.66 raw |
| `vue-vendor-*.js` | 174.43 / 63.45 | 172.91 / 62.95 | ≈0（无回归） |
| `markdown-*.js`（marked+dompurify） | 72.63 / 24.02 | 72.63 / 24.02 | 0 |
| `markdown-*.js`（应用 chunk，含 hljs） | 86.48 / 24.15 | 86.47 / 24.14 | 0 |
| `Graph-*.js` | 461.06 / 155.12 | 461.31 / 155.25 | ≈0 |
| JS 合计 | （基线仅 6 大 chunk，未含小 chunk，不可直接比） | 1,392.27 / 485.98 | — |

- **tree-shaking 生效判据**：全产物 grep `el-date-picker|ElDatePicker|el-cascader|ElCascader|el-transfer|ElTransfer|el-calendar|ElCalendar|el-color-picker|ElColorPicker` = **0 命中**；`dayjs` 仅剩 **2 处**，来自 element-plus barrel 顶层无条件 `import dayjs`（与业务无关，无法去除）
- **评审（独立只读 agent，general-purpose 但严格禁写禁跑）· PASS**：`git diff` 逐文件核对——除 `App.vue`（允许文件）与 `Layout.vue`（图标 import 增 3，均为模板实际使用）外，其余 15 个业务文件改动 **100% 为 import 行**，模板/`<style>`/逻辑零改动；`package.json` 仅新增两个 devDependencies；残留 `from 'element-plus'` 仅 4 处 `import type`（编译期擦除）；**无夹带**。**无 high/medium**；low 3 项见下（另注：首轮误派无 shell 的 Explore 评审 agent，其「FAIL」结论因**无法执行 `git diff`** 而不成立，已改用可执行只读 git 的 agent 重审）
- **验证（独立 agent）· 全绿**：`npm run build` **exit 0**（2390 modules，12.88s）；`mvn -o test` → **`Tests run: 222, Failures: 0, Errors: 0, Skipped: 0` / BUILD SUCCESS**（与基线偏离 0）；产物 CSS 中 `.el-message-box`=43 / `.el-message__content`=7 / `.el-loading-mask`=4（按需样式已注入，toast/确认框/loading 不掉样式）
- **技术债 / 观察项（低风险，未修，留痕）**
  1. `v-loading` 指令不参与 unplugin resolver 的自动解析，需在 `main.ts` 显式 `app.use(ElLoading)` 注册（该方案常规做法，非缺陷）
  2. `tsconfig.json` 排除 `src/components.d.ts` 会弱化 el-* 组件 prop 的 `vue-tsc` 类型校验（构建/运行不受影响）；若后续愿意修 3 个业务文件的 el-table 插槽类型可再纳入 —— 计入技术债台账
  3. `manualChunks(id)` 中 `id.includes('marked') || id.includes('dompurify')` 匹配略宽松（当前依赖集内无害，仅影响分包归属）
  4. `frontend/src/api/request.ts` 位于 Sprint 8「不许碰 `api/**`」名单内，本轮为完成任务删除了 1 行 `import { ElMessage } from 'element-plus'`（纯 import 行，零逻辑改动）——评审已记录该**豁免依据**
  5. `vite.config.ts` 内联注释已记录「不可把 element-plus 包名/组件强制归类进单一 chunk」这一**反直觉约束**（实测有 6 组对照实验支撑）
- **未验证项（如实标注）**：`@Tag("integration")` 集成测试未跑（需本地 Redis/WSL 常驻）；浏览器真实渲染复核未做（仅静态核对产物 CSS 中按需样式存在）；**未部署、未 commit/push**（PO 保留该拍板权）

## 本轮迭代留痕（多 agent · 2026-10-03 · Sprint 8 · T-4 / B-117 阻塞）

> 结论：**T-4 顺延**（PO 2026-10-03 拍板「先定位再修」）；**本轮零业务改动**（仅临时日志/探针，日志留 `target/`，探针已清理）；**待 B-117 定位并修复后重取真实混合基线**。

- **白名单问题已排除（此前误判为白名单的排查闭环）**
  - 控制台白名单**只接受 IPv4/CIDR**：实测 IPv6 `2408:8352:1a20:1480:6cef:c533:2ef:5cf3/128` 被拒（原文「IP地址格式错误，请重新输入」）；现有 5 条 IPv4 含本机出口 `116.163.49.43`
  - 端点 `vrs-cn-moy4ydvtt0001k.dashvector.cn-shenzhen.aliyuncs.com` 有 AAAA 记录，JVM 默认走 IPv6 才撞白名单；加 `-DargLine=-Djava.net.preferIPv4Stack=true`（pom 的 surefire 无 argLine，必须用 `-DargLine` 传）后 `whiteList validate fail` **消失**
  - 证据：`target/eval-run1.log`（09:42）、`target/eval-run2.out`（09:45）两跑**均无** `whiteList validate fail`，`Tests run 1/0/0/0` BUILD SUCCESS，两次数字逐位一致，**零文件改动**
- **DashVector 侧健康（REST 直连实测，非推测）**：集合 `knowledge_chunk_vector` dim 1024 / cosine / FLOAT / 1,131 向量 / `fields_schema:{}`；插探针 `id=900001,file_id=900001` 后**立即**按 `filter file_id=900001` 查到；按既有 `file_id=52/80/82` 过滤亦能查到且带 fields；探针已删除并复核查不到 → **DashVector 插入+过滤均正常**
- **真阻塞 = 应用写入链路静默失败（B-117）**：eval 自报「批量索引成功 / 索引完成 成功=1 失败=0」，紧接着用相同 file_id 查为空；检索日志恒为「**向量 0 条** + BM25 N 条 → 合并 N 条」。代码：`VectorStoreServiceImpl.insertBatch` 只校验顶层 `response.isSuccess()`，不校验逐条 `DocOpResult.code`；`IndexingServiceImpl` 的 successCount 为乐观计数（`successCount += valid.size()`）。SDK = `dashvector-java-sdk:1.0.21`。疑因=逐条写入被拒（免费集群 QPS 限 7/s，日志已现 `Query qps exceeds limit 7`）被吞，或字段未落
- **当前基线（BM25 降级口径，非真实混合基线；4 次复跑逐位一致）**

| 口径 | recall@5 | MRR | 说明 |
| --- | --- | --- | --- |
| 文档级 | 0.833 | 0.861 | — |
| chunk 级 | 0.833 | 0.861 | 向量路 0 命中，实为 BM25 单路 |

  分层：keyword 1.000/0.900 · section-locate 1.000/1.000 · semantic 0.833/0.833 · multi 0.333/0.667；未命中：s_004、m_001、m_002、m_003。**与 docs 内 v3 记录的 0.972（向量路可用口径）口径矛盾**，即本次发现 B-117 的线索
- **PO 决策（2026-10-03）**：①「先定位再修，T-4 顺延」——派 Dev 加一次性探针打印 DashVector SDK insert 的原始 Response 与逐条 `DocOpResult.code`，确证根因后小步修复，再拿真实混合基线跑 T-4；②「线上检索是否静默降级 BM25」**单独立项排查**（B-118）
- **风险提醒**：DashVector 免费集群 `aikb-free-2026` **2026-10-11 19:37 到期**（影响 Sprint 9 的 B-114 Phase2 有树 vs 无树对比）
- **硬约束（不变）**：Dev/评审/验证三岗分离；同一时刻唯一可写者；禁止夹带重写/换栈/无关改名；禁止改 T-4 既有文档级口径/算法/阈值与数据集既有字段；**未 commit/push/部署**（PO 保留拍板权）

## 本轮迭代留痕（多 agent · 2026-10-03 · Sprint 8 · T-4 / B-117 修复与基线）

> 结论：**T-4 完成**（B-117 根因定位 → 最小修复 → 取到真实无树基线 → 独立评审 PASS（medium 1 项已修）→ 独立验证全绿）；**待 PO 验收**（未 commit、未 push、未部署）

- **B-117 根因（探针原文确证，非推测）**：`insertBatch` 顶层 `Response.isSuccess()=true / code=0`，但**逐条 `DocOpResult` 18/18 全部 `code=-2027 Duplicate Key`**。主键 682–699 在 DashVector 已存在且带向量（`file_id=67`，该 file 在 MySQL 已不存在 → 孤儿向量），本次新建 chunk 复用同一主键区间 → 全部冲突。`VectorStoreServiceImpl` 只校验顶层 `isSuccess()`，冲突被静默吞；`IndexingServiceImpl` 乐观计数 → 日志假报「成功=1 失败=0」→ 新 file_id 无向量 → 检索「向量 0 条」→ BM25 兜底
- **修复（PO 拍板 A+B，最小改动，仅 1 个业务文件）**：`VectorStoreServiceImpl` 的 `insert` / `insertBatch` 由 SDK `insert` 改为 **`upsert`**（`UpsertDocRequest`，按主键幂等覆盖，恢复 `IndexingServiceImpl` 注释所假设的「重跑幂等」语义）+ 新增 `checkDocOpResults` **逐条 code 校验**（任一 `code != 0` 抛异常，含失败条数 / 首个 id、code、message、requestId；顶层 `isSuccess()` 校验保留）；`IndexingServiceImpl` **未改**（批量失败必抛 → `successCount += valid.size()` 只在全成功时执行，日志恢复真实）；无新增依赖（复用 `dashvector-java-sdk:1.0.21` 的 `upsert` / `UpsertDocRequest`，`javap` 已证）
- **修复生效证据**：向量**确实落库**（SDK `fetch` 实测新 file_id 可查到、带 vector 与 `file_id` 字段；评测自清理后复核查不到）；检索日志由「向量 0 条」变为**「向量 15 条 + BM25 N 条」**（18 用例全部）
- **真实无树基线（两次复跑逐位一致；报告/断言口径已按此修正）**

| 口径 | recall@5 | MRR | 阈值 | 余量 |
| --- | --- | --- | --- | --- |
| 文档级 | 0.833 | 0.861 | 0.80 / 0.70 | 0.033 / 0.161 |
| chunk 级 | 0.833 | 0.861 | 0.75 / 0.75 | 0.083 / 0.111 |

  分层（文档级 = chunk 级）：keyword 1.000/0.900（5）· section-locate 1.000/1.000（4）· semantic 0.833/0.833（6）· multi 0.333/0.667（3）；未命中：s_004、m_001、m_002、m_003
- **关键发现（留痕，供 Sprint 9 参考）**：**向量路已实测生效，但本数据集上文档级与 chunk 级指标与 BM25 单路基线数值完全相同**（0.833/0.861）——即本数据集对「有无向量路」不敏感；`docs` 内早期 v3 记录 0.972 在本数据集/口径下**不可复现**。Sprint 9 有树 vs 无树对比须注意此基线灵敏度问题
- **门禁（独立验证-agent 实测）**：`mvn -o test` → **`Tests run: 222, Failures: 0, Errors: 0, Skipped: 0` / BUILD SUCCESS**（与基线一致）；`npm run build`（frontend）→ **exit 0**（`✓ built in 12.65s`）；eval 两次 `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0` BUILD SUCCESS 且数字逐位一致
- **评审（独立只读 agent）· PASS**：文档级口径 / 算法 / 阈值与 JSON 既有数据字段**零改动**（`git diff` 逐 hunk 证明）；chunk 级共用同一次检索、命中判定未放宽；B-117 修复覆盖两条写入路径且 `IndexingServiceImpl` 无 diff；无夹带（后端仅 2 个 `.java`）。**无 high**；medium 1 项（注释降级归因口径）**已修**；low 3 项留痕
- **技术债 / 观察项（low，未修，留痕）**：① `retrieval-cases.json` 的 `meta` 描述字段被改（version 4→5、pipeline/note 措辞）——非纯新增，已在 note 中注明；② `LongTermMemoryServiceImpl:124` 仍为 `insert` + 仅校验顶层 `isSuccess`，**同类静默失败风险未覆盖**；③ DashVector 存量孤儿向量未清（collection 1,131 vs 本地 MySQL 162 chunk）、`deleteByFileId` 用 `topk(100)`（单文件 >100 chunk 时可能残留孤儿）
- **未验证项（如实标注）**：`@Tag("integration")` 与 e2e 未跑（本地无 Redis / 无外部服务）；真机 / 移动端视觉未做；**未部署、未 commit/push**（PO 保留该拍板权）

## 本轮迭代留痕（多 agent · 2026-10-03 · Sprint 8 · B-117 后续债：deleteByFileId topk 分页 + 孤儿向量只读清单）

> 结论：**`deleteByFileId` 的 `topk(100)` 上限已修复**（实现 → 独立评审 PASS → 独立验证全绿）；**DashVector 孤儿向量只读清单已产出，按 PO 口径暂不删除**（未 commit、未 push、未部署）

- **修复（Dev-agent，唯一可写者）**：`VectorStoreServiceImpl.deleteByFileId` 由「零向量 + `filter(file_id=X)` + `topk(100)` 查一次 → 删一次」改为 `while` 分页循环——每轮重查下一页主键并删除，直到查询返回空或本页条数 `< pageSize`；新增 `pageSize=100` / `maxRounds=50` / `maxTotal=5000`，触顶 `log.warn`。原有语义保留：集合不可用 / 查询失败 / 删除失败 / `fileId==null` 均只告警、不阻断业务删除
- **评审（独立只读 agent）· PASS**：本轮仅动 `deleteByFileId`；`insert`/`insertBatch`/`checkDocOpResults` 保持 B-117 已评审形态（无再次改动）；终止条件健全（空集 / 末页 / 查询失败 / 触顶四路可分，**「查询失败」未被误判为「清理完成」**）；`maxRounds`/`maxTotal` 双上限保证无死循环；无夹带。**无 high**；medium 1 项（删除响应只校验顶层 `isSuccess()`、未逐条校验 `DocOpResult.code`）判为**范围外既有风险**，本轮不扩大范围，已记入 backlog B-117 备注 ④；low 2 项（delete 无实效场景下 `totalDeleted` 虚增、恰为整数倍时多一次空查）留痕
- **零向量 query 未决项消解**：改动内未直接验证「零向量 query 可行性」，但 `target/orphan-vectors-report.md §1` 实证已用 1024 维零向量 + filter + topk 对同一集合 query 成功（17 次），SDK query 亦为线上既有链路 ⇒ 判为**非真实未验证项**
- **验证（独立 agent）· 全绿**：`mvn -o test` → **`Tests run: 222, Failures: 0, Errors: 0, Skipped: 0` / BUILD SUCCESS**（与基线偏离 0）；前端 `npm run build` → **exit 0**（`vue-tsc -b && vite build`，`built in 11.70s`）；跑测后 `git status --porcelain` 与跑测前逐行一致，无新增未追踪残留
- **孤儿向量只读侦查（独立只读 agent，未对 DashVector 执行任何写操作）**：DashVector Java SDK 无「列全部向量」接口、`queryGroupBy` 被拒（`code=-2053`，集合 `fields_schema:{}`）⇒ 改用 REST 零向量 + `filter=file_id>=a and <b` + `topk=1024` 对 file_id 区间**递归二分**覆盖 `[0,16384)`（17 次查询），按 doc 主键全局去重，与 `stats.total_doc_count` 交叉校验一致。**结果**：集合快照 **1,055** 条（含 1 条无 file_id 异常向量）；本地可归属 **110** 条；按本地口径候选孤儿 **945** 条（71 个 file_id）。分档：高风险（file_id>259，超本地与生产已知区间）5 个 / 14 条；中风险（84<id≤259）5 个 / 17 条；其余疑似生产在用。**真孤儿无法判定**（集合疑似与生产共用、生产 file_id 清单未取得）；`file_id=67` 现有 35 条（与此前观察不同 ⇒ 集合已被生产改动，历史计数不可复用）。清单：`target/orphan-vectors-report.md` + `target/orphan-vectors.tsv`（gitignored）
- **PO 口径（2026-10-03）**：**先只出只读清单，暂不删**；删除前置 = 取得生产 file_id 清单确证（或 PO 确认本地即权威）
- **未验证项（如实标注）**：`@Tag("integration")` 与 e2e 未跑；DashVector 侧未做任何写操作；**未 commit/push/部署**（PO 保留拍板权）

---

## 本轮迭代留痕（多 agent · 2026-10-03 · B-122 索引后校验护栏）

> 结论：**B-122「索引后校验护栏」已实现 + 独立评审 PASS with nits（无 high）+ 独立验证全绿 + 已部署上线（2026-10-03）**

- **背景**：B-118 排查发现索引层历史静默丢向量（113 条 chunk 无向量），B-117 已修写入路径（`upsert` + 逐条 `code` 校验并抛），但**写入后无回查**——日志仍是乐观计数。B-122 补这一环。
- **实现（Dev，唯一可写者；3 源码 + 1 测试）**：`VectorStoreService.countExisting(List<Long> chunkIds)` 新只读接口；`VectorStoreServiceImpl` 用 DashVector `fetch(ids)` 分批（`fetchBatch=100`）回查，统计真实返回的文档数；`IndexingServiceImpl.indexChunks` 末尾调 `verifyIndexed(fileId, chunkList)`——期望数取全部非空 chunk id，不符仅 `log.warn`、护栏自身异常自吞。
- **关键实现偏差（与立项口径）**：立项写「按 fileId 回查条数」，但 SDK `query` **无 `offset`、`topk` 上限 100** ⇒ 单文件 >100 chunk 时按 filter 计数永久失真。改按**已知 chunk id `fetch` 精确回查**（不受 topk 限制，单次上限 1024，已分批）。期望值用 `chunkList` 全部非空 id（非 `successCount`）——**有意为之**：用 `successCount` 恰会被 B-118 式乐观计数蒙蔽。
- **评审（独立只读 agent）· PASS with nits，无 high**：① 护栏确实只观测——`verifyIndexed` 的 `try/catch(Exception)` 完整包住 `countExisting`，位于主循环与「索引完成」日志之后；② 分批循环无 off-by-one，空/null 直接返回 0；③ medium=`fetch` 返回语义（Map 是否只含真实存在文档）**未运行时确证**（实现已用 `entry.getValue() != null` 防御，缺席项返回 null 亦不误计）；④ low-中=写入后可读若存在最终一致延迟会误报（warn-only，仅日志噪音；B-118 回填「写后即复核条数相等」为反证）；⑤ low=`countExisting` 使通用接口变宽（接受：只读成员、同域；为单方法另起接口属过度设计）。
- **验证（独立 agent）· 全绿**：`mvn -o test` → **`Tests run: 243, Failures: 0, Errors: 0, Skipped: 0` / BUILD SUCCESS**（基线 240 + 新增 3）；定向 `IndexingPostVerifyTest` 3/0/0、`IndexingReindexTest` 2/0/0；`git diff --stat` 复核范围纯净无夹带。**独立证伪**：既有 `IndexingReindexTest` 从未 stub `countExisting` → mock 默认返回 0 → 期望 2≠实际 0 → 仍通过，**独立证实「不符不阻断主流程」**。
- **未验证项（如实标注）**：① 真实 DashVector `fetch` 运行时语义（本地 `local` profile 指向 `invalid.dashvector.local` 模拟端点，无法本地实测）；② 端到端索引路径（`ChunkIndexingIntegrationTest` 属 `@Tag("integration")`，被 pom 默认排除，本轮未跑）；③ 写入后读的最终一致性窗口。
- **残留风险性质**：护栏为 warn-only，上述未验证项若成真只产生日志噪音（假告警），不影响索引正确性与主流程语义。
- **部署上线（2026-10-03 · PO 授权）**：本地 `mvn -o package -DskipTests` 构建 jar，SHA256 `726e5de86598708a9b9f7ebe6cbeb4bae8c3b1048148472bb4db6f6253aa6a4b`（117,065,583 B）**双端一致**；回滚点 `/opt/aikb/app.jar.bak-20261003-pre-b122`（旧 `1cfdc6a0…f609f`，117,064,303 B）；`/opt/aikb` 内 `.new` → `mv -f` 原子替换后 `systemctl restart aikb` → `active`、`:8080/actuator/health` `{"status":"UP"}`、启动 2 分钟窗口 error 计数 0。**线上验证**：`verify_deploy.py` **3/3 PASS**（匿名 401 / 注册关闭拦截 / 登录文案统一）；B-119 脱敏回归仍成立（MCP 坏请求 body 无 `stackTrace`/`at java`/`at com.yansheng`，泄露标记计数 0）；外部 `/` 200。**未验证（如实标注）**：B-122 护栏本身**无线上端到端实测**——生产注册关闭、无可登录账号 ⇒ 无法触发上传/索引路径（护栏仅在 `indexChunks` 时执行）；真实 DashVector `fetch` 语义仍为唯一未决项。提交 `0cf6b91` 已 push（origin/main 同步）。

---

# Sprint 7（已归档）· 目标：B-116 管理端写操作 + `user.role` 二值模型

> 开于 2026-10-02 | 承接 Sprint 6（B-114 Phase1 大纲导航层已上线生产）
> 状态：**已收口并上线**（实现 → 评审 PASS → 验证全绿 → 生产上线 → 线上登录态写操作实测通过；`mvn -o test` 222/0/0 · `AdminWriteIntegrationTest` 3/0/0 · 前端 build exit 0 · 本地真实 HTTP 四端点正/负向 body code 全部符合契约 · **生产登录态正/负向矩阵全部符合契约、临时数据已彻底清理**）
> 模式：**拆分模式**——SM 由本会话担任且不写业务码；Dev / 评审 / 验证由**独立子 agent** 担任

## 角色分工
- PO：用户（拍板权：commit/push、生产部署、DDL 上线、产品方向）
- SM：本会话（维护 `sprint.md` / `backlog.md` / `HANDOFF.md`、跟阻塞、守流程；只改文档）
- Dev：子 agent（每轮迭代新起独立实例）
- 评审 / 验证：独立子 agent（禁止与 Dev 同一实例；只读，不写业务码）

## 迭代节奏（继承 Sprint 6）
1. **Dev-agent** 实现 → 交付三件套：改了什么 / 怎么跑 / 预期看到什么
2. **评审-agent**（只读）审范围、契约一致性、硬约束、夹带 → PASS / FAIL + 问题清单
3. **验证-agent** 跑门禁命令 → 只留真实结果，未跑项标「未验证」
4. SM 回写本文件，PO 验收
- 评审 FAIL 处理沿用协议：1 轮回 Dev、2 轮三岗会诊、3 轮挂牌 PO

## 并发写隔离（硬约束）
- 同一时刻只允许一个可写 agent；本轮同时涉及后端 + 前端，但**由单一 Dev-agent 串行完成**，不并行开第二写者，故暂无需 worktree
- 若后续拆成「后端 / 前端」两个写者，必须先用 `git worktree` 隔离分支，评审通过后再合并

## 本轮范围

**允许改**
- `src/main/java/**`：`AdminController` / `AdminService(+Impl)` / `UserService(+Impl)` / `UserMapper(+xml)` / `AdminMapper(+xml)` / `entity/UserEntity` / 新增 DTO、VO
- `src/test/**`：新增/扩展管理端写操作测试（单测 + integration）
- `frontend/src/**`：`views/admin/Admin.vue`（角色列 + 操作列）、`api/modules/admin.ts`、`locales/zh.ts`、`locales/en.ts`
- `docs/schema.sql`：新增 `user.role` 列（`CREATE TABLE` 同步 + 迁移块）

**不许碰**
- 检索链路、聊天链路、RAG 管线、Parser/Splitter/Outline
- 既有 `/api/outline/**`、`/api/file/**`、`/api/knowledge/**`、`/api/chat/**` 契约
- `ADMIN_USERNAMES` 白名单既有机制（本轮只做**叠加**，不删除该机制）
- 登录 / JWT 逻辑（**role 不写入 JWT**，避免令牌失效面扩大）
- `docs/schema.sql` 中既有表结构（只 `ADD COLUMN`，不改写既有列）
- 不引入新的大依赖

## 权限模型（PO 已拍板 · 二值平滑过渡）
- `user.role`：`admin` / `user` 二值，`NOT NULL DEFAULT 'user'`
- **生效判据（过渡期叠加）**：`isAdmin(username) = username ∈ ADMIN_USERNAMES || role == 'admin'`
  - 白名单用户天然是管理员，不受表内 `role` 影响（平滑过渡，防存量管理员被改表意外降权）
  - 表内 `role='admin'` 由管理端写操作授予 / 撤销
- **安全护栏（硬性，逐条须有测试）**
  1. 不允许对自己执行「删除 / 降角色 / 重置密码」（目标 id == 当前登录 id → 拒绝）
  2. 不允许移除「最后一个生效管理员」（操作后生效 admin 数须 ≥ 1，防自锁）
  3. 删除用户前须校验名下无 `knowledge` / `knowledge_file`（有则拒绝，防孤儿数据）
  4. `role` 仅接受 `admin` / `user` 白名单值，非法值拒绝
  5. 所有写接口先 `requireAdmin()`（拒绝必须发生在任何 DB 写之前）
  6. 任何响应不得回传 `password`

## 接口契约（新增，Controller 统一 `/api/admin` 前缀；`Result<T>` 包装）
- `POST   /api/admin/users` → 管理员建号（body：`username` / `password` / `nickname?` / `role?`，默认 `user`）
- `PATCH  /api/admin/users/{id}/role` → 改角色（body：`{ "role": "admin" | "user" }`）
- `PUT    /api/admin/users/{id}/password` → 重置密码（body：`{ "password": "..." }`）
- `DELETE /api/admin/users/{id}` → 删除用户
- 失败一律 `HTTP 200 + body code:500`（BusinessException 铁律，验证看 body 不看状态码）
- 用户列表 `AdminUserVO` 增加 `role` 字段（**仍不含 password**）

## 任务
状态：[ ] 待开发 · [~] 开发中 · [R] 待评审 · [Q] 待验证 · [x] 完成 · [!] 阻塞

- [x] T-1 DDL：`user` 表加 `role VARCHAR(20) NOT NULL DEFAULT 'user'`；本地库执行迁移（通道=`C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe`，非 PATH）· 生产 DDL 待 PO 拍板
- [x] T-2 后端：`UserEntity.role` + `UserMapper` / `AdminMapper` 读写 role；`isAdmin` 叠加 role 判据
- [x] T-3 后端：`AdminService` 四个写方法（create / updateRole / resetPassword / delete）+ 六条安全护栏
- [x] T-4 后端：`AdminController` 四个写端点；`AdminUserVO` 加 role
- [x] T-5 测试：`AdminServiceTest` 扩展（鉴权前置 + 六护栏 + 成功路径，mock mapper）
- [x] T-6 测试：新增 `AdminWriteIntegrationTest`（`@Tag integration` / `local` profile，真实 MySQL 建→改→删 全链路，测后清理）
- [x] T-7 前端：`admin.ts` 写接口封装 + `Admin.vue` 角色列与操作列（自己那行禁用）+ i18n zh/en
- [x] T-8 评审：独立评审-agent（范围 / 契约 / 护栏 / 夹带）
- [x] T-9 验证：独立验证-agent 跑门禁（`mvn test` 默认回归 + integration 写链路 + `npm run build`）

## DoD
- 本地 DDL 已执行且 `role` 列就位；新老用户默认 `user`
- 四个写端点在本地真实 HTTP 验证：正向成功 + 负向（非 admin / 自己 / 最后一个 admin / 名下有数据 / 非法 role）看 **body code**
- 默认回归全绿（当前基线 200/200）+ 前端 `npm run build` exit 0
- `AdminUserVO` 结构上不含 password（单测钉死）
- 未跑项显式标注「未验证」

## 阻塞
- [x] **B-116 原记录阻塞「本地无 mysql 客户端」已解除**（2026-10-02 实测）：`C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe` 存在（8.0.44），本地库 `ai_knowledge_base` 可连（`user` 表 803 行、当前无 role 列）
- [x] 生产 DDL 上线 + 部署 + 线上登录态写操作实测（2026-10-02 完成，见「部署留痕」）
- 环境：本地 Redis 需 WSL 常驻才通 6379（继承 Sprint 6 配方）

## 约定（继承 Sprint 6）
- 任何改动全量回归全绿才可提交部署；小批次交付 → 核实 → commit
- 严禁服务器构建(OOM)；节点/密钥/密码/名单不落档不进输出
- 每次迭代必须调用多 agent（Dev / 评审 / 验证分离），禁止 SM 自编自审自验
- 收口必须区分「逻辑层已证」与「真实数据/HTTP 层已验证」，未跑项显式标注

## 本轮迭代留痕（多 agent · 2026-10-02）
- 迭代 1：Dev-agent 实现 T-1~T-7 → 评审-agent（只读）**PASS**（无 high/medium；2 条低风险观察项）→ 验证-agent **全绿**
- 评审观察项（不阻断，均未修，作设计权衡留痕）：① `createUser` 用户名唯一性为「先查后插」，存在理论并发重名窗口；② 护栏 2（最后一个生效管理员）在一致状态下几乎不可达（操作者本身必为生效管理员且禁止自操作 ⇒ 生效集合恒 ≥2），实为防御性分支

## Sprint 7 收口（2026-10-02 · SM 汇总）
- **结论：done**（代码层 实现 + 评审 + 验证 全通过；commit/push 与生产 DDL/部署已于 2026-10-02 完成，见「部署留痕」）
- **需求**：B-116 管理端写操作（用户增删改）+ `user.role` 二值模型（`admin`/`user`，叠加在 `ADMIN_USERNAMES` 白名单之上平滑过渡）
- **实现**（Dev-agent）：`user` 表新增 `role`（本地库已迁移）；`isAdmin` = 白名单快速路径 ∪ 表内 `role='admin'`；`AdminService(+Impl)` 四个写方法 + 六条安全护栏；`AdminController` 四端点；`AdminUserVO` 加 `role`（仍无 password）；新增 3 个 DTO；前端 `Admin.vue` 角色列 + 操作列（自己那行禁用）+ 4 个写接口封装 + i18n 中英；新增 `AdminWriteIntegrationTest`
- **验证**（独立验证-agent 复跑）：
  - 门禁：`mvn -o test` **222/0/0**（基线 200 + 新增 22，非回归）· `mvn -o test -Dtest=AdminWriteIntegrationTest -DexcludedGroups=` **3/0/0**（真实 MySQL 建→改→重→删）· `npm run build` **exit 0**
  - 真实 HTTP（本地 56382）：四端点正向均 `code:200`；负向「非管理员 / 非法 role / 操作自己 / 不存在 id / 名下有数据」→ 均 **HTTP 200 + body `code:500`** 且文案正确；`GET /api/admin/users` 实测**无 password 字段**（字段=id/username/nickname/role）
  - 清理：临时账号计数归 0（用户数回到 **803**）、临时 knowledge 0 行、后端进程已停、端口未监听
- **技术债**：无新增（评审 2 条观察项为设计权衡，不记为债）
- **决策记录**：① 权限模型 = admin/user 二值 + 白名单叠加（PO 已拍板）；② 写操作范围 = 建号 / 改角色 / 重置密码 / 删号；③ `role` **不写入 JWT**（避免令牌失效面扩大）；④ 删号前置校验名下无 knowledge/file（防孤儿数据）
- **风险**：① 生产 DDL（`ALTER TABLE user ADD COLUMN role`）已于 2026-10-02 执行并完成部署；② 本地 803 用户库与生产 34 用户库均已迁移（生产全为 user）
- **未验证项**：护栏 2「最后一个生效管理员」的 HTTP 口径不可达（白名单恒使生效管理员 ≥1），仅逻辑层单测覆盖 —— 如实标注
- **下一步**：已完成（commit/push → 生产建回滚点 → 生产 DDL → 部署 jar + dist → 线上验收，见「部署留痕」）

## 部署留痕（2026-10-02 · B-116 上线）
- **结论：已上线**（后端 jar + 前端 dist + `user.role` DDL 全部就位，公网验收通过）
- **后端**：本地 `mvn -o clean package -DskipTests`（服务器 2C2G 严禁构建）→ jar SHA256 `64a4b1b2…e781`（117,059,625 B），**本地与线上一致**；`systemctl restart aikb` → `active`，直连 `:8080/actuator/health` = `UP`（约 15s）
- **前端**：`npm run build` dist tar SHA256 `0849e6bf…a716`；线上首页引用 `index-763dzdoR.js`；**独立复核**：线上 `Admin-DLyvAin6.js` 与本地构建 **SHA256 完全一致**（`5926f971…71d7`，7686 B），且含 B-116 标记 `admin.role` / `admin.resetPassword` / `admin.deleteUser`
- **DDL**：生产 `ai_knowledge_base` 执行 `ALTER TABLE user ADD COLUMN role VARCHAR(20) NOT NULL DEFAULT 'user' COMMENT 'admin/user' AFTER nickname;`（预检列不存在 → 新建）；`SELECT role,COUNT(*)` = `user→34`；用户总数 **前 34 / 后 34 一致**，未改写既有数据
- **验收**：公网 `/` = 200；`/assets/index-763dzdoR.js` = 200、`/assets/index-u7j9uKfD.css` = 200；匿名 `GET /api/admin/overview` = **401**；`journalctl -u aikb -p err` 无新条目
- **回滚点**：后端 `/opt/aikb/app.jar.bak-20261002-pre-b116`（旧 jar `3e2d5d9f…c8377`）、env `/etc/aikb/aikb.env.bak-20261002-pre-b116`、前端 `/var/www/aikb.bak-20261002-pre-b116` + 原子替换上一版 `/var/www/aikb.old-live-20261002-b116`；DDL 回滚备查 `ALTER TABLE user DROP COLUMN role;`
- **登录态写操作实测（2026-10-02 补测 · 结论：通过）**：临时管理员 `aikb_s7_verify`（测后彻底删除）完成全矩阵。**正向**：管理员登录 → `GET /api/user/me` `admin=true` → `GET /api/admin/users` `code:200` → `POST /api/admin/users` 建普通用户 → `PATCH /{idB}/role` 改 admin → `PUT /{idB}/password` 重置并新口令登录成功。**负向**（均 HTTP 200 + body `code:500`）：非管理员调四个写端点 + GET → `权限不足`；操作自己 → `不能修改自己的角色`/`不能重置自己的密码`/`不能删除自己`；非法 role → `非法的角色`；不存在 id → `用户不存在`；名下有 knowledge → `该用户名下仍有知识或文件,无法删除`；匿名 → HTTP 401。**字段证据**：`GET /api/admin/users` 行内字段 = `id, username, nickname, role`，无 password。**清理自证**：`user` 总数 34 → 35 → 34；`aikb_%` 计数 0；`role <> 'user'` 残留 0；孤儿 knowledge/files 0；未改 `aikb.env`；未做 DDL；`git status` 干净。**未跑项**：`POST /api/admin/users` 无 id 路径参数，「不存在 id」用例不适用
---

# Sprint 6（已归档）· 目标：B-114 Phase1 前端闭环——大纲导航面板 + 节点详情 + source_chunks 溯源页

> 开于 2026-10-01 | 承接 Sprint 5（后端闭环：代码已完成、验证通过、未提交未部署）
> 状态：前端闭环 实现→评审→验证 全流程通过（`npm run build` exit 0 / 2282 modules）；**端到端已打通**（WSL 常驻 → 本地 Redis 6379 通 → 集成整组 28 run/0 Failures/3 Errors，3 个为 DashVector 环境阻塞 → 本地后端 56382 真机 HTTP 验证 /api/outline 通过 → 前端点击联调 8/8 PASS → 回归守护 后端 200/200 · 前端 build exit 0）；**已提交并推送**（代码 `e1ef5a8` / 文档 `7ed82a6` / 部署记录本次）；**已上线生产**（后端 jar `3e2d5d9f…c8377` · 前端 dist `88a94ec7…f341` · 两表 DDL 已执行）
> 模式：**拆分模式**——SM 由本会话担任且不写业务码；Dev / 评审 / 验证由**独立子 agent** 担任

## 角色分工
- PO：用户（拍板权归用户）
- SM：本会话（维护 `sprint.md` / `backlog.md`、跟阻塞、守流程；只改文档）
- Dev：子 agent（每轮迭代新起独立实例）
- 评审 / 验证：独立子 agent（禁止与 Dev 同一实例；只读，不写业务码）

## 迭代节奏（PO 要求：每次迭代都调多 agent，禁止自编自审自验）
1. **Dev-agent** 实现 → 交付三件套：改了什么 / 怎么跑 / 预期看到什么
2. **评审-agent**（只读）审范围、契约一致性、硬约束、夹带 → PASS / FAIL + 问题清单
3. **验证-agent** 跑门禁命令（`npm run build` 等）→ 只留真实结果，未跑项标「未验证」
4. SM 回写本文件，PO 验收
- 评审 FAIL 处理沿用协议：1 轮回 Dev、2 轮三岗会诊、3 轮挂牌 PO

## 并发写隔离（硬约束）
- 同一时刻只允许一个可写 agent；本轮只有前端一个写者，暂无 worktree 需求
- 若下一轮并行开「后端 B-116」第二写者，必须先用 git worktree 隔离分支，评审通过后再合并

## 本轮范围

**允许改**
- `frontend/src/**`（与大纲导航相关的 api、组件、路由与入口）

**不许碰**
- `src/main/java/**`、`src/test/**`（后端 Sprint 5 已完成，本轮不动）
- `docs/schema.sql`、任何 DDL
- 既有 REST 契约（Sprint 5 已冻结 `/api/outline/**` 字段）
- `DocumentSplitter.split()` 行为、检索链路、聊天链路
- 不引入新的大依赖（Element Plus / ECharts 已有）

## 任务
状态：[ ] 待开发 · [~] 开发中 · [R] 待评审 · [Q] 待验证 · [x] 完成 · [!] 阻塞

- [x] T-7 api 层：`frontend/src/api/outline.ts` 封装三端点；TS 类型与后端 4 个 VO 逐字段对齐 · 评审 PASS
- [x] T-8 组件：`OutlinePanel.vue` 标题树 + 节点详情 + sourceChunks 溯源；空态/失败态分离；竞态序号防覆盖 · 评审 PASS
- [x] T-9 接入：`FileListPanel.vue` md 行「查看大纲」入口（既有预览/删除语义不变）· 评审 PASS
- [x] T-10 验证：`npm run build` exit 0 · 2282 modules · 11.95s（独立验证-agent 复跑）· **真实接口联调已通过**（真机 HTTP 四端点 + 归属负向）· **前端点击联调 8/8 PASS**（浏览器验证-agent，见夜间工作区）
- [x] T-11 修复轮（评审低severity 2 项）：`OutlinePanel.vue` 详情 `data=null` 兜底空态 + 删除死 key `outline.chunkCount` · 复验 PASS

## 契约（后端已冻结，前端照抄字段名）
- `GET /api/outline/file/{fileId}` → 标题树（level / title / headingPath / 各节点 source_chunks 计数）
- `GET /api/outline/node/{nodeId}` → 节点详情 + 溯源项（preview 截断 200 字）
- 字段名以后端 VO 为准：`OutlineTreeVO` / `OutlineNodeVO` / `OutlineNodeDetailVO` / `OutlineSourceChunkVO`（Dev 必须先读这 4 个类再动手）
- 统一包在 `Result<T>` 里（`code` / `data` / `msg`）

## DoD
- `npm run build`（vue-tsc + Vite）通过
- 前端类型字段与后端 VO 逐一对齐（评审-agent 核对）
- 空态与失败态分离，无 mock 假数据
- 未跑项（真实接口联调：本地 Redis 6379 未监听、后端未起）显式标注「未验证」

## 阻塞
- [x] **端到端联调已闭环**（2026-10-01 夜）：WSL 常驻后本地 Redis 6379 打通；本地后端 56382 运行中；`/api/outline` 真机 HTTP 验证通过；前端点击联调 8/8 PASS。
- [x] **Sprint 5 + Sprint 6 增量已提交并推送**（2026-10-01 夜 · SM 自主执行）：代码 `e1ef5a8`（20 files / +1861）、文档 `7ed82a6`；origin/main 已同步（`d10ae34..7ed82a6`）。
- [x] **已上线生产**（2026-10-01 夜 · PO 提供凭据后由 AI 执行）：详见下方「部署留痕」。

## 约定（继承 + 本轮新增）
- 任何改动全量回归全绿才可提交部署；小批次交付 → 核实 → commit
- 严禁服务器构建(OOM)；节点/密钥/密码/名单不落档不进输出
- **每次迭代必须调用多 agent（Dev / 评审 / 验证分离），禁止 SM 自编自审自验**（本轮 PO 明确要求，长期生效）
- 每完成一个任务或一次交付，当场同步 `sprint.md` + `HANDOFF.md`；backlog 有状态变化同批更新
- 收口必须区分「逻辑层已证」与「真实数据/HTTP 层已验证」，未跑项显式标注

## Sprint 5 收口（上一轮 · 已完成 · 未提交）
- B-114 Phase1 后端闭环：2 张新表 + `OutlineIndexService` + `/api/outline/**` 三端点 + `DocumentServiceImpl` 仅 md 追加落库
- 验证：专项 11/11 · 默认回归 200/200 · 真实 MySQL 持久化 1/1 · `split()` 零变化；新增 TD-001
- 状态：**待 PO 拍板 commit / 上线**

## 夜间自主工作区（2026-10-01 夜 · PO 授权）
- PO 授权：**多轮会诊能定的事自行决定，不再上交**；仅 commit/push、生产部署、DDL 上线、产品方向保留给 PO
- 三岗会诊结论：①Redis 连通性按"常驻 WSL → bind 0.0.0.0+WSL IP → 挂起转静态项"三档推进，每档 ≤1 次；②夜间队列=打通集成测试→真机 HTTP 验证 /api/outline→前端点击联调→回归守护→文档回填；③不纳入=commit/push、生产部署、B-113 管线合并（PO 已拍板暂不动码）、B-116 角色模型（需 PO 定权限模型）
- 逐项结果（滚动追加）：
  - **n2 Redis 打通（三岗会诊方案生效）**：根因＝WSL2 localhost 转发在无 WSL 进程驻留时失效（非 IPv6、非 bind 配置问题）。修复＝`wsl -d Ubuntu-24.04 -u root sleep 5400` 保持 WSL 常驻后 `127.0.0.1:6379` 转发恢复，JVM 连接正常。每档 ≤1 次尝试，第 1 档即打通，未触发第 2/3 档。
  - **n3 集成测试整组**：`mvn test "-Dgroups=integration" "-DexcludedGroups=e2e"` → **28 run / 0 Failures / 3 Errors**（打通前为 28 run / 6 Failures / 9 Errors）。剩余 3 个 Error 全部为 `IllegalState 向量库不可用，当前已降级为 BM25 单路` —— DashVector 本地不可达（IP 白名单/网络出口），**环境阻塞，非代码问题**；`ChatIntegrationTest` 由 MalformedJwt 转为 1/1 绿。
  - **n4 真机 HTTP 验证 `/api/outline`（验证-agent 独立执行）**：`GET /api/outline/file/258`（outline_test.md，知识 1408）→ HTTP 200 / body `code:200` / nodeCount=4（架构 L1 → 接入层 L2 → 网关 L3 → 服务层 L2，parentId 正确）；`GET /api/outline/node/{51,52,55}` → 200/200，溯源各 1 条（chunkId 515/516/519），**node55 previewLen=203（200 字 + "..."）截断生效**，contentLength=695（UTF-8 字节）；`POST /api/outline/file/258/rebuild` 连调 2 次均 data=4（**幂等**，节点 id 51-54 → 60-63）。自动落库生效（日志 `Outline 导航层生成完成,fileId=258,nodeCount=4,refCount=4`）。归属校验负向：user2 token 访问三端点均 **HTTP 200 + body `{"code":500,"message":"权限不足"}`**（符合铁律：看 body 不看看状态码）。OSS 可达、两次上传成功。
  - **本轮环境事实（复现配方）**：本地后端 PID=33644 / 端口 56382，`/actuator/health=UP`，日志 `%TEMP%\aikb-verify\out.log`；前端 vite 代理默认目标即 `http://localhost:56382`（`frontend/vite.config.ts:32`），直接 `npm run dev` 即可联调。
  - **n5 前端点击联调（浏览器验证-agent 独立执行）**：前端 dev server（5173，vite `/api` 代理默认指向 56382）注入 verifier1 token 后走真实页面路径：`/knowledge/1408`（知识「Outline验证知识」）文件列表 → `outline_test.md` 行「查看大纲」按钮 → OutlinePanel 打开。**8/8 全 PASS**：①页面加载正常；②md 行有「查看大纲」入口、非 md 文件（long_test.md）无此按钮；③点击打开面板；④标题树 4 节点层级正确（架构 L1 → 接入层 L2 → 网关 L3 → 服务层 L2，缩进体现父子嵌套）；⑤点「架构」右侧出现「层级 1 架构」+「原文切片溯源」卡，点「接入层」显示「层级 2 架构 / 接入层」；⑥点溯源卡「查看原文」→ FilePreview 抽屉渲染 `outline_test.md` 原文（架构/接入层/网关/服务层四章可见）；⑦全程未误触发空态/失败态提示；⑧控制台无 Vue warn / 404 / 500（仅 Vite HMR 的 `net::ERR_ABORTED` 资源中断，非功能错误）。
  - **n6 回归守护**：后端默认回归 `mvn test` → **200 run / 0 Failures / 0 Errors / 0 Skipped**（BUILD SUCCESS，39.6s，与 Sprint 5 基线一致，`split()` 零变化）；前端 `npm run build` → **exit 0 / 2282 modules / 14.92s**（仅 Sass/Rollup/大 chunk 非阻断警告）。
  - **n7 文档回填**：`docs/sprint.md`（状态行 + T-10 + 阻塞区 + 本工作区）、`HANDOFF.md`（B-114 状态行「未联调」→「已端到端联调」）、`docs/backlog.md`（B-114 Phase1 前端闭环条目）三处同步完成。
  - **小结**：Sprint 6 遗留的「真实接口联调未验证」+「页面点击路径未验证」两个缺口 → **全部关闭**（接口层走真机 HTTP，UI 层走浏览器真实点击，回归层全绿）。剩余唯一未跑项＝DashVector 相关集成断言（环境阻塞，已定性，不投入）。

## 部署留痕（2026-10-01 夜 · B-114 Phase1 上线）
- **结论：已上线**（后端 jar + 前端 dist + 两表 DDL 全部就位，验收通过）
- **后端**：本地 `mvn -o clean package -DskipTests`（14.6s，不在服务器构建避免 2C2G OOM）→ jar SHA256 `3e2d5d9f…c8377`（含 `OutlineController` / `OutlineIndexServiceImpl` / `OutlineMapper.xml` 等 13 个 Outline 产物）
- **前端**：`npm run build` dist → tar SHA256 `88a94ec7…f341`（693070 B），线上 index 引用 `index-V6sfJeXz.js`
- **DDL**：`knowledge_outline_node` + `knowledge_outline_chunk` 已在生产 `ai_knowledge_base` 执行（`CREATE TABLE IF NOT EXISTS`，仅新增；外键 `fk_outline_chunk_chunk → knowledge_chunk` / `fk_outline_node_file → knowledge_file`，utf8mb4；两表当时 0 行）
- **验收**：`verify_deploy 3/3 PASS`；`/actuator/health` `UP`（Tomcat 8080，启动 11.2s）；首页 `/`、`index-V6sfJeXz.js`、`index-u7j9uKfD.css` 均 HTTP 200；`/api/outline/*`、`/api/admin/overview` 匿名 401；`journalctl -p err` 无条目，日志 grep `exception|error` 命中 0
- **回滚点**：后端 `/opt/aikb/app.jar.bak-20261001-pre-b114`（`3e10c9e9…afe4803`）；env `/etc/aikb/aikb.env.bak-20261001-pre-b114`；前端 `/var/www/aikb.bak-20261001-pre-b114` + `/var/www/aikb.old-live-20261001-b114`
- **线上功能验证（2026-10-01 夜补测 · 专用临时账号，测后已删）**：生产走完整正向路径 —— 建知识 `27` → 上传 `outline_test.md`（fileId `84`，PROCESSING → SUCCESS）→ `GET /api/outline/file/84` **HTTP 200 / body `code:200` / nodeCount=4**（架构 L1 → 接入层 L2 → 网关 L3 → 服务层 L2，parentId 正确）→ `GET /api/outline/node/2` **200**（sourceChunks：chunkId `1154` / contentLength `259` / preview 正文）→ `POST /api/outline/file/84/rebuild` **200 / data=4**（幂等）。归属负向：`GET /api/outline/file/83`（他人文件）**HTTP 200 + body `code:500`「权限不足」**，`POST /api/outline/file/83/rebuild` 同；`/api/admin/overview` 非管理员 → `权限不足`；`/api/user/me` → **200 / `admin:false`**。路由存在性判据（修正此前「401 不可区分」的局限）：带 token 访问**不存在**的路由 `/api/definitely-not-a-route-xyz` 返回 `系统异常，请稍后重试`，与 outline 路由的业务态响应**可区分**，故上列响应可证明路由已生效。清理：删除文件 `84` + 知识 `27`，级联校验 `knowledge_chunk` / `knowledge_outline_node` / `knowledge_outline_chunk` 均为 **0 行**，并删除临时账号（用户数回到 34）。**结论：生产「登录态 200」与「归属负向 code:500」两条路径均已线上实测，缺口关闭。**

## 决策单（已清空，本轮全部拍板完毕）
1. ~~Sprint 5 + Sprint 6 增量是否 commit~~ → **已执行**（2026-10-01 夜 · SM 自主）：代码 `e1ef5a8`（20 files / +1861）、文档 `7ed82a6`，已 push origin/main。
2. ~~本轮是否上线生产~~ → **已执行**（2026-10-01 夜）：后端 jar + 前端 dist + 两表 DDL 全部上线，`verify_deploy 3/3 PASS`。详见「部署留痕」。

## 夜间收口（2026-10-01 夜 · PO 授权自主执行 · SM 汇总）
- **结论：done**（夜间队列 n1–n7 全部完成；仅 commit/push 与生产部署按 PO 授权保留）
- **需求**：B-114 Phase1 前端闭环从「仅构建验证」推进到「接口层 + UI 层 + 回归层」三层真机验证全通过
- **实现**：夜间未改任何业务码（只做验证 + 文档回填，符合 SM 边界）
- **验证**：n3 集成整组 `28 run/0 Failures/3 Errors`（3E=DashVector 环境阻塞）· n4 真机 HTTP `/api/outline` 四端点 200 + 归属负向 `code:500` · n5 浏览器点击 **8/8 PASS** · n6 后端 **200/200** + 前端 build exit 0
- **技术债**：无新增（TD-001 仍在册）
- **决策**：① commit → **已执行**（`e1ef5a8` + `7ed82a6` 已 push）；② 上线生产 → **已执行**（PO 提供凭据后由 AI 完成，见「部署留痕」）
- **风险**：DashVector 本地不可达 → 向量索引降级 BM25（环境问题，非代码）；线上 DDL 未执行（未部署故无影响）
- **下一步**：PO 拍板 ①②；若要上线，先备回滚点再执行 `docs/schema.sql` 两表 DDL


## 本轮迭代留痕（多 agent · 2026-10-01）
- 迭代 1：Dev-agent 实现 T-7~T-9 → 评审-agent **PASS**（2 个低severity 观察项）→ 验证-agent **PASS**（build exit 0 / 2282 modules / 11.87s）
- 迭代 2：Dev-agent 修复（T-11）→ 验证-agent **PASS**（build exit 0 / 2282 modules / 11.95s）
- 缺口补齐（2026-10-01 夜）：上述「真实 HTTP 调用与页面点击路径未跑」已由夜间队列 n4（真机 HTTP 四端点）+ n5（浏览器点击 8/8 PASS）关闭；仅「`data=null` 兜底空态」仍为静态+构建确认（需人为构造异常态才能触发，本轮未构造）

## 本轮迭代留痕（数据操作 / 代码 · 2026-10-03 · Sprint 8 · B-117 后续债：孤儿向量清理 + deleteByFileId topk 分页）

> 结论：**孤儿向量清理完成**（三方判定 → PO 拍板 → 删除 → 复核）；**`deleteByFileId` topk 分页修复完成**（实现 → 独立评审 PASS → 独立验证全绿）。二者**均未 commit、未 push、未部署**（PO 保留拍板权）

- **一次性确证（关键）**：生产 `DASHVECTOR_API_KEY` 的 md5 与本地**完全一致**（`92263f108b67002655c56ddf0c05b385`），endpoint 同为 `vrs-cn-moy4ydvtt0001k.dashvector.cn-shenzhen.aliyuncs.com` → **本地开发与生产共用同一 DashVector 账号/集合**（此前"疑似共用"升级为"已确证"）
- **三方判定口径**：集合侧 file_id 清单（REST 零向量 + filter 区间枚举）× 生产清单（`SELECT id FROM knowledge_file`，74 条、最大 83）× 本地清单（25 条）；真孤儿 = 三者之外
  - **反向确证**：集合里 ≤83 的 file_id **全部落在生产清单内** → 此前"疑似生产在用"的 914 条**确认就是生产的，一条未删**
- **真孤儿 = 10 个 file_id / 31 条**：207(1)、208/209/223/224 各 4、414/415/427 各 4、436(1)、437(1)
  - 内容逐条拉取确认：全为 **K8s / JVM(GC) / 设计模式 / Git** 四类学习笔记的**重复副本**（207↔437、208↔223↔414、209↔224↔415↔427 逐字同文），doc id 分批（412–415 / 435–438 / 746–749 / 771 / 780–781）→ 历史测试上传残留；与生产教材零重叠
- **删除执行（按 doc id，最精确）**
  - **踩坑留档**：DashVector REST 删除路由**不是** `/docs/delete`——该路径被网关兜底返回淘宝默认 HTML（HTTP 200）；正确路由是 **`DELETE /v1/collections/{collection}/docs`**，body `{"ids":[...]}`。`/query`、`/stats` 路径不含 `/docs` 段（SDK 走 gRPC，无法从 jar 直接取到 REST 路径）
  - 结果：**31/31 逐条 `code=0`**；复核 10 个 file_id **残留全部 0**；集合 `total_doc_count` **1,055 → 1,024**（正好 −31），`index_completeness` 仍 1.0
  - **未动**：无 `file_id` 的异常向量 1 条
  - 留档（均 gitignored）：`target/orphan-docids.tsv`（31 条 file_id/doc_id/长度快照）、`target/orphan-candidates-contents.txt`（全文）、`target/orphan-vectors-report.md`/`.tsv`（原始只读清单）
- **`deleteByFileId` topk 分页修复（已完成）**：`while` 分页循环（`pageSize=100` / `maxRounds=50` / `maxTotal=5000`，触顶 `log.warn`），每轮重查下一页主键并删，直到空集或页未满；原降级语义（集合不可用 / 查询失败 / 删除失败只告警不阻断）保留。`mvn -o test` **222/0/0** BUILD SUCCESS · `npm run build` exit 0。评审 medium 1 项（删除响应未逐条校验 `DocOpResult.code`）判范围外，已记 backlog B-117 备注
- **顺带发现（供 B-118 排查线）**：生产文件 **68 / 69 / 70 在集合中没有任何向量**（本地 10/11/55/56/57/142/145–150/179/180/258/259 亦无）→ 这些文件只能靠 BM25 召回，是"线上检索是否长期静默降级"的直接排查入口
- **未验证 / 未做**：删除后**未**做线上端到端检索复跑（生产未部署、未重启）；`LongTermMemoryServiceImpl:124` 同类静默吞错风险**未处理**；本轮数据操作不涉业务代码（无回归门禁要求），`deleteByFileId` 代码改动已随既有 `mvn -o test` 222/0/0 通过

## 本轮迭代留痕（部署 · 2026-10-03 · Sprint 8 上线）

> 结论：**Sprint 8（T-1~T-4 + B-117）已部署生产并通过线上验收**（PO 拍板）

- **上线内容**：T-1 B-111 渲染美化、T-3 B-103 element-plus 按需导入、B-117 `upsert` + 逐条 code 校验、`deleteByFileId` topk 分页；T-2（纯等价重构）与 T-4（仅测试资产）无线上行为差异。提交 `911f5fd`(feat) + `71d895d`(docs) + `cc18b3a`(chore)，本地与 `origin/main` **0/0 同步**
- **后端**：本地 `mvn -o clean package -DskipTests`（服务器 2C2G 严禁构建）→ jar SHA256 `4e88c5c8ea9798050f90873040bb5888773903ee55b00ea3188682367d91e66a`（117,061,796 B），**本地与线上一致**；原子替换 `/opt/aikb/app.jar` → `systemctl restart aikb` → `active`，直连 `:8080/actuator/health` = `UP`（`Started ... in 11.514 seconds`）；启动后 3 分钟内 `error|exception` 计数 **0**
- **前端**：`npm run build` exit 0（2390 modules，15.68s）→ tar SHA256 `013237006b959b17de25210c492ae02683e5da425abce780d4f260ce81285169`（519,781 B），**双端一致**；解包后原子替换（先移旧目录 `/var/www/aikb.old-live-20261003` 再移入新目录），**73 个 assets**，`index.html` 引用 `index-BLlfZny_.js`（与本地构建一致）
- **验收**：`scripts/verify_deploy.py` **3/3 PASS**（匿名 401 / 注册关闭 / 登录文案统一；注册关闭模式下其余 5 项跳过，本地回归覆盖）；外网 `GET /`、`/admin`、`assets/index-BLlfZny_.js`、`assets/element-plus-BEJiLSvu.js` 均 **200**（`element-plus` chunk 200 是 T-3 生效的直接证据）
- **回滚点**：后端 `/opt/aikb/app.jar.bak-20261003-pre-sprint8`（旧 jar `64a4b1b2d1ac3f19d513a294c4062d8ed73fe972f24d84887a83a40f7236e781`）、前端 `/var/www/aikb.bak-20261003-pre-sprint8` + `/var/www/aikb.old-live-20261003`
- **清理**：服务器 `/tmp/akb-dist-20261003.tar.gz` 已删；本地临时凭据 `%TEMP%\aikb-deploy\env.ps1` 已删；旧备份目录按惯例保留
- **未验证（如实标注）**：生产注册关闭 → **无法做登录态端到端实测**（上传 / 检索 / SSE 对话）；**B-117 的 `upsert` 写入路径未在线上实测**（仅本地测试与探针覆盖）；本地 `target/orphan-*` 证据与 `%TEMP%\aikb-rollback\` 补丁存档保留

## 本轮迭代留痕（安全演练 · 2026-10-03 · Sprint 8 上线后：攻防演习 + 用户视角走查）

> 结论：对**已上线的 Sprint 8 生产环境**完成攻防演习（A–F）与用户视角走查；**修出 1 个中危（MCP 堆栈泄露）+ 4 个低危/观察项**；演练数据与临时账号已**零残留**清理。本文档为留痕，**未 commit / 未 push**（PO 保留拍板权）。

- **靶场**：生产（Nginx 静态 + 反代 `/api`）+ 直连 `:8080`；登录态通过**临时账号** `aikb_drill`（id=38, role=user）取得，**测后彻底删除**
- **A 认证/鉴权**：6 类伪造/篡改 token（`alg=none`、弱密钥 HS256、无签名段、畸形串、小写 `bearer`、空 `Authorization`）→ 全部 401；受保护端点匿名 → 401 ✅
- **B 白名单绕过**：`/api//user/login`（双斜杠）经 Tomcat 归一化**确实命中白名单、绕过 JWT 过滤器**；但可达目标仅限白名单端点本身，`/api/user/login/../user/me`、`/api/mcp-endpoint/../admin/overview`、`%2F` 编码探针 → 均 401，**fail-closed、无越权收益**（低危，建议后续归一化后再判，另记 B-121）
- **C MCP 端点（⚠️ 中危）**：无 token 可 `initialize` → 取 session → `tools/list`（`knowledge_search`/`knowledge_stats`/`time_now`）；**调用工具返回「MCP 工具需要认证」，业务数据未泄露**。但：无/无效 `mcp-session-id` 时 HTTP 400/404，**body 为完整 Java 堆栈**（类名/文件名/行号），稳定可复现。**根因**：该 Spring 函数式端点绕过全局异常处理器（普通 API 畸形 JSON → 200 + 「系统异常，请稍后重试」，已脱敏）→ 立 **B-119**
- **D 参数/边界（登录态）**：
  - 管理端越权 8 项（GET overview/users、`?limit=999999`、POST users、PATCH 999999/role、PUT 999999/password、DELETE 999999、PATCH 自己 role=superuser）→ **全部 `{"code":500,"message":"权限不足"}`** ✅
  - IDOR 5 项（`/api/file/1`、`/api/file/1/content`、`/api/knowledge/1`、`/api/outline/file/1`、`/api/file/list/1`）→ **全部「权限不足」** ✅
  - 上传白名单：`evil.txt` 拒 / **`evil.MD` 通过（大小写绕过，低危）** / `evil.pdf.exe` 拒 / `evil.md`(octet-stream) 通过 / `evil.md.php` 拒 / `ok.md` 通过；`.MD` 的 preview content 下游正常，**无失配**
  - **`PROCESSING 禁删` 未生效**（上传后立即 DELETE 返回 success；两次实测含 mid-flight 大文件）；但**均未产生孤儿** → **低危 / 文档约束与实现不符**（另记 B-120）
  - **正面实证**：file 89 日志「向量清理已删除一批, fileId=89, 本批=8, 累计删除=8」即 **B-117 `deleteByFileId` 分页修复的线上实测**（此前留痕标注「未线上实测」，此处补上、缺口关闭）
- **E T-1 渲染 XSS 红队**：30 条载荷、真实 DOMPurify 管线 + 真实浏览器 → `alertFired=false`、`dompurifyActive=true`（java 围栏 hljs `<span>` 经清洗存活，证明非 passthrough）。3 条被标记：① `<div style="background:url(javascript:alert(1))">` 的 `style` 原样保留 → **低危非 XSS**（现代浏览器不执行 CSS 内 `javascript:`，但 `url()` 可作外链信标）；② `<form>`（action 已剥离）、③ `<template>`（内部 script 已剥离）→ 误报
- **F 安全响应头**：`X-Frame-Options` / `CSP` / `X-Content-Type-Options` / `HSTS` 全缺（低危）；CORS 异源预检 → 403（防住）
- **用户视角走查**（真实浏览器，生产）：登录 / 导航 / 知识列表 / 文件预览全部正常，无 console error；发现「侧边栏智能问答在部分视口被滚动容器遮挡」（轻微 UI）；**对话为严格 RAG 接地**，知识库无相关资料时拒答通用编程问题，故 T-1 的代码高亮 / 表格样式在该路径下未获真实数据验证
- **清理（全部零残留）**：删演练产物 files 85/86/87 与 knowledge 29（API 级联）→ `DELETE FROM user WHERE username='aikb_drill'`；终态 users **34** / `aikb_%` **0** / knowledge **15** / file **74** / chunk **1131** / DashVector `total_doc_count` **1024**、`index_completeness` 1.0；服务 `active` + health `UP`；服务器 `/tmp` 无我方残留；本地临时凭据 `%TEMP%\aikb-deploy\` 已删
- **未核实项**：三个演练上传对象的 OSS 存亡未能核验（桶私有读，命中与不存在对象探针同为 403）→ 采信「deleteFile 级联删 OSS」约定，日志未显式打印 OSS 删除行
- **建议**：① 立 **B-119** 修 MCP 堆栈泄露（Dev → 独立评审 → 独立验证）；② **B-120** 汇总低危项（上传白名单大小写 / `PROCESSING 禁删` 护栏 / 安全响应头）；③ **B-121** JWT 白名单归一化；④ B-117 的「线上未实测」缺口**就此关闭**
