# 2026-11-24 Fix P2 Missing `UserContext`/`username` NPE Guards in `KnowledgeServiceImpl` & `FileServiceImpl` (Round 58)

## Background
`KnowledgeServiceImpl.updateKnowledge` and `FileServiceImpl.verifyOwnership` already guard against missing `UserContext` or null `username` with `BusinessException`. Seven sibling methods (`KnowledgeServiceImpl`: `loadFromDb`, `readCache`, `addKnowledge`, `deleteKnowledge`, `createNote`; `FileServiceImpl`: `uploadFile`, `deleteFile`) lacked equivalent null checks and threw uncaught `NullPointerException`.

## Design
- **`KnowledgeServiceImpl.java`**: Consistently guard `userEntity == null || userEntity.getUsername() == null` (and `userId == null` in `addKnowledge`/`createNote`/`deleteKnowledge`), throwing `BusinessException("权限不足")` before any read exposure or mutation.
- **`FileServiceImpl.java`**: Guard `file == null || file.isEmpty()` (`BusinessException("文件不能为空")`), `userId == null` in `uploadFile` (`BusinessException("无权上传")`), and `user.getUsername() == null` in `deleteFile` (`BusinessException("无权删除该文件")`).
- **Tests**: Add offline JUnit 5 + Mockito suite `KnowledgeAndFileUserContextGuardTest` (registered in `scripts/test-offline.py`, `71 -> 72` reviewed offline classes).

## Verification Plan
- **TDD RED -> GREEN**: `KnowledgeAndFileUserContextGuardTest` via `scripts/test-offline.py`.
- **Acceptance (`run_java_final.py`)**: `offline-runner-guards`, 8 focused knowledge/file suites, and all `72` offline Java suites.
