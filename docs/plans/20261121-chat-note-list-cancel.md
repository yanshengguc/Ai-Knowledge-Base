# 聊天存为笔记弹窗目标列表读取取消、竞态与生产预填时序

2026-11-21 复现，同日本机验收。

## 复现

1. `frontend/src/views/chat/components/SaveAsNoteDialog.vue` 首次打开弹窗拉取目标知识库列表时调用 `getKnowledgeList2()` 未传 `AbortSignal`，离开聊天页（`onBeforeUnmount`）或换号/退出（`onAuthChange`）不会中止在途 `GET /api/knowledge`，迟到的 500/401 响应会在目标页弹错或误登出；首次列表尚未返回时若关闭并重开弹窗，会并发发出第二笔请求且不中止第一笔，较晚返回的旧快照会覆盖新列表；未登录态打开弹窗缺少空 token 拦截，会发起匿名请求。
2. 在生产静态构建回归中另发现一处 Vue 3 `flush: 'sync'` 属性更新时序缺陷：`Chat.vue` 中 `v-model:visible` 声明在 `:answer` / `:question` 之前，原单一 `watch(() => props.visible, ..., { flush: 'sync' })` 在同 tick 切换第二条回答并打开弹窗时早于 `props.answer` / `props.question` 更新触发，导致弹窗预填上一条回答的 `Question A` / `Answer A`（证据留存于 `final-attempt-1/chat-note-drafts/`）。

## 行为与范围

仅修改 `frontend/src/views/chat/components/SaveAsNoteDialog.vue` 与测试脚本 `frontend/scripts/test-chat-note-drafts.mjs`、`scripts/verify-chat-note-drafts.cjs`：
- 新增 `listController` 与 `cancelListLoad()`，在 `onAuthChange`、`onBeforeUnmount` 以及再次触发目标列表读取前中止旧的 `GET /api/knowledge`；保留同账号普通关闭弹窗时允许在途请求填回缓存的既有契约。
- 发起列表读取前校验 `if (!context.token) return`，阻止未登录态匿名请求；响应写回前校验 `alive && listController === controller && !controller.signal.aborted && isAuthContextCurrent(context)`。
- 将 `props.visible` 监听拆分为两段：`flush: 'sync'` 仅维护 `open` 与 `session` 同步失效；默认 `pre` 阶段监听在同批 `props.question` / `props.answer` 更新完成后再预填草稿并发起 `getKnowledgeList2(controller.signal)`。

## 验收

1. **原像 RED → 修后 GREEN**：`test-chat-note-drafts.mjs` 新增 4 项用例，原像 22/26（4 项失败，`implementation/red-logic.log`），修后 26/26 全部通过（`implementation/green-logic.log`）。
2. **主控 7 项静态产物回归**（`final/verification.json`）：生产 `build`、`chat-note-drafts`（桌面与移动端真实存为笔记草稿保留 + 新增跨页后退中止在途 `GET /api/knowledge` 无旧 503 提示）、`chat-history-departure`、`chat-note-logic`（26/26）、`chat-cancellation-logic`（11/11）、`auth-session-logic`（50/50）与 `typecheck` 全部退出码 0，静态服务关闭，源码与 dist 哈希零漂移。
3. **独立复核**：`independent-review.md` 结论 **PASS**。
