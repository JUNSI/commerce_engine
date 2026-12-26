import { Routes, Route, Navigate, useLocation, Link } from 'react-router-dom'
import { ConsoleProvider, useConsole } from './contexts/ConsoleContext'
import ConsoleLayout from './components/layout/ConsoleLayout'
import DegradedBanner from './components/DegradedBanner'
import WorkspaceGuard from './components/WorkspaceGuard'
import PageState from './components/PageState'
import PortalHomePage from './pages/overview/PortalHomePage'
import Login from './pages/Login'
import OCPage from './pages/oc'
import IntegrationLandscapePage from './pages/ic/IntegrationLandscapePage'
import ConnectorMonitorPage from './pages/ic/ConnectorMonitorPage'
import LegacyICPage from './pages/ic'
import LegacyAdapterGovernancePage from './pages/ic/AdapterGovernancePage'
import LegacyAdapterTypePage from './pages/ic/AdapterTypePage'
import WorkspacePage from './pages/workspace/WorkspacePage'
import PolicySimulatorPage from './pages/policy/PolicySimulatorPage'
import TracePage from './pages/trace/TracePage'
import TradeManagementPage from './pages/commerce/TradeManagementPage'
import SCPage from './pages/sc'
import PlatformReadinessPage from './pages/sc/PlatformReadinessPage'
import ExceptionCenterPage from './pages/sc/ExceptionCenterPage'
import AccessGovernancePage from './pages/sc/AccessGovernancePage'
import PrivacyConsentPage from './pages/sc/PrivacyConsentPage'
import ChannelIdentityPage from './pages/sc/ChannelIdentityPage'
import HighRiskApprovalsPage from './pages/sc/HighRiskApprovalsPage'
import DCPage from './pages/dc'
import DevPortalPage from './pages/devportal'
import AVPage from './pages/av'
import SagaManagementPage from './pages/sc/SagaManagementPage'
import SagaDesignerPage from './pages/sc/SagaDesignerPage'
import { useState, useEffect, Suspense, lazy } from 'react'
import { useRoles } from './hooks/useRoles'
import { hasPermission } from './services/permissions'
import api from './services/api'
import { isSessionTimedOut, clearAuth, updateLastActivity, getInactivityRemainingMs } from './services/auth'
import { useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import Dialog from './components/ui/Dialog'
import ModuleGate from './components/ModuleGate'
import { useModuleAvailability, type ModuleKey } from './hooks/useModuleAvailability'

const isTestRouteEnabled = (import.meta as any).env?.DEV === true
const ApprovalChainTestPage = isTestRouteEnabled
  ? lazy(() => import('./pages/test/ApprovalChainTestPage'))
  : () => <Navigate to="/" replace />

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
  const [remainingMs, setRemainingMs] = useState<number>(() => getInactivityRemainingMs())

  useEffect(() => {
    const events = ['mousedown', 'keydown', 'touchstart', 'scroll', 'pointerdown']
    const handleActivity = () => updateLastActivity()
    events.forEach((e) => window.addEventListener(e, handleActivity, { passive: true }))
    const interval = window.setInterval(() => {
      if (isSessionTimedOut()) {
        clearAuth()
        window.location.href = '/login?reason=timeout'
      } else {
        setRemainingMs(getInactivityRemainingMs())
      }
    }, 15_000)
    return () => {
      events.forEach((e) => window.removeEventListener(e, handleActivity))
      window.clearInterval(interval)
    }
  }, [])

  return {
    warning: remainingMs > 0 && remainingMs <= 2 * 60 * 1000,
    remainingMs,
    extend: () => {
      updateLastActivity()
      setRemainingMs(getInactivityRemainingMs())
    },
  }
}

