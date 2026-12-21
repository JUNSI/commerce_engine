import type { KeyboardEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Navigate, Link, useLocation } from 'react-router-dom'
import { Activity, Gauge, ArrowUpRight } from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import Tag from '@/components/ui/Tag'
import EmptyState from '@/components/EmptyState'
import WaterfallView from './components/OtelWaterfallView'
import ReplayView from './components/ReplayView'
import ReconciliationDashboard from './components/ReconciliationDashboard'
import GraphView from './components/GraphView'
import MttrReportView from './components/MttrReportView'
import DegradationMatrixView from './components/DegradationMatrixView'
import ChaosDrillView from './components/ChaosDrillView'
import SagaCompensationView from './components/SagaCompensationView'
import AdapterGalleryView from './components/AdapterGalleryView'
import ScriptLibraryView from './components/ScriptLibraryView'
import TheaterView from './components/TheaterView'
import { AV_LAB_ENABLED, AV_MTTR_ENABLED } from '@/config/featureFlags'

type ViewGroupKey = 'troubleshooting' | 'posture' | 'lab'

interface ViewTab {
  key: string
  labelKey: string
  defaultLabel: string
}

interface ViewGroup {
  key: ViewGroupKey
  labelKey: string
  defaultLabel: string
  tabs: ViewTab[]
}

const BASE_GROUPS: ViewGroup[] = [
  {
    key: 'troubleshooting',
    labelKey: 'av.groups.troubleshooting',
    defaultLabel: 'Transaction troubleshooting',
    tabs: [
      { key: 'waterfall', labelKey: 'menu.avWaterfall', defaultLabel: 'Trace Waterfall' },
      { key: 'replay', labelKey: 'menu.avReplay', defaultLabel: 'Transaction Replay' },
      { key: 'reconciliation', labelKey: 'menu.avReconciliation', defaultLabel: 'Reconciliation' },
    ],
  },
  {
    key: 'posture',
    labelKey: 'av.groups.posture',
    defaultLabel: 'Runtime posture',
    tabs: [
      { key: 'graph', labelKey: 'menu.avGraph', defaultLabel: 'Topology' },
      { key: 'adapters', labelKey: 'menu.avAdapters', defaultLabel: 'Adapter Observability' },
      { key: 'mttr', labelKey: 'menu.avMttr', defaultLabel: 'MTTR' },
    ],
  },
  {
    key: 'lab',
    labelKey: 'av.groups.lab',
    defaultLabel: 'Drills & Lab',
    tabs: [
      { key: 'degradation', labelKey: 'menu.avDegradation', defaultLabel: 'Degradation' },
      { key: 'chaos', labelKey: 'menu.avChaos', defaultLabel: 'Chaos' },
      { key: 'saga', labelKey: 'menu.avSaga', defaultLabel: 'Saga' },
      { key: 'scripts', labelKey: 'menu.avScripts', defaultLabel: 'Scripts' },
      { key: 'theater', labelKey: 'menu.avTheater', defaultLabel: 'Theater' },
    ],
  },
]

const GROUPS: ViewGroup[] = BASE_GROUPS
  .map((group) => ({
    ...group,
    tabs: group.tabs.filter((tab) => {
      if (tab.key === 'mttr' && !AV_MTTR_ENABLED) return false
      if (group.key === 'lab' && !AV_LAB_ENABLED) return false
      return true
    }),
  }))
  .filter((group) => group.tabs.length > 0)

const VIEW_KEYS = new Set(GROUPS.flatMap((group) => group.tabs.map((tab) => tab.key)))
const LAB_VIEW_KEYS = new Set(['degradation', 'chaos', 'saga', 'scripts', 'theater'])

function handleTabKeyDown(event: KeyboardEvent<HTMLDivElement>) {
  if (!['ArrowRight', 'ArrowLeft', 'Home', 'End'].includes(event.key)) return
  const links = Array.from(event.currentTarget.querySelectorAll<HTMLAnchorElement>('a[data-av-tab]'))
  if (links.length === 0) return
  const currentIndex = links.indexOf(document.activeElement as HTMLAnchorElement)
  if (currentIndex < 0) return
  event.preventDefault()
  let nextIndex = currentIndex
  if (event.key === 'ArrowRight') nextIndex = (currentIndex + 1) % links.length
  else if (event.key === 'ArrowLeft') nextIndex = (currentIndex - 1 + links.length) % links.length
  else if (event.key === 'Home') nextIndex = 0
  else if (event.key === 'End') nextIndex = links.length - 1
  const next = links[nextIndex]
  next.focus()
  next.scrollIntoView({ block: 'nearest', inline: 'nearest' })
}

