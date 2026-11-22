# 手动重试文件索引

在文件列表中，明确属于普通索引失败的文件和在线笔记可点击“重试索引”。重试复用原 fileId、已保存的 chunk ID、顺序和内容，重新调用 embedding 并执行 upsert；它可能再次产生模型费用，不是只补缺向量。不会读取 OSS、解析原文件、重新切片、保存新 chunks、大纲重建或隐式删除同名文件。OSS 到期问题仍不在本次工作范围。

入口为 `POST /api/file/{id}/retry-index`，沿用现有 JWT 与知识库归属校验。响应是当前 FileVO，包含 `indexRetryAllowed` 与 `indexRetryReason`。已成功文件重复请求直接返回当前 SUCCESS，不调用模型；PROCESSING 拒绝重复启动。只有 FAILED、failure_stage=INDEX、原 chunks 非空才可原子占用并进入现有文档 executor。前端受理后刷新并查询原 fileId；连续查询失败或超过轮询上限会暂停，提供“重新查询状态”。POST 超时/网络失败的结果属于未知，前端只查询状态，不自动再次 POST，也不把后台任务自行标记为失败。切换账号、知识库或卸载组件会撤销本地查询计时并拒收迟到响应。

阶段为可空 `failure_stage`：普通无旧版责任的上传/笔记严格索引异常为 INDEX；原操作有旧版责任的覆盖索引失败为 INDEX_REPLACEMENT；索引完成后旧版清理等失败为 CLEANUP；其他异常为 UNKNOWN。历史 NULL 保持未知，不根据 errorMsg 中文文案或当前同名资料猜测资格。INDEX_REPLACEMENT、CLEANUP、UNKNOWN 和历史 NULL 均不允许单独重试索引，应重新上传或删除失败记录。

重试前持久占用 FAILED→PROCESSING，只有成功占用者能排队。模型/向量调用在短数据库事务之外。严格索引全部写入且按 ID 回读完整后，条件更新 SUCCESS 并清除原因/阶段；失败或明确的 executor 拒绝恢复 FAILED+INDEX。所有终态条件更新都检查影响行数，迟到或已变化的任务不能无条件覆盖状态。尝试后的检索缓存以受理时捕获的用户 ID 失效。PROCESSING 没有自动租约接管：进程中断后不会自动重置或续跑，需要另行运维判断；本次不引入持久队列或恢复任务。

文件删除、知识库删除以及覆盖清理共用数据库短事务占用。对已经确定的目标按稳定 ID 顺序锁定读并占用，读取真正当前的状态/原因/阶段作为恢复快照。任一目标正处于 PROCESSING 或占用失败会整体回滚，事务提交前不做外部清理。外部失败则条件恢复仍存在目标的正确快照，保留原 ID 和 chunks。部分向量可能已经清理，保留的 chunks 仍支持已有 BM25 降级。该机制保护既定目标，不提供父级知识库新增文件与删除之间的全局互斥，也不承诺外部资源与数据库的分布式原子删除。

## 部署前置与缺列兼容

新增迁移为 `docs/migrations/20261030-file-index-retry.sql`，只编写，不自动应用，不回填历史失败。部署方应先备份、审阅并显式应用该迁移；本次没有更改现有数据库。基础 `selectById/list/page/saveFile` SQL 不引用新列。阶段读写使用只读列能力检查后的可选 SQL；未迁移时原上传、笔记、文件列表与失败信息查询继续旧路径，新重试失败关闭，列表显示“索引重试暂不可用”。普通用户界面不展示 SQL 或迁移细节。短事务占用使用旧字段也可工作，因此未迁移不允许绕过删除/覆盖互斥。

## 受控验收

纯 Java 通过已审阅 `scripts/test-offline.py --test <专项类>`；真实 JWT+standalone MVC、真实 File/Knowledge/Document/Indexing 与受控存储验证原始切片、阶段、权限、幂等、提交失败、互斥、回滚与缓存失效。前端用 `node frontend/scripts/test-file-index-retry.mjs` 运行真实 Vue mounted 事件与作用域生命周期测试，并用 `npm run build` 验证现有模板/API接线。

