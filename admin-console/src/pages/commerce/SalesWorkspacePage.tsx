import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import {
  ShoppingBag,
  ReceiptText,
  RefreshCw,
  CreditCard,
  AlertTriangle,
  ShieldAlert,
  Clock,
  CheckCircle2,
  Info,
  FlaskConical,
  Copy,
  Check,
  UserRound,
  Trash2,
  Link2,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'
import {
  cartApi,
  commerceOrderApi,
  continuityApi,
  isStaleError,
  paymentIntentApi,
  quoteApi,
  referenceApi,
} from '@/services/api'
import { formatDateTime, formatMoney } from '@/utils/format'
import { apiErrorMessage } from '@/utils/errors'

function statusBadgeClass(status: string): string {
  switch (status) {
    case 'ACTIVE':
    case 'SUCCEEDED':
    case 'SUCCESS':
    case 'RECOVERED':
    case 'DRAFT':
    case 'CONFIRMED':
      return 'bg-emerald-100 text-status-success'
    case 'FAILED':
    case 'DECLINED':
    case 'REJECTED':
      return 'bg-rose-100 text-status-error'
    case 'UNKNOWN':
    case 'TIMEOUT':
    case 'PENDING_CONFIRMATION':
    case 'PENDING_REVIEW':
    case 'RISK_UNAVAILABLE':
    case 'PROCESSING':
      return 'bg-amber-100 text-status-warning'
    case 'CONSUMED':
    case 'CANCELLED':
    case 'CLOSED':
      return 'bg-slate-100 text-surface-muted'
    default:
      return 'bg-blue-100 text-status-info'
  }
}

function CopyButton({ value }: { value: string }) {
  const { t } = useTranslation()
  const [copied, setCopied] = useState(false)
  const copy = () => {
    if (!value) return
    void navigator.clipboard?.writeText(value).then(() => {
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1500)
    }).catch(() => undefined)
  }
  return (
    <button
      type="button"
      onClick={copy}
      className="p-1 rounded text-surface-muted hover:bg-slate-100 dark:hover:bg-slate-800"
      aria-label={t('common.copy')}
      title={copied ? t('common.copied') : t('common.copy')}
    >
      {copied ? <Check className="w-3 h-3 text-status-success" /> : <Copy className="w-3 h-3" />}
    </button>
  )
}

