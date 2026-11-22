# 索引完成与外部清理重试

文件与在线笔记沿用 `PROCESSING / SUCCESS / FAILED`。上传响应中的记录是处理中快照，处理结果以文件查询/列表保存的状态和 `errorMsg` 为准。在线笔记同步索引，但同样先保存 PROCESSING，确认后才保存 SUCCESS；失败保存 FAILED 与原因后向调用者抛错。

只有所有预期切片都有有效 ID、批量写入或逐条回退全部成功，并且按 ID 回读数量完整，才确认主索引完成。最终写入失败、缺少 ID、回读不完整或回读服务不可用都会使处理失败。已保存的 MySQL chunks 保留，现有 BM25 降级继续可用。重建索引按 chunk ID upsert，会覆盖已有向量并补齐缺失项；不代表文件状态自动修复。大纲仍是可选降级步骤，SUCCESS 不承诺大纲可用。

文件删除先确认该文件向量清空，再删除 chunks 和文件记录。知识库删除先确认全部文件向量清空，再开始任何本地级联删除。同名覆盖先完成新索引、确认全部旧版本向量清空，再删除旧版本地记录。任一外部向量清理失败时，原文件/知识库 ID 与全部目标本地记录仍保留，用户可稍后通过同一删除接口重试；跨进程重新启动后仍依靠现有数据库记录定位，不依赖进程内待办清单。覆盖清理失败时，新版本记录会保存 FAILED，原因区分“新索引已完成，旧版本向量清理未完成”。

清理可能已删除部分向量，故失败不等于旧向量全部保留。检索缓存仍在写入尝试的 finally 中失效，保留的 chunks 可用于 BM25；这不是分布式原子删除，也不提供后台自动重试。本地数据库在外部确认后发生独立故障，仍属于既有数据库失败处理边界。

向量清理每次查询严格限定 `file_id`，每页最多 100 条，最多 50 轮删除/5000 条。即使删除了末页，也必须再次查询并得到成功响应的空列表才返回成功。第 50 轮后允许一次只读确认，不执行第 51 轮删除；仍有残留则明确失败。不可用、null/错误响应、无效文档或 SDK 异常均不能视为清空。逐条失败/未确认项通过下轮查询进行有界重试。`null fileId` 维持无操作兼容。

权限与处理中护栏先于外部写入：PROCESSING 文件不能删除；含 PROCESSING 文件的知识库不能删除；同名覆盖遇到 PROCESSING 旧版会拒绝。这是查询时的快照护栏，不是跨请求或多实例互斥锁。

OSS 到期问题暂不处理，不更改实现/配置，也不连接真实 OSS。文件及覆盖清理中的 OSS 删除放在向量确认之后并按 best-effort 处理，OSS 失败不阻断已确认的清理。没有 schema、迁移、队列、新接口或前端状态变更。

验证通过已审阅离线入口运行：`python -B -X utf8 scripts/test-offline.py --test IndexingPostVerifyTest,IndexingReindexTest,VectorStoreDeleteRetryTest,FileServiceImplTest,FileDeleteGuardTest,KnowledgeDeleteCascadeTest,DocumentNoteOutlineTest,RetrievalCacheVisibilityTest,IndexingCompletionStateTest,ExternalCleanupRetryTest --maven <本机mvn路径>`。测试使用真实业务链与受控存储/SDK，不访问真实数据库、Redis、业务模型、向量服务或 OSS。
