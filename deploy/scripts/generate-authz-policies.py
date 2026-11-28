#!/usr/bin/env python3
"""
Generate Istio AuthorizationPolicy from contracts/dependencies.yaml
Usage: python generate-authz-policies.py [output-dir]
Output: One AuthorizationPolicy per callee in deploy/istio/authorization-policies/
"""

import sys
import os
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


def group_by_callee(deps):
    """Group dependencies by callee, collecting allowed callers and types."""
    callee_rules = defaultdict(lambda: {"callers": set(), "types": set(), "interfaces": []})
    for dep in deps:
        caller = dep.get("caller") or dep.get("subscriber")
        callee = dep.get("callee") or dep.get("subscriber")
        dep_type = dep.get("type", "sync-query")
        interface = dep.get("interface", "*")
        if not caller or not callee:
            continue
        # For event-subscription, the subscriber is the callee (consumer)
        if dep_type == "event-subscription":
            # Event subscribers are implicit; we don't block event bus traffic via AuthZ
            # but we document them for audit
            continue
        callee_rules[callee]["callers"].add(caller)
        callee_rules[callee]["types"].add(dep_type)
        callee_rules[callee]["interfaces"].append({
            "caller": caller,
            "interface": interface,
            "timeout": dep.get("timeout", "N/A"),
            "type": dep_type,
        })
    return callee_rules


def sanitize_name(name):
    """Sanitize service name for Kubernetes resource naming."""
    return name.lower().replace("_", "-").replace(".", "-")[:63]


def generate_policy(callee, rules):
    callers = sorted(rules["callers"])
    types = sorted(rules["types"])
    # Build principals list from callers
    principals = []
    for caller in callers:
        # Handle wildcard patterns like oms-adapter-*
        if "*" in caller:
            principals.append(f"cluster.local/ns/default/sa/{caller.replace('*', '.*')}")
        else:
            principals.append(f"cluster.local/ns/default/sa/{caller}")

    policy = {
        "apiVersion": "security.istio.io/v1beta1",
        "kind": "AuthorizationPolicy",
        "metadata": {
            "name": f"{sanitize_name(callee)}-authz",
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
            "rules": [
                {
                    "from": [
                        {
                            "source": {
                                "principals": principals
                            }
                        }
                    ],
                    "to": [
                        {
                            "operation": {
                                "methods": ["GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS"],
                                "paths": ["/*"],
                            }
                        }
                    ],
                }
            ],
        },
    }
    return policy


def generate_default_deny_policy():
    """Generate a default deny policy for the mesh (audit mode in dev/sit, enforce in prod)."""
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
            "action": "DENY",
            "rules": [{}],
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
        filename = f"{sanitize_name(callee)}-authz.yaml"
        filepath = output_dir / filename
        with open(filepath, "w", encoding="utf-8") as f:
            yaml.dump(policy, f, sort_keys=False, allow_unicode=True)
        print(f"  Written: {filepath} (callers: {', '.join(sorted(policy['metadata']['annotations']['deepcommerce/allowed-callers'].split(',')))})")


def main():
    output_dir = sys.argv[1] if len(sys.argv) > 1 else str(DEFAULT_OUTPUT)
    print(f"Loading dependencies from: {DEPS_FILE}")
    deps = load_dependencies()
    print(f"Loaded {len(deps)} dependency entries")

    callee_rules = group_by_callee(deps)
    print(f"Grouped into {len(callee_rules)} callee policies")

    policies = {}
    for callee, rules in callee_rules.items():
        policies[callee] = generate_policy(callee, rules)

    print(f"Writing policies to: {output_dir}")
    write_policies(policies, output_dir)
    print("Done.")


if __name__ == "__main__":
    main()
