# 向量维度与集合初始化

唯一维度来源是现有 Spring embedding 配置：

```properties
spring.ai.dashscope.embedding.options.dimensions=${EMBEDDING_DIMENSIONS:1024}
```

默认显式指定 1024；部署方可通过 EMBEDDING_DIMENSIONS 覆写，例如 768。实际 DashScopeEmbeddingProperties.options 与知识/长期记忆初始化读取同一键，不再查询另一个集合来猜维度，也不兜底 1536。非正配置在构造 SDK client 前失败关闭。模型保持 text-embedding-v3；本轮不改变 EmbeddingService 的输出或计费契约，也不探测真实模型维度。

知识集合 knowledge_chunk_vector 仅校验，不自动创建、删除或改维度。SDK get 返回对象必须非空且 isSuccess，元信息必须非空、维度匹配并为 SERVING，才发布给后续读写。失败保留 null，由原 requireCollection 明确失败和检索 BM25 降级路径处理。

长期记忆 long_term_memory 先 describe。成功响应的元信息必须匹配维度且 SERVING；失败响应只有 SDK ErrorCode.INEXISTENT_COLLECTION.getCode() 才允许按配置维度创建。null、超时、权限、未知错误、成功但空/错维/未就绪都不会触发创建，不按 message 判断不存在。创建响应必须非空且成功；Response<Void> 的 output 为 null 本来合法。创建成功后仍要验证最终 get 句柄的成功、元信息、维度和 SERVING，不能凭创建返回就宣布可用。重复创建竞争和其他未知结果保守停用，不自动重试。

create 请求的 timeout(30) 是 SDK 按秒递减的轮询预算，SDK 约每5秒检查一次；RPC耗时另计，它不是30秒精确墙钟截止时间。没有额外就绪线程、后台恢复或无限轮询。

每次 init 开始先清除旧集合引用，任何失败都不能继续使用旧句柄。记忆不可用时 remember 直接返回、recall 返回空，判断发生在 embedding 之前；不会先消耗模型调用再报 SDK 不可用。正常用户隔离、去重、容量、TTL、内容截断和逐条操作检查继续原行为。

已有集合维度不匹配时本轮不自动修改、迁移、删除或重建旧向量。应由部署方另行核对配置与集合；本轮没有连接真实集合、模型、数据库、Redis 或 OSS，也没有启动应用。配置绑定和 SDK 构造/响应替身测试只证明受控初始化契约，不表示当前真实集合可用。

离线专项使用已审阅入口：`python -B -X utf8 scripts/test-offline.py --test VectorInitializationTest,VectorRetrievalDegradationTest,LongTermMemoryServiceImplTest,VectorStoreDeleteRetryTest --maven <本机mvn路径>`。测试以 mockConstruction 在 SDK 构造边界截断网络，真实服务 init、最小 Spring 属性绑定和受控存储读写保持实际代码执行；不会加载 Boot 应用或真实供应商 auto-config。既有故障降级测试也使用该边界，不再依赖“假 endpoint 应该连不上”的假设。
