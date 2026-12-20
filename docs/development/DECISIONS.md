# Commerce Engine Architecture Decisions

## D-04: Compatible Coexistence
- **Status**: Confirmed
- **Date**: 2026-12-10
- **Decision**: New runtime applications and legacy independent services must coexist for at least 6 months.
- **Rationale**: Avoid big-bang migration risk; allow gradual traffic shifting.

## D-05: Gradual Ownership Enforcement
- **Status**: Confirmed
- **Date**: 2026-12-10
- **Decision**: Ownership isolation starts with sidecar recording, then AOP interception, then query rewriting.
- **Rationale**: Minimize disruption to existing queries; collect data before enforcement.

## D-06: Data-Driven Deprecation
- **Status**: Confirmed
- **Date**: 2026-12-10
- **Decision**: Deprecated behaviors (fallback, old proto packages) go through 4 stages: log → alert → block → delete.
- **Rationale**: Prevent production incidents from premature removal.

## D-07: Verified Identity and Default-Deny Management Access
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Runtime and admin entry points verify signed JWTs (JWKS in production, HMAC only for local/dev profiles) with issuer/audience/expiry/tenant checks. Unsigned (`alg:none`) tokens and unverified gateway headers are rejected by default; trusted-header mode requires an explicit flag (`ce.admin.auth.trusted-headers=true`) and is restricted to private gateway deployments. Development login is profile-limited and issues signed tokens.
- **Rationale**: `CommerceIdentityVerifier` previously parsed unsigned claims and `admin-bff` trusted client-supplied `X-User-Id/X-Roles` headers, allowing identity forgery and tenant spoofing.

## D-08: Tenant Scope Binding and Gradual Enforcement
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Every protected request must bind a validated `TransactionScope` from trusted headers/JWT context. `OwnershipEnforcementFilter` supports `off`, `observe` and `enforce` modes (`ce.ownership.mode`); runtime profiles default to `enforce`. Ownership side records and outbox events fail closed without a valid tenant scope. Per-tenant request quotas are available through `TenantQuotaFilter` (`ce.quota.enabled`).
- **Rationale**: Existing `OwnershipEnforcementFilter` was a TODO with no ThreadLocal binding, and outbox/ownership records could be created without tenant facts.

## D-09: Payment and Integration Callback Verification
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: PSP and external adapter callbacks must pass cryptographic signature verification (HMAC/RSA as configured), timestamp/nonce replay checks, IP allowlist checks where configured, and tenant-scoped idempotency before changing state. Mock/stub payment behavior is disabled outside explicitly marked non-production profiles. Payment state changes require a verified callback bound to the original payment/merchant/amount; unverified `fallbackParse` success paths are removed.
- **Rationale**: Previous callbacks accepted missing/placeholder signatures and mock channels could mark payments successful without verifying the provider.

## D-10: Immutable Policy Releases and Signed Runtime Snapshots
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Policy changes follow Draft → Validate → Independent Approve → Prepare → Activate with content-hash binding and separation of duties. Activation produces an immutable release manifest signed with HMAC; rollback creates a new release derived from prior content. Runtime consumers verify signature, hash, expiry and revocation status and fail closed when no valid snapshot exists.
- **Rationale**: `configuration-service` previously stored mutable config rows and rollback only appended a history record, with no signed snapshot for offline runtime operation.

## D-11: Runtime-Owned Migrations and Deployment Boundaries
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: The four runtime applications own their schemas and migrations (`commerce`, `payment`, `integration`, `management`) under `db/ce-application/<owner>`, with platform migrations in `db/migration`. Storage and admin ports bind loopback/private networks only; Istio default-deny uses namespace-wide ALLOW with no rules plus selector-matched ALLOW policies in the actual deployment namespace; public admin routes are disabled by default.
- **Rationale**: Previous migration composer returned no scripts, duplicate migration versions and Helm/Istio namespace/label mismatches broke isolation assumptions, and storage ports were exposed on all interfaces.

## D-12: Server-Authorized Workspaces, Capabilities and Scoped Configuration
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Workspace, membership, capability grant, scoped configuration and session switching live in the management runtime (`workspaces`, `workspace_memberships`, `workspace_capability_grants`, `config_items`). `POST /api/v1/workspaces/{id}/session` verifies the caller and issues a workspace-scoped HS256 token in local/non-production mode (production replaces this with IdP token exchange while keeping the same contract). Group workspaces expose governance/capability/connector configuration only; commerce/payment/quote/order/trace/continuity APIs reject the `group` tenant with 403. Effective configuration resolves boutique → channel instance → channel type → Maison → Group, and locked Group/Maison values reject overrides. Synthetic seed is gated by `ce.synthetic.enabled` (default false).
- **Rationale**: The frontend previously stored an arbitrary workspace id in localStorage and displayed hardcoded workspace/capability data. Backend authority is required so workspace switch, capability visibility and config inheritance are explainable and enforceable.

