import { useCallback, useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { workspaceDescription } from '@/utils/workspace'
import { useNavigate } from 'react-router-dom'
import {
  Activity,
  ArrowRight,
  Boxes,
  Building2,
  CheckCircle2,
  Clock,
  FlaskConical,
  Plug,
  RefreshCw,
  ShieldCheck,
  Store,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'
import { configApi, continuityApi, integrationApi, isStaleError, policyReleaseApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import StatusBadge from '@/components/ui/StatusBadge'
import Badge from '@/components/ui/Badge'
import { useRoles } from '@/hooks/useRoles'
import { hasPermission } from '@/services/permissions'

const LOCKED_GROUP_PREFIXES = ['security.', 'platform.', 'payment.allowed_methods']

type AsyncState<T> =
  | { status: 'idle' | 'loading' }
  | { status: 'ready'; data: T }
  | { status: 'error'; message: string }

function isTechnicalCapability(row: any): boolean {
  const key = String(row?.featureKey || '')
  return key.startsWith('platform.') || key.startsWith('technical.') || key.startsWith('infra.')
}

function connectorIsUnprobed(c: any): boolean {
  return c?.probed === false || c?.healthSource === 'SEED' || !c?.lastCheckedAt && c?.healthSource !== 'LIVE'
}

export default function WorkspaceOverviewPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const { state, setWorkspace, refreshWorkspaces, reloadWorkspace } = useConsole()
  const roles = useRoles()
  const workspace = state.currentWorkspace
  const isGroup = workspace?.type === 'group'
  const generation = state.generation

  const [configState, setConfigState] = useState<AsyncState<any[]>>({ status: 'idle' })
  const [policyState, setPolicyState] = useState<AsyncState<{ releases: any[]; active: any | null }>>({ status: 'idle' })
  const [landscapeState, setLandscapeState] = useState<AsyncState<any[]>>({ status: 'idle' })
  const [continuityState, setContinuityState] = useState<AsyncState<any[]>>({ status: 'idle' })
  const [refreshing, setRefreshing] = useState(false)

  const loadConfig = useCallback(async () => {
    if (!workspace) return
    setConfigState({ status: 'loading' })
    try {
      const items = isGroup
        ? await configApi.effective({ tenantId: 'group', maisonId: 'group' })
        : await configApi.detailed({
            tenantId: workspace.tenantId,
            maisonId: workspace.maisonId || workspace.tenantId,
            channelType: 'web',
          })
      setConfigState({ status: 'ready', data: items || [] })
    } catch (err: any) {
      if (!isStaleError(err)) setConfigState({ status: 'error', message: apiErrorMessage(err, t, 'overview.configUnavailable') })
    }
  }, [workspace, isGroup, t])

  const loadPolicy = useCallback(async () => {
    if (!workspace || isGroup) return
    const tenantId = workspace.tenantId
    const maisonId = workspace.maisonId || workspace.tenantId
    setPolicyState({ status: 'loading' })
    try {
      const releases = await policyReleaseApi.list(tenantId, maisonId)
      const rows = releases || []
      setPolicyState({ status: 'ready', data: { releases: rows, active: rows.find((r: any) => r.status === 'ACTIVE') || null } })
    } catch (err: any) {
      if (!isStaleError(err)) setPolicyState({ status: 'error', message: apiErrorMessage(err, t, 'overview.policyUnavailable') })
    }
  }, [workspace, isGroup, t])

  const loadLandscape = useCallback(async () => {
    if (!workspace) return
    setLandscapeState({ status: 'loading' })
    try {
      const rows = await integrationApi.landscape()
      setLandscapeState({ status: 'ready', data: rows || [] })
    } catch (err: any) {
      if (!isStaleError(err)) setLandscapeState({ status: 'error', message: apiErrorMessage(err, t, 'overview.integrationUnavailable') })
    }
  }, [workspace, t])

  const loadContinuity = useCallback(async () => {
    if (!workspace || isGroup) return
    setContinuityState({ status: 'loading' })
    try {
      const rows = await continuityApi.list()
      setContinuityState({ status: 'ready', data: rows || [] })
    } catch (err: any) {
      if (!isStaleError(err)) setContinuityState({ status: 'error', message: apiErrorMessage(err, t, 'overview.continuityUnavailable') })
    }
  }, [workspace, isGroup, t])

  const loadAll = useCallback(() => {
    void loadConfig()
    if (!isGroup) {
      void loadPolicy()
      void loadContinuity()
    }
    void loadLandscape()
  }, [loadConfig, loadPolicy, loadLandscape, loadContinuity, isGroup])

  useEffect(() => {
    setConfigState({ status: 'idle' })
    setPolicyState({ status: 'idle' })
    setLandscapeState({ status: 'idle' })
    setContinuityState({ status: 'idle' })
    if (workspace) loadAll()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [workspace?.id, generation])

  const handleRefresh = async () => {
    setRefreshing(true)
    try {
      await reloadWorkspace()
    } finally {
      setRefreshing(false)
    }
  }

  const maisonWorkspaces = useMemo(() => state.workspaces.filter((w) => w.type === 'maison'), [state.workspaces])
  const configItems = configState.status === 'ready' ? configState.data : []
  const groupLocked = configItems.filter((item) =>
    item.locked || LOCKED_GROUP_PREFIXES.some((prefix) => String(item.key).startsWith(prefix)),
  )
  const landscape = landscapeState.status === 'ready' ? landscapeState.data : []
  const healthyCount = landscape.filter((c) => (c.status === 'healthy' || c.status === 'UP') && !connectorIsUnprobed(c)).length
  const issueConnectors = landscape.filter((c) => ['degraded', 'unhealthy', 'DOWN'].includes(c.status))
  const disabledCount = landscape.filter((c) => c.status === 'disabled' || c.status === 'DISABLED').length
  const unprobedCount = landscape.filter(connectorIsUnprobed).length
  const simulatedCount = landscape.filter((c) => c.simulated).length
  const pendingRequests = continuityState.status === 'ready' ? continuityState.data : []
  const pendingOnly = pendingRequests.filter((r) => r.status === 'PENDING_CONFIRMATION')
  const activeRelease = policyState.status === 'ready' ? policyState.data.active : null
  const releasesCount = policyState.status === 'ready' ? policyState.data.releases.length : null

  const channelStatus = useMemo(() => {
    const map = new Map<string, string>()
    for (const brand of state.brands || []) {
      for (const ch of brand.channels || []) {
        const existing = map.get(ch.channel)
        if (!existing) map.set(ch.channel, ch.status)
        else if (existing !== ch.status) map.set(ch.channel, 'mixed')
      }
    }
    return Array.from(map.entries()).map(([channel, status]) => ({ channel, status }))
  }, [state.brands])
  const activeChannelCount = channelStatus.filter((c) => c.status === 'active').length

  if (!workspace) {
    if (state.loadingWorkspace) {
      return <PageState state="loading" />
    }
    if (state.workspaceError) {
      return (
        <div className="bg-surface-card border border-surface-border rounded-xl p-4">
          <EmptyState
            variant="error"
            description={state.workspaceError}
            onRetry={() => void refreshWorkspaces()}
          />
        </div>
      )
    }
    return (
      <div className="bg-surface-card border border-surface-border rounded-xl p-4">
        <EmptyState variant="empty" title={t('workspace.noWorkspaces')} description={t('workspace.noWorkspacesHint', { defaultValue: 'Your account has no authorized workspaces. Contact an administrator.' })} />
      </div>
    )
  }

  const metaBadges = (
    <>
      <Badge tone={isGroup ? 'info' : 'success'}>{isGroup ? t('workspace.group') : t('workspace.maison')}</Badge>
      {workspace.synthetic && <Badge tone="warning">{t('workspace.synthetic')}</Badge>}
    </>
  )

  const quickActions = [
    { to: '/commerce', label: t('menu.commerce'), desc: t('overview.shortcutCommerce'), icon: Store, permission: 'oc:order:view' },
    { to: '/policy', label: t('menu.businessPolicies'), desc: t('overview.shortcutPolicy'), icon: FlaskConical, permission: 'dc:dashboard:view' },
    { to: '/ic/landscape', label: t('menu.integration'), desc: t('overview.shortcutIntegration'), icon: Plug, permission: 'ic:adapter:view' },
    { to: '/trace', label: t('menu.operations'), desc: t('overview.shortcutOperations'), icon: Activity, permission: 'av:view' },
  ].filter((item) => hasPermission(roles, item.permission))

  const groupShortcuts = [
    { to: '/capabilities', label: t('menu.platformCapabilities'), desc: t('overview.shortcutCapabilities'), icon: Boxes, permission: 'dc:dashboard:view' },
    { to: '/ic/landscape', label: t('menu.integrationHub'), desc: t('overview.shortcutIntegration'), icon: Plug, permission: 'ic:adapter:view' },
    { to: '/sc/services', label: t('menu.administration'), desc: t('overview.shortcutAdministration'), icon: ShieldCheck, permission: 'sc:config:view' },
    { to: '/maisons', label: t('menu.maisons'), desc: t('overview.shortcutMaisons'), icon: Building2, permission: 'dc:dashboard:view' },
  ].filter((item) => hasPermission(roles, item.permission))

  const cardClass = 'rounded-xl border border-surface-border bg-surface-card p-5'
  const actionClass = 'inline-flex min-h-[36px] items-center gap-1.5 text-xs font-medium text-status-info hover:underline'

  const renderCardError = (stateValue: AsyncState<any>, retry: () => void) => {
    if (stateValue.status === 'loading' || stateValue.status === 'idle') {
      return (
        <div className="space-y-2" role="status">
          <div className="h-4 w-2/3 bg-surface-subtle rounded animate-pulse" />
          <div className="h-4 w-1/2 bg-surface-subtle rounded animate-pulse" />
        </div>
      )
    }
    if (stateValue.status === 'error') {
      return (
        <div role="alert" className="text-xs text-status-error">
          <div>{stateValue.message}</div>
          <button type="button" onClick={retry} className="mt-2 underline">{t('common.retry')}</button>
        </div>
      )
    }
    return null
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={isGroup ? t('menu.groupOverview') : t('menu.maisonOverview')}
        subtitle={`${workspace.name}${workspaceDescription(workspace, t) ? ` · ${workspaceDescription(workspace, t)}` : ''}`}
        meta={metaBadges}
        actions={
          <button
            type="button"
            onClick={() => void handleRefresh()}
            disabled={refreshing || state.loadingWorkspace}
            className="inline-flex min-h-[40px] items-center gap-1.5 px-3 py-1.5 rounded-lg border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle disabled:opacity-50"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${refreshing || state.loadingWorkspace ? 'animate-spin' : ''}`} aria-hidden="true" />
            {t('common.refresh')}
          </button>
        }
      />

      {isGroup ? (
        <>
          <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-status-info-bg flex items-center justify-center text-status-info">
                  <Store className="w-5 h-5" aria-hidden="true" />
                </div>
                <div>
                  <div className="text-2xl font-semibold tabular-nums text-surface-ink">{maisonWorkspaces.length}</div>
                  <div className="text-xs text-surface-muted">{t('menu.maisons')}</div>
                </div>
              </div>
            </div>
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-status-warning-bg flex items-center justify-center text-status-warning">
                  <ShieldCheck className="w-5 h-5" aria-hidden="true" />
                </div>
                <div>
                  {configState.status === 'loading' || configState.status === 'idle' ? (
                    <div className="h-8 w-12 bg-surface-subtle rounded animate-pulse" />
                  ) : configState.status === 'error' ? (
                    <div className="text-sm text-status-error">—</div>
                  ) : (
                    <div className="text-2xl font-semibold tabular-nums text-surface-ink">{groupLocked.length}</div>
                  )}
                  <div className="text-xs text-surface-muted">{t('overview.groupConstraints')}</div>
                </div>
              </div>
            </div>
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-status-info-bg flex items-center justify-center text-status-info">
                  <Boxes className="w-5 h-5" aria-hidden="true" />
                </div>
                <div>
                  <div className="text-2xl font-semibold tabular-nums text-surface-ink">
                    {state.capabilities.filter(isTechnicalCapability).length}
                  </div>
                  <div className="text-xs text-surface-muted">{t('menu.platformCapabilities')}</div>
                </div>
              </div>
            </div>
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-status-success-bg flex items-center justify-center text-status-success">
                  <Plug className="w-5 h-5" aria-hidden="true" />
                </div>
                <div>
                  {landscapeState.status === 'loading' || landscapeState.status === 'idle' ? (
                    <div className="h-8 w-12 bg-surface-subtle rounded animate-pulse" />
                  ) : landscapeState.status === 'error' ? (
                    <div className="text-sm text-status-error">—</div>
                  ) : (
                    <div className="text-2xl font-semibold tabular-nums text-surface-ink">{landscape.length}</div>
                  )}
                  <div className="text-xs text-surface-muted">{t('overview.connectorHealth', { defaultValue: 'Integrations' })}</div>
                </div>
              </div>
            </div>
          </div>

          <div className="grid grid-cols-1 xl:grid-cols-3 gap-4">
            <section className={`${cardClass} xl:col-span-2`}>
              <div className="flex items-center justify-between gap-2 mb-4">
                <div>
                  <h2 className="text-sm font-semibold text-surface-ink">{t('overview.maisonWorkspaces')}</h2>
                  <p className="text-xs text-surface-muted mt-0.5">{t('overview.maisonWorkspacesHint')}</p>
                </div>
                <button type="button" onClick={() => navigate('/maisons')} className={actionClass}>
                  {t('common.view')} <ArrowRight className="w-3.5 h-3.5" aria-hidden="true" />
                </button>
              </div>
              {maisonWorkspaces.length === 0 ? (
                <EmptyState variant="empty" compact description={t('workspace.noWorkspaces')} />
              ) : (
                <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                  {maisonWorkspaces.map((ws) => (
                    <div key={ws.id} className="rounded-lg border border-surface-border p-4 flex flex-col gap-3">
                      <div className="flex items-start justify-between gap-2">
                        <div className="min-w-0">
                          <div className="text-sm font-semibold text-surface-ink break-words">{ws.name}</div>
                          <div className="text-xs text-surface-muted mt-0.5 break-all">{ws.tenantId}</div>
                        </div>
                        <Badge tone="info">{t('workspace.maison')}</Badge>
                      </div>
                      {ws.description && <p className="text-xs text-surface-secondary">{workspaceDescription(ws, t)}</p>}
                      <button
                        type="button"
                        onClick={() => void setWorkspace(ws.id)}
                        className="self-start inline-flex min-h-[36px] items-center gap-1.5 px-3 py-1.5 rounded-lg bg-primary-600 text-white text-xs font-medium hover:bg-primary-700"
                      >
                        {t('overview.enterMaison')} <ArrowRight className="w-3.5 h-3.5" aria-hidden="true" />
                      </button>
                    </div>
                  ))}
                </div>
              )}
            </section>

            <section className={cardClass}>
              <div className="flex items-center justify-between gap-2 mb-3">
                <h2 className="text-sm font-semibold text-surface-ink">{t('overview.groupConstraints')}</h2>
                <button type="button" onClick={() => navigate('/capabilities')} className={actionClass}>
                  {t('common.view')} <ArrowRight className="w-3.5 h-3.5" aria-hidden="true" />
                </button>
              </div>
              <p className="text-xs text-surface-muted mb-3">{t('overview.groupConstraintsHint')}</p>
              {configState.status !== 'ready' ? renderCardError(configState, () => void loadConfig()) : groupLocked.length === 0 ? (
                <EmptyState variant="empty" compact description={t('common.noData')} />
              ) : (
                <div className="space-y-2">
                  {groupLocked.slice(0, 6).map((item) => (
                    <div key={item.key} className="rounded-lg bg-surface-subtle px-3 py-2">
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-mono text-xs text-surface-ink break-all">{item.key}</span>
                        <span className="text-xs text-surface-muted flex items-center gap-1 flex-shrink-0">
                          <CheckCircle2 className="w-3.5 h-3.5" aria-hidden="true" /> {t('overview.locked')}
                        </span>
                      </div>
                      <div className="text-xs text-surface-muted mt-0.5 break-all">{item.value}</div>
                    </div>
                  ))}
                </div>
              )}
            </section>
          </div>

          {groupShortcuts.length > 0 && (
            <section className={cardClass}>
              <h2 className="text-sm font-semibold text-surface-ink mb-3">{t('overview.governanceShortcuts')}</h2>
              <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
                {groupShortcuts.map((item) => {
                  const Icon = item.icon
                  return (
                    <button
                      key={item.to}
                      type="button"
                      onClick={() => navigate(item.to)}
                      className="text-left rounded-lg border border-surface-border p-4 hover:border-primary-300 hover:bg-surface-subtle/60 transition-colors min-h-[44px]"
                    >
                      <Icon className="w-4 h-4 text-status-info mb-2" aria-hidden="true" />
                      <div className="text-sm font-medium text-surface-ink">{item.label}</div>
                      <div className="text-xs text-surface-muted mt-1">{item.desc}</div>
                    </button>
                  )
                })}
              </div>
            </section>
          )}
        </>
      ) : (
        <>
          <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
            <div className={cardClass}>
              {policyState.status === 'loading' || policyState.status === 'idle' ? (
                renderCardError(policyState, () => void loadPolicy())
              ) : policyState.status === 'error' ? (
                renderCardError(policyState, () => void loadPolicy())
              ) : (
                <div className="flex items-center gap-3">
                  <div className={`w-10 h-10 rounded-lg flex items-center justify-center ${activeRelease ? 'bg-status-success-bg text-status-success' : 'bg-surface-subtle text-surface-muted'}`}>
                    <FlaskConical className="w-5 h-5" aria-hidden="true" />
                  </div>
                  <div className="min-w-0">
                    <div className="text-sm font-semibold text-surface-ink truncate">
                      {activeRelease?.releaseNo || t('policy.noActiveRelease')}
                    </div>
                    <div className="text-xs text-surface-muted mt-0.5">
                      {activeRelease
                        ? `${t('overview.activePolicy')} · ${t('policy.expiresAt')} ${formatDateTime(activeRelease.expiresAt)}`
                        : `${t('overview.policyReleases')}: ${releasesCount ?? 0}`}
                    </div>
                  </div>
                </div>
              )}
            </div>
            <div className={cardClass}>
              {landscapeState.status !== 'ready' ? (
                renderCardError(landscapeState, () => void loadLandscape())
              ) : (
                <div className="flex items-center gap-3">
                  <div className="w-10 h-10 rounded-lg bg-status-info-bg flex items-center justify-center text-status-info">
                    <Plug className="w-5 h-5" aria-hidden="true" />
                  </div>
                  <div>
                    <div className="text-2xl font-semibold tabular-nums text-surface-ink">
                      {healthyCount}<span className="text-sm font-normal text-surface-muted">/{landscape.length}</span>
                    </div>
                    <div className="text-xs text-surface-muted">
                      {t('overview.healthyConnectors')} · {t('overview.simulatedCount', { count: simulatedCount })}
                      {(unprobedCount > 0 || disabledCount > 0) && (
                        <> · {unprobedCount > 0 ? t('overview.unprobedCount', { count: unprobedCount, defaultValue: '{{count}} unprobed' }) : `${disabledCount} ${t('workspace.disabled')}`}</>
                      )}
                    </div>
                  </div>
                </div>
              )}
            </div>
            <div className={cardClass}>
              {continuityState.status !== 'ready' ? (
                renderCardError(continuityState, () => void loadContinuity())
              ) : (
                <div className="flex items-center gap-3">
                  <div className="w-10 h-10 rounded-lg bg-status-warning-bg flex items-center justify-center text-status-warning">
                    <Clock className="w-5 h-5" aria-hidden="true" />
                  </div>
                  <div>
                    <div className="text-2xl font-semibold tabular-nums text-surface-ink">{pendingOnly.length}</div>
                    <div className="text-xs text-surface-muted">{t('overview.pendingConfirmations')}</div>
                  </div>
                </div>
              )}
            </div>
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-status-info-bg flex items-center justify-center text-status-info">
                  <Activity className="w-5 h-5" aria-hidden="true" />
                </div>
                <div>
                  <div className="text-2xl font-semibold tabular-nums text-surface-ink">
                    {channelStatus.length > 0 ? `${activeChannelCount}/${channelStatus.length}` : '—'}
                  </div>
                  <div className="text-xs text-surface-muted">{t('overview.activeChannels')}</div>
                </div>
              </div>
            </div>
          </div>

          <div className="grid grid-cols-1 xl:grid-cols-3 gap-4">
            <section className={cardClass}>
              <div className="flex items-center justify-between gap-2 mb-3">
                <h2 className="text-sm font-semibold text-surface-ink">{t('overview.channelCapabilities')}</h2>
                <button type="button" onClick={() => navigate('/workspace')} className={actionClass}>
                  {t('common.view')} <ArrowRight className="w-3.5 h-3.5" aria-hidden="true" />
                </button>
              </div>
              {channelStatus.length === 0 ? (
                <EmptyState variant="empty" compact description={t('common.noData')} />
              ) : (
                <div className="space-y-2">
                  {channelStatus.map((ch) => (
                    <div key={ch.channel} className="flex items-center justify-between rounded-lg bg-surface-subtle px-3 py-2 text-xs">
                      <span className="font-medium text-surface-ink">{t(`policy.channels.${ch.channel}`, { defaultValue: ch.channel })}</span>
                      <StatusBadge
                        tone={ch.status === 'active' ? 'success' : ch.status === 'restricted' || ch.status === 'mixed' ? 'warning' : 'default'}
                        label={t(`workspace.status_${ch.status}`, { defaultValue: ch.status })}
                      />
                    </div>
                  ))}
                </div>
              )}
            </section>

            <section className={cardClass}>
              <div className="flex items-center justify-between gap-2 mb-3">
                <h2 className="text-sm font-semibold text-surface-ink">{t('overview.connectorHealth')}</h2>
                <button type="button" onClick={() => navigate('/ic/landscape')} className={actionClass}>
                  {t('common.view')} <ArrowRight className="w-3.5 h-3.5" aria-hidden="true" />
                </button>
              </div>
              {landscapeState.status !== 'ready' ? (
                renderCardError(landscapeState, () => void loadLandscape())
              ) : landscape.length === 0 ? (
                <EmptyState variant="empty" compact description={t('overview.noConnectors', { defaultValue: 'No connectors configured' })} />
              ) : issueConnectors.length > 0 ? (
                <div className="space-y-2">
                  {issueConnectors.map((connector) => (
                    <div key={connector.connectorId || connector.id} className="flex items-center justify-between rounded-lg bg-status-warning-bg px-3 py-2 text-xs">
                      <span className="font-medium text-status-warning">{connector.name}</span>
                      <span className="text-status-warning">{t(`integration.${connector.status}`, { defaultValue: connector.status })}</span>
                    </div>
                  ))}
                </div>
              ) : (healthyCount === landscape.length && disabledCount === 0 && unprobedCount === 0) ? (
                <div className="flex items-center gap-2 text-xs text-status-success">
                  <CheckCircle2 className="w-4 h-4" aria-hidden="true" /> {t('overview.allConnectorsHealthy')}
                </div>
              ) : (
                <div className="space-y-2 text-xs text-surface-muted">
                  {healthyCount > 0 && <div>{t('overview.healthyConnectors')}: {healthyCount}</div>}
                  {disabledCount > 0 && <div>{t('workspace.disabled')}: {disabledCount}</div>}
                  {unprobedCount > 0 && <div>{t('overview.unprobedCount', { count: unprobedCount, defaultValue: '{{count}} unprobed' })}</div>}
                </div>
              )}
              <p className="text-xs text-surface-muted mt-3">{t('overview.connectorHealthHint')}</p>
            </section>

            <section className={cardClass}>
              <div className="flex items-center justify-between gap-2 mb-3">
                <h2 className="text-sm font-semibold text-surface-ink">{t('overview.pendingList')}</h2>
                <button type="button" onClick={() => navigate('/commerce#continuity')} className={actionClass}>
                  {t('common.view')} <ArrowRight className="w-3.5 h-3.5" aria-hidden="true" />
                </button>
              </div>
              {continuityState.status !== 'ready' ? (
                renderCardError(continuityState, () => void loadContinuity())
              ) : pendingOnly.length === 0 ? (
                <EmptyState variant="empty" compact description={t('overview.noPendingRequests', { defaultValue: 'No pending confirmations' })} />
              ) : (
                <div className="space-y-2">
                  {pendingOnly.slice(0, 4).map((req) => (
                    <button
                      type="button"
                      key={req.requestNo}
                      onClick={() => navigate('/commerce#continuity')}
                      className="w-full text-left rounded-lg bg-surface-subtle px-3 py-2 text-xs min-h-[40px] hover:bg-surface-border/40"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-mono text-xs text-surface-ink">{req.requestNo}</span>
                        <StatusBadge
                          tone="warning"
                          label={t(`commerce.pendingStatuses.${req.status}`, { defaultValue: req.status })}
                          size="sm"
                        />
                      </div>
                      <div className="text-surface-muted mt-0.5">
                        {t(`commerce.failures.${req.failureType}`, { defaultValue: req.failureType })} · {req.quoteNo || req.orderNo || '—'}
                      </div>
                    </button>
                  ))}
                </div>
              )}
            </section>
          </div>

          {quickActions.length > 0 && (
            <section className={cardClass}>
              <h2 className="text-sm font-semibold text-surface-ink mb-3">{t('overview.quickActions')}</h2>
              <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
                {quickActions.map((item) => {
                  const Icon = item.icon
                  return (
                    <button
                      key={item.to}
                      type="button"
                      onClick={() => navigate(item.to)}
                      className="text-left rounded-lg border border-surface-border p-4 hover:border-primary-300 hover:bg-surface-subtle/60 transition-colors min-h-[44px]"
                    >
                      <Icon className="w-4 h-4 text-status-info mb-2" aria-hidden="true" />
                      <div className="text-sm font-medium text-surface-ink">{item.label}</div>
                      <div className="text-xs text-surface-muted mt-1">{item.desc}</div>
                    </button>
                  )
                })}
              </div>
            </section>
          )}
        </>
      )}
    </div>
  )
}
