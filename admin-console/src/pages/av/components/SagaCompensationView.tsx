import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { AlertTriangle, ArrowUpRight, CheckCircle, GitBranch, RotateCcw } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import { LabNotice, SampleDataBadge } from './SampleData'

interface SagaInstance {
  id: string
  sagaType: string
  status: 'active' | 'compensating' | 'completed' | 'failed'
  steps: number
  completedSteps: number
  startedAt: string
}

const MOCK_SAGAS: SagaInstance[] = [
  { id: 'SG-a1b2c3', sagaType: 'place-order', status: 'completed', steps: 5, completedSteps: 5, startedAt: '2026-12-11 09:00' },
  { id: 'SG-d4e5f6', sagaType: 'return-refund', status: 'compensating', steps: 4, completedSteps: 2, startedAt: '2026-12-11 09:15' },
  { id: 'SG-g7h8i9', sagaType: 'place-order', status: 'active', steps: 5, completedSteps: 3, startedAt: '2026-12-11 09:30' },
  { id: 'SG-j0k1l2', sagaType: 'exchange', status: 'failed', steps: 6, completedSteps: 1, startedAt: '2026-12-11 08:45' },
]

const statusConfig: Record<SagaInstance['status'], { icon: typeof GitBranch; tone: BadgeTone; labelKey: string; fallback: string }> = {
  active: { icon: GitBranch, tone: 'info', labelKey: 'av.lab.sagaActive', fallback: 'Active' },
  compensating: { icon: RotateCcw, tone: 'warning', labelKey: 'av.lab.sagaCompensating', fallback: 'Compensating' },
  completed: { icon: CheckCircle, tone: 'success', labelKey: 'av.lab.sagaCompleted', fallback: 'Completed' },
  failed: { icon: AlertTriangle, tone: 'danger', labelKey: 'av.lab.sagaFailed', fallback: 'Failed' },
}

export default function SagaCompensationView() {
  const { t } = useTranslation()

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <LabNotice
        description={t('av.lab.sagaNotice', {
          defaultValue: 'Saga compensation is handled automatically by the saga orchestrator. These rows are sample data; manual compensation actions are not connected here and are disabled.',
        })}
      />

      <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
        <div className="min-w-0">
          <h2 className="text-lg font-semibold text-surface-ink">
            {t('av.sagaTitle', { defaultValue: 'Saga Compensation' })}
          </h2>
        </div>
        <Link
          to="/sc/saga-management"
          className="inline-flex shrink-0 items-center justify-center gap-1.5 min-h-[40px] px-3 py-2 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
        >
          {t('av.lab.openSagaOrchestration', { defaultValue: 'Open Saga Orchestration' })}
          <ArrowUpRight className="w-3.5 h-3.5" aria-hidden="true" />
        </Link>
      </div>

      <Card
        title={t('av.lab.sampleSagaRows', { defaultValue: 'Sample Saga Instances' })}
        extra={<SampleDataBadge />}
      >
        <div className="space-y-3">
          {MOCK_SAGAS.map((saga) => {
            const cfg = statusConfig[saga.status]
            const Icon = cfg.icon
            const progress = saga.steps > 0 ? Math.round((saga.completedSteps / saga.steps) * 100) : 0
            return (
              <div key={saga.id} className="p-3 sm:p-4 bg-surface-subtle rounded-md border border-surface-border">
                <div className="flex flex-wrap items-center justify-between gap-2 mb-2">
                  <div className="flex flex-wrap items-center gap-2 min-w-0">
                    <span className="font-mono text-xs text-surface-muted">{saga.id}</span>
                    <span className="text-sm font-medium text-surface-ink break-all">{saga.sagaType}</span>
                    <Badge tone={cfg.tone} size="sm">
                      <Icon className="w-3.5 h-3.5" aria-hidden="true" />
                      {t(cfg.labelKey, { defaultValue: cfg.fallback })}
                    </Badge>
                    <SampleDataBadge />
                  </div>
                  <div className="text-xs text-surface-muted">{saga.startedAt}</div>
                </div>
                <div className="flex items-center gap-3">
                  <div
                    className="flex-1 h-2 bg-surface-border rounded-full overflow-hidden"
                    role="progressbar"
                    aria-valuenow={progress}
                    aria-valuemin={0}
                    aria-valuemax={100}
                    aria-label={t('av.lab.sampleProgress', { defaultValue: 'Sample step progress' })}
                  >
                    <div className="h-full bg-primary-700 rounded-full" style={{ width: `${progress}%` }} />
                  </div>
                  <span className="text-xs text-surface-secondary font-mono">{saga.completedSteps}/{saga.steps}</span>
                </div>
                {saga.status === 'failed' && (
                  <div className="mt-3 flex flex-col sm:flex-row sm:items-center gap-2">
                    <button
                      type="button"
                      disabled
                      title={t('av.lab.controlsDisabled', { defaultValue: 'Control is not connected in this environment' })}
                      className="inline-flex items-center justify-center gap-1.5 min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-muted opacity-70 cursor-not-allowed"
                    >
                      <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" />
                      {t('av.lab.compensateDisabled', { defaultValue: 'Compensate (disabled)' })}
                    </button>
                    <span className="text-xs text-surface-muted">
                      {t('av.lab.sagaDisabledReason', {
                        defaultValue: 'Use Saga Orchestration above for real saga controls.',
                      })}
                    </span>
                  </div>
                )}
              </div>
            )
          })}
        </div>
      </Card>
    </div>
  )
}
