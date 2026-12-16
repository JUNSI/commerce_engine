import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { NavLink, useLocation } from 'react-router-dom'
import { hasPermission, getUserRoles } from '@/services/permissions'
import { clearAuth, getToken, parseToken } from '@/services/auth'
import {
  LayoutDashboard,
  ShoppingBag,
  Boxes,
  Settings,
  Database,
  Code2,
  Zap,
  LogOut,
  ChevronDown,
  ChevronRight,
  Plug,
  Activity,
  FileText,
  Receipt,
  Package,
  Users,
  Tag,
  HeadphonesIcon,
  Store,
  Lock,
  BookOpen,
  ShieldCheck,
  BarChart3,
  Globe,
  Play,
  Server,
  Languages,
  ClipboardCheck,
  Search,
  RotateCcw,
  ShieldAlert,
  Moon,
  Sun,
  X,
  User,
  Building2,
  FlaskConical,
  ArrowRightLeft,
} from 'lucide-react'
import { useTheme } from '@/hooks/useTheme'

function useRolePermissions() {
  const [roles, setRoles] = useState<string[]>([])
  useEffect(() => {
    setRoles(getUserRoles())
  }, [])
  return roles
}

function useUsername() {
  const [username, setUsername] = useState<string>('')
  useEffect(() => {
    const token = getToken()
    const payload = parseToken(token)
    setUsername(payload?.sub || '')
  }, [])
  return username
}

