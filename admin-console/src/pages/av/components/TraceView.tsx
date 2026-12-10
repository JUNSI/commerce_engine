import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Search, GitCommit, Database, Activity, Eye, EyeOff, RotateCcw, Loader2, RefreshCw, ScrollText } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Input from '@/components/ui/Input'
import Button from '@/components/ui/Button'
import { avApi } from '@/services/api'

function maskPayload(data: any): any {
  if (typeof data !== 'object' || data === null) return data
  const masked: any = {}
  for (const [key, value] of Object.entries(data)) {
    if (key.toLowerCase().includes('id') && typeof value === 'string' && value.length > 6) {
      masked[key] = value.slice(0, 3) + '****' + value.slice(-3)
    } else if (key.toLowerCase().includes('amount') && typeof value === 'number') {
      masked[key] = '****.**'
    } else if (key.toLowerCase().includes('no') && typeof value === 'string') {
      masked[key] = value.slice(0, 2) + '****' + value.slice(-2)
    } else {
      masked[key] = value
    }
  }
  return masked
}

export default function TraceView() {
  const { t } = useTranslation()
  const [query, setQuery] = useState('')
  const [searched, setSearched] = useState(false)
  const [expandedEvent, setExpandedEvent] = useState<number | null>(null)
  const [showPayloadPlain, setShowPayloadPlain] = useState<Record<number, boolean>>({})
  const [replaying, setReplaying] = useState<number | null>(null)

  const { data: tracesRes } = useQuery({
    queryKey: ['avTraces'],
    queryFn: () => avApi.traces({ page: 0, size: 20 }),
    enabled: searched,
  })
  const traces = tracesRes?.data || []

  const { data: metricsRes } = useQuery({
    queryKey: ['avMetrics'],
    queryFn: () => avApi.metrics(),
    enabled: searched,
  })
  const metrics = metricsRes?.data || {}

  const { data: logsRes, isLoading: logsLoading, refetch: refetchLogs } = useQuery({
    queryKey: ['avLogs'],
    queryFn: () => avApi.logs({ page: 0, size: 50 }),
    refetchInterval: 5000,
    enabled: searched,
  })
  const logs = logsRes?.data || []

  const handleSearch = () => { if (query.trim()) setSearched(true) }

  // Derive root cause hints from real metrics
  const rootCauseHints = []
  if (metrics.activeSagaInstances > 5) {
    rootCauseHints.push({ name: 'High Active Saga Count', signal: `${metrics.activeSagaInstances} saga instances still running`, confidence: 70, hint: 'Check OC-ORD-02 Saga Tab', category: 'biz' as const })
  }
  if (metrics.paymentSuccessRate !== undefined && metrics.paymentSuccessRate < 90) {
    rootCauseHints.push({ name: 'Low Payment Success Rate', signal: `Payment success rate ${metrics.paymentSuccessRate}% below threshold`, confidence: 85, hint: 'Check payment-service health', category: 'biz' as const })
  }
  if (metrics.openCareTickets > 0) {
    rootCauseHints.push({ name: 'Open Care Tickets', signal: `${metrics.openCareTickets} care tickets pending`, confidence: 60, hint: 'Check care-service queue', category: 'biz' as const })
  }
  if (metrics.discrepancyRecords > 0) {
    rootCauseHints.push({ name: 'Reconciliation Discrepancies', signal: `${metrics.discrepancyRecords} discrepancy records found`, confidence: 75, hint: 'Check reconciliation dashboard', category: 'biz' as const })
  }
  if (metrics.pendingApprovals > 0) {
    rootCauseHints.push({ name: 'Pending Approvals', signal: `${metrics.pendingApprovals} approvals awaiting review`, confidence: 55, hint: 'Check SC approvals page', category: 'security' as const })
  }

  const highConfidence = rootCauseHints.filter((r: any) => r.confidence >= 80).length

  // Build event flow from traces
  const eventFlow = traces.flatMap((span: any) => {
    if (span.parentId) {
      return [{
        exchange: span.service || 'saga',
        queue: span.operation || 'step',
        consumer: span.service || 'unknown',
        status: span.status === 'ok' ? 'consumed' : 'dlq',
        lag: span.duration || 0,
        payload: `${span.operation || 'step'}`,
        payloadData: { traceId: span.traceId, duration: span.duration, service: span.service },
      }]
    }
    return []
  })

  // Build state machine from traces (group by root saga)
  const sagaGroups: Record<string, any[]> = {}
  traces.forEach((span: any) => {
    const rootId = span.parentId || span.traceId
    if (!sagaGroups[rootId]) sagaGroups[rootId] = []
    sagaGroups[rootId].push(span)
  })
  const stateTransitions = Object.values(sagaGroups).flatMap((group: any[]) => {
    const sorted = group.filter((s: any) => s.parentId).sort((a: any, b: any) => a.startOffset - b.startOffset)
    return sorted.slice(0, -1).map((s: any, i: number) => ({
      from: s.operation || 'START',
      to: sorted[i + 1]?.operation || 'END',
      at: s.timestamp || new Date().toISOString(),
      actor: s.service || 'system',
      valid: s.status === 'ok',
    }))
  })

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-3">
        <div className="relative flex-1 max-w-lg">
          <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-slate-400" />
          <Input
            placeholder={t('common.searchTrace')}
            value={query}
            onChange={e => setQuery(e.target.value)}
            onKeyDown={e => e.key === 'Enter' && handleSearch()}
            className="pl-9"
          />
        </div>
        <Button onClick={handleSearch}>Trace</Button>
      </div>

      {searched && (
        <>
          {/* Metrics Summary */}
          <Card title={t('av.metricsSummary')} extra={<Activity className="w-4 h-4 text-slate-400" />}>
            <div className="grid grid-cols-2 md:grid-cols-4 gap-3">
              <div className="p-3 bg-slate-50 rounded-lg border border-slate-100">
                <div className="text-xs text-slate-500">Orders 24h</div>
                <div className="text-lg font-semibold text-slate-800">{metrics.totalOrders24h ?? '-'}</div>
              </div>
              <div className="p-3 bg-slate-50 rounded-lg border border-slate-100">
                <div className="text-xs text-slate-500">Payments 24h</div>
                <div className="text-lg font-semibold text-slate-800">{metrics.totalPayments24h ?? '-'}</div>
              </div>
              <div className="p-3 bg-slate-50 rounded-lg border border-slate-100">
                <div className="text-xs text-slate-500">Payment Success</div>
                <div className="text-lg font-semibold text-slate-800">{metrics.paymentSuccessRate != null ? `${metrics.paymentSuccessRate}%` : '-'}</div>
              </div>
              <div className="p-3 bg-slate-50 rounded-lg border border-slate-100">
                <div className="text-xs text-slate-500">Active Sagas</div>
                <div className="text-lg font-semibold text-slate-800">{metrics.activeSagaInstances ?? '-'}</div>
              </div>
            </div>
          </Card>

          {/* Root Cause Hints */}
          {rootCauseHints.length > 0 && (
            <Card title={t('av.rootCauseEngine')} extra={
              <div className="flex items-center gap-3">
                <Badge tone="danger">{highConfidence} high</Badge>
              </div>
            }>
              <div className="space-y-3">
                {rootCauseHints.map((r, i) => (
                  <div key={i} className={`flex items-start gap-3 p-3 rounded-lg border ${r.confidence >= 80 ? 'bg-red-50 border-red-100' : r.confidence >= 50 ? 'bg-amber-50 border-amber-100' : 'bg-slate-50 border-slate-100'}`}>
                    <div className="flex-1">
                      <div className="flex items-center gap-2 flex-wrap">
                        <span className="text-sm font-semibold text-slate-800">{r.name}</span>
                        <Badge tone={r.confidence >= 80 ? 'danger' : r.confidence >= 50 ? 'warning' : 'default'}>{r.confidence}%</Badge>
                        <Badge tone={r.category === 'security' ? 'danger' : r.category === 'biz' ? 'info' : 'default'}>{r.category}</Badge>
                      </div>
                      <p className="text-xs text-slate-600 mt-1">{r.signal}</p>
                      <p className="text-xs text-slate-400 mt-1">{r.hint}</p>
                    </div>
                  </div>
                ))}
              </div>
            </Card>
          )}

          {/* L3 State Machine */}
          {stateTransitions.length > 0 && (
            <Card title={t('av.l3BusinessState')} extra={<GitCommit className="w-4 h-4 text-slate-400" />}>
              <div className="relative">
                <div className="absolute left-4 top-0 bottom-0 w-0.5 bg-slate-200" />
                <div className="space-y-4 ml-8">
                  {stateTransitions.map((s, i) => (
                    <div key={i} className="relative">
                      <div className={`absolute -left-[26px] top-1 w-3 h-3 rounded-full border-2 border-white ${s.valid ? 'bg-emerald-500' : 'bg-red-500'}`} />
                      <div className="flex items-center gap-2">
                        <Badge tone="default">{s.from}</Badge>
                        <span className="text-slate-400">→</span>
                        <Badge tone={s.valid ? 'success' : 'danger'}>{s.to}</Badge>
                      </div>
                      <div className="text-xs text-slate-500 mt-1">{s.at} · {s.actor}</div>
                    </div>
                  ))}
                </div>
              </div>
            </Card>
          )}

          {/* L4 Event Flow */}
          {eventFlow.length > 0 && (
            <Card title={t('av.l4EventFlow')} extra={<Database className="w-4 h-4 text-slate-400" />}>
              <div className="space-y-2">
                {eventFlow.map((e: any, i: number) => {
                  const isExpanded = expandedEvent === i
                  const showPlain = showPayloadPlain[i]
                  return (
                    <div key={i} className="bg-slate-50 rounded-lg overflow-hidden">
                      <div className="flex items-center gap-3 p-2">
                        <span className={`w-2 h-2 rounded-full ${e.status === 'consumed' ? 'bg-emerald-500' : e.status === 'outbox-pending' ? 'bg-amber-500' : 'bg-red-500'}`} />
                        <div className="flex-1 min-w-0">
                          <div className="flex items-center gap-2 text-sm">
                            <span className="font-medium text-slate-700">{e.exchange}</span>
                            <span className="text-slate-400">→</span>
                            <span className="text-slate-600 truncate">{e.queue}</span>
                          </div>
                          <div className="text-xs text-slate-400">{e.consumer} · {e.payload}</div>
                        </div>
                        <Badge tone={e.status === 'consumed' ? 'success' : e.status === 'outbox-pending' ? 'warning' : 'danger'}>{e.status}</Badge>
                        {e.lag > 0 && <span className="text-xs text-slate-500">{e.lag}ms</span>}
                        <button onClick={() => setExpandedEvent(isExpanded ? null : i)} className="text-xs text-primary-600 hover:text-primary-700">
                          {isExpanded ? 'Hide' : 'Payload'}
                        </button>
                        {e.status === 'dlq' && (
                          <button
                            onClick={() => {
                              setReplaying(i)
                              setTimeout(() => setReplaying(null), 2000)
                            }}
                            disabled={replaying === i}
                            className="text-xs flex items-center gap-0.5 text-primary-600 hover:text-primary-700 disabled:opacity-50"
                          >
                            <RotateCcw className="w-3 h-3" />
                            {replaying === i ? 'Replaying...' : 'Replay'}
                          </button>
                        )}
                      </div>
                      {isExpanded && (
                        <div className="px-2 pb-2 border-t border-slate-100 pt-2">
                          <div className="flex items-center justify-between mb-1">
                            <span className="text-xs font-medium text-slate-500">Payload (masked)</span>
                            <button
                              onClick={() => setShowPayloadPlain(prev => ({ ...prev, [i]: !prev[i] }))}
                              className="text-xs flex items-center gap-0.5 text-primary-600 hover:text-primary-700"
                            >
                              {showPlain ? <><EyeOff className="w-3 h-3" />Mask</> : <><Eye className="w-3 h-3" />Reveal</>}
                            </button>
                          </div>
                          <pre className="text-[10px] bg-slate-100 p-2 rounded overflow-x-auto text-slate-600">
                            {JSON.stringify(showPlain ? e.payloadData : maskPayload(e.payloadData), null, 2)}
                          </pre>
                        </div>
                      )}
                    </div>
                  )
                })}
              </div>
            </Card>
          )}

          {/* Audit Summary */}
          <Card title={t('av.auditSummary')} extra={<Activity className="w-4 h-4 text-slate-400" />}>
            <div className="overflow-x-auto">
              <table className="w-full text-sm">
                <thead>
                  <tr className="border-b border-slate-100">
                    <th className="text-left py-2 text-xs font-medium text-slate-500">Time</th>
                    <th className="text-left py-2 text-xs font-medium text-slate-500">Level</th>
                    <th className="text-left py-2 text-xs font-medium text-slate-500">Service</th>
                    <th className="text-left py-2 text-xs font-medium text-slate-500">Message</th>
                  </tr>
                </thead>
                <tbody>
                  {logs.slice(0, 10).map((log: any, i: number) => (
                    <tr key={i} className="border-b border-slate-50">
                      <td className="py-2 text-slate-600">{log.timestamp?.slice(0, 19)?.replace('T', ' ') || '-'}</td>
                      <td className="py-2"><Badge tone={log.level === 'ERROR' ? 'danger' : log.level === 'WARN' ? 'warning' : 'default'}>{log.level}</Badge></td>
                      <td className="py-2 text-slate-600">{log.service}</td>
                      <td className="py-2 text-slate-600">{log.message}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </Card>

          {/* Live Logs */}
          <Card title={t('av.liveLogs')} extra={
            <div className="flex items-center gap-2">
              {logsLoading && <Loader2 className="w-3 h-3 animate-spin text-slate-400" />}
              <button onClick={() => refetchLogs()} className="text-xs flex items-center gap-0.5 text-primary-600 hover:text-primary-700">
                <RefreshCw className="w-3 h-3" /> Refresh
              </button>
              <ScrollText className="w-4 h-4 text-slate-400" />
            </div>
          }>
            <div className="space-y-1.5 max-h-80 overflow-y-auto">
              {logs.length === 0 && !logsLoading && (
                <p className="text-sm text-slate-400 text-center py-4">No logs available</p>
              )}
              {logs.map((log: any, i: number) => (
                <div key={i} className={`flex items-start gap-2 p-2 rounded text-xs ${log.level === 'ERROR' ? 'bg-red-50' : log.level === 'WARN' ? 'bg-amber-50' : 'bg-slate-50'}`}>
                  <Badge tone={log.level === 'ERROR' ? 'danger' : log.level === 'WARN' ? 'warning' : 'default'} className="text-[10px] flex-shrink-0">{log.level}</Badge>
                  <span className="text-slate-400 flex-shrink-0 w-28">{log.timestamp?.slice(11, 19) || '--:--:--'}</span>
                  <span className="font-medium text-slate-600 flex-shrink-0 w-28">{log.service}</span>
                  <span className={`flex-1 break-all ${log.level === 'ERROR' ? 'text-red-700' : log.level === 'WARN' ? 'text-amber-700' : 'text-slate-600'}`}>{log.message}</span>
                </div>
              ))}
            </div>
          </Card>
        </>
      )}

      {!searched && (
        <div className="flex flex-col items-center justify-center py-20 text-slate-400">
          <Search className="w-12 h-12 mb-4 opacity-30" />
          <p className="text-sm">Enter an order number, payment number, or trace ID to start troubleshooting.</p>
        </div>
      )}
    </div>
  )
}
