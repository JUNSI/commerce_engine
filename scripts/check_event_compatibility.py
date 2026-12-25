#!/usr/bin/env python3
"""A-06/A-08: event contract compatibility gate against checked-in event baseline."""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
EVENTS = ROOT / "contracts/events"
BASELINE = EVENTS / "compatibility-baseline.json"


def schema_shape(schema):
    props = schema.get("properties") or {}
    data = props.get("data") if isinstance(props.get("data"), dict) else {}

    def prop_types(node):
        out = {}
        for k, v in (node.get("properties") or {}).items():
            if isinstance(v, dict):
                out[k] = v.get("type") or ("ref" if "$ref" in v else "any")
        return out

    return {
        "ce_type": schema.get("ce_type"),
        "required": sorted(schema.get("required") or []),
        "properties": prop_types(schema),
        "data_required": sorted(data.get("required") or []),
        "data_properties": prop_types(data),
    }


def snapshot():
    out = {}
    for path in sorted(EVENTS.glob("*.json")):
        if path.name == "compatibility-baseline.json":
            continue
        try:
            schema = json.loads(path.read_text(encoding="utf-8"))
        except Exception:
            continue
        out[path.name] = schema_shape(schema)
    return out


def main():
    if "--update" in sys.argv:
        BASELINE.write_text(json.dumps(snapshot(), indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print(f"Wrote event compatibility baseline: {BASELINE.relative_to(ROOT)}")
        return 0
    if not BASELINE.exists():
        print("event compatibility FAILED: missing contracts/events/compatibility-baseline.json", file=sys.stderr)
        return 1
    baseline = json.loads(BASELINE.read_text(encoding="utf-8"))
    current = snapshot()
    errors = []
    for name, old in baseline.items():
        new = current.get(name)
        if new is None:
            errors.append(f"{name}: event contract removed")
            continue
        if old.get("ce_type") != new.get("ce_type"):
            errors.append(f"{name}: ce_type changed {old.get('ce_type')} -> {new.get('ce_type')}")
        for scope in ("properties", "data_properties"):
            for key, old_type in (old.get(scope) or {}).items():
                new_type = (new.get(scope) or {}).get(key)
                if new_type is None:
                    errors.append(f"{name}: {scope}.{key} removed")
                elif new_type != old_type:
                    errors.append(f"{name}: {scope}.{key} type changed {old_type} -> {new_type}")
        for req in new.get("required", []):
            if req not in old.get("required", []):
                errors.append(f"{name}: newly required envelope field {req}")
        for req in new.get("data_required", []):
            if req not in old.get("data_required", []):
                errors.append(f"{name}: newly required data field {req}")
    if errors:
        print(f"event compatibility FAILED ({len(errors)} breaking change(s)):", file=sys.stderr)
        for err in errors:
            print(" -", err, file=sys.stderr)
        return 1
    print(f"Event contract compatibility OK ({len(current)} schemas, no breaking changes)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
