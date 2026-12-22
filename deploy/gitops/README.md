# GitOps Deployment

- **Tooling**: Argo CD (or any GitOps controller that renders Helm). The Helm chart remains the single deployment artifact: `deploy/helm/commerce-engine`.
- **Applications**:
  - `deploy/gitops/argocd/dev-application.yaml`
  - `deploy/gitops/argocd/staging-application.yaml`
  - `deploy/gitops/argocd/prod-application.yaml`
- **Environment overlays**: `deploy/gitops/values/{dev,staging,prod}.yaml` override namespace, image tags, replica counts, secrets and feature flags without editing the base chart.
- **Sync safety**:
  - Pre-install/pre-upgrade migration Jobs are Helm hooks (`migrations.enabled=true`), so Flyway runs before workloads roll out and aborts on failure.
  - RollingUpdate uses `maxUnavailable: 0`, `maxSurge: 1`, PDB and topology spread.
  - Argo CD `syncPolicy.automated` is enabled only for dev/staging; prod requires manual sync/approval.
  - Rollback: use Argo CD history rollback or revert the values override commit; no database migration is run backwards (expand-contract only).

## Canary / Blue-Green

1. Keep `istio.canary.enabled=false` by default.
2. Deploy a canary workload (separate GitOps overlay / separate Deployment with `version: canary` label) and verify `/actuator/health/liveness|readiness` + `/actuator/prometheus`.
3. Enable `istio.canary.enabled=true` and set `services` / weights via values; route header `x-canary: true` to canary, then weighted rollout (5% → 25% → 100%).
4. Watch SLO dashboard/alerts (`docs/operations/RUNTIME_SLO_OBSERVABILITY.md`); abort by setting canary weight to 0 or reverting the values commit.
5. Blue-green: deploy green with `version: green`, validate probes and smoke tests, switch VirtualService weights 0/100, keep blue for rollback window, then scale blue down.

Reference manifests: `deploy/istio/canary-commerce-runtime.yaml` and `deploy/helm/commerce-engine/templates/istio-canary.yaml` (opt-in).

## Service Catalog Discovery

Staging/prod values enable read-only Kubernetes service discovery (`serviceCatalog.kubernetesDiscovery.enabled=true`) with namespace-scoped RBAC rendered by the chart; dev keeps `static` mode. Adjust `kubernetesApiCidrs` to the cluster control-plane/service CIDR and verify `kubectl auth can-i` before syncing production. See `docs/operations/KUBERNETES_SERVICE_DISCOVERY.md`.
