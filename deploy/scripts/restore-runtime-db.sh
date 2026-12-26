#!/usr/bin/env bash
# Restore one Runtime database from a logical backup. Requires explicit confirmation.
# Usage: MYSQL_HOST=... MYSQL_USER=... MYSQL_PWD=... deploy/scripts/restore-runtime-db.sh <database> <backup.sql.gz> --confirm
set -euo pipefail

if [[ $# -lt 3 || "${3:-}" != "--confirm" ]]; then
  echo "Usage: $0 <database> <backup.sql.gz> --confirm" >&2
  exit 2
fi
DB="$1"
BACKUP="$2"
MYSQL_HOST="${MYSQL_HOST:-127.0.0.1}"
MYSQL_PORT="${MYSQL_PORT:-3306}"
MYSQL_USER="${MYSQL_USER:-commerce}"
if [[ ! -f "$BACKUP" ]]; then
  echo "Backup file not found: $BACKUP" >&2
  exit 2
fi
if [[ -z "${MYSQL_PWD:-}" ]]; then
  echo "MYSQL_PWD is required" >&2
  exit 2
fi
echo "[restore] restoring $DB from $BACKUP (ensure app traffic is drained / maintenance mode enabled)"
gzip -dc "$BACKUP" | mysql -h "$MYSQL_HOST" -P "$MYSQL_PORT" -u "$MYSQL_USER" "$DB"
echo "[restore] complete; run smoke tests and verify Flyway schema history"
