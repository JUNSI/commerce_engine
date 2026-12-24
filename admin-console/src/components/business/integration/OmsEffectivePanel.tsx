import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import {
  Activity,
  ArrowRightLeft,
  Link2,
  Lock,
  ShieldCheck,
} from 'lucide-react'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'
import PageState from '@/components/PageState'
import StatusBadge from '@/components/ui/StatusBadge'
import { formatDateTime } from '@/utils/format'
import {
  deriveHealth,
  parseIntegration,
  sourceBadgeTone,
  sourceKind,
  sourceLabel,
  type IntegrationConnector,
} from './integrationUtils'

type InterfaceFilter = 'all' | 'active' | 'passthrough' | 'push' | 'local'

const FILTER_ORDER: InterfaceFilter[] = ['all', 'active', 'passthrough', 'push', 'local']

const CATEGORY_TONE: Record<string, BadgeTone> = {
  active: 'info',
  passthrough: 'warning',
  push: 'success',
  local: 'default',
}

const STATE_TONE: Record<string, BadgeTone> = {
  ACTIVE: 'success',
  SIMULATED: 'warning',
  FLAG_DISABLED: 'default',
  FAIL_CLOSED: 'danger',
  CONTRACT_ONLY: 'default',
  NOT_WIRED: 'default',
  LEGACY_COMPAT: 'warning',
  LOCAL: 'info',
  INACTIVE: 'default',
}

interface OmsEffectivePanelProps {
  isGroup: boolean
  effective: any | null
  boundConnector: IntegrationConnector | null
  connectors: IntegrationConnector[]
  loading?: boolean
  error?: string | null
  onRetry?: () => void
}

function ConfigCell({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs text-surface-muted">{label}</dt>
      <dd className="mt-0.5 break-words text-xs font-medium text-surface-ink">{children}</dd>
    </div>
  )
}

/**
 * Current effective OMS panel for the OMS tab. Shows the bound connector + instance
 * configuration, runtime flags and a truthful interface inventory grouped by interaction
 * pattern (active request / passthrough / OMS push / local projection).
 */
