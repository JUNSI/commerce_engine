import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import {
  Activity,
  AlertTriangle,
  ExternalLink,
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
import DataTable, { type Column } from '@/components/ui/DataTable'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import { serviceRegistryApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import {
  CategoryBadge,
  DeploymentStatusBadge,
  DiscoverySourceBadge,
  HealthBadge,
  LifecycleBadge,
} from './RegistryBadges'
import { useDebouncedValue } from './useDebouncedValue'
import { normalizePage, type PageData, type ServiceItem } from './utils'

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
  { value: 'embedded', key: 'sc.registry.health.embedded', label: 'EMBEDDED' },
  { value: 'retired', key: 'sc.registry.health.retired', label: 'RETIRED' },
  { value: 'unknown', key: 'sc.registry.health.unknown', label: 'UNKNOWN' },
] as const

export default function ServicesTab({ onOpenService }: ServicesTabProps) {
  const { t } = useTranslation()
  const [searchInput, setSearchInput] = useState('')
  const debouncedSearch = useDebouncedValue(searchInput, 300).trim()
  const [category, setCategory] = useState('')
  const [health, setHealth] = useState('')
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const [autoRefresh, setAutoRefresh] = useState(true)
  const [includeLegacy, setIncludeLegacy] = useState(false)
  const isFiltering = debouncedSearch.length > 0 || category.length > 0 || health.length > 0

  useEffect(() => {
    setPage(0)
  }, [debouncedSearch, category, health, size, includeLegacy])

  const servicesQuery = useQuery<PageData<ServiceItem>>({
    queryKey: ['service-registry-services', page, size, debouncedSearch, category, health, includeLegacy],
    queryFn: async () => {
      const res = await serviceRegistryApi.listServices({
        page,
        size,
        search: debouncedSearch || undefined,
        category: category || undefined,
        health: health || undefined,
        includeLegacy,
      })
      return normalizePage<ServiceItem>(res, page, size)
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

  const pageData: PageData<ServiceItem> = servicesQuery.data ?? { data: [], total: 0, page, size }

  const handleRefresh = () => {
    void servicesQuery.refetch()
    void summaryQuery.refetch()
    void driftQuery.refetch()
  }

  const resetFilters = () => {
    setSearchInput('')
    setCategory('')
    setHealth('')
    setIncludeLegacy(false)
    setPage(0)
  }

  const columns: Column<ServiceItem>[] = [
    {
      title: t('sc.service', { defaultValue: 'Service' }),
      key: 'service',
      render: (_: any, row: ServiceItem) => {
        const displayName = row.displayName || row.name
        const docsUrl = row.docsUrl ? String(row.docsUrl) : ''
        return (
          <div className="min-w-0 max-w-[380px]">
            <button
              type="button"
              onClick={() => onOpenService(row.name)}
              aria-label={t('sc.registry.services.viewDetails', {
                name: displayName,
                defaultValue: 'View service details for {{name}}',
              })}
              className="inline-flex items-center gap-2 text-left font-medium text-status-info hover:underline min-h-[32px]"
            >
              <Server className="w-4 h-4 shrink-0" aria-hidden="true" />
              <span className="break-words">{displayName}</span>
            </button>
            {row.displayName && row.displayName !== row.name && (
              <div className="font-mono text-xs text-surface-muted break-all">{row.name}</div>
            )}
            {row.description && (
              <p className="text-xs text-surface-muted mt-1 line-clamp-2 break-words">{row.description}</p>
            )}
            {row.registryMissing && (
              <div className="mt-1">
                <Badge tone="warning" size="sm">
                  {t('sc.registry.services.registryMissing', { defaultValue: 'Unregistered workload' })}
                </Badge>
              </div>
            )}
            {!row.displayName && !row.registryMissing && (
              <div className="mt-1 text-xs text-status-warning">
                {t('sc.registry.services.metadataMissing', { defaultValue: 'No registry metadata' })}
              </div>
            )}
            {docsUrl && (docsUrl.startsWith('https://') || docsUrl.startsWith('http://') || docsUrl.startsWith('/')) && (
              <a
                href={docsUrl}
                target="_blank"
                rel="noreferrer noopener"
                className="mt-1 inline-flex items-center gap-1 text-xs text-status-info hover:underline break-all"
              >
                <ExternalLink className="w-3 h-3 shrink-0" aria-hidden="true" />
                {t('sc.registry.services.docsUrl', { defaultValue: 'Documentation' })}
              </a>
            )}
          </div>
        )
      },
    },
    {
      title: t('sc.category', { defaultValue: 'Category' }),
      key: 'category',
      render: (_: any, row: ServiceItem) => <CategoryBadge category={row.category} />,
    },
    {
      title: t('sc.registry.services.lifecycle', { defaultValue: 'Lifecycle' }),
      key: 'lifecycle',
      render: (_: any, row: ServiceItem) => (
        <LifecycleBadge lifecycle={row.lifecycle} embeddedIn={row.embeddedIn} />
      ),
    },
    {
      title: t('sc.registry.services.deployment', { defaultValue: 'Deployment' }),
      key: 'deployment',
      render: (_: any, row: ServiceItem) => {
        const desired = row.kubernetes?.desiredReplicas ?? row.desiredReplicas
        const ready = row.kubernetes?.readyReplicas ?? row.readyReplicas
        const hasReplicas = typeof desired === 'number' && desired > 0
        return (
          <div className="min-w-[140px] space-y-1">
            <div className="flex flex-wrap items-center gap-1.5">
              <DeploymentStatusBadge status={row.deploymentStatus} />
              {row.discoverySource && <DiscoverySourceBadge source={row.discoverySource} />}
            </div>
            {hasReplicas ? (
              <div className="font-mono text-xs text-surface-secondary whitespace-nowrap">
                {t('sc.registry.services.replicasValue', {
                  ready: Math.max(ready ?? 0, row.kubernetes?.endpointReady ?? 0),
                  desired,
                  defaultValue: '{{ready}}/{{desired}} ready',
                })}
              </div>
            ) : row.kubernetes?.image ? (
              <div className="font-mono text-xs text-surface-muted break-all">{row.kubernetes.image}</div>
            ) : null}
          </div>
        )
      },
    },
    {
      title: t('sc.registry.services.health', { defaultValue: 'Health' }),
      key: 'health',
      render: (_: any, row: ServiceItem) => (
        <div className="space-y-1">
          <HealthBadge status={row.health?.status} reason={row.health?.reason} />
          {row.health?.responseTimeMs != null && (
            <div className="text-xs text-surface-secondary whitespace-nowrap">
              {Number(row.health.responseTimeMs)}ms
            </div>
          )}
          {row.health?.reason && (
            <div className="max-w-[220px] truncate text-xs text-surface-muted" title={String(row.health.reason)}>
              {String(row.health.reason)}
            </div>
          )}
        </div>
      ),
    },
    {
      title: t('sc.version', { defaultValue: 'Version' }),
      key: 'version',
      render: (_: any, row: ServiceItem) => (
        <span className="font-mono text-xs text-surface-secondary whitespace-nowrap">
          {row.kubernetes?.version || row.version || '—'}
        </span>
      ),
    },
    {
      title: t('sc.actions', { defaultValue: 'Actions' }),
      key: 'actions',
      render: (_: any, row: ServiceItem) => {
        const displayName = row.displayName || row.name
        return (
          <Button
            size="sm"
            variant="secondary"
            className="shrink-0"
            onClick={() => onOpenService(row.name)}
            aria-label={t('sc.registry.services.viewDetails', {
              name: displayName,
              defaultValue: 'View service details for {{name}}',
            })}
          >
            <Activity className="w-3.5 h-3.5" aria-hidden="true" />
            {t('common.details', { defaultValue: 'Details' })}
          </Button>
        )
      },
    },
  ]

  const emptyNode = (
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
  )

  const summary = summaryQuery.data
  const updatedAt = servicesQuery.dataUpdatedAt
    ? formatDateTime(new Date(servicesQuery.dataUpdatedAt).toISOString())
    : '—'
  const showDiscoveryChips = Boolean(summary && (summary.discoverySource || summary.deployed != null))

  return (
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
                aria-label={t('sc.status', { defaultValue: 'Status' })}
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
            <div className="flex items-center gap-2 pb-1">
              <Switch
                checked={includeLegacy}
                onChange={setIncludeLegacy}
                label={t('sc.registry.services.includeLegacy', {
                  count: summary?.retired ?? 0,
                  defaultValue: 'Include legacy archive ({{count}})',
                })}
              />
            </div>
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
                  {(summary.notMonitored ?? 0) > 0 && (
                    <Badge tone="default" size="sm">
                      {t('sc.registry.services.summaryNotMonitored', {
                        count: summary.notMonitored,
                        defaultValue: '{{count}} not monitored',
                      })}
                    </Badge>
                  )}
                  {(summary.embedded ?? 0) > 0 && (
                    <Badge tone="info" size="sm">
                      {t('sc.registry.services.summaryEmbedded', {
                        count: summary.embedded,
                        defaultValue: '{{count}} embedded',
                      })}
                    </Badge>
                  )}
                  {(summary.retired ?? 0) > 0 && (
                    <Badge tone="default" size="sm">
                      {t('sc.registry.services.summaryRetired', {
                        count: summary.retired,
                        defaultValue: '{{count}} retired',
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
              <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
              {t('common.refresh', { defaultValue: 'Refresh' })}
            </Button>
          </div>
        )}
      />

      {servicesQuery.isLoading ? (
        <div className="p-5"><PageState state="loading" compact /></div>
      ) : servicesQuery.isError ? (
        <div className="p-5">
          <EmptyState
            variant="error"
            description={apiErrorMessage(servicesQuery.error, t, 'sc.loadFailed')}
            onRetry={handleRefresh}
            compact
          />
        </div>
      ) : (
        <DataTable
          embedded
          columns={columns}
          dataSource={pageData.data}
          rowKey="name"
          loading={servicesQuery.isFetching}
          empty={emptyNode}
          caption={t('sc.serviceRegistryTitle', { defaultValue: 'Service Catalog' })}
          pagination={{
            current: page + 1,
            pageSize: size,
            total: pageData.total,
            onChange: (nextPage) => setPage(nextPage - 1),
            onPageSizeChange: (nextSize) => setSize(nextSize),
          }}
        />
      )}
    </div>
  )
}
