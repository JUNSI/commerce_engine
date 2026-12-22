import { useTranslation } from 'react-i18next'
import {
  Activity,
  AlertCircle,
  CheckCircle,
  Server,
  Shield,
  XCircle,
  Zap,
  type LucideIcon,
} from 'lucide-react'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'

export function isServiceUp(status?: string): boolean {
  return String(status || '').toUpperCase().startsWith('UP')
}

export function isServiceDown(status?: string): boolean {
  return String(status || '').toUpperCase().startsWith('DOWN')
}

export function HealthBadge({ status }: { status?: string }) {
  const { t } = useTranslation()
  const raw = String(status || '').toUpperCase()
  if (raw.startsWith('UP')) {
    return <StatusBadge tone="success" size="sm" icon={CheckCircle} label={t('sc.registry.health.up', { defaultValue: 'UP' })} />
  }
  if (raw.startsWith('DOWN')) {
    return <StatusBadge tone="danger" size="sm" icon={XCircle} label={t('sc.registry.health.down', { defaultValue: 'DOWN' })} />
  }
  return (
    <StatusBadge
      tone="warning"
      size="sm"
      icon={AlertCircle}
      label={t('sc.registry.health.unknown', { defaultValue: status || 'UNKNOWN' })}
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
