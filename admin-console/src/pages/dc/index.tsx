import { useEffect, useState } from 'react'
import { useLocation, Link } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import {
  Server, Database,
  RefreshCw, ShoppingCart, ChevronDown, ChevronUp,
  Users, CreditCard, PackageCheck, Clock, AlertCircle,
  CheckCircle2, XCircle, Loader2, Layers, Box, Truck
} from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import { dcApi, dashboardApi, orderApi, paymentApi } from '@/services/api'

/* ─── Constants & Helpers ─── */

const INFRA_KEYWORDS = ['mysql', 'redis', 'rabbitmq', 'elasticsearch', 'mongodb', 'minio', 'vault', 'keycloak', 'prometheus', 'grafana', 'es']

const CATEGORY_LABELS: Record<string, string> = {
  infra: '基础设施',
  core: '核心业务',
  adapter: '接入',
  bff: 'BFF',
}

const CATEGORY_ICONS: Record<string, React.ElementType> = {
  infra: Database,
  core: Server,
  adapter: Truck,
  bff: Layers,
}

function categorizeService(name: string): 'infra' | 'core' | 'adapter' | 'bff' {
  const n = name.toLowerCase()
  if (INFRA_KEYWORDS.some(k => n.includes(k))) return 'infra'
  if (n.startsWith('bff-') || n === 'admin-bff-service' || n === 'auth-forwarder-service') return 'bff'
  if (n.includes('-adapter') || n.startsWith('oms-') || n.startsWith('pay-') || n.startsWith('logi-') || n.startsWith('fapiao-') || n.startsWith('addr-') || n.startsWith('map-') || n.startsWith('sap-') || n.startsWith('rwf-') || n.startsWith('swse-') || n.startsWith('tmall-') || n.startsWith('crm-')) return 'adapter'
  return 'core'
}

function getStatusType(status: string, detail: string): 'up' | 'down' | 'undeployed' | 'unknown' {
  if (status === 'UP' || status.startsWith('UP')) return 'up'
  if (status.startsWith('DOWN')) {
    if (detail.includes('Failed to resolve')) return 'undeployed'
    return 'down'
  }
  return 'unknown'
}

function parseHealthJson(detail: string): Record<string, any> | null {
  try {
    return JSON.parse(detail)
  } catch {
    return null
  }
}

function extractHealthSummary(health: Record<string, any> | null): string[] {
  if (!health) return []
  const components = health.components || {}
  const summary: string[] = []
  const keyMap: Record<string, string> = {
    db: 'DB',
    redis: 'Redis',
    rabbit: 'RabbitMQ',
    mongo: 'MongoDB',
    diskSpace: 'Disk',
    ping: 'Ping',
    grpcChannel: 'gRPC',
    elasticsearch: 'ES',
  }
  for (const [key, label] of Object.entries(keyMap)) {
    if (components[key]) {
      summary.push(`${label}: ${components[key].status}`)
    }
  }
  return summary
}

function formatServiceName(key: string): string {
  return key
    .replace(/-service$/, '')
    .replace(/-adapter$/, '')
    .split('-')
    .map(w => w.charAt(0).toUpperCase() + w.slice(1))
    .join(' ')
}

/* ─── Status Badge ─── */

function StatusBadge({ type }: { type: 'up' | 'down' | 'undeployed' | 'unknown' }) {
  if (type === 'up') {
    return <Badge tone="success"><CheckCircle2 className="w-3 h-3 mr-1" />UP</Badge>
  }
  if (type === 'undeployed') {
    return <Badge tone="info"><Box className="w-3 h-3 mr-1" />未部署</Badge>
  }
  if (type === 'down') {
    return <Badge tone="danger"><XCircle className="w-3 h-3 mr-1" />DOWN</Badge>
  }
  return <Badge tone="warning"><AlertCircle className="w-3 h-3 mr-1" />UNKNOWN</Badge>
}

/* ─── Health Card ─── */

