#!/usr/bin/env python3
"""Validate Runtime P1/P2 governance assets: SLO rules/dashboard, module gates, GitOps, KEDA/canary, chaos."""
import json
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent
errors = []


def load_yaml(path):
    try:
        return yaml.safe_load(path.read_text(encoding="utf-8"))
    except Exception as exc:
        errors.append(f"{path.relative_to(ROOT)}: invalid YAML: {exc}")
        return None


def require(condition, message):
    if not condition:
        errors.append(message)


def check_observability():
    prom = load_yaml(ROOT / "deploy/prometheus/prometheus.yml") or {}
    require(bool(prom.get("rule_files")), "prometheus.yml: rule_files missing")
    jobs = {job.get("job_name"): job for job in prom.get("scrape_configs", []) if isinstance(job, dict)}
    active_job = jobs.get("commerce-engine-active-runtimes")
    require(active_job is not None, "prometheus.yml: missing commerce-engine-active-runtimes job")
    if active_job:
        targets = [t for group in active_job.get("static_configs", []) for t in group.get("targets", [])]
        require(len(targets) >= 5, f"prometheus.yml: expected >=5 active runtime targets, got {len(targets)}")

    alert_path = ROOT / "deploy/prometheus/alerts/commerce-engine-slo.rules.yml"
    require(alert_path.exists(), "missing deploy/prometheus/alerts/commerce-engine-slo.rules.yml")
    if alert_path.exists():
        doc = load_yaml(alert_path) or {}
        rules = [rule for group in doc.get("groups", []) for rule in group.get("rules", [])]
        names = {rule.get("alert") for rule in rules}
        required = {
            "RuntimeTargetDown", "ApiHighP95LatencyWarning", "ApiHighP95LatencyCritical",
            "Api5xxRateWarning", "Api5xxRateCritical", "OutboxBacklogWarning", "OutboxBacklogCritical",
            "OutboxOldestPendingAgeWarning", "OutboxOldestPendingAgeCritical", "DlqUnresolvedWarning",
            "DlqUnresolvedCritical", "InboxPendingLagWarning", "InboxPendingLagCritical",
            "RabbitQueueBacklogWarning", "RabbitDlqNotEmpty", "DbPoolSaturationWarning",
            "DbPoolPendingWarning", "DbPoolTimeoutCritical",
            "BusinessInventoryReservationFailure", "BusinessNotificationFailure",
            "BusinessFapiaoFailure", "BusinessHighRiskApprovalAnomaly",
        }
        missing = sorted(required - names)
        require(not missing, f"SLO alert rules missing: {missing}")
        for rule in rules:
            require(bool(rule.get("expr")), f"SLO alert {rule.get('alert')} missing expr")
            require(bool(rule.get("labels", {}).get("severity")), f"SLO alert {rule.get('alert')} missing severity")

    dash_path = ROOT / "deploy/grafana/dashboards/commerce-engine-runtime-slo.json"
    require(dash_path.exists(), "missing Grafana runtime SLO dashboard")
    if dash_path.exists():
        try:
            dash = json.loads(dash_path.read_text(encoding="utf-8"))
            require(dash.get("uid") == "commerce-engine-runtime-slo", "Grafana dashboard uid mismatch")
            require(len(dash.get("panels", [])) >= 10, "Grafana dashboard should contain >=10 panels")
        except Exception as exc:
            errors.append(f"Grafana dashboard invalid JSON: {exc}")
    provisioning = load_yaml(ROOT / "deploy/grafana/provisioning/dashboards/dashboards.yml") or {}
    providers = provisioning.get("providers") or []
    require(any((p.get("options") or {}).get("path") == "/var/lib/grafana/dashboards" for p in providers if isinstance(p, dict)),
            "Grafana dashboards provisioning path mismatch")
    compose = (ROOT / "deploy/docker-compose.infra.yml").read_text(encoding="utf-8")
    require("./prometheus/alerts:/etc/prometheus/alerts:ro" in compose, "docker-compose.infra.yml missing Prometheus alerts mount")
    require("./grafana/dashboards:/var/lib/grafana/dashboards:ro" in compose, "docker-compose.infra.yml missing Grafana dashboards mount")

    runtime_configs = [
        "apps/commerce-runtime/src/main/resources/commerce-runtime.yml",
        "apps/payment-runtime/src/main/resources/payment-runtime.yml",
        "apps/integration-runtime/src/main/resources/integration-runtime.yml",
        "apps/management-runtime/src/main/resources/management-runtime.yml",
        "services/admin-bff-service/src/main/resources/application.yml",
    ]
    for rel in runtime_configs:
        docs = list(yaml.safe_load_all((ROOT / rel).read_text(encoding="utf-8")))
        management = next((d.get("management") for d in docs if isinstance(d, dict) and d.get("management")), None)
        require(management is not None, f"{rel}: management block missing")
        if not management:
            continue
        exposure = str(((management.get("endpoints") or {}).get("web") or {}).get("exposure", {}).get("include", ""))
        require("prometheus" in exposure and "health" in exposure, f"{rel}: actuator exposure must include health,prometheus")
        health = management.get("endpoint", {}).get("health", {})
        require((health.get("probes") or {}).get("enabled") is True, f"{rel}: health probes must be enabled")
        dist = management.get("metrics", {}).get("distribution", {})
        require((dist.get("percentiles-histogram") or {}).get("http.server.requests") is True,
                f"{rel}: http.server.requests percentile histogram must be enabled")
        require("http.server.requests" in (dist.get("slo") or {}), f"{rel}: http.server.requests SLO buckets missing")

    common_pom = (ROOT / "platform/common-web/pom.xml").read_text(encoding="utf-8")
    require("spring-boot-starter-actuator" in common_pom, "common-web missing actuator dependency")
    require("micrometer-registry-prometheus" in common_pom, "common-web missing prometheus registry dependency")
    require("archunit-junit5" in common_pom, "common-web missing ArchUnit test dependency")


