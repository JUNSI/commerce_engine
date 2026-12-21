import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate } from 'react-router-dom'
import { Info, Plus, Search } from 'lucide-react'
import { returnApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import { toast } from '@/utils/toast'
import Card from '@/components/ui/Card'
import Button from '@/components/ui/Button'
import DataTable from '@/components/ui/DataTable'
import Modal from '@/components/ui/Modal'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import Badge from '@/components/ui/Badge'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import EmptyState from '@/components/EmptyState'
import { StatusPill, RETURN_STATUS_META, useStatusLabel, useTx } from './tradeState'
import { lookupOrderForReturn, type OrderLookupResult } from './orderLookup'

const FLOW_STEPS = ['PENDING', 'APPROVED', 'PICKUP_SCHEDULED', 'RECEIVED', 'INSPECTED', 'REFUND_PENDING', 'REFUNDED', 'CLOSED']

type ConfirmAction = { type: 'approve' | 'receive' | 'close' | 'refund'; row: any }
type ScheduleTarget = { row: any }
type InspectTarget = { row: any }
type CreateForm = {
  orderNo: string
  order: OrderLookupResult | null
  returnType: string
  refundAmount: string
  reason: string
}

export default function ReturnRefundTab() {
  const { t } = useTranslation()
  const tx = useTx()
  const statusLabel = useStatusLabel()
  const qc = useQueryClient()
  const navigate = useNavigate()
  const location = useLocation()
  const legacyReturnWritesEnabled = (import.meta as any).env.VITE_LEGACY_RETURN_WRITES === 'true'
  const runtimeRmaEnabled = (import.meta as any).env.VITE_RUNTIME_RMA_WRITES === 'true'
  const canHandle = usePermission('oc:care:handle') && (legacyReturnWritesEnabled || runtimeRmaEnabled)
  const canRefund = usePermission('oc:care:handle') && runtimeRmaEnabled
  const [page, setPage] = useState(1)
  const [statusFilter, setStatusFilter] = useState('')
  const [createOpen, setCreateOpen] = useState(false)
  const [createForm, setCreateForm] = useState<CreateForm>({ orderNo: '', order: null, returnType: 'RETURN', refundAmount: '', reason: '' })
  const [createErrors, setCreateErrors] = useState<Record<string, string>>({})
  const [createError, setCreateError] = useState<string | null>(null)
  const [lookupLoading, setLookupLoading] = useState(false)
  const [lookupError, setLookupError] = useState<string | null>(null)
  const [scheduleTarget, setScheduleTarget] = useState<ScheduleTarget | null>(null)
  const [trackingNo, setTrackingNo] = useState('')
  const [scheduleError, setScheduleError] = useState<string | null>(null)
  const [inspectTarget, setInspectTarget] = useState<InspectTarget | null>(null)
  const [inspectResult, setInspectResult] = useState('PASS')
  const [inspectError, setInspectError] = useState<string | null>(null)
  const [confirmAction, setConfirmAction] = useState<ConfirmAction | null>(null)
  const [confirmError, setConfirmError] = useState<string | null>(null)
  const pageSize = 10

  const summaryQuery = useQuery({ queryKey: ['returnSummary'], queryFn: () => returnApi.summary(), retry: false })
  const returnsQuery = useQuery({
    queryKey: ['returns', page, statusFilter],
    queryFn: () => returnApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined }),
    retry: false,
  })

  const summary: Record<string, number> = (summaryQuery.data as any) || {}
  const returns = returnsQuery.data?.data || []
  const total = returnsQuery.data?.total || 0

  const invalidateReturns = () => {
    qc.invalidateQueries({ queryKey: ['returns'] })
    qc.invalidateQueries({ queryKey: ['returnSummary'] })
  }

  const reportError = (err: any, fallbackKey: string) => {
    const msg = apiErrorMessage(err, t, fallbackKey)
    toast.error(msg)
    return msg
  }

  const createMut = useMutation({
    mutationFn: (body: any) => returnApi.create(body),
    onSuccess: () => {
      invalidateReturns()
      toast.success(t('common.createSuccess'))
      setCreateOpen(false)
      setCreateForm({ orderNo: '', order: null, returnType: 'RETURN', refundAmount: '', reason: '' })
      setCreateErrors({})
      setCreateError(null)
    },
    onError: (err: any) => {
      setCreateError(reportError(err, tx('oc.returnCreateFailed')))
    },
  })

  const approveMut = useMutation({
    mutationFn: (id: number) => returnApi.approve(id),
    onSuccess: () => { invalidateReturns(); toast.success(t('oc.returnApproved')); setConfirmAction(null); setConfirmError(null) },
    onError: (err: any) => { setConfirmError(reportError(err, tx('oc.returnApproveFailed'))) },
  })

  const scheduleMut = useMutation({
    mutationFn: ({ id, tracking }: { id: number; tracking: string }) => returnApi.schedulePickup(id, { trackingNo: tracking }),
    onSuccess: () => {
      invalidateReturns()
      toast.success(tx('oc.pickupScheduledSuccess'))
      setScheduleTarget(null)
      setTrackingNo('')
      setScheduleError(null)
    },
    onError: (err: any) => {
      setScheduleError(reportError(err, tx('oc.pickupScheduleFailed')))
    },
  })

  const receiveMut = useMutation({
    mutationFn: (id: number) => returnApi.receive(id),
    onSuccess: () => { invalidateReturns(); toast.success(t('oc.returnReceived')); setConfirmAction(null); setConfirmError(null) },
    onError: (err: any) => { setConfirmError(reportError(err, tx('oc.returnReceiveFailed'))) },
  })

  const inspectMut = useMutation({
    mutationFn: ({ id, result }: { id: number; result: string }) => returnApi.inspect(id, { result }),
    onSuccess: () => {
      invalidateReturns()
      toast.success(tx('oc.returnInspected'))
      setInspectTarget(null)
      setInspectError(null)
    },
    onError: (err: any) => {
      setInspectError(reportError(err, tx('oc.returnInspectFailed')))
    },
  })

  const closeMut = useMutation({
    mutationFn: (id: number) => returnApi.close(id),
    onSuccess: () => { invalidateReturns(); toast.success(t('oc.returnClosed')); setConfirmAction(null); setConfirmError(null) },
    onError: (err: any) => { setConfirmError(reportError(err, tx('oc.returnCloseFailed'))) },
  })

  const refundMut = useMutation({
    mutationFn: (id: number) => returnApi.refund(id),
    onSuccess: () => { invalidateReturns(); toast.success(tx('oc.refundRequestedSuccess')); setConfirmAction(null); setConfirmError(null) },
    onError: (err: any) => { setConfirmError(reportError(err, tx('oc.returnRefundFailed'))) },
  })

  const queryRefundMut = useMutation({
    mutationFn: (id: number) => returnApi.queryRefund(id),
    onSuccess: () => { invalidateReturns(); toast.success(tx('oc.refundQuerySuccess')) },
    onError: (err: any) => { toast.error(reportError(err, tx('oc.returnRefundFailed'))) },
  })

  const handleLookupOrder = async () => {
    const orderNo = createForm.orderNo.trim()
    if (!orderNo) {
      setLookupError(tx('oc.orderNoRequired'))
      return
    }
    setLookupLoading(true)
    setLookupError(null)
    setCreateErrors((prev) => ({ ...prev, orderNo: '' }))
    try {
      const order = await lookupOrderForReturn(orderNo)
      setCreateForm((prev) => ({
        ...prev,
        order,
        orderNo: order.orderNo,
        refundAmount: prev.refundAmount || (order.totalAmount > 0 ? String(order.totalAmount) : ''),
      }))
    } catch (err: any) {
      setCreateForm((prev) => ({ ...prev, order: null }))
      setLookupError(
        err?.response
          ? apiErrorMessage(err, t, tx('oc.orderLookupFailed'))
          : tx('oc.orderNotFoundOrUnavailable'),
      )
    } finally {
      setLookupLoading(false)
    }
  }

  const handleCreate = (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const errors: Record<string, string> = {}
    if (!createForm.order) errors.order = tx('oc.lookupOrderFirst')
    const amount = Number(createForm.refundAmount)
    if (createForm.refundAmount === '' || Number.isNaN(amount) || amount <= 0) {
      errors.refundAmount = tx('oc.refundAmountInvalid')
    } else if (createForm.order && amount > createForm.order.totalAmount + 0.0001) {
      errors.refundAmount = tx('oc.refundAmountExceeds')
    }
    if (!createForm.reason.trim()) errors.reason = tx('oc.reasonRequired')
    if (Object.keys(errors).length > 0) {
      setCreateErrors(errors)
      return
    }
    if (!createForm.order) return
    setCreateErrors({})
    setCreateError(null)
    createMut.mutate({
      orderNo: createForm.order.orderNo,
      orderId: createForm.order.orderId,
      customerId: createForm.order.customerId,
      returnType: createForm.returnType,
      reason: createForm.reason.trim(),
      refundAmount: amount,
    })
  }

  const renderActions = (r: any) => {
    if (!canHandle) return <span className="text-xs text-surface-muted">{tx('oc.readOnly')}</span>
    const btns: React.ReactNode[] = []
    if (r.status === 'PENDING') {
      btns.push(
        <Button key="approve" size="sm" variant="secondary" onClick={() => { setConfirmError(null); setConfirmAction({ type: 'approve', row: r }) }}>
          {tx('oc.approveReturn')}
        </Button>,
      )
    }
    if (r.status === 'APPROVED') {
      btns.push(
        <Button key="pickup" size="sm" variant="secondary" onClick={() => { setTrackingNo(''); setScheduleError(null); setScheduleTarget({ row: r }) }}>
          {tx('oc.schedulePickup')}
        </Button>,
      )
    }
    if (r.status === 'PICKUP_SCHEDULED') {
      btns.push(
        <Button key="receive" size="sm" variant="secondary" onClick={() => { setConfirmError(null); setConfirmAction({ type: 'receive', row: r }) }}>
          {t('oc.receive')}
        </Button>,
      )
    }
    if (r.status === 'RECEIVED') {
      btns.push(
        <Button key="inspect" size="sm" variant="secondary" onClick={() => { setInspectResult('PASS'); setInspectError(null); setInspectTarget({ row: r }) }}>
          {t('oc.inspect')}
        </Button>,
      )
    }
    if (r.status === 'INSPECTED') {
      if (canRefund && r.inspectionResult !== 'REJECT') {
        btns.push(
          <Button key="refund" size="sm" variant="secondary" onClick={() => { setConfirmError(null); setConfirmAction({ type: 'refund', row: r }) }}>
            {tx('oc.refundViaPayment')}
          </Button>,
        )
      } else {
        btns.push(
          <Button
            key="refund"
            size="sm"
            variant="secondary"
            disabled
            title={tx('oc.refundDeferredMPhase')}
          >
            {tx('oc.refundMPhase')}
          </Button>,
        )
      }
      btns.push(
        <Button key="close" size="sm" variant="ghost" onClick={() => { setConfirmError(null); setConfirmAction({ type: 'close', row: r }) }}>
          {tx('oc.closeReturnNoRefund')}
        </Button>,
      )
    }
    if (r.status === 'REFUND_PENDING') {
      btns.push(
        <Button key="query-refund" size="sm" variant="secondary" disabled={queryRefundMut.isPending} onClick={() => queryRefundMut.mutate(r.id)}>
          {tx('oc.queryRefund')}
        </Button>,
      )
    }
    if (r.status === 'REFUND_FAILED') {
      if (canRefund) {
        btns.push(
          <Button key="retry-refund" size="sm" variant="secondary" onClick={() => { setConfirmError(null); setConfirmAction({ type: 'refund', row: r }) }}>
            {tx('oc.refundViaPayment')}
          </Button>,
        )
      }
      btns.push(
        <Button key="close-failed" size="sm" variant="ghost" onClick={() => { setConfirmError(null); setConfirmAction({ type: 'close', row: r }) }}>
          {t('oc.close')}
        </Button>,
      )
    }
    if (r.status === 'REFUNDED' || r.status === 'REJECTED') {
      btns.push(
        <Button key="close" size="sm" variant="ghost" onClick={() => { setConfirmError(null); setConfirmAction({ type: 'close', row: r }) }}>
          {t('oc.close')}
        </Button>,
      )
    }
    return <div className="flex flex-wrap items-center gap-1.5">{btns}</div>
  }

  const filteredCount = total

  const summaryCards = [
    { key: 'pending', label: statusLabel('return', 'PENDING'), value: summary.pending },
    { key: 'approved', label: statusLabel('return', 'APPROVED'), value: summary.approved },
    { key: 'pickupScheduled', label: statusLabel('return', 'PICKUP_SCHEDULED'), value: summary.pickupScheduled },
    { key: 'received', label: statusLabel('return', 'RECEIVED'), value: summary.received },
    { key: 'inspected', label: statusLabel('return', 'INSPECTED'), value: summary.inspected },
    { key: 'refunded', label: statusLabel('return', 'REFUNDED'), value: summary.refunded },
    { key: 'closed', label: statusLabel('return', 'CLOSED'), value: summary.closed },
  ]

  const confirmBusy = approveMut.isPending || receiveMut.isPending || closeMut.isPending || refundMut.isPending
  const confirmConfig = confirmAction
    ? confirmAction.type === 'approve'
      ? {
          title: tx('oc.returnApproveConfirmTitle').replace('{{no}}', confirmAction.row.returnNo || ''),
          message: tx('oc.returnApproveConfirmMessage'),
          confirmLabel: tx('oc.approveReturn'),
          danger: false,
        }
      : confirmAction.type === 'receive'
        ? {
            title: tx('oc.returnReceiveConfirmTitle').replace('{{no}}', confirmAction.row.returnNo || ''),
            message: tx('oc.returnReceiveConfirmMessage'),
            confirmLabel: t('oc.receive'),
            danger: false,
          }
        : confirmAction.type === 'refund'
          ? {
              title: tx('oc.returnRefundConfirmTitle').replace('{{no}}', confirmAction.row.returnNo || ''),
              message: tx('oc.returnRefundConfirmMessage'),
              confirmLabel: tx('oc.refundViaPayment'),
              danger: false,
            }
          : {
              title: tx('oc.returnCloseConfirmTitle').replace('{{no}}', confirmAction.row.returnNo || ''),
              message: tx('oc.returnCloseConfirmMessage'),
              confirmLabel: tx('oc.closeReturnNoRefund'),
              danger: false,
            }
    : null

  return (
    <div className="space-y-4">
      <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning flex items-start gap-2">
        <Info className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
        <span>
          {runtimeRmaEnabled
            ? tx('oc.returnRmaRuntimeBanner')
            : legacyReturnWritesEnabled ? tx('oc.returnMPhaseBanner') : tx('oc.returnWritesRetiredBanner')}
        </span>
      </div>

      {!canHandle && (
        <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          {tx('oc.careReadOnlyHint')}
        </div>
      )}

      {summaryQuery.isError && (
        <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error flex flex-wrap items-center justify-between gap-2">
          <span>{apiErrorMessage(summaryQuery.error, t, tx('oc.returnSummaryFailed'))}</span>
          <Button size="sm" variant="secondary" onClick={() => summaryQuery.refetch()}>{t('common.retry')}</Button>
        </div>
      )}

      <div className="grid grid-cols-2 sm:grid-cols-4 md:grid-cols-7 gap-3">
        {summaryCards.map((c) => (
          <Card key={c.key} className="p-3">
            <div className="text-xl font-bold text-surface-ink">{summaryQuery.isLoading || summaryQuery.isError || c.value == null ? '—' : c.value}</div>
            <div className="text-xs text-surface-muted">{c.label}</div>
          </Card>
        ))}
      </div>

      <div className="flex flex-wrap items-end gap-3">
        <div className="w-full sm:w-56">
          <Select
            label={tx('oc.filterByStatus')}
            value={statusFilter}
            onChange={(value) => { setStatusFilter(value); setPage(1) }}
            options={[
              { value: '', label: t('oc.allStatus') },
              ...Object.keys(RETURN_STATUS_META).map((s) => ({ value: s, label: statusLabel('return', s) })),
            ]}
          />
        </div>
        {canHandle && (
          <Button size="sm" onClick={() => { setCreateError(null); setCreateErrors({}); setLookupError(null); setCreateOpen(true) }}>
            <Plus className="w-3.5 h-3.5" aria-hidden="true" />
            {tx('oc.newReturn')}
          </Button>
        )}
      </div>

      <DataTable
        columns={[
          { title: t('oc.returnNo'), key: 'returnNo', dataIndex: 'returnNo', render: (v: string) => <span className="font-mono text-xs break-all">{v}</span> },
          {
            title: t('oc.orderNo'),
            key: 'orderNo',
            dataIndex: 'orderNo',
            render: (v: string, r: any) =>
              r.orderId ? (
                <button
                  type="button"
                  className="font-mono text-xs text-status-info hover:underline  break-all text-left"
                  onClick={(e) => {
                    e.stopPropagation()
                    navigate(`/oc/orders/${r.orderId}`, { state: { from: location.pathname + location.search } })
                  }}
                >
                  {v}
                </button>
              ) : (
                <span className="text-xs">{v}</span>
              ),
          },
          {
            title: t('oc.returnType'),
            key: 'returnType',
            dataIndex: 'returnType',
            render: (v: string) => (
              <Badge tone="info" size="sm">
                {v === 'RETURN' ? t('oc.return') : v === 'EXCHANGE' ? t('oc.exchange') : v}
              </Badge>
            ),
          },
          { title: t('oc.status'), key: 'status', dataIndex: 'status', render: (v: string) => <StatusPill category="return" status={v} size="sm" /> },
          { title: t('oc.reason'), key: 'reason', dataIndex: 'reason', render: (v?: string) => <span className="text-xs text-surface-secondary max-w-[180px] break-words">{v || '—'}</span> },
          { title: t('oc.refundAmount'), key: 'refundAmount', dataIndex: 'refundAmount', render: (v?: number) => <span className="text-xs font-medium whitespace-nowrap">{v != null ? formatMoney(v) : '—'}</span> },
          {
            title: t('oc.refundStatus'),
            key: 'refundStatus',
            dataIndex: 'refundStatus',
            render: (v?: string) => {
              if (!v) return <span className="text-xs text-surface-muted">{runtimeRmaEnabled ? '—' : tx('oc.refundPendingMPhase')}</span>
              if (v === 'SUCCESS') return <Badge tone="warning" size="sm">{tx('oc.legacyRefundMarker')}</Badge>
              const tone = v === 'SUCCEEDED' ? 'success' : v === 'FAILED' ? 'danger' : 'warning'
              return <Badge tone={tone} size="sm">{v}</Badge>
            },
          },
          { title: t('common.actions'), key: 'actions', render: (_: any, r: any) => renderActions(r) },
        ]}
        dataSource={returns}
        rowKey="id"
        loading={returnsQuery.isLoading}
        error={returnsQuery.isError ? apiErrorMessage(returnsQuery.error, t, tx('oc.returnsLoadFailed')) : null}
        onRetry={() => returnsQuery.refetch()}
        caption={t('oc.returnRefundTitle')}
        expandable={{
          expandedRowRender: (r: any) => (
            <div className="space-y-3 text-xs">
              <div className="flex items-center gap-1 overflow-x-auto pb-1">
                {FLOW_STEPS.filter((s) => s in RETURN_STATUS_META).map((step, idx, arr) => {
                  const currentIdx = FLOW_STEPS.indexOf(r.status)
                  const stepIdx = FLOW_STEPS.indexOf(step)
                  const done = stepIdx <= currentIdx && currentIdx >= 0
                  return (
                    <div key={step} className="flex items-center shrink-0">
                      <div className={`px-2 py-1 rounded border ${done ? 'border-status-success-border bg-status-success-bg text-status-success' : 'border-surface-border bg-surface-subtle text-surface-muted'} ${step === r.status ? 'ring-2 ring-primary-300' : ''}`}>
                        {statusLabel('return', step)}
                      </div>
                      {idx < arr.length - 1 && <span className="mx-1 text-surface-muted">→</span>}
                    </div>
                  )
                })}
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-2 text-surface-secondary">
                <div><span className="text-surface-muted">{tx('oc.pickupTrackingNo')}: </span>{r.pickupTrackingNo || '—'}</div>
                <div><span className="text-surface-muted">{tx('oc.inspectionResult')}: </span>{r.inspectionResult || '—'}</div>
                <div><span className="text-surface-muted">{tx('oc.warehouseReceiptAt')}: </span>{formatDateTime(r.warehouseReceiptAt)}</div>
                <div><span className="text-surface-muted">{t('oc.createdAt')}: </span>{formatDateTime(r.createdAt)}</div>
                <div><span className="text-surface-muted">{t('oc.updatedAt')}: </span>{formatDateTime(r.updatedAt)}</div>
                <div><span className="text-surface-muted">{tx('oc.customerId')}: </span>{r.customerId || '—'}</div>
              </div>
            </div>
          ),
        }}
        empty={
          <EmptyState
            variant="empty"
            compact
            title={tx('oc.noReturns')}
            description={tx('oc.noReturnsDesc')}
          />
        }
        pagination={{
          current: page,
          pageSize,
          total: filteredCount,
          onChange: (p) => setPage(p),
        }}
      />

      {/* Create return modal with real order lookup */}
      <Modal
        open={createOpen}
        onClose={() => !createMut.isPending && setCreateOpen(false)}
        title={tx('oc.newReturnTitle')}
        size="lg"
        busy={createMut.isPending}
      >
        <form onSubmit={handleCreate} className="space-y-4">
          {createError && (
            <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{createError}</div>
          )}
          <div className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
            {tx('oc.createReturnHonestHint')}
          </div>
          <div className="flex flex-wrap items-end gap-2">
            <div className="flex-1 min-w-[200px]">
              <Input
                label={t('oc.orderNo')}
                value={createForm.orderNo}
                onChange={(e) => {
                  setCreateForm((prev) => ({ ...prev, orderNo: e.target.value, order: null }))
                  setLookupError(null)
                  setCreateErrors((prev) => ({ ...prev, orderNo: '' }))
                }}
                required
                error={createErrors.order || lookupError || undefined}
                placeholder={tx('oc.orderNoLookupPlaceholder')}
                disabled={createMut.isPending}
              />
            </div>
            <Button type="button" size="sm" variant="secondary" onClick={handleLookupOrder} loading={lookupLoading} disabled={createMut.isPending}>
              <Search className="w-3.5 h-3.5" aria-hidden="true" />
              {tx('oc.lookupOrder')}
            </Button>
          </div>

          {createForm.order && (
            <div className="rounded-md border border-surface-border bg-surface-subtle p-3 grid grid-cols-2 sm:grid-cols-4 gap-2 text-xs">
              <div><div className="text-surface-muted">{t('oc.orderId')}</div><div className="font-mono text-surface-ink break-all">{createForm.order.orderId}</div></div>
              <div><div className="text-surface-muted">{t('oc.customerId')}</div><div className="text-surface-ink break-all">{createForm.order.customerId}</div></div>
              <div><div className="text-surface-muted">{tx('oc.currency')}</div><div className="text-surface-ink">{createForm.order.currency}</div></div>
              <div><div className="text-surface-muted">{tx('oc.refundableAmount')}</div><div className="font-medium text-surface-ink">{formatMoney(createForm.order.totalAmount, createForm.order.currency)}</div></div>
            </div>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <Select
              label={t('oc.returnType')}
              value={createForm.returnType}
              onChange={(value) => setCreateForm((prev) => ({ ...prev, returnType: value }))}
              options={[
                { value: 'RETURN', label: t('oc.return') },
                { value: 'EXCHANGE', label: t('oc.exchange') },
              ]}
              disabled={createMut.isPending}
            />
            <Input
              label={t('oc.refundAmount')}
              type="number"
              min="0"
              step="0.01"
              max={createForm.order?.totalAmount}
              value={createForm.refundAmount}
              onChange={(e) => {
                setCreateForm((prev) => ({ ...prev, refundAmount: e.target.value }))
                setCreateErrors((prev) => ({ ...prev, refundAmount: '' }))
              }}
              required
              error={createErrors.refundAmount}
              hint={createForm.order ? tx('oc.refundLimitHint') : undefined}
              disabled={createMut.isPending || !createForm.order}
            />
          </div>
          <Input
            label={t('oc.reason')}
            value={createForm.reason}
            onChange={(e) => {
              setCreateForm((prev) => ({ ...prev, reason: e.target.value }))
              setCreateErrors((prev) => ({ ...prev, reason: '' }))
            }}
            required
            error={createErrors.reason}
            disabled={createMut.isPending}
          />
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="ghost" onClick={() => setCreateOpen(false)} disabled={createMut.isPending}>{t('common.cancel')}</Button>
            <Button type="submit" loading={createMut.isPending} disabled={!createForm.order}>{t('common.save')}</Button>
          </div>
        </form>
      </Modal>

      {/* Schedule pickup modal */}
      <Modal
        open={!!scheduleTarget}
        onClose={() => !scheduleMut.isPending && setScheduleTarget(null)}
        title={tx('oc.schedulePickupTitle')}
        size="sm"
        busy={scheduleMut.isPending}
      >
        <div className="space-y-4">
          {scheduleError && (
            <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{scheduleError}</div>
          )}
          <p className="text-xs text-surface-muted font-mono break-all">{scheduleTarget?.row?.returnNo}</p>
          <Input
            label={tx('oc.pickupTrackingNo')}
            value={trackingNo}
            onChange={(e) => { setTrackingNo(e.target.value); setScheduleError(null) }}
            required
            error={!trackingNo.trim() && scheduleError ? scheduleError : undefined}
            disabled={scheduleMut.isPending}
          />
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={() => setScheduleTarget(null)} disabled={scheduleMut.isPending}>{t('common.cancel')}</Button>
            <Button
              loading={scheduleMut.isPending}
              onClick={() => {
                if (!trackingNo.trim()) {
                  setScheduleError(tx('oc.trackingNoRequired'))
                  return
                }
                if (scheduleTarget?.row?.id != null) {
                  scheduleMut.mutate({ id: scheduleTarget.row.id, tracking: trackingNo.trim() })
                }
              }}
            >
              {tx('oc.confirmSchedulePickup')}
            </Button>
          </div>
        </div>
      </Modal>

      {/* Inspection modal */}
      <Modal
        open={!!inspectTarget}
        onClose={() => !inspectMut.isPending && setInspectTarget(null)}
        title={t('oc.inspectTitle')}
        size="sm"
        busy={inspectMut.isPending}
      >
        <div className="space-y-4">
          {inspectError && (
            <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{inspectError}</div>
          )}
          <p className="text-xs text-surface-muted">{tx('oc.inspectDesc')}</p>
          <p className="font-mono text-xs break-all">{inspectTarget?.row?.returnNo}</p>
          <Select
            label={tx('oc.inspectionResult')}
            value={inspectResult}
            onChange={setInspectResult}
            options={[
              { value: 'PASS', label: t('oc.inspectPass') },
              { value: 'PARTIAL', label: t('oc.inspectPartial') },
              { value: 'REJECT', label: t('oc.inspectReject') },
            ]}
            hint={tx('oc.inspectResultHint')}
            disabled={inspectMut.isPending}
          />
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={() => setInspectTarget(null)} disabled={inspectMut.isPending}>{t('common.cancel')}</Button>
            <Button
              loading={inspectMut.isPending}
              onClick={() => {
                if (inspectTarget?.row?.id != null) {
                  inspectMut.mutate({ id: inspectTarget.row.id, result: inspectResult })
                }
              }}
            >
              {tx('oc.confirmInspection')}
            </Button>
          </div>
        </div>
      </Modal>

      <ConfirmDialog
        open={!!confirmAction}
        title={confirmConfig?.title || ''}
        message={confirmConfig?.message || ''}
        confirmLabel={confirmConfig?.confirmLabel}
        danger={confirmConfig?.danger}
        busy={confirmBusy}
        onCancel={() => { if (!confirmBusy) { setConfirmAction(null); setConfirmError(null) } }}
        onConfirm={() => {
          if (!confirmAction?.row?.id) return
          if (confirmAction.type === 'approve') approveMut.mutate(confirmAction.row.id)
          else if (confirmAction.type === 'receive') receiveMut.mutate(confirmAction.row.id)
          else if (confirmAction.type === 'refund') refundMut.mutate(confirmAction.row.id)
          else closeMut.mutate(confirmAction.row.id)
        }}
      >
        {confirmError && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{confirmError}</div>
        )}
      </ConfirmDialog>
    </div>
  )
}
