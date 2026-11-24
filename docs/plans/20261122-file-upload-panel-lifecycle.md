# 2026-11-22 FileUploadPanel Polling Cancellation, Empty-Token Guard & Cross-Tab Auth Boundary (Round 53)

## Background
`FileUploadPanel.vue` guarded stale upload and polling continuations using `generation`, `activeRun`, `props.knowledgeId`, and `userStore.token`, but four lifecycle gaps remained:
1. `getFileById` in `frontend/src/api/modules/knowledge.ts` was the last read-only `GET` endpoint without `signal?: AbortSignal`, so leaving the detail view, deleting the file (`resetIf`), switching entries/accounts, or selecting a new file left an in-flight polling `GET /api/file/:id` hanging on the network.
2. `FileUploadPanel.vue` only watched `userStore.token` string equality and never subscribed to `onAuthChange` or validated `getAuthContext()`/`isAuthContextCurrent()`, missing cross-tab `localStorage.clear()` + same-token restore session boundaries.
3. `pollOnce()` treated every rejected promise as a transient network failure and incremented `pollingFailures`, even on `axios.isCancel(error)` / aborted signals.
4. `onUpload()` lacked a non-empty auth token precondition check.

## Design
- **`frontend/src/api/modules/knowledge.ts`**:
  - Add optional `signal?: AbortSignal` parameter to `getFileById(id: number, signal?: AbortSignal)` forwarding `{ signal }` to `request.get`.
  - Keep mutating `uploadFile` without `AbortSignal` (consistent with `addKnowledge`, `createNote`, `deleteFile`, `rebuildOutline`).
- **`frontend/src/views/knowledge/components/FileUploadPanel.vue`** (`<script setup>` only; `<template>` and `<style>` unchanged):
  - Manage `pollController: AbortController | null` via `abortPoll()`, called inside `stopPolling()` and before starting a new poll request in `pollOnce()`.
  - Pass `controller.signal` to `getFileById(fileId, controller.signal)` and ignore cancellation errors (`axios.isCancel(error) || controller.signal.aborted || !isCurrent(run)`) without incrementing `pollingFailures` or rescheduling.
  - Capture `auth: getAuthContext()` on `UploadRun`, verify `isAuthContextCurrent(run.auth)` in `isCurrent(run)`, subscribe to `onAuthChange(invalidateRun)` alongside the `[props.knowledgeId, userStore.token]` watcher, and unsubscribe in `onBeforeUnmount`.
  - Require a non-empty auth token (`userStore.token` and `auth.token`) in `onUpload()`.

## Verification Plan
- **TDD RED -> GREEN logic suite**: `frontend/scripts/test-file-lifecycle.mjs`.
- **Regression logic suites**: `test-file-index-retry.mjs`, `test-file-delete-lifecycle.mjs`, `test-mutation-drafts.mjs`, `test-auth-session.mjs`.
- **Static-dist Playwright suites (desktop 1440x900 & mobile 375x812)**: `verify-file-lifecycle.cjs` (verifying active poll abort on navigation and on cross-tab `clear()`+same-token restore, while preserving late accepted upload non-abort control), `verify-knowledge-detail-lifecycle.cjs`, `verify-file-delete-snapshot.cjs`, `verify-file-delete-lifecycle.cjs`.
- **Type & build check**: `npx vue-tsc --noEmit` and isolated `vite build` via `run_final.py`.
