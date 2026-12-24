import { useTranslation } from 'react-i18next'
import {
  ArrowRightLeft,
  CreditCard,
  FlaskConical,
  Info,
  Lock,
  Radar,
  Settings,
} from 'lucide-react'
import Drawer from '@/components/ui/Drawer'
import Button from '@/components/ui/Button'
import Badge from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'
import { formatDateTime } from '@/utils/format'
import {
  deriveHealth,
  healthDetailLabel,
  healthGateLabel,
  isAuthorizationApplicable,
  isConnectorConfigurable,
  isConnectorReadOnly,
  isPaymentOwned,
  operationActionLabel,
  readOnlyReasonLabel,
  sourceBadgeTone,
  sourceKind,
  sourceLabel,
  type IntegrationConnector,
  connectorDescription,
} from './integrationUtils'

interface IntegrationDetailDrawerProps {
  integration: IntegrationConnector | null
  open: boolean
  onClose: () => void
  canSwitch?: boolean
  isGroup?: boolean
  onSwitchOver?: () => void
  canProbe?: boolean
  probeEnabled?: boolean
  probing?: boolean
  onProbe?: () => void
  canConfig?: boolean
  onConfigure?: () => void
}

function DetailRow({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs text-surface-muted">{label}</dt>
      <dd className="mt-0.5 break-words text-sm font-medium text-surface-ink">{children}</dd>
    </div>
  )
}

