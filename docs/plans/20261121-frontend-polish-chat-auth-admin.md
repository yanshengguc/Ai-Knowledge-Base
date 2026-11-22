# Plan 20261121-47: Frontend Visual Polish Part 2 (Chat Composer, Auth Brand Card, Admin, Tree, Graph & Review)

## Context
- Round 46 completed Part 1 of Scheme A visual polish (shell, typography, knowledge list, detail, document cards, compact upload dropzone, and outline study workbench) plus repaired `test-file-index-retry.mjs` (`15/15`) and `verify-knowledge-list-lifecycle.cjs`.
- Part 2 harmonizes the remaining pages (`Chat.vue`, `TokenUsageStrip.vue`, `Login.vue`, `Register.vue`, `Admin.vue`, `Tree.vue`, `GraphPanel.vue`, `Review.vue`) with the same editorial study design language while preserving 100% of theme color tokens, contrast >= 4.5, touch targets >= 44px, and R1–R46 lifecycle logic.

## Changes (Scoped to Stage)
1. **Chat Workspace (`Chat.vue`, `TokenUsageStrip.vue`)**:
   - Upgrade `.input-area` from a flush-bottom flat block into a floating editorial composer card (rounded `$radius-lg`, hairline `$color-border`, layered `$shadow-card`, crisp `:focus-within` border/shadow elevation, clean inset textarea styling, and zero-overflow mobile card framing).
   - Refine `.msg-bubble` radii, assistant hairline border (`var(--app-border-light)`), `.scroll-bottom` pill poise, and `TokenUsageStrip.vue` subtle border without altering any `code`/`pre`/`table`/`blockquote` contrast or horizontal scroll rules.
2. **Auth Experience (`Login.vue`, `Register.vue`)**:
   - Elevate `.auth-page` with calm subtle archival grid tint using existing theme variables, frame `.auth-card` with crisp hairline border + 3px primary top accent bar + `$shadow-pop` (preserving exact `$color-bg-card` surface background and `$color-primary` `.auth-btn` background), refine display typography (`$font-family-display`), 44px primary CTA button, and hairline footer divider.
3. **Admin, Tree, Graph & Review (`Admin.vue`, `Tree.vue`, `GraphPanel.vue`, `Review.vue`)**:
   - Align page headers (`$font-family-display`, `22px`, `font-weight: 600`, subtle bottom hairline) and 1200px container width on `Admin.vue`.
   - Add `font-variant-numeric: tabular-nums` to all Admin metrics and harmonize card/panel borders (`var(--app-border-light)`), radii (`$radius-md`), and shadows (`$shadow-card`).
   - Harmonize `Tree.vue`, `GraphPanel.vue`, and `Review.vue` surface framing and interactive hover/current polish without touching any script logic.

## Verification
- 14-command isolated static-dist acceptance (`run_final.py`): `build`, `verify-frontend-design.cjs`, `verify-chat-code-contrast.cjs`, `verify-chat-note-drafts.cjs`, `verify-auth-session.cjs`, `verify-admin-lifecycle.cjs`, `verify-learning-review-next.cjs`, 6 frontend logic suites, and `vue-tsc`.
- Visual inspection of rendered before/after screenshots across themes and mobile + independent code review before guarded sync.
