import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Activity, Search, Globe } from 'lucide-react'
import TraceTimeline, { type TraceEvent } from '@/components/business/trace/TraceTimeline'
import OutcomePanel, { type OutcomeData } from '@/components/business/trace/OutcomePanel'

// Demo trace data
const demoEvents: TraceEvent[] = [
  {
    id: 'evt-1',
    stage: 'Quote',
    stageKey: 'quote',
    status: 'success',
    timestamp: '2024-12-01 10:23:15',
    message: 'Price quote generated successfully',
    details: { sku: 'RING-001', qty: '1', unitPrice: '128000.00' },
  },
  {
    id: 'evt-2',
    stage: 'Policy Check',
    stageKey: 'policy',
    status: 'success',
    timestamp: '2024-12-01 10:23:16',
    message: 'Gold member discount applied (10%)',
    details: { discountRate: '0.10', finalPrice: '115200.00' },
  },
  {
    id: 'evt-3',
    stage: 'Connection',
    stageKey: 'connection',
    status: 'pending',
    timestamp: '2024-12-01 10:23:17',
    message: 'Awaiting payment gateway response',
    details: { gateway: 'alipay', timeout: '30s' },
  },
  {
    id: 'evt-4',
    stage: 'Outcome',
    stageKey: 'outcome',
    status: 'success',
    timestamp: '2024-12-01 10:23:45',
    message: 'Payment confirmed, order created',
    details: { orderNo: 'ORD20241201001', transactionId: 'TXN-883921' },
  },
]

const demoOutcome: OutcomeData = {
  type: 'success',
  message: 'Transaction completed successfully. Order has been created and inventory reserved.',
  allowedActions: ['View Order', 'Print Receipt', 'Send Confirmation Email', 'Track Shipment'],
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
            Trace transaction lifecycle across quote, policy, connection and outcome stages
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
          placeholder={t('common.searchTrace')}
          className="w-full pl-9 pr-4 py-2.5 rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
        />
      </div>

      {/* Outcome Panel */}
      <section>
        <h2 className="text-sm font-medium text-slate-600 dark:text-slate-300 mb-3">
          {t('trace.outcome')}
        </h2>
        <OutcomePanel outcome={demoOutcome} />
      </section>

      {/* Timeline */}
      <section>
        <h2 className="text-sm font-medium text-slate-600 dark:text-slate-300 mb-3">
          {t('trace.timeline')}
        </h2>
        <TraceTimeline events={demoEvents} currentEventId="evt-3" />
      </section>

      {/* Bilingual evidence */}
      <section className="border border-slate-200 dark:border-slate-700 rounded-xl p-4">
        <div className="flex items-center gap-2 mb-2">
          <Globe className="w-4 h-4 text-slate-400" />
          <h3 className="text-sm font-medium text-slate-600 dark:text-slate-300">
            {t('trace.localization')}
          </h3>
        </div>
        <div className="flex gap-3 text-sm">
          <a
            href="/trace?lang=en"
            className="text-primary-600 hover:underline"
            data-testid="lang-link-en"
          >
            English
          </a>
          <a
            href="/trace?lang=zh"
            className="text-primary-600 hover:underline"
            data-testid="lang-link-zh"
          >
            中文
          </a>
        </div>
      </section>
    </div>
  )
}
