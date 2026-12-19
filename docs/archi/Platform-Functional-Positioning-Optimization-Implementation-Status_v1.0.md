# Platform Functional Positioning Optimization — Implementation Status v1.0

- **Date**: 2026-12-19
- **Reference plan (read-only)**: `docs/archi/Platform-Functional-Positioning-Optimization-Plan_v1.0.md`
- **Baseline gap-closure status**: `docs/archi/GAP_CLOSURE_IMPLEMENTATION_STATUS_v1.0.md`
- **Scope**: S0/S1 optimization work packages WS-0 through WS-9 in the local, H2-backed, mock-enabled environment. No M-phase work (P0-23/26/27/29 and the five deferred categories) was implemented or claimed.

## 1. Summary

All work packages now have working code, APIs, UI pages and local verification evidence. External-system cutover items remain environment-only and are listed in section 4.

| Work Package | Status | What landed |
|---|---|---|
| WS-0 Engineering baseline / synthetic data | Implemented locally | Owner-scoped Flyway migrations (management V3, commerce V33, payment V8, integration V4) + mirrored configuration-service V6; 65 event schemas including `payment.settlement.recorded.v1`; idempotent synthetic seed (`synthetic-v1.0`) with `scripts/synthetic-seed.py`, `--reset`, `--check-idempotent` and production guard; feature flags default off; i18n parity script; local H2 script updated. Real MySQL/RabbitMQ/Helm evidence still needs target environment. |
| WS-1 Identity / workspace / capability / isolation | Implemented locally | Server-authorized workspaces/memberships/capability grants/config items; `GET /api/v1/workspaces`, `POST /api/v1/workspaces/{id}/session`, capability/brand APIs, logout endpoint; workspace-scoped token exchange (production to replace with IdP exchange); Group tenant denial on commercial APIs; frontend ConsoleContext server-backed switching with request abort + generation guard + cache/draft clearing; 401-only logout; mock-token login fallback removed. Keycloak cutover remains environment-only. |
| WS-2 Quote / order / sales workspace | Implemented locally | Trusted `price_book` snapshot quotes (`POST/GET /api/v1/quotes`, `GET /api/v1/quotes/price-book`), quote-hash/expiry/policy binding; quote-enforced order acceptance with consumed-quote link and tenant-scoped idempotent replay (`POST /api/v1/orders`, `GET /api/v1/orders/{orderNo}`); Sales Workspace UI `/commerce` with real quote → order → payment → continuity → readback/trace flow. Legacy cart split-checkout service was left untouched (legacy service not started in local H2 stack); browser full-stack coverage uses the trusted quote/order path. |
| WS-3 Config governance / PDP / release lifecycle | Implemented locally | Scoped config resolution with Group/Maison locks (`GET /api/v1/config/effective`, `PUT /api/v1/config/items`); deterministic PDP (`POST /api/v1/policy-decisions/evaluate`) and side-effect-free draft comparison (`/compare`) with token-derived actor for release mutations; policy release lifecycle UI supports validate, independent approve (self-approval rejected in UI/API), prepare, activate, verify, rollback (creates draft), preview comparison and effective config display. |
| WS-4 Connectors / dual OMS / availability | Implemented locally | Connector/instance/binding governance APIs: `GET /api/v1/integrations/landscape`, `POST /api/v1/integrations/oms/switch`, `POST /api/v1/inventory/availability` with typed failures, source/version/instance/timestamps, simulated marker, no exclusive promise, simulator production rejection; Integration Hub page replaced demo data and exposes availability simulation + OMS switch. |
| WS-5 Payment intent / controlled PSP / convergence | Implemented locally | `payment_intents` + `payment_attempts` tables; `POST/GET /api/v1/payment-intents`, `/attempts`, `/query`; quote verification against commerce runtime; server-side merchant routing; success/declined/unknown/timeout simulator; UNKNOWN/TIMEOUT preserves pending payment and blocks retry until original-reference query; idempotent convergence with one payment record and `payment.settlement.recorded.v1` outbox; legacy direct payment creation gated; refund deferred with explicit M-phase reason; Sales Workspace payment panel shows attempts/allowed actions/query/refund-disabled reason. |
| WS-6 Continuity / pending requests | Implemented locally | `POST /api/v1/continuity/evaluate`, `POST/GET /api/v1/continuity/pending-requests`, `/resolve`; failure-specific decisions with no inventory promise; durable idempotent pending requests; UI evaluation/create/list/recover flow. Fault-drill scripts are covered by API/UI smoke and unit tests; production simulator guard verified. |
| WS-7 Trace / observability / SIEM | Implemented locally | `transaction_trace_events` plus `GET /api/v1/traces?reference=` and `POST /api/v1/traces/events`; payment runtime forwards trace events; query aggregates quote/order/payment/continuity chain across original references and computes outcome/allowed actions; group tenant denied; Trace page replaced demo data with real query, outcome, timeline, permission-gated technical details and stale/loading/empty/error states. SIEM forwarder and mock already verified in D-07..D-11; Prometheus/Grafana/Loki rules for new metrics still target-environment validation. |
| WS-8 Console IA / tokens / de-demo / i18n / a11y | Implemented locally | Two-space navigation (Group: Overview/Maisons/Platform Capabilities/Integration Hub/Platform Operations/Administration; Maison: Overview/Commerce/Channels & Boutiques/Business Policies/Integration/Operations/Governance; SA minimal Sales Workspace); TopBar workspace selector/env/market/language/identity/logout; navy palette/background/status/font/topbar/sidebar/drawer/reduced-motion tokens; Workspace/Policy/Integration/Trace pages real APIs with full state handling; i18n zh/en key parity (1723 keys) and parity script; responsive 1440/1366/1280/1024 smoke; 403 does not log out; language switch fixed for locale detection; production build verified. |
| WS-9 Deployment / capacity / acceptance / docs | Partially implemented (local evidence complete) | Compose/Helm/Kong/env updates for new endpoints and default-off flags; local H2 stack + synthetic seed + API/UI end-to-end smoke; unit/startup/migration tests green; harness check green. Real MySQL migration proof, Helm template/cluster validation, HPA/KEDA load tests, S-AC01..12 three-round evidence and external cutover remain target-environment items. |

