# P0-01 migration foundation (in progress)

The existing SQL in this directory, `services/*/src/main/resources/db/migration`,
and `platform/common-persistence/src/main/resources/db/migration` is immutable
legacy evidence. The two families are not equivalent and must not be concatenated,
renumbered, or replayed against an existing database. `legacy-inventory.json` records
source paths, SHA-256 hashes and Flyway line checksums from the original revision.
It is an inventory, **not** an allowlist of supported upgrades.

## Explicitly supported canonical path

The initial support boundary is **Store only**, pending real MySQL verification.
It does not close P0-01 or establish compatibility for the other 23 domains.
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

## Interrupted adoption and recovery

A crash after the explicit canonical version-zero marker but before V1 can resume
only if the legacy history and original schema still match exactly. A partial DDL
failure or a failed Flyway row stops subsequent starts. Investigate the actual
schema/history and restore or create an explicitly reviewed forward recovery path;
never delete failed rows, auto-repair history, or restart with checks disabled.
The old history is required to remain present after an adoption.

Canonical resources and the legacy-reference Store V1 fixture are packaged in
common-persistence. The reference fixture is outside every active canonical scan.
The original scripts remain at their original paths and byte contents.

## Required checks and limits

`CanonicalMigrationConfigurationTest` exercises opt-in routing and settings.
`CanonicalStoreMigrationTest` requires real MySQL through Testcontainers; it has no
Docker-unavailable skip and does not use H2. It exercises empty/repeat migrations,
known V1 upgrades, preserved rows/history, interrupted adoption, checksum/version/
status/schema/owner rejection. `StoreCanonicalSchemaValidationTest` separately
validates the actual Store and shared entities against clean and upgraded schemas.
The focused ORM fixture is not a full service-startup or full application
acceptance test.

Run with the repository JDK17/toolchain and pinned JUnit-capable test runner:

```text
./mvnw -B -ntp -pl platform/common-persistence -am test
./mvnw -B -ntp -pl services/store-service -am test
```

No runtime test success is implied by this document. Root POM test-discovery work
is coordinated separately. Record actual executed-suite counts and report files.
Remaining P0-01 work includes all other owners, representative order/payment amount
and relationship preservation, actual application schema-validation startup, the
single final deployed ownership mapping, and independent review. No deployed
customer history has been supplied: successful fixtures cannot establish that
instance's upgrade compatibility.
