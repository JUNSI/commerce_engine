#!/usr/bin/env python3
"""Read-only CE preflight/evidence checks. No scheduling, downloads or state writes."""
import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
LEDGER = ROOT / 'docs/development/tasks.json'
STATES = {'pending', 'in_progress', 'blocked', 'verified', 'integrated', 'awaiting_acceptance'}
COMPLETE = {'verified', 'integrated', 'awaiting_acceptance'}


def run(args, cwd=ROOT, timeout=15):
    try:
        p = subprocess.run(args, cwd=cwd, capture_output=True, text=True, timeout=timeout)
        return p.returncode, (p.stdout + p.stderr).strip()
    except (OSError, subprocess.TimeoutExpired) as exc:
        return 2, str(exc)


def validate(data, root=None):
    """Structural checks do not attest to the truth of test/review claims."""
    errors = []
    tasks = data.get('tasks', [])
    ids = [t.get('id') for t in tasks]
    if data.get('schema_version') != 1:
        errors.append('unsupported schema_version')
    expected = {f'P0-{i:02}' for i in range(1, 33)}
    if set(ids) != expected or len(ids) != 32:
        errors.append('expected exactly P0-01..P0-32, each once')
    by_id = {t.get('id'): t for t in tasks}
    for t in tasks:
        name = t.get('id', '?')
        def fail(message):
            errors.append(f'{name}: {message}')
        if t.get('status') not in STATES or t.get('priority') != 'P0':
            fail('invalid status or priority')
        if t.get('risk') not in {'low', 'normal', 'high'}:
            fail('invalid risk')
        if t.get('wave') not in range(1, 7):
            fail('invalid wave')
        for field in ('title', 'scope', 'requirements', 'ce_modules', 'files', 'acceptance'):
            if not t.get(field):
                fail(f'missing {field}')
        deps = t.get('depends_on', [])
        if len(deps) != len(set(deps)):
            fail('duplicate dependency')
        if any(d not in by_id or d == name for d in deps):
            fail('unknown/self dependency')
        if root:
            for path in t.get('files', []):
                resolved = (root / path).resolve()
                if not resolved.is_relative_to(root.resolve()) or not resolved.exists():
                    fail(f'missing/unsafe existing file entrypoint: {path}')
        acs = [a.get('id') for a in t.get('acceptance', [])]
        if len(acs) != len(set(acs)) or any(not a for a in acs):
            fail('invalid acceptance IDs')
        if t.get('status') == 'blocked':
            blocker = t.get('blocker') or {}
            if not all(blocker.get(k) for k in ('reason', 'impact', 'next_action', 'owner')):
                fail('blocked requires reason/impact/next_action/owner')
        if t.get('status') == 'in_progress' and not all(t.get(k) for k in ('owner', 'worktree')):
            fail('in_progress requires owner and worktree')
        if t.get('status') not in COMPLETE:
            continue
        if any(by_id.get(d, {}).get('status') != 'integrated' for d in deps):
            fail('completion requires integrated dependencies')
        ev = t.get('evidence') or {}
        if not t.get('owner'):
            fail('completion requires implementer identity')
        for key in ('implementation_commit', 'verified_commit'):
            sha = ev.get(key, '')
            if not re.fullmatch(r'[0-9a-f]{40}', sha):
                fail(f'{key} requires full SHA')
            elif root and run(['git', 'cat-file', '-e', sha + '^{commit}'], root)[0]:
                fail(f'{key} commit not found')
        if root and all(re.fullmatch(r'[0-9a-f]{40}', ev.get(k, '')) for k in ('implementation_commit', 'verified_commit')):
            if run(['git', 'merge-base', '--is-ancestor', ev['implementation_commit'], ev['verified_commit']], root)[0]:
                fail('verified revision must contain implementation commit')
        checks = ev.get('checks', [])
        check_ids = [c.get('id') for c in checks]
        if not checks or len(check_ids) != len(set(check_ids)) or any(not x for x in check_ids):
            fail('missing or duplicate check IDs')
        for c in checks:
            if not all(c.get(k) for k in ('command', 'cwd', 'summary')) or c.get('result') != 'pass' or c.get('exit_code') != 0:
                fail('every required check must have command/cwd/summary and actual pass')
        if not any(c.get('kind') == 'test' and isinstance(c.get('executed'), int) and c['executed'] > 0 for c in checks):
            fail('completion requires nonzero executed tests')
        results = ev.get('acceptance_results', {})
        if set(results) != set(acs):
            fail('acceptance evidence must cover exactly all criteria')
        for result in results.values():
            if not result.get('summary') or not result.get('checks') or not set(result['checks']).issubset(check_ids):
                fail('acceptance evidence must reference successful check IDs')
        review = ev.get('review') or {}
        if not review.get('reviewer') or not review.get('summary') or review.get('result') != 'pass' or review.get('revision') != ev.get('verified_commit'):
            fail('review must pass on verified revision with reviewer/summary')
        if t.get('risk') == 'high' and (review.get('kind') != 'independent' or review.get('reviewer') == t.get('owner')):
            fail('high risk requires independent reviewer, not implementer')
        if t.get('status') in {'integrated', 'awaiting_acceptance'}:
            sha = ev.get('integration_commit', '')
            branch = data.get('integration_branch') or ''
            if not branch.startswith('codex/') or branch.endswith(('/main', '/master')):
                fail('integration requires a goal-authorized codex branch recorded in ledger')
            if not re.fullmatch(r'[0-9a-f]{40}', sha):
                fail('integration requires full SHA')
            elif root:
                verified = ev.get('verified_commit', '')
                if not re.fullmatch(r'[0-9a-f]{40}', verified) or run(['git', 'merge-base', '--is-ancestor', verified, sha], root)[0]:
                    fail('integration revision must contain verified commit')
                refs = (f'refs/heads/{branch}', f'refs/remotes/origin/{branch}')
                if not any(run(['git', 'merge-base', '--is-ancestor', sha, ref], root)[0] == 0 for ref in refs):
                    fail('integration commit not reachable from integration branch')
            ic = ev.get('integration_checks') or []
            if not ic or any(c.get('result') != 'pass' or c.get('exit_code') != 0 or c.get('revision') != sha or not c.get('command') or not c.get('summary') for c in ic):
                fail('integration checks must pass on integration revision')
    visited, visiting = set(), set()
    def visit(name):
        if name in visiting:
            errors.append(f'dependency cycle at {name}')
            return
        if name in visited or name not in by_id:
            return
        visiting.add(name)
        for dep in by_id[name].get('depends_on', []):
            visit(dep)
        visiting.remove(name)
        visited.add(name)
    for name in by_id:
        visit(name)
    return errors