## D-13: Read-Only Deterministic PDP and Draft Comparison
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: `POST /api/v1/policy-decisions/evaluate` and `/compare` evaluate either the active policy release or a preview/draft release, always reporting policy release id/version, source, matched channels, eligibility, discount and reason with zero transaction side effects. `/compare` evaluates the baseline against the active release (preview fields cleared) and the draft against the requested preview release. Group workspace commercial policy evaluation is rejected.
- **Rationale**: The policy simulator previously called a local JavaScript `simulatePolicy` function, which could drift from server releases and presented fabricated approval steps.

## D-14: Trusted Quote Snapshot and Quote-Enforced Order Acceptance
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Quotes are created only from the server-side `price_book` (client-supplied prices must match; mismatch is rejected), bound to tenant/Maison/channel/customer tier, with expiry, policy release snapshot, canonical JSON snapshot and SHA-256 content hash. Orders accept an optional `quoteId` (legacy five-argument constructor preserved for compatibility) and, when `ce.quote.enforce=true`, must consume an active non-expired quote; order lines/amount/currency/channel are validated against the quote, the quote is marked `CONSUMED`, and `order_quote_links` stores original reference. Idempotency remains tenant-scoped and request-hash bound; same-key retries replay the original order. `ce.quote.enforce` defaults to false for progressive rollout and is enabled in local verification.
- **Rationale**: Client-controlled price/order creation allowed amount tampering and non-reproducible orders; quote snapshots give tamper, expiry and policy-version traceability.

## D-15: Continuity Decisions and Durable Pending Requests
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Continuity distinguishes out-of-stock, timeout, unavailable, unknown, auth/config errors and normal outcomes, returning allowed actions with `inventoryPromise=false` (no exclusive stock promise). Pending requests persist input, idempotency key, original quote/order reference, decision and allowed actions; creation is idempotent per tenant/key and only reports accepted after persistence. Pending requests remain `PENDING_CONFIRMATION` until explicitly resolved to `RECOVERED`/`CANCELLED`.
- **Rationale**: Unknown/timeout failures must not be shown as success/failure or lose user context, and must support refresh/recovery by original reference without auto-compensation (deferred M-phase).

## D-16: Payment Intents, Attempt Ledger and Controlled PSP Simulator
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Payments exposed to the console are created as `payment_intents` bound to a quote and/or order; when `ce.payment.intent.verify-quote=true`, the quote is verified against commerce runtime (tenant, amount, currency, status/expiry; consumed quotes allowed only when bound to the accepted order). Merchant routing is resolved server-side (`ce.payment.merchant.default-id/routes`); mismatches are rejected. `payment_attempts` records every attempt idempotently. The controlled simulator (`ce.payment.simulator.allowed`, default false) supports success/declined/unknown/timeout and query; UNKNOWN/TIMEOUT keeps the linked payment in `PAYING`, rejects new attempts until the original reference is queried, and converges to at most one successful payment record with settlement event `payment.settlement.recorded.v1`. Legacy direct `POST /api/v1/payments` is blocked in runtime via `ce.payment.intent.require-binding=true` (service tests retain legacy flag default false). Refund UI/workflow remains disabled with an explicit M-phase (P0-23) reason.
- **Rationale**: Direct arbitrary payment creation and mock success paths violated PSP ownership/merchant binding and could double-pay or misclassify unknown outcomes.

## D-17: Connector Governance, Dual OMS and Availability Typed Results
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Integration runtime stores connectors, environment instances and Maison-tenant connector bindings; landscape shows real health/version/owner/simulated markers and read-only Payment Runtime connectors. OMS A/B switching is tenant/Maison scoped and requires a healthy connector. Inventory availability returns typed status (`AVAILABLE`, `OUT_OF_STOCK`, `TIMEOUT`, `UNAVAILABLE`, `AUTH_ERROR`, `CONFIG_ERROR`, `UNKNOWN`) with connector source/version/instance/timestamps and `simulated` flag, and never promises exclusive allocation. Simulator overrides require `ce.integration.simulator.allowed=true` (default false) and are rejected otherwise.
- **Rationale**: The Integration landscape previously used `demoIntegrations`; OMS failures must be distinguishable and feed continuity decisions without fake success.

