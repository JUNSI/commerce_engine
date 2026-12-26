import { useTranslation } from 'react-i18next'
import { CheckCircle, Clock, Play } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import { LabNotice, SampleDataBadge } from './SampleData'
import { serviceDomainLabel } from '@/utils/serviceLabel'

interface Drill {
  id: string
  nameKey: string
  nameFallback: string
  target: string
  fault: string
  status: 'scheduled' | 'completed'
  startedAt?: string
  durationSec: number
}

// Illustration only. No drill is running: completed/scheduled states are historical samples.
const MOCK_DRILLS: Drill[] = [
  { id: 'CD-001', nameKey: 'av.labData.chaos001', nameFallback: 'Kill payment pod', target: 'payment-runtime', fault: 'pod-kill', status: 'completed', startedAt: '2026-12-10 14:00', durationSec: 120 },
  { id: 'CD-002', nameKey: 'av.labData.chaos002', nameFallback: 'DB latency spike', target: 'mysql-primary', fault: 'latency', status: 'completed', startedAt: '2026-12-11 10:00', durationSec: 300 },
  { id: 'CD-003', nameKey: 'av.labData.chaos003', nameFallback: 'MQ partition', target: 'rabbitmq', fault: 'network-partition', status: 'scheduled', durationSec: 60 },
]

const statusConfig: Record<Drill['status'], { icon: typeof Clock; tone: BadgeTone; labelKey: string; fallback: string }> = {
  scheduled: { icon: Clock, tone: 'default', labelKey: 'av.lab.chaosScheduled', fallback: 'Scheduled (sample)' },
  completed: { icon: CheckCircle, tone: 'success', labelKey: 'av.lab.chaosCompleted', fallback: 'Completed (sample)' },
}

export default function ChaosDrillView() {
  const { t } = useTranslation()

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <LabNotice
        description={t('av.lab.chaosNotice', {
          defaultValue: 'Chaos engineering requires a dedicated platform (e.g. Litmus, Chaos Mesh). These drill rows are sample data only; start/stop controls are not connected and stay disabled.',
        })}
      />

      <Card
        title={t('av.chaosTitle', { defaultValue: 'Chaos Drills' })}
        extra={<SampleDataBadge />}
      >
        <div className="space-y-3">
          {MOCK_DRILLS.map((drill) => {
            const cfg = statusConfig[drill.status]
            const Icon = cfg.icon
            return (
              <div
                key={drill.id}
                className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between p-3 sm:p-4 rounded-md border border-surface-border bg-surface-subtle"
              >
                <div className="space-y-1 min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-xs text-surface-muted">{drill.id}</span>
                    <span className="text-sm font-medium text-surface-ink break-words">
                      {t(drill.nameKey, { defaultValue: drill.nameFallback })}
                    </span>
                    <Badge tone={cfg.tone} size="sm">
                      <Icon className="w-3.5 h-3.5" aria-hidden="true" />
                      {t(cfg.labelKey, { defaultValue: cfg.fallback })}
                    </Badge>
                    <SampleDataBadge />
                  </div>
                  <p className="text-xs text-surface-secondary break-all">
                    {t('av.lab.target', { defaultValue: 'Target' })}: <span title={drill.target}>{serviceDomainLabel(drill.target, t)}</span>
                    {' · '}
                    {t('av.lab.fault', { defaultValue: 'Fault' })}: <span className="font-mono">{drill.fault}</span>
                    {' · '}
                    {t('av.lab.duration', { defaultValue: 'Duration' })}: {drill.durationSec}s
                  </p>
                  {drill.startedAt && (
                    <p className="text-xs text-surface-muted">
                      {t('av.lab.sampleStartedAt', { defaultValue: 'Sample start time' })}: {drill.startedAt}
                    </p>
                  )}
                </div>
                <div className="flex flex-col items-start sm:items-end gap-1 shrink-0">
                  <button
                    type="button"
                    disabled
                    title={t('av.lab.controlsDisabled', { defaultValue: 'Control is not connected in this environment' })}
                    className="inline-flex items-center gap-1.5 min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-muted opacity-70 cursor-not-allowed"
                  >
                    <Play className="w-3.5 h-3.5" aria-hidden="true" />
                    {drill.status === 'scheduled'
                      ? t('av.lab.startDisabled', { defaultValue: 'Start (disabled)' })
                      : t('av.lab.completedDisabled', { defaultValue: 'Completed' })}
                  </button>
                  <span className="text-xs text-surface-muted text-left sm:text-right max-w-[200px]">
                    {t('av.lab.controlsDisabled', { defaultValue: 'Control is not connected in this environment' })}
                  </span>
                </div>
              </div>
            )
          })}
        </div>
      </Card>
    </div>
  )
}
