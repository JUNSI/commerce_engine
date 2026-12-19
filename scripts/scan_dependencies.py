#!/usr/bin/env python3
"""Resolve dependency coordinates locally and scan them against a local Trivy database."""

import argparse
from collections import Counter
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import subprocess
import sys
import tarfile
import tempfile
from urllib.parse import quote, unquote
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parent.parent
CACHE = ROOT / ".cache" / "dependency-scan"
VERSION = "0.76.2"
RELEASE = f"https://github.com/aquasecurity/trivy/releases/download/v{VERSION}"
ARCHIVES = {
    ("Darwin", "arm64"): (
        "macOS-ARM64", "ae7ea358326960406b703c77b2ac490190797d80b306b5b50c2a27221da0a5b8",
    ),
    ("Linux", "x86_64"): (
        "Linux-64bit", "bc0fc726e017b8927a62b2d3531d7a84ee01769daf5c99ed866dced54089fdbf",
    ),
}
TREE = "org.apache.maven.plugins:maven-dependency-plugin:3.11.0:tree"
POM = "{http://maven.apache.org/POM/4.0.0}"
FINDINGS_EXIT = 10


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def run(command, log, env=None, timeout=300):
    with log.open("wb") as output:
        return subprocess.run(command, cwd=ROOT, env=env, timeout=timeout,
                              stdout=output, stderr=subprocess.STDOUT, check=False).returncode


def trivy_binary(directory):
    machine = (platform.system(), platform.machine())
    if machine not in ARCHIVES:
        raise ValueError("Dependency scanner supports macOS ARM64 and Linux x64")
    suffix, digest = ARCHIVES[machine]
    name = f"trivy_{VERSION}_{suffix}.tar.gz"
    downloads = CACHE / "downloads"
    downloads.mkdir(parents=True, exist_ok=True)
    archive = downloads / name
    if not archive.is_file():
        with tempfile.TemporaryDirectory(dir=downloads) as temporary:
            download = Path(temporary) / name
            code = run(["curl", "--fail", "--silent", "--show-error", "--location", "--connect-timeout", "15",
                        "--max-time", "240", "--output", str(download), f"{RELEASE}/{name}"],
                       directory / "trivy-download.log")
            if code or hashlib.sha256(download.read_bytes()).hexdigest() != digest:
                raise ValueError("Official Trivy archive download or integrity check failed")
            download.replace(archive)
    if hashlib.sha256(archive.read_bytes()).hexdigest() != digest:
        raise ValueError(f"Trivy archive digest mismatch: {archive}")
    destination = directory / "trivy"
    with tarfile.open(archive, "r:gz") as tar:
        member = tar.getmember("trivy")
        if not member.isfile():
            raise ValueError("Trivy archive binary is not a regular file")
        with tar.extractfile(member) as binary:
            destination.write_bytes(binary.read())
    destination.chmod(0o700)
    return destination


def maven_roots():
    parent = ET.parse(ROOT / "pom.xml").getroot()
    modules = parent.findall(f"{POM}modules/{POM}module")
    if not modules:
        raise ValueError("No Maven reactor modules")
    return [ROOT, *(ROOT / module.text for module in modules)]


def coordinate(node):
    fields = tuple(node[name] for name in ("groupId", "artifactId", "version"))
    if not all(isinstance(field, str) and field for field in fields):
        raise ValueError("Maven coordinate is incomplete")
    return fields


def maven_components(trees):
    reactor = {coordinate(tree) for tree in trees}
    components = {}
    for tree in trees:
        pending = list(tree.get("children", []))
        while pending:
            dependency = pending.pop()
            pending.extend(dependency.get("children", []))
            if dependency["scope"] not in {"compile", "runtime"}:
                raise ValueError("Maven dependency tree contains a non-runtime scope")
            group, name, version = coordinate(dependency)
            if (group, name, version) in reactor:
                continue
            purl = f"pkg:maven/{quote(group, safe='')}/{quote(name, safe='')}@{quote(version, safe='')}"
            # Advisories identify Maven libraries by GAV, including native classifier builds.
            components[purl] = {"type": "library", "group": group, "name": name,
                                "version": version, "purl": purl, "bom-ref": purl}
    if not components:
        raise ValueError("Maven runtime inventory is empty")
    return list(components.values())


