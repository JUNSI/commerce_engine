import { useEffect, useId, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Database, Layers, Network, RefreshCw, Server } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'
import PageState from '@/components/PageState'
import { avApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'

type NodeType = 'runtime' | 'service' | 'adapter' | 'db' | 'other'
type NodeStatus = 'healthy' | 'degraded' | 'down' | 'unknown'

interface TopologyNode {
  id: string
  label: string
  type: NodeType
  rawType: string
  status: NodeStatus
  rawStatus: string
  responseTimeMs?: number
}

interface TopologyEdge {
  from: string
  to: string
  label: string
}

const LAYERS: NodeType[] = ['runtime', 'service', 'adapter', 'db', 'other']

const typeIcon: Record<NodeType, typeof Server> = {
  runtime: Layers,
  service: Server,
  adapter: Network,
  db: Database,
  other: Server,
}

const statusMeta: Record<NodeStatus, { tone: BadgeTone; dotClass: string; labelKey: string; fallback: string }> = {
  healthy: { tone: 'success', dotClass: 'bg-status-success', labelKey: 'av.graphStatusHealthy', fallback: 'Healthy' },
  degraded: { tone: 'warning', dotClass: 'bg-status-warning', labelKey: 'av.graphStatusDegraded', fallback: 'Degraded' },
  down: { tone: 'danger', dotClass: 'bg-status-error', labelKey: 'av.graphStatusDown', fallback: 'Down' },
  unknown: { tone: 'default', dotClass: 'bg-surface-muted', labelKey: 'trace.unknown', fallback: 'Unknown' },
}

function normalizeLayer(value: unknown): NodeType {
  const type = typeof value === 'string' ? value.toLowerCase() : ''
  if (type === 'runtime' || type === 'service' || type === 'adapter' || type === 'db') return type
  return 'other'
}

function normalizeStatus(value: unknown): NodeStatus {
  const status = typeof value === 'string' ? value.toLowerCase() : ''
  if (status === 'healthy' || status === 'up' || status === 'ok') return 'healthy'
  if (status === 'degraded' || status === 'warning' || status === 'unknown') return status === 'unknown' ? 'unknown' : 'degraded'
  if (status === 'down' || status === 'unhealthy' || status === 'error') return 'down'
  return 'unknown'
}

function normalizeTopology(rawTopology: unknown): { nodes: TopologyNode[]; edges: TopologyEdge[] } {
  const raw = (rawTopology && typeof rawTopology === 'object' ? rawTopology : {}) as Record<string, any>
  const rawNodes = Array.isArray(raw.nodes) ? raw.nodes : Array.isArray(raw.data?.nodes) ? raw.data.nodes : []
  const rawEdges = Array.isArray(raw.edges) ? raw.edges : Array.isArray(raw.data?.edges) ? raw.data.edges : []
  const nodes: TopologyNode[] = rawNodes.map((entry: any, index: number) => {
    const item = entry && typeof entry === 'object' ? entry : {}
    const rawType = item.type ? String(item.type) : 'unknown'
    const responseNumber = Number(item.responseTimeMs)
    return {
      id: String(item.id ?? `node-${index}`),
      label: String(item.label || item.id || `node-${index}`),
      type: normalizeLayer(item.type),
      rawType,
      status: normalizeStatus(item.status),
      rawStatus: item.status ? String(item.status) : '',
      responseTimeMs: item.responseTimeMs !== null && item.responseTimeMs !== undefined && Number.isFinite(responseNumber)
        ? responseNumber
        : undefined,
    }
  })
  const nodeIds = new Set(nodes.map((node) => node.id))
  const edges: TopologyEdge[] = rawEdges
    .map((entry: any) => {
      const item = entry && typeof entry === 'object' ? entry : {}
      return {
        from: String(item.from ?? item.source ?? ''),
        to: String(item.to ?? item.target ?? ''),
        label: String(item.label ?? item.type ?? ''),
      }
    })
    .filter((edge: TopologyEdge) => edge.from && edge.to && nodeIds.has(edge.from) && nodeIds.has(edge.to))
  return { nodes, edges }
}

function formatResponseTime(value?: number): string {
  if (value === undefined || !Number.isFinite(value)) return '—'
  const rounded = Math.round(value * 10) / 10
  return `${rounded} ms`
}

function useElementWidth() {
  const ref = useRef<HTMLDivElement | null>(null)
  const [width, setWidth] = useState(0)
  useEffect(() => {
    const el = ref.current
    if (!el) return
    const update = () => setWidth(el.getBoundingClientRect().width)
    update()
    if (typeof ResizeObserver !== 'undefined') {
      const observer = new ResizeObserver(update)
      observer.observe(el)
      return () => observer.disconnect()
    }
    window.addEventListener('resize', update)
    return () => window.removeEventListener('resize', update)
  }, [])
  return { ref, width }
}

function edgeStartEnd(from: { x: number; y: number }, to: { x: number; y: number }) {
  const dx = to.x - from.x
  const dy = to.y - from.y
  const dist = Math.hypot(dx, dy)
  if (dist < 1) return null
  const halfW = 82
  const halfH = 32
  const gap = 6
  const sx = dx === 0 ? Number.POSITIVE_INFINITY : (halfW + gap) / Math.abs(dx)
  const sy = dy === 0 ? Number.POSITIVE_INFINITY : (halfH + gap) / Math.abs(dy)
  const startRatio = Math.min(sx, sy, 0.4)
  const endRatio = Math.min(0.4, Math.min(sx, sy))
  return {
    x1: from.x + dx * startRatio,
    y1: from.y + dy * startRatio,
    x2: to.x - dx * endRatio,
    y2: to.y - dy * endRatio,
    midX: (from.x + to.x) / 2,
    midY: (from.y + to.y) / 2,
  }
}

interface TopologyDiagramProps {
  nodes: TopologyNode[]
  edges: TopologyEdge[]
  selectedId: string | null
  onSelect: (id: string) => void
}

function TopologyDiagram({ nodes, edges, selectedId, onSelect }: TopologyDiagramProps) {
  const { t } = useTranslation()
  const { ref, width } = useElementWidth()
  const markerId = useId().replace(/:/g, '')
  const isCompact = width > 0 && width < 860
  const diagramWidth = width > 0 ? width : 860

  const layers = LAYERS
    .map((layer) => ({ layer, nodes: nodes.filter((node) => node.type === layer) }))
    .filter((entry) => entry.nodes.length > 0)

  const height = Math.max(300, 90 + layers.length * 120)
  const positions = useMemo(() => {
    const map = new Map<string, { x: number; y: number }>()
    const horizontalPadding = 100
    const usable = Math.max(180, diagramWidth - horizontalPadding * 2)
    layers.forEach((entry, rowIndex) => {
      const y = 60 + rowIndex * 120
      const count = entry.nodes.length
      entry.nodes.forEach((node, index) => {
        const x = count === 1 ? diagramWidth / 2 : horizontalPadding + (usable * index) / (count - 1)
        map.set(node.id, { x, y })
      })
    })
    return map
  }, [layers, diagramWidth])

  if (isCompact) {
    return (
      <div ref={ref} className="min-w-0">
        <div className="space-y-4 min-w-0">
        {layers.map((entry) => {
          const Icon = typeIcon[entry.layer]
          return (
            <section key={entry.layer} className="space-y-2">
              <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-muted">
                {t(`av.graphLayer.${entry.layer}`, { defaultValue: entry.layer })}
              </h3>
              <div className="space-y-2">
                {entry.nodes.map((node) => {
                  const meta = statusMeta[node.status]
                  const isSelected = selectedId === node.id
                  return (
                    <button
                      key={node.id}
                      type="button"
                      onClick={() => onSelect(node.id)}
                      onFocus={() => onSelect(node.id)}
                      aria-pressed={isSelected}
                      className={`w-full text-left rounded-md border p-3 transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
                        isSelected
                          ? 'border-status-info-border bg-status-info-bg'
                          : 'border-surface-border bg-surface-card hover:bg-surface-subtle'
                      }`}
                    >
                      <span className="flex items-start gap-2 min-w-0">
                        <Icon className="w-4 h-4 text-surface-muted shrink-0 mt-0.5" aria-hidden="true" />
                        <span className="min-w-0 flex-1">
                          <span className="flex flex-wrap items-center gap-2">
                            <span className="text-sm font-medium text-surface-ink break-all">{node.label}</span>
                            <Badge tone={meta.tone} size="sm">
                              {t(meta.labelKey, { defaultValue: meta.fallback })}
                            </Badge>
                          </span>
                          <span className="block text-xs text-surface-muted mt-0.5 break-all">
                            {node.rawType} · {t('av.graphResponseTime', { defaultValue: 'Response time' })}: {formatResponseTime(node.responseTimeMs)}
                          </span>
                        </span>
                      </span>
                    </button>
                  )
                })}
              </div>
            </section>
          )
        })}
        {edges.length > 0 && (
          <section className="space-y-2">
            <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-muted">
              {t('av.graphConnections', { defaultValue: 'Connections' })}
            </h3>
            <ul className="space-y-1.5 text-xs">
              {edges.map((edge, index) => {
                const fromNode = nodes.find((node) => node.id === edge.from)
                const toNode = nodes.find((node) => node.id === edge.to)
                return (
                  <li key={`${edge.from}-${edge.to}-${index}`} className="rounded-md border border-surface-border bg-surface-card px-3 py-2 break-all">
                    <span className="font-medium text-surface-ink">{fromNode?.label || edge.from}</span>
                    <span className="mx-1.5 text-surface-muted" aria-hidden="true">→</span>
                    <span className="font-medium text-surface-ink">{toNode?.label || edge.to}</span>
                    {edge.label && <span className="text-surface-muted"> ({edge.label})</span>}
                  </li>
                )
              })}
            </ul>
          </section>
        )}
        </div>
      </div>
    )
  }

  return (
    <div ref={ref} className="min-w-0">
    <div
      className="relative w-full rounded-md border border-surface-border bg-surface-subtle overflow-hidden"
      style={{ height }}
    >
      <svg
        className="absolute inset-0 w-full h-full pointer-events-none"
        width={diagramWidth}
        height={height}
        viewBox={`0 0 ${diagramWidth} ${height}`}
        aria-hidden="true"
      >
        <defs>
          <marker
            id={`topology-arrow-${markerId}`}
            viewBox="0 0 10 10"
            refX="9"
            refY="5"
            markerWidth="7"
            markerHeight="7"
            orient="auto-start-reverse"
          >
            <path d="M 0 0 L 10 5 L 0 10 z" fill="rgb(var(--surface-muted))" />
          </marker>
        </defs>
        {edges.map((edge, index) => {
          const from = positions.get(edge.from)
          const to = positions.get(edge.to)
          if (!from || !to) return null
          const line = edgeStartEnd(from, to)
          if (!line) return null
          return (
            <g key={`${edge.from}-${edge.to}-${index}`}>
              <line
                x1={line.x1}
                y1={line.y1}
                x2={line.x2}
                y2={line.y2}
                stroke="rgb(var(--surface-border-strong))"
                strokeWidth="1.5"
                markerEnd={`url(#topology-arrow-${markerId})`}
              />
              {edge.label && (
                <text
                  x={line.midX}
                  y={line.midY - 6}
                  textAnchor="middle"
                  fontSize="12"
                  fill="rgb(var(--surface-muted))"
                  stroke="rgb(var(--surface-card))"
                  strokeWidth="4"
                  paintOrder="stroke"
                >
                  {edge.label}
                </text>
              )}
            </g>
          )
        })}
      </svg>
      {nodes.map((node) => {
        const position = positions.get(node.id)
        if (!position) return null
        const meta = statusMeta[node.status]
        const isSelected = selectedId === node.id
        const Icon = typeIcon[node.type]
        return (
          <button
            key={node.id}
            type="button"
            onClick={() => onSelect(node.id)}
            onFocus={() => onSelect(node.id)}
            aria-pressed={isSelected}
            title={`${node.label} · ${node.rawType} · ${formatResponseTime(node.responseTimeMs)}`}
            style={{ left: `${position.x}px`, top: `${position.y}px` }}
            className={`absolute -translate-x-1/2 -translate-y-1/2 w-[156px] min-h-[48px] rounded-md border px-2.5 py-2 text-left transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
              isSelected
                ? 'border-status-info-border bg-status-info-bg'
                : 'border-surface-border bg-surface-card hover:bg-surface-subtle'
            }`}
          >
            <span className="flex items-start gap-2 min-w-0">
              <Icon className="w-4 h-4 text-surface-muted shrink-0 mt-0.5" aria-hidden="true" />
              <span className="min-w-0 flex-1">
                <span className="flex items-center gap-1.5 min-w-0">
                  <span className={`w-2 h-2 rounded-full shrink-0 ${meta.dotClass}`} aria-hidden="true" />
                  <span className="text-sm font-medium text-surface-ink leading-tight break-words">{node.label}</span>
                </span>
                <span className="block text-xs text-surface-muted mt-0.5 break-all">
                  {node.rawType} · {formatResponseTime(node.responseTimeMs)}
                </span>
              </span>
            </span>
          </button>
        )
      })}
    </div>
    </div>
  )
}

export default function GraphView() {
  const { t } = useTranslation()
  const [selected, setSelected] = useState<string | null>(null)

  const { data: topoRes, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ['avTopology'],
    queryFn: () => avApi.topology(),
  })

  const { nodes, edges } = useMemo(() => normalizeTopology(topoRes), [topoRes])
  const selectedNode = selected ? nodes.find((node) => node.id === selected) || null : null
  const presentLayers = LAYERS.filter((layer) => nodes.some((node) => node.type === layer))

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="min-w-0">
          <h2 className="text-lg font-semibold text-surface-ink">
            {t('av.graphTitle', { defaultValue: 'Service Topology' })}
          </h2>
          <p className="text-sm text-surface-muted mt-1 break-words">
            {t('av.graphSourceNote', {
              defaultValue: 'Topology nodes and dependencies from the current environment service registry and health probes.',
            })}
          </p>
        </div>
        <button
          type="button"
          onClick={() => void refetch()}
          disabled={isFetching}
          className="inline-flex shrink-0 items-center justify-center gap-1.5 min-h-[40px] px-3 py-2 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${isFetching ? 'animate-spin' : ''}`} aria-hidden="true" />
          {t('common.refresh')}
        </button>
      </div>

      {isLoading && (
        <Card>
          <div role="status" aria-busy="true" className="space-y-3">
            <span className="sr-only">{t('common.loading')}</span>
            <div className="h-5 w-40 rounded bg-surface-subtle animate-pulse" />
            <div className="h-72 w-full rounded-md bg-surface-subtle animate-pulse" />
          </div>
        </Card>
      )}

      {!isLoading && isError && (
        <Card>
          <PageState
            state="error"
            title={t('av.graphLoadError', { defaultValue: 'Failed to load service topology' })}
            description={apiErrorMessage(error, t, 'av.graphLoadError')}
            onRetry={() => void refetch()}
          />
        </Card>
      )}

      {!isLoading && !isError && nodes.length === 0 && (
        <Card>
          <EmptyState
            variant="empty"
            title={t('av.graphEmptyTitle', { defaultValue: 'No topology nodes available' })}
            description={t('av.graphEmptyDesc', {
              defaultValue: 'No services or dependencies were returned for the current environment.',
            })}
          />
        </Card>
      )}

      {!isLoading && !isError && nodes.length > 0 && (
        <>
          <div className="flex flex-wrap items-center gap-2" aria-label={t('av.graphLegend', { defaultValue: 'Status legend' })}>
            {(Object.keys(statusMeta) as NodeStatus[]).map((status) => (
              <Badge key={status} tone={statusMeta[status].tone}>
                <span className={`w-2 h-2 rounded-full ${statusMeta[status].dotClass}`} aria-hidden="true" />
                {t(statusMeta[status].labelKey, { defaultValue: statusMeta[status].fallback })}
              </Badge>
            ))}
            <span className="text-xs text-surface-muted">
              {t('av.graphNodeCount', { count: nodes.length, defaultValue: '{{count}} nodes' })}
              {' · '}
              {t('av.graphEdgeCount', { count: edges.length, defaultValue: '{{count}} connections' })}
            </span>
          </div>

          <Card bodyClassName="p-3 sm:p-4">
            {presentLayers.length > 0 && (
              <p className="text-xs text-surface-muted mb-2">
                {t('av.graphLayersOrder', {
                  layers: presentLayers
                    .map((layer) => t(`av.graphLayer.${layer}`, { defaultValue: layer }))
                    .join(' → '),
                  defaultValue: 'Layers: {{layers}}',
                })}
              </p>
            )}
            <TopologyDiagram nodes={nodes} edges={edges} selectedId={selected} onSelect={setSelected} />
          </Card>

          {selectedNode && (
            <Card title={t('av.graphNodeDetails', { defaultValue: 'Node Details' })}>
              <dl className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4 text-sm">
                <div className="min-w-0">
                  <dt className="text-xs text-surface-muted">{t('av.graphNodeLabel', { defaultValue: 'Node' })}</dt>
                  <dd className="mt-0.5 font-medium text-surface-ink break-all">{selectedNode.label}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-xs text-surface-muted">{t('av.graphNodeId', { defaultValue: 'Node ID' })}</dt>
                  <dd className="mt-0.5 font-mono text-xs text-surface-ink break-all">{selectedNode.id}</dd>
                </div>
                <div>
                  <dt className="text-xs text-surface-muted">{t('av.graphNodeType', { defaultValue: 'Type' })}</dt>
                  <dd className="mt-0.5 text-surface-ink break-all">{selectedNode.rawType}</dd>
                </div>
                <div>
                  <dt className="text-xs text-surface-muted">{t('av.waterfallStatus', { defaultValue: 'Status' })}</dt>
                  <dd className="mt-0.5">
                    <Badge tone={statusMeta[selectedNode.status].tone}>
                      {t(statusMeta[selectedNode.status].labelKey, { defaultValue: statusMeta[selectedNode.status].fallback })}
                    </Badge>
                  </dd>
                </div>
                <div>
                  <dt className="text-xs text-surface-muted">{t('av.graphResponseTime', { defaultValue: 'Response time' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink">{formatResponseTime(selectedNode.responseTimeMs)}</dd>
                </div>
              </dl>
            </Card>
          )}
        </>
      )}
    </div>
  )
}
