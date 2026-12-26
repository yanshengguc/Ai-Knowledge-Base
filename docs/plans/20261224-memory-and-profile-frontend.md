# Round 77B 任务契约：P2-4 前端（L3 研习薄弱点画像 + L2 可见可编辑长期记忆工作台）

- 状态：[x] 已完成（2026-12-24 build + 27/27 脚本 0 失败 + 无头 Chrome 4 屏真机实拍，独立复核首轮 1 P1 + 3 P2 整改后复审 PASS）
- 对应路线图：`docs/ROADMAP-V2-OPTIMIZATION.md` -> `P2-4`
- 负责角色：Round 77B Frontend Implementer（单写者，仅限 `frontend/**`）
- 严禁触碰：任何后端文件（`src/**`, `pom.xml`, `scripts/test-offline.py`）、`frontend/src/stores/chat.ts`、`frontend/src/views/knowledge/components/FilePreview.vue`、`frontend/src/views/chat/components/ChatScopePicker.vue`、任何 `git commit` / `git push`。

---

## 1. 目标与入口布局（方案 3B：独立页 + 侧边栏 + Ctrl+K + 研习问答抽屉）

1. **核心共享面板**：`frontend/src/features/memory/MemoryProfilePanel.vue`
   - 内聚全部 L3 个人研习薄弱点与掌握度画像 + L2 可见可编辑 AI 长期记忆 UI 与生命周期管理。
   - Props：`mode?: 'page' | 'drawer'`（默认 `'page'`）、`active?: boolean`（默认 `true`；抽屉模式下关闭态不发请求，打开后加载）。
   - Emits：`ask-in-chat(payload: { knowledgeId: number; q: string })`、`request-close()`。
2. **多入口直达（严格遵守全部测试白名单）**：
   - **独立页**：`frontend/src/views/memory/MemoryProfile.vue`，路由 `frontend/src/router/index.ts` 新增 `{ path: 'memory', name: 'memory', component: () => import('@/views/memory/MemoryProfile.vue') }`。
   - **侧边栏**：`frontend/src/layouts/Layout.vue` 在「研习」分组（`/review`、`/chat` 旁）新增 `<el-menu-item index="/memory">`；**严禁新增任何 `@element-plus/icons-vue` 图标或非 `.vue` 导入**，直接复用 `Layout.vue` 现有已导入图标（如 `DataAnalysis` 或 `Collection`）。
   - **快捷传送门**：`frontend/src/features/waypoints/QuickPortalDialog.vue` 在 `shortcuts` computed 中新增 `{ path: '/memory', label: t('nav.memory') }`（零新导入）。
   - **研习问答页就地抽屉**：
     - 新增 `frontend/src/features/memory/MemoryProfileDrawer.vue`（包裹 `el-drawer` + `MemoryProfilePanel.vue`，`mode="drawer"`）。
     - 在 `frontend/src/views/chat/Chat.vue` 工具栏 `.toolbar-right` 放置轻量按钮（**严禁新增 `@element-plus/icons-vue` 图标**，复用白名单内已有图标 `DataAnalysis` 或 `CollectionTag`）打开 `MemoryProfileDrawer`；接收 `@ask-in-chat` 直接设置 `selectedKnowledgeIds.value = [payload.knowledgeId]`、`input.value = payload.q` 并关闭抽屉，实现零跳转就地追问。
     - 同步在 `frontend/scripts/test-chat-view-lifecycle.mjs` 为 `@/features/memory/MemoryProfileDrawer.vue` 增加 1 行空组件 stub（不弱化任何既有断言）。
3. **国际化**：更新 `frontend/src/i18n/zh.ts` 与 `frontend/src/i18n/en.ts` 补齐 `nav.memory` 及全部 `memory.*` 文案。

---

## 2. 后端接口契约（严格对齐 77A）

