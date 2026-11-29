# 2026-11-27 Fix P1 Cross-User Authorization Gap on Same-Username Different-`userId` (Round 60)

## Background
When an admin deletes an empty user account (`AdminServiceImpl.deleteUserGuarded`) and another person registers the same `username` with a new `user.id`, a stale JWT (`id=10, username="alice"`) could bypass username-only ownership checks across `KnowledgeServiceImpl` (`loadFromDb`, `readCache`, `updateKnowledge`), `FileServiceImpl` (`verifyOwnership`, `deleteFile`), and `OutlineIndexServiceImpl` (`verifyOwnership`), because those six paths only compared `user.getUsername().equals(knowledge.getAuthor())` and never verified `ownerId.equals(knowledge.getUserId())`.

## Design
- **`KnowledgeDetailVO.java`**: Add `private Long userId;` so Redis-cached detail VOs retain numeric ownership identity.
- **`KnowledgeServiceImpl.java`**:
  - Copy `vo.setUserId(entity.getUserId())` in `loadFromDb` and enforce `ownerId != null && ownerId > 0 && ownerId.equals(entity.getUserId())` alongside `username.equals(author)` in `loadFromDb` and `updateKnowledge`.
  - In `readCache`, require valid `ownerId`/`username`, treat pre-upgrade cached entries with `cachedVO.getUserId() == null` as a safe cache miss (`return null` so `loadFromDb` verifies DB `user_id` and refreshes cache), and reject mismatched `userId` or `author` with `BusinessException("权限不足")`.
- **`FileServiceImpl.java` & `OutlineIndexServiceImpl.java`**: Enforce `ownerId != null && ownerId > 0 && ownerId.equals(knowledge.getUserId())` alongside `username.equals(author)` in `verifyOwnership` and `deleteFile`.
- **Tests**: Add `OwnershipUserIdIsolationTest` (registered in `scripts/test-offline.py`, `72 -> 73` reviewed offline suites) and populate matching `userId` on synthetic fixtures in `FileContentTest`, `KnowledgeCacheLockRetryTest`, `OutlineIndexServiceTest`, `OutlineRebuildSafetyTest`, and `KnowledgeAndFileUserContextGuardTest`.

## Verification Plan
- **TDD RED -> GREEN**: `OwnershipUserIdIsolationTest` via `scripts/test-offline.py`.
- **Acceptance (`run_java_final.py`)**: `offline-runner-guards`, 10 focused ownership/knowledge/file/outline suites, and all `73` offline Java suites.
