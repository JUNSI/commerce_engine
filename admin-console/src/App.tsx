import { Routes, Route, Navigate, useLocation } from 'react-router-dom'
import { ConsoleProvider } from './contexts/ConsoleContext'
import ConsoleLayout from './components/layout/ConsoleLayout'
import DegradedBanner from './components/DegradedBanner'
import PermissionGuard from './components/PermissionGuard'
import Dashboard from './pages/Dashboard'
import Login from './pages/Login'
import OCPage from './pages/oc'
import ICPage from './pages/ic'
import AdapterGovernancePage from './pages/ic/AdapterGovernancePage'
import AdapterTypePage from './pages/ic/AdapterTypePage'
import IntegrationLandscapePage from './pages/ic/IntegrationLandscapePage'
import WorkspacePage from './pages/workspace/WorkspacePage'
import PolicySimulatorPage from './pages/policy/PolicySimulatorPage'
import TracePage from './pages/trace/TracePage'
import SCPage from './pages/sc'
import DCPage from './pages/dc'
import DevPortalPage from './pages/devportal'
import AVPage from './pages/av'
import SagaManagementPage from './pages/sc/SagaManagementPage'
import SagaDesignerPage from './pages/sc/SagaDesignerPage'
import { useState, useEffect, useRef } from 'react'
import api, { cancelAllRequests, authApi } from './services/api'
import { isSessionTimedOut, clearAuth, updateLastActivity } from './services/auth'
import { useTheme } from './hooks/useTheme'
import { queryClient } from './main'
import { useConsole } from './contexts/ConsoleContext'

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
        queryClient.clear()
        window.location.href = '/login?reason=timeout'
      }
    }, 60_000) // check every minute

    return () => {
      events.forEach(e => window.removeEventListener(e, handleActivity))
      clearInterval(interval)
    }
  }, [])
}

function useAuthClearedListener() {
  useEffect(() => {
    const handleAuthCleared = () => {
      cancelAllRequests()
      queryClient.clear()
    }
    window.addEventListener('ce:auth:cleared', handleAuthCleared)
    return () => window.removeEventListener('ce:auth:cleared', handleAuthCleared)
  }, [])
}

function getCurrentScope() {
  return {
    userId: localStorage.getItem('user_id') || undefined,
    tenantId: localStorage.getItem('current_tenant_id') || undefined,
    maisonId: localStorage.getItem('current_maison_id') || undefined,
    marketId: localStorage.getItem('current_market_id') || undefined,
    sellerId: localStorage.getItem('current_seller_id') || undefined,
  }
}

function scopesMatch(
  a: { userId?: string; tenantId?: string; maisonId?: string; marketId?: string; sellerId?: string },
  b: { userId?: string; tenantId?: string; maisonId?: string; marketId?: string; sellerId?: string }
): boolean {
  // All fields must be present on both sides; undefined === undefined is not a match.
  if (!a.userId || !b.userId) return false
  if (!a.tenantId || !b.tenantId) return false
  if (!a.maisonId || !b.maisonId) return false
  if (!a.marketId || !b.marketId) return false
  if (!a.sellerId || !b.sellerId) return false
  return (
    a.userId === b.userId &&
    a.tenantId === b.tenantId &&
    a.maisonId === b.maisonId &&
    a.marketId === b.marketId &&
    a.sellerId === b.sellerId
  )
}

