# P0-01 migration foundation (in progress)

The existing SQL in this directory, `services/*/src/main/resources/db/migration`,
and `platform/common-persistence/src/main/resources/db/migration` is immutable
legacy evidence. The two families are not equivalent and must not be concatenated,
renumbered, or replayed against an existing database. `legacy-inventory.json` records
source paths, SHA-256 hashes and Flyway line checksums from the original revision.
It is an inventory, **not** an allowlist of supported upgrades.

## Explicitly supported canonical path

The initial coded support boundary is **Store and Order fixtures**, pending real
MySQL verification. It does not close P0-01 or establish compatibility for the
other 22 legacy migration families. Final ownership is the D-03 four application
databases; service-named paths here are transitional fixture identifiers.
Existing service default configurations remain on the diagnosed legacy route while
canonical coverage is developed. No service YAML is silently switched here.

For a disposable Store test deployment, opt in explicitly:

```yaml
ce:
  migrations:
    enabled: true
    owner: store-service
```

The logical legacy database is `store_db`; the connection's selected catalog may
have a different name in isolated environments. One Store owner writes `stores` and
its local outbox, consumption, dead-letter and idempotency tables. `ce_schema_owner`
records that owner. This is a bounded migration fixture for the current domain,
not a decision to retain 24 application deployments or duplicate domain tables in
Management. The P0-03/P0-04 application/data-ownership work must reconcile those
boundaries before final P0-01 acceptance.

`CanonicalMigrationManifest` selects exactly
`classpath:db/ce-migration/store-service` and `ce_schema_history`; it does not scan
legacy paths or use `spring.application.name` as an ownership grant. Automatic
baseline, clean, out-of-order migration and ignored future/missing migrations are
disabled. Later customizers cannot relax the checked settings. Applications use
the registered `CanonicalMigrationStrategy`; calling Flyway directly bypasses its
preflight and is not the supported application entrypoint.

The strategy reads the selected **MySQL** catalog before migration:

- Empty catalog: initialize canonical V1.
- Exact legacy Store V1: require the single successful SQL history row, script,
  version and checksum plus the expected columns/defaults/indexes, InnoDB and no
  triggers or unrelated tables. Preserve every old history row. Explicitly create
  version zero in the **new** history table, then run canonical V1.
- Canonical catalog: require the expected table set and owner marker, reject unknown
  or failed history, and let Flyway validate the canonical checksum before migration.
- Anything else: fail before baseline or DDL. There is no automatic repair, guessed
  adoption, or fallback to a legacy location.

Canonical V1 only expands the known Store schema. Existing IDs, status, timestamps
and rows remain; legacy `status VARCHAR(24)` is not narrowed. Shared table fields
include the current entity mappings, including `outbox_events.trace_id`. New
Store booleans default to false; there is no invented mapping from the retained
legacy status to the separate active/pickup/bsaod flags. A deployed adoption
requires a confirmed business backfill policy, which these fixtures do not prove.

## Bounded Order path

Set `ce.migrations.owner: order-service` to select the separate canonical Order
location and adoption marker. The original Order V1 reference and checked-in
MySQL8 metadata fingerprint cover `orders`, `order_items`, and `order_idempotency`.
Only their exact legacy shape/history is eligible. Unrecognized triggers or foreign/
check constraints are refused. Canonical Order also contains its own local platform
tables and order-owned item-service/payment-reference/history/edit/comment tables;
it does not copy Payment's financial ownership or OMS reservation data.

The initial legacy Order path requires **an empty order_idempotency table**.
Nonempty historical records lack the current entity's generated ID, order number,
request hash and guaranteed creation time. No replay/backfill policy is inferred;
that case is rejected before DDL and requires an explicit reviewed mapping.
For the empty table only, a new atomic ALTER establishes the current ID/unique
business-key shape. New canonical requests retain their real hashes and timestamps.

All existing orders/items, DECIMAL amounts, quantities, versions, timestamps,
customer/OMS references and associations are retained. Orphan order items, null
line currency and non-uppercase-three-letter currency representations are rejected,
not repaired with guessed business facts. Eligible existing currency values are
retained while storage changes from CHAR(3) to VARCHAR(3) for the current String
mappings. This is a storage change, not a currency conversion.

The fixture tests use an isolated database with no other writers. A real legacy
cutover requires quiescent old writers and the final application ownership/deployment
plan; a read-only preflight alone does not fence concurrent old-application writes.
Default service configurations are still not switched to this path.

