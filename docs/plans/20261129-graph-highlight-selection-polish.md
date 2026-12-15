# R69 图谱失败态隐藏与可见初始化、高亮 Unicode 偏移与选区定时器清理

## 背景与根因
1. **`GraphPanel.vue`（P2/P3）**：
   - `.chart-container` 使用 `v-show="hasData && !loading"` 未排除 `loadFailed`，当已有数据的图谱二次刷新失败时，报错空态 `.graph-empty` 与旧 `.chart-container` 同时叠显。
   - `loadGraph()` 在 `finally` 重置 `loading = false` 之前调用 `nextTick()` 与 `renderChart()`，导致 `echarts.init` / `setOption` 在 `display: none`（`0×0`）容器上执行。
2. **`highlight.ts`（P3）**：
   - `splitByQuery` 用 `text.toLowerCase()` 的下标直接对原串 `text.slice(idx, idx + q.length)`，遇到大小写展开变长字符（如 `'İ'` U+0130 → `'i\u0307'`）时高亮切片错位。
3. **`useTextSelection.ts`（P3）**：
   - `evaluateDeferred()` 调度的 `window.setTimeout(evaluate, 0)` 未记录句柄，卸载后仍在下一宏任务读取 `window.getSelection()` 与 `options.isWithin`。

## 最小安全修复方案
- `GraphPanel.vue`：将 `.chart-container` 改为 `v-show="hasData && !loading && !loadFailed"`，并在 `loadGraph()` 写完数据后先置 `loading.value = false` 再 `await nextTick()` 与 `renderChart()`（`<style>` 逐字节不变）。
- `highlight.ts`：构建小写位置到原始 UTF-16 起止索引映射 `origStart`/`origEnd`，确保大小写变长字符下命中精确且拼接严格还原原串。
- `useTextSelection.ts`：维护 `deferTimer` 与 `mounted` 标志，重调度与 `onBeforeUnmount` 时清理定时器并阻断卸载后回调。
- 扩展 `test-graph-lifecycle.mjs` 与 `test-locate-lifecycle.mjs`（先红后绿），运行主控 8 项静态产物回归与独立复核。
