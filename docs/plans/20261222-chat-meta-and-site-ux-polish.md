# Round 73B + 74 任务契约：检索透明胶囊与全站 Top 5 高频体验打磨（前端）

- **任务身份**：`run_id=sprint-20261222-73b74-dev` / `task_id=FEAT-73B-74` / `revision=1` / `dispatch_id=73b74-frontend-ux-polish-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base\frontend`（当前唯一前端写者）
- **状态**：`[x]` 已完成（独立复核 PASS + 主控 24 组前端单测、build 与 4 屏真机截图验收通过）

## 用户目标与验收边界（严格遵守所有既有 `.mjs` 白名单，零破坏 24 组单测）

### A. Round 73B：问答检索透明透视胶囊（P1-4）
1. **`frontend/src/types/api.ts` & `frontend/src/stores/chat.ts`**：
   - `api.ts` 新增 `RetrievalMeta` 接口（`vectorHits`, `bm25Hits`, `reranked`, `treeBoostHits`, `finalCount`, `cacheHit`, `scopedCount`, `elapsedMs`, `rewrittenQuery?`），`ChatResponse` 新增可选 `retrievalMeta?: RetrievalMeta`。
   - `stores/chat.ts`：`MessageItem` 新增可选 `retrievalMeta?: RetrievalMeta`；`import type { ChatResponse, RetrievalMeta, ToolTraceEvent } from '@/types/api'`（**严禁改动第 2 行 `import { chat as apiChat, clearChat as apiClearChat } from '@/api/modules/knowledge'` 且不新增任何运行时 `@/` 导入**）；
   - `processEvent` 新增 `else if (/^event:\s*meta$/m.test(evt))` 解析写入 `assistantMsg.retrievalMeta`（**绝不修改 `completed`、`loading`、`streaming` 或 `content`**）；同步 `send()` 也回填 `res.data.retrievalMeta`。
2. **`frontend/src/views/chat/Chat.vue`（0 新增 import！）**：
   - 在回答正文之前（`.agent-status` 之后）渲染极简一行可折叠胶囊 `<div v-if="msg.retrievalMeta" class="retrieval-meta-wrap">`：
     - 折叠态单行摘要：命中条数 +（若存在 `rewrittenQuery` 显示「已改写追问」微标）+（若 `scopedCount > 0` 显示「限定 N 本书」）+ 耗时 `ms`；
     - 点击使用 `expandedMetaMsgs` 展开透明明细条：展示改写后检索词（若有）、向量命中数 / 全文命中数、是否经精排 / 树路由 / 缓存命中、耗时；
     - 仅使用已有图标 `<Search />`、`<ArrowDown />` 与原生 `<button>` / `<div>`，**0 新增 import / 0 新增 Element 组件**。

### B. Round 74：全站 Top 5 高频用户摩擦消除
3. **Top 1 划词传送门多出口（`frontend/src/features/locate/KnowledgeLocatePanel.vue`）**：
   - `import router from '@/router'`（**严禁**导入 `vue-router`），`inject` 既有 `'aikb-waypoints-provider'`；
   - 在命中切片卡片的「查看原文」旁新增：
     - 「钉为跳转点」（`v-if="waypointsProvider"`，纯文本 `<el-button size="small" text>`）：经与 `viewOriginal` 完全一致的 `activeLookup` / `current(operation)` / `!loading` / `operation.completed` / `hits.includes(hit)` 竞态守卫后调用 `waypointsProvider.pinForFile({ fileId: hit.fileId, excerpt: hit.content })`；
     - 「在地图定位」（纯文本 `<el-button size="small" text>`）：同款竞态守卫后 `close()` 并 `router.push({ path: '/graph', query: { focus: \`f-${hit.fileId}\` } })`；
   - **严禁新增 `@element-plus/icons-vue` 图标或未注册 `el-*` 组件**。
4. **Top 2 文件列表点击文件名直开预览（`frontend/src/views/knowledge/components/FileListPanel.vue`）**：
   - 当 `f.status === 'SUCCESS'` 时，文件名本体渲染为原生 `<button type="button" class="file-name-btn" @click="previewRef?.open({ id: f.id, fileName: f.fileName })">`（`AI` 标签保留在按钮外），配清晰的悬停主色/下划线与 `:focus-visible`；非 `SUCCESS` 状态仍为普通 `<span>`；保留右侧 `preview-btn` 与 `delete-btn`。
