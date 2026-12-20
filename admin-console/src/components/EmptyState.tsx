import { useTranslation } from 'react-i18next'
import {
  Inbox,
  ShieldAlert,
  Loader2,
  AlertTriangle,
} from 'lucide-react'
import type { LucideIcon } from 'lucide-react'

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
      bg: 'bg-surface-subtle',
      title: title || t('common.emptyTitle'),
      desc: description || t('common.emptyDesc'),
    },
    unauthorized: {
      icon: ShieldAlert,
      iconColor: 'text-status-warning',
      bg: 'bg-status-warning-bg',
      title: title || t('common.unauthorizedTitle'),
      desc: description || t('common.unauthorizedDesc'),
    },
    loading: {
      icon: Loader2,
      iconColor: 'text-surface-muted',
      bg: 'bg-surface-subtle',
      title: title || t('common.loadingTitle'),
      desc: description || t('common.loadingDesc'),
    },
    error: {
      icon: AlertTriangle,
      iconColor: 'text-status-error',
      bg: 'bg-status-error-bg',
      title: title || t('common.errorTitle'),
      desc: description || t('common.errorDesc'),
    },
  }

  const cfg = configs[variant]
  const Icon = CustomIcon || cfg.icon
  const role = variant === 'error' ? 'alert' : 'status'

  return (
    <div
      className={`flex flex-col items-center justify-center text-center ${compact ? 'py-6' : 'py-12'}`}
      role={role}
      aria-live={variant === 'error' ? 'assertive' : 'polite'}
      aria-busy={variant === 'loading' || undefined}
    >
      <div className={`w-12 h-12 rounded-full ${cfg.bg} flex items-center justify-center mb-3`}>
        <Icon className={`w-6 h-6 ${cfg.iconColor} ${variant === 'loading' ? 'animate-spin' : ''}`} aria-hidden="true" />
      </div>
      <h3 className="text-sm font-semibold text-surface-ink">{cfg.title}</h3>
      {cfg.desc && <p className="text-xs text-surface-muted mt-1 max-w-md">{cfg.desc}</p>}
      {traceId && <p className="text-xs font-mono text-surface-muted mt-1">traceId: {traceId}</p>}
      {variant === 'error' && onRetry && (
        <button
          type="button"
          onClick={onRetry}
          className="mt-3 min-h-[36px] px-3 py-1.5 text-xs font-medium text-status-error bg-status-error-bg rounded-md hover:opacity-90 border border-status-error-border"
        >
          {t('common.retry')}
        </button>
      )}
    </div>
  )
}
