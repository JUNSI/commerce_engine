import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import {
  Menu,
  LogOut,
  ChevronDown,
  Languages,
  Sun,
  Moon,
  Monitor,
  Heart,
  ClipboardList,
  Bell,
  RefreshCw,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'
import { getToken, parseToken } from '@/services/auth'
import { useTheme } from '@/hooks/useTheme'
import { useRoles } from '@/hooks/useRoles'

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
  const { state, setWorkspace, logout, setLanguage } = useConsole()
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

  const themeLabel = theme === 'system'
    ? t('menu.themeSystem', { defaultValue: 'Follow system' })
    : isDark
      ? t('menu.lightMode')
      : t('menu.darkMode')

  return (
    <header
      className="fixed top-0 left-0 right-0 h-[var(--topbar-h)] bg-primary-700 text-white z-50 flex items-center px-3 sm:px-5 gap-2 sm:gap-4 shadow-sm"
      style={{ height: 'var(--topbar-h)' }}
    >
      <button
        type="button"
        onClick={onMenuToggle}
        data-testid="mobile-menu-button"
        className="lg:hidden inline-flex h-11 w-11 items-center justify-center rounded-md text-white/90 hover:bg-white/10 transition-colors flex-shrink-0"
        aria-label={t('menu.toggleMenu')}
      >
        <Menu className="w-5 h-5" aria-hidden="true" />
      </button>

      <Link
        to="/dashboard"
        className="flex items-center gap-2.5 sm:gap-3 min-w-0 flex-shrink-0 rounded-md focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-300"
        aria-label={t('topbar.brandHome', { defaultValue: 'Commerce Engine home' })}
      >
        <span className="font-display text-[30px] leading-none font-semibold tracking-tight text-white" aria-hidden="true">R</span>
        <span className="hidden sm:block h-6 w-px bg-white/25" aria-hidden="true" />
        <span className="hidden sm:flex flex-col leading-none min-w-0">
          <span className="text-xs font-semibold uppercase tracking-[0.2em] text-sidebar-gold">Richemont</span>
          <span className="mt-1 font-display text-[19px] font-semibold tracking-wide text-white whitespace-nowrap">Commerce Engine</span>
        </span>
        <span
          className={`hidden md:inline-flex items-center px-2 py-0.5 rounded-md border text-xs font-semibold tracking-wide ${
            state.environment === 'prod'
              ? 'bg-status-error-solid text-white border-status-error-solid'
              : 'bg-white/10 text-white/90 border-white/20'
          }`}
          title={`${t('topbar.environment')}: ${state.environment.toUpperCase()}`}
        >
          {state.environment.toUpperCase()}
        </span>
      </Link>

      <span className="hidden sm:block h-6 w-px bg-white/20 flex-shrink-0" aria-hidden="true" />
      <div className="hidden sm:flex items-center gap-1.5 min-w-0 max-w-[190px] lg:max-w-[220px]">
        <label className="sr-only" htmlFor="workspace-switcher">{t('workspace.selectWorkspace')}</label>
        <select
          id="workspace-switcher"
          data-testid="workspace-switcher"
          aria-label={t('workspace.selectWorkspace')}
          value={state.workspaceId || ''}
          disabled={state.loadingWorkspace || state.workspaces.length === 0}
          onChange={(e) => void setWorkspace(e.target.value)}
          title={workspace?.name || t('workspace.selectWorkspace')}
          className="w-full min-w-0 truncate rounded-md border border-white/25 bg-white/10 px-2.5 py-1.5 text-xs font-medium text-white transition-colors hover:border-white/45 focus:outline-none focus:ring-2 focus:ring-gold-300 disabled:opacity-60"
        >
          {state.workspaces.length === 0 && <option value="" className="bg-surface-card text-surface-ink">{t('common.loading')}</option>}
          {state.workspaces.map((ws) => (
            <option key={ws.id} value={ws.id} title={ws.name} className="bg-surface-card text-surface-ink">{ws.name}</option>
          ))}
        </select>
        {state.loadingWorkspace && state.workspaces.length > 0 && (
          <RefreshCw className="h-4 w-4 shrink-0 animate-spin text-white/75" aria-hidden="true" />
        )}
      </div>

      <div className="ml-auto flex items-center gap-0.5 sm:gap-1.5 flex-shrink-0">
        <Link
          to="/dashboard#my-items"
          className="hidden md:inline-flex min-h-[40px] items-center gap-1.5 rounded-md px-2.5 py-2 text-sm text-white/85 transition-colors hover:bg-white/10 hover:text-white"
        >
          <ClipboardList className="h-4 w-4" aria-hidden="true" />
          <span className="whitespace-nowrap">{t('topbar.myTasks', { defaultValue: 'My tasks' })}</span>
        </Link>
        <Link
          to="/dashboard#my-favourites"
          className="hidden md:inline-flex min-h-[40px] items-center gap-1.5 rounded-md px-2.5 py-2 text-sm text-white/85 transition-colors hover:bg-white/10 hover:text-white"
        >
          <Heart className="h-4 w-4" aria-hidden="true" />
          <span className="whitespace-nowrap">{t('topbar.myFavourites', { defaultValue: 'My favourites' })}</span>
        </Link>
        <Link
          to="/dashboard#my-items"
          className="md:hidden inline-flex h-10 w-10 items-center justify-center rounded-md text-white/85 transition-colors hover:bg-white/10 hover:text-white"
          aria-label={t('topbar.myTasks', { defaultValue: 'My tasks' })}
        >
          <Bell className="h-4 w-4" aria-hidden="true" />
        </Link>

        <span className="hidden sm:block h-5 w-px bg-white/20 mx-0.5" aria-hidden="true" />

        <button
          type="button"
          onClick={cycleTheme}
          className="hidden sm:inline-flex h-10 w-10 items-center justify-center rounded-md text-white/85 transition-colors hover:bg-white/10 hover:text-white"
          aria-label={themeLabel}
          title={`${t('menu.theme', { defaultValue: 'Theme' })}: ${themeLabel}`}
        >
          {theme === 'system' ? <Monitor className="w-4 h-4" aria-hidden="true" /> : isDark ? <Sun className="w-4 h-4" aria-hidden="true" /> : <Moon className="w-4 h-4" aria-hidden="true" />}
        </button>
        <button
          type="button"
          onClick={switchLanguage}
          className="hidden sm:inline-flex h-10 items-center gap-1.5 rounded-md px-2 text-xs font-medium text-white/85 transition-colors hover:bg-white/10 hover:text-white"
          aria-label={t('language.switch')}
          title={currentLang === 'zh' ? t('language.switchToEnglish') : t('language.switchToChinese')}
        >
          <Languages className="w-4 h-4" aria-hidden="true" />
          <span className="hidden lg:inline">{t(`language.${currentLang}`)}</span>
        </button>

        <div className="relative" ref={userMenuRef}>
          <button
            ref={userButtonRef}
            type="button"
            data-testid="user-menu-button"
            onClick={() => (userMenuOpen ? setUserMenuOpen(false) : openUserMenu())}
            onKeyDown={onUserButtonKeyDown}
            className="flex min-h-[44px] items-center gap-2 rounded-md px-1 sm:px-2 text-white transition-colors hover:bg-white/10"
            aria-haspopup="menu"
            aria-expanded={userMenuOpen}
            aria-label={`${t('topbar.accountMenu')}: ${username} ${roleLabel}`}
          >
            <span className="flex h-8 w-8 flex-shrink-0 items-center justify-center rounded-full bg-sidebar-ink text-xs font-semibold text-primary-900">
              {getInitials(username)}
            </span>
            <span className="hidden md:flex max-w-[140px] flex-col items-start leading-tight">
              <span className="max-w-[130px] truncate text-xs font-medium text-white">{username}</span>
              <span className="max-w-[130px] truncate text-xs text-white/70">{roleLabel}</span>
            </span>
            <ChevronDown className={`hidden h-3.5 w-3.5 text-white/70 transition-transform sm:block ${userMenuOpen ? 'rotate-180' : ''}`} aria-hidden="true" />
          </button>

          {userMenuOpen && (
            <div
              role="menu"
              aria-label={t('topbar.accountMenu')}
              onKeyDown={onMenuKeyDown}
              className="absolute right-0 top-full z-50 mt-2 w-64 max-w-[calc(100vw-16px)] overflow-hidden rounded-lg border border-surface-border bg-surface-card text-surface-ink shadow-lg"
            >
              <div className="border-b border-surface-border px-4 py-3">
                <div className="truncate text-sm font-semibold text-surface-ink">{username || t('menu.guest')}</div>
                <div className="mt-0.5 text-xs text-surface-muted">{roleLabel}</div>
                <div className="mt-1 truncate text-xs text-surface-muted">{workspace?.name || '-'}</div>
              </div>
              <div className="space-y-0.5 p-1.5">
                <button
                  ref={(el) => { menuItemRefs.current[0] = el }}
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setUserMenuOpen(false)
                    switchLanguage()
                  }}
                  className="flex min-h-[40px] w-full items-center gap-2 rounded-md px-3 py-2 text-sm text-surface-ink hover:bg-surface-subtle sm:hidden"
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
                  className="flex min-h-[40px] w-full items-center gap-2 rounded-md px-3 py-2 text-sm text-surface-ink hover:bg-surface-subtle sm:hidden"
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
                  className="flex min-h-[40px] w-full items-center gap-2 rounded-md px-3 py-2 text-sm text-surface-ink transition-colors hover:bg-status-error-bg hover:text-status-error"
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
