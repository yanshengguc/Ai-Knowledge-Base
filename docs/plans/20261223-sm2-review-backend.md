# Round 76A 后端任务契约：SM-2 动态遗忘曲线间隔重复复习升级（P2-3）

- **任务身份**：`run_id=sprint-20261223-76a-be-dev` / `task_id=FEAT-76A-BE` / `revision=1` / `dispatch_id=76a-sm2-review-backend-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`（后端唯一写者，严禁修改 `frontend/`）
- **状态**：`[x]` 已完成（独立复核一次 PASS，纳入全量 83 类 / 770 项离线回归 0 失败）

## 用户目标与验收边界

将既有固定 24 小时到期复习升级为 **SM-2 动态间隔重复（遗忘曲线）**，同时保持 **100% 向后兼容与表缺失平滑降级**（未执行新表迁移 SQL 时系统无缝退回 24 小时口径，绝不 500，绝不破坏 `learning_record` 16 列 `schemaAvailable()` 校验与既有 82 类离线单测）。

1. **增量数据库迁移（严禁 `ALTER TABLE learning_record`）**：
   - 新增 `docs/migrations/20261223-learning-review-schedule.sql`：创建独立子表 `learning_review_schedule`：
     - `record_id BIGINT NOT NULL PRIMARY KEY`
     - `ease_factor DECIMAL(4,2) NOT NULL DEFAULT 2.50`
     - `interval_days INT NOT NULL DEFAULT 1`
     - `repetitions INT NOT NULL DEFAULT 0`
     - `last_rating VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL`
     - `next_review_at DATETIME NOT NULL`
     - `updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP`
     - `INDEX idx_review_schedule_next (next_review_at, record_id)`
     - `CONSTRAINT fk_review_schedule_record FOREIGN KEY (record_id) REFERENCES learning_record(id) ON DELETE CASCADE`
   - 在 `docs/schema.sql` 末尾追加注释说明该增量迁移脚本路径（不修改既有表 DDL）。

2. **实体 / DTO / VO / Mapper**：
   - 新增 `LearningReviewScheduleEntity.java`、`LearningReviewRateDTO.java`（`rating` 字段）、`LearningReviewScheduleVO.java`（`recordId`, `easeFactor`, `intervalDays`, `repetitions`, `lastRating`, `nextReviewAt`, `updatedAt`）。
   - `LearningReviewItemVO.java` 向后兼容新增 4 个可选字段：`Integer intervalDays`、`Integer repetitions`、`String lastRating`、`Boolean scheduleAvailable`（保留既有字段与构造器不变）。
   - 新增 `LearningReviewScheduleMapper.java` 与 `src/main/resources/mapper/LearningReviewScheduleMapper.xml`：
     - `boolean schemaAvailable()`：仿 `LearningFeedbackHistoryMapper.xml` 校验表结构、InnoDB、PK(`record_id`)、`learning_record(id) ON DELETE CASCADE`；
     - `LearningReviewScheduleEntity selectOwnedByRecord(@Param("recordId") Long recordId, @Param("userId") Long userId)`（联表 `learning_record r JOIN knowledge_file f JOIN knowledge k` 校验 `r.user_id = #{userId} AND k.user_id = #{userId}`）；
     - `int upsertOwned(...)`：仅当目标 `learning_record` 属于当前用户（`r.user_id = #{userId} AND k.user_id = #{userId}`）且 `r.answer IS NOT NULL AND r.answered_at IS NOT NULL` 时插入/更新，`next_review_at = DATE_ADD(CURRENT_TIMESTAMP, INTERVAL #{intervalDays} DAY)`（统一使用 DB 时钟）。
   - `LearningRecordMapper.java` & `LearningRecordMapper.xml`：
     - **严禁改动**既有 `schemaAvailable()`、`selectDueReviews(userId)` 与 `selectQuestProgressByUser(userId)`；
     - 新增 `selectDueReviewsWithSchedule(@Param("userId") Long userId)` 与 `selectQuestProgressWithScheduleByUser(@Param("userId") Long userId)`：
       - `LEFT JOIN learning_review_schedule s ON s.record_id = r.id`；
       - 兼容逻辑：`effective_due_at = CASE WHEN s.record_id IS NOT NULL AND s.updated_at >= last_answered_at THEN s.next_review_at ELSE GREATEST(COALESCE(s.next_review_at, DATE_ADD(last_answered_at, INTERVAL 24 HOUR)), DATE_ADD(last_answered_at, INTERVAL 24 HOUR)) END`（保证复答后跳过自评也会按至少 24h 退出当前到期队列，不会卡死）；
       - `selectDueReviewsWithSchedule` 返回 `effective_due_at AS due_at` 及 `s.interval_days`、`s.repetitions`、`s.last_rating`，过滤 `effective_due_at <= CURRENT_TIMESTAMP`，按 `effective_due_at ASC, record_id ASC LIMIT 20`。

