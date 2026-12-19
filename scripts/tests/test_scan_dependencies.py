import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import scan_dependencies as scan


class DependencyInventoryTests(unittest.TestCase):
    def test_reactor_artifact_is_skipped_but_its_external_children_are_kept(self):
        external = dict(groupId="vendor", artifactId="wire", version="2.0", scope="runtime")
        library = dict(groupId="app", artifactId="shared", version="1.0", scope="compile",
                       children=[external])
        application = dict(groupId="app", artifactId="api", version="1.0", children=[library])
        self.assertEqual(["pkg:maven/vendor/wire@2.0"],
                         [entry["purl"] for entry in scan.maven_components([application, library])])

    def test_runtime_resolution_rejects_test_dependencies_instead_of_silently_omitting_them(self):
        dependency = dict(groupId="vendor", artifactId="tool", version="1.0", scope="test")
        with self.assertRaisesRegex(ValueError, "non-runtime"):
            scan.maven_components([dict(groupId="app", artifactId="api", version="1", children=[dependency])])


class ScanEvidenceTests(unittest.TestCase):
    def setUp(self):
        self.components = [{"purl": "pkg:maven/vendor/wire@2.0"}, {"purl": "pkg:npm/%40scope/pkg@1.2.3"}]
        self.results = {"Results": [
            {"Packages": [
                {"Identifier": {"PURL": "pkg:maven/vendor/wire@2.0?type=jar"}},
                {"Identifier": {"PURL": "pkg:npm/%40scope/pkg@1.2.3"}},
            ], "Vulnerabilities": []},
        ]}

    def test_empty_or_partial_package_report_cannot_pass(self):
        self.results["Results"][0]["Packages"].pop()
        with self.assertRaisesRegex(ValueError, "1 missing"):
            scan.report_counts(self.results, self.components, 0)

    def test_exit_code_must_match_the_complete_report(self):
        self.assertEqual(0, scan.report_counts(self.results, self.components, 0))
        self.results["Results"][0]["Vulnerabilities"].append({"VulnerabilityID": "fixture"})
        self.assertEqual(1, scan.report_counts(self.results, self.components, scan.FINDINGS_EXIT))
        with self.assertRaisesRegex(ValueError, "disagree"):
            scan.report_counts(self.results, self.components, 0)

    def test_grouping_keeps_versions_separate_and_omits_descriptions(self):
        self.results["Results"][0]["Vulnerabilities"] = [
            dict(PkgName="lib", InstalledVersion=v, Severity=s, Description="excluded")
            for v, s in [("1", "HIGH"), ("1", "LOW"), ("2", "HIGH")]
        ]
        summary = scan.finding_summary(self.results)
        self.assertEqual(2, summary["affected_packages"])
        self.assertEqual({"HIGH": 2, "LOW": 1}, summary["by_severity"])
        self.assertEqual({"HIGH": 1, "LOW": 1}, summary["packages"][0]["by_severity"])
        self.assertNotIn("excluded", json.dumps(summary))

    def test_stale_database_cannot_be_used_for_acceptance(self):
        with tempfile.TemporaryDirectory() as root:
            cache = Path(root)
            db = cache / "db"
            db.mkdir()
            (db / "metadata.json").write_text(json.dumps({
                "UpdatedAt": "2020-01-01T00:00:00Z", "NextUpdate": "2020-01-02T00:00:00.123456789Z",
            }))
            (db / "trivy.db").write_bytes(b"fixture")
            with self.assertRaisesRegex(ValueError, "stale"):
                scan.database_metadata(cache)


if __name__ == "__main__":
    unittest.main()
