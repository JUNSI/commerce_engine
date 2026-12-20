import type { ReactNode } from 'react'
import { useRegisterPageTitle } from '@/contexts/PageTitleContext'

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
  useRegisterPageTitle(title, eyebrowContent)
  if (!subtitle && !meta && !actions) return null
  return (
    <div className="mb-5 flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
      <div className="flex min-w-0 items-start gap-3">
        {icon && (
          <div className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-card text-gold-700">
            {icon}
          </div>
        )}
        <div className="min-w-0">
          {subtitle && <p className="break-words text-sm leading-relaxed text-surface-secondary">{subtitle}</p>}
          {meta && <div className="mt-2 flex flex-wrap items-center gap-2">{meta}</div>}
        </div>
      </div>
      {actions && <div className="flex shrink-0 flex-wrap items-center gap-2">{actions}</div>}
    </div>
  )
}
