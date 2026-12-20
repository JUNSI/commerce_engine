import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { NavLink, useLocation } from 'react-router-dom'
import { hasPermission, hasAnyPermission } from '@/services/permissions'
import { useRoles } from '@/hooks/useRoles'
import {
  LayoutDashboard,
  ShoppingBag,
  Boxes,
  Settings,
  Activity,
  Building2,
  Plug,
  Store,
  Server,
  ShieldCheck,
  FlaskConical,
  X,
  ChevronDown,
  ChevronRight,
  Package,
  Users,
  Tag,
  HeadphonesIcon,
  Receipt,
  ShieldAlert,
  Globe,
  Zap,
  FileText,
  ClipboardCheck,
  Lock,
  BookOpen,
  BarChart3,
  Play,
  RotateCcw,
  Network,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'

interface MenuChild {
  to: string
  labelKey: string
  icon: React.ElementType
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
    { to: '/sc/approvals', labelKey: 'menu.approvalMgmt', icon: ClipboardCheck, permission: 'sc:approval:view' },
    { to: '/sc/audit', labelKey: 'menu.auditLogs', icon: FileText, permission: 'sc:audit:view' },
    { to: '/sc/configmgmt', labelKey: 'menu.configMgmt', icon: Settings, permission: 'sc:config:view' },
    { to: '/sc/referentials', labelKey: 'menu.referentialMgmt', icon: BookOpen, permission: 'sc:config:view' },
  ]
}

function groupGovernanceChildren(): MenuChild[] {
  return [
    { to: '/sc/services', labelKey: 'menu.serviceRegistry', icon: Server, permission: 'sc:config:view' },
    { to: '/sc/saga-management', labelKey: 'menu.sagaManagement', icon: Activity, permission: 'sc:config:view' },
    { to: '/sc/configmgmt', labelKey: 'menu.configMgmt', icon: Settings, permission: 'sc:config:view' },
    { to: '/sc/compliance', labelKey: 'menu.complianceRules', icon: ShieldCheck, permission: 'sc:config:view' },
    { to: '/sc/referentials', labelKey: 'menu.referentialMgmt', icon: BookOpen, permission: 'sc:config:view' },
    { to: '/sc/audit', labelKey: 'menu.auditLogs', icon: FileText, permission: 'sc:audit:view' },
    { to: '/sc/approvals', labelKey: 'menu.approvalMgmt', icon: ClipboardCheck, permission: 'sc:approval:view' },
    { to: '/sc/permissions', labelKey: 'menu.permissionMgmt', icon: Lock, permission: 'sc:role:view' },
  ]
}

