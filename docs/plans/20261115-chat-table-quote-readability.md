# 聊天消息中的宽表格、长引用可读性与分隔线（B-111）

2026-11-15 在当前未提交工作区复现，完成独立复核与本机静态构建验收。

## 复现

用户消息气泡（`.msg-row.user .msg-bubble`）使用主色背景与白色文字 `#fff`，而 `Chat.vue` 的 `.markdown-body :deep(th)` 和 `:deep(tbody tr:nth-child(even))` 仅设置了浅色背景 `$color-bg` 未指定正文颜色，导致用户在聊天中发送 Markdown 表格时，表头与偶数行出现浅底白字，在 `paper`、`white`、`mist` 三套配色下对比度仅为 `1.109`、`1.064`、`1.101`（低于 `4.5:1`）。同时，`:deep(table)` 此前仅在 `@media (max-width: $bp-md)` 下启用 `display: block; max-width: 100%; overflow-x: auto; white-space: nowrap;`，桌面端（1440×900）18 列宽表格在气泡内被 `word-break: break-word` 挤压成单字符竖排，无法局部横向滚动。

## 行为与范围

仅修改 `frontend/src/views/chat/Chat.vue` 与回归脚本 `scripts/verify-chat-code-contrast.cjs`：
- `.markdown-body :deep(table)` 在全视口统一启用 `display: block; max-width: 100%; overflow-x: auto; white-space: nowrap; background: $color-bg-card; color: $color-text;`，`:deep(th)` 与 `:deep(tbody tr:nth-child(even))` 显式设置 `color: $color-text; background: $color-bg;`，使桌面与移动端用户/助手表格均可局部横向滚动且表头、奇偶行对比度均大于 `11.8:1`。
- `.markdown-body :deep(blockquote)` 使用 `color: $color-text; overflow-wrap: anywhere;`，确保长无空格引用串在 375px 窄屏气泡内自动折行不溢出。
- `.msg-refs`、`.msg-status`、`.msg-actions` 顶部分隔线由硬编码 `rgba(0, 0, 0, 0.06)` 统一为主题变量 `$color-border`。

## 验收

1. **RED → GREEN 浏览器验证**：在未修改的 `Chat.vue` 上运行扩展后的 `scripts/verify-chat-code-contrast.cjs`（覆盖桌面 1440×900 与手机 375×812 × 三套主题共 42 项检查），原像 6 项表格检查失败（`implementation/red/results.json`）；应用 CSS 修改后 42 项全部通过（`implementation/green/results.json`）。
2. **主控静态构建与 7 项回归**：`run_final.py` 先执行静态构建并校验产物哈希不变，随后对同一静态包运行 `chat-code-contrast`、`chat-history-clear`、`chat-history-departure`、`chat-history-send`、`chat-cancellation` 及 `vue-tsc` 类型检查，7 项命令退出码均为 0，本地回环静态服务正常关闭，源码与静态产物哈希零漂移。
