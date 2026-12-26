# Version S Overall Plan Alignment & Gap Audit v1.0

- **Date**: 2026-12-19
- **Reference plan (main)**: `origin/main` @ `819859ff80ba5404314167a4277fd35906a1fa23`
  - `docs/development/README.md`, `VERSION-S.md`, `EXECUTION.md`, `UX.md`, `p0-tasks.json`, `version-s/{CORE,PLATFORM,GOVERNANCE,FRONTEND}.md`
- **Local work branch**: `frontend/fe01b-approval-chain` @ `76ca01e3` (merge-base with main `305558c7`; 289 modified/untracked files, uncommitted)
- **Overall conclusion**: The local implementation covers many core S0 slices, but **Version S is not complete and cannot yet be claimed as P0-32 / S-AC01～12 passed**. Significant S0 gaps remain, and the branch is not yet aligned with latest main.

## 1. Immediate alignment blockers

1. **Not based on latest main**
   - Local branch is behind `origin/main` by commits including PR #14/#18/#21 and the new Version S plan/ledger docs (`README.md`, `VERSION-S.md`, `EXECUTION.md`, `UX.md`, `p0-tasks.json`, updated role plans).
   - Main adds 29 files and modifies 69 files relative to local HEAD; **30 files overlap with local uncommitted modifications** (Starlark/Istio authz YAML, `generate-authz-policies.py`, `App.tsx`, `package.json`, approval-chain spec, colors test, etc.).
   - Must preserve uncommitted work, rebase/sync onto `origin/main`, resolve overlapping authz/CI/plan files, and rerun checks before any PR/acceptance.
2. **Missing main CI/ledger gates locally**
   - Main-only gates not present in worktree: `scripts/check_events.py`, `scripts/check_task_ledgers.py`, `scripts/tests/test_events.py`, `scripts/tests/test_task_ledgers.py`, `.github/workflows/task-ledgers.yml`, regenerated Istio policy set, `contracts/mesh-operations.yaml`.
   - Current local `make harness-check` does not execute those main gates; Trivy/gitleaks are still skipped locally (must be explicit risk, not pass).
3. **Work is uncommitted on a feature branch**
   - Main plan requires branches from `origin/main`, PRs to main, per-item base/HEAD evidence and independent review. No PR/issue evidence or fixed final SHA exists yet.

## 2. Work-package status against VERSION-S (VS-01～VS-24)

Legend: **Done-local** = implemented and locally exercised but not merged main/formal evidence; **Partial** = subset works, full AC/evidence missing; **Missing** = not implemented; **Deferred/M** = out of S0.

