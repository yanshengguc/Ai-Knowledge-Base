# R63 布局层跨标签换号 Profile 自动刷新（`Layout.vue`）

## 背景与根因
- `frontend/src/stores/user.ts` 订阅了 `onAuthChange`，在跨标签切换 `akb_token` 或 `localStorage.clear()` 边界时立即清空 `id`、`username`、`isAdmin` 并推进 `profileSequence`。
- `frontend/src/layouts/Layout.vue` 仅在 `onMounted` 调用一次 `userStore.ensureProfile()`，未订阅 `onAuthChange`。当用户在另一标签页切换账号（如普通用户 `A` 切换至管理员 `AdminB`，或 `localStorage.clear()` 后恢复同 token）而当前标签停留在任意已认证子路由（含从 `/admin` 重定向至 `/knowledge`）时，`Layout.vue` 保持挂载不会重拉 `/api/user/me`，导致：
  1. 顶栏 `.username` 永久退回默认文案“用户”；
  2. `userStore.id` 永久停留在 `null`（影响依赖 `userStore.id` 的草稿键与学习记录/反馈归属隔离）；
  3. 切换至管理员账号后侧边栏/移动端抽屉不出现“管理端”（`/admin`）入口，反之无法即时回收。

## 最小安全修复方案
- 仅修改 `frontend/src/layouts/Layout.vue` 的 `<script setup>`（`<template>` 与 `<style>` 逐字节不变）：
  - 引入 `onAuthChange`（`@utils/auth`），注册 `unsubscribeAuth = onAuthChange(next => { ... })`；
  - 认证上下文变化时统一关闭移动端导航抽屉 `mobileMenuVisible.value = false`；
  - 仅在 `alive && next.token && isAuthContextCurrent(next)` 成立时调用 `void userStore.ensureProfile()`，确保跨标签登出（`!next.token`）既不发出匿名 `GET /api/user/me`，也不强行跳离页面（完整兼容各子页跨标签登出零请求契约）；
  - 在 `onBeforeUnmount` 中调用 `unsubscribeAuth()`，杜绝卸载后残留监听器触发请求。

## 测试与验证计划
- **TDD 单测（`frontend/scripts/test-auth-session.mjs`）**：新增 6 项基于真实 `Layout.vue` + `auth.ts` + `user.ts` + `request.ts` 的正反向测试（跨标签换号至管理员、管理员切回普通账号、`localStorage.clear()` 后同 token 恢复、跨标签登出零请求、卸载后解绑零请求、快速连切 `A -> B -> C` 乱序防回写），先观察基线 RED 再实施转 GREEN（50 → 56 项）。
- **真实浏览器验收（`scripts/verify-auth-session.cjs`）**：在桌面端（1440×900）与移动端（375×812）补齐双标签换号 `A -> AdminB -> A -> logout` 实测，核验顶栏用户名与桌面侧栏/移动抽屉“管理端”入口免刷新实时更新，以及跨标签登出零匿名 `/api/user/me` 请求。
- **主控静态产物回归**：执行 `build`、`verify-auth-session.cjs`、`verify-admin-lifecycle.cjs`、`verify-knowledge-list-lifecycle.cjs`、`verify-token-usage-strip.cjs`、`verify-frontend-design.cjs`、4 套逻辑单测与 `vue-tsc --noEmit` 共 11 项验收。
