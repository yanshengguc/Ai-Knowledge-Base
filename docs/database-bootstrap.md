# 空白新库初始化

`docs/schema.sql` 面向 MySQL 8.x 空白新库的首次初始化，固定创建并选择 `ai_knowledge_base`。先确认目标没有既有业务表/资料，再由具备该目标库初始化权限的账号顺序执行全文；不忽略 SQL 错误、不用 `--force` 继续执行。本次维护没有连接或修改已有数据库。

前置条件为 utf8mb4、默认 InnoDB 存储引擎与可用的 ngram 全文解析器。脚本沿用 `utf8mb4_unicode_ci`，保留中文 FULLTEXT `WITH PARSER ngram`。它包含不可重复的 FULLTEXT 建索引步骤，不承诺整份脚本幂等；`CREATE TABLE IF NOT EXISTS` 也不会为旧表补列，因此不能把它当作已有库升级器。不要通过重复执行、忽略错误或先删全文索引来升级现有库。

初始化后基础集合为 8 张表：user、knowledge、knowledge_file、knowledge_chunk、token_usage、knowledge_outline_node、knowledge_outline_chunk、learning_record。用户角色由 user 的 CREATE 一次定义，默认 `user`。文件表包含可空 `error_msg VARCHAR(500)` 与既有可空 `failure_stage VARCHAR(32)`；文件失败原因可写入，恢复成功后错误/阶段可清空。

`learning_record` 已包含在新库脚本中，但同题复答、固定要点和反馈历史三个可选子表仍各自独立：

- `docs/migrations/20261008-learning-answer-attempt.sql`
- `docs/migrations/20261008-learning-question-criteria.sql`
- `docs/migrations/20261009-learning-feedback-history.sql`

这些子表依赖学习主记录，是否安装与功能开关应单独审阅；建表不等于启用功能或调用模型。已有库的学习主记录使用独立 `docs/migrations/20261007-learning-record.sql` 路径，但本轮不执行任何这些旧迁移。已有库若缺失角色列、文件错误列或阶段列，应先核对真实结构、备份并独立评审升级方案；本轮没有制作或执行已有库升级 DDL。

## 受控初始化验收

使用固定隔离入口：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1 -Suite SchemaBootstrap
```

`-DryRun` 只展示固定类和 opt-in 选择，不建目录、进程或数据库。SchemaBootstrap 套件沿用 runner 的随机非 3306 loopback 端口、唯一 schema、最小权限账号、PID/监听/数据目录身份核验与清理。只有本套件的临时库采用 `utf8mb4_unicode_ci`；Learning/FileIndexRetry 两个既有套件保持原有默认排序规则。

集成测试从真实 `docs/schema.sql` 读取全文，用 Spring ScriptUtils 处理注释、字符串和其中的分号。在内存 JDBC 记录边界收集语句后，严格核对唯一已知的 CREATE DATABASE/USE 头，拒绝额外数据库命令；只将这两条头绑定到经过验证的唯一临时 schema。其余 DDL 语句顺序与内容保持一致，再在真实受限连接上执行，执行前后核对 DATABASE()。不授权全局建库，不读取应用凭据，不连接现有应用库。

验收覆盖全文执行至 learning_record、8 张表、角色默认值/用户名唯一、关键 FK 与 CASCADE、中文 FULLTEXT MATCH，以及真实 FileMapper 插入、单条/列表/分页读取、500 字符错误/阶段写入和成功清空。另用真实源文件的依赖前缀单独验证文件 Mapper，使缺列问题不会被后面的重复角色错误掩盖。前缀验收不能替代全文验收。临时实例结束后清理服务器及数据目录；该证据不等于真实应用启动、既有库升级或生产验证。
