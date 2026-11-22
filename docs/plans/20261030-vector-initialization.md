# OPT-03 向量维度与集合初始化一致性

状态：[x] 本机完成；V4独立复核PASS，V5主控最终验收通过。run_id=vector-init-20261030，revision=1。用户授权继续本机优化；沿用scrum-dev，实施与独立复核分开。基线HEAD=f1b3c8741ea699a0fd4433e9ec446147cb9cf20c和513个当前文件；SHA256/dirty清单见本轮证据目录before.json及before-status.txt。

## 工作项

1. V1 只读调查实际embedding维度来源、知识/长期记忆集合初始化、SDK不存在判据、现有测试与降级链路；返回具体证据和有效复现建议。
2. V2 主控据证据定最小行为契约、允许范围和验收；备份受影响文件原字节。
3. V3 唯一实施者先有效RED，再最小实现及必要专项回归；实施最多初次加一次纠正。
4. V4 非实施者独立复核真实diff、测试承重和副作用边界。
5. V5 主控必要统一回归、哈希/范围核验及HANDOFF/backlog/sprint/优化路线/委派日志交接。

## 当前候选与边界

待办OPT-03记载长期记忆新集合维度从知识集合推断，失败兜底1536，以及任意describe失败均当不存在。先核对实际代码，不把历史记载直接当本轮事实。不扩大到记忆正文持久化、重建向量、自动恢复/迁移或容量治理重构。

保留全部既有dirty，不reset/clean/stash/commit/push/部署。禁止应用启动、连接现有数据库/Redis/模型/向量/OSS、读取应用凭据或操作真实集合，不调用真实embedding，不重切旧资料或重跑旧迁移。OSS过期继续暂不处理。实现与验收仅纯离线受控对象/配置绑定/SDK响应替身；不以启动不抛错宣称真实向量可用。不探测模型通道或增加付费预算。

主控独占共享HANDOFF/backlog/sprint/优化路线/本任务卡/委派日志；共享根目录仅一位实施者。调查只写证据目录，不能写仓库或运行构建/测试。确认SDK错误语义优先读取现有依赖源码/类型和官方资料，不凭印象或错误字符串推断不存在。

证据目录：C:\Users\yansheng\Documents\Codex\2026-10-30\c-users-yansheng-ideaprojects-ai-knowledge\work\vector-init-20261030。


## V2 最小行为契约（A1–A7）

调查已确认：长期记忆init把任意describe非成功当作不存在、知识集合查询失败即兜底1536、不检查create响应、不校验已有维度；知识VectorStore仅get，而SDK1.0.21在describe失败时也可能返回非null失败对象。记忆不可用时remember/recall仍可能先embedding。当前模型text-embedding-v3，真实绑定键为spring.ai.dashscope.embedding.options.dimensions，未显式声明维度。SDK不存在码必须引用ErrorCode.INEXISTENT_COLLECTION.getCode()，不按message或任意非0判定；CreateCollectionRequest.timeout按5秒轮询递减秒数，null可能持续等待，create成功Response<Void>本来没有output。

