# CACHE-01：检索缓存可见性

## 2026-10-30 续作核验（CACHE-01-RECHECK）

状态：[x] 本机核验完成，revision=1，run_id=cache-recheck-20261030。用户以10月19日摘要续作，实际工作区已有下方10月21日修复及10月22日交接；本轮核验未发现契约内新增阻断，无需重复实现或追加业务/测试修改。

- 基线：`f1b3c8741ea699a0fd4433e9ec446147cb9cf20c` 加当前全部未提交文件；本轮SHA256清单与日志在当前Codex工作目录的 `work/cache-recheck-20261030/`。所有原改动保留。
- R1 委派只读调查兼独立代码复核：`audit-01` / `/root/cache_audit`（gpt-6.1-sol），检查实际来源边界、版本竞态、事务与测试有效性；不得写文件或运行测试。
- R2 主控对照既有A1–A6契约、确认运行边界；仅有新复现缺陷时才另派实施，实施与复核分开。
- R3 主控统一运行已审阅离线Java回归，核对本次XML/退出码及源码哈希。计划命令为根目录 `python -B -X utf8 scripts/test-offline.py --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd`，执行前核对入口与外部隔离；不把历史428/450项作为本轮结果。
- R4 主控维护本卡、HANDOFF、backlog、sprint及委派日志，记录实际结果和下一步。

主控独占共享状态及构建目录；当前无业务写入者。禁止reset/clean/stash/提交/部署、真实服务及生产操作、旧资料重切、向量重建或重复迁移。使用已有原生agent工具，不探测其他模型通道，不扩付费预算；费用未知。若需实施，仍限首次执行加一次纠正；预期RED不计失败。

### 本轮结果与边界

- R1独立需求/实现复核PASS（源码及测试设计）：真实写入口与A1–A6一致；知识库简介不参与召回，query embedding缓存也不随资料变动失效。23项测试中的latch交错确实覆盖旧请求迟到回填，不只是验证invalidate调用。复核者未运行测试；主控保存摘要 `work/cache-recheck-20261030/review.md`。
- R2核对10月21日收据中的4个服务、2个测试及runner共7个SHA256，当前一致；保留原有效RED记录，本轮没有为了重复复现而撤销已有修复。
- R3于2026-10-30主控实际执行上列完整白名单命令，退出0；逐白名单读取本次产生的XML并检查时间边界：**58类/450项，failure/error/skipped均0**，缓存专项23项包含其中。Maven BUILD SUCCESS，保留既有Lombok重复依赖与动态Java agent警告。源码未改变，不重复专项、Python或前端检查；本轮未执行真实Redis/数据库/供应商/e2e。
- R4更新HANDOFF/backlog/sprint、本卡与delegation-log；本轮实际委派1次，无整改重派，R1委派、R2–R4主控。未新增实施者：原因是实际工作区修复已完成且本轮无复现缺陷，并非跳过代码修改的委派/独立复核。

本轮完整证据目录：`C:\Users\yansheng\Documents\Codex\2026-10-30\c-users-yansheng-ideaprojects-ai-knowledge\work\cache-recheck-20261030`，含before.json、before-status.txt、review.md、final-java.log、receipt.json和run-state.json；日志不加入仓库。测试进程已结束，无在途业务写入。

未扩大已知边界：失效SET失败未作新增故障注入；上传fixture使用同步executor，未验证真实异步调度交错；事务fixture验证真实Spring提交/回滚同步但不模拟数据库数据回滚。当前无对应可确认阻断，不把受控验证写成真实服务验收。旧请求自身响应、失效Redis故障TTL降级、外部索引状态/孤儿清理仍按原说明处理。未提交、部署、连接真实服务或重建旧资料。

## 2026-10-21 实施与10-22交接（历史）

状态：[x] 本机完成，2026-10-21实施/独立复核/验证，10-22续作核对源码哈希并完成交接。run_id=retrieval-cache-20261021，revision=1，基线 f1b3c8741ea699a0fd4433e9ec446147cb9cf20c 加当前全部未提交改动。下方派发状态为过程留痕，以本行及最终结论为准。

