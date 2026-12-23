import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { Activity, Archive, Clock, ExternalLink, Layers, Plug, Server } from 'lucide-react'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import {
  CategoryBadge,
  DeploymentStatusBadge,
  DiscoverySourceBadge,
  HealthBadge,
  normalizeHealthStatus,
} from './RegistryBadges'
import type { ServiceItem } from './utils'

export type ServiceGroup = 'active' | 'embedded' | 'conditional' | 'retired'

const GROUP_ICONS = {
  active: Server,
  embedded: Layers,
  conditional: Plug,
  retired: Archive,
} as const

interface ServiceBlockProps {
  service: ServiceItem
  group: ServiceGroup
  onOpenService: (name: string) => void
  /** Scroll to the host runtime row (embedded modules); falls back to the drawer. */
  onJumpHost?: (name: string) => void
  /** Authoritative spoke readiness entry, when this service maps to a spoke key. */
  spoke?: { mode?: string; failClosed?: boolean } | null
  canLinkRuntime?: boolean
}

/**
 * One shared service row grammar for every lifecycle group. The status zone uses
 * a per-group grammar so embedded/conditional/retired entries never impersonate
 * live probe health: active = real probe, embedded = follows host,
 * conditional = not monitored / fail-closed, retired = archive reference.
 */
