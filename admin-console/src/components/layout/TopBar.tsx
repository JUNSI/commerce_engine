import { useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useLocation } from 'react-router-dom'
import {
  Menu,
  ShoppingBag,
  LogOut,
  Globe2,
  Sun,
  Moon,
  RefreshCw,
  PanelLeftClose,
  PanelLeftOpen,
  ChevronDown,
  Languages,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'
import { getToken, parseToken } from '@/services/auth'
import { getUserRoles } from '@/services/permissions'
import { useTheme } from '@/hooks/useTheme'

interface TopBarProps {
  onMenuToggle?: () => void
}

const PAGE_HEADER_KEYS: Record<string, string> = {
  '/maisons': 'menu.maisons',
  '/capabilities': 'menu.platformCapabilities',
  '/workspace': 'workspace.title',
  '/commerce': 'menu.commerce',
  '/policy': 'policy.title',
  '/ic/landscape': 'integration.title',
  '/ic': 'menu.integrationCenter',
  '/trace': 'trace.title',
  '/oc': 'menu.orderCenter',
  '/sc': 'menu.systemCenter',
  '/dc': 'menu.dataCenter',
  '/av': 'menu.avCenter',
  '/devportal': 'menu.devPortal',
}

function getHeaderKey(pathname: string): string {
  for (const [path, key] of Object.entries(PAGE_HEADER_KEYS)) {
    if (pathname === path || pathname.startsWith(path + '/')) return key
  }
  return ''
}

function getInitials(name: string): string {
  if (!name) return '?'
  const parts = name.trim().split(/[\s._-]+/).filter(Boolean)
  if (parts.length >= 2) return `${parts[0][0]}${parts[1][0]}`.toUpperCase()
  return name.slice(0, 2).toUpperCase()
}

export default function TopBar({ onMenuToggle }: TopBarProps) {
  const { t, i18n } = useTranslation()
  const location = useLocation()
  const { state, setWorkspace, logout, toggleSideNav } = useConsole()
  const { isDark, toggleTheme } = useTheme()
  const [userMenuOpen, setUserMenuOpen] = useState(false)
  const userMenuRef = useRef<HTMLDivElement>(null)

  const token = getToken()
  const payload = parseToken(token)
  const roles = getUserRoles().length ? getUserRoles() : payload?.roles || []
  const username = payload?.sub || localStorage.getItem('user_id') || ''
  const primaryRole = roles[0] || ''
  const roleKey = `roles.${primaryRole}`
  const roleLabel = primaryRole ? (t(roleKey) === roleKey ? primaryRole : t(roleKey)) : ''
  const currentLang = (i18n.resolvedLanguage || i18n.language || 'zh').toLowerCase().startsWith('zh') ? 'zh' : 'en'
  const workspace = state.currentWorkspace
  const isGroup = workspace?.type === 'group'
  const showMarket = !!workspace && !isGroup

  const breadcrumb = useMemo(() => {
    if (location.pathname === '/' || location.pathname === '/dashboard') {
      return isGroup ? t('menu.groupOverview') : t('menu.maisonOverview')
    }
    const key = getHeaderKey(location.pathname)
    return key ? t(key) : ''
  }, [location.pathname, isGroup, t])

  useEffect(() => {
    if (!userMenuOpen) return
    const onMouseDown = (event: MouseEvent) => {
      if (userMenuRef.current && !userMenuRef.current.contains(event.target as Node)) {
        setUserMenuOpen(false)
      }
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setUserMenuOpen(false)
    }
    document.addEventListener('mousedown', onMouseDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onMouseDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [userMenuOpen])

  const switchLanguage = () => {
    void i18n.changeLanguage(currentLang === 'zh' ? 'en' : 'zh')
  }

  const selectorPlaceholder = state.loadingWorkspace && state.workspaces.length === 0
    ? t('common.loading')
    : t('workspace.noWorkspaces')

  return (
    <header className="fixed top-0 left-0 right-0 h-[60px] bg-white dark:bg-slate-900 border-b border-surface-border dark:border-slate-700 z-40 flex items-center px-2.5 sm:px-4 gap-2 sm:gap-3">
      {/* Mobile menu */}
      <button
        onClick={onMenuToggle}
        className="lg:hidden p-2 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors flex-shrink-0"
        aria-label={t('menu.toggleMenu')}
      >
        <Menu className="w-5 h-5 text-surface-muted" />
      </button>
      {/* Desktop sidebar collapse */}
      <button
        onClick={toggleSideNav}
        className="hidden lg:inline-flex p-2 rounded-lg text-surface-muted hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors flex-shrink-0"
        aria-label={state.sideNavCollapsed ? t('menu.expandNavigation') : t('menu.collapseNavigation')}
        title={state.sideNavCollapsed ? t('menu.expandNavigation') : t('menu.collapseNavigation')}
      >
        {state.sideNavCollapsed ? <PanelLeftOpen className="w-4 h-4" /> : <PanelLeftClose className="w-4 h-4" />}
      </button>

      {/* Brand + environment */}
      <div className="flex items-center gap-2 flex-shrink-0">
        <div className="w-8 h-8 rounded-lg bg-primary-700 flex items-center justify-center">
          <ShoppingBag className="w-4 h-4 text-white" />
        </div>
        <div className="hidden lg:block leading-tight">
          <div className="text-sm font-bold text-surface-ink dark:text-slate-100 whitespace-nowrap">Commerce Engine</div>
          <div className="text-[10px] text-surface-muted uppercase tracking-wider hidden xl:block">Admin Console</div>
        </div>
        <span
          className="inline-flex items-center px-1.5 py-0.5 rounded bg-amber-50 text-status-warning text-[10px] font-semibold tracking-wide"
          title={`${t('topbar.environment')}: ${state.environment.toUpperCase()}`}
        >
          {state.environment.toUpperCase()}
        </span>
      </div>

      <span className="hidden sm:block h-6 w-px bg-surface-border dark:bg-slate-700 flex-shrink-0" aria-hidden="true" />

      {/* Workspace switcher */}
      <div className="flex items-center gap-1.5 min-w-0 flex-shrink-0">
        <label className="sr-only" htmlFor="workspace-switcher">{t('workspace.selectWorkspace')}</label>
        <select
          id="workspace-switcher"
          data-testid="workspace-switcher"
          aria-label={t('workspace.selectWorkspace')}
          value={state.workspaceId || ''}
          disabled={state.loadingWorkspace || state.workspaces.length === 0}
          onChange={(e) => void setWorkspace(e.target.value)}
          className="max-w-[136px] sm:max-w-[190px] lg:max-w-[190px] truncate rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-2.5 py-1.5 text-xs font-medium text-surface-ink dark:text-slate-100 focus:outline-none focus:ring-2 focus:ring-primary-500 disabled:opacity-60"
        >
          {state.workspaces.length === 0 && <option value="">{selectorPlaceholder}</option>}
          {state.workspaces.map((ws) => (
            <option key={ws.id} value={ws.id}>{ws.name}</option>
          ))}
        </select>
        {state.currentWorkspace && (
          <span className="hidden sm:inline-flex items-center px-1.5 py-0.5 rounded bg-surface-page dark:bg-slate-800 text-[10px] font-medium text-surface-muted">
            {workspace?.type === 'group' ? t('workspace.group') : t('workspace.maison')}
          </span>
        )}
        {state.loadingWorkspace && state.workspaces.length > 0 && (
          <RefreshCw className="w-3.5 h-3.5 text-surface-muted animate-spin" aria-hidden="true" />
        )}
      </div>

      {/* Market only meaningful for Maison scope */}
      {showMarket && (
        <div className="hidden md:flex items-center gap-1.5 text-[11px] text-surface-muted flex-shrink-0">
          <Globe2 className="w-3.5 h-3.5" />
          <span>CN</span>
        </div>
      )}

      {/* Current module breadcrumb */}
      {breadcrumb && (
        <nav aria-label={t('common.breadcrumb')} className="hidden lg:flex items-center gap-1.5 min-w-0 flex-1 pl-1 border-l border-surface-border dark:border-slate-700">
          <span className="hidden xl:inline text-xs text-surface-muted whitespace-nowrap">
            {isGroup ? t('workspace.group') : t('workspace.maison')}
          </span>
          <span className="hidden xl:inline text-surface-muted">/</span>
          <span className="text-xs font-medium text-surface-ink dark:text-slate-200 truncate">{breadcrumb}</span>
        </nav>
      )}
      {!breadcrumb && <div className="flex-1 min-w-0" aria-hidden="true" />}

      {/* Right utilities */}
      <div className="flex items-center gap-0.5 sm:gap-1 flex-shrink-0 ml-auto">
        <button
          onClick={toggleTheme}
          className="p-2 rounded-lg text-surface-muted hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
          aria-label={isDark ? t('menu.lightMode') : t('menu.darkMode')}
          title={isDark ? t('menu.lightMode') : t('menu.darkMode')}
        >
          {isDark ? <Sun className="w-4 h-4" /> : <Moon className="w-4 h-4" />}
        </button>
        <button
          onClick={switchLanguage}
          className="inline-flex items-center gap-1.5 px-2 py-1.5 rounded-lg text-xs font-medium text-surface-muted hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
          aria-label={t('language.switch')}
          title={currentLang === 'zh' ? t('language.switchToEnglish') : t('language.switchToChinese')}
        >
          <Languages className="w-4 h-4" />
          <span className="hidden sm:inline">{currentLang === 'zh' ? '中文' : 'English'}</span>
          <span className="sm:hidden">{currentLang === 'zh' ? '中' : 'EN'}</span>
        </button>

        <span className="hidden sm:block h-6 w-px bg-surface-border dark:bg-slate-700 mx-1" aria-hidden="true" />

        <div className="relative" ref={userMenuRef}>
          <button
            type="button"
            data-testid="user-menu-button"
            onClick={() => setUserMenuOpen((open) => !open)}
            className="flex items-center gap-2 rounded-lg px-1.5 sm:px-2 py-1.5 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
            aria-haspopup="menu"
            aria-expanded={userMenuOpen}
            aria-label={`${t('topbar.accountMenu')}: ${username} ${roleLabel}`}
          >
            <span className="w-8 h-8 rounded-full bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-200 flex items-center justify-center text-xs font-semibold flex-shrink-0">
              {getInitials(username)}
            </span>
            <span className="hidden md:flex flex-col items-start leading-tight max-w-[130px]">
              <span className="text-xs font-medium text-surface-ink dark:text-slate-100 truncate max-w-[120px]">{username}</span>
              <span className="text-[10px] text-surface-muted truncate max-w-[120px]">{roleLabel}</span>
            </span>
            <ChevronDown className={`w-3.5 h-3.5 text-surface-muted hidden sm:block transition-transform ${userMenuOpen ? 'rotate-180' : ''}`} />
          </button>

          {userMenuOpen && (
            <div
              role="menu"
              className="absolute right-0 top-full mt-2 w-60 rounded-xl border border-surface-border dark:border-slate-700 bg-white dark:bg-slate-900 shadow-xl z-50 overflow-hidden"
            >
              <div className="px-4 py-3 border-b border-surface-border dark:border-slate-700">
                <div className="text-sm font-semibold text-surface-ink dark:text-slate-100 truncate">{username || t('menu.guest')}</div>
                <div className="text-xs text-surface-muted mt-0.5">{roleLabel}</div>
                <div className="text-[11px] text-surface-muted mt-1 truncate">{workspace?.name || '-'}</div>
              </div>
              <div className="p-1.5">
                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setUserMenuOpen(false)
                    void logout()
                  }}
                  className="w-full flex items-center gap-2 px-3 py-2 rounded-lg text-sm text-surface-ink dark:text-slate-200 hover:bg-rose-50 hover:text-status-error dark:hover:bg-rose-900/20 transition-colors"
                >
                  <LogOut className="w-4 h-4" />
                  {t('menu.logout')}
                </button>
              </div>
            </div>
          )}
        </div>
      </div>
    </header>
  )
}
