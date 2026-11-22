# 本地 agent 协作入口

## 2026-10-12 DashVector迁移技能

已新增三端同名`dashvector-migration`，并给scrum-dev加专用路由，减少重复读历史、生成临时运维脚本及模型重嵌入。新对话可调用`$dashvector-migration`；WorkBuddy/TRAE也可直接读取各自skills目录下该入口。7文件哈希一致；保护用例、实际无网络SDK编译、真实仓库合成快照dry-run和一次轻量模型行为验证通过，见[交付与边界](reports/dashvector-skill-20261012.md)。未操作生产、验证宿主热加载或测量节省比例。当前迁移已完成，skill不能触发旧快照重放。

## 2026-10-08 轻量模型协作授权与当前状态

用户明确允许主控自主调用便宜模型。后续在已授权的项目任务内，主控可直接选择当前工具实际支持的轻量模型，不必反复确认模型选择；本轮已明确指定 `gpt-6-luna` 承担小范围只读交接复核。这里记录的是实际调用模型，未测量费用或节省比例。

- 优先委派规格明确的小任务，例如文档整理、局部实现、测试用例补充或只读复核。任务卡须提供当前文件状态、允许修改的文件、验收方式及未验证项。
- 主控负责需求取舍、跨模块整合与最终验收；鉴权、并发、数据库变更等风险较高的工作需要重点复核。模型回复不能作为测试通过证据。
- 共享目录保留一名写入者。其他 agent 默认只读；独立写入使用隔离目录，并明确如何包含当前未提交改动，回收时检查实际 diff。
- 某通道无法指定模型时，记录实际使用的通道和模型，不把默认调用记成轻量模型调用。WorkBuddy/TRAE 的历史 CLI 探查结果见下文，调用前按现场能力核对。
- 用户另已允许在项目优化中持续迭代 `scrum-dev`。依据实际问题做小范围修订，主控维护、备份、验证后同步三端，不为每轮开发强制增加规则。当前入口版本为 `2026-10-08-iteration`；授权限于本项目相关技能维护。

**本次技能维护验证（2026-10-08）**：三端 `quick_validate.py` 均退出 0；6 个受管文件 SHA-256 一致，每端 5 个相对引用有效。修改前完整备份在 `C:\Users\yansheng\.codex\skill-backups\scrum-dev-20261008-082237-003-before-iteration`，TRAE 原有 `SKILL.md.bak` 保留。捆绑 Python 缺 PyYAML 后改用本机已有 Python 3.12 完成校验；初次全目录比较发现额外备份，随后按受管文件核对通过。本轮仅维护技能与交接，未重跑产品回归，未验证其他应用热加载或新规则的实际收益。

**当前产品状态**：LEARN-03A固定24小时复习已本机可用，主控写后端、`gpt-6-luna`在target隔离前端、独立只读复核；基线哈希匹配集成、一次针对性整改。默认Java365/隔离MySQL30、build/package与真实UI13条通过，原答和解释历史保留。未测量费用或技能效果，也没有评分/变式/效果验证/生产发布。见 [复习实现与证据](learning-review.md) 与 [当前交接](../HANDOFF.md)。下方2026-10-07意见和工具检查是历史记录；本轮无需为凑迭代修改skill。

**轻量模型首次小功能实施**：T-UI-01 学习记录筛选由 `gpt-6-luna` 在包含当前代码的隔离副本实施，主控检查3文件实际diff/基线后集成，并完成前端build与真实本机UI11条DOM断言。一轮实现、主控补充分类提示，未测量费用或效果收益；当前skill规则够用，没有为此次试跑强制增加规则。详见 [任务与验收](plans/20261008-history-filter.md)。

## 2026-10-07 融合协议入口

用户授权自主融合后，三端已部署同名 `scrum-dev`：Codex为主维护版本，WorkBuddy/TRAE为同步副本。它自包含任务卡、按需角色/模型分工、写入隔离、取消与进度恢复、独立复核和真实验收；旧协议已备份，不要求额外安装编排框架。

- [Codex入口](C:/Users/yansheng/.codex/skills/scrum-dev/SKILL.md)
- [WorkBuddy入口](C:/Users/yansheng/.workbuddy/skills/scrum-dev/SKILL.md)
- [TRAE入口](C:/Users/yansheng/.trae-cn/skills/scrum-dev/SKILL.md)

