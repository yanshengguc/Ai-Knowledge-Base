# 产品待办（Product Backlog）

<!--
- [x] [P2] 修复 `Review.vue` 同 token 换代/同 tick `clearToken(); setToken('A')`/同页 `localStorage` 变更/`beginAuthAttempt()` 导致空白详情、假性 `reviewEmpty` 或 `referenceLoading` 卡死及 `toggleExplanation()` 缺少 `validRecord`/`userId` 校验，以及 `ChapterSelfCheck.vue` 缺少 `onAuthChange`/`AuthContext`/`{ flush: 'sync' }`，并对齐 `verify-learning-self-check.cjs` 跨标签重开大纲步骤；新增第 21 套 SFC 单测 `test-learning-review-selfcheck-lifecycle.mjs`（11/11 全绿，独立复核二审 PASS），已完成本机 10 项静态产物验收。[验收记录](plans/20261129-review-selfcheck-auth-boundaries.md)
-->

<!--
- [x] [P2] 修复 `GraphPanel.vue` 刷新失败时报错空态与旧图谱叠显及隐藏态 `0×0` 初始化 ECharts、`highlight.ts` Unicode 大小写变长字符（`'İ'`）高亮偏移与 `useTextSelection.ts` 卸载未清理 `setTimeout` 三处缺陷；扩展 `test-graph-lifecycle.mjs`（33/35 → 35/35）与 `test-locate-lifecycle.mjs`（24/26 → 26/26），已完成本机 8 项验收与双端 `verify-graph-lifecycle.cjs`。[验收记录](plans/20261129-graph-highlight-selection-polish.md)
-->

<!--
- [x] [P2] 修复后端 12 处工具/适配器空输入、模型空响应 NPE 与误报步数上限、MCP/图谱空值兜底、控制器字面 JSON `null` DTO NPE 及知识正文超 MySQL `TEXT`（65,535 字节）边界；新增 `ToolLlmMcpAndControllerGuardTest` 扩展离线 Java 白名单至 77 类 / 704 用例全绿。[验收记录](plans/20261129-tool-llm-mcp-controller-guards.md)
-->

<!--
- [x] [P2] 修复 `stores/user.ts` 同会话并发 `ensureProfile()` 提前返回误拒管理员、`router/index.ts` `requiresAdmin` 等待期间登出/换号未重检及 `Admin.vue` 懒加载分包 TOCTOU 越权挂载三处缺陷；扩展 `test-auth-session.mjs`（原像 57/61 → 61/61）与 `test-admin-lifecycle.mjs`（原像 30/32 → 32/32），已完成本机 8 项验收。[验收记录](plans/20261129-admin-guard-profile-races.md)
-->

<!--
- [x] [P1] 修复 `stores/chat.ts` 裸 `fetch` 端点忽略 HTTP 401 / `code: 401` 导致 `sending` 永久锁死并卡住 `Layout.vue` 退出登录，以及 SSE 读流 EOF 未刷新 `TextDecoder`/丢弃末尾未带 `\n\n` 事件两处缺陷；扩展 `test-chat-cancellation.mjs`（原像 12/18 → 18/18 全绿），已完成本机 10 项验收。[验收记录](plans/20261129-chat-401-and-sse-eof.md)
-->

<!--
- [x] [P2] 修复 `FileServiceImpl.uploadFile` 字段长度无界（孤儿 OSS 上传/500）及 `IOException`/`RejectedExecutionException` 永久卡死 `PROCESSING`、`GenerationServiceImpl` 部分 `Usage` 空值 NPE 与 `OutlineIndexServiceImpl.rebuild` 超长标题数据库 500；新增 `UploadGenerationAndOutlineGuardTest` 扩展离线 Java 白名单至 76 类 / 690 用例全绿。[验收记录](plans/20261129-upload-generation-outline-guards.md)
-->

<!--
- [x] [P1] 修复 `FileSearchServiceImpl` 未登录回退全局跨用户向量检索与空参数 NPE、`KnowledgeStatsTool` 空上下文与空统计 NPE、`UserServiceImpl.login` 大小写/首尾空格绕过防爆破锁定，以及 `KnowledgeServiceImpl` 4 个读/导出入口缺失 `UserContext` 拦截；新增 `ToolAuthLockoutAndReadGuardTest` 扩展离线 Java 白名单至 75 类 / 680 用例全绿。[验收记录](plans/20261129-tool-auth-lockout-read-guards.md)
-->

<!--
- [x] [P2] 修复 `Layout.vue` 跨标签换号或 `localStorage.clear()` 恢复同 token 后未重新调用 `userStore.ensureProfile()` 导致顶栏用户名退回“用户”、`userStore.id` 停留 `null` 与“管理端”入口不更新的缺陷，扩展 `test-auth-session.mjs`（原像 51/56 → 56/56）与双端 `verify-auth-session.cjs`，已完成本机 11 项验收。[验收记录](plans/20261127-layout-cross-tab-profile-sync.md)
-->

<!--
- [x] [P2] 修复 `Chat.vue` 在 `await chatStore.stop()` 期间快速连按 Enter 导致重复发送/相互取消与卸载遗留清空确认框，以及 `List.vue` 卸载遗留删除确认框缺陷（统一使用 `openConfirms`/`closeOwnedConfirm()` 防误伤无关弹窗），新增 `test-chat-view-lifecycle.mjs`（原像 2/6 → 6/6）并扩展 `test-knowledge-list-lifecycle.mjs`（原像 33/34 → 34/34），已完成本机 10 项验收。[验收记录](plans/20261127-chat-list-confirm-send-races.md)
-->

<!--
- [x] [P2] 修复 `UserServiceImpl.register` / `AdminServiceImpl.createUser` 超长字段与并发 `DuplicateKeyException` 500、`NoteDTO.source` / `createNote` 溢出 `file_type(255)` 500 及 `DurableMemoryService.delete` 非 ASCII/超长 ID 触发 MySQL `ascii_bin` 排序规则 500，新增 `BackendInputBoundaryAndConcurrencyTest` 扩展离线 Java 白名单至 74 类 / 669 用例全绿。[验收记录](plans/20261127-backend-input-collation-guards.md)
-->

<!--
- [x] [P1] 修复 `KnowledgeServiceImpl` / `FileServiceImpl` / `OutlineIndexServiceImpl` 6 处仅按 `username == author` 校验归属导致同名重注册账号被旧 JWT 越权读写改删的缺陷，补齐 `KnowledgeDetailVO.userId` 与旧缓存回源校验，新增 `OwnershipUserIdIsolationTest` 扩展离线 Java 白名单至 73 类 / 662 用例全绿。[验收记录](plans/20261127-ownership-userid-isolation.md)
-->

<!--
- [x] [P2] 修复 `LearningFeedback.vue` 在同会话 `ensureProfile()` 回填 `userStore.id`（`null -> record.userId`）时误清已渲染或丢弃在途反馈的竞态缺陷，扩展 `test-learning-feedback-reads.mjs`（原像 20/23 → 23/23 全绿），已完成本机 9 项验收。[验收记录](plans/20261124-learning-feedback-profile-race.md)
-->

<!--
- [x] [P2] 修复 `KnowledgeServiceImpl`（`loadFromDb`/`readCache`/`addKnowledge`/`deleteKnowledge`/`createNote`）与 `FileServiceImpl`（`uploadFile`/`deleteFile`）共 7 处空 `UserContext`/`username`/空文件触发 `NullPointerException` 缺陷，新增 `KnowledgeAndFileUserContextGuardTest` 扩展离线 Java 白名单至 72 类 / 652 用例全绿。[验收记录](plans/20261124-knowledge-file-usercontext-guards.md)
-->

<!--
- [x] [P1] 修复 `RetrievalController.locate`、`ChatController` 6 个入口与 `RetrievalServiceImpl.retrieveTopK` 缺少 `UserContext.getUserId()` 判空及回退全局无隔离 `vectorSearchService.search(...)` 检索的 Fail-Open 风险，新增 `ChatAndRetrievalAuthGuardTest` 扩展离线 Java 白名单至 71 类 / 644 用例全绿。[验收记录](plans/20261124-retrieval-chat-auth-fail-closed.md)
-->

<!--
- [x] [P1] 修复 `KnowledgeDetailVO` 与 `KnowledgeServiceImpl.loadFromDb` 丢失 `category` 字段导致 `Detail.vue` 分类标签缺失且 `EditKnowledgeDialog.vue` 每次保存均清空 `knowledge.category` 为 `NULL` 的数据损坏缺陷，离线全量 70 类 / 633 用例全绿。[验收记录](plans/20261124-knowledge-detail-category.md)
-->

<!--
- [x] 修复 `TokenUsageMapper.xml`（`selectEmbeddingSummary` 补齐 `todayCost`/`monthCost`）与 `TokenUsageServiceImpl`（负 token 上游钳制、大数饱和、`recordChat(null)` 跳过、`summary(null)` 拦截与 `trend` 空列表归一化），扩展离线 Java 白名单至 70 类 / 630 用例全绿。[验收记录](plans/20261124-token-usage-summary-guards.md)
-->

<!--
- [x] 修复 `LearningRecordPractice.vue` 删除确认框遗留/叠开/过期误删与 `initialize()` 未复位 `historyOpen` 导致假性空态两处缺陷，新增 `test-learning-records-lifecycle.mjs`（原像 2/12 → 12/12 全绿）并扩展 `verify-learning-records.cjs`，已完成本机 8 项验收。[验收记录](plans/20261122-learning-records-lifecycle.md)
-->

<!--
- [x] 修复 `FileUploadPanel.vue` / `api/modules/knowledge.ts` 轮询 `getFileById` 未中止 `AbortSignal`、取消误计失败、空 token 未拦匿名上传及跨标签 `clear()+同token` 未失效四处缺陷，扩展 `test-file-lifecycle.mjs`（原像失败 13 项 → 87/87 全绿）及双端浏览器验收，已完成本机 11 项验收。[验收记录](plans/20261122-file-upload-panel-lifecycle.md)
-->

<!--
- [x] 修复 `OutlinePanel.vue` / `api/outline.ts` 标题树与节点详情未取消 `AbortSignal`、重建确认框遗留与跨标签 `clear()+同token` 未失效三处缺陷，扩展 `test-file-lifecycle.mjs`（原像失败 24 项 → 74/74 全绿）及双端浏览器验收，已完成本机 8 项验收。[验收记录](plans/20261122-outline-panel-lifecycle.md)
-->

<!--
- [x] 修复后端 3 处服务层边界缺陷：`KnowledgeServiceImpl.updateKnowledge` 清洗后空标题落库与空上下文、`UserServiceImpl.login/register` 空 DTO/空密码 500 与防刷绕过、`ChunkServiceImpl.saveChunks` 全空白切片非法批量 SQL，扩展离线 Java 白名单至 69 类 / 619 用例全绿。[验收记录](plans/20261122-backend-validation-guards.md)
-->

<!--
- [x] 修复 `Register.vue` / `stores/user.ts` / `api/modules/user.ts` 表单校验未捕获拒绝、重复注册提交与离页中止/幽灵跳转，新增 9 项 TDD 单测与双端浏览器验收，已完成本机 7 项验收。[验收记录](plans/20261122-register-lifecycle.md)
-->

<!--
- [x] 修复 `TokenUsageStrip.vue` / `tokenUsage.ts` 跨标签换号用量串号泄漏、流式退出匿名 GET（401）、重叠响应竞态与离页未取消 `AbortSignal`，新增 12 项 TDD 单测与双端浏览器验收，已完成本机 10 项验收。[验收记录](plans/20261122-token-usage-strip-lifecycle.md)
-->

<!--
- [x] 完成 375px 移动端专项精修：修复 `Chat.vue` 模式折叠栏 CSS 优先级失效缺陷，重组 `Layout.vue` 顶栏账号下拉、修正 `Detail.vue` 返回/标题顺序、全宽化 `List.vue` 筛选条、收紧 `OutlinePanel.vue` 2 行抽屉顶栏并优化 `Login/Register/Admin` 窄屏布局，已完成本机 14 项双端验收。[验收记录](plans/20261121-mobile-ux-polish.md)
-->

<!--
- [x] 完成方案 A 第二轮前端纯样式视觉精修（问答浮层输入卡与气泡、登录/注册方格纸品牌卡、管理端左对齐等宽数字 KPI、知识树/图谱/复习统一卡片与排版层次），已完成本机 14 项验收。[验收记录](plans/20261121-frontend-polish-chat-auth-admin.md)
-->

<!--
- [x] 修复 `test-file-index-retry.mjs` 测试桩漂移，并完成方案 A 第一轮前端视觉精修（全局字体与阴影、顶栏语言徽章与移动端截断、知识列表卡片与时间格式、详情正文/文件卡/紧凑上传区与章节工作台），已完成本机 15 项验收。[验收记录](plans/20261121-frontend-polish-shell-reading.md)
-->

<!--
- [x] `SaveAsNoteDialog.vue` 目标知识列表 `AbortSignal` 离页/换号/重开取消、空 token 拦截与生产构建预填时序修复，已完成本机验收。[验收记录](plans/20261121-chat-note-list-cancel.md)
-->

<!--
- [x] `FileListPanel.vue` 文件删除确认框取消零未捕获异常、同 ID 防重、离页/换条目/跨标签换号自动收起确认框与会话归属护栏，已完成本机验收。[验收记录](plans/20261121-file-delete-lifecycle.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] 新建笔记触发的在途文件列表读取，可能在文件删除成功后把旧文件写回详情页。已经过真实浏览器合成接口复现，准备验证旧读取取消与新笔记保留。
-->
<!--
- [x] `Detail.vue` 文件删除成功后中止在途旧文件列表读取并补读最新列表，防止已删文件复活并保留新笔记。[验收记录](plans/20261121-file-delete-snapshot.md)
-->


<!--
- [x] 知识详情退出时避免匿名 GET，离页或换条目后取消旧详情及文件读取。本机验收完成。[任务记录](plans/20261118-detail-read-lifecycle.md)
-->


<!-- 已完成，保留最初的待办说明。
- [ ] **R41 候选（`Detail.vue` 退出登录匿名 GET 拦截与离页请求中止）**：`Detail.vue` 的 `watch(() => `${userStore.token}:${route.params.id}`)` 在 token 清空时仍调用 `fetchDetail` 发出匿名 `GET /api/knowledge/:id`，且 `getKnowledgeDetail` / `loadFileList` 缺少 `AbortSignal` 与 `onBeforeUnmount` 中止保护。
-->
<!-- 已完成，保留最初的待办说明。
- [ ] **R42 候选（`Admin.vue` 异步生命周期、搜索翻页竞态、跨标签写操作护栏与状态标签 i18n）**：为 `admin.ts` 与 `Admin.vue` 补齐 `AbortSignal`、搜索/翻页旧请求中止与序号校验、删除末页唯一用户页码回退、`onAuthChange` 收起 `ElMessageBox` 与写操作会话校验，并将 `STATUS_LABELS` 接入 `upload.*` 国际化键。
-->

<!--
- [x] 知识树（`Tree.vue`）跨标签页换号后自动为新账号重新加载知识树，已完成本机验收。[验收记录](plans/20261116-tree-cross-tab-reload.md)
-->

<!--
- [x] 知识图谱（`GraphPanel.vue`）跨标签页换号后自动为新账号重新加载图谱，已完成本机验收。[验收记录](plans/20261116-graph-cross-tab-reload.md)
-->

<!--
- [x] 知识图谱（`GraphPanel.vue`）三主题动态配色联动与 `TD-005`（`filePreview.locateSnippet` 冗余翻译键）清理已完成本机验收。[验收记录](plans/20261115-graph-theme-sync.md)
-->

<!--
- [x] 知识库列表删除确认框打开时跨标签换号自动收起、`knowledge.export` 国际化与卡片边框层次细化已完成本机验收。[验收记录](plans/20261116-list-delete-dialog-i18n-card.md)
-->

