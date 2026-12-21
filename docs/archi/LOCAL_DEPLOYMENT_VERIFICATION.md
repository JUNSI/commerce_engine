# Local Deployment Verification Guide

This guide describes how to verify the deployment and security configuration of the
four runtime applications (Commerce, Payment, Integration, Management) locally,
using the repository's infrastructure Compose file, JARs/Compose images, and
locally minted HS256 development tokens.

> **Local only.** Every credential, default password, the Vault dev server, the
> disabled Elasticsearch security, Keycloak `start-dev`, and the HS256 dev-token
> flow in this guide are for local verification only. Never reuse them in a
> shared environment or production. Production uses Keycloak/OIDC JWKS, Vault or
> cloud secret management, TLS, and non-default credentials.

## 1. What This Guide Can and Cannot Prove

Intended local verification coverage:

- Infrastructure starts with all published host ports bound to `127.0.0.1`.
- `admin-bff-service` starts with profile `dev`, issues a dev token from
  `/admin/api/v1/auth/login`, and verifies HS256 JWTs.
- `commerce-runtime` API starts with profile `commerce-api`, verifies signed
  service JWTs, enforces tenant scope from `X-CE-Tenant-Id`, accepts
  `POST /api/v1/orders` with an `Idempotency-Key`, and rejects missing or
  mismatched tenant scope.
- `commerce-runtime` worker starts with profile `commerce-worker` (no HTTP port).
- `integration-runtime` API/worker start with profiles `integration-api` and
  `integration-worker`; when the hardened callback slice is built, the Baison
  callback verifies HMAC-SHA256 signatures and rejects invalid/missing ones.
- `configuration-service` / `management-runtime` policy release endpoints can
  be exercised for draft, validate, approve, prepare, activate, verify, and
  rollback; creator self-approval must be rejected.

Be honest about what remains outside the local simulation boundary:

- All four runtimes now have dedicated runtime YAML, role guards, migrations and
  unit/startup tests. Payment callbacks require configured HMAC secrets, and the
  legacy `fallbackParse` success path has been removed. If a callback returns
  `401/403/400`, that is the expected rejection for an invalid signature; record
  a `200` from an unconfigured or legacy stub as **not verified**, never as a
  pass.
- The hardened integration callback currently present is the Baison handler
  (`/callbacks/baison/status`). Other adapter callback controllers may still be
  legacy stubs; do not treat an old stub's `200` as signature verification
  success.
- Runtime modules may not include `spring-boot-starter-actuator` in every slice;
  the Helm probes assume `/actuator/health/liveness|readiness`. If the health URL
  returns 404 locally, verify startup from logs and the listening port instead
  and record the missing actuator dependency as a follow-up.
- MySQL/Keycloak/PSP/IdP behavior is locally simulated. Production must validate
  with real RIC network endpoints, Keycloak JWKS, Vault/KMS, SIEM forwarding and
  the approved PSP sandbox.

## 2. Prerequisites

- JDK 17. The `Makefile` exports:
  `JAVA_HOME=$(CURDIR)/.jdks/jdk-17.0.14+7/Contents/Home` and prepends its `bin`.
  For standalone shell commands:
  ```bash
  export JAVA_HOME="$PWD/.jdks/jdk-17.0.14+7/Contents/Home"
  export PATH="$JAVA_HOME/bin:$PATH"
  java -version   # expect 17.x
  ./mvnw -version
  ```
- A container runtime:
  - Docker with `docker compose` (v2) or legacy `docker-compose`; **or**
  - Podman with `podman compose` (requires a Compose provider such as
    `podman-compose` or the Docker Compose provider; check `podman compose version`).
- `python3` for the JWT helper and small verification snippets (stdlib only),
  plus `curl`.
- The `.jdks` directory is gitignored; use any local JDK 17 if it is absent.

Pick a Compose command for your machine:

```bash
if docker compose version >/dev/null 2>&1; then
  export COMPOSE="docker compose"
elif command -v docker-compose >/dev/null 2>&1; then
  export COMPOSE="docker-compose"
elif podman compose version >/dev/null 2>&1; then
  export COMPOSE="podman compose"
else
  echo "No Compose runtime found" >&2
fi
echo "$COMPOSE"
```

`make start-infra` / `make start-apps` in the root `Makefile` call `docker-compose`
directly. If you use Podman, run the equivalent `podman compose ...` commands
shown below instead of the Make targets.

## 3. Environment File (Local Secrets)

```bash
cp deploy/.env.example deploy/.env
# Edit deploy/.env if you want different local values; then export them:
set -a
. ./deploy/.env
set +a
```

`deploy/.env` is gitignored. The example file documents every local-only default.
The important values for the checks in this guide are:

- `CE_AUTH_HMAC_SECRET` (>= 32 bytes; local default
  `local-dev-hmac-secret-change-me-32bytes`)
- `CE_AUTH_CONFIG_KEY` (>= 32 bytes preferred; AES key material for adapter auth config)
- `CE_POLICY_SIGNING_SECRET`
- `CE_INTEGRATION_CALLBACK_SECRET`
- `CE_PAYMENT_CALLBACK_VERIFY_ENABLED=true`
- `CE_INTEGRATION_CALLBACK_VERIFY_ENABLED=true`
- `KEYCLOAK_JWKS_URL` (defaults to the Keycloak container URL)
- `KEYCLOAK_ISSUER` (leave empty for local HS256 tokens with issuer `ce-local-dev`;
  set it to the Keycloak issuer URL when testing Keycloak-issued tokens)

If you run `docker-compose` from the repository root, pass `--env-file deploy/.env`
or source the file as above. For Podman:

```bash
set -a; . ./deploy/.env; set +a
podman compose -f deploy/docker-compose.infra.yml up -d
```

## 4. Ports (All Infra Host Ports Bound to 127.0.0.1)

