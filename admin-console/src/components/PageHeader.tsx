import type { ReactNode } from 'react'
import { useRegisterPageTitle } from '@/contexts/PageTitleContext'

interface PageHeaderProps {
  title: ReactNode
  icon?: ReactNode
  meta?: ReactNode
  actions?: ReactNode
  breadcrumb?: ReactNode
  eyebrow?: ReactNode
}

export default function PageHeader({ title, icon, meta, actions, breadcrumb, eyebrow }: PageHeaderProps) {
  const eyebrowContent = eyebrow ?? breadcrumb
  useRegisterPageTitle(title, eyebrowContent)
  if (!meta && !actions) return null
  return (
    <div className={`mb-5 flex flex-col gap-3 sm:flex-row sm:items-end ${meta ? 'sm:justify-between' : 'sm:justify-end'}`}>
      {meta && (
        <div className="flex min-w-0 items-start gap-3">
          {icon && (
            <div className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-card text-gold-700">
              {icon}
            </div>
          )}
          <div className="flex min-w-0 flex-wrap items-center gap-2 text-sm text-surface-secondary">{meta}</div>
        </div>
      )}
      {actions && <div className="flex shrink-0 flex-wrap items-center gap-2">{actions}</div>}
    </div>
  )
}
