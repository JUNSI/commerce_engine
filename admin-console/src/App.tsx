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

const PAGE_HEADERS: Record<string, { module?: string; title: string; subtitle: string }> = {
  '/dashboard': { title: '概览', subtitle: '平台核心指标与运营数据总览' },
  '/oc': { module: '运营', title: '交易管理', subtitle: '管理订单全生命周期、支付状态及风控复核' },
  '/oc/orders': { module: '运营', title: '交易管理', subtitle: '管理订单全生命周期、支付状态及风控复核' },
  '/oc/products': { module: '运营', title: '商品与库存管理', subtitle: '商品信息、库存分布及预留管理' },
  '/oc/customers': { module: '运营', title: '客户管理', subtitle: '客户档案、积分及关系管理' },
  '/oc/campaigns': { module: '运营', title: '活动管理', subtitle: '营销活动创建、发布与效果追踪' },
  '/oc/aftersales': { module: '运营', title: '售后管理', subtitle: '退换货、客诉及售后服务处理' },
  '/oc/stores': { module: '运营', title: '门店管理', subtitle: '门店信息、营业状态及业绩管理' },
  '/oc/payments': { module: '运营', title: '财务对账', subtitle: '支付流水、对账任务及差异处理' },
  '/oc/risk-review': { module: '运营', title: '风控复核', subtitle: '订单风险识别、审核及决策管理' },
  '/ic/oms': { module: '集成', title: 'OMS 对接', subtitle: 'OMS 系统适配器配置与接口管理' },
  '/ic/adapters': { module: '集成', title: '接入治理', subtitle: '适配器注册、流量切换及生命周期管理' },
  '/ic/adapters/pay': { module: '集成', title: '支付接入', subtitle: '支付渠道适配器配置与管理' },
  '/ic/adapters/logi': { module: '集成', title: '物流接入', subtitle: '物流渠道适配器配置与管理' },
  '/ic/adapters/sap': { module: '集成', title: 'SAP 接入', subtitle: 'SAP 系统适配器配置与管理' },
  '/ic/adapters/channel': { module: '集成', title: '渠道接入', subtitle: '电商渠道适配器配置与管理' },
  '/ic/adapters/capability': { module: '集成', title: '能力接入', subtitle: '通用能力适配器配置与管理' },
  '/ic/adapters/crm': { module: '集成', title: 'CRM 接入', subtitle: 'CRM 系统适配器配置与管理' },
  '/sc/services': { module: '系统', title: '服务注册', subtitle: '微服务注册、元数据及拓扑管理' },
  '/sc/configmgmt': { module: '系统', title: '配置管理', subtitle: '运行时配置、开关及灰度管理' },
  '/sc/compliance': { module: '系统', title: '合规规则', subtitle: '业务合规规则定义与执行监控' },
  '/sc/referentials': { module: '系统', title: '码表管理', subtitle: '业务码表、枚举值及映射管理' },
  '/sc/audit': { module: '系统', title: '审计日志', subtitle: '操作审计、日志查询及追溯分析' },
  '/sc/approvals': { module: '系统', title: '审批管理', subtitle: '审批流程配置、待办及历史记录' },
  '/sc/permissions': { module: '系统', title: '权限管理', subtitle: '角色、权限及访问控制策略管理' },
  '/sc/saga-management': { module: '系统', title: 'Saga 编排管理', subtitle: '业务流程编排定义与版本管理' },
  '/sc/saga-designer': { module: '系统', title: 'Saga 设计器', subtitle: '可视化流程编排与调试' },
  '/dc/infra': { module: '系统', title: '基础设施', subtitle: '系统资源、中间件及基础设施监控' },
  '/dc/overview': { module: '系统', title: '业务概览', subtitle: '业务指标、趋势分析及报表管理' },
  '/dc/realtime': { module: '系统', title: '实时大屏', subtitle: '实时数据可视化与业务监控大屏' },
  '/av/trace': { module: '可观测性', title: '排障追踪', subtitle: '分布式追踪、异常定位及根因分析' },
  '/av/waterfall': { module: '可观测性', title: '链路瀑布', subtitle: '调用链路瀑布图及性能分析' },
  '/av/replay': { module: '可观测性', title: '审计回放', subtitle: '操作行为审计回放及溯源' },
  '/av/reconciliation': { module: '可观测性', title: '对账看板', subtitle: '跨系统数据对账、差异分析及一致性校验' },
  '/av/graph': { module: '可观测性', title: '依赖拓扑', subtitle: '服务依赖拓扑图及影响面分析' },
  '/av/mttr': { module: '可观测性', title: '平均恢复时间', subtitle: '故障恢复时间统计及趋势分析' },
  '/av/degradation': { module: '可观测性', title: '降级策略', subtitle: '服务降级规则矩阵及熔断策略管理' },
  '/av/chaos': { module: '可观测性', title: '混沌演练', subtitle: '故障注入演练及系统韧性验证' },
  '/av/saga': { module: '可观测性', title: 'Saga 补偿', subtitle: 'Saga 事务补偿状态追踪及重试管理' },
  '/av/adapters': { module: '可观测性', title: '适配器画廊', subtitle: '外部适配器健康状态及连接监控' },
  '/av/scripts': { module: '可观测性', title: '脚本库', subtitle: '运维脚本管理及快速执行' },
  '/av/theater': { module: '可观测性', title: '演示剧场', subtitle: '业务流程演示及场景回放' },
  '/devportal/apis': { module: '开发者', title: 'API 目录', subtitle: '平台 API 文档、规范及版本管理' },
  '/devportal/playground': { module: '开发者', title: '调试台', subtitle: 'API 在线调试及测试工具' },
  '/devportal/events': { module: '开发者', title: '事件', subtitle: '领域事件定义、订阅及发布管理' },
  '/devportal/grpc': { module: '开发者', title: 'gRPC 服务', subtitle: 'gRPC 服务定义、文档及调用' },
}

