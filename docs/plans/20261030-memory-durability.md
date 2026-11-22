# OPT-04 长期记忆正文持久化与失败补偿

状态：[x] M1–M5本机完成；首次M4两项阻断经唯一整改后复核PASS，主控最终验收完成。run_id=memory-durability-20261030，revision=2。用户明确要求先调查并定义幂等、删除、容量和恢复，再做最小实现及回归；沿用scrum-dev，实施与独立复核分离。

基线HEAD=f1b3c8741ea699a0fd4433e9ec446147cb9cf20c；517个当前文件（含全部既有未提交工作）的SHA256与Git状态已保存before.json/before-status.txt。此前OPT-03的525项Java是历史结果，不冒充本轮验证。

## 工作项

1. M1 只读调查remember/recall真实调用、现有删除/用户删除、去重/截断/TTL/容量、SDK索引与重试能力、DB事务/权限惯例及可复用隔离测试入口，给根因和最小设计选项。
2. M2 主控据证据定“已接受”边界、稳定ID与去重、状态/失败恢复、并发删除与容量、旧数据/开关兼容契约，备份允许文件。
3. M3 单一实施者先有效RED，再最小可用实现与专项回归；初次加最多一次纠正，禁止扩大为通用队列框架。
4. M4 非实施者独立复核真实diff、状态机、权限/并发/持久化测试承重及未验证边界。
5. M5 主控统一必要回归（含新隔离DB真实SQL）、哈希/范围/资源清理核验，更新HANDOFF/backlog/sprint/优化路线/委派日志。

## 授权与运行边界

只做本机开发和文档交接。保留全部dirty，禁止reset/clean/stash/commit/push/部署、生产及现有数据库操作，不读应用凭据、不连接真实模型/向量/Redis/OSS，不重切旧资料、重建向量或重跑已完成迁移。OSS过期暂不处理。可编写未执行的新增DDL；真实持久化验收仅复用已审阅runner创建独立临时MySQL（随机非3306 loopback端口、唯一schema/账号/数据目录，核验实例身份并仅清理自身资源）。外部模型/向量全部受控替身，不进行付费请求。

调查仅写证据目录报告，不修改仓库或运行测试/构建/服务。主控独占共享文档和最终回归，共享根目录仅一位实施者写业务文件；不并发构建同一target。先确定本轮可保证的恢复边界，不将捕获异常等同正文可靠，也不承诺无证据的精确一次外部执行或分布式原子删除。旧向量正文不自动回填；新模式切换/回滚必须明确。

证据目录：C:\Users\yansheng\Documents\Codex\2026-10-30\c-users-yansheng-ideaprojects-ai-knowledge\work\memory-durability-20261030。


## M2 行为契约（A1–A12）

M1证据见investigation.md。当前remember只有ChatService同步及finishTurn调用，void无请求键；只清聊天不会删除长期记忆。管理员已有删除用户入口，但没有记忆清理；JWT不核对用户是否仍存在。已有治理是provider近似规则，不是全量/并发容量保证。

### A1 模式、来源和接受边界

新增memory.persistence.enabled默认false，默认旧模式保持OPT-03。启用时在现有项目内独立持久模块运行，使用独立集合long_term_memory_durable，绝不与旧long_term_memory混写/混召回。不自动导入旧向量/备份，不改ChatDTO、聊天/clear语义或前端。旧接口签名保持；LongTermMemoryServiceImpl只增加模式委派，持久模式不初始化或写旧集合。

新模式先按已有content-max-length保留正文（UTF-16长度上限，保护结尾代理对；不擅自折叠空白），数据库事务成功提交才算accepted。供应商不可用仍存PENDING、零embedding；DB不可用/缺表/结构不兼容不accepted、不写provider、不回退旧模式。聊天void包装保持不阻断回答，但不能把吞错记录为accepted；内部明确返回持久ID/结果供测试与管理。正文以DB为事实源，provider只提供ID、排序和向量；召回绝不信任其content字段。

### A2 幂等与稳定身份

本轮不新增独立正文保存HTTP入口/请求键表，不扩大聊天请求ID传播。幂等分两层：同用户规范化后完全相同且未删/未过期正文，DB唯一约束只保留一个活跃记录，返回原ID，不重复触发自动索引；不同用户隔离。新正文用随机UUID持久ID，远端用同一稳定ID，永不复用，消除毫秒碰撞。重试只操作已存在ID、从不重新accept；READY重复retry零embedding。重复remember不是跨HTTP事件重放证明；删除后新的remember可产生新ID，旧ID补偿不能复活。无持久向量缓存，恢复可能再次embedding/外部调用；只保证同ID一份索引，不宣称精确一次。

