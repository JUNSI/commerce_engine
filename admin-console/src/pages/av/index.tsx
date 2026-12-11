import { useTranslation } from 'react-i18next'
import { useLocation, Link } from 'react-router-dom'
import TraceView from './components/TraceView'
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

export default function AVPage() {
  const { t } = useTranslation()
  const location = useLocation()
  const activeTab = location.pathname.split('/').pop() || 'trace'

  const tabs = [
    { key: 'trace', label: t('menu.avTrace') },
    { key: 'waterfall', label: t('menu.avWaterfall') },
    { key: 'replay', label: t('menu.avReplay') },
    { key: 'reconciliation', label: t('menu.avReconciliation') || 'Reconciliation' },
    { key: 'graph', label: t('menu.avGraph') || 'Topology' },
    { key: 'mttr', label: t('menu.avMttr') || 'MTTR' },
    { key: 'degradation', label: t('menu.avDegradation') || 'Degradation' },
    { key: 'chaos', label: t('menu.avChaos') || 'Chaos' },
    { key: 'saga', label: t('menu.avSaga') || 'Saga' },
    { key: 'adapters', label: t('menu.avAdapters') || 'Adapters' },
    { key: 'scripts', label: t('menu.avScripts') || 'Scripts' },
    { key: 'theater', label: t('menu.avTheater') || 'Theater' },
  ]

  return (
    <div className="space-y-6">
      <div className="flex items-start justify-end">
        <button
          onClick={() => window.print()}
          className="text-xs text-primary-600 hover:text-primary-700 font-medium border border-primary-200 rounded-md px-3 py-1.5 hover:bg-primary-50"
        >
          Export / Print
        </button>
      </div>

      <div className="flex gap-1 p-1 bg-slate-100 rounded-xl w-fit">
        {tabs.map(tab => (
          <Link
            key={tab.key}
            to={`/av/${tab.key}`}
            className={`px-4 py-2 text-sm font-medium rounded-lg transition ${
              activeTab === tab.key
                ? 'bg-white text-slate-800 shadow-sm'
                : 'text-slate-500 hover:text-slate-700'
            }`}
          >
            {tab.label}
          </Link>
        ))}
      </div>

      {activeTab === 'trace' && <TraceView />}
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
  )
}
