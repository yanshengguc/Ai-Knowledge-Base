# UI-DESIGN-01 前端视觉优化方向

状态：[x] 三方向初稿与用户授权记录完成；真实Vue第一版已在UI-IMPLEMENT-01验收，含字号收紧与三主题。旧原型保留，未验收hybrid草稿未采用；后续风格仍可细化。

## 预编号工作项

1. D1 主控读取技能/当前交接/dirty基线，确定设计简报、素材事实、六方向卡及三方向范围。
2. D2 委派只读调查当前Vue布局、知识详情/学习入口、design tokens/资产、响应式与交互约束，提供必要源码证据。
3. D3 单写入者制作六格候选与三个真实HTML方向，使用清晰标识的合成学习示例，完成限定桌面/手机浏览器截图与交互检查。
4. D4 非实施者独立视觉/可用性复核，主控最终核验真实截图、响应式、控制台、范围/原始dirty保留。
5. D5 主控交付截图和可打开原型、按skill明确要求等待用户选方向；记录阶段交接与委派日志，业务落地另定精确范围。

## 边界

仓库C:/Users/yansheng/IdeaProjects/Ai-Knowledge-Base；基线完整hash/status保存在本次Codex工作目录work/frontend-design-20261030/before.json、before-status.txt。保留既有未提交文件，不reset/clean/stash/commit/push/deploy；不连接生产、现有数据库、真实模型/向量/Redis/OSS或私人学习资料。仅本机视觉原型及公开设计参考，所有数据为明确标注的合成示例。不得把原型或历史测试当业务上线。

huashu用于视觉探索，生产Vue接线后续沿用scrum-dev，不能以HTML替换真实应用。默认优先知识库详情与学习入口（按现有代码调查可调整）；保持已有文件状态/索引恢复、学习闭环和权限状态语义，原型不得捏造已上线能力或用户学习数据。先从现有资产和组件出发，按1440×900与375×812核验；正文不低于14px（手机16px）、标签不低于12px、主要点击目标44px、正文对比度至少4.5:1。

本阶段生产源码只读。调查者只写证据目录报告，主控独占本任务卡/设计简报/共享交接。后续原型单写入者仅允许design-demos/frontend-20261030内专属原型与验证产物，禁止改既有frontend/src、package依赖或服务配置。没有用户明确跳过或选择前不伪造direction-approved.md，不把普通“继续”当跳过选择。

## revision 2 完整版范围

主控已看真实six-grid截图；dir-1=候选1章页阅读，dir-2=候选3阅读工作台，dir-3=候选4专注研习，另三款保留备选。三份共用已固定spec的合成TCP资料及状态边界；主控推荐B作为日常学习起点，但不代用户选择。

单写入者可新增本目录dir-1.html/dir-2.html/dir-3.html/index.html，以及screenshots、qa、baseline内专属产物和scratch报告，不得覆盖主控spec/brand/product-facts/directions/refs。每个HTML<1000行、自包含且不联网，真实目录/tab/资料状态/问题/解释折叠/示例暂存交互，标明演示不写真实资料。原型无出题模型请求；不伪造掌握率或自动评分。

最终三版均以1440×900和375×812浏览器渲染，保存viewport与full-page图；检查无横向溢出、无遮挡、主触控目标、文本对比、控制台/零HTTP、交互及可见焦点。Python版huashu工具若缺依赖可记录跳过，必须使用已安装Node Playwright执行等效检查，不安装新依赖。独立视觉复核读取真实图片与实际HTML，主控最终截图/范围验收后交付并停等选择。

## revision 3 用户品牌修订（2026-10-30）

用户原话：“盐集别用这个图标感觉上不好”。此项是对初稿图标的明确否定，不是对A/B/C方向的选择。全部三个原型、总览、六格及其截图统一移除Collection书本图标，保留纯文字“盐集 / Distilled”；不自行换成另一枚图标。C窄侧栏的同一图标入口改为清晰文字并保留可访问名称及44px目标。真实Vue仍只读，选定方向后落地时也遵循不用这枚图标的偏好。

此为用户新增修订，非实施失败。D3追加frontend-design-wordmark-01，D4追加frontend-design-wordmark-review-01；实施与独立复核仍分开。重新生成受影响截图和总览内嵌图、更新固定SHA并做相应浏览器复核，保留revision2已验收历史证据但不冒充最新结果。主控最终验收使用独立revision3输出目录，随后交付三方向等待选择。

