import { useTranslation } from 'react-i18next'
import { useLocation } from 'react-router-dom'
import TraceView from './components/TraceView'
import GraphView from './components/GraphView'
import ReplayView from './components/ReplayView'
import AdapterGalleryView from './components/AdapterGalleryView'
import DegradationMatrixView from './components/DegradationMatrixView'
import TheaterView from './components/TheaterView'
import ScriptLibraryView from './components/ScriptLibraryView'
import OtelWaterfallView from './components/OtelWaterfallView'
import SagaCompensationView from './components/SagaCompensationView'
import ReconciliationDashboard from './components/ReconciliationDashboard'
import ChaosDrillView from './components/ChaosDrillView'
import MttrReportView from './components/MttrReportView'

export default function AVPage() {
  const { t } = useTranslation()
  const location = useLocation()
  const activeTab = location.pathname.split('/').pop() || 'trace'

  const tabs = [
    { key: 'trace', label: t('menu.avTrace') },
    { key: 'otel', label: 'OTel Waterfall' },
    { key: 'saga', label: 'Saga Replay' },
    { key: 'graph', label: t('menu.avGraph') },
    { key: 'replay', label: t('menu.avReplay') },
    { key: 'adapters', label: t('menu.avAdapters') },
    { key: 'degradation', label: t('menu.avDegradation') },
    { key: 'reconciliation', label: 'Reconciliation' },
    { key: 'chaos', label: 'Chaos Drill' },
    { key: 'theater', label: t('menu.avTheater') },
    { key: 'scripts', label: t('menu.avScripts') },
    { key: 'mttr', label: 'MTTR Report' },
  ]

  const tabTitleMap: Record<string, { title: string; subtitle: string }> = {
    trace: { title: t('av.traceTitle'), subtitle: t('av.traceSubtitle') },
    otel: { title: t('av.otelTitle'), subtitle: t('av.otelSubtitle') },
    saga: { title: t('av.sagaTitle'), subtitle: t('av.sagaSubtitle') },
    graph: { title: t('av.graphTitle'), subtitle: t('av.graphSubtitle') },
    replay: { title: t('av.replayTitle'), subtitle: t('av.replaySubtitle') },
    adapters: { title: t('av.adaptersTitle'), subtitle: t('av.adaptersSubtitle') },
    degradation: { title: t('av.degradationTitle'), subtitle: t('av.degradationSubtitle') },
    reconciliation: { title: t('av.reconciliationTitle'), subtitle: t('av.reconciliationSubtitle') },
    chaos: { title: t('av.chaosTitle'), subtitle: t('av.chaosSubtitle') },
    theater: { title: t('av.theaterTitle'), subtitle: t('av.theaterSubtitle') },
    scripts: { title: t('av.scriptsTitle'), subtitle: t('av.scriptsSubtitle') },
    mttr: { title: t('av.mttrTitle'), subtitle: t('av.mttrSubtitle') },
  }
  const currentTitle = tabTitleMap[activeTab] || tabTitleMap.trace

  return (
    <div className="space-y-6">
      <div className="flex items-start justify-between">
        <div>
          <h1 className="text-2xl font-bold text-slate-800">{currentTitle.title}</h1>
          <p className="text-sm text-slate-500 mt-1">{currentTitle.subtitle}</p>
        </div>
        <button
          onClick={() => window.print()}
          className="text-xs text-primary-600 hover:text-primary-700 font-medium border border-primary-200 rounded-md px-3 py-1.5 hover:bg-primary-50"
        >
          Export / Print
        </button>
      </div>

      <div className="border-b border-slate-200">
        <nav className="flex gap-3 flex-wrap">
          {tabs.map(tab => (
            <a
              key={tab.key}
              href={`/av/${tab.key}`}
              className={`pb-2.5 text-xs font-medium border-b-2 transition-colors ${
                activeTab === tab.key
                  ? 'border-primary-600 text-primary-700'
                  : 'border-transparent text-slate-500 hover:text-slate-700'
              }`}
            >
              {tab.label}
            </a>
          ))}
        </nav>
      </div>

      {activeTab === 'trace' && <TraceView />}
      {activeTab === 'otel' && <OtelWaterfallView />}
      {activeTab === 'saga' && <SagaCompensationView />}
      {activeTab === 'graph' && <GraphView />}
      {activeTab === 'replay' && <ReplayView />}
      {activeTab === 'adapters' && <AdapterGalleryView />}
      {activeTab === 'degradation' && <DegradationMatrixView />}
      {activeTab === 'reconciliation' && <ReconciliationDashboard />}
      {activeTab === 'chaos' && <ChaosDrillView />}
      {activeTab === 'theater' && <TheaterView />}
      {activeTab === 'scripts' && <ScriptLibraryView />}
      {activeTab === 'mttr' && <MttrReportView />}
    </div>
  )
}
