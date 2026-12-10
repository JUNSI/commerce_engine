import { useState, useEffect, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import {
  Server, CheckCircle, XCircle, AlertCircle, RefreshCw,
  Save, FileText, Activity, Shield, Zap,
  ArrowRight, Download, Map as MapIcon, GitBranch
} from 'lucide-react'
import { usePermission } from '@/hooks/usePermission'
import { serviceRegistryApi } from '@/services/api'
import SagaManagementPage from './SagaManagementPage'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'
import Input from '@/components/ui/Input'
import TextArea from '@/components/ui/TextArea'

function HealthBadge({ status }: { status: string }) {
  if (status === 'UP' || status?.startsWith('UP')) {
    return <Badge tone="success"><CheckCircle className="w-3 h-3 mr-1" />UP</Badge>
  }
  if (status?.startsWith('DOWN')) {
    return <Badge tone="danger"><XCircle className="w-3 h-3 mr-1" />DOWN</Badge>
  }
  return <Badge tone="warning"><AlertCircle className="w-3 h-3 mr-1" />{status || 'UNKNOWN'}</Badge>
}

function TypeBadge({ type }: { type: string }) {
  const map: Record<string, { tone: any; icon: any }> = {
    'sync-query': { tone: 'info', icon: Zap },
    'saga-step': { tone: 'warning', icon: Activity },
    'event-subscription': { tone: 'success', icon: Shield },
  }
  const cfg = map[type] || { tone: 'default', icon: Server }
  const Icon = cfg.icon
  return <Badge tone={cfg.tone} size="sm"><Icon className="w-3 h-3 mr-1" />{type}</Badge>
}

// ===================== 服务拓扑图 =====================

interface ServiceItem {
  name: string
  health?: { status: string; detail: string; responseTimeMs: number }
  displayName?: string
  category?: string
}

interface DepItem {
  caller?: string
  callee?: string
  subscriber?: string
  event?: string
  type?: string
}

function ServiceSubgraphModal({
  serviceName,
  services,
  deps,
  open,
  onClose,
}: {
  serviceName: string | null
  services: ServiceItem[]
  deps: DepItem[]
  open: boolean
  onClose: () => void
}) {
  const { t } = useTranslation()
  if (!open || !serviceName) return null

  const svc = services.find(s => s.name === serviceName)
  if (!svc) return null

  // upstream = callers/subscribers pointing to this service
  const upstreamDeps = deps.filter(d => (d.callee === serviceName || d.event === serviceName))
  const upstreamNames = Array.from(new Set(upstreamDeps.map(d => d.caller || d.subscriber).filter(Boolean)))
  const upstreamServices = upstreamNames.map(n => services.find(s => s.name === n)).filter(Boolean) as ServiceItem[]

  // downstream = callees/events this service points to
  const downstreamDeps = deps.filter(d => (d.caller === serviceName || d.subscriber === serviceName))
  const downstreamNames = Array.from(new Set(downstreamDeps.map(d => d.callee || d.event).filter(Boolean)))
  const downstreamServices = downstreamNames.map(n => services.find(s => s.name === n)).filter(Boolean) as ServiceItem[]

  const nodeW = 130
  const nodeH = 44
  const gapY = 16
  const marginX = 30
  const marginY = 28
  const colGap = 50

  const leftX = marginX
  const centerX = leftX + nodeW + colGap
  const rightX = centerX + nodeW + colGap

  const svgH = Math.max(300, marginY * 2 + Math.max(upstreamServices.length, downstreamServices.length, 1) * (nodeH + gapY))
  const svgW = rightX + nodeW + marginX

  const getPos = (list: ServiceItem[], colX: number) => {
    const startY = (svgH - list.length * (nodeH + gapY) + gapY) / 2
    return list.map((s, i) => ({ s, x: colX, y: startY + i * (nodeH + gapY) }))
  }

  const upPos = getPos(upstreamServices, leftX)
  const centerPos = getPos([svc], centerX)[0]
  const downPos = getPos(downstreamServices, rightX)

  const allPos = [...upPos, centerPos, ...downPos]
  const posMap: Record<string, { x: number; y: number }> = {}
  allPos.forEach(p => { posMap[p.s.name] = { x: p.x, y: p.y } })

  const LINE_STYLES: Record<string, { color: string; width: number; dash?: string }> = {
    'saga-step': { color: '#f97316', width: 2 },
    'sync-query': { color: '#94a3b8', width: 1.5 },
    'event-subscription': { color: '#22c55e', width: 1.5, dash: '4,4' },
  }

  const renderLines = (depList: DepItem[], isUpstream: boolean) => {
    return depList.map((d, i) => {
      const from = isUpstream ? (d.caller || d.subscriber) : serviceName
      const to = isUpstream ? serviceName : (d.callee || d.event)
      const p1 = posMap[from || '']
      const p2 = posMap[to || '']
      if (!p1 || !p2) return null
      const style = LINE_STYLES[d.type || 'sync-query'] || LINE_STYLES['sync-query']
      const dx = p2.x - p1.x
      const cpOffset = Math.max(Math.abs(dx) * 0.4, 40)
      // All arrows flow left-to-right: upstream -> center -> downstream
      const startX = p1.x + nodeW
      const endX = p2.x
      const cp1x = startX + cpOffset
      const cp2x = endX - cpOffset
      const dPath = `M${startX},${p1.y + nodeH / 2} C${cp1x},${p1.y + nodeH / 2} ${cp2x},${p2.y + nodeH / 2} ${endX},${p2.y + nodeH / 2}`
      return (
        <g key={i}>
          <path d={dPath} fill="none" stroke={style.color} strokeWidth={style.width} strokeDasharray={style.dash} markerEnd="url(#subArrow)" />
          {d.type && (
            <text
              x={(p1.x + nodeW + p2.x) / 2}
              y={(p1.y + p2.y + nodeH) / 2 - 4}
              textAnchor="middle"
              className="text-[9px] fill-slate-400"
            >
              {d.type === 'saga-step' ? 'Saga' : d.type === 'event-subscription' ? 'Event' : 'Sync'}
            </text>
          )}
        </g>
      )
    })
  }

  const renderNode = (p: { s: ServiceItem; x: number; y: number }, isCenter: boolean) => (
    <g key={p.s.name}>
      <rect
        x={p.x} y={p.y} width={nodeW} height={nodeH} rx={6}
        className={isCenter ? 'fill-primary-50 stroke-primary-400 stroke-2' : 'fill-white stroke-slate-300'}
      />
      <text x={p.x + nodeW / 2} y={p.y + 20} textAnchor="middle" className="text-xs font-medium fill-slate-700 pointer-events-none">
        {p.s.displayName || p.s.name}
      </text>
      <text x={p.x + nodeW / 2} y={p.y + 36} textAnchor="middle" className="text-[10px] fill-slate-400 pointer-events-none">
        {p.s.health?.status || 'UNKNOWN'}
      </text>
      <circle
        cx={p.x + nodeW - 10} cy={p.y + 10} r={5}
        fill={p.s.health?.status?.startsWith('UP') ? '#22c55e' : p.s.health?.status?.startsWith('DOWN') ? '#ef4444' : '#f59e0b'}
        className="pointer-events-none"
      />
    </g>
  )

  return (
    <Modal open={open} title={`${svc.displayName || svc.name} — ${t('sc.upstreamDownstream')}`} onClose={onClose} size="3xl">
      <div className="space-y-3 w-[720px]">
        <div className="flex items-center justify-between text-xs text-slate-500">
          <span>{t('sc.upstream')}: {upstreamServices.length}</span>
          <span className="font-medium text-primary-600">{svc.displayName || svc.name}</span>
          <span>{t('sc.downstream')}: {downstreamServices.length}</span>
        </div>
        <div className="rounded-lg border border-slate-200 bg-white overflow-auto">
          <svg width={svgW} height={svgH} className="block">
            <defs>
              <marker id="subArrow" markerWidth="8" markerHeight="8" refX="7" refY="4" orient="auto">
                <path d="M0,0 L8,4 L0,8 L2,4 Z" fill="#94a3b8" />
              </marker>
            </defs>
            {renderLines(upstreamDeps, true)}
            {renderLines(downstreamDeps, false)}
            {upPos.map(p => renderNode(p, false))}
            {renderNode(centerPos, true)}
            {downPos.map(p => renderNode(p, false))}
            {/* Column labels */}
            <text x={leftX + nodeW / 2} y={20} textAnchor="middle" className="text-[10px] font-semibold fill-slate-400">{t('sc.upstream')}</text>
            <text x={centerX + nodeW / 2} y={20} textAnchor="middle" className="text-[10px] font-semibold fill-primary-400">{t('sc.currentService')}</text>
            <text x={rightX + nodeW / 2} y={20} textAnchor="middle" className="text-[10px] font-semibold fill-slate-400">{t('sc.downstream')}</text>
          </svg>
        </div>
        <div className="flex items-center gap-3 text-[10px] text-slate-500">
          <span className="flex items-center gap-1"><span className="w-3 h-0.5 bg-orange-500 inline-block" />Saga</span>
          <span className="flex items-center gap-1"><span className="w-3 h-0.5 bg-slate-400 inline-block" />Sync</span>
          <span className="flex items-center gap-1"><span className="w-3 h-0.5 bg-green-500 inline-block" style={{ borderTop: '1px dashed #22c55e' }} />Event</span>
        </div>
      </div>
    </Modal>
  )
}

function ServiceTopologyGraph({
  services,
  deps,
  selectedService,
  onSelectService,
  onShowSubgraph,
}: {
  services: ServiceItem[]
  deps: DepItem[]
  selectedService: string | null
  onSelectService: (name: string) => void
  onShowSubgraph: (name: string) => void
}) {
  const [impactMode, setImpactMode] = useState(false)
  const [hoveredService, setHoveredService] = useState<string | null>(null)
  const [visibleTypes, setVisibleTypes] = useState({
    'saga-step': true,
    'sync-query': true,
    'event-subscription': true,
  })

  // 核心业务子类别映射（支持 service-name 格式匹配）
  const CORE_SUB_CATEGORIES: Record<string, string> = {
    order: 'core-trading', payment: 'core-trading', inventory: 'core-trading',
    cart: 'core-trading', customer: 'core-trading', care: 'core-trading',
    catalog: 'core-ops', campaign: 'core-ops', store: 'core-ops',
    'retail-document': 'core-ops', fapiao: 'core-ops', delivery: 'core-ops', address: 'core-ops',
    compliance: 'core-platform', detection: 'core-platform', notification: 'core-platform',
    subscription: 'core-platform', referential: 'core-platform', configuration: 'core-platform',
    'import-export': 'core-platform', scheduler: 'core-platform',
    'saga-orchestrator': 'saga', 'auth-forwarder': 'core-platform',
  }

  const inferCategoryByName = (name: string): string => {
    if (name.startsWith('bff-')) return 'bff'
    if (name.endsWith('-adapter') || name.includes('-adapter')) return 'adapter'
    if (name.includes('consumer') || name.includes('worker')) return 'consumer'
    if (name.startsWith('saga-')) return 'saga'
    // Check if it's a core service
    for (const key of Object.keys(CORE_SUB_CATEGORIES)) {
      if (name === key || name.startsWith(key + '-')) return 'core'
    }
    return 'core-platform'
  }

  const getCoreSubCategory = (name: string): string => {
    for (const [key, value] of Object.entries(CORE_SUB_CATEGORIES)) {
      if (name === key || name.startsWith(key + '-')) return value
    }
    return 'core-platform'
  }

  const getLayoutCategory = (s: ServiceItem): string => {
    const category = s.category || inferCategoryByName(s.name)
    if (category !== 'core') return category
    return getCoreSubCategory(s.name)
  }

  // 按连接数（中心性）排序，减少连线交叉
  const sortedGroups = useMemo(() => {
    const g: Record<string, ServiceItem[]> = {}
    services.forEach(s => {
      const cat = getLayoutCategory(s)
      if (!g[cat]) g[cat] = []
      g[cat].push(s)
    })
    // 计算每个节点的连接数
    const connectionCount = new Map<string, number>()
    services.forEach(s => {
      const count = deps.filter(d =>
        d.caller === s.name || d.callee === s.name || d.subscriber === s.name
      ).length
      connectionCount.set(s.name, count)
    })
    Object.keys(g).forEach(cat => {
      g[cat].sort((a, b) => {
        const countA = connectionCount.get(a.name) || 0
        const countB = connectionCount.get(b.name) || 0
        return countB - countA // 连接多的优先放上面
      })
    })
    return g
  }, [services, deps])

  // 计算影响面
  const impactSet = useMemo(() => {
    if (!selectedService || !impactMode) return new Set<string>()
    const set = new Set<string>([selectedService])
    let changed = true
    while (changed) {
      changed = false
      deps.forEach(d => {
        const caller = d.caller || d.subscriber
        const callee = d.callee || ''
        if (caller && set.has(caller) && !set.has(callee)) {
          set.add(callee)
          changed = true
        }
        if (callee && set.has(callee) && caller && !set.has(caller)) {
          set.add(caller)
          changed = true
        }
      })
    }
    return set
  }, [selectedService, impactMode, deps])

  // 布局参数
  const nodeWidth = 140
  const nodeHeight = 48
  const colGap = 50
  const rowGap = 18
  const marginX = 20
  const marginY = 40

  // 计算每个服务的位置
  const positions = useMemo(() => {
    const pos: Record<string, { x: number; y: number }> = {}
    const catOrder = ['bff', 'core-trading', 'saga', 'core-ops', 'core-platform', 'adapter', 'consumer']
    let currentX = marginX
    catOrder.forEach(cat => {
      const list = sortedGroups[cat] || []
      list.forEach((s, i) => {
        pos[s.name] = { x: currentX, y: marginY + i * (nodeHeight + rowGap) }
      })
      if (list.length > 0) {
        currentX += nodeWidth + colGap
      }
    })
    const others = services.filter(s => !catOrder.includes(getLayoutCategory(s)))
    others.forEach((s, i) => {
      pos[s.name] = { x: currentX, y: marginY + i * (nodeHeight + rowGap) }
    })
    return pos
  }, [sortedGroups, services])

  // 连线样式配置
  const LINE_STYLES: Record<string, { color: string; width: number; dash?: string; opacity: number }> = {
    'saga-step': { color: '#f97316', width: 2, opacity: 0.85 },
    'sync-query': { color: '#94a3b8', width: 1, opacity: 0.3 },
    'event-subscription': { color: '#22c55e', width: 1.5, dash: '3,3', opacity: 0.5 },
  }

  // 连线（贝塞尔曲线）
  const lines = useMemo(() => {
    const result: Array<{
      x1: number; y1: number; x2: number; y2: number;
      cp1x: number; cp1y: number; cp2x: number; cp2y: number;
      active: boolean; from: string; to: string; type: string
    }> = []
    deps.forEach(d => {
      const depType = d.type || 'sync-query'
      if (!visibleTypes[depType as keyof typeof visibleTypes]) return

      const from = d.caller || d.subscriber
      const to = d.callee || d.event
      if (!from || !to) return
      const p1 = positions[from]
      const p2 = positions[to]
      if (!p1 || !p2) return
      const active = !impactMode || (impactSet.has(from) && impactSet.has(to))
      const dx = p2.x - p1.x
      const dy = p2.y - p1.y
      const cpOffset = Math.max(Math.abs(dx) * 0.5, 60)
      // 垂直方向控制点偏移，减少同方向连线重叠
      const cpVertical = dy * 0.25

      result.push({
        x1: p1.x + nodeWidth,
        y1: p1.y + nodeHeight / 2,
        x2: p2.x,
        y2: p2.y + nodeHeight / 2,
        cp1x: p1.x + nodeWidth + cpOffset,
        cp1y: p1.y + nodeHeight / 2 + cpVertical,
        cp2x: p2.x - cpOffset,
        cp2y: p2.y + nodeHeight / 2 - cpVertical,
        active,
        from,
        to,
        type: depType,
      })
    })
    return result
  }, [deps, positions, impactMode, impactSet, visibleTypes])

  const svgWidth = Math.max(800, Object.values(positions).reduce((max, p) => Math.max(max, p.x + nodeWidth), 0) + marginX * 2)
  const svgHeight = Math.max(400, Object.values(positions).reduce((max, p) => Math.max(max, p.y + nodeHeight), 0) + marginY * 2)

  const getNodeColor = (s: ServiceItem) => {
    const isSelected = selectedService === s.name
    const isImpact = impactMode && impactSet.has(s.name)
    const isHovered = hoveredService === s.name
    if (isSelected) return 'fill-primary-100 stroke-primary-500 stroke-2'
    if (isImpact) return 'fill-emerald-50 stroke-emerald-400 stroke-2'
    if (isHovered) return 'fill-sky-50 stroke-sky-400 stroke-2'
    if (s.health?.status?.startsWith('UP')) return 'fill-white stroke-slate-300'
    if (s.health?.status?.startsWith('DOWN')) return 'fill-rose-50 stroke-rose-300'
    return 'fill-slate-50 stroke-slate-300'
  }

  const isLineHighlighted = (l: typeof lines[0]) => {
    if (!hoveredService) return false
    return l.from === hoveredService || l.to === hoveredService
  }

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2 flex-wrap">
        <Button size="sm" variant={impactMode ? 'primary' : 'ghost'} onClick={() => setImpactMode(!impactMode)}>
          <GitBranch className="w-3.5 h-3.5 mr-1" />
          {impactMode ? '关闭影响面' : '影响面分析'}
        </Button>
        {/* 连线类型过滤器 */}
        {[
          { key: 'saga-step', label: 'Saga 步骤', color: '#f97316', dash: undefined as string | undefined },
          { key: 'sync-query', label: '同步查询', color: '#94a3b8', dash: undefined as string | undefined },
          { key: 'event-subscription', label: '事件订阅', color: '#22c55e', dash: '3,3' },
        ].map(({ key, label, color, dash }) => (
          <button
            key={key}
            onClick={() => setVisibleTypes(prev => ({ ...prev, [key]: !prev[key as keyof typeof prev] }))}
            className={`flex items-center gap-1.5 px-2 py-1 rounded-md text-xs transition-colors ${
              visibleTypes[key as keyof typeof visibleTypes] ? 'bg-slate-50 hover:bg-slate-100' : 'bg-slate-100 opacity-40'
            }`}
          >
            <svg width="20" height="8" className="flex-shrink-0">
              <line x1="0" y1="4" x2="20" y2="4" stroke={visibleTypes[key as keyof typeof visibleTypes] ? color : '#cbd5e1'} strokeWidth={key === 'saga-step' ? 2.5 : 1.5} strokeDasharray={dash} />
            </svg>
            {label}
          </button>
        ))}
        {impactMode && selectedService && (
          <span className="text-xs text-slate-500">
            选中: <strong>{selectedService}</strong> — 影响 {impactSet.size} 个服务
          </span>
        )}
        {!impactMode && hoveredService && (
          <span className="text-xs text-slate-500">
            悬停: <strong>{hoveredService}</strong> — 高亮相关依赖
          </span>
        )}
      </div>
      <div className="overflow-auto rounded-lg border border-slate-200 bg-white">
        <svg width={svgWidth} height={svgHeight} className="block"
          onMouseLeave={() => setHoveredService(null)}>
          {/* 连线（贝塞尔曲线） */}
          {lines.map((l, i) => {
            const highlighted = isLineHighlighted(l)
            const style = LINE_STYLES[l.type] || LINE_STYLES['sync-query']
            const d = `M${l.x1},${l.y1} C${l.cp1x},${l.cp1y} ${l.cp2x},${l.cp2y} ${l.x2},${l.y2}`
            const isDimmed = hoveredService && !highlighted && !l.active
            return (
              <path
                key={i}
                d={d}
                fill="none"
                stroke={highlighted ? '#3b82f6' : style.color}
                strokeWidth={highlighted ? 2.5 : style.width}
                strokeDasharray={style.dash}
                opacity={isDimmed ? 0.05 : highlighted ? 1 : style.opacity}
                markerEnd="url(#arrow)"
                className="transition-all"
              />
            )
          })}
          <defs>
            <marker id="arrow" markerWidth="8" markerHeight="8" refX="7" refY="4" orient="auto">
              <path d="M0,0 L8,4 L0,8 L2,4 Z" fill="#94a3b8" />
            </marker>
          </defs>
          {/* 节点 */}
          {services.map(s => {
            const p = positions[s.name]
            if (!p) return null
            return (
              <g
                key={s.name}
                className="cursor-pointer"
                onClick={() => {
                  if (impactMode) {
                    onSelectService(s.name)
                  } else {
                    onShowSubgraph(s.name)
                  }
                }}
                onMouseEnter={() => setHoveredService(s.name)}
                onMouseLeave={() => setHoveredService(null)}
              >
                <rect
                  x={p.x} y={p.y} width={nodeWidth} height={nodeHeight} rx={6}
                  className={`transition-all ${getNodeColor(s)}`}
                />
                <text x={p.x + nodeWidth / 2} y={p.y + 20} textAnchor="middle" className="text-xs font-medium fill-slate-700 pointer-events-none">
                  {s.displayName || s.name}
                </text>
                <text x={p.x + nodeWidth / 2} y={p.y + 36} textAnchor="middle" className="text-[10px] fill-slate-400 pointer-events-none">
                  {s.health?.status || 'UNKNOWN'}
                </text>
                {/* 状态指示点 */}
                <circle
                  cx={p.x + nodeWidth - 10} cy={p.y + 10} r={5}
                  fill={s.health?.status?.startsWith('UP') ? '#22c55e' : s.health?.status?.startsWith('DOWN') ? '#ef4444' : '#f59e0b'}
                  className="pointer-events-none"
                />
              </g>
            )
          })}
          {/* 类别标签 */}
          {[
            { key: 'bff', label: 'BFF 层' },
            { key: 'core-trading', label: '交易域' },
            { key: 'saga', label: 'Saga 编排' },
            { key: 'core-ops', label: '运营域' },
            { key: 'core-platform', label: '平台域' },
            { key: 'adapter', label: '接入' },
            { key: 'consumer', label: '消费者' },
          ].map(({ key, label }) => {
            const list = sortedGroups[key]
            if (!list || list.length === 0) return null
            const firstPos = positions[list[0].name]
            if (!firstPos) return null
            const px = firstPos.x + nodeWidth / 2
            return (
              <text key={key} x={px} y={marginY - 6} textAnchor="middle" className="text-[10px] font-semibold fill-slate-400 uppercase tracking-wider">
                {label}
              </text>
            )
          })}
        </svg>
      </div>
    </div>
  )
}

