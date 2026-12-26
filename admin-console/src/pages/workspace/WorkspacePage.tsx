import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Info, ChevronDown, ChevronRight, ExternalLink, Building2, Store } from 'lucide-react'
import WorkspaceOverview from '@/components/business/workspace/WorkspaceOverview'
import BrandList from '@/components/business/workspace/BrandList'
import CapabilityMatrix from '@/components/business/capability/CapabilityMatrix'
import EmptyState from '@/components/EmptyState'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import SectionPanel from '@/components/ui/SectionPanel'
import Button from '@/components/ui/Button'
import StatusInline from '@/components/ui/StatusInline'
import Tag from '@/components/ui/Tag'
import NativeSelect from '@/components/ui/NativeSelect'
import { useConsole } from '@/contexts/ConsoleContext'
import { useModuleAvailability } from '@/hooks/useModuleAvailability'
import { configApi, isStaleError, workspaceApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { workspaceDescription } from '@/utils/workspace'

const CHANNELS = ['web', 'crc', 'retail']
// R2.1 extended channels; only exposed when platform module channelsExtended is enabled.
const EXTENDED_CHANNELS = ['mini_program', 'popup', 'family']

interface Props {
  section?: 'overview' | 'maisons' | 'capabilities'
  embedded?: boolean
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
  if (item?.type === 'CSV' && typeof value === 'string') {
    return value.split(',').map((part) => part.trim()).filter(Boolean).join(', ')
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

const controlSelectClass = 'min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30'

export default function WorkspacePage({ section = 'overview', embedded = false }: Props) {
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
  const [capRetry, setCapRetry] = useState(0)
  const capSeq = useRef(0)
  const configSeq = useRef(0)

  const workspace = state.currentWorkspace
  const workspaceId = state.workspaceId
  const isGroup = workspace?.type === 'group'
  const generation = state.generation

  const { data: moduleAvailability } = useModuleAvailability()
  const channelsExtended = moduleAvailability?.channelsExtended === true
  const channels = useMemo(
    () => (channelsExtended ? [...CHANNELS, ...EXTENDED_CHANNELS] : CHANNELS),
    [channelsExtended],
  )

  // If the gate closes while an extended channel is selected, fall back to the base default.
  useEffect(() => {
    if (!channels.includes(channel)) setChannel('web')
  }, [channels, channel])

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

  useEffect(() => {
    const hash = window.location.hash
    if (hash !== '#capabilities' && hash !== '#workspace') return
    const targetId = hash === '#workspace' ? 'workspace' : 'capabilities'
    const timer = window.setTimeout(() => {
      document.getElementById(targetId)?.scrollIntoView({ block: 'start' })
    }, 50)
    return () => window.clearTimeout(timer)
  }, [workspaceId, section])

  const scopeLabel = (scope: string) => {
    const key = `workspace.scope_${scope}`
    const translated = t(key)
    return translated === key ? scope : translated
  }

  if (state.loadingWorkspace && !workspace) {
    return (
      <div className="space-y-4" aria-busy="true">
        <div className="h-8 w-56 animate-pulse rounded bg-surface-subtle" />
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
          {[0, 1, 2].map((i) => <div key={i} className="h-28 animate-pulse rounded-md bg-surface-subtle" />)}
        </div>
      </div>
    )
  }

  if (state.workspaceError && !workspace) {
    return (
      <div className="rounded-md border border-surface-border bg-surface-card p-4">
        <EmptyState variant="error" description={state.workspaceError} onRetry={() => void reloadWorkspace()} />
      </div>
    )
  }

  if (state.workspaces.length === 0) {
    return (
      <div className="rounded-md border border-surface-border bg-surface-card p-4">
        <EmptyState variant="empty" title={t('workspace.noWorkspaces')} description={t('workspace.noWorkspacesHint', { defaultValue: 'Your account has no authorized workspaces. Contact an administrator.' })} />
      </div>
    )
  }

  if (!workspace) return <PageState state="loading" />

  const title = section === 'capabilities'
    ? t('menu.platformCapabilities')
    : section === 'maisons' ? t('menu.maisons') : t('menu.channelsBoutiques')

  const showCurrentWorkspace = section === 'overview' && !embedded
  const showSwitchableWorkspaces = section === 'maisons'
  const showCapabilities = section !== 'maisons' && (!isGroup || section === 'capabilities')
  const showBrands = section === 'overview' && !isGroup && brands.length > 0
  const showConfig = section === 'overview' && !isGroup
  const embeddedSectionClass = embedded
    ? 'rounded-none border-0 border-b border-surface-border bg-transparent last:border-b-0'
    : undefined

  return (
    <div className={embedded ? '' : 'space-y-8'}>
      {!embedded && (
        <PageHeader
          eyebrow={section === 'overview' ? t('workspace.title') : undefined}
          title={title}
        />
      )}

      {isGroup && section === 'overview' && (
        <div className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-[13px] text-status-info">
          {t('workspace.groupScopeNotice', { defaultValue: 'Group workspace only displays technical governance and workspace boundaries. Commercial channels, capabilities and pricing belong to each Maison.' })}
        </div>
      )}

      {showCurrentWorkspace && (
        <section aria-labelledby="current-workspace-heading">
          <div className="mb-3 flex items-center justify-between gap-2">
            <h2 id="current-workspace-heading" className="flex items-center gap-2 text-[16px] font-semibold leading-snug text-surface-ink">
              <span className="h-4 w-0.5 shrink-0 rounded-full bg-gold-500" aria-hidden="true" />
              <span>{t('workspace.currentWorkspace')}</span>
            </h2>
          </div>
          <article aria-current="true" className="rounded-md border border-gold-600 bg-gold-50/50 p-5">
            <div className="flex items-start gap-3">
              <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-subtle text-gold-700">
                {isGroup
                  ? <Building2 className="h-4 w-4" aria-hidden="true" />
                  : <Store className="h-4 w-4" aria-hidden="true" />}
              </div>
              <div className="min-w-0 flex-1">
                <div className="flex flex-wrap items-center gap-2">
                  <h3 className="break-words text-[15px] font-semibold text-surface-ink">{workspace.name}</h3>
                  <Tag tone="gold">
                    {isGroup
                      ? t('workspace.typeGroup', { defaultValue: 'Group workspace' })
                      : t('workspace.typeMaison', { defaultValue: 'Maison workspace' })}
                  </Tag>
                </div>
                {workspace.description && (
                  <p className="mt-2 text-xs leading-relaxed text-surface-secondary">
                    {workspaceDescription(workspace, t)}
                  </p>
                )}
                {!isGroup && brands.length > 0 && (
                  <div className="mt-3 text-xs text-surface-muted">{brands.length} {t('workspace.brand')}</div>
                )}
              </div>
            </div>
            <p className="mt-3 border-t border-surface-border/60 pt-3 text-xs text-surface-muted">
              {t('workspace.switchViaSwitcherHint')}
            </p>
          </article>
        </section>
      )}

      {showSwitchableWorkspaces && (
        <section>
          <div className="mb-3 flex items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 text-[16px] font-semibold leading-snug text-surface-ink">
              <span className="h-4 w-0.5 shrink-0 rounded-full bg-gold-500" aria-hidden="true" />
              <span>{t('workspace.switchableSpaces')}</span>
            </h2>
          </div>
          {displayWorkspaces.length === 0 ? (
            <div className="rounded-md border border-surface-border bg-surface-card p-4">
              <EmptyState variant="empty" compact description={t('workspace.noWorkspaces')} />
            </div>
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

      {embedded && !isGroup && (
        <div className="grid grid-cols-1 divide-y divide-surface-border border-b border-surface-border bg-surface-subtle/30 sm:grid-cols-3 sm:divide-x sm:divide-y-0">
          <div className="px-5 py-3.5 sm:px-6">
            <div className="text-xs font-medium uppercase tracking-[0.08em] text-surface-muted">{t('workspace.brand')}</div>
            <div className="mt-1 text-[18px] font-semibold tabular-nums text-surface-ink">{brands.length}</div>
          </div>
          <div className="px-5 py-3.5 sm:px-6">
            <div className="text-xs font-medium uppercase tracking-[0.08em] text-surface-muted">{t('workspace.capability')}</div>
            <div className="mt-1 text-[18px] font-semibold tabular-nums text-surface-ink">{capLoading ? '—' : visibleCapabilities.length}</div>
          </div>
          <div className="px-5 py-3.5 sm:px-6">
            <div className="text-xs font-medium uppercase tracking-[0.08em] text-surface-muted">{t('workspace.effectiveConfig')}</div>
            <div className="mt-1 text-[18px] font-semibold tabular-nums text-surface-ink">{configLoading ? '—' : visibleConfigItems.length}</div>
          </div>
        </div>
      )}

      {showCapabilities && (
        <SectionPanel
          id="capabilities"
          className={embeddedSectionClass}
          title={section === 'capabilities' ? t('menu.platformCapabilities') : t('workspace.capabilitiesTitle')}
          description={(
            <>
              {isGroup
                ? t('workspace.groupCapabilityHint', { defaultValue: 'Group only reviews platform/technical capabilities; commercial capabilities are managed per Maison.' })
                : t('workspace.capabilityHint')}
              {!isGroup && selectedBrandId ? ` · ${selectedBrandId}` : ''}
            </>
          )}
          actions={!isGroup && brands.length > 0 ? (
            <div className="flex items-center gap-2 text-xs">
              <label htmlFor="brand-filter" className="text-surface-muted">{t('workspace.brand')}</label>
              <NativeSelect
                id="brand-filter"
                value={selectedBrandId || ''}
                onChange={(e) => setSelectedBrandId(e.target.value || null)}
                className={controlSelectClass}
              >
                <option value="">{t('common.all')}</option>
                {brands.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
              </NativeSelect>
            </div>
          ) : undefined}
        >
          {capLoading && (
            <div role="status" className="px-5 py-4 text-xs text-surface-muted">{t('common.loading')}</div>
          )}
          {capError && (
            <div role="alert" className="flex items-center gap-2 px-5 py-4 text-xs text-status-error">
              {capError}
              <button type="button" className="underline" onClick={() => setCapRetry((prev) => prev + 1)}>{t('common.retry')}</button>
            </div>
          )}
          {!capLoading && !capError && (
            visibleCapabilities.length === 0 ? (
              <div className="p-4">
                <EmptyState variant="empty" compact description={isGroup ? t('workspace.noTechnicalCapabilities', { defaultValue: 'No technical capabilities are exposed in the Group workspace.' }) : undefined} />
              </div>
            ) : (
              <CapabilityMatrix rows={visibleCapabilities as any} channels={channels} />
            )
          )}
        </SectionPanel>
      )}

      {showBrands && (
        <SectionPanel
          className={embeddedSectionClass}
          title={t('workspace.brandAuthTitle')}
          description={t('workspace.brandAuthHint')}
        >
          <BrandList brands={brands as any} onSelectBrand={(id) => setSelectedBrandId(id)} />
        </SectionPanel>
      )}

      {showConfig && (
        <SectionPanel
          className={embeddedSectionClass}
          title={t('workspace.effectiveConfig')}
          description={t('workspace.configHint')}
          actions={(
            <div className="flex items-center gap-2 text-xs">
              <label htmlFor="config-channel" className="text-surface-muted">{t('workspace.channel')}</label>
              <NativeSelect
                id="config-channel"
                value={channel}
                onChange={(e) => setChannel(e.target.value)}
                className={controlSelectClass}
              >
                {channels.map((ch) => <option key={ch} value={ch}>{t(`policy.channels.${ch}`)}</option>)}
              </NativeSelect>
            </div>
          )}
        >
          {configLoading && (
            <div role="status" className="space-y-2 p-5" aria-busy="true">
              <div className="h-10 animate-pulse rounded bg-surface-subtle" />
              <div className="h-10 animate-pulse rounded bg-surface-subtle" />
              <div className="h-10 animate-pulse rounded bg-surface-subtle" />
            </div>
          )}
          {configError && !configLoading && (
            <div role="alert" className="flex flex-wrap items-center justify-between gap-2 px-5 py-4 text-sm text-status-error">
              <span>{configError}</span>
              <Button type="button" size="sm" variant="secondary" onClick={() => void loadConfig()}>{t('common.retry')}</Button>
            </div>
          )}
          {!configLoading && !configError && visibleConfigItems.length === 0 && (
            <div className="flex items-center gap-2 px-5 py-6 text-xs text-surface-muted">
              <Info className="h-4 w-4" aria-hidden="true" /> {t('common.noData')}
            </div>
          )}
          {!configLoading && !configError && visibleConfigItems.length > 0 && (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[720px] text-left text-sm">
                <caption className="sr-only">{t('workspace.effectiveConfig')}</caption>
                <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
                  <tr>
                    <th scope="col" className="w-10 border-b border-surface-border px-3 py-3 text-left font-semibold">
                      <span className="sr-only">{t('common.details', { defaultValue: 'Details' })}</span>
                    </th>
                    <th scope="col" className="border-b border-surface-border px-4 py-3 text-left font-semibold">{t('workspace.configKey')}</th>
                    <th scope="col" className="border-b border-surface-border px-4 py-3 text-left font-semibold">{t('workspace.configValue')}</th>
                    <th scope="col" className="border-b border-surface-border px-4 py-3 text-left font-semibold">{t('workspace.configScope')}</th>
                    <th scope="col" className="border-b border-surface-border px-5 py-3 text-left font-semibold">{t('workspace.configStatus')}</th>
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
        </SectionPanel>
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
  const descriptionKey = `workspace.configDescriptions.${String(item.key || '').replace(/\./g, '_')}`
  const localizedDescription = t(descriptionKey, { defaultValue: '' })
  const rawDescription = item.description ? String(item.description) : ''
  const lockState = item.locked || isExternal
    ? (isExternal ? t('workspace.externalReadOnly', { defaultValue: 'Read-only' }) : (item.lockedBy || t('overview.locked')))
    : '—'

  return (
    <>
      <tr className="border-b border-surface-border/60 align-middle transition-colors last:border-b-0 hover:bg-surface-subtle/40">
        <td className="px-3 py-3 align-middle">
          <button
            type="button"
            onClick={onToggle}
            aria-expanded={expanded}
            aria-controls={detailsId}
            aria-label={`${t('common.details', { defaultValue: 'Details' })} ${item.key}`}
            title={t('common.details', { defaultValue: 'Details' })}
            className="inline-flex h-8 w-8 items-center justify-center rounded-md text-surface-muted transition-colors hover:bg-surface-subtle hover:text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
          >
            {expanded ? <ChevronDown className="h-4 w-4" aria-hidden="true" /> : <ChevronRight className="h-4 w-4" aria-hidden="true" />}
          </button>
        </td>
        <td className="px-4 py-3">
          <div className="break-all font-mono text-[13px] font-medium text-surface-ink">{item.key}</div>
          {(localizedDescription || rawDescription) && (
            <div className="mt-0.5 max-w-[480px] truncate text-xs text-surface-muted">
              {localizedDescription || rawDescription}
            </div>
          )}
        </td>
        <td className="px-4 py-3">
          <span className="break-all font-mono text-xs text-surface-ink">{formatConfigValue(item)}</span>
        </td>
        <td className="px-4 py-3">
          <div className="flex flex-wrap items-center gap-1.5">
            <Tag>{isExternal ? t('workspace.configExternal') : scopeLabel(item.scope)}</Tag>
            {item.hardConstraint && <Tag tone="gold">{t('workspace.hardConstraint', { defaultValue: 'Hard constraint' })}</Tag>}
          </div>
        </td>
        <td className="px-5 py-3">
          <StatusInline
            tone={tone}
            label={t(`workspace.configStatuses.${status}`, { defaultValue: status })}
          />
        </td>
      </tr>
      {expanded && (
        <tr id={detailsId} className="border-b border-surface-border/60 bg-surface-subtle/40 last:border-b-0">
          <td colSpan={5} className="px-5 py-4">
            <dl className="grid grid-cols-1 gap-x-8 gap-y-3 text-xs sm:grid-cols-2 lg:grid-cols-3">
              {(localizedDescription || rawDescription) && (
                <div className="min-w-0 sm:col-span-2 lg:col-span-3">
                  <dt className="text-surface-muted">{t('common.description')}</dt>
                  <dd className="mt-0.5 break-words leading-relaxed text-surface-secondary">{localizedDescription || rawDescription}</dd>
                </div>
              )}
              <div className="min-w-0">
                <dt className="text-surface-muted">{t('workspace.configValue')}</dt>
                <dd className="mt-0.5 break-all font-mono text-surface-secondary">{formatConfigValue(item)}</dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">{t('workspace.definitionOwner', { defaultValue: 'Definition owner' })}</dt>
                <dd className="mt-0.5 break-words text-surface-secondary">{resolvedSource || '—'}</dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">{t('workspace.configLocked')}</dt>
                <dd className="mt-0.5 break-words text-surface-secondary">{lockState}</dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">{t('workspace.configVersion')}</dt>
                <dd className="mt-0.5 font-mono text-surface-secondary">{item.version !== null && item.version !== undefined ? `v${item.version}` : '—'}</dd>
              </div>
              {item.type && (
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('workspace.configType', { defaultValue: 'Value type' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-secondary">{item.type}</dd>
                </div>
              )}
              {item.hardConstraint && (
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('workspace.hardConstraint', { defaultValue: 'Hard constraint' })}</dt>
                  <dd className="mt-0.5 text-surface-secondary">{t('common.yes', { defaultValue: 'Yes' })}</dd>
                </div>
              )}
              {item.allowedValues && (
                <div className="min-w-0 sm:col-span-2 lg:col-span-3">
                  <dt className="text-surface-muted">{t('workspace.allowedValues', { defaultValue: 'Allowed values' })}</dt>
                  <dd className="mt-0.5 break-words font-mono text-surface-secondary">
                    {Array.isArray(item.allowedValues) ? item.allowedValues.join(', ') : String(item.allowedValues)}
                  </dd>
                </div>
              )}
              {(item.min != null || item.max != null) && (
                <div className="min-w-0">
                  <dt className="text-surface-muted">{t('workspace.allowedRange', { defaultValue: 'Range' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-secondary">{item.min ?? '—'} ~ {item.max ?? '—'}</dd>
                </div>
              )}
              {resolution && (
                <div className="min-w-0 sm:col-span-2">
                  <dt className="text-surface-muted">{t('workspace.resolutionChain', { defaultValue: 'Resolution' })}</dt>
                  <dd className="mt-0.5 break-words text-surface-secondary">{String(resolution)}</dd>
                </div>
              )}
              <div className="flex items-start gap-1.5 text-surface-muted sm:col-span-2 lg:col-span-3">
                <ExternalLink className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                <span className="leading-relaxed">{t('workspace.resolvedValueHint', { defaultValue: 'Effective value is resolved from the scope chain; external master data is always read-only.' })}</span>
              </div>
            </dl>
          </td>
        </tr>
      )}
    </>
  )
}