function HealthCard({ name, status, detail, responseTimeMs }: {
  name: string
  status: string
  detail: string
  responseTimeMs: number
}) {
  const [expanded, setExpanded] = useState(false)
  const statusType = getStatusType(status, detail)
  const isUp = statusType === 'up'
  const health = isUp ? parseHealthJson(detail) : null
  const summary = extractHealthSummary(health)
  const displayName = formatServiceName(name)

  const borderColor = isUp ? 'border-l-emerald-400' : statusType === 'undeployed' ? 'border-l-slate-300' : 'border-l-rose-400'
  const iconBg = isUp ? 'bg-emerald-50 text-emerald-600' : statusType === 'undeployed' ? 'bg-slate-50 text-slate-400' : 'bg-rose-50 text-rose-600'

  const detailText = isUp
    ? (summary.length > 0 ? summary.join(' | ') : detail)
    : detail

  const isJsonDetail = isUp && health !== null
  const needsTruncate = detailText.length > 80

  return (
    <Card className={`border-l-4 ${borderColor}`}>
      <div className="flex items-start justify-between">
        <div className="flex items-center gap-2 min-w-0">
          <div className={`p-1.5 rounded-lg shrink-0 ${iconBg}`}>
            <Server className="w-4 h-4" />
          </div>
          <div className="min-w-0">
            <div className="text-sm font-semibold text-slate-800 truncate" title={name}>{displayName}</div>
          </div>
        </div>
        <div className="shrink-0 ml-2">
          <StatusBadge type={statusType} />
        </div>
      </div>

      <div className="mt-2">
        {isJsonDetail ? (
          <div className="space-y-1">
            {summary.slice(0, expanded ? undefined : 3).map((s, i) => (
              <div key={i} className="flex items-center gap-1.5 text-xs">
                <span className={`w-1.5 h-1.5 rounded-full ${s.includes('UP') ? 'bg-emerald-400' : 'bg-rose-400'}`} />
                <span className="text-slate-600">{s}</span>
              </div>
            ))}
            {summary.length > 3 && !expanded && (
              <span className="text-[10px] text-slate-400">+{summary.length - 3} more</span>
            )}
          </div>
        ) : (
          <p className={`text-xs text-slate-500 ${expanded ? '' : 'line-clamp-2'}`}>
            {detailText}
          </p>
        )}
      </div>

      <div className="mt-3 flex items-center justify-between">
        <span className="flex items-center gap-1 text-[10px] text-slate-400">
          <Clock className="w-3 h-3" />
          {responseTimeMs}ms
        </span>
        {(needsTruncate || (isJsonDetail && summary.length > 3)) && (
          <button
            onClick={() => setExpanded(!expanded)}
            className="flex items-center gap-0.5 text-[10px] text-primary-600 hover:text-primary-700"
          >
            {expanded ? <><ChevronUp className="w-3 h-3" />收起</> : <><ChevronDown className="w-3 h-3" />展开</>}
          </button>
        )}
      </div>
    </Card>
  )
}

/* ─── Service Grid by Category ─── */

function ServiceGrid({ entries }: { entries: [string, { status: string; detail: string; responseTimeMs: number }][] }) {
  const [filter, setFilter] = useState<'all' | 'infra' | 'core' | 'adapter' | 'bff'>('all')

  const byCategory: Record<string, typeof entries> = { infra: [], core: [], adapter: [], bff: [] }
  for (const [name, data] of entries) {
    const cat = categorizeService(name)
    byCategory[cat].push([name, data])
  }

  const categories = (['infra', 'core', 'adapter', 'bff'] as const).filter(c => byCategory[c].length > 0)

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap gap-2">
        <button
          onClick={() => setFilter('all')}
          className={`px-3 py-1 text-xs font-medium rounded-full transition ${filter === 'all' ? 'bg-primary-500 text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'}`}
        >
          全部 ({entries.length})
        </button>
        {categories.map(cat => (
          <button
            key={cat}
            onClick={() => setFilter(cat)}
            className={`px-3 py-1 text-xs font-medium rounded-full transition ${filter === cat ? 'bg-primary-500 text-white' : 'bg-slate-100 text-slate-600 hover:bg-slate-200'}`}
          >
            {CATEGORY_LABELS[cat]} ({byCategory[cat].length})
          </button>
        ))}
      </div>

      {(filter === 'all' ? categories : [filter]).map(cat => {
        const items = byCategory[cat]
        if (items.length === 0) return null
        const Icon = CATEGORY_ICONS[cat] || Server
        const upCount = items.filter(([, v]) => getStatusType(v.status, v.detail) === 'up').length
        return (
          <div key={cat}>
            <div className="flex items-center gap-2 mb-3">
              <Icon className="w-4 h-4 text-slate-500" />
              <h3 className="text-sm font-semibold text-slate-700">{CATEGORY_LABELS[cat]}</h3>
              <span className="text-xs text-slate-400">
                {upCount}/{items.length} 正常
              </span>
            </div>
            <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-4">
              {items.map(([key, value]) => (
                <HealthCard key={key} name={key} {...value} />
              ))}
            </div>
          </div>
        )
      })}
    </div>
  )
}

