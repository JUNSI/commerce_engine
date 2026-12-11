import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ShieldAlert, ShieldCheck, ShieldOff, Construction } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Switch from '@/components/ui/Switch'

interface DegradationRule {
  id: string
  name: string
  scope: string
  trigger: string
  action: string
  enabled: boolean
  severity: 'critical' | 'warning' | 'info'
}

const MOCK_RULES: DegradationRule[] = [
  { id: 'DG-001', name: 'Disable non-essential queries', scope: 'catalog-service', trigger: 'p99 > 500ms', action: 'limit_complex_queries', enabled: true, severity: 'warning' },
  { id: 'DG-002', name: 'Circuit break OMS adapter', scope: 'oms-baison-adapter', trigger: 'error_rate > 10%', action: 'open_circuit', enabled: true, severity: 'critical' },
  { id: 'DG-003', name: 'Rate limit guest checkouts', scope: 'commerce-runtime', trigger: 'rps > 1000', action: 'throttle_guest', enabled: false, severity: 'info' },
  { id: 'DG-004', name: 'Fallback to local inventory', scope: 'inventory-service', trigger: 'sap_timeout > 3', action: 'use_local_cache', enabled: true, severity: 'critical' },
]

const severityConfig = {
  critical: { icon: ShieldAlert, tone: 'danger' as const },
  warning: { icon: ShieldOff, tone: 'warning' as const },
  info: { icon: ShieldCheck, tone: 'success' as const },
}

export default function DegradationMatrixView() {
  const { t } = useTranslation()
  const [rules, setRules] = useState<DegradationRule[]>(MOCK_RULES)

  const toggle = (id: string) => {
    setRules(prev => prev.map(r => r.id === id ? { ...r, enabled: !r.enabled } : r))
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-2 p-3 bg-amber-50 border border-amber-200 rounded-lg text-amber-800 text-sm">
        <Construction className="w-4 h-4 flex-shrink-0" />
        <span>Degradation rules are frontend-only templates. Backend integration with Sentinel/Resilience4j circuit breakers planned for Phase 2.</span>
      </div>

      <Card title={t('av.degradationTitle') || 'Degradation Matrix'}>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-slate-600">
              <tr>
                <th className="px-4 py-2 text-left">ID</th>
                <th className="px-4 py-2 text-left">Name</th>
                <th className="px-4 py-2 text-left">Scope</th>
                <th className="px-4 py-2 text-left">Trigger</th>
                <th className="px-4 py-2 text-left">Action</th>
                <th className="px-4 py-2 text-left">Severity</th>
                <th className="px-4 py-2 text-center">Enabled</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {rules.map(rule => {
                const cfg = severityConfig[rule.severity]
                const Icon = cfg.icon
                return (
                  <tr key={rule.id} className="hover:bg-slate-50">
                    <td className="px-4 py-3 font-mono text-slate-700">{rule.id}</td>
                    <td className="px-4 py-3 text-slate-700">{rule.name}</td>
                    <td className="px-4 py-3 font-mono text-slate-500">{rule.scope}</td>
                    <td className="px-4 py-3 text-slate-600">{rule.trigger}</td>
                    <td className="px-4 py-3 font-mono text-slate-600">{rule.action}</td>
                    <td className="px-4 py-3"><Badge tone={cfg.tone}><Icon className="w-3 h-3 mr-1 inline" />{rule.severity}</Badge></td>
                    <td className="px-4 py-3 text-center">
                      <Switch checked={rule.enabled} onChange={() => toggle(rule.id)} />
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      </Card>
    </div>
  )
}