## D-18: Unified Trace Projection, Synthetic Seed and Rollout Flags
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Commerce runtime stores `transaction_trace_events` for quote/order/continuity and accepts trace events from payment runtime; queries by any original reference (orderNo, quoteNo, paymentNo, intentNo, commandId) merge direct-reference events with tenant-scoped events whose details contain that reference, ordered by time, and compute outcome/allowed actions. Group tenant trace access is denied. `scripts/synthetic-seed.py` provides idempotent local synthetic initialization/verification (seed version `synthetic-v1.0`, `--reset` restarts local H2 stack, production guard rejects `CE_ENV=prod`). New runtime flags default off (`CE_SYNTHETIC_ENABLED`, `CE_QUOTE_ENFORCE`, `CE_PAYMENT_SIMULATOR_ALLOWED`, `CE_INTEGRATION_SIMULATOR_ALLOWED`); local H2 verification enables them explicitly. Rollback disables the flags; quote-enforced orders can be reverted by setting `CE_QUOTE_ENFORCE=false` while legacy compatible behavior remains.
- **Rationale**: Trace UI previously used demo events/outcome; demos hardcoded business results, and synthetic seed/reset behavior must be repeatable and clearly non-production.

## D-19: Cart Split Checkout Lineage and Fail-Closed Cart Inputs
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Cart lines entering checkout are split with a pessimistic lock on the master cart, optional per-line optimistic version check, quantity validation, required trusted line price/currency, and atomic transaction rollback. The new checkout line receives its own lineId and stores `masterCartLineId`; the master line stores `checkoutCartLineId` for its latest split, while append-only `cart_line_links` records every master↔checkout line link and quantity. Checkout carts preserve SKU, quantity, VAS, price breakdown, store/channel/customer/selling-entity ownership. Unknown/unimplemented actions (promotion, shipping fee, custom fields, unknown action names) and missing/negative/mismatched prices are rejected instead of returning fake success. Ownership checks require tenant/Maison/market/selling entity plus registered customer or guest session; list queries are DB-scoped. Idempotent split/checkout keys use shared scoped idempotency records.
- **Rationale**: Partial checkout previously referenced the master cart number, lacked concurrency protection and ownership checks, rounded missing price to zero, and silently treated stub actions as success.

## D-20: Immutable Quote Snapshot, Checkout Binding, Risk Gate and Typed Order Writes
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Quotes may bind to a master/checkout cart and selected open lines after verifying cart ownership and scope; quote lines store price source/version, `HALF_UP` rounding mode, checkout/master line references, price breakdown JSON and expiry. The canonical snapshot is hashed with SHA-256 and includes cart/checkout/policy facts; quote validation rejects snapshot/content hash or totals inconsistency and expired quotes are rejected without disturbing carts. Order acceptance consumes a quote under a pessimistic lock, validates client amounts/currency/channel/checkout references against the snapshot, copies line composition to `order_items`, links order↔quote↔cart and persists a `order_risk_decisions` fact. Risk gate defaults fail-closed (`RPC_ERROR` when unconfigured/unreachable/invalid response); controlled PASS simulator is only allowed with explicit non-production flag and is marked `simulated=true`. Only `PASS` produces `order.created.v1`/`DRAFT`; `REVIEW` -> `PENDING_REVIEW`, `REJECT` -> `REJECTED` (persisted), `RPC_ERROR` -> `RISK_UNAVAILABLE`; non-PASS outcomes never emit a success event.
- **Rationale**: Client-supplied prices/totals, missing risk facts and non-quote orders allowed amount tampering, lost rejections and ambiguous accepted state.

## D-21: Admin BFF Single-Writer Transaction Boundaries
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Admin BFF order commands forward the original Authorization and scope headers to Commerce Runtime (`/api/v1/orders` list, `/by-id/{id}`, confirm/cancel and other order commands implemented in Commerce). When Commerce is unavailable Admin returns 503 and never writes local legacy order/payment tables. Legacy direct admin order creation, direct admin payment creation, admin payment callback, and admin `pay` bypass are retired with explicit 409/410 responses. Batch confirm/cancel use the owning runtime REST endpoints; risk-review list no longer synthesizes demo orders. Commerce order commands are transactional so state and Outbox events commit/rollback together; cancelling an OMS-assigned/allocated order fails closed with a clear OMS confirmation error rather than faking cancellation. Legacy `admin-bff` DataSeeder can be disabled (`admin.bff.legacy-seed.enabled`) and is disabled in the local H2 stack so synthetic reference data is authoritative.
- **Rationale**: P0-13 requires single authority for order/payment state; local BFF DB writes and bypass endpoints could succeed while Commerce was down.

## D-22: Authoritative Synthetic Reference Data (VS-05)
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: `GET /api/v1/synthetic/reference-data` (management runtime, enabled only by `ce.synthetic.enabled=true`, authenticated) exposes deterministic synthetic seed `synthetic-v1.1`: two Maisons (`maison-a`/Cartier, `maison-b`/Van Cleef), three channels (`web`, `crc`, `retail`), three stores per brand, registered and VIC test identities, selling entities, simulated payment merchants, explicit `SYNTHETIC_PRICE_BOOK` / `synthetic-v1` price sources, OMS A (`oms-baison`) / OMS B (`oms-baozun`) bindings and ownership facts; every record carries `synthetic=true` and `source=SYNTHETIC_SEED`. `scripts/synthetic-seed.py` verifies all of these plus price-book provenance and idempotency; `--reset` restarts the local in-memory H2 stack for clean re-initialization; production guard rejects `CE_ENV=prod`. No real customer data or production credentials are seeded.
- **Rationale**: VS-05 requires repeatable non-production data with traceable identity/ownership/source; local legacy seeders did not cover stores/identities/selling entities/merchants/ownership and could not prove isolation or provenance.

