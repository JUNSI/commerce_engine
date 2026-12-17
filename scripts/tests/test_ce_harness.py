import subprocess
from argparse import Namespace
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from scripts import ce_harness as harness


class HarnessTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        override = patch.object(harness, "ROOT", self.root)
        override.start()
        self.addCleanup(override.stop)
        self.db = self.root / "platform/common-persistence/src/main/resources/db/ce-application"

    def write(self, path, value="SELECT 1;"):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(value, encoding="utf-8")

    def test_missing_chain(self):
        self.assertEqual(harness.cmd_migrations(None), 1)
        self.write(self.db / "commerce/V1__init.sql")
        self.assertEqual(harness.cmd_migrations(None), 1)

    def test_missing_directory_and_manifest_entry_cannot_cancel_each_other(self):
        manifest = self.root / ("platform/common-persistence/src/main/java/com/deepcommerce/"
                                "common/persistence/flyway/CanonicalMigrationManifest.java")
        for missing in ("management", "integration", "payment", "commerce"):
            with self.subTest(missing=missing), tempfile.TemporaryDirectory() as tmp:
                root = Path(tmp)
                owners = {"commerce", "payment", "management", "integration"} - {missing}
                for owner in owners:
                    self.write(root / self.db.relative_to(self.root) / owner / "V1__init.sql")
                self.write(root / manifest.relative_to(self.root),
                           ", ".join(f'"{name}", List.of("V1__init.sql")' for name in sorted(owners)))
                with patch.object(harness, "ROOT", root):
                    self.assertEqual(harness.cmd_migrations(None), 1)
                    self.assertEqual(harness.cmd_migrations(Namespace(canonical=True)), 1)

    def test_unexpected_application_is_rejected(self):
        for owner in ("commerce", "payment", "management", "integration"):
            self.write(self.db / owner / "V1__init.sql")
        self.write(self.db / "unexpected/V1__init.sql")
        self.assertEqual(harness.cmd_migrations(None), 1)

    def test_numeric_order_and_owner_isolation(self):
        for app in ("commerce", "payment", "management", "integration"):
            for version in (1, 2, 10):
                self.write(self.db / app / f"V{version}__init.sql")
        self.assertEqual(harness.cmd_migrations(None), 0)
        self.write(self.db / "commerce/nested/V02_0__other.sql")
        self.assertEqual(harness.cmd_migrations(None), 1)

    def test_invalid_name(self):
        for app in ("commerce", "payment", "management", "integration"):
            self.write(self.db / app / "V1__init.sql")
        self.write(self.db / "payment/V2.sql")
        self.assertEqual(harness.cmd_migrations(None), 1)

    def test_reactor(self):
        project = '<project xmlns="http://maven.apache.org/POM/4.0.0">{}</project>'
        parent = "<parent><relativePath>../../pom.xml</relativePath></parent>"
        modules = ["platform/contracts-java"]
        for app in ("commerce", "payment", "management", "integration"):
            modules.append(f"apps/{app}-runtime")
        for module in modules:
            self.write(self.root / module / "pom.xml", project.format(parent))
        root = self.root / "pom.xml"
        for start in (1, 0):
            entries = "".join(f"<module>{m}</module>" for m in modules[start:])
            self.write(root, project.format(f"<modules>{entries}</modules>"))
            self.assertEqual(harness.cmd_validate(None), start)
        commerce = self.root / "apps/commerce-runtime/pom.xml"
        self.write(commerce, project.format("<parent/>"))
        self.assertEqual(harness.cmd_validate(None), 1)
        for artifact in ("payment-service", "management-runtime"):
            dep = ("<dependencies><dependency><groupId>com.deepcommerce</groupId>"
                   f"<artifactId>{artifact}</artifactId></dependency></dependencies>")
            self.write(commerce, project.format(parent + dep))
            self.assertEqual(harness.cmd_validate(None), 1)

    @patch.object(subprocess, "run")
    def test_doctor_rejects_wrapper_failure(self, run):
        run.side_effect = [subprocess.CompletedProcess([], 0, "", 'openjdk version "17.0.1"'),
                           subprocess.CompletedProcess([], 1, "", "failed")]
        self.assertEqual(harness.cmd_doctor(None), 1)
        self.assertEqual(run.call_count, 2)

    @patch.object(subprocess, "run")
    def test_doctor_checks_both_jdks(self, run):
        for java, maven, expected in ((17, 17, 0), (17, 21, 1), (11, 17, 1)):
            run.side_effect = [
                subprocess.CompletedProcess([], 0, "", f'openjdk version "{java}.0.1"'),
                subprocess.CompletedProcess([], 0, f"Apache Maven 3.10.1\nJava version: {maven}.0.1", ""),
            ]
            self.assertEqual(harness.cmd_doctor(None), expected)

    def test_canonical_chains_include_only_reviewed_scripts_in_order(self):
        options = Namespace(canonical=True)
        base = self.root / "platform/common-persistence"
        manifest = base / "src/main/java/com/deepcommerce/common/persistence/flyway/CanonicalMigrationManifest.java"
        excluded = ["V28__inbox_enhancements.sql", "V29__outbox_enhancements.sql"]
        for owner in ("commerce", "payment", "management", "integration"):
            self.write(self.db / owner / "V1__init.sql")
        for name in excluded:
            self.write(self.db / "commerce" / name)
        self.write(self.db / "commerce/V10__new.sql")
        skip = "".join(f"<exclude>{name}</exclude>" for name in excluded)
        self.write(base / "pom.xml", '<project xmlns="http://maven.apache.org/POM/4.0.0">'
                   '<build><resources><resource><targetPath>db/ce-mysql/commerce</targetPath>'
                   f'<excludes>{skip}</excludes></resource></resources></build></project>')
        valid = ('"commerce", List.of("V1__init.sql", "V10__new.sql"), "payment", List.of("V1__init.sql"), '
                 '"management", List.of("V1__init.sql"), "integration", List.of("V1__init.sql")')
        self.write(manifest, valid)
        self.assertEqual(harness.cmd_migrations(options), 0)
        for invalid in (valid.replace("payment", "other"), valid.replace("V10", "V11"),
                        valid.replace('"V1__init.sql", "V10__new.sql"', '"V10__new.sql", "V1__init.sql"')):
            self.write(manifest, invalid)
            self.assertEqual(harness.cmd_migrations(options), 1)
        self.write(manifest, valid)
        self.write(self.db / "payment/V2__unreviewed.sql")
        self.assertEqual(harness.cmd_migrations(options), 1)