### A3 独立持久表与短事务

新增独立迁移durable_memory，默认主schema的8表不变；不在本轮应用现有库。建议单表字段：id(UUID ascii_bin主键)、user_id、content(删除后NULL)、content_hash(SHA256 ascii_bin)、live_marker(活跃1/墓碑NULL)、sync_state(PENDING/READY/DELETE_PENDING/DELETED)、created_at/expires_at/deleted_at/deleted_reason、claim_token/claim_until、attempt_count、last_error、updated_at。唯一(user_id,content_hash,live_marker)，确保活跃精确去重、墓碑不占同正文活跃键；保留用户活跃排序与补偿索引，不设user外键CASCADE。时间条件优先使用DB当前时间，claim和TTL可用DATETIME(6)。

MemoryPersistence专管真实短事务/行锁：accept、精确去重、过期标记、容量淘汰、claim与用户删除均按user行FOR UPDATE→记忆行顺序串行。外部embedding/query/upsert/delete/fetch不在事务内。只读召回/列表还须确认当前user存在，SQL所有权约束及user存在性校验不得仅信JWT。

### A4 容量、TTL和语义去重

精确去重始终生效；现governance.enabled控制新模式语义/TTL/容量治理，max-per-user、retention-days、dedup-threshold、content-max-length继续使用已有配置。启用治理时PENDING和READY活跃正文都计容量，接受新正文前在同user事务内将过期行墓碑化，再按(created_at,id)稳定淘汰最旧活跃记录，保证并发不超过配置上限；新持久模式明确将非正容量/保留天数定义为“该项不限制”（不声称这是旧vector-only的所有边界行为），内容长度非正不接受。过期记录在list/recall即不可见，不等下次写；清理可在下一次accept/retry推进。

语义去重在外部可用且索引该PENDING记录时，用同一embedding、同user query和现distance阈值判断；候选必须回DB验证READY、同user、未删未过期，排除自己、未知旧ID/他人/墓碑。命中则以SEMANTIC_DUPLICATE墓碑化本行、清正文并保留清理定位。provider不可用/语义query失败时保持PENDING，不能跳过去重直接READY。语义去重仍是近似检索规则，不承诺不同正文在远端迟到/多实例下强唯一。正常读取正文来自DB。

### A5 有界补偿、claim与中断恢复

每条新接受记录最多自动尝试一次；相同正文重复remember不隐式重试已存在记录。新增显式有界retry（默认10，上限20），单批固定候选每ID最多一次，不循环重试同一失败条目。正常READY略过、零embedding。每次provider处理先短事务claim，生成随机token和300秒DB租约（可配置但必须正且有上限）；同user存在未到期claim时不发第二个索引/治理操作。外部调用后以token、租约仍有效、owner存活、未删/未过期条件完成，旧token不能置READY；任何未知/失败保留正文PENDING、失败原因和尝试次数。

PENDING及过期claim在显式retry时可用新token接管，未到期claim不抢占。重新构造服务仍可从DB恢复；无后台队列/调度器。租约只约束DB发布，不能撤销旧网络请求，不能宣称不会产生重叠远端调用。仅新持久provider的首次处理可尝试严格初始化；失败后普通remember不反复初始化，显式retry最多进行一次恢复初始化。复用OPT-03共享维度、确切不存在码、30秒SDK轮询预算及成功/meta/维度/SERVING校验；不创建知识/旧记忆集合。

### A6 严格远端确认

稳定ID upsert要求顶层非null成功、目标ID逐条成功，再fetch核对该ID/owner/content_hash，才有资格条件置READY；空/缺失/错ID/逐条失败/回读失败保持PENDING。独立集合仅需保存id/vector/user_id/content_hash/created_at，正文由DB提供。index成功但DB完成失败时仍可用同ID恢复；恢复可能再次embedding，不能生成另一记录。

删除按明确ID并严格fetch确认不存在；null/错误/未知结果保留DELETE_PENDING。已经不存在可直接确认；一次成功确认仍保留DELETED墓碑，供显式再次核验/重删。所有外部结果均不可直接覆盖最新DB状态。

### A7 删除与迟到写

普通删除、TTL、容量淘汰、语义去重、用户删除均先同事务置live_marker=NULL、清content、记删除原因和DELETE_PENDING；立即从后续DB读取/召回中排除。墓碑保留ID/user/hash及补偿元数据，不能物理删行后丢失定位。墓碑不计正文容量，元数据保留量不声称受max-per-user限制。

