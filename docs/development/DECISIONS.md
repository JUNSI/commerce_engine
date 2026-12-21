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

## MIG-05 standalone Admin compatibility

The two standalone services use separate disposable or explicitly provisioned schemas.
Management remains responsible for administrative audit. No migration here grants access,
activates old approvals, imports transactions, or authorizes a production writer. See
[the ownership discussion](https://github.com/JUNSI/commerce_engine/issues/16#issuecomment-7900412836).

- Supply a dedicated Admin Domain datasource through `CE_ADMIN_DOMAIN_DB_URL`,
  `CE_ADMIN_DOMAIN_DB_USER` and `CE_ADMIN_DOMAIN_DB_PASSWORD` or Spring datasource overrides.
  Never point this service at the shared Commerce database. Use a separate Flyway account
  for DDL and grant the runtime only approved table operations.
- BFF V10 and Domain V3–V5 follow their own tracked Flyway histories. Review unknown
  tables, partial upgrades and earlier deploy snapshots offline before any migration.
  Preserve four decimal places on historical reconciliation amounts. Do not infer an
  audit outcome, event identity or sales scope from an unowned row.
- Sample data and mock CRM wiring require an isolated local database, the `local` profile,
  neither `prod` nor `production`, and explicit `ce.admin.local-demo.enabled=true`.
  Docker administration stays unavailable by default. Only an authorized isolated setup
  may enable `ce.admin.docker-management.enabled` with a reachable Docker host.
- Keep a pre-upgrade snapshot. MySQL DDL commits per statement. If an upgrade fails,
  quarantine the schema and reconcile its history before a forward fix or snapshot restore.
  Do not remove applied scripts or blindly rerun a partial migration.
