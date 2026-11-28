import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useParams, useNavigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { ArrowLeft, CheckCircle, XCircle, Play, ShieldCheck, ShieldX, RefreshCw } from 'lucide-react'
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

function SagaTimeline({ saga, steps }: { saga: any; steps: any[] }) {
  const { t } = useTranslation()
  if (!saga) return null

  const statusIcon = (step: any) => {
    if (step.stepType === 'COMPENSATION') return <RefreshCw className="w-4 h-4 text-blue-500" />
    if (step.status === 'SUCCESS') return <CheckCircle className="w-4 h-4 text-green-500" />
    if (step.status === 'FAILED') return <XCircle className="w-4 h-4 text-red-500" />
    return <div className="w-4 h-4 rounded-full border-2 border-slate-300" />
  }

  return (
    <div className="py-4">
      <div className="flex items-center justify-between mb-4">
        <h3 className="text-sm font-semibold text-slate-700">{t('oc.sagaExecutionChain')}</h3>
        <Badge tone={saga.status === 'COMPLETED' ? 'success' : saga.status === 'COMPENSATED' ? 'danger' : saga.status === 'PAUSED_REVIEW' ? 'warning' : 'info'}>
          {saga.status}
        </Badge>
      </div>
      <div className="relative pl-4 border-l-2 border-slate-200 space-y-4">
        {steps.map((step, idx) => (
          <div key={idx} className="relative">
            <div className="absolute -left-[21px] top-0 bg-white p-0.5">
              {statusIcon(step)}
            </div>
            <div className={`text-sm font-medium ${step.stepType === 'COMPENSATION' ? 'text-blue-600' : 'text-slate-700'}`}>
              {step.stepName} {step.stepType === 'COMPENSATION' && <span className="text-xs text-blue-500">({t('oc.compensation')})</span>}
            </div>
            <div className="text-xs text-slate-500 mt-0.5">
              {step.outputData || step.errorMessage || 'Processing...'}
            </div>
            <div className="text-xs text-slate-400 mt-0.5">
              {step.startedAt?.replace('T', ' ')} {step.completedAt && `→ ${step.completedAt.replace('T', ' ')}`}
            </div>
          </div>
        ))}
      </div>
    </div>
  )
}

export default function OrderDetail() {
  const { t } = useTranslation()
  const { id } = useParams<{ id: string }>()
  const navigate = useNavigate()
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

          {saga && (
            <Card>
              <SagaTimeline saga={saga} steps={steps} />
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
        </div>

        <div className="space-y-6">
          <Card>
            <h3 className="text-sm font-semibold text-slate-700 mb-3">{t('oc.orderInfo')}</h3>
            <div className="space-y-2 text-sm">
              <div className="flex justify-between"><span className="text-slate-500">{t('oc.customerId')}</span><span className="text-slate-800">{order.customerId}</span></div>
              <div className="flex justify-between"><span className="text-slate-500">{t('oc.totalAmount')}</span><span className="text-slate-800 font-medium">{order.totalAmount} {order.currency}</span></div>
              <div className="flex justify-between"><span className="text-slate-500">{t('oc.createdAtLabel')}</span><span className="text-slate-800">{order.createdAt?.replace('T', ' ')}</span></div>
              {(order as any).cancelReason && <div className="flex justify-between"><span className="text-slate-500">{t('oc.cancelReason')}</span><span className="text-red-600">{(order as any).cancelReason}</span></div>}
              {(order as any).riskDecision && (
                <div className="flex justify-between items-center">
                  <span className="text-slate-500">{t('oc.riskDecision')}</span>
                  <Badge tone={(order as any).riskDecision.includes('APPROVED') ? 'success' : (order as any).riskDecision.includes('REJECT') ? 'danger' : 'warning'}>
                    {(order as any).riskDecision}
                  </Badge>
                </div>
              )}
              {(order as any).riskReason && <div className="text-xs text-slate-500 mt-1">{t('oc.riskReason')}: {(order as any).riskReason}</div>}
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
