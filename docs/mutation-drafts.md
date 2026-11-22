# 保存结果与新草稿

知识编辑和新建笔记保留输入可编辑、取消/X/Esc 可关闭。请求等待期间继续输入或关闭重开后，旧成功不会再关闭、清空或提示新草稿已经保存。

每个驻留弹窗同时区分三种状态：未决写锁、打开会话、提交时的原始字段快照。写锁在任何 await 前占用，关闭重开不解锁；待旧操作结束后，只释放自己持有的锁。这样新草稿可以继续编辑，但不会并发叠加同实例的 PUT/POST。没有新增写请求取消、自动重试或跨实例排序协议，不承诺关闭会撤销已发写入。

提交捕获知识 ID、认证上下文及原始字段，后续 API 使用此快照。编辑校验期间关闭、目标/认证变化或卸载会阻止新发 PUT；校验失败正常处理并允许重试。当前真实写失败保留草稿，解除锁，后续由用户明确再提交。

完成时，只有组件存活、目标/认证匹配且仍是同一次打开和同样的原始字段，才显示成功并关闭。若已继续输入或重开，旧成功只允许同目标/认证的数据事件刷新已保存视图，不完成新草稿。把字段改回提交快照时仍可正常完成。Note 的原始带空白标题与发送时 trim 的标题分开比较；Edit 的空分类与 JSON 中省略字段也分开比较。正文空白保真。

显式认证 set/clear（含相同 token 的新代次）、目标变化和卸载终止旧 UI 归属。认证订阅负责及时关闭；共享请求层原本就会取消旧认证响应，不能把这项已有保护归功于本轮。共享层对同认证真实错误的提示不改，不声称所有旧写错误静默。

`saved` 背景详情刷新与首次加载分开：背景成功更新已保存详情，不重初始化同 ID 的当前编辑；失败保留已加载详情和草稿，仍显示共享请求错误。首次或路由加载失败继续显示原失败面板和重试入口。`created` 继续刷新文件列表。数据刷新不代表新草稿已经保存。

## 本机验证

逻辑专项编译实际 Edit/Note/Detail 的模板与 script-setup，使用真实 Vue 父级 props/v-model、Axios、auth/request/API；只替换网络、存储、导航、表单校验、UI 和无关子组件边界。

```powershell
$env:MUTATION_DRAFT_OUTPUT_DIR='C:/absolute/current-run/compiled'
node frontend/scripts/test-mutation-drafts.mjs
```

可选 `MUTATION_DRAFT_SOURCE_BEFORE` 仅用于原字节回放，正常回归清除此变量并读取当前源。编译产物放当前 run，脚本 finally 清理自有临时模块，不交换源码。

浏览器专项应先启动审阅过的隔离 Vite：空 envDir、configFile:false、无代理、独立缓存、dts:false、仅监听 127.0.0.1，不加载默认 `.env` 或连接真实后端。

```powershell
$env:NODE_PATH='C:/absolute/installed/node_modules'
$env:LEARNING_SMOKE_BASE_URL='http://127.0.0.1:5193'
$env:PLAYWRIGHT_OUTPUT_DIR='C:/absolute/current-run/browser'
$env:PLAYWRIGHT_EXECUTABLE_PATH='C:/Program Files/Google/Chrome/Application/chrome.exe'
node scripts/verify-mutation-drafts.cjs
```

桌面及 375px 检查实际输入、保存、新草稿保留、随后显式提交和背景刷新失败；结果保存请求 body、源码 SHA、截图与关闭状态。API 全部同源合成，未知接口和外域中止，service workers 禁用，不创建真实知识/笔记、不连接模型、向量、数据库或 OSS。运行者关闭自有 Vite。

当前改动先在 stage 完成；同步、独立复核与完整旧回归由主控负责。本轮不修定位查询关闭/重开问题，不扩大其它 CRUD 页面。
