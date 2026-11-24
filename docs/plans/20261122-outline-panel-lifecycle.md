# 2026-11-22 OutlinePanel Read Cancellation, Confirm Lifecycle & Cross-Tab Auth Boundary (Round 52)

## Background
`OutlinePanel.vue` already guards stale responses with `sessionGeneration`, `treeSeq`, `detailSeq`, and `userStore.token`, but three lifecycle gaps remained compared to the hardened patterns in `Detail.vue`, `FileListPanel.vue`, `Admin.vue`, and `TokenUsageStrip.vue`:
1. `getOutlineTree` and `getOutlineNodeDetail` in `frontend/src/api/outline.ts` did not accept `AbortSignal`, so navigating away, closing the drawer, switching chapters, or switching accounts left read requests running on the network until server completion.
2. `onRebuild()` called `ElMessageBox.confirm(...)` without tracking ownership; drawer close, auth change, or unmount left the confirm dialog visibly open on screen.
3. `OutlinePanel.vue` only watched `userStore.token`, missing `auth.ts` generation bumps caused by cross-tab `localStorage.clear()` followed by restoring the same token string.

## Design
- **`frontend/src/api/outline.ts`**:
  - Add optional `signal?: AbortSignal` to `getOutlineTree(fileId, signal?)` and `getOutlineNodeDetail(nodeId, signal?)`, forwarding `{ signal }` to `request.get`.
  - Keep `rebuildOutline(fileId)` without `AbortSignal` because it is a mutating `POST` whose server-side work should not be torn down mid-flight on UI navigation (stale completion is already ignored by `isCurrent(session)`).
- **`frontend/src/views/knowledge/components/OutlinePanel.vue`** (`<script setup>` only; `<template>` and `<style>` unchanged):
  - Maintain `treeController` and `detailController` (`AbortController | null`). Abort active controllers on replacement request, `resetDetail()`, `invalidateSession()`, and `onBeforeUnmount`. Ignore cancellation errors (`axios.isCancel(error) || controller.signal.aborted`) without mutating failure state or showing `ElMessage.error`.
  - Maintain `openConfirms = new Set<symbol>()` around `ElMessageBox.confirm` in `onRebuild()`. In `invalidateSession()`, call `ElMessageBox.close?.()` only when `openConfirms.size > 0`, ensuring unrelated dialogs are never closed.
  - Capture `auth: getAuthContext()` in `currentSession()`, enforce `isAuthContextCurrent(session.auth)` in `isCurrent(session)` alongside `session.token === userStore.token`, subscribe to `onAuthChange(handleAuthChange)` alongside the `userStore.token` watcher, and unsubscribe in `onBeforeUnmount`.

## Verification Plan
- **TDD RED -> GREEN logic suite**: `frontend/scripts/test-file-lifecycle.mjs` (all existing `OutlinePanel` + `FileUploadPanel` tests plus new `AbortSignal`, owned confirm close, `isCancel` suppression, `clear()`+same-token restore, and unmount cleanup tests).
- **Regression logic suites**: `frontend/scripts/test-file-index-retry.mjs`, `frontend/scripts/test-auth-session.mjs`.
- **Static-dist Playwright suites (desktop 1440x900 & mobile 375x812)**: `scripts/verify-file-lifecycle.cjs` (extended with cross-tab `clear()`+same-token confirm/drawer closure and aborted detail GET checks), `scripts/verify-knowledge-detail-lifecycle.cjs`, `scripts/verify-frontend-design.cjs`.
- **Type & build check**: `npx vue-tsc --noEmit` and isolated `vite build` via `run_final.py`.
