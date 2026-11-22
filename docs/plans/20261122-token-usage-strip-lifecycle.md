# Plan 20261122-49: TokenUsageStrip Cross-Tab Auth Isolation, Logout Guard & AbortSignal Lifecycle

## Defects (Source-Verified)
1. **Anonymous GET on logout during streaming**: When `chatStore.syncAuthContext()` clears `sending: true -> false` during logout/account-switch, `TokenUsageStrip.vue`'s `watch(() => chatStore.sending)` calls `getTokenUsageSummary()` without checking `getAuthContext()` / `isAuthContextCurrent()`, firing an anonymous `GET /api/token-usage/summary` (401).
2. **Cross-tab account usage leak**: `TokenUsageStrip.vue` never subscribes to `onAuthChange`; switching from User A to User B or logging out in another tab leaves User A's token count & monthly cost visible on screen and fails to reload User B's summary.
3. **Missing `AbortSignal`, unmount cleanup, and overlapping response race**: `getTokenUsageSummary` accepts no `AbortSignal`, leaving `/chat` never aborts an in-flight GET, and a slower initial mount response resolving after a newer post-send refresh overwrites newer usage metrics.

## Scope & Fix
- `frontend/src/api/modules/tokenUsage.ts`: Accept optional `signal?: AbortSignal` in `getTokenUsageSummary(signal?: AbortSignal)` and pass `{ signal }` to `request.get`.
- `frontend/src/views/chat/components/TokenUsageStrip.vue`:
  - Track `activeLoad: { context: AuthContext; controller: AbortController } | null`, `alive`, and `sendingContext`.
  - Skip `refresh()` and clear `summary.value = null` when `!context.token`.
  - Abort superseded GETs on new `refresh()`, `onAuthChange`, and `onBeforeUnmount`; verify `alive && activeLoad === op && !signal.aborted && isAuthContextCurrent(context)` before committing `summary.value`.
  - Subscribe to `onAuthChange`: abort in-flight GET, clear `sendingContext` & `summary.value = null`, and reload once if `context.token` is non-null.
  - Watch `() => chatStore.sending` with `{ flush: 'sync' }`, recording `sendingContext` on `true` and triggering `refresh()` on `true -> false` only when `started && isAuthContextCurrent(started) && started.token` (order-independent against `Chat.vue`'s `syncAuthContext()`).
- Add TDD logic suite `frontend/scripts/test-token-usage-strip.mjs` and Playwright browser suite `scripts/verify-token-usage-strip.cjs` (desktop & 375px mobile).

## Verification
- 10-command isolated static-dist acceptance (`run_final.py`): `build`, `verify-token-usage-strip.cjs`, `verify-chat-code-contrast.cjs`, `verify-chat-note-drafts.cjs`, `verify-chat-history-departure.cjs`, `test-token-usage-strip.mjs`, `test-chat-cancellation.mjs`, `test-chat-note-drafts.mjs`, `test-auth-session.mjs`, and `vue-tsc`.
- Independent code review and guarded sync with `post-sync-audit.json`.
