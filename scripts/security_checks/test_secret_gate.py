"""Explicit real-binary controls; never auto-download or silently skip a scanner."""
import contextlib
import io
import json
import stat
import os
from pathlib import Path
import random
import string
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import gitleaks_tool
import scan_git_secrets as scan_secrets


def synthetic_token():
    # Deterministic runtime-only test credential format; no credential literal is
    # committed. Never use these synthetic values for a live service.
    generator = random.Random(424242)
    return 'gh' + 'p_' + ''.join(generator.choice(string.ascii_letters + string.digits) for _ in range(36))


class SecretGateTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.binary = gitleaks_tool.verified_binary()  # Missing/tampered tool is an error.

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix='ce-secret-control-')
        self.addCleanup(self.directory.cleanup)
        self.repo = Path(self.directory.name) / 'repo'
        self.repo.mkdir()
        self.git('init', '-q')
        (self.repo / 'client.py').write_text('value = "ordinary source"\n')
        self.commit('initial source')
        self.token = synthetic_token()

    def git(self, *arguments):
        result = subprocess.run(['git', '-C', str(self.repo), '-c', 'user.name=Security Test', '-c', 'user.email=security-test@local.invalid', *arguments], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        self.assertEqual(result.returncode, 0, 'Control fixture git operation failed')
        return result.stdout

    def commit(self, message):
        self.git('add', '--all')
        self.git('commit', '-qm', message)

    def write_secret(self, name='client.py', suffix=''):
        (self.repo / name).write_text('token = "' + self.token + '"' + suffix + '\n')

    def run_gate(self):
        stdout, stderr = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
            code = scan_secrets.main(['--repo', str(self.repo)])
        self.assertNotIn(self.token, stdout.getvalue() + stderr.getvalue())
        self.assertNotIn('"Secret"', stdout.getvalue())
        self.assertNotIn('"Match"', stdout.getvalue())
        return code, stdout.getvalue(), stderr.getvalue()

    def test_clean_history_and_source_candidates_pass(self):
        (self.repo / 'new-client.py').write_text('value = "safe new source"\n')
        self.assertEqual(self.run_gate()[0], 0)

    def test_new_untracked_source_secret_fails_and_is_scrubbed(self):
        self.write_secret('new-client.py')
        code, output, _ = self.run_gate()
        self.assertEqual(code, 1)
        self.assertIn(scan_secrets.opaque_id('github-pat'), output)
        self.assertIn(scan_secrets.opaque_id('new-client.py'), output)
        self.assertNotIn('new-client.py', output)
        self.assertIn('"scope": "candidates"', output)

    def test_credential_filename_is_opaque_and_privately_recoverable(self):
        name = 'client_' + self.token + '.py'
        self.write_secret(name)
        self.commit('credential filename control')
        code, output, _ = self.run_gate()
        self.assertEqual(code, 1)
        findings = [json.loads(line) for line in output.splitlines() if line.startswith('{')]
        history = next(finding for finding in findings if finding['scope'] == 'history')
        self.assertEqual(history['file_id'], scan_secrets.opaque_id(name))
        self.assertTrue(history['commit_id'])
        private = Path(self.directory.name) / 'private-location.json'
        stdout, stderr = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
            code = scan_secrets.main(['--repo', str(self.repo), '--locate-file', history['file_id'], '--commit-id', history['commit_id'], '--location-output', str(private)])
        self.assertEqual(code, 0)
        self.assertNotIn(self.token, stdout.getvalue() + stderr.getvalue())
        self.assertEqual(json.loads(private.read_text())[0]['file'], name)
        self.assertEqual(stat.S_IMODE(private.stat().st_mode), 0o600)
        # Raw metadata is recoverable after the original file is deleted too.
        (self.repo / name).unlink()
        self.commit('delete credential filename control')
        recovered = scan_secrets.locate_file(self.repo.resolve(), history['file_id'], history['commit_id'])
        self.assertEqual(recovered[0]['file'], name)

    def test_all_scanner_string_metadata_is_opaque(self):
        finding = scan_secrets.safe_finding('history', {'RuleID': self.token, 'Commit': self.token, 'StartLine': 7}, self.token)
        output = json.dumps(finding)
        self.assertNotIn(self.token, output)
        self.assertEqual(finding['file_id'], scan_secrets.opaque_id(self.token))
        self.assertEqual(finding['rule_id'], scan_secrets.opaque_id(self.token))
        self.assertEqual(finding['commit_id'], scan_secrets.opaque_id(self.token))
        self.assertEqual(finding['line'], 7)

    def test_unstaged_tracked_source_secret_fails(self):
        self.write_secret()
        self.assertEqual(self.run_gate()[0], 1)

    def test_staged_secret_hidden_by_clean_working_copy_still_fails(self):
        self.write_secret()
        self.git('add', 'client.py')
        (self.repo / 'client.py').write_text('value = "clean working copy"\n')
        code, output, _ = self.run_gate()
        self.assertEqual(code, 1)
        self.assertIn('"scope": "index"', output)

    def test_deleted_historical_secret_still_fails(self):
        self.write_secret()
        self.commit('synthetic secret control')
        (self.repo / 'client.py').write_text('value = "secret removed"\n')
        self.commit('remove synthetic secret')
        code, output, _ = self.run_gate()
        self.assertEqual(code, 1)
        self.assertIn('"scope": "history"', output)

    def test_repository_config_and_inline_comments_cannot_allow_secret(self):
        self.write_secret(suffix=' # gitleaks:allow')
        (self.repo / '.gitleaks.toml').write_text('[extend]\nuseDefault = true\n[allowlist]\nregexes = [".*"]\n')
        with mock.patch.dict(os.environ, {'GITLEAKS_CONFIG_TOML': '[allowlist]\nregexes = [".*"]\n'}):
            self.assertEqual(self.run_gate()[0], 1)

    def test_ignored_local_caches_are_excluded(self):
        (self.repo / '.gitignore').write_text('.cache/\n')
        (self.repo / '.cache').mkdir()
        self.write_secret('.cache/private-local-input.txt')
        self.assertEqual(self.run_gate()[0], 0)

    def test_shallow_repository_fails_distinctly(self):
        clone = Path(self.directory.name) / 'shallow'
        result = subprocess.run(['git', 'clone', '-q', '--depth=1', self.repo.as_uri(), str(clone)], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        self.assertEqual(result.returncode, 0)
        self.repo = clone
        code, _, stderr = self.run_gate()
        self.assertEqual(code, 2)
        self.assertIn('shallow checkout', stderr)

    def test_scanner_error_is_not_clean_and_raw_output_is_suppressed(self):
        fake = Path(self.directory.name) / 'broken-scanner'
        fake.write_text('#!/usr/bin/env python3\nimport sys\nprint(' + repr(self.token) + ')\nprint(' + repr(self.token) + ',file=sys.stderr)\nsys.exit(37)\n')
        fake.chmod(0o755)
        with mock.patch.object(scan_secrets, 'verified_binary', return_value=fake):
            code, _, _ = self.run_gate()
        self.assertEqual(code, 2)

    def test_unexpected_scanner_report_is_an_error(self):
        fake = Path(self.directory.name) / 'missing-report-scanner'
        fake.write_text('#!/usr/bin/env python3\n')
        fake.chmod(0o755)
        with mock.patch.object(scan_secrets, 'verified_binary', return_value=fake):
            self.assertEqual(self.run_gate()[0], 2)

    def test_bad_archive_checksum_cannot_install(self):
        archive = Path(self.directory.name) / 'corrupt.tar.gz'
        archive.write_bytes(b'not a release archive')
        with self.assertRaisesRegex(RuntimeError, 'checksum mismatch'):
            gitleaks_tool.install(archive)

    def test_bad_cached_binary_cannot_execute(self):
        root = Path(self.directory.name) / 'tool-root'
        binary = root / '.cache/gitleaks' / gitleaks_tool.RELEASE['version'] / gitleaks_tool.platform_key() / 'gitleaks'
        binary.parent.mkdir(parents=True)
        binary.write_bytes(b'not the verified executable')
        with mock.patch.object(gitleaks_tool, 'ROOT', root):
            with self.assertRaisesRegex(RuntimeError, 'integrity check failed'):
                gitleaks_tool.verified_binary()


if __name__ == '__main__':
    unittest.main()
