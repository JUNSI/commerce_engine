import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Monitor, Play, Pause, SkipForward, RotateCcw } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'

interface Scene {
  id: string
  name: string
  description: string
  durationSec: number
  status: 'ready' | 'playing' | 'paused' | 'done'
}

const MOCK_SCENES: Scene[] = [
  { id: 'TH-001', name: 'Customer places order', description: 'Full checkout flow from cart to order confirmation', durationSec: 15, status: 'done' },
  { id: 'TH-002', name: 'Payment succeeds', description: 'Alipay callback and order status transition to PAID', durationSec: 10, status: 'playing' },
  { id: 'TH-003', name: 'Inventory allocated', description: 'OMS allocation and stock reservation conversion', durationSec: 12, status: 'ready' },
  { id: 'TH-004', name: 'Order shipped', description: 'Logistics update and tracking number assignment', durationSec: 8, status: 'ready' },
]

const statusConfig = {
  ready: { icon: Play, tone: "default" as const, label: 'Ready' },
  playing: { icon: Monitor, tone: 'warning' as const, label: 'Playing' },
  paused: { icon: Pause, tone: "default" as const, label: 'Paused' },
  done: { icon: Play, tone: 'success' as const, label: 'Done' },
}

export default function TheaterView() {
  const { t } = useTranslation()
  const [scenes, setScenes] = useState<Scene[]>(MOCK_SCENES)

  const playScene = (id: string) => {
    setScenes(prev => prev.map(s => s.id === id ? { ...s, status: 'playing' as const } : s))
    setTimeout(() => {
      setScenes(prev => prev.map(s => s.id === id ? { ...s, status: 'done' as const } : s))
    }, 2000)
  }

  return (
    <div className="space-y-6">
      <Card title={t('av.theaterTitle') || 'Demo Theater'}>
        <div className="space-y-4">
          {scenes.map((scene, index) => {
            const cfg = statusConfig[scene.status]
            const Icon = cfg.icon
            return (
              <div key={scene.id} className="flex items-center gap-4 p-4 bg-slate-50 rounded-lg border border-slate-200">
                <div className="flex-shrink-0 w-8 h-8 rounded-full bg-slate-200 flex items-center justify-center text-sm font-bold text-slate-600">
                  {index + 1}
                </div>
                <div className="flex-1">
                  <div className="flex items-center gap-2">
                    <span className="font-medium text-slate-800">{scene.name}</span>
                    <Badge tone={cfg.tone}><Icon className="w-3 h-3 mr-1 inline" />{cfg.label}</Badge>
                  </div>
                  <p className="text-sm text-slate-500">{scene.description}</p>
                </div>
                <div className="text-xs text-slate-400 font-mono">{scene.durationSec}s</div>
                <div className="flex gap-2">
                  {scene.status === 'ready' && (
                    <Button size="sm" onClick={() => playScene(scene.id)}><Play className="w-3 h-3 mr-1" />Play</Button>
                  )}
                  {scene.status === 'playing' && (
                    <Button size="sm" variant="ghost"><Pause className="w-3 h-3 mr-1" />Pause</Button>
                  )}
                  {scene.status === 'done' && (
                    <Button size="sm" variant="ghost" onClick={() => playScene(scene.id)}><RotateCcw className="w-3 h-3 mr-1" />Replay</Button>
                  )}
                  <Button size="sm" variant="ghost"><SkipForward className="w-3 h-3" /></Button>
                </div>
              </div>
            )
          })}
        </div>
      </Card>
    </div>
  )
}
