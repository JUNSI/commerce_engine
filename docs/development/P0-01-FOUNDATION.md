# P0-01 bounded foundation checkpoint

Date: 2026-11-29 Asia/Shanghai. Branch: `codex/p0-01`; worktree: `ce-p0-01`.
Base: `f71bda1`. Status: **WIP, not verified/integrated; no P0-01 closure**.
Coordinator owns tasks.json and the integration checkpoint; neither is edited here.

## Candidate scope

- Existing defaults stay on the diagnosed legacy path. Canonical migration requires
  `ce.migrations.enabled=true` plus the explicit supported owner `store-service`.
- Strict isolated canonical location/history; owner marker; read-only preflight;
  unknown/failed history and unrecognized initial schema reject before DDL.
- Empty Store initialization and exact legacy Store V1 adoption are the initial
  coded fixture paths, not a claim of deployed compatibility. Checked adoption
  creates baseline version zero only in the NEW canonical history. The original
  history is retained; no repair or legacy script rewrite occurs.
- Canonical Store V1 adds current entity/shared-table fields, preserves existing
  columns and rows, and does not narrow status. New booleans default to false;
  status-to-active business backfill is unconfirmed and not invented.
- 134 original SQL files retain their original SHA-256 hashes, recorded in
  deploy/db-migrations/legacy-inventory.json. The Store legacy reference is a
  byte-identical fixture outside the canonical scan. Inventory is not adoption permission.
- Six configuration unit tests, 19 real-MySQL migration tests, and two actual Store/
  shared-entity ORM validation tests are present. MySQL suites have no unavailable-
  Docker skip. ORM validation is not full application startup acceptance.

## Actual checks

Toolchain: JDK17 at sibling `commerce_engine-harness/.jdks/jdk-17.0.21.1+2/Contents/Home`;
Maven wrapper3.10.1. `MAVEN_USER_HOME` and absolute `maven.repo.local` point to the
sibling harness cache. Ignored `.cache/maven-central-settings.xml` mirrors existing
public dependencies to https://repo.maven.apache.org/maven2; no credentials or
project repository changes. Initial sandbox DNS failure and inherited Flyway repo
TLS/metadata delays led to the local mirror; only our confirmed process was stopped.

- `./mvnw -s .cache/maven-central-settings.xml -B -ntp -Dmaven.repo.local=<harness-cache>/m2 -pl platform/common-persistence -am compile`
  passed: three-module reactor, nine common-persistence sources. Log:
  `/private/tmp/ce-p0-01-compile-central.log` (2026-11-29 00:16:16).
- `./mvnw -s .cache/maven-central-settings.xml -B -ntp -Dmaven.repo.local=<harness-cache>/m2 -pl platform/common-persistence -am test -Dtest=CanonicalMigrationConfigurationTest -Dsurefire.failIfNoSpecifiedTests=false`
  latest run: **6 executed, 0 failures/errors/skips**, then command exit1 at the
  unchanged JaCoCo gate: 43 covered /154 lines =27.9%, required30%. Log:
  `/private/tmp/ce-p0-01-config-unit-forbidden.log` (2026-11-29 11:22:53).
  Selector flag traverses dependency modules without the selected suite; it does
  not suppress matching test failures or the coverage gate. No overall green claim.
- `python3 scripts/ce_harness.py junit platform/common-persistence/target/surefire-reports --suite CanonicalMigrationConfigurationTest`
  passed, expected suite six executed, no skipped tests.
- Original-SQL SHA-256 comparison:134/134 match; Store reference matches original bytes.
- `git diff --check`: passed.

Prior failed unit attempts are retained in `/private/tmp/ce-p0-01-config-unit.log`,
`...-fixed.log`, and `...-metadata.log`. The initial DataSource mock failed during
Flyway9's eager database-type detection. Mockito inline attachment is denied in
sandbox; a metadata-only MySQL fake then exposed Flyway's SELECT-version probe.
Final fixture denies all JDBC connections with SQLException (tolerated during
Flyway setup), counts setup attempts, and asserts strategy rejection with the
exact unsafe-config message before any subsequent connection. No native agent,
real database, H2 correctness claim, or weakened assertion is used for these units.

The actual Maven3.10.1 default Surefire3.6.1 discovers JUnitPlatform correctly.
Earlier static test-discovery suspicion is not evidence of a current failure.

## Outstanding acceptance and next action

Root is provisioning the disposable Docker runtime. No MySQL migration/ORM suite
has run, no SQL has been certified, and no independent candidate review is recorded.
After root announces Docker readiness, run the full common-persistence MySQL suite
with the real tool environment; inspect expected JUnit counts and coverage. Then
run Store ORM validation through its service dependency reactor. Preserve failures;
never lower thresholds or disable Flyway/JPA validation to obtain a pass.

P0-01 AC1 remains pending real MySQL clean/upgrade/repeat evidence. AC2 remains
pending real validation plus representative order/payment row, amount and business-
relationship preservation. AC3's history guard is coded but its MySQL negative
cases are unrun; no customer history/schema export exists, so that instance's
upgrade is unverified. Remaining domain owners and the final D-03 application/
database/table ownership mapping must be completed before final task acceptance.
The nine legacy duplicate-version groups remain diagnosed, not silently removed.

