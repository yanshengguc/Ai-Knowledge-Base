# 学习记录：独立 MySQL 验证

> 2026-10-08最新固定要点增量：真实隔离MySQL34/0失败/0错误/0跳过，新增要点表、Spring事务父子原子保存/失败回滚、冻结引用/归属/级联/缺表与结构检查通过，临时实例已清理。该独立验收不连接应用库；本机应用库要点迁移随后单独执行，生产仍未迁移。见 [实现与证据](learning-criteria.md)。

> 2026-10-08复练增量：最终独立真实MySQL **27项/0失败/0错误/0跳过**。新增子答原文、幂等/并发、解释事实、归属/级联、排序及缺表/完整唯一键/FK兼容，详情见 [同题再次回答](learning-reanswers.md)。下面18/17项为此前阶段数量，仍不代表生产迁移或付费供应商集成。

> 2026-10-08增量：隔离真实MySQL **18项/0失败/0错误/0跳过**，临时实例已清理。未变化的大纲重建保留节点ID，记录仍current；真实改变切片仍提示变化。新增关联写入故障注入，使用Spring事务管理器与SqlSessionTemplate，确认旧节点/关联/原答快照完整回滚。见 [本轮报告](reports/personal-learning-20261008.md)。下面的17项及“应用库未迁移”是2026-10-07这次独立验证当时的边界；当前应用库本机已另行迁移启用，生产未迁移。

> 2026-10-07：使用本机已安装的 MySQL Community Server 8.0.44，在新的临时数据目录和独立端口验证。未连接项目现有数据库，未使用应用配置/凭证，未调用真实模型、OSS 或向量服务。
> 这是存储与服务边界的集成证据；应用/生产数据库未执行迁移，学习记录默认关闭。真实问题/解释质量、JWT HTTP 联调与部署验收仍独立处理。

## 已验证的行为

`LearningRecordMySqlIntegrationTest` 不启动 Spring Boot；使用真实 Connector/J、MyBatis XML、学习记录服务、大纲实现和切片查询。题目生成与 OSS 边界使用 fixture/mock。

- 直接执行独立 `20261007-learning-record.sql`，验证生成主键、JSON 完整往返、解释在请求展开前不返回。
- 12,000 字符的转义正文形成超过 TEXT 容量的 JSON 快照，完整往返，不丢内容。
- 当前用户与文件归属限制读、列表、写原答、展开、删除及题目插入；最近列表最多 20 条，并以时间和 ID 稳定排序。
- 两个独立连接竞争首次原答，只有一份写入；完全相同的服务重试接受，其他回答不能覆盖。
- 4,000 字符原答保留空格/换行；保存时原子记录解释请求状态，后来请求解释不改写原答事实。
- 删除文件、知识或用户时，对应记录被外键级联删除；他人记录保留。
- 大纲/切片重建保留旧题目、原答与正文快照；未变化大纲保持来源current，实际切片变化读取标为来源变化。
- 缺表、错误 CASCADE、过短回答列或非 JSON 快照列不能报告可用；`CREATE IF NOT EXISTS` 不能被当作修复已有错误表。
- 额外节点外键不能通过结构检查，避免重建大纲时清空记录；原答、作答时展开状态、作答时间三列必须初始为 NULL，不能用错误默认值虚构事实。

首次运行 13 项，2 失败、1 错误：两个真实类型变异暴露 readiness 缺口；fixture 的同名外键删除/重建同条 ALTER 被 MySQL 拒绝，已拆语句。最终复核新增节点外键和三项错误默认值变异，17 项中的四个新增测试先全部失败，修复后 **17 项、0 失败/错误/跳过**。列表排序 fixture 使用相对生成时间，后续复跑不依赖当天固定时刻。

可用性现在核对 16 列的类型、NULL 约束、原答事实的 NULL 默认值、关键长度/文本 utf8mb4、单列自增主键、InnoDB，以及仅有同库 user/file 两个单列 CASCADE 外键。它用于拒绝这些不兼容结构，不自动改变旧表；后续 DDL 变化须同步核对存储契约。

## Windows 重跑入口

仓库根目录执行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1 -DryRun
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1
```

需要本机已有 Windows MySQL 8.0.13+ 的 `mysqld.exe/mysql.exe/mysqladmin.exe`、Java/Maven 和已缓存依赖；错误 TEXT 默认值的测试 fixture 使用表达式默认值，版本边界见 [MySQL 默认值官方说明](https://dev.mysql.com/doc/refman/8.0/en/data-type-defaults.html)。默认安装目录不适用时用 `-MySqlBin` 指向 bin 目录；不会下载或安装服务。不要用现有应用库的 URL 替代该入口。

入口每次创建自己的临时目录、loopback 端口、新库和仅授权该库的用户。`--no-defaults` 不足以排除客户端 login-path 文件，因此入口将 `MYSQL_TEST_LOGIN_FILE` 指向自己的不存在文件，并恢复原环境变量。启动使用 Windows [`--no-monitor`](https://dev.mysql.com/doc/refman/8.0/en/server-options.html#option_mysqld_no-monitor)，核对监听 PID、pid-file 和 `@@datadir` 后才建测试库。

测试只允许 `aikb_learning_it_<12hex>` 库及 loopback 非 3306 端口，另需显式 `aikb.learning.mysql.integration=true`。默认回归仍排除此 `integration` 类，不把外部测试混入日常离线 runner。直接调用测试类会清理 fixture 表，必须使用可丢弃的独立库。

测试结束停止自己的实例，清理前解析并核对唯一临时目录边界，恢复环境；非零 Maven 或未实际执行测试都不能记成功。完整日志保留在本机忽略目录，公开交接只报告选择范围、数量和失败原因，不放凭证或真实作答。

完整入口已独立复跑：17 项、0 失败/错误/跳过，脚本退出 0；临时实例/数据目录已清理，原有 MySQL 服务仍运行。诊断保留在 `target/learning-mysql-verification/<runId>/`，正常运行仅有 `init.err/init.log/maven.log/server.log`；setup/query 输出不保留。脚本的本地 guard 覆盖环境恢复、目录边界、实例身份、退出码与实际执行数量，详见 [测试入口说明](testing-offline.md)。

## 后续接手顺序

1. 核对本页、HANDOFF 顶部和 [学习记录契约](learning-records.md)，使用重跑入口验证自己的环境。
2. 使用 2–3 个小章节核验真实题目、解释与依据，保留失败例子；不把 fixture 题目当模型质量测试。
3. 应用环境仅执行独立迁移，核对实际结构和权限后再启用 `LEARNING_RECORDS_ENABLED=true` 并联调。不要重跑整个 `schema.sql`。
4. 完整公平反馈、提示记录、变式练习和效果评估仍待设计；本轮不证明独立掌握、题目正确率或学习效率提高。
