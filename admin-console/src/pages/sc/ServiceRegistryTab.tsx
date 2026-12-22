import { useEffect, useState, type KeyboardEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, Navigate, useNavigate, useSearchParams } from 'react-router-dom'
import {
  ArrowRightLeft,
  FileText,
  GitBranch,
  Map as MapIcon,
  Server,
} from 'lucide-react'
import { confirmDialog } from '@/utils/confirm'
import { useDirtyHistoryGuard } from '@/hooks/useDirtyHistoryGuard'
import ServicesTab from './service-registry/ServicesTab'
import DependenciesTab from './service-registry/DependenciesTab'
import ServiceTopologyTab from './service-registry/ServiceTopologyTab'
import YamlTab from './service-registry/YamlTab'
import ServiceDetailDrawer from './service-registry/ServiceDetailDrawer'

const VALID_TABS = ['services', 'topology', 'dependencies', 'yaml'] as const
type RegistryTab = (typeof VALID_TABS)[number]

export default function ServiceRegistryTab() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [searchParams, setSearchParams] = useSearchParams()
  const rawTab = searchParams.get('tab') || ''
  const isLegacySagaTab = rawTab === 'saga'
  const activeTab: RegistryTab = VALID_TABS.includes(rawTab as RegistryTab)
    ? (rawTab as RegistryTab)
    : 'services'

  const [detailService, setDetailService] = useState<string | null>(null)
  const [yamlDirty, setYamlDirty] = useState(false)
  useDirtyHistoryGuard(activeTab === 'yaml' && yamlDirty, (target) => {
    setYamlDirty(false)
    navigate(target)
  })

  // Normalize missing/unknown tab values without dropping unrelated query parameters.
  useEffect(() => {
    if (rawTab === 'saga' || rawTab === activeTab) return
    const next = new URLSearchParams(searchParams)
    next.set('tab', activeTab)
    setSearchParams(next, { replace: true })
  }, [rawTab, activeTab, searchParams, setSearchParams])

  // Leaving the YAML tab (including browser back/forward) clears stale dirty state.
  useEffect(() => {
    if (activeTab !== 'yaml') setYamlDirty(false)
  }, [activeTab])

  // Guard the YAML draft when leaving through an in-app link.
  useEffect(() => {
    if (activeTab !== 'yaml' || !yamlDirty) return
    const handleClick = (event: MouseEvent) => {
      if (
        event.defaultPrevented ||
        event.button !== 0 ||
        event.metaKey ||
        event.ctrlKey ||
        event.shiftKey ||
        event.altKey
      ) {
        return
      }
      const target = event.target as Element | null
      const anchor = target?.closest?.('a[href]') as HTMLAnchorElement | null
      if (!anchor) return
      const href = anchor.getAttribute('href') || ''
      if (!href.startsWith('/') || href.startsWith('//') || anchor.target === '_blank' || anchor.hasAttribute('download')) return
      event.preventDefault()
      event.stopPropagation()
      confirmDialog({
        title: t('sc.registry.yaml.unsavedTitle', { defaultValue: 'Unsaved changes' }),
        content: t('sc.registry.yaml.unsavedContent', {
          defaultValue: 'The YAML editor has unsaved changes. Leave without saving?',
        }),
        okText: t('sc.registry.yaml.discard', { defaultValue: 'Discard changes' }),
        cancelText: t('sc.registry.yaml.keepEditing', { defaultValue: 'Keep editing' }),
        okButtonProps: { danger: true },
        onOk: () => {
          setYamlDirty(false)
          navigate(href)
        },
      })
    }
    document.addEventListener('click', handleClick, true)
    return () => document.removeEventListener('click', handleClick, true)
  }, [activeTab, yamlDirty, navigate, t])

  if (isLegacySagaTab) {
    return <Navigate to="/sc/saga-management" replace />
  }

  const setTab = (tab: RegistryTab) => {
    const next = new URLSearchParams(searchParams)
    next.set('tab', tab)
    setSearchParams(next)
  }

  const handleTabSelect = (tab: RegistryTab): boolean => {
    if (tab === activeTab) return true
    if (activeTab === 'yaml' && yamlDirty) {
      confirmDialog({
        title: t('sc.registry.yaml.unsavedTitle', { defaultValue: 'Unsaved changes' }),
        content: t('sc.registry.yaml.unsavedContent', {
          defaultValue: 'The YAML editor has unsaved changes. Leave without saving?',
        }),
        okText: t('sc.registry.yaml.discard', { defaultValue: 'Discard changes' }),
        cancelText: t('sc.registry.yaml.keepEditing', { defaultValue: 'Keep editing' }),
        okButtonProps: { danger: true },
        onOk: () => {
          setYamlDirty(false)
          setTab(tab)
        },
      })
      return false
    }
    setTab(tab)
    return true
  }

  const tabs: Array<{ key: RegistryTab; label: string; icon: typeof Server }> = [
    {
      key: 'services',
      label: t('sc.registry.tabs.services', { defaultValue: 'Services' }),
      icon: Server,
    },
    {
      key: 'topology',
      label: t('sc.registry.tabs.topology', { defaultValue: 'Topology' }),
      icon: MapIcon,
    },
    {
      key: 'dependencies',
      label: t('sc.dependencies', { defaultValue: 'Dependencies' }),
      icon: ArrowRightLeft,
    },
    {
      key: 'yaml',
      label: t('sc.registry.tabs.yaml', { defaultValue: 'YAML' }),
      icon: FileText,
    },
  ]

  const handleTabKeyDown = (event: KeyboardEvent<HTMLButtonElement>, index: number) => {
    let nextIndex: number | null = null
    if (event.key === 'ArrowRight') nextIndex = (index + 1) % tabs.length
    else if (event.key === 'ArrowLeft') nextIndex = (index - 1 + tabs.length) % tabs.length
    else if (event.key === 'Home') nextIndex = 0
    else if (event.key === 'End') nextIndex = tabs.length - 1
    if (nextIndex === null) return
    event.preventDefault()
    const nextTab = tabs[nextIndex]
    const switched = handleTabSelect(nextTab.key)
    if (switched) {
      window.setTimeout(() => {
        document.getElementById(`sc-registry-tab-${nextTab.key}`)?.focus()
      }, 0)
    }
  }

  return (
    <div className="min-w-0 space-y-4">
      <div className="flex min-w-0 flex-wrap items-end justify-between gap-2 border-b border-surface-border">
        <div
          role="tablist"
          aria-label={t('sc.registry.tabs.label', { defaultValue: 'Service registry sections' })}
          className="flex min-w-0 max-w-full flex-wrap gap-1"
        >
          {tabs.map((tab, index) => {
            const Icon = tab.icon
            const selected = activeTab === tab.key
            return (
              <button
                key={tab.key}
                id={`sc-registry-tab-${tab.key}`}
                type="button"
                role="tab"
                aria-selected={selected}
                aria-controls={`sc-registry-panel-${tab.key}`}
                tabIndex={selected ? 0 : -1}
                data-registry-tab
                onClick={() => handleTabSelect(tab.key)}
                onKeyDown={(event) => handleTabKeyDown(event, index)}
                className={`-mb-px inline-flex min-h-[44px] shrink-0 items-center gap-1.5 whitespace-nowrap border-b-2 px-4 py-2.5 text-sm font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
                  selected
                    ? 'border-primary-700 font-semibold text-surface-ink'
                    : 'border-transparent text-surface-secondary hover:text-surface-ink'
                }`}
              >
                <Icon className="w-4 h-4 shrink-0" aria-hidden="true" />
                {tab.label}
              </button>
            )
          })}
        </div>
        <Link
          to="/sc/saga-management"
          className="mb-1 inline-flex min-h-[36px] shrink-0 items-center gap-1.5 whitespace-nowrap rounded-md border border-surface-border bg-surface-card px-3 py-1.5 text-xs font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 sm:text-sm"
        >
          <GitBranch className="w-4 h-4 shrink-0" aria-hidden="true" />
          {t('menu.sagaManagement', { defaultValue: 'Saga management' })}
        </Link>
      </div>

      <div
        id={`sc-registry-panel-${activeTab}`}
        role="tabpanel"
        aria-labelledby={`sc-registry-tab-${activeTab}`}
        className="min-w-0"
      >
        {activeTab === 'services' && <ServicesTab onOpenService={setDetailService} />}
        {activeTab === 'topology' && <ServiceTopologyTab onOpenService={setDetailService} />}
        {activeTab === 'dependencies' && <DependenciesTab onOpenService={setDetailService} />}
        {activeTab === 'yaml' && <YamlTab onDirtyChange={setYamlDirty} />}
      </div>

      <ServiceDetailDrawer
        serviceName={detailService}
        onClose={() => setDetailService(null)}
        onSelectService={setDetailService}
      />
    </div>
  )
}
