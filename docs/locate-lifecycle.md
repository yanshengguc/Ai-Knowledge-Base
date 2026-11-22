# 关闭定位后重新查询

知识正文与聊天历史中的“在知识库定位”保留当前选区查询、命中片段高亮和查看原文。关闭尚未返回的结果框后，可以立即选择另一段文本重新查询，不再等待旧请求完成或超时。

每次被接受的定位有独立的操作身份、原始查询快照、认证上下文和 AbortController。关闭的 model 变化同步结束操作、取消所属 HTTP 请求，并清 query/hits/loading；卸载和显式认证 set/clear（包括相同 token 的新代次）也会清理，卸载解除订阅。未通知的认证代次变化在所属请求结算时同样结束结果框和 spinner。

取消与本地归属核对共同生效：旧成功、空结果、错误和 finally 都不能改新查询或显示旧提示，即使响应已经由共享 Axios 层解包。仍在加载的当前结果框内重复调用不叠加请求；空白查询不发请求、不打断已有定位。关闭后相同文本也算新的明确查询，没有自动重发或排队。

`locateChunks(query, topK?, signal?)` 仅增加可选第三参数，旧一/二参调用、检索 POST URL、body 和返回类型不变。关闭只取消本定位拥有的 HTTP 请求，不取消其他定位消费者或 FilePreview 的读取；不承诺撤销服务端已经开始的检索、Embedding、缓存或成本。

正常当前命中仍展示截断片段及文本高亮，当前空结果关闭并提示一次；当前真实错误和业务/HTTP 401 继续由共享层提示、清认证或导航。取消不显示“未找到”，不留下永久加载。

只有存活、当前可见、已经完成的当前命中能打开原文，转发原 fileId/fileName/content 和本次 query。结果框和 FilePreview 仍是独立兄弟层级；关闭预览可返回结果列表，关闭定位不联动关闭已打开的预览。没有修改父页、选区实现、共享 auth/request、预览或后端。

## 本机专项

逻辑专项编译实际定位面板的 script 与 template，使用真实 Vue model 关闭事件及实际 auth/request/knowledge/highlight、Axios，只替换网络/存储/router/UI 和独立预览边界。

```powershell
$env:LOCATE_LIFECYCLE_OUTPUT_DIR='C:/absolute/current-run/compiled'
node frontend/scripts/test-locate-lifecycle.mjs
```

可选 `LOCATE_LIFECYCLE_SOURCE_BEFORE` 仅供原字节回放，正常验证清除此变量、读取当前源；输出放本次 run，不交换源码。脚本 finally 清理自己的编译模块。

浏览器专项使用已审阅的独立 Vite：configFile:false、空 envDir、独立前缀/cache/dist、无 proxy、dts:false，仅绑定 127.0.0.1；勿使用加载默认 .env 的业务入口。

```powershell
$env:NODE_PATH='C:/absolute/installed/node_modules'
$env:LEARNING_SMOKE_BASE_URL='http://127.0.0.1:5194'
$env:PLAYWRIGHT_OUTPUT_DIR='C:/absolute/current-run/browser'
$env:PLAYWRIGHT_EXECUTABLE_PATH='C:/Program Files/Google/Chrome/Application/chrome.exe'
node scripts/verify-locate-lifecycle.cjs
```

桌面与375px专项通过真实 Detail/Chat 历史选区、关闭/重查、命中“查看原文”和历史导航；全部 API 同源合成，外域及未知接口中止，service workers 禁用。预期 HTTP abort 精确绑定所属 Request，其他错误仍失败。结果保存源 SHA、请求、截图和关闭状态；运行者负责停止自有 Vite。

当前实现先在 stage 验证；独立复核、全组回归与原仓同步状态由主控交接，不等同真实账户、数据库、检索供应商或线上验证。
