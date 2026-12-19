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
