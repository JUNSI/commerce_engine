#!/usr/bin/env python3
"""
Generate Istio AuthorizationPolicy from contracts/dependencies.yaml
Usage: python generate-authz-policies.py [output-dir]
Output: One AuthorizationPolicy per callee in deploy/istio/authorization-policies/
"""

import sys
import re
import yaml
from collections import defaultdict
from pathlib import Path

SCRIPT_DIR = Path(__file__).parent.resolve()
REPO_ROOT = SCRIPT_DIR.parent.parent
DEPS_FILE = REPO_ROOT / "contracts" / "dependencies.yaml"
DEFAULT_OUTPUT = REPO_ROOT / "deploy" / "istio" / "authorization-policies"


def load_dependencies():
    with open(DEPS_FILE, "r", encoding="utf-8") as f:
        data = yaml.safe_load(f)
    return data.get("dependencies", [])


def registered_operations(dep):
    """Upper bound only. A new dependency must also be explicitly reviewed."""
    caller, callee, interface = (dep[k] for k in ("caller", "callee", "interface"))
    if callee == "auth-forwarder" or interface == "GET ES views (TH)":
        # No forward endpoint. Never infer verify or introspect privileges.
        return set()
    operations = set()
    if " " not in interface:
        if dep["type"] != "saga-step":
            raise ValueError(interface)
        for proto in (REPO_ROOT / "contracts/proto" / callee / "v1").glob("*.proto"):
            src = re.sub(r"//[^\n]*", "", proto.read_text(encoding="utf8"))
            package = re.search(r"package\s+([\w.]+);", src)[1]
            for service, body in re.findall(r"service\s+(\w+)\s*\{([^}]*)\}", src):
                if "Admin" in service:
                    continue
                for rpc in re.findall(r"\brpc\s+(\w+)\s*\(", body):
                    if rpc in interface.split("/"):
                        operations.add(f"POST /{package}.{service}/{rpc}")
        return operations

    methods = None
    for part in interface.split(", "):
        if " " in part:
            methods, part = part.split()
        if not methods or not re.fullmatch(r"/(?:[\w-]+|\{\w+\})(?:/(?:[\w-]+|\{\w+\}))*/?\*?", part):
            raise ValueError(interface)
        if caller == "admin-bff" and not (part.startswith("/admin/api/v1/") or part.startswith("/api/v1/")):
            continue  # Do not guess an omitted admin prefix.
        path = re.sub(r"\{\w+\}", "{*}", part)
        paths = [path]
        if path.endswith("*") and not path.endswith("/*"):
            paths = [path[:-1], path[:-1] + "/*"]
        for method in methods.split("/"):
            if method not in {"GET", "POST", "PUT", "PATCH", "DELETE"}:
                raise ValueError(method)
            operations.update(f"{method} {route}" for route in paths)
    return operations


def group_by_callee(deps, matrix):
    rules = defaultdict(list)
    seen = set()
    for dep in deps:
        if dep["type"] == "event-subscription":
            continue
        caller, callee = dep["caller"], dep["callee"]
        if not all(re.fullmatch(r"[a-z0-9]+(?:-[a-z0-9]+)*", name) for name in (caller, callee)):
            raise ValueError("Expected exact service names")
        key = callee, caller
        if key in seen:
            raise ValueError(f"Duplicate dependency {key}")
        seen.add(key)
        grant = matrix[callee][caller]
        if grant["interface"] != dep["interface"] or not isinstance(grant["allow"], list):
            raise ValueError(f"Review operation matrix for {key}")
        if not set(grant["allow"]) <= registered_operations(dep):
            raise ValueError(f"Unregistered operation for {key}")
        rules[callee]  # Keep a deny-by-default policy even without grants.
        for operation in grant["allow"]:
            method, path = operation.split()
            rules[callee].append((caller, method, path, dep["type"]))
    if seen != {(b, a) for b in matrix for a in matrix[b]}:
        raise ValueError("Stale service pair in operation matrix")
    return rules


def generate_policy(callee, rules):
    callers = sorted({rule[0] for rule in rules})
    types = sorted({rule[3] for rule in rules})
    grants = []
    for caller, method, path, _ in sorted(rules):
        principal = f"cluster.local/ns/default/sa/{caller}"
        grants.append({
            "from": [{"source": {"principals": [principal]}}],
            "to": [{"operation": {"methods": [method], "paths": [path]}}],
        })

    policy = {
        "apiVersion": "security.istio.io/v1beta1",
        "kind": "AuthorizationPolicy",
        "metadata": {
            "name": f"{callee}-authz",
            "namespace": "default",
            "labels": {
                "app.kubernetes.io/managed-by": "ci-dependencies-generator",
                "app.kubernetes.io/part-of": "commerce-engine",
                "deepcommerce/callee": callee,
            },
            "annotations": {
                "deepcommerce/dependencies-version": "v1.0",
                "deepcommerce/allowed-callers": ",".join(callers),
                "deepcommerce/allowed-types": ",".join(types),
            },
        },
        "spec": {
            "selector": {
                "matchLabels": {
                    "app": callee,
                }
            },
            "action": "ALLOW",
            "rules": grants,
        },
    }
    return policy


def generate_default_deny_policy():
    """An empty ALLOW matches nothing. DENY [{}] would override every grant."""
    return {
        "apiVersion": "security.istio.io/v1beta1",
        "kind": "AuthorizationPolicy",
        "metadata": {
            "name": "default-deny-all",
            "namespace": "default",
            "labels": {
                "app.kubernetes.io/managed-by": "ci-dependencies-generator",
                "app.kubernetes.io/part-of": "commerce-engine",
            },
        },
        "spec": {
            "action": "ALLOW",
            "rules": [],
        },
    }


def write_policies(policies, output_dir):
    output_dir = Path(output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    # Write default deny
    deny_file = output_dir / "00-default-deny.yaml"
    with open(deny_file, "w", encoding="utf-8") as f:
        yaml.dump(generate_default_deny_policy(), f, sort_keys=False, allow_unicode=True)
    print(f"  Written: {deny_file}")

    # Write per-callee policies
    for callee, policy in sorted(policies.items()):
        filename = f"{callee}-authz.yaml"
        filepath = output_dir / filename
        with open(filepath, "w", encoding="utf-8") as f:
            yaml.dump(policy, f, sort_keys=False, allow_unicode=True)
        print(f"  Written: {filepath} (callers: {', '.join(sorted(policy['metadata']['annotations']['deepcommerce/allowed-callers'].split(',')))})")


def main():
    output_dir = sys.argv[1] if len(sys.argv) > 1 else str(DEFAULT_OUTPUT)
    print(f"Loading dependencies from: {DEPS_FILE}")
    deps = load_dependencies()
    print(f"Loaded {len(deps)} dependency entries")

    matrix = yaml.safe_load((REPO_ROOT / "contracts/mesh-operations.yaml").read_text(encoding="utf8"))
    callee_rules = group_by_callee(deps, matrix)
    print(f"Grouped into {len(callee_rules)} callee policies")

    policies = {}
    for callee, rules in callee_rules.items():
        policies[callee] = generate_policy(callee, rules)

    print(f"Writing policies to: {output_dir}")
    write_policies(policies, output_dir)
    print("Done.")


if __name__ == "__main__":
    main()
