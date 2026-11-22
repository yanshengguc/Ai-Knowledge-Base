# INDEX-03 索引处理中断后的恢复

状态：[x] 本机实现、独立复核及主控最终验收完成。run_id=index-recovery-20261030，revision=3。用户要求继续优化；按当前未完成待办优先处理进程中断后PROCESSING恢复，不重复OPT-04或旧迁移。此前557项Java/16项记忆SQL为历史验收，不计本次结果。

## 预先编号工作项

1. I1 委派只读调查所有PROCESSING进入/退出路径、既有操作占用、重试/删除/覆盖、任务中断及迟到写的实际行为与测试基础，给出证据和最小安全范围。
2. I2 主控确定可恢复资格、幂等、权限、占用/失效及迟到结果、删除/容量无关边界、缺迁移兼容和回退契约，备份精确允许文件。
3. I3 单一实施者先有效RED再最小实现、专项回归和功能说明；最多首次交付加一次整改。
4. I4 非实施者独立复核真实diff、调用链、权限/并发、测试承重及未验证边界。
5. I5 主控统一最终必要回归，检查XML/源码hash/范围/资源清理，并更新交接/待办/Sprint/委派日志；已完成条目按用户要求注释保留。

## 当前依据与限制

INDEX-02已提供FAILED+INDEX+保存chunks的主动重试，FAILED→PROCESSING短事务占用，复用chunks且严格写入/回读才SUCCESS；PROCESSING不接管。原上传/笔记/覆盖/删除也可能占该状态，不能仅凭时间或errorMsg认定是可重试索引。既定目标互斥不等于父级新增文件/删除全局互斥，本轮不自动混入后者。

仓库C:/Users/yansheng/IdeaProjects/Ai-Knowledge-Base；HEAD=f1b3c8741ea699a0fd4433e9ec446147cb9cf20c，533个基线文件及当前dirty状态原样保存到本次Codex工作目录work/index-recovery-20261030/before.json、before-status.txt。源码调查委派，主控独占契约/共享文档/最终验收；共享根目录最多一个实施写入者，不并发构建target。禁止reset/clean/stash/commit/push/部署。

只做本机开发与交接；不连接或改动现有数据库、生产、真实模型/向量/Redis/OSS，不读应用凭据，不处理旧资料/重切片/重建向量/重跑迁移，不探测模型通道或扩大付费预算。OSS继续暂不处理。真实SQL仅可在审阅后的固定runner所建唯一临时MySQL（随机非3306 loopback端口、独立datadir/schema/账号、实例身份核验及自身清理）验证，外部调用全部替身。不得把锁/条件更新的内存测试冒充真实SQL并发验证。

调查仅可写证据目录报告，不改仓库代码/测试，不运行应用/构建/测试。具体方案须据实际实现选最小可保证边界；不承诺仅重置状态即可安全恢复、不承诺撤销已发送远端请求或精确一次模型调用，不新增通用任务框架。缺必要信息才询问用户。

## revision 2 行为契约

调查证据：本次工作目录investigation.md。PROCESSING有上传、同步笔记、FAILED重试、删除/覆盖清理多种来源，INDEX阶段也会被cleanup保留；不能按状态、时间、chunks或错误文案推测来源。恢复后旧任务终态会有ABA风险，部分本地删除失败还可能保留file行但无chunks，认证向量路当前只做fileIds前置过滤，故DB候选复核为本轮必要前置。

