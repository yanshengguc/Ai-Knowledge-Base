# R66 问答 Store HTTP 401 会话过期恢复与 SSE 末尾缓冲刷新（`stores/chat.ts`）

## 背景与根因
1. **裸 `fetch` 端点忽略 HTTP 401 / 业务 `code: 401` 并锁死 `sending` 与退出登录（P1）**：
   - `stores/chat.ts` 中 `reserveRun`（`/api/chat/runs`）、`streamMessage`（`/api/chat/stream`）与 `cancelRun`（`/api/chat/runs/{id}/cancel`）直接使用原生 `fetch`，未接入 `request.ts` 的 401 统一清 token 与跳 `/login` 逻辑。
   - 当 JWT 过期（`JwtAuthenticationFilter` 返回 HTTP 401）时，`/stream` 失败进入 `catch` 再调 `/cancel` 同样 401，导致 `run.cancelFailed = true`、`chatStore.sending = true` 与 `activeRun` 永久锁死；用户点击顶栏退出登录时，`Layout.vue` 先调用 `await chatStore.stop()` 再次被 401 拒绝并提前 return，导致连退出登录都被卡死。
2. **SSE 读流 EOF 未刷新 `TextDecoder` 且丢弃末尾未带 `\n\n` 事件（P2）**：
   - `reader.read()` 返回 `{ done: true }` 时直接 `break`，未调用 `decoder.decode()`（`stream: false`）也未消费 `buffer` 中尚未遇到空行分隔符的最后一个事件（如 `event:refs` 或 `event:error`），导致正常结束的回答丢失引用来源并被误判为“连接中断,可重新生成回答。”。

## 最小安全修复方案
- **`frontend/src/stores/chat.ts`**：
  - 引入 `clearToken`（`@/utils/auth`）与 `router`（`@/router`），新增 `UnauthorizedError` 与受 `isAuthContextCurrent(context)` 守卫的 `handleUnauthorized`（仅当前会话过期时释放 `activeRun`/`sending`、清理 token、提示过期并跳转 `/login`；旧账号迟到 401 不得影响新账号）。
  - `reserveRun`、`streamMessage`（含 JSON 响应体）与 `cancelRun` 统一安全解析 JSON（`.json().catch(() => ({}))`）并识别 HTTP 401 / `code === 401`；`/stream` 401 不再触发无意义的 `/cancel`；`/cancel` 401 不置 `run.cancelFailed = true` 并在 `stop()` 中走过期清理后返回 `false`，解除退出登录卡死（非 401 取消失败/超时仍保留重试停止语义）。
  - `streamMessage` 在 `{ done: true }` 时调用 `decoder.decode()` 并消费 `buffer` 残留事件，同时保留无终结事件意外断流仍报错的契约。
- **TDD 与静态产物回归**：扩展 `frontend/scripts/test-chat-cancellation.mjs`（先红后绿）并运行主控 10 项静态产物验收（含 4 组双端 Playwright 脚本、4 套逻辑单测、`build` 与 `vue-tsc`）。
