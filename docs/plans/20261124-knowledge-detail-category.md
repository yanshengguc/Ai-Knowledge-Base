# 2026-11-24 Fix P1 Category Loss in `KnowledgeDetailVO` & `KnowledgeServiceImpl.loadFromDb` (Round 56)

## Background
`KnowledgeMapper.xml` (`selectById`) already queries `category`, `KnowledgeEntity` already stores `category`, `frontend/src/types/api.ts` (`KnowledgeDetailVO`) already declares `category?: string`, `Detail.vue` renders `<el-tag v-if="detail.category">`, and `EditKnowledgeDialog.vue` pre-fills `editForm.category = props.detail.category || ''`.
However, backend `KnowledgeDetailVO.java` omitted `private String category;` and `KnowledgeServiceImpl.loadFromDb()` never copied `entity.getCategory()`, hiding the category badge on detail pages and causing every edit saved through `EditKnowledgeDialog.vue` to silently wipe `knowledge.category` to `NULL`.

## Design
- **`src/main/java/com/yansheng/aiknowledgebase/vo/KnowledgeDetailVO.java`**: Add `private String category;`.
- **`src/main/java/com/yansheng/aiknowledgebase/service/impl/KnowledgeServiceImpl.java`**: Copy `vo.setCategory(entity.getCategory());` in `loadFromDb(Long id)` so both cached and Redis-degraded detail responses carry `category`.
- **`src/test/java/com/yansheng/aiknowledgebase/KnowledgeAddValidationTest.java`**: Add offline tests covering `getKnowledgeById` DB-miss/cache-write, Redis-degraded fallback, `null` category preservation, Jackson JSON wire serialization (`"category"`), and detail-to-update category retention.

## Verification Plan
- **TDD RED -> GREEN**: `KnowledgeAddValidationTest` via `scripts/test-offline.py`.
- **Acceptance (`run_java_final.py`)**: `offline-runner-guards`, focused 5 knowledge suites, and full 70-class offline Java suite.
