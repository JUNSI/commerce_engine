import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Network, Server, Database, Layers } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'

interface Node {
  id: string
  label: string
  type: 'runtime' | 'service' | 'adapter' | 'db'
  status: 'healthy' | 'degraded' | 'down'
  x: number
  y: number
}

interface Edge {
  from: string
  to: string
  label: string
}

const NODES: Node[] = [
  { id: 'cr', label: 'commerce-runtime', type: 'runtime', status: 'healthy', x: 50, y: 20 },
  { id: 'pr', label: 'payment-runtime', type: 'runtime', status: 'healthy', x: 20, y: 50 },
  { id: 'ir', label: 'integration-runtime', type: 'runtime', status: 'healthy', x: 80, y: 50 },
  { id: 'mr', label: 'management-runtime', type: 'runtime', status: 'degraded', x: 50, y: 80 },
  { id: 'os', label: 'order-service', type: 'service', status: 'healthy', x: 35, y: 35 },
  { id: 'ps', label: 'payment-service', type: 'service', status: 'healthy', x: 15, y: 65 },
  { id: 'db', label: 'MySQL Primary', type: 'db', status: 'healthy', x: 50, y: 50 },
  { id: 'mq', label: 'RabbitMQ', type: 'db', status: 'healthy', x: 65, y: 35 },
]

const EDGES: Edge[] = [
  { from: 'cr', to: 'os', label: 'REST' },
  { from: 'cr', to: 'db', label: 'JPA' },
  { from: 'pr', to: 'ps', label: 'REST' },
  { from: 'ir', to: 'mq', label: 'AMQP' },
  { from: 'mr', to: 'db', label: 'JPA' },
  { from: 'os', to: 'mq', label: 'Outbox' },
]

const typeIcon = {
  runtime: Layers,
  service: Server,
  adapter: Network,
  db: Database,
}

const statusTone = {
  healthy: 'success' as const,
  degraded: 'warning' as const,
  down: 'danger' as const,
}

export default function GraphView() {
  const { t } = useTranslation()
  const [selected, setSelected] = useState<string | null>(null)

  return (
    <div className="space-y-6">
      <div className="flex gap-2">
        {(['runtime', 'service', 'adapter', 'db'] as const).map(type => {
          const Icon = typeIcon[type]
          return (
            <Badge key={type} tone="default">
              <Icon className="w-3 h-3 mr-1 inline" />
              {type}
            </Badge>
          )
        })}
      </div>

      <Card title={t('av.graphTitle') || 'Service Topology'}>
        <div className="relative w-full h-96 bg-slate-50 rounded-lg border border-slate-200 overflow-hidden">
          <svg viewBox="0 0 100 100" className="w-full h-full" preserveAspectRatio="xMidYMid meet">
            {EDGES.map((e, i) => {
              const from = NODES.find(n => n.id === e.from)!
              const to = NODES.find(n => n.id === e.to)!
              return (
                <g key={i}>
                  <line x1={from.x} y1={from.y} x2={to.x} y2={to.y} stroke="#cbd5e1" strokeWidth="0.3" />
                  <text x={(from.x + to.x) / 2} y={(from.y + to.y) / 2 - 1} fontSize="2" fill="#64748b">{e.label}</text>
                </g>
              )
            })}
            {NODES.map(n => {
              // const Icon = typeIcon[n.type]
              const isSelected = selected === n.id
              return (
                <g key={n.id} onClick={() => setSelected(n.id)} className="cursor-pointer">
                  <rect x={n.x - 6} y={n.y - 3} width="12" height="6" rx="1"
                    fill={isSelected ? '#e0f2fe' : '#fff'}
                    stroke={isSelected ? '#0ea5e9' : '#cbd5e1'}
                    strokeWidth="0.3" />
                  <text x={n.x} y={n.y + 0.5} textAnchor="middle" fontSize="2" fill="#334155">{n.label}</text>
                  <circle cx={n.x + 5} cy={n.y - 2} r="0.8"
                    fill={n.status === 'healthy' ? '#10b981' : n.status === 'degraded' ? '#f59e0b' : '#ef4444'} />
                </g>
              )
            })}
          </svg>
        </div>

        {selected && (
          <div className="mt-4 p-3 bg-slate-50 rounded-lg border border-slate-200">
            {(() => {
              const node = NODES.find(n => n.id === selected)!
              return (
                <div className="flex items-center gap-3">
                  <span className="font-medium text-slate-700">{node.label}</span>
                  <Badge tone={statusTone[node.status]}>{node.status}</Badge>
                  <span className="text-xs text-slate-400">type: {node.type}</span>
                </div>
              )
            })()}
          </div>
        )}
      </Card>
    </div>
  )
}
