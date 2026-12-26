import { useTranslation } from 'react-i18next'
import { AlertTriangle, RefreshCw } from 'lucide-react'
import Button from '@/components/ui/Button'
import type { MonitoringDomainSection, MonitoringDomainSummary } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatInteger, isNum } from './monitoringFormat'

interface SmallTile {
  label: string
  value: number | null | undefined
  danger?: boolean
}

function DomainBlock({
  title,
  section,
  tiles,
  id,
}: {
  title: string
  section?: MonitoringDomainSection
  tiles: SmallTile[]
  id: string
}) {
  const { t } = useTranslation()
  const available = section?.available === true
  return (
    <div className="rounded-md border border-surface-border bg-surface-card p-3">
      <h3 id={id} className="text-sm font-semibold text-surface-ink">{title}</h3>
      {available ? (
        <div className="mt-2 grid grid-cols-2 gap-2 sm:grid-cols-3">
          {tiles.map((tile) => (
            <div key={tile.label} className="rounded-md border border-surface-border bg-surface-page p-2">
              <div className="text-xs text-surface-muted">{tile.label}</div>
              <div
                className={`mt-0.5 text-sm font-semibold tabular-nums ${!isNum(tile.value) ? 'text-surface-muted' : tile.danger ? 'text-status-error' : 'text-surface-ink'}`}
              >
                {isNum(tile.value) ? formatInteger(tile.value) : '—'}
              </div>
            </div>
          ))}
        </div>
      ) : (
        <p className="mt-2 inline-flex items-start gap-1.5 text-xs text-surface-muted">
          <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0 text-status-warning" aria-hidden="true" />
          {t('monitoring.sectionError', {
            error: section?.error || 'UNAVAILABLE',
            defaultValue: 'Unavailable: {{error}}',
          })}
        </p>
      )}
    </div>
  )
}

/**
 * Tenant-scoped business volume & failure summary (orders, payment intents, reconciliation,
 * returns, pending events). Every section reports its own availability — an unavailable
 * section shows the reason instead of zeros.
 */
