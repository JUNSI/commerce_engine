#!/usr/bin/env python3
"""Passive ZAP baseline of disposable production frontend assets, never live URLs.

No API/IAM/business-security acceptance is implied. Official baseline semantics:
https://www.zaproxy.org/docs/docker/baseline-scan/ (0 clean, 1/2 findings, 3 error).
Images are immutable manifest-list digests, including the Linux ARM64 local host.
"""
import argparse
import json
from pathlib import Path
import subprocess
import tempfile
import time
from urllib.parse import urlsplit
import uuid

ROOT = Path(__file__).resolve().parent.parent
ZAP_IMAGE = 'ghcr.io/zaproxy/zaproxy@sha256:d0fa70b1d435b883ed66ab97f8b50a5406dc75e9fbaeef80a8884293c8f9437c'
NGINX_IMAGE = 'nginx@sha256:7fc0fb4af7bf006aeb31aea88069976060f8f0a0a86b667126742cc17f4e31ae'
TARGET = 'http://ce-dast-target/'


def report_result(path, scanner_exit):
    """Fail closed on tool/report errors; never downgrade scanner findings."""
    if scanner_exit not in (0, 1, 2):
        raise ValueError('ZAP failed to complete: exit ' + str(scanner_exit))
    report = json.loads(path.read_text())
    if not isinstance(report, dict):
        raise ValueError('ZAP report is not an object')
    sites = report.get('site')
    if not isinstance(sites, list) or not sites:
        raise ValueError('ZAP report has no scanned site')
    alerts = []
    for site in sites:
        if not isinstance(site, dict):
            raise ValueError('ZAP report has a malformed site')
        address = urlsplit(site['@name'])
        if address.scheme != 'http' or address.hostname != 'ce-dast-target' or address.port not in (None, 80):
            raise ValueError('ZAP report contains a target outside the disposable network')
        if not isinstance(site.get('alerts'), list):
            raise ValueError('ZAP report has no alerts inventory')
        for alert in site['alerts']:
            if not isinstance(alert, dict) or not str(alert.get('pluginid', '')).isdigit():
                raise ValueError('ZAP report contains a malformed alert')
            alerts.append(alert)
    return scanner_exit if scanner_exit else (2 if alerts else 0), alerts