| Service | Host address |
|---|---|
| MySQL | `127.0.0.1:3307` |
| MongoDB | `127.0.0.1:27017` |
| Redis | `127.0.0.1:6382` |
| RabbitMQ AMQP / management | `127.0.0.1:5672` / `127.0.0.1:15672` |
| Elasticsearch | `127.0.0.1:9200` |
| Keycloak | `127.0.0.1:18123` |
| Vault dev | `127.0.0.1:8200` |
| MinIO API / console | `127.0.0.1:9002` / `127.0.0.1:9003` |
| Prometheus / Grafana | `127.0.0.1:9090` / `127.0.0.1:3001` |
| Consul / Jaeger UI | `127.0.0.1:8500` / `127.0.0.1:16686` |
| Loki | `127.0.0.1:3100` |
| Commerce runtime API / Payment / Integration / Management | `8110` / `8111` / `8112` / `8113` |
| Admin BFF | `8104` |
| Admin console | `5173` |

Containers reach each other by Compose service name and container port
(`mysql:3306`, `rabbitmq:5672`, `redis:6379`, `keycloak:8080`, etc.); the
`127.0.0.1` binding is only for host access.

## 5. Build

Full build (same as `make build-all`):

```bash
make build-all
# equivalent: ./mvnw clean package -DskipTests
```

Targeted build for this verification:

```bash
export JAVA_HOME="$PWD/.jdks/jdk-17.0.14+7/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
./mvnw -B -ntp clean package -DskipTests \
  -pl apps/commerce-runtime,apps/payment-runtime,apps/integration-runtime,apps/management-runtime,services/admin-bff-service,services/configuration-service \
  -am
```

Resulting runnable JARs (version `0.1.0-SNAPSHOT`):

- `apps/commerce-runtime/target/commerce-runtime-0.1.0-SNAPSHOT.jar`
- `apps/payment-runtime/target/payment-runtime-0.1.0-SNAPSHOT.jar`
- `apps/integration-runtime/target/integration-runtime-0.1.0-SNAPSHOT.jar`
- `apps/management-runtime/target/management-runtime-0.1.0-SNAPSHOT.jar`
- `services/admin-bff-service/target/admin-bff-service-0.1.0-SNAPSHOT.jar`
- `services/configuration-service/target/configuration-service-0.1.0-SNAPSHOT.jar`

Compose services use `deepcommerce/<module>:0.1.0-SNAPSHOT` images; build those
images with your normal Docker/Podman build workflow if you prefer containers over
JARs.

## 6. Start Infrastructure

```bash
# Using Make (uses docker-compose):
make start-infra

# Or directly with the detected Compose command:
$COMPOSE -f deploy/docker-compose.infra.yml up -d
# Podman example:
podman compose -f deploy/docker-compose.infra.yml up -d
```

Wait for health and confirm host bindings:

```bash
$COMPOSE -f deploy/docker-compose.infra.yml ps
curl -fsS http://127.0.0.1:9200/_cluster/health | head -c 200; echo
curl -fsS -o /dev/null -w 'keycloak HTTP %{http_code}\n' http://127.0.0.1:18123/realms/cn-commerce
# Confirm published ports are bound to loopback, not 0.0.0.0:
lsof -nP -iTCP -sTCP:LISTEN | grep -E ':(3307|27017|6382|5672|15672|9200|18123|8200|9002|9003)\b'
```

Expected: every listener is `127.0.0.1:<port>`. The MySQL init script creates
`commerce_runtime`, `payment_runtime`, `integration_runtime`, and
`management_runtime` in addition to the legacy service databases. If you already
have an old `mysql-data` volume, init scripts will not re-run; either create those
databases manually as user `commerce` or reset the local volume with
`$COMPOSE -f deploy/docker-compose.infra.yml down -v` (destroys local data only).

## 7. Start the Runtime Applications

### Option A: Compose services

```bash
# Existing Make target (starts docker-compose.apps.yml; uses docker-compose):
make start-apps

# Or directly:
$COMPOSE -f deploy/docker-compose.apps.yml up -d \
  admin-bff-service configuration-service \
  commerce-runtime commerce-runtime-worker \
  payment-runtime payment-runtime-worker \
  integration-runtime integration-runtime-worker \
  management-runtime management-runtime-worker
```

Note: `docker-compose.apps.yml` references infrastructure service names in
`depends_on` and uses an external network. If your Compose version rejects
`depends_on` entries that live in another file, use the JAR-based path below
(recommended for targeted verification), or follow the repository's existing
combined Compose workflow.

### Option B: JAR-based startup (recommended for targeted checks)

Run each process in its own terminal (or background it and redirect logs). Make
sure `deploy/.env` is sourced first.

**Admin BFF (profile `dev`, port 8104):**

```bash
export SPRING_PROFILES_ACTIVE=dev SERVER_PORT=8104
export SPRING_DATASOURCE_URL='jdbc:mysql://127.0.0.1:3307/admin_bff_db?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true'
export SPRING_DATASOURCE_USERNAME="$MYSQL_USER"
export SPRING_DATASOURCE_PASSWORD="$MYSQL_PASSWORD"
export SPRING_RABBITMQ_HOST=127.0.0.1 SPRING_RABBITMQ_PORT=5672
export SPRING_RABBITMQ_USERNAME="$RABBITMQ_DEFAULT_USER"
export SPRING_RABBITMQ_PASSWORD="$RABBITMQ_DEFAULT_PASS"
export REDIS_HOST=127.0.0.1 REDIS_PORT=6382
export CE_OWNERSHIP_MODE=enforce
export CE_ADMIN_AUTH_MODE=jwt
export CE_ADMIN_TRUSTED_HEADERS=false
export CE_ADMIN_REQUIRE_MFA=true
export CE_AUTH_HMAC_SECRET="$CE_AUTH_HMAC_SECRET"
export CE_AUTH_CONFIG_KEY="${CE_AUTH_CONFIG_KEY:-local-dev-adapter-config-key-change-me}"
export CE_ADMIN_AUDIENCE=admin-bff
export CE_ADMIN_DEV_PASSWORD="${CE_ADMIN_DEV_PASSWORD:-local-dev}"
export CE_ADMIN_DEV_ISSUER=ce-local-dev
export CE_ADMIN_DEV_AUDIENCE=admin-bff
export CE_ADMIN_DEV_TENANT=maison-a
export KEYCLOAK_ISSUER=
export KEYCLOAK_JWKS_URL="${KEYCLOAK_JWKS_URL:-http://127.0.0.1:18123/realms/cn-commerce/protocol/openid-connect/certs}"
java -jar services/admin-bff-service/target/admin-bff-service-0.1.0-SNAPSHOT.jar \
  > /tmp/ce-admin-bff.log 2>&1 &
```

