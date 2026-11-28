import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { AlertTriangle, RotateCcw, RefreshCw, Loader2 } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import { avApi } from '@/services/api'

interface Span {
  id: string
  name: string
  service: string
  type: 'http' | 'grpc' | 'mq' | 'db'
  startMs: number
  durationMs: number
  status: 'ok' | 'error' | 'retry'
  retries?: number
  parentId?: string
}

const typeColor: Record<string, string> = {
  http: '#3b82f6',
  grpc: '#8b5cf6',
  mq: '#10b981',
  db: '#f59e0b',
}

const typeLabel: Record<string, string> = {
  http: 'HTTP',
  grpc: 'gRPC',
  mq: 'MQ',
  db: 'DB',
}

export default function OtelWaterfallView() {
  const { t } = useTranslation()
  const [selectedSpan, setSelectedSpan] = useState<string | null>(null)

  const { data: tracesRes, isLoading, refetch } = useQuery({
    queryKey: ['avTraces'],
    queryFn: () => avApi.traces(),
    refetchInterval: 5000,
  })
  const spans = tracesRes?.data || []

  const totalDuration = Math.max(...spans.map(s => s.startMs + s.durationMs), 1)

  const getDepth = (span: Span, allSpans: Span[]): number => {
    if (!span.parentId) return 0
    const parent = allSpans.find(s => s.id === span.parentId)
    return parent ? getDepth(parent, allSpans) + 1 : 0
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-lg font-semibold text-slate-800">L2 Distributed Trace Waterfall</h2>
          <p className="text-sm text-slate-500 mt-1">
            TraceId: trace-{new Date().toISOString().slice(0,10).replace(/-/g,'')}-ord-001 · Total: {totalDuration}ms
            {isLoading && <span className="ml-2 text-primary-500 inline-flex items-center gap-1"><Loader2 className="w-3 h-3 animate-spin" />Refreshing</span>}
          </p>
        </div>
        <div className="flex items-center gap-3">
          <button
            onClick={() => refetch()}
            className="text-xs flex items-center gap-1 text-primary-600 hover:text-primary-700 border border-primary-200 rounded-md px-2 py-1 hover:bg-primary-50"
          >
            <RefreshCw className="w-3 h-3" /> Refresh
          </button>
          <div className="flex items-center gap-3 text-xs">
            {Object.entries(typeColor).map(([t, c]) => (
              <span key={t} className="flex items-center gap-1">
                <span className="w-2 h-2 rounded-full" style={{ background: c }} />
                {typeLabel[t]}
              </span>
            ))}
          </div>
        </div>
      </div>

      <Card>
        <div className="space-y-2">
          {/* Timeline header */}
          <div className="flex items-center text-xs text-slate-400 border-b border-slate-100 pb-2">
            <span className="w-48 flex-shrink-0">Span</span>
            <span className="w-20 flex-shrink-0">Service</span>
            <span className="w-16 flex-shrink-0">Type</span>
            <div className="flex-1 relative h-4">
              {Array.from({ length: 6 }).map((_, i) => (
                <span key={i} className="absolute text-[10px]" style={{ left: `${(i / 5) * 100}%` }}>
                  {Math.round((totalDuration * i) / 5)}ms
                </span>
              ))}
            </div>
          </div>

          {/* Spans */}
          {spans.map((span: Span) => {
            const depth = getDepth(span, spans)
            const isSelected = selectedSpan === span.id
            return (
              <div
                key={span.id}
                className={`flex items-center text-xs py-1.5 rounded cursor-pointer transition-colors ${isSelected ? 'bg-primary-50' : 'hover:bg-slate-50'}`}
                onClick={() => setSelectedSpan(isSelected ? null : span.id)}
              >
                <span className="w-48 flex-shrink-0 pl-2" style={{ paddingLeft: `${8 + depth * 16}px` }}>
                  <span className="font-medium text-slate-700">{span.name}</span>
                  {span.retries && <Badge tone="warning" className="ml-1">{span.retries} retries</Badge>}
                </span>
                <span className="w-20 flex-shrink-0 text-slate-500">{span.service}</span>
                <span className="w-16 flex-shrink-0">
                  <span className="flex items-center gap-1">
                    <span className="w-1.5 h-1.5 rounded-full" style={{ background: typeColor[span.type] }} />
                    {typeLabel[span.type]}
                  </span>
                </span>
                <div className="flex-1 relative h-6">
                  <div
                    className={`absolute top-1 h-4 rounded ${span.status === 'error' ? 'bg-red-400' : span.status === 'retry' ? 'bg-amber-400' : 'bg-blue-400'} opacity-80`}
                    style={{
                      left: `${(span.startMs / totalDuration) * 100}%`,
                      width: `${Math.max(2, (span.durationMs / totalDuration) * 100)}%`,
                    }}
                    title={`${span.durationMs}ms`}
                  />
                </div>
                <span className={`w-12 text-right flex-shrink-0 ${span.status === 'error' ? 'text-red-600' : span.status === 'retry' ? 'text-amber-600' : 'text-slate-500'}`}>
                  {span.durationMs}ms
                </span>
              </div>
            )
          })}
        </div>
      </Card>

      {selectedSpan && (
        <Card title={t('av.spanDetails')}>
          {(() => {
            const span = spans.find((s: Span) => s.id === selectedSpan)
            if (!span) return null
            return (
              <div className="grid grid-cols-2 md:grid-cols-4 gap-4 text-sm">
                <div>
                  <p className="text-xs text-slate-400">Name</p>
                  <p className="font-medium text-slate-700">{span.name}</p>
                </div>
                <div>
                  <p className="text-xs text-slate-400">Service</p>
                  <p className="font-medium text-slate-700">{span.service}</p>
                </div>
                <div>
                  <p className="text-xs text-slate-400">Duration</p>
                  <p className="font-medium text-slate-700">{span.durationMs}ms</p>
                </div>
                <div>
                  <p className="text-xs text-slate-400">Status</p>
                  <Badge tone={span.status === 'ok' ? 'success' : span.status === 'retry' ? 'warning' : 'danger'}>{span.status}</Badge>
                </div>
                {span.retries && (
                  <div className="col-span-4">
                    <div className="flex items-center gap-2 text-amber-700 bg-amber-50 p-2 rounded">
                      <RotateCcw className="w-4 h-4" />
                      <span className="text-xs">Retried {span.retries} times before success</span>
                    </div>
                  </div>
                )}
                {span.status === 'error' && (
                  <div className="col-span-4">
                    <div className="flex items-center gap-2 text-red-700 bg-red-50 p-2 rounded">
                      <AlertTriangle className="w-4 h-4" />
                      <span className="text-xs">SMS provider timeout after 20s — downstream impact: notification queue lag +120s</span>
                    </div>
                  </div>
                )}
              </div>
            )
          })()}
        </Card>
      )}
    </div>
  )
}
