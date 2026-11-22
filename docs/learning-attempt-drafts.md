# 同题解释更新时保留再次回答

复习页首次查看本题解释会返回同一记录的新对象。只要记录ID、记录用户ID和token的原始值都未变，这只是同题元数据更新，不重新初始化再次回答编辑器。当前内存草稿、空格换行、编辑状态、存储降级提示、未确认提交的UUID和原文、busy与错误均保留；也不会因此额外请求status、回答历史或自动提交。正常存储、全不可用以及可读旧缓存但写失败三种情况一致，不能把解释更新当作恢复旧缓存的理由。

真正的记录ID、用户ID或token变化仍立即初始化并使旧操作失效。监听按原始身份值逐项比较且同步运行，避免同一tick内A→B→A被合并而放行旧回执。首次挂载和状态检查失败/false后的明确重试保持原门控；不会为保稿绕过身份与权限检查。同题元数据仍正常反映在父页面，未阻止解释/criteria/source等更新。

退出导致认证为空时，同步初始化仍先失效旧任务并清空本题状态，然后结束loading，不发匿名status、历史GET或POST。初始无认证和明确重试同样不请求、不卡忙碌。真实Review父级随后卸载子组件；旧token下已经发出的请求若迟到返回401，仍由既有共享认证上下文隔离，不触发新保存或退出后的错误提示。本轮初版仅改同步watch，曾在父级卸载前新增匿名status；独立复核查出后增加上述空认证门控，保留同步身份失效，不能把初版通过的旧测试当作此边界已覆盖。

再次回答第一次提交前固定UUID和exact answer。服务端确认前输入锁定；失败或结果未知只能由用户明确重试同UUID、同原文，不自动重发，也不生成新键冒充同次重试。解释成功不确认回答已保存。在途解释更新不会解除busy或丢掉原回执；有效POST成功，或用户明确刷新历史找到同键同原文，仍清理待确认稿并通知父页面。取消、4000字符限制、Web Crypto请求键和存储key/格式保持。

草稿仅在既有浏览器sessionStorage按用户+记录暂存。存储失败时同页仍可保留并明确保存，但真正离开、卸载或刷新后不能保证找回。没有新增跨页内存缓存、后端协议或全学习认证改造；实际所有权和原始解释请求事实仍由服务端校验/保存。

离线逻辑入口：仓库根运行 `node frontend/scripts/test-learning-attempt-drafts.mjs`。它编译actual Review与LearningAnswerAttempts的script/template，使用真实Vue/Pinia、auth/request/learning API及Axios adapter；仅替换传输、存储、视觉边界，不复制初始化或保存逻辑。`LEARNING_ATTEMPT_DRAFT_OUTPUT_DIR`指定编译/结构化results输出；`LEARNING_ATTEMPT_DRAFT_SOURCE_BEFORE`可指向含frontend/src/features/learning/LearningAnswerAttempts.vue的原字节树重放。末尾输出total/passed/failed，临时编译产物清除。

浏览器入口：`node scripts/verify-learning-attempt-drafts.cjs`，支持 `LEARNING_SMOKE_BASE_URL`、`PLAYWRIGHT_OUTPUT_DIR`、`PLAYWRIGHT_EXECUTABLE_PATH`、`NODE_PATH`。桌面1440与375分别用fresh context测试三种存储、真实Review列表/再答/输入/首次解释/明确保存或重试，并用真实账户菜单退出，在旧token历史请求迟到401后检查零新增status/写入/错误提示。退出提示按此前明确制造的503提示基线比较，完整历史保留。合成服务按(record,UUID)保留首次回执，未知写后重试不会覆盖其原文、时间和解释事实；显式GET对账不再POST。独立预热context只编译Vite模块后关闭，不充当受测用户历史，结果记录生产/父/API SHA、每种存储请求/回执与关闭收据。

所有浏览器请求先检查精确origin，未知API/外域阻断、serviceWorkers禁用；POST也仅在合成传输内存中完成，没有真实学习写入、DB/OSS、模型或provider调用。本机专项不能代表生产或本人资料已验收，完整命令/失败分类/源码冻结与同步收据见本轮BUG-SWEEP-10任务证据。