- A1 范围与兼容：独立 `indexing.retry-recovery.enabled=false` 默认关闭，关闭沿用INDEX-02普通FAILED重试；开启必须failure_stage及新3字段结构兼容，否则新的重试入口失败关闭，基础上传/笔记/列表/删除SQL仍兼容旧库。新DDL仅交付，不执行于现有库，不改变bootstrap默认schema。列 `operation_kind`（RETRY_INDEX）、`claim_token`（UUID且区分大小写比较）、`claim_until`（DATETIME(6)）全部nullable，不回填历史。实际能力核验类型、长度、nullable、时精度、字符集/比较语义，不只数列。
- A2 资格与幂等：复用POST retry-index及VO能力字段。FAILED+INDEX+当前非空已保存切片可起新令牌任务；PROCESSING只有RETRY_INDEX、完整token、DB时间已过期的租约才能显式接管，原子换token且保持PROCESSING，不先改FAILED。SUCCESS重复零模型；未过期/无标识/初次/cleanup/旧覆盖流程/不完整元数据拒绝。双请求最多一个成功占用。新任务状态完成后清除3元数据，FAILED保留INDEX以便显式重试。
- A3 权限与源：新claim、接管、worker活性、终态以当前DB user存在、knowledge.user_id及file归属为准，token不发客户端。沿用短事务行锁作最终校验，外部调用均在事务之外。worker开始确认自身活性，再重新读当前非空chunks及再次检查活性；不依赖排队时的快照，不读OSS/解析/重切/写新chunks/大纲。明确源读取失败只可结束自身token，不能空跑成功。
- A4 租约与迟到：默认900秒有限租约，配置仅允许60至3600秒；每个活性检查在当前token/owner/状态及尚未过期条件下延长租约（DB时间），不复活过期token。无后台心跳/自动恢复；慢RPC跨越租约也会失去完成权。检查在worker开始、源读取后、每批开始、embedding返回后upsert前、逐条fallback开始和embedding后、最终完整性回读前；CancellationException必须直抛，不能当provider失败触发fallback。成功/失败/提交拒绝均条件完成自身仍有效token；旧队列任务零provider，旧运行任务停止后续调用但已发RPC无法撤回。恢复可能重复embedding费用，不承诺精确一次。
- A5 删除与检索：保留既定目标PROCESSING互斥，父级新增/删除竞态另列。认证searchForUser远端候选返回后，用当前DB chunk→file→knowledge→存活user复核；匹配chunk/file、owner，只取DB正文/位置，保留远端score及顺序，丢弃缺失/陌生/错file候选。DB失败不返回远端正文，可由既有上层降级。复用当前查询或小幅加user约束，不扩展Agent/MCP/raw search架构。不能用旧任务deleteByFileId补偿以免删新向量；不保证跨已删除file的物理孤儿自动清净，也不撤回已返回内容。
- A6 交互：复用按钮，FAILED显示重试索引，明确可恢复PROCESSING显示恢复索引；提示复用切片及可能重复向量化费用。GET检测到恢复资格刷新列表并暂停该轮轮询，paused后允许一次显式恢复。资格由服务端DB时间决定，未知POST仅GET，不自动POST；保留双击防护、run/scope/unmount隔离及列表乱序保护。
- A7 回退：关闭功能不重置已令牌化PROCESSING，不删字段/任务，需重新开启后恢复；不支持旧版本worker混跑，新部署须隔离旧worker。未标识历史任务需人工单独调查，不以本轮代码完成冒充用户现有卡住任务已恢复。

I3实施中补充裁决（未扩大范围）：终态行可能残留RETRY_INDEX元数据；cleanup或关闭模式的旧重试从终态起占时，若新结构兼容，须同事务清除3元数据，避免新的清理PROCESSING被误认恢复来源。缺列/不兼容仍使用原基础SQL，不重置任何PROCESSING。最终向量回读抛CancellationException也须直抛，不能包装成普通失败。

## I3允许范围与验收

精确实施29路径及共享5路径见本次工作目录allowed-scope.json；现有文件原始字节已复制到originals并核对before.json SHA。实施者只写implementation范围，主控独占shared。新增必要路径须先申请主控备份/扩范围，不能为单测便利改无关逻辑。

先有效业务RED（断言而非编译/setup错误），再实现：丢队列/重建服务恢复、双接管、过期/旧token拒绝终态、旧排队零provider、source读取失败、取消不fallback、迟到upsert后DB删除/部分删除候选不可见、当前owner/已删user/匿名/跨用户、缺迁移与不兼容字段、默认关闭、Vue实际PROCESSING入口/paused恢复/未知POST只GET。真实SQL扩固定FileIndexRetry suite，验证锁/CAS与DB时钟、实际mapper/迁移、双连接并发、事务外provider，并保留既有互斥用例。精确选类白名单须审阅，新类禁真实provider。专项可运行脚本test-offline.py指定类、固定临时MySQL suite及真实Vue脚本；不重复全组，主控在独立复核通过后统一运行全组、必要SQL/前端及护栏验证。