### 2.1 `frontend/src/api/learning.ts`（仅追加，不改既有导出）
- `getLearningProfile(signal?: AbortSignal): Promise<LearningProfileVO>` -> `GET /api/learning/profile`
- 返回类型：
  ```ts
  export type WeakChapterReason = 'due' | 'rating_again' | 'rating_hard' | 'low_ease' | 'after_reveal'
  export interface LearningProfileBookVO {
    knowledgeId: number
    title: string
    category?: string | null
    recordCount: number
    answeredCount: number
    masteredCount: number
    dueCount: number
    weakCount: number
    masteryRate: number
  }
  export interface LearningProfileCategoryVO {
    category: string
    bookCount: number
    recordCount: number
    masteredCount: number
    dueCount: number
    weakCount: number
    masteryRate: number
  }
  export interface LearningProfileWeakChapterVO {
    recordId: number
    knowledgeId: number
    knowledgeTitle: string
    fileId: number | null
    fileName?: string | null
    nodeId?: number | null
    chapterTitle: string
    question: string
    reason: WeakChapterReason
    easeFactor?: number | null
    intervalDays?: number | null
    lastRating?: string | null
    dueAt?: string | null
  }
  export interface LearningProfileVO {
    recordsAvailable: boolean
    scheduleEnabled: boolean
    totalBooks: number
    totalRecords: number
    answeredCount: number
    masteredCount: number
    dueCount: number
    weakCount: number
    overallMasteryRate: number
    books: LearningProfileBookVO[]
    categories: LearningProfileCategoryVO[]
    weakChapters: LearningProfileWeakChapterVO[]
  }
  ```

### 2.2 `frontend/src/api/memory.ts`（新增）
- `getMemoryStatus(signal?: AbortSignal)` -> `GET /api/memory/status`
  - 返回 `{ enabled: boolean; available: boolean; reason?: string | null; maxLength?: number; maxPerUser?: number; governanceEnabled?: boolean }`
- `getMemoryList(params: { page?: number; size?: number; includeDeleted?: boolean; q?: string }, signal?: AbortSignal)` -> `GET /api/memory`
  - 返回 `{ available: boolean; page: number; size: number; total: number; list: MemoryRecordVO[] }`
- `createMemory(content: string)` -> `POST /api/memory` (`{ content }`) -> 返回 `MemoryRecordVO`
- `updateMemory(id: string, content: string)` -> `PUT /api/memory/${encodeURIComponent(id)}` (`{ content }`) -> 返回 `MemoryRecordVO`
- `deleteMemory(id: string)` -> `DELETE /api/memory/${encodeURIComponent(id)}` -> 返回 `MemoryRecordVO`
- `retryMemories(limit = 10)` -> `POST /api/memory/retry` (`params: { limit }`)

---

## 3. UI 与交互规范（暖纸编辑部风格，低 AI 味）

- 严格沿用 `src/styles/tokens.scss` 暖纸底色 (`$color-bg` / `$color-bg-card`)、`$font-family-serif` 标题、`tabular-nums` 统计数字、克制 1px 暖灰边框与 3px 书脊色条；禁用渐变背景、霓虹徽标与冗余嵌套卡片。
- 顶部单行分段胶囊切换「研习薄弱点画像 (L3)」与「AI 长期记忆 (L2)」，默认显示 L3（无需任何配置即刻可用）。
- **L3 研习薄弱点画像**：
  1. 4 张紧凑指标卡（已自测题数、整体掌握率含 3px 暖绿底轨、待复习点击可去 `/review`、薄弱章节数）。
  2. 分书目掌握进度条列表（显示书名、分类、已掌握/总题数、3px 细轨进度条；点击书目可按书筛选薄弱章节，另有跳转书目详情按钮）。
  3. Top 8 薄弱章节行动卡片：左侧 3px 书脊色条（`due` / `rating_again` 用 `$color-danger`，其余用 `$color-accent`），显示章节标题、书名/文件名、低饱和原因微标（`已到期` / `自评忘了` / `自评吃力` / `易遗忘` / `看过解析`）、可选 SM-2 间隔与易度系数，操作按钮：
     - **针对性提问**：拼接自然提问词（如 `我在《${book}》的「${chapter}」仍不够扎实，请围绕「${question}」帮我梳理核心易错点并出一道辨析题`），抽屉模式 `emit('ask-in-chat', { knowledgeId, q })`，独立页模式 `router.push({ path: '/chat', query: { knowledgeId: String(item.knowledgeId), q } })`。
     - **去复习**（当 `reason === 'due'` 时跳 `/review`）与 **看原文**（当 `item.fileId` 存在且 `inject('aikb-preview-portal', null)` 可用时直接唤起全局原文预览浮层，传 `{ fileId: item.fileId, fileName: item.fileName || item.chapterTitle, knowledgeId: item.knowledgeId, nodeId: item.nodeId ?? undefined }`）。
  4. 无学习记录或 `recordsAvailable === false` 时显示柔和引导空态（引导前往书库做章节自测），绝不弹红错。
