type Translate = any

interface ErrorRule {
  pattern: RegExp
  key: string
}

const RULES: ErrorRule[] = [
  { pattern: /separation of duties|creator cannot approve/i, key: 'errors.selfApproval' },
  { pattern: /group workspace cannot/i, key: 'errors.groupRestricted' },
  { pattern: /simulator is disabled|payment simulator is disabled/i, key: 'errors.simulatorDisabled' },
  { pattern: /quote has expired|quote is not active|quote has already been consumed/i, key: 'errors.quoteInactive' },
  { pattern: /quote not found/i, key: 'errors.quoteNotFound' },
  { pattern: /payment intent amount does not match|currency does not match quote/i, key: 'errors.paymentMismatch' },
  { pattern: /order line .* does not match quote|order lines do not match quote/i, key: 'errors.orderMismatch' },
  { pattern: /payment outcome is not final|query the original attempt/i, key: 'errors.paymentUnknownPending' },
  { pattern: /payment intent already succeeded|do not repeat the charge/i, key: 'errors.paymentAlreadySucceeded' },
  { pattern: /merchant does not match/i, key: 'errors.merchantMismatch' },
  { pattern: /idempotency-key reused/i, key: 'errors.idempotencyConflict' },
  { pattern: /quote verification|quote.*not configured|dependency unavailable/i, key: 'errors.serviceUnavailable' },
  { pattern: /tenant scope|tenant mismatch|belongs to another tenant|does not match authenticated/i, key: 'errors.permissionDenied' },
  { pattern: /authentication required|unauthorized|token/i, key: 'errors.unauthorized' },
  { pattern: /policy release.*not found|not found/i, key: 'errors.notFound' },
  { pattern: /separation|invalid state transition|cannot be .* from status/i, key: 'errors.conflict' },
  { pattern: /group constraint is locked|maison value is locked|cannot be overridden/i, key: 'errors.lockedConfig' },
  { pattern: /invalid request|required|must be/i, key: 'errors.validationFailed' },
]

/**
 * Maps backend / transport errors to localized, user-facing messages.
 * Unknown backend details are kept in console.warn for diagnostics rather than
 * leaking untranslated English into the UI.
 */
export function apiErrorMessage(error: any, t: Translate, fallbackKey = 'errors.unknown'): string {
  const status = error?.response?.status
  const raw: string = String(
    error?.response?.data?.message ||
    error?.response?.data?.error ||
    error?.message ||
    ''
  )
  for (const rule of RULES) {
    if (rule.pattern.test(raw)) {
      return t(rule.key)
    }
  }
  if (status === 401) return t('errors.unauthorized')
  if (status === 403) return t('errors.permissionDenied')
  if (status === 404) return t('errors.notFound')
  if (status === 409) return t('errors.conflict')
  if (status === 503 || status === 502 || status === 504) return t('errors.serviceUnavailable')
  if (error?.code === 'ERR_NETWORK' || /network error|failed to fetch/i.test(raw)) {
    return t('errors.network')
  }
  if (status === 400 && raw) return t('errors.validationFailed')
  if (raw) console.warn('[api-error]', raw)
  return t(fallbackKey)
}
