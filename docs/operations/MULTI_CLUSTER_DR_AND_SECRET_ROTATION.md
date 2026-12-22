# Multi-Cluster DR & Secret Rotation (P2-5)

## Multi-Cluster DR

- **Topology (recommended)**: active-passive per region with async MySQL replication/cross-region backup replication, RabbitMQ definitions exported/imported, Redis cache rebuilt (non-authoritative), GitOps repo as source of truth for both clusters.
- **Traffic**: global DNS/GSLB or Istio `Gateway` with health-based failover to passive region; passive clusters keep Runtime Workers scaled to 0 (or 1 with outbox relay disabled) to avoid split-brain consumption until promoted.
- **Promotion runbook**:
  1. Declare DR event; freeze writes in primary (if reachable) or fence primary network.
  2. Promote MySQL replica (or restore latest encrypted backup) per runbook `HA_AND_BACKUP_RESTORE_RUNBOOK.md`.
  3. Ensure Worker outbox relay/health probe locks are exclusive (ShedLock table unique in promoted DB; verify no overlap with old primary).
  4. Apply Argo CD `prod-dr` Application / sync values; verify migrations (already applied or run Job).
  5. Run smoke, check SLO dashboard, switch DNS/gateway traffic, monitor alerts 30m.
  6. After recovery, rebuild old primary as new replica; reconcile data and re-enable replication.
- **Targets**: RPO <= 15 minutes (continuous binlog + cross-region backup replication), RTO <= 60 minutes (DNS + DB promotion + runtime sync).

## Secret Rotation

All sensitive env vars map through `global.existingSecret` / `global.sensitiveEnv` in `deploy/helm/commerce-engine/values.yaml`. Rotation flow:

1. **Prepare new version** in secret manager (Vault/KMS/SealedSecrets): create new keys or new Secret `commerce-engine-secrets-v2`; never commit plaintext to Git.
2. **Dual-accept window** for JWT/HMAC/callback secrets:
   - JWTs: publish new `CE_AUTH_HMAC_SECRET` / `CE_IDENTITY_HMAC_SECRET` to consumers and verifiers with a grace window (or JWKS rotation via `KEYCLOAK_JWKS_URL`); avoid long overlap > 2x token TTL.
   - Internal service token: rotate `CE_INTERNAL_SERVICE_TOKEN` together on Admin BFF and Integration Runtime; health check before removing old token.
   - Callback secrets: rotate PSP/OMS side first or accept both signatures during window.
3. **Rolling restart**: `kubectl rollout restart deployment/<name>` or Argo sync; verify `/actuator/health/readiness` and smoke.
4. **Revoke old version** after max token TTL / confirmation; audit in `admin_audit_logs`/SIEM.
5. **Rollback**: keep previous Secret version immutable; revert `existingSecret` name/values commit or point back to previous keys; no DB schema change.

Checklist: secrets never in Helm values defaults for production; pods use `secretKeyRef`; rotation exercised in staging at least once per quarter; emergency revocation runbook tested.
