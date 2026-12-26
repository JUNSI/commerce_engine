import type React from 'react'
import { cn } from '@/utils/cn'

interface CardProps {
  title?: React.ReactNode
  extra?: React.ReactNode
  children: React.ReactNode
  className?: string
  bodyClassName?: string
  onClick?: () => void
}

export default function Card({ title, extra, children, className = '', bodyClassName = '', onClick }: CardProps) {
  return (
    <div className={cn('rounded-md border border-surface-border bg-surface-card text-surface-ink', className)} onClick={onClick}>
      {title && (
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-surface-border px-5 py-4 sm:px-6">
          <h3 className="font-sans text-[16px] font-semibold leading-snug tracking-normal text-surface-ink">{title}</h3>
          {extra}
        </div>
      )}
      <div className={cn('p-4 sm:p-5 lg:p-6', bodyClassName)}>{children}</div>
    </div>
  )
}
