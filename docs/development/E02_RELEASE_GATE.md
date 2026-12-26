# E-02 Release Gate & Sandbox Certification Checklist

- **Status**: BLOCKED for real external sandbox/staging certification (no vendor credentials or staging cluster on this workstation). Automated local gate: `node scripts/release-gate.mjs` → `/tmp/e02-release-gate.json`.
- **Do not fake PASS**: all local verification uses protocol mock (`scripts/mock-external-services.mjs`) + H2 stack. Real credential/staging evidence must be attached by the responsible owner before production rollout.

## Provider checklist (requires non-secret credential refs + endpoints)

| Provider | Required config (references only, never raw secrets) | Local evidence | Real sandbox |
|---|---|---|---|
| OMS (SAP/Baozun/Baison/custom) | `CE_SPOKES_OMS_ENDPOINT`, `CE_SPOKES_OMS_CREDENTIAL_REF` | contract mock 37/37 checks + adapter mapping tests | BLOCKED |
| PSP (Alipay/WeChat/UnionPay) | `CE_SPOKES_PSP_ENDPOINT`, `CE_SPOKES_PSP_CREDENTIAL_REF` | PSP live transport/refund/query/recon mock | BLOCKED |
| CRM / Risk | `CE_SPOKES_CRM_ENDPOINT/REF`, `CE_SPOKES_ANTIFRAUD_*` | identity/360/consent/stale/SLA mock | BLOCKED |
| Fapiao (OMS/XForce) | `CE_SPOKES_FAPIAO_ENDPOINT/REF` | lifecycle/callback/red-flush/reissue mock | BLOCKED |
| Carrier | `CE_SPOKES_CARRIER_ENDPOINT/REF` | address/rates/label/pickup/tracking callback/anomaly mock | BLOCKED |
| OCP/BTQ | `CE_SPOKES_OCP_ENDPOINT/REF` | incremental/backfill/conflict/checkpoint mock | BLOCKED |
| Marketplace2 | `CE_SPOKES_MARKETPLACE2_ENDPOINT/REF` | read-only orders/after-sales/settlement mirror mock | BLOCKED |
| IdP/Keycloak/MyAccess | `KEYCLOAK_ISSUER`, `KEYCLOAK_JWKS_URL`, `CE_MYACCESS_WEBHOOK_SECRET` | mock IdP OIDC/OIDC refresh/SCIM mock | BLOCKED |
| Staging cluster / DR | `KUBECONFIG`, `CE_STAGING_NAMESPACE` | local file-H2 backup/restore + key rotation drill (`scripts/dr-drill-local.sh`) | BLOCKED |

## Release gate steps before production

1. Attach sandbox contract reports per provider (or explicit waiver with owner/date) and production credential refs in Secret Manager (never in Git).
2. Run real staging smoke: enable flags by tenant/Maison canary (`ce.feature-flags`), verify kill switch turns capability off immediately.
3. Execute rollback drill: previously validated locally via file-H2 backup/restore (`/tmp/ce-dr-drill-report.json`), policy rollback and mapping rollback checks; attach staging multi-replica/MySQL/RabbitMQ evidence.
4. Verify SLO/alert routing (`deploy/prometheus/alerts/commerce-engine-slo.rules.yml`), runbooks, on-call contacts, reconciliation/exception workbench and manual takeover paths.
5. Sign the release checklist with business owner + security + SRE; record remaining risks in `DECISIONS.md`.


## Console OIDC browser redirect note

The admin console Login page supports the OIDC authorization-code + PKCE flow by redirecting to the configured IdP authorization endpoint and handling `code`/`state` on `/login` via `POST /admin/api/v1/auth/oidc/callback`. For browser SSO in a real environment set `CE_ADMIN_OIDC_REDIRECT_URI` to the console callback URL (for example `https://<console-host>/login`); the local API verification script may keep the admin-bff callback URL because it exercises the callback endpoint directly.
