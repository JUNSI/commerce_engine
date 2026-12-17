import { useTranslation } from 'react-i18next'
import { useLocation } from 'react-router-dom'
import { Menu, ShoppingBag, Moon, Sun } from 'lucide-react'
import { colors } from '@/tokens'
import { useConsole } from '@/contexts/ConsoleContext'
import { useTheme } from '@/hooks/useTheme'

interface TopBarProps {
  onMenuToggle?: () => void
}

const PAGE_HEADERS: Record<string, { title: string; subtitle?: string }> = {
  '/dashboard': { title: '概览', subtitle: '平台核心指标与运营数据总览' },
  '/oc': { title: '交易管理', subtitle: '管理订单全生命周期、支付状态及风控复核' },
  '/ic': { title: '集成中心', subtitle: '适配器治理、接口监控与流量管理' },
  '/sc': { title: '系统管理', subtitle: '服务注册、配置中心与合规规则' },
  '/dc': { title: '数据中心', subtitle: '基础设施监控与实时报表' },
  '/av': { title: '可观测中心', subtitle: '全链路追踪、依赖图谱与审计回放' },
  '/devportal': { title: '开发者门户', subtitle: 'API 参考、事件契约与交互式调试' },
}

function getPageHeader(pathname: string) {
  for (const [path, header] of Object.entries(PAGE_HEADERS)) {
    if (pathname === path || pathname.startsWith(path + '/')) {
      return header
    }
  }
  return { title: '' }
}

function EnvBadge({ env }: { env: string }) {
  if (env === 'prod') return null

  const styles: Record<string, { bg: string; text: string; label: string }> = {
    dev: { bg: 'bg-amber-100 dark:bg-amber-900/30', text: 'text-amber-700 dark:text-amber-400', label: 'DEV' },
    sit: { bg: 'bg-orange-100 dark:bg-orange-900/30', text: 'text-orange-700 dark:text-orange-400', label: 'SIT' },
    pre: { bg: 'bg-blue-100 dark:bg-blue-900/30', text: 'text-blue-700 dark:text-blue-400', label: 'PRE' },
  }

  const style = styles[env] || styles.dev

  return (
    <span className={`inline-flex items-center px-2 py-0.5 rounded text-xs font-semibold ${style.bg} ${style.text}`}>
      {style.label}
    </span>
  )
}

export default function TopBar({ onMenuToggle }: TopBarProps) {
  const { t, i18n } = useTranslation()
  const location = useLocation()
  const { state } = useConsole()
  const { isDark, toggleTheme } = useTheme()
  const header = getPageHeader(location.pathname)

  return (
    <header
      className="fixed top-0 left-0 right-0 h-14 bg-white dark:bg-slate-900 border-b border-slate-200 dark:border-slate-700 z-40 flex items-center px-4 gap-4"
      style={{ backgroundColor: colors.neutral.white }}
    >
      {/* Hamburger (mobile) */}
      <button
        onClick={onMenuToggle}
        className="lg:hidden p-2 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
        aria-label={t('menu.toggleMenu')}
      >
        <Menu className="w-5 h-5 text-slate-600 dark:text-slate-400" />
      </button>

      {/* Logo */}
      <div className="flex items-center gap-2.5 flex-shrink-0">
        <div className="w-7 h-7 rounded-md bg-gradient-to-br from-blue-500 to-indigo-600 flex items-center justify-center">
          <ShoppingBag className="w-3.5 h-3.5 text-white" />
        </div>
        <div className="hidden sm:block">
          <h1 className="text-sm font-bold text-slate-800 dark:text-slate-100 leading-tight">
            Commerce Engine
          </h1>
        </div>
        <EnvBadge env={state.environment} />
      </div>

      {/* Page Title */}
      <div className="flex-1 min-w-0 text-center">
        <h2 className="text-sm font-semibold text-slate-700 dark:text-slate-200 truncate">
          {header.title}
        </h2>
      </div>

      {/* Right Actions */}
      <div className="flex items-center gap-2 flex-shrink-0">
        {/* Theme Toggle */}
        <button
          onClick={toggleTheme}
          className="p-2 rounded-lg text-slate-600 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
          title={isDark ? t('menu.lightMode') : t('menu.darkMode')}
          aria-label={isDark ? t('menu.lightMode') : t('menu.darkMode')}
        >
          {isDark ? <Sun className="w-4 h-4" /> : <Moon className="w-4 h-4" />}
        </button>

        {/* Language Switcher */}
        <button
          onClick={() => i18n.changeLanguage(i18n.language === 'zh' ? 'en' : 'zh')}
          className="px-2.5 py-1.5 rounded-lg text-xs font-medium text-slate-600 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors"
          aria-label={t('language.switch')}
        >
          {i18n.language === 'zh' ? 'EN' : '中文'}
        </button>
      </div>
    </header>
  )
}
