import React from 'react'
import { Loader2 } from 'lucide-react'
import { cn } from '@/utils/cn'

interface ButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: 'primary' | 'secondary' | 'danger' | 'ghost'
  size?: 'sm' | 'md' | 'lg'
  children: React.ReactNode
  loading?: boolean
}

const variantMap = {
  primary: 'bg-primary-700 text-white hover:bg-primary-800 focus-visible:ring-status-info border border-primary-700',
  secondary: 'bg-surface-card text-surface-ink border border-surface-border hover:bg-surface-subtle hover:border-surface-border-strong focus-visible:ring-status-info',
  danger: 'bg-status-error-solid text-white hover:opacity-90 focus-visible:ring-status-error border border-transparent',
  ghost: 'bg-transparent text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink focus-visible:ring-status-info border border-transparent',
}

const sizeMap = {
  sm: 'min-h-[36px] px-3 py-1.5 text-[13px]',
  md: 'min-h-[40px] px-4 py-2 text-sm',
  lg: 'min-h-[44px] px-5 py-2.5 text-sm',
}

export default function Button({
  variant = 'primary',
  size = 'md',
  className = '',
  children,
  type,
  loading = false,
  disabled,
  ...props
}: ButtonProps) {
  return (
    <button
      type={type ?? 'button'}
      disabled={disabled || loading}
      aria-busy={loading || undefined}
      className={cn('inline-flex items-center justify-center gap-2 rounded-md whitespace-nowrap font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-offset-2 focus-visible:ring-offset-surface-page disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 disabled:shadow-none', variantMap[variant], sizeMap[size], className)}
      {...props}
    >
      {loading && <Loader2 className="w-4 h-4 animate-spin shrink-0" aria-hidden="true" />}
      <span className={loading ? 'inline-flex items-center gap-2 [&_svg]:hidden' : 'inline-flex items-center gap-2'}>{children}</span>
    </button>
  )
}
