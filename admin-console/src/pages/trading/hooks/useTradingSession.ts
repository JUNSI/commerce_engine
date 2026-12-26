import { useState, useEffect, useCallback, useRef } from 'react'
import { getUserId } from '@/services/auth'

export interface BasketItem {
  sku: string
  name: string
  price: number
  currency: string
  qty: number
  category?: string
  imageUrl?: string
}

export type PlacementStatus = 'idle' | 'placing' | 'placed' | 'failed' | 'unknown'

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
  placementStatus: PlacementStatus
  idempotencyKey?: string
  orderNo?: string
  errorMessage?: string
  remark?: string
  paymentMethod?: string
  deliveryMethod?: string
  discountAmount: number
  appliedCampaign?: { campaignNo: string; name: string; discountAmount: number } | null
  createdAt: string
  updatedAt: string
}

function generateUUIDv7(): string {
  const timestamp = Date.now()
  const timeHex = timestamp.toString(16).padStart(12, '0')
  const randA = Math.floor(Math.random() * 0x1000).toString(16).padStart(3, '0')
  const variant = (0x8 + Math.floor(Math.random() * 4)).toString(16)
  // Need 15 hex chars so that variant(1) + first3 + remaining12 = full 12-char last segment
  const randB = Array.from({ length: 15 }, () => Math.floor(Math.random() * 16).toString(16)).join('')
  return `${timeHex.slice(0, 8)}-${timeHex.slice(8)}-7${randA}-${variant}${randB.slice(0, 3)}-${randB.slice(3)}`
}

function buildStorageKey(): string {
  const userId = getUserId() || 'anonymous'
  const workspace = localStorage.getItem('current_workspace_id') || 'default'
  const tenant = localStorage.getItem('current_tenant_id') || '_'
  const maison = localStorage.getItem('current_maison_id') || '_'
  const market = localStorage.getItem('current_market_id') || '_'
  const seller = localStorage.getItem('current_seller_id') || '_'
  return `ce:trading:session:${userId}:${workspace}:${tenant}:${maison}:${market}:${seller}`
}

function getInitialSession(): TradingSession {
  try {
    const raw = localStorage.getItem(buildStorageKey())
    if (raw) {
      const parsed = JSON.parse(raw)
      if (parsed && typeof parsed.step === 'number') return parsed
    }
  } catch { /* ignore */ }
  return {
    step: 0,
    items: [],
    placementStatus: 'idle',
    discountAmount: 0,
    createdAt: new Date().toISOString(),
    updatedAt: new Date().toISOString(),
  }
}

