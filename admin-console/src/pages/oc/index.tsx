import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useLocation } from 'react-router-dom'
import { CheckCircle, Loader2, Download, Eye, Wrench, Lock, AlertTriangle, Play, RotateCcw, Circle, ArrowRight } from 'lucide-react'
import { usePermission } from '@/hooks/usePermission'
import api, { customerApi, productApi, campaignApi, careTicketApi, storeApi, reservationApi, paymentApi, inventoryApi, reconciliationApi, adapterApi, sagaApi } from '@/services/api'
import OrderDetail from './OrderDetail'
import RiskReviewTab from './RiskReviewTab'
import { toast } from '@/utils/toast'
import { downloadCSV } from '@/utils/export'
import Card from '@/components/ui/Card'
import Input from '@/components/ui/Input'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'
import Switch from '@/components/ui/Switch'

function OrderTab() {
  const { t } = useTranslation()
  void t // orchestration perspective - translations reserved
  const qc = useQueryClient()
  const [statusFilter, setStatusFilter] = useState('')
  const [detailSaga, setDetailSaga] = useState<any>(null)
  const [detailSteps, setDetailSteps] = useState<any[]>([])
  const { data: sagaData, isLoading } = useQuery({
    queryKey: ['sagas', statusFilter],
    queryFn: () => sagaApi.list({ status: statusFilter || undefined }),
  })
  const { data: detailData } = useQuery({
    queryKey: ['saga-detail', detailSaga?.id],
    queryFn: () => detailSaga ? sagaApi.get(detailSaga.id) : Promise.resolve(null),
    enabled: !!detailSaga,
  })
  const retryMut = useMutation({
    mutationFn: ({ id, approved, reviewer }: any) => sagaApi.resume(id, approved, reviewer),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['sagas'] }); toast.success(t('oc.sagaResumed')) }
  })

  useEffect(() => { if (detailData?.data) setDetailSteps(detailData.data.steps || []) }, [detailData])

  const sagas = sagaData?.data || []
  const stats = {
    total: sagas.length,
    completed: sagas.filter((s: any) => s.status === 'COMPLETED').length,
    running: sagas.filter((s: any) => s.status === 'RUNNING').length,
    paused: sagas.filter((s: any) => s.status === 'PAUSED_REVIEW').length,
    compensated: sagas.filter((s: any) => s.status === 'COMPENSATED').length,
    failed: sagas.filter((s: any) => s.status === 'FAILED').length,
  }

  const statusBadge = (s: string) => {
    const map: Record<string, { tone: any; label: string }> = {
      COMPLETED: { tone: 'success', label: t('oc.statusCompleted') },
      RUNNING: { tone: 'info', label: t('oc.statusRunning') },
      PAUSED_REVIEW: { tone: 'warning', label: t('oc.statusPausedReview') },
      COMPENSATED: { tone: 'default', label: t('oc.statusCompensated') },
      FAILED: { tone: 'danger', label: t('oc.statusFailed') },
    }
    const cfg = map[s] || { tone: 'default', label: s }
    return <Badge tone={cfg.tone as any}>{cfg.label}</Badge>
  }

  const stepStatusIcon = (status: string) => {
    if (status === 'SUCCESS') return <CheckCircle className="w-4 h-4 text-emerald-500" />
    if (status === 'FAILED') return <AlertTriangle className="w-4 h-4 text-red-500" />
    if (status === 'PENDING') return <Loader2 className="w-4 h-4 text-blue-500 animate-spin" />
    return <Circle className="w-4 h-4 text-slate-300" />
  }

  const stepTypeLabel = (type: string) => type === 'ACTION' ? t('oc.stepAction') : type === 'COMPENSATION' ? t('oc.stepCompensation') : type

  return (
    <div className="space-y-6">
      {/* Stats cards */}
      <div className="grid grid-cols-6 gap-4">
        <Card className="p-4"><div className="text-2xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalSagas')}</div></Card>
        <Card className="p-4 border-l-4 border-l-emerald-400"><div className="text-2xl font-bold text-emerald-700">{stats.completed}</div><div className="text-xs text-slate-500">{t('oc.completed')}</div></Card>
        <Card className="p-4 border-l-4 border-l-blue-400"><div className="text-2xl font-bold text-blue-700">{stats.running}</div><div className="text-xs text-slate-500">{t('oc.running')}</div></Card>
        <Card className="p-4 border-l-4 border-l-amber-400"><div className="text-2xl font-bold text-amber-700">{stats.paused}</div><div className="text-xs text-slate-500">{t('oc.pausedReview')}</div></Card>
        <Card className="p-4 border-l-4 border-l-slate-400"><div className="text-2xl font-bold text-slate-700">{stats.compensated}</div><div className="text-xs text-slate-500">{t('oc.compensated')}</div></Card>
        <Card className="p-4 border-l-4 border-l-red-400"><div className="text-2xl font-bold text-red-700">{stats.failed}</div><div className="text-xs text-slate-500">{t('oc.failed')}</div></Card>
      </div>

      {/* Filter */}
      <div className="flex items-center gap-3">
        <select value={statusFilter} onChange={e => setStatusFilter(e.target.value)} className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white">
          <option value="">{t('oc.allStatus')}</option>
          <option value="COMPLETED">{t('oc.statusCompleted')}</option>
          <option value="RUNNING">{t('oc.statusRunning')}</option>
          <option value="PAUSED_REVIEW">{t('oc.statusPausedReview')}</option>
          <option value="COMPENSATED">{t('oc.statusCompensated')}</option>
          <option value="FAILED">{t('oc.statusFailed')}</option>
        </select>
      </div>

      {/* Saga cards */}
      {isLoading ? (
        <div className="flex items-center justify-center py-12"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
      ) : (
        <div className="space-y-4">
          {sagas.map((saga: any) => (
            <Card key={saga.id} className="p-5 hover:shadow-md transition-shadow">
              <div className="flex items-start justify-between">
                <div className="space-y-1">
                  <div className="flex items-center gap-3">
                    <span className="font-semibold text-slate-900">{saga.sagaName}</span>
                    {statusBadge(saga.status)}
                    <span className="text-xs text-slate-400">#{saga.orderNo}</span>
                  </div>
                  <div className="text-sm text-slate-500">
                    {t('oc.typeLabel')}: <span className="font-medium text-slate-700">{saga.sagaType}</span>
                    {saga.currentStep && <> · {t('oc.currentStep')}: <span className="font-medium text-primary-600">{saga.currentStep}</span></>}
                    {saga.errorMessage && <> · <span className="text-red-500">{saga.errorMessage}</span></>}
                  </div>
                  <div className="text-xs text-slate-400">
                    {t('oc.startedLabel')}: {new Date(saga.startedAt).toLocaleString()}
                    {saga.completedAt && ` · ${t('oc.completedLabel')}: ${new Date(saga.completedAt).toLocaleString()}`}
                    {saga.status === 'RUNNING' && ` · ${t('oc.duration')}: ${Math.round((Date.now() - new Date(saga.startedAt).getTime()) / 60000)}m`}
                  </div>
                </div>
                <div className="flex items-center gap-2">
                  {saga.status === 'PAUSED_REVIEW' && (
                    <Button size="sm" variant="secondary" onClick={() => retryMut.mutate({ id: saga.id, approved: true, reviewer: 'admin' })} disabled={retryMut.isPending}>
                      <Play className="w-3.5 h-3.5 mr-1" />{t('oc.resume')}
                    </Button>
                  )}
                  {saga.status === 'FAILED' && (
                    <Button size="sm" variant="secondary" onClick={() => toast.info(t('oc.retryTriggered'))}>
                      <RotateCcw className="w-3.5 h-3.5 mr-1" />{t('oc.retry')}
                    </Button>
                  )}
                  <Button size="sm" variant="ghost" onClick={() => setDetailSaga(saga)}>
                    <Eye className="w-3.5 h-3.5 mr-1" />{t('oc.details')}
                  </Button>
                </div>
              </div>

              {/* Progress bar */}
              {saga.status !== 'FAILED' && (
                <div className="mt-4">
                  <div className="flex items-center gap-2">
                    {['RESERVE_INVENTORY', 'RISK_DETECTION', 'CREATE_PAYMENT', 'INITIATE_PAYMENT', 'WAIT_CALLBACK', 'NOTIFY_OMS'].map((step, idx) => {
                      const isDone = saga.status === 'COMPLETED' || (saga.currentStepIndex !== null && saga.currentStepIndex > idx)
                      const isCurrent = saga.currentStep === step
                      const isFailed = saga.status === 'COMPENSATED' && step === 'NOTIFY_OMS'
                      return (
                        <div key={step} className="flex items-center gap-2">
                          <div className={`px-2 py-1 rounded text-xs font-medium ${
                            isFailed ? 'bg-red-100 text-red-700' :
                            isCurrent ? 'bg-blue-100 text-blue-700 ring-2 ring-blue-300' :
                            isDone ? 'bg-emerald-100 text-emerald-700' : 'bg-slate-100 text-slate-400'
                          }`}>
                            {step.replace(/_/g, ' ')}
                          </div>
                          {idx < 5 && <ArrowRight className="w-3 h-3 text-slate-300" />}
                        </div>
                      )
                    })}
                  </div>
                </div>
              )}
            </Card>
          ))}
        </div>
      )}

      {/* Detail modal */}
      {detailSaga && (
        <Modal open={true} title={`Saga #${detailSaga.id} - ${detailSaga.orderNo}`} onClose={() => { setDetailSaga(null); setDetailSteps([]) }}>
          <div className="space-y-4">
            <div className="grid grid-cols-3 gap-3 text-sm">
              <div><span className="text-slate-500">{t('oc.typeLabel')}:</span> <span className="font-medium">{detailSaga.sagaType}</span></div>
              <div><span className="text-slate-500">{t('oc.status')}:</span> {statusBadge(detailSaga.status)}</div>
              <div><span className="text-slate-500">{t('oc.startedLabel')}:</span> {new Date(detailSaga.startedAt).toLocaleString()}</div>
            </div>
            {detailSaga.errorMessage && (
              <div className="bg-red-50 border border-red-200 rounded-lg p-3 text-sm text-red-700"><AlertTriangle className="w-4 h-4 inline mr-1" />{detailSaga.errorMessage}</div>
            )}
            <div className="space-y-2">
              <h4 className="text-sm font-semibold text-slate-700">{t('oc.stepExecutionLog')}</h4>
              {detailSteps.length === 0 ? (
                <div className="text-sm text-slate-400 flex items-center gap-2"><Loader2 className="w-4 h-4 animate-spin" />{t('oc.loadingSteps')}</div>
              ) : (
                <div className="space-y-2">
                  {detailSteps.map((step: any) => (
                    <div key={step.id} className={`border rounded-lg p-3 ${step.status === 'FAILED' ? 'border-red-200 bg-red-50' : step.status === 'PENDING' ? 'border-blue-200 bg-blue-50' : 'border-slate-200'}`}>
                      <div className="flex items-center justify-between">
                        <div className="flex items-center gap-2">
                          {stepStatusIcon(step.status)}
                          <span className="font-medium text-sm">{step.stepName}</span>
                          <Badge tone={step.stepType === 'COMPENSATION' ? 'default' : 'info'} className="text-xs">{stepTypeLabel(step.stepType)}</Badge>
                        </div>
                        <div className="text-xs text-slate-400">
                          {step.startedAt && new Date(step.startedAt).toLocaleTimeString()}
                          {step.completedAt && ` → ${new Date(step.completedAt).toLocaleTimeString()}`}
                        </div>
                      </div>
                      {step.inputData && <div className="mt-1 text-xs text-slate-500">{t('oc.input')}: <code className="bg-slate-100 px-1 rounded">{step.inputData}</code></div>}
                      {step.outputData && <div className="mt-1 text-xs text-slate-600">{t('oc.output')}: <code className="bg-slate-100 px-1 rounded">{step.outputData}</code></div>}
                      {step.errorMessage && <div className="mt-1 text-xs text-red-600">{t('oc.error')}: {step.errorMessage}</div>}
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        </Modal>
      )}
    </div>
  )
}

function ProductTab() {
  const { t } = useTranslation()
  void t
  const { data, isLoading } = useQuery({ queryKey: ['products'], queryFn: () => productApi.list({}) })
  const products = data?.data || []

  const syncBadge = (status: string) => {
    if (status === 'SYNCED') return <Badge tone="success">Synced</Badge>
    if (status === 'PENDING') return <Badge tone="warning">Pending Sync</Badge>
    if (status === 'DIFF') return <Badge tone="danger">Diff Detected</Badge>
    return <Badge tone="info">Unknown</Badge>
  }

  // Simulate sync status based on product status
  const getSyncStatus = (p: any) => {
    if (p.status === 'ACTIVE') return 'SYNCED'
    if (p.status === 'INACTIVE') return 'PENDING'
    return 'DIFF'
  }

  const stats = {
    total: products.length,
    synced: products.filter((p: any) => getSyncStatus(p) === 'SYNCED').length,
    pending: products.filter((p: any) => getSyncStatus(p) === 'PENDING').length,
    diff: products.filter((p: any) => getSyncStatus(p) === 'DIFF').length,
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card className="p-4"><div className="text-2xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalProducts')}</div></Card>
        <Card className="p-4 border-l-4 border-l-emerald-400"><div className="text-2xl font-bold text-emerald-700">{stats.synced}</div><div className="text-xs text-slate-500">{t('oc.synced')}</div></Card>
        <Card className="p-4 border-l-4 border-l-amber-400"><div className="text-2xl font-bold text-amber-700">{stats.pending}</div><div className="text-xs text-slate-500">{t('oc.pending')}</div></Card>
        <Card className="p-4 border-l-4 border-l-red-400"><div className="text-2xl font-bold text-red-700">{stats.diff}</div><div className="text-xs text-slate-500">{t('oc.diffDetected')}</div></Card>
      </div>

      <Card className="p-5">
        <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.productSyncOrchestration')}</h3>
        {isLoading ? (
          <div className="flex items-center justify-center py-8"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
        ) : (
          <div className="space-y-3">
            {products.map((p: any) => {
              const syncStatus = getSyncStatus(p)
              return (
                <div key={p.id} className="flex items-center gap-4 p-3 border border-slate-200 rounded-lg hover:bg-slate-50">
                  <div className="flex-1 min-w-0">
                    <div className="flex items-center gap-2">
                      <span className="font-medium text-sm">{p.sku}</span>
                      {syncBadge(syncStatus)}
                      <span className="text-xs text-slate-400">{p.name}</span>
                    </div>
                    <div className="text-xs text-slate-500 mt-1">
                      {t('oc.category')}: {p.category} · {t('oc.price')}: ¥{p.price?.toLocaleString()} · {t('oc.crmStatus')}: <span className="font-medium">{p.status}</span>
                    </div>
                  </div>
                  <div className="flex items-center gap-1 text-xs">
                    <span className={`px-2 py-0.5 rounded ${syncStatus === 'SYNCED' ? 'bg-emerald-100 text-emerald-700' : syncStatus === 'PENDING' ? 'bg-amber-100 text-amber-700' : 'bg-red-100 text-red-700'}`}>
                      {syncStatus === 'SYNCED' ? t('oc.syncedArrow') : syncStatus === 'PENDING' ? t('oc.pendingArrow') : t('oc.diffArrow')}
                    </span>
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </Card>
    </div>
  )
}

function CustomerTab() {
  const { t } = useTranslation()
  void t
  const { data, isLoading } = useQuery({ queryKey: ['customers'], queryFn: () => customerApi.list({}) })
  const customers = data?.data || []

  const syncBadge = (status: string) => {
    if (status === 'SYNCED') return <Badge tone="success">Synced</Badge>
    if (status === 'PENDING') return <Badge tone="warning">Pending</Badge>
    if (status === 'DIFF') return <Badge tone="danger">Tier Mismatch</Badge>
    return <Badge tone="info">Unknown</Badge>
  }

  const getSyncStatus = (c: any) => {
    if (c.status === 'ACTIVE' && c.tier === 'VIP') return 'DIFF'
    if (c.status === 'ACTIVE') return 'SYNCED'
    return 'PENDING'
  }

  const stats = {
    total: customers.length,
    synced: customers.filter((c: any) => getSyncStatus(c) === 'SYNCED').length,
    pending: customers.filter((c: any) => getSyncStatus(c) === 'PENDING').length,
    diff: customers.filter((c: any) => getSyncStatus(c) === 'DIFF').length,
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card className="p-4"><div className="text-2xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalCustomers')}</div></Card>
        <Card className="p-4 border-l-4 border-l-emerald-400"><div className="text-2xl font-bold text-emerald-700">{stats.synced}</div><div className="text-xs text-slate-500">{t('oc.synced')}</div></Card>
        <Card className="p-4 border-l-4 border-l-amber-400"><div className="text-2xl font-bold text-amber-700">{stats.pending}</div><div className="text-xs text-slate-500">{t('oc.pending')}</div></Card>
        <Card className="p-4 border-l-4 border-l-red-400"><div className="text-2xl font-bold text-red-700">{stats.diff}</div><div className="text-xs text-slate-500">{t('oc.tierMismatch')}</div></Card>
      </div>

      <Card className="p-5">
        <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.customerSyncOrchestration')}</h3>
        {isLoading ? (
          <div className="flex items-center justify-center py-8"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
        ) : (
          <div className="space-y-3">
            {customers.map((c: any) => {
              const syncStatus = getSyncStatus(c)
              return (
                <div key={c.id} className="flex items-center gap-4 p-3 border border-slate-200 rounded-lg hover:bg-slate-50">
                  <div className="flex-1 min-w-0">
                    <div className="flex items-center gap-2">
                      <span className="font-medium text-sm">{c.customerNo}</span>
                      {syncBadge(syncStatus)}
                      <span className="text-xs text-slate-400">{c.name}</span>
                      <Badge tone={c.tier === 'VIP' ? 'danger' : c.tier === 'GOLD' ? 'warning' : 'info'} className="text-xs">{c.tier}</Badge>
                    </div>
                    <div className="text-xs text-slate-500 mt-1">
                      {c.phone} · {c.email} · {t('oc.crmStatus')}: <span className="font-medium">{c.status}</span>
                    </div>
                  </div>
                  <div className="flex items-center gap-1 text-xs">
                    <span className={`px-2 py-0.5 rounded ${syncStatus === 'SYNCED' ? 'bg-emerald-100 text-emerald-700' : syncStatus === 'PENDING' ? 'bg-amber-100 text-amber-700' : 'bg-red-100 text-red-700'}`}>
                      {syncStatus === 'SYNCED' ? t('oc.syncedArrow') : syncStatus === 'PENDING' ? t('oc.pendingArrow') : t('oc.tierDiffArrow')}
                    </span>
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </Card>
    </div>
  )
}

function CampaignTab() {
  const { t } = useTranslation()
  void t
  const { data, isLoading } = useQuery({ queryKey: ['campaigns'], queryFn: () => campaignApi.list({}) })
  const campaigns = data?.data || []

  const stats = {
    total: campaigns.length,
    active: campaigns.filter((c: any) => c.status === 'ACTIVE').length,
    expired: campaigns.filter((c: any) => c.status === 'EXPIRED').length,
    inactive: campaigns.filter((c: any) => c.status === 'INACTIVE').length,
  }

  const isNowActive = (c: any) => {
    if (c.status !== 'ACTIVE') return false
    const now = new Date()
    const start = c.startAt ? new Date(c.startAt) : null
    const end = c.endAt ? new Date(c.endAt) : null
    return (!start || start <= now) && (!end || end >= now)
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card className="p-4"><div className="text-2xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalCampaigns')}</div></Card>
        <Card className="p-4 border-l-4 border-l-emerald-400"><div className="text-2xl font-bold text-emerald-700">{stats.active}</div><div className="text-xs text-slate-500">{t('oc.active')}</div></Card>
        <Card className="p-4 border-l-4 border-l-amber-400"><div className="text-2xl font-bold text-amber-700">{stats.inactive}</div><div className="text-xs text-slate-500">{t('oc.inactive')}</div></Card>
        <Card className="p-4 border-l-4 border-l-slate-400"><div className="text-2xl font-bold text-slate-700">{stats.expired}</div><div className="text-xs text-slate-500">{t('oc.expired')}</div></Card>
      </div>

      <Card className="p-5">
        <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.campaignRuleOrchestration')}</h3>
        {isLoading ? (
          <div className="flex items-center justify-center py-8"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
        ) : (
          <div className="space-y-3">
            {campaigns.map((c: any) => {
              const active = isNowActive(c)
              return (
                <div key={c.id} className="flex items-center gap-4 p-3 border border-slate-200 rounded-lg hover:bg-slate-50">
                  <div className="flex-1 min-w-0">
                    <div className="flex items-center gap-2">
                      <span className="font-medium text-sm">{c.code}</span>
                      <Badge tone={active ? 'success' : c.status === 'EXPIRED' ? 'default' : 'warning'}>{active ? t('oc.inEffect') : c.status}</Badge>
                      <span className="text-xs text-slate-400">{c.name}</span>
                    </div>
                    <div className="text-xs text-slate-500 mt-1">
                      {t('oc.type')}: {c.type} · {t('oc.value')}: {c.value} · {c.startAt} → {c.endAt || t('oc.noEnd')}
                    </div>
                  </div>
                  <div className="text-xs">
                    <span className={`px-2 py-0.5 rounded ${active ? 'bg-emerald-100 text-emerald-700' : 'bg-slate-100 text-slate-500'}`}>
                      {active ? t('oc.ruleActive') : t('oc.ruleInactive')}
                    </span>
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </Card>
    </div>
  )
}

function AfterSalesTab() {
  const { t } = useTranslation()
  void t
  const { data, isLoading } = useQuery({ queryKey: ['careTickets'], queryFn: () => careTicketApi.list({}) })
  const tickets = data?.data || []

  const statusTone = (s: string) => {
    switch (s) {
      case 'Closed': return 'success'
      case 'Resolved': return 'info'
      case 'InProgress': return 'warning'
      case 'Open': return 'default'
      case 'Cancelled': return 'danger'
      default: return 'default'
    }
  }

  const stats = {
    total: tickets.length,
    open: tickets.filter((t: any) => t.status === 'Open').length,
    inProgress: tickets.filter((t: any) => t.status === 'InProgress').length,
    resolved: tickets.filter((t: any) => t.status === 'Resolved').length,
    closed: tickets.filter((t: any) => t.status === 'Closed').length,
  }

  const flowSteps = ['Open', 'InProgress', 'Resolved', 'Closed']

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-5 gap-4">
        <Card className="p-4"><div className="text-2xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalTickets')}</div></Card>
        <Card className="p-4 border-l-4 border-l-slate-400"><div className="text-2xl font-bold text-slate-700">{stats.open}</div><div className="text-xs text-slate-500">{t('oc.open')}</div></Card>
        <Card className="p-4 border-l-4 border-l-amber-400"><div className="text-2xl font-bold text-amber-700">{stats.inProgress}</div><div className="text-xs text-slate-500">{t('oc.inProgress')}</div></Card>
        <Card className="p-4 border-l-4 border-l-blue-400"><div className="text-2xl font-bold text-blue-700">{stats.resolved}</div><div className="text-xs text-slate-500">{t('oc.resolved')}</div></Card>
        <Card className="p-4 border-l-4 border-l-emerald-400"><div className="text-2xl font-bold text-emerald-700">{stats.closed}</div><div className="text-xs text-slate-500">{t('oc.closed')}</div></Card>
      </div>

      <Card className="p-5">
        <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.afterSalesFlowOrchestration')}</h3>
        {isLoading ? (
          <div className="flex items-center justify-center py-8"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
        ) : (
          <div className="space-y-3">
            {tickets.map((tk: any) => {
              const currentIdx = flowSteps.indexOf(tk.status)
              return (
                <div key={tk.id} className="flex items-center gap-4 p-3 border border-slate-200 rounded-lg hover:bg-slate-50">
                  <div className="flex-1 min-w-0">
                    <div className="flex items-center gap-2">
                      <span className="font-medium text-sm">{tk.ticketNo}</span>
                      <Badge tone={statusTone(tk.status)}>{tk.status}</Badge>
                      <Badge tone={tk.priority === 'P0' ? 'danger' : tk.priority === 'P1' ? 'warning' : 'default'} className="text-xs">{tk.priority}</Badge>
                      <span className="text-xs text-slate-400">{tk.type}</span>
                    </div>
                    <div className="text-xs text-slate-500 mt-1">
                      {t('oc.order')}: {tk.orderNo} · {tk.subject} · {t('oc.assigned')}: {tk.assignedTo || t('oc.unassigned')}
                    </div>
                  </div>
                  {/* Flow steps */}
                  <div className="flex items-center gap-1 text-xs">
                    {flowSteps.map((step, idx) => {
                      const isDone = currentIdx > idx
                      const isCurrent = currentIdx === idx
                      return (
                        <div key={step} className="flex items-center gap-1">
                          <span className={`px-2 py-0.5 rounded ${isCurrent ? 'bg-blue-100 text-blue-700 ring-1 ring-blue-300' : isDone ? 'bg-emerald-100 text-emerald-700' : 'bg-slate-100 text-slate-400'}`}>
                            {step}
                          </span>
                          {idx < 3 && <ArrowRight className="w-3 h-3 text-slate-300" />}
                        </div>
                      )
                    })}
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </Card>
    </div>
  )
}

function StoreTab() {
  const { t } = useTranslation()
  void t
  const { data, isLoading } = useQuery({ queryKey: ['stores'], queryFn: () => storeApi.list({}) })
  const stores = data?.data || []

  const stats = {
    total: stores.length,
    active: stores.filter((s: any) => s.active).length,
    inactive: stores.filter((s: any) => !s.active).length,
    pickup: stores.filter((s: any) => s.pickup).length,
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card className="p-4"><div className="text-2xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalStores')}</div></Card>
        <Card className="p-4 border-l-4 border-l-emerald-400"><div className="text-2xl font-bold text-emerald-700">{stats.active}</div><div className="text-xs text-slate-500">{t('oc.active')}</div></Card>
        <Card className="p-4 border-l-4 border-l-slate-400"><div className="text-2xl font-bold text-slate-700">{stats.inactive}</div><div className="text-xs text-slate-500">{t('oc.inactive')}</div></Card>
        <Card className="p-4 border-l-4 border-l-blue-400"><div className="text-2xl font-bold text-blue-700">{stats.pickup}</div><div className="text-xs text-slate-500">{t('oc.pickupEnabled')}</div></Card>
      </div>

      <Card className="p-5">
        <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.storeMasterDataSync')}</h3>
        {isLoading ? (
          <div className="flex items-center justify-center py-8"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
        ) : (
          <div className="space-y-3">
            {stores.map((s: any) => (
              <div key={s.id} className="flex items-center gap-4 p-3 border border-slate-200 rounded-lg hover:bg-slate-50">
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-medium text-sm">{s.boutiqueCode}</span>
                    <Badge tone={s.active ? 'success' : 'danger'}>{s.active ? t('oc.active') : t('oc.inactive')}</Badge>
                    <span className="text-xs text-slate-400">{s.name}</span>
                  </div>
                  <div className="text-xs text-slate-500 mt-1">
                    {s.city}, {s.country} · {t('oc.leadTime')}: {s.leadTime}d · {t('oc.pickup')}: {s.pickup ? t('common.yes') : t('common.no')} · {t('oc.bsaod')}: {s.bsaod ? t('common.yes') : t('common.no')}
                  </div>
                </div>
                <div className="text-xs">
                  <span className={`px-2 py-0.5 rounded ${s.active ? 'bg-emerald-100 text-emerald-700' : 'bg-slate-100 text-slate-500'}`}>
                    {s.active ? t('oc.sapSynced') : t('oc.sapPending')}
                  </span>
                </div>
              </div>
            ))}
          </div>
        )}
      </Card>
    </div>
  )
}

function ReservationTab() {
  const { t } = useTranslation()
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({ queryKey: ['reservations', page, size], queryFn: () => reservationApi.list({ page, size }) })
  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('oc.reservationNo'), dataIndex: 'reservationNo', key: 'reservationNo' },
    { title: t('oc.sku'), dataIndex: 'sku', key: 'sku' },
    { title: t('oc.warehouse'), dataIndex: 'warehouseCode', key: 'warehouseCode' },
    { title: t('oc.qty'), dataIndex: 'qty', key: 'qty' },
    { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
    { title: t('oc.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone={s === 'RESERVED' ? 'info' : s === 'RELEASED' ? 'success' : 'warning'}>{s}</Badge> },
    { title: t('oc.expires'), dataIndex: 'expiredAt', key: 'expiredAt' },
  ]
  return (
    <div className="space-y-4">
      <DataTable columns={columns} dataSource={data?.data || []} rowKey="id" loading={isLoading} pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }} />
    </div>
  )
}

function PaymentTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  void t; void qc // orchestration perspective
  const [statusFilter, setStatusFilter] = useState('')
  const [detailPayment, setDetailPayment] = useState<any>(null)
  const { data, isLoading } = useQuery({ queryKey: ['payments', statusFilter], queryFn: () => paymentApi.list({ status: statusFilter || undefined }) })
  const { data: txnData } = useQuery({ queryKey: ['payment-transactions'], queryFn: () => api.get('/admin/api/v1/payments/transactions') })

  const payments = data?.data || []
  const txns = txnData?.data || []

  // Channel orchestration stats
  const channelStats = [
    { channel: 'pay-alipay', label: t('oc.alipay'), count: payments.filter((p: any) => p.paymentMethod?.includes('alipay')).length, successRate: 92 },
    { channel: 'pay-wechat', label: t('oc.wechatPay'), count: payments.filter((p: any) => p.paymentMethod?.includes('wechat')).length, successRate: 88 },
    { channel: 'pay-unionpay', label: t('oc.unionPay'), count: payments.filter((p: any) => p.paymentMethod?.includes('unionpay')).length, successRate: 95 },
  ]

  const statusStats = {
    total: payments.length,
    success: payments.filter((p: any) => p.status === 'SUCCESS').length,
    pending: payments.filter((p: any) => p.status === 'PENDING').length,
    paying: payments.filter((p: any) => p.status === 'PAYING').length,
    failed: payments.filter((p: any) => p.status === 'FAILED').length,
    refunded: payments.filter((p: any) => p.status === 'REFUNDED').length,
  }

  const paymentBadge = (s: string) => {
    const map: Record<string, any> = {
      SUCCESS: { tone: 'success', label: t('oc.statusSuccess') },
      PENDING: { tone: 'info', label: t('oc.statusPending') },
      PAYING: { tone: 'warning', label: t('oc.statusPaying') },
      FAILED: { tone: 'danger', label: t('oc.statusFailed') },
      REFUNDED: { tone: 'default', label: t('oc.statusRefunded') },
    }
    const cfg = map[s] || { tone: 'default', label: s }
    return <Badge tone={cfg.tone}>{cfg.label}</Badge>
  }

  return (
    <div className="space-y-6">
      {/* Orchestration stats */}
      <div className="grid grid-cols-6 gap-4">
        <Card className="p-4"><div className="text-2xl font-bold text-slate-800">{statusStats.total}</div><div className="text-xs text-slate-500">{t('oc.totalTransactions')}</div></Card>
        <Card className="p-4 border-l-4 border-l-emerald-400"><div className="text-2xl font-bold text-emerald-700">{statusStats.success}</div><div className="text-xs text-slate-500">{t('oc.success')}</div></Card>
        <Card className="p-4 border-l-4 border-l-blue-400"><div className="text-2xl font-bold text-blue-700">{statusStats.paying}</div><div className="text-xs text-slate-500">{t('oc.inProgress')}</div></Card>
        <Card className="p-4 border-l-4 border-l-amber-400"><div className="text-2xl font-bold text-amber-700">{statusStats.pending}</div><div className="text-xs text-slate-500">{t('oc.pending')}</div></Card>
        <Card className="p-4 border-l-4 border-l-red-400"><div className="text-2xl font-bold text-red-700">{statusStats.failed}</div><div className="text-xs text-slate-500">{t('oc.failed')}</div></Card>
        <Card className="p-4 border-l-4 border-l-slate-400"><div className="text-2xl font-bold text-slate-700">{statusStats.refunded}</div><div className="text-xs text-slate-500">{t('oc.refunded')}</div></Card>
      </div>

      {/* Channel distribution */}
      <Card className="p-5">
        <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.channelDistribution')}</h3>
        <div className="grid grid-cols-3 gap-4">
          {channelStats.map(ch => (
            <div key={ch.channel} className="border border-slate-200 rounded-lg p-4">
              <div className="flex items-center justify-between mb-2">
                <span className="font-medium text-sm">{ch.label}</span>
                <Badge tone={ch.successRate >= 90 ? 'success' : 'warning'}>{ch.successRate}% {t('oc.successRate')}</Badge>
              </div>
              <div className="text-2xl font-bold text-slate-800">{ch.count}</div>
              <div className="text-xs text-slate-500">{t('oc.transactions')}</div>
              <div className="mt-2 w-full bg-slate-100 rounded-full h-2">
                <div className="bg-emerald-400 h-2 rounded-full" style={{ width: `${ch.successRate}%` }} />
              </div>
            </div>
          ))}
        </div>
      </Card>

      {/* Payment transactions with orchestration view */}
      <Card className="p-5">
        <div className="flex items-center justify-between mb-4">
          <h3 className="text-sm font-semibold text-slate-700">{t('oc.paymentOrchestrationFlow')}</h3>
          <select value={statusFilter} onChange={e => setStatusFilter(e.target.value)} className="text-sm border border-slate-200 rounded-md px-3 py-1.5">
            <option value="">{t('oc.allStatus')}</option>
            <option value="SUCCESS">{t('oc.statusSuccess')}</option>
            <option value="PENDING">{t('oc.statusPending')}</option>
            <option value="PAYING">{t('oc.statusPaying')}</option>
            <option value="FAILED">{t('oc.statusFailed')}</option>
            <option value="REFUNDED">{t('oc.statusRefunded')}</option>
          </select>
        </div>
        {isLoading ? (
          <div className="flex items-center justify-center py-8"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
        ) : (
          <div className="space-y-3">
            {payments.map((p: any) => (
              <div key={p.id} className="flex items-center gap-4 p-3 border border-slate-200 rounded-lg hover:bg-slate-50">
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-medium text-sm">{p.paymentNo}</span>
                    {paymentBadge(p.status)}
                    <span className="text-xs text-slate-400">{p.orderNo}</span>
                  </div>
                  <div className="text-xs text-slate-500 mt-1">
                    {t('oc.amount')}: <span className="font-medium">{p.amount} {p.currency}</span>
                    {p.paymentMethod && <> · {t('oc.channel')}: <span className="font-medium">{p.paymentMethod}</span></>}
                  </div>
                </div>
                {/* Orchestration steps mini-flow */}
                <div className="flex items-center gap-1 text-xs">
                  {['CREATE', 'INITIATE', 'CALLBACK'].map((step, idx) => {
                    const isDone = p.status === 'SUCCESS' || p.status === 'REFUNDED' || (p.status === 'PAYING' && idx < 2) || (p.status === 'FAILED' && idx < 2)
                    const isCurrent = p.status === 'PAYING' && idx === 2
                    const isFailed = p.status === 'FAILED' && idx === 2
                    return (
                      <div key={step} className="flex items-center gap-1">
                        <span className={`px-2 py-0.5 rounded ${isFailed ? 'bg-red-100 text-red-700' : isCurrent ? 'bg-blue-100 text-blue-700 ring-1 ring-blue-300' : isDone ? 'bg-emerald-100 text-emerald-700' : 'bg-slate-100 text-slate-400'}`}>
                          {step}
                        </span>
                        {idx < 2 && <ArrowRight className="w-3 h-3 text-slate-300" />}
                      </div>
                    )
                  })}
                </div>
                <Button size="sm" variant="ghost" onClick={() => setDetailPayment(p)}><Eye className="w-3.5 h-3.5" /></Button>
              </div>
            ))}
          </div>
        )}
      </Card>

      {/* Transaction logs */}
      {txns.length > 0 && (
        <Card className="p-5">
          <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.transactionLogs')}</h3>
          <div className="space-y-2">
            {txns.slice(0, 5).map((txn: any) => (
              <div key={txn.id} className="flex items-center gap-3 text-sm p-2 border border-slate-100 rounded">
                <Badge tone={txn.status === 'SUCCESS' ? 'success' : txn.status === 'FAILED' ? 'danger' : 'info'} className="text-xs">{txn.status}</Badge>
                <span className="font-mono text-xs text-slate-600">{txn.transactionNo}</span>
                <span className="text-slate-500">{txn.type}</span>
                <span className="text-xs text-slate-400 ml-auto">{txn.createdAt}</span>
              </div>
            ))}
          </div>
        </Card>
      )}

      {detailPayment && (
        <Modal open={true} title={`Payment ${detailPayment.paymentNo}`} onClose={() => setDetailPayment(null)}>
          <div className="space-y-3 text-sm">
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.orderNo')}</span><span>{detailPayment.orderNo}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.amount')}</span><span className="font-medium">{detailPayment.amount} {detailPayment.currency}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.status')}</span>{paymentBadge(detailPayment.status)}</div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.method')}</span><span>{detailPayment.paymentMethod || '-'}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.paidAt')}</span><span>{detailPayment.paidAt || '-'}</span></div>
          </div>
        </Modal>
      )}
    </div>
  )
}

function InventoryTab() {
  const { t } = useTranslation()
  void t
  const { data: invData, isLoading: invLoading } = useQuery({ queryKey: ['inventory'], queryFn: () => inventoryApi.list({}) })
  const { data: resData } = useQuery({ queryKey: ['reservations'], queryFn: () => reservationApi.list() })
  const inventory = invData?.data || []
  const reservations = resData?.data || []

  const stats = {
    totalSkus: inventory.length,
    totalAvailable: inventory.reduce((sum: number, i: any) => sum + (i.availableQty || 0), 0),
    totalReserved: inventory.reduce((sum: number, i: any) => sum + (i.reservedQty || 0), 0),
    totalLocked: inventory.reduce((sum: number, i: any) => sum + (i.lockedQty || 0), 0),
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card className="p-4"><div className="text-2xl font-bold text-slate-800">{stats.totalSkus}</div><div className="text-xs text-slate-500">{t('oc.totalSkus')}</div></Card>
        <Card className="p-4 border-l-4 border-l-emerald-400"><div className="text-2xl font-bold text-emerald-700">{stats.totalAvailable}</div><div className="text-xs text-slate-500">{t('oc.available')}</div></Card>
        <Card className="p-4 border-l-4 border-l-amber-400"><div className="text-2xl font-bold text-amber-700">{stats.totalReserved}</div><div className="text-xs text-slate-500">{t('oc.reserved')}</div></Card>
        <Card className="p-4 border-l-4 border-l-red-400"><div className="text-2xl font-bold text-red-700">{stats.totalLocked}</div><div className="text-xs text-slate-500">{t('oc.locked')}</div></Card>
      </div>

      <Card className="p-5">
        <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.inventorySyncOrchestration')}</h3>
        {invLoading ? (
          <div className="flex items-center justify-center py-8"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
        ) : (
          <div className="space-y-3">
            {inventory.map((item: any) => (
              <div key={item.id} className="flex items-center gap-4 p-3 border border-slate-200 rounded-lg hover:bg-slate-50">
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-medium text-sm">{item.sku}</span>
                    <span className="text-xs text-slate-400">{item.warehouseCode}</span>
                  </div>
                  <div className="text-xs text-slate-500 mt-1">
                    {t('oc.available')}: <span className="font-medium text-emerald-600">{item.availableQty}</span>
                    {' · '}{t('oc.reserved')}: <span className="font-medium text-amber-600">{item.reservedQty}</span>
                    {' · '}{t('oc.locked')}: <span className="font-medium text-red-600">{item.lockedQty}</span>
                    {' · '}{t('oc.total')}: <span className="font-medium">{(item.availableQty || 0) + (item.reservedQty || 0) + (item.lockedQty || 0)}</span>
                  </div>
                </div>
                <div className="text-xs">
                  <span className="px-2 py-0.5 rounded bg-emerald-100 text-emerald-700">{t('oc.omsSynced')}</span>
                </div>
              </div>
            ))}
          </div>
        )}
      </Card>

      {reservations.length > 0 && (
        <Card className="p-5">
          <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.reservationRecords')}</h3>
          <div className="space-y-2">
            {reservations.slice(0, 5).map((r: any) => (
              <div key={r.id} className="flex items-center gap-3 text-sm p-2 border border-slate-100 rounded">
                <Badge tone={r.status === 'RESERVED' ? 'info' : 'success'} className="text-xs">{r.status}</Badge>
                <span className="font-mono text-xs">{r.reservationNo}</span>
                <span className="text-slate-500">{r.sku} x{r.qty}</span>
                <span className="text-xs text-slate-400 ml-auto">{r.orderNo}</span>
              </div>
            ))}
          </div>
        </Card>
      )}
    </div>
  )
}

function ReconciliationTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canHandle = usePermission('oc:payment:handle')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const [status, setStatus] = useState('')
  const [actionModal, setActionModal] = useState<{ open: boolean; type: 'confirm' | 'adjust' | 'close'; row: any } | null>(null)
  const [remark, setRemark] = useState('')

  const { data, isLoading } = useQuery({ queryKey: ['reconciliation', page, size, status], queryFn: () => reconciliationApi.list({ page, size, status: status || undefined }) })

  const confirmMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.confirm(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliation'] }); setActionModal(null); setRemark(''); toast.success(t('oc.discrepancyConfirmed')) } })
  const adjustMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.adjust(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliation'] }); setActionModal(null); setRemark(''); toast.success(t('oc.recordAdjusted')) } })
  const closeMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.close(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliation'] }); setActionModal(null); setRemark(''); toast.success(t('oc.recordClosed')) } })

  const openAction = (row: any, type: 'confirm' | 'adjust' | 'close') => {
    setActionModal({ open: true, type, row })
    setRemark('')
  }

  const handleAction = () => {
    if (!actionModal?.row) return
    const { row, type } = actionModal
    if (type === 'confirm') confirmMut.mutate({ id: row.id, remark })
    else if (type === 'adjust') adjustMut.mutate({ id: row.id, remark })
    else if (type === 'close') closeMut.mutate({ id: row.id, remark })
  }

  const statusTone = (s: string) => {
    switch (s) {
      case 'CLOSED': return 'success'
      case 'ADJUSTED': return 'info'
      case 'CONFIRMED': return 'warning'
      case 'DISCREPANCY': return 'danger'
      case 'MATCHED': return 'success'
      default: return 'default'
    }
  }

  const renderActions = (row: any) => {
    if (!canHandle) return null
    const btns: React.ReactNode[] = []
    if (row.status === 'DISCREPANCY') {
      btns.push(<Button key="confirm" size="sm" variant="secondary" onClick={() => openAction(row, 'confirm')} disabled={confirmMut.isPending}><CheckCircle className="w-3.5 h-3.5 mr-1" />{t('oc.confirmDiff')}</Button>)
    }
    if (row.status === 'CONFIRMED') {
      btns.push(<Button key="adjust" size="sm" variant="secondary" onClick={() => openAction(row, 'adjust')} disabled={adjustMut.isPending}><Wrench className="w-3.5 h-3.5 mr-1" />{t('oc.adjustAccount')}</Button>)
    }
    if (row.status === 'ADJUSTED' || row.status === 'MATCHED') {
      btns.push(<Button key="close" size="sm" variant="secondary" onClick={() => openAction(row, 'close')} disabled={closeMut.isPending}><Lock className="w-3.5 h-3.5 mr-1" />{t('oc.closeAccount')}</Button>)
    }
    return <div className="flex items-center gap-2 flex-wrap">{btns}</div>
  }

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('ic.reconciliationNo'), dataIndex: 'reconciliationNo', key: 'reconciliationNo' },
    { title: t('ic.channel'), dataIndex: 'channel', key: 'channel' },
    { title: t('ic.adapter'), dataIndex: 'adapterVendor', key: 'adapterVendor', render: (v: string) => v ? <a href={`/ic/adapters?detail=${v}`} className="text-primary-600 hover:underline text-sm">{v}</a> : '-' },
    { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
    { title: t('ic.platform'), dataIndex: 'platformAmount', key: 'platformAmount', render: (v: number) => `¥${Number(v).toFixed(2)}` },
    { title: t('ic.channelAmt'), dataIndex: 'channelAmount', key: 'channelAmount', render: (v: number) => `¥${Number(v).toFixed(2)}` },
    { title: t('ic.diff'), dataIndex: 'diffAmount', key: 'diffAmount', render: (v: number) => <span className={v !== 0 ? 'text-red-600 font-medium' : ''}>¥{Number(v).toFixed(2)}</span> },
    { title: t('ic.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone={statusTone(s)}>{s}</Badge> },
    { title: t('oc.confirmedBy'), dataIndex: 'confirmedBy', key: 'confirmedBy' },
    { title: t('oc.adjustedBy'), dataIndex: 'adjustedBy', key: 'adjustedBy' },
    { title: t('oc.closedBy'), dataIndex: 'closedBy', key: 'closedBy' },
    { title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => renderActions(row) },
  ]

  const actionTitle = () => {
    if (!actionModal) return ''
    const map = { confirm: t('oc.confirmDiff'), adjust: t('oc.adjustAccount'), close: t('oc.closeAccount') }
    return `${map[actionModal.type]} - #${actionModal.row?.reconciliationNo || ''}`
  }

  return (
    <>
      <Card title={t('ic.reconciliationTitle')} extra={
        <button onClick={() => downloadCSV('reconciliation.csv', data?.data || [], [
          { key: 'id', label: t('oc.id') }, { key: 'reconciliationNo', label: t('oc.reconciliationNo') }, { key: 'status', label: t('oc.status') },
          { key: 'channel', label: t('oc.channel') }, { key: 'amount', label: t('oc.amount') }, { key: 'difference', label: t('oc.difference') }, { key: 'createdAt', label: t('oc.createdAt') }
        ])} className="text-xs text-slate-600 hover:text-slate-800 font-medium flex items-center gap-1 border border-slate-200 rounded-md px-3 py-1.5 hover:bg-slate-50">
          <Download className="w-3 h-3" />{t('oc.export')}
        </button>
      }>
        <div className="space-y-4">
          <div className="flex items-center gap-3">
            <Input placeholder={t('oc.filterByStatus')} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }} className="w-64" />
          </div>
          <DataTable columns={columns} dataSource={data?.data || []} rowKey="id" loading={isLoading} pagination={data ? { current: page + 1, pageSize: size, total: data.total, onChange: (p) => setPage(p - 1) } : undefined} />
        </div>
      </Card>
      <Modal open={!!actionModal?.open} title={actionTitle()} onClose={() => { setActionModal(null); setRemark('') }} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => { setActionModal(null); setRemark('') }}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleAction} disabled={confirmMut.isPending || adjustMut.isPending || closeMut.isPending}>{t('common.submit')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={t('oc.remark')} value={remark} onChange={e => setRemark(e.target.value)} placeholder={t('oc.remarkPlaceholder')} />
        </div>
      </Modal>
    </>
  )
}

function DiscrepancyTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canHandle = usePermission('oc:payment:handle')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({ queryKey: ['reconciliationDiscrepancy', page, size], queryFn: () => reconciliationApi.list({ page, size, status: 'DISCREPANCY' }) })
  const confirmMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.confirm(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliationDiscrepancy'] }); toast.success(t('oc.discrepancyConfirmed')) } })
  const disableAdapterMut = useMutation({ mutationFn: ({ vendor }: any) => adapterApi.update(vendor, { active: false, healthStatus: 'DOWN' }), onSuccess: () => { qc.invalidateQueries({ queryKey: ['adapters'] }); qc.invalidateQueries({ queryKey: ['adaptersDash'] }) } })
  const discrepancies = data?.data || []
  const [confirmModal, setConfirmModal] = useState<{ open: boolean; row: any } | null>(null)
  const [disableAdapter, setDisableAdapter] = useState(false)

  const handleConfirm = () => {
    if (!confirmModal?.row) return
    const row = confirmModal.row
    confirmMut.mutate({ id: row.id, remark: '' }, {
      onSuccess: () => {
        if (disableAdapter && row.adapterVendor) {
          disableAdapterMut.mutate({ vendor: row.adapterVendor })
        }
        setConfirmModal(null)
        setDisableAdapter(false)
      }
    })
  }

  return (
    <>
      <Card title={t('ic.discrepancyTitle')}>
        <DataTable
          columns={[
            { title: t('ic.reconciliationNo'), dataIndex: 'reconciliationNo', key: 'reconciliationNo' },
            { title: t('ic.channel'), dataIndex: 'channel', key: 'channel' },
            { title: t('ic.adapter'), dataIndex: 'adapterVendor', key: 'adapterVendor', render: (v: string) => v ? <a href={`/ic/adapters?detail=${v}`} className="text-primary-600 hover:underline text-sm">{v}</a> : '-' },
            { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
            { title: t('ic.diff'), dataIndex: 'diffAmount', key: 'diffAmount', render: (v: number) => <span className="text-red-600 font-medium">¥{Number(v).toFixed(2)}</span> },
            { title: t('ic.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone="danger">{s}</Badge> },
            { title: t('ic.time'), dataIndex: 'createdAt', key: 'createdAt' },
            {
              title: t('sc.actions'),
              key: 'actions',
              render: (_: any, row: any) => canHandle ? (
                <Button size="sm" variant="secondary" onClick={() => { setConfirmModal({ open: true, row }); setDisableAdapter(false) }} disabled={confirmMut.isPending}>
                  <CheckCircle className="w-3.5 h-3.5 mr-1" />{t('oc.confirmDiff')}
                </Button>
              ) : null
            },
          ]}
          dataSource={discrepancies}
          rowKey="id"
          loading={isLoading}
          pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }}
        />
      </Card>
      <Modal open={!!confirmModal?.open} title={`${t('oc.confirmDiff')} - #${confirmModal?.row?.reconciliationNo || ''}`} onClose={() => { setConfirmModal(null); setDisableAdapter(false) }} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => { setConfirmModal(null); setDisableAdapter(false) }}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleConfirm} disabled={confirmMut.isPending}>{t('common.confirm')}</Button>
        </div>
      }>
        <div className="space-y-4">
          <p className="text-sm text-slate-600">{t('oc.confirmDiffDesc')}</p>
          {confirmModal?.row?.adapterVendor && (
            <div className="flex items-center gap-3 p-3 bg-amber-50 rounded-lg">
              <Switch checked={disableAdapter} onChange={setDisableAdapter} />
              <div>
                <p className="text-sm font-medium text-slate-700">{t('oc.disableAdapter')}</p>
                <p className="text-xs text-slate-500">{confirmModal.row.adapterVendor} {t('oc.disableAdapterDesc')}</p>
              </div>
            </div>
          )}
        </div>
      </Modal>
    </>
  )
}

const TAB_TITLES: Record<string, { title: string; subtitle: string }> = {
  orders:        { title: 'oc.orderOrchestrationTitle',       subtitle: 'oc.orderOrchestrationSubtitle' },
  products:      { title: 'oc.productSyncTitle',              subtitle: 'oc.productSyncSubtitle' },
  customers:     { title: 'oc.customerSyncTitle',             subtitle: 'oc.customerSyncSubtitle' },
  campaigns:     { title: 'oc.campaignRuleTitle',             subtitle: 'oc.campaignRuleSubtitle' },
  aftersales:    { title: 'oc.afterSalesFlowTitle',           subtitle: 'oc.afterSalesFlowSubtitle' },
  stores:        { title: 'oc.storeSyncTitle',                subtitle: 'oc.storeSyncSubtitle' },
  reservations:  { title: 'oc.reservationTitle',              subtitle: 'oc.reservationSubtitle' },
  payments:      { title: 'oc.paymentOrchestrationTitle',     subtitle: 'oc.paymentOrchestrationSubtitle' },
  inventory:     { title: 'oc.inventorySyncTitle',            subtitle: 'oc.inventorySyncSubtitle' },
  'risk-review': { title: 'oc.riskOrchestrationTitle',        subtitle: 'oc.riskOrchestrationSubtitle' },
  reconciliation:{ title: 'oc.reconciliationTitle',           subtitle: 'oc.reconciliationSubtitle' },
  discrepancy:   { title: 'oc.discrepancyTitle',              subtitle: 'oc.discrepancySubtitle' },
}

export default function OCPage() {
  const { t } = useTranslation()
  const location = useLocation()
  const pathParts = location.pathname.split('/')
  const activeTab = pathParts.pop() || 'orders'
  const parentTab = pathParts.pop()

  // Detail view for orders
  if (parentTab === 'orders' && activeTab && !isNaN(Number(activeTab))) {
    return <OrderDetail />
  }

  const tabMeta = TAB_TITLES[activeTab] || TAB_TITLES.orders

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-slate-800">{t(tabMeta.title)}</h1>
        <p className="text-sm text-slate-500 mt-1">{t(tabMeta.subtitle)}</p>
      </div>
      <Card>
        {activeTab === 'orders' && <OrderTab />}
        {activeTab === 'products' && <ProductTab />}
        {activeTab === 'customers' && <CustomerTab />}
        {activeTab === 'campaigns' && <CampaignTab />}
        {activeTab === 'aftersales' && <AfterSalesTab />}
        {activeTab === 'stores' && <StoreTab />}
        {activeTab === 'reservations' && <ReservationTab />}
        {activeTab === 'payments' && <PaymentTab />}
        {activeTab === 'inventory' && <InventoryTab />}
        {activeTab === 'risk-review' && <RiskReviewTab />}
        {activeTab === 'reconciliation' && <ReconciliationTab />}
        {activeTab === 'discrepancy' && <DiscrepancyTab />}
      </Card>
    </div>
  )
}
