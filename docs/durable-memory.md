# 长期记忆持久模式

本版新增可选的数据库正文持久化。默认 `memory.persistence.enabled=false`，继续使用原 `long_term_memory` 记忆集合。启用后使用独立的 `durable_memory` 表及 `long_term_memory_durable` 集合，不混读、混写原集合，不自动导入历史向量正文。现有 remember/recall 签名和聊天流程不变，无新增前端或保存正文 HTTP 接口。

## 启用与回退

由运维在另行授权的维护窗口审阅并执行 [独立迁移](migrations/20261030-durable-memory.sql)，然后设置 `MEMORY_PERSISTENCE_ENABLED=true`。本轮开发未操作任何现有数据库，也未创建真实远端集合。默认主 schema 仍是原有八张表。

启用时会验证表所需列、类型、InnoDB、完整列唯一键（拒绝 PRIMARY/正文 hash 的前缀键）及索引。缺表、结构不兼容或数据库故障时失败关闭，不写向量、不调用 embedding，也不回退旧记忆写入。GET `/api/memory/status` 为当前存活用户返回 enabled/available。

独立集合按共享 `spring.ai.dashscope.embedding.options.dimensions`（默认 1024，环境 `EMBEDDING_DIMENSIONS`）验证维度、成功状态和 SERVING。仅 SDK 确切不存在码允许创建该独立集合，创建 timeout=30 是 SDK 秒轮询预算。首次处理可初始化一次，失败后普通 remember 不重复初始化；显式补偿每批最多尝试一次恢复初始化。不会删除、迁移或恢复其他集合。

本版回退方式是关闭开关并保留本版二进制及删除钩子。正文和墓碑均保留；旧模式不读取或清理新集合。关闭开关后，管理员删用户仍会在持久表存在时清正文并留墓碑；远端补偿待重新启用后执行。回滚到不含删除钩子的旧二进制需单独评审。

## 已接受、去重与恢复

新模式先提交正文 PENDING，提交成功才算内部 accepted，返回稳定随机 UUID。供应商不可用仍保留正文；聊天 void 包装只保持回答可用，不代表数据库失败也 accepted。没有新请求键或聊天请求事件重放协议。

正文遵循已有 UTF-16 长度上限，避免截断代理对，不折叠空白。相同用户、相同截断后正文、未删且未过期时，数据库唯一键只保留一个活跃 ID，重复 remember 返回原 ID，不隐式补偿。不同用户隔离，删除后新保存生成新 ID。远端始终 upsert 同一稳定 ID，不保存正文，只保存 owner/hash/时间元数据。

处理状态如下：

| 状态 | 正文 | 补偿行为 |
| --- | --- | --- |
| PENDING | 保留 | 显式重试索引，可能再次 embedding |
| READY | 保留 | 普通重试略过，零 embedding |
| DELETE_PENDING | NULL | 按 ID 删除并 fetch 确认空 |
| DELETED | NULL | 保留墓碑，显式补偿可再次核验或重删 |

同 user 短事务先锁 user，再锁记忆行；外部 embedding/query/upsert/delete/fetch 均在提交后、事务外。每次处理使用随机 token 和 DB 租约，默认 300 秒，可用 `MEMORY_CLAIM_SECONDS` 设置 1–300。未到期 claim 不抢占；过期租约只在显式重试中接管。完成索引必须同时满足 token、租约、owner 存活、未删、未过期，旧结果不能发布 READY。删除完成还必须匹配 claim 时捕获的行变更时间；本模块每次更新都至少推进前值一微秒，因此同微秒或时钟回退时，新补偿标记也不会被旧空确认覆盖。过时确认只条件释放自身 token，保留 DELETE_PENDING。

索引要求顶层和目标逐条成功，且 fetch 核对 ID/owner/hash；未知结果保留 PENDING。删除要求成功 fetch 确认空，未知结果保留 DELETE_PENDING。错误字段和 API 使用稳定阶段说明，不保存原始 SQL/供应商异常正文。