SQL锁与事务不能仅靠内存替身证明。受控 `powershell -NoProfile -File scripts/verify-learning-mysql.ps1 -Suite FileIndexRetry` 只创建独立临时 MySQL 实例、随机非3306 loopback端口、唯一 schema 和最小权限账号，选择固定 FileIndexRetryMySqlIntegrationTest 及显式 opt-in。脚本先核验实例 PID/路径/数据目录/监听身份，结束后回收该实例和临时目录，不读取应用凭据或连接现有库。Learning 默认套件保持兼容；不接受自由 Maven 参数。集成类不加入普通离线白名单。


## INDEX-03：已标识的处理中断恢复（默认关闭）

`indexing.retry-recovery.enabled` 默认false，可用 `INDEX_RETRY_RECOVERY_ENABLED` 开启。关闭时保留INDEX-02普通FAILED+INDEX重试，PROCESSING不能接管。独立新增迁移为 [20261030-file-index-recovery.sql](migrations/20261030-file-index-recovery.sql)，以前一版failure_stage迁移为前置；本轮仅在固定临时实例验证，未应用到现有数据库，默认bootstrap schema不变。

开启要求failure_stage及operation_kind/claim_token/claim_until完整兼容：可空、正确类型与长度、ASCII二进制比较、DATETIME(6)。缺迁移或结构不兼容时新重试入口失败关闭，基础上传/笔记/列表/删除仍可在旧库使用；不会静默退为无token任务。历史列值不回填，不依据中文错误、chunks存在或经过时间猜测原任务。

范围仅是本版“复用已保存切片的重试”：FAILED+INDEX且存在当前切片可创建RETRY_INDEX及服务端UUID任务。PROCESSING只有完整RETRY_INDEX/UUID/lease且DB时间已到期时才能显式换token，原子保持PROCESSING；未到期、初次上传/笔记/覆盖/清理、历史无标识或畸形元数据拒绝。SUCCESS重复请求零模型。token不发送客户端。

`INDEX_RETRY_RECOVERY_LEASE_SECONDS` 默认900秒，只允许60–3600。每次活性检查按DB当前时间续租，但必须原租约仍有效；过期token不能被检查复活。没有后台心跳、扫描队列或自动恢复。worker开始先确认活性，再重新读取当前非空chunks，再确认活性；不使用排队时旧快照，不读OSS、不解析/切片/保存新chunks/大纲。

活性检查还在每批开始、embedding返回后upsert前、逐条fallback开始及embedding返回后、最终完整性回读前执行。CancellationException直接停止，不作为provider失败触发fallback。成功、失败、源读取失败和明确提交拒绝均只可条件完成自身仍存活token，依赖当前DB user、knowledge及file归属；终态清空3个元数据，FAILED保留INDEX。丢失内存队列或服务对象重建后，需租约到期并人工再次POST；本轮测试重建服务对象，未模拟真实JVM崩溃重启。

界面复用原按钮：FAILED显示“重试索引”，服务端确认到期可恢复的PROCESSING显示“恢复索引”。GET发现恢复资格时刷新列表并暂停该轮轮询，用户可显式恢复一次。未知POST结果仅GET查询，不自动重新POST；原双击、scope/run、unmount及列表乱序保护保留。恢复复用切片但可能重复embedding费用，旧RPC无法撤销，不保证精确一次费用。

认证向量searchForUser现在在远端候选返回后复核当前DB chunk→file→knowledge→存活user，要求chunk/file匹配且两个owner一致，只返回DB正文和位置，保留provider score/顺序。陌生、错file、已删源、已删user候选丢弃；DB失败不回退远端正文，上层可走已有降级。原raw搜索/Agent/MCP架构不扩展。保留既定目标PROCESSING删除互斥；父级新增/删除全局竞态另列。

回退只关闭开关，不重置已令牌化PROCESSING、不删除字段或任务，需重新开启后人工恢复。部署须停止/隔离不认识token的旧worker，不支持旧二进制混跑。未标识历史任务需要人工单独调查，本轮不声称已修复用户现有全部卡住任务。不对旧fileId调用向量删除补偿，以免删新任务向量；不承诺物理孤儿自动清净、撤回在途响应或真实provider/生产可用性。本轮无现有DB、真实模型/向量/OSS验收。


兼容新结构时，清理或关闭模式的旧重试从终态起占，会在同一条件UPDATE中清除终态行残留的旧3元数据，防止把新清理误认成可恢复索引；不会改动或重置已PROCESSING任务。缺列/不兼容结构保持基础SQL。活性DB读取无法确认也作为取消停止，不能触发逐条模型fallback；最终完整性回读的CancellationException同样直抛。
