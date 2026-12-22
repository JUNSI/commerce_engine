import { useId, useMemo, useState, type KeyboardEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import {
  ArrowRight,
  GitBranch,
  Maximize2,
  Radio,
  RefreshCw,
  Search,
  ZoomIn,
  ZoomOut,
} from 'lucide-react'
import Card from '@/components/ui/Card'
import Button from '@/components/ui/Button'
import IconButton from '@/components/ui/IconButton'
import Badge from '@/components/ui/Badge'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import Modal from '@/components/ui/Modal'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import { apiErrorMessage } from '@/utils/errors'
import { serviceRegistryApi } from '@/services/api'
import {
  CategoryBadge,
  HealthBadge,
  TypeBadge,
  healthStatusLabel,
  isServiceDegraded,
  isServiceDown,
  isServiceUp,
} from './RegistryBadges'
import {
  fetchAllDependencies,
  fetchAllServices,
  truncateLabel,
  type DepItem,
  type ServiceItem,
} from './utils'

interface TopologyNode {
  id: string
  kind: 'service' | 'event'
  name: string
  service?: ServiceItem
  event?: string
  category: string
  status?: string
  synthetic?: boolean
}

interface TopologyEdge {
  id: string
  source: string
  target: string
  type: string
  dep: DepItem
}

interface Position {
  x: number
  y: number
  column: string
}

const NODE_W = 160
const NODE_H = 58
const COL_GAP = 48
const ROW_GAP = 16
const MARGIN_X = 28
const MARGIN_Y = 44

const CATEGORY_ORDER = [
  'event',
  'bff',
  'core-trading',
  'saga',
  'core-ops',
  'core-platform',
  'adapter',
  'consumer',
  'core',
  'infra',
  'other',
]

const CORE_SUB_CATEGORIES: Record<string, string> = {
  order: 'core-trading',
  payment: 'core-trading',
  inventory: 'core-trading',
  cart: 'core-trading',
  customer: 'core-trading',
  care: 'core-trading',
  catalog: 'core-ops',
  campaign: 'core-ops',
  store: 'core-ops',
  'retail-document': 'core-ops',
  fapiao: 'core-ops',
  delivery: 'core-ops',
  address: 'core-ops',
  compliance: 'core-platform',
  detection: 'core-platform',
  notification: 'core-platform',
  subscription: 'core-platform',
  referential: 'core-platform',
  configuration: 'core-platform',
  'import-export': 'core-platform',
  scheduler: 'core-platform',
  'saga-orchestrator': 'saga',
  'auth-forwarder': 'core-platform',
}

const EDGE_TYPES = ['saga-step', 'sync-query', 'event-subscription'] as const

const EDGE_STYLES: Record<string, { strokeClass: string; width: number; dash?: string; opacity: number }> = {
  'saga-step': { strokeClass: 'stroke-status-warning', width: 2, opacity: 0.9 },
  'sync-query': { strokeClass: 'stroke-surface-muted', width: 1.25, opacity: 0.5 },
  'event-subscription': { strokeClass: 'stroke-status-success', width: 1.75, dash: '6 4', opacity: 0.85 },
}

function inferCategoryByName(name: string): string {
  if (name.startsWith('bff-')) return 'bff'
  if (name.endsWith('-adapter') || name.includes('-adapter')) return 'adapter'
  if (name.includes('consumer') || name.includes('worker')) return 'consumer'
  if (name.startsWith('saga-')) return 'saga'
  for (const key of Object.keys(CORE_SUB_CATEGORIES)) {
    if (name === key || name.startsWith(`${key}-`)) return 'core'
  }
  return 'core-platform'
}

function getCoreSubCategory(name: string): string {
  for (const [key, value] of Object.entries(CORE_SUB_CATEGORIES)) {
    if (name === key || name.startsWith(`${key}-`)) return value
  }
  return 'core-platform'
}

function getLayoutCategory(service: ServiceItem | undefined, name: string): string {
  const category = service?.category || inferCategoryByName(name)
  if (category !== 'core') return category
  return getCoreSubCategory(name)
}

function buildEdgePath(p1: { x: number; y: number }, p2: { x: number; y: number }): string {
  const forward = p2.x >= p1.x
  const sx = forward ? p1.x + NODE_W : p1.x
  const sy = p1.y + NODE_H / 2
  const tx = forward ? p2.x : p2.x + NODE_W
  const ty = p2.y + NODE_H / 2
  const dx = tx - sx
  const offset = Math.max(Math.abs(dx) * 0.45, 48)
  const c1x = sx + (forward ? offset : -offset)
  const c2x = tx - (forward ? offset : -offset)
  return `M${sx},${sy} C${c1x},${sy} ${c2x},${ty} ${tx},${ty}`
}

function safeMarkerSuffix(type: string): string {
  if (type === 'saga-step') return 'saga'
  if (type === 'event-subscription') return 'event'
  return 'sync'
}

interface GraphNodeProps {
  node: TopologyNode
  x: number
  y: number
  active: boolean
  selected?: boolean
  inImpact?: boolean
  onActivate?: () => void
  onActivateLabel?: string
  onActiveChange?: (id: string | null) => void
}

function GraphNode({
  node,
  x,
  y,
  active,
  selected = false,
  inImpact = false,
  onActivate,
  onActivateLabel,
  onActiveChange,
}: GraphNodeProps) {
  const { t } = useTranslation()
  const isEvent = node.kind === 'event'
  const fullLabel = isEvent
    ? String(node.event || node.name)
    : String(node.service?.displayName || node.name)
  const categoryLabel = t(`sc.registry.categories.${node.category}`, { defaultValue: node.category })
  const statusLabel = healthStatusLabel(t, node.status)

  let rectClass = 'fill-surface-subtle stroke-surface-border-strong'
  if (isEvent) {
    rectClass = active ? 'fill-status-info-bg stroke-primary-500' : 'fill-status-info-bg stroke-status-info'
  } else if (selected) {
    rectClass = 'fill-status-info-bg stroke-primary-500'
  } else if (active) {
    rectClass = 'fill-surface-elevated stroke-primary-500'
  } else if (inImpact) {
    rectClass = 'fill-status-success-bg stroke-status-success'
  } else if (isServiceDown(node.status)) {
    rectClass = 'fill-status-error-bg stroke-status-error'
  } else if (isServiceDegraded(node.status)) {
    rectClass = 'fill-status-warning-bg stroke-status-warning'
  } else if (isServiceUp(node.status)) {
    rectClass = 'fill-surface-card stroke-surface-border'
  }

  const strokeWidth = selected || active ? 2.5 : inImpact ? 2 : 1.5
  const dotClass = isServiceUp(node.status)
    ? 'fill-status-success'
    : isServiceDown(node.status)
      ? 'fill-status-error'
      : isServiceDegraded(node.status)
        ? 'fill-status-warning'
        : 'fill-surface-muted'

  const ariaLabel = isEvent
    ? t('sc.registry.topology.eventNodeAria', {
        event: fullLabel,
        defaultValue: 'Event node: {{event}}',
      })
    : t('sc.registry.topology.nodeAria', {
        name: fullLabel,
        category: categoryLabel,
        status: statusLabel,
        action: onActivateLabel || '',
        defaultValue: '{{name}}, category {{category}}, status {{status}}. Press Enter to {{action}}.',
      })

  const handleKeyDown = (event: KeyboardEvent<SVGGElement>) => {
    if (!onActivate) return
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault()
      onActivate()
    }
  }

  return (
    <g
      tabIndex={0}
      role={onActivate ? 'button' : 'note'}
      aria-label={ariaLabel}
      className={`${onActivate ? 'cursor-pointer' : 'cursor-default'} focus:outline-none`}
      onClick={onActivate}
      onKeyDown={handleKeyDown}
      onMouseEnter={() => onActiveChange?.(node.id)}
      onMouseLeave={() => onActiveChange?.(null)}
      onFocus={() => onActiveChange?.(node.id)}
      onBlur={() => onActiveChange?.(null)}
    >
      <title>{isEvent ? `${t('sc.registry.topology.eventNode', { defaultValue: 'Event' })}: ${fullLabel}` : fullLabel}</title>
      <rect
        x={x}
        y={y}
        width={NODE_W}
        height={NODE_H}
        rx={8}
        strokeWidth={strokeWidth}
        strokeDasharray={isEvent ? '5 3' : undefined}
        className={`${rectClass} transition-colors`}
      />
      {isEvent ? (
        <circle cx={x + NODE_W - 13} cy={y + 13} r={4} className="fill-status-info" />
      ) : (
        <circle cx={x + NODE_W - 13} cy={y + 13} r={4.5} className={dotClass} />
      )}
      <text x={x + 12} y={y + 24} className="fill-surface-ink text-sm font-medium pointer-events-none">
        {truncateLabel(fullLabel, 9.5)}
      </text>
      <text x={x + 12} y={y + 44} className="fill-surface-muted text-xs pointer-events-none">
        {isEvent
          ? t('sc.registry.topology.eventNode', { defaultValue: 'Event' })
          : truncateLabel(statusLabel, 14)}
      </text>
    </g>
  )
}

