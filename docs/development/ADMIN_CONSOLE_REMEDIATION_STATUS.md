# Admin Console Remediation Status (Batch 0–2)

- **Reference review**: `docs/archi/Admin-Console-UX-Design-Review_v1.0.md`
- **Date**: 2026-12-20
- **Scope**: Admin Console (React/Vite), Admin BFF, Configuration/Management runtime, Saga Orchestrator, Integration Runtime, Commerce Runtime risk-release path, shared security Role definitions.
- **Decision records**: `docs/development/DECISIONS.md` D-28 – D-54.

## Completed

### Batch 0 — P0 stop-bleed
- Group/Maison workspace boundary enforced at API edge (`WorkspaceBoundaryInterceptor`) and UI routes/menus; Group commercial data/write endpoints rejected; Group governance endpoints retained.
- Canonical RBAC in `platform/common-security/.../Role.java`, mirrored in `admin-console/src/services/permissions.ts`; fail-closed `PermissionInterceptor`; explicit permissions on Av/ApiDiscovery/ApiProxy/PendingEvent/ReturnRefund/CRM/Integration; legacy `ic:adp:*` removed; PermissionController read-only, legacy DB-mutating role/permission endpoints return 410.
- Workspace switching transactional; Login deep-link return, session timeout warning, password visibility, localized dev roles; TopBar/mobile menu focus trap and touch targets.
- Data authenticity: no fake health/refund/payment/success; structured infrastructure health probes with timeout/cache/no GET side effects; simulator capability labels; explicit AsyncState loading/error/empty/degraded.
- Policy lifecycle: single JSON source preserves unknown sections; Group hard constraints; Draft → Validate → Independent Approve (SoD) → Prepare → Activate/Revoke/Rollback; approval comment required (audited/persisted); approval history drawer with localized `ApprovalChainViewer`; no active release empty state.
- Sales Workspace: split basket/checkout quantity controls, stale quote/order/intent detection, stable idempotency keys, checkout lineage display, UNKNOWN outcome only via original-reference query, partial restore with per-item failures, permission-gated write actions, simulator environment flag.
- Risk review: unified `PENDING_REVIEW / RISK_REVIEW / RISK_UNAVAILABLE` queue, `PASS/REVIEW/REJECT` contract, reason required, manual risk release normalization (D-35), order detail tabs and status dictionary.
- Integration: Integration Runtime is single authority for landscape/OMS authorization/switch history/availability; switch requires Maison scope, reason, target authorization/health, cross-Maison conflict check, idempotency and audit; Group read-only; payment connectors read-only; complete typed availability fields; OpenAPI updated; legacy adapter write endpoints return 410 and runtime hooks reject payment connectors.
- Governance: Saga versioned snapshots (V6 idempotent migration) with validate/dry-run/impact/SoD approve/prepare/activate/rollback; save cannot overwrite live runtime; legacy config/compliance/referential/feature-flag writes return 410 and no auto-APPROVED; audit redaction/filtering/export.
- Design system P0: root ThemeProvider, CSS variable semantic tokens (light/dark), unified Dialog/Modal/Drawer/Confirm/Toast/DataTable/PageHeader/PageState/StatusBadge, antd static confirm/message removed, no 10px text, 390px TopBar fixes, focus/ESC/focus-return semantics.

