import { useTranslation } from 'react-i18next'
import type { TFunction } from 'i18next'
import {
  Activity,
  AlertCircle,
  AlertTriangle,
  CheckCircle2,
  Clock,
  Database,
  Layers,
  Server,
  Shield,
  XCircle,
  Zap,
  type LucideIcon,
} from 'lucide-react'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'

export function normalizeHealthStatus(status?: string): string {
  const raw = String(status || 'UNKNOWN').trim().toUpperCase().replace(/-/g, '_')
  return raw || 'UNKNOWN'
}

export function isServiceUp(status?: string): boolean {
  return normalizeHealthStatus(status).startsWith('UP')
}

export function isServiceDown(status?: string): boolean {
  return normalizeHealthStatus(status).startsWith('DOWN')
}

export function isServiceDegraded(status?: string): boolean {
  return normalizeHealthStatus(status).startsWith('DEGRADED')
}

const HEALTH_STATUS_CONFIG: Record<string, { tone: BadgeTone; icon: LucideIcon; key: string; defaultLabel: string }> = {
  UP: { tone: 'success', icon: CheckCircle2, key: 'sc.registry.health.up', defaultLabel: 'UP' },
  DEGRADED: { tone: 'warning', icon: AlertTriangle, key: 'sc.registry.health.degraded', defaultLabel: 'DEGRADED' },
  DOWN: { tone: 'danger', icon: XCircle, key: 'sc.registry.health.down', defaultLabel: 'DOWN' },
  NOT_DEPLOYED: { tone: 'warning', icon: AlertCircle, key: 'sc.registry.health.notDeployed', defaultLabel: 'NOT DEPLOYED' },
  NOT_MONITORED: { tone: 'default', icon: Clock, key: 'sc.registry.health.notMonitored', defaultLabel: 'NOT MONITORED' },
  EMBEDDED: { tone: 'info', icon: Layers, key: 'sc.registry.health.embedded', defaultLabel: 'EMBEDDED' },
  RETIRED: { tone: 'default', icon: Database, key: 'sc.registry.health.retired', defaultLabel: 'RETIRED' },
  UNKNOWN: { tone: 'warning', icon: AlertCircle, key: 'sc.registry.health.unknown', defaultLabel: 'UNKNOWN' },
}

export function healthStatusLabel(t: TFunction, status?: string): string {
  const normalized = normalizeHealthStatus(status)
  const config = HEALTH_STATUS_CONFIG[normalized] || HEALTH_STATUS_CONFIG.UNKNOWN
  return String(t(config.key, { defaultValue: config.defaultLabel }))
}

export function HealthBadge({ status, reason }: { status?: string; reason?: string | null }) {
  const { t } = useTranslation()
  const normalized = normalizeHealthStatus(status)
  const config = HEALTH_STATUS_CONFIG[normalized] || HEALTH_STATUS_CONFIG.UNKNOWN
  return (
    <StatusBadge
      tone={config.tone}
      size="sm"
      icon={config.icon}
      label={healthStatusLabel(t, normalized)}
      title={reason || undefined}
    />
  )
}

const DISCOVERY_SOURCE_CONFIG: Record<string, { tone: BadgeTone; icon: LucideIcon; key: string; defaultLabel: string }> = {
  KUBERNETES: { tone: 'info', icon: Server, key: 'sc.registry.discoverySources.kubernetes', defaultLabel: 'Kubernetes' },
  STATIC: { tone: 'default', icon: Database, key: 'sc.registry.discoverySources.static', defaultLabel: 'Static' },
  STATIC_FALLBACK: { tone: 'warning', icon: AlertTriangle, key: 'sc.registry.discoverySources.staticFallback', defaultLabel: 'Static fallback' },
}

export function DiscoverySourceBadge({ source }: { source?: string }) {
  const { t } = useTranslation()
  const normalized = String(source || 'STATIC').trim().toUpperCase().replace(/-/g, '_')
  const config = DISCOVERY_SOURCE_CONFIG[normalized] || DISCOVERY_SOURCE_CONFIG.STATIC
  const Icon = config.icon
  return (
    <Badge tone={config.tone} size="sm">
      <Icon className="w-3 h-3" aria-hidden="true" />
      <span>{t(config.key, { defaultValue: config.defaultLabel })}</span>
    </Badge>
  )
}

