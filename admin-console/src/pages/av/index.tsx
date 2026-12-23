import { useTranslation } from 'react-i18next'
import { Navigate, Link, useLocation } from 'react-router-dom'
import PageHeader from '@/components/PageHeader'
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
  titleKey: string
}

interface ViewGroup {
  key: ViewGroupKey
  tabs: ViewTab[]
}

const BASE_GROUPS: ViewGroup[] = [
  {
    key: 'troubleshooting',
    tabs: [
      { key: 'waterfall', labelKey: 'menu.avWaterfall', defaultLabel: 'Trace Waterfall', titleKey: 'av.waterfallTitle' },
      { key: 'replay', labelKey: 'menu.avReplay', defaultLabel: 'Transaction Replay', titleKey: 'av.replayTitle' },
      { key: 'reconciliation', labelKey: 'menu.avReconciliation', defaultLabel: 'Reconciliation', titleKey: 'av.reconciliationTitle' },
    ],
  },
  {
    key: 'posture',
    tabs: [
      { key: 'graph', labelKey: 'menu.avGraph', defaultLabel: 'Topology', titleKey: 'av.graphTitle' },
      { key: 'adapters', labelKey: 'menu.avAdapters', defaultLabel: 'Adapter Observability', titleKey: 'av.adaptersTitle' },
      { key: 'mttr', labelKey: 'menu.avMttr', defaultLabel: 'MTTR', titleKey: 'av.mttrTitle' },
    ],
  },
  {
    key: 'lab',
    tabs: [
      { key: 'degradation', labelKey: 'menu.avDegradation', defaultLabel: 'Degradation', titleKey: 'av.degradationTitle' },
      { key: 'chaos', labelKey: 'menu.avChaos', defaultLabel: 'Chaos', titleKey: 'av.chaosTitle' },
      { key: 'saga', labelKey: 'menu.avSaga', defaultLabel: 'Saga', titleKey: 'av.sagaTitle' },
      { key: 'scripts', labelKey: 'menu.avScripts', defaultLabel: 'Scripts', titleKey: 'av.scriptsTitle' },
      { key: 'theater', labelKey: 'menu.avTheater', defaultLabel: 'Theater', titleKey: 'av.theaterTitle' },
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
const VIEW_TABS = GROUPS.flatMap((group) => group.tabs)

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
  const activeView = VIEW_TABS.find((tab) => tab.key === activeTab)
  const pageTitle = activeView
    ? t(activeView.titleKey, { defaultValue: activeView.defaultLabel })
    : t('menu.avCenter', { defaultValue: 'Observability' })

  return (
    <div className="space-y-5 sm:space-y-6 min-w-0">
      <PageHeader
        eyebrow={t('menu.operations')}
        title={pageTitle}
      />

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
                  defaultValue: 'View "{{view}}" is currently disabled by feature flag. Choose an enabled view from the navigation or open Transaction Trace.',
                })
              : t('av.unknownViewDesc', {
                  view: activeTab,
                  defaultValue: 'No observability view exists for "{{view}}". Choose a view from the navigation or open Transaction Trace.',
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
        <div className="min-w-0">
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
