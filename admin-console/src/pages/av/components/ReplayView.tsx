import NativeSelect from '@/components/ui/NativeSelect'
import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ArrowRight, ChevronDown, Clock, Loader2, Search, User } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Pagination from '@/components/ui/Pagination'
import { approvalApi, auditApi } from '@/services/api'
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

export default function ReplayView() {
  const { t } = useTranslation()

  // Approval chain state
  const [approvalPage, setApprovalPage] = useState(1)
  const [approvalPageSize, setApprovalPageSize] = useState(10)
  const [approvalStatus, setApprovalStatus] = useState('')
  const [expandedApprovalId, setExpandedApprovalId] = useState<number | string | null>(null)
  const [historyPage, setHistoryPage] = useState(1)
  const [historyPageSize, setHistoryPageSize] = useState(5)

  const {
    data: approvalsRes,
    isLoading: approvalsLoading,
    isError: approvalsError,
    error: approvalsErrorObj,
    refetch: refetchApprovals,
  } = useQuery({
    queryKey: ['replayApprovals', approvalPage, approvalPageSize, approvalStatus],
    queryFn: () => approvalApi.list({
      page: approvalPage - 1,
      size: approvalPageSize,
      status: approvalStatus || undefined,
    }),
  })
  const approvals: any[] = Array.isArray(approvalsRes?.data) ? approvalsRes.data : []
  const approvalsTotal = toPageTotal(approvalsRes, approvals)

  const {
    data: historyRes,
    isLoading: historyLoading,
    isError: historyError,
    error: historyErrorObj,
    refetch: refetchHistory,
  } = useQuery({
    queryKey: ['replayApprovalHistory', expandedApprovalId, historyPage, historyPageSize],
    queryFn: () => approvalApi.history(Number(expandedApprovalId), {
      page: historyPage - 1,
      size: historyPageSize,
    }),
    enabled: expandedApprovalId !== null && Number.isFinite(Number(expandedApprovalId)),
  })
  const historyRows: any[] = Array.isArray(historyRes?.data) ? historyRes.data : []
  const historyTotal = toPageTotal(historyRes, historyRows)

  // Audit log state
  const [auditPage, setAuditPage] = useState(1)
  const [auditPageSize, setAuditPageSize] = useState(10)
  const [operatorInput, setOperatorInput] = useState('')
  const [operatorFilter, setOperatorFilter] = useState('')
  const [expandedAuditId, setExpandedAuditId] = useState<number | string | null>(null)

  const {
    data: auditRes,
    isLoading: auditLoading,
    isError: auditError,
    error: auditErrorObj,
    refetch: refetchAudit,
  } = useQuery({
    queryKey: ['replayAudit', auditPage, auditPageSize, operatorFilter],
    queryFn: () => auditApi.list({
      page: auditPage - 1,
      size: auditPageSize,
      operator: operatorFilter || undefined,
    }),
  })
  const auditLogs: any[] = Array.isArray(auditRes?.data) ? auditRes.data : []
  const auditTotal = toPageTotal(auditRes, auditLogs)

  const toggleApproval = (id: number | string) => {
    setExpandedApprovalId((prev) => (prev === id ? null : id))
    setHistoryPage(1)
  }

  const applyOperatorFilter = (event: React.FormEvent) => {
    event.preventDefault()
    setAuditPage(1)
    setOperatorFilter(operatorInput.trim())
  }

  return (
    <div className="space-y-5 sm:space-y-6 min-w-0">
      <div className="min-w-0">
        <h2 className="text-lg font-semibold text-surface-ink">
          {t('av.replayTitle', { defaultValue: 'Transaction Replay' })}
        </h2>
        <p className="text-sm text-surface-muted mt-1 break-words">
          {t('av.replaySourceNote', {
            defaultValue: 'Approval and audit records from the current environment (not production data).',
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
            <label htmlFor="replay-status-filter" className="text-xs text-surface-muted">
              {t('common.filter')}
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
              {['PENDING', 'OPS_REVIEW', 'APPROVED', 'REJECTED', 'ESCALATED'].map((status) => (
                <option key={status} value={status}>{status}</option>
              ))}
            </NativeSelect>
          </div>
        </div>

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
          <Card>
            <EmptyState
              variant="empty"
              title={t('av.replayApprovalsEmpty', { defaultValue: 'No approval chains found' })}
              description={approvalStatus
                ? t('av.replayApprovalsEmptyFiltered', {
                    status: approvalStatus,
                    defaultValue: 'No approval chains match status {{status}}.',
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
                        <Badge tone={approvalTone(chain.status)}>{chain.status || t('trace.unknown')}</Badge>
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
                        <Badge tone={approvalTone('SUBMITTED')}>SUBMIT</Badge>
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
                                  <Badge tone={approvalTone(entry.fromStatus)} size="sm">{entry.fromStatus || '—'}</Badge>
                                  <ArrowRight className="w-3.5 h-3.5 text-surface-muted" aria-hidden="true" />
                                  <Badge tone={approvalTone(entry.toStatus)} size="sm">{entry.toStatus || '—'}</Badge>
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
      </section>

      <section className="space-y-3 border-t border-surface-border pt-5 sm:pt-6 min-w-0" aria-labelledby="replay-audit-heading">
        <div className="flex flex-col gap-2 sm:flex-row sm:items-end sm:justify-between">
          <div className="min-w-0">
            <h3 id="replay-audit-heading" className="text-base font-semibold text-surface-ink">
              {t('av.replayAuditTitle', { defaultValue: 'Audit Log Replay' })}
            </h3>
            <p className="text-xs text-surface-muted mt-0.5">
              {t('av.replayAuditHint', {
                defaultValue: 'Before/after snapshots returned by the audit API. Sensitive fields are redacted by the server.',
              })}
            </p>
          </div>
          <form onSubmit={applyOperatorFilter} className="flex items-center gap-2 min-w-0">
            <label htmlFor="replay-operator-filter" className="sr-only">
              {t('av.replayFilterOperator', { defaultValue: 'Filter by operator' })}
            </label>
            <div className="relative min-w-0 flex-1 sm:flex-none">
              <Search className="absolute left-2.5 top-1/2 -translate-y-1/2 w-3.5 h-3.5 text-surface-muted" aria-hidden="true" />
              <input
                id="replay-operator-filter"
                type="text"
                value={operatorInput}
                onChange={(e) => setOperatorInput(e.target.value)}
                placeholder={t('av.replayFilterOperator', { defaultValue: 'Filter by operator' })}
                className="w-full sm:w-48 min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card pl-8 pr-3 py-2 text-sm text-surface-ink placeholder:text-surface-muted focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </div>
            <button
              type="submit"
              className="inline-flex shrink-0 items-center min-h-[40px] px-3 py-2 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
            >
              {t('common.search')}
            </button>
          </form>
        </div>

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
          <Card>
            <EmptyState
              variant="empty"
              title={t('av.replayAuditEmpty', { defaultValue: 'No audit logs found' })}
              description={operatorFilter
                ? t('av.replayAuditEmptyFiltered', {
                    operator: operatorFilter,
                    defaultValue: 'No audit logs match operator "{{operator}}".',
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
                        </div>
                      </div>
                    </div>
                    <div className="flex items-center gap-2 shrink-0">
                      <Badge tone={resultTone(log.result)}>{log.result || t('trace.unknown')}</Badge>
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
      </section>
    </div>
  )
}