function devPortalChildren(): MenuChild[] {
  return [
    { to: '/devportal/apis', labelKey: 'menu.apiCatalog', icon: Globe, permission: 'dp:api:view' },
    { to: '/devportal/playground', labelKey: 'menu.playground', icon: Play, permission: 'dp:api:playground' },
    { to: '/devportal/events', labelKey: 'menu.events', icon: Zap, permission: 'dp:api:view' },
    { to: '/devportal/grpc', labelKey: 'menu.grpc', icon: Server, permission: 'dp:api:view' },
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
    icon: Server,
    permissions: ['dc:infra:view', 'dc:dashboard:view'],
    children: [
      { to: '/dc/infra', labelKey: 'menu.infrastructure', icon: Server, permission: 'dc:infra:view' },
      { to: '/dc/services', labelKey: 'menu.businessServices', icon: Boxes, permission: 'dc:infra:view' },
    ],
  },
  {
    to: '/sc/services',
    labelKey: 'menu.administration',
    icon: ShieldCheck,
    permissions: ['sc:config:view', 'sc:audit:view', 'sc:role:view', 'sc:approval:view'],
    children: groupGovernanceChildren(),
  },
  {
    to: '/devportal/apis',
    labelKey: 'menu.devPortal',
    icon: Globe,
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
      { to: '/commerce', labelKey: 'menu.salesWorkspace', icon: ShoppingBag, permission: 'oc:order:view' },
      { to: '/oc/orders', labelKey: 'menu.orderMgmt', icon: Package, permission: 'oc:order:view' },
      { to: '/oc/products', labelKey: 'menu.productMgmt', icon: Boxes, permission: 'oc:order:view' },
      { to: '/oc/customers', labelKey: 'menu.customerMgmt', icon: Users, permission: 'oc:customer:view' },
      { to: '/oc/campaigns', labelKey: 'menu.campaignMgmt', icon: Tag, permission: 'oc:order:view' },
      { to: '/oc/aftersales', labelKey: 'menu.afterSalesMgmt', icon: HeadphonesIcon, permission: 'oc:care:view' },
      { to: '/oc/stores', labelKey: 'menu.storeMgmt', icon: Store, permission: 'oc:order:view' },
      { to: '/oc/payments', labelKey: 'menu.paymentMgmt', icon: Receipt, permission: 'oc:payment:view' },
      { to: '/oc/risk-review', labelKey: 'menu.riskReview', icon: ShieldAlert, permission: 'oc:order:view' },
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
      { to: '/trace', labelKey: 'menu.trace', icon: Activity, permission: 'av:view' },
      { to: '/av/waterfall', labelKey: 'menu.avWaterfall', icon: BarChart3, permission: 'av:view' },
      { to: '/av/replay', labelKey: 'menu.avReplay', icon: RotateCcw, permission: 'av:view' },
      { to: '/av/reconciliation', labelKey: 'menu.avReconciliation', icon: Receipt, permission: 'av:view' },
      { to: '/av/graph', labelKey: 'menu.avGraph', icon: Network, permission: 'av:view' },
      { to: '/av/adapters', labelKey: 'menu.avAdapters', icon: Server, permission: 'av:view' },
      { to: '/av/mttr', labelKey: 'menu.avMttr', icon: BarChart3, permission: 'av:view' },
    ],
  },
  {
    to: '/sc/approvals',
    labelKey: 'menu.governance',
    icon: Settings,
    permissions: ['sc:config:view', 'sc:audit:view', 'sc:role:view', 'sc:approval:view'],
    children: maisonGovernanceChildren(),
  },
  {
    to: '/devportal/apis',
    labelKey: 'menu.devPortal',
    icon: Globe,
    permissions: ['dp:api:view'],
    children: devPortalChildren(),
  },
]

const SA_MENU: MenuItem[] = [
  { to: '/commerce', labelKey: 'menu.salesWorkspace', icon: ShoppingBag, permission: 'oc:order:view' },
  { to: '/oc/orders', labelKey: 'menu.orderMgmt', icon: Store, permission: 'oc:order:view' },
]

function canAccess(item: { permission?: string; permissions?: string[] }, roles: string[]) {
  if (item.permissions?.length) return hasAnyPermission(roles, item.permissions)
  return !item.permission || hasPermission(roles, item.permission)
}

