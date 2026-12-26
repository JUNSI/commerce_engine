#!/usr/bin/env python3
"""Shared OpenAPI snapshot/compatibility helpers for D-08 contract governance."""
from pathlib import Path
import yaml

ROOT = Path(__file__).resolve().parent.parent
OPENAPI_DIR = ROOT / "contracts/openapi"
ACTIVE_DIR = OPENAPI_DIR / "active"
MANIFEST_PATH = OPENAPI_DIR / "contracts-manifest.yaml"


def load_yaml(path):
    return yaml.safe_load(path.read_text(encoding="utf-8")) or {}


def active_files():
    manifest = load_yaml(MANIFEST_PATH)
    entries = (manifest.get("contracts") or {}).get("active", [])
    files = []
    for entry in entries:
        rel = entry.get("file")
        if rel:
            path = OPENAPI_DIR / rel
            if path.exists():
                files.append((rel, path))
    return files


def _schema_snapshot(schema):
    if not isinstance(schema, dict):
        return {}
    snap = {
        "type": schema.get("type"),
        "required": sorted(schema.get("required") or []),
        "properties": {},
        "enum": sorted([str(v) for v in schema.get("enum") or []]),
    }
    props = schema.get("properties") or {}
    if isinstance(props, dict):
        for name, prop in props.items():
            if isinstance(prop, dict):
                snap["properties"][name] = {
                    "type": prop.get("type"),
                    "format": prop.get("format"),
                    "nullable": bool(prop.get("nullable")),
                }
    return snap


def snapshot():
    doc = {"contracts": {}, "schemas": {}}
    for rel, path in active_files():
        spec = load_yaml(path)
        contract = {"paths": {}, "operationIds": {}, "schemas": {}}
        for endpoint, item in (spec.get("paths") or {}).items():
            if not isinstance(item, dict):
                continue
            methods = {}
            for method in ("get", "post", "put", "patch", "delete"):
                op = item.get(method)
                if not isinstance(op, dict):
                    continue
                params = []
                for p in op.get("parameters") or []:
                    if isinstance(p, dict) and "name" in p:
                        params.append({"name": p.get("name"), "in": p.get("in"), "required": bool(p.get("required"))})
                    elif isinstance(p, dict) and "$ref" in p:
                        params.append({"ref": p.get("$ref")})
                responses = sorted([str(code) for code in (op.get("responses") or {}).keys()])
                entry = {
                    "operationId": op.get("operationId"),
                    "parameters": params,
                    "responses": responses,
                    "deprecated": bool(op.get("deprecated")),
                }
                methods[method] = entry
                if op.get("operationId"):
                    contract["operationIds"][op["operationId"]] = f"{method.upper()} {endpoint}"
            contract["paths"][endpoint] = methods
        schemas = (spec.get("components") or {}).get("schemas") or {}
        if isinstance(schemas, dict):
            for name, schema in schemas.items():
                contract["schemas"][name] = _schema_snapshot(schema)
        doc["contracts"][rel] = contract
    return doc
