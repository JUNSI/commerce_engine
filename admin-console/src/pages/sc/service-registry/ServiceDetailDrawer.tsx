import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import {
  ArrowRight,
  BookOpen,
  FileText,
  GitBranch,
  Inbox,
  Layers,
  Server,
  Upload,
} from 'lucide-react'
import Drawer from '@/components/ui/Drawer'
import Badge from '@/components/ui/Badge'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import { serviceRegistryApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import { CategoryBadge, DeploymentStatusBadge, DiscoverySourceBadge, HealthBadge, TypeBadge } from './RegistryBadges'
import { serviceLifecycle, type DepItem } from './utils'
import { useAllServices } from './useAllServices'

interface ServiceDetailDrawerProps {
  serviceName: string | null
  onClose: () => void
  onSelectService: (name: string) => void
}

function asRelationList(value: unknown): DepItem[] {
  return Array.isArray(value) ? (value as DepItem[]) : []
}

function asStringList(value: unknown): string[] {
  if (Array.isArray(value)) {
    return value
      .map((item) => (item === null || item === undefined ? '' : String(item)))
      .filter(Boolean)
  }
  if (value && typeof value === 'object') {
    return Object.values(value as Record<string, unknown>)
      .map((item) => String(item))
      .filter(Boolean)
  }
  if (typeof value === 'string' && value) return [value]
  return []
}

function isSafeDocsUrl(url: string): boolean {
  return url.startsWith('https://') || url.startsWith('http://') || url.startsWith('/') || url.startsWith('#')
}

export default function ServiceDetailDrawer({ serviceName, onClose, onSelectService }: ServiceDetailDrawerProps) {
  const { t } = useTranslation()
  const open = Boolean(serviceName)

  const query = useQuery({
    queryKey: ['service-registry-detail', serviceName],
    queryFn: () => serviceRegistryApi.getServiceDetail(serviceName as string),
    enabled: open,
    retry: false,
  })

  const detail: any = query.data
  const meta = detail?.meta && typeof detail.meta === 'object' ? (detail.meta as Record<string, any>) : {}

  const pick = (...keys: string[]) => {
    for (const key of keys) {
      const value = detail?.[key] ?? meta?.[key]
      if (value !== undefined && value !== null && value !== '') return value
    }
    return undefined
  }

  const resolvedName = String(detail?.serviceName || pick('name') || serviceName || '')
  const displayName = String(pick('displayName') || resolvedName)
  const category = pick('category')
  const ownerTeam = pick('ownerTeam')
  const version = pick('version')
  const docsUrl = pick('docsUrl')
  const description = pick('description')
  const health = detail?.health
  const registryMissing = Boolean(detail?.registryMissing)
  const metaMissing = !registryMissing && (Boolean(detail?.metaMissing) || (!detail?.meta && Boolean(detail)))
  const responseTime = health?.responseTimeMs
  const deploymentStatus = detail?.deploymentStatus ? String(detail.deploymentStatus) : undefined
  const discoverySource = detail?.discoverySource ? String(detail.discoverySource) : undefined
  const kubernetes = detail?.kubernetes && typeof detail.kubernetes === 'object'
    ? (detail.kubernetes as Record<string, any>)
    : null
  const namespace = pick('namespace')
  const k8sServiceName = kubernetes?.serviceName || pick('k8sService')
  const deploymentName = kubernetes?.deploymentName
  const desiredReplicas = kubernetes?.desiredReplicas ?? detail?.desiredReplicas
  const readyReplicas = kubernetes?.readyReplicas ?? detail?.readyReplicas
  const availableReplicas = kubernetes?.availableReplicas
  const updatedReplicas = kubernetes?.updatedReplicas
  const endpointReady = kubernetes?.endpointReady
  const endpointTotal = kubernetes?.endpointTotal
  const servicePorts = Array.isArray(kubernetes?.servicePorts) ? kubernetes.servicePorts as number[] : []
  const conditions = Array.isArray(kubernetes?.conditions) ? kubernetes.conditions as string[] : []
  const embeddedIn = pick('embeddedIn')
  const runtimeStatus = health?.runtimeStatus

  // Reverse lookup of embedded modules (shared full-catalog cache): keeps embedded
  // adapter libraries discoverable via their host runtime after adapters left the catalog grid.
  const allServicesQuery = useAllServices(false, open)
  const embeddedChildren = (allServicesQuery.data?.data ?? [])
    .filter((child) => child.name !== resolvedName && String(child.embeddedIn || '') === resolvedName)
    .sort((a, b) => a.name.localeCompare(b.name))

  const incomingList = asRelationList(
    detail?.incoming ?? detail?.incomingRelations ?? detail?.dependencies,
  )
  const outgoingList = asRelationList(
    detail?.outgoing ?? detail?.outgoingRelations ?? detail?.calls,
  )
  const incomingCount = incomingList.length
    || (typeof detail?.incomingDependencies === 'number' ? detail.incomingDependencies : 0)
    || (typeof detail?.incoming === 'number' ? detail.incoming : 0)
  const outgoingCount = outgoingList.length
    || (typeof detail?.outgoingDependencies === 'number' ? detail.outgoingDependencies : 0)
    || (typeof detail?.outgoing === 'number' ? detail.outgoing : 0)

  const interfaces = asStringList(detail?.interfaces)
  const callTypes = asStringList(detail?.callTypes)
  const events = asStringList(detail?.events)

  const renderRelation = (dep: DepItem, index: number, direction: 'incoming' | 'outgoing') => {
    const fromName = dep.caller || dep.subscriber
    const fromLabel = dep.callerDisplayName || dep.subscriberDisplayName || fromName
    const toName = dep.callee
    const toLabel = dep.calleeDisplayName || dep.callee
    const eventName = dep.event
    const eventLabel = dep.eventDisplayName || dep.event

    return (
      <li key={`${direction}-${index}-${fromName || ''}-${toName || eventName || ''}`} className="rounded-md border border-surface-border bg-surface-card p-2.5 space-y-1.5">
        <div className="flex flex-wrap items-center gap-1.5 text-xs min-w-0">
          {fromName ? (
            <button
              type="button"
              onClick={() => onSelectService(String(fromName))}
              className="min-h-[28px] text-left font-medium text-status-info hover:underline break-all"
            >
              {String(fromLabel || fromName)}
            </button>
          ) : (
            <span className="text-surface-muted">—</span>
          )}
          <ArrowRight className="w-3.5 h-3.5 text-surface-muted shrink-0" aria-hidden="true" />
          {toName ? (
            <button
              type="button"
              onClick={() => onSelectService(String(toName))}
              className="min-h-[28px] text-left font-medium text-status-info hover:underline break-all"
            >
              {String(toLabel || toName)}
            </button>
          ) : eventName ? (
            <span className="inline-flex flex-wrap items-center gap-1 min-w-0">
              <Badge tone="info" size="sm">
                {t('sc.registry.dependencies.eventTarget', { defaultValue: 'Event' })}
              </Badge>
              <span className="font-mono text-xs text-surface-secondary break-all">{String(eventLabel || eventName)}</span>
            </span>
          ) : (
            <span className="text-surface-muted">—</span>
          )}
          <span className="ml-auto">
            <TypeBadge type={dep.type} />
          </span>
        </div>
        {(dep.interface || dep.timeout || dep.compensation) && (
          <div className="flex flex-wrap gap-x-3 gap-y-1 text-xs text-surface-muted">
            {dep.interface && (
              <span className="break-all">
                {t('sc.registry.columns.interface', { defaultValue: 'Interface' })}: {dep.interface}
              </span>
            )}
            {dep.timeout && (
              <span>
                {t('sc.registry.columns.timeout', { defaultValue: 'Timeout' })}: {dep.timeout}
              </span>
            )}
            {dep.compensation && dep.compensation !== 'none' && (
              <Badge tone="warning" size="sm">
                {t('sc.registry.columns.compensation', { defaultValue: 'Compensation' })}: {dep.compensation}
              </Badge>
            )}
          </div>
        )}
      </li>
    )
  }

  const title = resolvedName
    ? `${displayName || resolvedName} — ${t('sc.registry.services.detailTitle', { defaultValue: 'Service details' })}`
    : t('sc.registry.services.detailTitle', { defaultValue: 'Service details' })

  return (
    <Drawer
      open={open}
      onClose={onClose}
      title={title}
      description={resolvedName || undefined}
      width={640}
    >
      {query.isLoading ? (
        <PageState state="loading" compact />
      ) : query.isError ? (
        <EmptyState
          variant="error"
          description={apiErrorMessage(query.error, t, 'sc.loadFailed')}
          onRetry={() => void query.refetch()}
          compact
        />
      ) : !detail ? (
        <EmptyState
          variant="empty"
          title={t('sc.registry.services.detailNotFoundTitle', { defaultValue: 'Service not found' })}
          description={t('sc.registry.services.detailNotFoundDesc', {
            name: serviceName || '',
            defaultValue: 'The registry did not return details for {{name}}.',
          })}
          compact
        />
      ) : (
        <div className="space-y-5">
          {metaMissing && (
            <div role="alert" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
              {t('sc.registry.services.metadataMissingDesc', {
                name: resolvedName,
                defaultValue: 'No metadata entry was found for {{name}} in contracts/dependencies.yaml. Display name, category and owner are inferred from the registry name; add a metadata entry to complete governance.',
              })}
            </div>
          )}
          {registryMissing && (
            <div role="alert" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
              {t('sc.registry.services.registryMissingDesc', {
                name: resolvedName,
                defaultValue: 'This workload exists in Kubernetes but has no metadata entry in contracts/dependencies.yaml. Add a governed registry proposal to document ownership and dependencies.',
              })}
            </div>
          )}
          <section aria-labelledby="service-detail-overview">
            <h3 id="service-detail-overview" className="text-sm font-semibold text-surface-ink mb-2">
              {t('sc.registry.services.overview', { defaultValue: 'Overview' })}
            </h3>
            <dl className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
              <div>
                <dt className="text-surface-muted">{t('sc.registry.services.serviceName', { defaultValue: 'Service name' })}</dt>
                <dd className="mt-0.5 font-mono text-surface-ink break-all flex items-center gap-1.5">
                  <Server className="w-3.5 h-3.5 text-surface-muted shrink-0" aria-hidden="true" />
                  {resolvedName || '—'}
                </dd>
              </div>
              <div>
                <dt className="text-surface-muted">{t('sc.registry.services.displayName', { defaultValue: 'Display name' })}</dt>
                <dd className="mt-0.5 text-surface-ink break-words">{displayName || '—'}</dd>
              </div>
              <div>
                <dt className="text-surface-muted">{t('sc.category', { defaultValue: 'Category' })}</dt>
                <dd className="mt-0.5"><CategoryBadge category={category ? String(category) : undefined} /></dd>
              </div>
              <div>
                <dt className="text-surface-muted">{t('sc.registry.services.ownerTeam', { defaultValue: 'Owner team' })}</dt>
                <dd className="mt-0.5 text-surface-ink break-words">{ownerTeam ? String(ownerTeam) : '—'}</dd>
              </div>
              <div>
                <dt className="text-surface-muted">{t('sc.version', { defaultValue: 'Version' })}</dt>
                <dd className="mt-0.5 font-mono text-surface-ink break-all">{version ? String(version) : '—'}</dd>
              </div>
              <div>
                <dt className="text-surface-muted">{t('sc.registry.services.lifecycle', { defaultValue: 'Lifecycle' })}</dt>
                <dd className="mt-1 flex flex-wrap items-center gap-1.5">
                  {pick('lifecycle') ? (
                    <Badge tone="default" size="sm">{String(pick('lifecycle'))}</Badge>
                  ) : <span className="text-surface-muted">—</span>}
                  {embeddedIn && <span className="font-mono text-xs text-surface-muted break-all">{String(embeddedIn)}</span>}
                </dd>
              </div>
              <div>
                <dt className="text-surface-muted">{t('sc.registry.services.deployment', { defaultValue: 'Deployment' })}</dt>
                <dd className="mt-1 flex flex-wrap items-center gap-1.5">
                  <DeploymentStatusBadge status={deploymentStatus} />
                  {discoverySource && <DiscoverySourceBadge source={discoverySource} />}
                </dd>
              </div>
              <div>
                <dt className="text-surface-muted">{t('sc.registry.services.health', { defaultValue: 'Health' })}</dt>
                <dd className="mt-1 flex flex-wrap items-center gap-2">
                  <HealthBadge status={health?.status} reason={health?.reason} />
                  <span className="text-surface-secondary">
                    {t('sc.responseTime', { defaultValue: 'Response Time' })}: {responseTime != null ? `${Number(responseTime)}ms` : '—'}
                  </span>
                </dd>
              </div>
              {(health?.reason || health?.checkedAt) && (
                <div className="sm:col-span-2">
                  <dt className="text-surface-muted">{t('sc.registry.services.healthEvidence', { defaultValue: 'Health evidence' })}</dt>
                  <dd className="mt-0.5 text-xs text-surface-secondary break-words">
                    {health?.source ? `${health.source} · ` : ''}
                    {health?.reason || '—'}
                    {runtimeStatus ? ` · ${t('sc.registry.services.embeddedRuntimeStatus', { status: runtimeStatus, defaultValue: 'runtime {{status}}' })}` : ''}
                    {health?.checkedAt ? ` · ${formatDateTime(health.checkedAt)}` : ''}
                  </dd>
                </div>
              )}
              <div className="sm:col-span-2">
                <dt className="text-surface-muted">{t('sc.registry.services.docsUrl', { defaultValue: 'Documentation' })}</dt>
                <dd className="mt-0.5 break-all">
                  {docsUrl ? (
                    isSafeDocsUrl(String(docsUrl)) ? (
                      <a
                        href={String(docsUrl)}
                        target="_blank"
                        rel="noreferrer noopener"
                        className="inline-flex items-center gap-1 text-status-info hover:underline"
                      >
                        <BookOpen className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
                        {String(docsUrl)}
                      </a>
                    ) : (
                      <span className="text-surface-secondary">{String(docsUrl)}</span>
                    )
                  ) : (
                    <span className="text-surface-muted">—</span>
                  )}
                </dd>
              </div>
              <div className="sm:col-span-2">
                <dt className="text-surface-muted">{t('sc.description', { defaultValue: 'Description' })}</dt>
                <dd className="mt-0.5 text-surface-secondary break-words whitespace-pre-line">{description ? String(description) : '—'}</dd>
              </div>
            </dl>
          </section>

          {embeddedChildren.length > 0 && (
            <section aria-labelledby="service-detail-embedded" className="rounded-md border border-surface-border bg-surface-subtle p-3">
              <h3 id="service-detail-embedded" className="mb-2 flex items-center gap-1.5 text-sm font-semibold text-surface-ink">
                <Layers className="w-4 h-4 text-surface-muted" aria-hidden="true" />
                {t('sc.registry.services.embeddedModules', { defaultValue: 'Embedded modules' })}
                <span className="text-xs tabular-nums text-surface-muted">{embeddedChildren.length}</span>
              </h3>
              <p className="mb-2 text-xs leading-relaxed text-surface-muted">
                {t('sc.registry.services.embeddedModulesHint', {
                  defaultValue: 'Modules embedded in this service; their workload status follows the host.',
                })}
              </p>
              <ul className="grid grid-cols-1 gap-1.5 sm:grid-cols-2">
                {embeddedChildren.map((child) => {
                  const childLifecycle = serviceLifecycle(child)
                  return (
                    <li key={child.name}>
                      <button
                        type="button"
                        onClick={() => onSelectService(child.name)}
                        className="flex w-full items-center justify-between gap-2 rounded-md border border-surface-border bg-surface-card px-2.5 py-1.5 text-left hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                      >
                        <span className="min-w-0">
                          <span className="block truncate text-xs font-medium text-status-info">{child.displayName || child.name}</span>
                          <span className="block truncate font-mono text-xs text-surface-muted">{child.name}</span>
                        </span>
                        <span className="flex shrink-0 items-center gap-1.5">
                          <Badge tone={childLifecycle === 'conditional' ? 'default' : 'info'} size="sm">
                            {t(`sc.registry.lifecycleShort.${childLifecycle === 'conditional' ? 'conditional' : 'embedded'}`, {
                              defaultValue: childLifecycle === 'conditional' ? 'Conditional' : 'Embedded',
                            })}
                          </Badge>
                          <ArrowRight className="w-3.5 h-3.5 text-surface-muted" aria-hidden="true" />
                        </span>
                      </button>
                    </li>
                  )
                })}
              </ul>
            </section>
          )}

          <section aria-labelledby="service-detail-kubernetes" className="rounded-md border border-surface-border bg-surface-subtle p-3">
            <h3 id="service-detail-kubernetes" className="mb-2 flex items-center gap-1.5 text-sm font-semibold text-surface-ink">
              <Layers className="w-4 h-4 text-surface-muted" aria-hidden="true" />
              {t('sc.registry.services.kubernetesSection', { defaultValue: 'Kubernetes workload' })}
            </h3>
            {kubernetes ? (
              <dl className="grid grid-cols-1 gap-2 sm:grid-cols-2 text-xs">
                <div>
                  <dt className="text-surface-muted">{t('sc.registry.services.namespace', { defaultValue: 'Namespace' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink break-all">{String(kubernetes.namespace || namespace || '—')}</dd>
                </div>
                <div>
                  <dt className="text-surface-muted">{t('sc.registry.services.k8sService', { defaultValue: 'Kubernetes Service' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink break-all">{String(kubernetes.serviceName || k8sServiceName || '—')}</dd>
                </div>
                <div>
                  <dt className="text-surface-muted">{t('sc.registry.services.k8sDeployment', { defaultValue: 'Deployment' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink break-all">{String(deploymentName || '—')}</dd>
                </div>
                <div>
                  <dt className="text-surface-muted">{t('sc.registry.services.replicas', { defaultValue: 'Replicas' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink">
                    {desiredReplicas != null || readyReplicas != null
                      ? t('sc.registry.services.replicasDetailed', {
                          ready: Math.max(Number(readyReplicas ?? 0), Number(endpointReady ?? 0)),
                          desired: Number(desiredReplicas ?? 0),
                          available: availableReplicas != null ? Number(availableReplicas) : '—',
                          updated: updatedReplicas != null ? Number(updatedReplicas) : '—',
                          defaultValue: '{{ready}}/{{desired}} ready · {{available}} available · {{updated}} updated',
                        })
                      : '—'}
                  </dd>
                </div>
                {kubernetes.image && (
                  <div className="sm:col-span-2">
                    <dt className="text-surface-muted">{t('sc.registry.services.image', { defaultValue: 'Image' })}</dt>
                    <dd className="mt-0.5 font-mono text-surface-ink break-all">{String(kubernetes.image)}</dd>
                  </div>
                )}
                {kubernetes.clusterIP && (
                  <div>
                    <dt className="text-surface-muted">{t('sc.registry.services.clusterIP', { defaultValue: 'Cluster IP' })}</dt>
                    <dd className="mt-0.5 font-mono text-surface-ink break-all">{String(kubernetes.clusterIP)}</dd>
                  </div>
                )}
                <div>
                  <dt className="text-surface-muted">{t('sc.registry.services.ports', { defaultValue: 'Ports / endpoints' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink break-all">
                    {servicePorts.length > 0 ? servicePorts.join(', ') : '—'}
                    {endpointReady != null && endpointTotal != null
                      ? ` · ${t('sc.registry.services.endpointCount', {
                          ready: Number(endpointReady),
                          total: Number(endpointTotal),
                          defaultValue: '{{ready}}/{{total}} ready endpoints',
                        })}`
                      : ''}
                  </dd>
                </div>
                {conditions.length > 0 && (
                  <div className="sm:col-span-2">
                    <dt className="text-surface-muted">{t('sc.registry.services.conditions', { defaultValue: 'Deployment conditions' })}</dt>
                    <dd className="mt-1 flex flex-wrap gap-1">
                      {conditions.map((condition) => (
                        <Badge key={condition} tone="default" size="sm">
                          <span className="font-mono break-all">{condition}</span>
                        </Badge>
                      ))}
                    </dd>
                  </div>
                )}
              </dl>
            ) : (
              <p className="text-xs text-surface-muted">
                {deploymentStatus === 'EMBEDDED'
                  ? t('sc.registry.services.embeddedNote', {
                      parent: String(embeddedIn || '—'),
                      defaultValue: 'Embedded in {{parent}}; workload status is reported by the owning Runtime.',
                    })
                  : deploymentStatus === 'RETIRED'
                    ? t('sc.registry.services.retiredNote', { defaultValue: 'Legacy service retained in the registry only; not deployed.' })
                    : deploymentStatus === 'NOT_DEPLOYED'
                      ? t('sc.registry.services.notDeployedNote', { defaultValue: 'Expected in the active registry but no Kubernetes Deployment/Service was found.' })
                      : t('sc.registry.services.staticDiscoveryNote', {
                          defaultValue: 'Static discovery mode: health comes from configured actuator endpoints, not Kubernetes workload metadata.',
                        })}
              </p>
            )}
          </section>

          <section aria-label={t('sc.registry.services.dependenciesSummary', { defaultValue: 'Dependency summary' })}>
            <div className="grid grid-cols-2 gap-3">
              <div className="rounded-md border border-surface-border bg-surface-subtle p-3">
                <div className="flex items-center gap-1.5 text-xs text-surface-muted">
                  <Inbox className="w-3.5 h-3.5" aria-hidden="true" />
                  {t('sc.registry.services.incomingCount', { defaultValue: 'Incoming dependencies' })}
                </div>
                <div className="text-xl font-semibold text-surface-ink mt-1">{incomingCount}</div>
              </div>
              <div className="rounded-md border border-surface-border bg-surface-subtle p-3">
                <div className="flex items-center gap-1.5 text-xs text-surface-muted">
                  <Upload className="w-3.5 h-3.5" aria-hidden="true" />
                  {t('sc.registry.services.outgoingCount', { defaultValue: 'Outgoing dependencies' })}
                </div>
                <div className="text-xl font-semibold text-surface-ink mt-1">{outgoingCount}</div>
              </div>
            </div>
          </section>

          <section aria-labelledby="service-detail-incoming">
            <h3 id="service-detail-incoming" className="text-sm font-semibold text-surface-ink mb-2">
              {t('sc.registry.services.incomingRelations', { defaultValue: 'Incoming relations' })}
              <span className="ml-1.5 text-xs font-normal text-surface-muted">({incomingCount})</span>
            </h3>
            {incomingList.length > 0 ? (
              <ul className="space-y-2 max-h-64 overflow-auto pr-1">
                {incomingList.map((dep, index) => renderRelation(dep, index, 'incoming'))}
              </ul>
            ) : (
              <p className="text-xs text-surface-muted">{t('sc.registry.services.noRelations', { defaultValue: 'No relations' })}</p>
            )}
          </section>

          <section aria-labelledby="service-detail-outgoing">
            <h3 id="service-detail-outgoing" className="text-sm font-semibold text-surface-ink mb-2">
              {t('sc.registry.services.outgoingRelations', { defaultValue: 'Outgoing relations' })}
              <span className="ml-1.5 text-xs font-normal text-surface-muted">({outgoingCount})</span>
            </h3>
            {outgoingList.length > 0 ? (
              <ul className="space-y-2 max-h-64 overflow-auto pr-1">
                {outgoingList.map((dep, index) => renderRelation(dep, index, 'outgoing'))}
              </ul>
            ) : (
              <p className="text-xs text-surface-muted">{t('sc.registry.services.noRelations', { defaultValue: 'No relations' })}</p>
            )}
          </section>

          <section aria-labelledby="service-detail-contracts">
            <h3 id="service-detail-contracts" className="text-sm font-semibold text-surface-ink mb-2">
              {t('sc.registry.services.contracts', { defaultValue: 'Interfaces, call types & events' })}
            </h3>
            <div className="space-y-3">
              <div>
                <div className="text-xs font-medium text-surface-secondary mb-1">
                  {t('sc.registry.services.interfaces', { defaultValue: 'Interfaces' })}
                </div>
                {interfaces.length > 0 ? (
                  <div className="flex flex-wrap gap-1">
                    {interfaces.map((iface) => (
                      <Badge key={iface} tone="info" size="sm">
                        <FileText className="w-3 h-3" aria-hidden="true" />
                        <span className="break-all">{iface}</span>
                      </Badge>
                    ))}
                  </div>
                ) : (
                  <p className="text-xs text-surface-muted">{t('sc.registry.services.noItems', { defaultValue: 'None' })}</p>
                )}
              </div>
              <div>
                <div className="text-xs font-medium text-surface-secondary mb-1">
                  {t('sc.registry.services.callTypes', { defaultValue: 'Call types' })}
                </div>
                {callTypes.length > 0 ? (
                  <div className="flex flex-wrap gap-1">
                    {callTypes.map((ct) => <TypeBadge key={ct} type={ct} />)}
                  </div>
                ) : (
                  <p className="text-xs text-surface-muted">{t('sc.registry.services.noItems', { defaultValue: 'None' })}</p>
                )}
              </div>
              <div>
                <div className="text-xs font-medium text-surface-secondary mb-1">
                  {t('sc.registry.services.events', { defaultValue: 'Events' })}
                </div>
                {events.length > 0 ? (
                  <div className="flex flex-wrap gap-1">
                    {events.map((eventName) => (
                      <Badge key={eventName} tone="success" size="sm">
                        <GitBranch className="w-3 h-3" aria-hidden="true" />
                        <span className="font-mono break-all">{eventName}</span>
                      </Badge>
                    ))}
                  </div>
                ) : (
                  <p className="text-xs text-surface-muted">{t('sc.registry.services.noItems', { defaultValue: 'None' })}</p>
                )}
              </div>
            </div>
          </section>
        </div>
      )}
    </Drawer>
  )
}
