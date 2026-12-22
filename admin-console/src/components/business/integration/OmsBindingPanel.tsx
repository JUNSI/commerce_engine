import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import {
  AlertTriangle,
  ArrowRightLeft,
  CreditCard,
  Download,
  Eye,
  FlaskConical,
  History,
  Info,
  Link2,
  Lock,
  RefreshCw,
  Server,
  ShieldAlert,
} from 'lucide-react'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import Input from '@/components/ui/Input'
import NativeSelect from '@/components/ui/NativeSelect'
import StatusBadge from '@/components/ui/StatusBadge'
import Pagination from '@/components/ui/Pagination'
import EmptyState from '@/components/EmptyState'
import { formatDateTime } from '@/utils/format'
import {
  deriveHealth,
  healthDetailLabel,
  isAuthorizationApplicable,
  isConnectorReadOnly,
  isPaymentOwned,
  isSwitchEligible,
  operationActionLabel,
  readOnlyReasonLabel,
  sourceBadgeTone,
  sourceKind,
  sourceLabel,
  type IntegrationConnector,
} from './integrationUtils'

export interface OmsHistoryRow {
  id?: number | string
  fromConnectorId?: string | null
  toConnectorId?: string | null
  reason?: string | null
  operatedBy?: string | null
  operatedAt?: string | null
  traceId?: string | null
  idempotent?: boolean
}

export interface OmsHistoryFilters {
  connectorId?: string
  operator?: string
  from?: string
  to?: string
}

interface OmsBindingPanelProps {
  integrations: IntegrationConnector[]
  boundOms: IntegrationConnector | null
  isGroup: boolean
  canSwitch: boolean
  switchingId: string | null
  scopeLabel: string
  onSwitchOver: (connector: IntegrationConnector) => void
  onViewDetail: (connectorId: string) => void
  history: {
    rows: OmsHistoryRow[]
    loading: boolean
    error: string | null
    onRetry: () => void
    enabled: boolean
    total?: number
    page?: number
    size?: number
    filters?: OmsHistoryFilters
    onApplyFilters?: (filters: OmsHistoryFilters) => void
    onPageChange?: (page: number) => void
    onExport?: () => void
    exporting?: boolean
  }
}

function MiniRow({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs text-surface-muted">{label}</dt>
      <dd className="mt-0.5 break-words text-sm text-surface-ink">{children}</dd>
    </div>
  )
}

