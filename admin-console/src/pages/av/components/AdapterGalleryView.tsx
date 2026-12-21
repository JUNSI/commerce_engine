import NativeSelect from '@/components/ui/NativeSelect'
import Switch from '@/components/ui/Switch'
import Tag from '@/components/ui/Tag'
import StatusInline from '@/components/ui/StatusInline'
import { useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { AlertTriangle, ArrowUpRight, CheckCircle, Plug, Search, XCircle } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import type { BadgeTone } from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'
import PageState from '@/components/PageState'
import { avApi, integrationApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

type AdapterStatus = 'connected' | 'degraded' | 'disconnected' | 'unknown'

interface Adapter {
  id: string
  name: string
  type: string
  status: AdapterStatus
  rawStatus: string
  probeLatency?: string
  lastPingAt?: string
  healthSource?: string
  healthReason?: string
  healthDetail?: string
}

interface ConnectorRow {
  id: string
  name: string
  type: string
  status: string
  source: string
  simulated: boolean
  version: string
  environment: string
  healthSource: string
  lastCheckedAt?: string
  healthDetail?: string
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

function connectorTone(status: string): BadgeTone {
  const s = status.toLowerCase()
  if (['healthy', 'up', 'connected'].includes(s)) return 'success'
  if (['degraded', 'warning'].includes(s)) return 'warning'
  if (['down', 'unhealthy', 'error', 'disconnected'].includes(s)) return 'danger'
  return 'default'
}

function connectorStatusLabel(t: any, status: string): string {
  const s = status.toLowerCase()
  if (['healthy', 'up', 'connected'].includes(s)) return t('av.graphStatusHealthy', { defaultValue: 'Healthy' })
  if (['degraded', 'warning'].includes(s)) return t('av.graphStatusDegraded', { defaultValue: 'Degraded' })
  if (['down', 'unhealthy', 'error', 'disconnected'].includes(s)) return t('av.graphStatusDown', { defaultValue: 'Down' })
  if (s === 'disabled') return t('av.connectorStatusDisabled', { defaultValue: 'Disabled' })
  return t('trace.unknown', { defaultValue: 'Unknown' })
}

function normalizeLatency(value: unknown): string | undefined {
  if (value === null || value === undefined || value === '') return undefined
  if (typeof value === 'number') return Number.isFinite(value) ? `${Math.round(value * 10) / 10} ms` : undefined
  const text = String(value).trim()
  if (!text || text === '-') return undefined
  if (/^-?\d+(\.\d+)?$/.test(text)) return `${text} ms`
  return text
}

function normalizeAdapters(rawList: unknown[]): Adapter[] {
  return rawList.map((entry, index) => {
    const raw = (entry && typeof entry === 'object' ? entry : {}) as Record<string, any>
    const rawStatus = raw.status === null || raw.status === undefined ? '' : String(raw.status)
    const latency = normalizeLatency(raw.probeLatencyMs)
      ?? normalizeLatency(raw.lastPing && !/^\d{4}-\d{2}-\d{2}/.test(String(raw.lastPing)) ? raw.lastPing : undefined)
    const lastPingAt = raw.lastPingAt
      ? String(raw.lastPingAt)
      : raw.lastPing && /^\d{4}-\d{2}-\d{2}/.test(String(raw.lastPing)) ? String(raw.lastPing) : undefined
    return {
      id: String(raw.id ?? `adapter-${index}`),
      name: String(raw.name || raw.id || `adapter-${index}`),
      type: raw.type ? String(raw.type) : '—',
      status: normalizeStatus(raw.status),
      rawStatus,
      probeLatency: latency,
      lastPingAt,
      healthSource: raw.healthSource ? String(raw.healthSource) : undefined,
      healthReason: raw.healthReason ? String(raw.healthReason) : undefined,
      healthDetail: raw.healthDetail ? String(raw.healthDetail) : undefined,
    }
  })
}

function normalizeConnectors(raw: unknown): ConnectorRow[] {
  const list = Array.isArray(raw) ? raw : Array.isArray((raw as any)?.data) ? (raw as any).data : []
  return list.map((entry: any, index: number) => ({
    id: String(entry.id ?? entry.connectorId ?? `connector-${index}`),
    name: String(entry.name || entry.connectorId || `connector-${index}`),
    type: String(entry.type || '—'),
    status: String(entry.status || 'unknown'),
    source: String(entry.source || '—'),
    simulated: Boolean(entry.simulated),
    version: entry.version ? String(entry.version) : '—',
    environment: entry.environment ? String(entry.environment) : '—',
    healthSource: entry.healthSource ? String(entry.healthSource) : '—',
    lastCheckedAt: entry.lastCheckedAt ? String(entry.lastCheckedAt) : undefined,
    healthDetail: entry.healthDetail ? String(entry.healthDetail) : undefined,
  }))
}

function AdapterSkeleton() {
  const { t } = useTranslation()
  return (
    <div role="status" aria-busy="true" className="space-y-4">
      <span className="sr-only">{t('av.adaptersLoading', { defaultValue: 'Loading adapters…' })}</span>
      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
        {Array.from({ length: 4 }).map((_, index) => (
          <div key={index} className="h-20 rounded-md border border-surface-border bg-surface-card animate-pulse" />
        ))}
      </div>
      <div className="rounded-md border border-surface-border bg-surface-card p-4 space-y-2">
        {Array.from({ length: 6 }).map((_, index) => (
          <div key={index} className="h-8 w-full rounded bg-surface-subtle animate-pulse" />
        ))}
      </div>
    </div>
  )
}

export default function AdapterGalleryView() {
  const { t } = useTranslation()
  const canViewIntegration = usePermission('ic:adapter:view')
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [autoRefresh, setAutoRefresh] = useState(true)

  const { data: adaptersRes, isLoading, isError, error, refetch, dataUpdatedAt } = useQuery({
    queryKey: ['avAdapters'],
    queryFn: () => avApi.adapters(),
    refetchInterval: autoRefresh ? 30_000 : false,
  })
  const connectorQuery = useQuery({
    queryKey: ['avIntegrationConnectors'],
    queryFn: () => integrationApi.landscape(),
    enabled: canViewIntegration,
    refetchInterval: autoRefresh ? 30_000 : false,
  })

  const rawList = useMemo(() => {
    const raw: any = adaptersRes
    if (Array.isArray(raw)) return raw
    if (Array.isArray(raw?.data)) return raw.data
    return []
  }, [adaptersRes])
  const adapters = useMemo(() => normalizeAdapters(rawList), [rawList])
  const connectors = useMemo(() => normalizeConnectors(connectorQuery.data), [connectorQuery.data])

  const queryText = search.trim().toLowerCase()
  const filtered = useMemo(() => {
    const order = { disconnected: 0, degraded: 1, unknown: 2, connected: 3 } as Record<AdapterStatus, number>
    return adapters
      .filter((adapter) => !statusFilter || adapter.status === statusFilter)
      .filter((adapter) => {
        if (!queryText) return true
        return [adapter.id, adapter.name, adapter.type, adapter.status, adapter.rawStatus, adapter.healthReason, adapter.healthDetail]
          .filter(Boolean).join(' ').toLowerCase().includes(queryText)
      })
      .sort((a, b) => order[a.status] - order[b.status] || a.name.localeCompare(b.name))
  }, [adapters, queryText, statusFilter])

  const ready = !isLoading && !isError
  const statusOptions: AdapterStatus[] = ['connected', 'degraded', 'disconnected', 'unknown']
  const lastUpdated = dataUpdatedAt ? formatDateTime(new Date(dataUpdatedAt).toISOString()) : null

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="min-w-0">
          <h2 className="text-lg font-semibold text-surface-ink">
            {t('av.adaptersTitle', { defaultValue: 'Adapter Observability' })}
          </h2>
          <p className="text-sm text-surface-muted mt-1 break-words">
            {t('av.adaptersSourceNote', {
              defaultValue: 'Integration Runtime connector state is the primary source for live connector health; the lower section shows legacy adapter-service health probes with probe latency, reason, and last-checked time.',
            })}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-3 shrink-0">
          {lastUpdated && (
            <span className="text-xs text-surface-muted">
              {t('av.adaptersLastUpdated', { time: lastUpdated, defaultValue: 'Updated {{time}}' })}
            </span>
          )}
          <Switch
            id="av-adapter-auto-refresh"
            checked={autoRefresh}
            onChange={setAutoRefresh}
            label={t('av.adaptersAutoRefresh', { defaultValue: 'Auto refresh 30s' })}
          />
        </div>
      </div>

      {canViewIntegration && (
        <Card
          title={t('av.connectorsTitle', { defaultValue: 'Integration Runtime Connectors' })}
          extra={(
            <Link
              to="/ic/landscape"
              className="inline-flex items-center gap-1 min-h-[36px] rounded-md border border-surface-border bg-surface-card px-2.5 py-1 text-xs font-medium text-status-info hover:bg-surface-subtle"
            >
              {t('av.connectorsOpen', { defaultValue: 'Open Integration Landscape' })}
              <ArrowUpRight className="w-3.5 h-3.5" aria-hidden="true" />
            </Link>
          )}
          bodyClassName="p-0"
        >
          {connectorQuery.isLoading && (
            <div role="status" className="p-4 space-y-2">
              <div className="h-8 w-full rounded bg-surface-subtle animate-pulse" />
              <div className="h-8 w-full rounded bg-surface-subtle animate-pulse" />
            </div>
          )}
          {!connectorQuery.isLoading && connectorQuery.isError && (
            <div className="p-4">
              <PageState
                state="error"
                title={t('av.connectorsLoadError', { defaultValue: 'Failed to load integration connectors' })}
                description={apiErrorMessage(connectorQuery.error, t, 'av.connectorsLoadError')}
                onRetry={() => void connectorQuery.refetch()}
                compact
              />
            </div>
          )}
          {!connectorQuery.isLoading && !connectorQuery.isError && connectors.length === 0 && (
            <EmptyState
              variant="empty"
              compact
              title={t('av.connectorsEmpty', { defaultValue: 'No integration connectors' })}
              description={t('av.connectorsEmptyHint', { defaultValue: 'No connector metadata was returned by Integration Runtime.' })}
            />
          )}
          {!connectorQuery.isLoading && !connectorQuery.isError && connectors.length > 0 && (
            <div className="overflow-x-auto max-w-full">
              <table className="w-full min-w-[860px] text-sm">
                <caption className="sr-only">{t('av.connectorsTitle', { defaultValue: 'Integration Runtime Connectors' })}</caption>
                <thead className="bg-surface-subtle text-surface-secondary text-xs">
                  <tr>
                    <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.connectorsName', { defaultValue: 'Name' })}</th>
                    <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.connectorsType', { defaultValue: 'Type' })}</th>
                    <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.connectorsStatus', { defaultValue: 'Status' })}</th>
                    <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.connectorsSource', { defaultValue: 'Source' })}</th>
                    <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.connectorsVersion', { defaultValue: 'Version' })}</th>
                    <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.connectorsHealth', { defaultValue: 'Health detail' })}</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-surface-border">
                  {connectors.map((connector) => (
                    <tr key={connector.id} className="align-top">
                      <td className="px-3 py-2.5 min-w-[180px]">
                        <div className="font-medium text-surface-ink break-words">{connector.name}</div>
                        <div className="mt-0.5 text-xs text-surface-muted">
                          <span className="font-mono">{connector.id}</span>
                          {' · '}
                          <span className="whitespace-nowrap">{connector.environment}</span>
                        </div>
                      </td>
                      <td className="px-3 py-2.5 text-xs text-surface-secondary whitespace-nowrap">{connector.type}</td>
                      <td className="px-3 py-2.5 whitespace-nowrap">
                        <StatusInline tone={connectorTone(connector.status)} label={connectorStatusLabel(t, connector.status)} />
                      </td>
                      <td className="px-3 py-2.5 text-xs">
                        <div className="max-w-[220px] truncate font-mono text-surface-secondary" title={connector.source}>{connector.source}</div>
                        {connector.simulated && (
                          <Tag tone="gold" className="mt-1">{t('integration.simulated', { defaultValue: 'Simulated' })}</Tag>
                        )}
                      </td>
                      <td className="px-3 py-2.5 font-mono text-xs text-surface-secondary whitespace-nowrap">{connector.version}</td>
                      <td className="px-3 py-2.5 text-xs text-surface-secondary max-w-[320px]">
                        <div className="break-words">{connector.healthDetail || '—'}</div>
                        <div className="mt-0.5 text-surface-muted">
                          <span className="font-mono">{connector.healthSource}</span>
                          {connector.lastCheckedAt ? ` · ${formatDateTime(connector.lastCheckedAt)}` : ''}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      )}

      <div>
        <h3 className="text-sm font-semibold text-surface-ink">
          {t('av.adaptersProbeTitle', { defaultValue: 'Adapter Service Health Probes' })}
        </h3>
        <p className="text-xs text-surface-muted mt-0.5">
          {t('av.adaptersProbeNote', { defaultValue: 'Health probes for adapter endpoints; version is shown only when reported, and probe reason/last-checked time are surfaced.' })}
        </p>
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
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
            {statusOptions.map((status) => {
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
                          status === 'connected' ? 'text-status-success' : status === 'degraded' ? 'text-status-warning' : status === 'disconnected' ? 'text-status-error' : 'text-surface-muted'
                        }`} aria-hidden="true" />
                        {t(meta.labelKey, { defaultValue: meta.fallback })}
                      </div>
                    </div>
                  </div>
                </Card>
              )
            })}
          </div>

          <Card bodyClassName="p-0">
            <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between p-4 border-b border-surface-border">
              <div className="flex flex-col sm:flex-row gap-2 sm:items-center w-full sm:w-auto">
                <div className="relative w-full sm:w-64">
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
                <NativeSelect
                  aria-label={t('av.adapterFilterStatus', { defaultValue: 'Filter by status' })}
                  value={statusFilter}
                  onChange={(e) => setStatusFilter(e.target.value)}
                  className="min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink"
                >
                  <option value="">{t('av.graphAllStatuses', { defaultValue: 'All statuses' })}</option>
                  {statusOptions.map((status) => (
                    <option key={status} value={status}>
                      {t(statusMeta[status].labelKey, { defaultValue: statusMeta[status].fallback })}
                    </option>
                  ))}
                </NativeSelect>
              </div>
              <span className="text-xs text-surface-muted">
                {t('av.adaptersShownCount', {
                  shown: filtered.length,
                  total: adapters.length,
                  defaultValue: 'Showing {{shown}} of {{total}} adapters',
                })}
              </span>
            </div>

            {adapters.length === 0 && (
              <EmptyState
                variant="empty"
                icon={Plug}
                title={t('av.adaptersEmptyTitle', { defaultValue: 'No adapters found' })}
                description={t('av.adaptersEmptyDesc', {
                  defaultValue: 'No adapter health entries were returned for the current environment.',
                })}
              />
            )}

            {adapters.length > 0 && filtered.length === 0 && (
              <div className="py-2">
                <EmptyState
                  variant="empty"
                  compact
                  title={t('av.adaptersSearchEmpty', { defaultValue: 'No adapters match your filters' })}
                  description={t('av.adaptersSearchEmptyHint', {
                    defaultValue: 'Try a different name, type or status, or clear the filters.',
                  })}
                />
                <div className="flex justify-center pb-3">
                  <button
                    type="button"
                    onClick={() => { setSearch(''); setStatusFilter('') }}
                    className="inline-flex items-center min-h-[40px] px-3 py-2 rounded-md border border-surface-border text-xs font-medium text-surface-ink hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                  >
                    {t('av.adaptersClearSearch', { defaultValue: 'Clear filters' })}
                  </button>
                </div>
              </div>
            )}

            {filtered.length > 0 && (
              <div className="overflow-x-auto max-w-full">
                <table className="w-full min-w-[920px] text-sm">
                  <caption className="sr-only">{t('av.adaptersProbeTitle', { defaultValue: 'Adapter Service Health Probes' })}</caption>
                  <thead className="bg-surface-subtle text-surface-secondary text-xs">
                    <tr>
                      <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.connectorsName', { defaultValue: 'Name' })}</th>
                      <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.connectorsStatus', { defaultValue: 'Status' })}</th>
                      <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.adapterType', { defaultValue: 'Type' })}</th>
                      <th scope="col" className="px-3 py-2 text-right font-medium whitespace-nowrap">{t('av.adapterProbeLatency', { defaultValue: 'Probe latency' })}</th>
                      <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.adapterLastPing', { defaultValue: 'Last checked' })}</th>
                      <th scope="col" className="px-3 py-2 text-left font-medium whitespace-nowrap">{t('av.adapterProbeResult', { defaultValue: 'Probe result' })}</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-surface-border">
                    {filtered.map((adapter) => {
                      const meta = statusMeta[adapter.status]
                      return (
                        <tr key={adapter.id} className="align-top hover:bg-surface-subtle/50">
                          <td className="px-3 py-2.5 min-w-[200px]">
                            <div className="font-medium text-surface-ink break-words">{adapter.name}</div>
                            <div className="mt-0.5 font-mono text-xs text-surface-muted">{adapter.id}</div>
                          </td>
                          <td className="px-3 py-2.5 whitespace-nowrap">
                            <StatusInline
                              tone={meta.tone}
                              label={adapter.status === 'unknown' && adapter.rawStatus
                                ? adapter.rawStatus
                                : t(meta.labelKey, { defaultValue: meta.fallback })}
                            />
                          </td>
                          <td className="px-3 py-2.5 text-xs text-surface-secondary whitespace-nowrap">{adapter.type}</td>
                          <td className="px-3 py-2.5 text-right font-mono text-xs text-surface-secondary whitespace-nowrap">{adapter.probeLatency || '—'}</td>
                          <td className="px-3 py-2.5 text-xs text-surface-secondary whitespace-nowrap">{adapter.lastPingAt ? formatDateTime(adapter.lastPingAt) : '—'}</td>
                          <td className="px-3 py-2.5 text-xs max-w-[340px]">
                            <div className="flex flex-wrap items-center gap-x-2 gap-y-0.5">
                              {adapter.healthSource && <span className="font-mono text-surface-muted">{adapter.healthSource}</span>}
                              {adapter.healthReason && (
                                <span className={`font-mono font-medium ${adapter.status === 'disconnected' ? 'text-status-error' : 'text-surface-secondary'}`}>
                                  {adapter.healthReason}
                                </span>
                              )}
                            </div>
                            {adapter.healthDetail && <div className="mt-0.5 text-surface-secondary break-words">{adapter.healthDetail}</div>}
                            {!adapter.healthSource && !adapter.healthReason && !adapter.healthDetail && <span className="text-surface-muted">—</span>}
                          </td>
                        </tr>
                      )
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </Card>
        </>
      )}
    </div>
  )
}