function canAccess(item: any, roles: string[]) {
  if (!item.requiredPermission) return true
  return hasPermission(roles, item.requiredPermission as string)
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
  const { t, i18n } = useTranslation()
  const location = useLocation()
  const roles = useRolePermissions()
  const username = useUsername()
  const { isDark, toggleTheme } = useTheme()
  const [userMenuOpen, setUserMenuOpen] = useState(false)

  // Keyboard support: Escape closes mobile menu
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && mobileOpen && onMobileClose) {
        onMobileClose()
      }
    }
    document.addEventListener('keydown', handleKeyDown)
    return () => document.removeEventListener('keydown', handleKeyDown)
  }, [mobileOpen, onMobileClose])

  const allMenuData = [
    { to: '/dashboard', label: t('menu.dashboard'), icon: LayoutDashboard },
    { to: '/workspace', label: t('menu.workspace'), icon: Building2, requiredPermission: 'dc:dashboard:view' },
    { to: '/trading', label: t('menu.trading') || '交易工作台', icon: ArrowRightLeft, requiredPermission: 'oc:order:create' },
    {
      to: '/oc',
      label: t('menu.orderCenter'),
      icon: ShoppingBag,
      requiredPermission: 'oc:order:view',
      children: [
        { to: '/oc/orders', label: t('menu.orderMgmt'), icon: ShoppingBag, requiredPermission: 'oc:order:view' },
        { to: '/oc/products', label: t('menu.productMgmt'), icon: Package, requiredPermission: 'oc:order:view' },
        { to: '/oc/customers', label: t('menu.customerMgmt'), icon: Users, requiredPermission: 'oc:customer:view' },
        { to: '/oc/campaigns', label: t('menu.campaignMgmt'), icon: Tag, requiredPermission: 'oc:order:view' },
        { to: '/oc/aftersales', label: t('menu.afterSalesMgmt'), icon: HeadphonesIcon, requiredPermission: 'oc:care:view' },
        { to: '/oc/stores', label: t('menu.storeMgmt'), icon: Store, requiredPermission: 'oc:order:view' },
        { to: '/oc/payments', label: t('menu.paymentMgmt'), icon: Receipt, requiredPermission: 'oc:payment:view' },
        // Reconciliation & Discrepancy merged into Payment Mgmt (payment domain unification)
        // { to: '/oc/reconciliation', label: t('menu.reconciliation'), icon: Receipt, requiredPermission: 'oc:payment:handle' },
        // Inventory & Reservation merged into Product Mgmt (product domain unification)
        // { to: '/oc/inventory', label: t('menu.inventoryMgmt'), icon: Boxes, requiredPermission: 'oc:inventory:view' },
        // { to: '/oc/reservations', label: t('menu.reservationMgmt'), icon: Lock, requiredPermission: 'oc:inventory:view' },
        { to: '/oc/risk-review', label: t('menu.riskReview'), icon: ShieldAlert, requiredPermission: 'oc:order:view' },
      ],
    },
    {
      to: '/ic',
      label: t('menu.integrationCenter'),
      icon: Boxes,
      requiredPermission: 'ic:adapter:view',
      children: [
        { to: '/ic/oms', label: t('menu.omsIntegration'), icon: Plug, requiredPermission: 'ic:adapter:view' },
        { to: '/ic/adapters/pay', label: t('menu.payAdapters'), icon: Receipt, requiredPermission: 'ic:adapter:view' },
        { to: '/ic/adapters/logi', label: t('menu.logiAdapters'), icon: Package, requiredPermission: 'ic:adapter:view' },
        { to: '/ic/adapters/sap', label: t('menu.sapAdapters'), icon: Database, requiredPermission: 'ic:adapter:view' },
        { to: '/ic/adapters/channel', label: t('menu.channelAdapters'), icon: Globe, requiredPermission: 'ic:adapter:view' },
        { to: '/ic/adapters/capability', label: t('menu.capabilityAdapters'), icon: Zap, requiredPermission: 'ic:adapter:view' },
        { to: '/ic/adapters/crm', label: t('menu.crmAdapters'), icon: Users, requiredPermission: 'ic:adapter:view' },
        { to: '/ic/adapters', label: t('menu.adapterGovernance'), icon: Server, requiredPermission: 'ic:adapter:view' },
      ],
    },
    {
      to: '/sc',
      label: t('menu.systemCenter'),
      icon: Settings,
      requiredPermission: 'sc:config:view',
      children: [
        { to: '/sc/services', label: t('menu.serviceRegistry'), icon: Server, requiredPermission: 'sc:config:view' },
        { to: '/sc/configmgmt', label: t('menu.configMgmt'), icon: Settings, requiredPermission: 'sc:config:view' },
        { to: '/sc/compliance', label: t('menu.complianceRules'), icon: ShieldCheck, requiredPermission: 'sc:config:view' },
        { to: '/sc/referentials', label: t('menu.referentialMgmt'), icon: BookOpen, requiredPermission: 'sc:config:view' },
        { to: '/sc/audit', label: t('menu.auditLogs'), icon: FileText, requiredPermission: 'sc:audit:view' },
        { to: '/sc/approvals', label: t('menu.approvalMgmt'), icon: ClipboardCheck, requiredPermission: 'oc:order:intercept' },
        { to: '/sc/permissions', label: t('menu.permissionMgmt'), icon: Lock, requiredPermission: 'sc:role:view' },
        { to: '/dc/infra', label: t('menu.infrastructure'), icon: Server, requiredPermission: 'dc:dashboard:view' },
        { to: '/dc/overview', label: t('menu.overview'), icon: BarChart3, requiredPermission: 'dc:report:view' },
        { to: '/dc/realtime', label: t('menu.realtime'), icon: Activity, requiredPermission: 'dc:report:view' },
      ],
    },
    {
      to: '/av',
      label: t('menu.avCenter'),
      icon: Search,
      requiredPermission: 'av:view',
      children: [
        { to: '/av/trace', label: t('menu.avTrace'), icon: Search, requiredPermission: 'av:view' },
        { to: '/av/waterfall', label: t('menu.avWaterfall'), icon: BarChart3, requiredPermission: 'av:view' },
        { to: '/av/replay', label: t('menu.avReplay'), icon: RotateCcw, requiredPermission: 'av:view' },
      ],
    },
    { to: '/policy', label: t('menu.policy'), icon: FlaskConical, requiredPermission: 'dc:dashboard:view' },
    { to: '/trace', label: t('menu.trace'), icon: Activity, requiredPermission: 'av:view' },
    {
      to: '/devportal',
      label: t('menu.devPortal'),
      icon: Code2,
      requiredPermission: 'dp:api:view',
      children: [
        { to: '/devportal/apis', label: t('menu.apiCatalog'), icon: Globe, requiredPermission: 'dp:api:view' },
        { to: '/devportal/playground', label: t('menu.playground'), icon: Play, requiredPermission: 'dp:api:playground' },
        { to: '/devportal/events', label: t('menu.events'), icon: Zap, requiredPermission: 'dp:api:view' },
        { to: '/devportal/grpc', label: t('menu.grpc'), icon: Server, requiredPermission: 'dp:api:view' },
      ],
    },
  ]

  // Filter menu by role permissions (RP-C1: three-layer hide)
  const menuData = allMenuData
    .filter(item => canAccess(item, roles))
    .map(item => {
      if (!item.children) return item
      const filteredChildren = item.children.filter((c: any) => canAccess(c, roles))
      return filteredChildren.length > 0 ? { ...item, children: filteredChildren } : null
    })
    .filter(Boolean) as any[]

  const [expanded, setExpanded] = useState<Record<string, boolean>>(() => {
    const init: Record<string, boolean> = {}
    menuData.forEach((item) => {
      if (item.children) {
        init[item.to] = location.pathname === item.to || location.pathname.startsWith(item.to + '/')
      }
    })
    return init
  })

  const toggleGroup = (to: string) => {
    setExpanded((prev) => ({ ...prev, [to]: !prev[to] }))
  }

  const toggleLang = () => {
    const next = i18n.language === 'zh' ? 'en' : 'zh'
    i18n.changeLanguage(next)
  }

  function isGroupActive(to: string, locationPath: string) {
    return locationPath === to || locationPath.startsWith(to + '/')
  }

  const handleLogout = () => {
    clearAuth()
    window.location.href = '/login'
  }

  const primaryRole = roles[0] || ''
  const roleColorClass = primaryRole === 'sys_admin' ? 'text-rose-600 dark:text-rose-400 bg-rose-50 dark:bg-rose-900/20'
    : primaryRole === 'auditor' ? 'text-amber-600 dark:text-amber-400 bg-amber-50 dark:bg-amber-900/20'
    : primaryRole === 'security' ? 'text-violet-600 dark:text-violet-400 bg-violet-50 dark:bg-violet-900/20'
    : primaryRole === 'cs_ext' ? 'text-orange-600 dark:text-orange-400 bg-orange-50 dark:bg-orange-900/20'
    : primaryRole === 'store_manager' ? 'text-emerald-600 dark:text-emerald-400 bg-emerald-50 dark:bg-emerald-900/20'
    : primaryRole === 'fraud_analyst' ? 'text-red-600 dark:text-red-400 bg-red-50 dark:bg-red-900/20'
    : primaryRole === 'sa' ? 'text-sky-600 dark:text-sky-400 bg-sky-50 dark:bg-sky-900/20'
    : 'text-slate-600 dark:text-slate-400 bg-slate-50 dark:bg-slate-800'

  return (
    <>
      {mobileOpen && (
        <div className="fixed inset-0 bg-black/30 z-40 lg:hidden" onClick={onMobileClose} />
      )}
      <nav
        className={`fixed left-0 top-0 h-screen bg-white dark:bg-slate-900 border-r border-slate-200 dark:border-slate-700 z-50 flex flex-col transition-all duration-200 ease-in-out lg:translate-x-0 ${
          mobileOpen ? 'translate-x-0' : '-translate-x-full'
        } ${collapsed ? 'w-16' : 'w-64'}`}
      >
        {/* Mobile close button */}
        <button
          onClick={onMobileClose}
          className="lg:hidden absolute top-4 right-4 p-1.5 rounded-md hover:bg-slate-100 dark:hover:bg-slate-700 transition-colors"
          aria-label="Close menu"
        >
          <X className="w-4 h-4 text-slate-500 dark:text-slate-400" />
        </button>

        {/* Logo */}
        <div className={`py-4 border-b border-slate-100 dark:border-slate-700 ${collapsed ? 'px-3 flex justify-center' : 'px-5'}`}>
          <div className="flex items-center gap-3">
            <div className="w-8 h-8 rounded-lg bg-gradient-to-br from-commerce-core to-commerce-api flex items-center justify-center flex-shrink-0">
              <ShoppingBag className="w-4 h-4 text-white" />
            </div>
            {!collapsed && (
              <div>
                <h1 className="text-sm font-bold text-slate-800 dark:text-slate-100 leading-tight">Commerce Engine</h1>
                <p className="text-[10px] text-slate-400 uppercase tracking-wider">Admin Console</p>
              </div>
            )}
          </div>
        </div>

        {/* Nav Links */}
        <div className={`flex-1 py-3 space-y-0.5 overflow-y-auto ${collapsed ? 'px-1.5' : 'px-3'}`}>
          {menuData.map((item, index) => {
            const hasChildren = !!item.children
            const groupActive = isGroupActive(item.to, location.pathname)
            const isDevPortal = item.to === '/devportal'

            if (collapsed) {
              // Collapsed mode: icon only with tooltip on hover
              return (
                <div key={item.to} className="relative group">
                  {isDevPortal && index > 0 && (
                    <div className="my-2 border-t border-slate-100 dark:border-slate-700" />
                  )}
                  <NavLink
                    to={item.to}
                    className={() =>
                      `flex items-center justify-center p-2.5 rounded-lg transition-colors ${
                        groupActive ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-400' : 'text-slate-600 dark:text-slate-400 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-slate-900 dark:hover:text-slate-200'
                      }`
                    }
                    title={item.label}
                  >
                    <item.icon className="w-5 h-5 flex-shrink-0" />
                  </NavLink>
                  {/* Tooltip */}
                  <div className="absolute left-full top-1/2 -translate-y-1/2 ml-2 px-2.5 py-1.5 bg-slate-800 dark:bg-slate-700 text-white text-xs rounded-md opacity-0 invisible group-hover:opacity-100 group-hover:visible transition-all whitespace-nowrap z-50">
                    {item.label}
                    <div className="absolute left-0 top-1/2 -translate-x-1 -translate-y-1/2 border-4 border-transparent border-r-slate-800 dark:border-r-slate-700" />
                  </div>
                </div>
              )
            }

            return (
              <div key={item.to}>
                {isDevPortal && index > 0 && (
                  <div className="my-2 border-t border-slate-100 dark:border-slate-700" />
                )}
                {!hasChildren ? (
                  <NavLink
                    to={item.to}
                    className={() =>
                      `flex items-center gap-3 px-3 py-2 rounded-lg text-sm font-medium transition-colors ${
                        groupActive ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-400' : 'text-slate-600 dark:text-slate-400 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-slate-900 dark:hover:text-slate-200'
                      }`
                    }
                  >
                    <item.icon className="w-4 h-4 flex-shrink-0" />
                    <span className="truncate">{item.label}</span>
                  </NavLink>
                ) : (
                  <div>
                    <button
                      onClick={() => toggleGroup(item.to)}
                      className={`w-full flex items-center justify-between px-3 py-2 rounded-lg text-sm font-medium transition-colors ${
                        groupActive ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-400' : 'text-slate-600 dark:text-slate-400 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-slate-900 dark:hover:text-slate-200'
                      }`}
                    >
                      <div className="flex items-center gap-3">
                        <item.icon className="w-4 h-4 flex-shrink-0" />
                        <span className="truncate">{item.label}</span>
                      </div>
                      {expanded[item.to] ? (
                        <ChevronDown className="w-3.5 h-3.5 flex-shrink-0" />
                      ) : (
                        <ChevronRight className="w-3.5 h-3.5 flex-shrink-0" />
                      )}
                    </button>

                    {expanded[item.to] && (
                      <div className="mt-0.5 ml-4 pl-3 border-l border-slate-200 dark:border-slate-700 space-y-0.5">
                        {item.children.map((child: any) => {
                          const childActive = location.pathname === child.to
                          return (
                            <NavLink
                              key={child.to}
                              to={child.to}
                              className={() =>
                                `flex items-center gap-2 px-3 py-1.5 rounded-md text-xs font-medium transition-colors ${
                                  childActive ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-400' : 'text-slate-500 dark:text-slate-400 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-slate-800 dark:hover:text-slate-300'
                                }`
                              }
                            >
                              <child.icon className="w-3.5 h-3.5 flex-shrink-0" />
                              <span className="truncate">{child.label}</span>
                            </NavLink>
                          )
                        })}
                      </div>
                    )}
                  </div>
                )}
              </div>
            )
          })}
        </div>

        {/* User Section */}
        <div className={`py-3 border-t border-slate-100 dark:border-slate-700 ${collapsed ? 'px-2 flex justify-center' : 'px-4'}`}>
          {collapsed ? (
            <div className="relative group">
              <div className="w-9 h-9 rounded-full bg-primary-100 dark:bg-primary-900/30 flex items-center justify-center text-sm font-bold text-primary-700 dark:text-primary-400 cursor-pointer">
                {username ? username.slice(0, 2).toUpperCase() : <User className="w-4 h-4" />}
              </div>
              <div className="absolute left-full top-1/2 -translate-y-1/2 ml-2 px-2.5 py-1.5 bg-slate-800 dark:bg-slate-700 text-white text-xs rounded-md opacity-0 invisible group-hover:opacity-100 group-hover:visible transition-all whitespace-nowrap z-50">
                {username || t('menu.guest')}
                <div className="absolute left-0 top-1/2 -translate-x-1 -translate-y-1/2 border-4 border-transparent border-r-slate-800 dark:border-r-slate-700" />
              </div>
            </div>
          ) : (
            <>
              <button
                onClick={() => setUserMenuOpen(!userMenuOpen)}
                className="w-full flex items-center gap-3 rounded-lg hover:bg-slate-50 dark:hover:bg-slate-800 transition-colors px-2 py-2"
              >
                <div className="w-9 h-9 rounded-full bg-primary-100 dark:bg-primary-900/30 flex items-center justify-center text-sm font-bold text-primary-700 dark:text-primary-400 flex-shrink-0">
                  {username ? username.slice(0, 2).toUpperCase() : <User className="w-4 h-4" />}
                </div>
                <div className="flex-1 text-left min-w-0">
                  <div className="text-sm font-medium text-slate-800 dark:text-slate-100 truncate">{username || t('menu.guest')}</div>
                  <div className={`inline-flex items-center px-1.5 py-0.5 rounded text-[10px] font-medium mt-0.5 ${roleColorClass}`}>
                    {primaryRole}
                  </div>
                </div>
                <ChevronDown className={`w-4 h-4 text-slate-400 flex-shrink-0 transition-transform ${userMenuOpen ? 'rotate-180' : ''}`} />
              </button>

              {userMenuOpen && (
                <div className="mt-1 px-2 space-y-1">
                  {roles.length > 1 && (
                    <div className="flex flex-wrap gap-1 py-1">
                      {roles.slice(1).map(role => (
                        <span key={role} className="inline-flex items-center px-1.5 py-0.5 rounded text-[10px] font-medium bg-slate-100 dark:bg-slate-800 text-slate-600 dark:text-slate-400">
                          {role}
                        </span>
                      ))}
                    </div>
                  )}
                  <button
                    onClick={handleLogout}
                    className="w-full flex items-center gap-2 px-3 py-2 rounded-lg text-sm font-medium text-slate-600 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800 hover:text-rose-600 dark:hover:text-rose-400 transition-colors"
                  >
                    <LogOut className="w-4 h-4 flex-shrink-0" />
                    <span>{t('menu.logout')}</span>
                  </button>
                </div>
              )}
            </>
          )}
        </div>

        {/* Bottom Actions */}
        <div className={`py-3 border-t border-slate-100 dark:border-slate-700 ${collapsed ? 'px-2 flex flex-col items-center gap-2' : 'px-4'}`}>
          <div className={`flex items-center ${collapsed ? 'flex-col gap-2' : 'gap-2'}`}>
            <button
              onClick={toggleTheme}
              className={`flex items-center justify-center gap-2 p-2 bg-slate-50 dark:bg-slate-800 rounded-lg text-sm font-medium text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-700 transition-colors ${collapsed ? 'w-9 h-9' : 'flex-1 px-3 py-2'}`}
              title={isDark ? t('menu.lightMode') : t('menu.darkMode')}
            >
              {isDark ? <Sun className="w-4 h-4 flex-shrink-0" /> : <Moon className="w-4 h-4 flex-shrink-0" />}
              {!collapsed && <span className="text-xs">{isDark ? t('menu.lightModeShort') : t('menu.darkModeShort')}</span>}
            </button>
            <button
              onClick={toggleLang}
              className={`flex items-center justify-center gap-2 p-2 bg-slate-50 dark:bg-slate-800 rounded-lg text-sm font-medium text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-700 transition-colors ${collapsed ? 'w-9 h-9' : 'flex-1 px-3 py-2'}`}
              title={i18n.language === 'zh' ? 'Switch to English' : '切换为中文'}
            >
              <Languages className="w-4 h-4 flex-shrink-0" />
              {!collapsed && <span className="text-xs">{i18n.language === 'zh' ? 'EN' : '中文'}</span>}
            </button>
          </div>
        </div>
      </nav>
    </>
  )
}
