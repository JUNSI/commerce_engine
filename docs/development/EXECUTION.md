# Commerce Engine autonomous execution

Current Goal progress and verification evidence are in [CHECKPOINT.md](CHECKPOINT.md).
Source: the agreed 32-task P0 plan and D-01, D-02, D-03, D-07 decisions in this
chat, transcribed against `a1f5e4bce77eb133b00e1ebcfa56b31bdffca4cd` on 2026-11-28.
Remote HEAD was checked and matched. This is an execution overlay, not a new
requirements analysis or architecture review. Older README deployment descriptions
describe the current implementation, not a reason to undo the approved target.

## Stable design baseline

- D-01: CE owns carts, quotes, orders, payment coordination, applications,
  projections and continuity. OMS owns reservation, allocation, routing,
  fulfilment and inspection. SAP owns enterprise records. Implement CE adapters
  and externally sourced references, not an OMS or SAP replacement.
- D-02: tenant, Maison, market, selling legal entity, payment merchant and stock
  owner are distinct. Initial Maison China business can map to one tenant without
  making the concepts identical. One selling entity per initial transaction.
  Sharing merchants/entities never grants cross-tenant access. Payment/refund
  retain original merchant; order lines retain external stock-owner/node/reserve
  references. Group governance permissions are not business-data permissions.
- D-03: four applications, five deployment roles: Commerce API and Commerce
  Worker share Commerce domain code/data; Payment owns PSP adapters and secrets;
  Integration handles other external transport/sync; Management & Configuration
  owns governance and admin aggregation. Static admin-console is separate.
  Domain modules remain code boundaries, not mandatory microservice deployments.
  Owner-only table writes; separate application DBs/accounts, shared server allowed.
- D-07: typed Group hard guards, authorized ranges/lists, overrideable defaults,
  Maison content and read-only external master data. Draft -> validation/simulation
  -> approval -> prepare -> activation. No self-approval; bind content hash and
  base version. Immutable release manifest; transaction pins release and facts.
  Rollback is a new validated release, never undoing money/orders. Keep trusted
  last-known-valid runtime snapshots with bounded freshness/revocation handling.
- Frontend continuity is a primary requirement. Differentiate technical failure,
  UNKNOWN, business rejection and auth/config errors. Policies control permitted
  actions, freshness, quantity/money/time caps, customer promise and recovery.
  Cache-minus-buffer is risk-capped intake, not guaranteed inventory. Exclusive
  delegated quotas require externally/business-authorized allocation. No quota
  reset on snapshot refresh, duplicate consumption or unverified reserve success.
- D-09/demo direction remains deferred. No production risky policy enablement,
  live PSP/OMS access or credentials are implied by simulator-based verification.

## Execution waves and ownership

`tasks.json` holds original task/CE/requirement IDs, acceptance, file entrypoints,
dependencies and state. NFR-P-1..4 must include the section because IDs repeat in
the submitted workbook. Task prerequisites are completion dependencies; the
listed files are entrypoints, not permission for unrelated edits.

| Wave | Tasks | Integration checkpoint |
|---|---|---|
| W1 | 01,02,03,04 | Reproducible build and schema paths; four application skeletons; explicit data ownership; real DB migration and rollback/compatibility evidence |
| W2 | 05,06,07,08,09,10 | Trusted identity, tenant isolation, atomic commands, fault-classified connectors and reliable events under duplicates/restarts |
| W3 | 11,12,14,15,16,17 | Complete cart/quote/order data plus approved, immutable runtime configuration; management outage does not corrupt transactions |
| W4 | 18,19,21,22,23,24,25 | Operable governance, durable workflow, payment correctness, external inventory projection, continuity decisions |
| W5 | 13,20,26,27,28,29,30 | Single business writer; real compensation; bounded fallback and recovery; frontend preserves inputs; business-level visibility |
| W6 | 31,32 | Five roles, least-privilege DBs, full applicable cross-module regression and P0 acceptance suite |

Necessary sequencing clarification: P0-13 can prepare the order routing earlier,
but cannot be integrated until payment commands P0-21..23 exist. Its completion
is W5. P0-20 completes after its actual action handlers. P0-30 instrumentation
contracts may be drafted early, but completion requires recovery metrics.
No task was split, removed, promoted, or expanded. Within a wave use the DAG;
independent later-wave groundwork is allowed, but failed earlier wave gates cannot
be bypassed to declare an integrated milestone.

