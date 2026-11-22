# 知识树请求、缓存与定位的归属

每次刷新知识树都会同步使旧树代和旧定位失效，并取消该代拥有的根/文件列表 GET。每笔请求使用独立控制器；当前树中不同知识节点可以并发懒加载并反序返回。旧响应不会写当前根缓存、改变当前定位或提示旧加载错误。ElementPlus 的旧 resolve 本来就绑定旧 Store/Node；本修复保护的是外层共享状态和副作用，并非修复“旧 resolve 替换新树 DOM”。

当前有效根响应才设置根缓存和已加载标记，随后按当前合法 knowledgeId query 选中并展开。定位在 Vue nextTick 后再次确认树代、认证上下文、目标及定位身份。query 变化只更换定位，不取消合法兄弟节点请求；无效/缺省 query 不强制清选中，真正缺失目标仍提示。当前根/子节点失败保留原全局提示、树错误节点与重试入口。

刷新、卸载和显式认证变化取消各自拥有的 GET。显式登录/退出（同 token 的新代次亦算）清缓存并重挂空树，持续关闭本地自动加载门控；门控根只 resolve 空显示，不标记为有效空响应。只有用户明确刷新且 token 存在才恢复加载，无 token 刷新零 GET。这避免当前401清认证后自动匿名重查。当前业务/HTTP401仍由原共享层清认证、导航和提示。

取消、旧认证或旧树结果安静结算。子节点用 ElementPlus 提供的 reject 回调释放其自身 loading，保留 loaded=false 供显式再展开；不假装已加载空文件。卸载解绑认证订阅，不再重挂树。GET取消不保证服务端工作已经撤销，不自动重发。

API兼容：getKnowledgeList2(signal?) 与 getFileList(knowledgeId, signal?) 仅增加可选尾参，把 signal 放 Axios config。原无参/一参消费者、URL、返回类型保持，控制器不保存在API单例。树刷新不影响其它独立消费者，也不关闭兄弟 FilePreview；文件原文及知识详情入口保持。

离线逻辑专项：在 frontend 运行 `node scripts/test-tree-lifecycle.mjs`，支持 `TREE_LIFECYCLE_OUTPUT_DIR` 和可选 `TREE_LIFECYCLE_SOURCE_BEFORE`（原字节树含 frontend/src/...）。实际编译 Tree SFC script/template，真实 Vue key 重挂载与 memory router，DOM边界使用实际 ElementPlus TreeStore/Node，actual auth/request/knowledge/Axios；只替换网络、UI/存储等边界。输出 `RESULT N passed; M failed`，临时 response hook 与编译产物在 finally 清理。受控 nextTick 调用是守卫控制，不冒充额外已复现用户路径。

浏览器专项：仓库根运行 `node scripts/verify-tree-lifecycle.cjs`，支持既有 `LEARNING_SMOKE_BASE_URL`、`PLAYWRIGHT_OUTPUT_DIR`、`PLAYWRIGHT_EXECUTABLE_PATH`、`NODE_PATH`。使用本机隔离Vite及严格同源合成GET，真实ElementPlus、生产router/菜单/刷新/展开/重试/文件预览和历史导航。query历史准备仅通过生产router公开导航边界，Back实际恢复同路径query，不以重新加载替代watcher。未知API/外域阻断，serviceWorkers禁用，记录每个预期取消的精确Request和ERR_ABORTED、源SHA及资源关闭状态。没有真实账户、DB/OSS、生成、向量服务调用或后端取消承诺。

预览保持的浏览器边界需注明：抽屉modal会挡住背景按钮，因此这单项通过受控DOM click触发真实按钮处理器，确认新root GET、当前K2子节点已完成后抽屉仍开；不把它描述为普通用户可从遮罩后指针点击。主缺陷路径、展开、重试和菜单始终使用实际指针操作。
