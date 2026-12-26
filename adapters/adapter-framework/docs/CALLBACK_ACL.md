# Integration Callback & Event ACL Notes (G-D2 / G-D3)

This document records the callback verification contract and the RabbitMQ ACL requirements that
must be applied in deployment configuration. `deploy/` files are intentionally not modified here.

## Callback verification contract

- Feature toggle: `ce.integration.callback.verify.enabled`
  (env `CE_INTEGRATION_CALLBACK_VERIFY_ENABLED`, default `true`).
- Shared callback secret: `ce.integration.callback.secret`
  (env `CE_INTEGRATION_CALLBACK_SECRET`). **Fail-closed:** when verification is enabled and the
  secret is blank, every verification fails with `400/403`.
- Timestamp header: `X-Baison-Timestamp` (Unix epoch seconds, or milliseconds when the value is
  >= 10,000,000,000). The allowed clock skew is `ce.integration.callback.timestamp-window-seconds`
  (default 300 seconds / 5 minutes).
- Signature header: `X-Baison-Sign` = HMAC-SHA256(secret, `timestamp + "." + rawBody`) encoded as
  lowercase/uppercase hex. An optional `sha256=` prefix is accepted. Comparison is constant-time.
- Tenant header: `X-CE-Tenant-Id` (preferred) or `X-Tenant-Id`, format `[A-Za-z0-9._-]{1,64}`.
  Tenant is required for callbacks by default (`ce.integration.callback.tenant.enforce=true`).
- Callback processing rejects unverified payloads before JSON parsing, records a `REJECTED`
  audit row (tenant if valid, payload SHA-256) without outbox emission, and accepts verified
  payloads idempotently per `(tenant_id, vendor, biz_key, payload_hash)`.
- OMS Baozun currently has no callback controller; any callback added later must delegate to
  `CallbackHandler` (or use `CallbackSignatureVerifier`) rather than bypassing verification.

## Required RabbitMQ / event ACL (for deployment change)

The current compose configuration uses a single `commerce` user with `.*` permissions and empty
`topic_permissions`. Before production, replace it with least-privilege per-role users:

| Principal | Configure | Write | Read |
| --- | --- | --- | --- |
| `integration-runtime` | `^$` | `^domain\.events$` with routing keys `^integration\.` and approved outbound domains | its own queues `^integration\.` |
| `commerce-runtime` | `^$` | `^domain\.events$` with `^commerce\.` / approved domains | `^commerce\.` |
| `payment-runtime` | `^$` | `^domain\.events$` with `^payment\.` | `^payment\.` |
| other services | `^$` | only their declared event routing keys | only their own queue names |

Additional requirements:

- Do not grant `.*` configure/write/read or `.*` topic permissions to runtime users.
- Inbound events must verify source identity, schema/version, tenant and `revision`/aggregate
  version; reject or quarantine events whose `tenantid` / `sourceservice` extensions are missing or
  do not match the authorized producer.
- Outbound CloudEvents must retain mandatory `tenantid` and `sourceservice` extensions. Callback
  outbox rows persist `tenant_id`, `source_service`, `event_id` and `destination`; the relay must
  map these values (and reject events missing them) when publishing.
- Callback outbox routing keys use `integration.<vendor>.<eventType>`; grant only the approved
  vendor/event prefixes to the integration user.
- External connectors over private endpoints (or Solace if approved) require the same tenant/source
  validation and per-connection credentials; do not reuse the shared admin account.
