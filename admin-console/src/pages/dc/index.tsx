import NativeSelect from '@/components/ui/NativeSelect'
import { useMemo, useState } from 'react'
import { Link, Navigate, useLocation, useParams } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { Activity, ChevronDown, ChevronUp, Clock, Database, Layers, Search, Server, Truck } from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'
import type { RuntimeMetricsTarget } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import { formatInteger, formatPercent, isNum } from '@/components/business/monitoring/monitoringFormat'
import ServiceMonitorDetail from './ServiceMonitorDetail'
import {
  categorizeService,
  formatServiceName,
  getStatusType,
  healthLabelKey,
  healthTone,
  humanizeDetail,
  normalizeResponse,
  useInfrastructureHealth,
  useRuntimeMetrics,
} from './dcUtils'

function HealthCard({
  name,
  entry,
  target,
  monitorHref,
}: {
  name: string
  entry: import('./dcUtils').HealthEntry
  target?: RuntimeMetricsTarget
  monitorHref: string
}) {
  const { t } = useTranslation()
  const [expanded, setExpanded] = useState(false)
  const type = getStatusType(entry.status, entry.detail)
  const iconColor = type === 'up' ? 'text-status-success bg-status-success-bg' : type === 'down' ? 'text-status-error bg-status-error-bg' : 'text-status-warning bg-status-warning-bg'
  const detail = humanizeDetail(entry.detail)
  const hasDetail = detail !== '—' || entry.checkedAt || entry.source || entry.reasonCode
  const metricsAvailable = target?.available === true
  const res = target?.resources
  const traf = target?.traffic
  const msg = target?.messaging
  const logs = target?.logs
  const serverErrors = traf?.serverErrorCount
  const dlq = msg?.dlqUnresolved
  const logErrors = logs?.errorCount
  const pendingBacklog = (isNum(msg?.inboxPending) ? msg.inboxPending : 0) + (isNum(msg?.outboxPending) ? msg.outboxPending : 0)

  return (
    <div className="flex h-full flex-col rounded-md border border-surface-border bg-surface-card p-4">
      <div className="flex items-start justify-between gap-2">
        <div className="flex items-center gap-2 min-w-0">
          <div className={`p-2 rounded-md shrink-0 ${iconColor}`}>
            <Server className="w-4 h-4" aria-hidden="true" />
          </div>
          <div className="min-w-0">
            <div className="text-sm font-semibold text-surface-ink truncate" title={name}>{formatServiceName(name)}</div>
            <div className="text-xs text-surface-muted font-mono truncate" title={name}>{name}</div>
          </div>
        </div>
        <StatusBadge tone={healthTone(type)} label={t(healthLabelKey(type))} size="sm" />
      </div>
      <div className="mt-3 flex flex-wrap items-center gap-3 text-xs text-surface-muted">
        {entry.responseTimeMs !== undefined && (
          <span className="inline-flex items-center gap-1"><Clock className="w-3.5 h-3.5" aria-hidden="true" />{entry.responseTimeMs}ms</span>
        )}
        {entry.checkedAt && <span>{formatDateTime(entry.checkedAt)}</span>}
        {entry.source && <span>{entry.source}</span>}
      </div>
      {metricsAvailable && (
        <div className="mt-2 flex flex-wrap items-center gap-1.5">
          {isNum(res?.cpuUsage) && (
            <Badge tone="default" size="sm">
              {t('monitoring.cpuUsage', { defaultValue: 'CPU usage' })} {formatPercent(res.cpuUsage)}
            </Badge>
          )}
          {isNum(res?.heapUsageRatio) && (
            <Badge tone="default" size="sm">
              {t('monitoring.heapUsage', { defaultValue: 'Heap usage' })} {formatPercent(res.heapUsageRatio)}
            </Badge>
          )}
          {isNum(traf?.totalRequests) && (
            <Badge tone="default" size="sm">
              {t('monitoring.totalRequests', { defaultValue: 'Total requests' })} {formatInteger(traf.totalRequests)}
            </Badge>
          )}
          {isNum(serverErrors) && (
            <Badge tone={serverErrors > 0 ? 'danger' : 'default'} size="sm">
              {t('monitoring.serverErrors', { defaultValue: '5xx responses' })} {formatInteger(serverErrors)}
            </Badge>
          )}
          {pendingBacklog > 0 && (
            <Badge tone="warning" size="sm">
              {t('monitoring.domainPendingEvents', { defaultValue: 'Pending events' })} {formatInteger(pendingBacklog)}
            </Badge>
          )}
          {isNum(dlq) && dlq > 0 && (
            <Badge tone="danger" size="sm">
              {t('monitoring.dlqUnresolved', { defaultValue: 'Unresolved DLQ' })} {formatInteger(dlq)}
            </Badge>
          )}
          {isNum(logErrors) && logErrors > 0 && (
            <Badge tone="warning" size="sm">
              {t('monitoring.logErrors', { defaultValue: 'Error logs' })} {formatInteger(logErrors)}
            </Badge>
          )}
        </div>
      )}
      {hasDetail && (
        <div className="mt-2">
          <button
            type="button"
            onClick={() => setExpanded((prev) => !prev)}
            aria-expanded={expanded}
            aria-controls={`health-detail-${name}`}
            className="inline-flex min-h-[32px] items-center gap-1 text-xs text-status-info"
          >
            {expanded ? <ChevronUp className="w-3.5 h-3.5" aria-hidden="true" /> : <ChevronDown className="w-3.5 h-3.5" aria-hidden="true" />}
            {t(expanded ? 'common.collapse' : 'common.expand', { defaultValue: expanded ? 'Collapse' : 'Expand' })}
          </button>
          {expanded && (
            <div id={`health-detail-${name}`} className="mt-1 rounded-md bg-surface-subtle p-2 text-xs text-surface-secondary break-words space-y-1">
              <div>{detail}</div>
              {entry.reasonCode && <div className="font-mono">{entry.reasonCode}</div>}
              {entry.healthSource && <div>{t('dc.healthSource', { defaultValue: 'Health source' })}: {entry.healthSource}</div>}
            </div>
          )}
        </div>
      )}
      <div className="mt-auto pt-3">
        <Link
          to={monitorHref}
          className="inline-flex min-h-[36px] items-center gap-1.5 rounded-md border border-surface-border bg-surface-card px-3 py-1.5 text-xs font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
        >
          <Activity className="w-3.5 h-3.5" aria-hidden="true" />
          {t('monitoring.viewMonitor', { defaultValue: 'View monitor' })}
        </Link>
      </div>
    </div>
  )
}