Workstreams: A platform/governance; B Commerce/continuity; C Payment/Integration.
Default one writer; at most two writers plus one independent reviewer when there
is a real disjoint task. Root POM, shared platform code, contracts and migration
number allocation have one owner at a time. Separate Git worktrees for writers;
separate disposable DB/Compose project names/ports for concurrent test stacks.
No parallel mutations of shared databases, or simultaneous edits to tasks.json.

### Colleague contributions

The colleague owns the P0-10 AC1/AC2 test-gap check and the P0-18 approval
display slice described in [the contributor brief](COLLEAGUE-HANDOFF.md).
Coordinate file ownership with the task owner before editing those slices.
The coordinator retains both parent tasks, their gates and the W1 closure order.
The contributor pushes a dedicated branch and hands over its base, exact HEAD
and evidence. Codex reviews that revision, requests fixes on the same branch,
and performs the integration and post-merge checks. Only reviewed task changes
may enter `codex/ce-integration`; `dev-juli` is its fast-forward backup.

## Selective reuse from main (approved 2026-12-11)

Keep the W1 closure order below. Use `main@607d3bb7` as a reference for the
following items only. Do not merge the branch. These notes do not change task
dependencies or record acceptance.

- **P0-10 Inbox acceptance (AC1/AC2).** Compare the candidate's
  `InboxAtomicityMySqlTest` and `InboxRabbitIngressTest` with the scenarios in
  main's `InboxProcessorTest`. Map each scenario to an executed assertion:
  duplicate delivery has one committed effect; an older version cannot replace
  newer state and the next valid version advances it; handler failure rolls
  back the receipt and business change, then retry applies once; an event type
  mismatch is rejected without a business effect. Add only missing coverage.
  Keep the real MySQL concurrency and rollback checks and the separate AC3
  search outage/recovery gate. Record test names and results at P0-10 acceptance.
- **Degradation rule page.** Revisit `DegradationMatrixView.tsx` during the
  P0-18 governance UI and P0-25/26 continuity policy work. Reuse the display
  of scope, trigger and action. Validate any adopted view against the published
  Maison policy and observed CE decision during simulated OMS timeout. The
  source page's mock rules and browser-local toggles are not acceptance evidence.
- **Operations console product/customer drawer.** Revisit commit `0b184587`
  when working on those detail views. Port the interaction selectively and
  verify list position/filters, keyboard dismissal, focus return and existing
  data permissions. This is deferred UI work with no P0 completion dependency.

## W1 closure order approved 2026-12-01

The next milestone is W1 acceptance with explicit transaction-path regression
findings. Keep all 32 task IDs, requirements, dependencies and acceptance criteria.

- Run P0-02 closure and P0-04 closure in parallel only with disjoint ownership.
  For P0-02 map each existing acceptance criterion to actual CI/check evidence.
  Fix failures that prevent required application startup or transaction-path
  verification first. Record every remaining full-regression failure with its
  affected module, next verification and dependency impact in CHECKPOINT.
  Failure classification never converts a failed gate into a pass.
- After P0-02 passes, reverify and close P0-03. For P0-04 check actual ownership
  write entrypoints, unauthorized association refusal, immutable historical
  facts and isolation of ambiguous legacy data. Trusted caller identity remains
  P0-05; approved configuration publication remains P0-14..17. Verify the
  P0-04 enforcement boundary without requiring those future implementations.
  Missing prerequisite trust must fail closed. No task completes from an
  internal helper test alone when its real entrypoints can bypass enforcement.
- Integrated P0-04 releases P0-09. Integrated P0-03 and P0-04 release P0-05 and
  P0-08. Then follow the existing DAG within the remaining waves.
- Exercise controlled OMS timeout, explicit rejection and lost-response cases
  first in P0-08, reuse them for projection/decision acceptance in P0-24/25,
  and for durable quotas and preserved frontend inputs in P0-26/28.
  Preparation can start early; final integration still requires all original
  dependencies. No fallback feature is accepted from transport simulation alone.