## D-23: Typed Config Definitions, Group Hard Constraints and Read-Only External Master Data
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Configuration keys are governed by `ConfigDefinitionRegistry` (owner level, type, allowed values/range, hard-constraint flag, external read-only flag). Maison/channel values must satisfy Group hard constraints (e.g. `payment.allowed_methods` may be narrowed but never expanded; `security.require_mfa` cannot be disabled; discount rates cannot exceed Group max) and may change permitted Maison defaults within allowed ranges. Unregistered keys and external master-data keys (`master.*`, `external.sap.*`) are rejected; only Group can lock new configuration. `GET /api/v1/config/effective-detailed` returns deterministic resolution status (`SET`, `INHERITED`, `LOCKED`, `MISSING`, `DISABLED`, `EXTERNAL_READONLY`) with definition owner/source/version. Legacy mutating `/api/v1/configuration/*` REST and `ConfigEntryAdminGrpcService`/`FeatureFlagAdminGrpcService` writes are retired with explicit denial; reads remain authenticated.
- **Rationale**: P0-14 requires backend-enforced inheritance/hard constraints, explicit external master-data read-only behavior and removal of legacy write bypasses.

## D-24: Trusted Policy Approval Baseline and Coordinated Activation
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Policy releases require `DRAFT -> VALIDATED -> APPROVED -> PREPARED -> ACTIVE`; approval rejects drafts, content changed after validation/approval, creator self-approval, and baseline changes since validation; validation records validator and captures the current active baseline release/hash. Prepare requires independent approval, verifies content hash and current Group hard constraints, records readiness/component-version checks, and allows only one `PREPARED` release per scope under pessimistic scope locking. Activate requires prepared readiness, rechecks content/Groups constraints, is idempotent for an already active release, signs a manifest containing component versions, supersedes prior active releases for the same scope, and rollback creates a new draft that must pass the same current validation/approval constraints before activation. `PolicyRelease` gains optimistic `version` and validator/baseline/readiness columns (management migration V4).
- **Rationale**: P0-15/16 require binding content/baseline, separation of duties, concurrency uniqueness and rollback that conforms to current Group constraints rather than only appending history.

## D-25: Signed Runtime Policy Snapshots, Offline Cache and Pinned Transactions
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Commerce and Payment runtimes resolve active policy snapshots from Management, verify HMAC signature, canonical content hash, scope, status and expiry, and cache verified signed snapshots (`runtime_policy_snapshots`, `payment_policy_snapshots`). Missing/invalid policy fails closed; no built-in default is substituted. If Management is unreachable a previously verified cached snapshot may be used while valid; explicit 404/revocation/expiry fails closed. Quotes pin release/hash/manifest signature/expiry/source; order acceptance re-verifies the pinned quote snapshot without requiring the old release to still be active; payment intents pin release/hash/expiry/source and verify order binding (status/risk/quote/cart/amount/currency) in addition to quote verification, then enforce policy eligibility (channel/method/amount/currency). Continuity decisions are derived deterministically from the verified snapshot's `continuity` rules/limits and include policy release/version/source/input hash; explicit rejects and auth/config errors can never become pending. PDP no longer falls back to built-in policy when no active release exists.
- **Rationale**: P0-17/21/22/25 require fixed versions for new and in-flight transactions, offline continuity with approved trusted snapshots, fail-closed configuration outages and runtime policy enforcement rather than advisory-only decisions.

## D-26: Dual OMS Standard Mapping, Sellable Projection and Explicit Rejection Semantics
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Integration runtime maps Baison (`code/data.stockQty`) and Baozun (`success/result.availableQuantity`) responses to one standard sellable result (`AVAILABLE/OUT_OF_STOCK/TIMEOUT/UNAVAILABLE/AUTH_ERROR/CONFIG_ERROR/UNKNOWN`) with node, selling entity, market, channel, source, mapping version, observed time, expiry and explicit `inventoryPromise=false`/`allocationImplemented=false`. Projections are stored in `inventory_sellable_projections` keyed by tenant/Maison/market/selling-entity/node/channel/SKU; cache reads (`GET /api/v1/inventory/sellable`) return only current available projections and never cache explicit rejects/out-of-stock as success. Missing fields, wrong SKU, auth/config errors and timeouts fail closed; simulator is applied only at the external OMS call boundary behind `ce.integration.simulator.allowed` (default false), with real HTTP endpoints supported when configured.
- **Rationale**: P0-24/VS-13 require provider-different response mapping, ownership/node isolation, provenance/validity and no fake success; the legacy response simulator previously bypassed any real mapping.

