import React from 'react'

interface CardProps {
  title?: string
  extra?: React.ReactNode
  children: React.ReactNode
  className?: string
  onClick?: () => void
}

export default function Card({ title, extra, children, className = '', onClick }: CardProps) {
  return (
    <div className={`bg-white dark:bg-slate-800 rounded-xl shadow-sm border border-slate-200 dark:border-slate-700 ${className}`} onClick={onClick}>
      {title && (
        <div className="px-6 py-4 border-b border-slate-100 dark:border-slate-700 flex items-center justify-between">
          <h3 className="text-base font-semibold text-slate-800 dark:text-slate-100">{title}</h3>
          {extra}
        </div>
      )}
      <div className="p-6">{children}</div>
    </div>
  )
}