const DEPLOYMENT_STATUS_CONFIG: Record<string, { tone: BadgeTone; icon: LucideIcon; key: string; defaultLabel: string }> = {
  DEPLOYED: { tone: 'success', icon: CheckCircle2, key: 'sc.registry.deploymentStatus.deployed', defaultLabel: 'Deployed' },
  STATIC: { tone: 'info', icon: Database, key: 'sc.registry.deploymentStatus.static', defaultLabel: 'Static endpoint' },
  STATIC_FALLBACK: { tone: 'warning', icon: AlertTriangle, key: 'sc.registry.deploymentStatus.staticFallback', defaultLabel: 'Static fallback' },
  NOT_DEPLOYED: { tone: 'warning', icon: AlertCircle, key: 'sc.registry.deploymentStatus.notDeployed', defaultLabel: 'Not deployed' },
  NOT_MONITORED: { tone: 'default', icon: Clock, key: 'sc.registry.deploymentStatus.notMonitored', defaultLabel: 'Not monitored' },
  EMBEDDED: { tone: 'info', icon: Layers, key: 'sc.registry.deploymentStatus.embedded', defaultLabel: 'Embedded' },
  RETIRED: { tone: 'default', icon: Database, key: 'sc.registry.deploymentStatus.retired', defaultLabel: 'Retired' },
  UNKNOWN: { tone: 'warning', icon: AlertCircle, key: 'sc.registry.deploymentStatus.unknown', defaultLabel: 'Unknown' },
}

export function DeploymentStatusBadge({ status }: { status?: string }) {
  const { t } = useTranslation()
  const normalized = String(status || 'UNKNOWN').trim().toUpperCase().replace(/-/g, '_')
  const config = DEPLOYMENT_STATUS_CONFIG[normalized] || DEPLOYMENT_STATUS_CONFIG.UNKNOWN
  const Icon = config.icon
  return (
    <StatusBadge
      tone={config.tone}
      size="sm"
      icon={Icon}
      label={t(config.key, { defaultValue: config.defaultLabel })}
    />
  )
}

const TYPE_CONFIG: Record<string, { tone: BadgeTone; icon: LucideIcon }> = {
  'sync-query': { tone: 'info', icon: Zap },
  'saga-step': { tone: 'warning', icon: Activity },
  'event-subscription': { tone: 'success', icon: Shield },
}

export function TypeBadge({ type }: { type?: string }) {
  const { t } = useTranslation()
  const normalized = String(type || 'sync-query')
  const cfg = TYPE_CONFIG[normalized] || { tone: 'default' as BadgeTone, icon: Server }
  const Icon = cfg.icon
  const label = t(`sc.registry.dependencyTypes.${normalized}`, { defaultValue: type || normalized })
  return (
    <Badge tone={cfg.tone} size="sm">
      <Icon className="w-3 h-3" aria-hidden="true" />
      <span>{label}</span>
    </Badge>
  )
}

export function CategoryBadge({ category }: { category?: string }) {
  const { t } = useTranslation()
  if (!category) return <span className="text-xs text-surface-muted">—</span>
  return (
    <Badge tone="default" size="sm">
      {t(`sc.registry.categories.${category}`, { defaultValue: category })}
    </Badge>
  )
}

const LIFECYCLE_TONES: Record<string, BadgeTone> = {
  active: 'success',
  embedded: 'info',
  conditional: 'warning',
  'legacy-retired': 'default',
}

export function LifecycleBadge({ lifecycle, embeddedIn }: { lifecycle?: string; embeddedIn?: string }) {
  const { t } = useTranslation()
  if (!lifecycle) return <span className="text-xs text-surface-muted">—</span>
  const normalized = String(lifecycle).toLowerCase()
  const tone = LIFECYCLE_TONES[normalized] || 'default'
  return (
    <span className="inline-flex flex-col items-start gap-0.5">
      <Badge tone={tone} size="sm">
        {t(`sc.registry.lifecycle.${normalized}`, { defaultValue: normalized })}
      </Badge>
      {embeddedIn && (
        <span className="font-mono text-xs text-surface-muted break-all">{embeddedIn}</span>
      )}
    </span>
  )
}