## D-27: Trace Redaction, Evidence Boundaries and Local Verification Limitations
- **Status**: Confirmed
- **Date**: 2026-12-19
- **Decision**: Commerce trace storage/query redacts sensitive keys (token/secret/password/authorization/card/email/phone/address etc.) and masks emails, phone numbers, card numbers and bearer tokens before persistence; trace outcome surfaces policyReleaseId/version when present. Local verification (H2, shared-secret workspace tokens, controlled PSP/OMS simulators) is explicitly functional evidence only, not formal S-AC01～12 exit evidence. Real MySQL/Docker/Helm/Keycloak/Vault/SIEM/Kong/WAF/PSP/OMS/SAP/CRM and three consecutive S-AC runs remain target-environment gates.
- **Rationale**: P0-30/VS-19 require no sensitive data leakage while retaining traceability; local constraints must be recorded honestly rather than counted as pass.

## D-28: Admin Console Workspace × Capability × Route Boundary and Single RBAC Source
- **Status**: Confirmed
- **Date**: 2026-12-20
- **Decision**: Group workspaces are governance-only and Maison workspaces are commercially scoped. `WorkspaceBoundaryInterceptor` rejects Group access to Maison commercial APIs (`WORKSPACE_GROUP_COMMERCIAL_FORBIDDEN`) while retaining governance endpoints; Group workspace responses/menus/pages are trimmed to technical/security/resource governance only. `platform/common-security/.../Role.java` is the single backend role/permission source; `admin-console/src/services/permissions.ts` mirrors it and is covered by parity tests; `PermissionInterceptor` fails closed on unannotated handlers; sensitive controllers (Av/ApiDiscovery/ApiProxy/PendingEvent/ReturnRefund/CRM/Integration) carry explicit `@RequirePermission` annotations and legacy `ic:adp:*` keys are replaced by `ic:adapter:*`. The permission/role center is a read-only projection of `Role`; legacy DB-mutating role/permission endpoints return 410. Frontend route metadata (`config/routes.ts`), `WorkspaceGuard`, responsive menus and action guards derive from the same permission keys; workspace switching is transactional (new session first, then swap state, preserving drafts and surfacing errors without mutating the previous workspace). Policy release and approval actions require independent roles and enforce separation of duties server-side.
- **Rationale**: Previous UI-only hiding left APIs open, Group tokens could read Maison commercial data/AV traces, `ic:adp:*` mismatched canonical permissions, and the editable RBAC tables did not affect real JWT authorization.
- **Rollback**: Keep `WorkspaceBoundaryInterceptor` and permission annotations in place (security fixes are not feature-flagged); if a specific role needs adjustment, update `Role.java` and mirrored `permissions.ts` together. Workspace UI guards/menus can be reverted by git without weakening server-side boundary enforcement.

## D-29: Admin Console Data Authenticity, Async State and Error/Degradation Contract
- **Status**: Confirmed
- **Date**: 2026-12-20
- **Decision**: UI must not fabricate success, health, metrics, empty states or identity. All data views use explicit loading/empty/error/stale/degraded states (`PageState`, `EmptyState`, `DegradedBanner`, `StatusBadge`, `AsyncState` patterns); missing/unknown backend data is rendered as unknown/unprobed/`—` rather than green healthy or zero. Infrastructure health returns structured `status/source/reason/checkedAt/responseTimeMs` metadata from bounded parallel probes with real self-probe and cache, and never creates tickets or synthesizes UP on GET. Simulators are controlled non-production capabilities and must be labelled simulated; KPI/overview data comes from runtime APIs with consistent pending definitions. Errors are mapped through `apiErrorMessage` with stable codes/trace IDs (including 429/500/timeout/network/no-active-release/workspace), and backend reason codes/params are localized on the client. M-phase capabilities (real refund/return funds, real PSP/OMS/SAP/CRM, incident/MTTR feeds) display explicit deferred/degraded notices and never offer half-working write actions.
- **Rationale**: The review found hardcoded dashboards, green health badges with no probe, fake payment/refund actions, demo fallbacks that masked failures, and raw backend/English errors leaking into localized UI.
- **Rollback**: Frontend presentation can be reverted via git; health/structured metadata and removal of GET side effects are safety fixes and remain. Feature-specific capabilities are gated by existing non-production flags (`ce.integration.simulator.allowed`, `ce.payment.simulator.allowed`, `ce.synthetic.enabled`) defaulting to false.