function uniqueById(ids: string[], nodeMap: Map<string, TopologyNode>): TopologyNode[] {
  const seen = new Set<string>()
  const result: TopologyNode[] = []
  ids.forEach((id) => {
    if (seen.has(id)) return
    const node = nodeMap.get(id)
    if (!node) return
    seen.add(id)
    result.push(node)
  })
  return result
}

interface SubgraphModalProps {
  open: boolean
  serviceName: string | null
  nodes: TopologyNode[]
  edges: TopologyEdge[]
  onClose: () => void
  onOpenService: (name: string) => void
}

function SubgraphModal({ open, serviceName, nodes, edges, onClose, onOpenService }: SubgraphModalProps) {
  const { t } = useTranslation()
  const rawId = useId()
  const prefix = rawId.replace(/[^a-zA-Z0-9_-]/g, '')
  const [activeNodeId, setActiveNodeId] = useState<string | null>(null)

  const nodeMap = useMemo(() => new Map(nodes.map((node) => [node.id, node])), [nodes])
  const center = serviceName ? nodeMap.get(serviceName) : undefined

  if (!open || !serviceName) return null

  if (!center) {
    return (
      <Modal
        open={open}
        title={t('sc.registry.topology.notFoundTitle', { defaultValue: 'Service not found' })}
        onClose={onClose}
        size="md"
        footer={<Button size="sm" variant="secondary" onClick={onClose}>{t('common.close', { defaultValue: 'Close' })}</Button>}
      >
        <EmptyState
          variant="empty"
          compact
          title={t('sc.registry.topology.notFoundTitle', { defaultValue: 'Service not found' })}
          description={t('sc.registry.topology.noSubgraphDesc', {
            name: serviceName,
            defaultValue: 'Service {{name}} is not in the current topology data.',
          })}
        />
      </Modal>
    )
  }

  const upstreamEdges = edges.filter((edge) => edge.target === center.id)
  const downstreamEdges = edges.filter((edge) => edge.source === center.id)
  const upstreamNodes = uniqueById(upstreamEdges.map((edge) => edge.source), nodeMap)
  const downstreamNodes = uniqueById(downstreamEdges.map((edge) => edge.target), nodeMap)

  const nodeW = NODE_W
  const nodeH = NODE_H
  const gapY = 16
  const marginX = 24
  const marginY = 48
  const colGap = 56
  const leftX = marginX
  const centerX = leftX + nodeW + colGap
  const rightX = centerX + nodeW + colGap
  const maxRows = Math.max(upstreamNodes.length, downstreamNodes.length, 1)
  const svgH = Math.max(260, marginY * 2 + maxRows * (nodeH + gapY))
  const svgW = rightX + nodeW + marginX

  const positions: Record<string, Position> = {}
  const placeColumn = (list: TopologyNode[], x: number) => {
    const total = list.length * (nodeH + gapY) - gapY
    const startY = Math.max(marginY, (svgH - total) / 2)
    list.forEach((node, index) => {
      positions[node.id] = { x, y: startY + index * (nodeH + gapY), column: '' }
    })
  }
  placeColumn(upstreamNodes, leftX)
  placeColumn([center], centerX)
  placeColumn(downstreamNodes, rightX)

  const renderEdge = (edge: TopologyEdge) => {
    const p1 = positions[edge.source]
    const p2 = positions[edge.target]
    if (!p1 || !p2) return null
    const style = EDGE_STYLES[edge.type] || EDGE_STYLES['sync-query']
    const highlighted = activeNodeId === edge.source || activeNodeId === edge.target
    const d = buildEdgePath(p1, p2)
    return (
      <path
        key={edge.id}
        d={d}
        fill="none"
        className={highlighted ? 'stroke-status-info' : style.strokeClass}
        strokeWidth={highlighted ? 2.5 : style.width}
        strokeDasharray={style.dash}
        opacity={highlighted ? 1 : style.opacity}
        markerEnd={`url(#${prefix}-arrow-${highlighted ? 'highlight' : safeMarkerSuffix(edge.type)})`}
      />
    )
  }

  const centerLabel = center.service?.displayName || center.name
  const activateLabel = t('sc.registry.topology.actionDetails', { defaultValue: 'open service details' })

  const renderRelation = (edge: TopologyEdge) => {
    const fromNode = nodeMap.get(edge.source)
    const toNode = nodeMap.get(edge.target)
    if (!fromNode || !toNode) return null
    const renderEndpoint = (node: TopologyNode) => {
      if (node.kind === 'service') {
        const label = node.service?.displayName || node.name
        return (
          <button
            type="button"
            onClick={() => onOpenService(node.id)}
            className="min-h-[28px] text-left font-medium text-status-info hover:underline break-all"
          >
            {label}
          </button>
        )
      }
      return (
        <span className="inline-flex flex-wrap items-center gap-1 min-w-0">
          <Badge tone="info" size="sm">
            {t('sc.registry.dependencies.eventTarget', { defaultValue: 'Event' })}
          </Badge>
          <span className="font-mono text-xs text-surface-secondary break-all">{node.name}</span>
        </span>
      )
    }
    return (
      <li key={edge.id} className="rounded-md border border-surface-border bg-surface-card p-2.5 space-y-1.5">
        <div className="flex flex-wrap items-center gap-1.5 text-xs min-w-0">
          {renderEndpoint(fromNode)}
          <ArrowRight className="w-3.5 h-3.5 text-surface-muted shrink-0" aria-hidden="true" />
          {renderEndpoint(toNode)}
          <span className="ml-auto">
            <TypeBadge type={edge.type} />
          </span>
        </div>
        {(edge.dep.interface || edge.dep.timeout || edge.dep.event) && (
          <div className="flex flex-wrap gap-x-3 gap-y-1 text-xs text-surface-muted">
            {edge.dep.interface && <span className="break-all">{edge.dep.interface}</span>}
            {edge.dep.event && <span className="font-mono break-all">{edge.dep.event}</span>}
            {edge.dep.timeout && <span>{edge.dep.timeout}</span>}
          </div>
        )}
      </li>
    )
  }

  return (
    <Modal
      open={open}
      title={`${centerLabel} — ${t('sc.upstreamDownstream', { defaultValue: 'Upstream & Downstream' })}`}
      onClose={onClose}
      size="3xl"
      footer={<Button size="sm" variant="secondary" onClick={onClose}>{t('common.close', { defaultValue: 'Close' })}</Button>}
    >
      <div className="w-full min-w-0 max-w-full space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-surface-secondary">
          <span>
            {t('sc.registry.topology.upstreamLabel', { defaultValue: 'Upstream (incoming)' })}: {upstreamNodes.length}
          </span>
          <span className="font-medium text-status-info break-all">{centerLabel}</span>
          <span>
            {t('sc.registry.topology.downstreamLabel', { defaultValue: 'Downstream (outgoing)' })}: {downstreamNodes.length}
          </span>
        </div>

        <div className="w-full min-w-0 overflow-auto rounded-md border border-surface-border bg-surface-page">
          <svg
            viewBox={`0 0 ${svgW} ${svgH}`}
            className="block h-auto w-full"
            style={{ aspectRatio: `${svgW} / ${svgH}` }}
            role="group"
            aria-label={t('sc.upstreamDownstream', { defaultValue: 'Upstream & Downstream' })}
          >
            <defs>
              {[
                { suffix: 'sync', cls: 'fill-surface-muted' },
                { suffix: 'saga', cls: 'fill-status-warning' },
                { suffix: 'event', cls: 'fill-status-success' },
                { suffix: 'highlight', cls: 'fill-status-info' },
              ].map(({ suffix, cls }) => (
                <marker
                  key={suffix}
                  id={`${prefix}-arrow-${suffix}`}
                  markerWidth="8"
                  markerHeight="8"
                  refX="7"
                  refY="4"
                  orient="auto"
                  markerUnits="userSpaceOnUse"
                >
                  <path d="M0,0 L8,4 L0,8 L2,4 Z" className={cls} />
                </marker>
              ))}
            </defs>

            <text x={leftX + nodeW / 2} y={22} textAnchor="middle" className="fill-surface-muted text-xs font-semibold">
              {t('sc.registry.topology.upstreamLabel', { defaultValue: 'Upstream (incoming)' })}
            </text>
            <text x={centerX + nodeW / 2} y={22} textAnchor="middle" className="fill-primary-600 text-xs font-semibold">
              {t('sc.currentService', { defaultValue: 'Current Service' })}
            </text>
            <text x={rightX + nodeW / 2} y={22} textAnchor="middle" className="fill-surface-muted text-xs font-semibold">
              {t('sc.registry.topology.downstreamLabel', { defaultValue: 'Downstream (outgoing)' })}
            </text>

            {upstreamEdges.map(renderEdge)}
            {downstreamEdges.map(renderEdge)}

            {[...upstreamNodes, ...downstreamNodes, center].map((node) => {
              const pos = positions[node.id]
              if (!pos) return null
              return (
                <GraphNode
                  key={node.id}
                  node={node}
                  x={pos.x}
                  y={pos.y}
                  active={activeNodeId === node.id}
                  selected={node.id === center.id}
                  onActiveChange={setActiveNodeId}
                  onActivate={node.kind === 'service' ? () => onOpenService(node.id) : undefined}
                  onActivateLabel={node.kind === 'service' ? activateLabel : undefined}
                />
              )
            })}
          </svg>
        </div>

        <div className="flex flex-wrap items-center gap-3 text-xs text-surface-secondary">
          {EDGE_TYPES.map((type) => (
            <span key={type} className="inline-flex items-center gap-1.5">
              <svg width="20" height="8" aria-hidden="true" className="shrink-0">
                <line
                  x1="0"
                  y1="4"
                  x2="20"
                  y2="4"
                  strokeWidth={type === 'saga-step' ? 2.5 : 1.5}
                  strokeDasharray={type === 'event-subscription' ? '4 3' : undefined}
                  className={EDGE_STYLES[type].strokeClass}
                />
              </svg>
              {t(`sc.registry.dependencyTypes.${type}`, { defaultValue: type })}
            </span>
          ))}
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <section aria-labelledby={`${prefix}-upstream-heading`} className="min-w-0">
            <h4 id={`${prefix}-upstream-heading`} className="text-sm font-semibold text-surface-ink mb-2">
              {t('sc.registry.topology.upstreamLabel', { defaultValue: 'Upstream (incoming)' })}
              <span className="ml-1.5 text-xs font-normal text-surface-muted">({upstreamEdges.length})</span>
            </h4>
            {upstreamEdges.length > 0 ? (
              <ul className="space-y-2 max-h-64 overflow-auto pr-1">
                {upstreamEdges.map(renderRelation)}
              </ul>
            ) : (
              <p className="text-xs text-surface-muted">
                {t('sc.registry.topology.noUpstream', { defaultValue: 'No upstream dependencies' })}
              </p>
            )}
          </section>
          <section aria-labelledby={`${prefix}-downstream-heading`} className="min-w-0">
            <h4 id={`${prefix}-downstream-heading`} className="text-sm font-semibold text-surface-ink mb-2">
              {t('sc.registry.topology.downstreamLabel', { defaultValue: 'Downstream (outgoing)' })}
              <span className="ml-1.5 text-xs font-normal text-surface-muted">({downstreamEdges.length})</span>
            </h4>
            {downstreamEdges.length > 0 ? (
              <ul className="space-y-2 max-h-64 overflow-auto pr-1">
                {downstreamEdges.map(renderRelation)}
              </ul>
            ) : (
              <p className="text-xs text-surface-muted">
                {t('sc.registry.topology.noDownstream', { defaultValue: 'No downstream dependencies' })}
              </p>
            )}
          </section>
        </div>
      </div>
    </Modal>
  )
}

