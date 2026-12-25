import { useMemo } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle, ArrowLeft, RefreshCw } from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import StatusBadge from '@/components/ui/StatusBadge'
import { RuntimeMetricsSections } from '@/components/business/monitoring/RuntimeMetricsSections'
import { useRuntimeMetrics } from '@/components/business/monitoring/useMonitoringQueries'
import { integrationApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { toast } from '@/utils/toast'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import { deriveHealth, operationActionLabel } from '@/components/business/integration/integrationUtils'

function isCheckFailed(check: any): boolean {
  const status = String(check?.status || '').toLowerCase()
  return status !== 'healthy' && status !== 'up'
}

function isOperationFailed(op: any): boolean {
  const status = String(op?.operationStatus || op?.status || '').toUpperCase()
  if (status === 'SKIPPED') return false
  return status === 'FAILED' || op?.success !== true
}

function operationStatusLabel(op: any): { label: string; failed: boolean } {
  const status = String(op?.operationStatus || op?.status || '').toUpperCase()
  if (status === 'SKIPPED') return { label: 'SKIPPED', failed: false }
  if (isOperationFailed(op)) return { label: 'FAILED', failed: true }
  return { label: op?.operationStatus || op?.status || 'SUCCESS', failed: false }
}

/**
 * Per-connector ops monitoring detail page (entered from Runtime & Governance).
 * Shows the real probe health, persisted live probe history, connector operation
 * history with failure counts, and the host runtime's actuator monitoring snapshot.
 */
export default function ConnectorMonitorPage() {
  const { connectorId = '' } = useParams<{ connectorId: string }>()
  const id = decodeURIComponent(connectorId)
  const { t } = useTranslation()
  const navigate = useNavigate()

  const landscapeQuery = useQuery({
    queryKey: ['ic-monitor-landscape'],
    queryFn: () => integrationApi.landscape(),
    retry: false,
    refetchInterval: 30000,
    staleTime: 10000,
  })
  const checksQuery = useQuery({
    queryKey: ['ic-monitor-checks', id],
    queryFn: () => integrationApi.healthChecks({ connectorId: id, limit: 50 }),
    enabled: Boolean(id),
    retry: false,
    refetchInterval: 30000,
    staleTime: 10000,
  })
  const operationsQuery = useQuery({
    queryKey: ['ic-monitor-operations', id],
    queryFn: () => integrationApi.operations({ connectorId: id, limit: 50 }),
    enabled: Boolean(id),
    retry: false,
    refetchInterval: 30000,
    staleTime: 10000,
  })
  const metricsQuery = useRuntimeMetrics()
  const lifecycleHistoryQuery = useQuery({
    queryKey: ['ic-monitor-lifecycle', id],
    queryFn: () => integrationApi.connectorLifecycleHistory(id, 20),
    enabled: Boolean(id),
    retry: false,
    refetchInterval: 30000,
  })

  const connectors = Array.isArray(landscapeQuery.data) ? landscapeQuery.data : []
  const connector = connectors.find((item: any) => item.id === id || item.connectorId === id)
  const connectorType = String(connector?.type || '').toLowerCase()
  const isCarrierConnector = connectorType === 'logistics' || connectorType === 'carrier'
  const isMarketplaceConnector = connectorType === 'channel' || connectorType === 'marketplace'
  const qc = useQueryClient()
  const canSyncMirror = usePermission('ic:adapter:config')

  const carrierEventsQuery = useQuery({
    queryKey: ['ic-carrier-tracking-events', id],
    queryFn: () => integrationApi.carrierTrackingEvents(),
    enabled: Boolean(id) && isCarrierConnector,
    retry: false,
  })
  const carrierAnomaliesQuery = useQuery({
    queryKey: ['ic-carrier-anomalies', id],
    queryFn: () => integrationApi.carrierAnomalies(),
    enabled: Boolean(id) && isCarrierConnector,
    retry: false,
  })
  const marketplaceMirrorQuery = useQuery({
    queryKey: ['ic-marketplace-mirror', id],
    queryFn: () => integrationApi.marketplaceMirror(),
    enabled: Boolean(id) && isMarketplaceConnector,
    retry: false,
  })
  const marketplaceDiscrepanciesQuery = useQuery({
    queryKey: ['ic-marketplace-discrepancies', id],
    queryFn: () => integrationApi.marketplaceDiscrepancies(),
    enabled: Boolean(id) && isMarketplaceConnector,
    retry: false,
  })
  const syncMirrorMut = useMutation({
    mutationFn: () => integrationApi.syncMarketplaceMirror(),
    onSuccess: (data) => {
      toast.success(t('monitoring.mirror.syncDone', { defaultValue: 'Marketplace mirror synced', count: data?.total ?? 0 }))
      void qc.invalidateQueries({ queryKey: ['ic-marketplace-mirror'] })
      void qc.invalidateQueries({ queryKey: ['ic-marketplace-discrepancies'] })
    },
    onError: (e) => toast.error(apiErrorMessage(e, t, 'monitoring.mirror.syncFailed')),
  })
  const asRows = (value: any): any[] => Array.isArray(value) ? value : Array.isArray(value?.data) ? value.data : []
  const carrierEvents = asRows(carrierEventsQuery.data)
  const carrierAnomalies = asRows(carrierAnomaliesQuery.data)
  const carrierDisplayRows = (() => {
    const seen = new Set<string>()
    const merged: any[] = []
    for (const row of [...carrierAnomalies, ...carrierEvents]) {
      const key = String(row.id ?? row.eventId ?? `${row.trackingNo}:${row.status}`)
      if (seen.has(key)) continue
      seen.add(key)
      merged.push(row)
    }
    return merged
  })()
  const mirrorRows = asRows(marketplaceMirrorQuery.data)
  const mirrorDiscrepancies = asRows(marketplaceDiscrepanciesQuery.data)
  const checks = Array.isArray(checksQuery.data) ? checksQuery.data : []
  const operations = Array.isArray(operationsQuery.data) ? operationsQuery.data : []
  const lifecycleHistory = Array.isArray(lifecycleHistoryQuery.data) ? lifecycleHistoryQuery.data : []

  const failedChecks = useMemo(() => checks.filter(isCheckFailed), [checks])
  const failedOperations = useMemo(() => operations.filter(isOperationFailed), [operations])

  const failures = useMemo(() => {
    const checkFailures = failedChecks.map((check: any) => ({
      kind: 'probe' as const,
      time: String(check.checkedAt || ''),
      title: String(check.reason || check.status || 'unhealthy'),
      detail: String(check.detail || ''),
    }))
    const opFailures = failedOperations.map((op: any) => ({
      kind: 'operation' as const,
      time: String(op.operatedAt || ''),
      title: operationActionLabel(String(op.action || '-'), t),
      detail: String(op.message || ''),
    }))
    return [...checkFailures, ...opFailures].sort((a, b) => b.time.localeCompare(a.time)).slice(0, 10)
  }, [failedChecks, failedOperations, t])

  const hostRuntime = String(connector?.type || '').toLowerCase() === 'payment' ? 'payment-runtime' : 'integration-runtime'
  const hostTarget = useMemo(
    () => (metricsQuery.data?.targets || []).find((item) => item.service === hostRuntime) ?? null,
    [metricsQuery.data, hostRuntime],
  )

  const refresh = () => {
    void landscapeQuery.refetch()
    void checksQuery.refetch()
    void operationsQuery.refetch()
    void metricsQuery.refetch()
  }

  const listPath = '/ic/landscape?tab=runtime'
  const title = connector?.name || id
  const health = connector ? deriveHealth(connector, t) : null
  const connectorTypeLabel = connector
    ? t(`integration.types.${connector.type}`, { defaultValue: String(connector.type || '').toUpperCase() })
    : ''

  const header = (
    <PageHeader
      eyebrow={`${t('menu.platformOperations')} / ${t('integration.tabs.runtime', { defaultValue: 'Runtime & Governance' })}`}
      title={title}
      meta={(
        <Button size="sm" variant="ghost" onClick={() => navigate(listPath)}>
          <ArrowLeft className="h-4 w-4" aria-hidden="true" />
          {t('monitoring.connector.backToRuntime', { defaultValue: 'Back to Runtime & Governance' })}
        </Button>
      )}
      actions={(
        <Button
          size="sm"
          variant="secondary"
          loading={landscapeQuery.isFetching || checksQuery.isFetching || operationsQuery.isFetching}
          onClick={refresh}
        >
          <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
          {t('monitoring.refresh', { defaultValue: 'Refresh' })}
        </Button>
      )}
    />
  )

  if (landscapeQuery.isLoading && !landscapeQuery.data) {
    return (
      <div className="space-y-6">
        {header}
        <PageState state="loading" />
      </div>
    )
  }
  if (landscapeQuery.isError && !landscapeQuery.data) {
    return (
      <div className="space-y-6">
        {header}
        <EmptyState
          variant="error"
          description={apiErrorMessage(landscapeQuery.error, t, 'integration.loadFailed')}
          onRetry={() => void landscapeQuery.refetch()}
        />
      </div>
    )
  }
  if (!connector) {
    return (
      <div className="space-y-6">
        {header}
        <div className="space-y-3">
          <EmptyState
            variant="empty"
            title={t('monitoring.connector.notFound', { defaultValue: 'Adapter not found' })}
            description={t('monitoring.connector.notFoundDesc', {
              id,
              defaultValue: 'No adapter with id "{{id}}" was found in the current scope.',
            })}
          />
          <Button size="sm" variant="secondary" onClick={() => navigate(listPath)}>
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            {t('monitoring.connector.backToRuntime', { defaultValue: 'Back to Runtime & Governance' })}
          </Button>
        </div>
      </div>
    )
  }

  const summaryTiles = [
    {
      label: t('monitoring.connector.probes', { defaultValue: 'Live probes' }),
      value: String(checks.length),
      tone: 'default' as const,
    },
    {
      label: t('monitoring.connector.failedProbes', { defaultValue: 'Failed probes' }),
      value: String(failedChecks.length),
      tone: failedChecks.length > 0 ? 'danger' as const : 'default' as const,
    },
    {
      label: t('monitoring.connector.operations', { defaultValue: 'Operations' }),
      value: String(operations.length),
      tone: 'default' as const,
    },
    {
      label: t('monitoring.connector.failedOperations', { defaultValue: 'Failed operations' }),
      value: String(failedOperations.length),
      tone: failedOperations.length > 0 ? 'danger' as const : 'default' as const,
    },
  ]

  return (
    <div className="space-y-6">
      {header}

      <section
        aria-labelledby="connector-monitor-overview"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <h2 id="connector-monitor-overview" className="text-base font-semibold text-surface-ink">
          {t('monitoring.connector.overview', { defaultValue: 'Adapter health & activity' })}
        </h2>
        <div className="flex flex-wrap items-center gap-2">
          {health && <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />}
          <Badge tone="default" size="sm">{connectorTypeLabel}</Badge>
          <span className="font-mono text-xs text-surface-muted">{connector.id}</span>
          {connector.simulated === true && (
            <Badge tone="warning" size="sm">{t('integration.simulated', { defaultValue: 'Simulated' })}</Badge>
          )}
        </div>
        <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
          {summaryTiles.map((tile) => (
            <div key={tile.label} className="rounded-md border border-surface-border bg-surface-card p-3">
              <div className="text-xs text-surface-muted">{tile.label}</div>
              <div className={`mt-1 text-lg font-semibold tabular-nums ${tile.tone === 'danger' && Number(tile.value) > 0 ? 'text-status-error' : 'text-surface-ink'}`}>
                {tile.value}
              </div>
            </div>
          ))}
        </div>
        <dl className="grid grid-cols-1 gap-x-4 gap-y-2 border-t border-surface-border/60 pt-3 text-xs sm:grid-cols-2 lg:grid-cols-4">
          <div>
            <dt className="text-surface-muted">{t('monitoring.probeLatency', { defaultValue: 'Probe latency' })}</dt>
            <dd className="mt-0.5 text-surface-ink tabular-nums">
              {typeof connector.responseTimeMs === 'number' ? `${connector.responseTimeMs} ms` : '—'}
            </dd>
          </div>
          <div>
            <dt className="text-surface-muted">{t('monitoring.checkedAt', { defaultValue: 'Checked at' })}</dt>
            <dd className="mt-0.5 text-surface-ink">
              {connector.lastCheckedAt ? formatDateTime(connector.lastCheckedAt) : t('integration.neverProbed', { defaultValue: 'Never probed' })}
            </dd>
          </div>
          <div>
            <dt className="text-surface-muted">{t('monitoring.source', { defaultValue: 'Source' })}</dt>
            <dd className="mt-0.5 break-all font-mono text-surface-secondary">{connector.healthSource || connector.source || '—'}</dd>
          </div>
          <div>
            <dt className="text-surface-muted">{t('monitoring.connector.lastOperation', { defaultValue: 'Last operation' })}</dt>
            <dd className="mt-0.5 text-surface-ink">
              {connector.lastOperation
                ? `${operationActionLabel(String(connector.lastOperation.action || '-'), t)} · ${connector.lastOperation.success === true ? t('monitoring.connector.success', { defaultValue: 'Success' }) : t('monitoring.connector.failed', { defaultValue: 'Failed' })}${connector.lastOperation.timestamp ? ` · ${formatDateTime(connector.lastOperation.timestamp)}` : ''}`
                : '—'}
            </dd>
          </div>
        </dl>
        {connector.healthDetail && (
          <p className="rounded-md border border-surface-border bg-surface-page p-2 text-xs text-surface-secondary break-words">
            {connector.healthDetail}
          </p>
        )}
      </section>

      <section
        aria-labelledby="connector-monitor-failures"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div>
          <h2 id="connector-monitor-failures" className="text-base font-semibold text-surface-ink">
            {t('monitoring.connector.failures', { defaultValue: 'Failures' })}
          </h2>
          <p className="mt-1 text-xs leading-relaxed text-surface-muted">
            {t('monitoring.connector.failuresHint', {
              defaultValue: 'Failed live probes and failed adapter operations recorded for this adapter (latest first).',
            })}
          </p>
        </div>
        {checksQuery.isError && !checksQuery.data && operationsQuery.isError && !operationsQuery.data ? (
          <p className="inline-flex items-start gap-1.5 text-xs text-status-warning">
            <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            {apiErrorMessage(checksQuery.error, t, 'integration.healthChecksLoadFailed')}
          </p>
        ) : failures.length === 0 ? (
          <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-muted">
            {t('monitoring.connector.noFailures', { defaultValue: 'No failures recorded.' })}
          </p>
        ) : (
          <ul className="space-y-2">
            {failures.map((failure, index) => (
              <li key={`${failure.kind}-${failure.time}-${index}`} className="flex flex-wrap items-start justify-between gap-2 rounded-md border border-surface-border bg-surface-page p-3">
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <Badge tone={failure.kind === 'probe' ? 'warning' : 'danger'} size="sm">
                      {failure.kind === 'probe'
                        ? t('monitoring.connector.probeFailure', { defaultValue: 'Probe' })
                        : t('monitoring.connector.operationFailure', { defaultValue: 'Operation' })}
                    </Badge>
                    <span className="text-xs font-medium text-surface-ink break-words">{failure.title}</span>
                  </div>
                  {failure.detail && <p className="mt-1 break-words text-xs text-surface-secondary">{failure.detail}</p>}
                </div>
                <span className="text-xs text-surface-muted tabular-nums">{failure.time ? formatDateTime(failure.time) : '—'}</span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <section
        aria-labelledby="connector-monitor-probes"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <h2 id="connector-monitor-probes" className="text-base font-semibold text-surface-ink">
          {t('monitoring.connector.probeHistory', { defaultValue: 'Live probe history' })}
        </h2>
        {checksQuery.isLoading && !checksQuery.data ? (
          <PageState state="loading" compact />
        ) : checksQuery.isError && !checksQuery.data ? (
          <EmptyState variant="error" compact description={apiErrorMessage(checksQuery.error, t, 'integration.healthChecksLoadFailed')} onRetry={() => void checksQuery.refetch()} />
        ) : checks.length === 0 ? (
          <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-muted">
            {t('monitoring.connector.noProbes', { defaultValue: 'No live probe history recorded yet.' })}
          </p>
        ) : (
          <div className="overflow-x-auto max-w-full">
            <table className="w-full min-w-[640px] text-sm">
              <caption className="sr-only">{t('monitoring.connector.probeHistory', { defaultValue: 'Live probe history' })}</caption>
              <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
                <tr>
                  <th scope="col" className="px-3 py-2 text-left font-medium">{t('monitoring.connector.colTime', { defaultValue: 'Time' })}</th>
                  <th scope="col" className="px-3 py-2 text-left font-medium">{t('monitoring.connector.colStatus', { defaultValue: 'Status' })}</th>
                  <th scope="col" className="px-3 py-2 text-right font-medium">{t('monitoring.connector.colLatency', { defaultValue: 'Latency' })}</th>
                  <th scope="col" className="px-3 py-2 text-left font-medium">{t('monitoring.source', { defaultValue: 'Source' })}</th>
                  <th scope="col" className="px-3 py-2 text-left font-medium">{t('monitoring.connector.colReason', { defaultValue: 'Reason' })}</th>
                  <th scope="col" className="px-3 py-2 text-left font-medium">{t('monitoring.connector.colDetail', { defaultValue: 'Detail' })}</th>
                </tr>
              </thead>
              <tbody>
                {checks.map((check: any, index: number) => {
                  const failed = isCheckFailed(check)
                  return (
                    <tr key={check.id ?? index} className="border-b border-surface-border/60 last:border-b-0">
                      <td className="px-3 py-2 text-xs text-surface-muted whitespace-nowrap">{check.checkedAt ? formatDateTime(check.checkedAt) : '—'}</td>
                      <td className="px-3 py-2">
                        <Badge tone={failed ? 'danger' : 'success'} size="sm">{String(check.status || 'unknown')}</Badge>
                      </td>
                      <td className="px-3 py-2 text-right text-xs tabular-nums text-surface-secondary">
                        {typeof check.latencyMs === 'number' ? `${check.latencyMs} ms` : '—'}
                      </td>
                      <td className="px-3 py-2 text-xs text-surface-secondary break-all">{check.source || '—'}</td>
                      <td className="px-3 py-2 text-xs text-surface-muted">{check.reason || '—'}</td>
                      <td className="px-3 py-2 text-xs text-surface-muted break-words">{check.detail || '—'}</td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section
        aria-labelledby="connector-monitor-operations"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <h2 id="connector-monitor-operations" className="text-base font-semibold text-surface-ink">
          {t('monitoring.connector.operationHistory', { defaultValue: 'Adapter operation history' })}
        </h2>
        {operationsQuery.isLoading && !operationsQuery.data ? (
          <PageState state="loading" compact />
        ) : operationsQuery.isError && !operationsQuery.data ? (
          <EmptyState variant="error" compact description={apiErrorMessage(operationsQuery.error, t, 'integration.operationsLoadFailed')} onRetry={() => void operationsQuery.refetch()} />
        ) : operations.length === 0 ? (
          <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-muted">
            {t('monitoring.connector.noOperations', { defaultValue: 'No operations recorded yet.' })}
          </p>
        ) : (
          <div className="overflow-x-auto max-w-full">
            <table className="w-full min-w-[640px] text-sm">
              <caption className="sr-only">{t('monitoring.connector.operationHistory', { defaultValue: 'Adapter operation history' })}</caption>
              <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
                <tr>
                  <th scope="col" className="px-3 py-2 text-left font-medium">{t('monitoring.connector.colTime', { defaultValue: 'Time' })}</th>
                  <th scope="col" className="px-3 py-2 text-left font-medium">{t('monitoring.connector.colAction', { defaultValue: 'Action' })}</th>
                  <th scope="col" className="px-3 py-2 text-left font-medium">{t('monitoring.connector.colResult', { defaultValue: 'Result' })}</th>
                  <th scope="col" className="px-3 py-2 text-left font-medium">{t('monitoring.connector.colMessage', { defaultValue: 'Message' })}</th>
                  <th scope="col" className="px-3 py-2 text-left font-medium">{t('monitoring.connector.colActor', { defaultValue: 'Actor' })}</th>
                </tr>
              </thead>
              <tbody>
                {operations.map((op: any, index: number) => {
                  const status = operationStatusLabel(op)
                  return (
                    <tr key={op.id ?? index} className="border-b border-surface-border/60 last:border-b-0">
                      <td className="px-3 py-2 text-xs text-surface-muted whitespace-nowrap">{op.operatedAt ? formatDateTime(op.operatedAt) : '—'}</td>
                      <td className="px-3 py-2 text-xs text-surface-ink">{operationActionLabel(String(op.action || '-'), t)}</td>
                      <td className="px-3 py-2">
                        <Badge tone={status.failed ? 'danger' : 'success'} size="sm">{status.label}</Badge>
                      </td>
                      <td className="px-3 py-2 text-xs text-surface-muted break-words">{op.message || '—'}</td>
                      <td className="px-3 py-2 text-xs text-surface-muted">{op.actor || '—'}</td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section
        aria-labelledby="connector-monitor-lifecycle"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <h2 id="connector-monitor-lifecycle" className="text-base font-semibold text-surface-ink">
          {t('monitoring.connector.lifecycleHistory', { defaultValue: 'Lifecycle history' })}
        </h2>
        {lifecycleHistoryQuery.isLoading && !lifecycleHistoryQuery.data ? (
          <PageState state="loading" compact />
        ) : lifecycleHistory.length === 0 ? (
          <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-muted">
            {t('monitoring.connector.noLifecycle', { defaultValue: 'No lifecycle changes recorded yet.' })}
          </p>
        ) : (
          <ul className="space-y-2">
            {lifecycleHistory.map((event: any, index: number) => (
              <li key={event.id ?? index} className="flex flex-wrap items-start justify-between gap-2 rounded-md border border-surface-border bg-surface-page p-3">
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <Badge tone={event.action === 'disable' || event.action === 'retire' ? 'warning' : 'success'} size="sm">
                      {String(event.action || '').toUpperCase()}
                    </Badge>
                    <span className="text-xs text-surface-muted">{event.actor || '—'}</span>
                  </div>
                  {event.message && <p className="mt-1 break-words text-xs text-surface-secondary">{event.message}</p>}
                </div>
                <span className="text-xs text-surface-muted tabular-nums">{event.operatedAt ? formatDateTime(event.operatedAt) : '—'}</span>
              </li>
            ))}
          </ul>
        )}
      </section>

      {isCarrierConnector && (
        <section aria-labelledby="connector-carrier-tracking" className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5">
          <h2 id="connector-carrier-tracking" className="text-base font-semibold text-surface-ink">
            {t('monitoring.carrier.title', { defaultValue: 'Carrier tracking callbacks & anomalies' })}
          </h2>
          {carrierAnomaliesQuery.isError && carrierEventsQuery.isError ? (
            <EmptyState variant="error" compact description={apiErrorMessage(carrierEventsQuery.error, t, 'integration.loadFailed')} onRetry={() => { void carrierEventsQuery.refetch(); void carrierAnomaliesQuery.refetch() }} />
          ) : (
            <>
              <div className="flex flex-wrap gap-2 text-xs">
                <Badge tone={carrierAnomalies.length > 0 ? 'danger' : 'success'} size="sm">
                  {t('monitoring.carrier.anomalies', { count: carrierAnomalies.length, defaultValue: 'Anomalies: {{count}}' })}
                </Badge>
                <Badge tone="info" size="sm">{t('monitoring.carrier.events', { count: carrierDisplayRows.length, defaultValue: 'Tracking events: {{count}}' })}</Badge>
              </div>
              {carrierDisplayRows.length === 0 ? (
                <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-muted">
                  {t('monitoring.carrier.empty', { defaultValue: 'No carrier tracking events recorded yet.' })}
                </p>
              ) : (
                <div className="overflow-x-auto">
                  <table className="w-full min-w-[760px] text-sm">
                    <thead className="bg-surface-subtle/60 text-xs text-surface-muted">
                      <tr>
                        {[t('monitoring.carrier.trackingNo', { defaultValue: 'Tracking no.' }), t('monitoring.carrier.provider', { defaultValue: 'Provider' }), t('monitoring.carrier.status', { defaultValue: 'Status' }), t('oc.orderNo'), t('monitoring.carrier.anomaly', { defaultValue: 'Anomaly' }), t('monitoring.carrier.receivedAt', { defaultValue: 'Received at' })].map((c) => (
                          <th key={c} scope="col" className="px-3 py-2 text-left font-medium">{c}</th>
                        ))}
                      </tr>
                    </thead>
                    <tbody>
                      {carrierDisplayRows.slice(0, 30).map((ev: any) => (
                        <tr key={ev.id ?? `${ev.eventId}-${ev.trackingNo}`} className="border-t border-surface-border/60">
                          <td className="px-3 py-2 font-mono text-xs">{ev.trackingNo}</td>
                          <td className="px-3 py-2 text-xs">{ev.provider}</td>
                          <td className="px-3 py-2 text-xs">{ev.status}</td>
                          <td className="px-3 py-2 font-mono text-xs">{ev.orderNo || ev.returnNo || '—'}</td>
                          <td className="px-3 py-2 text-xs">{ev.anomaly ? <Badge tone="danger" size="sm">{ev.anomalyReason || 'ANOMALY'}</Badge> : '—'}</td>
                          <td className="px-3 py-2 text-xs text-surface-muted">{ev.receivedAt ? formatDateTime(ev.receivedAt) : '—'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </>
          )}
        </section>
      )}

      {isMarketplaceConnector && (
        <section aria-labelledby="connector-marketplace-mirror" className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 id="connector-marketplace-mirror" className="text-base font-semibold text-surface-ink">
              {t('monitoring.mirror.title', { defaultValue: 'Marketplace read-only mirror' })}
            </h2>
            <Button size="sm" variant="secondary" disabled={!canSyncMirror} loading={syncMirrorMut.isPending} onClick={() => syncMirrorMut.mutate()}>
              {t('monitoring.mirror.sync', { defaultValue: 'Sync mirror' })}
            </Button>
          </div>
          <div className="flex flex-wrap gap-2 text-xs">
            <Badge tone="info" size="sm">{t('monitoring.mirror.records', { count: mirrorRows.length, defaultValue: 'Mirrored records: {{count}}' })}</Badge>
            <Badge tone={mirrorDiscrepancies.length > 0 ? 'danger' : 'success'} size="sm">
              {t('monitoring.mirror.discrepancies', { count: mirrorDiscrepancies.length, defaultValue: 'Settlement discrepancies: {{count}}' })}
            </Badge>
          </div>
          {marketplaceMirrorQuery.isLoading ? <PageState state="loading" compact /> : marketplaceMirrorQuery.isError ? (
            <EmptyState variant="error" compact description={apiErrorMessage(marketplaceMirrorQuery.error, t, 'integration.loadFailed')} onRetry={() => void marketplaceMirrorQuery.refetch()} />
          ) : mirrorRows.length === 0 ? (
            <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-muted">
              {t('monitoring.mirror.empty', { defaultValue: 'No mirrored marketplace records yet.' })}
            </p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[720px] text-sm">
                <thead className="bg-surface-subtle/60 text-xs text-surface-muted">
                  <tr>
                    {[t('monitoring.mirror.recordType', { defaultValue: 'Type' }), t('monitoring.mirror.externalId', { defaultValue: 'External ID' }), t('oc.orderNo'), t('monitoring.carrier.status', { defaultValue: 'Status' }), t('monitoring.mirror.stale', { defaultValue: 'Stale' }), t('monitoring.mirror.syncedAt', { defaultValue: 'Synced at' })].map((c) => (
                      <th key={c} scope="col" className="px-3 py-2 text-left font-medium">{c}</th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {mirrorRows.slice(0, 30).map((row: any) => (
                    <tr key={`${row.recordType}-${row.externalId}`} className="border-t border-surface-border/60">
                      <td className="px-3 py-2 text-xs">{row.recordType}</td>
                      <td className="px-3 py-2 font-mono text-xs">{row.externalId}</td>
                      <td className="px-3 py-2 font-mono text-xs">{row.orderNo || '—'}</td>
                      <td className="px-3 py-2 text-xs">{row.status}</td>
                      <td className="px-3 py-2 text-xs">{row.stale ? <Badge tone="warning" size="sm">{row.lastError || 'STALE'}</Badge> : <Badge tone="success" size="sm">FRESH</Badge>}</td>
                      <td className="px-3 py-2 text-xs text-surface-muted">{row.syncedAt ? formatDateTime(row.syncedAt) : '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      <section aria-labelledby="connector-monitor-host" className="space-y-3">
        <div>
          <h2 id="connector-monitor-host" className="text-base font-semibold text-surface-ink">
            {t('monitoring.connector.hostRuntime', { defaultValue: 'Host runtime' })}: <span className="font-mono">{hostRuntime}</span>
          </h2>
          <p className="mt-1 text-xs leading-relaxed text-surface-muted">
            {t('monitoring.connector.hostRuntimeHint', {
              defaultValue: 'Live actuator metrics of the runtime hosting this adapter.',
            })}
          </p>
        </div>
        {hostTarget ? (
          <RuntimeMetricsSections target={hostTarget} headingLevel={3} idPrefix={`connector-host-${hostRuntime}`} />
        ) : metricsQuery.isLoading ? (
          <p className="text-xs text-surface-muted" role="status">{t('monitoring.loading', { defaultValue: 'Loading monitoring data…' })}</p>
        ) : (
          <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-muted">
            {t('monitoring.noRuntimeMetrics', { defaultValue: 'Runtime metrics are not available for this entry.' })}
          </p>
        )}
      </section>
    </div>
  )
}
