import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Activity, ArrowUpRight } from 'lucide-react'
import Card from '@/components/ui/Card'

/**
 * Legacy /av/trace view was retired: it fabricated root cause hints, L3/L4
 * deductions and payload reveal actions from global data. /av/trace now
 * redirects to /trace and this component only documents the migration.
 */
export default function TraceView() {
  const { t } = useTranslation()
  return (
    <div className="space-y-4 min-w-0">
      <Card title={t('av.legacyTraceTitle', { defaultValue: 'Troubleshooting moved to Transaction Trace' })}>
        <p className="text-sm text-surface-secondary break-words">
          {t('av.legacyTraceDesc', {
            defaultValue: 'Reference-based tracing is handled by Transaction Trace on /trace. The legacy observability search, fabricated root-cause hints, L3/L4 deductions and payload reveal actions have been removed.',
          })}
        </p>
        <div className="mt-4">
          <Link
            to="/trace"
            className="inline-flex items-center gap-1.5 min-h-[40px] px-3 py-2 rounded-lg border border-surface-border bg-surface-card text-sm font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-500"
          >
            <Activity className="w-4 h-4" aria-hidden="true" />
            {t('av.openTrace', { defaultValue: 'Open Transaction Trace' })}
            <ArrowUpRight className="w-3.5 h-3.5" aria-hidden="true" />
          </Link>
        </div>
      </Card>
    </div>
  )
}