- Retain the existing coverage thresholds, negative controls, failure visibility,
  independent review and full applicable wave regression. Before claiming W1,
  explicitly resolve the applicable startup/transaction regressions and record
  the actual wave gate. Broader module failures remain open until their checks
  pass; all P0 exit gates still apply at P0-32.
- Estimate later-wave dates after W1 closure and the first executed checks in
  previously skipped modules. Native usage limits affect continuation; persist
  checkpoints and resume through native controls when capacity is available.

## Task lifecycle and evidence

States: pending, in_progress, blocked, verified, integrated, awaiting_acceptance.
Readiness is computed from integrated prerequisites, then checked against actual
tools/data/decisions. `status` reports dependency eligibility only, not environment
readiness. `blocked` requires a concrete reason, impact, next action and owner.
There is no automatic status mutation or scheduler.

1. Resume from the latest CHECKPOINT, current task and Git diff. Follow the
   task's call chain. Verify saved test outcomes and the current process handle
   before resuming or rerunning work. Preserve dirty work and recorded failures.
   Select additional tests by the actual code changes and retain all original
   integration gates.
2. Select an eligible task; record owner/worktree/state before editing. Read that
   task's acceptance and applicable contracts. Record genuinely missing decisions.
3. Implement within scope; keep checks targeted. Preserve existing safeguards.
4. Record command, cwd, exit code, test count, relevant suite/report, acceptance
   mapping and candidate commit. A nonzero failure is not a successful baseline.
5. Risk tiers: low (docs/nonbehavioral tooling) self-review; normal (isolated
   feature) behavioral tests + regression + self-review; high (transactions,
   security, data, shared contracts/architecture) independent reviewer with exact
   diff/base/revision plus fault/concurrency/negative tests. Resolve findings;
   materially changed patches require review of the delta. The implementer cannot
   self-label as independent. Reviewer output names revision and open findings.
6. Commit candidate on task branch after checks; commit state/evidence separately
   to avoid a self-referential SHA. WIP checkpoints are allowed but stay
   in_progress/blocked and must never be integrated as verified work.
7. Only integrate into the goal-authorized integration branch. Compare baseline,
   handle conflicts, run affected integration tests and wave gate when due. Record
   integration SHA and verification on the resulting code; retain task review.
   Use fast-forward or a normal merge preserving implementation -> verified ->
   integration ancestry. Do not squash, rebase or cherry-pick reviewed commits and
   keep their old evidence: rewritten candidates require new commit references,
   relevant checks and review. Keep evidence commits reachable for fresh clones.
8. Update the single ledger and rolling CHECKPOINT after each independently
   verifiable step. Keep full test logs locally and report results and failure
   summaries in chat. Continue eligible work without routine approval.
   Task completion requires all listed acceptance evidence.

Completion entries require per-acceptance evidence, successful checks, exact Git
commit references and review. Integrated entries additionally require integration
checks and a reachable integration commit. The lightweight validator checks record
shape, DAG and revision existence; human/agent review still verifies their meaning.
Logs/reports stay under ignored test-output, target or frontend report folders;
record compact durable summaries in the ledger. Never store secrets or customer
data. Preserve failed-attempt evidence/next hypothesis in CHECKPOINT, not endless logs.

At interruption: save useful edits, task ID, branch/SHA, dirty paths, passed/failed
checks and next command. On context compaction continue in the same chat; do not
re-read the full repo or redo unchanged green checks. At usage limits use native
controls; do not create an auto-resume mechanism. Local files/Git survive app
interruption, but this is not an off-machine backup; remote upload remains gated.

## Model and speed

Routine work uses 6.2 Sol with Medium reasoning and Standard speed. Remind the
user to switch to High reasoning before starting core P0-07 idempotency or
P0-12 quote integration implementation. Continue from the same native Goal,
task worktree and verified checkpoint when switching.

## Quality gates and exact commands

Use repo-local caches when the sandbox cannot write home. Commands below are
entrypoints; CHECKPOINT lists which ones have actually run. Missing prerequisites
or existing failures must remain visible. Do not treat the full historical CI as
green until P0-01/02 repairs have passed.

