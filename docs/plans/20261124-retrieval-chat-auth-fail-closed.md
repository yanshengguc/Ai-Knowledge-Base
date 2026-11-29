# 2026-11-24 Fix P1 Fail-Open Auth & Unscoped Vector Search in Retrieval & Chat (Round 57)

## Background
`RetrievalController.locate`, `ChatController` (`reserveRun`/`cancelRun`/`chat`/`stream`/`history`/`clear`), and `RetrievalServiceImpl.retrieveTopK` lacked fail-closed `UserContext.getUserId() == null` guards:
- When invoked without `UserContext` populated, `RetrievalServiceImpl.retrieveTopK` fell back to `vectorSearchService.search(queryText, topK * 3)`—an unscoped cross-user vector search across all users' private chunks.
- `ChatController` passed `userId == null` into `RateLimitService` (`rate:chat:null`), `ChatQuotaService` (silent bypass), `ChatRunRegistry`, and `ChatService` (shared `chat:null` conversation history), and threw `NullPointerException` on `dto == null` in `chat`/`stream`.

## Design
- **`RetrievalController.java`**: Enforce `UserContext.getUserId() != null` at the start of `locate(...)`, throwing `BusinessException("用户未登录")`.
- **`ChatController.java`**: Add `requireUserId()` at the start of `reserveRun`, `cancelRun`, `chat`, `stream`, `history`, and `clear`, plus `dto == null` validation in `chat` and `stream`.
- **`RetrievalServiceImpl.java`**: Enforce `UserContext.getUserId() != null` at the entry of `retrieveTopK(...)` before cache access, and eliminate the unscoped `vectorSearchService.search(...)` fallback so retrieval always calls `vectorSearchService.searchForUser(queryText, topK * 3, userId)`.
- **Tests**: Add `ChatAndRetrievalAuthGuardTest` (registered in `scripts/test-offline.py`, `70 -> 71` reviewed classes) and update `RetrievalLocateContractTest`, `RetrievalServiceImplTest`, `RetrievalCacheVisibilityTest` (`anonymousRetrievalDoesNotCreateAnUninvalidatableSharedCache`), and `RetrievalServiceTreeBoostTest` (`boostEnabledButNoUserContextShouldNotQueryOutlineAndKeepBehavior`) to enforce fail-closed unauthenticated retrieval while preserving every authenticated behavior and safety invariant.

## Verification Plan
- **TDD RED -> GREEN**: `ChatAndRetrievalAuthGuardTest` via `scripts/test-offline.py`.
- **Acceptance (`run_java_final.py`)**: `offline-runner-guards`, 7 focused retrieval/chat suites, and all `71` offline Java suites.
