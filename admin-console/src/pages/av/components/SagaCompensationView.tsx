import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { GitBranch, RotateCcw, CheckCircle, AlertTriangle, Construction } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'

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

const statusConfig = {
  active: { icon: GitBranch, tone: "default" as const, label: 'Active' },
  compensating: { icon: RotateCcw, tone: 'warning' as const, label: 'Compensating' },
  completed: { icon: CheckCircle, tone: 'success' as const, label: 'Completed' },
  failed: { icon: AlertTriangle, tone: 'danger' as const, label: 'Failed' },
}

export default function SagaCompensationView() {
  const { t } = useTranslation()
  const [sagas] = useState<SagaInstance[]>(MOCK_SAGAS)

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-2 p-3 bg-amber-50 border border-amber-200 rounded-lg text-amber-800 text-sm">
        <Construction className="w-4 h-4 flex-shrink-0" />
        <span>Saga compensation is handled automatically by the saga orchestrator. Manual intervention UI is for emergency overrides only — use the OC saga tab for detailed control.</span>
      </div>

      <Card title={t('av.sagaTitle') || 'Saga Compensation'}>
        <div className="space-y-4">
          {sagas.map(saga => {
            const cfg = statusConfig[saga.status]
            const Icon = cfg.icon
            const progress = Math.round((saga.completedSteps / saga.steps) * 100)
            return (
              <div key={saga.id} className="p-4 bg-slate-50 rounded-lg border border-slate-200">
                <div className="flex items-center justify-between mb-2">
                  <div className="flex items-center gap-2">
                    <span className="font-mono text-sm text-slate-500">{saga.id}</span>
                    <span className="font-medium text-slate-800">{saga.sagaType}</span>
                    <Badge tone={cfg.tone}><Icon className="w-3 h-3 mr-1 inline" />{cfg.label}</Badge>
                  </div>
                  <div className="text-xs text-slate-400">{saga.startedAt}</div>
                </div>
                <div className="flex items-center gap-3">
                  <div className="flex-1 h-2 bg-slate-200 rounded-full overflow-hidden">
                    <div className="h-full bg-primary-500 rounded-full transition-all" style={{ width: `${progress}%` }} />
                  </div>
                  <span className="text-xs text-slate-500 font-mono">{saga.completedSteps}/{saga.steps}</span>
                </div>
                {saga.status === 'failed' && (
                  <div className="mt-2 flex gap-2">
                    <Button size="sm" variant="danger" disabled title="Use OC saga tab for manual compensation"><RotateCcw className="w-3 h-3 mr-1" />Compensate</Button>
                    <Button size="sm" variant="ghost" disabled>View Log</Button>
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
