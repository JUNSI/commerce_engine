import { cn } from '@/utils/cn'
import type { BadgeTone } from '@/components/ui/Badge'

interface StatusInlineProps {
  tone?: BadgeTone
  label: string
  className?: string
  title?: string
}

const dotMap: Record<BadgeTone, string> = {
  success: 'bg-status-success',
  warning: 'bg-status-warning',
  danger: 'bg-status-error',
  info: 'bg-status-info',
  default: 'bg-surface-muted',
}

/** Table/cell status grammar: restrained color dot + readable label (never color alone). */
export default function StatusInline({ tone = 'default', label, className, title }: StatusInlineProps) {
  return (
    <span title={title} className={cn('inline-flex items-center gap-1.5 whitespace-nowrap text-[13px] font-medium text-surface-ink', className)}>
      <span className={cn('h-1.5 w-1.5 shrink-0 rounded-full', dotMap[tone])} aria-hidden="true" />
      <span>{label}</span>
    </span>
  )
}
