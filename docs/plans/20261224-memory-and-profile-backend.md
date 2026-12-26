# Round 77A 任务契约：P2-4 后端（L2 可见可编辑长期记忆 + L3 个人研习薄弱点与掌握度画像）

- 状态：[x] 已完成（2026-12-24 离线 85 类 / 785 项 0 失败，独立安全与 SQL 审查一次 PASS）
- 对应路线图：`docs/ROADMAP-V2-OPTIMIZATION.md` -> `P2-4`
- 负责角色：Round 77A Backend Implementer（单写者，仅限后端 Java / MyBatis XML / 后端测试 / `scripts/test-offline.py`）
- 严禁触碰：`frontend/**`、`pom.xml`、真实数据库、任何 `git commit` / `git push` / ECS 部署命令。

---

## 1. 目标与核心原则

1. **L2 可见可编辑持久化记忆**：
   - 补齐用户侧手动新增（`POST /api/memory`）、行内编辑（`PUT /api/memory/{id}`）与可选关键词检索（`GET /api/memory?q=...`）。
   - 修复 `memory.persistence.enabled=false` 或 `durable_memory` 未建表时 `GET /api/memory` 直接抛 `BusinessException` 导致前端弹红错的问题：改为校验登录/用户有效后优雅返回 HTTP 200 `{ available: false, page, size, total: 0, list: [] }`；写操作（新增/编辑/删除/重试）维持严格 fail-closed。
   - 增强 `GET /api/memory/status` 返回字段（保留 `enabled`、`available`，补充 `reason`、`maxLength`、`maxPerUser`、`governanceEnabled`）。
2. **L3 个人研习薄弱点与掌握度画像（零新增表、立即可用）**：
   - 新增只读聚合接口 `GET /api/learning/profile`，复用 `knowledge`、`knowledge_file`、`learning_record`、`learning_answer_attempt`、`learning_review_schedule`，按多层表可用性逐层降级，绝不因未迁移表而 500。
   - 输出全局掌握率、分书目/分类掌握进度及 Top 8 薄弱章节（含优先级原因标签、SM-2 参数与原文 `fileId`/`nodeId` 定位信息）。

---

## 2. 详细接口与实现规格

### 2.1 L2 长期记忆接口与服务

1. **`GET /api/memory/status`**
   - 保持 `user()` 鉴权（删除/失效用户继续抛出 `"用户不存在或已失效"`）。
   - 返回 `LinkedHashMap`：
     - `enabled` (`boolean`): `memory.persistence.enabled`
     - `available` (`boolean`): `memory.available()`
     - `reason` (`String`, 可用时为 `null`): 不可用原因枚举 `"disabled"` | `"table_missing"` | `"config_invalid"`
     - `maxLength` (`int`): 单条最大长度（默认 200）
     - `maxPerUser` (`int`): 单用户活跃上限（默认 500）
     - `governanceEnabled` (`boolean`)