export default function OmsEffectivePanel({
  isGroup,
  effective,
  boundConnector,
  connectors,
  loading = false,
  error = null,
  onRetry,
}: OmsEffectivePanelProps) {
  const { t } = useTranslation()
  const [filter, setFilter] = useState<InterfaceFilter>('all')

  const connector = effective?.connector
    ? parseIntegration(effective.connector)
    : boundConnector
  const interfaces: any[] = Array.isArray(effective?.interfaces) ? effective.interfaces : []
  const flags = effective?.flags || {}
  const spoke = effective?.spoke || {}
  const lastSwitch = effective?.lastSwitch || null

  const counts = useMemo(() => {
    const result: Record<string, number> = { all: interfaces.length }
    for (const category of FILTER_ORDER) {
      if (category === 'all') continue
      result[category] = interfaces.filter((item) => item.category === category).length
    }
    return result
  }, [interfaces])

  const filteredInterfaces = useMemo(
    () => (filter === 'all' ? interfaces : interfaces.filter((item) => item.category === filter)),
    [filter, interfaces],
  )

  const connectorName = (id: string | null | undefined) => {
    if (!id) return '-'
    return connectors.find((item) => item.id === id)?.name || id
  }

  const heading = (
    <h2 id="oms-effective-title" className="text-base font-semibold text-surface-ink">
      {t('integration.omsEffective.title', { defaultValue: 'Current Effective OMS' })}
    </h2>
  )

  if (isGroup) {
    return (
      <section
        aria-labelledby="oms-effective-title"
        data-testid="oms-effective-panel"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        {heading}
        <p className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <span>{t('integration.omsEffective.groupReadOnly', {
            defaultValue: 'Group workspace is read-only and has no bound OMS. Switch to a Maison workspace to inspect the effective OMS and its interface configuration.',
          })}</span>
        </p>
      </section>
    )
  }

  if (loading && !effective) {
    return (
      <section
        aria-labelledby="oms-effective-title"
        data-testid="oms-effective-panel"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        {heading}
        <PageState state="loading" compact />
      </section>
    )
  }

  if (error && !effective) {
    return (
      <section
        aria-labelledby="oms-effective-title"
        data-testid="oms-effective-panel"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        {heading}
        <EmptyState
          variant="error"
          compact
          description={error}
          onRetry={onRetry}
        />
      </section>
    )
  }

  if (!connector || effective?.bound === false) {
    return (
      <section
        aria-labelledby="oms-effective-title"
        data-testid="oms-effective-panel"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        {heading}
        <EmptyState
          variant="empty"
          compact
          title={t('integration.omsEffective.noBindingTitle', { defaultValue: 'No effective OMS bound for this Maison' })}
          description={t('integration.omsEffective.noBindingDesc', {
            defaultValue: 'Use the switch action on an authorized OMS card above to bind an effective OMS.',
          })}
        />
      </section>
    )
  }

  const health = deriveHealth(connector, t)
  const kind = sourceKind(connector)
  const credentialMissing = Boolean(connector.authMode)
    && connector.authMode !== 'NONE'
    && connector.credentialConfigured !== true
  const timeoutLabel = typeof connector.timeoutMs === 'number' ? `${connector.timeoutMs} ms` : '—'
  const spokeMode = String(spoke.mode || 'unknown')
  const spokeModeTone: BadgeTone = spokeMode === 'live'
    ? (spoke.failClosed ? 'danger' : 'success')
    : spokeMode === 'disabled' ? 'default' : 'warning'
  const lastSwitchLabel = lastSwitch
    ? t('integration.omsEffective.lastSwitchSummary', {
        from: connectorName(lastSwitch.fromConnectorId),
        to: connectorName(lastSwitch.toConnectorId),
        operator: lastSwitch.operatedBy || '-',
        time: lastSwitch.operatedAt ? formatDateTime(lastSwitch.operatedAt) : '-',
        defaultValue: '{{from}} → {{to}} · {{operator}} · {{time}}',
      })
    : t('integration.omsEffective.noLastSwitch', { defaultValue: 'No switch history yet' })

  return (
    <section
      aria-labelledby="oms-effective-title"
      data-testid="oms-effective-panel"
      className="space-y-4 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
    >
      <div className="space-y-2">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="min-w-0 space-y-1.5">
            <div className="flex flex-wrap items-center gap-2">
              <ShieldCheck className="h-4 w-4 text-status-info" aria-hidden="true" />
              {heading}
              <Badge tone="info" size="sm">
                <Link2 className="h-3 w-3" aria-hidden="true" />
                {t('integration.omsEffective.currentBadge', { defaultValue: 'Current' })}
              </Badge>
              <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />
              <Badge tone={sourceBadgeTone(kind)} size="sm">
                {sourceLabel(connector, t)}
              </Badge>
            </div>
            <div className="flex flex-wrap items-baseline gap-2">
              <span className="text-sm font-semibold text-surface-ink">{connector.name}</span>
              <span className="font-mono text-xs text-surface-muted">
                v{connector.version} · {connector.id}
              </span>
            </div>
            <p className="text-xs leading-relaxed text-surface-muted">
              {t('integration.omsEffective.subtitle', {
                defaultValue: 'Currently bound OMS connector instance, effective interface configuration and truthful integration patterns for this Maison.',
              })}
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-1.5">
            <Badge tone={spokeModeTone} size="sm">
              {t('integration.omsEffective.spokeMode', {
                mode: t(`integration.omsEffective.spokeModes.${spokeMode}`, { defaultValue: spokeMode }),
                defaultValue: 'OMS spoke: {{mode}}',
              })}
            </Badge>
            {spoke.failClosed && (
              <Badge tone="danger" size="sm">
                {t('integration.omsEffective.failClosed', { defaultValue: 'Live config incomplete — fail-closed' })}
              </Badge>
            )}
            <Badge tone={flags.simulatorAllowed ? 'warning' : 'default'} size="sm">
              {flags.simulatorAllowed
                ? t('integration.omsEffective.simulatorAllowed', { defaultValue: 'Simulator allowed' })
                : t('integration.omsEffective.simulatorDisabled', { defaultValue: 'Simulator disabled' })}
            </Badge>
            <Badge tone={flags.healthProbeEnabled ? 'success' : 'default'} size="sm">
              {flags.healthProbeEnabled
                ? t('integration.omsEffective.healthProbeEnabled', { defaultValue: 'Live probe enabled' })
                : t('integration.omsEffective.healthProbeDisabled', { defaultValue: 'Live probe disabled' })}
            </Badge>
            <Badge
              tone={flags.callbackVerifyEnabled ? (flags.callbackSecretConfigured ? 'success' : 'danger') : 'warning'}
              size="sm"
            >
              {flags.callbackVerifyEnabled
                ? (flags.callbackSecretConfigured
                    ? t('integration.omsEffective.callbackVerifyReady', { defaultValue: 'Callback verify ready' })
                    : t('integration.omsEffective.callbackSecretMissing', { defaultValue: 'Callback secret missing — fail-closed' }))
                : t('integration.omsEffective.callbackVerifyDisabled', { defaultValue: 'Callback verify disabled' })}
            </Badge>
          </div>
        </div>

        <dl className="grid grid-cols-1 gap-x-4 gap-y-3 rounded-md border border-surface-border bg-surface-page p-3 sm:grid-cols-2 lg:grid-cols-4">
          <ConfigCell label={t('integration.omsEffective.instanceLabel', { defaultValue: 'Instance / Environment' })}>
            <span className="break-all font-mono">{connector.instanceId || '—'}</span>
            <span className="mt-0.5 block font-normal text-surface-muted">
              {connector.environment || '—'} · {connector.instanceVersion || connector.version || '—'}
            </span>
          </ConfigCell>
          <ConfigCell label={t('integration.omsEffective.providerLabel', { defaultValue: 'Provider / Mapping' })}>
            {connector.provider || '—'}
            <span className="mt-0.5 block break-all font-mono font-normal text-surface-muted">
              {connector.mappingProfile || '—'}
            </span>
          </ConfigCell>
          <ConfigCell label={t('integration.endpoint', { defaultValue: 'Endpoint' })}>
            <span className="break-all font-mono">{connector.endpoint || '—'}</span>
          </ConfigCell>
          <ConfigCell label={t('integration.healthPath', { defaultValue: 'Health Path' })}>
            <span className="break-all font-mono">{connector.healthPath || '/health'}</span>
          </ConfigCell>
          <ConfigCell label={t('integration.authMode', { defaultValue: 'Auth Mode' })}>
            {connector.authMode || 'NONE'}
            {connector.authMode && connector.authMode !== 'NONE' && (
              <span className={`mt-0.5 block font-normal ${credentialMissing ? 'text-status-error' : 'text-surface-muted'}`}>
                {credentialMissing
                  ? t('integration.credentialMissing', { defaultValue: 'Credential reference missing' })
                  : t('integration.credentialConfigured', { defaultValue: 'Secret reference configured' })}
              </span>
            )}
          </ConfigCell>
          <ConfigCell label={t('integration.timeoutMs', { defaultValue: 'Timeout' })}>
            <span className="tabular-nums">{timeoutLabel}</span>
          </ConfigCell>
          <ConfigCell label={t('integration.configSource', { defaultValue: 'Config Source' })}>
            {connector.configSource || '—'}
            <span className="mt-0.5 block break-all font-mono font-normal text-surface-muted">
              {connector.configVersion || '—'}
            </span>
          </ConfigCell>
          <ConfigCell label={t('integration.omsEffective.authorizationLabel', { defaultValue: 'Authorization / Bound' })}>
            {connector.authorizationSource || '—'}
            <span className="mt-0.5 block font-normal tabular-nums text-surface-muted">
              {effective?.bindingUpdatedAt ? formatDateTime(effective.bindingUpdatedAt) : '—'}
            </span>
          </ConfigCell>
          <div className="min-w-0 sm:col-span-2 lg:col-span-4">
            <dt className="text-xs text-surface-muted">
              {t('integration.omsEffective.lastSwitchLabel', { defaultValue: 'Last switch' })}
            </dt>
            <dd className="mt-0.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs font-medium text-surface-ink">
              <ArrowRightLeft className="h-3.5 w-3.5 text-surface-muted" aria-hidden="true" />
              <span>{lastSwitchLabel}</span>
              {lastSwitch?.reason && (
                <span className="font-normal text-surface-secondary">
                  · {t('integration.omsEffective.lastSwitchReason', {
                    reason: lastSwitch.reason,
                    defaultValue: 'Reason: {{reason}}',
                  })}
                </span>
              )}
            </dd>
          </div>
        </dl>
      </div>

      <div className="space-y-3 border-t border-surface-border pt-4">
        <div className="flex flex-wrap items-start justify-between gap-2">
          <div className="min-w-0">
            <h3 className="flex items-center gap-2 text-sm font-semibold text-surface-ink">
              <Activity className="h-4 w-4 text-status-info" aria-hidden="true" />
              {t('integration.omsEffective.interfaceInventoryTitle', { defaultValue: 'Integration API inventory' })}
            </h3>
            <p className="mt-1 text-xs leading-relaxed text-surface-muted">
              {t('integration.omsEffective.interfaceInventoryHint', {
                defaultValue: 'Interfaces grouped by real interaction pattern: active request (CE calls OMS), passthrough (real-time OMS query), OMS push (inbound callback/events), and local projection. Only defined or wired capabilities are listed.',
              })}
            </p>
          </div>
          <span className="text-xs tabular-nums text-surface-muted">
            {t('integration.omsEffective.interfaceCount', {
              count: interfaces.length,
              defaultValue: '{{count}} interfaces',
            })}
          </span>
        </div>

        <div
          role="group"
          aria-label={t('integration.omsEffective.interfaceFilterLabel', { defaultValue: 'Filter integration interfaces' })}
          className="flex flex-wrap gap-1.5"
        >
          {FILTER_ORDER.map((option) => {
            const count = counts[option] ?? 0
            if (option !== 'all' && count === 0 && filter !== option) return null
            const active = filter === option
            return (
              <button
                key={option}
                type="button"
                aria-pressed={active}
                onClick={() => setFilter(option)}
                className={`rounded border px-2.5 py-1 text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
                  active
                    ? 'border-primary-700 bg-surface-subtle text-surface-ink'
                    : 'border-surface-border bg-surface-card text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
                }`}
              >
                {t(`integration.omsEffective.categories.${option}`, { defaultValue: option })}
                {' '}
                <span className="tabular-nums text-surface-muted">{count}</span>
              </button>
            )
          })}
        </div>

        {filteredInterfaces.length === 0 ? (
          <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-muted">
            {t('integration.omsEffective.noInterfaces', { defaultValue: 'No interfaces in this category.' })}
          </p>
        ) : (
          <div className="overflow-x-auto max-w-full rounded-md border border-surface-border bg-surface-card">
            <table className="w-full min-w-[960px] border-collapse text-left text-sm">
              <caption className="sr-only">
                {t('integration.omsEffective.interfaceInventoryTitle', { defaultValue: 'Integration API inventory' })}
              </caption>
              <thead className="bg-surface-subtle text-xs font-semibold tracking-[0.04em] text-surface-secondary">
                <tr>
                  <th scope="col" className="border-b border-surface-border px-3 py-2.5 text-left font-semibold">
                    {t('integration.omsEffective.colInterface', { defaultValue: 'Interface' })}
                  </th>
                  <th scope="col" className="border-b border-l border-surface-border px-3 py-2.5 text-left font-semibold">
                    {t('integration.omsEffective.colPattern', { defaultValue: 'Pattern' })}
                  </th>
                  <th scope="col" className="border-b border-l border-surface-border px-3 py-2.5 text-left font-semibold">
                    {t('integration.omsEffective.entryLabel', { defaultValue: 'Platform entry' })}
                  </th>
                  <th scope="col" className="border-b border-l border-surface-border px-3 py-2.5 text-left font-semibold">
                    {t('integration.omsEffective.targetLabel', { defaultValue: 'Target' })}
                  </th>
                  <th scope="col" className="border-b border-l border-surface-border px-3 py-2.5 text-left font-semibold">
                    {t('integration.omsEffective.protocolLabel', { defaultValue: 'Protocol / Auth' })}
                  </th>
                  <th scope="col" className="border-b border-l border-surface-border px-3 py-2.5 text-right font-semibold">
                    {t('integration.omsEffective.colState', { defaultValue: 'State' })}
                  </th>
                </tr>
              </thead>
              <tbody>
                {filteredInterfaces.map((item: any) => (
                  <tr
                    key={item.id}
                    data-testid={`oms-interface-${item.id}`}
                    data-category={item.category}
                    className="align-top odd:bg-surface-card even:bg-surface-page hover:bg-surface-subtle/50"
                  >
                    <td className="border-b border-surface-border/70 px-3 py-2.5">
                      <div className="text-sm font-medium text-surface-ink">
                        {t(`integration.omsEffective.items.${item.id}.name`, { defaultValue: item.id })}
                      </div>
                      <p className="mt-0.5 max-w-[280px] break-words text-xs leading-relaxed text-surface-secondary">
                        {t(`integration.omsEffective.items.${item.id}.desc`, { defaultValue: '' })}
                      </p>
                    </td>
                    <td className="whitespace-nowrap border-b border-l border-surface-border/70 px-3 py-2.5">
                      <div className="flex flex-col items-start gap-1">
                        <Badge tone={CATEGORY_TONE[item.category] || 'default'} size="sm">
                          {t(`integration.omsEffective.categories.${item.category}`, { defaultValue: item.category })}
                        </Badge>
                        <span className="text-xs text-surface-muted">
                          {t(`integration.omsEffective.directions.${item.direction}`, { defaultValue: item.direction })}
                        </span>
                      </div>
                    </td>
                    <td className="border-b border-l border-surface-border/70 px-3 py-2.5">
                      <span className="break-all font-mono text-xs text-surface-ink">{item.entry || '—'}</span>
                    </td>
                    <td className="border-b border-l border-surface-border/70 px-3 py-2.5">
                      <span className="break-all font-mono text-xs text-surface-ink">{item.target || '—'}</span>
                    </td>
                    <td className="border-b border-l border-surface-border/70 px-3 py-2.5">
                      <span className="break-words text-xs text-surface-secondary">
                        {item.protocol || '—'}
                        {item.auth ? ` · ${item.auth}` : ''}
                      </span>
                    </td>
                    <td className="whitespace-nowrap border-b border-l border-surface-border/70 px-3 py-2.5 text-right">
                      <Badge tone={STATE_TONE[item.state] || 'default'} size="sm">
                        {t(`integration.omsEffective.states.${item.state}`, { defaultValue: item.state })}
                      </Badge>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </section>
  )
}
