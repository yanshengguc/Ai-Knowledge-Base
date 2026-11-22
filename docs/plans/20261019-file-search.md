# SEARCH-01：同文件召回保留最近切片

状态：[x] 本机完成，独立复核与最终已审阅Java回归通过；未调用真实检索服务。

## 已验证事实与边界

`file_search`直接经过VectorSearch/VectorStore返回原始DashVector分数，没有经过BM25/RRF/Rerank；`FileSearchServiceImpl.execute`去重时却取数值更大者。现有RetrievalService同一数据源明确按距离越小越相关处理。10月11日迁移记录确认新集合cosine，但本轮没有探测生产当前配置。阿里云[距离说明](https://help.aliyun.com/en/document_detail/2584947.html)定义cosine距离为1减余弦相似度，越小越相关；[高级参数](https://help.aliyun.com/zh/document_detail/2838122.html)明确cosine/euclidean按score<=radius，内积相反。因此本次修复限定当前cosine距离契约，不宣称适配任意metric。

调查任务`SEARCH-VERIFY-01`，revision1/run=`filesearch-audit-20261019`，dispatch=`filesearch-investigate-01`，句柄`/root/splitter_investigate_review`。R1委派源码链路核查，R2主控对照具体函数、迁移记录与官方文档并落盘；无业务修改/测试。证据私有`C:\Users\yansheng\.codex\tmp\splitter-fix-20261019\filesearch-investigation.md`。

## SEARCH-01预先编号工作项与契约

1. F1主控：确定边界、保存当前服务/离线脚本原样快照。
2. F2委派：最小去重方向修改、新增纯内存单测及离线白名单，功能说明写本页结果节；先真实RED后GREEN。
3. F3委派：非实施者检查实际代码、分数来源与测试/白名单隔离。
4. F4主控：最终已审阅Java全组、实际报告计数、共享交接/委派日志。

验收：同文件0.8/0.2按任意输入顺序均仅返回0.2及其near正文；包含另一文件且保留首次出现的文件顺序；同分保留首次命中。只改`>`到`<`及准确注释，不增加结果全局排序，不改用户隔离、供应商适配、空值策略或RAG。新增`FileSearchRankingTest`用Mockito/手动注入受控向量结果和真实ObjectMapper，断言JSON实际score/snippet/fileId；不能启动Spring或调用外部服务。保留原`@Tag("e2e") FileSearchServiceImplTest`不动，将新的纯单测加入`scripts/test-offline.py`白名单，仅此一项新增，不绕过现有隔离。

允许写：`FileSearchServiceImpl.java`、新`FileSearchRankingTest.java`、`scripts/test-offline.py`、本页结果节。私有日志在`C:\Users\yansheng\.codex\tmp\filesearch-fix-20261019`。目标命令`python -B -X utf8 scripts/test-offline.py --test FileSearchRankingTest --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd`，主控最后去掉`--test`跑全组。最多首次实施+一次纠正；不commit/push/部署/真实模型或数据库操作。

## 结果

本机实现与受控单测完成；不能把只读静态核验或模拟返回写成真实服务检索实验。

实施结果（SEARCH-01，revision1/run_id `filesearch-fix-20261019`，dispatch `filesearch-implement-01/attempt1`）：按cosine距离契约，同文件去重从保留最大分改为保留最小分，并注释距离分数越小越相关。新增纯内存 `FileSearchRankingTest`，用Mockito控制VectorSearch结果、真实ObjectMapper解析实际JSON，并在每个测试后清理UserContext；覆盖远切片先到、远切片后到、同分保留首个正文，以及另一文件保留和首次文件顺序。仅将该类新增到离线白名单；原E2E `FileSearchServiceImplTest`未由本次实施改动（基线时已显示为dirty）。

RED：目标离线测试实际执行3项，2项按预期断言score期望0.2而实得0.8失败，0 errors；同分用例通过。GREEN：同一目标命令3项通过，0 failures/errors/skips，BUILD SUCCESS。Maven有既存Lombok重复声明及Java动态agent警告。未运行全组、Spring、数据库或真实检索服务，未commit/push。

最终验收由主控补充：非实施者`/root/splitter_investigate_review`，dispatch=`filesearch-review-01`，核对实际diff/测试/离线白名单，无范围内阻断；私有`review.md`保留当前服务metric未探测及既有E2E文件未留独立快照的限制。主控完整运行上述命令去掉`--test`：退出0，逐白名单读取Surefire实际57类/428项，失败/错误/跳过均0。`final-java.log`和源码SHA256/计数`receipt.json`位于私有目录。范围diff空白检查退出0；无前端变更，不重复前端build。

实际F1/F4主控完成，F2实施句柄`/root/filesearch_implement`首次执行完成，F3独立委派；共2次委派，无纠正。没有线上发布或旧数据重建，配置改为其他metric时须另行明确分数方向，不能将这项修复泛化为任意供应商适配。