function usePageHeader(pathname: string) {
  const exact = PAGE_HEADERS[pathname]
  if (exact) return exact
  // Try parent paths from longest to shortest
  const parts = pathname.split('/').filter(Boolean)
  for (let i = parts.length; i > 0; i--) {
    const candidate = '/' + parts.slice(0, i).join('/')
    if (PAGE_HEADERS[candidate]) return PAGE_HEADERS[candidate]
  }
  // Fallback for root paths
  if (pathname.startsWith('/oc')) return PAGE_HEADERS['/oc']
  if (pathname.startsWith('/ic')) return PAGE_HEADERS['/ic/oms']
  if (pathname.startsWith('/sc')) return PAGE_HEADERS['/sc/services']
  if (pathname.startsWith('/dc')) return PAGE_HEADERS['/dc/infra']
  if (pathname.startsWith('/av')) return PAGE_HEADERS['/av/trace']
  if (pathname.startsWith('/devportal')) return PAGE_HEADERS['/devportal/apis']
  return { title: 'Commerce Engine', subtitle: '' }
}

function AppLayout() {
  useSessionTimeout()
  useTheme()
  const [degradedSources, setDegradedSources] = useState<string[]>([])
  const [sidebarOpen, setSidebarOpen] = useState(false)
  const location = useLocation()
  const { title, subtitle } = usePageHeader(location.pathname)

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
        {/* Sticky page title header */}
        <div className="sticky top-[52px] lg:top-0 z-20 bg-white dark:bg-slate-800 border-b border-slate-200 dark:border-slate-700 px-4 lg:px-8 py-4 lg:py-5">
          <h1 className="text-xl font-bold text-slate-900 dark:text-slate-100">{title}</h1>
          {subtitle && (
            <p className="text-sm text-slate-500 dark:text-slate-400 mt-1">{subtitle}</p>
          )}
        </div>
        <div className="w-full px-4 lg:px-8 py-4 lg:py-6">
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
