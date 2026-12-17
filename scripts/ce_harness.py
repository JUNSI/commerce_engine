#!/usr/bin/env python3
"""Commerce Engine harness v2.0 — validates reactor boundaries, migrations, and Git hygiene."""

import argparse
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APPLICATIONS = frozenset({"commerce", "payment", "management", "integration"})
NAMESPACES = {"mvn": "http://maven.apache.org/POM/4.0.0"}


def cmd_validate(args):
    """Validate that runtime modules do not cross application boundaries."""
    print("[harness] Validating reactor module boundaries...")
    pom = ROOT / "pom.xml"
    tree = ET.parse(pom)
    modules = [m.text.strip() for m in tree.findall("mvn:modules/mvn:module", NAMESPACES)]

    violations = []
    runtimes = {f"apps/{app}-runtime" for app in APPLICATIONS}
    for required in sorted(runtimes | {"platform/contracts-java"}):
        if required not in modules or not (ROOT / required / "pom.xml").is_file():
            violations.append(f"missing reactor module: {required}")

    for module in sorted(m for m in modules if m.startswith("apps/")):
        mod_pom = ROOT / module / "pom.xml"
        if not mod_pom.is_file():
            violations.append(f"missing POM: {module}")
            continue
        mod_tree = ET.parse(mod_pom)
        parent = mod_tree.findtext("mvn:parent/mvn:relativePath", "../pom.xml", NAMESPACES)
        if (mod_pom.parent / parent.strip()).resolve() != pom.resolve():
            violations.append(f"{module}: parent must resolve to root pom.xml")
        for dep in mod_tree.findall(".//mvn:dependencies/mvn:dependency", NAMESPACES):
            group = dep.findtext("mvn:groupId", "", NAMESPACES).strip()
            if group not in ("com.deepcommerce", "${project.groupId}", "${project.parent.groupId}"):
                continue
            artifact = dep.findtext("mvn:artifactId", "", NAMESPACES).strip()
            if (f"apps/{artifact}" in runtimes or
                    (artifact == "payment-service" and module != "apps/payment-runtime") or
                    (artifact == "order-service" and module != "apps/commerce-runtime")):
                violations.append(f"{module} -> {artifact} crosses application boundary")

    if violations:
        print("[harness] FAIL: boundary violations found:")
        for v in violations:
            print(f"  - {v}")
        return 1
    print("[harness] OK")
    return 0


def cmd_migrations(args):
    """Check application-local versions. Flyway orders them numerically, not by filename."""
    root = ROOT / "platform/common-persistence/src/main/resources/db/ce-application"
    if not root.is_dir():
        print(f"[harness] FAIL: missing {root}")
        return 1
    owners = {path.name for path in root.iterdir() if path.is_dir()}
    if owners != APPLICATIONS:
        print(f"[harness] FAIL: missing applications {sorted(APPLICATIONS - owners)}, "
              f"unexpected applications {sorted(owners - APPLICATIONS)}")
        return 1
    for owner in sorted(APPLICATIONS):
        scripts = sorted((root / owner).rglob("*.sql"))
        if not scripts:
            print(f"[harness] FAIL: no migrations for {owner}")
            return 1
        versions = {}
        for script in scripts:
            match = re.fullmatch(r"V([0-9]+(?:[._][0-9]+)*)__(.+)\.sql", script.name)
            if not match:
                print(f"[harness] FAIL: invalid migration name {script.name}")
                return 1
            # Flyway version normalization from fd5d7d9c scripts/ce_harness.py.
            parts = [int(part) for part in re.split("[._]", match[1])]
            while len(parts) > 1 and parts[-1] == 0:
                parts.pop()
            version = tuple(parts)
            if version in versions:
                print(f"[harness] FAIL: duplicate migration: {versions[version]} and {script}")
                return 1
            versions[version] = script
    if getattr(args, "canonical", False):
        return check_manifest(root)
    print("[harness] OK")
    return 0


def check_manifest(root):
    """Compare source migrations in Flyway order to the reviewed Java chain."""
    package = "com/deepcommerce/common/persistence/flyway"
    path = ROOT / "platform/common-persistence/src/main/java" / package / "CanonicalMigrationManifest.java"
    text = path.read_text(encoding="utf-8")
    entries = re.findall(r'"([a-z]+)"\s*,\s*List\.of\(([^)]*)\)', text)
    owners = {p.name for p in root.iterdir() if p.is_dir()}
    if len(entries) != len(owners) or {owner for owner, _ in entries} != owners:
        print("[harness] FAIL: manifest owners do not match migration directories")
        return 1
    for owner, values in entries:
        names = re.findall(r'"([^"]+\.sql)"', values)
        files = list((root / owner).rglob("*.sql"))
        if owner == "commerce":
            # The MySQL resource copy explicitly excludes two historical dialects.
            pom = ET.parse(ROOT / "platform/common-persistence/pom.xml")
            for resource in pom.findall("mvn:build/mvn:resources/mvn:resource", NAMESPACES):
                if resource.findtext("mvn:targetPath", "", NAMESPACES) == "db/ce-mysql/commerce":
                    excluded = {e.text for e in resource.findall("mvn:excludes/mvn:exclude", NAMESPACES)}
                    if excluded != {"V28__inbox_enhancements.sql", "V29__outbox_enhancements.sql"}:
                        print("[harness] FAIL: unexpected Commerce MySQL exclusions")
                        return 1
                    files = [f for f in files if f.name not in excluded]
        ordered = sorted(files, key=lambda f: tuple(map(int, re.split("[._]", f.name[1:].split("__")[0]))))
        if not names or [str(f.relative_to(root / owner).as_posix()) for f in ordered] != names:
            print(f"[harness] FAIL: {owner} migration list differs from {path.name}")
            return 1
    print("[harness] OK: canonical migration lists match")
    return 0


def cmd_doctor(args):
    """Diagnose environment readiness."""
    print("[harness] Environment check:")
    wrapper = ROOT / ("mvnw.cmd" if sys.platform == "win32" else "mvnw")
    print("  ROOT:", ROOT)
    for name, executable in (("Java", "java"), ("Maven", str(wrapper))):
        try:
            result = subprocess.run(
                [executable, "-version"], cwd=ROOT, capture_output=True,
                text=True, errors="replace",
            )
        except OSError as exc:
            print(f"  {name}: {exc}", file=sys.stderr)
            return 1
        combined = (result.stdout + "\n" + result.stderr).strip()
        output = combined.splitlines()
        if result.returncode or not output:
            print(f"  {name} version check failed (exit {result.returncode})", file=sys.stderr)
            return 1
        print(f"  {name}:", output[0])
        pattern = r'\bversion "17(?:\.|")' if name == "Java" else r"Java version: 17(?:\.|,)"
        if not re.search(pattern, combined):
            print(f"  {name} must use JDK 17", file=sys.stderr)
            return 1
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
