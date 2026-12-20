import React, { useId, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ChevronDown, ChevronRight } from 'lucide-react'
import Pagination from './Pagination'
import EmptyState from '../EmptyState'

export interface Column<T> {
  title: React.ReactNode
  key: string
  dataIndex?: string
  width?: number
  sticky?: 'right'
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

  return (
    <div className="w-full min-w-0">
      <div className="overflow-x-auto rounded-lg border border-surface-border bg-surface-card shadow-xs">
        <table className="w-full text-sm text-left" aria-busy={loading || undefined} aria-label={caption}>
          {caption && <caption className="sr-only">{caption}</caption>}
          <thead className="bg-surface-subtle/70 text-surface-secondary font-semibold text-xs tracking-wide">
            <tr>
              {expandable && <th scope="col" className="px-2 py-3 border-b border-surface-border w-12"><span className="sr-only">{t('common.expand', { defaultValue: 'Expand' })}</span></th>}
              {columns.map((col) => (
                <th
                  key={col.key}
                  scope="col"
                  style={col.width ? { minWidth: col.width } : undefined}
                  className={`px-4 py-3.5 border-b border-surface-border whitespace-nowrap ${
                    col.sticky === 'right'
                      ? 'sticky right-0 z-20 bg-surface-subtle border-l border-surface-border shadow-[-8px_0_12px_-12px_rgb(20_37_54_/_0.25)]'
                      : ''
                  }`}
                >
                  {col.title}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {loading ? (
              <tr>
                <td colSpan={colCount} className="px-4 py-12 text-center text-surface-muted">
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
                      className={`group bg-surface-card border-b border-surface-border/60 hover:bg-surface-subtle/60 transition-colors ${onRowClick ? 'cursor-pointer focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-primary-500' : ''} ${rowClassName?.(record) || ''}`}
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
                            className="inline-flex h-9 w-9 sm:h-8 sm:w-8 items-center justify-center rounded-lg hover:bg-surface-subtle text-surface-muted hover:text-surface-ink transition-colors"
                          >
                            {isExpanded ? <ChevronDown className="w-4 h-4" /> : <ChevronRight className="w-4 h-4" />}
                          </button>
                        </td>
                      )}
                      {columns.map((col) => (
                        <td
                          key={col.key}
                          className={`px-4 py-3.5 align-middle text-surface-secondary ${
                            col.sticky === 'right'
                              ? 'sticky right-0 z-10 bg-surface-card group-hover:bg-surface-subtle border-l border-surface-border shadow-[-8px_0_12px_-12px_rgb(20_37_54_/_0.25)]'
                              : ''
                          }`}
                        >
                          {getCellValue(record, col, idx)}
                        </td>
                      ))}
                    </tr>
                    {expandable && isExpanded && (
                      <tr id={`${tableId}-row-${key}`} className="bg-surface-subtle/60 border-b border-surface-border/70">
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
        <Pagination
          current={pagination.current}
          pageSize={pagination.pageSize}
          total={pagination.total}
          onChange={pagination.onChange}
          onPageSizeChange={pagination.onPageSizeChange}
        />
      )}
    </div>
  )
}
