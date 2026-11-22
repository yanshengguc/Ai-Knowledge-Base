# LEARN-01D2：保存首次原答反馈与疑问

状态：[~]。当前主控实施；独立只读复核关键并发/权限/未知响应。生产已有D1预览，工作区大量未提交改动是本轮基线，不清理或提交。目录：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`。

## 用户可观察结果

一次生成的首次原答反馈保存后，关闭/刷新/再打开仍可回看；疑问标记以服务器确认为准。生成开始前先持久化占位，一道题只允许一次已登记生成，不提供自动重新生成。关闭页面不保证供应商停止计算；返回未知时只查状态，不重新计费。

## 最小契约

- 独立表`learning_feedback_history`：record_id主键/CASCADE关联learning_record；request_id(ASCII UUID)、input_hash、state(PENDING/SUCCEEDED/FAILED/UNKNOWN)、result_json、questioned、created_at、completed_at。一个首次原答最多一行。子表缺失不影响原题/原答；独立开关默认false。
- `GET /api/learning/feedback/history/status` → `{enabled,available}`，登录后只读。
- `GET /api/learning/records/{id}/feedback/saved` → null或保存任务；`POST`同路径正文`{requestId}`，返回该题已有任务或首次生成后的任务。UUID不同也返回唯一已有任务，绝不重新生成；同UUID重复安全。所有查询/写入通过parent及file/knowledge当前用户归属检查。
- 保存任务字段：recordId,userId,requestId,state,questioned,createdAt,completedAt,feedback(null或原LearningFeedback)。PENDING超过15分钟读为UNKNOWN（不重新领取/不修改数据库状态），服务端迟到完成仍可成为SUCCEEDED。失败/未知只有“刷新状态”，没有生成重试。重启后旧PENDING不自动重开。
- `PUT .../feedback/saved/questioned` →正文`{questioned:boolean}`，仅成功任务允许，返回服务器确认结果；失败不谎称已保存。
- 开关`learning.feedback.history.enabled=${LEARNING_FEEDBACK_HISTORY_ENABLED:false}`。启用时禁原预览POST旁路（不影响只读availability）；未启用保留D1。启用但缺表时禁止新模型调用，显示未准备，保留原作答/复习。
- 生成前验证原答、展开解释、固定要点/引用与协议，SQL唯一约束插入PENDING后才允许供应商调用，重复领取冲突读取既有行。没有跨模型调用的数据库事务。成功写入及读取核对input_hash/身份/快照/模型提示版本；写入状态未知时不能把暂存结果显示成已保存。
- 仅首次原答反馈，沿用v2提示，不扩展复答反馈、评分、掌握率、生成版本列表或人工改判。旧预览结果不伪造为历史，不复制生产个人记录。

## 实施/验证

主控允许写：新增迁移/entity/mapper/history service/controller/VO/DTO；LearningFeedbackService最小拆分生成与验证并封闭旁路；前端LearningFeedback/api/locales、相关测试/离线白名单/本机启动开关/交接文档。其他文件只读，保留已有改动。

先写后端失败测试，覆盖未登录/越权/未作答/缺表/并发占位/重复请求/模型或持久化失败/重启旧PENDING/不可覆盖原答/疑问确认。新增真实隔离MySQL覆盖唯一约束、CASCADE、归属SQL与JSON；不得碰共享3306应用库或生产做破坏性测试。真实Vue受控API覆盖首次保存、刷新只GET、 pending/unknown不再POST、疑问失败和token/切题迟到隔离；旧D1回归保留。主控统一跑审查后的离线Java/Python、前端build、隔离MySQL及必要浏览器检查，不重复付费评测。

生产发布是单独验证事实；新迁移/开关未执行前，当前线上仍是D1。若发布，先备份/哈希/候选启动/最小迁移，禁止全库schema、全量向量或65份旧资料重建；保留应用回滚与新增数据。模型验收不自动重试，不代答本人题目。

问题整改上限每个2轮；预期RED不计。未指定截止时间；长命令分段查看，记录证据/未跑项。下一模型按此契约及实际代码接手，不重复已有生产验收。
