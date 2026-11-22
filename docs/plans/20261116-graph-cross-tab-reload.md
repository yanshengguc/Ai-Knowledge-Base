# 知识图谱跨标签页切换账号自动重载

2026-11-16 复现，同日本机验收。

## 复现

第 31 轮在 `frontend/src/utils/auth.ts` 接入跨标签页 `storage` 事件广播后，`GraphPanel.vue` 的 `onAuthChange` 回调仅执行 `clearGraph()` 清空旧账号节点、关系边与 ECharts 实例，但未在存在新 Token（`context.token` 非空）时调用 `loadGraph()`。当用户停留在 `/graph` 知识图谱页并在另一标签页切换账号时，图谱页停留在空状态（显示“还没有知识条目”），不会自动加载新账号的知识图谱。

## 行为与范围

仅修改 `frontend/src/views/knowledge/GraphPanel.vue` 及测试脚本 `frontend/scripts/test-graph-lifecycle.mjs`、`scripts/verify-graph-lifecycle.cjs`：
- `GraphPanel.vue` 的 `onAuthChange` 在执行 `clearGraph()`（中止旧请求、清空旧节点与选中态、销毁旧 ECharts 实例）后，当 `context.token` 非空时调用 `void loadGraph()` 自动加载新账号的知识图谱；当 `context.token` 为空（退出登录或 401）时保持零请求。

## 验收

1. **原像 RED → 修后 GREEN**：`test-graph-lifecycle.mjs` 原像 28 项通过、5 项失败（`implementation/red-logic.log`）；修复后 33/33 全部通过（`implementation/green-logic.log`），涵盖 `clear` 零请求、`same-token` / `different-token` 自动重载、`A -> B -> A` 连续换号中止中间请求以及 `postHook` / `nextTick` 竞态拦截。
2. **主控 4 项回归**（`final/verification.json`）：`graph-lifecycle`（桌面与移动端真实 ECharts 指针交互、跨标签页切换至账号 B 自动加载并选中 `Beta graph 91`、HTML 悬停转义检查）、`graph-logic`（33/33）、`typecheck`（`vue-tsc`）与生产 `build` 全部退出码 0，本地服务正常关闭，源码哈希零漂移。
3. **独立复核**：Hydrogen 独立复核（`independent-review.md`）结论 **PASS**。