- **L2 可见可编辑 AI 长期记忆**：
  1. **绝不弹红错铁律**：始终先调 `GET /api/memory/status`；当 `status.available === false` 时**绝不**继续请求 `GET /api/memory`，直接展示暖纸说明卡片（按 `reason` 解释未开启/未建表/配置无效，引导先使用 L3 画像），确保 `ElMessage.error` 为 0 次。
  2. 可用态工具栏：关键词搜索框（300ms 防抖请求后端 `q`，支持清空与回车）、`+ 记一条记忆` 内联折叠输入框（带 `trim().length / maxLength` 计数、空串与超长阻断、`creating` 防连点锁）、以及当存在 `PENDING`/`FAILED` 记录时的「补同步索引」按钮。
  3. 列表行：正文展示、同步态微标（`READY` 极淡或隐藏，`PENDING`/`FAILED` 清晰标注）、创建/到期时间（`tabular-nums`）、行内编辑（切 textarea + `保存`/`取消` + `Esc` 取消 + 未改动直接退出 + 行级 `savingIds` 锁）、二次确认删除（`ElMessageBox.confirm` + 行级 `deletingIds` 锁）。
  4. `total > size` 时展示简洁分页条。

---

## 4. 生命周期卫生铁律（必须全部实现并通过单测）

- `alive` 标志：`onBeforeUnmount` 置 `false`，所有异步回调必须先判 `alive`。
- 分通道 `AbortController`：`profileCtrl` 与 `memoryCtrl` 独立管理，取消/卸载/重查/切号互不误伤；搜索防抖定时器在卸载与切号时 `clearTimeout`。
- `AuthContext` 校验 + `onAuthChange`：
  - 每次请求捕获 `const ctx = getAuthContext()`，仅在 `alive && !ctrl.signal.aborted && isAuthContextCurrent(ctx)` 时回填数据；跨号或同 token 重新登录（generation 变化）静默丢弃结果、不弹任何 Toast。
  - `onAuthChange` 时：中止所有在途请求、清除防抖定时器、重置 `profile` / `memoryStatus` / `memories` / 搜索词 / 书目筛选 / 新建草稿 / 行内编辑态与全部行级锁；仅在 `openConfirms.size > 0` 时调用 `ElMessageBox.close()`；抽屉模式关闭抽屉。
- 行级并发锁：`creating`（带 session 令牌防切号晚归清错新草稿）、`savingIds: Map<string, AuthContext>`、`deletingIds: Map<string, AuthContext>`、`openConfirms: Set<symbol>`；A/B 两行并行操作互不阻塞；同 ID 删除防重入；取消/失败后释放锁允许重试；卸载/切号期间迟到的 confirm resolve 严禁发出 `DELETE`。

---

## 5. 验收测试要求

1. 新增真实 SFC 测试脚本 `frontend/scripts/test-memory-profile.mjs`，覆盖：
   - `memory/status` 返回 `available: false` 时不发 `GET /api/memory`、展示温和提示、0 次 `ElMessage.error`；
   - L3 画像指标/分书/薄弱点渲染、点击「针对性提问」触发 emit（drawer 模式）与 `router.push('/chat?knowledgeId=...&q=...')`（page 模式）、点击「看原文」唤起 `aikb-preview-portal`；
   - L2 新增（含校验与防双击）、行内编辑（含行锁、无改动跳过）、二次确认删除（含同 ID 去重、AB 并行、取消解锁）；
   - 快速搜索/刷新乱序淘汰（旧请求中止且晚归不覆盖新数据、不提前灭 loading）；
   - 跨号与同 token `onAuthChange` 全清理（中止在途 GET、清空草稿与筛选、仅打开时关 confirm、阻断迟到 confirm 发出 `DELETE`）；
   - 组件卸载清理（无 Toast、无路由跳转、无幽灵请求）。
2. 全量通过 `cd frontend && npm run build` 以及全部既有测试脚本（含 `test-auth-session.mjs`、`test-chat-view-lifecycle.mjs`、`test-knowledge-list-lifecycle.mjs`、`test-learning-review-selfcheck-lifecycle.mjs`、`test-waypoint-components-lifecycle.mjs` 和新增 `test-memory-profile.mjs`）。