export default function OmsBindingPanel({
  integrations,
  boundOms,
  isGroup,
  canSwitch,
  switchingId,
  scopeLabel,
  onSwitchOver,
  onViewDetail,
  history,
}: OmsBindingPanelProps) {
  const { t } = useTranslation()
  const [draftFilters, setDraftFilters] = useState<OmsHistoryFilters>(history.filters || {})

  useEffect(() => {
    setDraftFilters(history.filters || {})
  }, [history.filters])

  const omsConnectors = integrations
    .filter((item) => item.type === 'oms')
    .sort((a, b) => a.name.localeCompare(b.name))

  const connectorNameById = new Map(integrations.map((item) => [item.id, item.name]))

  const boundHealth = boundOms ? deriveHealth(boundOms, t) : null
  const boundKind = boundOms ? sourceKind(boundOms) : 'unverified'

  const applyFilters = (event?: React.FormEvent) => {
    event?.preventDefault()
    history.onApplyFilters?.({
      connectorId: draftFilters.connectorId || undefined,
      operator: draftFilters.operator?.trim() || undefined,
      from: draftFilters.from || undefined,
      to: draftFilters.to || undefined,
    })
  }

  const resetFilters = () => {
    setDraftFilters({})
    history.onApplyFilters?.({})
  }

  return (
    <div className="space-y-5">
      <section
        aria-labelledby="current-oms-title"
        className="rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <Server className="h-4 w-4 text-status-info" aria-hidden="true" />
            <h2 id="current-oms-title" className="text-base font-semibold text-surface-ink">
              {t('integration.currentOmsBinding', { defaultValue: 'Current OMS Binding' })}
            </h2>
          </div>
          <span className="text-xs text-surface-muted">
            {t('integration.scope', { defaultValue: 'Scope' })}: {scopeLabel}
          </span>
        </div>

        {boundOms && boundHealth ? (
          <div className="space-y-4">
            <div className="flex flex-wrap items-center gap-2">
              <h3 className="text-sm font-semibold text-surface-ink">{boundOms.name}</h3>
              <span className="text-xs text-surface-muted">v{boundOms.version}</span>
              <StatusBadge tone={boundHealth.tone} label={boundHealth.label} icon={boundHealth.icon} size="sm" />
              <Badge tone={sourceBadgeTone(boundKind)} size="sm">
                {boundKind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
                {sourceLabel(boundOms, t)}
              </Badge>
              <Badge tone="info" size="sm">
                <Link2 className="h-3 w-3" aria-hidden="true" />
                {t('integration.bound')}
              </Badge>
              {boundOms.environment && <Badge tone="default" size="sm">{boundOms.environment}</Badge>}
            </div>
            <dl className="grid grid-cols-1 gap-x-4 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">
              <MiniRow label={t('integration.connectorId', { defaultValue: 'Connector ID' })}>
                <span className="break-all font-mono text-xs">{boundOms.id}</span>
              </MiniRow>
              <MiniRow label={t('integration.source')}>
                <span className="break-all font-mono text-xs">{boundOms.source || '-'}</span>
              </MiniRow>
              <MiniRow label={t('integration.instance')}>
                <span className="break-all font-mono text-xs">{boundOms.instanceId || '-'}</span>
              </MiniRow>
              <MiniRow label={t('integration.provider', { defaultValue: 'Provider' })}>
                {boundOms.provider || '-'}
              </MiniRow>
              <MiniRow label={t('integration.mappingProfile', { defaultValue: 'Mapping Profile' })}>
                {boundOms.mappingProfile || '-'}
              </MiniRow>
              <MiniRow label={t('integration.authorizationSource', { defaultValue: 'Authorization Source' })}>
                {boundOms.authorizationSource || '-'}
              </MiniRow>
              <MiniRow label={t('integration.healthSource', { defaultValue: 'Health Source' })}>
                {boundHealth.healthSource}
              </MiniRow>
              <MiniRow label={t('integration.lastCheckedAt', { defaultValue: 'Last Checked At' })}>
                {boundOms.lastCheckedAt
                  ? formatDateTime(boundOms.lastCheckedAt)
                  : t('integration.neverProbed', { defaultValue: 'Never probed' })}
              </MiniRow>
              <MiniRow label={t('integration.healthDetail', { defaultValue: 'Health Detail' })}>
                {healthDetailLabel(boundOms, t)}
              </MiniRow>
              {boundOms.lastOperation && (
                <MiniRow label={t('integration.lastOperation', { defaultValue: 'Last operation' })}>
                  {operationActionLabel(boundOms.lastOperation.action, t)} ·{' '}
                  {boundOms.lastOperation.timestamp ? formatDateTime(boundOms.lastOperation.timestamp) : '-'} ·{' '}
                  {boundOms.lastOperation.success ? t('integration.operationSucceeded') : t('integration.operationFailed')}
                  {boundOms.lastOperation.availabilityStatus ? ` · ${boundOms.lastOperation.availabilityStatus}` : ''}
                </MiniRow>
              )}
            </dl>
            <div className="flex flex-wrap gap-2">
              <Button type="button" size="md" variant="secondary" onClick={() => onViewDetail(boundOms.id)}>
                <Eye className="h-4 w-4" aria-hidden="true" />
                {t('integration.viewDetails', { defaultValue: 'View Details' })}
              </Button>
            </div>
          </div>
        ) : (
          <EmptyState
            variant="empty"
            compact
            title={t('integration.noOmsBound', { defaultValue: 'No OMS connector is bound' })}
            description={t('integration.noOmsBoundDesc', {
              defaultValue: 'An authorized OMS connector must be bound in a Maison workspace before availability queries can run.',
            })}
          />
        )}
      </section>

      {(isGroup || !canSwitch) && (
        <div
          role="note"
          className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info"
        >
          <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <span>
            {isGroup
              ? t('integration.groupReadOnlyShort', {
                  defaultValue: 'Group workspace is read-only; switch to a Maison workspace to change bindings.',
                })
              : t('integration.switchPermissionRequired', {
                  defaultValue: 'Your role can view OMS bindings but does not have the ic:adapter:switch permission.',
                })}
          </span>
        </div>
      )}

      <section
        aria-labelledby="oms-matrix-title"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <ShieldAlert className="h-4 w-4 text-status-info" aria-hidden="true" />
            <h2 id="oms-matrix-title" className="text-base font-semibold text-surface-ink">
              {t('integration.omsAuthorizationMatrix', { defaultValue: 'OMS Authorization & Switchability' })}
            </h2>
          </div>
          <span className="text-xs text-surface-muted">
            {t('integration.omsAuthorizationHint', {
              defaultValue: 'Authorization, health gate and switch eligibility are returned by Integration Runtime.',
            })}
          </span>
        </div>

        {omsConnectors.length === 0 ? (
          <EmptyState
            variant="empty"
            compact
            title={t('integration.noOmsConnectors', { defaultValue: 'No OMS connectors configured' })}
          />
        ) : (
          <ul className="space-y-3">
            {omsConnectors.map((item) => {
              const health = deriveHealth(item, t)
              const kind = sourceKind(item)
              const paymentOwned = isPaymentOwned(item)
              const readOnly = isConnectorReadOnly(item, { isGroup })
              const eligible = canSwitch && isSwitchEligible(item, { isGroup, canSwitchPermission: canSwitch })
              const isSwitchingThis = switchingId === item.id
              const applicable = isAuthorizationApplicable(item)
              return (
                <li
                  key={item.id}
                  className="flex flex-col gap-3 rounded-md border border-surface-border bg-surface-page p-3 md:flex-row md:items-start md:justify-between"
                >
                  <div className="min-w-0 space-y-2">
                    <div className="flex flex-wrap items-center gap-2">
                      <h3 className="text-sm font-semibold text-surface-ink">{item.name}</h3>
                      <span className="text-xs text-surface-muted">v{item.version}</span>
                      <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />
                      <Badge tone={sourceBadgeTone(kind)} size="sm">
                        {kind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
                        {sourceLabel(item, t)}
                      </Badge>
                      {item.bound && (
                        <Badge tone="info" size="sm">
                          <Link2 className="h-3 w-3" aria-hidden="true" />
                          {t('integration.bound')}
                        </Badge>
                      )}
                      {item.authorized === false && applicable && (
                        <Badge tone="danger" size="sm">
                          {t('integration.unauthorized')}
                        </Badge>
                      )}
                      {item.authorized === true && !item.bound && applicable && (
                        <Badge tone="success" size="sm">
                          {t('workspace.authorized')}
                        </Badge>
                      )}
                      {!applicable && item.type === 'oms' && (
                        <Badge tone="default" size="sm">
                          {t('integration.maisonScoped', { defaultValue: 'Maison-scoped' })}
                        </Badge>
                      )}
                      {paymentOwned && (
                        <Badge tone="info" size="sm">
                          <CreditCard className="h-3 w-3" aria-hidden="true" />
                          {t('integration.paymentOwned')}
                        </Badge>
                      )}
                      {readOnly && (
                        <Badge tone="default" size="sm">
                          <Lock className="h-3 w-3" aria-hidden="true" />
                          {t('integration.readOnly', { defaultValue: 'Read-only' })}
                        </Badge>
                      )}
                    </div>
                    <dl className="grid grid-cols-1 gap-x-4 gap-y-2 sm:grid-cols-2 lg:grid-cols-3">
                      <MiniRow label={t('integration.connectorId', { defaultValue: 'Connector ID' })}>
                        <span className="break-all font-mono text-xs">{item.id}</span>
                      </MiniRow>
                      <MiniRow label={t('integration.authorizationSource', { defaultValue: 'Authorization Source' })}>
                        {item.authorizationSource || '-'}
                      </MiniRow>
                      <MiniRow label={t('integration.environment')}>{item.environment || '-'}</MiniRow>
                      <MiniRow label={t('integration.instance')}>
                        <span className="break-all font-mono text-xs">{item.instanceId || '-'}</span>
                      </MiniRow>
                      <MiniRow label={t('integration.source')}>
                        <span className="break-all font-mono text-xs">{item.source || '-'}</span>
                      </MiniRow>
                      <MiniRow label={t('integration.healthDetail', { defaultValue: 'Health Detail' })}>
                        {healthDetailLabel(item, t)}
                      </MiniRow>
                    </dl>
                    {readOnly && (
                      <p className="flex items-start gap-1.5 text-xs text-surface-muted">
                        <Info className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                        <span className="break-words">{readOnlyReasonLabel(item, t, { isGroup })}</span>
                      </p>
                    )}
                  </div>
                  <div className="flex shrink-0 flex-wrap gap-2 md:flex-col">
                    <Button type="button" size="md" variant="secondary" onClick={() => onViewDetail(item.id)}>
                      <Eye className="h-4 w-4" aria-hidden="true" />
                      {t('integration.viewDetails', { defaultValue: 'View Details' })}
                    </Button>
                    {eligible && (
                      <Button
                        type="button"
                        size="md"
                        variant="primary"
                        loading={isSwitchingThis}
                        disabled={switchingId !== null && !isSwitchingThis}
                        onClick={() => onSwitchOver(item)}
                      >
                        {!isSwitchingThis && <ArrowRightLeft className="h-4 w-4" aria-hidden="true" />}
                        {t('integration.switchOver')}
                      </Button>
                    )}
                  </div>
                </li>
              )
            })}
          </ul>
        )}
      </section>

      <section
        aria-labelledby="oms-history-title"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <History className="h-4 w-4 text-status-info" aria-hidden="true" />
            <h2 id="oms-history-title" className="text-base font-semibold text-surface-ink">
              {t('integration.historyTitle', { defaultValue: 'OMS Switch History' })}
            </h2>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-xs text-surface-muted">
              {t('integration.historyHint', {
                defaultValue: 'Paged binding switches with operator, reason, filters and export (Integration Runtime).',
              })}
            </span>
            {history.enabled && history.onExport && (
              <Button
                type="button"
                size="sm"
                variant="secondary"
                loading={history.exporting}
                onClick={history.onExport}
              >
                {!history.exporting && <Download className="h-3.5 w-3.5" aria-hidden="true" />}
                {t('common.export')}
              </Button>
            )}
          </div>
        </div>

        {!isGroup && history.enabled && (
          <form
            onSubmit={applyFilters}
            className="grid grid-cols-1 gap-2 rounded-md border border-surface-border bg-surface-page p-3 sm:grid-cols-2 lg:grid-cols-5"
            aria-label={t('integration.historyFiltersLabel', { defaultValue: 'OMS switch history filters' })}
          >
            <NativeSelect
              id="oms-history-connector"
              aria-label={t('integration.connector', { defaultValue: 'Connector' })}
              value={draftFilters.connectorId || ''}
              onChange={(e) => setDraftFilters({ ...draftFilters, connectorId: e.target.value || undefined })}
              className="w-full"
            >
              <option value="">{t('integration.filterAllConnectors', { defaultValue: 'All connectors' })}</option>
              {omsConnectors.map((item) => (
                <option key={item.id} value={item.id}>{item.name}</option>
              ))}
            </NativeSelect>
            <Input
              id="oms-history-operator"
              aria-label={t('integration.historyOperator', { defaultValue: 'Operated By' })}
              placeholder={t('integration.historyOperator', { defaultValue: 'Operated By' })}
              value={draftFilters.operator || ''}
              onChange={(e) => setDraftFilters({ ...draftFilters, operator: e.target.value })}
            />
            <Input
              id="oms-history-from"
              type="date"
              aria-label={t('integration.historyFrom', { defaultValue: 'From date' })}
              value={draftFilters.from || ''}
              onChange={(e) => setDraftFilters({ ...draftFilters, from: e.target.value })}
            />
            <Input
              id="oms-history-to"
              type="date"
              aria-label={t('integration.historyTo', { defaultValue: 'To date' })}
              value={draftFilters.to || ''}
              onChange={(e) => setDraftFilters({ ...draftFilters, to: e.target.value })}
            />
            <div className="flex flex-wrap items-center gap-2">
              <Button type="submit" size="md" variant="primary">
                {t('integration.applyFilters', { defaultValue: 'Apply' })}
              </Button>
              <Button type="button" size="md" variant="secondary" onClick={resetFilters}>
                {t('integration.clearFilters', { defaultValue: 'Clear Filters' })}
              </Button>
            </div>
          </form>
        )}

        {isGroup || !history.enabled ? (
          <div
            role="note"
            className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info"
          >
            <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>
              {t('integration.historyGroupReadOnly', {
                defaultValue: 'Switch to a Maison workspace to view OMS switch history.',
              })}
            </span>
          </div>
        ) : history.loading ? (
          <div className="space-y-2" role="status" aria-busy="true" aria-live="polite">
            {[0, 1, 2].map((i) => (
              <div key={i} className="h-16 animate-pulse rounded-md bg-surface-subtle" />
            ))}
            <span className="sr-only">{t('common.loading')}</span>
          </div>
        ) : history.error ? (
          <div
            role="alert"
            className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
          >
            <span className="flex items-start gap-2">
              <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              {history.error}
            </span>
            <Button type="button" size="md" variant="secondary" onClick={history.onRetry}>
              <RefreshCw className="h-4 w-4" aria-hidden="true" />
              {t('common.retry')}
            </Button>
          </div>
        ) : history.rows.length === 0 ? (
          <EmptyState
            variant="empty"
            compact
            title={t('integration.historyEmpty', { defaultValue: 'No OMS switch history yet' })}
          />
        ) : (
          <>
            <ul className="space-y-2">
              {history.rows.map((row, index) => {
                const fromId = row.fromConnectorId
                const toId = row.toConnectorId
                const fromName = fromId ? connectorNameById.get(fromId) || fromId : '-'
                const toName = toId ? connectorNameById.get(toId) || toId : '-'
                return (
                  <li
                    key={row.id ?? `${fromId || 'none'}-${toId || 'none'}-${index}`}
                    className="rounded-md border border-surface-border bg-surface-page p-3"
                  >
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-sm font-medium text-surface-ink">{fromName}</span>
                      <ArrowRightLeft className="h-3.5 w-3.5 text-surface-muted" aria-hidden="true" />
                      <span className="text-sm font-medium text-status-info">{toName}</span>
                      {row.idempotent && (
                        <Badge tone="default" size="sm">
                          {t('integration.historyIdempotent', { defaultValue: 'Idempotent' })}
                        </Badge>
                      )}
                      <span className="ml-auto text-xs tabular-nums text-surface-muted">
                        {formatDateTime(row.operatedAt)}
                      </span>
                    </div>
                    <dl className="mt-2 grid grid-cols-1 gap-x-4 gap-y-2 sm:grid-cols-2">
                      <MiniRow label={t('integration.historyReason', { defaultValue: 'Reason' })}>
                        {row.reason || '-'}
                      </MiniRow>
                      <MiniRow label={t('integration.historyOperator', { defaultValue: 'Operated By' })}>
                        {row.operatedBy || '-'}
                        {row.traceId && (
                          <span className="ml-2 inline-flex flex-wrap items-center gap-1 break-all font-mono text-xs text-surface-muted">
                            <span>trace: {row.traceId}</span>
                            <Link to="/sc/audit" className="text-status-info hover:underline">
                              {t('integration.openAuditLog', { defaultValue: 'Governance audit log' })}
                            </Link>
                          </span>
                        )}
                      </MiniRow>
                    </dl>
                  </li>
                )
              })}
            </ul>
            {typeof history.total === 'number' && history.total > 0 && history.onPageChange && (
              <Pagination
                current={(history.page ?? 0) + 1}
                pageSize={history.size ?? 10}
                total={history.total}
                onChange={(nextPage) => history.onPageChange?.(Math.max(0, nextPage - 1))}
              />
            )}
          </>
        )}
      </section>
    </div>
  )
}