def migration_duplicates(root, canonical=False):
    issues = []
    if canonical:
        resources = root / 'platform/common-persistence/src/main/resources/db'
        directories = []
        for chain in ('ce-application', 'ce-migration'):
            owners = [path for path in (resources / chain).glob('*') if path.is_dir()]
            if not owners:
                issues.append(f'{chain}: no canonical migration directories')
            directories.extend(owners)
    else:
        directories = (root / 'services').glob('*/src/main/resources/db/migration')

    for directory in sorted(directories):
        versions = {}
        migration_files = sorted(directory.rglob('V*__*.sql') if canonical else directory.glob('V*__*.sql'))
        if canonical and not migration_files:
            issues.append(f'{directory.relative_to(root)}: no versioned SQL migrations')
        for path in migration_files:
            raw = path.name.split('__', 1)[0][1:]
            if not re.fullmatch(r'\d+(?:[._]\d+)*', raw):
                issues.append(f'{path.relative_to(root)}: unrecognized version')
                continue
            parts = [int(p) for p in re.split('[._]', raw)]
            while len(parts) > 1 and parts[-1] == 0:
                parts.pop()
            versions.setdefault(tuple(parts), []).append(str(path.relative_to(directory)))
        for version, files in versions.items():
            if len(files) > 1:
                issues.append(f'{directory.relative_to(root)} V{".".join(map(str, version))}: {", ".join(files)}')
    return issues