## Saved candidate

Implementation WIP: `469a23706f9140ee85b9756aa66ff824b982dcde`.
The final staged whitespace check found and removed one trailing blank line from
new canonical SQL; no legacy SQL changed. Commit uses the existing local Codex
identity through command-scoped Git options; no global identity was configured.
`make harness-check` after the implementation commit: passed all23 harness tests,
32-task structural validation, and diff whitespace check. No independent review
or MySQL result is implied by this checkpoint.

## Order representative added (still WIP)

The next fixture owner is `order-service`; default service YAML remains unchanged.
Store and Order now use the same checked-in metadata fingerprint reader, with
exact legacy column types/nullability/defaults, indexes/options and InnoDB engine.
Unknown triggers and foreign/check constraints are rejected. The owner manifest
separates domain tables, history scripts and adoption descriptions.

Eligible Order V1 adoption preserves every existing orders/order_items row,
DECIMAL amount, quantity, version, timestamp, customer/OMS reference and logical
association. Uppercase three-letter currency values retain their exact value while
CHAR storage changes to VARCHAR for current String mappings. Orphan items, null
item currency and ambiguous currency representations fail before DDL.

**Nonempty historical order_idempotency is intentionally unsupported.** V1 lacks
the current entity's generated ID/order number/request hash and permits unknown
creation times. A trustworthy historical replay/backfill mapping has not been
provided. No request hash, timestamp or order number is invented. For the empty
fixture table, one atomic ALTER introduces the current ID/unique business-key
shape. Real cutover also requires quiescent old writers; preflight does not fence
concurrent old applications. Actual service startup and business-command regression
remain separate unfulfilled gates.

Eight Order real-MySQL tests were added: clean/repeat, exact whole-row/amount/
association/history preservation, interrupted adoption, and rejection of historical
idempotency records, orphan lines, missing/ambiguous currency and altered monetary
types. Two actual Order/shared-entity validation tests are present in order-service.
These suites have **not** run. Store19+Order8 real-MySQL cases and Store2+Order2 ORM
cases remain awaiting the coordinator's Docker-ready signal.

Latest scoped configuration check (same command as above, seven tests now):
2026-11-29 11:30:04, 7 executed, 0 failures/errors/skips; harness exact-suite report
check passed. Source and library test compilation passed. Overall Maven exit1 at
unchanged30% coverage gate:49/212 lines=23.1%. Log:
`/private/tmp/ce-p0-01-order-config-final.log`. No threshold changes or bypasses.
Other22 legacy owners and final application ownership mapping remain unimplemented.

## Independent findings fixed; real MySQL foundation passes

The coordinator relayed two independent findings against `e21fe19`: an existing
empty canonical history could bypass the adoption marker, and index fingerprints
omitted prefix lengths/index type. The delta now refuses empty canonical history
with explicit recovery required, and requires full-column BTREE indexes including
previous uniqueness/order/visibility checks. Store and Order crash-before-marker
regressions plus an Order prefix-unique(order_no(5)) rejection test were added.
The supported version-zero-only interruption still resumes after full preflight.

Actual run (2026-11-29 11:43:33):

```text
source ../commerce_engine-harness/scripts/local-env.sh
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/run/user/501/docker.sock
./mvnw -s .cache/maven-central-settings.xml -B -ntp -Dmaven.repo.local=<absolute-harness-cache>/m2 -Dapi.version=1.44 -pl platform/common-persistence -am test
```

**PASS, exit0:37 executed,0 failures/errors/skips.** Configuration7, Store20,
Order10; exact-suite harness checks confirm Store20 and Order10. Existing JaCoCo
threshold passed,178/214 covered lines=83.2%, no exclusions/threshold changes.
Log `/private/tmp/ce-p0-01-mysql-review-fixed-final.log`; JUnit XML and JaCoCo report
are under common-persistence/target. Earlier run at11:42:18 executed37 with one
fixture error: normal testuser lacked SUPER to create the deliberately unsupported
trigger under binary logging. Its setup now uses only the disposable container's
administrator; migration/preflight still uses the original database-scoped user.
No server security switch or production credentials were introduced.

Local Docker29.10.1 rootless, socket `unix:///Users/juli/.ce-lima/ce-test/sock/docker.sock`.
Existing Testcontainers1.19.3 needs client `api.version=1.44` for the daemon's minimum
API1.40; no daemon security/API downgrade. MySQL image used:
`mysql@sha256:7dcddc01f13bab2f15cde676d44d01f61fc9f99fe7785e86196dfc07d358ae2b`.
Cold image download retried initially, then actual containers/tests ran. No image
pull failure was counted as SQL success. Resource cleanup remained enabled.

This establishes the **bounded Store/Order fixture migration checks only**.
Four actual-entity ORM tests are now being built/run separately (log
`/private/tmp/ce-p0-01-orm-validation.log`); their result is not yet known. Review of
this delta, full application startup, other22 owners, final ownership mapping and
actual deployed-history compatibility remain unfulfilled. P0-01 stays in progress.