/* ─── Infra Tab ─── */

function InfraTab() {
  const { t } = useTranslation()
  const [data, setData] = useState<Record<string, { status: string; detail: string; responseTimeMs: number }> | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [lastUpdate, setLastUpdate] = useState<Date | null>(null)

  const fetch = async () => {
    setLoading(true)
    setError('')
    try {
      const res = await dcApi.infrastructure()
      setData(res)
      setLastUpdate(new Date())
    } catch (e: any) {
      setError(e.message || 'Failed to fetch infrastructure health')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    fetch()
    const id = setInterval(fetch, 30000)
    return () => clearInterval(id)
  }, [])

  if (loading && !data) {
    return (
      <Card title={t('dc.infraHealthTitle')}>
        <div className="flex items-center justify-center py-12">
          <Loader2 className="w-6 h-6 animate-spin text-primary-500" />
          <span className="ml-2 text-sm text-slate-500">{t('common.loading')}</span>
        </div>
      </Card>
    )
  }

  if (error && !data) {
    return (
      <Card title={t('dc.infraHealthTitle')}>
        <div className="flex flex-col items-center justify-center py-12 text-rose-500">
          <AlertCircle className="w-8 h-8 mb-2" />
          <p className="text-sm">{error}</p>
          <button onClick={fetch} className="mt-4 px-4 py-2 bg-primary-500 text-white text-sm rounded-lg hover:bg-primary-600 transition">
            {t('common.retry')}
          </button>
        </div>
      </Card>
    )
  }

  const entries = data ? Object.entries(data).filter(([k]) => categorizeService(k) === 'infra') : []
  const upCount = entries.filter(([, v]) => getStatusType(v.status, v.detail) === 'up').length

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-3">
          <span className="text-sm text-slate-500">
            {t('dc.healthSummary', { up: upCount, total: entries.length })}
          </span>
          {lastUpdate && (
            <span className="text-xs text-slate-400 flex items-center gap-1">
              <Clock className="w-3 h-3" />
              {lastUpdate.toLocaleTimeString()}
            </span>
          )}
        </div>
        <button
          onClick={fetch}
          disabled={loading}
          className="flex items-center gap-1 px-3 py-1.5 text-xs font-medium text-primary-600 bg-primary-50 rounded-lg hover:bg-primary-100 transition disabled:opacity-50"
        >
          <RefreshCw className={`w-3 h-3 ${loading ? 'animate-spin' : ''}`} />
          {t('common.refresh')}
        </button>
      </div>
      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-4">
        {entries.map(([key, value]) => (
          <HealthCard key={key} name={key} {...value} />
        ))}
      </div>
    </div>
  )
}

/* ─── Services Tab ─── */

