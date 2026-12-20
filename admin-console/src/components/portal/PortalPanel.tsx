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
          <h2 className="font-display text-[19px] font-medium leading-tight tracking-tight text-gold-700">{title}</h2>
          {description && <p className="mt-1 text-xs leading-relaxed text-surface-muted">{description}</p>}
        </div>
        {action && <div className="shrink-0 text-xs font-medium">{action}</div>}
      </div>
      <div className={`p-4 sm:p-5 ${bodyClassName}`}>{children}</div>
    </section>
  )
}
