# R67 管理端路由守卫并发 `ensureProfile()` 与懒加载分包 TOCTOU 竞态修复

## 背景与根因
1. **同会话并发 `ensureProfile()` 导致管理员被误拒（P2）**：
   - `stores/user.ts` 的 `ensureProfile()` 每次调用自增 `profileSequence`，若在途的较早调用（如 `router.beforeEach`）先返回而同会话较晚调用（如 `Layout.vue`）尚未完成，较早调用会因 `sequence !== profileSequence` 提前返回且不写入 `isAdmin`，导致路由守卫读到 `userStore.isAdmin === false` 而误将真实管理员重定向至 `/knowledge`。
2. **`router/index.ts` `requiresAdmin` 守卫在等待 `/user/me` 期间未重检会话变更（P2）**：
   - 等待 `ensureProfile()` 期间若发生跨标签登出或切换账号，原守卫直接检查旧状态并可能将已登出用户导向 `/knowledge` 而非 `/login`。
3. **`Admin.vue` 懒加载分包 TOCTOU 窗口越权挂载（P2）**：
   - `() => import('@/views/admin/Admin.vue')` 在 `router.beforeEach` 放行后异步加载。若分包加载期间另一标签页登出或切为普通用户，`userStore.isAdmin` 已重置为 `false`，但 `Admin.vue` 尚未挂载 `onAuthChange` 监听器；随后 `Admin.vue` 挂载时会捕获新普通用户的 `context`，直接发出 `/api/admin/overview` 与 `/api/admin/users` 请求。

## 最小安全修复方案
- **`frontend/src/stores/user.ts`**：记录同会话最新在途请求 `activeProfile = { context, promise }`（不破坏已有“同会话后发先至/最后发起胜出”语义）；当较早调用因被同会话较新调用覆盖而不写入状态时，若新调用仍在途且仍属同一 `AuthContext`，等待新调用结清再返回，彻底消除守卫误读 `isAdmin === false`。
- **`frontend/src/router/index.ts`**：在 `requiresAdmin` 中捕获初始 `authContext`，等待 `ensureProfile()` 后若已登出则跳转 `login`；若认证上下文在等待期间发生变化，重新拉取新身份 Profile 再判定管理权限。
- **`frontend/src/views/admin/Admin.vue`**（仅改 `<script setup>`，`<template>` 与 `<style>` 逐字节不变）：将 `userStore.isAdmin` 纳入 `current()` 判定，并在 `onMounted` 首行复核 `if (!current()) { invalidate(); void router.push(context.token ? '/knowledge' : '/login'); return }`，封堵懒加载分包 TOCTOU 窗口且发出零管理接口请求。
- **TDD 与静态产物回归**：扩展 `test-auth-session.mjs` 与 `test-admin-lifecycle.mjs`（先红后绿），运行主控 8 项静态产物回归（含 `verify-admin-lifecycle.cjs`、`verify-auth-session.cjs`、`verify-frontend-design.cjs`、3 套逻辑单测、`build` 与 `vue-tsc`）。
