import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ChevronDown, Loader2, Search } from 'lucide-react'

export interface SearchableOption {
  value: string
  label: string
  hint?: string
}

interface SearchableSelectProps {
  id: string
  value: string
  selectedLabel?: string
  options: SearchableOption[]
  loading?: boolean
  loadingMore?: boolean
  hasNext?: boolean
  error?: string | null
  total?: number
  onQueryChange: (query: string) => void
  onChange: (value: string) => void
  onLoadMore?: () => void
  onRetry?: () => void
  placeholder?: string
  searchPlaceholder?: string
  emptyText?: string
  disabled?: boolean
  ariaLabel: string
}

/**
 * Server-backed searchable select for large reference datasets (customers, stores, products).
 * Options arrive paged from the server; typing triggers a debounced server query and the
 * footer can request the next page instead of loading the full master-data set into the browser.
 */
export default function SearchableSelect({
  id,
  value,
  selectedLabel,
  options,
  loading = false,
  loadingMore = false,
  hasNext = false,
  error,
  total,
  onQueryChange,
  onChange,
  onLoadMore,
  onRetry,
  placeholder,
  searchPlaceholder,
  emptyText,
  disabled = false,
  ariaLabel,
}: SearchableSelectProps) {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  const [query, setQuery] = useState('')
  const [activeIndex, setActiveIndex] = useState(0)
  const rootRef = useRef<HTMLDivElement>(null)
  const triggerRef = useRef<HTMLButtonElement>(null)

  const listboxId = `${id}-listbox`
  const searchId = `${id}-search`
  const optionId = (index: number) => `${id}-option-${index}`

  const close = (focusTrigger = false) => {
    setOpen(false)
    setQuery('')
    setActiveIndex(0)
    onQueryChange('')
    if (focusTrigger) {
      window.setTimeout(() => triggerRef.current?.focus(), 0)
    }
  }

  const selectOption = (nextValue: string) => {
    onChange(nextValue)
    close(true)
  }

  useEffect(() => {
    if (!open) return
    const onMouseDown = (event: MouseEvent) => {
      if (rootRef.current && !rootRef.current.contains(event.target as Node)) {
        close()
      }
    }
    document.addEventListener('mousedown', onMouseDown)
    return () => document.removeEventListener('mousedown', onMouseDown)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, onQueryChange])

  useEffect(() => {
    if (disabled && open) {
      close()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [disabled, open, onQueryChange])

  useEffect(() => {
    if (!open) return
    setActiveIndex((prev) => {
      if (options.length === 0) return -1
      if (prev < 0) return 0
      return Math.min(prev, options.length - 1)
    })
  }, [open, options.length])

  useEffect(() => {
    if (!open || activeIndex < 0) return
    document.getElementById(optionId(activeIndex))?.scrollIntoView({ block: 'nearest' })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, activeIndex, options.length])

  const openDropdown = () => {
    if (disabled) return
    setOpen(true)
    setQuery('')
    setActiveIndex(Math.max(options.findIndex((option) => option.value === value), 0))
    onQueryChange('')
  }

  const moveActive = (delta: number) => {
    if (options.length === 0) return
    setActiveIndex((prev) => {
      const base = prev < 0 ? 0 : prev
      return Math.min(Math.max(base + delta, 0), options.length - 1)
    })
  }

  const display = selectedLabel || placeholder || '—'

  return (
    <div
      ref={rootRef}
      className="relative w-full"
      onKeyDown={(event) => {
        if (event.key === 'Escape' && open) {
          event.preventDefault()
          event.stopPropagation()
          close(true)
        }
      }}
    >
      <button
        ref={triggerRef}
        type="button"
        id={id}
        role="combobox"
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-controls={listboxId}
        aria-label={ariaLabel}
        disabled={disabled}
        onClick={() => (open ? close() : openDropdown())}
        onKeyDown={(event) => {
          if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
            event.preventDefault()
            if (open) moveActive(event.key === 'ArrowDown' ? 1 : -1)
            else openDropdown()
          }
        }}
        className="flex min-h-[40px] w-full items-center justify-between gap-2 rounded-md border border-surface-border bg-surface-card px-3 py-2 text-left text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:text-surface-muted"
      >
        <span className={`min-w-0 flex-1 truncate ${selectedLabel ? '' : 'text-surface-muted'}`}>{display}</span>
        <ChevronDown className={`h-4 w-4 shrink-0 text-surface-muted transition-transform ${open ? 'rotate-180' : ''}`} aria-hidden="true" />
      </button>
      {open && (
        <div className="absolute left-0 right-0 z-40 mt-1 overflow-hidden rounded-md border border-surface-border bg-surface-card text-surface-ink shadow-lg">
          <div className="border-b border-surface-border p-2">
            <div className="relative">
              <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
              <input
                id={searchId}
                type="search"
                autoFocus
                role="combobox"
                aria-label={searchPlaceholder || ariaLabel}
                aria-controls={listboxId}
                aria-autocomplete="list"
                aria-expanded={open}
                aria-activedescendant={activeIndex >= 0 && options.length > 0 ? optionId(activeIndex) : undefined}
                value={query}
                onChange={(event) => {
                  setQuery(event.target.value)
                  setActiveIndex(0)
                  onQueryChange(event.target.value)
                }}
                onKeyDown={(event) => {
                  if (event.key === 'ArrowDown') {
                    event.preventDefault()
                    moveActive(1)
                  } else if (event.key === 'ArrowUp') {
                    event.preventDefault()
                    moveActive(-1)
                  } else if (event.key === 'Enter') {
                    const option = options[activeIndex]
                    if (option) {
                      event.preventDefault()
                      selectOption(option.value)
                    }
                  } else if (event.key === 'Escape') {
                    event.preventDefault()
                    event.stopPropagation()
                    close(true)
                  }
                }}
                placeholder={searchPlaceholder || ariaLabel}
                className="min-h-[36px] w-full rounded-md border border-surface-border bg-surface-page py-1.5 pl-8 pr-2 text-xs text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </div>
          </div>
          <div
            id={listboxId}
            role="listbox"
            aria-label={ariaLabel}
            aria-busy={loading || loadingMore}
            className="max-h-64 overflow-y-auto py-1"
          >
            {loading ? (
              <div role="status" className="flex items-center gap-2 px-3 py-3 text-xs text-surface-muted">
                <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
                {t('common.loading')}
              </div>
            ) : error ? (
              <div role="alert" className="flex flex-wrap items-center justify-between gap-2 px-3 py-3 text-xs text-status-error">
                <span>{error}</span>
                {onRetry && (
                  <button type="button" onClick={onRetry} className="min-h-[32px] underline">
                    {t('common.retry')}
                  </button>
                )}
              </div>
            ) : options.length === 0 ? (
              <div className="px-3 py-3 text-xs text-surface-muted">{emptyText || t('common.noData')}</div>
            ) : (
              options.map((option, index) => (
                <button
                  key={option.value}
                  id={optionId(index)}
                  type="button"
                  role="option"
                  aria-selected={option.value === value}
                  onMouseEnter={() => setActiveIndex(index)}
                  onClick={() => selectOption(option.value)}
                  className={`flex w-full flex-col px-3 py-2 text-left text-xs transition-colors ${
                    index === activeIndex ? 'bg-surface-subtle' : ''
                  } ${
                    option.value === value ? 'font-semibold text-surface-ink' : 'text-surface-secondary'
                  }`}
                >
                  <span className="truncate text-surface-ink">{option.label}</span>
                  {option.hint && <span className="mt-0.5 truncate text-xs text-surface-muted">{option.hint}</span>}
                </button>
              ))
            )}
          </div>
          {!loading && !error && (hasNext || (typeof total === 'number' && total > options.length)) && (
            <div className="flex items-center justify-between gap-2 border-t border-surface-border bg-surface-subtle px-3 py-2 text-xs text-surface-muted">
              {typeof total === 'number' && (
                <span>{t('commerce.referenceOptionsHint', { shown: options.length, total })}</span>
              )}
              {hasNext && onLoadMore && (
                <button
                  type="button"
                  data-testid={`${id}-load-more`}
                  disabled={loadingMore}
                  onClick={onLoadMore}
                  className="inline-flex shrink-0 items-center gap-1 rounded border border-surface-border bg-surface-card px-2 py-1 font-medium text-surface-secondary disabled:opacity-60"
                >
                  {loadingMore && <Loader2 className="h-3 w-3 animate-spin" aria-hidden="true" />}
                  {t('commerce.loadMoreOptions')}
                </button>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  )
}
