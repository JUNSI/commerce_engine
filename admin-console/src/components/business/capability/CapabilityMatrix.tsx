import { useTranslation } from 'react-i18next'
import { Check, X, Minus, AlertTriangle, Ban, CircleOff, HelpCircle } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import StatusBadge from '@/components/ui/StatusBadge'
import type { BadgeTone } from '@/components/ui/Badge'

export type CapabilityStatus = 'enabled' | 'disabled' | 'inherited' | 'restricted' | 'unavailable' | 'notApplicable' | 'unknown'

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

const statusConfig: Record<CapabilityStatus, { icon: LucideIcon; tone: BadgeTone; labelKey: string }> = {
  enabled: { icon: Check, tone: 'success', labelKey: 'workspace.capabilityStatuses.enabled' },
  disabled: { icon: X, tone: 'default', labelKey: 'workspace.capabilityStatuses.disabled' },
  inherited: { icon: Minus, tone: 'info', labelKey: 'workspace.capabilityStatuses.inherited' },
  restricted: { icon: AlertTriangle, tone: 'warning', labelKey: 'workspace.capabilityStatuses.restricted' },
  unavailable: { icon: Ban, tone: 'danger', labelKey: 'workspace.capabilityStatuses.unavailable' },
  notApplicable: { icon: CircleOff, tone: 'default', labelKey: 'workspace.capabilityStatuses.notApplicable' },
  unknown: { icon: HelpCircle, tone: 'warning', labelKey: 'workspace.capabilityStatuses.unknown' },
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

  const presentStatuses = new Set<CapabilityStatus>()
  rows.forEach((row) => channels.forEach((ch) => {
    presentStatuses.add((row.channels?.[ch] || 'unknown') as CapabilityStatus)
  }))

  const featureLabel = (row: CapabilityRow) => {
    const key = `workspace.features.${row.featureKey}`
    const translated = t(key, { defaultValue: '' })
    return translated || row.feature
  }

  return (
    <div className="bg-surface-card border border-surface-border rounded-xl overflow-hidden">
      <div className="overflow-x-auto">
        <table className="w-full text-sm min-w-[560px]">
          <caption className="sr-only">{t('workspace.capabilityMatrixCaption', { defaultValue: 'Capability matrix by channel' })}</caption>
          <thead className="bg-surface-subtle border-b border-surface-border">
            <tr>
              <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted min-w-[180px]">
                {t('workspace.capability')}
              </th>
              {channels.map((ch) => (
                <th key={ch} scope="col" className="px-4 py-3 text-center font-medium text-surface-muted min-w-[110px]">
                  {t(`policy.channels.${ch}`, { defaultValue: ch })}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.featureKey} className="border-b border-surface-border/70 hover:bg-surface-subtle/40 align-top">
                <td className="px-4 py-3 font-medium text-surface-ink">
                  <div>{featureLabel(row)}</div>
                  <div className="text-xs font-normal text-surface-muted mt-0.5">{row.featureKey}</div>
                  {(row.reasons || row.sources) && (
                    <details className="mt-1.5 text-xs font-normal text-surface-muted">
                      <summary className="cursor-pointer select-none text-status-info">{t('workspace.capabilityDetails', { defaultValue: 'Details & source' })}</summary>
                      <ul className="mt-1 space-y-1">
                        {channels.map((ch) => {
                          const rawReason = row.reasons?.[ch]
                          const reason = rawReason ? t(REASON_KEYS[rawReason] || rawReason, { defaultValue: rawReason }) : null
                          const source = row.sources?.[ch]
                          if (!reason && !source) return null
                          return (
                            <li key={ch} className="break-words">
                              <span className="text-surface-secondary">{t(`policy.channels.${ch}`, { defaultValue: ch })}:</span>{' '}
                              {reason || '—'}{source ? ` · ${source}` : ''}
                            </li>
                          )
                        })}
                      </ul>
                    </details>
                  )}
                </td>
                {channels.map((ch) => {
                  const raw = row.channels?.[ch]
                  const status = (raw || 'unknown') as CapabilityStatus
                  const config = statusConfig[status] || statusConfig.unknown
                  const rawReason = row.reasons?.[ch]
                  const reason = rawReason ? t(REASON_KEYS[rawReason] || rawReason, { defaultValue: rawReason }) : undefined
                  const source = row.sources?.[ch]
                  const title = [t(config.labelKey), reason, source].filter(Boolean).join(' — ')
                  return (
                    <td key={ch} className="px-4 py-3 text-center">
                      <StatusBadge tone={config.tone} label={t(config.labelKey)} icon={config.icon} size="sm" title={title} />
                    </td>
                  )
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="px-4 py-3 border-t border-surface-border flex flex-wrap gap-3 text-xs">
        {(Object.keys(statusConfig) as CapabilityStatus[]).filter((key) => presentStatuses.has(key)).map((key) => {
          const config = statusConfig[key]
          return (
            <div key={key} className="flex items-center gap-1.5 text-surface-muted">
              <StatusBadge tone={config.tone} label={t(config.labelKey)} icon={config.icon} size="sm" />
            </div>
          )
        })}
      </div>
    </div>
  )
}
