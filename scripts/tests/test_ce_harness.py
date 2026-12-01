import copy
import importlib.util
import json
import os
from pathlib import Path
import tempfile
import subprocess
import unittest

SCRIPT = Path(__file__).resolve().parents[1] / 'ce_harness.py'
spec = importlib.util.spec_from_file_location('ce_harness', SCRIPT)
harness = importlib.util.module_from_spec(spec)
spec.loader.exec_module(harness)


class LedgerTests(unittest.TestCase):
    def setUp(self):
        self.data = json.loads(harness.LEDGER.read_text())
        # Tests stay deterministic after real tasks acquire progress/evidence.
        for task in self.data['tasks']:
            task.update(status='pending', owner=None, worktree=None, blocker=None, evidence=None)
        self.data['integration_branch'] = None

    def test_agreed_task_graph(self):
        self.assertEqual([], harness.validate(self.data, harness.ROOT))

    def test_missing_or_duplicate_task_rejected(self):
        self.data['tasks'][-1] = copy.deepcopy(self.data['tasks'][0])
        self.assertTrue(harness.validate(self.data))

    def test_cycles_rejected(self):
        self.data['tasks'][0]['depends_on'] = ['P0-03']
        self.assertTrue(any('cycle' in e for e in harness.validate(self.data)))

    def test_incomplete_dependency_blocks_completion(self):
        self.data['tasks'][1]['status'] = 'verified'
        self.assertTrue(any('integrated dependencies' in e for e in harness.validate(self.data)))

    def test_claim_without_evidence_rejected(self):
        self.data['tasks'][0]['status'] = 'verified'
        self.assertTrue(harness.validate(self.data))

    def candidate(self):
        task = self.data['tasks'][0]
        task.update(status='verified', owner='implementer')
        sha = 'a' * 40
        task['evidence'] = {
            'implementation_commit': sha, 'verified_commit': sha,
            'checks': [{'id': 'db', 'command': 'mvn test', 'cwd': '.', 'summary': 'three migration paths',
                        'result': 'pass', 'exit_code': 0, 'kind': 'test', 'executed': 3}],
            'acceptance_results': {a['id']: {'checks': ['db'], 'summary': a['criterion']} for a in task['acceptance']},
            'review': {'kind': 'independent', 'reviewer': 'review-agent', 'result': 'pass',
                       'revision': sha, 'summary': 'Reviewed candidate and migration evidence'},
        }
        return task

    def test_complete_structural_evidence_accepted_without_git_attestation(self):
        self.candidate()
        self.assertEqual([], harness.validate(self.data))

    def test_zero_tests_and_failed_check_rejected(self):
        task = self.candidate()
        task['evidence']['checks'][0].update(executed=0, result='fail', exit_code=1)
        errors = harness.validate(self.data)
        self.assertTrue(any('nonzero' in e for e in errors))
        self.assertTrue(any('actual pass' in e for e in errors))

    def test_self_review_not_independent(self):
        task = self.candidate()
        task['evidence']['review']['reviewer'] = 'implementer'
        self.assertTrue(any('independent' in e for e in harness.validate(self.data)))

    def test_stale_review_and_missing_acceptance_rejected(self):
        task = self.candidate()
        task['evidence']['review']['revision'] = 'b' * 40
        task['evidence']['acceptance_results'].pop(task['acceptance'][0]['id'])
        errors = harness.validate(self.data)
        self.assertTrue(any('review must pass' in e for e in errors))
        self.assertTrue(any('all criteria' in e for e in errors))

    def test_integration_requires_target_and_checks(self):
        task = self.candidate()
        task['status'] = 'integrated'
        errors = harness.validate(self.data)
        self.assertTrue(any('integration requires' in e for e in errors))
        self.assertTrue(any('integration checks' in e for e in errors))

    def test_real_git_rejects_fabricated_commit(self):
        self.candidate()
        self.assertTrue(any('commit not found' in e for e in harness.validate(self.data, harness.ROOT)))

    def test_verified_revision_must_include_implementation(self):
        task = self.candidate()
        _, head = harness.run(['git', 'rev-parse', 'HEAD'])
        baseline = self.data['baseline']
        task['evidence'].update(implementation_commit=head, verified_commit=baseline)
        task['evidence']['review']['revision'] = baseline
        errors = harness.validate(self.data, harness.ROOT)
        self.assertTrue(any('verified revision must contain implementation' in e for e in errors))

    def test_older_integration_cannot_close_new_implementation(self):
        task = self.candidate()
        _, head = harness.run(['git', 'rev-parse', 'HEAD'])
        baseline = self.data['baseline']
        task['status'] = 'integrated'
        self.data['integration_branch'] = 'codex/ce-autonomy-harness'
        task['evidence'].update(implementation_commit=head, verified_commit=head, integration_commit=baseline)
        task['evidence']['review']['revision'] = head
        task['evidence']['integration_checks'] = [{
            'result': 'pass', 'exit_code': 0, 'revision': baseline,
            'command': 'fixture integration check', 'summary': 'fixture',
        }]
        errors = harness.validate(self.data, harness.ROOT)
        self.assertTrue(any('integration revision must contain verified' in e for e in errors))

    def test_ancestry_accepts_same_candidate_revision(self):
        task = self.candidate()
        _, head = harness.run(['git', 'rev-parse', 'HEAD'])
        task['evidence'].update(implementation_commit=head, verified_commit=head)
        task['evidence']['review']['revision'] = head
        self.assertEqual([], harness.validate(self.data, harness.ROOT))

    def test_blocker_requires_actionable_details(self):
        self.data['tasks'][0]['status'] = 'blocked'
        self.assertTrue(any('next_action' in e for e in harness.validate(self.data)))


