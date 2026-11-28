import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { Zap, ShieldAlert, RotateCcw, Play } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'

interface DrillStep {
  id: string
  name: string
  at: number
  status: 'pending' | 'running' | 'done'
  detail: string
}

const drillScenarios = [
  { id: 'redis-down', name: 'Disconnect Redis', target: 'inventory-service', impact: 'Stock check degraded to read-only cache', steps: 4 },
  { id: 'mq-lag', name: 'MQ Consumer Lag', target: 'notification-service', impact: 'SMS delayed, trigger consumer scale-out', steps: 3 },
  { id: 'gateway-timeout', name: 'Payment Gateway Timeout', target: 'payment-service', impact: 'Alipay channel circuit-break, switch to WeChat', steps: 4 },
]

export default function ChaosDrillView() {
  const { t } = useTranslation()
  const [activeScenario, setActiveScenario] = useState<string | null>(null)
  const [drilling, setDrilling] = useState(false)
  const [, setCurrentStep] = useState(0)
  const [bannerVisible, setBannerVisible] = useState(false)
  const [log, setLog] = useState<string[]>([])

  const scenario = drillScenarios.find(s => s.id === activeScenario)

  const startDrill = () => {
    if (!scenario) return
    setDrilling(true)
    setCurrentStep(0)
    setBannerVisible(false)
    setLog([`[${new Date().toLocaleTimeString()}] Drill started: ${scenario.name}`])
  }

  useEffect(() => {
    if (!drilling || !scenario) return
    const steps: DrillStep[] = scenario.id === 'redis-down' ? [
      { id: '1', name: 'Inject fault: Redis connection drop', at: 1000, status: 'pending', detail: 'iptables -A OUTPUT -p tcp --dport 6379 -j DROP' },
      { id: '2', name: 'Detect degradation', at: 3000, status: 'pending', detail: 'Circuit breaker OPEN detected' },
      { id: '3', name: 'Banner appears', at: 5000, status: 'pending', detail: 'Inventory read-only banner displayed on product page' },
      { id: '4', name: 'Recover', at: 8000, status: 'pending', detail: 'Restore Redis connection, banner disappears' },
    ] : scenario.id === 'mq-lag' ? [
      { id: '1', name: 'Inject fault: Slow consumer', at: 1000, status: 'pending', detail: 'Consumer delay increased to 5s/message' },
      { id: '2', name: 'Lag alert fires', at: 4000, status: 'pending', detail: 'Queue lag > 100 messages, N-02 alert triggered' },
      { id: '3', name: 'Scale consumers', at: 6000, status: 'pending', detail: 'HPA scaled consumers 2→4, lag recovered' },
    ] : [
      { id: '1', name: 'Inject fault: Alipay timeout', at: 1000, status: 'pending', detail: 'Alipay gateway latency > 5s' },
      { id: '2', name: 'Circuit breaker OPEN', at: 3000, status: 'pending', detail: 'Resilience4j CB open after 50% failure rate' },
      { id: '3', name: 'Fallback to WeChat', at: 5000, status: 'pending', detail: 'Payment routing switched to WeChat Pay' },
      { id: '4', name: 'Alipay recovered', at: 8000, status: 'pending', detail: 'Half-open probe success, CB closed' },
    ]

    const timers: ReturnType<typeof setTimeout>[] = []

    steps.forEach((step, i) => {
      const timer = setTimeout(() => {
        setCurrentStep(i)
        setLog(prev => [...prev, `[${new Date().toLocaleTimeString()}] ${step.name}: ${step.detail}`])
        if (scenario.id === 'redis-down' && i === 2) setBannerVisible(true)
        if (scenario.id === 'redis-down' && i === 3) setBannerVisible(false)
        if (i === steps.length - 1) {
          setDrilling(false)
          setLog(prev => [...prev, `[${new Date().toLocaleTimeString()}] Drill completed`])
        }
      }, step.at)
      timers.push(timer)
    })

    return () => timers.forEach(clearTimeout)
  }, [drilling, scenario])

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-lg font-semibold text-slate-800">Chaos Drill Sandbox</h2>
        <p className="text-sm text-slate-500 mt-1">Trigger fault injection → observe degradation → verify recovery</p>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
        {drillScenarios.map(s => (
          <Card
            key={s.id}
            className={`cursor-pointer transition-all ${activeScenario === s.id ? 'ring-2 ring-primary-400 bg-primary-50' : 'hover:bg-slate-50'}`}
            onClick={() => { setActiveScenario(s.id); setDrilling(false); setLog([]) }}
          >
            <div className="flex items-center gap-2 mb-2">
              <Zap className="w-4 h-4 text-amber-500" />
              <h3 className="text-sm font-semibold text-slate-800">{s.name}</h3>
            </div>
            <p className="text-xs text-slate-500">Target: {s.target}</p>
            <p className="text-xs text-slate-500 mt-1">Impact: {s.impact}</p>
          </Card>
        ))}
      </div>

      {scenario && (
        <div className="flex items-center gap-3">
          <Button onClick={startDrill} disabled={drilling}>
            {drilling ? <span className="flex items-center gap-1"><RotateCcw className="w-3 h-3 animate-spin" />Running...</span> : <span className="flex items-center gap-1"><Play className="w-3 h-3" />Start Drill</span>}
          </Button>
          <Badge tone="warning">Sandbox only</Badge>
        </div>
      )}

      {/* Simulated Banner */}
      {bannerVisible && (
        <div className="bg-amber-50 border border-amber-200 rounded-lg p-3 flex items-center gap-2">
          <ShieldAlert className="w-4 h-4 text-amber-600" />
          <span className="text-sm text-amber-800">
            <strong>Degradation active:</strong> Inventory service operating in read-only mode (Redis disconnected). Stock numbers may be stale.
          </span>
        </div>
      )}

      {/* Drill Log */}
      {log.length > 0 && (
        <Card title={t('av.drillLog')}>
          <div className="space-y-1 font-mono text-xs">
            {log.map((entry, i) => (
              <div key={i} className="text-slate-600">{entry}</div>
            ))}
          </div>
        </Card>
      )}

      {!activeScenario && (
        <div className="text-center py-12 text-slate-400">
          <Zap className="w-10 h-10 mx-auto mb-3 opacity-30" />
          <p className="text-sm">Select a chaos scenario to start the drill.</p>
        </div>
      )}
    </div>
  )
}