- A1 唯一维度来源：显式声明spring.ai.dashscope.embedding.options.dimensions默认1024，两个集合初始化读取同一Spring embedding配置键；无需新造dashvector.dimension或查询知识集合来推断。非默认有效维度（例如768）在实际选用的embedding options绑定与两个初始化路径保持一致；非法非正维度不发SDK调用，降级失败关闭。不更换模型或自动改变已有集合/向量。
- A2 知识集合只校验：不新增知识集合create/delete行为。get得到的对象必须非null、SDK成功、元信息非null、dimension匹配配置、status=SERVING才发布给后续读写。异常、权限/网络/不存在/未就绪/维度不符都保留null不可用，现有requireCollection错误与BM25降级边界保持。
- A3 记忆集合仅确切不存在时创建：describe成功但元信息缺失/维度不符/状态不是SERVING，或非成功且不为INEXISTENT_COLLECTION，均失败关闭且不create。只有明确不存在才使用配置维度创建long_term_memory，不再describe知识集合或回退1536。create使用显式30秒SDK轮询预算，避免无界等待；它不是包含RPC耗时的精确墙钟deadline。重复创建竞争、未知或失败结果均保守停用，无自动重试/删除。
- A4 创建和获取后确认：create响应必须非null且isSuccess，不要求Void output非null；随后拿到的collection仍须满足A2的成功/元信息/维度/SERVING条件才发布。任何初始化开始先清除旧collection引用，失败不能留下旧可用对象或失败SDK对象。正常已有和创建后成功路径仍可读写。
- A5 记忆降级不消耗embedding：collection不可用时remember直接返回、recall返回空列表，均发生在embedding与collection操作之前。既有用户隔离、正常记忆去重/容量/TTL、正文截断和逐条操作结果检查不变；不引入持久队列、补偿、自动恢复或修改API。
- A6 有效离线回归：用受控SDK client/collection及响应/异常替身复现原实现的错误创建、1536维度、未核验、失败后embedding等；禁止假endpoint仍构造真实客户端发请求。现有VectorRetrievalDegradationTest两项init夹具修正为SDK构造边界替身。新测试只使用最小Spring配置/绑定，不加载Boot应用、凭据或真实外部服务。测试覆盖已有匹配/不匹配/空meta/未就绪、确切不存在、鉴权/网络/未知错误、create失败/空响应及创建后不匹配/失败、失败引用清空、不可用零embedding、正常操作保持。
- A7 主控统一验收与边界：独立复核真实代码/有效RED/当前源码哈希后，主控跑已审阅离线Java全组与离线runner Python防护；无前端/SQL改动不机械重跑对应旧套件。仅代表受控初始化/配置与降级契约，不代表真实集合可用、真实应用启动或部署验收。

### 允许实施范围

既有文件5个及必要兼容夹具1个：LongTermMemoryServiceImpl.java、VectorStoreServiceImpl.java（均src/main/java/com/yansheng/aiknowledgebase/service/impl）、src/main/resources/application.properties、src/test/java/com/yansheng/aiknowledgebase/VectorRetrievalDegradationTest.java、scripts/test-offline.py（只将新纯测试加入已审阅白名单）；src/test/java/com/yansheng/aiknowledgebase/LongTermMemoryServiceImplTest.java仅在新增不可用guard确实影响已有夹具时最小适配，不弱化正常治理断言。

可新增：src/test/java/com/yansheng/aiknowledgebase/VectorInitializationTest.java、docs/vector-initialization.md；如两处校验存在实质重复，可新增一个小型src/main/java/com/yansheng/aiknowledgebase/service/VectorCollectionInitializer.java辅助，禁止扩成通用provider/迁移框架。EmbeddingServiceImpl只读，不改变embedding输出/计费/批量契约；若真实配置绑定需要其他文件，先说明证据让主控修订，不能自行扩范围。

主控已备份6个可能实施旧文件及5个共享文档，原字节与before.json一致。共享文档由主控独占，不允许实施者修改HANDOFF/backlog/sprint/优化路线/任务卡/委派日志。旧默认回归中的任何真实出网夹具必须先收口，再跑全组；仅通过新类数不能证明现有调用方兼容。

### 验证入口与执行预算

实施者仅相关专项：`python -B -X utf8 scripts/test-offline.py --test VectorInitializationTest --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd`，以及已审阅的VectorRetrievalDegradationTest、VectorStoreDeleteRetryTest、LongTermMemoryServiceImplTest；Maven离线-o不替代代码无出网审查。输出/退出码/XML/源hash写本轮attempt1。

用户未指定截止时间；单一实施者独占target，不并发构建。首次实施加最多一次基于复核事实的纠正，预期RED不计失败；第二次完成交付仍有阻断则主控接手。外部动作次数为0，无SDK探测、真实模型、数据库、向量、Redis或OSS调用。


V1报告已完成：investigation.md含本机SDK1.0.21字节码/metadata证据与官方链接。主控采纳初始化/绑定/降级契约；本轮不增加EmbeddingServiceImpl返回数组维度校验，该建议属于额外响应验证范围，不是统一配置的必要前置。A1使用真实DashScopeEmbeddingProperties的最小绑定检查，证明同一现有配置键控制模型options和初始化，不调用EmbeddingModel.dimensions探测，不加载应用。

V3 dispatch=vector-implement-01由/root/index_implement完成首次实施并冻结源码、释放target；V4 dispatch=vector-review-01由/root/cache_audit完成独立复核PASS；主控完成共享文档和最终回归。实现初次/最多一次纠正，本任务计数独立于之前已完成任务。


### V3有效RED阶段收据

