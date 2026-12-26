import type { ReactNode } from 'react'
import EmptyState from './EmptyState'

interface PageStateProps {
  state: 'loading' | 'error' | 'empty' | 'forbidden' | 'ready' | 'partial' | 'stale'
  title?: string
  description?: string
  onRetry?: () => void
  traceId?: string
  children?: ReactNode
  compact?: boolean
}

/**
 * Explicit async state wrapper. Never renders success/zero values before ready.
 */
export default function PageState({ state, title, description, onRetry, traceId, children, compact }: PageStateProps) {
  if (state === 'ready') return <>{children}</>
  if (state === 'partial' || state === 'stale') {
    return (
      <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-4 py-3 text-sm text-status-warning">
        <div className="font-medium">{title || (state === 'stale' ? 'Data may be stale' : 'Partial data available')}</div>
        {description && <p className="text-xs mt-1 opacity-90">{description}</p>}
        {children}
      </div>
    )
  }
  const variant = state === 'forbidden' ? 'unauthorized' : state
  return <EmptyState variant={variant} title={title} description={description} onRetry={onRetry} traceId={traceId} compact={compact} />
}