## Actual entity validation results and ownership alignment

The coordinator confirmed independent approval of the `e854d80678187e580cb4790937497694f136471f`
review delta. That revision remains the tested code candidate. No integration or
P0-01 closure is authorized by these partial checks.

### Order ORM

Actual `OrderCanonicalSchemaValidationTest`:2 executed,0 failures/errors/skips;
clean initialization and exact V1 adoption both validated current Order/shared
Hibernate entities on disposable MySQL. Exact-suite harness report check passed.
Run at2026-11-29 11:49:11 used the normal test lifecycle with:
`-pl services/store-service,services/order-service -am test -Dtest=StoreCanonicalSchemaValidationTest,OrderCanonicalSchemaValidationTest -Dsurefire.failIfNoSpecifiedTests=false`
plus the previously recorded local tool/cache/socket/API1.44 options. Overall
Maven exit1 at the existing Order module coverage0% versus30%; Store was SKIPPED.
Log `/private/tmp/ce-p0-01-orm-validation.log`. This is not an overall green reactor.

### Store ORM

The execution gap was handled by a separate normal lifecycle command at2026-11-29
12:49:28:
`-pl services/store-service -am test -Dtest=StoreCanonicalSchemaValidationTest -Dsurefire.failIfNoSpecifiedTests=false`
with the same local tool/cache/socket/API1.44 options. Actual
`StoreCanonicalSchemaValidationTest`:2 executed,0 failures/errors/skips;
clean initialization and exact V1 adoption both validated current Store/shared
Hibernate entities. Exact-suite harness report check passed. Overall Maven exit1
solely at the unchanged Store coverage2% versus30% gate. Log:
`/private/tmp/ce-p0-01-store-orm-validation.log`. No coverage suppression was used.
The coordinator handles consistent scoped-test/full-verify lifecycle under P0-02;
this branch does not change the root POM or lower thresholds.

### Target ownership

D-03's final target is four application databases/owners (Commerce, Payment,
Integration, Management & Configuration), with Commerce API/Worker sharing code/data.
The current service-named Store/Order routes are transitional fixture identifiers,
not a target of24 standalone database owners. The remaining22 legacy migration
families must be classified into the coordinator's authoritative application-level
assembly/ownership map; they must not be implemented as22 new standalone guards.
No application assignment or backfill is inferred from a service name. The final
assembly mapping, full application startup/compatibility gates and actual customer
history remain outstanding. Preserve both the37-test MySQL success and the separate
ORM-test success/overall coverage-failure distinction when recording task evidence.

## First application-level manifest slice

Merged the coordinator's reviewed root mapping/quality commits through
`fcfa29cb630bbfce4d63756dfde62c3c431df508` normally; merge revision:
`b370a9b9d10add87c755c787d7a160a684d1648d`. No cherry-pick/rewrite.
Fresh unchanged migration suite after that merge:
`-pl platform/common-persistence -am clean verify` with the existing local tool/cache/
API1.44/socket options passed all37 tests and the unchanged30% verify-phase gate,
exit0 at2026-11-29 12:58:44. Log `/private/tmp/ce-p0-01-clean-verify-post-map.log`.
This does not relabel the earlier Order/Store full-module coverage failures.

`ApplicationMigrationManifest` now reads the committed sole source
`contracts/dependencies.yaml`, packaged into common-persistence at
`META-INF/ce/contracts/dependencies.yaml`. No second ownership YAML or architecture
map is introduced. It exposes immutable application/module/role ownership, preserves
shared identity/platform/test modules without an independent DB, and rejects
unknown applications or duplicate/shared domain ownership. Current source tests
confirm56 modules,4 application owners,5 deployment roles and20 Commerce domains.

All four production application readiness paths reject before invoking any
connection/configuration supplier. Store/Order are only two proven legacy domain
fixtures, not a complete Commerce assembly; missing-module diagnostics do not grant
readiness. No operator property can reduce the authoritative20-domain map, and no
existing service default was flipped. Application migration execution remains
blocked until actual application chains are assembled and verified.

First-slice scoped unit proof: `ApplicationMigrationManifestTest`8 executed,
0 failures/errors/skips, Maven test exit0 and exact-suite harness check passed,
2026-11-29 13:20:20. Log `/private/tmp/ce-p0-01-application-manifest-unit.log`.
This scoped command does not run the verify-phase full coverage gate; the preceding
fresh37-test clean verify is recorded separately. Next bounded step is an explicitly
test-only Store/Order composition demonstrating one Commerce owner/platform chain;
it cannot enable a partial production Commerce map.

## Application composition foundation verified on isolated fixtures

`ApplicationMigrationComposer` now runs only after the source-derived readiness
check, before even Flyway/DataSource type-detection access. Current public production
entrypoints for all4 owners remain blocked by the full approved map; Commerce still
lacks18 required module chains and other application chains are missing. There is
no config property to substitute a smaller map or turn partial coverage into ready.
The default constructor always reads the packaged approved source. Package-private
manifest/composer injection exists solely for the explicit test fixture.