## D-30: Unified Governance Release Closure, Audit Redaction and Retired Auto-Approval
- **Status**: Confirmed
- **Date**: 2026-12-20
- **Decision**: Policy, Saga and configuration/compliance/referential governance follow explicit draft → validate → independent approval → prepare → activate/rollback with content hashes, actor capture, separation of duties (`creator != approver`, independent role permission checks), optimistic/concurrency guards and fail-closed errors. Policy activation signs immutable runtime snapshots consumed by runtimes; rollback creates a new draft passing current Group hard constraints. Saga definitions are immutable versioned snapshots (`DRAFT/VALIDATED/APPROVED/PREPARED/ACTIVE/SUPERSEDED/ROLLED_BACK`, V6 idempotent migration) with validation (non-empty steps, no cycles/unknown services/invalid branches/timeouts/retries), dry-run/impact/version history, active-instance impact checks, SoD approval, explicit activate/rollback, and atomic registry switch; saving never directly overwrites live runtime definitions. Legacy FeatureFlag/Config/Compliance/Referential write endpoints return 410 and can no longer auto-APPROVE; external master data (`master.*`, `external.sap.*`) is read-only. Audit aspect excludes authentication endpoints, recursively redacts credentials/tokens/passwords/card/contact fields (`SensitiveDataRedactor`), supports combined filters/pagination and permission-gated export (`sc:audit:export`).
- **Rationale**: Mutating governance endpoints bypassed review and runtime activation, Saga YAML could overwrite live definitions with empty/invalid steps, legacy config/compliance writes auto-approved changes, and audit snapshots could persist passwords/JWTs.
- **Rollback**: Governance tables/migrations are additive and idempotent; disabling/rolling back UI routes and reverting API changes restores prior behavior while keeping audit redaction and retired insecure write endpoints active. Saga active overrides are stored separately from classpath baselines so rollback re-activates a prior immutable version.

## D-31: Admin Console Design System, Theme, Accessibility and Responsive Contract
- **Status**: Confirmed
- **Date**: 2026-12-20
- **Decision**: Semantic CSS variables in `index.css` (light/dark) are the single color source, exposed through Tailwind semantic tokens; `ThemeProvider` is mounted at `main.tsx` root (covering Login), supports light/dark/system tri-state with `color-scheme`, system theme listener and pre-hydration theme script. Shared primitives (`Dialog`, `ConfirmDialog`, `Modal`, `Drawer`, `Button`, `IconButton`, `Input`, `Select`, `TextArea`, `DatePicker`, `Switch`, `Badge`, `StatusBadge`, `Card`, `DataTable`, `Pagination`, `PageHeader`, `PageState`, `EmptyState`, `ToastContext`, `GlobalConfirmHost`) replace ad-hoc implementations. Dialog/Drawer implement portal, `role=dialog`, `aria-modal`, labelled/described ids, initial focus, Tab trap, Escape close, focus return, body scroll lock and responsive mobile sheet sizing; antd static `Modal.confirm`/`message` are removed in favor of event-driven native confirm/toast hosts. Accessibility baseline: no text below 12px, 44px mobile touch targets, labelled controls/icon buttons, keyboard-operable menus/tabs/tables/dialogs, visible focus, `aria-current`/`aria-expanded`, single `h1` per page via `PageHeader`. Responsive baseline: TopBar/ConsoleLayout use CSS variables, no page-level horizontal overflow across 360/390/768/1024/1280/1366/1440, wide tables use internal scroll/card strategies, menus collapse to a focus-trapped drawer.
- **Rationale**: The review measured 10px text, 45 dialogs without semantics/focus handling, clipped 390px TopBar, dark-mode contrast failures (lowContrast up to 19/page), duplicated components/status maps and global `overflow-x:hidden` masking overflow.
- **Rollback**: Theme and primitives are frontend-only and reversible by git revert; tokens are additive aliases over existing classes. Security/accessibility fixes in dialog focus handling and form labels are retained.

