import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { workspaceDescription } from '@/utils/workspace'
import { RefreshCw, Lock, Unlock, Info, ChevronDown, ChevronRight, ExternalLink } from 'lucide-react'
import WorkspaceOverview from '@/components/business/workspace/WorkspaceOverview'
import BrandList from '@/components/business/workspace/BrandList'
import CapabilityMatrix from '@/components/business/capability/CapabilityMatrix'
import EmptyState from '@/components/EmptyState'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import StatusBadge from '@/components/ui/StatusBadge'
import Badge from '@/components/ui/Badge'
import { useConsole } from '@/contexts/ConsoleContext'
import { configApi, isStaleError, workspaceApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'

const CHANNELS = ['web', 'crc', 'retail']

interface Props {
  section?: 'overview' | 'maisons' | 'capabilities'
}

function isGroupTechnicalConfig(item: any): boolean {
  const scope = String(item?.scope || '').toUpperCase()
  const key = String(item?.key || '')
  return scope === 'GROUP' || key.startsWith('security.') || key.startsWith('platform.') || key.startsWith('group.')
}

function isTechnicalCapability(row: any): boolean {
  const key = String(row?.featureKey || '')
  return key.startsWith('platform.') || key.startsWith('technical.') || key.startsWith('infra.')
}

function formatConfigValue(item: any): string {
  if (item?.value === null || item?.value === undefined || item.value === '') return '—'
  const value = item.value
  if (typeof value === 'boolean') return value ? 'true' : 'false'
  if (typeof value === 'object') {
    try { return JSON.stringify(value) } catch { return String(value) }
  }
  return String(value)
}

const STATUS_TONE: Record<string, 'success' | 'warning' | 'danger' | 'info' | 'default'> = {
  SET: 'success',
  INHERITED: 'info',
  LOCKED: 'warning',
  MISSING: 'default',
  DISABLED: 'default',
  EXTERNAL_READONLY: 'info',
}

export default function WorkspacePage({ section = 'overview' }: Props) {
  const { t } = useTranslation()
  const { state, setWorkspace, reloadWorkspace } = useConsole()
  const [selectedBrandId, setSelectedBrandId] = useState<string | null>(null)
  const [capabilities, setCapabilities] = useState<any[]>(state.capabilities)
  const [capError, setCapError] = useState<string | null>(null)
  const [capLoading, setCapLoading] = useState(false)
  const [channel, setChannel] = useState('web')
  const [configItems, setConfigItems] = useState<any[]>([])
  const [configLoading, setConfigLoading] = useState(false)
  const [configError, setConfigError] = useState<string | null>(null)
  const [expandedConfig, setExpandedConfig] = useState<Record<string, boolean>>({})
  const [reloading, setReloading] = useState(false)
  const [capRetry, setCapRetry] = useState(0)
  const capSeq = useRef(0)
  const configSeq = useRef(0)

  const workspace = state.currentWorkspace
  const workspaceId = state.workspaceId
  const isGroup = workspace?.type === 'group'
  const generation = state.generation

  const brands = useMemo(() => (isGroup ? [] : (state.brands || [])), [isGroup, state.brands])
  const visibleCapabilities = useMemo(
    () => (isGroup ? capabilities.filter(isTechnicalCapability) : capabilities),
    [capabilities, isGroup],
  )
  const visibleConfigItems = useMemo(
    () => (isGroup ? configItems.filter(isGroupTechnicalConfig) : configItems),
    [configItems, isGroup],
  )
  const displayWorkspaces = useMemo(
    () => (section === 'maisons' ? state.workspaces.filter((w) => w.type === 'maison') : state.workspaces),
    [state.workspaces, section],
  )

  useEffect(() => {
    setCapabilities(state.capabilities)
    setSelectedBrandId(null)
    setCapError(null)
  }, [state.capabilities, workspaceId])

  useEffect(() => {
    let active = true
    if (!workspaceId || isGroup) {
      setCapabilities(state.capabilities)
      setCapLoading(false)
      return
    }
    if (!selectedBrandId) {
      setCapabilities(state.capabilities)
      setCapLoading(false)
      setCapError(null)
      return
    }
    const seq = ++capSeq.current
    setCapLoading(true)
    setCapError(null)
    setCapabilities([])
    workspaceApi.capabilities(workspaceId, selectedBrandId)
      .then((rows) => {
        if (active && seq === capSeq.current) setCapabilities((rows as any[]) || [])
      })
      .catch((err) => {
        if (active && seq === capSeq.current && !isStaleError(err)) {
          setCapError(apiErrorMessage(err, t, 'workspace.capabilityLoadFailed'))
        }
      })
      .finally(() => {
        if (active && seq === capSeq.current) setCapLoading(false)
      })
    return () => { active = false }
  }, [workspaceId, selectedBrandId, state.capabilities, isGroup, generation, t, capRetry])

  const loadConfig = useCallback(async () => {
    if (!workspace) return
    const seq = ++configSeq.current
    setConfigLoading(true)
    setConfigError(null)
    setConfigItems([])
    try {
      const items = await configApi.detailed({
        tenantId: workspace.tenantId,
        maisonId: workspace.maisonId || workspace.tenantId,
        channelType: channel,
      })
      if (seq === configSeq.current) setConfigItems(items || [])
    } catch (err: any) {
      if (seq === configSeq.current && !isStaleError(err)) {
        setConfigError(apiErrorMessage(err, t, 'workspace.configLoadFailed'))
      }
    } finally {
      if (seq === configSeq.current) setConfigLoading(false)
    }
  }, [workspace, channel, t])

  useEffect(() => {
    void loadConfig()
    return () => { configSeq.current += 1 }
  }, [loadConfig, generation])

  const handleReload = async () => {
    setReloading(true)
    try {
      await reloadWorkspace()
    } finally {
      setReloading(false)
    }
  }

  const scopeLabel = (scope: string) => {
    const key = `workspace.scope_${scope}`
    const translated = t(key)
    return translated === key ? scope : translated
  }

  if (state.loadingWorkspace && !workspace) {
    return (
      <div className="space-y-4" aria-busy="true">
        <div className="h-7 w-56 bg-surface-subtle rounded animate-pulse" />
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
          {[0, 1, 2].map((i) => <div key={i} className="h-28 bg-surface-subtle rounded-xl animate-pulse" />)}
        </div>
      </div>
    )
  }

  if (state.workspaceError && !workspace) {
    return (
      <div className="bg-surface-card border border-surface-border rounded-xl p-4">
        <EmptyState variant="error" description={state.workspaceError} onRetry={() => void reloadWorkspace()} />
      </div>
    )
  }

  if (state.workspaces.length === 0) {
    return (
      <div className="bg-surface-card border border-surface-border rounded-xl p-4">
        <EmptyState variant="empty" title={t('workspace.noWorkspaces')} description={t('workspace.noWorkspacesHint', { defaultValue: 'Your account has no authorized workspaces. Contact an administrator.' })} />
      </div>
    )
  }

  if (!workspace) return <PageState state="loading" />

  const title = section === 'capabilities'
    ? t('menu.platformCapabilities')
    : section === 'maisons' ? t('menu.maisons') : t('workspace.title')

  const showWorkspaces = section !== 'capabilities'
  const showCapabilities = section !== 'maisons' && (!isGroup || section === 'capabilities')
  const showBrands = section === 'overview' && !isGroup && brands.length > 0
  const showConfig = section === 'overview' && !isGroup

  return (
    <div className="space-y-6">
      <PageHeader
        title={title}
        subtitle={isGroup
          ? t('workspace.groupConfigHint')
          : `${workspace.name} — ${workspaceDescription(workspace, t) || t('workspace.selectWorkspace')}`}
        meta={(
          <>
            <Badge tone={isGroup ? 'info' : 'success'}>{isGroup ? t('workspace.group') : t('workspace.maison')}</Badge>
            {workspace.synthetic && <Badge tone="warning">{t('workspace.synthetic')}</Badge>}
          </>
        )}
        actions={
          <button
            type="button"
            onClick={() => void handleReload()}
            disabled={reloading || state.loadingWorkspace}
            className="inline-flex min-h-[40px] items-center gap-1.5 px-3 py-1.5 rounded-lg border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle disabled:opacity-50"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${reloading || state.loadingWorkspace ? 'animate-spin' : ''}`} aria-hidden="true" />
            {t('common.refresh')}
          </button>
        }
      />

      {isGroup && section === 'overview' && (
        <div className="rounded-xl border border-status-info-border bg-status-info-bg p-4 text-sm text-status-info">
          {t('workspace.groupScopeNotice', { defaultValue: 'Group workspace only displays technical governance and workspace boundaries. Commercial channels, capabilities and pricing belong to each Maison.' })}
        </div>
      )}

      {showWorkspaces && (
        <section>
          <h2 className="text-sm font-medium text-surface-muted mb-3">{t('workspace.availableSpaces')}</h2>
          {displayWorkspaces.length === 0 ? (
            <EmptyState variant="empty" compact description={t('workspace.noWorkspaces')} />
          ) : (
            <WorkspaceOverview
              workspaces={displayWorkspaces as any}
              currentWorkspaceId={state.workspaceId}
              onSelectWorkspace={(id) => {
                if (id !== state.workspaceId) void setWorkspace(id)
              }}
            />
          )}
        </section>
      )}

      {showCapabilities && (
        <section id="capabilities">
          <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
            <div>
              <h2 className="text-sm font-medium text-surface-ink">{section === 'capabilities' ? t('menu.platformCapabilities') : t('workspace.capability')}</h2>
              <p className="text-xs text-surface-muted mt-0.5">
                {isGroup
                  ? t('workspace.groupCapabilityHint', { defaultValue: 'Group only reviews platform/technical capabilities; commercial capabilities are managed per Maison.' })
                  : t('workspace.capabilityHint')}
                {!isGroup && selectedBrandId ? ` · ${selectedBrandId}` : ''}
              </p>
            </div>
            {!isGroup && brands.length > 0 && (
              <div className="flex items-center gap-2 text-xs">
                <label htmlFor="brand-filter" className="text-surface-muted">{t('workspace.brand')}</label>
                <select
                  id="brand-filter"
                  value={selectedBrandId || ''}
                  onChange={(e) => setSelectedBrandId(e.target.value || null)}
                  className="min-h-[36px] rounded-lg border border-surface-border bg-surface-card px-2 py-1.5 text-xs text-surface-ink"
                >
                  <option value="">{t('common.all')}</option>
                  {brands.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
                </select>
              </div>
            )}
          </div>
          {capLoading && <div role="status" className="text-xs text-surface-muted mb-2">{t('common.loading')}</div>}
          {capError && (
            <div role="alert" className="text-xs text-status-error mb-2 flex items-center gap-2">
              {capError}
              <button type="button" className="underline" onClick={() => setCapRetry((prev) => prev + 1)}>{t('common.retry')}</button>
            </div>
          )}
          {!capLoading && !capError && (
            visibleCapabilities.length === 0 ? (
              <EmptyState variant="empty" compact description={isGroup ? t('workspace.noTechnicalCapabilities', { defaultValue: 'No technical capabilities are exposed in the Group workspace.' }) : undefined} />
            ) : (
              <CapabilityMatrix rows={visibleCapabilities as any} channels={CHANNELS} />
            )
          )}
        </section>
      )}

      {showBrands && (
        <section>
          <h2 className="text-sm font-medium text-surface-ink mb-3">{t('workspace.brand')} ({brands.length})</h2>
          <BrandList brands={brands as any} onSelectBrand={(id) => setSelectedBrandId(id)} />
        </section>
      )}

      {showConfig && (
        <section>
          <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
            <div>
              <h2 className="text-sm font-medium text-surface-ink">{t('workspace.effectiveConfig')}</h2>
              <p className="text-xs text-surface-muted mt-0.5">{t('workspace.configHint')}</p>
            </div>
            <div className="flex items-center gap-2 text-xs">
              <label htmlFor="config-channel" className="text-surface-muted">{t('workspace.channel')}</label>
              <select
                id="config-channel"
                value={channel}
                onChange={(e) => setChannel(e.target.value)}
                className="min-h-[36px] rounded-lg border border-surface-border bg-surface-card px-2 py-1.5 text-xs text-surface-ink"
              >
                {CHANNELS.map((ch) => <option key={ch} value={ch}>{t(`policy.channels.${ch}`)}</option>)}
              </select>
            </div>
          </div>
          {configLoading && <div role="status" className="h-24 rounded-xl border border-surface-border bg-surface-subtle animate-pulse" />}
          {configError && !configLoading && (
            <div role="alert" className="rounded-xl border border-status-error-border bg-status-error-bg p-4 text-sm text-status-error flex items-center justify-between gap-2">
              <span>{configError}</span>
              <button type="button" onClick={() => void loadConfig()} className="min-h-[36px] px-3 py-1.5 rounded-lg border border-status-error-border text-xs font-medium hover:bg-black/5">{t('common.retry')}</button>
            </div>
          )}
          {!configLoading && !configError && visibleConfigItems.length === 0 && (
            <div className="rounded-xl border border-surface-border bg-surface-card p-4 flex items-center gap-2 text-xs text-surface-muted">
              <Info className="w-4 h-4" aria-hidden="true" /> {t('common.noData')}
            </div>
          )}
          {!configLoading && !configError && visibleConfigItems.length > 0 && (
            <div className="bg-surface-card border border-surface-border rounded-xl overflow-x-auto">
              <table className="w-full text-sm min-w-[760px]">
                <caption className="sr-only">{t('workspace.effectiveConfig')}</caption>
                <thead className="bg-surface-subtle border-b border-surface-border">
                  <tr>
                    <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted w-8" />
                    <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted">{t('workspace.configKey')}</th>
                    <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted">{t('workspace.configValue')}</th>
                    <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted">{t('workspace.configScope')}</th>
                    <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted">{t('workspace.configStatus')}</th>
                    <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted">{t('workspace.configLocked')}</th>
                    <th scope="col" className="px-4 py-3 text-left font-medium text-surface-muted">{t('workspace.configVersion')}</th>
                  </tr>
                </thead>
                <tbody>
                  {visibleConfigItems.map((item) => {
                    const isExternal = item.status === 'EXTERNAL_READONLY' || item.externalReadOnly || item.scope === 'EXTERNAL'
                    const expanded = !!expandedConfig[item.key]
                    const status = item.status || (item.locked ? 'LOCKED' : 'SET')
                    return (
                      <FragmentRow
                        key={item.key}
                        item={item}
                        expanded={expanded}
                        status={status}
                        tone={STATUS_TONE[status] || 'default'}
                        isExternal={isExternal}
                        scopeLabel={scopeLabel}
                        onToggle={() => setExpandedConfig((prev) => ({ ...prev, [item.key]: !prev[item.key] }))}
                      />
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}
    </div>
  )
}

function FragmentRow({
  item,
  expanded,
  status,
  tone,
  isExternal,
  scopeLabel,
  onToggle,
}: {
  item: any
  expanded: boolean
  status: string
  tone: 'success' | 'warning' | 'danger' | 'info' | 'default'
  isExternal: boolean
  scopeLabel: (scope: string) => string
  onToggle: () => void
}) {
  const { t } = useTranslation()
  const detailsId = `config-detail-${String(item.key).replace(/[^a-zA-Z0-9]/g, '-')}`
  const resolvedSource = item.definitionOwner || item.source || item.scope
  const resolution = item.resolution && typeof item.resolution === 'object'
    ? Object.entries(item.resolution).map(([k, v]) => `${k}: ${String(v)}`).join(' · ')
    : item.resolution
  return (
    <>
      <tr className="border-b border-surface-border/60 align-top">
        <td className="px-2 py-3">
          <button
            type="button"
            onClick={onToggle}
            aria-expanded={expanded}
            aria-controls={detailsId}
            aria-label={t('common.details', { defaultValue: 'Details' })}
            className="inline-flex h-9 w-9 items-center justify-center rounded-lg text-surface-muted hover:bg-surface-subtle"
          >
            {expanded ? <ChevronDown className="w-4 h-4" /> : <ChevronRight className="w-4 h-4" />}
          </button>
        </td>
        <td className="px-4 py-3">
          <div className="font-mono text-xs text-surface-ink break-all">{item.key}</div>
          {item.description && <div className="text-xs text-surface-muted mt-0.5">{item.description}</div>}
          <div className="flex flex-wrap gap-1 mt-1">
            {item.hardConstraint && <Badge tone="warning" size="sm">{t('workspace.hardConstraint', { defaultValue: 'Hard constraint' })}</Badge>}
            {isExternal && <Badge tone="info" size="sm">{t('workspace.externalReadOnly', { defaultValue: 'External · read-only' })}</Badge>}
            {item.type && <Badge tone="default" size="sm">{item.type}</Badge>}
          </div>
        </td>
        <td className="px-4 py-3 text-surface-ink break-all">{formatConfigValue(item)}</td>
        <td className="px-4 py-3 text-xs text-surface-muted">
          <div className="flex flex-wrap items-center gap-1">
            <Badge tone="default" size="sm">{isExternal ? t('workspace.configExternal') : scopeLabel(item.scope)}</Badge>
            <span>{resolvedSource}</span>
          </div>
        </td>
        <td className="px-4 py-3 text-xs">
          <StatusBadge
            tone={tone}
            size="sm"
            label={t(`workspace.configStatuses.${status}`, { defaultValue: status })}
          />
        </td>
        <td className="px-4 py-3 text-xs">
          {item.locked || isExternal
            ? (
              <span className="inline-flex items-center gap-1 text-status-warning">
                <Lock className="w-3.5 h-3.5" aria-hidden="true" />
                {isExternal ? t('workspace.externalReadOnly', { defaultValue: 'Read-only' }) : (item.lockedBy || t('overview.locked'))}
              </span>
            )
            : (
              <span className="inline-flex items-center gap-1 text-surface-muted">
                <Unlock className="w-3.5 h-3.5" aria-hidden="true" /> —
              </span>
            )}
        </td>
        <td className="px-4 py-3 text-xs font-mono text-surface-muted">
          {item.version !== null && item.version !== undefined ? `v${item.version}` : '—'}
        </td>
      </tr>
      {expanded && (
        <tr id={detailsId} className="border-b border-surface-border/60 bg-surface-subtle/50">
          <td colSpan={7} className="px-4 py-3 text-xs text-surface-secondary space-y-1">
            {item.description && <div><span className="text-surface-muted">{t('common.description')}:</span> {item.description}</div>}
            <div><span className="text-surface-muted">{t('workspace.definitionOwner', { defaultValue: 'Definition owner' })}:</span> {item.definitionOwner || item.source || '—'}</div>
            {item.allowedValues && <div><span className="text-surface-muted">{t('workspace.allowedValues', { defaultValue: 'Allowed values' })}:</span> {Array.isArray(item.allowedValues) ? item.allowedValues.join(', ') : String(item.allowedValues)}</div>}
            {(item.min !== undefined || item.max !== undefined) && <div><span className="text-surface-muted">{t('workspace.allowedRange', { defaultValue: 'Range' })}:</span> {item.min ?? '—'} ~ {item.max ?? '—'}</div>}
            {resolution && <div><span className="text-surface-muted">{t('workspace.resolutionChain', { defaultValue: 'Resolution' })}:</span> {String(resolution)}</div>}
            <div className="flex items-center gap-1 text-surface-muted mt-1">
              <ExternalLink className="w-3.5 h-3.5" aria-hidden="true" />
              {t('workspace.resolvedValueHint', { defaultValue: 'Effective value is resolved from the scope chain; external master data is always read-only.' })}
            </div>
          </td>
        </tr>
      )}
    </>
  )
}