## 2. New/Updated Endpoints

### Management runtime (`8113` local)
- `GET /api/v1/workspaces`
- `POST /api/v1/workspaces/{workspaceId}/session`
- `GET /api/v1/workspaces/{workspaceId}/capabilities?brandId=`
- `GET /api/v1/workspaces/{workspaceId}/brands`
- `POST /api/v1/workspaces/logout`
- `GET /api/v1/config/effective?tenantId=&maisonId=&channelType=&channelInstance=&boutiqueCode=`
- `PUT /api/v1/config/items`
- `POST /api/v1/policy-decisions/evaluate`
- `POST /api/v1/policy-decisions/compare`
- Policy release APIs (`/api/v1/policy-releases...`) now derive mutation actor from the verified JWT subject when Authorization is present.

### Commerce runtime (`8110` local)
- `POST /api/v1/quotes`, `GET /api/v1/quotes/{quoteNo}`, `GET /api/v1/quotes/price-book`
- `POST /api/v1/orders` (optional `quoteId`; enforced when `ce.quote.enforce=true`), `GET /api/v1/orders/{orderNo}`
- `POST /api/v1/continuity/evaluate`
- `POST/GET /api/v1/continuity/pending-requests`, `GET /api/v1/continuity/pending-requests/{requestNo}`, `POST /api/v1/continuity/pending-requests/{requestNo}/resolve`
- `GET /api/v1/traces?reference=`, `POST /api/v1/traces/events`

### Integration runtime (`8112` local)
- `GET /api/v1/integrations/landscape`
- `POST /api/v1/integrations/oms/switch`
- `POST /api/v1/inventory/availability`

### Payment runtime (`8111` local)
- `POST/GET /api/v1/payment-intents`, `GET /api/v1/payment-intents/{intentNo}`
- `POST /api/v1/payment-intents/{intentNo}/attempts`
- `POST /api/v1/payment-intents/{intentNo}/query`, `POST /api/v1/payment-intents/{intentNo}/attempts/{attemptNo}/query`

## 3. Feature Flags and Rollback

| Flag | Default | Purpose |
|---|---|---|
| `CE_SYNTHETIC_ENABLED` (`ce.synthetic.enabled`) | `false` | Seeds synthetic workspaces/capabilities/config/policy releases/price book/connectors. Never enable in production. |
| `CE_QUOTE_ENFORCE` (`ce.quote.enforce`) | `false` | Requires quoteId for order acceptance (also accepts quoteId when false). Local H2 script enables it. |
| `CE_PAYMENT_SIMULATOR_ALLOWED` (`ce.payment.simulator.allowed`) | `false` | Enables controlled PSP success/declined/unknown/timeout/query simulation. |
| `CE_PAYMENT_INTENT_VERIFY_QUOTE` (`ce.payment.intent.verify-quote`) | `true` | Verifies payment intents against commerce quote before creation. |
| `CE_PAYMENT_INTENT_REQUIRE_BINDING` (`ce.payment.intent.require-binding`) | `true` in runtime YAML | Blocks legacy direct `POST /api/v1/payments` except with internal token. |
| `CE_INTEGRATION_SIMULATOR_ALLOWED` (`ce.integration.simulator.allowed`) | `false` | Enables typed OMS availability simulation overrides. |
| `CE_AUTH_SESSION_TTL_SECONDS` | `3600` | Workspace session token TTL. |

