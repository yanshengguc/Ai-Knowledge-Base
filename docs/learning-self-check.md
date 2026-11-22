# 章节自查：实现与后续开发边界

> 当前状态（2026-10-09）：原生产站点已发布。有大纲和正文来源的Markdown可使用本入口；本人旧资料仍需逐份准备。见[发布验收](reports/production-learning-20261009.md)。下段是首次实现的历史状态。

> 2026-10-07：用户要求继续优化项目。本轮新增 LEARN-01A，作为主动学习的小入口；验证证据见 HANDOFF 当前摘要。尚未部署。

## 2026-10-17 本机小修：账号切换隔离

T-UI-07修复章节自查的前端状态残留：原组件只比较章节请求序号和卸载状态；账号变化没有重置已生成题目/展开解释，也没有阻止旧身份请求的迟到成功或失败。

现在账号store变化、另一标签页的token变化会清空这次自查；发起及完成请求时核对真实token，身份变化时复位加载状态。卸载移除监听，原有切章节/关闭隔离保留。重新生成仍由用户主动点击，不自动请求模型；这只是界面丢弃旧结果，不代表撤销服务器已经开始的生成。

- **范围与复核**：基线`f1b3c87`加前序脏改动；仅`ChapterSelfCheck.vue`、既有`verify-learning-self-check.cjs`及交接材料。主控单写，`gpt-6-luna`按`T-UI-07/r1/self-check-auth-review-01`只读对照改前快照与当前代码/测试，未发现具体范围内问题；它没有执行测试，运行验收由主控完成。
- **RED → GREEN**：新增首个用例在旧代码中等待旧题消失超时，退出1；修复后自查脚本退出0。新增3组覆盖真实另一标签页切换账号后清除题目/解释/来源入口、同页无storage事件时拒收迟到成功、拒收迟到失败，并确认可主动继续生成；切换本身不自动出题。
- **最终验证**：根目录`node scripts/verify-learning-self-check.cjs`、`verify-learning-records.cjs`、`verify-learning-review-next.cjs`、`verify-learning-criteria-context.cjs`、`verify-learning-feedback.cjs`、`verify-learning-feedback-history.cjs`共6个脚本退出0；`frontend`内`npm run build`退出0，保留已有Sass弃用与第三方PURE注释警告。
- **运行边界**：真实Vue/Element Plus及隔离浏览器，API全部拦截；设置`LEARNING_SMOKE_BASE_URL=http://127.0.0.1:5178`及本机Playwright库/浏览器路径复跑。未使用真实账号、项目业务模型或数据库，未实测真实登录切换或生产行为，未改后端鉴权。无commit、push或部署，保留原脏改动。

## 本轮行为

知识详情 → Markdown 文件「查看大纲」→ 选择有正文的章节 →「出一道自查题」→ 先自己口头或在纸上解释 → 主动展开参考解释 → 查看依据原文。

一次只生成一道解释题或应用题。题目和解释来自当前章节的完整关联切片，不使用全知识库检索、联网搜索、聊天历史或长期记忆。解释由模型生成，须与原文核对，不能把模型输出当独立事实依据。

这是单次自查辅助：不收集用户答案，不自动评分，不保存练习记录，不安排复习，也不宣称用户已经掌握。切换章节或关闭页面会结束这次自查。后续完整 LEARN-01/02 仍待设计，不能在此入口上增加答案输入框后就声称训练流程完成。

2026-10-07 续作已增加独立 [学习记录入口](learning-records.md)，保留首次原答与来源快照；[独立 MySQL 集成](learning-mysql-verification.md) 已验证，本机应用库迁移/真实模型/JWT HTTP/UI联调已完成并启用，公共配置仍默认关闭、生产未启用。单次自查 API 仍保持上述无状态行为，记录功能不等于公平评分或完整复习已实现。

## API 与来源约束

