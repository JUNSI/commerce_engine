import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ArrowRight, Layers, Monitor, Globe, Lock, GitBranch } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'

const metrics = [
  { name: 'Integration Style', oldValue: 'Point-to-point', newValue: '19 Boundary Contracts', oldNote: 'Old arch diagram line count', newNote: 'contracts/integrations registry', source: 'D-00 §2' },
  { name: 'Console Count', oldValue: '4 UIs', newValue: '1 Governance + 1 DevPortal', oldNote: 'Console/Email/Catalog/Boutique Flow', newNote: 'F-06 §12 disposition table', source: 'F-06' },
  { name: 'Fault Isolation', oldValue: 'Monolith deploy unit', newValue: '22 services + HPA', oldNote: 'Old single deploy artifact', newNote: 'Service + adapter independent HPA', source: 'N-07' },
  { name: 'Release Coupling', oldValue: 'Whole-system release', newValue: 'App-per-Service (ArgoCD)', oldNote: 'Weekly full regression', newNote: 'Independent canary per service', source: 'R0-016' },
  { name: 'State Visibility', oldValue: 'Black box', newValue: '4-layer AV trace', oldNote: 'Status inferred from side effects', newNote: 'L1~L4 aggregated in single query', source: 'D-14 §3' },
  { name: 'Recovery Time', oldValue: '4h average', newValue: '<30min target', oldNote: '10 incident baseline pre-AV', newNote: '5-class fault injection GA2 target', source: 'AV-016' },
]

const oldArchBlocks = [
  { title: 'Legacy Console', icon: Monitor, desc: '4 separate admin UIs, no unified auth' },
  { title: 'Point-to-Point', icon: ArrowRight, desc: 'Direct DB links, no contract boundaries' },
  { title: 'Batch Sync', icon: Layers, desc: 'Nightly reconciliation, delayed visibility' },
]

const newArchBlocks = [
  { title: 'Governance Plane', icon: Globe, desc: 'Single console, RBAC, audit trail' },
  { title: 'Contract Boundaries', icon: GitBranch, desc: '19 adapter contracts, versioned, testable' },
  { title: 'Event-Driven Async', icon: Lock, desc: 'Outbox + consumed events, real-time trace' },
]

export default function TheaterView() {
  const { t } = useTranslation()
  const [activeMetric, setActiveMetric] = useState<number | null>(null)

  return (
    <div className="space-y-8">
      <div className="bg-amber-50 border border-amber-200 rounded-lg p-4 flex items-center gap-3">
        <Layers className="w-5 h-5 text-amber-600" />
        <p className="text-sm text-amber-800">
          <span className="font-semibold">Demo-only view:</span> Architecture evolution theater. All metrics sourced from auditable registries.
        </p>
      </div>

      {/* Architecture comparison */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <Card title={t('av.beforeLegacy')} className="bg-slate-50">
          <div className="space-y-4">
            {oldArchBlocks.map((b, i) => (
              <div key={i} className="flex items-start gap-3 p-3 bg-white rounded-lg border border-slate-200">
                <b.icon className="w-5 h-5 text-slate-400 flex-shrink-0 mt-0.5" />
                <div>
                  <h4 className="text-sm font-medium text-slate-700">{b.title}</h4>
                  <p className="text-xs text-slate-500">{b.desc}</p>
                </div>
              </div>
            ))}
          </div>
        </Card>

        <Card title={t('av.afterCommerceEngine')} className="bg-primary-50/50">
          <div className="space-y-4">
            {newArchBlocks.map((b, i) => (
              <div key={i} className="flex items-start gap-3 p-3 bg-white rounded-lg border border-primary-100">
                <b.icon className="w-5 h-5 text-primary-500 flex-shrink-0 mt-0.5" />
                <div>
                  <h4 className="text-sm font-medium text-slate-700">{b.title}</h4>
                  <p className="text-xs text-slate-500">{b.desc}</p>
                </div>
              </div>
            ))}
          </div>
        </Card>
      </div>

      {/* Metrics table */}
      <Card title={t('av.quantitativeComparison')}>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead>
              <tr className="border-b border-slate-200">
                <th className="text-left py-3 text-xs font-medium text-slate-500">Metric</th>
                <th className="text-left py-3 text-xs font-medium text-slate-500">Before</th>
                <th className="text-left py-3 text-xs font-medium text-slate-500">After</th>
                <th className="text-left py-3 text-xs font-medium text-slate-500">Source</th>
              </tr>
            </thead>
            <tbody>
              {metrics.map((m, i) => (
                <tr
                  key={i}
                  className={`border-b border-slate-50 cursor-pointer transition-colors ${activeMetric === i ? 'bg-primary-50' : 'hover:bg-slate-50'}`}
                  onClick={() => setActiveMetric(activeMetric === i ? null : i)}
                >
                  <td className="py-3 font-medium text-slate-700">{m.name}</td>
                  <td className="py-3 text-slate-500">{m.oldValue}</td>
                  <td className="py-3 text-primary-700 font-medium">{m.newValue}</td>
                  <td className="py-3"><Badge tone="default">{m.source}</Badge></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        {activeMetric !== null && (
          <div className="mt-4 p-3 bg-slate-50 rounded-lg border border-slate-100 text-xs space-y-1">
            <p><span className="text-slate-400">Old Definition:</span> {metrics[activeMetric].oldNote}</p>
            <p><span className="text-slate-400">New Definition:</span> {metrics[activeMetric].newNote}</p>
          </div>
        )}
      </Card>
    </div>
  )
}
