import { useEffect, useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { AlertTriangle, Eye, Info } from 'lucide-react'
import { paymentIntentApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import Card from '@/components/ui/Card'
import Button from '@/components/ui/Button'
import FilterBar from '@/components/ui/FilterBar'
import DataTable from '@/components/ui/DataTable'
import Modal from '@/components/ui/Modal'
import Select from '@/components/ui/Select'
import Input from '@/components/ui/Input'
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
  const [searchParams, setSearchParams] = useSearchParams()
  const [statusFilter, setStatusFilter] = useState('')
  const initialSearch = searchParams.get('search') || ''
  const [searchInput, setSearchInput] = useState(initialSearch)
  const [search, setSearch] = useState(initialSearch)
  const [page, setPage] = useState(1)
  const [detailIntent, setDetailIntent] = useState<any>(null)
  const pageSize = 10

  useEffect(() => {
    const next = (searchParams.get('search') || '').trim()
    setSearchInput(next)
    setSearch(next)
    setPage(1)
  }, [searchParams])

  const applySearch = (raw: string) => {
    const next = raw.trim()
    setSearchInput(next)
    setSearch(next)
    setPage(1)
    const params = new URLSearchParams(searchParams)
    if (next) params.set('search', next)
    else params.delete('search')
    setSearchParams(params, { replace: true })
  }

  const { data: pageData, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['payment-intents-page', page, pageSize, statusFilter, search],
    queryFn: () => paymentIntentApi.page({
      page: page - 1,
      size: pageSize,
      status: statusFilter || undefined,
      search: search || undefined,
    }),
    retry: false,
  })
  const summaryQuery = useQuery({
    queryKey: ['payment-intents-summary'],
    queryFn: () => paymentIntentApi.summary(),
    retry: false,
  })

  const intents = useMemo(() => (Array.isArray(pageData?.content) ? pageData!.content : []), [pageData])
  const total = Number(pageData?.total || 0)
  const summary = summaryQuery.data as any

  const statValue = (key: string): string | number => {
    if (summaryQuery.isLoading || summaryQuery.isError || summary == null) return '—'
    const value = summary[key]
    return value == null ? '—' : value
  }
  const stats = {
    total: statValue('total'),
    succeeded: statValue('succeeded'),
    processing: statValue('processing'),
    unknown: statValue('unknown'),
    failed: statValue('failed'),
  }

  const methodStats = useMemo(() => {
    const map = new Map<string, { total: number; succeeded: number }>()
    intents.forEach((i: any) => {
      const key = i.paymentMethod || tx('oc.unknownMethod')
      const prev = map.get(key) || { total: 0, succeeded: 0 }
      prev.total += 1
      if (i.status === 'SUCCEEDED') prev.succeeded += 1
      map.set(key, prev)
    })
    return Array.from(map.entries()).map(([method, value]) => ({ method, ...value }))
  }, [intents, tx])

  const columns = [
    {
      title: tx('oc.intentNo'),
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
            className="font-mono text-xs text-status-info hover:underline  break-all text-left"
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
      title: tx('oc.merchant'),
      dataIndex: 'merchantId',
      key: 'merchantId',
      render: (v?: string) => <span className="text-xs break-all">{v || '—'}</span>,
    },
    {
      title: tx('oc.attemptCount'),
      key: 'attemptCount',
      render: (_: any, r: any) => r.attemptCount ?? r.attempts?.length ?? 0,
    },
    {
      title: tx('oc.sourceTag'),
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
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info flex flex-col sm:flex-row sm:items-center sm:justify-between gap-2">
        <div className="flex items-start gap-2">
          <Info className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
          <span>
            {tx('oc.paymentReadOnlyBanner')}
          </span>
        </div>
        <Button size="sm" variant="secondary" onClick={() => navigate('/commerce')} className="shrink-0">
          {t('menu.salesWorkspace')}
        </Button>
      </div>

      <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-5 gap-3">
        <Card className="p-3"><div className="text-xl font-bold text-surface-ink">{stats.total}</div><div className="text-xs text-surface-muted">{tx('oc.intentTotal')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-success">{stats.succeeded}</div><div className="text-xs text-surface-muted">{t('oc.success')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-warning">{stats.processing}</div><div className="text-xs text-surface-muted">{tx('oc.intentProcessing')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-warning">{stats.unknown}</div><div className="text-xs text-surface-muted">{tx('oc.intentUnknown')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-error">{stats.failed}</div><div className="text-xs text-surface-muted">{tx('oc.intentFailedClosed')}</div></Card>
      </div>
      <p className="text-xs text-surface-muted">
        {tx('oc.paymentStatsScope')}
      </p>

      {methodStats.length > 0 && (
        <Card title={tx('oc.paymentMethodDistribution')}>
          <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-3 gap-3">
            {methodStats.map((m) => (
              <div key={m.method} className="rounded-md border border-surface-border p-3">
                <div className="flex items-center justify-between gap-2 mb-1">
                  <span className="text-sm font-medium text-surface-ink break-all">{m.method}</span>
                  <Badge tone="default" size="sm">{m.total} {t('oc.transactions')}</Badge>
                </div>
                <div className="text-xs text-surface-muted">
                  {tx('oc.successDenominator')}: {m.succeeded} / {m.total}
                </div>
              </div>
            ))}
          </div>
        </Card>
      )}

      <div className="overflow-hidden rounded-md border border-surface-border bg-surface-card">
        <FilterBar
          left={(
            <>
              <div className="w-full sm:w-48">
                <Select
                  label={t('oc.status')}
                  aria-label={tx('oc.filterByStatus')}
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
              <div className="w-full sm:max-w-[320px] sm:flex-1">
                <Input
                  label={t('common.search')}
                  aria-label={tx('oc.paymentSearchPlaceholder')}
                  placeholder={tx('oc.paymentSearchPlaceholder')}
                  value={searchInput}
                  onChange={(e) => setSearchInput(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') {
                      e.preventDefault()
                      applySearch(searchInput)
                    }
                  }}
                  className="min-w-0"
                />
              </div>
              <Button size="sm" variant="secondary" onClick={() => applySearch(searchInput)}>
                {t('common.search')}
              </Button>
              {searchInput && (
                <Button size="sm" variant="ghost" onClick={() => applySearch('')}>
                  {t('common.clear')}
                </Button>
              )}
            </>
          )}
          right={(
            <>
              <span className="text-xs text-surface-muted" role="status">
                {tx('oc.serverResultCount').replace('{{total}}', String(total))}
              </span>
            </>
          )}
        />

        <DataTable
          embedded
          columns={columns}
          dataSource={intents}
          rowKey="intentNo"
          loading={isLoading}
          error={isError ? apiErrorMessage(error, t, tx('oc.paymentIntentLoadFailed')) : null}
          onRetry={() => refetch()}
          caption={tx('oc.paymentMonitorReadOnly')}
          empty={
            <EmptyState
              variant="empty"
              compact
              title={tx('oc.noPaymentIntents')}
              description={tx('oc.noPaymentIntentsDesc')}
            />
          }
        />

        {total > pageSize && (
          <div className="flex items-center justify-between gap-2 border-t border-surface-border px-5 py-3 text-xs text-surface-muted">
            <span>{page} / {Math.max(1, Math.ceil(total / pageSize))}</span>
            <div className="flex items-center gap-2">
              <Button size="sm" variant="secondary" disabled={page <= 1} onClick={() => setPage((p) => Math.max(1, p - 1))}>{t('common.previous')}</Button>
              <Button size="sm" variant="secondary" disabled={page >= Math.ceil(total / pageSize)} onClick={() => setPage((p) => p + 1)}>{t('common.next')}</Button>
            </div>
          </div>
        )}
      </div>

      <Modal
        open={!!detailIntent}
        onClose={() => setDetailIntent(null)}
        title={detailIntent ? `${tx('oc.paymentIntentDetail')} · ${detailIntent.intentNo}` : ''}
        size="2xl"
      >
        {detailIntent && (
          <div className="space-y-4 text-sm">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div className="rounded-md bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{tx('oc.intentNo')}</span>
                <span className="font-mono text-xs break-all text-right">{detailIntent.intentNo}</span>
              </div>
              <div className="rounded-md bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('oc.status')}</span>
                <StatusPill category="intent" status={detailIntent.status} size="sm" />
              </div>
              <div className="rounded-md bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('oc.orderNo')}</span>
                <span className="font-mono text-xs break-all text-right">{detailIntent.orderNo || '—'}</span>
              </div>
              <div className="rounded-md bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('commerce.quoteNo')}</span>
                <span className="font-mono text-xs break-all text-right">{detailIntent.quoteNo || '—'}</span>
              </div>
              <div className="rounded-md bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('oc.amount')}</span>
                <span className="font-medium">{formatMoney(detailIntent.amount, detailIntent.currency)}</span>
              </div>
              <div className="rounded-md bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('oc.method')}</span>
                <span>{detailIntent.paymentMethod || '—'}</span>
              </div>
              <div className="rounded-md bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{tx('oc.merchant')}</span>
                <span className="text-xs break-all text-right">{detailIntent.merchantId || '—'}</span>
              </div>
              <div className="rounded-md bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{tx('oc.sourceTag')}</span>
                {detailIntent.simulated ? <Badge tone="warning" size="sm">{t('integration.simulated')}</Badge> : <span className="text-xs text-surface-muted">—</span>}
              </div>
              <div className="rounded-md bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{tx('oc.policyRelease')}</span>
                <span className="font-mono text-xs break-all text-right">{detailIntent.policyReleaseId || '—'}</span>
              </div>
              <div className="rounded-md bg-surface-subtle p-3 flex justify-between gap-3">
                <span className="text-surface-muted">{t('oc.createdAt')}</span>
                <span className="text-xs text-right">{formatDateTime(detailIntent.createdAt)}</span>
              </div>
            </div>

            {Array.isArray(detailIntent.refund?.refunds) && detailIntent.refund.refunds.length > 0 ? (
              <div>
                <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-muted mb-2">
                  {tx('oc.refundsTitle')}
                </h3>
                <div className="overflow-x-auto rounded-md border border-surface-border">
                  <table className="w-full min-w-[520px] text-xs">
                    <thead className="bg-surface-subtle text-surface-secondary">
                      <tr>
                        <th scope="col" className="px-2 py-1.5 text-left">{tx('oc.refundNo')}</th>
                        <th scope="col" className="px-2 py-1.5 text-left">{t('oc.status')}</th>
                        <th scope="col" className="px-2 py-1.5 text-right">{t('oc.amount')}</th>
                        <th scope="col" className="px-2 py-1.5 text-left">{tx('oc.providerReference')}</th>
                        <th scope="col" className="px-2 py-1.5 text-left">{tx('oc.sourceTag')}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {detailIntent.refund.refunds.map((r: any, idx: number) => (
                        <tr key={r.refundNo ?? idx} className="border-t border-surface-border">
                          <td className="px-2 py-1.5 font-mono break-all">{r.refundNo || '—'}</td>
                          <td className="px-2 py-1.5">{r.status || '—'}</td>
                          <td className="px-2 py-1.5 text-right">{formatMoney(r.amount, r.currency)}</td>
                          <td className="px-2 py-1.5 font-mono break-all">{r.providerReference || '—'}</td>
                          <td className="px-2 py-1.5">{r.simulated ? <Badge tone="warning" size="sm">{t('integration.simulated')}</Badge> : '—'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            ) : (
              <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info flex items-start gap-2">
                <AlertTriangle className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
                <span>{detailIntent.refund?.allowed ? t('commerce.refundAvailableViaRma') : (detailIntent.refund?.reason || t('commerce.refundViaRmaHint'))}</span>
              </div>
            )}

            <div>
              <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-muted mb-2">
                {tx('oc.attemptHistory')}
              </h3>
              {Array.isArray(detailIntent.attempts) && detailIntent.attempts.length > 0 ? (
                <div className="overflow-x-auto rounded-md border border-surface-border">
                  <table className="w-full min-w-[640px] text-xs">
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
                <p className="text-xs text-surface-muted">{tx('oc.noAttempts')}</p>
              )}
            </div>
          </div>
        )}
      </Modal>
    </div>
  )
}
