# DB-INIT-01 数据库初始化脚本一致性

状态：[x] 本机完成，D4独立复核PASS，D5主控验收通过。run_id=schema-bootstrap-20261030，revision=1。用户继续本机维护项目；沿用scrum-dev，实施与独立复核分离。基线为f1b3c8741ea699a0fd4433e9ec446147cb9cf20c及当前全部未提交改动；实际文件清单与SHA256已保存至本轮Codex工作目录work/schema-bootstrap-20261030/before.json。

本轮候选问题来自上一轮数据库说明书核对：主建表脚本未包含代码读写的error_msg，同时user.role既在CREATE中定义又在末尾ALTER追加。先复现空白新库执行与当前应用字段契约，再界定最小修复；不把历史数据库迁移执行当作初始化验证。

## 工作项

1. D1 只读调查者核对schema、独立迁移、mapper及初始化/隔离测试入口，给出证据、复现建议及最小范围；主控据此确认契约。
2. D2 主控定验收与允许文件，备份待改文件原始字节，区分新库初始化、可选学习模块迁移及已有库升级。
3. D3 单一实施者先有效RED，再修复脚本与必要测试/说明，仅跑相关专项。
4. D4 非实施者独立审实际diff与测试承重，检查是否误触既有迁移或弱化字段契约。
5. D5 主控执行必要回归与隔离新库验证，核对源码/范围与临时资源清理，更新HANDOFF/backlog/sprint和委派日志。

## 边界

保留全部dirty；禁止reset/clean/stash/commit/push/部署、生产操作、现有库DDL或重跑旧迁移、重切片/重建向量，OSS到期继续暂不处理。仅可通过已审阅的固定入口创建独立临时MySQL、随机非3306 loopback端口、唯一schema及账号，验证后核验并清理本轮实例；不读应用凭据、不连接现有数据库/Redis/模型/向量/OSS。调查仅写工作目录报告，不写源码或运行构建。主控独占共享文档与最终构建；实施初次加至多一次纠正，预期RED不计失败，不探测模型通道或扩预算。

本轮证据目录：C:\Users\yansheng\Documents\Codex\2026-10-30\c-users-yansheng-ideaprojects-ai-knowledge\work\schema-bootstrap-20261030。


## D2 行为契约与实施范围

已定位：`docs/schema.sql`在user建表时已有role，末尾再次ADD导致空白库1060并阻断learning_record；knowledge_file没有FileMapper普通查询与状态写入所需error_msg。现有两套MySQL集成测试自建夹具，不能证明主脚本有效。调查报告保存在本轮证据目录investigation.md。

- A1 新库：固定数据库头被严格校验后，仅将数据库选择适配至本轮临时唯一schema；顺序执行真实schema.sql其余全部DDL，必须无错误完成到learning_record。不忽略SQL错误，不跳过重复ALTER来让测试通过。保持utf8mb4_unicode_ci和ngram索引语义。
- A2 字段：新增`error_msg VARCHAR(500) NULL`，匹配现有错误截断上限；通过真实FileMapper完成文件插入、列表/单条读取、FAILED错误及failure_stage写读、成功清空错误/阶段，证明500字符可保存。不得改变既有数据库列类型、迁移或业务服务逻辑。
- A3 模型：验证8张基础表、默认user角色、关键关系/唯一约束及FULLTEXT索引存在；learning_record可用。复答、固定要点、反馈历史3张可选表仍独立迁移，不并入本轮基础脚本。
- A4 使用边界：schema.sql仅面向空白新库首次初始化，不承诺整份脚本可重复执行；原有库升级应另行按真实结构核对，不建议忽略错误或重复执行整份脚本。本轮不制作/执行既有库迁移。
- A5 入口：在已有隔离MySQL runner中增加固定SchemaBootstrap套件及显式Java opt-in，拒绝任意套件/参数，DryRun无副作用；沿用临时实例身份、最小权限账号、唯一schema与清理防护。真实DDL含字符串内分号，不能split(';')；优先复用Spring ScriptUtils，并精确处理预期数据库头，不实现通用SQL解析器。执行前后核对DATABASE()，不加载应用配置或凭据。
- A6 回归：先保留真实业务RED（重复列1060及缺error_msg可分别复现；不能只有权限/语法夹具失败），修复后专项GREEN。独立复核检查实际diff和承重断言，主控统一验收。现有业务Java/前端未改时不机械重跑全部历史测试，保留未跑边界。

实施者只允许修改：`docs/schema.sql`、`scripts/verify-learning-mysql.ps1`、`scripts/tests/test_learning_mysql_runner.py`；可新增`src/test/java/com/yansheng/aiknowledgebase/SchemaBootstrapMySqlIntegrationTest.java`和`docs/database-bootstrap.md`。如需额外文件，先报具体原因由主控修订，不自行扩大。共享HANDOFF/backlog/sprint/本任务卡/委派日志由主控独占。修改前7个可能受影响既有文件已按原字节备份并与before.json核对一致。

