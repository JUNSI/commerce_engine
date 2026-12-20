import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, NavLink, useLocation } from 'react-router-dom'
import { ChevronDown, HelpCircle, RefreshCw, X } from 'lucide-react'
import { hasPermission, hasAnyPermission } from '@/services/permissions'
import { useRoles } from '@/hooks/useRoles'
import { useConsole } from '@/contexts/ConsoleContext'
import GlobalSearch from '@/components/GlobalSearch'

interface MenuChild {
  to: string
  labelKey: string
  permission?: string
  permissions?: string[]
}

interface MenuItem {
  to: string
  labelKey: string
  permission?: string
  permissions?: string[]
  children?: MenuChild[]
}

function maisonGovernanceChildren(): MenuChild[] {
  return [
    { to: '/sc/approvals', labelKey: 'menu.approvalMgmt', permission: 'sc:approval:view' },
    { to: '/sc/audit', labelKey: 'menu.auditLogs', permission: 'sc:audit:view' },
    { to: '/sc/configmgmt', labelKey: 'menu.configMgmt', permission: 'sc:config:view' },
    { to: '/sc/referentials', labelKey: 'menu.referentialMgmt', permission: 'sc:config:view' },
  ]
}

function groupGovernanceChildren(): MenuChild[] {
  return [
    { to: '/sc/services', labelKey: 'menu.serviceRegistry', permission: 'sc:config:view' },
    { to: '/sc/saga-management', labelKey: 'menu.sagaManagement', permission: 'sc:config:view' },
    { to: '/sc/configmgmt', labelKey: 'menu.configMgmt', permission: 'sc:config:view' },
    { to: '/sc/compliance', labelKey: 'menu.complianceRules', permission: 'sc:config:view' },
    { to: '/sc/referentials', labelKey: 'menu.referentialMgmt', permission: 'sc:config:view' },
    { to: '/sc/audit', labelKey: 'menu.auditLogs', permission: 'sc:audit:view' },
    { to: '/sc/approvals', labelKey: 'menu.approvalMgmt', permission: 'sc:approval:view' },
    { to: '/sc/permissions', labelKey: 'menu.permissionMgmt', permission: 'sc:role:view' },
  ]
}

function devPortalChildren(): MenuChild[] {
  return [
    { to: '/devportal/apis', labelKey: 'menu.apiCatalog', permission: 'dp:api:view' },
    { to: '/devportal/playground', labelKey: 'menu.playground', permission: 'dp:api:playground' },
    { to: '/devportal/events', labelKey: 'menu.events', permission: 'dp:api:view' },
    { to: '/devportal/grpc', labelKey: 'menu.grpc', permission: 'dp:api:view' },
  ]
}

const GROUP_MENU: MenuItem[] = [
  { to: '/dashboard', labelKey: 'menu.groupOverview' },
  { to: '/maisons', labelKey: 'menu.maisons', permission: 'dc:dashboard:view' },
  { to: '/capabilities', labelKey: 'menu.platformCapabilities', permission: 'dc:dashboard:view' },
  { to: '/ic/landscape', labelKey: 'menu.integrationHub', permission: 'ic:adapter:view' },
  {
    to: '/dc/infra',
    labelKey: 'menu.platformOperations',
    permissions: ['dc:infra:view', 'dc:dashboard:view'],
    children: [
      { to: '/dc/infra', labelKey: 'menu.infrastructure', permission: 'dc:infra:view' },
      { to: '/dc/services', labelKey: 'menu.businessServices', permission: 'dc:infra:view' },
    ],
  },
  {
    to: '/sc/services',
    labelKey: 'menu.administration',
    permissions: ['sc:config:view', 'sc:audit:view', 'sc:role:view', 'sc:approval:view'],
    children: groupGovernanceChildren(),
  },
  {
    to: '/devportal/apis',
    labelKey: 'menu.devPortal',
    permissions: ['dp:api:view'],
    children: devPortalChildren(),
  },
]

