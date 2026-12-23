import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { ChevronDown, ChevronUp, History } from 'lucide-react'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'
import { avApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

type LegacyStatus = 'connected' | 'degraded' | 'disconnected' | 'unknown'

const STATUS_META: Record<LegacyStatus, { tone: BadgeTone; labelKey: string; fallback: string }> = {
  connected: { tone: 'success', labelKey: 'av.adapterStatusConnected', fallback: 'Connected' },
  degraded: { tone: 'warning', labelKey: 'av.adapterStatusDegraded', fallback: 'Degraded' },
  disconnected: { tone: 'danger', labelKey: 'av.adapterStatusDisconnected', fallback: 'Disconnected' },
  unknown: { tone: 'default', labelKey: 'trace.unknown', fallback: 'Unknown' },
}

function normalizeStatus(value: unknown): LegacyStatus {
  const s = typeof value === 'string' ? value.toLowerCase() : ''
  if (s === 'connected' || s === 'degraded' || s === 'disconnected') return s
  if (s === 'up' || s === 'healthy') return 'connected'
  if (s === 'down' || s === 'unhealthy') return 'disconnected'
  return 'unknown'
}

function normalizeLatency(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  if (typeof value === 'number') return Number.isFinite(value) ? `${Math.round(value * 10) / 10} ms` : '—'
  const text = String(value).trim()
  if (!text || text === '-') return '—'
  return /^-?\d+(\.\d+)?$/.test(text) ? `${text} ms` : text
}

/**
 * Legacy adapter-service health probes, folded into Runtime & Governance (Step 2 fusion).
 * The legacy adapter services are retired; this section is collapsed by default and
 * explicitly labelled legacy so it never impersonates live Integration Runtime health.
 */
export default function LegacyAdapterProbesPanel() {
  const { t } = useTranslation()
  const canView = usePermission('av:view')
  const [open, setOpen] = useState(false)
  const query = useQuery({
    queryKey: ['av-legacy-adapter-probes'],
    queryFn: () => avApi.adapters(),
    enabled: canView && open,
    retry: false,
  })

  if (!canView) return null

  const rows = Array.isArray(query.data) ? query.data : []

  return (
    <section className="rounded-md border border-surface-border bg-surface-card text-surface-ink">
      <h2 className="text-base font-semibold text-surface-ink">
      <button
        type="button"
        aria-expanded={open}
        aria-controls="legacy-adapter-probes-panel"
        onClick={() => setOpen((v) => !v)}
        className="flex w-full flex-wrap items-center justify-between gap-2 rounded-md px-4 py-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 sm:px-5"
      >
        <span className="flex min-w-0 flex-wrap items-center gap-2">
          <History className="h-4 w-4 text-surface-muted" aria-hidden="true" />
          <span className="text-base font-semibold text-surface-ink">
            {t('integration.legacyProbesTitle', { defaultValue: 'Legacy adapter service probes' })}
          </span>
          <Badge tone="default" size="sm">{t('integration.legacyProbesBadge', { defaultValue: 'Legacy' })}</Badge>
        </span>
        <span className="inline-flex items-center gap-1 text-xs text-surface-muted">
          {open ? t('common.collapse', { defaultValue: 'Collapse' }) : t('common.expand', { defaultValue: 'Expand' })}
          {open ? <ChevronUp className="h-3.5 w-3.5" aria-hidden="true" /> : <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />}
        </span>
      </button>
      </h2>
      {open && (
        <div id="legacy-adapter-probes-panel" className="space-y-3 border-t border-surface-border px-4 py-4 sm:px-5">
          <p className="text-xs leading-relaxed text-surface-muted">
            {t('integration.legacyProbesNote', {
              defaultValue: 'Probes of retired legacy adapter services. Integration Runtime connector health above is the authoritative source; this section is historical reference only.',
            })}
          </p>
          {query.isLoading && (
            <div className="space-y-2" role="status" aria-busy="true">
              <div className="h-10 animate-pulse rounded-md bg-surface-subtle" />
              <div className="h-10 animate-pulse rounded-md bg-surface-subtle" />
            </div>
          )}
          {!query.isLoading && query.isError && (
            <EmptyState
              variant="error"
              compact
              title={t('integration.legacyProbesLoadFailed', { defaultValue: 'Failed to load legacy adapter probes' })}
              description={apiErrorMessage(query.error, t, 'integration.legacyProbesLoadFailed')}
              onRetry={() => void query.refetch()}
            />
          )}
          {!query.isLoading && !query.isError && rows.length === 0 && (
            <EmptyState variant="empty" compact title={t('integration.legacyProbesEmpty', { defaultValue: 'No legacy adapter probes' })} />
          )}
          {!query.isLoading && !query.isError && rows.length > 0 && (
            <div className="overflow-x-auto max-w-full">
              <table className="w-full min-w-[720px] text-sm">
                <caption className="sr-only">{t('integration.legacyProbesTitle', { defaultValue: 'Legacy adapter service probes' })}</caption>
                <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
                  <tr>
                    <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.connectorsName', { defaultValue: 'Name' })}</th>
                    <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.connectorsStatus', { defaultValue: 'Status' })}</th>
                    <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.adapterType', { defaultValue: 'Type' })}</th>
                    <th scope="col" className="px-3 py-2 text-right font-medium">{t('av.adapterProbeLatency', { defaultValue: 'Probe latency' })}</th>
                    <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.adapterLastPing', { defaultValue: 'Last checked' })}</th>
                    <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.adapterProbeReason', { defaultValue: 'Probe reason' })}</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((raw: any, index: number) => {
                    const status = normalizeStatus(raw?.status)
                    const meta = STATUS_META[status]
                    return (
                      <tr key={String(raw?.id ?? index)} className="border-b border-surface-border/60 last:border-b-0">
                        <td className="px-3 py-2 font-medium text-surface-ink">{String(raw?.name || raw?.id || '—')}</td>
                        <td className="px-3 py-2"><Badge tone={meta.tone} size="sm">{t(meta.labelKey, { defaultValue: meta.fallback })}</Badge></td>
                        <td className="px-3 py-2 text-surface-secondary">{String(raw?.type || '—')}</td>
                        <td className="px-3 py-2 text-right tabular-nums text-surface-secondary">{normalizeLatency(raw?.probeLatencyMs)}</td>
                        <td className="px-3 py-2 text-surface-muted">{raw?.lastPingAt ? formatDateTime(String(raw.lastPingAt)) : '—'}</td>
                        <td className="px-3 py-2 text-surface-muted">{String(raw?.healthReason || raw?.healthDetail || '—')}</td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}
    </section>
  )
}