实施允许专项命令：`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1 -Suite SchemaBootstrap`（内置离线Maven固定选择）以及`python -m unittest discover -s scripts/tests -p test_learning_mysql_runner.py`。并发构建禁止；输出、退出码及失败原因保存本轮证据目录attempt1。主控最终必要回归为SchemaBootstrap真实临时MySQL及runner防护；runner改动对旧固定选择有回归覆盖，必要时再跑FileIndexRetry兼容套件。


## 执行登记

- D1：schema-investigate-01（/root/cache_audit，只读）已完成；证据见investigation.md。未运行测试/数据库/构建，确认两个根因及独立学习迁移边界。
- D2：主控已完成契约/范围和7文件原字节备份；baseline HEAD与510文件hash保持。
- D3：schema-implement-01（/root/index_implement，首次实施）已完成并冻结5文件；target已释放。只允许本卡5文件范围，主控不并行测试；历史INDEX-02执行次数不用于本任务。
- D4：schema-review-01（/root/cache_audit，非实施者）只读复核PASS、无阻断。D5：主控最终验收完成；历史验收不计作本轮通过。


## D3–D5结果、证据与验收边界

仅5个实施文件发生预定变化：schema补可空error_msg、移除重复role ALTER并纠正首次初始化说明；runner仅增加固定SchemaBootstrap选择/opt-in及该套件临时库unicode_ci；新增集成测试与初始化说明，更新runner防护。未改业务Java、前端、已有迁移、README或离线白名单。旧Learning/FileIndexRetry固定选择及默认排序规则保持。

有效RED（attempt1，原schema与baseline hash一致）：

- runner新增选择测试：16项中1项失败（旧ValidateSet拒绝新套件）；接线后16项通过。
- 真正SQL：3项中2项断言失败、0错误、0跳过。完整顺序执行第11条触发MySQL1060/42S21 Duplicate role；真实FileMapper在源文件依赖前缀建表后selectById报Unknown column error_msg。其余头绑定/正文保持/注释内分号/额外切库拒绝检查通过，非权限或夹具失败。
- 最小schema修复后，实施者同入口3项全部通过；没有吞错、跳ALTER、改业务契约或执行旧迁移。只有一次实施，无整改重派。一个证据目录未建的日志重定向在测试启动前失败，补目录后才运行实际RED，未将它当作业务复现。

主控2026-10-30最终实际执行：

|命令|结果|证据|
|---|---|---|
|`powershell -NoProfile -NonInteractive -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1 -Suite SchemaBootstrap`|退出0；MySQL 3项，failure/error/skipped均0|final-bootstrap.json、final-bootstrap.log、final-maven.log、final-SchemaBootstrapMySqlIntegrationTest.xml|
|`python -B -X utf8 -m unittest discover -s scripts/tests -p test_learning_mysql_runner.py`|退出0；16项OK，未跳过|final-guards.json、final-guards.log|

主控运行时间与5文件SHA256均在final-*.json；与实施GREEN及独立复核的5文件SHA一致。真实测试覆盖全部8张基础/主记录表、角色默认值/用户名唯一、outline唯一索引、7个CASCADE关系、实际删除级联、ngram中文MATCH、LearningRecordMapper能力与记录写入、500个Unicode字符（含emoji）错误/阶段读写和SUCCESS清空。可选子表不包含在基础8表内，仍按既有独立迁移和开关决定。

最终临时run_id=2b2ec788e2ba4b45a5e2ae7bccb519b1；final-cleanup.json记录确切临时目录不存在、匹配mysqld进程0。实施RED/GREEN两个临时实例也有对应清理收据。未创建固定应用业务库；测试只校验并绑定原数据库头到唯一临时schema，其他原DDL经ScriptUtils解析后顺序执行，账号无全局CREATE。

独立review.md逐项核对A1–A6、真实diff/RED/GREEN/XML及最终主控收据，结论PASS、无阻断；复核者未重复运行测试或写仓库。范围核对见scope-audit.json和actual.diff：510个原文件均仍在，除3个允许实施文件及4个共享交接文件外保持原字节；新增2个实施文件和本任务卡。HEAD不变，全部既有dirty保留。docs/delegation-log.jsonl记录实际3次派发、主控D2/D5共2步、委派D1/D3/D4共3步。

本轮无生产Java/前端修改，因此未重跑历史Java全白名单492项、前端或另外两个完整MySQL套件；旧runner选择由16项防护回归及实际diff覆盖。这些历史结果不能标成本轮新验收。未验证真实应用启动、已有库升级、浏览器/JWT、真实模型/向量/Redis/OSS或生产；未执行可选学习迁移、索引重试已有库迁移或重建旧资料。当前完成只代表本机新库脚本与受控存储契约，主脚本仍不保证重复执行幂等，OSS继续暂不处理。
