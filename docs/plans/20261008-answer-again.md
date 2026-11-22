# 再答一次：最小增量任务卡（2026-10-08）

用户要求继续按技能优化，延续本机学习方向。工作区 `C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`，Git HEAD `f1b3c8741ea6`，保留大量前置未提交改动，主控唯一写入者，`/root/learning_runtime_audit` 独立只读复核；不新建不含前置代码的普通worktree，不commit/push/部署。未指定截止时间，同一问题默认最多两轮整改，预期RED不计整改。

## T-04：原题再次回答及刷新对照 [x]

- 用户可观察结果：首次原答保存后点「再答一次」，写另一份答案；两份原文分别保留，刷新仍可回看。先不做自动批改、评分、调度或新题生成。
- 当前事实：`LearningRecordService.saveAnswer` 原答不可覆盖；`LearningRecordPractice.vue` 仅首次草稿与最近题目列表；已有16列记录表、真实本机启用及独立MySQL入口。本人记录#9仍未答，本轮不代写或展开。
- 写入范围：新增独立attempt实体/DTO/mapper/service/controller与SQL迁移；原记录业务契约不改；前端learning API、练习组件及中英文案；对应测试、独立MySQLfixture、说明/交接。必要本机独立建表、构建、已知服务重启与临时样例验收。
- 数据契约：`learning_answer_attempt` 子表id/record_id/request_id/answer/answered_after_reveal/answered_at，`record_id` 级联到原记录，`UNIQUE(record_id,request_id)`。服务端保留答案空白换行，UUID请求键规范化；相同键同答案幂等，不同答案拒绝。原题/解释/来源快照仍由原记录提供。
- API：`GET /api/learning/records/attempts/status` 返回boolean可用性，缺表/不兼容不影响首次记录入口；`GET /{id}/attempts` 返回本人最近20份；`POST /{id}/attempts {requestId,answer}` 添加不可修改的新回答，原答未保存拒绝。SQL联表校验本人记录及当前文件作者，保存时原子固定解释请求状态；无模型调用/配额消费。
- 页面：只有服务器确认本人记录、原答已保存、attempt功能可用才显示入口。另存草稿和提交UUID，失败保留同一提交；切换账号/记录/章节及迟到请求不得覆盖当前显示。展示服务端保存前解释请求事实，不称独立掌握；来源变化保持旧题及依据，并提示。
- 验证：行为单测先RED；真实MySQL迁移兼容、生成ID/精确答案、重试/不同答案拒绝、唯一键并发、归属/级联及解释状态；默认离线回归、后端package、前端build。真实本机独立fixture经API保存/再次回答/刷新，不写本人答案；截图和manifest放忽略的target目录。
- 外部边界：不访问生产；不新增付费模型/Embedding/OSS调用。目标应用数据库只能独立新增子表，先验证真实临时库与目标身份，不重跑schema或改原表。
- 状态/整改：规格独立复核通过；新增9项服务测试先因功能类型不存在编译失败，实施后9项通过；真实MySQL26项全绿，默认362项与前端build通过。实际diff复核发现唯一键就绪检查会接受前缀索引，问题READINESS-KEY准备补行为RED后整改1/2。私有运行helper父目录计算失误在写入前失败，定位后修复1/2，独立子表已仅在本机ai_knowledge_base创建。默认回归会话55605、前端63374均已结束，MySQL85767已结束；本机重启33312在途。本人记录#9未代答。

## T-05：独立复核、运行验收和接手 [x]

复核句柄 `/root/learning_runtime_audit`，规格、实际diff和关键修复只读复核已结束；READINESS-KEY经真实RED后修正并核对关闭。最终MySQL27/0/0/0退出0（会话74809结束，临时实例清理），默认Java362/0/0/0退出0（47251结束），前端build/package退出0，离线入口Python14项通过。独立子表已只在本机新增；最终后端22196、原前端9084，健康UP/前端200，启动32722结束。

临时人工样例（账号及知识2151/文件506/记录10）真实首次回答→展开→再次草稿刷新恢复→保存子答→最终jar重启→整页刷新对照通过；API确认原文/解释事实/同文幂等/异文拒绝与本人记录#9未写。没有新增模型/Embedding/OSS调用。截图 `target/local-learning/reanswer-20261008/two-answers.jpg`，私有fixture状态清理完成并移除临时口令。

必要helper整改：目录层级失误1/2，启动Node命令发现多结果数组1/2后固定已知二进制；清理首次遇目标库旧FK为NO ACTION，未提交事务，只读查FK后按本次确认chunk/file/knowledge/user顺序清理1/2。这些不是业务测试全绿前被隐藏的失败；未改目标旧FK。临时Vite32672和browser tab2已关闭，本人tab1留在原题空回答框并标交付。响应丢失/账号竞态UI故障注入未跑，后端测试和源码复核不能伪称真实UI故障验收。

交付文档为 [同题再次回答](../learning-reanswers.md)，HANDOFF/backlog/sprint/产品方向/本机说明已同步。工程任务完成，用户本人学习仍待；已有脏改动保留，无commit/push/生产发布。默认回归和临时数据库入口的失败会话88749已结束，保留27/1的前缀键RED日志。

最终9份更新文档链接有效、截图JPEG有效、私有fixture与截图Git忽略、临时账号口令移除，5178监听已停止。默认仓库设置的 `git diff --check` 退出0；一次临时关闭autocrlf的检查将CRLF误报为尾空白，未据此改写全仓库，恢复默认设置后核对通过。真实服务健康UP/主前端200，用户tab1标为交付。
