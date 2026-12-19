import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { NavLink, useLocation } from 'react-router-dom'
import { hasPermission, getUserRoles } from '@/services/permissions'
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
  Database,
  Globe,
  Zap,
  FileText,
  ClipboardCheck,
  Lock,
  BookOpen,
  BarChart3,
  Play,
  Search,
  RotateCcw,
  Network,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'

interface MenuChild {
  to: string
  labelKey: string
  icon: React.ElementType
  permission?: string
  children?: MenuChild[]
}

interface MenuItem {
  to: string
  labelKey: string
  icon: React.ElementType
  permission?: string
  permissions?: string[]
  children?: MenuChild[]
}

function integrationChildren(): MenuChild[] {
  return [
    { to: '/ic/landscape', labelKey: 'menu.integrationLandscape', icon: Network, permission: 'ic:adapter:view' },
    { to: '/ic/oms', labelKey: 'menu.omsIntegration', icon: Plug, permission: 'ic:adapter:view' },
    {
      to: '/ic/adapters',
      labelKey: 'menu.adapterManagement',
      icon: Server,
      permission: 'ic:adapter:view',
      children: [
        { to: '/ic/adapters', labelKey: 'menu.adapterGovernance', icon: ShieldCheck, permission: 'ic:adapter:view' },
        { to: '/ic/adapters/pay', labelKey: 'menu.payAdapters', icon: Receipt, permission: 'ic:adapter:view' },
        { to: '/ic/adapters/logi', labelKey: 'menu.logiAdapters', icon: Package, permission: 'ic:adapter:view' },
        { to: '/ic/adapters/sap', labelKey: 'menu.sapAdapters', icon: Database, permission: 'ic:adapter:view' },
        { to: '/ic/adapters/channel', labelKey: 'menu.channelAdapters', icon: Globe, permission: 'ic:adapter:view' },
        { to: '/ic/adapters/capability', labelKey: 'menu.capabilityAdapters', icon: Zap, permission: 'ic:adapter:view' },
        { to: '/ic/adapters/crm', labelKey: 'menu.crmAdapters', icon: Users, permission: 'ic:adapter:view' },
      ],
    },
  ]
}

