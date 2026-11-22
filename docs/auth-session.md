# 认证会话与异步操作

本次修复把浏览器页面内的认证上下文定义为 token 加内存代次。同 token 重新登录也属于新上下文。沿用 `akb_token`、`akb_username` 和现有用户 store 字段/动作，不改变后端协议；不新增跨标签同步。

`utils/auth.ts` 提供上下文快照、有效性检查和变更订阅。显式设置/清理 token 推进代次，清理旧用户名并通知用户 store 同步身份。登录尝试也推进内存代次，使较早匿名尝试的失败无法终止较新的尝试；取消只使仍归自己的上下文失效。

共享 Axios 请求拦截器在绑定 Authorization 时同步捕获上下文。响应层在解包成功 JSON/Blob、清理 401 或显示全局错误之前核对它；失效结果拒绝为 Axios `CanceledError`，可用 `axios.isCancel` 识别。不会成功返回 `undefined`，不会自动重发，也不承诺取消后端已经接受的副作用。没有请求配置的非标准异常无法证明会话归属，仍按普通错误处理。

当前会话保持成功解包、错误提示和 401 跳登录。认证清理通过订阅同时清 Pinia 的 token/id/username/admin，避免只清存储。旧导出 Blob 在到达 List 的下载续体前被取消；List 页面及下载格式无需改动。

用户档案按上下文及请求序号提交，最后发起的同会话档案读取有效。新会话先清旧档案；当前普通失败保留原非管理员降级，当前 401 则清认证。登录动作在档案完成后再次核对，避免 `/me` 401 后仍报告登录成功。

登录页在表单校验前锁定，校验、POST、档案等待期间重复回车不会叠加提交。卸载通过本次尝试的 AbortSignal 连接 store：旧动作不写 token，不显示成功或导航；档案等待期间离开会回滚仍属于自己的待完成会话。store 也保护直接并发调用，以最后有效尝试为准。正常成功动作结束后解除取消监听，因此成功导航卸载不会撤销已建立的登录。单参数 `login(dto)` 保持可用，可选第二参数为 `{ signal }`。

Layout 退出在等待聊天停止前捕获上下文，返回成功/失败时同时核对组件存活和上下文。旧退出不能清新账号聊天/认证、跳登录或弹提示。当前停止成功或失败仍保留原语义，聊天 SSE 与停止协议未修改。

## 离线验证

新逻辑专项直接编译实际 auth/request/user 模块与 Login/List/Layout SFC，使用真实 Axios、Pinia、Vue，只替换网络、存储、导航、UI 和下载边界：

```powershell
$env:AUTH_SESSION_OUTPUT_DIR='C:/absolute/current-run/compiled'
node frontend/scripts/test-auth-session.mjs
```

输出目录放本次 run。`AUTH_SESSION_SOURCE_BEFORE` 是仅供原字节基线回放的可选诊断输入，正常验证应清除此变量，使用当前源码；无需交换或覆盖源码。

浏览器专项须先启动经过审阅的隔离 Vite：`configFile:false`、空 `envDir`、无代理、`127.0.0.1`、独立缓存及 `dts:false`。勿运行会加载默认 `.env` 或连接真实后端的入口。

```powershell
$env:NODE_PATH='C:/absolute/installed/node_modules'
$env:LEARNING_SMOKE_BASE_URL='http://127.0.0.1:5191'
$env:PLAYWRIGHT_OUTPUT_DIR='C:/absolute/current-run/browser'
$env:PLAYWRIGHT_EXECUTABLE_PATH='C:/Program Files/Google/Chrome/Application/chrome.exe'
node scripts/verify-auth-session.cjs
```

脚本在桌面和 375px 手机执行真实登录、账号菜单退出、重复回车及离开登录页。所有 API 均同源合成，外域/未知接口中止，service workers 禁用。结果包含源码 SHA、请求、截图及浏览器关闭状态；刻意合成 HTTP 401 所产生的 Chrome 资源诊断单独记录，其他 console/page error 必须为空。运行者关闭自有 Vite。

本轮在 stage 完成，原仓库保持只读；是否已同步由主控交接说明。完整旧回归、隔离构建和独立复核由主控统一执行，不代表真实账号、数据库或服务验收。

已知残余：`FilePreview.vue` 的 `load` catch 只比较本地请求序号，未区分 `CanceledError` 或组件卸载。若退出前预览请求迟到，共享层取消它后，旧消费者仍可能自行显示“加载失败”。本轮不修改该消费者，不声称所有业务页面的提示均静默。
