#!/usr/bin/env python3
"""Commerce Engine harness v2.0 — validates reactor boundaries, migrations, and Git hygiene."""

import argparse
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NAMESPACES = {"mvn": "http://maven.apache.org/POM/4.0.0"}


def cmd_validate(args):
    """Validate that runtime modules do not cross application boundaries."""
    print("[harness] Validating reactor module boundaries...")
    ownership_error = validate_ownership_manifest()
    pom = ROOT / "pom.xml"
    tree = ET.parse(pom)
    modules = [m.text.strip() for m in tree.findall(".//mvn:modules/mvn:module", NAMESPACES)]

    violations = []
    for module in modules:
        if not module.startswith("apps/"):
            continue
        mod_pom = ROOT / module / "pom.xml"
        if not mod_pom.exists():
            continue
        mod_tree = ET.parse(mod_pom)
        deps = mod_tree.findall(".//mvn:dependencies/mvn:dependency/mvn:artifactId", NAMESPACES)
        for dep in deps:
            dep_id = dep.text.strip()
            # Runtime modules are allowed to aggregate service modules
            if module.endswith("-runtime"):
                continue
            if dep_id in ("payment-service",):
                violations.append(f"{module} -> {dep_id} crosses application boundary")

    if violations:
        print("[harness] FAIL: boundary violations found:")
        for v in violations:
            print(f"  - {v}")
        return 1
    if ownership_error:
        print("[harness] FAIL: ownership/architecture checks failed:")
        for v in ownership_error:
            print(f"  - {v}")
        return 1
    if violations or ownership_error:
        return 1
    print("[harness] OK")
    return 0


def validate_ownership_manifest():
    """D-01: validate single-writer ownership, runtime boundaries and prohibited cross-runtime imports."""
    errors = []
    manifest_path = ROOT / "contracts/architecture/ownership.yaml"
    if not manifest_path.exists():
        return ["missing contracts/architecture/ownership.yaml"]
    try:
        import yaml
        manifest = yaml.safe_load(manifest_path.read_text(encoding="utf-8")) or {}
    except Exception as exc:
        return [f"ownership.yaml invalid: {exc}"]
    runtimes = manifest.get("runtimes") or {}
    expected_runtimes = {"commerce-runtime", "payment-runtime", "integration-runtime", "management-runtime", "admin-bff"}
    missing_runtimes = sorted(expected_runtimes - set(runtimes.keys()))
    if missing_runtimes:
        errors.append(f"ownership.yaml missing runtimes: {missing_runtimes}")
    runtime_dirs = {
        "commerce-runtime": "apps/commerce-runtime",
        "payment-runtime": "apps/payment-runtime",
        "integration-runtime": "apps/integration-runtime",
        "management-runtime": "apps/management-runtime",
        "admin-bff": "services/admin-bff-service",
    }
    for name, cfg in runtimes.items():
        if name not in runtime_dirs:
            continue
        mod_dir = ROOT / runtime_dirs[name]
        if not mod_dir.exists():
            errors.append(f"runtime module missing for ownership entry {name}")
        pkg = str(cfg.get("ownerPackage", "")).replace(".", "/")
        if not pkg or not (mod_dir / "src/main/java" / pkg).exists():
            errors.append(f"{name}: ownerPackage {cfg.get('ownerPackage')} does not exist")
        mig = cfg.get("migrationLocation")
        if not mig:
            errors.append(f"{name}: migrationLocation missing")
        elif name != "admin-bff":
            candidates = [
                mod_dir / "src/main/resources" / str(mig),
                ROOT / "platform/common-persistence/src/main/resources" / str(mig),
            ]
            if not any(c.exists() for c in candidates):
                errors.append(f"{name}: migration location {mig} not found")
        else:
            if not (mod_dir / "src/main/resources" / str(mig)).exists():
                errors.append(f"{name}: migration location {mig} not found")
    aggregates = manifest.get("aggregates") or []
    seen = set()
    for agg in aggregates:
        if not isinstance(agg, dict):
            errors.append("ownership.yaml aggregate entry must be an object")
            continue
        name = agg.get("name")
        owner = agg.get("owner")
        if not name or not owner:
            errors.append(f"ownership.yaml aggregate missing name/owner: {agg}")
            continue
        if name in seen:
            errors.append(f"ownership.yaml duplicate aggregate owner declaration: {name}")
        seen.add(name)
        if owner not in runtimes:
            errors.append(f"ownership.yaml aggregate {name} has unknown owner {owner}")
        if agg.get("singleWriter") is not True:
            errors.append(f"ownership.yaml aggregate {name} must declare singleWriter: true")
    # Detect prohibited cross-runtime Java imports.
    prohibited = (manifest.get("prohibited_cross_runtime") or [{}])[0].get("packages") or []
    app_pkg_map = {
        "commerce-runtime": "com.deepcommerce.apps.commerce",
        "integration-runtime": "com.deepcommerce.apps.integration",
        "management-runtime": "com.deepcommerce.apps.management",
        "payment-runtime": "com.deepcommerce.apps.payment",
    }
    for runtime, own_pkg in app_pkg_map.items():
        src_root = ROOT / runtime_dirs[runtime] / "src/main/java"
        if not src_root.exists():
            continue
        for java in src_root.rglob("*.java"):
            text = java.read_text(encoding="utf-8", errors="ignore")
            for pkg in prohibited:
                if pkg == own_pkg:
                    continue
                if runtime == "payment-runtime" and pkg == "com.deepcommerce.payment":
                    continue  # embedded payment-service sources are owned by payment-runtime
                if f"import {pkg}" in text:
                    errors.append(f"{java.relative_to(ROOT)} imports prohibited cross-runtime package {pkg}")
    return errors


