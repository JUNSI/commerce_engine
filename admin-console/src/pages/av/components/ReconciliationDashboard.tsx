import { useTranslation } from 'react-i18next'
import { AlertTriangle, FileText } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'

const dailyData = [
  { date: '11-14', total: 12500, matched: 12498, diff: 2, diffRate: 0.016 },
  { date: '11-15', total: 13200, matched: 13195, diff: 5, diffRate: 0.038 },
  { date: '11-16', total: 11800, matched: 11798, diff: 2, diffRate: 0.017 },
  { date: '11-17', total: 14100, matched: 14097, diff: 3, diffRate: 0.021 },
  { date: '11-18', total: 12900, matched: 12888, diff: 12, diffRate: 0.093 },
  { date: '11-19', total: 13500, matched: 13499, diff: 1, diffRate: 0.007 },
  { date: '11-20', total: 12800, matched: 12798, diff: 2, diffRate: 0.016 },
]

const diffTickets = [
  { id: 'DIF-20241118001', date: '2024-11-18', channel: 'wechat', orderNo: 'ORD20241118004', diffAmount: -0.50, status: 'open', reason: 'Rounding difference' },
  { id: 'DIF-20241118002', date: '2024-11-18', channel: 'alipay', orderNo: 'ORD20241118012', diffAmount: 2999.00, status: 'closed', reason: 'Duplicate callback' },
  { id: 'DIF-20241118003', date: '2024-11-18', channel: 'wechat', orderNo: 'ORD20241118015', diffAmount: -0.50, status: 'open', reason: 'Fee deduction mismatch' },
]

const GATEWAY = 0.01 // 0.01%

export default function ReconciliationDashboard() {
  const { t } = useTranslation()
  const maxRate = Math.max(...dailyData.map(d => d.diffRate))
  const avgRate = dailyData.reduce((s, d) => s + d.diffRate, 0) / dailyData.length
  const totalDiff = dailyData.reduce((s, d) => s + d.diff, 0)
  const breachDays = dailyData.filter(d => d.diffRate > GATEWAY).length

  const chartHeight = 120
  const barWidth = 60
  const chartWidth = dailyData.length * barWidth

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-lg font-semibold text-slate-800">Reconciliation Dashboard</h2>
        <p className="text-sm text-slate-500 mt-1">Daily reconciliation diff rate trend + 0.01% gateway + ticket closure</p>
      </div>

      {/* Stats */}
      <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
        <div className="bg-slate-50 rounded-lg p-4 text-center">
          <div className="text-2xl font-bold text-slate-800">{avgRate.toFixed(3)}%</div>
          <div className="text-xs text-slate-500">Avg Diff Rate (7d)</div>
        </div>
        <div className="bg-slate-50 rounded-lg p-4 text-center">
          <div className={`text-2xl font-bold ${breachDays > 0 ? 'text-red-600' : 'text-emerald-600'}`}>{breachDays}</div>
          <div className="text-xs text-slate-500">Gateway Breach Days</div>
        </div>
        <div className="bg-slate-50 rounded-lg p-4 text-center">
          <div className="text-2xl font-bold text-slate-800">{totalDiff}</div>
          <div className="text-xs text-slate-500">Total Diff Records</div>
        </div>
        <div className="bg-slate-50 rounded-lg p-4 text-center">
          <div className="text-2xl font-bold text-emerald-600">{diffTickets.filter(t => t.status === 'closed').length}/{diffTickets.length}</div>
          <div className="text-xs text-slate-500">Tickets Closed</div>
        </div>
      </div>

      {/* Trend Chart */}
      <Card title={t('av.diffRateTrend')} extra={<Badge tone={avgRate > GATEWAY ? 'danger' : 'success'}>{t('av.gateway')}: {GATEWAY}%</Badge>}>
        <div className="overflow-x-auto">
          <svg width={chartWidth + 40} height={chartHeight + 40} className="mx-auto">
            {/* Gateway line */}
            <line
              x1="30" y1={chartHeight - (GATEWAY / maxRate) * chartHeight + 10}
              x2={chartWidth + 30} y2={chartHeight - (GATEWAY / maxRate) * chartHeight + 10}
              stroke="#ef4444" strokeWidth="1" strokeDasharray="4 2"
            />
            <text x={chartWidth + 35} y={chartHeight - (GATEWAY / maxRate) * chartHeight + 14} fontSize="10" fill="#ef4444">{GATEWAY}%</text>

            {/* Bars */}
            {dailyData.map((d, i) => {
              const h = (d.diffRate / maxRate) * chartHeight
              const x = 30 + i * barWidth + 10
              const y = chartHeight - h + 10
              const breached = d.diffRate > GATEWAY
              return (
                <g key={i}>
                  <rect x={x} y={y} width={barWidth - 20} height={h} rx="3" fill={breached ? '#ef4444' : '#3b82f6'} opacity="0.7" />
                  <text x={x + (barWidth - 20) / 2} y={y - 4} fontSize="9" fill={breached ? '#ef4444' : '#64748b'} textAnchor="middle">{d.diffRate.toFixed(3)}%</text>
                  <text x={x + (barWidth - 20) / 2} y={chartHeight + 22} fontSize="9" fill="#94a3b8" textAnchor="middle">{d.date}</text>
                </g>
              )
            })}

            {/* Zero line */}
            <line x1="30" y1={chartHeight + 10} x2={chartWidth + 30} y2={chartHeight + 10} stroke="#e2e8f0" strokeWidth="1" />
          </svg>
        </div>
        {breachDays > 0 && (
          <div className="mt-3 flex items-center gap-2 text-xs text-red-600 bg-red-50 p-2 rounded">
            <AlertTriangle className="w-4 h-4" />
            <span>{breachDays} day(s) exceeded 0.01% gateway. Review diff tickets below.</span>
          </div>
        )}
      </Card>

      {/* Diff Tickets */}
      <Card title={t('av.diffTicketClosure')} extra={<FileText className="w-4 h-4 text-slate-400" />}>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead>
              <tr className="border-b border-slate-100">
                <th className="text-left py-2 text-xs font-medium text-slate-500">Ticket</th>
                <th className="text-left py-2 text-xs font-medium text-slate-500">Date</th>
                <th className="text-left py-2 text-xs font-medium text-slate-500">Channel</th>
                <th className="text-left py-2 text-xs font-medium text-slate-500">Order</th>
                <th className="text-right py-2 text-xs font-medium text-slate-500">Diff Amount</th>
                <th className="text-left py-2 text-xs font-medium text-slate-500">Reason</th>
                <th className="text-left py-2 text-xs font-medium text-slate-500">Status</th>
              </tr>
            </thead>
            <tbody>
              {diffTickets.map(t => (
                <tr key={t.id} className="border-b border-slate-50">
                  <td className="py-2 text-slate-700 font-medium">{t.id}</td>
                  <td className="py-2 text-slate-600">{t.date}</td>
                  <td className="py-2 text-slate-600">{t.channel}</td>
                  <td className="py-2 text-slate-600">{t.orderNo}</td>
                  <td className="py-2 text-right text-slate-600">{t.diffAmount > 0 ? '+' : ''}{t.diffAmount.toFixed(2)}</td>
                  <td className="py-2 text-slate-600">{t.reason}</td>
                  <td className="py-2"><Badge tone={t.status === 'closed' ? 'success' : 'warning'}>{t.status}</Badge></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Card>
    </div>
  )
}