5. **Top 3 到期复习页空态出口 + 队列进度 + 快捷键（`frontend/src/views/learning/Review.vue`）**：
   - **必须使用 `import router from '@/router'`**，**严禁**导入 `vue-router` 或 `@element-plus/icons-vue`；唯一 `el-*` 组件只有 `<el-button>`；**严禁改动 `.review-list-item` 精确 class 字符串**，**严禁挂载自动选中第 0 题**；
   - 空态条件收紧为 `!statusLoading && !listLoading && !unavailable && !listError && !reviews.length && !selectedItem`（修复答完最后一题时 `reviewEmpty` 与 `reviewFinished` 同时显示的冲突），改为暖纸引导卡片配 `<el-button>` 跳转 `/knowledge` 与 `/graph`；
   - 页头显示到期队列计数徽标；选中题目后在详情头部展示 `第 X / N 题` 进度标；
   - 注册轻量全局 `keydown` 快捷键（`N` 下一题、`A` 切换旧答案、`E` 切换本题解释），严格屏蔽 `INPUT`/`TEXTAREA`/`SELECT`/`isContentEditable` 及带修饰键（`ctrlKey/metaKey/altKey`）的按键，在 `onBeforeUnmount` 注销。
6. **Top 4 书目列表卡片直达任务地图 + 视图层筛选排序 + 空态引导（`frontend/src/views/knowledge/List.vue`）**：
   - **严禁修改 `list.value` 原始数组及 `getKnowledgePage` 入参**（保持 `{ page, size: 12, keyword, category }` 不变），**严禁新增图标 import**；
   - 在 `.card-footer`（`.card-delete` 左侧）增加悬停/`focus-within`/移动端可见的 `<el-button text size="small" class="card-map-link" @click.stop="router.push({ path: '/graph', query: { focus: \`k-${item.id}\` } })">`；
   - 新增只读派生 `computed` `visibleList`：支持工具栏轻量胶囊切换（`全部` / `有跳转点` / `研习中`）与排序切换（`最近更新` / `跳转点最多` / `通关进度`），当有筛选且 `visibleList` 为空时提供「重置筛选」提示；
   - 原始空态下展示已有的 `t('knowledge.emptyHint')` 辅助引导语（保留 `<el-empty :description="...">` 属性）。
7. **Top 5 跳转点一键导出 Markdown 复习清单 + 上传锁定提示（`Waypoints.vue` + `FileUploadPanel.vue`）**：
   - `Waypoints.vue` 页头操作区新增纯文本 `<el-button size="small" :disabled="!items.length" @click="onExportMarkdown">`（不新增图标！）：纯前端生成包含「跨书任务链（含 Mermaid `flowchart LR`）」与「按类型分组的全部跳转点（含摘录、备注与来源）」的 `.md` 文件并触发 Blob 下载；
   - `FileUploadPanel.vue` 在 `uploadLocked` 为 true 时于拖拽区下方给出明确状态说明，润色 `zh.ts`/`en.ts` 上传提示文案。

### C. 中英文文案与测试补强
- 补齐 `frontend/src/locales/zh.ts` 与 `frontend/src/locales/en.ts` 对应文案；
- 扩充 `frontend/scripts/test-chat-cancellation.mjs` 覆盖 SSE `event:meta` 到达不影响 `loading/completed` 且正确写入 `retrievalMeta`；
- 扩充 `frontend/scripts/test-chat-view-lifecycle.mjs` 覆盖检索透视胶囊摘要与展开明细渲染；
- 扩充 `frontend/scripts/test-locate-lifecycle.mjs` 覆盖点击「在地图定位」走竞态门禁并跳转 `/graph?focus=f-{fileId}`。

## 允许写入文件

- `frontend/src/types/api.ts`
- `frontend/src/stores/chat.ts`
- `frontend/src/views/chat/Chat.vue`
- `frontend/src/features/locate/KnowledgeLocatePanel.vue`
- `frontend/src/views/knowledge/components/FileListPanel.vue`
- `frontend/src/views/learning/Review.vue`
- `frontend/src/views/knowledge/List.vue`
- `frontend/src/views/waypoint/Waypoints.vue`
- `frontend/src/views/knowledge/components/FileUploadPanel.vue`
- `frontend/src/locales/zh.ts`
- `frontend/src/locales/en.ts`
- `frontend/scripts/test-chat-cancellation.mjs`
- `frontend/scripts/test-chat-view-lifecycle.mjs`
- `frontend/scripts/test-locate-lifecycle.mjs`

## 验证命令

- `npm run build`（`vue-tsc -b && vite build`）
- 跑全部 24 组 `frontend/scripts/test-*.mjs`，全部退出码 0，0 失败。
- 不修改任何后端文件，不执行 git commit。