const MAISON_MENU: MenuItem[] = [
  { to: '/dashboard', labelKey: 'menu.maisonOverview' },
  {
    to: '/commerce',
    labelKey: 'menu.commerce',
    permission: 'oc:order:view',
    children: [
      { to: '/commerce', labelKey: 'menu.salesWorkspace', permission: 'oc:order:view' },
      { to: '/oc/orders', labelKey: 'menu.orderMgmt', permission: 'oc:order:view' },
      { to: '/oc/products', labelKey: 'menu.productMgmt', permission: 'oc:order:view' },
      { to: '/oc/customers', labelKey: 'menu.customerMgmt', permission: 'oc:customer:view' },
      { to: '/oc/campaigns', labelKey: 'menu.campaignMgmt', permission: 'oc:order:view' },
      { to: '/oc/aftersales', labelKey: 'menu.afterSalesMgmt', permission: 'oc:care:view' },
      { to: '/oc/stores', labelKey: 'menu.storeMgmt', permission: 'oc:order:view' },
      { to: '/oc/payments', labelKey: 'menu.paymentMgmt', permission: 'oc:payment:view' },
      { to: '/oc/risk-review', labelKey: 'menu.riskReview', permission: 'oc:order:view' },
    ],
  },
  { to: '/workspace', labelKey: 'menu.channelsBoutiques', permission: 'dc:dashboard:view' },
  { to: '/policy', labelKey: 'menu.businessPolicies', permission: 'dc:dashboard:view' },
  { to: '/ic/landscape', labelKey: 'menu.integration', permission: 'ic:adapter:view' },
  {
    to: '/trace',
    labelKey: 'menu.operations',
    permission: 'av:view',
    children: [
      { to: '/trace', labelKey: 'menu.trace', permission: 'av:view' },
      { to: '/av/waterfall', labelKey: 'menu.avWaterfall', permission: 'av:view' },
      { to: '/av/replay', labelKey: 'menu.avReplay', permission: 'av:view' },
      { to: '/av/reconciliation', labelKey: 'menu.avReconciliation', permission: 'av:view' },
      { to: '/av/graph', labelKey: 'menu.avGraph', permission: 'av:view' },
      { to: '/av/adapters', labelKey: 'menu.avAdapters', permission: 'av:view' },
      { to: '/av/mttr', labelKey: 'menu.avMttr', permission: 'av:view' },
    ],
  },
  {
    to: '/sc/approvals',
    labelKey: 'menu.governance',
    permissions: ['sc:config:view', 'sc:audit:view', 'sc:role:view', 'sc:approval:view'],
    children: maisonGovernanceChildren(),
  },
  {
    to: '/devportal/apis',
    labelKey: 'menu.devPortal',
    permissions: ['dp:api:view'],
    children: devPortalChildren(),
  },
]

const SA_MENU: MenuItem[] = [
  { to: '/commerce', labelKey: 'menu.salesWorkspace', permission: 'oc:order:view' },
  { to: '/oc/orders', labelKey: 'menu.orderMgmt', permission: 'oc:order:view' },
]

function canAccess(item: { permission?: string; permissions?: string[] }, roles: string[]) {
  if (item.permissions?.length) return hasAnyPermission(roles, item.permissions)
  return !item.permission || hasPermission(roles, item.permission)
}

function pathActive(path: string, to: string): boolean {
  if (to === '/dashboard') return path === '/dashboard' || path === '/'
  if (to === '/commerce') return path === '/commerce' || path.startsWith('/oc')
  if (to === '/ic/landscape') return path.startsWith('/ic')
  if (to === '/trace') return path === '/trace' || path === '/av' || path.startsWith('/av/')
  if (to === '/sc/services') return path === '/sc/services' || path === '/sc'
  return path === to || path.startsWith(to + '/')
}

