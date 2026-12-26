#!/usr/bin/env python3
"""Validate transformation governance consistency: feature flags, runtime config, lifecycle, mesh assets."""
import re
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent
errors = []


def require(condition, message):
    if not condition:
        errors.append(message)


def load_yaml(path):
    try:
        return yaml.safe_load(path.read_text(encoding="utf-8"))
    except Exception as exc:
        errors.append(f"{path.relative_to(ROOT)}: invalid YAML: {exc}")
        return None


def check_helm_defaults():
    values_path = ROOT / "deploy/helm/commerce-engine/values.yaml"
    text = values_path.read_text(encoding="utf-8")
    require("CE_SPOKES_FAPIO_" not in text,
            "values.yaml: typo CE_SPOKES_FAPIO_* must be CE_SPOKES_FAPIAO_*")
    defaults = {
        "CE_INTEGRATION_LIFECYCLE_ENABLED": "false",
        "CE_INTEGRATION_CONFIG_APPLY_ENABLED": "false",
        "CE_CHANNELS_EXTENDED_ENABLED": "false",
        "CE_NOTIFICATION_TRANSPORT_WIRED": "false",
        "CE_IDENTITY_MYACCESS_REVOCATION_ENABLED": "false",
        "CE_IDENTITY_SOCIAL_LOGIN_ENABLED": "false",
        "CE_SPOKES_PSP_MODE": "simulated",
        "CE_SPOKES_PSP_TRANSPORT_WIRED": "false",
        "CE_SPOKES_OMS_TRANSPORT_WIRED": "false",
        "CE_SPOKES_CRM_TRANSPORT_WIRED": "false",
        "CE_SPOKES_OCP_TRANSPORT_WIRED": "false",
        "CE_SPOKES_CARRIER_TRANSPORT_WIRED": "false",
        "CE_SPOKES_FAPIAO_TRANSPORT_WIRED": "false",
        "CE_SPOKES_MARKETPLACE2_TRANSPORT_WIRED": "false",
        "CE_INTEGRATIONS_SYNC_OCP_ENABLED": "false",
        "CE_INTEGRATIONS_SYNC_MARKETPLACE2_ENABLED": "false",
        "CE_INTEGRATIONS_SYNC_SCHEDULER_ENABLED": "false",
        "CE_ADMIN_IDENTITY_REVOCATION_ENABLED": "false",
        "CE_INTERNAL_AUTH_SIGNING_ENABLED": "false",
        "CE_RMA_EXTERNAL_CLOSURE_ENABLED": "false",
        "CE_ORDER_ORCHESTRATION_ENABLED": "false",
        "CE_INVENTORY_RESERVATION_ENABLED": "false",
        "CE_INVENTORY_RESERVATION_EXPIRY_SWEEP_ENABLED": "false",
        "CE_ORDER_CRM_IDENTITY_VERIFY_ENABLED": "false",
        "CE_ORDER_CARRIER_FULFILLMENT_ENABLED": "false",
        "CE_ORDER_OMS_STATUS_QUERY_ENABLED": "false",
        "CE_ORDER_ANTIFRAUD_VIA_INTEGRATION_ENABLED": "false",
        "CE_NOTIFICATIONS_EVENTS_ENABLED": "false",
        "CE_DTC_CHANNEL_IDENTITY_ENFORCEMENT_ENABLED": "false",
        "CE_INTEGRATIONS_SYNC_OMS_INVENTORY_ENABLED": "false",
        "CE_SPOKES_ANTIFRAUD_TRANSPORT_WIRED": "false",
    }
    for key, expected in defaults.items():
        pattern = re.compile(rf"^\s*{re.escape(key)}:\s*[\"']?([^\"'\n#]+)[\"']?\s*$", re.MULTILINE)
        matches = pattern.findall(text)
        require(bool(matches), f"values.yaml: missing flag {key}")
        for actual in matches:
            require(actual.strip() == expected,
                    f"values.yaml: {key} must default to {expected}, got {actual.strip()}")


