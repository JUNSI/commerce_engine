import React, { useId, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ChevronDown, ChevronRight } from 'lucide-react'
import Pagination from './Pagination'
import EmptyState from '../EmptyState'
import { cn } from '@/utils/cn'

export interface Column<T> {
  title: React.ReactNode
  key: string
  dataIndex?: string
  width?: number
  sticky?: 'right'
  align?: 'left' | 'right' | 'center'
  render?: (value: any, record: T, index: number) => React.ReactNode
}

interface DataTableProps<T> {
  columns: Column<T>[]
  dataSource: T[]
  rowKey: string | ((record: T) => string | number)
  loading?: boolean
  error?: string | null
  onRetry?: () => void
  pagination?: {
    current: number
    pageSize: number
    total: number
    onChange: (page: number) => void
    onPageSizeChange?: (pageSize: number) => void
  }
  expandable?: {
    expandedRowRender: (record: T) => React.ReactNode
  }
  onRowClick?: (record: T) => void
  rowClassName?: (record: T) => string
  rowLabel?: (record: T) => string
  empty?: React.ReactNode
  caption?: string
  /** Render without its own border/radius when placed inside an existing Panel. */
  embedded?: boolean
}

export default function DataTable<T extends Record<string, any>>({
  columns,
  dataSource,
  rowKey,
  loading,
  error,
  onRetry,
  pagination,
  expandable,
  onRowClick,
  rowClassName,
  rowLabel,
  empty,
  caption,
  embedded = false,
}: DataTableProps<T>) {
  const { t } = useTranslation()
  const tableId = useId()
  const [expandedKeys, setExpandedKeys] = useState<Set<string | number>>(new Set())

  const getRowKey = (record: T, index: number): string | number => {
    if (typeof rowKey === 'function') return rowKey(record)
    return record[rowKey] ?? index
  }

  const getCellValue = (record: T, col: Column<T>, index: number): React.ReactNode => {
    if (col.render) {
      const val = col.dataIndex ? record[col.dataIndex] : undefined
      return col.render(val, record, index)
    }
    if (col.dataIndex) return record[col.dataIndex]
    return null
  }

  const toggleExpand = (key: string | number) => {
    setExpandedKeys((prev) => {
      const next = new Set(prev)
      if (next.has(key)) next.delete(key)
      else next.add(key)
      return next
    })
  }

  const colCount = columns.length + (expandable ? 1 : 0)
  const alignClass = { left: 'text-left', right: 'text-right', center: 'text-center' }

  return (
    <div className={cn('w-full min-w-0', !embedded && 'overflow-hidden rounded-md border border-surface-border bg-surface-card')}>
      <div className="overflow-x-auto">
        <table className="w-full text-left text-sm" aria-busy={loading || undefined} aria-label={caption}>
          {caption && <caption className="sr-only">{caption}</caption>}
          <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
            <tr>
              {expandable && <th scope="col" className="w-12 border-b border-surface-border px-3 py-3"><span className="sr-only">{t('common.expand', { defaultValue: 'Expand' })}</span></th>}
              {columns.map((col) => (
                <th
                  key={col.key}
                  scope="col"
                  style={col.width ? { minWidth: col.width } : undefined}
                  className={cn(
                    'whitespace-nowrap border-b border-surface-border px-4 py-3 font-semibold',
                    alignClass[col.align || 'left'],
                    col.sticky === 'right' && 'sticky right-0 z-20 border-l border-surface-border bg-surface-subtle shadow-sticky',
                  )}
                >
                  {col.title}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {loading ? (
              <tr>
                <td colSpan={colCount} className="px-4 py-12 text-center text-[13px] text-surface-muted">
                  <div role="status" aria-live="polite" className="flex items-center justify-center gap-2">
                    <div className="w-4 h-4 border-2 border-surface-border-strong border-t-primary-600 rounded-full animate-spin" aria-hidden="true" />
                    {t('common.loading')}
                  </div>
                </td>
              </tr>
            ) : error ? (
              <tr>
                <td colSpan={colCount} className="px-4 py-8">
                  <EmptyState variant="error" description={error} onRetry={onRetry} compact />
                </td>
              </tr>
            ) : dataSource.length === 0 ? (
              <tr>
                <td colSpan={colCount} className="px-4 py-6">
                  {empty || <EmptyState variant="empty" compact />}
                </td>
              </tr>
            ) : (
              dataSource.map((record, idx) => {
                const key = getRowKey(record, idx)
                const isExpanded = expandedKeys.has(key)
                const label = rowLabel?.(record)
                return (
                  <React.Fragment key={key}>
                    <tr
                      tabIndex={onRowClick ? 0 : undefined}
                      aria-label={onRowClick ? label : undefined}
                      className={`group border-b border-surface-border/60 bg-surface-card transition-colors last:border-b-0 hover:bg-surface-subtle/50 ${onRowClick ? 'cursor-pointer focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info' : ''} ${rowClassName?.(record) || ''}`}
                      onClick={onRowClick ? () => onRowClick(record) : undefined}
                      onKeyDown={onRowClick ? (event) => {
                        if (event.key === 'Enter' || event.key === ' ') {
                          if ((event.target as HTMLElement).tagName === 'BUTTON' || (event.target as HTMLElement).tagName === 'A') return
                          event.preventDefault()
                          onRowClick(record)
                        }
                      } : undefined}
                    >
                      {expandable && (
                        <td className="px-2 py-3">
                          <button
                            type="button"
                            onClick={(event) => {
                              event.stopPropagation()
                              toggleExpand(key)
                            }}
                            aria-label={t('common.expand', { defaultValue: 'Expand' })}
                            aria-expanded={isExpanded}
                            aria-controls={`${tableId}-row-${key}`}
                            className="inline-flex h-8 w-8 items-center justify-center rounded-md text-surface-muted transition-colors hover:bg-surface-subtle hover:text-surface-ink"
                          >
                            {isExpanded ? <ChevronDown className="w-4 h-4" /> : <ChevronRight className="w-4 h-4" />}
                          </button>
                        </td>
                      )}
                      {columns.map((col) => (
                        <td
                          key={col.key}
                          className={cn(
                            'px-4 py-3.5 align-middle text-surface-secondary',
                            alignClass[col.align || 'left'],
                            col.sticky === 'right' && 'sticky right-0 z-10 border-l border-surface-border bg-surface-card shadow-sticky group-hover:bg-surface-subtle',
                          )}
                        >
                          {getCellValue(record, col, idx)}
                        </td>
                      ))}
                    </tr>
                    {expandable && isExpanded && (
                      <tr id={`${tableId}-row-${key}`} className="border-b border-surface-border/60 bg-surface-subtle/40">
                        <td colSpan={colCount} className="px-4 py-4">
                          {expandable.expandedRowRender(record)}
                        </td>
                      </tr>
                    )}
                  </React.Fragment>
                )
              })
            )}
          </tbody>
        </table>
      </div>

      {pagination && pagination.total > 0 && (
        <div className={cn('border-t border-surface-border px-4 py-3', embedded && 'px-5')}>
          <Pagination
            current={pagination.current}
            pageSize={pagination.pageSize}
            total={pagination.total}
            onChange={pagination.onChange}
            onPageSizeChange={pagination.onPageSizeChange}
            className="mt-0"
          />
        </div>
      )}
    </div>
  )
}
