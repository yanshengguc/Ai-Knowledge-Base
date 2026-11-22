# 跨标签页换号后的知识库列表

2026-11-15 复现，同日本机验收。

## 复现

第 31 轮起，`auth.ts` 会把其他标签页的 `akb_token` 变更通知给当前标签页。知识库列表收到通知后清空了原账号的卡片、分类和待执行的筛选请求，却没有为新账号重新读取。另一标签页从 A 切换到 B 后，列表停在“知识库为空”状态，直到用户手动输入搜索词。`scripts/verify-knowledge-list-lifecycle.cjs` 在原像上等待 B 的条目 `Beta 91` 超时。

## 行为与范围

只改 `frontend/src/views/knowledge/List.vue` 的 `onAuthChange` 回调，并同步更新关联测试（`frontend/scripts/test-knowledge-list-lifecycle.mjs`、`frontend/scripts/test-knowledge-create-drafts.mjs`、`scripts/verify-knowledge-list-lifecycle.cjs`）：原有清理（取消导出、待确认删除、读取与防抖、新建草稿）保持不变；通知中的新 token 非空时，回到第 1 页并重新读取列表与分类。token 为空（退出登录、401）时不发请求，与原行为一致。同标签页登录发生在 `/login`，此时列表未挂载，不受影响。关键词与分类筛选保留，新账号没有该分类时显示“无匹配结果”及清除筛选按钮。

## 验收

1. **原像 RED**：逻辑测试 31 项中 3 项失败（同 token、A-B-A、第 2 页换号三项新断言），`implementation/red-logic.log`；浏览器检查在换号后等待 `Beta 91` 超时，`implementation/red-browser/`。首次浏览器 RED 因 Vite 冷启动依赖优化重载在预热阶段超时，保留在 `implementation/red-browser-cold-attempt/`，不计为缺陷证据。
2. **修复后**：逻辑测试 31/31 通过（`implementation/green-logic.log`），新建草稿逻辑测试 31/31 通过。
3. **主控 7 项回归**（`final/verification.json`）：知识库列表与新建草稿两组浏览器检查、列表逻辑、新建草稿逻辑、会话逻辑、类型检查、构建，退出码均为 0，独立服务正常关闭，源码哈希无漂移。
4. **测试调整**：旧用例断言“换号后不自动 GET”，现改为：清空 token 仍不发请求；同 token 与 A-B-A 各自只为当前账号读取一次第 1 页，被取代的 B 读取被中止，旧分类迟到响应被忽略。`test-knowledge-create-drafts.mjs` 中触发 `auth.setToken(...)` 的 3 条挂起创建用例同步计入换号重载的 2 次 GET，并继续严格断言过期创建请求本身不触发额外 GET。浏览器换号段落在每次切换后等待网络空闲，避免下一步把正常读取当作意外中止。打开删除确认后换号仍不会在任一身份下发出 DELETE。

## 留待后续

打开删除确认框后另一标签页换号，确认框仍停留在 B 的列表上，点击确定不会删除也没有提示。聊天页在同一场景会收起确认框，可考虑对齐。