**Commerce runtime API (profile `commerce-api`, port 8110):**

```bash
export CE_COMMERCE_ROLE=commerce-api
export SPRING_PROFILES_ACTIVE=commerce-api
export SPRING_MAIN_WEB_APPLICATION_TYPE=servlet
export CE_COMMERCE_PORT=8110
export CE_COMMERCE_DB_URL='jdbc:mysql://127.0.0.1:3307/commerce_runtime?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true'
export CE_COMMERCE_DB_USER="$MYSQL_USER"
export CE_COMMERCE_DB_PASSWORD="$MYSQL_PASSWORD"
export CE_COMMERCE_DIALECT=org.hibernate.dialect.MySQLDialect
export SPRING_RABBITMQ_HOST=127.0.0.1 SPRING_RABBITMQ_PORT=5672
export SPRING_RABBITMQ_USERNAME="$RABBITMQ_DEFAULT_USER"
export SPRING_RABBITMQ_PASSWORD="$RABBITMQ_DEFAULT_PASS"
export CE_OWNERSHIP_MODE=enforce
export CE_OUTBOX_RELAY_ENABLED=false
export CE_IDENTITY_HMAC_SECRET="$CE_AUTH_HMAC_SECRET"
export CE_IDENTITY_AUDIENCE=commerce-api
export KEYCLOAK_ISSUER=
java -jar apps/commerce-runtime/target/commerce-runtime-0.1.0-SNAPSHOT.jar \
  > /tmp/ce-commerce-runtime-api.log 2>&1 &
```

**Commerce runtime worker (profile `commerce-worker`, no HTTP port):**

```bash
export CE_COMMERCE_ROLE=commerce-worker
export SPRING_PROFILES_ACTIVE=commerce-worker
export SPRING_MAIN_WEB_APPLICATION_TYPE=none
export CE_OUTBOX_RELAY_ENABLED=true
# keep the same DB/Rabbit/ownership/identity env as above
java -jar apps/commerce-runtime/target/commerce-runtime-0.1.0-SNAPSHOT.jar \
  > /tmp/ce-commerce-runtime-worker.log 2>&1 &
```

**Integration runtime API/worker (port 8112 for API, no port for worker):**

```bash
# API terminal:
export CE_INTEGRATION_ROLE=integration-api
export SPRING_PROFILES_ACTIVE=integration-api
export SPRING_MAIN_WEB_APPLICATION_TYPE=servlet
export CE_INTEGRATION_PORT=8112
export CE_INTEGRATION_DB_URL='jdbc:mysql://127.0.0.1:3307/integration_runtime?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true'
export CE_INTEGRATION_DB_USER="$MYSQL_USER"
export CE_INTEGRATION_DB_PASSWORD="$MYSQL_PASSWORD"
export SPRING_RABBITMQ_HOST=127.0.0.1 SPRING_RABBITMQ_PORT=5672
export SPRING_RABBITMQ_USERNAME="$RABBITMQ_DEFAULT_USER"
export SPRING_RABBITMQ_PASSWORD="$RABBITMQ_DEFAULT_PASS"
export CE_OWNERSHIP_MODE=enforce
export CE_INTEGRATION_CALLBACK_VERIFY_ENABLED=true
export CE_INTEGRATION_CALLBACK_SECRET="$CE_INTEGRATION_CALLBACK_SECRET"
export CE_INTEGRATION_CALLBACK_TENANT_ENFORCE=true
java -jar apps/integration-runtime/target/integration-runtime-0.1.0-SNAPSHOT.jar \
  > /tmp/ce-integration-runtime-api.log 2>&1 &

# Worker terminal: repeat env with CE_INTEGRATION_ROLE=integration-worker,
# SPRING_PROFILES_ACTIVE=integration-worker, SPRING_MAIN_WEB_APPLICATION_TYPE=none,
# and no CE_INTEGRATION_PORT override.
```

**Payment runtime API/worker and Management runtime API/worker:**

Use the same pattern with the corresponding role variables and databases:

- Payment API: `CE_PAYMENT_ROLE=payment-api`, `SPRING_PROFILES_ACTIVE=payment-api`,
  `SPRING_MAIN_WEB_APPLICATION_TYPE=servlet`, port `8111`,
  `SPRING_DATASOURCE_URL`/`CE_PAYMENT_DB_URL` pointing at
  `127.0.0.1:3307/payment_runtime`, `CE_PAYMENT_CALLBACK_VERIFY_ENABLED=true`,
  `CE_AUTH_HMAC_SECRET="$CE_AUTH_HMAC_SECRET"`, `CE_OWNERSHIP_MODE=enforce`.
  Worker: `payment-worker` profile, web type `none`,
  `CE_OUTBOX_RELAY_ENABLED=true`.
- Management API: `CE_MANAGEMENT_ROLE=management-api`,
  `SPRING_PROFILES_ACTIVE=management-api`, `SPRING_MAIN_WEB_APPLICATION_TYPE=servlet`,
  port `8113`, `SPRING_DATASOURCE_URL`/`CE_MANAGEMENT_DB_URL` pointing at
  `127.0.0.1:3307/management_runtime`, `CE_MANAGEMENT_DB_DRIVER=com.mysql.cj.jdbc.Driver`,
  `CE_ADMIN_AUTH_MODE=jwt`,
  `CE_ADMIN_TRUSTED_HEADERS=false`, `CE_ADMIN_REQUIRE_MFA=true`,
  `CE_AUTH_HMAC_SECRET="$CE_AUTH_HMAC_SECRET"`, `CE_ADMIN_AUDIENCE=admin-bff`,
  `CE_POLICY_SIGNING_SECRET="$CE_POLICY_SIGNING_SECRET"`.
  Worker: `management-worker` profile, web type `none`.