| VS | Status | Remaining work / gap |
|---|---|---|
| VS-01 工程收口 | Partial | Main CI/event-schema/task-ledger/authz checks not synced; real MySQL empty/upgrade/restart migration evidence missing; root clean CI/coverage gates not run on main; scanners skipped. |
| VS-02 旧入口与写入归属 | Partial | Admin BFF still exposes local write endpoints (`POST /api/v1/orders`, `/orders/{id}/confirm\|cancel\|pay`, `/payments`, refund/callback, inventory reserve/release/confirm) writing its own DB; legacy order/cart/payment HTTP/gRPC consumers not converged to one authority. |
| VS-03 范围隔离 | Partial | Runtime `TransactionScope`/`OwnershipEnforcementFilter` exists locally; full isolation across legacy services/admin-bff caches/exports/search/async and real MySQL/Redis/ES negative tests not proven. |
| VS-04 幂等/Outbox/Inbox/搜索恢复 | Partial | Outbox lease/relay and Inbox processor/search projection code exist (`OutboxReliabilityTest`, `InboxProcessorTest`, `InboxAtomicityMySqlTest`, `OrderSearchReplay*`), but real MySQL/RabbitMQ/ES outage/search-recovery AC1–3 evidence not run; idempotency only proven on new quote/order/payment-intent slices, not all HTTP/gRPC/legacy commands, 100-concurrency or crash replay. |
| VS-05 合成数据 | Partial | `synthetic-seed.py` covers workspaces/capabilities/config/policies/pricebook/connectors/OMS A-B with idempotency/reset/prod guard, but missing required stores per brand, registered/VIC identities, selling entities, merchants, ownership facts, full OMS/PSP controlled synthetic setup; legacy admin-bff `DataSeeder` remains separate/not authoritative. |
| VS-06 购物篮/选行/部分结账 | **Missing** | `CartService.splitCheckout` is still the old weak implementation (no tenant/customer/store ownership validation, no idempotency/version locking/atomic rollback safeguards/full checkout line references). No MySQL concurrency/rollback tests; S-AC07 not met. |
| VS-07 报价/唯一订单 | Partial | Local quote/order path supports tamper rejection/idempotent replay/quote consume/expiry/readback; missing basket/checkout-line/customer/store/selling-entity linkage, REVIEW/RPC-failure persistence, full DRAFT→PAID/CANCELLED state machine, cross HTTP/gRPC replay/concurrency, legacy write convergence, OpenAPI/Proto contract updates. |
| VS-08 最小销售界面 | Partial | `/commerce` real quote→order→payment→continuity→trace flow works locally; missing registered customer/store selection, basket + selected lines/partial checkout, real Basket/Checkout IDs, input retention across refresh, and repo-integrated real-backend Playwright/screenshot evidence. |
| VS-09 配置治理 | Partial | Basic scoped `config_items` resolve/lock/override API + read-only UI; missing explicit market/customerType/sellingEntity resolution, external master-data read-only enforcement, full disable/override reason model; legacy `ConfigurationController` (`/api/v1/configuration/entries`) bypass still active. |
| VS-10 审批/发布/回滚 | Partial | Signed manifest, validate/prepare/activate/revoke/verify/rollback and HTTP/UI self-approval rejection exist; `PolicyReleaseService.approve` currently allows `DRAFT` without validation, lacks baseline-version binding, entity has no optimistic/pessimistic lock for concurrent approval/activation; legacy `ApprovalAdminGrpcService` can still approve its own approval records bypassing policy release governance. |
| VS-11 政策决策引擎 | Partial | Deterministic `evaluate`/`compare` works for basic payment/discount policy; missing amount-interval rules, customerType/market/sellingEntity/merchant constraints/direct-vs-assisted sale eligibility; **not invoked by payment intent/quote/order/continuity runtime enforcement**; runtime does not verify signed snapshot/expiry/revocation/offline fail-closed. |
| VS-12 政策 UI | Partial | Structured basic editor, draft creation, compare/three-channel view, lifecycle badges, confirm dialogs, rollback UI; missing scope/inheritance/lock-reason display, baseline-version diff, full approval-chain/history details and delegation UI; advanced policy editing/complex simulation may remain deferred. |
| VS-13 双 OMS 标准查询/映射 | **Missing/mostly missing** | New integration runtime stores connector governance/bindings and returns simulated availability; it does not call `BaisonOmsAdapter`/`Baozun` adapters, build standard typed OMS results/mappings, preserve ownership/node/version/validity, or isolate real slow/broken connections. |
| VS-14 Integration UI | Partial | Real connector landscape/OMS switch/availability typed timeout/simulated label/detail drawer work against integration runtime; source is seeded governance data, not live OMS adapter health/operations; real OMS wiring still missing. |
| VS-15 故障分类/模拟边界 | Partial | Typed statuses (`AVAILABLE/OUT_OF_STOCK/TIMEOUT/UNAVAILABLE/AUTH_ERROR/CONFIG_ERROR/UNKNOWN`) and default-off simulator guard exist on new inventory API; adapter framework/OMS gateway typed result, per-connector timeout/retry/isolation and production rejection across all adapters are incomplete. |
| VS-16 支付/受控 PSP | Partial | Payment intents/attempts, quote verification, merchant route, simulator success/declined/unknown/timeout/query, UNKNOWN do-not-retry, single-payment convergence, settlement outbox, callback HMAC/RSA verification exist; missing PDP policy gating, order-only intent amount verification against order, Vault merchant/key rotation, real PSP sandbox callbacks, and M-phase refunds stay disabled. |
| VS-17 连续性决策 | Partial | Branch decisions/no inventory promise/pending request enforcement exist; continuity service does not consume a published policy snapshot/release/limits (amount/quantity/time), and Sales UI triggers manual failure type rather than consuming actual typed OMS/PSP facts; no policy-version facts on continuity trace. |
| VS-18 待确认申请 | Partial | Durable idempotent pending request API/UI/list/recover implemented; missing basket/quote/order input retention across refresh and real Basket original-reference linkage; full AC remains blocked by M-phase P0-26. |
| VS-19 追踪/脱敏 | Partial | Trace events/API/UI original-reference query/outcome/allowed actions/payment+continuity events/group denial exist; missing policy hit-rule/decision facts, connector call/external result events, outbox/inbox correlation completeness, backend PII field redaction/field permissions, and search outage recovery linkage. |
| VS-20 导航/会话/视觉 | Partial | Two-space navigation, token palette, topbar/sidebar cleanup, server workspace switch, abort/generation/cache clear, 401-only logout, i18n parity, responsive smoke done; UX still requires default-English default check, full WCAG 2.2 AA audit/contrast/keyboard proof, stored per-page ZH/EN + 1440/1366/1280/1024 screenshot evidence; legacy pages remain old-styled. |
| VS-21 Group/Maison 总览/能力 | Partial | Group governance overview avoids commercial KPIs; Maison overview uses real APIs; capability matrix/brand list present; missing single configuration edit entry/jump and full capability/channel enablement editing flow. |
| VS-22 三渠道矩阵/政策详情 | Partial | Matrix statuses/reasons and effective config with scope/lock/source/version shown; missing config edit/override UI and explicit all six states coverage proof per brand/channel; lock reason editing/jump not complete. |
| VS-23 浏览器/视图/双语证据 | Partial | TypeScript, Vitest (23), build/build:prod, i18n parity (1928), Playwright `chromium` 46 + `chromium-components` 19, real-backend UI smoke script passed locally; real-CE browser E2E is a standalone script rather than repo Playwright spec with DB facts; screenshots/evidence artifacts, `npm ci`/Node 20 lockfile check and `--fail-on-flaky-tests` gate not recorded; legacy tests use mocks. |
| VS-24 三轮 S-AC01～12 | **Missing** | No final main SHA integration; only single local H2/mock smoke; no three consecutive runs, per-round SHA/initialization/assertions/test counts/redacted evidence/issue updates. |

