import type { TFunction } from 'i18next'
import { apiErrorMessage } from '@/utils/errors'
import type { BadgeTone } from '@/components/ui/Badge'
import type { SagaValidationIssue } from '@/types/saga'

export type TranslateFn = TFunction

export const SAGA_ACTION_SUGGESTIONS: Record<string, string[]> = {
  'order-service': [
    'CreateDraftOrder',
    'create_order',
    'Confirm',
    'confirmOrder',
    'CancelDraft',
    'cancelOrder',
    'closeOrder',
    'createReplacementOrder',
    'cancelReplacementOrder',
    'updateRiskDecision',
    'submitApproval',
    'awaitManagerDecision',
    'applyEcomDecision',
    'validateEdit',
    'createStagedEdit',
    'previewEdit',
    'awaitEditApproval',
    'applyEdit',
    'syncEditToOms',
    'updatePaymentState',
    'submitApproval',
  ],
  'payment-service': [
    'Create',
    'preauthorize',
    'Close',
    'cancelPreauth',
    'cancelPayment',
    'closePayment',
    'refund',
    'checkEligibility',
    'initiate',
    'generateQrCode',
    'awaitPaymentCallback',
    'confirmPayment',
    'charge',
  ],
  'inventory-service': [
    'Reserve',
    'reserveStock',
    'Release',
    'releaseStock',
    'reverseStock',
    'reReserve',
    'reserveReplacement',
    'releaseReplacement',
  ],
  'compliance-service': ['complianceCheck'],
  'detection-service': [
    'evaluateRisk',
    'RiskCheck',
    'riskCheck',
    'preAuthCheck',
    'realTimeCheck',
    'awaitCallback',
  ],
  'care-service': ['CheckExchangeEligibility', 'validateExchange', 'validateReturn'],
  'cart-service': ['Create', 'createReplacementCart', 'Close', 'closeCart'],
  'subscription-service': ['renew'],
  'notification-service': [
    'sendBackInStock',
    'sendApprovalResult',
    'sendInvoiceReady',
    'getDetails',
    'getMime',
    'validateResend',
    'resend',
    'updateResendHistory',
  ],
  'catalog-service': ['validateBackInStock', 'createBackInStock', 'awaitRestock', 'closeBackInStock'],
  'campaign-service': ['validateRules', 'createCampaign', 'applyToCart', 'generateReport'],
  'fapiao-service': ['validateDuplicate', 'applyInvoice', 'awaitStatusSync', 'updateInvoiceStatus'],
}

export const SAGA_COMPOSER_ACTION_SUGGESTIONS = [
  'parallel',
  'publish',
  'wait',
  'local-cache',
  'escalate-to-manual',
  'manual',
  'manual-ticket',
  'retry-queue',
  'compensate-all',
]

export const SAGA_CONTROL_TARGETS = ['next', 'pause', 'fallback', 'compensate-all'] as const

export function normalizeServiceKey(service?: string): string {
  const trimmed = (service || '').trim().toLowerCase()
  if (!trimmed) return ''
  if (trimmed.endsWith('-service')) return trimmed
  return `${trimmed}-service`
}

export function getSagaActionSuggestions(service?: string): string[] {
  const key = normalizeServiceKey(service)
  const serviceActions = key ? SAGA_ACTION_SUGGESTIONS[key] || [] : []
  return Array.from(new Set([...serviceActions, ...SAGA_COMPOSER_ACTION_SUGGESTIONS]))
}

const STATUS_TONES: Record<string, BadgeTone> = {
  DRAFT: 'default',
  VALIDATED: 'info',
  APPROVED: 'info',
  PREPARED: 'warning',
  ACTIVE: 'success',
  SUPERSEDED: 'default',
  INACTIVE: 'default',
  ARCHIVED: 'default',
  REJECTED: 'danger',
}

export function sagaStatusTone(status?: string | null): BadgeTone {
  return STATUS_TONES[String(status || '').toUpperCase()] || 'default'
}

