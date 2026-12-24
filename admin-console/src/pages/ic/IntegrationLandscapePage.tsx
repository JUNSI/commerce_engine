import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Activity,
  AlertTriangle,
  ArrowRightLeft,
  CheckCircle2,
  Clock,
  FlaskConical,
  Info,
  RefreshCw,
  Settings,
  X,
} from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import HintPopover from '@/components/ui/HintPopover'
import NativeSelect from '@/components/ui/NativeSelect'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import Tag from '@/components/ui/Tag'
import Dialog from '@/components/ui/Dialog'
import StatusBadge from '@/components/ui/StatusBadge'
import Switch from '@/components/ui/Switch'
import TextArea from '@/components/ui/TextArea'
import AdapterDirectoryPanel from '@/components/business/integration/AdapterDirectoryPanel'
import IntegrationDetailDrawer from '@/components/business/integration/IntegrationDetailDrawer'
import AdapterInterfaceInventoryPanel from '@/components/business/integration/AdapterInterfaceInventoryPanel'
import OmsSwitchHistoryPanel, {
  type OmsHistoryFilters,
  type OmsHistoryRow,
} from '@/components/business/integration/OmsSwitchHistoryPanel'
import RuntimePanel from '@/components/business/integration/RuntimePanel'
import ConnectorConfigEditor, { type ConnectorConfigTarget } from '@/components/business/integration/ConnectorConfigEditor'
import ConnectorLifecycleDialog, { type LifecyclePrompt } from '@/components/business/integration/ConnectorLifecycleDialog'
import {
  deriveHealth,
  healthGateLabel,
  isSwitchEligible,
  parseIntegration,
  sourceBadgeTone,
  sourceKind,
  sourceLabel,
  type IntegrationConnector,
} from '@/components/business/integration/integrationUtils'
import { useConsole, type Workspace } from '@/contexts/ConsoleContext'
import { usePermission } from '@/hooks/usePermission'
import { integrationApi, isStaleError, workspaceApi, type ApiWorkspaceScope } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'

type IntegrationTab = 'oms' | 'adapters' | 'runtime'

interface PageWorkspaceScope {
  workspace: Workspace
  token: string
}

const FOLLOW_PLATFORM_WORKSPACE = '__platform__'

const TAB_KEYS: IntegrationTab[] = ['oms', 'adapters', 'runtime']
const ADAPTER_TYPES = ['oms', 'payment', 'channel', 'logistics', 'sap', 'crm'] as const

const TABS: {
  key: IntegrationTab
  labelKey: string
  defaultLabel: string
  icon: React.ElementType
}[] = [
  { key: 'oms', labelKey: 'integration.tabs.oms', defaultLabel: 'OMS Adapters', icon: ArrowRightLeft },
  { key: 'adapters', labelKey: 'integration.tabs.adapters', defaultLabel: 'Adapter Directory', icon: Settings },
  { key: 'runtime', labelKey: 'integration.tabs.runtime', defaultLabel: 'Runtime & Governance', icon: Activity },
]

function resolveTab(value: string | null): IntegrationTab {
  // Legacy ?tab=overview (全景) retired: connector truth lives in directory + runtime.
  if (value === 'overview') return 'runtime'
  return value && (TAB_KEYS as string[]).includes(value) ? (value as IntegrationTab) : 'runtime'
}