- Runtime DB defaults are H2 (`MODE=MySQL`) and the runnable JARs bundle the H2
  driver, so each process can start locally without MySQL (`CE_*_DB_URL` unset).
  The Compose path overrides them to MySQL. For MySQL-backed local verification
  make sure `commerce_runtime`, `payment_runtime`, `integration_runtime` and
  `management_runtime` databases exist (created by
  `deploy/db-migrations/init/00-create-databases.sql` on a fresh volume).
- If an existing local RabbitMQ already has conflicting exchange types (for
  example `domain.events.dlx` declared as `direct`), set
  `CE_RABBIT_TOPOLOGY_ENABLED=false` for local JAR verification or reset the
  local broker; a fresh Compose broker has the expected topology.
- Management policy endpoints require the `CE_POLICY_SIGNING_SECRET` and the
  same `X-CE-Tenant-Id` header when `CE_OWNERSHIP_MODE=enforce`. Commerce,
  payment and management Compose services use `ddl-auto=none` because their
  runtime-owned migration scripts create the required tables; integration
  runtime runs with `ddl-auto=validate` against its complete migration set.

### Option C: One-command zero-infrastructure H2 startup (local shortcut)

For a quick local smoke test without Docker/MySQL, package the jars once and use
the helper script (starts commerce/payment/integration/management/admin-bff with
bundled H2 databases in MySQL mode and local dev secrets):

```bash
export JAVA_HOME="$PWD/.jdks/jdk-17.0.14+7/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
./mvnw -q clean package -Dmaven.test.skip=true -Djacoco.skip=true \
  -pl apps/commerce-runtime,apps/payment-runtime,apps/integration-runtime,apps/management-runtime,services/admin-bff-service,services/configuration-service -am
scripts/run-local-h2-verify.sh start
scripts/run-local-h2-verify.sh status
# ... run the curl/token checks below ...
scripts/run-local-h2-verify.sh stop
```

Notes: local RabbitMQ/Redis/Mongo are optional for these endpoints (Rabbit
topology declaration is disabled by the script; if a local RabbitMQ is running
with guest/guest it will connect lazily). The helper uses ports 8110–8113 and
admin-bff on 8104; override with `CE_COMMERCE_PORT`/`CE_PAYMENT_PORT`/
`CE_INTEGRATION_PORT`/`CE_MANAGEMENT_PORT`/`CE_ADMIN_PORT` if a port is busy.
Logs are written to `/tmp/ce-verify/`.

### Health Checks

```bash
# Admin BFF (no auth required):
curl -sS http://127.0.0.1:8104/admin/api/v1/health
curl -sS http://127.0.0.1:8104/actuator/health

# Runtime APIs (only if actuator is on the classpath of that runtime):
curl -i http://127.0.0.1:8110/actuator/health
curl -i http://127.0.0.1:8111/actuator/health
curl -i http://127.0.0.1:8112/actuator/health
curl -i http://127.0.0.1:8113/actuator/health

# Startup logs / listening ports:
grep -E "Started .*Application|Tomcat started|APPLICATION FAILED|ERROR" /tmp/ce-*.log
lsof -nP -iTCP:8110 -iTCP:8111 -iTCP:8112 -iTCP:8113 -iTCP:8104 -sTCP:LISTEN
```

Expected:

- Admin BFF health returns `{"data":"ok","traceId":"..."}`.
- API processes log `Started ...Application` and listen only on their configured
  API port; workers must **not** start Tomcat and must **not** listen on any port
  (Helm also creates no Service for worker `worker: true` entries).
- Worker roles run with `spring.main.web-application-type=none`; API roles run
  with `servlet`.

## 8. Mint a Signed HS256 Development JWT

`scripts/mint-dev-jwt.py` generates an HS256 JWT using only the Python standard
library. It prints the token to stdout and requires a secret of at least 32 bytes.

```bash
# Admin/management token:
ADMIN_TOKEN=$(python3 scripts/mint-dev-jwt.py \
  --secret "$CE_AUTH_HMAC_SECRET" \
  --sub dev-admin --tenant maison-a --roles sys_admin \
  --issuer ce-local-dev --audience admin-bff \
  --kind SERVICE --scope "order:read order:write" --acr mfa --ttl 3600)

# Separate approver identity (for SoD tests):
APPROVER_TOKEN=$(python3 scripts/mint-dev-jwt.py \
  --secret "$CE_AUTH_HMAC_SECRET" \
  --sub approver-1 --tenant maison-a --roles sys_admin \
  --issuer ce-local-dev --audience admin-bff \
  --kind SERVICE --acr mfa --ttl 3600)

# Commerce runtime service token (audience must match CE_IDENTITY_AUDIENCE):
SERVICE_TOKEN=$(python3 scripts/mint-dev-jwt.py \
  --secret "$CE_AUTH_HMAC_SECRET" \
  --sub local-order-client --tenant maison-a --roles ops \
  --issuer ce-local-dev --audience commerce-api \
  --kind SERVICE --scope order:write --acr mfa --ttl 3600)

echo "$ADMIN_TOKEN" | cut -d. -f1-2
python3 scripts/mint-dev-jwt.py --help
```

Equivalent inline Python snippet (no external dependencies):

```bash
python3 - <<'PY'
import base64, hashlib, hmac, json, os, time, uuid

def b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")

secret = os.environ.get("CE_AUTH_HMAC_SECRET", "local-dev-hmac-secret-change-me-32bytes").encode()
now = int(time.time())
claims = {
    "sub": "dev-admin",
    "preferred_username": "dev-admin",
    "iss": "ce-local-dev",
    "aud": "admin-bff",
    "iat": now, "nbf": now, "exp": now + 3600, "jti": str(uuid.uuid4()),
    "tenant": "maison-a",
    "kind": "SERVICE",
    "roles": ["sys_admin"],
    "realm_access": {"roles": ["sys_admin"]},
    "scope": "order:read order:write",
    "acr": "mfa",
}
header_b64 = b64(json.dumps({"alg": "HS256", "typ": "JWT"}, separators=(",", ":")).encode())
payload_b64 = b64(json.dumps(claims, separators=(",", ":")).encode())
signature = hmac.new(secret, f"{header_b64}.{payload_b64}".encode(), hashlib.sha256).digest()
print(f"{header_b64}.{payload_b64}.{b64(signature)}")
PY
```

