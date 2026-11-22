# 首次原答反馈：保存与回看（LEARN-01D2）

2026-10-11小修：修复浏览器会话存储写入失败时，空状态查询清掉内存请求标识、重新开放反馈生成按钮的问题。下述56382/5174运行状态和Java/MySQL数量是10月9日证据，本轮只做前端受控回归与构建，没有重新启动本机后端或发布生产。

2026-10-09：D2已完成本机实现、迁移与启用。后端56382健康UP，前端5174页面200；本人登录后history/status为enabled/available，原记录#9仍未作答/未展开。生产当前仍是`learning-20261009-073236`的D1预览，本轮没有发布新代码。

有完整固定要点的新题：先保存首次原答，主动查看解释，再点“生成并保存反馈”。服务器先登记任务，只有登记成功的请求才调用模型；反馈成功写入后，关闭、切题或刷新再打开均只读回看。“我对此反馈有疑问”也以服务器回读为准，保存失败保留原状态。不会修改首次原答、自动改判或给出掌握率。

## D2接口与状态

- `GET /api/learning/feedback/history/status`：登录后返回`{enabled,available}`；只读。
- `GET /api/learning/records/{id}/feedback/saved`：返回null或唯一保存任务，读取不调用模型。
- `POST`同路径，正文`{"requestId":"UUID"}`：首次登记并生成；任何后续UUID均返回该题已有任务，不产生第二次生成。任务字段为recordId/userId/requestId/state/questioned/createdAt/completedAt/feedback。
- `PUT .../feedback/saved/questioned`，正文`{"questioned":true}`或false：仅成功结果可以更新，回读确认后才更新页面标记。

`PENDING`表示已登记；`SUCCEEDED`表示结果已保存。`UNKNOWN`表示模型或保存结果未确认，只提供“刷新反馈状态”。超过15分钟的PENDING读取时也显示UNKNOWN，但不改数据库状态，原请求迟到成功仍能完成。`FAILED`预留兼容，目前服务异常统一保守记UNKNOWN；这些状态都不能重新领取或自动再次生成。

响应丢失后浏览器保留本题请求标识；即使刷新后GET暂时返回null，也不会自动开放重发。确认前不把内存中的模型结果显示成“已保存”。若GET失败或保存结果身份/引用无效，保留原答，只允许查询状态；没有“清掉占位后重试”的入口。缺表或开关未准备时不发模型请求，原作答与复习保留。

独立表`learning_feedback_history`以record_id为唯一主键，关联父记录CASCADE；所有SQL检查当前record→file→knowledge归属。模型调用不跨数据库事务，占位先提交。SHA-256绑定原题、原答、固定要点、来源快照、协议和用户；来源现状变化只更新警告，不替换原题快照。读取严格核对保存JSON、模型/提示元数据及原文引用，原预览POST在D2启用时被服务端关闭，不能绕过唯一登记。

## 本机开启与后续发布

新环境按学习记录→子答→固定要点顺序迁移后，只新增[反馈迁移](migrations/20261009-learning-feedback-history.sql)。不要执行整个schema.sql；`CREATE IF NOT EXISTS`也不能修复已有错误表。公共两个反馈开关默认false：D2需要同时设置`LEARNING_FEEDBACK_ENABLED=true`及`LEARNING_FEEDBACK_HISTORY_ENABLED=true`。

```powershell
Set-Location 'C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base'
powershell -NoProfile -File scripts/start-learning-local.ps1 -FrontendPort 5174 -EnableFeedbackHistory
```

`-EnableFeedbackHistory`同时开启生成和保存；单独`-EnableFeedback`保留D1预览。不传开关则显式关闭两者。改参数前核对本脚本PID，不能批量杀java；脚本不自动迁移、构建或终止陌生服务。线上D2发布须独立备份、过滤本机私密配置、验证新表与双开关、验收后再切换；应用回退保留反馈表和新数据。

## D2验证与接手

本轮Java419、真实隔离MySQL39、Python74均0失败/错误/跳过，build/package退出0。新增真实Vue受控API15组覆盖刷新/疑问回看、查询失败、损坏引用、丢失响应、null回读及GET/POST/PUT切题和换token迟到隔离；旧D1反馈7组、连续复习5组、上下文3组、记录14场景回归通过。独立只读复核无阻断项，真实MySQL证明并发唯一登记在模型边界前已提交、JSON/归属/级联和重启只读。