### Batch 1 — P1 governance and experience closure
- Shell/overview/workspace/policy/sales/OC/IC/DC/SC/Trace/AV/DevPortal saga pages upgraded in parallel sub-domains: server pagination/search/filtering, URL-synced tabs/filters, explicit loading/error/empty/stale states, permission-gated actions, responsive layouts, dark-safe tokens, accessible dialogs/tables/tabs.
- OC payment monitor is read-only payment-intent facts; legacy direct pay/confirm-refund flows removed; returns flow covers approve/pickup/receive/inspect with M-phase refund disabled; after-sales removes fabricated assignees and current-page fake stats; order detail exposes runtime quote/cart/checkout/policy references and real risk/payment facts.
- Integration shell consolidates `/ic/landscape` tabs (`overview/oms/adapters/runtime`), deep links (`?tab=&detail=&type=`), legacy redirects preserve params; switch wizard/impact/reason/history; health never shown healthy without probe.
- Service Registry: server pagination/search, detail drawer with relations, event-edge topology with keyboard access, YAML validate/diff/confirm/backup/restore with dirty guard and read-only mode.
- Saga UI: server list/search/filter, preview/version history, governance lifecycle dialogs, deterministic YAML round-trip with validation, responsive inspector/drawer/bottom sheet, dirty guards, no `@ts-nocheck`.
- Trace/AV: trace timeline outcome IDs, allowed actions registry, copy/navigation, URL/deep links, recent reference tenant/workspace bucket isolation, request sequence/Abort handling, mobile technical details; AV real views + clearly labelled Lab sample pages; legacy `/av/trace` redirect; no fake replay/MTTR/root-cause.
- DevPortal: catalog dynamic/static fallback state machine with honest source/updated timestamp, OpenAPI `$ref`/schema rendering, URL-persisted Playground via BFF proxy only with history/cancel/JSON validation/cURL, Event/gRPC reference definitions labelled static, responsive single-column drill-down.
- SC: approvals SoD/role checks and `ApprovalChainViewer` history, read-only authoritative permissions view, config/compliance/referential read-only governance surfaces, audit filters/export/pagination.
- Governance contracts: policy audit history and manual risk release normalization (see D-35).

### Batch 2 — P2/P3 design system, accessibility, responsive, i18n, engineering gates
- Token migration: removed legacy `slate-*`, `bg-white`, raw hex in className, text below 12px, and `t() || fallback` patterns; semantic status/danger-solid tokens for AA contrast; primary active states use semantic info tokens.
- i18n: zh/en parity gate (3,345 keys), static `t('key')` resolution check, devportal keys moved into `devportal` namespace, date formatting unified on `formatDateTime` in DevPortal.
- Engineering: `ErrorBoundary`, React Query retry/background-polling defaults, `check-frontend-hygiene.mjs` gate, `npm run verify` script, removed dead `Dashboard`, `MaskedField`, `TraceView`, duplicate `WorkspaceSelector`; added accessibility/responsive and Saga governance E2E specs; `.gitignore` unignores `admin-console/src/data/` and ignores generated Playwright `.auth` tokens.
- Accessibility/responsive regression coverage: one visible h1 per route, accessible names for interactive controls/dialogs, control labels, no duplicate ids, no page-level horizontal overflow 360–1440px across representative Maison/Group routes, dark-theme WCAG AA checks on Login and key pages.
- Legacy status/styling cleanup and localization in OC trade state helpers and policy approval chain component.

### Sidebar Shell & Serious Typography (D-39)
- Replaced top horizontal `PortalNav` with standard admin left sidebar: 248px deep-navy rail (72px collapsed icon rail persisted in `ce:ui.sidebar.collapsed`) + sticky 64px white TopBar (breadcrumb, global search, tasks/favourites, theme/language, account menu); workspace switcher moved into sidebar with desktop select + rail popover + mobile drawer; accordion groups auto-open on active route; rail flyout and mobile drawer support Escape/focus trap/focus return. Legacy `PortalNav` deleted; routes, permissions, role labels, `#workspace-switcher`, `nav[aria-label="Navigation"]`, Group/Maison boundaries and Portal Home data/favourites/retry logic unchanged.
- Typography refined for a serious enterprise admin tone: self-hosted IBM Plex Sans (400/500/600) + Chinese Source Han Sans/Noto Sans/PingFang/Microsoft YaHei fallbacks for UI/headings; self-hosted Source Serif 4 (600) + Source Han Serif/Noto Serif/Songti SC only for brand wordmark and Portal Hero `h1`; IBM Plex Mono for identifiers. Removed Iowan/Baskerville/Palatino/Book Antiqua/Georgia stack; page/card/modal titles use Sans 600 ink, gold reserved for accents/active indicators; local font licences bundled and no external CDN requests.
- Portal Hero contained inside content with reduced decoration; new `sidebar-layout.component.spec.ts` verifies layout metrics (248px sidebar/64px topbar), collapsed rail persistence/flyout, mobile drawer focus, computed font stacks and local-only font network requests.

