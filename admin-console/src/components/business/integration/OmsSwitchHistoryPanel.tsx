import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import {
  AlertTriangle,
  ArrowRightLeft,
  ChevronDown,
  ChevronUp,
  Download,
  History,
  Lock,
  RefreshCw,
} from 'lucide-react'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import Input from '@/components/ui/Input'
import NativeSelect from '@/components/ui/NativeSelect'
import Pagination from '@/components/ui/Pagination'
import EmptyState from '@/components/EmptyState'
import { formatDateTime } from '@/utils/format'
import type { IntegrationConnector } from './integrationUtils'

export interface OmsHistoryRow {
  id?: number | string
  fromConnectorId?: string | null
  toConnectorId?: string | null
  reason?: string | null
  operatedBy?: string | null
  operatedAt?: string | null
  traceId?: string | null
  idempotent?: boolean
}

export interface OmsHistoryFilters {
  connectorId?: string
  operator?: string
  from?: string
  to?: string
}

interface OmsSwitchHistoryPanelProps {
  connectors: IntegrationConnector[]
  isGroup: boolean
  history: {
    rows: OmsHistoryRow[]
    loading: boolean
    error: string | null
    onRetry: () => void
    enabled: boolean
    total?: number
    page?: number
    size?: number
    filters?: OmsHistoryFilters
    onApplyFilters?: (filters: OmsHistoryFilters) => void
    onPageChange?: (page: number) => void
    onExport?: () => void
    exporting?: boolean
  }
}

function MiniRow({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="text-xs text-surface-muted">{label}</dt>
      <dd className="mt-0.5 break-words text-sm text-surface-ink">{children}</dd>
    </div>
  )
}

/**
 * Collapsed-by-default OMS switch history with filters, pagination and CSV export.
 * Binding and switching now live on the OMS adapter cards and the current-effective
 * OMS panel; this section keeps the immutable audit trail.
 */
