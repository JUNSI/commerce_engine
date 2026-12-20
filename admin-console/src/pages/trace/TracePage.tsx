import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import {
  Activity,
  AlertTriangle,
  ChevronDown,
  Clock,
  Eye,
  EyeOff,
  History,
  Loader2,
  RefreshCw,
  Search,
  Trash2,
  X,
} from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import EmptyState from '@/components/EmptyState'
import Badge from '@/components/ui/Badge'
import IconButton from '@/components/ui/IconButton'
import TraceTimeline, { type TraceEvent } from '@/components/business/trace/TraceTimeline'
import OutcomePanel, { type OutcomeData } from '@/components/business/trace/OutcomePanel'
import {
  localizeTraceError,
  localizeTraceMessage,
  normalizeOutcomeType,
  normalizeTraceStatus,
} from '@/components/business/trace/traceLocalization'
import {
  clearRecentStorage,
  loadRecent,
  pushRecent,
  recentBucketKey,
  saveRecent,
} from './recentReferences'
import { traceApi, isStaleError } from '@/services/api'
import { getToken, parseToken } from '@/services/auth'
import { formatDateTime } from '@/utils/format'
import { useConsole } from '@/contexts/ConsoleContext'

interface TraceErrorState {
  error: unknown
  reference: string
}

interface TraceResponse {
  reference?: string
  tenantId?: string
  traceId?: string
  found?: boolean
  events?: Array<Record<string, any>>
  outcome?: Record<string, any>
  details?: Record<string, unknown>
}

function formatDetailValue(value: unknown): string {
  if (value === null || value === undefined) return '—'
  if (typeof value === 'string') return value
  if (typeof value === 'number' || typeof value === 'boolean') return String(value)
  try {
    return JSON.stringify(value)
  } catch {
    return String(value)
  }
}

function normalizeDetails(details: unknown): Record<string, string> | undefined {
  if (!details || typeof details !== 'object' || Array.isArray(details)) return undefined
  const entries = Object.entries(details as Record<string, unknown>)
  if (entries.length === 0) return undefined
  const out: Record<string, string> = {}
  for (const [key, value] of entries) {
    out[key] = formatDetailValue(value)
  }
  return out
}

function toOptionalString(value: unknown): string | undefined {
  if (value === null || value === undefined) return undefined
  const text = String(value).trim()
  return text ? text : undefined
}

