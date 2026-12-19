import { useTranslation } from 'react-i18next'
import { CheckCircle2, XCircle, AlertTriangle, Info } from 'lucide-react'
import Badge from '@/components/ui/Badge'
import { formatMoney, formatPercent } from '@/utils/format'

export interface PolicyResult {
  eligible: boolean
  policyId?: string
  policyName?: string
  policyReleaseId?: string
  policyVersion?: string
  source?: string
  simulation?: boolean
  evaluatedAt?: string
  reason?: string
  restriction?: string
  channelConflict?: boolean
  matchedChannels?: string[]
  discountRate?: number
  basePrice?: number
  finalPrice?: number
  currency?: string
  allowedPaymentMethods?: string[]
  maxAmount?: number
}

interface ResultCardProps {
  result: PolicyResult | null
  dirty?: boolean
}

function localizeReason(raw: string | undefined, t: any, language: string): string | undefined {
  if (!raw) return raw
  if (language.startsWith('en')) return raw
  const patterns: Array<[RegExp, string]> = [
    [/^Customer tier (\w+) qualifies for ([\d.]+)% discount on (.+) channel/i, 'policy.reasonTemplates.tierDiscount'],
    [/^Channel (\w+) is disabled by policy for payments/i, 'policy.reasonTemplates.channelDisabled'],
    [/^Standard pricing applies/i, 'policy.reasonTemplates.standardPricing'],
    [/^Not applicable to limited edition items/i, 'policy.reasonTemplates.limitedEdition'],
  ]
  for (const [pattern, key] of patterns) {
    const match = raw.match(pattern)
    if (match) {
      if (key === 'policy.reasonTemplates.tierDiscount') {
        return t(key, { tier: t(`policy.tiers.${match[1]}`, { defaultValue: match[1] }), rate: match[2], channel: t(`policy.channels.${match[3]}`, { defaultValue: match[3] }) })
      }
      if (key === 'policy.reasonTemplates.channelDisabled') {
        return t(key, { channel: t(`policy.channels.${match[1]}`, { defaultValue: match[1] }) })
      }
      return t(key, { defaultValue: raw })
    }
  }
  return raw
}

function localizePolicyName(raw: string | undefined, t: any, language: string): string | undefined {
  if (!raw) return raw
  if (language.startsWith('en')) return raw
  if (/Gold Member Discount/i.test(raw)) return t('policy.policyNames.goldMemberDiscount', { defaultValue: raw })
  if (/Base Pricing Policy/i.test(raw)) return t('policy.policyNames.basePricing', { defaultValue: raw })
  return raw
}

export default function ResultCard({ result, dirty = false }: ResultCardProps) {
  const { t, i18n } = useTranslation()
  const lang = (i18n.resolvedLanguage || i18n.language || 'zh').toLowerCase()

  if (dirty) {
    return (
      <div className="bg-status-warning-bg border border-status-warning-border rounded-xl p-5" role="status">
        <div className="flex items-center gap-2 text-status-warning">
          <AlertTriangle className="w-5 h-5" aria-hidden="true" />
          <p className="text-sm font-medium">{t('policy.inputChanged')}</p>
        </div>
      </div>
    )
  }

  if (!result) {
    return (
      <div className="bg-surface-subtle border border-surface-border rounded-xl p-5">
        <div className="flex items-center gap-2 text-surface-muted">
          <Info className="w-5 h-5" aria-hidden="true" />
          <p className="text-sm">{t('policy.noMatch')}</p>
        </div>
      </div>
    )
  }

  const currency = result.currency || 'CNY'
  const reason = localizeReason(result.reason, t, lang)
  const restriction = localizeReason(result.restriction, t, lang)
  const policyName = localizePolicyName(result.policyName, t, lang)

  return (
    <div className={`rounded-xl border p-5 space-y-4 ${
      result.eligible
        ? 'bg-status-success-bg border-status-success-border'
        : 'bg-status-error-bg border-status-error-border'
    }`}>
      <div className="flex items-center gap-3">
        {result.eligible ? (
          <CheckCircle2 className="w-6 h-6 text-status-success" aria-hidden="true" />
        ) : (
          <XCircle className="w-6 h-6 text-status-error" aria-hidden="true" />
        )}
        <div>
          <h3 className={`text-base font-semibold ${result.eligible ? 'text-status-success' : 'text-status-error'}`}>
            {result.eligible ? t('policy.eligible') : t('policy.ineligible')}
          </h3>
          {policyName && (
            <p className="text-xs text-surface-secondary mt-0.5">
              {policyName} {result.policyId && `(${result.policyId})`}
            </p>
          )}
        </div>
      </div>

      <div className="space-y-2 text-sm">
        {reason && (
          <div className="flex flex-col sm:flex-row gap-1 sm:gap-2">
            <span className="text-surface-muted sm:min-w-[96px]">{t('policy.reason')}:</span>
            <span className="text-surface-ink break-words">{reason}</span>
          </div>
        )}
        {restriction && (
          <div className="flex flex-col sm:flex-row gap-1 sm:gap-2">
            <span className="text-surface-muted sm:min-w-[96px]">{t('policy.restriction')}:</span>
            <span className="text-surface-ink break-words">{restriction}</span>
          </div>
        )}
        {result.discountRate !== undefined && (
          <div className="flex gap-2">
            <span className="text-surface-muted sm:min-w-[96px]">{t('policy.discount')}:</span>
            <span className="text-status-success font-medium">{formatPercent(result.discountRate)}</span>
          </div>
        )}
        {result.finalPrice !== undefined && (
          <div className="flex gap-2">
            <span className="text-surface-muted sm:min-w-[96px]">{t('policy.finalPrice')}:</span>
            <span className="text-surface-ink font-medium tabular-nums">
              {formatMoney(result.finalPrice, currency)}
            </span>
          </div>
        )}
        {result.policyReleaseId && (
          <div className="flex flex-col sm:flex-row gap-1 sm:gap-2">
            <span className="text-surface-muted sm:min-w-[96px]">{t('policy.policyRelease')}:</span>
            <span className="text-surface-ink font-mono text-xs break-all">
              {result.policyReleaseId} · {result.source || '—'}
            </span>
          </div>
        )}
        {result.channelConflict && (
          <div className="flex items-center gap-2 mt-2 p-2 bg-status-warning-bg rounded-lg border border-status-warning-border">
            <AlertTriangle className="w-4 h-4 text-status-warning" aria-hidden="true" />
            <span className="text-status-warning text-xs font-medium">{t('policy.conflict')}</span>
          </div>
        )}
        {result.matchedChannels && result.matchedChannels.length > 0 && (
          <div className="flex gap-2 items-center flex-wrap">
            <span className="text-surface-muted sm:min-w-[96px]">{t('policy.channelsLabel')}:</span>
            <div className="flex gap-1 flex-wrap">
              {result.matchedChannels.map((ch) => (
                <Badge key={ch} tone="info" size="sm">{t(`policy.channels.${ch}`, { defaultValue: ch })}</Badge>
              ))}
            </div>
          </div>
        )}
      </div>

      <p className="text-xs text-surface-muted pt-2 border-t border-surface-border">
        {t('policy.disclaimer')}
      </p>
    </div>
  )
}
