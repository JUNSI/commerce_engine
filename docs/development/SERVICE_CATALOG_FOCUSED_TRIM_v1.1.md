# Service Catalog Focused Trim v1.1

- **Date**: 2026-12-22
- **Baseline**: `67eb2894 feat(service-catalog): adopt Kubernetes-native read-only service discovery`
- **Decision**: Keep Service Catalog as a focused read-only Runtime/Kubernetes catalog; remove legacy architecture tabs and pod-file writes.
- **Data audit**: `contracts/dependencies.yaml` had 48 services (5 active / 6 embedded / 3 conditional / 34 legacy-retired) and 103 dependency edges (only 21 non-retired; 4 active↔active). Topology and dependency tabs mostly visualized the retired microservice architecture.

## Implemented

### UI
- Removed **Topology**, **Dependencies** and **YAML** tabs and deleted `ServiceTopologyTab.tsx`, `DependenciesTab.tsx`, `YamlTab.tsx`; `/sc/services` is now a single read-only `ServicesTab` + detail drawer. Legacy `?tab=saga` redirects to Saga management; other legacy tab query parameters simply resolve to the catalog.
- Default list now excludes `legacy-retired` entries (local static: 14 operational entries instead of 48); explicit **Include legacy archive (34)** switch (or `includeLegacy=true`) reveals the archive. Summary `total` = operational services, `registryTotal` = all metadata, `archived/retired` = archive count.
- Kept high-value Kubernetes features: deployment status/source, Ready/Desired replicas, workload detail, drift banner, static-fallback banner, health evidence, filters and detail drawer.
- Detail drawer relation lists filter out legacy-retired and embedded library noise so active Runtime/BFF relations reflect the current architecture.
- Portal/i18n copy updated (en/zh), removed ~65KB JS bundle from deleted tabs.

### Backend / data
- `contracts/dependencies.yaml` bundled read-only into Admin BFF jar at build time (`maven-resources-plugin` resource copy; `targetPath=contracts`); `ServiceRegistryService` falls back to classpath only for default `contracts/dependencies.yaml` when running in a container without repo checkout, marks it `isReadOnly()`, blocks backup/write operations and returns null last-modified.
- Added missing active Runtime dependency edges (admin-bff→integration/management runtime, commerce-runtime→integration/payment runtime, payment-runtime→management-runtime) for accurate active detail relations.
- Registry mutation endpoints (`/services/dependencies` save, proposals create/approve/reject/publish/discard, backup restore/restore-proposal) now require `ce.admin.service-registry.writes-enabled=true` (default `false`) and return HTTP 410 with GitOps guidance; local file-write behavior remains available only when explicitly enabled.
- `GET /services` accepts `includeLegacy` (default false); `serviceRegistryService.isReadOnly()` exposed; OpenAPI contract updated + generated TS client regenerated.

### Tests / docs
- Playwright: replaced YAML proposal test with explicit legacy archive hide/reveal test; updated premium UI test for single catalog view; full suite 218 passed.
- Backend: new bundled classpath fallback read-only test; catalog/static/kubernetes/fallback tests updated; full targeted suites passed.
- Local H2 smoke 12 steps passed with no 503 errors; live defaults verified: 14 operational services, `includeLegacy=true` returns 48, summary `total=14/registryTotal=48/archived=34/up=5`, writes return 410.
- Updated `docs/operations/KUBERNETES_SERVICE_DISCOVERY.md`, Helm README and `scripts/check_runtime_governance_assets.py` gates.

## Rollback

Revert this change back to `67eb2894`; no DB migration. Metadata writes remain GitOps-managed by default; local tests keep `CE_SERVICE_DISCOVERY_MODE=static`.