function ServicesTab() {
  const { t } = useTranslation()
  const [data, setData] = useState<Record<string, { status: string; detail: string; responseTimeMs: number }> | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [lastUpdate, setLastUpdate] = useState<Date | null>(null)

  const fetch = async () => {
    setLoading(true)
    setError('')
    try {
      const res = await dcApi.infrastructure()
      setData(res)
      setLastUpdate(new Date())
    } catch (e: any) {
      setError(e.message || 'Failed to fetch services health')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    fetch()
    const id = setInterval(fetch, 30000)
    return () => clearInterval(id)
  }, [])

  if (loading && !data) {
    return (
      <Card title={t('dc.servicesHealthTitle') || '业务服务健康'}>
        <div className="flex items-center justify-center py-12">
          <Loader2 className="w-6 h-6 animate-spin text-primary-500" />
          <span className="ml-2 text-sm text-slate-500">{t('common.loading')}</span>
        </div>
      </Card>
    )
  }

  if (error && !data) {
    return (
      <Card title={t('dc.servicesHealthTitle') || '业务服务健康'}>
        <div className="flex flex-col items-center justify-center py-12 text-rose-500">
          <AlertCircle className="w-8 h-8 mb-2" />
          <p className="text-sm">{error}</p>
          <button onClick={fetch} className="mt-4 px-4 py-2 bg-primary-500 text-white text-sm rounded-lg hover:bg-primary-600 transition">
            {t('common.retry')}
          </button>
        </div>
      </Card>
    )
  }

  const entries = data ? Object.entries(data).filter(([k]) => categorizeService(k) !== 'infra') : []
  const upCount = entries.filter(([, v]) => getStatusType(v.status, v.detail) === 'up').length

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-3">
          <span className="text-sm text-slate-500">
            {upCount}/{entries.length} 服务正常
          </span>
          {lastUpdate && (
            <span className="text-xs text-slate-400 flex items-center gap-1">
              <Clock className="w-3 h-3" />
              {lastUpdate.toLocaleTimeString()}
            </span>
          )}
        </div>
        <button
          onClick={fetch}
          disabled={loading}
          className="flex items-center gap-1 px-3 py-1.5 text-xs font-medium text-primary-600 bg-primary-50 rounded-lg hover:bg-primary-100 transition disabled:opacity-50"
        >
          <RefreshCw className={`w-3 h-3 ${loading ? 'animate-spin' : ''}`} />
          {t('common.refresh')}
        </button>
      </div>
      <ServiceGrid entries={entries} />
    </div>
  )
}

/* ─── Overview Tab ─── */

function OverviewTab() {
  const { t } = useTranslation()
  const [kpi, setKpi] = useState<any>(null)
  const [orders, setOrders] = useState<any[]>([])
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    const fetch = async () => {
      try {
        const [kpiData, orderData] = await Promise.all([
          dashboardApi.kpi(),
          orderApi.list({ page: 0, size: 100 }),
        ])
        setKpi(kpiData)
        setOrders(orderData.data || [])
      } catch (e) {
        console.error(e)
      } finally {
        setLoading(false)
      }
    }
    fetch()
  }, [])

  const stats = kpi ? [
    { labelKey: 'dc.totalOrders', value: String(kpi.totalOrders || 0), icon: ShoppingCart, tone: 'success' as const },
    { labelKey: 'dc.pendingPayment', value: String(kpi.pendingPaymentOrders || 0), icon: CreditCard, tone: 'warning' as const },
    { labelKey: 'dc.openTickets', value: String(kpi.openCareTickets || 0), icon: Users, tone: 'warning' as const },
    { labelKey: 'dc.pendingApprovals', value: String(kpi.pendingApprovals || 0), icon: PackageCheck, tone: 'success' as const },
  ] : []

  const last7Days = Array.from({ length: 7 }, (_, i) => {
    const d = new Date()
    d.setDate(d.getDate() - (6 - i))
    return d.toISOString().slice(5, 10)
  })

  const trend = last7Days.map((date) => {
    const count = orders.filter((o) => o.createdAt && o.createdAt.includes(date)).length
    return { date, orders: count }
  })
  const maxOrders = Math.max(...trend.map((t) => t.orders), 1)

  if (loading) {
    return (
      <div className="space-y-6">
        <div className="grid grid-cols-4 gap-4">
          {Array.from({ length: 4 }).map((_, i) => (
            <Card key={i}><div className="h-16 bg-slate-100 animate-pulse rounded" /></Card>
          ))}
        </div>
        <Card><div className="h-48 bg-slate-100 animate-pulse rounded" /></Card>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
        {stats.map((s) => (
          <Card key={s.labelKey}>
            <div className="flex items-start justify-between">
              <div>
                <div className="text-2xl font-bold text-slate-800">{s.value}</div>
                <div className="text-xs text-slate-500 mt-1">{t(s.labelKey)}</div>
              </div>
              <div className={`p-2 rounded-lg ${s.tone === 'success' ? 'bg-emerald-50 text-emerald-600' : 'bg-amber-50 text-amber-600'}`}>
                <s.icon className="w-5 h-5" />
              </div>
            </div>
          </Card>
        ))}
      </div>
      <Card title={t('dc.sevenDayTrendTitle')}>
        <div className="space-y-4">
          {trend.map((item) => (
            <div key={item.date} className="flex items-center gap-4">
              <span className="w-12 text-xs text-slate-500">{item.date}</span>
              <div className="flex-1">
                <div className="flex items-center gap-2 mb-1">
                  <span className="text-xs text-slate-600">{t('dc.ordersLabel')}: {item.orders}</span>
                </div>
                <div className="w-full bg-slate-100 rounded-full h-2">
                  <div className="h-full bg-primary-500 rounded-full transition-all" style={{ width: `${(item.orders / maxOrders) * 100}%` }} />
                </div>
              </div>
            </div>
          ))}
        </div>
      </Card>
    </div>
  )
}

