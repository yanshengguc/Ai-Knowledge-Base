# Round 71B 任务契约：跳转点/传送门/布局/图谱/大纲前端生命周期与高亮缺陷修复

- **任务身份**：`run_id=bug-sweep-20261222-71b-dev` / `task_id=BUG-SWEEP-71B` / `revision=1` / `dispatch_id=71b-waypoint-frontend-lifecycle-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base\frontend`（共享工作区当前仅此单一前端写者）
- **状态**：`[x]` 已完成（独立复核 PASS + 主控 24 组前端单测与 build 回归通过）

## 用户目标与验收边界

修复 Round 71 只读审计检出的全部前端 P1/P2/P3 缺陷，对齐项目 Rounds 59–70 前端生命周期、认证代次与高亮定位基线：

1. **`Layout.vue` 到期复习静默探测与 `Ctrl+K` 匿名拦截（P1-6 & P1-3）**：
   - `loadDueCount()` 先调 `getLearningAttemptsStatus(ctrl.signal)`（来自 `@/api/learning`），仅在返回 `data === true` 且上下文仍有效时再调 `listDueLearningReviews(ctrl.signal)`，彻底杜绝未启用学习表时全站弹出 `ElMessage.error`；
   - `onGlobalKeydown` 中 `Ctrl+K / Cmd+K` 放行前校验 `if (!getToken()) return`；
   - 同步更新 `frontend/scripts/test-auth-session.mjs` 中 `@/api/learning` 桩补齐 `getLearningAttemptsStatus`。
2. **`QuickPortalDialog.vue` 取消/重开竞态与跨标签清态（P1-3）**：
   - 引入 `alive`、`AbortController`、`activeLoad`、`getAuthContext()` / `isAuthContextCurrent(ctx)`、`onAuthChange` 与 `onBeforeUnmount`；
   - `listWaypoints(undefined, ctrl.signal)` 与 `getKnowledgePage({ page: 1, size: 30 }, ctrl.signal)` 均传 `signal`；无 token 直接清空返回；
   - 弹窗关闭（`portalOpen -> false`）、卸载或 `onAuthChange` 时中止在途请求并清空 `waypoints`/`books`/`query`/`loading`；
   - 过期/取消的 `Promise.allSettled` 绝不覆盖新会话数据或提前把 `loading` 置 `false`。
3. **`WaypointPinDialog.vue` 候选取消、提交锁与跨标签/重开隔离（P1-4）**：
   - 引入 `alive`、`dialogSession`、`candController`、`activeSubmit`、`getAuthContext()` / `isAuthContextCurrent(ctx)`、`onAuthChange` 与 `onBeforeUnmount`；
   - 关闭弹窗或 `onAuthChange` 递增 `dialogSession`、中止候选请求、清空 `allWaypoints` 与 `saving`；
   - `onSubmit()` 返回后仅在 `alive && activeSubmit === op && isAuthContextCurrent(ctx)` 时结算结果，且仅当 `dialogSession === op.session && props.visible` 时关窗。
4. **`WaypointPreviewDrawer.vue`、`Waypoints.vue`、`FilePreview.vue` 确认框归属、防重与加载中同文定位（P1-5 / P2-2 / P2-5 / P2-6）**：
   - `WaypointPreviewDrawer.vue` 与 `Waypoints.vue` 补齐 `openConfirms` + `closeOwnedConfirm()`（卸载及 `onAuthChange` 时调用 `ElMessageBox.close?.()`）、按 `wp.id` 的 `deleting` 防重锁、确认前后与删除前后均校验 `alive && isAuthContextCurrent(context)`；
   - `WaypointPreviewDrawer.vue`：`fetchFileWaypoints` 校验 `!ctx.token`、`isAuthContextCurrent(ctx)` 与 `currentFileId.value === fileId`；监听 `previewRef.value?.visible` 关闭时中止 `wpController` 并清 `activeWaypointId`；`onAuthChange` 清 `activeWaypointId`、关弹窗与确认框；
   - `FilePreview.vue`：`jumpTo(locate)` 在 `loading.value === true` 时更新 `pendingLocate = locate` 并返回 `true`（修复同文件加载中切跳转点被吞掉的 P2-2），同时在 `defineExpose` 补充 `loading` / `loadFailed`；
   - `Waypoints.vue`：`onSaved` / `onDelete` 仅调用 `jumpTrail.notifyWaypointsChanged()` 由 `watch(() => jumpTrail.waypointVersion)` 统一触发单次 `loadWaypoints()`（消除重复 GET 的 P2-5）；`unsubAuth` 复位 `editVisible = false`、`editingItem = null`、`loadError = false`。
