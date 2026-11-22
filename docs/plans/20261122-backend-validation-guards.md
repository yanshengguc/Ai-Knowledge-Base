# Plan 20261122-51: Backend Service Validation & Empty-Batch Guard Fixes

## Defects (Source-Verified & Offline Unit-Testable)
1. **`KnowledgeServiceImpl.updateKnowledge` (line 329)**: Calls `sanitizeTitle(dto.getTitle())` without validating `dto`/blank `title`/blank `content` or checking `title.isEmpty()` after stripping HTML tags. Inputs like `"<script>alert(1)</script>"` or `"<b></b>"` pass DTO `@NotBlank`, strip to `""`, and persist empty titles in DB (inconsistent with `addKnowledge` and `createNote`). Also lacks a null guard on `UserContext.get()` / `getUsername()`.
2. **`UserServiceImpl.login` (lines 68-84) & `register` (line 48)**:
   - `login(null)` or blank username constructs Redis key `"login:fail:null"` or throws NPE.
   - `login` with an existing `username` and `password == null` calls `passwordEncoder.matches(null, userEntity.getPassword())`, throwing HTTP 500 `IllegalArgumentException("rawPassword cannot be null")` and bypassing the Redis fail-lock counter.
   - `register(null)` throws NPE before `"用户名不能为空"`.
3. **`ChunkServiceImpl.saveChunks` (lines 32-62)**: Checks only `chunks == null || chunks.isEmpty()`. Passing a non-empty list containing only `null`/blank strings skips every item and calls `chunkMapper.insertBatch(chunkList)` with an empty list, producing invalid SQL (`INSERT ... VALUES`) instead of rejecting with `BusinessException("切片内容不能为空")`.

## Scope & Fix
- `KnowledgeServiceImpl.java`: Validate `dto`, blank `title`/`content`, and post-`sanitizeTitle` empty `title`, plus guard `userEntity == null || userEntity.getUsername() == null` in `updateKnowledge`.
- `UserServiceImpl.java`: Reject `dto == null` in `register`; reject `dto == null || dto.getUsername() == null || dto.getUsername().isBlank()` in `login` before touching Redis; guard `dto.getPassword() == null` before `passwordEncoder.matches(...)` so null password safely triggers uniform `"用户名或密码错误"` AND increments the fail-lock counter.
- `ChunkServiceImpl.java`: Throw `BusinessException("切片内容不能为空")` if `chunkList.isEmpty()` after filtering blank entries, before calling `chunkMapper.insertBatch`.
- Tests: Extend `KnowledgeAddValidationTest.java`, add standalone Mockito tests `UserServiceLoginValidationTest.java` and `ChunkServiceSaveTest.java`, and register them in `scripts/test-offline.py` (67 -> 69 reviewed offline suites).

## Verification
- TDD RED -> GREEN per test suite, followed by 3-command offline Java acceptance (`offline-runner-guards`, focused 5 suites, full 69 reviewed offline suites) and independent review before guarded sync.
