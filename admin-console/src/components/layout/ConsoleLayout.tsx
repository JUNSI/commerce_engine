import { useState, useCallback, useEffect, useRef } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import TopBar from './TopBar'
import SideNav from './SideNav'
import { PageTitleProvider } from '@/contexts/PageTitleContext'
import { useConsole } from '@/contexts/ConsoleContext'

interface ConsoleLayoutProps {
  children: React.ReactNode
}

const SIDEBAR_STORAGE_KEY = 'ce:ui.sidebar.collapsed'

function readInitialSidebarCollapsed(): boolean {
  try {
    const stored = localStorage.getItem(SIDEBAR_STORAGE_KEY)
    if (stored !== null) return stored === 'true'
  } catch {
    // ignore storage access failures
  }
  return typeof window !== 'undefined' && window.innerWidth < 1280
}

export default function ConsoleLayout({ children }: ConsoleLayoutProps) {
  const { t } = useTranslation()
  const { state } = useConsole()
  const location = useLocation()
  const navigate = useNavigate()
  const [mobileOpen, setMobileOpen] = useState(false)
  const [collapsed, setCollapsed] = useState(readInitialSidebarCollapsed)
  const previousWorkspaceIdRef = useRef<string | null>(state.workspaceId ?? null)

  // Workspace-scoped record detail URLs (e.g. /oc/orders/:id) belong to the previous
  // workspace; return to the list instead of requesting another workspace's record.
  useEffect(() => {
    const previous = previousWorkspaceIdRef.current
    const next = state.workspaceId ?? null
    previousWorkspaceIdRef.current = next
    if (previous && next && previous !== next && /^\/oc\/orders\/[^/]+\/?$/.test(location.pathname)) {
      navigate('/commerce?tab=orders', { replace: true })
    }
  }, [state.workspaceId, location.pathname, navigate])

  useEffect(() => {
    try {
      if (localStorage.getItem(SIDEBAR_STORAGE_KEY) === null) {
        localStorage.setItem(SIDEBAR_STORAGE_KEY, String(collapsed))
      }
    } catch {
      // ignore storage access failures
    }
  }, [collapsed])

  const toggleMobile = useCallback(() => {
    setMobileOpen((prev) => !prev)
  }, [])
  const closeMobile = useCallback(() => {
    setMobileOpen(false)
  }, [])
  const toggleCollapsed = useCallback(() => {
    setCollapsed((prev) => {
      const next = !prev
      try {
        localStorage.setItem(SIDEBAR_STORAGE_KEY, String(next))
      } catch {
        // ignore storage access failures
      }
      return next
    })
  }, [])

  return (
    <PageTitleProvider>
    <div className="min-h-screen bg-surface-page text-surface-ink">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-[120] focus:rounded-md focus:border focus:border-surface-border focus:bg-surface-card focus:px-3 focus:py-2 focus:text-surface-ink"
      >
        {t('common.skipToContent', { defaultValue: 'Skip to main content' })}
      </a>
      <SideNav
        collapsed={collapsed}
        mobileOpen={mobileOpen}
        onMobileClose={closeMobile}
      />
      <div
        className={`min-h-screen min-w-0 transition-[padding] duration-200 ease-in-out ${
          collapsed ? 'lg:pl-[var(--sidenav-rail)]' : 'lg:pl-[var(--sidenav-w)]'
        }`}
      >
        <TopBar onMenuToggle={toggleMobile} collapsed={collapsed} onToggleCollapsed={toggleCollapsed} />
        <main id="main-content">
          <div className="mx-auto min-w-0 max-w-[1440px] p-4 sm:p-6 lg:p-8">{children}</div>
        </main>
      </div>
    </div>
    </PageTitleProvider>
  )
}
