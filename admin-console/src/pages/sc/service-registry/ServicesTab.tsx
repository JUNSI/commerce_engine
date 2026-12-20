import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import {
  Activity,
  ExternalLink,
  RefreshCw,
  Search,
  Server,
  X,
} from 'lucide-react'
import Button from '@/components/ui/Button'
import FilterBar from '@/components/ui/FilterBar'
import IconButton from '@/components/ui/IconButton'
import Input from '@/components/ui/Input'
import DataTable, { type Column } from '@/components/ui/DataTable'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import { serviceRegistryApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { CategoryBadge, HealthBadge } from './RegistryBadges'
import { useDebouncedValue } from './useDebouncedValue'
import { fetchAllServices, normalizePage, type PageData, type ServiceItem } from './utils'

interface ServicesTabProps {
  onOpenService: (name: string) => void
}

function matchesService(service: ServiceItem, query: string): boolean {
  const q = query.toLowerCase()
  return [
    service.name,
    service.displayName,
    service.category,
    service.ownerTeam,
    service.version,
    service.description,
    service.docsUrl,
  ].some((value) => String(value || '').toLowerCase().includes(q))
}

export default function ServicesTab({ onOpenService }: ServicesTabProps) {
  const { t } = useTranslation()
  const [searchInput, setSearchInput] = useState('')
  const debouncedSearch = useDebouncedValue(searchInput, 300).trim()
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const isSearching = debouncedSearch.length > 0

  useEffect(() => {
    setPage(0)
  }, [debouncedSearch, size])

  const pagedQuery = useQuery<PageData<ServiceItem>>({
    queryKey: ['service-registry-services', page, size],
    queryFn: async () => {
      const res = await serviceRegistryApi.listServices({ page, size })
      return normalizePage<ServiceItem>(res, page, size)
    },
    enabled: !isSearching,
    placeholderData: (previousData) => previousData,
  })

  const allQuery = useQuery({
    queryKey: ['service-registry-all-services'],
    queryFn: fetchAllServices,
    enabled: isSearching,
  })

  const searchResult = useMemo<PageData<ServiceItem> | null>(() => {
    if (!isSearching || !allQuery.data) return null
    const filtered = allQuery.data.data.filter((service) => matchesService(service, debouncedSearch))
    const start = page * size
    return {
      data: filtered.slice(start, start + size),
      total: filtered.length,
      page,
      size,
      truncated: allQuery.data.truncated,
    }
  }, [isSearching, allQuery.data, debouncedSearch, page, size])

  const activeQuery = isSearching ? allQuery : pagedQuery
  const pageData: PageData<ServiceItem> = searchResult ?? pagedQuery.data ?? { data: [], total: 0, page, size }
  const isLoading = activeQuery.isLoading
  const isError = activeQuery.isError

  const handleRefresh = () => {
    if (isSearching) void allQuery.refetch()
    else void pagedQuery.refetch()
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
      title: t('sc.registry.services.ownerTeam', { defaultValue: 'Owner team' }),
      key: 'ownerTeam',
      render: (_: any, row: ServiceItem) => (
        <span className="text-xs text-surface-secondary whitespace-nowrap">{row.ownerTeam || '—'}</span>
      ),
    },
    {
      title: t('sc.version', { defaultValue: 'Version' }),
      key: 'version',
      render: (_: any, row: ServiceItem) => (
        <span className="font-mono text-xs text-surface-secondary whitespace-nowrap">{row.version || '—'}</span>
      ),
    },
    {
      title: t('sc.status', { defaultValue: 'Status' }),
      key: 'health',
      render: (_: any, row: ServiceItem) => <HealthBadge status={row.health?.status} />,
    },
    {
      title: t('sc.responseTime', { defaultValue: 'Response Time' }),
      key: 'responseTime',
      render: (_: any, row: ServiceItem) => (
        <span className="text-xs text-surface-secondary whitespace-nowrap">
          {Number(row.health?.responseTimeMs || 0)}ms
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

  const showingSearch = isSearching
  const emptyNode = (
    <EmptyState
      variant="empty"
      compact
      title={t('common.emptyTitle')}
      description={
        showingSearch
          ? t('sc.registry.services.noSearchResults', {
              query: debouncedSearch,
              defaultValue: 'No services match "{{query}}". Try a different keyword.',
            })
          : t('sc.registry.services.noServicesDesc', {
              defaultValue: 'No services were returned by the registry. Try refreshing.',
            })
      }
    />
  )

  return (
    <div className="overflow-hidden rounded-md border border-surface-border bg-surface-card">
      <FilterBar
        left={(
          <div className="flex w-full flex-wrap items-center gap-2">
            <div className="relative w-full sm:max-w-sm">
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
            {searchInput && (
              <Button size="sm" variant="ghost" onClick={() => setSearchInput('')}>
                <X className="h-3.5 w-3.5" aria-hidden="true" />
                {t('common.clear', { defaultValue: 'Clear' })}
              </Button>
            )}
          </div>
        )}
        right={(
          <IconButton
            label={t('common.refresh', { defaultValue: 'Refresh' })}
            variant="secondary"
            size="md"
            loading={activeQuery.isFetching}
            onClick={handleRefresh}
          >
            <RefreshCw className="h-4 w-4" aria-hidden="true" />
          </IconButton>
        )}
      />

      {isSearching && searchResult?.truncated && (
        <div role="status" className="border-b border-surface-border bg-status-warning-bg px-5 py-3 text-xs text-status-warning">
          {t('sc.registry.services.truncatedWarning', {
            defaultValue: 'Not all pages could be loaded; search results and total may be incomplete.',
          })}
        </div>
      )}

      {isLoading ? (
        <div className="p-5"><PageState state="loading" compact /></div>
      ) : isError ? (
        <div className="p-5">
          <EmptyState
            variant="error"
            description={apiErrorMessage(activeQuery.error, t, 'sc.loadFailed')}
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
          loading={activeQuery.isFetching}
          empty={emptyNode}
          caption={t('sc.serviceRegistryTitle', { defaultValue: 'Service Registry' })}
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
