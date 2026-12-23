import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import StatusBadge from '@/components/ui/StatusBadge'
import { formatDateTime } from '@/utils/format'
import { connectorTypeIcon, deriveHealth, sourceLabel, type IntegrationConnector } from './integrationUtils'

interface ConnectorBlockProps {
  connector: IntegrationConnector
  /** Right-aligned action buttons (probe / view details). */
  actions?: ReactNode
  /** Extra per-view content (e.g. configuration metadata grid in the directory). */
  children?: ReactNode
}

/**
 * Single shared connector row grammar for every connector list (directory / runtime).
 * One entity, one status grammar (deriveHealth), one column baseline:
 * identity + health + source/type/env + last probe + actions.
 */
export default function ConnectorBlock({ connector, actions, children }: ConnectorBlockProps) {
  const { t } = useTranslation()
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

  return (
    <article data-testid="connector-block" className="rounded-md border border-surface-border bg-surface-page p-3.5">
      <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:gap-3">
        <div className="flex min-w-0 flex-1 items-center gap-2">
          <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-card text-status-info">
            <TypeIcon className="h-4 w-4" aria-hidden="true" />
          </div>
          <div className="min-w-0">
            <h3 className="truncate text-sm font-medium text-surface-ink" title={connector.name}>
              {connector.name}
            </h3>
            <p className="truncate font-mono text-xs text-surface-muted" title={connector.id}>
              {connector.id}
            </p>
          </div>
        </div>
        <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />
        <div className="hidden min-w-0 flex-1 truncate text-xs text-surface-secondary lg:block">
          {sourceLabel(connector, t)} · {typeLabel}
          {connector.environment ? ` · ${connector.environment}` : ''}
        </div>
        <div className="text-xs tabular-nums text-surface-muted sm:w-36 sm:text-right">{lastProbe}</div>
        {actions && <div className="flex shrink-0 flex-wrap items-center gap-1.5">{actions}</div>}
      </div>
      {children}
    </article>
  )
}
