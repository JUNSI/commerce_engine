import type { ReactNode } from 'react'

interface PageHeaderProps {
  title: ReactNode
  subtitle?: ReactNode
  icon?: ReactNode
  meta?: ReactNode
  actions?: ReactNode
  breadcrumb?: ReactNode
}

export default function PageHeader({ title, subtitle, icon, meta, actions, breadcrumb }: PageHeaderProps) {
  return (
    <div className="mb-6">
      {breadcrumb && <div className="text-xs text-surface-muted mb-1.5">{breadcrumb}</div>}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="flex items-start gap-3 min-w-0">
          {icon && (
            <div className="w-10 h-10 rounded-xl bg-primary-700 text-white flex items-center justify-center shrink-0">
              {icon}
            </div>
          )}
          <div className="min-w-0">
            <h1 className="text-xl sm:text-2xl font-bold text-surface-ink break-words">{title}</h1>
            {subtitle && <p className="text-sm text-surface-muted mt-1 break-words">{subtitle}</p>}
            {meta && <div className="flex flex-wrap items-center gap-2 mt-2">{meta}</div>}
          </div>
        </div>
        {actions && <div className="flex flex-wrap items-center gap-2 shrink-0">{actions}</div>}
      </div>
    </div>
  )
}
