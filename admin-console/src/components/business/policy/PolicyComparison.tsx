import { useTranslation } from 'react-i18next'
import { ArrowRightLeft } from 'lucide-react'
import type { PolicyResult } from './ResultCard'
import { formatMoney, formatPercent } from '@/utils/format'

interface PolicyComparisonProps {
  baseline: PolicyResult | null
  current: PolicyResult | null
}

export default function PolicyComparison({ baseline, current }: PolicyComparisonProps) {
  const { t } = useTranslation()

  if (!baseline || !current) {
    return (
      <div className="bg-surface-page dark:bg-slate-800/50 border border-surface-border dark:border-slate-700 rounded-xl p-5 text-center">
        <p className="text-sm text-surface-muted">{t('common.noData')}</p>
      </div>
    )
  }

  const currency = baseline.currency || current.currency || 'CNY'
  const differences: { label: string; baseline: string; current: string; changed: boolean }[] = [
    {
      label: t('policy.eligibility'),
      baseline: baseline.eligible ? t('policy.eligible') : t('policy.ineligible'),
      current: current.eligible ? t('policy.eligible') : t('policy.ineligible'),
      changed: baseline.eligible !== current.eligible,
    },
    {
      label: t('policy.policyName'),
      baseline: baseline.policyName || '-',
      current: current.policyName || '-',
      changed: baseline.policyName !== current.policyName,
    },
    {
      label: t('policy.discount'),
      baseline: formatPercent(baseline.discountRate),
      current: formatPercent(current.discountRate),
      changed: baseline.discountRate !== current.discountRate,
    },
    {
      label: t('policy.finalPrice'),
      baseline: formatMoney(baseline.finalPrice, baseline.currency || currency),
      current: formatMoney(current.finalPrice, current.currency || currency),
      changed: baseline.finalPrice !== current.finalPrice,
    },
    {
      label: t('policy.policyRelease'),
      baseline: baseline.policyReleaseId || '-',
      current: current.policyReleaseId || '-',
      changed: baseline.policyReleaseId !== current.policyReleaseId,
    },
  ]

  return (
    <div className="bg-white dark:bg-slate-900 border border-surface-border dark:border-slate-700 rounded-xl overflow-hidden">
      <div className="px-4 py-3 border-b border-surface-border dark:border-slate-700 flex items-center gap-2">
        <ArrowRightLeft className="w-4 h-4 text-surface-muted" />
        <h3 className="text-sm font-semibold text-surface-ink dark:text-slate-200">
          {t('policy.comparisonTitle')}
        </h3>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full text-sm">
          <thead className="bg-surface-page dark:bg-slate-800">
            <tr>
              <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.attribute')}</th>
              <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.baseline')}</th>
              <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('policy.draft')}</th>
            </tr>
          </thead>
          <tbody>
            {differences.map((diff) => (
              <tr
                key={diff.label}
                className={`border-b border-surface-border/60 dark:border-slate-800 ${
                  diff.changed ? 'bg-amber-50/50 dark:bg-amber-900/10' : ''
                }`}
              >
                <td className="px-4 py-3 font-medium text-surface-muted">{diff.label}</td>
                <td className="px-4 py-3 text-surface-ink dark:text-slate-200">{diff.baseline}</td>
                <td className="px-4 py-3">
                  <span className={diff.changed ? 'text-status-warning font-medium' : 'text-surface-ink dark:text-slate-200'}>
                    {diff.current}
                  </span>
                  {diff.changed && (
                    <span className="ml-2 text-[10px] px-1.5 py-0.5 bg-amber-100 dark:bg-amber-900/30 text-status-warning rounded-full">
                      {t('policy.changed')}
                    </span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}
