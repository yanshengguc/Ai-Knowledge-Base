# 同题再次回答：使用与接手（2026-10-08）

## 2026-10-17 本机小修：可用性检查失败后局部重试

- **问题与根因**：打开题目时，子答组件的状态请求临时失败会留下“暂不可用”与错误提示；不可用分支没有操作入口，即使服务恢复也只能刷新整页。章节记录与到期复习共用该组件。
- **最小修改**：不可用区域增加“重试”，只重新检查组件状态；检查期间隐藏重试入口。成功后加载子答历史并恢复作答，返回`false`仍保持不可用，可再次检查。不重新出题、不刷新原题、不自动提交答案。
- **任务范围**：T-UI-05；基线`f1b3c87`加已有未提交工作，仅修改`LearningAnswerAttempts.vue`、既有浏览器脚本及交接材料。当前agent实施与自查；DSH `deepseek-v4.1-flash-free`只对合成场景提供检查建议，未读取源码或执行验收，不能算独立代码复核。
- **RED → GREEN**：先加浏览器用例，原有5组通过，新增场景因缺少重试按钮超时退出1；添加入口后7组退出0。新增覆盖连续失败、请求进行中不能重复点击、成功清除错误/保留原题并保存原文，以及状态`false`后再次恢复。
- **回归与边界**：下列5个浏览器脚本全部退出0，真实Vue/Element Plus，所有API受控拦截；`frontend`内`npm run build`（vue-tsc + Vite）退出0，保留已有Sass弃用及第三方PURE注释警告。未执行后端/真实数据库/生产验收，无commit、push或部署；原有脏改动保留。

复跑时先启动本机Vite，将`NODE_PATH`指向可用的Playwright库、`PLAYWRIGHT_EXECUTABLE_PATH`指向浏览器程序，并设置`LEARNING_SMOKE_BASE_URL=http://127.0.0.1:5178`。仓库根目录依次运行：

```powershell
node scripts/verify-learning-review-next.cjs
node scripts/verify-learning-records.cjs
node scripts/verify-learning-criteria-context.cjs
node scripts/verify-learning-feedback.cjs
node scripts/verify-learning-feedback-history.cjs
```

下方为先前阶段的实现与验收记录。

2026-10-09本机和原生产站点均已启用最小复练，HTTP随机UUID兼容和真实复答幂等通过，见[发布验收](reports/production-learning-20261009.md)。首次原答保存后，可点「再答一次」，另写一份答案；刷新后两份原文分别回看。沿用原题、解释和出题时来源快照，不重新调用模型，不判分或推断掌握程度。[24小时到期队列](learning-review.md)与[首次回答反馈预览](learning-feedback.md)已有，变式与反馈持久化仍待。

## 用户流程与事实

1. Markdown大纲章节 → 最近20次 → 选记录，先独立保存首次回答。
2. 可查看本题解释与依据，然后点「再答一次」；也可未请求解释时再次回答。每次保存原子记录当时服务端的解释请求状态。
3. 点「保存再次回答」，在“同题再次回答”展开最近20份中的一份，和首次原答对照。再次回答使用新ID与时间，不能覆盖或修改已保存内容。

再次回答不重出题，也不是新情景应用测试。未请求本题解释不能证明闭卷/独立理解；请求解释、复述或重答均不能证明已经掌握。来源变化仍显示原题旧快照，不能悄悄换当前章节的正文。

本人RAG条目2150的记录#9仍未作答、解释未展开；本轮未代写。页面留在原题输入框，首次保存后才出现再次回答入口。本轮真实UI验收使用另外的临时账号和明确标为“验收样例”的人工题，不是本人学习成果或真实模型质量测试。

## 持久化与接口契约

新增独立 `learning_answer_attempt` 子表，不ALTER原记录表；定义见 [独立迁移](migrations/20261008-learning-answer-attempt.sql)。只有 `record_id → learning_record.id ON DELETE CASCADE`，题目/解释/来源版本仍在原记录中。删除原记录会同时删全部再次回答，页面确认文案已提示。用户/文件删除先使原记录级联，再删子答。

| 接口 | 行为 |
| --- | --- |
| `GET /api/learning/records/attempts/status` | 当前已认证用户的可用性boolean，原记录未启用或子表不兼容时false |
| `GET /api/learning/records/{id}/attempts` | 本人当前拥有文件的记录，最近20份，`answered_at DESC, id DESC` |
| `POST /api/learning/records/{id}/attempts` | `{requestId,answer}`，UUID请求标识与最多4000字符原文；保留空格换行，原答未保存拒绝 |

