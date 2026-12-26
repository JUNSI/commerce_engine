import { useTranslation } from 'react-i18next'
import { CheckCircle2, XCircle, Clock, Package, AlertTriangle, CreditCard, ExternalLink } from 'lucide-react'
import Button from '@/components/ui/Button'
import { colors } from '@/tokens/colors'
// TraceStatus reserved for future use

export type OutcomeType = 'success' | 'failure' | 'stockout' | 'timeout' | 'pendingConfirmation' | 'paymentUnknown'

export interface OutcomeData {
  type: OutcomeType
  message: string
  allowedActions: string[]
  orderNo?: string
  traceId?: string
  totalAmount?: number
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

export default function OutcomePanel({ outcome }: OutcomePanelProps) {
  const { t } = useTranslation()

  if (!outcome) {
    return (
      <div className="bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-700 rounded-xl p-5 text-center">
        <p className="text-sm text-slate-400">{t('common.noData')}</p>
      </div>
    )
  }

  const config = outcomeConfig[outcome.type]

  return (
    <div className={`rounded-xl border p-5 space-y-4 ${config.bg}`} data-testid="trace-outcome-panel">
      {/* Header */}
      <div className="flex items-center gap-3">
        <span style={{ color: config.color }}>{config.icon}</span>
        <div>
          <h3 className="text-base font-semibold text-slate-800 dark:text-slate-100">
            {t(config.titleKey)}
          </h3>
          <p className="text-xs text-slate-500 mt-0.5">{outcome.message}</p>
        </div>
      </div>

      {/* Metadata */}
      {(outcome.orderNo || outcome.traceId || outcome.totalAmount !== undefined || outcome.createdAt) && (
        <div className="grid grid-cols-2 gap-3 text-xs">
          {outcome.orderNo && (
            <div>
              <span className="text-slate-400 block">{t('trace.orderNo')}</span>
              <span className="text-slate-700 dark:text-slate-200 font-mono">{outcome.orderNo}</span>
            </div>
          )}
          {outcome.traceId && (
            <div>
              <span className="text-slate-400 block">{t('trace.traceId')}</span>
              <span className="text-slate-700 dark:text-slate-200 font-mono truncate">{outcome.traceId}</span>
            </div>
          )}
          {outcome.totalAmount !== undefined && (
            <div>
              <span className="text-slate-400 block">{t('trace.total')}</span>
              <span className="text-slate-700 dark:text-slate-200 font-medium">¥{outcome.totalAmount.toFixed(2)}</span>
            </div>
          )}
          {outcome.createdAt && (
            <div>
              <span className="text-slate-400 block">{t('trace.created')}</span>
              <span className="text-slate-700 dark:text-slate-200">{outcome.createdAt}</span>
            </div>
          )}
        </div>
      )}

      {/* Allowed Actions */}
      {outcome.allowedActions.length > 0 && (
        <div className="pt-3 border-t border-slate-200 dark:border-slate-700" data-testid="trace-allowed-actions">
          <h4 className="text-xs font-medium text-slate-500 mb-2">{t('trace.allowedActions')}</h4>
          <div className="flex flex-wrap gap-2">
            {outcome.allowedActions.map((action) => (
              <Button
                key={action}
                variant="secondary"
                size="sm"
                className="text-xs rounded-full h-7 px-3"
                onClick={() => {
                  // Demo action: show toast or navigate
                  window.dispatchEvent(
                    new CustomEvent('trace-action', { detail: { action, orderNo: outcome.orderNo } })
                  )
                }}
              >
                {action}
                <ExternalLink className="w-3 h-3 ml-1" />
              </Button>
            ))}
          </div>
        </div>
      )}
    </div>
  )
}
