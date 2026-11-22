# INDEX-02：索引失败后的手动重试与状态恢复

状态：[x] 本机修复与主控最终验收完成；现有库未迁移、未部署。run_id=index-retry-20261030，task_id=INDEX-02，revision=1。仓库 `C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`，基线 `f1b3c8741ea699a0fd4433e9ec446147cb9cf20c` 加所有既有未提交改动；初始498文件SHA256与状态保存在本轮Codex工作目录 `work/index-retry-20261030/`。

用户目标：索引失败后可主动重试，复用已保存切片，正确恢复文件状态。先调查幂等、权限、状态与并发行为再实现；不重新解析/切片或读取OSS，不操作生产、不重试本人旧资料。上一轮60类472项是历史验收，不作为本轮结果。

## 预先编号工作项

1. R1 委派只读调查：现有reindex方法、文件权限/状态、数据库可用原子操作、失败分类、前端文件列表和API入口、测试设施；给出最小契约及证据。dispatch=retry-investigate-01，执行者`/root/cache_audit`（gpt-6.1-sol），已派发；不写业务、不运行测试。
2. R2 主控：确认用户可见入口、幂等/权限/状态契约、允许范围和验收，保存待改文件原始字节快照。
3. R3 委派实施：同一任务完成后端、必要现有UI接入、有效回归及功能说明；先RED再最小GREEN，专项验证。实施者`/root/index_implement`，dispatch=retry-implement-01。
4. R4 非实施者独立复核：实际diff、调用链、权限/重复/并发、状态与测试有效性；`/root/cache_audit`，dispatch=retry-review-01，已派发。
5. R5 主控：统一必要完整回归，核对新产物和源码哈希，更新共享文档与委派日志。

主控独占本卡/HANDOFF/backlog/sprint/delegation-log、最终构建；单一实施者写明确范围，其余只读。保留全部既有未提交改动，不reset/clean/stash/commit/push/部署，不向现有业务库应用迁移；不连接现有数据库、Redis、模型、向量或OSS，不新增外部付费调用/探测模型通道。必要存储验收仅用已有防护脚本创建/核验/清理独立临时MySQL，见下方契约，不能连接现有3306或读取应用配置。OSS到期问题不处理。实施首次加至多一次纠正，预期RED不计失败；无额外时间/费用预算，原生agent费用未知。

后端验证仍用已审阅入口 `python -B -X utf8 scripts/test-offline.py --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd`，实施专项限定--test，完整由主控运行；前端具体入口待调查。日志/报告放本轮 `work/index-retry-20261030/`，不入仓库。

## 调查中的已确认约束

R1初步定位：reindexFile没有HTTP入口，且空chunks会正常返回；当前FAILED混合索引失败与旧版清理失败，不能无条件重索引后标SUCCESS。FileMapper只有无条件状态更新，无CAS/行锁；仅新入口加FAILED→PROCESSING CAS，不能阻止删除/覆盖已持有旧状态快照后继续写入。前端现有retry事件仅重新加载列表，上传面板也只是重查状态，并非业务重试。最终实施契约须明确失败阶段、空切片拒绝及同文件操作互斥，不通过中文errorMsg猜测资格或把重查列表冒充重试。

## R2实施契约

R1报告见work/index-retry-20261030/investigation.md；主控已精读现有FileController、FileService/Mapper/XML/VO/Entity、列表/Detail消费者、线程池及独立MySQL入口，接受以下最小范围。

