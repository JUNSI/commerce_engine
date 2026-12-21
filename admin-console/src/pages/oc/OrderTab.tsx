import { useEffect, useState } from 'react'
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
import { ORDER_STATUS_META, StatusPill, isRiskActionable, useStatusLabel, useTx } from './tradeState'

export default function OrderTab() {
  const { t } = useTranslation()
  const tx = useTx()
  const statusLabel = useStatusLabel()
  const navigate = useNavigate()
  const location = useLocation()
  const qc = useQueryClient()
  const canHandle = usePermission('oc:order:handle')
  const [searchParams, setSearchParams] = useSearchParams()
  const [pendingAction, setPendingAction] = useState<{ type: 'confirm' | 'cancel'; row: any } | null>(null)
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
  const statusOptions = Object.keys(ORDER_STATUS_META).map((key) => ({
    value: key,
    label: statusLabel('order', key),
  }))

  const channelLabel = (value?: string) => {
    if (!value) return '—'
    const key = `policy.channels.${value}`
    const translated = t(key)
    return translated === key ? value : translated
  }

  const openDetail = (row: any) => {
    navigate(`/oc/orders/${row.id}`, { state: { from: location.pathname + location.search } })
  }

  const canCancel = (status?: string) => !!status && ['DRAFT', 'PENDING_PAYMENT', 'CONFIRMED', 'RISK_REVIEW'].includes(status)

  const refreshOrderLists = () => {
    qc.invalidateQueries({ queryKey: ['orders'] })
    qc.invalidateQueries({ queryKey: ['sales-recent-orders'] })
    qc.invalidateQueries({ queryKey: ['sales-orders'] })
  }

  const handlePendingAction = async () => {
    if (!pendingAction?.row?.id) return
    setActionBusy(true)
    setActionError(null)
    try {
      if (pendingAction.type === 'confirm') {
        await orderApi.confirm(Number(pendingAction.row.id))
        toast.success(t('commerce.draftConfirmedNotice', { orderNo: pendingAction.row.orderNo }))
      } else {
        await orderApi.cancel(Number(pendingAction.row.id), t('commerce.cancelOrderReason', { defaultValue: 'Cancelled from Sales Workspace' }))
        toast.success(t('commerce.orderCancelledNotice', { orderNo: pendingAction.row.orderNo }))
      }
      setPendingAction(null)
      refreshOrderLists()
    } catch (err: any) {
      const msg = apiErrorMessage(err, t, pendingAction.type === 'confirm' ? 'commerce.orderConfirmFailed' : 'commerce.orderCancelFailed')
      setActionError(msg)
      toast.error(msg)
    } finally {
      setActionBusy(false)
    }
  }

  const columns: import('@/components/ui/DataTable').Column<any>[] = [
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
    { title: t('oc.channel'), key: 'channel', dataIndex: 'channel', render: (v?: string) => <span className="whitespace-nowrap text-[13px] text-surface-secondary">{channelLabel(v)}</span> },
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
          {canHandle && r.status === 'DRAFT' && r.riskDecision === 'PASS' && (
            <Button size="sm" variant="primary" onClick={() => { setActionError(null); setPendingAction({ type: 'confirm', row: r }) }}>
              {t('commerce.confirmDraft')}
            </Button>
          )}
          {canHandle && canCancel(r.status) && (
            <Button size="sm" variant="secondary" onClick={() => { setActionError(null); setPendingAction({ type: 'cancel', row: r }) }}>
              {t('commerce.cancelOrder')}
            </Button>
          )}
          {isRiskActionable(r.status) && (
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
        title={pendingAction
          ? t(pendingAction.type === 'confirm' ? 'commerce.confirmDraftTitle' : 'commerce.cancelOrderTitle', { orderNo: pendingAction.row?.orderNo || '' })
          : ''}
        message={pendingAction
          ? t(pendingAction.type === 'confirm' ? 'commerce.confirmDraftMessage' : 'commerce.cancelOrderMessage')
          : ''}
        confirmLabel={pendingAction?.type === 'confirm' ? t('commerce.confirmDraft') : t('commerce.cancelOrder')}
        danger={pendingAction?.type === 'cancel'}
        busy={actionBusy}
        onCancel={() => { if (!actionBusy) setPendingAction(null) }}
        onConfirm={() => { void handlePendingAction() }}
      />
    </div>
  )
}
