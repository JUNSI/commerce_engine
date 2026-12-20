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
    <div className="mb-6 pb-5 border-b border-surface-border/80">
      {breadcrumb && (
        <div className="mb-2 text-xs font-medium uppercase tracking-[0.16em] text-gold-700">
          {breadcrumb}
        </div>
      )}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="flex items-start gap-3.5 min-w-0">
          {icon && (
            <div className="w-11 h-11 rounded-lg bg-gradient-to-br from-primary-800 to-primary-900 text-sidebar-gold ring-1 ring-gold-400/40 shadow-sm flex items-center justify-center shrink-0">
              {icon}
            </div>
          )}
          <div className="min-w-0">
            <h1 className="font-sans text-[22px] sm:text-[26px] font-semibold leading-tight tracking-normal text-surface-ink break-words">
              {title}
            </h1>
            {subtitle && <p className="text-sm text-surface-secondary mt-1.5 leading-relaxed break-words">{subtitle}</p>}
            {meta && <div className="flex flex-wrap items-center gap-2 mt-2.5">{meta}</div>}
          </div>
        </div>
        {actions && <div className="flex flex-wrap items-center gap-2 shrink-0 sm:pt-1">{actions}</div>}
      </div>
    </div>
  )
}
