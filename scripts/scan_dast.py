#!/usr/bin/env python3
"""
Dynamic Application Security Testing (DAST) scanner wrapper.

Provides lightweight DAST orchestration by invoking OWASP ZAP or similar
tools against locally running services. Falls back to curl-based smoke
security checks when no DAST binary is available.

Usage:
    python3 scripts/scan_dast.py [--target URL] [--timeout SECONDS]
"""

import argparse
import json
import subprocess
import sys
import urllib.request
import urllib.error
from pathlib import Path


def discover_zap() -> Path | None:
    """Attempts to locate the ZAP or zap.sh executable."""
    candidates = [
        "/usr/local/bin/zap.sh",
        "/opt/zap/zap.sh",
        "/Applications/OWASP ZAP.app/Contents/MacOS/zap.sh",
        str(Path.home() / "ZAP" / "zap.sh"),
    ]
    for c in candidates:
        p = Path(c)
        if p.exists():
            return p
    # Try which
    try:
        result = subprocess.run(["which", "zap.sh"], capture_output=True, text=True)
        if result.returncode == 0:
            return Path(result.stdout.strip())
    except FileNotFoundError:
        pass
    return None


def smoke_security_checks(target: str, timeout: int) -> dict:
    """Performs lightweight security smoke tests via HTTP."""
    findings = []

    checks = [
        ("Missing security headers", lambda r: "X-Content-Type-Options" not in r.headers),
        ("Server header disclosure", lambda r: "Server" in r.headers),
        ("Clickjacking protection", lambda r: "X-Frame-Options" not in r.headers),
    ]

    req = urllib.request.Request(
        target,
        headers={"User-Agent": "CE-DAST-Smoke/1.0"},
        method="GET"
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            for name, check in checks:
                if check(resp):
                    findings.append({"check": name, "severity": "LOW", "status": "FAIL"})
                else:
                    findings.append({"check": name, "severity": "LOW", "status": "PASS"})
    except urllib.error.HTTPError as e:
        findings.append({"check": "HTTP response", "severity": "INFO", "status": f"HTTP {e.code}"})
    except Exception as e:
        findings.append({"check": "Connectivity", "severity": "HIGH", "status": f"ERROR: {e}"})

    return {"target": target, "findings": findings, "scanner": "smoke"}


def run_zap_baseline(target: str, timeout: int) -> dict:
    """Runs OWASP ZAP baseline scan if available."""
    zap = discover_zap()
    if zap is None:
        return {"target": target, "findings": [], "scanner": "zap", "error": "ZAP not found"}

    cmd = [
        str(zap),
        "-cmd",
        "-quickurl", target,
        "-quickprogress",
        "-quickout", "/tmp/zap_report.json",
    ]
    try:
        subprocess.run(cmd, timeout=timeout, check=False, capture_output=True)
    except subprocess.TimeoutExpired:
        return {"target": target, "findings": [], "scanner": "zap", "error": "ZAP timed out"}
    except Exception as e:
        return {"target": target, "findings": [], "scanner": "zap", "error": str(e)}

    report_path = Path("/tmp/zap_report.json")
    if report_path.exists():
        try:
            with open(report_path) as f:
                return json.load(f)
        except json.JSONDecodeError:
            return {"target": target, "findings": [], "scanner": "zap", "error": "Invalid JSON report"}
    return {"target": target, "findings": [], "scanner": "zap"}


def main() -> int:
    parser = argparse.ArgumentParser(description="CE DAST Scanner")
    parser.add_argument("--target", default="http://localhost:8110/actuator/health", help="Target URL")
    parser.add_argument("--timeout", type=int, default=60, help="Request timeout in seconds")
    parser.add_argument("--format", choices=["json", "text"], default="text", help="Output format")
    args = parser.parse_args()

    # Prefer ZAP if available, otherwise fall back to smoke tests
    zap_result = run_zap_baseline(args.target, args.timeout)
    if "error" in zap_result and zap_result["error"] == "ZAP not found":
        result = smoke_security_checks(args.target, args.timeout)
    else:
        result = zap_result

    if args.format == "json":
        print(json.dumps(result, indent=2))
    else:
        print(f"DAST Scan Results for {result['target']}")
        print("-" * 60)
        findings = result.get("findings", [])
        if not findings:
            print("No findings.")
        for f in findings:
            status = f.get("status", "UNKNOWN")
            symbol = "✓" if status == "PASS" else "✗"
            print(f"  [{symbol}] {f['check']} ({f.get('severity', 'INFO')}): {status}")

    # Exit non-zero only on HIGH severity failures
    high_failures = [f for f in result.get("findings", []) if f.get("severity") == "HIGH" and f.get("status") != "PASS"]
    return 1 if high_failures else 0


if __name__ == "__main__":
    sys.exit(main())
