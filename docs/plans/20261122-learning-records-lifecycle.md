# 2026-11-22 LearningRecordPractice Delete Confirm Lifecycle & History Reset (Round 54)

## Background
`LearningRecordPractice.vue` already cancelled in-flight reads (`status`, `list`, `detail`) and guarded drafts across chapters and accounts, but two UI/lifecycle defects remained:
1. `removeRecord()` opened `ElMessageBox.confirm` without tracking confirmation ownership, locking against duplicate confirms, or validating `requestSeq` + `isAuthContextCurrent()` after confirmation settled. Unmounting (closing the outline drawer), switching chapters/files, or cross-tab auth changes left the delete modal stranded on screen, and rapid double-clicks could stack duplicate confirms.
2. `initialize()` cleared `recent.value = []` and reset `historyFilter.value = 'all'` without resetting `historyOpen.value = false`, causing a previously expanded history drawer to falsely render `"本文件还没有学习记录。"` right after switching chapters or re-initializing.

## Design
- **`frontend/src/features/learning/LearningRecordPractice.vue`** (`<script setup>` only; `<template>` and `<style>` untouched):
  - Import `getAuthContext, isAuthContextCurrent` from `@/utils/auth`.
  - Track owned delete confirms in `openConfirms = new Set<symbol>()` with `closeOwnedConfirm()` invoking `ElMessageBox.close?.()` only when `openConfirms.size > 0`.
  - Invoke `closeOwnedConfirm()` in `initialize()`, `current()`'s token-mismatch reset, and `onBeforeUnmount()`.
  - Reset `historyOpen.value = false` inside `initialize()` and `current()`'s token-mismatch reset.
  - Guard `removeRecord()` against duplicate clicks (`openConfirms.size > 0`) and stale confirmation resolution (`confirmSeq !== requestSeq || !isAuthContextCurrent(confirmAuth)`).

## Verification Plan
- **TDD RED -> GREEN logic suite**: new `frontend/scripts/test-learning-records-lifecycle.mjs` compiling the actual `LearningRecordPractice.vue` SFC.
- **Regression logic suites**: `test-learning-attempt-drafts.mjs`, `test-learning-feedback-reads.mjs`, `test-auth-session.mjs`.
- **Static-dist Playwright suites**: `scripts/verify-learning-records.cjs` (extended with delete-confirm close on drawer-close / cross-tab `clear()`+same-token restore and history collapse on chapter switch), `scripts/verify-frontend-design.cjs`.
- **Type & build check**: `npx vue-tsc --noEmit` and isolated `vite build` via `run_final.py`.