Rollback: set the relevant flag to `false` and restart the owning runtime; schema migrations are additive/idempotent and no data-destructive migration was introduced. Event schema `payment.settlement.recorded.v1.json` is additive.

## 4. Verification Evidence (Local H2)

- Backend clean compile/package: passed (`./mvnw -q package -Dmaven.test.skip=true -Djacoco.skip=true`).
- New unit tests (all passing): `PolicyDecisionServiceTest`, `PaymentIntentServiceTest`, `QuoteServiceTest`, `ContinuityServiceTest`, `IntegrationGovernanceServiceTest`.
- Existing targeted tests passing: configuration-service tests, payment-service tests (`PaymentServiceTest`, callback verifier/binding/PSP RSA, `PaymentApplicationTests`), commerce runtime order acceptance/migration/startup/identity/architecture tests, management/integration/payment runtime API+worker startup tests.
- Frontend: `npx tsc --noEmit`, `npx vitest run` (23 tests), `npm run build`, `npm run build:prod`, i18n parity check (`1723 keys`) all passed.
- Local full-stack HTTP smoke: login → workspace list/session → effective config → policy lifecycle (draft/validate/self-approve 403/independent approve/prepare/activate/verify/rollback) → PDP evaluate/compare → quote/create order/replay/tamper rejection/readback → payment intent/amount mismatch rejection/unknown → retry blocked 409 → query success once → integration landscape/OMS switch/availability timeout → continuity evaluate/pending create → trace by order/quote/payment/intent/command id → group tenant 403 isolation all passed.
- Local real-browser Playwright smoke (`admin-console/scripts/run-ui-smoke.mjs`, Chromium, zh locale + EN/zh switch): login/workspace switch, capability/config, policy simulator + draft + self-approval rejection, integration landscape availability + OMS switch, sales quote/order/payment unknown/query/continuity pending/recover, trace query + technical details, 403 no-logout, language switch, 1440/1366/1280/1024 layouts, logout all passed; expected 403 network console entries only.
- Synthetic seed idempotency: `python3 scripts/synthetic-seed.py --check-idempotent` passed with seed `synthetic-v1.0`.
- `make harness-check`: validation/migrations/secrets pass (dependency/gitleaks scanners skipped only where tooling is unavailable, as before).

## 5. Remaining Target-Environment-Only Items

1. **Real MySQL migration/upgrade/restart evidence** for new V3/V33/V8/V4 migrations (H2 MODE=MySQL used locally because no MySQL/Docker on this workstation).
2. **Real Keycloak JWKS token exchange** replacing local HS256 workspace session exchange; workspace session refresh/revocation against IdP.
3. **Real external systems**: Vault KV v2, SIEM collector, cloud Kong/WAF with verified tenant header injection, PSP sandbox (WeChat v3/Alipay RSA2 live certificates), target OMS A/B, SAP/CRM read-only endpoints. Local mocks/Postman scripts are prepared.
4. **Helm/Kubernetes/Istio/NetworkPolicy actual cluster verification**, HPA/KEDA capacity and recovery drills, k6 load tests.
5. **Formal S-AC01..12 three-consecutive-round acceptance evidence** on a fixed main SHA using real CE + explicitly labeled OMS A/B and PSP simulator; local smoke is functional evidence, not a substitute for that formal run.
6. **Legacy service write-path convergence / cart split-checkout** requires running the legacy cart/order services and target MySQL; not part of the H2 local stack.
7. **Prometheus/Grafana/Loki alert proof** for new payment/continuity/trace metrics and SIEM forwarding under real SIEM/collector infrastructure.

## 6. Frontend Review Cleanup (2026-12-19)

After a UI/UX review, the following frontend regressions and rough edges were fixed without changing backend API contracts:

- **Complete discoverable navigation**: Group and Maison two-space IA remains primary, with nested submenus restoring all existing capabilities (Order Center modules, OMS/adapters, monitoring/trace, system/governance modules, Developer Portal) under permission-filtered parents; `Operations` is available to auditors (`av:view`).
- **Group Overview**: replaced the legacy commercial dashboard for `/` and `/dashboard` with a real governance overview (accessible Maisons, brands, platform capability count, locked Group technical constraints, governance shortcuts). Group pages contain no order/payment/customer KPIs; commercial routes show a localized restriction panel and backend still returns 403.
- **Product-grade pages**:
  - Policy page now has a structured payment/discount policy editor with optional advanced JSON, release status badges, translated statuses/methods, custom confirm dialogs (activate/revoke/rollback), localized API error mapping (self-approval separation-of-duties), channel comparison and side-effect-free draft comparison.
  - Sales Workspace uses numbered steps, quote/order/readback/payment/continuity cards, copyable IDs, localized statuses and allowed actions, localized errors, UNKNOWN-first query guidance, and a clearly labeled non-production PSP simulator section; no raw enum codes are surfaced as primary status.
  - Integration Hub uses custom confirmation dialog for OMS switch, hides switch on the already-bound connector, improves topology view grouping, localizes availability statuses and errors, and labels the availability simulator as a non-production tool.
  - Trace page localizes backend event/outcome messages, maps API errors, shows recent references, stale-input hint, loading/empty/error states, permission-gated technical details; shared EmptyState is fully localized (removed English “There is no data to display.” in zh UI).
  - Workspace page maps synthetic capability reasons and config scope labels to i18n, shows lock badges and hints, and uses consistent surface tokens.
