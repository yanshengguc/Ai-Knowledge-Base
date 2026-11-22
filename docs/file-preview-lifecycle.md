# 文件预览请求生命周期

FilePreview 常驻于文件列表、树、图谱和来源面板；抽屉的 `destroy-on-close` 只销毁内部视图。预览本身需要在关闭时立即停止所属读取，避免旧请求随后弹提示或写入状态。

每次有效打开或重试拥有独立的 AbortController、请求序号、文件 ID 和认证上下文。有效性同时要求组件存活、预览可见、操作仍为当前、文件一致且认证上下文未变。关闭、打开另一文件、重开同一文件、卸载和显式认证 set/clear 都取消旧 GET、清正文/失败/定位状态。认证变化关闭预览，不自动刷新或下载；同 token 的新认证代次也会失效。卸载解除认证订阅并清理高亮闪烁定时器。

`getFileContent(id, signal?)` 保留单参数调用、原 URL 和返回类型，只将可选 AbortSignal 传给 Axios。取消仅影响本预览所属请求。共享层原有取消处理会在错误提示前识别它，因此关闭/换文件后的旧真实错误也不会先弹共享提示。组件仍守护成功、catch、finally 和 `nextTick` 后的定位，避免只依靠网络取消。

Axios 取消不会显示预览失败，loading 不悬挂。旧 finally 不能解锁新加载。关闭后 retry、卸载后 open/retry 无效；存活组件关闭后仍能正常 open。loading 期间重复 retry 不叠加 GET。

当前真实错误仍显示失败面板并提供重试，重试创建新请求并保留首次失败前的待定位入参。Markdown、空字符串正文、content=null 不支持、原文高亮、未命中片段降级，以及文件名和半/全屏偏好保持原行为。当前 401 仍由共享层清认证、跳登录并提示；预览随后关闭，不再额外误报加载失败。

不改共享 auth/request 或所有父页；不声称其他业务页面的 catch 提示已处理。取消不承诺撤销远端已经发生的操作，本次请求只是内容 GET。没有上传、重建、模型或 OSS 直连。

## 本机专项

直接编译实际 FilePreview SFC 与 auth/request/knowledge 模块，使用真实 Vue 生命周期和 Axios custom adapter；只替换网络、存储、导航、UI 和 DOM 渲染边界。定位的真实渲染另由浏览器验证。

```powershell
$env:FILE_PREVIEW_OUTPUT_DIR='C:/absolute/current-run/compiled'
node frontend/scripts/test-file-preview.mjs
```

可选 `FILE_PREVIEW_SOURCE_BEFORE` 仅用于原字节基线回放，正常回归清除此变量并读当前源。编译产物应放当前 run，脚本 finally 清自有临时模块；不交换源码。

浏览器专项须使用审阅过的隔离 Vite：空 envDir、configFile:false、无代理、独立缓存、dts:false、只监听 127.0.0.1，勿用加载默认 `.env` 的业务入口。

```powershell
$env:NODE_PATH='C:/absolute/installed/node_modules'
$env:LEARNING_SMOKE_BASE_URL='http://127.0.0.1:5192'
$env:PLAYWRIGHT_OUTPUT_DIR='C:/absolute/current-run/browser'
$env:PLAYWRIGHT_EXECUTABLE_PATH='C:/Program Files/Google/Chrome/Application/chrome.exe'
node scripts/verify-file-preview.cjs
```

脚本在桌面和 375px 手机通过实际文件行、抽屉关闭/Esc、历史导航、重试按钮和选中文本来源定位操作。全部 API 同源合成，未知接口和外域中止，service workers 禁用。结果保存源码 SHA、请求、预期请求取消、截图和浏览器关闭状态；运行者负责关闭自有 Vite。

当前改动先在 stage 完成；原仓库同步、独立复核和全组回归由主控处理，不代表真实账号、数据库或远端服务验收。
