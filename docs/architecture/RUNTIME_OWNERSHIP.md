# Runtime & Aggregate Ownership (D-01)

- **Source of truth**: `contracts/architecture/ownership.yaml`
- **Validation**: `python3 scripts/ce_harness.py validate` (also invoked by `make harness-check`)

## Rules

1. Every active Runtime owns exactly one database/schema and migration location; no runtime reads or writes another runtime's tables directly.
2. Every aggregate/capability has a single writer runtime; external systems remain authoritative where declared (`OMS`, `PSP`, `CRM`, `FAPIAO_PROVIDER`, `MARKETPLACE2`, `MYACCESS`).
3. Runtime Java modules must not import another runtime's application package; cross-runtime interaction uses governed HTTP APIs, events/Outbox, or shared platform contracts.
4. Legacy services listed in `contracts/dependencies.yaml` with `legacy-retired` / `embedded` / `conditional` lifecycle remain non-independent write owners; lifecycle drift is checked by `scripts/check_transformation_governance.py`.
5. New aggregates/capabilities must be added to `ownership.yaml`, assigned a single owner, and accompanied by idempotent migrations in the owner migration location.
