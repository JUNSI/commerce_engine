import { useTranslation } from 'react-i18next'

interface PaginationProps {
  current: number
  pageSize: number
  total: number
  onChange: (page: number) => void
  onPageSizeChange?: (pageSize: number) => void
  pageSizeOptions?: number[]
  className?: string
}

export function getPageWindow(current: number, totalPages: number): Array<number | 'ellipsis-start' | 'ellipsis-end'> {
  if (totalPages <= 7) return Array.from({ length: Math.max(totalPages, 0) }, (_, i) => i + 1)
  const pages = new Set<number>([1, totalPages, current - 1, current, current + 1])
  if (current <= 3) [2, 3, 4].forEach((p) => pages.add(p))
  if (current >= totalPages - 2) [totalPages - 3, totalPages - 2, totalPages - 1].forEach((p) => pages.add(p))
  const sorted = Array.from(pages).filter((p) => p >= 1 && p <= totalPages).sort((a, b) => a - b)
  const out: Array<number | 'ellipsis-start' | 'ellipsis-end'> = []
  sorted.forEach((p, idx) => {
    if (idx > 0 && p - sorted[idx - 1] > 1) {
      out.push(idx === 1 ? 'ellipsis-start' : 'ellipsis-end')
    }
    out.push(p)
  })
  return out
}

export default function Pagination({
  current,
  pageSize,
  total,
  onChange,
  onPageSizeChange,
  pageSizeOptions = [10, 20, 50, 100],
  className = 'mt-4',
}: PaginationProps) {
  const { t } = useTranslation()
  const totalPages = Math.max(1, Math.ceil(total / pageSize))
  if (total <= 0) return null
  const pages = getPageWindow(current, totalPages)

  return (
    <div className={`flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between ${className}`}>
      <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
        <span>
          {t('common.showing')} {(current - 1) * pageSize + 1} {t('common.to')}{' '}
          {Math.min(current * pageSize, total)} {t('common.of')} {total} {t('common.entries')}
        </span>
        {onPageSizeChange && (
          <select
            aria-label={t('common.pageSize', { defaultValue: 'Page size' })}
            value={pageSize}
            onChange={(e) => onPageSizeChange(Number(e.target.value))}
            className="rounded-md border border-surface-border bg-surface-card px-2 py-1 text-xs text-surface-ink focus:outline-none focus:ring-2 focus:ring-status-info/30"
          >
            {pageSizeOptions.map((size) => (
              <option key={size} value={size}>{size}{t('common.perPage', { defaultValue: '/page' })}</option>
            ))}
          </select>
        )}
      </div>
      <nav aria-label={t('common.pagination', { defaultValue: 'Pagination' })} className="flex items-center gap-1 flex-wrap">
        <button
          type="button"
          onClick={() => onChange(current - 1)}
          disabled={current <= 1}
          className="min-h-[32px] rounded-md border border-surface-border bg-surface-card px-3 py-1.5 text-xs text-surface-secondary transition-colors hover:bg-surface-subtle hover:text-surface-ink disabled:cursor-not-allowed disabled:opacity-40"
        >
          {t('common.previous')}
        </button>
        {pages.map((page) => (
          typeof page === 'number' ? (
            <button
              key={page}
              type="button"
              onClick={() => onChange(page)}
              aria-current={page === current ? 'page' : undefined}
              className={`min-h-[32px] min-w-[32px] rounded-md px-3 py-1.5 text-xs transition-colors ${
                page === current
                  ? 'border border-primary-700 bg-primary-700 font-medium text-white'
                  : 'border border-surface-border bg-surface-card text-surface-secondary hover:bg-surface-subtle hover:text-surface-ink'
              }`}
            >
              {page}
            </button>
          ) : (
            <span key={page} className="px-1.5 text-xs text-surface-muted" aria-hidden="true">…</span>
          )
        ))}
        <button
          type="button"
          onClick={() => onChange(current + 1)}
          disabled={current >= totalPages}
          className="min-h-[32px] rounded-md border border-surface-border bg-surface-card px-3 py-1.5 text-xs text-surface-secondary transition-colors hover:bg-surface-subtle hover:text-surface-ink disabled:cursor-not-allowed disabled:opacity-40"
        >
          {t('common.next')}
        </button>
      </nav>
    </div>
  )
}
