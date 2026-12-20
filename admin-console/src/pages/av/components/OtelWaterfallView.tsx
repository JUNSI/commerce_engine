import NativeSelect from '@/components/ui/NativeSelect'
import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { AlertTriangle, RefreshCw } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'
import PageState from '@/components/PageState'
import TraceCopyButton from '@/components/business/trace/CopyButton'
import { avApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'

type SpanStatus = 'ok' | 'error' | 'retry' | 'unknown'

interface NormalizedSpan {
  id: string
  traceId: string
  parentId?: string
  service: string
  operation: string
  status: SpanStatus
  startOffsetMs: number
  durationMs: number
  timestamp?: string
  retries?: number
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
  if (status === 'ok' || status === 'success' || status === 'completed') return 'ok'
  if (status === 'error' || status === 'failed' || status === 'failure') return 'error'
  if (status === 'retry' || status === 'pending') return 'retry'
  return 'unknown'
}

function extractErrorMessage(raw: Record<string, any>): string | undefined {
  const candidates = [raw.errorMessage, raw.errorDetail, raw.error, raw.message]
  for (const candidate of candidates) {
    if (candidate === null || candidate === undefined || candidate === '') continue
    if (typeof candidate === 'string') return candidate
    try {
      return JSON.stringify(candidate)
    } catch {
      return String(candidate)
    }
  }
  return undefined
}

function normalizeSpans(rawSpans: unknown[]): NormalizedSpan[] {
  const seenIds = new Map<string, number>()
  return rawSpans.map((entry, index) => {
    const raw = (entry && typeof entry === 'object' ? entry : {}) as Record<string, any>
    const baseId = String(raw.spanId || raw.id || `span-${index}`)
    const seen = seenIds.get(baseId) || 0
    seenIds.set(baseId, seen + 1)
    const id = seen === 0 ? baseId : `${baseId}-${seen}`
    const startOffsetMs = Math.max(0, toFiniteNumber(raw.startOffset ?? raw.startMs, 0))
    const durationMs = Math.max(0, toFiniteNumber(raw.duration ?? raw.durationMs, 0))
    const status = normalizeStatus(raw.status)
    const retriesValue = raw.retries
    const retries = typeof retriesValue === 'number' && Number.isFinite(retriesValue) && retriesValue > 0
      ? retriesValue
      : undefined
    return {
      id,
      traceId: String(raw.traceId || raw.traceID || 'unknown-trace'),
      parentId: raw.parentId ? String(raw.parentId) : undefined,
      service: String(raw.service || '—'),
      operation: String(raw.operation || raw.name || '—'),
      status,
      startOffsetMs,
      durationMs,
      timestamp: raw.timestamp ? String(raw.timestamp) : undefined,
      retries,
      errorMessage: status === 'error' ? extractErrorMessage(raw) : undefined,
      rawType: raw.type ? String(raw.type) : undefined,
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
    const sorted = groupSpansList
      .map((span, index) => ({ span, index }))
      .sort((a, b) => a.span.startOffsetMs - b.span.startOffsetMs || a.index - b.index)
      .map(({ span }) => span)
    const totalDurationMs = sorted.reduce((max, span) => Math.max(max, span.startOffsetMs + span.durationMs), 0)
    return { traceId, spans: sorted, totalDurationMs: Number.isFinite(totalDurationMs) ? totalDurationMs : 0 }
  })
}

function computeDepth(span: NormalizedSpan, byId: Map<string, NormalizedSpan>): number {
  let depth = 0
  let current: NormalizedSpan | undefined = span
  const visited = new Set<string>([span.id])
  while (current?.parentId && depth < 64) {
    const parent = byId.get(current.parentId)
    if (!parent || visited.has(parent.id)) break
    visited.add(parent.id)
    depth += 1
    current = parent
  }
  return depth
}

const statusMeta: Record<SpanStatus, { barClass: string; tone: 'success' | 'danger' | 'warning' | 'default'; badgeClass: string; labelKey: string; fallback: string }> = {
  ok: { barClass: 'bg-status-success', tone: 'success', badgeClass: 'text-status-success', labelKey: 'trace.success', fallback: 'Success' },
  error: { barClass: 'bg-status-error', tone: 'danger', badgeClass: 'text-status-error', labelKey: 'av.waterfallStatusError', fallback: 'Error' },
  retry: { barClass: 'bg-status-warning', tone: 'warning', badgeClass: 'text-status-warning', labelKey: 'av.waterfallStatusRetry', fallback: 'Retry' },
  unknown: { barClass: 'bg-surface-muted', tone: 'default', badgeClass: 'text-surface-muted', labelKey: 'trace.unknown', fallback: 'Unknown' },
}

export default function OtelWaterfallView() {
  const { t } = useTranslation()
  const [searchParams, setSearchParams] = useSearchParams()
  const urlTraceId = (searchParams.get('traceId') || '').trim()
  const [selectedTraceId, setSelectedTraceId] = useState(urlTraceId)
  const [selectedSpanId, setSelectedSpanId] = useState<string | null>(null)

  const { data: tracesRes, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ['avTraces', { page: 0, size: 200 }],
    queryFn: () => avApi.traces({ page: 0, size: 200 }),
  })

  const rawSpans = useMemo(() => {
    const raw: any = tracesRes as any
    if (Array.isArray(raw?.data)) return raw.data
    if (Array.isArray(raw?.data?.data)) return raw.data.data
    if (Array.isArray(raw)) return raw
    return []
  }, [tracesRes])

  const normalizedSpans = useMemo(() => normalizeSpans(rawSpans), [rawSpans])
  const traceGroups = useMemo(() => groupSpans(normalizedSpans), [normalizedSpans])

  useEffect(() => {
    if (traceGroups.length === 0) {
      setSelectedTraceId('')
      return
    }
    setSelectedTraceId((prev) => {
      if (prev && traceGroups.some((group) => group.traceId === prev)) return prev
      if (urlTraceId && traceGroups.some((group) => group.traceId === urlTraceId)) return urlTraceId
      return traceGroups[0].traceId
    })
  }, [traceGroups, urlTraceId])

  useEffect(() => {
    setSelectedSpanId(null)
  }, [selectedTraceId])

  const selectedGroup = traceGroups.find((group) => group.traceId === selectedTraceId) || traceGroups[0] || null
  const spans = selectedGroup?.spans || []
  const totalDuration = selectedGroup?.totalDurationMs || 0
  const scaleTotal = totalDuration > 0 ? totalDuration : 1
  const byId = useMemo(() => new Map(spans.map((span) => [span.id, span])), [spans])
  const selectedSpan = selectedSpanId ? spans.find((span) => span.id === selectedSpanId) || null : null
  const errorSpans = spans.filter((span) => span.status === 'error')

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
          <h2 className="text-lg font-semibold text-surface-ink">
            {t('av.waterfallTitle', { defaultValue: 'Trace Waterfall' })}
          </h2>
          <p className="text-sm text-surface-muted mt-1 break-words">
            {t('av.waterfallSourceNote', {
              defaultValue: 'Spans returned by the current environment trace API (/admin/api/v1/av/traces).',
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
              defaultValue: 'No spans were returned for the current environment. Run a transaction in this workspace and refresh.',
            })}
          />
        </Card>
      )}

      {!isLoading && !isError && selectedGroup && (
        <>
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
                        {group.traceId} · {group.spans.length} spans · {toMs(group.totalDurationMs)}
                      </option>
                    ))}
                  </NativeSelect>
                </div>
                <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
                  <span className="inline-flex items-center gap-1 min-w-0">
                    <span>{t('av.traceId', { defaultValue: 'Trace ID' })}:</span>
                    <code className="font-mono text-surface-ink break-all">{selectedGroup.traceId}</code>
                    <TraceCopyButton
                      value={selectedGroup.traceId}
                      label={`${t('av.traceId', { defaultValue: 'Trace ID' })} ${selectedGroup.traceId}`}
                      className="-my-2"
                    />
                  </span>
                  <Badge tone="info" size="sm">
                    {t('av.waterfallSpanCount', { count: spans.length, defaultValue: '{{count}} spans' })}
                  </Badge>
                  <Badge tone="default" size="sm">
                    {t('av.waterfallTotal', { duration: toMs(totalDuration), defaultValue: 'Total {{duration}}' })}
                  </Badge>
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
                <div
                  role="alert"
                  className="rounded-md border border-status-error-border bg-status-error-bg p-3 text-xs text-status-error space-y-1"
                >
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
                      <span className="font-mono">{span.service}</span> · {span.operation}
                      {span.errorMessage ? ` — ${span.errorMessage}` : ` — ${t('av.waterfallErrorGeneric', { defaultValue: 'Span reported error status' })}`}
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
              {spans.map((span) => {
                const depth = computeDepth(span, byId)
                const isSelected = selectedSpanId === span.id
                const meta = statusMeta[span.status]
                const statusLabel = t(meta.labelKey, { defaultValue: meta.fallback })
                const leftPct = Math.min(100, Math.max(0, (span.startOffsetMs / scaleTotal) * 100))
                const rawWidthPct = (span.durationMs / scaleTotal) * 100
                const widthPct = Math.max(0.5, Math.min(100 - leftPct, Number.isFinite(rawWidthPct) ? rawWidthPct : 0))
                const rowClass = `w-full text-left rounded-md px-2 py-2 transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 border ${
                  isSelected
                    ? 'bg-status-info-bg border-status-info-border'
                    : 'border-transparent hover:bg-surface-subtle'
                }`
                const bar = (
                  <div className="relative h-5 rounded bg-surface-subtle overflow-hidden min-w-0">
                    <div
                      className={`absolute top-1 h-3 rounded-sm ${meta.barClass}`}
                      style={{ left: `${leftPct}%`, width: `${widthPct}%` }}
                      title={toMs(span.durationMs)}
                    />
                  </div>
                )
                return (
                  <button
                    key={span.id}
                    id={`waterfall-span-${span.id}`}
                    type="button"
                    aria-pressed={isSelected}
                    onClick={() => setSelectedSpanId(isSelected ? null : span.id)}
                    aria-label={`${span.operation}, ${span.service}, ${statusLabel}, ${toMs(span.durationMs)}`}
                    className={rowClass}
                  >
                    <span className="md:hidden flex flex-col gap-1">
                      <span className="flex flex-wrap items-center gap-2">
                        <span className="text-sm font-medium text-surface-ink break-all" style={{ paddingLeft: `${Math.min(depth, 8) * 12}px` }}>
                          {span.operation}
                        </span>
                        <Badge tone={meta.tone} size="sm">{statusLabel}</Badge>
                        {span.retries !== undefined && (
                          <Badge tone="warning" size="sm">
                            {t('av.waterfallRetries', { count: span.retries, defaultValue: '{{count}} retries' })}
                          </Badge>
                        )}
                      </span>
                      <span className="text-xs text-surface-secondary break-all">
                        {span.service} · <span className="font-mono">{toMs(span.durationMs)}</span>
                      </span>
                      {bar}
                    </span>
                    <span className="hidden md:grid md:grid-cols-[minmax(0,2fr)_minmax(0,1.2fr)_5.5rem_minmax(0,2fr)_5rem] gap-2 items-center text-xs">
                      <span className="min-w-0 flex flex-wrap items-center gap-1.5" style={{ paddingLeft: `${Math.min(depth, 8) * 12}px` }}>
                        <span className="text-sm font-medium text-surface-ink break-all">{span.operation}</span>
                        {span.retries !== undefined && (
                          <Badge tone="warning" size="sm">
                            {t('av.waterfallRetries', { count: span.retries, defaultValue: '{{count}} retries' })}
                          </Badge>
                        )}
                      </span>
                      <span className="text-surface-secondary truncate" title={span.service}>{span.service}</span>
                      <span><Badge tone={meta.tone} size="sm">{statusLabel}</Badge></span>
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
                  <dd className="mt-0.5 font-medium text-surface-ink break-all">{selectedSpan.operation}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-xs text-surface-muted">{t('av.waterfallService', { defaultValue: 'Service' })}</dt>
                  <dd className="mt-0.5 font-medium text-surface-ink break-all">{selectedSpan.service}</dd>
                </div>
                <div>
                  <dt className="text-xs text-surface-muted">{t('av.waterfallStatus', { defaultValue: 'Status' })}</dt>
                  <dd className="mt-0.5">
                    <Badge tone={statusMeta[selectedSpan.status].tone}>
                      {t(statusMeta[selectedSpan.status].labelKey, { defaultValue: statusMeta[selectedSpan.status].fallback })}
                    </Badge>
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
                  <dt className="text-xs text-surface-muted">{t('av.waterfallParentId', { defaultValue: 'Parent span ID' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink break-all">{selectedSpan.parentId || '—'}</dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-xs text-surface-muted">{t('av.traceId', { defaultValue: 'Trace ID' })}</dt>
                  <dd className="mt-0.5 flex items-start gap-1 min-w-0">
                    <span className="font-mono text-surface-ink break-all">{selectedSpan.traceId}</span>
                    <TraceCopyButton value={selectedSpan.traceId} label={`Trace ID ${selectedSpan.traceId}`} className="-my-1.5 shrink-0" />
                  </dd>
                </div>
                <div className="min-w-0">
                  <dt className="text-xs text-surface-muted">{t('av.waterfallTimestamp', { defaultValue: 'Timestamp' })}</dt>
                  <dd className="mt-0.5 text-surface-ink break-words">{selectedSpan.timestamp || '—'}</dd>
                </div>
                {selectedSpan.rawType && (
                  <div>
                    <dt className="text-xs text-surface-muted">{t('av.waterfallType', { defaultValue: 'Type' })}</dt>
                    <dd className="mt-0.5 text-surface-ink">{selectedSpan.rawType}</dd>
                  </div>
                )}
              </dl>

              {selectedSpan.retries !== undefined && (
                <div className="mt-4 rounded-md border border-status-warning-border bg-status-warning-bg p-3 text-xs text-status-warning">
                  {t('av.waterfallRetryNote', {
                    count: selectedSpan.retries,
                    defaultValue: 'Span retried {{count}} time(s).',
                  })}
                </div>
              )}
              {selectedSpan.status === 'error' && (
                <div
                  role="alert"
                  className="mt-4 flex items-start gap-2 rounded-md border border-status-error-border bg-status-error-bg p-3 text-xs text-status-error"
                >
                  <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
                  <span className="break-words">
                    {selectedSpan.errorMessage
                      || t('av.waterfallErrorGeneric', { defaultValue: 'Span reported error status' })}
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
