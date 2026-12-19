import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate } from 'react-router-dom'
import { AlertTriangle, Eye, Info, RefreshCw } from 'lucide-react'
import { paymentIntentApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import Card from '@/components/ui/Card'
import Button from '@/components/ui/Button'
import DataTable from '@/components/ui/DataTable'
import Modal from '@/components/ui/Modal'
import Select from '@/components/ui/Select'
import Badge from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'
import { StatusPill, useStatusLabel, useTx } from './tradeState'

const INTENT_STATUSES = ['CREATED', 'PROCESSING', 'SUCCEEDED', 'FAILED', 'UNKNOWN', 'CLOSED']

export default function PaymentTab() {
  const { t } = useTranslation()
  const tx = useTx()
  const statusLabel = useStatusLabel()
  const navigate = useNavigate()
  const location = useLocation()
  const [statusFilter, setStatusFilter] = useState('')
  const [page, setPage] = useState(1)
  const [detailIntent, setDetailIntent] = useState<any>(null)
  const pageSize = 10

  const { data, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ['payment-intents-all'],
    queryFn: () => paymentIntentApi.list(),
    retry: false,
  })

  const intents = useMemo(() => (Array.isArray(data) ? data : []), [data])
  const filtered = useMemo(
    () => (statusFilter ? intents.filter((i: any) => String(i.status || '').toUpperCase() === statusFilter) : intents),
    [intents, statusFilter],
  )
  const pageRows = filtered.slice((page - 1) * pageSize, page * pageSize)

  const stats = useMemo(() => ({
    total: intents.length,
    succeeded: intents.filter((i: any) => i.status === 'SUCCEEDED').length,
    processing: intents.filter((i: any) => ['CREATED', 'PROCESSING'].includes(String(i.status))).length,
    unknown: intents.filter((i: any) => i.status === 'UNKNOWN').length,
    failed: intents.filter((i: any) => ['FAILED', 'CLOSED'].includes(String(i.status))).length,
  }), [intents])

  const methodStats = useMemo(() => {
    const map = new Map<string, { total: number; succeeded: number }>()
    intents.forEach((i: any) => {
      const key = i.paymentMethod || tx('oc.unknownMethod', '未指定', 'Unspecified')
      const prev = map.get(key) || { total: 0, succeeded: 0 }
      prev.total += 1
      if (i.status === 'SUCCEEDED') prev.succeeded += 1
      map.set(key, prev)
    })
    return Array.from(map.entries()).map(([method, value]) => ({ method, ...value }))
  }, [intents, tx])

  const columns = [
    {
      title: tx('oc.intentNo', '支付意图号', 'Intent No'),
      dataIndex: 'intentNo',
      key: 'intentNo',
      render: (v: string) => <span className="font-mono text-xs font-medium break-all">{v}</span>,
    },
    {
      title: t('oc.orderNo'),
      dataIndex: 'orderNo',
      key: 'orderNo',
      render: (v?: string) =>
        v ? (
          <button
            type="button"
            className="font-mono text-xs text-primary-700 hover:underline dark:text-status-info break-all text-left"
            onClick={(e) => {
              e.stopPropagation()
              navigate(`/oc/orders/${encodeURIComponent(v)}`, { state: { from: location.pathname + location.search } })
            }}
          >
            {v}
          </button>
        ) : '—',
    },
    {
      title: t('oc.status'),
      dataIndex: 'status',
      key: 'status',
      render: (s: string) => <StatusPill category="intent" status={s} size="sm" />,
    },
    {
      title: t('oc.amount'),
      dataIndex: 'amount',
      key: 'amount',
      render: (v: number, r: any) => <span className="font-medium whitespace-nowrap">{formatMoney(v, r.currency)}</span>,
    },
    {
      title: t('oc.method'),
      dataIndex: 'paymentMethod',
      key: 'paymentMethod',
      render: (v?: string) => v || '—',
    },
    {
      title: tx('oc.merchant', '商户', 'Merchant'),
      dataIndex: 'merchantId',
      key: 'merchantId',
      render: (v?: string) => <span className="text-xs break-all">{v || '—'}</span>,
    },
    {
      title: tx('oc.attemptCount', '尝试次数', 'Attempts'),
      key: 'attemptCount',
      render: (_: any, r: any) => r.attemptCount ?? r.attempts?.length ?? 0,
    },
    {
      title: tx('oc.sourceTag', '来源/模拟', 'Source / simulated'),
      key: 'simulated',
      render: (_: any, r: any) => (r.simulated ? <Badge tone="warning" size="sm">{t('integration.simulated')}</Badge> : <span className="text-xs text-surface-muted">—</span>),
    },
    {
      title: t('oc.createdAt'),
      dataIndex: 'createdAt',
      key: 'createdAt',
      render: (v?: string) => <span className="text-xs whitespace-nowrap">{formatDateTime(v)}</span>,
    },
    {
      title: t('common.actions'),
      key: 'actions',
      render: (_: any, r: any) => (
        <Button size="sm" variant="ghost" onClick={() => setDetailIntent(r)} aria-label={`${t('oc.viewDetail')} ${r.intentNo || ''}`}>
          <Eye className="w-3.5 h-3.5" aria-hidden="true" />
          {t('oc.viewDetail')}
        </Button>
      ),
    },
  ]

  return (
    <div className="space-y-4">
      <div role="status" className="rounded-lg border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2">
        <div className="flex items-start gap-2">
          <Info className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
          <span>
            {tx(
              'oc.paymentReadOnlyBanner',
              '支付监控为只读视图：展示 payment-intent 支付事实。旧“创建支付 / 标记已支付 / 退款”入口已移除；退款流程延后至 M 阶段。发起或查询支付请前往销售工作区。',
              'Payment monitoring is read-only and shows payment-intent facts. Legacy "create payment / mark paid / refund" actions are removed; refunds are deferred to the M phase. Use the Sales Workspace to create or query payments.',
            )}
          </span>
        </div>
        <Button size="sm" variant="secondary" onClick={() => navigate('/commerce')} className="shrink-0">
          {t('menu.salesWorkspace')}
        </Button>
      </div>

      <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-5 gap-3">
        <Card className="p-3"><div className="text-xl font-bold text-surface-ink">{stats.total}</div><div className="text-xs text-surface-muted">{tx('oc.intentTotal', '支付意图总数', 'Total intents')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-success">{stats.succeeded}</div><div className="text-xs text-surface-muted">{t('oc.success')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-warning">{stats.processing}</div><div className="text-xs text-surface-muted">{tx('oc.intentProcessing', '处理中/已创建', 'Processing / created')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-warning">{stats.unknown}</div><div className="text-xs text-surface-muted">{tx('oc.intentUnknown', '结果未知', 'Unknown')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-error">{stats.failed}</div><div className="text-xs text-surface-muted">{tx('oc.intentFailedClosed', '失败/关闭', 'Failed / closed')}</div></Card>
      </div>
      <p className="text-xs text-surface-muted">
        {tx(
          'oc.paymentStatsScope',
          '统计口径：当前接口返回的全部支付意图（服务端暂未提供分页/时间窗聚合，本页未按当前分页切片统计）。',
          'Scope: all payment intents returned by the API (server does not expose pagination/time-window aggregation yet; stats are not computed from the visible page only).',
        )}
      </p>

      {methodStats.length > 0 && (
        <Card title={tx('oc.paymentMethodDistribution', '支付方式分布（全部返回意图）', 'Payment method distribution (all returned intents)')}>
          <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-3 gap-3">
            {methodStats.map((m) => (
              <div key={m.method} className="rounded-lg border border-surface-border p-3">
                <div className="flex items-center justify-between gap-2 mb-1">
                  <span className="text-sm font-medium text-surface-ink break-all">{m.method}</span>
                  <Badge tone="default" size="sm">{m.total} {t('oc.transactions')}</Badge>
                </div>
                <div className="text-xs text-surface-muted">
                  {tx('oc.successDenominator', '成功', 'Succeeded')}: {m.succeeded} / {m.total}
                </div>
              </div>
            ))}
          </div>
        </Card>
      )}

      <Card>
        <div className="flex flex-wrap items-end justify-between gap-3 mb-4">
          <div className="w-full sm:w-52">
            <Select
              label={t('oc.status')}
              aria-label={tx('oc.filterByStatus', '按状态筛选', 'Filter by status')}
              value={statusFilter}
              onChange={(value) => {
                setStatusFilter(value)
                setPage(1)
              }}
              options={[
                { value: '', label: t('oc.allStatus') },
                ...INTENT_STATUSES.map((s) => ({ value: s, label: statusLabel('intent', s) })),
              ]}
            />
          </div>
          <Button size="sm" variant="secondary" onClick={() => refetch()} loading={isFetching}>
            <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
            {t('common.refresh')}
          </Button>
        </div>

        <DataTable
          columns={columns}
          dataSource={pageRows}
          rowKey="intentNo"
          loading={isLoading}
          error={isError ? apiErrorMessage(error, t, tx('oc.paymentIntentLoadFailed', '支付意图加载失败', 'Failed to load payment intents')) : null}
          onRetry={() => refetch()}
          caption={tx('oc.paymentMonitorReadOnly', '支付意图只读监控', 'Read-only payment intent monitor')}
          empty={
            <EmptyState
              variant="empty"
              compact
              title={tx('oc.noPaymentIntents', '暂无支付意图', 'No payment intents')}
              description={tx('oc.noPaymentIntentsDesc', '支付意图只能由销售工作区的可信报价/订单创建；本页不提供直接创建支付入口。', 'Payment intents can only be created from a trusted quote/order in the Sales Workspace; direct payment creation is not available here.')}
            />
          }
        />

        <div className="flex flex-wrap items-center justify-between gap-2 mt-3 text-xs text-surface-muted">
          <span>
            {tx('oc.clientPagingNotice', `当前筛选 {shown} / {total} 条，客户端分页（接口一次返回全部意图）`, `Showing {shown} of {total} filtered intents; client-side paging (API returns all intents)`)
              .replace('{shown}', String(filtered.length))
              .replace('{total}', String(intents.length))}
          </span>
          {filtered.length > pageSize && (
            <div className="flex items-center gap-2">
              <Button size="sm" variant="secondary" disabled={page <= 1} onClick={() => setPage((p) => Math.max(1, p - 1))}>{t('common.previous')}</Button>
              <span>{page} / {Math.max(1, Math.ceil(filtered.length / pageSize))}</span>
              <Button size="sm" variant="secondary" disabled={page >= Math.ceil(filtered.length / pageSize)} onClick={() => setPage((p) => p + 1)}>{t('common.next')}</Button>
            </div>
          )}
        </div>
      </Card>

      <Modal
        open={!!detailIntent}
        onClose={() => setDetailIntent(null)}
        title={detailIntent ? `${tx('oc.paymentIntentDetail', '支付意图详情', 'Payment intent detail')} · ${detailIntent.intentNo}` : ''}
        size="2xl"
      >
        {detailIntent && (
          <div className="space-y-4 text-sm">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div className="rounded-lg bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{tx('oc.intentNo', '支付意图号', 'Intent No')}</span>
                <span className="font-mono text-xs break-all text-right">{detailIntent.intentNo}</span>
              </div>
              <div className="rounded-lg bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('oc.status')}</span>
                <StatusPill category="intent" status={detailIntent.status} size="sm" />
              </div>
              <div className="rounded-lg bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('oc.orderNo')}</span>
                <span className="font-mono text-xs break-all text-right">{detailIntent.orderNo || '—'}</span>
              </div>
              <div className="rounded-lg bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('commerce.quoteNo')}</span>
                <span className="font-mono text-xs break-all text-right">{detailIntent.quoteNo || '—'}</span>
              </div>
              <div className="rounded-lg bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('oc.amount')}</span>
                <span className="font-medium">{formatMoney(detailIntent.amount, detailIntent.currency)}</span>
              </div>
              <div className="rounded-lg bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('oc.method')}</span>
                <span>{detailIntent.paymentMethod || '—'}</span>
              </div>
              <div className="rounded-lg bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{tx('oc.merchant', '商户', 'Merchant')}</span>
                <span className="text-xs break-all text-right">{detailIntent.merchantId || '—'}</span>
              </div>
              <div className="rounded-lg bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{tx('oc.sourceTag', '来源/模拟', 'Source / simulated')}</span>
                {detailIntent.simulated ? <Badge tone="warning" size="sm">{t('integration.simulated')}</Badge> : <span className="text-xs text-surface-muted">—</span>}
              </div>
              <div className="rounded-lg bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{tx('oc.policyRelease', '政策发布号', 'Policy release')}</span>
                <span className="font-mono text-xs break-all text-right">{detailIntent.policyReleaseId || '—'}</span>
              </div>
              <div className="rounded-lg bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('oc.createdAt')}</span>
                <span className="text-xs text-right">{formatDateTime(detailIntent.createdAt)}</span>
              </div>
            </div>

            <div role="status" className="rounded-lg border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info flex items-start gap-2">
              <AlertTriangle className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
              <span>{t('commerce.refundDeferred')}</span>
            </div>

            <div>
              <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-muted mb-2">
                {tx('oc.attemptHistory', '支付尝试记录', 'Payment attempts')}
              </h3>
              {Array.isArray(detailIntent.attempts) && detailIntent.attempts.length > 0 ? (
                <div className="overflow-x-auto rounded-lg border border-surface-border">
                  <table className="w-full min-w-[640px] text-xs">
                    <thead className="bg-surface-subtle text-surface-secondary">
                      <tr>
                        <th scope="col" className="px-2 py-1.5 text-left">{t('commerce.attemptNo')}</th>
                        <th scope="col" className="px-2 py-1.5 text-left">{t('commerce.provider')}</th>
                        <th scope="col" className="px-2 py-1.5 text-left">{t('oc.status')}</th>
                        <th scope="col" className="px-2 py-1.5 text-left">{tx('oc.providerReference', '渠道引用', 'Provider ref')}</th>
                        <th scope="col" className="px-2 py-1.5 text-left">{tx('oc.responseCode', '响应码', 'Response code')}</th>
                        <th scope="col" className="px-2 py-1.5 text-left">{t('oc.createdAt')}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {detailIntent.attempts.map((a: any, idx: number) => (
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
              ) : (
                <p className="text-xs text-surface-muted">{tx('oc.noAttempts', '暂无支付尝试记录', 'No payment attempts')}</p>
              )}
            </div>
          </div>
        )}
      </Modal>
    </div>
  )
}
