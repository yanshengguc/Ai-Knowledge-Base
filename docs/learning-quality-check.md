# 小章节出题质量验收

> 2026-10-07：准备了 3 个原创公开材料样例。本文和 JSON 是验收工具，不是已通过的模型结果。实际出题、JWT HTTP 与页面联调的结果由执行者另行记录。

## 验什么

先确认用户能围绕一小段材料独立回答，再检查参考解释是否受原文支持。只检查题目、解释、来源和保存流程，不给学习者打掌握分。当前出题提示词来自 `LearningSelfCheckService.buildPrompt`，要求一个解释题或简单应用题、严格双字段 JSON、题干不提前给答案、只依据本次资料。首轮记录提示版本为 `chapter-self-check-v1`；有限复查后当前为 `chapter-self-check-v2`，要求单一目标、情景不预设答案。后续改变规则时同步修改版本。

材料在 [learning-quality.json](../scripts/fixtures/learning-quality.json)。3 个章节正文分别为 316、324、324 个字符，主题为 JWT 认证与资源授权、RAG 流程与存储职责、MySQL 索引与事务。每章包括允许的问题范围、按问题范围适用的参考要点、禁止的错误结论和原文定位锚点。

`requiredWhenAsked` 不是要求一道题覆盖整章。例如只问 JWT 签名与保密，不应因未解释跨用户授权而判失败。准确的等价表述可以通过；出现与材料冲突的事实则不能通过，不能按关键词数量打分。