- **Layout and interaction**: TopBar shows workspace loading state without “No workspaces” flash, removes duplicate page-title/identity/logout/theme controls from sidebar, adds theme toggle to TopBar, renders mobile menu only when open, and ConsoleLayout listens to resize with localized aria labels.
- **Drawer/Copy/Error UX**: Drawer supports Escape close, focus trap and focus restoration; new ConfirmDialog and localized API error mapper (`utils/errors.ts`) used across new pages.
- **Session bootstrap fix**: initial workspace bootstrap no longer aborts page data requests/cache (avoiding stuck loading states on direct page reload); actual workspace switch still resets API generation, aborts in-flight requests, clears query cache and drafts, and remounts routes by workspace.
- **Login**: removed automatic password fill for dev role select; added production SSO notice; localized errors; dev-only role helper remains gated by `import.meta.env.DEV`.
- **Tests/E2E**: dev login role inference now maps exact role keys (ops/ops_lead/cs/fin/auditor/security/sa/etc.); Playwright config tests updated with mocked API support; `chromium` project 46 passed (11 auth setup + role/navigation/permission + approval + masked PII + components), `chromium-components` 19 passed; `run-ui-smoke.mjs` real-backend smoke passed; `tsc --noEmit`, Vitest 23 passed, i18n parity 1907 keys, `npm run build` passed.

### 6.1 TopBar / AppMenu refinement (post-screenshot review)

- TopBar: visible product name + environment badge group; desktop sidebar collapse moved into TopBar (`PanelLeftClose/PanelLeftOpen`) instead of floating on sidebar border; workspace selector + type badge separated from brand; market (`CN`) shown only for Maison scope (hidden for Group); module breadcrumb added; language button shows current language (`中文` / `English`); theme button has explicit switch labels; user identity consolidated into an account menu with localized role name (e.g. 系统管理员 instead of `sys_admin`) and logout inside the menu; no standalone accidental-logout icon.
- AppMenu: removed duplicated workspace header in sidebar; navigation starts directly with auto-expanded active branch only (stale groups collapse on route change); Integration submenu converged to `集成全景 / OMS 对接 / 适配器管理（适配器治理与各类型适配器二级折叠）`; naming unified to 适配器/运维监控/系统管理/运营与追踪/系统治理; footer minimized to product + version.
- Tests updated for new labels/nav landmarks/user menu; frontend checks, i18n parity (1928 keys), build, real UI smoke, and both Playwright projects passed again.

## 7. Remediation Batch Update (2026-12-19)

- Synthetic seed upgraded to `synthetic-v1.1` with authoritative reference catalog (2 Maisons, 3 channels, stores, registered/VIC identities, selling entities, merchants, products, OMS A/B, ownership facts, reset/cleanup doc). Local H2 disables legacy Admin BFF seeder.
- Cart partial checkout (P0-11), checkout-bound quotes/orders with risk facts (P0-12), Sales Workspace real basket flow/reload retention, Admin BFF single-writer convergence (P0-13), typed config/Group constraints/legacy bypass retirement (P0-14), approval baseline/locking/readiness (P0-15/16), signed runtime policy snapshots/offline fail-closed (P0-17), dual OMS mapping/sellable projection (P0-24), payment order verification + policy gate (P0-21/22), policy-driven continuity (P0-25), and trace redaction (P0-30/VS-19 partial) implemented with tests.
- New local verification: root modules tests (configuration/cart/commerce/integration/admin-bff), payment 48 tests (excluding Docker `PaymentIntegrationTest`), frontend tsc/vitest/build/build:prod/i18n, Playwright chromium 39 + chromium-components 19 (DEV server; production preview intentionally excludes `/test/approval-chain`), real H2 UI smoke with reload retention, synthetic seed `--check-idempotent`, event/ledger/authz checks.
- Still blocked locally: real MySQL migration/permission proof, real RabbitMQ/ES outage recovery, real Keycloak/Vault/SIEM/Kong/WAF/PSP/OMS/SAP/CRM, Helm/Istio cluster validation, formal three consecutive S-AC01～12 runs on fixed main SHA, full metrics/alerts proof, default-English/WCAG/screenshot artifacts, and full Vault merchant key rotation.
