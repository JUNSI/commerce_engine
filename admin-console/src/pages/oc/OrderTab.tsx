import { useEffect, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { Eye, ShieldAlert } from 'lucide-react'
import { orderApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { toast } from '@/utils/toast'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import FilterBar from '@/components/ui/FilterBar'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import EmptyState from '@/components/EmptyState'
import Badge from '@/components/ui/Badge'
import { ORDER_STATUS_META, StatusPill, isRiskActionable, useStatusLabel, useTx } from './tradeState'
import { isMarketplaceOrder, isPaidOrder } from './orderSource'

interface HeaderCheckboxProps {
  checked: boolean
  indeterminate: boolean
  disabled?: boolean
  ariaLabel: string
  onChange: () => void
}

function HeaderCheckbox({ checked, indeterminate, disabled = false, ariaLabel, onChange }: HeaderCheckboxProps) {
  const ref = useRef<HTMLInputElement>(null)
  useEffect(() => {
    if (ref.current) ref.current.indeterminate = indeterminate
  }, [indeterminate])
  return (
    <input
      ref={ref}
      type="checkbox"
      aria-label={ariaLabel}
      checked={checked}
      disabled={disabled}
      onChange={onChange}
      onClick={(event) => event.stopPropagation()}
      className="h-4 w-4 rounded border-surface-border-strong disabled:opacity-40"
    />
  )
}

type PendingAction =
  | { type: 'confirm'; row: any }
  | { type: 'cancel'; row: any }
  | { type: 'batch-confirm'; ids: number[]; count: number }
  | { type: 'batch-cancel'; ids: number[]; count: number }

export default function OrderTab() {
  const { t } = useTranslation()
  const tx = useTx()
  const statusLabel = useStatusLabel()
  const navigate = useNavigate()
  const location = useLocation()
  const qc = useQueryClient()
  const canHandle = usePermission('oc:order:handle')
  const [searchParams, setSearchParams] = useSearchParams()
  const [pendingAction, setPendingAction] = useState<PendingAction | null>(null)
  const [selectedIds, setSelectedIds] = useState<Set<number>>(new Set())
  const [actionBusy, setActionBusy] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const [searchInput, setSearchInput] = useState(searchParams.get('search') || '')
  const pageSize = 10

  const statusFilter = searchParams.get('status') || ''
  const search = searchParams.get('search') || ''
  const page = Math.max(1, Number(searchParams.get('page') || '1') || 1)

  const updateParams = (updates: Record<string, string | undefined>) => {
    setSearchParams((prev) => {
      const next = new URLSearchParams(prev)
      Object.entries(updates).forEach(([key, value]) => {
        if (value) next.set(key, value)
        else next.delete(key)
      })
      return next
    }, { replace: true })
  }

  useEffect(() => {
    setSearchInput(search)
  }, [search])

  useEffect(() => {
    const timer = window.setTimeout(() => {
      if (searchInput.trim() !== search) {
        updateParams({ search: searchInput.trim() || undefined, page: undefined })
      }
    }, 300)
    return () => window.clearTimeout(timer)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [searchInput])

  const { data: orderData, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['orders', page, pageSize, statusFilter, search],
    queryFn: () =>
      orderApi.list({
        page: page - 1,
        size: pageSize,
        status: statusFilter || undefined,
        search: search || undefined,
      }),
  })

  const orders = orderData?.data || []
  const total = orderData?.total || 0

  useEffect(() => {
    setSelectedIds(new Set())
  }, [page, statusFilter, search])

  const canConfirm = (row: any) => row?.status === 'DRAFT'
    && row?.riskDecision === 'PASS'
    && !isPaidOrder(row)
    && !isMarketplaceOrder(row)
  const canCancel = (row: any) => {
    if (!row?.status) return false
    if (isMarketplaceOrder(row) || isPaidOrder(row)) return false
    return ['DRAFT', 'PENDING_PAYMENT', 'CONFIRMED', 'RISK_REVIEW'].includes(row.status)
  }
  const canBulkSelect = (row: any) => canHandle && (canConfirm(row) || canCancel(row))
  const selectableOrders = orders.filter((row: any) => canBulkSelect(row))
  const selectedRows = orders.filter((row: any) => selectedIds.has(Number(row.id)))
  const confirmableSelected = selectedRows.filter((row: any) => canConfirm(row))
  const cancellableSelected = selectedRows.filter((row: any) => canCancel(row))
  const allSelectableSelected = selectableOrders.length > 0 && selectableOrders.every((row: any) => selectedIds.has(Number(row.id)))
  const someSelected = selectableOrders.some((row: any) => selectedIds.has(Number(row.id))) && !allSelectableSelected

  const toggleSelect = (id: number) => {
    setSelectedIds((prev) => {
      const next = new Set(prev)
      if (next.has(id)) next.delete(id)
      else next.add(id)
      return next
    })
  }

  const toggleSelectAll = () => {
    if (allSelectableSelected) {
      setSelectedIds(new Set())
    } else {
      setSelectedIds(new Set(selectableOrders.map((row: any) => Number(row.id))))
    }
  }

  const openBulkAction = (type: 'batch-confirm' | 'batch-cancel') => {
    const rows = type === 'batch-confirm' ? confirmableSelected : cancellableSelected
    const ids = rows.map((row: any) => Number(row.id)).filter((id: number) => Number.isFinite(id))
    if (ids.length === 0) return
    setActionError(null)
    setPendingAction({ type, ids, count: ids.length })
  }

  const statusOptions = Object.keys(ORDER_STATUS_META).map((key) => ({
    value: key,
    label: statusLabel('order', key),
  }))

  const channelLabel = (value?: string) => {
    if (!value) return '—'
    const normalized = String(value).trim().toLowerCase()
    const orderChannel = t(`oc.orderChannels.${normalized}`, { defaultValue: '' })
    if (orderChannel) return orderChannel
    const policyKey = `policy.channels.${normalized}`
    const translated = t(policyKey, { defaultValue: '' })
    return translated || value
  }

  const openDetail = (row: any) => {
    navigate(`/oc/orders/${row.id}`, { state: { from: location.pathname + location.search } })
  }

  const refreshOrderLists = () => {
    qc.invalidateQueries({ queryKey: ['orders'] })
    qc.invalidateQueries({ queryKey: ['sales-recent-orders'] })
    qc.invalidateQueries({ queryKey: ['sales-orders'] })
  }

  const handlePendingAction = async () => {
    if (!pendingAction) return
    if ((pendingAction.type === 'confirm' || pendingAction.type === 'cancel') && !pendingAction.row?.id) return
    const actionType = pendingAction.type
    setActionBusy(true)
    setActionError(null)
    try {
      if (pendingAction.type === 'confirm') {
        await orderApi.confirm(Number(pendingAction.row.id))
        toast.success(t('commerce.draftConfirmedNotice', { orderNo: pendingAction.row.orderNo }))
      } else if (pendingAction.type === 'cancel') {
        await orderApi.cancel(Number(pendingAction.row.id), t('commerce.cancelOrderReason', { defaultValue: 'Cancelled from Order Management' }))
        toast.success(t('commerce.orderCancelledNotice', { orderNo: pendingAction.row.orderNo }))
      } else if (pendingAction.type === 'batch-confirm') {
        const result = await orderApi.batchConfirm(pendingAction.ids)
        const count = Array.isArray(result) ? result.length : pendingAction.count
        toast.success(t('oc.batchConfirmSuccess', { count }))
        setSelectedIds(new Set())
      } else {
        const result = await orderApi.batchCancel(pendingAction.ids, t('oc.batchCancelReason'))
        const count = Array.isArray(result) ? result.length : pendingAction.count
        toast.success(t('oc.batchCancelSuccess', { count }))
        setSelectedIds(new Set())
      }
      setPendingAction(null)
      refreshOrderLists()
    } catch (err: any) {
      const fallbackKey = actionType === 'confirm'
        ? 'commerce.orderConfirmFailed'
        : actionType === 'cancel'
          ? 'commerce.orderCancelFailed'
          : actionType === 'batch-confirm'
            ? 'oc.batchConfirmFailed'
            : 'oc.batchCancelFailed'
      const msg = apiErrorMessage(err, t, fallbackKey)
      setActionError(msg)
      toast.error(msg)
      if (actionType === 'batch-confirm' || actionType === 'batch-cancel') {
        // A batch may have partially applied upstream; refresh the true list and clear stale selection.
        setPendingAction(null)
        setSelectedIds(new Set())
        refreshOrderLists()
      }
    } finally {
      setActionBusy(false)
    }
  }

  const baseColumns: import('@/components/ui/DataTable').Column<any>[] = [
    {
      title: t('oc.orderNo'),
      key: 'orderNo',
      dataIndex: 'orderNo',
      render: (v: string, row: any) => (
        <div className="min-w-0">
          <button
            type="button"
            onClick={() => openDetail(row)}
            className="whitespace-nowrap text-left font-mono text-[13px] font-semibold text-status-info hover:underline"
          >
            {v}
          </button>
          <div className="mt-1 whitespace-nowrap text-xs text-surface-muted">
            {formatDateTime(row.createdAt)}
            {row.storeCode ? ` · ${row.storeCode}` : ''}
            {row.boutiqueCode ? ` / ${row.boutiqueCode}` : ''}
          </div>
        </div>
      ),
    },
    { title: t('oc.status'), key: 'status', dataIndex: 'status', render: (v: string) => <StatusPill category="order" status={v} size="sm" /> },
    { title: t('oc.riskDecision'), key: 'riskDecision', dataIndex: 'riskDecision', render: (v?: string) => <StatusPill category="risk" status={v} size="sm" /> },
    { title: tx('oc.legacyPaymentStatus'), key: 'paymentStatus', dataIndex: 'paymentStatus', render: (v?: string) => <StatusPill category="payment" status={v} size="sm" /> },
    {
      title: t('oc.channel'),
      key: 'channel',
      dataIndex: 'channel',
      render: (v: string, r: any) => (
        <div className="flex flex-wrap items-center gap-1.5">
          <span className="whitespace-nowrap text-[13px] text-surface-secondary">{channelLabel(v)}</span>
          {isMarketplaceOrder(r) && (
            <Badge tone="default" size="sm" title={t('oc.marketplaceReadOnlyDetail', { channel: channelLabel(v) })}>
              {t('oc.marketplaceSynced')}
            </Badge>
          )}
        </div>
      ),
    },
    {
      title: t('oc.customerId'),
      key: 'customer',
      render: (_: any, r: any) => (
        <div className="whitespace-nowrap">
          <div className="font-mono text-xs text-surface-secondary">{r.customerId != null ? r.customerId : '—'}</div>
          {r.customerExternalId && <div className="mt-0.5 font-mono text-xs text-surface-muted">{r.customerExternalId}</div>}
        </div>
      ),
    },
    {
      title: t('oc.amount'),
      key: 'totalAmount',
      dataIndex: 'totalAmount',
      align: 'right',
      render: (v: number, r: any) => <span className="whitespace-nowrap font-medium tabular-nums text-surface-ink">{formatMoney(v, r.currency)}</span>,
    },
    {
      title: t('common.actions'),
      key: 'actions',
      sticky: 'right',
      align: 'right',
      render: (_: any, r: any) => (
        <div className="flex items-center justify-end gap-1.5 whitespace-nowrap">
          <Button size="sm" variant="ghost" onClick={() => openDetail(r)} aria-label={`${t('oc.details')} ${r.orderNo}`}>
            <Eye className="h-3.5 w-3.5" aria-hidden="true" />
            {t('oc.details')}
          </Button>
          {canHandle && canConfirm(r) && (
            <Button size="sm" variant="primary" onClick={() => { setActionError(null); setPendingAction({ type: 'confirm', row: r }) }}>
              {t('commerce.confirmDraft')}
            </Button>
          )}
          {canHandle && canCancel(r) && (
            <Button size="sm" variant="secondary" onClick={() => { setActionError(null); setPendingAction({ type: 'cancel', row: r }) }}>
              {t('commerce.cancelOrder')}
            </Button>
          )}
          {isRiskActionable(r.status) && !isMarketplaceOrder(r) && (
            <Button
              size="sm"
              variant="secondary"
              onClick={() => navigate(`/oc/risk-review?orderNo=${encodeURIComponent(r.orderNo)}${r.status ? `&status=${encodeURIComponent(r.status)}` : ''}`)}
            >
              <ShieldAlert className="h-3.5 w-3.5" aria-hidden="true" />
              {tx('oc.goRiskReview')}
            </Button>
          )}
        </div>
      ),
    },
  ]

  const selectionColumn: import('@/components/ui/DataTable').Column<any> = {
    title: (
      <HeaderCheckbox
        checked={allSelectableSelected}
        indeterminate={someSelected}
        disabled={selectableOrders.length === 0}
        ariaLabel={t('oc.selectAllOrders')}
        onChange={toggleSelectAll}
      />
    ),
    key: 'selection',
    width: 44,
    render: (_: any, r: any) => {
      const selectable = canBulkSelect(r)
      const id = Number(r.id)
      return (
        <input
          type="checkbox"
          aria-label={`${t('oc.selectOrder')} ${r.orderNo}`}
          checked={selectedIds.has(id)}
          disabled={!selectable}
          title={!selectable
            ? (isMarketplaceOrder(r)
                ? t('oc.marketplaceReadOnly')
                : isPaidOrder(r) ? t('oc.paidOrderActionUnavailable') : t('oc.orderNotBulkActionable'))
            : undefined}
          onChange={() => toggleSelect(id)}
          onClick={(event) => event.stopPropagation()}
          className="h-4 w-4 rounded border-surface-border-strong disabled:cursor-not-allowed disabled:opacity-40"
        />
      )
    },
  }
  const columns: import('@/components/ui/DataTable').Column<any>[] = canHandle
    ? [selectionColumn, ...baseColumns]
    : baseColumns

  const dialogTitle = !pendingAction
    ? ''
    : pendingAction.type === 'confirm'
      ? t('commerce.confirmDraftTitle', { orderNo: pendingAction.row?.orderNo || '' })
      : pendingAction.type === 'cancel'
        ? t('commerce.cancelOrderTitle', { orderNo: pendingAction.row?.orderNo || '' })
        : pendingAction.type === 'batch-confirm'
          ? t('oc.batchConfirmTitle', { count: pendingAction.count })
          : t('oc.batchCancelTitle', { count: pendingAction.count })
  const dialogMessage = !pendingAction
    ? ''
    : pendingAction.type === 'confirm'
      ? t('commerce.confirmDraftMessage')
      : pendingAction.type === 'cancel'
        ? t('commerce.cancelOrderMessage')
        : pendingAction.type === 'batch-confirm'
          ? t('oc.batchConfirmMessage')
          : t('oc.batchCancelMessage')
  const dialogConfirmLabel = !pendingAction
    ? t('common.confirm')
    : pendingAction.type === 'confirm'
      ? t('commerce.confirmDraft')
      : pendingAction.type === 'cancel'
        ? t('commerce.cancelOrder')
        : pendingAction.type === 'batch-confirm'
          ? t('oc.batchConfirm')
          : t('oc.batchCancel')

  return (
    <div className="overflow-hidden rounded-md border border-surface-border bg-surface-card">
      {actionError && (
        <div role="alert" className="m-4 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{actionError}</div>
      )}
      <FilterBar
        left={(
          <>
            <div className="w-full sm:w-48">
              <Select
                label={t('oc.status')}
                value={statusFilter}
                onChange={(value) => updateParams({ status: value || undefined, page: undefined })}
                options={[{ value: '', label: t('oc.allStatus') }, ...statusOptions]}
              />
            </div>
            <div className="w-full sm:max-w-[360px] sm:flex-1">
              <Input
                label={t('common.search')}
                aria-label={tx('oc.searchOrdersAria')}
                placeholder={t('oc.searchOrders')}
                value={searchInput}
                onChange={(e) => setSearchInput(e.target.value)}
                className="min-w-0"
              />
            </div>
          </>
        )}
        right={(
          <>
            <p className="text-xs text-surface-muted" role="status">
              {tx('oc.serverResultCount').replace('{{total}}', String(total))}
            </p>
          </>
        )}
      />

      {canHandle && (
        <div
          data-testid="orders-bulk-toolbar"
          className="flex flex-col gap-2 border-b border-surface-border bg-surface-subtle/30 px-5 py-3 sm:flex-row sm:items-center sm:justify-between"
        >
          <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
            <span role="status" aria-live="polite">
              {selectedRows.length > 0
                ? t('oc.selectedOrdersCount', { count: selectedRows.length })
                : t('oc.bulkSelectHint')}
            </span>
            {selectedRows.length > 0 && (
              <button
                type="button"
                onClick={() => setSelectedIds(new Set())}
                className="min-h-[32px] underline hover:text-surface-ink"
              >
                {t('oc.clearSelection')}
              </button>
            )}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Button
              size="sm"
              variant="secondary"
              data-testid="orders-batch-confirm"
              disabled={actionBusy || confirmableSelected.length === 0}
              onClick={() => openBulkAction('batch-confirm')}
            >
              {t('oc.batchConfirm')}{confirmableSelected.length > 0 ? ` (${confirmableSelected.length})` : ''}
            </Button>
            <Button
              size="sm"
              variant="secondary"
              data-testid="orders-batch-cancel"
              disabled={actionBusy || cancellableSelected.length === 0}
              onClick={() => openBulkAction('batch-cancel')}
            >
              {t('oc.batchCancel')}{cancellableSelected.length > 0 ? ` (${cancellableSelected.length})` : ''}
            </Button>
          </div>
        </div>
      )}

      <DataTable
        embedded
        columns={columns}
        dataSource={orders}
        rowKey="id"
        loading={isLoading}
        error={isError ? apiErrorMessage(error, t, tx('oc.ordersLoadFailed')) : null}
        onRetry={() => refetch()}
        caption={t('menu.tradeOrders')}
        empty={
          <EmptyState
            variant="empty"
            compact
            title={tx('oc.noOrders')}
            description={tx('oc.noOrdersDesc')}
          />
        }
        pagination={{
          current: page,
          pageSize,
          total,
          onChange: (p) => updateParams({ page: p > 1 ? String(p) : undefined }),
        }}
      />
      <ConfirmDialog
        open={!!pendingAction}
        title={dialogTitle}
        message={dialogMessage}
        confirmLabel={dialogConfirmLabel}
        danger={pendingAction?.type === 'cancel' || pendingAction?.type === 'batch-cancel'}
        busy={actionBusy}
        onCancel={() => { if (!actionBusy) setPendingAction(null) }}
        onConfirm={() => { void handlePendingAction() }}
      />
    </div>
  )
}
