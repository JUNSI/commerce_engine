import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import {
  CheckCircle2,
  XCircle,
  Clock,
  Package,
  AlertTriangle,
  CreditCard,
  HelpCircle,
  ArrowUpRight,
} from 'lucide-react'
import { formatMoney } from '@/utils/format'
import TraceCopyButton from './CopyButton'
import { resolveAllowedActions, type AllowedActionContext } from './allowedActions'
import type { OutcomeType } from './traceLocalization'

export type { OutcomeType } from './traceLocalization'

export interface OutcomeData {
  type: OutcomeType
  message: string
  allowedActions: string[]
  orderNo?: string
  quoteNo?: string
  paymentNo?: string
  intentNo?: string
  traceId?: string
  policyReleaseId?: string
  policyVersion?: string
  totalAmount?: number
  currency?: string
  createdAt?: string
  found?: boolean
}

interface OutcomePanelProps {
  outcome: OutcomeData | null
}

const outcomeConfig: Record<OutcomeType, {
  icon: React.ReactNode
  containerClass: string
  iconClass: string
  titleKey: string
}> = {
  success: {
    icon: <CheckCircle2 className="w-6 h-6" />,
    containerClass: 'bg-status-success-bg border-status-success-border',
    iconClass: 'text-status-success',
    titleKey: 'trace.success',
  },
  failure: {
    icon: <XCircle className="w-6 h-6" />,
    containerClass: 'bg-status-error-bg border-status-error-border',
    iconClass: 'text-status-error',
    titleKey: 'trace.failure',
  },
  stockout: {
    icon: <Package className="w-6 h-6" />,
    containerClass: 'bg-status-warning-bg border-status-warning-border',
    iconClass: 'text-status-warning',
    titleKey: 'trace.stockout',
  },
  timeout: {
    icon: <Clock className="w-6 h-6" />,
    containerClass: 'bg-status-warning-bg border-status-warning-border',
    iconClass: 'text-status-warning',
    titleKey: 'trace.timeout',
  },
  pending: {
    icon: <Clock className="w-6 h-6" />,
    containerClass: 'bg-status-warning-bg border-status-warning-border',
    iconClass: 'text-status-warning',
    titleKey: 'trace.pending',
  },
  pendingConfirmation: {
    icon: <AlertTriangle className="w-6 h-6" />,
    containerClass: 'bg-status-info-bg border-status-info-border',
    iconClass: 'text-status-info',
    titleKey: 'trace.pendingConfirmation',
  },
  paymentUnknown: {
    icon: <CreditCard className="w-6 h-6" />,
    containerClass: 'bg-status-warning-bg border-status-warning-border',
    iconClass: 'text-status-warning',
    titleKey: 'trace.paymentUnknown',
  },
  unknown: {
    icon: <HelpCircle className="w-6 h-6" />,
    containerClass: 'bg-surface-subtle border-surface-border',
    iconClass: 'text-surface-muted',
    titleKey: 'trace.unknown',
  },
}

const fallbackConfig = outcomeConfig.unknown

interface IdentifierFieldProps {
  label: string
  value?: string
  linkTo?: string
  copyLabel: string
  compact?: boolean
}

function compactIdentifier(value: string): string {
  return value.length > 28 ? `${value.slice(0, 12)}…${value.slice(-8)}` : value
}

function IdentifierField({ label, value, linkTo, copyLabel, compact = false }: IdentifierFieldProps) {
  if (!value) return null
  const display = compact ? compactIdentifier(value) : value
  return (
    <div className="min-w-0">
      <dt className="text-xs text-surface-muted">{label}</dt>
      <dd className="mt-0.5 flex items-start gap-1 min-w-0">
        {linkTo ? (
          <Link
            to={linkTo}
            title={value}
            className="font-mono text-sm text-status-info hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 rounded break-words"
          >
            {display}
          </Link>
        ) : (
          <span title={value} className="font-mono text-sm text-surface-ink break-words">{display}</span>
        )}
        <TraceCopyButton value={value} label={`${copyLabel} ${value}`} className="shrink-0 -my-1.5" />
      </dd>
    </div>
  )
}