export default function IntegrationDetailDrawer({
  integration,
  open,
  onClose,
  canSwitch = false,
  isGroup = false,
  onSwitchOver,
  canProbe = false,
  probeEnabled = false,
  probing = false,
  onProbe,
  canConfig = false,
  onConfigure,
}: IntegrationDetailDrawerProps) {
  const { t } = useTranslation()

  if (!integration) return null

  const health = deriveHealth(integration, t)
  const kind = sourceKind(integration)
  const paymentOwned = isPaymentOwned(integration)
  const readOnly = isConnectorReadOnly(integration, { isGroup })
  const typeLabel = t(`integration.types.${integration.type}`, {
    defaultValue: (integration.type || 'unknown').toUpperCase(),
  })
  const showSwitch = canSwitch && !!onSwitchOver
  const showProbe = canProbe && probeEnabled && !!onProbe && !isGroup && integration.type === 'oms' && integration.simulated !== true
  const showConfig = canConfig && !!onConfigure && !isGroup && isConnectorConfigurable(integration)

  const footer = (
    <>
      {showConfig && (
        <Button type="button" size="md" variant="secondary" onClick={onConfigure}>
          <Settings className="h-4 w-4" aria-hidden="true" />
          {t('integration.configConfigure', { defaultValue: 'Configure' })}
        </Button>
      )}
      {showProbe && (
        <Button type="button" size="md" variant="secondary" loading={probing} onClick={onProbe}>
          {!probing && <Radar className="h-4 w-4" aria-hidden="true" />}
          {t('integration.probeNow', { defaultValue: 'Probe Health' })}
        </Button>
      )}
      {showSwitch && (
        <Button type="button" size="md" variant="primary" onClick={onSwitchOver}>
          <ArrowRightLeft className="h-4 w-4" aria-hidden="true" />
          {t('integration.switchOver')}
        </Button>
      )}
      <Button type="button" size="md" variant="secondary" onClick={onClose}>
        {t('common.close')}
      </Button>
    </>
  )

  return (
    <Drawer
      open={open}
      onClose={onClose}
      title={integration.name}
      description={`${typeLabel} · ${integration.id}`}
      width={560}
      footer={footer}
    >
      <div className="space-y-4">
        <div className="flex flex-wrap items-center gap-2">
          <StatusBadge tone={health.tone} label={health.label} icon={health.icon} />
          <Badge tone={sourceBadgeTone(kind)}>
            {kind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
            {sourceLabel(integration, t)}
          </Badge>
          {paymentOwned && (
            <Badge tone="info">
              <CreditCard className="h-3 w-3" aria-hidden="true" />
              {t('integration.paymentOwned')}
            </Badge>
          )}
          {readOnly && (
            <Badge tone="default">
              <Lock className="h-3 w-3" aria-hidden="true" />
              {t('integration.readOnly', { defaultValue: 'Read-only' })}
            </Badge>
          )}
          {integration.bound && (
            <Badge tone="info">{t('integration.bound')}</Badge>
          )}
          {integration.type === 'oms' && integration.authorized === false && isAuthorizationApplicable(integration) && (
            <Badge tone="danger">{t('integration.unauthorized')}</Badge>
          )}
          {integration.scopeRestricted && integration.type === 'oms' && (
            <Badge tone="default">{t('integration.maisonScoped', { defaultValue: 'Maison-scoped' })}</Badge>
          )}
          {integration.environment && <Badge tone="default">{integration.environment}</Badge>}
        </div>

        {readOnly && (
          <div
            role="note"
            className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info"
          >
            <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <div className="min-w-0">
              <p className="font-medium">{t('integration.readOnlyNoticeTitle', { defaultValue: 'Read-only in Integration' })}</p>
              <p className="mt-0.5 break-words">{readOnlyReasonLabel(integration, t, { isGroup })}</p>
            </div>
          </div>
        )}

        <section className="border-t border-surface-border pt-4">
          <h4 className="mb-2 text-xs font-semibold uppercase tracking-wider text-surface-muted">
            {t('integration.detail')}
          </h4>
          <dl className="grid grid-cols-1 gap-x-4 gap-y-3 sm:grid-cols-2">
            <DetailRow label={t('integration.type')}>{typeLabel}</DetailRow>
            <DetailRow label={t('integration.version')}>{integration.version}</DetailRow>
            <DetailRow label={t('integration.owner')}>{integration.owner || '-'}</DetailRow>
            <DetailRow label={t('integration.connectorId', { defaultValue: 'Connector ID' })}>
              <span className="font-mono text-xs">{integration.id || '-'}</span>
            </DetailRow>
            <DetailRow label={t('integration.source')}>
              <span className="break-all font-mono text-xs">{integration.source || '-'}</span>
              <span className="ml-2 text-xs font-normal text-surface-muted">({sourceLabel(integration, t)})</span>
            </DetailRow>
            <DetailRow label={t('integration.environment')}>{integration.environment || '-'}</DetailRow>
            <DetailRow label={t('integration.instance')}>
              <span className="break-all font-mono text-xs">{integration.instanceId || '-'}</span>
            </DetailRow>
            <DetailRow label={t('integration.probed', { defaultValue: 'Probed' })}>
              {integration.probed === true ? t('common.yes') : t('common.no')}
            </DetailRow>
            <DetailRow label={t('integration.provider', { defaultValue: 'Provider' })}>
              {integration.provider || '-'}
            </DetailRow>
            <DetailRow label={t('integration.mappingProfile', { defaultValue: 'Mapping Profile' })}>
              {integration.mappingProfile || '-'}
            </DetailRow>
            <DetailRow label={t('integration.authMode', { defaultValue: 'Auth Mode' })}>
              {integration.authMode || 'NONE'}
              {integration.authMode && integration.authMode.toUpperCase() !== 'NONE' && (
                <span className="ml-2 text-xs font-normal text-surface-muted">
                  {integration.credentialConfigured
                    ? t('integration.credentialConfigured', { defaultValue: 'Secret reference configured' })
                    : t('integration.credentialMissing', { defaultValue: 'Credential reference missing' })}
                </span>
              )}
            </DetailRow>
            <DetailRow label={t('integration.configSource', { defaultValue: 'Config Source' })}>
              {integration.configSource || '-'}
              {integration.configVersion ? ` · ${integration.configVersion}` : ''}
            </DetailRow>
            <DetailRow label={t('integration.endpoint', { defaultValue: 'Endpoint' })}>
              <span className="break-all font-mono text-xs">{integration.endpoint || '-'}</span>
            </DetailRow>
            <DetailRow label={t('integration.timeoutMs', { defaultValue: 'Timeout' })}>
              {typeof integration.timeoutMs === 'number' ? `${integration.timeoutMs} ms` : '-'}
            </DetailRow>
            <DetailRow label={t('integration.healthPath', { defaultValue: 'Health Path' })}>
              <span className="font-mono text-xs">{integration.healthPath || '/health'}</span>
            </DetailRow>
            {integration.instanceVersion && (
              <DetailRow label={t('integration.instanceVersion', { defaultValue: 'Instance Version' })}>
                {integration.instanceVersion}
              </DetailRow>
            )}
          </dl>
          {integration.description && (
            <p className="mt-3 text-xs leading-relaxed text-surface-secondary">{connectorDescription(integration, t)}</p>
          )}
        </section>

        <section className="border-t border-surface-border pt-4">
          <h4 className="mb-2 text-xs font-semibold uppercase tracking-wider text-surface-muted">
            {t('integration.healthStatus')}
          </h4>
          <dl className="grid grid-cols-1 gap-x-4 gap-y-3 sm:grid-cols-2">
            <DetailRow label={t('integration.healthStatus')}>
              <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />
            </DetailRow>
            <DetailRow label={t('integration.healthSource', { defaultValue: 'Health Source' })}>
              {health.healthSource || '-'}
            </DetailRow>
            <DetailRow label={t('integration.lastCheckedAt', { defaultValue: 'Last Checked At' })}>
              {integration.lastCheckedAt ? formatDateTime(integration.lastCheckedAt) : t('integration.neverProbed', { defaultValue: 'Never probed' })}
            </DetailRow>
            <DetailRow label={t('integration.storedStatus', { defaultValue: 'Configured Status' })}>
              {integration.storedStatus || integration.status || '-'}
            </DetailRow>
            <DetailRow label={t('integration.healthGate', { defaultValue: 'Switch Health Gate' })}>
              {healthGateLabel(integration, t)}
            </DetailRow>
            {typeof integration.responseTimeMs === 'number' && (
              <DetailRow label={t('integration.probeLatency', { defaultValue: 'Probe Latency' })}>
                {integration.responseTimeMs} ms
              </DetailRow>
            )}
          </dl>
          <div className="mt-3 flex items-start gap-2 rounded-md bg-surface-subtle px-3 py-2 text-xs text-surface-secondary">
            <Info className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span className="break-words">{healthDetailLabel(integration, t)}</span>
          </div>
        </section>

        <section className="border-t border-surface-border pt-4">
          <h4 className="mb-2 text-xs font-semibold uppercase tracking-wider text-surface-muted">
            {t('integration.authorizationTitle', { defaultValue: 'Authorization & Binding' })}
          </h4>
          <dl className="grid grid-cols-1 gap-x-4 gap-y-3 sm:grid-cols-2">
            <DetailRow label={t('integration.authorization', { defaultValue: 'Authorized' })}>
              {!isAuthorizationApplicable(integration)
                ? t('integration.maisonScoped', { defaultValue: 'Maison-scoped' })
                : integration.authorized === undefined
                  ? '-'
                  : integration.authorized
                    ? t('workspace.authorized')
                    : t('integration.unauthorized')}
            </DetailRow>
            <DetailRow label={t('integration.authorizationSource', { defaultValue: 'Authorization Source' })}>
              {integration.authorizationSource || '-'}
            </DetailRow>
            <DetailRow label={t('integration.bound')}>
              {integration.bound ? t('common.yes') : t('common.no')}
            </DetailRow>
            <DetailRow label={t('integration.switchable', { defaultValue: 'Switchable' })}>
              {integration.switchable === undefined
                ? '-'
                : integration.switchable
                  ? t('common.yes')
                  : t('common.no')}
            </DetailRow>
            <DetailRow label={t('integration.readOnly', { defaultValue: 'Read-only' })}>
              {readOnly ? t('common.yes') : t('common.no')}
            </DetailRow>
            <DetailRow label={t('integration.readOnlyReason', { defaultValue: 'Read-only Reason' })}>
              {readOnly ? readOnlyReasonLabel(integration, t, { isGroup }) : integration.readOnlyReason || '-'}
            </DetailRow>
          </dl>
        </section>

        {integration.lastOperation && (
          <section className="border-t border-surface-border pt-4">
            <h4 className="mb-2 text-xs font-semibold uppercase tracking-wider text-surface-muted">
              {t('integration.operationLogs')}
            </h4>
            <div className="rounded-md border border-surface-border bg-surface-page p-3 text-sm">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="font-medium text-surface-ink">
                  {operationActionLabel(integration.lastOperation.action, t)}
                </span>
                <span className="text-xs tabular-nums text-surface-muted">
                  {integration.lastOperation.timestamp ? formatDateTime(integration.lastOperation.timestamp) : '-'}
                </span>
              </div>
              <p
                className={`mt-1 text-xs ${
                  integration.lastOperation.success ? 'text-status-success' : 'text-status-error'
                }`}
              >
                {integration.lastOperation.success
                  ? t('integration.operationSucceeded')
                  : t('integration.operationFailed')}
                {integration.lastOperation.availabilityStatus ? ` · ${integration.lastOperation.availabilityStatus}` : ''}
                {integration.lastOperation.message ? ` · ${integration.lastOperation.message}` : ''}
              </p>
            </div>
          </section>
        )}
      </div>
    </Drawer>
  )
}
