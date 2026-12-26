import { useCallback, useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { Search, X, ShoppingBag, Users, Package, Command, Loader2, Sparkles } from 'lucide-react'
import Dialog from '@/components/ui/Dialog'
import { searchApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatMoney } from '@/utils/format'

interface GlobalSearchProps {
  variant?: 'default' | 'nav' | 'hero'
  placeholder?: string
  /** Only one mounted instance should own the Cmd/Ctrl+K shortcut. */
  enableShortcut?: boolean
  /** Group workspaces must not issue commercial search requests. */
  workspaceScope?: 'maison' | 'group'
}

export default function GlobalSearch({
  variant = 'default',
  placeholder,
  enableShortcut = true,
  workspaceScope = 'maison',
}: GlobalSearchProps) {
  const isGroupScope = workspaceScope === 'group'
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  const [query, setQuery] = useState('')
  const [debounced, setDebounced] = useState('')
  const [data, setData] = useState<{ orders?: any[]; customers?: any[]; products?: any[] } | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [activeIndex, setActiveIndex] = useState(0)
  const inputRef = useRef<HTMLInputElement>(null)
  const navigate = useNavigate()
  const abortRef = useRef<AbortController | null>(null)

  useEffect(() => {
    const handler = (e: KeyboardEvent) => {
      if (enableShortcut && (e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault()
        setOpen((prev) => !prev)
      }
      if (e.key === 'Escape') setOpen(false)
    }
    window.addEventListener('keydown', handler)
    return () => window.removeEventListener('keydown', handler)
  }, [enableShortcut])

  useEffect(() => {
    if (!open) return
    window.setTimeout(() => inputRef.current?.focus(), 0)
  }, [open])

  useEffect(() => {
    const timer = window.setTimeout(() => setDebounced(query.trim()), 250)
    return () => window.clearTimeout(timer)
  }, [query])

  const loadResults = useCallback(async (q: string) => {
    abortRef.current?.abort()
    if (q.length < 2) {
      setData(null)
      setError(null)
      setLoading(false)
      return
    }
    if (isGroupScope) {
      setData(null)
      setError(null)
      setLoading(false)
      return
    }
    const controller = new AbortController()
    abortRef.current = controller
    setLoading(true)
    setError(null)
    try {
      const result = await searchApi.global(q, controller.signal)
      if (!controller.signal.aborted) {
        setData(result)
        setActiveIndex(0)
      }
    } catch (err: any) {
      if (!controller.signal.aborted) {
        setError(apiErrorMessage(err, t, 'common.searchFailed'))
        setData(null)
      }
    } finally {
      if (!controller.signal.aborted) setLoading(false)
    }
  }, [t, isGroupScope])

  useEffect(() => {
    if (open) void loadResults(debounced)
  }, [debounced, open, loadResults])

  const flatResults = useCallback(() => {
    const items: Array<{ type: string; key: string; path: string; title: string; subtitle?: string; meta?: string }> = []
    data?.orders?.forEach((o: any) => items.push({
      type: 'orders', key: `o-${o.id || o.orderNo}`, path: o.id ? `/oc/orders/${o.id}` : `/oc/orders?search=${encodeURIComponent(o.orderNo || '')}`,
      title: o.orderNo, subtitle: o.status, meta: o.totalAmount !== undefined ? formatMoney(o.totalAmount, o.currency || 'CNY') : undefined,
    }))
    data?.customers?.forEach((c: any) => items.push({
      type: 'customers', key: `c-${c.id || c.name}`, path: `/oc/customers?search=${encodeURIComponent(c.name || c.id || '')}`,
      title: c.name, subtitle: c.phone, meta: c.tier,
    }))
    data?.products?.forEach((p: any) => items.push({
      type: 'products', key: `p-${p.id || p.sku}`, path: `/oc/products?search=${encodeURIComponent(p.sku || p.name || '')}`,
      title: p.name, subtitle: p.sku, meta: p.category,
    }))
    return items
  }, [data])

  const go = (path: string) => {
    setOpen(false)
    setQuery('')
    setData(null)
    navigate(path)
  }

  const results = flatResults()
  const onInputKeyDown = (event: React.KeyboardEvent<HTMLInputElement>) => {
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      setActiveIndex((prev) => (results.length ? (prev + 1) % results.length : 0))
    } else if (event.key === 'ArrowUp') {
      event.preventDefault()
      setActiveIndex((prev) => (results.length ? (prev - 1 + results.length) % results.length : 0))
    } else if (event.key === 'Enter' && results[activeIndex]) {
      event.preventDefault()
      go(results[activeIndex].path)
    }
  }

  return (
    <>
      {variant === 'hero' ? (
        <button
          type="button"
          onClick={() => setOpen(true)}
          className="group flex w-full min-h-[54px] items-center gap-3 rounded-full bg-surface-card px-5 py-3 text-left shadow-lg transition-shadow hover:shadow-xl focus:outline-none focus-visible:ring-2 focus-visible:ring-gold-300 focus-visible:ring-offset-2 focus-visible:ring-offset-primary-700"
          aria-label={placeholder || t('common.globalSearchPlaceholder')}
        >
          <Sparkles className="h-5 w-5 shrink-0 text-gold-600" aria-hidden="true" />
          <span className="min-w-0 flex-1 truncate text-sm text-surface-muted sm:text-base">
            {placeholder || t('common.globalSearchPlaceholder')}
          </span>
          <Search className="h-5 w-5 shrink-0 text-status-info" aria-hidden="true" />
        </button>
      ) : variant === 'nav' ? (
        <button
          type="button"
          onClick={() => setOpen(true)}
          className="inline-flex min-h-[38px] items-center gap-2 rounded-md border border-surface-border bg-surface-card px-2.5 py-1.5 text-xs text-surface-muted transition-colors hover:border-surface-border-strong hover:bg-surface-subtle hover:text-surface-ink xl:px-3"
          aria-label={t('common.globalSearchPlaceholder')}
          title={t('common.globalSearchPlaceholder')}
        >
          <Search className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
          <span className="hidden truncate xl:inline">{t('common.search')}…</span>
          <span className="hidden items-center gap-0.5 rounded bg-surface-subtle px-1 py-0.5 text-xs text-surface-muted xl:inline-flex">
            <Command className="h-3 w-3" aria-hidden="true" />K
          </span>
        </button>
      ) : (
        <button
          type="button"
          onClick={() => setOpen(true)}
          className="flex w-full min-h-[40px] items-center gap-2 rounded-md border border-surface-border bg-surface-card px-3 py-1.5 text-xs text-surface-muted transition-colors hover:border-surface-border-strong hover:text-surface-ink"
          aria-label={t('common.globalSearchPlaceholder')}
        >
          <Search className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
          <span className="truncate flex-1 text-left">{t('common.search')}...</span>
          <span className="hidden lg:inline-flex items-center gap-0.5 rounded bg-surface-subtle px-1 py-0.5 text-xs text-surface-muted">
            <Command className="w-3 h-3" aria-hidden="true" />K
          </span>
        </button>
      )}

      <Dialog
        open={open}
        onClose={() => setOpen(false)}
        title={t('common.globalSearchPlaceholder')}
        size="xl"
        hideClose
        bodyClassName="p-0 sm:p-0"
      >
        <div className="flex items-center gap-3 px-4 py-3 border-b border-surface-border">
          <Search className="w-4 h-4 text-surface-muted shrink-0" aria-hidden="true" />
          <input
            ref={inputRef}
            role="combobox"
            aria-expanded={open}
            aria-controls="global-search-results"
            aria-activedescendant={results[activeIndex] ? `search-item-${activeIndex}` : undefined}
            aria-label={t('common.globalSearchPlaceholder')}
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            onKeyDown={onInputKeyDown}
            placeholder={t('common.globalSearchPlaceholder')}
            className="flex-1 min-w-0 text-sm outline-none bg-transparent text-surface-ink placeholder:text-surface-muted"
          />
          {loading && <Loader2 className="w-4 h-4 animate-spin text-surface-muted" aria-hidden="true" />}
          {query && (
            <button type="button" onClick={() => setQuery('')} aria-label={t('common.clear')} className="inline-flex h-9 w-9 items-center justify-center rounded-md text-surface-muted hover:bg-surface-subtle">
              <X className="w-4 h-4" />
            </button>
          )}
        </div>
        <div id="global-search-results" role="listbox" className="max-h-[55vh] overflow-y-auto p-2">
          {query.trim().length < 2 && !loading && (
            <div className="px-4 py-8 text-center text-sm text-surface-muted" role="status">
              {t('common.searchMinChars', { defaultValue: 'Type at least 2 characters to search' })}
            </div>
          )}
          {error && (
            <div role="alert" className="px-4 py-6 text-center text-sm text-status-error">
              {error}
              <button type="button" onClick={() => void loadResults(debounced)} className="ml-2 underline">{t('common.retry')}</button>
            </div>
          )}
          {isGroupScope && query.trim().length >= 2 && !loading && (
            <div className="px-4 py-8 text-center text-sm text-surface-muted" role="status">
              {t('portal.searchGroupUnavailable')}
            </div>
          )}
          {!loading && !error && !isGroupScope && query.trim().length >= 2 && results.length === 0 && (
            <div className="px-4 py-8 text-center text-sm text-surface-muted" role="status">
              {t('common.searchNoResults', { defaultValue: 'No matching results' })}
            </div>
          )}
          {results.length > 0 && ['orders', 'customers', 'products'].map((group) => {
            const groupItems = results.map((item, index) => ({ ...item, index })).filter((item) => item.type === group)
            if (groupItems.length === 0) return null
            const Icon = group === 'orders' ? ShoppingBag : group === 'customers' ? Users : Package
            const label = group === 'orders' ? t('common.orders', { defaultValue: 'Orders' }) : group === 'customers' ? t('common.customers', { defaultValue: 'Customers' }) : t('common.products', { defaultValue: 'Products' })
            return (
              <div key={group} role="group" aria-label={label} className="py-1">
                <div className="flex items-center gap-2 px-2 py-1 text-xs font-semibold text-surface-muted uppercase tracking-wider">
                  <Icon className="w-3.5 h-3.5" aria-hidden="true" /> {label}
                </div>
                {groupItems.map((item) => (
                  <button
                    key={item.key}
                    id={`search-item-${item.index}`}
                    role="option"
                    aria-selected={activeIndex === item.index}
                    onMouseEnter={() => setActiveIndex(item.index)}
                    onClick={() => go(item.path)}
                    className={`w-full min-h-[44px] flex items-center gap-3 px-3 py-2 rounded-md text-left ${activeIndex === item.index ? 'bg-surface-subtle' : 'hover:bg-surface-subtle'}`}
                  >
                    <span className="text-sm font-medium text-surface-ink truncate">{item.title}</span>
                    {item.subtitle && <span className="text-xs text-surface-muted truncate">{item.subtitle}</span>}
                    {item.meta && <span className="text-xs text-surface-muted ml-auto shrink-0">{item.meta}</span>}
                  </button>
                ))}
              </div>
            )
          })}
        </div>
      </Dialog>
    </>
  )
}
