import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { ArrowLeft, CheckCircle, XCircle, Play, ShieldCheck, ShieldX, RefreshCw, ChevronDown, ChevronUp, ArrowRight, Loader2, AlertTriangle, ShoppingCart, Package, CreditCard, FileText, Truck, Warehouse, Send, Home } from 'lucide-react'
import { orderApi, sagaApi, riskReviewApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'

const ORDER_STATES = (t: any) => [
  { key: 'DRAFT', label: t('oc.orderStateDraft'), color: 'slate' },
  { key: 'CONFIRMED', label: t('oc.orderStateConfirmed'), color: 'blue' },
  { key: 'PENDING_PAYMENT', label: t('oc.orderStatePendingPayment'), color: 'yellow' },
  { key: 'PAID', label: t('oc.orderStatePaid'), color: 'green' },
  { key: 'SHIPPED', label: t('oc.orderStateShipped'), color: 'indigo' },
  { key: 'DELIVERED', label: t('oc.orderStateDelivered'), color: 'purple' },
  { key: 'CANCELLED', label: t('oc.orderStateCancelled'), color: 'red' },
  { key: 'RISK_REVIEW', label: t('oc.orderStateRiskReview'), color: 'orange' },
]

function StatusTimeline({ status, history }: { status: string; history: any[] }) {
  const { t } = useTranslation()
  const states = ORDER_STATES(t)
  const currentIndex = states.findIndex(s => s.key === status)
  const relevantStates = states.filter(s => s.key !== 'CANCELLED' && s.key !== 'RISK_REVIEW')
  const isCancelled = status === 'CANCELLED'

  return (
    <div className="py-4">
      <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.orderStatusFlow')}</h3>
      <div className="flex items-center gap-1 overflow-x-auto">
        {relevantStates.map((state, idx) => {
          const stateIdx = states.findIndex(s => s.key === state.key)
          const isActive = stateIdx <= currentIndex && !isCancelled
          const isCurrent = state.key === status
          return (
            <div key={state.key} className="flex items-center">
              <div className={`flex flex-col items-center min-w-[80px] ${isActive ? 'opacity-100' : 'opacity-40'}`}>
                <div className={`w-8 h-8 rounded-full flex items-center justify-center text-xs font-bold ${
                  isCurrent ? 'bg-primary-600 text-white ring-2 ring-primary-200' :
                  isActive ? 'bg-primary-100 text-primary-700' : 'bg-slate-100 text-slate-400'
                }`}>
                  {idx + 1}
                </div>
                <span className={`text-xs mt-1 font-medium ${isCurrent ? 'text-primary-700' : 'text-slate-500'}`}>{state.label}</span>
              </div>
              {idx < relevantStates.length - 1 && (
                <div className={`w-8 h-0.5 mx-1 ${stateIdx < currentIndex && !isCancelled ? 'bg-primary-400' : 'bg-slate-200'}`} />
              )}
            </div>
          )
        })}
      </div>
      {isCancelled && (
        <div className="mt-3 flex items-center gap-2 text-red-600 bg-red-50 rounded-lg px-3 py-2">
          <XCircle className="w-4 h-4" />
          <span className="text-sm font-medium">{t('oc.orderCancelled')}</span>
        </div>
      )}
      {history && history.length > 0 && (
        <div className="mt-4 space-y-2">
          <h4 className="text-xs font-semibold text-slate-500 uppercase tracking-wider">{t('oc.statusChangeHistory')}</h4>
          {history.map((h: any) => (
            <div key={h.id} className="flex items-center gap-3 text-sm">
              <span className="text-slate-400 text-xs w-32">{h.createdAt?.replace('T', ' ')}</span>
              <Badge tone="default" size="sm">{h.fromStatus || '—'} → {h.toStatus}</Badge>
              <span className="text-slate-600">{h.changedBy}</span>
              {h.reason && <span className="text-slate-400">({h.reason})</span>}
            </div>
          ))}
        </div>
      )}
    </div>
  )
}

function SagaTimeline({ saga, steps, timeline }: { saga: any; steps: any[]; timeline?: any }) {
  const { t } = useTranslation()
  const [expandedStep, setExpandedStep] = useState<number | null>(null)
  if (!saga) return null

  // Use orchestrator timeline events if available
  const displaySteps = timeline?.events
    ? timeline.events.map((ev: any) => ({
        stepName: ev.stepName || ev.type,
        status: ev.status || 'SUCCESS',
        startedAt: ev.timestamp,
        completedAt: ev.timestamp,
        errorMessage: ev.description,
        stepType: ev.type === 'COMPENSATION' ? 'COMPENSATION' : undefined,
      }))
    : steps

  const statusIcon = (step: any) => {
    if (step.stepType === 'COMPENSATION') return <RefreshCw className="w-5 h-5 text-blue-500" />
    if (step.status === 'SUCCESS') return <CheckCircle className="w-5 h-5 text-emerald-500" />
    if (step.status === 'FAILED') return <XCircle className="w-5 h-5 text-red-500" />
    if (step.status === 'PENDING') return <Loader2 className="w-5 h-5 text-blue-500 animate-spin" />
    return <div className="w-5 h-5 rounded-full border-2 border-slate-300" />
  }

  const stepCardClass = (step: any) => {
    if (step.stepType === 'COMPENSATION') return 'border-blue-200 bg-blue-50/50'
    if (step.status === 'FAILED') return 'border-red-200 bg-red-50/50'
    if (step.status === 'PENDING') return 'border-blue-200 bg-blue-50/30'
    if (step.status === 'SUCCESS') return 'border-emerald-200 bg-emerald-50/30'
    return 'border-slate-200 bg-white'
  }

  const stepNameClass = (step: any) => {
    if (step.stepType === 'COMPENSATION') return 'text-blue-700'
    if (step.status === 'FAILED') return 'text-red-700'
    if (step.status === 'SUCCESS') return 'text-emerald-700'
    return 'text-slate-700'
  }

  const formatJson = (data?: string) => {
    if (!data) return null
    try {
      const parsed = JSON.parse(data)
      return JSON.stringify(parsed, null, 2)
    } catch {
      return data
    }
  }

  return (
    <div className="py-4">
      <div className="flex items-center justify-between mb-4">
        <h3 className="text-sm font-semibold text-slate-700">{t('oc.sagaExecutionChain')}</h3>
        <div className="flex items-center gap-2">
          {timeline && (
            <Badge tone="default" className="text-[10px]">Orchestrator</Badge>
          )}
          <Badge tone={saga.status === 'COMPLETED' ? 'success' : saga.status === 'COMPENSATED' ? 'danger' : saga.status === 'PAUSED_REVIEW' ? 'warning' : 'info'}>
            {saga.status}
          </Badge>
        </div>
      </div>

      {/* Horizontal step flow */}
      <div className="overflow-x-auto pb-2">
        <div className="flex items-start gap-3 min-w-max">
          {displaySteps.map((step: any, idx: number) => (
            <div key={idx} className="flex items-start gap-3">
              <div className={`w-56 rounded-lg border p-3 transition-shadow hover:shadow-md ${stepCardClass(step)}`}>
                <div className="flex items-center justify-between mb-2">
                  <div className="flex items-center gap-2">
                    {statusIcon(step)}
                    <span className={`text-sm font-semibold ${stepNameClass(step)}`}>{step.stepName}</span>
                  </div>
                  {step.stepType === 'COMPENSATION' && (
                    <Badge tone="default" className="text-[10px] px-1.5 py-0.5">{t('oc.compensation')}</Badge>
                  )}
                </div>

                <div className="text-xs text-slate-500 mb-2">
                  {step.startedAt && (
                    <span>{String(step.startedAt).replace('T', ' ').substring(0, 19)}</span>
                  )}
                  {step.completedAt && (
                    <span className="text-slate-400"> → {String(step.completedAt).replace('T', ' ').substring(0, 19)}</span>
                  )}
                </div>

                {step.errorMessage && (
                  <div className="text-xs text-red-600 bg-red-50 rounded px-2 py-1 mb-2 flex items-start gap-1">
                    <AlertTriangle className="w-3 h-3 mt-0.5 shrink-0" />
                    <span className="line-clamp-2">{step.errorMessage}</span>
                  </div>
                )}

                {(step.inputData || step.outputData) && (
                  <button
                    onClick={() => setExpandedStep(expandedStep === idx ? null : idx)}
                    className="flex items-center gap-1 text-xs text-primary-600 hover:text-primary-700 font-medium mt-1"
                  >
                    {expandedStep === idx ? <ChevronUp className="w-3 h-3" /> : <ChevronDown className="w-3 h-3" />}
                    {expandedStep === idx ? t('oc.collapseData') : t('oc.viewDataFlow')}
                  </button>
                )}

                {expandedStep === idx && (
                  <div className="mt-2 space-y-2">
                    {step.inputData && (
                      <div>
                        <div className="text-[10px] font-semibold text-slate-500 uppercase tracking-wider mb-1">{t('oc.input')}</div>
                        <pre className="text-[10px] bg-slate-100 rounded p-2 overflow-x-auto text-slate-700">{formatJson(step.inputData)}</pre>
                      </div>
                    )}
                    {step.outputData && (
                      <div>
                        <div className="text-[10px] font-semibold text-slate-500 uppercase tracking-wider mb-1">{t('oc.output')}</div>
                        <pre className="text-[10px] bg-slate-100 rounded p-2 overflow-x-auto text-slate-700">{formatJson(step.outputData)}</pre>
                      </div>
                    )}
                  </div>
                )}
              </div>

              {idx < displaySteps.length - 1 && (
                <div className="flex items-center justify-center h-24">
                  <ArrowRight className="w-4 h-4 text-slate-300" />
                </div>
              )}
            </div>
          ))}
        </div>
      </div>
    </div>
  )
}

function BusinessLifecycleTimeline({ order, steps }: { order: any; steps: any[] }) {
  const { t } = useTranslation()

  const phases = [
    { key: 'basketCreated', label: t('oc.phaseBasketCreated'), icon: ShoppingCart, system: 'CE-Cart' },
    { key: 'inventoryConfirmed', label: t('oc.phaseInventoryConfirmed'), icon: Package, system: 'CE-Inventory' },
    { key: 'paymentCompleted', label: t('oc.phasePaymentCompleted'), icon: CreditCard, system: 'CE-Payment' },
    { key: 'invoiceIssued', label: t('oc.phaseInvoiceIssued'), icon: FileText, system: 'CE-Fapiao' },
    { key: 'omsHandoff', label: t('oc.phaseOmsHandoff'), icon: Truck, system: 'OMS' },
    { key: 'fulfillmentStarted', label: t('oc.phaseFulfillmentStarted'), icon: Warehouse, system: 'OMS' },
    { key: 'shipped', label: t('oc.phaseShipped'), icon: Send, system: 'CE-Logistics' },
    { key: 'delivered', label: t('oc.phaseDelivered'), icon: Home, system: 'CE-Logistics' },
  ]

  const stepToPhase: Record<string, string> = {
    'CreateCart': 'basketCreated',
    'ReserveStock': 'inventoryConfirmed',
    'AddressReachability': 'inventoryConfirmed',
    'ComplianceValidation': 'inventoryConfirmed',
    'AntifraudCheck': 'paymentCompleted',
    'InitiatePayment': 'paymentCompleted',
    'AwaitPaymentCallback': 'paymentCompleted',
    'ConfirmOrder': 'omsHandoff',
    'HandoffToOms': 'omsHandoff',
  }

  // Determine completed phases from saga steps
  const completedPhases = new Set<string>()
  steps.forEach((s: any) => {
    if (s.status === 'SUCCESS' || s.status === 'COMPLETED') {
      const phase = stepToPhase[s.stepName]
      if (phase) completedPhases.add(phase)
    }
  })

  // Also mark phases based on order status
  if (order.status === 'PAID' || order.status === 'SHIPPED' || order.status === 'DELIVERED') {
    completedPhases.add('basketCreated')
    completedPhases.add('inventoryConfirmed')
    completedPhases.add('paymentCompleted')
  }
  if (order.status === 'SHIPPED' || order.status === 'DELIVERED') {
    completedPhases.add('omsHandoff')
    completedPhases.add('fulfillmentStarted')
    completedPhases.add('shipped')
  }
  if (order.status === 'DELIVERED') {
    completedPhases.add('delivered')
  }

  // Determine current phase
  let currentPhase = 'basketCreated'
  for (const phase of phases) {
    if (!completedPhases.has(phase.key)) {
      currentPhase = phase.key
      break
    }
  }
  if (order.status === 'CANCELLED') currentPhase = 'cancelled'

  return (
    <div className="py-4">
      <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.businessLifecycle')}</h3>
      <div className="flex items-center gap-1 overflow-x-auto pb-2">
        {phases.map((phase, idx) => {
          const isCompleted = completedPhases.has(phase.key)
          const isCurrent = phase.key === currentPhase
          const Icon = phase.icon
          return (
            <div key={phase.key} className="flex items-center">
              <div className={`flex flex-col items-center min-w-[90px] ${isCompleted || isCurrent ? 'opacity-100' : 'opacity-40'}`}>
                <div className={`w-8 h-8 rounded-full flex items-center justify-center ${
                  isCurrent ? 'bg-primary-600 text-white ring-2 ring-primary-200' :
                  isCompleted ? 'bg-emerald-100 text-emerald-700' : 'bg-slate-100 text-slate-400'
                }`}>
                  <Icon className="w-4 h-4" />
                </div>
                <span className={`text-xs mt-1 font-medium text-center leading-tight ${isCurrent ? 'text-primary-700' : 'text-slate-500'}`}>{phase.label}</span>
                <span className="text-[10px] text-slate-400">{phase.system}</span>
              </div>
              {idx < phases.length - 1 && (
                <div className={`w-6 h-0.5 mx-1 ${isCompleted ? 'bg-emerald-400' : 'bg-slate-200'}`} />
              )}
            </div>
          )
        })}
      </div>
    </div>
  )
}

export default function OrderDetail() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const pathParts = window.location.pathname.split('/')
  const id = pathParts[pathParts.length - 1]
  const qc = useQueryClient()
  const canHandle = usePermission('oc:order:handle')

  const { data: order, isLoading } = useQuery({
    queryKey: ['order', id],
    queryFn: () => orderApi.get(Number(id)),
  })

  const { data: sagasRes } = useQuery({
    queryKey: ['sagas-by-order', order?.orderNo],
    queryFn: () => sagaApi.getByOrder(order!.orderNo),
    enabled: !!order?.orderNo,
  })
  const sagas = sagasRes?.data || []

  const { data: sagaDetail } = useQuery({
    queryKey: ['saga-detail', sagas?.[0]?.id],
    queryFn: () => sagaApi.get(sagas![0].id),
    enabled: !!sagas?.[0]?.id,
  })

  const { data: sagaTimeline } = useQuery({
    queryKey: ['saga-timeline', sagas?.[0]?.id],
    queryFn: () => sagaApi.timeline(sagas![0].id),
    enabled: !!sagas?.[0]?.id && !!sagas?.[0]?.orchestratorSagaId,
  })

  const startSagaMut = useMutation({
    mutationFn: () => sagaApi.start(Number(id)),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['sagas-by-order'] })
      qc.invalidateQueries({ queryKey: ['order', id] })
      toast.success(t('common.sagaStarted'))
    },
    onError: (e: any) => toast.error(e.response?.data?.message || t('common.failedToStartSaga')),
  })

  const confirmMut = useMutation({
    mutationFn: () => orderApi.confirm(Number(id)),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['order', id] }); toast.success(t('common.orderConfirmed')) },
  })

  const cancelMut = useMutation({
    mutationFn: (reason: string) => orderApi.cancel(Number(id), reason),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['order', id] }); toast.success(t('common.orderCancelled')) },
  })

  if (isLoading) return <div className="text-sm text-slate-500">{t('common.loading')}</div>
  if (!order) return <div className="text-sm text-slate-500">{t('oc.orderNotFound')}</div>

  const items = (order as any).items || []
  const history = (order as any).history || []
  const saga = sagas?.[0]
  const steps = sagaDetail?.steps || []

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-3">
        <Button size="sm" variant="ghost" onClick={() => navigate('/oc/orders')}>
          <ArrowLeft className="w-4 h-4 mr-1" /> {t('common.back')}
        </Button>
        <h1 className="text-xl font-bold text-slate-800">{t('oc.orderDetailTitle', { orderNo: order.orderNo })}</h1>
        <Badge tone={order.status === 'CANCELLED' ? 'danger' : order.status === 'PAID' ? 'success' : order.status === 'RISK_REVIEW' ? 'warning' : 'info'}>
          {order.status}
        </Badge>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        <div className="lg:col-span-2 space-y-6">
          <Card>
            <StatusTimeline status={order.status} history={history} />
          </Card>

          <Card>
            <BusinessLifecycleTimeline order={order} steps={steps} />
          </Card>

          {saga && (
            <Card>
              <SagaTimeline saga={saga} steps={steps} timeline={sagaTimeline?.data} />
            </Card>
          )}

          <Card>
            <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('oc.orderItems')}</h3>
            <table className="w-full text-sm">
              <thead className="bg-slate-50">
                <tr>
                  <th className="text-left px-3 py-2 font-medium text-slate-600">{t('oc.sku')}</th>
                  <th className="text-left px-3 py-2 font-medium text-slate-600">{t('oc.name')}</th>
                  <th className="text-right px-3 py-2 font-medium text-slate-600">{t('oc.qty')}</th>
                  <th className="text-right px-3 py-2 font-medium text-slate-600">{t('oc.unitPrice')}</th>
                  <th className="text-right px-3 py-2 font-medium text-slate-600">{t('oc.lineTotal')}</th>
                </tr>
              </thead>
              <tbody>
                {items.map((item: any) => (
                  <tr key={item.id} className="border-t border-slate-100">
                    <td className="px-3 py-2 text-slate-600">{item.sku}</td>
                    <td className="px-3 py-2 text-slate-800">{item.name}</td>
                    <td className="px-3 py-2 text-right text-slate-600">{item.quantity}</td>
                    <td className="px-3 py-2 text-right text-slate-600">{item.unitPrice} {item.currency}</td>
                    <td className="px-3 py-2 text-right font-medium text-slate-800">{item.lineTotal} {item.currency}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>

          {/* Related Payments */}
          {order.payments && order.payments.length > 0 && (
            <Card>
              <h3 className="text-sm font-semibold text-slate-700 mb-3 flex items-center gap-2">
                <CreditCard className="w-4 h-4 text-slate-500" /> {t('oc.relatedPayments') || '关联支付记录'}
              </h3>
              <div className="space-y-3">
                {order.payments.map((p: any) => (
                  <div key={p.id} className="flex items-center justify-between p-3 border border-slate-200 rounded-lg">
                    <div className="space-y-1">
                      <div className="flex items-center gap-2">
                        <span className="font-medium text-sm">{p.paymentNo}</span>
                        <Badge tone={p.status === 'PAID' || p.status === 'SUCCESS' ? 'success' : p.status === 'FAILED' ? 'danger' : 'warning'} size="sm">{p.status}</Badge>
                      </div>
                      <div className="text-xs text-slate-500">
                        {p.paymentMethod && <span>{p.paymentMethod} · </span>}
                        <span className="font-medium">{p.amount} {p.currency}</span>
                        {p.paidAt && <span> · {t('oc.paidAt')}: {p.paidAt.replace('T', ' ')}</span>}
                      </div>
                    </div>
                  </div>
                ))}
              </div>
            </Card>
          )}

          {/* Related Risk Reviews */}
          {order.riskReviews && order.riskReviews.length > 0 && (
            <Card>
              <h3 className="text-sm font-semibold text-slate-700 mb-3 flex items-center gap-2">
                <ShieldCheck className="w-4 h-4 text-slate-500" /> {t('oc.relatedRiskReviews') || '关联风控记录'}
              </h3>
              <div className="space-y-3">
                {order.riskReviews.map((r: any, idx: number) => (
                  <div key={idx} className="flex items-center justify-between p-3 border border-slate-200 rounded-lg">
                    <div className="space-y-1">
                      <div className="flex items-center gap-2">
                        <span className="font-medium text-sm">{r.orderNo}</span>
                        <Badge tone={r.riskDecision?.includes('APPROVED') || r.riskDecision === 'PASS' ? 'success' : r.riskDecision?.includes('REJECT') ? 'danger' : 'warning'} size="sm">{r.riskDecision}</Badge>
                      </div>
                      <div className="text-xs text-slate-500">
                        <span className="font-medium">{r.totalAmount} {r.currency}</span>
                        {r.createdAt && <span> · {t('oc.reviewAt')}: {r.createdAt.replace('T', ' ')}</span>}
                      </div>
                    </div>
                  </div>
                ))}
              </div>
            </Card>
          )}
        </div>

        <div className="space-y-6">
          {/* Base Order Info */}
          <Card>
            <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('oc.orderInfo')}</h3>
            <div className="space-y-2 text-sm">
              <div className="flex justify-between"><span className="text-slate-500">{t('oc.orderNo')}</span><span className="text-slate-800 font-medium">{order.orderNo}</span></div>
              {order.externalOrderNumber && <div className="flex justify-between"><span className="text-slate-500">{t('oc.externalOrderNo')}</span><span className="text-slate-800">{order.externalOrderNumber}</span></div>}
              <div className="flex justify-between"><span className="text-slate-500">{t('oc.channel')}</span><span className="text-slate-800">{order.channel || '—'}</span></div>
              <div className="flex justify-between"><span className="text-slate-500">{t('oc.status')}</span><Badge tone={order.status === 'CANCELLED' ? 'danger' : order.status === 'PAID' ? 'success' : order.status === 'RISK_REVIEW' ? 'warning' : 'info'}>{order.status}</Badge></div>
              <div className="flex justify-between"><span className="text-slate-500">{t('oc.sourceSystem')}</span><span className="text-slate-800">{order.sourceSystem || '—'}</span></div>
              <div className="flex justify-between"><span className="text-slate-500">{t('oc.totalAmount')}</span><span className="text-slate-800 font-medium">{order.totalAmount} {order.currency}</span></div>
              <div className="flex justify-between"><span className="text-slate-500">{t('oc.createdAtLabel')}</span><span className="text-slate-800">{order.createdAt?.replace('T', ' ')}</span></div>
              {order.payExpireAt && <div className="flex justify-between"><span className="text-slate-500">{t('oc.payExpireAt')}</span><span className="text-amber-600">{order.payExpireAt.replace('T', ' ')}</span></div>}
              {order.orderType && (
                <div className="flex justify-between items-center">
                  <span className="text-slate-500">{t('oc.orderType')}</span>
                  <Badge tone={order.orderType === 'PRE_SALE' ? 'warning' : 'default'} className="text-xs">{order.orderType}</Badge>
                </div>
              )}
            </div>
          </Card>

          {/* Pre-sale Info */}
          {order.orderType === 'PRE_SALE' && (
            <Card>
              <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('oc.preSaleInfo')}</h3>
              <div className="space-y-2 text-sm">
                {order.depositAmount != null && (
                  <div className="flex justify-between">
                    <span className="text-slate-500">{t('oc.depositAmount')}</span>
                    <span className="text-slate-800 font-medium">{order.depositAmount} {order.currency}</span>
                  </div>
                )}
                {order.depositPaid != null && (
                  <div className="flex justify-between items-center">
                    <span className="text-slate-500">{t('oc.depositPaid')}</span>
                    <Badge tone={order.depositPaid ? 'success' : 'warning'} className="text-xs">{order.depositPaid ? t('oc.yes') : t('oc.no')}</Badge>
                  </div>
                )}
                {order.finalAmount != null && (
                  <div className="flex justify-between">
                    <span className="text-slate-500">{t('oc.finalAmount')}</span>
                    <span className="text-slate-800 font-medium">{order.finalAmount} {order.currency}</span>
                  </div>
                )}
                {order.finalPaid != null && (
                  <div className="flex justify-between items-center">
                    <span className="text-slate-500">{t('oc.finalPaid')}</span>
                    <Badge tone={order.finalPaid ? 'success' : 'warning'} className="text-xs">{order.finalPaid ? t('oc.yes') : t('oc.no')}</Badge>
                  </div>
                )}
                {order.depositDueAt && <div className="flex justify-between"><span className="text-slate-500">{t('oc.depositDueAt')}</span><span className="text-amber-600">{order.depositDueAt.replace('T', ' ')}</span></div>}
                {order.finalDueAt && <div className="flex justify-between"><span className="text-slate-500">{t('oc.finalDueAt')}</span><span className="text-amber-600">{order.finalDueAt.replace('T', ' ')}</span></div>}
                {order.appliedCampaignNo && <div className="flex justify-between"><span className="text-slate-500">{t('oc.appliedCampaignNo')}</span><span className="text-slate-800 font-mono text-xs">{order.appliedCampaignNo}</span></div>}
              </div>
            </Card>
          )}

          {/* Customer & Store */}
          <Card>
            <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('oc.customerStoreInfo')}</h3>
            <div className="space-y-2 text-sm">
              <div className="flex justify-between"><span className="text-slate-500">{t('oc.customerId')}</span><span className="text-slate-800">{order.customerId}</span></div>
              {order.customerExternalId && <div className="flex justify-between"><span className="text-slate-500">{t('oc.customerExternalId')}</span><span className="text-slate-800 text-xs">{order.customerExternalId}</span></div>}
              {order.salesRepLegacyId && <div className="flex justify-between"><span className="text-slate-500">{t('oc.salesRepLegacyId')}</span><span className="text-slate-800 text-xs">{order.salesRepLegacyId}</span></div>}
              {order.storeCode && <div className="flex justify-between"><span className="text-slate-500">{t('oc.storeCode')}</span><span className="text-slate-800 font-mono text-xs">{order.storeCode}</span></div>}
              {order.boutiqueCode && <div className="flex justify-between"><span className="text-slate-500">{t('oc.boutiqueCode')}</span><span className="text-slate-800 font-mono text-xs">{order.boutiqueCode}</span></div>}
              {order.omsId && <div className="flex justify-between"><span className="text-slate-500">{t('oc.omsId')}</span><span className="text-slate-800 text-xs">{order.omsId}</span></div>}
              {order.legacyNumber && <div className="flex justify-between"><span className="text-slate-500">{t('oc.legacyNumber')}</span><span className="text-slate-800 text-xs">{order.legacyNumber}</span></div>}
              {order.previousOrderNumber && <div className="flex justify-between"><span className="text-slate-500">{t('oc.previousOrderNumber')}</span><span className="text-slate-800 text-xs">{order.previousOrderNumber}</span></div>}
            </div>
          </Card>

          {/* Risk Review */}
          {(order.riskDecision || order.riskReason || order.riskReviewer) && (
            <Card>
              <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('oc.riskReviewInfo')}</h3>
              <div className="space-y-2 text-sm">
                {order.riskDecision && (
                  <div className="flex justify-between items-center">
                    <span className="text-slate-500">{t('oc.riskDecision')}</span>
                    <Badge tone={order.riskDecision.includes('APPROVED') || order.riskDecision === 'PASS' ? 'success' : order.riskDecision.includes('REJECT') ? 'danger' : 'warning'}>
                      {order.riskDecision}
                    </Badge>
                  </div>
                )}
                {order.riskReviewer && <div className="flex justify-between"><span className="text-slate-500">{t('oc.riskReviewer')}</span><span className="text-slate-800">{order.riskReviewer}</span></div>}
                {order.riskReviewAt && <div className="flex justify-between"><span className="text-slate-500">{t('oc.riskReviewAt')}</span><span className="text-slate-800 text-xs">{order.riskReviewAt.replace('T', ' ')}</span></div>}
                {order.riskReason && <div className="text-xs text-red-600 bg-red-50 rounded px-2 py-1">{t('oc.riskReason')}: {order.riskReason}</div>}
              </div>
            </Card>
          )}

          {/* ECOM Decision */}
          {(order.ecomManagerDecision || order.ecomManagerComment) && (
            <Card>
              <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('oc.ecomDecisionInfo')}</h3>
              <div className="space-y-2 text-sm">
                {order.ecomManagerDecision && (
                  <div className="flex justify-between items-center">
                    <span className="text-slate-500">{t('oc.ecomManagerDecision')}</span>
                    <Badge tone={order.ecomManagerDecision.includes('Approved') ? 'success' : order.ecomManagerDecision.includes('Rejected') ? 'danger' : 'warning'}>
                      {order.ecomManagerDecision}
                    </Badge>
                  </div>
                )}
                {order.ecomManagerComment && <div className="flex justify-between"><span className="text-slate-500">{t('oc.ecomManagerComment')}</span><span className="text-slate-800 text-xs">{order.ecomManagerComment}</span></div>}
              </div>
            </Card>
          )}

          {/* Delivery & Operations */}
          <Card>
            <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('oc.deliveryOpsInfo')}</h3>
            <div className="space-y-2 text-sm">
              {order.estimatedDeliveryDate && <div className="flex justify-between"><span className="text-slate-500">{t('oc.estimatedDeliveryDate')}</span><span className="text-slate-800">{order.estimatedDeliveryDate}</span></div>}
              {order.requestedDeliveryDate && <div className="flex justify-between"><span className="text-slate-500">{t('oc.requestedDeliveryDate')}</span><span className="text-slate-800">{order.requestedDeliveryDate}</span></div>}
              {order.blockPicking !== undefined && (
                <div className="flex justify-between items-center">
                  <span className="text-slate-500">{t('oc.blockPicking')}</span>
                  <Badge tone={order.blockPicking ? 'danger' : 'success'}>{order.blockPicking ? t('oc.yes') : t('oc.no')}</Badge>
                </div>
              )}
              {order.cancelReason && <div className="flex justify-between"><span className="text-slate-500">{t('oc.cancelReason')}</span><span className="text-red-600 text-xs">{order.cancelReason}</span></div>}
            </div>
          </Card>

          {canHandle && (
            <Card>
              <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('oc.actions')}</h3>
              <div className="space-y-2">
                {order.status === 'DRAFT' && (
                  <Button size="sm" className="w-full" onClick={() => confirmMut.mutate()} disabled={confirmMut.isPending}>
                    <CheckCircle className="w-3.5 h-3.5 mr-1" /> {t('oc.confirmOrder')}
                  </Button>
                )}
                {order.status === 'CONFIRMED' && !saga && (
                  <Button size="sm" className="w-full" onClick={() => startSagaMut.mutate()} disabled={startSagaMut.isPending}>
                    <Play className="w-3.5 h-3.5 mr-1" /> {t('oc.startCheckoutSaga')}
                  </Button>
                )}
                {order.status === 'PENDING_PAYMENT' && (
                  <Button size="sm" className="w-full" onClick={() => confirmMut.mutate()} disabled={confirmMut.isPending}>
                    <CheckCircle className="w-3.5 h-3.5 mr-1" /> {t('oc.confirmPayment')}
                  </Button>
                )}
                {order.status === 'WAITING_CALLBACK' && saga && (
                  <Button size="sm" variant="secondary" className="w-full" onClick={() => {
                    sagaApi.paymentCallback(order.orderNo, 'SUCCESS').then(() => {
                      qc.invalidateQueries({ queryKey: ['sagas-by-order'] })
                      qc.invalidateQueries({ queryKey: ['order', id] })
                      toast.success(t('common.paymentCallbackSimulated'))
                    })
                  }}>
                    <RefreshCw className="w-3.5 h-3.5 mr-1" /> {t('oc.simulatePaymentSuccess')}
                  </Button>
                )}
                {order.status === 'RISK_REVIEW' && (
                  <div className="space-y-2">
                    <Button size="sm" className="w-full" onClick={() => {
                      confirmDialog({ title: t('common.approveRiskReviewTitle'), content: t('common.approveRiskReviewContent'), onOk: () => {
                        riskReviewApi.decision(Number(id), 'APPROVE', 'Manual approval').then(() => {
                          qc.invalidateQueries({ queryKey: ['order', id] })
                          qc.invalidateQueries({ queryKey: ['sagas-by-order'] })
                          toast.success(t('common.riskReviewApproved'))
                        })
                      }})
                    }}>
                      <ShieldCheck className="w-3.5 h-3.5 mr-1" /> {t('oc.approve')}
                    </Button>
                    <Button size="sm" variant="ghost" className="w-full text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => {
                      confirmDialog({ title: t('common.rejectRiskReviewTitle'), content: t('common.rejectRiskReviewContent'), onOk: () => {
                        riskReviewApi.decision(Number(id), 'REJECT', 'Manual rejection').then(() => {
                          qc.invalidateQueries({ queryKey: ['order', id] })
                          qc.invalidateQueries({ queryKey: ['sagas-by-order'] })
                          toast.success(t('common.riskReviewRejected'))
                        })
                      }})
                    }}>
                      <ShieldX className="w-3.5 h-3.5 mr-1" /> {t('oc.reject')}
                    </Button>
                  </div>
                )}
                {order.status !== 'CANCELLED' && order.status !== 'DELIVERED' && order.status !== 'RISK_REVIEW' && (
                  <Button size="sm" variant="ghost" className="w-full text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => {
                    confirmDialog({ title: t('common.cancelOrderTitle'), content: t('common.cancelOrderContent', { orderNo: order.orderNo }), onOk: () => cancelMut.mutate('Manual cancellation'), okButtonProps: { danger: true } })
                  }}>
                    <XCircle className="w-3.5 h-3.5 mr-1" /> {t('oc.cancelOrder')}
                  </Button>
                )}
              </div>
            </Card>
          )}
        </div>
      </div>
    </div>
  )
}
