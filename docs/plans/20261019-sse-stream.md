# SSE-01：流式文本保真

状态：[x] 本机完成。`run_id=sse-fix-20261019`，任务修订1；主控维护本卡和共享交接状态。实施句柄`/root/sse_implement`，派发`sse-implement-01`；复核句柄`/root/sse_investigate_review`，派发`sse-review-01`。只读复核未发现生产实现问题；实施者两次Java纠正执行后由主控接手断言诊断与最终验收，没有重新派发同一实施工作。

## 目标与边界

用户能在普通/Agent流式回答中看到正确的多行文本、空格和代码缩进。已有报告已复现多行只取首行及`Hello world`被拼成`Helloworld`；本轮在剩余额度内先完成这一项。

- 基线：`f1b3c87`加全部前序脏改动，尤其现有取消机制；不得从纯HEAD重建并丢弃未提交实现。
- 采用原生轻量agent，主控单写共享任务状态；只有一个实施者可修改业务文件，其余角色只读。
- 本轮不改数据库、向量、资料、模型配置，不调用项目业务模型，不提交/推送/部署。
- 不强行消费EOF处未结束的SSE残片，不增加自动重连，不重新设计Agent取消或聊天历史。

## 预先编号的验收工作项

1. **S1 委派调查**：定位实际生产/消费协议与可用测试，核对Spring输出对首空格的表达方式。调查通道`/root/sse_investigate_review`，派发`sse-investigate-01`，报告位于本机私有任务目录。
2. **S2 主控契约**：依据证据明确兼容策略、允许文件、边界与验证命令；保存实施前快照。
3. **S3 委派实施**：实现和对应测试为一个任务，先实际RED再GREEN；补相应功能说明，不改共享状态。
4. **S4 委派复核**：由非实施者对照快照检查需求、代码、测试与兼容性，不重复执行整组回归。
5. **S5 主控验收**：统一运行必要整体验证、核对产物，更新待办/交接与委派日志。

首次失败分类后原实施者最多重试一次；再次失败由主控接手诊断，不能通过改名/换模型重复派发。预期RED不计失败。

## S2确认的实现契约

调查证据：普通和Agent两处token均由`ChatController.stream`使用Spring的`data(token)`生成；前端只读首条data并整体trim。Spring不自动补字段冒号后的格式空格，故直接改前端仍会损失原始首空格。

- 服务端：只对两条路径的原始token，每一逻辑行前补一个传输格式空格；CRLF和单独CR统一为LF，保留空行、尾换行、所有正文空格/tab。不改事件名、run/refs/tool/error/stopped载荷和取消生命周期。
- 前端：收集事件内所有data字段，按LF合并；每个字段仅移除冒号后至多一个U+0020，不trim正文。保留现有LF/CRLF分帧及分包处理、精确`[DONE]`哨兵和EOF不完整事件处理，不新增重连机制。
- 完整保真需要本轮前后端配套；历史未补格式空格的token帧按SSE规则解析，不能反推已经与协议格式空格混淆的原始首空格。不引入新事件版本或JSON token协议。
- 允许实施文件：`frontend/src/stores/chat.ts`、`frontend/scripts/test-chat-cancellation.mjs`、`src/main/java/com/yansheng/aiknowledgebase/controller/ChatController.java`、`src/test/java/com/yansheng/aiknowledgebase/ChatRunControllerTest.java`、新增`docs/chat-streaming.md`。其他业务文件发现必要变更时先回报，不扩大范围。
- 共享工作区只有实施者写上述业务/测试/功能文档；主控只写本卡、HANDOFF/backlog/sprint和委派日志。所有既有脏改动保留。
- 实施者专项：真实Pinia受控HTTP测试先RED后GREEN；真实Spring序列化/控制器测试验证两处生产者原始输出与空白/换行，继续运行既有取消用例。测试不能只验证格式化helper的返回字符串。
- 主控最终验收：独立复核后统一运行已审阅Java离线回归、真实Pinia测试及前端build；不与实施者同时运行同一输出目录。不跑真实数据库/供应商/e2e。

## 完成证据

主控最终源码验证：

| 命令/工作目录 | 本次结果 |
| --- | --- |
| 根目录：`python -B -X utf8 scripts/test-offline.py --maven C:\apps\maven\apache-maven-3.9.11\bin\mvn.cmd` | 已审阅Java套件420项，0失败/错误/跳过，退出0；不是实际云服务/数据库/e2e |
| frontend：`node scripts/test-chat-cancellation.mjs` | 7组真实Pinia+受控HTTP通过，退出0，含多行/空白/UTF8分包/控制事件及已有取消行为 |
| frontend：`npm run build` | vue-tsc与Vite通过，退出0；已有Sass/PURE注释警告保留 |

Java新增用例通过实际控制器和Spring MockMvc异步序列化检查普通与Agent两条生产路径；Pinia用例读取实际store，只有HTTP/auth边界受控。实施者记录的原缺陷RED、主控断言诊断的失败和最终GREEN分别保留，不能将探索期间失败改写为一直全绿。

未做真实登录/供应商/UI浏览器联调，未部署、commit或push；完整保真依赖本轮前后端配套。日志、实施前快照及最终哈希保存在本机私有`sse-fix-20261019`任务目录，复核报告为只读代码意见，不代替主控执行的测试。

主控接手记录：实施者两次Java纠正执行后仍缺最终GREEN。主控专项复跑确认2项中1项失败；从Surefire failure元素正文保留tab读取实际wire，发现测试把“tab行”和“空行”误写成两个格式空格，契约应为一个。主控按输入独立推导的字面值纠正该断言，并加强要求`event:token`；生产实现未改。该修正属于S5验收接手，不重新派发实施，不把失败记录删掉；随后完整已审阅套件420项通过。
