# 学习记录：题目与原答的保存边界

> 当前状态（2026-10-09）：原生产站点已发布并启用，记录/复答/复习/固定要点/反馈预览真实闭环通过。本人旧文件无大纲，仍需单份资料准备；详见[发布验收](reports/production-learning-20261009.md)。下面两段是原增量历史，不再代表生产状态。

> 2026-10-08增量：[同题再次回答](learning-reanswers.md) 已在本机另表启用。首次原答仍不可覆盖，其他回答以子答另存，分别固定解释请求事实；缺子表不影响首次入口。默认362项/真实MySQL27项及临时真实UI通过；本人记录#9没有被代答，生产未发布。

> 2026-10-07 续作：新增 LEARN-01B，保存单节题目、来源快照、原始回答和本题解释展开状态。具体验证见 HANDOFF 当前摘要。
> 独立于原有单次自查；公共默认关闭。本机应用库已迁移启用，真实模型、JWT HTTP和浏览器闭环已验证；生产尚未迁移/发布。见 [本机使用说明](local-learning-start.md) 与 [小样例质量报告](reports/learning-quality-20261007.md)。

## 2026-10-17 本机小修：区分历史加载失败与空列表

T-UI-06：首次打开“最近20次”请求失败时，旧页面同时显示错误和“本文件还没有学习记录”；成功刷新后旧错误仍不清除。根因是列表失败复用全局操作错误，空态只检查记录数量，没有自己的失败状态。

现在列表独立管理加载错误：失败显示错误与刷新入口，只有成功的空响应显示空态；刷新清除旧列表错误，不影响当前题目、未保存草稿及已加载记录。重新初始化时清理列表加载/错误状态。未改接口、保存逻辑或数据模型。

- 范围：`LearningRecordPractice.vue`、既有`verify-learning-records.cjs`及交接材料；基线为`f1b3c87`加前序未提交改动，主控局部实施与自查，没有新增模型调用或独立审查。
- RED：新增浏览器场景先执行，发现失败时空态仍存在，断言`1 !== 0`，退出1；修复后同场景及原记录回归全部通过，退出0。
- 覆盖：首次失败不冒充空库、重试成功的真实空列表、已有记录/当前草稿在刷新失败时保留、再次成功清除错误、没有出题或自动保存。
- 最终验证：`node scripts/verify-learning-records.cjs`、`verify-learning-review-next.cjs`、`verify-learning-criteria-context.cjs`、`verify-learning-feedback.cjs`、`verify-learning-feedback-history.cjs`共5个浏览器脚本退出0；`frontend`目录`npm run build`退出0，保留已有Sass弃用/PURE注释警告。
- 环境：临时Vite位于`127.0.0.1:5178`，真实Vue/Element Plus和隔离浏览器，API全部受控拦截。复跑设置`LEARNING_SMOKE_BASE_URL`及本机Playwright库/浏览器路径；未运行后端或真实数据库验证，未部署、commit、push。临时测试服务器已停止。

## 为什么先做记录

只看参考解释容易把熟悉感当理解。这个入口让用户留下自己的第一次回答，以后能回看当时的表述，再与资料对照。当前仅保存事实，不做正确性评分、不推断掌握度，也不声称证明了学习效率。

流程：Markdown 大纲选择章节 →「开始记录作答」→ 服务器生成并保存题目及依据 → 用户回答 →「保存回答」→ 可展开本题解释或回看最近记录。

原有「出一道自查题」仍可使用。学习记录没有启用时不显示回答输入框，不收集无法保存的答案。

## 最近记录与题目复制（2026-10-08 本机）

- 展开“最近20次”，可切换全部、未作答、已作答。分类以首次回答是否已保存为准，仅筛选当前最近20条；切换筛选保留当前题目和草稿，不表示答题正确性或掌握程度。
- 打开一条记录后点“复制题目”，成功时显示“题目已复制”，可到笔记中粘贴题干。保存前后均可使用，只复制题干原文，不含原答、参考解释或来源正文。
- 浏览器拒绝复制或不支持 Clipboard API 时会提示手动选中题目复制。重新选择记录会清除上一次复制提示；复制本身不会保存回答或请求查看解释。

题目复制的本机构建与真实剪贴板验收见 [T-UI-02](plans/20261008-copy-question.md)；筛选的验收范围见 [T-UI-01](plans/20261008-history-filter.md)。生产尚未发布这些增量。

## 本轮数据规则

- 题目和参考解释由服务器生成，保存时不接受客户端提供的题干、解释、来源或用户 ID。
- 每条记录只保存一次原始回答，最多 4,000 字符，保留原文空格与换行。同一回答重试可返回原结果；不同回答不能覆盖已保存的原答。同题重答使用独立子答，重新出题则仍新建题目记录。
- 解释在服务端保存展开请求状态后才返回；不能因写入失败而显示“已保存”。状态为 false 的记录返回 `referenceAnswer=null`。
- `referenceRevealed` 表示服务器已记录本题解释的展开请求；状态写入后仍可能发生响应中断或快照核验失败，不能证明客户端实际看到或读懂。`answeredAfterReveal` 原子固定保存回答时的该状态；不能把未请求展开解释为独立、闭卷或已经答对，用户仍可能通过其他入口阅读资料。
- 未提交的草稿只暂存在当前浏览器会话，必须提示点击保存后才可跨设备回看。恢复草稿前先获取服务器确认归属的记录，再按返回的 `userId + recordId` 查找本机草稿；不能用本地用户名证明身份。
- 来源快照包含原 chunk ID、序号、原正文及 UTF-8 SHA-256。资料变化后保留旧快照、明确标为变化，不悄悄替换题目依据。
- 生成完成后再次检查来源，复查发现变化时拒绝保存。复查与 INSERT 之间没有来源锁/原子事务，仍可能并发变化；之后读取会重新核对。生成成功但数据库写入失败，不能返回伪造的记录 ID 或保存成功。

