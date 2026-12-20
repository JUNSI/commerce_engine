import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { RefreshCw, Search, X } from 'lucide-react'
import Button from '@/components/ui/Button'
import FilterBar from '@/components/ui/FilterBar'
import IconButton from '@/components/ui/IconButton'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import Badge from '@/components/ui/Badge'
import DataTable, { type Column } from '@/components/ui/DataTable'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import { serviceRegistryApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { TypeBadge } from './RegistryBadges'
import { useDebouncedValue } from './useDebouncedValue'
import {
  fetchAllDependencies,
  getDependencyType,
  normalizePage,
  type DepItem,
  type PageData,
} from './utils'

interface DependenciesTabProps {
  onOpenService: (name: string) => void
}

const DEPENDENCY_TYPES = ['sync-query', 'saga-step', 'event-subscription'] as const

function matchesDependency(dep: DepItem, query: string): boolean {
  const q = query.toLowerCase()
  return [
    dep.caller,
    dep.callee,
    dep.subscriber,
    dep.event,
    dep.callerDisplayName,
    dep.calleeDisplayName,
    dep.subscriberDisplayName,
    dep.eventDisplayName,
    dep.interface,
    dep.type,
    dep.timeout,
    dep.compensation,
  ].some((value) => String(value || '').toLowerCase().includes(q))
}

export default function DependenciesTab({ onOpenService }: DependenciesTabProps) {
  const { t } = useTranslation()
  const [searchInput, setSearchInput] = useState('')
  const debouncedSearch = useDebouncedValue(searchInput, 300).trim()
  const [typeFilter, setTypeFilter] = useState('')
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const isFiltering = debouncedSearch.length > 0 || typeFilter.length > 0

  useEffect(() => {
    setPage(0)
  }, [debouncedSearch, typeFilter, size])

  const pagedQuery = useQuery<PageData<DepItem>>({
    queryKey: ['service-registry-dependencies', page, size],
    queryFn: async () => {
      const res = await serviceRegistryApi.listDependencies({ page, size })
      return normalizePage<DepItem>(res, page, size)
    },
    enabled: !isFiltering,
    placeholderData: (previousData) => previousData,
  })

  const allQuery = useQuery({
    queryKey: ['service-registry-all-dependencies'],
    queryFn: fetchAllDependencies,
    enabled: isFiltering,
  })

  const filteredResult = useMemo<PageData<DepItem> | null>(() => {
    if (!isFiltering || !allQuery.data) return null
    const filtered = allQuery.data.data.filter((dep) => {
      if (typeFilter && getDependencyType(dep) !== typeFilter) return false
      if (debouncedSearch && !matchesDependency(dep, debouncedSearch)) return false
      return true
    })
    const start = page * size
    return {
      data: filtered.slice(start, start + size),
      total: filtered.length,
      page,
      size,
      truncated: allQuery.data.truncated,
    }
  }, [isFiltering, allQuery.data, typeFilter, debouncedSearch, page, size])

  const activeQuery = isFiltering ? allQuery : pagedQuery
  const pageData: PageData<DepItem> = filteredResult ?? pagedQuery.data ?? { data: [], total: 0, page, size }

  const handleRefresh = () => {
    if (isFiltering) void allQuery.refetch()
    else void pagedQuery.refetch()
  }

  const resetFilters = () => {
    setSearchInput('')
    setTypeFilter('')
    setPage(0)
  }

  const typeOptions = [
    { value: '', label: t('sc.registry.allTypes', { defaultValue: 'All types' }) },
    ...DEPENDENCY_TYPES.map((type) => ({
      value: type,
      label: t(`sc.registry.dependencyTypes.${type}`, { defaultValue: type }),
    })),
  ]

  const columns: Column<DepItem>[] = [
    {
      title: t('sc.registry.columns.caller', { defaultValue: 'Caller / Subscriber' }),
      key: 'from',
      render: (_: any, row: DepItem) => {
        const raw = row.caller || row.subscriber || ''
        const label = row.callerDisplayName || row.subscriberDisplayName || raw
        if (!raw) return <span className="text-surface-muted">—</span>
        return (
          <button
            type="button"
            onClick={() => onOpenService(String(raw))}
            aria-label={t('sc.registry.services.viewDetails', {
              name: String(label || raw),
              defaultValue: 'View service details for {{name}}',
            })}
            className="min-h-[32px] text-left text-status-info hover:underline"
          >
            <span className="font-medium break-words">{String(label || raw)}</span>
            {label && label !== raw && (
              <span className="block font-mono text-xs text-surface-muted break-all">{String(raw)}</span>
            )}
          </button>
        )
      },
    },
    {
      title: t('sc.registry.columns.callee', { defaultValue: 'Callee / Event' }),
      key: 'to',
      render: (_: any, row: DepItem) => {
        if (row.callee) {
          const raw = String(row.callee)
          const label = row.calleeDisplayName || raw
          return (
            <button
              type="button"
              onClick={() => onOpenService(raw)}
              aria-label={t('sc.registry.services.viewDetails', {
                name: String(label),
                defaultValue: 'View service details for {{name}}',
              })}
              className="min-h-[32px] text-left text-status-info hover:underline"
            >
              <span className="font-medium break-words">{String(label)}</span>
              {label !== raw && (
                <span className="block font-mono text-xs text-surface-muted break-all">{raw}</span>
              )}
            </button>
          )
        }
        if (row.event) {
          const eventLabel = row.eventDisplayName || row.event
          return (
            <span className="inline-flex flex-wrap items-center gap-1.5 max-w-[300px]">
              <Badge tone="info" size="sm">
                {t('sc.registry.dependencies.eventTarget', { defaultValue: 'Event' })}
              </Badge>
              <span className="font-mono text-xs text-surface-secondary break-all">{String(eventLabel)}</span>
            </span>
          )
        }
        return <span className="text-surface-muted">—</span>
      },
    },
    {
      title: t('sc.type', { defaultValue: 'Type' }),
      key: 'type',
      render: (_: any, row: DepItem) => <TypeBadge type={getDependencyType(row)} />,
    },
    {
      title: t('sc.registry.columns.interface', { defaultValue: 'Interface / Event' }),
      key: 'interface',
      render: (_: any, row: DepItem) => (
        <span className="text-xs text-surface-secondary break-all max-w-[280px] inline-block">
          {row.interface || row.event || '—'}
        </span>
      ),
    },
    {
      title: t('sc.registry.columns.timeout', { defaultValue: 'Timeout' }),
      key: 'timeout',
      render: (_: any, row: DepItem) => (
        <span className="text-xs text-surface-secondary whitespace-nowrap">{row.timeout || '—'}</span>
      ),
    },
    {
      title: t('sc.registry.columns.compensation', { defaultValue: 'Compensation' }),
      key: 'compensation',
      render: (_: any, row: DepItem) => {
        const value = row.compensation ? String(row.compensation) : ''
        if (!value || value.toLowerCase() === 'none') {
          return <span className="text-xs text-surface-muted">—</span>
        }
        return <Badge tone="warning" size="sm">{value}</Badge>
      },
    },
  ]

  const emptyNode = (
    <div>
      <EmptyState
        variant="empty"
        compact
        title={t('sc.registry.dependencies.noResultsTitle', { defaultValue: 'No dependencies found' })}
        description={
          isFiltering
            ? t('sc.registry.dependencies.noResultsDesc', {
                defaultValue: 'No dependency entries match the current filter.',
              })
            : t('sc.registry.dependencies.noDependenciesDesc', {
                defaultValue: 'No dependency entries were returned by the registry.',
              })
        }
      />
      {isFiltering && (
        <div className="flex justify-center">
          <Button size="sm" variant="secondary" onClick={resetFilters}>
            {t('sc.registry.clearFilters', { defaultValue: 'Clear filters' })}
          </Button>
        </div>
      )}
    </div>
  )

  return (
    <div className="overflow-hidden rounded-md border border-surface-border bg-surface-card">
      <FilterBar
        left={(
          <>
            <div className="relative w-full sm:max-w-sm">
              <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
              <Input
                type="search"
                aria-label={t('common.search', { defaultValue: 'Search' })}
                value={searchInput}
                onChange={(event) => setSearchInput(event.target.value)}
                placeholder={t('sc.registry.searchDependencies', {
                  defaultValue: 'Search caller, callee, event, interface...',
                })}
                className="pl-9"
              />
            </div>
            <div className="w-full sm:w-48">
              <Select
                aria-label={t('sc.registry.filterByType', { defaultValue: 'Dependency type' })}
                value={typeFilter}
                onChange={setTypeFilter}
                options={typeOptions}
              />
            </div>
            {isFiltering && (
              <Button size="sm" variant="ghost" onClick={resetFilters}>
                <X className="h-3.5 w-3.5" aria-hidden="true" />
                {t('sc.registry.clearFilters', { defaultValue: 'Clear filters' })}
              </Button>
            )}
          </>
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

      {isFiltering && filteredResult?.truncated && (
        <div role="status" className="border-b border-surface-border bg-status-warning-bg px-5 py-3 text-xs text-status-warning">
          {t('sc.registry.dependencies.truncatedWarning', {
            defaultValue: 'Not all pages could be loaded; filtered results and total may be incomplete.',
          })}
        </div>
      )}

      {activeQuery.isLoading ? (
        <div className="p-5"><PageState state="loading" compact /></div>
      ) : activeQuery.isError ? (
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
          rowKey={(row: DepItem) =>
            `${row.type || 'sync'}-${row.caller || row.subscriber || ''}-${row.callee || row.event || ''}-${row.interface || ''}-${row.timeout || ''}`
          }
          loading={activeQuery.isFetching}
          empty={emptyNode}
          caption={t('sc.dependencyEntries', { defaultValue: 'Dependency Entries' })}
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
