# 知识库列表跨标签换号收起删除确认框、导出按钮国际化与卡片边框层次细化

2026-11-16 复现，同日本机验收。

## 复现

1. 在知识库列表（`List.vue`）打开删除确认框（`ElMessageBox.confirm`）期间，另一标签页切换账号或退出登录（触发 `onAuthChange`），列表虽已切换或清空且 `deleting.clear()` 阻止了误删，但旧账号的删除确认框仍悬停在页面上，未像 `Chat.vue` 那样自动收起。
2. `List.vue` 顶部导出按钮文案硬编码为 `导出`，未接入 `t('knowledge.export')`，切换到英文语言（`en`）时仍显示中文。
3. `.card` 仅依赖浅色背景与阴影，缺少 `1px solid $color-border` 边框与悬浮/聚焦边框高亮，在暖纸（`paper`）和浅雾绿（`mist`）主题下卡片边界感偏弱。

## 行为与范围

仅修改 `frontend/src/views/knowledge/List.vue`、`frontend/src/locales/zh.ts`、`frontend/src/locales/en.ts` 及测试脚本 `frontend/scripts/test-knowledge-list-lifecycle.mjs`、`scripts/verify-knowledge-list-lifecycle.cjs`：
- `List.vue` 的 `onAuthChange` 在 `deleting.size > 0` 时调用 `ElMessageBox.close?.()`，仅在列表页自身存在待确认/进行中的删除操作时收起确认框，无删除操作时不额外触发。
- `zh.ts` 与 `en.ts` 新增 `knowledge.export`（`'导出'` / `'Export'`），`List.vue` 导出按钮改用 `{{ t('knowledge.export') }}`。
- `List.vue` 的 `.card` 增加 `border: 1px solid $color-border` 与 `&:hover, &:focus-within` 边框高亮。

## 验收

1. **原像 RED → 修后 GREEN**：`test-knowledge-list-lifecycle.mjs` 原像 30 项通过、2 项失败（`implementation/red-logic.log`）；修复后 32/32 全部通过（`implementation/green-logic.log`），`test-auth-session.mjs`（50/50）与 `test-knowledge-create-drafts.mjs`（31/31）均通过。
2. **主控 7 项回归**（`final/verification.json`）：知识库列表与新建草稿两组浏览器检查（其中确认框打开期间跨标签换号自动隐藏确认框且零 `DELETE` 请求）、列表逻辑（32/32）、新建草稿逻辑（31/31）、会话逻辑（50/50）、类型检查与生产构建全部退出码 0，本地服务正常关闭，源码哈希零漂移。首次冷启动尝试因 Vite 首次依赖优化重载保留在 `final-cold-attempt/`。
3. **独立复核**：Hydrogen 独立复核（`independent-review.md`）结论 **PASS**。