export default function OutcomePanel({ outcome }: OutcomePanelProps) {
  const { t } = useTranslation()

  if (!outcome) {
    return (
      <div className="bg-surface-subtle border border-surface-border rounded-md p-5 text-center">
        <p className="text-sm text-surface-muted">{t('common.noData')}</p>
      </div>
    )
  }

  const config = outcomeConfig[outcome.type] || fallbackConfig
  const actionContext: AllowedActionContext = {
    orderNo: outcome.orderNo,
    quoteNo: outcome.quoteNo,
    paymentNo: outcome.paymentNo,
    intentNo: outcome.intentNo,
  }
  const actions = resolveAllowedActions(outcome.allowedActions, actionContext)
  const hasIdentifiers = Boolean(
    outcome.orderNo ||
    outcome.quoteNo ||
    outcome.paymentNo ||
    outcome.intentNo ||
    outcome.traceId ||
    outcome.policyReleaseId ||
    outcome.policyVersion ||
    outcome.totalAmount !== undefined ||
    outcome.createdAt,
  )

  return (
    <div className={`rounded-md border p-4 sm:p-5 space-y-4 ${config.containerClass}`}>
      <div className="flex items-start gap-3">
        <span className={`shrink-0 mt-0.5 ${config.iconClass}`} aria-hidden="true">{config.icon}</span>
        <div className="min-w-0">
          <h3 className="text-base font-semibold text-surface-ink break-words">{t(config.titleKey)}</h3>
          {outcome.message && <p className="text-sm text-surface-secondary mt-1 break-words">{outcome.message}</p>}
        </div>
      </div>

      {hasIdentifiers && (
        <dl className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
          <IdentifierField
            label={t('trace.orderNo')}
            value={outcome.orderNo}
            linkTo={outcome.orderNo ? `/oc/orders?search=${encodeURIComponent(outcome.orderNo)}` : undefined}
            copyLabel={t('trace.orderNo')}
          />
          <IdentifierField
            label={t('trace.quoteNo')}
            value={outcome.quoteNo}
            linkTo={outcome.quoteNo ? `/commerce?quoteNo=${encodeURIComponent(outcome.quoteNo)}` : undefined}
            copyLabel={t('trace.quoteNo')}
          />
          <IdentifierField
            label={t('trace.paymentNo')}
            value={outcome.paymentNo}
            linkTo={outcome.paymentNo ? `/oc/payments?search=${encodeURIComponent(outcome.paymentNo)}` : undefined}
            copyLabel={t('trace.paymentNo')}
          />
          <IdentifierField
            label={t('trace.intentNo', { defaultValue: 'Intent No' })}
            value={outcome.intentNo}
            linkTo={outcome.intentNo ? `/commerce?intentNo=${encodeURIComponent(outcome.intentNo)}` : undefined}
            copyLabel={t('trace.intentNo', { defaultValue: 'Intent No' })}
          />
          <IdentifierField
            label={t('trace.traceId')}
            value={outcome.traceId}
            linkTo={outcome.traceId ? `/av/waterfall?traceId=${encodeURIComponent(outcome.traceId)}` : undefined}
            copyLabel={t('trace.traceId')}
            compact
          />
          <IdentifierField
            label={t('trace.policyReleaseId', { defaultValue: 'Policy Release ID' })}
            value={outcome.policyReleaseId}
            linkTo={outcome.policyReleaseId ? `/policy?releaseId=${encodeURIComponent(outcome.policyReleaseId)}` : undefined}
            copyLabel={t('trace.policyReleaseId', { defaultValue: 'Policy Release ID' })}
          />
          <IdentifierField
            label={t('trace.policyVersion', { defaultValue: 'Policy Version' })}
            value={outcome.policyVersion}
            copyLabel={t('trace.policyVersion', { defaultValue: 'Policy Version' })}
            compact
          />
          {outcome.totalAmount !== undefined && (
            <div className="min-w-0">
              <dt className="text-xs text-surface-muted">{t('trace.totalAmount')}</dt>
              <dd className="mt-0.5 text-sm text-surface-ink font-medium tabular-nums">
                {formatMoney(outcome.totalAmount, outcome.currency || 'CNY')}
              </dd>
            </div>
          )}
          {outcome.createdAt && (
            <div className="min-w-0">
              <dt className="text-xs text-surface-muted">{t('trace.createdAt')}</dt>
              <dd className="mt-0.5 text-sm text-surface-ink break-words">{outcome.createdAt}</dd>
            </div>
          )}
        </dl>
      )}

      {actions.length > 0 && (
        <div className="pt-3 border-t border-surface-border">
          <h4 className="text-xs font-medium text-surface-muted mb-2">{t('trace.allowedActions')}</h4>
          <div className="flex flex-col gap-2">
            {actions.map((action) => {
              const label = t(action.labelKey, { defaultValue: action.labelFallback })
              if (action.href) {
                return (
                  <div key={action.action} className="flex flex-wrap items-center gap-2">
                    <Link
                      to={action.href}
                      className="inline-flex items-center gap-1.5 min-h-[40px] px-3 py-1.5 bg-surface-card border border-surface-border rounded-md text-sm font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                    >
                      <span>{label}</span>
                      <ArrowUpRight className="w-4 h-4 shrink-0" aria-hidden="true" />
                    </Link>
                  </div>
                )
              }
              const reason = t(action.disabledReasonKey || 'trace.actionReasons.unavailable', {
                defaultValue: action.disabledReasonFallback || 'This action is not available from the read-only trace view.',
              })
              return (
                <div key={action.action} className="flex flex-col sm:flex-row sm:items-center gap-1 sm:gap-2">
                  <button
                    type="button"
                    disabled
                    aria-disabled="true"
                    className="inline-flex items-center self-start min-h-[36px] px-3 py-1.5 bg-surface-subtle border border-surface-border rounded-md text-sm font-medium text-surface-muted opacity-70 cursor-not-allowed"
                  >
                    {label}
                  </button>
                  <span className="text-xs text-surface-muted break-words">{reason}</span>
                </div>
              )
            })}
          </div>
        </div>
      )}
    </div>
  )
}
