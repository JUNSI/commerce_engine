import { useTranslation } from 'react-i18next'
import { ArrowRightLeft } from 'lucide-react'
import type { PolicyResult } from './ResultCard'

interface PolicyComparisonProps {
  baseline: PolicyResult | null
  current: PolicyResult | null
}

export default function PolicyComparison({ baseline, current }: PolicyComparisonProps) {
  const { t } = useTranslation()

  if (!baseline || !current) {
    return (
      <div className="bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-700 rounded-xl p-5 text-center">
        <p className="text-sm text-slate-400">{t('common.noData')}</p>
      </div>
    )
  }

  const differences: { labelKey: string; baseline: string; current: string; changed: boolean }[] = [
    {
      labelKey: 'eligible',
      baseline: baseline.eligible ? t('policy.eligible') : t('policy.ineligible'),
      current: current.eligible ? t('policy.eligible') : t('policy.ineligible'),
      changed: baseline.eligible !== current.eligible,
    },
    {
      labelKey: 'policy',
      baseline: baseline.policyName || '-',
      current: current.policyName || '-',
      changed: baseline.policyName !== current.policyName,
    },
    {
      labelKey: 'discount',
      baseline: baseline.discountRate !== undefined ? `${(baseline.discountRate * 100).toFixed(0)}%` : '-',
      current: current.discountRate !== undefined ? `${(current.discountRate * 100).toFixed(0)}%` : '-',
      changed: baseline.discountRate !== current.discountRate,
    },
    {
      labelKey: 'finalPrice',
      baseline: baseline.finalPrice !== undefined ? `¥${baseline.finalPrice.toFixed(2)}` : '-',
      current: current.finalPrice !== undefined ? `¥${current.finalPrice.toFixed(2)}` : '-',
      changed: baseline.finalPrice !== current.finalPrice,
    },
  ]

  return (
    <div className="bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl overflow-hidden">
      <div className="px-4 py-3 border-b border-slate-200 dark:border-slate-700 flex items-center gap-2">
        <ArrowRightLeft className="w-4 h-4 text-slate-500" />
        <h3 className="text-sm font-semibold text-slate-700 dark:text-slate-200">
          {t('policy.policyComparison')}
        </h3>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full text-sm">
          <thead className="bg-slate-50 dark:bg-slate-800">
            <tr>
              <th className="px-4 py-2.5 text-left font-medium text-slate-500">{t('policy.attribute')}</th>
              <th className="px-4 py-2.5 text-left font-medium text-slate-500">{t('policy.baseline')}</th>
              <th className="px-4 py-2.5 text-left font-medium text-slate-500">{t('policy.current')}</th>
            </tr>
          </thead>
          <tbody>
            {differences.map((diff) => (
              <tr
                key={diff.labelKey}
                className={`border-b border-slate-100 dark:border-slate-800 ${
                  diff.changed ? 'bg-amber-50/50 dark:bg-amber-900/10' : ''
                }`}
              >
                <td className="px-4 py-3 font-medium text-slate-600 dark:text-slate-300">
                  {t(`policy.${diff.labelKey}`)}
                </td>
                <td className="px-4 py-3 text-slate-700 dark:text-slate-200">{diff.baseline}</td>
                <td className="px-4 py-3">
                  <span className={diff.changed ? 'text-amber-700 dark:text-amber-300 font-medium' : 'text-slate-700 dark:text-slate-200'}>
                    {diff.current}
                  </span>
                  {diff.changed && (
                    <span className="ml-2 text-[10px] px-1.5 py-0.5 bg-amber-100 dark:bg-amber-900/30 text-amber-700 dark:text-amber-300 rounded-full">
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
