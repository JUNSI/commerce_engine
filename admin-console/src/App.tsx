import { Routes, Route, Navigate, useLocation } from 'react-router-dom'
import AppMenu from './components/AppMenu'
import DegradedBanner from './components/DegradedBanner'
import PermissionGuard from './components/PermissionGuard'
import Dashboard from './pages/Dashboard'
import Login from './pages/Login'
import OCPage from './pages/oc'
import ICPage from './pages/ic'
import AdapterGovernancePage from './pages/ic/AdapterGovernancePage'
import AdapterTypePage from './pages/ic/AdapterTypePage'
import SCPage from './pages/sc'
import DCPage from './pages/dc'
import DevPortalPage from './pages/devportal'
import AVPage from './pages/av'
import SagaManagementPage from './pages/sc/SagaManagementPage'
import SagaDesignerPage from './pages/sc/SagaDesignerPage'
import { useState, useEffect } from 'react'
import api from './services/api'
import { isSessionTimedOut, clearAuth, updateLastActivity } from './services/auth'
import { useTheme } from './hooks/useTheme'
import { Menu } from 'lucide-react'

function useAuth() {
  const [isLoggedIn, setIsLoggedIn] = useState(false)
  const [checked, setChecked] = useState(false)

  useEffect(() => {
    const token = localStorage.getItem('access_token')
    setIsLoggedIn(!!token)
    setChecked(true)
  }, [])

  return { isLoggedIn, checked }
}

function useSessionTimeout() {
  useEffect(() => {
    const events = ['mousedown', 'keydown', 'touchstart', 'scroll']
    const handleActivity = () => updateLastActivity()
    events.forEach(e => window.addEventListener(e, handleActivity))

    const interval = setInterval(() => {
      if (isSessionTimedOut()) {
        clearAuth()
        window.location.href = '/login?reason=timeout'
      }
    }, 60_000) // check every minute

    return () => {
      events.forEach(e => window.removeEventListener(e, handleActivity))
      clearInterval(interval)
    }
  }, [])
}

function ProtectedRoute({ children }: { children: React.ReactNode }) {
  const { isLoggedIn, checked } = useAuth()
  const location = useLocation()

  if (!checked) {
    return (
      <div className="min-h-screen flex items-center justify-center bg-slate-50 dark:bg-slate-900 transition-colors">
        <div className="text-sm text-slate-500">Loading...</div>
      </div>
    )
  }

  if (!isLoggedIn) {
    return <Navigate to="/login" state={{ from: location }} replace />
  }

  return <>{children}</>
}

function AppLayout() {
  useSessionTimeout()
  useTheme()
  const [degradedSources, setDegradedSources] = useState<string[]>([])
  const [sidebarOpen, setSidebarOpen] = useState(false)

  useEffect(() => {
    const interceptor = api.interceptors.response.use(
      (response) => response,
      (error) => {
        if (error.response?.status === 503) {
          const source = error.config?.url?.split('/')[3] || 'unknown'
          setDegradedSources((prev) =>
            prev.includes(source) ? prev : [...prev, source]
          )
        }
        if (error.response?.status === 401) {
          localStorage.removeItem('access_token')
          localStorage.removeItem('user_roles')
          localStorage.removeItem('user_id')
          window.location.href = '/login'
        }
        return Promise.reject(error)
      }
    )
    return () => {
      api.interceptors.response.eject(interceptor)
    }
  }, [])

  return (
    <div className="flex min-h-screen bg-slate-50 dark:bg-slate-900 transition-colors">
      <AppMenu mobileOpen={sidebarOpen} onMobileClose={() => setSidebarOpen(false)} />
      <main className="flex-1 lg:ml-64">
        {/* Mobile top bar */}
        <div className="lg:hidden flex items-center justify-between px-4 py-3 bg-white dark:bg-slate-800 border-b border-slate-200 dark:border-slate-700 sticky top-0 z-30">
          <button
            onClick={() => setSidebarOpen(true)}
            className="p-2 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-700 transition-colors"
            aria-label="Open menu"
          >
            <Menu className="w-5 h-5 text-slate-600 dark:text-slate-300" />
          </button>
          <span className="text-sm font-semibold text-slate-700 dark:text-slate-200">Commerce Engine</span>
        </div>
        <div className="w-full px-4 lg:px-8 py-4 lg:py-8">
          <div className="hidden lg:flex items-center justify-between mb-6">
            <div />
          </div>
          {degradedSources.map((source) => (
            <DegradedBanner key={source} source={source} />
          ))}
          <Routes>
            <Route path="/" element={<Dashboard />} />
            <Route path="/dashboard" element={<Dashboard />} />
            <Route path="/oc/*" element={
              <PermissionGuard permission="oc:order:view"><OCPage /></PermissionGuard>
            } />
            <Route path="/ic/oms" element={
              <PermissionGuard permission="ic:adapter:view"><ICPage /></PermissionGuard>
            } />
            <Route path="/ic/adapters/:type" element={
              <PermissionGuard permission="ic:adapter:view"><AdapterTypePage /></PermissionGuard>
            } />
            <Route path="/ic/adapters" element={
              <PermissionGuard permission="ic:adapter:view"><AdapterGovernancePage /></PermissionGuard>
            } />
            <Route path="/ic" element={<Navigate to="/ic/oms" replace />} />
            <Route path="/sc/saga-management" element={
              <PermissionGuard permission="sc:config:view"><SagaManagementPage /></PermissionGuard>
            } />
            <Route path="/sc/saga-designer" element={
              <PermissionGuard permission="sc:config:view"><SagaDesignerPage /></PermissionGuard>
            } />
            <Route path="/sc/*" element={
              <PermissionGuard permission="sc:config:view"><SCPage /></PermissionGuard>
            } />
            <Route path="/dc/*" element={
              <PermissionGuard permission="dc:dashboard:view"><DCPage /></PermissionGuard>
            } />
            <Route path="/devportal/*" element={
              <PermissionGuard permission="dp:api:view"><DevPortalPage /></PermissionGuard>
            } />
            <Route path="/av/*" element={
              <PermissionGuard permission="av:view"><AVPage /></PermissionGuard>
            } />
          </Routes>
        </div>
      </main>
    </div>
  )
}

function App() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route
        path="/*"
        element={
          <ProtectedRoute>
            <AppLayout />
          </ProtectedRoute>
        }
      />
    </Routes>
  )
}

export default App
