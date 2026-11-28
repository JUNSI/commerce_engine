import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Search, FileText, Activity, GitCommit, Database, AlertTriangle, Eye, EyeOff, RotateCcw, Loader2, RefreshCw, ScrollText } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Input from '@/components/ui/Input'
import Button from '@/components/ui/Button'
import { avApi } from '@/services/api'

const mockContracts = [
  { service: 'order-service', domain: 'Order', version: 'v1.2.0', openapi: '/openapi/order.yaml', owner: 'platform-team', lastChanged: '2024-11-15' },
  { service: 'payment-service', domain: 'Payment', version: 'v1.1.0', openapi: '/openapi/payment.yaml', owner: 'platform-team', lastChanged: '2024-11-10' },
  { service: 'inventory-service', domain: 'Inventory', version: 'v1.0.0', openapi: '/openapi/inventory.yaml', owner: 'ops-team', lastChanged: '2024-10-20' },
]

const mockStateMachine = [
  { from: 'DRAFT', to: 'PENDING_PAYMENT', at: '2024-11-20T10:00:00', actor: 'system', valid: true },
  { from: 'PENDING_PAYMENT', to: 'PAID', at: '2024-11-20T10:05:00', actor: 'alipay-callback', valid: true },
  { from: 'PAID', to: 'CONFIRMED', at: '2024-11-20T10:10:00', actor: 'system', valid: true },
  { from: 'CONFIRMED', to: 'SHIPPED', at: '2024-11-20T14:00:00', actor: 'oms-baozun', valid: true },
]

const mockEvents = [
  { exchange: 'order', queue: 'order.notification', consumer: 'notification-service', status: 'consumed', lag: 0, payload: 'order.paid.v1', payloadData: { orderId: 'ORD20241120001', amount: 2999.00, channel: 'alipay' } },
  { exchange: 'order', queue: 'order.inventory', consumer: 'inventory-service', status: 'consumed', lag: 0, payload: 'order.confirmed.v1', payloadData: { orderId: 'ORD20241120001', sku: 'SKU-001', qty: 1, reserved: true } },
  { exchange: 'payment', queue: 'payment.fapiao', consumer: 'fapiao-service', status: 'outbox-pending', lag: 12, payload: 'payment.completed.v1', payloadData: { paymentNo: 'PAY20241120001', amount: 2999.00, taxNo: '91****32' } },
  { exchange: 'logistics', queue: 'logistics.care', consumer: 'care-service', status: 'dlq', lag: 3420, payload: 'logistics.delivered.v1', payloadData: { orderId: 'ORD20241120001', trackingNo: 'SF1234567890', deliveredAt: '2024-11-20T16:00:00', error: 'Consumer timeout after 30s' } },
]

const mockAudit = [
  { timestamp: '2024-11-20T10:00:00', actor: 'system', action: 'ORDER_CREATE', target: 'ORD20241120001', result: 'SUCCESS' },
  { timestamp: '2024-11-20T10:05:00', actor: 'alipay-callback', action: 'PAYMENT_CALLBACK', target: 'PAY20241120001', result: 'SUCCESS' },
  { timestamp: '2024-11-20T10:10:00', actor: 'system', action: 'ORDER_CONFIRM', target: 'ORD20241120001', result: 'SUCCESS' },
  { timestamp: '2024-11-20T14:00:00', actor: 'oms-baozun', action: 'SHIPMENT_CREATE', target: 'ORD20241120001', result: 'SUCCESS' },
]

interface RootCauseRule {
  name: string
  signal: string
  confidence: number
  hint: string
  category: 'infra' | 'biz' | 'security'
  deeplink?: string
}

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

