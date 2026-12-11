import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Network, Server, Database, Layers, Loader2 } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import { avApi } from '@/services/api'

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

function layoutNodes(nodes: any[]): Node[] {
  const typeRows: Record<string, number> = { runtime: 15, service: 40, adapter: 65, db: 85 }
  const typeCounts: Record<string, number> = {}
  const typeIndices: Record<string, number> = {}
  nodes.forEach(n => {
    const t = n.type as string
    typeCounts[t] = (typeCounts[t] || 0) + 1
  })
  return nodes.map(n => {
    const t = n.type as string
    typeIndices[t] = (typeIndices[t] || 0) + 1
    const count = typeCounts[t] || 1
    const idx = typeIndices[t] || 1
    const spacing = count > 1 ? 80 / (count - 1) : 0
    const x = count === 1 ? 50 : 10 + spacing * (idx - 1)
    const y = typeRows[t] || 50
    return {
      id: n.id,
      label: n.label,
      type: t as Node['type'],
      status: n.status,
      x,
      y,
    }
  })
}

export default function GraphView() {
  const { t } = useTranslation()
  const [selected, setSelected] = useState<string | null>(null)

  const { data: topoRes, isLoading } = useQuery({
    queryKey: ['avTopology'],
    queryFn: () => avApi.topology(),
  })

  const rawNodes = (topoRes?.data?.nodes || []) as any[]
  const rawEdges = (topoRes?.data?.edges || []) as any[]

  const nodes = layoutNodes(rawNodes)
  const edges: Edge[] = rawEdges.map((e: any) => ({
    from: e.from,
    to: e.to,
    label: e.label,
  }))

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-2">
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
        {isLoading && (
          <div className="flex items-center justify-center py-20 text-slate-400">
            <Loader2 className="w-5 h-5 animate-spin mr-2" /> Loading topology...
          </div>
        )}
        {!isLoading && (
          <>
            <div className="relative w-full h-96 bg-slate-50 rounded-lg border border-slate-200 overflow-hidden">
              <svg viewBox="0 0 100 100" className="w-full h-full" preserveAspectRatio="xMidYMid meet">
                {edges.map((e, i) => {
                  const from = nodes.find(n => n.id === e.from)
                  const to = nodes.find(n => n.id === e.to)
                  if (!from || !to) return null
                  return (
                    <g key={i}>
                      <line x1={from.x} y1={from.y} x2={to.x} y2={to.y} stroke="#cbd5e1" strokeWidth="0.3" />
                      <text x={(from.x + to.x) / 2} y={(from.y + to.y) / 2 - 1} fontSize="2" fill="#64748b">{e.label}</text>
                    </g>
                  )
                })}
                {nodes.map(n => {
                  const isSelected = selected === n.id
                  return (
                    <g key={n.id} onClick={() => setSelected(isSelected ? null : n.id)} className="cursor-pointer">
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
                  const node = nodes.find(n => n.id === selected)
                  if (!node) return null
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
          </>
        )}
      </Card>
    </div>
  )
}