function ProtectedRoute({ children }: { children: React.ReactNode }) {
  const { isLoggedIn, checked } = useAuth()
  const location = useLocation()
  if (!checked) {
    return (
      <div className="min-h-screen flex items-center justify-center bg-surface-page">
        <PageState state="loading" />
      </div>
    )
  }
  if (!isLoggedIn) {
    return <Navigate to="/login" state={{ from: location }} replace />
  }
  return <>{children}</>
}

function serviceKey(url?: string): string | null {
  if (!url) return null
  if (url.includes('/workspaces')) return 'workspace'
  if (url.includes('/policy')) return 'policy'
  if (url.includes('/config')) return 'configuration'
  if (url.includes('/integration') || url.includes('/inventory')) return 'integration'
  if (url.includes('/payment')) return 'payment'
  if (url.includes('/order') || url.includes('/quote') || url.includes('/cart') || url.includes('/continuity')) return 'commerce'
  if (url.includes('/trace')) return 'trace'
  if (url.includes('/av/')) return 'observability'
  if (url.includes('/audit')) return 'audit'
  if (url.includes('/saga')) return 'saga'
  return 'dependent'
}

function NotFoundPage() {
  const { t } = useTranslation()
  return (
    <div className="bg-surface-card border border-surface-border rounded-md p-6">
      <PageState state="empty" title={t('common.notFoundTitle', { defaultValue: 'Page not found' })} description={t('common.notFoundDesc', { defaultValue: 'The requested page does not exist or has moved.' })} />
      <div className="flex justify-center">
        <Link to="/dashboard" className="text-sm font-medium text-status-info hover:underline">{t('common.backToOverview', { defaultValue: 'Back to overview' })}</Link>
      </div>
    </div>
  )
}

function SCRootRedirect() {
  const { t } = useTranslation()
  const { state } = useConsole()
  const roles = useRoles()
  if (!state.currentWorkspace && state.loadingWorkspace) {
    return <PageState state="loading" />
  }
  const storedWorkspaceId = (() => {
    try { return localStorage.getItem('current_workspace_id') || '' } catch { return '' }
  })()
  const isGroup = state.currentWorkspace
    ? state.currentWorkspace.type === 'group'
    : storedWorkspaceId.startsWith('group')
  const moduleAvailability = useModuleAvailability()
  const candidates: Array<{ to: string; permission: string; module?: ModuleKey }> = isGroup
    ? [
        { to: '/sc/services', permission: 'sc:config:view' },
        { to: '/sc/saga-management', permission: 'sc:saga:view', module: 'saga' },
        { to: '/sc/configmgmt', permission: 'sc:config:view' },
        { to: '/sc/compliance', permission: 'sc:config:view', module: 'compliance' },
        { to: '/sc/referentials', permission: 'sc:config:view', module: 'referentials' },
        { to: '/sc/audit', permission: 'sc:audit:view' },
        { to: '/sc/approvals', permission: 'sc:approval:view', module: 'approvals' },
        { to: '/sc/permissions', permission: 'sc:role:view' },
      ]
    : [
        { to: '/sc/approvals', permission: 'sc:approval:view', module: 'approvals' },
        { to: '/sc/audit', permission: 'sc:audit:view' },
        { to: '/sc/configmgmt', permission: 'sc:config:view' },
        { to: '/sc/referentials', permission: 'sc:config:view', module: 'referentials' },
      ]
  const target = candidates.find(
    (candidate) => hasPermission(roles, candidate.permission) && moduleAvailability.isModuleEnabled(candidate.module ?? null),
  )
  if (target) return <Navigate to={target.to} replace />
  return (
    <div className="bg-surface-card border border-surface-border rounded-md p-6">
      <PageState
        state="forbidden"
        title={t('sc.noAccessiblePageTitle', { defaultValue: 'No accessible system management page' })}
        description={t('sc.noAccessiblePageDesc', { defaultValue: 'Your role does not grant access to any page in this workspace. Contact an administrator or switch workspace.' })}
      />
    </div>
  )
}

