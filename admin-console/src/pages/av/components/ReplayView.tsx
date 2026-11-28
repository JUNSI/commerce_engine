import { useState } from 'react'
import { Clock, User, Eye, EyeOff, Loader2 } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import { approvalApi, auditApi } from '@/services/api'

function DiffView({ before, after }: { before: any; after: any }) {
  const beforeObj = typeof before === 'string' ? (() => { try { return JSON.parse(before) } catch { return {} } })() : (before || {})
  const afterObj = typeof after === 'string' ? (() => { try { return JSON.parse(after) } catch { return {} } })() : (after || {})
  const allKeys = Array.from(new Set([...Object.keys(beforeObj), ...Object.keys(afterObj)]))
  if (allKeys.length === 0) {
    return <p className="text-xs text-slate-400">No diff data available</p>
  }
  return (
    <div className="grid grid-cols-2 gap-2 text-xs">
      {allKeys.map(key => {
        const b = beforeObj[key]
        const a = afterObj[key]
        const changed = JSON.stringify(b) !== JSON.stringify(a)
        return (
          <div key={key} className={`col-span-2 grid grid-cols-2 gap-2 p-1.5 rounded ${changed ? 'bg-amber-50 border border-amber-100' : ''}`}>
            <div>
              <span className="text-slate-400">{key}:</span>{' '}
              <span className={changed ? 'text-red-600 line-through' : 'text-slate-600'}>{JSON.stringify(b)}</span>
            </div>
            <div>
              <span className="text-slate-400">{key}:</span>{' '}
              <span className={changed ? 'text-emerald-600 font-medium' : 'text-slate-600'}>{JSON.stringify(a)}</span>
            </div>
          </div>
        )
      })}
    </div>
  )
}

