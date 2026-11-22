# 本人资料学习增量：实现、证据与接手（2026-10-08）

用户授权使用技能继续优化、先在本机可用。本轮使用 `scrum-dev` 的任务卡、有限整改、独立只读复核，以及调试、TDD和完成前验证流程。主控唯一写入者，复用已有 `/root/learning_runtime_audit` 审查代码。保留工作区前置改动，没有commit/push、生产迁移或发布。

## 本人现在可以做什么

打开 <http://127.0.0.1:5173/knowledge/2150>，使用自己的本机账号；条目“本人资料学习 · RAG”中打开 `03-RAG主线-混合检索.md` 的「查看大纲」，选择「问答时:混合检索」→「最近20次」→记录#9。浏览器已留在同一题的空回答框。

这道题真实生成且整页刷新后可找回。首次原答仍为空，解释未展开；本人独立作答、保存后对照解释/来源仍待本人完成，agent没有代答。这不是学习效果、题目全部正确或掌握率的证明。

## 改动及原因

1. **原文安全重建。** 原实现先删除再插入，写入失败可能丢导航；重复重建也替换节点ID，使未变化资料的练习误报来源变化。现在先完成原文读取与解析，再通过 `TransactionTemplate` 同事务写节点、父子关系和切片关联，同bean的 `rebuild → indexFile` 也生效。OSS读取不占导航写事务。
2. **未变化时保留节点。** 比较文件/顺序/级别/标题/路径/偏移/父子关系以及节点、切片、切片顺序三元关联；全部相同时不删插，来源状态保持current。缺关联仍会修复，不能只比较标题。
3. **明确不支持的原文。** 作者校验先于OSS读取。缺原文、无标题或原文读取失败，公开重建入口拒绝而不清旧导航。旧在线笔记没有原稿存储，预览拼切片含裁剪、重复标题和overlap，不能称无损重建；当前提示用原稿另存上传。内部入库 `indexFile` 对无标题仍保留原有零节点语义。
4. **本机Redis保活。** 实际Windows `wsl.exe` 调度保留引号：全参数引号会把标志当Linux命令，发行版值引号会被当名字的一部分。启动入口给WSL单独构造白名单发行版的无引号参数，Java/Node参数处理保持原逻辑。发行版含空格等不支持名称给出手动Redis指引。

代码入口：[大纲服务](../../src/main/java/com/yansheng/aiknowledgebase/service/impl/OutlineIndexServiceImpl.java)、[行为单测](../../src/test/java/com/yansheng/aiknowledgebase/OutlineRebuildSafetyTest.java)、[真实MySQL测试](../../src/test/java/com/yansheng/aiknowledgebase/LearningRecordMySqlIntegrationTest.java)、[本机启动](../../scripts/start-learning-local.ps1)。独立审查实际Outline diff，未发现阻断问题；WSL变更由主控代码审阅、专项测试和真实进程验收覆盖，未记为独立代码复核。

## 真实本人资料验收

- 生产仅登录与读取本人文件及原文，未重建或修改业务数据。65份本人Markdown都有保存的原文件；没有将“空大纲”推定为同一个根因。
- 仅一份原稿通过普通本机API新建条目2150、文件505；没有复制用户、角色或主键。原有4份PDF/DOCX保留。
- 原稿UTF-8为3401字节，本机预览SHA-256与读取的原稿相同。原稿及完整哈希只保存在Git忽略的本机证据目录，没有将正文、JWT、口令或OSS地址写进公开报告。
- 6个标题都有真实切片关联；前两次重建逐项比较节点ID、父ID、顺序和来源数量，均稳定。选中节点121，真实生成记录#9，仅一次出题，依据为同文件两条切片。
- 生成后第三次重建，记录仍为 `sourceState=current`、`answer=null`、`referenceRevealed=false`。真实浏览器整页刷新后重新展开章节与历史，找回同一题及空原答，解释未展示。截图已存入本机证据目录。
- 最后服务检查：后端 `127.0.0.1:56382` 健康UP，前端5173返回200，WSL keeper仍存续。一次启动复查曾因Java Redis重连未就绪而失败，随后健康恢复，再次运行启动入口成功复用原后端/前端；没有关闭未知进程。

