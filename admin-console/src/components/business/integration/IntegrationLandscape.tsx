import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Layers, LayoutGrid, Search } from 'lucide-react'
import Input from '@/components/ui/Input'
import NativeSelect from '@/components/ui/NativeSelect'
import Button from '@/components/ui/Button'
import EmptyState from '@/components/EmptyState'
import IntegrationCard from './IntegrationCard'
import { isSwitchEligible, type IntegrationConnector } from './integrationUtils'

interface IntegrationLandscapeProps {
  integrations: IntegrationConnector[]
  onViewDetail: (connectorId: string) => void
  onSwitchOver?: (connectorId: string) => void
  switchingId?: string | null
  canSwitchPermission?: boolean
  isGroup?: boolean
  allowSwitch?: boolean
  defaultView?: 'grid' | 'grouped'
  initialType?: string
  showFilters?: boolean
}

const TYPE_ORDER = ['oms', 'payment', 'logistics', 'sap', 'crm', 'channel']

const TYPE_ALIASES: Record<string, string> = {
  pay: 'payment',
  payment: 'payment',
  logi: 'logistics',
  logistics: 'logistics',
  oms: 'oms',
  sap: 'sap',
  crm: 'crm',
  channel: 'channel',
}

function normalizeTypeFilter(value?: string): string {
  if (!value) return 'all'
  const lower = value.toLowerCase()
  return TYPE_ALIASES[lower] || lower
}

