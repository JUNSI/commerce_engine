# Kubernetes Service Catalog & Discovery Runbook

- **Architecture**: 4 domain Runtimes (Modular Monolith) + Admin BFF on Kubernetes. Runtime-to-Runtime discovery uses native Kubernetes Service DNS; Consul is retired from the default deployment.
- **Admin Console page**: `/sc/services` ("Service Catalog" / "服务目录") is a **single read-only catalog view** (legacy topology, dependency ledger tabs and in-console YAML editing were retired). It merges:
  1. `contracts/dependencies.yaml` governed metadata (`lifecycle`, ownership, `k8sService`, `embeddedIn`), bundled read-only inside the Admin BFF jar and optionally overridable by a read-only mounted `SERVICE_REGISTRY_PATH`;
  2. Kubernetes read-only live state (`Deployment`, `Service`, `EndpointSlice`) when `CE_SERVICE_DISCOVERY_MODE=kubernetes` and `CE_KUBERNETES_DISCOVERY_ENABLED=true`;
  3. static actuator health probes (`commerce-runtime`, `payment-runtime`, `integration-runtime`, `management-runtime`, `admin-bff-service`) in static/local mode or as explicit fallback.
- **Default scope**: active Runtime/BFF, embedded libraries and conditional dependencies (14 entries in local static mode); legacy-retired archive (34 entries) is hidden unless the operator explicitly enables **Include legacy archive** (or calls `/services?includeLegacy=true`).

## Modes

| Mode | Config | Behavior |
|---|---|---|
| `static` (default) | `CE_SERVICE_DISCOVERY_MODE=static` (application default) | Local H2 / Compose testability. Catalog reads `dependencies.yaml` and probes configured active actuator endpoints. `embedded` / `retired` / `conditional` are explicitly labelled; no workload readiness claimed. |
| `kubernetes` | `CE_SERVICE_DISCOVERY_MODE=kubernetes`, `CE_KUBERNETES_DISCOVERY_ENABLED=true` | Admin BFF reads namespace-scoped Deployments, Services and EndpointSlices using the in-cluster ServiceAccount. Active entries match via `k8sService` (or name/`-api`/`-service` fallback). `DEPLOYED` / `DEGRADED` / `DOWN` / `NOT_DEPLOYED` / `EMBEDDED` / `RETIRED` states are derived from real workload readiness. Public/custom API base URL override: `CE_KUBERNETES_API_URL` (for local/fake API tests only). |
| `static-fallback` | Kubernetes mode but API/RBAC/token unavailable | Explicit `discoverySource=static-fallback`, `discoveryAvailable=false` and reason returned by `/services/summary` + `/services/drift`; UI shows a warning banner and falls back to configured actuator probes. Never fabricates Kubernetes readiness. |

## Helm

Base chart values keep discovery disabled (`serviceCatalog.kubernetesDiscovery.enabled=false`). Staging/prod GitOps overlays enable it explicitly.

Rendered resources when enabled:
- `ServiceAccount` `admin-bff-service`
- namespace-scoped `Role` with read-only `get/list/watch` on `apps/deployments`, `services`, `discovery.k8s.io/endpointslices`
- `RoleBinding`
- Admin BFF Deployment `serviceAccountName` + env (`CE_SERVICE_DISCOVERY_MODE=kubernetes`, `CE_KUBERNETES_DISCOVERY_ENABLED=true`, namespace/timeout/cache TTL)
- NetworkPolicy egress allow rule to the Kubernetes API port for `serviceCatalog.kubernetesDiscovery.kubernetesApiCidrs` (adjust to the cluster control-plane/service CIDR; do not leave overly broad CIDRs in production).

## API Contract

- `GET /admin/api/v1/services?page&size&search&category&health&includeLegacy`: operational entries by default; `includeLegacy=true` reveals the legacy-retired archive. Entries include `deploymentStatus`, `discoverySource`, `discoveryAvailable`, `namespace`, `readyReplicas`, `desiredReplicas`, `kubernetes` (workload metadata) and `health`.
- `GET /admin/api/v1/services/summary`: `total/up/down/degraded/unknown/deployed/notDeployed/notMonitored/embedded/retired/unregisteredWorkloads`, `readyReplicas/desiredReplicas`, `discoverySource/discoveryAvailable/discoveryReason/namespace`.
- `GET /admin/api/v1/services/drift`: `matched`, `missingInKubernetes`, `unregisteredWorkloads`, `driftApplicable`, `driftDetected`, discovery metadata.
- `POST /services/{name}/restart|deregister|stop`: retired with HTTP 410; use `kubectl rollout restart`/GitOps with audit trail.
- Registry metadata is GitOps-managed: `ce.admin.service-registry.writes-enabled=false` by default, so save/proposal/restore endpoints return HTTP 410 with Git PR guidance. `contracts/dependencies.yaml` is bundled read-only in the image; in-console writes are not supported in Kubernetes. The legacy YAML/proposal UI and Topology/Dependencies tabs were removed; topology/dependency history remains in Git. `POST /services/{name}/restart|deregister|stop` also returns 410.

## Local Testability

- `scripts/run-local-h2-verify.sh` sets `CE_SERVICE_DISCOVERY_MODE=static CE_KUBERNETES_DISCOVERY_ENABLED=false`; all flows work with zero Kubernetes/Consul dependency.
- Mock Kubernetes discovery is covered by `KubernetesDiscoveryProviderTest` (JDK `HttpServer` fixture, token/RBAC failure/cache) and `ServiceCatalogServiceTest` (static / Kubernetes / static-fallback status mapping).
- Real in-cluster validation:
  1. `kubectl -n <ns> auth can-i list deployments,services,endpointslices --as=system:serviceaccount:<ns>:admin-bff-service`
  2. `kubectl -n <ns> get deploy,svc,endpointslices`
  3. `curl -H "Authorization: Bearer ..." https://<admin-bff>/admin/api/v1/services/summary` inside group workspace → `discoverySource=kubernetes`, accurate `readyReplicas/desiredReplicas`, no `NOT_DEPLOYED` for active runtimes.
  4. Verify `/sc/services` summary chips, topology drift banner, detail drawer Kubernetes section, and fallback banner by disabling RBAC/API in staging.

## Rollback

Set `serviceCatalog.kubernetesDiscovery.enabled=false` in values and sync (RBAC removed, env reverted); application falls back to `static` mode after restart. No schema migration is required. Runtime-to-Runtime DNS calls are unaffected because they never used the catalog API.