## 验证与失败记录

| 验证 | 实际结果 | 证据边界 |
| --- | --- | --- |
| 新大纲行为RED | 6项/3失败 | 观察到未变重建删插、无标题清空、缺原文提示不符 |
| 相关专项 | 20项/0失败/0错误/0跳过 | `mvn -o -Dtest=OutlineRebuildSafetyTest,OutlineIndexServiceTest,DocumentNoteOutlineTest test` |
| 隔离真实MySQL | 18项/0失败/0错误/0跳过，退出0 | `powershell -NoProfile -File scripts/verify-learning-mysql.ps1`；仅独立临时实例，已清理 |
| 默认离线Java | 349项/0失败/0错误/0跳过，退出0 | `mvn -o test`，不是供应商集成验收 |
| 后端构建 | 退出0 | `mvn -o package -DskipTests`，已加载本机jar |
| 启动入口Python | 15项通过，退出0 | `python -m unittest scripts.tests.test_learning_local_runner -v` |
| 本人真实HTTP及浏览器 | 单份导入/重建/出题/刷新通过 | 用户答案未代写，真实模型仅一次；无mock API |

MySQL测试先观察18项中1项因旧节点ID被替换而失败。实现后另一个fixture失败来自原生JDBC修改切片而MyBatis会话仍缓存旧切片；旧删除行为恰好掩盖此问题。已在直接JDBC变更后明确清会话缓存，保留“资料真实变化时提示变化”的断言，最终18项通过。新增故障注入使用真实Spring事务管理器与 `SqlSessionTemplate`，在关联写入阶段抛异常，新的连接确认旧节点ID/标题/关联、原答与快照仍存在；不是手动SqlSession回滚冒充服务事务。

WSL修复另观察到真实退出127、带引号发行版不存在；新增参数测试先失败，再实现并跑15项通过。本人资料检查的一次断言曾失败，记录在私有manifest，后续实际HTTP及浏览器确认成功；没有凭该断言假设根因或重发模型请求。

本轮未改前端源码，未重复前端build。之前343/327项和MySQL17项是对应日期的历史数量，不能混称本轮结果。默认全量测试已有POM/编译告警未扩大整改。

本机证据目录：`target/local-learning/personal-20261008/`（原稿、manifest、离线测试/构建日志、`ready-to-answer.jpg`）；MySQL日志：`target/learning-mysql-verification/4c4e329ee7254b6aa12837f9fb886f79/`。均被Git忽略，不公开整份运行日志。重跑模型/上传前先读manifest查既有成果，避免重复付费与数据。

## 后续模型先做哪一步

1. **等本人实际回答这一题，再围绕具体问题改。** 不新出题覆盖记录#9，不改写首次原答；收集题目范围、来源定位和使用负担问题。软件已验证保存原答功能，不能因此编造本人已回答。
2. **新增独立的再次练习。** 明确“第一次回答/再次回答/解释已请求”各自事实，优先隔日回看与独立复述；先写任务卡及验收，不直接计算掌握率或自动评分。
3. **旧笔记和PDF/DOCX另开边界清楚的任务。** 先设计原稿持久化及版本、解析章节与切片可追溯关系，再提供入口；保有原文Markdown安全重建完成不等于其他格式完成。

本机模式仍禁用DashVector/长期记忆及MCP，问答依赖BM25降级；上传与出题依赖OSS、Embedding及配置模型，并非完全离线。没有多实例并发重建串行保证，没有完整用户学习效果验证。B-131/OPT-02向量迁移仍是独立时间敏感待办；这轮没有完成生产发布或集群迁移。

接手先读 [任务卡](../plans/20261008-personal-learning.md)、[本机入口](../local-learning-start.md)、[产品待办](../backlog.md)，再核对代码和当前运行状态；不要固定历史测试数量、批量删用户资料或重新执行整份schema。
