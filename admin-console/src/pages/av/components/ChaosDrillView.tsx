import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Zap, Play, Square, CheckCircle, XCircle, Clock, Construction } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'

interface Drill {
  id: string
  name: string
  target: string
  fault: string
  status: 'scheduled' | 'running' | 'completed' | 'failed'
  startedAt?: string
  durationSec: number
}

const MOCK_DRILLS: Drill[] = [
  { id: 'CD-001', name: 'Kill payment pod', target: 'payment-runtime', fault: 'pod-kill', status: 'completed', startedAt: '2026-12-10 14:00', durationSec: 120 },
  { id: 'CD-002', name: 'DB latency spike', target: 'mysql-primary', fault: 'latency', status: 'running', startedAt: '2026-12-11 10:00', durationSec: 300 },
  { id: 'CD-003', name: 'MQ partition', target: 'rabbitmq', fault: 'network-partition', status: 'scheduled', durationSec: 60 },
]

const statusConfig = {
  scheduled: { icon: Clock, tone: "default" as const, label: 'Scheduled' },
  running: { icon: Zap, tone: 'warning' as const, label: 'Running' },
  completed: { icon: CheckCircle, tone: 'success' as const, label: 'Completed' },
  failed: { icon: XCircle, tone: 'danger' as const, label: 'Failed' },
}

export default function ChaosDrillView() {
  const { t } = useTranslation()
  const [drills] = useState<Drill[]>(MOCK_DRILLS)

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-2 p-3 bg-amber-50 border border-amber-200 rounded-lg text-amber-800 text-sm">
        <Construction className="w-4 h-4 flex-shrink-0" />
        <span>Chaos engineering drills require a dedicated chaos platform (e.g., Litmus, Chaos Mesh). Integration planned for Phase 2.</span>
      </div>

      <Card title={t('av.chaosTitle') || 'Chaos Drills'}>
        <div className="space-y-4">
          {drills.map(drill => {
            const cfg = statusConfig[drill.status]
            const Icon = cfg.icon
            return (
              <div key={drill.id} className="flex items-center justify-between p-4 bg-slate-50 rounded-lg border border-slate-200">
                <div className="space-y-1">
                  <div className="flex items-center gap-2">
                    <span className="font-mono text-sm text-slate-500">{drill.id}</span>
                    <span className="font-medium text-slate-800">{drill.name}</span>
                    <Badge tone={cfg.tone}><Icon className="w-3 h-3 mr-1 inline" />{cfg.label}</Badge>
                  </div>
                  <div className="text-xs text-slate-500">
                    Target: <span className="font-mono">{drill.target}</span> · Fault: <span className="font-mono">{drill.fault}</span> · Duration: {drill.durationSec}s
                  </div>
                  {drill.startedAt && (
                    <div className="text-xs text-slate-400">Started: {drill.startedAt}</div>
                  )}
                </div>
                <div className="flex gap-2">
                  {drill.status === 'scheduled' && (
                    <Button size="sm" disabled title="Chaos platform not integrated"><Play className="w-3 h-3 mr-1" />Start</Button>
                  )}
                  {drill.status === 'running' && (
                    <Button size="sm" variant="danger" disabled title="Chaos platform not integrated"><Square className="w-3 h-3 mr-1" />Stop</Button>
                  )}
                </div>
              </div>
            )
          })}
        </div>
      </Card>
    </div>
  )
}
