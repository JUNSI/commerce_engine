import { useEffect, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { Eye, ShieldCheck } from 'lucide-react'
import api, { orderApi, riskReviewApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import FilterBar from '@/components/ui/FilterBar'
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

  const { data, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['risk-review-orders', page, size, statusFilter],
    queryFn: () =>
      api.get('/admin/api/v1/orders/risk-review', {
        params: { page: page - 1, size, ...(statusFilter ? { status: statusFilter } : {}) },
      }) as any,
  })

  const slaQuery = useQuery({
    queryKey: ['risk-review-sla'],
    queryFn: () => riskReviewApi.sla(),
    retry: false,
  })
  const slaItems = Array.isArray(slaQuery.data?.items) ? slaQuery.data.items : []
  const slaByOrderNo = new Map<string, any>(slaItems.map((item: any) => [String(item.orderNo), item]))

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
          className="font-mono text-xs font-medium text-status-info hover:underline "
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
      title: t('oc.riskSlaColumn', { defaultValue: 'SLA' }),
      key: 'sla',
      render: (_: any, row: any) => {
        const item = slaByOrderNo.get(String(row.orderNo))
        if (!item) return <span className="text-xs text-surface-muted">—</span>
        return (
          <div className="text-xs">
            <Badge tone={item.slaBreached ? 'danger' : 'success'} size="sm">
              {item.slaBreached
                ? t('oc.riskSlaOverdue', { defaultValue: 'BREACHED' })
                : t('oc.riskSlaOnTrack', { defaultValue: 'ON TRACK' })}
            </Badge>
            {item.slaDeadline && <div className="mt-0.5 text-surface-muted whitespace-nowrap">{formatDateTime(item.slaDeadline)}</div>}
          </div>
        )
      },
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
              <Badge tone="default" size="sm">{tx('oc.readOnly')}</Badge>
            )}
          </div>
        )
      },
    },
  ]

  return (
    <div className="space-y-4">
      <div className="overflow-hidden rounded-md border border-surface-border bg-surface-card">
        <div className="flex flex-col gap-2 border-b border-surface-border px-5 pt-5 pb-4 sm:flex-row sm:items-end sm:justify-between">
          <div className="min-w-0">
            <h2 className="flex items-center gap-2 text-[16px] font-semibold leading-snug text-surface-ink">
              <span className="h-4 w-0.5 shrink-0 rounded-full bg-gold-500" aria-hidden="true" />
              <span>{t('oc.riskReviewWorkbench')}</span>
            </h2>
          </div>
        </div>

        {!slaQuery.isError && (slaQuery.data || slaQuery.isLoading) && (
          <div role="status" className="mx-5 mb-3 mt-3 flex flex-wrap items-center gap-3 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
            <span className="font-medium">{t('oc.riskSlaTitle', { defaultValue: 'Review SLA' })}</span>
            {slaQuery.isLoading ? (
              <span>{t('common.loading')}</span>
            ) : (
              <>
                <span>{t('oc.riskSlaHours', { hours: slaQuery.data?.slaHours ?? '—', defaultValue: 'SLA {{hours}}h' })}</span>
                <span>{t('oc.riskSlaTotal', { total: slaQuery.data?.total ?? 0, defaultValue: 'Tracked: {{total}}' })}</span>
                <Badge tone={(slaQuery.data?.breached ?? 0) > 0 ? 'danger' : 'success'} size="sm">
                  {t('oc.riskSlaBreached', { count: slaQuery.data?.breached ?? 0, defaultValue: 'Breached: {{count}}' })}
                </Badge>
              </>
            )}
          </div>
        )}

        <FilterBar
          className="border-b-0 pt-0"
          left={(
            <div className="w-full sm:w-48">
              <Select
                label={t('oc.status')}
                aria-label={tx('oc.filterByStatus')}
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
          )}
        />

        {(orderNoParam || !canRiskHandle) && (
          <div className="space-y-2 border-b border-surface-border px-5 pb-4 pt-1">
            {orderNoParam && (
              <div role="status" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
                <span>{tx('oc.riskDeepLinkHint').replace('{{orderNo}}', orderNoParam)}</span>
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
              <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
                {tx('oc.riskNoPermission')}
              </div>
            )}
          </div>
        )}

        <DataTable
          embedded
          columns={columns}
          dataSource={orders}
          rowKey="id"
          loading={isLoading}
          error={isError ? apiErrorMessage(error, t, tx('oc.riskQueueLoadFailed')) : null}
          onRetry={() => refetch()}
          caption={t('oc.riskReviewWorkbench')}
          empty={
            <EmptyState
              variant="empty"
              compact
              title={tx('oc.noRiskOrders')}
              description={tx('oc.noRiskOrdersDesc')}
            />
          }
          pagination={
            data
              ? {
                  current: page,
                  pageSize: size,
                  total,
                  onChange: (p: number) => setPage(p),
                }
              : undefined
          }
        />
      </div>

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