- A1 资格与权限：POST `/api/file/{id}/retry-index`只由文件所属知识库的当前用户操作，null/异用户在任何占用/模型调用前拒绝，JWT白名单不扩展。FAILED且明确failure_stage=INDEX、保存的chunks非空才受理。新增稳定索引异常类型区分索引失败，不解析errorMsg；普通新上传/在线笔记索引失败为INDEX，原操作有旧版责任的覆盖索引失败为INDEX_REPLACEMENT，索引后清理失败为CLEANUP，其他及历史null为UNKNOWN。后三者明确拒绝，不猜原覆盖目标、不隐删同名资料。缺ID/无chunks不能恢复SUCCESS。
- A2 幂等：SUCCESS重复请求返回当前状态，零索引/模型调用；PROCESSING明确拒绝重复启动。FAILED+INDEX原子占用为PROCESSING，只有一方能排队。同一任务完成前不能再次受理；再次FAILED后的另一次主动点击视为新的重试，不承诺按请求ID跨失败永久去重。不自动接管/重置PROCESSING，不引入队列持久化或重启续跑。
- A3 状态恢复：复用原fileId、chunk ID/内容/顺序，不调用OSS、DocumentService、解析/切片/保存切片/大纲重建，不改任何其他文件。复用现有executor执行严格Indexing；全部写入且回读完整才条件更新SUCCESS并清errorMsg/failure_stage。失败条件恢复FAILED+INDEX和稳定原因，chunks保留；提交executor失败也恢复，终态写影响行数须检查，不能由迟到任务无条件覆盖他人状态。显式捕获用户ID供finally失效缓存；鉴权/资格拒绝无provider调用。重试是embedding/upsert，会重复向量化原切片，不宣称只补缺向量或零费用；本轮测试不调用真实模型。
- A4 同目标互斥：同文件删除也须在外部写前占用终态→PROCESSING，防旧快照绕过retry。知识库删除/覆盖清理用短TransactionTemplate原子占用全部既定目标，按稳定ID顺序；任何目标已PROCESSING/发生变化则全部回滚，不做外部清理。需以锁定/条件更新后的真实状态保存恢复快照，避免旧快照ABA覆盖新失败原因。外部调用全部在事务外；清理失败恢复仍存在的目标原状态/errorMsg/stage，成功删行。可复用现有PROCESSING，不增FileStatus枚举。只保护已确定目标集合，不承诺原有新增文件与删库窗口的父级互斥或分布式原子删除。
- A5 迁移兼容：新增可空failure_stage列、独立迁移文本，不回填历史。旧selectById/list/page/saveFile不直接强依赖新列；阶段使用能力检查后的可选SQL，支持时status+stage原子更新，不支持时原上传/笔记/列表继续旧路径，新retry失败关闭且UI不可用。不得自动DDL或声称现有库已迁移。资格字段可在FileVO增加indexRetryAllowed与原因（或等价稳定DTO）；避免把原始SDK信息或SQL迁移细节放进正常用户流程。无列展示“暂不可用”，具体部署前置写工程文档。
- A6 用户入口：沿用现有FileListPanel风格增加“重试索引”，仅合格FAILED启用，其他FAILED显示明确不可重试原因。受理后按同fileId轮询并刷新父列表，重复点击禁用；网络/超时结果未知仅重查状态，不自动再次POST或把任务改FAILED。轮询暂停有“重新查询状态”，与业务重试区分；组件卸载、切知识库/账号后清计时器并拒收旧响应。说明复用切片重新向量化，不重做页面。
- A7 验收：先有效RED（缺入口404/空chunks假成功/新行为断言）；编译或夹具错误单列。真实业务和真实JWT+standalone MVC配受控provider，验证权限、阶段、成功零调用、双重试、executor拒绝、失败后再试、各清理入口互斥/回滚/恢复、原切片不变和缓存失效。真实Vue逻辑/组件的受控API测试覆盖点击→轮询→终态与未知结果/卸载隔离，build验证接线。SQL并发和事务边界另用隔离MySQL真实Mapper验证，不把内存替身当数据库证据。

## 允许实施与验证范围

后端：FileController、FileService/impl、KnowledgeServiceImpl相关状态/删除、IndexingService/impl、FileMapper.java/XML、FileVO/FileEntity按需要；新增IndexingFailureException、FileFailureStage及文件短事务占用/重试能力小类（具体命名实施者记录，不建通用框架）。保留既有构造器兼容但正常Spring依赖必须实际接通，禁止循环依赖或运行时静默跳过必要占用。不改VectorStore检索算法、Redis机制、OSS实现/配置、AsyncConfig队列策略或FileStatus三态。

数据库：docs/schema.sql仅新增可空列；新增docs/migrations/20261030-file-index-retry.sql；旧业务SQL缺列兼容，迁移文本不应用现有库。隔离验证允许新增FileIndexRetryMySqlIntegrationTest（非Boot、integration、显式opt-in、独立loopback随机端口/schema/账号检查），scripts/verify-learning-mysql.ps1仅新增受控Suite枚举Learning/FileIndexRetry→固定测试类/开关，默认Learning兼容，禁止自由参数；scripts/tests/test_learning_mysql_runner.py补必要guard。临时MySQL采用现有严格实例身份/路径核验与清理，不读取应用凭据，不改变现有服务。

