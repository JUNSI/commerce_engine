import NativeSelect from '@/components/ui/NativeSelect'
import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { ArrowRight, ChevronDown, Clock, Loader2, Search, User } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Pagination from '@/components/ui/Pagination'
import { approvalApi, auditApi, traceApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import TraceCopyButton from '@/components/business/trace/CopyButton'
import TraceTimeline, { type TraceEvent } from '@/components/business/trace/TraceTimeline'
import { localizeTraceMessage, normalizeTraceStatus } from '@/components/business/trace/traceLocalization'
import { formatDateTime } from '@/utils/format'
import { apiErrorMessage } from '@/utils/errors'

function normalizeStatus(value: unknown): string {
  return typeof value === 'string' ? value.toUpperCase() : ''
}

function approvalTone(statusValue: unknown): BadgeTone {
  const status = normalizeStatus(statusValue)
  if (['APPROVED', 'COMPLETED', 'SUCCESS', 'PASSED', 'ACTIVE'].includes(status)) return 'success'
  if (['REJECTED', 'FAILED', 'DENIED', 'ERROR'].includes(status)) return 'danger'
  if (['PENDING', 'UNKNOWN', 'ESCALATED', 'OPS_REVIEW', 'IN_REVIEW', 'PROCESSING', 'SUBMITTED'].includes(status)) return 'warning'
  return 'default'
}

function resultTone(resultValue: unknown): BadgeTone {
  const status = normalizeStatus(resultValue)
  if (['SUCCESS', 'OK', 'APPROVED', 'COMPLETED'].includes(status)) return 'success'
  if (['FAILED', 'FAILURE', 'ERROR', 'REJECTED', 'DENIED'].includes(status)) return 'danger'
  if (['PENDING', 'UNKNOWN', 'PROCESSING', 'ESCALATED', 'IN_PROGRESS'].includes(status)) return 'warning'
  return 'default'
}

function normalizeSnapshot(value: unknown): Record<string, unknown> {
  if (value === null || value === undefined || value === '') return {}
  if (typeof value === 'string') {
    try {
      const parsed = JSON.parse(value)
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) return parsed as Record<string, unknown>
      return { value: parsed }
    } catch {
      return { value }
    }
  }
  if (typeof value === 'object') return value as Record<string, unknown>
  return { value }
}

function formatDiffValue(value: unknown): string {
  if (value === undefined) return '—'
  if (typeof value === 'string') return value
  try {
    return JSON.stringify(value)
  } catch {
    return String(value)
  }
}

function DiffView({ before, after }: { before: unknown; after: unknown }) {
  const { t } = useTranslation()
  const beforeObj = normalizeSnapshot(before)
  const afterObj = normalizeSnapshot(after)
  const keys = useMemo(
    () => Array.from(new Set([...Object.keys(beforeObj), ...Object.keys(afterObj)])).sort(),
    [beforeObj, afterObj],
  )
  if (keys.length === 0) {
    return <p className="text-xs text-surface-muted">{t('av.replayNoDiff', { defaultValue: 'No diff data available' })}</p>
  }
  return (
    <div className="space-y-2 min-w-0">
      <div className="hidden sm:grid sm:grid-cols-2 gap-2 px-2 text-xs font-medium text-surface-muted">
        <span>{t('av.replayBefore', { defaultValue: 'Before' })}</span>
        <span>{t('av.replayAfter', { defaultValue: 'After' })}</span>
      </div>
      {keys.map((key) => {
        const beforeValue = beforeObj[key]
        const afterValue = afterObj[key]
        const changed = JSON.stringify(beforeValue) !== JSON.stringify(afterValue)
        return (
          <div
            key={key}
            className={`grid grid-cols-1 sm:grid-cols-2 gap-1 sm:gap-2 rounded-md border p-2 text-xs min-w-0 ${
              changed
                ? 'border-status-warning-border bg-status-warning-bg'
                : 'border-surface-border bg-surface-subtle'
            }`}
          >
            <div className="min-w-0">
              <span className="block text-xs text-surface-muted sm:hidden">{t('av.replayBefore', { defaultValue: 'Before' })}</span>
              <span className="font-mono text-surface-muted break-all">{key}: </span>
              <span className={`font-mono break-all ${changed ? 'text-status-error line-through' : 'text-surface-secondary'}`}>
                {formatDiffValue(beforeValue)}
              </span>
            </div>
            <div className="min-w-0">
              <span className="block text-xs text-surface-muted sm:hidden">{t('av.replayAfter', { defaultValue: 'After' })}</span>
              <span className="font-mono text-surface-muted break-all">{key}: </span>
              <span className={`font-mono break-all ${changed ? 'text-status-success font-medium' : 'text-surface-secondary'}`}>
                {formatDiffValue(afterValue)}
              </span>
            </div>
          </div>
        )
      })}
    </div>
  )
}