function HealthPanel({ mode }: { mode: 'infra' | 'services' }) {
  const { t } = useTranslation()
  const { data, isLoading, isError, error, refetch, dataUpdatedAt } = useInfrastructureHealth()
  const metricsQuery = useRuntimeMetrics()
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('all')
  const [categoryFilter, setCategoryFilter] = useState<string>('all')

  const normalized = useMemo(() => normalizeResponse(data), [data])
  const allEntries = useMemo(() => Object.entries(normalized.entries), [normalized])
  const targetByService = useMemo(() => {
    const map = new Map<string, RuntimeMetricsTarget>()
    for (const target of metricsQuery.data?.targets || []) map.set(target.service, target)
    return map
  }, [metricsQuery.data])
  const entries = useMemo(() => allEntries.filter(([name, entry]) => {
    const cat = categorizeService(name, entry)
    return mode === 'infra' ? cat === 'infra' : cat !== 'infra'
  }), [allEntries, mode])

  const visible = useMemo(() => entries.filter(([name, entry]) => {
    const query = search.trim().toLowerCase()
    if (query && !name.toLowerCase().includes(query) && !formatServiceName(name).toLowerCase().includes(query)) return false
    if (statusFilter !== 'all' && getStatusType(entry.status, entry.detail) !== statusFilter) return false
    if (mode === 'services' && categoryFilter !== 'all' && categorizeService(name, entry) !== categoryFilter) return false
    return true
  }), [entries, search, statusFilter, categoryFilter, mode])

  const upCount = entries.filter(([, v]) => getStatusType(v.status, v.detail) === 'up').length
  const title = mode === 'infra' ? t('dc.infraHealthTitle') : t('dc.servicesHealthTitle')

  if (isLoading && !data) {
    return <Card title={title}><PageState state="loading" /></Card>
  }
  if (isError && !data) {
    return (
      <Card title={title}>
        <EmptyState variant="error" description={apiErrorMessage(error, t, 'dc.loadFailed')} onRetry={() => void refetch()} />
      </Card>
    )
  }

  const categories = Array.from(new Set(entries.map(([name, entry]) => categorizeService(name, entry))))
  const categoryLabel: Record<string, string> = {
    infra: t('dc.categoryInfra', { defaultValue: 'Infrastructure' }),
    core: t('dc.categoryCore', { defaultValue: 'Core services' }),
    adapter: t('dc.categoryAdapter', { defaultValue: 'Adapters' }),
    bff: t('dc.categoryBff', { defaultValue: 'BFF' }),
  }
  const categoryIcon: Record<string, React.ElementType> = { infra: Database, core: Server, adapter: Truck, bff: Layers }
  const grouped = mode === 'services'
    ? categories.map((cat) => ({ cat, items: visible.filter(([name, entry]) => categorizeService(name, entry) === cat) })).filter((g) => g.items.length > 0)
    : [{ cat: 'infra', items: visible }]

  const statusOptions = [
    { value: 'all', label: t('common.all') },
    { value: 'up', label: t('dc.healthUp') },
    { value: 'down', label: t('dc.healthDown') },
    { value: 'unknown', label: t('dc.healthUnknown') },
    { value: 'disabled', label: t('dc.healthDisabled') },
  ]

  return (
    <div className="space-y-4">
      {isError && data && (
        <div role="alert" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning flex flex-wrap items-center justify-between gap-2">
          <span>{apiErrorMessage(error, t, 'dc.loadFailed')} · {t('dc.showingStale', { defaultValue: 'Showing last known data' })}</span>
          <button type="button" onClick={() => void refetch()} className="underline">{t('common.retry')}</button>
        </div>
      )}
      <div className="rounded-md border border-surface-border bg-surface-card p-4 flex flex-col lg:flex-row lg:items-end gap-3 justify-between">
        <div className="flex flex-wrap items-end gap-3">
          <div className="relative min-w-[180px]">
            <Search className="w-4 h-4 text-surface-muted absolute left-3 top-1/2 -translate-y-1/2" aria-hidden="true" />
            <input
              type="search"
              aria-label={t('common.search')}
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={t('dc.searchService', { defaultValue: 'Search service...' })}
              className="w-full min-h-[40px] rounded-md border border-surface-border bg-surface-card pl-9 pr-3 py-2 text-sm"
            />
          </div>
          <div>
            <label htmlFor={`dc-status-${mode}`} className="block text-xs text-surface-muted mb-1">{t('dc.status')}</label>
            <NativeSelect id={`dc-status-${mode}`} value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)} className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
              {statusOptions.map((opt) => <option key={opt.value} value={opt.value}>{opt.label}</option>)}
            </NativeSelect>
          </div>
          {mode === 'services' && (
            <div>
              <label htmlFor="dc-category" className="block text-xs text-surface-muted mb-1">{t('dc.category', { defaultValue: 'Category' })}</label>
              <NativeSelect id="dc-category" value={categoryFilter} onChange={(e) => setCategoryFilter(e.target.value)} className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
                <option value="all">{t('common.all')}</option>
                {categories.map((cat) => <option key={cat} value={cat}>{categoryLabel[cat]}</option>)}
              </NativeSelect>
            </div>
          )}
        </div>
        <div className="flex items-center gap-3 flex-wrap">
          <span className="text-sm text-surface-muted">{t('dc.healthSummary', { up: upCount, total: entries.length })}</span>
          {dataUpdatedAt > 0 && <span className="text-xs text-surface-muted">{t('dc.asOf', { defaultValue: 'As of' })} {formatDateTime(new Date(dataUpdatedAt).toISOString())}</span>}
        </div>
      </div>

      {normalized.partial && (
        <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
          {t('dc.partialResult', { defaultValue: 'Some health probes did not complete before the timeout; results are partial.' })}
        </div>
      )}

      {entries.length === 0 ? (
        <div className="rounded-md border border-surface-border bg-surface-card p-4"><EmptyState variant="empty" /></div>
      ) : visible.length === 0 ? (
        <div className="rounded-md border border-surface-border bg-surface-card p-4"><EmptyState variant="empty" description={t('dc.noMatchingServices', { defaultValue: 'No services match the current filters.' })} /></div>
      ) : (
        <div className="space-y-6">
          {grouped.map((group) => {
            const Icon = categoryIcon[group.cat] || Server
            return (
              <section key={group.cat}>
                <div className="flex items-center gap-2 mb-3">
                  <Icon className="w-4 h-4 text-surface-muted" aria-hidden="true" />
                  <h2 className="text-sm font-semibold text-surface-ink">{categoryLabel[group.cat]}</h2>
                  <span className="text-xs text-surface-muted">{group.items.length}</span>
                </div>
                <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 2xl:grid-cols-4 gap-4">
                  {group.items.map(([name, entry]) => (
                    <HealthCard
                      key={name}
                      name={name}
                      entry={entry}
                      target={targetByService.get(name)}
                      monitorHref={`/dc/${mode}/${encodeURIComponent(name)}`}
                    />
                  ))}
                </div>
              </section>
            )
          })}
        </div>
      )}
    </div>
  )
}

export default function DCPage() {
  const { t } = useTranslation()
  const location = useLocation()
  const params = useParams<{ serviceName?: string }>()
  const segments = location.pathname.split('/').filter(Boolean)
  const modeSegment = segments[1] || 'infra'

  if (modeSegment === 'overview' || modeSegment === 'realtime' || !['infra', 'services'].includes(modeSegment)) {
    return <Navigate to="/dc/infra" replace />
  }
  const mode = modeSegment as 'infra' | 'services'

  if (params.serviceName) {
    return <ServiceMonitorDetail mode={mode} serviceName={decodeURIComponent(params.serviceName)} />
  }

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow={t('menu.platformOperations')}
        title={mode === 'services' ? t('menu.businessServices') : t('menu.infrastructure')}
      />
      <HealthPanel mode={mode} />
    </div>
  )
}