export default function IntegrationLandscapePage() {
  const { t } = useTranslation()
  const { state } = useConsole()
  const workspace = state.currentWorkspace
  const workspaceId = state.workspaceId
  const generation = state.generation
  const platformIsGroup = workspace?.type === 'group'
  const queryClient = useQueryClient()
  const canSwitchPermission = usePermission('ic:adapter:switch')
  const canProbePermission = usePermission('ic:adapter:probe')
  const canConfigPermission = usePermission('ic:adapter:config')
  const canLifecyclePermission = usePermission('ic:adapter:lifecycle')

  const [searchParams, setSearchParams] = useSearchParams()
  const rawTab = searchParams.get('tab')
  const activeTab = resolveTab(rawTab)
  // Canonicalise legacy/missing tab so the URL always reflects the rendered view.
  useEffect(() => {
    if (rawTab !== activeTab) {
      const next = new URLSearchParams(searchParams)
      next.set('tab', activeTab)
      setSearchParams(next, { replace: true })
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [rawTab, activeTab])
  const detailId = searchParams.get('detail')
  const rawTypeParam = (searchParams.get('type') || '').toLowerCase()
  const activeType = (ADAPTER_TYPES as readonly string[]).includes(rawTypeParam) ? rawTypeParam : undefined

  const [integrations, setIntegrations] = useState<IntegrationConnector[]>([])
  const [loading, setLoading] = useState(false)
  const [hasLoaded, setHasLoaded] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [lastUpdated, setLastUpdated] = useState<string | null>(null)
  const [autoRefresh, setAutoRefresh] = useState(true)

  const [pendingSwitch, setPendingSwitch] = useState<IntegrationConnector | null>(null)
  const [switchReason, setSwitchReason] = useState('')
  const [switchError, setSwitchError] = useState<string | null>(null)
  const [switchingId, setSwitchingId] = useState<string | null>(null)
  const [acknowledgeUnprobed, setAcknowledgeUnprobed] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const [configTarget, setConfigTarget] = useState<ConnectorConfigTarget | null>(null)
  const [lifecyclePrompt, setLifecyclePrompt] = useState<LifecyclePrompt | null>(null)
  const [lifecycleSubmitting, setLifecycleSubmitting] = useState(false)
  const [actionMessage, setActionMessage] = useState<string | null>(null)
  const [lastSwitchResult, setLastSwitchResult] = useState<any | null>(null)
  const [probingKey, setProbingKey] = useState<string | null>(null)
  const reasonRef = useRef<HTMLTextAreaElement>(null)
  const landscapeSeqRef = useRef(0)

  const [historyPage, setHistoryPage] = useState(0)
  const [historyFilters, setHistoryFilters] = useState<OmsHistoryFilters>({})
  const [exportingHistory, setExportingHistory] = useState(false)
  const historySize = 10

  // Page-local Integration data source. Selecting a Maison here only scopes requests made by
  // this page; it never mutates the platform workspace session or localStorage.
  const [pageScope, setPageScope] = useState<PageWorkspaceScope | null>(null)
  const [scopeLoading, setScopeLoading] = useState(false)
  const [scopeError, setScopeError] = useState<string | null>(null)
  const scopeSeqRef = useRef(0)

  const effectiveWorkspace = pageScope?.workspace ?? workspace
  const effectiveWorkspaceId = effectiveWorkspace?.id || workspaceId
  const isGroup = effectiveWorkspace?.type === 'group'
  const requestScope = useMemo<ApiWorkspaceScope | undefined>(() => (
    pageScope
      ? {
          workspaceId: pageScope.workspace.id,
          tenantId: pageScope.workspace.tenantId,
          maisonId: pageScope.workspace.maisonId,
          token: pageScope.token,
        }
      : undefined
  ), [pageScope])

  const capabilitiesQuery = useQuery({
    queryKey: ['ic-capabilities', effectiveWorkspaceId, generation],
    queryFn: () => integrationApi.capabilities(requestScope),
    enabled: Boolean(effectiveWorkspaceId),
    retry: false,
  })
  const capabilities = capabilitiesQuery.data || null

  const maisonWorkspaces = useMemo(
    () => state.workspaces.filter((item) => item.type === 'maison'),
    [state.workspaces],
  )
  const selectableMaisonWorkspaces = useMemo(
    () => maisonWorkspaces.filter((item) => item.id !== workspaceId),
    [maisonWorkspaces, workspaceId],
  )

  // A global workspace switch (sidebar / workspace page) always resets the page-local scope.
  useEffect(() => {
    scopeSeqRef.current += 1
    setPageScope(null)
    setScopeLoading(false)
    setScopeError(null)
  }, [workspaceId, generation])

  const loadLandscape = useCallback(async () => {
    if (!effectiveWorkspaceId) return
    const seq = ++landscapeSeqRef.current
    setLoading(true)
    setError(null)
    try {
      const rows = await integrationApi.landscape(undefined, requestScope)
      if (seq !== landscapeSeqRef.current) return
      const parsed = Array.isArray(rows) ? rows.map(parseIntegration) : []
      setIntegrations(parsed)
      setLastUpdated(new Date().toISOString())
    } catch (err: any) {
      if (seq !== landscapeSeqRef.current) return
      if (!isStaleError(err)) {
        setError(apiErrorMessage(err, t, 'integration.loadFailed'))
      }
    } finally {
      if (seq === landscapeSeqRef.current) {
        setLoading(false)
        setHasLoaded(true)
      }
    }
  }, [effectiveWorkspaceId, generation, requestScope, t])

  useEffect(() => {
    landscapeSeqRef.current += 1
    setIntegrations([])
    setError(null)
    setLastUpdated(null)
    setHasLoaded(false)
    setActionError(null)
    setActionMessage(null)
    setLastSwitchResult(null)
    setPendingSwitch(null)
    setSwitchReason('')
    setSwitchError(null)
    setSwitchingId(null)
    setAcknowledgeUnprobed(false)
    setProbingKey(null)
    setHistoryPage(0)
    setHistoryFilters({})
  }, [effectiveWorkspaceId, generation])

  useEffect(() => {
    if (!effectiveWorkspaceId) return
    void loadLandscape()
  }, [loadLandscape, effectiveWorkspaceId])

  useEffect(() => {
    if (!autoRefresh || !effectiveWorkspaceId) return
    const timer = window.setInterval(() => {
      if (document.visibilityState === 'visible') {
        void loadLandscape()
      }
    }, 30000)
    return () => window.clearInterval(timer)
  }, [autoRefresh, effectiveWorkspaceId, loadLandscape])

  useEffect(() => {
    if (!effectiveWorkspaceId) return
    const onFocus = () => {
      if (document.visibilityState === 'visible') {
        void loadLandscape()
      }
    }
    window.addEventListener('focus', onFocus)
    document.addEventListener('visibilitychange', onFocus)
    return () => {
      window.removeEventListener('focus', onFocus)
      document.removeEventListener('visibilitychange', onFocus)
    }
  }, [effectiveWorkspaceId, loadLandscape])

  const boundOms = useMemo(
    () => (isGroup ? null : integrations.find((item) => item.type === 'oms' && item.bound === true) || null),
    [integrations, isGroup],
  )

  const scopeId = effectiveWorkspace?.maisonId || effectiveWorkspace?.tenantId || ''
  const scopeLabel = effectiveWorkspace
    ? `${effectiveWorkspace.name}${scopeId ? ` · ${scopeId}` : ''}`
    : '-'

  const selectedConnector = detailId ? integrations.find((item) => item.id === detailId) || null : null
  const detailNotFound = Boolean(detailId && hasLoaded && !error && !selectedConnector)

  const effectiveAdapterType = activeTab === 'oms'
    ? 'oms'
    : (activeTab === 'adapters' && activeType ? activeType : null)
  const effectiveEnabled = Boolean(effectiveAdapterType) && !isGroup && Boolean(effectiveWorkspaceId)
  const effectiveQuery = useQuery({
    queryKey: ['ic-adapter-effective', effectiveAdapterType, effectiveWorkspaceId, generation],
    queryFn: () => integrationApi.adapterEffective(effectiveAdapterType as string, requestScope),
    enabled: effectiveEnabled,
    retry: false,
  })

  const highlightedConnectorIds = useMemo(() => {
    if (!effectiveAdapterType) return []
    const fromApi = Array.isArray(effectiveQuery.data?.highlightedConnectorIds)
      ? effectiveQuery.data.highlightedConnectorIds
      : null
    if (fromApi && fromApi.length > 0) return fromApi as string[]
    if (activeTab === 'oms') {
      return integrations
        .filter((item) => item.type === 'oms' && item.bound === true)
        .map((item) => item.id)
    }
    return integrations
      .filter((item) => item.type === effectiveAdapterType
        && item.enabled !== false
        && item.retired !== true
        && String(item.status || '').toLowerCase() !== 'disabled')
      .map((item) => item.id)
  }, [activeTab, effectiveAdapterType, effectiveQuery.data, integrations])

  const historyEnabled = activeTab === 'oms' && !isGroup && Boolean(effectiveWorkspaceId)
  const historyQuery = useQuery({
    queryKey: ['ic-oms-history-page', effectiveWorkspaceId, generation, historyPage, historyFilters],
    queryFn: () =>
      integrationApi.omsHistoryPage({
        ...historyFilters,
        page: historyPage,
        size: historySize,
      }, requestScope),
    enabled: historyEnabled,
    retry: false,
  })
  const historyRows: OmsHistoryRow[] = Array.isArray(historyQuery.data?.items)
    ? historyQuery.data.items
    : []

  const historyError = historyQuery.isError
    ? (() => {
        const mapped = apiErrorMessage(historyQuery.error, t, 'integration.historyLoadFailed')
        return mapped === 'integration.historyLoadFailed'
          ? t('integration.historyLoadFailed', { defaultValue: 'Failed to load OMS switch history' })
          : mapped
      })()
    : null

  const runtimeEnabled = activeTab === 'runtime' && Boolean(effectiveWorkspaceId)
  const operationsQuery = useQuery({
    queryKey: ['ic-operations', effectiveWorkspaceId, generation],
    queryFn: () => integrationApi.operations({ limit: 30 }, requestScope),
    enabled: runtimeEnabled && !isGroup,
    retry: false,
  })
  const healthChecksQuery = useQuery({
    queryKey: ['ic-health-checks', effectiveWorkspaceId, generation],
    queryFn: () => integrationApi.healthChecks({ limit: 20 }, requestScope),
    enabled: runtimeEnabled && !isGroup,
    retry: false,
  })
  const masterDataQuery = useQuery({
    queryKey: ['ic-master-data-status', effectiveWorkspaceId, generation],
    queryFn: () => integrationApi.masterDataStatus(requestScope),
    enabled: runtimeEnabled && !isGroup,
    retry: false,
  })

  const selectPageScope = async (nextValue: string) => {
    const seq = ++scopeSeqRef.current
    setScopeError(null)
    if (!nextValue || nextValue === FOLLOW_PLATFORM_WORKSPACE || nextValue === workspaceId) {
      setScopeLoading(false)
      setPageScope(null)
      return
    }
    const target = state.workspaces.find((item) => item.id === nextValue && item.type === 'maison')
    if (!target) {
      setScopeLoading(false)
      setScopeError(t('integration.noMaisonWorkspace', { defaultValue: 'No Maison workspace is authorized for this user.' }))
      return
    }
    setScopeLoading(true)
    try {
      const session = await workspaceApi.session(nextValue)
      if (seq !== scopeSeqRef.current) return
      if (!session?.workspace || !session?.token) {
        throw new Error('Workspace session response is incomplete')
      }
      setPageScope({ workspace: session.workspace as Workspace, token: String(session.token) })
    } catch (err: any) {
      if (seq !== scopeSeqRef.current || isStaleError(err)) return
      setScopeError(apiErrorMessage(err, t, 'errors.workspaceFailed'))
    } finally {
      if (seq === scopeSeqRef.current) setScopeLoading(false)
    }
  }

  const setTab = (nextTab: IntegrationTab) => {
    const next = new URLSearchParams(searchParams)
    next.set('tab', nextTab)
    next.delete('detail')
    next.delete('type')
    setSearchParams(next)
    setActionError(null)
    setActionMessage(null)
    setLastSwitchResult(null)
  }

  const openDetail = (connectorId: string) => {
    const next = new URLSearchParams(searchParams)
    next.set('detail', connectorId)
    setSearchParams(next, { replace: true })
  }

  const closeDetail = () => {
    const next = new URLSearchParams(searchParams)
    next.delete('detail')
    setSearchParams(next, { replace: true })
  }

  const submitLifecycle = async (reason: string, acknowledgeUnhealthy: boolean) => {
    if (!lifecyclePrompt) return
    setLifecycleSubmitting(true)
    setActionError(null)
    try {
      if (lifecyclePrompt.connectorIds && lifecyclePrompt.connectorIds.length > 0) {
        const result = await integrationApi.bulkConnectorLifecycle({
          connectorIds: lifecyclePrompt.connectorIds,
          action: lifecyclePrompt.action as 'enable' | 'disable',
          reason,
          acknowledgeUnhealthy,
        }, requestScope)
        setActionMessage(t('integration.lifecycleBulkResult', {
          succeeded: result?.succeeded ?? 0,
          failed: result?.failed ?? 0,
          defaultValue: 'Bulk lifecycle: {{succeeded}} succeeded, {{failed}} failed',
        }))
      } else if (lifecyclePrompt.connector) {
        const id = lifecyclePrompt.connector.id
        if (lifecyclePrompt.action === 'retire') {
          await integrationApi.retireConnector(id, reason, requestScope)
        } else if (lifecyclePrompt.action === 'restore') {
          await integrationApi.restoreConnector(id, reason, requestScope)
        } else {
          await integrationApi.setConnectorLifecycle(id, {
            action: lifecyclePrompt.action,
            reason,
            acknowledgeUnhealthy,
          }, requestScope)
        }
        setActionMessage(t('integration.lifecycleApplied', { defaultValue: 'Connector lifecycle updated and audited' }))
      }
      setLifecyclePrompt(null)
      void loadLandscape()
      void queryClient.invalidateQueries({ queryKey: ['ic-adapter-effective'] })
      void queryClient.invalidateQueries({ queryKey: ['ic-operations'] })
    } catch (error) {
      setActionError(apiErrorMessage(error, t, 'integration.lifecycleFailed'))
    } finally {
      setLifecycleSubmitting(false)
    }
  }

  const openSwitch = (connector: IntegrationConnector) => {
    if (!isSwitchEligible(connector, { isGroup, canSwitchPermission })) return
    setPendingSwitch(connector)
    setSwitchReason('')
    setSwitchError(null)
    setAcknowledgeUnprobed(false)
    setActionError(null)
    setActionMessage(null)
    setLastSwitchResult(null)
  }

  const closeSwitchDialog = () => {
    if (switchingId) return
    setPendingSwitch(null)
    setSwitchReason('')
    setSwitchError(null)
    setAcknowledgeUnprobed(false)
  }

  const needsHealthAck = Boolean(
    pendingSwitch &&
      (pendingSwitch.requiresHealthAck === true ||
        (pendingSwitch.probed !== true && String(pendingSwitch.status || '').toLowerCase() !== 'disabled')),
  )

  const executeSwitch = async () => {
    const target = pendingSwitch
    if (!target || switchingId) return
    const trimmedReason = switchReason.trim()
    if (!trimmedReason) {
      setSwitchError(t('integration.reasonRequired', { defaultValue: 'Switch reason is required.' }))
      return
    }
    if (trimmedReason.length > 512) {
      setSwitchError(
        t('integration.reasonTooLong', {
          defaultValue: 'Switch reason must be 512 characters or fewer.',
        }),
      )
      return
    }
    if (needsHealthAck && !acknowledgeUnprobed) {
      setSwitchError(
        t('integration.switchAckRequired', {
          defaultValue: 'You must acknowledge that the target OMS health has not been verified by a live probe.',
        }),
      )
      return
    }
    setSwitchingId(target.id)
    setSwitchError(null)
    setActionError(null)
    setActionMessage(null)
    setLastSwitchResult(null)
    try {
      const result: any = await integrationApi.switchOms({
        connectorId: target.id,
        reason: trimmedReason,
        acknowledgeUnprobed: needsHealthAck ? acknowledgeUnprobed : false,
        instanceId: target.instanceId || undefined,
        environment: target.environment || undefined,
      }, requestScope)
      setPendingSwitch(null)
      setSwitchReason('')
      setAcknowledgeUnprobed(false)
      setActionMessage(t('integration.switchSuccess', { name: target.name }))
      setLastSwitchResult(result && typeof result === 'object' ? result : null)
      await loadLandscape()
      await queryClient.invalidateQueries({ queryKey: ['ic-adapter-effective'] })
      await queryClient.invalidateQueries({ queryKey: ['ic-oms-history-page'] })
      await queryClient.invalidateQueries({ queryKey: ['ic-operations'] })
      await queryClient.invalidateQueries({ queryKey: ['ic-health-checks'] })
    } catch (err: any) {
      if (!isStaleError(err)) {
        setSwitchError(apiErrorMessage(err, t, 'integration.switchFailed'))
      }
    } finally {
      setSwitchingId(null)
    }
  }

  const exportHistory = async () => {
    if (exportingHistory) return
    setExportingHistory(true)
    try {
      const blob = await integrationApi.omsHistoryExport(historyFilters, requestScope)
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = 'oms-switch-history.csv'
      document.body.appendChild(link)
      link.click()
      document.body.removeChild(link)
      URL.revokeObjectURL(url)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setActionError(apiErrorMessage(err, t, 'integration.historyExportFailed'))
      }
    } finally {
      setExportingHistory(false)
    }
  }

  const probeSummary = (result: any, name: string) => {
    if (result?.skipped || result?.probed === false) {
      return t('integration.probeSkipped', {
        name,
        defaultValue: '{{name}}: simulated connector — live health was not verified (SIMULATED_UNPROBED).',
      })
    }
    if (String(result?.status || '').toLowerCase() === 'healthy') {
      return t('integration.probeHealthy', {
        name,
        defaultValue: '{{name}}: live health probe healthy{{latency}}.',
        latency: typeof result?.latencyMs === 'number' ? ` (${result.latencyMs} ms)` : '',
      })
    }
    return t('integration.probeUnhealthy', {
      name,
      defaultValue: '{{name}}: live health probe failed ({{detail}}).',
      detail: result?.healthDetail || result?.reason || result?.status || 'unknown',
    })
  }

  const handleProbe = async (connector: IntegrationConnector) => {
    if (!canProbePermission || !capabilities?.probeEnabled || isGroup) return
    setProbingKey(connector.id)
    setActionError(null)
    setActionMessage(null)
    try {
      const result = await integrationApi.probeConnector(connector.id, {
        instanceId: connector.instanceId || undefined,
        environment: connector.environment || undefined,
      }, requestScope)
      setActionMessage(probeSummary(result, connector.name))
      await loadLandscape()
      await queryClient.invalidateQueries({ queryKey: ['ic-adapter-effective'] })
      await queryClient.invalidateQueries({ queryKey: ['ic-health-checks'] })
      await queryClient.invalidateQueries({ queryKey: ['ic-operations'] })
    } catch (err: any) {
      if (!isStaleError(err)) {
        setActionError(apiErrorMessage(err, t, 'integration.probeFailed'))
      }
    } finally {
      setProbingKey(null)
    }
  }

  const handleProbeAll = async () => {
    if (!canProbePermission || !capabilities?.probeEnabled || isGroup) return
    setProbingKey('__all__')
    setActionError(null)
    setActionMessage(null)
    try {
      const result = await integrationApi.probeAll(undefined, requestScope)
      setActionMessage(
        t('integration.probeAllResult', {
          defaultValue: 'Probe complete: {{healthy}} healthy, {{unhealthy}} failed, {{skipped}} simulated skipped.',
          healthy: result?.healthy ?? 0,
          unhealthy: result?.unhealthy ?? 0,
          skipped: result?.skipped ?? 0,
        }),
      )
      await loadLandscape()
      await queryClient.invalidateQueries({ queryKey: ['ic-adapter-effective'] })
      await queryClient.invalidateQueries({ queryKey: ['ic-health-checks'] })
      await queryClient.invalidateQueries({ queryKey: ['ic-operations'] })
    } catch (err: any) {
      if (!isStaleError(err)) {
        setActionError(apiErrorMessage(err, t, 'integration.probeFailed'))
      }
    } finally {
      setProbingKey(null)
    }
  }

  const boundHealth = boundOms ? deriveHealth(boundOms, t) : null
  const boundKind = boundOms ? sourceKind(boundOms) : 'unverified'
  const pendingHealth = pendingSwitch ? deriveHealth(pendingSwitch, t) : null
  const pendingKind = pendingSwitch ? sourceKind(pendingSwitch) : 'unverified'

  const queryErrorMessage = (query: any, key: string) => {
    if (!query?.isError) return null
    return apiErrorMessage(query.error, t, key)
  }

  return (
    <div className="space-y-4">
      <PageHeader
        title={(() => {
          if (activeTab === 'adapters' && activeType) {
            const typeLabel = t(`integration.types.${activeType}`, { defaultValue: activeType.toUpperCase() })
            return t('integration.adapterTypeTitle', {
              type: typeLabel,
              defaultValue: '{{type}} Adapters',
            })
          }
          const meta = TABS.find((tab) => tab.key === activeTab)
          return meta ? t(meta.labelKey, { defaultValue: meta.defaultLabel }) : t('integration.title')
        })()}
        breadcrumb={activeTab === 'runtime'
          ? t('menu.platformOperations')
          : (platformIsGroup ? t('menu.integrationHub') : t('menu.integration'))}
      />

      <div className="flex flex-wrap items-center gap-x-3 gap-y-2 rounded-md border border-surface-border bg-surface-card px-3 py-2 text-xs text-surface-secondary">
        {(selectableMaisonWorkspaces.length > 0 || pageScope || isGroup) && (
          <span className="inline-flex min-w-0 flex-wrap items-center gap-1.5">
            <label htmlFor="integration-workspace-switch" className="text-surface-muted">
              {t('integration.pageDataSource', { defaultValue: 'Page data source' })}
            </label>
            {selectableMaisonWorkspaces.length > 0 || pageScope ? (
              <NativeSelect
                id="integration-workspace-switch"
                value={pageScope?.workspace.id || FOLLOW_PLATFORM_WORKSPACE}
                onChange={(event) => void selectPageScope(event.target.value)}
                disabled={scopeLoading}
                aria-busy={scopeLoading || undefined}
                aria-label={t('integration.pageDataSource', { defaultValue: 'Page data source' })}
                className="w-[280px] max-w-full"
              >
                <option value={FOLLOW_PLATFORM_WORKSPACE}>
                  {t('integration.pageDataSourceFollow', {
                    workspace: workspace?.name || '-',
                    defaultValue: 'Follow platform workspace ({{workspace}})',
                  })}
                </option>
                {selectableMaisonWorkspaces.map((item) => (
                  <option key={item.id} value={item.id}>
                    {item.name}
                    {item.maisonId ? ` · ${item.maisonId}` : ''}
                  </option>
                ))}
              </NativeSelect>
            ) : (
              <span className="text-surface-muted">
                {t('integration.noMaisonWorkspace', { defaultValue: 'No Maison workspace is authorized for this user.' })}
              </span>
            )}
            {pageScope && (
              <Tag tone="gold">{t('integration.pageDataSourceOnly', { defaultValue: 'This page only' })}</Tag>
            )}
            {isGroup && (
              <HintPopover label={t('integration.groupReadOnlyTitle', { defaultValue: 'Group workspace — read-only integration view' })}>
                {t('integration.groupReadOnlyDesc', {
                  defaultValue:
                    'OMS binding switches require a Maison workspace. Connector data shown here is read-only. Use Page data source to view a Maison without switching the platform workspace.',
                })}
              </HintPopover>
            )}
            {scopeLoading && (
              <span role="status" className="text-surface-muted">{t('common.loading')}</span>
            )}
          </span>
        )}
        <span className="hidden h-4 w-px shrink-0 bg-surface-border sm:block" aria-hidden="true" />
        <span className="inline-flex items-center gap-1.5" title={t('integration.environment')}>
          <span className="text-surface-muted">{t('integration.environment')}</span>
          <span className="rounded bg-surface-page px-1.5 py-0.5 font-mono text-xs text-surface-ink">{state.environment}</span>
        </span>
        <span className="ml-auto inline-flex shrink-0 flex-wrap items-center gap-2">
          <span
            className="inline-flex items-center gap-1 tabular-nums text-surface-muted"
            title={t('integration.lastUpdated', { defaultValue: 'Last updated' })}
          >
            <Clock className="h-3.5 w-3.5" aria-hidden="true" />
            {lastUpdated ? formatDateTime(lastUpdated) : '-'}
          </span>
          <span className="hidden h-4 w-px shrink-0 bg-surface-border sm:block" aria-hidden="true" />
          <Switch
            id="ic-auto-refresh"
            checked={autoRefresh}
            onChange={setAutoRefresh}
            label={t('integration.autoRefreshShort', { defaultValue: 'Auto refresh' })}
          />
          <Button
            type="button"
            size="sm"
            variant="secondary"
            loading={loading}
            onClick={() => void loadLandscape()}
            aria-label={t('common.refresh', { defaultValue: 'Refresh' })}
            title={t('common.refresh', { defaultValue: 'Refresh' })}
          >
            {!loading && <RefreshCw className="h-4 w-4" aria-hidden="true" />}
          </Button>
        </span>
      </div>

      {pageScope && (
        <div
          role="status"
          className="flex flex-col gap-3 rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info sm:flex-row sm:items-center sm:justify-between"
        >
          <span className="flex items-start gap-2">
            <Info className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>
              {t('integration.pageDataSourceNote', {
                workspace: pageScope.workspace.name,
                platform: workspace?.name || '-',
                defaultValue: 'Showing {{workspace}} data on this page only. The platform workspace remains {{platform}}.',
              })}
            </span>
          </span>
          <Button
            type="button"
            size="sm"
            variant="secondary"
            loading={scopeLoading}
            onClick={() => void selectPageScope(FOLLOW_PLATFORM_WORKSPACE)}
          >
            {t('integration.pageDataSourceReset', { defaultValue: 'Follow platform workspace' })}
          </Button>
        </div>
      )}

      {scopeError && (
        <div
          role="alert"
          className="flex items-start justify-between gap-3 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
        >
          <span>{scopeError}</span>
          <button
            type="button"
            onClick={() => setScopeError(null)}
            aria-label={t('common.close')}
            className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-md hover:bg-black/5"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      )}


      {actionError && (
        <div
          role="alert"
          className="flex items-start justify-between gap-3 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
        >
          <span>{actionError}</span>
          <button
            type="button"
            onClick={() => setActionError(null)}
            aria-label={t('common.close')}
            className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-md hover:bg-black/5"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      )}

      {actionMessage && (
        <div
          role="status"
          className="flex items-start gap-2 rounded-md border border-status-success-border bg-status-success-bg px-3 py-2 text-sm text-status-success"
        >
          <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <div className="min-w-0 flex-1">
            <p>{actionMessage}</p>
            {lastSwitchResult && (lastSwitchResult.operatedBy || lastSwitchResult.updatedAt || lastSwitchResult.maisonId) && (
              <p className="mt-1 text-xs opacity-90">
                {t('integration.switchSuccessMeta', {
                  defaultValue: 'Operator: {{operator}} · Effective: {{updatedAt}} · Maison: {{maison}}',
                  operator: lastSwitchResult.operatedBy || '-',
                  updatedAt: lastSwitchResult.updatedAt ? formatDateTime(lastSwitchResult.updatedAt) : '-',
                  maison: lastSwitchResult.maisonId || '-',
                })}
              </p>
            )}
            {lastSwitchResult?.idempotent && (
              <p className="mt-1 text-xs opacity-90">
                {t('integration.switchIdempotent', {
                  defaultValue: 'The binding already matched the target; no change was recorded.',
                })}
              </p>
            )}
          </div>
          <button
            type="button"
            onClick={() => {
              setActionMessage(null)
              setLastSwitchResult(null)
            }}
            aria-label={t('common.close')}
            className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-md hover:bg-black/5"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      )}

      {detailNotFound && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-sm text-status-warning"
        >
          <span>
            {t('integration.detailNotFound', {
              defaultValue: 'Connector "{{id}}" was not found in this workspace.',
              id: detailId,
            })}
          </span>
          <Button type="button" size="md" variant="secondary" onClick={closeDetail}>
            {t('common.close')}
          </Button>
        </div>
      )}

      {error && (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-md border border-status-error-border bg-status-error-bg p-4 text-sm text-status-error"
        >
          <span>{error}</span>
          <Button type="button" size="md" variant="secondary" loading={loading} onClick={() => void loadLandscape()}>
            {t('common.retry')}
          </Button>
        </div>
      )}

      {!hasLoaded && !error && (
        <div className="space-y-4" aria-busy="true" aria-live="polite">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {[0, 1, 2, 3].map((i) => (
              <div key={i} className="h-32 animate-pulse rounded-md bg-surface-subtle" />
            ))}
          </div>
          <span className="sr-only">{t('common.loading')}</span>
        </div>
      )}

      {hasLoaded && (!error || integrations.length > 0) && (
        <div>
          <div id={`ic-panel-${activeTab}`}>
            {activeTab === 'oms' && (
              <div className="space-y-5">
                <AdapterDirectoryPanel
                  integrations={integrations}
                  onViewDetail={openDetail}
                  isGroup={isGroup}
                  initialType="oms"
                  fixedType="oms"
                  probeEnabled={capabilities?.probeEnabled === true}
                  canCreate={canConfigPermission && !isGroup && capabilities?.configApplyEnabled === true}
                  onCreate={() => setConfigTarget({ mode: 'create', type: 'oms' })}
                  canConfigure={canConfigPermission}
                  onConfigure={(connector) => setConfigTarget({ mode: 'edit', connectorId: connector.id, connectorName: connector.name })}
                  canLifecycle={canLifecyclePermission}
                  lifecycleEnabled={capabilities?.lifecycleEnabled === true}
                  onLifecycle={(connector, action) => setLifecyclePrompt({ action, connector })}
                  onRetire={(connector, retired) => setLifecyclePrompt({ action: retired ? 'retire' : 'restore', connector })}
                  onBulk={(action, connectorIds) => setLifecyclePrompt({ action, connectorIds })}
                  canSwitch={!isGroup && canSwitchPermission}
                  onSwitchOver={openSwitch}
                  highlightedIds={highlightedConnectorIds}
                />
                <AdapterInterfaceInventoryPanel
                  key="oms"
                  adapterType="oms"
                  isGroup={isGroup}
                  effective={effectiveQuery.data || null}
                  boundConnector={boundOms}
                  connectors={integrations}
                  loading={effectiveQuery.isLoading}
                  error={effectiveQuery.isError ? queryErrorMessage(effectiveQuery, 'integration.omsEffective.loadFailed') : null}
                  onRetry={() => void effectiveQuery.refetch()}
                />
                <OmsSwitchHistoryPanel
                  connectors={integrations}
                  isGroup={isGroup}
                  history={{
                    rows: historyRows,
                    loading: historyQuery.isLoading,
                    error: historyError,
                    onRetry: () => void historyQuery.refetch(),
                    enabled: historyEnabled,
                    total: historyQuery.data?.total ?? 0,
                    page: historyPage,
                    size: historySize,
                    filters: historyFilters,
                    onApplyFilters: (nextFilters) => {
                      setHistoryFilters(nextFilters)
                      setHistoryPage(0)
                    },
                    onPageChange: setHistoryPage,
                    onExport: exportHistory,
                    exporting: exportingHistory,
                  }}
                />
              </div>
            )}

            {activeTab === 'adapters' && (
              <div className="space-y-5">
                <AdapterDirectoryPanel
                  integrations={integrations}
                  onViewDetail={openDetail}
                  isGroup={isGroup}
                  initialType={activeType}
                  fixedType={activeType}
                  probeEnabled={capabilities?.probeEnabled === true}
                  canCreate={canConfigPermission && !isGroup && capabilities?.configApplyEnabled === true && activeType !== 'payment'}
                  onCreate={() => setConfigTarget({ mode: 'create', type: activeType })}
                  canConfigure={canConfigPermission}
                  onConfigure={(connector) => setConfigTarget({ mode: 'edit', connectorId: connector.id, connectorName: connector.name })}
                  canLifecycle={canLifecyclePermission}
                  lifecycleEnabled={capabilities?.lifecycleEnabled === true}
                  onLifecycle={(connector, action) => setLifecyclePrompt({ action, connector })}
                  onRetire={(connector, retired) => setLifecyclePrompt({ action: retired ? 'retire' : 'restore', connector })}
                  onBulk={(action, connectorIds) => setLifecyclePrompt({ action, connectorIds })}
                  canSwitch={activeType === 'oms' && !isGroup && canSwitchPermission}
                  onSwitchOver={activeType === 'oms' ? openSwitch : undefined}
                  highlightedIds={highlightedConnectorIds}
                />
                {effectiveAdapterType && (
                  <AdapterInterfaceInventoryPanel
                    key={effectiveAdapterType}
                    adapterType={effectiveAdapterType}
                    isGroup={isGroup}
                    effective={effectiveQuery.data || null}
                    boundConnector={effectiveAdapterType === 'oms' ? boundOms : null}
                    connectors={integrations}
                    loading={effectiveQuery.isLoading}
                    error={effectiveQuery.isError ? queryErrorMessage(effectiveQuery, 'integration.omsEffective.loadFailed') : null}
                    onRetry={() => void effectiveQuery.refetch()}
                  />
                )}
              </div>
            )}

            {activeTab === 'runtime' && (
              <RuntimePanel
                integrations={integrations}
                isGroup={isGroup}
                onOpenTab={(tab) => setTab(tab)}
                capabilities={capabilities}
                operations={isGroup ? [] : operationsQuery.data || []}
                operationsLoading={!isGroup && operationsQuery.isLoading}
                operationsError={isGroup ? null : queryErrorMessage(operationsQuery, 'integration.operationsLoadFailed')}
                onRetryOperations={() => void operationsQuery.refetch()}
                healthChecks={isGroup ? [] : healthChecksQuery.data || []}
                healthChecksLoading={!isGroup && healthChecksQuery.isLoading}
                healthChecksError={isGroup ? null : queryErrorMessage(healthChecksQuery, 'integration.healthChecksLoadFailed')}
                onRetryHealthChecks={() => void healthChecksQuery.refetch()}
                masterDataStatus={masterDataQuery.data || null}
                masterDataLoading={masterDataQuery.isLoading}
                masterDataError={queryErrorMessage(masterDataQuery, 'integration.masterDataLoadFailed')}
                onRetryMasterData={() => void masterDataQuery.refetch()}
                canProbe={canProbePermission}
                canConfig={canConfigPermission}
                onConfigure={(connector) => setConfigTarget({ mode: 'edit', connectorId: connector.id, connectorName: connector.name })}
                onProbe={(connector) => void handleProbe(connector)}
                onProbeAll={() => void handleProbeAll()}
                probingKey={probingKey}
              />
            )}
          </div>
        </div>
      )}

      <IntegrationDetailDrawer
        integration={selectedConnector}
        open={Boolean(detailId && selectedConnector)}
        onClose={closeDetail}
        canSwitch={
          selectedConnector
            ? isSwitchEligible(selectedConnector, { isGroup, canSwitchPermission })
            : false
        }
        isGroup={isGroup}
        canProbe={canProbePermission}
        probeEnabled={capabilities?.probeEnabled === true}
        probing={Boolean(selectedConnector && probingKey === selectedConnector.id)}
        onProbe={selectedConnector ? () => void handleProbe(selectedConnector) : undefined}
        onSwitchOver={
          selectedConnector
            ? () => {
                const target = selectedConnector
                closeDetail()
                openSwitch(target)
              }
            : undefined
        }
        canConfig={canConfigPermission}
        onConfigure={selectedConnector
          ? () => {
              const target = selectedConnector
              closeDetail()
              setConfigTarget({ mode: 'edit', connectorId: target.id, connectorName: target.name })
            }
          : undefined}
      />

      <ConnectorLifecycleDialog
        prompt={lifecyclePrompt}
        submitting={lifecycleSubmitting}
        onClose={() => setLifecyclePrompt(null)}
        onSubmit={(reason, ack) => void submitLifecycle(reason, ack)}
      />

      {configTarget && (
        <ConnectorConfigEditor
          key={`${configTarget.mode}-${configTarget.connectorId || configTarget.type || 'new'}`}
          target={configTarget}
          defaultEnvironment={capabilities?.defaultEnvironment || 'non-prod'}
          configApplyEnabled={capabilities?.configApplyEnabled === true}
          scope={requestScope}
          onClose={() => setConfigTarget(null)}
          onApplied={() => {
            setConfigTarget(null)
            setActionError(null)
            setActionMessage(t('integration.configApplied', { defaultValue: 'Connector configuration applied and audited' }))
            void loadLandscape()
            void queryClient.invalidateQueries({ queryKey: ['ic-adapter-effective'] })
            void queryClient.invalidateQueries({ queryKey: ['ic-operations'] })
          }}
        />
      )}

      <Dialog
        open={Boolean(pendingSwitch)}
        onClose={closeSwitchDialog}
        title={t('integration.switchDialogTitle', { defaultValue: 'Switch OMS Binding' })}
        description={
          pendingSwitch
            ? t('integration.switchDialogDesc', {
                defaultValue: 'Change the active OMS binding from {{from}} to {{to}}.',
                from: boundOms?.name || t('integration.noOmsBoundShort', { defaultValue: 'no bound OMS' }),
                to: pendingSwitch.name,
              })
            : undefined
        }
        size="lg"
        busy={switchingId !== null}
        initialFocusRef={reasonRef as unknown as React.RefObject<HTMLElement>}
        footer={
          <>
            <Button
              type="button"
              size="md"
              variant="secondary"
              disabled={switchingId !== null}
              onClick={closeSwitchDialog}
            >
              {t('common.cancel')}
            </Button>
            <Button
              type="button"
              size="md"
              variant="danger"
              loading={switchingId !== null}
              disabled={
                switchingId !== null ||
                switchReason.trim().length === 0 ||
                switchReason.trim().length > 512 ||
                (needsHealthAck && !acknowledgeUnprobed)
              }
              onClick={() => void executeSwitch()}
            >
              {switchingId !== null
                ? t('integration.switching', { defaultValue: 'Switching...' })
                : t('integration.switchOver')}
            </Button>
          </>
        }
      >
        {pendingSwitch && pendingHealth && (
          <div className="space-y-4">
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <div className="rounded-md border border-surface-border bg-surface-page p-3">
                <div className="text-xs text-surface-muted">
                  {t('integration.currentOmsLabel', { defaultValue: 'Current OMS' })}
                </div>
                <div className="mt-1 break-words text-sm font-semibold text-surface-ink">
                  {boundOms
                    ? `${boundOms.name} v${boundOms.version}`
                    : t('integration.noOmsBoundShort', { defaultValue: 'No OMS bound in this workspace' })}
                </div>
                {boundOms && boundHealth && (
                  <div className="mt-2 flex flex-wrap gap-1.5">
                    <StatusBadge tone={boundHealth.tone} label={boundHealth.label} icon={boundHealth.icon} size="sm" />
                    <Badge tone={sourceBadgeTone(boundKind)} size="sm">
                      {boundKind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
                      {sourceLabel(boundOms, t)}
                    </Badge>
                    {boundOms.environment && <Badge tone="default" size="sm">{boundOms.environment}</Badge>}
                  </div>
                )}
              </div>
              <div className="rounded-md border border-status-warning-border bg-status-warning-bg p-3">
                <div className="text-xs text-status-warning">
                  {t('integration.targetOmsLabel', { defaultValue: 'Target OMS' })}
                </div>
                <div className="mt-1 break-words text-sm font-semibold text-surface-ink">
                  {pendingSwitch.name} v{pendingSwitch.version}
                </div>
                <div className="mt-2 flex flex-wrap gap-1.5">
                  <StatusBadge
                    tone={pendingHealth.tone}
                    label={pendingHealth.label}
                    icon={pendingHealth.icon}
                    size="sm"
                  />
                  <Badge tone={sourceBadgeTone(pendingKind)} size="sm">
                    {pendingKind === 'simulated' && <FlaskConical className="h-3 w-3" aria-hidden="true" />}
                    {sourceLabel(pendingSwitch, t)}
                  </Badge>
                  <Badge tone={pendingSwitch.authorized === false ? 'danger' : 'success'} size="sm">
                    {pendingSwitch.authorized === false
                      ? t('integration.unauthorized')
                      : t('workspace.authorized')}
                  </Badge>
                  {pendingSwitch.environment && <Badge tone="default" size="sm">{pendingSwitch.environment}</Badge>}
                </div>
              </div>
            </div>

            <dl className="grid grid-cols-1 gap-x-4 gap-y-2 rounded-md border border-surface-border bg-surface-page p-3 text-xs sm:grid-cols-2">
              <div className="min-w-0">
                <dt className="text-surface-muted">
                  {t('integration.scopeMaison', { defaultValue: 'Workspace / Maison scope' })}
                </dt>
                <dd className="mt-0.5 break-words font-medium text-surface-ink">{scopeLabel}</dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">
                  {t('integration.authorizationSource', { defaultValue: 'Authorization Source' })}
                </dt>
                <dd className="mt-0.5 break-words font-medium text-surface-ink">
                  {pendingSwitch.authorizationSource || '-'}
                </dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">{t('integration.instance')}</dt>
                <dd className="mt-0.5 break-all font-mono font-medium text-surface-ink">
                  {pendingSwitch.instanceId || '-'}
                </dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">{t('integration.source')}</dt>
                <dd className="mt-0.5 break-all font-mono font-medium text-surface-ink">
                  {pendingSwitch.source || '-'}
                </dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">{t('integration.healthGate', { defaultValue: 'Switch Health Gate' })}</dt>
                <dd className="mt-0.5 break-words font-medium text-surface-ink">
                  {healthGateLabel(pendingSwitch, t)}
                </dd>
              </div>
              <div className="min-w-0">
                <dt className="text-surface-muted">{t('integration.requiresHealthAck', { defaultValue: 'Requires Health Acknowledgement' })}</dt>
                <dd className="mt-0.5 font-medium text-surface-ink">
                  {needsHealthAck ? t('common.yes') : t('common.no')}
                </dd>
              </div>
            </dl>

            <div
              role="alert"
              className="rounded-md border border-status-warning-border bg-status-warning-bg p-3 text-xs text-status-warning"
            >
              <div className="flex items-center gap-1.5 text-sm font-medium">
                <AlertTriangle className="h-4 w-4" aria-hidden="true" />
                {t('integration.switchImpactTitle', { defaultValue: 'Impact & warnings' })}
              </div>
              <ul className="mt-2 list-disc space-y-1 pl-5 leading-relaxed">
                <li>
                  {t('integration.switchImpactOrders', {
                    defaultValue:
                      'All new order fulfillment flows will use the target OMS immediately; in-flight orders keep their original reference.',
                  })}
                </li>
                <li>
                  {t('integration.switchImpactContinuity', {
                    defaultValue:
                      'Timeout or unknown availability outcomes must continue through continuity decisions; no automatic rollback is performed.',
                  })}
                </li>
                <li>
                  {t('integration.switchImpactAudit', {
                    defaultValue:
                      'The switch is recorded in OMS switch history and audit with operator, workspace, reason and timestamp.',
                  })}
                </li>
                {needsHealthAck && (
                  <li>
                    {t('integration.switchImpactUnprobed', {
                      defaultValue:
                        'Target OMS health has not been verified by a live probe; switching requires explicit acknowledgement.',
                    })}
                  </li>
                )}
              </ul>
            </div>

            {needsHealthAck && (
              <label
                htmlFor="oms-switch-ack"
                className="flex cursor-pointer items-start gap-2 rounded-md border border-status-warning-border bg-surface-page p-3 text-xs text-surface-secondary"
              >
                <input
                  id="oms-switch-ack"
                  type="checkbox"
                  checked={acknowledgeUnprobed}
                  onChange={(event) => setAcknowledgeUnprobed(event.target.checked)}
                  disabled={switchingId !== null}
                  className="mt-0.5 h-4 w-4 rounded border-surface-border text-primary-700 focus:ring-status-info"
                />
                <span>
                  {t('integration.switchAckUnprobed', {
                    defaultValue:
                      'I understand the target OMS health has not been verified by a live probe in this environment and want to proceed with explicit acknowledgement.',
                  })}
                </span>
              </label>
            )}

            {switchError && (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error"
              >
                <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
                <span>{switchError}</span>
              </div>
            )}

            <TextArea
              ref={reasonRef}
              id="oms-switch-reason"
              label={t('integration.switchReasonLabel', { defaultValue: 'Switch Reason' })}
              value={switchReason}
              onChange={(event) => setSwitchReason(event.target.value)}
              required
              rows={3}
              maxLength={512}
              disabled={switchingId !== null}
              error={
                switchReason.trim().length > 512
                  ? t('integration.reasonTooLong', {
                      defaultValue: 'Switch reason must be 512 characters or fewer.',
                    })
                  : undefined
              }
              hint={t('integration.switchReasonHint', {
                defaultValue: 'Required for audit. Up to 512 characters.',
              })}
              placeholder={t('integration.switchReasonPlaceholder', {
                defaultValue: 'Describe why this OMS binding is being changed…',
              })}
            />
          </div>
        )}
      </Dialog>
    </div>
  )
}