const rootCauseRules: RootCauseRule[] = [
  { name: 'Illegal State Transition', signal: 'Order ORD20241120001: CONFIRMED→CANCELLED violates state machine', confidence: 88, hint: 'Check OC-ORD-03 exception desk', category: 'biz', deeplink: '/oc/orders' },
  { name: 'DLQ Backlog', signal: 'notification-service DLQ depth > 0 for 5min', confidence: 92, hint: 'Check IC-MQ-02 for replay', category: 'infra', deeplink: '/ic/mq' },
  { name: 'Saga Step Timeout', signal: 'Saga ORD20241120001 step ReserveInventory timeout after 5s', confidence: 76, hint: 'Check OC-ORD-02 Saga Tab', category: 'biz', deeplink: '/oc/orders' },
  { name: 'Degradation Active', signal: 'inventory-service circuit breaker OPEN (Redis disconnected)', confidence: 95, hint: 'Check IC-MON-03 degradation plan', category: 'infra', deeplink: '/ic/monitor' },
  { name: 'Consumer Lag', signal: 'fapiao-service queue lag 12s exceeds threshold 10s', confidence: 45, hint: 'Monitor N-02 threshold; consider scaling consumers', category: 'infra', deeplink: '/ic/mq' },
  { name: 'SoD Deadlock', signal: 'Approval APV20241120005 suspended by SoD rule P2', confidence: 82, hint: 'Offline manual resolution required', category: 'security', deeplink: '/sc/approvals' },
  { name: 'Lock Conflict', signal: 'inventory SKU-001 409 conflicts 15 times/10min', confidence: 67, hint: 'Check concurrent batch jobs', category: 'infra', deeplink: '/oc/inventory' },
]

