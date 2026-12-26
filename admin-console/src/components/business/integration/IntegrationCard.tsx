import { useTranslation } from 'react-i18next'
import {
  ArrowRightLeft,
  CreditCard,
  Database,
  Eye,
  FlaskConical,
  Globe,
  Link2,
  Lock,
  Server,
  ShieldAlert,
  Truck,
  Users,
} from 'lucide-react'
import Button from '@/components/ui/Button'
import { formatDateTime } from '@/utils/format'
import StatusInline from '@/components/ui/StatusInline'
import Tag from '@/components/ui/Tag'
import {
  deriveHealth,
  isAuthorizationApplicable,
  isConnectorReadOnly,
  isPaymentOwned,
  operationActionLabel,
  sourceKind,
  sourceLabel,
  connectorDescription,
  type IntegrationConnector,
} from './integrationUtils'

type IntegrationType = 'oms' | 'payment' | 'logistics' | 'sap' | 'crm' | 'channel' | string

const typeIcons: Record<string, React.ElementType> = {
  oms: Server,
  payment: CreditCard,
  pay: CreditCard,
  logistics: Truck,
  sap: Database,
  crm: Users,
  channel: Globe,
}

export interface IntegrationCardProps {
  connector: IntegrationConnector
  onViewDetail?: () => void
  onSwitchOver?: () => void
  canSwitch?: boolean
  switching?: boolean
  switchDisabled?: boolean
  isGroup?: boolean
}

export default function IntegrationCard({
  connector,
  onViewDetail,
  onSwitchOver,
  canSwitch = false,
  switching = false,
  switchDisabled = false,
  isGroup = false,
}: IntegrationCardProps) {
  const { t } = useTranslation()
  const type = (connector.type || 'unknown') as IntegrationType
  const Icon = typeIcons[type] || Server
  const health = deriveHealth(connector, t)
  const paymentOwned = isPaymentOwned(connector)
  const readOnly = isConnectorReadOnly(connector, { isGroup })
  const kind = sourceKind(connector)
  const typeLabel = t(`integration.types.${type}`, { defaultValue: type.toUpperCase() })

  return (
    <article
      data-testid="integration-card"
      data-connector-id={connector.id}
      className="relative flex h-full flex-col rounded-md border border-surface-border bg-surface-card p-5 text-surface-ink transition-colors hover:border-gold-400/70"
    >
      <div className="flex min-w-0 items-start gap-3">
        <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-subtle text-gold-700">
          <Icon className="h-5 w-5" aria-hidden="true" />
        </div>
        <div className="min-w-0 flex-1">
          <h3 className="break-words font-sans text-[16px] font-semibold leading-snug tracking-normal text-surface-ink">{connector.name}</h3>
          <div className="mt-0.5 flex flex-wrap items-center gap-x-2 gap-y-0.5 text-xs text-surface-muted">
            <span>{typeLabel}</span>
            <span aria-hidden="true">·</span>
            <span>v{connector.version}</span>
            {connector.id && (
              <>
                <span aria-hidden="true">·</span>
                <span className="break-all font-mono text-xs">{connector.id}</span>
              </>
            )}
            {connector.environment && (
              <>
                <span aria-hidden="true">·</span>
                <span className="font-mono text-xs">{connector.environment}</span>
              </>
            )}
          </div>
        </div>
      </div>

      <div className="mt-3 flex flex-wrap items-center gap-x-3 gap-y-1.5">
        <StatusInline tone={health.tone} label={health.label} />
        <Tag tone={kind === 'simulated' ? 'gold' : 'neutral'}>
          {kind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
          {sourceLabel(connector, t)}
        </Tag>
        {paymentOwned && (
          <Tag>
            <CreditCard className="h-3 w-3" aria-hidden="true" />
            {t('integration.paymentOwned')}
          </Tag>
        )}
        {readOnly && !paymentOwned && (
          <Tag>
            <Lock className="h-3 w-3" aria-hidden="true" />
            {t('integration.readOnly', { defaultValue: 'Read-only' })}
          </Tag>
        )}
        {connector.bound && type === 'oms' && (
          <Tag>
            <Link2 className="h-3 w-3" aria-hidden="true" />
            {t('integration.bound')}
          </Tag>
        )}
        {connector.authorized === false && type === 'oms' && isAuthorizationApplicable(connector) && (
          <StatusInline tone="danger" label={t('integration.unauthorized')} />
        )}
        {connector.scopeRestricted && type === 'oms' && (
          <Tag>
            <ShieldAlert className="h-3 w-3" aria-hidden="true" />
            {t('integration.maisonScoped', { defaultValue: 'Maison-scoped' })}
          </Tag>
        )}
      </div>

      {connector.description && (
        <p className="mt-3 line-clamp-2 text-xs leading-relaxed text-surface-secondary">{connectorDescription(connector, t)}</p>
      )}

      {connector.lastOperation && (
        <div className="mt-3 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-surface-muted">
          <span className="font-medium text-surface-secondary">
            {t('integration.lastOperation', { defaultValue: 'Last operation' })}:
          </span>
          <span className={connector.lastOperation.success ? 'text-status-success' : 'text-status-error'}>
            {operationActionLabel(connector.lastOperation.action, t)}
          </span>
          {connector.lastOperation.timestamp && (
            <>
              <span aria-hidden="true">·</span>
              <span className="tabular-nums">{connector.lastOperation.timestamp ? formatDateTime(connector.lastOperation.timestamp) : '-'}</span>
            </>
          )}
          <span className={connector.lastOperation.success ? 'text-status-success' : 'text-status-error'}>
            ({connector.lastOperation.success ? t('integration.operationSucceeded') : t('integration.operationFailed')})
          </span>
        </div>
      )}

      <div className="mt-auto flex flex-wrap gap-2 border-t border-surface-border/80 pt-3.5">
        <Button
          type="button"
          size="md"
          variant="secondary"
          className="min-w-[120px] flex-1"
          onClick={onViewDetail}
        >
          <Eye className="h-4 w-4" aria-hidden="true" />
          {t('integration.viewDetails', { defaultValue: 'View Details' })}
        </Button>
        {canSwitch && onSwitchOver && (
          <Button
            type="button"
            size="md"
            variant="primary"
            className="min-w-[120px] flex-1"
            loading={switching}
            disabled={switchDisabled}
            onClick={onSwitchOver}
          >
            {!switching && <ArrowRightLeft className="h-4 w-4" aria-hidden="true" />}
            {t('integration.switchOver')}
          </Button>
        )}
      </div>
    </article>
  )
}