<!--
- [x] `List.vue` 跨标签页换号后为新账号重新读取第 1 页列表与分类，已完成本机验收。[验收记录](plans/20261115-list-cross-tab-reload.md)
-->


<!--
- [x] B-111 子项：聊天消息宽表格对比度与全视口局部横向滚动、长引用块窄屏折行及气泡主题分隔线已通过本机验收。[验收记录](plans/20261115-chat-table-quote-readability.md)
-->


<!--
- [x] 收敛 Markdown 大纲解析器的行尾扫描范围，消除纯 LF / 纯 CR 长教材全尾重复扫描开销。独立复核与本机离线验收完成。[任务记录](plans/20261113-outline-line-scan.md)
-->


<!--
- [x] 修复 Markdown 行首行内代码与合法波浪线围栏的章节识别。已完成独立复核与本机离线验收。[任务记录](plans/20261112-outline-inline-code.md)
-->


<!--
- [x] 另一标签页换号时清除原账号的聊天、输入和待确认操作，按新账号加载历史。独立复核及本机验收完成。[验收](plans/20261111-chat-cross-tab.md)
-->


<!--
- [x] 新问答开始后取消初始历史加载，迟到快照不会覆盖已完成问答，独立复核与本机回归完成。[验收](plans/20261111-chat-history-send.md)
-->


<!--
- [x] 聊天历史 GET 离页取消，旧 HTTP 错误不再弹到图谱或清除登录，本机回归及独立复核完成。[验收](plans/20261111-chat-history-departure.md)
-->


<!--
- [x] 清空聊天后迟到的历史响应不能恢复旧消息，本机回归与独立复核完成。[验收](plans/20261111-chat-history-clear.md)
-->


<!--
- [x] B-111 子项：用户代码块与行内代码可读性已通过本机验收。[验收记录](plans/20261103-chat-code-contrast.md)
-->


<!--
- [x] L7 Feedback 旧状态及已存结果读取取消，当前错误、会话边界、写锁和持久反馈通过独立复核及六条主控验收。[任务与验收](plans/20261103-feedback-read-lifecycle.md)
-->


<!--
- [x] E1 导出 JSON 失败按当前错误处理，正常 Markdown 字节保真，过期导出取消。独立复审与八条主控验收通过。[任务与验收](plans/20261103-export-errors.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] L7 LearningFeedback 状态和已保存反馈 GET 在复习或章节卸载后仍会误登出或弹错。已在第 22 轮后源码通过四个真实浏览器失败及三个当前请求对照复现，写入不纳入读取取消。[调查交接](plans/20261103-export-errors.md)
-->


<!--
- [x] L6 章节父组件状态、历史、详情 GET 在失去归属后取消，当前错误、合法写入、删除清稿和新请求忙态通过独立复核及主控回归。[任务与验收](plans/20261102-chapter-practice-read-lifecycle.md)
-->


<!--
- [x] G2 图谱提示完整显示名称中的字面标签和实体。独立复核及六条主控验收通过。[任务与验收](plans/20261102-graph-tooltip-text.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] E1 导出接口失败时，HTTP 200 的 JSON 错误正文被浏览器下载成 .md 且没有错误提示。已有后端 MockMvc 和合成接口真实浏览器复现，正常 Markdown 导出对照通过。[调查交接](plans/20261102-graph-tooltip-text.md)
-->


<!--
- [x] L5 复习页和再次回答编辑器取消过期 GET，跨标签清空后不会由旧请求登出新会话。本机验收完成。[任务与验收](plans/20261102-review-read-lifecycle.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] G2 图谱悬停提示把知识标题和文件名当 HTML 解析。真实鼠标悬停可见 `<vector>` 消失，文件名的字面 `&amp;` 变为 `&`。已有两个独立浏览器失败收据。[调查交接](plans/20261102-review-read-lifecycle.md)
-->
<!-- 已完成，保留最初的待办说明。
- [ ] L6 章节学习父组件的状态、历史和记录详情 GET 在离开后仍可提示或登出。三个正常入口已分别复现，未混入再次回答请求或写入。[调查交接](plans/20261102-review-read-lifecycle.md)
-->


<!--
- [x] R3 父库最终删除前核对已清理文件。并发新增或占用漂移时保留父库和新文件，可显式重试，已完成本机验收。[任务与验收](plans/20261102-knowledge-delete-finalization.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] L5 离开复习页或再次回答编辑器后，旧读取仍可能弹错或清掉有效登录。已通过真实 SPA 导航、独立父子 GET 和同账号 401 复现。保留当前错误、合法解释和保存写入，并处理跨标签清空后恢复同值 token 的会话断点。[调查交接](plans/20261102-knowledge-delete-finalization.md)
-->


<!--
- [x] R2 删库后的热查询已核实每份引用文件的存在及归属，当前不可见则重走检索，已完成本机验收。[任务与验收](plans/20261102-parent-delete-cache.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] R3 父库删除在初始空文件快照后遇到成功索引的新笔记，可能丢失清理所需的本地记录。真实索引和本地模拟 SDK 已复现删库成功后 file 8 / chunk 80 正文仍留在模拟 collection。下一轮在最终本地删除前核对已清理的文件集合，变化时保留目标供显式重试。[调查交接](plans/20261102-parent-delete-cache.md)
-->


<!--
- [x] M1 已删除或已过期的唯一语义候选不会清空另一条已接受的正文，本机复核与验收通过。[任务与验收](plans/20261102-memory-semantic-delete.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] R2 删库后热查询仍返回已删除的并发笔记。首次文件快照为空，笔记在父库删除完成前创建并被查询缓存。已复现批量移除和模拟 FK 级联两个窗口，冷查均为空。修复须保留真正空库的缓存命中。[调查交接](plans/20261102-memory-semantic-delete.md)
-->


<!--
- [x] K2 知识卡片删除在途重复请求与迟到回执错误回退已完成本机验收。[任务与验收](plans/20261102-bug-sweep-16.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] M1 语义去重命中随后删除的旧记忆时，另一份已接受正文可能被清空。已用内存事务夹具、真实服务和公开删除/重试方法稳定复现。须保留当前有效候选的正常去重，以及失败后的显式恢复。[调查交接](plans/20261102-bug-sweep-16.md)
-->


<!--
- [x] P3 原文按需加载已完成本机验收，知识树和图谱首访分别少加载 47,850 和 47,848 gzip 字节。[任务与验收](plans/20261102-preview-render-loading.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] K2 知识删除在途重复操作及分页回退。真实浏览器中，同账号同记录发出两笔 DELETE。另一次删除回执到达时，仍含一条记录的第 2 页被拉回第 1 页。已分别留存失败测试，下轮保留正常重试和删除末项回退。[调查交接](plans/20261102-preview-render-loading.md)
-->


<!--
- [x] L4 删除学习记录后的首次及再次回答草稿已完成本机修复和验收。[任务与验收](plans/20261102-bug-sweep-14.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] P3 原文预览渲染器按需加载。知识树和图谱在打开原文之前已下载含高亮和 Markdown 的 JS。先使用正式分包规则验证初始路由依赖，再比较改动前后的 gzip 字节数，并保留预览定位、清洗和旧请求归属。[任务与验收](plans/20261102-bug-sweep-14.md)
-->


<!--
- [x] BUG-SWEEP-13 知识卡片删除确认与成功回执归属已完成本机验收。[任务与验收](plans/20261102-bug-sweep-13.md)
-->

<!-- 已完成，保留最初的待办说明。
- [ ] L4 学习记录删除后可能保留再次回答草稿。在真实大纲入口确认删除已作答记录后，检查当前标签页中该用户、该记录的再答原文和待确认提交键。静态调查认为子组件卸载时会再次持久化，下一轮先复现。[任务与验收](plans/20261102-bug-sweep-13.md)
-->


<!-- 本机完成；按用户要求注释保留。
- [x] BUG-SWEEP-11：知识库列表与分类GET独立取消/最新归属，旧请求不迟到弹错、旧分类不回滚新建后的结果，当前错误/401/重试及新建草稿保持。20专项与主控33命令通过，独立复核PASS。[任务与证据](plans/20261101-bug-sweep-11.md)。
-->

<!--
- [x] L3 学习记录删除后的旧快照已于 2026-11-02 完成本机修复和验收。[任务与证据](plans/20261102-bug-sweep-12.md)
- [ ] L3学习记录删除后的旧快照（静态候选，未动态复现）：LearningRecordPractice删除成功只过滤recent，先前历史GET的listSeq未失效，迟到快照可能重新显示已删记录；非数据库复活。下一轮先固定GET响应快照、实际历史刷新→删除→旧响应复现，再约定删除成功与列表版本/忙态；失败取消、其它记录和草稿保持。[调查与交接](plans/20261101-bug-sweep-11.md)。
-->


<!-- 本机完成；按用户要求注释保留。
- [x] BUG-SWEEP-10 / L2：存储不可用或写失败时，同题查看解释保持再次回答内存草稿、pending UUID/raw、busy及显式重试；真实身份变化及合法确认清理保持。17专项与主控31命令通过，独立复核PASS。[任务与证据](plans/20261101-bug-sweep-10.md)。
-->


<!-- 本机完成；按用户要求注释保留。
- [x] BUG-SWEEP-09 / G1：图谱离页取消所属GET、旧结果/错误/nextTick隔离，当前错误/401/重试和图交互保持。31专项及主控29命令通过，独立复核PASS。[任务与证据](plans/20261101-bug-sweep-09.md)。
-->


<!-- 已由BUG-SWEEP-08本机完成，保留记录。
- [x] C1新建知识保存期间/关闭重开后草稿保护；校验前锁/校验中raw变化零POST、auth/卸载归属与刷新保持。独立复核及本轮27命令通过，见[BUG-SWEEP-08](plans/20261101-bug-sweep-08.md)。
-->
<!-- 已由BUG-SWEEP-09复现并完成；原静态候选保留。
- [ ] G1图谱请求归属（静态候选，未复现）：GraphPanel卸载仅dispose图表，旧请求catch仍可能在其他页报加载失败；先合成GET悬挂→真实导航离开→旧失败复现再决定修复。[本轮调查记录](plans/20261101-bug-sweep-08.md)。
-->
<!-- 已由BUG-SWEEP-10复现并完成；原静态候选保留。
- [ ] L2再次回答草稿（静态候选，未复现）：sessionStorage不可用/写失败时，同题首次查看解释返回新record对象可能触发重新initialize、清内存草稿；先真实父子入口复现，不泛称正常存储也丢稿。[本轮调查记录](plans/20261101-bug-sweep-08.md)。
-->


<!-- 本机完成；按用户要求注释保留，未部署；安装以任务卡同步收据为准。
- [x] BUG-SWEEP-07（2026-11-01）：B1知识树刷新代次、根/子GET取消和迟到结果/错误/焦点隔离；兄弟并发、当前失败重试、auth门控/401及预览保持。有效RED→34专项GREEN，独立复核PASS、主控25命令通过。2生产文件，dirty保留，无生产/现有库/OSS/提交部署。[证据](plans/20261101-bug-sweep-07.md)，[行为](tree-lifecycle.md)。
-->


<!-- 本机完成；按用户要求注释保留，未部署；原项目安装以任务卡同步收据为准。
- [x] BUG-SWEEP-06（2026-11-01）：聊天回答存笔记的旧保存不再丢失后续输入/换目标/重开另一回答的新草稿；写锁、raw提交及ai-chat来源、auth/alive隔离和显式重试保持。有效RED→22专项GREEN，独立复核PASS、主控23命令通过。1生产Vue，dirty保留，无现有库/生产/OSS/提交部署。[证据](plans/20261101-bug-sweep-06.md)，[行为](chat-note-drafts.md)。
-->

<!-- 已由BUG-SWEEP-07完成；原静态候选文字注释保留。
- [ ] B1知识树刷新归属（2026-11-01静态候选，尚未运行复现）：刷新重建ElTree后旧根GET仍覆盖共享根缓存/加载标志，并用旧快照对当前已存在目标误报notFound；旧失败也可能提示。旧resolve属于旧Node，不据此声称它改写新树DOM。下一轮先用真实lazy实例、路由query/历史与交错请求复现，再约定根请求取消/focus归属；保持各知识子节点并发与预览。来源为BUG-SWEEP-06的browse-audit.md，[调查任务](plans/20261101-bug-sweep-06.md)。
-->


<!-- 本机完成；按用户要求注释保留，未部署；原项目安装以任务卡同步收据为准。
- [x] BUG-SWEEP-05（2026-11-01）：L1定位关闭后重查、所属HTTP取消和旧结果/错误/finally隔离；auth/卸载清理，当前错误/401/原文预览保持。有效RED→24专项GREEN，独立复核PASS、主控21命令通过。2生产文件，dirty保留，无现有库/生产/OSS/提交部署。[任务证据](plans/20261101-bug-sweep-05.md)，[行为说明](locate-lifecycle.md)。
-->


<!-- 本机完成；按用户要求注释保留，未部署；原项目安装以任务卡同步收据为准。
- [x] BUG-SWEEP-04（2026-11-01）：知识编辑/新建笔记保存期间继续输入或关闭重开不丢新草稿；背景详情刷新失败保留草稿，当前成功/失败显式重试保持。有效RED→27专项GREEN，独立复核PASS、主控19命令通过。3生产Vue，dirty保留，无现有库/生产/OSS/提交部署。[任务证据](plans/20261101-bug-sweep-04.md)，[行为说明](mutation-drafts.md)。
-->

<!-- 已由BUG-SWEEP-05完成；原静态候选文字注释保留。
- [ ] L1定位生命周期（2026-11-01静态候选，尚未运行复现）：关闭未完成的定位后，重新选文本定位被旧loading直接丢弃，父级已清选区；旧空结果仍可能提示。下一轮先复现并约定关闭/重查/卸载和所属请求取消，再最小修复。来源为BUG-SWEEP-04的locate-audit.md；不与已完成FilePreview混同。[调查任务](plans/20261101-bug-sweep-04.md)。
-->


<!-- 本机完成；按用户要求注释保留，未部署；原项目安装以任务卡同步收据为准。
- [x] BUG-SWEEP-03（2026-11-01）：文件预览关闭/换文件/卸载/换会话取消所属请求并隔离旧状态/定位，保留当前错误与重试。有效RED→20专项GREEN，独立复核PASS，主控17命令通过。仅2生产脚本，原dirty保留，无现有库/生产/OSS/提交部署。[证据](plans/20261101-bug-sweep-03.md)，[行为说明](file-preview-lifecycle.md)。
-->


<!-- 本机完成；按用户要求注释保留，未部署。原项目安装以任务卡同步收据为准。
- [x] BUG-SWEEP-02（2026-11-01）：修复旧401/Blob、档案覆盖、重复及迟到登录、旧Layout退出清新会话；实际行为RED→38专项GREEN，独立复核PASS，主控15命令新回归通过。5生产脚本/2专项/交接按前像SHA精确同步；无现有库/生产/OSS/提交部署，见[任务证据](plans/20261101-bug-sweep-02.md)与[契约](auth-session.md)。
-->

<!-- 已由BUG-SWEEP-03完成；原待办文字注释保留。
- [ ] FilePreview取消提示生命周期：静态发现load catch只检查requestSeq，旧预览卸载/换会话后仍可能自行弹loadFailed。下一轮先用真实组件复现，再最小隔离取消/旧操作提示，保留当前错误和重试；本轮共享认证修复不代表该消费者已修。
-->


<!-- 本机完成；按用户要求注释保留，未部署。
- [x] BUG-SWEEP-01（2026-11-01）：修复旧大纲重建覆盖新文件/会话及上传面板卸载后旧请求恢复轮询；确认/进度/finally/账号知识变化同属操作生命周期。独立复核PASS，主控44组件场景、两视口各4浏览器检查及既有回归等共13命令通过。无现有库/生产/OSS/提交部署，见[任务证据](plans/20261101-bug-sweep.md)和[行为说明](frontend-request-lifecycle.md)。
-->

