import { useCallback, useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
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
  AlertTriangle,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'
import { configApi, continuityApi, integrationApi, isStaleError, policyReleaseApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

const LOCKED_GROUP_PREFIXES = ['security.', 'platform.', 'payment.allowed_methods']

export default function WorkspaceOverviewPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const { state, setWorkspace, reloadWorkspace } = useConsole()
  const workspace = state.currentWorkspace
  const isGroup = workspace?.type === 'group'
  const generation = state.generation

  const [configItems, setConfigItems] = useState<any[]>([])
  const [activeRelease, setActiveRelease] = useState<any | null>(null)
  const [releasesCount, setReleasesCount] = useState(0)
  const [landscape, setLandscape] = useState<any[]>([])
  const [pendingRequests, setPendingRequests] = useState<any[]>([])
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [partialErrors, setPartialErrors] = useState<string[]>([])

  const load = useCallback(async () => {
    if (!workspace) return
    setLoading(true)
    setError(null)
    setPartialErrors([])
    try {
      if (isGroup) {
        const items = await configApi.effective({ tenantId: 'group', maisonId: 'group' })
        setConfigItems(items || [])
      } else {
        const tenantId = workspace.tenantId
        const maisonId = workspace.maisonId || workspace.tenantId
        const issues: string[] = []
        const [cfgRes, relRes, landRes, contRes] = await Promise.allSettled([
          configApi.effective({ tenantId, maisonId, channelType: 'web' }),
          policyReleaseApi.list(tenantId, maisonId),
          integrationApi.landscape(),
          continuityApi.list(),
        ])
        if (cfgRes.status === 'fulfilled') setConfigItems(cfgRes.value || [])
        else if (!isStaleError(cfgRes.reason)) issues.push(t('overview.configUnavailable'))

        if (relRes.status === 'fulfilled') {
          const releases = relRes.value || []
          setReleasesCount(releases.length)
          setActiveRelease(releases.find((r: any) => r.status === 'ACTIVE') || null)
        } else if (!isStaleError(relRes.reason)) issues.push(t('overview.policyUnavailable'))

        if (landRes.status === 'fulfilled') setLandscape(landRes.value || [])
        else if (!isStaleError(landRes.reason)) issues.push(t('overview.integrationUnavailable'))

        if (contRes.status === 'fulfilled') setPendingRequests(contRes.value || [])
        else if (!isStaleError(contRes.reason)) issues.push(t('overview.continuityUnavailable'))

        setPartialErrors(issues)
      }
    } catch (err: any) {
      if (!isStaleError(err)) {
        setError(apiErrorMessage(err, t))
      }
    } finally {
      setLoading(false)
    }
  }, [workspace, isGroup, t])

  useEffect(() => {
    setConfigItems([])
    setActiveRelease(null)
    setReleasesCount(0)
    setLandscape([])
    setPendingRequests([])
    void load()
  }, [load, generation])

  if (!workspace) {
    return (
      <div className="flex items-center gap-2 text-sm text-surface-muted" role="status">
        <RefreshCw className="w-4 h-4 animate-spin" />
        {t('common.loading')}
      </div>
    )
  }

  const maisonWorkspaces = state.workspaces.filter((w) => w.type === 'maison')
  const groupLocked = configItems.filter((item) =>
    item.locked || LOCKED_GROUP_PREFIXES.some((prefix) => String(item.key).startsWith(prefix))
  )
  const healthyCount = landscape.filter((c) => c.status === 'healthy').length
  const issueConnectors = landscape.filter((c) => c.status === 'degraded' || c.status === 'unhealthy')
  const simulatedCount = landscape.filter((c) => c.simulated).length
  const pendingCount = pendingRequests.filter((r) => r.status === 'PENDING_CONFIRMATION').length
  const brand = state.brands?.[0]
  const channelStatus = brand?.channels || []

  const cardClass = 'rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5'
  const actionClass = 'inline-flex items-center gap-1.5 text-xs font-medium text-primary-600 hover:text-primary-700'

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <h1 className="text-xl font-semibold text-surface-ink dark:text-slate-100">
              {isGroup ? t('menu.groupOverview') : t('menu.maisonOverview')}
            </h1>
            <span className="inline-flex items-center px-2 py-0.5 rounded-full text-[10px] font-medium bg-primary-50 text-primary-700">
              {isGroup ? t('workspace.group') : t('workspace.maison')}
            </span>
          </div>
          <p className="text-sm text-surface-muted mt-1">
            {workspace.name}{workspace.description ? ` · ${workspace.description}` : ''}
          </p>
        </div>
        <button
          onClick={() => void reloadWorkspace()}
          disabled={loading}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-surface-border bg-white dark:bg-slate-900 text-xs font-medium text-surface-ink dark:text-slate-200 hover:bg-surface-page disabled:opacity-50"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
          {t('common.refresh')}
        </button>
      </div>

      {error && (
        <div role="alert" className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-status-error flex items-center justify-between gap-3">
          <span>{error}</span>
          <button onClick={() => void load()} className="text-xs font-medium underline">{t('common.retry')}</button>
        </div>
      )}
      {partialErrors.length > 0 && (
        <div role="status" className="rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-xs text-status-warning flex items-start gap-2">
          <AlertTriangle className="w-4 h-4 flex-shrink-0 mt-0.5" />
          <span>{t('overview.partialData', { items: partialErrors.join('、') })}</span>
        </div>
      )}

      {isGroup ? (
        <>
          <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-primary-50 flex items-center justify-center text-primary-600">
                  <Store className="w-5 h-5" />
                </div>
                <div>
                  <div className="text-2xl font-semibold tabular-nums text-surface-ink dark:text-slate-100">{maisonWorkspaces.length}</div>
                  <div className="text-xs text-surface-muted">{t('menu.maisons')}</div>
                </div>
              </div>
            </div>
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-emerald-50 flex items-center justify-center text-status-success">
                  <Building2 className="w-5 h-5" />
                </div>
                <div>
                  <div className="text-2xl font-semibold tabular-nums text-surface-ink dark:text-slate-100">{workspace.brands?.length || 0}</div>
                  <div className="text-xs text-surface-muted">{t('workspace.brand')}</div>
                </div>
              </div>
            </div>
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-blue-50 flex items-center justify-center text-status-info">
                  <Boxes className="w-5 h-5" />
                </div>
                <div>
                  <div className="text-2xl font-semibold tabular-nums text-surface-ink dark:text-slate-100">{state.capabilities.length}</div>
                  <div className="text-xs text-surface-muted">{t('menu.platformCapabilities')}</div>
                </div>
              </div>
            </div>
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-amber-50 flex items-center justify-center text-status-warning">
                  <ShieldCheck className="w-5 h-5" />
                </div>
                <div>
                  <div className="text-2xl font-semibold tabular-nums text-surface-ink dark:text-slate-100">{groupLocked.length}</div>
                  <div className="text-xs text-surface-muted">{t('overview.groupConstraints')}</div>
                </div>
              </div>
            </div>
          </div>

          <div className="grid grid-cols-1 xl:grid-cols-3 gap-4">
            <section className={`${cardClass} xl:col-span-2`}>
              <div className="flex items-center justify-between gap-2 mb-4">
                <div>
                  <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('overview.maisonWorkspaces')}</h2>
                  <p className="text-xs text-surface-muted mt-0.5">{t('overview.maisonWorkspacesHint')}</p>
                </div>
                <button onClick={() => navigate('/workspace')} className={actionClass}>
                  {t('common.view')} <ArrowRight className="w-3.5 h-3.5" />
                </button>
              </div>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                {maisonWorkspaces.map((ws) => (
                  <div key={ws.id} className="rounded-lg border border-surface-border dark:border-slate-700 p-4 flex flex-col gap-3">
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <div className="text-sm font-semibold text-surface-ink dark:text-slate-100">{ws.name}</div>
                        <div className="text-xs text-surface-muted mt-0.5">{ws.tenantId}</div>
                      </div>
                      <span className="text-[10px] px-1.5 py-0.5 rounded bg-surface-page text-surface-muted">
                        {ws.brands?.map((b) => b.name).join(', ')}
                      </span>
                    </div>
                    <p className="text-xs text-surface-muted">{ws.description}</p>
                    <button
                      onClick={() => void setWorkspace(ws.id)}
                      className="self-start inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-primary-600 text-white text-xs font-medium hover:bg-primary-700"
                    >
                      {t('overview.enterMaison')} <ArrowRight className="w-3.5 h-3.5" />
                    </button>
                  </div>
                ))}
                {maisonWorkspaces.length === 0 && (
                  <p className="text-xs text-surface-muted">{t('workspace.noWorkspaces')}</p>
                )}
              </div>
            </section>

            <section className={cardClass}>
              <div className="flex items-center justify-between gap-2 mb-3">
                <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('overview.groupConstraints')}</h2>
                <button onClick={() => navigate('/capabilities')} className={actionClass}>
                  {t('common.view')} <ArrowRight className="w-3.5 h-3.5" />
                </button>
              </div>
              <p className="text-xs text-surface-muted mb-3">{t('overview.groupConstraintsHint')}</p>
              {loading && configItems.length === 0 ? (
                <p className="text-xs text-surface-muted">{t('common.loading')}</p>
              ) : groupLocked.length === 0 ? (
                <p className="text-xs text-surface-muted">{t('common.noData')}</p>
              ) : (
                <div className="space-y-2">
                  {groupLocked.slice(0, 6).map((item) => (
                    <div key={item.key} className="rounded-lg bg-surface-page dark:bg-slate-800 px-3 py-2">
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-mono text-[11px] text-surface-ink dark:text-slate-200 break-all">{item.key}</span>
                        <span className="text-[10px] text-surface-muted flex items-center gap-1 flex-shrink-0">
                          <CheckCircle2 className="w-3 h-3" /> {t('overview.locked')}
                        </span>
                      </div>
                      <div className="text-xs text-surface-muted mt-0.5 break-all">{item.value}</div>
                    </div>
                  ))}
                </div>
              )}
            </section>
          </div>

          <section className={cardClass}>
            <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100 mb-3">{t('overview.governanceShortcuts')}</h2>
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
              {[
                { to: '/capabilities', label: t('menu.platformCapabilities'), desc: t('overview.shortcutCapabilities'), icon: Boxes },
                { to: '/ic/landscape', label: t('menu.integrationHub'), desc: t('overview.shortcutIntegration'), icon: Plug },
                { to: '/sc/services', label: t('menu.administration'), desc: t('overview.shortcutAdministration'), icon: ShieldCheck },
                { to: '/workspace', label: t('menu.maisons'), desc: t('overview.shortcutMaisons'), icon: Building2 },
              ].map((item) => {
                const Icon = item.icon
                return (
                  <button
                    key={item.to}
                    onClick={() => navigate(item.to)}
                    className="text-left rounded-lg border border-surface-border dark:border-slate-700 p-4 hover:border-primary-300 hover:bg-surface-page/60 dark:hover:bg-slate-800/60 transition-colors"
                  >
                    <Icon className="w-4 h-4 text-primary-600 mb-2" />
                    <div className="text-sm font-medium text-surface-ink dark:text-slate-100">{item.label}</div>
                    <div className="text-xs text-surface-muted mt-1">{item.desc}</div>
                  </button>
                )
              })}
            </div>
          </section>
        </>
      ) : (
        <>
          <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-emerald-50 flex items-center justify-center text-status-success">
                  <FlaskConical className="w-5 h-5" />
                </div>
                <div className="min-w-0">
                  <div className="text-sm font-semibold text-surface-ink dark:text-slate-100 truncate">
                    {activeRelease?.releaseNo || t('policy.noActiveRelease')}
                  </div>
                  <div className="text-xs text-surface-muted mt-0.5">
                    {activeRelease
                      ? `${t('overview.activePolicy')} · ${t('policy.expiresAt')} ${formatDateTime(activeRelease.expiresAt)}`
                      : `${t('overview.policyReleases')}: ${releasesCount}`}
                  </div>
                </div>
              </div>
            </div>
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-blue-50 flex items-center justify-center text-status-info">
                  <Plug className="w-5 h-5" />
                </div>
                <div>
                  <div className="text-2xl font-semibold tabular-nums text-surface-ink dark:text-slate-100">
                    {healthyCount}<span className="text-sm font-normal text-surface-muted">/{landscape.length}</span>
                  </div>
                  <div className="text-xs text-surface-muted">{t('overview.healthyConnectors')} · {t('overview.simulatedCount', { count: simulatedCount })}</div>
                </div>
              </div>
            </div>
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-amber-50 flex items-center justify-center text-status-warning">
                  <Clock className="w-5 h-5" />
                </div>
                <div>
                  <div className="text-2xl font-semibold tabular-nums text-surface-ink dark:text-slate-100">{pendingCount}</div>
                  <div className="text-xs text-surface-muted">{t('overview.pendingConfirmations')}</div>
                </div>
              </div>
            </div>
            <div className={cardClass}>
              <div className="flex items-center gap-3">
                <div className="w-10 h-10 rounded-lg bg-indigo-50 flex items-center justify-center text-primary-600">
                  <Activity className="w-5 h-5" />
                </div>
                <div>
                  <div className="text-2xl font-semibold tabular-nums text-surface-ink dark:text-slate-100">
                    {channelStatus.filter((c) => c.status === 'active').length}/3
                  </div>
                  <div className="text-xs text-surface-muted">{t('overview.activeChannels')}</div>
                </div>
              </div>
            </div>
          </div>

          <div className="grid grid-cols-1 xl:grid-cols-3 gap-4">
            <section className={cardClass}>
              <div className="flex items-center justify-between gap-2 mb-3">
                <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('overview.channelCapabilities')}</h2>
                <button onClick={() => navigate('/workspace')} className={actionClass}>
                  {t('common.view')} <ArrowRight className="w-3.5 h-3.5" />
                </button>
              </div>
              {channelStatus.length === 0 ? (
                <p className="text-xs text-surface-muted">{t('common.noData')}</p>
              ) : (
                <div className="space-y-2">
                  {channelStatus.map((ch) => (
                    <div key={ch.channel} className="flex items-center justify-between rounded-lg bg-surface-page dark:bg-slate-800 px-3 py-2 text-xs">
                      <span className="capitalize font-medium text-surface-ink dark:text-slate-200">{t(`policy.channels.${ch.channel}`)}</span>
                      <span className={ch.status === 'active' ? 'text-status-success' : ch.status === 'restricted' ? 'text-status-warning' : 'text-surface-muted'}>
                        {t(`workspace.status_${ch.status}`)}
                      </span>
                    </div>
                  ))}
                </div>
              )}
            </section>

            <section className={cardClass}>
              <div className="flex items-center justify-between gap-2 mb-3">
                <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('overview.connectorHealth')}</h2>
                <button onClick={() => navigate('/ic/landscape')} className={actionClass}>
                  {t('common.view')} <ArrowRight className="w-3.5 h-3.5" />
                </button>
              </div>
              {issueConnectors.length === 0 ? (
                <div className="flex items-center gap-2 text-xs text-status-success">
                  <CheckCircle2 className="w-4 h-4" /> {t('overview.allConnectorsHealthy')}
                </div>
              ) : (
                <div className="space-y-2">
                  {issueConnectors.map((connector) => (
                    <div key={connector.connectorId || connector.id} className="flex items-center justify-between rounded-lg bg-amber-50 px-3 py-2 text-xs">
                      <span className="font-medium text-status-warning">{connector.name}</span>
                      <span className="text-status-warning">{t(`integration.${connector.status}`)}</span>
                    </div>
                  ))}
                </div>
              )}
              <p className="text-[11px] text-surface-muted mt-3">{t('overview.connectorHealthHint')}</p>
            </section>

            <section className={cardClass}>
              <div className="flex items-center justify-between gap-2 mb-3">
                <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('overview.pendingList')}</h2>
                <button onClick={() => navigate('/commerce')} className={actionClass}>
                  {t('common.view')} <ArrowRight className="w-3.5 h-3.5" />
                </button>
              </div>
              {pendingRequests.length === 0 ? (
                <p className="text-xs text-surface-muted">{t('common.noData')}</p>
              ) : (
                <div className="space-y-2">
                  {pendingRequests.slice(0, 4).map((req) => (
                    <div key={req.requestNo} className="rounded-lg bg-surface-page dark:bg-slate-800 px-3 py-2 text-xs">
                      <div className="flex items-center justify-between gap-2">
                        <span className="font-mono text-[11px] text-surface-ink dark:text-slate-200">{req.requestNo}</span>
                        <span className="text-[10px] text-status-warning">{req.status}</span>
                      </div>
                      <div className="text-surface-muted mt-0.5">{req.failureType} · {req.quoteNo || req.orderNo || '-'}</div>
                    </div>
                  ))}
                </div>
              )}
            </section>
          </div>

          <section className={cardClass}>
            <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100 mb-3">{t('overview.quickActions')}</h2>
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
              {[
                { to: '/commerce', label: t('menu.commerce'), desc: t('overview.shortcutCommerce'), icon: Store },
                { to: '/policy', label: t('menu.businessPolicies'), desc: t('overview.shortcutPolicy'), icon: FlaskConical },
                { to: '/ic/landscape', label: t('menu.integration'), desc: t('overview.shortcutIntegration'), icon: Plug },
                { to: '/trace', label: t('menu.operations'), desc: t('overview.shortcutOperations'), icon: Activity },
              ].map((item) => {
                const Icon = item.icon
                return (
                  <button
                    key={item.to}
                    onClick={() => navigate(item.to)}
                    className="text-left rounded-lg border border-surface-border dark:border-slate-700 p-4 hover:border-primary-300 hover:bg-surface-page/60 dark:hover:bg-slate-800/60 transition-colors"
                  >
                    <Icon className="w-4 h-4 text-primary-600 mb-2" />
                    <div className="text-sm font-medium text-surface-ink dark:text-slate-100">{item.label}</div>
                    <div className="text-xs text-surface-muted mt-1">{item.desc}</div>
                  </button>
                )
              })}
            </div>
          </section>
        </>
      )}
    </div>
  )
}