目标：明确新增笔记、删除文件、删除知识库何时实际改变检索来源，在这些边界失效缓存，并阻止失效前请求回填陈旧缓存。先复现与确定契约，再最小本机修复。

## 预先编号工作项
1. C1 委派只读调查：实际来源、缓存读写、失效链路、事务与并发、离线测试入口。
2. C2 主控：依据代码证据定行为契约、范围及快照。
3. C3 委派实施：同一任务代码/测试/功能说明，真实RED→GREEN，仅专项测试。
4. C4 非实施者独立复核：需求、实际diff、并发与测试有效性。
5. C5 主控：最终已审阅回归、实际报告核验、共享交接与委派日志。

工作区 C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base。仅一个业务实施者可写，其他只读；主控独占本卡、HANDOFF/backlog/sprint/delegation-log。禁止reset/clean/stash/提交/部署、真实数据库/业务模型/生产操作、旧资料重切或向量重建。不重复探测模型通道或扩大预算。原生agent通道可用；费用未知，不增加外部付费调用。每实施任务首次执行加至多一次纠正，预期RED不计失败。

当前派发 cache-investigate-01，调查角色待绑定句柄；可读源码/测试/离线脚本，不得写业务文件或运行服务。报告 C:\Users\yansheng\.codex\tmp\retrieval-cache-20261021\investigation.md。调查后补确切允许文件、验收与命令。
`cache-investigate-01` 已绑定 `/root/cache_investigate_review`（gpt-6-luna），运行中。

## C2 已确认契约与实施边界

源码证据见私有 investigation.md；主控精读 RetrievalServiceImpl 的命中/末尾写入/失效、三类来源写入口及 OutlineIndexServiceImpl 的事务/无变化分支。现缓存命中绕过向量/BM25/树路由，TTL 5分钟，仅上传完成有失效；删key不足以阻挡迟到回填。基线原样快照及SHA256在私有 before/、before.json。

- A1：成功新增笔记、完成上传/覆盖、删除文件、删除有文件的知识库后，该用户后续检索不得命中操作前缓存。其他用户缓存保持；知识库标题/类别/简介更新、无来源文件的空知识库删除不需失效。
- A2：旧检索允许完成自身响应，但不能污染失效后新请求的缓存。采用Redis共享的每用户随机generation参与新命名空间cache key；一次请求从开始到回写固定同一generation，旧写仅进入旧版本key，由原5分钟TTL淘汰。generation不设TTL，不扫描/删除generation；首次缺失通过随机UUID + setIfAbsent建立，并在竞争失败后回读，避免过期/Redis逐key淘汰后复用旧generation。不得用本机计数或非原子check-then-set覆盖当前版本。
- A3：Redis版本读取/初始化失败时该次请求直接回源且不缓存；失效写失败保留既有best-effort语义及日志/TTL限制，不宣称Redis故障时强一致；null用户绕过缓存，防止全局无用户缓存失效不完整。用户权限/排序/score/查询归一化不变。
- A4：独立大纲仅实际变更节点/关联时失效；无变化重建、无标题且本就无节点不失效。失效须在实际事务提交后，回滚不推进版本。可让 invalidate 统一在事务活跃时注册 afterCommit，Outline 在实际写分支调用。不得在参与外层事务的 TransactionTemplate 返回时假定已提交。
- A5：部分写入已改变来源而后续索引/外部清理失败时仍需失效，不能因方法抛异常一直保留旧缓存。校验/归属拒绝/PROCESSING拒删在任何来源写前，不失效；对无法判定是否部分成功的来源写异常允许保守失效。不修外部索引状态/重试/原子性，不宣称清缓存能清远端孤儿。
- A6：回归必须使用真实 RetrievalServiceImpl + 有状态受控Redis边界/受控来源，验证重复查询命中、新增/删除后回源、用户隔离、旧请求通过latch交错回填后新请求仍新鲜；不能只断言调用invalidate。服务调用点可辅以顺序与负向验证。大纲真实Spring事务同步/受控事务管理器验证提交、回滚和无操作分支。

