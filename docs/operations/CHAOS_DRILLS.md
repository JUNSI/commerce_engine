# Runtime Chaos Drills (P2-4)

Use only in a dedicated non-production namespace with approvals. Manifests live in `deploy/chaos/`; abort any experiment by deleting the Chaos Mesh resource (`kubectl delete -f ...`).

| Drill | Manifest / command | Expected behavior | Abort / rollback |
|---|---|---|---|
| Pod kill (Commerce API) | `deploy/chaos/pod-kill-commerce-runtime.yaml` | PDB + replica 2 keeps API serving; restarted pod becomes ready; in-flight requests retried by clients; no outbox loss | Delete PodChaos; scale remains >=2; verify `/actuator/health/readiness` |
| Admin BFF pod failure | `deploy/chaos/pod-kill-admin-bff.yaml` | Console sees brief 5xx/retry; no token/data corruption; other replica serves | Delete PodChaos |
| Downstream payment timeout | `deploy/chaos/network-delay-integration-to-payment.yaml` | Integration calls respect timeout/circuit breaker; availability returns typed `TIMEOUT/UNAVAILABLE` rather than fake result; no partial write | Delete NetworkChaos |
| Duplicate event consumption | Republish a CloudEvent twice to inbox queue | Inbox idempotency marks duplicate, side effect applied once (`consumed_events` unique constraint) | Stop publisher; inspect inbox outcome |
| DLQ replay | Route failed message to DLX, fix consumer, replay from Admin Console / `ops` runbook | DLQ unstable count returns to 0; audit records replay; business state consistent | Pause consumer, restore backup if corruption |
| DB failover | Managed MySQL primary failover in staging | Hikari reconnects; APIs recover after readiness; migration Job not rerun; verify no split-brain writes | Failback to original primary; restore from backup only if data loss |

Drill record template:
```
Date / Operator / Environment / Namespace / Git SHA / Experiment / Start-End / Detected alerts /
Metrics observed (P95, 5xx, outbox, DLQ, pool) / User impact / Follow-up actions / Rollback time
```

Current local validation (no Docker/Chaos Mesh): manifests are syntax-validated by `scripts/check_observability_and_platform_assets.py` and `bash -n` for backup scripts; actual chaos execution must be performed in a staging cluster.