## D-32: Legacy Page Retirement, Payment/Refund Honesty Gate and M-Phase Deferral
- **Status**: Confirmed
- **Date**: 2026-12-20
- **Decision**: Legacy write-capable pages and endpoints are retired or made read-only rather than left as half-working entry points. Admin BFF legacy direct order creation, direct payment creation, admin payment callback and `pay` bypass return 410; legacy Saga payment-callback is disabled by default (`admin.bff.legacy.payment-callback.enabled=false`) and returns 410 unless explicitly enabled for controlled non-production use; refund API returns 501 with M-phase reason and UI disables/annotates refund actions. Legacy Integration OMS/adapter pages redirect into the unified Integration Runtime-backed shell (`/ic/landscape`), preserving `?tab=`, `?type=`, `?detail=` and other query params. Legacy adapter governance write endpoints (create/update/delete/heartbeat/field-mappings/interfaces/test-interface/switch/switch-history/sync triggers) return 410 `LEGACY_ENDPOINT_RETIRED`; read endpoints remain for compatibility and runtime `handoff`/`cancel` hooks remain but reject Payment Runtime connectors with 409 `READ_ONLY`. Legacy SC CRUD forms are read-only/removed where authority moved to governance endpoints; AV sample/demo views are grouped under a labelled Lab with row-level "Sample data (not connected)" badges and disabled non-functional controls; risky SQL/curl/mock timers and fake Replay/MTTR results are removed or replaced by honest planning/empty states. DevPortal proxy remains the only outbound path (no arbitrary URL fetch), requires `dp:api:playground`, blocks internal segments, and audits mutating proxy calls.
- **Rationale**: The review found contradictory legacy payment/refund/saga callbacks and adapter writes that could bypass PSP/OMS/runtime authority or fake success, blank/dead routes, and demo pages masquerading as production data.
- **Rollback**: Frontend redirects and retirement notices are reversible via git; retired backend endpoints are intentionally not re-enabled except via the explicit legacy payment-callback feature flag. Real refunds remain blocked until Phase M implements payment-bound, idempotent, approval-controlled fund flows.

## D-33: Integration Runtime as Single Authority for Connector/Binding/Availability/History
- **Status**: Confirmed
- **Date**: 2026-12-20
- **Decision**: Integration Runtime (`/api/v1/integrations/*`, `/api/v1/inventory/*`) is the single authority for connectors, environment instances, Maison bindings, OMS authorization, sellable availability and OMS switch history. Landscape returns real metadata (`source`, `simulated`, `owner`, `authorizationSource`, `readOnly`, `switchable`, `probed`, `healthSource`, `lastCheckedAt`, `healthDetail`, status starts as `unknown` until probed). OMS switch requires Maison scope, a reason (≤512), target existence/authorization/health/config precheck, cross-brand conflict rejection and Payment connector read-only; Group switch/availability/sellable/history return 403; successful switches are idempotent, write an immutable history record (operator, Maison, reason, timestamps, trace) and SIEM audit. Availability returns typed results (`AVAILABLE/OUT_OF_STOCK/TIMEOUT/UNAVAILABLE/AUTH_ERROR/CONFIG_ERROR/UNKNOWN`) with complete standard fields (scope, node/channel/selling entity/market, `source/mappedFrom`, retryable/explicitReject/cacheable, `inventoryPromise=false`, `allocationImplemented=false`, timestamps/expiry) and only caches AVAILABLE projections; `source` is classified by actual execution path so `sim://`/simulated paths never appear as real. Payment Runtime connectors are read-only everywhere; old `/admin/api/v1/adapters*` writes are retired (D-32) and runtime hooks reject payment connectors. OpenAPI `contracts/openapi/inventory.yaml` documents POST availability, landscape/switch/history and full SellableProjection fields; new tables use idempotent V6 migration.
- **Rationale**: The review found two contradictory connector/OMS data sources (new landscape vs legacy BFF), unverified `authorized=true` defaults and unguarded OMS switching, fake healthy status, incomplete availability semantics and stale OpenAPI contracts.
- **Rollback**: Migration `V6__oms_authorization_and_switch_history.sql` is additive/idempotent; UI and endpoint routing changes can be reverted via git, while legacy write retirement and OMS authorization/audit checks are security fixes retained. Local H2/simulator evidence is functional only and does not replace target-environment OMS/PSP/DB validation.

## D-34: Admin Console Remediation Verification Evidence Boundary (Batch 0–2)
- **Status**: Confirmed
- **Date**: 2026-12-20
- **Decision**: Local verification (H2 in MySQL mode, shared-secret dev tokens, controlled PSP/OMS/risk simulators, Playwright with synthetic mocks and local H2 UI smoke) is recorded as functional evidence for Admin Console remediation only. Trivy/gitleaks absence, Docker/Testcontainers-dependent tests, real MySQL/Flyway least-privilege checks, Helm/K8s/Istio/NetworkPolicy, Keycloak/Vault/SIEM/Kong/WAF, real PSP/OMS/SAP/CRM integrations, RabbitMQ/Elasticsearch failure recovery and three consecutive S-AC01–12 runs in the target environment remain explicit external gates and are not claimed as passed. JaCoCo threshold may be skipped only for targeted functional test runs and is not reported as coverage gate success.
- **Rationale**: AGENTS.md and the review report require honest evidence boundaries and prohibit treating local/mock runs as formal Version S exit evidence.
- **Rollback**: Not applicable (documentation/evidence governance).

