# Commerce Engine execution checkpoint

## 2026-12-15 · CE-Core · VS-02 / P0-06 sync and reconciliation

- codex/vs02-admin-consumers 3fd6803f → daf57079775787e874228fb9999e975ad8af934a
  verified on origin. [Governance review requested](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7721509221).
  #6 draft 30d4eb71 and earlier deltas still require independent review.
  No integration, activation or P0 status change.
- Scope by exact order number, vendor and verified channel before sync paging,
  aggregates and reconciliation. Only visible orders can be queued or retried.
  Manual creation requires an existing order and PENDING, no supplied outcome.
  Console trigger already checks order number. Verify any external legacy
  manual clients before rollout. No vendor entitlement or tenant inferred.
- JDK17 offline .cache/vs02-sync-{red,green,manual,verify,scan}.log. Red 7/7
  failed. Green 7 passed but Surefire forced shutdown during Hibernate drop
  after container stop. Close test context before teardown. Expanded 9 cases
  exposed manual SUCCESS forgery. Fixed. Maven -pl services/admin-bff-service
  -am clean verify 98+3+31+14+72 = 218 passed, no errors/failures/skips,
  no Admin dump, normal pool shutdown. Admin JaCoCo 2259/5804 lines.
  Direct controller + real MySQL 8 JPA tests, synthetic schema. No live OMS,
  HTTP access matrix, migrations for this schema, UI or Mongo acceptance.
  Redacted scan exit 1 unchanged 92 history findings.
- Base 5357db6a harness 49448094876 passed. CI 49448094887 failed four
  lint/scan jobs and Maven 152214480192 (Order 36, one failure at
  shouldEnforceIdempotency:103, .cache/vs02-sync-remote-final.log).
  On 44a9cb21 verified OrderIntegrationTest installs scopeFixture and
  factsFixture. No concrete main-source SellingScopeAssignments,
  CheckoutCustomerAssignment or OutboxCreationFactsProvider binding found
  in that candidate. Recheck the composition before enabling Commerce.
- Next check #5/#6 and W1 owner prerequisites. Trace legacy Admin call-log
  payloads and aggregate access before releasing the adapter. No real tenant
  proof from channel filters. Keep W1 open, 06 before 07, High reminder
  before 07/12 core implementation.

## 2026-12-15 · CE-Core · VS-02 / W1 order replay and adapter scope

- codex/vs02-admin-consumers b1b0570e → 3fd6803fdc96ae1082d96083ae4c2ced34a49326
  verified on origin. [Requested separate Governance review](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7721306288).
  #6 remains draft 30d4eb71 without review. No integration, feature activation
  or P0 ledger change. Keep prior review boundaries.
- Legacy Admin handoff and cancel require an exact original order number and
  a matching verified channel before adapter lookup. Failed HTTP cancellation
  leaves sync state intact. Controller tests with mocks and local HTTP only.
  No external OMS, tenant binding or final business confirmation proven.
  Existing 2xx policy and endpoint grants unchanged. Integrator has
  ic:adapter:config, not ic:adp:edit. Do not infer a grant from this mismatch.
- JDK17 offline .cache/vs02-adapter-{red,green,verify,scan}.log. 5/6 failed
  before fix, 6/6 passed after. Added successful handoff then failed cancel.
  Maven -pl services/admin-bff-service -am clean verify passed 98+3+31+14+63
  = 209 with zero failures/errors/skips, 7 adapter cases. Admin JaCoCo
  2164/5792. Scan exit 1 with same 92 historical findings.
- codex/p0-06-legacy-order-read 44a9cb2152ecfdbee698c303621de48b2b4705b5
  .cache/vs02-w1-original.YajPi5/{commerce,maven}.log. Recompiled previous
  temporary test fixture using local E2E classpath. Full OrderApplication,
  explicit cutover to signed synthetic Commerce, MySQL/Flyway validate,
  RabbitMQ and Elasticsearch. OrderIntegrationTest#shouldEnforceIdempotency
  1/1 passed including HTTP and gRPC original-number reads. Fixture exit 0,
  one order, receipt and Outbox row each. Temporary bearer removed.
- dbbd04ed harness 49446880078 passed. CI 49446880032 failed four scan/lint
  jobs and Maven 152210253698. Wrapper download recovered. Default Order
  36 tests, one failure at shouldEnforceIdempotency:103. See local
  .cache/vs02-adapter-remote-maven-final.log. Default OrderController accepts
  the key but calls the overload without it. Do not introduce a second
  unscoped writer or enable checkout without trusted assignments.
- Next verify #5/#6, follow W1 owner cutover prerequisites and scoped sync
  record reads/writes, retries, reconciliation and logs. No implicit mapping
  of channel to tenant. Keep 06 before 07 and High reminder before 07/12 core.

## 2026-12-15 · CE-Core · VS-02 / P0-06 Admin operation lock

- codex/vs02-admin-consumers e5e399ff → b1b0570ea17cd2df4585138ca75d0caa51f9282f
  confirmed on origin. [Governance review requested](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7721127426).
  #6 draft 30d4eb71 and intervening changes still require separate review.
  No integration, checkout activation or P0 status change.
- Verified context required for detected resources. SET NX with TTL gates
  execution. Per-request token compare/delete prevents stale unlock. Hide
  locked write actions even for the same operator. Real Redis 7 + AOP proxy
  4/5 failed before, 5/5 passed after, including overlap, replacement and retry.
  JDK17 offline Maven -pl services/admin-bff-service -am clean verify passed
  98+3+31+14+56 = 202, zero failures/errors/skips. Admin JaCoCo 2016/5792.
  Local .cache/vs02-lock-{red,green,verify}.log and vs02-admin-lock-scan.log.
  Scan exit 1, unchanged 92 historical records. No Mongo acceptance.
- AuthController.verify and VerifiedAdminIdentityClient convey store, channel
  and brand, no trusted tenant. Existing lock key unchanged. No fencing after
  expiry, batch guarantee or proof of correct resource selection by the old
  method/argument heuristic (adapter handoffOrder/cancelOrder take vendor first).
