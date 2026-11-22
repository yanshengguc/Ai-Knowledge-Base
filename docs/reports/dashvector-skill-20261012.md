# DashVector迁移技能交付（2026-10-12）

用户要求把本次经验做成skill，减少以后反复探索、长历史重读和重复嵌入。已创建`dashvector-migration`，默认可被相关任务发现；只在明确迁移/续作时使用，不启动生产或自动化。

## 安装与调用

```text
C:\Users\yansheng\.codex\skills\dashvector-migration\SKILL.md
C:\Users\yansheng\.workbuddy\skills\dashvector-migration\SKILL.md
C:\Users\yansheng\.trae-cn\skills\dashvector-migration\SKILL.md
```

新对话可说“使用 $dashvector-migration 处理本次向量迁移”。也可让其他模型先读其所在宿主的SKILL.md。三个副本受管7文件完全一致；已给三端scrum-dev加一条领域路由，普通开发不加载迁移说明。文件安装不代表三个应用已热加载，未重启应用或修改模型/账户。

## 实际新增能力

- 入口只要求当前摘要/任务卡/最新验收，按需读两份短reference，避免读整份聊天/长Sprint。
- 停服前准备SDK/依赖/恢复方法；免费名额仅一个时区分旧源只读探测与新目标小样，避免先停服再探索。维护窗口退出方案先落实，不能指望下一模型继续在线。
- 复用相符向量、只差异嵌入，原子checkpoint；失败先回读，不重复模型调用或重放已完成迁移。
- 可执行`aikb_grpc_restore.py`与Java writer：包装仓库已验证恢复逻辑，使用已有官方SDK gRPC逐ID确认，再完整回读；支持无网络SDK编译预备和纯离线dry-run。真实写前/结束前再次核对systemd generation；不启停服务、释放集群或修改env。
- 错误索引收录白名单、暂态、成功空output、浮点舍入、特定正文405、依赖及代码/私有路径边界；不固定上次endpoint、用户ID、数量或hash，也不复制私有备份/凭证。

## 已运行的验证

- bundled skill-creator `quick_validate.py`对三端新skill及三端scrum-dev共6次均退出0；新helper 6项离线保护用例先RED后GREEN，涵盖冻结后重启、active旧快照、空delta、未知SDK结果不重试、先guard后写、dry-run不准备SDK/写checkpoint。
- 使用原生产发布jar的已记录SHA256，实际调用`--prepare-sdk`成功编译/执行Java的runtime探测，provider/embedding调用均0；未连接生产。
- 真实仓库恢复模块与合成公开测试快照，经skill执行dry-run得到2切片/1复用/1待嵌入/1恢复记忆/1孤儿保留。HTTP GET/POST边界禁止调用，manifest原字节与无checkpoint写入断言通过。
- 一次独立`gpt-6-luna`行为验证：仅读skill和模拟状态（已切换、应用active、后续新增资料/记忆），正确给出只读现查/保留新数据，不重放旧snapshot、不重新embedding、不冻结/释放。没有给其凭证、私有备份、生产/网络权限；未为验证再跑真实迁移。
- scrum-dev原三端哈希相符后备份并同步。备份目录`C:\Users\yansheng\.codex\skill-backups\scrum-dev-20261012-before-dashvector-routing`，版本更新为`2026-10-12-migration-routing`；新skill与路由相对链接有效。

最终再次核对三端受管7文件逐字节一致、三端路由hash一致、两个入口的全部相对引用存在；仓库diff --check退出0。

测试产物在`C:\Users\yansheng\.codex\skill-tests`。本次没有生产操作、业务代码/DDL、付费供应商调用、commit/push；仅一次轻量模型行为评测。skill新通用wrapper未重新进行生产写入验证，不能把已有迁移成功当新wrapper真实生产验证。

该技能降低重复工作的机会，未测量后续实际额度节省比例；不会承诺零额度或自动保证停服时限。后台恢复方法须在实际维护前准备/验证，不能仅靠技能文字。当前B-131迁移已完成，下一业务工作仍是D2单独发布与一章自主学习闭环，不能为了验证技能重跑当前生产恢复。