export function useTradingSession() {
  // Build key directly from localStorage on every render so that scope
  // changes (tenant, market, maison, seller) are always reflected.
  const storageKey = buildStorageKey()
  const skipNextSaveRef = useRef(false)

  const [session, setSession] = useState<TradingSession>(getInitialSession)
  const [hydrated, setHydrated] = useState(false)

  useEffect(() => {
    setHydrated(true)
  }, [])

  // Reload session when workspace/scope changes so old session
  // from a different workspace is not written into the new one.
  useEffect(() => {
    if (hydrated) {
      skipNextSaveRef.current = true
      const raw = localStorage.getItem(storageKey)
      if (raw) {
        try {
          const parsed = JSON.parse(raw)
          if (parsed && typeof parsed.step === 'number') {
            setSession(parsed)
            return
          }
        } catch { /* ignore */ }
      }
      setSession({
        step: 0,
        items: [],
        placementStatus: 'idle',
        discountAmount: 0,
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
      })
    }
  }, [storageKey, hydrated])

  useEffect(() => {
    if (hydrated && !skipNextSaveRef.current) {
      localStorage.setItem(storageKey, JSON.stringify(session))
    }
    skipNextSaveRef.current = false
  }, [session, hydrated, storageKey])

  const setStep = useCallback((step: number) => {
    setSession(prev => ({ ...prev, step, updatedAt: new Date().toISOString() }))
  }, [])

  const setCustomer = useCallback((customer: Partial<TradingSession>) => {
    setSession(prev => ({
      ...prev,
      ...customer,
      step: Math.max(prev.step, 1),
      updatedAt: new Date().toISOString(),
    }))
  }, [])

  const addItem = useCallback((item: BasketItem) => {
    setSession(prev => {
      const existing = prev.items.find(i => i.sku === item.sku)
      const items = existing
        ? prev.items.map(i => i.sku === item.sku ? { ...i, qty: i.qty + item.qty } : i)
        : [...prev.items, item]
      return {
        ...prev,
        items,
        step: Math.max(prev.step, 2),
        placementStatus: 'idle',
        updatedAt: new Date().toISOString(),
      }
    })
  }, [])

  const updateQty = useCallback((sku: string, qty: number) => {
    setSession(prev => {
      const items = qty <= 0
        ? prev.items.filter(i => i.sku !== sku)
        : prev.items.map(i => i.sku === sku ? { ...i, qty } : i)
      return { ...prev, items, placementStatus: 'idle', updatedAt: new Date().toISOString() }
    })
  }, [])

  const removeItem = useCallback((sku: string) => {
    setSession(prev => ({
      ...prev,
      items: prev.items.filter(i => i.sku !== sku),
      placementStatus: 'idle',
      updatedAt: new Date().toISOString(),
    }))
  }, [])

  const setChannelAndStore = useCallback((channel: string, storeCode: string, boutiqueCode: string, currency: string) => {
    setSession(prev => ({
      ...prev,
      channel,
      storeCode,
      boutiqueCode,
      currency,
      step: Math.max(prev.step, 3),
      updatedAt: new Date().toISOString(),
    }))
  }, [])

  const startPlacement = useCallback(() => {
    // Re-use existing idempotency key for the same command semantic when
    // previous attempt failed or timed out. Only generate a new key for
    // fresh placements.
    const idempotencyKey =
      session.idempotencyKey && session.placementStatus !== 'placed'
        ? session.idempotencyKey
        : generateUUIDv7()
    setSession(prev => ({
      ...prev,
      placementStatus: 'placing',
      idempotencyKey,
      errorMessage: undefined,
      updatedAt: new Date().toISOString(),
    }))
    return idempotencyKey
  }, [session.idempotencyKey, session.placementStatus])

  const setRemark = useCallback((remark: string) => {
    setSession(prev => ({ ...prev, remark, updatedAt: new Date().toISOString() }))
  }, [])

  const setPaymentMethod = useCallback((paymentMethod: string) => {
    setSession(prev => ({ ...prev, paymentMethod, updatedAt: new Date().toISOString() }))
  }, [])

  const setDeliveryMethod = useCallback((deliveryMethod: string) => {
    setSession(prev => ({ ...prev, deliveryMethod, updatedAt: new Date().toISOString() }))
  }, [])

  const setDiscount = useCallback((discountAmount: number, appliedCampaign?: TradingSession['appliedCampaign']) => {
    setSession(prev => ({ ...prev, discountAmount, appliedCampaign, updatedAt: new Date().toISOString() }))
  }, [])

  const clearSession = useCallback(() => {
    const empty: TradingSession = {
      step: 0,
      items: [],
      placementStatus: 'idle',
      discountAmount: 0,
      createdAt: new Date().toISOString(),
      updatedAt: new Date().toISOString(),
    }
    setSession(empty)
    localStorage.removeItem(storageKey)
  }, [storageKey])

  const markPlaced = useCallback((orderNo: string) => {
    setSession(prev => ({
      ...prev,
      placementStatus: 'placed',
      orderNo,
      updatedAt: new Date().toISOString(),
    }))
  }, [])

  const markPlacedAndClear = useCallback((orderNo: string) => {
    // Persist receipt briefly then clear session so old data does not leak
    setSession(prev => ({
      ...prev,
      placementStatus: 'placed',
      orderNo,
      updatedAt: new Date().toISOString(),
    }))
    // Deferred clean-up: keep receipt visible for 3s then reset
    setTimeout(() => {
      clearSession()
    }, 3000)
  }, [clearSession])

  const markFailed = useCallback((errorMessage: string) => {
    setSession(prev => ({
      ...prev,
      placementStatus: 'failed',
      errorMessage,
      updatedAt: new Date().toISOString(),
    }))
  }, [])

  const markUnknown = useCallback((errorMessage?: string) => {
    setSession(prev => ({
      ...prev,
      placementStatus: 'unknown',
      errorMessage,
      updatedAt: new Date().toISOString(),
    }))
  }, [])

  const totalAmount = session.items.reduce((sum, i) => sum + i.price * i.qty, 0) - session.discountAmount

  return {
    session,
    hydrated,
    setStep,
    setCustomer,
    addItem,
    updateQty,
    removeItem,
    setChannelAndStore,
    setRemark,
    setPaymentMethod,
    setDeliveryMethod,
    setDiscount,
    startPlacement,
    markPlaced,
    markPlacedAndClear,
    markFailed,
    markUnknown,
    clearSession,
    totalAmount,
    itemCount: session.items.reduce((sum, i) => sum + i.qty, 0),
  }
}
