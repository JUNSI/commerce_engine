#!/usr/bin/env python3
"""Install the pinned MIT Gitleaks CLI in the ignored repository cache only."""
import hashlib
import io
import json
import os
from pathlib import Path
import platform
import sys
import tarfile
import urllib.request

ROOT = Path(__file__).resolve().parent.parent
RELEASE = json.loads((ROOT / 'scripts/gitleaks-release.json').read_text())


def platform_key():
    machine = {'arm64': 'arm64', 'aarch64': 'arm64', 'x86_64': 'x64', 'amd64': 'x64'}.get(platform.machine().lower())
    key = platform.system().lower() + '_' + str(machine)
    if key not in RELEASE['platforms']:
        raise RuntimeError('Unsupported Gitleaks platform; no scan was performed')
    return key


def digest(value):
    return hashlib.sha256(value).hexdigest()


def verified_binary():
    key = platform_key()
    path = ROOT / '.cache/gitleaks' / RELEASE['version'] / key / 'gitleaks'
    if path.is_symlink() or digest(path.read_bytes()) != RELEASE['platforms'][key]['binary_sha256']:
        raise RuntimeError('Gitleaks binary integrity check failed')
    return path


def install(archive=None):
    key = platform_key()
    spec = RELEASE['platforms'][key]
    if archive:
        payload = Path(archive).read_bytes()
    else:
        url = 'https://github.com/gitleaks/gitleaks/releases/download/v' + RELEASE['version'] + '/' + spec['archive']
        with urllib.request.urlopen(url, timeout=120) as response:
            payload = response.read()
    if digest(payload) != spec['archive_sha256']:
        raise RuntimeError('Gitleaks archive checksum mismatch')
    destination = ROOT / '.cache/gitleaks' / RELEASE['version'] / key
    # Extract only verified regular-file payloads, never archive paths or links.
    with tarfile.open(fileobj=io.BytesIO(payload), mode='r:gz') as archive_file:
        for name, expected in [('gitleaks', spec['binary_sha256']), ('LICENSE', spec['license_sha256'])]:
            member = archive_file.getmember(name)
            if not member.isfile():
                raise RuntimeError('Unexpected Gitleaks archive member')
            value = archive_file.extractfile(member).read()
            if digest(value) != expected:
                raise RuntimeError('Gitleaks archive member checksum mismatch')
            destination.mkdir(parents=True, exist_ok=True)
            target = destination / name
            temporary = destination / (name + '.tmp')
            temporary.write_bytes(value)
            temporary.chmod(0o755 if name == 'gitleaks' else 0o644)
            os.replace(str(temporary), str(target))
    return verified_binary()


if __name__ == '__main__':
    try:
        binary = install(sys.argv[1] if len(sys.argv) == 2 else None)
        print('Verified Gitleaks ' + RELEASE['version'] + ' (' + RELEASE['license'] + ') in repository cache')
    except Exception:
        # Download/tool exceptions can contain credentials in proxy/URL details.
        print('Gitleaks installation failed; no verified scanner is available', file=sys.stderr)
        sys.exit(2)