## Interrupted adoption and recovery

A crash after the explicit canonical version-zero marker but before V1 can resume
only if the legacy history and original schema still match exactly. An empty
canonical history without its adoption marker is refused and requires explicit
recovery; it cannot bypass baseline version zero. Index fingerprints require full
columns (no prefixes), the expected uniqueness/order/visibility and BTREE type.
A partial DDL
failure or a failed Flyway row stops subsequent starts. Investigate the actual
schema/history and restore or create an explicitly reviewed forward recovery path;
never delete failed rows, auto-repair history, or restart with checks disabled.
The old history is required to remain present after an adoption.

Canonical resources and the legacy-reference Store V1 fixture are packaged in
common-persistence. The reference fixture is outside every active canonical scan.
The original scripts remain at their original paths and byte contents. Order
references are likewise outside the canonical scan.

## Required checks and limits

`CanonicalMigrationConfigurationTest` exercises opt-in routing and settings.
`CanonicalStoreMigrationTest` and `CanonicalOrderMigrationTest` require real MySQL through Testcontainers; they have no
Docker-unavailable skip and does not use H2. They exercise empty/repeat migrations,
known V1 upgrades, preserved rows/history, interrupted adoption, checksum/version/
status/schema/owner rejection. `StoreCanonicalSchemaValidationTest` and `OrderCanonicalSchemaValidationTest`
separately validate the actual domain and shared entities against clean and upgraded
schemas. Order migration tests compare complete existing rows, precise amounts,
line/order relationships, external references and original history.
The focused ORM fixture is not a full service-startup or full application
acceptance test.

Run with the repository JDK17/toolchain and pinned JUnit-capable test runner:

```text
./mvnw -B -ntp -pl platform/common-persistence -am test
./mvnw -B -ntp -pl services/store-service -am test
./mvnw -B -ntp -pl services/order-service -am test
```

No runtime test success is implied by this document. Root POM test-discovery work
is coordinated separately. Record actual executed-suite counts and report files.
Remaining P0-01 work includes all other owners, representative order/payment amount
and relationship preservation, actual application schema-validation startup, the
single final deployed ownership mapping, and independent review. No deployed
customer history has been supplied: successful fixtures cannot establish that
instance's upgrade compatibility.

## Application manifest and composition boundary

The runtime ownership source is solely `contracts/dependencies.yaml`'s reviewed
`deployment_baseline`, packaged unchanged at
`META-INF/ce/contracts/dependencies.yaml`. `ApplicationMigrationManifest` resolves
all57 modules,4 application owners and5 deployment roles. Shared identity/adapter
libraries have no independent database owner. Commerce API and Worker resolve to
one Commerce owner.

`ApplicationMigrationComposer` checks complete required-module/resource readiness
before acquiring a connection. Commerce's21-step empty-catalog schema covers
all20 required domains, validated with41 actual domain and4 platform entities in
one MySQL/Hibernate context. Payment, Management and Integration each register
separately reviewed three-step physical schemas. All four application schema
contributions are registered; an unimplemented required module still refuses
before connection. Schema readiness never means business handler, governance,
callback, merchant or PSP/live readiness. There is no runtime property to inject a reduced map or enable partial
readiness; existing service defaults remain unchanged.

Only test sources contain the narrowed composition YAML. The platform/Store/Order
SQL prefix has now been promoted byte-identically to main Commerce resources,
followed by V4 catalog Product DDL. Historic test-origin comments on V1..V3 are
retained to preserve their bytes, not as a production-readiness claim. Package-private
test injection exercises historical composition scope; the runtime JAR excludes
the fixture YAML. Its `ce_schema_owner` uses the application owner plus
`composition-test` scope. Normal runtime scope is `application`, so an isolated
composition is refused by production migration rather than silently promoted. Existing legacy
or nonempty sources require an explicit cross-database adoption mapping, not copied
history rows or guessed business-key/backfill rules.

## Catalog Product increment

Commerce V4 creates only the actual relational `Product` entity's `products` table
plus inherited audit/version columns. It includes the declared SKU/name constraints,
unique SKU, category/brand/status indexes and repository SPU lookup index. It does
not create the unused legacy `catalogs` placeholder, infer product rows or prices,
or change Mongo/Elasticsearch document stores. Price remains nullable with no
synthetic default; actual entity tests preserve an explicit DECIMAL price and an
unknown NULL price. No legacy catalog adoption mapping is introduced.

## Customer / Address / Delivery batch

