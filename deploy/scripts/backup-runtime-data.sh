#!/usr/bin/env bash
# Logical backup for the 4 Runtime databases (and Admin BFF). Local/ops helper.
# Usage: MYSQL_HOST=... MYSQL_USER=... MYSQL_PWD=... deploy/scripts/backup-runtime-data.sh [backup-dir]
# Never commit backup output or embed credentials in shell history.
set -euo pipefail

BACKUP_DIR="${1:-./backups/$(date -u +%Y%m%dT%H%M%SZ)}"
MYSQL_HOST="${MYSQL_HOST:-127.0.0.1}"
MYSQL_PORT="${MYSQL_PORT:-3306}"
MYSQL_USER="${MYSQL_USER:-commerce}"
DATABASES=(commerce_runtime payment_runtime integration_runtime management_runtime admin_bff_db)
QUERY="mysqldump --single-transaction --quick --routines --triggers --set-gtid-purged=OFF"

if [[ -z "${MYSQL_PWD:-}" ]]; then
  echo "MYSQL_PWD is required (do not pass passwords as CLI arguments)" >&2
  exit 2
fi
if ! command -v mysqldump >/dev/null 2>&1; then
  echo "mysqldump not found in PATH" >&2
  exit 2
fi

mkdir -p "$BACKUP_DIR"
chmod 700 "$BACKUP_DIR"
echo "[backup] writing to $BACKUP_DIR"
for db in "${DATABASES[@]}"; do
  out="$BACKUP_DIR/${db}.sql.gz"
  echo "[backup] dumping $db -> $out"
  $QUERY -h "$MYSQL_HOST" -P "$MYSQL_PORT" -u "$MYSQL_USER" "$db" | gzip -9 > "$out"
done

# Optional broker/redis snapshots when management endpoints are available.
if [[ -n "${RABBITMQ_MANAGEMENT_URL:-}" && -n "${RABBITMQ_USER:-}" && -n "${RABBITMQ_PASSWORD:-}" ]]; then
  echo "[backup] exporting RabbitMQ definitions"
  curl -fsS -u "$RABBITMQ_USER:$RABBITMQ_PASSWORD" \
    "$RABBITMQ_MANAGEMENT_URL/api/definitions" -o "$BACKUP_DIR/rabbitmq-definitions.json"
fi
if [[ -n "${REDIS_HOST:-}" && -n "${REDIS_PORT:-}" ]] && command -v redis-cli >/dev/null 2>&1; then
  echo "[backup] requesting Redis SAVE"
  if [[ -n "${REDIS_PASSWORD:-}" ]]; then
    REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" SAVE >/dev/null || true
  else
    redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" SAVE >/dev/null || true
  fi
fi

if command -v sha256sum >/dev/null 2>&1; then
  sha256sum "$BACKUP_DIR"/* 2>/dev/null | grep -v SHA256SUMS | tee "$BACKUP_DIR/SHA256SUMS" >/dev/null || true
elif command -v shasum >/dev/null 2>&1; then
  shasum -a 256 "$BACKUP_DIR"/* 2>/dev/null | grep -v SHA256SUMS | tee "$BACKUP_DIR/SHA256SUMS" >/dev/null || true
fi
echo "[backup] complete; store encrypted off-host and record retention metadata"
