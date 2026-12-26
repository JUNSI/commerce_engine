import { useId, useState, type ReactNode } from 'react'
import { ChevronDown, ChevronUp } from 'lucide-react'
import { useTranslation } from 'react-i18next'
import StatusBadge from '@/components/ui/StatusBadge'
import StatusInline from '@/components/ui/StatusInline'
import { formatDateTime } from '@/utils/format'
import { connectorTypeIcon, deriveHealth, sourceLabel, type IntegrationConnector } from './integrationUtils'

interface ConnectorBlockProps {
  connector: IntegrationConnector
  /** Right-aligned action buttons (probe / view details). */
  actions?: ReactNode
  /** Extra per-view content (e.g. description in the directory card). */
  children?: ReactNode
  /** Collapsible detail panel for the card variant (metadata grid, health path, …). Collapsed by default. */
  details?: ReactNode
  /** Secondary badge slot under the card header (source/read-only/scope badges). */
  badges?: ReactNode
  /** Badges pinned to the card's top-right corner next to the health badge (e.g. lifecycle). */
  cornerBadges?: ReactNode
  /** 'row' = runtime horizontal row; 'card' = catalog-style equal-height grid card. */
  variant?: 'row' | 'card'
  /** Card variant: highlight the current effective connector with a tinted background. */
  highlight?: boolean
}

/**
 * Single shared connector grammar for every connector list (directory / runtime).
 * One entity, one status grammar (deriveHealth); two layouts: horizontal row for
 * triage (runtime) and catalog-style grid card for configuration browsing (directory).
 */
export default function ConnectorBlock({ connector, actions, children, badges, cornerBadges, details, variant = 'row', highlight = false }: ConnectorBlockProps) {
  const { t } = useTranslation()
  const [expanded, setExpanded] = useState(false)
  const detailsId = useId()
  const health = deriveHealth(connector, t)
  const TypeIcon = connectorTypeIcon(connector.type)
  const typeLabel = t(`integration.types.${connector.type}`, {
    defaultValue: (connector.type || 'unknown').toUpperCase(),
  })
  const lastProbe = connector.simulated === true
    ? t('integration.runtimeProbeNotApplicable', { defaultValue: 'Not applicable (simulated)' })
    : connector.lastCheckedAt
      ? formatDateTime(connector.lastCheckedAt)
      : t('integration.neverProbed', { defaultValue: 'Never probed' })

  const identity = (
    <div className="min-w-0">
      <h3 className="truncate text-sm font-medium text-surface-ink" title={connector.name}>
        {connector.name}
      </h3>
      <p className="truncate font-mono text-xs text-surface-muted" title={connector.id}>
        {connector.id}
      </p>
    </div>
  )
  const icon = (
    <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-page text-status-info">
      <TypeIcon className="h-4 w-4" aria-hidden="true" />
    </div>
  )

  if (variant === 'card') {
    return (
      <article
        data-testid="connector-block"
        aria-current={highlight ? 'true' : undefined}
        className={`flex h-full flex-col rounded-md border p-3.5 ${
          highlight ? 'border-status-info-border bg-status-info-bg' : 'border-surface-border bg-surface-card'
        }`}
      >
        <div className="flex items-start gap-2.5">
          {icon}
          <div className="min-w-0 flex-1">
            {identity}
            {highlight && (
              <span className="sr-only">
                {t('integration.omsEffective.currentBadge', { defaultValue: 'Current' })}
              </span>
            )}
          </div>
          <div className="flex max-w-[55%] shrink-0 flex-col items-end gap-1.5">
            <StatusInline tone={health.tone} label={health.label} className="text-xs" />
            {cornerBadges}
          </div>
        </div>
        {badges && (
          <div className="mt-2.5 flex flex-wrap items-center gap-1.5">
            {badges}
          </div>
        )}
        {children}
        {details && expanded && (
          <div
            id={detailsId}
            className="mt-2.5 space-y-2.5 rounded-md border border-surface-border/60 bg-surface-page p-3"
          >
            <div className="text-xs text-surface-muted" title={lastProbe}>
              {t('integration.lastProbeLabel', { defaultValue: 'Last probe' })}: {lastProbe}
            </div>
            {details}
          </div>
        )}
        <div className="mt-auto flex flex-wrap items-center justify-between gap-2 border-t border-surface-border/60 pt-3">
          {details ? (
            <button
              type="button"
              aria-expanded={expanded}
              aria-controls={detailsId}
              onClick={() => setExpanded((value) => !value)}
              className="inline-flex min-h-[32px] items-center gap-1 rounded px-1.5 text-xs text-surface-muted transition-colors hover:bg-surface-page hover:text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
            >
              {expanded ? <ChevronUp className="h-3.5 w-3.5" aria-hidden="true" /> : <ChevronDown className="h-3.5 w-3.5" aria-hidden="true" />}
              {expanded
                ? t('common.collapse', { defaultValue: 'Collapse' })
                : t('common.expand', { defaultValue: 'Expand' })}
            </button>
          ) : (
            <span className="min-w-0 truncate text-xs text-surface-muted" title={lastProbe}>{lastProbe}</span>
          )}
          {actions && <div className="flex min-w-0 flex-wrap items-center justify-end gap-1">{actions}</div>}
        </div>
      </article>
    )
  }

  return (
    <article data-testid="connector-block" className="rounded-md border border-surface-border bg-surface-card p-3.5">
      <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:gap-3">
        <div className="flex min-w-0 flex-1 items-center gap-2">
          {icon}
          {identity}
        </div>
        <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />
        <div className="hidden min-w-0 flex-1 truncate text-xs text-surface-secondary lg:block">
          {sourceLabel(connector, t)} · {typeLabel}
          {connector.environment ? ` · ${connector.environment}` : ''}
        </div>
        <div className="text-xs tabular-nums text-surface-muted sm:w-36 sm:text-right">{lastProbe}</div>
        {actions && <div className="flex min-w-0 flex-wrap items-center justify-end gap-1.5">{actions}</div>}
      </div>
      {children}
    </article>
  )
}
