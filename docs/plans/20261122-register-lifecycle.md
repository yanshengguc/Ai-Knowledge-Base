# Plan 20261122-50: Register.vue Validation Rejection, Double-Submit & Unmount Abort Lifecycle

## Defects (Source-Verified)
1. **Unhandled promise rejection on validation failure**: `Register.vue` calls `await formRef.value.validate()` outside `try/catch`, producing uncaught rejections whenever invalid fields are submitted.
2. **Double-submit race**: `onSubmit()` lacks `if (!formRef.value || loading.value || disposed) return`, and sets `loading.value = true` only *after* `await validate()`, allowing rapid clicks / Enter presses to fire duplicate `POST /api/user/register` requests.
3. **Post-unmount navigation hijack & missing `AbortSignal`**: `api/modules/user.ts` `register()` and `stores/user.ts` `register()` accept no `AbortSignal`, and `Register.vue` lacks `disposed` / `onBeforeUnmount` abort, so leaving `/register` while `POST /api/user/register` is pending still displays `auth.registerSuccess` and forces `router.push('/login')` after unmount.

## Scope & Fix
- `frontend/src/api/modules/user.ts`: Accept optional `signal?: AbortSignal` in `register(data, signal)` and forward `{ signal }`.
- `frontend/src/stores/user.ts`: Accept optional `options: { signal?: AbortSignal }` in `register(data, options)`, rejecting with `CanceledError` if aborted before or after `apiRegister`.
- `frontend/src/views/auth/Register.vue`: Mirror `Login.vue`'s lifecycle hardening — add `disposed`, `activeSubmit: AbortController | null`, `onBeforeUnmount` abort, immediate `loading.value = true` guard before `try { await formRef.value.validate() ... }`, post-await `disposed || submit.signal.aborted` guards, and clean `finally` ownership release.
- Add TDD suite `frontend/scripts/test-register-lifecycle.mjs` and Playwright suite `scripts/verify-register-lifecycle.cjs` (desktop & 375px mobile).

## Verification
- 7-command isolated static-dist acceptance (`run_final.py`): `build`, `verify-register-lifecycle.cjs`, `verify-auth-session.cjs`, `verify-frontend-design.cjs`, `test-register-lifecycle.mjs`, `test-auth-session.mjs`, and `vue-tsc`.
- Independent code review and guarded sync with `post-sync-audit.json`.
