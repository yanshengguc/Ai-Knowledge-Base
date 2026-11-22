# 固定核对要点：LEARN-01C

2026-10-09本机和原生产站点均已接通，见[发布验收](reports/production-learning-20261009.md)。新建“记录作答”题目时，同次生成1—3条核对要点与对应原文，随题目固定保存。主动查看本题解释后可对照遗漏；到期复习每次进入仍先隐藏旧解释和要点。旧题继续使用原解释，明确提示没有固定要点，不根据作答补造标准。

固定要点展示AI建议与依据，不打分或判断掌握。解释展开后可主动请求[首次原答反馈预览](learning-feedback.md)，其判断可能出错。引用真实不代表要点一定贴合题目：此前MySQL样例出现一条偏背景要点，反馈协议现先核对资料支持及题目范围；有限公开验收不能保证所有新题标准质量。

## 使用与接口

- 本机入口 <http://127.0.0.1:5174>：有来源的Markdown章节 → 开始记录作答 → 独立回答 → 保存 → 查看本题解释。此前本人#9仍是旧题、未作答且解释未展开。
- `LearningRecordVO` 加 `criteriaState` 和 `criteria`。前端把缺失字段视为legacy；普通无状态自查保持原有双字段模型契约，不生成或持久化要点。
- `hidden`：标准完整，但服务器尚未记录解释请求，列表为空。`available`：已请求解释，返回point/chunkId/quote。`legacy`：非v3旧题。`unavailable`：v3题的子记录、结构或引用不可用，列表为空，原题和作答仍可使用。
- 前端只在解释区域显示；复习页即使服务器已available，进入时也用本地解释开关隐藏。再次展开、刷新、再答和复习不生成新标准。

## 原文上下文小增量 T-UI-04（2026-10-08）

主动展开解释后，每条要点的引用下面可点“查看出题时切片上下文”，显示对应文件名与该题保存的切片正文，即来源快照内容。它不是整个文件或实时资料；原稿后来变化也不会改写本题快照。按chunkId匹配来源，不按数组位置猜测；纯文本保留换行，原文中的HTML不会被执行。

上下文默认收起，收起解释或切换题目后重新收起；章节练习和到期复习共用此行为。没有固定要点的旧题、隐藏或无效标准不增加上下文入口；仍可按已有“出题时依据”查看来源。展开只读取已获取的快照，不调用API/模型，不写作答或解释事实。

验收：`verify-learning-criteria-context.cjs`真实Vue配受控HTTP边界，新3组场景先RED（缺上下文）后GREEN，覆盖解释门控、反序来源映射、确切全文、纯文本、无额外详情请求、收起/切题复位、375px布局及旧题/无效引用降级；连续复习原3组回归通过，前端build退出0，保留已有Sass/第三方注释警告。小屏截图已目视核对，保存在忽略目录`frontend/node_modules/.cache/output/playwright/learning-criteria-context-mobile.png`。这不是移动实机或真实存储写入验收；本轮未改后端/数据库、未跑后端回归或新增模型调用。

在仓库根目录重跑（PowerShell；先运行源码Vite前端5174）：

```powershell
$env:NODE_PATH='C:\Users\yansheng\.cache\codex-runtimes\codex-primary-runtime\dependencies\node\node_modules'
$env:PLAYWRIGHT_EXECUTABLE_PATH='C:\Program Files\Google\Chrome\Application\chrome.exe'
node scripts/verify-learning-criteria-context.cjs
node scripts/verify-learning-review-next.cjs
Push-Location frontend
npm run build
Pop-Location
```

可用`LEARNING_SMOKE_BASE_URL`切换本机Vite端口，依赖/浏览器路径按本机环境调整。本轮已有启动脚本恢复本机服务，健康UP/前端200为独立只读证据，不等同于上述受控测试访问了真实后端。标准必要性和LEARN-01D定性反馈仍待，不因能展开原文就宣称要点一定正确。

两个使用处加入按记录ID重新挂载后，额外执行原学习记录浏览器入口：`node scripts/verify-learning-records.cjs`（同样环境变量并设置`LEARNING_SMOKE_BASE_URL=http://127.0.0.1:5174`），14场景通过，覆盖原答/草稿、章节切换、账号隔离、失败与解释状态、降级及小屏。所有API仍是受控fixture，没有保存本人答案。

## 保存与迁移

