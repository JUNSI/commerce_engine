#!/usr/bin/env python3
"""Generate the OpenAPI compatibility baseline used by D-08 breaking-change gate."""
import json
from pathlib import Path
from contract_snapshot import ROOT, snapshot

OUT = ROOT / "contracts/openapi/compatibility-baseline.json"
OUT.write_text(json.dumps(snapshot(), indent=2, sort_keys=True) + "\n", encoding="utf-8")
print(f"Wrote compatibility baseline: {OUT.relative_to(ROOT)}")
