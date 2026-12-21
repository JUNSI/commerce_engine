import NativeSelect from '@/components/ui/NativeSelect'
import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import {
  AlertTriangle,
  CheckCircle,
  ChevronDown,
  ExternalLink,
  HelpCircle,
  RefreshCw,
  Search,
  XCircle,
} from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import StatusInline from '@/components/ui/StatusInline'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Pagination from '@/components/ui/Pagination'
import { avApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'

type ReconStatus = 'matched' | 'mismatch' | 'unmatched' | 'pending' | 'closed' | 'confirmed' | 'adjusted' | 'unknown'

interface ReconciliationRow {
  id: string
  reconciliationNo: string
  channel: string
  adapterVendor: string
  orderNo: string
  paymentNo: string
  refundNo: string
  statementRef: string
  matchType: string
  currency: string
  platformAmount?: number
  channelAmount?: number
  diffAmount?: number
  status: ReconStatus
  rawStatus: string
  remark: string
  createdAt: string
  updatedAt: string
}

const statusConfig: Record<ReconStatus, {
  icon: typeof CheckCircle
  tone: BadgeTone
  labelKey: string
  fallback: string
}> = {
  matched: { icon: CheckCircle, tone: 'success', labelKey: 'av.reconStatusMatched', fallback: 'Matched' },
  mismatch: { icon: AlertTriangle, tone: 'warning', labelKey: 'av.reconStatusMismatch', fallback: 'Mismatch' },
  unmatched: { icon: XCircle, tone: 'danger', labelKey: 'av.reconStatusUnmatched', fallback: 'Unmatched' },
  pending: { icon: RefreshCw, tone: 'default', labelKey: 'av.reconStatusPending', fallback: 'Pending' },
  closed: { icon: CheckCircle, tone: 'default', labelKey: 'av.reconStatusClosed', fallback: 'Closed' },
  confirmed: { icon: CheckCircle, tone: 'info', labelKey: 'av.reconStatusConfirmed', fallback: 'Confirmed' },
  adjusted: { icon: CheckCircle, tone: 'info', labelKey: 'av.reconStatusAdjusted', fallback: 'Adjusted' },
  unknown: { icon: HelpCircle, tone: 'default', labelKey: 'trace.unknown', fallback: 'Unknown' },
}

function normalizeStatus(value: unknown): ReconStatus {
  const status = typeof value === 'string' ? value.toLowerCase() : ''
  if (status === 'matched') return 'matched'
  if (status === 'mismatch' || status === 'discrepancy') return 'mismatch'
  if (status === 'missing' || status === 'unmatched') return 'unmatched'
  if (status === 'pending') return 'pending'
  if (status === 'closed') return 'closed'
  if (status === 'confirmed') return 'confirmed'
  if (status === 'adjusted') return 'adjusted'
  return 'unknown'
}

function toOptionalNumber(value: unknown): number | undefined {
  if (value === null || value === undefined || value === '') return undefined
  const n = Number(value)
  return Number.isFinite(n) ? n : undefined
}

function normalizeRows(rawRows: unknown[]): ReconciliationRow[] {
  return rawRows.map((entry, index) => {
    const raw = (entry && typeof entry === 'object' ? entry : {}) as Record<string, any>
    const rawStatus = raw.status === null || raw.status === undefined ? '' : String(raw.status)
    const reconciliationNo = raw.reconciliationNo ? String(raw.reconciliationNo) : raw.id ? String(raw.id) : `row-${index}`
    return {
      id: String(raw.id ?? reconciliationNo),
      reconciliationNo,
      channel: raw.channel ? String(raw.channel) : '—',
      adapterVendor: raw.adapterVendor ? String(raw.adapterVendor) : raw.source ? String(raw.source) : '—',
      orderNo: raw.orderNo ? String(raw.orderNo) : '',
      paymentNo: raw.paymentNo ? String(raw.paymentNo) : '',
      refundNo: raw.refundNo ? String(raw.refundNo) : '',
      statementRef: raw.statementRef ? String(raw.statementRef) : '',
      matchType: raw.matchType ? String(raw.matchType) : '',
      currency: raw.currency ? String(raw.currency) : 'CNY',
      platformAmount: toOptionalNumber(raw.platformAmount),
      channelAmount: toOptionalNumber(raw.channelAmount),
      diffAmount: toOptionalNumber(raw.diffAmount),
      status: normalizeStatus(raw.status),
      rawStatus,
      remark: raw.remark ? String(raw.remark) : '',
      createdAt: raw.createdAt ? String(raw.createdAt) : raw.lastRun ? String(raw.lastRun) : '',
      updatedAt: raw.updatedAt ? String(raw.updatedAt) : '',
    }
  })
}

export default function ReconciliationDashboard() {
  const { t } = useTranslation()
  const [page, setPage] = useState(1)
  const [pageSize, setPageSize] = useState(20)
  const [statusFilter, setStatusFilter] = useState('')
  const [searchInput, setSearchInput] = useState('')
  const [search, setSearch] = useState('')
  const [expandedId, setExpandedId] = useState<string | null>(null)

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setSearch((prev) => {
        const next = searchInput.trim()
        if (prev !== next) setPage(1)
        return next
      })
    }, 350)
    return () => window.clearTimeout(timer)
  }, [searchInput])

  const { data: reconRes, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['avReconciliation', page, pageSize, statusFilter, search],
    queryFn: () => avApi.reconciliation({
      page: page - 1,
      size: pageSize,
      status: statusFilter || undefined,
      search: search || undefined,
    }),
  })
  const summaryQuery = useQuery({
    queryKey: ['avReconciliationSummary'],
    queryFn: () => avApi.reconciliationSummary(),
  })

  const rawResponse: any = reconRes
  const rawRows = Array.isArray(rawResponse?.content)
    ? rawResponse.content
    : Array.isArray(rawResponse?.data)
      ? rawResponse.data
      : Array.isArray(rawResponse?.data?.content)
        ? rawResponse.data.content
        : Array.isArray(rawResponse?.data?.data)
          ? rawResponse.data.data
          : []
  const rows = useMemo(() => normalizeRows(rawRows), [rawRows])
  const totalNumber = Number(rawResponse?.total ?? rawResponse?.data?.total)
  const total = Number.isFinite(totalNumber) && totalNumber >= 0 ? totalNumber : rows.length
  const source = rawResponse?.source || rawResponse?.data?.source || 'PAYMENT_RUNTIME'
  const runtimeEnabled = rawResponse?.enabled ?? rawResponse?.data?.enabled
  const summary = summaryQuery.data as any
  const summaryCounts = summary?.counts || {}
  const summaryTotal = Number(summary?.total)

  const changePage = (nextPage: number) => {
    setPage(nextPage)
    setExpandedId(null)
  }

  const statCards = [
    { key: 'total', label: t('av.reconciliationSummaryTotal', { defaultValue: 'Total records' }), value: Number.isFinite(summaryTotal) ? summaryTotal : '—', cls: 'text-surface-ink' },
    { key: 'MATCHED', label: t('av.reconStatusMatched', { defaultValue: 'Matched' }), value: summaryCounts.MATCHED ?? '—', cls: 'text-status-success' },
    { key: 'DISCREPANCY', label: t('av.reconStatusMismatch', { defaultValue: 'Mismatch' }), value: summaryCounts.DISCREPANCY ?? '—', cls: 'text-status-warning' },
    { key: 'UNMATCHED', label: t('av.reconStatusUnmatched', { defaultValue: 'Unmatched' }), value: summaryCounts.UNMATCHED ?? '—', cls: 'text-status-error' },
  ]

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="min-w-0">
          <h2 className="text-lg font-semibold text-surface-ink">
            {t('av.reconciliationTitle', { defaultValue: 'Reconciliation Dashboard' })}
          </h2>
          <p className="text-sm text-surface-muted mt-1 break-words">
            {t('av.reconciliationSourceNote', {
              defaultValue: 'Tenant-scoped reconciliation records from Payment Runtime (authoritative statement matching). Status filters and pagination are applied server-side.',
            })}
          </p>
        </div>
        <Badge tone="info" size="sm">{source}</Badge>
      </div>

      {runtimeEnabled === false && (
        <div role="note" className="rounded-md border border-status-warning-border bg-status-warning-bg p-3 text-xs text-status-warning">
          {t('av.reconciliationDisabledNote', {
            defaultValue: 'Statement import is disabled in this environment (ce.reconciliation.enabled=false); existing records are still shown read-only.',
          })}
        </div>
      )}

      {isLoading && (
        <div role="status" aria-busy="true" className="space-y-4">
          <span className="sr-only">{t('common.loading')}</span>
          <div className="rounded-md border border-surface-border bg-surface-card p-4 space-y-3">
            {Array.from({ length: 5 }).map((_, index) => (
              <div key={index} className="h-9 w-full rounded bg-surface-subtle animate-pulse" />
            ))}
          </div>
        </div>
      )}

      {!isLoading && isError && (
        <Card>
          <PageState
            state="error"
            title={t('av.reconciliationLoadError', { defaultValue: 'Failed to load reconciliation records' })}
            description={apiErrorMessage(error, t, 'av.reconciliationLoadError')}
            onRetry={() => void refetch()}
          />
        </Card>
      )}

      {!isLoading && !isError && (
        <>
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
            {statCards.map((card) => (
              <Card key={card.key} bodyClassName="p-4">
                <div className={`text-2xl font-bold tabular-nums ${card.cls}`}>{card.value}</div>
                <div className="text-xs text-surface-muted mt-0.5">{card.label}</div>
              </Card>
            ))}
          </div>

          <Card
            title={t('av.reconciliationListTitle', { defaultValue: 'Reconciliation Records' })}
            extra={
              <div className="flex flex-wrap items-center gap-2">
                <div className="relative w-full sm:w-72">
                  <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-surface-muted" aria-hidden="true" />
                  <input
                    type="search"
                    value={searchInput}
                    onChange={(e) => setSearchInput(e.target.value)}
                    placeholder={t('av.reconciliationSearch', { defaultValue: 'Search recon/order/payment/refund no.' })}
                    aria-label={t('av.reconciliationSearch', { defaultValue: 'Search recon/order/payment/refund no.' })}
                    className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card pl-9 pr-3 py-2 text-sm text-surface-ink placeholder:text-surface-muted focus:outline-none focus:ring-2 focus:ring-status-info/30"
                  />
                </div>
                <label htmlFor="recon-status-filter" className="sr-only">
                  {t('av.reconciliationStatus', { defaultValue: 'Status' })}
                </label>
                <NativeSelect
                  id="recon-status-filter"
                  aria-label={t('av.reconciliationStatus', { defaultValue: 'Status' })}
                  value={statusFilter}
                  onChange={(e) => {
                    setStatusFilter(e.target.value)
                    setPage(1)
                    setExpandedId(null)
                  }}
                  className="min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink focus:outline-none focus:ring-2 focus:ring-status-info/30"
                >
                  <option value="">{t('common.all', { defaultValue: 'All' })}</option>
                  <option value="MATCHED">{t('av.reconStatusMatched', { defaultValue: 'Matched' })}</option>
                  <option value="DISCREPANCY">{t('av.reconStatusMismatch', { defaultValue: 'Mismatch' })}</option>
                  <option value="UNMATCHED">{t('av.reconStatusUnmatched', { defaultValue: 'Unmatched' })}</option>
                  <option value="CLOSED">{t('av.reconStatusClosed', { defaultValue: 'Closed' })}</option>
                </NativeSelect>
              </div>
            }
          >
            {rows.length === 0 && (
              <EmptyState
                variant="empty"
                title={t('av.reconciliationEmpty', { defaultValue: 'No reconciliation records found' })}
                description={search || statusFilter
                  ? t('av.reconciliationFilterEmptyHint', { defaultValue: 'No records match the current search or status filter.' })
                  : t('av.reconciliationEmptyHint', {
                      defaultValue: 'Reconciliation records from Payment Runtime will appear here after statement import.',
                    })}
              />
            )}

            {rows.length > 0 && (
              <div className="overflow-x-auto max-w-full">
                <table className="w-full min-w-[820px] text-sm">
                  <caption className="sr-only">
                    {t('av.reconciliationListTitle', { defaultValue: 'Reconciliation Records' })}
                  </caption>
                  <thead className="bg-surface-subtle text-surface-secondary">
                    <tr>
                      <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.reconciliationRecord', { defaultValue: 'Reconciliation / Status' })}</th>
                      <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.reconciliationChannel', { defaultValue: 'Channel / Vendor' })}</th>
                      <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.reconciliationOrderPayment', { defaultValue: 'Order / Payment' })}</th>
                      <th scope="col" className="px-3 py-2 text-right font-medium whitespace-nowrap">{t('av.reconciliationAmounts', { defaultValue: 'Amounts' })}</th>
                      <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.reconciliationCreatedAt', { defaultValue: 'Created' })}</th>
                      <th scope="col" className="px-3 py-2 text-right font-medium whitespace-nowrap">{t('common.details')}</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-surface-border">
                    {rows.map((row) => {
                      const cfg = statusConfig[row.status]
                      const isExpanded = expandedId === row.id
                      const panelId = `recon-detail-${row.id}`
                      return (
                        <FragmentRow
                          key={row.id}
                          row={row}
                          cfg={cfg}
                          isExpanded={isExpanded}
                          panelId={panelId}
                          colSpan={6}
                          onToggle={() => setExpandedId(isExpanded ? null : row.id)}
                        />
                      )
                    })}
                  </tbody>
                </table>
              </div>
            )}

            <Pagination
              current={page}
              pageSize={pageSize}
              total={total}
              onChange={changePage}
              onPageSizeChange={(size) => { setPageSize(size); setPage(1); setExpandedId(null) }}
              pageSizeOptions={[10, 20, 50]}
            />
          </Card>
        </>
      )}
    </div>
  )
}

