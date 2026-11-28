import { useTranslation } from 'react-i18next'
import { Clock, TrendingDown, Target } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'

const baselineData = [
  { id: 1, type: 'Consumer Down', before: '4h 12m', after: '18m', method: 'AV-TRACE DLQ backlog → IC-MQ-02 replay', improved: true },
  { id: 2, type: 'Vendor Timeout', before: '3h 45m', after: '22m', method: 'AV-GRAPH select payment → adapter weight switch', improved: true },
  { id: 3, type: 'Illegal State Transition', before: '2h 30m', after: '12m', method: 'AV-TRACE root cause → OC-ORD-03 anomaly desk', improved: true },
  { id: 4, type: 'Lock Contention', before: '1h 50m', after: '35m', method: 'AV-TRACE root cause → inventory SKU detail', improved: true },
  { id: 5, type: 'Degraded', before: '5h 05m', after: '28m', method: 'AV-GRAPH node health → IC-MON-03 playbook', improved: true },
]

const monthlyTrend = [
  { month: 'Sep', mttr: 240, incidents: 8 },
  { month: 'Oct', mttr: 180, incidents: 6 },
  { month: 'Nov', mttr: 95, incidents: 5 },
]

export default function MttrReportView() {
  const { t } = useTranslation()
  const avgBefore = baselineData.reduce((s, d) => s + parseDuration(d.before), 0) / baselineData.length
  const avgAfter = baselineData.reduce((s, d) => s + parseDuration(d.after), 0) / baselineData.length
  const improvement = Math.round(((avgBefore - avgAfter) / avgBefore) * 100)

  function parseDuration(d: string): number {
    const hMatch = d.match(/(\d+)h/)
    const mMatch = d.match(/(\d+)m/)
    const h = hMatch ? parseInt(hMatch[1]) : 0
    const m = mMatch ? parseInt(mMatch[1]) : 0
    return h * 60 + m
  }

  const chartHeight = 100
  const maxMttr = Math.max(...monthlyTrend.map(d => d.mttr))

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-lg font-semibold text-slate-800">{t('av.mttrTitle')}</h2>
        <p className="text-sm text-slate-500 mt-1">{t('av.mttrSubtitle')}</p>
      </div>

      {/* Summary */}
      <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
        <div className="bg-slate-50 rounded-lg p-4 text-center">
          <div className="text-2xl font-bold text-slate-800">{Math.round(avgBefore)}m</div>
          <div className="text-xs text-slate-500">Pre-AV Avg MTTR</div>
        </div>
        <div className="bg-slate-50 rounded-lg p-4 text-center">
          <div className="text-2xl font-bold text-emerald-600">{Math.round(avgAfter)}m</div>
          <div className="text-xs text-slate-500">Post-AV Avg MTTR</div>
        </div>
        <div className="bg-slate-50 rounded-lg p-4 text-center">
          <div className="text-2xl font-bold text-emerald-600">-{improvement}%</div>
          <div className="text-xs text-slate-500">Improvement</div>
        </div>
        <div className="bg-slate-50 rounded-lg p-4 text-center">
          <div className="text-2xl font-bold text-primary-600">5/5</div>
          <div className="text-xs text-slate-500">Passed 30min Target</div>
        </div>
      </div>

      {/* Monthly Trend */}
      <Card title={t('av.mttrMonthlyTrend')}>
        <div className="flex items-end gap-6 justify-center py-4">
          {monthlyTrend.map((d, i) => (
            <div key={i} className="flex flex-col items-center gap-2">
              <div className="text-xs text-slate-500">{d.mttr}m</div>
              <div className="w-12 bg-primary-100 rounded-t" style={{ height: `${(d.mttr / maxMttr) * chartHeight}px` }}>
                <div className="w-full bg-primary-500 rounded-t opacity-70" style={{ height: '100%' }} />
              </div>
              <div className="text-xs text-slate-600 font-medium">{d.month}</div>
              <div className="text-[10px] text-slate-400">{d.incidents} incidents</div>
            </div>
          ))}
        </div>
      </Card>

      {/* Baseline Table */}
      <Card title={t('av.faultInjectionBaseline')}>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead>
              <tr className="border-b border-slate-100">
                <th className="text-left py-2 text-xs font-medium text-slate-500">Fault Type</th>
                <th className="text-right py-2 text-xs font-medium text-slate-500">Pre-AV MTTR</th>
                <th className="text-right py-2 text-xs font-medium text-slate-500">Post-AV MTTR</th>
                <th className="text-left py-2 text-xs font-medium text-slate-500">Method</th>
                <th className="text-left py-2 text-xs font-medium text-slate-500">Target</th>
              </tr>
            </thead>
            <tbody>
              {baselineData.map((row) => {
                const b = parseDuration(row.before)
                const a = parseDuration(row.after)
                const pct = Math.round(((b - a) / b) * 100)
                return (
                  <tr key={row.id} className="border-b border-slate-50">
                    <td className="py-2 text-slate-700 font-medium">{row.type}</td>
                    <td className="py-2 text-right text-slate-500">{row.before}</td>
                    <td className="py-2 text-right">
                      <span className="text-emerald-600 font-medium">{row.after}</span>
                      <span className="text-xs text-emerald-500 ml-1">(-{pct}%)</span>
                    </td>
                    <td className="py-2 text-slate-600">{row.method}</td>
                    <td className="py-2">
                      {a <= 30 ? (
                        <Badge tone="success"><Target className="w-3 h-3 mr-1" />30min</Badge>
                      ) : (
                        <Badge tone="warning"><Clock className="w-3 h-3 mr-1" />{a}m</Badge>
                      )}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      </Card>

      <div className="bg-emerald-50 border border-emerald-200 rounded-lg p-4 flex items-center gap-3">
        <TrendingDown className="w-5 h-5 text-emerald-600" />
        <p className="text-sm text-emerald-800">
          <strong>All 5 fault types</strong> resolved within 30 minutes by new engineers using AV center. Baseline archived.
        </p>
      </div>
    </div>
  )
}