| Change | Required evidence |
|---|---|
| Harness/docs | `make harness-check`; independent check for scope/authorization changes |
| Java domain/module | `MAVEN_USER_HOME="$PWD/.cache/maven" ./mvnw -B -ntp -Dmaven.repo.local="$PWD/.cache/m2" -pl <module> -am test`; inspect expected JUnit XML and counts |
| DB/events/concurrency | Targeted real MySQL/RabbitMQ tests; clean migration + upgrade + restart/duplicate/fault cases; H2 is supplemental only |
| Shared contracts | Existing OpenAPI/proto/schema tools from CI plus positive/negative fixtures and consumer compatibility tests; no suppressed validation errors |
| Frontend | `npm ci`, `npm test` (contract catalog), `npm run check:api-data`, and `npm run build:prod`; run `npm run test:ui:smoke` for the local UI fixture |
| Authentication/tenant/payment | Negative/bypass/replay/isolation tests and independent review; static/dependency/secret scans per P0-02; no fabricated success |
| Application integration | Actual disposable services and `./mvnw -B -ntp -f e2e-tests/pom.xml test`; root reactor currently omits E2E |
| Wave | Full applicable regression across integrated modules, contract consumers and frontend; five-role E2E in W6. Final local evidence uses `clean verify`, CI quality uses `verify`; unchanged 30% coverage gate must pass. Record any unfulfilled gate, no completion by exception |

JaCoCo instrumentation and report generation remain in the test lifecycle; the
unchanged 30% check runs at verify. Scoped `test` results prove only the selected
behavior, never overall module acceptance. Integration and wave acceptance must
run `clean verify` locally (fresh coverage); CI's fresh checkout runs `verify`.
No threshold, exclusions or test failure behavior are weakened. A previously failed
module coverage gate remains unresolved until its full verification succeeds.

The common-test module binds its `*IT` infrastructure tests to Failsafe's
integration-test/verify lifecycle, with failIfNoTests enabled. Plain full verify
therefore exercises the fixture without a test selector. Inspect failsafe-reports
and require the LocalInfrastructureIT suite; CI uploads both report families.
Its JaCoCo report runs after integration-test so the report includes the same
fresh execution data inspected by the unchanged verify-phase coverage check.
The separate root-excluded e2e-tests module still needs its explicit command.

