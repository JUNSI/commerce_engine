import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ChevronDown, Info } from 'lucide-react'
import StatusInline from '@/components/ui/StatusInline'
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

const statusConfig: Record<CapabilityStatus, { tone: BadgeTone; labelKey: string }> = {
  enabled: { tone: 'success', labelKey: 'workspace.capabilityStatuses.enabled' },
  disabled: { tone: 'default', labelKey: 'workspace.capabilityStatuses.disabled' },
  inherited: { tone: 'info', labelKey: 'workspace.capabilityStatuses.inherited' },
  restricted: { tone: 'warning', labelKey: 'workspace.capabilityStatuses.restricted' },
  unavailable: { tone: 'danger', labelKey: 'workspace.capabilityStatuses.unavailable' },
  notApplicable: { tone: 'default', labelKey: 'workspace.capabilityStatuses.notApplicable' },
  unknown: { tone: 'warning', labelKey: 'workspace.capabilityStatuses.unknown' },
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
  const [expandedKeys, setExpandedKeys] = useState<Set<string>>(new Set())

  if (rows.length === 0) {
    return (
      <div className="px-5 py-10 text-center text-sm text-surface-muted">
        {t('common.noData')}
      </div>
    )
  }

  const featureLabel = (row: CapabilityRow) => {
    const key = `workspace.features.${row.featureKey}`
    const translated = t(key, { defaultValue: '' })
    return translated || row.feature
  }

  const toggleRow = (featureKey: string) => {
    setExpandedKeys((prev) => {
      const next = new Set(prev)
      if (next.has(featureKey)) next.delete(featureKey)
      else next.add(featureKey)
      return next
    })
  }

  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[560px] text-left text-sm">
        <caption className="sr-only">{t('workspace.capabilityMatrixCaption', { defaultValue: 'Capability matrix by channel' })}</caption>
        <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
          <tr>
            <th scope="col" className="min-w-[220px] border-b border-surface-border px-5 py-3 text-left font-semibold">
              {t('workspace.capability')}
            </th>
            {channels.map((ch) => (
              <th key={ch} scope="col" className="min-w-[120px] border-b border-surface-border px-4 py-3 text-center font-semibold">
                {t(`policy.channels.${ch}`, { defaultValue: ch })}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => {
            const expanded = expandedKeys.has(row.featureKey)
            const detailsId = `capability-detail-${row.featureKey.replace(/[^a-zA-Z0-9]/g, '-')}`
            const hasDetails = Boolean(row.reasons || row.sources)
            const label = featureLabel(row)
            return (
              <FragmentRow
                key={row.featureKey}
                row={row}
                channels={channels}
                expanded={expanded}
                detailsId={detailsId}
                hasDetails={hasDetails}
                label={label}
                onToggle={() => toggleRow(row.featureKey)}
              />
            )
          })}
        </tbody>
      </table>
    </div>
  )

  function FragmentRow({
    row,
    expanded,
    detailsId,
    hasDetails,
    label,
    onToggle,
  }: {
    row: CapabilityRow
    channels: string[]
    expanded: boolean
    detailsId: string
    hasDetails: boolean
    label: string
    onToggle: () => void
  }) {
    return (
      <>
        <tr className="border-b border-surface-border/60 transition-colors last:border-b-0 hover:bg-surface-subtle/40">
          <td className="px-5 py-3.5 align-top">
            <div className="flex items-start justify-between gap-3">
              <div className="min-w-0">
                <div className="text-[14px] font-semibold text-surface-ink">{label}</div>
                <div className="mt-0.5 font-mono text-xs text-surface-muted">{row.featureKey}</div>
              </div>
              {hasDetails && (
                <button
                  type="button"
                  onClick={onToggle}
                  aria-expanded={expanded}
                  aria-controls={detailsId}
                  aria-label={`${t('workspace.capabilityDetails', { defaultValue: 'Details & source' })} ${label}`}
                  title={t('workspace.capabilityDetails', { defaultValue: 'Details & source' })}
                  className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-md text-surface-muted transition-colors hover:bg-surface-subtle hover:text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                >
                  {expanded ? <ChevronDown className="h-4 w-4" aria-hidden="true" /> : <Info className="h-4 w-4" aria-hidden="true" />}
                </button>
              )}
            </div>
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
              <td key={ch} className="px-4 py-3.5 text-center align-middle">
                <StatusInline tone={config.tone} label={t(config.labelKey)} className="justify-center" title={title} />
              </td>
            )
          })}
        </tr>
        {expanded && (
          <tr id={detailsId} className="border-b border-surface-border/60 bg-surface-subtle/40 last:border-b-0">
            <td colSpan={channels.length + 1} className="px-5 py-4">
              <div className="grid grid-cols-1 gap-3 text-xs sm:grid-cols-3">
                {channels.map((ch) => {
                  const rawReason = row.reasons?.[ch]
                  const reason = rawReason ? t(REASON_KEYS[rawReason] || rawReason, { defaultValue: rawReason }) : null
                  const source = row.sources?.[ch]
                  if (!reason && !source) return null
                  return (
                    <div key={ch} className="min-w-0">
                      <div className="font-semibold text-surface-ink">{t(`policy.channels.${ch}`, { defaultValue: ch })}</div>
                      <div className="mt-1 break-words leading-relaxed text-surface-secondary">
                        {reason || '—'}
                        {source && <span className="text-surface-muted"> · {source}</span>}
                      </div>
                    </div>
                  )
                })}
              </div>
            </td>
          </tr>
        )}
      </>
    )
  }
}