Composition SQL and a narrowed Store/Order ownership YAML live **only under
src/test/resources**, not in runtime resources. The test-only chain has one
application-owned platform V1, Store V2, and Order V3. `ce_schema_owner` identifies
`commerce` plus `composition-test` scope, not either legacy domain service as a DB
owner. Composer preflight checks owner/scope, exact successful application-history
prefix and expected tables, refuses empty/failed/unknown/checksum-conflicting
history, and rejects legacy/nonempty catalogs needing an explicit adoption mapping.
No customer histories or business records are automatically consolidated.

Real MySQL composition proof covers: shared API/Worker owner and repeat migration;
platform rows surviving Store/Order additions without repeated platform migration;
legacy catalog refusal without changes; full production-map rejection before a
connection (all4 owners), even with an existing composed fixture; unknown checksum/
owner scope rejection; empty and failed application-history rejection.

Fresh full command with the existing local tool/cache/socket/API1.44 options:
`-pl platform/common-persistence -am clean verify` passed at2026-11-29 13:31:12,
exit0, **52 executed,0 failures/errors/skips**, unchanged30% coverage gate passed.
Counts: legacy configuration7, Store20, Order10, application manifest8, application
composition7. Exact application-composition suite report check passed. Fresh JaCoCo
coverage311/354 lines=87.9%. Log:
`/private/tmp/ce-p0-01-application-composition-clean-verify.log`.

Artifact inspection: the built common-persistence JAR contains the exact byte-for-
byte approved `contracts/dependencies.yaml` resource and contains neither test-only
application composition SQL nor its narrowed YAML. All134 recorded original SQL
hashes still match. Full production assembly/readiness, remaining source-family
adoption mappings, actual application startup and full Store/Order module verify
coverage remain open; the earlier module coverage failures are not relabeled.

## Next implemented domain target: catalog Product

Merged coordinator revision `f58cf5254e93638c0c73e1e01bf461678aa5fc04` normally.
This increment targets the existing JPA `catalog.domain.entity.Product` and inherited
AuditEntity only: `products` columns id/sku/name/category/brand/price/description/
tags/status/spu_id/attributes/created_at/updated_at/version, required SKU/name,
unique SKU, declared category/brand/status indexes and repository SPU lookup.
Mongo/Elasticsearch document models are not relational tables and remain unchanged.
No product data, price, stock or business status is seeded by runtime migrations.

Promote the verified application platform/Store/Order SQL prefix to main runtime
resources without changing those script bytes, then add a new V4 Product DDL.
Coverage becomes three of twenty Commerce domain modules; the authoritative
production entrypoint must continue rejecting missing17 before any connection.
The small test-only ownership map is extended to these three domains solely for
real MySQL composition and actual Product Hibernate validation. No unknown legacy
catalog or cross-database history adoption is added. All original134 SQL hashes
and24 legacy source-family scope remain preserved. Results follow after checks.

### Catalog Product results

Real actual-entity proof: `CatalogApplicationSchemaTest`2 executed,0 failures/
errors/skips; scoped normal Maven test exit0 at2026-11-29 20:17:09. Log:
`/private/tmp/ce-p0-01-catalog-schema.log`. The actual `Product` Hibernate mapping
validated against Commerce application SQL; persistence round-trip preserved
1234.56 exactly and unknown NULL price, rejected duplicate SKU, and repeated
migration preserved stored rows. Runtime migrations seeded no products or prices.
This is a scoped schema/model check, not full Catalog coverage or business-service/
Mongo/Elasticsearch/production startup verification.

Fresh common-persistence clean verify exit0 at2026-11-29 20:19:24:53 executed,
0 failures/errors/skips, unchanged30% gate passed312/355 lines=87.9%. Log:
`/private/tmp/ce-p0-01-catalog-increment-clean-verify.log`. Composition suite now8
includes existing prefix3 Store/Order data and exact DECIMAL amounts/associations/
original history rows preserved when V4 adds the empty Product table. Exact-suite
harness checks confirm composition8 and Catalog ORM2.

Artifact now intentionally contains4 actual Commerce SQL resources; narrowed test
YAML is absent and the packaged sole source equals the approved contract bytes.
All134 original SQL hashes match; promoted V1..V3 exactly match the reviewed
8fed6c8 test-resource bytes. Earlier foundation-only artifact exclusion statements
are historical: this increment introduces actual runtime empty-catalog SQL, while
all four full-map production entrypoints remain blocked (Commerce missing17).
Historic test-origin SQL headers are retained as provenance, not a readiness grant.
Other source families and target application schema completion remain open.

## Next domain target: Cart and CartItem

