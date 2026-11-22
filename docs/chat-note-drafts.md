# 聊天回答保存为笔记的草稿归属

SaveAsNoteDialog 每次打开都有独立会话。保存期间仍可修改目标、标题、正文，也可取消、关闭后选择另一回答。旧写入完成不会把后来编辑或重开的草稿当成已经保存：只有组件仍挂载、认证上下文有效、同一打开会话且目标和原始标题/正文都等于提交快照，才提示成功并关闭。改后再改回快照可正常完成。

写入前同步检查目标和非空标题/正文，并捕获原始字段及目标；发送时仅标题 trim，正文空白保留，来源固定 `ai-chat`。一次驻留组件最多一笔未决写，任何 await 前占锁，关闭重开不释放锁。旧写结束后释放自身 busy，新草稿可由用户明确再次保存。关闭没有撤回已发送写入的含义，不取消 POST、不自动重发，也不承诺不同组件实例之间的写入排序。

成功写在组件和认证上下文仍有效时可发出一次 `saved`，表示原保存已被接受；这不授权关闭不同的新草稿。当前 Chat 没有监听此事件。卸载或认证变化后不发旧成功事件或提示。普通失败沿用共享错误提示，保留草稿和目标供显式重试；当前 401 仍由共享层清认证、跳登录，并触发弹窗认证清理。没有全部旧写错误静默的承诺。

显式登录/退出（含相同 token 的新代次）立即失效并关闭弹窗、清知识选项缓存和目标；卸载解绑认证订阅。列表结果在回填前检查组件存活和完整认证上下文。同认证关闭后仍可填充缓存，同认证非空列表与目标仍在普通重开时保留。列表失败后再次打开可重试，未增加自动刷新、取消或排序协议。普通和 Agent 模式仍从现有回答正文进入，不修改生成、SSE 或父 Chat。

离线逻辑专项：在 `frontend` 运行 `node scripts/test-chat-note-drafts.mjs`，编译实际 SFC 的 script/template，使用真实 Vue 父 props/model、实际 auth/request/knowledge 与真实 Axios adapter，仅替换 UI、存储、router 和网络边界。支持 `CHAT_NOTE_DRAFT_OUTPUT_DIR`，`CHAT_NOTE_DRAFT_SOURCE_BEFORE` 可指向含 `frontend/src/...` 的原字节树重放 RED；输出 `RESULT N passed; M failed`。临时 Axios response hook 覆盖共享层已经解包后发生认证变化/卸载的消费者守卫，退出时移除 hook 和编译产物。

浏览器专项：在仓库根运行 `node scripts/verify-chat-note-drafts.cjs`，配合隔离安全 Vite 与合成同源 API。支持 `LEARNING_SMOKE_BASE_URL`、`PLAYWRIGHT_OUTPUT_DIR`、`PLAYWRIGHT_EXECUTABLE_PATH`、`NODE_PATH`。桌面及 375px 均从两组真实 Chat 历史回答按钮进入，通过真实 ElSelect、输入、保存、取消重开另一回答、Agent 模式切换验证草稿保留和再次明确保存；校验完整 POST 路径、标题 trim、正文空白与来源。所有外域与未知 API 拒绝，禁止 service worker，不发聊天/Agent 生成请求；结果含生产 SHA、视口检查、请求、异常与浏览器关闭收据。