export function sagaStatusLabel(status: string | null | undefined, t: TranslateFn): string {
  const key = String(status || '').toUpperCase()
  if (!key) return '—'
  return t(`sd.status.${key}`, { defaultValue: key })
}

export function formatSagaIssue(issue: SagaValidationIssue, t: TranslateFn): string {
  return t(`sd.validation.${issue.code}`, {
    defaultValue: issue.message,
    ...(issue.params || {}),
  })
}

export function extractBackendValidationErrors(error: unknown): Array<{ field?: string; message: string }> {
  const anyError = error as any
  const candidates = [
    anyError?.response?.data?.data?.errors,
    anyError?.response?.data?.errors,
    anyError?.response?.data?.data?.data?.errors,
  ]
  for (const candidate of candidates) {
    if (Array.isArray(candidate) && candidate.length > 0) {
      return candidate
        .map((entry: any) => {
          if (typeof entry === 'string') return { message: entry }
          if (entry && typeof entry === 'object') {
            const field = entry.field ? String(entry.field) : undefined
            const message = String(entry.message || entry.code || '')
            return message ? { field, message } : null
          }
          return null
        })
        .filter((entry): entry is { field?: string; message: string } => Boolean(entry))
    }
  }
  return []
}

export function parseActiveInstanceCount(error: unknown): number | null {
  const anyError = error as any
  const direct = [
    anyError?.response?.data?.data?.activeInstanceCount,
    anyError?.response?.data?.activeInstanceCount,
  ]
  for (const value of direct) {
    if (typeof value === 'number') return value
  }
  const raw = String(anyError?.response?.data?.message || anyError?.message || '')
  const match = /(\d+)\s+active saga instance/i.exec(raw)
  if (match) return Number(match[1])
  return null
}

/**
 * Readable, localized error message for Saga operations. Uses apiErrorMessage as
 * the localization base and preserves backend detail for validation/conflict cases.
 */
export function formatSagaError(error: unknown, t: TranslateFn, fallbackKey = 'errors.unknown'): string {
  const anyError = error as any
  const status = anyError?.response?.status
  const raw = String(
    anyError?.response?.data?.message || anyError?.response?.data?.error || anyError?.message || '',
  ).trim()
  const base = apiErrorMessage(error, t, fallbackKey)

  if (/separation of duties|creator cannot approve/i.test(raw)) {
    return t('errors.selfApproval')
  }
  if (status === 409) {
    const count = parseActiveInstanceCount(error)
    if (count !== null) {
      return t('sm.deactivateBlockedActive', {
        count,
        defaultValue: `Cannot deactivate: ${count} active saga instance(s) still depend on this definition`,
      })
    }
    if (/last valid saga definition/i.test(raw)) {
      return t('sd.error.lastValidDeactivate', {
        defaultValue: 'Cannot deactivate the last valid definition: no previous version or baseline exists',
      })
    }
    if (/must be validated before approval/i.test(raw)) {
      return t('sd.error.mustBeValidated', { defaultValue: 'The saved version must be VALIDATED before approval' })
    }
    if (/must be approved before prepare/i.test(raw)) {
      return t('sd.error.mustBeApproved', { defaultValue: 'The version must be APPROVED before prepare' })
    }
    const code = String(anyError?.response?.data?.code || '')
    if (code === '409') return base
  }
  if (status === 400 && raw) {
    return `${base}: ${raw}`
  }
  if (raw && !base) return raw
  return base
}

export function parseJsonObjectText(text: string): { value: Record<string, unknown> | null; error: string | null } {
  const trimmed = text.trim()
  if (!trimmed) return { value: {}, error: null }
  try {
    const parsed = JSON.parse(trimmed)
    if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return { value: null, error: 'Payload must be a JSON object' }
    }
    return { value: parsed as Record<string, unknown>, error: null }
  } catch (error) {
    return { value: null, error: error instanceof Error ? error.message : 'Invalid JSON' }
  }
}


