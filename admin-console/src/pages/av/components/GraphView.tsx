import NativeSelect from '@/components/ui/NativeSelect'
import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Database, Layers, Network, Search, Server } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'
import PageState from '@/components/PageState'
import { avApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

type NodeType = 'runtime' | 'service' | 'adapter' | 'db' | 'other'
type NodeStatus = 'healthy' | 'degraded' | 'down' | 'unknown'

interface TopologyNode {
  id: string
  label: string
  type: NodeType
  rawType: string
  category?: string
  status: NodeStatus
  rawStatus: string
  responseTimeMs?: number
  ownerTeam?: string
  version?: string
  docsUrl?: string
  description?: string
  probeSource?: string
  reason?: string
  detail?: string
  checkedAt?: string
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
  if (type === 'runtime' || type === 'service' || type === 'adapter' || type === 'db' || type === 'other') return type
  return 'other'
}

function normalizeStatus(value: unknown): NodeStatus {
  const status = typeof value === 'string' ? value.toLowerCase() : ''
  if (status === 'healthy' || status === 'up' || status === 'ok') return 'healthy'
  if (status === 'degraded' || status === 'warning' || status === 'disabled') return 'degraded'
  if (status === 'down' || status === 'unhealthy' || status === 'error') return 'down'
  return 'unknown'
}

function normalizeTopology(rawTopology: unknown): {
  nodes: TopologyNode[]
  edges: TopologyEdge[]
  warnings: string[]
  generatedAt?: string
} {
  const raw = (rawTopology && typeof rawTopology === 'object' ? rawTopology : {}) as Record<string, any>
  const rawNodes = Array.isArray(raw.nodes) ? raw.nodes : Array.isArray(raw.data?.nodes) ? raw.data.nodes : []
  const rawEdges = Array.isArray(raw.edges) ? raw.edges : Array.isArray(raw.data?.edges) ? raw.data.edges : []
  const warnings: string[] = Array.isArray(raw.warnings)
    ? raw.warnings.map((item: unknown) => String(item))
    : Array.isArray(raw.data?.warnings)
      ? raw.data.warnings.map((item: unknown) => String(item))
      : []
  const nodes: TopologyNode[] = rawNodes.map((entry: any, index: number) => {
    const item = entry && typeof entry === 'object' ? entry : {}
    const nodeType = normalizeLayer(item.type)
    const rawTypeCandidate = item.rawType ? String(item.rawType) : item.type ? String(item.type) : 'unknown'
    const rawType = rawTypeCandidate === String(item.id ?? '')
      || (rawTypeCandidate.endsWith('-service') && ['service', 'adapter', 'runtime'].includes(nodeType))
      ? nodeType
      : rawTypeCandidate
    const responseNumber = Number(item.responseTimeMs)
    return {
      id: String(item.id ?? `node-${index}`),
      label: String(item.label || item.id || `node-${index}`),
      type: nodeType,
      rawType,
      category: item.category ? String(item.category) : undefined,
      status: normalizeStatus(item.status),
      rawStatus: item.rawStatus ? String(item.rawStatus) : item.status ? String(item.status) : '',
      responseTimeMs: item.responseTimeMs !== null && item.responseTimeMs !== undefined && Number.isFinite(responseNumber)
        ? responseNumber
        : undefined,
      ownerTeam: item.ownerTeam ? String(item.ownerTeam) : undefined,
      version: item.version ? String(item.version) : undefined,
      docsUrl: item.docsUrl ? String(item.docsUrl) : undefined,
      description: item.description ? String(item.description) : undefined,
      probeSource: item.probeSource ? String(item.probeSource) : undefined,
      reason: item.reason ? String(item.reason) : undefined,
      detail: item.detail ? String(item.detail) : undefined,
      checkedAt: item.checkedAt ? String(item.checkedAt) : undefined,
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
  return {
    nodes,
    edges,
    warnings,
    generatedAt: raw.generatedAt ? String(raw.generatedAt) : raw.data?.generatedAt ? String(raw.data.generatedAt) : undefined,
  }
}

function formatResponseTime(value?: number): string {
  if (value === undefined || !Number.isFinite(value)) return '—'
  const rounded = Math.round(value * 10) / 10
  return `${rounded} ms`
}

export default function GraphView() {
  const { t } = useTranslation()
  const [selected, setSelected] = useState<string | null>(null)
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [typeFilter, setTypeFilter] = useState('')

  const { data: topoRes, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['avTopology'],
    queryFn: () => avApi.topology(),
  })

  const { nodes, edges, warnings, generatedAt } = useMemo(() => normalizeTopology(topoRes), [topoRes])
  const query = search.trim().toLowerCase()
  const filteredNodes = useMemo(() => nodes.filter((node) => {
    if (statusFilter && node.status !== statusFilter) return false
    if (typeFilter && node.type !== typeFilter) return false
    if (!query) return true
    return [node.id, node.label, node.rawType, node.category, node.ownerTeam]
      .filter(Boolean).join(' ').toLowerCase().includes(query)
  }), [nodes, query, statusFilter, typeFilter])
  const filteredIds = useMemo(() => new Set(filteredNodes.map((node) => node.id)), [filteredNodes])
  const filteredEdges = useMemo(() => {
    if (!query && !statusFilter && !typeFilter) return edges
    return edges.filter((edge) => filteredIds.has(edge.from) && filteredIds.has(edge.to))
  }, [edges, filteredIds, query, statusFilter, typeFilter])
  const selectedNode = selected ? nodes.find((node) => node.id === selected) || null : null
  const selectedEdges = selectedNode ? edges.filter((edge) => edge.from === selectedNode.id || edge.to === selectedNode.id) : []
  const presentLayers = LAYERS.filter((layer) => filteredNodes.some((node) => node.type === layer))
  const nodeById = useMemo(() => new Map(nodes.map((node) => [node.id, node])), [nodes])
  const nodeCounts = useMemo(() => ({
    healthy: nodes.filter((n) => n.status === 'healthy').length,
    degraded: nodes.filter((n) => n.status === 'degraded').length,
    down: nodes.filter((n) => n.status === 'down').length,
    unknown: nodes.filter((n) => n.status === 'unknown').length,
  }), [nodes])

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="min-w-0">
          <h2 className="text-lg font-semibold text-surface-ink">
            {t('av.graphTitle', { defaultValue: 'Service Topology' })}
          </h2>
          <p className="text-sm text-surface-muted mt-1 break-words">
            {t('av.graphSourceNote', {
              defaultValue: 'Topology nodes, metadata and dependencies come from the service registry and live health probes (runtime, core, BFF, adapters and event subscriptions).',
            })}
          </p>
        </div>
      </div>

      {isLoading && (
        <Card>
          <div role="status" aria-busy="true" className="space-y-3">
            <span className="sr-only">{t('common.loading')}</span>
            <div className="h-5 w-40 rounded bg-surface-subtle animate-pulse" />
            <div className="h-48 w-full rounded-md bg-surface-subtle animate-pulse" />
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
          {warnings.length > 0 && (
            <div role="notice" className="rounded-md border border-status-warning-border bg-status-warning-bg p-3 text-xs text-status-warning space-y-1">
              {warnings.map((warning) => <p key={warning} className="break-words">{warning}</p>)}
            </div>
          )}

          <div className="flex flex-wrap items-center gap-2" aria-label={t('av.graphLegend', { defaultValue: 'Status legend' })}>
            {(Object.keys(statusMeta) as NodeStatus[]).map((status) => (
              <Badge key={status} tone={statusMeta[status].tone}>
                <span className={`w-2 h-2 rounded-full ${statusMeta[status].dotClass}`} aria-hidden="true" />
                {t(statusMeta[status].labelKey, { defaultValue: statusMeta[status].fallback })} {nodeCounts[status]}
              </Badge>
            ))}
            <span className="text-xs text-surface-muted">
              {t('av.graphNodeCount', { count: nodes.length, defaultValue: '{{count}} nodes' })}
              {' · '}
              {t('av.graphEdgeCount', { count: edges.length, defaultValue: '{{count}} connections' })}
              {generatedAt ? ` · ${t('av.graphGeneratedAt', { time: formatDateTime(generatedAt), defaultValue: 'probed {{time}}' })}` : ''}
            </span>
          </div>

          <Card bodyClassName="p-3 sm:p-4">
            <div className="flex flex-col gap-2 sm:flex-row sm:items-end sm:flex-wrap">
              <div className="relative min-w-0 flex-1 sm:min-w-[240px]">
                <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-surface-muted" aria-hidden="true" />
                <input
                  type="search"
                  value={search}
                  onChange={(e) => setSearch(e.target.value)}
                  placeholder={t('av.graphSearch', { defaultValue: 'Search services, owners or types…' })}
                  aria-label={t('av.graphSearch', { defaultValue: 'Search services, owners or types…' })}
                  className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card pl-9 pr-3 py-2 text-sm text-surface-ink placeholder:text-surface-muted focus:outline-none focus:ring-2 focus:ring-status-info/30"
                />
              </div>
              <div className="w-full sm:w-40">
                <NativeSelect
                  aria-label={t('av.graphFilterStatus', { defaultValue: 'Filter by status' })}
                  value={statusFilter}
                  onChange={(e) => setStatusFilter(e.target.value)}
                  className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink"
                >
                  <option value="">{t('av.graphAllStatuses', { defaultValue: 'All statuses' })}</option>
                  {(Object.keys(statusMeta) as NodeStatus[]).map((status) => (
                    <option key={status} value={status}>{t(statusMeta[status].labelKey, { defaultValue: statusMeta[status].fallback })}</option>
                  ))}
                </NativeSelect>
              </div>
              <div className="w-full sm:w-40">
                <NativeSelect
                  aria-label={t('av.graphFilterLayer', { defaultValue: 'Filter by layer' })}
                  value={typeFilter}
                  onChange={(e) => setTypeFilter(e.target.value)}
                  className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink"
                >
                  <option value="">{t('av.graphAllLayers', { defaultValue: 'All layers' })}</option>
                  {LAYERS.map((layer) => (
                    <option key={layer} value={layer}>{t(`av.graphLayer.${layer}`, { defaultValue: layer })}</option>
                  ))}
                </NativeSelect>
              </div>
            </div>

            {presentLayers.length === 0 ? (
              <div className="py-8">
                <EmptyState
                  variant="empty"
                  compact
                  title={t('av.graphFilterEmpty', { defaultValue: 'No topology nodes match the filters' })}
                  description={t('av.graphFilterEmptyHint', { defaultValue: 'Clear the search or filters to see all services.' })}
                />
              </div>
            ) : (
              <div className="mt-4 space-y-4">
                {presentLayers.map((layer) => {
                  const layerNodes = filteredNodes.filter((node) => node.type === layer)
                  const Icon = typeIcon[layer]
                  return (
                    <section key={layer} className="space-y-2">
                      <h3 className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wide text-surface-muted">
                        <Icon className="w-3.5 h-3.5" aria-hidden="true" />
                        {t(`av.graphLayer.${layer}`, { defaultValue: layer })}
                        <span className="font-normal normal-case">({layerNodes.length})</span>
                      </h3>
                      <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-3 gap-2">
                        {layerNodes.map((node) => {
                          const meta = statusMeta[node.status]
                          const isSelected = selected === node.id
                          return (
                            <button
                              key={node.id}
                              type="button"
                              onClick={() => setSelected(isSelected ? null : node.id)}
                              aria-pressed={isSelected}
                              className={`w-full text-left rounded-md border p-3 transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
                                isSelected
                                  ? 'border-status-info-border bg-status-info-bg'
                                  : 'border-surface-border bg-surface-card hover:bg-surface-subtle'
                              }`}
                            >
                              <span className="flex items-start gap-2 min-w-0">
                                <span className={`mt-1.5 h-2 w-2 rounded-full shrink-0 ${meta.dotClass}`} aria-hidden="true" />
                                <span className="min-w-0 flex-1">
                                  <span className="flex flex-wrap items-center gap-2">
                                    <span className="text-sm font-medium text-surface-ink break-all">{node.label}</span>
                                    <Badge tone={meta.tone} size="sm">
                                      {t(meta.labelKey, { defaultValue: meta.fallback })}
                                    </Badge>
                                  </span>
                                  <span className="block text-xs text-surface-muted mt-0.5 break-all">
                                    {node.rawType} · {formatResponseTime(node.responseTimeMs)}
                                    {node.ownerTeam ? ` · ${node.ownerTeam}` : ''}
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
              </div>
            )}
          </Card>

          {filteredEdges.length > 0 && (
            <details className="rounded-md border border-surface-border bg-surface-card p-3 sm:p-4">
              <summary className="cursor-pointer text-sm font-medium text-surface-ink">
                {t('av.graphConnections', { defaultValue: 'Connections' })} ({filteredEdges.length})
              </summary>
              <ul className="mt-3 grid grid-cols-1 lg:grid-cols-2 gap-1.5 text-xs">
                {filteredEdges.map((edge, index) => {
                  const fromNode = nodeById.get(edge.from)
                  const toNode = nodeById.get(edge.to)
                  return (
                    <li key={`${edge.from}-${edge.to}-${edge.label}-${index}`} className="rounded-md border border-surface-border bg-surface-subtle px-3 py-2 break-all">
                      <span className="font-medium text-surface-ink">{fromNode?.label || edge.from}</span>
                      <span className="mx-1.5 text-surface-muted" aria-hidden="true">→</span>
                      <span className="font-medium text-surface-ink">{toNode?.label || edge.to}</span>
                      {edge.label && <span className="text-surface-muted"> ({edge.label})</span>}
                    </li>
                  )
                })}
              </ul>
            </details>
          )}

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
                  <dd className="mt-0.5 flex flex-wrap items-center gap-2">
                    <Badge tone={statusMeta[selectedNode.status].tone}>
                      {t(statusMeta[selectedNode.status].labelKey, { defaultValue: statusMeta[selectedNode.status].fallback })}
                    </Badge>
                    {selectedNode.rawStatus && <span className="font-mono text-xs text-surface-muted">{selectedNode.rawStatus}</span>}
                  </dd>
                </div>
                <div>
                  <dt className="text-xs text-surface-muted">{t('av.graphResponseTime', { defaultValue: 'Response time' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink">{formatResponseTime(selectedNode.responseTimeMs)}</dd>
                </div>
                {selectedNode.checkedAt && (
                  <div className="min-w-0">
                    <dt className="text-xs text-surface-muted">{t('av.graphCheckedAt', { defaultValue: 'Last checked' })}</dt>
                    <dd className="mt-0.5 text-xs text-surface-ink break-words">{selectedNode.checkedAt}</dd>
                  </div>
                )}
                {selectedNode.ownerTeam && (
                  <div className="min-w-0">
                    <dt className="text-xs text-surface-muted">{t('av.graphOwner', { defaultValue: 'Owner team' })}</dt>
                    <dd className="mt-0.5 text-surface-ink break-all">{selectedNode.ownerTeam}</dd>
                  </div>
                )}
                {selectedNode.version && (
                  <div className="min-w-0">
                    <dt className="text-xs text-surface-muted">{t('av.graphVersion', { defaultValue: 'Version' })}</dt>
                    <dd className="mt-0.5 font-mono text-xs text-surface-ink break-all">{selectedNode.version}</dd>
                  </div>
                )}
                {selectedNode.probeSource && (
                  <div className="min-w-0">
                    <dt className="text-xs text-surface-muted">{t('av.graphProbeSource', { defaultValue: 'Probe source' })}</dt>
                    <dd className="mt-0.5 font-mono text-xs text-surface-ink break-all">{selectedNode.probeSource}</dd>
                  </div>
                )}
                {selectedNode.reason && (
                  <div className="min-w-0">
                    <dt className="text-xs text-surface-muted">{t('av.graphProbeReason', { defaultValue: 'Probe reason' })}</dt>
                    <dd className="mt-0.5 text-xs text-surface-ink break-all">{selectedNode.reason}</dd>
                  </div>
                )}
                {selectedNode.detail && (
                  <div className="min-w-0 sm:col-span-2">
                    <dt className="text-xs text-surface-muted">{t('av.graphProbeDetail', { defaultValue: 'Probe detail' })}</dt>
                    <dd className="mt-0.5 text-xs text-surface-ink break-words">{selectedNode.detail}</dd>
                  </div>
                )}
                {selectedNode.description && (
                  <div className="min-w-0 sm:col-span-2 lg:col-span-4">
                    <dt className="text-xs text-surface-muted">{t('av.graphDescription', { defaultValue: 'Description' })}</dt>
                    <dd className="mt-0.5 text-xs text-surface-secondary break-words">{selectedNode.description}</dd>
                  </div>
                )}
              </dl>
              {selectedEdges.length > 0 && (
                <div className="mt-4 border-t border-surface-border pt-3">
                  <h4 className="text-xs font-semibold text-surface-muted uppercase mb-2">
                    {t('av.graphConnections', { defaultValue: 'Connections' })} ({selectedEdges.length})
                  </h4>
                  <ul className="space-y-1 text-xs">
                    {selectedEdges.map((edge, index) => {
                      const outgoing = edge.from === selectedNode.id
                      const otherId = outgoing ? edge.to : edge.from
                      const other = nodeById.get(otherId)
                      return (
                        <li key={`${edge.from}-${edge.to}-${index}`} className="flex flex-wrap items-center gap-1.5 break-all">
                          <span className="text-surface-muted">{outgoing ? '→' : '←'}</span>
                          <button
                            type="button"
                            onClick={() => setSelected(otherId)}
                            className="text-status-info hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 rounded"
                          >
                            {other?.label || otherId}
                          </button>
                          {edge.label && <span className="text-surface-muted">({edge.label})</span>}
                        </li>
                      )
                    })}
                  </ul>
                </div>
              )}
            </Card>
          )}
        </>
      )}
    </div>
  )
}
