import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import {
  Activity,
  ExternalLink,
  Lock,
} from 'lucide-react'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'
import PageState from '@/components/PageState'
import { usePermission } from '@/hooks/usePermission'
import {
  parseIntegration,
  type IntegrationConnector,
} from './integrationUtils'

function devPortalTarget(item: any): string {
  const entry = String(item.entry || '')
  const isHttp = /^(GET|POST|PUT|DELETE|PATCH)\s+/i.test(entry)
  const isEvent = item.category === 'push' && !isHttp && /^[a-z0-9]+(\.[a-z0-9]+)+$/i.test(entry)
  if (isEvent) {
    return `/devportal/events?query=${encodeURIComponent(entry)}`
  }
  const query = isHttp ? entry.replace(/^(GET|POST|PUT|DELETE|PATCH)\s+/i, '').trim() : entry
  return `/devportal/apis?query=${encodeURIComponent(query)}`
}

type InterfaceFilter = 'all' | 'active' | 'passthrough' | 'push' | 'local'

const FILTER_ORDER: InterfaceFilter[] = ['all', 'active', 'passthrough', 'push', 'local']

const CATEGORY_TONE: Record<string, BadgeTone> = {
  active: 'info',
  passthrough: 'warning',
  push: 'success',
  local: 'default',
}

const STATE_TONE: Record<string, BadgeTone> = {
  ACTIVE: 'success',
  SIMULATED: 'warning',
  FLAG_DISABLED: 'default',
  FAIL_CLOSED: 'danger',
  CONTRACT_ONLY: 'default',
  NOT_WIRED: 'default',
  LEGACY_COMPAT: 'warning',
  CAPABILITY_ONLY: 'default',
  EXTERNAL_OWNED: 'info',
  LOCAL: 'info',
  INACTIVE: 'default',
}

interface AdapterInterfaceInventoryPanelProps {
  adapterType: string
  isGroup: boolean
  effective: any | null
  boundConnector: IntegrationConnector | null
  connectors: IntegrationConnector[]
  loading?: boolean
  error?: string | null
  onRetry?: () => void
}

/**
 * Integration API inventory for the current adapter type. The effective/active connector cards
 * are highlighted by background color above; this section shows the truthful interface catalog
 * grouped by interaction pattern (active request / passthrough / push / local projection).
 */