派发index-recovery-implement-01为首次实施；报告需保存命令/退出码、RED/GREEN、固定XML与hash、真实diff、未覆盖边界/临时资源收据，完成后冻结源码、退出全部会话并释放target。最多另一次完成后整改。I4由cache_audit独立复核，I5最终由主控执行。

## revision 3 唯一整改 R1

首次实际22实现文件；专项Java6类47项、真实临时MySQL22项、Vue15项及build通过，但独立复核FAIL（independent-review.md）：开关on的FAILED路径先读完整chunks，空源时早于当前DB身份/归属校验返回源状态错误；预读也不能作为锁后当前源的非空保证。当前测试有源权限用例未覆盖该空源顺序，不能用GREEN掩盖缺口。

整改index-recovery-implement-02范围不扩：移除retryRecoverable的鉴权前全文切片读取，在claimRecovery短事务内先锁存活owner/knowledge、锁file并核对归属/状态，**仅FAILED新任务**以EXISTS检查当前保存源非空再换token；无权用户不查询源，无源授权任务保持FAILED且不占用/不入队。PROCESSING到期接管的源失败路径仍保留，由worker新鲜读取后条件FAILED，以留出后续删除/再处理出口；SUCCESS保持零provider无源查询。worker开始fresh-read/再次活性检查不可移除。

先真实JWT/MVC+实际服务断言RED（空源外人/已删user应权限拒绝、授权空源不claim/queue），再补实际SQL锁后空源拒绝状态/token不变及锁前清源失败恢复交错。源检查失败事务回滚，不入队；不得引入全局JWT/删除事务重构。只复跑受影响专项和固定SQL；前端/Indexing/检索核心若字节未改可保留原本轮证据。原FAIL和attempt1证据保留，attempt2另存，之后独立复核与主控全组。

## I4/I5最终验收（2026-10-30）

唯一整改后独立复核PASS，无新增阻断；首轮FAIL、有效RED及attempt1/attempt2完整日志和真实diff保留。最终实现累计22路径（20既有+独立迁移及专项测试2新增），主控共享文档5路径；与533文件dirty基线比较，无删除/越界/HEAD变化，原字节备份可追溯。派发5次：调查1、实施2、独立复核2；预编号工作项主控I2/I5=2、委派I1/I3/I4=3，不事后拆步。

主控在复核冻结的源码上统一执行，所有命令退出0：

| 验证 | 本轮结果 | 实际入口 |
| --- | --- | --- |
| 审阅后的全部离线Java | 67类579项，失败/错误/跳过0 | `python -B -X utf8 scripts/test-offline.py --maven C:/apps/maven/apache-maven-3.9.11/bin/mvn.cmd` |
| 固定隔离MySQL | 25项，失败/错误/跳过0 | `powershell -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1 -Suite FileIndexRetry` |
| 真实Vue hook/Panel/Detail | 15项通过 | `node frontend/scripts/test-file-index-retry.mjs` |
| 前端类型检查/构建 | 通过 | frontend内 `npm run build` |
| 离线选择护栏 | 14项通过 | `python -B -X utf8 -m unittest discover -s scripts/tests -p test_offline_runner.py` |
| 隔离MySQL入口护栏 | 17项通过 | 同上 `-p test_learning_mysql_runner.py` |

证据根为 `C:/Users/yansheng/Documents/Codex/2026-10-30/c-users-yansheng-ideaprojects-ai-knowledge/work/index-recovery-20261030/`：final-java/mysql/vue/build/guards/mysql-guards各JSON与log，final-xml/final-mysql-xml保存本次XML；final-integrity.json核验源码hash、非旧XML、原基线范围与HEAD；independent-review-final.md为PASS，independent-review.md保留首轮FAIL。5次临时SQL运行均核验目录与对应mysqld不在，最终run=e7497f74e36f4fda9e096c0104016c18；所有测试会话退出，target释放。

仅执行固定隔离新库SQL/受控provider与JWT组件测试，未连接或迁移现有库、未启动业务应用/真实JVM崩溃验证、未调用真实模型/向量/Redis/OSS、未操作生产/旧资料、未提交推送部署。迁移仅交付，默认开关仍关闭；真实启用/混版隔离、本人资料及供应商验收不计本轮完成。历史无标识/初次任务、父级新增删除互斥、自动队列/物理孤儿补偿留待独立契约。已完成backlog条目按用户要求HTML注释保留，未完成边界仍可见。