## revision 3 最终阶段验收与接手

- 三版与六格/总览已统一纯文字盐集。A从章页长文阅读组织，B从原文与作答并排组织，C从主动回忆与证据分栏组织；只是初稿备选，主控推荐B不是用户批准。全部数据是合成演示，无模型/真实学习记录。
- revision2独立PASS与主控6＋2组结果保留为历史；用户否定图标后，原实施者修订、非实施者另行复核revision3 PASS。主控再次从固定源码运行Node QA，6原型视口＋2总览视口全部通过，16张新截图，HTTP/控制台错误/横向溢出0、源码SHA前后一致，browser/context关闭、无server。检查目录/标签/资料4状态/资格/未知仅查询、自查显式开始/解释折叠、空与超长拒绝、首次暂存不可覆盖/刷新清空、焦点/字号/触控/对比及真实本地链接。
- 可携带收据：[主控最终结果](../../design-demos/frontend-20261030/qa/main-verification-revision3.json)、[逐项浏览器结果](../../design-demos/frontend-20261030/qa/main-prototypes-qa-revision3.json)、[最终独立复核](../../design-demos/frontend-20261030/qa/independent-review-revision3.md)。实施者结果和固定SHA也保存在同目录。完整历史/原始dirty基线/主控日志与范围审计在Codex工作目录work/frontend-design-20261030。
- 没有渲染真实Vue基线，没有启动Vite/后端/服务器，没有改生产源码/配置或依赖。Python huashu check/compare因缺Python Playwright明确跳过，Node等效检查提供实际证据。旧Java、Vue和build均未重跑，不算本轮新结果。账号/语言/admin/退出及真实业务接线不在当前代表页覆盖内，用户选方向后再验收。
- 接手先读取用户选择；尚无direction-approved.md，不可将图标意见或主控推荐当方向批准。选定后延续纯文字品牌，最小改真实Vue，保留原权限、请求乱序/未知POST、学习首次原答和资料状态契约；不新增评分、掌握率或虚构数据。没有生产/现有数据库/真实provider/OSS/旧资料迁移重建/commit/push/deploy。
- 委派共6次：调查、六格、完整三版、首次复核、用户图标修订、修订复核。D3两个原始阶段是计划拆分，revision3两次是用户新增偏好；没有失败后循环换人。self_steps=2（D1/D5），delegated_steps=3（D2/D3/D4）。huashu要求“先出三个方向的真实初稿给用户选，用户选定后才执行”，本阶段交付后停止等待选择，整体UI任务仍为[~]。

## revision 4 组合提案（run_id=frontend-hybrid-20261030）

用户反馈“A颜色很舒服，BC布局都有可取之处，不好决定”。这不是最终方向批准；先将A配色＋B阅读工作台＋C专注作答做为单份可切换原型，保留原三版不变。精确状态/布局/权限边界与验收见[hybrid-spec](../../design-demos/frontend-20261030/hybrid-spec.md)。尚不创建direction-approved.md或写真实Vue。

预编号工作：D6主控确认偏好/基线/契约；D7原实施者在独占hybrid/目录实现及专项检查；D8非实施者独立视觉/状态复核；D9主控统一浏览器复跑、范围验收和交付。self_steps=2，delegated_steps=2；计划dispatch为frontend-hybrid-implement-01、frontend-hybrid-review-01，无新增通道/预算或嵌套派人。原实施者已经熟悉代码，不再重复委派源码调查。

实际新基线与原文备份保存于Codex工作目录work/frontend-hybrid-20261030。已有所有源、原三版/截图/QA只读，只新增组合原型目录及主控hybrid-spec、更新brand-spec与共享交接。用户待选择；后续真实Vue仍需保留既有权限、请求状态、原答和资料来源契约。

## revision 5 进入真实前端

用户先暂停组合探索，随后明确“可以先改”，撤销暂停并授权第一版本机真实Vue修改；完整原话与解释见[方向记录](../../design-demos/frontend-20261030/direction-approved.md)。hybrid/仅保留未渲染未验收的index.html、qa/build-hybrid.py、qa/read-only-baseline.json，无browser/server资源。原三方向仍是已验收历史原型，不冒充真实应用。真实实施另见[任务卡](20261030-frontend-implementation.md)。
