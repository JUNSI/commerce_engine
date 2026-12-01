"""Report/tool failure controls. --negative-control separately executes real ZAP."""
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import scan_dast


class DastGateTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.report = self.root / 'zap.json'

    def report_with(self, alerts=None, name='http://ce-dast-target:80'):
        self.report.write_text(json.dumps({'site': [{'@name': name, 'alerts': alerts or []}]}))

    def test_clean_completed_report_is_only_zero_exit(self):
        self.report_with()
        self.assertEqual((0, []), scan_dast.report_result(self.report, 0))

    def test_scanner_warn_and_fail_are_preserved(self):
        self.report_with()
        for code in (1, 2):
            self.assertEqual(code, scan_dast.report_result(self.report, code)[0])

    def test_reported_finding_cannot_be_hidden_by_zero_tool_exit(self):
        self.report_with([{'pluginid': '10021', 'name': 'Missing header'}])
        self.assertEqual(2, scan_dast.report_result(self.report, 0)[0])

    def test_missing_or_unparseable_report_fails(self):
        with self.assertRaises(OSError):
            scan_dast.report_result(self.report, 0)
        self.report.write_text('not JSON')
        with self.assertRaises(ValueError):
            scan_dast.report_result(self.report, 0)

    def test_empty_or_malformed_site_and_alert_inventory_fails(self):
        for report in ([], {}, {'site': []}, {'site': [None]}, {'site': [{'@name': scan_dast.TARGET}]},
                       {'site': [{'@name': scan_dast.TARGET, 'alerts': [None]}]}):
            self.report.write_text(json.dumps(report))
            with self.assertRaises((ValueError, KeyError, TypeError)):
                scan_dast.report_result(self.report, 0)

    def test_scanner_errors_do_not_pass_even_with_clean_report(self):
        self.report_with()
        for code in (3, 125, 127, -9):
            with self.assertRaises(ValueError):
                scan_dast.report_result(self.report, code)

    def test_foreign_targets_and_nonlocal_ports_cannot_pass(self):
        for name in ('https://example.com', 'http://ce-dast-target.evil/', 'http://ce-dast-target:81'):
            self.report_with(name=name)
            with self.assertRaises(ValueError):
                scan_dast.report_result(self.report, 0)

    def test_missing_build_fails_before_any_tool_or_network(self):
        with mock.patch.object(scan_dast.subprocess, 'run') as run:
            summary = scan_dast.scan(self.root, self.root / 'out')
        run.assert_not_called()
        self.assertEqual(3, summary['gate_exit'])

    def test_missing_docker_is_a_reported_error(self):
        (self.root / 'index.html').write_text('local control')
        with mock.patch.object(scan_dast.subprocess, 'run', side_effect=FileNotFoundError('docker missing')):
            summary = scan_dast.scan(self.root, self.root / 'out')
        self.assertEqual(3, summary['gate_exit'])
        self.assertTrue((self.root / 'out/summary.json').is_file())

    def test_target_start_failure_cannot_be_reported_as_clean(self):
        (self.root / 'index.html').write_text('local control')
        def run(command, **kwargs):
            return mock.Mock(returncode=1 if command[1] == 'start' else 0)
        with mock.patch.object(scan_dast.subprocess, 'run', side_effect=run):
            summary = scan_dast.scan(self.root, self.root / 'out')
        self.assertEqual(3, summary['gate_exit'])
        self.assertNotIn('scanner_exit', summary)

    def test_attach_failure_cannot_pass_with_successful_container_exit(self):
        (self.root / 'index.html').write_text('local control')

        def run(command, **kwargs):
            if command[1:3] == ['start', '-a']:
                return mock.Mock(returncode=1)
            if command[1] == 'inspect':
                return mock.Mock(stdout=json.dumps({'Status': 'exited', 'ExitCode': 0, 'OOMKilled': False}))
            return mock.Mock(returncode=0)

        with mock.patch.object(scan_dast.subprocess, 'run', side_effect=run):
            summary = scan_dast.scan(self.root, self.root / 'out')
        self.assertEqual(3, summary['gate_exit'])
        self.assertIn('attachment and container exit', summary['error'])


if __name__ == '__main__':
    unittest.main()
