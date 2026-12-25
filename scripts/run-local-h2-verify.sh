#!/usr/bin/env bash
# Local-only zero-infrastructure verification launcher for the four runtimes and admin-bff.
# Uses bundled H2 (MODE=MySQL) defaults and HS256 development tokens.
# NEVER use these secrets/defaults outside a local workstation.
#
# Usage:
#   scripts/run-local-h2-verify.sh start
#   scripts/run-local-h2-verify.sh stop
#   scripts/run-local-h2-verify.sh status
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

export JAVA_HOME="${JAVA_HOME:-$ROOT/.jdks/jdk-17.0.14+7/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"
LOG_DIR="${CE_VERIFY_LOG_DIR:-/tmp/ce-verify}"
PID_DIR="$LOG_DIR"

H2_URL_SUFFIX=";DB_CLOSE_DELAY=-1;MODE=MySQL"
SECRET="${CE_AUTH_HMAC_SECRET:-local-dev-hmac-secret-change-me-32bytes}"
POLICY_SECRET="${CE_POLICY_SIGNING_SECRET:-local-dev-policy-signing-secret-change-me}"
POLICY_PRIVATE_KEY="${CE_POLICY_SIGNING_PRIVATE_KEY:-MC4CAQAwBQYDK2VwBCIEIMGScTZoFJtCY12hXDMwpdBNQbYC73xY2kjKs3xCIqWE}"
POLICY_PUBLIC_KEY="${CE_POLICY_SIGNING_PUBLIC_KEY:-MCowBQYDK2VwAyEAQDQmBXINsPj8Z9i6QB8vF3j3FBtdZNNE2kJz/nppI/M=}"
INTEGRATION_SECRET="${CE_INTEGRATION_CALLBACK_SECRET:-local-dev-integration-callback-secret-change-me}"

COMMERCE_PORT="${CE_COMMERCE_PORT:-8110}"
PAYMENT_PORT="${CE_PAYMENT_PORT:-8111}"
INTEGRATION_PORT="${CE_INTEGRATION_PORT:-8112}"
MANAGEMENT_PORT="${CE_MANAGEMENT_PORT:-8113}"
ADMIN_PORT="${CE_ADMIN_PORT:-8104}"

mkdir -p "$LOG_DIR"

wait_for_start() {
  local name="$1" log="$2" max="${3:-45}"
  for _ in $(seq 1 "$max"); do
    if grep -q "Started .*Application" "$log" 2>/dev/null; then
      echo "[verify] $name started"
      return 0
    fi
    if grep -q "APPLICATION FAILED TO START\|Application run failed" "$log" 2>/dev/null; then
      echo "[verify] $name FAILED to start; tail of $log:" >&2
      tail -25 "$log" >&2
      return 1
    fi
    sleep 2
  done
  echo "[verify] $name timed out waiting for startup; tail of $log:" >&2
  tail -25 "$log" >&2
  return 1
}

start_one() {
  local name="$1" jar="$2" log="$3"; shift 3
  if [ ! -f "$jar" ]; then
    echo "[verify] missing jar $jar; run ./mvnw clean package -Dmaven.test.skip=true first" >&2
    exit 1
  fi
  if [ -f "$PID_DIR/$name.pid" ] && kill -0 "$(cat "$PID_DIR/$name.pid")" 2>/dev/null; then
    echo "[verify] $name already running (pid $(cat "$PID_DIR/$name.pid"))"
    return 0
  fi
  nohup env "$@" java -jar "$jar" > "$log" 2>&1 &
  echo $! > "$PID_DIR/$name.pid"
  wait_for_start "$name" "$log"
}

common_env() {
  printf '%s\n' \
    CE_RABBIT_TOPOLOGY_ENABLED=false \
    CE_INBOX_ENABLED=false \
    CE_OUTBOX_RELAY_ENABLED=false \
    CE_TENANT_QUOTA_ENABLED=false \
    MANAGEMENT_HEALTH_RABBIT_ENABLED=false \
    MANAGEMENT_HEALTH_REDIS_ENABLED=false \
    MANAGEMENT_HEALTH_MONGO_ENABLED=false \
    MANAGEMENT_HEALTH_ELASTICSEARCH_ENABLED=false
}