响应子答字段：`id,recordId,requestId,answer,answeredAfterReveal,answeredAt`。服务端不接受用户ID、题干、来源或解释状态；写入SQL联表校验本人记录与当前文件作者，且要求原答非NULL。保存时SQL读取原记录解释请求状态，不使用客户端或较早服务读取的状态。

请求键规范化为小写UUID，数据库完整唯一键 `(record_id,request_id)` 保证并发同次提交只存一条。同键同原文重试返回已有ID、时间和解释状态；同键不同内容拒绝。没有upsert改写。非重复键数据库错误不能伪装成保存成功。

就绪检查核验六列、类型/长度/utf8mb4、InnoDB、单列自增主键、同库单列CASCADE以及完整二列唯一键；拒绝UUID前缀索引/额外表达式键。缺子表或结构不兼容只关闭再次回答，首次原答入口保持原功能。每用户此写入场景限10次/分钟，不消费模型生成配额。

## 草稿、重试与页面隔离

草稿仅当前浏览器会话暂存，服务器确认本人原记录后，按用户ID+记录ID读取。首次草稿与再次草稿使用不同key；切换章节/记录/账号、卸载及迟到响应由token+序号隔离。

第一次提交前固定 `requestId + answer`，未确认保存时输入锁定，重试发送同一份原文，不能边改字边复用旧UUID。刷新历史若找到同键同答案会清除待确认草稿；否则仍保留同次请求供重试。只有明确开始下一份回答才准备新提交。浏览器暂存失败会提示保留页面/内容，不能承诺刷新一定找回。

## 本轮验收

| 验证 | 结果 |
| --- | --- |
| 服务/控制器新增专项 | 9项服务、4项MVC均通过；服务测试先因功能类型未实现编译失败，不伪称9项行为失败 |
| 默认 `mvn -o test` | 最终源码362项，0失败/错误/跳过，退出0 |
| `scripts/verify-learning-mysql.ps1` | 最终27项，0失败/错误/跳过，退出0；独立临时MySQL，服务及数据已清理 |
| `mvn -o package -DskipTests` | 最终退出0，已加载本机新jar |
| 前端 `npm run build` | vue-tsc和Vite通过，退出0 |
| 离线选择入口 | Python14项通过，新单测与此前Outline安全单测加入审阅清单；选择dry-run通过 |
| 真实本机API+浏览器 | 首答/展开/再次草稿刷新恢复/另存/再次整页刷新回看；精确原文、解释状态、同文重试/异文拒绝、匿名401与跨账号拒绝通过 |

MySQL覆盖真实迁移、生成ID/空白换行/emoji、SQL原答条件、同文及不同文并发、首次原答保护、解释状态重试不变、来源变化保留快照、20条稳定排序、归属及级联、缺表/唯一键/FK兼容。独立代码复核发现唯一键核验可接受前缀索引；新增27项中1项真实RED，再补完整列数/无前缀条件后全部GREEN，审查者核对修复关闭问题。

真实本机只独立新增子表。样例通过普通注册/登录、在明确本机库内种入人工题及来源，浏览器操作走真实API，无mock API、无模型/Embedding/OSS调用。样例保存的首次回答与再次回答各自的解释请求事实为false/true，新jar重启后回看通过；本人记录#9原答仍为空、解释状态false。

临时账号、样例数据及临时5178前端已清理，保留主5173/56382服务、本人资料与记录。清理首次遇本机已有 `knowledge_file → knowledge` 的NO ACTION限制，事务未提交；只读查实际FK后，按本次确认的chunk/file/knowledge/user顺序清理，不改变共有FK。不要以独立fixture的FK推断目标旧表全部相同。

证据在Git忽略的 `target/local-learning/reanswer-20261008/`：最终测试/构建日志、fixture清理状态、真实截图 `two-answers.jpg`；没有公开口令/JWT或用户作答。MySQL最终日志在 `target/learning-mysql-verification/dad2690344a644308e8af114248ac4aa/`。真实浏览器未故障注入保存响应丢失/账号竞态；这些失败状态由后端测试和实际源码复核覆盖，不冒充UI故障验收。此前首次记录14场景fixture本轮仅适配缺复练状态与语法检查，未重新跑浏览器自动化。

## 接手边界

先读 [任务卡](plans/20261008-answer-again.md)、HANDOFF和本文件；原有脏改动保留，无commit/push/生产发布。只在明确目标库执行独立子表迁移，不能重跑schema。公共记录默认关闭，生产未迁移/启用；本机BM25降级及外部上传依赖边界沿用 [本机说明](local-learning-start.md)。

下一步围绕本人实际第一次答题体验修正；然后做可手动选择的隔日回看或变式练习。原题再次答不等于迁移应用，不能因此加入掌握率；公平反馈须另做固定题目要求、等价表达/资料不足/异议与人工样例核验。
