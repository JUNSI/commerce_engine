import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useLocation } from 'react-router-dom'
import {
  Menu,
  LogOut,
  ChevronDown,
  ChevronRight,
  Languages,
  Sun,
  Moon,
  Monitor,
  Heart,
  ClipboardList,
  HelpCircle,
  PanelLeftClose,
  PanelLeftOpen,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'
import { getToken, parseToken } from '@/services/auth'
import { useTheme } from '@/hooks/useTheme'
import { useRoles } from '@/hooks/useRoles'
import { matchRouteMeta } from '@/config/routes'
import GlobalSearch from '@/components/GlobalSearch'
import { hasPermission } from '@/services/permissions'
import { usePageTitle } from '@/contexts/PageTitleContext'

interface TopBarProps {
  onMenuToggle?: () => void
  collapsed?: boolean
  onToggleCollapsed?: () => void
}

function getInitials(name: string): string {
  if (!name) return '?'
  const parts = name.trim().split(/[\s._-]+/).filter(Boolean)
  if (parts.length >= 2) return `${parts[0][0]}${parts[1][0]}`.toUpperCase()
  return name.slice(0, 2).toUpperCase()
}

export default function TopBar({ onMenuToggle, collapsed = false, onToggleCollapsed }: TopBarProps) {
  const { t, i18n } = useTranslation()
  const location = useLocation()
  const { state, logout, setLanguage } = useConsole()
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
  const routeMeta = matchRouteMeta(location.pathname)
  const pageLabel = routeMeta ? t(routeMeta.breadcrumbKey || routeMeta.titleKey) : ''
  const pageTitle = usePageTitle()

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

  useEffect(() => {
    setUserMenuOpen(false)
  }, [location.pathname])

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
      className="sticky top-0 z-30 flex h-[var(--topbar-h)] w-full items-center gap-2 border-b border-surface-border bg-surface-card px-3 text-surface-ink sm:gap-3 sm:px-5"
      style={{ height: 'var(--topbar-h)' }}
    >
      <button
        type="button"
        onClick={onMenuToggle}
        data-testid="mobile-menu-button"
        className="lg:hidden inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-md text-surface-secondary transition-colors hover:bg-surface-subtle hover:text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info"
        aria-label={t('menu.toggleMenu')}
      >
        <Menu className="h-5 w-5" aria-hidden="true" />
      </button>

      {onToggleCollapsed && (
        <button
          type="button"
          onClick={onToggleCollapsed}
          data-testid="sidebar-toggle-button"
          aria-label={collapsed ? t('sidebar.expand') : t('sidebar.collapse')}
          title={collapsed ? t('sidebar.expand') : t('sidebar.collapse')}
          className="hidden lg:inline-flex h-10 w-10 shrink-0 items-center justify-center rounded-md text-surface-secondary transition-colors hover:bg-surface-subtle hover:text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info"
        >
          {collapsed
            ? <PanelLeftOpen className="h-[18px] w-[18px]" aria-hidden="true" />
            : <PanelLeftClose className="h-[18px] w-[18px]" aria-hidden="true" />}
        </button>
      )}

      {pageTitle?.title ? (
        <div className="flex min-w-0 flex-1 items-center gap-2">
          <div className="min-w-0">
            <div className="flex items-center gap-1.5 truncate text-xs leading-tight text-surface-muted">
              {workspace?.name && <span className="hidden max-w-[150px] truncate sm:inline">{workspace.name}</span>}
              {workspace?.name && pageTitle.eyebrow && (
                <ChevronRight className="hidden h-3 w-3 shrink-0 text-surface-muted sm:block" aria-hidden="true" />
              )}
              {pageTitle.eyebrow && <span className="truncate">{pageTitle.eyebrow}</span>}
            </div>
            <h1 className="truncate font-display text-[17px] font-semibold leading-tight text-surface-ink sm:text-[20px]">
              {pageTitle.title}
            </h1>
          </div>
        </div>
      ) : (
        <nav
          aria-label={t('topbar.breadcrumb', { defaultValue: 'Breadcrumb' })}
          className="flex min-w-0 flex-1 items-center gap-1.5 text-sm"
        >
          {workspace?.name && (
            <>
              <span className="hidden max-w-[190px] truncate text-surface-muted sm:inline">{workspace.name}</span>
              <ChevronRight className="hidden h-3.5 w-3.5 shrink-0 text-surface-muted sm:block" aria-hidden="true" />
            </>
          )}
          <span className="truncate font-medium text-surface-ink">{pageLabel}</span>
        </nav>
      )}

      <div className="hidden items-center md:flex">
        <GlobalSearch variant="nav" workspaceScope={isGroup ? 'group' : 'maison'} />
      </div>

      <div className="ml-auto flex shrink-0 items-center gap-0.5 sm:gap-1.5">
        <Link
          to="/dashboard#my-items"
          className="hidden xl:inline-flex min-h-[40px] items-center gap-1.5 whitespace-nowrap rounded-md px-2.5 py-2 text-sm text-surface-secondary transition-colors hover:bg-surface-subtle hover:text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info"
        >
          <ClipboardList className="h-4 w-4" aria-hidden="true" />
          <span>{t('topbar.myTasks', { defaultValue: 'My tasks' })}</span>
        </Link>
        <Link
          to="/dashboard#my-favourites"
          className="hidden xl:inline-flex min-h-[40px] items-center gap-1.5 whitespace-nowrap rounded-md px-2.5 py-2 text-sm text-surface-secondary transition-colors hover:bg-surface-subtle hover:text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info"
        >
          <Heart className="h-4 w-4" aria-hidden="true" />
          <span>{t('topbar.myFavourites', { defaultValue: 'My favourites' })}</span>
        </Link>

        <span className="hidden h-5 w-px bg-surface-border sm:block" aria-hidden="true" />

        {state.environment && (
          <span
            className="hidden lg:inline-flex items-center rounded border border-surface-border bg-surface-subtle px-1.5 py-0.5 text-xs font-semibold tracking-wide text-surface-muted"
            title={t('sidebar.environment')}
          >
            {state.environment.toUpperCase()}
          </span>
        )}

        {hasPermission(effectiveRoles, 'dp:api:view') && (
          <Link
            to="/devportal/apis"
            aria-label={t('portal.getSupport')}
            title={t('portal.getSupport')}
            className="inline-flex h-10 w-10 shrink-0 items-center justify-center rounded-md text-surface-secondary transition-colors hover:bg-surface-subtle hover:text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info"
          >
            <HelpCircle className="h-[18px] w-[18px]" aria-hidden="true" />
          </Link>
        )}

        <button
          type="button"
          onClick={cycleTheme}
          className="hidden sm:inline-flex h-10 w-10 items-center justify-center rounded-md text-surface-secondary transition-colors hover:bg-surface-subtle hover:text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info"
          aria-label={themeLabel}
          title={`${t('menu.theme', { defaultValue: 'Theme' })}: ${themeLabel}`}
        >
          {theme === 'system' ? <Monitor className="h-4 w-4" aria-hidden="true" /> : isDark ? <Sun className="h-4 w-4" aria-hidden="true" /> : <Moon className="h-4 w-4" aria-hidden="true" />}
        </button>
        <button
          type="button"
          onClick={switchLanguage}
          className="hidden sm:inline-flex h-10 items-center gap-1.5 rounded-md px-2 text-xs font-medium text-surface-secondary transition-colors hover:bg-surface-subtle hover:text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info"
          aria-label={t('language.switch')}
          title={currentLang === 'zh' ? t('language.switchToEnglish') : t('language.switchToChinese')}
        >
          <Languages className="h-4 w-4" aria-hidden="true" />
          <span className="hidden lg:inline">{t(`language.${currentLang}`)}</span>
        </button>

        <div className="relative" ref={userMenuRef}>
          <button
            ref={userButtonRef}
            type="button"
            data-testid="user-menu-button"
            onClick={() => (userMenuOpen ? setUserMenuOpen(false) : openUserMenu())}
            onKeyDown={onUserButtonKeyDown}
            className="flex min-h-[44px] items-center gap-2 rounded-md px-1 text-surface-ink transition-colors hover:bg-surface-subtle sm:px-2 focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info"
            aria-haspopup="menu"
            aria-expanded={userMenuOpen}
            aria-label={`${t('topbar.accountMenu')}: ${username} ${roleLabel}`}
          >
            <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-primary-700 text-xs font-semibold text-white">
              {getInitials(username)}
            </span>
            <span className="hidden max-w-[140px] flex-col items-start leading-tight md:flex">
              <span className="max-w-[130px] truncate text-xs font-semibold text-surface-ink">{username}</span>
              <span className="max-w-[130px] truncate text-xs text-surface-muted">{roleLabel}</span>
            </span>
            <ChevronDown className={`hidden h-3.5 w-3.5 text-surface-muted transition-transform sm:block ${userMenuOpen ? 'rotate-180' : ''}`} aria-hidden="true" />
          </button>

          {userMenuOpen && (
            <div
              role="menu"
              aria-label={t('topbar.accountMenu')}
              onKeyDown={onMenuKeyDown}
              className="absolute right-0 top-full z-50 mt-2 w-64 max-w-[calc(100vw-16px)] overflow-hidden rounded-md border border-surface-border bg-surface-card text-surface-ink shadow-lg"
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
                  <Languages className="h-4 w-4" aria-hidden="true" />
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
                  {theme === 'system' ? <Monitor className="h-4 w-4" aria-hidden="true" /> : isDark ? <Sun className="h-4 w-4" aria-hidden="true" /> : <Moon className="h-4 w-4" aria-hidden="true" />}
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
                  <LogOut className="h-4 w-4" aria-hidden="true" />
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
