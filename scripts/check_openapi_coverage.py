#!/usr/bin/env python3
"""Validate active/legacy OpenAPI partitioning, manifest, shared error model and S0 coverage."""
import re
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent
OPENAPI_DIR = ROOT / "contracts/openapi"
ACTIVE_DIR = OPENAPI_DIR / "active"
LEGACY_DIR = OPENAPI_DIR / "legacy"
MANIFEST_PATH = OPENAPI_DIR / "contracts-manifest.yaml"
COMMON_PATH = OPENAPI_DIR / "_common.yaml"
COMPATIBILITY_PATH = OPENAPI_DIR / "COMPATIBILITY_MATRIX.md"

REQUIRED = {
    "/api/v1/workspaces": {"get"},
    "/api/v1/workspaces/{workspaceId}/session": {"post"},
    "/api/v1/workspaces/logout": {"post"},
    "/api/v1/workspaces/{workspaceId}/capabilities": {"get"},
    "/api/v1/workspaces/{workspaceId}/brands": {"get"},
    "/api/v1/config/effective": {"get"},
    "/api/v1/config/effective-detailed": {"get"},
    "/api/v1/config/definitions": {"get"},
    "/api/v1/config/items": {"put"},
    "/api/v1/policy-decisions/evaluate": {"post"},
    "/api/v1/policy-decisions/compare": {"post"},
    "/api/v1/policy-releases": {"get", "post"},
    "/api/v1/policy-releases/drafts": {"post"},
    "/api/v1/policy-releases/active": {"get"},
    "/api/v1/policy-releases/rollback": {"post"},
    "/api/v1/policy-releases/{releaseNo}": {"get"},
    "/api/v1/policy-releases/{releaseNo}/validate": {"post"},
    "/api/v1/policy-releases/{releaseNo}/approve": {"post"},
    "/api/v1/policy-releases/{releaseNo}/prepare": {"post"},
    "/api/v1/policy-releases/{releaseNo}/activate": {"post"},
    "/api/v1/policy-releases/{releaseNo}/revoke": {"post"},
    "/api/v1/policy-releases/{releaseNo}/rollback": {"post"},
    "/api/v1/policy-releases/{releaseNo}/verify": {"get"},
    "/api/v1/policy-releases/{releaseNo}/audit": {"get"},
    "/api/v1/orders": {"get", "post"},
    "/api/v1/orders/summary": {"get"},
    "/api/v1/payments": {"get", "post"},
    "/api/v1/payments/batch": {"get"},
    "/api/v1/quotes": {"post"},
    "/api/v1/quotes/price-book": {"get"},
    "/api/v1/quotes/{quoteNo}": {"get"},
    "/api/v1/continuity/evaluate": {"post"},
    "/api/v1/continuity/pending-requests": {"get", "post"},
    "/api/v1/continuity/pending-requests/{requestNo}": {"get"},
    "/api/v1/continuity/pending-requests/{requestNo}/resolve": {"post"},
    "/api/v1/traces": {"get"},
    "/api/v1/traces/events": {"post"},
    "/api/v1/traces/recent": {"get"},
    "/api/v1/payment-intents": {"get", "post"},
    "/api/v1/payment-intents/{intentNo}": {"get"},
    "/api/v1/payment-intents/{intentNo}/attempts": {"post"},
    "/api/v1/payment-intents/{intentNo}/query": {"post"},
    "/api/v1/payment-intents/{intentNo}/attempts/{attemptNo}/query": {"post"},
    "/api/v1/carts/by-no/{cartNo}": {"get"},
    "/api/v1/carts/{cartNo}/items": {"get", "post"},
    "/api/v1/carts/{id}/line-links": {"get"},
    "/api/v1/carts/{cartNo}/items/{lineId}": {"put", "delete"},
    "/api/v1/inventory/availability": {"get", "post"},
    "/api/v1/integrations/landscape": {"get"},
    "/api/v1/integrations/oms/switch": {"post"},
    "/api/v1/integrations/oms/history": {"get"},
    "/api/v1/integrations/master-data/sales-context": {"get"},
    "/api/v1/reference/sales-context": {"get"},
    "/api/v1/reference/options/{domain}": {"get"},
    "/api/v1/payment-intents/page": {"get"},
    "/api/v1/payment-intents/summary": {"get"},
    "/api/v1/refunds": {"get", "post"},
    "/api/v1/refunds/{refundNo}": {"get"},
    "/api/v1/refunds/{refundNo}/query": {"post"},
    "/api/v1/reconciliation/statements": {"post"},
    "/api/v1/reconciliation/records": {"get"},
    "/api/v1/reconciliation/summary": {"get"},
    "/api/v1/returns": {"get", "post"},
    "/api/v1/returns/summary": {"get"},
    "/api/v1/returns/order/{orderNo}": {"get"},
    "/api/v1/returns/{returnNo}": {"get"},
    "/api/v1/returns/{id}/approve": {"post"},
    "/api/v1/returns/{id}/reject": {"post"},
    "/api/v1/returns/{id}/schedule-pickup": {"post"},
    "/api/v1/returns/{id}/receive": {"post"},
    "/api/v1/returns/{id}/inspect": {"post"},
    "/api/v1/returns/{id}/refund": {"post"},
    "/api/v1/returns/{id}/query-refund": {"post"},
    "/api/v1/returns/{id}/close": {"post"},
}

