# LEARN-01C 固定核对要点（2026-10-08）[x]

用户继续学习主线；本轮交付反馈前置增量：新题在同一次出题中固定1—3条核对要点及确切原文。旧题不补造评价要求，不自动判分。沿用scrum-dev/TDD，主控后端及集成、轻量模型隔离前端，独立只读复核关键行为。保留已有脏工作区，无commit/push/生产发布/自动任务；问题默认两轮整改，无用户截止。

- 资料/题目来源：保留LearningSelfCheckService.generate旧双字段无状态契约；新增generateWithCriteria(nodeId)，单一目标、问题1000/解释4000、要点1—3条；模型只返回point≤300/material资料编号(1起)/quote≤800，服务器映射真实chunkId并验证quote是同一来源正文确切子串，不接收模型ID/URL。拒绝未知/额外/重复字段、空要点、越界编号、假引用及重复要点；这里只验证结构与引用，语义需人工验收。
- 数据：独立learning_question_criteria(record_id BIGINT PK FK→learning_record CASCADE, criteria JSON NOT NULL)，不ALTER原表。启用learning.criteria.enabled（默认false、本机显式true）后create在付费生成前检查结构，调用同次含criteria生成；父记录与要点短事务一起提交，失败都回滚，外部调用不在事务内。原来源/不可改原答/UUID子答契约不变。
- 旧题与读接口：LearningRecordVO新增criteriaState和criteria；状态hidden/available/legacy/unavailable。旧promptVersion题为legacy，不能补造；新criteria版本缺/损坏子记录或结构/功能不可用为unavailable，原题/回答仍可读。完整要点但解释未请求时hidden且criteria=[]，主动reveal后available返回列表。引用对出题时来源快照重新校验，旧题不根据用户回答重生成。
- 前端输入契约：LearningCriterion {point:string,chunkId:number,quote:string}；LearningRecord.criteriaState可选四态，criteria可选数组，兼容旧接口；只在主动显示解释时挂新的LearningCriteria组件，显示要点/来源片段和“检查遗漏，可接受等价表述；AI要点需原文核对”，旧题给简短无固定要点提示。不显示分数/勾选掌握，不修改答案/解释状态，不调用额外模型。
- 允许前端写：api/learning.ts、features/learning/LearningRecordPractice.vue、views/learning/Review.vue、locales/zh.ts/en.ts、新features/learning/LearningCriteria.vue；隔离副本写，主控核对基线hash后集成。禁止根构建/DB/凭据/服务，由主控统一。
- 验证：生成器行为RED→GREEN；真实MySQL父子一起提交/失败回滚/归属/级联/旧记录/隐藏/坏引用及schema；离线回归、build/package、本机独立新增表；人工公开fixture最多3次真实含要点生成（每次失败最多1次复查，共≤6），不替本人#9答题；临时样例验收默认隐藏、主动显示、刷新不重生成、旧题提示并清理。
- 后续门槛：至少20个有人工预期的对照案例（正确/部分/等价/越界/资料不足/来源指令/异议），后续AI反馈先逐题验证，不把JSON结构通过称公平反馈可靠。本轮展示核对依据，不实现自动反馈/评分或收集用户自评。

## 完成范围与证据

展示与存储已完成，完整公平反馈仍待。learning_runtime_audit先复核规格，再只读审查实际事务、兼容、隐藏、归属与冻结引用，无阻断项；没有把其回答当测试执行。gpt-6-luna隔离前端6文件，主控核对根基线hash、diff并集成；20参考案例逐题对照原文修订后保存，实际AI反馈评测未跑。

- RED：模型新方法/要点服务缺失编译失败；旧VO多criteria:null形状断言失败；启动开关断言失败。最终GREEN：后端针对性57、已审阅离线Java375、真实隔离MySQL34、Python68（启动入口15），均0失败/错误/跳过；build/package退出0。
- 一轮整改：MySQL初轮34/1是测试直接DDL未清会话缓存，已修fixture且拆分错类型/可空/缺级联验证；前端初轮Sass缺$space-5，使用已有$space-6后构建成功。
- 本机真实API+UI11条：默认隐藏/主动展开/确切引用/刷新一致/复习隐藏与收起/旧题提示；父子表存储确认不再生成。公开三章3次业务出题、0追加复查，引用全部匹配；MySQL第二条要点偏额外背景，语义范围验收保留问题，不称3/3公平标准通过。
- 只在明确核对的本机ai_knowledge_base新增要点表，原学习表DDL与本人#9未答/未展开保持。临时账号890/知识2153/记录12—15已清理，密码已从状态移除。后端45748、前端62360、WSL55484；5174/56382现场健康验证，后续读state再核对身份。

命令、日志位置及未验证项见 [实现与下一轮](../learning-criteria.md) / [逐题问题](../reports/learning-criteria-quality-20261008.md)。不改skill规则凑迭代，不发布生产、不commit/push，不给本人代答。下一步先20案例验证标准必要性与定性反馈协议，再实施LEARN-01D。
