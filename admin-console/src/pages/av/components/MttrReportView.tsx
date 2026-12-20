import { useTranslation } from 'react-i18next'
import { ClipboardList, Database } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'

export default function MttrReportView() {
  const { t } = useTranslation()

  const requiredSignals = [
    t('av.mttrSignalDetected', { defaultValue: 'Incident detected time per service' }),
    t('av.mttrSignalResolved', { defaultValue: 'Incident resolved time and status' }),
    t('av.mttrSignalSeverity', { defaultValue: 'Severity and affected service scope' }),
    t('av.mttrSignalWindow', { defaultValue: 'Consistent reporting window and timezone' }),
  ]

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <div className="flex flex-col gap-2 sm:flex-row sm:items-start sm:justify-between">
        <div className="min-w-0">
          <h2 className="text-lg font-semibold text-surface-ink">
            {t('av.mttrTitle', { defaultValue: 'MTTR Report' })}
          </h2>
          <p className="text-sm text-surface-muted mt-1 break-words">
            {t('av.mttrSourceNote', {
              defaultValue: 'MTTR and uptime require an incident lifecycle API. No incident API is connected in this environment yet.',
            })}
          </p>
        </div>
        <Badge tone="warning" className="self-start">
          {t('av.mttrPlanningBadge', { defaultValue: 'Not connected' })}
        </Badge>
      </div>

      <Card>
        <EmptyState
          variant="empty"
          icon={ClipboardList}
          title={t('av.mttrPlanningTitle', { defaultValue: 'MTTR reporting is not available yet' })}
          description={t('av.mttrPlanningDesc', {
            defaultValue: 'The current observability API only exposes point-in-time health metrics, which are not sufficient to compute recovery time, incident counts or uptime. No estimated or synthetic KPI values are shown.',
          })}
        />
        <div className="mx-auto max-w-xl rounded-md border border-surface-border bg-surface-subtle p-4">
          <p className="text-xs font-medium text-surface-secondary flex items-center gap-1.5 mb-2">
            <Database className="w-3.5 h-3.5" aria-hidden="true" />
            {t('av.mttrRequiredSignals', { defaultValue: 'Required incident data before this report can be enabled' })}
          </p>
          <ul className="list-disc pl-5 space-y-1 text-xs text-surface-muted">
            {requiredSignals.map((signal) => (
              <li key={signal}>{signal}</li>
            ))}
          </ul>
        </div>
      </Card>
    </div>
  )
}
