#!/usr/bin/env python3
"""Ensure active S0 Admin Console runtime endpoints are documented in OpenAPI contracts."""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OPENAPI_DIR = ROOT / "contracts/openapi"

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

def parse_paths(text: str):
    found = {}
    current = None
    for raw in text.splitlines():
        line = raw.rstrip()
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        indent = len(line) - len(line.lstrip(" "))
        if indent == 2 and line.strip().endswith(":"):
            key = line.strip()[:-1].strip("'\"")
            if key.startswith("/"):
                current = key
                found.setdefault(current, set())
            else:
                current = None
        elif indent == 4 and current is not None:
            m = re.match(r"^(get|post|put|patch|delete):$", line.strip())
            if m:
                found[current].add(m.group(1))
    return found

def main():
    specs = []
    for path in sorted(OPENAPI_DIR.glob("*.yaml")):
        specs.append((path, path.read_text(encoding="utf-8")))
    combined = {}
    for path, text in specs:
        parsed = parse_paths(text)
        for p, methods in parsed.items():
            combined.setdefault(p, set()).update(methods)
            if p in RETIRED_PATHS and "get" not in methods and methods:
                pass
    missing = []
    for path, methods in REQUIRED.items():
        if path not in combined:
            missing.append(f"{path} ({','.join(sorted(methods))})")
        else:
            absent = methods - combined[path]
            if absent:
                missing.append(f"{path} missing method(s): {','.join(sorted(absent))}")
    retired = []
    for path, text in specs:
        parsed = parse_paths(text)
        for rp in RETIRED_PATHS:
            if rp in parsed and any(m in parsed[rp] for m in ("post", "put", "delete")):
                retired.append(f"{path.name}:{rp}")
    if missing or retired:
        if missing:
            print("OpenAPI coverage FAILED; missing active S0 endpoints:", file=sys.stderr)
            for item in missing:
                print("  -", item, file=sys.stderr)
        if retired:
            print("OpenAPI contract still advertises retired write endpoints:", file=sys.stderr)
            for item in retired:
                print("  -", item, file=sys.stderr)
        return 1
    print(f"OpenAPI coverage OK ({len(REQUIRED)} active S0 paths documented)")
    return 0

if __name__ == "__main__":
    sys.exit(main())
