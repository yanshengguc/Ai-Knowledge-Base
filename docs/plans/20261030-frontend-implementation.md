# UI-IMPLEMENT-01 可切换配色与章节学习布局第一版

状态：[x] 本机实现、最终独立复核与主控主题版完整验收完成。run_id=frontend-implementation-20261030，revision=3。未提交部署，风格后续可细化。

用户已看过三方向，喜欢A颜色，B/C布局均有可取之处，觉得整体还可优化但明确“可以先改”。按A暖纸色＋B阅读组织＋C专注作答先落地真实Vue；纯文字盐集，不回用书本图标。方向上下文已保存在design-demos/frontend-20261030/direction-approved.md，无需重复确认。

预编号：I1主控明确授权/范围/dirty基线；I2只读调查真实组件/数据语义与安全验证入口；I3单写入者最小实现+有效行为RED/GREEN及视觉检查；I4非实施者独立需求/代码/视觉复核；I5主控统一受控浏览器回归/build、完整性核验和交接。self_steps=2，delegated_steps=3。复用现有代理，无新通道探测/预算/嵌套委派。

完整新基线/原文备份在Codex工作目录work/frontend-implementation-20261030，包含此前所有dirty和静态产物。禁止reset/clean/stash/commit/push/deploy。只做本机前端，后端/API/现有数据库/模型/向量/Redis/OSS/旧资料/迁移全不操作。必须使用隔离运行配置和受控合成API，未知请求失败关闭；不要直接启动读取真实env及代理的默认Vite。

待I2报告后由主控追加精确允许路径、状态契约与验收命令。真实资料结构优先于原型：知识正文不是文件原文，来源切片不冒充全文；一次性自查与持久学习记录不能合并。未知请求、身份隔离、首次原答、来源变化、索引恢复、账号/语言/admin/退出既有语义保留。

## revision 1 实施契约（调查后固定）

I2完成：scratch/investigation.md有实际组件/行号及验证路径。I3 dispatch=frontend-ui-implement-01；I4预定frontend-ui-review-01。原先静态组合草稿停止，不以其未验收代码替代真实Vue。

允许生产修改：Layout.vue、styles/tokens.scss与global.scss、knowledge/Detail.vue、components/FileListPanel.vue与OutlinePanel.vue、locales/zh.ts与en.ts；必要时只改ChapterSelfCheck.vue和LearningRecordPractice.vue的template/style。后二者script请求/身份/持久记录逻辑只读。其余API/router/store/composable/FilePreview/useFileIndexRetry/依赖/Vite配置/后端/数据库全只读。新受控回归仅scripts/verify-frontend-design.cjs；QA临时配置、辅助运行脚本、截图、日志写本run scratch。既有测试不随布局修改而放宽。

行为与视觉：

1. 暖纸色基于A：背景#f5f3ee、表面#fcfbf7、深字#202925、次字#536059、边框#c9cfc7、强调#314b73、强调上白字。同步ElementPlus必要主题变量，保留警告/错误/禁用文字语义。阅读与专注都用暖色，不重新使用C深色。主/移动品牌纯文字盐集/Distilled，不动其它功能图标。
2. Layout所有原导航/admin授权/语言/用户菜单/停止聊天后退出护栏保持。Detail重排真实知识正文与资料/操作，选择定位ref仍指真实正文；保留编辑/新笔记/文件/上传和失败出口，不能因视觉tab销毁上传/轮询实例。不把任意附件冒充知识正文。
3. Markdown文件原大纲入口改显式“章节学习”，保留.outline-btn与原权限/加载/状态链。Outline中目录、来源切片、学习分区是B式工作台；来源仍叫来源切片且原文入口复用FilePreview，不新增API或自动加载首文件，不把preview标成全文。
4. 阅读/专注作答模式只改变本地呈现，默认阅读，可随时返回；专注中弱化/收起目录，学习作答占主要空间，来源仍可达。半/全屏共用偏好独立保留，桌面宽度可适度扩大，900/1024中间尺寸需降级，手机单列。控件名称进入zh/en，无硬编码仅中文新增功能。
5. 同一章节学习组件实例在模式切换时不卸载，不改变:key、不复制两套。需要视觉顺序调换时可使用稳定key的区域重排，保证DOM/键盘顺序合理。未提交草稿、首次已存原答、解释显隐、pending再次回答/进行中请求、文件unknown状态保持；切换不自动POST/生成/保存/展开解释。不合并一次性自查与持久学习记录，不改二者数据语义。切章节/账号的原清理和迟到响应隔离继续保持。
6. 没有真实示例内容或新统计。空来源/off/权限/请求失败/资料变更有原真实提示与禁用，重试语义按原接口保留（再次回答使用原requestId幂等，不机械换成GET）。