Inspect existing `cart.domain.entity.Cart` and `CartItem` plus inherited AuditEntity.
Create only `carts` and `cart_items` as Commerce-owned tables in V5. Match declared
cart-number uniqueness and customer/master/status/cart-item indexes; preserve the
actual CartItem->Cart non-null relationship with a foreign key. Cart total_amount
and item unit_price_amount are current String fields, so storage remains VARCHAR,
not an inferred DECIMAL conversion. Consents/comments/address snapshots are TEXT
as explicitly mapped, not the incompatible legacy JSON ALTERs. Nullable Boolean,
price/payment/reservation references remain unknown by default, with no business
seed/default policy or new OMS reservation objects. No legacy cart identifiers or
customer records are automatically adopted. Validate actual entity persistence,
parent/child relation, text money/snapshots, uniqueness and orphan rejection on MySQL.

### Cart candidate verification and independent review

Original implementation: migration_inventory; coordinator root independently
reviewed the exact Cart delta against ec98033 (SQL/entity mapping, FK, nullable
unknowns, textual monetary fields, strict composition-prefix and runtime denial).
No implementation edits were needed. Actual Cart ORM2 and Catalog ORM2 passed
0fail/error/skip in /private/tmp/ce-p0-01-cart-schema.log. That run experienced
container startup retries and was slow; do not erase that environment evidence.
Root completed a fresh common-persistence clean verify on2026-11-29 21:47:
53 executed,0failure/error/skip, unchanged30% coverage check passed; log
/private/tmp/ce-p0-01-cart-increment-clean-verify.log. Expected composition8 and
Cart2 suite report checks passed. Unknown customer data/adoption and whole-module
coverage remain outside this evidence. Full Commerce map still lacks16 domains;
P0-01 remains in progress and runtime entrypoints stay closed.

## Payment chain registration target after reviewed root merge

Merged reviewed root `988ad0494987c90c821502f8141ad71e2f9765ea`;57 modules and shared
contracts-java remain sole-source mapped. Preserve Root's reviewed Payment V1..V3
and five actual-entity schema checks. Register the physical contributions for the
Payment domain and five PSP modules without fabricating per-adapter tables: V1
platform, V2 payments/refunds/payment_rules/reconciliation_records, V3 message_audits.

Production migration readiness must still reject the concrete unresolved component
selection: current PaymentApplication scans payment/platform only; P003 has not yet
specified the PSP+audit imports excluding adapter-framework FieldMapping and generic
reconciliation governance CRUD. SQL existence is not component/application/business
readiness. Explicit test injection can validate the selected Payment/audit schema;
there is no runtime config bypass and unknown legacy histories stay refused.

Coordinator clarified the selected Payment schema scope: payment.domain.entity +
platform idempotency/outbox/consumer/dlq + adapterframework.audit.domain.entity only.
FieldMapping/Reconciliation governance components are excluded by confirmed D03/D07,
not an additional customer decision or P001->P003 prerequisite. Schema readiness
can pass after actual chain/owner/history/entity proof. P003 explicit assembly,
P022 signature/callback gating, PSP credentials/live operations and controlled rule
approval remain separate. PaymentRule physical compatibility does not authorize
Payment governance/definition CRUD. The preceding draft P003 prerequisite is
superseded; no such blocker is implemented. No Payment model/input is removed.

### Payment registration actual proof

The coordinator's confirmed entity selection resolves schema scope without making
P001 depend on P003. Payment's schema readiness now passes for the reviewed
Payment V1..V3; Commerce/Integration/Management incomplete schemas still refuse.
Production-scope Payment composer tests cover one owner/history/platform set,
selected tables only, prefix2->audit preserving payment/refund amounts and IDs,
legacy nonempty refusal, wrong-owner refusal and unknown future-history refusal.
No FieldMapping/Reconciliation governance tables or fake per-PSP tables are added.

Fresh common-persistence clean verify passed58 executed,0 failures/errors/skips,
unchanged30% gate, exit0 at2026-11-29 22:05:36. Log:
`/private/tmp/ce-p0-01-payment-registration-clean-verify.log`. The five new composer
cases passed alongside all53 prior regressions. Root's separate actual Payment/
Refund/Rule/Reconciliation/MessageAudit five-case entity proof remains applicable.
P003 explicit scans, disabled unverified callback, P022 signature/merchant/PSP live
checks and D07 governance remain unfulfilled independent gates. PaymentRule table
compatibility never authorizes direct configuration-definition CRUD or approvals.

Next batch DDL was exported diagnostically from the seven actual Customer/Address/
Delivery entities using Hibernate against isolated MySQL: three temporary export
methods completed at2026-11-29 22:07:09. Those are generation tools, not acceptance
checks, and will be removed before final tests/commit. Generated fields include
all customer child associations and PII fields, exact Address decimal coordinates,
and DeliveryMethod decimal fees/rates. No customer input mappings, encryption
correctness or business delivery availability is inferred from exported DDL.

## Contact batch final candidate audit (2026-11-30)

Prior results were preserved: Contact actual7-entity3 cases passed22:11:47 and
Cart/Catalog2+2 passed22:14:53 on2026-11-29. No dirty-branch merge occurred.
For new uncommitted V6..V8 only, generated SQL is now readable per-column SQL with
stable explicit UK/FK names, retaining all generated column types/lengths/precision/
nullability and mapped relationships except the explicitly tested version policy.

