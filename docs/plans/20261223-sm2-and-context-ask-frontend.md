# Round 76B 前端任务契约：SM-2 动态复习自评 UI（P2-3）与共享上下文研习抽屉及深链闭环（P2-2）

- **任务身份**：`run_id=sprint-20261223-76b-fe-dev` / `task_id=FEAT-76B-FE` / `revision=1` / `dispatch_id=76b-sm2-and-context-ask-frontend-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base\frontend`（前端唯一写者，严禁修改后端 Java 文件）
- **状态**：`[x]` 已完成（独立复核一次 PASS，全量 26/26 前端单测、`vue-tsc + vite build` 与 4 屏无头 Chrome 实拍全部通过）

## 严格保护红线（绝对禁止破坏！）

1. **`frontend/src/stores/chat.ts`**：**零改动！**（保护 `test-chat-cancellation.mjs` 第 2 行正则替换与全部既有聊天测试）。
2. **`frontend/src/views/knowledge/components/FilePreview.vue`**：**零改动！**（`test-file-preview.mjs` 禁止任何新增 import）。
3. **`frontend/src/views/chat/components/ChatScopePicker.vue`**：**零改动！**（保护挂载 0 请求懒加载契约）。
4. **`Detail.vue` 与 `OutlinePanel.vue`**：**严禁新增任何 `@element-plus/icons-vue` 图标或非 `.vue` 的 API/router/store import！** 只允许引入新 `.vue` 子组件并使用无图标 `<el-button>`。
5. **`Review.vue`**：**严禁新增子组件文件、`@element-plus/icons-vue`、未注册 Element 组件（如 `el-tag`/`el-radio-group`）或挂载期额外 `GET` 请求！** 自评 UI 必须使用原生 `<span>`/`<div>` 与 `<el-button>` 内联实现，且严禁改动「再答一次」「保存再次回答」「下一道到期题」「查看旧答案」「查看本题解释」「刷新到期题目」「刷新再次回答」等既有按钮精确文案；`POST /learning/records/{id}/attempts` 请求体必须严格保持 `{ answer, requestId }` 两键不变！

## 用户目标与验收边界

### A. P2-3 动态遗忘曲线复习自评 UI（`api/learning.ts` + `Review.vue`）
1. **`frontend/src/api/learning.ts`**：
   - 新增类型 `ReviewRating = 'again' | 'hard' | 'good' | 'easy'`、`LearningReviewSchedule { recordId: number; easeFactor: number; intervalDays: number; repetitions: number; lastRating: ReviewRating | string | null; nextReviewAt: string; updatedAt: string }`；
   - `LearningReviewItem` 向后兼容新增 4 个可选字段：`intervalDays?: number | null`、`repetitions?: number | null`、`lastRating?: string | null`、`scheduleAvailable?: boolean`；
   - 新增 `rateLearningReview(recordId: number, rating: ReviewRating)` → `request.post<unknown, Result<LearningReviewSchedule>>(\`/learning/review/${recordId}/rate\`, { rating })`。
2. **`frontend/src/views/learning/Review.vue`**：
   - `validReview(item)` 保持对旧 8 字段校验兼容，不强制要求新可选字段存在；
   - 在列表项与详情头部（使用原生 `<span class="review-stage-badge">`）展示阶段信息（当 `intervalDays != null || repetitions != null` 时显示如 `第 N 轮 · 间隔 X 天`）；
   - 仅当 `savedMessage === true && selectedItem?.scheduleAvailable === true` 时，在 `.review-saved` 下方呈现轻量自评行（4 个 `<el-button size="small">`：`忘记 (1天)` / `模糊 (X天)` / `掌握 (X天)` / `熟练 (X天)`，按相同 SM-2 公式实时预览天数，不禁用/不阻塞「下一道到期题」按钮与 `N/A/E` 快捷键）；
   - **自评生命周期与竞态卫生**：维护 `ratingLoading`、`ratingResult`、`activeRate`（含 `context = getAuthContext()`、`recordId`、`openSeq`），切题/刷新/登出/`onAuthChange`/卸载时立即丢弃迟到响应并清空 `ratingResult` 与 `ratingLoading`；评分成功后即时更新对应 `selectedItem` 的 `intervalDays`/`repetitions`/`lastRating` 并展示下次复习时间提示；
   - 在详情头部「查看原文」旁新增轻量 `<el-button size="small" text>`「在研习问答追问」（利用 `Review.vue` 既有 `router.push`，跳 `/chat?knowledgeId=${selectedItem.knowledgeId}&q=...`，不新增任何 import）。

### B. P2-2 共享上下文研习抽屉（`chatStream.ts` + `ContextualAskDrawer.vue` + 入口接线）
3. **新增 `frontend/src/utils/chatStream.ts`**：
   - 纯 TS 轻量 SSE 客户端（不依赖 `stores/chat.ts`），对齐后端 `/api/chat/runs` → `/api/chat/stream`（支持 `knowledgeIds`、`enableWebSearch`、`enableAgent`、`runId`）→ `/api/chat/runs/{runId}/cancel`；
   - 完整实现 `TextDecoder({ stream: true })` 与 EOF 残留事件刷新、解析 `run` / `meta` / `tool` / `token` / `refs` / `stopped` / `error`、以及受 `isAuthContextCurrent(context)` 守卫的 HTTP 401 / JSON `code === 401` 清态跳转 `/login`（旧账号 401 绝不误伤新账号）。