验收与运行：

- 为新增模式切换承重行为先写真实Vue受控浏览器测试，原代码有效RED应是缺入口/布局而非夹具错误；其后最小实现GREEN。纯颜色/可逆样式不写镜像单元测试，靠截图/对比度/可访问行为验证。依test-driven-development和verification-before-completion技能，实施者须读writing-good-tests.md，不删任何先前用户改动来制造RED。
- 新测试真实点击章节入口和两种学习组件；同模式往返检查草稿、首次保存后不可覆盖、解释折叠/展开、在途响应不会重发/丢失；实际保存仍为受控API，禁止静态假页面顶替Vue。覆盖资料/知识失败与无正文、普通用户/admin及语言、移动菜单、显式原文定位、来源为空/off、长文案。对退出保持原护栏，通过既有chat逻辑回归而非改store。
- 1440×900、375×812以及中等宽度检查真实页面截图、无横向溢出/挡住动作、正文和关键状态对比≥4.5、键盘焦点；新主要操作目标44px，不强推全项目历史小表格目标。支持现有reduced motion。主控亲眼看图，不把测试passed当全部视觉无问题。
- 安全启动使用scratch专用Vite配置：本地已有依赖、Vue/自动插件dts:false、空envDir/独立envPrefix、固定VITE_API_BASE=/api、无proxy、host127.0.0.1独立端口、缓存及dist都在scratch。浏览器fresh context/API合成替身，拒绝未知API及所有非fixture外部HTTP。不得读实际.env、启动业务后端、用真实profile或写原dist/dts。新runner需finally关闭浏览器及仅本任务server，记录实际清理。
- 实施者专项RED/GREEN即可，主控最终统一新视觉/模式测试＋现有6个学习浏览器脚本（self-check、records、review-next、criteria-context、feedback、feedback-history）、file-index-retry与chat-cancellation逻辑测试、vue-tsc --noEmit和隔离配置Vite build。不要用默认npm run build读真实环境；不重跑未变Java/SQL或生产验收。
- 每阶段留命令、时间、exit、原始结果和源SHA；交付独立复核后主控统一跑最终套件，源码若变则重跑受影响验收。最多一次有证据整改，不换模型重试。旧654文件基线、允许路径见scratch/scope.json。

## revision 2 字号与密度修订（用户反馈）

用户：“你不觉得字太大了吗”。主控同意本版标题与留白偏大，按日常工具密度收紧。此为用户新增视觉修订，非初次独立复核失败；第一版I4 PASS，主控最终11命令（新UI、六旧学习fixture、两逻辑runner、typecheck、隔离build）全部退出0、server关闭，证据在scratch/final，源码SHA一致。后续不得把此证据说成字体修订后的精确源码验收。

追加I3 dispatch frontend-ui-typography-01，I4 dispatch frontend-ui-typography-review-01。仍同一实施者与非实施者，主控最终验收。允许仅修改Layout.vue、Detail.vue、OutlinePanel.vue中本轮新增/调整的样式；不动全局基础字号/token/色彩、任何业务script、API或新旧测试。必要可整理Outline自己新增区域的模板缩进/闭合标签换行，但结构、key和表达式必须完全不变。当前全部源码精确备份在scratch/typography-before。

具体尺寸：桌面品牌20px；Detail主标题24px、正文15px、行高约1.8；章节标题22px、来源正文15px；分区/学习标题16px。手机正文保持16px、标题22px，辅助字号不低于12px。桌面详情区域padding/gap适度从32左右收至24、卡片至20；章节内容gap/padding从24/28收至16/20，手机大块留白收紧。新主要按钮44px保留，focus作答区高度不必缩成狭小表单，保留原功能与响应式断点。不要把原本14px菜单/普通控件再缩小，不进行新一轮风格重设计。

纯样式收紧不加与实现同义的字号单元测试；用原10场景真实Vue专项重新截图/检查字号下限、溢出、对比、模式状态。实施专项后只读增量复核；主控最终再跑新UI/typecheck/隔离build。前一版六旧学习fixture和两逻辑结果可作为本轮业务回归证据，须明确发生在样式修订前，并核对所有script/模板结构/测试不变。若实际改变业务或模板结构，则必须重跑相应旧套件。当前暂无继续运行的server/browser，继续只本机受控环境。

## revision 3 多套配色与公开产品参考

用户：“可以参考些热门软件的前端设计感觉会更好”“配色要允许多选”。主控按多套可切换主题实施，默认暖纸，另清爽白、浅雾绿，记本机选择；同一时刻选一套，不联动字号/布局/学习状态。无需重复确认已获准本机实施，未扩大生产/数据库/OSS授权。