Technical version decision: all7 new empty tables use BIGINT NOT NULL DEFAULT0,
consistent with canonical Product/Cart/Order and the existing Hibernate @Version
counter. This does not backfill legacy data or default any business fact. Actual
proof confirms7 column constraints/defaults, Hibernate new version0, update1,
a second EntityManager's stale commit failing with OptimisticLockException in the
cause chain, retained first update and NULL version rejection.

`ContactApplicationSchemaTest` final scoped clean test:4 executed,0failures/errors/
skips, exit0 at2026-11-30 08:43:21. It covers all7 actual models, child associations,
unknown consent, opaque PII and microsecond retention, decimal address coordinates/
delivery fees/rates, unique/FK constraints, repetition and technical versioning.
Test-only customer-module dependencies on address/delivery allow all7 real entity
classes in one validation context; no production dependency or model changed.
Log `/private/tmp/ce-p0-01-contact-stable-schema.log`; exact-suite harness passed.

Fresh common-persistence clean verify:59 executed,0failures/errors/skips, exit0 at
2026-11-30 08:44:53, unchanged30% gate passes322/366=88.0%. Composition9 includes
prefix5->8 retaining existing Product DECIMAL/Cart string money, external references
and original history rows while every newly added business table starts empty.
Log `/private/tmp/ce-p0-01-contact-stable-clean-verify.log`. Exact-suite check passed.
Artifact:8 Commerce SQLs, exact authoritative map, no narrowed test YAML. Original
134SQL hashes match and diagnostic generation tool classes have been removed.
Commerce registers7/20 modules and remains gated for missing13; Payment's separately
verified physical scope is not live-payment/governance authorization. P001 stays
in_progress; no app startup/business-service or full-domain coverage claim is made.

## Next batch target: Campaign / Subscription / Fapiao / Notification

After normal merge of coordinator484d1bb (merge7a58b10), inspect five current JPA
entities: Campaign, Subscription, Fapiao, Notification and NotificationTemplate.
Export actual Hibernate metadata, then provide Commerce V9..V12 with readable
columns/stable constraints and the proven technical version invariant. Preserve
nullable monetary/dispatch/issuance/consent facts and current decimal precision.
This is physical compatibility only: campaign/template definitions do not gain
D07 approval authority, subscriptions do not gain auto-renew consent, invoices
are not issued and notifications are not sent. No business rows or fake successes
are created by runtime migrations. Test-only notification-module dependencies
allow all five actual model classes in one ORM validation context.

### Engagement batch actual proof (2026-11-30)

Commerce V9..V12 now contain the five actual entity schemas, exported from
Hibernate metadata and formatted with stable named unique constraints. Existing
V1..V8 bytes are unchanged. Only inherited technical versions use the already
proven BIGINT NOT NULL DEFAULT0 policy; no business fields receive migration
defaults. In particular template codes remain nonunique and current template
content remains VARCHAR(255). No placeholder providers or business rows exist.

The scoped notification reactor `clean test` executed exactly two methods in
`EngagementApplicationSchemaTest`, zero failures/errors/skips, BUILD SUCCESS at
2026-11-30 08:54:30. It validates all five actual mappings against MySQL8, checks
empty tables/version constraints, round-trips decimal amounts and microsecond
schedules, explicit autoRenew=false and unissued/unsent nullable facts, checks
four unique business-number constraints and repeat-migration row preservation.
It starts no provider/service or application context. This scoped test success
does not claim the domain module's full verify coverage gate has passed.
Log: `test-output/p0-01/engagement-actual-schema.log` in this worktree.

Fresh `-pl platform/common-persistence -am clean verify` finished BUILD SUCCESS
at2026-11-30 09:00:01:60 executed, zero failures/errors/skips, unchanged30% gate
passing326/370=88.1% lines. Composition10 includes exact recorded V8->V12 upgrade
preserving all previous tables and history rows, customer opaque ciphertext,
unknown consent, microsecond retention and decimal delivery fee/rate; all five
new business tables start empty. Existing unknown/failed/checksum/owner/history
refusal and Payment regression cases remain passing. Log:
`test-output/p0-01/engagement-migration-clean-verify.log` in this worktree.

Both exact JUnit suites were checked. The built JAR contains12 Commerce and3
Payment migrations, the byte-exact authoritative contract and no narrowed test
YAML. All134 original SQL hashes match; the diagnostic DDL exporter was removed.
`make harness-check` passes28 harness tests and32 task structures. Commerce now
registers11/20 domain contributions, still refuses production readiness for9
missing domains, and has no legacy consolidation path. P001 remains in_progress;
physical definition/invoice/message tables confer no D07 approval or live action.

## Next batch target: Care / Retail Document / Import Export / Scheduler