实施者已把VectorRetrievalDegradationTest两项旧init夹具改为Mockito SDK构造替身，然后使用受控属性上下文运行原生产代码。attempt1/red.log及red-xml记录39项/31断言失败/0错误/0跳过，其中新VectorInitializationTest 33项/30失败、既有降级类6项/1失败。旧create两种重载统一记录实际请求：期望768维+30秒预算，原实现实际1536维+null预算；其他失败覆盖非不存在码仍create、非成功/错误维度对象可用、失败重新初始化保留旧引用、记忆停用后仍embedding。两个ServiceImpl和application.properties的原字节与baseline相同，见red-source-hashes.json。这是本轮有效RED，不是最终验收；更早red-initial为38项/30断言失败/0错误，随后新增明确捕获旧创建维度的用例才形成39项RED，两份原日志均保留。


## V3–V5最终结果与收据

一次实施完成，无纠正重派。实际8个实现文件为5个旧文件（两个初始化ServiceImpl、application.properties、旧降级测试、白名单）和3个新文件（局部校验辅助、新纯测试、功能说明）。辅助只做meta/句柄检查，不持有客户端或管理集合；EmbeddingServiceImpl、既有记忆测试、治理函数、所有SQL/前端与其余dirty原字节保持。生产diff仅初始化/config及remember/recall前置不可用guard。

实施专项命令为`python -B -X utf8 scripts/test-offline.py --test VectorInitializationTest,VectorRetrievalDegradationTest,LongTermMemoryServiceImplTest,VectorStoreDeleteRetryTest --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd`；GREEN 4类43项、failure/error/skipped均0、退出0。attempt1/implementation.md、actual.diff、changed-files.json、implementation-hashes.json、red-source-hashes.json、red.log/red-xml及green.log/green-xml/green-counts.json记录原始证据。全部执行句柄已结束，无本轮后台实例或服务。

主控2026-10-30本轮最终实际执行：

|命令|结果|证据|
|---|---|---|
|`python -B -X utf8 scripts/test-offline.py --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd`|退出0；64类525项，失败/错误/跳过均0|final-java.json、final-java.log、final-xml/64份本次XML|
|`python -B -X utf8 -m unittest discover -s scripts/tests -p test_offline_runner.py`|退出0；14项OK，无跳过|final-guards.json、final-guards.log|

主控逐白名单类核对XML修改时间属于本次运行，再独立汇总，而非扫描混杂历史报告目录。源码SHA及起止时间记录在final-*.json；8个实现文件与实施GREEN、独立复核当前SHA一致。无新前端或SQL改动，因此本轮未重跑对应历史套件，不将历史MySQL、Vue或供应商验收计作新结果。

V4独立review.md逐项A1–A7 PASS、无阻断；复核者独立读实际diff、RED/GREEN XML、SDK语义证据、主控最终日志与hash，没有运行测试/构建/服务或修改仓库。复核确认同一有效配置键、确切缺失码、有限SDK等待预算、create Void响应判定、最终meta/状态核验、失败清引用、记忆停用零embedding和正常受控写读/用户隔离。原治理保持按实际diff和原有回归证明，不冒称新增了所有容量/TTL场景测试。

最终范围核对由scope-audit.json及actual.diff保存：513个基线文件无缺失；仅5个允许实施旧文件及5个共享文档改变，其余503个文件原字节保持；新增3个实现文件和本任务卡，当前总517文件，HEAD保持f1b3c8741ea699a0fd4433e9ec446147cb9cf20c。全部既有未提交改动保留，无commit/reset/clean/stash/push/部署。

派发统计：V1 vector-investigate-01、V3 vector-implement-01、V4 vector-review-01，共3次；主控V2/V5共2步，委派V1/V3/V4共3步，见docs/delegation-log.jsonl。本任务无纠正重派、无模型通道探测或预算扩充。

真实SDK连接、真实模型返回维度、集合存在性/状态、完整应用启动、RPC/轮询墙钟耗时仍UNVERIFIED；本轮受控测试不替代这些外部验收。没有调用真实模型/向量/数据库/Redis/OSS、读应用凭据、执行旧迁移或重切旧资料，OSS继续暂不处理。模型输出数组长度校验按最终范围明确排除；初始化失败按现有降级停用，不自动修复旧集合或重启后PROCESSING记录。后续OPT-04记忆正文持久化与补偿仍需先独立定义幂等、删除、容量和回滚语义。