调查dispatch：frontend-ui-reference-audit-01、frontend-ui-theme-investigate-01，报告位于scratch/references/recommendations.md、theme-investigation.md。已实际查看Notion官方sidebar/style帮助及Reader官方Appearance左右栏/主题图；语雀403或正文空白，明确跳过其完整界面推断。采用命名色卡+选中标记的克制外观面板、工具栏分组与轻分隔，保留刚收小字号及A/B/C组合，不复制Logo/文案或另做全应用重写。参考：[Notion布局](https://www.notion.com/help/customize-and-style-your-content)、[Reader外观](https://docs.readwise.io/reader/docs/faqs/appearance)。

实施dispatch frontend-ui-theme-implement-01；最终独立复核frontend-ui-theme-review-01。原计划单独typography复核/主控跑已合并进本阶段，不另起无意义重复验收；typography只3个style变化、template/script/test完全相同，原10场景专项PASS的证据保留。当前文件备份/哈希在scratch/theme-before及theme-before.json，基于此做精确增量。

### 允许范围与最小实现

- 原允许8生产文件继续适用：Layout、tokens/global、Detail、FileListPanel、OutlinePanel、zh/en；新增允许main.ts挂载前主题初始化和composables/useTheme.ts（新）。两学习业务组件、全部API/router/store/useFileIndexRetry/useDrawerSize/图谱Canvas/依赖/真实Vite配置保持只读。新回归只扩展scripts/verify-frontend-design.cjs，旧6学习/2逻辑测试只读。辅助配置/截图/日志/公开参考仅scratch。
- 16颜色token改为有暖纸fallback的运行时CSS变量，root定义三套主题并同步ElementPlus主色阶、背景、文字、边框、填充、禁用/焦点。字体/间距/断点保持typography版本，不使用全页filter、不全库替换语义色。调查确认现有token没有Sass颜色函数运算消费者，仍须真实编译验证。修正Layout侧栏固定暖色，使各页面、登录及teleport弹层继承；命中高亮、图谱分类/状态色保持语义并检查可读。
- 三套有限ID：paper/white/mist（或等价固定枚举）。暖纸沿当前值；清爽白起点bg#f6f8fb/surface#ffffff/nav#eef2f6/text#172033/muted#526078/border#d9e0e9/primary#315a94；浅雾绿bg#f1f5f1/surface#fbfdf9/nav#e8efe6/text#26342d/muted#506457/border#c9d6ca/primary#356349。其余色阶可据此推导，但实际对比须≥4.5；共同深语义警告/错误色不淡化。色值是初始契约，若对比失败可最小校正并记录，不另造第四主题或暗色。
- Layout共享Header单一“外观”入口（zh/en），展开三项色样＋名称＋选中标识；桌面/手机44px可点击/键盘可选，不能挤掉语言/账号/菜单。主题菜单独立处理，不复用logout/setLocale事件。只在本机key如aikb.ui.theme保存有限ID；无记录/非法值默认暖纸，主题key读取异常默认、写异常仍应用当前页，不能因主题异常导致应用崩溃。既有auth/i18n全局Storage禁用问题不扩修、不承诺全站Storage被完全阻断仍可启动。无需跨标签监听、云同步或新依赖。
- 初始化在main.ts挂载前，刷新/login也恢复；不为主题改变任何组件key/route/学习props，不改sessionStorage/真实资料，不新发API。现有首次原答、草稿、解释、pending精确请求及unknown结果状态都继续。
- 参考的局部改良仅限：Outline头部将主要阅读/专注组与目录/半全屏/关闭组分层（可调整wrapper/样式但不卸载子组件）；Detail正文/资料减少重复外框，靠留白/轻线分界，来源/错误状态边界仍清楚；Layout知识详情路径应准确高亮原知识库导航（只将/knowledge/子路径映射至/knowledge，其它路由按原规则，不改router文件），这项要在原代码有效RED并用真实导航断言验证。无新增拖拽/新路由/新快捷键/搜索或功能统计。不要再次放大字号；不改原业务handler。

### 验收与资源

新行为先有效RED：原Vue缺外观入口、知识详情导航未高亮分别由真实UI捕获，不以未导出模块/编译失败算RED。实现后在原10场景上增加主题承重：三主题三视口（1440/375×812/1024）的真实色彩继承、字号/布局一致、对比/焦点/44px/溢出；侧栏、知识/学习/ElementPlus与FilePreview弹层、登录或其它真实路由均验证，不只断言data-theme。旧900降级仍保留。

切换主题时静止API请求数不变；在途允许原GET轮询，但不得新增写/重复POST。草稿、一次性解释、首次原答和pending再次回答ID/payload精确保留。刷新恢复、无记录/非法值fallback、仅主题key拒读/拒写均有行为测试；本地存储只含主题ID。无新依赖/API/真实账户/后端/DB/provider/OSS。仍用已审safe-vite与fresh合成API，unknown/external/console均清楚记录并拒绝非fixture请求。

实施者专项→非实施者独立复核（含typography至最新增量与官方参考落点）→主控最后再次跑完整7浏览器＋2逻辑＋typecheck/隔离build，必要新测试场景由实际JSON计数。此阶段实际改变全局样式和Layout脚本，因此重跑旧套件有理由；前一轮final结果仅作历史，不冒充最新SHA。主控最终范围/源SHA/资源清理核对后更新交接；用户已要求后续可优化风格，本轮交付可用基础不等于视觉永远定稿。

### revision 3 必要前置澄清：modal内的外观入口

实施者从真实Vue指出Outline是modal drawer，背景Layout Header被遮罩与focus trap隔离；若外观入口仅在Layout，学习时无法换色。主控已批准新增共享frontend/src/components/AppearanceMenu.vue，Layout与Outline Header各复用同一个useTheme单例。单一入口指当前可操作工作区的一个收敛控件，不是全DOM禁止两实例；不更改modal/focus trap、不做复杂Teleport、不复制状态或卸载学习组件。主题选择必须在打开章节/保有草稿时真实可达，并验证两处选择同步。此为已授权功能必要实现选择，不需再次用户确认，也不算失败整改。

## 最终验收与交接

最终[独立复核PASS](C:/Users/yansheng/Documents/Codex/2026-10-30/c-users-yansheng-ideaprojects-ai-knowledge/work/frontend-implementation-20261030/independent-review-theme.md)。新QA后注册API路由会优先mock外域同路径并漏记external（无实际外发），属唯一P2；原实施者frontend-ui-theme-implement-02先核origin、外域记账并abort，13生产SHA不变，原30专项再通过。login-paper为显式seed场景，不混称空key登录；无key默认另由fresh详情和公共初始化链证明。

主控最新命令：python -B -X utf8 work/frontend-implementation-20261030/run_final.py --theme。11命令均exit0：新UI30、六旧学习浏览器（self-check/records/review-next/criteria-context/feedback/feedback-history）、file-index-retry/chat-cancellation、vue-tsc --noEmit、safe-vite --build。[精确命令/时间/退出码/14源码SHA](C:/Users/yansheng/Documents/Codex/2026-10-30/c-users-yansheng-ideaprojects-ai-knowledge/work/frontend-implementation-20261030/final-theme/verification.json)，[逐项新UI结果](C:/Users/yansheng/Documents/Codex/2026-10-30/c-users-yansheng-ideaprojects-ai-knowledge/work/frontend-implementation-20261030/final-theme/frontend-design/results.json)，[暖纸外观截图](C:/Users/yansheng/Documents/Codex/2026-10-30/c-users-yansheng-ideaprojects-ai-knowledge/work/frontend-implementation-20261030/final-theme/frontend-design/paper-desktop-appearance.png)。本机fixture API有请求记录，零的是外部/未知API/console，不称零HTTP。源码前后匹配，全部证据来自新目录。

旧final/11命令、typography/10场景、themes/green/30均留作历史；纠正后实施在themes/correction，主控最终仅以final-theme为准。Java/SQL未改未重跑，不代表真实账号/数据库/provider集成。既有Sass/CJS依赖弃用告警未通过升级掩盖。隔离Vite空envDir/独立envPrefix/固定api/无proxy/dts:false，缓存/dist限本run且清理前校验绝对归属；未读默认.env、改生产Vite/依赖/原dist或后端。临时server已stop退出，浏览器关闭，PID见verification/server.log。[654原文件最终范围审计](C:/Users/yansheng/Documents/Codex/2026-10-30/c-users-yansheng-ideaprojects-ai-knowledge/work/frontend-implementation-20261030/scope-audit.json)对应当前源，旧dirty保留，无commit/push/部署/现有库/OSS/迁移重建。

实际共10次委派：初始调查、首次实施、首次独立复核、用户字号修订、公开参考、主题技术调查、主题实施、主题独立复核、QA护栏唯一整改、最终QA字节收据补审。整改中清理自有QA换行噪声后hash变化，旧f18结论标为阶段结果，最终以b11或当前14SHA及对应新复跑为准；13生产未变。用户新增范围不计失败；单独字号复核计划合并最终主题复核，未实际多派。预编号self_steps=2（I1/I5），delegated_steps=3（I2/I3/I4）。当前基础交付，后续视觉细化在backlog可见，完成项已按用户要求注释。
