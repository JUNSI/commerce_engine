type Translate = any

interface ErrorRule {
  pattern: RegExp
  key: string
}

const RULES: ErrorRule[] = [
  { pattern: /separation of duties|creator cannot approve/i, key: 'errors.selfApproval' },
  { pattern: /group workspace cannot|group workspace does not include/i, key: 'errors.groupRestricted' },
  { pattern: /workspace.*(forbidden|not authorized|not allowed)|not authorized for this workspace/i, key: 'errors.workspaceForbidden' },
  { pattern: /simulator is disabled|payment simulator is disabled|integration simulator/i, key: 'errors.simulatorDisabled' },
  { pattern: /quote has expired|quote is not active|quote has already been consumed/i, key: 'errors.quoteInactive' },
  { pattern: /quote not found/i, key: 'errors.quoteNotFound' },
  { pattern: /payment intent amount does not match|currency does not match quote/i, key: 'errors.paymentMismatch' },
  { pattern: /order line .* does not match quote|order lines do not match quote/i, key: 'errors.orderMismatch' },
  { pattern: /payment outcome is not final|query the original attempt/i, key: 'errors.paymentUnknownPending' },
  { pattern: /payment intent already succeeded|do not repeat the charge/i, key: 'errors.paymentAlreadySucceeded' },
  { pattern: /merchant does not match/i, key: 'errors.merchantMismatch' },
  { pattern: /idempotency-key reused/i, key: 'errors.idempotencyConflict' },
  { pattern: /quote verification|quote.*not configured|dependency unavailable/i, key: 'errors.serviceUnavailable' },
  { pattern: /no active (policy )?release|active policy release.*not found/i, key: 'errors.noActiveRelease' },
  { pattern: /group (hard )?constraint|locked by.*group|cannot be overridden|maison value is locked|cannot relax group/i, key: 'errors.lockedConfig' },
  { pattern: /external master data is read-only|read-only/i, key: 'errors.readOnly' },
  { pattern: /legacy .*retired|retired/i, key: 'errors.legacyRetired' },
  { pattern: /tenant scope|tenant mismatch|belongs to another tenant|does not match authenticated/i, key: 'errors.permissionDenied' },
  { pattern: /authentication required|unauthorized|invalid token|token expired/i, key: 'errors.unauthorized' },
  { pattern: /forbidden|access denied|permission denied|not allowed/i, key: 'errors.permissionDenied' },
  { pattern: /policy release.*not found|quote not found|order.*not found|not found/i, key: 'errors.notFound' },
  { pattern: /separation|invalid state transition|cannot be .* from status|conflict/i, key: 'errors.conflict' },
  { pattern: /invalid request|required|must be|validation failed|invalid json/i, key: 'errors.validationFailed' },
  { pattern: /too many requests|rate limit/i, key: 'errors.rateLimited' },
]

const CODE_KEYS: Record<string, string> = {
  'DC-AUTH-002': 'errors.selfApproval',
  'DC-AUTH-003': 'errors.permissionDenied',
  'DC-FORBIDDEN': 'errors.permissionDenied',
  'TENANT_SCOPE_REQUIRED': 'errors.permissionDenied',
  'NO_ACTIVE_RELEASE': 'errors.noActiveRelease',
  'QUOTE_EXPIRED': 'errors.quoteInactive',
  'QUOTE_CONSUMED': 'errors.quoteInactive',
  'IDEMPOTENCY_CONFLICT': 'errors.idempotencyConflict',
}

/**
 * Maps backend / transport errors to localized, user-facing messages.
 * Unknown backend details are kept in console.warn for diagnostics rather than
 * leaking untranslated English into the UI.
 */
export function apiErrorMessage(error: any, t: Translate, fallbackKey = 'errors.unknown'): string {
  const status = error?.response?.status
  const code = String(error?.response?.data?.code || error?.response?.data?.errorCode || '')
  const raw: string = String(
    error?.response?.data?.message ||
    error?.response?.data?.error ||
    error?.message ||
    ''
  )
  if (code && CODE_KEYS[code]) return t(CODE_KEYS[code])
  for (const rule of RULES) {
    if (rule.pattern.test(raw)) return t(rule.key)
  }
  if (status === 401) return t('errors.unauthorized')
  if (status === 403) return t('errors.permissionDenied')
  if (status === 404) return t('errors.notFound')
  if (status === 409) return t('errors.conflict')
  if (status === 429) return t('errors.rateLimited')
  if (status === 503 || status === 502 || status === 504) return t('errors.serviceUnavailable')
  if (status === 500) return t('errors.serverError')
  if (error?.code === 'ECONNABORTED' || /timeout/i.test(raw)) return t('errors.timeout')
  if (error?.code === 'ERR_NETWORK' || /network error|failed to fetch/i.test(raw)) return t('errors.network')
  if (status === 400 && raw) return t('errors.validationFailed')
  if (raw) console.warn('[api-error]', raw)
  return t(fallbackKey)
}