### Portal Shell & Commerce Hub Home (D-38)
- Replaced legacy sidebar shell with deep-navy 56px TopBar + white 56px permission/workspace-driven `PortalNav` (desktop horizontal menus + grouped dropdowns, mobile focus-trapped drawer, `#workspace-switcher`, `nav[aria-label="Navigation"]`), preserving existing routes, role labels and workspace boundaries; removed dead `AppMenu`/`WorkspaceOverviewPage`.
- New `/` and `/dashboard` Portal Home with welcome `h1`, hero `GlobalSearch` (single Cmd/Ctrl+K owner; Group workspace shows honest notice and never calls commercial search), quick-action chips, 3-column quick links, 4-column popular topics with persisted heart favourites (`ce:favorites:<tenant>:<workspace>:<user>`, cleared on logout), recommended/recent orders and trace references, My items with real counts/retries, My favourites, Platform status and Group technical constraints.
- Group workspace home requests only governance/integration data; independent per-card loading/error/retry/empty states never fabricate zero/healthy values.
- Cold-gray/deep-navy/bronze-gold token refresh; new Portal Playwright spec covers maison/group/mobile/error-retry flows and existing accessibility/responsive/contrast gates pass.

### Premium UI Refinement Round 1 (D-40)
- Refined light/dark tokens (warm-neutral canvas, deeper ink, desaturated status tones, tokenized Portal gradients, lighter shadows) and added `cn()` plus shared primitives (`Tag`, `StatusInline`, `SectionPanel`, refined Button/IconButton/Badge/Input/Select/Pagination/DataTable/Card/PageHeader).
- Redesigned `/workspace` (渠道与精品店): unified H1/eyebrow naming, single-accent workspace cards, SectionPanel capabilities/brand/config tables, click-to-expand capability details (no per-row link paragraphs/duplicated legend), neutral scope tags and progressive-disclosure config rows (4 data columns + expandable detail grid, localized known descriptions, CSV formatting); removed legacy nested borders/rounded-xl from the page.
- Redesigned `/oc/orders` (交易管理): eyebrow+H1+primary header CTA, `订单管理` tab naming with navy underline, single trading panel with toolbar + embedded DataTable + pagination footer, unified dot+label status grammar across order/risk/payment, localized channel labels, right-aligned tabular amounts, mono customer IDs, removed `遗留表` header wording and orphan bottom CTA.
- Shell/Portal refinements: subtler sidebar active/hover tokens, exact child-route active matching (fixes duplicate active items under `/oc/*`), hairline search trigger, restrained Portal Home card hover/radii; fixed Saga Designer header wrapping at 1280 after small-control width change.
- Self-review against the aesthetic plan recorded in `docs/development/PREMIUM_UI_SELF_REVIEW.md` (PASS for Shell/Portal/primitives/Workspace/Orders; Stage 4 legacy page migration remains next round).

### Premium UI Refinement Round 2 (D-41)
- Normalized radius geometry across 72 TSX/TS files (`rounded-xl/lg/2xl` → `rounded-md`); zero legacy large radii remain in `src`.
- Policy Simulator: added `业务政策` eyebrow, quiet meta, 40px refresh action, accented active-release section title; shared 6px form/panel geometry.
- Payment Monitoring & Risk Review: replaced nested Card + DataTable with single-surface panels (toolbar + embedded DataTable + integrated pagination/footer, icon refresh, unified Select/Input controls).
- Integration/Trace/AV/SC/DC/DevPortal/OC tabs inherit shared PageHeader/Button/Badge/Status/DataTable/Card tokens and 6px geometry; added premium-ui regression assertions for migrated surfaces; updated self-review report.

### Premium UI Refinement Round 3 (D-42)
- Login h1 now Display Serif 28–30/600 per plan; removed legacy `.dark .bg-*/text-*/border-*` override block and cleared all scattered `dark:` color classes (0 remaining) plus normalized manual primary button/focus colors.
- Added shared `Tabs` (navy underline, roving keyboard focus) and `FilterBar` (filters left / count+actions right); migrated OC sub-tabs, Order Detail tabs and Orders/Payment/Risk toolbars.
- Removed outer Card wrapper around OC non-orders tabs (single surface DataTable panels); SC governance cards now use `p-0` + embedded DataTables, localized config descriptions via shared i18n mapping, Tag/StatusInline semantics and module eyebrows.
- Refined Dialog/Drawer/Empty primitives (navy overlay, overlay shadow token, 17–18px headers, 40px muted icon containers, shared secondary retry Button); added Login/migrated-surface regression assertions and updated self-review.

