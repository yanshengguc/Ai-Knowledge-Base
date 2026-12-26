# Round 72B 任务契约：聊天限定书目范围选择器（P1-2）与句内引用角标侧滑高亮（P1-4）前端实现

- **任务身份**：`run_id=sprint-20261222-72b-dev` / `task_id=FEAT-72B` / `revision=1` / `dispatch_id=72b-chat-scope-citations-frontend-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base\frontend`（当前唯一前端写者）
- **状态**：`[x]` 已完成（独立复核 PASS + 主控 24 组前端单测、build 与真机 3 屏截图验收通过）

## 用户目标与验收边界

1. **P1-2 聊天限定书目范围选择器（NotebookLM 风格）**：
   - `frontend/src/stores/chat.ts`：
     - **硬约束**：严禁改动 `import { chat as apiChat, clearChat as apiClearChat } from '@/api/modules/knowledge'` 语句格式，严禁新增其他 `@/` 导入（保护 `test-chat-cancellation.mjs`）；
     - `StreamRequest` 增加可选 `knowledgeIds?: number[]`；`sendStream(message, enableWebSearch = false, enableAgent = false, knowledgeIds?: number[])` 在 `knowledgeIds` 非空时去重写入 `request.knowledgeIds`，为空时不传（或省略）保持 100% 向后兼容；`retry()` 自动沿用 `assistantMsg.request.knowledgeIds`。
   - `frontend/src/api/modules/knowledge.ts`：`chat(message: string, knowledgeIds?: number[])` 可选透传 `knowledgeIds`。
   - 新增 `frontend/src/views/chat/components/ChatScopePicker.vue`：
     - 轻量书目范围选择器（默认展示「全部知识库」，勾选 1+ 本书后展示「已选 N 本书」并带一键清空 `×`）；
     - 使用原生轻量下拉面板（含搜索过滤、书目勾选列表、分类小标与「恢复全部知识库」按钮），不引入多余 Element Plus 强依赖，视觉风格遵循暖纸/编辑部克制配色；
     - 完整生命周期卫生：懒加载 `getKnowledgeList2(ctrl.signal)`、关闭/卸载/换号均中止在途请求、`getAuthContext()` + `isAuthContextCurrent(ctx)` 防过期覆盖、`onAuthChange` 立即清空选中 `modelValue` 与书目缓存、无 token 不发匿名 GET。
   - `frontend/src/views/chat/Chat.vue`：
     - 在输入工具栏接入 `<ChatScopePicker v-model="selectedKnowledgeIds" />`；发送时将非空 `selectedKnowledgeIds` 传给 `chatStore.sendStream(...)`；跨标签换号/登出时自动清空 `selectedKnowledgeIds`。

2. **P1-4 句内引用角标 `[1][2]` 一键点击侧滑高亮原文**：
   - `frontend/src/views/chat/Chat.vue`：
     - 保持 `renderMarkdown` 全局行为不变；在 `Chat.vue` 中新增 `renderMessageContent(msg: MessageItem)`：先走 `renderMarkdown(msg.content)`（已过 DOMPurify），仅当 `msg.role === 'assistant' && msg.references?.length` 时，对 HTML 标签外的纯文本安全替换为角标按钮 `<button type="button" class="inline-cite-btn" data-cite-idx="${n - 1}" title="...">[${n}]</button>`；
     - **严禁误伤**：跳过 `<pre>`、`<code>`、`<a>`、`<button>` 标签内部文本（代码块中 `arr[1]` 绝不能被替换）；仅替换 `1 <= n <= msg.references.length` 的合法编号，越界如 `[9]` 保持原文本；`title` 属性必须 HTML 转义防注入；
     - `.msg-content` 绑定 `@click="onMessageContentClick($event, msg)"`：命中 `button[data-cite-idx]` 时取 `msg.references?.[idx]` 并调用 `onJumpReference(refItem)`，侧滑打开 `WaypointPreviewDrawer` / `FilePreview` 精准滚动高亮对应切片；
     - 文末 `.msg-refs` 引用项标题左侧同步显示 `[1]`、`[2]` 序号徽标，与正文句内角标一一对应。

3. **中英文文案与全量测试兼容**：
   - 更新 `frontend/src/locales/zh.ts` 与 `frontend/src/locales/en.ts` 补齐范围选择器与角标提示文案；
   - 更新 `frontend/scripts/test-chat-view-lifecycle.mjs`（补齐 `./components/ChatScopePicker.vue` 桩，新增句内 `[1][2]` 角标转换/跳过 `<code>`/`<pre>`/越界保护/点击触发 `openFile` 与范围透传/换号清范围测试）；
   - 新增 `frontend/scripts/test-chat-scope-picker.mjs` 对真实 `ChatScopePicker.vue` SFC 验证：懒加载、关窗中止、无 token 阻断、过期请求不覆盖新会话、跨标签换号清空已选范围与书目列表。

## 允许写入文件

- `frontend/src/stores/chat.ts`
- `frontend/src/api/modules/knowledge.ts`
- `frontend/src/views/chat/components/ChatScopePicker.vue`（新增）
- `frontend/src/views/chat/Chat.vue`
- `frontend/src/locales/zh.ts`
- `frontend/src/locales/en.ts`
- `frontend/scripts/test-chat-view-lifecycle.mjs`
- `frontend/scripts/test-chat-scope-picker.mjs`（新增）

## 验证命令

- `npm run build`（`vue-tsc -b && vite build`）
- 跑全部 `frontend/scripts/test-*.mjs`（全部 24 组退出码 0，0 失败）
- 严禁修改后端文件、不执行 git commit。
