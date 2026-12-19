import React from 'react'

interface IconButtonProps extends Omit<React.ButtonHTMLAttributes<HTMLButtonElement>, 'aria-label'> {
  label: string
  size?: 'sm' | 'md'
  tone?: 'default' | 'danger'
  children: React.ReactNode
}

const IconButton = React.forwardRef<HTMLButtonElement, IconButtonProps>(
  ({ label, title, size = 'md', tone = 'default', className = '', children, type, ...props }, ref) => {
    const sizeClass = size === 'sm'
      ? 'h-10 w-10 sm:h-8 sm:w-8'
      : 'h-11 w-11 sm:h-10 sm:w-10'
    const toneClass = tone === 'danger'
      ? 'text-status-error hover:bg-status-error-bg'
      : 'text-surface-muted hover:bg-surface-subtle hover:text-surface-ink'
    return (
      <button
        ref={ref}
        type={type ?? 'button'}
        aria-label={label}
        title={title ?? label}
        className={`inline-flex items-center justify-center rounded-lg transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-primary-500 disabled:opacity-50 disabled:cursor-not-allowed ${sizeClass} ${toneClass} ${className}`}
        {...props}
      >
        {children}
      </button>
    )
  },
)
IconButton.displayName = 'IconButton'
export default IconButton
