import { useEffect, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { Eye, RefreshCw, ShieldCheck } from 'lucide-react'
import api, { orderApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import Select from '@/components/ui/Select'
import EmptyState from '@/components/EmptyState'
import Badge from '@/components/ui/Badge'
import { StatusPill, isRiskActionable, useStatusLabel, useTx } from './tradeState'
import RiskDecisionDialog from './RiskDecisionDialog'

const STATUS_OPTIONS = ['PENDING_REVIEW', 'RISK_REVIEW', 'RISK_UNAVAILABLE']

export default function RiskReviewTab() {
  const { t } = useTranslation()
  const tx = useTx()
  const statusLabel = useStatusLabel()
  const navigate = useNavigate()
  const location = useLocation()
  const [searchParams, setSearchParams] = useSearchParams()
  const canRiskHandle = usePermission('oc:risk:handle')
  const [page, setPage] = useState(1)
  const [size] = useState(10)
  const [detailOrder, setDetailOrder] = useState<any>(null)
  const autoOpenedRef = useRef<string | null>(null)

  const statusParam = searchParams.get('status') || ''
  const orderNoParam = searchParams.get('orderNo') || ''
  const statusFilter = STATUS_OPTIONS.includes(statusParam) ? statusParam : ''

  const setParam = (key: string, value: string) => {
    const next = new URLSearchParams(searchParams)
    if (value) next.set(key, value)
    else next.delete(key)
    setSearchParams(next, { replace: true })
  }

  const { data, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ['risk-review-orders', page, size, statusFilter],
    queryFn: () =>
      api.get('/admin/api/v1/orders/risk-review', {
        params: { page: page - 1, size, ...(statusFilter ? { status: statusFilter } : {}) },
      }) as any,
  })

  const deepLinkQuery = useQuery({
    queryKey: ['risk-review-deeplink', orderNoParam],
    queryFn: () => orderApi.list({ page: 0, size: 100, search: orderNoParam }),
    enabled: !!orderNoParam,
    retry: false,
  })

  useEffect(() => {
    if (!orderNoParam) {
      autoOpenedRef.current = null
      return
    }
    if (autoOpenedRef.current === orderNoParam) return
    const match = (deepLinkQuery.data?.data || []).find(
      (o: any) => String(o?.orderNo || '').toLowerCase() === orderNoParam.toLowerCase()
    )
    if (match && (isRiskActionable(match.status) || match.status === 'REJECTED')) {
      autoOpenedRef.current = orderNoParam
      setDetailOrder(match)
    }
  }, [orderNoParam, deepLinkQuery.data])

  const orders = data?.data || []
  const total = data?.total || 0

  const columns = [
    {
      title: t('oc.orderNo'),
      dataIndex: 'orderNo',
      key: 'orderNo',
      render: (v: string, row: any) => (
        <button
          type="button"
          className="font-mono text-xs font-medium text-primary-700 hover:underline dark:text-status-info"
          onClick={(e) => {
            e.stopPropagation()
            navigate(`/oc/orders/${row.id}`, { state: { from: location.pathname + location.search } })
          }}
        >
          {v}
        </button>
      ),
    },
    {
      title: t('oc.status'),
      dataIndex: 'status',
      key: 'status',
      render: (s: string) => <StatusPill category="order" status={s} size="sm" />,
    },
    {
      title: t('oc.riskDecision'),
      dataIndex: 'riskDecision',
      key: 'riskDecision',
      render: (v?: string) => (v ? <StatusPill category="risk" status={v} size="sm" /> : <span className="text-xs text-surface-muted">—</span>),
    },
    {
      title: t('oc.customerId'),
      dataIndex: 'customerId',
      key: 'customerId',
      render: (v?: number | string) => (v != null ? v : '—'),
    },
    {
      title: t('oc.amount'),
      dataIndex: 'totalAmount',
      key: 'totalAmount',
      render: (v: number, r: any) => <span className="font-medium">{formatMoney(v, r.currency)}</span>,
    },
    {
      title: t('oc.createdAt'),
      dataIndex: 'createdAt',
      key: 'createdAt',
      render: (v?: string) => <span className="text-xs">{formatDateTime(v)}</span>,
    },
    {
      title: t('oc.actions'),
      key: 'actions',
      render: (_: any, row: any) => {
        const actionable = isRiskActionable(row.status)
        return (
          <div className="flex flex-wrap items-center gap-2">
            <Button
              size="sm"
              variant="ghost"
              aria-label={`${t('oc.details')} ${row.orderNo}`}
              onClick={(e) => {
                e.stopPropagation()
                navigate(`/oc/orders/${row.id}`, { state: { from: location.pathname + location.search } })
              }}
            >
              <Eye className="w-3.5 h-3.5" aria-hidden="true" />
              {t('oc.details')}
            </Button>
            {actionable && canRiskHandle && (
              <Button
                size="sm"
                variant="secondary"
                onClick={(e) => {
                  e.stopPropagation()
                  setDetailOrder(row)
                }}
              >
                <ShieldCheck className="w-3.5 h-3.5" aria-hidden="true" />
                {t('oc.review')}
              </Button>
            )}
            {actionable && !canRiskHandle && (
              <Badge tone="default" size="sm">{tx('oc.readOnly', '只读', 'Read-only')}</Badge>
            )}
          </div>
        )
      },
    },
  ]

  return (
    <div className="space-y-4">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <h2 className="text-base sm:text-lg font-semibold text-surface-ink">{t('oc.riskReviewWorkbench')}</h2>
          <p className="text-sm text-surface-muted">
            {tx(
              'oc.riskReviewUnifiedSubtitle',
              '统一风控待办：包含 PENDING_REVIEW、RISK_REVIEW 与 RISK_UNAVAILABLE（风控不可用）订单',
              'Unified risk queue: includes PENDING_REVIEW, RISK_REVIEW and RISK_UNAVAILABLE orders',
            )}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Button size="sm" variant="secondary" onClick={() => refetch()} loading={isFetching}>
            <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
            {t('common.refresh')}
          </Button>
          <div className="w-52">
            <Select
              aria-label={tx('oc.filterByStatus', '按状态筛选', 'Filter by status')}
              value={statusFilter}
              onChange={(value) => {
                setPage(1)
                setParam('status', value)
              }}
              options={[
                { value: '', label: t('oc.allStatus') },
                ...STATUS_OPTIONS.map((s) => ({
                  value: s,
                  label: statusLabel('order', s),
                })),
              ]}
            />
          </div>
        </div>
      </div>

      {orderNoParam && (
        <div role="status" className="rounded-lg border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info flex flex-wrap items-center justify-between gap-2">
          <span>{tx('oc.riskDeepLinkHint', '正在定位订单 {{orderNo}} 的风控待办', 'Locating risk task for order {{orderNo}}').replace('{{orderNo}}', orderNoParam)}</span>
          <button
            type="button"
            className="underline"
            onClick={() => {
              autoOpenedRef.current = null
              setParam('orderNo', '')
            }}
          >
            {t('common.clear')}
          </button>
        </div>
      )}

      {!canRiskHandle && (
        <div role="status" className="rounded-lg border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
          {tx('oc.riskNoPermission', '当前角色只读，需要风控处置权限（oc:risk:handle）', 'Read-only: risk handling permission (oc:risk:handle) is required')}
        </div>
      )}

      <DataTable
        columns={columns}
        dataSource={orders}
        rowKey="id"
        loading={isLoading}
        error={isError ? apiErrorMessage(error, t, tx('oc.riskQueueLoadFailed', '风控队列加载失败', 'Failed to load risk queue')) : null}
        onRetry={() => refetch()}
        caption={t('oc.riskReviewWorkbench')}
        empty={
          <EmptyState
            variant="empty"
            compact
            title={tx('oc.noRiskOrders', '暂无待处置风控订单', 'No risk orders awaiting action')}
            description={tx('oc.noRiskOrdersDesc', '当前筛选条件下没有 PENDING_REVIEW / RISK_REVIEW / RISK_UNAVAILABLE 订单。', 'No PENDING_REVIEW / RISK_REVIEW / RISK_UNAVAILABLE orders match the current filter.')}
          />
        }
        pagination={
          data
            ? {
                current: page,
                pageSize: size,
                total,
                onChange: (p) => setPage(p),
              }
            : undefined
        }
      />

      <RiskDecisionDialog
        open={!!detailOrder}
        order={detailOrder}
        onClose={() => {
          setDetailOrder(null)
          autoOpenedRef.current = null
          if (orderNoParam) {
            const next = new URLSearchParams(searchParams)
            next.delete('orderNo')
            setSearchParams(next, { replace: true })
          }
        }}
        onUpdated={() => refetch()}
      />
    </div>
  )
}
