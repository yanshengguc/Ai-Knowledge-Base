# INDEX-01：索引完成状态与外部向量清理重试

状态：[x] 本机修复、独立复核及主控验收完成（2026-10-30）。run_id=index-cleanup-20261030，task_id=INDEX-01，revision=1。工作区 `C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`，基线 `f1b3c8741ea699a0fd4433e9ec446147cb9cf20c` 加全部既有未提交改动，初始494文件SHA256见当前Codex工作目录 `work/index-cleanup-20261030/before.json`。下方阶段状态为过程留痕，以本行及最终结果为准。

用户目标：索引未完成时不误报完成；外部清理失败有明确、可重试的行为。先按源码调查和受控测试复现，再确定最小契约、修复并回归。OSS已到期，用户明确暂不处理：不续费、配置、访问或验证真实OSS，相关边界可受控模拟。

## 预先编号工作项

1. I1 委派只读调查：索引异常/返回值如何影响文件状态，现有清理/重试机制与删除调用链，实际测试覆盖及最小复现建议。dispatch=index-investigate-01，执行者`/root/cache_audit`（gpt-6.1-sol），已派发；不运行测试、不修改文件。
2. I2 主控：依据证据明确用户可见行为、兼容边界、允许文件、输入输出契约及验收，保存改动前快照。
3. I3 委派实施：代码、配套有效测试及功能说明为同一任务；先实际RED后最小GREEN，仅专项验证。执行者待调查后确定。
4. I4 非实施者独立复核：按契约检查真实差异、关键调用链及测试有效性；不重复运行完整回归。
5. I5 主控：统一已审阅离线回归，核对实际XML、源码/范围、共享交接和委派日志。

只允许一个业务写入者，主控独占本卡/HANDOFF/backlog/sprint/delegation-log。保留所有未提交改动；不reset/clean/stash/commit/push/部署、不操作生产/真实数据库/Redis/向量/业务模型或OSS，不重切旧资料、重建向量或迁移。已有原生agent通道直接复用，不探测模型通道或扩大付费预算；费用未知。实施首次执行加至多一次纠正，预期RED不计失败。无用户指定额外截止时间。

验证入口候选：根目录 `python -B -X utf8 scripts/test-offline.py --test <已审阅相关类> --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd`；专项由实施者执行，最终去掉--test由主控统一执行。具体类与隔离边界待I1核验；不直接运行未经审阅的Boot/e2e/维护测试。日志和报告仅写当前Codex工作目录的 `work/index-cleanup-20261030/`。

## I1证据与I2行为契约

只读调查已完成，尚未执行复现。主控精读对应完整函数确认：IndexingServiceImpl累计failCount、核验数量不符/异常均正常返回；上传据此清旧版并置SUCCESS，笔记保存前已赋SUCCESS。VectorStoreServiceImpl对不可用、查询/删除失败、异常及安全上限均吞错，调用方又先删本地定位。现有日志不是可靠的重试入口。FileMapper.selectById漏选error_msg，列表查询已含此字段。

- A1 完成契约：每个预期chunk有有效ID，批量/逐条回退索引全部成功，且按ID回读数完整，indexChunks才正常返回。缺ID、部分/全部失败、回读不完整/无法确认均明确抛错；保留已有批量失败逐条回退，回退全部成功且验证完整仍成功。保留MySQL chunks和现有BM25降级，不增外部调用长事务。
- A2 状态契约：沿用PROCESSING/SUCCESS/FAILED，不增前端枚举。上传及笔记在索引开始前PROCESSING，确认完成后SUCCESS；索引失败存FAILED与明确原因，笔记仍向上抛错。新索引失败不能清理任何旧版本。覆盖若新索引成功、旧版清理失败，本次处理仍FAILED，原因说明清理未完成；旧版本地记录全部保留，不能声称旧向量全保留。大纲仍为既有可选降级路径，SUCCESS不代表大纲可用。
- A3 向量删除契约：正常返回须有成功的file_id限定查询确认无残留；删除末页不直接推断完成。不可用、null/错误响应、SDK异常、重试上限且仍有残留均明确失败。保留现有每页100、最多50轮/5000条有界删除与逐条失败重试，允许最后查询确认恰好到界时已清空；不得无限循环。null fileId保留既有无操作兼容；真实有效ID不得静默降级为成功。
  - 空确认仅指成功query返回空List；response/output/doc为null均不算确认。delete响应空/缺项不得直接当作清完。第50轮删除后可有第51次只读query，不能第51次删除。
- A4 可重试删除：鉴权/PROCESSING护栏先于外部写。文件先确认向量清理，再删chunk/文件记录；知识库先确认全部目标文件向量清理，再开始任何本地删除；覆盖同样先确认全部旧版向量再删旧版记录。外部失败保留原文件/知识库ID及chunks，允许用户再次调用原删除接口，跨进程重启的定位靠现有数据库记录。部分向量可能已清，BM25仍可用；保留CACHE-01 finally失效。不是后台自动重试或分布式原子删除。
- A5 处理中护栏：知识库含PROCESSING文件则写前拒删；同名覆盖遇PROCESSING旧版则写前拒绝，避免已知在途任务重新写回。此快照护栏不等于跨请求/多实例互斥，不扩展并发上传锁或分布式状态机。OSS实现/配置不变、不联调；清理调用放在向量确认之后并保持best-effort，不让OSS异常阻断向量工作。
- A6 回归：真实IndexingService、DocumentService及File/Knowledge入口配受控存储，断言最终文件状态、保留/删除的本地和向量来源；SDK响应受控但VectorStore删除逻辑真实。覆盖批量回退、部分失败/核验不完整、笔记终态、删除失败后同ID成功重试、多文件后项失败保留全部本地、PROCESSING拒绝、旧版保护及缓存失效。先真实RED，报告给主控确认原因后再改生产。