function newKey(): string {
  const maybe = (globalThis as any).crypto?.randomUUID?.()
  return maybe || `key-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
}

interface SalesSelection {
  customerId: string
  storeId: string
  channel: string
  sessionId: string
}

interface LineSelection {
  selected: boolean
  qty: number
}

interface ReferenceState {
  seedVersion: string
  source: string
  maison: any
  identities: any[]
  stores: any[]
  products: any[]
  sellingEntities: any[]
  merchants: any[]
}

function scopeHeaders(workspace: any, store: any, customerId: string, sessionId: string): Record<string, string> {
  const headers: Record<string, string> = {
    'X-CE-Tenant-Id': workspace?.tenantId || '',
    'X-CE-Maison-Id': workspace?.maisonId || workspace?.tenantId || '',
    'X-CE-Market-Id': 'cn',
    'X-CE-Selling-Entity-Id': store?.sellingEntityId || '',
  }
  if (customerId && customerId !== '__guest__') {
    headers['X-CE-Customer-Id'] = customerId
  } else if (sessionId) {
    headers['X-CE-Session-Id'] = sessionId
  }
  return headers
}

export default function SalesWorkspacePage() {
  const { t } = useTranslation()
  const { state } = useConsole()
  const workspace = state.currentWorkspace
  const isGroup = workspace?.type === 'group'
  const workspaceKey = workspace?.id || ''
  const generation = state.generation

  const selectionKey = workspaceKey ? `ce:sales:selection:${workspaceKey}` : ''
  const stateKey = workspaceKey ? `ce:sales:state:${workspaceKey}` : ''
  const linesKey = workspaceKey ? `ce:sales:lines:${workspaceKey}` : ''
  const splitKey = workspaceKey ? `ce:sales:split-key:${workspaceKey}` : ''

  const [reference, setReference] = useState<ReferenceState | null>(null)
  const [referenceLoading, setReferenceLoading] = useState(false)
  const [referenceError, setReferenceError] = useState<string | null>(null)
  const [selection, setSelection] = useState<SalesSelection>({
    customerId: '', storeId: '', channel: 'web', sessionId: newKey(),
  })

  const [priceBook, setPriceBook] = useState<any[]>([])
  const [priceError, setPriceError] = useState<string | null>(null)
  const [sku, setSku] = useState('')
  const [quantity, setQuantity] = useState(1)
  const [lineServices, setLineServices] = useState('')

  const [master, setMaster] = useState<any | null>(null)
  const [masterItems, setMasterItems] = useState<any[]>([])
  const [lineSelection, setLineSelection] = useState<Record<string, LineSelection>>({})
  const [links, setLinks] = useState<any[]>([])
  const [checkout, setCheckout] = useState<any | null>(null)
  const [checkoutItems, setCheckoutItems] = useState<any[]>([])
  const [basketBusy, setBasketBusy] = useState(false)
  const [basketError, setBasketError] = useState<string | null>(null)
  const [basketNotice, setBasketNotice] = useState<string | null>(null)

  const [quote, setQuote] = useState<any | null>(null)
  const [quoteLoading, setQuoteLoading] = useState(false)
  const [quoteError, setQuoteError] = useState<string | null>(null)

  const [order, setOrder] = useState<any | null>(null)
  const [orderLoading, setOrderLoading] = useState(false)
  const [orderError, setOrderError] = useState<string | null>(null)
  const [orderNotice, setOrderNotice] = useState<string | null>(null)
  const [savedOrderNo, setSavedOrderNo] = useState<string>('')
  const [orderLookupError, setOrderLookupError] = useState<string | null>(null)

  const [intent, setIntent] = useState<any | null>(null)
  const [intentLoading, setIntentLoading] = useState(false)
  const [intentError, setIntentError] = useState<string | null>(null)

  const [failureType, setFailureType] = useState('TIMEOUT')
  const [continuityDecision, setContinuityDecision] = useState<any | null>(null)
  const [continuityError, setContinuityError] = useState<string | null>(null)
  const [continuityBusy, setContinuityBusy] = useState(false)
  const [pendingRequests, setPendingRequests] = useState<any[]>([])

  const hydratedRef = useRef(false)

  const selectedIdentity = useMemo(
    () => reference?.identities.find((i: any) => i.customerId === selection.customerId) || null,
    [reference, selection.customerId],
  )
  const selectedStore = useMemo(
    () => reference?.stores.find((s: any) => s.id === selection.storeId) || null,
    [reference, selection.storeId],
  )
  const currentHeaders = useMemo(
    () => (workspace ? scopeHeaders(workspace, selectedStore, selection.customerId, selection.sessionId) : {}),
    [workspace, selectedStore, selection.customerId, selection.sessionId],
  )
  const selectedProduct = useMemo(
    () => (reference?.products || priceBook).find((item) => item.sku === sku) || null,
    [reference, priceBook, sku],
  )

  const loadPending = useCallback(async () => {
    if (!workspaceKey) return
    try {
      const rows = await continuityApi.list()
      setPendingRequests(rows || [])
    } catch (err: any) {
      if (!isStaleError(err)) {
        setPendingRequests([])
      }
    }
  }, [workspaceKey])

  const refreshBasket = useCallback(async (masterId: number | string, headers: Record<string, string>) => {
    const [cart, items, linkRows] = await Promise.all([
      cartApi.get(masterId, headers),
      cartApi.items(masterId, headers),
      cartApi.lineLinks(masterId, headers).catch(() => []),
    ])
    setMaster(cart)
    setMasterItems(items || [])
    setLinks(linkRows || [])
    setLineSelection((prev) => {
      const next: Record<string, LineSelection> = {}
      for (const item of items || []) {
        const existing = prev[item.lineId]
        next[item.lineId] = existing
          ? { selected: existing.selected, qty: Math.min(Math.max(existing.qty, 1), item.qty || 1) }
          : { selected: true, qty: item.qty || 1 }
      }
      return next
    })
  }, [])

  const refreshCheckout = useCallback(async (checkoutId: number | string, headers: Record<string, string>) => {
    const [cart, items, linkRows] = await Promise.all([
      cartApi.get(checkoutId, headers),
      cartApi.items(checkoutId, headers),
      cartApi.lineLinks(checkoutId, headers).catch(() => []),
    ])
    setCheckout(cart)
    setCheckoutItems(items || [])
    setLinks((prev) => {
      const merged = new Map<string, any>()
      for (const link of [...(prev || []), ...(linkRows || [])]) {
        merged.set(`${link.masterLineId}:${link.checkoutLineId}`, link)
      }
      return Array.from(merged.values())
    })
  }, [])

  useEffect(() => {
    if (!workspaceKey || isGroup) return
    let cancelled = false
    hydratedRef.current = false
    setReferenceLoading(true)
    setReferenceError(null)
    setBasketError(null)
    setBasketNotice(null)
    setQuoteError(null)
    setOrderError(null)
    setOrderNotice(null)
    setIntentError(null)
    setContinuityError(null)
    setOrderLookupError(null)
    setQuote(null)
    setOrder(null)
    setIntent(null)
    setMaster(null)
    setMasterItems([])
    setCheckout(null)
    setCheckoutItems([])
    setLinks([])
    setContinuityDecision(null)

    const run = async () => {
      try {
        const [refPayload, priceRows] = await Promise.all([
          referenceApi.synthetic(),
          quoteApi.priceBook().catch(() => []),
        ])
        if (cancelled) return
        const maisons: any[] = refPayload?.maisons || []
        const maison = maisons.find((m) => m.tenantId === workspace?.tenantId || m.maisonId === workspace?.maisonId) || maisons[0] || null
        const identities = maison?.identities || []
        const stores = maison?.stores || []
        const products = maison?.products || refPayload?.products || []
        const nextRef: ReferenceState = {
          seedVersion: refPayload?.seedVersion || '',
          source: refPayload?.source || '',
          maison,
          identities,
          stores,
          products,
          sellingEntities: maison?.sellingEntities || [],
          merchants: maison?.merchants || [],
        }
        setReference(nextRef)
        setPriceBook(priceRows || [])
        if (!sku && products.length > 0) setSku(products[0].sku)
        else if (!sku && (priceRows || []).length > 0) setSku(priceRows[0].sku)

        let savedSel: Partial<SalesSelection> = {}
        try { savedSel = JSON.parse(localStorage.getItem(selectionKey) || '{}') } catch { savedSel = {} }
        let customerId = savedSel.customerId || identities[0]?.customerId || '__guest__'
        if (customerId !== '__guest__' && identities.length > 0 && !identities.some((i: any) => i.customerId === customerId)) {
          customerId = identities[0].customerId
        }
        if (customerId !== '__guest__' && identities.length === 0) customerId = '__guest__'
        const persistedSessionId = savedSel.sessionId || newKey()
        let channel = savedSel.channel || 'web'
        const store = stores.find((s: any) => s.id === savedSel.storeId) || stores.find((s: any) => s.channel === channel) || stores[0] || null
        if (store) channel = store.channel || channel
        const nextSel: SalesSelection = {
          customerId,
          storeId: store?.id || '',
          channel,
          sessionId: persistedSessionId,
        }
        setSelection(nextSel)
        localStorage.setItem(selectionKey, JSON.stringify(nextSel))

        const headers = workspace ? scopeHeaders(workspace, store, customerId, persistedSessionId) : {}
        let savedState: any = {}
        try { savedState = JSON.parse(localStorage.getItem(stateKey) || '{}') } catch { savedState = {} }
        const lastOrder = localStorage.getItem(`ce:sales:last-order:${workspaceKey}`) || ''
        const restoredOrderNo = savedState.orderNo || lastOrder || ''
        if (savedState.masterId) {
          try {
            const cart = await cartApi.get(savedState.masterId, headers)
            if (!cancelled) {
              setMaster(cart)
              const items = await cartApi.items(savedState.masterId, headers)
              if (!cancelled) {
                setMasterItems(items || [])
                let savedLines: Record<string, LineSelection> = {}
                try { savedLines = JSON.parse(localStorage.getItem(linesKey) || '{}') } catch { savedLines = {} }
                const nextLines: Record<string, LineSelection> = {}
                for (const item of items || []) {
                  const existing = savedLines[item.lineId]
                  nextLines[item.lineId] = existing
                    ? { selected: existing.selected, qty: Math.min(Math.max(existing.qty, 1), item.qty || 1) }
                    : { selected: true, qty: item.qty || 1 }
                }
                setLineSelection(nextLines)
              }
              try {
                const linkRows = await cartApi.lineLinks(savedState.masterId, headers)
                if (!cancelled) setLinks(linkRows || [])
              } catch { /* non-fatal readback */ }
            }
          } catch (err: any) {
            if (!cancelled && !isStaleError(err)) {
              setBasketNotice(null)
            }
          }
        }
        if (savedState.checkoutId) {
          try {
            const cart = await cartApi.get(savedState.checkoutId, headers)
            if (!cancelled) {
              setCheckout(cart)
              const items = await cartApi.items(savedState.checkoutId, headers)
              if (!cancelled) setCheckoutItems(items || [])
              try {
                const linkRows = await cartApi.lineLinks(savedState.checkoutId, headers)
                if (!cancelled) {
                  setLinks((prev) => {
                    const merged = new Map<string, any>()
                    for (const link of [...(prev || []), ...(linkRows || [])]) {
                      merged.set(`${link.masterLineId}:${link.checkoutLineId}`, link)
                    }
                    return Array.from(merged.values())
                  })
                }
              } catch { /* non-fatal */ }
            }
          } catch { /* stale checkout ignored */ }
        }
        if (savedState.quoteNo) {
          try {
            const restoredQuote = await quoteApi.get(savedState.quoteNo, { headers })
            if (!cancelled) setQuote(restoredQuote)
          } catch { /* expired or missing quote is cleared; basket stays */ }
        }
        if (restoredOrderNo) {
          setSavedOrderNo(restoredOrderNo)
          try {
            const restoredOrder = await commerceOrderApi.get(restoredOrderNo, { headers })
            if (!cancelled) setOrder(restoredOrder)
          } catch { /* order not readable yet */ }
        }
        if (!cancelled) {
          const hadRestored = Boolean(savedState.masterId || savedState.checkoutId || savedState.quoteNo || restoredOrderNo)
          if (hadRestored) setBasketNotice(t('commerce.stateRestored'))
        }
      } catch (err: any) {
        if (!cancelled && !isStaleError(err)) {
          setReferenceError(apiErrorMessage(err, t, 'commerce.referenceFailed'))
          setPriceError(apiErrorMessage(err, t, 'commerce.priceBookFailed'))
        }
      } finally {
        if (!cancelled) {
          setReferenceLoading(false)
          hydratedRef.current = true
        }
      }
    }
    void run()
    void loadPending()
    return () => { cancelled = true }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [workspaceKey, isGroup, generation])

  useEffect(() => {
    if (!workspaceKey || (!selection.customerId && !selection.storeId)) return
    localStorage.setItem(selectionKey, JSON.stringify(selection))
  }, [workspaceKey, selectionKey, selection])

  useEffect(() => {
    if (!workspaceKey || !hydratedRef.current) return
    localStorage.setItem(linesKey, JSON.stringify(lineSelection))
  }, [workspaceKey, linesKey, lineSelection])

  useEffect(() => {
    if (!workspaceKey || !hydratedRef.current) return
    localStorage.setItem(stateKey, JSON.stringify({
      masterId: master?.id || null,
      checkoutId: checkout?.id || null,
      quoteNo: quote?.quoteNo || null,
      orderNo: order?.orderNo || savedOrderNo || null,
    }))
  }, [workspaceKey, stateKey, master, checkout, quote, order, savedOrderNo])

  const lookupOrder = useCallback(async (orderNo: string, headers?: Record<string, string>) => {
    if (!orderNo) return
    setOrderLoading(true)
    setOrderLookupError(null)
    try {
      const found = await commerceOrderApi.get(orderNo, { headers: headers || currentHeaders })
      setOrder(found)
      setSavedOrderNo(found.orderNo || orderNo)
      localStorage.setItem(`ce:sales:last-order:${workspaceKey}`, found.orderNo || orderNo)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setOrderLookupError(apiErrorMessage(err, t, 'commerce.orderLookupFailed'))
      }
    } finally {
      setOrderLoading(false)
    }
  }, [t, currentHeaders, workspaceKey])

  const handleChannelChange = (channel: string) => {
    const store = reference?.stores.find((s: any) => s.channel === channel) || selectedStore
    setSelection((prev) => ({ ...prev, channel, storeId: store?.id || prev.storeId }))
  }

  const handleCreateBasket = async () => {
    if (!reference) return
    if (!selectedStore) {
      setBasketError(t('commerce.selectStore'))
      return
    }
    setBasketBusy(true)
    setBasketError(null)
    setBasketNotice(null)
    try {
      const guest = selection.customerId === '__guest__'
      const created = await cartApi.create({
        type: 'OnlineSales',
        channel: selection.channel,
        currency: 'CNY',
        store: selectedStore.code || selectedStore.id,
        boutiqueCode: selectedStore.code,
        customerId: guest ? null : selection.customerId,
      }, currentHeaders, newKey())
      setMaster(created)
      setMasterItems([])
      setLineSelection({})
      setLinks([])
      setCheckout(null)
      setCheckoutItems([])
      setQuote(null)
      setOrder(null)
      setOrderNotice(null)
      setIntent(null)
      localStorage.removeItem(stateKey)
      localStorage.removeItem(splitKey)
      setBasketNotice(t('commerce.basketCreated'))
    } catch (err: any) {
      if (!isStaleError(err)) setBasketError(apiErrorMessage(err, t, 'commerce.basketFailed'))
    } finally {
      setBasketBusy(false)
    }
  }

  const handleAddLine = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!master || !sku) return
    const product = selectedProduct
    setBasketBusy(true)
    setBasketError(null)
    setBasketNotice(null)
    try {
      const action: Record<string, any> = {
        action: 'addLineItem',
        skuId: sku,
        qty: quantity,
        unitPriceAmount: product?.unitPrice != null ? String(product.unitPrice) : undefined,
        unitPriceCurrency: product?.currency || 'CNY',
      }
      if (lineServices.trim()) action.lineServices = lineServices.trim()
      await cartApi.update(master.id, master.version ?? 0, [action], currentHeaders)
      await refreshBasket(master.id, currentHeaders)
      setBasketNotice(t('commerce.lineAdded'))
    } catch (err: any) {
      if (!isStaleError(err)) setBasketError(apiErrorMessage(err, t, 'commerce.basketFailed'))
    } finally {
      setBasketBusy(false)
    }
  }

  const handleUpdateLineQty = async (line: any, nextQty: number) => {
    if (!master) return
    const qty = Math.max(0, Math.floor(nextQty || 0))
    setBasketBusy(true)
    setBasketError(null)
    setBasketNotice(null)
    try {
      if (qty <= 0) {
        await cartApi.removeItem(master.cartNo, line.lineId, currentHeaders)
        setBasketNotice(t('commerce.lineRemoved'))
      } else {
        await cartApi.updateItem(master.cartNo, line.lineId, qty, currentHeaders)
        setBasketNotice(t('commerce.lineUpdated'))
      }
      await refreshBasket(master.id, currentHeaders)
    } catch (err: any) {
      if (!isStaleError(err)) setBasketError(apiErrorMessage(err, t, 'commerce.basketFailed'))
    } finally {
      setBasketBusy(false)
    }
  }

  const handleRemoveLine = async (line: any) => {
    if (!master) return
    setBasketBusy(true)
    setBasketError(null)
    try {
      await cartApi.removeItem(master.cartNo, line.lineId, currentHeaders)
      await refreshBasket(master.id, currentHeaders)
      setBasketNotice(t('commerce.lineRemoved'))
    } catch (err: any) {
      if (!isStaleError(err)) setBasketError(apiErrorMessage(err, t, 'commerce.basketFailed'))
    } finally {
      setBasketBusy(false)
    }
  }

  const handleSplitCheckout = async () => {
    if (!master) return
    const lines = masterItems
      .filter((line) => lineSelection[line.lineId]?.selected)
      .map((line) => ({
        lineId: line.lineId,
        quantity: Math.min(Math.max(1, lineSelection[line.lineId]?.qty || 1), line.qty || 1),
        version: line.version,
      }))
    if (lines.length === 0) {
      setBasketError(t('commerce.selectAtLeastOneLine'))
      return
    }
    setBasketBusy(true)
    setBasketError(null)
    setBasketNotice(null)
    try {
      let key = localStorage.getItem(splitKey)
      if (!key) {
        key = newKey()
        localStorage.setItem(splitKey, key)
      }
      const createdCheckout = await cartApi.splitCheckout(master.id, lines, currentHeaders, key)
      localStorage.removeItem(splitKey)
      await refreshBasket(master.id, currentHeaders)
      await refreshCheckout(createdCheckout.id, currentHeaders)
      setCheckout(createdCheckout)
      setQuote(null)
      setOrder(null)
      setOrderNotice(null)
      setIntent(null)
      setBasketNotice(t('commerce.splitSuccess') + ': ' + createdCheckout.cartNo)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setBasketError(apiErrorMessage(err, t, 'commerce.splitFailed'))
        await refreshBasket(master.id, currentHeaders).catch(() => undefined)
      }
    } finally {
      setBasketBusy(false)
    }
  }

  const handleCreateQuote = async (e?: React.FormEvent) => {
    if (e) e.preventDefault()
    if (!checkout || !master) {
      setQuoteError(t('commerce.basketRequired'))
      return
    }
    setQuoteLoading(true)
    setQuoteError(null)
    setOrderError(null)
    setOrderNotice(null)
    setIntent(null)
    setIntentError(null)
    try {
      const guest = selection.customerId === '__guest__'
      const created = await quoteApi.create({
        channel: selection.channel,
        customerTier: selectedIdentity?.tier || 'standard',
        currency: 'CNY',
        customerId: guest ? null : selection.customerId,
        storeCode: selectedStore?.code || selectedStore?.id,
        boutiqueCode: selectedStore?.code,
        cartId: master.cartNo,
        checkoutCartId: checkout.cartNo,
        ...(selectedIdentity ? {} : { checkoutLineIds: checkoutItems.map((line) => line.lineId) }),
      }, { headers: currentHeaders })
      setQuote(created)
      setOrder(null)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setQuoteError(apiErrorMessage(err, t, 'commerce.quoteFailed'))
      }
    } finally {
      setQuoteLoading(false)
    }
  }

  const handleCreateQuoteAfterOrder = async () => {
    if (!quote?.quoteNo) return
    try {
      const refreshed = await quoteApi.get(quote.quoteNo, { headers: currentHeaders })
      setQuote(refreshed)
    } catch { /* keep last known quote view */ }
  }

  const handleCreateOrder = async () => {
    if (!quote) return
    setOrderLoading(true)
    setOrderError(null)
    setOrderNotice(null)
    try {
      const keyStore = `ce:sales:order-key:${workspaceKey}:${quote.quoteNo}`
      const idempotencyKey = localStorage.getItem(keyStore) || `ord-${quote.quoteNo}`
      localStorage.setItem(keyStore, idempotencyKey)
      const payload = {
        quoteId: quote.quoteNo,
        channel: quote.channel,
        storeCode: quote.storeCode,
        currency: quote.currency,
        customerId: quote.customerId,
        cartId: quote.cartId || master?.cartNo,
        checkoutCartId: quote.checkoutCartId || checkout?.cartNo,
        totalAmount: quote.totalAmount,
        items: (quote.lines || []).map((line: any) => ({
          sku: line.sku,
          quantity: line.quantity,
          price: line.unitPrice,
        })),
      }
      const created = await commerceOrderApi.create(payload, idempotencyKey, { headers: currentHeaders })
      const enriched = {
        ...created,
        quoteNo: quote.quoteNo,
        cartId: quote.cartId || master?.cartNo,
        checkoutCartId: quote.checkoutCartId || checkout?.cartNo,
        items: (quote.lines || []).map((line: any) => ({
          sku: line.sku,
          quantity: line.quantity,
          unitPrice: line.unitPrice,
          lineTotal: line.lineTotal,
          currency: line.currency,
        })),
      }
      setOrder(enriched)
      setSavedOrderNo(created.orderNo || '')
      localStorage.setItem(`ce:sales:last-order:${workspaceKey}`, created.orderNo || '')
      if (created.status === 'PENDING_REVIEW' || created.status === 'RISK_UNAVAILABLE') {
        setOrderNotice(t('commerce.orderRiskPending'))
      }
      try {
        const full = await commerceOrderApi.get(created.orderNo, { headers: currentHeaders })
        setOrder({ ...enriched, ...full })
      } catch { /* readback is optional right after create */ }
      await handleCreateQuoteAfterOrder()
    } catch (err: any) {
      if (isStaleError(err)) return
      const data = err?.response?.data
      if (data?.orderNo) {
        setOrder({
          ...data,
          quoteNo: quote.quoteNo,
          cartId: quote.cartId || master?.cartNo,
          checkoutCartId: quote.checkoutCartId || checkout?.cartNo,
          totalAmount: data.totalAmount ?? quote.totalAmount,
          currency: data.currency ?? quote.currency,
          items: (quote.lines || []).map((line: any) => ({
            sku: line.sku, quantity: line.quantity, unitPrice: line.unitPrice,
            lineTotal: line.lineTotal, currency: line.currency,
          })),
        })
        setSavedOrderNo(data.orderNo)
        localStorage.setItem(`ce:sales:last-order:${workspaceKey}`, data.orderNo)
        setOrderNotice(data.status === 'REJECTED' ? t('commerce.orderRejected') : t('commerce.orderRiskPending'))
      } else {
        setOrderError(apiErrorMessage(err, t, 'commerce.orderFailed'))
      }
    } finally {
      setOrderLoading(false)
    }
  }

  const handleCreateIntent = async () => {
    if ((!quote && !order) || ['REJECTED', 'PENDING_REVIEW', 'RISK_UNAVAILABLE'].includes(String(order?.status || ''))) return
    setIntentLoading(true)
    setIntentError(null)
    try {
      const created = await paymentIntentApi.create({
        quoteNo: quote?.quoteNo,
        orderNo: order?.orderNo,
        amount: order?.totalAmount ?? quote?.totalAmount,
        currency: order?.currency ?? quote?.currency,
        channel: quote?.channel || selection.channel,
        paymentMethod: 'ALIPAY',
        policyReleaseId: order?.policyReleaseId ?? quote?.policyReleaseId,
        policyVersion: order?.policyVersion ?? quote?.policyVersion,
      }, `pint-${quote?.quoteNo || order?.orderNo || 'draft'}`)
      setIntent(created)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setIntentError(apiErrorMessage(err, t, 'commerce.intentFailed'))
      }
    } finally {
      setIntentLoading(false)
    }
  }

  const handleAttempt = async (simulateResult: string) => {
    if (!intent?.intentNo) return
    setIntentLoading(true)
    setIntentError(null)
    try {
      const updated = await paymentIntentApi.attempt(
        intent.intentNo,
        { provider: 'alipay', simulateResult },
        `att-${intent.intentNo}-${simulateResult}-${intent.attemptCount || 0}`,
      )
      setIntent(updated)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setIntentError(apiErrorMessage(err, t, 'commerce.attemptFailed'))
      }
    } finally {
      setIntentLoading(false)
    }
  }

  const handleQueryIntent = async (queryResult?: string) => {
    if (!intent?.intentNo) return
    setIntentLoading(true)
    setIntentError(null)
    try {
      const updated = await paymentIntentApi.query(intent.intentNo, queryResult ? { queryResult } : {})
      setIntent(updated)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setIntentError(apiErrorMessage(err, t, 'commerce.queryFailed'))
      }
    } finally {
      setIntentLoading(false)
    }
  }

  const handleEvaluateContinuity = async () => {
    setContinuityBusy(true)
    setContinuityError(null)
    try {
      const decision = await continuityApi.evaluate({
        failureType,
        quoteNo: quote?.quoteNo || order?.quoteNo,
        orderNo: order?.orderNo,
      })
      setContinuityDecision(decision)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setContinuityError(apiErrorMessage(err, t, 'commerce.continuityFailed'))
      }
    } finally {
      setContinuityBusy(false)
    }
  }

  const handleCreatePending = async () => {
    setContinuityBusy(true)
    setContinuityError(null)
    try {
      const created = await continuityApi.create({
        failureType,
        quoteNo: quote?.quoteNo || order?.quoteNo,
        orderNo: order?.orderNo,
        message: continuityDecision?.message,
      }, `pnd-${quote?.quoteNo || order?.orderNo || sku}-${failureType}`)
      setContinuityDecision(created.decision || continuityDecision)
      await loadPending()
    } catch (err: any) {
      if (!isStaleError(err)) {
        setContinuityError(apiErrorMessage(err, t, 'commerce.pendingFailed'))
      }
    } finally {
      setContinuityBusy(false)
    }
  }

  const handleResolvePending = async (requestNo: string) => {
    setContinuityBusy(true)
    try {
      await continuityApi.resolve(requestNo, 'RECOVERED')
      await loadPending()
    } catch (err: any) {
      if (!isStaleError(err)) {
        setContinuityError(apiErrorMessage(err, t, 'commerce.pendingFailed'))
      }
    } finally {
      setContinuityBusy(false)
    }
  }

  const statusLabel = (code: string, keyPrefix: string) => {
    const key = `${keyPrefix}.${code}`
    const translated = t(key)
    return translated === key ? code : translated
  }

  const actionLabel = (action: string) => t(`trace.actions.${action}`, { defaultValue: action })

  if (!workspace) {
    return <p className="text-sm text-surface-muted">{t('common.loading')}</p>
  }

  if (isGroup) {
    return (
      <div className="space-y-4">
        <h1 className="text-xl font-semibold text-surface-ink dark:text-slate-100">{t('commerce.title')}</h1>
        <div className="rounded-xl border border-amber-200 bg-amber-50 p-5 text-sm text-status-warning flex gap-2">
          <AlertTriangle className="w-5 h-5 flex-shrink-0" />
          <span>{t('commerce.groupRestricted')}</span>
        </div>
      </div>
    )
  }

  const storeOptions = reference?.stores || []
  const productOptions = reference?.products?.length ? reference.products : priceBook
  const selectedMerchant = reference?.merchants?.[0] || null
  const lineLinksForDisplay = links || []
  const canQuote = Boolean(master && checkout)
  const canCreateIntent = Boolean((quote || order) && !['REJECTED', 'PENDING_REVIEW', 'RISK_UNAVAILABLE'].includes(String(order?.status || '')))

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-semibold text-surface-ink dark:text-slate-100">{t('commerce.title')}</h1>
        <p className="text-sm text-surface-muted mt-1">{workspace.name} · {t('commerce.subtitle')}</p>
        {reference && (
          <p className="text-xs text-surface-muted mt-1 font-mono">
            {t('commerce.seedVersion')}: {reference.seedVersion} · {t('commerce.source')}: {reference.source} · {t('commerce.priceAuthority')}: {selectedProduct?.priceSource || selectedProduct?.source || '-'} / {selectedProduct?.priceVersion || '-'}
          </p>
        )}
      </div>

      <section data-testid="basket-section" className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-4">
        <div className="flex items-center gap-2">
          <span className="w-6 h-6 rounded-full bg-primary-600 text-white text-[11px] font-semibold flex items-center justify-center">1</span>
          <UserRound className="w-4 h-4 text-primary-600" />
          <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('commerce.basketSection')}</h2>
        </div>
        <p className="text-xs text-surface-muted">{t('commerce.basketHint')}</p>
        {referenceError && (
          <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-status-error">{referenceError}</div>
        )}
        {referenceLoading && <p className="text-xs text-surface-muted">{t('common.loading')}</p>}
        {reference && (
          <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-5 gap-3 items-end">
            <div>
              <label htmlFor="sales-customer" className="block text-xs text-surface-muted mb-1">{t('commerce.customer')}</label>
              <select
                id="sales-customer"
                value={selection.customerId}
                onChange={(e) => setSelection((prev) => ({ ...prev, customerId: e.target.value }))}
                disabled={Boolean(master)}
                className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200 disabled:opacity-60"
              >
                {reference.identities.map((identity) => (
                  <option key={identity.customerId} value={identity.customerId}>
                    {identity.displayName} · {identity.type} · {identity.customerId}
                  </option>
                ))}
                <option value="__guest__">{t('commerce.guestCustomer')}</option>
              </select>
            </div>
            <div>
              <label htmlFor="sales-channel" className="block text-xs text-surface-muted mb-1">{t('commerce.channel')}</label>
              <select
                id="sales-channel"
                value={selection.channel}
                onChange={(e) => handleChannelChange(e.target.value)}
                disabled={Boolean(master)}
                className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200 disabled:opacity-60"
              >
                <option value="web">{t('policy.channels.web')}</option>
                <option value="crc">{t('policy.channels.crc')}</option>
                <option value="retail">{t('policy.channels.retail')}</option>
              </select>
            </div>
            <div>
              <label htmlFor="sales-store" className="block text-xs text-surface-muted mb-1">{t('commerce.store')}</label>
              <select
                id="sales-store"
                value={selection.storeId}
                onChange={(e) => setSelection((prev) => ({ ...prev, storeId: e.target.value }))}
                disabled={Boolean(master)}
                className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200 disabled:opacity-60"
              >
                {storeOptions.filter((s) => s.channel === selection.channel).map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.name} · {s.code} · {s.id}
                  </option>
                ))}
                {storeOptions.filter((s) => s.channel === selection.channel).length === 0 && (
                  <option value="">{t('common.noData')}</option>
                )}
              </select>
            </div>
            <div>
              <label htmlFor="sales-sku" className="block text-xs text-surface-muted mb-1">{t('commerce.product')}</label>
              <select
                id="sales-sku"
                value={sku}
                onChange={(e) => setSku(e.target.value)}
                className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
              >
                {productOptions.length === 0 && <option value="">{t('common.noData')}</option>}
                {productOptions.map((item: any) => (
                  <option key={item.sku} value={item.sku}>
                    {item.sku} · {item.productName || item.name} · {formatMoney(item.unitPrice, item.currency)}
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label htmlFor="sales-qty" className="block text-xs text-surface-muted mb-1">{t('commerce.quantity')}</label>
              <input
                id="sales-qty"
                type="number"
                min={1}
                value={quantity}
                onChange={(e) => setQuantity(Math.max(1, parseInt(e.target.value) || 1))}
                className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
              />
            </div>
            <div className="xl:col-span-2">
              <label htmlFor="sales-line-services" className="block text-xs text-surface-muted mb-1">{t('commerce.lineServices')}</label>
              <input
                id="sales-line-services"
                type="text"
                value={lineServices}
                onChange={(e) => setLineServices(e.target.value)}
                placeholder="GIFT_WRAP"
                className="w-full rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
              />
            </div>
            <div className="xl:col-span-3 flex flex-wrap gap-2 items-center">
              <button
                type="button"
                id="sales-create-basket"
                onClick={() => void handleCreateBasket()}
                disabled={basketBusy || !selectedStore}
                className="px-3 py-2 rounded-lg bg-primary-600 text-white text-xs font-medium hover:bg-primary-700 disabled:opacity-50"
              >
                {basketBusy ? t('common.processing') : t('commerce.createBasket')}
              </button>
              <button
                type="button"
                id="sales-add-line"
                onClick={(e) => void handleAddLine(e)}
                disabled={basketBusy || !master || !sku}
                className="px-3 py-2 rounded-lg border border-surface-border text-xs font-medium text-surface-ink dark:text-slate-200 disabled:opacity-50"
              >
                {t('commerce.addToBasket')}
              </button>
              {selectedMerchant && (
                <span className="text-xs text-surface-muted">
                  {t('commerce.merchant')}: {selectedMerchant.id} · {t('integration.simulated')}
                </span>
              )}
            </div>
          </div>
        )}
        {basketError && (
          <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-status-error">{basketError}</div>
        )}
        {basketNotice && (
          <div className="rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2 text-xs text-status-success flex items-center gap-1.5">
            <CheckCircle2 className="w-3.5 h-3.5" /> {basketNotice}
          </div>
        )}
        {master && (
          <div className="space-y-3 text-xs" data-testid="basket-detail">
            <div className="flex flex-wrap items-center gap-3 rounded-lg border border-surface-border bg-surface-page dark:bg-slate-800 p-3">
              <span className="font-medium">{t('commerce.basketId')}:</span>
              <span data-testid="basket-id" className="font-mono font-semibold text-surface-ink dark:text-slate-100">{master.cartNo}</span>
              <CopyButton value={master.cartNo || ''} />
              <span className="text-surface-muted">{t('commerce.status')}: {master.cartStatus}</span>
              <span className="text-surface-muted">{t('commerce.store')}: {master.store || selectedStore?.name || '-'}</span>
              <span className="text-surface-muted">{t('commerce.sellingEntity')}: {selectedStore?.sellingEntityId || '-'}</span>
            </div>
            {masterItems.length > 0 ? (
              <div className="overflow-x-auto">
                <table className="w-full text-xs bg-white dark:bg-slate-900 rounded-lg border border-surface-border overflow-hidden">
                  <thead className="bg-surface-page dark:bg-slate-800">
                    <tr>
                      <th className="px-2 py-2 text-left">{t('commerce.selectLine')}</th>
                      <th className="px-2 py-2 text-left">Line ID</th>
                      <th className="px-2 py-2 text-left">{t('commerce.sku')}</th>
                      <th className="px-2 py-2 text-right">{t('commerce.quantity')}</th>
                      <th className="px-2 py-2 text-right">{t('commerce.checkoutQty')}</th>
                      <th className="px-2 py-2 text-right">{t('commerce.unitPrice')}</th>
                      <th className="px-2 py-2 text-left">VAS</th>
                      <th className="px-2 py-2 text-left">{t('commerce.checkoutLine')}</th>
                      <th className="px-2 py-2 text-right" />
                    </tr>
                  </thead>
                  <tbody>
                    {masterItems.map((line) => {
                      const sel = lineSelection[line.lineId] || { selected: false, qty: line.qty }
                      return (
                        <tr key={line.lineId} className="border-t border-surface-border" data-testid={`basket-line-${line.lineId}`}>
                          <td className="px-2 py-1.5">
                            <input
                              type="checkbox"
                              aria-label={`select ${line.lineId}`}
                              checked={Boolean(sel.selected)}
                              onChange={(e) => setLineSelection((prev) => ({
                                ...prev,
                                [line.lineId]: { selected: e.target.checked, qty: prev[line.lineId]?.qty || line.qty || 1 },
                              }))}
                            />
                          </td>
                          <td className="px-2 py-1.5 font-mono">{line.lineId}</td>
                          <td className="px-2 py-1.5 font-mono">{line.skuId}</td>
                          <td className="px-2 py-1.5 text-right tabular-nums">{line.qty}</td>
                          <td className="px-2 py-1.5 text-right">
                            <input
                              type="number"
                              min={1}
                              max={line.qty}
                              aria-label={`checkout qty ${line.lineId}`}
                              value={sel.qty}
                              onChange={(e) => {
                                const value = Math.min(Math.max(1, parseInt(e.target.value) || 1), line.qty || 1)
                                setLineSelection((prev) => ({
                                  ...prev,
                                  [line.lineId]: { selected: prev[line.lineId]?.selected ?? true, qty: value },
                                }))
                              }}
                              className="w-16 rounded border border-surface-border bg-white dark:bg-slate-800 px-1.5 py-1 text-right"
                            />
                            <button
                              type="button"
                              aria-label={`update qty ${line.lineId}`}
                              onClick={() => void handleUpdateLineQty(line, sel.qty)}
                              disabled={basketBusy}
                              className="ml-1 px-1.5 py-1 rounded border border-surface-border disabled:opacity-50"
                            >{t('common.confirm')}</button>
                          </td>
                          <td className="px-2 py-1.5 text-right tabular-nums">{formatMoney(line.unitPriceAmount, line.unitPriceCurrency || 'CNY')}</td>
                          <td className="px-2 py-1.5">{line.vasServices || '-'}</td>
                          <td className="px-2 py-1.5 font-mono">{line.checkoutCartLineId || '-'}</td>
                          <td className="px-2 py-1.5 text-right">
                            <button
                              type="button"
                              aria-label={`remove ${line.lineId}`}
                              onClick={() => void handleRemoveLine(line)}
                              disabled={basketBusy}
                              className="p-1 text-status-error disabled:opacity-50"
                            ><Trash2 className="w-3.5 h-3.5" /></button>
                          </td>
                        </tr>
                      )
                    })}
                  </tbody>
                </table>
              </div>
            ) : (
              <p className="text-xs text-surface-muted">{t('commerce.noBasket')}</p>
            )}
            <div className="flex flex-wrap items-center gap-2">
              <button
                type="button"
                data-testid="split-checkout-button"
                onClick={() => void handleSplitCheckout()}
                disabled={basketBusy || masterItems.length === 0}
                className="px-3 py-2 rounded-lg bg-primary-600 text-white text-xs font-medium hover:bg-primary-700 disabled:opacity-50"
              >
                {basketBusy ? t('common.processing') : t('commerce.splitCheckout')}
              </button>
              <span className="text-surface-muted">{t('commerce.splitHint')}</span>
            </div>
          </div>
        )}
        {checkout && (
          <div className="space-y-3 text-xs rounded-lg border border-emerald-200 bg-emerald-50 p-3" data-testid="checkout-detail">
            <div className="flex flex-wrap items-center gap-3">
              <span className="font-medium">{t('commerce.checkoutId')}:</span>
              <span data-testid="checkout-id" className="font-mono font-semibold text-surface-ink dark:text-slate-100">{checkout.cartNo}</span>
              <CopyButton value={checkout.cartNo || ''} />
              <span className="text-surface-muted">{t('commerce.total')}: {formatMoney(checkout.totalAmount || '0', checkout.currency || 'CNY')}</span>
              <span className="text-surface-muted">{t('commerce.basketReference')}: {checkout.masterCartId || master?.cartNo || '-'}</span>
            </div>
            <div>
              <div className="font-medium text-surface-muted mb-1">{t('commerce.checkoutLines')} ({checkoutItems.length})</div>
              <div className="flex flex-wrap gap-2">
                {checkoutItems.map((line) => (
                  <span key={line.lineId} className="px-2 py-1 rounded bg-white border border-emerald-200 font-mono">
                    {line.skuId} × {line.qty} · {line.lineId} · {t('commerce.masterLine')}: {line.masterCartLineId || '-'}
                  </span>
                ))}
              </div>
            </div>
            {lineLinksForDisplay.length > 0 && (
              <div>
                <div className="font-medium text-surface-muted mb-1 flex items-center gap-1"><Link2 className="w-3 h-3" /> {t('commerce.lineLinks')}</div>
                <div className="overflow-x-auto">
                  <table className="w-full text-xs bg-white dark:bg-slate-900 rounded border border-surface-border overflow-hidden" data-testid="line-links-table">
                    <thead className="bg-surface-page dark:bg-slate-800">
                      <tr>
                        <th className="px-2 py-1.5 text-left">{t('commerce.masterLine')}</th>
                        <th className="px-2 py-1.5 text-left">{t('commerce.checkoutLine')}</th>
                        <th className="px-2 py-1.5 text-right">{t('commerce.quantity')}</th>
                      </tr>
                    </thead>
                    <tbody>
                      {lineLinksForDisplay.map((link, idx) => (
                        <tr key={`${link.masterLineId}-${link.checkoutLineId}-${idx}`} className="border-t border-surface-border">
                          <td className="px-2 py-1.5 font-mono">{link.masterLineId}</td>
                          <td className="px-2 py-1.5 font-mono">{link.checkoutLineId}</td>
                          <td className="px-2 py-1.5 text-right tabular-nums">{link.qty}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            )}
          </div>
        )}
      </section>

      <section className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-4">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <span className="w-6 h-6 rounded-full bg-primary-600 text-white text-[11px] font-semibold flex items-center justify-center">2</span>
            <ShoppingBag className="w-4 h-4 text-primary-600" />
            <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('commerce.quoteSection')}</h2>
          </div>
          {selectedProduct && (
            <span className="text-xs text-surface-muted">{t('commerce.priceSource')}: {selectedProduct.priceSource || selectedProduct.source || '-'}{selectedProduct.priceVersion ? ` · ${selectedProduct.priceVersion}` : ''}</span>
          )}
        </div>
        {priceError && (
          <div role="alert" className="flex items-center justify-between gap-2 text-xs text-status-error">
            <span>{priceError}</span>
            <button onClick={() => setPriceError(null)} className="underline">{t('common.retry')}</button>
          </div>
        )}
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={(e) => void handleCreateQuote(e)}
            disabled={quoteLoading || !canQuote}
            className="px-4 py-2 rounded-lg bg-primary-600 text-white text-sm font-medium hover:bg-primary-700 disabled:opacity-50"
          >
            {quoteLoading ? t('common.processing') : t('commerce.createQuote')}
          </button>
          {quote && (
            <button
              type="button"
              onClick={() => void handleCreateQuote()}
              disabled={quoteLoading || !canQuote}
              className="px-3 py-2 rounded-lg border border-surface-border text-xs font-medium disabled:opacity-50"
            >{t('commerce.requote')}</button>
          )}
          {!canQuote && <span className="text-xs text-surface-muted">{t('commerce.basketRequired')}</span>}
        </div>
        {quoteError && (
          <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-status-error">{quoteError}</div>
        )}
        {quote && (
          <div className="rounded-lg border border-surface-border bg-surface-page dark:bg-slate-800 p-4 space-y-3 text-xs" data-testid="quote-result">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-mono font-semibold text-surface-ink dark:text-slate-100">{quote.quoteNo}</span>
              <CopyButton value={quote.quoteNo} />
              <span className={`px-2 py-0.5 rounded-full font-medium ${statusBadgeClass(quote.status)}`}>
                {statusLabel(quote.status, 'commerce.quoteStatuses')}
              </span>
              <span className="text-surface-muted">{t('commerce.expiresAt')}: {formatDateTime(quote.expiresAt)}</span>
              <span className="text-surface-muted">{t('commerce.policyRelease')}: {quote.policyReleaseId || '-'}</span>
              <span className="text-surface-muted">{t('commerce.basketId')}: <span className="font-mono">{quote.cartId || master?.cartNo || '-'}</span></span>
              <span className="text-surface-muted">{t('commerce.checkoutId')}: <span className="font-mono">{quote.checkoutCartId || checkout?.cartNo || '-'}</span></span>
              <span className="text-surface-muted">{t('commerce.priceSource')}: {quote.priceSource || quote.source || '-'}{quote.priceSourceVersion ? ` · ${quote.priceSourceVersion}` : ''} {quote.roundingMode || ''}</span>
              <button
                type="button"
                onClick={() => quote?.quoteNo && void quoteApi.get(quote.quoteNo, { headers: currentHeaders }).then(setQuote).catch(() => undefined)}
                className="inline-flex items-center gap-1 underline text-surface-muted"
              ><RefreshCw className="w-3 h-3" /> {t('commerce.requeryQuote')}</button>
            </div>
            <table className="w-full text-xs bg-white dark:bg-slate-900 rounded-lg border border-surface-border overflow-hidden">
              <thead className="bg-surface-page dark:bg-slate-800">
                <tr>
                  <th className="px-3 py-2 text-left">{t('commerce.sku')}</th>
                  <th className="px-3 py-2 text-left">{t('commerce.product')}</th>
                  <th className="px-3 py-2 text-left">{t('commerce.checkoutLine')}</th>
                  <th className="px-3 py-2 text-right">{t('commerce.quantity')}</th>
                  <th className="px-3 py-2 text-right">{t('commerce.unitPrice')}</th>
                  <th className="px-3 py-2 text-right">{t('commerce.lineTotal')}</th>
                </tr>
              </thead>
              <tbody>
                {(quote.lines || []).map((line: any) => (
                  <tr key={line.lineId} className="border-t border-surface-border">
                    <td className="px-3 py-2 font-mono">{line.sku}</td>
                    <td className="px-3 py-2">{line.productName}</td>
                    <td className="px-3 py-2 font-mono">{line.checkoutLineId || '-'}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{line.quantity}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatMoney(line.unitPrice, line.currency)}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatMoney(line.lineTotal, line.currency)}</td>
                  </tr>
                ))}
              </tbody>
              <tfoot>
                <tr className="border-t border-surface-border font-semibold">
                  <td className="px-3 py-2" colSpan={5}>{t('commerce.total')}</td>
                  <td className="px-3 py-2 text-right tabular-nums">{formatMoney(quote.totalAmount, quote.currency)}</td>
                </tr>
              </tfoot>
            </table>
            <div className="flex flex-wrap items-center gap-2 pt-1">
              <button
                type="button"
                onClick={() => void handleCreateOrder()}
                disabled={orderLoading || quote.status !== 'ACTIVE'}
                className="px-3 py-1.5 rounded-lg bg-primary-600 text-white font-medium hover:bg-primary-700 disabled:opacity-50"
              >
                {orderLoading ? t('common.processing') : t('commerce.createOrder')}
              </button>
              <span className="text-surface-muted">
                {t('commerce.idempotencyKey')}: <span className="font-mono">ord-{quote.quoteNo}</span>
              </span>
            </div>
            {orderError && (
              <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-status-error">
                <span>{orderError}</span>{' '}
                <button type="button" onClick={() => void handleCreateOrder()} className="underline">{t('common.retry')}</button>
              </div>
            )}
            {quote.status !== 'ACTIVE' && (
              <div className="text-surface-muted flex items-center gap-1.5">
                <Info className="w-3.5 h-3.5" /> {t('commerce.quoteConsumedHint')}
              </div>
            )}
          </div>
        )}

        {order && (
          <div className="rounded-lg border border-emerald-200 bg-emerald-50 p-4 text-xs space-y-2" data-testid="order-result">
            <div className="flex flex-wrap items-center gap-2">
              <CheckCircle2 className="w-4 h-4 text-status-success" />
              <span className="font-semibold text-status-success">{order.status === 'REJECTED' ? t('commerce.orderRejected') : t('commerce.orderCreated')}</span>
              <span className="font-mono text-surface-ink dark:text-slate-100">{order.orderNo}</span>
              <CopyButton value={order.orderNo} />
              <span className={`px-2 py-0.5 rounded-full bg-white ${statusBadgeClass(order.status)}`}>{statusLabel(order.status, 'commerce.orderStatuses')}</span>
              <span className="tabular-nums font-medium text-surface-ink dark:text-slate-100">{formatMoney(order.totalAmount, order.currency)}</span>
              {order.riskDecision && (
                <span className="px-2 py-0.5 rounded-full bg-white text-surface-muted">
                  {t('commerce.orderRisk')}: {order.riskDecision}{order.riskSimulated ? ` · ${t('integration.simulated')}` : ''}
                </span>
              )}
            </div>
            <div className="text-surface-muted">
              {t('commerce.quoteNo')}: <span className="font-mono">{order.quoteNo || quote?.quoteNo}</span> · {t('commerce.basketId')}: <span className="font-mono">{order.cartId || quote?.cartId || master?.cartNo || '-'}</span> · {t('commerce.checkoutId')}: <span className="font-mono">{order.checkoutCartId || quote?.checkoutCartId || checkout?.cartNo || '-'}</span> · {t('commerce.policyRelease')}: <span className="font-mono">{order.policyReleaseId || quote?.policyReleaseId || '-'}</span>
            </div>
            {orderNotice && (
              <div className="rounded border border-amber-200 bg-amber-50 px-3 py-2 text-status-warning">{orderNotice}</div>
            )}
            {(order.items || []).length > 0 && (
              <div className="flex flex-wrap gap-2">
                {order.items.map((item: any, idx: number) => (
                  <span key={idx} className="px-2 py-0.5 rounded bg-white border border-emerald-200">
                    {item.sku} × {item.quantity}{item.checkoutLineId ? ` · ${item.checkoutLineId}` : ''}
                  </span>
                ))}
              </div>
            )}
          </div>
        )}
      </section>

      <section className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <span className="w-6 h-6 rounded-full bg-surface-page dark:bg-slate-800 text-surface-muted text-[11px] font-semibold flex items-center justify-center">3</span>
            <ReceiptText className="w-4 h-4 text-primary-600" />
            <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('commerce.orderReadback')}</h2>
          </div>
          <button
            onClick={() => void lookupOrder(savedOrderNo || order?.orderNo || '')}
            disabled={orderLoading || !(savedOrderNo || order?.orderNo)}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-surface-border text-xs font-medium text-surface-ink dark:text-slate-200 disabled:opacity-50"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${orderLoading ? 'animate-spin' : ''}`} />
            {t('commerce.requeryOrder')}
          </button>
        </div>
        <p className="text-xs text-surface-muted">
          {t('commerce.lastOrder')}: <span className="font-mono">{savedOrderNo || '-'}</span>
        </p>
        {orderLookupError && (
          <div role="alert" className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-status-warning">
            {orderLookupError}
          </div>
        )}
      </section>

      <section className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-4">
        <div className="flex items-center gap-2">
          <span className="w-6 h-6 rounded-full bg-primary-600 text-white text-[11px] font-semibold flex items-center justify-center">4</span>
          <CreditCard className="w-4 h-4 text-primary-600" />
          <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('commerce.paymentSection')}</h2>
        </div>
        {!intent && (
          <div className="flex flex-wrap items-center gap-3">
            <button
              onClick={() => void handleCreateIntent()}
              disabled={intentLoading || !canCreateIntent}
              className="px-3 py-1.5 rounded-lg bg-primary-600 text-white text-xs font-medium hover:bg-primary-700 disabled:opacity-50"
            >
              {intentLoading ? t('common.processing') : t('commerce.createIntent')}
            </button>
            <span className="text-xs text-surface-muted">{t('commerce.paymentHint')}</span>
          </div>
        )}
        {intentError && (
          <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-status-error">{intentError}</div>
        )}
        {intent && (
          <div data-testid="intent-result" className="rounded-lg border border-surface-border bg-surface-page dark:bg-slate-800 p-4 space-y-4 text-xs">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-mono font-semibold text-surface-ink dark:text-slate-100">{intent.intentNo}</span>
              <CopyButton value={intent.intentNo} />
              <span className={`px-2 py-0.5 rounded-full font-medium ${statusBadgeClass(intent.status)}`}>
                {statusLabel(intent.status, 'commerce.intentStatuses')}
              </span>
              <span className="text-surface-muted">{t('commerce.merchant')}: {intent.merchantId}</span>
              <span className="text-surface-muted">{t('commerce.amount')}: {formatMoney(intent.amount, intent.currency)}</span>
              <span className="font-mono text-surface-muted">{intent.paymentNo}</span>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <span className="text-surface-muted">{t('commerce.allowedActions')}:</span>
              {intent.allowedActions?.length
                ? intent.allowedActions.map((action: string) => (
                    <span key={action} className="px-2 py-0.5 rounded-full bg-white dark:bg-slate-900 border border-surface-border">
                      {actionLabel(action)}
                    </span>
                  ))
                : <span className="text-surface-muted">-</span>}
            </div>

            {(intent.attempts || []).length > 0 && (
              <table className="w-full text-xs bg-white dark:bg-slate-900 rounded-lg border border-surface-border overflow-hidden">
                <thead className="bg-surface-page dark:bg-slate-800">
                  <tr>
                    <th className="px-3 py-1.5 text-left">{t('commerce.attemptNo')}</th>
                    <th className="px-3 py-1.5 text-left">{t('commerce.provider')}</th>
                    <th className="px-3 py-1.5 text-left">{t('commerce.status')}</th>
                    <th className="px-3 py-1.5 text-left">{t('commerce.message')}</th>
                  </tr>
                </thead>
                <tbody>
                  {intent.attempts.map((attempt: any) => (
                    <tr key={attempt.attemptNo} className="border-t border-surface-border">
                      <td className="px-3 py-1.5 font-mono">{attempt.attemptNo}</td>
                      <td className="px-3 py-1.5">
                        {attempt.provider}{attempt.simulated ? ` · ${t('integration.simulated')}` : ''}
                      </td>
                      <td className="px-3 py-1.5">
                        <span className={`px-1.5 py-0.5 rounded ${statusBadgeClass(attempt.status)}`}>
                          {statusLabel(attempt.status, 'commerce.attemptStatuses')}
                        </span>
                      </td>
                      <td className="px-3 py-1.5 text-surface-muted">{attempt.responseMessage}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}

            {intent.status === 'UNKNOWN' && (
              <div className="rounded-lg border border-amber-200 bg-amber-50 p-3 space-y-2">
                <div className="text-status-warning font-medium flex items-center gap-1.5">
                  <Info className="w-3.5 h-3.5" /> {t('commerce.unknownHint')}
                </div>
                <div className="flex flex-wrap gap-2">
                  <button
                    onClick={() => void handleQueryIntent()}
                    disabled={intentLoading}
                    className="px-3 py-1.5 rounded-lg bg-primary-600 text-white font-medium hover:bg-primary-700 disabled:opacity-50"
                  >{t('commerce.queryOriginal')}</button>
                  <button
                    onClick={() => void handleQueryIntent('unknown')}
                    disabled={intentLoading}
                    className="px-3 py-1.5 rounded-lg border border-surface-border bg-white font-medium disabled:opacity-50"
                  >{t('commerce.queryStillUnknown')}</button>
                </div>
              </div>
            )}

            {intent.status === 'FAILED' && (
              <div className="flex flex-wrap gap-2">
                <button
                  onClick={() => void handleAttempt('success')}
                  disabled={intentLoading}
                  className="px-3 py-1.5 rounded-lg bg-primary-600 text-white font-medium hover:bg-primary-700 disabled:opacity-50"
                >{t('commerce.retryPayment')}</button>
              </div>
            )}

            <div className="border-t border-surface-border pt-3 space-y-2">
              <div className="flex items-center gap-1.5 text-surface-muted font-medium">
                <FlaskConical className="w-3.5 h-3.5" /> {t('commerce.simulatorTitle')}
              </div>
              <p className="text-surface-muted">{t('commerce.simulatorHint')}</p>
              <div className="flex flex-wrap gap-2">
                <button
                  onClick={() => void handleAttempt('success')}
                  disabled={intentLoading || intent.status === 'SUCCEEDED'}
                  className="px-3 py-1.5 rounded-lg border border-surface-border bg-white font-medium disabled:opacity-50"
                >{t('commerce.simulateSuccess')}</button>
                <button
                  onClick={() => void handleAttempt('declined')}
                  disabled={intentLoading || intent.status === 'SUCCEEDED' || intent.status === 'UNKNOWN'}
                  className="px-3 py-1.5 rounded-lg border border-surface-border bg-white font-medium disabled:opacity-50"
                >{t('commerce.simulateDeclined')}</button>
                <button
                  onClick={() => void handleAttempt('unknown')}
                  disabled={intentLoading || intent.status === 'SUCCEEDED' || intent.status === 'UNKNOWN'}
                  className="px-3 py-1.5 rounded-lg border border-surface-border bg-white font-medium disabled:opacity-50"
                >{t('commerce.simulateUnknown')}</button>
                <button
                  onClick={() => void handleAttempt('timeout')}
                  disabled={intentLoading || intent.status === 'SUCCEEDED' || intent.status === 'UNKNOWN'}
                  className="px-3 py-1.5 rounded-lg border border-surface-border bg-white font-medium disabled:opacity-50"
                >{t('commerce.simulateTimeout')}</button>
              </div>
            </div>

            <div className="flex items-center gap-1.5 text-surface-muted pt-1 border-t border-surface-border">
              <ShieldAlert className="w-3.5 h-3.5" />
              <span>{intent.refund?.reason || t('commerce.refundDeferred')}</span>
            </div>
          </div>
        )}
      </section>

      <section className="rounded-xl border border-surface-border bg-white dark:bg-slate-900 dark:border-slate-700 p-5 space-y-4">
        <div className="flex items-center gap-2">
          <span className="w-6 h-6 rounded-full bg-surface-page dark:bg-slate-800 text-surface-muted text-[11px] font-semibold flex items-center justify-center">5</span>
          <Clock className="w-4 h-4 text-primary-600" />
          <h2 className="text-sm font-semibold text-surface-ink dark:text-slate-100">{t('commerce.continuitySection')}</h2>
        </div>
        <div className="flex flex-wrap items-end gap-2">
          <div>
            <label htmlFor="continuity-failure" className="block text-xs text-surface-muted mb-1">{t('commerce.failureType')}</label>
            <select
              id="continuity-failure"
              value={failureType}
              onChange={(e) => setFailureType(e.target.value)}
              className="rounded-lg border border-surface-border bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200"
            >
              {['OUT_OF_STOCK', 'TIMEOUT', 'UNAVAILABLE', 'UNKNOWN', 'AUTH_ERROR', 'CONFIG_ERROR', 'NORMAL'].map((type) => (
                <option key={type} value={type}>{t(`commerce.failures.${type}`)}</option>
              ))}
            </select>
          </div>
          <button
            onClick={() => void handleEvaluateContinuity()}
            disabled={continuityBusy}
            className="px-3 py-2 rounded-lg border border-surface-border text-xs font-medium text-surface-ink dark:text-slate-200 disabled:opacity-50"
          >{t('commerce.evaluateContinuity')}</button>
          <button
            onClick={() => void handleCreatePending()}
            disabled={continuityBusy}
            className="px-3 py-2 rounded-lg bg-primary-600 text-white text-xs font-medium hover:bg-primary-700 disabled:opacity-50"
          >{t('commerce.createPending')}</button>
        </div>
        {continuityError && (
          <div role="alert" className="rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-xs text-status-error">{continuityError}</div>
        )}
        {continuityDecision && (
          <div data-testid="continuity-result" className="rounded-lg border border-amber-200 bg-amber-50 p-3 text-xs space-y-1">
            <div className="font-medium text-status-warning flex flex-wrap items-center gap-2">
              <span>{statusLabel(continuityDecision.decision, 'commerce.decisions')}</span>
            </div>
            <div className="text-surface-ink dark:text-slate-200">{continuityDecision.message}</div>
            <div className="text-surface-muted">
              {t('commerce.allowedActions')}: {(continuityDecision.allowedActions || []).map(actionLabel).join(' / ') || '-'}
              {' · '}{t('commerce.inventoryPromise')}: {continuityDecision.inventoryPromise ? t('common.yes') : t('common.no')}
            </div>
          </div>
        )}
        <div className="space-y-2">
          <div className="text-xs font-medium text-surface-muted">{t('commerce.pendingList')} ({pendingRequests.length})</div>
          {pendingRequests.length === 0 && <p className="text-xs text-surface-muted">{t('common.noData')}</p>}
          {pendingRequests.map((req) => (
            <div key={req.requestNo} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-surface-border px-3 py-2 text-xs">
              <div className="flex flex-wrap items-center gap-2">
                <span className="font-mono text-surface-ink dark:text-slate-200">{req.requestNo}</span>
                <span className={`px-2 py-0.5 rounded-full ${statusBadgeClass(req.status)}`}>
                  {statusLabel(req.status, 'commerce.pendingStatuses')}
                </span>
                <span>{t(`commerce.failures.${req.failureType}`, { defaultValue: req.failureType })}</span>
                <span className="text-surface-muted">{req.quoteNo || req.orderNo || '-'}</span>
              </div>
              {req.status === 'PENDING_CONFIRMATION' && (
                <button
                  onClick={() => void handleResolvePending(req.requestNo)}
                  disabled={continuityBusy}
                  className="px-2.5 py-1 rounded-lg border border-surface-border text-[11px] font-medium disabled:opacity-50"
                >{t('commerce.markRecovered')}</button>
              )}
            </div>
          ))}
        </div>
      </section>
    </div>
  )
}
