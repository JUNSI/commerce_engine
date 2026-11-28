import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { UserCheck, UserX, CheckCircle, ShoppingBag, HeadphonesIcon, ClipboardCheck, Receipt, AlertTriangle, Settings2, RotateCcw, ChevronDown, ChevronRight, ArrowRightCircle } from 'lucide-react'
import { workApi, dashboardApi, initApi } from '@/services/api'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'

type TabKey = 'pending' | 'claimed' | 'completed'

const priorityTone: Record<string, string> = {
  P0: 'bg-red-50 text-red-700 border-red-200',
  P1: 'bg-orange-50 text-orange-700 border-orange-200',
  P2: 'bg-amber-50 text-amber-700 border-amber-200',
  P3: 'bg-slate-50 text-slate-600 border-slate-200',
}

const priorityLabel = (t: any): Record<string, string> => ({
  P0: `P0 ${t('dc.slaOverdue')}`,
  P1: 'P1 <2h',
  P2: 'P2 <24h',
  P3: 'P3 ≥24h',
})

function formatSla(slaDeadline: string | null, t?: any): string {
  if (!slaDeadline) return '-'
  const deadline = new Date(slaDeadline)
  const now = new Date()
  const diffMin = Math.round((deadline.getTime() - now.getTime()) / 60000)
  if (diffMin < 0) return `${t ? t('dc.slaOverdue') : 'Overdue'} ${Math.abs(diffMin)}min`
  if (diffMin < 60) return `${diffMin}min`
  const diffHour = Math.round(diffMin / 60)
  if (diffHour < 24) return `${diffHour}h`
  return `${Math.round(diffHour / 24)}d`
}

const DASHBOARD_PREFS_KEY = 'dashboard_prefs'

interface KpiPref {
  key: string
  label: string
  visible: boolean
}

const DEFAULT_KPI_PREFS: KpiPref[] = [
  { key: 'totalOrders', label: 'Total Orders', visible: true },
  { key: 'pendingPaymentOrders', label: 'Pending Payment', visible: true },
  { key: 'openCareTickets', label: 'Open Tickets', visible: true },
  { key: 'pendingApprovals', label: 'Pending Approvals', visible: true },
  { key: 'opsReviewApprovals', label: 'Ops Review', visible: true },
  { key: 'finReviewApprovals', label: 'Fin Review', visible: true },
  { key: 'discrepancyRecords', label: 'Discrepancies', visible: true },
  { key: 'highRiskOrders', label: 'High Risk', visible: true },
]

function loadKpiPrefs(): KpiPref[] {
  try {
    const raw = localStorage.getItem(DASHBOARD_PREFS_KEY)
    if (raw) {
      const parsed = JSON.parse(raw) as KpiPref[]
      // Merge with defaults to handle new keys
      const map = new Map(parsed.map(p => [p.key, p]))
      return DEFAULT_KPI_PREFS.map(d => ({ ...d, visible: map.get(d.key)?.visible ?? d.visible }))
    }
  } catch { /* ignore */ }
  return DEFAULT_KPI_PREFS
}

function saveKpiPrefs(prefs: KpiPref[]) {
  localStorage.setItem(DASHBOARD_PREFS_KEY, JSON.stringify(prefs))
}

