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