def resolve_maven(directory, args):
    relative = f"target/{directory.name}-runtime-tree.json"
    command = ["./mvnw", "-B", "-ntp"]
    if args.maven_settings:
        command += ["-s", str(args.maven_settings.resolve())]
    if args.maven_local_repo:
        command += [f"-Dmaven.repo.local={args.maven_local_repo.resolve()}"]
    if args.maven_offline:
        command.append("-o")
    command += ["-Dscope=runtime", "-DoutputType=json", f"-DoutputFile={relative}", TREE]
    if run(command, directory / "maven.log"):
        raise ValueError("Maven runtime dependency resolution failed")
    trees = []
    for module in maven_roots():
        resolved = read_json(module / relative)
        pom = ET.parse(module / "pom.xml").getroot()
        if resolved["artifactId"] != pom.findtext(f"{POM}artifactId"):
            raise ValueError(f"Dependency tree belongs to a different Maven module: {module.name}")
        trees.append(resolved)
    return maven_components(trees)


def npm_components(frontend=ROOT / "admin-console"):
    lock = read_json(frontend / "package-lock.json")
    project = read_json(frontend / "package.json")
    packages = lock["packages"]
    for section in ("dependencies", "devDependencies", "optionalDependencies", "peerDependencies"):
        if packages[""].get(section, {}) != project.get(section, {}):
            raise ValueError(f"npm lockfile and package.json disagree in {section}")
    components = {}
    for path, package in packages.items():
        if not path:
            continue
        name = package.get("name") or path.rsplit("node_modules/", 1)[-1]
        version = package["version"]
        if "node_modules/" not in path or package.get("link") or not version:
            raise ValueError("Unsupported npm lockfile package entry")
        purl = f"pkg:npm/{quote(name, safe='/')}@{quote(version, safe='')}"
        components[purl] = {"type": "library", "name": name, "version": version,
                            "purl": purl, "bom-ref": purl}
    if not components:
        raise ValueError("npm lockfile inventory is empty")
    return list(components.values())


def check_npm_lock(frontend, log):
    # Let npm validate nested dependencies and aliases using its own resolution rules.
    command = ["npm", "--prefix", str(frontend), "ls", "--package-lock-only", "--all", "--json",
               "--include=dev", "--include=optional", "--include=peer",
               "--offline", "--ignore-scripts", "--no-audit", "--no-fund"]
    if run(command, log):
        raise ValueError("npm lockfile dependency graph is incomplete or inconsistent")


def report_counts(report, components, exit_code):
    expected = {unquote(component["purl"]) for component in components}
    observed = set()
    findings = 0
    for result in report["Results"]:
        findings += len(result.get("Vulnerabilities") or [])
        if result.get("ExperimentalModifiedFindings"):
            raise ValueError("Scanner applied unexpected findings modifications")
        for package in result.get("Packages") or []:
            purl = package.get("Identifier", {}).get("PURL")
            if purl:
                observed.add(unquote(purl.split("?", 1)[0]))
    missing = expected - observed
    unexpected = observed - expected
    if not expected or missing or unexpected:
        raise ValueError(f"Vulnerability scan inventory differs: {len(missing)} missing, {len(unexpected)} unexpected")
    if bool(findings) != (exit_code == FINDINGS_EXIT):
        raise ValueError("Vulnerability scanner report and exit code disagree")
    return findings


