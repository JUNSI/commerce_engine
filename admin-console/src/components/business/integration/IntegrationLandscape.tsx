import { useState, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { Search, LayoutGrid, GitBranch } from 'lucide-react'
import Input from '@/components/ui/Input'
import IntegrationCard, { type IntegrationCardProps } from './IntegrationCard'
import IntegrationDetailDrawer from './IntegrationDetailDrawer'
import EmptyState from '@/components/EmptyState'

interface IntegrationLandscapeProps {
  integrations: IntegrationCardProps[]
  onSwitchOver?: (connectorId: string) => void
  switchingId?: string | null
}

export default function IntegrationLandscape({
  integrations,
  onSwitchOver,
  switchingId,
}: IntegrationLandscapeProps) {
  const { t } = useTranslation()
  const [viewMode, setViewMode] = useState<'grid' | 'topology'>('grid')
  const [filterType, setFilterType] = useState<string>('all')
  const [search, setSearch] = useState('')
  const [selectedId, setSelectedId] = useState<string | null>(null)

  const filtered = useMemo(() => {
    return integrations.filter((item) => {
      const matchesType = filterType === 'all' || item.type === filterType
      const matchesSearch = item.name.toLowerCase().includes(search.toLowerCase())
      return matchesType && matchesSearch
    })
  }, [integrations, filterType, search])

  const selected = integrations.find(i => i.id === selectedId) || null

  const typeFilters = [
    { key: 'all', label: t('common.all') },
    { key: 'oms', label: 'OMS' },
    { key: 'payment', label: t('integration.types.payment') },
    { key: 'logistics', label: t('integration.types.logistics') },
    { key: 'sap', label: 'SAP' },
    { key: 'channel', label: t('integration.types.channel') },
    { key: 'crm', label: 'CRM' },
  ]

  return (
    <div className="space-y-4">
      <div className="flex flex-col sm:flex-row items-start sm:items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          {typeFilters.map((f) => (
            <button
              key={f.key}
              onClick={() => setFilterType(f.key)}
              className={`px-2.5 py-1 rounded-md text-xs font-medium transition-colors ${
                filterType === f.key
                  ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-200'
                  : 'text-surface-muted hover:bg-slate-50 dark:hover:bg-slate-800'
              }`}
            >
              {f.label}
            </button>
          ))}
        </div>

        <div className="flex items-center gap-2 w-full sm:w-auto">
          <div className="relative flex-1 sm:w-56">
            <Search className="absolute left-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-surface-muted" />
            <Input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={t('common.search')}
              className="pl-9"
            />
          </div>
          <div className="flex items-center border border-surface-border dark:border-slate-700 rounded-lg overflow-hidden">
            <button
              onClick={() => setViewMode('grid')}
              className={`p-2 transition-colors ${viewMode === 'grid' ? 'bg-slate-100 dark:bg-slate-800' : 'hover:bg-slate-50 dark:hover:bg-slate-800'}`}
              aria-label={t('integration.gridView')}
            >
              <LayoutGrid className="w-4 h-4" />
            </button>
            <button
              onClick={() => setViewMode('topology')}
              className={`p-2 transition-colors ${viewMode === 'topology' ? 'bg-slate-100 dark:bg-slate-800' : 'hover:bg-slate-50 dark:hover:bg-slate-800'}`}
              aria-label={t('integration.topologyView')}
            >
              <GitBranch className="w-4 h-4" />
            </button>
          </div>
        </div>
      </div>

      {filtered.length === 0 ? (
        <EmptyState variant="empty" title={t('integration.noIntegrations')} />
      ) : viewMode === 'grid' ? (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-4">
          {filtered.map((item) => (
            <IntegrationCard
              key={item.id}
              {...item}
              onViewDetail={() => setSelectedId(item.id)}
              onSwitchOver={item.type === 'oms' && switchingId !== item.id
                ? () => onSwitchOver?.(item.id)
                : undefined}
            />
          ))}
        </div>
      ) : (
        <div className="rounded-xl border border-surface-border dark:border-slate-700 bg-white dark:bg-slate-900 p-5">
          <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-4 gap-4">
            {['oms', 'payment', 'logistics', 'sap', 'crm', 'channel'].map((type) => {
              const items = filtered.filter((item) => item.type === type)
              if (items.length === 0) return null
              const labelKey = `integration.types.${type}`
              const label = t(labelKey)
              return (
                <div key={type} className="rounded-lg bg-surface-page dark:bg-slate-800/60 p-3">
                  <div className="text-[11px] font-semibold uppercase tracking-wide text-surface-muted mb-2">
                    {label === labelKey ? type.toUpperCase() : label}
                  </div>
                  <div className="space-y-2">
                    {items.map((item) => (
                      <button
                        key={item.id}
                        type="button"
                        onClick={() => setSelectedId(item.id)}
                        className="w-full text-left rounded-lg border border-surface-border dark:border-slate-700 bg-white dark:bg-slate-900 px-3 py-2 hover:border-primary-300"
                      >
                        <div className="text-xs font-medium text-surface-ink dark:text-slate-100 flex items-center justify-between gap-2">
                          <span className="truncate">{item.name}</span>
                          <span className={`w-1.5 h-1.5 rounded-full flex-shrink-0 ${
                            item.status === 'healthy' ? 'bg-status-success' : item.status === 'disabled' ? 'bg-slate-400' : 'bg-status-warning'
                          }`} />
                        </div>
                        <div className="text-[10px] text-surface-muted mt-0.5">
                          v{item.version} · {t(`integration.${item.status}`)}
                        </div>
                      </button>
                    ))}
                  </div>
                </div>
              )
            })}
          </div>
        </div>
      )}

      <IntegrationDetailDrawer
        integration={selected}
        open={!!selectedId}
        onClose={() => setSelectedId(null)}
      />
    </div>
  )
}
