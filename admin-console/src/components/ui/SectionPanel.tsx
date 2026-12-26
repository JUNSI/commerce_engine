import type { ReactNode } from 'react'
import { cn } from '@/utils/cn'

interface SectionPanelProps {
  id?: string
  title: ReactNode
  description?: ReactNode
  actions?: ReactNode
  children: ReactNode
  className?: string
  bodyClassName?: string
}

export default function SectionPanel({
  id,
  title,
  description,
  actions,
  children,
  className,
  bodyClassName,
}: SectionPanelProps) {
  return (
    <section id={id} className={cn('overflow-hidden rounded-md border border-surface-border bg-surface-card', className)}>
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-surface-border px-5 py-4 sm:px-6">
        <div className="min-w-0">
          <h2 className="flex items-center gap-2 text-[16px] font-semibold leading-snug text-surface-ink">
            <span className="h-4 w-0.5 shrink-0 rounded-full bg-gold-500" aria-hidden="true" />
            <span className="min-w-0">{title}</span>
          </h2>
          {description && <p className="mt-1 text-xs leading-relaxed text-surface-muted">{description}</p>}
        </div>
        {actions && <div className="shrink-0">{actions}</div>}
      </div>
      <div className={bodyClassName}>{children}</div>
    </section>
  )
}