Run `python3 scripts/scan_dependencies.py --refresh-db` with JDK 17 and Node for the
dependency vulnerability gate. It resolves the Maven reactor's compile/runtime
coordinates and validates the committed npm lock with npm itself, including
frontend build dependencies.
The scanner uses a checksum-pinned [Trivy release](https://github.com/aquasecurity/trivy/releases/tag/v0.76.2).
Only public tool and advisory data are downloaded. Scan inputs and reports stay
under the ignored local cache. CI checks the same command without uploading
reports. An expired database, incomplete inventory or scanner error is a failed
run. Findings also return nonzero. The report covers package advisories and does
not replace validation of the application, OS image or deployed environment.

The shared HTTP integration fixture uses RANDOM_PORT and publishes RabbitMQ
username/password with the container host/port. Its minimal HTTP fixture verifies
the inherited server/client setup over a real socket; both fixture suites are
required in CI. These checks do not establish order/payment API or security
acceptance; application schema and business regressions remain separate gates.

No global zero-test rule on library aggregator modules; selected expected suites
must actually execute. `python3 scripts/ce_harness.py junit <report-dir> --suite
<expected-class-substring>` rejects empty/missing suites, failures and skipped-only
results. It does not execute tests or establish report freshness; pair it with a
fresh test run and record the candidate SHA. `migrations` checks duplicate version
filenames per service only, not SQL validity or already-applied history.

Known P0-01/02 prerequisites from inspection: absent JDK17/container runtime;
hardcoded local JDK in Makefile (fixed by harness); wrapper distribution must be
resolvable; no explicit Surefire/Failsafe setup, root excludes E2E; H2 test profiles
disable Flyway; HTTP integration fixture uses MOCK web environment; frontend unit
discovery is not configured; Playwright uses a hardcoded browser and mismatched
preview port; schema CI suppresses failures. These are existing task work, not
reasons to create a separate testing platform. No business task is closed here.

## Native Codex strategy and permissions

One coordinator chat/Goal owns ledger and integration. Reuse this chat/worktree
for preparation; use a repository-focused chat for execution if preferred, loading
only AGENTS, EXECUTION, CHECKPOINT and the selected task. Do not create 32 chats.
Create short-lived independent review subagents only for high-risk changes; send
task ID, constraints, diff/revisions, checks and findings, not full chat history.
If independent review is unavailable, retain verified candidate evidence but do
not close a high-risk task. Do not replace independence with repeated self-review.

Recommended if available in the model picker: GPT-6.2 Sol, medium for coordinator,
routine implementation/tests; high for transactions/security/shared interfaces.
GPT-6.2 Astra high for difficult correctness issues, independent critical review,
or cross-module integration after unsuccessful evidence-driven attempts. Low
effort is suitable only for mechanical documentation work. Avoid max effort by
default. Independent context matters more than always choosing a different model.

Select Standard speed in the UI when offered; no project/global model settings
are changed here. Current subagent tool exposes model/effort but no service-tier
parameter, and its catalog lists priority tiers; Standard cannot be promised for
those calls. If Standard is mandatory, use an independently configured review
chat rather than silently launching an unwanted tier. No automatic model router.

Native Goal tool is available in this chat, but deliberately not invoked during
preparation. A Goal persists in its chat; it is not an always-on hosted scheduler.
Do not promise execution while the host sleeps, disconnects or exhausts usage.
Respect app/system continuation behavior and use native pause/resume after limits.
Do not change host sleep, global approval policy or account settings automatically.

Sources checked 2026-11-28: [Goal command](https://learn.chatgpt.com/docs/developer-commands#set-or-view-a-task-goal-with-goal)
and [Goal lifecycle](https://developers.openai.com/cookbook/examples/codex/using_goals_in_codex#how-goals-are-designed-in-codex).
The command accepts an objective of up to 4,000 characters; keep detailed rules here.

## Launch and boundaries

Open the attached persistent worktree. First run `make harness-check`,
`make harness-doctor`, and read CHECKPOINT. Provision only the existing toolchain
and disposable local/SIT resources; do not silently install a new licensed
container product or use production. Missing tools block verification, not safe
independent groundwork. Do not accumulate a wave of unverified implementations.

The following command authorizes a local integration branch when the user sends
it; writing it in this document does not itself start the Goal or grant approval:

```text
/goal 在当前 Commerce Engine 仓库持续执行 docs/development/tasks.json 中 P0-01 至 P0-32，遵循 AGENTS.md、docs/development/EXECUTION.md 和最新 CHECKPOINT.md。复用已确认的 D-01/D-02/D-03/D-07 和现有任务范围，不重新规划。先核对 Git 与检查点、运行 harness-check/doctor；从准备分支的已提交 HEAD 创建或恢复本地 codex/ce-integration，授权在该分支集成已验证任务。按依赖与 Wave 推进，完成开发、适用测试、高风险独立 review、修复、本地提交、集成及状态持久化后继续下一项，不等待常规确认。只实现 CE，未经确认的风险策略默认禁用。完成条件为 32 项验收全部满足、集成门禁通过且证据与提交可追溯。遇到阻塞记录原因与下一步并继续不受影响任务；全部可行工作均阻塞时报告所需输入，按原生 Goal 规则处理。遵守人工暂停及 Usage/预算限制，不把耗尽额度或未完成工作标记完成。不得改需求/核心架构、引入未批准重大依赖、上传代码数据、push、合并 main/master、访问真实客户数据或部署生产；这些事项须另行确认。不要建设调度、Usage 监控或 auto-resume 工具。
```

Safer first run: replace scope with W1/P0-01..04 and completion with the W1 gate;
the full command remains available for continuous execution. No token budget is
invented; set one through native controls only if the user wants a cap.

Customer decisions do not block generic mechanisms: fallback permitted actions,
stock buffer/TTL/quotas and exclusive quota source, conflict treatment/customer
promise, price authority, IAM/merchant/deployment details. They block real policy
enablement or corresponding live acceptance. Record questions with impact and
recommended option. Production, main merge and remote upload are never inferred.

## Active authorization 2026-11-28

The user selected this Mac, authorized provisioning JDK17 and a local container
test environment, starting autonomous P0 execution, and pushing development
branches to the existing GitHub origin for backup. The active native Goal
authorizes local codex/ce-integration. This overrides preparation-only/no-push
wording above and in the illustrative prompt. No main/master merge or production
deployment is authorized. Container runtime is Lima VZ with Docker, installed
locally from official releases; it does not require a Docker Desktop license.
