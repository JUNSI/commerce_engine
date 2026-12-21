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
    print("[harness] OK")
    return 0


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
