import { useTranslation } from 'react-i18next'
import {
  Activity,
  CheckCircle2,
  FlaskConical,
  Info,
  Lock,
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
}

function SummaryTile({ label, value }: { label: string; value: number }) {
  return (
    <div className="rounded-xl border border-surface-border bg-surface-card p-4">
      <div className="text-xs text-surface-muted">{label}</div>
      <div className="mt-1 text-xl font-semibold tabular-nums text-surface-ink">{value}</div>
    </div>
  )
}

export default function RuntimePanel({ integrations, isGroup, onOpenTab }: RuntimePanelProps) {
  const { t } = useTranslation()

  const total = integrations.length
  const probed = integrations.filter((item) => item.probed === true).length
  const unprobed = total - probed
  const readOnly = integrations.filter((item) => isConnectorReadOnly(item, { isGroup })).length
  const disabled = integrations.filter(
    (item) => item.status === 'disabled' || item.storedStatus === 'disabled',
  ).length
  const unauthorized = integrations.filter(
    (item) => item.type === 'oms' && item.authorized === false,
  ).length

  const withOperations = integrations
    .filter((item) => Boolean(item.lastOperation))
    .sort((a, b) =>
      String(b.lastOperation?.timestamp || '').localeCompare(String(a.lastOperation?.timestamp || '')),
    )

  return (
    <div className="space-y-5">
      <div
        role="note"
        className="flex flex-col gap-3 rounded-xl border border-status-info-border bg-status-info-bg p-4 text-status-info sm:flex-row sm:items-center sm:justify-between"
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
                  'This view is derived from the Integration Runtime landscape snapshot. Call logs, queues and DLQ actions are not re-exposed here; binding switches stay in the OMS tab with reason and audit.',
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
        </div>
      </div>

      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
        <SummaryTile label={t('integration.runtimeTotal', { defaultValue: 'Connectors' })} value={total} />
        <SummaryTile label={t('integration.runtimeProbed', { defaultValue: 'Probed' })} value={probed} />
        <SummaryTile label={t('integration.runtimeUnprobed', { defaultValue: 'Unprobed / Sample' })} value={unprobed} />
        <SummaryTile label={t('integration.runtimeReadOnly', { defaultValue: 'Read-only' })} value={readOnly} />
        <SummaryTile label={t('integration.runtimeDisabled', { defaultValue: 'Disabled' })} value={disabled} />
        <SummaryTile label={t('integration.runtimeUnauthorized', { defaultValue: 'Unauthorized OMS' })} value={unauthorized} />
      </div>

      <section
        aria-labelledby="runtime-ops-title"
        className="space-y-3 rounded-xl border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div className="flex flex-wrap items-center gap-2">
          <Activity className="h-4 w-4 text-status-info dark:text-primary-200" aria-hidden="true" />
          <h2 id="runtime-ops-title" className="text-base font-semibold text-surface-ink">
            {t('integration.runtimeRecentOperations', { defaultValue: 'Recent Connector Operations' })}
          </h2>
        </div>
        {withOperations.length === 0 ? (
          <EmptyState
            variant="empty"
            compact
            title={t('integration.runtimeNoOperations', { defaultValue: 'No connector operations recorded yet' })}
          />
        ) : (
          <ul className="space-y-2">
            {withOperations.map((item) => {
              const health = deriveHealth(item, t)
              const operation = item.lastOperation!
              return (
                <li
                  key={item.id}
                  className="flex flex-col gap-2 rounded-lg border border-surface-border bg-surface-page p-3 sm:flex-row sm:items-center sm:justify-between"
                >
                  <div className="flex min-w-0 flex-wrap items-center gap-2">
                    <span className="text-sm font-medium text-surface-ink">{item.name}</span>
                    <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />
                    <Badge tone={sourceBadgeTone(sourceKind(item))} size="sm">
                      {sourceLabel(item, t)}
                    </Badge>
                  </div>
                  <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
                    <span className="font-medium text-surface-secondary">
                      {operationActionLabel(operation.action, t)}
                    </span>
                    <span className="tabular-nums">{operation.timestamp || '-'}</span>
                    {operation.success ? (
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
                  </div>
                </li>
              )
            })}
          </ul>
        )}
      </section>

      <section
        aria-labelledby="runtime-snapshot-title"
        className="space-y-3 rounded-xl border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div className="flex flex-wrap items-center gap-2">
          <RefreshCw className="h-4 w-4 text-status-info dark:text-primary-200" aria-hidden="true" />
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
              return (
                <li
                  key={item.id}
                  className="rounded-lg border border-surface-border bg-surface-page p-3"
                >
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
                    {item.type === 'oms' && item.authorized === false && (
                      <Badge tone="danger" size="sm">
                        <ShieldAlert className="h-3 w-3" aria-hidden="true" />
                        {t('integration.unauthorized')}
                      </Badge>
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
