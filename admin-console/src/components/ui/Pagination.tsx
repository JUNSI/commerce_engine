import { useTranslation } from 'react-i18next'

interface PaginationProps {
  current: number
  pageSize: number
  total: number
  onChange: (page: number) => void
}

export default function Pagination({ current, pageSize, total, onChange }: PaginationProps) {
  const { t } = useTranslation()
  const totalPages = Math.ceil(total / pageSize)
  if (total <= 0) return null

  return (
    <div className="flex items-center justify-between mt-4">
      <span className="text-xs text-slate-500 dark:text-slate-400">
        {t('common.showing')} {(current - 1) * pageSize + 1} {t('common.to')}{' '}
        {Math.min(current * pageSize, total)} {t('common.of')} {total} {t('common.entries')}
      </span>
      <div className="flex items-center gap-1">
        <button
          onClick={() => onChange(current - 1)}
          disabled={current <= 1}
          className="px-3 py-1.5 text-xs rounded-lg border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
        >
          {t('common.previous')}
        </button>
        {Array.from({ length: totalPages }, (_, i) => i + 1).map(page => (
          <button
            key={page}
            onClick={() => onChange(page)}
            className={`px-3 py-1.5 text-xs rounded-lg transition-colors ${
              page === current
                ? 'bg-primary-600 text-white'
                : 'border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800'
            }`}
          >
            {page}
          </button>
        ))}
        <button
          onClick={() => onChange(current + 1)}
          disabled={current >= totalPages}
          className="px-3 py-1.5 text-xs rounded-lg border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
        >
          {t('common.next')}
        </button>
      </div>
    </div>
  )
}