- #1/#2 handoffs posted. #3/#4 unchanged 4d25539d/d4a47914. Base bb5f5414
  harness 49436809160 passed. CI 49436809182 failed four lint/scan jobs and
  Maven 152175854111 before tests (wrapper download, vs02-lock-remote-maven.log).
  [Platform notified](https://github.com/JUNSI/commerce_engine/issues/1#issuecomment-7721065909).
  Default OrderIntegrationTest.shouldEnforceIdempotency still open.
- Next check #5/#6 and trace legacy adapter order consumers against trusted
  Commerce order identity and default-mode regression. Keep disabled pending
  verified bindings and independent review. W1 open, 06 before 07, remind
  before High for 07/12 core implementation.

## 2026-12-15 · CE-Core · VS-02 / P0-06 Admin Saga and job isolation

- codex/vs02-admin-consumers at /Users/juli/.codex/worktrees/vs02-admin-scope/commerce_engine
  3dd31034 → e43e6f20f247d9821dd8275bb0e23828614cf0fd
  → e5e399ff44f8de77c04cdd1efc46f2b190a14968 verified on origin.
  [Two reviews requested](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7719714866).
  #6 draft at 30d4eb71 still requires separate review. No integration or AC changes.
- Legacy Admin Saga reads, traces and transitions check linked order channel.
  Reviewer is verified, approval and payment result must be explicit.
  Replacement retains channel and required line data. Job list/upload/delete
  check exact creator. No cross-operator grant assumed. Legacy export returns
  503 until a scoped generator and download exist. It formerly reported
  caller-supplied row counts as completed without generating a file.
- JDK17 offline Maven -pl services/admin-bff-service -am clean verify on
  e5e399ff passed. 98+3+31+14+51 = 197, no errors, failures or skips.
  Admin JaCoCo 2007/5820 lines (34.48%) passes unchanged 30% gate only on
  this composition. H2, synthetic callers, Testcontainers Redis 7 for lock
  path, real MySQL/RabbitMQ in dependencies. Mongo unavailable. No proof of
  tenant ownership, live payment, stock authority, production export or UI.
- Local .cache/vs02-saga-scope-{red,green,decisions,final,redis}.log:
  8/9 failed then 9 passed. Additional cases found missing approval default,
  missing replacement line name and absent Redis. 46 passed with Redis.
  vs02-admin-job-{red,green}.log 4/5 failed then 5 passed.
  vs02-admin-saga-job-{verify,scan}.log scan exit 1 same 92 history records.
  Base CI 49434959004 failed four scan/lint jobs and Maven 152169452805,
  OrderIntegrationTest.shouldEnforceIdempotency. Harness 49434958906 passed.
- Next check #5/#6, review OperationLockAspect ignoring failed acquisition
  and unconditional unlock. Verify token ownership and race handling without
  claiming tenant-scoped keys from legacy identities. Keep 06 before 07,
  High reminder before core 07/12, W1 open and checkout disabled.

## 2026-12-15 · CE-Core · VS-02 / P0-06 legacy Admin order actions

- codex/vs02-admin-consumers at /Users/juli/.codex/worktrees/vs02-admin-scope/commerce_engine
  09ff275a → 3dd310349edbe00b5357faef495faed8efd63012 verified on origin.
  [Review requested](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7719457432).
  #6 still draft 30d4eb71, unreviewed. No integration or P0 advancement.
- AdminController checks existing channel scope before detail, confirm,
  cancel, pay, risk and create. Batch confirm/cancel require oc:order:bulk,
  preflight every row before writes in a transaction. Shared AuditAspect
  wraps controller transactions and uses verified operator, never X-Admin-User.
  Review role impact and audit ordering on other controllers before integration.
- JDK17 offline Maven, logs .cache/vs02-admin-order-*.log. Red 9/10 failed.
  Green assumed empty history despite seeder, green2 exposed separate request
  and status audits plus rollback of denial audit. Audit run 34/34 passed,
  including MockMvc, H2 and mocked verifier. Mongo unavailable. Clean verify
  -pl services/admin-bff-service -am ran 98+3+31+14+34 = 180 without failures,
  errors or skips. Failed JaCoCo 1524/5811 lines (26%, 220 short at current
  denominator). Scan unchanged 92 history records. No exclusions or gate changes.
- CI 49319169870 on ffc70da5 failed four scan/lint jobs and Maven 151757459377
  (Order 36 run, shouldEnforceIdempotency failed), harness 49319169888 passed.
  Keep W1 open. No tenant proof or Commerce command handoff on this legacy table.
  Next trace Admin SagaService direct order access from public routes, check
  export job scope and review #5/#6. Keep P0-06 before 07 and High reminders.

## 2026-12-14 · CE-Core · VS-02 / W1 Saga order consumers

- codex/p0-06-legacy-order-read 5a288254 → 95839ecd7adab1a846612efcd9d83c2d503b0231
  → 44a9cb2152ecfdbee698c303621de48b2b4705b5 remote verified.
  [Separate reviews requested](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7703729027).
  No integration, activation, P0 advancement or change to P0-19 dependencies.
- First delta: real loopback gRPC, mocked storage. Four unscoped confirm/cancel
  actions denied without advancing. Legacy cancelOrder compensation denied
  by cutover. Built-in CancelDraft had reported COMPENSATED without dispatch.
  Unsupported order compensation now fails, no substring cancellation.
  Simulation bypasses external compensation. Second delta: classpath name-keyed
  contract previews only, no seeding/live registration, canProceed false.
- JDK17 offline Maven -pl services/saga-orchestrator-service -am test selected
  SagaOrderCutoverTest 9, SagaDryRunTest 12, SagaCompensationTest 3 and
  SagaOrchestratorApplicationTests 1. 25/25, H2 and disposable RabbitMQ 3.12
  with saga.internal topology only from deploy/rabbitmq/definitions.json.
  Mongo unavailable, no Mongo evidence. Logs .cache/vs02-saga-cutover-*.log
  red 1/6 failed, -1 nine unknown types, -2 24 passed without live broker,
  -3 empty broker missing saga.async.steps, -4/-5 early CLI startup failed,
  -6 passed after waiting for server ready before topology import.
  Scan exit 1, unchanged 92 historical findings. CI 49315038357 failed Maven
  and four scan/lint jobs. Harness 49315038224 passed.
- Keep disabled. Existing cancelOrder still sends Saga key, no trusted
  transaction binding. Executor also synthesizes checkout inputs and may
  recurse on failed result without advancing. No new dispatch or engine
  recovery policy. Preserve these blockers for P0-19. Next verify #5/#6 and
  trace Admin action authority against 09ff275a and Commerce before integration.

## 2026-12-14 · CE-Core · VS-02 / P0-06 legacy event isolation

- codex/p0-06-legacy-order-read 6f2a629a → 5a288254922b8c6cd55416f1094a893c9b2f65e6
  remote verified. [Independent reviews requested](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7703167280).
  No integration, activation or P0 status change. #6 draft 30d4eb71.
- OrderEventConfiguration separates durable queue declarations from legacy
  listener registration. Enabled cutover does not subscribe by bare ID.
  Default dispatch and explicit false registration preserved. JDK17 Maven
  OrderEventCutoverTest 3/3 with real RabbitMQ 3.12, mock OrderService. After
  publish confirms and application context restart on the same broker, payment,
  allocation and delivery each had zero consumers and one original message,
  read only by test. ContractValidationTest 5/5 on same production changes.
- Local .cache/vs02-event-*.log: red fixture initially pulled unrelated publisher,
  red2 reproduced three registrations, green checked depth before publish
  confirmation (0 instead of 1), confirm and restart passed on fresh brokers.
  Scan exit 1, identical 92 history findings. CI 49312870710 failed, 49313878270
  Maven running at check with four failed scan/lint jobs. Harness 49313878416 passed.
- Keep off. Queue declarations run on connection. Verify provisioning before
  external sends, stop old consumers and isolate backlog before rollback.
  Broker restart, mixed deployments and scoped Inbox processing unproven.
  Next check #5/#6 and trace Saga confirmation and compensation authority
  before changing any calls. Preserve 06 before 07 and all W1 gates.

## 2026-12-14 · CE-Core · VS-02 / P0-06 AC2 legacy order actions

- codex/p0-06-legacy-order-read 514067d8 → 6f2a629ac118d5be2891a9efd4ef01687cfbdd6c
  confirmed on origin. [Review requested](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7703008648).
  Only OrderController, OrderGrpcService and two tests. Enabled checkout
  cutover now rejects 13 writes and replacement eligibility over HTTP
  (403 no-store) plus five gRPC mutations (PERMISSION_DENIED) before legacy
  service/repository access. Keep disabled. No integration or ledger change.
- JDK17 offline Maven. Before fix 15/19 failed (HTTP 200, gRPC reached lookup).
  After fix OrderControllerTest 18, OrderGrpcActionTest 1, OrderGrpcListTest 2,
  order.ContractValidationTest 5, AdminOrderReadIntegrationTest 1 and
  e2e.OrderIntegrationTest 2 passed, no skips. Actions tested via MockMvc and
  direct gRPC service mocks. Container E2E retained creation, replay and read.
  Logs .cache/vs02-actions-{red,transport,scan}.log. Scan exit 1, same 92
  historical records. CI 49312870710 Maven pending at check, four scan/lint
  jobs failed. Remote harness 49312870639 passed.
- Activation blockers in addition to trusted sources below: SagaStepExecutor
  confirm/cancelDraft and SagaCompensator cancelDraft need scoped commands
  and full compensation tests. AdminController at 09ff275a still saves
  confirm/cancel locally by ID. OrderEventListener consumes payment, allocation
  and delivery by bare ID. Next verify listener registration under cutover,
  avoiding message loss or acknowledgement without processing. Check #5/#6,
  preserve independent review and 06 before 07. W1 open.

## 2026-12-14 · CE-Core · VS-02 / P0-06 AC2 tenant recovery

- [Platform](https://github.com/JUNSI/commerce_engine/issues/1#issuecomment-7702096010)
  and [Governance](https://github.com/JUNSI/commerce_engine/issues/2#issuecomment-7702097132)
  handoffs confirmed posted, no acknowledgement yet. #6 still draft at 30d4eb71.
- codex/p0-06-legacy-order-read 65e466b3 → 514067d8ad4dd6b6f6eeec05c85293117d5fc03c
  remote verified. Only e2e.OrderIntegrationTest. [Incremental review requested](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7702859669).
  Neither increment integrated. No ledger or activation change.
- Real MySQL 8/RabbitMQ, JDK17 offline Maven ce-e2e OrderIntegrationTest
  2/2 passed, zero skips (.cache/vs02-activation-2.log). First run hit mixed
  MySQL collations in a new assertion (-1.log), now verifies each record by
  bound values. Tenant B with A's key gets 403 before facts on assignment
  withdrawal and 403 after draft on incorrect event tenant. No residual
  writes, cart reusable. Restore, retry, replay, verify ownership, quote,
  receipt, event and isolated read. Original HTTP/gRPC cases retained.
  Scan exit 1, identical 92 historical records (.cache/vs02-activation-scan.log).
- Block activation: signed grants alone lack production SellingScopeAssignments
  and OutboxCreationFactsProvider implementations in this candidate. Synthetic
  fixtures only. Keep disabled pending trusted sources and independent review.
  [CI a8640ee4](https://github.com/JUNSI/commerce_engine/actions/runs/49311583507)
  Maven running at check, secret/dependency, Spectral and passive DAST failed.
  Next check legacy action boundaries, #5 reviews and #6. Preserve 06 before
  07 and High reminder before 07/12 core work. W1 open.

## 2026-12-14 · CE-Core · VS-02 / P0-06 AC2 legacy collections

- [Core scope](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7702513565).
  ce-p0-06-legacy-order-read / codex/p0-06-legacy-order-read advanced only
  c7554361508a67803a7fb24e6f5802f99b9ca164 → 65e466b32642717f947437ec9ae1bb7d12564332.
  Verified remote task HEAD, dev-juli-checkout unchanged. No integration.
  Console DC list and OC detail call admin orderApi with X-Channel ADMIN.
  Legacy GET collection and gRPC ListOrders have no trusted collection grant.
  Only when checkout cutover is enabled, deny before legacy service/repository
  access (403 no-store / PERMISSION_DENIED). No employee or customer list
  authority follows from checkout, customerId, status or claimed channel.
  Leave cutover off. External consumers and legacy actions still unresolved.
- Before change: 5 tests, 2 failures (HTTP 200, gRPC entered old query path).
  After: JDK17 offline Maven -Pce-e2e -pl e2e-tests -am test selected
  OrderControllerTest 3, OrderGrpcListTest 2, order.ContractValidationTest 5,
  e2e.OrderIntegrationTest 2, AdminOrderReadIntegrationTest 1. All 13 passed,
  zero skips. Original disabled-mode paging, signed create/detail and list
  refusal, tenant isolation and separate Management staff path. Logs
  .cache/vs02-list-{red,transport}.log. Scan exit 1, identical 92 history
  records only (.cache/vs02-list-65e466b3-scan.log).
- [CI on 9428df20](https://github.com/JUNSI/commerce_engine/actions/runs/49309154105)
  failed Maven (151721850881, Order 36 run, shouldEnforceIdempotency failed),
  dependency/secret scans, Spectral and passive DAST. Drift, buf, Docker skipped.
  W1 still open. No P0 state change.

- Full legacy OrderApplication on 65e466b3: initial isolated fixture lacked
  the test profile, rejected HTTP loopback and made no writes (1 startup
  error, .cache/vs02-list-original.YJQtVw). Rerun with the original fixture
  (.cache/vs02-list-original.siUKRF, commerce.log and maven.log), explicit
  spring.profiles.active=test, MySQL driver, Flyway enabled, ddl-auto=validate,
  loopback gRPC port and temporary synthetic bearer file. Real MySQL 8 applied
  V1–3, RabbitMQ and Elasticsearch ran. OrderIntegrationTest#shouldEnforceIdempotency
  1/1 passed with cutover enabled, HTTP and gRPC original-number reads, durable
  orders/receipts/Outbox 1/1/1. Fixture exited 0 and removed the temporary token.
  This does not resolve default-mode CI.
- [Review requested](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7702687738).
  Check #5, #6 and current remote heads on resume. Do not merge unreviewed
  ancestry. Next verify the migration and activation prerequisites for the
  Commerce owner (scope grants, selling assignment, trusted Outbox facts) and
  legacy action boundaries. Keep the High reminder before core P0-07/12 work.

## 2026-12-14 · CE-Core · VS-02 / P0-06 scoped search follow-up

- [Review request on #5](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7702468620).
  Same isolated worktree as below, now codex/vs02-admin-consumers. Rehearsal
  72c503947be29fa38725f6b0b9229fb7cea1c857 combines dev-juli 9428df20 and
  PR #6 30d4eb71 (only checkpoint differs from #6). Remote candidate
  09ff275acd657520ef2bf5e582f005dc570dfc11 adds only AdminController and
  AdminScopedReadTest changes. Both candidate heads verified. Wait for independent
  Governance review of each revision. No stacked PR while #6 is unintegrated.
- JDK17 offline Maven -pl services/admin-bff-service -am test, AdminScopedReadTest
  against original implementation: 6 run, 1 assertion failure (invisible matches
  consumed all five slots), 1 null-phone error. Fixed order/customer filtering
  before limit and optional phone handling. Reran six plus all four preceding
  Admin suites, 23/23 passed, no skips. Actual controller, mock repositories,
  synthetic caller and real scope checks only. No new tenant/database, UI or
  Mongo evidence. Logs .cache/vs02-admin-consumers-{red,final}.log. Scan exit 1,
  only the same 92 historical records (.cache/vs02-09ff275a-scan.log).
- No integration or P0 advancement. Prior coverage failure stands. Full clean
  verify due before integration. Check #5/#6 and [9428df20 CI](https://github.com/JUNSI/commerce_engine/actions/runs/49309154105)
  on resume. Maven was running, four scan/lint jobs failed. Next trace actual
  order consumers and staff read authorization against the Commerce candidate.
  Continue W1, preserve High reminder before P0-07/12 core work.

## 2026-12-14 · CE-Core · VS-02 / P0-06 AC2–3 · candidate only

- [Core #5](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7702088628)
  resumed on bb6e356cc74d21439848928bea19333396b1d3dc. Delivered and read back
  [Platform #1](https://github.com/JUNSI/commerce_engine/issues/1#issuecomment-7702096010)
  (redacted deltas and test gaps only) and [Governance #2](https://github.com/JUNSI/commerce_engine/issues/2#issuecomment-7702097132)
  (protected files and independent test scope). FE heads unchanged at 4d25539d
  and d4a47914. [Base CI](https://github.com/JUNSI/commerce_engine/actions/runs/49306611647)
  failed Maven, dependency/secret scans, Spectral and passive DAST. Drift, buf
  and Docker skipped. No W1/P0 advancement.
- Isolated codex/vs02-admin-scope at /Users/juli/.codex/worktrees/vs02-admin-scope/commerce_engine.
  e9bd5deb composed only d6b43a02 and 8b4a2b7c. All four Admin BFF suites passed
  15/15. Six filter calls in AdminController cover list, global search (twice),
  inventory, risk review and customers. This does not protect all legacy details.
  30d4eb712d4ec163f3cc05383cbb83b04665abfc reuses only the d52ca02d test change
  and adds a real MVC CRM webhook 403 with zero sync repository interactions.
  Production Admin BFF identical to 8b4a2b7c. JDK17 offline Maven -pl services/admin-bff-service
  -am test with DataPermissionServiceTest, VerifiedAdminRequestTest, UserContextTest
  and AdminBffApplicationTests passed 17/17, zero skips. H2 startup reported
  a disconnected Mongo monitor. No Mongo, real CRM or full Management acceptance.
  Core .cache/vs02-admin-{scope-e9bd5deb,webhook-and-thread}.log. Redacted scan
  exit 1, same 92 history records, zero index/candidate findings
  (.cache/vs02-admin-30d4eb71-scan.log). No exclusions.
- [Draft PR #6](https://github.com/JUNSI/commerce_engine/pull/6#issuecomment-7702320297)
  verified base bb6e356c and HEAD 30d4eb71, 5 files. Governance review requested
  by role. JDK17 offline Maven -pl services/admin-bff-service -am clean verify
  exited 1. Persistence 98, infrastructure 3, Event 31, Security 14 and Admin 17
  executed (163 total, no failures/errors/skips). JaCoCo Admin BFF 1280/5808
  lines, 22% below 30%. Log .cache/vs02-admin-30d4eb71-clean-verify.log.
  Keep draft, no integration. [Core update](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7702322396).
- Base CI job 151712866319 confirms OrderIntegrationTest.shouldEnforceIdempotency
  failed (Order 36 run, 1 failure). 93e3d2e0 still confirms through the legacy
  service. Its delta and c7554361 overlap in OrderController, OrderGrpcService,
  order.yaml and DcErrorCode. No approval to enable an unscoped second writer.
  Next: check replies and test actual filtered list/search consumers on a separate
  candidate, preserving #6 review HEAD. Keep staff lists separate from checkout
  detail. Follow TEAM.md and CORE-HANDOFF.md. W1, P0-06/07/10 remain open.

## 2026-12-14 · Four-person Version S handoff

[Team and inboxes](TEAM.md) · [Plan](VERSION-S.md) · [Execution](EXECUTION.md).
This entry supersedes earlier ownership and scheduling notes only. Core keeps the
existing Goal and sole integration/ledger responsibility. No P0 status advanced.
Base 7b9eb5867d8b43a83901c94493203323afa4a52d, shared dev-juli before handoff
b9ee5008d77452f240fd694c1305eda0cf2db4cc. W1 and CI remain open. Account mapping
pending, use role names and reply on the linked work items. Read the next entry
for the redacted VS-01 evidence. The prior two-writer limit no longer applies.

- [Core #5](https://github.com/JUNSI/commerce_engine/issues/5) resumes VS-02,
  candidate boundaries, Commerce 06 → 07 and independent 10. Share local-only
  evidence with Platform and the default-deny integration boundary with Governance.
- [Platform #1](https://github.com/JUNSI/commerce_engine/issues/1) starts Payment
  startup, then Inventory, adapters and remaining VS-01 CI checks. The legacy
  Order duplicate assertion stays with Core.
- [Governance #2](https://github.com/JUNSI/commerce_engine/issues/2) compares
  Management coverage before writing 06 gaps. Coordinate 8b4a2b7c with Core.
- [Frontend #3](https://github.com/JUNSI/commerce_engine/issues/3) and
  [#4](https://github.com/JUNSI/commerce_engine/issues/4) retain the two FE-01
  branches. FE-02 next, then add VS-08 pages within the approved FE sequence.
- Prior local results checked during handoff, no fresh business run. Candidate
  7a0ab7226a88b466c018fc2a820e51411fae532d on codex/vs03-order-same-worker,
  based on cf90930. VS-03 P0-06 AC3 order-detail HTTP increment independently
  reviewed. Same actual server thread per app A → B → anonymous (401) → A.
  Selected E2E 5/5 including original-number HTTP/gRPC and the existing logistics
  race. VS-04 P0-10 AC3 selected search/replay suites 9 + 3 passed. Zero failures,
  errors or skips in these two runs. Core logs .cache/vs03-worker-order-final.log
  and .cache/vs04-ac3-composed-search.log. These are candidate-only results.
  No activation, whole-task approval or wave acceptance. No new bypasses.

## 2026-12-13 · Version S · VS-01/02 baseline, VS-03 in progress

- Integration and remote dev-juli both b9ee5008d77452f240fd694c1305eda0cf2db4cc.
  Local `make harness-check` passed 31 tests, 32 ledger records, filename and
  whitespace checks (.cache/vs01-baseline-harness.log). [Harness](https://github.com/JUNSI/commerce_engine/actions/runs/49108184939)
  passed. [CI](https://github.com/JUNSI/commerce_engine/actions/runs/49108184943)
  failed Maven, dependencies, secrets, Spectral and passive DAST. Drift, buf and
  Docker skipped. Detection, event schema, frontend and policy generation passed.
- VS-01 / P0-02. Initial local zero lacked remote refs, so it is not acceptance.
  After fetching all seven origin heads and tags, `python3 scripts/scan_secrets.py`
  exited 1 with 92 history findings, zero index/source candidates
  (.cache/vs01-b9ee500-all-refs.log, opaque identifiers only). One historical
  commit ID prefix 53457d0b7800. All 50 blobs still present unchanged at main
  7f65d459 and feature/ce-full-plan ec3ae908, not in the five other remote
  histories. 91 lines match empty Maven resolver records in 49 metadata files.
  One script (opaque file ID prefix 0224388fd083) contains a token-shaped value.
  Owner notified to confirm privately and handle any actual exposure. No token
  used, history changed, exclusion added or credential modified. Gate stays red.
- VS-02. Git resolves the first composition as 8d62e9bb57d72a2edbfc87beef30c3f01fcc44b9
  (older long form below has a missing b). It introduces Commerce V26–31,
  Integration V5, Management V5–6, Payment V6–7 and two service Inbox V3s.
  4a87251 adds Commerce V32–33, b469a5e V34–36. No further SQL in c755436.
  The legacy BFF has an OrderServiceClient.listOrders declaration but its
  AdminController reads its own repository. No direct Java client invocation
  found for legacy ListOrders. External proto consumers remain unverified.
  Keep legacy cutover off, no authorization widening. Preserve original gates.
- VS-03 / P0-06 AC3. Coordinator working in ce-w1-order-candidate-rehearsal
  on codex/vs03-order-same-worker from cf90930d41f844eef423db8c3b4f8e6d62ecf445.
  Next prove A → B → anonymous on each actual HTTP server worker, retaining
  the separate concurrent logistics and original order-number regressions.
  No P0 status changed. VS-01 startup failures and VS-02 integration remain open.

## 2026-12-13 · Version S approved · resume VS-01–04

Keep the existing coordinator thread and Goal. [Plan and eight design layers](VERSION-S.md) · [execution and gates](EXECUTION.md) · [FE ownership](COLLEAGUE-HANDOFF.md) · [UX](../../admin-console/UX.md).
This historical entry supersedes older notes below. See the newer four-person entry for current ownership.
No application changes or P0 acceptance advancement in this planning update.
Local planning validation: make harness-check passed (31 tests, 32 task records,
canonical migration filename check and whitespace). No business regression claimed.

- Starting local codex/ce-integration and verified origin/dev-juli: f18a20d. Recheck
  HEAD and dirty paths on resume. Integrated 01–05,08,09. In progress 06,07,10.
  Pending 11–32. W1 open. Ledger unchanged. S target 2027-01-15, recalibrate after week 1.
- **VS-01 first.** At f18a20d [Harness](https://github.com/JUNSI/commerce_engine/actions/runs/48939812921)
  passed, [CI](https://github.com/JUNSI/commerce_engine/actions/runs/48939812933)
  failed. Secret scan job 150521761937 reported 92 history-only matches across
  50 file IDs and one commit ID. Index/source candidates showed none. Authenticity
  unresolved. Check redacted provenance and coverage across refs privately. No raw
  secrets in logs or docs, no blanket ignores, history rewrite or credential changes.
  Escalate real exposure for authorized action. Maven, dependency scan, Spectral and
  passive DAST failed. buf, migration drift and Docker skipped. Recheck the new SHA.
- **VS-02–04.** Reproduce relevant failures and classify active vs obsolete consumers.
  Resolve Payment/Inventory Flyway and legacy adapter startup evidence on supported
  paths. Reuse 8d62e9b → 4a87251 → b469a5e with exact delta and migration checks.
  Review c755436 and separate 93e3d2e selectively. cf90930 passed 52 selected cases,
  no activation. P0-06 needs thread reuse and protected entrypoint evidence.
  Keep staff lists separate from checkout detail. P0-07 follows 06. P0-10 AC3
  and overall acceptance remain coordinator-owned. Keep original wave gates.
- **Contributor.** Remote heads verified 4d25539 (Inbox) and d4a4791 (approval UI).
  Neither is approved or merged here. FE-01 fixes on those branches, then FE-02–06
  per handoff. Do not duplicate their edits. Continue independent code and tests.
- **Next.** Check Git, run `make harness-check` and `python3 scripts/ce_harness.py show P0-06`.
  Record VS/P0/AC, exact SHA, test counts, log path, blocker/next action. Follow the
  S plan from M1.0 through S-AC01–12. No M-only quota intake or automatic recovery.

## Historical evidence through 2026-12-12

## Workspace and authority

- Persistent integration worktree commerce_engine-harness, branch
  codex/ce-integration. Siblings ce-p0-01, ce-p0-02, ce-p0-03 for independent
  changes. Original baseline a1f5e4b. Synced project sources stay read-only.
- Local development, commits and this branch integration authorized. User supplied the new development backup branch dev-juli on 2026-11-30.
  Push only a normal fast-forward to that branch, preserving remote work.
  First push was refused for missing OAuth workflow scope. After the user
  granted it, normal fast-forward was accepted and refs/heads/dev-juli was
  verified at 523fb90 on 2026-12-01. It preserves DAST candidate d00af53
  ancestry and contains the five integrated tasks. Remote harness46662191761
  passed. Main quality CI46662191772 failed on Maven, dependency, OpenAPI
  lint and passive DAST. Frontend, event, secret and authorization checks
  passed; Docker builds skipped after Maven failure. Preserve actual gates.
  No main/master merge, deployment, live PSP/OMS/SAP or real customer data.
- Use per-command Git identity \`git -c user.name=Codex -c user.email=codex@local.invalid\`.
  Root alone writes the ledger. P0-01/02/03/04/05/08/09 integrated. W1 milestone
  regression remains open. P0-06/07/10 in progress. Integrated evidence
  b3b8b25 was verified on origin/dev-juli. P0-06 integration releases
  P0-07 for the real checkout idempotency gap.
  Hosted Development harness 46782512650 passed for b3b8b25. Full CI
  46782512741 failed Maven, dependency vulnerability, Spectral and passive
  DAST. Secret, event schema, authorization and frontend/browser checks
  passed. Docker build was skipped.

- On 2026-12-10 the user requested a code backup. GitHub refs
  dev-juli-checkout and dev-juli-order-risk point to reviewed local candidates
  1f170a305bfcc286ea3ef1ea10228437ae30695c and
  93e3d2e07fbfd0bac8364c7d295eadae988cb75f respectively. Both exact refs were
  verified after the atomic push and both candidate scans found zero secrets.
  They are separate backups. Continue task integration from codex/ce-integration
  with the original dependencies, gate outcomes and High reasoning reminder.

- The 2026-12-11 selective reuse decision is recorded in EXECUTION.md.
  Keep W1 sequencing and the original gates. At P0-10 acceptance, compare
  the four agreed Inbox scenarios against executed assertions and add only
  missing cases while retaining MySQL concurrency and Search recovery.
  Defer both management UI items to their designated work. No application
  code or ledger state changed in this checkpoint. Rechecked the saved
  37-case Order run and the live source call chain. The only recorded
  failing assertion is still OrderIntegrationTest.shouldEnforceIdempotency.
  The legacy controller reads the key and uses the unkeyed service overload.
  The quoted candidate remains opt-in with a separate trusted authority.
  Resume the existing P0-07 entry after the High reminder and with the
  original P0-06 dependency and all P0-07 gates intact.

- P0-07 real HTTP acceptance follow-up uses ce-p0-07-http-acceptance on
  codex/p0-07-http-acceptance, above reviewed quoted checkout 1f170a3. Exact
  candidate b469a5e1e9645afc73bf7affbb163c1fb2475f01 has independent review
  and a full local OrderProjectionSourceTest run (21 tests, zero failures,
  errors or skips). The opt-in Commerce HTTP entry accepted 100 simultaneous
  same-key requests as one order, one Outbox event and one durable receipt.
  All callers got the same body. The case retains changed-input conflict,
  authorization and revocation checks. A deliberately persisted unresolved
  receipt was retained on retries with no pricing or business write; a
  second tenant using the same key successfully submitted and replayed.
  That unresolved receipt is a SQL fixture; the separate real process-exit
  test verifies post-commit restart replay. Logs
  .cache/p0-07-http-acceptance.log and .cache/p0-07-http-acceptance-harness.log.
  No production behavior changed. Keep original P0-06 dependency, legacy
  ingress/cutover and the failing legacy Order duplicate-write gate open.
  Legacy HTTP drops the key, and legacy gRPC draft creation also calls the
  unkeyed overload. The configured mesh allowlist supplies service access
  at the transport layer without an application-level tenant/buyer binding.

- P0-07 legacy write cutover candidate is
  ce-p0-07-legacy-cutover/codex/p0-07-legacy-cutover, based on b469a5e.
  Exact cb7b20d26b5beb8a1e97bc58154d0eaebf64cad5 has independent review.
  Both legacy create transports can forward to the Commerce writer with
  ce.order.checkout-cutover.enabled and an explicit HTTPS commerce-origin.
  HTTP forwards the original bounded body. gRPC forwards authorization and
  idempotency-key metadata with the checkout request. In cutover mode neither
  transport falls back to a local write on any error. The Commerce endpoint
  uses verified service identity, configured exact selling grants, and signed
  checkout delegation for scope, cart, buyer, channel and quote. The existing
  selling assignments and order Outbox facts are still required. Amounts come
  from the persisted quote. UUIDv4 keys keep the original bytes at the
  authenticated bridge, and the canonical route keeps its UUIDv7 requirement.
  The cutover leaves registered-buyer scope explicit and does not authorize
  guest checkout. Legacy reads still need their separate Commerce read routing.
  The original com.deepcommerce.order.OrderIntegrationTest.shouldEnforceIdempotency
  passed without changing its legacy request body or UUIDv4 assertion. The full
  legacy OrderApplication was pointed at a disposable signed Commerce/MySQL
  fixture using the opt-in cutover and temporary test bearer file. The exact
  original run executed one case with zero failures or skips, plus the fixture
  independently observed one order, one receipt and one Outbox row. Logs
  .cache/p0-07-legacy-cutover-original-v4.log and
  .cache/p0-07-original-fixture/commerce.log. Earlier fixture and UUIDv4
  failures remain in the original-attempt logs. The related regression ran
  46/46 with zero failures, errors or skips, including HTTP and gRPC first
  writes, cross-transport replay, exact digest, no fallback, and bounded malformed
  replies. Log .cache/p0-07-legacy-cutover-regression.log.
  This verifies the opt-in write path. It does not close the whole W1 gate
  or P0-07. Production identity enrollment, active assignment and Outbox
  facts wiring, the P0-06 prerequisite, and legacy read routing remain open.
  P0-10 AC1/AC2 Inbox and P0-18 display/browser work remain in the contributor
  scopes recorded at 367a1dc. Task ledger and integration order are unchanged.

- P0-06 legacy Order detail cutover uses ce-p0-06-legacy-order-read on
  codex/p0-06-legacy-order-read, based on the verified write cutover cb7b20d.
  Exact c7554361508a67803a7fb24e6f5802f99b9ca164 has independent review. Under
  ce.order.checkout-cutover.enabled both GET /api/v1/orders/{id} (legacy
  numeric ID or original order number) and gRPC GetOrder (order number)
  forward the authorization to the Commerce owner. The owned checkout link
  applies the exact signed tenant/Maison/market/seller, cart, buyer and channel
  during lookup. The owner reads the current header and line snapshots;
  transport failures never fall back to the old store. Detail responses
  are no-store. No schemas or physical business numbers changed.
  The first selected suite passed 44 non-E2E cases and exposed an E2E
  fixture count error (the second tenant's seeded link also counts). After
  fixing it, the exact E2E suite passed 2/2 with zero failures/errors/skips:
  post-create HTTP and gRPC lookup, same number in two authorized tenants
  returning distinct data, foreign IDs and wrong carts/buyers denied,
  and absent/failed downstream unavailable. Logs
  .cache/p0-06-legacy-order-read-{regression,final}.log.
  The original full Old OrderApplication regression passed 1/1 after adding
  readback to its unchanged UUIDv4 duplicate-write assertion in cutover mode.
  HTTP and the bound real gRPC server returned the original order number and
  the fixture database kept one order/receipt/Outbox. The older gRPC starter
  could not allocate a port automatically on Spring 6; the test then used a
  supplied loopback port, with production code unchanged.
  Logs .cache/p0-06-legacy-order-read-original{,-final}.log and
  .cache/p0-06-original-fixture/commerce.log.
  This slice covers linked registered-buyer checkout detail. Legacy list,
  historical orders without a scoped checkout link, production activation,
  P0-06-wide gates and W1 remain open. Preserve colleague-owned P0-10
  AC1/AC2 and P0-18 scopes. No ledger status changed.

- 3e9a976 fresh W1 reactor baseline used JDK 17 and the disposable rootless
  ce-test guest. Offline root Maven `-fae clean verify` with the original
  coverage threshold and `-Dapi.version=1.44` exited 1 after 8m24s.
  Reactor results: 18 successful, 35 failed, 9 skipped (62 total).
  Log .cache/w1-integration-3e9a976-clean-verify.log.
  Order ran 36 cases: 35 passed, one failed, zero errors or skips.
  The unchanged duplicate request created two order numbers on integration;
  the verified opt-in correction remains on c755436 and still depends on
  the original P0-06/P0-07 integration conditions. Order startup, legacy
  HTTP contract and the other transaction cases all passed in this run.
  Adapter Framework and Cart passed clean verify. All three Failsafe
  infrastructure tests ran and passed.
  Payment and Inventory hit duplicate legacy Flyway versions and stale
  or failing state assertions. Catalog startup could not reach Search.
  Delivery, Compliance, Detection and Subscription failed test cases.
  Coverage is below 30% in Address, Campaign, Store, Care, Fapiao,
  Referential and Admin BFF. Auth Forwarder passed. All 20 legacy adapter
  contexts failed on the same missing MySQL driver. Verify one
  representative adapter with disposable dependencies before replicating
  any correction. These adapters remain within CE integration scope;
  the external systems and their business operations remain out of scope.
  Maven skipped Customer, Notification, Configuration, Scheduler, Saga
  and all four CE runtime apps after upstream failures. Their latest
  standalone results are separate evidence. The root reactor excludes
  the separate E2E project and frontend. No W1 or P0 task status advanced.
  Delivery fixture candidate 08e36b8 supplies the required method code,
  verifies it is persisted with ACTIVE status, and proves a missing code
  is rejected without writing. The two selected cases both passed with
  no failures, errors or skips (.cache/w1-delivery-method-fixture-test.log).
  Full module clean verify first ran three passing tests but failed the
  unchanged coverage gate at 23% (.cache/w1-delivery-method-fixture-verify.log).
  Follow-up b3fd043 covers weight-based fee rounding, the inclusive free
  shipping threshold and missing delivery methods. Fresh module and
  upstream clean verify passed, including all six Delivery cases with zero
  failures/errors/skips and 35% line coverage against the unchanged 30% gate
  (.cache/w1-delivery-method-fee-clean-verify.log). Only tests changed.
  Integrated as 560dc40 and e965973. Git confirmed the candidate and
  integrated trees differ only in this checkpoint. Integration reran all
  five DeliveryMethodServiceTest cases successfully with no errors or skips
  (.cache/w1-delivery-method-integrated-test.log). Other reactor failures
  and skips above remain open.

- W1 legacy adapter diagnosis tested representative oms-sap-adapter using
  local-only bf85a21590ae0ab9a571148c9d9e499bfadc6c81 in
  ce-w1-legacy-adapter-startup. Its test-scope MySQL driver and reused
  disposable MySQL/RabbitMQ fixture cleared the missing-driver error. The
  original app then applied the legacy message-audit and Outbox migrations,
  but Hibernate validation rejected the resulting outbox_events table for
  missing aggregate_version. Full selected clean verify reached the app,
  executed one test and exited 1 with that startup error. No coverage result
  for this adapter. Shared Adapter Framework passed separately in the same
  reactor. Log .cache/w1-oms-sap-adapter-clean-verify.log.
  The approved Integration owner has its own canonical reliable Outbox
  migration; the legacy standalone app started from the legacy Flyway
  location. A test override to a different schema would leave the observed
  default startup failure unresolved. Keep the original validation and
  adapter gates, the diagnostic patch out of integration, and the other 19
  modules unmodified. Before broad remediation, establish the supported
  legacy schema path within the four-application architecture. This run
  made no vendor call and proves no external adapter operations.

- W1 Catalog unblocked its actual Spring startup on the representative
  candidate d75dccfd87f03059eb0aff5d34b6ee5e8106aa20 in
  ce-w1-catalog-search-startup. The original application test now starts the
  repository-pinned Elasticsearch in the disposable guest and queries the
  actual ProductDocument index. It retains the original H2 startup profile;
  the separate existing real MySQL Catalog schema tests remain unchanged.
  Selected startup passed 1/1, zero failures, errors or skips
  (.cache/w1-catalog-search-startup-test.log). First module clean verify
  ran all four original Catalog tests successfully, including both MySQL
  schema tests, then failed the unchanged 30% line coverage gate at 12.9%
  (.cache/w1-catalog-search-startup-clean-verify.log). Follow-up 26d06d6
  adds four tests of existing Search behavior: fallback query with field
  preservation, category and brand predicates, return to Search after a
  healthy signal, and empty healthy results without fallback. Fresh module
  and upstream clean verify passed all eight Catalog cases with zero
  failures/errors/skips and 36.1% line coverage (90 of 249 lines).
  Log .cache/w1-catalog-search-fallback-clean-verify.log. Only tests changed.
  Integrated as 90abdfa and 22e4dee. Git confirmed the candidate and
  integrated trees differ only in this checkpoint. Integration ran the
  five startup/fallback cases successfully again, zero errors or skips
  (.cache/w1-catalog-search-integrated-test.log). W1 full reactor remains open.

- W1 Inventory test-only candidate c1b1a637050ad156c3359c72fd70623090d37448
  in ce-w1-inventory-state-tests aligns the original StockServiceTest with
  the existing RESERVED/CONFIRMED state machine and expiry query. It checks
  available/reserved/confirmed quantities and their Redis synchronization,
  and requires zero stock/cache/event side effects or reservation writes when
  releasing an already confirmed reservation. All 17 selected tests ran
  successfully, no failures/errors/skips (.cache/w1-inventory-state-tests.log).
  The candidate stays separate from integration while the original real
  Inventory HTTP tests remain red. The last root verify failed startup
  on two legacy V3 SQL files in Inventory. Also confirmed from the current
  source that the HTTP fixture targets the singular /api/v1/inventory paths
  and checks ACTIVE, while StockController has /api/v1/inventorys and the
  current service returns RESERVED. The frozen OpenAPI uses the singular
  prefix with additional contract requirements. Keep the legacy regression
  open; do not rewrite it to accept the old route or enable standalone
  Inventory as the OMS authority. Commerce V17 covers projection compatibility
  only. P0-24 keeps its existing prerequisites and provision for consumer
  compatibility and OMS-backed reservation; no task state advanced.

- W1 Subscription candidate 276ea2a7cb11b16e3a4e84168d44a9dbbe82dccc
  corrects the original create fixture to populate the required billing
  cycle and asserts month-end dates for all three supported cycles.
  It also verifies renewal from the previous billing date, preservation of
  the pause count across pause/resume, and refusal at the pause limit without
  persistence. Only tests changed. Fresh Subscription and upstream clean
  verify passed all seven Subscription tests including application startup,
  with zero failures/errors/skips and 53.4% line coverage (47 of 88,
  gate 30%). Log .cache/w1-subscription-lifecycle-clean-verify.log.
  Integrated as e6583e6. Exact candidate and integration trees differ only
  in this checkpoint. All six lifecycle cases passed again on integration
  (.cache/w1-subscription-lifecycle-integrated-test.log). No real billing or
  PSP workflow exercised. The original missing-billing-cycle exception at
  the legacy service boundary is outside this fixture change. W1 full
  reactor and the task ledger status remain open and unchanged.

- W1 Compliance and Detection candidate 48a41c15fdb3b9f192c1771ffc0b78fe98cbf5ee
  wires the original create-rule tests to their rule repositories and
  verifies the stored fields. Regression cases cover Compliance blocking
  and identity blacklist outcomes, agreement of the mocked Outbox payload,
  and propagation of a required Outbox failure. Detection verifies the
  existing PASS/REVIEW/REJECT boundary values and score cap with the
  corresponding mocked Outbox payload. Only tests changed. Fresh combined
  modules and upstream clean verify passed, with Compliance 5 tests and
  42.9% line coverage (100/233), Detection 7 tests and 40.9% (88/215), zero
  failures/errors/skips, unchanged 30% gate
  (.cache/w1-decision-regression-clean-verify.log).
  Integrated as 20e7237 with identical candidate tree. All ten service
  cases passed again on integration (.cache/w1-decision-regression-integrated-test.log).
  These include unit-level Outbox invocation evidence. Transaction rollback
  and durable event claims remain subject to their original gates.
  No P0 status or W1 full reactor status advanced.

- W1 Payment candidate 3093aaab2f09a1210e3dbefd3ccb2913dde95acc in
  ce-w1-payment-state-regression corrects stale unit fixtures to
  CREATED/PAYING and checks both partial and full requests leave Refund
  PENDING and Payment REFUNDING without a refund-success event. It also
  checks an over-limit refund leaves payment, refund and publisher
  untouched. No production code changed. Selected JDK 17 run covered
  18 service tests, five real MySQL schema tests, and eight Payment runtime
  tests (31 total, no failures/errors/skips); the runtime isolates legacy
  endpoints and preserves refund origin and exact transaction scope.
  Log .cache/w1-payment-state-canonical-tests.log. The edited tests do not
  verify real PSP refunds or P0-21/22/23 payment controls.
  Re-ran original PaymentIntegrationTest without edits using real
  MySQL/RabbitMQ. Both cases errored before HTTP execution, zero skips:
  Flyway resolves both Payment V1__init.sql and Adapter Framework
  V1__message_audit.sql under the legacy generic path
  (.cache/w1-payment-legacy-http-recheck.log). Canonical Payment startup
  remains separate from this failing legacy HTTP gate. Keep the candidate
  outside integration until its original gates pass. The legacy callback
  fallback remains a pending P0-22 removal; existing unit expectations
  for that path supply no callback trust or acceptance evidence.
  No W1 or P0 status advanced.

- W1 Order candidate composition rehearsal
  cf90930d41f844eef423db8c3b4f8e6d62ecf445 is in
  ce-w1-order-candidate-rehearsal/codex/w1-order-candidate-rehearsal.
  The merge of current integration 322f78b and order cutover c755436 was
  automatic and clean. Compared with c755436, it differs only in checkpoint,
  plan/ledger metadata and six previously integrated regression test files.
  Without changing runtime source, the selected JDK 17 ce-e2e reactor verified
  52 cases: Payment runtime 11, Commerce runtime 11, Order projection 21,
  Management runtime 5 and four E2E cases on real disposable dependencies.
  The E2E cases cover HTTP/gRPC legacy create and original-number detail
  reads, same-number tenant isolation, downstream response validation,
  Management order pagination/detail through Commerce, and scoped export
  lookup. Zero failures/errors/skips, BUILD SUCCESS
  (.cache/w1-order-candidate-rehearsal.log). This is a scoped rehearsal; the
  original legacy standalone test and full reactor gates are still separate.
  The Commerce/Management/Payment cases establish scoped runtime behavior,
  with no new proof of same-worker thread reuse for P0-06 AC3.
  Source confirms the old HTTP GET collection and gRPC ListOrders still
  read the legacy service/repository regardless of the checkout flag, while
  the Management Admin list and detail already go through authorized Commerce
  access. The frozen public Order OpenAPI collection declares POST; the
  legacy proto still declares ListOrders with customer ID and pagination but
  no trusted tenant selector. The checkout token's signed delegation is bound
  to one cart and quote, so widening it to any order for a supplied customer ID
  would change the authorization boundary. Preserve separate staff list and
  checkout detail authorities, and verify the actual legacy list consumer and
  trusted scope contract before switching that path. Do not activate the
  cutover or advance P0-06/P0-07 from this rehearsal. No ledger status advanced.

## Verified local environment

Temurin17.0.21.1+2, Maven3.10.1, Lima2.3.0 and rootless Docker29.10.1 verified.
Disposable VM ce-test (4 CPU, 6 GiB, 30 GiB, no host mounts) has MySQL8.0,
RabbitMQ3.12 and Ryuk warmed. Source scripts/local-env.sh in bash. Testcontainers
requires Maven -Dapi.version=1.44. Socket calls need escalated exec. Use primary
.cache/m2 and .cache/maven-central-settings.xml, also offline for matching repo ID.
Do not overlap Maven mutations in a worktree. For intermittent RootlessKit port
bind failures preserve the failed log, confirm clean port/container state and
retry the affected suite once. Keep Ryuk and all coverage/test gates.
The disposable guest temporarily reserves ports 32768–36999 from automatic
ephemeral allocation. This addressed recurring conflicts with explicit Docker
port binds. The guest setting is runtime-only and should be checked after a reboot.

## Current integration evidence

| Slice | Local integration and evidence |
|---|---|
| Harness | 31 tests, 32-entry ledger and canonical filenames passed. Latest .cache/p0-06-management-download-harness.log. |
| Catalog, event contracts | Frontend deterministic catalog 0db3f2, CI afd6cc0, 8 node tests and drift/prod build. b05aa01 strict Ajv gate, 64 schemas and 12 real controls. |
| Infrastructure | 66cdaac Failsafe default suite discovery and preserved coverage. 0215d35 adds HTTP random-port and real Rabbit credentials. Fresh clean verify3 ITs,0 skipped. .cache/http-fixture-verify.log. |
| DLX and test profiles | 1fff093 merge c19a1b5/f5856b3. 15 service smoke files select existing test profiles. Reviewed one Topic DLX; queues, TTL and routes tested. Postmerge common-event18 + infrastructure3 pass0skip; 74/206 lines, original30% gate. .cache/dlx-merged-clean-verify.log. Old Direct exchange fails declaration with 406 and preserves queues/messages. |
| Secrets | d0b537a merged ae835da. Gitleaks8.30.1 pinned, full history/index/current candidates. Opaque findings metadata and private recovery. 14 controls and actual scan0 findings, independent review. |
| Dependency scan | 0c94e82. Pinned Trivy0.76.2, local SBOM scan verifies exact report inventory; Maven actual tree and npm real offline lock validation. Missing database/report coverage/stale data cannot pass. No scanner uploads. 706 coordinates,209 findings including15 Critical, exit10. .cache/dependency-scan/run-c4sk4q37. Hosted Linux ran the scan and retained nonzero findings. |
| Frontend UI and dependency cleanup | dc28f63 merged298af01, portable Playwright with unavailable-backend fixture. Original broad browser suite remains red (2 failures,1 interrupted,135 not executed after failure limit). a0cd4d5 merged3fb7966 removes unused Vitest, validates npm test8, drift, prod build, local Chrome smoke14. Retained packages unchanged. Child SCA .cache/dependency-scan/run-_26_g7fb found 647 coordinates/206 findings (12 Critical). Managed Chromium smoke passed; actual backend IAM/approval checks remain open. |
| MaskedField component checks | Candidate7612900 independently approved, merged e264a13. Postmerge catalog tests8, contract drift, production build and Chrome smoke19 passed. The fixture mounts the real component and stays out of dist. The focused legacy rerun remains red on approval route authorization and CustomerTab integration (11 setup passed, two original assertion failures). This establishes UI controls only. Logs .cache/masked-field-merged-frontend.log and ce-p0-02/admin-console/.cache/legacy-first-two-report.json. |
| Browser CI and canonical filename gate | Reviewed a500b9a, 7ae7146 and recursive fix74967fc merged2902546. Locked Chromium159 downloaded after transient CDN failures and ran smoke19 successfully on the candidate. Workflow requires UI3 and component5 JUnit cases, and rejects flaky outcomes. Canonical mode validates duplicate versions within each application owner, including nested SQL, while legacy diagnostics retain their default scope. Postmerge harness31 and ledger32 passed. Full hosted CI remains open. |
| Current migration regression | Fresh common-persistence clean verify91 passed, zero failures/errors/skips, with original coverage gate. Covers Commerce V23 and Payment V4 alongside existing owner/history controls. .cache/ownership-complete-persistence-verify.log. Postmerge locked-browser smoke19 and both JUnit checks passed in .cache/browser-ci-merged-locked.log. |
| Shared contracts and packaging | 9cec427 merged988ad04. 100 Java/proto generated files equal prior bytes, nine consumers no duplicate classes. Whole clean compile passed, contracts verify50 passed at45.7% package-level coverage. 98b2480 mergedf9158e5 separates 50 domain thin/exec jars and updates three Docker call sites. Full clean package passed on integrated revision, .cache/domain-jars-merged-package.log. Package-only commands deliberately are not test acceptance. Docker image build still pending. |
| Payment runtime | f94ddcd mergedf66255b. Real selective MySQL JPA, shared audit and strict Rabbit startup. Independent guard review (Binder uses effective native JPA options, including bracket notation). Final startup4 passed, no skips, package success in ce-p0-03/test-output/p0-03. Pre-guard executable smoke verified health UP from actual jar. Postmerge same4 plus Engagement2 passed .cache/engagement-payment-merged-tests.log. No legacy payment controllers, worker, PSP or governance paths are installed by this skeleton. Other three apps/repository boundary tests still required. |
| Commerce runtime roles | Independently reviewed 55dcea5, merged b68cd66. Set CE_COMMERCE_ROLE explicitly to commerce-api or commerce-worker. Both use CE_COMMERCE_DB_* and CE_COMMERCE_MQ_* with the same Commerce catalog. API starts HTTP health without scheduling. Worker registers scheduling and database-time locks without a web server. Missing/conflicting roles, role/web-type overrides and lazy initialization are refused. The skeleton activates no business jobs, controllers or external clients. Child and postmerge Commerce/Payment startup and role checks8 passed with zero skips, and packages built. .cache/commerce-payment-merged-package.log. |
| Four runtime assemblies | b4ad56a plus reviewed CI fix a800fc9 merged 57aa6b1. Postmerge scoped clean verify ran 14 runtime, role and ownership tests plus 3 infrastructure ITs, zero skips and original coverage checks passed for exercised modules. Four executable jars built. CI Java filter now includes apps and the ownership contract and requires six suite reports. Local CI filter/report commands passed. .cache/four-runtime-merged-clean-verify.log. P0-03 completion still depends on P0-02 and full Wave 1 remains open. |

## P0-01 physical migration progress

P0-01-FOUNDATION.md and deploy/db-migrations/README.md keep detailed provenance
and evidence. 134 old SQL files unchanged. Commerce now declares 20/20 relational-domain contributions and verifies its
complete application chain. This establishes physical schema readiness. Application database
owner and history checks reject unknown/legacy input. No automatic adoption or
repair. Store and Order representative V1 routes preserve history and facts.
Unknown active flags and legacy idempotency hash mappings still require evidence.

- Base8fed6c8 mergedf58cf52; fresh52 passing. Catalog ec98033 and Cart4c415a7
  separately reviewed, scoped ORM2+2 and merged53 tests/coverage pass.
- Payment SQL adc3fa1: 5 actual payment/refund/rule/recon/audit schema tests
  passed. Payment registration9442785 merged21f1ef0, 58 fresh persistence tests
  and unchanged coverage pass. Schema readiness applies independently of actual
  payment commands, merchant configuration, approval or signature validation.
- Contact b2e417e mergedff56dc6: 59 clean verification tests and 4 actual entity
  tests pass. First merged entity attempt hit a Ryuk port bind error, kept in
  .cache/contact-merged-schema-port-conflict.log. Scoped retry passed after
  checking the port. Optimistic lock, amounts/coordinates and unknown consent
  checked in MySQL. Logs .cache/contact-merged-{clean-verify,schema}.log.
- Engagement 1fc11c3 merged23bc9e2, V9–V12 for Campaign, Subscription, Fapiao
  and Notification. Child and merged common-persistence60 passed, original30% gate
  (88.1%), prefix upgrade preserves data/history; final merged actual entities2
  pass. Logs .cache/engagement-merged-persistence-verify.log and child ce-p0-01/test-output/p0-01/engagement-*.log. Reviewed SQL has no runtime business seeds.

## Pending checks and next work

- P0-05 ce-p0-05 candidate b398a48 replaces Admin BFF authorization headers
  with the existing forwarder verification response over an explicitly configured
  endpoint. Review privileges come from server state and an exact read-only
  permission list. Invalid identity/claims return 401, unavailable verifier
  or status returns 503. Request context clears at completion and async handoff.
  Identity endpoint, Keycloak issuer and JWKS are explicit HTTPS trust anchors;
  test-only HTTP loopback requires the sole test profile. Forwarder requires
  configured audience, JWT ID, known non-revoked state and exact mfa ACR when
  required. Set ce.identity.admin-verifier-url, keycloak.jwks.url,
  keycloak.expected.issuer and keycloak.expected.audience in reviewed deployment
  config. No real IdP or credentials were used. Initial HTTP client failed the
  401/503 distinction locally; JDK transport corrected it. Independent review
  found invalid scope claims were classified as misconfiguration; b398a48
  separates them and passed delta re-review. Final JWT/JWKS, actual MVC/loopback
  and role suites27 passed0fail/error/skip (test-output-p0-05-invalid-scope.log).
  Candidate 6ccfc38 adds signed Commerce customer, guest and service
  callers with exact tenant and identity-kind bindings, independent issuer
  and audience checks, and a required active token status. JWT and Commerce
  verifier tests 10 passed with zero failures, errors or skips
  (ce-p0-05/test-output-p0-05-commerce-identities.log). Independent delta
  review passed this slice. Candidate c25650c persists a binary key from
  the verified guest issuer and subject with the exact selling scope.
  Real Commerce startup and MySQL prove own-only reads, refusal across guests
  and scopes, refusal of unverified cart links and held stock, and no inferred
  access to old guest rows. Independent draft review found unverified cart
  line links; c25650c rejects them before write and the reviewer cleared the
  correction. Guest runtime, IAM, role and two migration tests 20 passed
  with zero failures, errors or skips (ce-p0-05/test-output-p0-05-guest-runtime.log).
  P0-05 local secret gate found zero findings across history, index and source
  candidates (.cache/p0-05-current-secret-gate.log). Exact c25650c delta
  independently reviewed with no actionable findings. f7034b7 adds an API-only
  deployment trust source enabled by ce.identity.commerce.enabled, with explicit
  ce.identity.commerce.authorities entries (tenant, kind, issuer, audience,
  public-jwks-file, verifier-url). A deployment-managed public key set loads at
  startup. Send a locally verified bearer only to the configured HTTPS verifier,
  and require the response subject to match. Private keys and mixed-profile
  HTTP endpoints are refused. Final candidate 8220d07 resolves independent
  response-body deadline finding using the shared Admin/Commerce client.
  Exact independent re-review approved. Its 45 tests passed; stalled body
  times out and 64 KiB cap is enforced. Local secret scan found zero findings.
  Normal merge 0d45d1e and postmerge 77 tests passed with no failures, errors
  or skips, including full Commerce migration composition, six actual ORM
  suites and Admin/Commerce runtime identity. Report
  .cache/p0-05-merged-identity-and-schema.log. P0-05 is integrated. Live
  Richemont IAM mapping and key provisioning remain deployment inputs.
  Commerce V25 is now the Guest migration; P0-10 is combining the still
  unpublished Inbox as V26 and must reverify both prefixes.
  P0-06 owns broader empty-scope permissions and transaction isolation.
- P0-08 ce-p0-08 candidate 92d1d2d wires the normal Integration runtime registry
  with explicit tenant and connector bindings, rejects unknown/duplicate scopes
  and test fixtures in production or mixed profiles. No fallback to legacy
  vendor-only routing. Runtime MySQL/Rabbit startup, configured bean assembly
  and adapter checks25 passed0fail/error/skip
  (test-output/p0-08/typed-routing-runtime.log); independent review passed.
  Candidate27900b4 adds real loopback receipt with dropped HTTP response:
  one mutation, UNKNOWN, then successful read using original request reference
  without knowing external ID. Final adapter suite21 passed0fail/error/skip
  (test-output/p0-08/lost-http-response-correlation.log).
  Candidate 54d0390 classifies only HTTP 401/403 as credential or configuration
  failures. Unmapped 409/429 preserve the original mutation's uncertainty or
  make its result query unavailable without immediate retry. Existing bounded
  5xx query recovery remains. Actual loopback and executor suites 22 passed,
  zero failures, errors or skips (ce-p0-08/test-output/p0-08/unmapped-http-outcomes.log).
  Independent review approved exact 54d0390 for transport classification and
  the preceding lost-response fixture. Actual provider acceptance is open.
  Follow-up 8b15895 aligns the configured Integration registry with the
  executor when the connector throws: an unconfirmed mutation stays UNKNOWN,
  the failed original-result query is UNAVAILABLE and credential/configuration
  failures stay MISCONFIGURED. The same external ID correlation check protects
  registry results even if the adapter does not use the HTTP helper. A mismatched
  ID is discarded and cannot turn the original operation into a success.
  Final adapter 22 and Integration 7 passed, zero failures/errors/skips
  (.cache/p0-08-typed-route-correlated-final.log). First run fixture failures for
  missing declared connector ID are preserved in the non-final log. Independent
  review approved exact 8b15895 for the registry delta with no added retry or
  dispatch; the controlled fixture establishes routing, not provider acceptance.
  Candidate 0ac125d moves all configured typed dispatch through the Integration
  registry's scoped executor. Each explicit tenant/connector binding supplies
  a timeout, concurrency and query-attempt policy. Providers observe one
  transport attempt at a time. The shared HTTP helper exposes single-attempt
  methods for this path without allocating a second worker lane. The registry
  validates the declared source, retains the original request correlation and
  shuts down workers with the runtime. Legacy String dispatch remains available
  to existing callers and is never selected as a typed fallback.
  A timed-out mutation remains UNKNOWN. The timed-out provider retains its
  permit until actual exit, even if it ignores cancellation. Another tenant
  can complete through the same connector. Only scoped retryable queries may
  be retried, and the executor rejects further retries after observing caller
  timeout. Credential failures remain MISCONFIGURED. Worker trace and resilience
  budget are copied from the caller and cleared after execution.
  Adapter 22 and Integration 8 passed with zero failures/errors/skips
  (.cache/p0-08-registry-bounded-routing.log). The final strengthened executor
  suite passed 12/12, including cancelled query and malformed null observation
  (.cache/p0-08-registry-bounded-routing-executor-final.log). Actual runtime
  startup used local MySQL/RabbitMQ. The configured route test uses two tenant
  bindings and a deliberately slow connector, and loopback HTTP verifies
  tenant headers, trace/budget propagation and zero legacy dispatches.
  Local rehearsal 8bd8e98 combines the candidate with integration baseline
  419f4b8. Integration startup and scoped routing passed 8/8, zero failures,
  errors or skips (.cache/p0-08-registry-bounded-composition.log).
  Independent review approved exact candidate 0ac125d and rehearsal 8bd8e98.
  The rehearsal tree is the automatic merge with no migration, deployment or
  Commerce writer changes. No integration or task closure is recorded.
  Local composition candidate 8f24f10 adds the default-off Integration HTTP
  handoff and original-result lookup under `/internal/integration/oms/{connector}`.
  `ce.oms.internal.enabled` requires explicit authority and operation grants.
  The configured issuer, dedicated audience and public JWKS verify the signed
  service token. The signed `tenant_id`, exact subject and connector determine
  the allowed operation. An online verifier must confirm the same subject.
  Tenant request headers and unrecognized body properties do not grant scope.
  Handoff and query permission are configured independently. Missing identity
  or grants fail before provider dispatch; verifier outage returns 503.
  A bounded JSON request carries reference data, not order contents. A valid
  provider call returns typed status, source, observation time and correlation
  through the versioned internal response. HTTP 200 is transport success and
  does not settle an UNKNOWN. The real Integration HTTP fixture records one
  synthetic mutation, loses its reply, then recovers the same external ID by
  querying the original reference without redispatch. Other controls verify
  signed cross-tenant and read-only denials, revoked and unavailable identity,
  strict JSON shape, duplicate verifier fields, and default disabled routing.
  The public key loader and online subject check are shared with the existing
  Commerce identity source. Common security 8, adapter loopback 7, Commerce
  identity 6 and Integration 10 passed, zero failures/errors/skips
  (.cache/p0-08-verified-internal-oms.log). Both Integration startup tests use
  the existing disposable MySQL and RabbitMQ environment.
  Follow-up 0fa8c98 rejects additional JSON after the verifier response and
  invalid null authority or grant entries. The parent review identified both
  cases before approval. Targeted shared verifier 2, Commerce identity 6 and
  Integration HTTP 2 passed (.cache/p0-08-verified-internal-oms-final.log).
  In the single-suite run Surefire delayed fork exit because scheduled work
  outlived the container. The endpoint test now closes its Spring context at
  class completion. The exact final real HTTP 2/2 passed with a clean fork
  exit and zero failures/errors/skips (.cache/p0-08-verified-internal-oms-cleanup.log).
  Independent review approved the exact 0fa8c98 follow-up and verified both
  parent findings were resolved. This remains local groundwork for the new
  CE caller.
  Local composition candidate f61eaa1 adds the Commerce OMS gateway. Before
  acquiring credentials it loads the order by ID and exact persisted tenant,
  Maison, market and seller ownership. The gateway refuses external I/O in
  an active Commerce database transaction. Orders are referenced by their
  stored number, and the original handoff reference is derived from the full
  ownership, order ID, connector and caller-supplied durable workflow command
  ID. Lookup derives that same reference instead of accepting an arbitrary
  original request reference.
  Commerce calls one fixed Integration origin and acquires separate operation
  credentials. It waits for a bounded response without redirects or dispatch
  retry. The versioned reply must match tenant, connector, current and
  original references and any known external ID. An ambiguous handoff response
  remains UNKNOWN. An unavailable lookup does not settle the original attempt.
  Fixture/simulated results require an explicit isolated test profile and
  opt-in. The absent origin leaves the capability unavailable. The shared
  bounded HTTP body handler remains in the existing identity client too.
  Common security 8, Commerce identity/ownership architecture 8, Integration
  7 and cross-application OMS E2E 1 passed, zero failures/errors/skips
  (.cache/p0-08-commerce-integration-caller.log). With both real local
  applications, a relay drops the actual reply after the synthetic provider
  receives the handoff once. Commerce queries the same original request
  reference and refuses a reply whose correlation reference was changed.
  Cross-tenant and cross-Maison orders and calls inside a transaction are
  refused before HTTP.
  The fixture runs in the existing opt-in ce-e2e reactor, with runtime
  dependencies limited to test scope.
  Test-only follow-up be01341 closes Commerce after the lost response and
  restarts it on the same MySQL data before lookup. The test retains the
  workflow command ID across application contexts; it does not recover a
  persisted Saga command ID or restart the JVM. The new Commerce context
  uses the same original reference; Integration still records one handoff.
  The exact restarted two-application E2E passed 1/1, zero failures, errors
  or skips (.cache/p0-08-commerce-integration-restart.log).
  Independent review approved exact f61eaa1 and the test-only be01341 delta.
  The local rehearsal 9f96f0c combines ca61345 (OMS) and 8714880 (order,
  projection, and delegated export). The only manual resolution preserved
  all three runtime dependencies in test scope in the opt-in E2E module.
  Architecture 2, Integration startup 3, Management startup 4, and the two
  actual OMS and export E2Es passed, zero failures/errors/skips.
  Log .cache/p0-08-p0-06-cross-application-rehearsal.log. Independent review
  approved the exact resolution and test classpath. No task or Wave
  acceptance is claimed from this composition.
  Test-only candidate b6a7ad3 adds wrong-market and wrong-seller controls
  to the existing cross-tenant and cross-Maison refusals. Both operations
  fail before dispatch for each mismatched dimension. A distinct synthetic
  order exercises explicit REJECTED through both real running applications
  with no external ID. The first order still has exactly one handoff.
  The expanded dual-app E2E passed 1/1 with zero failures/errors/skips
  (.cache/p0-08-commerce-rejection-e2e.log). Independent review approved
  the exact test delta. Wider clean verify initially stopped in shared
  persistence before reaching OMS modules
  (.cache/p0-08-focused-module-clean-verify.log). After the reviewed V25
  regression fix, local merge 7f7fa31 combines the tested candidates and
  restores the shared persistence clean verify (98 cases and its coverage
  gate). The reactor then stopped at legacy Order Service. Among 35 Order
  cases, one duplicate-write assertion failed, and the application/contract
  tests had five startup errors due to missing Elasticsearch. The new direct
  Commerce and Integration modules were not reached by this full run.
  Log .cache/p0-08-focused-module-clean-verify-after-v25.log.
  Standalone module verification initially exposed legacy adapter startup
  using H2 for MySQL SQL, then missing an application name for the broker
  topology. Test-only 8fd0dd8/54d9ff0 bind the existing disposable MySQL
  and RabbitMQ fixture with an explicit test application name and verify
  the migrated audit table. Independent review approved both test deltas.
  The normal merge 102929c on the current W1 baseline passed fresh
  clean verify of Common Security 14, Adapter Framework 25, Commerce 16
  and Integration 10. All four original coverage gates passed, and the
  actual two-application E2E passed 1/1 with no failures/errors/skips.
  Local scans found zero secrets. Logs
  .cache/p0-08-gate-integration-{clean-verify,e2e,secrets}.log.
  Independent review approved the exact automatic merge. It fast-forwarded
  to codex/ce-integration, closing P0-08's three documented criteria.
  The module gates use packaged dependencies from the same reviewed code
  and leave the separately failing full-reactor W1 gate visible.
  Provider operation contract must be explicitly mapped before an actual OMS
  can be activated. For example frozen repository custom-oms.yaml and sap-oms.yaml
  leave the protocol and idempotency/reconciliation details TODO. Do not infer
  business success from vendor String or HTTP status. Legacy HTTP entry and
  downstream business caller migration plus scoped coverage remain open.
  The legacy SagaStepExecutor still posts to Admin BFF AdapterProxyController.
  That controller finds orders by unscoped order number and decides success
  from the HTTP status class. Route the new CE caller through Integration
  with a trusted tenant, stable request reference and typed outcomes before
  treating the business path as verified. Do not turn a legacy 2xx into an
  OMS acceptance or redeploy the legacy writer as the Integration role.
- P0-06 started in ce-p0-06. First candidate d6b43a0 requires explicit
  store/channel scope for both direct checks and list filtering. Missing
  scope or row ownership is excluded; a Group admin role grants no implicit
  business assignment. Scoped DataPermissionService, existing Admin
  identity MVC and context checks 12 passed with zero failures, errors or
  skips (ce-p0-06/test-output-p0-06-explicit-business-scope.log). Exact
  first slice independently approved. Candidate 8b4a2b7 denies protected
  handlers with missing or blank permission even for a wildcard role.
  Review Mode declares the existing security permission and renders inactive
  status without a null-map failure. Actual MVC + scope/context tests 14
  passed with zero failures, errors or skips
  (ce-p0-06/test-output-p0-06-default-deny.log). The undeclared legacy CRM
  webhook is denied in this candidate pending a trusted Integration ingress
  and explicit authorization. Exact 8b4a2b7 delta independently approved.
  Tenant-scoped queries/exports/writes, thread reuse and three-app checks
  remain open.
  Candidate e6b2927 adds tenant-local Cart and Order number uniqueness and
  exact four-field persisted ownership for detail, list and new writes in
  Commerce. MySQL migration/Commerce checks 24 passed; old Cart/Order
  unit and MVC checks 34 passed. Payment/Refund d979eed similarly binds
  numbers and tenant, with refund tenant pinned to the original payment.
  Exact Payment migration, ORM and runtime 21 passed. Logs ce-p0-06/
  test-output-p0-06-{commerce-owned-numbers,order-cart-compat,
  payment-owned-numbers}.log. The first wider Cart ORM retry exposed the
  obsolete global latest-schema key assertion. 8ca0c16 asserts the original
  global key at V25, then the tenant-local duplicate/rollback in the latest
  Cart fixture. It also resolves independent Commerce historical-read
  coupling: signed service tenant and immutable four-part ownership are
  sufficient for existing detail/list; only new writes need the active
  selling assignment. Historical query and old ORM/category checks 12
  passed (test-output-p0-06-history-read-fixed-regression.log). Exact
  correction independently approved. d52ca02 verifies one reused
  Admin MVC request thread for two approved scopes and an unauthenticated
  request, with no residual context. Admin targeted regression 15 passed
  (test-output-p0-06-request-thread-reuse.log).
  Management draft candidate 8514d5b adds explicit tenant and Maison ownership
  to new config entries. The normal Management application verifies the Admin
  identity, the existing configuration permission and the caller's explicit
  tenant/Maison grant. Key uniqueness is scoped; creation writes the root and
  ownership together, and update locks the row under the matching scope.
  Historical entries remain unclaimed. Real MySQL migration 25, configuration
  ORM 2, Management runtime 3 and Admin authentication 9 passed, zero failures,
  errors or skips (ce-p0-06/test-output-p0-06-management-draft-isolation.log).
  Exact 8514d5b independently approved for the draft slice. Concurrency
  control 8f6c5b1 holds an uncommitted insert while a different tenant commits
  the same key independently. The original tenant sees its draft after commit
  and its competing same-key insertion rolls back on the database constraint.
  Management runtime 4 passed with zero failures, errors or skips. The initial
  combined run log is ce-p0-06/test-output-p0-06-ambient-control-management-race.log.
  Actual Management API routing, approved live assignment source and migration
  interruption validation remain open.
  Saga candidate 3068b0f pins a new instance to the authorized selling scope
  in the same transaction and requires that stored scope for list, detail and
  step reads. Old instances and steps are preserved, with no inferred tenant
  from payloads. The Commerce API wires the persistence boundary; workflow
  admission/execution remains P0-19. First run passed 31 migration and other
  domain ORM cases before a Saga schema fixture's obsolete V23 table-list
  assertion failed. The retained log is ce-p0-06/test-output-p0-06-saga-ownership.log.
  It now checks the full V27 table inventory. Final Saga ORM 5 and actual
  Commerce runtime/role/boundary 12 passed, zero failures, errors or skips
  (ce-p0-06/test-output-p0-06-saga-runtime-retry.log). Independent review
  approved exact 3068b0f for Saga persistence and scope boundaries.
  Commerce V26/V27/V28, Payment V6 and Management V5 are isolated drafts on
  ce-p0-06. The checked P0-10 tip overlaps Commerce V26, Payment V6 and
  Management V5. After P0-06, the next slots are Commerce V29,
  Payment V7 and Management V6. Coordinate the Commerce slot with P0-07
  before integration. Integration V5 has no conflict. Preserve the
  first integrated chain and verify the second from its renumbered historical
  prefixes through actual affected application startup.
  Order reporting candidate 480afcb adds scoped MySQL search and staged CSV
  output using the same tenant/Maison/market/seller predicates. Signed service
  identity is required before selection or output. Same order/customer numbers
  across tenants and unresolved history are covered. Independent review found
  that an outer READ_COMMITTED transaction could weaken the export snapshot.
  The actual negative control exported 102 rows instead of 101
  (ce-p0-06/test-output-p0-06-order-reporting-ambient-negative.log). Candidate
  be80309 suspends the outer transaction and streams one independent repeatable
  read snapshot. The identical control now writes 101 rows across two batches.
  Final Commerce 12 and Management 4 passed, zero failures, errors or skips
  (ce-p0-06/test-output-p0-06-report-snapshot-management-final.log).
  Independent review approved exact be80309 for the report slice. File staging
  failure propagates before a count is returned. Actual export job and
  download wiring remain open, as do
  cache/job and additional request/runtime integration checks.
  Legacy Admin ImportExportController lists unscoped job metadata and marks an
  export complete from the submitted record count without generating the file.
  The Management runtime does not register this controller. Keep export
  acceptance open until the authorized data scope is bound to both the job
  and the source rows, and only confirm a completed artifact after creation.
  Durable order CSV candidate aec2505 uses the existing Commerce import/export
  job record and a V28 ownership table. Stored seller scope and typed filters
  feed a new worker lease. The API checks scope before status/download and the
  worker attaches an artifact only after storage close and a token-fenced DB
  completion. Failed or replaced attempts keep their private handles separate.
  The application storage port and worker cron require explicit deployment
  binding. Frozen public routes and XLSX coverage remain open. Offline whole
  Commerce test-compile, 4 role/architecture cases and canonical migration
  filename validation passed. Exact production candidate aec2505 passed
  independent static review. The reviewer approved test delta 6254e2a, including
  a thread-scoped lost commit acknowledgement after real database commit.
  Exact real V28 upgrade 1 plus Commerce runtime/role/architecture 13 passed,
  zero failures, errors or skips. MySQL and temporary files verify admission
  rollback, same-number exports, tenant-isolated download, failed file sealing,
  worker restart, stale claim fencing and availability after commit
  acknowledgement loss. Initial legacy Order mocks failed JDK attach inside
  the sandbox. The authorized local retry passed 22 Order unit and MVC checks.
  Logs ce-p0-06/test-output-p0-06-durable-export-
  {runtime,fencing-compile,role-unit,legacy-order,legacy-order-agent}.log.
  Exact V28 migration and ORM regression passed 37 against real MySQL
  (19 composition and 18 across Cart, Catalog, Contact, Engagement,
  Operations and Saga). No failures, errors or skips. Log
  ce-p0-06/test-output-p0-06-durable-export-migration-regression.log.
  Candidate 028a474 pages order-export jobs inside Commerce using the same
  four persisted scope predicates as detail. The scoped total and descending
  job-ID page share one repeatable-read snapshot. Max page size is 200 and
  artifact handles are absent from returned metadata. The composite index is
  in branch-local, unintegrated Commerce V28. Actual MySQL composition 19 and
  Commerce API/Worker runtime 9 passed, zero failures, errors or skips.
  The registered tests verify V27 upgrade preserves legacy records and creates
  the exact index, and show total/page isolation across two tenants and two
  Maisons in one tenant while existing CSV recovery/download still works.
  Log .cache/p0-06-owned-export-job-pages.log. Independent review approved
  exact 028a474 for the internal list and branch-local index. Public
  Management entrypoints still require a trusted operator-to-scope binding,
  safe idempotent admission and a configured private download/OSS path.
  Keep P0-06 in progress.
  Candidate 7928b64 adds Commerce API-only GET list/detail at
  /internal/commerce/order-export-jobs. The default is disabled. The enabled
  capability requires an exact verified SERVICE issuer/audience/subject and
  tenant/Maison/market/seller grant configured through
  ce.order-export.metadata.grants. Missing or invalid grants leave Commerce
  started and fail the metadata request as unavailable. Metadata is no-store
  and has no artifact handle, filter or download link. The public Management
  contract is unchanged. Actual random-port HTTP with real MySQL and RabbitMQ
  validates scoped page and detail, rejected invalid/cross-scope/revoked
  identities, enabled-but-unconfigured 503, and default-disabled 404.
  Commerce runtime 9, grant controls 2 and identity verifier 6 passed with
  zero failures, errors or skips. Log .cache/p0-06-export-metadata-http.log.
  Architecture and role checks 4 passed with no failures, errors or skips
  (.cache/p0-06-export-metadata-architecture.log). Independent review
  approved exact 7928b64 for the private Commerce metadata slice.
  The next integration boundary is Management's verified report-view role
  and explicit operator-to-selling-scope assignment before private Commerce
  delegation. The repo has no deployed Management service credential source
  for this call. Continue with an injectable approved credential role and
  local synthetic integration, and keep actual deployment acceptance open.
  Candidate 7b8d764 adds Management report-view authorization and
  request-time exact operator assignment before asking for a distinct service
  bearer. The HTTP client uses a configured protected origin, encoded scope,
  no redirects and a bounded response. Commerce provides a private version
  signal so an unopened route cannot be interpreted as a missing business
  record. Public routes and production credential/assignment sources remain
  open. The first runtime pass verified one synthetic dual-application test
  against separate MySQL databases and real HTTP. It also exposed two failures
  in the existing Management isolation suite: the added Commerce test
  classpath made OrderRepository visible and enabled Elasticsearch health.
  Preserve the failed log .cache/p0-06-management-export-integration.log.
  The test was moved to the existing e2e-tests module with the opt-in
  ce-e2e profile, removing the cross-application dependency from Management.
  The new candidate's clean offline package passed for all 38 selected reactor
  projects, including E2E test compilation. The Management executable archive
  excludes Commerce, Order, Payment and E2E artifacts. Package-only log
  .cache/p0-06-export-management-offline-package.log. The four independent
  architecture and grant tests passed without network
  (.cache/p0-06-export-management-no-network.log).
  An initial approval failure due to workspace credits delayed runtime
  verification. The subsequent authorized -Pce-e2e -pl e2e-tests -am run on
  exact 7b8d764 passed Commerce 19, isolated Management and HTTP client 6,
  and dual-application E2E 1, all with zero failures, errors or skips
  (.cache/p0-06-export-management-final.log). Both original isolated Management
  failures now pass. E2E uses two real owner databases, RabbitMQ, signed
  synthetic service credentials, and actual HTTP between the applications.
  It verifies independent scope rejection, absence of delegation on
  operator denial, owner-specific 404 and retryable downstream unavailability.
  Independent static review approved exact 7b8d764 for this slice. The
  public route still needs trusted scope selection and routing across job
  types. Production assignment and credential bindings, idempotent export
  admission, and private download remain open. Keep the task in progress.
  The existing list route accepts EXPORT, IMPORT or an omitted job type,
  with standard sorting/paging, and detail takes an opaque string ID. It has
  no trusted active-scope selection input. Do not derive a scope from a
  guessed default, an unverified header, or global access. Connecting the
  route requires the trusted scope selection used by the Management UI and
  disambiguated owner routing for both job types. Existing scoped order-export
  metadata and private delegation are independently usable for that wiring.
  Candidate 2cdfe27 adds a default-off private Commerce download endpoint
  under the existing order export job resource. Its own deployed grant
  matches a verified service principal and all four business scope fields.
  Metadata permissions alone cannot read a file. The job must be completed
  in that scope before storage is opened. The storage port returns the
  immutable sealed object stream and its exact byte count together.
  The HTTP endpoint streams bounded blocks, sets no-store and exact
  Content-Length, uses a fixed attachment name and always closes the stream.
  Early corruption or unavailable storage returns a bodyless 503. A late
  failure aborts the incomplete response, which the actual client detects.
  Private HEAD carries the known length without sending content.
  Runtime, identity and architecture 19 passed with no failures/errors/skips
  (.cache/p0-06-export-private-download-first.log). The named real MySQL
  export test uses physically sealed CSV files and covers pending jobs,
  cross-tenant and cross-Maison no-open, metadata-only credentials, HEAD, missing
  object, wrong size, committed truncation and successful retry. No schema
  change. Later composition must update the separate P0-07 synthetic
  receipt fixture's OrderExportArtifacts.open signature.
  The same P0-06 commit passed Management startup/metadata client 6 and
  the existing dual-application metadata E2E case, no failures/errors/skips
  (.cache/p0-06-export-private-download-management-regression.log).
  Independent review approved exact 2cdfe27 for the private download slice.
  Follow-up de2ce60 adds the internal Management download relay. It verifies
  the operator's `dc:report:export` permission and current full-scope assignment
  before acquiring a separate download credential. Metadata keeps its own
  permission and credential. The relay validates the versioned CSV response
  and exact byte count, streams with bounded buffering and reports interrupted
  delivery as an I/O failure. Its download idle timeout defaults to 30 seconds
  and is configurable; invalid values fail closed for downloads only.
  Commerce startup/architecture 11 passed in the first reactor run. The final
  exact candidate passed 8 Management/client/E2E checks, zero failures/errors/skips
  (.cache/p0-06-management-download-{first,final}.log). Two real applications,
  MySQL, RabbitMQ and local sealed files exercise view-only denial, cross-scope
  refusal, wrong credential, successful CSV beyond 64 KiB and stream truncation.
  Independent review approved exact de2ce60 for the internal relay.
  Candidate a1f6cf1 resolves the export scope from the verified Admin session.
  The auth-forwarder reads the explicitly configured signed claim named by
  `ce.identity.admin-active-scope-claim` after its existing token and online
  revocation checks. Unconfigured, missing or malformed claims produce no
  scope. The verified issuer response carries four exact business identifiers.
  Management selects that scope per request and checks the current exact
  assignment and existing view/export permission before delegating, with no
  request-header or default scope selection. Existing explicit-scope service
  entrypoints remain compatible. JWT 6, Admin 9, Auth 6, ownership architecture
  2, Management/client 7 and dual-app E2E 1 passed, zero failures/errors/skips
  (.cache/p0-06-verified-active-scope.log). The E2E case checks simultaneous
  scope assignments for one principal's separate sessions, denial for missing,
  malformed, unassigned or revoked scope, and no credential use on denial.
  Independent review approved exact a1f6cf1 for the verified scope boundary.
  Candidate 6fdc26b mounts the existing `/api/v1/exports/{id}/download` in
  Management for Commerce-owned order CSVs only, off by default. The opaque
  `order-csv-` reference uses the existing durable job number. Numeric legacy
  IDs and other owner references do not route to Commerce. Commerce checks
  the scoped job number exactly, preserves the numeric internal path and only
  opens a completed file. Public GET streams the verified byte count with a
  fixed attachment name and no-store. HEAD verifies the same permission and
  remote length and sends no body. No schema or frozen contract change.
  The runtime/architecture 11 and Management/client 7 checks passed with
  zero failures/errors/skips in .cache/p0-06-order-reference-download.log.
  The final dual-app E2E case passed in .cache/p0-06-order-reference-download-final.log.
  Actual public HTTP covered the default-disabled route in Management startup,
  enabled GET/HEAD, view-only and missing scope denial before credential use,
  ignored request tenant header, cross-tenant/Maison 404, pending 409 and
  rejection of numeric/uppercase references. Interrupted delivery sent a
  valid partial CSV then raised an I/O error at the client.
  Independent review approved exact 6fdc26b for the routed download slice.
  Candidate ba20f2a mounts the frozen Data Center task list and the
  Commerce order CSV detail under `/admin/api/v1/imports/exports/tasks`.
  Both use the verified active scope and report-view permission, and require
  the contract's ADMIN channel. Order detail uses the same opaque reference
  as download and returns the standard Result envelope. The EXPORT list
  is enabled only for scopes explicitly configured as fully covered by the
  order CSV owner in `ce.order-export.public-metadata.complete-export-scopes`.
  For incomplete export scope coverage, IMPORT or omitted type, return 503
  without asking for credentials or returning a partial list. The public
  routes default off through `ce.order-export.public-metadata.enabled`.
  The list returns the standard page envelope, applies actual creation-time
  sorting with a deterministic ID tie-breaker and derives counts from the same
  scoped snapshot. Published download paths use opaque IDs and are omitted
  for unfinished jobs or a disabled download capability. No storage handles,
  database IDs or filters are serialized to the public API.
  Commerce startup and ownership 11, Management startup and client 7 and
  dual-app HTTP E2E 1 passed, zero failures/errors/skips
  (.cache/p0-06-public-task-metadata.log). Verified asc/desc ordering across
  divergent timestamps and IDs, pagination counts, completed/pending links,
  cross-tenant/Maison denial, no delegation on refusal, channel validation,
  missing ownership coverage, and default disabled routing. The old numeric
  internal metadata route and download checks remain covered.
  Independent review approved exact ba20f2a for the scoped metadata slice.
  Local composition candidate 8714880 wires the Data Center order CSV submit
  at `/admin/api/v1/exports` to transactional command receipts. Management
  verifies the operator's current full-scope assignment and report-export
  permission before acquiring a capability-specific service credential. Commerce
  checks its configured submit grant and the signed operator and exact four-part
  scope before admission. The verified operator has its own receipt namespace
  within the service principal. The original direct and checkout receipt keys
  are preserved. A replay returns the original opaque order CSV task reference.
  The receipt makes no claim that the asynchronous file already exists.
  `ce.order-export.public-submit.enabled` in Management and
  `ce.order-export.submit.enabled` in Commerce default off. The existing six
  CSV fields are selectable in requested order. Selection is persisted with the
  filter and included in the idempotency request identity. Custom-column jobs
  use pending/running states excluded by pre-projection workers, so a mixed
  rollout cannot silently substitute default columns. Public status semantics
  and default-column persisted state, filter shape and receipt digest are
  preserved. No SQL migration or frozen contract change.
  Final Commerce runtime 10, identity 6, Management runtime 4 and actual
  dual-app E2E 1 passed, zero failures/errors/skips
  (.cache/p0-06-delegated-export-submit-final.log). The HTTP fixture verifies
  same-operator concurrent replay, independent same-key peers, changed-filter
  and column conflicts, tiered denial before writes, and truthful scoped
  registration. A real Worker verifies selected columns and the old claim
  predicate excludes both custom admission and active-lease paths. The initial
  broad run (.cache/p0-06-delegated-export-submit.log) passed 49 checks,
  including checkout/process replay, but the live edit of the E2E assertion
  paired it with pre-mixed-version compiled code, and the new status count
  failed. Recompilation and the final focused run verified the exact candidate.
  Independent review approved exact 8714880 for the scoped submit and worker
  compatibility slice, with checkout and direct receipt behavior preserved.
  Scoped imports, mixed lists, other export owners and OSS delivery remain open.
  Actual IAM scope-claim mapping and submit-token provisioning are deployment
  inputs. The original 8714880 remains in the mixed local composition.
  Independent P0-06 candidate 4bc05df on codex/p0-06-admission keeps
  the reviewed 15346c7 scoped export receipt and the same V29 SQL,
  without requiring checkout admission or Inbox migrations. Merge d228dcb
  brings the common receipt over with no manual changes. Port 417513a applies
  the export-only route using the existing explicit requested tenant in the
  verifier and the existing Download fixture signature. The verified payment
  owner remains at V6, Integration at V4 and Management at V5. Update the
  existing Outbox regression to the exact owner counts; the old history
  prefixes and quarantine assertions remain in force. Independent review
  approved the scope and exact port. Across the independent candidate,
  real MySQL migration 26, Commerce ORM 5, Payment runtime 9, Commerce
  runtime and ownership 12, Management runtime 4 and the actual export E2E
  1 passed (57 distinct cases), zero failures/errors/skips. The combined
  HTTP test still exercises independent operators, exact seller scope,
  durable same-key replay and selected export columns. Log
  .cache/p0-06-independent-admission.log. This releases the export
  regression from the mixed candidate; remaining P0-06 acceptance and
  integration checks still apply.
  Candidate rehearsal 4469daf combines the independent admission branch
  with the integrated P0-08 baseline 48dd701. The one E2E POM conflict
  preserves Commerce, Integration and Management as test-only dependencies.
  Commerce startup and ownership 12, Integration startup 3, Management
  startup 4 and the actual OMS and export E2Es 2 passed (21 total), zero
  failures/errors/skips. Log .cache/p0-06-current-baseline-rehearsal.log.
  Independent review approved the exact merge resolution. This verifies
  joint execution in the current baseline. P0-06 scope
  remains open. The legacy Admin order detail still loads by raw ID,
  and its list relies on post-query legacy channel filtering. The new
  Management runtime does not register that controller.
  Browser session isolation 0d90557 gives each observed authentication
  session a fresh query client and application state. Credentials and request
  revision come from the same snapshot. Cross-tab replacements and sign-out
  discard the original cached work. Late success or denial from the original
  session cannot populate the replacement session or clear its credentials.
  The original code retained the old row in the same-operator test; candidate
  224b155 accepted a late successful response when credentials changed while
  marking the request. Both controls fail on their respective old revisions
  and pass at 0d90557. Logs .cache/p0-06-session-cache-negative.log and
  .cache/p0-06-session-overlap-negative.log. Exact Chromium smoke suite 21,
  including both controls and 11 setup cases, passed. Production build,
  contract drift and catalog tests 8 passed. Logs
  .cache/p0-06-session-cache-{build,final}.log. Browser controls use synthetic
  sessions and responses; backend authorization and tenant isolation require
  their own acceptance evidence. The independently approved exact browser
  patch fast-forwarded into codex/ce-integration.
  Admin order-read candidate c1b5255 wires the existing Management list and
  detail routes to Commerce as order owner. Both sides default disabled.
  Management verifies the current operator, order-view permission, exact
  selling assignment and channels before requesting an order-read service
  credential. Commerce validates a separate service grant, selects orders
  with all four persisted ownership fields and applies channel exactness in
  the database before counts, paging and detail. The detail's order, items
  and status history share a read-only snapshot. Unclaimed, deleted and
  out-of-scope orders stay hidden. The initial 17 real-runtime, architecture
  and E2E checks passed (.cache/p0-06-admin-order-first.log); independent
  review identified missing ADMIN header enforcement and pagination/sort
  compatibility.
  Candidate 0474759 narrows read grants by any verified store restrictions,
  using exact case-sensitive predicates. Synthetic separate operator roles,
  scope and store/channel denials, owner regression and three E2Es passed
  (22 checks). Log .cache/p0-06-admin-order-store-controls.log.
  Follow-up 1aff3ca requires ADMIN on both public aliases, sends it from the
  console, accepts a page size through 200 and validates createdAt sorting.
  It serves the contract page fields on the canonical route while the
  console retains its legacy envelope and default page size. No new
  production database dependency crosses the application boundary.
  Final backend checks pass 17 (Commerce 10, architecture 2, Management 4,
  actual admin-order E2E 1), zero failures/errors/skips. The E2E verifies
  missing and wrong ADMIN channels and unsupported paging/sorting are
  refused before delegation, bidirectional date ordering with a stable
  ID tie-breaker, correct tenant-scoped totals and fail-closed outage.
  Log .cache/p0-06-admin-order-contract-final.log. Test-only b840c3c
  proves actual console list and detail requests carry ADMIN in Chromium.
  Browser smoke 22 and both JUnit suite checks passed; catalog 8, drift,
  production build and local secret scan passed. Logs
  .cache/p0-06-admin-order-console-{build,smoke}.log and
  .cache/p0-06-admin-order-contract-secrets-retry.log. Independent review
  approved the exact store, contract and browser candidate deltas.
  The candidate is a Commerce-owned read slice. OC aggregation of Payment,
  logistics and Saga, ES projection wiring, actual IAM grants and the
  legacy route cutover remain separate evidence. Candidate b840c3c
  is retained in codex/p0-06-admin-order-contract.
  Management candidate 018079b in codex/p0-06-configuration-draft-http
  adds a default-disabled internal draft API with list, detail, create and
  version-checked update. It derives tenant and Maison from the verified
  active operator session and requires exact draft assignment and role
  permission. The existing schema version column is used under a row lock.
  Duplicate scoped keys and stale updates return 409. The local JDK17 run
  passed 18 checks with zero failures, errors or skips (Admin authorization
  11, configuration schema 2, real MySQL/RabbitMQ Management runtime 5).
  The HTTP check covers three owner scopes, historical unclaimed data,
  view-only roles, malformed versions, unchanged effective configuration
  routing, and concurrent writes with one persisted winner at version 1.
  Log .cache/p0-06-configuration-draft-final.log. Independent review approved
  exact 018079b9b88b79921bb3a7fb1bef9748c7c74cba for this internal slice.
  The test verifier and draft grants use loopback fixture identities. Keep
  the route disabled until authoritative assignments are wired. Public
  effective configuration and D-07 validation, approval, release and rollback
  remain separate work. Continue the protected entrypoint checks and verify
  the candidate composition before requesting the P0-06 integration gate.
  Local rehearsal 369f17c in codex/p0-06-order-configuration-composition
  merges reviewed draft/admin-read candidate 018079b and the earlier
  checkout/export/Inbox rehearsal 8714880. The shared identity verifier
  matches the checkout parent. Its SQL is byte-identical to 8714880 and
  all 53 SQL files in 018079b retain their bytes. Independent review
  approved the exact merge. The first runtime run passed 65 physical
  migration, 25 Inbox and 2 Integration schema checks. Two Payment schema
  assertions still counted the prior chain despite MySQL applying V7.
  Test-only 8d62e9b updates the exact Payment V7 and Management V6 migration
  counts and retains the earlier upgrade prefixes and data/history checks.
  Independent review approved exact 8d62e9b57d72a2edbfc87beef30c3f01fcc44b9.
  Preserve .cache/p0-06-order-configuration-composition-runtime.log.
  Corrected rerun passed 84 cases without failures, errors or skips
  (12 application schemas, 9 Payment, 45 Commerce, 10 Integration,
  5 Management and 3 cross-application HTTP scenarios). The admin order
  and export calls retain tenant isolation, and the fixture OMS flow
  resolves a lost response by querying the original operation without
  dispatching it again. The checkout fixture also replays the original
  order after a real post-commit process exit. Commands use the local JDK17,
  disposable MySQL/RabbitMQ/Elasticsearch and Maven profile ce-e2e.
  Log .cache/p0-06-order-configuration-composition-final.log. Keep this
  composition local. Verify the remaining protected paths and deployment
  grants before P0-06 integration. Trusted checkout inputs and cutover
  of the legacy Order write path still block the W1 regression gate.
  Management candidate 84e8d4e in codex/p0-06-management-operator-assignments
  supplies exact deployment grants for the existing draft, order-read
  and order-export authorization ports. Use
  `ce.management.operator-assignments.<capability>.enabled=true` to select
  a deployment source separately for `drafts`, `order-read` or `order-export`.
  Under that prefix, each `grants[n]` requires `subject`, `tenant` and
  `maison`. Order capabilities also require `market` and `seller`. Entries
  use the online admin verifier's exact subject from its single configured
  issuer. Role permissions, active scope and existing downstream grant checks
  still run on each request. The configured snapshot loads at startup;
  coordinate assignment replacement with a verifier authority change and
  restart to apply updates. Route flags and service credentials are separate.
  Missing, malformed or duplicate rows make that capability's source
  unavailable without granting partial access. Independent review approved
  exact 84e8d4e6983193b2119d9170f424840a31f7ffc7. The JDK17/container run
  passed 22 tests without failures, errors or skips (9 Admin identity, 6
  assignment bindings, 5 Management startup/runtime, 2 two-application
  HTTP tests). Order and draft HTTP use configured grants and real MySQL;
  cross-capability reuse and an unassigned sys_admin are refused. Export
  exercises the existing dynamic test source plus the deployment binder
  in the dedicated binding tests. Log
  .cache/p0-06-management-operator-assignments-first.log. Actual IAM and
  credentials, grant rollout and the remaining protected paths stay open.
  Credential candidate d0d2123 in codex/p0-06-management-commerce-credentials
  supplies the existing order-read, export-metadata and export-download
  credential ports from opt-in deployment files. Set
  `ce.management.commerce-credentials.<capability>.enabled=true` for each
  selected source. Each `bindings[n]` requires `tenant`, `maison`, `market`,
  `seller` and an absolute `token-file` path. The platform must mount a
  read-only file with a currently valid compact signed service JWT issued
  for the appropriate Commerce service grant. Replace file contents or the
  projected symlink atomically when rotating the token. Binding changes
  require restart. File removal, invalid content and expiry stop access
  for that exact scope. Commerce still verifies issuer, audience, subject,
  token status and the capability grant. Operator-bound submit tokens
  require a separate trusted delegation source. No routes are enabled by
  selecting a credential source.
  Independent review approved exact d0d2123f6f21d39e99f82e8e9f10795033d47fcf.
  The JDK17 run passed 23 tests with zero failures, errors or skips (6
  Commerce identity, 15 Management, 2 real cross-application scenarios).
  MySQL/RabbitMQ HTTP verification passed order reads and export metadata
  and downloads with distinct mounted fixture JWTs, wrong-tenant and wrong-
  capability tokens, missing files and restoration on rotation. Dedicated
  binding checks cover malformed and expired files, atomic symlink replacement
  and scope isolation. Log .cache/p0-06-management-commerce-credentials-first.log.
  Actual deployment token issuance/rotation, the submit delegation source,
  and the remaining protected entrypoints are still open.
  Payment read candidate bd29599 in codex/p0-06-payment-scoped-read adds
  private, default-off payment/refund list and by-number reads to Payment.
  `ce.payment.internal-read.enabled=true` opts in. Configure a dedicated
  service audience with `authority.issuer`, `authority.audience`,
  `authority.verifier-url`, `authority.public-jwks-file` and explicit
  `grants[n]` entries with `subject`, `tenant`, `maison`, `market`, `seller`.
  Payment loads authority, public JWKS and grants at startup.
  Payment checks the signature and single audience, then the signed
  `tenant_id`, exact scope grant and the active subject online. Queries use
  the existing owner repositories and original payment ownership for refunds.
  Payloads omit PSP references, merchant configuration and pay-by-link
  tokens. This candidate keeps the public payment contract outside the
  private read routes. Management aggregation and payment commands have
  separate entrypoint acceptance.
  Local JDK17 verification passed 25 cases without failures, errors or
  skips (7 Payment migrations, 2 online verification transport, 5 Payment
  schema, 11 Payment runtime). Real MySQL/RabbitMQ HTTP exercises duplicate
  business numbers across tenants with a shared merchant, pagination counts,
  neighbor-scope and unowned row refusal, and default-off, missing authority,
  wrong/multiple audiences, revocation and verifier outage. Log
  .cache/p0-06-payment-scoped-read-first.log. Independent review approved
  exact bd29599cb53b21ea9281e868f0c0f30f1c66831e. The verifier and credentials
  are synthetic local fixtures. Continue consumer-side authorization and
  order-detail composition in Management, and keep actual Payment identity
  provisioning and protected write paths open.
  Order/payment composition candidate 5277638 in codex/p0-06-order-payment-detail
  implements the payment portion of OC-ORD-02. Management obtains the scoped
  Commerce order before requesting payments. An operator needs both
  `oc:payment:view` and a separate exact `order-payment` assignment. The
  optional section uses `ce.admin-order-payment.enabled` and `payment-origin`
  plus opt-in `ce.management.payment-credentials.order-read` file bindings.
  Configure `ce.payment.internal-read.grants[n].order-only=true` for the
  receiving service grant. It grants only the order association route;
  standalone read grants retain their original list/detail access.
  Payment matches the immutable scope and both the Commerce ID and exact
  order number. Number-only or unclaimed rows remain outside the association.
  Refunds follow the selected original Payment rows. The bounded response
  and returned association are checked before serialization. Unavailable
  Payment retains the core order with `payment.status=UNAVAILABLE` for an
  authorized operator, and a disabled or unauthorized section is omitted.
  Initial Payment owner regression passed 11. First combined run passed
  Payment schema 5, Payment runtime 11 and Management source checks 10. Its
  Management RabbitMQ container failed to report startup within 60 seconds,
  so it did not reach E2E. Log .cache/p0-06-order-payment-detail-first.log.
  Rerun b61b3bb passed Payment schema 5, Payment runtime 11, Management 15
  and export E2E 1. The real order/payment call exposed a Spring Data JPQL
  rewrite error when executing the collation expression. Log
  .cache/p0-06-order-payment-detail-final.log. The parameterized MySQL query
  executed in e69371e but the cross-entity repository return conversion failed
  (.cache/p0-06-order-payment-detail-mysql.log). Candidate 5277638 maps the
  explicitly selected fields with Payment's JDBC template in the same
  read-only transaction. Exact collation, owner/order predicates, SQL limit
  and the original refund association stay enforced. The E2E asserts the
  Payment owner response directly before exercising Management composition.
  Independent review approved exact 5277638d395eb9f5c04167e36d25ae240b44f284.
  The three-application E2E passed with no failures, errors or skips in
  .cache/p0-06-order-payment-detail-jdbc.log. It verifies exact owner rows,
  cross-tenant same numbers and duplicate order links, case-sensitive number,
  missing owner and number-only filtering, opposite capability denial,
  non-null paid timestamp, empty success, and 201-row and stopped-Payment
  degradation while retaining the core order. The candidate's secret scan
  reports zero findings (.cache/p0-06-order-payment-detail-secrets-final.log).
  Exact candidate Payment runtime regression also passed 11 with no failures,
  errors or skips (.cache/p0-06-order-payment-owner-verified.log).
  Payment commands, actual IAM enrollment, legacy number-only reconciliation,
  and the logistics/Saga parts of OC-ORD-02 remain open.
  Order/Saga candidate 30ab29e in codex/p0-06-order-saga-detail adds Commerce
  V32 with composite foreign keys to both existing owners. A Saga can belong
  to only one order, and both owners must have the exact same selling scope.
  No historical links are inferred. The internal `saveNewOrderInstance` port
  requires verified service scope, confirms the owned order, and commits the
  Saga, owner snapshot and order link together. Actual checkout workflow
  admission remains a separate task.
  `ce.admin-order-read.saga-enabled=true` opts into the Saga part of
  OC-ORD-02 after the existing Commerce order owner/channel/store check.
  The snapshot includes workflow/step status, timing and the dry-run flag, with no raw
  runtime payload, lock data or step error message. The bounded query runs
  within the original order read transaction. The Saga section reports
  unavailable when the projection exceeds its capacity or its data cannot be
  read. V32 indexes the step lookup by instance and step order. The initial
  reviewed c4beb03 passed 57 checks (28 physical migrations, 18 owner schema,
  10 Commerce runtime and 1 three-application E2E) without failures, errors
  or skips. Log .cache/p0-06-order-saga-detail-first.log. The follow-up keeps
  V1–V31 unchanged and adds to the same unpublished V32.
  Independent review approved exact 30ab29e04d9c72930dec0093277d987b2cf72b18.
  The exact follow-up passed V31 prefix upgrade, linked-Saga admission and
  rollback, and three-application HTTP with zero failures, errors or skips.
  The fixture verifies real versus dry-run traces, excludes ambiguous links
  and raw execution fields, and temporarily removes the projection table
  from the disposable database. The main order stays available while its
  Saga section is unavailable and the section recovers after restoration.
  Logs .cache/p0-06-order-saga-detail-final.log and
  .cache/p0-06-order-saga-detail-secrets-final.log (zero findings).
  Keep actual workflow admission, legacy reconciliation and logistics open.
  Order/logistics candidate 4a87251 in codex/p0-06-order-logistics-detail
  adds Commerce V33 for observed shipment facts. The owner FK includes
  the internal order ID and all four selling scope fields. CE accepts the
  bounded `SHIPPED` and `DELIVERED` observations at its private order
  endpoint with `ce.order-logistics.ingress.enabled=true` and the exact
  audience/subject and scope in
  `ce.order-logistics.ingress.grants` are verified. The order number must
  also match the owned order exactly. Retry uses tenant, verified provider
  principal and UUIDv7 event ID; changed facts return a conflict. Read is
  independently enabled via `ce.admin-order-read.logistics-enabled` and
  shares the normal visible order checks and read transaction. Distinguish
  no observations from lookup unavailability and actual observed events.
  This is a CE projection of observations. Order lifecycle and carrier
  operations stay with their owner workflows. Legacy events require trusted
  scope attribution before ingestion. Linking live provider ingress remains
  open. First run dd2c9d6 confirmed
  MySQL rejected the named status CHECK with 3819. The fixture expected a
  different Spring exception, so its reactor did not reach E2E. Preserve
  .cache/p0-06-order-logistics-detail-first.log. Test-only 4a87251 asserts the
  exact MySQL code and named constraint and tests real lookup failure and
  recovery in a disposable Commerce database. Independent review approved
  exact dd2c9d6256c256d473d243d91bc891e1ace9d6dc and
  4a872517781d1f7a62029a3f9d0afcb363201054.
  Final JDK17 run passed 30 cases (19 physical/ORM migrations, 10 Commerce
  runtime, 1 Commerce/Management/Payment E2E) with zero failures, errors or
  skips. The three-app fixture tests 12 concurrent retries retaining one fact,
  duplicate conflicts, distinct tenant observations for same numbers, event
  time ordering, and lookup failure/restoration with the core order intact.
  Logs .cache/p0-06-order-logistics-detail-final.log and
  .cache/p0-06-order-logistics-detail-secrets-final.log (zero findings).
  Keep P0-06 in progress.
- P0-11 checkout cart groundwork is in
  ce-p0-11-checkout-cart-split/codex/p0-11-checkout-cart-split, based on the
  composed P0-06 candidate 4a87251. The internal command takes selected line
  IDs, quantities and expected versions. One transaction locks the owned
  master and its lines, stores the child and matching ownership, records
  both physical line IDs and the allocated quantity, and advances the master
  line version. It preserves existing item prices and rewrites attached
  service references. Ordinary lines can split partially. Attached groups
  must allocate in full together until an allocation rule is approved.
  Missing or malformed prices are refused before a write. Existing
  transactions flush pending changes before the scope/buyer lock and refresh
  the master state under a write lock. Registered buyers require an explicit
  trusted customer mapping. Guest checkout retains the verified guest owner.
  Commerce V34 is additive, preserves V1–V33 and leaves historical lineage
  unresolved.
  The original broad run found premature Cart test cleanup after adding
  the foreign keys. The follow-up removed the duplicate early drop, with
  both Cart schema tests passing. The new stale-master regression failed in
  fdb2a2a because a cart checked out by another committed transaction could
  still split. Preserve .cache/p0-11-checkout-cart-split-verification.log
  and .cache/p0-11-checkout-cart-split-final.log.
  Independent review approved exact 754daaeb0dbc76da1ca0270878ffd8c1de0f9c0e
  for the internal scope. The fixed checkout case passed with stale status,
  stale stock hold, in-transaction buyer change, quantity contention, batch
  rollback and attached-line controls. The same broader run passed eight
  physical/ORM schema cases and ten runtime cases. A separate RabbitMQ
  Outbox startup assertion returned no message and blocked the E2E module.
  Preserve .cache/p0-11-checkout-cart-split-current-read.log. Unchanged
  exact-candidate retry passed checkout and the Outbox startup assertion
  (2/2), then the three-application Admin order E2E (1/1), with zero failures,
  errors or skips. Together the two runs provide 20 passing distinct cases,
  including 8 schema, 11 Commerce runtime and 1 E2E. Retry log
  .cache/p0-11-checkout-cart-split-remaining.log. The same candidate has zero
  secret findings and passed the harness checks. Leave the candidate on its
  task branch and retain P0-11 pending.
  Public split idempotency, the deployed customer assignment, supported cart
  actions and the separate P0-12 authoritative quote remain open. Keep the
  W1 duplicate-order regression and original P0-11 dependencies open.
- P0-12 quote groundwork is in ce-p0-12-checkout-quote/codex/p0-12-checkout-quote,
  based on reviewed P0-11 candidate 754daae. Commerce V35 adds immutable quote
  facts with a full scope foreign key. The store requires an existing
  checkout transaction, pins the cart and physical lineage line
  versions, and checks expiry using the Commerce database clock. The snapshot
  records price source/version, applied rounding mode and exact unit prices
  and adjustments. Negative payable amounts and values that Order or Payment
  would silently round or overflow are rejected. The preserved cart's
  provisional amount cannot supply the quote total.
  Independent review approved exact 6c253e034fa91b59cc4348680d0031117207b51d
  for the internal scope. The exact JDK17 run passed 65 selected cases
  without failures, errors or skips: 31 physical migrations, 18 module
  schema cases, 3 quote unit cases, 12 Commerce runtime cases including the
  quote store, and 1 three-application Admin E2E. The quote fixture checks
  DB expiry, cart retention, tenant and seller separation, changed line and
  cart versions, missing lineage, and transaction rollback. The initial
  run passed the V34-to-V35 upgrade and then failed test compilation due
  to an ambiguous AssertJ overload, corrected before the exact candidate.
  Logs .cache/p0-12-checkout-quote-first.log and
  .cache/p0-12-checkout-quote-regression.log. Secret scan zero findings and
  the candidate harness passed. Preserve the candidate on its task branch.
  Production price authority and selection, buyer delegation, the link from
  accepted order to quote, Payment amount and risk outcomes remain open.
  Leave P0-12 pending with its original dependencies and the W1 live
  duplicate-order acceptance failure open.
  Quoted-order follow-up is in ce-p0-12-quoted-order/codex/p0-12-quoted-order,
  based on 6c253e0. The opt-in Commerce POST /api/v1/orders now requires the
  authorized authority's persisted quote ID. Inside the existing idempotency
  transaction it reads the exact scoped cart and quote, overwrites the draft's
  amount/currency with quote amounts, writes priced order lines, consumes the
  checkout, records the relationship and completes the order Outbox receipt.
  Commerce V36 keeps existing orders and quotes and links only new quoted
  orders with exact order, cart, quote and selling scope foreign keys. A
  checkout can back only one order. A stale or expired quote returns
  409/DC-ORD-006 while leaving the cart available for repricing.
  The initial six focused cases passed with real MySQL/RabbitMQ. They include
  six simultaneous HTTP requests with one idempotency key, expiry and
  transaction rollback, default-denied activation, and a real server process
  exit after commit with replay after restart.
  Log .cache/p0-12-quoted-order-first.log.
  Independent review identified a prior committed-response compatibility
  risk. The follow-up retains the existing HTTP digest and adds recovery
  coverage for a prior committed receipt, including revocation and changed
  body controls. It does not infer a quote for older accepted rows.
  Independent review approved exact 1f170a305bfcc286ea3ef1ea10228437ae30695c
  for this Commerce slice. The exact JDK17 run passed all 86 selected
  checks with zero failures, errors or skips: 32 physical migrations, 18
  schema, 35 Commerce unit/runtime and 1 three-application Admin order E2E.
  All five real HTTP cases executed, including cross-version replay. Log
  .cache/p0-12-quoted-order-regression.log. The task-branch harness
  passed, the Order re-quote 409 response retained the standard Error schema
  reference, and the exact secret scan found zero findings.
  The approved test authority remains synthetic. Production delegated
  authority, approved price selection, Payment and risk, and activation on the
  legacy route remain open. The original W1 duplicate-write gate is still open.
- P0-12 legacy confirmation risk follow-up is in
  ce-p0-12-order-risk/codex/p0-12-order-risk, based on integration 99aa1da.
  A valid REJECT commits the cancellation, risk decision and existing Outbox
  event before the transport reports the rejection. Reading the already
  rejected result produces no second event. REVIEW retains the draft with
  its real review decision, and an unavailable or unrecognized RPC response
  leaves it untouched. Only explicit PASS confirms. Confirmation publishes
  its Search update after commit. HTTP distinguishes review/rejection (422)
  from an unavailable decision (503); gRPC distinguishes failed precondition
  from unavailable. The first regression attempt hit Mockito Byte Buddy
  attachment errors. Preserve .cache/p0-12-order-risk-first.log.
  The resumed agent-assisted JVM run finished on exact reviewed candidate
  93e3d2e07fbfd0bac8364c7d295eadae988cb75f. The six real HTTP and risk gRPC
  fixture cases passed, including rollback when cancellation Outbox storage
  fails. Five contract, twenty unit, two MVC and three other legacy HTTP
  checks passed. The only failure in 37 executed checks was the unchanged
  OrderIntegrationTest.shouldEnforceIdempotency. The two requests returned
  different order numbers. No errors or skips. Preserve the red aggregate
  gate in .cache/p0-12-order-risk-regression.log. The task stays pending.
  Payment amount, canonical runtime/authority and legacy write cutover remain
  open. Resume the P0-07 call chain from the task ledger and Git diff after
  the High reminder. The legacy controller reads Idempotency-Key but drops it
  when dispatching creation. Avoid routing it to a globally scoped legacy
  lookup. Keep the original scoped, concurrent and crash/replay gates.
- P0-07 groundwork uses ce-p0-07/codex/p0-07, stacked on the independently
  reviewed P0-06 candidate 7b8d764 to test a real example command. The
  P0-06 integration prerequisite is unchanged. The Commerce V29 receipt is
  branch-local and unpublished. P0-10 also tentatively targets Commerce V29.
  Preserve whichever is integrated first and assign the second unpublished
  migration the next free Commerce version before prefix verification.
  The first migration run failed because the new table was absent from the
  manifest's strict table inventory and fixture reset lists
  (.cache/p0-07-local-receipt-runtime.log). The corrected rerun passed all
  20 composition controls and the Cart/Catalog/Contact/Engagement/Operations
  schema suites. It exposed the Saga ORM fixture's still-explicit V28 table
  inventory; that assertion now requires the real V29 schema. Preserve
  .cache/p0-07-local-receipt-final.log.
  Candidate 15346c7 keys the Commerce local-command receipt by exact tenant,
  verified issuer/audience/kind/subject, operation and UUIDv7 key. The
  versioned request digest covers the full selling scope and typed filters.
  The receipt and real export admission share one database transaction.
  MySQL verifies 100 simultaneous requests create one job/receipt, case
  variants of the UUID replay the original ID, payload changes conflict,
  tenant and service-subject keys are independent, and failed admission
  rolls back the receipt. A lost acknowledgement after actual commit
  replays the job on a restarted API without an artifact binding. An
  incomplete stored receipt refuses re-execution. Only the local immutable
  job ID is replayed by this slice.
  Targeted verification is 50 passing cases across the two corrected logs:
  20 migration composition, 13 other legacy application schema cases,
  5 Saga schema and 12 Commerce runtime/architecture. The final two suites
  are in .cache/p0-07-local-receipt-saga-runtime.log. The first 33 results
  precede the test-only Saga assertion correction. No failures, errors or
  skips in the named accepted suites. Independent review approved exact
  15346c7 for the local command receipt and additive migration.
  The actual checkout HTTP command still needs the verified tenant/actor
  and request digest before applying the receipt. The old Order handler
  calls Search synchronously and its optional raw key is global. Keep that
  actual W1 regression open. Real checkout process termination, unified
  legacy aspects and external UNKNOWN handling remain open.
  The existing P0-10 OrderAcceptanceCommand (8367575) already atomically
  writes the owned order and its projection event, returning order ID,
  version and projection event ID. Reuse this accepted-order boundary
  when coordinating branch integration and verify the original result can
  be replayed through the real request path.
  The frozen POST /api/v1/orders requires cartId and shippingAddress. The
  older controller instead accepts caller-supplied customer and amount
  fields, so its body cannot supply the production command or trusted
  request digest. P0-07 owns the transaction/transport receipt and P0-11/12
  own the cart lineage, trusted quote and final typed checkout behavior.
  Rehearsal worktree ce-order-command-composition combines local candidates
  15346c7 (including P0-06 base 7b8d764) and 6d15d79. Resolved 12 files.
  Keep the verified P0-06 and P0-07 SQL prefix unchanged, and move the
  unpublished P0-10 Inbox SQL to Commerce V30, Payment V7 and Management
  V6 for this combination. Integration V5 remains unchanged. Compare each
  relocated file byte-for-byte and run strict physical prefix upgrades.
  This worktree is an isolated composition rehearsal, with task integration
  and the public checkout acceptance gates still open.
  Local merge 1c01730 retains both original parent commits. All 44 earlier
  owner SQL files and the four Inbox SQL bodies were byte-identical. The
  composed revision passed 103 focused cases: 58 physical migration, 5
  Commerce ORM schema, 9 Payment, 24 Commerce runtime/projection/architecture,
  2 Integration, 4 Management and 1 dual-application E2E, with zero
  failures/errors/skips (.cache/order-command-composition-first.log).
  The same revision then passed all 9 real Search Worker tests and all 3
  replay configuration tests, zero failures/errors/skips
  (.cache/order-command-composition-search.log). Tests include recovery
  after a Search outage, restoration of RabbitMQ retry routing, controlled
  replay after retry exhaustion, and independent order availability when
  replay grants are invalid. Independent review approved exact 1c01730 for
  conflict resolution, role wiring and migration composition.
  This verified compatibility of the receipt and accepted-order boundary in
  one application, including their separate runtime tests. The real order
  command still needs to persist and replay its whole original result
  (ID, version, projection event ID) inside the same transaction as its
  order write and Outbox row. Keep public checkout and W1 duplicate-order
  acceptance open until the actual authorized request path is exercised.
  Follow-up on ce-order-command-composition connects the order acceptance
  command to the same receipt lock and persists its original ID, version
  and projection event ID with the order, ownership and Outbox write.
  Order replays still require the exact verified actor and an active
  selling-scope assignment. The trusted caller supplies a canonical
  digest and a lazy draft source. The key is checked before accessing that
  source and the stored result does not use current order or Outbox state.
  Additive Commerce V31 keeps V1–V30 SQL byte-identical and preserves V30
  completed export receipts. The initial physical test proved MySQL rejected
  an incomplete order result but expected a different Spring exception class.
  Correction checks the actual MySQL error code and constraint name.
  Preserve the initial failure log .cache/order-acceptance-receipt-first.log.
  Exact candidate 5e5601f passed 72 selected tests with zero failures,
  errors or skips: 27 migration, 18 owner schema and 27 Commerce
  runtime/acceptance/architecture. Log .cache/order-acceptance-receipt-final.log.
  100 concurrent same-key order requests return one receipt from one order,
  ownership row and projection event. Changed content or a distinct assigned
  Maison conflicts; a revoked assignment is refused and a separately
  verified tenant can use the same key independently. A real constraint
  failure during receipt completion rolls back the order, ownership and
  Outbox row. A separate Commerce JVM exits in the transaction afterCommit
  hook before its command returns. The restarted Commerce API returns the
  original ID/version/event ID even after the durable order version moves
  forward, without obtaining a new draft or querying Outbox creation facts.
  Independent review approved exact 5e5601f for the scoped application
  command, durability controls and additive V31.
  This tests an actual Commerce command process exit, not the frozen HTTP
  checkout route. Scope selection, trusted checkout draft/quote and HTTP
  response wiring, UNKNOWN handling and the P0-06 prerequisite stay open.
  Follow-up 0344d96 mounts POST /api/v1/orders in the Commerce API when
  ce.checkout.http.enabled is explicitly set. It chooses the tenant from the
  unique verified SERVICE binding, requires delegated cart/channel/scope
  authorization per request, and performs a scoped Cart read only on new
  admission before the trusted draft source runs in the local transaction.
  The input binds the frozen request fields, rejects duplicate JSON keys
  and malformed shapes, and normalizes field order and numeric representations
  for the receipt digest. Extra client amount fields never enter the draft
  authority. The HTTP result maps the stored order ID and version to the
  OrderEnvelope, leaving the internal projection identifier in the receipt.
  HTTP is disabled by default and returns unavailable if enabled without a
  unique authority. The test uses an explicitly synthetic authorized draft
  and quote, not live pricing. The first test compilation exposed a String
  cart customer number versus Long order fixture mismatch, corrected in the
  fixture (.cache/checkout-http-receipt-first.log).
  No production change after the 35-pass runtime, identity, acceptance and
  architecture run (.cache/checkout-http-receipt-final.log). The final
  18-case OrderProjectionSource run adds actual HTTP post-commit process
  termination (.cache/checkout-http-process-replay.log). Across the two
  runs, 36 distinct selected cases passed with zero failures/errors/skips.
  Real HTTP rejects unauthenticated and cross-scope calls, uses the owning
  case of a duplicated cart number, preserves the trusted fixture amount
  and returns the original 201 for equivalent JSON. When the first HTTP
  server halts after MySQL commit, the client loses its connection. A newly
  started server returns the durable ID and original version with one
  order, one receipt and one Outbox row, without rebuilding a draft.
  Independent review of exact 0344d96 approved the transport and synthetic
  authority slice after the initially interrupted review was resumed.
  Production delegated authority and P0-11/12 cart/quote and full public
  checkout data, the legacy W1 route regression, P0-06 integration and
  external UNKNOWN handling still require completion.
  Local rehearsal merge 375180f combines 0344d96 and de2ce60. The only manual
  merge delta adapts the test storage return type while preserving the
  admission must not open storage assertion. Commerce startup 10, order
  projection and process replay 18, architecture 2, Management/client 7 and
  dual-application export 1 passed with zero failures/errors/skips
  (.cache/p0-06-download-order-composition.log). Independent review approved
  the exact merge delta and confirmed preserved V31, idempotent admission
  and owned download paths. This remains a local rehearsal, not integration.
  Follow-up local merge 35b32de adds the reviewed a1f6cf1 session scope. The
  reviewed merge matches the automatic tree with unchanged Commerce command
  and canonical migration paths. A fresh 38-case scoped run passed, zero
  failures/errors/skips (.cache/p0-06-active-scope-order-composition.log).
  Local merge 22541bb adds the routed download from 6fdc26b without manual
  conflict resolution. Two targeted real-container checks passed with zero
  failures/errors/skips: concurrent export admission with post-commit replay,
  and the routed public HTTP download across both applications. Log
  .cache/p0-06-owned-download-command-composition.log. Independent review
  approved exact 22541bb with command/receipt and migration code preserved.
  Public submission, owner aggregation and W1 legacy write cutover remain open.
  Local merge 14658fa adds ba20f2a without manual conflict resolution.
  Concurrent admission with post-commit replay and the dual-app HTTP task
  query/download E2E both passed, zero failures/errors/skips
  (.cache/p0-06-metadata-command-composition.log). Independent review approved
  the exact local combination with the write command and migration preserved.
- P0-10 candidate 06fbff9 in ce-p0-10 adds transactional dedupe by tenant,
  consumer and event; business state, monotonic aggregate cursor and consumed
  record commit or roll back together. Legacy tenant-null collisions for the
  same historical consumer and event require reconciliation; no inferred
  owner. Commerce V25, Payment V6, Management/Integration V5 and bounded
  Order/Store V3 preserve prior SQL and records. Final real MySQL Inbox tests
  13 passed including concurrent independent processors and consumers.
  Revised six owner migration tests passed; final affected schema/runtime
  checks 55 passed. All zero failures, errors or skips in the corresponding
  suites. Logs ce-p0-10/test-output/p0-10/{final-inbox-multi-instance,
  final-owner-schema-runtime,owner-schema-runtime-fixed}.log. Earlier
  full clean verify passed 148 with original coverage before the final
  replay guard delta. Independent review of 06fbff9 found a P2
  exact-key comparison issue involving trailing spaces in scoped keys.
  Candidate bb26857 preserves distinct opaque Inbox IDs/subjects with
  NO PAD scoped comparisons and requires a real string TenantId. The
  original generated legacy event-ID comparison is preserved. Exact
  delta independently approved. Real Inbox 15 and owner upgrades 6
  passed with zero failures, errors or skips
  (ce-p0-10/test-output/p0-10/inbox-exact-identifiers.log).
  Normal task merge 4de88cd preserves bb26857 and integration 0d45d1e;
  P0-05 Guest remains V25 and unpublished Inbox is V26 with unchanged
  SQL semantics. Clean offline test-compile passed across 62 modules.
  Combined real MySQL/Commerce checks 43 passed with zero failures, errors
  or skips: composition 16, Inbox owner migration 6, Inbox 15, runtime 6.
  Exact merge sequencing independently approved. Log
  ce-p0-10/test-output/p0-10/guest-inbox-4de88cd-combined-test.log.
  Broker candidate 9f51383 exercised confirmed delayed retry, invalid-to-DLQ,
  fixture-controlled replay with original bytes/ID, and retaining the
  source when the handoff is unroutable. Real Rabbit/MySQL plus
  envelope checks 31 passed (broker-ingress-mysql-rabbit.log). Independent
  review found premature ACK when invoked in an ambient transaction and
  dummy-only mandatory publisher validation. 7d91a79 refuses ambient
  transaction delivery before any effect and checks mandatory on the exact
  forwarded message. The actual broker controls retained the source on
  ambient rollback and conditional non-mandatory routing. Exact suite 33
  passed: Rabbit 10, Inbox 15, envelope 8
  (test-output/p0-10/broker-ingress-ack-guards.log). Exact correction
  independently approved. Production producer authority, consumer
  routing and controlled replay plus actual search decoupling (AC3) are open.
  Source candidate 8367575 uses verified Commerce service identity and the
  approved selling scope to persist a new order and its private projection
  source together. The worker checks the exact event ID, origin envelope,
  stored payload and current order ownership before using the snapshot.
  The first run passed Inbox MySQL 15 and Rabbit 10; its projection fixture
  exceeded the existing 32-character order number. The next run reached
  the intended MySQL check failure and exposed an overly specific Spring
  exception assertion. Both failure logs are retained. The final test
  asserts the named database rejection and absence of all transaction rows.
  Final Commerce/MySQL/Rabbit projection tests 12 passed, zero failures,
  errors or skips. See ce-p0-10/test-output/p0-10/order-projection-source-
  {inbox-runtime,verified-caller,rollback-exact}.log. Independent review
  approved exact 8367575 for atomic source persistence and origin validation.
  Restart evidence covers the worker application context. Rabbit evidence
  covers unroutable returns and redelivery.
  Search candidate 06f9cba adds opt-in Commerce Worker materialization and
  a private confirmed Rabbit route. Existing Inbox handlers retain their
  local atomic commit barrier. Search applies exact external versions to
  tenant-qualified document IDs and verifies conflict receipts against durable
  Outbox provenance. Earlier real runs exposed JSON numeric node differences
  and HTTP 409 wrapping in the pinned client. The combined run passed 56
  source/Inbox/Outbox/topology cases. Its outage probe escaped a transient
  shard 503 during recovery. The corrected bounded test continued waiting
  for the actual document and original private delivery. The exact final
  Search run passed 6 real Elasticsearch/MySQL/Rabbit cases. Logs under
  ce-p0-10/test-output/p0-10 are order-search-worker-real-first.log,
  order-search-worker-real-canonical.log, order-search-final-combined-real.log
  and order-search-worker-shard-recovery.log. Independent review held 06f9cba
  for classic TTL/DLX forwarding during target unavailability and for
  accepting a pre-existing Elasticsearch index with asynchronous translog.
  Correction afc94de uses quorum at-least-once dead lettering only for the
  private Search retry queues. Elasticsearch creation explicitly requests
  request translog durability and materialization checks the effective value
  on an existing index. A real RabbitMQ 3.12 outage control removes the retry
  target binding and observes the expired message still retained by the
  quorum queue. After rebinding, the original bytes/ID produce the document
  and the retry queue drains. The real Elasticsearch control switches a
  compatible index to async, confirms rejection with prior data preserved,
  and verifies a successful write after restoring request durability.
  Initial fixture failed on an unavailable CLI field and a transient shard
  probe. Final Search 7 and both baseline topology suites 6 passed, zero
  failures/errors/skips. Logs ce-p0-10/test-output/p0-10/order-search-
  durability-{controls,final}.log. Independent review approved exact afc94de
  for both durability corrections. A private queue created as classic by an
  earlier candidate requires a message-preserving migration before enablement.
  Replay candidate c8691fd accepts a verified service identity with an
  explicit deployment-supplied recovery grant and exact persisted seller
  scope. It reconstructs only the original published order projection from
  the Commerce Outbox and confirms delivery to the named private queue. The
  stored publication receipt and original dead letter are preserved. The
  API shares the existing publisher configuration and Worker still owns
  scheduled relay. Initial real test reached retry exhaustion and exposed
  missing API publisher confirmation wiring. It is preserved in
  ce-p0-10/test-output/p0-10/order-search-controlled-replay-target.log.
  After correction, Commerce startup 6 and real exhaustion/replay 1 passed,
  zero failures/errors/skips. The live broker returned an ACK plus mandatory
  return when the queue was absent. After restoration, the exact original ID
  and bytes reached the index. Log order-search-controlled-replay-runtime.log.
  Exact c8691fd passed independent review for the private replay command.
  The combined run passed all 74 selected cases with zero failures, errors or
  skips. Common-event 44 covers Inbox, Outbox and topology. Commerce 30 covers
  real Search, source/role startup and architecture. Log
  ce-p0-10/test-output/p0-10/order-search-controlled-replay-final.log.
  Candidate 6d15d79 wires an opt-in Commerce API grant table from configuration.
  The verifier returns the audience from the one matching trusted binding.
  A replay grant matches issuer, audience, service subject and the full
  tenant/Maison/market/seller scope. Missing or invalid optional grants make
  replay unavailable without preventing order acceptance. Commerce startup 6,
  verifier 6, grant configuration 3 and real RabbitMQ/MySQL/Elasticsearch 2
  passed, zero failures, errors or skips. The real runs refuse another valid
  audience for the same issuer and principal and confirm an order persists
  when configured replay has no grants. Log ce-p0-10/test-output/p0-10/
  order-search-configured-replay-final.log. Independent review approved
  exact 6d15d79 for this internal configuration and recovery slice.
  The frozen management route requires an authorized queue mutation permission
  and the approved Idempotency-Key semantics. The existing ic:queue:view
  permission covers listing. Keep public replay disabled until the permission,
  P0-07 request idempotency and safe service delegation/transport are wired.
  Actual deployment grant assignments and versioned integration remain open.
  Keep the existing task dependencies.

- Re-ran the existing W1 OpenAPI lint with fail-on-warn on c9b9938.
  Current result is 1,735 warnings, zero errors, exit 1
  (.cache/w1-current-spectral.json). The two remaining Money and paging
  findings are the frozen Catalog Price schema (both fields optional) and
  GET /api/v1/addresses (no page/size/sort). The legacy Catalog uses a
  scalar price and legacy Address does not expose the contract's root GET.
  Match contracts to verified supported behavior before editing the public
  shapes. Keep the original failure, rules and threshold in force.

- P0-09 candidate49f18ac implements immutable creation context, transaction-bound
  append, DB-time leases with token fencing, ACK-and-no-return completion and
  owner-local relay assembly. Commerce API has writer only. Four additive
  migrations preserve older SQL and unresolved historical rows. Candidate
  clean common-event verification128 passed with coverage. Final candidate
  scoped verification41 passed including four runtime assemblies, real broker
  faults, role/architecture checks and legacy context compatibility. Fresh
  received positive envelope passed pinned Ajv. Logs under ce-p0-09/test-output/p0-09.
  Root reviewed and merged1867640, then broader postmerge verification found
  Cart schema assertion expected23 after CommerceV24. Candidate214d6e6 repairs
  only stale owner migration-count assertions in nine suites; independent
  frontend_baseline review passed. Integrated3807102. The failed broader log is
  .cache/outbox-reviewed-merged-clean-verify.log. The next broader run,
  .cache/outbox-schema-corrected-clean-verify.log, found the old supported
  Order/Store migration chains lacked the new Outbox mapping columns. It also
  exercised unchanged coverage checks with narrow domain suites; those domain
  coverage failures remain recorded. Reviewed54bd51d adds Order/Store V2 without
  touching their installed V1 scripts. Strict history accepts only the known
  versions and retains Flyway checksum validation. Six real upgrade controls
  passed including previous event/history preservation and failed V2 refusal.
  Merged c1dcd68. Clean verify recorded 97 persistence, 31 event, 3 infrastructure,
  Payment8, Integration2, Management2 passing. The package selector also matched
  focused legacy schema cases; five legacy modules failed the unchanged coverage
  threshold and Commerce was skipped. Preserve full exit1 log
  .cache/outbox-final-owner-clean-verify.log. Supplementary actual legacy ORM/
  smoke tests are running in .cache/outbox-final-legacy-schema-tests.log.
  A narrowly selected fresh Commerce runtime verify will supply its missing report.
  Supplemental test phase passed34, covering actual legacy ORM and H2 smoke,
  without claiming domain verify coverage. After type-based API/worker assertion
  c90e27a, separate fresh Commerce clean verify passed9 startup/role/ownership
  plus3 infrastructure with original coverage. Four runtime and architecture
  reports checked21 total with zero failures/skips. P0-09 integrated; trusted
  facts provider and business command wiring remain subsequent tasks.
- P0-02 independently reviewed Spectral controls merged a4cace4. Postmerge38
  real CLI controls passed in .cache/spectral-merged-controls.log. Scope of
  malformed selectors and schema checks corrected; full lint remains exit1
  with1735 warnings, zero errors; no severity suppression.
  Reviewed TypeScript negative control a758fdd merged3c63088. Actual production
  build in a temporary project rejects the included fixture with TS2322 and
  preserves normal build success. Reports .cache/frontend-type-gate-merged-
  {control,build}.log. Canonical migration CLI in a disposable directory
  rejected equivalent Commerce V24/V24_0 with exit1 after a clean baseline ran
  exit0. Log .cache/w1-canonical-cli-negative.log.
- P0-02 DAST scope is open. Worktree ce-p0-02-dast contains candidate passive
  baseline against local production dist using existing nginx config, with
  eleven fail-closed report controls passed. Both pinned image pulls initially
  failed Docker ingest rename. After a scoped restart of the dedicated VM Docker
  service with no running containers, the ZAP retry failed with the same ingest
  error, exit3. Reports .cache/dast/run-c1203ebc92ab in ce-p0-02-dast. Independent
  review approved d00af53 after requiring scanner/client exit consistency.
  Verified dev-juli backup d00af53 and hosted harness46660076880 passed.
  Hosted CI46660077041 ran ZAP2.17.1: missing-header fixture alert10021 plus
  exit2 correctly passed negative control. Actual production frontend scan
  reported six findings (two Medium, three Low, one Informational), exit2.
  Reports downloaded to .cache/dast-hosted-46660077041. CSP, frame protection,
  MIME sniffing and server-version headers are deployment remediation inputs
  for P0-31. Timestamp disclosure needs applicability review. Scan scope is
  passive and unauthenticated against isolated frontend dist and nginx only.
  Gate mechanism is evidenced and actual security findings remain failed.
  Frontend TypeScript and DAST controls combined as7cf66d8, reviewed and merged
  5ce0127. Postmerge DAST11 and harness31 passed; locked Chromium159 ran19
  frontend smoke/component tests, all passed, log .cache/w1-final-browser-smoke.log.
  Final expected-suite validation passed local four runtime, roles, ownership,
  Failsafe infrastructure and isolated fresh Chromium XML. TypeScript error
  control, synthetic secret14, event schema12 and equivalent version checks
  passed. Record P0-02 gate mechanism integrated. P0-03 assembly ACs independently
  reviewed at718e9ce and completed by c90e27a's Commerce verify. Neither closure
  clears broader coverage, legacy functional, SCA, Spectral or DAST failures.
  The W1 wave milestone still requires applicable transaction-path regression.
- Existing domain event conformance gap discovered: OrderEventPublisher emits
  order.created.v1 with minimal orderNo payload, whereas frozen
  contracts/events/order.created.v1.json declares com.deepcommerce.order.created
  and requires channel/bizkey plus richer data. Delivery success alone does not
  establish frozen domain-event conformance. Do not invent business facts or
  silently rename wire types in P0-09; preserve compatibility and verify/fix
  domain publisher/consumer integration under P0-12/21/10 as applicable using
  the existing frozen contracts. JSON reference searches may need --no-ignore.
- Legacy ContractValidationTest also accepts500 for a missing required header
  and conditionally skips envelope assertions when no code exists. These are
  insufficient acceptance evidence even after fixing Elasticsearch startup.
  Strengthen assertions and correct the actual MVC behavior in the corresponding
  task; do not declare full HTTP contract acceptance from present test counts.


- W1 legacy OrderIntegrationTest candidate 89be481 uses real MySQL, RabbitMQ,
  repository-pinned Elasticsearch 8.11.0 and the supported canonical Order
  migration. The HTTP fixture uses the implemented ID route, asserts unchanged
  order number and supplies explicit synthetic Outbox trust only in test scope.
  With the obsolete Flyway path and test listener startup corrected, both
  creates first failed on missing channel, and then correctly refused missing
  trusted Outbox facts. Both original logs are retained. The candidate
  persists the declared HTTP/gRPC channel before the first write and verifies
  the same channel and scoped Outbox fact in MySQL. Latest suite executed 24,
  23 passed and 1 failed. Duplicate requests with the same Idempotency-Key
  committed two distinct orders. Keep P0-07 open. The legacy controller still
  passes no key/hash into its write handler, and its recorded overload looks
  up the raw key globally. The P0-07 request path must use the approved
  tenant/actor/operation key before accepting a write. This fixture does not establish
  production trust wiring or closure of other Order contexts. Independent
  review approved exact 89be481 for this slice; HTTP verification doesn't
  establish gRPC runtime behavior. Normal merge 98d1773 preserved the
  candidate. Postmerge scoped Order check 23 passed with zero failures,
  errors or skips (.cache/w1-channel-merged-runtime.log); the separately
  reproduced idempotency failure remains open. Harness 31 and ledger 32
  passed. Original attempt logs in
  ce-p0-02/test-output/p0-02/order-{canonical-search-http-retry,
  channel-persistence,channel-synthetic-context}.log.
  W1 follow-up 44c968d reproduces missing-header failures in real legacy Order.
  Before the fix, missing Idempotency-Key and missing X-Channel both returned
  500 through shared exception handling. The narrow handler returns the
  frozen 400 envelope with code, message and timestamp. The real HTTP cases
  assert that orders and Outbox row counts do not change. After the fix, both
  cases pass and the wider four-suite run records 27 passed, one failure,
  zero errors or skips. The sole failure remains the unchanged duplicate order
  case. Independent review approved the exact header patch. Dedicated candidate
  checks passed 2/2. Integration merge fd5d598 preserved the exact code, and
  postmerge real HTTP and MVC checks passed 4/4 without errors or skips.
  Logs .cache/w1-order-required-headers-{baseline,regression,verified,integrated}.log.
  The full W1 gate is still open. Keep the failing duplicate test while replacing
  the legacy write path with the authorized P0-07 Commerce command. Actual order
  draft and quote authority are P0-11/12; checked-in legacy deployment manifests
  still include order-service. No production cutover or synthetic business facts.
  The module clean verify also exposed an integrated Outbox regression fixture
  still counting 24 Commerce migrations after the P0-05 Guest V25 migration.
  Exact test-only 03d6e0e updates the expected count to 25 and preserves the
  V23 upgrade start, unchanged pre-upgrade history and rows, unknown-context
  quarantine and restart checks. Independent review approved the change.
  Fresh MySQL Common Persistence clean verify passed 98 cases (including all
  six Outbox cases), zero failures/errors/skips, and the original coverage
  gate passed (.cache/outbox-guest-migration-clean-verify.log). The exact
  tested commit fast-forwarded into codex/ce-integration. W1 public checkout
  regression remains open.
  Legacy Order runtime fixture candidate 76d5fbc reuses the existing
  disposable MySQL, RabbitMQ and Elasticsearch setup across startup,
  HTTP contract and transaction tests, with context eviction between
  classes. The exact candidate removes all five startup errors and executes
  all nine cases. Seven passed, the duplicate write still failed, and the
  supposed successful GET used a nonexistent hard-coded order ID and
  received legacy 500 (.cache/w1-order-runtime-fixture-all.log).
  Follow-up 91f375e creates its own order over HTTP for the positive GET
  and requires actual success status, data, trace and matching order
  identifiers. The nonexistent-ID 500 in the legacy read path stays
  recorded. No production routes changed. Independent review approved
  the exact fixture and assertion deltas. The final run executes all
  nine cases: startup 1/1, legacy contract 4/4, and transaction regression
  3/4. The only failure is the unchanged duplicate-order assertion.
  Zero errors or skips (.cache/w1-order-runtime-fixture-final.log).
  Fast-forwarded the test-only patch into codex/ce-integration with the
  duplicate-order gate still failed. Resolve the authorized order write
  path before reporting W1 or broad OMS-module acceptance.
  Exact 01d02a5 closes the independent legacy missing-order read issue.
  Confirmed ORDER_NOT_FOUND now returns 404 and the stable domain error
  envelope; successful reads and unrelated exception handling are
  preserved. Real HTTP contract 5 and MVC 2 passed, zero
  failures/errors/skips (.cache/w1-missing-order-http.log). Independent
  review approved the exact candidate, which fast-forwarded to
  codex/ce-integration. This changes only the read and leaves the
  duplicate-write acceptance gate open.


- P0-04 closure evidence ledger committed3784cdd. P0-09 started from3784cdd in
  ce-p0-09, sole writer outbox_execution; root handles P0-02 independently.
  Outbox migration numbering reserved CommerceV24/PaymentV5/IntegrationV4/
  ManagementV4 as needed. Root alone updates ledger. No Maven/Docker parallelism
  without coordination. Next P0-02 action after current8-parameter review:
  investigate custom Spectral false positives with real negative controls and
  applicable original warnings; retain fail-on-warn and existing error visibility.


- P0-02 candidate23049a3 adds existing Cart route path parameter declarations
  matching actual controller String storeKey/Long cartId/id, and regenerates the
  contract digest. Catalog8 tests and drift checks passed. Actual Spectral
  re-run exit1: zero severity0 errors,2354 original warnings. Original8 path-params
  errors resolved. Parameter definitions are operation-scoped, matching current
  controller signatures and preserving original warning counts. Preserve fail-on-warn gate;
  next action is review precise selector corrections and negative fixtures,
  not suppress rule severity. Report in ce-p0-02/test-output/p0-02/spectral-cart-paths.json.
  Independent frontend_baseline approved exact23049a3 against e416edb,
  no findings. Normal merge ea8ccab. Postmerge catalog8, drift and production
  build passed in .cache/w1-cart-contract-merged-build.log. Actual postmerge
  Spectral still exit1 with2354 warnings,0 errors in
  .cache/w1-cart-contract-merged-spectral.json. This gate remains open.


- Backup7c2e8c0 is verified on origin/dev-juli. First hosted workflows now
  execute: CI46574163139, harness46574163291. Hosted frontend build/catalog/
  locked browser smoke, events schema, secret scan and authorization generation
  passed. CI finished failure: Maven Order33 tests7 startup errors (unavailable
  Elasticsearch and old migration entrypoint),0skip, so later Maven modules and
  Docker build were not executed. SCA648 coordinates121 findings, exit10;
  Spectral failed8 missing path-parameter declarations in Cart paths,2354
  warnings. Preserve .cache/w1-hosted-spectral.log. Next P0-02 contract action
  is supply the existing path parameters without changing paths/semantics,
  then regenerate/check consumers as applicable. No hosted full success.
- Hosted harness31 tests passed, then ancestry validation failed because fresh
  checkout lacks local codex/ce-integration. Exact candidate12199cd adds a CI
  local branch alias at checked-out HEAD before the unchanged validator.
  Fresh detached repository reproduced failure and passed after the alias.
  Candidate12199cd review found existing branch creation failure; a508806
  fixes it by verifying an existing alias equals HEAD and only creating absent
  refs. Fresh git controls cover absent/matching/divergent references.
  Independent frontend_baseline review approved exact a508806, no open findings.
  Normal merge integrated the fix; postmerge harness31 passed in
  .cache/w1-ci-ref-merged-harness.log. The alias proves ancestry into the tested
  checkout, not independent authorization of an actual branch merge.
  Hosted harness46608471641 on e416edb completed success. The accompanying CI
  run46608471587 completed failure, again executing Java/frontend/events/SCA/
  Spectral on the cumulative branch diff. Same Maven/SCA/Spectral blockers;
  frontend/secret/events/policy checks passed. No full regression pass.
  Log original hosted failure in
  .cache/w1-hosted-harness-failure.log.
- Independent P0-04 review at e1941ec found no installed legacy HTTP controller
  bypass. Direct repositories are internal to current assembly. Remaining AC3
  evidence needs unowned legacy Order/Cart/Payment/Refund refusal under valid
  assignments and preservation of old rows/amounts/relations, plus committed
  snapshot persistence across assignment changes for AC2. Work in ce-p0-04
  limited to existing real MySQL startup test suites. Reviewer ran out of native
  credits while writing tests; root preserved both dirty files, reviewed and
  corrected indentation, then launched scoped clean verify with real containers
  in ce-p0-04, log test-output/p0-04-legacy-closure-verify.log. Completed exit0:
  PaymentStartup8, CommerceStartup5, role2, architecture2 and infrastructure3,
  total20 tests0 failures/errors/skips, original coverage gate passed.
  Exact candidate d304f69 independently approved by frontend_baseline, no findings.
  The new tests prove unowned legacy refusal under valid assignments, unchanged
  full legacy rows/holds/amounts/links and no inferred ownership, plus committed
  Order/Payment/Refund snapshots unchanged across assignment replacement/revocation.
  No business production code changed in the final acceptance delta.
  Normal merge dc362e2, postmerge clean verify20 passed0skip with unchanged
  coverage in .cache/w1-legacy-closure-merged-verify.log. All3 ACs mapped in the
  ledger; P0-04 integrated. Trusted IAM/publication/business commands remain
  their future tasks. P0-09 is now in_progress in ce-p0-09 under outbox_execution; W1 remains open on02/03.
  P0-05 IAM and P0-14..17
  publication are future tasks, not prerequisite implementations for this test.



- Approved sequencing documentation committed e1941ec, make harness-check passed
  31 tests, 32-entry validation, canonical filenames and whitespace checks.
  P0-02 candidate 9cb891f changes only OrderControllerTest to an MVC slice
  with actual controller, shared WebCommonConfig/interceptor, SecurityHeadersFilter
  and GlobalExceptionHandler. It preserves the GET200 assertion and adds actual
  returned ID, delegation, security header, idempotency request metadata and
  exception-envelope assertions. Scoped test2 passed0skip after rerunning
  outside sandbox for Mockito agent attachment; the first attachment failure
  remains in ce-p0-02/test-output/p0-02/order-mvc-slice.log.
  Expanded candidate run executed28:24 passed,4 ContractValidationTest startup
  errors (Elasticsearch),0 skipped. Command used order-service -am test with
  OrderControllerTest,OrderServiceUnitTest,ContractValidationTest,OrderPaymentPactTest.
  Log ce-p0-02/test-output/p0-02/order-boundary-unit-contract.log, exit1.
  No full-module/wave pass is claimed from this result.
  Candidate4cfb2cf adds dev-juli to the two existing CI push branch filters.
  Existing CI never triggered on that authorized backup branch. No deploy or
  image publication step is added.
  Post-candidate harness-check31 passed. Independent frontend_baseline review
  approved exact4cfb2cf against e1941ec with no actionable findings, including
  strict workflow YAML comparison. Integrated by normal merge e0b339c.
  Postmerge MVC2, business unit20 and Pact consumer2 passed0skip, exit0 in
  .cache/w1-mvc-merged-test.log; postmerge harness31 passed in
  .cache/w1-adjusted-harness.log. This scoped postmerge run intentionally
  verifies affected passing boundaries; the expanded4 ES startup errors above
  remain failed and are required before broader regression closure.
  P0-04 closure review is read-only and in progress. Task states unchanged.


- User approved the W1 closure order on 2026-12-01. P0-02 and P0-04 are
  parallel closure tracks, followed by P0-03 revalidation. P0-09 becomes eligible
  when P0-04 integrates; P0-05/08 when P0-03 and P0-04 integrate.
  IDs, ACs, dependencies and final gates are unchanged. Full details in EXECUTION.
  Immediate P0-02 action is repair Order controller test assembly to test its
  MVC boundary without starting unrelated Elasticsearch infrastructure, while
  preserving request filters, exception handling and assertions. The full Order
  service/integration failures remain separately visible. P0-04 next action is
  inspect ownership write entrypoints and legacy isolation against its three ACs.
  No task state advanced from this scheduling update.


- Full reactor clean verify on dbdf473 completed with exit1 after 5m37s.
  .cache/full-reactor-current-verify.log is the preserved full report. Common
  contracts50, persistence91, infrastructure3, event18 and security6 passed.
  Sixteen modules failed on legacy contexts, outdated fixtures/business state
  assertions or original coverage; dependency descendants were skipped by Maven.
  Order integration still resolves duplicate legacy V3. Other Order contexts
  require Elasticsearch index initialization on an unavailable local service.
  The stack originates in SimpleElasticsearchRepository constructing its
  index, rather than JDBC ownership changes. AdapterFramework H2 startup executes
  MySQL index syntax. Inventory state assertions, Delivery methodCode,
  Compliance/Detection and Subscription fixture inputs also need investigation.
  Address, Campaign, Store, Care, Fapiao, Referential, Admin BFF and Auth Forwarder
  failed original coverage. Do not count skipped descendants or scoped startup
  proofs as full regression success. P0-02 and the Wave 1 gate remain open.

- Operations 4f2fcde mergedf24c0b1, Commerce V13–V16 and real database-time
  ShedLock. Root clean verify61 passed original coverage. Scoped Operations3
  and Payment startup4 passed after a transient Ryuk bind conflict. Failed log
  .cache/operations-payment-rootless-port-conflict.log; successful logs
  .cache/operations-merged-persistence-verify.log and
  .cache/operations-payment-patched-merged-tests.log.
- Complete Commerce candidate76d8661 was independently reviewed by root and
  merged90f9d5c. V17–V21 verify real MySQL and 45 actual Hibernate entities in
  the same catalog. Child clean verify64, full-app schema5 and affected entity
  suites13 passed with no skips. Root merged clean verify64 and the original
  coverage gate passed in .cache/commerce-complete-merged-verify.log. V1–V16
  and all 134 legacy SQL files are unchanged.
  Inventory tables are CE compatibility projections and references. No provider,
  checkout flow, risk engine, or workflow is activated by schema readiness.
- Management foundation6f302e8 merged d3be7b5. Actual MySQL ORM/upgrade2 pass
  for eleven config/approval/audit/permission entities, no seeds or duplicate
  admin transactions/config models. .cache/management-merged-schema.log.
- Integration foundation5b3629b merged598e3be. Actual MySQL2 passed in
  ce-p0-03/test-output/p0-01/integration-physical-schema.log. V1–V3 support
  non-PSP audit and transport reconciliation metadata.
- Four-owner registration candidate175d506 was independently reviewed and merged
  169a519. Postmerge MySQL clean verify88 and existing actual ORM4 passed with
  zero skips and original coverage. Logs .cache/four-app-merged-persistence-verify.log
  and .cache/four-app-merged-entity-schema.log. All30 canonical and134 legacy
  SQL files kept their bytes. Unknown deployed history still requires actual
  catalog evidence before making any deployed upgrade claim. P0-01 is recorded
  as integrated with exact checks and independent review in the ledger.
- Compatible dependency patch e00d3dd merged a6c188b: latest available patch
  versions Tomcat10.1.62, Netty4.1.141, Parsson1.0.5. All58 modules compile;
  DLX6/Payment4 pass patched versions, actual Netty loopback and Parsson JSON
  passed. Mac Netty native DNS fallback warning remains, loopback passed.
  Child SCA run-nb5fcvdg:648 coordinates,121 records,2 scanner Critical. One extra
  coordinate is due to added Payment runtime, not the patch. Scanner remains red.
  Tomcat10.1.63 lacked Maven artifacts; prior failure preserved. Report and
  package proofs in ce-p0-02/.cache and test-output/p0-02.
- Old Campaign, Store and Configuration previously failed startup on missing
  OutboxEventRepository. Reviewed 434f762 merged a275fa3. Boot now retains
  original domain packages and adds only the three shared event persistence
  packages in the legacy auto-configuration. Postmerge clean verify executed
  18 event tests and 3 infrastructure ITs with original coverage, and the
  three original H2 context tests passed. .cache/legacy-event-merged-{verify,contexts}.log.
  Whole root verify and hosted CI executed with failures; isolated backend E2E
  and full frontend UI remain open. The passive static frontend scan report
  does not assess authenticated application security.
- P0-04 order ownership a0abffb plus reviewed test delta b5dbde6 merged 11f1a38.
  New V22 preserves V21 order, line and history rows and leaves prior ownership
  unresolved. Four scope predicates, case sensitivity, duplicate binding and
  missing parent order were verified. Local MySQL36 and revised startup2 passed.
  Postmerge scoped clean verify23 passed with original coverage on exercised
  modules. Initial RootlessKit port conflict preserved in
  .cache/order-ownership-merged-clean-verify.log, success in the -retry log.
- P0-04 code worktree ce-p0-04, branch codex/p0-04. Reviewed d324c91 merged
  c557201 and adds
  Payment V4, immutable original merchant and exact scope queries. The
  foreign keys require the original payment link and its ownership snapshot.
  Child and postmerge MySQL/RabbitMQ16 passed, zero skips. Focused postmerge
  package and reports are in .cache/payment-ownership-merged-slice.log.
- Expanded Payment regression .cache/payment-ownership-merged-package.log
  found 5 failures in the old PaymentServiceTest (3 assertions and 2 errors).
  Exact pre-ownership a800fc9 produced the same five failures in the unchanged
  18-test suite. Log ce-p0-03/test-output/p0-03/payment-unit-prior-ownership-baseline-attached.log.
  Preserve this evidence and the unmodified assertions. Full Payment regression
  remains open; validated data-layer tests establish only that scope.
- P0-04 Cart and line candidate a4acab1 was independently approved and merged
  26a75d8. V23 retains historical holds and can represent an absent external
  reservation. Compound foreign keys reject unowned and cross-order binding.
  Legacy Order, Cart and Payment use their original domain mappings and exclude
  the new ownership packages. Legacy Order schema validation uses its actual
  scan configuration. Postmerge 26 targeted tests passed without skips in
  .cache/cart-line-legacy-merged-tests.log; full legacy startup remains open.
- P0-04 Commerce and Payment ownership operations f59375d were independently
  reviewed and merged 2de4606. New writes require an exact trusted assignment
  and authenticated tenant; missing provider is retryable. Existing roots and
  existing or mismatched CartItems are rejected. Refunds retain their original
  merchant after an assignment changes. Postmerge clean verify ran 15 startup,
  role and ownership tests plus 3 infrastructure ITs with zero skips and
  original coverage for exercised modules. .cache/ownership-write-merged-clean-verify.log.
  Production identity and active publication sources, and business-command
  integration, are still pending.
- P0-04 reviewed dc7ee42 merged 9b9b8a0. Commerce and Payment match immutable
  snapshots against complete scope and merchant values. Order-line reference
  capture requires the owning transaction, an approved assignment and the
  matching order scope. Scoped legacy reads and the original refund merchant
  survive absent or changed assignments. Real MySQL proves cross-tenant and
  no-transaction refusal plus joint order/line/snapshot rollback. Postmerge
  clean verify18 passed with zero skips, original coverage and evidence in
  .cache/exact-assignment-merged-clean-verify.log.
  Frontend continuity remains top priority; approved risk policy only; external
  UNKNOWN does not grant success. No automatic scheduling or resume platform.

The remaining Spring scanner records CVE-2026-47884 and CVE-2026-47892 are
rated Medium by Spring, which lists configuration-dependent applicability.
A source search found no explicit XsltView or functional router usage. That is
not a runtime exposure determination. Spring lists open-source fixes in
Framework 7.0.9 and commercial backports for the 6.1 and 6.2 lines. A framework
upgrade or commercial entitlement needs user approval. Recommend evaluating a
supported Spring Boot 4/JDK17 combination in an isolated branch before release,
validating matched Spring Cloud, Jakarta/Servlet, gRPC, data, security and E2E.
A commercial backport can be evaluated if an approved entitlement exists. The
open source build does not assume one. This does not block other CE development.
References: https://spring.io/security/cve-2026-47884/ and
https://spring.io/security/cve-2026-47892/.
