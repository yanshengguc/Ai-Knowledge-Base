# 知识详情文件删除与在途文件列表快照

2026-11-21 复现，同日本机验收。

## 复现

在知识详情页（`Detail.vue`）中，新建笔记成功后触发在途 `GET /api/file/list/1`（不可变快照含 `[101, 202]`）。若该请求尚未返回时用户删除文件 `101`（`DELETE /api/file/101` 成功），`onFileDeleted(101)` 此前仅执行本地过滤与 `uploadPanelRef.value?.resetIf(101)`，未中止在途的 `fileListController`。随后删除前快照到达并覆盖 `fileList.value`，导致已删除文件 `101` 在页面重新出现。`work/bug-sweep-20261121-43-audit/verify-file-delete-snapshot.cjs` 在原像静态产物上稳定复现该问题（失败删除 503 对照保持正常）。

## 行为与范围

仅修改 `frontend/src/views/knowledge/Detail.vue` 与测试脚本 `frontend/scripts/test-mutation-drafts.mjs`，并将复现脚本 `scripts/verify-file-delete-snapshot.cjs` 纳入主仓回归：
- `Detail.vue` 的 `onFileDeleted(fileId)` 在立即本地过滤与调用 `resetIf(fileId)` 后，若存在在途 `fileListController`，立即中止并清空该控制器，再调用 `void loadFileList()` 拉取删除后的最新列表（使删除前旧快照作废且保留并发新增的笔记文件）。
- 若删除时没有在途文件列表读取（`fileListController === null`），仍只做局部移除，不发额外 GET。
- 删除取消或失败（503）时 `FileListPanel` 不触发 `deleted` 事件，不干扰在途的合法文件列表读取。

## 验收

1. **原像 RED → 修后 GREEN**：`test-mutation-drafts.mjs` 新增 3 项用例，原像 41/43（2 项失败，`implementation/red-logic.log`），修后 43/43 全部通过（`implementation/green-logic.log`）；`test-file-lifecycle.mjs` 44/44 通过。
2. **主控 8 项静态产物回归**（`final/verification.json`）：生产 `build`、`file-delete-snapshot`（与 `43-audit` 逐字节一致，成功删除中止旧 GET 并补读 3 次后仅显示 `202`、失败 503 对照不取消旧 GET 且保留 `101` 与 `202`）、`detail-read`、`file-lifecycle`、`mutation-drafts-ui`、`file-lifecycle-logic`、`mutation-drafts-logic`、`typecheck` 全部退出码 0，静态服务关闭，源码与 dist 哈希零漂移。
3. **独立复核**：`independent-review.md` 结论 **PASS**。
