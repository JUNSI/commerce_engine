# Local DR / Backup & Key Rotation Drill (D-07)

Run: `bash scripts/dr-drill-local.sh` (uses alternate local ports 8204/8210-8213 and file-backed H2 in `/tmp/ce-dr-drill`; it does not disturb the default 8104/8110-8113 stack).

## What is really verified locally

1. File-backed H2 databases for commerce/payment/integration/management are started and seeded via real HTTP APIs (consent record + feature flag override).
2. Stack is stopped cleanly; H2 database files are copied to a backup directory with `SHA256SUMS`.
3. Database files are deleted and restored from backup, then the stack restarts from the restored files.
4. Verification logs in again and reads the persisted consent record and feature-flag evaluation, and probes `/actuator/health` on all four runtimes.
5. Key rotation checks execute `PiiCryptoTest` (AES-GCM dual-key decrypt/rotate + tokenization) and `WorkloadIdentityTest` (old/new secret rotation + replay rejection).

Report: `/tmp/ce-dr-drill-report.json` (path configurable via `CE_DR_DRILL_REPORT`).

## Not claimed locally (stays under E-02 BLOCKED)

- Real MySQL managed failover, Kubernetes multi-replica pod kill / node drain, Chaos Mesh network faults, Vault/KMS live rotation, and cross-region DR switchover require a staging cluster and real credentials. Those are not fabricated here; see `docs/operations/HA_AND_BACKUP_RESTORE_RUNBOOK.md` and `docs/operations/MULTI_CLUSTER_DR_AND_SECRET_ROTATION.md`.

This local drill is the executable rehearsal of backup/restore + key rotation; staging execution remains an E-02 release-gate item.
