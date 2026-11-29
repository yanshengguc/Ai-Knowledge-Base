# R65 文件上传边界与任务拒绝恢复、LLM Usage 防 NPE 及大纲超长标题截断

## 背景与根因
1. **`FileServiceImpl.uploadFile`（P2）**：
   - 未在上传 OSS 前校验 `fileName`（`VARCHAR(255)`）和 `contentType`（`VARCHAR(255)`）及入库前校验 `fileUrl`（`VARCHAR(500)`），超长入参会产生孤儿 OSS 对象并触发数据库 `DataIntegrityViolationException` 500。
   - 在 `fileMapper.saveFile` 写入 `PROCESSING` 后，若 `file.getBytes()` 抛 `IOException` 或 `docProcessExecutor` 拒绝提交抛 `RejectedExecutionException`，未将记录置为 `FAILED`，导致文件永久卡死在 `PROCESSING`（无法删除且阻塞同名覆盖）。
2. **`GenerationServiceImpl`（P2）**：
   - `generate` 仅判空 `promptTokens` 后直接对 `completionTokens` 拆箱 `.longValue()`；`generateStream` 未判空 `response.getMetadata()` 且在 `doOnComplete` 直接对 `promptTokens`/`completionTokens` 拆箱，上游返回部分 `Usage` 时抛 NPE 并丢弃已生成的正常回答。
3. **`OutlineIndexServiceImpl.indexFile` / `rebuild`（P2）**：
   - 未按 `outline_node.title(500)` 与 `heading_path(1000)` 长度上限截断，重建包含超长标题或深层路径的 Markdown 大纲时触发未捕获 `DataIntegrityViolationException` 500。

## 最小安全修复方案
- **`FileServiceImpl.uploadFile`**：上传 OSS 前校验 `originalName <= 255`、`contentType <= 255`；上传后若 `url > 500` 做尽力清理 OSS 并抛 `BusinessException`；`saveFile` 后在 `IOException` 与 `RejectedExecutionException`/`RuntimeException` 分支通过 `fileOperations.updateStatus(fileId, "FAILED", reason, "UNKNOWN")`（带二级兜底）落盘终态再抛 `BusinessException`。
- **`GenerationServiceImpl`**：抽取 `reportUsage(Usage, BiConsumer)` 对 `promptTokens`/`completionTokens` 双向判空（单侧缺失按 `0L` 归一，全空不回调），并在 `generateStream` 补齐 `response.getMetadata()` 判空。
- **`OutlineIndexServiceImpl.indexFile`**：新增代理对安全截断 `truncateToMaxChars(value, maxChars)`，落库前将 `title` 限长 `500`、`headingPath` 限长 `1000`（不改动 `MarkdownOutlineParser`）。
- 新增离线单测 `UploadGenerationAndOutlineGuardTest` 纳入 `scripts/test-offline.py` 白名单（75 → 76 类）。