def scan(dist, output):
    output.mkdir(parents=True, exist_ok=False)
    scanner_report = output / 'zap.json'
    summary = {'scope': 'Passive unauthenticated frontend only; backend/IAM unavailable',
               'target': TARGET, 'zap_image': ZAP_IMAGE, 'nginx_image': NGINX_IMAGE,
               'gate_exit': 3}
    identifier = 'ce-dast-' + uuid.uuid4().hex[:12]
    network, target, scanner = identifier, identifier + '-target', identifier + '-zap'
    resources = []
    with (output / 'commands.log').open('w') as log:
        def docker(*args, check=True, timeout=300):
            log.write('docker ' + ' '.join(args) + '\n')
            log.flush()
            result = subprocess.run(['docker', *args], stdout=log, stderr=subprocess.STDOUT, timeout=timeout)
            if check and result.returncode:
                raise RuntimeError('Docker operation failed: ' + args[0])
            return result.returncode
        try:
            if not (dist / 'index.html').is_file():
                raise ValueError('Missing frontend build index.html; no scan performed')
            # Pull before network isolation. No source or report leaves this daemon.
            for image in (ZAP_IMAGE, NGINX_IMAGE):
                docker('pull', image, timeout=600)
            docker('network', 'create', '--internal', network)
            resources.append(('network', network))
            docker('create', '--name', target, '--network', network, '--network-alias', 'ce-dast-target',
                   '--add-host', 'admin-bff-service:127.0.0.1', NGINX_IMAGE)
            resources.append(('container', target))
            # docker cp works with the rootless remote Lima daemon: no host mounts.
            docker('cp', str(dist) + '/.', target + ':/usr/share/nginx/html/')
            docker('cp', str(ROOT / 'admin-console/nginx.conf'), target + ':/etc/nginx/conf.d/default.conf')
            docker('start', target)
            for attempt in range(15):
                if docker('exec', target, 'wget', '-q', '-O', '/dev/null', 'http://127.0.0.1/', check=False, timeout=10) == 0:
                    break
                if attempt == 14:
                    raise RuntimeError('Disposable frontend did not become ready')
                time.sleep(1)
            # No active/Ajax scan, form submission, update downloads, rule exclusions,
            # warning suppression, published ports, or connections outside this network.
            docker('create', '--name', scanner, '--network', network, '--entrypoint', '/bin/sh',
                   ZAP_IMAGE, '-c', 'mkdir -p /zap/wrk && exec zap-baseline.py "$@"',
                   'zap-baseline', '-t', TARGET, '-m', '1', '-T', '3', '--autooff', '-J', 'zap.json',
                   '-z', '-silent -config autoupdate.checkOnStart=false -config autoupdate.downloadNewRelease=false '
                   '-config autoupdate.downloadAddonUpdates=false -config spider.processForm=false '
                   '-config spider.postForm=false')
            resources.append(('container', scanner))
            attach_exit = docker('start', '-a', scanner, check=False, timeout=300)
            state_result = subprocess.run(['docker', 'inspect', '--format', '{{json .State}}', scanner],
                                          stdout=subprocess.PIPE, stderr=log, timeout=15, check=True, text=True)
            state = json.loads(state_result.stdout)
            scanner_exit = state['ExitCode']
            if state.get('Status') != 'exited' or state.get('OOMKilled') or attach_exit != scanner_exit:
                raise RuntimeError('ZAP attachment and container exit did not agree')
            summary['scanner_exit'] = scanner_exit
            docker('cp', scanner + ':/zap/wrk/zap.json', str(scanner_report))
            summary['gate_exit'], alerts = report_result(scanner_report, scanner_exit)
            summary['findings'] = [{'pluginid': a['pluginid'], 'name': a.get('name'),
                                    'riskdesc': a.get('riskdesc')} for a in alerts]
        except (OSError, subprocess.SubprocessError, ValueError, KeyError, TypeError, RuntimeError) as exc:
            summary['error'] = str(exc)
            summary['gate_exit'] = 3
        finally:
            for kind, name in reversed(resources):
                args = ('rm', '-f', name) if kind == 'container' else ('network', 'rm', name)
                try:
                    if docker(*args, check=False):
                        summary['gate_exit'] = 3
                        summary['cleanup_error'] = True
                except (OSError, subprocess.SubprocessError):
                    summary['gate_exit'] = 3
                    summary['cleanup_error'] = True
    (output / 'summary.json').write_text(json.dumps(summary, indent=2) + '\n')
    return summary


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--dist', type=Path, default=ROOT / 'admin-console/dist')
    parser.add_argument('--negative-control', action='store_true', help='Require real missing-header alert 10021 and a failed scan')
    args = parser.parse_args(argv)
    output = ROOT / '.cache/dast' / ('run-' + uuid.uuid4().hex[:12])
    if args.negative_control:
        with tempfile.TemporaryDirectory(prefix='ce-dast-control-') as directory:
            dist = Path(directory)
            (dist / 'index.html').write_text('<!doctype html><html><head><title>Synthetic DAST control</title></head><body>Local test only</body></html>')
            summary = scan(dist, output)
        accepted = summary['gate_exit'] in (1, 2) and any(str(a['pluginid']) == '10021' for a in summary.get('findings', []))
        summary['negative_control_passed'] = accepted
        (output / 'summary.json').write_text(json.dumps(summary, indent=2) + '\n')
        code = 0 if accepted else 3
    else:
        summary = scan(args.dist.resolve(), output)
        code = summary['gate_exit']
    print(json.dumps({'report': str(output), 'gate_exit': summary['gate_exit'], 'command_exit': code}))
    return code


if __name__ == '__main__':
    raise SystemExit(main())
