# 2026-11-24 Fix P2 `LearningFeedback.vue` Same-User Profile Hydration Race (Round 59)

## Background
`LearningFeedback.vue` allows mounted panels to operate while `userStore.id` is still `null` (`ensureProfile()` `/api/user/me` in flight), but its synchronous watcher on `[props.record.id, props.record.userId, userStore.id, userStore.token, eligible.value]` unconditionally called `clearForIdentityChange()` whenever `userStore.id` changed. When `ensureProfile()` resolved with `userStore.id === props.record.userId` for the same auth session, the watcher wiped rendered feedback, discarded in-flight `createLearningFeedback` / `generateSavedFeedback` / `toggleQuestioned` responses, and re-issued status/history reads.

## Design
- **`frontend/src/features/learning/LearningFeedback.vue`** (`<script setup>` only; `<template>` and `<style>` untouched):
  - In the synchronous identity watcher, skip `clearForIdentityChange()` ONLY when `record.id`, `record.userId`, `userStore.token`, and `eligible` are all unchanged, `prevUserId == null`, `nextUserId === nextRecordUserId`, and `isAuthContextCurrent(sessionContext)` is still `true`.
  - Any mismatched user ID (`null -> 2`), non-null ID transition (`1 -> null` or `1 -> 2`), record/token/eligibility change, or stale auth generation continues to clear state and cancel reads immediately.

## Verification Plan
- **TDD RED -> GREEN logic suite**: `frontend/scripts/test-learning-feedback-reads.mjs` (preserving all 17 existing tests + adding same-user hydration positive cases and cross-user / cleared-profile / stale-generation negative guards).
- **Regression logic suites**: `test-learning-records-lifecycle.mjs`, `test-learning-attempt-drafts.mjs`, `test-auth-session.mjs`.
- **Static-dist Playwright suites**: `verify-learning-feedback.cjs`, `verify-learning-feedback-history.cjs`, `verify-learning-review-next.cjs`.
- **Type & build check**: `npx vue-tsc --noEmit` and isolated `vite build` via `run_final.py`.