Extend the same application chain with five actual entities: CareTicket,
RetailDocument, ImportJob, ScheduledJob and JobExecutionRecord. Preserve all
nullable unknown execution/refund/printing facts, current declared decimal/date
mappings and the quoted `retail-documents`/`import-exports` physical names.
Add the existing ShedLockConfig's required JDBC table, based on its current
repository schema, and verify the actual database-time lock provider excludes
a contender and permits acquisition after release. No scheduled jobs are seeded
or executed; no local OMS/SAP/refund/printing/import operation is introduced.
Actual metadata export completed11:23:05 (diagnostic only; exporter removed).
Acceptance still requires actual entity round-trips, upgrade preservation,
readiness guards and unchanged original SQL hashes.

### Operations migration-chain proof

Fresh common-persistence `clean verify` completed2026-11-30 11:26:40 with61
executed, zero failures/errors/skips and unchanged30% gate passing330/374=88.2%
lines. New composition11 proves V12->V16 keeps every previous table and exact
history prefix, including unissued Fapiao amount1234.56 and unsent notification
facts; all six new tables are empty. Log:
`test-output/p0-01/operations-migration-clean-verify.log`.
Initial actual-entity/provider scoped test ran3 methods successfully11:25:17,
zero failures/errors/skips. SQL keyword case was formatted after that first run;
final exact-byte ORM evidence follows below. Metadata auto-quoted the existing
hyphenated table names; neither mappings nor original SQL files were changed.

Final formatted SQL source passed the affected actual-entity scoped reactor test
at2026-11-30 11:27:47: Operations3 plus Engagement2, all5 executed and zero
failures/errors/skips. Actual ShedLockConfig database-time lock provider refused
a second provider while locked and permitted it after unlock; no scheduler engine
or business handler ran. Log `test-output/p0-01/operations-engagement-final-schema.log`.
The scoped test phases do not claim full domain-module verify gates. Exact JUnit
suite checks and harness checks pass. Built artifact contains16Commerce+3Payment
scripts, byte-exact authoritative contract and no fixture maps; all134 original
SQL hashes match. Commerce15/20 remains schema-incomplete for5 domains.

## Full Commerce schema target (last five domain contributions)

After normal merge90c0974 as87635ae, preserve the reviewed Composer.prepare
lifecycle and add only schema contributions for the final17 current entity models:
Inventory3, Compliance3, Detection4, Referential4 and Saga3. This completes the
20-module Commerce physical scope only after production-source migration and all
41 domain plus4 platform actual entity mappings validate together against MySQL.
Existing CE inventory classes remain external projection/receipt compatibility;
no existing local allocation/hold/release handler is executed or granted authority.
Compliance/detection/referential/Saga definition compatibility does not authorize
D07 definition CRUD/approval. SagaDefinitionEntity has a nullable INTEGER content
version, not AuditEntity's technical counter, and must retain that mapping.
No customer legacy adoption, external data, business seeds or new contracts.

### Full production-source Commerce entity proof

The scoped `-pl services/saga-orchestrator-service -am clean test
-Dtest=CommerceApplicationSchemaTest -Dsurefire.failIfNoSpecifiedTests=false`
completed BUILD SUCCESS2026-11-30 11:33:44,5 executed and zero failures/errors/
skips. The unmatched-module selector flag is only reactor traversal; the selected
suite's XML records all five successful methods and the exact-suite verifier passes.
All41 actual Commerce domain entities plus4 platform entity types validate in one
Hibernate context against the21-step production-source MySQL schema. The expected
45-type set is explicit, not a broad component scan or reduced runtime manifest.
Owner/scope are commerce/application, every business/platform table starts empty,
and Commerce Worker repeats the same21-row history unchanged.

The remaining17 actual models round-trip external projection/receipt fields and
UNKNOWN state without invoking inventory handlers; unknown compliance/risk decisions
remain NULL and fixture rule rows remain inactive. Reference dates/content/string
references survive; pending Saga instance/step data and nullable compensation fact
survive; SagaDefinitionEntity's content version9 is INTEGER and permits NULL, with
no forced AuditEntity version backfill. Declared unique business keys are tested.
No services, definition approval/activation, risk decisions, providers, jobs or compensations
run. No runtime seed rows are inserted by SQL; all test rows are disposable fixtures.
Log `test-output/p0-01/commerce-complete-entity-schema.log` in this worktree.
Full per-domain business/coverage verification and application startup readiness
remain separate gates; this scoped schema result does not mark those green.

### Complete Commerce migration-chain proof

Fresh common-persistence `clean verify` completed BUILD SUCCESS2026-11-30
11:35:24:64 executed, zero failures/errors/skips, unchanged30% gate passing
336/380=88.4% lines. Composition13 includes V16->V21 exact history/table/data
preservation (document amount1234.56, pending microsecond schedule and live-format
ShedLock row), and all17 added tables empty. The production source now accepts
complete Commerce schema readiness while refusing composition-test owner scope;
Integration/Management still reject before connection. A newly required unknown
Commerce module also rejects before supplier/connection, retaining that invariant.
All previous strict legacy/history/checksum/owner/failed/repeat guards remain passing.
Log `test-output/p0-01/commerce-complete-migration-clean-verify.log`.

