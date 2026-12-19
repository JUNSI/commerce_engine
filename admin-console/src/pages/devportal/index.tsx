import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { Code2 } from 'lucide-react'
import type { ApiGroup, ApiEndpoint } from '@/data/apiData'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import { usePermission } from '@/hooks/usePermission'
import ApiCatalog from './ApiCatalog'
import ApiPlayground from './ApiPlayground'
import EventCatalog from './EventCatalog'
import GrpcCatalog from './GrpcCatalog'
import { buildPlaygroundSearchParams } from './devportalUtils'

type TabId = 'apis' | 'playground' | 'events' | 'grpc'

interface DevPortalRoute {
  id: TabId
  path: string
  labelKey: string
  defaultLabel: string
  permission: string
}

const DEV_PORTAL_ROUTES: readonly DevPortalRoute[] = [
  {
    id: 'apis',
    path: '/devportal/apis',
    labelKey: 'devportal.tabApis',
    defaultLabel: 'API 目录',
    permission: 'dp:api:view',
  },
  {
    id: 'playground',
    path: '/devportal/playground',
    labelKey: 'devportal.tabPlayground',
    defaultLabel: 'Playground 调试台',
    permission: 'dp:api:playground',
  },
  {
    id: 'events',
    path: '/devportal/events',
    labelKey: 'devportal.tabEvents',
    defaultLabel: '事件目录',
    permission: 'dp:api:view',
  },
  {
    id: 'grpc',
    path: '/devportal/grpc',
    labelKey: 'devportal.tabGrpc',
    defaultLabel: 'gRPC 目录',
    permission: 'dp:api:view',
  },
] as const

export default function DevPortalPage() {
  const { t } = useTranslation()
  const location = useLocation()
  const navigate = useNavigate()
  const canUsePlayground = usePermission('dp:api:playground')
  const normalizedPath = location.pathname.replace(/\/+$/, '') || '/'
  const activeRoute = DEV_PORTAL_ROUTES.find((route) => route.path === normalizedPath)

  if (!activeRoute) {
    // `/devportal` and unknown sub-routes always recover to the API catalog.
    return <Navigate to="/devportal/apis" replace />
  }

  if (activeRoute.id === 'playground' && !canUsePlayground) {
    return (
      <div className="bg-surface-card border border-surface-border rounded-xl p-4">
        <PageState
          state="forbidden"
          title={t('common.unauthorizedTitle', { defaultValue: '无权限访问' })}
          description={t('devportal.playgroundPermissionRequired', {
            defaultValue: '需要 dp:api:playground 权限才能打开 API Playground。',
          })}
        />
      </div>
    )
  }

  const visibleRoutes = DEV_PORTAL_ROUTES.filter(
    (route) => route.id !== 'playground' || canUsePlayground,
  )

  const handleTryItOut = (group: ApiGroup, endpoint: ApiEndpoint) => {
    const params = buildPlaygroundSearchParams(group, endpoint)
    navigate(`/devportal/playground?${params.toString()}`)
  }

  return (
    <div className="space-y-4 min-w-0">
      <PageHeader
        icon={<Code2 className="w-5 h-5" aria-hidden="true" />}
        title={t('devportal.shellTitle', { defaultValue: '开发者门户' })}
        subtitle={t('devportal.subtitle', {
          defaultValue: 'API 文档、事件 Schema 和交互式 Playground',
        })}
      />

      <nav
        aria-label={t('devportal.tabsLabel', { defaultValue: '开发者门户导航' })}
        className="bg-surface-card border border-surface-border rounded-xl p-1.5 min-w-0"
      >
        <div className="flex flex-wrap gap-1.5">
          {visibleRoutes.map((route) => {
            const active = route.id === activeRoute.id
            return (
              <Link
                key={route.id}
                to={route.path}
                aria-current={active ? 'page' : undefined}
                className={`inline-flex items-center justify-center min-h-[40px] px-3 sm:px-4 py-2 rounded-lg text-sm font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-500 ${
                  active
                    ? 'bg-primary-600 text-white shadow-xs'
                    : 'text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
                }`}
              >
                {t(route.labelKey, { defaultValue: route.defaultLabel })}
              </Link>
            )
          })}
        </div>
      </nav>

      <div className="min-w-0">
        {activeRoute.id === 'apis' && <ApiCatalog onTryItOut={handleTryItOut} />}
        {activeRoute.id === 'playground' && <ApiPlayground />}
        {activeRoute.id === 'events' && <EventCatalog />}
        {activeRoute.id === 'grpc' && <GrpcCatalog />}
      </div>
    </div>
  )
}