export default function AppMenu({
  mobileOpen,
  onMobileClose,
  collapsed,
}: {
  mobileOpen?: boolean
  onMobileClose?: () => void
  collapsed?: boolean
}) {
  const { t } = useTranslation()
  const location = useLocation()
  const { state } = useConsole()
  const roles = useRoles()
  const navRef = useRef<HTMLElement>(null)
  const [expanded, setExpanded] = useState<Record<string, boolean>>({})
  const [flyoutKey, setFlyoutKey] = useState<string | null>(null)

  const isSA = roles.includes('sa')
  const isGroup = state.currentWorkspace?.type === 'group'

  const menuData: MenuItem[] = useMemo(() => {
    if (!roles.length) return []
    const source = isSA ? SA_MENU : isGroup ? GROUP_MENU : MAISON_MENU
    const items: MenuItem[] = source
      .filter((item) => canAccess(item, roles))
      .map((item) => {
        if (!item.children) return item
        const children = item.children.filter((child) => canAccess(child, roles))
        return { ...item, children: children.length > 0 ? children : undefined }
      })
    const governanceVisible = items.some((item) => item.labelKey === 'menu.governance' || item.labelKey === 'menu.administration')
    const approvalVisible = hasAnyPermission(roles, ['sc:approval:view'])
    if (!isGroup && !isSA && approvalVisible && !governanceVisible && !items.some((item) => item.to === '/sc/approvals')) {
      return [
        { to: '/sc/approvals', labelKey: 'menu.approvalMgmt', icon: ClipboardCheck, permission: 'sc:approval:view' },
        ...items,
      ]
    }
    return items
  }, [isSA, isGroup, roles])

  const pathActive = useCallback((to: string) => {
    const path = location.pathname === '/' ? '/dashboard' : location.pathname
    if (to === '/dashboard') return path === '/dashboard'
    if (to === '/commerce') return path === '/commerce'
    if (to === '/oc/orders') return path === '/oc/orders' || /^\/oc\/orders\/[^/]+/.test(path)
    if (to === '/ic/landscape') return path.startsWith('/ic/')
    if (to === '/trace') return path === '/trace'
    return path === to || path.startsWith(to + '/')
  }, [location.pathname])

  const hasActiveDescendant = useCallback((children?: MenuChild[]): boolean => {
    if (!children) return false
    return children.some((child) => pathActive(child.to))
  }, [pathActive])

  useEffect(() => {
    const activeGroups: Record<string, boolean> = {}
    for (const item of menuData) {
      if (item.children && (pathActive(item.to) || hasActiveDescendant(item.children))) {
        activeGroups[item.to] = true
      }
    }
    if (Object.keys(activeGroups).length > 0) {
      setExpanded((prev) => {
        const next = { ...prev, ...activeGroups }
        return Object.keys(activeGroups).some((k) => !prev[k]) ? next : prev
      })
    }
  }, [location.pathname, menuData, pathActive, hasActiveDescendant])

  useEffect(() => {
    if (!flyoutKey) return
    const close = (event: MouseEvent) => {
      if (navRef.current && !navRef.current.contains(event.target as Node)) setFlyoutKey(null)
    }
    const esc = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setFlyoutKey(null)
    }
    document.addEventListener('mousedown', close)
    document.addEventListener('keydown', esc)
    return () => {
      document.removeEventListener('mousedown', close)
      document.removeEventListener('keydown', esc)
    }
  }, [flyoutKey])

  useEffect(() => {
    if (!mobileOpen) return
    const previousOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    const nav = navRef.current
    const focusables = () => nav
      ? Array.from(nav.querySelectorAll<HTMLElement>('a[href], button:not([disabled]), [tabindex]:not([tabindex="-1"])')).filter((el) => el.offsetParent !== null)
      : []
    window.setTimeout(() => focusables()[0]?.focus(), 0)
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && onMobileClose) {
        onMobileClose()
        return
      }
      if (event.key !== 'Tab') return
      const items = focusables()
      if (items.length === 0) return
      const first = items[0]
      const last = items[items.length - 1]
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault()
        last.focus()
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault()
        first.focus()
      }
    }
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('keydown', onKeyDown)
      document.body.style.overflow = previousOverflow
    }
  }, [mobileOpen, onMobileClose])

  const closeMobile = () => onMobileClose?.()

  return (
    <>
      {mobileOpen && (
        <div className="fixed inset-0 top-[var(--topbar-h)] bg-primary-900/55 backdrop-blur-[1px] z-40 lg:hidden" onClick={onMobileClose} aria-hidden="true" />
      )}
      <nav
        ref={navRef}
        aria-label={t('menu.navigation')}
        className={`fixed left-0 top-[var(--topbar-h)] h-[calc(100vh-var(--topbar-h))] bg-sidebar border-r border-sidebar-border z-50 flex flex-col shadow-sm transition-transform duration-200 ease-in-out lg:translate-x-0 ${
          mobileOpen ? 'translate-x-0' : '-translate-x-full'
        } ${collapsed ? 'w-16' : 'w-[280px] sm:w-[240px]'}`}
        style={{ top: 'var(--topbar-h)', height: 'calc(100vh - var(--topbar-h))' }}
      >
        {mobileOpen && (
          <button
            type="button"
            onClick={onMobileClose}
            className="lg:hidden absolute top-2 right-2 inline-flex h-11 w-11 items-center justify-center rounded-md text-sidebar-ink hover:bg-sidebar-hover transition-colors z-10"
            aria-label={t('common.close')}
          >
            <X className="w-5 h-5 text-sidebar-ink" />
          </button>
        )}

        <div className={`flex-1 py-4 space-y-1 overflow-y-auto overflow-x-visible ${collapsed ? 'px-2' : 'px-3'}`}>
          {menuData.map((item) => {
            const Icon = item.icon
            const active = pathActive(item.to) || hasActiveDescendant(item.children)
            const children = item.children || []
            const hasChildren = children.length > 0
            const isExpanded = !!expanded[item.to]

            if (collapsed) {
              if (!hasChildren) {
                return (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    title={t(item.labelKey)}
                    aria-label={t(item.labelKey)}
                    aria-current={active ? 'page' : undefined}
                    onClick={closeMobile}
                    className={`relative flex items-center justify-center rounded-md p-2.5 min-h-[44px] transition-colors ${
                      active
                        ? 'relative bg-sidebar-active text-sidebar-gold ring-1 ring-inset ring-gold-400/20 before:absolute before:left-0 before:top-1/2 before:-translate-y-1/2 before:h-5 before:w-0.5 before:rounded-r before:bg-gold-400'
                        : 'text-sidebar-muted hover:bg-sidebar-hover hover:text-sidebar-ink'
                    }`}
                  >
                    <Icon className="w-4 h-4 flex-shrink-0" aria-hidden="true" />
                  </NavLink>
                )
              }
              const flyoutOpen = flyoutKey === item.to
              return (
                <div
                  key={item.to}
                  className="relative"
                  onMouseEnter={() => setFlyoutKey(item.to)}
                  onMouseLeave={() => setFlyoutKey((prev) => (prev === item.to ? null : prev))}
                >
                  <button
                    type="button"
                    title={t(item.labelKey)}
                    aria-label={t(item.labelKey)}
                    aria-haspopup="menu"
                    aria-expanded={flyoutOpen}
                    onClick={() => setFlyoutKey((prev) => (prev === item.to ? null : item.to))}
                    className={`relative w-full flex items-center justify-center rounded-md p-2.5 min-h-[44px] transition-colors ${
                      active
                        ? 'relative bg-sidebar-active text-sidebar-gold ring-1 ring-inset ring-gold-400/20 before:absolute before:left-0 before:top-1/2 before:-translate-y-1/2 before:h-5 before:w-0.5 before:rounded-r before:bg-gold-400'
                        : 'text-sidebar-muted hover:bg-sidebar-hover hover:text-sidebar-ink'
                    }`}
                  >
                    <Icon className="w-4 h-4 flex-shrink-0" aria-hidden="true" />
                  </button>
                  {flyoutOpen && (
                    <div role="menu" aria-label={t(item.labelKey)} className="absolute left-full top-0 ml-2 w-60 rounded-lg border border-sidebar-border bg-sidebar shadow-lg p-1.5 z-[60]">
                      <div className="px-3 py-2 text-xs font-semibold uppercase tracking-[0.12em] text-sidebar-muted">{t(item.labelKey)}</div>
                      <NavLink
                        to={item.to}
                        onClick={() => { setFlyoutKey(null); closeMobile() }}
                        className="flex items-center gap-2 rounded-md px-3 py-2 min-h-[40px] text-sm text-sidebar-ink hover:bg-sidebar-hover"
                      >
                        <Icon className="w-4 h-4" aria-hidden="true" />
                        {t(item.labelKey)}
                      </NavLink>
                      {children.map((child) => {
                        const ChildIcon = child.icon
                        return (
                          <NavLink
                            key={child.to}
                            to={child.to}
                            onClick={() => { setFlyoutKey(null); closeMobile() }}
                            className={`flex items-center gap-2 rounded-lg px-3 py-2 min-h-[40px] text-sm ${
                              pathActive(child.to) ? 'bg-sidebar-active text-sidebar-gold font-medium' : 'text-sidebar-ink hover:bg-sidebar-hover'
                            }`}
                          >
                            <ChildIcon className="w-4 h-4" aria-hidden="true" />
                            {t(child.labelKey)}
                          </NavLink>
                        )
                      })}
                    </div>
                  )}
                </div>
              )
            }

            if (!hasChildren) {
              return (
                <NavLink
                  key={item.to}
                  to={item.to}
                  aria-current={active ? 'page' : undefined}
                  onClick={closeMobile}
                  className={`flex items-center gap-3 rounded-md px-3 min-h-[44px] py-2 text-sm font-medium transition-colors ${
                    active
                      ? 'relative bg-sidebar-active text-sidebar-gold ring-1 ring-inset ring-gold-400/20 before:absolute before:left-0 before:top-1/2 before:-translate-y-1/2 before:h-5 before:w-0.5 before:rounded-r before:bg-gold-400'
                      : 'text-sidebar-muted hover:bg-sidebar-hover hover:text-sidebar-ink'
                  }`}
                >
                  <Icon className="w-4 h-4 flex-shrink-0" aria-hidden="true" />
                  <span className="truncate">{t(item.labelKey)}</span>
                </NavLink>
              )
            }

            return (
              <div key={item.to}>
                <button
                  type="button"
                  aria-expanded={isExpanded}
                  aria-controls={`menu-group-${item.to.replace(/[^a-z0-9]/gi, '-')}`}
                  onClick={() => setExpanded((prev) => ({ ...prev, [item.to]: !prev[item.to] }))}
                  className={`w-full flex items-center justify-between gap-2 rounded-md px-3 min-h-[44px] py-2 text-sm font-medium transition-colors ${
                    active
                      ? 'bg-sidebar-active/70 text-sidebar-gold ring-1 ring-inset ring-gold-400/15'
                      : 'text-sidebar-muted hover:bg-sidebar-hover hover:text-sidebar-ink'
                  }`}
                >
                  <span className="flex items-center gap-3 min-w-0">
                    <Icon className="w-4 h-4 flex-shrink-0" aria-hidden="true" />
                    <span className="truncate">{t(item.labelKey)}</span>
                  </span>
                  {isExpanded
                    ? <ChevronDown className="w-3.5 h-3.5 flex-shrink-0" aria-hidden="true" />
                    : <ChevronRight className="w-3.5 h-3.5 flex-shrink-0" aria-hidden="true" />}
                </button>
                {isExpanded && (
                  <div id={`menu-group-${item.to.replace(/[^a-z0-9]/gi, '-')}`} className="mt-0.5 ml-4 pl-3 border-l border-sidebar-border space-y-0.5">
                    {children.map((child) => {
                      const ChildIcon = child.icon
                      const childActive = pathActive(child.to)
                      return (
                        <NavLink
                          key={child.to}
                          to={child.to}
                          aria-current={childActive ? 'page' : undefined}
                          onClick={closeMobile}
                          className={`flex items-center gap-2 rounded-md px-3 min-h-[40px] py-2 text-sm transition-colors ${
                            childActive
                              ? 'bg-sidebar-active text-sidebar-gold font-medium'
                              : 'text-sidebar-muted hover:bg-sidebar-hover/60 hover:text-sidebar-ink'
                          }`}
                        >
                          <ChildIcon className="w-4 h-4 flex-shrink-0" aria-hidden="true" />
                          <span className="truncate">{t(child.labelKey)}</span>
                        </NavLink>
                      )
                    })}
                  </div>
                )}
              </div>
            )
          })}
          {menuData.length === 0 && !collapsed && (
            <p className="px-3 py-4 text-xs text-sidebar-muted">{t('menu.noAccess', { defaultValue: 'No menu items available for your role' })}</p>
          )}
        </div>

        {!collapsed && (
          <div className="px-4 py-3 border-t border-sidebar-border text-xs text-sidebar-muted flex items-center justify-between gap-2">
            <span className="font-display tracking-wide text-sidebar-ink/80">Commerce Engine</span>
            <span className="font-mono text-sidebar-gold/80">{(import.meta as any).env?.VITE_APP_VERSION || 'dev'}</span>
          </div>
        )}
      </nav>
    </>
  )
}
