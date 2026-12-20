import { useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useLocation } from 'react-router-dom'
import {
  Menu,
  ShoppingBag,
  LogOut,
  RefreshCw,
  PanelLeftClose,
  PanelLeftOpen,
  ChevronDown,
  Languages,
  Sun,
  Moon,
  Monitor,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'
import { getToken, parseToken } from '@/services/auth'
import { useTheme } from '@/hooks/useTheme'
import { useRoles } from '@/hooks/useRoles'
import { matchRouteMeta } from '@/config/routes'
import GlobalSearch from '@/components/GlobalSearch'

interface TopBarProps {
  onMenuToggle?: () => void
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
  const { state, setWorkspace, logout, toggleSideNav, setLanguage } = useConsole()
  const { theme, isDark, cycleTheme } = useTheme()
  const roles = useRoles()
  const [userMenuOpen, setUserMenuOpen] = useState(false)
  const userMenuRef = useRef<HTMLDivElement>(null)
  const userButtonRef = useRef<HTMLButtonElement>(null)
  const menuItemRefs = useRef<Array<HTMLButtonElement | null>>([])

  const token = getToken()
  const payload = parseToken(token)
  const effectiveRoles = roles.length ? roles : payload?.roles || []
  const username = payload?.sub || localStorage.getItem('user_id') || ''
  const primaryRole = effectiveRoles[0] || ''
  const roleKey = `roles.${primaryRole}`
  const translatedRole = primaryRole ? t(roleKey) : ''
  const roleLabel = translatedRole === roleKey ? primaryRole : translatedRole
  const currentLang = (i18n.resolvedLanguage || i18n.language || 'zh').toLowerCase().startsWith('zh') ? 'zh' : 'en'
  const workspace = state.currentWorkspace
  const isGroup = workspace?.type === 'group'

  const breadcrumb = useMemo(() => {
    if (location.pathname === '/' || location.pathname === '/dashboard') {
      return isGroup ? t('menu.groupOverview') : t('menu.maisonOverview')
    }
    const meta = matchRouteMeta(location.pathname)
    return meta ? t(meta.breadcrumbKey || meta.titleKey) : ''
  }, [location.pathname, isGroup, t])

  useEffect(() => {
    if (!userMenuOpen) return
    const onMouseDown = (event: MouseEvent) => {
      if (userMenuRef.current && !userMenuRef.current.contains(event.target as Node)) {
        setUserMenuOpen(false)
      }
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setUserMenuOpen(false)
        userButtonRef.current?.focus()
      }
    }
    document.addEventListener('mousedown', onMouseDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onMouseDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [userMenuOpen])

  const openUserMenu = () => {
    setUserMenuOpen(true)
    window.setTimeout(() => menuItemRefs.current[0]?.focus(), 0)
  }

  const onUserButtonKeyDown = (event: React.KeyboardEvent<HTMLButtonElement>) => {
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      openUserMenu()
    }
  }

  const onMenuKeyDown = (event: React.KeyboardEvent<HTMLDivElement>) => {
    const items = menuItemRefs.current.filter(Boolean) as HTMLButtonElement[]
    if (items.length === 0) return
    const index = items.indexOf(document.activeElement as HTMLButtonElement)
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      items[(index + 1) % items.length]?.focus()
    } else if (event.key === 'ArrowUp') {
      event.preventDefault()
      items[(index - 1 + items.length) % items.length]?.focus()
    } else if (event.key === 'Home') {
      event.preventDefault()
      items[0]?.focus()
    } else if (event.key === 'End') {
      event.preventDefault()
      items[items.length - 1]?.focus()
    }
  }

  const switchLanguage = () => {
    const next = currentLang === 'zh' ? 'en' : 'zh'
    if (setLanguage) setLanguage(next)
    else void i18n.changeLanguage(next)
  }

  const selectorPlaceholder = state.loadingWorkspace && state.workspaces.length === 0
    ? t('common.loading')
    : t('workspace.noWorkspaces')

  const themeLabel = theme === 'system'
    ? t('menu.themeSystem', { defaultValue: '跟随系统' })
    : isDark
      ? t('menu.lightMode')
      : t('menu.darkMode')

  return (
    <header
      className="fixed top-0 left-0 right-0 h-[var(--topbar-h)] bg-surface-card border-b border-surface-border z-40 flex items-center px-2 sm:px-4 gap-1.5 sm:gap-3 min-w-0 shadow-xs"
      style={{ height: 'var(--topbar-h)' }}
    >
      <span className="pointer-events-none absolute inset-x-0 bottom-0 h-px bg-gradient-to-r from-transparent via-gold-400/60 to-transparent" aria-hidden="true" />
      <button
        type="button"
        onClick={onMenuToggle}
        data-testid="mobile-menu-button"
        className="lg:hidden inline-flex h-11 w-11 items-center justify-center rounded-md text-surface-muted hover:bg-gold-50 hover:text-primary-800 transition-colors flex-shrink-0"
        aria-label={t('menu.toggleMenu')}
      >
        <Menu className="w-5 h-5 text-surface-muted" />
      </button>

      <button
        type="button"
        onClick={toggleSideNav}
        className="hidden lg:inline-flex h-10 w-10 items-center justify-center rounded-md text-surface-muted hover:bg-gold-50 hover:text-primary-800 transition-colors flex-shrink-0"
        aria-label={state.sideNavCollapsed ? t('menu.expandNavigation') : t('menu.collapseNavigation')}
        title={state.sideNavCollapsed ? t('menu.expandNavigation') : t('menu.collapseNavigation')}
      >
        {state.sideNavCollapsed ? <PanelLeftOpen className="w-4 h-4" /> : <PanelLeftClose className="w-4 h-4" />}
      </button>

      <div className="flex items-center gap-2.5 flex-shrink-0 min-w-0">
        <div className="w-9 h-9 rounded-md bg-gradient-to-br from-primary-800 to-primary-900 ring-1 ring-gold-400/50 shadow-sm flex items-center justify-center shrink-0">
          <ShoppingBag className="w-4 h-4 text-sidebar-gold" aria-hidden="true" />
        </div>
        <div className="hidden lg:block leading-none">
          <div className="font-display text-[19px] font-semibold tracking-wide text-surface-ink whitespace-nowrap">Commerce Engine</div>
          <div className="mt-1 text-xs text-gold-700 uppercase tracking-[0.16em] hidden lg:block">
            {t('topbar.brandTagline', { defaultValue: 'RICHEMONT GROUP · ADMIN CONSOLE' })}
          </div>
        </div>
        <span
          className={`inline-flex items-center px-2 py-0.5 rounded-md border text-xs font-semibold tracking-wide ${
            state.environment === 'prod'
              ? 'bg-status-error-bg text-status-error border-status-error-border'
              : 'bg-gold-50 text-gold-700 border-gold-200'
          }`}
          title={`${t('topbar.environment')}: ${state.environment.toUpperCase()}`}
        >
          {state.environment.toUpperCase()}
        </span>
      </div>

      <span className="hidden sm:block h-5 w-px bg-gold-200/80 flex-shrink-0" aria-hidden="true" />

      <div className="flex items-center gap-1 sm:gap-1.5 min-w-0 flex-1 sm:flex-none max-w-[150px] sm:max-w-[200px] lg:max-w-[220px]">
        <label className="sr-only" htmlFor="workspace-switcher">{t('workspace.selectWorkspace')}</label>
        <select
          id="workspace-switcher"
          data-testid="workspace-switcher"
          aria-label={t('workspace.selectWorkspace')}
          value={state.workspaceId || ''}
          disabled={state.loadingWorkspace || state.workspaces.length === 0}
          onChange={(e) => void setWorkspace(e.target.value)}
          title={workspace?.name || selectorPlaceholder}
          className="w-full min-w-0 truncate rounded-md border border-surface-border-strong/70 bg-surface-page/50 px-2 sm:px-2.5 py-2 sm:py-1.5 text-xs font-medium text-surface-ink hover:border-gold-300 focus:outline-none focus:ring-2 focus:ring-gold-600/70 disabled:opacity-60 transition-colors"
        >
          {state.workspaces.length === 0 && <option value="">{selectorPlaceholder}</option>}
          {state.workspaces.map((ws) => (
            <option key={ws.id} value={ws.id} title={ws.name}>{ws.name}</option>
          ))}
        </select>
        {state.currentWorkspace && (
          <span className="hidden xl:inline-flex items-center px-1.5 py-0.5 rounded bg-gold-50 text-xs font-medium text-gold-700 whitespace-nowrap border border-gold-100">
            {workspace?.type === 'group' ? t('workspace.group') : t('workspace.maison')}
          </span>
        )}
        {state.loadingWorkspace && state.workspaces.length > 0 && (
          <RefreshCw className="w-4 h-4 text-surface-muted animate-spin shrink-0" aria-hidden="true" />
        )}
      </div>

      {breadcrumb && (
        <nav aria-label={t('common.breadcrumb')} className="hidden lg:flex items-center gap-2 min-w-0 flex-1 pl-2">
          <span className="hidden xl:inline text-xs font-medium uppercase tracking-[0.12em] text-gold-700 whitespace-nowrap">
            {isGroup ? t('workspace.group') : t('workspace.maison')}
          </span>
          <span className="hidden xl:inline text-surface-muted" aria-hidden="true">/</span>
          <span className="text-xs font-medium text-surface-ink truncate">{breadcrumb}</span>
        </nav>
      )}
      {!breadcrumb && <div className="flex-1 min-w-0" aria-hidden="true" />}

      {!isGroup && (
        <div className="hidden md:block flex-shrink-0 max-w-[220px]">
          <GlobalSearch />
        </div>
      )}

      <div className="flex items-center gap-0.5 sm:gap-1 flex-shrink-0 ml-auto">
        <button
          type="button"
          onClick={cycleTheme}
          className="hidden sm:inline-flex h-10 w-10 items-center justify-center rounded-md text-surface-muted hover:bg-gold-50 hover:text-primary-800 transition-colors"
          aria-label={themeLabel}
          title={`${t('menu.theme', { defaultValue: 'Theme' })}: ${themeLabel}`}
        >
          {theme === 'system' ? <Monitor className="w-4 h-4" /> : isDark ? <Sun className="w-4 h-4" /> : <Moon className="w-4 h-4" />}
        </button>
        <button
          type="button"
          onClick={switchLanguage}
          className="hidden sm:inline-flex h-10 items-center gap-1.5 px-2 rounded-md text-xs font-medium text-surface-muted hover:bg-gold-50 hover:text-primary-800 transition-colors"
          aria-label={t('language.switch')}
          title={currentLang === 'zh' ? t('language.switchToEnglish') : t('language.switchToChinese')}
        >
          <Languages className="w-4 h-4" aria-hidden="true" />
          <span className="hidden lg:inline">{t(`language.${currentLang}`)}</span>
        </button>

        <span className="hidden sm:block h-5 w-px bg-gold-200/80 mx-0.5" aria-hidden="true" />

        <div className="relative" ref={userMenuRef}>
          <button
            ref={userButtonRef}
            type="button"
            data-testid="user-menu-button"
            onClick={() => (userMenuOpen ? setUserMenuOpen(false) : openUserMenu())}
            onKeyDown={onUserButtonKeyDown}
            className="flex items-center gap-2 rounded-md px-1 sm:px-2 min-h-[44px] hover:bg-gold-50 transition-colors"
            aria-haspopup="menu"
            aria-expanded={userMenuOpen}
            aria-label={`${t('topbar.accountMenu')}: ${username} ${roleLabel}`}
          >
            <span className="w-8 h-8 rounded-full bg-primary-800 text-sidebar-gold ring-1 ring-gold-400/40 flex items-center justify-center text-xs font-semibold flex-shrink-0">
              {getInitials(username)}
            </span>
            <span className="hidden md:flex flex-col items-start leading-tight max-w-[130px]">
              <span className="text-xs font-medium text-surface-ink truncate max-w-[120px]">{username}</span>
              <span className="text-xs text-surface-muted truncate max-w-[120px]">{roleLabel}</span>
            </span>
            <ChevronDown className={`w-3.5 h-3.5 text-surface-muted hidden sm:block transition-transform ${userMenuOpen ? 'rotate-180' : ''}`} aria-hidden="true" />
          </button>

          {userMenuOpen && (
            <div
              role="menu"
              aria-label={t('topbar.accountMenu')}
              onKeyDown={onMenuKeyDown}
              className="absolute right-0 top-full mt-2 w-64 max-w-[calc(100vw-16px)] rounded-lg border border-surface-border bg-surface-card shadow-lg z-50 overflow-hidden"
            >
              <div className="px-4 py-3 border-b border-surface-border">
                <div className="text-sm font-semibold text-surface-ink truncate">{username || t('menu.guest')}</div>
                <div className="text-xs text-surface-muted mt-0.5">{roleLabel}</div>
                <div className="text-xs text-surface-muted mt-1 truncate">{workspace?.name || '-'}</div>
              </div>
              <div className="p-1.5 space-y-0.5">
                <button
                  ref={(el) => { menuItemRefs.current[0] = el }}
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setUserMenuOpen(false)
                    switchLanguage()
                  }}
                  className="w-full min-h-[40px] flex items-center gap-2 px-3 py-2 rounded-md text-sm text-surface-ink hover:bg-gold-50 sm:hidden"
                >
                  <Languages className="w-4 h-4" aria-hidden="true" />
                  {currentLang === 'zh' ? t('language.en') : t('language.zh')}
                </button>
                <button
                  ref={(el) => { menuItemRefs.current[1] = el }}
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setUserMenuOpen(false)
                    cycleTheme()
                  }}
                  className="w-full min-h-[40px] flex items-center gap-2 px-3 py-2 rounded-md text-sm text-surface-ink hover:bg-gold-50 sm:hidden"
                >
                  {theme === 'system' ? <Monitor className="w-4 h-4" aria-hidden="true" /> : isDark ? <Sun className="w-4 h-4" aria-hidden="true" /> : <Moon className="w-4 h-4" aria-hidden="true" />}
                  {themeLabel}
                </button>
                <button
                  ref={(el) => { menuItemRefs.current[2] = el }}
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setUserMenuOpen(false)
                    void logout()
                  }}
                  className="w-full min-h-[40px] flex items-center gap-2 px-3 py-2 rounded-lg text-sm text-surface-ink hover:bg-status-error-bg hover:text-status-error transition-colors"
                >
                  <LogOut className="w-4 h-4" aria-hidden="true" />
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