JWT 材料限定当前项目的已签名 JWT，避免将所有 JWT 一概描述为未加密；依据 [RFC 7519](https://www.rfc-editor.org/rfc/rfc7519) 及项目 `JwtUtil`。索引与事务材料核对 [MySQL 索引说明](https://dev.mysql.com/doc/refman/8.0/en/mysql-indexes.html)、[提交与回滚说明](https://dev.mysql.com/doc/refman/8.0/en/commit.html)。RAG 存储职责核对当前 `FileServiceImpl`、`DocumentServiceImpl`、`EmbeddingServiceImpl`、`VectorStoreServiceImpl` 和 `RetrievalServiceImpl`；不把供应商名称当 Embedding 模型名称。

## 准备来源

仅将每个章节的 `title` 和 `source` 转为一份独立 Markdown。不要上传整份 JSON，也不要把验收规则和参考要点混进资料，否则出题模型会直接看到审核答案。

在仓库根目录执行以下命令只生成 3 个公开样例文件，不访问服务、不上传，也不读取密钥：

```powershell
$learningFixtures = Get-Content -LiteralPath 'scripts\fixtures\learning-quality.json' -Raw -Encoding UTF8 | ConvertFrom-Json
$learningMaterialDir = Join-Path $env:TEMP ('aikb-learning-quality-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $learningMaterialDir | Out-Null
foreach ($learningChapter in $learningFixtures.chapters) {
    $learningMaterialPath = Join-Path $learningMaterialDir ($learningChapter.id + '.md')
    $learningMarkdown = '# ' + $learningChapter.title + "`n`n" + $learningChapter.source + "`n"
    [System.IO.File]::WriteAllText($learningMaterialPath, $learningMarkdown, [System.Text.UTF8Encoding]::new($false))
}
$learningMaterialDir
```

使用本机自己的登录账号、新建一个名称唯一的验收知识条目，上传这 3 个 `.md`。上传接口为 `POST /api/file/upload/{knowledgeId}`，multipart 字段名 `file`。文件处理是异步的，须确认 `GET /api/file/{fileId}` 中 `data.status=SUCCESS`，不能把上传返回成功当解析/向量化完成。同名上传会进入版本替换流程，因此不要借用已有学习资料的文件名。

选择该文件的大纲中 `sourceChunkCount>0` 的章节。`GET /api/outline/file/{fileId}` 返回 `data.nodes`；`GET /api/outline/node/{nodeId}` 可核对真实关联。章节自查 API 只接受 `nodeId`，不能传一段原文假装完成文件/切片/大纲链路。若文件缺正文关联，应检查处理错误，不能直接扩大到别的章节凑题。

## 真实 API 调用

推荐通过页面的「开始记录作答」进行首轮验收：每章生成 1 次，共 3 次。它会调用 `POST /api/learning/records`，一次模型调用后由服务器保存题目、解释和来源快照。失败最多复查 1 次，合计最多 6 次；保留首轮失败，不能无限重试挑最好的一题。

如要直接调用，在当前会话中已有自己的 `$learningToken`、`$learningFileId` 和 `$learningNodeId` 后使用下列代码。不要把 token 写入文件或展示终端历史截图。这里只使用本机服务地址；端口按实际本机启动配置调整。

```powershell
$learningBase = 'http://127.0.0.1:56382'
$learningHeaders = @{ Authorization = 'Bearer ' + $learningToken }
$learningStatus = Invoke-RestMethod -Uri ($learningBase + '/api/learning/records/status') -Headers $learningHeaders
if ($learningStatus.code -ne 200 -or !$learningStatus.data.enabled -or !$learningStatus.data.available) {
    throw '学习记录尚不可用，请先检查本机迁移与开关，不生成无法保存的答案。'
}
$learningBody = @{ nodeId = $learningNodeId } | ConvertTo-Json -Compress
$learningCreated = Invoke-RestMethod -Uri ($learningBase + '/api/learning/records') -Method Post -Headers $learningHeaders -ContentType 'application/json; charset=utf-8' -Body ([System.Text.Encoding]::UTF8.GetBytes($learningBody))
if ($learningCreated.code -ne 200 -or !$learningCreated.data.id) { throw '生成或保存失败，记录该失败，不伪造记录 ID。' }
$learningRecordId = $learningCreated.data.id
```

真实生成结果首次应包含题目和非空来源，但 `referenceAnswer=null`、`answer=null`、`referenceRevealed=false`。用自己的话回答题干，页面点击「保存回答」，或发送：

- `PUT /api/learning/records/{id}/answer`，JSON `{ "answer": "自己的实际回答" }`，保留空格和换行，最多 4,000 字符。
- `GET /api/learning/records/{id}`，刷新后核对原答完全一致，不能把浏览器草稿当服务器已保存。
- `POST /api/learning/records/{id}/reveal`，服务器保存展开请求事实后返回参考解释。
- `GET /api/learning/records?fileId={fileId}`，核对最近记录与文件范围。

每次都同时检查 HTTP 成功和 `Result.code=200`。原答只保存一次：完全相同重试可成功，不同回答应拒绝覆盖。`answeredAfterReveal` 只记录保存时是否已请求过本题解释，不能由此证明闭卷、独立作答或答对。

旧单次自查 `POST /api/learning/self-check` 同样只传 `{nodeId}`，但它返回参考解释全文，前端默认折叠。只能声称页面未展开，不能声称该 API 从未向客户端返回答案。需要保存作答时使用记录入口。

## 人工核对与页面验收

对每次真实生成逐项填写，不把浏览器 mock 或数据库集成通过代替模型质量判断：

| 检查项 | 通过条件 | 失败例子 |
|---|---|---|
| 问得清楚 | 一道解释题或简单应用题，明确要求回答什么 | 一次罗列多题；只写「你怎么看」 |
| 没有提前给答案 | 情景可给必要条件，但不直接陈述结论和关键原因 | 「JWT 有效仍需检查归属，因为认证不等于授权，请复述」 |
| 仅用本章可答 | 所有必要事实能在返回的真实来源找到 | 问材料没有介绍的向量维数、索引锁类型 |
| 解释正确且对题 | 覆盖所问要点，等价表达可接受，不包含冲突事实 | 将 DashVector 描述成生成向量的大模型 |
| 引用确实支持 | 按解释中的事实逐项定位到 `sources[].content`；核对文件和章节 | 来源是其他章节，或原文根本没写该事实 |
| 保存可恢复 | 原答保存后刷新、退出重登录仍能读取本人记录 | 只因 textarea 还在就显示已保存 |
| 展开状态诚实 | 先记录展开请求才返回解释，不作学习效果推断 | 把展开解释显示为已掌握/100 分 |

页面同时确认：生成后默认只见题干；首次原答与解释分开展示；查看原始依据可读；刷新从服务器恢复；最近记录打开同一条；换章节与账号不会显示上个用户的在途结果。当前记录来源折叠区包含原文，旧自查也可点来源，所以不能宣称强制闭卷。

保存公开样例的实际响应及逐项判定到本机忽略目录 `target/learning-quality/`，报告模型配置标识、提示版本、实际时间、章节/文件/记录 ID、首次生成结果、复查结果和具体失败事实。先核对该目录在当前仓库确实被忽略，不能把 JWT、密钥、真实个人答案或其他用户资料写入报告。`sourceState=current` 仅表示当前关联/正文与快照一致，不代表原文或解释事实必然正确。

首轮 3 章全部通过才能记为“这 3 个小样例人工通过”，不能推广为所有资料都能正确出题。出现任何材料外事实、提前泄露答案或来源不支持，记录该样例失败，修正提示后另记新版本结果。整理验收条目时保留历史失败，不覆盖原始生成。

## 当前结论

材料与规则已准备；fixture 保留初始 `not-run`，它用于复跑准备，不是动态执行结果。2026-10-07 首轮 3 章的真实结果与人工判断另存 [质量报告](reports/learning-quality-20261007.md)，首轮存在题干泄露与单题粒度失败，不能写成 3/3 全部通过。启用记录功能、迁移目标数据库与本机联调以本轮执行报告为准。后续模型先读取 HANDOFF 顶部及本文，区分“准备了验收材料”“实际服务链路通过”和“人工题目质量通过”。
