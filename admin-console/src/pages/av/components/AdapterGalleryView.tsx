import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { AlertTriangle, CheckCircle, Plug, RefreshCw, Search, XCircle } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'
import PageState from '@/components/PageState'
import { avApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'

type AdapterStatus = 'connected' | 'degraded' | 'disconnected' | 'unknown'

interface Adapter {
  id: string
  name: string
  type: string
  status: AdapterStatus
  rawStatus: string
  version: string
  probeLatency?: string
  lastPingAt?: string
}

const statusMeta: Record<AdapterStatus, { icon: typeof CheckCircle; tone: BadgeTone; labelKey: string; fallback: string }> = {
  connected: { icon: CheckCircle, tone: 'success', labelKey: 'av.adapterStatusConnected', fallback: 'Connected' },
  degraded: { icon: AlertTriangle, tone: 'warning', labelKey: 'av.adapterStatusDegraded', fallback: 'Degraded' },
  disconnected: { icon: XCircle, tone: 'danger', labelKey: 'av.adapterStatusDisconnected', fallback: 'Disconnected' },
  unknown: { icon: AlertTriangle, tone: 'default', labelKey: 'trace.unknown', fallback: 'Unknown' },
}

function normalizeStatus(value: unknown): AdapterStatus {
  const status = typeof value === 'string' ? value.toLowerCase() : ''
  if (status === 'connected' || status === 'degraded' || status === 'disconnected') return status
  if (status === 'up' || status === 'healthy') return 'connected'
  if (status === 'down' || status === 'unhealthy') return 'disconnected'
  return 'unknown'
}

function looksLikeTimestamp(value: string): boolean {
  if (!/^\d{4}-\d{2}-\d{2}/.test(value)) return false
  return !Number.isNaN(Date.parse(value.replace(' ', 'T')))
}

function normalizeLatencyValue(value: unknown): string | undefined {
  if (value === null || value === undefined || value === '') return undefined
  if (typeof value === 'number') return Number.isFinite(value) ? `${Math.round(value * 10) / 10} ms` : undefined
  const text = String(value).trim()
  if (!text) return undefined
  if (text === '-' || text === '—') return '—'
  if (/^-?\d+(\.\d+)?\s*ms$/i.test(text)) return text.replace(/\s*ms$/i, ' ms')
  if (/^-?\d+(\.\d+)?$/.test(text)) return `${text} ms`
  return undefined
}

function normalizeAdapters(rawList: unknown[]): Adapter[] {
  return rawList.map((entry, index) => {
    const raw = (entry && typeof entry === 'object' ? entry : {}) as Record<string, any>
    const rawVersion = typeof raw.version === 'string' ? raw.version.trim() : ''
    const version = rawVersion && rawVersion !== '-' ? rawVersion : '—'
    let probeLatency: string | undefined
    let lastPingAt: string | undefined

    const explicitLatency = normalizeLatencyValue(raw.probeLatencyMs)
    if (explicitLatency !== undefined) probeLatency = explicitLatency
    if (typeof raw.lastPingAt === 'string' && raw.lastPingAt.trim()) lastPingAt = raw.lastPingAt.trim()

    if (raw.lastPing !== null && raw.lastPing !== undefined && raw.lastPing !== '') {
      const lastPingText = String(raw.lastPing).trim()
      if (looksLikeTimestamp(lastPingText)) {
        if (!lastPingAt) lastPingAt = lastPingText
      } else if (probeLatency === undefined) {
        probeLatency = normalizeLatencyValue(raw.lastPing) ?? lastPingText
      }
    }
    if (probeLatency === undefined && lastPingAt === undefined) probeLatency = '—'

    const rawStatus = raw.status === null || raw.status === undefined ? '' : String(raw.status)
    return {
      id: String(raw.id ?? `adapter-${index}`),
      name: String(raw.name || raw.id || `adapter-${index}`),
      type: raw.type ? String(raw.type) : '—',
      status: normalizeStatus(raw.status),
      rawStatus,
      version,
      probeLatency,
      lastPingAt,
    }
  })
}

function AdapterSkeleton() {
  const { t } = useTranslation()
  return (
    <div role="status" aria-busy="true" className="space-y-4">
      <span className="sr-only">{t('av.adaptersLoading', { defaultValue: 'Loading adapters…' })}</span>
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
        {Array.from({ length: 3 }).map((_, index) => (
          <div key={index} className="h-20 rounded-md border border-surface-border bg-surface-card animate-pulse" />
        ))}
      </div>
      <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
        {Array.from({ length: 6 }).map((_, index) => (
          <div key={index} className="rounded-md border border-surface-border bg-surface-card p-4 space-y-3 animate-pulse">
            <div className="h-4 w-32 rounded bg-surface-subtle" />
            <div className="h-3 w-24 rounded bg-surface-subtle" />
            <div className="h-3 w-full rounded bg-surface-subtle" />
            <div className="h-3 w-2/3 rounded bg-surface-subtle" />
          </div>
        ))}
      </div>
    </div>
  )
}

export default function AdapterGalleryView() {
  const { t } = useTranslation()
  const [search, setSearch] = useState('')

  const { data: adaptersRes, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ['avAdapters'],
    queryFn: () => avApi.adapters(),
  })

  const rawList = useMemo(() => {
    const raw: any = adaptersRes
    if (Array.isArray(raw)) return raw
    if (Array.isArray(raw?.data)) return raw.data
    if (Array.isArray(raw?.data?.data)) return raw.data.data
    return []
  }, [adaptersRes])

  const adapters = useMemo(() => normalizeAdapters(rawList), [rawList])
  const query = search.trim().toLowerCase()
  const filtered = useMemo(() => {
    if (!query) return adapters
    return adapters.filter((adapter) =>
      [adapter.id, adapter.name, adapter.type, adapter.status, adapter.rawStatus, adapter.version]
        .join(' ')
        .toLowerCase()
        .includes(query),
    )
  }, [adapters, query])

  const ready = !isLoading && !isError
  const statusOptions: AdapterStatus[] = ['connected', 'degraded', 'disconnected', 'unknown']

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="min-w-0">
          <h2 className="text-lg font-semibold text-surface-ink">
            {t('av.adaptersTitle', { defaultValue: 'Adapter Gallery' })}
          </h2>
          <p className="text-sm text-surface-muted mt-1 break-words">
            {t('av.adaptersSourceNote', {
              defaultValue: 'Adapter status and probe latency come from the current environment health probe. Version is shown only when reported by the backend.',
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

      {isLoading && <AdapterSkeleton />}

      {!isLoading && isError && (
        <Card>
          <PageState
            state="error"
            title={t('av.adaptersLoadError', { defaultValue: 'Failed to load adapters' })}
            description={apiErrorMessage(error, t, 'av.adaptersLoadError')}
            onRetry={() => void refetch()}
          />
        </Card>
      )}

      {ready && (
        <>
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            {statusOptions.slice(0, 3).map((status) => {
              const meta = statusMeta[status]
              const Icon = meta.icon
              const count = adapters.filter((adapter) => adapter.status === status).length
              return (
                <Card key={status} bodyClassName="p-4">
                  <div className="flex items-center justify-between gap-2">
                    <div>
                      <div className="text-2xl font-bold tabular-nums text-surface-ink">{count}</div>
                      <div className="text-sm text-surface-secondary mt-0.5 flex items-center gap-1.5">
                        <Icon className={`w-3.5 h-3.5 ${
                          status === 'connected' ? 'text-status-success' : status === 'degraded' ? 'text-status-warning' : 'text-status-error'
                        }`} aria-hidden="true" />
                        {t(meta.labelKey, { defaultValue: meta.fallback })}
                      </div>
                    </div>
                  </div>
                </Card>
              )
            })}
          </div>

          {adapters.length > 0 && (
            <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
              <div className="relative w-full sm:max-w-xs">
                <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-surface-muted" aria-hidden="true" />
                <input
                  type="search"
                  value={search}
                  onChange={(e) => setSearch(e.target.value)}
                  placeholder={t('av.adaptersSearch', { defaultValue: 'Search adapters…' })}
                  aria-label={t('av.adaptersSearch', { defaultValue: 'Search adapters…' })}
                  className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card pl-9 pr-3 py-2 text-sm text-surface-ink placeholder:text-surface-muted focus:outline-none focus:ring-2 focus:ring-status-info/30"
                />
              </div>
              <span className="text-xs text-surface-muted">
                {t('av.adaptersShownCount', {
                  shown: filtered.length,
                  total: adapters.length,
                  defaultValue: 'Showing {{shown}} of {{total}} adapters',
                })}
              </span>
            </div>
          )}

          {adapters.length === 0 && (
            <Card>
              <EmptyState
                variant="empty"
                icon={Plug}
                title={t('av.adaptersEmptyTitle', { defaultValue: 'No adapters found' })}
                description={t('av.adaptersEmptyDesc', {
                  defaultValue: 'No adapter health entries were returned for the current environment.',
                })}
              />
            </Card>
          )}

          {adapters.length > 0 && filtered.length === 0 && (
            <Card>
              <EmptyState
                variant="empty"
                compact
                title={t('av.adaptersSearchEmpty', { defaultValue: 'No adapters match your search' })}
                description={t('av.adaptersSearchEmptyHint', {
                  defaultValue: 'Try a different name, type or status, or clear the search.',
                })}
              />
              <div className="flex justify-center pb-2">
                <button
                  type="button"
                  onClick={() => setSearch('')}
                  className="inline-flex items-center min-h-[40px] px-3 py-2 rounded-md border border-surface-border text-xs font-medium text-surface-ink hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                >
                  {t('av.adaptersClearSearch', { defaultValue: 'Clear search' })}
                </button>
              </div>
            </Card>
          )}

          {filtered.length > 0 && (
            <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-3 sm:gap-4">
              {filtered.map((adapter) => {
                const meta = statusMeta[adapter.status]
                const Icon = meta.icon
                return (
                  <Card key={adapter.id} bodyClassName="p-4">
                    <div className="flex items-start justify-between gap-2">
                      <div className="flex items-center gap-2 min-w-0">
                        <Plug className="w-5 h-5 text-surface-muted shrink-0" aria-hidden="true" />
                        <span className="font-medium text-surface-ink break-all">{adapter.name}</span>
                      </div>
                      <Badge tone={meta.tone} className="shrink-0">
                        <Icon className="w-3.5 h-3.5" aria-hidden="true" />
                        {adapter.status === 'unknown' && adapter.rawStatus
                          ? adapter.rawStatus
                          : t(meta.labelKey, { defaultValue: meta.fallback })}
                      </Badge>
                    </div>
                    <dl className="mt-3 space-y-1.5 text-sm">
                      <div className="flex justify-between gap-2">
                        <dt className="text-surface-muted">{t('av.adapterType', { defaultValue: 'Type' })}</dt>
                        <dd className="text-surface-ink text-right break-all">{adapter.type}</dd>
                      </div>
                      <div className="flex justify-between gap-2">
                        <dt className="text-surface-muted">{t('av.adapterVersion', { defaultValue: 'Version' })}</dt>
                        <dd className="font-mono text-surface-ink text-right break-all">{adapter.version}</dd>
                      </div>
                      {adapter.probeLatency !== undefined && (
                        <div className="flex justify-between gap-2">
                          <dt className="text-surface-muted">{t('av.adapterProbeLatency', { defaultValue: 'Probe latency' })}</dt>
                          <dd className="font-mono text-surface-ink text-right break-all">{adapter.probeLatency}</dd>
                        </div>
                      )}
                      {adapter.lastPingAt !== undefined && (
                        <div className="flex justify-between gap-2">
                          <dt className="text-surface-muted">{t('av.adapterLastPing', { defaultValue: 'Last ping' })}</dt>
                          <dd className="text-surface-ink text-right break-all">{adapter.lastPingAt}</dd>
                        </div>
                      )}
                      <div className="flex justify-between gap-2">
                        <dt className="text-surface-muted">{t('av.adapterId', { defaultValue: 'ID' })}</dt>
                        <dd className="font-mono text-xs text-surface-secondary text-right break-all">{adapter.id}</dd>
                      </div>
                    </dl>
                  </Card>
                )
              })}
            </div>
          )}
        </>
      )}
    </div>
  )
}
