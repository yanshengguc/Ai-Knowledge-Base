# 文件面板请求生命周期

知识详情中的大纲重建和文件上传在等待响应时，用户仍可关闭面板、离开页面或切换账号。每次打开大纲、每次开始上传都有独立上下文；失效操作的迟到响应不再改变新操作的页面状态。

## 大纲面板

`OutlinePanel.vue` 每次 `open` 都创建新会话，关闭、卸载和账号 token 变化使旧会话失效。即使关闭后重新打开同一个文件，旧确认框和重建响应也不能继续刷新树、清除新章节、显示组件成功消息或解除新重建的锁。当前会话中，树和章节仍使用各自的请求序号，以最后一次请求为准。

重建按钮从等待确认起锁定，避免重复确认和 POST。取消后可以再次操作。已经提交给后端的重建不因关闭而撤销，也不会自动重发。

## 上传面板

`FileUploadPanel.vue` 把上传、进度回调和后续 GET 轮询绑定到组件存活状态、知识 ID、账号 token 和本次操作。卸载、知识或账号变化、相关 `resetIf` 或新的合法文件选择都会清理定时器并使旧任务失效。迟到结果不能启动新的轮询、更新新任务状态、发组件消息或完成事件；旧 `finally` 也不能解除新上传的锁。

正常流程保留格式及 20MB 校验、受理后 PROCESSING、2 秒轮询、网络失败退避、3 次失败暂停和 5 分钟超时。手动恢复只执行 GET；终态只发一次 `file-processed`。未知上传结果不会自动重发 POST。

这些守卫忽略已发请求的迟到结果，不撤销后端已经接受的上传/重建。共享 Axios 拦截器的全局错误提示和 401 策略保持现有行为；本文不保证全局提示被抑制。

## 本机回归

只需已安装的前端依赖，无数据库、OSS 或真实后端：

```powershell
$env:FILE_LIFECYCLE_OUTPUT_DIR='C:/absolute/path/to/current-run/compiled'
node frontend/scripts/test-file-lifecycle.mjs
```

逻辑回归直接编译并挂载实际 Vue SFC，仅替换 API、账号和 UI 边界，使用可控 Promise 和定时器。覆盖跨文件及同文件重开、确认/树/章节迟到响应、重复操作、卸载/知识/账号变化、上传进度和轮询，以及正常取消、完成、失败上限与恢复。

真实浏览器专项使用单独启动的隔离 Vite。必须采用 `configFile:false`、空 `envDir`、无代理、只监听 `127.0.0.1`、独立缓存目录且不生成声明文件。不要通过默认开发入口加载 `.env` 或代理到业务后端。

```powershell
$env:NODE_PATH='C:/absolute/path/to/installed/node_modules'
$env:LEARNING_SMOKE_BASE_URL='http://127.0.0.1:5190'
$env:PLAYWRIGHT_EXECUTABLE_PATH='C:/Program Files/Google/Chrome/Application/chrome.exe'
$env:PLAYWRIGHT_OUTPUT_DIR='C:/absolute/path/to/current-run/browser'
node scripts/verify-file-lifecycle.cjs
```

浏览器专项在桌面及 375px 手机执行实际按钮与导航流程。全部 API 由同源合成夹具处理，未知 API 和外域请求记录并中止；保存截图、源码 SHA256、请求计数和浏览器关闭结果。运行者应在结束后关闭自有 Vite；完整项目回归与独立复核由主控统一执行。
