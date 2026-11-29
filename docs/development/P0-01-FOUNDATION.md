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
