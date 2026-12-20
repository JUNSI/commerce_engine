import type { ReactNode } from 'react'

interface PageHeaderProps {
  title: ReactNode
  subtitle?: ReactNode
  icon?: ReactNode
  meta?: ReactNode
  actions?: ReactNode
  breadcrumb?: ReactNode
  eyebrow?: ReactNode
}

export default function PageHeader({ title, subtitle, icon, meta, actions, breadcrumb, eyebrow }: PageHeaderProps) {
  const eyebrowContent = eyebrow ?? breadcrumb
  return (
    <div className="mb-6 border-b border-surface-border pb-5">
      {eyebrowContent && (
        <div className="mb-2 text-xs font-semibold uppercase tracking-[0.16em] text-gold-700">
          {eyebrowContent}
        </div>
      )}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="flex min-w-0 items-start gap-3.5">
          {icon && (
            <div className="mt-0.5 flex h-10 w-10 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-card text-primary-700">
              {icon}
            </div>
          )}
          <div className="min-w-0">
            <h1 className="break-words font-display text-[26px] font-semibold leading-[1.25] tracking-normal text-surface-ink sm:text-[30px]">
              {title}
            </h1>
            {subtitle && <p className="mt-1.5 break-words text-sm leading-relaxed text-surface-secondary">{subtitle}</p>}
            {meta && <div className="mt-2.5 flex flex-wrap items-center gap-2">{meta}</div>}
          </div>
        </div>
        {actions && <div className="flex shrink-0 flex-wrap items-center gap-2 sm:pt-1">{actions}</div>}
      </div>
    </div>
  )
}
