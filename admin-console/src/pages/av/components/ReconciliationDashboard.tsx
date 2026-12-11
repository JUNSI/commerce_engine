import { useTranslation } from 'react-i18next'
import { ArrowLeftRight, CheckCircle, AlertTriangle, XCircle, RefreshCw, Loader2 } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import { avApi } from '@/services/api'

interface ReconciliationRow {
  id: string
  source: string
  target: string
  status: 'matched' | 'mismatch' | 'missing' | 'pending'
  diffCount: number
  lastRun: string
}

const statusConfig = {
  matched: { icon: CheckCircle, tone: 'success' as const, label: 'Matched' },
  mismatch: { icon: AlertTriangle, tone: 'warning' as const, label: 'Mismatch' },
  missing: { icon: XCircle, tone: 'danger' as const, label: 'Missing' },
  pending: { icon: RefreshCw, tone: "default" as const, label: 'Pending' },
}

export default function ReconciliationDashboard() {
  const { t } = useTranslation()

  const { data: reconRes, isLoading } = useQuery({
    queryKey: ['avReconciliation'],
    queryFn: () => avApi.reconciliation({ page: 0, size: 50 }),
  })

  const rows: ReconciliationRow[] = (reconRes as any)?.data?.data || []

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card>
          <div className="text-2xl font-bold text-emerald-600">{rows.filter(r => r.status === 'matched').length}</div>
          <div className="text-sm text-slate-500">Matched</div>
        </Card>
        <Card>
          <div className="text-2xl font-bold text-amber-500">{rows.filter(r => r.status === 'mismatch').length}</div>
          <div className="text-sm text-slate-500">Mismatch</div>
        </Card>
        <Card>
          <div className="text-2xl font-bold text-red-500">{rows.filter(r => r.status === 'missing').length}</div>
          <div className="text-sm text-slate-500">Missing</div>
        </Card>
        <Card>
          <div className="text-2xl font-bold text-slate-400">{rows.filter(r => r.status === 'pending').length}</div>
          <div className="text-sm text-slate-500">Pending</div>
        </Card>
      </div>

      <Card title={t('av.reconciliationTitle') || 'Reconciliation Dashboard'}>
        {isLoading && (
          <div className="flex items-center justify-center py-8 text-slate-400">
            <Loader2 className="w-5 h-5 animate-spin mr-2" /> Loading reconciliation data...
          </div>
        )}
        {!isLoading && rows.length === 0 && (
          <div className="text-center py-8 text-slate-400 text-sm">No reconciliation records found</div>
        )}
        {!isLoading && rows.length > 0 && (
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-slate-600">
                <tr>
                  <th className="px-4 py-2 text-left">ID</th>
                  <th className="px-4 py-2 text-left">Source</th>
                  <th className="px-4 py-2 text-center"><ArrowLeftRight className="w-4 h-4 inline" /></th>
                  <th className="px-4 py-2 text-left">Target</th>
                  <th className="px-4 py-2 text-left">Status</th>
                  <th className="px-4 py-2 text-right">Diffs</th>
                  <th className="px-4 py-2 text-left">Last Run</th>
                  <th className="px-4 py-2 text-right">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {rows.map(row => {
                  const cfg = statusConfig[row.status]
                  const Icon = cfg.icon
                  return (
                    <tr key={row.id} className="hover:bg-slate-50">
                      <td className="px-4 py-3 font-mono text-slate-700">{row.id}</td>
                      <td className="px-4 py-3 text-slate-700">{row.source}</td>
                      <td className="px-4 py-3 text-center text-slate-400"><ArrowLeftRight className="w-4 h-4 inline" /></td>
                      <td className="px-4 py-3 text-slate-700">{row.target}</td>
                      <td className="px-4 py-3"><Badge tone={cfg.tone}><Icon className="w-3 h-3 mr-1 inline" />{cfg.label}</Badge></td>
                      <td className="px-4 py-3 text-right font-mono">{row.diffCount}</td>
                      <td className="px-4 py-3 text-slate-500">{row.lastRun}</td>
                      <td className="px-4 py-3 text-right">
                        <Button size="sm" variant="ghost" disabled title="Reconciliation runs are scheduled automatically">Run</Button>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </Card>
    </div>
  )
}
