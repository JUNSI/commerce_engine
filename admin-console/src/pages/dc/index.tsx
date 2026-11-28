import { useEffect, useState } from 'react'
import { useLocation } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import {
  Server, Database, MessageSquare, HardDrive,
  RefreshCw, ShoppingCart,
  Users, CreditCard, PackageCheck, Clock, AlertCircle,
  CheckCircle2, XCircle, Loader2
} from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import { dcApi, dashboardApi, orderApi, paymentApi } from '@/services/api'

/* ─── Infra Tab ─── */

const INFRA_ICONS: Record<string, React.ElementType> = {
  database: Database,
  rabbitmq: MessageSquare,
  redis: HardDrive,
  orderService: Server,
  paymentService: CreditCard,
  inventoryService: PackageCheck,
}

const INFRA_NAMES: Record<string, string> = {
  database: 'MySQL',
  rabbitmq: 'RabbitMQ',
  redis: 'Redis',
  orderService: 'Order Service',
  paymentService: 'Payment Service',
  inventoryService: 'Inventory Service',
}

function StatusBadge({ status }: { status: string }) {
  if (status === 'UP' || status.startsWith('UP')) {
    return <Badge tone="success"><CheckCircle2 className="w-3 h-3 mr-1" />UP</Badge>
  }
  if (status.startsWith('DOWN')) {
    return <Badge tone="danger"><XCircle className="w-3 h-3 mr-1" />DOWN</Badge>
  }
  return <Badge tone="warning"><AlertCircle className="w-3 h-3 mr-1" />UNKNOWN</Badge>
}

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

  const entries = data ? Object.entries(data) : []
  const upCount = entries.filter(([, v]) => v.status === 'UP' || v.status.startsWith('UP')).length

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
      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
        {entries.map(([key, value]) => {
          const Icon = INFRA_ICONS[key] || Server
          const name = INFRA_NAMES[key] || key
          const isUp = value.status === 'UP' || value.status.startsWith('UP')
          return (
            <Card key={key} className={isUp ? 'border-l-4 border-l-emerald-400' : 'border-l-4 border-l-rose-400'}>
              <div className="flex items-start justify-between">
                <div className="flex items-center gap-3">
                  <div className={`p-2 rounded-lg ${isUp ? 'bg-emerald-50 text-emerald-600' : 'bg-rose-50 text-rose-600'}`}>
                    <Icon className="w-5 h-5" />
                  </div>
                  <div>
                    <div className="text-sm font-semibold text-slate-800">{name}</div>
                    <div className="text-xs text-slate-400 mt-0.5">{value.detail}</div>
                  </div>
                </div>
                <StatusBadge status={value.status} />
              </div>
              <div className="mt-4 flex items-center gap-4">
                <div className="flex items-center gap-1 text-xs text-slate-500">
                  <Clock className="w-3 h-3" />
                  {value.responseTimeMs}ms
                </div>
              </div>
            </Card>
          )
        })}
      </div>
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
    { key: 'overview', label: t('dc.overviewTab') },
    { key: 'realtime', label: t('dc.realtimeTab') },
  ]

  const tabTitleMap: Record<string, { title: string; subtitle: string }> = {
    infra: { title: t('dc.infraTitle'), subtitle: t('dc.infraSubtitle') },
    overview: { title: t('dc.overviewTitle'), subtitle: t('dc.overviewSubtitle') },
    realtime: { title: t('dc.realtimeTitle'), subtitle: t('dc.realtimeSubtitle') },
  }
  const currentTitle = tabTitleMap[activeTab] || tabTitleMap.infra

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-slate-800">{currentTitle.title}</h1>
        <p className="text-sm text-slate-500 mt-1">{currentTitle.subtitle}</p>
      </div>
      <div className="flex gap-1 p-1 bg-slate-100 rounded-xl w-fit">
        {tabs.map((tab) => (
          <a
            key={tab.key}
            href={`/dc/${tab.key}`}
            className={`px-4 py-2 text-sm font-medium rounded-lg transition ${
              activeTab === tab.key
                ? 'bg-white text-slate-800 shadow-sm'
                : 'text-slate-500 hover:text-slate-700'
            }`}
          >
            {tab.label}
          </a>
        ))}
      </div>
      {activeTab === 'infra' && <InfraTab />}
      {activeTab === 'overview' && <OverviewTab />}
      {activeTab === 'realtime' && <RealtimeTab />}
    </div>
  )
}
