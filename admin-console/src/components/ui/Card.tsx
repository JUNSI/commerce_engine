import type React from 'react'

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
    <div className={`bg-surface-card rounded-lg shadow-xs border border-surface-border text-surface-ink ${className}`} onClick={onClick}>
      {title && (
        <div className="px-5 sm:px-6 py-4 border-b border-surface-border/80 bg-surface-subtle/30 rounded-t-lg flex items-center justify-between gap-3 flex-wrap">
          <h3 className="font-display text-base font-semibold tracking-tight text-surface-ink">{title}</h3>
          {extra}
        </div>
      )}
      <div className={`p-4 sm:p-5 lg:p-6 ${bodyClassName}`}>{children}</div>
    </div>
  )
}
