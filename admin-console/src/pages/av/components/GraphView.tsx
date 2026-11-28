import { useState, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { Loader2, Activity } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Input from '@/components/ui/Input'
import { avApi } from '@/services/api'

interface DepNode {
  id: string
  label: string
  type: 'service' | 'bff' | 'adapter' | 'orchestrator'
}

interface DepEdge {
  from: string
  to: string
  type: 'sync' | 'event' | 'saga'
  label: string
  qps?: number
  errorRate?: number
}

const NODES: DepNode[] = [
  { id: 'saga-orchestrator', label: 'Saga Orchestrator', type: 'orchestrator' },
  { id: 'bff-web', label: 'BFF Web', type: 'bff' },
  { id: 'bff-pos', label: 'BFF POS', type: 'bff' },
  { id: 'bff-crc', label: 'BFF CRC', type: 'bff' },
  { id: 'admin-bff', label: 'Admin BFF', type: 'bff' },
  { id: 'order', label: 'Order Service', type: 'service' },
  { id: 'payment', label: 'Payment Service', type: 'service' },
  { id: 'inventory', label: 'Inventory Service', type: 'service' },
  { id: 'catalog', label: 'Catalog Service', type: 'service' },
  { id: 'customer', label: 'Customer Service', type: 'service' },
  { id: 'cart', label: 'Cart Service', type: 'service' },
  { id: 'campaign', label: 'Campaign Service', type: 'service' },
  { id: 'delivery', label: 'Delivery Service', type: 'service' },
  { id: 'compliance', label: 'Compliance Service', type: 'service' },
  { id: 'detection', label: 'Detection Service', type: 'service' },
  { id: 'care', label: 'Care Service', type: 'service' },
  { id: 'notification', label: 'Notification Service', type: 'service' },
  { id: 'fapiao', label: 'Fapiao Service', type: 'service' },
  { id: 'oms-adapter', label: 'OMS Adapters', type: 'adapter' },
  { id: 'cdc-relay', label: 'CDC Relay', type: 'adapter' },
  { id: 'store-consumer', label: 'Store Consumer', type: 'adapter' },
  { id: 'catalog-consumer', label: 'Catalog Consumer', type: 'adapter' },
]

const EDGES: DepEdge[] = [
  { from: 'saga-orchestrator', to: 'inventory', type: 'saga', label: 'Reserve/Release', qps: 120, errorRate: 0.01 },
  { from: 'saga-orchestrator', to: 'payment', type: 'saga', label: 'Create/Close/Refund', qps: 95, errorRate: 0.02 },
  { from: 'saga-orchestrator', to: 'detection', type: 'saga', label: 'RiskCheck', qps: 200, errorRate: 0.00 },
  { from: 'saga-orchestrator', to: 'compliance', type: 'saga', label: 'ComplianceCheck', qps: 200, errorRate: 0.00 },
  { from: 'saga-orchestrator', to: 'order', type: 'saga', label: 'Confirm/CancelDraft', qps: 120, errorRate: 0.01 },
  { from: 'saga-orchestrator', to: 'care', type: 'saga', label: 'CheckExchange', qps: 30, errorRate: 0.00 },
  { from: 'saga-orchestrator', to: 'cart', type: 'saga', label: 'Create/Close', qps: 80, errorRate: 0.01 },
  { from: 'bff-web', to: 'catalog', type: 'sync', label: 'GET /products', qps: 2500, errorRate: 0.05 },
  { from: 'bff-web', to: 'inventory', type: 'sync', label: 'GET /availability', qps: 1800, errorRate: 0.12 },
  { from: 'bff-web', to: 'campaign', type: 'sync', label: 'POST /trials', qps: 600, errorRate: 0.03 },
  { from: 'bff-web', to: 'customer', type: 'sync', label: 'GET /profile', qps: 1500, errorRate: 0.01 },
  { from: 'bff-web', to: 'delivery', type: 'sync', label: 'GET /shipping', qps: 900, errorRate: 0.02 },
  { from: 'bff-web', to: 'store-consumer', type: 'sync', label: 'GET /channels', qps: 400, errorRate: 0.01 },
  { from: 'bff-web', to: 'compliance', type: 'sync', label: 'POST /validate', qps: 500, errorRate: 0.00 },
  { from: 'bff-pos', to: 'cart', type: 'sync', label: 'GET/POST /in-store', qps: 300, errorRate: 0.01 },
  { from: 'bff-pos', to: 'order', type: 'sync', label: 'GET ES views', qps: 200, errorRate: 0.01 },
  { from: 'bff-pos', to: 'campaign', type: 'sync', label: 'GET /points', qps: 150, errorRate: 0.00 },
  { from: 'bff-crc', to: 'customer', type: 'sync', label: 'GET /view360', qps: 80, errorRate: 0.01 },
  { from: 'admin-bff', to: 'order', type: 'sync', label: '/admin/api/v1/*', qps: 50, errorRate: 0.00 },
  { from: 'admin-bff', to: 'payment', type: 'sync', label: '/admin/api/v1/*', qps: 40, errorRate: 0.00 },
  { from: 'admin-bff', to: 'inventory', type: 'sync', label: '/admin/api/v1/*', qps: 30, errorRate: 0.00 },
  { from: 'order', to: 'oms-adapter', type: 'event', label: 'order.paid', qps: 120, errorRate: 0.00 },
  { from: 'inventory', to: 'oms-adapter', type: 'event', label: 'oms.allocated', qps: 80, errorRate: 0.00 },
  { from: 'notification', to: 'order', type: 'event', label: 'order.*', qps: 200, errorRate: 0.00 },
  { from: 'campaign', to: 'order', type: 'event', label: 'order.fulfilled', qps: 60, errorRate: 0.00 },
  { from: 'fapiao', to: 'order', type: 'event', label: 'order.paid', qps: 100, errorRate: 0.00 },
  { from: 'care', to: 'order', type: 'event', label: 'order.return', qps: 20, errorRate: 0.00 },
]

const nodeHealth: Record<string, { healthy: boolean; reason?: string }> = {
  inventory: { healthy: false, reason: 'Circuit breaker OPEN' },
  payment: { healthy: true },
  order: { healthy: true },
  catalog: { healthy: true },
  'oms-adapter': { healthy: true },
}

const nodeColor: Record<string, string> = {
  orchestrator: 'bg-rose-100 text-rose-700 border-rose-200',
  bff: 'bg-blue-100 text-blue-700 border-blue-200',
  service: 'bg-emerald-100 text-emerald-700 border-emerald-200',
  adapter: 'bg-amber-100 text-amber-700 border-amber-200',
}

const edgeColor: Record<string, string> = {
  sync: '#3b82f6',
  event: '#10b981',
  saga: '#f43f5e',
}

export default function GraphView() {
  const { t } = useTranslation()
  const [selectedNode, setSelectedNode] = useState<string | null>(null)
  const [filter, setFilter] = useState('')

  const { data: metricsData, isLoading: metricsLoading } = useQuery({
    queryKey: ['avMetrics'],
    queryFn: avApi.metrics,
    refetchInterval: 5000,
  })

  const filteredNodes = useMemo(() => {
    if (!filter) return NODES
    const f = filter.toLowerCase()
    return NODES.filter(n => n.label.toLowerCase().includes(f) || n.id.toLowerCase().includes(f))
  }, [filter])

  const filteredNodeIds = useMemo(() => new Set(filteredNodes.map(n => n.id)), [filteredNodes])

  const visibleEdges = useMemo(() => {
    return EDGES.filter(e => filteredNodeIds.has(e.from) && filteredNodeIds.has(e.to))
  }, [filteredNodeIds])

  const impactNodes = useMemo(() => {
    if (!selectedNode) return new Set<string>()
    const visited = new Set<string>()
    const queue = [selectedNode]
    while (queue.length) {
      const cur = queue.shift()!
      if (visited.has(cur)) continue
      visited.add(cur)
      EDGES.filter(e => e.from === cur).forEach(e => queue.push(e.to))
    }
    return visited
  }, [selectedNode])

  const impactedBy = useMemo(() => {
    if (!selectedNode) return new Set<string>()
    const visited = new Set<string>()
    const queue = [selectedNode]
    while (queue.length) {
      const cur = queue.shift()!
      if (visited.has(cur)) continue
      visited.add(cur)
      EDGES.filter(e => e.to === cur).forEach(e => queue.push(e.from))
    }
    return visited
  }, [selectedNode])

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-3">
        <Input
          placeholder={t('common.filterServices')}
          value={filter}
          onChange={e => { setFilter(e.target.value); setSelectedNode(null) }}
          className="w-72"
        />
        {selectedNode && (
          <button
            onClick={() => setSelectedNode(null)}
            className="text-sm text-slate-500 hover:text-slate-700"
          >
            Clear selection
          </button>
        )}
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        <div className="lg:col-span-2 space-y-4">
          <Card title={t('av.dependencyGraph')} extra={
            <div className="flex items-center gap-3 text-xs">
              <span className="flex items-center gap-1"><span className="w-3 h-0.5 bg-blue-500" />Sync</span>
              <span className="flex items-center gap-1"><span className="w-3 h-0.5 bg-emerald-500" />Event</span>
              <span className="flex items-center gap-1"><span className="w-3 h-0.5 bg-rose-500" />Saga</span>
            </div>
          }>
            <div className="relative h-[500px] bg-slate-50 rounded-lg overflow-auto">
              <svg width="800" height="500" className="absolute inset-0">
                {visibleEdges.map((e, i) => {
                  const fromIdx = NODES.findIndex(n => n.id === e.from)
                  const toIdx = NODES.findIndex(n => n.id === e.to)
                  const fx = 60 + (fromIdx % 4) * 180
                  const fy = 40 + Math.floor(fromIdx / 4) * 80
                  const tx = 60 + (toIdx % 4) * 180
                  const ty = 40 + Math.floor(toIdx / 4) * 80
                  const isHighlighted = selectedNode && (impactNodes.has(e.to) || impactedBy.has(e.from))
                  const strokeWidth = Math.max(1, Math.min(4, (e.qps || 100) / 400))
                  const strokeColor = (e.errorRate || 0) > 0.1 ? '#ef4444' : edgeColor[e.type]
                  return (
                    <g key={i} opacity={selectedNode && !isHighlighted ? 0.15 : 0.85}>
                      <line x1={fx} y1={fy} x2={tx} y2={ty} stroke={strokeColor} strokeWidth={isHighlighted ? strokeWidth + 1.5 : strokeWidth} markerEnd="url(#arrow)" />
                      {e.errorRate !== undefined && e.errorRate > 0 && (
                        <text x={(fx+tx)/2} y={(fy+ty)/2 - 4} fontSize="9" fill="#64748b" textAnchor="middle">{(e.errorRate * 100).toFixed(0)}%</text>
                      )}
                    </g>
                  )
                })}
                <defs>
                  <marker id="arrow" markerWidth="8" markerHeight="6" refX="7" refY="3" orient="auto">
                    <path d="M0,0 L8,3 L0,6 Z" fill="#94a3b8" />
                  </marker>
                </defs>
              </svg>
              {filteredNodes.map((n, i) => {
                const x = 20 + (i % 4) * 180
                const y = 20 + Math.floor(i / 4) * 80
                const isSelected = selectedNode === n.id
                const inImpact = impactNodes.has(n.id)
                const inImpactBy = impactedBy.has(n.id)
                const health = nodeHealth[n.id]
                return (
                  <button
                    key={n.id}
                    onClick={() => setSelectedNode(isSelected ? null : n.id)}
                    className={`absolute px-2 py-1 rounded-md border text-xs font-medium transition-all ${nodeColor[n.type]} ${isSelected ? 'ring-2 ring-offset-1 ring-slate-400 scale-110 z-10' : ''} ${inImpact || inImpactBy ? 'opacity-100' : selectedNode ? 'opacity-30' : 'opacity-100'} ${health && !health.healthy ? 'border-red-300 bg-red-50' : ''}`}
                    style={{ left: x, top: y }}
                  >
                    <span className="flex items-center gap-1">
                      {n.label}
                      {health && !health.healthy && <span className="w-1.5 h-1.5 rounded-full bg-red-500 animate-pulse" />}
                    </span>
                  </button>
                )
              })}
            </div>
          </Card>
        </div>

        <div className="space-y-4">
          <Card title={selectedNode ? `Impact: ${NODES.find(n => n.id === selectedNode)?.label}` : 'Select a service'}>
            {selectedNode ? (
              <div className="space-y-4">
                <div>
                  <h4 className="text-xs font-semibold text-slate-500 uppercase mb-2">Downstream (explodes to)</h4>
                  <div className="flex flex-wrap gap-2">
                    {Array.from(impactNodes).filter(id => id !== selectedNode).map(id => (
                      <Badge key={id} tone="warning">{NODES.find(n => n.id === id)?.label}</Badge>
                    ))}
                    {impactNodes.size <= 1 && <span className="text-xs text-slate-400">No downstream</span>}
                  </div>
                </div>
                <div>
                  <h4 className="text-xs font-semibold text-slate-500 uppercase mb-2">Upstream (impacted by)</h4>
                  <div className="flex flex-wrap gap-2">
                    {Array.from(impactedBy).filter(id => id !== selectedNode).map(id => (
                      <Badge key={id} tone="info">{NODES.find(n => n.id === id)?.label}</Badge>
                    ))}
                    {impactedBy.size <= 1 && <span className="text-xs text-slate-400">No upstream</span>}
                  </div>
                </div>
                <div>
                  <h4 className="text-xs font-semibold text-slate-500 uppercase mb-2">Direct edges</h4>
                  <div className="space-y-1">
                    {EDGES.filter(e => e.from === selectedNode || e.to === selectedNode).map((e, i) => (
                      <div key={i} className="text-xs flex items-center gap-2">
                        <span className="w-2 h-2 rounded-full" style={{ background: edgeColor[e.type] }} />
                        <span className="text-slate-600">{e.from === selectedNode ? '→' : '←'} {e.label}</span>
                        <span className="text-slate-400">({e.type})</span>
                      </div>
                    ))}
                  </div>
                </div>
              </div>
            ) : (
              <p className="text-sm text-slate-400">Click a node in the graph to see explosion radius.</p>
            )}
          </Card>

          <Card title={t('av.liveMetrics')} extra={metricsLoading ? <Loader2 className="w-3 h-3 animate-spin text-slate-400" /> : <Activity className="w-3 h-3 text-emerald-500" />}>
            <div className="grid grid-cols-2 gap-3">
              <div className="bg-slate-50 rounded-lg p-3 text-center">
                <div className="text-2xl font-bold text-slate-800">{NODES.length}</div>
                <div className="text-xs text-slate-500">Services</div>
              </div>
              <div className="bg-slate-50 rounded-lg p-3 text-center">
                <div className="text-2xl font-bold text-slate-800">{EDGES.length}</div>
                <div className="text-xs text-slate-500">Dependencies</div>
              </div>
              <div className="bg-slate-50 rounded-lg p-3 text-center">
                <div className="text-2xl font-bold text-blue-600">{metricsData?.totalOrders24h ?? '--'}</div>
                <div className="text-xs text-slate-500">Orders (24h)</div>
              </div>
              <div className="bg-slate-50 rounded-lg p-3 text-center">
                <div className="text-2xl font-bold text-emerald-600">{metricsData?.paymentSuccessRate !== undefined ? metricsData.paymentSuccessRate + '%' : '--'}</div>
                <div className="text-xs text-slate-500">Pay Success</div>
              </div>
              <div className="bg-slate-50 rounded-lg p-3 text-center">
                <div className="text-2xl font-bold text-amber-600">{metricsData?.avgOrderAmount24h !== undefined ? '¥' + Math.round(metricsData.avgOrderAmount24h) : '--'}</div>
                <div className="text-xs text-slate-500">Avg Amount</div>
              </div>
              <div className="bg-slate-50 rounded-lg p-3 text-center">
                <div className="text-2xl font-bold text-rose-600">{metricsData?.activeSagaInstances ?? '--'}</div>
                <div className="text-xs text-slate-500">Active Sagas</div>
              </div>
            </div>
            <div className="mt-3 space-y-1.5">
              <p className="text-xs font-medium text-slate-500">Pending Items</p>
              <div className="flex items-center justify-between text-xs">
                <span className="text-slate-600">Approvals</span>
                <span className="font-medium">{metricsData?.pendingApprovals ?? 0}</span>
              </div>
              <div className="flex items-center justify-between text-xs">
                <span className="text-slate-600">Care Tickets</span>
                <span className="font-medium">{metricsData?.openCareTickets ?? 0}</span>
              </div>
              <div className="flex items-center justify-between text-xs">
                <span className="text-slate-600">Discrepancies</span>
                <span className="font-medium">{metricsData?.discrepancyRecords ?? 0}</span>
              </div>
            </div>
            {metricsData?.timestamp && (
              <p className="text-[10px] text-slate-400 mt-2 text-right">Updated: {metricsData.timestamp}</p>
            )}
          </Card>
        </div>
      </div>
    </div>
  )
}