## 3. S-AC status

| S-AC | Local status | Missing / note |
|---|---|---|
| S-AC01 两 Maison 隔离/切换/迟到响应 | Partial | Local workspace switch/token/cache abort + group 403 work; no two-Maison same-number data/cache/export/async real MySQL proof, no formal E2E evidence. |
| S-AC02 Group 能力授权 | Partial | Group capability/config/403 endpoints work; no real Group→Maison capability assignment mutation flow/rejection at every channel/boutique boundary. |
| S-AC03 三渠道差异/受限操作 | Partial | PDP/channel compare + UI matrix show channels/restricted; policy not enforced in payment/quote runtime; full negative cases/real API proof missing. |
| S-AC04 支付政策草稿隔离 | Partial | Draft vs active isolation tested locally; runtime snapshot verification/offline behavior missing. |
| S-AC05 比较无副作用/自批拒绝 | Partial | Local HTTP/UI self-approval denied and compare read-only; gRPC bypass and concurrent approval uniqueness missing. |
| S-AC06 准备/激活/旧交易/回滚 | Partial | Local lifecycle/signature/rollback works; runtime pin/verification of old transactions under rollback and offline snapshot not fully proven. |
| S-AC07 部分结账/余量 | **Missing** | Cart split-checkout not implemented to plan. |
| S-AC08 篡改/过期/重复下单 | Partial | Tamper/idempotent replay/readback local; expiry/REVIEW/RPC/100-concurrency/cross-protocol/legacy entry evidence missing. |
| S-AC09 PSP 全场景 | Partial | Simulator success/declined/unknown/query + callback verifier tests; real callback/duplicate/late/invalid scenarios on target boundary and policy eligibility missing. |
| S-AC10 双 OMS 授权切换 | Partial/Missing | Connector binding switch/simulated availability works; actual OMS A/B calls, mapping, ownership/node isolation, source/version real results missing. |
| S-AC11 故障分支/恢复 | Partial | Continuity branches/pending/recovery local; not policy-driven, no real OMS/PSP fact linkage/policy version/limits, no input retention across refresh. |
| S-AC12 原引用追溯/脱敏 | Partial | Order/quote/payment/continuity trace + group 403 works; policy rule/release facts, connector external results, backend field redaction/role permissions and search-recovery evidence missing. |

## 4. P0 mapping (remaining work)