export default function TracePage() {
  const { t, i18n } = useTranslation()
  const [searchParams, setSearchParams] = useSearchParams()
  const { state } = useConsole()
  const generation = state.generation
  const workspaceReady = Boolean(state.currentWorkspace) && !state.loadingWorkspace
  const urlReference = (searchParams.get('reference') || '').trim()

  const [reference, setReference] = useState(urlReference)
  const [submittedReference, setSubmittedReference] = useState('')
  const [result, setResult] = useState<TraceResponse | null>(null)
  const [loading, setLoading] = useState(false)
  const [loadingReference, setLoadingReference] = useState<string | null>(null)
  const [error, setError] = useState<TraceErrorState | null>(null)
  const [searched, setSearched] = useState(false)
  const [showDetails, setShowDetails] = useState(false)
  const [recentOpen, setRecentOpen] = useState(true)

  const seqRef = useRef(0)
  const abortRef = useRef<AbortController | null>(null)
  const lastUrlRef = useRef<string | null>(null)

  const userId = useMemo(() => {
    const fromToken = parseToken(getToken())?.sub
    return fromToken || localStorage.getItem('user_id') || 'anonymous'
  }, [state.generation, state.workspaceId])
  const tenantId = state.currentWorkspace?.tenantId || parseToken(getToken())?.tenant || 'unknown'
  const recentKey = useMemo(
    () => recentBucketKey({ tenantId, workspaceId: state.currentWorkspace?.id || state.workspaceId, userId }),
    [tenantId, state.currentWorkspace?.id, state.workspaceId, userId],
  )
  const [recent, setRecent] = useState<string[]>([])

  useEffect(() => {
    setRecent(loadRecent(recentKey))
  }, [recentKey])

  useEffect(() => {
    const lang = searchParams.get('lang')
    if (lang === 'en' || lang === 'zh') {
      void i18n.changeLanguage(lang)
    }
  }, [searchParams, i18n])

  const runQuery = useCallback(async (rawReference: string) => {
    const trimmed = rawReference.trim()
    if (!trimmed) return
    const seq = ++seqRef.current
    abortRef.current?.abort()
    const controller = new AbortController()
    abortRef.current = controller
    setLoading(true)
    setLoadingReference(trimmed)
    setError(null)
    setSearched(true)
    try {
      // traceApi owns token/tenant headers. It does not expose an AbortSignal, so
      // the request sequence + local AbortController discard stale responses.
      const response = (await traceApi.query(trimmed)) as TraceResponse
      if (seq !== seqRef.current || controller.signal.aborted) return
      setResult(response || null)
      setSubmittedReference(trimmed)
      setRecent((prev) => {
        const next = pushRecent(prev, trimmed)
        saveRecent(recentKey, next)
        return next
      })
    } catch (err: any) {
      if (seq !== seqRef.current || controller.signal.aborted || isStaleError(err)) return
      setResult(null)
      setSubmittedReference(trimmed)
      setError({ error: err, reference: trimmed })
    } finally {
      if (seq === seqRef.current) {
        setLoading(false)
        setLoadingReference(null)
      }
    }
  }, [recentKey])

  // Reset and restore from URL on workspace switch / generation reset.
  useEffect(() => {
    seqRef.current += 1
    abortRef.current?.abort()
    setResult(null)
    setError(null)
    setSearched(false)
    setLoading(false)
    setLoadingReference(null)
    setSubmittedReference('')
    setShowDetails(false)
    setReference(urlReference)
    lastUrlRef.current = null
    if (workspaceReady && urlReference) {
      lastUrlRef.current = urlReference
      void runQuery(urlReference)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [generation, workspaceReady])

  // URL is the source of truth for share/back-forward query restoration.
  useEffect(() => {
    if (!workspaceReady) return
    if (lastUrlRef.current === urlReference) return
    lastUrlRef.current = urlReference
    if (!urlReference) {
      seqRef.current += 1
      abortRef.current?.abort()
      setReference('')
      setResult(null)
      setError(null)
      setSearched(false)
      setLoading(false)
      setLoadingReference(null)
      setSubmittedReference('')
      return
    }
    setReference(urlReference)
    void runQuery(urlReference)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [urlReference, workspaceReady])

  useEffect(() => () => {
    seqRef.current += 1
    abortRef.current?.abort()
  }, [])

  const queryFromUser = (rawReference: string) => {
    const trimmed = rawReference.trim()
    if (!trimmed) return
    setReference(trimmed)
    if (urlReference === trimmed) {
      lastUrlRef.current = trimmed
      void runQuery(trimmed)
      return
    }
    const next = new URLSearchParams(searchParams)
    next.set('reference', trimmed)
    setSearchParams(next)
  }

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault()
    queryFromUser(reference)
  }

  const retryError = () => {
    if (!error) return
    const target = error.reference
    lastUrlRef.current = target
    if (urlReference !== target) {
      const next = new URLSearchParams(searchParams)
      next.set('reference', target)
      setSearchParams(next)
    }
    void runQuery(target)
  }

  const handleRemoveRecent = (value: string) => {
    setRecent((prev) => {
      const next = prev.filter((item) => item !== value)
      saveRecent(recentKey, next)
      return next
    })
  }

  const handleClearRecent = () => {
    clearRecentStorage(recentKey)
    setRecent([])
  }

  const mappedEvents: TraceEvent[] = (result?.events || []).map((event, index) => {
    const rawEvent = event || {}
    return {
      id: typeof rawEvent.id === 'string' && rawEvent.id ? rawEvent.id : rawEvent.eventKey || `event-${index}`,
      stage: typeof rawEvent.stage === 'string' && rawEvent.stage ? rawEvent.stage : '—',
      stageKey: typeof rawEvent.stageKey === 'string' && rawEvent.stageKey ? rawEvent.stageKey : 'custom',
      status: normalizeTraceStatus(rawEvent.status),
      timestamp: formatDateTime(rawEvent.timestamp),
      message: localizeTraceMessage(rawEvent, t),
      details: normalizeDetails(rawEvent.details),
    }
  })

  const outcome: OutcomeData | null = (() => {
    if (!result) return null
    const hasOutcomePayload = Boolean(result.outcome) || mappedEvents.length > 0
    if (!hasOutcomePayload) return null
    const rawOutcome = result.outcome || {}
    const details = result.details || {}
    const numericTotal = rawOutcome.totalAmount !== undefined && rawOutcome.totalAmount !== null
      ? Number(rawOutcome.totalAmount)
      : undefined
    return {
      type: normalizeOutcomeType(rawOutcome.type),
      message: localizeTraceMessage(rawOutcome, t),
      allowedActions: Array.isArray(rawOutcome.allowedActions)
        ? rawOutcome.allowedActions.map((action: unknown) => String(action))
        : [],
      orderNo: toOptionalString(rawOutcome.orderNo ?? details.orderNo),
      quoteNo: toOptionalString(rawOutcome.quoteNo ?? details.quoteNo),
      paymentNo: toOptionalString(rawOutcome.paymentNo ?? details.paymentNo),
      intentNo: toOptionalString(rawOutcome.intentNo ?? details.intentNo),
      traceId: toOptionalString(rawOutcome.traceId ?? result.traceId),
      policyReleaseId: toOptionalString(rawOutcome.policyReleaseId ?? details.policyReleaseId),
      policyVersion: toOptionalString(rawOutcome.policyVersion ?? details.policyVersion),
      totalAmount: numericTotal !== undefined && Number.isFinite(numericTotal) ? numericTotal : undefined,
      currency: toOptionalString(rawOutcome.currency) || undefined,
      createdAt: rawOutcome.createdAt ? formatDateTime(String(rawOutcome.createdAt)) : undefined,
      found: result.found,
    }
  })()

  const notFound = Boolean(result) && mappedEvents.length === 0
  const notFoundTitle = result?.found === true
    ? t('trace.noEvents')
    : t('trace.notFoundTitle', { defaultValue: 'Reference not found' })
  const notFoundDescription = t('trace.notFoundHint', {
    reference: submittedReference,
    defaultValue: 'No trace events were found for {{reference}} in the current workspace.',
  })
  const errorMessage = error ? localizeTraceError(error.error, t) : ''
  const errorReference = error?.reference || ''
  const inputChanged = searched && reference.trim() !== submittedReference && reference.trim().length > 0
  const visibleEvents = mappedEvents.map((event) => ({
    ...event,
    details: showDetails ? event.details : undefined,
  }))
  const currentEventId = mappedEvents.length > 0 ? mappedEvents[mappedEvents.length - 1].id : undefined
  const rawDetailEntries = result?.details && typeof result.details === 'object'
    ? Object.entries(result.details)
    : []

  return (
    <div className="space-y-5 sm:space-y-6 min-w-0">
      <PageHeader
        icon={<Activity className="w-5 h-5" aria-hidden="true" />}
        eyebrow={t('menu.operations')}
        title={t('trace.title')}
        subtitle={t('trace.subtitle')}
        meta={
          state.currentWorkspace ? (
            <span className="text-xs text-surface-secondary">
              {t('trace.workspaceScope', {
                workspace: state.currentWorkspace.name,
                defaultValue: 'Workspace: {{workspace}}',
              })}
            </span>
          ) : undefined
        }
      />

      {!workspaceReady ? (
        <EmptyState variant="loading" title={t('trace.loadingTitle')} />
      ) : (
        <>
          <form onSubmit={handleSubmit} className="flex flex-col sm:flex-row gap-2 min-w-0">
            <div className="relative flex-1 min-w-0">
              <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-surface-muted pointer-events-none" aria-hidden="true" />
              <input
                type="text"
                value={reference}
                onChange={(e) => setReference(e.target.value)}
                placeholder={t('trace.searchPlaceholder')}
                aria-label={t('common.searchTrace')}
                className="w-full min-h-[44px] pl-9 pr-4 py-2.5 rounded-md border border-surface-border-strong bg-surface-card text-sm text-surface-ink placeholder:text-surface-muted focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </div>
            <div className="flex gap-2">
              <button
                type="submit"
                disabled={!reference.trim()}
                className="inline-flex flex-1 sm:flex-none items-center justify-center gap-2 min-h-[44px] px-4 py-2.5 rounded-md bg-primary-700 text-white text-sm font-medium hover:bg-primary-800 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 disabled:cursor-not-allowed focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
              >
                {loading && <Loader2 className="w-4 h-4 animate-spin" aria-hidden="true" />}
                {loading ? t('common.querying') : t('common.search')}
              </button>
              {submittedReference && (
                <button
                  type="button"
                  onClick={() => queryFromUser(submittedReference)}
                  disabled={loading}
                  className="inline-flex items-center justify-center gap-1.5 min-h-[44px] px-3 py-2.5 rounded-md border border-surface-border bg-surface-card text-sm font-medium text-surface-ink hover:bg-surface-subtle disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                >
                  <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} aria-hidden="true" />
                  {t('common.refresh')}
                </button>
              )}
            </div>
          </form>

          {inputChanged && (
            <div
              role="status"
              className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning flex items-start gap-2"
            >
              <Clock className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
              <span>{t('trace.inputChanged')}</span>
            </div>
          )}

          {loading && result && (
            <div
              role="status"
              className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info flex items-start gap-2"
            >
              <Loader2 className="w-4 h-4 shrink-0 animate-spin mt-0.5" aria-hidden="true" />
              <span>
                {t('trace.loadingNew', {
                  reference: loadingReference || '',
                  defaultValue: 'Querying {{reference}}… showing the previous result until the new one arrives.',
                })}
              </span>
            </div>
          )}

          {error && (
            <div
              role="alert"
              className="rounded-md border border-status-error-border bg-status-error-bg p-4 text-sm text-status-error flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3"
            >
              <div className="flex items-start gap-2 min-w-0">
                <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
                <div className="min-w-0">
                  <p className="font-medium break-words">
                    {t('trace.queryFailedFor', {
                      reference: errorReference,
                      defaultValue: 'Query failed for {{reference}}',
                    })}
                  </p>
                  {errorMessage && <p className="text-xs mt-0.5 break-words">{errorMessage}</p>}
                </div>
              </div>
              <button
                type="button"
                onClick={retryError}
                className="self-start sm:self-center shrink-0 min-h-[40px] px-3 py-1.5 rounded-md border border-status-error-border bg-surface-card text-xs font-medium text-status-error hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
              >
                {t('trace.retryReference', {
                  reference: errorReference,
                  defaultValue: 'Retry {{reference}}',
                })}
              </button>
            </div>
          )}

          {!searched && (
            <EmptyState variant="empty" title={t('trace.searchPrompt')} description={t('trace.searchHint')} />
          )}

          {searched && loading && !result && (
            <EmptyState variant="loading" title={t('trace.loadingTitle')} />
          )}

          {recent.length > 0 && (
            <section className="rounded-md border border-surface-border bg-surface-card p-3 sm:p-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <button
                  type="button"
                  onClick={() => setRecentOpen((open) => !open)}
                  aria-expanded={recentOpen}
                  className="inline-flex items-center gap-2 min-h-[40px] px-1 text-sm font-medium text-surface-ink hover:text-status-info focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 rounded"
                >
                  <History className="w-4 h-4 text-surface-muted" aria-hidden="true" />
                  {t('trace.recentReferences')}
                  <Badge tone="default" size="sm">{recent.length}</Badge>
                  <ChevronDown
                    className={`w-4 h-4 text-surface-muted transition-transform ${recentOpen ? 'rotate-180' : ''}`}
                    aria-hidden="true"
                  />
                </button>
                {recentOpen && (
                  <button
                    type="button"
                    onClick={handleClearRecent}
                    className="inline-flex items-center gap-1.5 min-h-[40px] px-2 text-xs font-medium text-surface-muted hover:text-status-error rounded-md hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                  >
                    <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                    {t('trace.clearRecent', { defaultValue: 'Clear recent' })}
                  </button>
                )}
              </div>
              {recentOpen && (
                <div className="flex flex-wrap gap-2 mt-2">
                  {recent.map((item) => (
                    <div
                      key={item}
                      className="inline-flex max-w-full min-w-0 items-center gap-0.5 rounded-full border border-surface-border bg-surface-subtle pl-1 pr-0.5"
                    >
                      <button
                        type="button"
                        onClick={() => queryFromUser(item)}
                        className="min-h-[36px] min-w-0 px-2.5 py-1 font-mono text-xs text-surface-ink hover:text-status-info rounded-full focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 break-all text-left"
                      >
                        {item}
                      </button>
                      <IconButton
                        size="sm"
                        label={t('trace.removeRecent', {
                          reference: item,
                          defaultValue: 'Remove {{reference}} from recent references',
                        })}
                        onClick={() => handleRemoveRecent(item)}
                        className="rounded-full"
                      >
                        <X className="w-3.5 h-3.5" aria-hidden="true" />
                      </IconButton>
                    </div>
                  ))}
                </div>
              )}
            </section>
          )}

          {result && notFound && (
            <EmptyState
              variant="empty"
              title={notFoundTitle}
              description={notFoundDescription}
            />
          )}

          {result && outcome && (
            <section className="min-w-0">
              <h2 className="text-sm font-medium text-surface-ink mb-3">{t('trace.outcome')}</h2>
              <OutcomePanel outcome={outcome} />
            </section>
          )}

          {result && mappedEvents.length > 0 && (
            <section className="min-w-0">
              <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
                <h2 className="text-sm font-medium text-surface-ink break-words">
                  {t('trace.timeline')} · <span className="font-mono text-xs text-surface-muted break-all">{submittedReference}</span>
                </h2>
                <button
                  type="button"
                  onClick={() => setShowDetails((v) => !v)}
                  aria-expanded={showDetails}
                  className="inline-flex items-center gap-1.5 min-h-[40px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                >
                  {showDetails ? <EyeOff className="w-4 h-4" aria-hidden="true" /> : <Eye className="w-4 h-4" aria-hidden="true" />}
                  {showDetails ? t('trace.hideTechnicalDetails') : t('trace.showTechnicalDetails')}
                </button>
              </div>
              <TraceTimeline events={visibleEvents} currentEventId={currentEventId} />
              {rawDetailEntries.length > 0 && showDetails && (
                <div className="mt-3 rounded-md border border-surface-border bg-surface-card p-4 text-xs">
                  <h3 className="text-surface-muted mb-2">{t('trace.technicalDetails')}</h3>
                  <dl className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                    {rawDetailEntries.map(([key, value]) => (
                      <div key={key} className="flex flex-col sm:flex-row gap-1 sm:gap-2 min-w-0">
                        <dt className="text-surface-muted sm:min-w-[120px] font-mono break-all">{key}:</dt>
                        <dd className="font-mono break-all text-surface-ink">{formatDetailValue(value)}</dd>
                      </div>
                    ))}
                  </dl>
                </div>
              )}
            </section>
          )}

          {searched && !loading && !error && !result && (
            <EmptyState variant="empty" title={t('trace.noEvents')} description={t('trace.noEventsHint')} />
          )}
        </>
      )}
    </div>
  )
}