## 治理与删除

精确去重始终生效。`memory.governance.enabled` 控制语义去重、TTL 和容量，复用原有配置。新模式非正 max-per-user/retention-days 分别表示不限制该项；非正内容上限拒绝接受。PENDING 与 READY 都计活跃容量，按创建时间和 ID 淘汰最旧记录。过期内容立即从列表/召回过滤；下次接受或补偿时推进 TTL 墓碑。

语义候选须属于同一用户、状态为 READY、存活且在数据库资格查询时尚未过期，排除自身、陌生 ID、他人和墓碑。外部语义搜索完成后，丢弃已接受正文前会在同一短事务内取得用户和目标记忆的锁，再查候选资格。至少一个仍有效时才按本次租约标记 SEMANTIC_DUPLICATE 并清正文。所有原候选此时都已失效则保留正文，由持有原租约的任务释放占用，后续可显式重试。查询失败仍保持 PENDING。召回只采用供应商给出的 ID 与排序，正文来自数据库。[并发回归](plans/20261102-memory-semantic-delete.md)

手动删除、TTL、容量、语义去重及管理员删用户均清正文、清旧错误、保留 ID/hash 和删除原因。用户删除沿用原自删、知识/文件和最后管理员护栏，事务失败整体回滚；表存在时开关关闭也执行此生命周期清理，探测异常不绕过。已删 owner 的墓碑允许当前存活管理员补偿，但绝不重新索引或激活正文。

删除不抢走在途 claim。迟到或未知 upsert 发现墓碑后重新排 DELETE_PENDING，不接管新 token；即便进程在远端写入后崩溃，后续召回也经数据库过滤不可见。DELETED 仍可重核验，以覆盖确认删除之后迟到的写入。

## 管理 API

所有接口要求 JWT 且当前用户仍存在，不信任请求 userId；不返回 hash、claim/token 或原始内部错误。

| 方法与路径 | 权限与参数 |
| --- | --- |
| GET `/api/memory/status` | 当前存活用户，可用布尔状态 |
| GET `/api/memory` | 当前用户；page/size，size 最大100；includeDeleted 可查看墓碑元数据，清除正文永不返回 |
| DELETE `/api/memory/{id}` | 当前用户所属记录，重复删除幂等 |
| POST `/api/memory/retry` | 当前用户；limit 默认10、上限20；每分钟3次 |
| POST `/api/admin/memory/retry-deletions` | 当前存活管理员并通过现有 requireAdmin；仅墓碑、零 embedding；limit 默认10、上限20，每分钟3次 |

每批固定候选、每 ID 至多一次；返回 processed/ready/deleted/pending/busy 计数，不代表全部恢复。用户 PENDING 与 DELETE_PENDING 同优先级按 updated_at/id 轮转，失败也更新时间，DELETED 使用剩余预算。管理员只扫墓碑并按更新时间轮转。没有自动 POST 重发、后台队列或调度器。

## 验证和边界

离线专项通过 `scripts/test-offline.py --test DurableMemoryServiceTest,MemoryControllerTest ...` 运行，SDK 构造和 embedding 全受控，不加载 Boot 或应用凭据。真实 SQL 仅使用固定隔离入口：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-learning-mysql.ps1 -Suite MemoryDurability
```

runner 创建唯一临时 datadir、随机非3306 loopback端口、schema/最小权限账号，核验实例身份并清理自身资源。测试实际新 DDL、Mapper、Spring 事务及两连接并发；不要将这些入口指向现有数据库。

本版不保证精确一次外部执行、物理立即空、撤回在途响应、不同正文强语义唯一或聊天跨 HTTP 事件重放幂等。补偿可能再次 embedding。墓碑元数据长期保留，不受正文容量上限约束，本轮没有压缩机制。无真实模型/向量/生产/现有数据库/OSS验收、旧数据导入或自动重建。