- **P0-01/02/03 (W1)**: main CI/ledger/event/authz checks not synced; real MySQL migration/upgrade/restart evidence missing; clean CI/verify coverage gates pending (startup role tests pass locally).
- **P0-04/05/06/07 (W2)**: scope model/selling entity/merchant/ownership seed/snapshots partial; gRPC/legacy identity not verified; legacy+cache/export/async isolation not proven; cross-protocol 100 concurrency/crash replay and legacy idempotency not complete.
- **P0-08/09/10 (W2)**: typed connector result at adapter/OMS boundary and slow isolation missing; Outbox/Inbox execution exists but real RabbitMQ NACK/crash/dual relay/Inbox AC1–3/search recovery evidence not run.
- **P0-11/12 (W3)**: cart partial checkout missing; quote/order lacks basket/customer/store/selling-entity linkage, REVIEW/RPC persistence, contracts/cross-protocol/legacy convergence.
- **P0-13/19/20 (W3–W5 S slices)**: Admin BFF double-write remains; worker/compensation S slice needs end-to-end proof (full M parts deferred).
- **P0-14/15/16/17/18 (W3–W4)**: config dimensions/external master read-only/legacy bypass/UI single edit entry; approval baseline version/concurrency/gRPC; runtime signed snapshot/expiry/revocation/offline fail-closed; policy enforcement in quote/payment/continuity/connector.
- **P0-21/22 (W4)**: payment policy eligibility + order intent verification + Vault merchant key routing; real callback/target sandbox evidence.
- **P0-24/25 (W4)**: real OMS A/B standard query/mapping/ownership/node isolation/inventory sellable projection (Redis/cache source/age/version/expiry/no-exclusive-promise) missing; continuity decisions not policy-snapshot/limits driven.
- **P0-28/30/31 (W5–W6 S slices)**: input retention/pending recovery refresh; business metrics/alerts for outbox/inbox/callback failures/quota/snapshot expiry/connector errors/payment UNKNOWN; real Helm/MySQL least privilege/Istio/NetworkPolicy/deployment verification.
- **P0-32**: overall acceptance not met; S-AC01～12 not run three times on final main SHA.

## 5. Already-excluded scope (do not count as S0 unfinished)

- **M-phase (deferred)**: P0-23 refund balance/non-realtime closure, P0-26 risk/capacity/fallback limits, P0-27 automated query/recovery, P0-29 formal exception handling; full P0-13/19/20/31 M portions. Current code keeps refund/limits/recovery automation disabled and reports deferral reasons.
- **Five approved deferred categories** (only not-yet-implemented parts): Developer Portal non-core extensions, non-core list-page refresh, batch ops/copy config, advanced policy editing/complex simulation scenarios, extra Adapter/external system extensions. Existing legacy pages/features must be preserved and regression-tested.
- **Outside local CE scope / target environment**: real OMS/SAP/CRM/PSP/HQ integrations, real keycloak/Vault/SIEM/Kong/WAF/TLS, customer credentials/real customer data, production capacity/DR/observability infrastructure, three-round formal customer acceptance.

## 6. Recommended next order

1. **Sync & protect working tree**: commit/save local work, rebase/merge `origin/main` (`819859ff`), resolve overlapping authz/CI/frontend files, restore main-only plan docs and CI/ledger/event checks, run clean build + main gates.
2. **Close S0 missing transactional core**: P0-11 cart split-checkout + P0-12 basket→quote→order integration, P0-13 Admin BFF write-path convergence, complete synthetic seed (stores/customers/selling entity/merchant/ownership).
3. **Close governance/runtime safety**: P0-14 config dimensions/legacy bypass/UI edit entry; P0-15/16 approval baseline/concurrency/gRPC; P0-17 signed runtime snapshot/offline fail-closed; wire PDP into payment/quote/continuity/connector.
4. **Close integration/payment/continuity/trace S slices**: P0-24 real dual-OMS adapter/mapping/inventory projection; P0-21/22 policy-gated payment + merchant/Vault; policy-driven continuity + pending input recovery; trace policy/connector facts + backend redaction; metrics/alerts.
5. **Evidence on real infrastructure**: real MySQL migrations/upgrade/restart, RabbitMQ/Elasticsearch outage/search recovery, real browser CE Playwright/screenshots ZH/EN at 1440/1366/1280/1024, three consecutive S-AC01～12 rounds on fixed main SHA; update issues/#5.

## 7. Implementation Update (2026-12-19, post-main-alignment remediation batch)

This section records code/verification progress after the initial audit; target-environment gaps remain as listed below.

