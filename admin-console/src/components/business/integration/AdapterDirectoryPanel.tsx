import { useEffect, useMemo, useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Activity, Archive, Eye, FileCode2, FlaskConical, Lock, Plus, Power, PowerOff, RotateCcw, Search, Settings, ShieldCheck } from 'lucide-react'
import Input from '@/components/ui/Input'
import NativeSelect from '@/components/ui/NativeSelect'
import Button from '@/components/ui/Button'
import Badge from '@/components/ui/Badge'
import EmptyState from '@/components/EmptyState'
import StatusInline from '@/components/ui/StatusInline'
import HintPopover from '@/components/ui/HintPopover'
import ConnectorBlock from './ConnectorBlock'
import {
  connectorTypeIcon,
  healthDetailLabel,
  isAuthorizationApplicable,
  isConnectorConfigurable,
  isConnectorReadOnly,
  isLifecycleEnabled,
  isPaymentOwned,
  isRetired,
  sourceKind,
  sourceLabel,
  type IntegrationConnector,
} from './integrationUtils'

function MetaTag({ tone = 'neutral', title, children }: { tone?: 'neutral' | 'warning' | 'info'; title?: string; children: ReactNode }) {
  const toneClass = tone === 'warning'
    ? 'bg-status-warning-bg text-status-warning'
    : tone === 'info'
      ? 'bg-status-info-bg text-status-info'
      : 'bg-surface-page text-surface-secondary'
  return (
    <span title={title} className={`inline-flex items-center gap-1 whitespace-nowrap rounded px-1.5 py-0.5 text-xs font-medium leading-none ${toneClass}`}>
      {children}
    </span>
  )
}

interface AdapterDirectoryPanelProps {
  integrations: IntegrationConnector[]
  onViewDetail: (connectorId: string) => void
  isGroup: boolean
  initialType?: string
  /** Locks the directory to one connector type (per-type submenu / merged OMS view); hides the type selector. */
  fixedType?: string
  probeEnabled?: boolean
  /** Shows the declarative "New connector" action (permission + Maison + feature flag gated by the page). */
  canCreate?: boolean
  onCreate?: (type?: string) => void
  /** `ic:adapter:config` permission; group workspace renders a disabled Configure with hint. */
  canConfigure?: boolean
  onConfigure?: (connector: IntegrationConnector) => void
  canLifecycle?: boolean
  lifecycleEnabled?: boolean
  onLifecycle?: (connector: IntegrationConnector, action: 'enable' | 'disable') => void
  onRetire?: (connector: IntegrationConnector, retired: boolean) => void
  onBulk?: (action: 'enable' | 'disable', connectorIds: string[]) => void
}


