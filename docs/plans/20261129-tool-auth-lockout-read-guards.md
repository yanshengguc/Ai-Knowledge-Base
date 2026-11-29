# R64 工具链路 Fail-Closed 鉴权、登录防爆破规范化与知识读取空上下文护栏

## 背景与根因
1. **`FileSearchServiceImpl.execute`（P1）**：未登录（`UserContext.getUserId() == null`）时仍回退调用无用户过滤的全局 `vectorSearchService.search(query, TOP_K)`，存在跨用户文档摘要泄露风险；且 `params == null` 触发未捕获 `NullPointerException`。
2. **`KnowledgeStatsTool.execute`（P1）**：未校验 `UserContext.getUserId()` 即查询聚合统计，且 `counts == null` / `statusRows == null` 触发 `NullPointerException`。
3. **`UserServiceImpl.login`（P1）**：数据库 `user.username` 使用 `utf8mb4_unicode_ci`（大小写不敏感）且注册已做 `trim()`，但登录防爆破 Redis 键直接使用原始 `dto.getUsername()`，攻击者可通过 `"Alice"` / `"ALICE"` / `" alice "` 变体反复绕过 5 次失败锁定，且以变体登录成功时无法清除原键计数。
4. **`KnowledgeServiceImpl` 读/导出入口（P2）**：`getKnowledgeList()`、`getKnowledgePage(...)`、`getCategories()`、`exportMarkdown()` 遗漏 `UserContext.getUserId()` 判空拦截，上下文缺失时直传 `null` 并触发未捕获 `NullPointerException`。

## 最小安全修复方案
- **`FileSearchServiceImpl`**：校验 `params == null` 抛 `BusinessException("缺少参数query")`；在 `try` 块前校验 `userId == null || userId <= 0` 抛 `BusinessException("用户未登录")`，彻底移除全局 `vectorSearchService.search(...)` 分支；并对 `results == null` 做空列表保护。
- **`KnowledgeStatsTool`**：入口校验 `userId == null || userId <= 0` 抛 `BusinessException("用户未登录")`，并对 `counts`/`statusRows` 判空兜底。
- **`UserServiceImpl.login`**：统一 `username = dto.getUsername().trim()`，防爆破键规范化为 `"login:fail:" + username.toLowerCase(Locale.ROOT)`，并与注册口径一致按 `username` 查库。
- **`KnowledgeServiceImpl`**：为 `getKnowledgeList`、`getKnowledgePage`、`getCategories`、`exportMarkdown` 补齐 `userId == null || userId <= 0` 抛 `BusinessException("权限不足")` 与 mapper 空列表兜底。
- 对齐历史单测 `FileSearchRankingTest`、`FileSearchServiceIsolationTest`，新增离线单测 `ToolAuthLockoutAndReadGuardTest` 纳入 `scripts/test-offline.py` 白名单（74 → 75 类）。