允许生产写：IndexingServiceImpl、VectorStoreServiceImpl、FileServiceImpl、KnowledgeServiceImpl；IndexingService/VectorStoreService接口注释、FileStatus注释、DocumentServiceImpl相关过时注释；FileMapper.xml补单文件error_msg。保留void接口，通过异常反馈，修正upsert被误写为跳过/只补缺失的说明。不改schema、迁移、调度器、OSS实现、前端或新HTTP接口。

允许配套：新增纯单测IndexingCompletionStateTest、ExternalCleanupRetryTest；现有IndexingPostVerifyTest、IndexingReindexTest、VectorStoreDeleteRetryTest、FileServiceImplTest、FileDeleteGuardTest、KnowledgeDeleteCascadeTest、DocumentNoteOutlineTest、RetrievalCacheVisibilityTest（只调整新契约影响的夹具/断言，保留行为覆盖）；scripts/test-offline.py仅加入经审阅新类；新增docs/indexing-cleanup.md。发现其他必要文件先报主控扩围。

I3 dispatch=index-implement-01/attempt1，执行者`/root/index_implement`（gpt-6.1-sol），已派发先写测试/运行RED，等待主控确认失败原因后实施生产。一个实施者写上述范围，主控不同时测试。专项使用上列8个已审阅类及新增两类；不运行真实集成/维护测试。工作目录证据保存red.log、red-xml/、green.log、green-xml/和implementation.md。收到RED报告不算失败/重派；如实现交付失败，分类后最多一次纠正。

I3首轮RED已核验：新增两类共21项，20失败/0错误/0跳过，主控逐XML读取，生产源码SHA256未变。关键断言为部分索引预期FAILED实为SUCCESS、清理异常未抛、旧版本地记录提前删除、末页缺最终确认及PROCESSING未拒绝。主控确认进入实现；同时要求夹具按真实数据库语义复制存储行、int mapper返回影响行数并从持久行断言终态（上传返回对象不冒充异步数据库终态），先补准确夹具复跑RED再实施。此为同一执行中的测试质量核对，不是失败重派；原RED证据保留。

修正夹具后RED仍为21项/20失败/0错误（red-confirmed.log/XML），随后主要修复首轮专项10类66项通过，green-initial.log/XML保留。实施过程中补核对全局异常handler：一般异常会变为“系统异常”，不能满足明确可重试提示；实施者正在强化两项真实handler行为测试，确认增量RED后在既有File/Knowledge业务层包装稳定BusinessException，日志保留cause，避免暴露SDK细节。该工作仍属A4既定明确错误契约，最终GREEN与独立复核尚待。

I3最终交付：原执行首次完成，无整改重派。可见错误增量RED为11项/2失败/0错误，主控已核对具体失败为期望BusinessException却收到IllegalStateException；包装后最终专项10类66项、失败/错误/跳过均0、退出0。相对before实际差异actual.diff、18文件列表changed-files.json及实施报告implementation.md保存在工作证据目录；没有在途测试。I4 dispatch=index-review-01，非实施者`/root/cache_audit`待派发复核，主控准备完整已审阅回归。

## 最终结果与I5验收

I4已完成：非实施者`/root/cache_audit`独立精读实际代码、before差异、新测试、RED/GREEN及最终收据，A1–A6均PASS，无阻断整改。报告review.md仅由其写入工作证据目录，没有运行测试或修改仓库。业务执行改动限定4个服务；其余生产变化为契约注释与FileMapper单文件查询error_msg。18项实施文件（15项既有＋3项新增）与manifest/actual.diff吻合，全部此前无关改动保留。

主控2026-10-30实际执行：

| 命令（仓库根目录） | 本轮结果 |
| --- | --- |
| `python -B -X utf8 scripts/test-offline.py --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd` | 退出0，BUILD SUCCESS；60类/472项，failure/error/skipped均0。逐白名单核对本次XML时间边界及源码哈希，issues为空。较本轮前450项新增21项业务测试及1项缓存回归，净增22项。 |
| `python -B -X utf8 -m unittest discover -s scripts/tests -p test_offline_runner.py -v` | 退出0，14项通过；用于本次白名单修改的入口回归。 |
| `git diff --check -- <实施清单及共享交接文件>` | 退出0，保留已有LF/CRLF提示；Maven既有Lombok重复依赖与动态agent警告未扩围修复。 |

证据目录：`C:\Users\yansheng\Documents\Codex\2026-10-30\c-users-yansheng-ideaprojects-ai-knowledge\work\index-cleanup-20261030`。包含before.json/before/、investigation.md、三组RED日志/XML、green.log/green-xml/、implementation.md、actual.diff、changed-files.json、review.md、final-java.log、final-runner.log、final-receipt.json与final-run-state.json。全部测试进程结束，无在途写入；日志不加入仓库。

实际委派4次：I1调查、补充一次只读契约核查、I3实施、I4最终独立复核；无整改重派。按预先5项计I1/I3/I4共3项委派，I2/I5共2项主控。没有探测模型通道、增加外部模型调用或扩付费预算，原生agent费用未知。

仅本机代码和受控验证，不是发布或真实服务验收：未commit/push/部署/重启应用，未连接数据库、Redis、业务模型、向量服务或OSS，未重切/迁移本人旧资料。受控测试的recreation是服务对象重建，不是实际JVM重启；真正HTTP端到端及真实持久化重启未验证。重试通过原删除入口人工触发，后台补偿、索引失败恢复入口、跨请求/多实例互斥及外部确认后数据库原子性不在本轮；可选大纲降级保持。