<!-- 本机完成；按用户要求注释保留，未部署。
- [x] UI-IMPLEMENT-01（2026-10-30）：三浅色全局主题与本机偏好、文字品牌/字号收紧、正文资料分区、章节阅读/专注同实例和导航高亮。参考Notion/Reader的外观入口/轻分隔；QA-origin护栏唯一整改后独立复核PASS，主控最新UI30场景、6旧学习浏览器、2逻辑、typecheck/build共11命令通过。无真实后端/现有库/OSS/提交部署，见[使用](frontend-appearance.md)与[证据](plans/20261030-frontend-implementation.md)。
-->

- [ ] 前端视觉后续细化：用户认为整体仍偏普通；先使用当前可用基础，再按具体页面反馈打磨层级和细节，保留三配色及学习契约，不重复开发已完成的主题/模式。

已完成项及已被后续交付取代的旧条目已用HTML注释保留，不再计入当前待办；当前事实与证据见[HANDOFF](../HANDOFF.md)。

- [ ] 本机修复的启用/发布与真实验收：包括INDEX-02索引重试、INDEX-03带标识索引任务恢复和OPT-04记忆持久模式；本机完成不等于现有数据库已迁移或生产已部署。当前仅本机开发，OSS暂不处理。

<!-- 已完成；按用户要求注释保留，本机完成不代表已启用部署。
- [x] INDEX-03（2026-10-30，本机）：默认关闭的已保存切片索引任务token/DB租约、过期人工接管、当前权限及锁内非空源、旧任务写回隔离、取消停止额外模型调用；认证向量DB正文复核及前端恢复入口。独立复核R1权限顺序经唯一整改后PASS，主控最终Java67类579项、隔离MySQL25项、Vue15项、Python31项及build通过，5次临时SQL资源已清理。迁移未应用现有库，不接管历史无标识任务、不承诺外部物理自动清净；无生产/OSS/提交部署，见[任务与证据](plans/20261030-index-recovery.md)。
-->

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] OPT-04（2026-10-30，本机）：默认关闭的长期记忆DB正文持久模式、稳定UUID/活跃精确去重、TTL与并发容量、删除墓碑、租约恢复及有界用户/管理员补偿API；正文提交后接受，远端失败保留，召回只信当前DB。原用户删除生命周期同事务清正文，模式off也保留钩子。独立复核两项阻断经唯一整改及RED/GREEN后PASS，主控最终Java66类557项、隔离真实MySQL16项、Python31项（14+17）通过。迁移未应用现有库、无真实服务/生产/OSS或旧资料操作、无提交部署，见[契约与证据](plans/20261030-memory-durability.md)和[启用边界](durable-memory.md)。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] OPT-03（2026-10-30，本机）：统一Spring embedding dimensions配置，核验集合成功/meta/维度/SERVING；记忆仅确切不存在才有界创建，失败清旧引用、停用后零embedding，知识集合不自动创建。真实SDK类型/受控构造边界有效RED后修复，独立复核PASS；主控Java64类525项/Python14项通过。无真实集合/模型/现有库/OSS操作、迁移重建或部署，全部dirty保留。见[任务证据](plans/20261030-vector-initialization.md)与[配置和限制](vector-initialization.md)。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] DB-INIT-01（2026-10-30，本机）：修复主schema缺error_msg与重复role ALTER导致的新库初始化/文件查询失败；新增直接执行真实脚本的固定隔离MySQL套件，覆盖8表、500字符错误/阶段往返、中文全文检索与级联。真实双RED后最小修复，独立复核PASS；主控本轮MySQL3项/Python16项通过并清理临时实例。仅空白新库首次初始化，三个可选学习子表仍独立，已有库/生产未操作，全部dirty保留。见[契约与证据](plans/20261030-schema-bootstrap.md)和[使用边界](database-bootstrap.md)。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] INDEX-02（2026-10-30，本机）：失败索引手动重试API/列表入口，复用保存切片、严格完成确认、所属权限与单次占用；文件/知识库/覆盖既定目标互斥，失败恢复新鲜状态。补占用后切片核验与列表乱序保护；独立复核两项阻断一次纠正后通过，主控适配一处旧夹具并重跑最终Java63类492项、隔离MySQL6项、Vue10项/build及Python29项全部通过。迁移仅编写、缺列不启用；历史未知/覆盖清理阶段不自动重试，无PROCESSING接管或持久队列。保留全部dirty，不操作现有库/生产/OSS/旧资料，见[契约与证据](plans/20261030-index-retry.md)。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] INDEX-01（2026-10-30，本机）：索引完整确认后SUCCESS、失败保留chunks并存FAILED；向量清理严格空确认及有界重试，失败保留本地ID供原入口再试，多文件/覆盖先清全部目标向量再删本地。补PROCESSING护栏与稳定重试提示，OSS到期暂不处理。有效RED→GREEN，独立复核无阻断，主控最终Java60类472项/Python14项通过；仅本机、无生产或旧资料操作，见[契约与证据](plans/20261030-index-cleanup.md)。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] CACHE-01-RECHECK（2026-10-30，本机）：按实际工作区核对已存在的缓存修复；独立源码/测试设计复核无阻断，主控新跑离线Java58类/450项，失败/错误/跳过均0。无新增业务修改，不把10月21日历史RED/Python结果算作本轮；见[续作验收](plans/20261021-retrieval-cache.md)。索引状态与外部清理仍为独立待办。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] SSE-01（2026-10-19，本机）：普通/Agent流式多行、正文空格与缩进保真；两端格式配套，取消/控制事件保持。轻量模型实施与只读复核，主控接手纠正序列化断言后最终Java420项/Pinia7组/build通过；未部署，见[任务卡与失败记录](plans/20261019-sse-stream.md)。
- [x] SPLIT-01（2026-10-19）：重复句按实际缓冲区取连续句尾，重叠给新句留容量；5项新行为测试真实RED后修复，定向16项/全组425项退出0，独立复核无阻断。仅本机，未重建旧资料或部署；见[任务卡](plans/20261019-structure-splitter.md)。
- [x] SEARCH-01（2026-10-19）：file_search同文件按当前cosine契约保留最低距离及对应正文；3项纯单测真实RED→GREEN，最终57类/428项Java回归退出0，独立复核无阻断。未探测当前生产metric或部署；见[证据与任务](plans/20261019-file-search.md)。
- [x] CACHE-01（2026-10-21验证、10-22交接，本机）：补齐实际来源变更失效，以每用户随机版本隔离旧请求回填，提交后失效、回滚/无变化不失效，保留部分写失败的可见性。23项新行为用例有效RED→GREEN；独立复核通过，主控最终Java58类/450项、runner Python14项通过。续作源码哈希一致；未操作真实服务/发布，见[任务卡](plans/20261021-retrieval-cache.md)。
-->

- [ ] 2026-10-19基础链路其余待修：限流及真实性能另定范围。缓存可见性已由CACHE-01、索引完成状态与原入口清理重试已由INDEX-01、限定阶段的手动索引恢复与既定目标互斥已由INDEX-02本机实现；不代表已清理真实远端孤儿或迁移上线。INDEX-03已本机实现带标识切片重试的手动中断恢复；后台补偿、历史/初次上传等无标识PROCESSING恢复与父级知识库新增/删除互斥仍按后续需要另定契约。原报告测试漏查及实验反例见[审校报告](reports/deepseek-review-validation-20261019.md)。

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] T-UI-07（2026-10-17，本机）：章节自查账号切换清除旧题/解释并丢弃迟到成功/失败，不自动重新生成；新增3组先RED后GREEN，6个浏览器脚本及前端build退出0，轻量模型只读复核无具体问题。未操作真实账号或部署，见[根因与证据](learning-self-check.md#2026-10-17-本机小修账号切换隔离)。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] T-UI-06（2026-10-17，本机）：最近记录请求失败不再误报空库，成功重试清除错误并保留当前草稿/已加载记录；先RED后GREEN，5个浏览器脚本及前端build退出0，未部署。见[根因与证据](learning-records.md#2026-10-17-本机小修区分历史加载失败与空列表)。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] T-UI-05（2026-10-17，本机）：再次回答状态检查失败后可局部重试，保留原题，禁用状态不开放作答。先RED后GREEN，5个相关浏览器脚本及前端build退出0；未部署，见[根因与证据](learning-reanswers.md#2026-10-17-本机小修可用性检查失败后局部重试)。
-->


2026-10-12：B-131 / OPT-02向量迁移完成，生产健康UP。1127向量恢复（1104复用、23按SQL修复）、15当前账号记忆恢复/23孤儿保留备份，全部回读/10项召回隔离/真实JWT检索通过；仅改endpoint，原jar不变，Python101项通过。新免费集群到期2026-11-10 19:47:21，停服跨夜复盘及两地证据见[迁移报告](reports/dashvector-migration-20261011.md)。下一步单独发布本机已有D2，不重跑旧快照恢复；一次定时续作已删除。

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] B-131 / OPT-02收尾：最终备份、获准新免费集群、1127/15真实恢复、SQL全行一致、全部回读/召回/隔离、endpoint切换与真实应用验收完成（2026-10-12）。
- [x] B-131恢复工具准备（本机）：最终停服/服务启动记录检查、快照独立manifest哈希、相符向量复用、差异重嵌入与私有checkpoint续用；新增22项离线用例及实际备份dry-run通过。工具准备本身不代表真实迁移；实际完成证据见[迁移报告](reports/dashvector-migration-20261011.md#可交接的恢复工具与晚间顺序)。
-->


2026-10-09当前生产已发布学习记录、复答、复习、固定要点和反馈预览；原资料及注册策略保留。真实公开样例2次模型调用、复答/跨账号隔离和清理通过，HTTP复答UUID兼容已修复。见[发布验收](reports/production-learning-20261009.md)。下方按日期保留的“未部署”仅表示当时状态。

- [ ] 本人生产资料准备：65份旧文件无大纲/来源关联，先逐份安全重建或导入保有的Markdown原稿，再独立完成一章；不批量回填向量/复制本机主键/代写本人原答。

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] LEARN-01D1（本机及生产）：首次原答主动AI反馈预览，逐项原答/原文引用、标准范围检查、显式触发/限流额度/用量、身份与迟到隔离；结果/疑问标记仅当前展开面板，无评分/历史。Java402/Python73、build/package、反馈受控浏览器7组和真实公开样例业务请求通过；22次公开评测（20次v1＋2例v2针对复测）保留分歧与版本，不称v2全量通过。2026-10-09已发布并验收，临时样例清理，本人#9未代答，见 [使用及接手](learning-feedback.md)。
- [x] LEARN-01D2本机实现：独立保存反馈与疑问、只读回看、唯一登记/未知请求保护已完成；10月11日补修浏览器缓存异常导致内存pending被空GET清除的问题，反馈16组/旧预览7组与前端build通过。见[用法与验证](learning-feedback.md)。
-->

- [ ] LEARN-01D2生产发布与验收：DashVector迁移后独立准备备份/新增表/双开关，核对生产用户隔离、反馈保存/刷新只读和异议回看。不要重复开发本机已有实现；先不扩展再次回答反馈、评分或掌握率，详见[最小下一步](learning-feedback.md#后续模型的最小下一步)。

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] T-UI-04（本机）：每条核对要点可展开出题时切片上下文，按chunkId对应快照，默认收起且不提前显示解释；跨题复位，旧题/引用不匹配不补造。新浏览器3组先RED后GREEN，连续复习3组/原记录14场景回归通过，前端build退出0、375px截图检查；本机启动恢复/健康UP/前端200。无新增模型调用或后端/数据库修改，见 [用法与验收边界](learning-criteria.md)。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] T-UI-03（本机小增量）：复答确认后主动进入下一道到期题；队列加载/错误禁用，跳过当前题，切题重新隐藏旧答/解释/历史，末题保留对照。前端build退出0、3组真实Vue受控API场景先RED后GREEN，本机健康UP/前端200；无后端/数据库或模型调用。见 [使用及验证边界](learning-review.md)。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
## 固定核对要点（2026-10-08 · 最新主线）

- [x] LEARN-01C：同次固定1—3条要点/原文、父子原子提交、解释前隐藏/旧题兼容/缺表降级；本机已新增表并启用，Java375/MySQL34/Python68/build/package/真实UI11条通过。3次公开样例引用真实，MySQL一条标准偏题，见 [实现与下一轮](learning-criteria.md) / [质量问题](reports/learning-criteria-quality-20261008.md)。完成的是展示与存储。
- [x] LEARN-01D前置（限定公开集）：[20参考案例](../scripts/fixtures/learning-feedback-cases.json) 已实际模型核对，v1两例分歧修正后仅复测两例；引用结构/人工逐题判断通过，混合版本证据见 [质量报告](reports/learning-feedback-quality-20261008.md)。不是v2全量或用户资料准确率，偏题标准仍需具体核对。
- [~] LEARN-01D：已交付D1主动定性反馈预览与原答/原文引用、API版本及临时疑问标记；D2持久化反馈/异议仍待，完整任务未完成。公共默认关闭，本机显式启用；不覆盖原答或给旧题补造标准，不以展开事实判掌握。

-->

## 本人资料可用性（2026-10-08 · 单份原稿本机验收）

2026-10-07只读对照发现线上65份Markdown大纲为空，本机本人只有4份PDF/DOCX。2026-10-08已导入一份本人保有原文的RAG Markdown，6个标题有来源，真实出题并刷新找回；原有资料保留。技术验收和用户独立学习分开记录，见 [本轮报告](reports/personal-learning-20261008.md)；生产未更新。

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] 单份本人Markdown：普通API导入、原文哈希一致、真实来源关联、生成一题、浏览器刷新找回；记录#9未作答、解释未展开。不复制生产用户/角色/主键，不冒充用户回答。
-->

- [ ] 本人独立完成一章：在记录#9保存首次原答，再对照解释与来源，记录题目是否贴合资料及具体使用不便；软件验收不能代替这一项。
<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] 有原文Markdown安全重建：同层级元数据及关联保留ID，失败事务回滚，缺原文/无标题拒绝且不清旧导航；真实单文件反复重建不误报练习来源变化。不改原切片/向量，不代表生产65份批量验收。
-->

- [ ] 旧在线笔记原稿持久化与版本策略；只有切片时不能宣称无损重建。当前提示用户用原稿另存上传。
- [ ] PDF/DOCX 接入可追溯的章节学习入口；文件解析完成不能作为此项完成证据。
- [ ] 复测线上首次/再次页面加载，区分静态资源链路与服务端耗时；本次资源慢仅为单次观测。

## 聊天/Agent打断（2026-10-07）

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] 本机可用：显式本人runId取消、普通订阅/Agent边界取消、部分回答标记、清空/新轮防旧历史写入；343项默认回归、Pinia6场景、前端build通过，真实前置取消协议与浏览器fixture通过，见 [打断机制](agent-interruption.md)。
-->

- [ ] 扩展：多实例取消、持久化暂停/恢复、不中断执行的输入队列、写入工具幂等/补偿；当前不要求引入完整Agent框架，不将这些能力当现状。

## 高效学习方向（2026-10-07 · 本机学习闭环已真实验收）