### Premium UI Refinement Round 4 (D-43)
- Integration cards/strip: replaced multi-badge clusters with `StatusInline` health and neutral `Tag` metadata (gold tag only for simulated source), quiet scope/environment text, card hover restraint; migrated Integration tabs to shared `Tabs` primitive.
- SC governance tables: remaining classification/boolean badges converted to `Tag`/`StatusInline`; integrated config labels/columns from Round 3 retained.
- Sales Workspace header aligned (eyebrow + Display Serif H1 + quiet synthetic meta + hairline); Saga Designer H1 Display Serif; AV Lab marker uses gold `Tag`.
- Verified screenshots `/ic/landscape` and `/commerce`; all gates pass (Playwright 143, H2 smoke, verify, Maven compile/harness).

### Premium UI Refinement Round 5 (D-44)
- Cross-page audit with H2 data across 15 representative routes (0 horizontal overflow, 6px radii, no console errors).
- Fixed missing dynamic i18n keys (`menu.businessServices`, `devportal.eventsTitle`, `devportal.grpcTitle`); SideNav/routes dynamic key check clean; parity 3,449 keys.
- DC/Developer Portal/AV route tabs unified to underline grammar; DC headings/breadcrumbs aligned to Infrastructure/Business Services with Operations & Monitoring eyebrow; Trace/AV/Developer headers get module eyebrows/quiet meta.
- SC Service Registry tabs unified and Services/Dependencies converted to FilterBar + embedded DataTable single-surface panels; added cross-page localized/tab regression test.

### Page Title Top Bar & Control Standardization (D-45)
- Added `PageTitleContext`; `PageHeader` registers title for TopBar H1 (workspace › eyebrow + 20px Display Serif) and renders only compact subtitle/meta/actions; removed large in-page title blocks across PageHeader pages; Sales Workspace uses PageHeader; Saga Designer registers title; Dashboard/Login preserve their own single h1.
- Unified control dimensions: shared primitives 40px/6px/focus ring; Workspace filter selects 40px; OC/SC/DC/Sales raw input/select classes normalized to the same 40px hairline grammar; Orders/Payment/Risk short filter width standardized to `sm:w-48`.
- Evaluated Ant Design migration and documented decision to stay on Tailwind + tokens + shared primitives (avoid dual design system/theme and rewrite cost); updated premium-ui assertions and self-review.

### Sales Workspace Workflow Clarity & Disabled/Table Grammar (D-46)
- Added 5-stage transaction progress summary with real state, current/completed/pending tags, IDs and Next step guidance; current step highlighting; seed metadata moved into data-source disclosure; visible disabled-reason callouts; wider 3-column sales form grid; auxiliary/exception tags.
- Pending confirmation requests converted to a standard table (StatusInline, mono IDs, tabular timestamps, shared Buttons); Order Detail legacy payments and related risk reviews converted to tables.
- Globally normalized Button and raw disabled styles to neutral disabled surface/cursor; commerce i18n keys added (parity 3,478 keys).

### Unified Custom Dropdown Primitive (D-47)
- Added `SelectBase` custom listbox (40px trigger, rotating chevron, overlay panel, selected tint + check, keyboard/outside-click handling, viewport-aware alignment, neutral disabled, sidebar variant) and `NativeSelect` adapter preserving native select proxy + event/attribute compatibility; rebuilt shared `Select` on the same base.
- Migrated all 15 remaining native-select call sites and Workspace filters; added Playwright custom-dropdown coverage (147 total tests).

### Remove Page Header Explanatory Subtitles (D-48)
- Removed `subtitle` from shared `PageHeader` and all page usages; headers now show only TopBar title/breadcrumb, functional meta and actions. Cleaned unused imports/deps and updated Workspace governance test assertion to the remaining `groupScopeNotice`.