Notes:

- `--acr mfa` satisfies MFA checks (`acr` contains `mfa`); default is `mfa`.
- Admin BFF expects issuer/audience only when `KEYCLOAK_ISSUER` / `CE_ADMIN_AUDIENCE`
  are set. With `KEYCLOAK_ISSUER` empty and `CE_ADMIN_AUDIENCE=admin-bff`, the
  token above is accepted; if you set `KEYCLOAK_ISSUER` to Keycloak, HS256 tokens
  with issuer `ce-local-dev` will be rejected by issuer validation.
- Commerce runtime requires `kind=SERVICE` and scope `order:write` for
  `POST /api/v1/orders`.

## 9. Admin BFF Dev Login and Token Verification

The login endpoint is implemented by `AuthController` and is active only with a
`dev`, `local`, or `test` profile. It requires `CE_AUTH_HMAC_SECRET` (>= 32 bytes)
and validates the password against `CE_ADMIN_DEV_PASSWORD` (default `local-dev`
in the local scripts/compose/Helm values; dev convenience only). The username
controls inferred roles (`admin` -> broad admin roles).

```bash
curl -sS -X POST http://127.0.0.1:8104/admin/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' \
  -d '{"username":"admin","password":"local-dev"}' | tee /tmp/ce-login.json

LOGIN_TOKEN=$(python3 - <<'PY'
import json
print(json.load(open('/tmp/ce-login.json'))['data']['token'])
PY
)
echo "${LOGIN_TOKEN:0:40}..."
```

Expected response shape: `{"data":{"success":true,"token":"...","userId":"admin","roles":[...],"expiresIn":86400},"traceId":"..."}`.
If `success` is false with `Dev login is disabled: CE_AUTH_HMAC_SECRET is not configured`,
restart admin-bff with a >= 32-byte `CE_AUTH_HMAC_SECRET`. If it reports
`Invalid username or password`, use the configured `CE_ADMIN_DEV_PASSWORD`
(default `local-dev`).

Use the token against a protected admin endpoint (expected: not 401; downstream
service unavailability yields 5xx, which still confirms token acceptance):

```bash
curl -i http://127.0.0.1:8104/admin/api/v1/orders?page=0\&size=5 \
  -H "Authorization: Bearer $LOGIN_TOKEN" \
  -H 'X-CE-Tenant-Id: maison-a'

# Also verify a directly minted token works:
curl -i http://127.0.0.1:8104/admin/api/v1/orders?page=0\&size=5 \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H 'X-CE-Tenant-Id: maison-a'

# And an unsigned / tampered token is rejected (expect 401):
curl -i http://127.0.0.1:8104/admin/api/v1/orders \
  -H "Authorization: Bearer ${ADMIN_TOKEN%?}x" \
  -H 'X-CE-Tenant-Id: maison-a'
```

## 10. Commerce Runtime Order Acceptance

Happy path (service JWT + tenant header + idempotency key):

```bash
IDEMPOTENCY_KEY=$(python3 -c 'import uuid; print(uuid.uuid4())')

curl -sS -i -X POST http://127.0.0.1:8110/api/v1/orders \
  -H "Authorization: Bearer $SERVICE_TOKEN" \
  -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' \
  -H "Idempotency-Key: $IDEMPOTENCY_KEY" \
  -d '{
    "channel": "WEB",
    "storeCode": "S001",
    "currency": "CNY",
    "customerId": "1001",
    "items": [{"sku": "SKU-001", "quantity": 1, "price": 199.00}]
  }' | tee /tmp/ce-order.json
```

Expected: `HTTP/1.1 201`, body contains `orderId`, `orderNo`, `tenantId:"maison-a"`,
`status:"DRAFT"`, `totalAmount`, `currency:"CNY"`. Replaying the same
`Idempotency-Key` with the same body must not create a second order; reusing the
key with a different payload should return a conflict (409). Persisted data is in
`commerce_runtime` tables (orders/ownership/outbox) and the outbox row can be
inspected in MySQL.

Reject missing tenant header (ownership is in `enforce` mode):

```bash
curl -sS -i -X POST http://127.0.0.1:8110/api/v1/orders \
  -H "Authorization: Bearer $SERVICE_TOKEN" \
  -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $(python3 -c 'import uuid; print(uuid.uuid4())')" \
  -d '{"channel":"WEB","currency":"CNY","items":[{"sku":"SKU-001","quantity":1,"price":199.00}]}'
```

Expected: `403` with `{"code":"TENANT_SCOPE_REQUIRED", ...}` (filter rejects before
the controller). Also test header/token tenant mismatch with
`X-CE-Tenant-Id: maison-b` and the same token: expect `403`/`TENANT_MISMATCH`.
Test missing/invalid Bearer token: expect `401`.

## 11. Callback Signature Rejection

### Payment callback (invalid signature)

The payment runtime API exposes the payment callback route under
`/api/v1/payments/{provider}/callback` (providers include `alipay`, `wechat-pay`,
`unionpay`). With `CE_PAYMENT_CALLBACK_VERIFY_ENABLED=true`, an invalid signature
must be rejected and must not mark a payment as paid.

```bash
curl -sS -i -X POST http://127.0.0.1:8111/api/v1/payments/wechat-pay/callback \
  -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' \
  -H "Wechatpay-Timestamp: $(date +%s)" \
  -H 'Wechatpay-Nonce: local-nonce-1' \
  -H 'Wechatpay-Signature: invalid-signature' \
  -H 'Wechatpay-Serial: local-invalid' \
  -d '{"out_trade_no":"PAY-NOT-REAL","status":"SUCCESS","amount":1}'
```