export default function OmsSwitchHistoryPanel({
  connectors,
  isGroup,
  history,
}: OmsSwitchHistoryPanelProps) {
  const { t } = useTranslation()
  const [draftFilters, setDraftFilters] = useState<OmsHistoryFilters>(history.filters || {})
  const [historyOpen, setHistoryOpen] = useState(false)

  useEffect(() => {
    setDraftFilters(history.filters || {})
  }, [history.filters])

  const omsConnectors = connectors
    .filter((item) => item.type === 'oms')
    .sort((a, b) => a.name.localeCompare(b.name))

  const connectorNameById = new Map(connectors.map((item) => [item.id, item.name]))

  const applyFilters = (event?: React.FormEvent) => {
    event?.preventDefault()
    history.onApplyFilters?.({
      connectorId: draftFilters.connectorId || undefined,
      operator: draftFilters.operator?.trim() || undefined,
      from: draftFilters.from || undefined,
      to: draftFilters.to || undefined,
    })
  }

  const resetFilters = () => {
    setDraftFilters({})
    history.onApplyFilters?.({})
  }

  return (
    <section
      aria-labelledby="oms-history-title"
      className="rounded-md border border-surface-border bg-surface-card text-surface-ink"
    >
      <h2 id="oms-history-title" className="text-base font-semibold text-surface-ink">
        <button
          type="button"
          aria-expanded={historyOpen}
          aria-controls="oms-history-panel"
          onClick={() => setHistoryOpen((value) => !value)}
          className="flex w-full flex-wrap items-center justify-between gap-2 rounded-md px-4 py-3 text-left focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 sm:px-5"
        >
          <span className="flex min-w-0 flex-wrap items-center gap-2">
            <History className="h-4 w-4 text-surface-muted" aria-hidden="true" />
            <span>{t('integration.historyTitle', { defaultValue: 'OMS Switch History' })}</span>
            {typeof history.total === 'number' && (
              <span className="text-xs tabular-nums text-surface-muted">{history.total}</span>
            )}
          </span>
          <span className="inline-flex items-center gap-1 text-xs text-surface-muted">
            {historyOpen ? t('common.collapse', { defaultValue: 'Collapse' }) : t('common.expand', { defaultValue: 'Expand' })}
            {historyOpen ? <ChevronUp className="h-3.5 w-3.5" aria-hidden="true" /> : <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />}
          </span>
        </button>
      </h2>
      {historyOpen && (
        <div id="oms-history-panel" className="space-y-3 border-t border-surface-border px-4 py-4 sm:px-5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span className="text-xs text-surface-muted">
              {t('integration.historyHint', {
                defaultValue: 'Paged binding switches with operator, reason, filters and export (Integration Runtime).',
              })}
            </span>
            {history.enabled && history.onExport && (
              <Button
                type="button"
                size="sm"
                variant="secondary"
                loading={history.exporting}
                onClick={history.onExport}
              >
                {!history.exporting && <Download className="h-3.5 w-3.5" aria-hidden="true" />}
                {t('common.export')}
              </Button>
            )}
          </div>

          {!isGroup && history.enabled && (
            <form
              onSubmit={applyFilters}
              className="grid grid-cols-1 gap-2 rounded-md border border-surface-border bg-surface-page p-3 sm:grid-cols-2 lg:grid-cols-5"
              aria-label={t('integration.historyFiltersLabel', { defaultValue: 'OMS switch history filters' })}
            >
              <NativeSelect
                id="oms-history-connector"
                aria-label={t('integration.connector', { defaultValue: 'Connector' })}
                value={draftFilters.connectorId || ''}
                onChange={(e) => setDraftFilters({ ...draftFilters, connectorId: e.target.value || undefined })}
                className="w-full"
              >
                <option value="">{t('integration.filterAllConnectors', { defaultValue: 'All connectors' })}</option>
                {omsConnectors.map((item) => (
                  <option key={item.id} value={item.id}>{item.name}</option>
                ))}
              </NativeSelect>
              <Input
                id="oms-history-operator"
                aria-label={t('integration.historyOperator', { defaultValue: 'Operated By' })}
                placeholder={t('integration.historyOperator', { defaultValue: 'Operated By' })}
                value={draftFilters.operator || ''}
                onChange={(e) => setDraftFilters({ ...draftFilters, operator: e.target.value })}
              />
              <Input
                id="oms-history-from"
                type="date"
                aria-label={t('integration.historyFrom', { defaultValue: 'From date' })}
                value={draftFilters.from || ''}
                onChange={(e) => setDraftFilters({ ...draftFilters, from: e.target.value })}
              />
              <Input
                id="oms-history-to"
                type="date"
                aria-label={t('integration.historyTo', { defaultValue: 'To date' })}
                value={draftFilters.to || ''}
                onChange={(e) => setDraftFilters({ ...draftFilters, to: e.target.value })}
              />
              <div className="flex flex-wrap items-center gap-2">
                <Button type="submit" size="md" variant="primary">
                  {t('integration.applyFilters', { defaultValue: 'Apply' })}
                </Button>
                <Button type="button" size="md" variant="secondary" onClick={resetFilters}>
                  {t('integration.clearFilters', { defaultValue: 'Clear Filters' })}
                </Button>
              </div>
            </form>
          )}

          {isGroup || !history.enabled ? (
            <div
              role="note"
              className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info"
            >
              <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              <span>
                {t('integration.historyGroupReadOnly', {
                  defaultValue: 'Switch to a Maison workspace to view OMS switch history.',
                })}
              </span>
            </div>
          ) : history.loading ? (
            <div className="space-y-2" role="status" aria-busy="true" aria-live="polite">
              {[0, 1, 2].map((i) => (
                <div key={i} className="h-16 animate-pulse rounded-md bg-surface-subtle" />
              ))}
              <span className="sr-only">{t('common.loading')}</span>
            </div>
          ) : history.error ? (
            <div
              role="alert"
              className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
            >
              <span className="flex items-start gap-2">
                <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
                {history.error}
              </span>
              <Button type="button" size="md" variant="secondary" onClick={history.onRetry}>
                <RefreshCw className="h-4 w-4" aria-hidden="true" />
                {t('common.retry')}
              </Button>
            </div>
          ) : history.rows.length === 0 ? (
            <EmptyState
              variant="empty"
              compact
              title={t('integration.historyEmpty', { defaultValue: 'No OMS switch history yet' })}
            />
          ) : (
            <>
              <ul className="space-y-2">
                {history.rows.map((row, index) => {
                  const fromId = row.fromConnectorId
                  const toId = row.toConnectorId
                  const fromName = fromId ? connectorNameById.get(fromId) || fromId : '-'
                  const toName = toId ? connectorNameById.get(toId) || toId : '-'
                  return (
                    <li
                      key={row.id ?? `${fromId || 'none'}-${toId || 'none'}-${index}`}
                      className="rounded-md border border-surface-border bg-surface-page p-3"
                    >
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="text-sm font-medium text-surface-ink">{fromName}</span>
                        <ArrowRightLeft className="h-3.5 w-3.5 text-surface-muted" aria-hidden="true" />
                        <span className="text-sm font-medium text-status-info">{toName}</span>
                        {row.idempotent && (
                          <Badge tone="default" size="sm">
                            {t('integration.historyIdempotent', { defaultValue: 'Idempotent' })}
                          </Badge>
                        )}
                        <span className="ml-auto text-xs tabular-nums text-surface-muted">
                          {formatDateTime(row.operatedAt)}
                        </span>
                      </div>
                      <dl className="mt-2 grid grid-cols-1 gap-x-4 gap-y-2 sm:grid-cols-2">
                        <MiniRow label={t('integration.historyReason', { defaultValue: 'Reason' })}>
                          {row.reason || '-'}
                        </MiniRow>
                        <MiniRow label={t('integration.historyOperator', { defaultValue: 'Operated By' })}>
                          {row.operatedBy || '-'}
                          {row.traceId && (
                            <span className="ml-2 inline-flex flex-wrap items-center gap-1 break-all font-mono text-xs text-surface-muted">
                              <span>trace: {row.traceId}</span>
                              <Link to="/sc/audit" className="text-status-info hover:underline">
                                {t('integration.openAuditLog', { defaultValue: 'Governance audit log' })}
                              </Link>
                            </span>
                          )}
                        </MiniRow>
                      </dl>
                    </li>
                  )
                })}
              </ul>
              {typeof history.total === 'number' && history.total > 0 && history.onPageChange && (
                <Pagination
                  current={(history.page ?? 0) + 1}
                  pageSize={history.size ?? 10}
                  total={history.total}
                  onChange={(nextPage) => history.onPageChange?.(Math.max(0, nextPage - 1))}
                />
              )}
            </>
          )}
        </div>
      )}
    </section>
  )
}
