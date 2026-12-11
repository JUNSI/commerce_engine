import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { TrendingDown, TrendingUp, Activity } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'

interface MttrRow {
  service: string
  incidents: number
  totalDowntimeMin: number
  avgRecoveryMin: number
  trend: 'improving' | 'stable' | 'worsening'
  lastIncident: string
}

const MOCK_DATA: MttrRow[] = [
  { service: 'order-service', incidents: 2, totalDowntimeMin: 45, avgRecoveryMin: 22, trend: 'improving', lastIncident: '2026-12-01' },
  { service: 'payment-service', incidents: 1, totalDowntimeMin: 12, avgRecoveryMin: 12, trend: 'stable', lastIncident: '2026-11-20' },
  { service: 'inventory-service', incidents: 3, totalDowntimeMin: 90, avgRecoveryMin: 30, trend: 'worsening', lastIncident: '2026-12-10' },
  { service: 'commerce-runtime', incidents: 0, totalDowntimeMin: 0, avgRecoveryMin: 0, trend: 'stable', lastIncident: '-' },
]

const trendConfig = {
  improving: { icon: TrendingDown, tone: 'success' as const, label: 'Improving' },
  stable: { icon: Activity, tone: "default" as const, label: 'Stable' },
  worsening: { icon: TrendingUp, tone: 'danger' as const, label: 'Worsening' },
}

export default function MttrReportView() {
  const { t } = useTranslation()
  const [rows] = useState<MttrRow[]>(MOCK_DATA)

  const totalIncidents = rows.reduce((sum, r) => sum + r.incidents, 0)
  const avgMttr = totalIncidents > 0
    ? Math.round(rows.reduce((sum, r) => sum + r.avgRecoveryMin * r.incidents, 0) / totalIncidents)
    : 0

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-3 gap-4">
        <Card>
          <div className="text-2xl font-bold text-slate-800">{totalIncidents}</div>
          <div className="text-sm text-slate-500">Total Incidents (30d)</div>
        </Card>
        <Card>
          <div className="text-2xl font-bold text-slate-800">{avgMttr}m</div>
          <div className="text-sm text-slate-500">Weighted Avg MTTR</div>
        </Card>
        <Card>
          <div className="text-2xl font-bold text-emerald-600">99.97%</div>
          <div className="text-sm text-slate-500">Overall Uptime</div>
        </Card>
      </div>

      <Card title={t('av.mttrTitle') || 'MTTR Report'}>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-slate-600">
              <tr>
                <th className="px-4 py-2 text-left">Service</th>
                <th className="px-4 py-2 text-right">Incidents</th>
                <th className="px-4 py-2 text-right">Total Downtime</th>
                <th className="px-4 py-2 text-right">Avg Recovery</th>
                <th className="px-4 py-2 text-left">Trend</th>
                <th className="px-4 py-2 text-left">Last Incident</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {rows.map(row => {
                const cfg = trendConfig[row.trend]
                const Icon = cfg.icon
                return (
                  <tr key={row.service} className="hover:bg-slate-50">
                    <td className="px-4 py-3 font-mono text-slate-700">{row.service}</td>
                    <td className="px-4 py-3 text-right">{row.incidents}</td>
                    <td className="px-4 py-3 text-right">{row.totalDowntimeMin}m</td>
                    <td className="px-4 py-3 text-right font-medium">{row.avgRecoveryMin}m</td>
                    <td className="px-4 py-3">
                      <Badge tone={cfg.tone}><Icon className="w-3 h-3 mr-1 inline" />{cfg.label}</Badge>
                    </td>
                    <td className="px-4 py-3 text-slate-500">{row.lastIncident}</td>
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
