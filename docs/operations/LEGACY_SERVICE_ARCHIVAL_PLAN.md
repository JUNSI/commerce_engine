# Legacy Service Code Archival Plan (P2-6)

The default Runtime architecture aggregates order/cart (commerce-runtime), payment (payment-runtime), integration/adapter framework (integration-runtime), configuration/policy (management-runtime) and Admin BFF. Legacy standalone services remain in the repository as rollback/reference only and are disabled by default in Helm/Docker Compose (`profiles: [legacy]`).

| Group | Modules | Lifecycle (dependencies.yaml) | Archival condition |
|---|---|---|---|
| Active runtimes | `apps/*-runtime`, `services/admin-bff-service` | active | n/a |
| Embedded domain libs | `order-service`, `cart-service`, `payment-service`, `configuration-service`, `adapter-framework`, OMS adapters | embedded | Keep as compile libraries while runtimes depend on them |
| Conditional governance | `compliance-service`, `referential-service`, `saga-orchestrator-service`, Admin BFF legacy gRPC clients | conditional (module flags default false) | Archive after 2 consecutive releases with modules disabled in prod and audit/reporting consumers migrated |
| Legacy retired | Other standalone services/BFFs/adapters in `contracts/dependencies.yaml` (`legacy-retired`) | legacy-retired | Move to `archive/` branch/tag only after no runtime/BFF/contract references remain, OpenAPI moved to `legacy/` already, migrations retained |

Rules before deletion/archival:
1. Confirm no active module imports or POM artifact dependencies (ArchUnit + `PlatformDependencyDirectionTest` + runtime boundary tests enforce the active graph).
2. Confirm no published workflow/job references (`rg` in deploy/scripts/CI/docs) and no legacy module in Helm `services` defaults.
3. Keep `contracts/openapi/legacy/` and `contracts/proto` or move to an `archive/` Git tag with README; never delete migrations/data.
4. Keep a Git tag (`v<date>-archive-<service>`) and update `docs/development/DECISIONS.md`; rollback is restoring from tag/branch, not re-enabling by default.
5. Conditional modules require product/architecture sign-off; module gates (`CE_ADMIN_MODULES_*`) and hidden navigation remain until archival.
