# 长教材大纲行扫描

2026-11-13 在当前未提交工作区复现，2026-11-15 完成独立复核与本机验收。

## 复现

实际基线 730 个文件。原 `MarkdownOutlineParser.findLineBreak` 每行同时调用两次 `indexOf` 分别搜索 `\n` 与 `\r`，在纯 LF 或纯 CR 长教材上，未出现的分隔符会在每行重复扫描至文件末尾。独立原像探针在 6,000、12,000、24,000 行合成教材上复现：24,000 行的本机三次中位数分别为纯 LF 277.743 ms、纯 CR 365.184 ms、CRLF 4.264 ms，九组标题总数与末节点起点正确。报告保存在 `work/bug-sweep-20261113-34-audit/probe`。

## 行为与范围

仅修改 `src/main/java/com/yansheng/aiknowledgebase/service/splitter/MarkdownOutlineParser.java` 的 `findLineBreak`，从当前行起点单向扫描 UTF-16 code units，遇到 `\r` 或 `\n` 立即返回下标，将换行查找限制在当前行，整个输入向前扫描一次。

CR、LF、CRLF、无末尾换行、混合换行、原始 UTF-16 源码偏移（含 emoji）、标题层级与反引号/波浪线围栏屏蔽行为全部保持兼容。修改在教材下次正常解析时生效，本轮未重新解析现有资料或操作数据库。

## 验收

使用同一基准和合成输入在独立临时 JVM 比较改进前后，不添加依赖机器时间的脆弱 JUnit 断言：
- 24,000 行合成教材三次中位数：纯 LF 由 277.743 ms 降至 10.009 ms，纯 CR 由 365.184 ms 降至 6.145 ms，CRLF 为 7.418 ms；九组标题总数与末节点起点完全一致。
- 独立 `ReviewHarness` 对比 70 组边界用例（涵盖 CR/LF/CRLF/混合换行/空行/emoji/围栏/无尾换行）的全部节点元组，原像与候选输出 SHA-256 完全一致（`448360ce20c46d3317c92e8c74c6cd44ec8322be827f2871d0e4f170520d2eab`）。
- 主控离线回归：运行器保护、四个大纲聚焦测试类 29 项、完整离线白名单 67 类 608 项全部通过，失败、错误、跳过均为 0。

本轮工作目录 `work/bug-sweep-20261113-34-dev` 内的 `implementation/report.md`、`review-evidence/`、`independent-review.md`、`source-replay.json` 和 `final/verification.json` 分别保存基准、复核和总验收证据。
