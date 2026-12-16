import { useState, useEffect, useCallback } from 'react'

export interface BasketItem {
  sku: string
  name: string
  price: number
  currency: string
  qty: number
  category?: string
}

export interface TradingSession {
  step: number
  customerId?: number
  customerName?: string
  customerTier?: string
  customerExternalId?: string
  channel?: string
  storeCode?: string
  boutiqueCode?: string
  currency?: string
  items: BasketItem[]
  createdAt: string
}

const STORAGE_KEY = 'ce:trading:session'

function getInitialSession(): TradingSession {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (parsed && typeof parsed.step === 'number') return parsed
    }
  } catch { /* ignore */ }
  return { step: 0, items: [], createdAt: new Date().toISOString() }
}

export function useTradingSession() {
  const [session, setSession] = useState<TradingSession>(getInitialSession)
  const [hydrated, setHydrated] = useState(false)

  useEffect(() => {
    setHydrated(true)
  }, [])

  useEffect(() => {
    if (hydrated) {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(session))
    }
  }, [session, hydrated])

  const setStep = useCallback((step: number) => {
    setSession(prev => ({ ...prev, step }))
  }, [])

  const setCustomer = useCallback((customer: Partial<TradingSession>) => {
    setSession(prev => ({ ...prev, ...customer, step: Math.max(prev.step, 1) }))
  }, [])

  const addItem = useCallback((item: BasketItem) => {
    setSession(prev => {
      const existing = prev.items.find(i => i.sku === item.sku)
      let items: BasketItem[]
      if (existing) {
        items = prev.items.map(i => i.sku === item.sku ? { ...i, qty: i.qty + item.qty } : i)
      } else {
        items = [...prev.items, item]
      }
      return { ...prev, items, step: Math.max(prev.step, 2) }
    })
  }, [])

  const updateQty = useCallback((sku: string, qty: number) => {
    setSession(prev => {
      const items = qty <= 0
        ? prev.items.filter(i => i.sku !== sku)
        : prev.items.map(i => i.sku === sku ? { ...i, qty } : i)
      return { ...prev, items }
    })
  }, [])

  const removeItem = useCallback((sku: string) => {
    setSession(prev => ({ ...prev, items: prev.items.filter(i => i.sku !== sku) }))
  }, [])

  const setChannelAndStore = useCallback((channel: string, storeCode: string, boutiqueCode: string, currency: string) => {
    setSession(prev => ({ ...prev, channel, storeCode, boutiqueCode, currency, step: Math.max(prev.step, 3) }))
  }, [])

  const clearSession = useCallback(() => {
    const empty: TradingSession = { step: 0, items: [], createdAt: new Date().toISOString() }
    setSession(empty)
    localStorage.removeItem(STORAGE_KEY)
  }, [])

  const totalAmount = session.items.reduce((sum, i) => sum + i.price * i.qty, 0)

  return {
    session,
    hydrated,
    setStep,
    setCustomer,
    addItem,
    updateQty,
    removeItem,
    setChannelAndStore,
    clearSession,
    totalAmount,
    itemCount: session.items.reduce((sum, i) => sum + i.qty, 0),
  }
}
