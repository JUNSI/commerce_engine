import NativeSelect from '@/components/ui/NativeSelect'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, NavLink, useLocation } from 'react-router-dom'
import {
  Activity,
  Building2,
  Boxes,
  ChevronDown,
  Code2,
  FlaskConical,
  HelpCircle,
  LayoutDashboard,
  Package,
  PanelLeftClose,
  PanelLeftOpen,
  Plug,
  RefreshCw,
  Settings,
  ShieldCheck,
  ShoppingBag,
  Store,
  X,
} from 'lucide-react'
import { hasPermission, hasAnyPermission } from '@/services/permissions'
import { useRoles } from '@/hooks/useRoles'
import { useConsole } from '@/contexts/ConsoleContext'

interface MenuChild {
  to: string
  labelKey: string
  permission?: string
  permissions?: string[]
}

interface MenuItem {
  to: string
  labelKey: string
  icon: React.ElementType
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
  { to: '/dashboard', labelKey: 'menu.groupOverview', icon: LayoutDashboard },
  { to: '/maisons', labelKey: 'menu.maisons', icon: Building2, permission: 'dc:dashboard:view' },
  { to: '/capabilities', labelKey: 'menu.platformCapabilities', icon: Boxes, permission: 'dc:dashboard:view' },
  { to: '/ic/landscape', labelKey: 'menu.integrationHub', icon: Plug, permission: 'ic:adapter:view' },
  {
    to: '/dc/infra',
    labelKey: 'menu.platformOperations',
    icon: Activity,
    permissions: ['dc:infra:view', 'dc:dashboard:view'],
    children: [
      { to: '/dc/infra', labelKey: 'menu.infrastructure', permission: 'dc:infra:view' },
      { to: '/dc/services', labelKey: 'menu.businessServices', permission: 'dc:infra:view' },
    ],
  },
  {
    to: '/sc/services',
    labelKey: 'menu.administration',
    icon: Settings,
    permissions: ['sc:config:view', 'sc:audit:view', 'sc:role:view', 'sc:approval:view'],
    children: groupGovernanceChildren(),
  },
  {
    to: '/devportal/apis',
    labelKey: 'menu.devPortal',
    icon: Code2,
    permissions: ['dp:api:view'],
    children: devPortalChildren(),
  },
]

