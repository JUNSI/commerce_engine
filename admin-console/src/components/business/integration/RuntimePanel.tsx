import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  Database,
  FlaskConical,
  Info,
  Lock,
  Radar,
  RefreshCw,
  Server,
  Settings,
  ShieldAlert,
  XCircle,
} from 'lucide-react'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import StatusBadge from '@/components/ui/StatusBadge'
import EmptyState from '@/components/EmptyState'
import { formatDateTime } from '@/utils/format'
import {
  deriveHealth,
  healthDetailLabel,
  isAuthorizationApplicable,
  isConnectorReadOnly,
  operationActionLabel,
  sourceBadgeTone,
  sourceKind,
  sourceLabel,
  type IntegrationConnector,
} from './integrationUtils'

interface RuntimePanelProps {
  integrations: IntegrationConnector[]
  isGroup: boolean
  onOpenTab: (tab: 'oms' | 'adapters') => void
  capabilities?: Record<string, any> | null
  operations?: any[]
  operationsLoading?: boolean
  operationsError?: string | null
  onRetryOperations?: () => void
  healthChecks?: any[]
  healthChecksLoading?: boolean
  onRetryHealthChecks?: () => void
  masterDataStatus?: any | null
  masterDataLoading?: boolean
  masterDataError?: string | null
  onRetryMasterData?: () => void
  canProbe?: boolean
  onProbe?: (connector: IntegrationConnector) => void
  onProbeAll?: () => void
  probingKey?: string | null
}

function SummaryTile({ label, value }: { label: string; value: number }) {
  return (
    <div className="rounded-md border border-surface-border bg-surface-card p-4">
      <div className="text-xs text-surface-muted">{label}</div>
      <div className="mt-1 text-xl font-semibold tabular-nums text-surface-ink">{value}</div>
    </div>
  )
}