Expected: HTTP 400 for missing headers or HTTP 403 for an invalid signature,
with a `code`/`message` rejection body, an audit/rejection log line, and no
payment row transitioned to `SUCCESS`. The canonical signature is
`HMAC_SHA256(providerSecret, normalizedProvider + "\n" + timestamp + "\n" + nonce + "\n" + rawBody)`
(lowercase hex, optional `sha256=` prefix). If you get a `200` from a stub
callback with an invalid signature, record it as **not verified**.

Check logs and data:

```bash
grep -iE "verify|signature|reject|callback" /tmp/ce-payment-runtime-api.log | tail -30
# Example read-only check (password/credentials from deploy/.env):
mysql -h 127.0.0.1 -P 3307 -u "$MYSQL_USER" -p"$MYSQL_PASSWORD" payment_runtime \
  -e "SELECT id, payment_no, status FROM payments WHERE payment_no='PAY-NOT-REAL';"
```

### Integration callback (invalid and valid signature)

The hardened Baison callback route is `/callbacks/baison/status` on the
integration runtime API. Signature contract: `X-Baison-Sign` is
`sha256=<hex>` (prefix optional) where `<hex>` is
`HMAC_SHA256(CE_INTEGRATION_CALLBACK_SECRET, timestamp + "." + rawBody)` and
`X-Baison-Timestamp` is epoch seconds within the allowed 300-second window.
`X-CE-Tenant-Id` (or `X-Tenant-Id`) is required while tenant enforcement is on.

Invalid signature (expect 403 `{"code":"REJECTED","msg":"Callback rejected"}`):

```bash
curl -sS -i -X POST http://127.0.0.1:8112/callbacks/baison/status \
  -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' \
  -H "X-Baison-Timestamp: $(date +%s)" \
  -H 'X-Baison-Sign: sha256=0000000000000000000000000000000000000000000000000000000000000000' \
  -d '{"orderNo":"ORD-CB-001","status":"SHIPPED"}'
```

Missing tenant header (expect 400 `Tenant id is required`):

```bash
curl -sS -i -X POST http://127.0.0.1:8112/callbacks/baison/status \
  -H 'Content-Type: application/json' \
  -H "X-Baison-Timestamp: $(date +%s)" \
  -H 'X-Baison-Sign: sha256=0000000000000000000000000000000000000000000000000000000000000000' \
  -d '{"orderNo":"ORD-CB-001","status":"SHIPPED"}'
```

Valid signature (expect 200 `{"code":"0","msg":"success"}`; replaying identical
body/timestamp is idempotent and should be ignored rather than duplicated):

```bash
BODY='{"orderNo":"ORD-CB-001","status":"SHIPPED"}'
TS=$(date +%s)
SIG=$(python3 - "$BODY" "$TS" <<'PY'
import hashlib, hmac, os, sys
body, ts = sys.argv[1], sys.argv[2]
secret = os.environ["CE_INTEGRATION_CALLBACK_SECRET"].encode()
print(hmac.new(secret, f"{ts}.{body}".encode(), hashlib.sha256).hexdigest())
PY
)

curl -sS -i -X POST http://127.0.0.1:8112/callbacks/baison/status \
  -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' \
  -H "X-Baison-Timestamp: $TS" \
  -H "X-Baison-Sign: sha256=$SIG" \
  -d "$BODY" | tee /tmp/ce-callback-valid.out

# Inspect idempotency/audit/outbox tables:
mysql -h 127.0.0.1 -P 3307 -u "$MYSQL_USER" -p"$MYSQL_PASSWORD" integration_runtime \
  -e "SELECT tenant_id, vendor, biz_key, outcome FROM integration_callbacks ORDER BY id DESC LIMIT 5;"
```

Do not test only the old `/callbacks/sf/route` or `/callbacks/wechat/notify`
controllers unless that slice has been hardened; legacy stub controllers may still
return 200 on an invalid signature in older checkouts.

## 12. Management Policy Release Endpoints

The policy release controller exposed by `configuration-service` uses the path
`/api/v1/policy-releases`. When `management-runtime` wires the configuration
controllers, use `http://127.0.0.1:8113`; to test against the legacy
configuration service container, use `http://127.0.0.1:8099`. Set one base URL:

```bash
MGMT_BASE=http://127.0.0.1:8113
# fallback if management-runtime does not expose the controller yet:
# MGMT_BASE=http://127.0.0.1:8099
```

Draft -> validate -> approve (separate actor) -> prepare -> activate:

```bash
DRAFT=$(curl -sS -X POST "$MGMT_BASE/api/v1/policy-releases" \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' \
  -d '{
    "tenantId":"maison-a","maisonId":"maison-a",
    "contentJson":"{\"checkout\":{\"maxLines\":20,\"currency\":\"CNY\"}}",
    "actor":"alice"
  }')
echo "$DRAFT"
RELEASE_NO=$(python3 -c 'import json,sys; print(json.loads(sys.argv[1])["data"]["releaseNo"])' "$DRAFT")

curl -sS -X POST "$MGMT_BASE/api/v1/policy-releases/$RELEASE_NO/validate" \
  -H "Authorization: Bearer $APPROVER_TOKEN" -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' -d '{"actor":"bob"}'

# Separation of duties: the creator approving their own draft must fail (403).
curl -sS -i -X POST "$MGMT_BASE/api/v1/policy-releases/$RELEASE_NO/approve" \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' -d '{"actor":"alice","comment":"self-approval attempt"}'

# Independent approver succeeds:
curl -sS -X POST "$MGMT_BASE/api/v1/policy-releases/$RELEASE_NO/approve" \
  -H "Authorization: Bearer $APPROVER_TOKEN" -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' -d '{"actor":"bob","comment":"approved"}'

curl -sS -X POST "$MGMT_BASE/api/v1/policy-releases/$RELEASE_NO/prepare" \
  -H "Authorization: Bearer $APPROVER_TOKEN" -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' -d '{"actor":"bob"}'

ACTIVATED=$(curl -sS -X POST "$MGMT_BASE/api/v1/policy-releases/$RELEASE_NO/activate" \
  -H "Authorization: Bearer $APPROVER_TOKEN" -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' -d '{"actor":"bob"}')
echo "$ACTIVATED"
```