本机已单独新增表，新jar和双开关启用，真实JWT状态可用/匿名401、原记录及用量不变；没有新增付费模型、OSS、Embedding调用或生产变更。受控API浏览器、隔离MySQL模拟模型与本机只读检查分别计证据，没有声称D2真实供应商生成闭环或准确率已重新评测。通用模型传输层仍有既有重试，唯一业务登记不保证供应商恰好一次计费；关页面也不保证远端停算。详见[既有任务卡](plans/20261009-feedback-history.md)；原引用的`reports/learning-feedback-history-20261009.md`当前工作区不存在，不作为可读取证据入口，也不补造历史报告。

## 2026-10-11 浏览器存储异常修复

根因：`rememberRequest`先保留内存标识，sessionStorage写入失败时仍可发送请求；未知POST之后GET返回null，`adoptSaved`却用成功读取出的null覆盖内存标识，导致生成按钮重新出现。修复后优先保留当前面板已有标识；重复空查询继续只读，查询到有效已保存结果才按原逻辑接受结果。后端唯一任务登记没有改变，不把这个前端错误解释成已证明供应商重复计费。

新增真实Vue回归先RED（本应0个生成按钮、实际1个）再GREEN：模拟仅pending-key写入抛QuotaExceededError、POST响应未确认且未登记、连续两次GET为null，生成按钮始终不出现/POST仍为1；随后GET返回成功结果，正常显示且仍无第二次POST。只保留内存标识无法跨页面销毁或完整刷新恢复；存储完全失效时仍由服务器登记守护重复生成，本修复不承诺浏览器内存持久化。

验证环境：临时Vite `127.0.0.1:5178`、Edge headless独立上下文，所有`/api/`请求截获，无真实后端/模型/本人数据。`scripts/verify-learning-feedback-history.cjs`16组、旧`scripts/verify-learning-feedback.cjs`7组均退出0；`frontend`执行`npm run build`退出0（vue-tsc与Vite），已有Sass legacy-js-api弃用和第三方PURE注释警告仍在。测试后关闭本轮临时Vite；没有生产发布、后端/数据库改动、commit/push或迁移操作。

```powershell
Set-Location 'C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base'
$env:NODE_PATH='C:\Users\yansheng\.cache\codex-runtimes\codex-primary-runtime\dependencies\node\node_modules'
$env:PLAYWRIGHT_EXECUTABLE_PATH='C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
$env:LEARNING_SMOKE_BASE_URL='http://127.0.0.1:5178'
node scripts/verify-learning-feedback-history.cjs
node scripts/verify-learning-feedback.cjs
```

复跑前须在另一终端从`frontend`启动Vite到对应端口；这些命令不自行启动服务。

后续模型先让本人独立用一章，记录具体错误或不便。D2已实现，不再重复设计占位表或添加自动恢复生成。近期优先单份生产Markdown资料准备及D2发布；再次回答反馈另开增量，先确定如何冻结子答身份、来源与协议，沿用未知响应只查询的规则。评分、变式和个性化调度分别验证，不能据解释展开或同题复答宣称掌握。

## D1历史说明（2026-10-08实现、10-09生产发布）

2026-10-09原生产站点已发布并启用，本机也已启用；[发布验收/回滚与旧资料限制](reports/production-learning-20261009.md)。新题有固定核对要点时，保存自己的首次回答，主动点“查看本题解释”，再点“生成反馈”。章节练习与到期复习两处均可使用。生成需要调用配置的模型；仅展开解释不会调用反馈模型。

反馈逐项显示覆盖、遗漏、冲突或需要核对，并列出原答原话、原题资料引用和理由，可能附一个思考题。先检查题目/标准是否有资料支持、是否属于所问范围；合理等价表达可以接受，题干缺条件或标准有问题时不应归咎学习者。AI仍可能判断错误，请自行对照来源；没有分数、掌握率或学习效果结论。

结果及“我对此反馈有疑问”标记**仅保留在当前展开的解释面板**。收起、切题、刷新都会清除，不自动重新生成；再次主动生成会再次调用AI。没有反馈历史或持久化异议，首次原答不被修改。旧题缺标准时不显示生成入口，不给旧题补造标准；本人#9仍是此前旧题，保留给本人独立作答。

## 接口与守卫

- `GET /api/learning/feedback/status`：登录后只读开关，`Result<boolean>`。
- `POST /api/learning/records/{id}/feedback`：无请求正文，只用服务端已保存的原答、题目、标准和来源快照。
- 先核对本人归属、有效ID、已保存首次答案、已请求解释和1—3条完整标准，再检查共享chat限流/每日额度。旧题、标准引用无效或未准备好时不调用模型。
- 模型输出只提供overall/summary/followUp及逐项判断；真实point/chunkId由服务端映射。拒绝重复或多余JSON字段、非法枚举、漏项/重复项和伪造引用；支持/部分/冲突要求同时有原答及对应原文连续引用。
- 模型完成后重新读取，拒绝记录删除或原答/题目/标准/快照变化。来源现状变化可显示changed，反馈仍针对原题快照。
- 返回recordId/userId、配置模型标识和提示版本`learning-feedback-v2`。这是API元数据，不代表供应商内部模型版本。无反馈写表/DDL，成功模型用量复用原TokenUsageService。
- 前端忙时禁重复点击；核对响应身份、结构与引用。切题、账号/token变化及组件卸载后，旧响应不能进入当前面板。纯文本呈现，无执行模型HTML。