当前工具能力、模型、认证和本轮任务授权仍需核对，不能把文件部署当作宿主热加载或CLI认证通过。验证与备份见 [融合交付](reports/scrum-dev-fusion-20261007.md)。下方保留此前工具探查事实，以实际版本和当前检查为准。

> 2026-10-07：用户在本会话允许调度其他 agent，并指定可使用 WorkBuddy、查看其 skills，随后要求查看 TRAE。本页记录已验证入口与任务约定，供后续接手。

## 2026-10-07 调用方式探查（历史记录）

本节与下方工具路径、版本、登录状态只代表当时探查结果；本轮轻量模型调用使用 Codex 子 agent 通道，没有重新验证 WorkBuddy/TRAE CLI。后续调用对应通道前重新核对现场能力。

- **WorkBuddy 桌面版可用**：通过 computer-use 打开本机已有程序，提交纯产品复核任务，已得到完整回答。任务名为「复核学习闭环产品增量建议」。这是根据提供事实的产品意见，没有审阅源码、执行测试或实施功能。
- **CLI 尚未通过模型验证**：`--help` 正常退出；禁用工具/MCP 的最小模型探测返回 `Authentication required`，没有模型回答。桌面登录不能被当作 CLI 已登录；不读取/复制账户 token 来绕过此问题。当前可使用桌面协作，CLI 登录另行处理。
- **代码状态保持**：本轮仅整理协作文档与产品候选；此前数据库回归仍以 HANDOFF 的对应记录为准，不将 agent 的回复记作测试通过。

本机 CLI 路径已核对：

```text
D:\ProgramData\WorkBuddy\resources\app.asar.unpacked\cli\bin\codebuddy
C:\Users\yansheng\.workbuddy-ai\binaries\node\versions\22.22.2-3\node.exe
```

CLI 文件没有扩展名，需要由 Node 执行。路径、版本、登录状态在下一次调用前重新检查；不要为复核任务开放任意工具或启用跳过权限。

## WorkBuddy 可复用的 skills

| 本机 skill | 用途与适配 |
|---|---|
| [scrum-dev](C:/Users/yansheng/.workbuddy/skills/scrum-dev/SKILL.md) | 融合后的主流程：具体任务卡、最少有效分工、状态恢复与证据验收 |
| [local-multi-agent-collaboration](C:/Users/yansheng/.workbuddy/skills/local-multi-agent-collaboration/SKILL.md) | CLI 调用、任务卡、角色分工、写入工作树隔离；测试数字以当前 HANDOFF 为准 |
| [ai-development-team-governance](C:/Users/yansheng/.workbuddy/skills/ai-development-team-governance/SKILL.md) | 限定范围、开发与复核分离、基于证据收尾 |
| [knowledge-tree-index](C:/Users/yansheng/.workbuddy/skills/knowledge-tree-index/SKILL.md) | 知识节点与问题/场景索引、诊断缺节点/缺索引/断链；作为产品方法候选，未实现对应诊断 |
| [java-vue-fullstack-devops](C:/Users/yansheng/.workbuddy/skills/java-vue-fullstack-devops/SKILL.md) | Windows Java/Vue 工具经验；其中旧的应用启动、全组 integration、数据清理及 push 步骤不能直接套用 |

其他产品/架构/数据库/QA 审查技能可借鉴报告方法；包含其他项目的 Go/PostgreSQL/部署约定，需要按当前 Java/MyBatis/MySQL/Vue 实现重新核对。

## TRAE 入口与 skills

**桌面通道已验证**：本机程序为 `C:\Users\yansheng\AppData\Local\Programs\TRAE SOLO CN\TRAE SOLO CN.exe`，窗口标题为 TraeWork CN。已提交“再次练习方案的独立 QA 复核”，收到完整回答；只根据提供事实分析，没有执行源码审查、测试或实现。窗口中 Code 模式的存在不能单独证明本机 TraeCode IDE 已安装。