export default function Dashboard() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [activeTab, setActiveTab] = useState<TabKey>('pending')
  const [showConfig, setShowConfig] = useState(false)
  const [kpiPrefs, setKpiPrefs] = useState<KpiPref[]>(loadKpiPrefs)
  const currentUserId = localStorage.getItem('user_id') || ''

  useEffect(() => {
    saveKpiPrefs(kpiPrefs)
  }, [kpiPrefs])

  const { data: kpiData } = useQuery({ queryKey: ['dashboardKpi'], queryFn: dashboardApi.kpi })
  const { data: initStatus } = useQuery({ queryKey: ['initStatus'], queryFn: initApi.status })
  const [initExpanded, setInitExpanded] = useState(true)

  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({
    queryKey: ['works', activeTab, page, size],
    queryFn: () => workApi.list({ page, size }),
  })

  useEffect(() => {
    setPage(0)
  }, [activeTab])

  const claimMut = useMutation({
    mutationFn: workApi.claim,
    onSuccess: () => qc.invalidateQueries({ queryKey: ['works'] }),
  })
  const releaseMut = useMutation({
    mutationFn: workApi.release,
    onSuccess: () => qc.invalidateQueries({ queryKey: ['works'] }),
  })

  const allWorks = data?.data || []
  const filteredWorks = allWorks.filter((w: any) => {
    if (activeTab === 'pending') return w.status === 'pending'
    if (activeTab === 'claimed') return w.status === 'claimed'
    if (activeTab === 'completed') return w.status === 'completed'
    return true
  })
  const paginatedWorks = filteredWorks.slice(page * size, (page + 1) * size)

  const tabs: { key: TabKey; label: string; count: number }[] = [
    { key: 'pending', label: t('workQueue.pending'), count: allWorks.filter((w: any) => w.status === 'pending').length },
    { key: 'claimed', label: t('workQueue.claimed'), count: allWorks.filter((w: any) => w.status === 'claimed').length },
    { key: 'completed', label: t('workQueue.completed'), count: allWorks.filter((w: any) => w.status === 'completed').length },
  ]

  const columns = [
    {
      title: t('workQueue.priority'),
      dataIndex: 'priority',
      key: 'priority',
      render: (p: string) => (
        <span className={`inline-flex items-center px-2 py-0.5 rounded text-xs font-semibold border ${priorityTone[p] || priorityTone.P3}`}>
          {priorityLabel(t)[p] || p}
        </span>
      ),
    },
    { title: t('workQueue.resourceType'), dataIndex: 'resourceType', key: 'resourceType', render: (v: string) => <Badge tone="info">{v}</Badge> },
    { title: t('workQueue.title'), dataIndex: 'title', key: 'title' },
    { title: t('workQueue.sla'), dataIndex: 'slaDeadline', key: 'sla', render: (_: any, row: any) => formatSla(row.slaDeadline, t) },
    { title: t('workQueue.assignee'), dataIndex: 'assignee', key: 'assignee', render: (v: string) => v || '-' },
    {
      title: t('sc.actions'),
      key: 'actions',
      render: (_: any, row: any) => (
        <div className="flex items-center gap-2">
          {row.status === 'pending' && (
            <Button size="sm" variant="secondary" onClick={() => claimMut.mutate(row.id)} disabled={claimMut.isPending}>
              <UserCheck className="w-3.5 h-3.5 mr-1" />{t('workQueue.claim')}
            </Button>
          )}
          {row.status === 'claimed' && row.lockHolder === currentUserId && (
            <Button size="sm" variant="ghost" className="text-slate-600 hover:text-slate-700 hover:bg-slate-50" onClick={() => releaseMut.mutate(row.id)} disabled={releaseMut.isPending}>
              <UserX className="w-3.5 h-3.5 mr-1" />{t('workQueue.release')}
            </Button>
          )}
        </div>
      ),
    },
  ]

  const emptyState = (
    <div className="flex flex-col items-center justify-center py-16 text-slate-400 dark:text-slate-500">
      <CheckCircle className="w-10 h-10 mb-3 text-emerald-400" />
      <p className="text-sm font-medium">{t('workQueue.allDone')}</p>
      <p className="text-xs mt-1">{t('workQueue.noPendingWork')}</p>
    </div>
  )

  const kpiMeta: Record<string, { icon: any; tone: string }> = {
    totalOrders: { icon: ShoppingBag, tone: 'text-blue-600 bg-blue-50' },
    pendingPaymentOrders: { icon: ShoppingBag, tone: 'text-amber-600 bg-amber-50' },
    openCareTickets: { icon: HeadphonesIcon, tone: 'text-rose-600 bg-rose-50' },
    pendingApprovals: { icon: ClipboardCheck, tone: 'text-violet-600 bg-violet-50' },
    opsReviewApprovals: { icon: ClipboardCheck, tone: 'text-orange-600 bg-orange-50' },
    finReviewApprovals: { icon: ClipboardCheck, tone: 'text-emerald-600 bg-emerald-50' },
    discrepancyRecords: { icon: Receipt, tone: 'text-red-600 bg-red-50' },
    highRiskOrders: { icon: AlertTriangle, tone: 'text-red-600 bg-red-50' },
  }

  const visibleKpiCards = kpiPrefs
    .filter(p => p.visible && kpiData?.[p.key] !== undefined)
    .map(p => ({ ...p, ...kpiMeta[p.key] }))

  return (
    <div className="space-y-6">
      <div className="flex items-start justify-between">
        <div>
          <h1 className="text-2xl font-bold text-slate-800 dark:text-slate-100">{t('workQueue.title')}</h1>
          <p className="text-sm text-slate-500 dark:text-slate-400 mt-1">{t('workQueue.subtitle')}</p>
        </div>
        <button
          onClick={() => setShowConfig(true)}
          className="flex items-center gap-1.5 px-3 py-1.5 bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 rounded-lg text-xs font-medium text-slate-600 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-700 transition-colors"
          title={t('dashboard.customizeDashboard')}
        >
          <Settings2 className="w-3.5 h-3.5" />
          {t('dashboard.customize')}
        </button>
      </div>

      {visibleKpiCards.length > 0 && (
        <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
          {visibleKpiCards.map(card => {
            const Icon = card.icon
            return (
              <div key={card.key} className="bg-white dark:bg-slate-800 rounded-xl border border-slate-200 dark:border-slate-700 p-4">
                <div className="flex items-center gap-3">
                  <div className={`w-10 h-10 rounded-lg flex items-center justify-center ${card.tone.split(' ')[1]}`}>
                    <Icon className={`w-5 h-5 ${card.tone.split(' ')[0]}`} />
                  </div>
                  <div>
                    <p className="text-2xl font-bold text-slate-800 dark:text-slate-100">{kpiData[card.key]}</p>
                    <p className="text-xs text-slate-500 dark:text-slate-400">{card.label}</p>
                  </div>
                </div>
              </div>
            )
          })}
        </div>
      )}

      {/* Initialization Checklist */}
      {initStatus && initStatus.total > 0 && initStatus.completed < initStatus.total && (
        <Card className="border-l-4 border-l-amber-400">
          <button
            onClick={() => setInitExpanded(!initExpanded)}
            className="w-full flex items-center justify-between"
          >
            <div className="flex items-center gap-3">
              <div className="w-8 h-8 rounded-lg bg-amber-50 text-amber-600 flex items-center justify-center">
                <AlertTriangle className="w-4 h-4" />
              </div>
              <div className="text-left">
                <h3 className="text-sm font-semibold text-slate-800">Platform Initialization Checklist</h3>
                <p className="text-xs text-slate-500">{initStatus.completed} of {initStatus.total} required configurations completed</p>
              </div>
            </div>
            <div className="flex items-center gap-3">
              <div className="w-32 h-2 bg-slate-100 rounded-full overflow-hidden">
                <div className="h-full bg-amber-500 rounded-full transition-all" style={{ width: `${(initStatus.completed / initStatus.total) * 100}%` }} />
              </div>
              {initExpanded ? <ChevronDown className="w-4 h-4 text-slate-400" /> : <ChevronRight className="w-4 h-4 text-slate-400" />}
            </div>
          </button>
          {initExpanded && (
            <div className="mt-4 space-y-2">
              {initStatus.items.map((item: any) => (
                <div key={item.key} className={`flex items-center justify-between p-3 rounded-lg ${item.completed ? 'bg-emerald-50' : 'bg-slate-50'}`}>
                  <div className="flex items-center gap-3">
                    <div className={`w-6 h-6 rounded-full flex items-center justify-center ${item.completed ? 'bg-emerald-500 text-white' : 'bg-slate-200 text-slate-400'}`}>
                      {item.completed ? <CheckCircle className="w-3.5 h-3.5" /> : <span className="text-xs">{initStatus.items.indexOf(item) + 1}</span>}
                    </div>
                    <div>
                      <p className={`text-sm font-medium ${item.completed ? 'text-emerald-700 line-through' : 'text-slate-700'}`}>{item.name}</p>
                      <p className="text-xs text-slate-400">{item.location}</p>
                    </div>
                  </div>
                  {!item.completed && (
                    <a href={item.path} className="flex items-center gap-1 text-xs text-primary-600 hover:text-primary-700 font-medium">
                      Configure <ArrowRightCircle className="w-3 h-3" />
                    </a>
                  )}
                </div>
              ))}
            </div>
          )}
        </Card>
      )}

      {showConfig && (
        <Modal
          open={true}
          title={t('dashboard.dashboardSettings')}
          onClose={() => setShowConfig(false)}
          footer={
            <div className="flex justify-end gap-2">
              <Button size="sm" variant="secondary" onClick={() => setShowConfig(false)}>{t('dashboard.close')}</Button>
              <Button size="sm" variant="ghost" onClick={() => setKpiPrefs(DEFAULT_KPI_PREFS)}>
                <RotateCcw className="w-3.5 h-3.5 mr-1" />{t('dashboard.reset')}
              </Button>
            </div>
          }
        >
          <div className="space-y-3">
            <p className="text-sm text-slate-500 dark:text-slate-400">Select KPI cards to display on your dashboard.</p>
            {kpiPrefs.map((pref, idx) => (
              <label key={pref.key} className="flex items-center gap-3 p-2 rounded-lg hover:bg-slate-50 dark:hover:bg-slate-700 cursor-pointer transition-colors">
                <input
                  type="checkbox"
                  checked={pref.visible}
                  onChange={(e) => {
                    const next = [...kpiPrefs]
                    next[idx] = { ...pref, visible: e.target.checked }
                    setKpiPrefs(next)
                  }}
                  className="w-4 h-4 rounded border-slate-300 text-primary-600 focus:ring-primary-500"
                />
                <span className="text-sm text-slate-700 dark:text-slate-200">{pref.label}</span>
              </label>
            ))}
          </div>
        </Modal>
      )}

      <div className="flex items-center gap-2">
        {tabs.map((tab) => (
          <button
            key={tab.key}
            onClick={() => setActiveTab(tab.key)}
            className={`px-4 py-2 rounded-lg text-sm font-medium transition-colors ${
              activeTab === tab.key
                ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-400 border border-primary-200 dark:border-primary-800'
                : 'text-slate-600 dark:text-slate-400 hover:bg-slate-50 dark:hover:bg-slate-800 border border-transparent'
            }`}
          >
            {tab.label}
            <span className={`ml-2 inline-flex items-center justify-center w-5 h-5 rounded-full text-xs ${
              activeTab === tab.key ? 'bg-primary-100 dark:bg-primary-900/50 text-primary-700 dark:text-primary-400' : 'bg-slate-100 dark:bg-slate-800 text-slate-500 dark:text-slate-400'
            }`}>
              {tab.count}
            </span>
          </button>
        ))}
      </div>

      <Card>
        {filteredWorks.length === 0 && !isLoading ? (
          emptyState
        ) : (
          <DataTable
            columns={columns}
            dataSource={paginatedWorks}
            rowKey="id"
            loading={isLoading}
            pagination={{ current: page + 1, pageSize: size, total: filteredWorks.length, onChange: (p) => setPage(p - 1) }}
          />
        )}
      </Card>
    </div>
  )
}
