import { useTranslation } from 'react-i18next'
import { CheckCircle2, XCircle, AlertTriangle, Info } from 'lucide-react'
import { colors } from '@/tokens/colors'

export interface PolicyResult {
  eligible: boolean
  policyId?: string
  policyName?: string
  reason?: string
  restriction?: string
  channelConflict?: boolean
  matchedChannels?: string[]
  discountRate?: number
  finalPrice?: number
}

interface ResultCardProps {
  result: PolicyResult | null
  dirty?: boolean
}

export default function ResultCard({ result, dirty = false }: ResultCardProps) {
  const { t } = useTranslation()

  if (dirty) {
    return (
      <div className="bg-amber-50 dark:bg-amber-900/20 border border-amber-200 dark:border-amber-800 rounded-xl p-5">
        <div className="flex items-center gap-2 text-amber-700 dark:text-amber-300">
          <AlertTriangle className="w-5 h-5" />
          <p className="text-sm font-medium">{t('policy.inputChanged')}</p>
        </div>
      </div>
    )
  }

  if (!result) {
    return (
      <div className="bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-700 rounded-xl p-5">
        <div className="flex items-center gap-2 text-slate-400">
          <Info className="w-5 h-5" />
          <p className="text-sm">{t('policy.noMatch')}</p>
        </div>
      </div>
    )
  }

  return (
    <div className={`rounded-xl border p-5 space-y-4 ${
      result.eligible
        ? 'bg-emerald-50 dark:bg-emerald-900/20 border-emerald-200 dark:border-emerald-800'
        : 'bg-rose-50 dark:bg-rose-900/20 border-rose-200 dark:border-rose-800'
    }`}>
      {/* Header */}
      <div className="flex items-center gap-3">
        {result.eligible ? (
          <CheckCircle2 className="w-6 h-6" style={{ color: colors.status.success }} />
        ) : (
          <XCircle className="w-6 h-6" style={{ color: colors.status.error }} />
        )}
        <div>
          <h3 className={`text-base font-semibold ${
            result.eligible ? 'text-emerald-800 dark:text-emerald-200' : 'text-rose-800 dark:text-rose-200'
          }`}>
            {result.eligible ? t('policy.eligible') : t('policy.ineligible')}
          </h3>
          {result.policyName && (
            <p className="text-xs text-slate-500 mt-0.5">
              {result.policyName} {result.policyId && `(${result.policyId})`}
            </p>
          )}
        </div>
      </div>

      {/* Details */}
      <div className="space-y-2 text-sm">
        {result.reason && (
          <div className="flex gap-2">
            <span className="text-slate-500 min-w-[80px]">{t('policy.reason')}:</span>
            <span className="text-slate-700 dark:text-slate-200">{result.reason}</span>
          </div>
        )}
        {result.restriction && (
          <div className="flex gap-2">
            <span className="text-slate-500 min-w-[80px]">{t('policy.restriction')}:</span>
            <span className="text-slate-700 dark:text-slate-200">{result.restriction}</span>
          </div>
        )}
        {result.discountRate !== undefined && (
          <div className="flex gap-2">
            <span className="text-slate-500 min-w-[80px]">{t('policy.discount')}:</span>
            <span className="text-emerald-700 dark:text-emerald-300 font-medium">
              {(result.discountRate * 100).toFixed(0)}%
            </span>
          </div>
        )}
        {result.finalPrice !== undefined && (
          <div className="flex gap-2">
            <span className="text-slate-500 min-w-[80px]">{t('policy.finalPrice')}:</span>
            <span className="text-slate-700 dark:text-slate-200 font-medium">
              ¥{result.finalPrice.toFixed(2)}
            </span>
          </div>
        )}
        {result.channelConflict && (
          <div className="flex items-center gap-2 mt-2 p-2 bg-amber-100 dark:bg-amber-900/30 rounded-lg">
            <AlertTriangle className="w-4 h-4 text-amber-600" />
            <span className="text-amber-800 dark:text-amber-200 text-xs font-medium">
              {t('policy.conflict')}
            </span>
          </div>
        )}
        {result.matchedChannels && result.matchedChannels.length > 0 && (
          <div className="flex gap-2 items-center flex-wrap">
            <span className="text-slate-500 min-w-[80px]">{t('policy.channels')}:</span>
            <div className="flex gap-1">
              {result.matchedChannels.map((ch) => (
                <span
                  key={ch}
                  className="px-2 py-0.5 bg-slate-100 dark:bg-slate-700 text-slate-600 dark:text-slate-300 text-xs rounded-full capitalize"
                >
                  {ch}
                </span>
              ))}
            </div>
          </div>
        )}
      </div>

      {/* Disclaimer */}
      <p className="text-[11px] text-slate-400 pt-2 border-t border-slate-200 dark:border-slate-700">
        {t('policy.disclaimer')}
      </p>
    </div>
  )
}