function governanceChildren(): MenuChild[] {
  return [
    { to: '/sc/services', labelKey: 'menu.serviceRegistry', icon: Server, permission: 'sc:config:view' },
    { to: '/sc/configmgmt', labelKey: 'menu.configMgmt', icon: Settings, permission: 'sc:config:view' },
    { to: '/sc/compliance', labelKey: 'menu.complianceRules', icon: ShieldCheck, permission: 'sc:config:view' },
    { to: '/sc/referentials', labelKey: 'menu.referentialMgmt', icon: BookOpen, permission: 'sc:config:view' },
    { to: '/sc/audit', labelKey: 'menu.auditLogs', icon: FileText, permission: 'sc:audit:view' },
    { to: '/sc/approvals', labelKey: 'menu.approvalMgmt', icon: ClipboardCheck, permission: 'oc:order:intercept' },
    { to: '/sc/permissions', labelKey: 'menu.permissionMgmt', icon: Lock, permission: 'sc:role:view' },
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
  {
    to: '/ic/landscape',
    labelKey: 'menu.integrationHub',
    icon: Plug,
    permission: 'ic:adapter:view',
    children: integrationChildren(),
  },
  {
    to: '/dc/overview',
    labelKey: 'menu.platformOperations',
    icon: Server,
    permission: 'dc:dashboard:view',
    children: [
      { to: '/dc/overview', labelKey: 'menu.overview', icon: BarChart3, permission: 'dc:report:view' },
      { to: '/dc/infra', labelKey: 'menu.infrastructure', icon: Server, permission: 'dc:dashboard:view' },
      { to: '/dc/realtime', labelKey: 'menu.realtime', icon: Activity, permission: 'dc:report:view' },
      { to: '/trace', labelKey: 'menu.trace', icon: Activity, permission: 'av:view' },
      { to: '/av/trace', labelKey: 'menu.avTrace', icon: Search, permission: 'av:view' },
    ],
  },
  {
    to: '/sc/services',
    labelKey: 'menu.administration',
    icon: ShieldCheck,
    permissions: ['sc:config:view', 'sc:audit:view', 'sc:role:view'],
    children: governanceChildren(),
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
  {
    to: '/ic/landscape',
    labelKey: 'menu.integration',
    icon: Plug,
    permission: 'ic:adapter:view',
    children: integrationChildren(),
  },
  {
    to: '/trace',
    labelKey: 'menu.operations',
    icon: Activity,
    permission: 'av:view',
    children: [
      { to: '/trace', labelKey: 'menu.trace', icon: Activity, permission: 'av:view' },
      { to: '/av/trace', labelKey: 'menu.avTrace', icon: Search, permission: 'av:view' },
      { to: '/av/waterfall', labelKey: 'menu.avWaterfall', icon: BarChart3, permission: 'av:view' },
      { to: '/av/replay', labelKey: 'menu.avReplay', icon: RotateCcw, permission: 'av:view' },
      { to: '/av/reconciliation', labelKey: 'menu.avReconciliation', icon: Receipt, permission: 'av:view' },
      { to: '/av/graph', labelKey: 'menu.avGraph', icon: Network, permission: 'av:view' },
      { to: '/av/mttr', labelKey: 'menu.avMttr', icon: Activity, permission: 'av:view' },
    ],
  },
  {
    to: '/sc/configmgmt',
    labelKey: 'menu.governance',
    icon: Settings,
    permissions: ['sc:config:view', 'sc:audit:view', 'sc:role:view'],
    children: governanceChildren(),
  },
]

const SA_MENU: MenuItem[] = [
  { to: '/commerce', labelKey: 'menu.salesWorkspace', icon: ShoppingBag, permission: 'oc:order:view' },
  { to: '/oc/orders', labelKey: 'menu.orderMgmt', icon: Store, permission: 'oc:order:view' },
]

function canAccess(permission: string | undefined, roles: string[], permissions?: string[]) {
  if (permissions && permissions.length > 0) {
    return permissions.some((item) => hasPermission(roles, item))
  }
  return !permission || hasPermission(roles, permission)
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
  const roles = useMemo(() => getUserRoles(), [])
  const [expanded, setExpanded] = useState<Record<string, boolean>>({})
  const [expandedSub, setExpandedSub] = useState<Record<string, boolean>>({})

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && mobileOpen && onMobileClose) {
        onMobileClose()
      }
    }
    document.addEventListener('keydown', handleKeyDown)
    return () => document.removeEventListener('keydown', handleKeyDown)
  }, [mobileOpen, onMobileClose])

  const isSA = roles.includes('sa')
  const isGroup = state.currentWorkspace?.type === 'group'

  const menuData = useMemo(() => {
    const source = isSA ? SA_MENU : isGroup ? GROUP_MENU : MAISON_MENU
    return source
      .filter((item) => canAccess(item.permission, roles, item.permissions))
      .map((item) => {
        if (!item.children) return item
        const children = item.children
          .filter((child) => canAccess(child.permission, roles))
          .map((child) => {
            if (!child.children) return child
            const nested = child.children.filter((grand) => canAccess(grand.permission, roles))
            return { ...child, children: nested.length > 0 ? nested : undefined }
          })
        return { ...item, children: children.length > 0 ? children : undefined }
      })
  }, [isSA, isGroup, roles])

  const isExact = (to: string) => location.pathname === to

  const hasActiveDescendant = (children?: MenuChild[]): boolean => {
    if (!children) return false
    return children.some((child) => isExact(child.to) || hasActiveDescendant(child.children))
  }

  // Auto-expand only the active branches on route change; collapse stale ones.
  useEffect(() => {
    const groups: Record<string, boolean> = {}
    const subs: Record<string, boolean> = {}
    for (const item of menuData) {
      if (!item.children) continue
      if (isExact(item.to) || hasActiveDescendant(item.children)) {
        groups[item.to] = true
      }
      for (const child of item.children) {
        if (child.children && hasActiveDescendant(child.children)) {
          subs[child.to] = true
        }
      }
    }
    setExpanded(groups)
    setExpandedSub(subs)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [location.pathname, menuData])

  const closeMobile = () => onMobileClose?.()

  return (
    <>
      {mobileOpen && (
        <div className="fixed inset-0 top-[60px] bg-black/30 z-40 lg:hidden" onClick={onMobileClose} aria-hidden="true" />
      )}
      <nav
        aria-label={t('menu.navigation')}
        className={`fixed left-0 top-[60px] h-[calc(100vh-60px)] bg-white dark:bg-slate-900 border-r border-surface-border dark:border-slate-700 z-50 flex flex-col transition-all duration-200 ease-in-out lg:translate-x-0 ${
          mobileOpen ? 'translate-x-0' : '-translate-x-full'
        } ${collapsed ? 'w-16' : 'w-[240px]'}`}
      >
        {mobileOpen && (
          <button
            onClick={onMobileClose}
            className="lg:hidden absolute top-3 right-3 p-1.5 rounded-md hover:bg-slate-100 dark:hover:bg-slate-700 transition-colors"
            aria-label={t('common.close')}
          >
            <X className="w-4 h-4 text-surface-muted" />
          </button>
        )}

        <div className={`flex-1 py-3 space-y-1 overflow-y-auto ${collapsed ? 'px-1.5' : 'px-3'}`}>
          {menuData.map((item) => {
            const Icon = item.icon
            const active = isExact(item.to) || hasActiveDescendant(item.children)
            const hasChildren = !!item.children?.length && !collapsed
            const isExpanded = !!expanded[item.to]

            if (collapsed) {
              return (
                <NavLink
                  key={item.to}
                  to={item.to}
                  title={t(item.labelKey)}
                  aria-label={t(item.labelKey)}
                  onClick={closeMobile}
                  className={() =>
                    `flex items-center justify-center rounded-lg p-2.5 transition-colors ${
                      active
                        ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-200'
                        : 'text-surface-muted dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-surface-ink'
                    }`
                  }
                >
                  <Icon className="w-4 h-4 flex-shrink-0" />
                </NavLink>
              )
            }

            if (!hasChildren) {
              return (
                <NavLink
                  key={item.to}
                  to={item.to}
                  onClick={closeMobile}
                  className={() =>
                    `flex items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium transition-colors ${
                      active
                        ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-200'
                        : 'text-surface-muted dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-surface-ink dark:hover:text-slate-100'
                    }`
                  }
                >
                  <Icon className="w-4 h-4 flex-shrink-0" />
                  <span className="truncate">{t(item.labelKey)}</span>
                </NavLink>
              )
            }

            return (
              <div key={item.to}>
                <button
                  type="button"
                  aria-expanded={isExpanded}
                  onClick={() => setExpanded((prev) => ({ ...prev, [item.to]: !prev[item.to] }))}
                  className={`w-full flex items-center justify-between rounded-lg px-3 py-2 text-sm font-medium transition-colors ${
                    active
                      ? 'bg-primary-50/70 dark:bg-primary-900/20 text-primary-700 dark:text-primary-200'
                      : 'text-surface-muted dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-surface-ink dark:hover:text-slate-100'
                  }`}
                >
                  <span className="flex items-center gap-3 min-w-0">
                    <Icon className="w-4 h-4 flex-shrink-0" />
                    <span className="truncate">{t(item.labelKey)}</span>
                  </span>
                  {isExpanded
                    ? <ChevronDown className="w-3.5 h-3.5 flex-shrink-0" />
                    : <ChevronRight className="w-3.5 h-3.5 flex-shrink-0" />}
                </button>
                {isExpanded && (
                  <div className="mt-0.5 ml-4 pl-3 border-l border-surface-border dark:border-slate-700 space-y-0.5">
                    {item.children!.map((child) => {
                      const ChildIcon = child.icon
                      if (child.children?.length) {
                        const childActive = hasActiveDescendant(child.children)
                        const subOpen = !!expandedSub[child.to]
                        return (
                          <div key={child.to}>
                            <button
                              type="button"
                              aria-expanded={subOpen}
                              onClick={() => setExpandedSub((prev) => ({ ...prev, [child.to]: !prev[child.to] }))}
                              className={`w-full flex items-center justify-between gap-2 rounded-md px-3 py-1.5 text-xs font-medium transition-colors ${
                                childActive
                                  ? 'text-primary-700 dark:text-primary-200'
                                  : 'text-surface-muted dark:text-slate-400 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-surface-ink dark:hover:text-slate-200'
                              }`}
                            >
                              <span className="flex items-center gap-2 min-w-0">
                                <ChildIcon className="w-3.5 h-3.5 flex-shrink-0" />
                                <span className="truncate">{t(child.labelKey)}</span>
                              </span>
                              {subOpen
                                ? <ChevronDown className="w-3 h-3 flex-shrink-0" />
                                : <ChevronRight className="w-3 h-3 flex-shrink-0" />}
                            </button>
                            {subOpen && (
                              <div className="ml-3 pl-3 border-l border-surface-border/70 dark:border-slate-800 space-y-0.5 py-0.5">
                                {child.children.map((grand) => {
                                  const GrandIcon = grand.icon
                                  const grandActive = isExact(grand.to)
                                  return (
                                    <NavLink
                                      key={grand.to}
                                      to={grand.to}
                                      onClick={closeMobile}
                                      className={() =>
                                        `flex items-center gap-2 rounded-md px-2.5 py-1.5 text-xs transition-colors ${
                                          grandActive
                                            ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-200 font-medium'
                                            : 'text-surface-muted dark:text-slate-400 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-surface-ink dark:hover:text-slate-200'
                                        }`
                                      }
                                    >
                                      <GrandIcon className="w-3 h-3 flex-shrink-0" />
                                      <span className="truncate">{t(grand.labelKey)}</span>
                                    </NavLink>
                                  )
                                })}
                              </div>
                            )}
                          </div>
                        )
                      }
                      const childActive = isExact(child.to)
                      return (
                        <NavLink
                          key={child.to}
                          to={child.to}
                          onClick={closeMobile}
                          className={() =>
                            `flex items-center gap-2 rounded-md px-3 py-1.5 text-xs font-medium transition-colors ${
                              childActive
                                ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-200'
                                : 'text-surface-muted dark:text-slate-400 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-surface-ink dark:hover:text-slate-200'
                            }`
                          }
                        >
                          <ChildIcon className="w-3.5 h-3.5 flex-shrink-0" />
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
            <p className="px-3 py-4 text-xs text-surface-muted">{t('workspace.noWorkspaces')}</p>
          )}
        </div>

        {!collapsed && (
          <div className="px-4 py-2.5 border-t border-surface-border dark:border-slate-700 text-[10px] text-surface-muted flex items-center justify-between">
            <span>Commerce Engine</span>
            <span className="font-mono">v0.1.0</span>
          </div>
        )}
      </nav>
    </>
  )
}