用户明确产品目的是帮助学习；已有 LEARN-01A 自查与 LEARN-01B 记录，本轮补独立 MySQL 集成与结构兼容检查。范围、来源、评价规则及后续任务见 [学习产品方向与同类调研](learning-product-direction.md)。公共配置默认关闭；本机应用库已迁移并启用，真实模型/JWT HTTP/UI闭环已验收，生产未迁移/发布。完整反馈/评分/复习仍未完成，见 [本机使用说明](local-learning-start.md) 与 [逐题质量报告](reports/learning-quality-20261007.md)。

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] LEARN-00（有限小样例）：3段原创章节真实出题，保存初轮失败，收紧单一目标/防题干暗示后v2复查；详见逐题报告。更广材料与学习效果仍未验收。
- [x] LEARN-01A：章节单题自查、主动展开参考解释、真实原文入口；本地代码与 35 项新后端测试、8 场景浏览器 fixture、前端构建通过。仅单次自查、不收集作答、不保存记录；真实模型小样例质量已核对，生产联调待验证。详见 [实现边界](learning-self-check.md)。
- [x] LEARN-01B（本机可用）：独立记录入口、题目/来源快照、首次原答不可覆盖、解释请求状态、最近 20 条及刷新恢复；后端专项 35 项、浏览器 14 场景通过。本机应用库已迁移启用，公共默认仍关闭，不代表生产已迁移。详见 [学习记录](learning-records.md)。
- [x] LEARN-01B 存储集成：独立 MySQL 8.0.44 的 JSON/生成主键/竞争更新/用户隔离/文件、知识与用户级联/大纲重建旧快照 17 项通过；修复错误表类型、额外节点外键、虚假已答默认值仍报告可用，增加临时实例重跑入口。详见 [真实存储验证](learning-mysql-verification.md)。
- [x] LEARN-01B 本机启用验收：应用库独立新增表/status可用、真实模型有限核验、JWT匿名与跨账号6种负向、真实UI保存/刷新回看均已完成。生产发布仍独立待办。
- [x] LEARN-01B 入口补齐：新写有标题Markdown笔记自动生成大纲，真实HTTP节点和正文关联已验证；旧笔记回填/无损重建未实现。
- [ ] LEARN-01B 生产发布：明确目标环境后独立迁移、启用及线上验收；当前未发布。
- [ ] LEARN-01：逐题作答与有依据的公平反馈；已有原答记录及LEARN-01C固定要点，标准必要性、等价表述、资料不足与异议仍须实测，尚无自动反馈。
-->

- [ ] LEARN-01质量验证：作答、固定要点和主动AI反馈已实现；标准必要性、等价表述、资料不足与异议处理仍须扩展真实材料验证。

- [ ] LEARN-02：完整学习记录与再次练习；LEARN-01B 已准备题目/原答/来源/展开事实，提示使用、反馈版本、错因和变式练习仍待开发与验证。
<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] LEARN-02A（本机）：同题「再答一次」独立子答、确切请求幂等、分别记录解释请求事实、最近20份与草稿/刷新恢复；默认362项、真实MySQL27项、前端build与真实临时样例通过。见 [使用/证据/边界](learning-reanswers.md)。本人作答仍待，不代表完整LEARN-02或学习效果。
- [x] T-UI-01（本机小功能）：最近20次记录按首次回答保存状态筛选全部/未作答/已作答；轻量模型隔离实施、主控复核，前端build及本人未答记录真实UI11条断言通过。未改后端或写学习数据，见 [任务与边界](plans/20261008-history-filter.md)。
- [x] T-UI-02（本机小优化）：当前记录一键复制题干，成功/失败反馈与独立状态复位；轻量模型实施、一次针对性整改后集成，前端build与真实页面/剪贴板10条断言通过。使用说明已更新，未保存本人作答或展开解释，见 [验收与边界](plans/20261008-copy-question.md)。
-->

- [ ] LEARN-03：最小复习入口与变式题；先规则可解释，不直接上复杂学习路径/调度。
<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] LEARN-03A（本机）：全部本人资料按最后回答+24小时进入到期列表；旧答/解释/历史默认隐藏，复答后服务端刷新、主动原文核对。默认Java365/真实MySQL30、build/package与13条UI检查通过，人工样例清理，本人#9未答；变式/评分/效果仍待，见 [使用与证据](learning-review.md)。
-->

- [ ] LEARN-04：自用与自愿小样本验证反馈准确性、定位耗时、延迟再测表现和使用负担；不据此宣称显著学习效果。

B-131已完成，近期优先生产D2与自主学习闭环；LEARN-00可以做设计验证，不需等待所有 OPT 完成。Open Notebook 的练习考试 issue 是提案，OpenTutor 部分能力为实验性，不将竞品描述当实测效果或整套照搬。

## 后续工程优化路线（更新：2026-10-07）

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] 回归入口加固（本地）：补齐 13 个 Boot 类分类，普通回归排除 integration/e2e/maintenance；密码维护额外开关；显式离线审阅清单与失败退出码。当前默认42类/327项全绿；Python专项含新增启动入口护栏，最新数量见HANDOFF与本机说明。入口与证据边界见 [测试说明](testing-offline.md)，不代表外部集成通过。
-->


架构补充见 [设计原则与扩展边界检查](reports/design-principles-review.md)：解析器注册、摘要策略和模型抽象仅按真实需求触发，不另开全面重构任务；工具热插拔未实现。学习题库 Q25–Q32 已记录相关边界，不改变 OPT-01/02 的近期优先级。

完整任务边界、步骤、验收与后续模型指令见 [优化路线与模型执行手册](optimization-roadmap.md)。本文 OPT 编号为子任务索引，不替代原 B 编号；OPT-01 的离线完成不等于 B-131 已迁移上线。

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] OPT-01 / B-131：严格源预检、纯只读 dry-run、embedding 数量/索引/维度/有限数、逐条写入与恢复对账；26 项离线测试通过。未调用真实服务，恢复/切换仍归 OPT-02。
- [x] OPT-02 / B-131：最新最终备份、停写/SQL全行核对、获准记忆范围、真实SDK恢复/REST回读与召回、切换健康及公网JWT验收完成（2026-10-12），详见顶部迁移报告。
- [x] OPT-03：2026-10-30本机完成；统一维度、集合就绪核验、确切缺失创建与零embedding降级，主控Java525/Python14通过。未操作真实集合或部署，见[本轮任务](plans/20261030-vector-initialization.md)。
- [ ] OPT-04：长期记忆正文 MySQL 持久化与幂等补偿，先设计去重/容量/删除/回滚语义，再分轮实施。
-->

- [ ] OPT-05：扩展既有检索评估，补真实 PDF/Markdown 上传链路、无答案与权限用例，明确完整/降级环境。
- [ ] OPT-06：Chat.vue 按职责小步拆分，保持流式、会话取消、引用定位和移动端行为。
- [ ] OPT-07：补降级、记忆失败/积压、检索与首字延迟等最少可观测信号。
- [ ] OPT-08 / B-106 / TD-001：先盘点后端出网客户端与归属校验，按实际缺口或既定触发条件收口。
- [ ] OPT-09：当前状态与历史记录分离、过期结论订正与证据保留（本次只加入口，历史归档未做）。

订正提示：当前长期记忆已有写入/治理删除逐条结果校验；前端已有统一 Axios；检索评估已有文档/chunk 指标和格式分组。旧段落所称缺口须先对照代码，不重复实现。

> 来源:HANDOFF.md(2026-09-15)待办与低优先 backlog 整理 | 维护者:PO=用户(AI 起草) | 更新:2026-10-02

## 迭代原则（当前 Sprint 生效）

- **先保持、后扩展**：先保护现有 Parser/Splitter/Indexing/Retrieval、REST 和前端预览契约，再新增能力；不为“未来可能支持”提前重构。
- **组合优先**：用注入的小能力组合流程，不用继承、万能基类或大而全 Service。
- **接口隔离**：新用例新增窄接口或适配层；`FileService` 暂不强拆，等真实的查询/命令/预览新增调用方后再渐进迁移。
- **树图分工**：知识图做总览，知识树做文档内部层级，原文/Source Chunk 做证据回溯；章节节点不直接复用当前 `GraphVO` 的 `knowledge/file` 契约。
- **B-114 门槛**：先用纯内存 `MarkdownOutlineParser` 验证标题层级、路径和偏移，并完成“库内 Chunk 与重跑结果逐条一致”的回填可行性验证；通过后才考虑独立 outline API、表结构和索引路由。
- **每轮收口**：一轮只做一个可验证问题，专项测试→全量回归→Git 存档→更新 HANDOFF；未通过门禁不部署。
- **原则关系**：开闭是目标；里氏代换保证扩展实现可替换；依赖倒转让高层依赖抽象；合成复用、接口隔离和单一职责辅助形成稳定边界。
- **迪米特权衡**：优先减少跨层和第三方内部知识的扩散，但不为“少知道”堆叠空 Facade；允许把框架适配集中在一个局部函数，换取更低的实现复杂度和更高的运行/维护效率。
- **变更门槛**：大改动前必须先检查 Git 并提交或建立可回滚存档；小改动也要专项测试、全量回归和交接记录，未验证不部署。
- **维护期已结束（2026-10-02 PO 拍板）**：9/15「AKB 转纯维护模式、不开新功能线」口径作废，转功能迭代，B-114 为主线。Phase2 挂载的前置 = 先建检索质量 eval 尺子（recall@5 ≥ 0.80 / MRR ≥ 0.70）+ 无树基线留档（Sprint 8），有树 vs 无树对比通过后再上线。

<!-- 已完成或已被后续交付取代；历史原文保留。
## P0（本 Sprint 候选）
- [x] **B-131 DashVector免费集群到期迁移（2026-10-12完成）**：旧集群到期后按用户确认释放，新免费aikb-free-20261011恢复1127向量（1104复用/23按SQL修复）及15当前账号记忆，23孤儿保留全量备份；最终SQL一致、全部回读/召回过滤/真实JWT与健康UP通过。仅切换endpoint，原jar不变。新到期2026-11-10 19:47:21，原10月5日备份/提交留痕保留；停服跨夜复盘和最终证据见[迁移报告](reports/dashvector-migration-20261011.md)。

- [x] B-101 **已闭环(9/15)**: 后端 `70e1408` 部署上线(jar SHA256 双端一致,verify_deploy 3/3 PASS,回滚点 bak-20260915-backend),线上与本地对齐
- [x] B-102 **已闭环(9/15 晚)**: integration 21/21 + e2e 11/11 + 默认回归 152/152 = 184 项全绿。根因三连:Chat WRONGTYPE(测试 bug)/DashVector region 误写 cn-hangzhou(实为 cn-shenzhen)/长期记忆 collection 1536 维 vs embedding 1024 维(删坏集合重建+生产重启验证 dimension=1024)

## P0（Sprint 3 已收口 · 2026-10-01）
- [x] B-115 管理端 MVP（只读）**Sprint 3 主线 · 已上线 2026-10-01**：课设硬需求（原计划 10 月上旬，已到期）。范围=配置驱动 admin 鉴权（`admin.usernames` 白名单，零 DDL）+ `GET /api/admin/overview`（用户/知识/文件/切片数 + 文件状态分布 + 全站 Token 汇总）+ `GET /api/admin/users`（服务端分页 + 关键词 + 不回传 password）+ 前端 `/admin` 路由守卫与只读页 + 导航项仅 admin 可见。**不含**用户增删改与 `user.role` 字段（跨 DDL，本地无 mysql 客户端无法验证，推迟下一轮）。**闭环(10-01)**：后端 jar SHA256 `3e10c9e9…afe4803`、前端 dist tar SHA256 `1eef2b2a…ecc0289c` 双端一致；`verify_deploy 3/3 PASS`；`/`、`/admin`、新资源 HTTP 200，`aikb active`；默认回归 189/189 绿；匿名与坏 token 访问 `/api/admin/*`、`/api/user/me` 均 401
- [x] B-116 管理端写操作（用户增删改 + `user.role` 字段）**Sprint 7 主线 · 已上线生产并完成线上登录态实测（2026-10-02，部署与实测留痕见 docs/sprint.md）**：范围=`user.role` 二值(admin/user) 叠加 `ADMIN_USERNAMES` 白名单 + 四个写端点(`POST /api/admin/users`、`PATCH /{id}/role`、`PUT /{id}/password`、`DELETE /{id}`) + 六条安全护栏(禁自操作/防移除最后生效管理员/删前校验名下无 knowledge·file/role 白名单/写前 requireAdmin/响应无 password) + 前端 Admin.vue 角色列与操作列。**闭环证据**：`mvn -o test` 222/0/0 · `AdminWriteIntegrationTest` 3/0/0(真实 MySQL 建→改→重→删) · 前端 `npm run build` exit 0 · 本地真实 HTTP 四端点正/负向 body code 全部符合契约(非 admin/自己/非法 role/不存在 id/名下有数据 均 HTTP 200 + code:500) · `AdminUserVO` 实测无 password。**原「本地无 mysql 客户端」阻塞已解除**(mysql.exe 8.0.44，已有本机迁移通道)。**已上线**：生产 DDL `ALTER TABLE user ADD COLUMN role` 已执行（34 用户全 user）、jar/dist 已部署；**线上登录态实测通过**（临时管理员 `aikb_s7_verify`，测后彻底清理：user 34→35→34、`aikb_%`=0、孤儿 0）。护栏 2 的 HTTP 口径不可达，仅逻辑层单测覆盖
-->

