import { useMemo } from 'react'
import { useNavigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { ArrowLeft, Clock, RefreshCw } from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Button from '@/components/ui/Button'
import StatusBadge from '@/components/ui/StatusBadge'
import { RuntimeMetricsSections } from '@/components/business/monitoring/RuntimeMetricsSections'
import { DomainSummarySections } from '@/components/business/monitoring/DomainSummarySections'
import { formatDateTime } from '@/utils/format'
import {
  categorizeService,
  formatServiceName,
  getStatusType,
  healthLabelKey,
  healthTone,
  humanizeDetail,
  normalizeResponse,
  useDomainSummary,
  useInfrastructureHealth,
  useRuntimeMetrics,
} from './dcUtils'

interface ServiceMonitorDetailProps {
  mode: 'infra' | 'services'
  serviceName: string
}

/**
 * Per-service ops monitoring detail page (entered from the monitoring list).
 * Shows the real health probe plus runtime actuator monitoring key points
 * (resources / traffic & errors / DB pool / messaging & failures / business volume)
 * and a back button returning to the list.
 */
export default function ServiceMonitorDetail({ mode, serviceName }: ServiceMonitorDetailProps) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const listPath = mode === 'infra' ? '/dc/infra' : '/dc/services'
  const healthQuery = useInfrastructureHealth()
  const metricsQuery = useRuntimeMetrics()
  const domainQuery = useDomainSummary()

  const normalized = useMemo(() => normalizeResponse(healthQuery.data), [healthQuery.data])
  const entry = normalized.entries[serviceName]
  const target = useMemo(
    () => (metricsQuery.data?.targets || []).find((item) => item.service === serviceName) ?? null,
    [metricsQuery.data, serviceName],
  )

  const displayName = formatServiceName(serviceName)
  const modeLabel = mode === 'infra' ? t('menu.infrastructure') : t('menu.businessServices')
  const category = categorizeService(serviceName, entry)
  const loading = (healthQuery.isLoading && !healthQuery.data) || (metricsQuery.isLoading && !metricsQuery.data)
  const notFound = !loading && !entry && !target
  const isRuntimeService = Boolean(target) || category !== 'infra'

  const refresh = () => {
    void healthQuery.refetch()
    void metricsQuery.refetch()
    void domainQuery.refetch()
  }
  const updatedAt = Math.max(healthQuery.dataUpdatedAt || 0, metricsQuery.dataUpdatedAt || 0)
  const statusType = entry ? getStatusType(entry.status, entry.detail) : 'unknown'

  const header = (
    <PageHeader
      eyebrow={`${t('menu.platformOperations')} / ${modeLabel}`}
      title={displayName}
      meta={(
        <Button size="sm" variant="ghost" onClick={() => navigate(listPath)}>
          <ArrowLeft className="h-4 w-4" aria-hidden="true" />
          {t('monitoring.backToList', { defaultValue: 'Back to list' })}
        </Button>
      )}
      actions={(
        <div className="flex flex-wrap items-center gap-2">
          {updatedAt > 0 && (
            <span className="text-xs text-surface-muted">
              {t('monitoring.lastUpdated', {
                time: formatDateTime(new Date(updatedAt).toISOString()),
                defaultValue: 'Updated {{time}}',
              })}
            </span>
          )}
          <Button size="sm" variant="secondary" loading={healthQuery.isFetching || metricsQuery.isFetching} onClick={refresh}>
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            {t('monitoring.refresh', { defaultValue: 'Refresh' })}
          </Button>
        </div>
      )}
    />
  )

  if (loading) {
    return (
      <div className="space-y-6">
        {header}
        <PageState state="loading" />
      </div>
    )
  }

  if (notFound) {
    return (
      <div className="space-y-6">
        {header}
        <div className="space-y-3">
          <EmptyState
            variant="empty"
            title={t('monitoring.serviceNotFound', { defaultValue: 'Service not found' })}
            description={t('monitoring.serviceNotFoundDesc', {
              service: serviceName,
              defaultValue: 'No health probe entry or runtime metrics were found for "{{service}}".',
            })}
          />
          <Button size="sm" variant="secondary" onClick={() => navigate(listPath)}>
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            {t('monitoring.backToList', { defaultValue: 'Back to list' })}
          </Button>
        </div>
      </div>
    )
  }

  return (
    <div className="space-y-6">
      {header}

      <section
        aria-labelledby="monitor-probe-title"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <h2 id="monitor-probe-title" className="text-base font-semibold text-surface-ink">
          {t('monitoring.probeOverview', { defaultValue: 'Health probe' })}
        </h2>
        {entry ? (
          <>
            <div className="flex flex-wrap items-center gap-3">
              <StatusBadge tone={healthTone(statusType)} label={t(healthLabelKey(statusType))} size="sm" />
              <span className="font-mono text-xs text-surface-muted">{serviceName}</span>
              {entry.responseTimeMs !== undefined && (
                <span className="inline-flex items-center gap-1 text-xs text-surface-muted">
                  <Clock className="w-3.5 h-3.5" aria-hidden="true" />
                  {t('monitoring.probeLatency', { defaultValue: 'Probe latency' })}: {entry.responseTimeMs} ms
                </span>
              )}
              {entry.checkedAt && (
                <span className="text-xs text-surface-muted">
                  {t('monitoring.checkedAt', { defaultValue: 'Checked at' })}: {formatDateTime(entry.checkedAt)}
                </span>
              )}
              {entry.source && (
                <span className="text-xs text-surface-muted">
                  {t('monitoring.source', { defaultValue: 'Source' })}: {entry.source}
                </span>
              )}
            </div>
            <div className="rounded-md border border-surface-border bg-surface-page p-3 text-xs text-surface-secondary space-y-1">
              <div>{humanizeDetail(entry.detail)}</div>
              {entry.reasonCode && <div className="font-mono text-surface-muted">{entry.reasonCode}</div>}
            </div>
          </>
        ) : (
          <p className="text-xs text-surface-muted">
            {t('monitoring.probeUnavailable', { defaultValue: 'No health probe entry found for this service.' })}
          </p>
        )}
      </section>

      {target ? (
        <RuntimeMetricsSections target={target} idPrefix={`monitor-${serviceName}`} />
      ) : (
        <section className="rounded-md border border-surface-border bg-surface-card p-4 text-xs text-surface-muted sm:p-5">
          {category === 'infra'
            ? t('monitoring.notApplicable', {
                defaultValue: 'This component is an infrastructure dependency probe; runtime JVM/HTTP metrics do not apply.',
              })
            : t('monitoring.noRuntimeMetrics', {
                defaultValue: 'Runtime metrics are not available for this entry.',
              })}
        </section>
      )}

      {isRuntimeService && (
        <DomainSummarySections
          summary={domainQuery.data}
          loading={domainQuery.isLoading}
          isError={domainQuery.isError}
          error={domainQuery.error}
          onRetry={() => void domainQuery.refetch()}
        />
      )}
    </div>
  )
}
