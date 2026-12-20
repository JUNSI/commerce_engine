import type { ReactNode } from 'react'

interface PortalPanelProps {
  id?: string
  title: ReactNode
  description?: ReactNode
  action?: ReactNode
  children: ReactNode
  className?: string
  bodyClassName?: string
}

export default function PortalPanel({
  id,
  title,
  description,
  action,
  children,
  className = '',
  bodyClassName = '',
}: PortalPanelProps) {
  return (
    <section
      id={id}
      className={`overflow-hidden rounded-md border border-surface-border bg-surface-card shadow-xs ${className}`}
    >
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-surface-border px-5 py-4">
        <div className="min-w-0">
          <h2 className="flex items-center gap-2 font-sans text-[16px] font-semibold leading-snug text-surface-ink">
            <span className="h-4 w-0.5 shrink-0 rounded-full bg-gold-500" aria-hidden="true" />
            <span className="min-w-0">{title}</span>
          </h2>
          {description && <p className="mt-1 text-xs leading-relaxed text-surface-muted">{description}</p>}
        </div>
        {action && <div className="shrink-0 text-xs font-medium">{action}</div>}
      </div>
      <div className={`p-4 sm:p-5 ${bodyClassName}`}>{children}</div>
    </section>
  )
}
