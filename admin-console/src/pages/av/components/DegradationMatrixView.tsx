import { useState } from 'react'
import { ShieldAlert, Clock, RefreshCw, ArrowUpRight } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'

const degradations = [
  { id: 'D-01', source: 'inventory-service', trigger: 'Redis disconnected', reason: 'Network partition AZ-2', startTime: '2024-11-20T09:15:00', estimatedRecovery: '2024-11-20T09:45:00', status: 'active' as const, impact: ['Product availability display', 'Stock check API'], affectedPages: ['Product Detail', 'Cart'] },
  { id: 'D-02', source: 'payment-service', trigger: 'Alipay timeout > 5s', reason: 'Alipay gateway degradation', startTime: '2024-11-20T08:30:00', estimatedRecovery: '2024-11-20T09:00:00', status: 'recovered' as const, impact: ['Alipay channel'], affectedPages: ['Checkout'] },
  { id: 'D-03', source: 'catalog-service', trigger: 'ES cluster yellow', reason: 'Node recovery in progress', startTime: '2024-11-20T07:00:00', estimatedRecovery: '2024-11-20T08:00:00', status: 'recovered' as const, impact: ['Product search', 'Facet aggregation'], affectedPages: ['Search', 'Category'] },
  { id: 'D-04', source: 'notification-service', trigger: 'SMS provider quota', reason: 'Daily quota exceeded', startTime: '2024-11-20T10:00:00', estimatedRecovery: '2024-11-21T00:00:00', status: 'active' as const, impact: ['SMS notification', 'OTP delivery'], affectedPages: ['Login', 'Order Confirmation'] },
]

export default function DegradationMatrixView() {
  const [filter, setFilter] = useState<'all' | 'active' | 'recovered'>('all')
  const filtered = degradations.filter(d => filter === 'all' || d.status === filter)
  const activeCount = degradations.filter(d => d.status === 'active').length

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-3">
        <div className="flex gap-1">
          {(['all', 'active', 'recovered'] as const).map(f => (
            <button
              key={f}
              onClick={() => setFilter(f)}
              className={`text-xs px-3 py-1.5 rounded-md font-medium ${filter === f ? 'bg-primary-100 text-primary-700' : 'text-slate-500 hover:bg-slate-100'}`}
            >
              {f === 'all' ? 'All' : f === 'active' ? `Active (${activeCount})` : 'Recovered'}
            </button>
          ))}
        </div>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {filtered.map(d => (
          <Card key={d.id} className={d.status === 'active' ? 'border-amber-200' : 'border-slate-100'}>
            <div className="flex items-start justify-between mb-3">
              <div className="flex items-center gap-2">
                <ShieldAlert className={`w-5 h-5 ${d.status === 'active' ? 'text-amber-600' : 'text-slate-400'}`} />
                <div>
                  <h3 className="text-sm font-semibold text-slate-800">{d.source}</h3>
                  <p className="text-xs text-slate-400">{d.id} · {d.trigger}</p>
                </div>
              </div>
              <Badge tone={d.status === 'active' ? 'warning' : 'success'}>
                {d.status === 'active' ? 'DEGRADING' : 'RECOVERED'}
              </Badge>
            </div>

            <div className="space-y-2 text-xs">
              <div className="flex items-center gap-2">
                <span className="text-slate-400 w-20">Reason:</span>
                <span className="text-slate-700">{d.reason}</span>
              </div>
              <div className="flex items-center gap-2">
                <Clock className="w-3 h-3 text-slate-400" />
                <span className="text-slate-400">Start:</span>
                <span className="text-slate-700">{d.startTime}</span>
              </div>
              {d.status === 'active' && (
                <div className="flex items-center gap-2">
                  <RefreshCw className="w-3 h-3 text-slate-400" />
                  <span className="text-slate-400">ETA Recovery:</span>
                  <span className="text-amber-700 font-medium">{d.estimatedRecovery}</span>
                </div>
              )}
            </div>

            <div className="mt-3 pt-3 border-t border-slate-100">
              <p className="text-xs font-medium text-slate-500 mb-1.5">Impact</p>
              <div className="flex flex-wrap gap-1.5 mb-2">
                {d.impact.map((item, i) => (
                  <Badge key={i} tone="default">{item}</Badge>
                ))}
              </div>
              <p className="text-xs font-medium text-slate-500 mb-1.5">Affected Pages</p>
              <div className="flex flex-wrap gap-1.5">
                {d.affectedPages.map((page, i) => (
                  <Badge key={i} tone="warning">{page}</Badge>
                ))}
              </div>
            </div>

            <div className="mt-3 flex justify-end">
              <a href={`/ic/monitor/degradation/${d.id}`} className="text-xs text-primary-600 hover:text-primary-700 font-medium flex items-center gap-0.5">
                View plan <ArrowUpRight className="w-3 h-3" />
              </a>
            </div>
          </Card>
        ))}
      </div>

      {activeCount === 0 && filter === 'active' && (
        <div className="text-center py-12 text-slate-400">
          <ShieldAlert className="w-10 h-10 mx-auto mb-3 opacity-30" />
          <p className="text-sm">No active degradation. System is fully operational.</p>
        </div>
      )}
    </div>
  )
}