## P1（**功能迭代**——2026-10-02 PO 拍板:维护期正式结束,转功能迭代,B-114 为主线）
<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] B-103 **已闭环(2026-10-02，Sprint 8 · T-3)**：element-plus **组件+图标按需导入**（`unplugin-vue-components` + `unplugin-auto-import` + `ElementPlusResolver`），移除 `main.ts` 全量引入（`app.use(ElementPlus)` / `element-plus/dist/index.css` / 全量图标注册循环），改 `<el-config-provider>` 保中文 locale；16 个业务文件仅增删 import 行。**关键经验（留档）**：仅移除全量引入只减 165 kB（几乎全是图标）；**真根因是 `vite.config.ts` 的 `manualChunks` 把 `element-plus` 包名/组件强制归入单一 chunk**——被归类模块导出会被当成 chunk 入口而**不再 tree-shake**（数组形式更会把包名解析成 barrel 入口）；改为函数式且**不归类 element-plus 组件**后恢复。**收益**：element-plus chunk **1,109.29 → 30.59 kB**（gzip 346.10→7.11）、CSS 合计 **358.34 → 201.68 kB**、JS 合计 → 1,392.27 kB；未用组件 grep 0 命中（仅 `dayjs` 2 处来自 barrel）。**门禁**：`npm run build` exit 0（2390 modules）· `mvn -o test` 222/0/0。**技术债**：`tsconfig` 排除生成的 `components.d.ts`（弱化 el-* prop 类型校验，构建/运行无影响）；`v-loading` 需 `main.ts` 显式 `app.use(ElLoading)`。详见 docs/sprint.md「本轮迭代留痕（Sprint 8 · T-3 / B-103）」。
- [x] B-117 DashVector 向量写入静默失败（**已闭环 2026-10-03**，原阻塞 Sprint 8 · T-4）：**根因（探针原文确证）**=写入主键与 DashVector 存量孤儿向量冲突（`file_id=67` 等，MySQL 已删）→ 逐条 `DocOpResult.code=-2027 Duplicate Key`（18/18）；`insertBatch` 只校验顶层 `isSuccess()` 故被静默吞，`IndexingServiceImpl` 乐观计数致日志假报成功。**修复（PO 拍板 A+B，仅 1 业务文件）**=`insert` / `insertBatch` 由 SDK `insert` 改 `upsert`（按主键幂等覆盖）+ 新增逐条 `code != 0` 校验并抛（含失败数 / 首 id、code、message、requestId）。**验证**=向量实测落库（fetch 可查、检索日志「向量 15 条」）；`mvn -o test` 222/0/0 · `npm run build` exit 0；真实无树基线 0.833/0.861（两次逐位一致）；独立评审 PASS（无 high，medium 1 项已修）。**后续跟进（留痕）**：① ~~清理 DashVector 存量孤儿向量~~ ——**已闭环（2026-10-03）**：只读清单（集合 1,055 / 本地可归属 110 / 候选孤儿 945）→ 已取到**生产 file_id 清单**（74 条、最大 83）→ 三方判定出**真孤儿 10 个 file_id / 31 条**（内容确认为 K8s / JVM / 设计模式 / Git 学习笔记的重复副本）→ 已按 id 删除，**31/31 逐条 code=0、复核残留 0、集合 1,055 → 1,024**，生产向量一条未误删，另 1 条无 `file_id` 的异常向量未动（详见下方 B-117 收口块）；② `deleteByFileId` 的 `topk(100)` 上限——**已修复（2026-10-03）**：改 `while` 分页循环（`pageSize=100` / `maxRounds=50` / `maxTotal=5000`，触顶 `log.warn`），独立评审 PASS + 独立验证 222/0/0；③ `LongTermMemoryServiceImpl:124` 同类静默吞错风险；④ `deleteByFileId` 删除响应仍只校验顶层 `isSuccess()`、未逐条校验 `DocOpResult.code`（本轮评审 medium，判为范围外未修，建议后续追加 `checkDocOpResults(delResp, ...)`）
- **B-117 收口（2026-10-03）**：
  - **已确证集合与生产共用**：生产 `DASHVECTOR_API_KEY` 的 md5 与本地**完全一致**（`92263f10…`，同 endpoint `vrs-cn-moy4ydvtt0001k.dashvector.cn-shenzhen.aliyuncs.com`）→ 本地开发与生产写同一个集合；此前"疑似共用"升级为"已确证"。
  - **三方判定**：集合侧 file_id 清单 × 生产 `knowledge_file` 清单（74 条，最大 83）× 本地清单（25 条）。**反向确证**：集合里 ≤83 的 file_id 全部落在生产清单内 → 此前"疑似生产在用"的 914 条**确认就是生产的，一条未删**。
  - **真孤儿 = 10 个 file_id / 31 条**：207(1)、208/209/223/224 各 4、414/415/427 各 4、436(1)、437(1)。内容逐条拉取确认全为 **K8s / JVM(GC) / 设计模式 / Git** 四类学习笔记的**重复副本**（207↔437、208↔223↔414、209↔224↔415↔427 逐字同文，doc id 分批插入），属历史测试上传残留，与生产教材零重叠。
  - **执行与结果**：按 doc id 删除（`DELETE /v1/collections/{c}/docs`）→ **31/31 逐条 `code=0`**，复核 10 个 file_id **残留全 0**，集合 `total_doc_count` **1,055 → 1,024**（正好 −31），`index_completeness` 仍 1.0；无 `file_id` 的异常向量 1 条**未动**。
  - **踩坑留档**：DashVector REST 删除路由**不是** `/docs/delete`（该路径被网关兜底返回淘宝默认 HTML，HTTP 200）；正确路由是 **`DELETE /v1/collections/{collection}/docs`**，body `{"ids":[...]}`；`/query`、`/stats` 路径不含 `/docs` 段。
  - **留档（均 gitignored）**：`target/orphan-docids.tsv`、`target/orphan-candidates-contents.txt`、`target/orphan-vectors-report.md`/`.tsv`。
  - **顺带发现（供 B-118）**：生产文件 **68 / 69 / 70 在集合中无任何向量**（本地 10/11/55/56/57/142/145–150/179/180/258/259 亦无）→ 只能靠 BM25 召回。
  - **线上实测缺口关闭（2026-10-03）**：攻防演习 D 项在删除 mid-flight 上传文件时，生产日志出现「向量清理已删除一批, fileId=89, 本批=8, 累计删除=8」→ `deleteByFileId` 分页循环**线上实证生效**（此前标注「未线上实测」）；同一演练确认 `PROCESSING 禁删` 护栏杆未生效但未产生孤儿（另记 B-120）。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] B-118 **线上检索是否静默降级 BM25（独立排查项，2026-10-03 立）**：**已排查完成（2026-10-03 · 生产只读、零写操作）**。**结论一 —— 检索层未降级**：生产 journal（2026-08-24 → 10-03，16,210 行）中 `降级为BM25单路` 出现 **0 次**，混合检索日志恒为「向量 15 条 + BM25 15 条 → 合并 18~26 条」，向量路持续在线可用。**结论二 —— 发现索引层历史静默丢向量（此前未知）**：MySQL `knowledge_chunk` **1131** vs DashVector `total_doc_count` **1024** → **113 条（10.0%）chunk 无向量**；逐文件比对 8 文件不齐，其中 **file 68/69/70 全无向量（24/29/31，共 84 chunk，语义检索不可达、仅能 BM25 召回）**，file 50（缺 2）/51（缺 19）/52（缺 2）/71（缺 6）部分缺。**根因（与 B-117 同源）**：孤儿向量 → MySQL chunk 自增主键复用 → pre-B-117 `collection.insert()` 逐条 `Duplicate Key` 被顶层 `isSuccess()` **静默吞错** → `IndexingServiceImpl` 打出**假成功**（`索引完成，fileId=68, 成功=24, 失败=0`，实测 DashVector id 700–723 一条不存在）。**精确 ID 实证**：file 2 残留 6 条孤儿 `{382,383,420,421,423,424}` 恰为 file 50 缺失 `{382,383}` 与 file 51 缺失 `{420,421,423,424}`。8 个异常文件全部创建于 **2026-09-21 12:23~12:40 同一批**（同期 journal 有 200 次 `batch size ... larger than 10` 回退）。**B-117 修复后新写入不再可能静默丢**。**回填已执行（2026-10-03 · PO 授权「回填缺失向量」）**：① 已回填 file 68/69/70 全量 + 50/51/52/71 缺失，**113/113 upsert 成功**（未走 `reindexFile`——它无 HTTP 暴露，改用一次性 Python 数据脚本，embedding 参数与线上逐字节对齐：`text-embedding-v3` + `text_type=document` + 1024 维）；全局对齐复核 74 文件 **0 不齐**，集合 `1024 → 1131`（= MySQL chunk 总数），真实路径验证三篇原不可达文档（68/69/70）已可向量召回；② file 2 残留 6 条孤儿向量已被①的幂等 upsert 覆盖消解（id `{382,383,420,421,423,424}` 的 `file_id` 归位 50/51），无需单独删除；③「索引后校验」护栏已立项 **B-122**（未开工）。详见 docs/sprint.md「### B-118 回填执行留痕（2026-10-03 · 生产数据操作，PO 授权）」。
- [x] B-119 **MCP 端点异常堆栈泄露（中危 · 2026-10-03 攻防演习发现）**：**已修复并上线生产（2026-10-03）** —— 新增 `config/SafeThrowableSerializationConfig`（全局 `Throwable` 序列化器仅输出 `{"message":...}`，剥离 `stackTrace`）+ 新增 `test/McpEndpointErrorLeakTest`（HTTP 级 6 用例）；**仅新增 2 文件、未改既有文件**。提交 `97a01cd` + `85b394d` 已 push。独立评审 PASS、独立验证全绿（`mvn -o test` 228/0/0 + 负向对照证修复承重）；**线上实测三类坏请求 body 已脱敏（泄露标记计数 0）、`initialize` 200 正常、普通 API 契约未破、`verify_deploy.py` 3/3 PASS**；回滚点 `/opt/aikb/app.jar.bak-20261003-pre-b119`。**遗留（评审 medium，非阻塞）**：全局 `Throwable` 序列化属「钝器」，PO 拍板保持（可收窄为 `io.modelcontextprotocol.spec.McpError`）。详见 docs/sprint.md「本轮迭代留痕（部署 · 2026-10-03 · B-119 上线）」。
- [x] B-120 **低危安全项汇总（2026-10-03 攻防演习发现）**：① 上传白名单**大小写绕过**（`evil.MD` 通过）→ **判为非漏洞 / 已缓解（无代码改动）**：白名单**已** `originalName.toLowerCase()` 归一化（`FileServiceImpl` L129-133），下游 `ParserFactory` / `DocumentServiceImpl` / `OutlineIndexServiceImpl` / `getFileContent` 口径一致，`.MD` 通过属预期的大小写不敏感匹配、下游解析/预览无失配；② `PROCESSING 状态文件禁删` 护栏未生效 → **已修复并上线**：`FileServiceImpl.deleteFile` 在归属校验后、级联前增设护栏（抛 `BusinessException("文件处理中,完成后才能删除")`，契约 HTTP 200 + body `code:500`）；③ 安全响应头全缺 → **已在 Nginx 层补齐并上线**：`/etc/nginx/sites-available/aikb` 新增 `X-Frame-Options: SAMEORIGIN` / `X-Content-Type-Options: nosniff` / `Content-Security-Policy: frame-ancestors 'self'; object-src 'none'; base-uri 'self'` / `Strict-Transport-Security`，改前备份 md5 `72bb891b…`，`nginx -t` OK + `reload` 后外部实测 4 头齐全（属服务器配置，不进仓库）。**② 随 `ee63726` 提交推送并部署上线**（回滚点 `/opt/aikb/app.jar.bak-20261003-pre-b120`）；独立评审 PASS（无 high/medium，low 2 项）+ 独立验证全绿（`mvn -o test` 240/0/0，含负向对照）。**未验证**：生产注册关闭 → 无登录态 HTTP 端到端实测。
- [x] B-121 **JWT 白名单判定归一化（低危 · 2026-10-03 攻防演习发现）**：`JwtAuthenticationFilter` 以原始 `request.getRequestURI()` 精确匹配白名单，`/api//user/login` 经 Tomcat 归一化后命中白名单、绕过过滤器（实测 fail-closed、无越权收益）。**已修复并上线生产（2026-10-03）**：新增 `normalizeUri`（折叠重复斜杠 `/{2,}` + 去尾斜杠）后再判白名单，**未解码**（`%2F` 仍 fail-closed）；`WHITE_LIST` / 鉴权语义 / MCP 分支未改。Dev + 独立评审 PASS（无 high/medium）+ 独立验证全绿（`mvn -o test` 240/0/0，含负向对照）。提交 `ee63726` + `d79bb0d` 已 push、jar 已部署（SHA256 `1cfdc6a057b0d350fade71abefe2013c65c299d252bfb95246691264114f609f`，回滚点 `/opt/aikb/app.jar.bak-20261003-pre-b120`）。详见 docs/sprint.md「本轮迭代留痕（部署 + 排查 · 2026-10-03 · …）」。
- [x] B-122 **索引后校验护栏（写入后回查条数 ≠ chunk 数则告警）**：**已实现 + 独立评审 PASS with nits + 独立验证全绿 + 已部署上线（2026-10-03）**。背景=B-118 排查发现索引层历史静默丢向量（孤儿向量占 id → chunk 自增主键复用 → pre-B-117 `insert()` 逐条 `Duplicate Key` 被顶层 `isSuccess()` 静默吞 → `IndexingServiceImpl` 打出假成功），B-117 已修写入路径，但**写入后无结果校验**。范围=`indexChunks` 完成后回查 DashVector 该 fileId 实际条数，与 MySQL chunk 数比对，不等即 `log.warn`/告警（不改主流程语义、不加事务）。**实现（2026-10-03）**：实现偏离立项字面口径——改为按**已知 chunk id `fetch` 精确回查**（立项原写“按 fileId 回查条数”，但 SDK `query` **无 offset、topk 上限 100** ⇒ 单文件 >100 chunk 时按 filter 计数永久失真）；新增 `VectorStoreService.countExisting` + `IndexingServiceImpl.verifyIndexed`（不符仅 `log.warn`、异常自吞、不改主流程语义）+ `IndexingPostVerifyTest` 3 用例；期望值取全部非空 chunk id（非 `successCount`，**有意为之**——用 `successCount` 会被 B-118 式乐观计数蒙蔽）。**门禁**：`mvn -o test` **243/0/0**（基线 240+3）· 评审无 high（PASS with nits）· 验证含独立证伪（既有用例未 stub 即默认返回 0 仍通过，证实“不符不阻断”）。**未验证**：真实 DashVector `fetch` 语义、端到端索引路径（integration 组默认排除）。详见 docs/sprint.md「本轮迭代留痕（B-122 索引后校验护栏）」。优先级 P2。
-->


- [ ] B-123 **知识树 AI 生成节点减幻（锚定不变式 + 血统分级标记 + 忠实度反向验证）**：**已立项（2026-10-03 · PO 拍板登记，本轮不开工）**。背景=产品定位讨论（对比 NotebookLM / Study-Mate / good-learning-skill）确认本项目差异点=「树从文档真实结构解析、节点锚定 chunk、可证据回溯」，但无结构/松散文档场景仍需 AI 生成或补充节点，幻觉风险真实存在；目标口径修正=不做「基本没有幻觉」，做「**幻觉不可隐藏（锚定 + 血统标记）且可自动检测（反向检索验证）**」。方案三条：① **锚定不变式**——AI 生成节点必须携带 chunk 区间指针（复用 outline 节点 offset/path 机制），不锚定任何原文区间的悬空节点拒绝入库；② **血统分级**——结构良好 md=纯解析（零 AI）/ 松散文档=解析骨架 + AI 补节点标题（grounded 概括，只组织不扩充）/ 无结构 pdf=AI 切分区间 + AI 起标题，且后两档节点显式标记「AI 生成」血统（前端视觉区分，用户可辨）；③ **忠实度反向验证**——节点标题 embed → 向量检索 → 检查 top-k 是否命中该节点锚定的 chunk 区间，不命中进「待人工确认」队列，复用 Sprint 8 eval 基建做成自动化回归而非肉眼抽查。**真正硬骨头=无结构 pdf 的区间切分**（切分烂则后续概括建在错误地基上），若动工应先于/并行于本项单独设计。优先级 P1（B-114 知识树主线的质量护栏；执行顺序建议排在「无树 vs 有树」基线对比之后）。

  - **可行性讨论留痕（2026-10-03 · 三视角评审 + 红队质疑，两轮）**：
    - 第一轮（技术承接 / 架构契合 / 成本三代理并行）：①锚定不变式最易承接——复用 `OutlineNodeEntity` 的 `sourceStartOffset/EndOffset` 锚点 + `knowledge_outline_chunk` 关联，改动 2-3 文件、复用现有 chunk 关联则零 DDL；②血统分级改动面最大——血统字段需 DDL + Mapper XML / VO / 前端契约 5-7 文件；③反向验证可复用 `RetrievalQualityEvalTest` 的 `retrieveTopK()` 与 chunk 级命中判定，3-4 文件不必然动 DDL。架构判定：树图分工/B-114 门槛「契合」；「先保持后扩展」须排在 Sprint 9「有树 vs 无树」基线对比之后；三职责不得塞进 `OutlineIndexService`（拆：AI 生成走独立适配层 / 锚定校验在入库层 / 反向验证挂 eval 侧）。
    - 第二轮（红队 5 条修正）：**成本重估**——按项目计价参数（DeepSeek 输入 1.5 / 输出 4.5 元每百万 token）单次补标题调用约 0.002 元，全量 370-1110 节点约 **1-20 元**，成本非约束（第一轮「数百元」高估约两个数量级，不值得为省成本做设计妥协）；**③「用尺子量尺子」逻辑循环**——验证器依赖待验证的向量检索（dataset 仅 18 用例、无 ground truth 支撑阈值），降级为 rebuild 时抽样体检，先积累忠实度分布再定阈值，不做阻断门禁（沿用 Sprint 8「先观察后定阈值」模式）；**①在 AI 生成路径不存在前是死代码**——①②绑定交付，②动工时①才有意义；**②场景驱动存疑**——生产 74 文件全为结构良好 md、无结构 pdf 建树需求为零，且血统字段 DDL 踩 B-114 门槛红线，改为条件触发（触发=第一个真实无结构文档建树需求，或 B-105 .doc 立项时合并评估）；**「待人工确认队列」= 死信队列**——个人项目无运营人力，降级为树 UI「低忠实度」标记 + 浏览时顺手确认，零新增表。
    - **收敛口径**：基线对比前完全不动工；②+①绑定、条件触发开工；③以抽样体检形态随②上线；成本非约束；职责按「AI 适配层 / 入库校验层 / eval 侧」三处拆分。

    - 第三轮（PO 拍板 · 2026-10-03，触发条件再讨论）：R4「触发=第一个真实无结构文档建树需求」**不可操作**（需求沉默不可观测；74 文件全 md 属历史路径依赖而非产品判断——学习资料天然格式分布 pdf 占大头），改写为**可判定信号清单（任一命中 → ②+① 绑定开工；均不命中 → 持续挂起）**：**S1 硬信号**=`knowledge_file` 出现首个 `fileType=pdf` 且 SUCCESS 的文件（DB 一查即知）；**S2 体验信号**=真实学习流程中使用 pdf 资料且检索/导航吃力（「真实用户视角走查」口径）；**S3 质量信号**=eval 数据集含 pdf 用例后其 recall/MRR 显著低于 md 基线。**③解绑**为独立任务 **B-124**（对现有 md 树即可跑，兼有解析链路回归体检价值，不依赖 pdf 场景；本条覆盖第二轮收敛口径中「③以抽样体检形态随②上线」的表述）。**S3 前置**：Sprint 9 eval 数据集顺手补 2-3 个 pdf 标注用例（只加用例、不做 AI 建树），使 S3 信号自 Sprint 9 起持续在线（已同步登记至 docs/sprint.md 下一步预告）。
