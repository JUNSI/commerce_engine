import type { ReactNode } from 'react'
import { cn } from '@/utils/cn'

type TagTone = 'neutral' | 'navy' | 'gold'

interface TagProps {
  children: ReactNode
  tone?: TagTone
  className?: string
  title?: string
}

const toneMap: Record<TagTone, string> = {
  neutral: 'border-surface-border bg-surface-card text-surface-secondary',
  navy: 'border-status-info-border bg-status-info-bg text-status-info',
  gold: 'border-gold-400/60 bg-gold-50 text-gold-700',
}

/** Quiet neutral classification tag for scope/type/version metadata. */
export default function Tag({ children, tone = 'neutral', className, title }: TagProps) {
  return (
    <span
      title={title}
      className={cn(
        'inline-flex items-center gap-1 whitespace-nowrap rounded border px-1.5 py-0.5 text-xs font-medium leading-none',
        toneMap[tone],
        className,
      )}
    >
      {children}
    </span>
  )
}
