import React, { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ChevronDown, ChevronRight } from 'lucide-react'

interface Column<T> {
  title: React.ReactNode
  key: string
  dataIndex?: string
  width?: number
  render?: (value: any, record: T, index: number) => React.ReactNode
}

interface DataTableProps<T> {
  columns: Column<T>[]
  dataSource: T[]
  rowKey: string | ((record: T) => string | number)
  loading?: boolean
  pagination?: {
    current: number
    pageSize: number
    total: number
    onChange: (page: number) => void
  }
  expandable?: {
    expandedRowRender: (record: T) => React.ReactNode
  }
  onRowClick?: (record: T) => void
  rowClassName?: (record: T) => string
  empty?: React.ReactNode
}

export default function DataTable<T extends Record<string, any>>({
  columns,
  dataSource,
  rowKey,
  loading,
  pagination,
  expandable,
  onRowClick,
  rowClassName,
  empty,
}: DataTableProps<T>) {
  const { t } = useTranslation()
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
    if (col.dataIndex) {
      return record[col.dataIndex]
    }
    return null
  }

  const toggleExpand = (key: string | number) => {
    const next = new Set(expandedKeys)
    if (next.has(key)) {
      next.delete(key)
    } else {
      next.add(key)
    }
    setExpandedKeys(next)
  }

  const totalPages = pagination ? Math.ceil(pagination.total / pagination.pageSize) : 1
  const colCount = columns.length + (expandable ? 1 : 0)

  return (
    <div className="w-full">
      <div className="overflow-x-auto rounded-lg border border-slate-200 dark:border-slate-700">
        <table className="w-full text-sm text-left">
          <thead className="bg-slate-50 dark:bg-slate-800 text-slate-600 dark:text-slate-400 font-semibold uppercase text-xs">
            <tr>
              {expandable && <th className="px-2 py-3 border-b border-slate-200 dark:border-slate-700 w-10"></th>}
              {columns.map(col => (
                <th key={col.key} className="px-4 py-3 border-b border-slate-200 dark:border-slate-700 whitespace-nowrap">
                  {col.title}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {loading ? (
              <tr>
                <td colSpan={colCount} className="px-4 py-12 text-center text-slate-400 dark:text-slate-500">
                  <div className="flex items-center justify-center gap-2">
                    <div className="w-4 h-4 border-2 border-slate-300 dark:border-slate-600 border-t-primary-600 rounded-full animate-spin" />
                    Loading...
                  </div>
                </td>
              </tr>
            ) : dataSource.length === 0 ? (
              <tr>
                <td colSpan={colCount} className="px-4 py-12 text-center text-slate-400 dark:text-slate-500">
                  {empty || t('common.noData')}
                </td>
              </tr>
            ) : (
              dataSource.map((record, idx) => {
                const key = getRowKey(record, idx)
                const isExpanded = expandedKeys.has(key)
                return (
                  <React.Fragment key={key}>
                    <tr
                      className={`bg-white dark:bg-slate-900 border-b border-slate-100 dark:border-slate-800 hover:bg-slate-50 dark:hover:bg-slate-800 transition-colors ${onRowClick ? 'cursor-pointer' : ''} ${rowClassName?.(record) || ''}`}
                      onClick={() => onRowClick?.(record)}
                    >
                      {expandable && (
                        <td className="px-2 py-3">
                          <button
                            onClick={() => toggleExpand(key)}
                            className="p-1 rounded hover:bg-slate-100 dark:hover:bg-slate-700 text-slate-400 hover:text-slate-600 transition-colors"
                          >
                            {isExpanded ? <ChevronDown className="w-4 h-4" /> : <ChevronRight className="w-4 h-4" />}
                          </button>
                        </td>
                      )}
                      {columns.map(col => (
                        <td key={col.key} className="px-4 py-3 text-slate-700 dark:text-slate-300">
                          {getCellValue(record, col, idx)}
                        </td>
                      ))}
                    </tr>
                    {expandable && isExpanded && (
                      <tr className="bg-slate-50 dark:bg-slate-800/50 border-b border-slate-100 dark:border-slate-800">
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
        <div className="flex items-center justify-between mt-4">
          <span className="text-xs text-slate-500 dark:text-slate-400">
            {t('common.showing')} {(pagination.current - 1) * pagination.pageSize + 1} {t('common.to')}{' '}
            {Math.min(pagination.current * pagination.pageSize, pagination.total)} {t('common.of')} {pagination.total} {t('common.entries')}
          </span>
          <div className="flex items-center gap-1">
            <button
              onClick={() => pagination.onChange(pagination.current - 1)}
              disabled={pagination.current <= 1}
              className="px-3 py-1.5 text-xs rounded-lg border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
            >
              {t('common.previous')}
            </button>
            {Array.from({ length: totalPages }, (_, i) => i + 1).map(page => (
              <button
                key={page}
                onClick={() => pagination.onChange(page)}
                className={`px-3 py-1.5 text-xs rounded-lg transition-colors ${
                  page === pagination.current
                    ? 'bg-primary-600 text-white'
                    : 'border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800'
                }`}
              >
                {page}
              </button>
            ))}
            <button
              onClick={() => pagination.onChange(pagination.current + 1)}
              disabled={pagination.current >= totalPages}
              className="px-3 py-1.5 text-xs rounded-lg border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:bg-slate-50 dark:hover:bg-slate-800 disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
            >
              {t('common.next')}
            </button>
          </div>
        </div>
      )}
    </div>
  )
}