export default function PortalNav({
  mobileOpen = false,
  onMobileClose,
}: {
  mobileOpen?: boolean
  onMobileClose?: () => void
}) {
  const { t } = useTranslation()
  const location = useLocation()
  const { state, setWorkspace } = useConsole()
  const roles = useRoles()
  const navRef = useRef<HTMLElement>(null)
  const mobileCloseRef = useRef<HTMLButtonElement>(null)
  const drawerRef = useRef<HTMLElement>(null)
  const [openMenu, setOpenMenu] = useState<string | null>(null)

  const isSA = roles.includes('sa')
  const isGroup = state.currentWorkspace?.type === 'group'
  const workspace = state.currentWorkspace

  const menuData: MenuItem[] = useMemo(() => {
    if (!roles.length) return []
    const source = isSA ? SA_MENU : isGroup ? GROUP_MENU : MAISON_MENU
    return source
      .filter((item) => canAccess(item, roles))
      .map((item) => {
        if (!item.children) return item
        const children = item.children.filter((child) => canAccess(child, roles))
        return { ...item, children: children.length > 0 ? children : undefined }
      })
  }, [isSA, isGroup, roles])

  useEffect(() => {
    setOpenMenu(null)
  }, [location.pathname, location.search])

  useEffect(() => {
    if (!openMenu) return
    const onMouseDown = (event: MouseEvent) => {
      if (navRef.current && !navRef.current.contains(event.target as Node)) setOpenMenu(null)
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpenMenu(null)
        const trigger = navRef.current?.querySelector<HTMLElement>(`[data-menu-trigger="${openMenu}"]`)
        trigger?.focus()
      }
    }
    document.addEventListener('mousedown', onMouseDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onMouseDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [openMenu])

  useEffect(() => {
    if (!mobileOpen) return
    const trigger = document.querySelector<HTMLElement>('[data-testid="mobile-menu-button"]')
    const previousOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    window.setTimeout(() => mobileCloseRef.current?.focus(), 0)
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault()
        onMobileClose?.()
        return
      }
      if (event.key !== 'Tab') return
      const drawer = drawerRef.current
      if (!drawer) return
      const focusable = Array.from(
        drawer.querySelectorAll<HTMLElement>(
          'a[href], button:not([disabled]), select:not([disabled]), input:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
        ),
      ).filter((el) => el.offsetParent !== null)
      if (focusable.length === 0) return
      const first = focusable[0]
      const last = focusable[focusable.length - 1]
      const active = document.activeElement as HTMLElement | null
      if (event.shiftKey) {
        if (active === first || !drawer.contains(active)) {
          event.preventDefault()
          last.focus()
        }
      } else if (active === last || !drawer.contains(active)) {
        event.preventDefault()
        first.focus()
      }
    }
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.body.style.overflow = previousOverflow
      document.removeEventListener('keydown', onKeyDown)
      if (trigger?.isConnected) trigger.focus()
    }
  }, [mobileOpen, onMobileClose])

  const activeDescendant = useCallback((item: MenuItem) => {
    return (item.children || []).some((child) => pathActive(location.pathname, child.to))
  }, [location.pathname])

  const itemClass = (active: boolean) =>
    `relative flex h-full items-center gap-1 whitespace-nowrap px-2.5 text-sm font-medium transition-colors ${
      active
        ? 'text-status-info after:absolute after:inset-x-2.5 after:bottom-0 after:h-0.5 after:rounded-full after:bg-gold-500'
        : 'text-surface-secondary hover:text-status-info'
    }`

  return (
    <>
      <nav
        ref={navRef}
        aria-label={t('menu.navigation')}
        className="hidden lg:block fixed left-0 right-0 top-[var(--topbar-h)] z-30 h-[var(--subnav-h)] border-b border-surface-border bg-surface-card shadow-xs"
        style={{ top: 'var(--topbar-h)', height: 'var(--subnav-h)' }}
      >
        <div className="mx-auto flex h-full max-w-[1400px] items-center gap-3 px-4 sm:px-6 lg:px-8">
          <div className="flex min-w-0 flex-1 items-center gap-0.5 overflow-x-auto h-full no-scrollbar">
            {menuData.map((item) => {
              const active = pathActive(location.pathname, item.to) || activeDescendant(item)
              const children = item.children || []
              if (children.length === 0) {
                return (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    aria-current={active ? 'page' : undefined}
                    className={itemClass(active)}
                  >
                    {t(item.labelKey)}
                  </NavLink>
                )
              }
              const open = openMenu === item.to
              return (
                <div key={item.to} className="relative h-full">
                  <button
                    type="button"
                    data-menu-trigger={item.to}
                    aria-haspopup="menu"
                    aria-expanded={open}
                    onClick={() => setOpenMenu((prev) => (prev === item.to ? null : item.to))}
                    className={itemClass(active)}
                  >
                    {t(item.labelKey)}
                    <ChevronDown className={`h-3.5 w-3.5 transition-transform ${open ? 'rotate-180' : ''}`} aria-hidden="true" />
                  </button>
                  {open && (
                    <div
                      role="menu"
                      aria-label={t(item.labelKey)}
                      className="absolute left-0 top-full z-50 min-w-[220px] rounded-b-lg border border-t-0 border-surface-border bg-surface-card p-1.5 shadow-lg"
                    >
                      {children.map((child) => {
                        const childActive = pathActive(location.pathname, child.to)
                        return (
                          <NavLink
                            key={child.to}
                            to={child.to}
                            role="menuitem"
                            onClick={() => setOpenMenu(null)}
                            className={`flex min-h-[40px] items-center rounded-md px-3 py-2 text-sm transition-colors ${
                              childActive
                                ? 'bg-status-info-bg font-medium text-status-info'
                                : 'text-surface-ink hover:bg-surface-subtle'
                            }`}
                          >
                            {t(child.labelKey)}
                          </NavLink>
                        )
                      })}
                    </div>
                  )}
                </div>
              )
            })}
          </div>
          <div className="flex shrink-0 items-center gap-2">
            <GlobalSearch variant="nav" workspaceScope={isGroup ? 'group' : 'maison'} />
            {hasPermission(roles, 'dp:api:view') && (
              <Link
                to="/devportal/apis"
                className="hidden xl:inline-flex min-h-[36px] items-center gap-1.5 whitespace-nowrap rounded-md px-2.5 py-1.5 text-sm font-medium text-status-info transition-colors hover:bg-gold-50"
              >
                <HelpCircle className="h-4 w-4" aria-hidden="true" />
                {t('portal.getSupport', { defaultValue: 'Get support' })}
              </Link>
            )}
          </div>
        </div>
      </nav>

      {mobileOpen && (
        <div className="lg:hidden">
          <div
            className="fixed inset-0 z-[60] bg-primary-900/60 backdrop-blur-[1px]"
            onClick={onMobileClose}
            aria-hidden="true"
          />
          <aside
            ref={drawerRef}
            className="fixed inset-y-0 left-0 z-[70] flex w-[min(320px,88vw)] flex-col bg-surface-card shadow-xl"
            role="dialog"
            aria-modal="true"
            aria-label={t('portal.mobileNav', { defaultValue: 'Mobile navigation' })}
          >
            <div className="flex h-14 items-center justify-between border-b border-surface-border bg-primary-700 px-4 text-white">
              <div className="flex items-center gap-2">
                <span className="font-display text-2xl font-semibold leading-none">R</span>
                <div className="leading-none">
                  <div className="text-xs font-semibold uppercase tracking-[0.18em] text-sidebar-gold">Richemont</div>
                  <div className="mt-0.5 font-display text-base font-semibold">Commerce Engine</div>
                </div>
              </div>
              <button
                ref={mobileCloseRef}
                type="button"
                onClick={onMobileClose}
                aria-label={t('common.close')}
                className="inline-flex h-11 w-11 items-center justify-center rounded-md text-white hover:bg-white/10"
              >
                <X className="h-5 w-5" aria-hidden="true" />
              </button>
            </div>
            <div className="border-b border-surface-border px-4 py-3">
              <label htmlFor="mobile-workspace-switcher" className="mb-1.5 block text-xs font-medium text-surface-muted">
                {t('workspace.selectWorkspace')}
              </label>
              <select
                id="mobile-workspace-switcher"
                aria-label={t('workspace.selectWorkspace')}
                value={state.workspaceId || ''}
                disabled={state.loadingWorkspace || state.workspaces.length === 0}
                onChange={(e) => {
                  void setWorkspace(e.target.value)
                  onMobileClose?.()
                }}
                className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink focus:outline-none focus:ring-2 focus:ring-gold-600/70"
              >
                {state.workspaces.map((ws) => (
                  <option key={ws.id} value={ws.id}>{ws.name}</option>
                ))}
              </select>
              {workspace?.id && (
                <div className="mt-2 flex items-center gap-2 text-xs text-surface-muted">
                  <span>{workspace.id}</span>
                  {state.loadingWorkspace && <RefreshCw className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />}
                </div>
              )}
            </div>
            <nav aria-label={t('portal.mobileNav', { defaultValue: 'Mobile navigation' })} className="flex-1 overflow-y-auto px-3 py-4">
              <div className="space-y-1">
                {menuData.map((item) => {
                  const active = pathActive(location.pathname, item.to) || activeDescendant(item)
                  const children = item.children || []
                  if (children.length === 0) {
                    return (
                      <NavLink
                        key={item.to}
                        to={item.to}
                        onClick={onMobileClose}
                        aria-current={active ? 'page' : undefined}
                        className={`flex min-h-[44px] items-center rounded-md px-3 py-2 text-sm font-medium ${
                          active ? 'bg-status-info-bg text-status-info' : 'text-surface-ink hover:bg-surface-subtle'
                        }`}
                      >
                        {t(item.labelKey)}
                      </NavLink>
                    )
                  }
                  return (
                    <div key={item.to} className="space-y-0.5">
                      <div className={`flex min-h-[44px] items-center rounded-md px-3 py-2 text-sm font-semibold ${active ? 'text-status-info' : 'text-surface-ink'}`}>
                        {t(item.labelKey)}
                      </div>
                      <div className="ml-3 space-y-0.5 border-l border-surface-border pl-3">
                        {children.map((child) => {
                          const childActive = pathActive(location.pathname, child.to)
                          return (
                            <NavLink
                              key={child.to}
                              to={child.to}
                              onClick={onMobileClose}
                              className={`flex min-h-[40px] items-center rounded-md px-3 py-2 text-sm ${
                                childActive ? 'bg-status-info-bg font-medium text-status-info' : 'text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
                              }`}
                            >
                              {t(child.labelKey)}
                            </NavLink>
                          )
                        })}
                      </div>
                    </div>
                  )
                })}
              </div>
            </nav>
          </aside>
        </div>
      )}
    </>
  )
}