export default function IntegrationLandscape({
  integrations,
  onViewDetail,
  onSwitchOver,
  switchingId = null,
  canSwitchPermission = false,
  isGroup = false,
  allowSwitch = true,
  defaultView = 'grid',
  initialType,
  showFilters = true,
}: IntegrationLandscapeProps) {
  const { t } = useTranslation()
  const [viewMode, setViewMode] = useState<'grid' | 'grouped'>(defaultView)
  const [filterType, setFilterType] = useState<string>(() => normalizeTypeFilter(initialType))
  const [search, setSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('all')
  const [boundFilter, setBoundFilter] = useState('all')
  const [authorizationFilter, setAuthorizationFilter] = useState('all')
  const [switchFilter, setSwitchFilter] = useState('all')
  const [sourceFilter, setSourceFilter] = useState('all')
  const [environmentFilter, setEnvironmentFilter] = useState('all')

  useEffect(() => {
    setFilterType(normalizeTypeFilter(initialType))
  }, [initialType])

  const typeLabel = (type: string) =>
    t(`integration.types.${type}`, { defaultValue: type.toUpperCase() })

  const typeKeys = useMemo(() => {
    const present = new Set(integrations.map((item) => item.type || 'unknown'))
    const known = TYPE_ORDER.filter((key) => present.has(key))
    const extra = Array.from(present)
      .filter((key) => !TYPE_ORDER.includes(key))
      .sort((a, b) => a.localeCompare(b))
    return [...known, ...extra]
  }, [integrations])

  const environments = useMemo(
    () => Array.from(new Set(integrations.map((item) => item.environment).filter(Boolean))) as string[],
    [integrations],
  )

  const counts = useMemo(() => {
    const map: Record<string, number> = { all: integrations.length }
    for (const item of integrations) {
      const key = item.type || 'unknown'
      map[key] = (map[key] || 0) + 1
    }
    return map
  }, [integrations])

  const filtered = useMemo(() => {
    const query = search.trim().toLowerCase()
    const orderIndex = (type: string) => {
      const index = TYPE_ORDER.indexOf(type)
      return index === -1 ? TYPE_ORDER.length : index
    }
    return integrations
      .filter((item) => {
        const matchesType = filterType === 'all' || item.type === filterType
        if (!matchesType) return false
        if (statusFilter !== 'all') {
          const status = String(item.status || '').toLowerCase()
          if (statusFilter === 'healthy' && !(item.probed === true && status === 'healthy')) return false
          if (statusFilter === 'unprobed' && (item.probed === true || status === 'disabled')) return false
          if (statusFilter === 'unhealthy' && !(item.probed === true && ['unhealthy', 'down', 'error', 'degraded'].includes(status))) return false
          if (['disabled', 'degraded'].includes(statusFilter) && status !== statusFilter) return false
        }
        if (boundFilter !== 'all' && Boolean(item.bound) !== (boundFilter === 'bound')) return false
        if (authorizationFilter !== 'all' && !isGroup) {
          const applicable = item.authorizationApplicable !== false
          if (!applicable) return false
          if (Boolean(item.authorized) !== (authorizationFilter === 'authorized')) return false
        }
        if (switchFilter !== 'all' && Boolean(item.switchable) !== (switchFilter === 'switchable')) return false
        if (sourceFilter !== 'all') {
          const simulated = item.simulated === true || String(item.source || '').toUpperCase().includes('SIMULATOR')
          if (sourceFilter === 'simulated' && !simulated) return false
          if (sourceFilter === 'live' && simulated) return false
        }
        if (environmentFilter !== 'all' && String(item.environment || '') !== environmentFilter) return false
        if (!query) return true
        return [
          item.name,
          item.id,
          item.type,
          item.description,
          item.owner,
          item.source,
          item.provider,
          item.mappingProfile,
          item.instanceId,
          item.environment,
        ]
          .filter(Boolean)
          .some((value) => String(value).toLowerCase().includes(query))
      })
      .sort((a, b) => {
        const diff = orderIndex(a.type) - orderIndex(b.type)
        if (diff !== 0) return diff
        return a.name.localeCompare(b.name)
      })
  }, [
    integrations,
    filterType,
    search,
    statusFilter,
    boundFilter,
    authorizationFilter,
    switchFilter,
    sourceFilter,
    environmentFilter,
    isGroup,
  ])

  const grouped = useMemo(() => {
    const groups = new Map<string, IntegrationConnector[]>()
    for (const item of filtered) {
      const key = item.type || 'unknown'
      if (!groups.has(key)) groups.set(key, [])
      groups.get(key)!.push(item)
    }
    return Array.from(groups.entries())
  }, [filtered])

  const clearFilters = () => {
    setFilterType('all')
    setSearch('')
    setStatusFilter('all')
    setBoundFilter('all')
    setAuthorizationFilter('all')
    setSwitchFilter('all')
    setSourceFilter('all')
    setEnvironmentFilter('all')
  }

  const renderCard = (item: IntegrationConnector) => {
    const eligible =
      allowSwitch &&
      !!onSwitchOver &&
      isSwitchEligible(item, { isGroup, canSwitchPermission })
    return (
      <IntegrationCard
        key={item.id}
        connector={item}
        isGroup={isGroup}
        onViewDetail={() => onViewDetail(item.id)}
        canSwitch={eligible}
        onSwitchOver={eligible ? () => onSwitchOver?.(item.id) : undefined}
        switching={switchingId === item.id}
        switchDisabled={switchingId !== null && switchingId !== item.id}
      />
    )
  }

  const filterKeys = ['all', ...typeKeys]

  return (
    <div className="space-y-4">
      <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
        <div className="flex flex-wrap items-center gap-2" role="group" aria-label={t('integration.typeFilter', { defaultValue: 'Filter by type' })}>
          {filterKeys.map((key) => {
            const active = filterType === key
            const label = key === 'all' ? t('common.all') : typeLabel(key)
            const count = counts[key] ?? 0
            return (
              <button
                key={key}
                type="button"
                aria-pressed={active}
                onClick={() => setFilterType(key)}
                className={`inline-flex min-h-[40px] items-center gap-1.5 whitespace-nowrap rounded-md border px-3 py-1.5 text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
                  active
                    ? 'border-primary-500 bg-primary-700 text-white'
                    : 'border-surface-border bg-surface-card text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
                }`}
              >
                <span>{label}</span>
                <span
                  className={`rounded-full px-1.5 py-0.5 text-xs tabular-nums ${
                    active ? 'bg-primary-800 text-white' : 'bg-surface-subtle text-surface-muted'
                  }`}
                >
                  {count}
                </span>
              </button>
            )
          })}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <div className="relative min-w-[180px] flex-1 sm:w-64 sm:flex-none">
            <Search
              className="absolute left-2.5 top-1/2 z-10 h-4 w-4 -translate-y-1/2 text-surface-muted"
              aria-hidden="true"
            />
            <Input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={t('integration.searchPlaceholder', { defaultValue: 'Search name, ID, type, description…' })}
              aria-label={t('integration.searchPlaceholder', { defaultValue: 'Search name, ID, type, description…' })}
              className="pl-9"
            />
          </div>
          <div
            className="flex items-center overflow-hidden rounded-md border border-surface-border bg-surface-card"
            role="group"
            aria-label={t('integration.viewMode', { defaultValue: 'View mode' })}
          >
            <button
              type="button"
              onClick={() => setViewMode('grid')}
              aria-pressed={viewMode === 'grid'}
              aria-label={t('integration.gridView')}
              title={t('integration.gridView')}
              className={`inline-flex h-10 w-10 items-center justify-center transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info/50 ${
                viewMode === 'grid'
                  ? 'bg-primary-700 text-white'
                  : 'text-surface-secondary hover:bg-surface-subtle'
              }`}
            >
              <LayoutGrid className="h-4 w-4" aria-hidden="true" />
            </button>
            <button
              type="button"
              onClick={() => setViewMode('grouped')}
              aria-pressed={viewMode === 'grouped'}
              aria-label={t('integration.groupedView', { defaultValue: 'Grouped by Type' })}
              title={t('integration.groupedView', { defaultValue: 'Grouped by Type' })}
              className={`inline-flex h-10 w-10 items-center justify-center transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info/50 ${
                viewMode === 'grouped'
                  ? 'bg-primary-700 text-white'
                  : 'text-surface-secondary hover:bg-surface-subtle'
              }`}
            >
              <Layers className="h-4 w-4" aria-hidden="true" />
            </button>
          </div>
        </div>
      </div>

      {showFilters && (
        <div
          className="grid grid-cols-1 gap-2 rounded-md border border-surface-border bg-surface-card p-3 sm:grid-cols-2 lg:grid-cols-5"
          aria-label={t('integration.advancedFilters', { defaultValue: 'Advanced connector filters' })}
        >
          <NativeSelect
            id="ic-filter-health"
            aria-label={t('integration.healthStatus')}
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
            className="w-full"
          >
            <option value="all">{t('integration.filterAllHealth', { defaultValue: 'All health states' })}</option>
            <option value="healthy">{t('integration.healthy')}</option>
            <option value="unprobed">{t('integration.healthUnprobed')}</option>
            <option value="unhealthy">{t('integration.unhealthy')}</option>
            <option value="disabled">{t('integration.disabled')}</option>
          </NativeSelect>
          <NativeSelect
            id="ic-filter-bound"
            aria-label={t('integration.bound')}
            value={boundFilter}
            onChange={(e) => setBoundFilter(e.target.value)}
            className="w-full"
          >
            <option value="all">{t('integration.filterAllBindings', { defaultValue: 'All binding states' })}</option>
            <option value="bound">{t('integration.bound')}</option>
            <option value="unbound">{t('integration.unbound', { defaultValue: 'Unbound' })}</option>
          </NativeSelect>
          {!isGroup && (
            <NativeSelect
              id="ic-filter-authorization"
              aria-label={t('integration.authorization')}
              value={authorizationFilter}
              onChange={(e) => setAuthorizationFilter(e.target.value)}
              className="w-full"
            >
              <option value="all">{t('integration.filterAllAuthorization', { defaultValue: 'All authorization states' })}</option>
              <option value="authorized">{t('workspace.authorized')}</option>
              <option value="unauthorized">{t('integration.unauthorized')}</option>
            </NativeSelect>
          )}
          <NativeSelect
            id="ic-filter-switchable"
            aria-label={t('integration.switchable')}
            value={switchFilter}
            onChange={(e) => setSwitchFilter(e.target.value)}
            className="w-full"
          >
            <option value="all">{t('integration.filterAllSwitchability', { defaultValue: 'All switchability' })}</option>
            <option value="switchable">{t('integration.switchable')}</option>
            <option value="fixed">{t('integration.notSwitchable', { defaultValue: 'Not switchable' })}</option>
          </NativeSelect>
          <NativeSelect
            id="ic-filter-source"
            aria-label={t('integration.source')}
            value={sourceFilter}
            onChange={(e) => setSourceFilter(e.target.value)}
            className="w-full"
          >
            <option value="all">{t('integration.filterAllSources', { defaultValue: 'All sources' })}</option>
            <option value="simulated">{t('integration.simulated')}</option>
            <option value="live">{t('integration.live')}</option>
          </NativeSelect>
          {environments.length > 0 && (
            <NativeSelect
              id="ic-filter-environment"
              aria-label={t('integration.environment')}
              value={environmentFilter}
              onChange={(e) => setEnvironmentFilter(e.target.value)}
              className="w-full"
            >
              <option value="all">{t('integration.filterAllEnvironments', { defaultValue: 'All environments' })}</option>
              {environments.map((env) => (
                <option key={env} value={env}>{env}</option>
              ))}
            </NativeSelect>
          )}
        </div>
      )}

      {integrations.length === 0 ? (
        <EmptyState variant="empty" title={t('integration.noIntegrations')} />
      ) : filtered.length === 0 ? (
        <div className="rounded-md border border-surface-border bg-surface-card px-4 py-6">
          <EmptyState
            variant="empty"
            compact
            title={t('integration.noMatchingConnectors', { defaultValue: 'No matching connectors' })}
            description={t('integration.noMatchingConnectorsDesc', {
              defaultValue: 'Adjust the type filter or search keyword to see available connectors.',
            })}
          />
          <div className="flex justify-center">
            <Button type="button" size="md" variant="secondary" onClick={clearFilters}>
              {t('integration.clearFilters', { defaultValue: 'Clear Filters' })}
            </Button>
          </div>
        </div>
      ) : viewMode === 'grid' ? (
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
          {filtered.map(renderCard)}
        </div>
      ) : (
        <div className="space-y-4">
          {grouped.map(([type, items]) => (
            <section
              key={type}
              aria-labelledby={`ic-group-${type}`}
              className="rounded-md border border-surface-border bg-surface-page p-3 sm:p-4"
            >
              <div className="mb-3 flex flex-wrap items-center gap-2">
                <h3 id={`ic-group-${type}`} className="text-sm font-semibold text-surface-ink">
                  {typeLabel(type)}
                </h3>
                <span className="rounded-full bg-surface-subtle px-2 py-0.5 text-xs tabular-nums text-surface-muted">
                  {items.length}
                </span>
                <span className="text-xs text-surface-muted">
                  {t('integration.groupedDirectoryHint', {
                    defaultValue: 'Grouped directory by connector type (not a live dependency topology)',
                  })}
                </span>
              </div>
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
                {items.map(renderCard)}
              </div>
            </section>
          ))}
        </div>
      )}
    </div>
  )
}