function AppLayout() {
  const { t } = useTranslation()
  const { state: consoleState, reloadWorkspace } = useConsole()
  const queryClient = useQueryClient()
  const { warning, remainingMs, extend } = useSessionTimeout()
  const [degradedSources, setDegradedSources] = useState<Record<string, { traceId?: string }>>({})

  // Degradation notices are page-scoped: a 503 on one page must not keep warning on
  // unrelated pages after navigation. Current-page failures re-register via the interceptor.
  useEffect(() => {
    setDegradedSources({})
  }, [location.pathname])

  useEffect(() => {
    const interceptor = api.interceptors.response.use(
      (response) => {
        const key = serviceKey(response.config?.url)
        if (key) {
          setDegradedSources((prev) => {
            if (!(key in prev)) return prev
            const next = { ...prev }
            delete next[key]
            return next
          })
        }
        return response
      },
      (error) => {
        if (error.response?.status === 503 || error.response?.status === 502 || error.response?.status === 504) {
          const key = serviceKey(error.config?.url) || 'dependent'
          const traceId = error.response?.data?.traceId || error.response?.headers?.['x-trace-id']
          setDegradedSources((prev) => ({ ...prev, [key]: { traceId } }))
        }
        return Promise.reject(error)
      },
    )
    return () => {
      api.interceptors.response.eject(interceptor)
    }
  }, [])

  const serviceLabel = (key: string) => {
    const translationKey = `services.${key}`
    const translated = t(translationKey)
    return translated === translationKey ? key : translated
  }

  const timeoutMinutes = Math.max(1, Math.ceil(remainingMs / 60000))

  return (
    <ConsoleLayout>
      {consoleState.workspaceError && consoleState.currentWorkspace && (
        <div role="alert" className="mb-4 rounded-md border border-status-error-border bg-status-error-bg px-4 py-3 text-sm text-status-error flex flex-wrap items-center justify-between gap-2">
          <span>{consoleState.workspaceError}</span>
          <button type="button" onClick={() => void reloadWorkspace()} className="min-h-[36px] px-3 py-1.5 rounded-md border border-status-error-border text-xs font-medium hover:bg-black/5">
            {t('common.retry')}
          </button>
        </div>
      )}
      {Object.entries(degradedSources).map(([source, info]) => (
        <DegradedBanner
          key={source}
          source={serviceLabel(source)}
          traceId={info.traceId}
          onRetry={() => void queryClient.invalidateQueries()}
          onDismiss={() => setDegradedSources((prev) => {
            const next = { ...prev }
            delete next[source]
            return next
          })}
        />
      ))}
      <Routes key={consoleState.workspaceId || 'booting'}>
        <Route path="/" element={<PortalHomePage />} />
        <Route path="/dashboard" element={<PortalHomePage />} />
        <Route path="/maisons" element={<WorkspaceGuard allow="group" permission="dc:dashboard:view"><WorkspacePage section="maisons" /></WorkspaceGuard>} />
        <Route path="/capabilities" element={<WorkspaceGuard allow="group" redirectTo="/workspace#capabilities" permission="dc:dashboard:view"><WorkspacePage section="capabilities" /></WorkspaceGuard>} />
        <Route path="/workspace" element={<WorkspaceGuard allow="maison" redirectTo="/capabilities" permission="dc:dashboard:view"><WorkspacePage section="overview" /></WorkspaceGuard>} />
        <Route path="/commerce" element={<WorkspaceGuard allow="maison" permission="oc:order:view"><TradeManagementPage /></WorkspaceGuard>} />
        <Route path="/policy" element={<WorkspaceGuard allow="maison" permission="dc:dashboard:view"><PolicySimulatorPage /></WorkspaceGuard>} />
        <Route path="/oc/*" element={<WorkspaceGuard allow="maison" permission="oc:order:view"><OCPage /></WorkspaceGuard>} />
        <Route path="/oc" element={<Navigate to="/commerce" replace />} />
        <Route path="/ic/landscape" element={<WorkspaceGuard allow="any" permission="ic:adapter:view"><IntegrationLandscapePage /></WorkspaceGuard>} />
        <Route path="/ic/connectors/:connectorId" element={<WorkspaceGuard allow="any" permission="ic:adapter:view"><ConnectorMonitorPage /></WorkspaceGuard>} />
        <Route path="/ic/oms" element={<LegacyICPage />} />
        <Route path="/ic/adapters" element={<LegacyAdapterGovernancePage />} />
        <Route path="/ic/adapters/:type" element={<LegacyAdapterTypePage />} />
        <Route path="/ic" element={<Navigate to="/ic/landscape" replace />} />
        <Route path="/dc" element={<Navigate to="/dc/infra" replace />} />
        <Route path="/dc/infra" element={<WorkspaceGuard allow="group" permission="dc:infra:view"><DCPage /></WorkspaceGuard>} />
        <Route path="/dc/services" element={<WorkspaceGuard allow="group" permission="dc:infra:view"><DCPage /></WorkspaceGuard>} />
        <Route path="/dc/infra/:serviceName" element={<WorkspaceGuard allow="group" permission="dc:infra:view"><DCPage /></WorkspaceGuard>} />
        <Route path="/dc/services/:serviceName" element={<WorkspaceGuard allow="group" permission="dc:infra:view"><DCPage /></WorkspaceGuard>} />
        <Route path="/dc/readiness" element={<WorkspaceGuard allow="any" permissions={['dc:infra:view', 'ic:adapter:view', 'sc:config:view']}><PlatformReadinessPage /></WorkspaceGuard>} />
        <Route path="/dc/overview" element={<WorkspaceGuard allow="group" permission="dc:dashboard:view"><DCPage /></WorkspaceGuard>} />
        <Route path="/dc/realtime" element={<WorkspaceGuard allow="group" permission="dc:report:view"><DCPage /></WorkspaceGuard>} />
        <Route path="/sc/saga-management" element={<WorkspaceGuard allow="group" permission="sc:saga:view"><ModuleGate module="saga" titleKey="menu.sagaManagement" breadcrumbKey="menu.administration"><SagaManagementPage /></ModuleGate></WorkspaceGuard>} />
        <Route path="/sc/saga-designer" element={<WorkspaceGuard allow="group" permission="sc:saga:edit"><ModuleGate module="saga" titleKey="menu.sagaManagement" breadcrumbKey="menu.administration"><SagaDesignerPage /></ModuleGate></WorkspaceGuard>} />
        <Route path="/sc/exceptions" element={<WorkspaceGuard allow="any" permissions={['ic:dlq:view', 'ic:rec:view', 'ic:adapter:view', 'dc:dashboard:view']}><ExceptionCenterPage /></WorkspaceGuard>} />
        <Route path="/sc/access" element={<WorkspaceGuard allow="any" permissions={['sc:role:view', 'sc:role:edit']}><AccessGovernancePage /></WorkspaceGuard>} />
        <Route path="/sc/privacy" element={<WorkspaceGuard allow="any" permissions={['sc:config:view', 'sc:audit:view', 'oc:customer:view']}><PrivacyConsentPage /></WorkspaceGuard>} />
        <Route path="/sc/channel-identity" element={<WorkspaceGuard allow="any" permissions={['sc:config:view', 'sc:config:edit']}><ChannelIdentityPage /></WorkspaceGuard>} />
        <Route path="/sc/high-risk-approvals" element={<WorkspaceGuard allow="any" permissions={['sc:approval:view', 'sc:approval:handle']}><HighRiskApprovalsPage /></WorkspaceGuard>} />
        <Route path="/sc/approvals" element={<WorkspaceGuard allow="any" permission="sc:approval:view"><ModuleGate module="approvals" titleKey="menu.approvalMgmt" breadcrumbKey="menu.administration"><SCPage /></ModuleGate></WorkspaceGuard>} />
        <Route path="/sc/audit" element={<WorkspaceGuard allow="any" permission="sc:audit:view"><SCPage /></WorkspaceGuard>} />
        <Route path="/sc/permissions" element={<WorkspaceGuard allow="group" permission="sc:role:view"><SCPage /></WorkspaceGuard>} />
        <Route path="/sc/services" element={<WorkspaceGuard allow="group" permission="sc:config:view"><SCPage /></WorkspaceGuard>} />
        <Route path="/sc/configmgmt" element={<WorkspaceGuard allow="any" permission="sc:config:view"><SCPage /></WorkspaceGuard>} />
        <Route path="/sc/compliance" element={<WorkspaceGuard allow="group" permission="sc:config:view"><ModuleGate module="compliance" titleKey="menu.complianceRules" breadcrumbKey="menu.administration"><SCPage /></ModuleGate></WorkspaceGuard>} />
        <Route path="/sc/referentials" element={<WorkspaceGuard allow="any" permission="sc:config:view"><ModuleGate module="referentials" titleKey="menu.referentialMgmt" breadcrumbKey="menu.administration"><SCPage /></ModuleGate></WorkspaceGuard>} />
        <Route path="/sc" element={<SCRootRedirect />} />
        <Route path="/trace" element={<WorkspaceGuard allow="maison" permission="av:view"><TracePage /></WorkspaceGuard>} />
        <Route path="/devportal/playground" element={<WorkspaceGuard allow="any" permission="dp:api:playground"><DevPortalPage /></WorkspaceGuard>} />
        <Route path="/devportal/*" element={<WorkspaceGuard allow="any" permission="dp:api:view"><DevPortalPage /></WorkspaceGuard>} />
        <Route path="/devportal" element={<Navigate to="/devportal/apis" replace />} />
        <Route path="/av" element={<Navigate to="/trace" replace />} />
        <Route path="/av/*" element={<WorkspaceGuard allow="maison" permission="av:view"><AVPage /></WorkspaceGuard>} />
        <Route path="/login" element={<Navigate to="/dashboard" replace />} />
        {isTestRouteEnabled && (
          <Route path="/test/approval-chain" element={
            <Suspense fallback={<PageState state="loading" />}>
              <ApprovalChainTestPage />
            </Suspense>
          } />
        )}
        <Route path="*" element={<NotFoundPage />} />
      </Routes>
      <Dialog
        open={warning}
        onClose={extend}
        title={t('session.expiringTitle', { defaultValue: 'Session expiring soon' })}
        description={t('session.expiringDesc', { minutes: timeoutMinutes, defaultValue: 'Your session will expire in about {{minutes}} minute(s) due to inactivity.' })}
        size="sm"
        footer={
          <>
            <button
              type="button"
              onClick={() => { clearAuth(); window.location.href = '/login?reason=timeout' }}
              className="min-h-[40px] px-4 py-2 rounded-md border border-surface-border text-sm font-medium text-surface-ink hover:bg-surface-subtle"
            >
              {t('menu.logout')}
            </button>
            <button
              type="button"
              onClick={extend}
              className="min-h-[40px] px-4 py-2 rounded-md bg-primary-700 text-white text-sm font-medium hover:bg-primary-800"
            >
              {t('session.staySignedIn', { defaultValue: 'Stay signed in' })}
            </button>
          </>
        }
      >
        <div className="text-sm text-surface-secondary">
          {t('session.warningHint', { defaultValue: 'Any unsaved local draft is kept; extend your session to continue working.' })}
        </div>
      </Dialog>
    </ConsoleLayout>
  )
}

function App() {
  return (
    <ConsoleProvider>
      <Routes>
        <Route path="/login" element={<Login />} />
        <Route path="/*" element={<ProtectedRoute><AppLayout /></ProtectedRoute>} />
      </Routes>
    </ConsoleProvider>
  )
}

export default App