start_all() {
  echo "[verify] starting local H2 stack (logs: $LOG_DIR)"
  start_one commerce apps/commerce-runtime/target/commerce-runtime-0.1.0-SNAPSHOT.jar "$LOG_DIR/commerce.log" \
    $(common_env) \
    CE_COMMERCE_ROLE=commerce-api SPRING_PROFILES_ACTIVE=commerce-api \
    SPRING_MAIN_WEB_APPLICATION_TYPE=servlet CE_COMMERCE_PORT="$COMMERCE_PORT" SERVER_PORT="$COMMERCE_PORT" \
    CE_OWNERSHIP_MODE=enforce CE_IDENTITY_HMAC_SECRET="$SECRET" CE_IDENTITY_AUDIENCE=commerce-api KEYCLOAK_ISSUER= \
    CE_SYNTHETIC_ENABLED=true CE_MANAGEMENT_URL="http://127.0.0.1:$MANAGEMENT_PORT" CE_INTEGRATION_URL="http://127.0.0.1:$INTEGRATION_PORT" \
    CE_PAYMENT_URL="http://127.0.0.1:$PAYMENT_PORT" CE_RMA_ENABLED=true \
    CE_CHANNELS_EXTENDED_ENABLED="${CE_CHANNELS_EXTENDED_ENABLED:-false}" \
    CE_CUSTOMIZATION_ENABLED="${CE_CUSTOMIZATION_ENABLED:-false}" \
    CE_SPOKES_ANTIFRAUD_MODE="${CE_SPOKES_ANTIFRAUD_MODE:-simulated}" CE_SPOKES_ANTIFRAUD_ENDPOINT="${CE_SPOKES_ANTIFRAUD_ENDPOINT:-}" CE_SPOKES_ANTIFRAUD_CREDENTIAL_REF="${CE_SPOKES_ANTIFRAUD_CREDENTIAL_REF:-}" CE_MOCK_RISK_TOKEN="${CE_MOCK_RISK_TOKEN:-mock-risk-token}" \
    CE_POLICY_SIGNING_SECRET="$POLICY_SECRET" CE_POLICY_SIGNING_PUBLIC_KEY="$POLICY_PUBLIC_KEY" CE_QUOTE_ENFORCE=true CE_RISK_SIMULATOR_ALLOWED=true CE_RISK_SIMULATED_DECISION=PASS

  start_one payment apps/payment-runtime/target/payment-runtime-0.1.0-SNAPSHOT.jar "$LOG_DIR/payment.log" \
    $(common_env) \
    CE_PAYMENT_ROLE=payment-api SPRING_PROFILES_ACTIVE=payment-api \
    SPRING_MAIN_WEB_APPLICATION_TYPE=servlet CE_PAYMENT_PORT="$PAYMENT_PORT" SERVER_PORT="$PAYMENT_PORT" \
    CE_OWNERSHIP_MODE=enforce CE_AUTH_HMAC_SECRET="$SECRET" CE_PAYMENT_CALLBACK_VERIFY_ENABLED=true \
    CE_SYNTHETIC_ENABLED=true CE_PAYMENT_SIMULATOR_ALLOWED=true CE_PAYMENT_REFUND_ENABLED=true CE_RECONCILIATION_ENABLED=true CE_PAYMENT_INTENT_REQUIRE_BINDING=true \
    CE_PAYMENT_INTENT_VERIFY_QUOTE=true CE_COMMERCE_URL="http://127.0.0.1:$COMMERCE_PORT" \
    CE_MANAGEMENT_URL="http://127.0.0.1:$MANAGEMENT_PORT" \
    CE_PAYMENT_WECHAT_CALLBACK_SECRET=local-dev-wechat-callback-secret-change-me \
    CE_PAYMENT_ALIPAY_CALLBACK_SECRET=local-dev-alipay-callback-secret-change-me \
    CE_PAYMENT_UNIONPAY_CALLBACK_SECRET=local-dev-unionpay-callback-secret-change-me \
    CE_PAYMENT_COD_CALLBACK_SECRET=local-dev-cod-callback-secret-change-me \
    CE_PAYMENT_INTERNAL_TOKEN=local-dev-payment-internal-token CE_POLICY_SIGNING_SECRET="$POLICY_SECRET" CE_POLICY_SIGNING_PUBLIC_KEY="$POLICY_PUBLIC_KEY" \
    CE_MOCK_PSP_TOKEN="${CE_MOCK_PSP_TOKEN:-mock-psp-token}" \
    CE_SPOKES_PSP_MODE="${CE_SPOKES_PSP_MODE:-simulated}" CE_SPOKES_PSP_ENDPOINT="${CE_SPOKES_PSP_ENDPOINT:-}" CE_SPOKES_PSP_CREDENTIAL_REF="${CE_SPOKES_PSP_CREDENTIAL_REF:-}" CE_SPOKES_PSP_TRANSPORT_WIRED="${CE_SPOKES_PSP_TRANSPORT_WIRED:-false}"

  start_one integration apps/integration-runtime/target/integration-runtime-0.1.0-SNAPSHOT.jar "$LOG_DIR/integration.log" \
    $(common_env) \
    CE_INTEGRATION_ROLE=integration-api SPRING_PROFILES_ACTIVE=integration-api \
    SPRING_MAIN_WEB_APPLICATION_TYPE=servlet CE_INTEGRATION_PORT="$INTEGRATION_PORT" SERVER_PORT="$INTEGRATION_PORT" \
    CE_OWNERSHIP_MODE=enforce CE_AUTH_HMAC_SECRET="$SECRET" CE_INTEGRATION_CALLBACK_VERIFY_ENABLED=true \
    CE_SYNTHETIC_ENABLED=true CE_INTEGRATION_SIMULATOR_ALLOWED=true \
    CE_INTEGRATION_HEALTH_PROBE_ENABLED=true CE_INTEGRATION_CONFIG_APPLY_ENABLED=true CE_INTEGRATION_LIFECYCLE_ENABLED=true \
    CE_INTERNAL_SERVICE_TOKEN="${CE_INTERNAL_SERVICE_TOKEN:-local-dev-internal-service-token-change-me}" \
    CE_MOCK_SPOKE_TOKEN="${CE_MOCK_SPOKE_TOKEN:-mock-spoke-token}" \
    CE_COMMERCE_URL="http://127.0.0.1:$COMMERCE_PORT" \
    CE_SERVICE_AUTH_AUDIENCE=commerce-api \
    CE_SPOKES_OMS_MODE="${CE_SPOKES_OMS_MODE:-simulated}" \
    CE_SPOKES_OMS_ENDPOINT="${CE_SPOKES_OMS_ENDPOINT:-}" CE_SPOKES_OMS_CREDENTIAL_REF="${CE_SPOKES_OMS_CREDENTIAL_REF:-}" CE_SPOKES_OMS_TRANSPORT_WIRED="${CE_SPOKES_OMS_TRANSPORT_WIRED:-false}" \
    CE_SPOKES_CRM_MODE="${CE_SPOKES_CRM_MODE:-simulated}" CE_SPOKES_CRM_ENDPOINT="${CE_SPOKES_CRM_ENDPOINT:-}" CE_SPOKES_CRM_CREDENTIAL_REF="${CE_SPOKES_CRM_CREDENTIAL_REF:-}" CE_SPOKES_CRM_TRANSPORT_WIRED="${CE_SPOKES_CRM_TRANSPORT_WIRED:-false}" \
    CE_SPOKES_OCP_MODE="${CE_SPOKES_OCP_MODE:-disabled}" CE_SPOKES_OCP_ENDPOINT="${CE_SPOKES_OCP_ENDPOINT:-}" CE_SPOKES_OCP_CREDENTIAL_REF="${CE_SPOKES_OCP_CREDENTIAL_REF:-}" CE_SPOKES_OCP_TRANSPORT_WIRED="${CE_SPOKES_OCP_TRANSPORT_WIRED:-false}" \
    CE_SPOKES_CARRIER_MODE="${CE_SPOKES_CARRIER_MODE:-simulated}" CE_SPOKES_CARRIER_ENDPOINT="${CE_SPOKES_CARRIER_ENDPOINT:-}" CE_SPOKES_CARRIER_CREDENTIAL_REF="${CE_SPOKES_CARRIER_CREDENTIAL_REF:-}" CE_SPOKES_CARRIER_TRANSPORT_WIRED="${CE_SPOKES_CARRIER_TRANSPORT_WIRED:-false}" \
    CE_SPOKES_FAPIAO_MODE="${CE_SPOKES_FAPIAO_MODE:-disabled}" CE_SPOKES_FAPIAO_ENDPOINT="${CE_SPOKES_FAPIAO_ENDPOINT:-}" CE_SPOKES_FAPIAO_CREDENTIAL_REF="${CE_SPOKES_FAPIAO_CREDENTIAL_REF:-}" CE_SPOKES_FAPIAO_TRANSPORT_WIRED="${CE_SPOKES_FAPIAO_TRANSPORT_WIRED:-false}" \
    CE_SPOKES_MARKETPLACE2_MODE="${CE_SPOKES_MARKETPLACE2_MODE:-disabled}" CE_SPOKES_MARKETPLACE2_ENDPOINT="${CE_SPOKES_MARKETPLACE2_ENDPOINT:-}" CE_SPOKES_MARKETPLACE2_CREDENTIAL_REF="${CE_SPOKES_MARKETPLACE2_CREDENTIAL_REF:-}" CE_SPOKES_MARKETPLACE2_TRANSPORT_WIRED="${CE_SPOKES_MARKETPLACE2_TRANSPORT_WIRED:-false}" \
    CE_INTEGRATIONS_SYNC_OCP_ENABLED="${CE_INTEGRATIONS_SYNC_OCP_ENABLED:-false}" \
    CE_INTEGRATIONS_SYNC_MARKETPLACE2_ENABLED="${CE_INTEGRATIONS_SYNC_MARKETPLACE2_ENABLED:-false}" \
    CE_CHANNELS_EXTENDED_ENABLED="${CE_CHANNELS_EXTENDED_ENABLED:-false}" \
    CE_INTEGRATION_CALLBACK_SECRET="$INTEGRATION_SECRET" CE_INTEGRATION_CALLBACK_TENANT_ENFORCE=true

  start_one management apps/management-runtime/target/management-runtime-0.1.0-SNAPSHOT.jar "$LOG_DIR/management.log" \
    $(common_env) \
    CE_MANAGEMENT_ROLE=management-api SPRING_PROFILES_ACTIVE=management-api \
    SPRING_MAIN_WEB_APPLICATION_TYPE=servlet CE_MANAGEMENT_PORT="$MANAGEMENT_PORT" SERVER_PORT="$MANAGEMENT_PORT" \
    CE_OWNERSHIP_MODE=enforce CE_POLICY_SIGNING_SECRET="$POLICY_SECRET" CE_POLICY_SIGNING_PRIVATE_KEY="$POLICY_PRIVATE_KEY" CE_POLICY_SIGNING_PUBLIC_KEY="$POLICY_PUBLIC_KEY" CE_POLICY_RELEASE_TTL_HOURS=720 \
    CE_SYNTHETIC_ENABLED=true CE_AUTH_HMAC_SECRET="$SECRET" CE_AUTH_ISSUER=ce-local-dev CE_AUTH_SESSION_TTL_SECONDS=3600 \
    CE_NOTIFICATION_ENABLED="${CE_NOTIFICATION_ENABLED:-false}" CE_NOTIFICATION_ENDPOINT="${CE_NOTIFICATION_ENDPOINT:-}" CE_NOTIFICATION_TRANSPORT_WIRED="${CE_NOTIFICATION_TRANSPORT_WIRED:-false}" CE_NOTIFICATION_CREDENTIAL_REF="${CE_NOTIFICATION_CREDENTIAL_REF:-}" \
    CE_MOCK_NOTIFICATION_TOKEN="${CE_MOCK_NOTIFICATION_TOKEN:-mock-notification-token}" CE_MOCK_SOCIAL_SECRET="${CE_MOCK_SOCIAL_SECRET:-social-client-secret}" CE_INTERNAL_SIGNING_SECRET="${CE_INTERNAL_SIGNING_SECRET:-}" \
    CE_IDENTITY_MYACCESS_ENABLED="${CE_IDENTITY_MYACCESS_ENABLED:-false}" CE_IDENTITY_MYACCESS_REVOCATION_ENABLED="${CE_IDENTITY_MYACCESS_REVOCATION_ENABLED:-false}" CE_MYACCESS_WEBHOOK_SECRET="${CE_MYACCESS_WEBHOOK_SECRET:-}" CE_ADMIN_BFF_URL="http://127.0.0.1:$ADMIN_PORT" \
    CE_IDENTITY_SOCIAL_LOGIN_ENABLED="${CE_IDENTITY_SOCIAL_LOGIN_ENABLED:-false}" CE_SOCIAL_AUTH_ENDPOINT="${CE_SOCIAL_AUTH_ENDPOINT:-}" CE_SOCIAL_TOKEN_ENDPOINT="${CE_SOCIAL_TOKEN_ENDPOINT:-}" CE_SOCIAL_USERINFO_ENDPOINT="${CE_SOCIAL_USERINFO_ENDPOINT:-}" CE_SOCIAL_CLIENT_ID="${CE_SOCIAL_CLIENT_ID:-}" CE_SOCIAL_CLIENT_SECRET_REF="${CE_SOCIAL_CLIENT_SECRET_REF:-}" CE_SOCIAL_REDIRECT_URI="${CE_SOCIAL_REDIRECT_URI:-}" \
    CE_INTERNAL_AUTH_SIGNING_ENABLED="${CE_INTERNAL_AUTH_SIGNING_ENABLED:-false}" CE_INTERNAL_SIGNING_SECRET="${CE_INTERNAL_SIGNING_SECRET:-}" \
    CE_INTERNAL_SERVICE_TOKEN="${CE_INTERNAL_SERVICE_TOKEN:-local-dev-internal-service-token-change-me}"

  start_one admin services/admin-bff-service/target/admin-bff-service-0.1.0-SNAPSHOT-exec.jar "$LOG_DIR/admin.log" \
    SPRING_PROFILES_ACTIVE=dev SERVER_PORT="$ADMIN_PORT" \
    SPRING_DATASOURCE_URL="jdbc:h2:mem:admin_bff_db$H2_URL_SUFFIX" \
    SPRING_DATASOURCE_DRIVER_CLASS_NAME=org.h2.Driver SPRING_DATASOURCE_USERNAME=sa SPRING_DATASOURCE_PASSWORD= \
    SPRING_JPA_HIBERNATE_DDL_AUTO=create-drop SPRING_FLYWAY_ENABLED=false \
    SPRING_RABBITMQ_HOST=127.0.0.1 SPRING_RABBITMQ_USERNAME=guest SPRING_RABBITMQ_PASSWORD=guest \
    SPRING_RABBITMQ_LISTENER_SIMPLE_AUTO_STARTUP=false \
    SPRING_DATA_REDIS_HOST=127.0.0.1 SPRING_DATA_REDIS_PORT=6382 \
    MANAGEMENT_HEALTH_RABBIT_ENABLED=false MANAGEMENT_HEALTH_REDIS_ENABLED=false MANAGEMENT_HEALTH_MONGO_ENABLED=false MANAGEMENT_HEALTH_ELASTICSEARCH_ENABLED=false \
    CE_OWNERSHIP_MODE=enforce CE_TENANT_QUOTA_ENABLED=false \
    CE_ADMIN_AUTH_MODE=jwt CE_ADMIN_TRUSTED_HEADERS=false CE_ADMIN_REQUIRE_MFA=true \
    CE_AUTH_HMAC_SECRET="$SECRET" CE_AUTH_CONFIG_KEY=local-dev-adapter-config-key-change-me \
    CE_ADMIN_AUDIENCE=admin-bff CE_ADMIN_DEV_ISSUER=ce-local-dev CE_ADMIN_DEV_AUDIENCE=admin-bff CE_ADMIN_DEV_TENANT=maison-a \
    CE_ADMIN_DEV_PASSWORD="${CE_ADMIN_DEV_PASSWORD:-local-dev}" \
    CE_INTERNAL_SERVICE_TOKEN="${CE_INTERNAL_SERVICE_TOKEN:-local-dev-internal-service-token-change-me}" \
    CE_ADMIN_IDENTITY_REVOCATION_ENABLED="${CE_ADMIN_IDENTITY_REVOCATION_ENABLED:-false}" \
    CE_INTERNAL_AUTH_SIGNING_ENABLED="${CE_INTERNAL_AUTH_SIGNING_ENABLED:-false}" CE_INTERNAL_SIGNING_SECRET="${CE_INTERNAL_SIGNING_SECRET:-}" \
    CE_SERVICE_DISCOVERY_MODE=static CE_KUBERNETES_DISCOVERY_ENABLED=false CE_REGISTRY_DIRECT_SAVE_ENABLED=false \
    SERVICE_ORDER_URL="http://127.0.0.1:$COMMERCE_PORT" SERVICE_PAYMENT_URL="http://127.0.0.1:$PAYMENT_PORT" \
    SERVICE_INVENTORY_URL="http://127.0.0.1:$INTEGRATION_PORT" \
    SERVICE_INTEGRATION_URL="http://127.0.0.1:$INTEGRATION_PORT" SERVICE_MANAGEMENT_URL="http://127.0.0.1:$MANAGEMENT_PORT" \
    SERVICE_FAPIAO_URL="${SERVICE_FAPIAO_URL:-http://127.0.0.1:8092}" \
    CE_ADMIN_RUNTIME_RMA_ENABLED=true CE_ADMIN_CARE_TICKET_WRITES_ENABLED=false CE_ADMIN_CAMPAIGN_WRITES_ENABLED=false \
    ADMIN_BFF_LEGACY_SEED_ENABLED=false \
    KEYCLOAK_ISSUER=

  echo "[verify] running:"
  echo "  commerce    http://127.0.0.1:$COMMERCE_PORT"
  echo "  payment     http://127.0.0.1:$PAYMENT_PORT"
  echo "  integration http://127.0.0.1:$INTEGRATION_PORT"
  echo "  management  http://127.0.0.1:$MANAGEMENT_PORT"
  echo "  admin-bff   http://127.0.0.1:$ADMIN_PORT"
  echo "[verify] secrets: CE_AUTH_HMAC_SECRET=$SECRET"
  echo "[verify] policy signing secret: CE_POLICY_SIGNING_SECRET=$POLICY_SECRET"
}

stop_all() {
  for name in commerce payment integration management admin; do
    if [ -f "$PID_DIR/$name.pid" ]; then
      pid="$(cat "$PID_DIR/$name.pid")"
      if kill -0 "$pid" 2>/dev/null; then
        kill "$pid" 2>/dev/null || true
        for _ in $(seq 1 15); do
          kill -0 "$pid" 2>/dev/null || break
          sleep 1
        done
        if kill -0 "$pid" 2>/dev/null; then
          kill -9 "$pid" 2>/dev/null || true
        fi
        echo "[verify] stopped $name (pid $pid)"
      fi
      rm -f "$PID_DIR/$name.pid"
    fi
  done
}

status_all() {
  for name in commerce payment integration management admin; do
    if [ -f "$PID_DIR/$name.pid" ] && kill -0 "$(cat "$PID_DIR/$name.pid")" 2>/dev/null; then
      echo "$name: running (pid $(cat "$PID_DIR/$name.pid"))"
    else
      echo "$name: stopped"
    fi
  done
}

case "${1:-start}" in
  start) start_all ;;
  stop) stop_all ;;
  status) status_all ;;
  *) echo "Usage: $0 {start|stop|status}" >&2; exit 2 ;;
esac
