import { useState } from 'react'

import { Plug, CheckCircle, XCircle, AlertTriangle } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'

interface Adapter {
  id: string
  name: string
  type: string
  status: 'connected' | 'disconnected' | 'degraded'
  version: string
  lastPing: string
}

const MOCK_ADAPTERS: Adapter[] = [
  { id: 'AD-001', name: 'oms-baison-adapter', type: 'OMS', status: 'connected', version: '2.1.0', lastPing: '2s ago' },
  { id: 'AD-002', name: 'pay-alipay-adapter', type: 'Payment', status: 'connected', version: '1.5.3', lastPing: '5s ago' },
  { id: 'AD-003', name: 'logi-sf-adapter', type: 'Logistics', status: 'degraded', version: '1.2.0', lastPing: '45s ago' },
  { id: 'AD-004', name: 'crm-webpower-adapter', type: 'CRM', status: 'disconnected', version: '1.0.0', lastPing: '1h ago' },
  { id: 'AD-005', name: 'fapiao-xforce-adapter', type: 'Fapiao', status: 'connected', version: '1.1.0', lastPing: '3s ago' },
]

const statusConfig = {
  connected: { icon: CheckCircle, tone: 'success' as const, label: 'Connected' },
  degraded: { icon: AlertTriangle, tone: 'warning' as const, label: 'Degraded' },
  disconnected: { icon: XCircle, tone: 'danger' as const, label: 'Disconnected' },
}

export default function AdapterGalleryView() {
  // useTranslation() 
  const [adapters] = useState<Adapter[]>(MOCK_ADAPTERS)

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-3 gap-4">
        <Card>
          <div className="text-2xl font-bold text-emerald-600">{adapters.filter(a => a.status === 'connected').length}</div>
          <div className="text-sm text-slate-500">Connected</div>
        </Card>
        <Card>
          <div className="text-2xl font-bold text-amber-500">{adapters.filter(a => a.status === 'degraded').length}</div>
          <div className="text-sm text-slate-500">Degraded</div>
        </Card>
        <Card>
          <div className="text-2xl font-bold text-red-500">{adapters.filter(a => a.status === 'disconnected').length}</div>
          <div className="text-sm text-slate-500">Disconnected</div>
        </Card>
      </div>

      <div className="grid grid-cols-2 gap-4">
        {adapters.map(adapter => {
          const cfg = statusConfig[adapter.status]
          const Icon = cfg.icon
          return (
            <Card key={adapter.id}>
              <div className="flex items-start justify-between">
                <div className="flex items-center gap-2">
                  <Plug className="w-5 h-5 text-slate-400" />
                  <span className="font-medium text-slate-800">{adapter.name}</span>
                </div>
                <Badge tone={cfg.tone}><Icon className="w-3 h-3 mr-1 inline" />{cfg.label}</Badge>
              </div>
              <div className="mt-3 text-sm text-slate-500 space-y-1">
                <div>Type: <span className="text-slate-700">{adapter.type}</span></div>
                <div>Version: <span className="font-mono text-slate-700">{adapter.version}</span></div>
                <div>Last Ping: <span className="text-slate-700">{adapter.lastPing}</span></div>
              </div>
            </Card>
          )
        })}
      </div>
    </div>
  )
}
