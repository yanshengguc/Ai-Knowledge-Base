# R70 复习页与章节自查同 Token 认证代次边界加固（`Review.vue` / `ChapterSelfCheck.vue`）

## 背景与根因
1. **`Review.vue`（P2）**：
   - 仅订阅 `onAuthChange(cancelReads)` 中止在途读请求，未触发 `initialize()` 重置；而 `watch(() => userStore.token, ...)` 仅在 token 字符串变化时才重建会话。
   - 当同 token 发生认证代次变更（如 `setToken('A')` 或同轮 `clearToken(); setToken('A')`）时，在途的 `openReview` / `initialize` / `loadReviews` 被中止后 `catch` 跳过报错、`finally` 因 `auth === getToken()` 复位 loading，导致详情区停留在“已选条目但无正文无重试按钮”的空白态或列表区假性展示“目前没有到期题”。
   - `toggleExplanation()` 未校验 `isAuthContextCurrent` 且未复核返回记录的 `validRecord(data, item) && data.userId === record.userId`。
2. **`ChapterSelfCheck.vue`（P3）**：
   - 未订阅 `onAuthChange`、未接入 `AuthContext` 代次校验且 `watch` 未启用 `{ flush: 'sync' }`，同 token 认证代次变化时在途自查响应仍可写入 `result.value`。

## 最小安全修复方案
- **`Review.vue`**（仅改 `<script setup>`，`<template>` 与 `<style>` 逐字节不变）：以 `sessionContext: AuthContext` 统一替代 `sessionToken`，所有读写回调统一经 `authCurrent(context)`（基于 `isAuthContextCurrent` 无短路调用 `initialize()`）与 `isAuthContextCurrent(context)` 收敛；`onAuthChange(context)` 立即中止在途读请求并递增 `referenceSeq` 清理 `referenceLoading`/`referenceError`，当存在被中止在途读请求（`hadReads`）、退出登录（`!context.token`）或由空态恢复登录（`!sessionContext.token && !!context.token`）时立即触发 `initialize()`（全面修复同 token 换代、同 tick `clearToken(); setToken('A')`、同页 `localStorage` 变更及 `beginAuthAttempt()` 边界，同时完整保留既有无在途读请求时同 tick `A→B→A` 下子组件 `LearningAnswerAttempts` 自行失效契约与跨标签登出零匿名请求）；`toggleExplanation()` 补齐 `validRecord(data, item) && data.userId === record.userId` 校验。
- **`ChapterSelfCheck.vue`**（仅改 `<script setup>`，`<template>` 与 `<style>` 逐字节不变）：以 `sessionContext: AuthContext` 替代 `sessionToken`，接入 `onAuthChange` 立即复位（卸载反注册）与 `{ flush: 'sync' }` 监听，阻断同 token 代次变更后的迟到响应回写。
- **`scripts/verify-learning-self-check.cjs`**：同步 `scripts/verify-learning-records.cjs:940-943` 约定——跨标签切换账号后 `Detail.vue` 与 `OutlinePanel.vue` 会主动关闭/卸载旧账号大纲抽屉并按新账号重载详情，因此在旧自查结果隐藏且零自动出题验证通过后，若 `.chapter-self-check` 已关闭则重新点击 `.outline-btn` 并选择章节后再验证新账号主动出题。
- 新增第 21 套真实 SFC 单测 `frontend/scripts/test-learning-review-selfcheck-lifecycle.mjs`（先红后绿），运行主控 10 项静态产物回归（含 `verify-learning-review-next.cjs`、`verify-learning-self-check.cjs`、`verify-learning-records.cjs`、`verify-frontend-design.cjs`、4 套学习逻辑单测、`build` 与 `vue-tsc`）及独立复核。
