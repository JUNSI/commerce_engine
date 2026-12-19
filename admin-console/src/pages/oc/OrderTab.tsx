import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { Eye, RefreshCw, Search, ShieldAlert } from 'lucide-react'
import { orderApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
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
  const [searchParams, setSearchParams] = useSearchParams()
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

  const { data: orderData, isLoading, isError, error, refetch, isFetching } = useQuery({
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

  const openDetail = (row: any) => {
    navigate(`/oc/orders/${row.id}`, { state: { from: location.pathname + location.search } })
  }

  const columns = [
    {
      title: t('oc.orderNo'),
      key: 'orderNo',
      dataIndex: 'orderNo',
      render: (v: string, row: any) => (
        <button
          type="button"
          onClick={() => openDetail(row)}
          className="font-mono text-xs font-medium text-primary-700 hover:underline dark:text-status-info text-left break-all"
        >
          {v}
        </button>
      ),
    },
    { title: t('oc.status'), key: 'status', dataIndex: 'status', render: (v: string) => <StatusPill category="order" status={v} size="sm" /> },
    { title: t('oc.riskDecision'), key: 'riskDecision', dataIndex: 'riskDecision', render: (v?: string) => <StatusPill category="risk" status={v} size="sm" /> },
    { title: tx('oc.legacyPaymentStatus', '支付状态（遗留表）', 'Payment status (legacy)'), key: 'paymentStatus', dataIndex: 'paymentStatus', render: (v?: string) => <StatusPill category="payment" status={v} size="sm" /> },
    { title: t('oc.channel'), key: 'channel', dataIndex: 'channel', render: (v?: string) => v || '—' },
    { title: t('oc.customerId'), key: 'customerId', dataIndex: 'customerId', render: (v?: number) => (v != null ? v : '—') },
    { title: t('oc.customerExternalId'), key: 'customerExternalId', dataIndex: 'customerExternalId', render: (v?: string) => <span className="text-xs break-all">{v || '—'}</span> },
    { title: t('oc.storeCode'), key: 'storeCode', dataIndex: 'storeCode', render: (v?: string) => <span className="text-xs font-mono break-all">{v || '—'}</span> },
    { title: t('oc.boutiqueCode'), key: 'boutiqueCode', dataIndex: 'boutiqueCode', render: (v?: string) => <span className="text-xs font-mono break-all">{v || '—'}</span> },
    { title: t('oc.amount'), key: 'totalAmount', dataIndex: 'totalAmount', render: (v: number, r: any) => <span className="font-medium whitespace-nowrap">{formatMoney(v, r.currency)}</span> },
    { title: t('oc.createdAt'), key: 'createdAt', dataIndex: 'createdAt', render: (v?: string) => <span className="text-xs whitespace-nowrap">{formatDateTime(v)}</span> },
    {
      title: t('common.actions'),
      key: 'actions',
      render: (_: any, r: any) => (
        <div className="flex flex-wrap items-center gap-1.5">
          <Button size="sm" variant="ghost" onClick={() => openDetail(r)} aria-label={`${t('oc.details')} ${r.orderNo}`}>
            <Eye className="w-3.5 h-3.5" aria-hidden="true" />
            {t('oc.details')}
          </Button>
          {isRiskActionable(r.status) && (
            <Button
              size="sm"
              variant="secondary"
              onClick={() => navigate(`/oc/risk-review?orderNo=${encodeURIComponent(r.orderNo)}${r.status ? `&status=${encodeURIComponent(r.status)}` : ''}`)}
            >
              <ShieldAlert className="w-3.5 h-3.5" aria-hidden="true" />
              {tx('oc.goRiskReview', '去复核', 'Review risk')}
            </Button>
          )}
        </div>
      ),
    },
  ]

  return (
    <div className="space-y-4">
      <div className="flex flex-col gap-3 lg:flex-row lg:items-end lg:justify-between">
        <div className="flex flex-wrap items-end gap-3">
          <div className="w-full sm:w-52">
            <Select
              label={t('oc.status')}
              value={statusFilter}
              onChange={(value) => updateParams({ status: value || undefined, page: undefined })}
              options={[{ value: '', label: t('oc.allStatus') }, ...statusOptions]}
            />
          </div>
          <div className="w-full sm:w-72">
            <Input
              label={t('common.search')}
              aria-label={tx('oc.searchOrdersAria', '按订单号搜索订单', 'Search orders by order number')}
              placeholder={t('oc.searchOrders')}
              value={searchInput}
              onChange={(e) => setSearchInput(e.target.value)}
              className="min-w-0"
            />
          </div>
          <Button size="sm" variant="secondary" onClick={() => refetch()} loading={isFetching}>
            <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
            {t('common.refresh')}
          </Button>
        </div>
        <p className="text-xs text-surface-muted" role="status">
          {tx('oc.serverResultCount', '共 {{total}} 条（服务端筛选结果）', '{{total}} result(s) from server-side filtering').replace('{{total}}', String(total))}
        </p>
      </div>

      <DataTable
        columns={columns}
        dataSource={orders}
        rowKey="id"
        loading={isLoading}
        error={isError ? apiErrorMessage(error, t, tx('oc.ordersLoadFailed', '订单列表加载失败', 'Failed to load orders')) : null}
        onRetry={() => refetch()}
        caption={t('menu.orderMgmt')}
        empty={
          <EmptyState
            variant="empty"
            compact
            title={tx('oc.noOrders', '暂无订单', 'No orders')}
            description={tx('oc.noOrdersDesc', '当前筛选条件下暂无订单；可前往销售工作区通过可信报价创建订单。', 'No orders match the current filters. Create one from a trusted quote in the Sales Workspace.')}
          />
        }
        pagination={{
          current: page,
          pageSize,
          total,
          onChange: (p) => updateParams({ page: p > 1 ? String(p) : undefined }),
        }}
      />

      <div className="flex justify-end">
        <Button size="sm" variant="secondary" onClick={() => navigate('/commerce')}>
          <Search className="w-3.5 h-3.5" aria-hidden="true" />
          {tx('oc.goCreateOrder', '去销售工作区创建订单', 'Create order in Sales Workspace')}
        </Button>
      </div>
    </div>
  )
}