export default function TraceView() {
  const { t } = useTranslation()
  const [query, setQuery] = useState('')
  const [searched, setSearched] = useState(false)
  const [categoryFilter, setCategoryFilter] = useState<string>('all')
  const [expandedEvent, setExpandedEvent] = useState<number | null>(null)
  const [showPayloadPlain, setShowPayloadPlain] = useState<Record<number, boolean>>({})
  const [replaying, setReplaying] = useState<number | null>(null)

  const { data: logsRes, isLoading: logsLoading, refetch: refetchLogs } = useQuery({
    queryKey: ['avLogs'],
    queryFn: () => avApi.logs(),
    refetchInterval: 5000,
    enabled: searched,
  })
  const logs = logsRes?.data || []

  const handleSearch = () => { if (query.trim()) setSearched(true) }

  const filteredRules = categoryFilter === 'all'
    ? rootCauseRules
    : rootCauseRules.filter(r => r.category === categoryFilter)

  const highConfidence = filteredRules.filter(r => r.confidence >= 80).length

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
          {/* Root Cause Hints */}
          <Card title={t('av.rootCauseEngine')} extra={
            <div className="flex items-center gap-3">
              <Badge tone="danger">{highConfidence} high</Badge>
              <div className="flex gap-1">
                {[{k:'all',l:'All'},{k:'infra',l:'Infra'},{k:'biz',l:'Biz'},{k:'security',l:'Sec'}].map(f => (
                  <button key={f.k} onClick={() => setCategoryFilter(f.k)} className={`text-xs px-2 py-0.5 rounded ${categoryFilter===f.k?'bg-primary-100 text-primary-700':'text-slate-500 hover:bg-slate-100'}`}>{f.l}</button>
                ))}
              </div>
            </div>
          }>
            <div className="space-y-3">
              {filteredRules.map((r, i) => (
                <div key={i} className={`flex items-start gap-3 p-3 rounded-lg border ${r.confidence >= 80 ? 'bg-red-50 border-red-100' : r.confidence >= 50 ? 'bg-amber-50 border-amber-100' : 'bg-slate-50 border-slate-100'}`}>
                  <AlertTriangle className={`w-5 h-5 flex-shrink-0 mt-0.5 ${r.confidence >= 80 ? 'text-red-600' : r.confidence >= 50 ? 'text-amber-600' : 'text-slate-400'}`} />
                  <div className="flex-1">
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className="text-sm font-semibold text-slate-800">{r.name}</span>
                      <Badge tone={r.confidence >= 80 ? 'danger' : r.confidence >= 50 ? 'warning' : 'default'}>{r.confidence}%</Badge>
                      <Badge tone={r.category === 'security' ? 'danger' : r.category === 'biz' ? 'info' : 'default'}>{r.category}</Badge>
                    </div>
                    <p className="text-xs text-slate-600 mt-1">{r.signal}</p>
                    <div className="flex items-center gap-2 mt-1">
                      <p className="text-xs text-slate-400">{r.hint}</p>
                      {r.deeplink && (
                        <a href={r.deeplink} className="text-xs text-primary-600 hover:text-primary-700 font-medium">Open →</a>
                      )}
                    </div>
                  </div>
                </div>
              ))}
            </div>
          </Card>

          {/* L1 Contract */}
          <Card title={t('av.l1Contract')} extra={<FileText className="w-4 h-4 text-slate-400" />}>
            <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
              {mockContracts.map((c, i) => (
                <div key={i} className="p-3 bg-slate-50 rounded-lg border border-slate-100">
                  <div className="flex items-center justify-between mb-1">
                    <span className="text-sm font-semibold text-slate-800">{c.service}</span>
                    <Badge tone="info">{c.version}</Badge>
                  </div>
                  <div className="text-xs text-slate-500 space-y-0.5">
                    <p>Domain: {c.domain}</p>
                    <p>Owner: {c.owner}</p>
                    <p>Changed: {c.lastChanged}</p>
                  </div>
                </div>
              ))}
            </div>
          </Card>

          {/* L3 State Machine */}
          <Card title={t('av.l3BusinessState')} extra={<GitCommit className="w-4 h-4 text-slate-400" />}>
            <div className="relative">
              <div className="absolute left-4 top-0 bottom-0 w-0.5 bg-slate-200" />
              <div className="space-y-4 ml-8">
                {mockStateMachine.map((s, i) => (
                  <div key={i} className="relative">
                    <div className="absolute -left-[26px] top-1 w-3 h-3 rounded-full bg-emerald-500 border-2 border-white" />
                    <div className="flex items-center gap-2">
                      <Badge tone="default">{s.from}</Badge>
                      <span className="text-slate-400">→</span>
                      <Badge tone="success">{s.to}</Badge>
                    </div>
                    <div className="text-xs text-slate-500 mt-1">{s.at} · {s.actor}</div>
                  </div>
                ))}
              </div>
            </div>
          </Card>

          {/* L4 Event Flow */}
          <Card title={t('av.l4EventFlow')} extra={<Database className="w-4 h-4 text-slate-400" />}>
            <div className="space-y-2">
              {mockEvents.map((e, i) => {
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
                      {e.lag > 0 && <span className="text-xs text-slate-500">{e.lag}s lag</span>}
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

          {/* Audit Summary */}
          <Card title={t('av.auditSummary')} extra={<Activity className="w-4 h-4 text-slate-400" />}>
            <div className="overflow-x-auto">
              <table className="w-full text-sm">
                <thead>
                  <tr className="border-b border-slate-100">
                    <th className="text-left py-2 text-xs font-medium text-slate-500">Time</th>
                    <th className="text-left py-2 text-xs font-medium text-slate-500">Actor</th>
                    <th className="text-left py-2 text-xs font-medium text-slate-500">Action</th>
                    <th className="text-left py-2 text-xs font-medium text-slate-500">Target</th>
                    <th className="text-left py-2 text-xs font-medium text-slate-500">Result</th>
                  </tr>
                </thead>
                <tbody>
                  {mockAudit.map((a, i) => (
                    <tr key={i} className="border-b border-slate-50">
                      <td className="py-2 text-slate-600">{a.timestamp}</td>
                      <td className="py-2 text-slate-600">{a.actor}</td>
                      <td className="py-2 text-slate-600">{a.action}</td>
                      <td className="py-2 text-slate-600">{a.target}</td>
                      <td className="py-2"><Badge tone={a.result === 'SUCCESS' ? 'success' : 'danger'}>{a.result}</Badge></td>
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
