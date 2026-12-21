import { apiErrorMessage } from '@/utils/errors'

export type TraceStatus = 'success' | 'failure' | 'pending' | 'timeout' | 'unknown'

export const OUTCOME_TYPES = [
  'success',
  'failure',
  'stockout',
  'timeout',
  'pending',
  'pendingConfirmation',
  'paymentUnknown',
  'unknown',
] as const

export type OutcomeType = (typeof OUTCOME_TYPES)[number]

export function normalizeOutcomeType(value: unknown): OutcomeType {
  return typeof value === 'string' && (OUTCOME_TYPES as readonly string[]).includes(value)
    ? (value as OutcomeType)
    : 'unknown'
}

export function normalizeTraceStatus(value: unknown): TraceStatus {
  const status = typeof value === 'string' ? value.toLowerCase() : ''
  if (status === 'success' || status === 'failure' || status === 'pending' || status === 'timeout' || status === 'unknown') {
    return status
  }
  if (status === 'ok' || status === 'completed' || status === 'succeeded') return 'success'
  if (status === 'error' || status === 'failed' || status === 'rejected' || status === 'declined' || status === 'risk_unavailable') return 'failure'
  if (status === 'pending_review' || status === 'processing' || status === 'in_progress') return 'pending'
  return 'unknown'
}

export interface TraceMessageLike {
  message?: string | null
  messageCode?: string | null
  code?: string | null
  messageKey?: string | null
  params?: Record<string, unknown> | null
  messageParams?: Record<string, unknown> | null
}

const CODE_MAP: Record<string, string> = {
  TRACE_QUOTE_GENERATED: 'trace.messages.quoteGenerated',
  QUOTE_GENERATED: 'trace.messages.quoteGenerated',
  TRACE_INTENT_CREATED: 'trace.messages.intentCreated',
  PAYMENT_INTENT_CREATED: 'trace.messages.intentCreated',
  TRACE_ORDER_ACCEPTED: 'trace.messages.orderAccepted',
  TRACE_ORDER_ACCEPTED_DIRECT: 'trace.messages.orderDirect',
  TRACE_PAYMENT_SUCCEEDED: 'trace.messages.paymentSucceeded',
  TRACE_PAYMENT_UNKNOWN: 'trace.messages.paymentUnknown',
  TRACE_PAYMENT_TIMEOUT: 'trace.messages.paymentTimeout',
  TRACE_PAYMENT_DECLINED: 'trace.messages.paymentDeclined',
  TRACE_PAYMENT_QUERY_DECLINED: 'trace.messages.paymentQueryDeclined',
  TRACE_PAYMENT_STILL_UNKNOWN: 'trace.messages.paymentStillUnknown',
  TRACE_CONTINUITY_RECOVERED: 'trace.messages.continuityRecovered',
  TRACE_TRANSACTION_COMPLETED: 'trace.messages.transactionCompleted',
  TRACE_REFERENCE_NOT_FOUND: 'trace.messages.noTraceEventsFound',
  TRACE_PAYMENT_SETTLEMENT: 'trace.messages.paymentSettlement',
  TRACE_REFUND_SUCCEEDED: 'trace.messages.refundSucceeded',
  TRACE_REFUND_FAILED: 'trace.messages.refundFailed',
  TRACE_REFUND_PENDING: 'trace.messages.refundPending',
  TRACE_ORDER_PENDING_REVIEW: 'trace.messages.orderPendingReview',
  TRACE_ORDER_REJECTED: 'trace.messages.orderRejected',
  TRACE_ORDER_RISK_UNAVAILABLE: 'trace.messages.orderRiskUnavailable',
}

// Raw backend messages are stored as-is and translated at render time so a
// language switch re-evaluates every rule without re-querying.
const MESSAGE_RULES: Array<[RegExp, string]> = [
  [/Trusted quote generated/i, 'trace.messages.quoteGenerated'],
  [/Payment intent created and bound to quote/i, 'trace.messages.intentCreated'],
  [/Order accepted from trusted quote/i, 'trace.messages.orderAccepted'],
  [/Order accepted from direct input/i, 'trace.messages.orderDirect'],
  [/Payment succeeded/i, 'trace.messages.paymentSucceeded'],
  [/PSP response was lost/i, 'trace.messages.paymentUnknown'],
  [/PSP request timed out/i, 'trace.messages.paymentTimeout'],
  [/Payment was declined by the controlled PSP simulator/i, 'trace.messages.paymentDeclined'],
  [/Original PSP reference resolved as declined/i, 'trace.messages.paymentQueryDeclined'],
  [/Original PSP reference is still UNKNOWN/i, 'trace.messages.paymentStillUnknown'],
  [/Pending request status updated to RECOVERED/i, 'trace.messages.continuityRecovered'],
  [/Transaction completed successfully/i, 'trace.messages.transactionCompleted'],
  [/No trace events found for reference/i, 'trace.messages.noTraceEventsFound'],
  [/^OMS timeout$/i, 'trace.messages.omsTimeout'],
  [/Order pending risk review/i, 'trace.messages.orderPendingReview'],
  [/Order rejected by risk/i, 'trace.messages.orderRejected'],
  [/Order risk unavailable/i, 'trace.messages.orderRiskUnavailable'],
  [/Pending request status updated to RECOVERED/i, 'trace.messages.continuityRecovered'],
  [/Pending request status updated to CANCELLED/i, 'trace.messages.continuityCancelled'],
  [/Dependency timed out/i, 'trace.messages.continuityTimedOut'],
  [/RMA .* approved/i, 'trace.messages.rmaApproved'],
  [/RMA .* rejected/i, 'trace.messages.rmaRejected'],
  [/RMA .* closed/i, 'trace.messages.rmaClosed'],
  [/Refund query resolved status/i, 'trace.messages.refundQueryResolved'],
  [/Pending request status updated to PENDING_CONFIRMATION/i, 'trace.messages.continuityPending'],
]

function extractParams(raw: TraceMessageLike): Record<string, unknown> | undefined {
  const params = raw.messageParams || raw.params
  return params && typeof params === 'object' ? params : undefined
}

export function localizeTraceMessage(raw: TraceMessageLike | null | undefined, t: any): string {
  if (!raw) return ''
  const message = typeof raw.message === 'string' ? raw.message : ''
  const code = raw.messageCode || raw.messageKey || raw.code
  const params = extractParams(raw) || {}
  if (typeof code === 'string' && code) {
    const key = CODE_MAP[code.toUpperCase()]
    if (key) return t(key, { ...params, defaultValue: message || key })
  }
  for (const [pattern, key] of MESSAGE_RULES) {
    if (pattern.test(message)) return t(key, { ...params, defaultValue: message })
  }
  return message
}

const TRACE_ERROR_CODE_MAP: Record<string, string> = {
  INVALID_REQUEST: 'trace.referenceRequired',
  TRACE_REFERENCE_REQUIRED: 'trace.referenceRequired',
  TENANT_SCOPE_REQUIRED: 'errors.permissionDenied',
}

export function localizeTraceError(error: any, t: any): string {
  const code = error?.response?.data?.code
  if (typeof code === 'string' && TRACE_ERROR_CODE_MAP[code]) {
    return t(TRACE_ERROR_CODE_MAP[code])
  }
  const translated = apiErrorMessage(error, t, 'trace.queryFailed')
  return translated || t('trace.queryFailed')
}