export default function ServiceBlock({ service, group, onOpenService, onJumpHost, spoke, canLinkRuntime }: ServiceBlockProps) {
  const { t } = useTranslation()
  const Icon = GROUP_ICONS[group]
  const displayName = service.displayName || service.name
  const docsUrl = service.docsUrl ? String(service.docsUrl) : ''
  const docsSafe = docsUrl.startsWith('https://') || docsUrl.startsWith('http://') || docsUrl.startsWith('/')
  const desired = service.kubernetes?.desiredReplicas ?? service.desiredReplicas
  const ready = service.kubernetes?.readyReplicas ?? service.readyReplicas
  const hasReplicas = typeof desired === 'number' && desired > 0
  const deployment = normalizeHealthStatus(service.deploymentStatus)
  const mode = String(spoke?.mode || '').toLowerCase()
  const modeTone = mode === 'live' ? (spoke?.failClosed ? 'warning' : 'success') : mode === 'simulated' ? 'warning' : 'default'

  return (
    <article
      id={`service-row-${service.name}`}
      data-testid="service-block"
      className="rounded-md border border-surface-border bg-surface-page p-3.5"
    >
      <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:gap-3">
        <div className="flex min-w-0 flex-1 items-center gap-2">
          <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-card text-status-info">
            <Icon className="h-4 w-4" aria-hidden="true" />
          </div>
          <div className="min-w-0">
            <h3 className="truncate text-sm font-medium text-surface-ink" title={displayName}>
              <button
                type="button"
                onClick={() => onOpenService(service.name)}
                aria-label={t('sc.registry.services.viewDetails', {
                  name: displayName,
                  defaultValue: 'View service details for {{name}}',
                })}
                className="truncate text-status-info hover:underline"
              >
                {displayName}
              </button>
            </h3>
            <p className="truncate font-mono text-xs text-surface-muted" title={service.name}>
              {service.name}
            </p>
          </div>
        </div>
        <div className="flex shrink-0 flex-col items-start gap-0.5 sm:items-end">
          {group === 'active' && (
            <>
              <HealthBadge status={service.health?.status} reason={service.health?.reason} />
              {service.health?.responseTimeMs != null && (
                <span className="text-xs tabular-nums text-surface-secondary">{Number(service.health.responseTimeMs)}ms</span>
              )}
            </>
          )}
          {group === 'embedded' && (
            <Badge tone="info" size="sm">
              <Layers className="h-3 w-3" aria-hidden="true" />
              {t('sc.registry.embeddedFollowsHost', { defaultValue: 'Embedded · follows host' })}
            </Badge>
          )}
          {group === 'conditional' && (
            <Badge tone="default" size="sm">
              <Clock className="h-3 w-3" aria-hidden="true" />
              {t('sc.registry.conditionalNotMonitored', { defaultValue: 'Not monitored · fail-closed' })}
            </Badge>
          )}
          {group === 'retired' && (
            <Badge tone="default" size="sm">
              <Archive className="h-3 w-3" aria-hidden="true" />
              {t('sc.registry.health.retired', { defaultValue: 'RETIRED' })}
            </Badge>
          )}
        </div>
        <span className="hidden shrink-0 font-mono text-xs text-surface-secondary md:block">
          {service.kubernetes?.version || service.version || '—'}
        </span>
        <Button
          size="sm"
          variant="secondary"
          className="shrink-0"
          onClick={() => onOpenService(service.name)}
          aria-label={t('sc.registry.services.viewDetails', {
            name: displayName,
            defaultValue: 'View service details for {{name}}',
          })}
        >
          <Activity className="h-3.5 w-3.5" aria-hidden="true" />
          {t('common.details', { defaultValue: 'Details' })}
        </Button>
      </div>
      <div className="mt-2 flex flex-wrap items-center gap-1.5">
        <CategoryBadge category={service.category} />
        {group === 'active' && (
          <>
            {service.discoverySource && <DiscoverySourceBadge source={service.discoverySource} />}
            {deployment !== 'DEPLOYED' && <DeploymentStatusBadge status={service.deploymentStatus} />}
            {hasReplicas && (
              <span className="font-mono text-xs text-surface-secondary">
                {t('sc.registry.services.replicasValue', {
                  ready: Math.max(ready ?? 0, service.kubernetes?.endpointReady ?? 0),
                  desired,
                  defaultValue: '{{ready}}/{{desired}} ready',
                })}
              </span>
            )}
          </>
        )}
        {group === 'embedded' && service.embeddedIn && (
          <button
            type="button"
            onClick={() => onJumpHost?.(String(service.embeddedIn))}
            className="inline-flex items-center gap-1 rounded-md border border-surface-border bg-surface-card px-2 py-0.5 font-mono text-xs text-status-info hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
            title={t('sc.registry.hostRuntime', { defaultValue: 'Host runtime' })}
          >
            <Layers className="h-3 w-3" aria-hidden="true" />
            {t('sc.registry.hostRuntime', { defaultValue: 'Host' })}: {service.embeddedIn}
          </button>
        )}
        {group === 'conditional' && (
          <>
            {mode && (
              <Badge tone={modeTone} size="sm">
                {t(`integration.spokeModes.${mode}`, { defaultValue: mode })}
              </Badge>
            )}
            {spoke?.failClosed && (
              <Badge tone="warning" size="sm">
                {t('integration.spokeFailClosed', { defaultValue: 'Live not configured — fail-closed' })}
              </Badge>
            )}
            {canLinkRuntime && (
              <Link
                to="/ic/landscape?tab=runtime"
                className="inline-flex items-center gap-1 text-xs text-status-info hover:underline"
              >
                <ExternalLink className="h-3 w-3" aria-hidden="true" />
                {t('sc.registry.openReadiness', { defaultValue: 'Open readiness' })}
              </Link>
            )}
          </>
        )}
        {service.registryMissing && (
          <Badge tone="warning" size="sm">
            {t('sc.registry.services.registryMissing', { defaultValue: 'Unregistered workload' })}
          </Badge>
        )}
        {!service.displayName && !service.registryMissing && (
          <span className="text-xs text-status-warning">
            {t('sc.registry.services.metadataMissing', { defaultValue: 'No registry metadata' })}
          </span>
        )}
        {docsSafe && (
          <a
            href={docsUrl}
            target="_blank"
            rel="noreferrer noopener"
            className="inline-flex items-center gap-1 text-xs text-status-info hover:underline"
          >
            <ExternalLink className="h-3 w-3" aria-hidden="true" />
            {t('sc.registry.services.docsUrl', { defaultValue: 'Documentation' })}
          </a>
        )}
      </div>
      {service.description && (
        <p className="mt-1 line-clamp-1 text-xs leading-relaxed text-surface-muted">{service.description}</p>
      )}
      {group === 'active' && service.health?.reason && (
        <p className="mt-1 truncate text-xs text-surface-muted" title={String(service.health.reason)}>
          {String(service.health.reason)}
        </p>
      )}
    </article>
  )
}
