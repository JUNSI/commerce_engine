import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import {
  AlertTriangle,
  Archive,
  Boxes,
  ChevronDown,
  ChevronUp,
  Plug,
  RefreshCw,
  Search,
  Server,
  X,
} from 'lucide-react'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import FilterBar from '@/components/ui/FilterBar'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import Switch from '@/components/ui/Switch'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import { integrationApi, serviceRegistryApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import { DiscoverySourceBadge, isServiceDegraded, isServiceDown, isServiceUp, normalizeHealthStatus } from './RegistryBadges'
import ServiceBlock, { type ServiceKind } from './ServiceBlock'
import { useDebouncedValue } from './useDebouncedValue'
import { normalizePage, serviceKind, serviceLifecycle, type ServiceItem } from './utils'

interface ServicesTabProps {
  onOpenService: (name: string) => void
}

const CATEGORY_OPTIONS = ['core', 'bff', 'adapter', 'consumer', 'infra', 'saga', 'other'] as const
const HEALTH_OPTIONS = [
  { value: 'up', key: 'sc.registry.health.up', label: 'UP' },
  { value: 'degraded', key: 'sc.registry.health.degraded', label: 'DEGRADED' },
  { value: 'down', key: 'sc.registry.health.down', label: 'DOWN' },
  { value: 'not_deployed', key: 'sc.registry.health.notDeployed', label: 'NOT DEPLOYED' },
  { value: 'not_monitored', key: 'sc.registry.health.notMonitored', label: 'NOT MONITORED' },
  { value: 'unknown', key: 'sc.registry.health.unknown', label: 'UNKNOWN' },
] as const

/** Conditional services that map to an Integration Runtime spoke readiness key. */
const SERVICE_SPOKE_KEY: Record<string, string> = {
  carrier: 'carrier',
  fapiao: 'fapiao',
  'fapiao-xforce-adapter': 'fapiao',
  ocp: 'ocp',
  marketplace2: 'marketplace2',
  'sap-oms-adapter': 'oms',
  'oms-sap-adapter': 'oms',
}

const GROUP_ORDER: ServiceKind[] = ['running', 'business', 'adapters', 'retired']

const GROUP_META: Record<ServiceKind, { icon: typeof Server; titleKey: string; title: string; hintKey: string; hint: string }> = {
  running: {
    icon: Server,
    titleKey: 'sc.registry.groups.active',
    title: 'Running services',
    hintKey: 'sc.registry.groups.activeHint',
    hint: 'Deployable workloads; health comes from live probes.',
  },
  business: {
    icon: Boxes,
    titleKey: 'sc.registry.groups.business',
    title: 'Business services & modules',
    hintKey: 'sc.registry.groups.businessHint',
    hint: 'Embedded modules and conditional business capabilities; each card states its own health grammar.',
  },
  adapters: {
    icon: Plug,
    titleKey: 'sc.registry.groups.adapters',
    title: 'Adapters & connectors',
    hintKey: 'sc.registry.groups.adaptersHint',
    hint: 'Integration adapters and spokes; embedded ones follow host, conditional ones fail-closed.',
  },
  retired: {
    icon: Archive,
    titleKey: 'sc.registry.groups.retired',
    title: 'Retired archive',
    hintKey: 'sc.registry.groups.retiredHint',
    hint: 'Retired services kept for historical reference only.',
  },
}

const LIFECYCLE_RANK: Record<string, number> = { embedded: 0, conditional: 1, active: 2, retired: 3 }

function matchesHealth(service: ServiceItem, health: string): boolean {
  const status = normalizeHealthStatus(service.health?.status)
  if (health === 'up') return isServiceUp(status)
  if (health === 'down') return isServiceDown(status)
  if (health === 'degraded') return isServiceDegraded(status)
  return status === health.toUpperCase()
}

export default function ServicesTab({ onOpenService }: ServicesTabProps) {
  const { t } = useTranslation()
  const [searchInput, setSearchInput] = useState('')
  const debouncedSearch = useDebouncedValue(searchInput, 300).trim()
  const [category, setCategory] = useState('')
  const [health, setHealth] = useState('')
  const [autoRefresh, setAutoRefresh] = useState(true)
  const [showArchive, setShowArchive] = useState(false)
  const isFiltering = debouncedSearch.length > 0 || category.length > 0 || health.length > 0
  const canLinkRuntime = usePermission('ic:adapter:view')

  // One full fetch (catalog is contract-sized); grouping/filtering happen client-side
  // so semantic groups are never split by pagination.
  const servicesQuery = useQuery({
    queryKey: ['service-registry-all'],
    queryFn: async () => {
      const res = await serviceRegistryApi.listServices({ page: 0, size: 200, includeLegacy: true })
      return normalizePage<ServiceItem>(res, 0, 200)
    },
    placeholderData: (previousData) => previousData,
    refetchInterval: autoRefresh ? 30_000 : false,
  })

  const summaryQuery = useQuery({
    queryKey: ['service-registry-summary'],
    queryFn: () => serviceRegistryApi.summary(),
    refetchInterval: autoRefresh ? 30_000 : false,
    retry: false,
  })

  const driftQuery = useQuery({
    queryKey: ['service-registry-drift'],
    queryFn: () => serviceRegistryApi.drift(),
    refetchInterval: autoRefresh ? 30_000 : false,
    retry: false,
  })

  const allServices = useMemo(() => servicesQuery.data?.data ?? [], [servicesQuery.data])
  const hasConditional = allServices.some((service) => serviceLifecycle(service) === 'conditional')

  // Authoritative spoke readiness (shared cache key with Runtime & Governance); never inferred.
  const spokeQuery = useQuery({
    queryKey: ['ic-spoke-readiness'],
    queryFn: () => integrationApi.spokes(),
    enabled: canLinkRuntime && hasConditional,
    retry: false,
    staleTime: 30_000,
  })
  const spokeByKey = useMemo(() => {
    const map = new Map<string, { mode?: string; failClosed?: boolean }>()
    const spokes = Array.isArray(spokeQuery.data?.spokes) ? spokeQuery.data.spokes : []
    for (const spoke of spokes) map.set(String(spoke.key), spoke)
    return map
  }, [spokeQuery.data])

  const groups = useMemo(() => {
    const q = debouncedSearch.toLowerCase()
    const matches = (service: ServiceItem) => {
      if (category && service.category !== category) return false
      if (!q) return true
      return [service.name, service.displayName, service.description, service.category, service.ownerTeam, service.embeddedIn]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(q))
    }
    const byGroup: Record<ServiceKind, ServiceItem[]> = { running: [], business: [], adapters: [], retired: [] }
    for (const service of allServices) {
      const kind = serviceKind(service)
      if (!matches(service)) continue
      // Health grammar only exists for running services; other groups cannot match it.
      if (health && kind !== 'running') continue
      if (kind === 'running' && health && !matchesHealth(service, health)) continue
      byGroup[kind].push(service)
    }
    for (const kind of GROUP_ORDER) {
      byGroup[kind].sort((a, b) => {
        if (kind === 'business' || kind === 'adapters') {
          const rank = LIFECYCLE_RANK[serviceLifecycle(a)] - LIFECYCLE_RANK[serviceLifecycle(b)]
          if (rank !== 0) return rank
        } else {
          const byCategory = String(a.category || '').localeCompare(String(b.category || ''))
          if (byCategory !== 0) return byCategory
        }
        return a.name.localeCompare(b.name)
      })
    }
    return byGroup
  }, [allServices, debouncedSearch, category, health])

  const activeCounts = useMemo(() => {
    const rows = groups.running
    return {
      up: rows.filter((service) => isServiceUp(service.health?.status)).length,
      down: rows.filter((service) => isServiceDown(service.health?.status)).length,
      degraded: rows.filter((service) => isServiceDegraded(service.health?.status)).length,
      unknown: rows.filter((service) => {
        const status = normalizeHealthStatus(service.health?.status)
        return !isServiceUp(status) && !isServiceDown(status) && !isServiceDegraded(status)
      }).length,
    }
  }, [groups.running])

  const lifecycleCounts = (kind: ServiceKind) => {
    const rows = groups[kind]
    return {
      embedded: rows.filter((service) => serviceLifecycle(service) === 'embedded').length,
      conditional: rows.filter((service) => serviceLifecycle(service) === 'conditional').length,
    }
  }

  const handleRefresh = () => {
    void servicesQuery.refetch()
    void summaryQuery.refetch()
    void driftQuery.refetch()
  }

  const resetFilters = () => {
    setSearchInput('')
    setCategory('')
    setHealth('')
  }

  const jumpToHost = (name: string) => {
    const element = document.getElementById(`service-row-${name}`)
    if (element) element.scrollIntoView({ behavior: 'smooth', block: 'center' })
    else onOpenService(name)
  }

  const summary = summaryQuery.data
  const updatedAt = servicesQuery.dataUpdatedAt
    ? formatDateTime(new Date(servicesQuery.dataUpdatedAt).toISOString())
    : '—'
  const showDiscoveryChips = Boolean(summary && (summary.discoverySource || summary.deployed != null))
  const visibleTotal = GROUP_ORDER.reduce((sum, kind) => sum + groups[kind].length, 0)

  const renderRows = (kind: ServiceKind) => (
    <div className="grid grid-cols-1 gap-3 md:grid-cols-2 xl:grid-cols-3">
      {groups[kind].map((service) => (
        <ServiceBlock
          key={service.name}
          service={service}
          kind={kind}
          onOpenService={onOpenService}
          onJumpHost={jumpToHost}
          spoke={serviceLifecycle(service) === 'conditional' ? spokeByKey.get(SERVICE_SPOKE_KEY[service.name] || '') ?? null : null}
          canLinkRuntime={canLinkRuntime}
        />
      ))}
    </div>
  )

  return (
    <div className="min-w-0 space-y-4">
      <div className="overflow-hidden rounded-md border border-surface-border bg-surface-card">
        {summary && summary.discoveryAvailable === false && (
          <div
            role="status"
            className="flex items-start gap-2 border-b border-status-warning-border bg-status-warning-bg px-4 py-3 text-xs text-status-warning"
          >
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span className="min-w-0 break-words">
              {t('sc.registry.services.discoveryFallback', {
                reason: summary.discoveryReason || 'Kubernetes discovery unavailable',
                defaultValue:
                  'Kubernetes discovery is unavailable ({{reason}}). Showing static endpoint health evidence with source static-fallback.',
              })}
            </span>
          </div>
        )}
        {summary && driftQuery.data && driftQuery.data.discoveryAvailable !== false && driftQuery.data.driftApplicable && driftQuery.data.driftDetected && (
          <div
            role="status"
            className="flex items-start gap-2 border-b border-status-warning-border bg-status-warning-bg px-4 py-3 text-xs text-status-warning"
          >
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span className="min-w-0 break-words">
              {t('sc.registry.drift.detected', {
                missing: (driftQuery.data.missingInKubernetes || []).length,
                unregistered: (driftQuery.data.unregisteredWorkloads || []).length,
                defaultValue: 'Kubernetes drift detected: {{missing}} active services missing in Kubernetes, {{unregistered}} unregistered workloads',
              })}
            </span>
          </div>
        )}
        <FilterBar
          left={(
            <div className="flex w-full flex-wrap items-end gap-3">
              <div className="relative w-full sm:w-72">
                <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
                <Input
                  type="search"
                  aria-label={t('common.search', { defaultValue: 'Search' })}
                  value={searchInput}
                  onChange={(event) => setSearchInput(event.target.value)}
                  placeholder={t('common.searchService', { defaultValue: 'Search service...' })}
                  className="pl-9"
                />
              </div>
              <div className="w-full sm:w-40">
                <Select
                  aria-label={t('sc.category', { defaultValue: 'Category' })}
                  value={category}
                  onChange={setCategory}
                  options={[
                    { value: '', label: t('sc.registry.allCategories', { defaultValue: 'All categories' }) },
                    ...CATEGORY_OPTIONS.map((value) => ({
                      value,
                      label: t(`sc.registry.categories.${value}`, { defaultValue: value }),
                    })),
                  ]}
                />
              </div>
              <div className="w-full sm:w-44">
                <Select
                  aria-label={t('sc.registry.healthFilterActiveOnly', {
                    defaultValue: 'Health filter (running services only)',
                  })}
                  value={health}
                  onChange={setHealth}
                  options={[
                    { value: '', label: t('sc.registry.allHealth', { defaultValue: 'All statuses' }) },
                    ...HEALTH_OPTIONS.map((option) => ({
                      value: option.value,
                      label: t(option.key, { defaultValue: option.label }),
                    })),
                  ]}
                />
              </div>
              {(searchInput || category || health) && (
                <Button size="sm" variant="ghost" onClick={resetFilters}>
                  <X className="h-3.5 w-3.5" aria-hidden="true" />
                  {t('common.clear', { defaultValue: 'Clear' })}
                </Button>
              )}
            </div>
          )}
          right={(
            <div className="flex flex-wrap items-center gap-3">
              <div className="flex flex-col items-end gap-1">
                <div className="text-xs text-surface-secondary whitespace-nowrap">
                  {summary
                    ? t('sc.registry.services.summaryCounts', {
                        total: summary.total ?? 0,
                        up: summary.up ?? 0,
                        down: summary.down ?? 0,
                        unknown: summary.unknown ?? 0,
                        defaultValue: '{{total}} total · {{up}} up · {{down}} down · {{unknown}} unknown',
                      })
                    : null}
                  <span className="ml-2 text-surface-muted">
                    {t('sc.registry.updatedAt', { time: updatedAt, defaultValue: 'Updated {{time}}' })}
                  </span>
                </div>
                {showDiscoveryChips && summary && (
                  <div className="flex flex-wrap items-center justify-end gap-1.5">
                    <DiscoverySourceBadge source={summary.discoverySource} />
                    {summary.namespace && (
                      <Badge tone="default" size="sm">
                        <span className="font-mono">{summary.namespace}</span>
                      </Badge>
                    )}
                    {typeof summary.readyReplicas === 'number' && typeof summary.desiredReplicas === 'number' && summary.desiredReplicas > 0 && (
                      <Badge tone="info" size="sm">
                        {t('sc.registry.services.replicasValue', {
                          ready: summary.readyReplicas,
                          desired: summary.desiredReplicas,
                          defaultValue: '{{ready}}/{{desired}} ready',
                        })}
                      </Badge>
                    )}
                    {(summary.degraded ?? 0) > 0 && (
                      <Badge tone="warning" size="sm">
                        {t('sc.registry.services.summaryDegraded', {
                          count: summary.degraded,
                          defaultValue: '{{count}} degraded',
                        })}
                      </Badge>
                    )}
                    {(summary.notDeployed ?? 0) > 0 && (
                      <Badge tone="warning" size="sm">
                        {t('sc.registry.services.summaryNotDeployed', {
                          count: summary.notDeployed,
                          defaultValue: '{{count}} not deployed',
                        })}
                      </Badge>
                    )}
                    {(summary.unregisteredWorkloads ?? 0) > 0 && (
                      <Badge tone="warning" size="sm">
                        {t('sc.registry.services.summaryUnregistered', {
                          count: summary.unregisteredWorkloads,
                          defaultValue: '{{count}} unregistered',
                        })}
                      </Badge>
                    )}
                  </div>
                )}
              </div>
              <Switch
                checked={autoRefresh}
                onChange={setAutoRefresh}
                label={t('sc.registry.autoRefresh', { defaultValue: 'Auto refresh' })}
              />
              <Button size="sm" variant="secondary" loading={servicesQuery.isFetching} onClick={handleRefresh}>
                <RefreshCw className="w-3.5 w-3.5" aria-hidden="true" />
                {t('common.refresh', { defaultValue: 'Refresh' })}
              </Button>
            </div>
          )}
        />
      </div>

      {servicesQuery.isLoading ? (
        <div className="rounded-md border border-surface-border bg-surface-card p-5"><PageState state="loading" compact /></div>
      ) : servicesQuery.isError ? (
        <div className="rounded-md border border-surface-border bg-surface-card p-5">
          <EmptyState
            variant="error"
            description={apiErrorMessage(servicesQuery.error, t, 'sc.loadFailed')}
            onRetry={handleRefresh}
            compact
          />
        </div>
      ) : visibleTotal === 0 ? (
        <div className="rounded-md border border-surface-border bg-surface-card p-5">
          <EmptyState
            variant="empty"
            compact
            title={t('common.emptyTitle')}
            description={
              isFiltering
                ? t('sc.registry.services.noSearchResults', {
                    query: debouncedSearch || `${category} ${health}`.trim(),
                    defaultValue: 'No services match "{{query}}". Try a different keyword.',
                  })
                : t('sc.registry.services.noServicesDesc', {
                    defaultValue: 'No services were returned by the registry. Try refreshing.',
                  })
            }
          />
        </div>
      ) : (
        GROUP_ORDER.map((kind) => {
          const rows = groups[kind]
          if (rows.length === 0) return null
          const meta = GROUP_META[kind]
          const Icon = meta.icon
          const title = t(meta.titleKey, { defaultValue: meta.title })
          const composition = lifecycleCounts(kind)
          if (kind === 'retired') {
            return (
              <section
                key={kind}
                aria-labelledby="service-group-retired-title"
                className="rounded-md border border-surface-border bg-surface-card text-surface-ink"
              >
                <h2 id="service-group-retired-title" className="text-base font-semibold text-surface-ink">
                  <button
                    type="button"
                    aria-expanded={showArchive}
                    aria-controls="service-group-retired-panel"
                    onClick={() => setShowArchive((value) => !value)}
                    className="flex w-full flex-wrap items-center justify-between gap-2 rounded-md px-4 py-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 sm:px-5"
                  >
                    <span className="flex min-w-0 flex-wrap items-center gap-2">
                      <Icon className="h-4 w-4 text-surface-muted" aria-hidden="true" />
                      <span>{title}</span>
                      <span className="text-xs tabular-nums text-surface-muted">{rows.length}</span>
                      <Badge tone="default" size="sm">{t('sc.registry.health.retired', { defaultValue: 'RETIRED' })}</Badge>
                    </span>
                    <span className="inline-flex items-center gap-1 text-xs text-surface-muted">
                      {showArchive ? t('common.collapse', { defaultValue: 'Collapse' }) : t('common.expand', { defaultValue: 'Expand' })}
                      {showArchive ? <ChevronUp className="h-3.5 w-3.5" aria-hidden="true" /> : <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />}
                    </span>
                  </button>
                </h2>
                {showArchive && (
                  <div id="service-group-retired-panel" className="space-y-3 border-t border-surface-border px-4 py-4 sm:px-5">
                    <p className="text-xs leading-relaxed text-surface-muted">
                      {t(meta.hintKey, { defaultValue: meta.hint })}
                    </p>
                    {renderRows(kind)}
                  </div>
                )}
              </section>
            )
          }
          return (
            <section
              key={kind}
              aria-labelledby={`service-group-${kind}-title`}
              className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
            >
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="flex min-w-0 flex-wrap items-center gap-2">
                  <Icon className="h-4 w-4 text-status-info" aria-hidden="true" />
                  <h2 id={`service-group-${kind}-title`} className="text-base font-semibold text-surface-ink">
                    {title}
                  </h2>
                  <span className="text-xs tabular-nums text-surface-muted">{rows.length}</span>
                </div>
                <div className="flex flex-wrap items-center gap-1.5">
                  {kind === 'running' && (
                    <>
                      <Badge tone="success" size="sm">
                        {t('sc.registry.health.up', { defaultValue: 'UP' })} {activeCounts.up}
                      </Badge>
                      {activeCounts.degraded > 0 && (
                        <Badge tone="warning" size="sm">
                          {t('sc.registry.health.degraded', { defaultValue: 'DEGRADED' })} {activeCounts.degraded}
                        </Badge>
                      )}
                      {activeCounts.down > 0 && (
                        <Badge tone="danger" size="sm">
                          {t('sc.registry.health.down', { defaultValue: 'DOWN' })} {activeCounts.down}
                        </Badge>
                      )}
                      {activeCounts.unknown > 0 && (
                        <Badge tone="default" size="sm">
                          {t('sc.registry.health.unknown', { defaultValue: 'UNKNOWN' })} {activeCounts.unknown}
                        </Badge>
                      )}
                    </>
                  )}
                  {(kind === 'business' || kind === 'adapters') && (
                    <>
                      {composition.embedded > 0 && (
                        <Badge tone="info" size="sm">
                          {t('sc.registry.lifecycleShort.embedded', { defaultValue: 'Embedded' })} {composition.embedded}
                        </Badge>
                      )}
                      {composition.conditional > 0 && (
                        <Badge tone="default" size="sm">
                          {t('sc.registry.lifecycleShort.conditional', { defaultValue: 'Conditional' })} {composition.conditional}
                        </Badge>
                      )}
                    </>
                  )}
                </div>
              </div>
              <p className="text-xs leading-relaxed text-surface-muted">
                {t(meta.hintKey, { defaultValue: meta.hint })}
              </p>
              {renderRows(kind)}
            </section>
          )
        })
      )}
    </div>
  )
}
