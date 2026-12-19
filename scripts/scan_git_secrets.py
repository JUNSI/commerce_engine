#!/usr/bin/env python3
"""Local-only secret gate: complete Git history, index, and source candidates.

Exit 0 = clean; 1 = findings; 2 = scanner/input/integrity error. Raw scanner logs
and report Match/Secret fields are never forwarded or retained as CI artifacts.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import stat
import subprocess
import sys
import tempfile

from gitleaks_tool import verified_binary


class ScanError(Exception):
    pass


def git(repo, *arguments):
    result = subprocess.run(['git', '-C', str(repo), *arguments], stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=120)
    if result.returncode:
        raise ScanError('Git input check failed')
    return result.stdout


def destination(root, name):
    path = root / os.fsdecode(name)
    if path.is_absolute() and os.path.commonpath([str(root), str(path.resolve())]) != str(root):
        raise ScanError('Unsafe source candidate path')
    path.parent.mkdir(parents=True, exist_ok=True)
    return path


def snapshots(repo, index_root, candidate_root):
    entries = git(repo, 'ls-files', '--stage', '-z').split(b'\0')
    records = []
    for entry in filter(None, entries):
        metadata, name = entry.split(b'\t', 1)
        mode, sha, stage = metadata.split()
        if stage != b'0' or mode not in (b'100644', b'100755', b'120000'):
            raise ScanError('Unmerged index or unsupported tracked entry')
        records.append((sha, name))
    if not records:
        raise ScanError('No indexed source files discovered')
    # Read raw index blobs without checkout filters, external diff, textconv or
    # symlink traversal. This also catches staged values hidden by working edits.
    data = subprocess.run(['git', '-C', str(repo), 'cat-file', '--batch'], input=b''.join(sha + b'\n' for sha, _ in records), stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=120)
    if data.returncode:
        raise ScanError('Could not read indexed source')
    cursor = 0
    for sha, name in records:
        end = data.stdout.index(b'\n', cursor)
        header = data.stdout[cursor:end].split()
        if len(header) != 3 or header[:2] != [sha, b'blob']:
            raise ScanError('Unexpected indexed blob response')
        size = int(header[2])
        cursor = end + 1
        destination(index_root, name).write_bytes(data.stdout[cursor:cursor + size])
        cursor += size + 1
    candidates = set(filter(None, git(repo, 'ls-files', '--cached', '--others', '--exclude-standard', '-z').split(b'\0')))
    for name in sorted(candidates):
        source = repo / os.fsdecode(name)
        if not source.exists() and not source.is_symlink():
            continue  # A working-tree deletion is still covered by index/history.
        if os.path.commonpath([str(repo), str(source.parent.resolve())]) != str(repo):
            raise ScanError('Source candidate traverses a symlink outside the repository')
        mode = source.lstat().st_mode
        if stat.S_ISLNK(mode):
            value = os.fsencode(os.readlink(str(source)))
        elif stat.S_ISREG(mode):
            value = source.read_bytes()
        else:
            raise ScanError('Unsupported source candidate type')
        destination(candidate_root, name).write_bytes(value)


def scan(repo, binary):
    if git(repo, 'rev-parse', '--is-shallow-repository').strip() != b'false':
        raise ScanError('Full history required; shallow checkout is not accepted')
    git(repo, 'rev-parse', '--verify', 'HEAD')
    findings = []
    with tempfile.TemporaryDirectory(prefix='ce-secret-scan-') as directory:
        temporary = Path(directory).resolve()
        config = temporary / 'config.toml'
        config.write_text('[extend]\nuseDefault = true\n')
        ignore = temporary / 'empty-ignore'
        ignore.write_text('')
        index_root, candidate_root = temporary / 'index', temporary / 'candidates'
        index_root.mkdir()
        candidate_root.mkdir()
        snapshots(repo, index_root, candidate_root)
        scopes = [('history', ['git', '--log-opts=--all --full-history -m --no-ext-diff --no-textconv', str(repo)]), ('index', ['dir', str(index_root)]), ('candidates', ['dir', str(candidate_root)])]
        env = {key: value for key, value in os.environ.items() if not key.startswith('GITLEAKS_')}
        for scope, arguments in scopes:
            report = temporary / (scope + '.json')
            result = subprocess.run([str(binary), *arguments, '--config', str(config), '--gitleaks-ignore-path', str(ignore), '--ignore-gitleaks-allow', '--redact=100', '--no-banner', '--no-color', '--log-level=error', '--exit-code=10', '--timeout=120', '--report-format=json', '--report-path', str(report)], stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=env, timeout=135)
            if result.returncode not in (0, 10) or not report.is_file():
                raise ScanError('Gitleaks scanner failed in ' + scope)
            entries = json.loads(report.read_text())
            if not isinstance(entries, list) or bool(entries) != (result.returncode == 10):
                raise ScanError('Inconsistent Gitleaks result in ' + scope)
            for entry in entries:
                path = str(entry['File'])
                if scope != 'history':
                    path = str(Path(path).relative_to(index_root if scope == 'index' else candidate_root))
                findings.append(safe_finding(scope, entry, path))
    return findings


def opaque_id(value):
    return hashlib.sha256(os.fsencode(str(value))).hexdigest()


def safe_finding(scope, entry, path):
    # Every scanner-controlled string is opaque, including rule and commit
    # metadata. A valid-looking filename/rule can itself contain a credential.
    line = int(entry['StartLine'])
    if not 1 <= line <= 2147483647:
        raise ScanError('Invalid scanner line location')
    commit = entry.get('Commit', '')
    return {'scope': scope, 'rule_id': opaque_id(entry['RuleID']),
            'file_id': opaque_id(path), 'line': line,
            'commit_id': opaque_id(commit) if commit else ''}


def locate_file(repo, file_id, commit_id=None):
    # Resolution is opt-in and writes raw location metadata only to an explicitly
    # requested private local file. It never enters stdout, stderr or CI artifacts.
    for value in [file_id] + ([commit_id] if commit_id else []):
        if len(value) != 64 or any(char not in '0123456789abcdef' for char in value):
            raise ScanError('Invalid opaque location identifier')
    if commit_id:
        commits = git(repo, 'rev-list', '--all').splitlines()
        matched = [commit for commit in commits if opaque_id(os.fsdecode(commit)) == commit_id]
        if len(matched) != 1:
            raise ScanError('Historical location revision is unavailable')
        commit = os.fsdecode(matched[0])
        names = git(repo, 'ls-tree', '-r', '-z', '--name-only', '--full-tree', commit).split(b'\0')
    else:
        commit = ''
        names = git(repo, 'ls-files', '--cached', '--others', '--exclude-standard', '-z').split(b'\0')
    matches = sorted(set(name for name in names if name and opaque_id(os.fsdecode(name)) == file_id))
    if not matches:
        raise ScanError('Location is unavailable in the requested source revision')
    return [{'file': os.fsdecode(name), 'commit': commit} for name in matches]


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--repo', type=Path, default=Path(__file__).resolve().parent.parent)
    parser.add_argument('--locate-file', help='Resolve an opaque file_id without printing the raw filename')
    parser.add_argument('--commit-id', help='Opaque commit_id for a historical finding')
    parser.add_argument('--location-output', type=Path, help='New private local JSON file for resolved locations; never upload it')
    args = parser.parse_args(argv)
    try:
        if args.locate_file or args.commit_id or args.location_output:
            if not args.locate_file or not args.location_output:
                raise ScanError('Location resolution requires file_id and a private output file')
            locations = locate_file(args.repo.resolve(), args.locate_file, args.commit_id)
            descriptor = os.open(str(args.location_output), os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
            with os.fdopen(descriptor, 'w') as output:
                json.dump(locations, output, ensure_ascii=True)
                output.write('\n')
            print('Resolved location into the requested private local file; raw metadata suppressed')
            return 0
        findings = scan(args.repo.resolve(), verified_binary())
        for finding in findings:
            # Only opaque identifiers, our own scope label and bounded line
            # numbers are printable; no raw scanner metadata leaves the report.
            print(json.dumps(finding, ensure_ascii=True, sort_keys=True))
        print('Secret scan: ' + str(len(findings)) + ' findings across history, index and source candidates')
        return 1 if findings else 0
    except ScanError as error:
        # ScanError messages above are fixed categories, never scanner output.
        print('Secret scan failed: ' + str(error) + '; scanner output suppressed', file=sys.stderr)
        return 2
    except Exception:
        # Other exception text/tool stderr may contain a matching source line.
        print('Secret scan failed: tool, integrity or repository input error; details suppressed', file=sys.stderr)
        return 2


if __name__ == '__main__':
    sys.exit(main())
