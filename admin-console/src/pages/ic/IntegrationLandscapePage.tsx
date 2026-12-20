import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useSearchParams } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Activity,
  AlertTriangle,
  ArrowRightLeft,
  CheckCircle2,
  FlaskConical,
  Lock,
  Plug,
  RefreshCw,
  Settings,
  ShieldAlert,
  X,
} from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import Dialog from '@/components/ui/Dialog'
import StatusBadge from '@/components/ui/StatusBadge'
import TextArea from '@/components/ui/TextArea'
import IntegrationLandscape from '@/components/business/integration/IntegrationLandscape'
import IntegrationDetailDrawer from '@/components/business/integration/IntegrationDetailDrawer'
import OmsBindingPanel, {
  type OmsHistoryRow,
} from '@/components/business/integration/OmsBindingPanel'
import AvailabilityPanel from '@/components/business/integration/AvailabilityPanel'
import RuntimePanel from '@/components/business/integration/RuntimePanel'
import {
  deriveHealth,
  isSwitchEligible,
  parseIntegration,
  sourceBadgeTone,
  sourceKind,
  sourceLabel,
  type IntegrationConnector,
} from '@/components/business/integration/integrationUtils'
import { useConsole } from '@/contexts/ConsoleContext'
import { usePermission } from '@/hooks/usePermission'
import api, { integrationApi, isStaleError } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

type IntegrationTab = 'overview' | 'oms' | 'adapters' | 'runtime'

const TAB_KEYS: IntegrationTab[] = ['overview', 'oms', 'adapters', 'runtime']

const TABS: {
  key: IntegrationTab
  labelKey: string
  defaultLabel: string
  icon: React.ElementType
}[] = [
  { key: 'overview', labelKey: 'integration.tabs.overview', defaultLabel: 'Overview', icon: Plug },
  { key: 'oms', labelKey: 'integration.tabs.oms', defaultLabel: 'OMS & Availability', icon: ArrowRightLeft },
  { key: 'adapters', labelKey: 'integration.tabs.adapters', defaultLabel: 'Adapters', icon: Settings },
  { key: 'runtime', labelKey: 'integration.tabs.runtime', defaultLabel: 'Runtime & Governance', icon: Activity },
]

function resolveTab(value: string | null): IntegrationTab {
  return value && (TAB_KEYS as string[]).includes(value) ? (value as IntegrationTab) : 'overview'
}

