# Round 75B 前端任务契约：网页 URL 一键抓取入库独立弹窗与 WEB 来源标识（P3-1）

- **任务身份**：`run_id=sprint-20261223-75b-fe-dev` / `task_id=FEAT-75B-FE` / `revision=1` / `dispatch_id=75b-url-import-frontend-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base\frontend`（当前唯一前端写者）
- **状态**：`[x]` 已完成（独立复核 PASS，25/25 前端单测与 `vue-tsc + vite build` 全绿）

## 用户目标与验收边界

用户可在任意书目详情页点击「网页导入」，粘贴公开文章/文档 URL（可选填自定义标题），一键抓取正文转 Markdown 并自动入库、切片、向量化与建大纲，同时文件列表优雅区分 `WEB` 来源标记，**零破坏全部既有 24 组前端测试与 `Detail.vue` / `NoteCreateDialog.vue` 白名单**。

1. **类型与 API 封装（`frontend/src/types/api.ts` & `frontend/src/api/modules/knowledge.ts`）**：
   - `api.ts` 新增 `UrlImportResultVO`（`title: string; sourceUrl: string; contentLength: number; preview?: string`）；
   - `api/modules/knowledge.ts` 新增 `importUrlToKnowledge(knowledgeId: number, data: { url: string; title?: string })` → `request.post<unknown, Result<UrlImportResultVO>>(\`/knowledge/${knowledgeId}/import-url\`, data)`。
2. **新增独立弹窗 `frontend/src/views/knowledge/components/UrlImportDialog.vue`**：
   - 表单含：网页链接 URL（必填，前端校验必须以 `http://` 或 `https://` 开头且非空，支持回车提交）、自定义标题（可选，留空自动提取网页标题）、说明提示（将自动提取正文转 Markdown 并索引、构建大纲）；
   - **完整生命周期卫生**：
     - `alive`、`dialogSession`、提交防重锁 `activeSubmit` + `importing`、`getAuthContext()` / `isAuthContextCurrent(ctx)`、`onAuthChange` 与 `onBeforeUnmount`；
     - 关闭弹窗或 `onAuthChange` 或 `knowledgeId` 变更时递增 `dialogSession`、清空输入与提示、复位 `importing`，在 `onAuthChange` 时若弹窗打开则通知关闭；
     - `importUrlToKnowledge` 返回后仅在 `alive && activeSubmit === op && isAuthContextCurrent(ctx)` 时弹成功提示（显示导入标题与字数）并 `emit('imported')`，且仅当 `dialogSession === op.session && props.visible` 时关闭弹窗（杜绝旧提交误关新弹窗或跨号污染）；
     - 保持暖纸编辑部审美。
3. **接入 `Detail.vue` 与 `FileListPanel.vue`（严守白名单约束！）**：
   - `Detail.vue`：
     - **严禁在 `Detail.vue` 新增任何 `@element-plus/icons-vue` 图标或 `@/api/modules/knowledge` 导入**（保护 `test-file-index-retry.mjs` 与 `test-mutation-drafts.mjs`）；
     - **严禁改动 `NoteCreateDialog.vue` 与「新建笔记」按钮文案**（保护 `verify-mutation-drafts.cjs`）；
     - 在 `.detail-header` 中「新建笔记」旁新增纯文本 `<el-button text @click="urlImportVisible = true">{{ t('knowledge.importUrl') }}</el-button>`，引入 `UrlImportDialog from './components/UrlImportDialog.vue'`，在 `resetReads()` 同步重置 `urlImportVisible.value = false`，监听 `@imported="loadFileList"` 刷新文档列表。
   - `FileListPanel.vue`：
     - 新增 `isWebSourced(f)` 识别 `f.fileType?.includes('source=web-import')`，在 `AI` 标签同位置以 `v-else-if="isWebSourced(f)"` 渲染轻量 `<el-tag size="small" type="info" effect="plain" class="web-tag">WEB</el-tag>`（不新增任何 import 或图标）。
4. **中英文文案与新增真实 SFC 单测**：
   - 更新 `frontend/src/locales/zh.ts` 与 `frontend/src/locales/en.ts` 补齐 `knowledge.importUrl*` 系列文案；
   - 新增 `frontend/scripts/test-url-import-dialog.mjs` 编译并测试真实 `UrlImportDialog.vue` SFC（搭配真实 `auth.ts`/`request.ts`/`knowledge.ts`），验证：非 `http(s)` / 空白 URL 本地拦截（0 POST）、并发双击防重锁、成功提交后回调 `imported` 并关窗、跨标签换号/登出清草稿并阻断滞后响应误关新窗、关闭重开会话隔离。

## 允许写入文件

- `frontend/src/types/api.ts`
- `frontend/src/api/modules/knowledge.ts`
- `frontend/src/views/knowledge/components/UrlImportDialog.vue`（新增）
- `frontend/src/views/knowledge/Detail.vue`
- `frontend/src/views/knowledge/components/FileListPanel.vue`
- `frontend/src/locales/zh.ts`
- `frontend/src/locales/en.ts`
- `frontend/scripts/test-url-import-dialog.mjs`（新增）

## 验证命令

- `npm run build`（`vue-tsc -b && vite build`）
- 跑全部 **25 组** `frontend/scripts/test-*.mjs`（含新增 `test-url-import-dialog.mjs`），全部退出码 0，0 失败。
- 不触碰后端文件、不执行 git commit。
