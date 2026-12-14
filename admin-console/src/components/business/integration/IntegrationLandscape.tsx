import { useState, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { Search, LayoutGrid, GitBranch } from 'lucide-react'
import Input from '@/components/ui/Input'
import IntegrationCard, { type IntegrationCardProps } from './IntegrationCard'
import IntegrationDetailDrawer from './IntegrationDetailDrawer'
import EmptyState from '@/components/EmptyState'

interface IntegrationLandscapeProps {
  integrations: IntegrationCardProps[]
  onSwitchOver?: (fromId: string, toId: string) => void
}

export default function IntegrationLandscape({
  integrations,
  onSwitchOver,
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
    { key: 'all', label: 'All' },
    { key: 'oms', label: 'OMS' },
    { key: 'payment', label: 'Pay' },
    { key: 'logistics', label: 'Logi' },
    { key: 'sap', label: 'SAP' },
    { key: 'channel', label: 'Channel' },
    { key: 'crm', label: 'CRM' },
  ]

  return (
    <div className="space-y-4">
      {/* Toolbar */}
      <div className="flex flex-col sm:flex-row items-start sm:items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          {typeFilters.map((f) => (
            <button
              key={f.key}
              onClick={() => setFilterType(f.key)}
              className={`px-2.5 py-1 rounded-md text-xs font-medium transition-colors ${
                filterType === f.key
                  ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-400'
                  : 'text-slate-600 dark:text-slate-400 hover:bg-slate-50 dark:hover:bg-slate-800'
              }`}
            >
              {f.label}
            </button>
          ))}
        </div>

        <div className="flex items-center gap-2 w-full sm:w-auto">
          <div className="relative flex-1 sm:w-56">
            <Search className="absolute left-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-slate-400" />
            <Input
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={t('common.search')}
              className="pl-9"
            />
          </div>
          <div className="flex items-center border border-slate-200 dark:border-slate-700 rounded-lg overflow-hidden">
            <button
              onClick={() => setViewMode('grid')}
              className={`p-2 transition-colors ${viewMode === 'grid' ? 'bg-slate-100 dark:bg-slate-800' : 'hover:bg-slate-50 dark:hover:bg-slate-800'}`}
              aria-label="Grid view"
            >
              <LayoutGrid className="w-4 h-4" />
            </button>
            <button
              onClick={() => setViewMode('topology')}
              className={`p-2 transition-colors ${viewMode === 'topology' ? 'bg-slate-100 dark:bg-slate-800' : 'hover:bg-slate-50 dark:hover:bg-slate-800'}`}
              aria-label="Topology view"
            >
              <GitBranch className="w-4 h-4" />
            </button>
          </div>
        </div>
      </div>

      {/* Content */}
      {filtered.length === 0 ? (
        <EmptyState variant="empty" title="No integrations found" />
      ) : viewMode === 'grid' ? (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-4">
          {filtered.map((item) => (
            <IntegrationCard
              key={item.id}
              {...item}
              onViewDetail={() => setSelectedId(item.id)}
              onSwitchOver={() => onSwitchOver?.(item.id, item.id)}
            />
          ))}
        </div>
      ) : (
        <div className="bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl p-8 text-center">
          <GitBranch className="w-12 h-12 text-slate-300 mx-auto mb-3" />
          <p className="text-sm text-slate-500">Topology view coming soon</p>
        </div>
      )}

      {/* Detail Drawer */}
      <IntegrationDetailDrawer
        integration={selected}
        open={!!selectedId}
        onClose={() => setSelectedId(null)}
      />
    </div>
  )
}