删除不抢走仍在运行的claim；补偿在其结束或租约过期后推进。迟到upsert/旧token完成不得置READY；若发现墓碑，重新标DELETE_PENDING或尝试有界清理。即使旧进程在远端写入后崩溃，后续召回仍因DB过滤不可见；已确认DELETED的墓碑也允许显式再次核验，避免把某次空fetch等同未来永不迟到。可保证DB提交后的新读取不复活，不承诺远端立即物理空、撤回已有在途响应或分布式原子删除。

### A8 管理员删用户与旧JWT

保留原requireAdmin、自删/知识文件/最后管理员护栏；在同一纯DB短事务内锁目标user、将全部相关记忆清正文并留墓碑、执行原用户删除。任何护栏/删除失败须事务回滚，不半删记忆。accept与该路径同user锁，删除先发生则新accept拒绝，保存先发生则删除覆盖其记录。持久模式及新管理入口中，已删用户旧JWT的list/recall/retry/accept均拒绝或空、零provider；新管理员清理接口还需确认当前管理员user仍存在。

删除钩子不能仅因persistence.enabled=false跳过已有持久表；兼容表存在即纯DB清理，表不存在可保留旧路径；探测异常或表结构不兼容须失败关闭，不能默默忽略遗留正文。不级联销毁墓碑。已删user不能自己补偿，由管理员显式有界重试删除。关闭模式时墓碑继续保留，远端清理可待重新启用后管理员执行，不让关闭模式调用旧集合清它们。

### A9 管理API和权限

最小API：GET /api/memory（当前user，page/size分页，size上限100，默认返回活跃和待处理状态，可提供includeDeleted用于墓碑状态但永不返回已清正文）；DELETE /api/memory/{id}（仅所属当前存活user，重复删除幂等）；POST /api/memory/retry（只当前user，limit默认10/上限20）；POST /api/admin/memory/retry-deletions（既有AdminService.requireAdmin且当前user存在，仅有界墓碑清理，零embedding）。不信任请求里的userId，不返回claim/token/hash或内部SQL信息。普通用户跨owner不可读/删/重试，管理员清理不开放正文。允许GET /api/memory/status返回可用布尔值，便于缺迁移/开关关闭明确降级。

retry按固定批次选择PENDING/过期claim及墓碑，优先待清理/未完成，已确认墓碑再次核验按更新时间轮转，不能让旧墓碑永远饿死PENDING。返回简明处理计数/剩余或忙碌状态，不假称全部恢复。用户retry复用RateLimitService限制显式模型补偿（例如每分钟3次）；没有UI或自动POST重发。本轮不新增手工accept/requestKey API，聊天void接受状态仅通过持久列表/内部提交结果判断。

### A10 缺表、开关、回退

新模式默认关闭、独立迁移、独立集合。schema能力检查至少覆盖所需列/类型、InnoDB及关键唯一/索引；缺失或不兼容开启时失败关闭，正常旧模式记忆不触新表。关闭新模式后新正文仍留DB，新模式向量不会被旧治理召回/删除；旧vector-only记忆在新模式中不自动可见。本轮回退指保留本版删除钩子、仅关闭模式开关；回退到不含钩子的旧二进制需另行评审，不在本轮保证内。回退不删除/自动搬运任一模式数据，不自动回填旧资料。管理员删除生命周期按A8例外持续处理存在的持久表。

### A11 有效测试与隔离真实SQL

纯服务/Controller先有效RED后最小实现；新类型可以先编译骨架，但失败必须是未持久/错误状态/误可见等业务证据，不是编译或夹具NPE。SDK和embedding均受控，API用真实JWT+standalone MVC验证匿名/跨用户/已删user/管理员权限；正常模式委派必须接通实际remember/recall。新测试不得加载Boot应用或真实SDK构造。

真实MySQL仅通过固定MemoryDurability套件、显式opt-in和现有临时实例guard：执行新实际DDL/MemoryMapper及MemoryPersistence+真实事务。覆盖两连接并发精确去重/容量、接受事务回滚、两个claim只一个有效、过期lease服务重建恢复、旧token不能完成、user删除与accept互锁、删除/淘汰/过期与迟到upsert、SQL提交后provider回调可从另一个连接看到正文/墓碑且无活动事务。实际采用本轮mapper而非另一份内存SQL替代。最终全组Java/相关Python/新SQL由主控统一运行，检查当前XML与源码hash。

### A12 不保证的事项