5. **`OutlinePanel.vue` + `FilePreview.vue` 超长切片 `"..."` 高亮修复（P2-1）**：
   - `OutlinePanel.vue` 的 `openSource` 与 `pinChunk` 在入参前剔除 `OutlineIndexServiceImpl` 截断拼接的末尾 `"..."`；
   - `FilePreview.vue` 的 `highlightChunk(chunkText)` 在完整匹配失败且末尾含 `"..."` 或 `"…"` 时自动去掉末尾省略号重试一次，确保大纲切片与旧跳转点高亮均稳定命中。
6. **`GraphPanel.vue`、`Tree.vue`、`Chat.vue` 状态复位与空值防御（P2-3 / P3-3 / P3-4）**：
   - `GraphPanel.vue`：`clearGraph()` 重置 `scopedGroup = null`、`activeFilter = 'all'`、`nodeSearch = ''`、`currentZoom = 1`；`pickSearchNode()` 选中跨书节点时清除 `scopedGroup` 并重绘；
   - `Tree.vue`：`unsubscribeAuth` 与 `refreshTree()` 重置 `filterKeyword = ''`；
   - `Chat.vue`：`onJumpReference()` 改为 `locate: refItem.content ? { content: refItem.content, query: '' } : undefined`。
7. **新增与扩充真实 SFC 生命周期单测**：
   - 新增 `frontend/scripts/test-waypoint-components-lifecycle.mjs` 编译并测试真实 SFC（`QuickPortalDialog.vue`、`WaypointPinDialog.vue`、`Waypoints.vue`）：覆盖取消、快速重开覆盖、跨标签换号清态、确认框卸载关闭、换号拦截 DELETE、保存/删除只发单次 GET；
   - 扩充 `frontend/scripts/test-file-preview.mjs` 覆盖 `jumpTo` 加载中更新 `pendingLocate` 与末尾 `"..."` 回退高亮；
   - 扩充 `frontend/scripts/test-graph-lifecycle.mjs` 覆盖跨标签换号复位 `scopedGroup` / `activeFilter` / `nodeSearch`。

## 允许写入文件

- `frontend/src/layouts/Layout.vue`
- `frontend/src/features/waypoint/QuickPortalDialog.vue`
- `frontend/src/features/waypoint/WaypointPinDialog.vue`
- `frontend/src/features/waypoint/WaypointPreviewDrawer.vue`
- `frontend/src/views/waypoint/Waypoints.vue`
- `frontend/src/views/knowledge/components/FilePreview.vue`
- `frontend/src/views/knowledge/components/OutlinePanel.vue`
- `frontend/src/views/knowledge/GraphPanel.vue`
- `frontend/src/views/knowledge/Tree.vue`
- `frontend/src/views/chat/Chat.vue`
- `frontend/scripts/test-auth-session.mjs`
- `frontend/scripts/test-file-preview.mjs`
- `frontend/scripts/test-graph-lifecycle.mjs`
- `frontend/scripts/test-waypoint-components-lifecycle.mjs`（新增）

## 验证命令

- `npm run build`（`vue-tsc -b && vite build`）
- 跑全部 `frontend/scripts/test-*.mjs`（23 组全部退出码 0，0 失败）
- 严禁破坏任何既有测试白名单；不执行 git commit。