**CLI 当前不能作为已验证模型通道**：`C:\Users\yansheng\AppData\Local\trae-cli\bin\traecli.exe` 的本机版本是 `0.120.52`，`--help` 正常；`doctor` 退出 2，报告没有有效模型配置，`models` 退出 0 但没有输出。没有修改模型/账户配置或升级软件。官方当前 [TraeCode CLI 2.0 概述](https://docs.trae.cn/cli_about-trae-code-cli-2) 将 CLI 2.0 限于企业旗舰版；这是新版本的使用边界，不能直接断言本机旧版失败原因或用户账户权限，也不要套用新版本命令行参数。

| 已找到的 TRAE skill | 适合的用途与限制 |
|---|---|
| [scrum-dev](C:/Users/yansheng/.trae-cn/skills/scrum-dev/SKILL.md) | backlog/sprint 分工和验证留痕；当前会话已有授权仍按上下文处理 |
| [TRAE-spec-mode](C:/Users/yansheng/.trae-cn/builtin/code/doutops/skills/TRAE-spec-mode/SKILL.md) | 跨层功能的需求、方案、验收与独立评审；有显式批准步骤，采用前先核对任务是否已有对应授权 |
| [TRAE-plan-mode](C:/Users/yansheng/.trae-cn/builtin/code/doutops/skills/TRAE-plan-mode/SKILL.md) | 列出改动范围及验证步骤；小范围只读复核不必启用整套计划流程 |
| [TRAE-browseruse](C:/Users/yansheng/.trae-cn/builtin/global/skills/TRAE-browseruse/SKILL.md) | 页面点击、作答、刷新、错误态验证；依赖 TRAE 自己的浏览器工具，需要现场确认连接 |
| [TRAE-code-mode-orchestrator](C:/Users/yansheng/.trae-cn/builtin/global/skills/TRAE-code-mode-orchestrator/SKILL.md) | 并行只读调查和结果聚合；桌面操作及有依赖的修改保持串行 |

本轮盘点没有在检查的 TRAE skills/builtin/plugins 范围找到独立 Java/MyBatis/MySQL/Vue、TDD 或系统调试技能；路由表引用 WorkBuddy 技能名称不代表 TRAE 已安装。当前可给 TRAE 安排范围明确的独立复核；实施或浏览器测试能力仍要按真实文件/命令/工具验证，不从一次文字回复推断。

TRAE 的 QA 建议归纳为三个候选验收重点：新作答另存且原答/幂等事实保留；题目/来源/提示与解释状态绑定版本，来源变化明确处理；展开或复述不自动生成掌握结论。这是 2026-10-07 的意见记录，当轮没有实现或测试；后续 LEARN-02A 的实际实现与验收见本页顶部入口，不能把该意见本身当作验证证据。

## 后续分工与任务卡

主控负责需求范围、整合、最终验证；WorkBuddy 优先承担明确文件范围的实现或独立复核。只有只读复核可直接读取正在开发的工作目录；写入任务使用独立工作树，明确如何纳入当前未提交改动，不能误用远端旧版本。每次回收检查实际 diff 与结果。

```text
仓库/快照：精确路径及版本；说明是否含当前未提交改动
目标：一个可观察的问题或一个独立复核目标
权限：只读，或精确列出可修改文件
边界：允许的命令；禁止的应用/生产库、真实服务及部署操作
输出：证据路径/行号、问题、建议；实施任务另附 diff 与验证结果
验收：实际命令、数量、退出码与未验证项；超时后保留现状并报告
```

WorkBuddy 额度可供协作使用，仍按任务价值调用。不要重复派多个 agent 改同一文件，也不根据“额度很多”无限创建任务或循环。

## 本次产品复核的取舍

WorkBuddy 在 2026-10-07 建议先做“首次原答 → 看解释后复述 → 延迟重答”的可见闭环，保留各次答案，避免将展开解释记为掌握。建议已记入 [学习产品方向](learning-product-direction.md)。其中同题再次回答于 2026-10-08 已本机实施，延迟调度与完整学习闭环仍待做。

需要收窄：目前没有可靠评分，不能自动筛选“前一天答错”的题；先允许用户选择再次练习。新作答必须另存，保留不可覆盖的首次原答。原题重答只能提供练习证据，学习效果仍需独立核验；来源变化不等于自动认可旧题或生成的新题。
