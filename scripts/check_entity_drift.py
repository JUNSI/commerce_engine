"""Validate each standalone service against its own MySQL schema and Boot application."""
from dataclasses import dataclass
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
TEST = "StandaloneSchemaValidationTest"
PACKAGE = re.compile(r"(?m)^\s*package\s+([\w.]+)\s*;")
ENTITY = re.compile(r"@(?:jakarta\.persistence\.)?Entity\b")
APP = re.compile(r"@SpringBootApplication\b")
GUARD = re.compile(r"\bimplements\s+FlywayMigrationStrategy\b")


@dataclass
class Service:
    module: Path
    package: str
    entities: list[str]
    guards: list[str]
    inherited: tuple[str, ...] = ()

    @property
    def source(self):
        return self.module / "src/test/java" / self.package.replace(".", "/") / (TEST + ".java")

    @property
    def report(self):
        return self.module / "target/surefire-reports" / f"TEST-{self.package}.{TEST}.xml"

    def render(self, template):
        def literals(values):
            return ", ".join(f'"{value}"' for value in values)
        return (template.replace("__PACKAGE__", self.package).replace("__MODULE__", self.module.name)
                .replace("__ENTITIES__", literals(self.entities)).replace("__INHERITED__", literals(self.inherited)).replace("__GUARDS__", literals(self.guards)))


# D-03 domain jars require a named runtime owner. A missing entry point alone
# never establishes that a module is a library.
DOMAIN_LIBRARIES = {"continuity-module": "commerce-runtime"}


def check_library(root, module, apps, entities, guards):
    owner = root / "apps" / DOMAIN_LIBRARIES[module.name] / "pom.xml"
    pom = ET.parse(module / "pom.xml").getroot()
    group = pom.findtext("{*}groupId") or pom.findtext("{*}parent/{*}groupId")
    if (group != "com.deepcommerce" or pom.findtext("{*}artifactId") != module.name
            or pom.findtext("{*}packaging", "jar") != "jar"
            or pom.findtext("{*}properties/{*}jib.skip") != "true"
            or apps or entities or guards or (module / "src/main/resources/db").exists()):
        raise ValueError(f"{module.name}: expected a non-deployable domain jar without standalone persistence")
    dependencies = ET.parse(owner).findall("{*}dependencies/{*}dependency") if owner.is_file() else []
    if not any(dep.findtext("{*}groupId") == group and dep.findtext("{*}artifactId") == module.name
               and dep.findtext("{*}scope", "compile") in {"compile", "runtime"} for dep in dependencies):
        raise ValueError(f"{module.name}: missing runtime dependency in {owner.parent.name}")


def discover(root):
    services = []
    for module in sorted(pom for group in ("services", "adapters")
                         for pom in (root / group).glob("*/pom.xml")):
        module = module.parent
        apps, entities, guards = [], [], []
        for source in sorted((module / "src/main/java").rglob("*.java")):
            text = source.read_text(encoding="utf-8")
            text = re.sub(r"/\*.*?\*/|//[^\n]*", "", text, flags=re.S)
            package = PACKAGE.search(text)
            if not package:
                continue
            name = package[1] + "." + source.stem
            if APP.search(text):
                apps.append(package[1])
            if ENTITY.search(text):
                entities.append(name)
            if GUARD.search(text):
                guards.append(name)
        if module.parent.name == "services" and module.name in DOMAIN_LIBRARIES:
            check_library(root, module, apps, entities, guards)
            continue
        if len(apps) != 1:
            raise ValueError(f"{module.name}: expected one Spring Boot application, found {apps}")
        services.append(Service(module, apps[0], entities, guards))
    adapters = [s for s in services if s.module.parent.name == "adapters"]
    if adapters:
        framework = next((s for s in adapters if s.module.name == "adapter-framework"), None)
        if not framework or not framework.entities or not framework.guards:
            raise ValueError("Missing adapter-framework persistence inventory")
        for adapter in adapters:
            if adapter is not framework:
                adapter.inherited = tuple(framework.entities)
                adapter.guards.extend(framework.guards)
    if not any(s.entities for s in services if s.module.parent.name == "services"):
        raise ValueError("No standalone entity inventory found")
    return services


def evidence(service, started=0):
    if not service.report.is_file() or service.report.stat().st_mtime_ns < started:
        return None
    suite = ET.parse(service.report).getroot()
    if any(suite.get(attr) != "0" for attr in ("skipped", "errors", "failures")) or suite.get("tests") != "1":
        return None
    prefix = f"CE_SCHEMA_VALIDATED {service.module.name} {len(service.entities)} "
    for node in suite.iter("system-out"):
        for line in (node.text or "").splitlines():
            if line.startswith(prefix):
                return line
    return None


def main():
    services = discover(ROOT)
    expected = sum(len(service.entities) for service in services)
    print(f"Discovered {expected} entity files in {sum(bool(s.entities) for s in services)} services. "
          f"Checking {len(services)} applications including shared mappings.", flush=True)
    template = Path(__file__).with_name(TEST + ".java.in").read_text(encoding="utf-8")
    generated = {}
    try:
        for service in services:
            print(f"{service.module.name}: {len(service.entities)} local entities, guards={service.guards}", flush=True)
            source = service.source
            source.parent.mkdir(parents=True, exist_ok=True)
            contents = service.render(template)
            with source.open("x", encoding="utf-8") as output:
                generated[source] = contents
                output.write(contents)
        api = subprocess.check_output(["docker", "version", "--format", "{{.Server.MinAPIVersion}}"], text=True).strip()
        if not api:
            raise RuntimeError("Docker API version unavailable")
        started = time.time_ns()
        result = subprocess.run([
            "./mvnw", "-B", "-ntp", "-fae", f"-Dapi.version={api}",
            "-pl", ",".join(service.module.relative_to(ROOT).as_posix() for service in services), "-am",
            "clean", "test-compile", "org.apache.maven.plugins:maven-surefire-plugin:3.6.1:test",
            f"-Dtest={TEST}", "-Dsurefire.failIfNoSpecifiedTests=false",
        ], cwd=ROOT)
    finally:
        for source, contents in generated.items():
            if source.read_text(encoding="utf-8") == contents:
                source.unlink()
    validated = 0
    missing = []
    for service in services:
        confirmation = evidence(service, started)
        if confirmation:
            print(confirmation)
            validated += len(service.entities)
        else:
            missing.append(service.module.name)
    print(f"Validated {validated}/{expected} local entity files, "
          f"{len(services) - len(missing)}/{len(services)} applications. Unverified: {missing}")
    return 1 if missing or result.returncode else 0


if __name__ == "__main__":
    sys.exit(main())