export function DomainSummarySections({
  summary,
  loading = false,
  isError = false,
  error,
  onRetry,
}: {
  summary?: MonitoringDomainSummary
  loading?: boolean
  isError?: boolean
  error?: unknown
  onRetry?: () => void
}) {
  const { t } = useTranslation()
  if (loading && !summary) {
    return (
      <section className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5">
        <p className="text-xs text-surface-muted" role="status">
          {t('monitoring.loading', { defaultValue: 'Loading monitoring data…' })}
        </p>
      </section>
    )
  }
  if (isError && !summary) {
    return (
      <section className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5">
        <p className="text-xs text-status-warning">
          {apiErrorMessage(error, t, 'monitoring.loadFailed')}
        </p>
        {onRetry && (
          <Button size="sm" variant="secondary" className="mt-2" onClick={onRetry}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            {t('common.retry', { defaultValue: 'Retry' })}
          </Button>
        )}
      </section>
    )
  }
  if (!summary) return null

  const orders = summary.orders?.data || {}
  const payments = summary.payments?.data || {}
  const reconciliation = summary.reconciliation?.data || {}
  const reconCounts = (reconciliation.counts && typeof reconciliation.counts === 'object') ? reconciliation.counts : {}
  const returns = summary.returns?.data || {}
  const pending = summary.pendingEvents?.data || {}

  return (
    <section
      aria-labelledby="monitoring-business-title"
      className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
    >
      <div>
        <h2 id="monitoring-business-title" className="text-base font-semibold text-surface-ink">
          {t('monitoring.business', { defaultValue: 'Business volume & failures' })}
        </h2>
        <p className="mt-1 text-xs leading-relaxed text-surface-muted">
          {t('monitoring.businessHint', {
            defaultValue: 'Tenant-scoped volume and failure counts from the owning services; unavailable sections show the reason.',
          })}
        </p>
      </div>
      <div className="grid grid-cols-1 gap-3 lg:grid-cols-2">
        <DomainBlock
          id="monitoring-domain-orders"
          title={t('monitoring.domainOrders', { defaultValue: 'Orders' })}
          section={summary.orders}
          tiles={[
            { label: t('monitoring.ordersTotal', { defaultValue: 'Total orders' }), value: orders.totalOrders },
            { label: t('monitoring.pendingPaymentOrders', { defaultValue: 'Pending payment' }), value: orders.pendingPaymentOrders },
            { label: t('monitoring.highRiskOrders', { defaultValue: 'Risk review' }), value: orders.highRiskOrders, danger: isNum(orders.highRiskOrders) && orders.highRiskOrders > 0 },
          ]}
        />
        <DomainBlock
          id="monitoring-domain-payments"
          title={t('monitoring.domainPayments', { defaultValue: 'Payment intents' })}
          section={summary.payments}
          tiles={[
            { label: t('monitoring.paymentTotal', { defaultValue: 'Total intents' }), value: payments.total },
            { label: t('monitoring.paymentSucceeded', { defaultValue: 'Succeeded' }), value: payments.succeeded },
            { label: t('monitoring.paymentFailed', { defaultValue: 'Failed' }), value: payments.failed, danger: isNum(payments.failed) && payments.failed > 0 },
            { label: t('monitoring.paymentUnknown', { defaultValue: 'Unknown' }), value: payments.unknown, danger: isNum(payments.unknown) && payments.unknown > 0 },
            { label: t('monitoring.paymentProcessing', { defaultValue: 'Processing' }), value: payments.processing },
          ]}
        />
        <DomainBlock
          id="monitoring-domain-reconciliation"
          title={t('monitoring.domainReconciliation', { defaultValue: 'Reconciliation' })}
          section={summary.reconciliation}
          tiles={[
            { label: t('monitoring.reconciliationTotal', { defaultValue: 'Records' }), value: reconciliation.total },
            { label: t('monitoring.reconciliationMatched', { defaultValue: 'Matched' }), value: reconCounts.MATCHED },
            {
              label: t('monitoring.reconciliationDiscrepancy', { defaultValue: 'Discrepancies' }),
              value: reconCounts.DISCREPANCY,
              danger: isNum(reconCounts.DISCREPANCY) && reconCounts.DISCREPANCY > 0,
            },
            { label: t('monitoring.reconciliationUnmatched', { defaultValue: 'Unmatched' }), value: reconCounts.UNMATCHED, danger: isNum(reconCounts.UNMATCHED) && reconCounts.UNMATCHED > 0 },
          ]}
        />
        <DomainBlock
          id="monitoring-domain-returns"
          title={t('monitoring.domainReturns', { defaultValue: 'Returns & refunds' })}
          section={summary.returns}
          tiles={[
            { label: t('monitoring.returnsPending', { defaultValue: 'Pending' }), value: returns.pending },
            { label: t('monitoring.returnsRefundPending', { defaultValue: 'Refund pending' }), value: returns.refundPending },
            {
              label: t('monitoring.returnsRefundFailed', { defaultValue: 'Refund failed' }),
              value: returns.refundFailed,
              danger: isNum(returns.refundFailed) && returns.refundFailed > 0,
            },
            { label: t('monitoring.returnsRefunded', { defaultValue: 'Refunded' }), value: returns.refunded },
          ]}
        />
        <DomainBlock
          id="monitoring-domain-pending-events"
          title={t('monitoring.domainPendingEvents', { defaultValue: 'Pending events' })}
          section={summary.pendingEvents}
          tiles={[
            { label: t('monitoring.pendingEvents', { defaultValue: 'Pending' }), value: pending.pending },
            { label: t('monitoring.pendingEventsRetrying', { defaultValue: 'Retrying' }), value: pending.retrying },
            { label: t('monitoring.pendingEventsFailed', { defaultValue: 'Failed' }), value: pending.failed, danger: isNum(pending.failed) && pending.failed > 0 },
            { label: t('monitoring.pendingEventsCancelled', { defaultValue: 'Cancelled' }), value: pending.cancelled },
          ]}
        />
      </div>
    </section>
  )
}
