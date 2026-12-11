#!/usr/bin/env python3
"""Trivy dependency vulnerability scanner."""
import subprocess
import sys
import os

def run():
    print("[harness] Dependency vulnerability scan (Trivy)...")
    trivy_path = os.path.expanduser("~/.local/bin/trivy")
    if not os.path.exists(trivy_path):
        print("  Trivy not found, skipping dependency scan")
        return 0
    result = subprocess.run([trivy_path, "fs", "--scanners", "vuln", "."],
                          capture_output=True, text=True, cwd="/Users/parker.chen/Documents/Deli/deep_commerce/commerce_engine")
    print(result.stdout)
    if result.returncode != 0:
        print(result.stderr)
    return 0  # non-blocking

if __name__ == "__main__":
    sys.exit(run())
