import { Routes, Route, Navigate, useLocation } from 'react-router-dom'
import { ConsoleProvider, useConsole } from './contexts/ConsoleContext'
import ConsoleLayout from './components/layout/ConsoleLayout'
import DegradedBanner from './components/DegradedBanner'
import PermissionGuard from './components/PermissionGuard'
import WorkspaceOverviewPage from './pages/overview/WorkspaceOverviewPage'
import Login from './pages/Login'
import OCPage from './pages/oc'
import ICPage from './pages/ic'
import AdapterGovernancePage from './pages/ic/AdapterGovernancePage'
import AdapterTypePage from './pages/ic/AdapterTypePage'
import IntegrationLandscapePage from './pages/ic/IntegrationLandscapePage'
import WorkspacePage from './pages/workspace/WorkspacePage'
import PolicySimulatorPage from './pages/policy/PolicySimulatorPage'
import TracePage from './pages/trace/TracePage'
import SalesWorkspacePage from './pages/commerce/SalesWorkspacePage'
import SCPage from './pages/sc'
import DCPage from './pages/dc'
import DevPortalPage from './pages/devportal'
import AVPage from './pages/av'
import SagaManagementPage from './pages/sc/SagaManagementPage'
import SagaDesignerPage from './pages/sc/SagaDesignerPage'
import { useState, useEffect, Suspense, lazy } from 'react'

// Test-only route: excluded from production builds via conditional rendering.
// The lazy import allows Vite to code-split it out of the production bundle.
const isTestRouteEnabled = (import.meta as any).env?.DEV === true
const ApprovalChainTestPage = isTestRouteEnabled
  ? lazy(() => import('./pages/test/ApprovalChainTestPage'))
  : () => <Navigate to="/" replace />
import api from './services/api'
import { isSessionTimedOut, clearAuth, updateLastActivity } from './services/auth'
import { useTheme } from './hooks/useTheme'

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
  const { state: consoleState } = useConsole()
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
      <Routes key={consoleState.workspaceId || 'booting'}>
        <Route path="/" element={<WorkspaceOverviewPage />} />
        <Route path="/dashboard" element={<WorkspaceOverviewPage />} />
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
        <Route path="/maisons" element={
          <PermissionGuard permission="dc:dashboard:view"><WorkspacePage section="maisons" /></PermissionGuard>
        } />
        <Route path="/capabilities" element={
          <PermissionGuard permission="dc:dashboard:view"><WorkspacePage section="capabilities" /></PermissionGuard>
        } />
        <Route path="/commerce" element={
          <PermissionGuard permission="oc:order:view"><SalesWorkspacePage /></PermissionGuard>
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
        {(import.meta as any).env?.DEV && (
          <Route path="/test/approval-chain" element={
            <Suspense fallback={<div className="p-8 text-slate-500">Loading test component...</div>}>
              <ApprovalChainTestPage />
            </Suspense>
          } />
        )}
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
