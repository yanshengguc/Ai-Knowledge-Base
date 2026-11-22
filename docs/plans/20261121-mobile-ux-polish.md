# Plan 20261121-48: Mobile UX & Responsive Ergonomics Polish (375px Audit Fixes)

## Context
- Pixel-level audit of rendered `375x812` mobile screenshots after R46/R47 uncovered concrete mobile UX defects and awkward proportions:
  1. `Chat.vue` CSS specificity bug: desktop `.input-area .input-toolbar .mobile-tools-toggle` / `.toolbar-options` (`(0,3,0)`) overrode mobile `.input-area .mobile-tools-toggle` / `.toolbar-options` (`(0,2,0)`), leaving the mobile mode toggle dead and forcing 3 toolbar rows open permanently (~280px composer height eating ~35% of the phone screen).
  2. `Layout.vue` header split `.username` away from its account dropdown arrow (`⌄`) with the language `[中]` button in between, creating awkward spacing and an orphan arrow on 375px screens.
  3. `Detail.vue` mobile header placed `h2` (`order: -1`) above `< 返回 编辑 新建笔记`, inverting native mobile navigation order, while double padding narrowed reading measure unnecessarily.
  4. `List.vue` mobile toolbar squeezed search input (~165px) and category select side-by-side on 375px.
  5. `OutlinePanel.vue` mobile drawer header stacked 3 rows (~175px) with the close `×` button dropped onto row 3 alongside a non-functional "半屏" toggle on a 100%-width mobile drawer.
  6. `Login.vue` / `Register.vue` and `Admin.vue` could use tighter mobile card padding and responsive KPI/table containment.

## Changes (Scoped to Stage)
1. `Chat.vue`: Nest mobile `@media (max-width: $bp-md)` toolbar rules inside `.input-area .input-toolbar` to restore the collapsed mobile mode bar (`回答模式` + `未开启额外模式 ⌄`), tighten mobile composer spacing and `.scroll-bottom` positioning (~140px reclaimed for chat messages).
2. `Layout.vue`: Reorder `.header-right` cleanly (`AppearanceMenu` -> language `[中/EN]` -> unified account pill button containing `.username` + `<ArrowDown />`), keeping `.header .username` exact text and `.header-right .el-dropdown` last-child contract intact; tighten mobile header height (`54px`) and `.main` padding (`14px 12px`).
3. `Detail.vue`: Place mobile `< 返回` top-left, `编辑`/`新建笔记` top-right, and `h2` cleanly below (`order: 2; flex-basis: 100%`) with tighter mobile `.detail-content` padding (`16px`, keeping `16px` font size).
4. `List.vue`: Stack mobile `.toolbar` search input & category select to full width (`100%`) on `<= 768px`.
5. `OutlinePanel.vue`: Collapse mobile drawer header to 2 native rows (Row 1: filename + `外观` / `章节目录` / `×` at top-right; Row 2: full-width `[阅读工作台 | 专注作答]` switch), hide redundant `.op-size-toggle` on `<= 768px`, and tighten mobile drawer header/body padding.
6. `Login.vue` / `Register.vue` & `Admin.vue`: Tighten `<= 480px` auth card padding and ensure responsive `Admin.vue` 2x2 KPI grid & table scroll containment.

## Verification
- 14-command isolated static-dist acceptance (`run_final.py`) covering desktop & 375px mobile across `verify-frontend-design.cjs`, `verify-chat-code-contrast.cjs`, `verify-chat-note-drafts.cjs` (exercising the newly visible `.mobile-tools-toggle`!), `verify-auth-session.cjs`, `verify-knowledge-list-lifecycle.cjs`, `verify-admin-lifecycle.cjs`, 6 logic suites, and `vue-tsc`.
- Visual inspection of before/after 375px screenshots and independent review before guarded sync.