def check_runtime_config():
    expectations = {
        "apps/payment-runtime/src/main/resources/payment-runtime.yml": [
            "transport-wired: ${CE_SPOKES_PSP_TRANSPORT_WIRED:false}",
        ],
        "apps/integration-runtime/src/main/resources/integration-runtime.yml": [
            "transport-wired: ${CE_SPOKES_OMS_TRANSPORT_WIRED:false}",
            "transport-wired: ${CE_SPOKES_ANTIFRAUD_TRANSPORT_WIRED:false}",
            "enabled: ${CE_INTEGRATIONS_SYNC_OCP_ENABLED:false}",
            "enabled: ${CE_INTEGRATIONS_SYNC_OMS_INVENTORY_ENABLED:false}",
            "enabled: ${CE_INTEGRATIONS_SYNC_MARKETPLACE2_ENABLED:false}",
            "enabled: ${CE_CHANNELS_EXTENDED_ENABLED:false}",
        ],
        "apps/commerce-runtime/src/main/resources/commerce-runtime.yml": [
            "enabled: ${CE_CHANNELS_EXTENDED_ENABLED:false}",
            "enabled: ${CE_ORDER_ORCHESTRATION_ENABLED:false}",
            "enabled: ${CE_INVENTORY_RESERVATION_ENABLED:false}",
            "enabled: ${CE_RMA_EXTERNAL_CLOSURE_ENABLED:false}",
            "enabled: ${CE_ORDER_CRM_IDENTITY_VERIFY_ENABLED:false}",
            "enabled: ${CE_ORDER_CARRIER_FULFILLMENT_ENABLED:false}",
            "enabled: ${CE_ORDER_OMS_STATUS_QUERY_ENABLED:false}",
            "enabled: ${CE_ORDER_ANTIFRAUD_VIA_INTEGRATION_ENABLED:false}",
            "enabled: ${CE_NOTIFICATIONS_EVENTS_ENABLED:false}",
            "enabled: ${CE_DTC_CHANNEL_IDENTITY_ENFORCEMENT_ENABLED:false}",
        ],
        "apps/management-runtime/src/main/resources/management-runtime.yml": [
            "transport-wired: ${CE_NOTIFICATION_TRANSPORT_WIRED:false}",
            "enabled: ${CE_IDENTITY_MYACCESS_REVOCATION_ENABLED:false}",
            "enabled: ${CE_IDENTITY_SOCIAL_LOGIN_ENABLED:false}",
            "signing-enabled: ${CE_INTERNAL_AUTH_SIGNING_ENABLED:false}",
        ],
        "services/admin-bff-service/src/main/resources/application.yml": [
            "enabled: ${CE_ADMIN_IDENTITY_REVOCATION_ENABLED:false}",
            "signing-enabled: ${CE_INTERNAL_AUTH_SIGNING_ENABLED:false}",
        ],
    }
    for rel, snippets in expectations.items():
        text = (ROOT / rel).read_text(encoding="utf-8")
        for snippet in snippets:
            require(snippet in text, f"{rel}: missing required default config `{snippet}`")