export default function IntegrationLandscapePage() {
  const { t } = useTranslation()
  const { state } = useConsole()
  const workspace = state.currentWorkspace
  const workspaceId = state.workspaceId
  const generation = state.generation
  const isGroup = workspace?.type === 'group'
  const queryClient = useQueryClient()
  const canSwitchPermission = usePermission('ic:adapter:switch')
  const canQueryPermission = usePermission('ic:adapter:config')

  const [searchParams, setSearchParams] = useSearchParams()
  const activeTab = resolveTab(searchParams.get('tab'))
  const detailId = searchParams.get('detail')
  const typeParam = searchParams.get('type') || undefined

  const [integrations, setIntegrations] = useState<IntegrationConnector[]>([])
  const [loading, setLoading] = useState(false)
  const [hasLoaded, setHasLoaded] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [lastUpdated, setLastUpdated] = useState<string | null>(null)
  const [refreshEpoch, setRefreshEpoch] = useState(0)

  const [pendingSwitch, setPendingSwitch] = useState<IntegrationConnector | null>(null)
  const [switchReason, setSwitchReason] = useState('')
  const [switchError, setSwitchError] = useState<string | null>(null)
  const [switchingId, setSwitchingId] = useState<string | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)
  const [actionMessage, setActionMessage] = useState<string | null>(null)
  const [lastSwitchResult, setLastSwitchResult] = useState<any | null>(null)
  const reasonRef = useRef<HTMLTextAreaElement>(null)
  const landscapeSeqRef = useRef(0)

  const loadLandscape = useCallback(async () => {
    if (!workspaceId) return
    const seq = ++landscapeSeqRef.current
    setLoading(true)
    setError(null)
    try {
      const rows = await integrationApi.landscape()
      if (seq !== landscapeSeqRef.current) return
      const parsed = Array.isArray(rows) ? rows.map(parseIntegration) : []
      setIntegrations(parsed)
      setLastUpdated(new Date().toISOString())
    } catch (err: any) {
      if (seq !== landscapeSeqRef.current) return
      if (!isStaleError(err)) {
        setError(apiErrorMessage(err, t, 'integration.loadFailed'))
      }
    } finally {
      if (seq === landscapeSeqRef.current) {
        setLoading(false)
        setHasLoaded(true)
      }
    }
  }, [workspaceId, generation, t])

  useEffect(() => {
    landscapeSeqRef.current += 1
    setIntegrations([])
    setError(null)
    setLastUpdated(null)
    setHasLoaded(false)
    setActionError(null)
    setActionMessage(null)
    setLastSwitchResult(null)
    setPendingSwitch(null)
    setSwitchReason('')
    setSwitchError(null)
    setSwitchingId(null)
  }, [workspaceId, generation])

  useEffect(() => {
    if (!workspaceId) return
    void loadLandscape()
  }, [loadLandscape, workspaceId])

  const boundOms = useMemo(
    () => integrations.find((item) => item.type === 'oms' && item.bound === true) || null,
    [integrations],
  )

  const workspaceTypeLabel =
    workspace?.type === 'group'
      ? t('workspace.group')
      : workspace?.type === 'maison'
        ? t('workspace.maison')
        : ''

  const scopeId = workspace?.maisonId || workspace?.tenantId || ''
  const scopeLabel = workspace
    ? `${workspace.name}${scopeId ? ` · ${scopeId}` : ''}`
    : '-'

  const selectedConnector = detailId ? integrations.find((item) => item.id === detailId) || null : null
  const detailNotFound = Boolean(detailId && hasLoaded && !error && !selectedConnector)

  const historyEnabled = activeTab === 'oms' && !isGroup && Boolean(workspaceId)
  const historyQuery = useQuery({
    queryKey: ['ic-oms-history', workspaceId, generation],
    queryFn: async () => {
      const rows: any = await api.get('/api/v1/integrations/oms/history')
      return Array.isArray(rows) ? (rows as OmsHistoryRow[]) : []
    },
    enabled: historyEnabled,
    retry: false,
  })

  const historyError = historyQuery.isError
    ? (() => {
        const mapped = apiErrorMessage(historyQuery.error, t, 'integration.historyLoadFailed')
        return mapped === 'integration.historyLoadFailed'
          ? t('integration.historyLoadFailed', { defaultValue: 'Failed to load OMS switch history' })
          : mapped
      })()
    : null

  const setTab = (nextTab: IntegrationTab) => {
    const next = new URLSearchParams(searchParams)
    next.set('tab', nextTab)
    next.delete('detail')
    setSearchParams(next)
    setActionError(null)
    setActionMessage(null)
    setLastSwitchResult(null)
  }

  const openDetail = (connectorId: string) => {
    const next = new URLSearchParams(searchParams)
    next.set('detail', connectorId)
    setSearchParams(next, { replace: true })
  }

  const closeDetail = () => {
    const next = new URLSearchParams(searchParams)
    next.delete('detail')
    setSearchParams(next, { replace: true })
  }

  const handleRefresh = () => {
    setRefreshEpoch((value) => value + 1)
    setActionError(null)
    setActionMessage(null)
    setLastSwitchResult(null)
    void loadLandscape()
  }

  const openSwitch = (connector: IntegrationConnector) => {
    if (!isSwitchEligible(connector, { isGroup, canSwitchPermission })) return
    setPendingSwitch(connector)
    setSwitchReason('')
    setSwitchError(null)
    setActionError(null)
    setActionMessage(null)
    setLastSwitchResult(null)
  }

  const closeSwitchDialog = () => {
    if (switchingId) return
    setPendingSwitch(null)
    setSwitchReason('')
    setSwitchError(null)
  }

  const executeSwitch = async () => {
    const target = pendingSwitch
    if (!target || switchingId) return
    const trimmedReason = switchReason.trim()
    if (!trimmedReason) {
      setSwitchError(t('integration.reasonRequired', { defaultValue: 'Switch reason is required.' }))
      return
    }
    if (trimmedReason.length > 512) {
      setSwitchError(
        t('integration.reasonTooLong', {
          defaultValue: 'Switch reason must be 512 characters or fewer.',
        }),
      )
      return
    }
    setSwitchingId(target.id)
    setSwitchError(null)
    setActionError(null)
    setActionMessage(null)
    setLastSwitchResult(null)
    try {
      const result: any = await api.post('/api/v1/integrations/oms/switch', {
        connectorId: target.id,
        reason: trimmedReason,
      })
      setPendingSwitch(null)
      setSwitchReason('')
      setActionMessage(t('integration.switchSuccess', { name: target.name }))
      setLastSwitchResult(result && typeof result === 'object' ? result : null)
      setRefreshEpoch((value) => value + 1)
      await loadLandscape()
      await queryClient.invalidateQueries({ queryKey: ['ic-oms-history'] })
    } catch (err: any) {
      if (!isStaleError(err)) {
        setSwitchError(apiErrorMessage(err, t, 'integration.switchFailed'))
      }
    } finally {
      setSwitchingId(null)
    }
  }

  const handleAvailabilitySuccess = useCallback(() => {
    void loadLandscape()
  }, [loadLandscape])

  const availabilityResetKey = `${workspaceId || 'none'}:${generation}:${refreshEpoch}:${boundOms?.id || 'none'}`

  const handleTabKeyDown = (event: React.KeyboardEvent<HTMLButtonElement>, index: number) => {
    let nextIndex: number | null = null
    if (event.key === 'ArrowRight') nextIndex = (index + 1) % TABS.length
    else if (event.key === 'ArrowLeft') nextIndex = (index - 1 + TABS.length) % TABS.length
    else if (event.key === 'Home') nextIndex = 0
    else if (event.key === 'End') nextIndex = TABS.length - 1
    if (nextIndex === null) return
    event.preventDefault()
    const nextKey = TABS[nextIndex].key
    setTab(nextKey)
    window.requestAnimationFrame(() => document.getElementById(`ic-tab-${nextKey}`)?.focus())
  }

  const boundHealth = boundOms ? deriveHealth(boundOms, t) : null
  const boundKind = boundOms ? sourceKind(boundOms) : 'unverified'
  const pendingHealth = pendingSwitch ? deriveHealth(pendingSwitch, t) : null
  const pendingKind = pendingSwitch ? sourceKind(pendingSwitch) : 'unverified'

  return (
    <div className="space-y-4">
      <PageHeader
        title={t('integration.title')}
        subtitle={t('integration.shellSubtitle', {
          defaultValue:
            'Integration Runtime is the single source of truth for connectors, OMS binding, sellable availability and switch history.',
        })}
        icon={<Plug className="h-5 w-5" aria-hidden="true" />}
        breadcrumb={t('menu.integration')}
        actions={
          <Button
            type="button"
            size="md"
            variant="secondary"
            loading={loading}
            onClick={handleRefresh}
          >
            {!loading && <RefreshCw className="h-4 w-4" aria-hidden="true" />}
            {t('common.refresh')}
          </Button>
        }
      />

      <div className="flex flex-wrap items-center gap-x-4 gap-y-2 rounded-md border border-surface-border bg-surface-card px-4 py-3 text-xs text-surface-secondary">
        <span className="flex flex-wrap items-center gap-1.5">
          <span className="text-surface-muted">{t('integration.scope', { defaultValue: 'Scope' })}:</span>
          <Badge tone={isGroup ? 'default' : 'info'} size="sm">
            {workspaceTypeLabel || '-'} · {workspace?.name || '-'}
          </Badge>
          {scopeId && <span className="font-mono text-xs text-surface-muted">{scopeId}</span>}
        </span>
        <span className="flex flex-wrap items-center gap-1.5">
          <span className="text-surface-muted">{t('integration.environment')}:</span>
          <Badge tone="default" size="sm">{state.environment}</Badge>
        </span>
        {workspace?.synthetic && (
          <Badge tone="warning" size="sm">
            {t('workspace.synthetic')}
          </Badge>
        )}
        {boundOms && boundHealth ? (
          <span className="flex min-w-0 flex-wrap items-center gap-1.5">
            <span className="text-surface-muted">
              {t('integration.currentOmsLabel', { defaultValue: 'Current OMS' })}:
            </span>
            <span className="break-words font-medium text-surface-ink">
              {boundOms.name} v{boundOms.version}
            </span>
            <StatusBadge tone={boundHealth.tone} label={boundHealth.label} icon={boundHealth.icon} size="sm" />
            <Badge tone={sourceBadgeTone(boundKind)} size="sm">
              {boundKind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
              {sourceLabel(boundOms, t)}
            </Badge>
            <span className="tabular-nums text-surface-muted">
              {boundOms.lastCheckedAt
                ? formatDateTime(boundOms.lastCheckedAt)
                : t('integration.neverProbed', { defaultValue: 'Never probed' })}
            </span>
          </span>
        ) : (
          <span className="text-surface-muted">
            {t('integration.noOmsBoundShort', { defaultValue: 'No OMS bound in this workspace' })}
          </span>
        )}
        <span className="tabular-nums text-surface-muted sm:ml-auto">
          {t('integration.lastUpdated', { defaultValue: 'Last updated' })}:{' '}
          {lastUpdated ? formatDateTime(lastUpdated) : '-'}
        </span>
      </div>

      {isGroup && (
        <div
          role="status"
          className="flex flex-col gap-3 rounded-md border border-status-info-border bg-status-info-bg p-4 text-status-info sm:flex-row sm:items-center sm:justify-between"
        >
          <div className="flex items-start gap-2">
            <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <div className="min-w-0">
              <p className="text-sm font-medium">
                {t('integration.groupReadOnlyTitle', { defaultValue: 'Group workspace — read-only integration view' })}
              </p>
              <p className="mt-0.5 text-xs leading-relaxed">
                {t('integration.groupReadOnlyDesc', {
                  defaultValue:
                    'OMS binding switches and sellable availability queries require a Maison workspace. Connector data shown here is read-only.',
                })}
              </p>
            </div>
          </div>
          <Link
            to="/workspace"
            className="inline-flex min-h-[40px] shrink-0 items-center justify-center rounded-md border border-status-info-border bg-surface-card px-3 py-2 text-xs font-medium text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
          >
            {t('integration.switchWorkspace', { defaultValue: 'Switch Workspace' })}
          </Link>
        </div>
      )}

      {actionError && (
        <div
          role="alert"
          className="flex items-start justify-between gap-3 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
        >
          <span>{actionError}</span>
          <button
            type="button"
            onClick={() => setActionError(null)}
            aria-label={t('common.close')}
            className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-md hover:bg-black/5"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      )}

      {actionMessage && (
        <div
          role="status"
          className="flex items-start gap-2 rounded-md border border-status-success-border bg-status-success-bg px-3 py-2 text-sm text-status-success"
        >
          <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <div className="min-w-0 flex-1">
            <p>{actionMessage}</p>
            {lastSwitchResult && (lastSwitchResult.operatedBy || lastSwitchResult.updatedAt || lastSwitchResult.maisonId) && (
              <p className="mt-1 text-xs opacity-90">
                {t('integration.switchSuccessMeta', {
                  defaultValue: 'Operator: {{operator}} · Effective: {{updatedAt}} · Maison: {{maison}}',
                  operator: lastSwitchResult.operatedBy || '-',
                  updatedAt: lastSwitchResult.updatedAt ? formatDateTime(lastSwitchResult.updatedAt) : '-',
                  maison: lastSwitchResult.maisonId || '-',
                })}
              </p>
            )}
            {lastSwitchResult?.idempotent && (
              <p className="mt-1 text-xs opacity-90">
                {t('integration.switchIdempotent', {
                  defaultValue: 'The binding already matched the target; no change was recorded.',
                })}
              </p>
            )}
          </div>
          <button
            type="button"
            onClick={() => {
              setActionMessage(null)
              setLastSwitchResult(null)
            }}
            aria-label={t('common.close')}
            className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-md hover:bg-black/5"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      )}

      {detailNotFound && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-sm text-status-warning"
        >
          <span>
            {t('integration.detailNotFound', {
              defaultValue: 'Connector "{{id}}" was not found in this workspace.',
              id: detailId,
            })}
          </span>
          <Button type="button" size="md" variant="secondary" onClick={closeDetail}>
            {t('common.close')}
          </Button>
        </div>
      )}

      {error && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-md border border-status-error-border bg-status-error-bg p-4 text-sm text-status-error"
        >
          <span>{error}</span>
          <Button type="button" size="md" variant="secondary" loading={loading} onClick={() => void loadLandscape()}>
            {t('common.retry')}
          </Button>
        </div>
      )}

      {!hasLoaded && !error && (
        <div className="space-y-4" aria-busy="true" aria-live="polite">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {[0, 1, 2, 3].map((i) => (
              <div key={i} className="h-32 animate-pulse rounded-md bg-surface-subtle" />
            ))}
          </div>
          <span className="sr-only">{t('common.loading')}</span>
        </div>
      )}

      {hasLoaded && (!error || integrations.length > 0) && (
        <div>
          <div
            role="tablist"
            aria-label={t('integration.tabsLabel', { defaultValue: 'Integration sections' })}
            className="flex flex-wrap gap-1.5 rounded-md border border-surface-border bg-surface-card p-1.5"
          >
            {TABS.map((tab, index) => {
              const Icon = tab.icon
              const active = activeTab === tab.key
              return (
                <button
                  key={tab.key}
                  id={`ic-tab-${tab.key}`}
                  type="button"
                  role="tab"
                  aria-selected={active}
                  aria-controls={`ic-panel-${tab.key}`}
                  tabIndex={active ? 0 : -1}
                  onClick={() => setTab(tab.key)}
                  onKeyDown={(event) => handleTabKeyDown(event, index)}
                  className={`inline-flex min-h-[40px] items-center gap-1.5 whitespace-nowrap rounded-md px-3 py-2 text-sm font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
                    active
                      ? 'bg-primary-700 text-white'
                      : 'text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
                  }`}
                >
                  <Icon className="h-4 w-4" aria-hidden="true" />
                  {t(tab.labelKey, { defaultValue: tab.defaultLabel })}
                </button>
              )
            })}
          </div>

          <div
            role="tabpanel"
            id={`ic-panel-${activeTab}`}
            aria-labelledby={`ic-tab-${activeTab}`}
            className="mt-4"
          >
            {activeTab === 'overview' && (
              <IntegrationLandscape
                integrations={integrations}
                onViewDetail={openDetail}
                onSwitchOver={(connectorId) => {
                  const target = integrations.find((item) => item.id === connectorId)
                  if (target) openSwitch(target)
                }}
                switchingId={switchingId}
                canSwitchPermission={canSwitchPermission}
                isGroup={isGroup}
                allowSwitch={!isGroup && canSwitchPermission}
              />
            )}

            {activeTab === 'oms' && (
              <div className="space-y-5">
                <OmsBindingPanel
                  integrations={integrations}
                  boundOms={boundOms}
                  isGroup={isGroup}
                  canSwitch={!isGroup && canSwitchPermission}
                  switchingId={switchingId}
                  scopeLabel={scopeLabel}
                  onSwitchOver={openSwitch}
                  onViewDetail={openDetail}
                  history={{
                    rows: historyQuery.data || [],
                    loading: historyQuery.isLoading,
                    error: historyError,
                    onRetry: () => void historyQuery.refetch(),
                    enabled: historyEnabled,
                  }}
                />
                <AvailabilityPanel
                  isGroup={isGroup}
                  canQuery={!isGroup && canQueryPermission}
                  resetKey={availabilityResetKey}
                  onAvailabilitySuccess={handleAvailabilitySuccess}
                />
              </div>
            )}

            {activeTab === 'adapters' && (
              <div className="space-y-4">
                <div
                  role="note"
                  className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg p-4 text-xs text-status-info"
                >
                  <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
                  <div>
                    <p className="text-sm font-medium">
                      {t('integration.adaptersReadOnlyTitle', { defaultValue: 'Read-only adapter directory' })}
                    </p>
                    <p className="mt-0.5 leading-relaxed">
                      {t('integration.adaptersReadOnlyDesc', {
                        defaultValue:
                          'Connectors are sourced from the Integration Runtime single source of truth. Legacy adapter create/edit/enable/delete, field mapping and interface test write actions are retired here; Payment Runtime connectors are always read-only.',
                      })}
                    </p>
                  </div>
                </div>
                <IntegrationLandscape
                  integrations={integrations}
                  onViewDetail={openDetail}
                  isGroup={isGroup}
                  allowSwitch={false}
                  defaultView="grouped"
                  initialType={typeParam}
                />
              </div>
            )}

            {activeTab === 'runtime' && (
              <RuntimePanel
                integrations={integrations}
                isGroup={isGroup}
                onOpenTab={(tab) => setTab(tab)}
              />
            )}
          </div>
        </div>
      )}

      <IntegrationDetailDrawer
        integration={selectedConnector}
        open={Boolean(detailId && selectedConnector)}
        onClose={closeDetail}
        canSwitch={
          selectedConnector
            ? isSwitchEligible(selectedConnector, { isGroup, canSwitchPermission })
            : false
        }
        isGroup={isGroup}
        onSwitchOver={
          selectedConnector
            ? () => {
                const target = selectedConnector
                closeDetail()
                openSwitch(target)
              }
            : undefined
        }
        onQueryAvailability={() => {
          setTab('oms')
        }}
        onOpenAdapters={
          activeTab === 'adapters'
            ? undefined
            : () => {
                setTab('adapters')
              }
        }
      />

      <Dialog
        open={Boolean(pendingSwitch)}
        onClose={closeSwitchDialog}
        title={t('integration.switchDialogTitle', { defaultValue: 'Switch OMS Binding' })}
        description={
          pendingSwitch
            ? t('integration.switchDialogDesc', {
                defaultValue: 'Change the active OMS binding from {{from}} to {{to}}.',
                from: boundOms?.name || t('integration.noOmsBoundShort', { defaultValue: 'no bound OMS' }),
                to: pendingSwitch.name,
              })
            : undefined
        }
        size="lg"
        busy={switchingId !== null}
        initialFocusRef={reasonRef as unknown as React.RefObject<HTMLElement>}
        footer={
          <>
            <Button
              type="button"
              size="md"
              variant="secondary"
              disabled={switchingId !== null}
              onClick={closeSwitchDialog}
            >
              {t('common.cancel')}
            </Button>
            <Button
              type="button"
              size="md"
              variant="danger"
              loading={switchingId !== null}
              disabled={
                switchingId !== null ||
                switchReason.trim().length === 0 ||
                switchReason.trim().length > 512
              }
              onClick={() => void executeSwitch()}
            >
              {switchingId !== null
                ? t('integration.switching', { defaultValue: 'Switching...' })
                : t('integration.switchOver')}
            </Button>
          </>
        }
      >
        {pendingSwitch && pendingHealth && (
          <div className="space-y-4">
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <div className="rounded-md border border-surface-border bg-surface-page p-3">
                <div className="text-xs text-surface-muted">
                  {t('integration.currentOmsLabel', { defaultValue: 'Current OMS' })}
                </div>
                <div className="mt-1 break-words text-sm font-semibold text-surface-ink">
                  {boundOms
                    ? `${boundOms.name} v${boundOms.version}`
                    : t('integration.noOmsBoundShort', { defaultValue: 'No OMS bound in this workspace' })}
                </div>
                {boundOms && boundHealth && (
                  <div className="mt-2 flex flex-wrap gap-1.5">
                    <StatusBadge tone={boundHealth.tone} label={boundHealth.label} icon={boundHealth.icon} size="sm" />
                    <Badge tone={sourceBadgeTone(boundKind)} size="sm">
                      {boundKind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
                      {sourceLabel(boundOms, t)}
                    </Badge>
                    {boundOms.environment && <Badge tone="default" size="sm">{boundOms.environment}</Badge>}
                  </div>
                )}
              </div>
              <div className="rounded-md border border-status-warning-border bg-status-warning-bg p-3">
                <div className="text-xs text-status-warning">
                  {t('integration.targetOmsLabel', { defaultValue: 'Target OMS' })}
                </div>
                <div className="mt-1 break-words text-sm font-semibold text-surface-ink">
                  {pendingSwitch.name} v{pendingSwitch.version}
                </div>
                <div className="mt-2 flex flex-wrap gap-1.5">
                  <StatusBadge
                    tone={pendingHealth.tone}
                    label={pendingHealth.label}
                    icon={pendingHealth.icon}
                    size="sm"
                  />
                  <Badge tone={sourceBadgeTone(pendingKind)} size="sm">
                    {pendingKind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
                    {sourceLabel(pendingSwitch, t)}
                  </Badge>
                  <Badge tone={pendingSwitch.authorized === false ? 'danger' : 'success'} size="sm">
                    {pendingSwitch.authorized === false
                      ? t('integration.unauthorized')
                      : t('workspace.authorized')}
                  </Badge>
                  {pendingSwitch.environment && <Badge tone="default" size="sm">{pendingSwitch.environment}</Badge>}
                </div>
              </div>
            </div>

            <dl className="grid grid-cols-1 gap-x-4 gap-y-2 rounded-md border border-surface-border bg-surface-page p-3 text-xs sm:grid-cols-2">
              <div className="min-w-0">
                <dt className="text-surface-muted">
                  {t('integration.scopeMaison', { defaultValue: 'Workspace / Maison scope' })}
                </dt>
                <dd className="mt-0.5 break-words font-medium text-surface-ink">{scopeLabel}</dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">
                  {t('integration.authorizationSource', { defaultValue: 'Authorization Source' })}
                </dt>
                <dd className="mt-0.5 break-words font-medium text-surface-ink">
                  {pendingSwitch.authorizationSource || '-'}
                </dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">{t('integration.instance')}</dt>
                <dd className="mt-0.5 break-all font-mono font-medium text-surface-ink">
                  {pendingSwitch.instanceId || '-'}
                </dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">{t('integration.source')}</dt>
                <dd className="mt-0.5 break-all font-mono font-medium text-surface-ink">
                  {pendingSwitch.source || '-'}
                </dd>
              </div>
            </dl>

            <div
              role="alert"
              className="rounded-md border border-status-warning-border bg-status-warning-bg p-3 text-xs text-status-warning"
            >
              <div className="flex items-center gap-1.5 text-sm font-medium">
                <AlertTriangle className="h-4 w-4" aria-hidden="true" />
                {t('integration.switchImpactTitle', { defaultValue: 'Impact & warnings' })}
              </div>
              <ul className="mt-2 list-disc space-y-1 pl-5 leading-relaxed">
                <li>
                  {t('integration.switchImpactOrders', {
                    defaultValue:
                      'All new order fulfillment flows will use the target OMS immediately; in-flight orders keep their original reference.',
                  })}
                </li>
                <li>
                  {t('integration.switchImpactContinuity', {
                    defaultValue:
                      'Timeout or unknown availability outcomes must continue through continuity decisions; no automatic rollback is performed.',
                  })}
                </li>
                <li>
                  {t('integration.switchImpactAudit', {
                    defaultValue:
                      'The switch is recorded in OMS switch history and audit with operator, workspace, reason and timestamp.',
                  })}
                </li>
              </ul>
            </div>

            {switchError && (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
              >
                <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
                <span>{switchError}</span>
              </div>
            )}

            <TextArea
              ref={reasonRef}
              id="oms-switch-reason"
              label={t('integration.switchReasonLabel', { defaultValue: 'Switch Reason' })}
              value={switchReason}
              onChange={(event) => setSwitchReason(event.target.value)}
              required
              rows={3}
              maxLength={512}
              disabled={switchingId !== null}
              error={
                switchReason.trim().length > 512
                  ? t('integration.reasonTooLong', {
                      defaultValue: 'Switch reason must be 512 characters or fewer.',
                    })
                  : undefined
              }
              hint={t('integration.switchReasonHint', {
                defaultValue: 'Required for audit. Up to 512 characters.',
              })}
              placeholder={t('integration.switchReasonPlaceholder', {
                defaultValue: 'Describe why this OMS binding is being changed…',
              })}
            />
          </div>
        )}
      </Dialog>
    </div>
  )
}