RETIRED_PATHS = {"/api/v1/configs", "/api/v1/configs/{id}", "/api/v1/configs/resolve", "/api/v1/flags"}
HTTP_METHODS = {"get", "post", "put", "patch", "delete"}


def parse_paths(text: str):
    doc = yaml.safe_load(text) or {}
    paths = doc.get("paths") or {}
    found = {}
    if not isinstance(paths, dict):
        return found
    for endpoint, item in paths.items():
        if not isinstance(endpoint, str) or not endpoint.startswith("/"):
            continue
        found[endpoint] = set()
        if isinstance(item, dict):
            for method in item:
                if str(method).lower() in HTTP_METHODS:
                    found[endpoint].add(str(method).lower())
    return found


def load_doc(path: Path):
    with path.open(encoding="utf-8") as handle:
        return yaml.safe_load(handle) or {}


def collect_refs(node):
    if isinstance(node, dict):
        for key, value in node.items():
            if key == "$ref" and isinstance(value, str):
                yield value
            else:
                yield from collect_refs(value)
    elif isinstance(node, list):
        for item in node:
            yield from collect_refs(item)


def validate_partition(errors):
    if not MANIFEST_PATH.exists():
        errors.append("missing contracts/openapi/contracts-manifest.yaml")
        return None
    manifest = load_doc(MANIFEST_PATH)
    active_manifest = {entry["file"] for entry in (manifest.get("contracts") or {}).get("active", []) if isinstance(entry, dict) and entry.get("file")}
    legacy_manifest = {entry["file"] for entry in (manifest.get("contracts") or {}).get("legacy", []) if isinstance(entry, dict) and entry.get("file")}
    active_files = {f"active/{p.name}" for p in ACTIVE_DIR.glob("*.yaml")} if ACTIVE_DIR.exists() else set()
    legacy_files = {f"legacy/{p.name}" for p in LEGACY_DIR.glob("*.yaml")} if LEGACY_DIR.exists() else set()
    root_specs = {p.name for p in OPENAPI_DIR.glob("*.yaml") if p.name not in {"_common.yaml", "contracts-manifest.yaml"}}
    if root_specs:
        errors.append(f"unpartitioned OpenAPI specs in contracts/openapi root: {sorted(root_specs)}")
    if active_manifest != active_files:
        errors.append(f"active manifest mismatch: manifest={sorted(active_manifest)} filesystem={sorted(active_files)}")
    if legacy_manifest != legacy_files:
        errors.append(f"legacy manifest mismatch: manifest={sorted(legacy_manifest)} filesystem={sorted(legacy_files)}")
    for entry in (manifest.get("contracts") or {}).get("active", []):
        rel = entry.get("file", "")
        path = OPENAPI_DIR / rel
        if not path.exists():
            continue
        doc = load_doc(path)
        if doc.get("x-ce-lifecycle") != "active":
            errors.append(f"{rel}: missing x-ce-lifecycle: active")
        if doc.get("x-ce-owner-runtime") != entry.get("ownerRuntime"):
            errors.append(f"{rel}: x-ce-owner-runtime does not match manifest ownerRuntime")
        if not entry.get("runtimes") or entry.get("ownerRuntime") not in entry.get("runtimes", []):
            errors.append(f"{rel}: manifest runtimes must include ownerRuntime")
        version = str(entry.get("version", ""))
        if doc.get("x-ce-contract-version") and str(doc.get("x-ce-contract-version")) != version:
            errors.append(f"{rel}: x-ce-contract-version {doc.get('x-ce-contract-version')} != manifest {version}")
    for entry in (manifest.get("contracts") or {}).get("legacy", []):
        rel = entry.get("file", "")
        path = OPENAPI_DIR / rel
        if not path.exists():
            continue
        doc = load_doc(path)
        if doc.get("x-ce-lifecycle") != "legacy":
            errors.append(f"{rel}: missing x-ce-lifecycle: legacy")
    return manifest