def check_lifecycle_and_mesh():
    deps_path = ROOT / "contracts/dependencies.yaml"
    deps = load_yaml(deps_path) or {}
    services = deps.get("services") or []
    names = []
    active_runtime_services = []
    for svc in services:
        if not isinstance(svc, dict):
            continue
        name = svc.get("name")
        names.append(name)
        lifecycle = str(svc.get("lifecycle", "legacy-retired")).lower()
        require(lifecycle in ("active", "embedded", "conditional", "legacy-retired"),
                f"dependencies.yaml: {name} invalid lifecycle {lifecycle}")
        if lifecycle == "active":
            require(bool(svc.get("k8sService")), f"dependencies.yaml: active service {name} missing k8sService")
            if svc.get("runtime") and name.endswith("-runtime"):
                active_runtime_services.append(name)
        if lifecycle == "embedded":
            require(bool(svc.get("embeddedIn")), f"dependencies.yaml: embedded service {name} missing embeddedIn")
    require(len(names) == len(set(names)), "dependencies.yaml: duplicate service names")
    for svc_name in active_runtime_services:
        policy = ROOT / f"deploy/istio/authorization-policies/{svc_name}-authz.yaml"
        require(policy.exists(), f"missing Istio AuthorizationPolicy for active runtime {svc_name}")

    mesh = load_yaml(ROOT / "contracts/mesh-operations.yaml") or {}
    commerce = mesh.get("commerce-runtime") or {}
    require("integration-runtime" in commerce,
            "mesh-operations.yaml: commerce-runtime missing integration-runtime marketplace-sync allow rule")
    if "integration-runtime" in commerce:
        allow = commerce["integration-runtime"].get("allow") or []
        require("POST /api/v1/orders/marketplace-sync" in allow,
                "mesh-operations.yaml: commerce-runtime integration-runtime missing marketplace-sync path")
    admin_bff = mesh.get("admin-bff") or {}
    require("management-runtime" in admin_bff,
            "mesh-operations.yaml: admin-bff missing management-runtime revocation allow rule")

    dependency_lines = [(d.get("caller"), d.get("callee"), str(d.get("interface", "")))
                        for d in (deps.get("dependencies") or []) if isinstance(d, dict)]
    require(any(c == "integration-runtime" and t == "commerce-runtime" and "marketplace-sync" in i
                for c, t, i in dependency_lines),
            "dependencies.yaml: missing integration-runtime -> commerce-runtime marketplace-sync dependency")
    require(any(c == "management-runtime" and t == "admin-bff" and "internal/revocations" in i
                for c, t, i in dependency_lines),
            "dependencies.yaml: missing management-runtime -> admin-bff revocation dependency")


def check_active_config_legacy_references():
    active_configs = (
        "apps/commerce-runtime/src/main/resources/commerce-runtime.yml",
        "apps/payment-runtime/src/main/resources/payment-runtime.yml",
        "apps/integration-runtime/src/main/resources/integration-runtime.yml",
        "apps/management-runtime/src/main/resources/management-runtime.yml",
        "services/admin-bff-service/src/main/resources/application.yml",
    )
    forbidden = ("SERVICE_FAPIAO_URL", "service.fapiao.url", "fapiao-service", "retail-document-service")
    for rel in active_configs:
        text = (ROOT / rel).read_text(encoding="utf-8")
        for token in forbidden:
            require(token not in text,
                    f"{rel}: active runtime config must not reference legacy dependency `{token}`")
    for rel in ("deploy/docker-compose.apps.yml", "scripts/run-local-h2-verify.sh"):
        text = (ROOT / rel).read_text(encoding="utf-8")
        require("SERVICE_FAPIAO_URL" not in text,
                f"{rel}: active stack env must not reference legacy SERVICE_FAPIAO_URL")
    health = (ROOT / "services/admin-bff-service/src/main/java/com/deepcommerce/adminbff/application/InfrastructureHealthService.java").read_text(encoding="utf-8")
    require("ce.admin.health.probe-legacy-services:false" in health,
            "InfrastructureHealthService legacy probing must be opt-in default false")


def check_identity_and_contract_governance():
    auth = ROOT / "services/admin-bff-service/src/main/java/com/deepcommerce/adminbff/adapter/web/AuthController.java"
    text = auth.read_text(encoding="utf-8")
    require('@Profile({"dev", "local", "test"})' in text,
            "AuthController dev login must be restricted to dev/local/test profiles")
    require("CE_ADMIN_DEV_PASSWORD" in text,
            "AuthController must not hardcode a production dev password")
    require((ROOT / "docs/development/API_DEPRECATION_POLICY.md").exists(),
            "missing docs/development/API_DEPRECATION_POLICY.md")
    require((ROOT / "contracts/openapi/compatibility-baseline.json").exists(),
            "missing OpenAPI compatibility baseline")
    require((ROOT / "contracts/events/compatibility-baseline.json").exists(),
            "missing event compatibility baseline")


def main():
    check_helm_defaults()
    check_runtime_config()
    check_lifecycle_and_mesh()
    check_active_config_legacy_references()
    check_identity_and_contract_governance()
    if errors:
        print("Transformation governance check FAILED:", file=sys.stderr)
        for err in errors:
            print(" -", err, file=sys.stderr)
        return 1
    print("Transformation governance OK (Helm default-off flags, runtime config, lifecycle/mesh consistency)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