export default function RuntimePanel({
  integrations,
  isGroup,
  onOpenTab,
  capabilities,
  operations = [],
  operationsLoading = false,
  operationsError = null,
  onRetryOperations,
  healthChecks = [],
  healthChecksLoading = false,
  onRetryHealthChecks,
  masterDataStatus = null,
  masterDataLoading = false,
  masterDataError = null,
  onRetryMasterData,
  canProbe = false,
  onProbe,
  onProbeAll,
  probingKey = null,
}: RuntimePanelProps) {
  const { t } = useTranslation()

  const total = integrations.length
  const probed = integrations.filter((item) => item.probed === true).length
  const unprobed = total - probed
  const readOnly = integrations.filter((item) => isConnectorReadOnly(item, { isGroup })).length
  const disabled = integrations.filter(
    (item) => item.status === 'disabled' || item.storedStatus === 'disabled',
  ).length
  const unauthorized = integrations.filter(
    (item) =>
      item.type === 'oms' &&
      item.authorized === false &&
      isAuthorizationApplicable(item),
  ).length
  const probeEnabled = capabilities?.probeEnabled === true
  const connectorNameById = new Map(integrations.map((item) => [item.id, item.name]))
  const canRunProbe = canProbe && probeEnabled && !isGroup

  return (
    <div className="space-y-5">
      <div
        role="note"
        className="flex flex-col gap-3 rounded-md border border-status-info-border bg-status-info-bg p-4 text-status-info sm:flex-row sm:items-center sm:justify-between"
      >
        <div className="flex items-start gap-2 text-xs">
          <Info className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <div>
            <p className="text-sm font-medium">
              {t('integration.runtimeSnapshotTitle', { defaultValue: 'Read-only runtime snapshot' })}
            </p>
            <p className="mt-0.5 leading-relaxed">
              {t('integration.runtimeSnapshotNote', {
                defaultValue:
                  'Health is derived from persisted live probes; recent operations are scoped to the current Maison. Call logs, queues and DLQ actions are available in Adapter Observability; binding switches stay in the OMS tab with reason and audit.',
              })}
            </p>
          </div>
        </div>
        <div className="flex flex-wrap gap-2">
          <Button type="button" size="md" variant="secondary" onClick={() => onOpenTab('oms')}>
            <Server className="h-4 w-4" aria-hidden="true" />
            {t('integration.runtimeOpenOms', { defaultValue: 'Open OMS & Availability' })}
          </Button>
          <Button type="button" size="md" variant="secondary" onClick={() => onOpenTab('adapters')}>
            <Settings className="h-4 w-4" aria-hidden="true" />
            {t('integration.runtimeOpenAdapters', { defaultValue: 'Open Adapters' })}
          </Button>
          <Link
            to="/av/adapters"
            className="inline-flex min-h-[40px] items-center gap-1.5 rounded-md border border-status-info-border bg-surface-card px-3 py-2 text-xs font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
          >
            <Activity className="h-4 w-4" aria-hidden="true" />
            {t('integration.openObservability', { defaultValue: 'Adapter observability' })}
          </Link>
          <Link
            to="/sc/audit"
            className="inline-flex min-h-[40px] items-center gap-1.5 rounded-md border border-status-info-border bg-surface-card px-3 py-2 text-xs font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
          >
            <ShieldAlert className="h-4 w-4" aria-hidden="true" />
            {t('integration.openAuditLog', { defaultValue: 'Governance audit log' })}
          </Link>
        </div>
      </div>

      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
        <SummaryTile label={t('integration.runtimeTotal', { defaultValue: 'Connectors' })} value={total} />
        <SummaryTile label={t('integration.runtimeProbed', { defaultValue: 'Probed' })} value={probed} />
        <SummaryTile label={t('integration.runtimeUnprobed', { defaultValue: 'Unprobed / Sample' })} value={unprobed} />
        <SummaryTile label={t('integration.runtimeReadOnly', { defaultValue: 'Read-only' })} value={readOnly} />
        <SummaryTile label={t('integration.runtimeDisabled', { defaultValue: 'Disabled' })} value={disabled} />
        <SummaryTile
          label={
            isGroup
              ? t('integration.runtimeMaisonScoped', { defaultValue: 'Maison-scoped OMS' })
              : t('integration.runtimeUnauthorized', { defaultValue: 'Unauthorized OMS' })
          }
          value={isGroup ? integrations.filter((item) => item.type === 'oms').length : unauthorized}
        />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-surface-border bg-surface-card px-3 py-2 text-xs text-surface-secondary">
        <span className="flex flex-wrap items-center gap-2">
          <Radar className="h-4 w-4 text-status-info" aria-hidden="true" />
          {!isGroup && !probeEnabled && (
            <span>
              {t('integration.probeDisabled', { defaultValue: 'Live health probe disabled by feature flag' })}
            </span>
          )}
          {isGroup && (
            <span>{t('integration.probeGroupReadOnly', { defaultValue: 'Group workspace is read-only; probe execution requires a Maison workspace.' })}</span>
          )}
          {!isGroup && probeEnabled && !canProbe && (
            <span>{t('integration.probePermissionRequired', { defaultValue: 'Your role does not have ic:adapter:probe permission.' })}</span>
          )}
          {!isGroup && probeEnabled && canProbe && (
            <span>{t('integration.probeAllHint', { defaultValue: 'Run a bounded live health probe; simulated connectors stay explicitly unprobed.' })}</span>
          )}
        </span>
        {!isGroup && canProbe && probeEnabled && onProbeAll && (
          <Button
            type="button"
            size="md"
            variant="secondary"
            loading={probingKey === '__all__'}
            disabled={probingKey !== null && probingKey !== '__all__'}
            onClick={onProbeAll}
          >
            {probingKey !== '__all__' && <Radar className="h-4 w-4" aria-hidden="true" />}
            {t('integration.probeAll', { defaultValue: 'Probe All Live Connectors' })}
          </Button>
        )}
      </div>

      <section
        aria-labelledby="runtime-ops-title"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <Activity className="h-4 w-4 text-status-info" aria-hidden="true" />
            <h2 id="runtime-ops-title" className="text-base font-semibold text-surface-ink">
              {t('integration.runtimeOperationTimeline', { defaultValue: 'Scoped Operation Timeline' })}
            </h2>
          </div>
          {onRetryOperations && (
            <Button type="button" size="md" variant="ghost" onClick={onRetryOperations}>
              <RefreshCw className="h-4 w-4" aria-hidden="true" />
              {t('common.retry')}
            </Button>
          )}
        </div>
        {isGroup ? (
          <div role="note" className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
            <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>{t('integration.operationsGroupReadOnly', { defaultValue: 'Operation history is Maison-scoped. Switch to a Maison workspace to view connector operations.' })}</span>
          </div>
        ) : operationsError ? (
          <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error">
            <span>{operationsError}</span>
            {onRetryOperations && (
              <Button type="button" size="md" variant="secondary" onClick={onRetryOperations}>
                {t('common.retry')}
              </Button>
            )}
          </div>
        ) : operationsLoading ? (
          <div className="space-y-2" role="status" aria-busy="true" aria-live="polite">
            {[0, 1, 2].map((i) => <div key={i} className="h-14 animate-pulse rounded-md bg-surface-subtle" />)}
            <span className="sr-only">{t('common.loading')}</span>
          </div>
        ) : operations.length === 0 ? (
          <EmptyState
            variant="empty"
            compact
            title={t('integration.runtimeNoOperations', { defaultValue: 'No connector operations recorded yet' })}
          />
        ) : (
          <ul className="space-y-2">
            {operations.map((op, index) => {
              const status = String(op.status || '').toUpperCase()
              const success = op.success === true
              return (
                <li key={op.id ?? `${op.connectorId}-${op.action}-${index}`} className="rounded-md border border-surface-border bg-surface-page p-3">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-sm font-medium text-surface-ink">
                      {connectorNameById.get(String(op.connectorId)) || op.connectorId}
                    </span>
                    <Badge tone="default" size="sm">
                      {operationActionLabel(String(op.action || '-'), t)}
                    </Badge>
                    {success ? (
                      <Badge tone="success" size="sm">
                        <CheckCircle2 className="h-3 w-3" aria-hidden="true" />
                        {t('integration.operationSucceeded')}
                      </Badge>
                    ) : (
                      <Badge tone="danger" size="sm">
                        <XCircle className="h-3 w-3" aria-hidden="true" />
                        {t('integration.operationFailed')}
                      </Badge>
                    )}
                    {op.availabilityStatus && (
                      <Badge tone={op.availabilityStatus === 'AVAILABLE' ? 'success' : op.availabilityStatus === 'OUT_OF_STOCK' ? 'default' : 'warning'} size="sm">
                        {t(`integration.availabilityStatus.${op.availabilityStatus}`, { defaultValue: op.availabilityStatus })}
                      </Badge>
                    )}
                    {status && (
                      <span className="text-xs text-surface-muted">{status}</span>
                    )}
                    <span className="ml-auto text-xs tabular-nums text-surface-muted">
                      {op.operatedAt ? formatDateTime(op.operatedAt) : '-'}
                    </span>
                  </div>
                  <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-surface-secondary">
                    {op.actor && <span>{t('integration.historyOperator', { defaultValue: 'Operated By' })}: {op.actor}</span>}
                    {op.relatedConnectorId && (
                      <span>
                        {t('integration.relatedConnector', { defaultValue: 'From' })}:{' '}
                        {connectorNameById.get(String(op.relatedConnectorId)) || op.relatedConnectorId}
                      </span>
                    )}
                    {op.message && <span className="break-words">{op.message}</span>}
                    {op.traceId && <span className="break-all font-mono">trace: {op.traceId}</span>}
                  </div>
                </li>
              )
            })}
          </ul>
        )}
      </section>

      <section
        aria-labelledby="runtime-health-checks-title"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <Radar className="h-4 w-4 text-status-info" aria-hidden="true" />
            <h2 id="runtime-health-checks-title" className="text-base font-semibold text-surface-ink">
              {t('integration.runtimeProbeHistory', { defaultValue: 'Recent Live Probe Results' })}
            </h2>
          </div>
          {onRetryHealthChecks && (
            <Button type="button" size="md" variant="ghost" onClick={onRetryHealthChecks}>
              <RefreshCw className="h-4 w-4" aria-hidden="true" />
              {t('common.retry')}
            </Button>
          )}
        </div>
        {healthChecksLoading ? (
          <div className="space-y-2" role="status" aria-busy="true" aria-live="polite">
            {[0, 1].map((i) => <div key={i} className="h-12 animate-pulse rounded-md bg-surface-subtle" />)}
            <span className="sr-only">{t('common.loading')}</span>
          </div>
        ) : healthChecks.length === 0 ? (
          <EmptyState
            variant="empty"
            compact
            title={t('integration.runtimeNoProbes', { defaultValue: 'No live probe results recorded yet' })}
            description={t('integration.runtimeNoProbesDesc', {
              defaultValue: 'Simulated connectors are never persisted as live health results; run an explicit probe for HTTP(s) connectors when enabled.',
            })}
          />
        ) : (
          <div className="overflow-x-auto">
            <table className="min-w-full text-left text-xs">
              <thead className="border-b border-surface-border text-surface-muted">
                <tr>
                  <th scope="col" className="px-2 py-2 font-medium">{t('integration.connector', { defaultValue: 'Connector' })}</th>
                  <th scope="col" className="px-2 py-2 font-medium">{t('integration.healthStatus')}</th>
                  <th scope="col" className="px-2 py-2 font-medium">{t('integration.healthSource', { defaultValue: 'Health Source' })}</th>
                  <th scope="col" className="px-2 py-2 font-medium">{t('integration.probeLatency', { defaultValue: 'Probe Latency' })}</th>
                  <th scope="col" className="px-2 py-2 font-medium">{t('integration.lastCheckedAt', { defaultValue: 'Last Checked At' })}</th>
                  <th scope="col" className="px-2 py-2 font-medium">{t('integration.healthDetail', { defaultValue: 'Health Detail' })}</th>
                </tr>
              </thead>
              <tbody>
                {healthChecks.map((check) => (
                  <tr key={check.id} className="border-b border-surface-border/60 last:border-b-0">
                    <td className="px-2 py-2">
                      <span className="font-medium text-surface-ink">
                        {connectorNameById.get(String(check.connectorId)) || check.connectorId}
                      </span>
                      <div className="break-all font-mono text-surface-muted">{check.instanceId || '-'}</div>
                    </td>
                    <td className="px-2 py-2">
                      <Badge tone={check.status === 'healthy' ? 'success' : 'danger'} size="sm">
                        {check.status || 'unknown'}
                      </Badge>
                    </td>
                    <td className="px-2 py-2 text-surface-secondary">{check.source || '-'}</td>
                    <td className="px-2 py-2 tabular-nums text-surface-secondary">
                      {typeof check.latencyMs === 'number' ? `${check.latencyMs} ms` : '-'}
                    </td>
                    <td className="px-2 py-2 tabular-nums text-surface-secondary">
                      {check.checkedAt ? formatDateTime(check.checkedAt) : '-'}
                    </td>
                    <td className="px-2 py-2 text-surface-secondary">
                      {[check.reason, check.detail].filter(Boolean).join(' · ') || '-'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {!isGroup && (
        <section
          aria-labelledby="runtime-master-data-title"
          className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex flex-wrap items-center gap-2">
              <Database className="h-4 w-4 text-status-info" aria-hidden="true" />
              <h2 id="runtime-master-data-title" className="text-base font-semibold text-surface-ink">
                {t('integration.masterDataProjectionTitle', { defaultValue: 'External Master Data Projections' })}
              </h2>
            </div>
            {onRetryMasterData && (
              <Button type="button" size="md" variant="ghost" onClick={onRetryMasterData}>
                <RefreshCw className="h-4 w-4" aria-hidden="true" />
                {t('common.retry')}
              </Button>
            )}
          </div>
          {masterDataLoading ? (
            <div className="h-16 animate-pulse rounded-md bg-surface-subtle" role="status" aria-busy="true">
              <span className="sr-only">{t('common.loading')}</span>
            </div>
          ) : masterDataError ? (
            <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error">
              <span>{masterDataError}</span>
              {onRetryMasterData && (
                <Button type="button" size="md" variant="secondary" onClick={onRetryMasterData}>
                  {t('common.retry')}
                </Button>
              )}
            </div>
          ) : !masterDataStatus ? (
            <EmptyState variant="empty" compact title={t('integration.masterDataProjectionEmpty', { defaultValue: 'No projection status available' })} />
          ) : (
            <>
              <div className="flex flex-wrap items-center gap-2 text-xs text-surface-secondary">
                <Badge tone={masterDataStatus.status === 'SYNCED' ? 'success' : masterDataStatus.status === 'NOT_SYNCED' ? 'default' : 'warning'} size="sm">
                  {masterDataStatus.status || 'UNKNOWN'}
                </Badge>
                <span>{t('integration.masterDataTotal', { defaultValue: 'Records' })}: {masterDataStatus.totalRecords ?? 0}</span>
                <span>
                  {t('integration.masterDataSources', { defaultValue: 'Sources' })}:{' '}
                  {(masterDataStatus.sources || []).join(', ') || '-'}
                </span>
                <span>
                  {t('integration.lastUpdated', { defaultValue: 'Last updated' })}:{' '}
                  {masterDataStatus.lastSyncedAt ? formatDateTime(masterDataStatus.lastSyncedAt) : '-'}
                </span>
              </div>
              {Array.isArray(masterDataStatus.domains) && masterDataStatus.domains.length > 0 ? (
                <ul className="grid grid-cols-1 gap-2 sm:grid-cols-2 lg:grid-cols-3">
                  {masterDataStatus.domains.map((domain: any) => (
                    <li key={domain.domain} className="rounded-md border border-surface-border bg-surface-page p-3 text-xs">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-medium text-surface-ink">{domain.domain}</span>
                        <Badge tone={domain.status === 'SYNCED' ? 'success' : 'warning'} size="sm">
                          {domain.status || 'UNKNOWN'}
                        </Badge>
                        {domain.synthetic && (
                          <Badge tone="warning" size="sm">
                            <FlaskConical className="h-3 w-3" aria-hidden="true" />
                            {t('integration.simulated')}
                          </Badge>
                        )}
                      </div>
                      <div className="mt-1 text-surface-secondary">
                        {t('integration.masterDataRecords', { defaultValue: 'Records' })}: {domain.itemCount ?? 0} ·{' '}
                        {(domain.sources || []).join(', ') || '-'}
                      </div>
                      <div className="mt-0.5 text-surface-muted">
                        {domain.lastSyncedAt ? formatDateTime(domain.lastSyncedAt) : t('integration.neverProbed', { defaultValue: 'Never probed' })}
                      </div>
                    </li>
                  ))}
                </ul>
              ) : (
                <div role="note" className="flex items-start gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
                  <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
                  <span>{t('integration.masterDataNotSynced', { defaultValue: 'No external master-data projection has been synced for this Maison yet; no synthetic success is shown.' })}</span>
                </div>
              )}
            </>
          )}
        </section>
      )}

      <section
        aria-labelledby="runtime-snapshot-title"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div className="flex flex-wrap items-center gap-2">
          <Activity className="h-4 w-4 text-status-info" aria-hidden="true" />
          <h2 id="runtime-snapshot-title" className="text-base font-semibold text-surface-ink">
            {t('integration.runtimeConnectorSnapshot', { defaultValue: 'Connector Health & Probe Metadata' })}
          </h2>
        </div>
        {integrations.length === 0 ? (
          <EmptyState variant="empty" compact title={t('integration.noIntegrations')} />
        ) : (
          <ul className="space-y-2">
            {integrations.map((item) => {
              const health = deriveHealth(item, t)
              const kind = sourceKind(item)
              const readOnly = isConnectorReadOnly(item, { isGroup })
              const showProbe = canRunProbe && onProbe && item.simulated !== true
              return (
                <li key={item.id} className="rounded-md border border-surface-border bg-surface-page p-3">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-sm font-medium text-surface-ink">{item.name}</span>
                    <span className="font-mono text-xs text-surface-muted">{item.id}</span>
                    <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />
                    <Badge tone={sourceBadgeTone(kind)} size="sm">
                      {kind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
                      {sourceLabel(item, t)}
                    </Badge>
                    {readOnly && (
                      <Badge tone="default" size="sm">
                        <Lock className="h-3 w-3" aria-hidden="true" />
                        {t('integration.readOnly', { defaultValue: 'Read-only' })}
                      </Badge>
                    )}
                    {item.type === 'oms' && item.authorized === false && isAuthorizationApplicable(item) && (
                      <Badge tone="danger" size="sm">
                        <ShieldAlert className="h-3 w-3" aria-hidden="true" />
                        {t('integration.unauthorized')}
                      </Badge>
                    )}
                    {isGroup && item.type === 'oms' && (
                      <Badge tone="default" size="sm">
                        {t('integration.maisonScoped', { defaultValue: 'Maison-scoped' })}
                      </Badge>
                    )}
                    {showProbe && (
                      <Button
                        type="button"
                        size="sm"
                        variant="secondary"
                        className="ml-auto"
                        loading={probingKey === item.id}
                        disabled={probingKey !== null && probingKey !== item.id}
                        onClick={() => onProbe?.(item)}
                      >
                        {probingKey !== item.id && <Radar className="h-3.5 w-3.5" aria-hidden="true" />}
                        {t('integration.probeNow', { defaultValue: 'Probe Health' })}
                      </Button>
                    )}
                  </div>
                  <dl className="mt-2 grid grid-cols-1 gap-x-4 gap-y-2 text-xs sm:grid-cols-2 lg:grid-cols-4">
                    <div className="min-w-0">
                      <dt className="text-surface-muted">{t('integration.healthSource', { defaultValue: 'Health Source' })}</dt>
                      <dd className="mt-0.5 break-words font-medium text-surface-ink">{health.healthSource}</dd>
                    </div>
                    <div className="min-w-0">
                      <dt className="text-surface-muted">{t('integration.probed', { defaultValue: 'Probed' })}</dt>
                      <dd className="mt-0.5 font-medium text-surface-ink">
                        {item.probed === true ? t('common.yes') : t('common.no')}
                      </dd>
                    </div>
                    <div className="min-w-0">
                      <dt className="text-surface-muted">{t('integration.lastCheckedAt', { defaultValue: 'Last Checked At' })}</dt>
                      <dd className="mt-0.5 break-words font-medium text-surface-ink">
                        {item.lastCheckedAt
                          ? formatDateTime(item.lastCheckedAt)
                          : t('integration.neverProbed', { defaultValue: 'Never probed' })}
                      </dd>
                    </div>
                    <div className="min-w-0">
                      <dt className="text-surface-muted">{t('integration.source')}</dt>
                      <dd className="mt-0.5 break-all font-mono text-surface-ink">{item.source || '-'}</dd>
                    </div>
                    <div className="min-w-0">
                      <dt className="text-surface-muted">{t('integration.version')}</dt>
                      <dd className="mt-0.5 font-medium text-surface-ink">{item.version}</dd>
                    </div>
                    <div className="min-w-0">
                      <dt className="text-surface-muted">{t('integration.environment')}</dt>
                      <dd className="mt-0.5 font-medium text-surface-ink">{item.environment || '-'}</dd>
                    </div>
                    <div className="min-w-0">
                      <dt className="text-surface-muted">{t('integration.instance')}</dt>
                      <dd className="mt-0.5 break-all font-mono text-surface-ink">{item.instanceId || '-'}</dd>
                    </div>
                    <div className="min-w-0 lg:col-span-1">
                      <dt className="text-surface-muted">{t('integration.healthDetail', { defaultValue: 'Health Detail' })}</dt>
                      <dd className="mt-0.5 break-words text-surface-secondary">
                        {healthDetailLabel(item, t)}
                      </dd>
                    </div>
                  </dl>
                </li>
              )
            })}
          </ul>
        )}
      </section>
    </div>
  )
}