前端：frontend/src/api/modules/knowledge.ts、types/api.ts、FileListPanel.vue、Detail.vue、locales/zh.ts/en.ts；可新增局部useFileIndexRetry组合逻辑和frontend/scripts/test-file-index-retry.mjs。FileUploadPanel仅有必要共享轮询时再报主控，不改学习页/其他功能。

测试：新增FileIndexRetryServiceTest/FileIndexRetryControllerTest/FileOperationClaimTest（或等价明确范围类）；必要调整IndexingReindexTest、IndexingCompletionStateTest、ExternalCleanupRetryTest、FileServiceImplTest、FileDeleteGuardTest、KnowledgeDeleteCascadeTest、DocumentNoteOutlineTest、RetrievalCacheVisibilityTest中受契约影响的夹具/断言。scripts/test-offline.py只加入已审阅纯测试，集成类不能加入。新增docs/indexing-retry.md。其他文件先报主控扩围；主控共享状态不归实施者。

R3 dispatch=retry-implement-01/attempt1，实施者`/root/index_implement`（gpt-6.1-sol），已派发。先测试RED报告根因后主控确认再改生产；新增接口编译占位不得冒充有效RED。专项Java及Vue由实施者运行；隔离MySQL在脚本guard通过后可由实施者做必要专项，主控最终复核完整证据并统一验收，严禁同时占用target。最终Java全白名单、runner/修改的MySQL脚本guard、Vue专项/build及隔离MySQL新套件由主控执行，不跑真实e2e或现有业务库。

R3初步RED：3类6项/3断言失败/0错误，red.log与red-xml/已由主控核对。真实JWT/Controller下缺POST mapping，NoHandlerFoundException被既有handler变为body500，SUCCESS幂等预期200失败；真实普通上传索引失败后VO无重试资格；reindex空chunks没有抛错。生产及前端源码哈希未变。首轮ObjectMapper漏JavaTime module的夹具错误另存red-fixture-error.log，修正后有效RED，不混算。主控确认继续；后续CAS/阶段/缺列/状态和前端核心行为仍须各自有效测试，权限测试须明确真实拒绝与零调用，不能把缺路由产生的500当授权验证。

核心能力RED：为新接口编译加入明确拒绝的最小骨架后，4类16项/9断言失败/0错误（red-core.log、red-core-xml/），主控已逐XML核对。新增占用/恢复/缺列与状态测试在未实现骨架上失败，不能冒称这些骨架拒绝是旧业务缺陷；原缺API/空chunks及资格缺失证据仍独立保留。Mockito既有answer重新stub导致NPE的夹具错误已另存red-core-fixture-error.log，修正后再取得有效RED。后端实现进行中，前端及隔离SQL验收尚待。

中间状态留痕：实施者报告真实Vue mounted harness的事件/作用域/卸载/未知POST共6项取得有效RED后已接现有UI，前端专项/build句柄session18430运行中（由实施者持有，主控不并发构建）。首轮后端专项75项出现4失败/27错误，实施者定位为旧fixture未注入新增必需claims/状态存储及历史Mockito断言，正在适配；此轮不能算缺陷RED或GREEN。新retry/claim测试当轮通过仍不替代整组；补充真实删除/知识库/覆盖入口交错与缺列用例、隔离MySQL/脚本guard尚待。未启动真实业务服务。


R3 attempt1交付：actual.diff、changed-files.json（38个实施文件）、implementation-hashes.json与implementation.md已保存；专项12类82项、Vue 8项/build、MySQL runner guard 15项及最后真实业务入口竞争的隔离MySQL6项均通过。全部构建句柄退出，临时server/data已清理。此为实施证据，不是主控最终验收。

R4独立复核中已确认两项阻断（实施者冻结等待汇总后统一一次纠正）：①同scope的Detail列表刷新A/B乱序可由旧PROCESSING覆盖新SUCCESS，轮询已停；②retry在claim前取得chunks快照，删除占用→删chunks→删file行失败并恢复状态后，旧快照仍可能被重试写回并假成功。分别要求最新列表响应写门及claim后重新核验当前chunks，新增承重RED/GREEN。主控已先完成未受这两处影响的offline runner与MySQL guard合计29项，退出0；完整Java/前端/SQL最终验收仍待。


