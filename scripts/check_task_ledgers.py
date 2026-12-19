"""Check both ledger formats and the Version S dependency table without importing old status."""

import argparse
import hashlib
import json
import re
import subprocess
import sys
from graphlib import TopologicalSorter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LEDGER = "docs/development/tasks.json"
REFERENCE = "fd5d7d9c155fdec93a6a6e3d1dd48f5906c57d3e"
SHA256 = "946e9f5084461c499ccb71c59f724a49f52353228506e2decfc04925cede9303"
EXPECTED = {f"P0-{i:02}" for i in range(1, 33)}


def records(items, label):
    if not isinstance(items, list) or not items:
        raise ValueError(f"missing {label}")
    result = {}
    for item in items:
        key = item.get("id") if isinstance(item, dict) else None
        if not isinstance(key, str) or not key.strip() or key in result:
            raise ValueError(f"invalid or duplicate {label} ID: {key}")
        result[key] = item
    return result


def check_graph(tasks):
    graph = {}
    for key, task in tasks.items():
        deps = task.get("depends_on", [])
        if not isinstance(deps, list) or any(not isinstance(d, str) or d not in tasks for d in deps):
            raise ValueError(f"{key}: invalid or unknown dependency")
        if len(set(deps)) != len(deps):
            raise ValueError(f"{key}: duplicate dependency")
        graph[key] = set(deps)
    TopologicalSorter(graph).prepare()
    return graph


def check_waves(data):
    if data.get("version") != "2.0":
        raise ValueError("expected main waves ledger v2.0")
    waves = records(data.get("waves"), "waves")
    entries = []
    for key, wave in waves.items():
        entries.extend(records(wave.get("tasks"), key).values())
    tasks = records(entries, "wave tasks")
    for key, task in tasks.items():
        if not task.get("name") or not task.get("status"):
            raise ValueError(f"{key}: missing name or status")
    return len(check_graph(tasks))


def check_p0(data):
    tasks = records(data.get("tasks"), "P0 tasks")
    if data.get("schema_version") != 1 or tasks.keys() != EXPECTED:
        raise ValueError("expected schema 1 with exactly P0-01 through P0-32")
    total = 0
    for key, task in tasks.items():
        for field in ("title", "scope", "requirements", "ce_modules", "files"):
            if not task.get(field):
                raise ValueError(f"{key}: missing {field}")
        if "depends_on" not in task:
            raise ValueError(f"{key}: missing dependencies")
        criteria = records(task.get("acceptance"), key + " acceptance")
        for name, ac in criteria.items():
            if not re.fullmatch(key + r"-AC[1-9][0-9]*", name) or not ac.get("criterion", "").strip():
                raise ValueError(f"{key}: invalid criterion {name}")
        total += len(criteria)
    return check_graph(tasks), total


def check_core(markdown, graph):
    seen = set()
    for line in markdown.splitlines():
        row = re.match(r"^\|\s*\[(P0-\d+)\]", line)
        if not row:
            continue
        key = row[1]
        columns = line.split("|")
        if key in seen or key not in graph or len(columns) < 6:
            raise ValueError(f"invalid CORE row: {key}")
        seen.add(key)
        value = columns[4].strip()
        if value == "无":
            deps = []
        elif re.fullmatch(r"\d{2}～\d{2}", value):
            first, last = map(int, value.split("～"))
            if first > last:
                raise ValueError(f"{key}: invalid dependency range")
            deps = [f"{i:02}" for i in range(first, last + 1)]
        else:
            deps = value.split("、")
        if len(deps) != len(graph[key]) or {"P0-" + d for d in deps} != graph[key]:
            raise ValueError(f"{key}: CORE dependencies differ from the P0 ledger")
    if seen != graph.keys():
        raise ValueError(f"missing CORE rows: {sorted(graph.keys() - seen)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reference-repo", type=Path, default=ROOT,
                        help="Git checkout containing the pinned P0 commit")
    args = parser.parse_args()
    try:
        waves = check_waves(json.loads((ROOT / LEDGER).read_bytes()))
        raw = subprocess.check_output(["git", "show", f"{REFERENCE}:{LEDGER}"], cwd=args.reference_repo)
        if hashlib.sha256(raw).hexdigest() != SHA256:
            raise ValueError("unexpected P0 source digest")
        graph, criteria = check_p0(json.loads(raw))
        check_core((ROOT / "docs/development/version-s/CORE.md").read_text(encoding="utf-8"), graph)
    except subprocess.CalledProcessError:
        print(f"Cannot read {REFERENCE}:{LEDGER}. Fetch the commit or use --reference-repo.", file=sys.stderr)
        return 1
    except (OSError, ValueError, AttributeError, TypeError) as exc:
        print(f"Ledger validation failed: {exc}", file=sys.stderr)
        return 1
    print(f"Checked {waves} wave tasks, {len(graph)} P0 dependency rows and {criteria} criteria. "
          "No acceptance status inferred.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
