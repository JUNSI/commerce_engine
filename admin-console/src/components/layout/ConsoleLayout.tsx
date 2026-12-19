import { useState, useCallback } from 'react'
import { useTranslation } from 'react-i18next'
import TopBar from './TopBar'
import AppMenu from '../AppMenu'
import { useConsole } from '@/contexts/ConsoleContext'

interface ConsoleLayoutProps {
  children: React.ReactNode
}

export default function ConsoleLayout({ children }: ConsoleLayoutProps) {
  const { t } = useTranslation()
  const { state } = useConsole()
  const [mobileOpen, setMobileOpen] = useState(false)

  const toggleMobile = useCallback(() => {
    setMobileOpen((prev) => !prev)
  }, [])

  return (
    <div className="min-h-screen bg-surface-page text-surface-ink">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-[120] focus:px-3 focus:py-2 focus:rounded-lg focus:bg-surface-card focus:text-surface-ink focus:border focus:border-surface-border"
      >
        {t('common.skipToContent', { defaultValue: 'Skip to main content' })}
      </a>
      <TopBar onMenuToggle={toggleMobile} />

      <div className="fixed left-0 top-[var(--topbar-h)] bottom-0 z-30 hidden lg:block">
        <AppMenu collapsed={state.sideNavCollapsed} />
      </div>

      {mobileOpen && (
        <div className="lg:hidden">
          <AppMenu mobileOpen={mobileOpen} onMobileClose={() => setMobileOpen(false)} />
        </div>
      )}

      <main
        id="main-content"
        className={`pt-[var(--topbar-h)] transition-[margin] duration-200 ease-in-out ${
          state.sideNavCollapsed ? 'lg:ml-[var(--sidenav-rail)]' : 'lg:ml-[var(--sidenav-w)]'
        }`}
        style={{ paddingTop: 'var(--topbar-h)' }}
      >
        <div className="p-4 sm:p-6 lg:p-6 xl:p-8 max-w-[1600px] mx-auto min-w-0">{children}</div>
      </main>
    </div>
  )
}