def junit_check(directory, suite):
    errors, cases = [], []
    files = list(Path(directory).rglob('*.xml'))
    if not files:
        return ['no XML reports'], 0
    for path in files:
        try:
            tree = ET.parse(path)
        except (ET.ParseError, OSError) as exc:
            errors.append(f'invalid XML {path}: {exc}')
            continue
        for node in tree.getroot().iter():
            if node.tag in {'testsuite', 'testsuites'}:
                try:
                    if int(node.get('failures', '0')) or int(node.get('errors', '0')):
                        errors.append(f'suite reports failures/errors: {path}')
                except ValueError:
                    errors.append(f'invalid suite counts: {path}')
        cases.extend(tree.getroot().iter('testcase'))
    selected = [c for c in cases if suite in c.get('classname', '')]
    if not selected:
        errors.append(f'expected suite not discovered: {suite}')
    executed = sum(c.find('skipped') is None for c in selected)
    if not executed:
        errors.append('zero executed tests in expected suite')
    if any(c.find('failure') is not None or c.find('error') is not None for c in cases):
        errors.append('test failures/errors in report directory')
    return errors, executed


def doctor():
    java = str(Path(os.environ['JAVA_HOME']) / 'bin/java') if os.environ.get('JAVA_HOME') else 'java'
    rc, output = run([java, '-version'])
    match = re.search(r'version "(\d+)', output)
    checks = [('JDK17', rc == 0 and bool(match) and match[1] == '17', 'Install/select existing-stack JDK17; do not trust /usr/bin/java stub')]
    checks.append(('Maven wrapper', (ROOT / 'mvnw').exists(), 'Present does not prove distribution URL/cache is usable'))
    for tool in ('node', 'npm'):
        rc, output = run([tool, '--version'])
        checks.append((tool, rc == 0, output.splitlines()[0] if output else 'missing'))
    docker = shutil.which('docker')
    rc, output = run([docker, 'info', '--format', '{{.ServerVersion}}']) if docker else (2, 'docker executable missing')
    checks.append(('Docker engine', rc == 0, output.splitlines()[0] if output else 'unavailable'))
    checks.append(('Frontend installed', (ROOT / 'admin-console/node_modules/.bin/tsc').exists(), 'Use locked dependencies, not npm install upgrades'))
    for label, ok, detail in checks:
        print(f'{"OK" if ok else "BLOCKED"}: {label}: {detail}')
    print('No downloads/network probes performed. Full runtime readiness also requires dependencies, images and task-specific checks; see CHECKPOINT.md.')
    return 0 if all(ok for _, ok, _ in checks) else 2


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='action', required=True)
    for name in ('validate', 'status', 'doctor'):
        sub.add_parser(name)
    migrations = sub.add_parser('migrations')
    migrations.add_argument('--canonical', action='store_true')
    sub.add_parser('show').add_argument('task')
    j = sub.add_parser('junit')
    j.add_argument('directory')
    j.add_argument('--suite', required=True)
    args = parser.parse_args()
    if args.action == 'doctor':
        return doctor()
    if args.action == 'migrations':
        issues = migration_duplicates(ROOT, canonical=args.canonical)
        scope = 'canonical' if args.canonical else 'service'
        print('\n'.join(issues) if issues else f'No duplicate {scope} migration versions (filename check only).')
        return int(bool(issues))
    if args.action == 'junit':
        errors, count = junit_check(args.directory, args.suite)
        print(f'Executed in expected suite: {count}')
        print('\n'.join(errors) if errors else 'JUnit report check passed; freshness must match the recorded run.')
        return int(bool(errors))
    try:
        data = json.loads(LEDGER.read_text())
        errors = validate(data, ROOT)
    except (OSError, ValueError, TypeError, KeyError, AttributeError) as exc:
        print(f'Invalid ledger: {exc}', file=sys.stderr)
        return 1
    if errors:
        print('\n'.join(errors), file=sys.stderr)
        return 1
    tasks = data['tasks']
    if args.action == 'validate':
        print('Validated 32 task IDs, dependencies, entrypoints and recorded evidence structure.')
    elif args.action == 'show':
        selected = next((t for t in tasks if t['id'] == args.task), None)
        if not selected:
            print('Unknown task', file=sys.stderr)
            return 1
        print(json.dumps(selected, ensure_ascii=False, indent=2))
    else:
        done = {t['id'] for t in tasks if t['status'] == 'integrated'}
        for t in tasks:
            missing = set(t['depends_on']) - done
            eligible = t['status'] == 'pending' and not missing
            suffix = 'dependency-ready; check doctor/decisions before starting' if eligible else 'waiting: ' + ','.join(sorted(missing)) if missing else t['status']
            print(f'{t["id"]} W{t["wave"]} {t["status"]}: {suffix}')
    return 0


if __name__ == '__main__':
    sys.exit(main())