interface FragmentRowProps {
  row: ReconciliationRow
  cfg: { icon: typeof CheckCircle; tone: BadgeTone; labelKey: string; fallback: string }
  isExpanded: boolean
  panelId: string
  colSpan: number
  onToggle: () => void
}

function FragmentRow({ row, cfg, isExpanded, panelId, colSpan, onToggle }: FragmentRowProps) {
  const { t } = useTranslation()
  const currency = row.currency || 'CNY'
  const diff = row.diffAmount
  return (
    <>
      <tr className="hover:bg-surface-subtle transition-colors">
        <td className="px-3 py-2.5 whitespace-nowrap">
          <div className="font-mono text-xs font-medium text-surface-ink">{row.reconciliationNo}</div>
          <div className="mt-1">
            <StatusInline
              tone={cfg.tone}
              label={row.status === 'unknown' && row.rawStatus
                ? row.rawStatus
                : t(cfg.labelKey, { defaultValue: cfg.fallback })}
            />
          </div>
        </td>
        <td className="px-3 py-2.5 text-surface-secondary whitespace-nowrap">
          <div>{row.channel}</div>
          <div className="text-xs text-surface-muted">{row.adapterVendor}</div>
        </td>
        <td className="px-3 py-2.5 text-xs">
          <div className="font-mono text-surface-ink">{row.orderNo || '—'}</div>
          <div className="font-mono text-surface-muted">{row.paymentNo || row.refundNo || ''}</div>
        </td>
        <td className="px-3 py-2.5 text-right">
          <div className="space-y-0.5 text-xs">
            <div className="flex items-center justify-end gap-2">
              <span className="text-surface-muted">{t('av.reconciliationPlatformShort', { defaultValue: 'Platform' })}</span>
              <span className="font-mono tabular-nums text-surface-ink whitespace-nowrap">
                {row.platformAmount !== undefined ? formatMoney(row.platformAmount, currency) : '—'}
              </span>
            </div>
            <div className="flex items-center justify-end gap-2">
              <span className="text-surface-muted">{t('av.reconciliationChannelShort', { defaultValue: 'Channel' })}</span>
              <span className="font-mono tabular-nums text-surface-ink whitespace-nowrap">
                {row.channelAmount !== undefined ? formatMoney(row.channelAmount, currency) : '—'}
              </span>
            </div>
            <div className="flex items-center justify-end gap-2">
              <span className="text-surface-muted">{t('av.reconciliationDiffShort', { defaultValue: 'Diff' })}</span>
              <span className={`font-mono tabular-nums whitespace-nowrap ${diff && diff !== 0 ? 'text-status-warning font-medium' : 'text-surface-muted'}`}>
                {diff !== undefined ? formatMoney(diff, currency) : '—'}
              </span>
            </div>
          </div>
        </td>
        <td className="px-3 py-2.5 text-surface-muted whitespace-nowrap text-xs">{row.createdAt ? formatDateTime(row.createdAt) : '—'}</td>
        <td className="px-3 py-2.5 text-right">
          <button
            type="button"
            onClick={onToggle}
            aria-expanded={isExpanded}
            aria-controls={panelId}
            className="inline-flex items-center gap-1 min-h-[36px] px-2.5 py-1 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink whitespace-nowrap hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
          >
            {isExpanded ? t('common.collapse') : t('common.details')}
            <ChevronDown className={`w-3.5 h-3.5 transition-transform ${isExpanded ? 'rotate-180' : ''}`} aria-hidden="true" />
          </button>
        </td>
      </tr>
      {isExpanded && (
        <tr id={panelId} className="bg-surface-subtle">
          <td colSpan={colSpan} className="px-4 py-3">
            <div className="flex flex-col gap-3 lg:flex-row lg:items-start lg:justify-between">
              <dl className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3 text-xs min-w-0 flex-1">
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('common.id', { defaultValue: 'ID' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink break-all">{row.reconciliationNo}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('av.reconciliationSource', { defaultValue: 'Source' })}</dt>
                  <dd className="mt-0.5 text-surface-ink break-all">{row.adapterVendor}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('av.reconciliationTarget', { defaultValue: 'Target' })}</dt>
                  <dd className="mt-0.5 text-surface-ink break-all">{row.channel}</dd>
                </div>
                {row.matchType && (
                  <div className="min-w-0">
                    <dt className="text-surface-muted">{t('av.reconciliationMatchType', { defaultValue: 'Match type' })}</dt>
                    <dd className="mt-0.5 font-mono text-surface-ink break-all">{row.matchType}</dd>
                  </div>
                )}
                {row.statementRef && (
                  <div className="min-w-0">
                    <dt className="text-surface-muted">{t('av.reconciliationStatementRef', { defaultValue: 'Statement ref' })}</dt>
                    <dd className="mt-0.5 font-mono text-surface-ink break-all">{row.statementRef}</dd>
                  </div>
                )}
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('av.reconciliationDiffAmount', { defaultValue: 'Diff' })}</dt>
                  <dd className="mt-0.5 font-mono font-medium text-surface-ink">{diff !== undefined ? formatMoney(diff, currency) : '—'}</dd>
                </div>
                {row.remark && (
                  <div className="min-w-0 sm:col-span-2 lg:col-span-3">
                    <dt className="text-surface-muted">{t('av.reconciliationRemark', { defaultValue: 'Remark' })}</dt>
                    <dd className="mt-0.5 text-surface-ink break-words">{row.remark}</dd>
                  </div>
                )}
                {row.updatedAt && (
                  <div className="min-w-0">
                    <dt className="text-surface-muted">{t('av.reconciliationUpdatedAt', { defaultValue: 'Updated' })}</dt>
                    <dd className="mt-0.5 text-surface-ink break-words">{formatDateTime(row.updatedAt)}</dd>
                  </div>
                )}
              </dl>
              <div className="flex flex-wrap gap-2 shrink-0">
                {row.orderNo && (
                  <Link
                    to={`/oc/orders?search=${encodeURIComponent(row.orderNo)}`}
                    className="inline-flex items-center justify-center gap-1.5 min-h-[40px] px-3 py-2 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                  >
                    {t('av.reconciliationOpenOrder', { defaultValue: 'Open order' })}
                    <ExternalLink className="w-3.5 h-3.5" aria-hidden="true" />
                  </Link>
                )}
                {row.paymentNo && (
                  <Link
                    to={`/oc/payments?search=${encodeURIComponent(row.paymentNo)}`}
                    className="inline-flex items-center justify-center gap-1.5 min-h-[40px] px-3 py-2 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                  >
                    {t('av.reconciliationOpenPayment', { defaultValue: 'Open payment' })}
                    <ExternalLink className="w-3.5 h-3.5" aria-hidden="true" />
                  </Link>
                )}
              </div>
            </div>
          </td>
        </tr>
      )}
    </>
  )
}