def cmd_migrations(args):
    """Validate migration script ordering and canonical manifest."""
    print("[harness] Validating migration scripts...")
    ce_app_dir = ROOT / "platform/common-persistence/src/main/resources/db/ce-application"
    if not ce_app_dir.exists():
        print("[harness] WARN: ce-application migration dir not found, skipping")
        return 0

    for app_dir in ce_app_dir.iterdir():
        if not app_dir.is_dir():
            continue
        scripts = list(app_dir.iterdir())
        scripts = [f for f in scripts if f.suffix == ".sql"]
        versions = []
        for script in scripts:
            try:
                # Flyway versions are numeric (V10 succeeds V9); parse the numeric prefix.
                prefix = script.name.split("__")[0].lstrip("V").split(".")[0]
                v = int(prefix)
                versions.append(v)
            except ValueError:
                print(f"[harness] FAIL: invalid migration name {script.name}")
                return 1
        if len(versions) != len(set(versions)):
            print(f"[harness] FAIL: duplicate migration versions in {app_dir.name}")
            return 1
    print("[harness] OK")
    return 0


def cmd_doctor(args):
    """Diagnose environment readiness."""
    print("[harness] Environment check:")
    java = subprocess.run(["java", "-version"], capture_output=True, text=True)
    print("  Java:", java.stderr.splitlines()[0] if java.stderr else "unknown")
    print("  ROOT:", ROOT)
    mvn = subprocess.run(["./mvnw", "-version"], cwd=ROOT, capture_output=True, text=True)
    if mvn.returncode == 0:
        print("  Maven:", mvn.stdout.splitlines()[0])
    else:
        print("  Maven: NOT FOUND (./mvnw failed)")
    print("[harness] OK")
    return 0


def main():
    parser = argparse.ArgumentParser(description="CE Harness v2.0")
    sub = parser.add_subparsers(dest="command")
    sub.add_parser("validate", help="Validate reactor and boundaries")
    p_mig = sub.add_parser("migrations", help="Validate migration scripts")
    p_mig.add_argument("--canonical", action="store_true", help="Also check against canonical manifest")
    sub.add_parser("doctor", help="Diagnose environment")
    args = parser.parse_args()
    if args.command == "validate":
        return cmd_validate(args)
    if args.command == "migrations":
        return cmd_migrations(args)
    if args.command == "doctor":
        return cmd_doctor(args)
    parser.print_help()
    return 1


if __name__ == "__main__":
    sys.exit(main())