无真实模型/向量/生产/现有数据库/OSS验收、无旧数据导入、无自动重建/后台调度、无精确一次外部调用、无不同正文强语义唯一、无聊天跨HTTP请求键幂等、无墓碑元数据自动压缩。旧accepted正文仍可能因明示TTL/容量/语义去重/用户删除被治理清除；这些有明确状态/原因，与供应商失败导致正文丢失不同。本轮只交付可本机验证的最小持久模式和管理补偿入口。

## M3允许范围与协作约束

既有生产：service/impl/LongTermMemoryServiceImpl.java（旧签名兼容、模式委派）、service/impl/AdminServiceImpl.java（事务化记忆生命周期钩子）、src/main/resources/application.properties（默认off及有界claim配置）。不修改ChatService/DTO、JWT过滤器、EmbeddingService、旧向量CRUD、pom、前端或默认schema。

可新增生产（均com/yansheng/aiknowledgebase包下）：entity/MemoryEntity.java、mapper/MemoryMapper.java及resources/mapper/MemoryMapper.xml、service/MemoryPersistence.java（仅DB）、service/DurableMemoryService.java（编排）、service/DurableMemoryVectorStore.java（独立集合SDK边界）、controller/MemoryController.java、vo/MemoryRecordVO.java/MemoryPageVO.java/MemoryRetryVO.java（可用少量record合并，勿创建无关层）。如需一个明确小型DTO或类型支持先报主控，不自行扩围。

新增docs/migrations/20261030-durable-memory.sql、docs/durable-memory.md；测试DurableMemoryServiceTest.java、MemoryControllerTest.java、DurableMemoryMySqlIntegrationTest.java。可最小调整AdminServiceTest、VectorInitializationTest、LongTermMemoryServiceImplTest、VectorRetrievalDegradationTest，仅真实接线/兼容所需，不削弱既有断言。脚本允许scripts/test-offline.py只增新纯类白名单，scripts/verify-learning-mysql.ps1只增固定MemoryDurability suite/opt-in，scripts/tests/test_learning_mysql_runner.py补防护；其余suite行为与隔离guard保持。

所有文件路径以repo为根，主控将上述既有文件逐字节备份后派发。HANDOFF/backlog/sprint/优化路线/本任务卡/delegation-log主控独占。M3首次加最多一次纠正；预期RED不计失败，第二次完成交付仍失败由主控接手，不更名重派。用户未指定截止；target只允许一个构建者。任何额外外部操作均不授权。


### M2契约澄清与派发登记（revision1）

- M1 memory-investigate-01已完成；主控M2契约及15个既有文件原字节备份完成，精确允许范围存allowed-scope.json。M3 memory-implement-01已派发/root/index_implement，首次实施，独占target。
- 补充独立契约核对memory-contract-review-01（/root/cache_audit）已完成，报告contract-review.md；这不是M4代码复核，不代表实现通过。
- 澄清A3/A8既有目标的必要例外：管理员自身必须存在且已通过requireAdmin。owner仍存在的清理按user→memory锁；owner已删时，只允许墓碑在memory行FOR UPDATE+token/lease保护下claim及完成删除补偿，不要求已不存在的owner行。任何无owner活跃记录不得索引/激活，不能用该例外绕过所属权限或正文读取。
- 公平批次的具体规则：PENDING与DELETE_PENDING为同一个未完成优先组，按updated_at/id轮转，每次失败也更新时间；DELETED重验使用剩余预算。管理员只处理墓碑，按更新时间轮转。limit=1且一个删除持续失败时，较新的PENDING在有限次显式retry后必须获得机会。该补明与原A9“不饿死PENDING”一致，不增加后台调度。
- 非正TTL/容量的“不限制”明确为新模式规则，非旧算法历史等价声明。以上澄清已在首次实施进行期间发送，不作失败重派；M4仍必须审真实实现与承重证据。

## M3阶段证据（不是最终验收）

- `attempt1/red-initial.log`：6项、5个断言失败、0错误，实际旧remember在持久模式配置下未保存正文，旧recall使用远端正文，新管理入口缺失；扩展核心RED为10项、9失败、0错误。首次核心GREEN为10项全通过，仅覆盖当时源码。
- `attempt1/red-late.log`：8项、1断言失败，复现外部upsert实际写入后异常、旧token晚于新token删除确认返回，DELETED未重新排入补偿的问题。修复必须重排墓碑且不能夺取新token；成功迟到和未知迟到均需验证。
- 事务复核补明：owner存在时直接先执行user锁定读，避免普通存在性读取在MySQL REPEATABLE READ下于等待user锁前建立旧快照。管理员清理与正常claim的排他行为交由真实SQL用例验证。
- 上述RED和开发中GREEN均属首次实施中的正常测试过程；尚无完成交付后的失败整改派发。实施者独占业务文件及target，主控只维护契约/共享文档，完整回归待源码冻结后统一执行。