export default function ReplayView() {
  const [expandedId, setExpandedId] = useState<number | null>(null)
  const [showPlaintext, setShowPlaintext] = useState<Record<number, boolean>>({})

  const { data: approvalsRes, isLoading: approvalsLoading } = useQuery({
    queryKey: ['replayApprovals'],
    queryFn: () => approvalApi.list({ page: 0, size: 20 }),
  })
  const approvals = approvalsRes?.data || []

  const { data: auditRes, isLoading: auditLoading } = useQuery({
    queryKey: ['replayAudit'],
    queryFn: () => auditApi.list({ page: 0, size: 20 }),
  })
  const auditLogs = auditRes?.data || []

  const togglePlaintext = (id: number) => {
    setShowPlaintext(prev => ({ ...prev, [id]: !prev[id] }))
  }

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-lg font-semibold text-slate-800">Audit Replay</h2>
        <p className="text-sm text-slate-500 mt-1">Real approval chains and audit logs from production data</p>
      </div>

      {/* Approval Chain Replay */}
      <div>
        <h2 className="text-lg font-semibold text-slate-800">Approval Chain Replay</h2>
        <p className="text-sm text-slate-500 mt-1">Live approval history with operator trace</p>
      </div>

      <div className="space-y-4">
        {approvalsLoading && (
          <div className="flex items-center justify-center py-8 text-slate-400">
            <Loader2 className="w-5 h-5 animate-spin mr-2" /> Loading approvals...
          </div>
        )}
        {approvals.map((chain: any) => (
          <Card key={chain.id}>
            <div className="flex items-center justify-between mb-4">
              <div>
                <div className="flex items-center gap-2">
                  <h3 className="text-sm font-semibold text-slate-800">{chain.type}: {chain.targetNo}</h3>
                  <Badge tone={chain.status === 'APPROVED' ? 'success' : chain.status === 'REJECTED' ? 'danger' : 'warning'}>{chain.status}</Badge>
                </div>
                <p className="text-xs text-slate-400 mt-0.5">{chain.approvalNo} · Requestor: {chain.requester}</p>
              </div>
              <span className="text-xs text-slate-400">{chain.requestedAt}</span>
            </div>

            <div className="relative">
              <div className="absolute left-4 top-0 bottom-0 w-0.5 bg-slate-200" />
              <div className="space-y-4 ml-8">
                <div className="relative">
                  <div className="absolute -left-[26px] top-1 w-3 h-3 rounded-full border-2 border-white bg-blue-500" />
                  <div className="flex items-center gap-2">
                    <span className="text-xs font-medium text-slate-700">Submitted</span>
                    <Badge tone="info">SUBMIT</Badge>
                    <span className="text-xs text-slate-400">{chain.requestedAt}</span>
                  </div>
                  <p className="text-xs text-slate-500 mt-1">{chain.requester}: {chain.comment || 'No comment'}</p>
                </div>
                {chain.approver && (
                  <div className="relative">
                    <div className={`absolute -left-[26px] top-1 w-3 h-3 rounded-full border-2 border-white ${
                      chain.status === 'APPROVED' ? 'bg-emerald-500' : chain.status === 'REJECTED' ? 'bg-red-500' : 'bg-amber-500'
                    }`} />
                    <div className="flex items-center gap-2">
                      <span className="text-xs font-medium text-slate-700">Decision</span>
                      <Badge tone={chain.status === 'APPROVED' ? 'success' : chain.status === 'REJECTED' ? 'danger' : 'warning'}>{chain.status}</Badge>
                      <span className="text-xs text-slate-400">{chain.approvedAt}</span>
                    </div>
                    <p className="text-xs text-slate-500 mt-1">{chain.approver}: {chain.comment || 'No comment'}</p>
                  </div>
                )}
              </div>
            </div>
          </Card>
        ))}
      </div>

      <div className="border-t border-slate-200 pt-6">
        <h2 className="text-lg font-semibold text-slate-800">Audit Replay</h2>
        <p className="text-sm text-slate-500 mt-1">Before/after diff from real audit logs</p>
      </div>

      <div className="space-y-4">
        {auditLoading && (
          <div className="flex items-center justify-center py-8 text-slate-400">
            <Loader2 className="w-5 h-5 animate-spin mr-2" /> Loading audit logs...
          </div>
        )}
        {auditLogs.map((log: any) => {
          const isExpanded = expandedId === log.id
          const showPlain = showPlaintext[log.id]
          const hasDiff = log.beforeSnapshot || log.afterSnapshot
          return (
            <Card key={log.id} className="overflow-hidden">
              <div className="flex items-start justify-between">
                <div className="flex items-center gap-3">
                  <div className="w-10 h-10 rounded-full bg-slate-100 flex items-center justify-center">
                    <User className="w-5 h-5 text-slate-500" />
                  </div>
                  <div>
                    <div className="flex items-center gap-2">
                      <span className="text-sm font-semibold text-slate-800">{log.operator}</span>
                      <Badge tone="info">{log.action}</Badge>
                    </div>
                    <div className="flex items-center gap-3 text-xs text-slate-500 mt-0.5">
                      <span className="flex items-center gap-1"><Clock className="w-3 h-3" />{log.createdAt}</span>
                      <span>Target: {log.entityType}:{log.entityId}</span>
                    </div>
                  </div>
                </div>
                <div className="flex items-center gap-2">
                  <Badge tone={log.result === 'SUCCESS' ? 'success' : 'danger'}>{log.result}</Badge>
                  {hasDiff && (
                    <button
                      onClick={() => setExpandedId(isExpanded ? null : log.id)}
                      className="text-xs text-primary-600 hover:text-primary-700 font-medium"
                    >
                      {isExpanded ? 'Collapse' : 'Expand'}
                    </button>
                  )}
                </div>
              </div>

              {isExpanded && hasDiff && (
                <div className="mt-4 pt-4 border-t border-slate-100 space-y-3">
                  <div>
                    <div className="flex items-center justify-between mb-2">
                      <span className="text-xs font-semibold text-slate-500 uppercase">Before / After Diff</span>
                      {log.action?.includes('MASKED') && (
                        <button
                          onClick={() => togglePlaintext(log.id)}
                          className="text-xs flex items-center gap-1 text-primary-600 hover:text-primary-700"
                        >
                          {showPlain ? <><EyeOff className="w-3 h-3" />Hide plaintext</> : <><Eye className="w-3 h-3" />Show plaintext</>}
                        </button>
                      )}
                    </div>
                    <DiffView before={log.beforeSnapshot} after={log.afterSnapshot} />
                  </div>
                </div>
              )}
            </Card>
          )
        })}
      </div>
    </div>
  )
}
