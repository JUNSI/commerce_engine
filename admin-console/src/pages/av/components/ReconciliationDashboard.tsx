import NativeSelect from '@/components/ui/NativeSelect'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import {
  AlertTriangle,
  ArrowLeftRight,
  CheckCircle,
  ChevronDown,
  ExternalLink,
  HelpCircle,
  RefreshCw,
  XCircle,
} from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Pagination from '@/components/ui/Pagination'
import { avApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'

type ReconStatus = 'matched' | 'mismatch' | 'missing' | 'pending' | 'unknown'

interface ReconciliationRow {
  id: string
  source: string
  target: string
  status: ReconStatus
  rawStatus: string
  diffCount: number
  lastRun: string
}

const statusConfig: Record<ReconStatus, {
  icon: typeof CheckCircle
  tone: BadgeTone
  labelKey: string
  fallback: string
}> = {
  matched: { icon: CheckCircle, tone: 'success', labelKey: 'av.reconStatusMatched', fallback: 'Matched' },
  mismatch: { icon: AlertTriangle, tone: 'warning', labelKey: 'av.reconStatusMismatch', fallback: 'Mismatch' },
  missing: { icon: XCircle, tone: 'danger', labelKey: 'av.reconStatusMissing', fallback: 'Missing' },
  pending: { icon: RefreshCw, tone: 'default', labelKey: 'av.reconStatusPending', fallback: 'Pending' },
  unknown: { icon: HelpCircle, tone: 'default', labelKey: 'trace.unknown', fallback: 'Unknown' },
}

function normalizeStatus(value: unknown): ReconStatus {
  const status = typeof value === 'string' ? value.toLowerCase() : ''
  if (status === 'matched' || status === 'mismatch' || status === 'missing' || status === 'pending') return status
  return 'unknown'
}

function normalizeRows(rawRows: unknown[]): ReconciliationRow[] {
  return rawRows.map((entry, index) => {
    const raw = (entry && typeof entry === 'object' ? entry : {}) as Record<string, any>
    const rawStatus = raw.status === null || raw.status === undefined ? '' : String(raw.status)
    const diffNumber = Number(raw.diffCount)
    return {
      id: String(raw.id ?? raw.reconciliationNo ?? `row-${index}`),
      source: raw.source ? String(raw.source) : '—',
      target: raw.target ? String(raw.target) : '—',
      status: normalizeStatus(raw.status),
      rawStatus,
      diffCount: Number.isFinite(diffNumber) ? diffNumber : 0,
      lastRun: raw.lastRun ? String(raw.lastRun) : '—',
    }
  })
}

export default function ReconciliationDashboard() {
  const { t } = useTranslation()
  const [page, setPage] = useState(1)
  const [pageSize, setPageSize] = useState(20)
  const [statusFilter, setStatusFilter] = useState('')
  const [expandedId, setExpandedId] = useState<string | null>(null)

  const { data: reconRes, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ['avReconciliation', page, pageSize],
    queryFn: () => avApi.reconciliation({ page: page - 1, size: pageSize }),
  })

  const rawResponse: any = reconRes
  const rawRows = Array.isArray(rawResponse?.data)
    ? rawResponse.data
    : Array.isArray(rawResponse?.data?.data)
      ? rawResponse.data.data
      : []
  const rows = normalizeRows(rawRows)
  const totalNumber = Number(rawResponse?.total)
  const total = Number.isFinite(totalNumber) && totalNumber >= 0 ? totalNumber : rows.length
  const filteredRows = statusFilter ? rows.filter((row) => row.status === statusFilter) : rows

  const countFor = (status: ReconStatus) => rows.filter((row) => row.status === status).length
  const summaryItems: Array<{ status: ReconStatus; valueClass: string }> = [
    { status: 'matched', valueClass: 'text-status-success' },
    { status: 'mismatch', valueClass: 'text-status-warning' },
    { status: 'missing', valueClass: 'text-status-error' },
    { status: 'pending', valueClass: 'text-surface-muted' },
  ]

  const changePage = (nextPage: number) => {
    setPage(nextPage)
    setExpandedId(null)
  }

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="min-w-0">
          <h2 className="text-lg font-semibold text-surface-ink">
            {t('av.reconciliationTitle', { defaultValue: 'Reconciliation Dashboard' })}
          </h2>
          <p className="text-sm text-surface-muted mt-1 break-words">
            {t('av.reconciliationSourceNote', {
              defaultValue: 'Rows returned by /admin/api/v1/av/reconciliation for the current environment. Counts below apply to shown records only.',
            })}
          </p>
        </div>
        <button
          type="button"
          onClick={() => void refetch()}
          disabled={isFetching}
          className="inline-flex shrink-0 items-center justify-center gap-1.5 min-h-[40px] px-3 py-2 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${isFetching ? 'animate-spin' : ''}`} aria-hidden="true" />
          {t('common.refresh')}
        </button>
      </div>

      {isLoading && (
        <div role="status" aria-busy="true" className="space-y-4">
          <span className="sr-only">{t('common.loading')}</span>
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
            {Array.from({ length: 4 }).map((_, index) => (
              <div key={index} className="h-20 rounded-md border border-surface-border bg-surface-card animate-pulse" />
            ))}
          </div>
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
          <div className="space-y-2">
            <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-muted">
              {t('av.reconciliationCountsTitle', { defaultValue: 'Counts for shown records' })}
            </h3>
            <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
              {summaryItems.map((item) => {
                const cfg = statusConfig[item.status]
                return (
                  <Card key={item.status} bodyClassName="p-4">
                    <div className={`text-2xl font-bold tabular-nums ${item.valueClass}`}>{countFor(item.status)}</div>
                    <div className="text-sm text-surface-secondary mt-0.5">
                      {t(cfg.labelKey, { defaultValue: cfg.fallback })}
                    </div>
                  </Card>
                )
              })}
            </div>
            <p className="text-xs text-surface-muted">
              {t('av.reconciliationShownLabel', {
                shown: rows.length,
                total,
                defaultValue: 'Shown records on this page: {{shown}} of {{total}} total records',
              })}
            </p>
          </div>

          <Card
            title={t('av.reconciliationListTitle', { defaultValue: 'Reconciliation Records' })}
            extra={
              <div className="flex flex-wrap items-center gap-2">
                <label htmlFor="recon-status-filter" className="text-xs text-surface-muted">
                  {t('av.reconciliationPageFilter', { defaultValue: 'Filter current page' })}
                </label>
                <NativeSelect
                  id="recon-status-filter"
                  value={statusFilter}
                  onChange={(e) => {
                    setStatusFilter(e.target.value)
                    setExpandedId(null)
                  }}
                  className="min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink focus:outline-none focus:ring-2 focus:ring-status-info/30"
                >
                  <option value="">{t('common.all', { defaultValue: 'All' })}</option>
                  {(['matched', 'mismatch', 'missing', 'pending', 'unknown'] as ReconStatus[]).map((status) => (
                    <option key={status} value={status}>
                      {t(statusConfig[status].labelKey, { defaultValue: statusConfig[status].fallback })}
                    </option>
                  ))}
                </NativeSelect>
              </div>
            }
          >
            {rows.length === 0 && (
              <EmptyState
                variant="empty"
                title={t('av.reconciliationEmpty', { defaultValue: 'No reconciliation records found' })}
                description={t('av.reconciliationEmptyHint', {
                  defaultValue: 'Reconciliation records from the current environment will appear here.',
                })}
              />
            )}

            {rows.length > 0 && filteredRows.length === 0 && (
              <EmptyState
                variant="empty"
                compact
                title={t('av.reconciliationFilterEmpty', { defaultValue: 'No records on this page match the filter' })}
                description={t('av.reconciliationFilterEmptyHint', {
                  defaultValue: 'Clear the filter or move to another page. The filter only applies to the current page.',
                })}
              />
            )}

            {filteredRows.length > 0 && (
              <div className="overflow-x-auto max-w-full">
                <table className="w-full min-w-[720px] text-sm">
                  <caption className="sr-only">
                    {t('av.reconciliationListTitle', { defaultValue: 'Reconciliation Records' })}
                  </caption>
                  <thead className="bg-surface-subtle text-surface-secondary">
                    <tr>
                      <th scope="col" className="px-3 py-2 text-left font-medium">{t('common.id', { defaultValue: 'ID' })}</th>
                      <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.reconciliationSource', { defaultValue: 'Source' })}</th>
                      <th scope="col" className="px-3 py-2 text-center font-medium">
                        <ArrowLeftRight className="w-4 h-4 inline" aria-hidden="true" />
                        <span className="sr-only">{t('av.reconciliationCompare', { defaultValue: 'Compare' })}</span>
                      </th>
                      <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.reconciliationTarget', { defaultValue: 'Target' })}</th>
                      <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.reconciliationStatus', { defaultValue: 'Status' })}</th>
                      <th scope="col" className="px-3 py-2 text-right font-medium">{t('av.reconciliationDiffs', { defaultValue: 'Diffs' })}</th>
                      <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.reconciliationLastRun', { defaultValue: 'Last Run' })}</th>
                      <th scope="col" className="px-3 py-2 text-right font-medium">{t('common.details')}</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-surface-border">
                    {filteredRows.map((row) => {
                      const cfg = statusConfig[row.status]
                      const Icon = cfg.icon
                      const isExpanded = expandedId === row.id
                      const panelId = `recon-detail-${row.id}`
                      return (
                        <FragmentRow
                          key={row.id}
                          row={row}
                          cfg={cfg}
                          Icon={Icon}
                          isExpanded={isExpanded}
                          panelId={panelId}
                          colSpan={8}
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
  Icon: typeof CheckCircle
  isExpanded: boolean
  panelId: string
  colSpan: number
  onToggle: () => void
}

function FragmentRow({ row, cfg, Icon, isExpanded, panelId, colSpan, onToggle }: FragmentRowProps) {
  const { t } = useTranslation()
  return (
    <>
      <tr className="hover:bg-surface-subtle transition-colors">
        <td className="px-3 py-2.5 font-mono text-xs text-surface-ink break-all">{row.id}</td>
        <td className="px-3 py-2.5 text-surface-secondary break-all">{row.source}</td>
        <td className="px-3 py-2.5 text-center text-surface-muted">
          <ArrowLeftRight className="w-4 h-4 inline" aria-hidden="true" />
        </td>
        <td className="px-3 py-2.5 text-surface-secondary break-all">{row.target}</td>
        <td className="px-3 py-2.5">
          <Badge tone={cfg.tone}>
            <Icon className="w-3.5 h-3.5" aria-hidden="true" />
            {row.status === 'unknown' && row.rawStatus
              ? row.rawStatus
              : t(cfg.labelKey, { defaultValue: cfg.fallback })}
          </Badge>
        </td>
        <td className="px-3 py-2.5 text-right font-mono tabular-nums text-surface-ink">{row.diffCount}</td>
        <td className="px-3 py-2.5 text-surface-muted break-words">{row.lastRun}</td>
        <td className="px-3 py-2.5 text-right">
          <button
            type="button"
            onClick={onToggle}
            aria-expanded={isExpanded}
            aria-controls={panelId}
            className="inline-flex items-center gap-1 min-h-[36px] px-2.5 py-1 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
          >
            {isExpanded ? t('common.collapse') : t('common.details')}
            <ChevronDown className={`w-3.5 h-3.5 transition-transform ${isExpanded ? 'rotate-180' : ''}`} aria-hidden="true" />
          </button>
        </td>
      </tr>
      {isExpanded && (
        <tr id={panelId} className="bg-surface-subtle">
          <td colSpan={colSpan} className="px-4 py-3">
            <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
              <dl className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3 text-xs min-w-0 flex-1">
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('av.reconciliationDiffCount', { defaultValue: 'Diff count' })}</dt>
                  <dd className="mt-0.5 font-mono font-medium text-surface-ink">{row.diffCount}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('av.reconciliationSource', { defaultValue: 'Source' })}</dt>
                  <dd className="mt-0.5 text-surface-ink break-all">{row.source}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('av.reconciliationTarget', { defaultValue: 'Target' })}</dt>
                  <dd className="mt-0.5 text-surface-ink break-all">{row.target}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('common.id', { defaultValue: 'ID' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink break-all">{row.id}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('av.reconciliationLastRun', { defaultValue: 'Last Run' })}</dt>
                  <dd className="mt-0.5 text-surface-ink break-words">{row.lastRun}</dd>
                </div>
              </dl>
              <Link
                to={`/oc/payments?search=${encodeURIComponent(row.id)}`}
                className="inline-flex shrink-0 items-center justify-center gap-1.5 min-h-[40px] px-3 py-2 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
              >
                {t('av.reconciliationOpenRecord', { defaultValue: 'Open in transaction operations' })}
                <ExternalLink className="w-3.5 h-3.5" aria-hidden="true" />
              </Link>
            </div>
          </td>
        </tr>
      )}
    </>
  )
}
