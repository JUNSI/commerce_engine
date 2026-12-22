import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Activity, ArrowRightLeft, CreditCard, Database, Eye, FileCode2, Globe, Lock, Search, Server, ShieldCheck, Truck, Users } from 'lucide-react'
import Input from '@/components/ui/Input'
import NativeSelect from '@/components/ui/NativeSelect'
import Button from '@/components/ui/Button'
import Badge from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'
import EmptyState from '@/components/EmptyState'
import {
  deriveHealth,
  healthDetailLabel,
  isAuthorizationApplicable,
  isConnectorReadOnly,
  sourceBadgeTone,
  sourceKind,
  sourceLabel,
  type IntegrationConnector,
} from './integrationUtils'

interface AdapterDirectoryPanelProps {
  integrations: IntegrationConnector[]
  onViewDetail: (connectorId: string) => void
  isGroup: boolean
  initialType?: string
  probeEnabled?: boolean
}

const TYPE_ICONS: Record<string, React.ElementType> = {
  oms: ArrowRightLeft,
  payment: CreditCard,
  channel: Globe,
  logistics: Truck,
  sap: Database,
  crm: Users,
}

function typeIcon(type: string) {
  return TYPE_ICONS[type] || Server
}

export default function AdapterDirectoryPanel({
  integrations,
  onViewDetail,
  isGroup,
  initialType,
  probeEnabled = false,
}: AdapterDirectoryPanelProps) {
  const { t } = useTranslation()
  const [typeFilter, setTypeFilter] = useState(initialType || 'all')
  const [search, setSearch] = useState('')

  const types = useMemo(
    () => Array.from(new Set(integrations.map((item) => item.type).filter(Boolean))).sort(),
    [integrations],
  )

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase()
    return integrations.filter((item) => {
      if (typeFilter !== 'all' && item.type !== typeFilter) return false
      if (!q) return true
      return [
        item.name,
        item.id,
        item.type,
        item.provider,
        item.mappingProfile,
        item.instanceId,
        item.environment,
        item.healthPath,
        item.configSource,
      ]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(q))
    })
  }, [integrations, typeFilter, search])

  return (
    <div className="space-y-4">
      <div
        role="note"
        className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg p-4 text-xs text-status-info"
      >
        <Lock className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
        <div>
          <p className="text-sm font-medium">
            {t('integration.adaptersReadOnlyTitle', { defaultValue: 'Read-only adapter directory' })}
          </p>
          <p className="mt-0.5 leading-relaxed">
            {t('integration.adaptersReadOnlyDesc', {
              defaultValue:
                'Connectors are sourced from Integration Runtime. Legacy adapter create/edit/enable/delete, field mapping and interface test write actions are retired here; Payment Runtime connectors are always read-only. Configuration changes use the feature-flagged declarative import path and are audited.',
            })}
          </p>
          <p className="mt-1 flex flex-wrap items-center gap-2">
            <Badge tone={probeEnabled ? 'success' : 'default'} size="sm">
              <ShieldCheck className="h-3 w-3" aria-hidden="true" />
              {probeEnabled
                ? t('integration.probeEnabled', { defaultValue: 'Live health probe enabled' })
                : t('integration.probeDisabled', { defaultValue: 'Live health probe disabled by feature flag' })}
            </Badge>
          </p>
        </div>
      </div>

      <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex flex-wrap items-center gap-2">
          <NativeSelect
            id="adapter-type-filter"
            aria-label={t('integration.typeFilter', { defaultValue: 'Filter by type' })}
            value={typeFilter}
            onChange={(e) => setTypeFilter(e.target.value)}
            className="min-w-[180px]"
          >
            <option value="all">{t('common.all')}</option>
            {types.map((type) => (
              <option key={type} value={type}>
                {t(`integration.types.${type}`, { defaultValue: type.toUpperCase() })}
              </option>
            ))}
          </NativeSelect>
          <div className="relative min-w-[220px] flex-1">
            <Search className="absolute left-2.5 top-1/2 z-10 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
            <Input
              id="adapter-directory-search"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={t('integration.searchPlaceholder', { defaultValue: 'Search name, ID, type, description…' })}
              aria-label={t('integration.searchPlaceholder', { defaultValue: 'Search name, ID, type, description…' })}
              className="pl-9"
            />
          </div>
        </div>
        <div className="flex flex-wrap gap-2">
          <Link
            to="/av/adapters"
            className="inline-flex min-h-[40px] items-center gap-1.5 rounded-md border border-surface-border bg-surface-card px-3 py-2 text-xs font-medium text-surface-secondary hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
          >
            <Activity className="h-4 w-4" aria-hidden="true" />
            {t('integration.openObservability', { defaultValue: 'Adapter observability' })}
          </Link>
          <Link
            to="/sc/audit"
            className="inline-flex min-h-[40px] items-center gap-1.5 rounded-md border border-surface-border bg-surface-card px-3 py-2 text-xs font-medium text-surface-secondary hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
          >
            <FileCode2 className="h-4 w-4" aria-hidden="true" />
            {t('integration.openAuditLog', { defaultValue: 'Governance audit log' })}
          </Link>
        </div>
      </div>

      {integrations.length === 0 ? (
        <EmptyState variant="empty" title={t('integration.noIntegrations')} />
      ) : filtered.length === 0 ? (
        <EmptyState
          variant="empty"
          compact
          title={t('integration.noMatchingConnectors', { defaultValue: 'No matching connectors' })}
        />
      ) : (
        <div className="space-y-3">
          {filtered.map((item) => {
            const health = deriveHealth(item, t)
            const kind = sourceKind(item)
            const readOnly = isConnectorReadOnly(item, { isGroup })
            const TypeIcon = typeIcon(item.type)
            const typeLabel = t(`integration.types.${item.type}`, { defaultValue: item.type.toUpperCase() })
            return (
              <article key={item.id} className="rounded-md border border-surface-border bg-surface-card p-4">
                <div className="flex flex-col gap-3 lg:flex-row lg:items-start lg:justify-between">
                  <div className="flex min-w-0 items-start gap-3">
                    <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-page text-status-info">
                      <TypeIcon className="h-4 w-4" aria-hidden="true" />
                    </div>
                    <div className="min-w-0">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <h3 className="text-sm font-semibold text-surface-ink">{item.name}</h3>
                        <Badge tone="default" size="sm">{typeLabel}</Badge>
                        <Badge tone={sourceBadgeTone(kind)} size="sm">{sourceLabel(item, t)}</Badge>
                        {readOnly && (
                          <Badge tone="default" size="sm">
                            <Lock className="h-3 w-3" aria-hidden="true" />
                            {t('integration.readOnly', { defaultValue: 'Read-only' })}
                          </Badge>
                        )}
                        {!isAuthorizationApplicable(item) && item.type === 'oms' && (
                          <Badge tone="default" size="sm">
                            {t('integration.maisonScoped', { defaultValue: 'Maison-scoped' })}
                          </Badge>
                        )}
                      </div>
                      <p className="mt-0.5 break-all font-mono text-xs text-surface-muted">{item.id}</p>
                      {item.description && (
                        <p className="mt-1 line-clamp-2 text-xs leading-relaxed text-surface-secondary">
                          {item.description}
                        </p>
                      )}
                    </div>
                  </div>
                  <div className="flex shrink-0 flex-col items-start gap-2 sm:flex-row sm:items-center lg:flex-col lg:items-end">
                    <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />
                    <Button type="button" size="sm" variant="secondary" onClick={() => onViewDetail(item.id)}>
                      <Eye className="h-4 w-4" aria-hidden="true" />
                      {t('integration.viewDetails', { defaultValue: 'View Details' })}
                    </Button>
                  </div>
                </div>
                <dl className="mt-3 grid grid-cols-1 gap-x-4 gap-y-2 border-t border-surface-border/60 pt-3 text-xs sm:grid-cols-2 lg:grid-cols-4">
                  <div className="min-w-0">
                    <dt className="text-surface-muted">{t('integration.provider', { defaultValue: 'Provider' })}</dt>
                    <dd className="mt-0.5 font-medium text-surface-ink">{item.provider || '-'}</dd>
                    <dd className="mt-0.5 break-all font-mono text-surface-muted">{item.mappingProfile || '-'}</dd>
                  </div>
                  <div className="min-w-0">
                    <dt className="text-surface-muted">{t('integration.instance', { defaultValue: 'Instance' })}</dt>
                    <dd className="mt-0.5 break-all font-mono text-surface-ink">{item.instanceId || '-'}</dd>
                    <dd className="mt-0.5 text-surface-muted">
                      {item.environment || '-'} · {item.instanceVersion || item.version || '-'}
                    </dd>
                  </div>
                  <div className="min-w-0">
                    <dt className="text-surface-muted">{t('integration.authMode', { defaultValue: 'Auth Mode' })}</dt>
                    <dd className="mt-0.5 font-medium text-surface-ink">{item.authMode || 'NONE'}</dd>
                    {item.authMode && item.authMode.toUpperCase() !== 'NONE' && (
                      <dd className="mt-0.5 text-surface-muted">
                        {item.credentialConfigured
                          ? t('integration.credentialConfigured', { defaultValue: 'Secret reference configured' })
                          : t('integration.credentialMissing', { defaultValue: 'Credential reference missing' })}
                      </dd>
                    )}
                  </div>
                  <div className="min-w-0">
                    <dt className="text-surface-muted">{t('integration.configSource', { defaultValue: 'Config Source' })}</dt>
                    <dd className="mt-0.5 text-surface-ink">{item.configSource || '-'}</dd>
                    <dd className="mt-0.5 break-all font-mono text-surface-muted">{item.configVersion || '-'}</dd>
                  </div>
                </dl>
                <div className="mt-2 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-surface-muted">
                  <span className="font-mono">{item.healthPath || '/health'}</span>
                  <span className="min-w-0 break-words">{healthDetailLabel(item, t)}</span>
                </div>
              </article>
            )
          })}
        </div>
      )}
    </div>
  )
}
