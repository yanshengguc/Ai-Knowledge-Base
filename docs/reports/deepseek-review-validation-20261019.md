# DeepSeek GitHub 检查报告复核（2026-10-19）

本轮是核验与排期，没有修改业务代码、数据库或生产环境。原报告有有效发现，但其“6个确定缺陷”和部分影响范围、修复办法需要修正；不能直接照报告批量改代码。

## 版本与证据边界

- GitHub API本轮确认`main`为`f1b3c8741ea699a0fd4433e9ec446147cb9cf20c`，提交时间2026-10-05 03:19:29 UTC；本机HEAD相同，但存在大量前序未提交/未跟踪实现。
- GitHub不包含10月7日以后的本机学习功能、迁移留痕及T-UI-05/06/07修复。生产、本机、GitHub三者不能互相代替。
- 切片、检索、文件/知识服务、索引服务及下面提及的两组测试，本机相关源码与HEAD没有差异；本机聊天store有取消机制改动，但SSE解析缺陷仍在。
- 已执行：原Java切片类直接编译运行、只改索引位置的临时对照实验、Spring 6.1.13真实SSE builder、GitHub及本机两版真实Pinia store的受控fetch实验、两组现有Java测试。所有实验材料保存在本机私有临时目录，不进入仓库；对照实现没有合入项目。
- 未执行：生产探测、真实数据库EXPLAIN、真实云服务或业务模型调用、完整项目回归、真实供应商故障/时延评测。

## 六项主发现逐条结论

| 原报告项目 | 复核结论 | 应采取的措施 |
| --- | --- | --- |
| 重复句`indexOf` | **已实测确认**，影响当前GitHub及本机。原报告称块数不变、不会越界不成立 | 同时规定重叠范围、长度预算及超长句边界，再补行为测试；不是仅替换一行后完结 |
| 检索缓存失效缺失 | **代码确认**：笔记新增、文件删除、知识删除未失效检索缓存；相同归一化问题可能继续读旧快照 | 按真正改变检索来源的操作补失效，测试新建后同题可查、删除后旧正文不可查；并发旧请求回填与Redis失效失败另需明确策略 |
| `knowledge_file.user_id`缺索引 | **DDL确认**，性能结论未验证；没有连接真实库确认实际索引 | 独立迁移前查实际索引与数据量，用EXPLAIN和耗时评估；不能承诺加此索引就改变FULLTEXT访问路径 |
| 文档部分索引失败 | **代码确认，但原报告描述不准确**：`IndexingServiceImpl`会吞掉批次/逐条失败，计数或回读不足只告警；调用方可能继续标SUCCESS，不一定FAILED | 优先设计可观察的索引结果/状态与重试。保留MySQL切片可支持BM25降级，不宜因向量失败一律删切片；MySQL事务无法回滚外部向量写入 |
| 删除知识后孤儿向量 | **代码确认存在无可靠清理记录的路径**；“永久无法追溯”过强，日志/备份仍可能定位fileId | 删除前保留可重试的清理任务/墓碑，明确向量清理结果。当前删除方法既会静默返回也会吞异常，只调整调用顺序不能提供可靠保证 |
| SSE多行data | **已实测确认，并发现空白损坏**，GitHub和本机均存在 | 优先修复多行拼接与空白保留，并守护取消、refs/tool/error、分包场景。EOF残片是否消费应遵守协议，不能强行当完整事件追加 |

缓存命中仍会调用`fillFileNames()`补元数据，原报告“根本不查库”不精确；关键问题是没有重新召回或剔除已删除正文。`addKnowledge/updateKnowledge`仅修改知识条目表，未直接改动RAG切片；不能仅凭缺少invalidate就给所有写接口同样定性。

普通用户向量检索还会先从MySQL取得本人fileId范围；孤儿向量残留不等于必然对普通用户继续可见。删除后的缓存正文残留则是独立的问题。

## 本轮实际复现

### 切片：实际Java运行，而非Python复刻

直接编译[StructureAwareSplitter](../../src/main/java/com/yansheng/aiknowledgebase/service/splitter/StructureAwareSplitter.java)，不改项目源文件：

| 输入/参数 | 当前源码 | 仅替换indexOf的临时对照 |
| --- | --- | --- |
| 5句相同的20字符句子，chunkSize=50、overlap=20 | 3块，长度40/40/20 | 4块，长度40/40/40/40 |
| 5句不同的20字符句子，chunkSize=50、overlap=40 | 长度40/60/60/60 | 仍为40/60/60/60 |

结论：修复重叠后后续缓冲区长度也会变，块数当然可能变化；现有实现还存在carried加当前句超过预算的问题，临时索引替换没有解决它。标题前缀预算和长句硬切相邻边界仍应进入后续设计/测试，不能由这两例推出全部输入性质。

### SSE：Spring builder到真实Pinia store

