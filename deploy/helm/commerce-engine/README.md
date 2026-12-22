# Commerce Engine Helm Chart

## Production prerequisites

1. Create the runtime secrets Secret (default name `commerce-engine-secrets`) with keys:
   - `mysql-password`
   - `auth-hmac-secret`
   - `identity-hmac-secret`
   - `internal-service-token`
   - `integration-callback-secret`
   - `policy-signing-secret`
   - `policy-signing-private-key`
   - `admin-dev-password`
   - `rabbitmq-password`
   You can override the name via `global.existingSecret` and `mysql.existingSecret`.
2. Override all image tags with immutable semver/digest values; the chart default
   `0.1.0-SNAPSHOT` is only for local verification.
3. Keep `migrations.enabled=true`; pre-install/pre-upgrade hook Jobs run Flyway per
   runtime database before API/Worker pods start (`CE_DB_MIGRATION_ENABLED=false`
   is injected into runtime pods).
4. Provide external managed MySQL/RabbitMQ/Redis HA endpoints (chart does not
   bundle production HA databases).
5. Confirm `admin-bff-service` port `8104` matches `SERVICE_*` URLs and the
   integration audit URL `CE_INTEGRATION_AUDIT_ADMIN_URL`.
