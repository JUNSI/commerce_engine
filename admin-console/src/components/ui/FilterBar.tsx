import type { ReactNode } from 'react'
import { cn } from '@/utils/cn'

interface FilterBarProps {
  left: ReactNode
  right?: ReactNode
  className?: string
}

/** Standard table-panel toolbar: filters left, result count + actions right, hairline bottom. */
export default function FilterBar({ left, right, className }: FilterBarProps) {
  return (
    <div
      className={cn(
        'flex flex-col gap-3 border-b border-surface-border px-5 py-4 sm:flex-row sm:items-end sm:justify-between',
        className,
      )}
    >
      <div className="flex flex-1 flex-wrap items-end gap-3">{left}</div>
      {right && <div className="flex items-center justify-between gap-3 sm:justify-end">{right}</div>}
    </div>
  )
}
