import { useState, useEffect, useRef } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { Search, X, ShoppingBag, Users, Package, Command } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import { searchApi } from '@/services/api'

export default function GlobalSearch() {
  const { t } = useTranslation()
  const [open, setOpen] = useState(false)
  const [query, setQuery] = useState('')
  const inputRef = useRef<HTMLInputElement>(null)
  const navigate = useNavigate()

  useEffect(() => {
    const handler = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key === 'k') {
        e.preventDefault()
        setOpen(prev => !prev)
      }
      if (e.key === 'Escape') setOpen(false)
    }
    window.addEventListener('keydown', handler)
    return () => window.removeEventListener('keydown', handler)
  }, [])

  useEffect(() => {
    if (open) inputRef.current?.focus()
  }, [open])

  const { data, isLoading } = useQuery({
    queryKey: ['globalSearch', query],
    queryFn: () => searchApi.global(query),
    enabled: query.length >= 2,
  })

  const hasResults = data && (data.orders?.length || data.customers?.length || data.products?.length)

  const go = (path: string) => {
    setOpen(false)
    setQuery('')
    navigate(path)
  }

  if (!open) {
    return (
      <button
        onClick={() => setOpen(true)}
        className="flex items-center gap-2 px-3 py-1.5 bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-600 rounded-lg text-xs text-slate-500 dark:text-slate-400 hover:border-slate-300 dark:hover:border-slate-500 hover:text-slate-700 dark:hover:text-slate-300 transition-colors"
      >
        <Search className="w-3.5 h-3.5" />
        <span>{t('common.search')}...</span>
        <span className="hidden sm:inline-flex items-center gap-0.5 ml-2 px-1 py-0.5 bg-slate-100 rounded text-[10px] text-slate-400">
          <Command className="w-2.5 h-2.5" />K
        </span>
      </button>
    )
  }

  return (
    <div className="fixed inset-0 z-[100] flex items-start justify-center pt-[15vh]">
      <div className="absolute inset-0 bg-black/30" onClick={() => setOpen(false)} />
      <div className="relative w-full max-w-xl bg-white dark:bg-slate-800 rounded-xl shadow-2xl border border-slate-200 dark:border-slate-700 overflow-hidden">
        <div className="flex items-center gap-3 px-4 py-3 border-b border-slate-100 dark:border-slate-700">
          <Search className="w-4 h-4 text-slate-400 dark:text-slate-500" />
          <input
            ref={inputRef}
            value={query}
            onChange={e => setQuery(e.target.value)}
            placeholder={t('common.globalSearchPlaceholder')}
            className="flex-1 text-sm outline-none bg-transparent text-slate-700 dark:text-slate-200 placeholder:text-slate-400 dark:placeholder:text-slate-500"
          />
          {query && (
            <button onClick={() => setQuery('')} className="text-slate-400 dark:text-slate-500 hover:text-slate-600 dark:hover:text-slate-300">
              <X className="w-3.5 h-3.5" />
            </button>
          )}
          <button onClick={() => setOpen(false)} className="text-[10px] text-slate-400 dark:text-slate-500 border border-slate-200 dark:border-slate-600 rounded px-1.5 py-0.5">{t('common.close')}</button>
        </div>

        <div className="max-h-[50vh] overflow-y-auto">
          {isLoading && (
            <div className="px-4 py-8 text-center text-sm text-slate-400 dark:text-slate-500">Searching...</div>
          )}

          {!isLoading && query.length < 2 && (
            <div className="px-4 py-8 text-center text-sm text-slate-400 dark:text-slate-500">Type at least 2 characters to search</div>
          )}

          {!isLoading && query.length >= 2 && !hasResults && (
            <div className="px-4 py-8 text-center text-sm text-slate-400 dark:text-slate-500">No results found</div>
          )}

          {data && data.orders && data.orders.length > 0 && (
            <div className="px-3 py-2">
              <div className="flex items-center gap-2 px-2 py-1 text-[10px] font-semibold text-slate-500 dark:text-slate-400 uppercase tracking-wider">
                <ShoppingBag className="w-3 h-3" /> Orders
              </div>
              {data.orders.map((o: any) => (
                <button key={o.id} onClick={() => go('/oc/orders')} className="w-full flex items-center gap-3 px-2 py-2 rounded-lg hover:bg-slate-50 dark:hover:bg-slate-700 text-left">
                  <span className="text-xs font-medium text-slate-700 dark:text-slate-200">{o.orderNo}</span>
                  <span className="text-[10px] text-slate-400 dark:text-slate-500">{o.status}</span>
                  <span className="text-[10px] text-slate-400 dark:text-slate-500 ml-auto">{o.totalAmount} {o.currency}</span>
                </button>
              ))}
            </div>
          )}

          {data && data.customers && data.customers.length > 0 && (
            <div className="px-3 py-2 border-t border-slate-100 dark:border-slate-700">
              <div className="flex items-center gap-2 px-2 py-1 text-[10px] font-semibold text-slate-500 dark:text-slate-400 uppercase tracking-wider">
                <Users className="w-3 h-3" /> Customers
              </div>
              {data.customers.map((c: any) => (
                <button key={c.id} onClick={() => go('/oc/customers')} className="w-full flex items-center gap-3 px-2 py-2 rounded-lg hover:bg-slate-50 dark:hover:bg-slate-700 text-left">
                  <span className="text-xs font-medium text-slate-700 dark:text-slate-200">{c.name}</span>
                  <span className="text-[10px] text-slate-400 dark:text-slate-500">{c.phone}</span>
                  <span className="text-[10px] text-slate-400 dark:text-slate-500 ml-auto">{c.tier}</span>
                </button>
              ))}
            </div>
          )}

          {data && data.products && data.products.length > 0 && (
            <div className="px-3 py-2 border-t border-slate-100 dark:border-slate-700">
              <div className="flex items-center gap-2 px-2 py-1 text-[10px] font-semibold text-slate-500 dark:text-slate-400 uppercase tracking-wider">
                <Package className="w-3 h-3" /> Products
              </div>
              {data.products.map((p: any) => (
                <button key={p.id} onClick={() => go('/oc/products')} className="w-full flex items-center gap-3 px-2 py-2 rounded-lg hover:bg-slate-50 dark:hover:bg-slate-700 text-left">
                  <span className="text-xs font-medium text-slate-700 dark:text-slate-200">{p.name}</span>
                  <span className="text-[10px] text-slate-400 dark:text-slate-500">{p.sku}</span>
                  <span className="text-[10px] text-slate-400 dark:text-slate-500 ml-auto">{p.category}</span>
                </button>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  )
}