2. **`GET /api/memory?page=1&size=10&includeDeleted=false&q=`**
   - `MemoryController.list` 新增可选参数 `@RequestParam(required = false) String q`。
   - **重要兼容约束**：当 `q == null || q.isBlank()` 时调用既有 4 参 `memory.list(user, page, size, includeDeleted)`，绝不破坏 `MemoryControllerTest` 对 4 参方法的 Mockito 校验；当 `q` 非空时调用 5 参重载 `memory.list(user, page, size, includeDeleted, q)`。
   - 在 `DurableMemoryService.list` 中：**先调用 `requireUser(userId)`**（保留已删除 JWT 返回 `"用户不存在或已失效"` 契约），随后若 `!available()`，直接返回 `new MemoryPageVO(false, p, s, 0L, List.of())`。
   - 关键词检索时对 `q.trim()` 做 LIKE 通配符转义（`\` -> `\\`, `%` -> `\%`, `_` -> `\_`），使用 `ESCAPE '\\'` 安全绑定参数，限制长度（如超 `maxLength` 截断或安全匹配），严禁 `${}` 拼接。
   - 继续在 `MemoryRecordVO` 中屏蔽 `contentHash`、`claimToken` 和原始异常 `lastError`。
3. **`POST /api/memory`**
   - 新增 `MemoryWriteDTO`（字段 `String content`）。
   - 控制器：先 `user()` 校验登录与用户存在，再调用 `limits.check(user, "memory-write", 20)`，再调用 `memory.create(user, dto == null ? null : dto.getContent())`。
   - `DurableMemoryService.create(Long userId, String content)`：
     - 先调 `requireAvailable(userId)`（确保失效用户优先报 `"用户不存在或已失效"`，不可用时 fail-closed 报 `"记忆持久化暂不可用"`）。
     - `String trimmed = content == null ? "" : content.trim();`
     - 校验 `!trimmed.isEmpty()`（否则 `BusinessException("记忆内容不能为空")`）及 `trimmed.length() <= maxLength`（否则 `BusinessException("记忆内容不能超过 " + maxLength + " 字")`）。
     - 委托既有 `accept(userId, trimmed)` 完成短事务写入、去重、上限淘汰与事务外向量化同步，返回 `MemoryRecordVO`。**严禁改动 `accept(userId, content)` 原有截断与空白保留契约！**
4. **`PUT /api/memory/{id}`**
   - 控制器：先 `user()`，再 `limits.check(user, "memory-write", 20)`，再调用 `memory.edit(user, id, dto == null ? null : dto.getContent())`。
   - `DurableMemoryService.edit(Long userId, String id, String content)`：
     - **顺序铁律（匹配 `BackendInputBoundaryAndConcurrencyTest`）**：
       1. `requireAvailable(userId)`
       2. `if (!isValidMemoryId(id)) throw new BusinessException("记忆不存在或无权访问");`（1..36 可打印 ASCII `0x20..0x7E`，绝不透传非法 ID 到持久化层）
       3. 校验 `trimmed` 非空且 `trimmed.length() <= maxLength`。
     - `MemoryPersistence.edit(Long userId, String id, String content)` 短事务（`@Transactional`）：
       - `lockUser(userId)` → `expire(userId)` → `lockRecord(id)`。
       - 若 `row == null || !userId.equals(row.getUserId()) || row.getLiveMarker() == null`（或已过期），抛 `BusinessException("记忆不存在或无权访问")`。
       - 计算 `newHash = sha256(content)`：若与 `row.getContentHash()` 相同，幂等返回不触发重算。
       - 若 `mapper.findLive(userId, newHash)` 命中另一条活跃记录（`!id.equals(existing.getId())`），抛 `BusinessException("已存在相同内容的记忆")`。
       - 调用 `MemoryMapper.updateContent(id, userId, content, newHash)`：更新 `content`、`content_hash`，重置 `sync_state='PENDING'`、`claim_token=NULL`、`claim_until=NULL`、`attempt_count=0`、`last_error=NULL`、`updated_at=GREATEST(CURRENT_TIMESTAMP(6), TIMESTAMPADD(MICROSECOND, 1, updated_at))`（条件 `WHERE id = #{id} AND user_id = #{userId} AND live_marker = 1`）。捕获 `DuplicateKeyException` 转抛 `BusinessException("已存在相同内容的记忆")`。
     - 事务提交后，若内容有变更，调用 `process(id, userId, false, false, false)` 重新向量化并覆盖远端同 `id` 向量，返回最新 `MemoryRecordVO`。

### 2.2 L3 个人研习薄弱点与掌握度画像

1. **新增独立接口与组件（不改 `LearningController` 和 `LearningRecordMapper.xml` 既有 SQL）**：
   - `src/main/java/com/yansheng/aiknowledgebase/vo/LearningProfileVO.java`（含嵌套静态类/record：`BookStatVO`、`CategoryStatVO`、`WeakChapterVO`）
   - `src/main/java/com/yansheng/aiknowledgebase/mapper/LearningProfileMapper.java` + `src/main/resources/mapper/LearningProfileMapper.xml`
   - `src/main/java/com/yansheng/aiknowledgebase/service/LearningProfileService.java`
   - `src/main/java/com/yansheng/aiknowledgebase/controller/LearningProfileController.java`（`@RequestMapping("/api/learning")`，`@GetMapping("/profile")`）
2. **鉴权**：按 `LearningReviewController` 同款方式从 `UserContext.getUserId()` 校验当前登录用户（未登录抛 401/未登录异常），不消耗 `ChatQuotaService` 与 `chat` 限流。
3. **响应字段（与前端严格逐字对齐）**：
   - 顶层 `LearningProfileVO`：
     - `recordsAvailable` (`boolean`)
     - `scheduleEnabled` (`boolean`)
     - `totalBooks` (`int`)
     - `totalRecords` (`int`)
     - `answeredCount` (`int`)
     - `masteredCount` (`int`)
     - `dueCount` (`int`)
     - `weakCount` (`int`)
     - `overallMasteryRate` (`double`，`totalRecords == 0 ? 0.0 : Math.round(masteredCount * 1000.0 / totalRecords) / 10.0`)
     - `books` (`List<BookStatVO>`): `knowledgeId`, `title`, `category`, `recordCount`, `answeredCount`, `masteredCount`, `dueCount`, `weakCount`, `masteryRate`
     - `categories` (`List<CategoryStatVO>`): `category`, `bookCount`, `recordCount`, `masteredCount`, `dueCount`, `weakCount`, `masteryRate`（由 `books` 聚合，空白分类归为 `"未分类"`）
     - `weakChapters` (`List<WeakChapterVO>`, 最多 8 条): `recordId`, `knowledgeId`, `knowledgeTitle`, `fileId`, `fileName`, `nodeId`, `chapterTitle`, `question`, `reason`, `easeFactor`, `intervalDays`, `lastRating`, `dueAt`
