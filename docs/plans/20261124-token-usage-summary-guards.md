# 2026-11-24 Backend TokenUsage Summary (`embedding.monthCost`/`todayCost`) & Service Boundary Guards (Round 55)

## Background
1. `TokenUsageMapper.xml`'s `selectEmbeddingSummary` omitted `todayCost` and `monthCost`, causing `TokenUsageStrip.vue` to always show `¥0.0000` for monthly embedding cost and exclude embedding spend from `本月费用`. Global `embedding` attribution (`user_id = NULL`) was reviewed and confirmed intentional because vectorization runs in shared/async indexing paths (`EmbeddingServiceImpl`).
2. `TokenUsageServiceImpl.insert` only rejected `promptTokens <= 0 && completionTokens <= 0`, allowing mixed-sign negative counts to flow into `TokenCostProperties.estimate` (producing negative costs, as explicitly flagged in `TokenCostCalculationTest`) and casting `promptTokens + completionTokens` directly to `int` (risking negative wrap-around above `Integer.MAX_VALUE`).
3. `TokenUsageServiceImpl.summary(null)` did not reject unauthenticated calls and returned `null` for `trend` when `selectDailyTrend` returned `null`; `recordChat(null, ...)` did not skip unattributed chat rows.

## Design
- **`src/main/resources/mapper/TokenUsageMapper.xml`**:
  - Add `todayCost` (`create_time >= curdate()`) and `monthCost` (`create_time >= date_format(now(), '%Y-%m-01')`) projections to `selectEmbeddingSummary`, matching `selectChatSummaryByUserId` and `UsageSection`.
- **`src/main/java/com/yansheng/aiknowledgebase/service/impl/TokenUsageServiceImpl.java`**:
  - Guard `recordChat` with `if (userId == null) return;`.
  - Guard `summary` with `if (userId == null) throw new BusinessException("用户未登录");` and default null `trend` to `Collections.emptyList()`.
  - Clamp negative token inputs to `0L` in `insert`, compute overflow-safe total and saturate stored `Integer` fields at `Integer.MAX_VALUE`, and compute `costCny` from non-negative `long` counts without altering `TokenCostProperties`.

## Verification Plan
- **TDD RED -> GREEN offline suite**: new `TokenUsageServiceAndMapperTest` (MyBatis `XMLMapperBuilder` offline XML validation + `TokenUsageServiceImpl` Mockito tests), registered in `scripts/test-offline.py` (`69 -> 70` reviewed classes).
- **Acceptance (`run_java_final.py`)**: `offline-runner-guards`, focused 5-suite run (`TokenUsageServiceAndMapperTest`, `TokenCostCalculationTest`, `AdminServiceTest`, `LearningFeedbackServiceTest`, `LearningSelfCheckServiceTest`), and full 70-class offline Java suite.
