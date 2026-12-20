import { useState, useCallback } from 'react'
import { useTranslation } from 'react-i18next'
import TopBar from './TopBar'
import PortalNav from './PortalNav'

interface ConsoleLayoutProps {
  children: React.ReactNode
}

export default function ConsoleLayout({ children }: ConsoleLayoutProps) {
  const { t } = useTranslation()
  const [mobileOpen, setMobileOpen] = useState(false)

  const toggleMobile = useCallback(() => {
    setMobileOpen((prev) => !prev)
  }, [])
  const closeMobile = useCallback(() => {
    setMobileOpen(false)
  }, [])

  return (
    <div className="min-h-screen bg-surface-page text-surface-ink">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-[120] focus:rounded-md focus:border focus:border-surface-border focus:bg-surface-card focus:px-3 focus:py-2 focus:text-surface-ink"
      >
        {t('common.skipToContent', { defaultValue: 'Skip to main content' })}
      </a>
      <TopBar onMenuToggle={toggleMobile} />
      <PortalNav mobileOpen={mobileOpen} onMobileClose={closeMobile} />
      <main id="main-content" className="pt-[var(--shell-offset)] transition-[margin] duration-200 ease-in-out">
        <div className="mx-auto min-w-0 max-w-[1400px] p-4 sm:p-6 lg:p-8">{children}</div>
      </main>
    </div>
  )
}
