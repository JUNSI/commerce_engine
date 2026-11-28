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
 * Empty state with four semantics (RP-C5):
 * - empty: no data (green healthy)
 * - unauthorized: no permission (shield)
 * - loading: skeleton/spinner
 * - error: red with retry
 */
export default function EmptyState({
  variant,
  title,
  description,
  onRetry,
  icon: CustomIcon,
}: EmptyStateProps) {
  const configs = {
    empty: {
      icon: Inbox,
      iconColor: 'text-emerald-500',
      bg: 'bg-emerald-50',
      title: title || 'No data',
      desc: description || 'There is no data to display.',
    },
    unauthorized: {
      icon: ShieldAlert,
      iconColor: 'text-amber-500',
      bg: 'bg-amber-50',
      title: title || 'Access restricted',
      desc: description || 'You do not have permission to view this content.',
    },
    loading: {
      icon: Loader2,
      iconColor: 'text-slate-400',
      bg: 'bg-slate-50',
      title: title || 'Loading...',
      desc: description || 'Please wait while data is being loaded.',
    },
    error: {
      icon: AlertTriangle,
      iconColor: 'text-rose-500',
      bg: 'bg-rose-50',
      title: title || 'Error occurred',
      desc: description || 'Failed to load data. Please try again.',
    },
  }

  const cfg = configs[variant]
  const Icon = CustomIcon || cfg.icon

  return (
    <div className="flex flex-col items-center justify-center py-12 text-center">
      <div className={`w-12 h-12 rounded-full ${cfg.bg} flex items-center justify-center mb-3`}>
        <Icon className={`w-6 h-6 ${cfg.iconColor} ${variant === 'loading' ? 'animate-spin' : ''}`} />
      </div>
      <h3 className="text-sm font-semibold text-slate-700">{cfg.title}</h3>
      <p className="text-xs text-slate-500 mt-1 max-w-xs">{cfg.desc}</p>
      {variant === 'error' && onRetry && (
        <button
          onClick={onRetry}
          className="mt-3 px-3 py-1.5 text-xs font-medium text-rose-700 bg-rose-50 rounded-md hover:bg-rose-100 border border-rose-200"
        >
          Retry
        </button>
      )}
    </div>
  )
}