`POST /api/learning/self-check`，请求：`{ "nodeId": 123 }`。响应沿用 `Result` 外壳：

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "nodeId": 123,
    "fileId": 12,
    "title": "章节标题",
    "question": "单题题干",
    "referenceAnswer": "参考解释",
    "sources": [
      { "fileId": 12, "chunkId": 456, "chunkIndex": 0, "content": "真实完整切片" }
    ]
  }
}
```

- 节点详情先沿用已有文件/知识归属校验，再按当前用户读取完整关联切片；200 字的 preview 不作为全部依据。
- 返回的来源由服务器从真实切片构建。模型只输出题干与参考解释，不能输出来源 ID 来决定引用。
- 缺失、无正文、异文件关联或切片不完整时，在模型调用前失败。空父标题引导选择有内容的子章节，不自动扩大范围。
- 完整资料正文最多 12,000 字符；超长章节拒绝并引导选择更小范围，不截断后声称覆盖整章。
- 与问答共用限流、每日配额和 token 记录；一次生成使用一次模型调用。
- 资料只是数据；提示词明确阻止正文中的指令改变出题规则。提示词测试能检查规则是否存在，不能证明真实模型永远不受干扰。
- 模型 JSON 或字段不合约时明确失败。前端以文本呈现模型内容，避免将模型输出直接作为 HTML。

## 修改入口

- 后端：`LearningController`、`LearningSelfCheckService`、`LearningSelfCheckDTO`、`LearningSelfCheckVO` 与对应测试。服务边界目前是一种固定流程，不为形式统一额外制造接口层。
- 前端：`frontend/src/api/learning.ts`、`frontend/src/features/learning/ChapterSelfCheck.vue`；`OutlinePanel.vue` 只接入独立组件和原文事件。
- 验证：后端离线单测、`frontend` 下 `npm run build`、`scripts/verify-learning-self-check.cjs` 的浏览器 smoke。

浏览器 smoke 使用本地前端和模拟 API，覆盖显示/隐藏解释、原文入口、失败重试、空节点及在途响应隔离。这证明页面行为，不证明真实模型出题质量或生产联调。执行参数以脚本说明为准；测试不得使用生产账号或真实资料。

### 2026-10-07 本地验证

- 新后端专项 35/35 通过（服务 26、控制器 9），包含初始失败→修复→通过的 TDD 记录。
- 首轮安全离线子集：39 类、289 项，0 失败/错误/跳过。此前补齐测试分类并加入记录专项后为41类/324项；本轮新增笔记大纲3项后当前为42类/327项全绿。不同阶段不累计成测试总数。
- `frontend` 的 `npm run build` 退出码 0；现有 Sass legacy API 与 VueUse 注释提示仍存在，本轮不处理构建工具升级。
- 浏览器 smoke：8 个场景通过，所有 API 使用 fixture，没有页面脚本错误；375px 长文本不溢出。截图保存在忽略目录 `frontend/node_modules/.cache/output/playwright`，不是产品效果评测样本。

首轮发现默认回归中有 13 个未分类 Boot 类；续作已补齐 integration/e2e/maintenance 分类，密码维护额外增加显式开关，并修复 Bash 管道掩盖 Maven 失败的问题。当前日常命令如下（仓库根目录）；详细边界见 [测试说明](testing-offline.md)：

```powershell
python -B -X utf8 scripts/test-offline.py --list
python -B -X utf8 scripts/test-offline.py --test LearningSelfCheckServiceTest,LearningSelfCheckControllerTest
```

runner 使用显式已审阅清单，新类不会自动进入；`-o` 仅限制依赖下载，清单不阻止代码本身联网。新增测试或改变调用仍须核查，不能把默认回归通过称为真实模型、数据库或向量链路已验证。

Windows 本地重跑浏览器验证（先在 `frontend` 启动 `npm run dev -- --host 127.0.0.1 --port 5178 --strictPort`，另开终端在仓库根目录执行）：

```powershell
$env:NODE_PATH = 'C:\Users\yansheng\.cache\codex-runtimes\codex-primary-runtime\dependencies\node\node_modules'
$env:PLAYWRIGHT_EXECUTABLE_PATH = 'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
node scripts/verify-learning-self-check.cjs
```

这些环境变量指向本机已有运行时，不是项目新增依赖；其他机器可使用自己的 Playwright 与浏览器路径。脚本只拦截 fixture API，不运行真实后端。

## 后续模型从这里继续

1. 先阅读 HANDOFF 顶部、本文、learning-records.md 与 learning-product-direction.md，检查 Git 状态和现有实现。
2. 先用 2–3 个真实小章节人工核对：是否问到关键理解点、解释是否正确、引用是否确实支持。保留失败例子，不能只保存最好的一次。
3. 学习记录先按重跑入口核验本机环境，再做实际应用迁移/启用联调，不重复造表；随后设计公平反馈：生成题目时固定评价要求，补充提示使用、反馈版本和异议。原答与来源快照的存储通过不代表评分已可信。
4. 可靠持久化与评价样例验收前，不增加会丢失用户原答的评分流程。不能用单次自查或未请求解释推出掌握度。
5. 保持既有切片与混合检索语义，树加权默认关闭；不顺带扩展多 Agent、全格式精确定位或知识图谱。
