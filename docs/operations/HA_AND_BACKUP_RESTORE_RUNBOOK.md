# Runtime HA, Backup & Restore Runbook (P2-3)

- **Scope**: MySQL (4 Runtime schemas + Admin BFF), RabbitMQ, Redis, and Kubernetes runtime topology.
- **Tooling**: `deploy/scripts/backup-runtime-data.sh`, `deploy/scripts/restore-runtime-db.sh`, Helm PDB/HPA/topology spread, `deploy/helm/commerce-engine/templates/migration-job.yaml`.

## HA Topology Baseline

- **MySQL**: managed MySQL 8.0 primary + synchronous/async replica (MGR or cloud multi-AZ). Each runtime owns its schema; least-privilege `commerce` user has only DML on own schema; Flyway migration Job uses dedicated migration credential/Secret. Export `existingSecret=commerce-engine-*-secrets` with `mysql-password`.
- **RabbitMQ**: 3-node cluster behind Service/LoadBalancer; quorum queues for critical queues; publisher confirms enabled; DLX/DLQ configured (`deploy/rabbitmq/rabbitmq.conf`).
- **Redis**: managed Redis with replica + persistence (AOF everysec + RDB snapshot); used for quota/cache/permission snapshots only, never sole source of truth.
- **Kubernetes**: 4 Runtime APIs + 4 Workers at replicas >= 2, spread across nodes (`topologySpreadConstraints`), PDB minAvailable=1, HPA CPU/memory + optional KEDA queue/outbox scaling. API pods `maxUnavailable=0` rolling updates, graceful shutdown (`terminationGracePeriodSeconds=45`, preStop drain).

## Backup

1. Run `deploy/scripts/backup-runtime-data.sh /secure/backups/<timestamp>` with `MYSQL_PWD`, optional `RABBITMQ_MANAGEMENT_URL`/`RABBITMQ_USER`/`RABBITMQ_PASSWORD`, optional `REDIS_HOST`/`REDIS_PORT`/`REDIS_PASSWORD`.
2. Backups include `mysqldump --single-transaction --routines --triggers` per database, RabbitMQ definitions JSON, and optional Redis SAVE; `SHA256SUMS` is generated.
3. Encrypt (`age`/`gpg`/KMS) and replicate off-host/off-AZ. Suggested policy: hourly incremental binlog/CDC, daily logical dump, 14 daily + 8 weekly retention; quarterly restore drill.
4. Keep Flyway schema history in each dump; migrations are additive/idempotent and never rolled back in-place.

## Restore / DR Drill

1. Declare incident, enable maintenance/read-only gateway route, stop Workers/APIs or scale to zero for the affected runtime (least blast radius: one schema at a time).
2. Create clean MySQL database with least-privilege grants.
3. `MYSQL_PWD=... deploy/scripts/restore-runtime-db.sh <db> <backup.sql.gz> --confirm`.
4. Restore RabbitMQ definitions (`rabbitmqctl import_definitions` / Management API) if broker state was lost; replay DLQ only after Schema/API compatibility check.
5. Start Runtime with `ce.db.migration.enabled=false`, verify `/actuator/health/liveness|readiness`, run `make harness-check` and transaction smoke (`scripts/run-local-h2-verify.sh` is local only; run production smoke via gateway).
6. Confirm SLO dashboard recovery (`ce_outbox_pending_events`, `ce_dlq_unresolved_events`, `ce_inbox_oldest_pending_age_seconds`, API P95/5xx).
7. Record actual **RPO/RTO** in incident log and compare with targets (suggested: RPO <= 15m with binlog, RTO <= 60m per runtime schema).

> This document defines the drill procedure; actual cluster drill execution requires staging/prod infrastructure and approval.
