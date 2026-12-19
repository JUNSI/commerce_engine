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
}

/**
 * Empty / loading / unauthorized / error states with localized copy.
 */
export default function EmptyState({
  variant,
  title,
  description,
  onRetry,
  icon: CustomIcon,
}: EmptyStateProps) {
  const { t } = useTranslation()

  const configs = {
    empty: {
      icon: Inbox,
      iconColor: 'text-status-success',
      bg: 'bg-emerald-50 dark:bg-emerald-900/20',
      title: title || t('common.emptyTitle'),
      desc: description || t('common.emptyDesc'),
    },
    unauthorized: {
      icon: ShieldAlert,
      iconColor: 'text-status-warning',
      bg: 'bg-amber-50 dark:bg-amber-900/20',
      title: title || t('common.unauthorizedTitle'),
      desc: description || t('common.unauthorizedDesc'),
    },
    loading: {
      icon: Loader2,
      iconColor: 'text-surface-muted',
      bg: 'bg-surface-page dark:bg-slate-800',
      title: title || t('common.loadingTitle'),
      desc: description || t('common.loadingDesc'),
    },
    error: {
      icon: AlertTriangle,
      iconColor: 'text-status-error',
      bg: 'bg-rose-50 dark:bg-rose-900/20',
      title: title || t('common.errorTitle'),
      desc: description || t('common.errorDesc'),
    },
  }

  const cfg = configs[variant]
  const Icon = CustomIcon || cfg.icon

  return (
    <div className="flex flex-col items-center justify-center py-12 text-center" role="status">
      <div className={`w-12 h-12 rounded-full ${cfg.bg} flex items-center justify-center mb-3`}>
        <Icon className={`w-6 h-6 ${cfg.iconColor} ${variant === 'loading' ? 'animate-spin' : ''}`} />
      </div>
      <h3 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{cfg.title}</h3>
      {cfg.desc && <p className="text-xs text-surface-muted mt-1 max-w-sm">{cfg.desc}</p>}
      {variant === 'error' && onRetry && (
        <button
          onClick={onRetry}
          className="mt-3 px-3 py-1.5 text-xs font-medium text-status-error bg-rose-50 rounded-md hover:bg-rose-100 border border-rose-200"
        >
          {t('common.retry')}
        </button>
      )}
    </div>
  )
}
