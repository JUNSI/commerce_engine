import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Activity, Eye, FileCode2, Lock, Search, ShieldCheck } from 'lucide-react'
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
  readOnlyReasonLabel,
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
        <div className="overflow-x-auto rounded-md border border-surface-border bg-surface-card">
          <table className="min-w-full text-left text-sm">
            <thead className="border-b border-surface-border bg-surface-page text-xs uppercase tracking-wide text-surface-muted">
              <tr>
                <th scope="col" className="px-3 py-2 font-medium">{t('integration.connector', { defaultValue: 'Connector' })}</th>
                <th scope="col" className="px-3 py-2 font-medium">{t('integration.provider', { defaultValue: 'Provider' })}</th>
                <th scope="col" className="px-3 py-2 font-medium">{t('integration.instance', { defaultValue: 'Instance' })}</th>
                <th scope="col" className="px-3 py-2 font-medium">{t('integration.healthStatus')}</th>
                <th scope="col" className="px-3 py-2 font-medium">{t('integration.authMode', { defaultValue: 'Auth Mode' })}</th>
                <th scope="col" className="px-3 py-2 font-medium">{t('integration.configSource', { defaultValue: 'Config Source' })}</th>
                <th scope="col" className="px-3 py-2 font-medium">{t('integration.actions', { defaultValue: 'Actions' })}</th>
              </tr>
            </thead>
            <tbody>
              {filtered.map((item) => {
                const health = deriveHealth(item, t)
                const kind = sourceKind(item)
                const readOnly = isConnectorReadOnly(item, { isGroup })
                return (
                  <tr key={item.id} className="border-b border-surface-border/60 align-top last:border-b-0">
                    <td className="px-3 py-3">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <span className="font-medium text-surface-ink">{item.name}</span>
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
                      <div className="mt-0.5 break-all font-mono text-xs text-surface-muted">
                        {item.id} · {t(`integration.types.${item.type}`, { defaultValue: item.type.toUpperCase() })}
                      </div>
                      {item.description && (
                        <p className="mt-1 max-w-[320px] text-xs leading-relaxed text-surface-secondary">
                          {item.description}
                        </p>
                      )}
                      {readOnly && (
                        <p className="mt-1 max-w-[320px] text-xs text-surface-muted">
                          {readOnlyReasonLabel(item, t, { isGroup })}
                        </p>
                      )}
                    </td>
                    <td className="px-3 py-3 text-xs">
                      <div className="font-medium text-surface-ink">{item.provider || '-'}</div>
                      <div className="mt-0.5 font-mono text-surface-muted">{item.mappingProfile || '-'}</div>
                      <div className="mt-0.5 font-mono text-surface-muted">{item.healthPath || '/health'}</div>
                    </td>
                    <td className="px-3 py-3 text-xs">
                      <div className="break-all font-mono text-surface-ink">{item.instanceId || '-'}</div>
                      <div className="mt-0.5 text-surface-muted">
                        {item.environment || '-'} · {item.instanceVersion || item.version || '-'}
                      </div>
                    </td>
                    <td className="px-3 py-3 text-xs">
                      <StatusBadge tone={health.tone} label={health.label} icon={health.icon} size="sm" />
                      <div className="mt-1 max-w-[220px] break-words text-surface-muted">
                        {healthDetailLabel(item, t)}
                      </div>
                    </td>
                    <td className="px-3 py-3 text-xs">
                      <div className="font-medium text-surface-ink">{item.authMode || 'NONE'}</div>
                      {item.authMode && item.authMode.toUpperCase() !== 'NONE' && (
                        <div className="mt-0.5 text-surface-muted">
                          {item.credentialConfigured
                            ? t('integration.credentialConfigured', { defaultValue: 'Secret reference configured' })
                            : t('integration.credentialMissing', { defaultValue: 'Credential reference missing' })}
                        </div>
                      )}
                    </td>
                    <td className="px-3 py-3 text-xs">
                      <div className="text-surface-ink">{item.configSource || '-'}</div>
                      <div className="mt-0.5 font-mono text-surface-muted">{item.configVersion || '-'}</div>
                    </td>
                    <td className="px-3 py-3">
                      <Button type="button" size="md" variant="secondary" onClick={() => onViewDetail(item.id)}>
                        <Eye className="h-4 w-4" aria-hidden="true" />
                        {t('integration.viewDetails', { defaultValue: 'View Details' })}
                      </Button>
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}