function useWorkspaceValidation() {
  const { state } = useConsole()
  const [validating, setValidating] = useState(true)
  const [valid, setValid] = useState(false)
  const [generation, setGeneration] = useState(0)
  // Ref always holds the latest generation so closures read the current value.
  const genRef = useRef(0)

  // Derive a scope key from localStorage so that user/tenant/maison/market/seller
  // changes trigger re-validation just like workspace changes.
  const scopeKey = [
    state.workspaceId,
    localStorage.getItem('user_id'),
    localStorage.getItem('current_tenant_id'),
    localStorage.getItem('current_maison_id'),
    localStorage.getItem('current_market_id'),
    localStorage.getItem('current_seller_id'),
  ].join('|')

  // Bump generation when workspace or scope changes so stale responses are ignored
  useEffect(() => {
    setGeneration((g) => {
      const next = g + 1
      genRef.current = next
      return next
    })
  }, [scopeKey])

  // Listen for global 403 to invalidate the current session immediately
  useEffect(() => {
    const handleForbidden = () => {
      setValid(false)
      setValidating(false)
      cancelAllRequests()
      queryClient.clear()
    }
    window.addEventListener('ce:auth:forbidden', handleForbidden)
    return () => window.removeEventListener('ce:auth:forbidden', handleForbidden)
  }, [])

  useEffect(() => {
    let cancelled = false
    const sentGen = genRef.current
    setValidating(true)
    setValid(false)

    // No workspace selected: deny immediately without calling the server
    if (!state.workspaceId) {
      setValid(false)
      setValidating(false)
      return
    }

    const currentScope = getCurrentScope()

    authApi.validate()
      .then((res) => {
        // Reject stale responses: if generation changed while the request was in flight,
        // the result belongs to a previous scope/user and must not be delivered.
        if (cancelled || sentGen !== genRef.current) return
        // All required fields must be present; missing anything is a denial
        if (!res.workspaceId || !res.userId || !res.tenant || !res.maison || !res.market || !res.seller) {
          setValid(false)
          setValidating(false)
          return
        }
        const workspaceMismatch = res.workspaceId !== state.workspaceId
        const scopeMismatch = !scopesMatch(
          { userId: res.userId, tenantId: res.tenant, maisonId: res.maison, marketId: res.market, sellerId: res.seller },
          currentScope
        )
        setValid(res.valid === true && !workspaceMismatch && !scopeMismatch)
        setValidating(false)
      })
      .catch(() => {
        if (cancelled || sentGen !== genRef.current) return
        // 401 is handled by api interceptor (clears auth + redirects).
        // 403 is handled by ce:auth:forbidden listener above.
        // 503 or network errors: conservatively mark invalid.
        setValid(false)
        setValidating(false)
      })

    return () => { cancelled = true }
  }, [state.workspaceId, generation])

  return { validating, valid }
}

function ProtectedRoute({ children }: { children: React.ReactNode }) {
  const { isLoggedIn, checked } = useAuth()
  const { validating: workspaceValidating, valid: workspaceValid } = useWorkspaceValidation()
  const location = useLocation()

  if (!checked || workspaceValidating) {
    return (
      <div className="min-h-screen flex items-center justify-center bg-slate-50 dark:bg-slate-900 transition-colors">
        <div className="flex flex-col items-center gap-3">
          <div className="w-6 h-6 border-2 border-slate-300 border-t-primary-500 rounded-full animate-spin" />
          <span className="text-sm text-slate-500">Loading session...</span>
        </div>
      </div>
    )
  }

  if (!isLoggedIn) {
    return <Navigate to="/login" state={{ from: location }} replace />
  }

  if (!workspaceValid) {
    return (
      <div className="min-h-screen flex items-center justify-center bg-slate-50 dark:bg-slate-900 transition-colors">
        <div className="text-center space-y-3">
          <h2 className="text-lg font-semibold text-slate-800 dark:text-slate-100">Workspace Access Denied</h2>
          <p className="text-sm text-slate-500">You do not have access to the requested workspace.</p>
          <button
            onClick={() => { clearAuth(); queryClient.clear(); window.location.href = '/login' }}
            className="px-4 py-2 bg-primary-600 text-white text-sm rounded-lg hover:bg-primary-700 transition-colors"
          >
            Return to Login
          </button>
        </div>
      </div>
    )
  }

  return <>{children}</>
}

function AppLayout() {
  useSessionTimeout()
  useAuthClearedListener()
  useTheme()
  const [degradedSources, setDegradedSources] = useState<string[]>([])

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
        return Promise.reject(error)
      }
    )
    return () => {
      api.interceptors.response.eject(interceptor)
    }
  }, [])

  return (
    <ConsoleLayout>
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
        <Route path="/ic/landscape" element={
          <PermissionGuard permission="ic:adapter:view"><IntegrationLandscapePage /></PermissionGuard>
        } />
        <Route path="/workspace" element={
          <PermissionGuard permission="dc:dashboard:view"><WorkspacePage /></PermissionGuard>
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
        <Route path="/policy" element={
          <PermissionGuard permission="dc:dashboard:view"><PolicySimulatorPage /></PermissionGuard>
        } />
        <Route path="/trace" element={
          <PermissionGuard permission="av:view"><TracePage /></PermissionGuard>
        } />
        <Route path="/devportal/*" element={
          <PermissionGuard permission="dp:api:view"><DevPortalPage /></PermissionGuard>
        } />
        <Route path="/av/*" element={
          <PermissionGuard permission="av:view"><AVPage /></PermissionGuard>
        } />
      </Routes>
    </ConsoleLayout>
  )
}

function App() {
  return (
    <ConsoleProvider>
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
    </ConsoleProvider>
  )
}

export default App