Verify active release, signed manifest, audit trail, and rollback (rollback
creates a new draft/release rather than rewriting history):

```bash
curl -sS "$MGMT_BASE/api/v1/policy-releases/active?tenantId=maison-a&maisonId=maison-a" \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'X-CE-Tenant-Id: maison-a'

curl -sS "$MGMT_BASE/api/v1/policy-releases/$RELEASE_NO/verify?tenantId=maison-a&maisonId=maison-a" \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'X-CE-Tenant-Id: maison-a'

curl -sS "$MGMT_BASE/api/v1/policy-releases/$RELEASE_NO/audit" \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'X-CE-Tenant-Id: maison-a'

# Rollback expects an independent actor and creates a new derived release:
curl -sS -X POST "$MGMT_BASE/api/v1/policy-releases/$RELEASE_NO/rollback" \
  -H "Authorization: Bearer $APPROVER_TOKEN" -H 'Content-Type: application/json' \
  -H 'X-CE-Tenant-Id: maison-a' \
  -d '{"targetReleaseNo":"'"$RELEASE_NO"'","tenantId":"maison-a","maisonId":"maison-a","actor":"bob"}'
```

Expected behavior:

- `activate` fails if `CE_POLICY_SIGNING_SECRET` is missing (signing secret is
  required) and returns a signed manifest JSON/signature; `/verify` reports
  `valid:true` while active/unexpired and `false` after revoke/expiry.
- `approve` with the same actor as `createdBy` returns 403 separation-of-duties
  error.
- The controller currently reads `actor` from the request body (first slice
  behavior). In a full management gateway deployment, identity should come from
  the verified JWT; pass the Bearer token as shown anyway so the request works
  once the management auth filter is wired.
- If `MGMT_BASE` returns 404, check the startup logs/mappings for the controller
  base path and use `configuration-service` on `8099` as the fallback for this
  slice; record the management-runtime wiring gap if it is absent.

## 12.5 External Integrations & Postman

Postman collection, Vault/SIEM mock servers, Kong gateway config, signed gateway
headers, PSP RSA verification and RabbitMQ ACL verification are documented in:

- `docs/archi/EXTERNAL_INTEGRATION_LOCAL_GUIDE.md`
- `docs/archi/postman/CE-Local-Verification.postman_collection.json`
- `scripts/mock-vault-kv.py`, `scripts/mock-siem-collector.py`, `scripts/sign-gateway-headers.py`

## 13. Logs and Evidence

```bash
# Compose logs:
$COMPOSE -f deploy/docker-compose.infra.yml logs -f mysql rabbitmq keycloak
$COMPOSE -f deploy/docker-compose.apps.yml logs -f \
  admin-bff-service commerce-runtime commerce-runtime-worker \
  payment-runtime payment-runtime-worker \
  integration-runtime integration-runtime-worker \
  management-runtime management-runtime-worker

# JAR logs:
tail -f /tmp/ce-admin-bff.log /tmp/ce-commerce-runtime-api.log /tmp/ce-commerce-runtime-worker.log
tail -f /tmp/ce-integration-runtime-api.log /tmp/ce-payment-runtime-api.log /tmp/ce-management-runtime-api.log

# Useful rejection evidence:
grep -iE "JWT authentication failed|Tenant scope|TENANT_SCOPE|Callback signature|Separation of duties|Rejected" /tmp/ce-*.log
```

Save command outputs, HTTP status codes, and relevant DB rows as evidence. Do not
paste real credentials or tokens into reports.

## 14. Cleanup

```bash
# Stop JARs started from this shell/terminal (adjust PIDs as needed):
pkill -f 'admin-bff-service-0.1.0-SNAPSHOT.jar' || true
pkill -f 'commerce-runtime-0.1.0-SNAPSHOT.jar' || true
pkill -f 'payment-runtime-0.1.0-SNAPSHOT.jar' || true
pkill -f 'integration-runtime-0.1.0-SNAPSHOT.jar' || true
pkill -f 'management-runtime-0.1.0-SNAPSHOT.jar' || true

# Stop containers:
make stop-apps || true
$COMPOSE -f deploy/docker-compose.apps.yml down || true
make stop-infra || true
$COMPOSE -f deploy/docker-compose.infra.yml down

# Optional: remove local volumes/data (local only; destructive):
# $COMPOSE -f deploy/docker-compose.infra.yml down -v

# Optional: remove local env file (it is gitignored, never commit it):
# rm deploy/.env
```

## 15. Troubleshooting

**Port already in use (`bind: address already in use`)**

```bash
lsof -nP -iTCP:3307 -iTCP:6382 -iTCP:8104 -iTCP:8110 -iTCP:8111 -iTCP:8112 -iTCP:8113 -sTCP:LISTEN
```

Stop the conflicting process or change the host-side port in a local override
file; keep container-internal ports unchanged. Remember infra ports are bound to
`127.0.0.1`; an access failure from another machine is expected.

**MySQL init did not create the runtime databases**

`deploy/db-migrations/init/00-create-databases.sql` only runs on a fresh MySQL
volume. Either create `commerce_runtime`, `payment_runtime`, `integration_runtime`,
and `management_runtime` manually as `commerce`, or reset the local volume with
`down -v`.

**Admin dev login returns `success:false` / 401**

- Start `admin-bff-service` with profile `dev` (or `local`/`test`) and the DB on
  port `3307` (`SPRING_DATASOURCE_URL` override when running the JAR outside
  Compose).
- Ensure `CE_AUTH_HMAC_SECRET` is identical on the server and in the mint command
  and is at least 32 bytes.
- Ensure `X-CE-Tenant-Id` is a valid scope (`^[A-Za-z0-9._-]{1,64}$`).
- For minted tokens, keep `KEYCLOAK_ISSUER` empty for local HS256 or mint with
  the matching issuer; match `--audience admin-bff` with `CE_ADMIN_AUDIENCE`.

**Commerce order API returns 401/403**