const MAISON_MENU: MenuItem[] = [
  { to: '/dashboard', labelKey: 'menu.maisonOverview', icon: LayoutDashboard },
  {
    to: '/commerce',
    labelKey: 'menu.commerce',
    icon: ShoppingBag,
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
  { to: '/workspace', labelKey: 'menu.channelsBoutiques', icon: Store, permission: 'dc:dashboard:view' },
  { to: '/policy', labelKey: 'menu.businessPolicies', icon: FlaskConical, permission: 'dc:dashboard:view' },
  { to: '/ic/landscape', labelKey: 'menu.integration', icon: Plug, permission: 'ic:adapter:view' },
  {
    to: '/trace',
    labelKey: 'menu.operations',
    icon: Activity,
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
    icon: ShieldCheck,
    permissions: ['sc:config:view', 'sc:audit:view', 'sc:role:view', 'sc:approval:view'],
    children: maisonGovernanceChildren(),
  },
  {
    to: '/devportal/apis',
    labelKey: 'menu.devPortal',
    icon: Code2,
    permissions: ['dp:api:view'],
    children: devPortalChildren(),
  },
]

const SA_MENU: MenuItem[] = [
  { to: '/commerce', labelKey: 'menu.salesWorkspace', icon: ShoppingBag, permission: 'oc:order:view' },
  { to: '/oc/orders', labelKey: 'menu.orderMgmt', icon: Package, permission: 'oc:order:view' },
]

function canAccess(item: { permission?: string; permissions?: string[] }, roles: string[]) {
  if (item.permissions?.length) return hasAnyPermission(roles, item.permissions)
  return !item.permission || hasPermission(roles, item.permission)
}

function simpleActive(path: string, to: string): boolean {
  return path === to || path.startsWith(to + '/')
}

function pathActive(path: string, to: string): boolean {
  if (to === '/dashboard') return path === '/dashboard' || path === '/'
  if (to === '/commerce') return path === '/commerce' || path.startsWith('/oc')
  if (to === '/ic/landscape') return path.startsWith('/ic')
  if (to === '/trace') return path === '/trace' || path === '/av' || path.startsWith('/av/')
  if (to === '/sc/services') return path === '/sc/services' || path === '/sc'
  return simpleActive(path, to)
}

function sectionId(to: string): string {
  return `nav-section-${to.replace(/[^a-z0-9]+/gi, '-').replace(/^-+|-+$/g, '') || 'root'}`
}

export default function SideNav({
  collapsed,
  mobileOpen,
  onMobileClose,
  onToggleCollapsed,
}: {
  collapsed: boolean
  mobileOpen: boolean
  onMobileClose: () => void
  onToggleCollapsed: () => void
}) {
  const { t } = useTranslation()
  const location = useLocation()
  const { state, setWorkspace } = useConsole()
  const roles = useRoles()
  const asideRef = useRef<HTMLElement>(null)
  const mobileCloseRef = useRef<HTMLButtonElement>(null)
  const drawerRef = useRef<HTMLElement>(null)
  const [openSections, setOpenSections] = useState<Record<string, boolean>>({})
  const [flyout, setFlyout] = useState<{ section: string; top: number } | null>(null)
  const [workspacePopover, setWorkspacePopover] = useState(false)

  const isSA = roles.includes('sa')
  const isGroup = state.currentWorkspace?.type === 'group'
  const workspace = state.currentWorkspace
  const rolesKey = roles.join('|')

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
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isSA, isGroup, rolesKey])

  useEffect(() => {
    setOpenSections((prev) => {
      let changed = false
      const next = { ...prev }
      for (const item of menuData) {
        if ((item.children || []).some((child) => pathActive(location.pathname, child.to))) {
          if (!next[item.to]) {
            next[item.to] = true
            changed = true
          }
        }
      }
      return changed ? next : prev
    })
    setFlyout(null)
    setWorkspacePopover(false)
  }, [location.pathname, location.search, menuData])

  useEffect(() => {
    if (!flyout && !workspacePopover) return
    const onMouseDown = (event: MouseEvent) => {
      if (asideRef.current && !asideRef.current.contains(event.target as Node)) {
        setFlyout(null)
        setWorkspacePopover(false)
      }
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        const active = flyout?.section || (workspacePopover ? 'workspace' : '')
        setFlyout(null)
        setWorkspacePopover(false)
        if (active) {
          const trigger = asideRef.current?.querySelector<HTMLElement>(
            active === 'workspace' ? '[data-workspace-trigger]' : `[data-menu-trigger="${active}"]`,
          )
          trigger?.focus()
        }
      }
    }
    document.addEventListener('mousedown', onMouseDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onMouseDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [flyout, workspacePopover])

  useEffect(() => {
    if (!mobileOpen) return
    const trigger = document.querySelector<HTMLElement>('[data-testid="mobile-menu-button"]')
    const previousOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    window.setTimeout(() => mobileCloseRef.current?.focus(), 0)
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault()
        onMobileClose()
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

  const activeFor = useCallback(
    (to: string) => (isSA ? simpleActive(location.pathname, to) : pathActive(location.pathname, to)),
    [isSA, location.pathname],
  )

  const childActiveFor = useCallback(
    (to: string) => simpleActive(location.pathname, to),
    [location.pathname],
  )

  const activeDescendant = useCallback(
    (item: MenuItem) => (item.children || []).some((child) => childActiveFor(child.to)),
    [childActiveFor],
  )

  const workspaceOptions = state.workspaces.map((ws) => (
    <option key={ws.id} value={ws.id} title={ws.name} className="bg-surface-card text-surface-ink">
      {ws.name}
    </option>
  ))

  const handleWorkspaceChange = (workspaceId: string, closeMobile = false) => {
    void setWorkspace(workspaceId)
    setWorkspacePopover(false)
    if (closeMobile) onMobileClose()
  }

  const leafClass = (active: boolean, compact: boolean) =>
    `relative flex w-full min-h-[40px] items-center gap-3 rounded-md text-sm font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-300 ${
      compact ? 'justify-center px-0' : 'px-3 py-2'
    } ${
      active
        ? 'bg-sidebar-active text-white before:absolute before:bottom-1.5 before:left-0 before:top-1.5 before:w-[3px] before:rounded-r before:bg-sidebar-gold'
        : 'text-sidebar-ink hover:bg-sidebar-hover hover:text-white'
    }`

  const childClass = (active: boolean) =>
    `relative flex min-h-[36px] items-center rounded-md px-3 py-1.5 text-[13px] transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-300 ${
      active
        ? 'bg-sidebar-active font-semibold text-white before:absolute before:bottom-1.5 before:left-0 before:top-1.5 before:w-[2px] before:rounded-r before:bg-sidebar-gold'
        : 'text-sidebar-ink/90 hover:bg-sidebar-hover hover:text-white'
    }`

  const renderDesktopItems = () =>
    menuData.map((item) => {
      const Icon = item.icon
      const children = item.children || []
      const active = activeFor(item.to) || activeDescendant(item)
      if (children.length === 0) {
        const label = t(item.labelKey)
        return (
          <NavLink
            key={item.to}
            to={item.to}
            aria-current={active ? 'page' : undefined}
            aria-label={collapsed ? label : undefined}
            title={collapsed ? label : undefined}
            className={leafClass(active, collapsed)}
          >
            <Icon className={`h-[18px] w-[18px] shrink-0 ${active ? 'text-sidebar-gold' : 'text-sidebar-muted'}`} aria-hidden="true" />
            {!collapsed && <span className="truncate">{label}</span>}
          </NavLink>
        )
      }
      const label = t(item.labelKey)
      const open = openSections[item.to] ?? activeDescendant(item)
      const isFlyoutOpen = flyout?.section === item.to
      return (
        <div key={`${item.to}-${item.labelKey}`} className="relative">
          <button
            type="button"
            data-menu-trigger={item.to}
            aria-haspopup={collapsed ? 'menu' : undefined}
            aria-expanded={collapsed ? isFlyoutOpen : open}
            aria-controls={collapsed ? undefined : sectionId(item.to)}
            aria-label={collapsed ? label : undefined}
            title={collapsed ? label : undefined}
            onClick={(event) => {
              if (collapsed) {
                if (isFlyoutOpen) {
                  setFlyout(null)
                } else {
                  const rect = event.currentTarget.getBoundingClientRect()
                  const top = Math.max(8, Math.min(rect.top, window.innerHeight - 320))
                  setFlyout({ section: item.to, top })
                }
                setWorkspacePopover(false)
              } else {
                setOpenSections((prev) => ({ ...prev, [item.to]: !(prev[item.to] ?? activeDescendant(item)) }))
              }
            }}
            className={`relative flex w-full min-h-[40px] items-center gap-3 rounded-md text-sm font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-300 ${
              collapsed ? 'justify-center px-0' : 'px-3 py-2'
            } ${active ? 'text-white' : 'text-sidebar-ink hover:bg-sidebar-hover hover:text-white'}`}
          >
            <Icon className={`h-[18px] w-[18px] shrink-0 ${active ? 'text-sidebar-gold' : 'text-sidebar-muted'}`} aria-hidden="true" />
            {!collapsed && (
              <>
                <span className="flex-1 truncate text-left">{label}</span>
                <ChevronDown className={`h-4 w-4 shrink-0 text-sidebar-muted transition-transform ${open ? 'rotate-180' : ''}`} aria-hidden="true" />
              </>
            )}
          </button>
          {!collapsed && open && (
            <div id={sectionId(item.to)} className="mt-0.5 space-y-0.5 pl-4">
              {children.map((child) => {
                const childActive = childActiveFor(child.to)
                return (
                  <NavLink
                    key={`${item.to}-${child.to}`}
                    to={child.to}
                    aria-current={childActive ? 'page' : undefined}
                    className={childClass(childActive)}
                  >
                    {t(child.labelKey)}
                  </NavLink>
                )
              })}
            </div>
          )}
          {collapsed && isFlyoutOpen && (
            <div
              role="menu"
              aria-label={t(item.labelKey)}
              style={{ top: flyout?.top ?? 8, left: 'calc(var(--sidenav-rail) + 8px)' }}
              className="fixed z-[70] w-60 rounded-md border border-surface-border bg-surface-card p-2 text-surface-ink shadow-lg"
            >
              <div className="px-2 pb-1.5 pt-1 text-xs font-semibold text-surface-muted">{t(item.labelKey)}</div>
              <div className="space-y-0.5">
                {children.map((child) => {
                  const childActive = childActiveFor(child.to)
                  return (
                    <NavLink
                      key={`${item.to}-${child.to}-flyout`}
                      to={child.to}
                      role="menuitem"
                      onClick={() => setFlyout(null)}
                      aria-current={childActive ? 'page' : undefined}
                      className={`flex min-h-[40px] items-center rounded-md px-3 py-2 text-sm transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info ${
                        childActive
                          ? 'bg-status-info-bg font-semibold text-status-info'
                          : 'text-surface-ink hover:bg-surface-subtle'
                      }`}
                    >
                      {t(child.labelKey)}
                    </NavLink>
                  )
                })}
              </div>
            </div>
          )}
        </div>
      )
    })

  const renderMobileItems = () =>
    menuData.map((item) => {
      const Icon = item.icon
      const children = item.children || []
      const active = activeFor(item.to) || activeDescendant(item)
      if (children.length === 0) {
        return (
          <NavLink
            key={item.to}
            to={item.to}
            onClick={onMobileClose}
            aria-current={active ? 'page' : undefined}
            className={`flex min-h-[44px] items-center gap-3 rounded-md px-3 py-2 text-sm font-medium ${
              active ? 'bg-sidebar-active text-white' : 'text-sidebar-ink hover:bg-sidebar-hover'
            }`}
          >
            <Icon className={`h-[18px] w-[18px] shrink-0 ${active ? 'text-sidebar-gold' : 'text-sidebar-muted'}`} aria-hidden="true" />
            <span>{t(item.labelKey)}</span>
          </NavLink>
        )
      }
      return (
        <div key={`${item.to}-${item.labelKey}`} className="space-y-0.5">
          <div
            className={`flex min-h-[44px] items-center gap-3 rounded-md px-3 py-2 text-sm font-semibold ${
              active ? 'text-white' : 'text-sidebar-ink'
            }`}
          >
            <Icon className={`h-[18px] w-[18px] shrink-0 ${active ? 'text-sidebar-gold' : 'text-sidebar-muted'}`} aria-hidden="true" />
            <span>{t(item.labelKey)}</span>
          </div>
          <div className="ml-4 space-y-0.5 border-l border-sidebar-border pl-3">
            {children.map((child) => {
              const childActive = childActiveFor(child.to)
              return (
                <NavLink
                  key={`${item.to}-${child.to}`}
                  to={child.to}
                  onClick={onMobileClose}
                  aria-current={childActive ? 'page' : undefined}
                  className={`flex min-h-[40px] items-center rounded-md px-3 py-2 text-sm ${
                    childActive
                      ? 'bg-sidebar-active font-semibold text-white'
                      : 'text-sidebar-ink/90 hover:bg-sidebar-hover hover:text-white'
                  }`}
                >
                  {t(child.labelKey)}
                </NavLink>
              )
            })}
          </div>
        </div>
      )
    })

  const supportLink = hasPermission(roles, 'dp:api:view') ? (
    <Link
      to="/devportal/apis"
      title={collapsed ? t('portal.getSupport') : undefined}
      aria-label={collapsed ? t('portal.getSupport') : undefined}
      className={`flex min-h-[40px] w-full items-center gap-3 rounded-md px-3 py-2 text-sm font-medium text-sidebar-ink transition-colors hover:bg-sidebar-hover hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-300 ${
        collapsed ? 'justify-center px-0' : ''
      }`}
    >
      <HelpCircle className="h-[18px] w-[18px] shrink-0 text-sidebar-muted" aria-hidden="true" />
      {!collapsed && <span>{t('portal.getSupport')}</span>}
    </Link>
  ) : null

  return (
    <>
      <aside
        ref={asideRef}
        data-testid="side-nav"
        className={`hidden lg:flex fixed inset-y-0 left-0 z-40 flex-col border-r border-sidebar-border bg-sidebar text-sidebar-ink transition-[width] duration-200 ease-in-out ${
          collapsed ? 'w-[var(--sidenav-rail)]' : 'w-[var(--sidenav-w)]'
        }`}
      >
        <div
          className={`flex h-[var(--topbar-h)] shrink-0 items-center border-b border-sidebar-border bg-sidebar-alt ${
            collapsed ? 'justify-center px-2' : 'gap-3 px-5'
          }`}
        >
          <Link
            to="/dashboard"
            aria-label={t('topbar.brandHome', { defaultValue: 'Commerce Engine home' })}
            className="flex min-h-[44px] min-w-0 items-center gap-3 rounded-md focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-300"
          >
            <span className="font-display text-[28px] font-semibold leading-none text-white" aria-hidden="true">R</span>
            {!collapsed && (
              <span className="flex min-w-0 flex-col leading-none">
                <span className="text-xs font-semibold uppercase tracking-[0.18em] text-sidebar-gold">Richemont</span>
                <span className="mt-1 whitespace-nowrap font-display text-[17px] font-semibold tracking-wide text-white">Commerce Engine</span>
              </span>
            )}
          </Link>
        </div>

        <div className={`shrink-0 border-b border-sidebar-border py-3 ${collapsed ? 'flex justify-center px-2' : 'px-3'}`}>
          <div className={collapsed ? 'relative' : ''}>
            <label
              htmlFor="workspace-switcher"
              className={`mb-1.5 block text-xs font-semibold uppercase tracking-[0.12em] text-sidebar-muted ${collapsed ? 'sr-only' : ''}`}
            >
              {t('workspace.selectWorkspace')}
            </label>
            <NativeSelect
              variant="sidebar"
              id="workspace-switcher"
              data-testid="workspace-switcher"
              aria-label={t('workspace.selectWorkspace')}
              aria-hidden={collapsed || undefined}
              tabIndex={collapsed ? -1 : undefined}
              value={state.workspaceId || ''}
              disabled={state.loadingWorkspace || state.workspaces.length === 0}
              onChange={(e) => handleWorkspaceChange(e.target.value)}
              title={workspace?.name || t('workspace.selectWorkspace')}
              className={
                collapsed
                  ? 'hidden'
                  : 'w-full min-h-[40px] truncate rounded-md border border-sidebar-border bg-sidebar-alt px-2.5 py-2 text-sm text-sidebar-ink transition-colors hover:border-sidebar-gold/60 focus:outline-none focus:ring-2 focus:ring-gold-300 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100'
              }
            >
              {state.workspaces.length === 0 && (
                <option value="" className="bg-surface-card text-surface-ink">{t('common.loading')}</option>
              )}
              {workspaceOptions}
            </NativeSelect>
            {collapsed && (
              <button
                type="button"
                data-workspace-trigger
                onClick={() => {
                  setWorkspacePopover((prev) => !prev)
                  setFlyout(null)
                }}
                aria-label={t('workspace.selectWorkspace')}
                aria-expanded={workspacePopover}
                title={workspace?.name || t('workspace.selectWorkspace')}
                className="inline-flex h-11 w-11 items-center justify-center rounded-md text-sidebar-ink transition-colors hover:bg-sidebar-hover focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-300"
              >
                {state.loadingWorkspace && state.workspaces.length > 0
                  ? <RefreshCw className="h-[18px] w-[18px] animate-spin text-sidebar-gold" aria-hidden="true" />
                  : <Building2 className="h-[18px] w-[18px] text-sidebar-gold" aria-hidden="true" />}
              </button>
            )}
            {collapsed && workspacePopover && (
              <div
                style={{ top: '72px', left: 'calc(var(--sidenav-rail) + 8px)' }}
                className="fixed z-[70] w-64 rounded-md border border-surface-border bg-surface-card p-3 text-surface-ink shadow-lg"
              >
                <label htmlFor="workspace-switcher-rail" className="mb-1.5 block text-xs font-medium text-surface-muted">
                  {t('workspace.selectWorkspace')}
                </label>
                <NativeSelect
                  variant="sidebar"
                  id="workspace-switcher-rail"
                  aria-label={t('workspace.selectWorkspace')}
                  value={state.workspaceId || ''}
                  disabled={state.loadingWorkspace || state.workspaces.length === 0}
                  onChange={(e) => handleWorkspaceChange(e.target.value)}
                  className="w-full min-h-[40px] rounded-md border border-surface-border bg-surface-card px-2.5 py-2 text-sm text-surface-ink focus:outline-none focus:ring-2 focus:ring-status-info"
                >
                  {workspaceOptions}
                </NativeSelect>
              </div>
            )}
            {!collapsed && workspace && (
              <div className="mt-2 flex items-center gap-2 text-xs text-sidebar-muted">
                <span className="truncate">{isGroup ? t('workspace.group') : t('workspace.maison')}</span>
                {workspace.synthetic && (
                  <>
                    <span aria-hidden="true">·</span>
                    <span className="text-sidebar-gold">{t('workspace.synthetic')}</span>
                  </>
                )}
                {state.loadingWorkspace && state.workspaces.length > 0 && (
                  <RefreshCw className="h-3.5 w-3.5 shrink-0 animate-spin text-sidebar-gold" aria-hidden="true" />
                )}
              </div>
            )}
          </div>
        </div>

        <nav aria-label={t('menu.navigation')} className="flex-1 space-y-1 overflow-y-auto px-2 py-3">
          {renderDesktopItems()}
        </nav>

        <div className={`shrink-0 space-y-1 border-t border-sidebar-border py-3 ${collapsed ? 'px-2' : 'px-3'}`}>
          {supportLink}
          <button
            type="button"
            onClick={onToggleCollapsed}
            aria-label={collapsed ? t('sidebar.expand') : t('sidebar.collapse')}
            title={collapsed ? t('sidebar.expand') : t('sidebar.collapse')}
            className={`flex min-h-[40px] w-full items-center gap-3 rounded-md px-3 py-2 text-sm font-medium text-sidebar-ink transition-colors hover:bg-sidebar-hover hover:text-white focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-300 ${
              collapsed ? 'justify-center px-0' : ''
            }`}
          >
            {collapsed
              ? <PanelLeftOpen className="h-[18px] w-[18px] shrink-0 text-sidebar-muted" aria-hidden="true" />
              : <PanelLeftClose className="h-[18px] w-[18px] shrink-0 text-sidebar-muted" aria-hidden="true" />}
            {!collapsed && <span className="flex-1 truncate text-left">{t('sidebar.collapse')}</span>}
            {!collapsed && (
              <span className="rounded border border-sidebar-border bg-sidebar-alt px-1.5 py-0.5 text-xs font-semibold tracking-wide text-sidebar-gold">
                {state.environment.toUpperCase()}
              </span>
            )}
          </button>
        </div>
      </aside>

      {mobileOpen && (
        <div className="lg:hidden">
          <div
            className="fixed inset-0 z-[60] bg-primary-900/60 backdrop-blur-[1px]"
            onClick={onMobileClose}
            aria-hidden="true"
          />
          <aside
            ref={drawerRef}
            className="fixed inset-y-0 left-0 z-[70] flex w-[min(300px,86vw)] flex-col bg-sidebar text-sidebar-ink shadow-xl"
            role="dialog"
            aria-modal="true"
            aria-label={t('portal.mobileNav', { defaultValue: 'Mobile navigation' })}
          >
            <div className="flex h-[var(--topbar-h)] shrink-0 items-center justify-between border-b border-sidebar-border bg-sidebar-alt px-4">
              <div className="flex items-center gap-2.5">
                <span className="font-display text-2xl font-semibold leading-none text-white" aria-hidden="true">R</span>
                <div className="leading-none">
                  <div className="text-xs font-semibold uppercase tracking-[0.18em] text-sidebar-gold">Richemont</div>
                  <div className="mt-1 font-display text-[16px] font-semibold text-white">Commerce Engine</div>
                </div>
              </div>
              <button
                ref={mobileCloseRef}
                type="button"
                onClick={onMobileClose}
                aria-label={t('common.close')}
                className="inline-flex h-11 w-11 items-center justify-center rounded-md text-white hover:bg-sidebar-hover focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-300"
              >
                <X className="h-5 w-5" aria-hidden="true" />
              </button>
            </div>
            <div className="shrink-0 border-b border-sidebar-border px-4 py-3">
              <label htmlFor="mobile-workspace-switcher" className="mb-1.5 block text-xs font-semibold uppercase tracking-[0.12em] text-sidebar-muted">
                {t('workspace.selectWorkspace')}
              </label>
              <NativeSelect
                variant="sidebar"
                id="mobile-workspace-switcher"
                aria-label={t('workspace.selectWorkspace')}
                value={state.workspaceId || ''}
                disabled={state.loadingWorkspace || state.workspaces.length === 0}
                onChange={(e) => handleWorkspaceChange(e.target.value, true)}
                className="w-full min-h-[44px] rounded-md border border-sidebar-border bg-sidebar-alt px-3 py-2 text-sm text-sidebar-ink focus:outline-none focus:ring-2 focus:ring-gold-300"
              >
                {workspaceOptions}
              </NativeSelect>
              {workspace?.id && (
                <div className="mt-2 flex items-center gap-2 text-xs text-sidebar-muted">
                  <span className="truncate">{workspace.name}</span>
                  {workspace.synthetic && <span className="text-sidebar-gold">{t('workspace.synthetic')}</span>}
                </div>
              )}
            </div>
            <nav aria-label={t('portal.mobileNav', { defaultValue: 'Mobile navigation' })} className="flex-1 space-y-1 overflow-y-auto px-3 py-3">
              {renderMobileItems()}
            </nav>
            {hasPermission(roles, 'dp:api:view') && (
              <div className="shrink-0 border-t border-sidebar-border px-3 py-3">
                <Link
                  to="/devportal/apis"
                  onClick={onMobileClose}
                  className="flex min-h-[44px] items-center gap-3 rounded-md px-3 py-2 text-sm font-medium text-sidebar-ink hover:bg-sidebar-hover"
                >
                  <HelpCircle className="h-[18px] w-[18px] shrink-0 text-sidebar-muted" aria-hidden="true" />
                  <span>{t('portal.getSupport')}</span>
                </Link>
              </div>
            )}
          </aside>
        </div>
      )}
    </>
  )
}
