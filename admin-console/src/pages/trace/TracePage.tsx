import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Activity, Search, PackageOpen } from 'lucide-react'
import TraceTimeline, { type TraceEvent } from '@/components/business/trace/TraceTimeline'
import OutcomePanel, { type OutcomeData } from '@/components/business/trace/OutcomePanel'

// Demo trace data
const demoEvents: TraceEvent[] = [
  {
    id: 'evt-1',
    stage: '报价',
    stageKey: 'quote',
    status: 'success',
    timestamp: '2024-12-01 10:23:15',
    message: '价格报价生成成功',
    details: { SKU: 'RING-001', 数量: '1', 单价: '128000.00' },
  },
  {
    id: 'evt-2',
    stage: '政策校验',
    stageKey: 'policy',
    status: 'success',
    timestamp: '2024-12-01 10:23:16',
    message: '金牌会员折扣已应用（10%）',
    details: { 折扣率: '0.10', 最终价格: '115200.00' },
  },
  {
    id: 'evt-3',
    stage: '支付连接',
    stageKey: 'connection',
    status: 'pending',
    timestamp: '2024-12-01 10:23:17',
    message: '等待支付网关响应',
    details: { 网关: '支付宝', 超时: '30秒' },
  },
  {
    id: 'evt-4',
    stage: '交易结果',
    stageKey: 'outcome',
    status: 'success',
    timestamp: '2024-12-01 10:23:45',
    message: '支付已确认，订单已创建',
    details: { 订单号: 'ORD20241201001', 交易ID: 'TXN-883921' },
  },
]

const demoOutcome: OutcomeData = {
  type: 'success',
  message: '交易已成功完成。订单已创建，库存已预留。',
  allowedActions: ['查看订单', '打印收据', '发送确认邮件', '追踪物流'],
  orderNo: 'ORD20241201001',
  traceId: 'trace-a1b2c3d4-e5f6-7890-abcd-ef1234567890',
  totalAmount: 115200.00,
  createdAt: '2024-12-01 10:23:45',
}

export default function TracePage() {
  const { t } = useTranslation()
  const [searchQuery, setSearchQuery] = useState('')

  return (
    <div className="space-y-6">
      {/* Header */}
      <div className="flex items-center gap-3">
        <div className="w-10 h-10 rounded-lg bg-primary-50 dark:bg-primary-900/30 flex items-center justify-center">
          <Activity className="w-5 h-5 text-primary-600" />
        </div>
        <div>
          <h1 className="text-xl font-semibold text-slate-800 dark:text-slate-100">
            {t('trace.title')}
          </h1>
          <p className="text-sm text-slate-500">
            {t('trace.subtitle')}
          </p>
        </div>
      </div>

      {/* Search */}
      <div className="relative">
        <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-slate-400" />
        <input
          type="text"
          value={searchQuery}
          onChange={(e) => setSearchQuery(e.target.value)}
          placeholder={t('trace.searchTracePlaceholder')}
          data-testid="trace-search-input"
          className="w-full pl-9 pr-4 py-2.5 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
        />
      </div>

      {/* Filtered results or all */}
      {(() => {
        const filteredEvents = searchQuery.trim()
          ? demoEvents.filter(
              (e) =>
                e.id.toLowerCase().includes(searchQuery.toLowerCase()) ||
                e.stage.toLowerCase().includes(searchQuery.toLowerCase()) ||
                (e.message && e.message.toLowerCase().includes(searchQuery.toLowerCase()))
            )
          : demoEvents

        const hasOutcomeMatch = searchQuery.trim()
          ? demoOutcome.orderNo?.toLowerCase().includes(searchQuery.toLowerCase()) ||
            demoOutcome.traceId?.toLowerCase().includes(searchQuery.toLowerCase())
          : true

        const isEmpty = filteredEvents.length === 0 && !hasOutcomeMatch

        if (isEmpty) {
          return (
            <div className="bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-700 rounded-xl p-8 text-center" data-testid="trace-empty-state">
              <PackageOpen className="w-8 h-8 text-slate-300 mx-auto mb-2" />
              <p className="text-sm text-slate-500 font-medium">{t('trace.noResults')}</p>
              <p className="text-xs text-slate-400 mt-1">{t('trace.searchHint')}</p>
            </div>
          )
        }

        return (
          <>
            {/* Outcome Panel */}
            {hasOutcomeMatch && (
              <section>
                <h2 className="text-sm font-medium text-slate-600 dark:text-slate-300 mb-3">
                  {t('trace.outcome')}
                </h2>
                <OutcomePanel outcome={demoOutcome} />
              </section>
            )}

            {/* Timeline */}
            <section>
              <h2 className="text-sm font-medium text-slate-600 dark:text-slate-300 mb-3">
                {t('trace.timeline')}
              </h2>
              <TraceTimeline
                events={filteredEvents}
                currentEventId={filteredEvents.find((e) => e.status === 'pending')?.id || undefined}
              />
            </section>
          </>
        )
      })()}

    </div>
  )
}
