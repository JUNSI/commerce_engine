import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Play, RotateCcw, AlertTriangle, ArrowDown } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'

interface SagaStep {
  id: string
  name: string
  service: string
  status: 'completed' | 'failed' | 'compensating' | 'compensated' | 'paused'
  at: string
  compensation?: string
  compensationService?: string
}

const happyPath: SagaStep[] = [
  { id: '1', name: 'CreateOrder', service: 'order-service', status: 'completed', at: '10:00:00' },
  { id: '2', name: 'ReserveInventory', service: 'inventory-service', status: 'completed', at: '10:00:05' },
  { id: '3', name: 'RiskCheck', service: 'detection-service', status: 'completed', at: '10:00:08' },
  { id: '4', name: 'CreatePayment', service: 'payment-service', status: 'completed', at: '10:00:12' },
  { id: '5', name: 'ConfirmOrder', service: 'order-service', status: 'completed', at: '10:00:15' },
]

const failurePath: SagaStep[] = [
  { id: '1', name: 'CreateOrder', service: 'order-service', status: 'completed', at: '10:00:00' },
  { id: '2', name: 'ReserveInventory', service: 'inventory-service', status: 'completed', at: '10:00:05', compensation: 'ReleaseInventory', compensationService: 'inventory-service' },
  { id: '3', name: 'RiskCheck', service: 'detection-service', status: 'completed', at: '10:00:08' },
  { id: '4', name: 'CreatePayment', service: 'payment-service', status: 'failed', at: '10:00:12', compensation: 'ClosePayment', compensationService: 'payment-service' },
  { id: '5', name: 'ConfirmOrder', service: 'order-service', status: 'compensating', at: '10:00:15', compensation: 'CancelDraft', compensationService: 'order-service' },
]

const compensationReplay: SagaStep[] = [
  { id: '4', name: 'CreatePayment', service: 'payment-service', status: 'failed', at: '10:00:12' },
  { id: '4c', name: 'ClosePayment', service: 'payment-service', status: 'compensated', at: '10:00:18' },
  { id: '3', name: 'RiskCheck', service: 'detection-service', status: 'completed', at: '10:00:08' },
  { id: '2', name: 'ReserveInventory', service: 'inventory-service', status: 'completed', at: '10:00:05' },
  { id: '2c', name: 'ReleaseInventory', service: 'inventory-service', status: 'compensated', at: '10:00:22' },
  { id: '1', name: 'CreateOrder', service: 'order-service', status: 'completed', at: '10:00:00' },
  { id: '1c', name: 'CancelDraft', service: 'order-service', status: 'compensated', at: '10:00:26' },
]

export default function SagaCompensationView() {
  const { t } = useTranslation()
  const [mode, setMode] = useState<'happy' | 'failure' | 'replay'>('happy')
  const [playing, setPlaying] = useState(false)
  const [stepIndex, setStepIndex] = useState(0)

  const currentSteps = mode === 'happy' ? happyPath : mode === 'failure' ? failurePath : compensationReplay

  const handlePlay = () => {
    setPlaying(true)
    setStepIndex(0)
    const interval = setInterval(() => {
      setStepIndex(prev => {
        if (prev >= currentSteps.length - 1) {
          clearInterval(interval)
          setPlaying(false)
          return prev
        }
        return prev + 1
      })
    }, 800)
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-lg font-semibold text-slate-800">Saga Timeline & Compensation Replay</h2>
          <p className="text-sm text-slate-500 mt-1">Saga key: ORD20241120001 · Orchestrator: saga-orchestrator</p>
        </div>
        <div className="flex items-center gap-2">
          {(['happy', 'failure', 'replay'] as const).map(m => (
            <button
              key={m}
              onClick={() => { setMode(m); setStepIndex(0); setPlaying(false) }}
              className={`text-xs px-3 py-1.5 rounded-md font-medium ${mode === m ? 'bg-primary-100 text-primary-700' : 'text-slate-500 hover:bg-slate-100'}`}
            >
              {m === 'happy' ? 'Happy Path' : m === 'failure' ? 'Failure + Compensate' : 'Compensation Replay'}
            </button>
          ))}
        </div>
      </div>

      <div className="flex items-center gap-3">
        <Button size="sm" onClick={handlePlay} disabled={playing}>
          {playing ? <span className="flex items-center gap-1"><RotateCcw className="w-3 h-3 animate-spin" />Playing...</span> : <span className="flex items-center gap-1"><Play className="w-3 h-3" />Play</span>}
        </Button>
        {mode === 'replay' && (
          <Badge tone="warning"><ArrowDown className="w-3 h-3 mr-1" />Reverse order</Badge>
        )}
      </div>

      <Card>
        <div className="relative">
          <div className="absolute left-4 top-0 bottom-0 w-0.5 bg-slate-200" />
          <div className="space-y-3 ml-8">
            {currentSteps.map((step, i) => {
              const isActive = playing ? i <= stepIndex : true
              const isCompensation = step.id.includes('c')
              return (
                <div key={step.id} className={`relative transition-opacity ${isActive ? 'opacity-100' : 'opacity-30'}`}>
                  <div className={`absolute -left-[26px] top-1 w-3 h-3 rounded-full border-2 border-white ${
                    step.status === 'completed' ? 'bg-emerald-500' :
                    step.status === 'failed' ? 'bg-red-500' :
                    step.status === 'compensating' ? 'bg-amber-500 animate-pulse' :
                    step.status === 'compensated' ? 'bg-blue-500' : 'bg-slate-300'
                  }`} />
                  <div className="flex items-center gap-2 flex-wrap">
                    <span className="text-sm font-medium text-slate-700">{step.name}</span>
                    <Badge tone={
                      step.status === 'completed' ? 'success' :
                      step.status === 'failed' ? 'danger' :
                      step.status === 'compensating' ? 'warning' :
                      step.status === 'compensated' ? 'info' : 'default'
                    }>
                      {step.status}
                    </Badge>
                    {isCompensation && <Badge tone="info">compensation</Badge>}
                    <span className="text-xs text-slate-400">{step.service} · {step.at}</span>
                  </div>
                  {step.compensation && (
                    <div className="mt-1 text-xs text-slate-500">
                      Compensation action: <span className="font-medium text-slate-700">{step.compensation}</span> on {step.compensationService}
                    </div>
                  )}
                </div>
              )
            })}
          </div>
        </div>
      </Card>

      {mode === 'failure' && (
        <Card title={t('av.compensationTrigger')} className="border-red-200 bg-red-50">
          <div className="flex items-start gap-3">
            <AlertTriangle className="w-5 h-5 text-red-600 flex-shrink-0 mt-0.5" />
            <div className="text-sm">
              <p className="font-medium text-red-800">Payment creation failed (gateway timeout)</p>
              <p className="text-red-600 mt-1">Compensation chain triggered in reverse order:</p>
              <ol className="mt-2 space-y-1 text-red-700 list-decimal list-inside">
                <li>ClosePayment (payment-service)</li>
                <li>ReleaseInventory (inventory-service)</li>
                <li>CancelDraft (order-service)</li>
              </ol>
              <p className="mt-2 text-red-800 font-medium">Final state: COMPENSATED</p>
            </div>
          </div>
        </Card>
      )}

      {mode === 'replay' && (
        <Card title={t('av.reverseCompensationReplay')}>
          <p className="text-sm text-slate-600">
            This view replays the compensation chain in <strong>reverse execution order</strong> (newest → oldest).
            Each compensation step is idempotent and records its own audit log.
          </p>
        </Card>
      )}
    </div>
  )
}
