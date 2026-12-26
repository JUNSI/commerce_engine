# Runtime SLO & Observability Runbook

- **Scope**: active Runtime architecture (Admin BFF + 4 Runtime domains), default Kubernetes/Compose deployment.
- **Artifacts**:
  - Metrics exposure: `platform/common-web` Actuator + Micrometer Prometheus registry, configured in every Runtime and Admin BFF (`/actuator/prometheus`, `/actuator/health/liveness|readiness`).
  - Messaging gauges: `platform/common-event/.../metrics/PlatformMessagingMetrics.java` (`outbox`, `dlq`, `inbox`).
  - RabbitMQ gauges: `services/admin-bff-service/.../metrics/RabbitQueueMetrics.java`.
  - Alert rules: `deploy/prometheus/alerts/commerce-engine-slo.rules.yml`.
  - Grafana dashboard: `deploy/grafana/dashboards/commerce-engine-runtime-slo.json` (provisioned under folder **Commerce Engine**).
  - Prometheus scrape config: `deploy/prometheus/prometheus.yml` (`commerce-engine-active-runtimes` job).

## SLI / SLO & Alert Thresholds

| SLI | PromQL / metric source | SLO target | Warning (page review) | Critical |
|---|---|---|---|---|
| API availability (shares of non-5xx) | `http_server_requests_seconds_count` (`status=~"5.."`) | 5xx ratio <= 1% over 5m | 5xx ratio > 1% for 10m | > 5% for 5m |
| API latency | `histogram_quantile(0.95, sum by (le, application) (rate(http_server_requests_seconds_bucket{uri!~"/actuator.*"}[5m])))` | P95 <= 500ms | P95 > 500ms for 10m | P95 > 1s for 5m |
| Outbox backlog | `ce_outbox_pending_events` | pending <= 100, oldest age <= 120s | pending > 100 for 10m / oldest age > 120s | pending > 1000 for 5m / oldest age > 600s |
| DLQ | `ce_dlq_unresolved_events`, `ce_rabbitmq_dlq_messages` | 0 unresolved | unresolved > 0 for 5m | unresolved > 10 for 5m |
| Queue latency / inbox lag | `ce_inbox_oldest_pending_age_seconds`, `ce_inbox_pending_events` | oldest pending <= 60s | lag > 60s for 5m | lag > 300s for 5m |
| Queue depth | `ce_rabbitmq_queue_messages`, `ce_rabbitmq_queue_consumers` | core queue depth <= 500, consumers >= 1 | queue > 500 for 10m | DLQ non-empty or target down |
| DB connection pool | `hikaricp_connections_active / max`, `hikaricp_connections_pending`, `hikaricp_connections_timeout_total` | utilization <= 85%, pending 0, no timeouts | utilization > 85% for 10m or pending > 0 for 5m | any connection timeout increase in 5m |
| Scrape/target health | `up{job="commerce-engine-active-runtimes"}` | all 5 targets up | — | down > 2m |
| External spoke transport | `ce_spoke_requests_total{outcome}`, `ce_spoke_circuit_open_total` | failure ratio <= 20%, no circuit open | failure ratio > 20% for 5m | circuit open event in 5m |

All thresholds are defined in `deploy/prometheus/alerts/commerce-engine-slo.rules.yml`; Grafana panels use the same warning/critical colors.

## Exported Metric Names

- HTTP (auto): `http_server_requests_seconds_bucket`, `http_server_requests_seconds_count` with `application`, `uri`, `method`, `status`, `outcome` labels; histogram buckets enabled in config (`100ms,250ms,500ms,1s,2s,5s`).
- Messaging (custom):
  - `ce_outbox_pending_events{application}`
  - `ce_outbox_oldest_pending_age_seconds{application}`
  - `ce_dlq_unresolved_events{application}`
  - `ce_inbox_pending_events{application}`
  - `ce_inbox_oldest_pending_age_seconds{application}`
- RabbitMQ (Admin BFF scrape-time cache, 10s TTL):
  - `ce_rabbitmq_queue_messages{application,queue}`
  - `ce_rabbitmq_queue_consumers{application,queue}`
  - `ce_rabbitmq_dlq_messages{application,queue}`
- HikariCP (auto): `hikaricp_connections_active`, `hikaricp_connections_max`, `hikaricp_connections_pending`, `hikaricp_connections_timeout_total` with `application`/`pool` tags.
- JVM/process (auto by Actuator/Micrometer): standard `jvm_*`, `process_*`, `system_*`.

## Local / Deployment Wiring

1. Every Runtime API exposes `/actuator/health/liveness`, `/actuator/health/readiness` and `/actuator/prometheus` (workers stay non-HTTP with heartbeat probes).
2. Helm Deployment pods carry `prometheus.io/scrape: "true"` and `/actuator/prometheus` annotations; legacy disabled services are not scraped by default.
3. Docker Compose infra mounts:
   - `deploy/prometheus/prometheus.yml` and `deploy/prometheus/alerts/` into Prometheus;
   - `deploy/grafana/provisioning` and `deploy/grafana/dashboards` into Grafana.
4. In Kubernetes, use the same PromQL rules/dashboard JSON; configure Prometheus with pod service discovery or scrape annotations and point Grafana at Prometheus (`uid: prometheus`).

## Verification Checklist

- [ ] `curl http://<runtime>:<port>/actuator/prometheus | grep -E 'http_server_requests_seconds_bucket|ce_outbox_pending_events|hikaricp_connections_active'`
- [ ] `curl -sf http://<runtime>:<port>/actuator/health/liveness` and `/actuator/health/readiness` return `UP`.
- [ ] Prometheus `Status -> Rules` loads the `commerce-engine-runtime-slo` group (18 rules).
- [ ] Grafana folder **Commerce Engine** shows **Commerce Engine — Runtime SLO** with 11 panels and `Runtime Targets Up == 1`.
- [ ] Simulate a stuck outbox row / unresolved DLQ row in a non-prod DB; confirm gauge rises and alert fires after `for` duration; resolve row and confirm recovery.
- [ ] Confirm legacy/conditional modules remain hidden by default (`CE_ADMIN_MODULES_*` false) and do not create 503 navigation entries.

## Triage Notes

- **API P95 / 5xx**: check `Application` tag, slow URI panel, downstream calls (InternalHttpClient circuit), database pool saturation, recent rollout. Rollback via Helm values/image tag or feature flags.
- **Outbox backlog**: verify worker replicas/heartbeat, RabbitMQ connectivity, `publisher confirm` failures in logs, and `ce.outbox.relay.enabled` on worker profile. Never bypass outbox with direct synchronous writes.
- **DLQ / inbox lag**: inspect `dead_letter_events`, consumer logs, and Admin Console `/av/adapters` / DLQ views; replay after fix. Inbox idempotency table prevents duplicate application.
- **DB pool saturation**: inspect slow queries/locks, Hikari pending count, and pool max size; scale API replicas or fix long transactions before raising pool blindly.
- **Scrape target down**: check pod readiness/startup probes, `CE_*_ROLE` profile, network policy, and actuator exposure; worker pods are intentionally not scrape targets.