function LoadingSkeleton({ label }: { label: string }) {
  return (
    <div role="status" aria-busy="true" className="space-y-3">
      <span className="sr-only">{label}</span>
      {Array.from({ length: 3 }).map((_, index) => (
        <div key={index} className="rounded-md border border-surface-border bg-surface-card p-4 space-y-2">
          <div className="h-4 w-40 max-w-full rounded bg-surface-subtle animate-pulse" />
          <div className="h-3 w-64 max-w-full rounded bg-surface-subtle animate-pulse" />
          <div className="h-3 w-full rounded bg-surface-subtle animate-pulse" />
        </div>
      ))}
    </div>
  )
}

function toPageTotal(response: any, rows: unknown[]): number {
  const total = Number(response?.total)
  return Number.isFinite(total) && total >= 0 ? total : rows.length
}

const APPROVAL_STATUS_LABEL_KEYS: Record<string, string> = {
  PENDING: 'av.replayStatusPending',
  OPS_REVIEW: 'av.replayStatusOpsReview',
  FIN_REVIEW: 'av.replayStatusFinReview',
  APPROVED: 'av.replayStatusApproved',
  REJECTED: 'av.replayStatusRejected',
  ESCALATED: 'av.replayStatusEscalated',
  SUBMITTED: 'av.replayStatusSubmitted',
}

const RESULT_LABEL_KEYS: Record<string, string> = {
  SUCCESS: 'av.replayResultSuccess',
  FAIL: 'av.replayResultFail',
  FAILURE: 'av.replayResultFail',
  ERROR: 'av.replayResultFail',
}

function statusLabel(t: any, value: unknown): string {
  const raw = typeof value === 'string' ? value.toUpperCase() : ''
  if (!raw) return '—'
  const key = APPROVAL_STATUS_LABEL_KEYS[raw]
  return key ? t(key, { defaultValue: raw }) : raw
}

function resultLabel(t: any, value: unknown): string {
  const raw = typeof value === 'string' ? value.toUpperCase() : ''
  if (!raw) return '—'
  const key = RESULT_LABEL_KEYS[raw]
  return key ? t(key, { defaultValue: raw }) : raw
}

const EMPTY_AUDIT_FILTERS = { operator: '', entityType: '', action: '', result: '', startDate: '', endDate: '' }

