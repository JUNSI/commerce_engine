#!/usr/bin/env bash
# D-07 local DR backup/restore + key rotation drill (file-backed H2, no external cluster).
# Real staging multi-instance/backup/vault drills remain tracked under E-02 (needs cluster/credentials).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
WORK_DIR="${CE_DR_DRILL_DIR:-/tmp/ce-dr-drill}"
REPORT="${CE_DR_DRILL_REPORT:-/tmp/ce-dr-drill-report.json}"
rm -rf "$WORK_DIR"
mkdir -p "$WORK_DIR/db" "$WORK_DIR/backup" "$WORK_DIR/logs"

export JAVA_HOME="${JAVA_HOME:-$ROOT/.jdks/jdk-17.0.14+7/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"
export CE_VERIFY_LOG_DIR="$WORK_DIR/logs"
export CE_COMMERCE_PORT=8210 CE_PAYMENT_PORT=8211 CE_INTEGRATION_PORT=8212 CE_MANAGEMENT_PORT=8213 CE_ADMIN_PORT=8204
export CE_ADMIN_GRPC_PORT=9091
export CE_DR_ADMIN_URL="http://127.0.0.1:8204"
export CE_DR_MANAGEMENT_URL="http://127.0.0.1:8213"
export CE_DR_COMMERCE_URL="http://127.0.0.1:8210"
export CE_DR_PAYMENT_URL="http://127.0.0.1:8211"
export CE_DR_INTEGRATION_URL="http://127.0.0.1:8212"
export CE_AUTH_HMAC_SECRET="${CE_AUTH_HMAC_SECRET:-local-dev-hmac-secret-change-me-32bytes}"
export CE_POLICY_SIGNING_SECRET="${CE_POLICY_SIGNING_SECRET:-local-dev-policy-signing-secret-change-me}"
export CE_COMMERCE_DB_URL="jdbc:h2:file:$WORK_DIR/db/commerce;MODE=MySQL;DATABASE_TO_LOWER=TRUE"
export CE_PAYMENT_DB_URL="jdbc:h2:file:$WORK_DIR/db/payment;MODE=MySQL"
export CE_INTEGRATION_DB_URL="jdbc:h2:file:$WORK_DIR/db/integration;MODE=MySQL"
export CE_MANAGEMENT_DB_URL="jdbc:h2:file:$WORK_DIR/db/management;MODE=MySQL"
export CE_ADMIN_BFF_URL="http://127.0.0.1:8204"

cleanup() {
  CE_VERIFY_LOG_DIR="$WORK_DIR/logs" bash scripts/run-local-h2-verify.sh stop >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "[dr] phase 1: start file-backed stack and seed data"
CE_VERIFY_LOG_DIR="$WORK_DIR/logs" bash scripts/run-local-h2-verify.sh start >/dev/null
node scripts/dr-drill-local.mjs seed
sleep 1

echo "[dr] phase 2: stop stack, backup H2 files, simulate data loss, restore"
CE_VERIFY_LOG_DIR="$WORK_DIR/logs" bash scripts/run-local-h2-verify.sh stop >/dev/null
cp -R "$WORK_DIR/db/." "$WORK_DIR/backup/"
(cd "$WORK_DIR/db" && shasum -a 256 * > "$WORK_DIR/backup/SHA256SUMS")
rm -rf "$WORK_DIR/db" && mkdir -p "$WORK_DIR/db"
cp -R "$WORK_DIR/backup/." "$WORK_DIR/db/"

echo "[dr] phase 3: restart stack from backup and verify data + health"
START_TS=$(date +%s)
CE_VERIFY_LOG_DIR="$WORK_DIR/logs" bash scripts/run-local-h2-verify.sh start >/dev/null
END_TS=$(date +%s)
export CE_DR_RTO_SECONDS=$((END_TS - START_TS))
VERIFY_JSON="$(node scripts/dr-drill-local.mjs verify)"
echo "$VERIFY_JSON"

echo "[dr] phase 4: key rotation / crypto unit checks"
./mvnw -q -pl platform/common-security,platform/common-web test \
  -Dtest=PiiCryptoTest,WorkloadIdentityTest -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true
echo "[dr] key rotation checks PASS (PiiCrypto dual-key + WorkloadIdentity secret rotation)"

python3 - "$REPORT" "$VERIFY_JSON" "$WORK_DIR" <<'PY'
import json, sys, datetime
report_path, verify_json, work_dir = sys.argv[1], sys.argv[2], sys.argv[3]
data = json.loads(verify_json.strip().splitlines()[-1])
data["keyRotation"] = {"piiCrypto": "PASS", "workloadIdentity": "PASS"}
data["backupDir"] = work_dir + "/backup"
data["drillAt"] = datetime.datetime.now().isoformat()
with open(report_path, "w", encoding="utf-8") as f:
    json.dump(data, f, indent=2)
print(f"[dr] report written: {report_path}")
PY
