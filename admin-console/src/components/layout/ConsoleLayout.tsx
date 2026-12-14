import { useState, useCallback } from 'react'
import TopBar from './TopBar'
import AppMenu from '../AppMenu'

interface ConsoleLayoutProps {
  children: React.ReactNode
  environment?: 'dev' | 'sit' | 'pre' | 'prod'
}

export default function ConsoleLayout({ children, environment = 'dev' }: ConsoleLayoutProps) {
  const [sideNavCollapsed, setSideNavCollapsed] = useState(() => {
    const stored = localStorage.getItem('sidenav-collapsed')
    return stored === 'true'
  })
  const [mobileOpen, setMobileOpen] = useState(false)

  const toggleSideNav = useCallback(() => {
    setSideNavCollapsed(prev => {
      const next = !prev
      localStorage.setItem('sidenav-collapsed', String(next))
      return next
    })
  }, [])

  const toggleMobile = useCallback(() => {
    setMobileOpen(prev => !prev)
  }, [])

  const sideNavWidth = sideNavCollapsed ? 64 : 256

  return (
    <div className="min-h-screen bg-slate-50 dark:bg-slate-900">
      {/* Top Bar */}
      <TopBar
        onMenuToggle={toggleMobile}
        environment={environment}
      />

      {/* Side Navigation */}
      <div
        className="fixed left-0 top-14 bottom-0 z-30 hidden lg:block transition-all duration-200 ease-in-out"
        style={{ width: sideNavWidth }}
      >
        <AppMenu
          collapsed={sideNavCollapsed}
        />
      </div>

      {/* Mobile Side Navigation */}
      <div className="lg:hidden">
        <AppMenu
          mobileOpen={mobileOpen}
          onMobileClose={() => setMobileOpen(false)}
        />
      </div>

      {/* Collapse Toggle (desktop, floating) */}
      <button
        onClick={toggleSideNav}
        className="hidden lg:flex fixed z-30 items-center justify-center w-6 h-6 rounded-full bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm hover:shadow transition-shadow"
        style={{
          left: sideNavWidth - 12,
          top: 72,
        }}
        aria-label={sideNavCollapsed ? 'Expand navigation' : 'Collapse navigation'}
      >
        <svg
          className={`w-3 h-3 text-slate-500 transition-transform duration-200 ${sideNavCollapsed ? 'rotate-180' : ''}`}
          fill="none"
          viewBox="0 0 24 24"
          stroke="currentColor"
        >
          <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M15 19l-7-7 7-7" />
        </svg>
      </button>

      {/* Main Content */}
      <main
        className="pt-14 transition-all duration-200 ease-in-out"
        style={{
          marginLeft: typeof window !== 'undefined' && window.innerWidth >= 1024 ? sideNavWidth : 0,
        }}
      >
        <div className="p-6">
          {children}
        </div>
      </main>
    </div>
  )
}