export default function ReplayView() {
  const { t } = useTranslation()
  const canViewApprovals = usePermission('sc:approval:view')
  const canViewAudit = usePermission('sc:audit:view')

  // Approval chain state
  const [approvalPage, setApprovalPage] = useState(1)
  const [approvalPageSize, setApprovalPageSize] = useState(10)
  const [approvalStatus, setApprovalStatus] = useState('')
  const [approvalSearchInput, setApprovalSearchInput] = useState('')
  const [approvalSearch, setApprovalSearch] = useState('')
  const [expandedApprovalId, setExpandedApprovalId] = useState<number | string | null>(null)
  const [historyPage, setHistoryPage] = useState(1)
  const [historyPageSize, setHistoryPageSize] = useState(5)

  useEffect(() => {
    const timer = window.setTimeout(() => {
      const next = approvalSearchInput.trim()
      setApprovalSearch((prev) => {
        if (prev !== next) setApprovalPage(1)
        return next
      })
    }, 350)
    return () => window.clearTimeout(timer)
  }, [approvalSearchInput])

  const approvalQuery = useQuery({
    queryKey: ['replayApprovals', approvalPage, approvalPageSize, approvalStatus, approvalSearch],
    queryFn: () => approvalApi.list({
      page: approvalPage - 1,
      size: approvalPageSize,
      status: approvalStatus || undefined,
      search: approvalSearch || undefined,
    }),
    enabled: canViewApprovals,
  })
  const approvalsRes = approvalQuery.data
  const approvalsLoading = canViewApprovals && approvalQuery.isLoading
  const approvalsError = canViewApprovals && approvalQuery.isError
  const approvalsErrorObj = approvalQuery.error
  const refetchApprovals = approvalQuery.refetch
  const approvals: any[] = Array.isArray(approvalsRes?.data) ? approvalsRes.data : []
  const approvalsTotal = toPageTotal(approvalsRes, approvals)

  const historyQuery = useQuery({
    queryKey: ['replayApprovalHistory', expandedApprovalId, historyPage, historyPageSize],
    queryFn: () => approvalApi.history(Number(expandedApprovalId), {
      page: historyPage - 1,
      size: historyPageSize,
    }),
    enabled: canViewApprovals && expandedApprovalId !== null && Number.isFinite(Number(expandedApprovalId)),
  })
  const historyRes = historyQuery.data
  const historyLoading = historyQuery.isLoading
  const historyError = historyQuery.isError
  const historyErrorObj = historyQuery.error
  const refetchHistory = historyQuery.refetch
  const historyRows: any[] = Array.isArray(historyRes?.data) ? historyRes.data : []
  const historyTotal = toPageTotal(historyRes, historyRows)

  // Audit log state
  const [auditPage, setAuditPage] = useState(1)
  const [auditPageSize, setAuditPageSize] = useState(10)
  const [auditInputs, setAuditInputs] = useState({ ...EMPTY_AUDIT_FILTERS })
  const [auditFilters, setAuditFilters] = useState({ ...EMPTY_AUDIT_FILTERS })
  const [expandedAuditId, setExpandedAuditId] = useState<number | string | null>(null)

  const auditQuery = useQuery({
    queryKey: ['replayAudit', auditPage, auditPageSize, auditFilters],
    queryFn: () => auditApi.list({
      page: auditPage - 1,
      size: auditPageSize,
      operator: auditFilters.operator || undefined,
      entityType: auditFilters.entityType || undefined,
      action: auditFilters.action || undefined,
      result: auditFilters.result || undefined,
      startDate: auditFilters.startDate || undefined,
      endDate: auditFilters.endDate || undefined,
    }),
    enabled: canViewAudit,
  })
  const auditRes = auditQuery.data
  const auditLoading = canViewAudit && auditQuery.isLoading
  const auditError = canViewAudit && auditQuery.isError
  const auditErrorObj = auditQuery.error
  const refetchAudit = auditQuery.refetch
  const auditLogs: any[] = Array.isArray(auditRes?.data) ? auditRes.data : []
  const auditTotal = toPageTotal(auditRes, auditLogs)

  const toggleApproval = (id: number | string) => {
    setExpandedApprovalId((prev) => (prev === id ? null : id))
    setHistoryPage(1)
  }

  const applyAuditFilters = (event: React.FormEvent) => {
    event.preventDefault()
    setAuditPage(1)
    setExpandedAuditId(null)
    setAuditFilters({
      operator: auditInputs.operator.trim(),
      entityType: auditInputs.entityType.trim(),
      action: auditInputs.action.trim(),
      result: auditInputs.result.trim(),
      startDate: auditInputs.startDate.trim(),
      endDate: auditInputs.endDate.trim(),
    })
  }

  const hasAuditFilters = Object.values(auditFilters).some((value) => Boolean(value))

  return (
    <div className="space-y-5 sm:space-y-6 min-w-0">
      <div className="min-w-0">
        <h2 className="text-lg font-semibold text-surface-ink">
          {t('av.replayTitle', { defaultValue: 'Approval & Audit Review' })}
        </h2>
        <p className="text-sm text-surface-muted mt-1 break-words">
          {t('av.replaySourceNote', {
            defaultValue: 'Approval chains, admin audit snapshots and real transaction trace events for the current environment.',
          })}
        </p>
      </div>

      <section className="space-y-3 min-w-0" aria-labelledby="replay-approvals-heading">
        <div className="flex flex-col gap-2 sm:flex-row sm:items-end sm:justify-between">
          <div className="min-w-0">
            <h3 id="replay-approvals-heading" className="text-base font-semibold text-surface-ink">
              {t('av.replayApprovalsTitle', { defaultValue: 'Approval Chain Replay' })}
            </h3>
            <p className="text-xs text-surface-muted mt-0.5">
              {t('av.replayApprovalsHint', {
                defaultValue: 'Expand an approval to load its complete status-transition history.',
              })}
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <div className="relative min-w-0 w-full sm:w-64">
              <Search className="absolute left-2.5 top-1/2 -translate-y-1/2 w-3.5 h-3.5 text-surface-muted" aria-hidden="true" />
              <input
                id="replay-approval-search"
                type="search"
                value={approvalSearchInput}
                onChange={(e) => setApprovalSearchInput(e.target.value)}
                placeholder={t('av.replayApprovalSearch', { defaultValue: 'Search approval/target/requester' })}
                aria-label={t('av.replayApprovalSearch', { defaultValue: 'Search approval/target/requester' })}
                className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card pl-8 pr-3 py-2 text-sm text-surface-ink placeholder:text-surface-muted focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </div>
            <label htmlFor="replay-status-filter" className="text-xs text-surface-muted">
              {t('av.reconciliationStatus', { defaultValue: 'Status' })}
            </label>
            <NativeSelect
              id="replay-status-filter"
              value={approvalStatus}
              onChange={(e) => {
                setApprovalStatus(e.target.value)
                setApprovalPage(1)
                setExpandedApprovalId(null)
              }}
              className="min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink focus:outline-none focus:ring-2 focus:ring-status-info/30"
            >
              <option value="">{t('common.all', { defaultValue: 'All' })}</option>
              {['PENDING', 'OPS_REVIEW', 'FIN_REVIEW', 'APPROVED', 'REJECTED', 'ESCALATED'].map((status) => (
                <option key={status} value={status}>{statusLabel(t, status)}</option>
              ))}
            </NativeSelect>
          </div>
        </div>

        {!canViewApprovals && (
          <Card bodyClassName="p-0">
            <EmptyState
              variant="empty"
              title={t('av.replayNoApprovalPermission', { defaultValue: 'Approval view permission required' })}
              description={t('av.replayNoApprovalPermissionHint', { defaultValue: 'Your role does not include sc:approval:view; contact an administrator to review approval chains.' })}
            />
          </Card>
        )}
        {canViewApprovals && (<>
        {approvalsLoading && <LoadingSkeleton label={t('av.replayLoadingApprovals', { defaultValue: 'Loading approvals…' })} />}

        {!approvalsLoading && approvalsError && (
          <Card>
            <PageState
              state="error"
              title={t('av.replayApprovalsError', { defaultValue: 'Failed to load approvals' })}
              description={apiErrorMessage(approvalsErrorObj, t, 'av.replayApprovalsError')}
              onRetry={() => void refetchApprovals()}
              compact
            />
          </Card>
        )}

        {!approvalsLoading && !approvalsError && approvals.length === 0 && (
          <Card bodyClassName="p-0">
            <EmptyState
              variant="empty"
              compact
              title={t('av.replayApprovalsEmpty', { defaultValue: 'No approval chains found' })}
              description={approvalStatus || approvalSearch
                ? t('av.replayApprovalsEmptyFiltered', {
                    status: statusLabel(t, approvalStatus) || approvalSearch,
                    defaultValue: 'No approval chains match the current filter.',
                  })
                : t('av.replayApprovalsEmptyHint', {
                    defaultValue: 'Approval records in the current environment will appear here.',
                  })}
            />
          </Card>
        )}

        {!approvalsLoading && !approvalsError && approvals.length > 0 && (
          <div className="space-y-3">
            {approvals.map((chain: any) => {
              const chainId = chain.id ?? chain.approvalNo
              const isExpanded = expandedApprovalId === chainId
              const panelId = `approval-history-${String(chainId)}`
              return (
                <Card key={String(chainId)} bodyClassName="p-4 sm:p-5">
                  <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
                    <div className="min-w-0">
                      <div className="flex flex-wrap items-center gap-2">
                        <h4 className="text-sm font-semibold text-surface-ink break-all">
                          {chain.type || '—'}: {chain.targetNo || '—'}
                        </h4>
                        <Badge tone={approvalTone(chain.status)}>{statusLabel(t, chain.status)}</Badge>
                      </div>
                      <p className="text-xs text-surface-muted mt-1 break-all">
                        <span className="font-mono">{chain.approvalNo || '—'}</span>
                        {' · '}
                        {t('av.replayRequester', { defaultValue: 'Requester' })}: {chain.requester || '—'}
                      </p>
                      <p className="text-xs text-surface-muted mt-0.5 flex items-center gap-1 break-words">
                        <Clock className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                        {chain.requestedAt || '—'}
                      </p>
                    </div>
                    <button
                      type="button"
                      onClick={() => toggleApproval(chainId)}
                      aria-expanded={isExpanded}
                      aria-controls={panelId}
                      className="inline-flex shrink-0 items-center justify-center gap-1.5 min-h-[40px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                    >
                      {isExpanded
                        ? t('av.replayHideHistory', { defaultValue: 'Hide history' })
                        : t('av.replayViewHistory', { defaultValue: 'View history' })}
                      <ChevronDown
                        className={`w-4 h-4 transition-transform ${isExpanded ? 'rotate-180' : ''}`}
                        aria-hidden="true"
                      />
                    </button>
                  </div>

                  {isExpanded && (
                    <div id={panelId} className="mt-4 pt-4 border-t border-surface-border space-y-3">
                      <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
                        <User className="w-3.5 h-3.5" aria-hidden="true" />
                        <span>{t('av.replayInitialSubmission', { defaultValue: 'Initial submission' })}</span>
                        <Badge tone={approvalTone('SUBMITTED')}>{statusLabel(t, 'SUBMITTED')}</Badge>
                        <span>{chain.requester || '—'}</span>
                        <span className="break-words">· {chain.comment || t('av.replayNoComment', { defaultValue: 'No comment' })}</span>
                      </div>

                      {historyLoading && (
                        <div role="status" className="flex items-center gap-2 py-4 text-sm text-surface-muted">
                          <Loader2 className="w-4 h-4 animate-spin" aria-hidden="true" />
                          {t('av.replayLoadingHistory', { defaultValue: 'Loading approval history…' })}
                        </div>
                      )}
                      {!historyLoading && historyError && (
                        <PageState
                          state="error"
                          title={t('av.replayHistoryError', { defaultValue: 'Failed to load approval history' })}
                          description={apiErrorMessage(historyErrorObj, t, 'av.replayHistoryError')}
                          onRetry={() => void refetchHistory()}
                          compact
                        />
                      )}
                      {!historyLoading && !historyError && historyRows.length === 0 && (
                        <EmptyState
                          variant="empty"
                          compact
                          title={t('av.replayHistoryEmpty', { defaultValue: 'No history entries' })}
                          description={t('av.replayHistoryEmptyHint', {
                            defaultValue: 'No status transitions have been recorded for this approval yet.',
                          })}
                        />
                      )}
                      {!historyLoading && !historyError && historyRows.length > 0 && (
                        <>
                          <ol className="relative space-y-3 border-l border-surface-border ml-2 pl-4" aria-label={t('av.replayHistoryTimeline', { defaultValue: 'Approval history timeline' })}>
                            {historyRows.map((entry: any, index: number) => (
                              <li key={String(entry.id ?? index)} className="relative min-w-0">
                                <span
                                  className="absolute -left-[21px] top-1.5 w-2.5 h-2.5 rounded-full bg-primary-700 border-2 border-surface-card"
                                  aria-hidden="true"
                                />
                                <div className="flex flex-wrap items-center gap-2">
                                  <Badge tone={approvalTone(entry.fromStatus)} size="sm">{statusLabel(t, entry.fromStatus)}</Badge>
                                  <ArrowRight className="w-3.5 h-3.5 text-surface-muted" aria-hidden="true" />
                                  <Badge tone={approvalTone(entry.toStatus)} size="sm">{statusLabel(t, entry.toStatus)}</Badge>
                                  <span className="text-xs text-surface-muted break-words">
                                    {entry.operator || '—'}
                                    {entry.operatorRole ? ` (${entry.operatorRole})` : ''}
                                  </span>
                                  <span className="text-xs text-surface-muted font-mono">{entry.createdAt || '—'}</span>
                                </div>
                                {entry.comment && (
                                  <p className="text-xs text-surface-secondary mt-1 break-words">{entry.comment}</p>
                                )}
                              </li>
                            ))}
                          </ol>
                          <Pagination
                            current={historyPage}
                            pageSize={historyPageSize}
                            total={historyTotal}
                            onChange={setHistoryPage}
                            onPageSizeChange={(size) => { setHistoryPageSize(size); setHistoryPage(1) }}
                            pageSizeOptions={[5, 10, 20]}
                          />
                        </>
                      )}
                    </div>
                  )}
                </Card>
              )
            })}
            <Pagination
              current={approvalPage}
              pageSize={approvalPageSize}
              total={approvalsTotal}
              onChange={setApprovalPage}
              onPageSizeChange={(size) => { setApprovalPageSize(size); setApprovalPage(1) }}
              pageSizeOptions={[10, 20, 50]}
            />
          </div>
        )}
        </>)}
      </section>

      <section className="space-y-3 border-t border-surface-border pt-5 sm:pt-6 min-w-0" aria-labelledby="replay-audit-heading">
        <div className="space-y-3">
          <div className="min-w-0">
            <h3 id="replay-audit-heading" className="text-base font-semibold text-surface-ink">
              {t('av.replayAuditTitle', { defaultValue: 'Audit Log Replay' })}
            </h3>
            <p className="text-xs text-surface-muted mt-0.5">
              {t('av.replayAuditHint', {
                defaultValue: 'Admin-bff mutation audit snapshots. Sensitive fields are redacted by the server.',
              })}
            </p>
          </div>
          <form onSubmit={applyAuditFilters} className="grid w-full grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-2 items-end">
            <label className="block min-w-0">
              <span className="block text-xs text-surface-muted mb-1">{t('av.replayFilterOperator', { defaultValue: 'Operator' })}</span>
              <input
                id="replay-operator-filter"
                type="text"
                value={auditInputs.operator}
                onChange={(e) => setAuditInputs((prev) => ({ ...prev, operator: e.target.value }))}
                placeholder={t('av.replayFilterOperator', { defaultValue: 'Operator' })}
                className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink placeholder:text-surface-muted focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </label>
            <label className="block min-w-0">
              <span className="block text-xs text-surface-muted mb-1">{t('av.replayFilterEntity', { defaultValue: 'Entity type' })}</span>
              <input
                type="text"
                value={auditInputs.entityType}
                onChange={(e) => setAuditInputs((prev) => ({ ...prev, entityType: e.target.value }))}
                placeholder={t('av.replayFilterEntityPlaceholder', { defaultValue: 'e.g. ORDER' })}
                className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink placeholder:text-surface-muted focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </label>
            <label className="block min-w-0">
              <span className="block text-xs text-surface-muted mb-1">{t('av.replayFilterAction', { defaultValue: 'Action' })}</span>
              <input
                type="text"
                value={auditInputs.action}
                onChange={(e) => setAuditInputs((prev) => ({ ...prev, action: e.target.value }))}
                placeholder={t('av.replayFilterActionPlaceholder', { defaultValue: 'e.g. reviewApproval' })}
                className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink placeholder:text-surface-muted focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </label>
            <label className="block min-w-0">
              <span className="block text-xs text-surface-muted mb-1">{t('av.replayFilterResult', { defaultValue: 'Result' })}</span>
              <NativeSelect
                value={auditInputs.result}
                onChange={(e) => setAuditInputs((prev) => ({ ...prev, result: e.target.value }))}
                className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink"
              >
                <option value="">{t('common.all', { defaultValue: 'All' })}</option>
                <option value="SUCCESS">{resultLabel(t, 'SUCCESS')}</option>
                <option value="FAIL">{resultLabel(t, 'FAIL')}</option>
              </NativeSelect>
            </label>
            <label className="block min-w-0">
              <span className="block text-xs text-surface-muted mb-1">{t('av.replayFilterStartDate', { defaultValue: 'Start date' })}</span>
              <input
                type="date"
                value={auditInputs.startDate}
                onChange={(e) => setAuditInputs((prev) => ({ ...prev, startDate: e.target.value }))}
                className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </label>
            <label className="block min-w-0">
              <span className="block text-xs text-surface-muted mb-1">{t('av.replayFilterEndDate', { defaultValue: 'End date' })}</span>
              <input
                type="date"
                value={auditInputs.endDate}
                onChange={(e) => setAuditInputs((prev) => ({ ...prev, endDate: e.target.value }))}
                className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </label>
            <div className="flex items-end gap-2">
              <button
                type="submit"
                className="inline-flex flex-1 items-center justify-center min-h-[40px] px-3 py-2 rounded-md bg-primary-700 text-white text-xs font-medium hover:bg-primary-800 focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
              >
                {t('common.search')}
              </button>
              {hasAuditFilters && (
                <button
                  type="button"
                  onClick={() => { setAuditInputs({ ...EMPTY_AUDIT_FILTERS }); setAuditFilters({ ...EMPTY_AUDIT_FILTERS }); setAuditPage(1); setExpandedAuditId(null) }}
                  className="inline-flex items-center justify-center min-h-[40px] px-3 py-2 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle"
                >
                  {t('common.clear')}
                </button>
              )}
            </div>
          </form>
        </div>

        {!canViewAudit && (
          <Card bodyClassName="p-0">
            <EmptyState
              variant="empty"
              title={t('av.replayNoAuditPermission', { defaultValue: 'Audit view permission required' })}
              description={t('av.replayNoAuditPermissionHint', { defaultValue: 'Your role does not include sc:audit:view; contact an administrator to review audit logs.' })}
            />
          </Card>
        )}
        {canViewAudit && (<>
        {auditLoading && <LoadingSkeleton label={t('av.replayLoadingAudit', { defaultValue: 'Loading audit logs…' })} />}

        {!auditLoading && auditError && (
          <Card>
            <PageState
              state="error"
              title={t('av.replayAuditError', { defaultValue: 'Failed to load audit logs' })}
              description={apiErrorMessage(auditErrorObj, t, 'av.replayAuditError')}
              onRetry={() => void refetchAudit()}
              compact
            />
          </Card>
        )}

        {!auditLoading && !auditError && auditLogs.length === 0 && (
          <Card bodyClassName="p-0">
            <EmptyState
              variant="empty"
              compact
              title={t('av.replayAuditEmpty', { defaultValue: 'No audit logs found' })}
              description={hasAuditFilters
                ? t('av.replayAuditEmptyFiltered', {
                    operator: auditFilters.operator || t('av.replayAnyFilter', { defaultValue: 'the current filters' }),
                    defaultValue: 'No audit logs match the current filters.',
                  })
                : t('av.replayAuditEmptyHint', {
                    defaultValue: 'Audit records from the current environment will appear here.',
                  })}
            />
          </Card>
        )}

        {!auditLoading && !auditError && auditLogs.length > 0 && (
          <div className="space-y-3">
            {auditLogs.map((log: any, index: number) => {
              const logId = log.id ?? `audit-${index}`
              const isExpanded = expandedAuditId === logId
              const hasDiff = Boolean(log.beforeSnapshot || log.afterSnapshot)
              const panelId = `audit-diff-${String(logId)}`
              return (
                <Card key={String(logId)} bodyClassName="p-4 sm:p-5">
                  <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
                    <div className="flex items-start gap-3 min-w-0">
                      <div className="w-10 h-10 rounded-full bg-surface-subtle flex items-center justify-center shrink-0">
                        <User className="w-5 h-5 text-surface-muted" aria-hidden="true" />
                      </div>
                      <div className="min-w-0">
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="text-sm font-semibold text-surface-ink break-all">{log.operator || '—'}</span>
                          <Badge tone="info" size="sm">{log.action || '—'}</Badge>
                        </div>
                        <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-surface-muted mt-1">
                          <span className="inline-flex items-center gap-1">
                            <Clock className="w-3.5 h-3.5" aria-hidden="true" />
                            {log.createdAt || '—'}
                          </span>
                          <span className="break-all">
                            {t('av.replayTarget', { defaultValue: 'Target' })}: {log.entityType || '—'}:{log.entityId ?? '—'}
                          </span>
                          {log.requestPath && (
                            <span className="font-mono break-all">{log.requestPath}</span>
                          )}
                          {log.ipAddress && <span className="font-mono">{log.ipAddress}</span>}
                          {log.traceId && (
                            <span className="inline-flex items-center gap-1 min-w-0">
                              <span>{t('av.replayTraceId', { defaultValue: 'Trace' })}:</span>
                              <Link
                                to={`/trace?reference=${encodeURIComponent(log.traceId)}`}
                                className="font-mono text-status-info hover:underline break-all"
                              >
                                {log.traceId}
                              </Link>
                              <TraceCopyButton value={log.traceId} label={`Trace ID ${log.traceId}`} className="-my-2 shrink-0" />
                            </span>
                          )}
                        </div>
                      </div>
                    </div>
                    <div className="flex items-center gap-2 shrink-0">
                      <Badge tone={resultTone(log.result)}>{resultLabel(t, log.result)}</Badge>
                      {hasDiff && (
                        <button
                          type="button"
                          onClick={() => setExpandedAuditId(isExpanded ? null : logId)}
                          aria-expanded={isExpanded}
                          aria-controls={panelId}
                          className="inline-flex items-center min-h-[40px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                        >
                          {isExpanded ? t('common.collapse') : t('common.expand')}
                        </button>
                      )}
                    </div>
                  </div>

                  {isExpanded && hasDiff && (
                    <div id={panelId} className="mt-4 pt-4 border-t border-surface-border space-y-3">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="text-xs font-semibold text-surface-muted uppercase">
                          {t('av.replayBeforeAfter', { defaultValue: 'Before / After Diff' })}
                        </span>
                      </div>
                      <DiffView before={log.beforeSnapshot} after={log.afterSnapshot} />
                      <p className="text-xs text-surface-muted">
                        {t('av.replayMaskedNote', {
                          defaultValue: 'Sensitive values are masked by the backend; plaintext reveal is not available here.',
                        })}
                      </p>
                    </div>
                  )}
                </Card>
              )
            })}
            <Pagination
              current={auditPage}
              pageSize={auditPageSize}
              total={auditTotal}
              onChange={setAuditPage}
              onPageSizeChange={(size) => { setAuditPageSize(size); setAuditPage(1) }}
              pageSizeOptions={[10, 20, 50]}
            />
          </div>
        )}
        </>)}
      </section>

      <TransactionEventReplayPanel />
    </div>
  )
}