## D-35: Manual Risk Release Normalization, Policy Approval History and Governance UI Wiring
- **Status**: Confirmed
- **Date**: 2026-12-20
- **Decision**: `POST /api/v1/orders/{id}/risk-decision` in Commerce Runtime normalizes `APPROVE`/`ACCEPT`/`MANUALACCEPT` to the canonical persisted decision `PASS`, `MANUALREJECT` to `REJECT` and `MANUALREVIEW` to `REVIEW`; terminal orders reject further risk decisions; rejection requires a reason. A PASS/manual acceptance releases `PENDING_REVIEW`/`RISK_REVIEW`/`RISK_UNAVAILABLE` orders to `DRAFT`, marks the bound quote `CONSUMED` (and records `PENDING_REVIEW`/`REJECTED` for other decisions), appends a manual `OrderRiskDecision` fact and emits `order.risk.released.v1`, so payment intent verification sees `riskDecision=PASS` and a payable order. Policy Simulator exposes per-release lifecycle history from `GET /api/v1/policy-releases/{releaseNo}/audit` in a drawer using the localized `ApprovalChainViewer`; the SC approval history modal reuses the same component, showing actors, timestamps, comments and rejection reasons instead of a bespoke timeline.
- **Rationale**: The manual risk workbench could persist `MANUALACCEPT`/`ACCEPT` while leaving orders in a non-payable state, blocking payment after human approval; approval comments were stored only in audit rows and not visible in the UI; duplicate approval/history presentations diverged in i18n and accessibility.
- **Rollback**: Controller normalization and quote/order transitions are backward compatible with existing statuses; canonical persisted values (`PASS/REVIEW/REJECT`) match the original risk gate contract. UI drawers/components can be reverted independently via git.

## D-36: Frontend Hygiene, Accessibility and Responsive Regression Gates
- **Status**: Confirmed
- **Date**: 2026-12-20
- **Decision**: `admin-console/scripts/check-frontend-hygiene.mjs` (`npm run check:hygiene`) is a CI gate that fails on antd imports/static confirm-message usage, `@ts-nocheck`, legacy `slate-*`/`bg-white` palette classes, raw hex colors in className, text below 12px, `t('key') || 'fallback'` patterns, legacy `ic:adp:*` keys, hardcoded CJK outside locale/`defaultValue`/explicit allowlist, and static `t('key')` calls whose key is missing in either zh or en. `npm run verify` runs i18n parity, hygiene, TypeScript, Vitest and production build. Playwright component suite includes `accessibility-responsive.component.spec.ts` checking every representative Maison/Group route for exactly one visible `h1`, accessible names on interactive elements/controls/dialogs, no duplicate ids, no page-level horizontal overflow from 360 to 1440px, and WCAG AA contrast on login/key pages in dark theme. Semantic solid danger token (`--status-error-solid`) is separated from error foreground token so dark-mode danger buttons keep white-text contrast; disabled text token meets 4.5:1 in both themes.
- **Rationale**: Batch 2 requires automated enforcement of design-system tokens, i18n, accessibility and responsive contracts rather than one-off manual fixes; prior legacy classes and fallbacks caused dark-mode contrast failures (e.g. translucent `bg-primary-50/70` menus and light red danger buttons).
- **Rollback**: Gates/scripts are tooling-only and can be adjusted without runtime impact; the token and localization fixes are additive CSS/key changes. WCAG/dark-mode fixes are retained as accessibility repairs.

## D-37: Richemont-Inspired Visual Identity, Token Palette and Layout Refinement
- **Status**: Confirmed
- **Date**: 2026-12-20
- **Decision**: Admin Console adopts a restrained Richemont Group-inspired visual system built from the existing brand anchors: deep navy (`#142536`/`#0F1D2B`), champagne/bronze gold (`#B29868` family), warm ivory page surfaces and stone borders, plus serif display typography for page titles/brand wordmarks and refined sans-serif body text. The application shell uses a deep-navy sidebar with champagne-gold active indicators, ivory TopBar with gold hairline and bilingual Richemont Group brand tagline, a serif `Commerce Engine` wordmark, warm-state cards/inputs/tables, and a redesigned Login experience with monogram, gold eyebrow and warm ivory background. Contrast is preserved in both light and dark themes with dedicated fixed-on-navy (`sidebar-ink`/`sidebar-gold`) tokens rather than theme-adaptive gold shades on navy surfaces; `--status-error-solid` remains separate from foreground error color. Synthetic workspace/connector descriptions and capability feature names are localized instead of exposing English seed copy in the Chinese UI; high-density tables fix wrapping/clipping via no-wrap cells, combined lower-priority columns and a sticky action column; button loading states suppress duplicate child icons.
- **Rationale**: The prior neutral cool-gray palette and generic card styling worked functionally but lacked the mature, luxury-enterprise character expected for a Richemont Group platform; several tables also squeezed identifiers and action labels vertically. Browser inspection of key routes identified and corrected those proportion issues while keeping existing semantic tokens and accessibility gates intact.
- **Rollback**: All changes are frontend token/component/layout/i18n adjustments and can be reverted via git; semantic token names remain compatible with the previous values if only part of the palette needs reverting.
