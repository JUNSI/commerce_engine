import { useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import {
  AlertTriangle,
  ArrowLeft,
  ArrowRight,
  CheckCircle,
  Check,
  ChevronDown,
  ChevronUp,
  Copy,
  CreditCard,
  FileText,
  Home,
  Loader2,
  Package,
  Play,
  RefreshCw,
  Send,
  ShieldAlert,
  ShieldCheck,
  ShoppingCart,
  Truck,
  Warehouse,
  XCircle,
} from 'lucide-react'
import { orderApi, sagaApi, commerceOrderApi, paymentIntentApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { useModuleAvailability } from '@/hooks/useModuleAvailability'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import { serviceDomainLabel } from '@/utils/serviceLabel'
import { toast } from '@/utils/toast'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import TextArea from '@/components/ui/TextArea'
import Tabs from '@/components/ui/Tabs'
import { StatusPill, canCancelOrder, isRiskActionable, statusMeta, useStatusLabel, useTx } from './tradeState'
import { isMarketplaceOrder, isPaidOrder } from './orderSource'
import RiskDecisionDialog from './RiskDecisionDialog'

const FLOW_KEYS = ['DRAFT', 'CONFIRMED', 'PENDING_PAYMENT', 'PAID', 'ALLOCATED', 'SHIPPED', 'DELIVERED', 'COMPLETED']
const STAGE_INDEX: Record<string, number> = {
  DRAFT: 0,
  CONFIRMED: 1,
  PENDING_PAYMENT: 2,
  WAITING_CALLBACK: 2,
  PAID: 3,
  ALLOCATED: 4,
  PARTIAL_SHIPPED: 5,
  SHIPPED: 5,
  DELIVERED: 6,
  COMPLETED: 7,
  FULFILLED: 7,
  RETURNING: 7,
  RETURNED: 7,
  EXCHANGING: 7,
}
const EXCEPTION_STATUSES = ['PENDING_REVIEW', 'RISK_REVIEW', 'RISK_UNAVAILABLE', 'CANCELLED', 'REJECTED']

function CopyButton({ value, label }: { value?: string; label: string }) {
  const { t } = useTranslation()
  if (!value) return null
  return (
    <button
      type="button"
      aria-label={`${t('common.copy')} ${label}`}
      title={`${t('common.copy')} ${label}`}
      className="inline-flex h-8 w-8 items-center justify-center rounded-md text-surface-muted hover:bg-surface-subtle hover:text-surface-ink"
      onClick={async (e) => {
        e.stopPropagation()
        try {
          await navigator.clipboard.writeText(value)
          toast.success(t('common.copied'))
        } catch {
          toast.error(t('common.copyFailed', { defaultValue: '复制失败' }))
        }
      }}
    >
      <Copy className="w-3.5 h-3.5" aria-hidden="true" />
    </button>
  )
}

function StatusTimeline({ status, history }: { status: string; history: any[] }) {
  const { t } = useTranslation()
  const tx = useTx()
  const statusLabel = useStatusLabel()
  const isException = EXCEPTION_STATUSES.includes(status)
  const stageIndex = isException ? -1 : (STAGE_INDEX[status] ?? -1)
  const currentFlowKey = FLOW_KEYS.find((key) => STAGE_INDEX[status] === FLOW_KEYS.indexOf(key))
  const isBranch = ['RETURNING', 'RETURNED', 'EXCHANGING'].includes(status)
  const knownStatus = !!statusMeta('order', status)

  return (
    <div className="space-y-4">
      <h3 className="text-sm font-semibold text-surface-ink">{t('oc.orderStatusFlow')}</h3>

      {status === 'CANCELLED' && (
        <div role="status" className="flex items-center gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-status-error">
          <XCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
          <span className="text-sm font-medium">{t('oc.orderCancelled')}</span>
        </div>
      )}
      {status === 'REJECTED' && (
        <div role="status" className="flex items-center gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-status-error">
          <XCircle className="w-4 h-4 shrink-0" aria-hidden="true" />
          <span className="text-sm font-medium">{tx('oc.orderRiskRejected')}</span>
        </div>
      )}
      {(status === 'PENDING_REVIEW' || status === 'RISK_REVIEW') && (
        <div role="status" className="flex items-center gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-status-warning">
          <ShieldAlert className="w-4 h-4 shrink-0" aria-hidden="true" />
          <span className="text-sm font-medium">
            {tx('oc.orderPendingRiskReviewHint')}
          </span>
        </div>
      )}
      {status === 'RISK_UNAVAILABLE' && (
        <div role="alert" className="flex items-start gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-status-error">
          <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
          <span className="text-sm font-medium">
            {tx('oc.orderRiskUnavailableHint')}
          </span>
        </div>
      )}
      {isBranch && (
        <div role="status" className="flex items-center gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-status-warning">
          <RefreshCw className="w-4 h-4 shrink-0" aria-hidden="true" />
          <span className="text-sm font-medium">{tx('oc.orderAfterSalesBranch')}{statusLabel('order', status)}</span>
        </div>
      )}
      {!knownStatus && (
        <div role="status" className="flex items-center gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-status-warning">
          <AlertTriangle className="w-4 h-4 shrink-0" aria-hidden="true" />
          <span className="text-sm font-medium">{tx('oc.orderUnknownStatusHint')}{status}</span>
        </div>
      )}

      <div className="overflow-x-auto pb-2">
        <div className="flex items-center gap-1 min-w-max">
          {FLOW_KEYS.map((key, idx) => {
            const stepIndex = STAGE_INDEX[key]
            const active = stageIndex >= 0 && stepIndex <= stageIndex
            const current = !isException && !isBranch && key === currentFlowKey
            return (
              <div key={key} className="flex items-center">
                <div className={`flex flex-col items-center min-w-[86px] ${active || current ? 'opacity-100' : 'opacity-60'}`}>
                  <div
                    className={`w-8 h-8 rounded-full flex items-center justify-center text-xs font-bold border ${
                      current
                        ? 'bg-primary-700 text-white border-primary-600 ring-2 ring-primary-300'
                        : active
                          ? 'bg-status-success-bg text-status-success border-status-success-border'
                          : 'bg-surface-subtle text-surface-muted border-surface-border'
                    }`}
                  >
                    {active && !current ? <Check className="w-4 h-4" aria-hidden="true" /> : idx + 1}
                  </div>
                  <span className={`text-xs mt-1 font-medium text-center leading-tight ${current ? 'text-status-info' : active ? 'text-surface-ink' : 'text-surface-muted'}`}>
                    {statusLabel('order', key)}
                  </span>
                </div>
                {idx < FLOW_KEYS.length - 1 && (
                  <div className={`w-7 h-0.5 mx-1 ${stageIndex > stepIndex && !isException ? 'bg-status-success' : 'bg-surface-border'}`} />
                )}
              </div>
            )
          })}
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
        <span>{tx('oc.currentStatus')}:</span>
        <StatusPill category="order" status={status} size="sm" />
      </div>

      {history && history.length > 0 && (
        <div className="space-y-2 border-t border-surface-border pt-3">
          <h4 className="text-xs font-semibold text-surface-muted uppercase tracking-wider">{t('oc.statusChangeHistory')}</h4>
          {history.map((h: any, idx: number) => (
            <div key={h.id ?? idx} className="flex flex-wrap items-center gap-2 text-sm">
              <span className="text-surface-muted text-xs">{formatDateTime(h.createdAt)}</span>
              <div className="flex items-center gap-1">
                {h.fromStatus ? <StatusPill category="order" status={h.fromStatus} size="sm" /> : <span className="text-xs text-surface-muted">—</span>}
                <ArrowRight className="w-3 h-3 text-surface-muted" aria-hidden="true" />
                <StatusPill category="order" status={h.toStatus} size="sm" />
              </div>
              {h.changedBy && <span className="text-surface-secondary">{h.changedBy}</span>}
              {h.reason && <span className="text-surface-muted">({h.reason})</span>}
            </div>
          ))}
        </div>
      )}
    </div>
  )
}

function BusinessLifecycleTimeline({ order, steps }: { order: any; steps: any[] }) {
  const { t } = useTranslation()
  const tx = useTx()

  const phases = [
    { key: 'basketCreated', label: t('oc.phaseBasketCreated'), icon: ShoppingCart, system: 'CE-Cart', integrated: true },
    { key: 'inventoryConfirmed', label: t('oc.phaseInventoryConfirmed'), icon: Package, system: 'CE-Inventory', integrated: true },
    { key: 'riskChecked', label: tx('oc.phaseRiskChecked'), icon: ShieldAlert, system: 'CE-Risk', integrated: true },
    { key: 'paymentCompleted', label: t('oc.phasePaymentCompleted'), icon: CreditCard, system: 'CE-Payment', integrated: true },
    { key: 'invoiceIssued', label: t('oc.phaseInvoiceIssued'), icon: FileText, system: 'CE-Fapiao', integrated: false },
    { key: 'omsHandoff', label: t('oc.phaseOmsHandoff'), icon: Truck, system: 'OMS', integrated: true },
    { key: 'fulfillmentStarted', label: t('oc.phaseFulfillmentStarted'), icon: Warehouse, system: 'OMS', integrated: true },
    { key: 'shipped', label: t('oc.phaseShipped'), icon: Send, system: 'CE-Logistics', integrated: true },
    { key: 'delivered', label: t('oc.phaseDelivered'), icon: Home, system: 'CE-Logistics', integrated: true },
  ]

  // Never map AntifraudCheck to payment completion: risk and payment are distinct business facts.
  const stepToPhase: Record<string, string> = {
    CreateCart: 'basketCreated',
    ReserveStock: 'inventoryConfirmed',
    AddressReachability: 'inventoryConfirmed',
    ComplianceValidation: 'inventoryConfirmed',
    AntifraudCheck: 'riskChecked',
    InitiatePayment: 'paymentCompleted',
    AwaitPaymentCallback: 'paymentCompleted',
    ConfirmOrder: 'omsHandoff',
    HandoffToOms: 'omsHandoff',
    Allocate: 'fulfillmentStarted',
    AllocateInventory: 'fulfillmentStarted',
    Ship: 'shipped',
    CreateShipment: 'shipped',
    Deliver: 'delivered',
  }

  const completedPhases = new Set<string>()
  steps.forEach((s: any) => {
    if (s.status === 'SUCCESS' || s.status === 'COMPLETED') {
      const phase = stepToPhase[s.stepName]
      if (phase) completedPhases.add(phase)
    }
  })

  const st = order.status
  const paidPlus = ['PAID', 'ALLOCATED', 'PARTIAL_SHIPPED', 'SHIPPED', 'DELIVERED', 'COMPLETED', 'FULFILLED', 'RETURNING', 'RETURNED', 'EXCHANGING'].includes(st)
  if (paidPlus) {
    completedPhases.add('basketCreated')
    completedPhases.add('inventoryConfirmed')
    completedPhases.add('riskChecked')
    completedPhases.add('paymentCompleted')
  }
  if (['ALLOCATED', 'PARTIAL_SHIPPED', 'SHIPPED', 'DELIVERED', 'COMPLETED', 'FULFILLED', 'RETURNING', 'RETURNED', 'EXCHANGING'].includes(st)) {
    completedPhases.add('omsHandoff')
    completedPhases.add('fulfillmentStarted')
  }
  if (['PARTIAL_SHIPPED', 'SHIPPED', 'DELIVERED', 'COMPLETED', 'FULFILLED', 'RETURNING', 'RETURNED', 'EXCHANGING'].includes(st)) {
    completedPhases.add('shipped')
  }
  if (['DELIVERED', 'COMPLETED', 'FULFILLED', 'RETURNED'].includes(st)) {
    completedPhases.add('delivered')
  }
  // Invoice integration is explicitly not wired yet: never infer completion from order status.
  completedPhases.delete('invoiceIssued')

  const activePhases = phases.filter((p) => p.integrated)
  const currentPhase = activePhases.find((p) => !completedPhases.has(p.key))?.key
  const terminalException = ['CANCELLED', 'REJECTED', 'RISK_UNAVAILABLE', 'PENDING_REVIEW', 'RISK_REVIEW'].includes(st)

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-sm font-semibold text-surface-ink">{t('oc.businessLifecycle')}</h3>
        {terminalException && <StatusPill category="order" status={st} size="sm" />}
      </div>
      <div className="overflow-x-auto pb-2">
        <div className="flex items-center gap-1 min-w-max">
          {phases.map((phase, idx) => {
            const isCompleted = completedPhases.has(phase.key)
            const isCurrent = !terminalException && phase.key === currentPhase
            const Icon = phase.icon
            return (
              <div key={phase.key} className="flex items-center">
                <div className={`flex flex-col items-center min-w-[96px] ${isCompleted || isCurrent ? 'opacity-100' : 'opacity-70'}`}>
                  <div
                    className={`w-8 h-8 rounded-full flex items-center justify-center border ${
                      !phase.integrated
                        ? 'border-dashed border-surface-border-strong bg-surface-subtle text-surface-muted'
                        : isCurrent
                          ? 'bg-primary-700 text-white border-primary-600 ring-2 ring-primary-300'
                          : isCompleted
                            ? 'bg-status-success-bg text-status-success border-status-success-border'
                            : 'bg-surface-subtle text-surface-muted border-surface-border'
                    }`}
                  >
                    <Icon className="w-4 h-4" aria-hidden="true" />
                  </div>
                  <span className={`text-xs mt-1 font-medium text-center leading-tight ${isCurrent ? 'text-status-info' : 'text-surface-secondary'}`}>
                    {phase.label}
                  </span>
                  <span className="text-xs text-surface-muted">{phase.system}</span>
                  {!phase.integrated && (
                    <span className="text-xs text-surface-muted mt-0.5">{tx('oc.phaseNotIntegrated')}</span>
                  )}
                </div>
                {idx < phases.length - 1 && (
                  <div className={`w-6 h-0.5 mx-1 ${isCompleted ? 'bg-status-success' : 'bg-surface-border'}`} />
                )}
              </div>
            )
          })}
        </div>
      </div>
    </div>
  )
}

function SagaTimeline({ saga, steps, timeline }: { saga: any; steps: any[]; timeline?: any }) {
  const { t } = useTranslation()
  const tx = useTx()
  const [expandedStep, setExpandedStep] = useState<number | null>(null)
  if (!saga) return null

  const stepLabel = (s?: string) => {
    if (s === 'SUCCESS' || s === 'COMPLETED') return tx('oc.stepSuccess')
    if (s === 'FAILED') return tx('oc.stepFailed')
    if (s === 'PENDING') return tx('oc.stepPending')
    return tx('oc.stepUnknown')
  }

  const displaySteps = timeline?.events
    ? timeline.events.map((ev: any) => ({
        stepName: ev.stepName || ev.type || '—',
        status: ev.status || 'UNKNOWN',
        startedAt: ev.timestamp,
        completedAt: ev.timestamp,
        errorMessage: ev.description,
        stepType: ev.type === 'COMPENSATION' ? 'COMPENSATION' : undefined,
      }))
    : steps.map((s: any) => ({ ...s, status: s.status || 'UNKNOWN' }))

  const statusIcon = (step: any) => {
    if (step.stepType === 'COMPENSATION') return <RefreshCw className="w-5 h-5 text-status-info" aria-hidden="true" />
    if (step.status === 'SUCCESS' || step.status === 'COMPLETED') return <CheckCircle className="w-5 h-5 text-status-success" aria-hidden="true" />
    if (step.status === 'FAILED') return <XCircle className="w-5 h-5 text-status-error" aria-hidden="true" />
    if (step.status === 'PENDING') return <Loader2 className="w-5 h-5 text-status-info animate-spin" aria-hidden="true" />
    return <AlertTriangle className="w-5 h-5 text-status-warning" aria-hidden="true" />
  }

  const stepCardClass = (step: any) => {
    if (step.stepType === 'COMPENSATION') return 'border-status-info-border bg-status-info-bg'
    if (step.status === 'FAILED') return 'border-status-error-border bg-status-error-bg'
    if (step.status === 'PENDING') return 'border-status-warning-border bg-status-warning-bg'
    if (step.status === 'SUCCESS' || step.status === 'COMPLETED') return 'border-status-success-border bg-status-success-bg'
    return 'border-surface-border bg-surface-subtle'
  }

  const formatJson = (data?: string) => {
    if (!data) return null
    try {
      return JSON.stringify(JSON.parse(data), null, 2)
    } catch {
      return data
    }
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-sm font-semibold text-surface-ink">{t('oc.sagaExecutionChain')}</h3>
        <div className="flex flex-wrap items-center gap-2">
          {timeline && (
            <Badge tone="default" size="sm">{tx('oc.orchestratorTimeline')}</Badge>
          )}
          <StatusPill category="saga" status={saga.status} size="sm" />
        </div>
      </div>

      <div className="overflow-x-auto pb-2">
        <div className="flex items-start gap-3 min-w-max">
          {displaySteps.length === 0 && (
            <p className="text-xs text-surface-muted">{tx('oc.noSagaSteps')}</p>
          )}
          {displaySteps.map((step: any, idx: number) => (
            <div key={idx} className="flex items-start gap-3">
              <div className={`w-56 rounded-md border p-3 transition-shadow hover:shadow-md ${stepCardClass(step)}`}>
                <div className="flex items-center justify-between gap-2 mb-2">
                  <div className="flex items-center gap-2 min-w-0">
                    {statusIcon(step)}
                    <span className="text-sm font-semibold text-surface-ink truncate">{step.stepName}</span>
                  </div>
                  {step.stepType === 'COMPENSATION' && (
                    <Badge tone="default" size="sm">{t('oc.compensation')}</Badge>
                  )}
                </div>
                <div className="text-xs text-surface-muted mb-1">{stepLabel(step.status)}</div>
                <div className="text-xs text-surface-muted mb-2 space-y-0.5">
                  {step.startedAt && <div>{formatDateTime(step.startedAt)}</div>}
                  {step.completedAt && <div>{tx('oc.completedLabel')}: {formatDateTime(step.completedAt)}</div>}
                </div>
                {step.errorMessage && (
                  <div className="text-xs text-status-error bg-surface-card rounded px-2 py-1 mb-2 flex items-start gap-1 border border-status-error-border">
                    <AlertTriangle className="w-3 h-3 mt-0.5 shrink-0" aria-hidden="true" />
                    <span className="line-clamp-2">{step.errorMessage}</span>
                  </div>
                )}
                {(step.inputData || step.outputData) && (
                  <button
                    type="button"
                    onClick={() => setExpandedStep(expandedStep === idx ? null : idx)}
                    className="flex items-center gap-1 text-xs text-status-info font-medium mt-1"
                  >
                    {expandedStep === idx ? <ChevronUp className="w-3 h-3" aria-hidden="true" /> : <ChevronDown className="w-3 h-3" aria-hidden="true" />}
                    {expandedStep === idx ? t('oc.collapseData') : t('oc.viewDataFlow')}
                  </button>
                )}
                {expandedStep === idx && (
                  <div className="mt-2 space-y-2">
                    {step.inputData && (
                      <div>
                        <div className="text-xs font-semibold text-surface-muted uppercase tracking-wider mb-1">{t('oc.input')}</div>
                        <pre className="text-xs bg-surface-card border border-surface-border rounded p-2 overflow-x-auto text-surface-secondary">{formatJson(step.inputData)}</pre>
                      </div>
                    )}
                    {step.outputData && (
                      <div>
                        <div className="text-xs font-semibold text-surface-muted uppercase tracking-wider mb-1">{t('oc.output')}</div>
                        <pre className="text-xs bg-surface-card border border-surface-border rounded p-2 overflow-x-auto text-surface-secondary">{formatJson(step.outputData)}</pre>
                      </div>
                    )}
                  </div>
                )}
              </div>
              {idx < displaySteps.length - 1 && (
                <div className="flex items-center justify-center h-24">
                  <ArrowRight className="w-4 h-4 text-surface-muted" aria-hidden="true" />
                </div>
              )}
            </div>
          ))}
        </div>
      </div>
    </div>
  )
}

type OrderTabKey = 'overview' | 'items' | 'payments' | 'risk' | 'tracking'
type ActionKind = 'confirm' | 'cancel' | 'startSaga'

export default function OrderDetail() {
  const { t } = useTranslation()
  const tx = useTx()
  const navigate = useNavigate()
  const location = useLocation()
  const [searchParams, setSearchParams] = useSearchParams()
  const qc = useQueryClient()
  const canHandle = usePermission('oc:order:handle')
  const canRiskHandle = usePermission('oc:risk:handle')
  const { isModuleEnabled } = useModuleAvailability()
  const sagaModuleEnabled = isModuleEnabled('saga')

  const idMatch = location.pathname.match(/\/oc\/orders\/([^/]+)/)
  const id = decodeURIComponent(idMatch?.[1] || '')
  const fromState = (location.state as any)?.from as string | undefined
  const fromQuery = searchParams.get('from') || undefined

  const [actionState, setActionState] = useState<ActionKind | null>(null)
  const [actionReason, setActionReason] = useState('')
  const [actionError, setActionError] = useState<string | null>(null)
  const [riskDialogOpen, setRiskDialogOpen] = useState(false)

  const orderQuery = useQuery({
    queryKey: ['order', id],
    queryFn: async () => {
      if (/^\d+$/.test(id)) return orderApi.get(Number(id))
      try {
        const page = await orderApi.list({ page: 0, size: 100, search: id })
        const match = (page?.data || []).find((o: any) => String(o.orderNo || '').toLowerCase() === id.toLowerCase())
        if (match?.id) return orderApi.get(Number(match.id))
      } catch {
        // fall through to commerce runtime lookup by order number
      }
      try {
        const runtimeOrder = await commerceOrderApi.get(id)
        const runtimeId = runtimeOrder?.orderId ?? runtimeOrder?.id
        if (runtimeId != null) return orderApi.get(Number(runtimeId))
      } catch {
        // handled below
      }
      throw Object.assign(new Error('Order not found'), { response: { status: 404 } })
    },
    enabled: !!id,
    retry: false,
  })
  const order = orderQuery.data as any
  const orderNo: string | undefined = order?.orderNo

  const runtimeQuery = useQuery({
    queryKey: ['commerce-order', orderNo],
    queryFn: () => commerceOrderApi.get(String(orderNo)),
    enabled: !!orderNo,
    retry: false,
  })
  const runtime = runtimeQuery.data as any
  const runtimeItems: any[] = Array.isArray(runtime?.items) ? runtime.items : []

  const intentsQuery = useQuery({
    queryKey: ['payment-intents', orderNo],
    queryFn: () => paymentIntentApi.list({ orderNo: String(orderNo) }),
    enabled: !!orderNo,
    retry: false,
  })
  const intents = Array.isArray(intentsQuery.data) ? intentsQuery.data : []

  const sagasQuery = useQuery({
    queryKey: ['sagas-by-order', orderNo],
    queryFn: () => sagaApi.getByOrder(String(orderNo)),
    enabled: !!orderNo,
    retry: false,
  })
  const sagas = (sagasQuery.data as any)?.data || []
  const saga = sagas[0]

  const sagaDetailQuery = useQuery({
    queryKey: ['saga-detail', saga?.id],
    queryFn: () => sagaApi.get(saga.id),
    enabled: !!saga?.id,
    retry: false,
  })
  const steps = (sagaDetailQuery.data as any)?.steps || []

  const sagaTimelineQuery = useQuery({
    queryKey: ['saga-timeline', saga?.id],
    queryFn: () => sagaApi.timeline(saga.id),
    enabled: !!saga?.id && !!saga?.orchestratorSagaId,
    retry: false,
  })

  const confirmMut = useMutation({
    mutationFn: () => orderApi.confirm(Number(order?.id ?? id)),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['order', id] })
      qc.invalidateQueries({ queryKey: ['orders'] })
      toast.success(t('common.orderConfirmed'))
      setActionState(null)
      setActionError(null)
    },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'errors.unknown')
      setActionError(msg)
      toast.error(msg)
    },
  })

  const cancelMut = useMutation({
    mutationFn: (reason: string) => orderApi.cancel(Number(order?.id ?? id), reason),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['order', id] })
      qc.invalidateQueries({ queryKey: ['orders'] })
      toast.success(t('common.orderCancelled'))
      setActionState(null)
      setActionReason('')
      setActionError(null)
    },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'errors.unknown')
      setActionError(msg)
      toast.error(msg)
    },
  })

  const startSagaMut = useMutation({
    mutationFn: () => sagaApi.start(Number(order?.id ?? id)),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['sagas-by-order', orderNo] })
      qc.invalidateQueries({ queryKey: ['order', id] })
      toast.success(t('common.sagaStarted'))
      setActionState(null)
      setActionError(null)
    },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'errors.unknown')
      setActionError(msg)
      toast.error(msg)
    },
  })

  const orderData = order
  const items = orderData?.items || []
  const history = orderData?.history || []
  const legacyPayments = orderData?.payments || []
  const riskReviews = orderData?.riskReviews || []
  const status = String(orderData?.status || '')
  const riskDecision = orderData?.riskDecision || runtime?.riskDecision
  const riskReason = orderData?.riskReason || runtime?.riskReason
  const readOnlyOrder = isMarketplaceOrder(orderData)
  const paidOrder = isPaidOrder({ ...orderData, payments: legacyPayments })
  const channelLabel = (value?: string) => {
    if (!value) return '—'
    const normalized = String(value).trim().toLowerCase()
    const orderChannel = t(`oc.orderChannels.${normalized}`, { defaultValue: '' })
    if (orderChannel) return orderChannel
    const policyKey = `policy.channels.${normalized}`
    const translated = t(policyKey, { defaultValue: '' })
    return translated || value
  }
  const cancelInfo = useMemo(() => canCancelOrder({
    status,
    omsId: orderData?.omsId,
    channel: orderData?.channel,
    sourceSystem: orderData?.sourceSystem,
    channelGroup: orderData?.channelGroup,
    readOnly: orderData?.readOnly,
    paymentStatus: orderData?.paymentStatus,
    payments: legacyPayments,
  }), [status, orderData, legacyPayments])

  const tabParam = searchParams.get('tab')
  const validTabs: OrderTabKey[] = ['overview', 'items', 'payments', 'risk', 'tracking']
  const activeTab: OrderTabKey = validTabs.includes(tabParam as OrderTabKey) ? (tabParam as OrderTabKey) : 'overview'
  const setTab = (key: OrderTabKey) => {
    const next = new URLSearchParams(searchParams)
    if (key === 'overview') next.delete('tab')
    else next.set('tab', key)
    setSearchParams(next, { replace: true })
  }

  if (orderQuery.isLoading) {
    return (
      <div className="space-y-4">
        <PageState state="loading" compact />
      </div>
    )
  }
  if (orderQuery.isError || !orderData) {
    const err: any = orderQuery.error
    const statusCode = err?.response?.status
    if (statusCode === 403) {
      return <PageState state="forbidden" title={t('common.unauthorizedTitle')} description={apiErrorMessage(err, t)} />
    }
    if (statusCode === 404) {
      return (
        <div className="space-y-4">
          <PageState state="empty" title={t('oc.orderNotFound')} description={tx('oc.orderNotFoundDesc')} />
          <div className="flex justify-center">
            <Button variant="secondary" onClick={() => navigate('/commerce?tab=orders')}>{t('oc.backToOrders')}</Button>
          </div>
        </div>
      )
    }
    return (
      <PageState
        state="error"
        title={tx('oc.orderDetailLoadFailed')}
        description={apiErrorMessage(err, t)}
        onRetry={() => orderQuery.refetch()}
      />
    )
  }

  const handleBack = () => {
    const target = fromQuery || fromState
    if (target) navigate(target)
    else if (window.history.length > 1) navigate(-1)
    else navigate('/commerce?tab=orders')
  }

  const riskActionable = isRiskActionable(status)
  const riskDialogOrder = {
    id: Number(orderData.id ?? id),
    orderNo: orderData.orderNo,
    status,
    riskDecision,
    totalAmount: orderData.totalAmount,
    currency: orderData.currency,
    customerId: orderData.customerId,
    createdAt: orderData.createdAt,
  }

  const actionBusy = confirmMut.isPending || cancelMut.isPending || startSagaMut.isPending
  const actionTitle =
    actionState === 'confirm'
      ? tx('oc.confirmOrderTitle').replace('{{orderNo}}', orderData.orderNo)
      : actionState === 'cancel'
        ? t('common.cancelOrderTitle')
        : tx('oc.startSagaTitle').replace('{{orderNo}}', orderData.orderNo)
  const actionMessage =
    actionState === 'confirm'
      ? tx('oc.confirmOrderConfirmMessage')
      : actionState === 'cancel'
        ? t('common.cancelOrderContent', { orderNo: orderData.orderNo })
        : tx('oc.startSagaConfirmMessage')

  const handleActionConfirm = () => {
    if (actionState === 'confirm') {
      confirmMut.mutate()
    } else if (actionState === 'cancel') {
      if (!actionReason.trim()) {
        setActionError(tx('oc.cancelReasonRequired'))
        return
      }
      cancelMut.mutate(actionReason.trim())
    } else if (actionState === 'startSaga') {
      startSagaMut.mutate()
    }
  }

  const tabs: Array<{ key: OrderTabKey; label: string; count?: number }> = [
    { key: 'overview', label: tx('oc.overviewTab') },
    { key: 'items', label: tx('oc.itemsTab'), count: items.length },
    { key: 'payments', label: tx('oc.paymentsTab'), count: intents.length },
    { key: 'risk', label: tx('oc.riskTab') },
    { key: 'tracking', label: tx('oc.trackingTab'), count: sagas.length },
  ]

  const refRow = (label: string, value?: string | null) => (
    <div className="flex items-center justify-between gap-3 py-1.5 border-b border-surface-border/60 last:border-0">
      <span className="text-surface-muted text-xs">{label}</span>
      <span className="flex items-center gap-1 min-w-0">
        <span className="font-mono text-xs text-surface-ink break-all text-right">{value || '—'}</span>
        <CopyButton value={value || undefined} label={label} />
      </span>
    </div>
  )

  return (
    <div className="space-y-6">
      <PageHeader
        title={t('oc.orderDetailTitle', { orderNo: orderData.orderNo })}
        breadcrumb={`${t('menu.tradeManagement')} / ${t('menu.orderMgmt')}`}
        meta={
          <Button size="sm" variant="ghost" onClick={handleBack}>
            <ArrowLeft className="w-4 h-4" aria-hidden="true" />
            {t('common.back')}
          </Button>
        }
        actions={
          <>
            <StatusPill category="order" status={status} />
            {riskDecision && <StatusPill category="risk" status={riskDecision} />}
            {orderData.orderType && <Badge tone={orderData.orderType === 'PRE_SALE' ? 'warning' : 'default'} size="sm">{orderData.orderType === 'PRE_SALE' ? t('oc.preSale') : orderData.orderType}</Badge>}
            {orderData.omsId && (
              <Badge tone="default" size="sm">
                {tx('oc.omsAssigned')}
              </Badge>
            )}
            {readOnlyOrder && (
              <Badge tone="default" size="sm" title={t('oc.marketplaceReadOnlyDetail', { channel: channelLabel(orderData.channel) })}>
                {t('oc.marketplaceSynced')}
              </Badge>
            )}
          </>
        }
      />

      {readOnlyOrder && (
        <div
          role="status"
          className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs leading-relaxed text-status-info"
        >
          {t('oc.marketplaceReadOnlyDetail', { channel: channelLabel(orderData.channel) })}
        </div>
      )}

      <Tabs
        items={tabs}
        value={activeTab}
        onChange={setTab}
        ariaLabel={tx('oc.orderDetailTabs')}
        idPrefix="order-tab"
        controlsPrefix="order-panel"
      />

      {activeTab === 'overview' && (
        <div role="tabpanel" id="order-panel-overview" aria-labelledby="order-tab-overview" className="grid grid-cols-1 lg:grid-cols-3 gap-6">
          <div className="lg:col-span-2 space-y-6 min-w-0">
            <Card>
              <StatusTimeline status={status} history={history} />
            </Card>
            <Card>
              <BusinessLifecycleTimeline order={orderData} steps={steps} />
            </Card>
            <Card>
              <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
                <h3 className="text-sm font-semibold text-surface-ink">{tx('oc.tradeReferences')}</h3>
                <Button size="sm" variant="secondary" onClick={() => navigate('/commerce')}>
                  {tx('oc.openSalesWorkspace')}
                </Button>
              </div>
              {runtimeQuery.isLoading ? (
                <p className="text-xs text-surface-muted">{t('common.loading')}</p>
              ) : runtimeQuery.isError ? (
                <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
                  <span>{tx('oc.runtimeRefsUnavailable')}</span>
                  <Button size="sm" variant="secondary" onClick={() => runtimeQuery.refetch()}>{t('common.retry')}</Button>
                </div>
              ) : !runtime?.quoteNo && !runtime?.cartId && !runtime?.checkoutCartId ? (
                <p className="text-xs text-surface-muted">{tx('oc.noRuntimeRefs')}</p>
              ) : (
                <div className="grid grid-cols-1 md:grid-cols-2 gap-x-6">
                  <div>
                    {refRow(t('commerce.quoteNo'), runtime?.quoteNo)}
                    {refRow(t('commerce.basketId', { defaultValue: '购物篮' }), runtime?.cartId)}
                    {refRow(t('commerce.checkoutId'), runtime?.checkoutCartId)}
                    {refRow(tx('oc.priceSource'), runtime?.priceSource)}
                    {refRow(tx('oc.priceSourceVersion'), runtime?.priceSourceVersion)}
                  </div>
                  <div>
                    {refRow(tx('oc.policyRelease'), runtime?.policyReleaseId)}
                    {refRow(tx('oc.policyVersion'), runtime?.policyVersion)}
                    {refRow(tx('oc.policySource'), serviceDomainLabel(runtime?.policySource, t))}
                    {refRow(tx('oc.policyVerifiedAt'), formatDateTime(runtime?.policyVerifiedAt))}
                    {refRow(tx('oc.quoteHash'), runtime?.quoteContentHash)}
                  </div>
                </div>
              )}
            </Card>
          </div>

          <div className="space-y-6 min-w-0">
            <Card>
              <h3 className="text-sm font-semibold text-surface-ink mb-3">{t('oc.actions')}</h3>
              <div className="space-y-2">
                {!canHandle && (
                  <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
                    {tx('oc.orderReadOnlyHint')}
                  </div>
                )}
                {readOnlyOrder && (
                  <p className="text-xs text-surface-muted">{t('oc.marketplaceReadOnlyDetail', { channel: channelLabel(orderData.channel) })}</p>
                )}
                {canHandle && status === 'DRAFT' && !readOnlyOrder && !paidOrder && (
                  <Button size="sm" className="w-full" onClick={() => { setActionError(null); setActionState('confirm') }} disabled={actionBusy}>
                    <CheckCircle className="w-4 h-4" aria-hidden="true" />
                    {t('oc.confirmOrder')}
                  </Button>
                )}
                {canHandle && status === 'CONFIRMED' && !readOnlyOrder && !saga && sagaModuleEnabled && (
                  <Button size="sm" className="w-full" onClick={() => { setActionError(null); setActionState('startSaga') }} disabled={actionBusy}>
                    <Play className="w-4 h-4" aria-hidden="true" />
                    {t('oc.startCheckoutSaga')}
                  </Button>
                )}
                {status === 'CONFIRMED' && !readOnlyOrder && !saga && !sagaModuleEnabled && (
                  <div className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info space-y-2">
                    <p>{tx('oc.checkoutViaSalesHint')}</p>
                    <Button size="sm" variant="secondary" className="w-full" onClick={() => setTab('payments')}>
                      {tx('oc.viewPaymentIntents')}
                    </Button>
                  </div>
                )}
                {!readOnlyOrder && (status === 'PENDING_PAYMENT' || status === 'WAITING_CALLBACK') && (
                  <div className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info space-y-2">
                    <p>
                      {tx('oc.paymentDrivenByRuntime')}
                    </p>
                    <Button size="sm" variant="secondary" className="w-full" onClick={() => setTab('payments')}>
                      {tx('oc.viewPaymentIntents')}
                    </Button>
                  </div>
                )}
                {riskActionable && !readOnlyOrder && (
                  <Button
                    size="sm"
                    variant="secondary"
                    className="w-full"
                    onClick={() => {
                      if (canRiskHandle) setRiskDialogOpen(true)
                      else navigate(`/oc/risk-review?orderNo=${encodeURIComponent(orderData.orderNo)}`)
                    }}
                  >
                    <ShieldCheck className="w-4 h-4" aria-hidden="true" />
                    {canRiskHandle
                      ? tx('oc.openRiskDecision')
                      : tx('oc.openRiskWorkbench')}
                  </Button>
                )}
                {riskActionable && !readOnlyOrder && (
                  <Button
                    size="sm"
                    variant="ghost"
                    className="w-full"
                    onClick={() => navigate(`/oc/risk-review?orderNo=${encodeURIComponent(orderData.orderNo)}`)}
                  >
                    {tx('oc.openRiskWorkbench')}
                  </Button>
                )}

                {canHandle && !readOnlyOrder && !paidOrder && !['CANCELLED', 'DELIVERED', 'COMPLETED', 'FULFILLED', 'RETURNED', 'REJECTED'].includes(status) && (
                  cancelInfo.allowed ? (
                    <Button
                      size="sm"
                      variant="ghost"
                      className="w-full text-status-error hover:bg-status-error-bg"
                      onClick={() => {
                        setActionReason('')
                        setActionError(null)
                        setActionState('cancel')
                      }}
                      disabled={actionBusy}
                    >
                      <XCircle className="w-4 h-4" aria-hidden="true" />
                      {t('oc.cancelOrder')}
                    </Button>
                  ) : (
                    <div className="space-y-1">
                      <Button size="sm" variant="ghost" className="w-full" disabled title={tx('oc.cancelUnavailable')}>
                        <XCircle className="w-4 h-4" aria-hidden="true" />
                        {t('oc.cancelOrder')}
                      </Button>
                      <p className="text-xs text-surface-muted">
                        {t(cancelInfo.reasonKey || 'oc.cancelReasons.unavailable')}
                      </p>
                    </div>
                  )
                )}
              </div>
            </Card>

            <Card>
              <h3 className="text-sm font-semibold text-surface-ink mb-3">{t('oc.orderInfo')}</h3>
              <div className="space-y-2 text-sm">
                <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.orderNo')}</span><span className="font-mono text-xs text-surface-ink break-all text-right">{orderData.orderNo}</span></div>
                {orderData.externalOrderNumber && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.externalOrderNo')}</span><span className="text-surface-ink break-all text-right">{orderData.externalOrderNumber}</span></div>}
                <div className="flex justify-between items-center gap-3">
                  <span className="text-surface-muted">{t('oc.channel')}</span>
                  <span className="flex items-center gap-1.5 text-surface-ink">
                    {channelLabel(orderData.channel)}
                    {readOnlyOrder && <Badge tone="default" size="sm">{t('oc.marketplaceSynced')}</Badge>}
                  </span>
                </div>
                <div className="flex justify-between items-center gap-3"><span className="text-surface-muted">{t('oc.status')}</span><StatusPill category="order" status={status} size="sm" /></div>
                {orderData.paymentStatus && <div className="flex justify-between items-center gap-3"><span className="text-surface-muted">{tx('oc.legacyPaymentStatus')}</span><StatusPill category="payment" status={orderData.paymentStatus} size="sm" /></div>}
                <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.sourceSystem')}</span><span className="text-surface-ink" title={orderData.sourceSystem || undefined}>{serviceDomainLabel(orderData.sourceSystem, t)}</span></div>
                <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.totalAmount')}</span><span className="font-medium text-surface-ink">{formatMoney(orderData.totalAmount, orderData.currency)}</span></div>
                <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.createdAtLabel')}</span><span className="text-surface-ink text-xs">{formatDateTime(orderData.createdAt)}</span></div>
                {orderData.payExpireAt && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.payExpireAt')}</span><span className="text-status-warning text-xs">{formatDateTime(orderData.payExpireAt)}</span></div>}
              </div>
            </Card>

            {orderData.orderType === 'PRE_SALE' && (
              <Card>
                <h3 className="text-sm font-semibold text-surface-ink mb-3">{t('oc.preSaleInfo')}</h3>
                <div className="space-y-2 text-sm">
                  {orderData.depositAmount != null && (
                    <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.depositAmount')}</span><span className="text-surface-ink">{formatMoney(orderData.depositAmount, orderData.currency)}</span></div>
                  )}
                  {orderData.depositPaid != null && (
                    <div className="flex justify-between items-center gap-3"><span className="text-surface-muted">{t('oc.depositPaid')}</span><Badge tone={orderData.depositPaid ? 'success' : 'warning'} size="sm">{orderData.depositPaid ? t('oc.yes') : t('oc.no')}</Badge></div>
                  )}
                  {orderData.finalAmount != null && (
                    <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.finalAmount')}</span><span className="text-surface-ink">{formatMoney(orderData.finalAmount, orderData.currency)}</span></div>
                  )}
                  {orderData.finalPaid != null && (
                    <div className="flex justify-between items-center gap-3"><span className="text-surface-muted">{t('oc.finalPaid')}</span><Badge tone={orderData.finalPaid ? 'success' : 'warning'} size="sm">{orderData.finalPaid ? t('oc.yes') : t('oc.no')}</Badge></div>
                  )}
                  {orderData.depositDueAt && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.depositDueAt')}</span><span className="text-status-warning text-xs">{formatDateTime(orderData.depositDueAt)}</span></div>}
                  {orderData.finalDueAt && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.finalDueAt')}</span><span className="text-status-warning text-xs">{formatDateTime(orderData.finalDueAt)}</span></div>}
                  {orderData.appliedCampaignNo && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.appliedCampaignNo')}</span><span className="font-mono text-xs text-surface-ink break-all text-right">{orderData.appliedCampaignNo}</span></div>}
                </div>
              </Card>
            )}

            <Card>
              <h3 className="text-sm font-semibold text-surface-ink mb-3">{t('oc.customerStoreInfo')}</h3>
              <div className="space-y-2 text-sm">
                <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.customerId')}</span><span className="text-surface-ink font-mono text-xs break-all text-right">{orderData.customerId}</span></div>
                {orderData.customerExternalId && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.customerExternalId')}</span><span className="text-surface-ink text-xs break-all text-right">{orderData.customerExternalId}</span></div>}
                {orderData.salesRepLegacyId && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.salesRepLegacyId')}</span><span className="text-surface-ink text-xs break-all text-right">{orderData.salesRepLegacyId}</span></div>}
                {orderData.storeCode && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.storeCode')}</span><span className="font-mono text-xs text-surface-ink break-all text-right">{orderData.storeCode}</span></div>}
                {orderData.boutiqueCode && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.boutiqueCode')}</span><span className="font-mono text-xs text-surface-ink break-all text-right">{orderData.boutiqueCode}</span></div>}
                {orderData.omsId && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.omsId')}</span><span className="text-surface-ink text-xs break-all text-right">{orderData.omsId}</span></div>}
                {orderData.legacyNumber && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.legacyNumber')}</span><span className="text-surface-ink text-xs break-all text-right">{orderData.legacyNumber}</span></div>}
                {orderData.previousOrderNumber && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.previousOrderNumber')}</span><span className="text-surface-ink text-xs break-all text-right">{orderData.previousOrderNumber}</span></div>}
              </div>
            </Card>

            {(orderData.ecomManagerDecision || orderData.ecomManagerComment) && (
              <Card>
                <h3 className="text-sm font-semibold text-surface-ink mb-3">{t('oc.ecomDecisionInfo')}</h3>
                <div className="space-y-2 text-sm">
                  {orderData.ecomManagerDecision && (
                    <div className="flex justify-between items-center gap-3">
                      <span className="text-surface-muted">{t('oc.ecomManagerDecision')}</span>
                      <Badge tone={orderData.ecomManagerDecision.includes('Approved') ? 'success' : orderData.ecomManagerDecision.includes('Rejected') ? 'danger' : 'warning'} size="sm">
                        {orderData.ecomManagerDecision}
                      </Badge>
                    </div>
                  )}
                  {orderData.ecomManagerComment && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.ecomManagerComment')}</span><span className="text-surface-ink text-xs break-all text-right">{orderData.ecomManagerComment}</span></div>}
                </div>
              </Card>
            )}

            <Card>
              <h3 className="text-sm font-semibold text-surface-ink mb-3">{t('oc.deliveryOpsInfo')}</h3>
              <div className="space-y-2 text-sm">
                {orderData.estimatedDeliveryDate && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.estimatedDeliveryDate')}</span><span className="text-surface-ink text-xs">{formatDateTime(orderData.estimatedDeliveryDate)}</span></div>}
                {orderData.requestedDeliveryDate && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.requestedDeliveryDate')}</span><span className="text-surface-ink text-xs">{formatDateTime(orderData.requestedDeliveryDate)}</span></div>}
                {orderData.blockPicking !== undefined && (
                  <div className="flex justify-between items-center gap-3">
                    <span className="text-surface-muted">{t('oc.blockPicking')}</span>
                    <Badge tone={orderData.blockPicking ? 'danger' : 'success'} size="sm">{orderData.blockPicking ? t('oc.yes') : t('oc.no')}</Badge>
                  </div>
                )}
                {orderData.cancelReason && <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.cancelReason')}</span><span className="text-status-error text-xs break-all text-right">{orderData.cancelReason}</span></div>}
              </div>
            </Card>
          </div>
        </div>
      )}

      {activeTab === 'items' && (
        <div role="tabpanel" id="order-panel-items" aria-labelledby="order-tab-items">
          <Card>
            <h3 className="text-sm font-semibold text-surface-ink mb-3">{t('oc.orderItems')}</h3>
            {items.length === 0 ? (
              <p className="text-xs text-surface-muted">{tx('oc.noItems')}</p>
            ) : (
              <div className="overflow-x-auto">
                <table className="w-full min-w-[680px] text-sm">
                  <thead className="bg-surface-subtle">
                    <tr>
                      <th scope="col" className="text-left px-3 py-2 font-medium text-surface-secondary">{t('oc.sku')}</th>
                      <th scope="col" className="text-left px-3 py-2 font-medium text-surface-secondary">{t('oc.name')}</th>
                      <th scope="col" className="text-right px-3 py-2 font-medium text-surface-secondary">{t('oc.qty')}</th>
                      <th scope="col" className="text-right px-3 py-2 font-medium text-surface-secondary">{t('oc.unitPrice')}</th>
                      <th scope="col" className="text-right px-3 py-2 font-medium text-surface-secondary">{t('oc.lineTotal')}</th>
                      <th scope="col" className="text-left px-3 py-2 font-medium text-surface-secondary">{tx('oc.lineRefs')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((item: any, idx: number) => {
                      const ref = runtimeItems[idx] || runtimeItems.find((ri: any) => ri.lineId && ri.lineId === item.lineId) || {}
                      const refs = [ref.lineId, ref.quoteLineId, ref.checkoutLineId, ref.masterLineId].filter(Boolean)
                      return (
                        <tr key={item.id ?? idx} className="border-t border-surface-border">
                          <td className="px-3 py-2 font-mono text-xs text-surface-secondary break-all">{item.sku}</td>
                          <td className="px-3 py-2 text-surface-ink break-words">{item.name}</td>
                          <td className="px-3 py-2 text-right text-surface-secondary">{item.quantity}</td>
                          <td className="px-3 py-2 text-right text-surface-secondary">{formatMoney(item.unitPrice, item.currency || orderData.currency)}</td>
                          <td className="px-3 py-2 text-right font-medium text-surface-ink">{formatMoney(item.lineTotal, item.currency || orderData.currency)}</td>
                          <td className="px-3 py-2 text-xs font-mono text-surface-muted break-all">
                            {refs.length > 0 ? refs.join(' / ') : '—'}
                          </td>
                        </tr>
                      )
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </Card>
        </div>
      )}

      {activeTab === 'payments' && (
        <div role="tabpanel" id="order-panel-payments" aria-labelledby="order-tab-payments" className="space-y-6">
          {(status === 'PENDING_PAYMENT' || status === 'WAITING_CALLBACK') && (
            <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
              {tx('oc.paymentPendingHonestHint')}
            </div>
          )}
          <Card>
            <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
              <h3 className="text-sm font-semibold text-surface-ink flex items-center gap-2">
                <CreditCard className="w-4 h-4 text-surface-muted" aria-hidden="true" />
                {tx('oc.paymentIntentFacts')}
              </h3>
              <Button size="sm" variant="secondary" onClick={() => navigate('/commerce')}>
                {tx('oc.openSalesWorkspacePayment')}
              </Button>
            </div>
            <p className="text-xs text-surface-muted mb-3">
              {t('commerce.refundViaRmaHint')}
            </p>
            {intentsQuery.isLoading ? (
              <div className="flex items-center gap-2 text-xs text-surface-muted"><Loader2 className="w-4 h-4 animate-spin" aria-hidden="true" />{t('common.loading')}</div>
            ) : intentsQuery.isError ? (
              <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
                <span>{apiErrorMessage(intentsQuery.error, t, tx('oc.paymentIntentLoadFailed'))}</span>
                <Button size="sm" variant="secondary" onClick={() => intentsQuery.refetch()}>{t('common.retry')}</Button>
              </div>
            ) : intents.length === 0 ? (
              <p className="text-xs text-surface-muted">{tx('oc.noPaymentIntents')}</p>
            ) : (
              <div className="space-y-3">
                {intents.map((intent: any) => (
                  <div key={intent.intentNo} className="rounded-md border border-surface-border p-3 space-y-3">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-mono text-xs font-medium text-surface-ink break-all">{intent.intentNo}</span>
                      <CopyButton value={intent.intentNo} label={tx('oc.intentNo')} />
                      <StatusPill category="intent" status={intent.status} size="sm" />
                      {intent.simulated && <Badge tone="warning" size="sm">{t('integration.simulated')}</Badge>}
                      <span className="ml-auto font-medium text-sm text-surface-ink">{formatMoney(intent.amount, intent.currency)}</span>
                    </div>
                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-2 text-xs text-surface-secondary">
                      <div><span className="text-surface-muted">{tx('oc.merchant')}: </span>{intent.merchantId || '—'}</div>
                      <div><span className="text-surface-muted">{tx('oc.method')}: </span>{intent.paymentMethod || '—'}</div>
                      <div><span className="text-surface-muted">{tx('oc.lastFailureType')}: </span>{intent.lastFailureType || '—'}</div>
                      <div><span className="text-surface-muted">{tx('oc.policyRelease')}: </span>{intent.policyReleaseId || '—'}</div>
                      <div><span className="text-surface-muted">{tx('oc.policyVersion')}: </span>{intent.policyVersion || '—'}</div>
                      <div><span className="text-surface-muted">{tx('oc.paymentNo')}: </span>{intent.paymentNo || '—'}</div>
                    </div>
                    {Array.isArray(intent.refund?.refunds) && intent.refund.refunds.length > 0 && (
                      <div className="rounded-md border border-surface-border bg-surface-subtle px-2 py-1.5 text-xs text-surface-secondary space-y-1">
                        <div className="font-medium text-surface-ink">{tx('oc.refundsTitle')}</div>
                        {intent.refund.refunds.map((r: any, idx: number) => (
                          <div key={r.refundNo ?? idx} className="flex flex-wrap items-center gap-2">
                            <span className="font-mono break-all">{r.refundNo}</span>
                            <Badge tone={r.status === 'SUCCEEDED' ? 'success' : r.status === 'FAILED' ? 'danger' : 'warning'} size="sm">{r.status}</Badge>
                            <span>{formatMoney(r.amount, r.currency)}</span>
                            {r.simulated && <Badge tone="warning" size="sm">{t('integration.simulated')}</Badge>}
                          </div>
                        ))}
                      </div>
                    )}
                    {(!intent.refund?.refunds || intent.refund.refunds.length === 0) && intent.refund?.allowed === false && (
                      <div className="rounded-md border border-status-info-border bg-status-info-bg px-2 py-1 text-xs text-status-info">
                        {intent.refund?.reason || t('commerce.refundViaRmaHint')}
                      </div>
                    )}
                    {Array.isArray(intent.attempts) && intent.attempts.length > 0 && (
                      <div className="overflow-x-auto rounded-md border border-surface-border">
                        <table className="w-full min-w-[520px] text-xs">
                          <thead className="bg-surface-subtle text-surface-secondary">
                            <tr>
                              <th scope="col" className="px-2 py-1.5 text-left">{t('commerce.attemptNo')}</th>
                              <th scope="col" className="px-2 py-1.5 text-left">{t('commerce.provider')}</th>
                              <th scope="col" className="px-2 py-1.5 text-left">{t('oc.status')}</th>
                              <th scope="col" className="px-2 py-1.5 text-left">{tx('oc.providerReference')}</th>
                              <th scope="col" className="px-2 py-1.5 text-left">{tx('oc.responseCode')}</th>
                              <th scope="col" className="px-2 py-1.5 text-left">{t('oc.createdAt')}</th>
                            </tr>
                          </thead>
                          <tbody>
                            {intent.attempts.map((a: any, idx: number) => (
                              <tr key={a.attemptNo ?? idx} className="border-t border-surface-border">
                                <td className="px-2 py-1.5 font-mono">{a.attemptNo || '—'}</td>
                                <td className="px-2 py-1.5">{a.provider || '—'}</td>
                                <td className="px-2 py-1.5"><StatusPill category="attempt" status={a.status} size="sm" /></td>
                                <td className="px-2 py-1.5 font-mono break-all">{a.providerReference || '—'}</td>
                                <td className="px-2 py-1.5">{a.responseCode || '—'}</td>
                                <td className="px-2 py-1.5 text-surface-muted">{formatDateTime(a.createdAt)}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>
                ))}
              </div>
            )}
          </Card>

          <Card>
            <h3 className="text-sm font-semibold text-surface-ink mb-1">{tx('oc.legacyPaymentsReadOnly')}</h3>
            <p className="text-xs text-surface-muted mb-3">
              {tx('oc.legacyPaymentsNotice')}
            </p>
            {legacyPayments.length === 0 ? (
              <p className="text-xs text-surface-muted">{tx('oc.noLegacyPayments')}</p>
            ) : (
              <div className="overflow-x-auto rounded-md border border-surface-border">
                <table className="w-full min-w-[640px] text-left text-sm">
                  <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
                    <tr>
                      <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('oc.paymentNo')}</th>
                      <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('oc.status')}</th>
                      <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{tx('oc.method')}</th>
                      <th scope="col" className="border-b border-surface-border px-4 py-3 text-right font-semibold">{t('oc.amount')}</th>
                      <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('oc.paidAt')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {legacyPayments.map((p: any) => (
                      <tr key={p.id ?? p.paymentNo} className="border-b border-surface-border/60 last:border-b-0 hover:bg-surface-subtle/40">
                        <td className="px-4 py-3 font-mono text-xs text-surface-ink break-all">{p.paymentNo}</td>
                        <td className="px-4 py-3"><StatusPill category="payment" status={p.status} size="sm" /></td>
                        <td className="px-4 py-3 text-[13px] text-surface-secondary">{p.paymentMethod || '—'}</td>
                        <td className="px-4 py-3 text-right text-[13px] font-medium tabular-nums text-surface-ink">{formatMoney(p.amount, p.currency)}</td>
                        <td className="px-4 py-3 text-xs tabular-nums text-surface-muted">{p.paidAt ? formatDateTime(p.paidAt) : '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </Card>
        </div>
      )}

      {activeTab === 'risk' && (
        <div role="tabpanel" id="order-panel-risk" aria-labelledby="order-tab-risk" className="space-y-6">
          <Card>
            <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
              <h3 className="text-sm font-semibold text-surface-ink">{t('oc.riskReviewInfo')}</h3>
              {riskActionable && (
                <div className="flex flex-wrap gap-2">
                  <Button
                    size="sm"
                    variant="secondary"
                    onClick={() => navigate(`/oc/risk-review?orderNo=${encodeURIComponent(orderData.orderNo)}&status=${encodeURIComponent(status)}`)}
                  >
                    {tx('oc.openRiskWorkbench')}
                  </Button>
                  {canRiskHandle && (
                    <Button size="sm" onClick={() => setRiskDialogOpen(true)}>
                      <ShieldCheck className="w-4 h-4" aria-hidden="true" />
                      {tx('oc.openRiskDecision')}
                    </Button>
                  )}
                </div>
              )}
            </div>
            {(riskDecision || riskReason || orderData.riskReviewer || orderData.riskReviewAt || runtime?.riskProvider != null) ? (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-sm">
                <div className="flex justify-between items-center gap-3 rounded-md bg-surface-subtle px-3 py-2">
                  <span className="text-surface-muted">{t('oc.riskDecision')}</span>
                  {riskDecision ? <StatusPill category="risk" status={riskDecision} size="sm" /> : <span className="text-xs text-surface-muted">—</span>}
                </div>
                <div className="flex justify-between items-center gap-3 rounded-md bg-surface-subtle px-3 py-2">
                  <span className="text-surface-muted">{t('oc.riskReviewer')}</span>
                  <span className="text-surface-ink text-xs break-all text-right">{orderData.riskReviewer || '—'}</span>
                </div>
                <div className="flex justify-between items-center gap-3 rounded-md bg-surface-subtle px-3 py-2">
                  <span className="text-surface-muted">{t('oc.riskReviewAt')}</span>
                  <span className="text-surface-ink text-xs text-right">{formatDateTime(orderData.riskReviewAt)}</span>
                </div>
                <div className="flex justify-between items-center gap-3 rounded-md bg-surface-subtle px-3 py-2">
                  <span className="text-surface-muted">{tx('oc.riskProvider')}</span>
                  <span className="text-surface-ink text-xs break-all text-right">{runtime?.riskProvider || '—'}</span>
                </div>
                <div className="flex justify-between items-center gap-3 rounded-md bg-surface-subtle px-3 py-2">
                  <span className="text-surface-muted">{tx('oc.riskSimulated')}</span>
                  {runtime?.riskSimulated == null ? <span className="text-xs text-surface-muted">—</span> : (
                    <Badge tone={runtime.riskSimulated ? 'warning' : 'default'} size="sm">
                      {runtime.riskSimulated ? t('integration.simulated') : t('oc.no')}
                    </Badge>
                  )}
                </div>
                <div className="sm:col-span-2 rounded-md bg-surface-subtle px-3 py-2">
                  <div className="text-surface-muted text-xs mb-1">{t('oc.riskReason')}</div>
                  <div className="text-surface-ink break-words">{riskReason || tx('oc.notProvided')}</div>
                </div>
              </div>
            ) : (
              <p className="text-xs text-surface-muted">{tx('oc.noRiskInfo')}</p>
            )}
            {!canRiskHandle && riskActionable && (
              <div role="status" className="mt-3 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
                {tx('oc.riskNoPermission')}
              </div>
            )}
          </Card>

          <Card>
            <h3 className="text-sm font-semibold text-surface-ink mb-3">{t('oc.relatedRiskReviews')}</h3>
            {riskReviews.length === 0 ? (
              <p className="text-xs text-surface-muted">{tx('oc.noRelatedRiskReviews')}</p>
            ) : (
              <div className="overflow-x-auto rounded-md border border-surface-border">
                <table className="w-full min-w-[560px] text-left text-sm">
                  <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
                    <tr>
                      <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('oc.orderNo')}</th>
                      <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('oc.riskDecision')}</th>
                      <th scope="col" className="border-b border-surface-border px-4 py-3 text-right font-semibold">{t('oc.amount')}</th>
                      <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('oc.reviewAt')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {riskReviews.map((r: any, idx: number) => (
                      <tr key={r.id ?? idx} className="border-b border-surface-border/60 last:border-b-0 hover:bg-surface-subtle/40">
                        <td className="px-4 py-3 font-mono text-xs text-surface-ink break-all">{r.orderNo}</td>
                        <td className="px-4 py-3">{r.riskDecision ? <StatusPill category="risk" status={r.riskDecision} size="sm" /> : <span className="text-xs text-surface-muted">—</span>}</td>
                        <td className="px-4 py-3 text-right text-[13px] font-medium tabular-nums text-surface-ink">{formatMoney(r.totalAmount, r.currency)}</td>
                        <td className="px-4 py-3 text-xs tabular-nums text-surface-muted">{r.createdAt ? formatDateTime(r.createdAt) : '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </Card>
        </div>
      )}

      {activeTab === 'tracking' && (
        <div role="tabpanel" id="order-panel-tracking" aria-labelledby="order-tab-tracking" className="space-y-6">
          <Card>
            {sagasQuery.isLoading ? (
              <div className="flex items-center gap-2 text-xs text-surface-muted"><Loader2 className="w-4 h-4 animate-spin" aria-hidden="true" />{t('common.loading')}</div>
            ) : sagasQuery.isError ? (
              <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
                <span>{apiErrorMessage(sagasQuery.error, t, tx('oc.sagaLoadFailed'))}</span>
                <Button size="sm" variant="secondary" onClick={() => sagasQuery.refetch()}>{t('common.retry')}</Button>
              </div>
            ) : !saga ? (
              <div className="space-y-3">
                <PageState
                  state="empty"
                  compact
                  title={tx('oc.noSagaRecords')}
                  description={tx('oc.noSagaRecordsDesc')}
                />
                {canHandle && status === 'CONFIRMED' && sagaModuleEnabled && (
                  <div className="flex justify-center">
                    <Button size="sm" variant="secondary" onClick={() => { setActionError(null); setActionState('startSaga') }}>
                      <Play className="w-4 h-4" aria-hidden="true" />
                      {t('oc.startCheckoutSaga')}
                    </Button>
                  </div>
                )}
              </div>
            ) : (
              <SagaTimeline saga={saga} steps={steps} timeline={sagaTimelineQuery.data} />
            )}
          </Card>
        </div>
      )}

      <ConfirmDialog
        open={!!actionState}
        title={actionTitle}
        message={actionMessage}
        confirmLabel={actionState === 'cancel' ? t('oc.cancelOrder') : actionState === 'confirm' ? t('oc.confirmOrder') : t('oc.startCheckoutSaga')}
        danger={actionState === 'cancel'}
        busy={actionBusy}
        onCancel={() => {
          if (actionBusy) return
          setActionState(null)
          setActionError(null)
        }}
        onConfirm={handleActionConfirm}
      >
        {actionError && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
            {actionError}
          </div>
        )}
        {actionState === 'cancel' && (
          <TextArea
            label={t('oc.cancelReason')}
            value={actionReason}
            onChange={(e) => {
              setActionReason(e.target.value)
              if (actionError) setActionError(null)
            }}
            rows={3}
            required
            placeholder={tx('oc.cancelReasonPlaceholder')}
            disabled={actionBusy}
          />
        )}
      </ConfirmDialog>

      <RiskDecisionDialog
        open={riskDialogOpen}
        order={riskDialogOrder}
        onClose={() => setRiskDialogOpen(false)}
        onUpdated={() => {
          orderQuery.refetch()
          runtimeQuery.refetch()
        }}
      />
    </div>
  )
}
