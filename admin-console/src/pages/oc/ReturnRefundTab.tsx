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

const FLOW_STEPS = ['PENDING', 'APPROVED', 'PICKUP_SCHEDULED', 'RECEIVED', 'INSPECTED', 'REFUNDED', 'CLOSED']

type ConfirmAction = { type: 'approve' | 'receive' | 'close'; row: any }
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
  const canHandle = usePermission('oc:care:handle')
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
      setCreateError(reportError(err, tx('oc.returnCreateFailed', '退货单创建失败', 'Failed to create return request')))
    },
  })

  const approveMut = useMutation({
    mutationFn: (id: number) => returnApi.approve(id),
    onSuccess: () => { invalidateReturns(); toast.success(t('oc.returnApproved')); setConfirmAction(null); setConfirmError(null) },
    onError: (err: any) => { setConfirmError(reportError(err, tx('oc.returnApproveFailed', '退货审批失败', 'Failed to approve return'))) },
  })

  const scheduleMut = useMutation({
    mutationFn: ({ id, tracking }: { id: number; tracking: string }) => returnApi.schedulePickup(id, { trackingNo: tracking }),
    onSuccess: () => {
      invalidateReturns()
      toast.success(tx('oc.pickupScheduledSuccess', '取件已预约', 'Pickup scheduled'))
      setScheduleTarget(null)
      setTrackingNo('')
      setScheduleError(null)
    },
    onError: (err: any) => {
      setScheduleError(reportError(err, tx('oc.pickupScheduleFailed', '预约取件失败', 'Failed to schedule pickup')))
    },
  })

  const receiveMut = useMutation({
    mutationFn: (id: number) => returnApi.receive(id),
    onSuccess: () => { invalidateReturns(); toast.success(t('oc.returnReceived')); setConfirmAction(null); setConfirmError(null) },
    onError: (err: any) => { setConfirmError(reportError(err, tx('oc.returnReceiveFailed', '退货收货失败', 'Failed to receive return'))) },
  })

  const inspectMut = useMutation({
    mutationFn: ({ id, result }: { id: number; result: string }) => returnApi.inspect(id, { result }),
    onSuccess: () => {
      invalidateReturns()
      toast.success(t('oc.returnInspected') || tx('oc.returnInspected', '质检完成', 'Inspection recorded'))
      setInspectTarget(null)
      setInspectError(null)
    },
    onError: (err: any) => {
      setInspectError(reportError(err, tx('oc.returnInspectFailed', '退货质检失败', 'Failed to record inspection')))
    },
  })

  const closeMut = useMutation({
    mutationFn: (id: number) => returnApi.close(id),
    onSuccess: () => { invalidateReturns(); toast.success(t('oc.returnClosed')); setConfirmAction(null); setConfirmError(null) },
    onError: (err: any) => { setConfirmError(reportError(err, tx('oc.returnCloseFailed', '关闭退货单失败', 'Failed to close return'))) },
  })

  const handleLookupOrder = async () => {
    const orderNo = createForm.orderNo.trim()
    if (!orderNo) {
      setLookupError(tx('oc.orderNoRequired', '订单号必填', 'Order number is required'))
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
          ? apiErrorMessage(err, t, tx('oc.orderLookupFailed', '订单查询失败', 'Order lookup failed'))
          : tx('oc.orderNotFoundOrUnavailable', '未找到该订单（或订单缺少客户信息），请核对订单号。', 'Order not found (or customer info unavailable); verify the order number.'),
      )
    } finally {
      setLookupLoading(false)
    }
  }

  const handleCreate = (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const errors: Record<string, string> = {}
    if (!createForm.order) errors.order = tx('oc.lookupOrderFirst', '请先查询并确认订单', 'Look up and confirm the order first')
    const amount = Number(createForm.refundAmount)
    if (createForm.refundAmount === '' || Number.isNaN(amount) || amount <= 0) {
      errors.refundAmount = tx('oc.refundAmountInvalid', '退款金额必须大于 0', 'Refund amount must be greater than 0')
    } else if (createForm.order && amount > createForm.order.totalAmount + 0.0001) {
      errors.refundAmount = tx('oc.refundAmountExceeds', '退款金额不能超过订单可退金额', 'Refund amount cannot exceed the order amount')
    }
    if (!createForm.reason.trim()) errors.reason = tx('oc.reasonRequired', '请填写原因', 'Reason is required')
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
    if (!canHandle) return <span className="text-xs text-surface-muted">{tx('oc.readOnly', '只读', 'Read-only')}</span>
    const btns: React.ReactNode[] = []
    if (r.status === 'PENDING') {
      btns.push(
        <Button key="approve" size="sm" variant="secondary" onClick={() => { setConfirmError(null); setConfirmAction({ type: 'approve', row: r }) }}>
          {tx('oc.approveReturn', '审批通过', 'Approve')}
        </Button>,
      )
    }
    if (r.status === 'APPROVED') {
      btns.push(
        <Button key="pickup" size="sm" variant="secondary" onClick={() => { setTrackingNo(''); setScheduleError(null); setScheduleTarget({ row: r }) }}>
          {tx('oc.schedulePickup', '预约取件', 'Schedule pickup')}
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
      btns.push(
        <Button
          key="refund"
          size="sm"
          variant="secondary"
          disabled
          title={tx('oc.refundDeferredMPhase', '退款流程延后至 M 阶段，当前仅登记退货事实，不执行退款。', 'Refund execution is deferred to the M phase; this page only records return facts and does not execute refunds.')}
        >
          {tx('oc.refundMPhase', '退款（M 阶段延期）', 'Refund (deferred to M phase)')}
        </Button>,
      )
      btns.push(
        <Button key="close" size="sm" variant="ghost" onClick={() => { setConfirmError(null); setConfirmAction({ type: 'close', row: r }) }}>
          {tx('oc.closeReturnNoRefund', '关闭退货单', 'Close return')}
        </Button>,
      )
    }
    if (r.status === 'REFUNDED') {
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

  const confirmBusy = approveMut.isPending || receiveMut.isPending || closeMut.isPending
  const confirmConfig = confirmAction
    ? confirmAction.type === 'approve'
      ? {
          title: tx('oc.returnApproveConfirmTitle', '审批通过退货单 {{no}}？', 'Approve return {{no}}?').replace('{{no}}', confirmAction.row.returnNo || ''),
          message: tx('oc.returnApproveConfirmMessage', '审批后可预约取件；此操作仅登记退货流程，不执行退款。', 'After approval you can schedule pickup; this only records the return workflow, no refund is executed.'),
          confirmLabel: tx('oc.approveReturn', '审批通过', 'Approve'),
          danger: false,
        }
      : confirmAction.type === 'receive'
        ? {
            title: tx('oc.returnReceiveConfirmTitle', '确认已收到退货 {{no}}？', 'Confirm return {{no}} received?').replace('{{no}}', confirmAction.row.returnNo || ''),
            message: tx('oc.returnReceiveConfirmMessage', '确认仓库已收货后进入质检环节。', 'The return moves to inspection after warehouse receipt is confirmed.'),
            confirmLabel: t('oc.receive'),
            danger: false,
          }
        : {
            title: tx('oc.returnCloseConfirmTitle', '关闭退货单 {{no}}？', 'Close return {{no}}?').replace('{{no}}', confirmAction.row.returnNo || ''),
            message: tx('oc.returnCloseConfirmMessage', '关闭仅关闭退货登记单；退款流程延后至 M 阶段，本操作不会发起退款。', 'Closing only closes the return registration; refunds are deferred to the M phase and will not be executed here.'),
            confirmLabel: tx('oc.closeReturnNoRefund', '关闭退货单', 'Close return'),
            danger: false,
          }
    : null

  return (
    <div className="space-y-4">
      <div role="status" className="rounded-lg border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning flex items-start gap-2">
        <Info className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
        <span>
          {tx(
            'oc.returnMPhaseBanner',
            '退款流程延后至 M 阶段 (P0-23)：本页仅登记退货、审批、取件、收货与质检事实，不执行退款；已禁用的退款动作不会改变退款状态。',
            'Refund execution is deferred to the M phase (P0-23): this page only records return approval, pickup, receipt and inspection facts and never executes a refund; refund actions are disabled.',
          )}
        </span>
      </div>

      {!canHandle && (
        <div role="status" className="rounded-lg border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          {tx('oc.careReadOnlyHint', '当前角色只读：需要 oc:care:handle 才能审批、预约取件、收货或质检。', 'Read-only: oc:care:handle is required to approve, schedule pickup, receive or inspect.')}
        </div>
      )}

      {summaryQuery.isError && (
        <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error flex flex-wrap items-center justify-between gap-2">
          <span>{apiErrorMessage(summaryQuery.error, t, tx('oc.returnSummaryFailed', '退换货统计加载失败', 'Failed to load return summary'))}</span>
          <Button size="sm" variant="secondary" onClick={() => summaryQuery.refetch()}>{t('common.retry')}</Button>
        </div>
      )}

      <div className="grid grid-cols-2 sm:grid-cols-4 md:grid-cols-7 gap-3">
        {summaryCards.map((c) => (
          <Card key={c.key} className="p-3">
            <div className="text-xl font-bold text-surface-ink">{summaryQuery.isLoading || summaryQuery.isError || c.value == null ? '—' : c.value}</div>
            <div className="text-[11px] text-surface-muted">{c.label}</div>
          </Card>
        ))}
      </div>

      <div className="flex flex-wrap items-end gap-3">
        <div className="w-full sm:w-56">
          <Select
            label={tx('oc.filterByStatus', '按状态筛选', 'Filter by status')}
            value={statusFilter}
            onChange={(value) => { setStatusFilter(value); setPage(1) }}
            options={[
              { value: '', label: t('oc.allStatus') },
              ...FLOW_STEPS.filter((s) => s in RETURN_STATUS_META).map((s) => ({ value: s, label: statusLabel('return', s) })),
            ]}
          />
        </div>
        {canHandle && (
          <Button size="sm" onClick={() => { setCreateError(null); setCreateErrors({}); setLookupError(null); setCreateOpen(true) }}>
            <Plus className="w-3.5 h-3.5" aria-hidden="true" />
            {tx('oc.newReturn', '新建退货单', 'New return')}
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
                  className="font-mono text-xs text-primary-700 hover:underline dark:text-status-info break-all text-left"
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
            render: (v?: string) =>
              v ? (
                <Badge tone={v === 'SUCCESS' ? 'warning' : 'default'} size="sm">
                  {v === 'SUCCESS'
                    ? tx('oc.legacyRefundMarker', '遗留本地状态（非支付域退款）', 'Legacy local marker (not a payment refund)')
                    : v}
                </Badge>
              ) : (
                <span className="text-xs text-surface-muted">{tx('oc.refundPendingMPhase', '待 M 阶段', 'Pending M phase')}</span>
              ),
          },
          { title: t('common.actions'), key: 'actions', render: (_: any, r: any) => renderActions(r) },
        ]}
        dataSource={returns}
        rowKey="id"
        loading={returnsQuery.isLoading}
        error={returnsQuery.isError ? apiErrorMessage(returnsQuery.error, t, tx('oc.returnsLoadFailed', '退货单列表加载失败', 'Failed to load returns')) : null}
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
                <div><span className="text-surface-muted">{tx('oc.pickupTrackingNo', '取件单号', 'Pickup tracking No')}: </span>{r.pickupTrackingNo || '—'}</div>
                <div><span className="text-surface-muted">{tx('oc.inspectionResult', '质检结果', 'Inspection result')}: </span>{r.inspectionResult || '—'}</div>
                <div><span className="text-surface-muted">{tx('oc.warehouseReceiptAt', '收货时间', 'Warehouse receipt')}: </span>{formatDateTime(r.warehouseReceiptAt)}</div>
                <div><span className="text-surface-muted">{t('oc.createdAt')}: </span>{formatDateTime(r.createdAt)}</div>
                <div><span className="text-surface-muted">{t('oc.updatedAt')}: </span>{formatDateTime(r.updatedAt)}</div>
                <div><span className="text-surface-muted">{tx('oc.customerId', '客户', 'Customer')}: </span>{r.customerId || '—'}</div>
              </div>
            </div>
          ),
        }}
        empty={
          <EmptyState
            variant="empty"
            compact
            title={tx('oc.noReturns', '暂无退换货登记', 'No return requests')}
            description={tx('oc.noReturnsDesc', '可由售后工单创建退货/换货登记，或点击“新建退货单”。', 'Create a return/exchange from a care ticket or use "New return".')}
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
        title={tx('oc.newReturnTitle', '新建退换货登记', 'New return / exchange registration')}
        size="lg"
        busy={createMut.isPending}
      >
        <form onSubmit={handleCreate} className="space-y-4">
          {createError && (
            <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{createError}</div>
          )}
          <div className="rounded-lg border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
            {tx('oc.createReturnHonestHint', '此处仅登记退换货申请，不触发 Saga、不执行退款；请先按订单号查询真实订单。', 'This only registers a return/exchange request; it does not trigger a saga or execute a refund. Look up the real order by order number first.')}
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
                placeholder={tx('oc.orderNoLookupPlaceholder', '输入订单号后点击查询', 'Enter order number and look up')}
                disabled={createMut.isPending}
              />
            </div>
            <Button type="button" size="sm" variant="secondary" onClick={handleLookupOrder} loading={lookupLoading} disabled={createMut.isPending}>
              <Search className="w-3.5 h-3.5" aria-hidden="true" />
              {tx('oc.lookupOrder', '查询订单', 'Look up order')}
            </Button>
          </div>

          {createForm.order && (
            <div className="rounded-lg border border-surface-border bg-surface-subtle p-3 grid grid-cols-2 sm:grid-cols-4 gap-2 text-xs">
              <div><div className="text-surface-muted">{t('oc.orderId')}</div><div className="font-mono text-surface-ink break-all">{createForm.order.orderId}</div></div>
              <div><div className="text-surface-muted">{t('oc.customerId')}</div><div className="text-surface-ink break-all">{createForm.order.customerId}</div></div>
              <div><div className="text-surface-muted">{tx('oc.currency', '币种', 'Currency')}</div><div className="text-surface-ink">{createForm.order.currency}</div></div>
              <div><div className="text-surface-muted">{tx('oc.refundableAmount', '可退金额', 'Refundable amount')}</div><div className="font-medium text-surface-ink">{formatMoney(createForm.order.totalAmount, createForm.order.currency)}</div></div>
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
              hint={createForm.order ? tx('oc.refundLimitHint', '退款金额上限为订单可退金额（仅登记，不执行退款）', 'Maximum is the refundable order amount (recorded only; no refund executed)') : undefined}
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
        title={tx('oc.schedulePickupTitle', '预约取件', 'Schedule pickup')}
        size="sm"
        busy={scheduleMut.isPending}
      >
        <div className="space-y-4">
          {scheduleError && (
            <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{scheduleError}</div>
          )}
          <p className="text-xs text-surface-muted font-mono break-all">{scheduleTarget?.row?.returnNo}</p>
          <Input
            label={tx('oc.pickupTrackingNo', '取件单号', 'Pickup tracking No')}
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
                  setScheduleError(tx('oc.trackingNoRequired', '请填写取件单号', 'Pickup tracking number is required'))
                  return
                }
                if (scheduleTarget?.row?.id != null) {
                  scheduleMut.mutate({ id: scheduleTarget.row.id, tracking: trackingNo.trim() })
                }
              }}
            >
              {tx('oc.confirmSchedulePickup', '确认预约', 'Schedule pickup')}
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
            <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{inspectError}</div>
          )}
          <p className="text-xs text-surface-muted">{tx('oc.inspectDesc', '请选择退货商品质检结果：', 'Select the inspection result for the returned item:')}</p>
          <p className="font-mono text-xs break-all">{inspectTarget?.row?.returnNo}</p>
          <Select
            label={tx('oc.inspectionResult', '质检结果', 'Inspection result')}
            value={inspectResult}
            onChange={setInspectResult}
            options={[
              { value: 'PASS', label: t('oc.inspectPass') },
              { value: 'PARTIAL', label: t('oc.inspectPartial') },
              { value: 'REJECT', label: t('oc.inspectReject') },
            ]}
            hint={tx('oc.inspectResultHint', '质检结果会记录在退货单上；退款流程仍延后至 M 阶段。', 'The result is recorded on the return request; refunds remain deferred to the M phase.')}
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
              {tx('oc.confirmInspection', '确认质检', 'Confirm inspection')}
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
          else closeMut.mutate(confirmAction.row.id)
        }}
      >
        {confirmError && (
          <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{confirmError}</div>
        )}
      </ConfirmDialog>
    </div>
  )
}
