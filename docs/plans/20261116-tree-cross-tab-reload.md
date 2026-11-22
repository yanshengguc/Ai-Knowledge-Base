# 知识树跨标签页切换账号自动重载

2026-11-16 复现，同日本机验收。

## 复现

第 31 轮在 `frontend/src/utils/auth.ts` 接入跨标签页 `storage` 事件广播后，`Tree.vue` 的 `onAuthChange` 回调无条件将 `loadEnabled = false` 并递增 `treeKey` 重新挂载 `<el-tree>`。当用户停留在 `/tree` 知识树页并在另一标签页切换账号时，新挂载的懒加载树在根级 `loadNode` 中因 `loadEnabled === false` 直接 `resolve([])`，停留在空树状态，不会自动加载新账号的知识树。

## 行为与范围

仅修改 `frontend/src/views/knowledge/Tree.vue` 及测试脚本 `frontend/scripts/test-tree-lifecycle.mjs`、`scripts/verify-tree-lifecycle.cjs`：
- `Tree.vue` 的 `onAuthChange` 根据 `loadEnabled = !!context.token` 决定重挂载后的 `<el-tree>` 是否自动请求根级列表：当 `context.token` 非空（跨标签页切换账号或恢复有效会话）时，`loadEnabled = true` 并在重挂载后自动请求 `/api/knowledge` 加载新账号知识树；当 `context.token` 为空（退出登录或 401）时，`loadEnabled = false` 保持零请求。

## 验收

1. **原像 RED → 修后 GREEN**：`test-tree-lifecycle.mjs` 原像捕获失败（`implementation/red-logic.log`）；修复后 34/34 全部通过（`implementation/green-logic.log`），涵盖 `clear` / `unmount` 零请求、`same-token` / `new-token` 自动重载、`A -> B -> A` 连续换号中止中间请求以及 `auth` 解包竞态拦截。
2. **主控 4 项回归**（`final/verification.json`）：`tree-lifecycle`（桌面与移动端真实浏览器生命周期、跨标签页切换至账号 B 自动加载并展示 `Beta K91`）、`tree-logic`（34/34）、`typecheck`（`vue-tsc`）与生产 `build` 全部退出码 0，本地服务正常关闭，源码哈希零漂移。
3. **独立复核**：Hydrogen 独立复核（`independent-review.md`）结论 **PASS**。
