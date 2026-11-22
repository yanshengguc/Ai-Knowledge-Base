# Plan 20261121-46: Frontend Test Drift Fix & Visual Polish Part 1 (Shell, Typography, List, Detail & Reading)

## Context
- Full joint regression after R45 verified 67/67 backend offline suites (608 tests, 0 failures), `vue-tsc`, isolated `vite build`, `verify-frontend-design.cjs`, and 15/16 frontend logic suites, while surfacing 1 test-harness import stub drift in `frontend/scripts/test-file-index-retry.mjs` (`@/utils/auth` added to `Detail.vue` in R41 and `FileListPanel.vue` in R44).
- Visual screenshot audit confirmed the 3-theme archival palette (`paper` / `white` / `mist`) and study workbench structure are solid, while identifying high-leverage editorial polish gaps in shell chrome, display typography, knowledge list cards, and detail/upload proportions.

## Changes (Scoped to Stage)
1. **Test Harness Fix**: Stub `@/utils/auth` (`getAuthContext`, `isAuthContextCurrent`, `onAuthChange`) for both `Detail.vue` and `FileListPanel.vue` in `frontend/scripts/test-file-index-retry.mjs` so all 15 tests execute cleanly.
2. **Design Tokens & Global Base (`tokens.scss`, `global.scss`)**: Introduce crisp editorial display stack `$font-family-display` (eliminating legacy bitmap `SimSun` on Windows), refine layered shadows `$shadow-card` / `$shadow-pop`, and add subtle scrollbar & dialog framing without modifying any theme color tokens.
3. **App Shell (`Layout.vue`)**: Replace `<Operation />` slider icon with a clear typographic language badge (`中` / `EN`) keeping `aria-label` and 44px target; refine `.logo` lockup & sidebar active accent; fix mobile `.username` single-line ellipsis truncation instead of awkward 2-line `anywhere` wrapping.
4. **Knowledge List (`List.vue`)**: Format ISO timestamps cleanly (`YYYY-MM-DD HH:mm`), center max-width (`1200px`), refine `.page-header` / `.toolbar`, and upgrade `.card` to a balanced flex card with 2-line title clamp and dedicated `.card-footer` docking metadata + `.card-delete`.
5. **Knowledge Detail & Chapter Reading (`Detail.vue`, `FileListPanel.vue`, `FileUploadPanel.vue`, `OutlinePanel.vue`)**:
   - Replace `SimSun` display headings with `$font-family-display`.
   - Center `.detail` (`max-width: 1240px`), frame `.detail-content` with hairline border and `$radius-md` while preserving exact `$color-bg-card` surface color.
   - Upgrade `.file-row` to crisp surface cards with prominent tinted `.outline-btn` ("章节学习") and full 44px targets.
   - Compact `.el-upload-dragger` and `.el-icon--upload` (`28px`) so the dropzone supports rather than overshadows the document list.
   - Refine `.op-tree` active state and `.op-area-source` framing while keeping all `verify-frontend-design.cjs` contracts intact.

## Verification
- 15-command isolated static-dist acceptance (`run_final.py`): `build`, `verify-frontend-design.cjs`, `verify-knowledge-list-lifecycle.cjs`, `verify-knowledge-create-drafts.cjs`, `verify-knowledge-detail-lifecycle.cjs`, `verify-file-delete-lifecycle.cjs`, `verify-mutation-drafts.cjs`, `test-file-index-retry.mjs`, `test-knowledge-list-lifecycle.mjs`, `test-knowledge-create-drafts.mjs`, `test-file-lifecycle.mjs`, `test-file-delete-lifecycle.mjs`, `test-mutation-drafts.mjs`, `test-auth-session.mjs`, and `vue-tsc`.
- Visual inspection of before/after rendered screenshots and independent code review before guarded sync.