实际Spring 6.1.13的`SseEmitter.event().name("token").data("line1\nline2")`构造出多行`data:`。将它接入GitHub版与本机版store，结果相同：

| 输入 | 应保留内容 | 实际结果 |
| --- | --- | --- |
| 多行token | `line1\nline2` | `line1` |
| 依次收到`Hello `和`world` | `Hello world` | `Helloworld` |

执行的是实际store，仅替换HTTP、auth及非流式API边界，沿用项目现有Pinia测试方式；不是复制一份SSE解析器来证明自己。四项输入均复现缺陷，实验进程正常退出0；这不表示被测功能通过。

[Spring对应版本源码](https://github.com/spring-projects/spring-framework/blob/v6.1.13/spring-webmvc/src/main/java/org/springframework/web/servlet/mvc/method/annotation/SseEmitter.java)会给字符串换行补`data:`；[WHATWG SSE规范](https://html.spec.whatwg.org/multipage/server-sent-events.html#event-stream-interpretation)要求合并data行，仅移除字段冒号后至多一个空格，并明确丢弃EOF处未结束的事件。不能使用整体`trim()`，也不能把未终止残片无条件追加成答案。

## 报告的测试覆盖结论有漏查

报告只数`RetrievalServiceImplTest`，遗漏了同仓库的独立测试文件：

- [RetrievalServiceTreeBoostTest](../../src/test/java/com/yansheng/aiknowledgebase/RetrievalServiceTreeBoostTest.java)：7项，包含启用树提权、无命中、无用户及outline异常降级等。
- [VectorRetrievalDegradationTest](../../src/test/java/com/yansheng/aiknowledgebase/VectorRetrievalDegradationTest.java)：6项，包含向量异常后BM25召回与双路空结果等；初始化测试使用无效配置，并非真实供应商故障演练。

本轮实际运行：

```powershell
python -B -X utf8 scripts/test-offline.py --test RetrievalServiceTreeBoostTest,VectorRetrievalDegradationTest --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd
```

已核对本次Surefire结果：13项，0失败/错误/跳过，退出0。故“树功能全程未开”“向量故障降级完全未测”不成立；缓存异常等剩余分支是否缺覆盖要逐个核查，不能据此认定全部已有覆盖。

## 安全部分的取舍

- Redis `INCR/EXPIRE`分开：**代码确认**可能留下无TTL计数。限流当前故障策略实际是fail-open，原报告称fail-closed不准确；恢复后旧计数仍可能造成持续拒绝，原子操作仍值得修。
- 用户名不同写法的Redis失败计数分离：**代码确认**。能否映射同一个数据库账号取决于真实库collation/比较语义；schema默认大小写不敏感，但不能代替线上表验证。账号锁定DoS是需要结合IP/风险策略处理的取舍，不能简单取消所有账号防刷。
- BCrypt不存在用户时短路：**代码确认**存在工作量差异，实际网络时延和可利用性未测；dummy hash可列后续加固。
- 注册IP：`UserController.clientIp()`直接取XFF首项，仓库Nginx配置使用追加方式；**存在信任边界风险**，需核查真实代理/直连暴露及注册开关，不能写成已经验证生产可绕过。
- `SecurityConfig`不是Spring Security配置，不代表没有认证；认证实现是`@Component`注册的[JwtAuthenticationFilter](../../src/main/java/com/yansheng/aiknowledgebase/config/JwtAuthenticationFilter.java)。本轮未启动完整容器重验其注册与路由，不能把静态检查写成运行证据。
- `getUserByPassword`目前只找到Mapper声明/XML定义，未找到调用方；属于应清理的遗留接口，不能据此宣布现有登录可通过已知密码横向认证。
- `time_now`未认证是公开时间工具的策略边界，不能由这一例推出业务数据门禁已失效；新增敏感工具的统一鉴权仍可单独评估。

## 建议顺序与验收

1. **先修SSE**：多行、空白、分包及控制事件精确还原；普通/Agent流式取消回归通过。
2. **再修切片**：重复句位置与重叠预算一起处理，验证块长度、原文顺序、适当重叠与长句边界；不批量重嵌入现有资料。
3. **再修来源变化后的检索可见性**：新笔记同题查询可查，删除后缓存正文不再返回；并发回填、降级与用户隔离有可观察证据。
4. **单独设计索引状态与清理重试**：故障可复现、状态准确、保留BM25可用数据、记录可追溯；不引入包住外部调用的长事务。
5. **限流/登录加固、索引性能、评估集**分别按真实风险/数据推进。60条样本、0.95阈值是建议值，不是已有事实或通用合格线；先收紧标注、补负样本，再根据稳定基线定门槛。

前几轮通过的是学习页面行为验收；这些检索和流式基础问题没有因此被排除。本报告属于复核结论与待修范围，不能标为已经修复。