// ===================== 主组件 =====================

export default function ServiceRegistryTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')
  const [searchParams, setSearchParams] = useSearchParams()
  const validTabs = ['services', 'topology', 'dependencies', 'yaml', 'saga'] as const
  const initialTab = validTabs.includes(searchParams.get('tab') as any) ? (searchParams.get('tab') as typeof validTabs[number]) : 'services'
  const [subTab, setSubTab] = useState<typeof validTabs[number]>(initialTab)

  // Sync tab state to URL
  useEffect(() => {
    setSearchParams({ tab: subTab }, { replace: true })
  }, [subTab])
  const [page, setPage] = useState(0)
  const [size] = useState(100)
  const [search, setSearch] = useState('')
  const [detailService, setDetailService] = useState<string | null>(null)
  const [selectedTopoService, setSelectedTopoService] = useState<string | null>(null)
  const [subgraphService, setSubgraphService] = useState<string | null>(null)
  const [yamlText, setYamlText] = useState('')
  const [yamlPath, setYamlPath] = useState('')
  const [yamlError, setYamlError] = useState<string | null>(null)
  const [yamlDirty, setYamlDirty] = useState(false)

  const { data: servicesData, isLoading: servicesLoading, refetch: refetchServices } = useQuery({
    queryKey: ['service-registry-services', page, size],
    queryFn: () => serviceRegistryApi.listServices({ page, size }),
  })

  const { data: depsData, isLoading: depsLoading } = useQuery({
    queryKey: ['service-registry-dependencies', page, size],
    queryFn: () => serviceRegistryApi.listDependencies({ page, size }),
  })

  const { data: detailData, isLoading: detailLoading } = useQuery({
    queryKey: ['service-registry-detail', detailService],
    queryFn: () => serviceRegistryApi.getServiceDetail(detailService!),
    enabled: !!detailService,
  })

  const { data: yamlData } = useQuery({
    queryKey: ['service-registry-yaml'],
    queryFn: () => serviceRegistryApi.getDependenciesYaml(),
  })

  useEffect(() => {
    if (yamlData) {
      setYamlText(yamlData.yaml)
      setYamlPath(yamlData.path)
      setYamlDirty(false)
      setYamlError(null)
    }
  }, [yamlData])

  const validateMut = useMutation({
    mutationFn: (yaml: string) => serviceRegistryApi.validateDependenciesYaml(yaml),
    onSuccess: (res) => {
      if (res.valid) {
        toast.success(t('common.yamlValidationPassed'))
        setYamlError(null)
      } else {
        toast.error(res.message)
        setYamlError(res.message)
      }
    },
    onError: (e: any) => toast.error(e.response?.data?.message || t('common.validationFailed')),
  })

  const saveMut = useMutation({
    mutationFn: (yaml: string) => serviceRegistryApi.saveDependenciesYaml(yaml),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['service-registry-services'] })
      qc.invalidateQueries({ queryKey: ['service-registry-dependencies'] })
      qc.invalidateQueries({ queryKey: ['service-registry-yaml'] })
      setYamlDirty(false)
      toast.success(t('common.yamlSaved'))
    },
    onError: (e: any) => toast.error(e.response?.data?.message || t('common.saveFailed')),
  })

  const allServices = (servicesData?.data || []) as Array<{
    name: string
    health: { status: string; detail: string; responseTimeMs: number }
    category?: string
    displayName?: string
  }>

  const filteredServices = allServices.filter((s) =>
    !search || s.name.toLowerCase().includes(search.toLowerCase())
  )

  const serviceColumns = [
    {
      title: t('sc.service'),
      dataIndex: 'name',
      key: 'name',
      render: (v: string) => (
        <button
          onClick={() => setDetailService(v)}
          className="flex items-center gap-2 text-primary-600 hover:text-primary-700 font-medium"
        >
          <Server className="w-4 h-4" />
          {v}
        </button>
      ),
    },
    {
      title: t('sc.status'),
      key: 'health',
      render: (_: any, row: any) => <HealthBadge status={row.health?.status} />,
    },
    {
      title: t('sc.responseTime'),
      key: 'responseTime',
      render: (_: any, row: any) => <span className="text-xs text-slate-500">{row.health?.responseTimeMs || 0}ms</span>,
    },
    {
      title: t('sc.actions'),
      key: 'actions',
      render: (_: any, row: any) => (
        <Button size="sm" variant="ghost" onClick={() => setDetailService(row.name)}>
          <Activity className="w-3.5 h-3.5" />
        </Button>
      ),
    },
  ]

  const depColumns = [
    { title: 'Caller', dataIndex: 'caller', key: 'caller', render: (v: string, row: any) => v || row.subscriber || '-' },
    { title: 'Callee', dataIndex: 'callee', key: 'callee', render: (v: string, row: any) => v || row.event || '-' },
    {
      title: 'Type',
      dataIndex: 'type',
      key: 'type',
      render: (v: string) => <TypeBadge type={v} />,
    },
    { title: 'Interface', dataIndex: 'interface', key: 'interface', render: (v: string) => <span className="text-xs text-slate-500">{v || '-'}</span> },
    {
      title: 'Timeout',
      dataIndex: 'timeout',
      key: 'timeout',
      render: (v: string) => <span className="text-xs text-slate-500">{v || '-'}</span>,
    },
    {
      title: 'Compensation',
      dataIndex: 'compensation',
      key: 'compensation',
      render: (v: string) => v ? <Badge tone="warning" size="sm">{v}</Badge> : <span className="text-xs text-slate-400">-</span>,
    },
  ]

  const handleValidate = () => {
    validateMut.mutate(yamlText)
  }

  const handleSave = () => {
    confirmDialog({
      title: t('common.saveDependenciesYamlTitle'),
      content: t('common.saveDependenciesYamlContent'),
      onOk: () => saveMut.mutate(yamlText),
      okButtonProps: { danger: true },
    })
  }

  const handleExport = () => {
    const blob = new Blob([yamlText], { type: 'text/yaml' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = 'dependencies.yaml'
    a.click()
    URL.revokeObjectURL(url)
    toast.success(t('common.yamlExported'))
  }

  const detail = detailData as any

  return (
    <div className="space-y-4">
      {/* Sub tabs */}
      <div className="flex gap-1 p-1 bg-slate-100 rounded-xl w-fit">
        {[
          { key: 'services', label: t('sc.serviceRegistryTitle'), icon: Server },
          { key: 'topology', label: '拓扑图', icon: MapIcon },
          { key: 'dependencies', label: t('sc.dependencies'), icon: ArrowRight },
          { key: 'yaml', label: 'YAML', icon: FileText },
          { key: 'saga', label: 'Saga 编排', icon: GitBranch },
        ].map((tab) => (
          <button
            key={tab.key}
            onClick={() => setSubTab(tab.key as any)}
            className={`flex items-center gap-1.5 px-3 py-1.5 text-xs font-medium rounded-lg transition ${
              subTab === tab.key
                ? 'bg-white text-slate-800 shadow-sm'
                : 'text-slate-500 hover:text-slate-700'
            }`}
          >
            <tab.icon className="w-3.5 h-3.5" />
            {tab.label}
          </button>
        ))}
      </div>

      {/* Services Tab */}
      {subTab === 'services' && (
        <Card title={t('sc.serviceRegistryTitle')} extra={
          <Button size="sm" variant="ghost" onClick={() => refetchServices()}>
            <RefreshCw className="w-3.5 h-3.5 mr-1" />{t('common.refresh')}
          </Button>
        }>
          <div className="mb-4">
            <Input
              value={search}
              onChange={(e) => { setSearch(e.target.value); setPage(0) }}
              placeholder={t('common.searchService')}
              className="max-w-sm"
            />
          </div>
          <DataTable
            columns={serviceColumns}
            dataSource={filteredServices}
            rowKey="name"
            loading={servicesLoading}
            pagination={{
              current: page + 1,
              pageSize: size,
              total: filteredServices.length,
              onChange: (p) => setPage(p - 1),
            }}
          />
        </Card>
      )}

      {/* Topology Tab */}
      {subTab === 'topology' && (
        <Card title="服务拓扑图" extra={
          <Button size="sm" variant="ghost" onClick={() => refetchServices()}>
            <RefreshCw className="w-3.5 h-3.5 mr-1" />{t('common.refresh')}
          </Button>
        }>
          <ServiceTopologyGraph
            services={(servicesData?.data || []) as ServiceItem[]}
            deps={(depsData?.data || []) as DepItem[]}
            selectedService={selectedTopoService}
            onSelectService={setSelectedTopoService}
            onShowSubgraph={setSubgraphService}
          />
          <ServiceSubgraphModal
            serviceName={subgraphService}
            services={(servicesData?.data || []) as ServiceItem[]}
            deps={(depsData?.data || []) as DepItem[]}
            open={!!subgraphService}
            onClose={() => setSubgraphService(null)}
          />
        </Card>
      )}

      {/* Dependencies Tab */}
      {subTab === 'dependencies' && (
        <Card title={t('sc.dependencyEntries')}>
          <DataTable
            columns={depColumns}
            dataSource={depsData?.data || []}
            rowKey={(r: any) => `${r.caller || r.subscriber}-${r.callee || r.event}-${r.interface || r.event || ''}`}
            loading={depsLoading}
            pagination={{
              current: page + 1,
              pageSize: size,
              total: depsData?.total || 0,
              onChange: (p) => setPage(p - 1),
            }}
          />
        </Card>
      )}

      {/* YAML Tab */}
      {subTab === 'yaml' && (
        <Card title={`dependencies.yaml — ${yamlPath}`} extra={
          <div className="flex items-center gap-2">
            <Button size="sm" variant="ghost" onClick={handleExport}>
              <Download className="w-3.5 h-3.5 mr-1" />Export
            </Button>
            <Button size="sm" variant="ghost" onClick={handleValidate} disabled={validateMut.isPending}>
              <CheckCircle className="w-3.5 h-3.5 mr-1" />Validate
            </Button>
            {canEdit && (
              <Button size="sm" onClick={handleSave} disabled={saveMut.isPending || !yamlDirty}>
                <Save className="w-3.5 h-3.5 mr-1" />Save
              </Button>
            )}
            {!canEdit && (
              <span className="text-xs text-slate-400">Read-only</span>
            )}
          </div>
        }>
          {yamlError && (
            <div className="mb-3 p-3 bg-rose-50 border border-rose-200 rounded-lg text-rose-700 text-xs">
              <AlertCircle className="w-3.5 h-3.5 inline mr-1" />{yamlError}
            </div>
          )}
          <TextArea
            value={yamlText}
            onChange={(e) => { setYamlText(e.target.value); setYamlDirty(true); setYamlError(null) }}
            rows={30}
            className="font-mono text-xs"
          />
        </Card>
      )}

      {/* Saga Tab */}
      {subTab === 'saga' && (
        <SagaManagementPage />
      )}

      {/* Detail Modal */}
      <Modal open={!!detailService} title={detailService || ''} onClose={() => setDetailService(null)} footer={null}>
        {detailLoading ? (
          <div className="py-8 text-center text-slate-400 text-sm">Loading...</div>
        ) : detail ? (
          <div className="space-y-4">
            <div className="flex items-center gap-3">
              <HealthBadge status={detail.health?.status} />
              <span className="text-xs text-slate-500">{detail.health?.responseTimeMs || 0}ms</span>
            </div>

            <div className="grid grid-cols-2 gap-3">
              <div className="p-3 bg-slate-50 rounded-lg">
                <div className="text-xs text-slate-400">Incoming Dependencies</div>
                <div className="text-lg font-bold text-slate-800">{detail.incomingDependencies || 0}</div>
              </div>
              <div className="p-3 bg-slate-50 rounded-lg">
                <div className="text-xs text-slate-400">Outgoing Dependencies</div>
                <div className="text-lg font-bold text-slate-800">{detail.outgoingDependencies || 0}</div>
              </div>
            </div>

            {detail.interfaces?.length > 0 && (
              <div>
                <div className="text-xs font-medium text-slate-500 mb-1">Interfaces</div>
                <div className="flex flex-wrap gap-1">
                  {detail.interfaces.map((iface: string) => (
                    <Badge key={iface} tone="info" size="sm">{iface}</Badge>
                  ))}
                </div>
              </div>
            )}

            {detail.callTypes?.length > 0 && (
              <div>
                <div className="text-xs font-medium text-slate-500 mb-1">Call Types</div>
                <div className="flex flex-wrap gap-1">
                  {detail.callTypes.map((ct: string) => (
                    <TypeBadge key={ct} type={ct} />
                  ))}
                </div>
              </div>
            )}

            {detail.dependencies?.length > 0 && (
              <div>
                <div className="text-xs font-medium text-slate-500 mb-1">Incoming Relations</div>
                <div className="space-y-1 max-h-[200px] overflow-auto">
                  {detail.dependencies.map((dep: any, i: number) => (
                    <div key={i} className="flex items-center gap-2 text-xs p-2 bg-slate-50 rounded">
                      <span className="font-medium text-slate-700">{dep.caller || dep.subscriber}</span>
                      <ArrowRight className="w-3 h-3 text-slate-400" />
                      <span className="text-slate-500">{dep.interface || dep.event}</span>
                      <span className="ml-auto"><TypeBadge type={dep.type} /></span>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>
        ) : null}
      </Modal>
    </div>
  )
}