def check_module_gates():
    config = (ROOT / "services/admin-bff-service/src/main/resources/application.yml").read_text(encoding="utf-8")
    for key in ("APPROVALS", "COMPLIANCE", "REFERENTIALS", "SAGA"):
        require(f"CE_ADMIN_MODULES_{key}_ENABLED:false" in config,
                f"admin-bff module flag CE_ADMIN_MODULES_{key}_ENABLED must default false")
    require("CE_HEALTH_GRPC_CHANNEL_ENABLED:false" in config,
            "admin-bff gRPC channel health indicator should be opt-in false by default")
    # Ensure Integration Runtime no longer has reverse admin-bff audit URL config.
    for rel in ("apps/integration-runtime/src/main/resources/integration-runtime.yml",
                "deploy/helm/commerce-engine/values.yaml",
                "deploy/docker-compose.apps.yml",
                "scripts/run-local-h2-verify.sh"):
        require("CE_INTEGRATION_AUDIT_ADMIN_URL" not in (ROOT / rel).read_text(encoding="utf-8"),
                f"{rel}: legacy CE_INTEGRATION_AUDIT_ADMIN_URL reverse dependency must be removed")


def check_service_catalog_assets():
    admin_yml = (ROOT / "services/admin-bff-service/src/main/resources/application.yml").read_text(encoding="utf-8")
    require("discovery:\n        mode: ${CE_SERVICE_DISCOVERY_MODE:static}" in admin_yml,
            "admin-bff application.yml must default service catalog discovery mode to static")
    require("enabled: ${CE_KUBERNETES_DISCOVERY_ENABLED:false}" in admin_yml,
            "admin-bff application.yml must default Kubernetes discovery to false")
    require("consul" not in admin_yml.lower(), "admin-bff application.yml must not configure Consul")
    for rel in ("platform/common-web/pom.xml", "platform/common-event/pom.xml", "services/admin-bff-service/pom.xml"):
        require("spring-cloud-starter-consul-discovery" not in (ROOT / rel).read_text(encoding="utf-8"),
                f"{rel}: Consul discovery dependency must be removed from default runtime modules")
    for rel in ("services/admin-bff-service/src/main/java/com/deepcommerce/adminbff/application/ConsulManagementService.java",
                "services/admin-bff-service/src/main/java/com/deepcommerce/adminbff/application/DockerManagementService.java",
                "services/admin-bff-service/src/main/java/com/deepcommerce/adminbff/infrastructure/client/ConsulCatalogClient.java"):
        require(not (ROOT / rel).exists(), f"{rel}: obsolete Consul/Docker management class must be removed")
    values = load_yaml(ROOT / "deploy/helm/commerce-engine/values.yaml") or {}
    catalog = (values.get("serviceCatalog") or {}).get("kubernetesDiscovery") or {}
    require(catalog.get("enabled") is False, "Helm values must default serviceCatalog.kubernetesDiscovery.enabled=false")
    require(catalog.get("serviceAccountName") == "admin-bff-service", "Helm values missing service catalog serviceAccountName")
    for tpl in ("deploy/helm/commerce-engine/templates/service-catalog-rbac.yaml",
                "deploy/helm/commerce-engine/templates/keda-scaledobject.yaml",
                "deploy/helm/commerce-engine/templates/istio-canary.yaml"):
        require((ROOT / tpl).exists(), f"missing Helm template {tpl}")
    rbac = (ROOT / "deploy/helm/commerce-engine/templates/service-catalog-rbac.yaml").read_text(encoding="utf-8")
    require("kind: Role" in rbac and "endpointslices" in rbac, "service catalog RBAC must be namespace-scoped with EndpointSlice read access")
    workbench = []
    for p in sorted((ROOT / "deploy/gitops/values").glob("*.yaml")):
        doc = load_yaml(p) or {}
        discovery = ((doc.get("serviceCatalog") or {}).get("kubernetesDiscovery") or {})
        if p.name in ("staging.yaml", "prod.yaml"):
            require(discovery.get("enabled") is True, f"{p.relative_to(ROOT)} must explicitly enable Kubernetes discovery")
        if p.name == "dev.yaml":
            require(discovery.get("enabled") is False, f"{p.relative_to(ROOT)} should default Kubernetes discovery off")
    require((ROOT / "docs/operations/KUBERNETES_SERVICE_DISCOVERY.md").exists(),
            "missing Kubernetes service catalog runbook")
    deps = load_yaml(ROOT / "contracts/dependencies.yaml") or {}
    services = deps.get("services") or []
    for svc in services:
        if not isinstance(svc, dict):
            continue
        lifecycle = str(svc.get("lifecycle", "legacy-retired")).lower()
        if lifecycle == "active" and not svc.get("k8sService"):
            errors.append(f"contracts/dependencies.yaml: active service {svc.get('name')} missing k8sService mapping")
        if lifecycle == "embedded" and not svc.get("embeddedIn"):
            errors.append(f"contracts/dependencies.yaml: embedded service {svc.get('name')} missing embeddedIn")
    script = (ROOT / "scripts/run-local-h2-verify.sh").read_text(encoding="utf-8")
    require("CE_SERVICE_DISCOVERY_MODE=static" in script and "CE_KUBERNETES_DISCOVERY_ENABLED=false" in script,
            "run-local-h2-verify.sh must default to static discovery for zero-cluster local tests")
    require("writes-enabled: ${CE_REGISTRY_WRITES_ENABLED:false}" in admin_yml,
            "admin-bff registry metadata writes must default to false (GitOps-managed)")
    pom = (ROOT / "services/admin-bff-service/pom.xml").read_text(encoding="utf-8")
    require("<include>dependencies.yaml</include>" in pom and "<targetPath>contracts</targetPath>" in pom,
            "admin-bff pom must bundle contracts/dependencies.yaml read-only for Kubernetes")
    for deleted in ("admin-console/src/pages/sc/service-registry/ServiceTopologyTab.tsx",
                    "admin-console/src/pages/sc/service-registry/DependenciesTab.tsx",
                    "admin-console/src/pages/sc/service-registry/YamlTab.tsx"):
        require(not (ROOT / deleted).exists(), f"{deleted}: obsolete service catalog tab must be removed")
    catalog_tab = (ROOT / "admin-console/src/pages/sc/ServiceRegistryTab.tsx").read_text(encoding="utf-8")
    require("ServicesTab" in catalog_tab and "role=\"tablist\"" not in catalog_tab,
            "ServiceRegistryTab must be a single read-only Services catalog view")
    api_ts = (ROOT / "admin-console/src/services/api.ts").read_text(encoding="utf-8")
    for retired in ("saveDependenciesYaml", "publishProposal", "restoreBackup"):
        require(retired not in api_ts, f"frontend serviceRegistryApi must not expose retired write method {retired}")
    services_tab = (ROOT / "admin-console/src/pages/sc/service-registry/ServicesTab.tsx").read_text(encoding="utf-8")
    require("showArchive" in services_tab, "ServicesTab must default-hide retired archive with explicit toggle")
    require("driftDiscovered" not in services_tab and "service-registry-drift" in services_tab,
            "ServicesTab should surface live Kubernetes drift status")