4. **多层降级探测**：
   - 所有表探针均包裹 `try/catch (DataAccessException)` 返回 `false`。
   - 先查当前用户 `knowledge` 书目基础列表（确保即使 `learning_record` 未建表也能返回 `totalBooks` 与 `books` 零记录列表、`recordsAvailable=false`）。
   - 探针 1：`learningRecordMapper.schemaAvailable()` -> 若 `false`，直接返回基础画像。
   - 探针 2：`learningProfileMapper.attemptSchemaAvailable()`（探测 `learning_answer_attempt` 表）-> 决定动态 SQL `<if test="withAttempt">` 是否子查询 `learning_answer_attempt`。
   - 探针 3：`learningReviewScheduleMapper != null && learningReviewScheduleMapper.schemaAvailable()` -> 决定动态 SQL `<if test="withSchedule">` 是否 `LEFT JOIN learning_review_schedule`。
   - 外层对学习记录聚合查询再加 `try/catch (DataAccessException)` 记 `WARN` 日志并降级返回基础画像（`recordsAvailable=false`），确保永远不 500。
5. **归属隔离与口径**：
   - 所有 SQL 强制过滤 `k.user_id = #{userId}`、`kf.user_id = #{userId}`、`r.user_id = #{userId}`。
   - `is_due` 与 Round 76 SM-2 规则一致（当 `withSchedule` 且 `s.record_id IS NOT NULL AND s.updated_at >= last_answered_at` 取 `s.next_review_at`，否则 `GREATEST(COALESCE(s.next_review_at, DATE_ADD(last_answered_at, INTERVAL 24 HOUR)), DATE_ADD(last_answered_at, INTERVAL 24 HOUR))`；未启用 schedule 取 `DATE_ADD(last_answered_at, INTERVAL 24 HOUR)`）。
   - `is_mastered`：`is_answered = 1 AND is_due = 0 AND (COALESCE(r.answered_after_reveal, 0) = 0 OR attempt_count > 0)`，且当 `withSchedule` 时要求 `COALESCE(s.last_rating, '') NOT IN ('again', 'hard') AND COALESCE(s.ease_factor, 2.50) >= 2.20`。
   - `is_weak`：已作答记录满足任一条件：`is_due = 1`，或（`withSchedule` 且 `s.last_rating IN ('again', 'hard') OR s.ease_factor < 2.20`），或 `COALESCE(r.answered_after_reveal, 0) = 1`。
   - `weakChapters` `reason` 优先级枚举（严格一致）：`"due"` > `"rating_again"` > `"rating_hard"` > `"low_ease"` > `"after_reveal"`；排序按优先级升序，再按 `dueAt ASC` / `easeFactor ASC` / `answeredAt DESC, r.id DESC`，`LIMIT 8`。

---

## 3. 禁止破坏的既有单测契约

- 保持 `DurableMemoryService` 10 参构造器签名不变。
- 保持 `MemoryController` 3 参构造器签名不变。
- 保持 `LearningController`、`LearningRecordService`、`LearningReviewService`、`LearningRecordMapper.xml` 既有 SQL 与构造器签名不变。
- 保持 `MemoryMapper.schemaAvailable()` 与 `LearningRecordMapper.schemaAvailable()` 不变。
- 所有新增离线测试类必须加入 `scripts/test-offline.py` 的 `OFFLINE_TESTS` 元组。

---

## 4. 验收测试要求

1. 扩充 `MemoryControllerTest` 与 `DurableMemoryServiceTest`：
   - `GET /api/memory/status` 返回新增字段且保留 `available`/`enabled`；
   - `GET /api/memory` 在 `!available()` 时返回 200 + `available=false` 空列表（已删除用户仍报错）；
   - `GET /api/memory?q=...` 转义 LIKE 通配符并过滤；
   - `POST /api/memory` 正常新增、空串/超长拒绝、不可用 fail-closed、限流 `memory-write`；
   - `PUT /api/memory/{id}` 正常编辑+重置 `PENDING`+清 `claim_token`+重算向量、内容未变幂等、重复内容报错、非 ASCII/超长 ID 拦截（不查库）、失效用户优先报错、跨用户越权拒绝、限流 `memory-write`。
2. 新增 `LearningProfileServiceTest`（并加入 `scripts/test-offline.py`）：
   - 全表可用（含 SM-2 + attempt）聚合计算、masteryRate 精度、categories 聚合、Top 8 薄弱章节排序与 `reason` 优先级；
   - `learning_record` 缺表降级（返回书目、0 记录、`recordsAvailable=false`、绝不查学习表）；
   - `learning_answer_attempt` 或 `learning_review_schedule` 缺表时的动态降级；
   - SQL 异常兜底降级不 500；
   - 解析 `LearningProfileMapper.xml` 校验强制 `user_id` 归属隔离与 `LEFT JOIN learning_review_schedule` / `withAttempt` / `withSchedule` 守卫。
3. 新增 `LearningProfileControllerTest`（或并在 `LearningProfileServiceTest` 中覆盖未登录拒访 + 正常返回，若拆独立类同样加入 `scripts/test-offline.py`）。
4. 运行 `python scripts/test-offline.py` 全部通过（0 Failures / 0 Errors / 0 Skipped）。