公共 `learning.criteria.enabled=${LEARNING_CRITERIA_ENABLED:false}` 默认关闭，本机启动脚本显式true。新环境先核对目标库，再顺序执行 [原记录表](migrations/20261007-learning-record.sql)、[子答表](migrations/20261008-learning-answer-attempt.sql)、[核对要点表](migrations/20261008-learning-question-criteria.sql)。脚本不执行迁移；启用状态下缺要点表，新建练习在付费生成前拒绝，旧题读取/作答/复习不受该表缺失影响。

`learning_question_criteria`只有record_id主键、criteria非空JSON两列，InnoDB，仅一个指向learning_record的同库CASCADE外键。历史资料更新不改写要点；没有ALTER原表、chunk外键、UPSERT或旧题回填。

模型只交point/material资料编号/quote，服务端映射真实chunkId，核验引用是同一资料的连续原文。严格拒绝额外/重复字段、越界编号、假引用、空或超过3条要点；读取时再对冻结快照核验。父记录和子标准用Spring/MyBatis短事务一起保存，任一步失败回滚；模型及解析在写事务外。现有来源变化复查与后续写入仍不保证对并发资料编辑完全串行。

## 本轮证据

主控实际执行，独立agent只读复核代码无阻断；轻量模型在当前脏基线隔离副本实施前端，主控核对hash/diff整合。所有原有未提交工作保留，无commit/push/生产发布。

| 验证 | 本轮实际结果 |
|---|---|
| 后端针对性 | 57/0失败/0错误/0跳过：旧VO字段兼容、严格生成、隐藏/坏引用/匿名、预生成结构检查 |
| 已审阅离线Java | 375/0失败/0错误/0跳过，`python scripts/test-offline.py --maven <mvn.cmd>`退出0 |
| 独立真实MySQL | 34/0失败/0错误/0跳过，`powershell -File scripts/verify-learning-mysql.ps1`退出0，临时实例已清理；真实SpringManagedTransactionFactory/SqlSessionTemplate/DataSourceTransactionManager验证子写失败父回滚、历史快照/归属/级联/缺表/结构 |
| Python入口 | `python -m unittest discover -s scripts/tests` 68项通过，其中本机启动测试15项，新增开关断言RED→GREEN |
| 前端/JAR | `npm run build`含vue-tsc、`mvn -o -DskipTests package`均退出0 |
| 本机UI/API | 11条真实DOM检查：解释前隐藏、主动显示、确切引用、刷新一致、复习隐藏/展开/收起及旧题提示；API确认固定子行不变、没有额外生成 |
| 真实模型 | 三章原创公开材料，3次业务生成、0复查；全部引用匹配，语义范围问题见 [质量报告](reports/learning-criteria-quality-20261008.md) |

MySQL初轮34/1失败来自测试直接DDL未清MyBatis会话缓存；清缓存并分别带正确FK检查类型/空值后通过，没有放宽断言。前端初轮build发现不存在的`$space-5`，改用已有`$space-6`后通过。旧VO形状测试曾RED，现generate返回普通VO，避免额外criteria:null。

私有日志、公开模型输出、截图和无密码状态在忽略目录 `target/local-learning/question-criteria-20261008/`；MySQL详细日志 `target/learning-mysql-verification/cfdbac98ab8e4b9594ed07ed3a3f8580/`。临时账号890、资料2153、记录12—15已按归属清理，密码已移除；本人#9未代答/未展开。新后端45748、前端62360、WSL55484，端口56382/5174，后续必须现场核对state/监听身份。

## 下一轮可接手工作

1. 使用 [20个参考案例](../scripts/fixtures/learning-feedback-cases.json) 设计有来源的反馈协议并有限核验。这是主控逐题对照原文的参考预期，AI反馈未评测；sourceId是fixture章节标识，不是chunkId。资料不足和错误标准案例是故意的反例，不直接写成运行时要点。
2. 先检查标准是否受原文支持且为回答本题所必需，再检查回答。MySQL样例要点2应当作背景，不能惩罚未复述它的回答。RS256和所有操作回滚反例要求质疑标准；接受正确等价表述、资料不足、题目异议。
3. 前置通过再做LEARN-01D：用户主动请求的定性反馈，各条区分有依据/遗漏/冲突/无法判断，引用原答确切片段和冻结原文，保留版本与异议入口。默认关闭，预查结构/归属，不改首次原答或要点，不给旧题补造标准，不引入多轮Agent循环。
4. 用户本人仍需完成#9独立原答，再隔日重答并记录使用不便。要点展示、同题重答和解释展开不证明学习效果。

未验收：20案例的实际反馈模型输出、完整评分/异议处理、变式、个性化调度、更多材料/移动端、生产迁移发布和学习效果。
