import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import {
  Activity,
  AlertTriangle,
  ArrowRightLeft,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  CreditCard,
  Database,
  FlaskConical,
  Globe,
  Network,
  Radar,
  RefreshCw,
  Server,
  Settings,
  Truck,
  Users,
  XCircle,
} from 'lucide-react'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import StatusBadge from '@/components/ui/StatusBadge'
import StatusInline from '@/components/ui/StatusInline'
import { useModuleAvailability } from '@/hooks/useModuleAvailability'
import { integrationApi, type SpokeReadiness } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import IntegrationDetailDrawer from './IntegrationDetailDrawer'
import {
  deriveHealth,
  isAuthorizationApplicable,
  operationActionLabel,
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
  healthChecksError?: string | null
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

type ConnectorFilter = 'all' | 'attention' | 'unprobed' | 'probed' | 'disabled'

const MAX_COMPACT_OPERATIONS = 5
const MAX_COMPACT_PROBES = 5

// R0.2 spoke readiness: mode badge grammar (disabled=default, simulated=warning, live=info).
const SPOKE_MODE_TONE: Record<SpokeReadiness['mode'], BadgeTone> = {
  disabled: 'default',
  simulated: 'warning',
  live: 'info',
}

// Platform module flags surfaced as chips; states come only from module-availability.
const MODULE_FLAG_KEYS = [
  'notification',
  'myaccess',
  'customization',
  'pspLive',
  'riskLive',
  'socialLogin',
  'channelsExtended',
] as const

const TYPE_META: Record<string, { icon: React.ElementType; order: number }> = {
  oms: { icon: ArrowRightLeft, order: 0 },
  payment: { icon: CreditCard, order: 1 },
  channel: { icon: Globe, order: 2 },
  logistics: { icon: Truck, order: 3 },
  sap: { icon: Database, order: 4 },
  crm: { icon: Users, order: 5 },
}

function typeMeta(type: string) {
  return TYPE_META[type] || { icon: Server, order: 99 }
}

function SummaryLink({ children, onClick }: { children: React.ReactNode; onClick: () => void }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="inline-flex items-center gap-1 rounded text-xs font-medium text-status-info hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
    >
      {children}
    </button>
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
  healthChecksError = null,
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
  const [selectedConnectorId, setSelectedConnectorId] = useState<string | null>(null)
  const [connectorFilter, setConnectorFilter] = useState<ConnectorFilter>('all')
  const [showAllOperations, setShowAllOperations] = useState(false)
  const [showAllProbeChecks, setShowAllProbeChecks] = useState(false)
  const [showMasterData, setShowMasterData] = useState(false)
  const [showActivity, setShowActivity] = useState(false)
  const [showSpokeReadiness, setShowSpokeReadiness] = useState(false)

  // R0.2: authoritative spoke readiness from Integration Service; never inferred or synthesized.
  const spokeQuery = useQuery({
    queryKey: ['ic-spoke-readiness'],
    queryFn: () => integrationApi.spokes(),
    retry: false,
    staleTime: 30_000,
  })
  const { data: moduleAvailability } = useModuleAvailability()
  const spokes = useMemo(
    () => (Array.isArray(spokeQuery.data?.spokes) ? spokeQuery.data.spokes : []),
    [spokeQuery.data],
  )
  const failClosedCount = spokes.filter((spoke) => spoke.failClosed).length
  const spokeError = spokeQuery.isError
    ? apiErrorMessage(spokeQuery.error, t, 'integration.spokeReadinessLoadFailed')
    : null

  const total = integrations.length
  const simulated = integrations.filter((item) => item.simulated === true).length
  const probed = integrations.filter((item) => item.probed === true).length
  const unprobed = total - probed
  const disabled = integrations.filter(
    (item) => item.status === 'disabled' || item.storedStatus === 'disabled',
  ).length
  const unauthorized = integrations.filter(
    (item) => item.type === 'oms' && item.authorized === false && isAuthorizationApplicable(item),
  ).length
  const probeEnabled = capabilities?.probeEnabled === true
  const canRunProbe = canProbe && probeEnabled && !isGroup

  const connectorNameById = useMemo(
    () => new Map(integrations.map((item) => [item.id, item.name])),
    [integrations],
  )

  const isDisabled = (item: IntegrationConnector) =>
    item.status === 'disabled' || item.storedStatus === 'disabled'

  const isAttention = (item: IntegrationConnector) => {
    if (isDisabled(item)) return true
    if (item.type === 'oms' && item.authorized === false && isAuthorizationApplicable(item)) return true
    if (item.probed === true && deriveHealth(item, t).tone === 'danger') return true
    return item.simulated !== true && item.probed !== true
  }

  const attentionCount = useMemo(
    () => integrations.filter(isAttention).length,
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [integrations, t],
  )
  const unhealthyProbed = useMemo(
    () => integrations.filter((item) => item.probed === true && deriveHealth(item, t).tone === 'danger').length,
    [integrations, t],
  )
  const realUnprobed = useMemo(
    () => integrations.filter((item) => item.simulated !== true && !isDisabled(item) && item.probed !== true).length,
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [integrations],
  )
  const liveProbeable = useMemo(
    () => integrations.filter((item) => item.simulated !== true && !isDisabled(item) && item.instanceConfigured !== false).length,
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [integrations],
  )

  const sortedIntegrations = useMemo(() => {
    const attentionIds = new Set(integrations.filter(isAttention).map((item) => item.id))
    return [...integrations].sort((a, b) => Number(attentionIds.has(b.id)) - Number(attentionIds.has(a.id)))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [integrations, t])

  const summaryHeadline = isGroup
    ? t('integration.runtimeSummaryGroup', { defaultValue: 'Group governance overview' })
    : probed === 0
      ? t('integration.runtimeSummaryNoLive', { defaultValue: 'No live health evidence yet' })
      : t('integration.runtimeSummaryProbed', {
          probed,
          total,
          defaultValue: '{{probed}} of {{total}} connectors have live probe results',
        })

  const summaryCounts = t('integration.runtimeSummaryCountsSimple', {
    total,
    simulated,
    disabled,
    defaultValue: '{{total}} connectors · {{simulated}} simulated · {{disabled}} disabled',
  })

  const attentionChips: Array<{ key: string; label: string; filter: ConnectorFilter }> = []
  if (!isGroup) {
    if (unhealthyProbed > 0) {
      attentionChips.push({
        key: 'unhealthy',
        label: t('integration.runtimeChipUnhealthy', {
          count: unhealthyProbed,
          defaultValue: 'Probe failed {{count}}',
        }),
        filter: 'attention',
      })
    }
    if (unauthorized > 0) {
      attentionChips.push({
        key: 'unauthorized',
        label: t('integration.runtimeChipUnauthorized', {
          count: unauthorized,
          defaultValue: 'Unauthorized OMS {{count}}',
        }),
        filter: 'attention',
      })
    }
    if (realUnprobed > 0) {
      attentionChips.push({
        key: 'real-unprobed',
        label: t('integration.runtimeChipRealUnprobed', {
          count: realUnprobed,
          defaultValue: 'Live unprobed {{count}}',
        }),
        filter: 'attention',
      })
    }
    if (disabled > 0) {
      attentionChips.push({
        key: 'disabled',
        label: t('integration.runtimeChipDisabled', {
          count: disabled,
          defaultValue: 'Disabled {{count}}',
        }),
        filter: 'disabled',
      })
    }
  }

  const focusConnectors = (filter: ConnectorFilter) => {
    setConnectorFilter(filter)
    document.getElementById('runtime-connector-health')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }

  const filterOptions = useMemo(() => {
    const options: Array<{ value: ConnectorFilter; label: string }> = [
      { value: 'all', label: `${t('common.all')} (${total})` },
    ]
    if (attentionCount > 0) {
      options.push({
        value: 'attention',
        label: `${t('integration.runtimeAttentionTitle', { defaultValue: 'Needs attention' })} (${attentionCount})`,
      })
    }
    if (unprobed > 0) {
      options.push({ value: 'unprobed', label: `${t('integration.healthUnprobed')} (${unprobed})` })
    }
    if (probed > 0) {
      options.push({ value: 'probed', label: `${t('integration.probed')} (${probed})` })
    }
    if (disabled > 0) {
      options.push({ value: 'disabled', label: `${t('integration.disabled')} (${disabled})` })
    }
    return options
  }, [attentionCount, disabled, probed, t, total, unprobed])

  const filteredIntegrations = useMemo(() => {
    if (connectorFilter === 'attention') return sortedIntegrations.filter(isAttention)
    if (connectorFilter === 'unprobed') return sortedIntegrations.filter((item) => item.probed !== true)
    if (connectorFilter === 'probed') return sortedIntegrations.filter((item) => item.probed === true)
    if (connectorFilter === 'disabled') return sortedIntegrations.filter(isDisabled)
    return sortedIntegrations
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [connectorFilter, sortedIntegrations, t])

  const groupedConnectors = useMemo(() => {
    const groups = new Map<string, IntegrationConnector[]>()
    for (const item of filteredIntegrations) {
      const key = item.type || 'unknown'
      const list = groups.get(key) || []
      list.push(item)
      groups.set(key, list)
    }
    return Array.from(groups.entries())
      .sort((a, b) => (typeMeta(a[0]).order - typeMeta(b[0]).order) || a[0].localeCompare(b[0]))
      .map(([type, items]) => ({
        type,
        items: [...items].sort(
          (a, b) => Number(isAttention(b)) - Number(isAttention(a)) || a.name.localeCompare(b.name),
        ),
      }))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filteredIntegrations, t])

  const selectedConnector = selectedConnectorId
    ? integrations.find((item) => item.id === selectedConnectorId) || null
    : null

  const visibleOperations = showAllOperations ? operations : operations.slice(0, MAX_COMPACT_OPERATIONS)
  const visibleProbeChecks = showAllProbeChecks ? healthChecks : healthChecks.slice(0, MAX_COMPACT_PROBES)

  const masterDataTone = masterDataStatus?.status === 'SYNCED'
    ? 'success'
    : masterDataStatus?.status === 'NOT_SYNCED'
      ? 'default'
      : 'warning'

  const probeButtonLabel = liveProbeable > 0
    ? t('integration.runtimeProbeLiveCount', {
        count: liveProbeable,
        defaultValue: 'Probe {{count}} live connectors',
      })
    : t('integration.probeAll', { defaultValue: 'Probe All Live Connectors' })

  return (
    <div className="space-y-4">
      <section
        aria-labelledby="runtime-summary-title"
        className="rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div className="flex flex-col gap-4 lg:flex-row lg:items-start lg:justify-between">
          <div className="min-w-0">
            <p id="runtime-summary-title" className="text-xs font-medium uppercase tracking-wider text-surface-muted">
              {t('integration.runtimeSummaryTitle', { defaultValue: 'Runtime health summary' })}
            </p>
            <p className="mt-1.5 text-base font-semibold text-surface-ink sm:text-lg">{summaryHeadline}</p>
            <p className="mt-1 text-xs leading-relaxed text-surface-secondary">{summaryCounts}</p>
            {attentionChips.length > 0 && (
              <div className="mt-2.5 flex flex-wrap gap-1.5">
                {attentionChips.map((chip) => (
                  <button
                    key={chip.key}
                    type="button"
                    onClick={() => focusConnectors(chip.filter)}
                    className="rounded border border-status-warning-border bg-status-warning-bg px-2.5 py-1 text-xs font-medium text-status-warning transition-colors hover:bg-status-warning-bg/80 focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                  >
                    {chip.label}
                  </button>
                ))}
              </div>
            )}
            {!isGroup && !canRunProbe && (
              <p className="mt-2 text-xs text-surface-muted">
                {!probeEnabled
                  ? t('integration.probeDisabled', { defaultValue: 'Live health probe disabled by feature flag' })
                  : t('integration.probePermissionRequired', {
                      defaultValue: 'Your role does not have ic:adapter:probe permission.',
                    })}
              </p>
            )}
            {!isGroup && canRunProbe && liveProbeable === 0 && (
              <p className="mt-2 text-xs text-surface-muted">
                {t('integration.runtimeNoLiveProbeable', {
                  defaultValue: 'All connectors are simulated; live probes will be skipped.',
                })}
              </p>
            )}
          </div>
          <div className="flex shrink-0 flex-col items-start gap-3 sm:flex-row sm:flex-wrap sm:items-center lg:flex-col lg:items-end">
            {!isGroup && canRunProbe && onProbeAll && (
              <Button
                type="button"
                size="md"
                variant="primary"
                loading={probingKey === '__all__'}
                disabled={probingKey !== null && probingKey !== '__all__'}
                onClick={onProbeAll}
              >
                {probingKey !== '__all__' && <Radar className="h-4 w-4" aria-hidden="true" />}
                {probeButtonLabel}
              </Button>
            )}
            <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
              <SummaryLink onClick={() => onOpenTab('oms')}>
                <Server className="h-3.5 w-3.5" aria-hidden="true" />
                {t('integration.runtimeOpenOms', { defaultValue: 'Open OMS & Availability' })}
              </SummaryLink>
              <SummaryLink onClick={() => onOpenTab('adapters')}>
                <Settings className="h-3.5 w-3.5" aria-hidden="true" />
                {t('integration.runtimeOpenAdapters', { defaultValue: 'Open Adapters' })}
              </SummaryLink>
            </div>
          </div>
        </div>
      </section>

      <section
        id="runtime-connector-health"
        aria-labelledby="runtime-snapshot-title"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex flex-wrap items-center gap-2">
            <Activity className="h-4 w-4 text-status-info" aria-hidden="true" />
            <h2 id="runtime-snapshot-title" className="text-base font-semibold text-surface-ink">
              {t('integration.runtimeConnectorHealth', { defaultValue: 'Connector health' })}
            </h2>
            <span className="text-xs tabular-nums text-surface-muted">
              {filteredIntegrations.length}/{total}
            </span>
          </div>
          {filterOptions.length > 1 && (
            <div
              role="group"
              aria-label={t('integration.runtimeFilterLabel', { defaultValue: 'Filter connector health' })}
              className="flex flex-wrap gap-1.5"
            >
              {filterOptions.map((option) => {
                const active = connectorFilter === option.value
                return (
                  <button
                    key={option.value}
                    type="button"
                    aria-pressed={active}
                    onClick={() => setConnectorFilter(option.value)}
                    className={`rounded border px-2.5 py-1 text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
                      active
                        ? 'border-primary-700 bg-surface-subtle text-surface-ink'
                        : 'border-surface-border bg-surface-card text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
                    }`}
                  >
                    {option.label}
                  </button>
                )
              })}
            </div>
          )}
        </div>
        {integrations.length === 0 ? (
          <p
            role="status"
            className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-3 text-xs text-surface-muted"
          >
            {t('integration.noIntegrations')}
          </p>
        ) : filteredIntegrations.length === 0 ? (
          <p
            role="status"
            className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-3 text-xs text-surface-muted"
          >
            {t('integration.noMatchingConnectors', { defaultValue: 'No matching connectors' })}
          </p>
        ) : (
          <div className="space-y-4">
            {groupedConnectors.map((group) => {
              const groupMeta = typeMeta(group.type)
              const GroupIcon = groupMeta.icon
              const groupLabel = t(`integration.types.${group.type}`, {
                defaultValue: (group.type || 'unknown').toUpperCase(),
              })
              return (
                <section key={group.type} aria-labelledby={`runtime-type-${group.type}`} className="space-y-2">
                  <div className="flex items-center gap-2 border-b border-surface-border/60 pb-1.5">
                    <GroupIcon className="h-4 w-4 text-status-info" aria-hidden="true" />
                    <h3 id={`runtime-type-${group.type}`} className="text-sm font-semibold text-surface-ink">
                      {groupLabel}
                    </h3>
                    <span className="text-xs tabular-nums text-surface-muted">{group.items.length}</span>
                  </div>
                  <div className="space-y-2">
                    {group.items.map((item) => {
                      const health = deriveHealth(item, t)
                      const showProbe = canRunProbe && onProbe && item.simulated !== true && !isDisabled(item)
                      const itemMeta = typeMeta(item.type)
                      const TypeIcon = itemMeta.icon
                      const typeLabel = t(`integration.types.${item.type}`, {
                        defaultValue: (item.type || 'unknown').toUpperCase(),
                      })
                      const lastProbeText = item.simulated === true
                        ? t('integration.runtimeProbeNotApplicable', { defaultValue: 'Not applicable (simulated)' })
                        : item.lastCheckedAt
                          ? formatDateTime(item.lastCheckedAt)
                          : t('integration.neverProbed', { defaultValue: 'Never probed' })
                      return (
                        <article
                          key={item.id}
                          className="flex flex-col gap-2 rounded-md border border-surface-border bg-surface-page px-3 py-2.5 sm:flex-row sm:items-center sm:gap-3"
                        >
                          <div className="flex min-w-0 flex-1 items-center gap-2">
                            <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-card text-status-info">
                              <TypeIcon className="h-4 w-4" aria-hidden="true" />
                            </div>
                            <div className="min-w-0">
                              <h4 className="truncate text-sm font-medium text-surface-ink" title={item.name}>
                                {item.name}
                              </h4>
                              <p className="truncate font-mono text-xs text-surface-muted" title={item.id}>
                                {item.id}
                              </p>
                            </div>
                          </div>
                          <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />
                          <div className="flex min-w-0 flex-1 flex-wrap items-center gap-1.5 text-xs">
                            <Badge tone="default" size="sm">{typeLabel}</Badge>
                            <span className="min-w-0 truncate text-surface-muted">
                              {sourceLabel(item, t)}
                              {item.environment ? ` · ${item.environment}` : ''}
                            </span>
                          </div>
                          <div className="text-xs tabular-nums text-surface-muted sm:w-36 sm:text-right">{lastProbeText}</div>
                          <div className="flex shrink-0 flex-wrap items-center gap-1.5">
                            {showProbe && (
                              <Button
                                type="button"
                                size="sm"
                                variant="secondary"
                                loading={probingKey === item.id}
                                disabled={probingKey !== null && probingKey !== item.id}
                                onClick={() => onProbe?.(item)}
                              >
                                {probingKey !== item.id && <Radar className="h-3.5 w-3.5" aria-hidden="true" />}
                                {t('integration.probeNow', { defaultValue: 'Probe Health' })}
                              </Button>
                            )}
                            <Button type="button" size="sm" variant="ghost" onClick={() => setSelectedConnectorId(item.id)}>
                              {t('integration.viewDetails', { defaultValue: 'View Details' })}
                            </Button>
                          </div>
                        </article>
                      )
                    })}
                  </div>
                </section>
              )
            })}
          </div>
        )}
      </section>

      <section
        aria-labelledby="runtime-spoke-readiness-title"
        className="rounded-md border border-surface-border bg-surface-card text-surface-ink"
      >
        <button
          type="button"
          id="runtime-spoke-readiness-title"
          aria-expanded={showSpokeReadiness}
          aria-controls="runtime-spoke-readiness-panel"
          onClick={() => setShowSpokeReadiness((value) => !value)}
          className="flex w-full flex-wrap items-center justify-between gap-2 rounded-md px-4 py-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 sm:px-5"
        >
          <span className="flex min-w-0 flex-wrap items-center gap-2">
            <Network className="h-4 w-4 text-status-info" aria-hidden="true" />
            <span className="text-base font-semibold text-surface-ink">
              {t('integration.spokeReadinessTitle', { defaultValue: 'Spoke readiness' })}
            </span>
            {!spokeQuery.isLoading && !spokeError && failClosedCount > 0 && (
              <Badge tone="danger" size="sm">
                <AlertTriangle className="h-3 w-3" aria-hidden="true" />
                {t('integration.spokeFailClosedCount', {
                  count: failClosedCount,
                  defaultValue: 'Fail-closed {{count}}',
                })}
              </Badge>
            )}
            {spokeError && (
              <Badge tone="danger" size="sm">
                {t('common.failed')}
              </Badge>
            )}
          </span>
          <span className="inline-flex items-center gap-1 text-xs text-surface-muted">
            {showSpokeReadiness
              ? t('common.collapse', { defaultValue: 'Collapse' })
              : t('common.expand', { defaultValue: 'Expand' })}
            {showSpokeReadiness ? (
              <ChevronUp className="h-3.5 w-3.5" aria-hidden="true" />
            ) : (
              <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />
            )}
          </span>
        </button>
        {showSpokeReadiness && (
          <div id="runtime-spoke-readiness-panel" className="space-y-4 border-t border-surface-border px-4 py-4 sm:px-5">
            <p className="text-xs leading-relaxed text-surface-muted">
              {t('integration.spokeReadinessHint', {
                defaultValue:
                  'Modes and configuration readiness reported by Integration Service for each external spoke. Nothing is inferred or synthesized.',
              })}
            </p>
            {spokeError ? (
              <div
                role="alert"
                className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
              >
                <span>{spokeError}</span>
                <Button type="button" size="sm" variant="secondary" onClick={() => void spokeQuery.refetch()}>
                  <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                  {t('common.retry')}
                </Button>
              </div>
            ) : spokeQuery.isLoading ? (
              <div className="space-y-2" role="status" aria-busy="true" aria-live="polite">
                {[0, 1, 2].map((i) => (
                  <div key={i} className="h-10 animate-pulse rounded-md bg-surface-subtle" />
                ))}
                <span className="sr-only">{t('common.loading')}</span>
              </div>
            ) : spokes.length === 0 ? (
              <p
                role="status"
                className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-3 text-xs text-surface-muted"
              >
                {t('integration.spokeReadinessEmpty', { defaultValue: 'No spoke readiness reported by Integration Service' })}
              </p>
            ) : (
              <div className="overflow-x-auto">
                <table className="w-full min-w-[720px] text-left text-sm">
                  <caption className="sr-only">
                    {t('integration.spokeReadinessTitle', { defaultValue: 'Spoke readiness' })}
                  </caption>
                  <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
                    <tr>
                      <th scope="col" className="border-b border-surface-border px-3 py-2.5 text-left font-semibold">
                        {t('integration.spokeKey', { defaultValue: 'Spoke' })}
                      </th>
                      <th scope="col" className="border-b border-surface-border px-3 py-2.5 text-left font-semibold">
                        {t('integration.spokeEnabled', { defaultValue: 'Enabled' })}
                      </th>
                      <th scope="col" className="border-b border-surface-border px-3 py-2.5 text-left font-semibold">
                        {t('integration.spokeMode', { defaultValue: 'Mode' })}
                      </th>
                      <th scope="col" className="border-b border-surface-border px-3 py-2.5 text-left font-semibold">
                        {t('integration.spokeEndpoint', { defaultValue: 'Endpoint' })}
                      </th>
                      <th scope="col" className="border-b border-surface-border px-3 py-2.5 text-left font-semibold">
                        {t('integration.spokeCredential', { defaultValue: 'Credential' })}
                      </th>
                      <th scope="col" className="border-b border-surface-border px-3 py-2.5 text-left font-semibold">
                        {t('integration.spokeFailClosedLabel', { defaultValue: 'Fail-closed' })}
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {spokes.map((spoke) => (
                      <tr
                        key={spoke.key}
                        data-testid={`spoke-row-${spoke.key}`}
                        className="border-b border-surface-border/60 last:border-b-0 hover:bg-surface-subtle/40"
                      >
                        <th scope="row" className="break-all px-3 py-2.5 text-left font-mono text-[13px] font-medium text-surface-ink">
                          {spoke.key}
                        </th>
                        <td className="px-3 py-2.5">
                          <StatusInline
                            tone={spoke.enabled ? 'success' : 'default'}
                            label={spoke.enabled ? t('common.yes') : t('common.no')}
                          />
                        </td>
                        <td className="px-3 py-2.5">
                          <Badge tone={SPOKE_MODE_TONE[spoke.mode] || 'default'} size="sm">
                            {spoke.mode === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
                            {t(`integration.spokeModes.${spoke.mode}`, { defaultValue: spoke.mode })}
                          </Badge>
                        </td>
                        <td className="px-3 py-2.5">
                          <StatusInline
                            tone={spoke.endpointConfigured ? 'success' : 'default'}
                            label={spoke.endpointConfigured
                              ? t('integration.spokeConfigured', { defaultValue: 'Configured' })
                              : t('integration.spokeNotConfigured', { defaultValue: 'Not configured' })}
                          />
                        </td>
                        <td className="px-3 py-2.5">
                          <StatusInline
                            tone={spoke.credentialConfigured ? 'success' : 'default'}
                            label={spoke.credentialConfigured
                              ? t('integration.spokeConfigured', { defaultValue: 'Configured' })
                              : t('integration.spokeNotConfigured', { defaultValue: 'Not configured' })}
                          />
                        </td>
                        <td className="px-3 py-2.5">
                          {spoke.failClosed ? (
                            <span className="inline-flex items-start gap-1.5 text-[13px] font-medium text-status-error">
                              <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                              {t('integration.spokeFailClosed', { defaultValue: 'Live not configured — fail-closed' })}
                            </span>
                          ) : (
                            <span className="text-xs text-surface-muted">{t('common.no')}</span>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}

            <section aria-labelledby="runtime-module-flags-title" className="space-y-2">
              <h3 id="runtime-module-flags-title" className="text-xs font-semibold uppercase tracking-wide text-surface-muted">
                {t('integration.moduleFlagsTitle', { defaultValue: 'Module flags' })}
              </h3>
              {moduleAvailability ? (
                <ul className="flex flex-wrap gap-1.5">
                  {MODULE_FLAG_KEYS.map((key) => {
                    const on = moduleAvailability[key] === true
                    return (
                      <li key={key}>
                        <Badge tone={on ? 'success' : 'default'} size="sm">
                          {t(`integration.moduleFlags.${key}`, { defaultValue: key })}
                          {' · '}
                          {on
                            ? t('integration.moduleOn', { defaultValue: 'On' })
                            : t('integration.moduleOff', { defaultValue: 'Off' })}
                        </Badge>
                      </li>
                    )
                  })}
                </ul>
              ) : (
                <p className="text-xs text-surface-muted">
                  {t('integration.moduleFlagsUnavailable', {
                    defaultValue: 'Module availability not loaded; flag states are not inferred.',
                  })}
                </p>
              )}
            </section>
          </div>
        )}
      </section>

      {!isGroup && (
        <section
          aria-labelledby="runtime-activity-title"
          className="rounded-md border border-surface-border bg-surface-card text-surface-ink"
        >
          <button
            type="button"
            id="runtime-activity-title"
            aria-expanded={showActivity}
            aria-controls="runtime-activity-panel"
            onClick={() => setShowActivity((value) => !value)}
            className="flex w-full flex-wrap items-center justify-between gap-2 rounded-md px-4 py-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 sm:px-5"
          >
            <span className="flex min-w-0 flex-wrap items-center gap-2">
              <Activity className="h-4 w-4 text-status-info" aria-hidden="true" />
              <span className="text-base font-semibold text-surface-ink">
                {t('integration.runtimeRecentActivity', { defaultValue: 'Recent activity' })}
              </span>
              <Badge tone="default" size="sm">
                {t('integration.runtimeActivityOperations', {
                  count: operations.length,
                  defaultValue: 'Operations {{count}}',
                })}
              </Badge>
              <Badge tone="default" size="sm">
                {t('integration.runtimeActivityProbes', {
                  count: healthChecks.length,
                  defaultValue: 'Probes {{count}}',
                })}
              </Badge>
            </span>
            <span className="inline-flex items-center gap-1 text-xs text-surface-muted">
              {showActivity
                ? t('common.collapse', { defaultValue: 'Collapse' })
                : t('common.expand', { defaultValue: 'Expand' })}
              {showActivity ? (
                <ChevronUp className="h-3.5 w-3.5" aria-hidden="true" />
              ) : (
                <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />
              )}
            </span>
          </button>
          {showActivity && (
            <div id="runtime-activity-panel" className="border-t border-surface-border px-4 py-4 sm:px-5">
              <div className="grid grid-cols-1 items-start gap-4 xl:grid-cols-2">
                <section aria-labelledby="runtime-ops-title" className="min-w-0 space-y-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <h2 id="runtime-ops-title" className="text-sm font-semibold text-surface-ink">
                      {t('integration.runtimeOperationTimeline', { defaultValue: 'Scoped Operation Timeline' })}
                    </h2>
                    {operationsError && onRetryOperations && (
                      <Button type="button" size="sm" variant="ghost" onClick={onRetryOperations}>
                        <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                        {t('common.retry')}
                      </Button>
                    )}
                  </div>
                  {operationsError ? (
                    <div
                      role="alert"
                      className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
                    >
                      <span>{operationsError}</span>
                      {onRetryOperations && (
                        <Button type="button" size="sm" variant="secondary" onClick={onRetryOperations}>
                          {t('common.retry')}
                        </Button>
                      )}
                    </div>
                  ) : operationsLoading ? (
                    <div className="space-y-2" role="status" aria-busy="true" aria-live="polite">
                      {[0, 1, 2].map((i) => (
                        <div key={i} className="h-12 animate-pulse rounded-md bg-surface-subtle" />
                      ))}
                      <span className="sr-only">{t('common.loading')}</span>
                    </div>
                  ) : operations.length === 0 ? (
                    <p
                      role="status"
                      className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-3 text-xs text-surface-muted"
                    >
                      {t('integration.runtimeNoOperations', { defaultValue: 'No connector operations recorded yet' })}
                    </p>
                  ) : (
                    <>
                      <ul className="space-y-2">
                        {visibleOperations.map((op, index) => {
                          const opStatus = String(op.operationStatus || op.status || '').toUpperCase()
                          const skipped = opStatus === 'SKIPPED'
                          const failed = opStatus === 'FAILED' || (!skipped && op.success !== true)
                          const outcomeTone = skipped ? 'default' : failed ? 'danger' : 'success'
                          const outcomeLabel = skipped
                            ? t('integration.operationSkipped', { defaultValue: 'Skipped' })
                            : failed
                              ? t('integration.operationFailed')
                              : t('integration.operationCompleted', { defaultValue: 'Completed' })
                          const rawMessage = String(op.message || '')
                          const message = skipped && /simulated|not been verified/i.test(rawMessage)
                            ? t('integration.healthDetailSample', {
                                defaultValue: 'Simulated connector status has not been verified by a live health probe.',
                              })
                            : rawMessage
                          return (
                            <li
                              key={op.id ?? `${op.connectorId}-${op.action}-${index}`}
                              className="rounded-md border border-surface-border bg-surface-page px-3 py-2.5"
                            >
                              <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
                                <span className="text-sm font-medium text-surface-ink">
                                  {connectorNameById.get(String(op.connectorId)) || op.connectorId}
                                </span>
                                <Badge tone="default" size="sm">
                                  {operationActionLabel(String(op.action || '-'), t)}
                                </Badge>
                                <Badge tone={outcomeTone} size="sm">
                                  {!skipped && !failed && <CheckCircle2 className="h-3 w-3" aria-hidden="true" />}
                                  {failed && <XCircle className="h-3 w-3" aria-hidden="true" />}
                                  {outcomeLabel}
                                </Badge>
                                {op.availabilityStatus && (
                                  <Badge
                                    tone={
                                      op.availabilityStatus === 'AVAILABLE'
                                        ? 'success'
                                        : op.availabilityStatus === 'OUT_OF_STOCK'
                                          ? 'default'
                                          : 'warning'
                                    }
                                    size="sm"
                                  >
                                    {t(`integration.availabilityStatus.${op.availabilityStatus}`, {
                                      defaultValue: op.availabilityStatus,
                                    })}
                                  </Badge>
                                )}
                                <span className="ml-auto text-xs tabular-nums text-surface-muted">
                                  {op.operatedAt ? formatDateTime(op.operatedAt) : '-'}
                                </span>
                              </div>
                              {(op.actor || message) && (
                                <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-surface-secondary">
                                  {op.actor && (
                                    <span>
                                      {t('integration.historyOperator', { defaultValue: 'Operated By' })}: {op.actor}
                                    </span>
                                  )}
                                  {message && <span className="break-words">{message}</span>}
                                </div>
                              )}
                            </li>
                          )
                        })}
                      </ul>
                      {operations.length > MAX_COMPACT_OPERATIONS && (
                        <button
                          type="button"
                          onClick={() => setShowAllOperations((value) => !value)}
                          className="inline-flex items-center gap-1 self-start rounded text-xs font-medium text-status-info hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                        >
                          {showAllOperations
                            ? t('integration.runtimeShowLess', { defaultValue: 'Show less' })
                            : t('integration.runtimeShowAll', {
                                count: operations.length,
                                defaultValue: 'Show all ({{count}})',
                              })}
                        </button>
                      )}
                    </>
                  )}
                </section>

                <section aria-labelledby="runtime-health-checks-title" className="min-w-0 space-y-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <h2 id="runtime-health-checks-title" className="text-sm font-semibold text-surface-ink">
                      {t('integration.runtimeProbeHistory', { defaultValue: 'Recent Live Probe Results' })}
                    </h2>
                    {healthChecksError && onRetryHealthChecks && (
                      <Button type="button" size="sm" variant="ghost" onClick={onRetryHealthChecks}>
                        <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                        {t('common.retry')}
                      </Button>
                    )}
                  </div>
                  {healthChecksError ? (
                    <div
                      role="alert"
                      className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
                    >
                      <span>{healthChecksError}</span>
                      {onRetryHealthChecks && (
                        <Button type="button" size="sm" variant="secondary" onClick={onRetryHealthChecks}>
                          {t('common.retry')}
                        </Button>
                      )}
                    </div>
                  ) : healthChecksLoading ? (
                    <div className="space-y-2" role="status" aria-busy="true" aria-live="polite">
                      {[0, 1].map((i) => (
                        <div key={i} className="h-12 animate-pulse rounded-md bg-surface-subtle" />
                      ))}
                      <span className="sr-only">{t('common.loading')}</span>
                    </div>
                  ) : healthChecks.length === 0 ? (
                    <div
                      role="status"
                      className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-3 text-xs leading-relaxed text-surface-muted"
                    >
                      <p className="font-medium text-surface-secondary">
                        {t('integration.runtimeNoProbes', { defaultValue: 'No live probe results recorded yet' })}
                      </p>
                      <p className="mt-0.5">
                        {t('integration.runtimeNoProbesDesc', {
                          defaultValue:
                            'Simulated connectors are never persisted as live health results; run an explicit probe for HTTP(s) connectors when enabled.',
                        })}
                      </p>
                    </div>
                  ) : (
                    <>
                      <ul className="space-y-2">
                        {visibleProbeChecks.map((check) => (
                          <li
                            key={check.id}
                            className="rounded-md border border-surface-border bg-surface-page px-3 py-2.5 text-xs"
                          >
                            <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
                              <span className="text-sm font-medium text-surface-ink">
                                {connectorNameById.get(String(check.connectorId)) || check.connectorId}
                              </span>
                              <Badge tone={check.status === 'healthy' ? 'success' : 'danger'} size="sm">
                                {check.status || 'unknown'}
                              </Badge>
                              <span className="tabular-nums text-surface-secondary">
                                {typeof check.latencyMs === 'number' ? `${check.latencyMs} ms` : '-'}
                              </span>
                              <span className="ml-auto tabular-nums text-surface-muted">
                                {check.checkedAt ? formatDateTime(check.checkedAt) : '-'}
                              </span>
                            </div>
                            <div className="mt-1 break-words text-surface-secondary">
                              {[check.reason, check.detail].filter(Boolean).join(' · ') || '-'}
                            </div>
                          </li>
                        ))}
                      </ul>
                      {healthChecks.length > MAX_COMPACT_PROBES && (
                        <button
                          type="button"
                          onClick={() => setShowAllProbeChecks((value) => !value)}
                          className="inline-flex items-center gap-1 self-start rounded text-xs font-medium text-status-info hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                        >
                          {showAllProbeChecks
                            ? t('integration.runtimeShowLess', { defaultValue: 'Show less' })
                            : t('integration.runtimeShowAll', {
                                count: healthChecks.length,
                                defaultValue: 'Show all ({{count}})',
                              })}
                        </button>
                      )}
                    </>
                  )}
                </section>
              </div>
            </div>
          )}
        </section>
      )}

      {!isGroup && (
        <section
          aria-labelledby="runtime-master-data-title"
          className="rounded-md border border-surface-border bg-surface-card text-surface-ink"
        >
          <button
            type="button"
            id="runtime-master-data-title"
            aria-expanded={showMasterData}
            aria-controls="runtime-master-data-panel"
            onClick={() => setShowMasterData((value) => !value)}
            className="flex w-full flex-wrap items-center justify-between gap-2 rounded-md px-4 py-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 sm:px-5"
          >
            <span className="flex min-w-0 flex-wrap items-center gap-2">
              <Database className="h-4 w-4 text-status-info" aria-hidden="true" />
              <span className="text-base font-semibold text-surface-ink">
                {t('integration.masterDataProjectionTitle', { defaultValue: 'External Master Data Projections' })}
              </span>
              {!masterDataLoading && !masterDataError && masterDataStatus?.status && (
                <Badge tone={masterDataTone} size="sm">
                  {masterDataStatus.status}
                </Badge>
              )}
            </span>
            <span className="inline-flex items-center gap-1 text-xs text-surface-muted">
              {showMasterData
                ? t('common.collapse', { defaultValue: 'Collapse' })
                : t('common.expand', { defaultValue: 'Expand' })}
              {showMasterData ? (
                <ChevronUp className="h-3.5 w-3.5" aria-hidden="true" />
              ) : (
                <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />
              )}
            </span>
          </button>
          {showMasterData && (
            <div id="runtime-master-data-panel" className="space-y-3 border-t border-surface-border px-4 py-4 sm:px-5">
              {masterDataLoading ? (
                <div className="h-14 animate-pulse rounded-md bg-surface-subtle" role="status" aria-busy="true">
                  <span className="sr-only">{t('common.loading')}</span>
                </div>
              ) : masterDataError ? (
                <div
                  role="alert"
                  className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
                >
                  <span>{masterDataError}</span>
                  {onRetryMasterData && (
                    <Button type="button" size="sm" variant="secondary" onClick={onRetryMasterData}>
                      {t('common.retry')}
                    </Button>
                  )}
                </div>
              ) : !masterDataStatus ? (
                <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-3 text-xs text-surface-muted">
                  {t('integration.masterDataProjectionEmpty', { defaultValue: 'No projection status available' })}
                </p>
              ) : (
                <>
                  <div className="flex flex-wrap items-center gap-2 text-xs text-surface-secondary">
                    <Badge tone={masterDataTone} size="sm">
                      {masterDataStatus.status || 'UNKNOWN'}
                    </Badge>
                    <span>
                      {t('integration.masterDataTotal', { defaultValue: 'Records' })}: {masterDataStatus.totalRecords ?? 0}
                    </span>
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
                    <ul className="divide-y divide-surface-border/60 rounded-md border border-surface-border bg-surface-page">
                      {masterDataStatus.domains.map((domain: any) => (
                        <li key={domain.domain} className="flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2 text-xs">
                          <span className="w-28 shrink-0 font-medium text-surface-ink">{domain.domain}</span>
                          <Badge tone={domain.status === 'SYNCED' ? 'success' : 'warning'} size="sm">
                            {domain.status || 'UNKNOWN'}
                          </Badge>
                          {domain.synthetic && (
                            <Badge tone="warning" size="sm">
                              <FlaskConical className="h-3 w-3" aria-hidden="true" />
                              {t('integration.simulated')}
                            </Badge>
                          )}
                          <span className="text-surface-secondary">
                            {t('integration.masterDataRecords', { defaultValue: 'Records' })}: {domain.itemCount ?? 0}
                          </span>
                          <span className="min-w-0 truncate text-surface-muted">
                            {(domain.sources || []).join(', ') || '-'}
                          </span>
                          <span className="ml-auto tabular-nums text-surface-muted">
                            {domain.lastSyncedAt
                              ? formatDateTime(domain.lastSyncedAt)
                              : t('integration.neverProbed', { defaultValue: 'Never probed' })}
                          </span>
                        </li>
                      ))}
                    </ul>
                  ) : (
                    <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-3 text-xs text-surface-muted">
                      {t('integration.masterDataNotSynced', {
                        defaultValue:
                          'No external master-data projection has been synced for this Maison yet; no synthetic success is shown.',
                      })}
                    </p>
                  )}
                </>
              )}
            </div>
          )}
        </section>
      )}

      <IntegrationDetailDrawer
        integration={selectedConnector}
        open={Boolean(selectedConnector)}
        onClose={() => setSelectedConnectorId(null)}
        isGroup={isGroup}
        canProbe={canProbe}
        probeEnabled={probeEnabled}
        probing={Boolean(selectedConnector && probingKey === selectedConnector.id)}
        onProbe={selectedConnector && onProbe ? () => onProbe(selectedConnector) : undefined}
        onOpenAdapters={() => onOpenTab('adapters')}
      />
    </div>
  )
}