## 表与删除语义

新增一张 `learning_record` 表；完整定义以独立迁移文件为准：`docs/migrations/20261007-learning-record.sql`。

- `user_id → user.id` 和 `file_id → knowledge_file.id` 外键级联删除。删除文件、其所属知识或用户时，相应练习一起删除。
- `original_node_id` 只作为快照字段，不建立外键；API 对应 `nodeId`。未变导航重建保留ID，实际变化可替换节点，但不能因此清空学习记录。
- 快照内 chunk ID 不建立外键；重切片后保留原答与旧依据，显示来源变化。
- 所有读取、作答、展开和删除都按当前用户及当前文件归属校验；不依赖前端过滤。
- 最近列表只显示本人最近20条，可按文件限定；[到期复习](learning-review.md)另从本人全部资料计算24小时队列，长期分页/批量导出仍待。

## API

所有接口沿用 `Result` 外壳：

| 请求 | 输入/行为 |
|---|---|
| `GET /api/learning/records/status` | 返回 `{enabled, available}`，关闭或未建表时不进入生成流程 |
| `POST /api/learning/records` | `{nodeId}`，生成并保存服务器题目，使用现有问答限流/配额/用量记录 |
| `GET /api/learning/records?fileId=...` | 返回当前用户最近不超过 20 条记录 |
| `GET /api/learning/records/{id}` | 恢复本人记录；未展开解释时不返回解释正文 |
| `PUT /api/learning/records/{id}/answer` | `{answer}`，一次保存，完全相同的重试幂等 |
| `POST /api/learning/records/{id}/reveal` | 保存展开状态后返回解释；重复展开幂等 |
| `DELETE /api/learning/records/{id}` | 删除本人记录 |

记录字段：`id, userId, nodeId, fileId, title, question, answer, referenceRevealed, answeredAfterReveal, referenceAnswer, sources, sourceState, createdAt, answeredAt`。

`sources` 是服务器保存的原始依据；`sourceState=current/changed` 核对原节点存在性、关联 chunk ID 集合、序号和正文哈希，不涵盖整份文件或标题元数据。它不代表资料事实正确或题目质量合格。

## 启用与验证

1. 先审阅迁移文件并按 [独立 MySQL 验证说明](learning-mysql-verification.md) 重跑建表、JSON、并发、级联及隔离。2026-10-07 已在 MySQL 8.0.44 临时实例验证，不能以此替代目标应用环境核验。
2. 在目标环境仅执行独立迁移文件。不要重新运行整个 `docs/schema.sql`，其中有已有 FULLTEXT/ALTER 语句。
3. 建表后启用 `LEARNING_RECORDS_ENABLED=true`。默认 false，原单次自查继续可用。不要把“开关开了”当表结构正确的证据。
4. 使用自有小资料验证：开始记录→回答→保存→刷新恢复→展开解释→重建大纲/重切片后来源变化→删除文件后记录删除。
5. 保留实际命令、版本、失败例子及记录数量，不输出密钥或把真实用户作答放进公共仓库。

2026-10-07 验证：此前记录服务/控制器专项 35 项、默认回归 324 项、浏览器 fixture 14 场景及前端构建通过；续作独立 MySQL 8.0.44 集成 17 项、0 失败/错误/跳过，实际验证建表、JSON、生成主键、并发更新和级联。修复可用性检查接受错误类型、额外节点外键或虚假已答默认值的缺口，现核对字段规格/utf8mb4、原答事实 NULL 默认值、单列自增主键、InnoDB 及仅有同库 user/file CASCADE。此前该阶段尚未执行真实模型/JWT HTTP；本轮已完成本机启用、真实模型有限质量核对与HTTP/UI联调，生产联调仍未执行。

后端入口为 `LearningRecordController`、`LearningRecordService`、`LearningRecordMapper.xml`；前端为 `features/learning/LearningRecordPractice.vue`。浏览器验证使用 `node scripts/verify-learning-records.cjs`，本机启动与运行时参数参照 [章节自查说明](learning-self-check.md)。数据库启用步骤不能由浏览器 fixture 代替。

记录保存模型配置标识和提示版本；历史首轮为 `chapter-self-check-v1`，当前为 `chapter-self-check-v2`。以后改变出题规则须同步维护提示版本；配置字符串不保证供应商实际底层模型永远相同。

## 给后续模型的指令

先读 HANDOFF 顶部、本文与 learning-self-check.md。核对默认开关、独立迁移、真实数据库验证状态，不重复制造第二套记录表。不要把当前记录功能当 AI 批改或完整复习系统。

下一步先人工核验 2–3 个章节的问题与解释。若增加作答反馈，生成题目时就固定评价要求；保存提示版本、原答、反馈及异议，接受等价表述，区分资料不足和答错。一次保存的原答不变成可覆盖字段；修订和再次作答应留新的事实。可靠记录不替代公平评分验证。