文字中的常见分数/掌握率、链接、来源ID格式有额外过滤；这属于有限规则，不能保证识别所有自然语言伪造或判断错误。引用逐字存在也不保证语义支持。通用GenerationService既有传输重试仍可能多次尝试；前端禁重复点击不等于恰好一次计费，关面板也不保证供应商停算。

## 本机启动

公共配置`learning.feedback.enabled=${LEARNING_FEEDBACK_ENABLED:false}`默认关闭。本机显式开启：

```powershell
Set-Location 'C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base'
powershell -NoProfile -File scripts/start-learning-local.ps1 -FrontendPort 5174 -EnableFeedback
```

不传`-EnableFeedback`时脚本显式关闭反馈；切换启动参数需先核对并停止本脚本的后端进程。脚本不会擅自终止配置不匹配的监听进程。需要已有三份学习迁移，反馈增量没有新迁移；详见 [本机启动](local-learning-start.md)。

## 本轮证据与重跑

- 后端协议/业务/控制器新增27项先RED后GREEN；最终审查过的离线Java组402项，0失败/错误/跳过；Python73项通过，覆盖公开评测守卫和显式启动开关。
- 真实Vue受控API反馈7组通过：主动生成、精确引用/空思考题、失败/伪造引用保留原答、切题与换token迟到隔离、关闭面板清空、关闭功能/旧题降级、375px布局。连续复习3组、上下文3组和原记录14场景回归通过。前端build及后端package退出0，保留既有构建警告。
- 20条公开模型样例v1有2条语义分歧；v2仅复测这两例通过，合并逐题证据20例均满足参考及引用规则，**不称v2全部20例已重测**。共22次直接公开评测，无评测自动重试，见 [逐题质量报告](reports/learning-feedback-quality-20261008.md)。
- 另用临时公开JWT资料真实登录，Vue→JWT→后端→配置模型完成1次主动反馈，12条页面检查通过；原答/引用/版本/用量1行核对通过，刷新不自动生成。匿名、跨用户和未作答请求均预先拒绝且无模型用量。首次页面超时来自验收样例版本标记错误，在模型请求前修正；不是产品代码修复。
- 临时资料/账号/验收用量已核对清理；本人#9仍未答/未展开。无commit/push或生产变更。没有重跑MySQL mapper整组（本轮没有改mapper/DDL），没有移动实机、全量用户语料或长期学习效果验证。

重跑受控测试（不会调用真实模型）：

```powershell
python -B -X utf8 scripts/test-offline.py
python -B -X utf8 -m unittest discover -s scripts/tests -v
$env:NODE_PATH='C:\Users\yansheng\.cache\codex-runtimes\codex-primary-runtime\dependencies\node\node_modules'
$env:PLAYWRIGHT_EXECUTABLE_PATH='C:\Program Files\Google\Chrome\Application\chrome.exe'
$env:LEARNING_SMOKE_BASE_URL='http://127.0.0.1:5174'
node scripts/verify-learning-feedback.cjs
```

实际模型评测必须明确使用`--live`，只接受当前公开fixture与生产提示，拒绝未知/重复案例、重复JSON键或混入私人答案。既有输出拒绝覆盖，不直接复制本机密钥或整份日志；材料和结果边界见 [任务卡](plans/20261008-feedback-preview.md)。

## 后续模型的最小下一步

LEARN-01D2本机实现已经完成，见上方接口、迁移和验证；不要重新开发子表、保存接口或幂等登记。当前生产仍是D1预览，下一步在DashVector迁移完成后独立准备D2生产发布与验收：备份/新增迁移、双开关、来源与用户隔离、关闭/刷新只读回看和疑问标记。生产未验收前不要把全任务标完成。

生成请求需有服务端幂等/并发契约；请求已发送但响应未知时不得靠自动重试伪称只计费一次。成功结果写入失败时不能显示“已保存”。异议是学习者意见，不自动改判或提高掌握率。先用公开样例验证，不代答本人记录；再次回答的反馈、评分及个性化调度分别另开增量，不揉成同一次改动。实施前读HANDOFF顶部、backlog和实际代码，保留本轮混合版本证据及失败记录。
