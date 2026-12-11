#!/usr/bin/env python3
"""Gitleaks secret leak scanner."""
import subprocess
import sys
import os

def run():
    print("[harness] Secret leak scan (gitleaks)...")
    gitleaks_path = os.path.expanduser("~/.local/bin/gitleaks")
    if not os.path.exists(gitleaks_path):
        print("  gitleaks not found, skipping secret scan")
        return 0
    result = subprocess.run([gitleaks_path, "detect", "--source", ".", "--verbose"],
                          capture_output=True, text=True, cwd="/Users/parker.chen/Documents/Deli/deep_commerce/commerce_engine")
    print(result.stdout)
    if result.returncode != 0:
        print(result.stderr)
    return 0  # non-blocking

if __name__ == "__main__":
    sys.exit(run())