def check_stub_bffs_not_deployed():
    values = load_yaml(ROOT / "deploy/helm/commerce-engine/values.yaml") or {}
    services = values.get("services") or {}
    for name, svc in services.items():
        if not isinstance(svc, dict) or not str(name).startswith("bff-") or name == "admin-bff-service":
            continue
        require(svc.get("enabled") is False,
                f"values.yaml: stub/legacy {name} must remain disabled by default")
    require(((services.get("bff-web") or {}).get("enabled")) is False,
            "values.yaml: stub/legacy bff-web must exist disabled by default")


def check_p2_assets():
    values = load_yaml(ROOT / "deploy/helm/commerce-engine/values.yaml") or {}
    require((values.get("keda") or {}).get("enabled") is False, "values.yaml: keda.enabled must default false")
    require((((values.get("istio") or {}).get("canary") or {}).get("enabled")) is False,
            "values.yaml: istio.canary.enabled must default false")
    for tpl in ("deploy/helm/commerce-engine/templates/keda-scaledobject.yaml",
                "deploy/helm/commerce-engine/templates/istio-canary.yaml"):
        require((ROOT / tpl).exists(), f"missing Helm template {tpl}")
    for p in sorted((ROOT / "deploy/gitops/argocd").glob("*.yaml")):
        load_yaml(p)
    for p in sorted((ROOT / "deploy/gitops/values").glob("*.yaml")):
        doc = load_yaml(p) or {}
        require((doc.get("global") or {}).get("existingSecret"), f"{p.relative_to(ROOT)}: global.existingSecret missing")
    for p in sorted((ROOT / "deploy/chaos").glob("*.yaml")):
        doc = load_yaml(p) or {}
        require(doc.get("kind") in {"PodChaos", "NetworkChaos"}, f"{p.relative_to(ROOT)}: unexpected chaos kind")
    for p in ("deploy/scripts/backup-runtime-data.sh", "deploy/scripts/restore-runtime-db.sh",
              "docs/operations/RUNTIME_SLO_OBSERVABILITY.md", "docs/operations/HA_AND_BACKUP_RESTORE_RUNBOOK.md",
              "docs/operations/CHAOS_DRILLS.md", "docs/operations/MULTI_CLUSTER_DR_AND_SECRET_ROTATION.md",
              "docs/operations/LEGACY_SERVICE_ARCHIVAL_PLAN.md"):
        require((ROOT / p).exists(), f"missing P2 asset {p}")


def main():
    check_observability()
    check_module_gates()
    check_service_catalog_assets()
    check_stub_bffs_not_deployed()
    check_p2_assets()
    if errors:
        print("Runtime governance asset check FAILED:", file=sys.stderr)
        for err in errors:
            print(" -", err, file=sys.stderr)
        return 1
    print("Runtime governance assets OK (SLO, module gates, K8s service catalog/RBAC, GitOps, KEDA/canary, chaos/runbooks)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
