# 默认回归与已审阅的离线测试

> 2026-10-08固定要点增量：新增LearningCriteriaServiceTest已审阅加入离线清单，真实命令51类/375项、0失败/错误/跳过；独立MySQL34项、Python全68项、前端build/package通过，细节见 [本轮证据](learning-criteria.md)。这些不包含真实模型质量，后者另有有限公开样例报告；下方为历史结果。

> 最新取消机制续作：默认46类/343项，新增AgentCancellationTest、ChatCancellationTest、ChatRunControllerTest、ChatRunRegistryTest已审阅并加入清单。真实Pinia+受控fetch6场景见frontend/scripts/test-chat-cancellation.mjs；服务端JWT/standalone MVC的断连和取消订阅验证不调用真实供应商。详见 [打断验收边界](agent-interruption.md)。下方保留此前阶段数量。

> 2026-10-07：补齐原先 13 个未分类的 Boot 测试；普通回归排除 `integration,e2e,maintenance`。确切测试结果见 HANDOFF 当前摘要。

## 日常修改使用哪个入口

仓库根目录运行：

```powershell
python -B -X utf8 scripts/test-offline.py --list
python -B -X utf8 scripts/test-offline.py --dry-run
python -B -X utf8 scripts/test-offline.py
```

可缩小到已审阅的类，例如：

```powershell
python -B -X utf8 scripts/test-offline.py --test LearningSelfCheckServiceTest,LearningSelfCheckControllerTest
```

这个 runner 使用显式审阅清单，不读取应用凭证，不自动发现并执行新类，也不接受任意 Maven 参数。未知类、重复/空选择、缺失或已变成 Boot/外部分类的清单项会在启动 Maven 前失败。`--list/--dry-run` 不启动 Maven；必要时用 `--maven` 指定本机安装路径。

`-o` 只让 Maven 不下载依赖，不能阻止测试代码访问网络。清单也不是网络沙箱：以后修改类内部调用或新增测试时仍须审阅实际依赖，确认不会调用真实数据库、模型、向量或 Redis 服务后再加入。

## 分类与维护操作

| 分类 | 默认回归 | 边界 |
|---|---|---|
| 已审阅普通单测/standalone MVC | 执行 | 明确 mock 外部边界，实际算法/输入处理/协议逻辑保留真实实现 |
| `integration` | 排除 | 需要真实应用环境/数据库/Redis等；不能推断免费或无云端初始化 |
| `e2e` | 排除 | 可能调用真实模型、向量服务并产生费用/外部读写，须按该轮范围执行 |
| `maintenance` | 排除 | 运维数据操作，不能混入普通测试或发布回归 |

`PasswordMigrationTest` 是扫描、更新所连接数据库全部历史明文密码的一次性操作。它额外要求 `aikb.allow-password-maintenance=true`，即使错误清空排除项也不会默认执行。通用 runner 不开放这个开关；不能为了让测试绿而直接执行维护操作。

本轮分类：8 类 integration、4 类 e2e、1 类 maintenance。分类的是原先未标记的 13 类，已有外部测试保留原标签。

## 其他脚本与判读

- `mvn -o test` 沿用 POM 的默认分类排除。当前已审阅的默认套件可以运行；新增未分类测试仍可能扩大调用范围，严格边界优先用 runner。
- `scripts/test.sh` 启用 pipefail；Maven 失败即脚本失败，不被 grep/tail 掩盖。
- `scripts/test-e2e.sh` 按 e2e 标签选取，排除 integration/maintenance；不因名称中有 test 就认为适合日常执行。
- `scripts/regression.ps1 -Fast` 排除外部分类；不带 Fast 的现有入口包含 e2e，可能产生真实调用。

退出码是必要证据。fake Maven 即使打印 BUILD SUCCESS，只要退出非零，runner 和 Bash 脚本仍须失败。退出零也要核对 Surefire 实际数量、失败/错误/跳过和选择范围，不能把未执行的测试称为通过。

Python 专项（迁移与 runner）可运行 `python -B -X utf8 -m unittest discover -s scripts/tests -v`，使用本地 fake 响应/进程，不访问真实服务。完整回归、真实模型质量与数据库级联验收分别报告。

## 学习记录的独立 MySQL 验证

这项验证另有入口，不加入普通离线 runner，也不执行整组 integration：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1 -DryRun
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1
```

需要已有 Windows MySQL 8.0.13+ 二进制、Java/Maven 和缓存依赖。入口只选择 `LearningRecordMySqlIntegrationTest`，不启动 Spring Boot；创建新的临时实例、随机 loopback 端口、新库与专用账号，核对进程、端口和数据目录后才执行独立 DDL。结束后恢复环境并删除自己的实例/目录，不读取应用配置或连接项目现有数据库。边界和接手步骤见 [真实存储验证说明](learning-mysql-verification.md)。

Windows PowerShell 5 的初始化退出码、客户端警告及 `mvn` 多 Source 解析已有专项回归。Python guard 使用 fake 原生程序/本地 socket，仍不连接 MySQL；完整入口另外运行真实 MySQL。诊断只保留在忽略目录 `target/learning-mysql-verification/<runId>/`，不能将原始日志直接加入公开文档。

2026-10-07 独立MySQL阶段证据（保留该阶段数量）：真实完整入口独立复跑 **17 项、0 失败/错误/跳过，退出码 0**；原有 MySQL 服务仍运行，创建的临时进程和数据目录已清理。修改后的默认 `mvn -o test` **324 项、0 失败/错误/跳过**。Python 专项 **53/53 通过**（迁移 26、离线入口 14、MySQL 入口 guard 13）；三类证据分别报告，不能把临时库通过称为应用/生产已迁移或真实模型质量通过。


## 本机学习闭环阶段的新增证据（2026-10-07）

当前默认 Java 回归42类/327项、0失败/错误/跳过；新增DocumentNoteOutlineTest已审阅并加入离线清单。Python专项66项全绿（迁移26、离线runner14、独立MySQLrunner13、本机启动runner13），live浏览器runner护栏9项。启动护栏用fake进程/响应及自己的本机临时listener，不启动真实应用。

本机启动脚本另已真实启动并重复运行验证PID复用，健康UP、前端HTTP200、真实登录后记录status enabled/available。真实应用DB/模型/JWT HTTP/UI验收与隔离MySQL验证分别报告，见 [本机说明](local-learning-start.md)。生产未迁移发布，不把默认离线回归称为全外部回归。
