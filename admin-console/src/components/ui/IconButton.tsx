import React from 'react'
import { Loader2 } from 'lucide-react'
import { cn } from '@/utils/cn'

interface IconButtonProps extends Omit<React.ButtonHTMLAttributes<HTMLButtonElement>, 'aria-label'> {
  label: string
  size?: 'sm' | 'md'
  tone?: 'default' | 'danger'
  variant?: 'ghost' | 'secondary'
  loading?: boolean
  children: React.ReactNode
}

const IconButton = React.forwardRef<HTMLButtonElement, IconButtonProps>(
  (
    {
      label,
      title,
      size = 'md',
      tone = 'default',
      variant = 'ghost',
      loading = false,
      className = '',
      children,
      type,
      disabled,
      ...props
    },
    ref,
  ) => {
    const sizeClass = size === 'sm'
      ? 'h-10 w-10 sm:h-8 sm:w-8'
      : 'h-11 w-11 sm:h-10 sm:w-10'
    const toneClass = tone === 'danger'
      ? 'text-status-error hover:bg-status-error-bg'
      : 'text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
    const variantClass = variant === 'secondary'
      ? 'border border-surface-border bg-surface-card hover:border-surface-border-strong'
      : 'border border-transparent'
    return (
      <button
        ref={ref}
        type={type ?? 'button'}
        aria-label={label}
        title={title ?? label}
        disabled={disabled || loading}
        aria-busy={loading || undefined}
        className={cn(
          'inline-flex shrink-0 items-center justify-center rounded-md transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50 disabled:cursor-not-allowed disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100',
          sizeClass,
          toneClass,
          variantClass,
          className,
        )}
        {...props}
      >
        {loading ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : children}
      </button>
    )
  },
)
IconButton.displayName = 'IconButton'
export default IconButton