/* ─── Realtime Tab ─── */

function RealtimeTab() {
  const { t } = useTranslation()
  const [orders, setOrders] = useState<any[]>([])
  const [payments, setPayments] = useState<any[]>([])
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    const fetch = async () => {
      try {
        const [o, p] = await Promise.all([
          orderApi.list({ page: 0, size: 20 }),
          paymentApi.list({ page: 0, size: 20 }),
        ])
        setOrders(o.data || [])
        setPayments(p.data || [])
      } catch (e) {
        console.error(e)
      } finally {
        setLoading(false)
      }
    }
    fetch()
  }, [])

  const events = [
    ...orders.map((o) => ({
      time: o.createdAt ? new Date(o.createdAt).toLocaleTimeString() : '--:--:--',
      type: 'ORDER',
      content: `Order ${o.orderNo} ${o.status}`,
      severity: o.status === 'CANCELLED' ? 'WARN' : 'INFO',
    })),
    ...payments.map((p) => ({
      time: p.createdAt ? new Date(p.createdAt).toLocaleTimeString() : '--:--:--',
      type: 'PAYMENT',
      content: `Payment ${p.paymentNo} ${p.status}`,
      severity: p.status === 'FAILED' ? 'WARN' : 'INFO',
    })),
  ].sort((a, b) => b.time.localeCompare(a.time)).slice(0, 20)

  const channelStats: Record<string, number> = {}
  orders.forEach((o) => {
    const ch = o.channel || 'Web'
    channelStats[ch] = (channelStats[ch] || 0) + 1
  })
  const totalChannelOrders = Object.values(channelStats).reduce((a, b) => a + b, 0) || 1
  const channels = Object.entries(channelStats).map(([channel, count]) => ({
    channel,
    orders: count,
    pct: Math.round((count / totalChannelOrders) * 100),
  })).sort((a, b) => b.orders - a.orders)

  if (loading) {
    return (
      <div className="space-y-6">
        <div className="grid grid-cols-4 gap-4">
          {Array.from({ length: 4 }).map((_, i) => (
            <Card key={i}><div className="h-12 bg-slate-100 animate-pulse rounded" /></Card>
          ))}
        </div>
        <div className="grid grid-cols-2 gap-6">
          <Card><div className="h-48 bg-slate-100 animate-pulse rounded" /></Card>
          <Card><div className="h-48 bg-slate-100 animate-pulse rounded" /></Card>
        </div>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
        <Card>
          <div className="text-3xl font-bold text-primary-600">{orders.length}</div>
          <div className="text-xs text-slate-500 mt-1">{t('dc.todayOrders')}</div>
        </Card>
        <Card>
          <div className="text-3xl font-bold text-emerald-600">
            ¥{(payments.filter((p) => p.status === 'SUCCESS').reduce((sum, p) => sum + (p.amount || 0), 0) / 10000).toFixed(1)}w
          </div>
          <div className="text-xs text-slate-500 mt-1">{t('dc.todayGMV')}</div>
        </Card>
        <Card>
          <div className="text-3xl font-bold text-amber-600">
            {orders.length > 0 ? Math.round((orders.filter((o) => o.status === 'CONFIRMED' || o.status === 'PAID').length / orders.length) * 100) : 0}%
          </div>
          <div className="text-xs text-slate-500 mt-1">{t('dc.fulfillmentRate')}</div>
        </Card>
        <Card>
          <div className="text-3xl font-bold text-rose-600">
            {orders.filter((o) => o.status === 'CANCELLED').length}
          </div>
          <div className="text-xs text-slate-500 mt-1">{t('dc.anomalyAlerts')}</div>
        </Card>
      </div>
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <Card title={t('dc.channelDistribution')}>
          {channels.length === 0 ? (
            <div className="text-sm text-slate-400 py-8 text-center">{t('common.noData')}</div>
          ) : (
            <div className="space-y-4">
              {channels.map((c) => (
                <div key={c.channel} className="flex items-center gap-4">
                  <span className="w-16 text-sm text-slate-600">{c.channel}</span>
                  <div className="flex-1 h-3 bg-slate-100 rounded-full overflow-hidden">
                    <div className="h-full bg-primary-500 rounded-full transition-all" style={{ width: `${c.pct}%` }} />
                  </div>
                  <span className="w-10 text-xs text-slate-500">{c.pct}%</span>
                  <span className="w-20 text-xs text-slate-600 text-right">{c.orders} {t('dc.ordersLabel')}</span>
                </div>
              ))}
            </div>
          )}
        </Card>
        <Card title={t('dc.realtimeEvents')}>
          {events.length === 0 ? (
            <div className="text-sm text-slate-400 py-8 text-center">{t('common.noData')}</div>
          ) : (
            <div className="space-y-2 max-h-[320px] overflow-auto">
              {events.map((e, i) => (
                <div key={i} className="flex items-start gap-3 p-2.5 rounded-lg bg-slate-50 hover:bg-slate-100 transition">
                  <span className="text-[10px] text-slate-400 font-mono w-14 shrink-0">{e.time}</span>
                  <Badge tone={e.severity === 'WARN' ? 'warning' : 'info'}>{e.type}</Badge>
                  <span className="text-xs text-slate-600 truncate">{e.content}</span>
                </div>
              ))}
            </div>
          )}
        </Card>
      </div>
    </div>
  )
}

/* ─── Page ─── */

export default function DCPage() {
  const { t } = useTranslation()
  const location = useLocation()
  const activeTab = location.pathname.split('/').pop() || 'infra'

  const tabs = [
    { key: 'infra', label: t('dc.infraTab') },
    { key: 'services', label: '业务服务' },
    { key: 'overview', label: t('dc.overviewTab') },
    { key: 'realtime', label: t('dc.realtimeTab') },
  ]

  return (
    <div className="space-y-6">
      <div className="flex gap-1 p-1 bg-slate-100 rounded-xl w-fit">
        {tabs.map((tab) => (
          <Link
            key={tab.key}
            to={`/dc/${tab.key}`}
            className={`px-4 py-2 text-sm font-medium rounded-lg transition ${
              activeTab === tab.key
                ? 'bg-white text-slate-800 shadow-sm'
                : 'text-slate-500 hover:text-slate-700'
            }`}
          >
            {tab.label}
          </Link>
        ))}
      </div>
      {activeTab === 'infra' && <InfraTab />}
      {activeTab === 'services' && <ServicesTab />}
      {activeTab === 'overview' && <OverviewTab />}
      {activeTab === 'realtime' && <RealtimeTab />}
    </div>
  )
}
