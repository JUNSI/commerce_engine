import tempfile
import unittest
from pathlib import Path

from scripts.check_entity_drift import discover, evidence


class DriftInventoryTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.module = self.root / "services" / "demo"
        self.src = self.module / "src/main/java/demo"
        self.src.mkdir(parents=True)
        (self.module / "pom.xml").touch()
        self.write("DemoApplication", "@SpringBootApplication class DemoApplication {}")
        self.write("ApprovalChain", "@Entity class ApprovalChain extends AuditEntity {}")
        self.write("AuditEntity", "@MappedSuperclass class AuditEntity { @Version long version; }")
        self.write("Payment", '@jakarta.persistence.Entity(name="Debit") class Payment {}')
        self.write("OtherModel", "// @Entity\nclass OtherModel {}")
        self.write("Guard", "class Guard implements FlywayMigrationStrategy {}")

    def write(self, name, body):
        (self.src / f"{name}.java").write_text(f"package demo;\n{body}", encoding="utf-8")

    def test_ordinary_names_and_mapped_superclass(self):
        service, = discover(self.root)
        self.assertEqual(service.entities, ["demo.ApprovalChain", "demo.Payment"])
        self.assertEqual(service.guards, ["demo.Guard"])
        self.assertEqual(service.source.parent.name, "demo")

    def test_missing_application_fails_discovery(self):
        self.write("DemoApplication", "class DemoApplication {}")
        with self.assertRaisesRegex(ValueError, "Spring Boot"):
            discover(self.root)

    def adapter(self, name):
        module = self.root / "adapters" / name
        self.src = module / "src/main/java/demo"
        self.src.mkdir(parents=True)
        (module / "pom.xml").touch()
        self.write("App", "@SpringBootApplication class App {}")

    def test_adapter_requires_real_framework_mappings_and_guard(self):
        self.adapter("vendor")
        self.adapter("adapter-framework")
        self.write("Audit", "@Entity class Audit {}")
        with self.assertRaisesRegex(ValueError, "adapter-framework"):
            discover(self.root)
        self.write("Guard", "class Guard implements FlywayMigrationStrategy {}")
        apps = {s.module.name: s for s in discover(self.root)}
        self.assertEqual(apps["vendor"].entities, [])
        self.assertEqual(apps["vendor"].render("__INHERITED__ __GUARDS__"), '"demo.Audit" "demo.Guard"')
        self.assertFalse(apps["demo"].inherited)
        self.assertFalse(apps["adapter-framework"].inherited)

    def test_adapter_cannot_mask_missing_service_inventory(self):
        (self.module / "pom.xml").unlink()
        self.adapter("adapter-framework")
        self.write("Audit", "@Entity class Audit {}")
        self.write("Guard", "class Guard implements FlywayMigrationStrategy {}")
        with self.assertRaisesRegex(ValueError, "No standalone"):
            discover(self.root)

    def library(self):
        module = self.module.parent / "continuity-module"
        module.mkdir()
        (module / "pom.xml").write_text("""
            <project xmlns="http://maven.apache.org/POM/4.0.0">
              <parent><groupId>com.deepcommerce</groupId></parent>
              <artifactId>continuity-module</artifactId>
              <properties><jib.skip>true</jib.skip></properties>
            </project>""", encoding="utf-8")
        owner = self.root / "apps/commerce-runtime/pom.xml"
        owner.parent.mkdir(parents=True)
        owner.write_text("""
            <project><dependencies><dependency>
              <groupId>com.deepcommerce</groupId><artifactId>continuity-module</artifactId>
            </dependency></dependencies></project>""", encoding="utf-8")
        return module, owner

    def test_owned_library_does_not_hide_shared_mapping_application(self):
        self.library()
        shared = self.module.parent / "shared-service"
        shared_src = shared / "src/main/java"
        shared_src.mkdir(parents=True)
        (shared / "pom.xml").touch()
        app = shared_src / "Shared.java"
        app.write_text("package demo;\n@SpringBootApplication class Shared {}", encoding="utf-8")
        self.assertEqual([s.module.name for s in discover(self.root)], ["demo", "shared-service"])
        app.write_text("package demo;\nclass Shared {}", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "shared-service"):
            discover(self.root)

    def test_library_requires_non_deployable_jar_and_runtime_dependency(self):
        module, owner = self.library()
        pom = module / "pom.xml"
        original = pom.read_text(encoding="utf-8")
        pom.write_text(original.replace("true", "false"), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "domain jar"):
            discover(self.root)
        pom.write_text(original, encoding="utf-8")
        owner.write_text(owner.read_text(encoding="utf-8").replace(
            "</dependency>", "<scope>test</scope></dependency>"), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "missing runtime dependency"):
            discover(self.root)

    def test_library_cannot_hide_application_or_persistence(self):
        module, _ = self.library()
        source = module / "src/main/java/Example.java"
        source.parent.mkdir(parents=True)
        for body in ("@Entity class Example {}", "@SpringBootApplication class Example {}",
                     "class Example implements FlywayMigrationStrategy {}"):
            with self.subTest(body=body), self.assertRaisesRegex(ValueError, "domain jar"):
                source.write_text("package sample;\n" + body, encoding="utf-8")
                discover(self.root)
        source.write_text("package sample;\nclass Example {}", encoding="utf-8")
        (module / "src/main/resources/db/migration").mkdir(parents=True)
        with self.assertRaisesRegex(ValueError, "domain jar"):
            discover(self.root)

    def test_missing_skipped_failed_or_unrelated_reports_do_not_count(self):
        service, = discover(self.root)
        self.assertIsNone(evidence(service))
        service.report.parent.mkdir(parents=True)
        marker = "CE_SCHEMA_VALIDATED demo 2 7 V4 [demo.Payment, demo.ApprovalChain]"
        for skip, failures, output in [(1, 0, marker), (0, 1, marker), (0, 0, ""), (0, 0, marker.replace("demo 2", "demo 1")), (0, 0, marker)]:
            service.report.write_text(
                f'<testsuite tests="1" skipped="{skip}" errors="0" failures="{failures}">'
                f'<testcase><system-out>{output}</system-out></testcase></testsuite>', encoding="utf-8")
            self.assertEqual(evidence(service), marker if not skip and not failures and output == marker else None)
        self.assertIsNone(evidence(service, service.report.stat().st_mtime_ns + 1))
