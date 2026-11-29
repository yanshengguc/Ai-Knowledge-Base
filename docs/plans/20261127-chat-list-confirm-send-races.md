# 2026-11-27 Fix P2 `Chat.vue` Rapid Double-Enter Race & Unmount Orphaned Confirms in `Chat.vue` / `List.vue` (Round 62)

## Background
1. Pressing Enter twice quickly in `Chat.vue` while `chatStore.sending === true` entered `onSend()` concurrently before `await chatStore.stop()` resolved and before `input.value` was cleared, submitting the same message twice and cancelling the first newly created stream. Unmounting while awaiting `stop()` also lacked a `mounted` guard before `sendStream()`.
2. Navigating away from `Chat.vue` while `onClear()`'s `ElMessageBox.confirm` was open, or navigating away from `List.vue` while `onDelete()`'s `ElMessageBox.confirm` was open, left global confirmation modals stranded on `document.body`.

## Design
- **`frontend/src/views/chat/Chat.vue`** (`<script setup>` only; `<template>` and `<style>` untouched):
  - Guard `onSend()` with a per-attempt token (`activeSend: symbol | null`) released right after `chatStore.sendStream(...)` starts (and cleared on `onAuthChange`/`onBeforeUnmount` and in `finally`), plus check `mounted && activeSend === token && isAuthContextCurrent(context)` after `await chatStore.stop()`.
  - Track owned clear confirms in `openConfirms = new Set<symbol>()` (blocking duplicate overlapping confirms) and invoke `closeOwnedConfirm()` in `onBeforeUnmount()`.
- **`frontend/src/views/knowledge/List.vue`** (`<script setup>` only; `<template>` and `<style>` untouched):
  - Track owned delete confirms in `openConfirms = new Set<symbol>()` and invoke `closeOwnedConfirm()` + `deleting.clear()` in both `onAuthChange` and `onBeforeUnmount()`.

## Verification Plan
- **TDD RED -> GREEN logic suites**: new `frontend/scripts/test-chat-view-lifecycle.mjs` + extended `frontend/scripts/test-knowledge-list-lifecycle.mjs`.
- **Regression logic suites**: `test-chat-cancellation.mjs`, `test-chat-note-drafts.mjs`, `test-auth-session.mjs`.
- **Static-dist Playwright suites**: `verify-chat-note-drafts.cjs`, `verify-knowledge-list-lifecycle.cjs`, `verify-frontend-design.cjs`.
- **Type & build check**: `npx vue-tsc --noEmit` and isolated `vite build` via `run_final.py`.
