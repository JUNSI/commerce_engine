import { useTranslation } from 'react-i18next'
import {
  Inbox,
  ShieldAlert,
  Loader2,
  AlertTriangle,
} from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import Button from './ui/Button'

interface EmptyStateProps {
  variant: 'empty' | 'unauthorized' | 'loading' | 'error'
  title?: string
  description?: string
  onRetry?: () => void
  icon?: LucideIcon
  traceId?: string
  compact?: boolean
}

export default function EmptyState({
  variant,
  title,
  description,
  onRetry,
  icon: CustomIcon,
  traceId,
  compact = false,
}: EmptyStateProps) {
  const { t } = useTranslation()

  const configs = {
    empty: {
      icon: Inbox,
      iconColor: 'text-surface-muted',
      bg: 'border-surface-border bg-surface-subtle',
      title: title || t('common.emptyTitle'),
      desc: description || t('common.emptyDesc'),
    },
    unauthorized: {
      icon: ShieldAlert,
      iconColor: 'text-status-warning',
      bg: 'border-status-warning-border bg-status-warning-bg',
      title: title || t('common.unauthorizedTitle'),
      desc: description || t('common.unauthorizedDesc'),
    },
    loading: {
      icon: Loader2,
      iconColor: 'text-surface-muted',
      bg: 'border-surface-border bg-surface-subtle',
      title: title || t('common.loadingTitle'),
      desc: description || t('common.loadingDesc'),
    },
    error: {
      icon: AlertTriangle,
      iconColor: 'text-status-error',
      bg: 'border-status-error-border bg-status-error-bg',
      title: title || t('common.errorTitle'),
      desc: description || t('common.errorDesc'),
    },
  }

  const cfg = configs[variant]
  const Icon = CustomIcon || cfg.icon
  const role = variant === 'error' ? 'alert' : 'status'

  return (
    <div
      className={`flex flex-col items-center justify-center px-4 text-center ${compact ? 'py-6' : 'py-10'}`}
      role={role}
      aria-live={variant === 'error' ? 'assertive' : 'polite'}
      aria-busy={variant === 'loading' || undefined}
    >
      <div className={`mb-3 flex h-10 w-10 items-center justify-center rounded-md border ${cfg.bg}`}>
        <Icon className={`h-5 w-5 ${cfg.iconColor} ${variant === 'loading' ? 'animate-spin' : ''}`} aria-hidden="true" />
      </div>
      <h3 className="text-[15px] font-semibold text-surface-ink">{cfg.title}</h3>
      {cfg.desc && <p className="mt-1 max-w-md text-[13px] leading-relaxed text-surface-muted">{cfg.desc}</p>}
      {traceId && <p className="mt-1 font-mono text-xs text-surface-muted">traceId: {traceId}</p>}
      {variant === 'error' && onRetry && (
        <Button variant="secondary" size="sm" onClick={onRetry} className="mt-3">
          {t('common.retry')}
        </Button>
      )}
    </div>
  )
}