export default function AVPage() {
  const { t } = useTranslation()
  const location = useLocation()
  const normalizedPath = location.pathname.replace(/\/+$/, '')
  const segments = normalizedPath.split('/').filter(Boolean)
  const activeTab = segments[0] === 'av' ? (segments[1] || '') : ''

  // Legacy /av/trace is retired; /trace is the single transaction trace entry.
  if (!activeTab || activeTab === 'trace') {
    return <Navigate to="/trace" replace />
  }

  const knownView = VIEW_KEYS.has(activeTab)
  const disabledByFlag = !knownView && ((activeTab === 'mttr' && !AV_MTTR_ENABLED) || (LAB_VIEW_KEYS.has(activeTab) && !AV_LAB_ENABLED))
  const activeGroup = GROUPS.find((group) => group.tabs.some((tab) => tab.key === activeTab))

  return (
    <div className="space-y-5 sm:space-y-6 min-w-0">
      <PageHeader
        icon={<Gauge className="w-5 h-5" aria-hidden="true" />}
        eyebrow={t('menu.operations')}
        title={t('menu.avCenter', { defaultValue: 'Observability' })}
        actions={
          <Link
            to="/trace"
            className="inline-flex items-center justify-center gap-1.5 min-h-[40px] px-3 py-2 rounded-md border border-surface-border bg-surface-card text-sm font-medium text-surface-ink hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
          >
            <Activity className="w-4 h-4" aria-hidden="true" />
            {t('av.openTrace', { defaultValue: 'Open Transaction Trace' })}
            <ArrowUpRight className="w-3.5 h-3.5" aria-hidden="true" />
          </Link>
        }
      />

      <nav
        aria-label={t('av.tabsLabel', { defaultValue: 'Observability views' })}
        className="rounded-md border border-surface-border bg-surface-card p-2 sm:p-3 space-y-2 min-w-0"
      >
        {GROUPS.map((group) => (
          <div key={group.key} className="flex flex-col gap-1 md:flex-row md:items-center md:gap-3 min-w-0">
            <div className="flex items-center gap-2 px-1 md:w-28 md:shrink-0">
              <span className="text-xs font-semibold uppercase tracking-wide text-surface-muted">
                {t(group.labelKey, { defaultValue: group.defaultLabel })}
              </span>
              {group.key === 'lab' && (
                <Tag tone="gold">{t('av.lab.badgeShort', { defaultValue: 'Sample' })}</Tag>
              )}
            </div>
            <div
              role="group"
              aria-label={t(group.labelKey, { defaultValue: group.defaultLabel })}
              onKeyDown={handleTabKeyDown}
              className="flex min-w-0 flex-1 items-center gap-1 overflow-x-auto pb-1 md:flex-wrap md:overflow-visible md:pb-0"
            >
              {group.tabs.map((tab) => {
                const active = activeTab === tab.key
                return (
                  <Link
                    key={tab.key}
                    to={`/av/${tab.key}`}
                    data-av-tab={tab.key}
                    aria-current={active ? 'page' : undefined}
                    className={`inline-flex shrink-0 items-center whitespace-nowrap min-h-[40px] border-b-2 px-3 py-1.5 text-sm font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
                      active
                        ? 'border-primary-700 font-semibold text-surface-ink'
                        : 'border-transparent text-surface-secondary hover:text-surface-ink'
                    }`}
                  >
                    {t(tab.labelKey, { defaultValue: tab.defaultLabel })}
                  </Link>
                )
              })}
            </div>
          </div>
        ))}
      </nav>

      {!knownView ? (
        <div className="rounded-md border border-surface-border bg-surface-card">
          <EmptyState
            variant="empty"
            title={disabledByFlag
              ? t('av.viewDisabledTitle', { defaultValue: 'Observability view is disabled' })
              : t('av.unknownViewTitle', { defaultValue: 'Observability view not found' })}
            description={disabledByFlag
              ? t('av.viewDisabledDesc', {
                  view: activeTab,
                  defaultValue: 'View "{{view}}" is currently disabled by feature flag. Choose an enabled view above or open Transaction Trace.',
                })
              : t('av.unknownViewDesc', {
                  view: activeTab,
                  defaultValue: 'No observability view exists for "{{view}}". Choose a view above or open Transaction Trace.',
                })}
          />
          <div className="flex flex-wrap items-center justify-center gap-3 pb-6">
            <Link
              to="/av/waterfall"
              className="inline-flex items-center min-h-[40px] px-3 py-2 rounded-md border border-surface-border text-sm font-medium text-status-info hover:bg-surface-subtle"
            >
              {t('menu.avWaterfall', { defaultValue: 'Trace Waterfall' })}
            </Link>
            <Link
              to="/trace"
              className="inline-flex items-center min-h-[40px] px-3 py-2 rounded-md border border-surface-border text-sm font-medium text-status-info hover:bg-surface-subtle"
            >
              {t('menu.trace', { defaultValue: 'Transaction Trace' })}
            </Link>
          </div>
        </div>
      ) : (
        <div className="min-w-0" data-av-active-group={activeGroup?.key || ''}>
          {activeTab === 'waterfall' && <WaterfallView />}
          {activeTab === 'replay' && <ReplayView />}
          {activeTab === 'reconciliation' && <ReconciliationDashboard />}
          {activeTab === 'graph' && <GraphView />}
          {activeTab === 'mttr' && <MttrReportView />}
          {activeTab === 'degradation' && <DegradationMatrixView />}
          {activeTab === 'chaos' && <ChaosDrillView />}
          {activeTab === 'saga' && <SagaCompensationView />}
          {activeTab === 'adapters' && <AdapterGalleryView />}
          {activeTab === 'scripts' && <ScriptLibraryView />}
          {activeTab === 'theater' && <TheaterView />}
        </div>
      )}
    </div>
  )
}