3. **SM-2 算法服务与接口**：
   - 新增 `LearningReviewScheduleService.java`：
     - 纯函数 `ScheduleComputation computeNext(BigDecimal currentEase, Integer currentInterval, Integer currentReps, String rating)`：
       - 默认初始态：`ease = 2.50`，`interval = 0`，`reps = 0`；
       - `again`：`reps = 0`，`interval = 1`，`ease = max(1.30, ease - 0.20)`；
       - `hard`：`reps = max(1, prevReps)`，`interval = max(1, round(max(1, prevInterval) * 1.2))`，`ease = max(1.30, ease - 0.15)`；
       - `good`：`prevReps == 0 -> 1`、`1 -> 3`、`2 -> 7`、`3 -> 15`、`>= 4 -> max(1, round(prevInterval * ease))`，`reps = prevReps + 1`，`ease` 不变；
       - `easy`：`prevReps == 0 -> 4`、`>= 1 -> max(4, round(max(1, prevInterval) * ease * 1.3))`，`reps = prevReps + 1`，`ease = min(3.00, ease + 0.15)`；
       - 所有 `intervalDays` 上限钳制在 `365`（防溢出）。
     - `boolean available()`：安全 `try/catch (DataAccessException)` 探测 `scheduleMapper.schemaAvailable()`；
     - `LearningReviewScheduleVO rate(Long recordId, String rating)`：校验登录态（`UserContext.get()` 与 `userId > 0`）、`recordId > 0`、`rating` 归一化仅允许 `again/hard/good/easy`、校验 `available()`、执行限流（若注入 `RateLimitService`，`check(userId, "learning-review-rate", 20)`）、查当前归属记录（含校验存在且已保存首次回答，不存在或无权限抛 `BusinessException`）、计算下一间隔并 `upsertOwned` 后回查返回 `LearningReviewScheduleVO`。
   - `LearningReviewService.java`：使用 `@Autowired(required = false)` setter 注入 `LearningReviewScheduleService`（**保留原 2 参构造器不变**），`list()` 探测 `scheduleService != null && scheduleService.available()`：可用时走 `records.selectDueReviewsWithSchedule(userId)` 并将每个 item 标 `scheduleAvailable = true`；不可用时走原 `records.selectDueReviews(userId)` 并标 `scheduleAvailable = false`。
   - `LearningReviewController.java`：新增 `POST /api/learning/review/{recordId}/rate`（`@RequestBody(required = false) LearningReviewRateDTO dto`，显式校验 `recordId` 与 `dto` 非空；通过 `@Autowired(required = false)` setter 注入 `LearningReviewScheduleService`，保留原单参构造器不变！）。
   - `GraphServiceImpl.java` & `KnowledgeServiceImpl.java`：均使用 `@Autowired(required = false)` setter 注入 `LearningReviewScheduleMapper`（或 `LearningReviewScheduleService`），仅在 `available() == true` 时调用 `selectQuestProgressWithScheduleByUser(userId)`，否则走原 `selectQuestProgressByUser(userId)`（并继续捕获表缺失异常安全降级）。

4. **测试与白名单（严禁新增 Maven 依赖）**：
   - 新增 `src/test/java/com/yansheng/aiknowledgebase/LearningReviewScheduleServiceTest.java`：覆盖 SM-2 全 4 档评分序列、`easeFactor` 上下限（`1.30 ~ 3.00`）、`intervalDays` 上限 `365`、表缺失降级、匿名/非法 `recordId`/非法 `rating`/越权拦截、以及 Standalone MockMvc 测 `POST /api/learning/review/{recordId}/rate`（含空体与合法响应）。
   - 扩充 `LearningReviewServiceTest.java` 与 `GraphServiceTest.java` 验证 `scheduleAvailable == true` 与 `false` 两条路径均正常工作。
   - 将 `LearningReviewScheduleServiceTest` 加入 `scripts/test-offline.py` 的 `OFFLINE_TESTS`。

## 验证命令

- `python scripts/test-offline.py --test LearningReviewScheduleServiceTest,LearningReviewServiceTest,LearningAttemptServiceTest,LearningRecordServiceTest,GraphServiceTest`
- 严禁修改 `frontend/`、`pom.xml`，不执行 git commit/push。
