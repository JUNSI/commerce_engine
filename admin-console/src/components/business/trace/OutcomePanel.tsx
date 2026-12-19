import { useTranslation } from 'react-i18next'
import { CheckCircle2, XCircle, Clock, Package, AlertTriangle, CreditCard, HelpCircle } from 'lucide-react'
import { colors } from '@/tokens/colors'
import { formatMoney } from '@/utils/format'

export type OutcomeType = 'success' | 'failure' | 'stockout' | 'timeout' | 'pending' | 'pendingConfirmation' | 'paymentUnknown'

export interface OutcomeData {
  type: OutcomeType
  message: string
  allowedActions: string[]
  orderNo?: string
  quoteNo?: string
  paymentNo?: string
  traceId?: string
  totalAmount?: number
  currency?: string
  createdAt?: string
}

interface OutcomePanelProps {
  outcome: OutcomeData | null
}

const outcomeConfig: Record<OutcomeType, { icon: React.ReactNode; color: string; bg: string; titleKey: string }> = {
  success: {
    icon: <CheckCircle2 className="w-6 h-6" />,
    color: colors.trace.success,
    bg: 'bg-emerald-50 dark:bg-emerald-900/20 border-emerald-200 dark:border-emerald-800',
    titleKey: 'trace.success',
  },
  failure: {
    icon: <XCircle className="w-6 h-6" />,
    color: colors.trace.failure,
    bg: 'bg-rose-50 dark:bg-rose-900/20 border-rose-200 dark:border-rose-800',
    titleKey: 'trace.failure',
  },
  stockout: {
    icon: <Package className="w-6 h-6" />,
    color: colors.trace.timeout,
    bg: 'bg-orange-50 dark:bg-orange-900/20 border-orange-200 dark:border-orange-800',
    titleKey: 'trace.stockout',
  },
  timeout: {
    icon: <Clock className="w-6 h-6" />,
    color: colors.trace.timeout,
    bg: 'bg-amber-50 dark:bg-amber-900/20 border-amber-200 dark:border-amber-800',
    titleKey: 'trace.timeout',
  },
  pending: {
    icon: <Clock className="w-6 h-6" />,
    color: colors.trace.pending,
    bg: 'bg-amber-50 dark:bg-amber-900/20 border-amber-200 dark:border-amber-800',
    titleKey: 'trace.pending',
  },
  pendingConfirmation: {
    icon: <AlertTriangle className="w-6 h-6" />,
    color: colors.trace.pending,
    bg: 'bg-blue-50 dark:bg-blue-900/20 border-blue-200 dark:border-blue-800',
    titleKey: 'trace.pendingConfirmation',
  },
  paymentUnknown: {
    icon: <CreditCard className="w-6 h-6" />,
    color: colors.trace.unknown,
    bg: 'bg-slate-50 dark:bg-slate-800 border-slate-200 dark:border-slate-700',
    titleKey: 'trace.paymentUnknown',
  },
}

const fallbackConfig = {
  icon: <HelpCircle className="w-6 h-6" />,
  color: colors.trace.unknown,
  bg: 'bg-slate-50 dark:bg-slate-800 border-slate-200 dark:border-slate-700',
  titleKey: 'trace.unknown',
}

export default function OutcomePanel({ outcome }: OutcomePanelProps) {
  const { t } = useTranslation()

  if (!outcome) {
    return (
      <div className="bg-surface-page dark:bg-slate-800/50 border border-surface-border dark:border-slate-700 rounded-xl p-5 text-center">
        <p className="text-sm text-surface-muted">{t('common.noData')}</p>
      </div>
    )
  }

  const config = outcomeConfig[outcome.type] || fallbackConfig

  return (
    <div className={`rounded-xl border p-5 space-y-4 ${config.bg}`}>
      <div className="flex items-center gap-3">
        <span style={{ color: config.color }}>{config.icon}</span>
        <div>
          <h3 className="text-base font-semibold text-surface-ink dark:text-slate-100">
            {t(config.titleKey)}
          </h3>
          <p className="text-xs text-surface-muted mt-0.5">{outcome.message}</p>
        </div>
      </div>

      {(outcome.orderNo || outcome.quoteNo || outcome.paymentNo || outcome.traceId || outcome.totalAmount !== undefined || outcome.createdAt) && (
        <div className="grid grid-cols-2 sm:grid-cols-3 gap-3 text-xs">
          {outcome.orderNo && (
            <div>
              <span className="text-surface-muted block">{t('trace.orderNo')}</span>
              <span className="text-surface-ink dark:text-slate-200 font-mono">{outcome.orderNo}</span>
            </div>
          )}
          {outcome.quoteNo && (
            <div>
              <span className="text-surface-muted block">{t('trace.quoteNo')}</span>
              <span className="text-surface-ink dark:text-slate-200 font-mono">{outcome.quoteNo}</span>
            </div>
          )}
          {outcome.paymentNo && (
            <div>
              <span className="text-surface-muted block">{t('trace.paymentNo')}</span>
              <span className="text-surface-ink dark:text-slate-200 font-mono">{outcome.paymentNo}</span>
            </div>
          )}
          {outcome.traceId && (
            <div>
              <span className="text-surface-muted block">{t('trace.traceId')}</span>
              <span className="text-surface-ink dark:text-slate-200 font-mono truncate">{outcome.traceId}</span>
            </div>
          )}
          {outcome.totalAmount !== undefined && (
            <div>
              <span className="text-surface-muted block">{t('trace.totalAmount')}</span>
              <span className="text-surface-ink dark:text-slate-200 font-medium tabular-nums">
                {formatMoney(outcome.totalAmount, outcome.currency || 'CNY')}
              </span>
            </div>
          )}
          {outcome.createdAt && (
            <div>
              <span className="text-surface-muted block">{t('trace.createdAt')}</span>
              <span className="text-surface-ink dark:text-slate-200">{outcome.createdAt}</span>
            </div>
          )}
        </div>
      )}

      {outcome.allowedActions.length > 0 && (
        <div className="pt-3 border-t border-surface-border dark:border-slate-700">
          <h4 className="text-xs font-medium text-surface-muted mb-2">{t('trace.allowedActions')}</h4>
          <div className="flex flex-wrap gap-2">
            {outcome.allowedActions.map((action) => (
              <span
                key={action}
                className="px-2.5 py-1 bg-white dark:bg-slate-800 border border-surface-border dark:border-slate-600 text-surface-ink dark:text-slate-200 text-xs rounded-full"
              >
                {t(`trace.actions.${action}`, { defaultValue: action })}
              </span>
            ))}
          </div>
        </div>
      )}
    </div>
  )
}
