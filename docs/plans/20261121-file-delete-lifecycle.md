# 文件删除确认框生命周期与会话归属护栏

2026-11-21 复现，同日本机验收。

## 复现

`frontend/src/views/knowledge/components/FileListPanel.vue` 的 `onDeleteFile(f)` 此前存在四处缺陷：
1. `await ElMessageBox.confirm(...)` 写在 `try/catch` 外部，用户点击取消、按 Esc 或点右上角关闭时会抛出未捕获的 Promise Rejection。
2. 缺少按文件 ID 的忙态锁，确认中或在途 `DELETE /api/file/:id` 期间再次点击会打开重复确认框并发出重复 DELETE。
3. 缺少组件卸载、切换 `knowledgeId` 或跨标签换号时的确认框收起与归属核验，离页或换号后旧确认仍可发出 DELETE，迟到的成功回执也会在离页后弹提示或触发 `emit('deleted')`。
4. 确认框打开期间若目标文件已被外部刷新移除或状态变为 `PROCESSING`，确认后仍会发起 DELETE。

## 行为与范围

仅修改 `frontend/src/views/knowledge/components/FileListPanel.vue`，并新增 `frontend/scripts/test-file-delete-lifecycle.mjs` 与 `scripts/verify-file-delete-lifecycle.cjs`：
- 删除按钮在 `f.status === 'PROCESSING' || isDeleting(f.id)` 时禁用，`deleting` 按文件 ID 跟踪进行中的删除操作，不同文件 ID 仍可独立并发删除。
- `openConfirms` 仅记录本组件尚未结清的确认框；仅当集合非空时，`invalidateDeletes()`（由 `props.knowledgeId` 变更、`onAuthChange` 与 `onBeforeUnmount` 触发）才调用 `ElMessageBox.close?.()` 并清空，避免误关其他页面弹窗。
- 将 `await ElMessageBox.confirm(...)` 移入外层 `try/catch`，彻底消除取消/Esc/关闭时的未捕获异常；确认后校验 `isDeleteCurrent(op)` 以及 `props.files` 中当前行存在且非 `PROCESSING`，回执后再次校验 `isDeleteCurrent(op)` 再弹成功提示并 `emit('deleted', f.id)`；删除失败（503）释放该 ID 允许显式重试。

## 验收

1. **原像 RED → 修后 GREEN**：`test-file-delete-lifecycle.mjs` 原像 3/16 通过、13 项失败（`implementation/red-logic.log`）；修后 16/16 全部通过（`implementation/green-logic.log`）。
2. **主控 9 项静态产物回归**（`final/verification.json`）：生产 `build`、`file-delete-lifecycle`（真实浏览器覆盖取消/Esc/关闭零未捕获异常、在途禁用与 503 重试、浏览器后退与跨标签换号自动收起确认框且零 DELETE）、`file-delete-snapshot`、`detail-read`、`file-lifecycle`、`file-delete-logic`（16/16）、`file-lifecycle-logic`（44/44）、`mutation-drafts-logic`（43/43）与 `typecheck` 全部退出码 0，静态服务关闭，源码与 dist 哈希零漂移。
3. **独立复核**：`independent-review.md` 结论 **PASS**。