Commerce V6..V8 cover seven existing JPA entities. DDL was exported from actual
Hibernate metadata, then expanded into readable columns and stable named UK/FK
constraints. The current `addresss` and `deliverys` model table names are retained.
Customer child relationships have only their mapped foreign keys; string Address
customer references and long PII references are not guessed into new relationships.
Nullable consent/encrypted payload fields, decimal coordinates/fees/rates and
microsecond dates retain their entity mappings. No runtime customer, consent or
delivery data is seeded. Opaque PII fixture round-trips are not encryption proof.

New empty tables use BIGINT NOT NULL DEFAULT0 for the inherited technical version,
consistent with the canonical Product/Cart/Order counters. Actual Hibernate proof
shows new0, updated1, stale version conflict and NULL refusal; this is not a legacy
version backfill or a business-state default. Original SQL/history stays untouched.

## Campaign / Subscription / Fapiao / Notification batch

Commerce V9..V12 cover the five current JPA entities with their actual decimal,
date, nullable dispatch/issuance fields and named unique business-number constraints.
NotificationTemplate retains its current VARCHAR(255) content and nonunique code;
no stronger model constraint or definition approval authority is inferred. The
technical version invariant matches V6..V8. These migrations create no business
rows and do not apply campaigns, infer auto-renew consent, issue invoices or send
notifications. Fapiao is physical request/projection storage, not SAP/OMS truth.
No customer legacy mapping or adoption is introduced. Narrowed test composition
proves V8..V12 upgrade preservation and validates all five actual entity mappings;
the completed production Commerce manifest now covers the remaining contributions
through V21. Historical partial-chain evidence remains in the development log.

## Care / Retail Document / Import Export / Scheduler batch

Commerce V13..V16 cover five actual entities and the existing ShedLock JDBC
provider table. Hibernate's quoted `retail-documents` and `import-exports` names
are preserved. CareTicket keeps its currently nullable, nonunique ticket number;
no legacy `cares` or `schedulers` placeholder is created. Execution records retain
the declared business-date/job unique key and explicit scheduler indexes; no
undeclared job/reference foreign key is invented. Runtime schema creation seeds
no jobs, execution results, refunds or printed documents. Physical compatibility
never authorizes an OMS reservation/release action. Actual ORM tests cover all five
models plus the existing database-time lock provider's contender rejection and
release. This does not validate job handler behavior or concurrent business actions.

## Complete Commerce physical scope

Commerce V17..V21 provide the17 actual Inventory, Compliance, Detection,
Referential and Saga models, completing20 domain contributions. Current inventory
classes are projection/receipt compatibility storage; OMS retains reservation,
allocation and fulfilment authority. Physical rule/reference/Saga-definition
compatibility grants no definition CRUD, approval or activation rights under D07.
SagaDefinitionEntity retains its nullable INTEGER content version; only inherited
AuditEntity counters follow the technical BIGINT policy. No new business seeds,
foreign-key relationships or business defaults are invented. The current empty
Reference model is retained because it is an actual mapped entity, not a new
placeholder. Runtime components and risky legacy handlers remain separate tasks.

The production-source test creates one application-scope owner/history/platform
set and validates all45 mapped types together. Focused round-trips preserve
external references, UNKNOWN/nullable decisions, inactive fixture definitions,
reference content/dates and pending Saga steps without running allocators, risk
engines or compensations. Historical composition fixtures remain refused by the
production scope, and nonempty legacy catalogs still need explicit adoption.
Unknown deployed histories and customer cross-database mappings are not verified.

## Management / Integration registration

Management V1..V3 register the reviewed configuration/approval7 models and four
administrative audit/permission models. Old admin transaction tables and duplicate
configuration APIs receive no write ownership or activation. Integration V1..V3
register transport MessageAudit, ReconciliationTask and Discrepancy for15 non-PSP
adapter modules, once in one catalog; adapters without independent entities do
not receive fake per-adapter tables. Integration does not own FieldMapping
configuration definitions or business reconciliation outcomes. Shared audit class
reuse in Payment and Integration does not join their catalogs or histories.

Both application entrypoints accept only empty catalogs or their exact known
history/table/owner prefix and refuse unknown, failed, empty, baseline or changed
history before pending DDL. Approved prefixes retain platform/approval/audit rows
and recorded history; existing catalogs need explicit adoption mappings. No jobs,
providers, approval decisions, role grants or business data are seeded or enabled.
Actual selected-entity schema tests prepare through the same production composer;
historical prefix target selection exists only in test code.