R3 attempt2与R4复核：一次集中纠正仅改FileServiceImpl.retryIndex、Detail.loadFileList及对应Java/Vue测试四个文件。新增Java12项中2项有效断言失败、实际Detail两个乱序用例有效失败（既有hook8项通过），之后相关Java2类15项、Vue10项/build通过；证据在attempt2/，attempt1/原证据与首次review.md FAIL保留。review-final.md对修正判PASS，38项实施文件hash一致，无新增阻断。

R5主控完整首轮未通过：63类492项/0失败1错误/0跳过；KnowledgeAddValidationTest.noteShouldCheckOwnershipAndIndexContent旧fixture没有模拟生成ID和updateStatus影响行数，被严格requireOne检查拒绝。这是夹具兼容问题，不算业务缺陷RED。两次实施已用完，主控接手最小适配（新增允许文件仅该测试）：保存100L生成ID，只有对应SUCCESS更新返回1，强化索引ID与状态更新验证，原归属断言保留，不改业务。原字节已补备份，首轮证据保留final-first-fixture-error/，增量controller-fixture.diff和单文件hash单列；最终manifest为39，实施38文件diff保持原证据。独立只读追加复核已派发，完整Java重新运行中。主控Vue10/build和Python29此前已过，Java夹具修改不需重复前端或脚本检查。


## R5最终验收与交接（2026-10-30）

- 非实施者最终review-final.md与review-controller-fixture.md均PASS；原review.md FAIL、attempt1、attempt2的RED及主控首轮夹具错误日志全部保留。两次实施后主控接手只改一处必要旧测试，不降级生产检查或删除原测试断言。
- 主控最终已审阅Java白名单：**63类492项，0失败/0错误/0跳过，退出0**；逐类确认本次Surefire XML与运行时间，final-java.log、final-receipt.json记录源码SHA256，运行期间源码未变。
- 主控真实Vue10项与vue-tsc/vite build退出0（final-vue.log、final-build.log、final-frontend-receipt.json）；包含真实Detail script-setup乱序成功/失败响应测试和重试hook生命周期。不是浏览器真实账号端到端。前端通过后只改上述Java旧夹具，其余前端/业务源码hash保持，无理由重复前端验证。
- 主控Python offline runner14项+隔离MySQL runner guard15项，共**29项通过**（final-python.log/receipt）；固定Suite不会接受自由Maven参数，默认Learning保持。
- 主控 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1 -Suite FileIndexRetry`：**6项真实MySQL集成，0失败/0错误/0跳过，退出0**。实际MyBatis/Connector-J/TransactionTemplate，两连接业务入口只一方排队；验证缺列兼容、历史NULL不补资格、回滚/新鲜状态恢复、旧快照删除冲突、提交后事务外索引与原chunk不变。final-mysql.log、final-mysql-receipt.json及保存XML为本轮新证据。run 25ee87ccee634f17b1099cb964c446c6的临时server/data已清理，主控额外核对临时目录不存在；未连接现有库。
- 主控保留收据目录：`C:\Users\yansheng\Documents\Codex\2026-10-30\c-users-yansheng-ideaprojects-ai-knowledge\work\index-retry-20261030`。最终changed-files.json为39文件（实施38+主控夹具1）；实际变更由actual.diff与controller-fixture.diff组合，implementation-changed-files.json与implementation-hashes.json保留实施者38文件证据。最终范围/基线保留检查见scope-audit.json。

行为限制：仅明确INDEX且有当前保存chunks的FAILED恢复；历史NULL/UNKNOWN、INDEX_REPLACEMENT、CLEANUP不猜测补资格。重试仍重新embedding/upsert可能产生费用，不是只补缺向量；本次provider均受控。failure_stage迁移文本未应用现有库，缺列旧业务兼容但入口不可用。PROCESSING没有租约/自动接管、持久队列或重启续跑；仅保护既定目标，不解决知识库新增文件与删除的父级窗口或分布式原子删除。真实应用启动、真实HTTP/浏览器、真实模型/向量/Redis/OSS与生产均未验证/未操作。

共享HANDOFF/backlog/sprint与委派日志已更新。没有commit/push/部署、reset/clean/stash、现有库DDL或旧资料解析/向量重建。下一轮按具体需求再定契约，不重复本轮实现或直接替旧FAILED补阶段；OSS到期继续按用户要求暂不处理。