实施允许：上述4个service impl；必要配套现有/新增纯单测 src/test/java/com/yansheng/aiknowledgebase/*Cache*Test.java 及已有 RetrievalServiceImplTest、KnowledgeDeleteCascadeTest、FileDeleteGuardTest、FileServiceImplTest、DocumentNoteOutlineTest、OutlineIndexServiceTest、OutlineRebuildSafetyTest；scripts/test-offline.py仅按审阅新增纯单测到白名单；新增docs/retrieval-cache.md。如构造器兼容需改其他测试先报主控扩围，优先保持构造器兼容并正常注入依赖。禁止改共享状态。

C3 派发 cache-implement-01 / attempt1，实施角色待绑定。先写测试跑真实RED（保存日志/XML），再生产实现和专项GREEN；无测试并行。验证命令以根目录 python -B -X utf8 scripts/test-offline.py --test <已审阅相关类> --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd，新增类先核对外部mock隔离再入白名单。不要直接mvn默认发现外部测试。完整Java白名单回归由C5主控执行。报告/日志在私有任务目录 implement.md/red*.log/green*.log。未指定额外费用或截止时间，不扩预算。
`cache-implement-01` 已绑定 `/root/cache_implement`，运行中；共享工作区仅该实施者写业务/测试/功能说明。

C3 已交付进入 [R]：cache-implement-01 首次实施，新增 RetrievalCacheVisibilityTest 23项。有效RED为23项/16失败/0错误，red-confirmed.log/xml；第一轮并发夹具的自增修正单列，不冒充缺陷RED。专项8类/62项全部通过，退出0，green.log/green-xml；测试后只调整Knowledge删除try块缩进。当前业务资源已释放，无后台测试。C4派发 cache-review-01，复核 /root/cache_investigate_review 对照before实际差异和新测试，主控准备最终回归。

## C5 本轮已执行验证

主控2026-10-21统一运行完整已审阅Java白名单，命令 `python -B -X utf8 scripts/test-offline.py --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd`，退出0；按白名单逐类读取本次Surefire XML为58类/450项，failure/error/skipped均0。非历史428项；新增23项并替换旧扫描删除实现交互测试1项，净增22项。`final-java.log`及`receipt.json`保存在私有任务目录。报告收据脚本首次错误假设全部测试同一package，发现 JwtWhitelistNormalizationTest 位于不同package；按实际文件唯一匹配修正统计后成功，不重新执行已绿测试，不把统计脚本错误当Java失败。

另执行 `python -B -X utf8 -m unittest discover -s scripts/tests -p test_offline_runner.py -v`，14项、退出0，`final-runner.log`。生产范围 `git diff --check` 退出0，保留Git LF/CRLF提示。未改前端，不重复build；未跑真实Redis/数据库/供应商/e2e，不启动应用。

主控manifest对照：仅4个允许service、RetrievalServiceImplTest、离线白名单和本任务卡改变；新增测试及功能文档另核验。此前其他工作区文件哈希保持，既有OutlineIndexServiceImpl的事务/安全重建实现通过before增量diff保留。

## 最终结论与交接

C4 `cache-review-01` 已完成：非实施者 `/root/cache_investigate_review` 对实际before差异、新文件与RED/GREEN证据逐项核验，A1–A6在当前配置下PASS，无阻断。报告 `review.md` 明确只读，不替代主控测试。当前使用Spring事务同步，afterCommit/回滚由真实Spring事务管理器配受控资源验证；未来若改成禁用事务同步的自定义管理器，须重新审查提交时机，该自定义配置未验证，本轮不扩围。

2026-10-22续作核对 `receipt.json` 中生产源码、测试及离线runner SHA256均未改变，复用10月21日实际验收结果，不将历史测试冒充新运行。完成HANDOFF/backlog/sprint与本卡，保留旧历史段落。没有在途实施/测试，无需重新派发或恢复迁移。

实际委派3次：C1调查、C3实施、C4独立复核；均首次完成，无实施整改重派。C2/C5由主控完成，按预先5项计主控2项、委派3项。费用未知，未探测模型通道或增加外部付费调用。

本轮未commit/push/部署/重启应用，未连接真实Redis、数据库、业务模型、向量服务或修改旧资料。缓存失效不能保证远端孤儿清除；旧在途请求自身响应和Redis失效失败TTL降级仍保留。后续仅单独调查索引状态与外部清理重试，不重复本轮缓存修复。
