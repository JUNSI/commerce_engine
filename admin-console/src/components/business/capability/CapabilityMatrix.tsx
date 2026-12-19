import { useTranslation } from 'react-i18next'
import { Check, X, Minus, AlertTriangle, Ban, CircleOff } from 'lucide-react'
import { colors } from '@/tokens/colors'

export type CapabilityStatus = 'enabled' | 'disabled' | 'inherited' | 'restricted' | 'unavailable' | 'notApplicable'

export interface CapabilityRow {
  feature: string
  featureKey: string
  channels: Record<string, CapabilityStatus>
  reasons?: Record<string, string>
  sources?: Record<string, string>
}

interface CapabilityMatrixProps {
  rows: CapabilityRow[]
  channels: string[]
}

const statusConfig: Record<CapabilityStatus, { icon: React.ReactNode; color: string; bg: string; labelKey: string }> = {
  enabled: {
    icon: <Check className="w-3.5 h-3.5" />,
    color: colors.capability.enabled,
    bg: 'bg-emerald-50 dark:bg-emerald-900/20',
    labelKey: 'workspace.authorized',
  },
  disabled: {
    icon: <X className="w-3.5 h-3.5" />,
    color: colors.capability.disabled,
    bg: 'bg-slate-50 dark:bg-slate-800',
    labelKey: 'workspace.disabled',
  },
  inherited: {
    icon: <Minus className="w-3.5 h-3.5" />,
    color: colors.capability.inherited,
    bg: 'bg-blue-50 dark:bg-blue-900/20',
    labelKey: 'workspace.inherited',
  },
  restricted: {
    icon: <AlertTriangle className="w-3.5 h-3.5" />,
    color: colors.capability.restricted,
    bg: 'bg-amber-50 dark:bg-amber-900/20',
    labelKey: 'workspace.restricted',
  },
  unavailable: {
    icon: <Ban className="w-3.5 h-3.5" />,
    color: colors.capability.unavailable,
    bg: 'bg-rose-50 dark:bg-rose-900/20',
    labelKey: 'workspace.unavailable',
  },
  notApplicable: {
    icon: <CircleOff className="w-3.5 h-3.5" />,
    color: colors.capability.notApplicable,
    bg: 'bg-gray-50 dark:bg-gray-800',
    labelKey: 'workspace.notApplicable',
  },
}


const REASON_KEYS: Record<string, string> = {
  'Technical capability; brand decides enablement': 'workspace.reasons.technicalBrand',
  'Group resource boundary': 'workspace.reasons.groupBoundary',
  'Platform capability': 'workspace.reasons.platform',
  'Predefined return path': 'workspace.reasons.returnPath',
  'Shared identity capability': 'workspace.reasons.identity',
  'Commercial policy belongs to Maison': 'workspace.reasons.maisonPolicy',
  'Retail assisted sale requires store scope': 'workspace.reasons.retailStoreScope',
  'Retail payment uses in-store POS': 'workspace.reasons.retailPos',
  'From bound OMS': 'workspace.reasons.boundOms',
  'Retail return not enabled': 'workspace.reasons.retailReturn',
  'Client profile': 'workspace.reasons.clientProfile',
  'Online discount only': 'workspace.reasons.onlineDiscount',
  'CRC restricted to authorized clients': 'workspace.reasons.crcRestricted',
  'Retail permitted': 'workspace.reasons.retailPermitted',
  'Requires supervisor': 'workspace.reasons.supervisor',
  'Synthetic seed': 'workspace.reasons.syntheticSeed',
}

export default function CapabilityMatrix({ rows, channels }: CapabilityMatrixProps) {
  const { t } = useTranslation()

  if (rows.length === 0) {
    return (
      <div className="text-sm text-surface-muted py-8 text-center">
        {t('common.noData')}
      </div>
    )
  }

  return (
    <div className="bg-white dark:bg-slate-900 border border-surface-border dark:border-slate-700 rounded-xl overflow-hidden">
      <div className="overflow-x-auto">
        <table className="w-full text-sm">
          <thead className="bg-surface-page dark:bg-slate-800 border-b border-surface-border dark:border-slate-700">
            <tr>
              <th className="px-4 py-3 text-left font-medium text-surface-muted min-w-[180px]">
                {t('workspace.capability')}
              </th>
              {channels.map((ch) => (
                <th key={ch} className="px-4 py-3 text-center font-medium text-surface-muted capitalize min-w-[110px]">
                  {ch}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr
                key={row.featureKey}
                className="border-b border-surface-border/60 dark:border-slate-800 hover:bg-surface-page/60 dark:hover:bg-slate-800/30"
              >
                <td className="px-4 py-3 font-medium text-surface-ink dark:text-slate-200">
                  {row.feature}
                </td>
                {channels.map((ch) => {
                  const status = (row.channels?.[ch] || 'unavailable') as CapabilityStatus
                  const config = statusConfig[status] || statusConfig.unavailable
                  const rawReason = row.reasons?.[ch]
                  const reason = rawReason ? t(REASON_KEYS[rawReason] || rawReason) : undefined
                  const source = row.sources?.[ch]
                  const tooltip = [t(config.labelKey), reason, source].filter(Boolean).join(' — ')
                  return (
                    <td key={ch} className="px-4 py-3">
                      <div
                        className={`inline-flex items-center justify-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-medium ${config.bg}`}
                        style={{ color: config.color }}
                        title={tooltip}
                      >
                        {config.icon}
                        <span className="hidden sm:inline">{t(config.labelKey)}</span>
                      </div>
                      {reason && (
                        <div className="text-[10px] text-surface-muted mt-1 max-w-[180px]">{reason}</div>
                      )}
                    </td>
                  )
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="px-4 py-3 border-t border-surface-border dark:border-slate-700 flex flex-wrap gap-3 text-xs">
        {(Object.keys(statusConfig) as CapabilityStatus[]).map((key) => {
          const config = statusConfig[key]
          return (
            <div key={key} className="flex items-center gap-1.5">
              <span style={{ color: config.color }}>{config.icon}</span>
              <span className="text-surface-muted">{t(config.labelKey)}</span>
            </div>
          )
        })}
      </div>
    </div>
  )
}
