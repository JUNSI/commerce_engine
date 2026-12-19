import type { LucideIcon } from 'lucide-react'
import Badge, { type BadgeTone } from './Badge'

interface StatusBadgeProps {
  tone: BadgeTone
  label: string
  icon?: LucideIcon
  size?: 'sm' | 'md'
  className?: string
  title?: string
}

/**
 * Single status presentation primitive: icon + text + color.
 * Domain-specific label/tone mapping should live in src/utils/status.ts.
 */
export default function StatusBadge({ tone, label, icon: Icon, size = 'md', className = '', title }: StatusBadgeProps) {
  return (
    <Badge tone={tone} size={size} className={className} title={title}>
      {Icon && <Icon className="w-3.5 h-3.5" aria-hidden="true" />}
      <span>{label}</span>
    </Badge>
  )
}