class ArtifactTests(unittest.TestCase):
    def test_make_default_preserved(self):
        result = subprocess.run(['make', '-n'], cwd=harness.ROOT, capture_output=True, text=True)
        self.assertEqual(0, result.returncode)
        self.assertIn('./mvnw clean package -DskipTests', result.stdout)
        self.assertNotIn('ce_harness.py', result.stdout)

    def test_make_honors_explicit_java_home(self):
        env = dict(os.environ, JAVA_HOME='/test/selected-jdk')
        with tempfile.TemporaryDirectory() as tmp:
            makefile = Path(tmp) / 'Makefile'
            makefile.write_text(f'include {harness.ROOT / "Makefile"}\nprint-jdk:\n\t@echo $(JAVA_HOME)\n')
            result = subprocess.run(['make', '-s', '-f', str(makefile), 'print-jdk'],
                                    cwd=harness.ROOT, env=env, capture_output=True, text=True)
        self.assertEqual(0, result.returncode)
        self.assertEqual('/test/selected-jdk', result.stdout.strip())

    def test_equivalent_flyway_versions_collide(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            d = root / 'services/sample/src/main/resources/db/migration'
            d.mkdir(parents=True)
            for name in ('V1__init.sql', 'V1.0__another.sql', 'V2__safe.sql'):
                (d / name).write_text('-- fixture')
            self.assertEqual(1, len(harness.migration_duplicates(root)))

    def test_canonical_migrations_check_versions_per_owner_and_ignores_legacy_sources(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            resources = root / 'platform/common-persistence/src/main/resources/db'
            commerce = resources / 'ce-application/commerce'
            payment = resources / 'ce-application/payment'
            store = resources / 'ce-migration/store-service'
            legacy = root / 'services/example/src/main/resources/db/migration'
            for directory in (commerce, payment, store, legacy):
                directory.mkdir(parents=True)
                (directory / 'V1__init.sql').write_text('-- fixture')
            (legacy / 'V1.0__legacy_duplicate.sql').write_text('-- fixture')
            self.assertEqual([], harness.migration_duplicates(root, canonical=True))

            (commerce / 'V1_0__duplicate.sql').write_text('-- fixture')
            issues = harness.migration_duplicates(root, canonical=True)
            self.assertEqual(1, len(issues))
            self.assertIn('ce-application/commerce V1', issues[0])

    def test_canonical_nested_migrations_share_the_owner_version_namespace(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            resources = root / 'platform/common-persistence/src/main/resources/db'
            owner = resources / 'ce-application/commerce'
            nested = owner / 'nested'
            baseline = resources / 'ce-migration/store-service'
            nested.mkdir(parents=True)
            baseline.mkdir(parents=True)
            (nested / 'V1__nested.sql').write_text('-- fixture')
            (baseline / 'V1__baseline.sql').write_text('-- fixture')
            self.assertEqual([], harness.migration_duplicates(root, canonical=True))
            (owner / 'V1.0__duplicate.sql').write_text('-- fixture')
            issues = harness.migration_duplicates(root, canonical=True)
            self.assertEqual(1, len(issues))
            self.assertIn('nested/V1__nested.sql', issues[0])

    def test_canonical_migration_gate_rejects_missing_inputs(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual(2, len(harness.migration_duplicates(Path(tmp), canonical=True)))

    def check_xml(self, xml, suite='OrderTest'):
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / 'TEST-sample.xml').write_text(xml)
            return harness.junit_check(tmp, suite)

    def test_passing_selected_suite(self):
        errors, count = self.check_xml('<testsuite><testcase classname="a.OrderTest" name="create"/></testsuite>')
        self.assertEqual(([], 1), (errors, count))

    def test_missing_and_skipped_suites_fail(self):
        self.assertTrue(self.check_xml('<testsuite/>')[0])
        self.assertTrue(self.check_xml('<testsuite><testcase classname="OrderTest"><skipped/></testcase></testsuite>')[0])

    def test_other_suite_failure_not_hidden(self):
        errors, count = self.check_xml('<testsuite><testcase classname="OrderTest"/><testcase classname="PaymentTest"><failure/></testcase></testsuite>')
        self.assertEqual(1, count)
        self.assertTrue(errors)

    def test_invalid_xml_rejected(self):
        self.assertTrue(self.check_xml('<broken')[0])

    def test_aggregate_failure_not_hidden(self):
        self.assertTrue(self.check_xml('<testsuite failures="1"><testcase classname="OrderTest"/></testsuite>')[0])


if __name__ == '__main__':
    unittest.main()
