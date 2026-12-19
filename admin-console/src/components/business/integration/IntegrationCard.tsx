import { useTranslation } from 'react-i18next'
import { Server, CreditCard, Truck, Database, Globe, Users, ArrowRightLeft, FlaskConical, ShieldAlert } from 'lucide-react'
import { colors } from '@/tokens'

export type IntegrationType = 'oms' | 'payment' | 'logistics' | 'sap' | 'crm' | 'channel'
export type IntegrationStatus = 'healthy' | 'degraded' | 'unhealthy' | 'disabled'

export interface IntegrationCardProps {
  id: string
  name: string
  type: IntegrationType
  status: IntegrationStatus
  version: string
  simulated?: boolean
  owner?: string
  authorized?: boolean
  bound?: boolean
  instanceId?: string | null
  environment?: string | null
  description?: string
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
  simulated,
  owner,
  authorized,
  bound,
  lastOperation,
  onSwitchOver,
  onViewDetail,
}: IntegrationCardProps) {
  const { t } = useTranslation()
  const Icon = typeIcons[type] || Server
  const cfg = statusConfig[status] || statusConfig.disabled
  const canSwitch = type === 'oms' && owner !== 'PAYMENT' && authorized !== false && status !== 'disabled' && !bound

  return (
    <div
      className="relative bg-white dark:bg-slate-900 border border-surface-border dark:border-slate-700 rounded-xl p-4 hover:shadow-md transition-shadow cursor-pointer"
      onClick={onViewDetail}
      role="button"
      tabIndex={0}
      onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') onViewDetail?.() }}
      aria-label={`${name} ${t(`integration.${cfg.label}`)}`}
    >
      <div className="flex items-start justify-between mb-3">
        <div className="flex items-center gap-3">
          <div className={`w-10 h-10 rounded-lg ${cfg.bg} flex items-center justify-center`}>
            <Icon className="w-5 h-5" style={{ color: cfg.color }} />
          </div>
          <div>
            <h3 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{name}</h3>
            <span className="text-[10px] text-surface-muted">v{version}</span>
          </div>
        </div>
        <div className="flex flex-col items-end gap-1">
          <div
            className="w-2.5 h-2.5 rounded-full"
            style={{ backgroundColor: cfg.color }}
            aria-hidden="true"
          />
          <span className="text-[10px]" style={{ color: cfg.color }}>{t(`integration.${cfg.label}`)}</span>
        </div>
      </div>

      <div className="flex flex-wrap gap-1 mb-2">
        {simulated && (
          <span className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded bg-amber-50 text-status-warning text-[10px] font-medium">
            <FlaskConical className="w-3 h-3" />
            {t('integration.simulated')}
          </span>
        )}
        {owner === 'PAYMENT' && (
          <span className="inline-flex items-center px-1.5 py-0.5 rounded bg-blue-50 text-status-info text-[10px] font-medium">
            {t('integration.paymentOwned')}
          </span>
        )}
        {bound && type === 'oms' && (
          <span className="inline-flex items-center px-1.5 py-0.5 rounded bg-emerald-50 text-status-success text-[10px] font-medium">
            {t('integration.bound')}
          </span>
        )}
        {authorized === false && (
          <span className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded bg-rose-50 text-status-error text-[10px] font-medium">
            <ShieldAlert className="w-3 h-3" />
            {t('integration.unauthorized')}
          </span>
        )}
      </div>

      {lastOperation && (
        <div className="text-xs text-surface-muted dark:text-slate-400 mb-3">
          <span className={lastOperation.success ? 'text-status-success' : 'text-status-error'}>
            {lastOperation.action}
          </span>
          <span className="mx-1">·</span>
          <span>{lastOperation.timestamp}</span>
        </div>
      )}

      {canSwitch && onSwitchOver && (
        <button
          onClick={(e) => {
            e.stopPropagation()
            onSwitchOver()
          }}
          className="w-full flex items-center justify-center gap-1.5 px-3 py-1.5 text-xs font-medium text-surface-ink dark:text-slate-200 bg-surface-page dark:bg-slate-800 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-700 transition-colors"
        >
          <ArrowRightLeft className="w-3.5 h-3.5" />
          {t('integration.switchOver')}
        </button>
      )}
    </div>
  )
}
