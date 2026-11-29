# 2026-11-27 Backend Input-Length Boundaries, Concurrent Duplicate User Creation & Non-ASCII Memory ID Guards (Round 61)

## Background
1. `UserServiceImpl.register` and `AdminServiceImpl.createUser` did not validate `VARCHAR(50)` length bounds for `username`/`nickname` or catch `DuplicateKeyException` under concurrent duplicate registration/creation (and `register` did not trim `username`).
2. `NoteDTO.source` and `KnowledgeServiceImpl.createNote` did not bound `source` length before building `"text/markdown;source=" + source.trim()` for `knowledge_file.file_type` (`VARCHAR(255)`).
3. `DurableMemoryService.delete` forwarded unvalidated non-ASCII or >36-char path IDs to MySQL `CHAR(36) CHARACTER SET ascii COLLATE ascii_bin`, triggering unhandled collation errors (500).

## Design
- **`UserServiceImpl.java` & `AdminServiceImpl.java`**: Trim `username` in `register`, enforce `<= 50` chars on `username` and `nickname`, and translate `DuplicateKeyException` to `BusinessException("用户已经存在")`.
- **`NoteDTO.java` & `KnowledgeServiceImpl.java`**: Enforce `source` length `<= 233` chars (both Jakarta `@Size` and service-layer check) so `file_type` stays within `VARCHAR(255)`.
- **`DurableMemoryService.java`**: After `requireAvailable(userId)`, validate `id` is non-blank printable ASCII of length `<= 36` before touching `persistence.delete`, throwing `BusinessException("记忆不存在或无权访问")` on invalid/non-ASCII IDs.

## Verification Plan
- **TDD RED -> GREEN**: `BackendInputBoundaryAndConcurrencyTest` via `scripts/test-offline.py` (`73 -> 74` reviewed offline suites).
- **Acceptance (`run_java_final.py`)**: `offline-runner-guards`, 7 focused suites, and all `74` offline Java suites.
