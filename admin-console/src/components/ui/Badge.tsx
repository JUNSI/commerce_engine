import type { ReactNode } from 'react'

export type BadgeTone = 'success' | 'warning' | 'danger' | 'info' | 'default'

interface BadgeProps {
  children: ReactNode
  tone?: BadgeTone
  size?: 'sm' | 'md'
  className?: string
  title?: string
}

const toneMap: Record<BadgeTone, string> = {
  success: 'bg-status-success-bg text-status-success border-status-success-border',
  warning: 'bg-status-warning-bg text-status-warning border-status-warning-border',
  danger: 'bg-status-error-bg text-status-error border-status-error-border',
  info: 'bg-status-info-bg text-status-info border-status-info-border',
  default: 'bg-surface-subtle text-surface-secondary border-surface-border',
}

const sizeMap = {
  sm: 'px-1.5 py-0.5 text-xs',
  md: 'px-2 py-0.5 text-xs',
}

export default function Badge({ children, tone = 'default', size = 'md', className = '', title }: BadgeProps) {
  return (
    <span title={title} className={`inline-flex items-center gap-1 rounded font-medium border whitespace-nowrap leading-none ${toneMap[tone]} ${sizeMap[size]} ${className}`}>
      {children}
    </span>
  )
}
