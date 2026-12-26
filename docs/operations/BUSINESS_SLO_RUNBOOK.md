# Business SLO & Alert Runbook (Gap Closure D-03)

Business counters are emitted as `ce_business_events_total{domain,outcome}` by runtime
services, alongside existing HTTP, outbox, inbox, DLQ and spoke metrics.

## inventory
Alert `BusinessInventoryReservationFailure`: check OMS spoke readiness/telemetry, retry the
reservation via `/api/v1/inventory/reservations/reserve` (same reservationNo/idempotency key),
or run `/admin/api/v1/reconciliation/run/inventory` and handle the work item.

## notification
Alert `BusinessNotificationFailure`: open Exception Center (`/admin/api/v1/exceptions`,
type `NOTIFICATION_FAILED`), verify provider health/consent, retry via
`/api/v1/notifications/ops/retry/{notificationNo}`.

## fapiao
Alert `BusinessFapiaoFailure`: confirm provider callback/response, retry the same fapiao
request idempotency key (`POST /api/v1/integrations/fapiao/requests/{requestNo}/retry`);
`ISSUED` is only set on provider confirmation.

## risk
Alert `BusinessHighRiskApprovalAnomaly`: inspect pending/review orders, risk provider
readiness and manual review SLA; use `GET /admin/api/v1/exceptions?type=HIGH_RISK_APPROVAL`.

Runbook validation: `scripts/check_runtime_governance_assets.py` validates alert names,
expressions and runbook links in `harness-check`.