export default function AdapterInterfaceInventoryPanel({
  adapterType,
  isGroup,
  effective,
  boundConnector,
  connectors,
  loading = false,
  error = null,
  onRetry,
}: AdapterInterfaceInventoryPanelProps) {
  const { t } = useTranslation()
  const canViewDevPortal = usePermission('dp:api:view')
  const [filter, setFilter] = useState<InterfaceFilter>('all')

  const isOms = adapterType === 'oms'
  const connector = effective?.connector
    ? parseIntegration(effective.connector)
    : (effective?.bound === false ? null : boundConnector)
  const interfaces: any[] = Array.isArray(effective?.interfaces) ? effective.interfaces : []
  const highlightedIds: string[] = Array.isArray(effective?.highlightedConnectorIds)
    ? effective.highlightedConnectorIds
    : []
  const highlightedConnectors = connectors.filter((item) => highlightedIds.includes(item.id))
  const typeLabel = t(`integration.types.${adapterType}`, { defaultValue: adapterType.toUpperCase() })
  const targets = isOms && connector
    ? `${connector.name} · ${connector.provider || '—'} / ${connector.mappingProfile || '—'}`
    : highlightedConnectors.length > 0
      ? highlightedConnectors.map((item) => item.name).join(' / ')
      : t('integration.omsEffective.noEffectiveConnector', { defaultValue: 'No enabled connector' })

  const categoryLabel = (category: string) => (
    category === 'push' && isOms
      ? t('integration.omsEffective.categories.pushOms', { defaultValue: 'OMS push' })
      : t(`integration.omsEffective.categories.${category}`, { defaultValue: category })
  )

  const counts = useMemo(() => {
    const result: Record<string, number> = { all: interfaces.length }
    for (const category of FILTER_ORDER) {
      if (category === 'all') continue
      result[category] = interfaces.filter((item) => item.category === category).length
    }
    return result
  }, [interfaces])

  const filteredInterfaces = useMemo(
    () => (filter === 'all' ? interfaces : interfaces.filter((item) => item.category === filter)),
    [filter, interfaces],
  )

  const heading = (
    <h2 id="adapter-inventory-title" className="flex items-center gap-2 text-base font-semibold text-surface-ink">
      <Activity className="h-4 w-4 text-status-info" aria-hidden="true" />
      {t('integration.omsEffective.interfaceInventoryTitle', { defaultValue: 'Integration API inventory' })}
    </h2>
  )

  if (isGroup) {
    return (
      <section
        aria-labelledby="adapter-inventory-title"
        data-testid="adapter-inventory-panel"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        {heading}
        <p className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <span>{t('integration.omsEffective.groupReadOnly', {
            defaultValue: 'Group workspace is read-only and has no bound OMS. Switch to a Maison workspace to inspect the effective OMS and its interface configuration.',
          })}</span>
        </p>
      </section>
    )
  }

  if (loading && !effective) {
    return (
      <section
        aria-labelledby="adapter-inventory-title"
        data-testid="adapter-inventory-panel"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        {heading}
        <PageState state="loading" compact />
      </section>
    )
  }

  if (error && !effective) {
    return (
      <section
        aria-labelledby="adapter-inventory-title"
        data-testid="adapter-inventory-panel"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        {heading}
        <EmptyState
          variant="error"
          compact
          description={error}
          onRetry={onRetry}
        />
      </section>
    )
  }

  if (isOms && (!connector || effective?.bound === false)) {
    return (
      <section
        aria-labelledby="adapter-inventory-title"
        data-testid="adapter-inventory-panel"
        className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
      >
        {heading}
        <EmptyState
          variant="empty"
          compact
          title={t('integration.omsEffective.noBindingTitle', { defaultValue: 'No effective OMS bound for this Maison' })}
          description={t('integration.omsEffective.noBindingDesc', {
            defaultValue: 'Use the switch action on an authorized OMS card above to bind an effective OMS.',
          })}
        />
      </section>
    )
  }

  return (
    <section
      aria-labelledby="adapter-inventory-title"
      data-testid="adapter-inventory-panel"
      className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
    >
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="min-w-0">
          {heading}
          <p className="mt-1 text-xs leading-relaxed text-surface-muted">
            {t('integration.omsEffective.interfaceInventoryHint', {
              defaultValue: 'Interfaces grouped by real interaction pattern: active request (CE calls OMS), passthrough (real-time OMS query), OMS push (inbound callback/events), and local projection. Only defined or wired capabilities are listed.',
            })}
          </p>
          <p className="mt-1 text-xs text-surface-secondary">
            {t('integration.omsEffective.interfaceInventoryContext', {
              type: typeLabel,
              targets,
              defaultValue: 'Based on the current effective {{type}}: {{targets}}',
            })}
          </p>
        </div>
        <span className="text-xs tabular-nums text-surface-muted">
          {t('integration.omsEffective.interfaceCount', {
            count: interfaces.length,
            defaultValue: '{{count}} interfaces',
          })}
        </span>
      </div>

      <div
        role="group"
        aria-label={t('integration.omsEffective.interfaceFilterLabel', { defaultValue: 'Filter integration interfaces' })}
        className="flex flex-wrap gap-1.5"
      >
        {FILTER_ORDER.map((option) => {
          const count = counts[option] ?? 0
          if (option !== 'all' && count === 0 && filter !== option) return null
          const active = filter === option
          return (
            <button
              key={option}
              type="button"
              aria-pressed={active}
              onClick={() => setFilter(option)}
              className={`rounded border px-2.5 py-1 text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 ${
                active
                  ? 'border-primary-700 bg-surface-subtle text-surface-ink'
                  : 'border-surface-border bg-surface-card text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
              }`}
            >
              {categoryLabel(option)}
              {' '}
              <span className="tabular-nums text-surface-muted">{count}</span>
            </button>
          )
        })}
      </div>

      {filteredInterfaces.length === 0 ? (
        <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-muted">
          {t('integration.omsEffective.noInterfaces', { defaultValue: 'No interfaces in this category.' })}
        </p>
      ) : (
        <div className="overflow-x-auto max-w-full rounded-md border border-surface-border bg-surface-card">
          <table className="w-full min-w-[960px] border-collapse text-left text-sm">
            <caption className="sr-only">
              {t('integration.omsEffective.interfaceInventoryTitle', { defaultValue: 'Integration API inventory' })}
            </caption>
            <thead className="bg-surface-subtle text-xs font-semibold tracking-[0.04em] text-surface-secondary">
              <tr>
                <th scope="col" className="border-b border-surface-border px-3 py-2.5 text-left font-semibold">
                  {t('integration.omsEffective.colInterface', { defaultValue: 'Interface' })}
                </th>
                <th scope="col" className="border-b border-l border-surface-border px-3 py-2.5 text-left font-semibold">
                  {t('integration.omsEffective.colPattern', { defaultValue: 'Pattern' })}
                </th>
                <th scope="col" className="border-b border-l border-surface-border px-3 py-2.5 text-left font-semibold">
                  {t('integration.omsEffective.entryLabel', { defaultValue: 'Platform entry' })}
                </th>
                <th scope="col" className="border-b border-l border-surface-border px-3 py-2.5 text-left font-semibold">
                  {t('integration.omsEffective.targetLabel', { defaultValue: 'Target' })}
                </th>
                <th scope="col" className="border-b border-l border-surface-border px-3 py-2.5 text-left font-semibold">
                  {t('integration.omsEffective.protocolLabel', { defaultValue: 'Protocol / Auth' })}
                </th>
                <th scope="col" className="border-b border-l border-surface-border px-3 py-2.5 text-right font-semibold">
                  {t('integration.omsEffective.colState', { defaultValue: 'State' })}
                </th>
              </tr>
            </thead>
            <tbody>
              {filteredInterfaces.map((item: any) => (
                <tr
                  key={item.id}
                  data-testid={`adapter-interface-${item.id}`}
                  data-category={item.category}
                  className="align-top odd:bg-surface-card even:bg-surface-page hover:bg-surface-subtle/50"
                >
                  <td className="border-b border-surface-border/70 px-3 py-2.5">
                    <div className="text-sm font-medium text-surface-ink">
                      {t(`integration.omsEffective.items.${item.id}.name`, { defaultValue: item.id })}
                    </div>
                    <p className="mt-0.5 max-w-[280px] break-words text-xs leading-relaxed text-surface-secondary">
                      {t(`integration.omsEffective.items.${item.id}.desc`, { defaultValue: '' })}
                    </p>
                    {canViewDevPortal && (
                      <Link
                        to={devPortalTarget(item)}
                        aria-label={t('integration.omsEffective.openInDevPortalAria', {
                          name: t(`integration.omsEffective.items.${item.id}.name`, { defaultValue: item.id }),
                          defaultValue: 'Open {{name}} in Developer Center',
                        })}
                        className="mt-1.5 inline-flex items-center gap-1 rounded text-xs font-medium text-status-info hover:underline focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                      >
                        <ExternalLink className="h-3 w-3" aria-hidden="true" />
                        {t('integration.omsEffective.openInDevPortal', { defaultValue: 'Developer Center' })}
                      </Link>
                    )}
                  </td>
                  <td className="whitespace-nowrap border-b border-l border-surface-border/70 px-3 py-2.5">
                    <div className="flex flex-col items-start gap-1">
                      <Badge tone={CATEGORY_TONE[item.category] || 'default'} size="sm">
                        {categoryLabel(item.category)}
                      </Badge>
                      <span className="text-xs text-surface-muted">
                        {t(`integration.omsEffective.directions.${item.direction}`, { defaultValue: item.direction })}
                      </span>
                    </div>
                  </td>
                  <td className="border-b border-l border-surface-border/70 px-3 py-2.5">
                    <span className="break-all font-mono text-xs text-surface-ink">{item.entry || '—'}</span>
                  </td>
                  <td className="border-b border-l border-surface-border/70 px-3 py-2.5">
                    <span className="break-all font-mono text-xs text-surface-ink">{item.target || '—'}</span>
                  </td>
                  <td className="border-b border-l border-surface-border/70 px-3 py-2.5">
                    <span className="break-words text-xs text-surface-secondary">
                      {item.protocol || '—'}
                      {item.auth ? ` · ${item.auth}` : ''}
                    </span>
                  </td>
                  <td className="whitespace-nowrap border-b border-l border-surface-border/70 px-3 py-2.5 text-right">
                    <Badge tone={STATE_TONE[item.state] || 'default'} size="sm">
                      {t(`integration.omsEffective.states.${item.state}`, { defaultValue: item.state })}
                    </Badge>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
