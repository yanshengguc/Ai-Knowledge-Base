# 用户打断聊天与 Agent（2026-10-07）

## 当前实现

此前「停止生成」只断开浏览器 fetch，后端模型订阅、Agent循环和历史写入没有收到取消信号。按用户要求参考主流 Agent，本轮增加每轮 ChatRun、本人取消接口、连接生命周期取消及旧任务写入隔离。

生成中可点「停止生成」；也可继续输入纠正意见并按 Enter，先等待旧轮取消确认再发送新轮。保留已显示的内容；后端保存收到的部分回答并附 `[用户已停止生成]`，刷新历史可辨认未完成回答。「重新生成」是重新检索/调用模型，不是从上次工具断点恢复。

## 协议与边界

1. `POST /api/chat/runs` 先预留本人 `runId`，不调用模型，单独限流每分钟10次。同一用户只有当前一轮，预留新轮先取消旧轮，因此同账号另一标签页也会受影响。
2. `POST /api/chat/stream` 带该ID；省略ID仍可由服务器创建。消息/聊天限流/每日配额校验后，先返回SSE，再由后台执行检索/Agent。SSE增加 `run` 和 `stopped` 事件，客户端按事件名处理，不能当正文。
3. `POST /api/chat/runs/{runId}/cancel` 只查当前登录用户，重复取消幂等。未知/过期/其他用户的ID返回 `not_found`，无其他用户副作用或存在性泄露。预留/取消HTTP各有15秒超时，不共享SSE的AbortSignal；取消未确认时保持停止入口，不把旧任务当已停止。
4. SSE completion/error/timeout、发送失败传播取消。10秒心跳帮助发现没有token的断连，不能承诺瞬时检测。预留和运行受 `chat.sse-timeout-ms` 总寿命约束（默认5分钟，从预留起算）。
5. 普通流在subscribe前注册取消钩子，取消Reactor subscriber并唤醒等待线程；Agent在模型/每个工具调用前后检查取消，取消Future并请求线程中断。取消不当作工具失败交给模型继续自愈。
6. 取消与部分答案快照/历史写入通过ChatRun同步边界排序；新轮创建等待旧轮取消钩子结束。清空先取消再删除历史，旧token不能重新填回历史。后台恢复JWT用户上下文，并在finally清理，避免异步检索失去用户隔离。
7. 完成/停止清理心跳；注册表最多512个用户槽，工作池4核心/最多8线程、队列32，满载拒绝，不在HTTP线程执行长任务。到期清理槽位，应用关闭取消任务和关闭自己的线程池。

## 尚未实现与实际限制

- 单进程内存任务，不是持久化工作流；重启没有工具断点、审批状态或恢复队列，多实例需要独立设计取消路由/共享状态。
- 已执行动作、已开始的不可取消外部请求/记忆写入可能完成，取消无法撤销。当前工具主要是检索/追溯/统计/时间/联网查询，没有新增写文件、删除或发消息的工具。
- 线程中断尽力停止；检查防止后续编排继续，供应商是否立刻停止计算/计费取决于其接口，不能承诺费用归零。取消前未收到usage时，不伪造零费用或精确用量。
- 已取消生成不再发起完成后的长期记忆写入；已经开始的记忆写入不保证撤销。本机学习模式仍停用长期记忆。
- 当前纠正是停止旧轮再发新轮，未实现不中断执行的消息队列、同轮steering、暂停恢复或副作用补偿。旧同步 `POST /api/chat` ask入口未新增取消协议。

## 验证与后续模型执行

首批测试先复现：预先中断仍调模型、首个工具中断后仍执行下个工具、流中断保存完整回答、Controller等待Agent执行完才返回。前端先复现只abort未通知后端、预留前停止竞态、异常EOF被当完成、停止事件混入正文，再实施修复。

- `mvn -o test`：343项、0失败/错误/跳过（此前327项，本轮新增16项）；4个新增类已审阅并加入离线runner。真实循环/工具适配、Reactor流、JWT与standalone MVC，外部模型/存储边界替身，不是供应商停算实测。
- `node frontend/scripts/test-chat-cancellation.mjs`：真实Pinia store配可控fetch，6场景通过（包含取消HTTP超时仍可重试）；需现有frontend/node_modules，未新增依赖。
- 前端 `npm run build` 通过；已有Sass/Rollup依赖警告仍存在。Python专项66项通过。无DDL/迁移变更，无commit/push/生产发布。
- 本机新jar已重启，健康UP/前端200；真实注册/登录的独立账号验证匿名拒绝、预留/重复取消、普通与Agent取消后不能启动、清空后ID找不到，token_usage行数为0，测试账号已定向清理。该验收不启动模型。首轮验收脚本的MySQL快照读导致查不到刚注册账号，已改为autocommit并清理遗留账号后完整通过。
- 独立Playwright会话以受控API验证停止按钮恢复发送入口、输入纠正后停止旧轮并收到新回答，旧回答未显示。它是浏览器fixture，不是供应商实测；截图在忽略的frontend/node_modules/.cache/output/playwright内。

改取消逻辑优先复查：断连、首token前停止、跨账号、重复停止、清空后迟到token、新轮上下文和实际已执行动作。不要只断fetch或把maxSteps当用户取消。新写入型工具要独立设计幂等、确认边界和补偿，不宣传「取消即回滚」。

## 官方参考

- [OpenAI Agents SDK：Stop a stream and continue the same turn](https://openai.github.io/openai-agents-js/guides/streaming/#stop-a-stream-and-continue-the-same-turn)：传播abort/cancel并等待收尾，未完成run与正常完成不同，续跑需要RunState。本项目采用这些原则，没有接入该SDK或实现断点恢复。
- [Claude Agent SDK：Streaming Input](https://code.claude.com/docs/en/agent-sdk/streaming-vs-single-mode)：交互会话支持打断和顺序处理输入。本轮仅停止再发送，不把完整会话/队列能力记作交付。