- **VS-06 / P0-11**: Implemented cart ownership scope resolution (headers/gRPC metadata), DB-scoped listing, split checkout with pessimistic master lock, optional line version check, missing/negative/mismatched price rejection, bidirectional master↔checkout line references + `cart_line_links`, atomic rollback, VAS/price breakdown preservation, idempotent split/checkout aspect, explicit rejection of unknown/unimplemented actions. Added `CartServiceTest` and H2 `CartIntegrationTest` (concurrency, rollback, ownership isolation). Commerce unified schema migrations V34; standalone cart migrations de-duplicated/reconciled.
- **VS-07 / P0-12**: Quote binds to checkout/master cart and selected lines; snapshot includes price source/version, rounding, breakdown, cart/checkout refs and verified signed policy snapshot; quote integrity checks; order acceptance locks quote, verifies pinned policy/snapshot, persists risk decisions (`PASS/REVIEW/REJECT/RPC_ERROR` fail-closed; simulator flag default off), cart/checkout links, order line composition; non-PASS never emits success event. Added `TrustedQuoteOrderFlowTest` and unit coverage.
- **VS-08**: Sales Workspace now creates real baskets from synthetic reference identities/stores, adds/updates/removes lines, performs multi-line partial checkout with per-line checkout quantities, shows real Basket/Checkout/Quote/Order IDs and line links, binds quote/order to basket refs, persists selection/lines/IDs across refresh, and shows risk pending/rejected states; real-browser smoke covers basket→partial split→quote→order→reload retention→payment→continuity→trace.
- **VS-05**: Added authoritative synthetic reference catalog (`synthetic-v1.1`) + expanded verifier and cleanup/reset documentation. Local H2 stack disables legacy Admin BFF seeder.
- **P0-13**: Admin BFF routes order commands through Commerce Runtime, propagates verified token/scope headers, returns 503 without local writes when Commerce is down, retires direct order/payment/callback bypass endpoints, removes synthetic risk-review fallback, and adds `AdminControllerTransactionOwnershipTest`. OMS-assigned cancellation fails closed instead of faking OMS success. Admin BFF DB permission isolation remains a target-MySQL item.
- **VS-09～12 / P0-14～18**: Typed config definitions/Group hard constraints/external read-only/detailed resolution statuses + backend enforcement + legacy REST/gRPC write retirement (`ConfigDefinitionRegistry`, tests). Policy approval requires validation, content/baseline binding, independent actor, single PREPARED scope under locks, readiness/component manifest, Group-constraint validation, rollback revalidation; PDP fails closed without active release. Frontend Workspace displays resolution status/external read-only/definition owner.
- **VS-13～16 / P0-21/22/24**: Dual OMS provider response mapping (`BAISON_V1`/`BAOZUN_V1`), sellable projection keyed by ownership/node/channel with source/version/time/expiry, only available projections cached, explicit rejection/missing fields/timeouts fail closed; contract updated. Payment intents verify order binding/status/risk/quote/cart/amount/currency and enforce verified signed policy eligibility, pin policy release/hash/expiry/source; offline verified snapshot cache. Vault/real PSP/real OMS endpoints remain target-environment work.
- **VS-17～19 / P0-25/28/30**: Continuity consumes verified signed policy snapshot rules/limits, deterministic decision hash, prevents reject/auth/config becoming pending, adds policy facts to trace; Sales UI preserves inputs/progress across refresh and blocks payment intent for pending/rejected orders; trace backend redacts secrets/PII/card data and surfaces policy facts. Metrics/alerts full proof remains pending.
- **VS-20～23**: Frontend tsc, Vitest 23, build/build:prod, i18n parity, Playwright `chromium` (39 mocked E2E passed; component route 7 failures on production preview are expected because test route is DEV-only; on DEV server `chromium-components` 19 passed), real H2 UI smoke passed including reload retention. Default-English/screenshot/WCAG artifact evidence still incomplete.
- **Verification commands**: Backend module tests passed for configuration-service, cart-service, commerce-runtime, integration-runtime, admin-bff-service; payment-service 48 tests passed with Docker-based `PaymentIntegrationTest` excluded (no Docker locally). Root clean compile/harness output recorded separately. Formal three-round S-AC01～12 on fixed main SHA with real infrastructure is still **not done**.

### 7.1 Additional hardenings (same batch)
- `admin-domain-service` approval gRPC now requires verified approver/reviewer identity, rejects self-approval/rejection and terminal-state changes, rejects creating approvals already APPROVED/REJECTED, and blocks direct update to terminal statuses. Full approval-chain delegation UI remains partial.
- Added `deploy/db-migrations/init/01-runtime-least-privilege.sql` defining dedicated runtime DB users scoped to own schema (`commerce_api`, `payment_api`, `integration_api`, `management_api`, `admin_bff_api`); switching deployed datasource credentials/rotating bootstrap passwords and proving `GRANT` denial against real MySQL remains a target-environment gate.