def validate_shared_model(manifest, errors):
    if not COMMON_PATH.exists():
        errors.append("missing contracts/openapi/_common.yaml")
        return
    common = load_doc(COMMON_PATH)
    schemas = (common.get("components") or {}).get("schemas") or {}
    for required_schema in ("Result", "Error", "FieldError"):
        if required_schema not in schemas:
            errors.append(f"_common.yaml: missing components.schemas.{required_schema}")
    error_schema = schemas.get("Error") or {}
    required_fields = {"code", "message", "timestamp", "traceId", "errors"}
    props = set((error_schema.get("properties") or {}).keys())
    missing = required_fields - props
    if missing:
        errors.append(f"_common.yaml: Error schema missing fields {sorted(missing)}")
    result_schema = schemas.get("Result") or {}
    result_missing = {"code", "message", "timestamp", "traceId"} - set((result_schema.get("properties") or {}).keys())
    if result_missing:
        errors.append(f"_common.yaml: Result schema missing fields {sorted(result_missing)}")
    error_model = (manifest or {}).get("errorModel") or {}
    for key in ("resultEnvelope", "errorEnvelope", "fieldError"):
        ref = str(error_model.get(key, ""))
        if not ref:
            errors.append(f"contracts-manifest.yaml: errorModel.{key} is missing")
    # Validate relative shared refs and basic ref resolution for partitioned specs.
    for spec in list(ACTIVE_DIR.glob("*.yaml")) + list(LEGACY_DIR.glob("*.yaml")):
        doc = load_doc(spec)
        for ref in collect_refs(doc):
            if ref.startswith("../_common.yaml#"):
                target = OPENAPI_DIR / "_common.yaml"
                if not target.exists():
                    errors.append(f"{spec.relative_to(OPENAPI_DIR)}: unresolved ref {ref}")
            elif ref.startswith("_common.yaml#"):
                errors.append(f"{spec.relative_to(OPENAPI_DIR)}: must use ../_common.yaml# from partition directory")
            elif ref.startswith("#/"):
                pointer = ref[2:].split("/")
                node = doc
                ok = True
                for part in pointer:
                    if isinstance(node, dict) and part in node:
                        node = node[part]
                    else:
                        ok = False
                        break
                # legacy contracts may contain historical local pointers; only report active unresolvable refs.
                if not ok and spec.parent == ACTIVE_DIR:
                    errors.append(f"{spec.relative_to(OPENAPI_DIR)}: unresolved local ref {ref}")


def main():
    errors = []
    manifest = validate_partition(errors)
    validate_shared_model(manifest, errors)

    active_specs = sorted(ACTIVE_DIR.glob("*.yaml")) if ACTIVE_DIR.exists() else []
    legacy_specs = sorted(LEGACY_DIR.glob("*.yaml")) if LEGACY_DIR.exists() else []
    all_specs = active_specs + legacy_specs
    if not active_specs:
        errors.append("no active OpenAPI specs found in contracts/openapi/active")

    combined = {}
    for path in active_specs:
        parsed = parse_paths(path.read_text(encoding="utf-8"))
        for p, methods in parsed.items():
            combined.setdefault(p, set()).update(methods)

    missing = []
    for path, methods in REQUIRED.items():
        if path not in combined:
            missing.append(f"{path} ({','.join(sorted(methods))})")
        else:
            absent = methods - combined[path]
            if absent:
                missing.append(f"{path} missing method(s): {','.join(sorted(absent))}")
    retired = []
    for path in all_specs:
        parsed = parse_paths(path.read_text(encoding="utf-8"))
        for rp in RETIRED_PATHS:
            if rp in parsed and any(m in parsed[rp] for m in ("post", "put", "delete")):
                retired.append(f"{path.relative_to(OPENAPI_DIR)}:{rp}")
    if retired:
        errors.extend(f"OpenAPI contract still advertises retired write endpoints: {item}" for item in retired)
    if missing:
        errors.append(f"OpenAPI coverage FAILED; missing active S0 endpoints ({len(missing)}):")
        errors.extend(f"  - {item}" for item in missing)
    if not COMPATIBILITY_PATH.exists() or not COMPATIBILITY_PATH.read_text().strip():
        errors.append("missing contracts/openapi/COMPATIBILITY_MATRIX.md")
    else:
        matrix = COMPATIBILITY_PATH.read_text()
        for spec in active_specs:
            rel = f"active/{spec.name}"
            if rel not in matrix:
                errors.append(f"COMPATIBILITY_MATRIX.md does not list {rel}")

    if errors:
        for item in errors:
            print(item, file=sys.stderr)
        return 1
    print(
        f"OpenAPI coverage OK ({len(REQUIRED)} active S0 paths documented; "
        f"{len(active_specs)} active, {len(legacy_specs)} legacy contracts)"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
