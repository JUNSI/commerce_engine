import { useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import {
  Activity,
  ArrowRight,
  Boxes,
  Building2,
  CheckCircle2,
  ChevronRight,
  ClipboardCheck,
  Code2,
  FileText,
  FlaskConical,
  Heart,
  Lock,
  Package,
  Plug,
  Server,
  ShieldAlert,
  ShoppingBag,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'
import { useModuleAvailability, type ModuleKey } from '@/hooks/useModuleAvailability'
import { useRoles } from '@/hooks/useRoles'
import { useFavorites } from '@/hooks/useFavorites'
import { hasPermission } from '@/services/permissions'
import { getToken, parseToken } from '@/services/auth'
import {
  approvalApi,
  auditApi,
  careTicketApi,
  continuityApi,
  integrationApi,
  orderApi,
  policyReleaseApi,
  riskReviewApi,
  serviceRegistryApi,
} from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import { workspaceDescription } from '@/utils/workspace'
import { loadRecent, recentBucketKey } from '@/pages/trace/recentReferences'
import PortalPanel from '@/components/portal/PortalPanel'
import WorkspacePage from '@/pages/workspace/WorkspacePage'
import GlobalSearch from '@/components/GlobalSearch'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'

type PortalScope = 'maison' | 'group' | 'any'

interface QuickLinkDef {
  to: string
  titleKey: string
  descKey: string
  icon: React.ElementType
  permission: string
  coverClass: string
  scope: PortalScope
}

interface TopicDef {
  id: string
  to: string
  labelKey: string
  descKey: string
  icon: React.ElementType
  permission: string
  scope: PortalScope
  module?: ModuleKey
}

const QUICK_LINKS: QuickLinkDef[] = [
  { to: '/commerce?tab=sales', titleKey: 'menu.tradeSales', descKey: 'portal.quick.salesDesc', icon: ShoppingBag, permission: 'oc:order:view', coverClass: 'portal-cover-0', scope: 'maison' },
  { to: '/policy', titleKey: 'menu.businessPolicies', descKey: 'portal.quick.policyDesc', icon: FlaskConical, permission: 'dc:dashboard:view', coverClass: 'portal-cover-1', scope: 'maison' },
  { to: '/ic/landscape', titleKey: 'menu.integration', descKey: 'portal.quick.integrationDesc', icon: Plug, permission: 'ic:adapter:view', coverClass: 'portal-cover-2', scope: 'maison' },
  { to: '/commerce?tab=orders', titleKey: 'menu.tradeOrders', descKey: 'portal.quick.ordersDesc', icon: Package, permission: 'oc:order:view', coverClass: 'portal-cover-2', scope: 'maison' },
  { to: '/trace', titleKey: 'menu.trace', descKey: 'portal.quick.traceDesc', icon: Activity, permission: 'av:view', coverClass: 'portal-cover-0', scope: 'maison' },
  { to: '/sc/services', titleKey: 'menu.serviceRegistry', descKey: 'portal.quick.servicesDesc', icon: Server, permission: 'sc:config:view', coverClass: 'portal-cover-0', scope: 'group' },
  { to: '/ic/landscape', titleKey: 'menu.integrationHub', descKey: 'portal.quick.integrationDesc', icon: Plug, permission: 'ic:adapter:view', coverClass: 'portal-cover-1', scope: 'group' },
  { to: '/capabilities', titleKey: 'menu.platformCapabilities', descKey: 'portal.quick.capabilitiesDesc', icon: Boxes, permission: 'dc:dashboard:view', coverClass: 'portal-cover-2', scope: 'group' },
  { to: '/sc/audit', titleKey: 'menu.auditLogs', descKey: 'portal.quick.auditDesc', icon: FileText, permission: 'sc:audit:view', coverClass: 'portal-cover-0', scope: 'group' },
]

const TOPICS: TopicDef[] = [
  { id: 'orders', to: '/commerce?tab=orders', labelKey: 'menu.tradeOrders', descKey: 'portal.topics.ordersDesc', icon: Package, permission: 'oc:order:view', scope: 'maison' },
  { id: 'risk', to: '/commerce?tab=risk-review', labelKey: 'menu.riskReview', descKey: 'portal.topics.riskDesc', icon: ShieldAlert, permission: 'oc:order:view', scope: 'maison' },
  { id: 'trace', to: '/trace', labelKey: 'menu.trace', descKey: 'portal.topics.traceDesc', icon: Activity, permission: 'av:view', scope: 'maison' },
  { id: 'devportal', to: '/devportal/apis', labelKey: 'menu.apiCatalog', descKey: 'portal.topics.devportalDesc', icon: Code2, permission: 'dp:api:view', scope: 'any' },
  { id: 'sales', to: '/commerce?tab=sales', labelKey: 'menu.tradeSales', descKey: 'portal.topics.salesDesc', icon: ShoppingBag, permission: 'oc:order:view', scope: 'maison' },
  { id: 'services', to: '/sc/services', labelKey: 'menu.serviceRegistry', descKey: 'portal.topics.servicesDesc', icon: Server, permission: 'sc:config:view', scope: 'group' },
  { id: 'approvals', to: '/sc/approvals', labelKey: 'menu.approvalMgmt', descKey: 'portal.topics.approvalsDesc', icon: ClipboardCheck, permission: 'sc:approval:view', scope: 'group', module: 'approvals' },
  { id: 'audit', to: '/sc/audit', labelKey: 'menu.auditLogs', descKey: 'portal.topics.auditDesc', icon: FileText, permission: 'sc:audit:view', scope: 'group' },
  { id: 'permissions', to: '/sc/permissions', labelKey: 'menu.permissionMgmt', descKey: 'portal.topics.permissionsDesc', icon: Lock, permission: 'sc:role:view', scope: 'group' },
  { id: 'capabilities', to: '/capabilities', labelKey: 'menu.platformCapabilities', descKey: 'portal.topics.capabilitiesDesc', icon: Boxes, permission: 'dc:dashboard:view', scope: 'group' },
]

function pageRows(result: any): any[] {
  if (Array.isArray(result)) return result
  if (Array.isArray(result?.data)) return result.data
  if (Array.isArray(result?.content)) return result.content
  return []
}

function pageTotal(result: any): number {
  if (typeof result?.total === 'number') return result.total
  if (typeof result?.totalElements === 'number') return result.totalElements
  return pageRows(result).length
}

function connectorUnprobed(c: any): boolean {
  if (String(c?.status || '').toLowerCase() === 'disabled') return false
  return c?.probed !== true
}

export default function PortalHomePage() {
  const { t } = useTranslation()
  const { state, reloadWorkspace } = useConsole()
  const roles = useRoles()
  const workspace = state.currentWorkspace
  const isGroup = workspace?.type === 'group'
  const workspaceId = workspace?.id || 'none'
  const tenantId = workspace?.tenantId || ''
  const maisonId = workspace?.maisonId || workspace?.tenantId || ''
  const generation = state.generation
  const token = getToken()
  const payload = parseToken(token)
  const userId = payload?.sub || localStorage.getItem('user_id') || ''
  const displayName = userId || ''
  const can = (permission: string) => hasPermission(roles, permission)
  const moduleAvailability = useModuleAvailability()
  const isSa = roles.includes('sa')

  const { ids: favoriteIds, toggle: toggleFavorite, remove: removeFavorite, isFavorite } = useFavorites({
    tenantId,
    workspaceId,
    userId,
  })

  const landscapeQuery = useQuery({
    queryKey: ['portal', 'landscape', workspaceId, generation],
    queryFn: () => integrationApi.landscape(),
    enabled: Boolean(workspace && can('ic:adapter:view')),
    retry: false,
  })

  const policyQuery = useQuery({
    queryKey: ['portal', 'policy', tenantId, maisonId, generation],
    queryFn: () => policyReleaseApi.list(tenantId, maisonId),
    enabled: Boolean(workspace && !isGroup && can('policy:release:read') && tenantId && maisonId),
    retry: false,
  })

  const riskQuery = useQuery({
    queryKey: ['portal', 'risk', workspaceId, generation],
    queryFn: () => riskReviewApi.list({ page: 0, size: 1 }),
    enabled: Boolean(workspace && !isGroup && can('oc:order:view')),
    retry: false,
  })

  const continuityQuery = useQuery({
    queryKey: ['portal', 'continuity', workspaceId, generation],
    queryFn: () => continuityApi.list(),
    enabled: Boolean(workspace && !isGroup && can('oc:order:view')),
    retry: false,
  })

  const approvalsEnabled = !moduleAvailability.loading && moduleAvailability.isModuleEnabled('approvals')
  const approvalsQuery = useQuery({
    queryKey: ['portal', 'approvals', workspaceId, generation],
    queryFn: () => approvalApi.summary(),
    enabled: Boolean(workspace && can('sc:approval:view') && approvalsEnabled),
    retry: false,
  })

  const careQuery = useQuery({
    queryKey: ['portal', 'care', workspaceId, generation],
    queryFn: () => careTicketApi.list({ page: 0, size: 1 }),
    enabled: Boolean(workspace && !isGroup && can('oc:care:view')),
    retry: false,
  })

  const ordersQuery = useQuery({
    queryKey: ['portal', 'orders', workspaceId, generation],
    queryFn: () => orderApi.list({ page: 0, size: 5 }),
    enabled: Boolean(workspace && !isGroup && can('oc:order:view')),
    retry: false,
  })

  const servicesQuery = useQuery({
    queryKey: ['portal', 'services', workspaceId, generation],
    queryFn: () => serviceRegistryApi.summary(),
    enabled: Boolean(workspace && isGroup && can('sc:config:view')),
    retry: false,
  })

  const auditQuery = useQuery({
    queryKey: ['portal', 'audit', workspaceId, generation],
    queryFn: () => auditApi.list({ page: 0, size: 5 }),
    enabled: Boolean(workspace && isGroup && can('sc:audit:view')),
    retry: false,
  })

  const quickLinks = useMemo(
    () =>
      QUICK_LINKS.filter((item) => {
        if (item.scope !== 'any' && item.scope !== (isGroup ? 'group' : 'maison')) return false
        return can(item.permission)
      }).slice(0, 3),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [isGroup, roles],
  )

  const availableTopics = useMemo(
    () =>
      TOPICS.filter((item) => {
        if (!moduleAvailability.isModuleEnabled(item.module ?? null)) return false
        if (item.scope !== 'any' && item.scope !== (isGroup ? 'group' : 'maison')) return false
        return can(item.permission)
      }).slice(0, 4),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [isGroup, roles, moduleAvailability.isModuleEnabled],
  )

  const favoriteTopics = useMemo(
    () => {
      const all = TOPICS.filter((item) => item.scope === 'any' || item.scope === (isGroup ? 'group' : 'maison'))
        .filter((item) => moduleAvailability.isModuleEnabled(item.module ?? null))
        .filter((item) => can(item.permission))
      return all.filter((item) => favoriteIds.includes(item.id))
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [favoriteIds, isGroup, roles, moduleAvailability.isModuleEnabled],
  )

  const recentTraces = useMemo(() => {
    if (!workspace || isGroup) return []
    const key = recentBucketKey({ tenantId, workspaceId, userId })
    return loadRecent(key)
  }, [workspace, isGroup, tenantId, workspaceId, userId])

  if (!workspace) {
    if (state.loadingWorkspace) return <PageState state="loading" />
    if (state.workspaceError) {
      return (
        <div className="rounded-md border border-surface-border bg-surface-card p-4">
          <EmptyState variant="error" description={state.workspaceError} onRetry={() => void reloadWorkspace()} />
        </div>
      )
    }
    return (
      <div className="rounded-md border border-surface-border bg-surface-card p-4">
        <EmptyState
          variant="empty"
          title={t('workspace.noWorkspaces')}
          description={t('workspace.noWorkspacesHint', { defaultValue: 'Your account has no authorized workspaces. Contact an administrator.' })}
        />
      </div>
    )
  }

  const landscape = pageRows(landscapeQuery.data)
  const unprobedConnectors = landscape.filter(connectorUnprobed).length
  const degradedConnectors = landscape.filter((c: any) => ['degraded', 'unhealthy', 'DOWN'].includes(c?.status)).length
  const policyRows = Array.isArray(policyQuery.data) ? policyQuery.data : pageRows(policyQuery.data)
  const activeRelease = policyRows.find((r: any) => r?.status === 'ACTIVE') || null
  const riskTotal = pageTotal(riskQuery.data)
  const pendingConfirmations = pageRows(continuityQuery.data).filter((r: any) =>
    r?.status === 'PENDING_CONFIRMATION' && (!maisonId || !r?.maisonId || r.maisonId === maisonId),
  ).length
  const pendingApprovals = Number(approvalsQuery.data?.pendingTotal ?? 0)
  const careTotal = pageTotal(careQuery.data)
  const orderRows = pageRows(ordersQuery.data)
  const servicesTotal = Number(servicesQuery.data?.total ?? 0)
  const auditRows = pageRows(auditQuery.data)
  const maisonCount = state.workspaces.filter((w) => w.type === 'maison').length

  const welcomeTitle = displayName
    ? t('portal.welcome', { name: displayName })
    : t('portal.welcomeGuest')

  const taskRows = isGroup
    ? [
        { key: 'maisons', label: t('portal.tasks.maisons'), to: '/maisons', count: maisonCount, loading: false, error: false, retry: () => undefined, show: can('dc:dashboard:view') },
        { key: 'services', label: t('portal.tasks.services'), to: '/sc/services', count: servicesTotal, loading: servicesQuery.isLoading, error: servicesQuery.isError, retry: () => void servicesQuery.refetch(), show: can('sc:config:view') },
        { key: 'connectors', label: t('portal.tasks.unprobedConnectors'), to: '/ic/landscape', count: unprobedConnectors, loading: landscapeQuery.isLoading, error: landscapeQuery.isError, retry: () => void landscapeQuery.refetch(), show: can('ic:adapter:view') },
        { key: 'approvals', label: t('portal.tasks.pendingApprovals'), to: '/sc/approvals', count: pendingApprovals, loading: approvalsQuery.isLoading, error: approvalsQuery.isError, retry: () => void approvalsQuery.refetch(), show: can('sc:approval:view') && approvalsEnabled },
      ].filter((row) => row.show)
    : [
        { key: 'risk', label: t('portal.tasks.riskReview'), to: '/commerce?tab=risk-review', count: riskTotal, loading: riskQuery.isLoading, error: riskQuery.isError, retry: () => void riskQuery.refetch(), show: can('oc:order:view') },
        { key: 'continuity', label: t('portal.tasks.pendingRequests'), to: isSa ? '/commerce?tab=sales' : '/commerce?tab=continuity', count: pendingConfirmations, loading: continuityQuery.isLoading, error: continuityQuery.isError, retry: () => void continuityQuery.refetch(), show: can('oc:order:view') },
        { key: 'approvals', label: t('portal.tasks.pendingApprovals'), to: '/sc/approvals', count: pendingApprovals, loading: approvalsQuery.isLoading, error: approvalsQuery.isError, retry: () => void approvalsQuery.refetch(), show: can('sc:approval:view') && approvalsEnabled },
        { key: 'care', label: t('portal.tasks.careTickets'), to: '/commerce?tab=aftersales', count: careTotal, loading: careQuery.isLoading, error: careQuery.isError, retry: () => void careQuery.refetch(), show: can('oc:care:view') },
      ].filter((row) => row.show)

  const statusRows = [
    ...(!isGroup && can('policy:release:read')
      ? [{
          key: 'policy',
          label: t('portal.status.activePolicy'),
          to: can('dc:dashboard:view') ? '/policy' : undefined,
          loading: policyQuery.isLoading,
          error: policyQuery.isError,
          retry: () => void policyQuery.refetch(),
          value: activeRelease
            ? `${activeRelease.releaseNo} · ${formatDateTime(activeRelease.expiresAt)}`
            : t('portal.status.noActivePolicy'),
        }]
      : []),
    ...(can('ic:adapter:view')
      ? [{
          key: 'connectors',
          label: t('portal.status.connectors'),
          to: '/ic/landscape',
          loading: landscapeQuery.isLoading,
          error: landscapeQuery.isError,
          retry: () => void landscapeQuery.refetch(),
          value: t('portal.status.connectorsSummary', {
            total: landscape.length,
            unprobed: unprobedConnectors,
            degraded: degradedConnectors,
          }),
        }]
      : []),
    ...(isGroup && can('sc:config:view')
      ? [{
          key: 'services',
          label: t('portal.status.services'),
          to: '/sc/services',
          loading: servicesQuery.isLoading,
          error: servicesQuery.isError,
          retry: () => void servicesQuery.refetch(),
          value: String(servicesTotal),
        }]
      : []),
  ]

  const hasRecentMaison = orderRows.length > 0 || recentTraces.length > 0
  const recommendedLoading = ordersQuery.isLoading
  const recommendedError = ordersQuery.isError

  const localizeDescription = workspaceDescription(workspace, t)

  return (
    <div className="space-y-6">
      <section className="portal-hero relative overflow-hidden rounded-md border border-white/10 px-4 pb-12 pt-10 sm:px-6 sm:pb-14 sm:pt-11 lg:px-8 lg:pb-16 lg:pt-12">
        <div className="pointer-events-none absolute inset-0 portal-hero-grid opacity-40" aria-hidden="true" />
        <div className="pointer-events-none absolute -right-24 -top-24 h-72 w-72 rounded-full border border-gold-300/10" aria-hidden="true" />
        <div className="pointer-events-none absolute -left-16 bottom-0 h-56 w-56 rounded-full border border-gold-300/10" aria-hidden="true" />
        <svg
          className="pointer-events-none absolute inset-x-0 bottom-0 h-24 w-full opacity-[0.15] sm:h-32"
          viewBox="0 0 1440 180"
          preserveAspectRatio="none"
          aria-hidden="true"
        >
          <g fill="none" stroke="rgb(201 174 124)" strokeWidth="1.4">
            <path d="M0 180V132l62-46 62 46v48" />
            <path d="M132 180V112l74-54 74 54v68" />
            <path d="M294 180V126l58-44 58 44v54" />
            <path d="M426 180V104l82-58 82 58v76" />
            <path d="M608 180V120l68-48 68 48v60" />
            <path d="M760 180V110l76-54 76 54v70" />
            <path d="M928 180V124l64-46 64 46v56" />
            <path d="M1072 180V106l78-56 78 56v74" />
            <path d="M1240 180V128l58-44 58 44v52" />
            <path d="M1358 180V118l54-40 54 40v62" />
          </g>
          <g fill="rgb(231 219 197)">
            <rect x="52" y="142" width="6" height="9" />
            <rect x="70" y="142" width="6" height="9" />
            <rect x="194" y="132" width="6" height="9" />
            <rect x="214" y="132" width="6" height="9" />
            <rect x="500" y="128" width="6" height="9" />
            <rect x="522" y="128" width="6" height="9" />
            <rect x="836" y="134" width="6" height="9" />
            <rect x="1146" y="128" width="6" height="9" />
            <rect x="1168" y="128" width="6" height="9" />
          </g>
        </svg>

        <div className="relative mx-auto flex min-h-[220px] max-w-[1400px] flex-col items-center justify-center text-center text-white sm:min-h-[260px] lg:min-h-[288px]">
          <div className="mb-4 inline-flex flex-wrap items-center justify-center gap-2 rounded-full border border-white/20 bg-white/10 px-3 py-1.5 text-xs text-white/90 backdrop-blur-sm">
            <Building2 className="h-3.5 w-3.5 text-sidebar-gold" aria-hidden="true" />
            <span className="font-medium">{workspace.name}</span>
          </div>
          <h1 className="max-w-3xl font-display text-[24px] font-semibold leading-[1.3] tracking-normal text-white sm:text-[32px] lg:text-[36px] lg:leading-[1.25]">
            {welcomeTitle}
          </h1>
          {localizeDescription && (
            <p className="mt-2 max-w-2xl text-sm text-white/75">{localizeDescription}</p>
          )}
          <div className="mt-6 w-full max-w-[760px]">
            <GlobalSearch variant="hero" placeholder={t('portal.searchPlaceholder')} workspaceScope={isGroup ? 'group' : 'maison'} enableShortcut={false} />
          </div>
          {quickLinks.length > 0 && (
            <div className="mt-4 flex flex-wrap items-center justify-center gap-2">
              {quickLinks.map((item) => {
                const Icon = item.icon
                return (
                  <Link
                    key={`${item.to}-${item.titleKey}`}
                    to={item.to}
                    className="inline-flex min-h-[36px] items-center gap-1.5 rounded-full border border-white/20 bg-white/10 px-3.5 py-1.5 text-xs font-medium text-white/90 backdrop-blur-sm transition-colors hover:border-gold-300/70 hover:bg-white/15 hover:text-white"
                  >
                    <Icon className="h-3.5 w-3.5 text-sidebar-gold" aria-hidden="true" />
                    {t(item.titleKey)}
                  </Link>
                )
              })}
            </div>
          )}
        </div>
      </section>

      <div className="relative z-10 grid grid-cols-1 gap-6 xl:grid-cols-12">
        <div className="space-y-6 xl:col-span-8">
          <PortalPanel title={t('portal.sections.quickLinks')} bodyClassName="p-4 sm:p-5">
            {quickLinks.length === 0 ? (
              <EmptyState variant="empty" compact description={t('portal.quick.empty')} />
            ) : (
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
                {quickLinks.map((item, index) => {
                  const Icon = item.icon
                  return (
                    <Link
                      key={`${item.to}-${index}`}
                      to={item.to}
                      className={`group relative flex min-h-[156px] flex-col justify-between overflow-hidden rounded-md border border-white/10 p-5 text-white transition-colors hover:border-gold-300/60 focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-400 ${item.coverClass}`}
                    >
                      <span className="pointer-events-none absolute -right-8 -top-8 h-24 w-24 rounded-full border border-white/15" aria-hidden="true" />
                      <span className="pointer-events-none absolute -bottom-10 -left-6 h-24 w-24 rounded-full border border-gold-300/15" aria-hidden="true" />
                      <span className="relative flex items-start justify-between gap-2">
                        <span className="inline-flex h-10 w-10 items-center justify-center rounded-md border border-white/15 bg-white/10 text-sidebar-gold">
                          <Icon className="h-5 w-5" aria-hidden="true" />
                        </span>
                        <ArrowRight className="h-4 w-4 text-white/65 transition-transform group-hover:translate-x-0.5" aria-hidden="true" />
                      </span>
                      <span className="relative mt-4 block">
                        <span className="block font-sans text-[16px] font-semibold leading-snug tracking-normal text-white">{t(item.titleKey)}</span>
                        <span className="mt-1.5 block line-clamp-2 text-xs leading-relaxed text-white/75">{t(item.descKey)}</span>
                      </span>
                    </Link>
                  )
                })}
              </div>
            )}
          </PortalPanel>

          <PortalPanel title={t('portal.sections.popularTopics')}>
            {availableTopics.length === 0 ? (
              <EmptyState variant="empty" compact description={t('portal.topics.empty')} />
            ) : (
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                {availableTopics.map((item) => {
                  const Icon = item.icon
                  const fav = isFavorite(item.id)
                  const label = t(item.labelKey)
                  return (
                    <div
                      key={item.id}
                      className="group relative flex min-h-[142px] flex-col rounded-md border border-surface-border bg-surface-card transition-colors hover:border-gold-400/70 hover:bg-surface-subtle/30"
                    >
                      <button
                        type="button"
                        onClick={() => toggleFavorite(item.id)}
                        aria-label={fav ? t('portal.favorite.remove', { name: label }) : t('portal.favorite.add', { name: label })}
                        aria-pressed={fav}
                        className={`absolute right-2 top-2 z-10 inline-flex h-9 w-9 items-center justify-center rounded-md transition-colors ${
                          fav ? 'text-status-error hover:bg-status-error-bg' : 'text-surface-muted hover:bg-gold-50 hover:text-gold-700'
                        }`}
                      >
                        <Heart className={`h-4 w-4 ${fav ? 'fill-current' : ''}`} aria-hidden="true" />
                      </button>
                      <Link
                        to={item.to}
                        className="flex flex-1 flex-col items-center justify-center gap-2.5 px-3 pb-3 pt-8 text-center focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-gold-500 rounded-md"
                      >
                        <Icon className="h-9 w-9 text-status-info" strokeWidth={1.5} aria-hidden="true" />
                        <span className="text-sm font-semibold leading-snug text-surface-ink">{label}</span>
                        <span className="line-clamp-2 text-xs text-surface-muted">{t(item.descKey)}</span>
                      </Link>
                    </div>
                  )
                })}
              </div>
            )}
          </PortalPanel>

          <PortalPanel
            title={t('portal.sections.recommended')}
            action={
              !isGroup && can('oc:order:view') ? (
                <Link to="/commerce?tab=orders" className="inline-flex items-center gap-1 text-status-info hover:underline">
                  {t('common.view')} <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
                </Link>
              ) : undefined
            }
          >
            {isGroup ? (
              auditQuery.isLoading ? (
                <div className="space-y-2" role="status">
                  <div className="h-10 animate-pulse rounded bg-surface-subtle" />
                  <div className="h-10 animate-pulse rounded bg-surface-subtle" />
                </div>
              ) : auditQuery.isError ? (
                <div role="alert" className="text-xs text-status-error">
                  {apiErrorMessage(auditQuery.error, t, 'portal.recommended.auditLoadFailed')}
                  <button type="button" onClick={() => void auditQuery.refetch()} className="ml-2 underline">{t('common.retry')}</button>
                </div>
              ) : auditRows.length === 0 ? (
                <EmptyState
                  variant="empty"
                  compact
                  title={t('portal.recommended.noAuditTitle')}
                  description={t('portal.recommended.noAuditDesc')}
                />
              ) : (
                <ul className="divide-y divide-surface-border">
                  {auditRows.slice(0, 5).map((row: any, index: number) => (
                    <li key={row.id ?? index} className="flex flex-wrap items-center justify-between gap-2 py-2.5 text-sm first:pt-0 last:pb-0">
                      <div className="min-w-0">
                        <div className="font-medium text-surface-ink">
                          {row.action || row.entityType || '—'}
                          {row.entityId ? <span className="ml-1 font-mono text-xs text-surface-muted">#{row.entityId}</span> : null}
                        </div>
                        <div className="mt-0.5 text-xs text-surface-muted">
                          {[row.operator, formatDateTime(row.createdAt)].filter(Boolean).join(' · ')}
                        </div>
                      </div>
                      <Link to="/sc/audit" className="text-xs font-medium text-status-info hover:underline">
                        {t('common.view')}
                      </Link>
                    </li>
                  ))}
                </ul>
              )
            ) : recommendedLoading ? (
              <div className="space-y-2" role="status">
                <div className="h-10 animate-pulse rounded bg-surface-subtle" />
                <div className="h-10 animate-pulse rounded bg-surface-subtle" />
              </div>
            ) : recommendedError && recentTraces.length === 0 ? (
              <div role="alert" className="text-xs text-status-error">
                {apiErrorMessage(ordersQuery.error, t, 'portal.recommended.ordersLoadFailed')}
                <button type="button" onClick={() => void ordersQuery.refetch()} className="ml-2 underline">{t('common.retry')}</button>
              </div>
            ) : !hasRecentMaison ? (
              <div className="space-y-3">
                <EmptyState
                  variant="empty"
                  compact
                  title={t('portal.recommended.emptyTitle')}
                  description={t('portal.recommended.emptyDesc')}
                />
                <div className="flex flex-wrap justify-center gap-2">
                  {can('oc:order:view') && (
                    <Link to="/commerce" className="inline-flex min-h-[36px] items-center gap-1.5 rounded-md bg-primary-700 px-3 py-1.5 text-xs font-medium text-sidebar-ink hover:bg-primary-800">
                      <ShoppingBag className="h-3.5 w-3.5" aria-hidden="true" />
                      {t('menu.salesWorkspace')}
                    </Link>
                  )}
                  {can('av:view') && (
                    <Link to="/trace" className="inline-flex min-h-[36px] items-center gap-1.5 rounded-md border border-surface-border bg-surface-card px-3 py-1.5 text-xs font-medium text-surface-ink hover:bg-surface-subtle">
                      <Activity className="h-3.5 w-3.5" aria-hidden="true" />
                      {t('menu.trace')}
                    </Link>
                  )}
                </div>
              </div>
            ) : (
              <div className="space-y-4">
                {orderRows.length > 0 && (
                  <div>
                    <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-surface-muted">{t('portal.recommended.recentOrders')}</h3>
                    <ul className="divide-y divide-surface-border">
                      {orderRows.slice(0, 3).map((row: any, index: number) => (
                        <li key={row.id ?? row.orderNo ?? index}>
                          <Link
                            to={row.id ? `/oc/orders/${row.id}` : `/oc/orders?search=${encodeURIComponent(row.orderNo || '')}`}
                            className="flex items-center justify-between gap-3 rounded-md px-2 py-2.5 text-sm transition-colors hover:bg-surface-subtle"
                          >
                            <span className="flex min-w-0 items-center gap-2">
                              <ShoppingBag className="h-4 w-4 shrink-0 text-status-info" aria-hidden="true" />
                              <span className="min-w-0">
                                <span className="block truncate font-mono text-xs font-medium text-surface-ink">{row.orderNo || '—'}</span>
                                <span className="block text-xs text-surface-muted">{formatDateTime(row.createdAt)}</span>
                              </span>
                            </span>
                            <span className="flex shrink-0 items-center gap-2">
                              <span className="text-xs font-medium tabular-nums text-surface-ink">{formatMoney(row.totalAmount, row.currency || 'CNY')}</span>
                              <ChevronRight className="h-4 w-4 text-surface-muted" aria-hidden="true" />
                            </span>
                          </Link>
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
                {recentTraces.length > 0 && (
                  <div>
                    <h3 className="mb-2 text-xs font-semibold uppercase tracking-wide text-surface-muted">{t('portal.recommended.recentTraces')}</h3>
                    <div className="flex flex-wrap gap-2">
                      {recentTraces.slice(0, 4).map((ref) => (
                        <Link
                          key={ref}
                          to={`/trace?reference=${encodeURIComponent(ref)}`}
                          className="inline-flex min-h-[34px] items-center gap-1.5 rounded-full border border-surface-border bg-surface-page px-3 py-1.5 font-mono text-xs text-surface-ink transition-colors hover:border-gold-300 hover:bg-gold-50"
                        >
                          <Activity className="h-3.5 w-3.5 text-status-info" aria-hidden="true" />
                          {ref}
                        </Link>
                      ))}
                    </div>
                  </div>
                )}
              </div>
            )}
          </PortalPanel>
        </div>

        <div className="space-y-6 xl:col-span-4">
          <PortalPanel id="my-items" title={t('portal.sections.myItems')}>
            {taskRows.length === 0 ? (
              <EmptyState variant="empty" compact description={t('portal.tasks.empty')} />
            ) : (
              <ul className="divide-y divide-surface-border">
                {taskRows.map((row) => {
                  if (row.error) {
                    return (
                      <li key={row.key} className="flex items-center justify-between gap-2 py-3 first:pt-0 last:pb-0">
                        <Link to={row.to} className="text-sm text-surface-ink hover:underline">{row.label}</Link>
                        <span className="flex items-center gap-1.5">
                          <span className="text-sm text-surface-muted">—</span>
                          <button
                            type="button"
                            onClick={row.retry}
                            aria-label={`${t('common.retry')}: ${row.label}`}
                            className="inline-flex min-h-[32px] items-center rounded px-1.5 text-xs font-medium text-status-info hover:bg-gold-50 hover:underline"
                          >
                            {t('common.retry')}
                          </button>
                        </span>
                      </li>
                    )
                  }
                  return (
                    <li key={row.key}>
                      <Link
                        to={row.to}
                        className="-mx-2 flex items-center justify-between gap-2 rounded-md px-2 py-3.5 text-[15px] transition-colors hover:bg-surface-subtle first:pt-0 last:pb-0"
                      >
                        <span className="text-sm text-surface-ink">{row.label}</span>
                        <span className="flex items-center gap-2">
                          {row.loading ? (
                            <span className="inline-block h-4 w-8 animate-pulse rounded bg-surface-subtle" aria-hidden="true" />
                          ) : row.count === null || row.count === undefined ? (
                            <span className="text-sm text-surface-muted">—</span>
                          ) : (
                            <span className={`text-[15px] font-semibold tabular-nums ${row.count > 0 ? 'text-surface-ink' : 'text-surface-muted'}`}>{row.count}</span>
                          )}
                          <ChevronRight className="h-4 w-4 text-surface-muted" aria-hidden="true" />
                        </span>
                      </Link>
                    </li>
                  )
                })}
              </ul>
            )}
          </PortalPanel>

          <PortalPanel id="my-favourites" title={t('portal.sections.favorites')}>
            {favoriteTopics.length === 0 ? (
              <div className="flex flex-col items-center justify-center py-5 text-center" role="status">
                <Heart className="mb-3 h-9 w-9 text-surface-muted" aria-hidden="true" />
                <p className="text-sm font-medium text-surface-ink">{t('portal.favorites.emptyTitle')}</p>
                <p className="mt-1 text-xs text-surface-muted">{t('portal.favorites.emptyDesc')}</p>
              </div>
            ) : (
              <ul className="divide-y divide-surface-border">
                {favoriteTopics.map((item) => {
                  const Icon = item.icon
                  return (
                    <li key={item.id} className="flex items-center justify-between gap-2 py-1 first:pt-0 last:pb-0">
                      <Link to={item.to} className="flex flex-1 items-center gap-2.5 rounded-md px-2 py-2 text-sm text-surface-ink hover:bg-surface-subtle">
                        <Icon className="h-4 w-4 text-status-info" aria-hidden="true" />
                        <span>{t(item.labelKey)}</span>
                      </Link>
                      <button
                        type="button"
                        onClick={() => removeFavorite(item.id)}
                        aria-label={t('portal.favorite.remove', { name: t(item.labelKey) })}
                        className="inline-flex h-9 w-9 items-center justify-center rounded-full text-status-error hover:bg-status-error-bg"
                      >
                        <Heart className="h-4 w-4 fill-current" aria-hidden="true" />
                      </button>
                    </li>
                  )
                })}
              </ul>
            )}
          </PortalPanel>

          <PortalPanel title={t('portal.sections.platformStatus')}>
            {statusRows.length === 0 ? (
              <EmptyState variant="empty" compact description={t('portal.status.empty')} />
            ) : (
              <ul className="space-y-3">
                {statusRows.map((row) => (
                  <li key={row.key} className="flex items-start justify-between gap-3 text-sm">
                    <span className="shrink-0 text-surface-muted">{row.label}</span>
                    <span className="min-w-0 text-right">
                      {row.loading ? (
                        <span className="inline-block h-4 w-24 animate-pulse rounded bg-surface-subtle" aria-hidden="true" />
                      ) : row.error ? (
                        <span className="inline-flex items-center justify-end gap-1.5">
                          <span className="text-status-error">—</span>
                          <button
                            type="button"
                            onClick={row.retry}
                            aria-label={`${t('common.retry')}: ${row.label}`}
                            className="inline-flex min-h-[32px] items-center rounded px-1.5 text-xs font-medium text-status-info hover:underline"
                          >
                            {t('common.retry')}
                          </button>
                        </span>
                      ) : row.to ? (
                        <Link to={row.to} className="font-medium text-surface-ink hover:text-status-info hover:underline break-words">
                          {row.value}
                        </Link>
                      ) : (
                        <span className="font-medium text-surface-ink break-words">{row.value}</span>
                      )}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </PortalPanel>

          {isGroup && (
            <PortalPanel
              title={t('overview.groupConstraints')}
              action={
                can('dc:dashboard:view') ? (
                  <Link to="/capabilities" className="inline-flex items-center gap-1 text-status-info hover:underline">
                    {t('common.view')} <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
                  </Link>
                ) : undefined
              }
            >
              <p className="text-xs leading-relaxed text-surface-secondary">{t('overview.groupConstraintsHint')}</p>
              <div className="mt-3 flex items-center gap-1.5 text-xs text-surface-muted">
                <CheckCircle2 className="h-3.5 w-3.5 text-status-success" aria-hidden="true" />
                <span>{workspace.name}</span>
              </div>
            </PortalPanel>
          )}
        </div>
      </div>

      {!isGroup && can('dc:dashboard:view') && (
        <PortalPanel
          id="workspace"
          title={t('menu.channelsBoutiques')}
          description={t('portal.channelsDesc')}
          bodyClassName="p-0"
        >
          <WorkspacePage section="overview" embedded />
        </PortalPanel>
      )}
    </div>
  )
}
