# LEARN-01D1：首次回答的主动反馈预览

状态：[x] LEARN-01D1本机验收完成；完整LEARN-01D含持久化仍待，不发布生产。用户要求继续下一功能，延续少量额度内做最小学习增量。原有工作区脏改动保留，无commit/push。

## 契约

- 只针对不可覆盖的首次原答。必须本人记录、有保存答案、已请求解释、固定标准available；旧题/缺标准先不评价，不补造。
- `GET /api/learning/feedback/status` -> Result<boolean>，默认公共开关false。
- `POST /api/learning/records/{id}/feedback` -> Result<LearningFeedback>。身份/归属/可用性/完整标准先验证，随后复用chat限流、额度和用量回调。模型后再次核对原答、来源和归属。
- 返回：`recordId:number,userId:number,promptVersion:string,model:string,sourceState:'current'|'changed',overall:string,summary:string,followUp:string,items:Array<{criterionIndex:number,point:string,chunkId:number,status:string,answerQuote:string,sourceQuote:string,reason:string}>`。
- overall枚举：acceptable/partial/conflict/insufficient_material/criterion_unsupported/criterion_out_of_scope/needs_review。
- item.status枚举：supported/partial/conflict/not_addressed/criterion_unsupported/criterion_out_of_scope/needs_review。
- 模型只返回overall/summary/followUp/items；item只交criterionIndex/status/answerQuote/sourceQuote/reason。服务端映射真实point/chunkId。引用必须是原答或该要点对应冻结原文的连续文本。拒绝未知/重复字段、重复/缺失要点和伪造引用；同等正确表述不因词语不同扣分，先审查标准必要性。
- 本增量反馈只保留当前展开的解释面板，版本随API结果返回；收起、切题、刷新清除结果/疑问标记，不自动重跑模型，不称反馈历史已保存。可在当前面板标记“我对此反馈有疑问”，不改写原答，不作为掌握结论。持久化反馈/异议、再次回答反馈另属后续增量，LEARN-01D总体仍未完成。

## 前端边界（轻量实施者）

隔离复制当前frontend到target/local-learning/feedback-preview-frontend；不写共享源码。只写：src/features/learning/LearningFeedback.vue、src/api/learning.ts、src/locales/zh.ts/en.ts、LearningRecordPractice.vue、views/learning/Review.vue。增加API类型/方法和中英文文案；共享根目录由主控集成并构建。

- 在两个使用处的已展开解释区域内、固定要点后挂载组件，`:key=record.id`与`:record=record`。组件只有record.answer非空且criteriaState=available时显示；标题明确“首次回答的AI反馈”。
- 挂载只读status，不生成。用户点按钮才POST，busy禁重复；生成后显示逐项状态、原答引用、来源引用、理由与一个后续思考题，原答/要点不被替换。
- 验证response的recordId/userId、枚举、引用对应、结构；用实际token+序号+disposed拦迟到响应，账号/记录切换清状态，纯文本渲染。失败提示保留原答，显式重试；首次成功后无自动重试/刷新/再次生成按钮。
- 明示AI判断可能有误、无评分；结果/异议标记仅当前页。changed明确原题快照。旧题无标准不显示生成入口，服务关闭正常隐藏。

## 验证与调用边界

后端先单测RED/GREEN，普通离线入口统一回归。前端受控API浏览器覆盖主动生成/引用/错误/切题与账号迟到隔离；构建与小屏截图。

20条现有公开参考案例先使用同一生产提示与验证器导出输入、有限实际模型评测（每例最多一次，共20次，不自动重试）；按人工参考逐题核查分歧，不挑最好一次。没有通过不能启用本机开关；可以保留关闭的可审查实现并报告问题。必要时按具体失败改提示并只复测失败例，保留原结果；同问题最多两轮整改。

默认不开新表、不迁移、不代答本人#9，不读取记忆备份，不触及线上。启动/构建/测试由主控统一；模型评测仅原创公开资料，不发送用户私密文本或参考答案标签/原因。运行日志/模型输出留在忽略的target目录。

## 接力记录

- 主控：后端协议/服务/控制器、测试、真实评测及集成验收。
- 轻量前端：隔离目录实施，返回改动和未验证项；不重复构建共享目录。
- 独立复核：后端鉴权/引用/付费调用守卫与前端状态隔离，只读。
- 真实评测20次v1：结构/引用均有效，标签18/20；人工核对两分歧后提示升v2，仅复测这两例，共22次，无评测自动重试。合并证据逐项标版本，不称v2全20例重新评测。首轮结果保留。
- 语义整改1轮；前端有2轮限定纠正（1-based索引/空引用和原解释收起行为），独立复核指出的文字过滤完成2轮、评测重复JSON键守卫完成1轮，均有先RED后GREEN证据。未扩展到无关重构。
- 最后追加1次本机业务调用：临时账号/公开JWT样例，直接构造验收记录，不调用新出题/上传/向量；验收真实JWT、额度、用量与Vue页面接线，核对清理样例。此必要集成验证最多一次主动请求，不自动追加失败复测；通用GenerationService既有传输重试仍可能增加供应商尝试，不能承诺停费或恰好一次计费。
- 截止时间未指定。除上述22次公开评测与1次必要本机业务调用，不自动扩展模型/资料规模。
- 最终Java402/Python73、前端build/后端package、反馈受控浏览器7组及原流程回归通过；真实公开样例Vue/JWT/API/模型1次请求、12条页面检查、用量1行和原答不变核对通过。临时样例已清理，本人#9仍未答/未展开；本机显式开启反馈，56382健康UP/5174页面200。详见 [使用与接手](../learning-feedback.md) / [质量报告](../reports/learning-feedback-quality-20261008.md)。
