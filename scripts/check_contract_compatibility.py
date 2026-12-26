#!/usr/bin/env python3
"""D-08: block breaking OpenAPI changes against the checked-in compatibility baseline."""
import json
import sys
from pathlib import Path
from contract_snapshot import ROOT, snapshot

BASELINE = ROOT / "contracts/openapi/compatibility-baseline.json"
METHODS = ("get", "post", "put", "patch", "delete")


def main():
    if not BASELINE.exists():
        print("contract compatibility FAILED: missing contracts/openapi/compatibility-baseline.json", file=sys.stderr)
        return 1
    baseline = json.loads(BASELINE.read_text(encoding="utf-8"))
    current = snapshot()
    errors = []
    for rel, old_contract in (baseline.get("contracts") or {}).items():
        new_contract = (current.get("contracts") or {}).get(rel)
        if not new_contract:
            errors.append(f"{rel}: active contract removed")
            continue
        for endpoint, old_methods in (old_contract.get("paths") or {}).items():
            new_methods = (new_contract.get("paths") or {}).get(endpoint)
            if not new_methods:
                errors.append(f"{rel}: removed path {endpoint}")
                continue
            for method in METHODS:
                if method not in old_methods:
                    continue
                if method not in new_methods:
                    errors.append(f"{rel}: removed method {method.upper()} {endpoint}")
                    continue
                old_op = old_methods[method]
                new_op = new_methods[method]
                old_oid = old_op.get("operationId")
                new_oid = new_op.get("operationId")
                if old_oid and old_oid != new_oid:
                    errors.append(f"{rel}: operationId changed on {method.upper()} {endpoint}: {old_oid} -> {new_oid}")
                old_responses = set(old_op.get("responses") or [])
                new_responses = set(new_op.get("responses") or [])
                for removed in sorted(old_responses - new_responses):
                    errors.append(f"{rel}: response status {removed} removed from {method.upper()} {endpoint}")
                old_params = {(p.get("name"), p.get("in"), bool(p.get("required"))): p
                              for p in (old_op.get("parameters") or []) if p.get("name")}
                new_params = {(p.get("name"), p.get("in"), bool(p.get("required"))): p
                              for p in (new_op.get("parameters") or []) if p.get("name")}
                old_names = {(k[0], k[1]) for k in old_params}
                new_names = {(k[0], k[1]) for k in new_params}
                for name, location in sorted(old_names - new_names):
                    errors.append(f"{rel}: parameter {name} ({location}) removed from {method.upper()} {endpoint}")
                for key in new_params:
                    if key[0] not in {n[0] for n in old_names if n[1] == key[1]} and key[2]:
                        errors.append(f"{rel}: new required parameter {key[0]} ({key[1]}) added to {method.upper()} {endpoint}")
        old_schemas = old_contract.get("schemas") or {}
        new_schemas = new_contract.get("schemas") or {}
        for name, old_schema in old_schemas.items():
            new_schema = new_schemas.get(name)
            if not new_schema:
                errors.append(f"{rel}: schema {name} removed")
                continue
            for prop, old_prop in (old_schema.get("properties") or {}).items():
                new_prop = (new_schema.get("properties") or {}).get(prop)
                if not new_prop:
                    errors.append(f"{rel}: schema {name} property {prop} removed")
                    continue
                if old_prop.get("type") and new_prop.get("type") != old_prop.get("type"):
                    errors.append(f"{rel}: schema {name}.{prop} type changed {old_prop.get('type')} -> {new_prop.get('type')}")
            for req in new_schema.get("required") or []:
                if req not in (old_schema.get("required") or []):
                    errors.append(f"{rel}: schema {name} newly requires field {req}")
    if errors:
        print(f"contract compatibility FAILED ({len(errors)} breaking change(s)):", file=sys.stderr)
        for err in errors:
            print(" -", err, file=sys.stderr)
        return 1
    print("Contract compatibility OK (no breaking changes against baseline)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
