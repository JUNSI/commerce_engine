import NativeSelect from '@/components/ui/NativeSelect'
import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router-dom'
import { AlertTriangle, ArrowUpRight } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import StatusInline from '@/components/ui/StatusInline'
import EmptyState from '@/components/EmptyState'
import PageState from '@/components/PageState'
import TraceCopyButton from '@/components/business/trace/CopyButton'
import { localizeTraceMessage } from '@/components/business/trace/traceLocalization'
import { traceApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { serviceDomainLabel } from '@/utils/serviceLabel'

type SpanStatus = 'ok' | 'error' | 'retry' | 'unknown'

interface NormalizedSpan {
  id: string
  traceId: string
  rawTraceId?: string
  parentId?: string
  referenceId?: string
  service: string
  operation: string
  status: SpanStatus
  rawStatus?: string
  startOffsetMs: number
  durationMs: number
  timestamp?: string
  errorMessage?: string
  rawType?: string
}

interface TraceGroup {
  traceId: string
  spans: NormalizedSpan[]
  totalDurationMs: number
}

function toFiniteNumber(value: unknown, fallback = 0): number {
  if (value === null || value === undefined || value === '') return fallback
  const n = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(n) ? n : fallback
}

function toMs(value: number): string {
  if (!Number.isFinite(value)) return '—'
  const rounded = Math.round(value * 10) / 10
  return `${rounded} ms`
}

function normalizeStatus(value: unknown): SpanStatus {
  const status = typeof value === 'string' ? value.toLowerCase() : ''
  if (['ok', 'success', 'completed', 'succeeded'].includes(status)) return 'ok'
  if (['error', 'failed', 'failure', 'rejected', 'declined', 'risk_unavailable', 'timeout'].includes(status)) return 'error'
  if (['retry', 'pending', 'pending_review', 'processing', 'in_progress'].includes(status)) return 'retry'
  return 'unknown'
}

function parseTimestamp(value?: string): number | null {
  if (!value) return null
  const parsed = Date.parse(value.includes('T') ? value : value.replace(' ', 'T'))
  return Number.isFinite(parsed) ? parsed : null
}

function normalizeSpans(rawEvents: unknown[]): NormalizedSpan[] {
  const seenIds = new Map<string, number>()
  return rawEvents.map((entry, index) => {
    const raw = (entry && typeof entry === 'object' ? entry : {}) as Record<string, any>
    const baseId = String(raw.id || raw.eventKey || raw.spanId || `event-${index}`)
    const seen = seenIds.get(baseId) || 0
    seenIds.set(baseId, seen + 1)
    const id = seen === 0 ? baseId : `${baseId}-${seen}`
    const status = normalizeStatus(raw.status)
    return {
      id,
      traceId: String(raw.transactionId || raw.referenceId || raw.traceId || `trace-${index}`),
      rawTraceId: raw.traceId ? String(raw.traceId) : undefined,
      parentId: raw.parentId ? String(raw.parentId) : undefined,
      referenceId: raw.referenceId ? String(raw.referenceId) : undefined,
      service: String(raw.source || raw.service || '—'),
      operation: String(raw.stage || raw.operation || raw.stageKey || raw.name || '—'),
      status,
      rawStatus: raw.status ? String(raw.status) : undefined,
      startOffsetMs: Math.max(0, toFiniteNumber(raw.startOffset ?? raw.startMs, 0)),
      durationMs: Math.max(0, toFiniteNumber(raw.duration ?? raw.durationMs, 0)),
      timestamp: raw.timestamp ? String(raw.timestamp) : undefined,
      errorMessage: status === 'error' && raw.message ? String(raw.message) : undefined,
      rawType: raw.stageKey ? String(raw.stageKey) : raw.type ? String(raw.type) : undefined,
    }
  })
}

function groupSpans(spans: NormalizedSpan[]): TraceGroup[] {
  const groups = new Map<string, NormalizedSpan[]>()
  spans.forEach((span) => {
    const list = groups.get(span.traceId)
    if (list) list.push(span)
    else groups.set(span.traceId, [span])
  })
  return Array.from(groups.entries()).map(([traceId, groupSpansList]) => {
    const timestamped = groupSpansList.map((span, index) => ({
      span,
      index,
      ts: parseTimestamp(span.timestamp),
    }))
    const allTimed = timestamped.length > 0 && timestamped.every((item) => item.ts !== null)
    let sortedSpans: NormalizedSpan[]
    let totalDurationMs = 0
    if (allTimed) {
      sortedSpans = [...timestamped]
        .sort((a, b) => (a.ts! - b.ts!) || (a.index - b.index))
        .map((item, idx, list) => {
          const next = list[idx + 1]
          const offset = Math.max(0, item.ts! - list[0].ts!)
          const gap = next ? Math.max(0, next.ts! - item.ts!) : 0
          return { ...item.span, startOffsetMs: offset, durationMs: gap }
        })
      const first = timestamped.reduce((min, item) => Math.min(min, item.ts!), Number.POSITIVE_INFINITY)
      const last = timestamped.reduce((max, item) => Math.max(max, item.ts!), 0)
      totalDurationMs = Math.max(0, last - first)
      return { traceId, spans: sortedSpans, totalDurationMs: Number.isFinite(totalDurationMs) ? totalDurationMs : 0 }
    }
    sortedSpans = groupSpansList
      .map((span, index) => ({ span, index }))
      .sort((a, b) => a.span.startOffsetMs - b.span.startOffsetMs || a.index - b.index)
      .map(({ span }) => span)
    totalDurationMs = sortedSpans.reduce((max, span) => Math.max(max, span.startOffsetMs + span.durationMs), 0)
    return { traceId, spans: sortedSpans, totalDurationMs: Number.isFinite(totalDurationMs) ? totalDurationMs : 0 }
  })
}

const statusMeta: Record<SpanStatus, { barClass: string; tone: 'success' | 'danger' | 'warning' | 'default'; labelKey: string; fallback: string }> = {
  ok: { barClass: 'bg-status-success', tone: 'success', labelKey: 'trace.success', fallback: 'Success' },
  error: { barClass: 'bg-status-error', tone: 'danger', labelKey: 'av.waterfallStatusError', fallback: 'Error' },
  retry: { barClass: 'bg-status-warning', tone: 'warning', labelKey: 'av.waterfallStatusRetry', fallback: 'Pending/Retry' },
  unknown: { barClass: 'bg-surface-muted', tone: 'default', labelKey: 'trace.unknown', fallback: 'Unknown' },
}

export default function OtelWaterfallView() {
  const { t } = useTranslation()
  const [searchParams, setSearchParams] = useSearchParams()
  const urlTraceId = (searchParams.get('traceId') || '').trim()
  const [selectedTraceId, setSelectedTraceId] = useState(urlTraceId)
  const [selectedSpanId, setSelectedSpanId] = useState<string | null>(null)

  const { data: recentRes, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['av', 'recentTraceEvents', 300],
    queryFn: () => traceApi.recent({ limit: 300 }),
  })

  const rawSpans = useMemo(() => {
    const events = (recentRes as any)?.events
    return Array.isArray(events) ? events : []
  }, [recentRes])

  const normalizedSpans = useMemo(() => normalizeSpans(rawSpans), [rawSpans])
  const traceGroups = useMemo(() => groupSpans(normalizedSpans), [normalizedSpans])

  useEffect(() => {
    if (traceGroups.length === 0) {
      setSelectedTraceId('')
      return
    }
    setSelectedTraceId((prev) => {
      if (prev && traceGroups.some((group) => group.traceId === prev)) return prev
      if (urlTraceId) {
        const matched = traceGroups.find((group) => group.traceId === urlTraceId
          || group.spans.some((span) => span.rawTraceId === urlTraceId))
        if (matched) return matched.traceId
      }
      return traceGroups[0].traceId
    })
  }, [traceGroups, urlTraceId])

  useEffect(() => {
    setSelectedSpanId(null)
  }, [selectedTraceId])

  const requestedTraceMissing = Boolean(urlTraceId) && traceGroups.length > 0
    && !traceGroups.some((group) => group.traceId === urlTraceId
      || group.spans.some((span) => span.rawTraceId === urlTraceId))
  const selectedGroup = traceGroups.find((group) => group.traceId === selectedTraceId) || traceGroups[0] || null
  const spans = selectedGroup?.spans || []
  const totalDuration = selectedGroup?.totalDurationMs || 0
  const scaleTotal = totalDuration > 0 ? totalDuration : 1
  const selectedSpan = selectedSpanId ? spans.find((span) => span.id === selectedSpanId) || null : null
  const errorSpans = spans.filter((span) => span.status === 'error')
  const traceReference = selectedGroup?.traceId || spans.find((span) => span.referenceId)?.referenceId
  const stageLabel = (span: NormalizedSpan) => {
    const key = span.rawType ? `trace.stages.${span.rawType}` : ''
    return key ? t(key, { defaultValue: span.operation }) : span.operation
  }

  const selectTrace = (traceId: string) => {
    setSelectedTraceId(traceId)
    const next = new URLSearchParams(searchParams)
    if (traceId) next.set('traceId', traceId)
    else next.delete('traceId')
    setSearchParams(next, { replace: true })
  }

  const scrollToSpan = (spanId: string) => {
    setSelectedSpanId(spanId)
    const target = document.getElementById(`waterfall-span-${spanId}`)
    target?.focus()
  }

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="min-w-0">
          <p className="text-sm text-surface-muted break-words">
            {t('av.waterfallSourceNote', {
              defaultValue: 'Event timeline derived from real Commerce Runtime transaction trace events (occurredAt). Span duration is the interval to the next event; no synthetic spans are generated.',
            })}
          </p>
        </div>
      </div>

      {isLoading && (
        <Card>
          <div role="status" aria-busy="true" className="space-y-3">
            <span className="sr-only">{t('common.loading')}</span>
            <div className="h-5 w-48 rounded bg-surface-subtle animate-pulse" />
            <div className="h-10 w-full rounded bg-surface-subtle animate-pulse" />
            {Array.from({ length: 5 }).map((_, index) => (
              <div key={index} className="h-8 w-full rounded bg-surface-subtle animate-pulse" />
            ))}
          </div>
        </Card>
      )}

      {!isLoading && isError && (
        <Card>
          <PageState
            state="error"
            title={t('av.waterfallLoadError', { defaultValue: 'Failed to load trace spans' })}
            description={apiErrorMessage(error, t, 'av.waterfallLoadError')}
            onRetry={() => void refetch()}
          />
        </Card>
      )}

      {!isLoading && !isError && traceGroups.length === 0 && (
        <Card>
          <EmptyState
            variant="empty"
            title={t('av.waterfallEmptyTitle', { defaultValue: 'No trace spans found' })}
            description={t('av.waterfallEmptyDesc', {
              defaultValue: 'No transaction trace events were returned for the current workspace. Run a transaction and refresh.',
            })}
          />
        </Card>
      )}

      {!isLoading && !isError && selectedGroup && (
        <>
          {requestedTraceMissing && (
            <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
              {t('av.waterfallTraceNotFound', {
                traceId: urlTraceId,
                defaultValue: 'Trace {{traceId}} was not found in the current workspace; showing the latest trace instead.',
              })}
            </div>
          )}
          <Card>
            <div className="flex flex-col gap-3">
              <div className="flex flex-col gap-2 sm:flex-row sm:items-end sm:justify-between">
                <div className="min-w-0 flex-1">
                  <label htmlFor="waterfall-trace-select" className="block text-xs font-medium text-surface-muted mb-1">
                    {t('av.waterfallSelectTrace', { defaultValue: 'Trace' })}
                  </label>
                  <NativeSelect
                    id="waterfall-trace-select"
                    value={selectedGroup.traceId}
                    onChange={(e) => selectTrace(e.target.value)}
                    className="w-full min-h-[40px] max-w-full rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink focus:outline-none focus:ring-2 focus:ring-status-info/30"
                  >
                    {traceGroups.map((group) => (
                      <option key={group.traceId} value={group.traceId}>
                        {group.traceId}
                      </option>
                    ))}
                  </NativeSelect>
                </div>
                <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
                  <span className="inline-flex items-center gap-1 min-w-0">
                    <span>{t('av.waterfallGroupLabel', { defaultValue: 'Transaction reference' })}:</span>
                    <code className="font-mono text-surface-ink break-all">{selectedGroup.traceId}</code>
                    <TraceCopyButton
                      value={selectedGroup.traceId}
                      label={`${t('av.waterfallGroupLabel', { defaultValue: 'Transaction reference' })} ${selectedGroup.traceId}`}
                      className="-my-2"
                    />
                  </span>
                  <Badge tone="info" size="sm">
                    {t('av.waterfallSpanCount', { count: spans.length, defaultValue: '{{count}} spans' })}
                  </Badge>
                  <Badge tone="default" size="sm">
                    {t('av.waterfallTotal', { duration: toMs(totalDuration), defaultValue: 'Total {{duration}}' })}
                  </Badge>
                  {traceReference && (
                    <Link
                      to={`/trace?reference=${encodeURIComponent(traceReference)}`}
                      className="inline-flex items-center gap-1 min-h-[36px] rounded-md border border-surface-border bg-surface-card px-2.5 py-1 text-xs font-medium text-status-info hover:bg-surface-subtle"
                    >
                      {t('av.waterfallOpenSelectedTrace', { defaultValue: 'View transaction details' })}
                      <ArrowUpRight className="h-3.5 w-3.5" aria-hidden="true" />
                    </Link>
                  )}
                </div>
              </div>

              <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted" aria-label={t('av.waterfallLegend', { defaultValue: 'Status legend' })}>
                {(Object.keys(statusMeta) as SpanStatus[]).map((status) => (
                  <span key={status} className="inline-flex items-center gap-1.5">
                    <span className={`w-2 h-2 rounded-full ${statusMeta[status].barClass}`} aria-hidden="true" />
                    {t(statusMeta[status].labelKey, { defaultValue: statusMeta[status].fallback })}
                  </span>
                ))}
              </div>

              {errorSpans.length > 0 && (
                <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg p-3 text-xs text-status-error space-y-1">
                  <p className="font-medium flex items-center gap-1.5">
                    <AlertTriangle className="w-4 h-4 shrink-0" aria-hidden="true" />
                    {t('av.waterfallErrorsInTrace', {
                      count: errorSpans.length,
                      defaultValue: '{{count}} span(s) reported an error',
                    })}
                  </p>
                  {errorSpans.map((span) => (
                    <button
                      key={span.id}
                      type="button"
                      onClick={() => scrollToSpan(span.id)}
                      className="block text-left w-full rounded px-1 py-0.5 hover:bg-surface-card/60 focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 break-words"
                    >
                      <span className="font-mono" title={span.service}>{serviceDomainLabel(span.service, t)}</span> · {stageLabel(span)}
                      {span.errorMessage ? ` — ${localizeTraceMessage({ message: span.errorMessage }, t)}` : ` — ${t('av.waterfallErrorGeneric', { defaultValue: 'Span reported error status' })}`}
                    </button>
                  ))}
                </div>
              )}
            </div>
          </Card>

          <Card bodyClassName="p-2 sm:p-4">
            <div className="hidden md:grid md:grid-cols-[minmax(0,2fr)_minmax(0,1.2fr)_5.5rem_minmax(0,2fr)_5rem] gap-2 px-2 pb-2 text-xs font-medium text-surface-muted border-b border-surface-border">
              <span>{t('av.waterfallSpan', { defaultValue: 'Span' })}</span>
              <span>{t('av.waterfallService', { defaultValue: 'Service' })}</span>
              <span>{t('av.waterfallStatus', { defaultValue: 'Status' })}</span>
              <div className="flex items-center justify-between gap-2">
                <span>{t('av.waterfallTimeline', { defaultValue: 'Timeline' })}</span>
                <span className="font-mono font-normal">0 — {toMs(totalDuration)}</span>
              </div>
              <span className="text-right">{t('av.waterfallDuration', { defaultValue: 'Duration' })}</span>
            </div>

            <div className="space-y-1">
              {spans.map((span, index) => {
                const isSelected = selectedSpanId === span.id
                const meta = statusMeta[span.status]
                const statusLabel = t(meta.labelKey, { defaultValue: meta.fallback })
                const leftPct = Math.min(100, Math.max(0, (span.startOffsetMs / scaleTotal) * 100))
                const rawWidthPct = (span.durationMs / scaleTotal) * 100
                const widthPct = Math.max(0.5, Math.min(100 - leftPct, Number.isFinite(rawWidthPct) ? rawWidthPct : 0))
                const rowClass = `w-full text-left rounded-md px-2 py-2 transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 border ${
                  isSelected ? 'bg-status-info-bg border-status-info-border' : 'border-transparent hover:bg-surface-subtle'
                }`
                const bar = (
                  <div className="relative h-5 rounded bg-surface-subtle overflow-hidden min-w-0">
                    {span.durationMs > 0 ? (
                      <div
                        className={`absolute top-1 h-3 rounded-sm ${meta.barClass}`}
                        style={{ left: `${leftPct}%`, width: `${widthPct}%` }}
                        title={toMs(span.durationMs)}
                      />
                    ) : (
                      <div
                        className={`absolute top-1 h-3 w-1 rounded-full ${meta.barClass}`}
                        style={{ left: `${Math.min(99, leftPct)}%` }}
                        title={t('av.waterfallEndEvent', { defaultValue: 'Final event (no following interval)' })}
                      />
                    )}
                  </div>
                )
                return (
                  <button
                    key={span.id}
                    id={`waterfall-span-${span.id}`}
                    type="button"
                    aria-pressed={isSelected}
                    onClick={() => setSelectedSpanId(isSelected ? null : span.id)}
                    aria-label={`${stageLabel(span)}, ${serviceDomainLabel(span.service, t)}, ${statusLabel}, ${toMs(span.durationMs)}`}
                    className={rowClass}
                  >
                    <span className="md:hidden flex flex-col gap-1">
                      <span className="flex flex-wrap items-center gap-2">
                        <span className="text-sm font-medium text-surface-ink break-all">
                          <span className="mr-1.5 font-mono text-xs text-surface-muted">{index + 1}</span>
                          {stageLabel(span)}
                        </span>
                        <StatusInline tone={meta.tone} label={statusLabel} />
                      </span>
                      <span className="text-xs text-surface-secondary break-all">
                        {serviceDomainLabel(span.service, t)} · <span className="font-mono">{toMs(span.durationMs)}</span>
                      </span>
                      {bar}
                    </span>
                    <span className="hidden md:grid md:grid-cols-[minmax(0,2fr)_minmax(0,1.2fr)_5.5rem_minmax(0,2fr)_5rem] gap-2 items-center text-xs">
                      <span className="min-w-0 flex flex-wrap items-center gap-1.5">
                        <span className="font-mono text-xs text-surface-muted">{index + 1}</span>
                        <span className="text-sm font-medium text-surface-ink break-all">{stageLabel(span)}</span>
                      </span>
                      <span className="text-surface-secondary truncate" title={span.service}>{serviceDomainLabel(span.service, t)}</span>
                      <span><StatusInline tone={meta.tone} label={statusLabel} /></span>
                      {bar}
                      <span className="text-right font-mono text-surface-secondary">{toMs(span.durationMs)}</span>
                    </span>
                  </button>
                )
              })}
            </div>
          </Card>

          {selectedSpan && (
            <Card title={t('av.spanDetails')}>
              <dl className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4 text-sm">
                <div className="min-w-0">
                  <dt className="text-xs text-surface-muted">{t('av.waterfallOperation', { defaultValue: 'Operation' })}</dt>
                  <dd className="mt-0.5 font-medium text-surface-ink break-all">{stageLabel(selectedSpan)}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-xs text-surface-muted">{t('av.waterfallService', { defaultValue: 'Service' })}</dt>
                  <dd className="mt-0.5 font-medium text-surface-ink break-all" title={selectedSpan.service}>{serviceDomainLabel(selectedSpan.service, t)}</dd>
                </div>
                <div>
                  <dt className="text-xs text-surface-muted">{t('av.waterfallStatus', { defaultValue: 'Status' })}</dt>
                  <dd className="mt-0.5 flex flex-wrap items-center gap-2">
                    <StatusInline
                      tone={statusMeta[selectedSpan.status].tone}
                      label={t(statusMeta[selectedSpan.status].labelKey, { defaultValue: statusMeta[selectedSpan.status].fallback })}
                    />
                    {selectedSpan.rawStatus && <span className="font-mono text-xs text-surface-muted">{selectedSpan.rawStatus}</span>}
                  </dd>
                </div>
                <div>
                  <dt className="text-xs text-surface-muted">{t('av.waterfallDuration', { defaultValue: 'Duration' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink">{toMs(selectedSpan.durationMs)}</dd>
                </div>
                <div>
                  <dt className="text-xs text-surface-muted">{t('av.waterfallStartOffset', { defaultValue: 'Start offset' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink">{toMs(selectedSpan.startOffsetMs)}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-xs text-surface-muted">{t('av.waterfallSpanId', { defaultValue: 'Span ID' })}</dt>
                  <dd className="mt-0.5 flex items-start gap-1 min-w-0">
                    <span className="font-mono text-surface-ink break-all">{selectedSpan.id}</span>
                    <TraceCopyButton value={selectedSpan.id} label={`Span ID ${selectedSpan.id}`} className="-my-1.5 shrink-0" />
                  </dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-xs text-surface-muted">{t('av.waterfallGroupLabel', { defaultValue: 'Transaction reference' })}</dt>
                  <dd className="mt-0.5 flex items-start gap-1 min-w-0">
                    <span className="font-mono text-surface-ink break-all">{selectedSpan.traceId}</span>
                    <TraceCopyButton value={selectedSpan.traceId} label={`Reference ${selectedSpan.traceId}`} className="-my-1.5 shrink-0" />
                  </dd>
                </div>
                {selectedSpan.referenceId && (
                  <div className="min-w-0">
                    <dt className="text-xs text-surface-muted">{t('av.waterfallReference', { defaultValue: 'Reference' })}</dt>
                    <dd className="mt-0.5 min-w-0">
                      <Link
                        to={`/trace?reference=${encodeURIComponent(selectedSpan.referenceId)}`}
                        className="font-mono text-xs break-all text-status-info hover:underline"
                      >
                        {selectedSpan.referenceId}
                      </Link>
                    </dd>
                  </div>
                )}
                <div className="min-w-0">
                  <dt className="text-xs text-surface-muted">{t('av.waterfallTimestamp', { defaultValue: 'Timestamp' })}</dt>
                  <dd className="mt-0.5 text-surface-ink break-words">{selectedSpan.timestamp || '—'}</dd>
                </div>
                {selectedSpan.rawType && (
                  <div>
                    <dt className="text-xs text-surface-muted">{t('av.waterfallType', { defaultValue: 'Type' })}</dt>
                    <dd className="mt-0.5 font-mono text-xs text-surface-ink break-all">{selectedSpan.rawType}</dd>
                  </div>
                )}
                {selectedSpan.rawTraceId && selectedSpan.rawTraceId !== selectedSpan.traceId && (
                  <div className="min-w-0">
                    <dt className="text-xs text-surface-muted">{t('av.waterfallEventTraceId', { defaultValue: 'Event trace ID' })}</dt>
                    <dd className="mt-0.5 font-mono text-xs text-surface-ink break-all">{selectedSpan.rawTraceId}</dd>
                  </div>
                )}
              </dl>

              {selectedSpan.status === 'error' && (
                <div role="alert" className="mt-4 flex items-start gap-2 rounded-md border border-status-error-border bg-status-error-bg p-3 text-xs text-status-error">
                  <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
                  <span className="break-words">
                    {selectedSpan.errorMessage
                      ? localizeTraceMessage({ message: selectedSpan.errorMessage }, t)
                      : t('av.waterfallErrorGeneric', { defaultValue: 'Span reported error status' })}
                  </span>
                </div>
              )}
            </Card>
          )}
        </>
      )}
    </div>
  )
}
