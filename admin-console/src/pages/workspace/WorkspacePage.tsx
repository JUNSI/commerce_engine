import { useCallback, useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { RefreshCw, Lock, Unlock, Info } from 'lucide-react'
import WorkspaceOverview from '@/components/business/workspace/WorkspaceOverview'
import BrandList from '@/components/business/workspace/BrandList'
import CapabilityMatrix from '@/components/business/capability/CapabilityMatrix'
import EmptyState from '@/components/EmptyState'
import { useConsole } from '@/contexts/ConsoleContext'
import { configApi, isStaleError, workspaceApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'

const CHANNELS = ['web', 'crc', 'retail']

interface Props {
  section?: 'overview' | 'maisons' | 'capabilities'
}

export default function WorkspacePage({ section = 'overview' }: Props) {
  const { t } = useTranslation()
  const { state, setWorkspace, reloadWorkspace, refreshWorkspaces } = useConsole()
  const [selectedBrandId, setSelectedBrandId] = useState<string | null>(null)
  const [capabilities, setCapabilities] = useState(state.capabilities)
  const [capError, setCapError] = useState<string | null>(null)
  const [capLoading, setCapLoading] = useState(false)
  const [channel, setChannel] = useState('web')
  const [configItems, setConfigItems] = useState<any[]>([])
  const [configLoading, setConfigLoading] = useState(false)
  const [configError, setConfigError] = useState<string | null>(null)

  const workspace = state.currentWorkspace
  const workspaceId = state.workspaceId

  useEffect(() => {
    setCapabilities(state.capabilities)
  }, [state.capabilities])

  useEffect(() => {
    setSelectedBrandId(null)
    setCapError(null)
  }, [workspaceId])

  useEffect(() => {
    let active = true
    if (!workspaceId) return
    if (!selectedBrandId) {
      setCapabilities(state.capabilities)
      return
    }
    setCapLoading(true)
    setCapError(null)
    workspaceApi.capabilities(workspaceId, selectedBrandId)
      .then((rows) => {
        if (active) setCapabilities(rows as any)
      })
      .catch((err) => {
        if (active && !isStaleError(err)) {
          setCapError(apiErrorMessage(err, t, 'workspace.capabilityLoadFailed'))
        }
      })
      .finally(() => {
        if (active) setCapLoading(false)
      })
    return () => { active = false }
  }, [workspaceId, selectedBrandId, state.capabilities, t])

  const loadConfig = useCallback(async () => {
    if (!workspace) return
    setConfigLoading(true)
    setConfigError(null)
    try {
      const items = await configApi.detailed({
        tenantId: workspace.tenantId,
        maisonId: workspace.maisonId || workspace.tenantId,
        channelType: channel,
      })
      setConfigItems(items || [])
    } catch (err: any) {
      if (!isStaleError(err)) {
        setConfigError(apiErrorMessage(err, t, 'workspace.configLoadFailed'))
      }
    } finally {
      setConfigLoading(false)
    }
  }, [workspace, channel, t])

  useEffect(() => {
    void loadConfig()
  }, [loadConfig, state.generation])

  const handleReload = async () => {
    await refreshWorkspaces(workspaceId || undefined)
    await reloadWorkspace()
  }

  const scopeLabel = (scope: string) => {
    const key = `workspace.scope_${scope}`
    const translated = t(key)
    return translated === key ? scope : translated
  }

  if (state.loadingWorkspace && !workspace) {
    return (
      <div className="space-y-4" aria-busy="true">
        <div className="h-7 w-56 bg-slate-200 dark:bg-slate-800 rounded animate-pulse" />
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
          {[0, 1, 2].map((i) => <div key={i} className="h-28 bg-slate-200 dark:bg-slate-800 rounded-xl animate-pulse" />)}
        </div>
        <p className="text-sm text-surface-muted">{t('common.loading')}</p>
      </div>
    )
  }

  if (state.workspaceError) {
    return (
      <div className="space-y-4">
        <div role="alert" className="rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-status-error flex items-center justify-between gap-3">
          <span>{state.workspaceError}</span>
          <button
            onClick={() => void handleReload()}
            className="inline-flex items-center gap-2 px-3 py-1.5 rounded-lg bg-primary-600 text-white text-xs shrink-0"
          >
            <RefreshCw className="w-3.5 h-3.5" /> {t('common.retry')}
          </button>
        </div>
      </div>
    )
  }

  if (state.workspaces.length === 0) {
    return <EmptyState variant="empty" title={t('workspace.noWorkspaces')} />
  }

  const brands = state.brands || []
  const isGroup = workspace?.type === 'group'
  const title = section === 'capabilities'
    ? t('menu.platformCapabilities')
    : section === 'maisons' ? t('menu.maisons') : t('workspace.title')

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-surface-ink dark:text-slate-100">{title}</h1>
          <p className="text-sm text-surface-muted mt-1">
            {workspace
              ? `${workspace.name} — ${workspace.brands?.length || 0} ${t('workspace.brand')}`
              : t('workspace.selectWorkspace')}
          </p>
        </div>
        <button
          onClick={() => void handleReload()}
          disabled={state.loadingWorkspace}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-surface-border bg-white dark:bg-slate-900 text-xs font-medium text-surface-ink dark:text-slate-200 hover:bg-surface-page disabled:opacity-50"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${state.loadingWorkspace ? 'animate-spin' : ''}`} />
          {t('common.refresh')}
        </button>
      </div>

      {section !== 'capabilities' && (
        <section>
          <h2 className="text-sm font-medium text-surface-muted mb-3">
            {t('workspace.availableSpaces')}
          </h2>
          <WorkspaceOverview
            workspaces={state.workspaces as any}
            onSelectWorkspace={(id) => void setWorkspace(id)}
          />
        </section>
      )}

      {section !== 'maisons' && workspace && (
        <section id="capabilities">
          <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
            <div>
              <h2 className="text-sm font-medium text-surface-ink dark:text-slate-200">
                {t('workspace.capability')}
              </h2>
              <p className="text-xs text-surface-muted mt-0.5">
                {t('workspace.capabilityHint')} · {selectedBrandId || workspace.name}
              </p>
            </div>
            {brands.length > 0 && (
              <div className="flex items-center gap-2 text-xs">
                <label htmlFor="brand-filter" className="text-surface-muted">{t('workspace.brand')}</label>
                <select
                  id="brand-filter"
                  value={selectedBrandId || ''}
                  onChange={(e) => setSelectedBrandId(e.target.value || null)}
                  className="rounded-lg border border-surface-border bg-white dark:bg-slate-900 px-2 py-1.5 text-xs text-surface-ink dark:text-slate-200"
                >
                  <option value="">{t('common.all')}</option>
                  {brands.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
                </select>
              </div>
            )}
          </div>
          {capLoading && <p className="text-xs text-surface-muted mb-2">{t('common.loading')}</p>}
          {capError && <div role="alert" className="text-xs text-status-error mb-2">{capError}</div>}
          <CapabilityMatrix rows={capabilities as any} channels={CHANNELS} />
        </section>
      )}

      {section !== 'capabilities' && workspace && brands.length > 0 && (
        <section>
          <h2 className="text-sm font-medium text-surface-ink dark:text-slate-200 mb-3">
            {t('workspace.brand')} ({brands.length})
          </h2>
          <BrandList brands={brands} onSelectBrand={(id) => setSelectedBrandId(id)} />
        </section>
      )}

      {section !== 'maisons' && workspace && (
        <section>
          <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
            <div>
              <h2 className="text-sm font-medium text-surface-ink dark:text-slate-200">{t('workspace.effectiveConfig')}</h2>
              <p className="text-xs text-surface-muted mt-0.5">
                {isGroup ? t('workspace.groupConfigHint') : t('workspace.configHint')}
              </p>
            </div>
            <div className="flex items-center gap-2 text-xs">
              <label htmlFor="config-channel" className="text-surface-muted">{t('workspace.channel')}</label>
              <select
                id="config-channel"
                value={channel}
                onChange={(e) => setChannel(e.target.value)}
                className="rounded-lg border border-surface-border bg-white dark:bg-slate-900 px-2 py-1.5 text-xs text-surface-ink dark:text-slate-200"
              >
                {CHANNELS.map((ch) => <option key={ch} value={ch}>{t(`policy.channels.${ch}`)}</option>)}
              </select>
            </div>
          </div>
          {configLoading && <p className="text-xs text-surface-muted">{t('common.loading')}</p>}
          {configError && <div role="alert" className="text-xs text-status-error">{configError}</div>}
          {!configLoading && !configError && configItems.length === 0 && (
            <div className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 p-4 flex items-center gap-2 text-xs text-surface-muted">
              <Info className="w-4 h-4" /> {t('common.noData')}
            </div>
          )}
          {configItems.length > 0 && (
            <div className="bg-white dark:bg-slate-900 border border-surface-border dark:border-slate-700 rounded-xl overflow-x-auto">
              <table className="w-full text-sm">
                <thead className="bg-surface-page dark:bg-slate-800 border-b border-surface-border dark:border-slate-700">
                  <tr>
                    <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('workspace.configKey')}</th>
                    <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('workspace.configValue')}</th>
                    <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('workspace.configScope')}</th>
                    <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('workspace.configStatus')}</th>
                    <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('workspace.configLocked')}</th>
                    <th className="px-4 py-2.5 text-left font-medium text-surface-muted">{t('workspace.configVersion')}</th>
                  </tr>
                </thead>
                <tbody>
                  {configItems.map((item) => (
                    <tr key={item.key} className="border-b border-surface-border/60 dark:border-slate-800">
                      <td className="px-4 py-2.5 font-mono text-xs text-surface-ink dark:text-slate-200">{item.key}</td>
                      <td className="px-4 py-2.5 text-surface-ink dark:text-slate-200">{item.value ?? t('common.notSet')}</td>
                      <td className="px-4 py-2.5 text-xs text-surface-muted">
                        <span className="px-1.5 py-0.5 rounded bg-surface-page dark:bg-slate-800">{item.scope === 'EXTERNAL' ? t('workspace.configExternal') : scopeLabel(item.scope)}</span>
                        <span className="ml-1.5">{item.source}</span>
                        {item.definitionOwner && <span className="ml-1.5 text-[10px] opacity-70">{item.definitionOwner}</span>}
                      </td>
                      <td className="px-4 py-2.5 text-xs">
                        <span className={`px-1.5 py-0.5 rounded ${item.status === 'LOCKED' ? 'bg-amber-100 text-status-warning' : item.status === 'MISSING' ? 'bg-slate-100 text-surface-muted' : item.status === 'INHERITED' ? 'bg-blue-50 text-status-info' : item.status === 'DISABLED' || item.status === 'EXTERNAL_READONLY' ? 'bg-rose-50 text-status-error' : 'bg-emerald-50 text-status-success'}`}>
                          {t(`workspace.configStatuses.${item.status || 'SET'}`, { defaultValue: item.status || 'SET' })}
                        </span>
                      </td>
                      <td className="px-4 py-2.5 text-xs">
                        {item.locked
                          ? <span className="inline-flex items-center gap-1 text-status-warning"><Lock className="w-3 h-3" />{t('common.yes')}</span>
                          : <span className="inline-flex items-center gap-1 text-surface-muted"><Unlock className="w-3 h-3" />{t('common.no')}</span>}
                      </td>
                      <td className="px-4 py-2.5 text-xs font-mono text-surface-muted">v{item.version}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}
    </div>
  )
}