const OUTCOME_LABEL_KEYS: Record<string, string> = {
  success: 'trace.success',
  failure: 'trace.failure',
  timeout: 'trace.timeout',
  pending: 'trace.pending',
  pendingConfirmation: 'trace.pendingConfirmation',
  paymentUnknown: 'trace.paymentUnknown',
  unknown: 'trace.unknown',
}

function TransactionEventReplayPanel() {
  const { t } = useTranslation()
  const [referenceInput, setReferenceInput] = useState('')
  const [reference, setReference] = useState('')
  const [showDetails, setShowDetails] = useState(false)
  const traceQuery = useQuery({
    queryKey: ['replayTraceEvents', reference],
    queryFn: () => traceApi.query(reference),
    enabled: Boolean(reference),
  })
  const events: TraceEvent[] = ((traceQuery.data as any)?.events || []).map((ev: any, index: number) => {
    const rawDetails = ev?.details && typeof ev.details === 'object' ? ev.details : undefined
    const details = rawDetails
      ? Object.fromEntries(Object.entries(rawDetails).map(([key, value]) => [key, value === null || value === undefined ? '' : String(value)]))
      : undefined
    return {
      id: typeof ev?.id === 'string' && ev.id ? ev.id : `event-${index}`,
      stage: typeof ev?.stage === 'string' && ev.stage ? ev.stage : '—',
      stageKey: typeof ev?.stageKey === 'string' && ev.stageKey ? ev.stageKey : 'custom',
      status: normalizeTraceStatus(ev?.status),
      timestamp: formatDateTime(ev?.timestamp),
      message: localizeTraceMessage(ev, t),
      source: typeof ev?.source === 'string' ? ev.source : undefined,
      referenceId: typeof ev?.referenceId === 'string' ? ev.referenceId : undefined,
      details: showDetails ? details : undefined,
    }
  })
  const outcome = (traceQuery.data as any)?.outcome
  const outcomeLabel = outcome?.type
    ? t(OUTCOME_LABEL_KEYS[outcome.type] || 'trace.unknown', { defaultValue: String(outcome.type) })
    : t('trace.unknown')
  const applyReference = (event: React.FormEvent) => {
    event.preventDefault()
    setReference(referenceInput.trim())
  }
  return (
    <section className="space-y-3 border-t border-surface-border pt-5 sm:pt-6 min-w-0" aria-labelledby="replay-events-heading">
      <div className="min-w-0">
        <h3 id="replay-events-heading" className="text-base font-semibold text-surface-ink">
          {t('av.replayEventsTitle', { defaultValue: 'Transaction Event Replay' })}
        </h3>
        <p className="text-xs text-surface-muted mt-0.5">
          {t('av.replayEventsHint', {
            defaultValue: 'Query a real transaction reference (order, quote, payment, intent or pending request) and replay its recorded trace events in order.',
          })}
        </p>
      </div>
      <form onSubmit={applyReference} className="flex flex-col sm:flex-row gap-2">
        <div className="relative flex-1 min-w-0">
          <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-surface-muted pointer-events-none" aria-hidden="true" />
          <input
            type="text"
            value={referenceInput}
            onChange={(e) => setReferenceInput(e.target.value)}
            placeholder={t('trace.searchPlaceholder', { defaultValue: 'Enter order, quote, payment or intent reference' })}
            aria-label={t('av.replayEventsReference', { defaultValue: 'Transaction reference' })}
            className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card pl-9 pr-3 py-2 text-sm text-surface-ink placeholder:text-surface-muted focus:outline-none focus:ring-2 focus:ring-status-info/30"
          />
        </div>
        <button
          type="submit"
          disabled={!referenceInput.trim()}
          className="inline-flex items-center justify-center min-h-[40px] px-4 py-2 rounded-md bg-primary-700 text-white text-sm font-medium hover:bg-primary-800 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
        >
          {t('av.replayEventsRun', { defaultValue: 'Replay events' })}
        </button>
      </form>
      {traceQuery.isLoading && <LoadingSkeleton label={t('av.replayEventsLoading', { defaultValue: 'Loading transaction events…' })} />}
      {!traceQuery.isLoading && traceQuery.isError && (
        <Card>
          <PageState
            state="error"
            title={t('av.replayEventsError', { defaultValue: 'Failed to load transaction events' })}
            description={apiErrorMessage(traceQuery.error, t, 'av.replayEventsError')}
            onRetry={() => void traceQuery.refetch()}
            compact
          />
        </Card>
      )}
      {!traceQuery.isLoading && !traceQuery.isError && reference && events.length === 0 && (
        <Card bodyClassName="p-0">
          <EmptyState
            variant="empty"
            compact
            title={t('av.replayEventsEmpty', { defaultValue: 'No trace events found for this reference' })}
            description={t('av.replayEventsEmptyHint', { defaultValue: 'Check the reference and workspace scope, or open the full trace page.' })}
          />
        </Card>
      )}
      {!traceQuery.isLoading && !traceQuery.isError && events.length > 0 && (
        <div className="space-y-3">
          <div className="flex flex-wrap items-center gap-2 text-xs">
            <Badge tone={outcome?.type === 'success' ? 'success' : outcome?.type === 'failure' ? 'danger' : 'warning'}>
              {outcomeLabel}
            </Badge>
            {outcome?.orderNo && <span className="font-mono text-surface-secondary break-all">order: {outcome.orderNo}</span>}
            {outcome?.quoteNo && <span className="font-mono text-surface-secondary break-all">quote: {outcome.quoteNo}</span>}
            {outcome?.paymentNo && <span className="font-mono text-surface-secondary break-all">payment: {outcome.paymentNo}</span>}
            {outcome?.intentNo && <span className="font-mono text-surface-secondary break-all">intent: {outcome.intentNo}</span>}
            <button
              type="button"
              onClick={() => setShowDetails((v) => !v)}
              aria-expanded={showDetails}
              className="ml-auto inline-flex items-center gap-1 min-h-[36px] rounded-md border border-surface-border bg-surface-card px-2.5 py-1 font-medium text-surface-ink hover:bg-surface-subtle"
            >
              {showDetails ? t('trace.hideTechnicalDetails') : t('trace.showTechnicalDetails')}
            </button>
            <Link
              to={`/trace?reference=${encodeURIComponent(reference)}`}
              className="inline-flex items-center gap-1 min-h-[36px] rounded-md border border-surface-border bg-surface-card px-2.5 py-1 font-medium text-status-info hover:bg-surface-subtle"
            >
              {t('av.replayEventsOpenTrace', { defaultValue: 'Open full trace' })}
              <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
            </Link>
          </div>
          <TraceTimeline events={events} currentEventId={events[events.length - 1]?.id} />
        </div>
      )}
    </section>
  )
}
