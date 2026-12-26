# Commerce Engine Helm Chart

## Production prerequisites

1. Create the runtime secrets Secret (default name `commerce-engine-secrets`) with keys:
   - `mysql-password`
   - `auth-hmac-secret`
   - `identity-hmac-secret`
   - `internal-service-token`
   - `integration-callback-secret`
   - `policy-signing-secret`
   - `policy-signing-private-key`
   - `admin-dev-password`
   - `rabbitmq-password`
   You can override the name via `global.existingSecret` and `mysql.existingSecret`.
2. Override all image tags with immutable semver/digest values; the chart default
   `0.1.0-SNAPSHOT` is only for local verification.
3. Keep `migrations.enabled=true`; pre-install/pre-upgrade hook Jobs run Flyway per
   runtime database before API/Worker pods start (`CE_DB_MIGRATION_ENABLED=false`
   is injected into runtime pods).
4. Provide external managed MySQL/RabbitMQ/Redis HA endpoints (chart does not
   bundle production HA databases).
5. Confirm `admin-bff-service` port `8104` matches `SERVICE_*` URLs. Integration Runtime appends
   governance audit events locally; Admin BFF pulls them over the internal token-protected
   `/internal/integrations/audit-events` endpoint.

## Observability / SLO

- Every Runtime API exposes `/actuator/health/liveness`, `/actuator/health/readiness` and `/actuator/prometheus`; pod annotations enable Prometheus scraping.
- Prometheus alert rules live in `deploy/prometheus/alerts/commerce-engine-slo.rules.yml`; the Grafana dashboard is provisioned from `deploy/grafana/dashboards/commerce-engine-runtime-slo.json`.
- SLI definitions, thresholds and triage steps are documented in `docs/operations/RUNTIME_SLO_OBSERVABILITY.md`.

## Kubernetes Service Catalog

- The Admin Console Service Catalog is a single read-only Runtime catalog. `contracts/dependencies.yaml` is bundled read-only in the Admin BFF jar (no writable host mount required); legacy archive is hidden unless explicitly toggled. Local/static mode uses active Runtime actuator probes (`CE_SERVICE_DISCOVERY_MODE=static`, default). Metadata writes/proposal/YAML endpoints are disabled by default (`CE_REGISTRY_WRITES_ENABLED=false`, HTTP 410).
- For Kubernetes deployment set `serviceCatalog.kubernetesDiscovery.enabled=true` (staging/prod GitOps overlays do this explicitly). The chart renders a namespace-scoped `ServiceAccount`, `Role` and `RoleBinding` for `admin-bff-service` with read-only `get/list/watch` on `deployments`, `services` and `endpointslices`, and injects the discovery env vars.
- When NetworkPolicy is enforced, ensure `serviceCatalog.kubernetesDiscovery.kubernetesApiCidrs` matches the cluster Kubernetes API/control-plane CIDR so admin-bff can reach the API server on port 443. Adjust to your cluster (EKS/AKS/GKE service CIDRs differ).
- If the Kubernetes API is unreachable or RBAC is missing, the catalog reports `discoverySource=static-fallback` and `discoveryAvailable=false` with the reason while falling back to static actuator probes; it never fabricates workload readiness.
- Rollback: set `serviceCatalog.kubernetesDiscovery.enabled=false` and sync; the RBAC resources are removed and the service returns to static discovery. See `docs/operations/KUBERNETES_SERVICE_DISCOVERY.md`.
