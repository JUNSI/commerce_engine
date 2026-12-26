#!/usr/bin/env python3
"""Guard shared platform table definitions against drift across runtime-owned schemas.

Runtime applications own separate databases, so shared platform tables (outbox/inbox,
ownership, quota, shedlock) are intentionally present in each owner schema. This check
verifies that every owner schema carries the required columns so upgrades stay aligned.
"""
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BASE = ROOT / "platform/common-persistence/src/main/resources/db/ce-application"

REQUIRED_TABLES = {
    "outbox_events": ["event_id", "tenant_id", "source_service", "aggregate_type", "aggregate_id",
                      "event_type", "payload", "processed_at", "lease_token", "lease_until"],
    "consumed_events": ["event_id", "tenant_id", "event_type", "handler_name", "outcome"],
    "dead_letter_events": ["event_id", "event_type", "payload", "retry_count"],
    "idempotency_records": ["idempotency_key", "request_fingerprint", "expires_at"],
    "ownership_records": ["tenant_id", "aggregate_type", "aggregate_id"],
    "tenant_quota_windows": ["tenant_id", "window_minute", "request_count"],
}


def combined_sql(owner_dir: Path) -> str:
    return "\n".join(p.read_text(encoding="utf-8", errors="ignore").lower()
                     for p in sorted(owner_dir.glob("*.sql")))


def main() -> int:
    failures = []
    for owner in ("commerce", "payment", "integration", "management"):
        owner_dir = BASE / owner
        sql = combined_sql(owner_dir)
        for table, columns in REQUIRED_TABLES.items():
            if f"create table if not exists {table}" not in sql and f"create table {table}" not in sql:
                failures.append(f"{owner}: missing shared table {table}")
                continue
            for column in columns:
                if column not in sql:
                    failures.append(f"{owner}: table {table} missing required column {column}")
        if owner in ("payment", "management") and "create table if not exists shedlock" not in sql \
                and "create table shedlock" not in sql:
            failures.append(f"{owner}: missing shedlock table migration")
    if failures:
        print("Platform schema consistency check FAILED:", file=sys.stderr)
        for item in failures:
            print("  -", item, file=sys.stderr)
        return 1
    print("Platform schema consistency OK (4 runtime owner schemas)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