<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] B-124 **树节点标题忠实度抽样体检（原 B-123③ 解绑 · 2026-10-03 PO 拍板）**：**已立项，独立小任务，不依赖 pdf 场景**。范围=对现有 md 树抽样跑「节点标题 embed → 向量检索 → top-k 是否命中该节点锚定的 chunk 区间」，输出忠实度分布统计，**不做阻断门禁**（先观察后定阈值，沿用 Sprint 8 模式）。双重价值：① 为 B-123 的 AI 生成节点（②+①）积累验证器数据与阈值依据；② 对纯解析树做**解析链路回归体检**——`StructureAwareSplitter` 改动 / chunk 重切后标题-区间关联可能失配，本项可暴露漂移。实现=复用 `RetrievalQualityEvalTest` 的 `retrieveTopK()` 与 chunk 级命中判定（约 3-4 文件、零 DDL）；短标题假阳性与 paraphrase 假阴性按红队 R2 预案处理（最小标题长度过滤 + 语义相似度阈值而非精确匹配）。量级约半天。优先级 P2，可任意 Sprint 插队。 **闭环（2026-10-04）**：新增 e2e 评测类 `TitleFidelityEvalTest`（1 新文件、零 DDL、未改任何生产文件、未加 Mapper 方法）——注入固定结构化样例（多级 H1/H2/H3 + 明确正文）走真实管线 `KnowledgeService.createNote`（建 chunk + 向量）→ `OutlineIndexService.indexFile`（建树 + 节点↔chunk 关联，与生产同源），对「标题长度 ≥ 4 且有锚定 chunk」的节点跑 `retrieveTopK(title)` 取 top-5，命中 = top-5 中任一 `chunkId` 落于该节点锚定 chunkId 集合（语义检索判定，非精确串匹配）；输出总体忠实度 + 标题长度分桶（<8 / 8-15 / ≥16）命中率 + 跳过计数 + 未命中清单；**不设阈值门禁**，仅防静默空跑断言（待检节点数 > 0）。**门禁** `mvn -o test` **257/0/0**（e2e 组默认排除，不计入默认门禁）。**独立评审 PASS with nits**（无 high/medium）、**独立验证 VERIFIED**（257/0/0 复现）。**已明示局限**：`StructureAwareSplitter` 给每 chunk 前置所属标题，title 查询与锚定 chunk 首行字面重叠，经 BM25 路放大自命中 ⇒ 总体偏乐观；本项定位为「解析链路自洽体检 + B-123 验证器基线」，不宣称独立语义忠实度。**未 commit / 未 push / 未部署**（PO 保留拍板权）。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] B-125 **长期记忆向量写入/删除静默吞错（B-117 同源债 · 评审第 1 项）**：**已立项（2026-10-03 · PO 拍板「按建议」，本轮不开工）**。问题=`LongTermMemoryServiceImpl` 三处同源：① `remember()` 写入后只判顶层 `isSuccess()`，逐条 `DocOpResult.code` 不校验（与 B-117 静默吞错同模式）；② `governBeforeWrite()` 的 `collection.delete()` 结果完全不看；③ `DEFAULT_DIMENSION=1536` 为 B-102 维度错配历史遗迹（实际 1024，仅 describe 失败兜底分支可达，属死代码）。**修复形态（与 B-117 的关键分歧）**：长期记忆是降级路径（类注释明确「写入失败不影响主流程」），不能照搬 B-117 的「upsert+抛异常」（会炸掉对话链路）；正确形态=**逐条校验 + `log.warn`(含 code/id) + 不抛**——降级≠无观测。**范围（1 文件 2 处）**：`remember()` 写入 + `governBeforeWrite()` 删除各补逐条校验 warn。**不做**：insert 不改 upsert（时间戳主键无 B-117 的复用冲突根因，最小变更面）；1536 清理不夹带（留本条③独立处理）；不引入失败计数 metric（个人项目过度设计）。**测试策略（诚实局限）**：mock `DashVectorCollection` 单测覆盖「顶层 success + 单条 code≠0」时 `remember()` 正常返回（降级语义保持），观测性仅 warn 日志、无行为断言点，评审靠 code review 补位。量级约半天，纯观测性增强、零行为变化。优先级 P1（评审排序第 1 的同源债）。B-117 跟进清单第③项（`LongTermMemoryServiceImpl:124`）与本条合并跟踪。 **闭环（2026-10-04）**：① `remember()` 写入顶层成功时逐条校验 `DocOpResult.code`，有失败条 `log.warn`（含失败条数 / 首个失败 id / code / message）；② `governBeforeWrite()` 接收 `collection.delete()` 返回值，顶层失败 warn + 逐条失败 warn；两处**只 warn 不抛**（降级语义保持、零行为变化）。`insert` 未改 `upsert`、`DEFAULT_DIMENSION=1536` 未动（本条 ③ 仍留独立处理）。**门禁** `mvn -o test` **257/0/0**（基线 255+2）。**新增测试** `LongTermMemoryServiceImplTest` 2 用例（mock `DashVectorCollection`；用例A 写入逐条失败降级、用例B 治理删除逐条失败降级，均断言不抛 + 捕获 warn）；**负向对照**（`git stash` 还原修复前）**2/2 FAIL** → 复原 **2/2 PASS**，断言承重。**独立评审 PASS with nits**（无 high/medium；low 3 项判本轮不改）。**夹带**：仅 1 改 1 新。**未验证**：真实供应商逐条失败路径本地不可确定性复现（集群白名单限制）；纯观测性改动、无用户可见行为变化。**未 commit / 未 push / 未部署**（PO 保留拍板权）。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] B-126 **deleteByFileId 逐条删除校验 + 修复「删除版假成功」（B-117 跟进④ · 评审第 2 项）**：**已上线（2026-10-03，commit `ab96ca6` + `4843ce5`）**。问题（时序推演确证）=`VectorStoreServiceImpl.deleteByFileId` 删除响应只判顶层 `isSuccess()`（L216-222），逐条 `code≠0` 被吞；且 `totalDeleted += ids.size()` 乐观计数把失败条也计入（L223）+ 末页早退条件 `ids.size() < pageSize`（L226）→「顶层 success + 部分逐条失败」时循环提前退出、`log.info` 假报「已清理向量, count=N」、失败条目永久残留为孤儿向量——即 `IndexingServiceImpl` 假成功的删除版。缓解=B-117 后写入改 upsert，孤儿向量不再产生 Duplicate Key（危害降级为空间占用+检索 topk 槽位噪音），严重度中等。**方案（1 文件 1 方法 ~15 行）**：① 删除响应逐条校验统计 `failedCount`，`totalDeleted` 只加成功数；② 末页早退条件改为 `ids.size() < pageSize && failedCount == 0`，有失败继续循环（失败条下轮 query 天然重试——query 驱动循环即删除侧自带回查闭环，无需 B-122 式额外护栏）；③ 兜底不变：`maxRounds=50` 触顶 warn、外层 catch 降级语义保持（级联顺序 MySQL 先删/向量最后删，抛异常有害：用户重试 404、孤儿失去清理入口）、顶层失败维持 return。**测试**：mock `DashVectorCollection`，「顶层 success + 1 条 code≠0」→ 断言循环重试而非早退、`totalDeleted` 不含失败数（有行为断言点，可测性优于 B-125）。量级半天。优先级 P1。与 B-117 跟进④合并跟踪。 **闭环（2026-10-03）**：① 新增 `countFailed` 逐条统计 `DocOpResult.code != 0`（1 业务文件 1 新私有方法）；② `totalDeleted` 只加成功数；③ 末页早退改为 `ids.size() < pageSize && failedCount == 0`（有失败继续循环，失败条下轮 query 天然重试）；④ 兜底不变（maxRounds/maxTotal 触顶 warn、顶层失败 return、外层 catch 降级）。**门禁** `mvn -o test` **255/0/0**（基线 253+2）。**单测** `VectorStoreDeleteRetryTest`（mock `DashVectorCollection`）2 用例：末页部分失败断言 query/delete 各 2 次（修复前 1 次）、持续失败断言 delete 50 次且不假报「已清理向量」；**负向对照**（临时还原修复前代码）**2/2 FAIL** → 断言承重。**独立评审 PASS with nits**（无 high；medium=`countFailed` 对 `output==null` 返回 0 属既有契约假设；low=逐条结果少于 ids 时乐观、`times(50)` 与 `maxRounds` 强耦合、日志文案无消费方，均判本次不改）。**未验证（如实标注）**：真实厂商 DashVector 路径未跑 —— 本机公网 IP 不在集群白名单（SDK gRPC `Cluster whiteList validate fail`；REST 控制面正常），PO 拍板「接受现有证据收口」。 **真实 HTTP E2E 补验（2026-10-03 晚）**：DB 造一次性用户（未开注册）→ 建库/上传 .md/索引 SUCCESS/删除文件，日志 `本批=16, 成功=16, 失败=0, 累计删除=16` + `已清理向量 count=16`，DashVector 残留 0；收尾清库清用户，终态恢复基线（user 34 / knowledge 15 / file 74 / chunk 1131 / 向量 1131）。未验证项①闭环。**真实「部分成功混合批」补验（2026-10-04）**：30 个临时 victim + 短周期 churn（错峰并行）→ app 第 1 批 `本批=100, 成功=96, 失败=4, 累计删除=96`（失败不计入累计、未早退），第 2 批 `本批=35, 成功=35, 失败=0, 累计删除=131`，`已清理向量 count=131`；收尾清净、终态恢复基线（user 34 / knowledge 15 / knowledge_file 74 / knowledge_chunk 1131 / 向量 1131，已独立复核）。⇒ 项②闭环，**B-126 未验证项清零**。
-->


<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] B-127 **DTO 参数校验前移（`@Valid` + 约束注解 · 评审接口设计项）**：**已立项（2026-10-03 · PO 拍板，待排期）**。问题=`KnowledgeAddDTO` / `KnowledgeUpdateDTO` / `NoteDTO` 无约束注解，Controller 入参无 `@Valid`，参数校验全压在 Service 层（手写 `StringUtils.hasText` 判断），边界校验未前移到 DTO。范围=上述 3 个 DTO 补 `@NotBlank`/`@Size` 等注解 + 对应 Controller 方法加 `@Valid`；同轮顺手=`KnowledgeController` / `GraphController` 缩进格式化（评审低项，纯可读性，不改逻辑）。**关键前置（实现时必查）**：`GlobalExceptionHandler` 是否已兜底 `MethodArgumentNotValidException`——未兜底则 `@Valid` 失败会返回 Spring 默认 400 响应，破坏「HTTP 200 + body code:500」统一契约，须同轮补上并转 `BusinessException` 口径；测试需含负向对照（空标题/空笔记 → 断言 body code 而非 HTTP 状态码）。量级约半天。优先级 P2。 **已闭环（2026-10-04）**：新增 `spring-boot-starter-validation`（连带 hibernate-validator 8.0.1.Final + jakarta.validation-api 3.0.2；**离线前必须先联网构建一次才能拉取**）；`KnowledgeAddDTO`/`KnowledgeUpdateDTO`/`NoteDTO` 补 jakarta `@NotBlank` 与 `@Size`（title 200 / category 50 / 笔记标题 255，对齐 `docs/schema.sql`），`KnowledgeController` 三端点加 `@Valid`（并 `createNote` 改 import + 类内缩进格式化，零逻辑改动；`GraphController` 本就规范**未动**）；`GlobalExceptionHandler` 新增显式 `MethodArgumentNotValidException` 兜底（取首个字段 message、`log.warn`，**契约实测仍为 HTTP 200 + body code:500，未退化为 400**）；**Service 层手写校验原样保留**（纵深防御）。新增 `KnowledgeDtoValidationContractTest`（13 例，standalone MockMvc + `setControllerAdvice`，负向用例 `verify(service, never())` 证校验确在 Web 层生效、`$.message` 断言锁定显式 handler 而非兜底「系统异常」）。门禁 `mvn -o test` **270/0/0**（基线 257 + 13）；独立评审 PASS with nits（无 high，medium 测试覆盖缺口已补 4 例）+ 独立验证 VERIFIED（`dependency:tree` 证实 provider 在 classpath）。**行为变更（留痕）**：`PUT /api/knowledge/{id}` 由「允许空 title/content」收紧为拒绝；已核前端唯一调用方 `EditKnowledgeDialog.vue` 与 note 两处调用方恒发完整字段，后端测试均直连 Service → 不破坏现有调用方。**未验证（如实标注）**：未部署、无生产 HTTP 端到端实测（仅 standalone MockMvc）、integration/e2e 组未跑。**未 commit / 未 push**（PO 保留拍板权）。
-->