export default function AdapterDirectoryPanel({
  integrations,
  onViewDetail,
  isGroup,
  initialType,
  fixedType,
  probeEnabled = false,
  canCreate = false,
  onCreate,
  canConfigure = false,
  onConfigure,
  canLifecycle = false,
  lifecycleEnabled = false,
  onLifecycle,
  onRetire,
  onBulk,
}: AdapterDirectoryPanelProps) {
  const { t } = useTranslation()
  const [typeFilter, setTypeFilter] = useState(fixedType || initialType || 'all')
  const [search, setSearch] = useState('')
  const [lifecycleFilter, setLifecycleFilter] = useState<'all' | 'enabled' | 'disabled' | 'retired'>('all')

  useEffect(() => {
    if (fixedType) setTypeFilter(fixedType)
    else setTypeFilter(initialType || 'all')
  }, [initialType, fixedType])

  const types = useMemo(
    () => Array.from(new Set(integrations.map((item) => item.type).filter(Boolean))).sort(),
    [integrations],
  )

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase()
    return integrations.filter((item) => {
      if (typeFilter !== 'all' && item.type !== typeFilter) return false
      if (lifecycleFilter === 'enabled' && !isLifecycleEnabled(item)) return false
      if (lifecycleFilter === 'disabled' && (isLifecycleEnabled(item) || isRetired(item))) return false
      if (lifecycleFilter === 'retired' && !isRetired(item)) return false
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
  }, [integrations, typeFilter, search, lifecycleFilter])

  const typeGroups = useMemo(() => {
    const order = ['oms', 'payment', 'channel', 'logistics', 'sap', 'crm']
    const map = new Map<string, IntegrationConnector[]>()
    for (const item of filtered) {
      const key = String(item.type || 'other').toLowerCase()
      const list = map.get(key) || []
      list.push(item)
      map.set(key, list)
    }
    return Array.from(map.keys())
      .sort((a, b) => {
        const ia = order.indexOf(a)
        const ib = order.indexOf(b)
        return (ia === -1 ? 99 : ia) - (ib === -1 ? 99 : ib) || a.localeCompare(b)
      })
      .map((key) => [key, map.get(key) as IntegrationConnector[]] as [string, IntegrationConnector[]])
  }, [filtered])


  return (
    <div className="space-y-4">
      <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
        <div className="flex flex-wrap items-center gap-2">
          {!fixedType && (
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
          )}
          <NativeSelect
            id="adapter-lifecycle-filter"
            aria-label={t('integration.lifecycleFilter', { defaultValue: 'Filter by lifecycle' })}
            value={lifecycleFilter}
            onChange={(e) => setLifecycleFilter(e.target.value as any)}
            className="min-w-[150px]"
          >
            <option value="all">{t('integration.lifecycleAll', { defaultValue: 'All lifecycle' })}</option>
            <option value="enabled">{t('integration.enabled', { defaultValue: 'Enabled' })}</option>
            <option value="disabled">{t('integration.disabled', { defaultValue: 'Disabled' })}</option>
            <option value="retired">{t('integration.retired', { defaultValue: 'Retired' })}</option>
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
          <HintPopover label={t('integration.adaptersReadOnlyTitle', { defaultValue: 'Read-only adapter directory' })}>
            <span className="block">
              {t('integration.adaptersReadOnlyDesc', {
                defaultValue:
                  'Connectors are sourced from Integration Runtime. Legacy adapter create/edit/enable/delete, field mapping and interface test write actions are retired here; Payment Runtime connectors are always read-only. Configuration changes use the feature-flagged declarative import path and are audited.',
              })}
            </span>
            <span className="mt-1 flex flex-wrap items-center gap-2">
              <Badge tone={probeEnabled ? 'success' : 'default'} size="sm">
                <ShieldCheck className="h-3 w-3" aria-hidden="true" />
                {probeEnabled
                  ? t('integration.probeEnabled', { defaultValue: 'Live health probe enabled' })
                  : t('integration.probeDisabled', { defaultValue: 'Live health probe disabled by feature flag' })}
              </Badge>
            </span>
          </HintPopover>
        </div>
        <div className="flex flex-wrap gap-2">
          {canLifecycle && lifecycleEnabled && !isGroup && onBulk && (
            <>
              <Button type="button" size="sm" variant="secondary" onClick={() => onBulk('enable', filtered.map((item) => item.id))}>
                <Power className="h-4 w-4" aria-hidden="true" />
                {t('integration.lifecycleBulkEnable', { defaultValue: 'Enable filtered' })}
              </Button>
              <Button type="button" size="sm" variant="secondary" onClick={() => onBulk('disable', filtered.map((item) => item.id))}>
                <PowerOff className="h-4 w-4" aria-hidden="true" />
                {t('integration.lifecycleBulkDisable', { defaultValue: 'Disable filtered' })}
              </Button>
            </>
          )}
          {canCreate && onCreate && (
            <Button type="button" size="sm" variant="primary" onClick={() => onCreate(fixedType)}>
              <Plus className="h-4 w-4" aria-hidden="true" />
              {t('integration.configNew', { defaultValue: 'New connector' })}
            </Button>
          )}
          <Link
            to="/ic/landscape?tab=runtime"
            className="inline-flex min-h-[40px] items-center gap-1.5 rounded-md border border-surface-border bg-surface-card px-3 py-2 text-xs font-medium text-surface-secondary hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
          >
            <Activity className="h-4 w-4" aria-hidden="true" />
            {t('integration.openRuntimeGovernance', { defaultValue: 'Open Runtime & Governance' })}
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
        typeGroups.map(([type, items]) => {
          const TypeIcon = connectorTypeIcon(type)
          return (
          <section
            key={type}
            aria-labelledby={`adapter-type-${type}`}
            className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
          >
            <div className="flex flex-wrap items-center gap-2">
              <TypeIcon className="h-4 w-4 text-status-info" aria-hidden="true" />
              <h2 id={`adapter-type-${type}`} className="text-base font-semibold text-surface-ink">
                {t(`integration.types.${type}`, { defaultValue: type.toUpperCase() })}
              </h2>
              <span className="text-xs tabular-nums text-surface-muted">{items.length}</span>
            </div>
            <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3">
            {items.map((item) => {
            const kind = sourceKind(item)
            const readOnly = isConnectorReadOnly(item, { isGroup })
            return (
              <ConnectorBlock
                key={item.id}
                connector={item}
                variant="card"
                cornerBadges={
                  isRetired(item) ? (
                    <StatusInline tone="default" label={t('integration.retired', { defaultValue: 'Retired' })} className="text-xs" />
                  ) : isLifecycleEnabled(item) ? (
                    <StatusInline tone="success" label={t('integration.enabled', { defaultValue: 'Enabled' })} className="text-xs" />
                  ) : (
                    <StatusInline tone="default" label={t('integration.disabled', { defaultValue: 'Disabled' })} className="text-xs" />
                  )
                }
                badges={
                  <>
                    <MetaTag tone={kind === 'simulated' ? 'warning' : kind === 'live' ? 'info' : 'neutral'}>
                      {kind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
                      {sourceLabel(item, t)}
                    </MetaTag>
                    {readOnly && (
                      <MetaTag>
                        <Lock className="h-3 w-3" aria-hidden="true" />
                        {t('integration.readOnly', { defaultValue: 'Read-only' })}
                      </MetaTag>
                    )}
                    {!isAuthorizationApplicable(item) && item.type === 'oms' && (
                      <MetaTag>{t('integration.maisonScoped', { defaultValue: 'Maison-scoped' })}</MetaTag>
                    )}
                  </>
                }
                actions={
                  <>
                    {canLifecycle && onLifecycle && isConnectorConfigurable(item) && (
                      isGroup || !lifecycleEnabled ? (
                        <Button
                          type="button"
                          size="sm"
                          variant="ghost"
                          disabled
                          className="min-h-[32px] px-2 py-1.5 text-xs"
                          title={isGroup
                            ? t('integration.configGroupReadOnlyHint', { defaultValue: 'Read-only in the group workspace — switch to a Maison workspace to configure connectors' })
                            : t('integration.lifecycleFlagOff', { defaultValue: 'Disabled by feature flag (CE_INTEGRATION_LIFECYCLE_ENABLED)' })}
                        >
                          {isLifecycleEnabled(item) ? <PowerOff className="h-3.5 w-3.5" aria-hidden="true" /> : <Power className="h-3.5 w-3.5" aria-hidden="true" />}
                          {isLifecycleEnabled(item)
                            ? t('integration.lifecycleDisable', { defaultValue: 'Disable' })
                            : t('integration.lifecycleEnable', { defaultValue: 'Enable' })}
                        </Button>
                      ) : (
                        <Button
                          type="button"
                          size="sm"
                          variant="ghost"
                          className="min-h-[32px] px-2 py-1.5 text-xs"
                          onClick={() => onLifecycle(item, isLifecycleEnabled(item) ? 'disable' : 'enable')}
                        >
                          {isLifecycleEnabled(item) ? <PowerOff className="h-3.5 w-3.5" aria-hidden="true" /> : <Power className="h-3.5 w-3.5" aria-hidden="true" />}
                          {isLifecycleEnabled(item)
                            ? t('integration.lifecycleDisable', { defaultValue: 'Disable' })
                            : t('integration.lifecycleEnable', { defaultValue: 'Enable' })}
                        </Button>
                      )
                    )}
                    {canLifecycle && onRetire && !isPaymentOwned(item) && ['oms', 'logistics', 'sap', 'crm', 'channel'].includes(String(item.type || '').toLowerCase()) && (
                      isGroup || !lifecycleEnabled ? (
                        <Button
                          type="button"
                          size="sm"
                          variant="ghost"
                          disabled
                          className="min-h-[32px] px-2 py-1.5 text-xs"
                          title={isGroup
                            ? t('integration.configGroupReadOnlyHint', { defaultValue: 'Read-only in the group workspace — switch to a Maison workspace to configure connectors' })
                            : t('integration.lifecycleFlagOff', { defaultValue: 'Disabled by feature flag (CE_INTEGRATION_LIFECYCLE_ENABLED)' })}
                        >
                          {isRetired(item) ? <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" /> : <Archive className="h-3.5 w-3.5" aria-hidden="true" />}
                          {isRetired(item)
                            ? t('integration.lifecycleRestore', { defaultValue: 'Restore' })
                            : t('integration.lifecycleRetire', { defaultValue: 'Retire' })}
                        </Button>
                      ) : (
                        <Button
                          type="button"
                          size="sm"
                          variant="ghost"
                          className="min-h-[32px] px-2 py-1.5 text-xs"
                          onClick={() => onRetire(item, !isRetired(item))}
                        >
                          {isRetired(item) ? <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" /> : <Archive className="h-3.5 w-3.5" aria-hidden="true" />}
                          {isRetired(item)
                            ? t('integration.lifecycleRestore', { defaultValue: 'Restore' })
                            : t('integration.lifecycleRetire', { defaultValue: 'Retire' })}
                        </Button>
                      )
                    )}
                    {canConfigure && onConfigure && isConnectorConfigurable(item) && (
                      isGroup ? (
                        <Button
                          type="button"
                          size="sm"
                          variant="ghost"
                          disabled
                          className="min-h-[32px] px-2 py-1.5 text-xs"
                          title={t('integration.configGroupReadOnlyHint', {
                            defaultValue: 'Read-only in the group workspace — switch to a Maison workspace to configure connectors',
                          })}
                        >
                          <Settings className="h-3.5 w-3.5" aria-hidden="true" />
                          {t('integration.configConfigure', { defaultValue: 'Configure' })}
                        </Button>
                      ) : (
                        <Button
                          type="button"
                          size="sm"
                          variant="ghost"
                          className="min-h-[32px] px-2 py-1.5 text-xs"
                          onClick={() => onConfigure(item)}
                        >
                          <Settings className="h-3.5 w-3.5" aria-hidden="true" />
                          {t('integration.configConfigure', { defaultValue: 'Configure' })}
                        </Button>
                      )
                    )}
                    <Button
                      type="button"
                      size="sm"
                      variant="ghost"
                      className="min-h-[32px] px-2 py-1.5 text-xs"
                      onClick={() => onViewDetail(item.id)}
                    >
                      <Eye className="h-3.5 w-3.5" aria-hidden="true" />
                      {t('integration.viewDetails', { defaultValue: 'View Details' })}
                    </Button>
                  </>
                }
                details={
                  <>
                    <dl className="grid grid-cols-2 gap-x-3 gap-y-2 text-xs">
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
                    <div className="mb-2 mt-2 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-surface-muted">
                      <span className="font-mono">{item.healthPath || '/health'}</span>
                      <span className="min-w-0 break-words">{healthDetailLabel(item, t)}</span>
                    </div>
                  </>
                }
              >
                {item.description && (
                  <p className="mt-2 line-clamp-2 text-xs leading-relaxed text-surface-secondary">
                    {item.description}
                  </p>
                )}
              </ConnectorBlock>
            )
          })}
            </div>
          </section>
          )
        })
      )}
    </div>
  )
}
