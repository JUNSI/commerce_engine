"""Verify the repository's CloudEvents contracts against JSON Schema 2020-12."""
import json
import sys
from pathlib import Path

from jsonschema import Draft202012Validator, SchemaError

ENVELOPE = set("specversion type source id time channel traceid bizkey data".split())


def unique_fields(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"duplicate key {key}")
        result[key] = value
    return result


def reject_constant(value):
    raise ValueError(f"invalid JSON number {value}")


def validate(path):
    schema = json.loads(path.read_text(encoding="utf-8"),
                        object_pairs_hook=unique_fields, parse_constant=reject_constant)
    Draft202012Validator.check_schema(schema)
    if not isinstance(schema, dict) or schema.get("$schema") != Draft202012Validator.META_SCHEMA["$id"]:
        raise ValueError("expected a Draft 2020-12 object schema")
    fields = schema.get("properties", {})
    if schema.get("type") != "object" or not ENVELOPE <= fields.keys():
        raise ValueError("missing CloudEvents envelope properties")
    if not ENVELOPE.issubset(schema.get("required", [])):
        raise ValueError("missing required envelope fields")
    event_type = schema.get("ce_type")
    if not isinstance(event_type, str) or not event_type.strip():
        raise ValueError("missing ce_type")
    for name, expected in (("specversion", "1.0"), ("type", event_type)):
        if not isinstance(fields[name], dict) or fields[name].get("const") != expected:
            raise ValueError(f"expected properties.{name}.const = {expected}")


def check(directory):
    paths = sorted(directory.rglob("*.json"))
    if not paths:
        raise ValueError(f"no event contracts in {directory}")
    for path in paths:
        try:
            validate(path)
        except (ValueError, SchemaError) as error:
            raise ValueError(f"{path} {error}") from error
    return len(paths)


if __name__ == "__main__":
    try:
        print("Validated event schemas", check(Path("contracts/events")))
    except ValueError as error:
        sys.exit(str(error))