- [ ] B-128 **格式白名单 4 点联动收敛（记账 · 评审原则权衡项）**：**已立项（2026-10-03 · PO 拍板登记，条件触发不开工）**。问题=新增一种文件格式需 4 处联动修改：① `ParserFactory.getParser()` 的 `endsWith` if/else 分派、② `FileServiceImpl` 上传白名单硬编码 `pdf/docx/md`、③ `DocumentServiceImpl.indexOutlineIfMarkdown()` 的 `.md` 判断、④ `OutlineIndexServiceImpl.isMarkdown()`——漏改任何一处即产生「能上传但解析失败/有树无解析」断点。**当前刻意不收敛**（评审结论）：3 种格式无近期扩格式需求，if/else + 硬编码白名单是合理取舍，改注册表反而增加间接层。**触发条件**：真实新增第 4 种格式（如 B-105 `.doc` 立项）时，先把 4 点收敛为单一事实源（`ParserFactory` 暴露 `supportedExtensions()`，白名单与 outline 判断从它派生），再动格式支持。与 B-123 同属「条件触发」型记账项。优先级 P2。
<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] B-104 **已闭环（2026-10-03）** 列表服务端分页（**已实现 + 独立评审 PASS with nits（1 medium 已修）+ 独立验证 VERIFIED；**已 commit/push（`bfd1533` 代码 + `259b030` 文档）并部署上线（2026-10-03，回滚点 `/opt/aikb/app.jar.bak-20261003-pre-b104`，线上 `verify_deploy` 3/3 PASS、health UP）**）：**新增独立分页端点**（旧接口零改动）`GET /api/knowledge/page?page&size&keyword&category` + `GET /api/file/page/{knowledgeId}?page&size`；知识列表 keyword（命中 title/content）/ category **筛选下沉服务端**；护栏 page 默认 1 / size 默认 10 / **上限 50**（对齐 `admin/users`）；响应 `{total,page,size,list}`。**为何独立端点**：`/tree` 建树与「AI 回答存为笔记」下拉本质需要全量，把旧响应体改成分页对象会直接打挂它们。**改动**：10 改（2 Mapper + 2 XML + 2 Service 接口/实现 + 2 Controller）+ 4 新（2 VO + 2 测试）。**门禁**：默认全量回归 `mvn -o test` **249/0/0**（基线 243 + 6）；真实路径（本地 MySQL，只读）集成实测 5/0/0（`Skipped=0`）。**评审**：1 medium 已修（极端 page 下 `(page-1)*size` int 溢出成负 OFFSET → offset 改 `long` 运算 + 补边界单测）；低项留痕（`LIKE` 无 `ESCAPE`、新旧端点顺序可能不同、两 Service 重复常量）。**已闭环补充（2026-10-03 前端接入轮）**：`List.vue` 已切服务端分页（commit `7e13477` + 留痕 `7723b38`），并通过真实 HTTP 端到端 17/17 + 真实浏览器 8/8 实测；**前端 dist 已部署上线**（回滚点 `/var/www/aikb.bak-20261003-223104-pre-b104fe.tar.gz`）。分类下拉仍需全量接口，已另登记 B-130。详见 docs/sprint.md「本轮迭代留痕（多 agent · 2026-10-03 · B-104 列表服务端分页）」。
- [x] B-129 **分页 offset int 溢出同源债（B-104 评审发现 · 2026-10-03 登记，条件触发）**：`AdminServiceImpl.users`（L109）与 B-104 同源写法 `(safePage - 1) * safeSize` 为 **int 运算**，page 极大时溢出为负 OFFSET → MySQL 报错 → 通用 `Exception` 分支返回 `code:500 系统异常`（非越权/非注入，纯误报）。B-104 新端点已修（offset 改 `long`），**管理端沿用未改**（避免 B-104 夹带）。**触发条件**：下次改动 `admin/users` 分页（新增筛选/排序等）时顺手收敛为 `long`；或线上出现入参 page 异常大的 `code:500 系统异常` 时立即修。**已闭环（2026-10-03）**：offset 改 `(long) (safePage - 1) * safeSize`（`AdminServiceImpl.users`）+ `AdminMapper.selectUsers` 形参 int→long + 新增 `AdminUserPaginationTest`（负向对照承重：int 版溢出为 `-20` 则 verify 不命中/NPE 必失败）；`mvn -o test` **253/0/0**；真实 HTTP `GET /api/admin/users?page=2147483647&size=10` → **HTTP 200 + body `code:200`**（不再 `code:500 系统异常`）；独立评审 PASS with nits（无 high/medium）+ 独立验证 VERIFIED。**未 commit / push / 部署**（PO 保留拍板权）。**已部署上线（2026-10-03 22:55，PO 拍板后）**：jar sha256 `88a86559…`；回滚点 `app.jar.bak-20261003-225348-pre-b129b130` 与 `aikb.bak-20261003-225602-pre-b129b130.tar.gz`；线上 `verify_deploy 3/3 PASS`（详见 `docs/sprint.md` 本轮迭代留痕「部署上线」小节）。
- [x] B-130 **知识列表分类下拉仍依赖全量接口（B-104 前端接入取舍 · 2026-10-03 登记，条件触发）**：知识列表已改服务端分页，但分类是自由文本、下拉候选值需全量 distinct 聚合，故 `List.vue` 仍调用 `getKnowledgeList2()`（`GET /api/knowledge`，全量含 content）**仅用于生成分类选项**，每次进入列表页与增删后各多拉一次全量。属既定取舍（非缺陷），**触发条件**：知识条目量增长到该全量请求明显拖慢列表页首屏，或列表页带宽/耗时成为瓶颈时，新增 `GET /api/knowledge/categories`（`SELECT DISTINCT category WHERE user_id = ?`，只返回字符串数组）替换 `loadCategories` 的数据来源。**已闭环（2026-10-03）**：新增 `GET /api/knowledge/categories`（Controller → Service（按 `UserContext.getUserId()`）→ `KnowledgeMapper.selectDistinctCategoriesByUserId`，SQL `SELECT DISTINCT category WHERE user_id = #{userId} AND category IS NOT NULL AND category <> '' ORDER BY category`）+ 前端 `getKnowledgeCategories()` 与 `List.vue.loadCategories` 切换（**`getKnowledgeList2` 保留**，`Tree.vue` / `SaveAsNoteDialog.vue` 仍需全量；`List.vue` 无 `fetchAllList` 残留）；`mvn -o test` **253/0/0** · `npm run build` exit 0；真实 HTTP 端到端 VERIFIED（基线 `[]` → 建 `B130VERIFY` → 复调出现「证 XML statement 真绑定」→ 删除回落 `[]`；无 token 401；`/knowledge/page`、`/knowledge/{id}` 未受影响）；独立评审 PASS with nits（无 high/medium）。**未 commit / push / 部署**（PO 保留拍板权）。**已部署上线（2026-10-03 22:55，PO 拍板后）**：jar sha256 `88a86559…`；回滚点 `app.jar.bak-20261003-225348-pre-b129b130` 与 `aikb.bak-20261003-225602-pre-b129b130.tar.gz`；线上 `verify_deploy 3/3 PASS`（详见 `docs/sprint.md` 本轮迭代留痕「部署上线」小节）。
-->


## P2（低优先，维护期不新开功能线）
- [ ] B-105 .doc 老格式上传支持
- [ ] B-106 统一 HTTP 连接池
- [ ] B-107 知识可视化（Obsidian 风格,9/15 晚 PO 提出升级方向）——分三档 MVP,按投入递增;**L1+L3 已完成（9/16 / 9/21）,仅剩 L2 反链**:
<!-- 已完成或已被后续交付取代；历史原文保留。
  - [x] **L1 树(9/16 完成)**: /tree 路由 + el-tree 懒加载两级树(知识条目→文件,复用 /knowledge 与 /file/list 接口,零后端改动),文件节点带状态标签(PROCESSING/SUCCESS/FAILED),点击直达知识详情;顺带品牌化:app.name=盐集 Distilled、index.html 标题、i18n zh/en。vue-tsc+vite 构建过,152 回归绿
-->

  - **L2 反链（~1d）**: "反向链接"——chunk 被哪些 AI 回答引用过的溯源面板(数据现成:SearchResult.chunkId/ChatResponse 引用链路),对应 Obsidian Backlinks
<!-- 已完成或已被后续交付取代；历史原文保留。
  - [x] **L3 网图(9/21 完成)**: /graph 路由 + ECharts 5.6.0 力导向(Obsidian 风格)。边方案实际落地=**文件级向量相似边**(原计划共引边——chat references 未落库(B-110 未做)、DashVector 存量为 chunk 级近邻查询拿不到全量,改为文件名+首切片 500 字做 embedding 两两余弦,top-2 邻居+阈值 0.45+pairKey 去重无向边):后端 GET /api/graph(线上实况 68 节点=3 条目+65 文件/158 边=65 结构+93 相似;**DashScope text-embedding-v3 批量上限实测 10 条/请求**,EMBED_BATCH_SIZE=8 分批,embedding 失败降级空相似边图仍渲染)+前端力导向(条目配色分类图例/结构实线+相似虚线随权重/emphasis adjacency 邻居高亮/点击节点详情侧栏跳知识详情)+GraphServiceTest 8 用例;回归 162+integration 21+e2e 10=193 全绿,jar 0f27719c 部署+线上 /api/graph 验证通过。**当前产品分工(9/29)**：知识图独立做总览，知识节点“进入知识树”跳转 `/tree?knowledgeId=<id>`，文件节点可直接查看原文；树和图不再在 `/tree` 内互相切换，桌面/移动导航均保留独立 `/tree` 与 `/graph` 入口，前端导航闭环已发布。
-->

  - 技术备选: AntV G6/D3 更专业但重,MVP 用 ECharts;接口需新增 /api/graph 聚合端点(共引边可 MySQL 聚合 chat 引用记录)
  - 约束: 维持"维护期解锁",若维护期想展示,只做 L1 树(零后端改动)
- [ ] B-108 Python+LangGraph 多 Agent 复刻版（简历方向，独立仓库，不在本仓库 Sprint 内）
<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] B-111 AI 回答渲染美化（9/20 PO 试用反馈「回答格式应该更好看」）**已完工并上线（Sprint 8 · T-1，2026-10-02，提交 `970775d`）**:
  - **已完成**: `frontend/src/utils/markdown.ts` 接入 `highlight.js/lib/core` + 12 语言按需注册 + `marked.use({renderer.code})` 覆写代码高亮；`Chat.vue` / `Detail.vue` / `FilePreview.vue` 就地增强 `.markdown-body` / `.markdown-preview` 排版（表格/引用块/标题层级/行距）；DOMPurify 白名单零改动；`renderMarkdown` 签名与三个调用点零改动
  - **证据**: docs/sprint.md「本轮迭代留痕（Sprint 8 · T-1 / B-111）」—— 独立评审 PASS + 独立验证全绿 + 浏览器真实渲染复核全项 PASS；随 Sprint 8 部署上线
  - **未验证项（如实留档）**: 真机/移动端视觉未看；highlight.js 落在应用 chunk 而非 vendor（缓存策略话题，未修）
- [x] B-112 文件在线预览 **MVP 完成(9/21 晚,PO"点击对应位置看原文")**: 后端 `GET /api/file/{id}/content`(作者归属校验同 getFileById 口径;OssService 新增 getContent,key 解析与 delete 共用,**5MB 上限防大文件拖垮 2C2G**;md 按文件名后缀返回原文,pdf/docx content=null——contentType 因浏览器而异不可靠);前端 FilePreview.vue 抽屉(renderMarkdown/DOMPurify 管线复用)+三处入口(树文件节点点击/图谱侧栏"查看原文"/文件列表预览按钮);FileContentTest 6 用例;默认 168+integration 21+e2e 10=199 全绿;线上 jar 12e7adc3 实测 4/4(md 原文/越权拒/不存在报错/匿名 401)。pdf/docx 二进制渲染不在 MVP(返回元信息由前端提示)
  - **现状实锤**: FileController 仅 upload/GET {id}/GET list 三端点——**无内容/下载端点**；前端 Detail.vue 与 FileListPanel.vue 零预览/下载入口，上传后内容黑盒
  - **MVP（~2-3h）**: 后端 `GET /api/file/{id}/content`（校验作者归属==当前用户，返回原始 md 文本）+ 前端 Detail 抽屉 renderMarkdown 展示——**md 文件直接复用 B-111 渲染管线，教材 11 章全是 md，学习场景立即可用**
  - **扩展**: pdf 浏览器原生 inline 预览（Content-Type: application/pdf，~1h）；docx 用 docx-preview 前端库（单独评估，暂缓）
  - **协同**: 预览页是 B-110 知识跳转的天然落点（跳转到章节片段→高亮 chunk）；安全上已有 JWT+作者校验覆盖，教材版权内容仅限本人账户可见（符合"不进 git/不外泄"红线）
  - 依赖: 先做 B-111（渲染），预览直接受益
-->

- [ ] B-111 后续核验仍需实机检查聊天回答排版及实际网络表现。知识树和图谱已调整 Markdown 按需加载，并按正式分包实测初始 JS 大小，预览已通过桌面和移动视口验证。[预览验收](plans/20261102-preview-render-loading.md)

- [ ] B-112扩展（暂缓）：PDF浏览器内嵌预览、DOCX二进制预览仍待单独评估；Markdown预览MVP已完成。

- [ ] B-113 聊天管线合并（9/21 晚 PO 看完 Agent 模式链路图后提出"要不要直接合并,感觉有点那啥了";**PO 拍板:先记 backlog,现在不动**）:
  - **现状三差异（= 合并的真实门槛,不是删个开关那么简单）**: ①普通=真流式逐 token 打字机,Agent=非流式循环跑完一次性吐全文——直接全走 Agent 会**所有消息失去打字机效果**;②联网:普通=用户开关注入上下文,Agent=web_search 作为工具由模型自决;③成本:普通 1 次 LLM 调用,Agent 1~6 次+每轮 prompt 都背 5 个工具 schema
  - **彻底合并方案（~半天+全量回归+部署）**: ①FunctionCallingService 流式化——第一轮无 tool_calls 即边生成边吐 token,有工具调用则执行后继续循环;②去掉 Agent 开关,所有消息走 ReAct 循环,模型自主路由(普通 RAG 退化为"第 1 轮不调工具"的特例);③ChatController 分支/Chat.vue 开关/locales 清理;④199 全量回归+部署验证
<!-- 已完成或已被后续交付取代；历史原文保留。
  - **轻量去重（10min,可先行单独做）**: streamAsk / streamAskWithAgent 开头 5 行(检索+历史+记忆+拼 Prompt)抽私有方法,行为零变化 · **已完成（T-2, 2026-10-02）**：抽 `buildChatContext` + 私有 record `ChatContext`，独立评审 PASS + 独立验证 `mvn -o test` 222/0/0，行为零变化、无夹带
-->

  - **技术价值**: "一条管线、模型自主路由"叙事优于"两个开关两条管线";流式 ReAct(边调工具边吐字)是 Agent 场景题的加分实现点
  - 约束: 冲刺期聊天主链路 199 全绿是护城河,动它必须整块时间窗

<!-- 已完成或已被后续交付取代；历史原文保留。
## 已完成
- [x] B-000 前端 Emoji 清理 `65792fd` 部署+线上验收（2026-09-15,3/3 PASS,回滚点 bak-20260915-emoji）
- [x] B-000 移动端智能问答体验发布（2026-09-12,5e617a0）
- [x] B-000 后端默认回归恢复全绿 152/152（2026-09-15,70e1408）
- [x] B-000 DashVector 新免费集群恢复+27 切片重建（2026-09-12）
-->


- [ ] B-109 URL 导入（import-url，9/20 PO 提出，覆盖两形态）:
  - **形态①直链文件**（GitHub raw .md/.pdf 等可下载 URL）: 新增 `POST /api/file/import-url`，后端 HttpClient 下载字节流 → 复用 Parser→StructureAwareSplitter→向量化全流水线（~1-2h）
  - **形态②网页正文**（在线教程/文档站）: jsoup 去 nav/footer 正文提取 + 转 md 再入库（+2-3h）
  - **SSRF 防护（必做，攻防套件 +1）**: scheme 白名单 http/https、解析目标 IP 拒绝私网段（127.0.0.1/10.x/172.16.x/192.168.x/169.254.169.254）、重定向逐跳校验、下载大小上限（建议 20MB）、复用 PROCESSING 状态机异步处理
  - 拆分: PR1=直链+SSRF（含攻防用例），PR2=网页提取；各配 mvn test 全量回归（改代码铁律）
  - 技术价值: 知识库数据接入是 RAG 产品标配问点（仅文件上传偏薄）; SSRF 攻防是云安全高频题——feature+安全双向加持
  - 依赖注意: 章节树/结构感知对 md 有效，PDF 提取为裸文本; 教材类版权内容仅走线上库，永不进 git

