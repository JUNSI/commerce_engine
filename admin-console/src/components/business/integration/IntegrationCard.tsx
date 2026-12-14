import { useTranslation } from 'react-i18next'
import { Server, CreditCard, Truck, Database, Globe, Users, ArrowRightLeft } from 'lucide-react'
import { colors } from '@/tokens'

export type IntegrationType = 'oms' | 'payment' | 'logistics' | 'sap' | 'crm' | 'channel'
export type IntegrationStatus = 'healthy' | 'degraded' | 'unhealthy' | 'disabled'

export interface IntegrationCardProps {
  id: string
  name: string
  type: IntegrationType
  status: IntegrationStatus
  version: string
  lastOperation?: {
    action: string
    timestamp: string
    success: boolean
  }
  onSwitchOver?: () => void
  onViewDetail?: () => void
}

const typeIcons: Record<IntegrationType, React.ElementType> = {
  oms: Server,
  payment: CreditCard,
  logistics: Truck,
  sap: Database,
  crm: Users,
  channel: Globe,
}

const statusConfig: Record<IntegrationStatus, { color: string; bg: string; label: string }> = {
  healthy: { color: colors.health.healthy, bg: 'bg-emerald-50 dark:bg-emerald-900/20', label: 'healthy' },
  degraded: { color: colors.health.degraded, bg: 'bg-amber-50 dark:bg-amber-900/20', label: 'degraded' },
  unhealthy: { color: colors.health.unhealthy, bg: 'bg-rose-50 dark:bg-rose-900/20', label: 'unhealthy' },
  disabled: { color: colors.health.disabled, bg: 'bg-slate-50 dark:bg-slate-800', label: 'disabled' },
}

export default function IntegrationCard({
  name,
  type,
  status,
  version,
  lastOperation,
  onSwitchOver,
  onViewDetail,
}: IntegrationCardProps) {
  const { t } = useTranslation()
  const Icon = typeIcons[type]
  const cfg = statusConfig[status]

  return (
    <div
      className="relative bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 rounded-xl p-4 hover:shadow-md transition-shadow cursor-pointer"
      onClick={onViewDetail}
      role="button"
      tabIndex={0}
      aria-label={`${name} ${t(`integration.${cfg.label}`)}`}
    >
      <div className="flex items-start justify-between mb-3">
        <div className="flex items-center gap-3">
          <div className={`w-10 h-10 rounded-lg ${cfg.bg} flex items-center justify-center`}>
            <Icon className="w-5 h-5" style={{ color: cfg.color }} />
          </div>
          <div>
            <h3 className="text-sm font-semibold text-slate-800 dark:text-slate-100">{name}</h3>
            <span className="text-[10px] text-slate-400">v{version}</span>
          </div>
        </div>
        <div
          className="w-2.5 h-2.5 rounded-full"
          style={{ backgroundColor: cfg.color }}
          aria-hidden="true"
        />
      </div>

      {lastOperation && (
        <div className="text-xs text-slate-500 dark:text-slate-400 mb-3">
          <span className={lastOperation.success ? 'text-emerald-600' : 'text-rose-600'}>
            {lastOperation.action}
          </span>
          <span className="mx-1">·</span>
          <span>{lastOperation.timestamp}</span>
        </div>
      )}

      {type === 'oms' && onSwitchOver && status !== 'disabled' && (
        <button
          onClick={(e) => {
            e.stopPropagation()
            onSwitchOver()
          }}
          className="w-full flex items-center justify-center gap-1.5 px-3 py-1.5 text-xs font-medium text-slate-600 dark:text-slate-300 bg-slate-50 dark:bg-slate-800 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-700 transition-colors"
        >
          <ArrowRightLeft className="w-3.5 h-3.5" />
          {t('integration.switchOver')}
        </button>
      )}
    </div>
  )
}