## M4首次复核与唯一整改范围（revision2）

M3首次最终交付为6类103项Java、隔离SQL11项、runner Python17项通过。格式辅助错误曾破坏本轮新增Java空白，恢复后已重新运行上述专项；早期GREEN不冒充恢复后的证据，原日志/副本保留。主控首次全组66类555项Java、Python14+17项通过，但独立复核发现下述未覆盖问题，不能标完成。首次主控Java证据留在`pre-review-main/`。

- R1（A6/A7）：删除claim B已fetch确认空但尚未finishDelete；过期索引A迟到写入并将墓碑重新flag为DELETE_PENDING；之后B的旧空确认仍能覆盖为DELETED。正文仍不可见，但已知新清理需求被旧确认抹掉，需阻断。最小修复须让finishDelete额外确认从claim到完成期间无新的迟到写标记；可采用单调变化的已有updated_at与claim快照条件，不夺取B的token，不新增通用队列。单用当前时间作为唯一版本须防微秒相等。成功迟到和未知/抛错迟到均需测试，不能只覆盖B完成之后A才返回的原用例。
- R2（A10）：能力检查仅核对关键唯一键列名/顺序/数量，未检查SUB_PART，可能把`UNIQUE(user_id,content_hash(1),live_marker)`误认完整正文哈希唯一键。同前缀不同正文会错误冲突；须要求关键PRIMARY/唯一键为完整列，并用真实DDL前缀变体证明不可用、零provider。

两项均为原契约修正，不增加产品范围或修改授权。整改仅涉及已允许MemoryPersistence/MemoryMapper/XML、新测试及必要功能说明，仍由同一实施者单写；至少保留有效RED和真实SQL交错。一次整改后仍有阻断，按scrum-dev上限由主控接手，不更名重派。无任何现有数据库或真实服务操作授权。

## M4整改后复核与M5最终验收

- `memory-implement-02`为同任务唯一整改，未更换实施者/模型。纯业务RED26项/2断言失败、真实SQL RED16项/5断言失败，错误/跳过均0；覆盖B空确认后A迟到成功/未知标记、同基准时间严格推进及合法PRIMARY/uk前缀变体。修复复用claim.updated_at和所有UPDATE单调推进、严格完整键检查，无新增DDL字段或产品范围。整改专项两类32项/真实SQL16项通过；详见attempt2/implementation.md及原始红绿日志/XML。
- `memory-review-02`独立复核PASS，原FAIL保留为independent-review.md，最终结论为independent-review-final.md。逐项核对token/lease/updated_at完成条件、不夺新token、旧B失败保留DELETE_PENDING及下一次显式恢复；结构检查拒绝前缀键，其余原契约未见阻断。
- 主控最终命令：`python -B -X utf8 scripts/test-offline.py --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd`；`powershell -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1 -Suite MemoryDurability`；Python两组为`python -B -X utf8 -m unittest discover -s scripts/tests -p test_offline_runner.py`及`-p test_learning_mysql_runner.py`。
- 本轮最终 **Java66类557项、隔离真实MySQL16项、Python31项（14+17）**，全部退出0、失败/错误/跳过均0。Java/SQL逐类核对本次Surefire XML并保存源码SHA；Python两组在本轮整改前已运行，相关脚本和测试字节未变，经hash核对继续有效，不重复无关测试。首次555项Java保留pre-review-main，不能代替修正后结果。
- 证据目录final-java.json/log与final-xml、final-mysql.json/log与final-mysql-xml、final-guards.json/log、final-mysql-guards.json/log、final-resource-cleanup.json、final-integrity.json、scope-audit.json；独立报告和两次实施/RED均保留。所有临时MySQL实例/目录已核验清理，最终实现文件hash与验收一致，基线HEAD未变，未删除或越界修改任何原文件。
- M1调查、M3实施、M4独立复核分开；M2契约/M5统一验收由主控负责。实际6次派发：调查、补充契约复核、首次实施、首次代码复核、唯一整改、最终复核；编号步骤委派3、主控2。首次格式辅助/SQL夹具错误保留并分类，不算有效业务RED；不追加第三次实施。
- 当前仅本机代码/文档与隔离验收：新模式默认false，迁移未应用现有库，未启动业务应用或访问真实模型/向量/Redis/OSS/生产，未重建旧资料、提交、推送或部署。真实供应商行为及生产效果仍未验证；功能启用与旧数据导入需另定范围。