### Simplify Sidebar Workspace Context Line (D-49)
- Removed the awkward workspace type/synthetic metadata line under the sidebar workspace switcher on desktop and mobile; selector + loading indicator remain.

### Remove Workspace Type/Synthetic Metadata Everywhere (D-50)
- Removed decorative workspace-type/synthetic labels from Policy/Workspace headers, Sales data-source/price-source header labels, Trace scope meta, Portal hero badge, Integration scope bar, and Workspace Overview cards; PageHeader right-aligns actions when meta is removed.

### Remove Redundant Refresh Buttons (D-51)
- Removed generic manual Refresh buttons from headers/toolbars/cards across Sales, SC, Saga, Service Registry, AV, Trace, OC tabs, Order Detail, Workspace, DC, Integration and Policy; kept only error retries, explicit domain query commands and Dev Portal dynamic catalog loader. Updated Premium UI tests to assert Refresh controls are absent.

### Move Support/Collapse to TopBar Icon Buttons (D-52)
- Removed sidebar footer support/collapse rows and mobile support footer; added TopBar sidebar toggle icon button (desktop), support icon link (permission-gated), and environment pill. Updated sidebar Playwright assertions and i18n keys (3,479 parity).

### Streamline TopBar Utilities (D-53)
- Removed TopBar My tasks/My favourites shortcuts; moved theme toggle and DEV environment indicator into the account menu; kept Search, Support, Language and Account utilities. Updated sidebar-layout assertions.

### Workspace Switching Hardening & Sidebar Hierarchy (D-54)
- Fixed workspace switch state handling: preserve per-workspace `ce:sales:*` state, sync `current_workspace_id` before cache clear/remount, redirect order detail to list when switching workspace on `/oc/orders/:id`.
- Hid sidebar nav scrollbar (`no-scrollbar` desktop/mobile); added darker inset panels for second-level navigation groups. Added Playwright coverage (workspace switch/data boundary + sidebar hierarchy/scrollbar).

## Verification Run

| Gate | Result |
|---|---|
| Backend compile (`./mvnw clean compile -Dmaven.test.skip=true`) | PASS |
| Backend tests (`common-security`, `admin-bff-service`, `configuration-service`, `saga-orchestrator-service`, `integration-runtime`, `commerce-runtime`; `-Djacoco.skip=true`) | 176 tests passed (plus 2 new risk-release tests passed) |
| `make harness-check` | PASS (`validate`, `migrations`, `doctor`, `scan_secrets`); Trivy and gitleaks not installed (skipped) |
| Frontend `npm run verify` (`check:i18n` 3,479 keys, `check:hygiene`, `tsc`, Vitest 30 tests, `build:prod` incl. bundled local fonts) | PASS |
| Playwright full suite (component + role/approval/masked-field + Portal Home + Sidebar Layout + Premium UI, 145 tests) | PASS (run against local dev server with mocks/storage state) |
| Local H2 stack + `admin-console/scripts/run-ui-smoke.mjs` | PASS (login/workspace/policy/integration/availability/sales/quote/order/payment UNKNOWN query/continuity/trace/403/language/responsive/logout on Sidebar Shell) |

## Not Verified / External Gates

These remain blocked or require the target environment and are **not** claimed as passed:

- Real MySQL Flyway migrations and least-privilege DB verification; Docker/Testcontainers-dependent tests (e.g. PaymentIntegrationTest) and `common-event` Docker tests.
- Trivy dependency scan and gitleaks secret scan (tools not installed locally).
- Helm/Kubernetes/Istio/NetworkPolicy and real ingress topology.
- Keycloak/Vault/SIEM/Kong/WAF integration.
- Real PSP/OMS/SAP/CRM endpoints, callback verification at provider side, RabbitMQ/Elasticsearch failure recovery.
- Three consecutive formal S-AC01–12 runs in target environment.
- Phase M real refund/return funds flow (API returns 501 and UI remains disabled with M-phase notice).
- JaCoCo coverage threshold was skipped in targeted test runs and is not reported as coverage gate pass.
- Code-splitting chunk size warning (>500 kB) remains advisory; no functional failure.

Local H2/simulator/mock evidence is functional evidence only, per D-34.