def finding_summary(report):
    """Keep package counts distinct from advisory counts and omit raw descriptions."""
    totals = Counter()
    grouped = {}
    for result in report["Results"]:
        for item in result.get("Vulnerabilities") or []:
            severity = item.get("Severity") or "UNKNOWN"
            key = (result.get("Type", "unknown"), item["PkgName"], item["InstalledVersion"])
            grouped.setdefault(key, Counter())[severity] += 1
            totals[severity] += 1
    return {"affected_packages": len(grouped), "by_severity": dict(totals),
            "packages": [{"type": kind, "name": name, "version": version, "by_severity": dict(counts)}
                         for (kind, name, version), counts in sorted(grouped.items())]}


def database_metadata(cache):
    metadata = read_json(cache / "db" / "metadata.json")

    def timestamp(field):
        match = re.fullmatch(r"(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(?:\.\d+)?Z", metadata[field])
        if not match:
            raise ValueError(f"Invalid Trivy database timestamp: {field}")
        return datetime.fromisoformat(match[1]).replace(tzinfo=timezone.utc)

    updated = timestamp("UpdatedAt")
    next_update = timestamp("NextUpdate")
    if not updated <= datetime.now(timezone.utc) < next_update:
        raise ValueError("Vulnerability database is stale or its timestamp is invalid; refresh it")
    if not (cache / "db" / "trivy.db").stat().st_size:
        raise ValueError("Vulnerability database is empty")
    return metadata


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--refresh-db", action="store_true", help="Download public vulnerability data before scanning")
    parser.add_argument("--db-cache", type=Path, default=CACHE / "trivy-db")
    parser.add_argument("--maven-local-repo", type=Path)
    parser.add_argument("--maven-settings", type=Path)
    parser.add_argument("--maven-offline", action="store_true")
    args = parser.parse_args()
    CACHE.mkdir(parents=True, exist_ok=True)
    directory = Path(tempfile.mkdtemp(prefix="run-", dir=CACHE))
    try:
        binary = trivy_binary(directory)
        db_cache = args.db_cache.resolve()
        env = {key: value for key, value in os.environ.items() if not key.startswith("TRIVY_")}
        common = ["--config", "", "--cache-dir", str(db_cache), "--disable-telemetry", "--skip-version-check"]
        if args.refresh_db:
            if run([str(binary), "image", *common, "--download-db-only", "--no-progress"],
                   directory / "db-refresh.log", env):
                raise ValueError("Vulnerability database refresh failed")
        metadata = database_metadata(db_cache)
        (directory / "database-metadata.json").write_text(json.dumps(metadata) + "\n", encoding="utf-8")
        check_npm_lock(ROOT / "admin-console", directory / "npm-lock.log")
        components = resolve_maven(directory, args) + npm_components()
        sbom = directory / "dependencies.cdx.json"
        sbom.write_text(json.dumps({"bomFormat": "CycloneDX", "specVersion": "1.5", "version": 1,
                                   "components": components}, indent=2) + "\n", encoding="utf-8")
        report = directory / "vulnerabilities.json"
        code = run([str(binary), "sbom", *common, "--scanners", "vuln", "--pkg-types", "library",
                    "--offline-scan", "--skip-db-update", "--skip-java-db-update", "--ignorefile", "",
                    "--list-all-pkgs", "--format", "json", "--output", str(report),
                    "--exit-code", str(FINDINGS_EXIT), str(sbom)], directory / "trivy.log", env)
        if code not in (0, FINDINGS_EXIT):
            raise ValueError("Local vulnerability scan failed")
        data = read_json(report)
        findings = report_counts(data, components, code)
        summary = finding_summary(data)
        (directory / "summary.json").write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")
        print("Affected packages:", summary["affected_packages"], "by severity:", summary["by_severity"])
        print(f"Scanned {len(components)} dependency coordinates: {findings} vulnerability findings")
        return code
    except (KeyError, OSError, TypeError, ValueError, subprocess.TimeoutExpired) as error:
        print(f"Dependency scan incomplete: {error}", file=sys.stderr)
        return 2
    finally:
        (directory / "trivy").unlink(missing_ok=True)
        print(f"Local scan evidence: {directory.relative_to(ROOT)}")


if __name__ == "__main__":
    sys.exit(main())
