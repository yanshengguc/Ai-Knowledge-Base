# LEARN-03A 到期复习（2026-10-08）

## T-主线：24小时后重新回忆 [x]

用户最新要求“做主线”，沿用本机完整使用目标。工作区 `C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`，保留现有未提交改动；无截止时间，无commit/push/生产发布。主控写后端并整合；轻量模型在target隔离前端快照实施；独立复核只读。默认同一问题最多两轮有依据整改。

- 用户结果：侧栏“到期复习”汇总本人全部资料中已答且满24小时的题目；先回忆再按需看旧答案/解释，保存新答后退出到期队列。
- 固定规则：以数据库CURRENT_TIMESTAMP及DATETIME为时间口径；最后回答时间取首次回答与所有再次回答的最大值，+24小时到期；按最早到期、记录ID升序最多20题。不是先取最近20条再筛选。未答题不进入，重复保存相同UUID不延后。
- 不新增表/迁移、模型调用、自动评分、掌握度或通知。采用规则入口，不声称24小时适合所有人或证明学习效果。
- 后端：LearningRecordMapper新增selectDueReviews(userId)，VO仅recordId/knowledgeId/fileId/fileName/title/question/lastAnsweredAt/dueAt；GET /api/learning/review返回Result<数组>。必须同时本人记录及当前知识作者。使用现有attempts/status检查原记录+子表兼容，缺结构拒绝复习列表，首次记录仍可用。复答沿用已有UUID API。
- 前端允许写：api/learning.ts、router/index.ts、layouts/Layout.vue、locales/zh.ts/en.ts、features/learning/LearningAnswerAttempts.vue，以及新views/learning/Review.vue。其他现有文件不改。
- 前端输入契约：LearningReviewItem上面8字段，时间字符串为服务器数据库时间（无UTC偏移），只替换T为空格显示，不客户端重新计算到期；listDueLearningReviews()调GET /learning/review。菜单桌面/移动端均有，路由/review保留登录守卫。
- 打开题目：调用现有getLearningRecord(recordId)，确认ID及answer!==null；默认隐藏原答、旧attempt列表、来源正文、解释（包括服务端已揭晓的解释）。题干和sourceState变化提示可显示。按钮“查看旧答案”“查看本题解释”主动展开，说明解释请求历史不能被重置，不能称本次独立作答。展开解释后可再打开折叠的出题时来源正文核对，不假设AI解释正确。
- 复用LearningAnswerAttempts：新增可选hideHistory默认false，仅控制历史列表显示；emit saved(confirmedAttempt)在POST确认或fetchAttempts匹配pending同UUID+原文回收时触发，旧调用方兼容。确认后刷新队列，保留当前题便于主动对照；文案“已保存；复习按最后回答满24小时计算”。旧UUID重试不一定退出到期队列，不本地强制删除。草稿恢复、UUID冻结和迟到/切换账号保护保持。
- 页面异步：列表、打开、解释各自请求序号及token/unmount guard，切换账号清空旧记录/解释/旧答状态；刷新列表不得丢当前草稿；打开另一题先清显示/局部开关，迟到响应不能覆盖。请求失败保留错误及重试入口。缺结构、真实空列表、加载错误分别显示。
- 验收：先记录缺入口/缺查询基线；真实隔离MySQL验证全量中旧题到期、24小时边界、最新子答延期/幂等不延期、跨用户与当前作者、20条顺序上限。服务就绪与匿名检查；默认Java回归、前端build、package；本机临时样例完成隐藏→回忆→保存→队列消失→刷新及主动对照，不写本人#9，不调用外部模型。临时样例清理与日志放target/local-learning/review-center-20261008。

## 执行记录

最初tab白屏/计数0来自原服务未运行，不能当有效UI RED；按源码确认缺路由/查询。后端新测试先缺类型编译失败，空查询骨架的真实MySQL30项2失败/1错误，完成SQL后30/0/0/0；默认Java365/0/0/0、Python14、package与最终前端build均通过。隔离MySQL最终诊断目录e97ff6cf53ad43adbff558780981493d，实例已清理。

实施句柄light_history_filter（gpt-6-luna，已结束）、独立复核learning_runtime_audit（已结束）。根前端6项基线哈希一致才集成7文件。整改1/2修空队列卸载最后题、解释切题loading与token检查；规格另订正pending回收事件/旧UUID中性提示。后续主控加解释后的折叠来源、空队列详情全宽与进入时的时间标签，独立补审无阻断项；视觉检查修Element内层span挤叠后build退出0。

本机后端48380/前端62360/WSL55484，前端5174避开另一Vue项目5173。启动打印ready并落盘state，但工具会话40248仍保留未回收输出通道；不把该句柄当已结束。原前端63156在验收途中退出（原因未确定），恢复后重新完整验收。临时知识2152/文件507/记录11（以fixture清理manifest实际ID为准），模拟日期推动到期，3次复习保存，不调用模型。API/UI13条检查通过，历史原答不覆盖/UUID重试/已揭晓解释默认隐藏/来源/最后题保留/刷新队列空通过；样例及口令已清理。私有helper首次导入旧脚本触发其CLI调度，在写入前拒绝；改成只加载定义后继续，整改1/2。本人#9仍为空/未展开。

完整结果与未跑项见learning-review.md；已更新HANDOFF/backlog/sprint/方向/使用/协作文档。无commit/push/生产发布/自动任务，本轮没有新表迁移或外部模型调用；技能保持已有版本。

收尾：本人yuan在5174普通UI登录成功，复习页真实空态正常（本人#9仍未答）；tab2标为交付，旧5173错误页未关闭。最终健康UP/前端200、三个已登记进程存续、fixture清理状态与无口令确认、git diff --check退出0。最后CSS仅修按钮内层垂直排版/选中背景，不改变13条行为；最终build退出0，来源对照截图compare-final.jpg及本人入口personal-entry.jpg有效。
