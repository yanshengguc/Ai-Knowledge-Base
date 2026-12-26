# Round 71A 任务契约：自定义跳转点与图谱卡片聚合后端安全/环路/边界加固

- **任务身份**：`run_id=bug-sweep-20261222-71a-dev` / `task_id=BUG-SWEEP-71A` / `revision=1` / `dispatch_id=71a-waypoint-backend-guards-impl`
- **工作区**：`C:\Users\yansheng\IdeaProjects\Ai-Knowledge-Base`（共享工作区当前仅此单一写者）
- **状态**：`[x]` 已完成（独立复核 PASS + 主控全量离线 79 类 / 728 项回归通过）

## 用户目标与验收边界

对自定义跳转点（`WaypointController` / `WaypointServiceImpl` / `WaypointMapper.xml`）及卡片/图谱聚合（`GraphServiceImpl` / `KnowledgeServiceImpl`）补齐与项目 Rounds 60–70 一致的安全隔离、DAG 环路校验、异常收口与离线测试白名单保护：

1. **双重归属校验与 `UserContext` 判空（P1-1）**：
   - `WaypointServiceImpl.requireUser()` 校验 `UserEntity user = UserContext.get()`、`user.getId() != null && user.getId() > 0`、`user.getUsername() != null && !user.getUsername().isBlank()`，任一不满足抛 `BusinessException("未登录")`；
   - `WaypointServiceImpl.create()` 在校验 `file.getUserId()` 与 `knowledge.getUserId()` 外，同步校验 `user.getUsername().equals(knowledge.getAuthor())`（对齐 `OwnershipUserIdIsolationTest` 同名重注册旧 JWT 防护基线）。
2. **多步循环引用 DAG 拦截（P1-2）**：
   - `WaypointServiceImpl.verifyTargetOwned(userId, selfId, targetId)` 在 `selfId != null` 更新目标链时，不仅拦直接自环 `selfId.equals(targetId)`，还沿 `targetWaypointId` 链向后追踪（带 `visited` 防护与安全步数上限），若能回到 `selfId`（如 `A → B → A` 或 `A → B → C → A`）或遇到环路，抛出 `BusinessException("不能形成循环跳转链")`。
3. **控制器空体防御与写路径异常收口（P2-4）**：
   - `WaypointController.create` / `update` 使用 `@RequestBody(required = false)` 并显式拦截 `dto == null` 抛 `BusinessException("请求参数不能为空")`；`update`/`delete` 拦截 `id == null || id <= 0`；
   - `WaypointServiceImpl.create` / `update` 对写库过程中的 `DataAccessException`（如并发删除目标跳转点触发外键冲突）转译为可读 `BusinessException`，`update(id, null)` 显式拦截。
4. **聚合边界稳健性（P3-1 / P3-2）**：
   - `GraphServiceImpl.loadQuestStatsByFile` 与 `KnowledgeServiceImpl.enrichKnowledgeCards` 对 `rows` 中的 `row == null` 显式跳过；若存在 `learningAttemptMapper`（可选 `@Autowired(required = false)`）且其表尚未初始化则安全降级不报错；
   - `GraphServiceImpl` 在加载图谱跳转点计数时避免因 `LIMIT 200` 遗漏文件级计数（可保持 `selectByUser` 建边并优先用 `countByFileForUser` 精准统计 `waypointCount`，未 mock 时兼容回退遍历 `waypoints` 保证旧单测不破）。
5. **离线单测与白名单补齐**：
   - 扩充 `WaypointServiceTest` 覆盖：未登录 / `userId <= 0` / `username == null` 全部 4 个方法 Fail-Closed、同名重注册旧 JWT（`author` 不一致）拒绝创建、跨用户 `targetWaypointId` IDOR 拒绝、多步环路（2 步 `A→B→A` 与 3 步 `A→B→C→A`）拦截、合法链式绑定通过、空 DTO / `id <= 0` 控制器 Standalone MockMvc 拦截、并发 `DataIntegrityViolationException` 转译；
   - 补充 `KnowledgeServiceImpl.enrichKnowledgeCards` 边界测试（可加到 `ListPaginationTest` 或 `WaypointServiceTest`）；
   - 将 `WaypointServiceTest` 纳入 `scripts/test-offline.py` 的 `OFFLINE_TESTS` 白名单。

## 允许写入文件

- `src/main/java/com/yansheng/aiknowledgebase/controller/WaypointController.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/impl/WaypointServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/impl/GraphServiceImpl.java`
- `src/main/java/com/yansheng/aiknowledgebase/service/impl/KnowledgeServiceImpl.java`
- `src/test/java/com/yansheng/aiknowledgebase/WaypointServiceTest.java`
- `src/test/java/com/yansheng/aiknowledgebase/GraphServiceTest.java`（如需补充断言）
- `scripts/test-offline.py`

## 验证命令

- `python scripts/test-offline.py --test WaypointServiceTest,GraphServiceTest,ListPaginationTest,OwnershipUserIdIsolationTest`
- 不修改任何数据库或线上环境，不执行 git commit。