4. **新增 `frontend/src/features/chat/ContextualAskDrawer.vue`**：
   - 声明式 Props：`visible: boolean`（`v-model:visible`）、`knowledgeId: number | null`、`knowledgeTitle?: string`、`fileId?: number | null`、`fileName?: string`、`chapterTitle?: string`、`headingPath?: string`、`excerpt?: string`；
   - 暖纸编辑部风格抽屉：顶部显示限定书目/章节范围胶囊与「转到完整研习问答」按钮（点击关闭抽屉并 `router.push({ path: '/chat', query: { knowledgeId, ...(q ? { q } : {}) } })`）；
   - 提供 2–3 个轻量快捷提问模板芯片（依是否有 `chapterTitle` 适配），支持可选勾选携带摘录上下文（摘录自动截断 ≤ 300 字，拼接后总长度严格校验 ≤ 2000 字符）；
   - 复用 `renderMarkdown` 渲染助手回答 + `[1][2]` 句内引用角标点击溯源（优先调用 `inject('aikb-preview-portal', null)`，降级 `emit('openSource', refItem)`）+ 可折叠检索透视胶囊（`RetrievalMeta`）+ 中途「停止生成」按钮；
   - **严密生命周期卫生**：`alive`、`drawerSession`、`activeStream`（含 `AbortController`、`runId`、`context`、`session`）；关抽屉（`flush: 'sync'`）、切 `knowledgeId`/`fileId`/`chapterTitle`、`onAuthChange` 或 `onBeforeUnmount` 均立即中止流并 best-effort 发送 cancel、丢弃迟到回调；`onAuthChange` 额外清空抽屉历史与草稿并通知关闭抽屉。
5. **入口接线（严格零白名单污染）**：
   - `frontend/src/views/knowledge/Detail.vue`：Header 新增无图标 `<el-button text @click="askVisible = true">{{ t('chat.askBook') }}</el-button>`，引入 `ContextualAskDrawer.vue`，`resetReads()` 中置 `askVisible.value = false`；
   - `frontend/src/views/knowledge/components/FileListPanel.vue`：`outlineRef?.open({ id: f.id, fileName: f.fileName, knowledgeId: props.knowledgeId ?? f.knowledgeId })`；
   - `frontend/src/views/knowledge/components/OutlinePanel.vue`：`open(...)` 记录可选 `knowledgeId`，在 `.op-detail-head` 新增无图标 `<el-button size="small" plain @click="askVisible = true">{{ t('chat.askChapter') }}</el-button>`，引入 `ContextualAskDrawer.vue`（传入 `activeKnowledgeId`/`activeFileId`/`fileName`/`detail?.title`/`detail?.headingPath`/`detail?.sourceChunks?.[0]?.preview`，监听 `@open-source="openSourceFromRef"` 复用既有 `previewRef`），`invalidateSession()` 与 `handleAuthChange()` 重置 `askVisible = false` 与 `activeKnowledgeId = null`。

### C. `/chat` 深链预选书目与 `QuickPortalDialog` 联动优化
6. **`frontend/src/views/chat/Chat.vue`**：
   - 引入 `useRoute, useRouter`（并同步在 `frontend/scripts/test-chat-view-lifecycle.mjs` 补齐 `vue-router` stub）；
   - 仅在 `getAuthContext().token` 存在时消费 `route.query?.knowledgeId`（支持单 ID 或逗号分隔正整数，去重上限 50，非法值忽略）与 `route.query?.q`（截断 ≤ 2000 预填输入框），消费后立即 `router.replace` 清理这两个 query 参数，确保 `onAuthChange` 换号绝不会从 URL 读回旧账号范围；
   - `onAuthChange` 顺手重置 `expandedRefMsgs.value = new Set()` 与 `expandedMetaMsgs.value = new Set()`。
7. **`frontend/src/features/waypoint/QuickPortalDialog.vue`**：
   - 书目行右侧在「地图」旁新增轻量「问本书」按钮直达 `/chat?knowledgeId=${book.id}`；
   - 修复第 133 行空态判断在无搜索词时忽略 `recentTrail.length` 的边界。
8. **国际化与测试**：
   - 同步更新 `frontend/src/locales/zh.ts` 与 `frontend/src/locales/en.ts`（完全对称，保留旧按钮文案不动）；
   - 新增真实 SFC 测试 `frontend/scripts/test-contextual-ask-drawer.mjs`；
   - 扩充 `frontend/scripts/test-learning-review-selfcheck-lifecycle.mjs`（覆盖 SM-2 自评显示、提交、状态更新与切题/换号丢弃迟到响应）与 `frontend/scripts/test-chat-view-lifecycle.mjs`（覆盖 `vue-router` stub、深链预选、非法 ID 过滤与换号防重读）。

## 验证命令

- `cd frontend && npm run build`（`vue-tsc -b && vite build` 退出 0）
- 跑全量 `frontend/scripts/test-*.mjs`（预期 **26/26** 全部通过，0 失败）
- 严禁修改后端 Java 文件、严禁 `git commit`。
