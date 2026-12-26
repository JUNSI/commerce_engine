# Kubernetes Service Catalog Remediation v1.0

- **Date**: 2026-12-22
- **Baseline**: `cf817bfb fix(admin-bff): populate service registry summary from live health probe` (which itself sits on `f639a2f6`)
- **Goal**: Keep Kubernetes deployment + 4 Runtime modular-monolith architecture; replace misleading Consul/static "service registration" with a K8s-native, read-only Service Catalog that works in local H2 without Kubernetes.
- **Architecture decision**: Kubernetes Service DNS remains the runtime discovery mechanism. Admin BFF aggregates registry metadata (`contracts/dependencies.yaml`) with live read-only Kubernetes API state (`Deployments`, `Services`, `EndpointSlices`) and actuator evidence. No Consul registration/discovery in default Runtime/Admin BFF modules.

## Implemented

### P0 — Semantics & legacy cleanup
- [x] Renamed UI surface to **Service Catalog / 服务目录**; kept route `/sc/services` and API paths compatible.
- [x] Removed Consul discovery dependency from `platform/common-web`, `platform/common-event`, `services/admin-bff-service`; removed `ConsulCatalogClient`, `ConsulManagementService`, `DockerManagementService`, Spring Cloud Consul config/env from active Runtime/Admin BFF, and Docker Java client dependencies from Admin BFF.
- [x] Retired `/services/{name}/restart|deregister|stop` with explicit HTTP 410 pointing to `kubectl rollout`/GitOps; UI no longer exposes those operations.
- [x] Added explicit `k8sService` mapping for active runtime/BFF entries and validation for `k8sService`/`embeddedIn` in registry YAML; `embedded` inherits owning Runtime status, `legacy-retired` = RETIRED, conditional not monitored = NOT_MONITORED.

### P1 — Backend catalog & health semantics
- [x] `ServiceDiscoveryProvider` abstraction with `StaticServiceDiscoveryProvider` (default local H2/Compose) and `KubernetesDiscoveryProvider` (JDK `HttpClient`, in-cluster ServiceAccount token/CA, namespace-scoped read-only API calls, 15s cache, bounded timeout, explicit unavailable reasons).
- [x] `ServiceCatalogService` merges registry metadata + Kubernetes workloads + static actuator probes:
  - statuses: `UP`, `DEGRADED`, `DOWN`, `NOT_DEPLOYED`, `NOT_MONITORED`, `EMBEDDED`, `RETIRED`, `UNKNOWN`;
  - Kubernetes readiness from Deployment ready/available/updated replicas + EndpointSlice ready/serving/total;
  - `discoverySource`: `static` / `kubernetes` / `static-fallback`;
  - `/services`, `/services/summary`, `/services/drift`, `/services/{name}` extended fields while preserving existing contract fields;
  - drift reports `missingInKubernetes`, `unregisteredWorkloads`, `matched`, `driftApplicable`.
- [x] Config flags: `ce.admin.service-registry.discovery.mode` (`CE_SERVICE_DISCOVERY_MODE`, default `static`) and `ce.admin.service-registry.kubernetes.*` (`CE_KUBERNETES_DISCOVERY_ENABLED=false` default).

### P2 — Helm/GitOps/RBAC
- [x] Helm `serviceCatalog.kubernetesDiscovery` values (default disabled); namespace-scoped `ServiceAccount`/`Role`/`RoleBinding` template (`service-catalog-rbac.yaml`): read-only `get/list/watch` on `deployments`, `services`, `endpointslices`; Deployment injects discovery env + serviceAccountName only when enabled; NetworkPolicy egress allow rule for Kubernetes API CIDR/port.
- [x] GitOps overlays: dev disabled; staging/prod explicitly enabled with namespace and API CIDR placeholder to customize per cluster.
- [x] Helm README + `docs/operations/KUBERNETES_SERVICE_DISCOVERY.md` runbook (modes, RBAC, NetworkPolicy, validation, rollback).

### P3 — Admin Console UX
- [x] Service Catalog list: Deployment status + discovery source badges, ready/desired replicas, workload image, richer health badges/evidence, extended health filter.
- [x] Summary chips: discovery source, namespace, replica readiness, degraded/not deployed/not monitored/embedded/retired/unregistered; warning banner for `static-fallback` with reason.
- [x] Detail drawer: Kubernetes workload section (namespace, Service/Deployment, replicas, image, ClusterIP, ports/endpoints, conditions) + embedded/retired/not-deployed/static notes; registryMissing warning for unregistered workloads.
- [x] Topology drift banner switched from Consul to Kubernetes drift (`missingInKubernetes` / `unregisteredWorkloads`) with static-mode/fallback states; topology node colors/labels support degraded/not-deployed/embedded/retired.
- [x] i18n en/zh parity, responsive/accessibility maintained; mock API + Playwright coverage for Kubernetes workload states/detail and static fallback.

## Local Testability

1. `scripts/run-local-h2-verify.sh` runs all 5 JVMs with `CE_SERVICE_DISCOVERY_MODE=static`, `CE_KUBERNETES_DISCOVERY_ENABLED=false`; no Kubernetes/Consul needed.
2. Static catalog displays 48 registry entries: 5 active Runtime/BFF `STATIC + UP`, 6 `EMBEDDED`, 3 `NOT_MONITORED` conditional, 34 `RETIRED`; summary shows `up=5`, `down=0`, `deployed=5`, `discoverySource=static`.
3. `KubernetesDiscoveryProviderTest` uses a JDK `HttpServer` fixture to verify token header, Deployment/Service/EndpointSlice mapping, cache TTL, disabled/failure states.
4. `ServiceCatalogServiceTest` covers static, Kubernetes (UP/DEGRADED/DOWN/NOT_DEPLOYED/EMBEDDED/RETIRED/unregistered/drift) and static-fallback.

## Rollback

- Helm: set `serviceCatalog.kubernetesDiscovery.enabled=false` and sync; RBAC removed, Admin BFF returns to static mode.
- Code: revert this PR/commit; restore `cf817bfb` baseline; no DB migration added.
- Runtime-to-Runtime communication is unchanged (Kubernetes Service DNS or existing env URLs in local Compose/H2).

## Verification Results

- Root `./mvnw clean package -Dmaven.test.skip=true -Djacoco.skip=true`: PASS.
- Targeted backend tests (`-Djacoco.skip=true`): PASS, including new `KubernetesDiscoveryProviderTest` (2), `ServiceCatalogServiceTest` (3), existing registry/governance/admin-bff/runtime architecture/startup suites.
- `make harness-check`: PASS (`check_runtime_governance_assets.py` validates service catalog config, RBAC, GitOps, dependency mappings).
- `cd admin-console && npm run verify`: PASS (i18n 4,167 keys, hygiene, generated contracts, tsc, Vitest 33, build:prod).
- Full Playwright: PASS **218 tests**.
- Local H2 `run-ui-smoke.mjs`: PASS 12 steps (only expected 403 console errors); live API verified static catalog statuses and retired 410 operations.
