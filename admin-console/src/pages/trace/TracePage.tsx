import { useCallback, useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { Activity, Search, Globe, RefreshCw, Eye, EyeOff, AlertTriangle, Clock } from 'lucide-react'
import TraceTimeline, { type TraceEvent } from '@/components/business/trace/TraceTimeline'
import OutcomePanel, { type OutcomeData } from '@/components/business/trace/OutcomePanel'
import EmptyState from '@/components/EmptyState'
import { traceApi, isStaleError } from '@/services/api'
import { getUserRoles, hasPermission } from '@/services/permissions'
import { formatDateTime } from '@/utils/format'
import { apiErrorMessage } from '@/utils/errors'
import { useConsole } from '@/contexts/ConsoleContext'

const RECENT_KEY = 'ce:trace:recent'

function loadRecent(): string[] {
  try {
    const raw = localStorage.getItem(RECENT_KEY)
    const parsed = raw ? JSON.parse(raw) : []
    return Array.isArray(parsed) ? parsed.filter((item) => typeof item === 'string').slice(0, 5) : []
  } catch {
    return []
  }
}

function saveRecent(list: string[]) {
  try {
    localStorage.setItem(RECENT_KEY, JSON.stringify(list.slice(0, 5)))
  } catch {
    // ignore storage quota errors
  }
}

function localizeTraceMessage(message: string | undefined, t: any): string {
  if (!message) return ''
  const rules: Array<[RegExp, string]> = [
    [/Trusted quote generated/i, 'trace.messages.quoteGenerated'],
    [/Payment intent created and bound to quote/i, 'trace.messages.intentCreated'],
    [/Order accepted from trusted quote/i, 'trace.messages.orderAccepted'],
    [/Order accepted from direct input/i, 'trace.messages.orderDirect'],
    [/Payment succeeded/i, 'trace.messages.paymentSucceeded'],
    [/PSP response was lost/i, 'trace.messages.paymentUnknown'],
    [/PSP request timed out/i, 'trace.messages.paymentTimeout'],
    [/Payment was declined by the controlled PSP simulator/i, 'trace.messages.paymentDeclined'],
    [/Original PSP reference resolved as declined/i, 'trace.messages.paymentQueryDeclined'],
    [/Original PSP reference is still UNKNOWN/i, 'trace.messages.paymentStillUnknown'],
    [/Pending request status updated to RECOVERED/i, 'trace.messages.continuityRecovered'],
  ]
  for (const [pattern, key] of rules) {
    if (pattern.test(message)) return t(key)
  }
  return message
}

export default function TracePage() {
  const { t, i18n } = useTranslation()
  const [searchParams] = useSearchParams()
  const { state } = useConsole()
  const generation = state.generation
  const workspaceReady = !!state.currentWorkspace && !state.loadingWorkspace
  const [reference, setReference] = useState(searchParams.get('reference') || '')
  const [submittedReference, setSubmittedReference] = useState('')
  const [events, setEvents] = useState<TraceEvent[]>([])
  const [outcome, setOutcome] = useState<OutcomeData | null>(null)
  const [rawResponse, setRawResponse] = useState<any | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [searched, setSearched] = useState(false)
  const [showDetails, setShowDetails] = useState(false)
  const [recent, setRecent] = useState<string[]>(loadRecent)
  const canViewDetails = hasPermission(getUserRoles(), 'av:view')

  useEffect(() => {
    const lang = searchParams.get('lang')
    if (lang === 'en' || lang === 'zh') {
      void i18n.changeLanguage(lang)
    }
  }, [searchParams, i18n])

  const runQuery = useCallback(async (ref: string) => {
    const trimmed = ref.trim()
    if (!trimmed) return
    setLoading(true)
    setError(null)
    setSearched(true)
    try {
      const response = await traceApi.query(trimmed)
      setRawResponse(response)
      const mappedEvents: TraceEvent[] = (response.events || []).map((event: any) => ({
        id: event.id,
        stage: event.stage,
        stageKey: event.stageKey,
        status: event.status,
        timestamp: formatDateTime(event.timestamp),
        message: localizeTraceMessage(event.message, t),
        details: event.details,
      }))
      setEvents(mappedEvents)
      const o = response.outcome || {}
      setOutcome(mappedEvents.length === 0 ? null : {
        type: o.type || 'pending',
        message: localizeTraceMessage(o.message, t),
        allowedActions: o.allowedActions || [],
        orderNo: o.orderNo || undefined,
        quoteNo: o.quoteNo || undefined,
        paymentNo: o.paymentNo || undefined,
        traceId: o.traceId || response.traceId || undefined,
        totalAmount: o.totalAmount !== undefined && o.totalAmount !== null ? Number(o.totalAmount) : undefined,
        currency: o.currency || 'CNY',
        createdAt: o.createdAt ? formatDateTime(o.createdAt) : undefined,
      })
      setSubmittedReference(trimmed)
      setRecent((prev) => {
        const next = [trimmed, ...prev.filter((item) => item !== trimmed)].slice(0, 5)
        saveRecent(next)
        return next
      })
    } catch (err: any) {
      if (!isStaleError(err)) {
        setEvents([])
        setOutcome(null)
        setRawResponse(null)
        setError(apiErrorMessage(err, t, 'trace.queryFailed'))
      }
    } finally {
      setLoading(false)
    }
  }, [t])

  useEffect(() => {
    if (!workspaceReady) return
    setEvents([])
    setOutcome(null)
    setRawResponse(null)
    setError(null)
    setSearched(false)
    setLoading(false)
    const initial = searchParams.get('reference')
    if (initial) {
      setReference(initial)
      void runQuery(initial)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [generation, workspaceReady])

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault()
    void runQuery(reference)
  }

  const handleRecent = (value: string) => {
    setReference(value)
    void runQuery(value)
  }

  const visibleEvents = events.map((event) => ({
    ...event,
    details: showDetails && canViewDetails ? event.details : undefined,
  }))
  const currentEventId = events.length > 0 ? events[events.length - 1].id : undefined
  const inputChanged = searched && reference.trim() !== submittedReference && reference.trim().length > 0

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-3">
        <div className="w-10 h-10 rounded-lg bg-primary-50 dark:bg-primary-900/30 flex items-center justify-center">
          <Activity className="w-5 h-5 text-primary-600" />
        </div>
        <div>
          <h1 className="text-xl font-semibold text-surface-ink dark:text-slate-100">{t('trace.title')}</h1>
          <p className="text-sm text-surface-muted">{t('trace.subtitle')}</p>
        </div>
      </div>

      <form onSubmit={handleSubmit} className="flex flex-col sm:flex-row gap-2">
        <div className="relative flex-1">
          <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-surface-muted" />
          <input
            type="text"
            value={reference}
            onChange={(e) => setReference(e.target.value)}
            placeholder={t('trace.searchPlaceholder')}
            aria-label={t('common.searchTrace')}
            className="w-full pl-9 pr-4 py-2.5 rounded-lg border border-surface-border dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-surface-ink dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
          />
        </div>
        <button
          type="submit"
          disabled={loading || !reference.trim()}
          className="px-4 py-2.5 rounded-lg bg-primary-600 text-white text-sm font-medium hover:bg-primary-700 disabled:opacity-50"
        >
          {loading ? t('common.querying') : t('common.search')}
        </button>
        {submittedReference && (
          <button
            type="button"
            onClick={() => void runQuery(submittedReference)}
            disabled={loading}
            className="inline-flex items-center justify-center gap-1.5 px-3 py-2.5 rounded-lg border border-surface-border bg-white dark:bg-slate-900 text-sm font-medium text-surface-ink dark:text-slate-200 disabled:opacity-50"
          >
            <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} />
            {t('common.refresh')}
          </button>
        )}
      </form>

      {inputChanged && (
        <div className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-status-warning flex items-center gap-2">
          <Clock className="w-3.5 h-3.5" /> {t('trace.inputChanged')}
        </div>
      )}

      {error && (
        <div role="alert" className="rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-status-error flex items-center justify-between gap-3">
          <span className="flex items-center gap-2"><AlertTriangle className="w-4 h-4 flex-shrink-0" /> {error}</span>
          <button onClick={() => void runQuery(reference)} className="text-xs font-medium underline shrink-0">{t('common.retry')}</button>
        </div>
      )}

      {!searched && (
        <div className="space-y-4">
          <EmptyState variant="empty" title={t('trace.searchPrompt')} description={t('trace.searchHint')} />
          {recent.length > 0 && (
            <div className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-4">
              <div className="text-xs font-medium text-surface-muted mb-2">{t('trace.recentReferences')}</div>
              <div className="flex flex-wrap gap-2">
                {recent.map((item) => (
                  <button
                    key={item}
                    type="button"
                    onClick={() => handleRecent(item)}
                    className="px-2.5 py-1 rounded-full border border-surface-border bg-surface-page dark:bg-slate-800 font-mono text-[11px] text-surface-ink dark:text-slate-200 hover:border-primary-300"
                  >
                    {item}
                  </button>
                ))}
              </div>
            </div>
          )}
        </div>
      )}

      {searched && loading && (
        <EmptyState variant="loading" title={t('trace.loadingTitle')} />
      )}

      {searched && !loading && !error && events.length === 0 && (
        <EmptyState variant="empty" title={t('trace.noEvents')} description={t('trace.noEventsHint')} />
      )}

      {!loading && outcome && (
        <section>
          <h2 className="text-sm font-medium text-surface-ink dark:text-slate-200 mb-3">{t('trace.outcome')}</h2>
          <OutcomePanel outcome={outcome} />
        </section>
      )}

      {!loading && events.length > 0 && (
        <section>
          <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
            <h2 className="text-sm font-medium text-surface-ink dark:text-slate-200">
              {t('trace.timeline')} · <span className="font-mono text-xs text-surface-muted">{submittedReference}</span>
            </h2>
            {canViewDetails ? (
              <button
                type="button"
                onClick={() => setShowDetails((v) => !v)}
                className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg border border-surface-border bg-white dark:bg-slate-900 text-xs font-medium text-surface-ink dark:text-slate-200 hover:bg-surface-page"
              >
                {showDetails ? <EyeOff className="w-3.5 h-3.5" /> : <Eye className="w-3.5 h-3.5" />}
                {showDetails ? t('trace.hideTechnicalDetails') : t('trace.showTechnicalDetails')}
              </button>
            ) : (
              <span className="text-xs text-surface-muted">{t('trace.noPermission')}</span>
            )}
          </div>
          <TraceTimeline events={visibleEvents} currentEventId={currentEventId} />
          {rawResponse?.details && Object.keys(rawResponse.details).length > 0 && showDetails && canViewDetails && (
            <div className="mt-3 rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-4 text-xs">
              <h3 className="text-surface-muted mb-2">{t('trace.technicalDetails')}</h3>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                {Object.entries(rawResponse.details).map(([key, value]) => (
                  <div key={key} className="flex gap-2">
                    <span className="text-surface-muted min-w-[120px] font-mono">{key}:</span>
                    <span className="font-mono break-all text-surface-ink dark:text-slate-200">{String(value)}</span>
                  </div>
                ))}
              </div>
            </div>
          )}
        </section>
      )}

      <section className="border border-surface-border dark:border-slate-700 rounded-xl p-4">
        <div className="flex items-center gap-2 mb-2">
          <Globe className="w-4 h-4 text-surface-muted" />
          <h3 className="text-sm font-medium text-surface-muted">{t('trace.localization')}</h3>
        </div>
        <div className="flex gap-3 text-sm">
          <a href="/trace?lang=en" className="text-primary-600 hover:underline" data-testid="lang-link-en">English</a>
          <a href="/trace?lang=zh" className="text-primary-600 hover:underline" data-testid="lang-link-zh">中文</a>
        </div>
      </section>
    </div>
  )
}
