import { useState, useCallback, useEffect } from 'react'
import TopBar from './TopBar'
import AppMenu from '../AppMenu'
import { useConsole } from '@/contexts/ConsoleContext'
import { layout } from '@/tokens'

interface ConsoleLayoutProps {
  children: React.ReactNode
}

export default function ConsoleLayout({ children }: ConsoleLayoutProps) {
  const { state } = useConsole()
  const [mobileOpen, setMobileOpen] = useState(false)
  const [isDesktop, setIsDesktop] = useState(() =>
    typeof window === 'undefined' ? true : window.innerWidth >= layout.breakpointDesktop
  )

  useEffect(() => {
    const onResize = () => setIsDesktop(window.innerWidth >= layout.breakpointDesktop)
    window.addEventListener('resize', onResize)
    return () => window.removeEventListener('resize', onResize)
  }, [])

  const toggleMobile = useCallback(() => {
    setMobileOpen(prev => !prev)
  }, [])

  const sideNavWidth = state.sideNavCollapsed ? layout.sideNavCollapsedWidth : layout.sideNavWidth

  return (
    <div className="min-h-screen bg-surface-page dark:bg-slate-950">
      <TopBar onMenuToggle={toggleMobile} />

      <div
        className="fixed left-0 top-[60px] bottom-0 z-30 hidden lg:block transition-all duration-200 ease-in-out"
        style={{ width: sideNavWidth }}
      >
        <AppMenu collapsed={state.sideNavCollapsed} />
      </div>

      {mobileOpen && (
        <div className="lg:hidden">
          <AppMenu
            mobileOpen={mobileOpen}
            onMobileClose={() => setMobileOpen(false)}
          />
        </div>
      )}

      <main
        className="pt-[60px] transition-all duration-200 ease-in-out"
        style={{ marginLeft: isDesktop ? sideNavWidth : 0 }}
      >
        <div className="p-4 sm:p-6 lg:p-8">
          {children}
        </div>
      </main>
    </div>
  )
}