interface ServiceTopologyTabProps {
  onOpenService: (name: string) => void
}

export default function ServiceTopologyTab({ onOpenService }: ServiceTopologyTabProps) {
  const { t } = useTranslation()
  const rawId = useId()
  const prefix = rawId.replace(/[^a-zA-Z0-9_-]/g, '')
  const [impactMode, setImpactMode] = useState(false)
  const [selectedService, setSelectedService] = useState<string | null>(null)
  const [subgraphService, setSubgraphService] = useState<string | null>(null)
  const [activeNodeId, setActiveNodeId] = useState<string | null>(null)
  const [zoom, setZoom] = useState(1)
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [visibleTypes, setVisibleTypes] = useState<Record<string, boolean>>({
    'saga-step': true,
    'sync-query': true,
    'event-subscription': true,
  })

  const servicesQuery = useQuery({
    queryKey: ['service-registry-all-services'],
    queryFn: fetchAllServices,
  })
  const depsQuery = useQuery({
    queryKey: ['service-registry-all-dependencies'],
    queryFn: fetchAllDependencies,
  })
  const driftQuery = useQuery({
    queryKey: ['service-registry-drift'],
    queryFn: () => serviceRegistryApi.drift(),
    retry: false,
  })

  const { nodes: allNodes, edges: allEdges } = useMemo(() => {
    const nodeMap = new Map<string, TopologyNode>()
    const services = servicesQuery.data?.data || []
    services.forEach((service) => {
      nodeMap.set(service.name, {
        id: service.name,
        kind: 'service',
        name: service.name,
        service,
        category: getLayoutCategory(service, service.name),
        status: service.health?.status,
      })
    })

    const aliasMap = new Map<string, string>()
    nodeMap.forEach((_, name) => {
      aliasMap.set(name, name)
      if (name.endsWith('-service')) {
        const short = name.slice(0, -8)
        if (!aliasMap.has(short)) aliasMap.set(short, name)
      } else if (!aliasMap.has(`${name}-service`)) {
        aliasMap.set(`${name}-service`, name)
      }
    })

    const resolveService = (raw?: string): string => {
      const value = String(raw || '').trim()
      if (!value) return ''
      if (aliasMap.has(value)) return aliasMap.get(value) as string
      const prefixMatches = Array.from(nodeMap.keys()).filter((key) => key.startsWith(`${value}-`))
      if (prefixMatches.length === 1) return prefixMatches[0]
      return value
    }

    const ensureServiceNode = (name: string) => {
      if (!nodeMap.has(name)) {
        nodeMap.set(name, {
          id: name,
          kind: 'service',
          name,
          category: getLayoutCategory(undefined, name),
          synthetic: true,
        })
      }
    }

    const edgeList: TopologyEdge[] = []
    const deps = depsQuery.data?.data || []
    deps.forEach((dep, index) => {
      const type = String(dep.type || 'sync-query')
      const rawFrom = dep.caller || dep.subscriber
      if (!rawFrom) return
      if (dep.callee) {
        const source = resolveService(String(rawFrom))
        const target = resolveService(String(dep.callee))
        if (!source || !target) return
        ensureServiceNode(source)
        ensureServiceNode(target)
        edgeList.push({
          id: `${index}-${source}-${target}-${type}`,
          source,
          target,
          type,
          dep,
        })
      } else if (dep.event) {
        const subscriber = resolveService(String(rawFrom))
        if (!subscriber) return
        ensureServiceNode(subscriber)
        const eventName = String(dep.event).trim()
        const eventId = `event:${eventName}`
        if (!nodeMap.has(eventId)) {
          nodeMap.set(eventId, {
            id: eventId,
            kind: 'event',
            name: eventName,
            event: eventName,
            category: 'event',
          })
        }
        // Event flow points from the event node into the subscribing service.
        edgeList.push({
          id: `${index}-${eventId}-${subscriber}-${type}`,
          source: eventId,
          target: subscriber,
          type,
          dep,
        })
      }
    })

    return { nodes: Array.from(nodeMap.values()), edges: edgeList }
  }, [servicesQuery.data, depsQuery.data])

  const nodes = useMemo(() => {
    const query = search.trim().toLowerCase()
    return allNodes.filter((node) => {
      if (node.kind === 'service' && statusFilter) {
        const normalized = String(node.status || 'UNKNOWN').toLowerCase().replace(/-/g, '_')
        if (!normalized.startsWith(statusFilter)) return false
      }
      if (!query) return true
      return [node.name, node.service?.displayName, node.service?.category, node.service?.ownerTeam, node.event]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(query))
    })
  }, [allNodes, search, statusFilter])

  const edges = useMemo(() => {
    const visibleIds = new Set(nodes.map((node) => node.id))
    return allEdges.filter((edge) => visibleIds.has(edge.source) && visibleIds.has(edge.target))
  }, [allEdges, nodes])

  const nodeMap = useMemo(() => new Map(nodes.map((node) => [node.id, node])), [nodes])

  const layout = useMemo(() => {
    const groups: Record<string, TopologyNode[]> = {}
    nodes.forEach((node) => {
      const category = node.kind === 'event' ? 'event' : node.category || 'other'
      if (!groups[category]) groups[category] = []
      groups[category].push(node)
    })
    const connectionCount = new Map<string, number>()
    edges.forEach((edge) => {
      connectionCount.set(edge.source, (connectionCount.get(edge.source) || 0) + 1)
      connectionCount.set(edge.target, (connectionCount.get(edge.target) || 0) + 1)
    })
    Object.values(groups).forEach((list) => {
      list.sort((a, b) =>
        (connectionCount.get(b.id) || 0) - (connectionCount.get(a.id) || 0) || a.name.localeCompare(b.name),
      )
    })
    const orderedKeys = [
      ...CATEGORY_ORDER.filter((key) => groups[key] && groups[key].length > 0),
      ...Object.keys(groups).filter((key) => !CATEGORY_ORDER.includes(key)).sort(),
    ]
    const positions: Record<string, Position> = {}
    let maxRows = 1
    orderedKeys.forEach((category, columnIndex) => {
      const list = groups[category]
      maxRows = Math.max(maxRows, list.length)
      const x = MARGIN_X + columnIndex * (NODE_W + COL_GAP)
      list.forEach((node, rowIndex) => {
        positions[node.id] = { x, y: MARGIN_Y + rowIndex * (NODE_H + ROW_GAP), column: category }
      })
    })
    const columnHeaders = orderedKeys.map((category, columnIndex) => ({
      category,
      x: MARGIN_X + columnIndex * (NODE_W + COL_GAP) + NODE_W / 2,
    }))
    const svgW = Math.max(
      480,
      MARGIN_X * 2 + Math.max(1, orderedKeys.length) * NODE_W + Math.max(0, orderedKeys.length - 1) * COL_GAP,
    )
    const svgH = Math.max(240, MARGIN_Y * 2 + maxRows * (NODE_H + ROW_GAP) - ROW_GAP)
    return { positions, columnHeaders, svgW, svgH }
  }, [nodes, edges])

  const impactSet = useMemo(() => {
    if (!selectedService || !impactMode) return new Set<string>()
    const set = new Set<string>([selectedService])
    let changed = true
    while (changed) {
      changed = false
      edges.forEach((edge) => {
        if (set.has(edge.source) && !set.has(edge.target)) {
          set.add(edge.target)
          changed = true
        }
        if (set.has(edge.target) && !set.has(edge.source)) {
          set.add(edge.source)
          changed = true
        }
      })
    }
    return set
  }, [selectedService, impactMode, edges])

  const impactedServiceCount = useMemo(() => {
    if (!impactMode || !selectedService) return 0
    return nodes.filter(
      (node) => node.kind === 'service' && node.id !== selectedService && impactSet.has(node.id),
    ).length
  }, [impactMode, selectedService, impactSet, nodes])

  const visibleEdges = useMemo(
    () => edges.filter((edge) => visibleTypes[edge.type] !== false),
    [edges, visibleTypes],
  )

  const serviceNodes = useMemo(() => nodes.filter((node) => node.kind === 'service'), [nodes])
  const eventNodeCount = useMemo(() => nodes.filter((node) => node.kind === 'event').length, [nodes])

  const handleRefresh = () => {
    void Promise.all([servicesQuery.refetch(), depsQuery.refetch(), driftQuery.refetch()])
  }

  const handleToggleType = (type: string) => {
    setVisibleTypes((prev) => ({ ...prev, [type]: !prev[type] }))
  }

  const handleOpenFromSubgraph = (name: string) => {
    setSubgraphService(null)
    onOpenService(name)
  }

  const markerId = (type: string) => `${prefix}-arrow-${safeMarkerSuffix(type)}`

  const isLoading = servicesQuery.isLoading || depsQuery.isLoading
  const isError = servicesQuery.isError || depsQuery.isError
  const queryError = servicesQuery.error || depsQuery.error
  const truncated = Boolean(servicesQuery.data?.truncated || depsQuery.data?.truncated)

  const cardTitle = t('sc.registry.topology.title', { defaultValue: 'Service topology' })
  if (isLoading) {
    return (
      <Card title={cardTitle}>
        <PageState state="loading" compact />
      </Card>
    )
  }

  if (isError) {
    return (
      <Card title={cardTitle}>
        <EmptyState
          variant="error"
          title={t('sc.registry.topology.errorTitle', { defaultValue: 'Failed to load topology' })}
          description={apiErrorMessage(queryError, t, 'sc.loadFailed')}
          onRetry={handleRefresh}
          compact
        />
      </Card>
    )
  }

  if (nodes.length === 0) {
    return (
      <Card title={cardTitle}>
        <EmptyState
          variant="empty"
          title={t('sc.registry.topology.emptyTitle', { defaultValue: 'No topology data' })}
          description={t('sc.registry.topology.emptyDesc', {
            defaultValue: 'No services or dependencies were returned by the registry.',
          })}
          compact
        />
      </Card>
    )
  }

  const activeNode = activeNodeId ? nodeMap.get(activeNodeId) : undefined
  const activeLabel = activeNode
    ? activeNode.kind === 'event'
      ? activeNode.name
      : activeNode.service?.displayName || activeNode.name
    : ''
  const activateLabel = impactMode
    ? t('sc.registry.topology.actionSelect', { defaultValue: 'select for impact analysis' })
    : t('sc.registry.topology.actionOpen', { defaultValue: 'open 1-hop view' })

  return (
    <Card title={cardTitle}>
      <div className="space-y-3">
        <div className="flex flex-wrap items-end justify-between gap-3">
          <p className="text-xs text-surface-muted">
            {t('sc.registry.topology.description', {
              defaultValue: 'Calls and event subscriptions from the full registry.',
            })}
          </p>
          <Button size="sm" variant="secondary" loading={servicesQuery.isFetching || depsQuery.isFetching} onClick={handleRefresh}>
            <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
            {t('common.refresh', { defaultValue: 'Refresh' })}
          </Button>
        </div>

        {driftQuery.data && (() => {
          const drift = driftQuery.data
          const source = drift.discoverySource || (drift.driftApplicable ? 'kubernetes' : 'static')
          const available = drift.discoveryAvailable ?? drift.driftApplicable ?? true
          const missing = drift.missingInKubernetes || []
          const unregistered = drift.unregisteredWorkloads || []
          if (!available) {
            return (
              <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
                {t('sc.registry.drift.fallback', {
                  reason: drift.discoveryReason || 'Kubernetes discovery unavailable',
                  defaultValue: 'Kubernetes discovery unavailable ({{reason}}); showing static endpoint health fallback.',
                })}
              </div>
            )
          }
          if (source !== 'kubernetes') {
            return (
              <div role="status" className="rounded-md border border-surface-border bg-surface-subtle px-3 py-2 text-xs text-surface-secondary">
                {t('sc.registry.drift.staticMode', {
                  defaultValue: 'Static discovery mode (non-Kubernetes). Configure Kubernetes discovery in Helm to inspect live workload drift.',
                })}
              </div>
            )
          }
          return (
            <div
              role="status"
              className={`rounded-md border px-3 py-2 text-xs ${
                drift.driftDetected
                  ? 'border-status-warning-border bg-status-warning-bg text-status-warning'
                  : 'border-status-success-border bg-status-success-bg text-status-success'
              }`}
            >
              {drift.driftDetected
                ? t('sc.registry.drift.detected', {
                    missing: missing.length,
                    unregistered: unregistered.length,
                    defaultValue: 'Kubernetes drift detected: {{missing}} active services missing in Kubernetes, {{unregistered}} unregistered workloads',
                  })
                : t('sc.registry.drift.inSync', {
                    matched: drift.matched.length,
                    defaultValue: 'Registry and Kubernetes are in sync ({{matched}} active services)',
                  })}
            </div>
          )
        })()}

        <div className="grid grid-cols-1 gap-2 sm:grid-cols-[minmax(0,1fr)_180px]">
          <div className="relative">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
            <Input
              type="search"
              aria-label={t('sc.registry.topology.searchLabel', { defaultValue: 'Search services in topology' })}
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              placeholder={t('sc.registry.topology.searchPlaceholder', { defaultValue: 'Filter services or events...' })}
              className="pl-9"
            />
          </div>
          <Select
            aria-label={t('sc.registry.topology.healthFilter', { defaultValue: 'Health filter' })}
            value={statusFilter}
            onChange={setStatusFilter}
            options={[
              { value: '', label: t('sc.registry.allHealth', { defaultValue: 'All statuses' }) },
              { value: 'up', label: t('sc.registry.health.up', { defaultValue: 'UP' }) },
              { value: 'degraded', label: t('sc.registry.health.degraded', { defaultValue: 'DEGRADED' }) },
              { value: 'down', label: t('sc.registry.health.down', { defaultValue: 'DOWN' }) },
              { value: 'not_deployed', label: t('sc.registry.health.notDeployed', { defaultValue: 'NOT DEPLOYED' }) },
              { value: 'embedded', label: t('sc.registry.health.embedded', { defaultValue: 'EMBEDDED' }) },
              { value: 'retired', label: t('sc.registry.health.retired', { defaultValue: 'RETIRED' }) },
              { value: 'unknown', label: t('sc.registry.health.unknown', { defaultValue: 'UNKNOWN' }) },
            ]}
          />
        </div>

        {truncated && (
          <div
            role="status"
            className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning"
          >
            {t('sc.registry.topology.truncatedWarning', {
              defaultValue: 'Topology data may be truncated because not all pages could be loaded.',
            })}
          </div>
        )}

        <div className="flex flex-wrap items-center gap-2">
          <Button
            size="sm"
            variant={impactMode ? 'primary' : 'secondary'}
            aria-pressed={impactMode}
            onClick={() => setImpactMode((prev) => !prev)}
          >
            <GitBranch className="w-3.5 h-3.5" aria-hidden="true" />
            {impactMode
              ? t('sc.registry.topology.impactOn', { defaultValue: 'Impact analysis on' })
              : t('sc.registry.topology.impactOff', { defaultValue: 'Impact analysis off' })}
          </Button>

          {EDGE_TYPES.map((type) => {
            const enabled = visibleTypes[type] !== false
            const style = EDGE_STYLES[type]
            return (
              <button
                key={type}
                type="button"
                aria-pressed={enabled}
                onClick={() => handleToggleType(type)}
                className={`inline-flex min-h-[36px] items-center gap-1.5 rounded-md border border-surface-border bg-surface-card px-2.5 py-1.5 text-xs text-surface-secondary hover:bg-surface-subtle ${
                  enabled ? '' : 'opacity-50'
                }`}
              >
                <svg width="20" height="8" aria-hidden="true" className="shrink-0">
                  <line
                    x1="0"
                    y1="4"
                    x2="20"
                    y2="4"
                    strokeWidth={type === 'saga-step' ? 2.5 : 1.5}
                    strokeDasharray={type === 'event-subscription' ? '4 3' : undefined}
                    className={style.strokeClass}
                  />
                </svg>
                {t(`sc.registry.dependencyTypes.${type}`, { defaultValue: type })}
              </button>
            )
          })}

          <div className="flex items-center gap-1 sm:ml-auto">
            <IconButton
              label={t('sc.registry.topology.zoomOut', { defaultValue: 'Zoom out' })}
              size="sm"
              onClick={() => setZoom((value) => Math.max(0.5, Math.round((value - 0.15) * 100) / 100))}
            >
              <ZoomOut className="w-4 h-4" aria-hidden="true" />
            </IconButton>
            <span className="text-xs tabular-nums text-surface-secondary min-w-[44px] text-center">
              {Math.round(zoom * 100)}%
            </span>
            <IconButton
              label={t('sc.registry.topology.zoomIn', { defaultValue: 'Zoom in' })}
              size="sm"
              onClick={() => setZoom((value) => Math.min(2.5, Math.round((value + 0.15) * 100) / 100))}
            >
              <ZoomIn className="w-4 h-4" aria-hidden="true" />
            </IconButton>
            <IconButton
              label={t('sc.registry.topology.zoomReset', { defaultValue: 'Fit to view' })}
              size="sm"
              onClick={() => setZoom(1)}
            >
              <Maximize2 className="w-4 h-4" aria-hidden="true" />
            </IconButton>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-surface-secondary" aria-live="polite">
          <span>
            {t('sc.registry.topology.counts', {
              services: serviceNodes.length,
              dependencies: edges.length,
              events: eventNodeCount,
              defaultValue: '{{services}} services · {{dependencies}} dependency edges · {{events}} event nodes',
            })}
          </span>
          {impactMode && selectedService && (
            <span className="font-medium text-surface-ink">
              {t('sc.registry.topology.impactSelected', {
                name: nodeMap.get(selectedService)?.service?.displayName || selectedService,
                count: impactedServiceCount,
                defaultValue: 'Selected: {{name}} — {{count}} affected services',
              })}
            </span>
          )}
          {!impactMode && activeNodeId && activeLabel && (
            <span className="font-medium text-surface-ink">
              {t('sc.registry.topology.focused', {
                name: activeLabel,
                defaultValue: 'Focused: {{name}}',
              })}
            </span>
          )}
          {impactMode && !selectedService && (
            <span>
              {t('sc.registry.topology.impactHint', {
                defaultValue: 'Select a service to highlight affected services (upstream and downstream).',
              })}
            </span>
          )}
        </div>

        <div
          className="w-full min-w-0 overflow-auto rounded-md border border-surface-border bg-surface-page max-h-[70vh]"
          role="region"
          aria-label={t('sc.registry.topology.label', { defaultValue: 'Topology graph' })}
          tabIndex={0}
        >
          <svg
            viewBox={`0 0 ${layout.svgW} ${layout.svgH}`}
            className="block h-auto max-w-none"
            style={{
              width: `${zoom * 100}%`,
              minWidth: `${Math.min(Math.max(layout.svgW, 480), 900) * zoom}px`,
              aspectRatio: `${layout.svgW} / ${layout.svgH}`,
            }}
            role="group"
            aria-label={t('sc.registry.topology.counts', {
              services: serviceNodes.length,
              dependencies: edges.length,
              events: eventNodeCount,
              defaultValue: '{{services}} services · {{dependencies}} dependency edges · {{events}} event nodes',
            })}
          >
            <defs>
              {[
                { suffix: 'sync', cls: 'fill-surface-muted' },
                { suffix: 'saga', cls: 'fill-status-warning' },
                { suffix: 'event', cls: 'fill-status-success' },
                { suffix: 'highlight', cls: 'fill-status-info' },
              ].map(({ suffix, cls }) => (
                <marker
                  key={suffix}
                  id={`${prefix}-arrow-${suffix}`}
                  markerWidth="8"
                  markerHeight="8"
                  refX="7"
                  refY="4"
                  orient="auto"
                  markerUnits="userSpaceOnUse"
                >
                  <path d="M0,0 L8,4 L0,8 L2,4 Z" className={cls} />
                </marker>
              ))}
            </defs>

            {visibleEdges.map((edge) => {
              const p1 = layout.positions[edge.source]
              const p2 = layout.positions[edge.target]
              if (!p1 || !p2) return null
              const style = EDGE_STYLES[edge.type] || EDGE_STYLES['sync-query']
              const highlighted = Boolean(
                activeNodeId && (edge.source === activeNodeId || edge.target === activeNodeId),
              )
              const impactActive = Boolean(
                impactMode &&
                  selectedService &&
                  impactSet.has(edge.source) &&
                  impactSet.has(edge.target),
              )
              const dimmed = Boolean(
                (activeNodeId && !highlighted) ||
                  (impactMode && selectedService && !impactActive),
              )
              const d = buildEdgePath(p1, p2)
              return (
                <path
                  key={edge.id}
                  d={d}
                  fill="none"
                  className={highlighted ? 'stroke-status-info' : style.strokeClass}
                  strokeWidth={highlighted ? 2.5 : style.width}
                  strokeDasharray={style.dash}
                  opacity={dimmed ? 0.12 : highlighted ? 1 : style.opacity}
                  markerEnd={`url(#${markerId(highlighted ? 'highlight' : edge.type)})`}
                />
              )
            })}

            {layout.columnHeaders.map(({ category, x }) => (
              <text
                key={category}
                x={x}
                y={22}
                textAnchor="middle"
                className="fill-surface-muted text-xs font-semibold"
              >
                {t(`sc.registry.categories.${category}`, {
                  defaultValue:
                    category === 'event'
                      ? t('sc.registry.topology.eventNode', { defaultValue: 'Event' })
                      : category,
                })}
              </text>
            ))}

            {nodes.map((node) => {
              const pos = layout.positions[node.id]
              if (!pos) return null
              const isService = node.kind === 'service'
              return (
                <GraphNode
                  key={node.id}
                  node={node}
                  x={pos.x}
                  y={pos.y}
                  active={activeNodeId === node.id}
                  selected={selectedService === node.id}
                  inImpact={Boolean(impactMode && selectedService && impactSet.has(node.id))}
                  onActiveChange={setActiveNodeId}
                  onActivate={
                    isService
                      ? () => {
                          if (impactMode) {
                            setSelectedService(node.id)
                            setActiveNodeId(node.id)
                          } else {
                            setSubgraphService(node.id)
                          }
                        }
                      : undefined
                  }
                  onActivateLabel={isService ? activateLabel : undefined}
                />
              )
            })}
          </svg>
        </div>

        <details className="rounded-md border border-surface-border bg-surface-card">
          <summary className="flex min-h-[44px] cursor-pointer items-center gap-2 px-3 py-2 text-sm font-medium text-surface-ink">
            {t('sc.registry.topology.summaryTitle', { defaultValue: 'Accessible summary table' })}
          </summary>
          <div className="border-t border-surface-border p-3 space-y-4">
            <section>
              <h4 className="text-xs font-semibold text-surface-secondary mb-2">
                {t('sc.registry.topology.summaryServices', { defaultValue: 'Services' })}
              </h4>
              <div className="overflow-x-auto">
                <table className="w-full text-left text-xs">
                  <thead className="text-surface-muted">
                    <tr>
                      <th scope="col" className="py-1.5 pr-3 font-semibold">{t('sc.service', { defaultValue: 'Service' })}</th>
                      <th scope="col" className="py-1.5 pr-3 font-semibold">{t('sc.category', { defaultValue: 'Category' })}</th>
                      <th scope="col" className="py-1.5 pr-3 font-semibold">{t('sc.status', { defaultValue: 'Status' })}</th>
                      <th scope="col" className="py-1.5 font-semibold">{t('sc.actions', { defaultValue: 'Actions' })}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {serviceNodes.map((node) => (
                      <tr key={node.id} className="border-t border-surface-border/70">
                        <td className="py-2 pr-3">
                          <div className="font-medium text-surface-ink break-words">
                            {node.service?.displayName || node.name}
                          </div>
                          {node.service?.displayName && node.service.displayName !== node.name && (
                            <div className="font-mono text-surface-muted break-all">{node.name}</div>
                          )}
                        </td>
                        <td className="py-2 pr-3">
                          <CategoryBadge category={node.service?.category} />
                        </td>
                        <td className="py-2 pr-3">
                          <HealthBadge status={node.status} />
                        </td>
                        <td className="py-2">
                          <div className="flex flex-wrap gap-2">
                            <Button size="sm" variant="secondary" onClick={() => onOpenService(node.name)}>
                              {t('common.details', { defaultValue: 'Details' })}
                            </Button>
                            <Button size="sm" variant="ghost" onClick={() => setSubgraphService(node.name)}>
                              {t('sc.registry.topology.subgraphAction', { defaultValue: '1-hop upstream/downstream' })}
                            </Button>
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>

            <section>
              <h4 className="text-xs font-semibold text-surface-secondary mb-2">
                {t('sc.registry.topology.summaryDeps', { defaultValue: 'Dependency edges' })}
              </h4>
              {edges.length > 0 ? (
                <div className="overflow-x-auto max-h-72">
                  <table className="w-full text-left text-xs">
                    <thead className="text-surface-muted">
                      <tr>
                        <th scope="col" className="py-1.5 pr-3 font-semibold">{t('sc.registry.topology.from', { defaultValue: 'From' })}</th>
                        <th scope="col" className="py-1.5 pr-3 font-semibold">{t('sc.registry.topology.to', { defaultValue: 'To' })}</th>
                        <th scope="col" className="py-1.5 pr-3 font-semibold">{t('sc.type', { defaultValue: 'Type' })}</th>
                        <th scope="col" className="py-1.5 font-semibold">{t('sc.registry.columns.interface', { defaultValue: 'Interface / Event' })}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {edges.map((edge) => {
                        const fromNode = nodeMap.get(edge.source)
                        const toNode = nodeMap.get(edge.target)
                        const labelFor = (node: TopologyNode | undefined, fallback: string) => {
                          if (!node) return fallback
                          if (node.kind === 'event') {
                            return `${t('sc.registry.dependencies.eventTarget', { defaultValue: 'Event' })}: ${node.name}`
                          }
                          return node.service?.displayName || node.name
                        }
                        return (
                          <tr key={edge.id} className="border-t border-surface-border/70">
                            <td className="py-1.5 pr-3 break-all">{labelFor(fromNode, edge.source)}</td>
                            <td className="py-1.5 pr-3 break-all">{labelFor(toNode, edge.target)}</td>
                            <td className="py-1.5 pr-3"><TypeBadge type={edge.type} /></td>
                            <td className="py-1.5 break-all text-surface-secondary">
                              {edge.dep.interface || edge.dep.event || '—'}
                            </td>
                          </tr>
                        )
                      })}
                    </tbody>
                  </table>
                </div>
              ) : (
                <p className="text-xs text-surface-muted">
                  {t('sc.registry.topology.noEdges', { defaultValue: 'No dependency edges in the registry.' })}
                </p>
              )}
            </section>
          </div>
        </details>

        {eventNodeCount > 0 && (
          <div className="flex items-center gap-1.5 text-xs text-surface-muted">
            <Radio className="w-3.5 h-3.5" aria-hidden="true" />
            {t('sc.registry.topology.eventHint', {
              defaultValue: 'Event nodes represent event subscriptions; dashed green edges point to the subscribing service.',
            })}
          </div>
        )}
      </div>

      <SubgraphModal
        open={Boolean(subgraphService)}
        serviceName={subgraphService}
        nodes={nodes}
        edges={edges}
        onClose={() => setSubgraphService(null)}
        onOpenService={handleOpenFromSubgraph}
      />
    </Card>
  )
}
