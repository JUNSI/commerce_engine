#!/usr/bin/env python3
"""Scan high-risk directories for potential secret leaks."""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PATTERNS = {
    'aws_access_key': re.compile(r'AKIA[0-9A-Z]{16}'),
    'private_key': re.compile(r'-----BEGIN (RSA |EC |DSA |OPENSSH )?PRIVATE KEY-----'),
    'hardcoded_password': re.compile(r'password\s*[:=]\s*["\'][^"\']{8,}["\']', re.IGNORECASE),
}

SCAN_DIRS = [
    'services/*/src/main/resources',
    'services/*/src/main/java',
    'deploy/',
    'apps/*/src/main/resources',
]
EXCLUDES = ['node_modules', '.git', 'target', 'dist', 'build', '.m2', 'BOOT-INF']


def scan():
    findings = []
    for pattern in SCAN_DIRS:
        for path in ROOT.glob(pattern):
            if any(exc in str(path) for exc in EXCLUDES):
                continue
            if not path.is_dir():
                continue
            for file_path in path.rglob('*'):
                if not file_path.is_file():
                    continue
                if file_path.suffix not in ('.properties', '.yml', '.yaml', '.xml', '.java', '.ts', '.js', '.sh'):
                    continue
                try:
                    text = file_path.read_text(encoding='utf-8', errors='ignore')
                except (OSError, UnicodeDecodeError):
                    continue
                for name, pattern in PATTERNS.items():
                    for match in pattern.finditer(text):
                        line_num = text[:match.start()].count('\n') + 1
                        findings.append(f'{file_path.relative_to(ROOT)}:{line_num}: {name}')
    return findings


if __name__ == '__main__':
    findings = scan()
    if findings:
        print(f'Potential secrets found ({len(findings)}):')
        for f in findings[:20]:
            print(f'  {f}')
        if len(findings) > 20:
            print(f'  ... and {len(findings) - 20} more')
        sys.exit(1)
    print('No obvious secrets found in high-risk directories.')
    sys.exit(0)
