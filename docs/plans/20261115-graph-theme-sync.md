# 知识图谱三主题动态联动与冗余翻译键清理（TD-005）

2026-11-15 在当前未提交工作区复现，完成独立复核与本机验收。

## 复现

`GraphPanel.vue` 中 ECharts 节点标签颜色（`#475569`）、结构边颜色（`#94A3B8`）、相似边颜色（`#2563EB`）及底部图例结构线（`#94a3b8`）此前均为硬编码色值，且未监听 `useTheme()`。当用户在顶部导航切换 `paper`（暖纸）、`white`（清爽白）、`mist`（浅雾绿）主题时，图谱画布色彩不会随主题更新。同时，`locales/zh.ts` 与 `locales/en.ts` 存在未使用的 `filePreview.locateSnippet`（`TD-005`）。

## 行为与范围

仅修改 `frontend/src/views/knowledge/GraphPanel.vue`、`frontend/src/locales/zh.ts`、`frontend/src/locales/en.ts` 与测试脚本 `frontend/scripts/test-graph-lifecycle.mjs`：
- `GraphPanel.vue` 接入 `useTheme()`，按 `paper` / `white` / `mist` 三套主题映射节点标签色、图例文字色、结构边色与相似边色；当 `theme` 变化且当前图谱已加载完成时，直接调用 `renderChart()` 更新 ECharts 配置，不重复发起 `/api/graph` 请求，保留当前已选中的节点状态。
- `.line-structure` 图例边框由硬编码 `#94a3b8` 改为 `var(--app-primary-light-5, #8191a7)`。
- 移除 `zh.ts` 与 `en.ts` 中未引用的 `filePreview.locateSnippet`（`TD-005`）。

## 验收与下轮交接发现

1. **RED → GREEN 验证**：`test-graph-lifecycle.mjs` 新增主题切换断言，原版 `GraphPanel.vue` 31 项通过、1 项失败（`implementation/red.log`）；修复后 32 项全部通过（`implementation/green.log`）。
2. **主控 4 项回归**：`run_final.py` 依次执行 `graph-lifecycle`（桌面与移动端真实 ECharts 指针交互与 HTML 悬停转义检查）、`graph-logic`（32 项）、`typecheck`（`vue-tsc`）与生产 `build`，4 项命令退出码均为 0，本地服务正常关闭，源码哈希零漂移。
3. **跨模块新发现（留交下一轮 Opus 5.5）**：在运行 `scripts/verify-knowledge-list-lifecycle.cjs` 时复现跨标签页换号缺陷——第 31 轮在 `src/utils/auth.ts` 增加 `window.addEventListener('storage', ...)` 后，另一标签页切换账号会立即触发 `List.vue` 的 `onAuthChange` 回调执行 `clearReads()` 清空原账号列表，但未在存在新 Token 时重置页码并调用 `load()` / `loadCategories()` 加载新账号数据，导致知识库列表页停留在空状态且 `verify-knowledge-list-lifecycle.cjs` 第 245 行超时。