- `401`: token signature secret mismatch (`CE_IDENTITY_HMAC_SECRET` vs
  `CE_AUTH_HMAC_SECRET`), wrong audience (`CE_IDENTITY_AUDIENCE=commerce-api`),
  expired token, missing `kind=SERVICE`, or `KEYCLOAK_ISSUER` mismatch.
- `403 TENANT_SCOPE_REQUIRED`: missing `X-CE-Tenant-Id` under
  `CE_OWNERSHIP_MODE=enforce`.
- `403 SERVICE`: token missing scope `order:write` or not `kind=SERVICE`.
- `403 TENANT_MISMATCH`: `X-CE-Tenant-Id` differs from the `tenant` claim.

**Integration callback returns 403 unexpectedly**

- Signature must be computed over `timestamp + "." + rawBody` with the exact raw
  body bytes; timestamp must be within 300 seconds (epoch seconds or ms).
- Header must be `X-Baison-Sign: sha256=<64 hex chars>` (prefix optional) and
  `X-Baison-Timestamp` must be present.
- `CE_INTEGRATION_CALLBACK_SECRET` must match between server and signing snippet;
  when verification is enabled with no secret, the handler fails closed.
- `X-CE-Tenant-Id` must be a valid tenant id (missing tenant yields 400).

**Podman notes**

- Use `podman compose ...` (or `podman-compose`); the Makefile targets are wired
  to `docker-compose`.
- On SELinux hosts, bind-mounted config files may need `:z` labels or an
  appropriate volume relabel; on macOS rootless Podman ports above 1024 (all
  ports in this repo) need no special privileges.
- `podman compose` may require installing a Compose provider; if unavailable,
  run the JAR-based path and use Podman only for infrastructure.

**Helm chart static checks (no cluster required)**

```bash
python3 - <<'PY'
import yaml, glob
for f in ['deploy/helm/commerce-engine/values.yaml',
          'deploy/helm/commerce-engine/Chart.yaml'] + sorted(glob.glob('deploy/istio/authorization-policies/*.yaml')):
    yaml.safe_load(open(f))
    print('OK', f)
PY
# If helm is installed:
# helm template commerce-engine deploy/helm/commerce-engine >/tmp/ce-helm-rendered.yaml
```

## 14. Platform Optimization Local Verification (H2 Stack)

The platform optimization work packages add server-backed workspaces, scoped config,
PDP, trusted quotes/orders, continuity, payment intents with controlled PSP simulation,
connector governance and unified trace. All can be verified without Docker/MySQL by
using the bundled H2 stack.

### 14.1 One-command local H2 stack

```bash
export JAVA_HOME="$PWD/.jdks/jdk-17.0.14+7/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
./mvnw -q package -Dmaven.test.skip=true -Djacoco.skip=true
scripts/run-local-h2-verify.sh start
# logs: /tmp/ce-verify/{commerce,payment,integration,management,admin}.log
```

`scripts/run-local-h2-verify.sh` sets `CE_SYNTHETIC_ENABLED=true`, enables the quote,
payment and integration simulators for local verification only, wires
`CE_MANAGEMENT_URL` (commerce → management policy snapshot), `CE_COMMERCE_URL`
(payment → commerce quote verification/trace), and shares `CE_AUTH_HMAC_SECRET`
between admin-bff, management, commerce and payment so workspace session tokens can be
verified. Stop with `scripts/run-local-h2-verify.sh stop`.

### 14.2 Verify synthetic seed idempotency

```bash
python3 scripts/synthetic-seed.py --check-idempotent
# optional fresh H2 restart + reseed:
python3 scripts/synthetic-seed.py --reset --check-idempotent
```

Expected seed: 3 workspaces (Richemont Group + Cartier Maison + VCA), 2 Maisons with 3
channels, 6 capability rows per workspace, active policy releases for `maison-a`/`maison-b`,
6 price book SKUs, 8 connector landscape rows (including 2 OMS + Payment Runtime owned
connectors), synthetic-only marker enforced, and one of two OMS bindings per Maison.
`CE_ENV=prod` is rejected.

### 14.3 Frontend dev server and real-browser smoke

```bash
cd admin-console
npm install
npm run dev -- --host 127.0.0.1   # routes /api/v1/* through Vite proxy to 8110-8113
# in another shell, with stack + Vite running:
node scripts/run-ui-smoke.mjs      # Playwright Chromium headless; CHROME_PATH override supported
```

The UI smoke covers: dev login, server-authoritative workspace switch to `maison-cartier`
(token tenant changes to `maison-a`), capability/config pages, policy simulate + draft +
self-approval rejection, integration landscape + typed timeout availability + OMS switch,
sales quote → order → payment UNKNOWN → query success → continuity pending/recovery, trace
query + technical details, 403 does not log out, EN/zh switch, 1440/1366/1280/1024
viewports and logout.

### 14.4 Default-off flags for non-local environments

New flags default to `false` in runtime YAML, Helm values and `.env.example`:
`CE_SYNTHETIC_ENABLED`, `CE_QUOTE_ENFORCE`, `CE_PAYMENT_SIMULATOR_ALLOWED`,
`CE_INTEGRATION_SIMULATOR_ALLOWED`. `CE_PAYMENT_INTENT_REQUIRE_BINDING` defaults `true`
in the payment runtime to block the legacy direct payment creation path. Enable only in
non-production validation environments; see `docs/development/DECISIONS.md` D-12..D-18.

### 14.5 New API paths and gateway routes

- Management (`8113` local): `/api/v1/workspaces`, `/api/v1/config/effective`,
  `/api/v1/policy-decisions/*`, `/api/v1/policy-releases/*`
- Commerce (`8110` local): `/api/v1/quotes`, `/api/v1/price-book`, `/api/v1/orders`,
  `/api/v1/continuity/*`, `/api/v1/traces`
- Payment (`8111` local): `/api/v1/payment-intents/*`, `/api/v1/payments/*`
- Integration (`8112` local): `/api/v1/integrations/*`, `/api/v1/inventory/availability`

`deploy/kong/kong.yml` documents matching edge routes. Production ingress must inject
the verified tenant/workspace headers after JWT validation (entities/plugins performing
this are target-environment configuration).