Artifact checks confirm21 Commerce and3 Payment scripts, exact sole-source contract,
no fixture YAML, all134 original hashes unchanged, and canonical Commerce V1..V16
bytes identical to prior committed versions. Diagnostic exporter source is removed.
No deployed customer history is available; no instance upgrade or cross-database
adoption is claimed. P001 remains in_progress for other application physical scopes
and final acceptance; schema coverage alone is not live application authorization.

Affected earlier entity regression attempt `commerce-previous-entity-regressions.log`
failed2026-11-30 11:36:12 before any Cart test method: Ryuk Docker500 reported
RootlessKit listen0.0.0.0:33082 address already in use. Later modules were SKIPPED;
this is a failed infrastructure attempt, not a passing regression. Read-only Docker
ps/ps-a then showed no running or failed named containers. No container cleanup,
Ryuk disablement or assertion/timeout change was made. One unchanged command retry
uses Docker's next automatic port; its evidence is recorded separately.

The unchanged affected earlier-entity retry completed BUILD SUCCESS2026-11-30
11:38:47: Cart2+Catalog2+Contact4+Engagement2+Operations3=13 methods, zero failures/
errors/skips, with Ryuk enabled and automatic ports. The earlier infrastructure
failure log remains retained. Log:
`test-output/p0-01/commerce-previous-entity-regressions-retry.log`.
All six entity-suite XMLs (these13 plus the separately anchored full-Commerce5)
and common-persistence64 report actual non-skipped successes; exact-suite checks
pass. Test-source history assertions/fixture scope now follow V21, without deleting
prior invariants. Full module verify/business coverage remains a separate pending
claim. Final harness check passes28 tests and32 task structures.

## Management / Integration production registration target

Normal merge90f9d5c as9fed246 preserves reviewed physical Management6f302e8 and
Integration5b3629b V1..V3 byte-for-byte. Register the sole-source required modules:
Management configuration/admin aggregation2, and Integration15 non-PSP adapter
modules sharing one transport table contribution. Management contains configuration/
approval7 plus administrative audit/permission4 actual models; no legacy admin
transaction/duplicate configuration ownership. Integration contains MessageAudit,
ReconciliationTask and Discrepancy only; FieldMapping governance stays excluded.
No separate table sets are invented per stateless adapter and no jobs/providers run.

Strict production composer tests cover empty/repeat, prefix1 platform rows, prefix2
approval relationships/opaque draft history or unverified inbound audit, wrong owner,
wrong application, legacy catalog, future/failed/empty/baseline/checksum histories
and unexpected input tables before pending DDL. Missing required contributions
still fail before connection in all four applications. Existing actual-model tests
now prepare migrations through the registered production composer; only their
historical-prefix targets are chosen in test code. No runtime override is added.

### Four-application schema registration proof (2026-11-30)

Fresh common-persistence clean verify completed16:26:52 BUILD SUCCESS:88 executed,
zero failures/errors/skips, unchanged30% coverage gate passing344/388=88.7% lines.
The new ManagementIntegrationMigrationTest executes24 non-skipped cases. Both
owners pass empty/repeat/prefix1/prefix2 preservation and strict owner/application/
legacy/future/failed/empty/baseline/checksum/extra-table refusal before pending DDL.
Existing Commerce/Payment/legacy regression assertions remain passing. A missing
future required module still blocks supplier/connection in all four owners.
Log: `test-output/p0-01/four-application-migration-clean-verify.log`.

Existing actual Management2 and Integration2 cases passed through the production
composer at16:29:07,4 executed and zero failures/errors/skips. Selected entity scope
and original assertions remain unchanged: Management configuration/approval7 plus
admin audit/permission4, Integration non-PSP transport audit/reconciliation3, with
platform mappings in each separate catalog. Prefix targets are test-only clones
of the prepared production configuration. Approval/audit/history preservation,
FK refusal, actual ORM persistence, unresolved external amounts/facts and absence
of business/FieldMapping tables remain checked. Log:
`test-output/p0-01/management-integration-production-entity-schema.log`.
This scoped test lifecycle does not claim full per-domain verify/coverage gates.

Artifact/byte checks: all134 original SQL SHA256 values still match; all30 reviewed
canonical SQL files are byte-identical to pre-registration HEAD. Runtime JAR has
21Commerce+3Payment+3Management+3Integration scripts, exact authoritative ownership
contract and no narrowed test fixtures. Exact selected-suite checks pass. No job,
external provider, callback, approval or new API/component is started or authorized.

Acceptance assessment for coordinator: AC1 now has real MySQL empty/repeat and
known canonical-prefix upgrade evidence for all four application owners, plus the
bounded explicitly fingerprinted Store/Order legacy fixtures. AC2 has preserved
rows/amounts/references and selected actual schema-validation contexts; it does not
claim deployment-role startup or full business acceptance. AC3 remains strict and
explicit: no customer deployment histories are available, unsupported legacy inputs
are refused, and no deployed instance/cross-database consolidation upgrade is
claimed. Coordinator owns remaining acceptance/review/integration and task status;
P001 is not closed by this candidate. Default legacy service startup paths remain
unflipped and are not relabelled as known-compatible deployment upgrades.