<!-- 已完成或已被后续交付取代；历史原文保留。
- [x] B-110 知识跳转（9/20 PO 提出，灵感:MC 任务 mod"缺什么→左键看怎么获得"）:
  - **交互**: 阅读文档/AI 回答时选中文本 → 指令创建跳转超链接（**仅选中部分标蓝**，非全文自动链）→ 点击跳转到知识库中解释该概念的章节/片段并高亮
  - **MVP（~3-4h，零 AI 参与，防幻觉最稳）**: 选中文本 →"在知识库定位"按钮 → 复用现有 RAG 混合检索（选中词当 query）→ 命中则跳 Detail 页 + 滚动定位高亮 chunk。目标永远来自真实检索结果 **〔Sprint 10 落点修正（PO 2026-10-04）：chunk 属文件、Detail 页不渲染文件正文 ⇒ 落点改为命中文件原文预览 `FilePreview` + 滚动定位高亮；详见 docs/sprint.md Sprint 10〕**
  - **进阶（+2-3h）**: AI 回答输出标记语法（如 [[概念]]），前端渲染蓝链；点击后端检索定位。**防幻觉铁律: 链接目标 chunk 必须来自真实检索，AI 只负责"判断哪些词值得链"，绝不许 AI 编造目标**
  - **定位实现**: chunk 级锚点——优先给 StructureAwareSplitter 补 offset 元数据（+1-2h）；或前端全文字符串匹配（chunk 有 overlap 需处理）
  - **一鱼两吃**: 跳转关系落库 = B-107 L3 网图天然需要"边"数据（节点=chunk，边=跳转/共引），做了 B-110 等于给 L3 铺路
  - **技术价值**: 需求来源故事极鲜活（MC 玩家视角的产品思维）;"RAG 检索当跳转定位器"是把检索复用到非问答场景的架构思考; 与 Obsidian 双链/Wikipedia 内链类比可展开
  - 约束: 投递收口后解锁（PO 9/20 意向,量级 MVP 半个开发日）
  - **Sprint 10 已收口并上线（2026-10-04）：后端 POST /api/retrieval/locate + 前端选中定位与原文高亮已实现，评审 PASS、mvn 290/0/0、npm build exit 0；jar `6f36d505…092619`（118,561,573 B）+ 前端 dist `24a91b53…08d568` 已双端哈希一致并原子替换上线（回滚点 `/opt/aikb/app.jar.bak-20261004-pre-b110` + `/var/www/aikb.bak-20261004-pre-b110`），`verify_deploy` 3/3 PASS、启动 0 报错 0 降级；登录态真实浏览器端到端因生产注册关闭、无可用测试账号，按 PO 2026-10-04 拍板记「未验证项」；详见 docs/sprint.md Sprint 10「部署上线留痕」** **移动端体验修复（2026-10-05）**：真机反馈「查看原文 / 查看大纲」点击后 `el-tooltip` 气泡残留 ⇒ 新增 `Tip.vue`（无 hover 设备不渲染 el-tooltip）+ `useHasHover`；预览/大纲抽屉新增「半屏/全屏」用户切换（`useDrawerSize`，localStorage `aikb.drawer.fullscreen`，桌面默认半屏、移动端默认全屏）；纯前端部署（asset `index-D0Djqzph.js`，回滚点 `/var/www/aikb.bak-20261005-101320-pre-mobilefix`），PO 真机实测通过，commit `76082c6`。详见 docs/sprint.md「本轮迭代留痕（多 agent · 2026-10-05 · 移动端 tooltip 残留修复 + 预览/大纲抽屉半屏-全屏）」。
-->

- [ ] B-110进阶（暂缓）：AI回答概念蓝链、跳转关系落库仍未实施；目标必须来自真实检索。字符级精确定位仍按TD-003/TD-008跟踪，历史登录态浏览器端到端未验证项保留。


- [ ] B-114 知识树+检索索引 **〔Sprint 9 已收口 · 2026-10-04：Phase2 标题树路由加权已实现 + 独立评审 PASS with nits + 独立验证 277/0/0；有树 vs 无树上线门槛未达成（召回不变、MRR 轻微回退）→ 开关 `retrieval.tree-boost.enabled` 默认 false，线上零影响；详见 docs/sprint.md 顶部「Sprint 9」及技术债 TD-002〕**（9/24 晚 PO 提案，源自其"知识树+检索索引"学习方法论；**PO+双方 AI 评审一致:作为项目后期特色功能，不打断主线，开工窗口 10 月中/Python demo 之后**）:
  - **提案核心**: 文档→Chunk→知识树（节点含 parent/children/definition/why/mechanism/related_nodes/检索关键词/面试问题索引/场景索引/source_chunks）→用户问题先经索引定位节点→取 source_chunks 融合现有 hybrid 检索→RAG。定位=从"AI 知识库"到"AI 学习型知识库";知识树负责导航定位，Vector Search 负责语义召回，Source Chunk 保证可溯源
  - **五关评审（通过）**: 作者即用户✓(PO 自己用 AKB 学八股,dogfood 成立)/非 devtool✓/让第一个变强✓/JD 有"知识图谱/混合检索"原话✓(9/26 实测修正:GraphRAG 仅社招算法岗/研究院层,RAPTOR 全渠道 0 命中系公司名假阳性)/动机非"练手"✓——几周来首个全过提案;命名纪律:对外叫「标题层级分块+混合检索」,主动放弃 GraphRAG/RAPTOR/层次化检索词
  - **去过时项（9/24 评审砍掉）**: ①B-107 相似度图谱(68 节点/158 边)不再迭代,降级为横向关联素材;其可视化"效果不行"的根因=只有圆点连线无语义,优化方向是改造成 RAG 交互层（搜索→高亮定位节点→节点详情→source 溯源）,不是单纯美化 ②GraphRAG 完整架构过度设计,只读思想 ③"学习路径/复习 Agent"远期冻结 ④LeanRAG/RAGTree 略读;主参考=RAPTOR 层次聚合+结构感知切片
  - **关键技术决策——规则树打底**: LLM 直接从 chunk 抽树必碎片化(同概念多节点/父子矛盾);MVP 走 md 标题层级规则解析出锚定树(=B-109 提到的 StructureAwareSplitter 结构感知;**docx 不在 Phase1 范围**——9/26 实测 WordParser.java:23-27 只取 getText() 丢 Heading 样式,docx 长不出树;层级可从 chunk 正文前缀离线反推回填,铁律=split() 输出逐字节不变+回归测试钉死),LLM 只补 definition/why/mechanism+横向关联,成本降一个量级且树稳定
  - **检索融合铁律**: 树只做路由加权层(索引命中→source_chunks 提权/前置),不动 hybrid(向量+BM25)底座;树检索失败降级回纯 RAG 并打 WARN;上线门槛=RetrievalQualityEvalTest recall@5/MRR 阈值 0.80/0.70(Eval Harness 15/15 测的是工具选择不测检索质量,9/26 修正)+先跑无树基线留档+有树 vs 无树对比
  - **拆阶段**: Phase1 MVP(4-6 晚,9/26 修正——工作面=新表+Mapper+回填脚本+切片器+节点 API+详情 UI+溯源页+全量回归,回归验证单列一晚;开工前置 1h=回填可行性验证:取 1 篇 md 用 OSS 原文重跑 StructureAwareSplitter,产出须与库内 knowledge_chunk 逐条一致)=标题树解析+节点详情+source_chunks 溯源页;Phase2=LLM 语义层+索引挂载;Phase3=Graph View 交互层升级(参考 Obsidian 交互思想不抄界面:点击展开/双击进入/搜索高亮/点击 source 回原文)
  - **当前状态(9/30)**: 已完成纯内存 `MarkdownOutlineParser` 探针及围栏/换行边界修复，并完成 `StructureAwareSplitter` 的最小围栏与换行兼容修复；切片专项 `11/11`、默认回归 `179/179`（Maven 默认排除 integration/e2e）。现有 `split()` 接口、普通段落/句子/硬切行为保持，输出统一 LF；代码围栏伪标题不再开启章节。二次只读语义探针确认围栏/波浪号/CR 已对齐，但多级标题中“无正文父标题是否进入后续 Chunk 上下文”仍未定义：旧 splitter 产出 2 个 chunk，OutlineParser 产出 3 个标题，不能宣称真实库内 Chunk 已一致。当前本地无 mysql CLI/pymysql，未访问数据库/OSS；**语义决策已确定采用 B 方案**：Outline 作为导航层，空父标题不生成空 Chunk，`source_chunks` 只关联真实正文/后代 Chunk，旧 Chunk 与检索语义不变。耦合度评估显示主流程和树/图边界已实际降低，但 FileServiceImpl、标题规则重复、Graph 节点协议仍是热点；下一步优先真实只读语料对齐，不为拆 Service 或统一解析器而重构。当前改动已提交本地 main，尚未 push 到 origin，也未部署线上。
  - **回填可行性实证（Sprint 4 · 2026-10-01 · 只读对账）**: 新增只读探针 `B114BackfillAlignmentProbeTest`（裸 JDBC + OSS SDK，不启 Spring 上下文故不依赖 Redis；`@Tag("integration")` 默认回归排除；只 SELECT + OSS GET）。对本地库筛出 4 个可对账文件（md + file_url 非空 + SUCCESS），用当前 `StructureAwareSplitter(500,100)` 重跑原文与库内 chunk 逐条比对：**file_id=52 上课讲义.md → 0/34 一致**（库内 20 条 `CHAR_LENGTH` 恒为 500，即固定窗口口径；重跑 34 条为结构感知口径）；**file_id=146/148/150 → 各 4/4 全一致**（08-28 创建，结构感知口径）。汇总逐条一致率 **12/46**。**结论：① "与库内逐条一致"作为 Phase1 门槛对存量数据不成立——库内两套口径并存（08-24 固定窗口 / 08-28 结构感知）；② 结构感知口径自身可复现（新批 100% 一致），B 方案（空父标题不生成空 Chunk）在新批数据上成立；③ Phase1 前正确动作是"定义迁移边界"而非"对齐存量"——旧 chunk 与其向量不回填改写，改为新增 Outline 导航层 + source_chunks 关联，与 9/30 已定 B 方案一致。** 未覆盖线上库（1131 条 chunk 口径分布未知，需只读数据通道）。复跑：`mvn test -Dtest=B114BackfillAlignmentProbeTest -DexcludedGroups=e2e -DfailIfNoTests=false`  - **Phase1 后端闭环（Sprint 5 · 2026-10-01 · 已上线 2026-10-01 夜）**: 新增两表 `knowledge_outline_node`（标题树，含 parent_id/node_index/level/title/heading_path/源偏移）与 `knowledge_outline_chunk`（节点↔真实 chunk 关联，双外键 ON DELETE CASCADE），DDL 已追加进 `docs/schema.sql` 且本地库已建表；新增 `OutlineIndexServiceImpl`（先序建树 + 幂等重建 + 顺序对齐关联）+ `OutlineController`（`GET /api/outline/file/{id}`、`GET /api/outline/node/{id}`、`POST /api/outline/file/{id}/rebuild`），并在 `DocumentServiceImpl` 仅对 md 文件追加落库（失败降级 WARN，不影响主链路）。**关联判据实测修正**：`StructureAwareSplitter` 给同节每个 chunk 都前置标题（不只首块），故判据=「标题重复即同节续块；同名新节与续块无法区分时停止关联并打 WARN」；空父标题入树但 source_chunks 为空（B 方案）。证据：专项 `11/11`、默认回归 `200/200`（基线 189 全绿，`split()` 行为零变化）；真实 MySQL 持久化验证（裸 MyBatis 不启 Spring、事务内 rollback）**1/1 全绿**（含级联删空断言；此前误报根因=裸 JDBC 执行 DELETE 不经 MyBatis 一级缓存，修正=断言前 `session.clearCache()`）。**未覆盖**：前端节点详情/溯源页（Sprint 6）、Phase2 检索索引挂载、存量固定窗口批（预期降级为空关联）  - **技术价值**: 设计动机自然——"传统 RAG 只解决找相关文本,学习者还需要层级与关联";比"调了 Embedding API 存了向量库"多一层架构思考;与 B-110 跳转、B-107 图谱形成产品闭环

  - **Phase1 前端闭环（Sprint 6 · 2026-10-01 · 实现+评审+验证通过，未提交未部署）**: 新增 `frontend/src/api/outline.ts`（封装 /api/outline 三端点，TS 类型逐字段对齐后端 4 个 VO）+ `frontend/src/views/knowledge/components/OutlinePanel.vue`（标题树导航 + 节点详情 + sourceChunks 溯源；空态与失败态分离；竞态序号防覆盖；点击溯源卡复用 FilePreview 打开原文）；`FileListPanel.vue` md 文件行新增「查看大纲」入口；`locales/zh.ts`/`en.ts` 文案。多 agent 迭代：Dev → 评审 PASS（2 个低severity 项）→ Dev 修复轮 → 验证 PASS。证据：`npm run build` exit 0 · 2282 modules · 11.95s。**已联调（2026-10-01 夜）**：本地后端 56382 真机 HTTP 验证通过（file/258 nodeCount=4；node 端点 200 + 溯源 1 条 + preview 截断 200 字；rebuild 幂等 data=4；非作者 token → body code:500 权限不足）；集成整组 `28 run / 0 Failures / 3 Errors`（3 个为 DashVector 环境阻塞）。**页面点击路径已通过**：浏览器验证-agent 走 `/knowledge/1408` → `outline_test.md`「查看大纲」→ 标题树 4 节点层级正确（架构 L1/接入层 L2/网关 L3/服务层 L2）+ 节点详情 + 溯源卡「查看原文」打开 FilePreview，8/8 PASS。**已上线（2026-10-01 夜）**：后端 jar `3e2d5d9f…c8377`、前端 dist `88a94ec7…f341`、两表 DDL 已在生产执行（仅新增、执行时 0 行）。**生产实测（2026-10-01 夜补测）**：登录态 `GET /api/outline/file/{id}` → 200 / nodeCount=4、节点详情 200、`rebuild` 幂等 data=4、归属负向 code:500「权限不足」；临时账号与临时知识/文件测后已清理（级联校验 0 行）。

<!-- 已完成或已被后续交付取代；历史原文保留。
## Sprint 8 计划（2026-10-02 定 · 详见 docs/sprint.md）
- T-1 B-111 回答渲染美化（纯前端）· T-2 B-113 轻量去重（行为零变化）· T-3 B-103 element-plus 按需导入 · T-4 检索质量 eval 底座（recall@5 / MRR + **无树基线留档**）
- 特征：全部可回滚、不改检索行为；与 B-116 生产观察期不冲突
- B-114 Phase2（真挂载）顺延 **Sprint 9**，门槛 = 有树 vs 无树对比 + Sprint 8 基线指标

-->

## 技术债（TD）
- TD-001 Outline 归属校验口径重复：`FileServiceImpl.verifyOwnership` 与 `OutlineIndexServiceImpl.verifyOwnership` 各写一份（语义相同，可能漂移）。影响=安全口径一致性；决定=本轮先记，不为此抽公共件重构主链路；触发条件=出现第三处同口径校验，或任一处口径需变更；回滚=无（纯组织性）
- TD-002 B-114 Phase2 树路由加权上线门槛未达成：有树 vs 无树对比中召回不变、MRR 轻微回退（md 无树 0.833/0.861 → 有树 0.833/0.833），实测环境降级（本地 Redis 未起 + DashVector gRPC 白名单拒绝 → BM25 单路），且仅 2 篇文档建出树，敏感度不足。影响=功能默认关闭、线上零影响；决定=本轮不改 hybrid/rerank 语义、保留开关默认 false；触发条件=完整环境（Redis + DashVector 可用）下复跑 eval 出现稳定正收益；回滚=关闭/删除 `retrieval.tree-boost.enabled` 即恢复纯 RAG
- TD-003 定位精度依赖归一化文本匹配（Sprint 10 · B-110）：`knowledge_chunk` 无字符级 offset、`split()` 不产出偏移 ⇒ `overlap`/重复片段可能命中首处；跨 `<img>/<hr>` 等无文本节点场景必降级。影响=定位偏移可能不准；决定=本轮接受降级路径（片段横幅 + 提示）；触发条件=片段重复度高或含图片锚；回滚=去掉 `FilePreview` 的 `locate` 入参与 `utils/highlight.ts`，前端恢复纯预览。
- TD-004 未命中时结果面板闪现（Sprint 10 · B-110）：先开 loading 弹窗、空结果再关并 toast，快网络下可见「弹出即消失」。影响=体验毛刺，无功能错误；决定=本轮先记；触发条件=快网络下体验优化；回滚=无（纯前端）。
- TD-005 i18n key 冗余（Sprint 10 · B-110）：`filePreview.locateSnippet` 已定义未引用。影响=无功能影响（冗余）；决定=本轮先记；触发条件=下次清理 i18n；回滚=无。

- TD-008 定位归一化把字面量 `\n`/`\r`/`\t` 视同空白（Sprint 10 · B-110 · F4 修复引入）：为消除线上「切片字面量 `\n` vs 正文真实换行」不一致，`FilePreview` 归一化对 `\`+(`n`|`r`|`t`) **整对跳过 2 字符** ⇒ 若正文**真的**含这两个字符（如 Windows 路径 `C:\new`、代码块里的 `\n` 示例），匹配区 Range 可能多覆盖 2 字符。影响=高亮范围可能略宽，**不影响「能否定位」**；决定=本轮接受（范围偏差 ≤2 字符），不做字符级偏移改造；触发条件=出现可见的高亮范围错位投诉，或需像素级精确高亮；回滚=去掉两处「字面量转义对」分支，恢复原逐字符归一化（代价：F4 复现）

