import NativeSelect from '@/components/ui/NativeSelect'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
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
  ArrowRight,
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
  orderApi,
} from '@/services/api'
import { formatDateTime, formatMoney } from '@/utils/format'
import { apiErrorMessage } from '@/utils/errors'
import { useRoles } from '@/hooks/useRoles'
import { hasPermission } from '@/services/permissions'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import StatusBadge from '@/components/ui/StatusBadge'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import StatusInline from '@/components/ui/StatusInline'
import Tag from '@/components/ui/Tag'
import PageHeader from '@/components/PageHeader'

type Tone = 'success' | 'warning' | 'danger' | 'info' | 'default'

function statusTone(status: string): Tone {
  switch (status) {
    case 'ACTIVE':
    case 'SUCCEEDED':
    case 'SUCCESS':
    case 'RECOVERED':
    case 'CONFIRMED':
    case 'PAID':
      return 'success'
    case 'FAILED':
    case 'DECLINED':
    case 'REJECTED':
    case 'CANCELLED':
    case 'CLOSED':
      return 'danger'
    case 'UNKNOWN':
    case 'TIMEOUT':
    case 'PENDING_CONFIRMATION':
    case 'PENDING_REVIEW':
    case 'RISK_UNAVAILABLE':
    case 'PROCESSING':
    case 'EXPIRED':
      return 'warning'
    case 'DRAFT':
    case 'CONSUMED':
    case 'CREATED':
      return 'info'
    default:
      return 'default'
  }
}

function orderResultTone(status: string): Tone {
  if (status === 'REJECTED') return 'danger'
  if (status === 'PENDING_REVIEW' || status === 'RISK_UNAVAILABLE') return 'warning'
  if (status === 'CANCELLED') return 'danger'
  return 'success'
}

function orderCardClass(status: string): string {
  const tone = orderResultTone(status)
  if (tone === 'danger') return 'border-status-error-border bg-status-error-bg'
  if (tone === 'warning') return 'border-status-warning-border bg-status-warning-bg'
  return 'border-status-success-border bg-status-success-bg'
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
      className="inline-flex h-8 w-8 sm:h-7 sm:w-7 items-center justify-center rounded-md text-surface-muted hover:bg-surface-subtle"
      aria-label={`${t('common.copy')} ${value}`}
      title={copied ? t('common.copied') : t('common.copy')}
    >
      {copied ? <Check className="w-3.5 h-3.5 text-status-success" /> : <Copy className="w-3.5 h-3.5" />}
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

function scopeHeaders(workspace: any, store: any, customerId: string, sessionId: string, identity?: any): Record<string, string> {
  const headers: Record<string, string> = {
    'X-CE-Tenant-Id': workspace?.tenantId || '',
    'X-CE-Maison-Id': workspace?.maisonId || workspace?.tenantId || '',
    'X-CE-Selling-Entity-Id': store?.sellingEntityId || identity?.sellingEntityId || '',
  }
  const marketId = store?.marketId || identity?.marketId || workspace?.marketId || ''
  if (marketId) headers['X-CE-Market-Id'] = marketId
  if (customerId && customerId !== '__guest__') {
    headers['X-CE-Customer-Id'] = customerId
  } else if (sessionId) {
    headers['X-CE-Session-Id'] = sessionId
  }
  return headers
}

export default function SalesWorkspacePage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const qc = useQueryClient()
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
  const [referenceReloadToken, setReferenceReloadToken] = useState(0)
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
  const [lineQtyDraft, setLineQtyDraft] = useState<Record<string, string>>({})
  const [links, setLinks] = useState<any[]>([])
  const [checkout, setCheckout] = useState<any | null>(null)
  const [checkoutItems, setCheckoutItems] = useState<any[]>([])
  const [basketBusy, setBasketBusy] = useState(false)
  const [basketError, setBasketError] = useState<string | null>(null)
  const [basketNotice, setBasketNotice] = useState<string | null>(null)
  const [restoreWarning, setRestoreWarning] = useState<string | null>(null)
  const [quoteStale, setQuoteStale] = useState(false)
  const [confirmState, setConfirmState] = useState<{ title: string; message: string; danger?: boolean; onConfirm: () => void | Promise<void> } | null>(null)

  const [quote, setQuote] = useState<any | null>(null)
  const [quoteLoading, setQuoteLoading] = useState(false)
  const [quoteError, setQuoteError] = useState<string | null>(null)

  const [order, setOrder] = useState<any | null>(null)
  const [orderLoading, setOrderLoading] = useState(false)
  const [orderError, setOrderError] = useState<string | null>(null)
  const [orderNotice, setOrderNotice] = useState<string | null>(null)
  const [savedOrderNo, setSavedOrderNo] = useState<string>('')
  const [orderLookupError, setOrderLookupError] = useState<string | null>(null)

  const ordersPageSize = 5
  const [ordersPage, setOrdersPage] = useState(0)
  const [ordersStatusFilter, setOrdersStatusFilter] = useState('')
  const [ordersSearchInput, setOrdersSearchInput] = useState('')
  const [ordersSearch, setOrdersSearch] = useState('')
  const [ordersActionBusy, setOrdersActionBusy] = useState(false)
  const [ordersActionError, setOrdersActionError] = useState<string | null>(null)
  const [ordersActionNotice, setOrdersActionNotice] = useState<string | null>(null)

  const ordersQuery = useQuery({
    queryKey: ['sales-orders', workspaceKey, ordersPage, ordersStatusFilter, ordersSearch],
    queryFn: () => orderApi.list({
      page: ordersPage,
      size: ordersPageSize,
      status: ordersStatusFilter || undefined,
      search: ordersSearch || undefined,
    }),
    enabled: Boolean(workspaceKey) && !isGroup,
    retry: false,
  })
  const salesOrders = ordersQuery.data?.data || []
  const salesOrdersTotal = ordersQuery.data?.total || 0

  const [intent, setIntent] = useState<any | null>(null)
  const [intentKey, setIntentKey] = useState<string | null>(null)
  const [intentLoading, setIntentLoading] = useState(false)
  const [intentError, setIntentError] = useState<string | null>(null)
  const [paymentMethod, setPaymentMethod] = useState('ALIPAY')

  const [failureType, setFailureType] = useState('TIMEOUT')
  const [continuityDecision, setContinuityDecision] = useState<any | null>(null)
  const [continuityError, setContinuityError] = useState<string | null>(null)
  const [continuityBusy, setContinuityBusy] = useState(false)
  const [pendingRequests, setPendingRequests] = useState<any[]>([])
  const [pendingLoading, setPendingLoading] = useState(false)
  const [pendingError, setPendingError] = useState<string | null>(null)

  const hydratedRef = useRef(false)
  const roles = useRoles()
  const canHandleOrder = hasPermission(roles, 'oc:order:handle')
  const canHandlePayment = hasPermission(roles, 'oc:payment:handle')
  const readOnly = !canHandleOrder
  const simulatorEnabled = Boolean((import.meta as any).env?.DEV) || (import.meta as any).env?.VITE_USE_MOCKS === 'true' || (import.meta as any).env?.VITE_PAYMENT_SIMULATOR === 'true'

  const selectedIdentity = useMemo(
    () => reference?.identities.find((i: any) => i.customerId === selection.customerId) || null,
    [reference, selection.customerId],
  )
  const selectedStore = useMemo(
    () => reference?.stores.find((s: any) => s.id === selection.storeId) || null,
    [reference, selection.storeId],
  )
  const currentHeaders = useMemo(
    () => (workspace ? scopeHeaders(workspace, selectedStore, selection.customerId, selection.sessionId, selectedIdentity) : {}),
    [workspace, selectedStore, selectedIdentity, selection.customerId, selection.sessionId],
  )
  const selectedProduct = useMemo(
    () => (reference?.products || priceBook).find((item) => item.sku === sku) || null,
    [reference, priceBook, sku],
  )
  const transactionCurrency = selectedStore?.currency
    || reference?.sellingEntities?.[0]?.currency
    || reference?.maison?.sellingEntities?.[0]?.currency
    || selectedIdentity?.currency
    || 'CNY'
  const paymentMethods = useMemo(() => {
    const methods = (reference?.merchants || [])
      .map((merchant: any) => merchant.paymentMethod || merchant.provider || merchant.method || merchant.type)
      .filter(Boolean)
    const unique = Array.from(new Set(methods)) as string[]
    return unique.length ? unique : ['ALIPAY', 'WECHAT_PAY']
  }, [reference])

  useEffect(() => {
    if (paymentMethods.length > 0 && !paymentMethods.includes(paymentMethod)) {
      setPaymentMethod(paymentMethods[0])
    }
  }, [paymentMethods, paymentMethod])

  const loadPending = useCallback(async () => {
    if (!workspaceKey) return
    setPendingLoading(true)
    setPendingError(null)
    try {
      const rows = await continuityApi.list()
      setPendingRequests(rows || [])
    } catch (err: any) {
      if (!isStaleError(err)) {
        setPendingError(apiErrorMessage(err, t, 'commerce.pendingLoadFailed'))
      }
    } finally {
      setPendingLoading(false)
    }
  }, [workspaceKey, t])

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
    setLineQtyDraft((prev) => {
      const next: Record<string, string> = {}
      for (const item of items || []) {
        next[item.lineId] = prev[item.lineId] ?? String(item.qty ?? 1)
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
    // Only links belonging to the current checkout are shown; historical links remain in backend.
    setLinks(linkRows || [])
  }, [])

  useEffect(() => {
    if (!workspaceKey || isGroup) return
    let cancelled = false
    hydratedRef.current = false
    setReferenceLoading(true)
    setReferenceError(null)
    setPriceError(null)
    setBasketError(null)
    setBasketNotice(null)
    setRestoreWarning(null)
    setQuoteError(null)
    setOrderError(null)
    setOrderNotice(null)
    setIntentError(null)
    setContinuityError(null)
    setPendingError(null)
    setOrderLookupError(null)
    setQuoteStale(false)
    setQuote(null)
    setOrder(null)
    setIntent(null)
    setIntentKey(null)
    setMaster(null)
    setMasterItems([])
    setLineQtyDraft({})
    setCheckout(null)
    setCheckoutItems([])
    setLinks([])
    setContinuityDecision(null)

    const run = async () => {
      try {
        const [refSettled, priceSettled] = await Promise.allSettled([
          referenceApi.salesContext(),
          quoteApi.priceBook(),
        ])
        if (cancelled) return
        if (priceSettled.status === 'fulfilled') {
          setPriceBook(priceSettled.value || [])
        } else {
          setPriceError(apiErrorMessage(priceSettled.reason, t, 'commerce.priceBookFailed'))
        }
        if (refSettled.status === 'rejected') {
          if (!isStaleError(refSettled.reason)) {
            setReferenceError(apiErrorMessage(refSettled.reason, t, 'commerce.referenceFailed'))
          }
          return
        }
        const refPayload: any = refSettled.value
        const priceRows = priceSettled.status === 'fulfilled' ? (priceSettled.value || []) : []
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
        if (!sku && products.length > 0) setSku(products[0].sku)
        else if (!sku && priceRows.length > 0) setSku(priceRows[0].sku)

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

        const restoredIdentity = identities.find((i: any) => i.customerId === customerId) || null
        const headers = workspace ? scopeHeaders(workspace, store, customerId, persistedSessionId, restoredIdentity) : {}
        let savedState: any = {}
        try { savedState = JSON.parse(localStorage.getItem(stateKey) || '{}') } catch { savedState = {} }
        const lastOrder = localStorage.getItem(`ce:sales:last-order:${workspaceKey}`) || ''
        const restoredOrderNo = savedState.orderNo || lastOrder || ''
        const restoredParts: string[] = []
        const restoreFailures: string[] = []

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
                const nextDraft: Record<string, string> = {}
                for (const item of items || []) {
                  const existing = savedLines[item.lineId]
                  nextLines[item.lineId] = existing
                    ? { selected: existing.selected, qty: Math.min(Math.max(existing.qty, 1), item.qty || 1) }
                    : { selected: true, qty: item.qty || 1 }
                  nextDraft[item.lineId] = String(item.qty ?? 1)
                }
                setLineSelection(nextLines)
                setLineQtyDraft(nextDraft)
              }
              restoredParts.push(t('commerce.basketSection'))
              try {
                const linkRows = await cartApi.lineLinks(savedState.masterId, headers)
                if (!cancelled) setLinks(linkRows || [])
              } catch { /* non-fatal readback */ }
            }
          } catch (err: any) {
            if (!cancelled && !isStaleError(err)) restoreFailures.push(t('commerce.basketSection'))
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
                if (!cancelled) setLinks(linkRows || [])
              } catch { /* non-fatal */ }
              restoredParts.push(t('commerce.checkoutId'))
            }
          } catch {
            if (!cancelled) restoreFailures.push(t('commerce.checkoutId'))
          }
        }
        if (savedState.quoteNo) {
          try {
            const restoredQuote = await quoteApi.get(savedState.quoteNo, { headers })
            if (!cancelled) {
              setQuote(restoredQuote)
              restoredParts.push(t('commerce.quoteSection'))
            }
          } catch {
            if (!cancelled) {
              setQuote(null)
              restoreFailures.push(t('commerce.quoteSection'))
            }
          }
        }
        if (restoredOrderNo) {
          setSavedOrderNo(restoredOrderNo)
          try {
            const restoredOrder = await commerceOrderApi.get(restoredOrderNo, { headers })
            if (!cancelled) {
              setOrder(restoredOrder)
              restoredParts.push(t('commerce.orderReadback'))
            }
          } catch {
            if (!cancelled) restoreFailures.push(t('commerce.orderReadback'))
          }
        }
        // Restore payment intent by saved intentNo first, then by original order/quote reference.
        if (!cancelled) {
          try {
            let restoredIntent: any = null
            if (savedState.intentNo) {
              try {
                restoredIntent = await paymentIntentApi.get(savedState.intentNo)
              } catch {
                restoredIntent = null
              }
            }
            if (!restoredIntent && (restoredOrderNo || savedState.quoteNo)) {
              const intents = await paymentIntentApi.list({
                orderNo: restoredOrderNo || undefined,
                quoteNo: savedState.quoteNo || undefined,
              })
              restoredIntent = (intents || []).find((item: any) => item.status !== 'CLOSED') || (intents || [])[0] || null
            }
            if (restoredIntent && !cancelled) {
              setIntent(restoredIntent)
              setIntentKey(savedState.intentKey || null)
              restoredParts.push(t('commerce.paymentSection'))
            }
          } catch {
            if (!cancelled) restoreFailures.push(t('commerce.paymentSection'))
          }
        }
        if (!cancelled) {
          if (restoreFailures.length > 0) {
            setRestoreWarning(t('commerce.stateRestorePartial', {
              parts: restoreFailures.join(t('common.listSeparator', { defaultValue: '、' })),
              defaultValue: `部分进度未能恢复：${restoreFailures.join('、')}`,
            }))
          }
          if (restoredParts.length > 0) setBasketNotice(t('commerce.stateRestored'))
        }
      } catch (err: any) {
        if (!cancelled && !isStaleError(err)) {
          setReferenceError(apiErrorMessage(err, t, 'commerce.referenceFailed'))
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
  }, [workspaceKey, isGroup, generation, referenceReloadToken])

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
      intentNo: intent?.intentNo || null,
      intentKey: intentKey || null,
    }))
  }, [workspaceKey, stateKey, master, checkout, quote, order, savedOrderNo, intent, intentKey])

  const lookupOrder = useCallback(async (orderNo: string, headers?: Record<string, string>) => {
    if (!orderNo) return
    setOrderLoading(true)
    setOrderLookupError(null)
    try {
      const found = await commerceOrderApi.get(orderNo, { headers: headers || currentHeaders })
      setOrder(found)
      setSavedOrderNo(found.orderNo || orderNo)
      localStorage.setItem(`ce:sales:last-order:${workspaceKey}`, found.orderNo || orderNo)
      try {
        const intents = await paymentIntentApi.list({ orderNo: found.orderNo || orderNo })
        const latest = (intents || []).find((item: any) => String(item.status) !== 'CLOSED') || (intents || [])[0] || null
        setIntent(latest)
        setIntentKey(latest?.intentNo || null)
      } catch { /* payment intent readback is optional */ }
    } catch (err: any) {
      if (!isStaleError(err)) {
        setOrderLookupError(apiErrorMessage(err, t, 'commerce.orderLookupFailed'))
      }
    } finally {
      setOrderLoading(false)
    }
  }, [t, currentHeaders, workspaceKey])

  const invalidateOrderLists = useCallback(() => {
    qc.invalidateQueries({ queryKey: ['sales-orders', workspaceKey] })
    qc.invalidateQueries({ queryKey: ['orders'] })
  }, [qc, workspaceKey])

  const loadOrderFromList = useCallback(async (row: any) => {
    if (!row?.orderNo) return
    setOrderLoading(true)
    setOrderLookupError(null)
    setOrdersActionError(null)
    setOrdersActionNotice(null)
    try {
      const found = await commerceOrderApi.get(row.orderNo, { headers: currentHeaders })
      setOrder(found)
      setSavedOrderNo(found.orderNo || row.orderNo)
      localStorage.setItem(`ce:sales:last-order:${workspaceKey}`, found.orderNo || row.orderNo)
      try {
        const intents = await paymentIntentApi.list({ orderNo: found.orderNo || row.orderNo })
        const latest = (intents || []).find((item: any) => String(item.status) !== 'CLOSED') || (intents || [])[0] || null
        setIntent(latest)
        setIntentKey(latest?.intentNo || null)
      } catch { /* payment intent readback is optional */ }
      setOrdersActionNotice(t('commerce.orderLoadedFromList', { orderNo: found.orderNo || row.orderNo }))
      window.setTimeout(() => {
        document.getElementById('order-readback-section')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
      }, 50)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setOrderLookupError(apiErrorMessage(err, t, 'commerce.orderLookupFailed'))
      }
    } finally {
      setOrderLoading(false)
    }
  }, [t, currentHeaders, workspaceKey])

  const confirmDraftOrder = useCallback((row: any) => {
    if (!canHandleOrder || !row?.id) return
    setOrdersActionError(null)
    setOrdersActionNotice(null)
    setConfirmState({
      title: t('commerce.confirmDraftTitle', { orderNo: row.orderNo }),
      message: t('commerce.confirmDraftMessage'),
      danger: false,
      onConfirm: async () => {
        setOrdersActionBusy(true)
        try {
          await orderApi.confirm(Number(row.id))
          setOrdersActionNotice(t('commerce.draftConfirmedNotice', { orderNo: row.orderNo }))
          setOrder((prev: any) => (prev && prev.orderNo === row.orderNo ? { ...prev, status: 'CONFIRMED', draftOrder: false } : prev))
          invalidateOrderLists()
        } catch (err: any) {
          setOrdersActionError(apiErrorMessage(err, t, 'commerce.orderConfirmFailed'))
        } finally {
          setOrdersActionBusy(false)
        }
      },
    })
  }, [canHandleOrder, invalidateOrderLists, t])

  const cancelOrderFromList = useCallback((row: any) => {
    if (!canHandleOrder || !row?.id) return
    setOrdersActionError(null)
    setOrdersActionNotice(null)
    setConfirmState({
      title: t('commerce.cancelOrderTitle', { orderNo: row.orderNo }),
      message: t('commerce.cancelOrderMessage'),
      danger: true,
      onConfirm: async () => {
        setOrdersActionBusy(true)
        try {
          await orderApi.cancel(Number(row.id), t('commerce.cancelOrderReason', { defaultValue: 'Cancelled from Sales Workspace' }))
          setOrdersActionNotice(t('commerce.orderCancelledNotice', { orderNo: row.orderNo }))
          setOrder((prev: any) => (prev && prev.orderNo === row.orderNo ? { ...prev, status: 'CANCELLED' } : prev))
          invalidateOrderLists()
        } catch (err: any) {
          setOrdersActionError(apiErrorMessage(err, t, 'commerce.orderCancelFailed'))
        } finally {
          setOrdersActionBusy(false)
        }
      },
    })
  }, [canHandleOrder, invalidateOrderLists, t])

  const handleChannelChange = (channel: string) => {
    const store = reference?.stores.find((s: any) => s.channel === channel) || selectedStore
    setSelection((prev) => ({ ...prev, channel, storeId: store?.id || prev.storeId }))
  }

  const markBasketChanged = useCallback(() => {
    if (quote) setQuoteStale(true)
  }, [quote])

  const performCreateBasket = async () => {
    if (!reference || !canHandleOrder) return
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
        currency: transactionCurrency,
        store: selectedStore.code || selectedStore.id,
        boutiqueCode: selectedStore.code,
        customerId: guest ? null : selection.customerId,
      }, currentHeaders, newKey())
      setMaster(created)
      setMasterItems([])
      setLineSelection({})
      setLineQtyDraft({})
      setLinks([])
      setCheckout(null)
      setCheckoutItems([])
      setQuote(null)
      setQuoteStale(false)
      setOrder(null)
      setOrderNotice(null)
      setOrderError(null)
      setIntent(null)
      setIntentKey(null)
      setIntentError(null)
      localStorage.removeItem(stateKey)
      localStorage.removeItem(splitKey)
      setBasketNotice(t('commerce.basketCreated'))
    } catch (err: any) {
      if (!isStaleError(err)) setBasketError(apiErrorMessage(err, t, 'commerce.basketFailed'))
    } finally {
      setBasketBusy(false)
    }
  }

  const handleCreateBasket = async () => {
    if (!canHandleOrder) return
    if (master) {
      setConfirmState({
        title: t('commerce.newBasketConfirmTitle', { defaultValue: 'Create a new basket?' }),
        message: t('commerce.newBasketConfirmMessage', { defaultValue: 'The current basket, checkout, quote and payment intent will be detached from this page. Existing backend records are preserved.' }),
        danger: false,
        onConfirm: async () => { await performCreateBasket() },
      })
      return
    }
    await performCreateBasket()
  }

  const handleAddLine = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!master || !sku || !canHandleOrder) return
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
        unitPriceCurrency: product?.currency || transactionCurrency,
      }
      if (lineServices.trim()) action.lineServices = lineServices.trim()
      await cartApi.update(master.id, master.version ?? 0, [action], currentHeaders)
      await refreshBasket(master.id, currentHeaders)
      markBasketChanged()
      setBasketNotice(t('commerce.lineAdded'))
    } catch (err: any) {
      if (!isStaleError(err)) setBasketError(apiErrorMessage(err, t, 'commerce.basketFailed'))
    } finally {
      setBasketBusy(false)
    }
  }

  const performRemoveLine = async (line: any) => {
    if (!master || !canHandleOrder) return
    setBasketBusy(true)
    setBasketError(null)
    try {
      await cartApi.removeItem(master.cartNo, line.lineId, currentHeaders)
      await refreshBasket(master.id, currentHeaders)
      markBasketChanged()
      setBasketNotice(t('commerce.lineRemoved'))
    } catch (err: any) {
      if (!isStaleError(err)) setBasketError(apiErrorMessage(err, t, 'commerce.basketFailed'))
    } finally {
      setBasketBusy(false)
    }
  }

  const requestRemoveLine = (line: any) => {
    if (!canHandleOrder) return
    setConfirmState({
      title: t('commerce.removeLineTitle', { defaultValue: 'Remove basket line' }),
      message: t('commerce.removeLineConfirm', { sku: line.skuId, lineId: line.lineId, defaultValue: 'Remove {{sku}} ({{lineId}}) from the basket?' }),
      danger: true,
      onConfirm: async () => { await performRemoveLine(line) },
    })
  }

  const handleUpdateLineQty = async (line: any, nextQty: number) => {
    if (!master || !canHandleOrder) return
    const qty = Math.max(0, Math.floor(nextQty || 0))
    if (qty <= 0) {
      requestRemoveLine(line)
      return
    }
    setBasketBusy(true)
    setBasketError(null)
    setBasketNotice(null)
    try {
      await cartApi.updateItem(master.cartNo, line.lineId, qty, currentHeaders)
      await refreshBasket(master.id, currentHeaders)
      markBasketChanged()
      setBasketNotice(t('commerce.lineUpdated'))
    } catch (err: any) {
      if (!isStaleError(err)) setBasketError(apiErrorMessage(err, t, 'commerce.basketFailed'))
    } finally {
      setBasketBusy(false)
    }
  }

  const performSplitCheckout = async (lines: any[]) => {
    if (!master || !canHandleOrder) return
    setBasketBusy(true)
    setBasketError(null)
    setBasketNotice(null)
    try {
      const contentHash = JSON.stringify(lines)
      let saved: { hash?: string; key?: string } = {}
      try { saved = JSON.parse(localStorage.getItem(splitKey) || '{}') } catch { saved = {} }
      let key = saved.key && saved.hash === contentHash ? saved.key : newKey()
      localStorage.setItem(splitKey, JSON.stringify({ hash: contentHash, key }))
      const createdCheckout = await cartApi.splitCheckout(master.id, lines, currentHeaders, key)
      await refreshBasket(master.id, currentHeaders)
      await refreshCheckout(createdCheckout.id, currentHeaders)
      localStorage.removeItem(splitKey)
      setCheckout(createdCheckout)
      setQuote(null)
      setQuoteStale(false)
      setLineSelection({})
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

  const handleSplitCheckout = async () => {
    if (!master || !canHandleOrder) return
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
    if (checkout) {
      setConfirmState({
        title: t('commerce.replaceCheckoutTitle', { defaultValue: 'Create a new checkout?' }),
        message: t('commerce.replaceCheckoutConfirm', { defaultValue: 'A checkout already exists for this basket. Creating a new partial checkout keeps earlier checkout and quote records in the backend but switches this page to the new checkout.' }),
        onConfirm: async () => { await performSplitCheckout(lines) },
      })
      return
    }
    await performSplitCheckout(lines)
  }

  const handleCreateQuote = async (e?: React.FormEvent) => {
    if (e) e.preventDefault()
    if (!canHandleOrder) return
    if (!checkout || !master) {
      setQuoteError(t('commerce.basketRequired'))
      return
    }
    setQuoteLoading(true)
    setQuoteError(null)
    setOrderError(null)
    setOrderNotice(null)
    try {
      const guest = selection.customerId === '__guest__'
      const created = await quoteApi.create({
        channel: selection.channel,
        customerTier: selectedIdentity?.tier || 'standard',
        currency: transactionCurrency,
        customerId: guest ? null : selection.customerId,
        storeCode: selectedStore?.code || selectedStore?.id,
        boutiqueCode: selectedStore?.code,
        cartId: master.cartNo,
        checkoutCartId: checkout.cartNo,
        ...(selectedIdentity ? {} : { checkoutLineIds: checkoutItems.map((line) => line.lineId) }),
      }, { headers: currentHeaders })
      setQuote(created)
      setQuoteStale(false)
      if (order) {
        setOrderNotice(t('commerce.existingOrderPreserved', { defaultValue: 'A new quote was generated; any existing order below remains unchanged until a new order is placed.' }))
      }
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
    if (!quote || quoteStale || !canHandleOrder) return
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
      setIntent(null)
      setIntentKey(null)
      setIntentError(null)
      setSavedOrderNo(created.orderNo || '')
      localStorage.setItem(`ce:sales:last-order:${workspaceKey}`, created.orderNo || '')
      invalidateOrderLists()
      if (created.status === 'REJECTED') {
        setOrderNotice(t('commerce.orderRejected'))
      } else if (created.status === 'PENDING_REVIEW' || created.status === 'RISK_UNAVAILABLE') {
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
        setIntent(null)
        setIntentKey(null)
        setSavedOrderNo(data.orderNo)
        localStorage.setItem(`ce:sales:last-order:${workspaceKey}`, data.orderNo)
        invalidateOrderLists()
        setOrderNotice(data.status === 'REJECTED' ? t('commerce.orderRejected') : t('commerce.orderRiskPending'))
      } else {
        setOrderError(apiErrorMessage(err, t, 'commerce.orderFailed'))
      }
    } finally {
      setOrderLoading(false)
    }
  }

  const handleCreateIntent = async () => {
    if (!canHandlePayment) return
    if ((!quote && !order) || ['REJECTED', 'PENDING_REVIEW', 'RISK_UNAVAILABLE'].includes(String(order?.status || ''))) return
    setIntentLoading(true)
    setIntentError(null)
    try {
      // Recover an existing active intent first so refresh/expired quote cannot create a duplicate payment.
      if (order?.orderNo || quote?.quoteNo) {
        try {
          const existing = await paymentIntentApi.list({
            orderNo: order?.orderNo || undefined,
            quoteNo: quote?.quoteNo || undefined,
          })
          const reusable = (existing || []).find((item: any) => !['CLOSED'].includes(String(item.status)))
          if (reusable) {
            setIntent(reusable)
            setIntentKey(intentKey || null)
            return
          }
        } catch {
          // fallthrough to create; backend idempotency/constraint remains authoritative
        }
      }
      const stableKey = intentKey || (order?.orderNo
        ? `pint-ord-${order.orderNo}`
        : quote?.quoteNo
          ? `pint-quote-${quote.quoteNo}`
          : `pint-${workspaceKey}-draft`)
      const created = await paymentIntentApi.create({
        quoteNo: quote?.quoteNo,
        orderNo: order?.orderNo,
        amount: order?.totalAmount ?? quote?.totalAmount,
        currency: order?.currency ?? quote?.currency ?? transactionCurrency,
        channel: quote?.channel || selection.channel,
        paymentMethod,
        policyReleaseId: order?.policyReleaseId ?? quote?.policyReleaseId,
        policyVersion: order?.policyVersion ?? quote?.policyVersion,
      }, stableKey)
      setIntentKey(stableKey)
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
    if (!intent?.intentNo || !canHandlePayment || !simulatorEnabled) return
    setIntentLoading(true)
    setIntentError(null)
    try {
      const provider = String(intent.paymentMethod || paymentMethod || 'ALIPAY').toLowerCase()
      const updated = await paymentIntentApi.attempt(
        intent.intentNo,
        { provider, simulateResult },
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

  const handleQueryIntent = async (queryResult: 'success' | 'declined' | 'unknown') => {
    if (!intent?.intentNo || !canHandlePayment || !simulatorEnabled) return
    setIntentLoading(true)
    setIntentError(null)
    try {
      const updated = await paymentIntentApi.query(intent.intentNo, { queryResult })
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
    if (!canHandleOrder) return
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
    if (!canHandleOrder) return
    if (!continuityDecision || continuityDecision.failureType !== failureType) {
      setContinuityError(t('commerce.evaluateBeforePending', { defaultValue: 'Evaluate the current failure type before creating a pending confirmation request.' }))
      return
    }
    if (!quote?.quoteNo && !order?.orderNo) {
      setContinuityError(t('commerce.contextRequiredForPending', { defaultValue: 'A quote or order reference is required before creating a pending confirmation request.' }))
      return
    }
    setContinuityBusy(true)
    setContinuityError(null)
    try {
      const created = await continuityApi.create({
        failureType,
        quoteNo: quote?.quoteNo || order?.quoteNo,
        orderNo: order?.orderNo,
        message: continuityDecision?.message,
      }, `pnd-${workspaceKey}-${quote?.quoteNo || order?.orderNo}-${failureType}`)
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

  const performResolvePending = async (requestNo: string, status: 'RECOVERED' | 'CANCELLED') => {
    if (!canHandleOrder) return
    setContinuityBusy(true)
    setContinuityError(null)
    try {
      await continuityApi.resolve(requestNo, status)
      await loadPending()
      setBasketNotice(t(status === 'RECOVERED' ? 'commerce.pendingRecovered' : 'commerce.pendingCancelled', {
        defaultValue: status === 'RECOVERED' ? 'Pending request marked as recovered.' : 'Pending request cancelled.',
      }))
    } catch (err: any) {
      if (!isStaleError(err)) {
        setContinuityError(apiErrorMessage(err, t, 'commerce.pendingFailed'))
      }
    } finally {
      setContinuityBusy(false)
    }
  }

  const handleResolvePending = (requestNo: string, status: 'RECOVERED' | 'CANCELLED' = 'RECOVERED') => {
    if (!canHandleOrder) return
    setConfirmState({
      title: t(status === 'RECOVERED' ? 'commerce.markRecoveredTitle' : 'commerce.cancelPendingTitle', {
        defaultValue: status === 'RECOVERED' ? 'Mark pending request as recovered?' : 'Cancel pending request?',
      }),
      message: t(status === 'RECOVERED' ? 'commerce.markRecoveredConfirm' : 'commerce.cancelPendingConfirm', {
        requestNo,
        defaultValue: status === 'RECOVERED'
          ? 'Confirm that {{requestNo}} has been recovered. This action is recorded for audit and cannot be undone from this page.'
          : 'Confirm cancellation of {{requestNo}}. This action is recorded for audit and cannot be undone from this page.',
      }),
      danger: status === 'CANCELLED',
      onConfirm: async () => { await performResolvePending(requestNo, status) },
    })
  }

  const statusLabel = (code: string, keyPrefix: string) => {
    const key = `${keyPrefix}.${code}`
    const translated = t(key)
    return translated === key ? code : translated
  }

  const actionLabel = (action: string) => t(`trace.actions.${action}`, { defaultValue: action })
  const orderStatusLabel = (code?: string) => {
    if (!code) return '—'
    const key = `commerce.orderStatuses.${code}`
    const translated = t(key)
    return translated === key ? code : translated
  }
  const orderPaymentStatusLabel = (code?: string) => {
    if (!code) return '—'
    const key = `oc.paymentStatuses.${code}`
    const translated = t(key)
    return translated === key ? code : translated
  }
  const canCancelFromList = (status?: string) => {
    if (!status) return false
    return ['DRAFT', 'PENDING_PAYMENT', 'CONFIRMED', 'RISK_REVIEW'].includes(status)
  }

  if (!workspace) {
    return <p className="text-sm text-surface-muted">{t('common.loading')}</p>
  }

  if (isGroup) {
    return (
      <div className="space-y-4">
        <PageHeader eyebrow={t('menu.commerce')} title={t('commerce.title')} />
        <div className="rounded-md border border-status-warning-border bg-status-warning-bg p-5 text-sm text-status-warning flex gap-2">
          <AlertTriangle className="w-5 h-5 flex-shrink-0" />
          <span>{t('commerce.groupRestricted')}</span>
        </div>
      </div>
    )
  }

  const storeOptions = reference?.stores || []
  const productOptions = reference?.products?.length ? reference.products : priceBook
  const lineLinksForDisplay = links || []
  const canQuote = Boolean(master && checkout && canHandleOrder && !quoteStale)
  const canCreateIntent = Boolean(canHandlePayment && (quote || order) && !['REJECTED', 'PENDING_REVIEW', 'RISK_UNAVAILABLE'].includes(String(order?.status || '')))
  const hasOrderContext = Boolean(quote?.quoteNo || order?.orderNo)
  const canCreatePending = Boolean(canHandleOrder && continuityDecision && continuityDecision.failureType === failureType && hasOrderContext)
  const flowSteps = [
    { key: 'basket', label: t('commerce.stepBasket'), done: Boolean(master), current: !master, detail: master?.cartNo || '' },
    { key: 'checkout', label: t('commerce.stepCheckout'), done: Boolean(checkout), current: Boolean(master) && !checkout, detail: checkout?.cartNo || '' },
    { key: 'quote', label: t('commerce.stepQuote'), done: Boolean(quote && !quoteStale), current: Boolean(checkout) && (!quote || quoteStale), detail: quote ? `${quote.quoteNo}${quoteStale ? ` · ${t('commerce.quoteStale')}` : ''}` : '' },
    { key: 'order', label: t('commerce.stepOrder'), done: Boolean(order), current: Boolean(quote && quote.status === 'ACTIVE' && !order), detail: order?.orderNo || savedOrderNo || '' },
    { key: 'payment', label: t('commerce.stepPayment'), done: Boolean(intent), current: Boolean(order || quote) && !intent, detail: intent ? `${intent.intentNo}${intent.status ? ` · ${statusLabel(intent.status, 'commerce.intentStatuses')}` : ''}` : '' },
  ]
  const nextGuidance = !master
    ? t('commerce.nextBasket')
    : !checkout
      ? t('commerce.nextCheckout')
      : (!quote || quoteStale)
        ? t('commerce.nextQuote')
        : !order
          ? t('commerce.nextOrder')
          : !intent
            ? t('commerce.nextPayment')
            : t('commerce.nextContinuity')
  const activeFlowSection = !master || !checkout ? 'basket' : ((!quote || quoteStale) || !order) ? 'quote' : !intent ? 'payment' : 'continuity'

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow={t('menu.commerce')}
        title={t('commerce.title')}
      />

      {readOnly && (
        <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          {t('commerce.readOnlyRole', { defaultValue: 'Your role has read-only access to the sales workspace. Write actions are disabled.' })}
        </div>
      )}
      {restoreWarning && (
        <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
          {restoreWarning}
        </div>
      )}
      {quoteStale && (
        <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning flex flex-wrap items-center justify-between gap-2">
          <span>{t('commerce.quoteStale', { defaultValue: 'The basket changed after this quote was created. Re-quote before placing the order.' })}</span>
          <button type="button" onClick={() => void handleCreateQuote()} disabled={quoteLoading || !canHandleOrder || !master || !checkout} className="min-h-[32px] px-2.5 py-1 rounded-md border border-status-warning-border font-medium disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100">
            {t('commerce.requote')}
          </button>
        </div>
      )}

      <section className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5" aria-label={t('commerce.progressTitle')}>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="min-w-0">
            <h2 className="flex items-center gap-2 text-[16px] font-semibold leading-snug text-surface-ink">
              <span className="h-4 w-0.5 shrink-0 rounded-full bg-gold-500" aria-hidden="true" />
              {t('commerce.progressTitle')}
            </h2>
            <p className="mt-1 text-xs leading-relaxed text-surface-muted">{t('commerce.progressHint')}</p>
          </div>
          <div className="inline-flex max-w-full items-center gap-1.5 rounded-md border border-surface-border bg-surface-subtle px-3 py-1.5 text-xs text-surface-secondary">
            <ArrowRight className="h-3.5 w-3.5 shrink-0 text-gold-700" aria-hidden="true" />
            <span className="truncate"><span className="font-semibold text-surface-ink">{t('commerce.nextStepLabel')}:</span> {nextGuidance}</span>
          </div>
        </div>
        <ol className="mt-4 grid grid-cols-1 gap-2 sm:grid-cols-2 lg:grid-cols-5">
          {flowSteps.map((step, index) => (
            <li
              key={step.key}
              aria-current={step.current ? 'step' : undefined}
              className={`rounded-md border px-3 py-2.5 ${step.current ? 'border-primary-700 bg-surface-subtle' : 'border-surface-border bg-surface-card'}`}
            >
              <div className="flex items-center gap-2">
                <span
                  className={`flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-xs font-semibold ${
                    step.done
                      ? 'bg-status-success text-white'
                      : step.current
                        ? 'bg-primary-700 text-white'
                        : 'border border-surface-border bg-surface-subtle text-surface-muted'
                  }`}
                >
                  {step.done ? <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" /> : index + 1}
                </span>
                <span className={`truncate text-[13px] font-semibold ${step.done || step.current ? 'text-surface-ink' : 'text-surface-muted'}`}>{step.label}</span>
                <span className="ml-auto shrink-0">
                  {step.done
                    ? <Tag>{t('commerce.stepCompleted')}</Tag>
                    : step.current
                      ? <Tag tone="gold">{t('commerce.stepCurrent')}</Tag>
                      : <span className="text-xs text-surface-muted">{t('commerce.stepPending')}</span>}
                </span>
              </div>
              {step.detail ? (
                <div className="mt-1.5 truncate pl-8 font-mono text-xs text-surface-muted" title={String(step.detail)}>{step.detail}</div>
              ) : null}
            </li>
          ))}
        </ol>
      </section>

      <section className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5 space-y-3" aria-label={t('commerce.ordersSectionTitle')}>
        <div className="flex flex-wrap items-start justify-between gap-2">
          <div className="min-w-0">
            <h2 className="flex items-center gap-2 text-[15px] font-semibold text-surface-ink">
              <ReceiptText className="h-4 w-4 text-surface-muted" aria-hidden="true" />
              {t('commerce.ordersSectionTitle')}
              <span className="text-xs font-normal text-surface-muted">{t('commerce.ordersCount', { total: salesOrdersTotal })}</span>
            </h2>
            <p className="mt-1 text-xs leading-relaxed text-surface-muted">{t('commerce.ordersSectionHint')}</p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => ordersQuery.refetch()}
              disabled={ordersQuery.isFetching}
              className="inline-flex min-h-[34px] items-center gap-1.5 rounded-md border border-surface-border px-3 py-1.5 text-xs font-medium text-surface-ink disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${ordersQuery.isFetching ? 'animate-spin' : ''}`} aria-hidden="true" />
              {t('commerce.refreshOrders')}
            </button>
            <button
              type="button"
              onClick={() => navigate('/oc/orders')}
              className="inline-flex min-h-[34px] items-center gap-1.5 rounded-md border border-surface-border px-3 py-1.5 text-xs font-medium text-surface-ink"
            >
              {t('commerce.openOrderManagement')}
              <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
            </button>
          </div>
        </div>
        <div className="flex flex-wrap items-end gap-2">
          <div className="w-full sm:w-48">
            <label htmlFor="sales-orders-status" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('oc.status')}</label>
            <NativeSelect
              id="sales-orders-status"
              value={ordersStatusFilter}
              onChange={(e) => { setOrdersStatusFilter(e.target.value); setOrdersPage(0) }}
              className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
            >
              <option value="">{t('commerce.allOrderStatuses')}</option>
              {['DRAFT', 'PENDING_REVIEW', 'RISK_UNAVAILABLE', 'CONFIRMED', 'PAID', 'ALLOCATED', 'SHIPPED', 'DELIVERED', 'COMPLETED', 'CANCELLED', 'REJECTED'].map((status) => (
                <option key={status} value={status}>{orderStatusLabel(status)}</option>
              ))}
            </NativeSelect>
          </div>
          <div className="w-full sm:max-w-[320px] sm:flex-1">
            <label htmlFor="sales-orders-search" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('common.search')}</label>
            <input
              id="sales-orders-search"
              type="search"
              value={ordersSearchInput}
              onChange={(e) => setOrdersSearchInput(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') { setOrdersSearch(ordersSearchInput.trim()); setOrdersPage(0) }
              }}
              placeholder={t('commerce.searchOrdersPlaceholder')}
              className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
            />
          </div>
          <button
            type="button"
            onClick={() => { setOrdersSearch(ordersSearchInput.trim()); setOrdersPage(0) }}
            className="min-h-[40px] rounded-md bg-primary-700 px-3 py-2 text-xs font-medium text-white hover:bg-primary-800"
          >
            {t('common.search')}
          </button>
          {(ordersSearch || ordersSearchInput || ordersStatusFilter) && (
            <button
              type="button"
              onClick={() => { setOrdersSearchInput(''); setOrdersSearch(''); setOrdersStatusFilter(''); setOrdersPage(0) }}
              className="min-h-[40px] rounded-md border border-surface-border px-3 py-2 text-xs font-medium text-surface-ink"
            >
              {t('common.clear')}
            </button>
          )}
        </div>
        {ordersActionError && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{ordersActionError}</div>
        )}
        {ordersActionNotice && (
          <div role="status" className="rounded-md border border-status-success-border bg-status-success-bg px-3 py-2 text-xs text-status-success">{ordersActionNotice}</div>
        )}
        {ordersQuery.isLoading ? (
          <p className="text-xs text-surface-muted">{t('common.loading')}</p>
        ) : ordersQuery.isError ? (
          <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
            <span>{apiErrorMessage(ordersQuery.error, t, 'commerce.ordersLoadFailed')}</span>
            <button type="button" onClick={() => ordersQuery.refetch()} className="underline">{t('common.retry')}</button>
          </div>
        ) : salesOrders.length === 0 ? (
          <p className="rounded-md border border-dashed border-surface-border bg-surface-subtle px-3 py-4 text-xs text-surface-muted">{t('commerce.noSalesOrdersDesc')}</p>
        ) : (
          <>
            <div className="overflow-x-auto rounded-md border border-surface-border">
              <table className="w-full min-w-[760px] bg-surface-card text-xs">
                <caption className="sr-only">{t('commerce.ordersSectionTitle')}</caption>
                <thead className="bg-surface-subtle">
                  <tr>
                    <th scope="col" className="px-3 py-2 text-left">{t('oc.orderNo')}</th>
                    <th scope="col" className="px-3 py-2 text-left">{t('oc.status')}</th>
                    <th scope="col" className="px-3 py-2 text-left">{t('commerce.orderPaymentStatus')}</th>
                    <th scope="col" className="px-3 py-2 text-right">{t('commerce.amount')}</th>
                    <th scope="col" className="px-3 py-2 text-left">{t('commerce.createdAt')}</th>
                    <th scope="col" className="px-3 py-2 text-right">{t('common.actions')}</th>
                  </tr>
                </thead>
                <tbody>
                  {salesOrders.map((row: any) => (
                    <tr key={row.id || row.orderNo} className="border-t border-surface-border align-top">
                      <td className="px-3 py-2">
                        <button
                          type="button"
                          onClick={() => void loadOrderFromList(row)}
                          className="text-left font-mono font-semibold text-status-info hover:underline"
                        >
                          {row.orderNo}
                        </button>
                        <div className="mt-0.5 flex flex-wrap items-center gap-1.5 text-xs text-surface-muted">
                          {row.channel && <span>{t(`policy.channels.${row.channel}`, { defaultValue: row.channel })}</span>}
                          {row.storeCode && <span>· {row.storeCode}</span>}
                          {row.riskDecision && <span>· {t('commerce.orderRisk')}: {statusLabel(row.riskDecision, 'commerce.riskDecisions')}</span>}
                        </div>
                      </td>
                      <td className="px-3 py-2">
                        <StatusBadge tone={statusTone(String(row.status || ''))} label={orderStatusLabel(row.status)} size="sm" />
                      </td>
                      <td className="px-3 py-2">
                        {row.paymentStatus
                          ? <StatusBadge tone={statusTone(String(row.paymentStatus || ''))} label={orderPaymentStatusLabel(row.paymentStatus)} size="sm" />
                          : <span className="text-surface-muted">—</span>}
                      </td>
                      <td className="px-3 py-2 text-right tabular-nums font-medium text-surface-ink">{formatMoney(row.totalAmount, row.currency)}</td>
                      <td className="px-3 py-2 text-surface-muted">{formatDateTime(row.createdAt)}</td>
                      <td className="px-3 py-2">
                        <div className="flex flex-wrap items-center justify-end gap-1.5">
                          <button
                            type="button"
                            onClick={() => void loadOrderFromList(row)}
                            disabled={orderLoading || ordersActionBusy}
                            className="min-h-[32px] rounded-md border border-surface-border px-2.5 py-1 text-xs font-medium text-surface-ink disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:text-surface-muted"
                          >
                            {t('commerce.loadOrder')}
                          </button>
                          {canHandleOrder && row.status === 'DRAFT' && row.riskDecision === 'PASS' && (
                            <button
                              type="button"
                              onClick={() => confirmDraftOrder(row)}
                              disabled={ordersActionBusy}
                              className="min-h-[32px] rounded-md bg-primary-700 px-2.5 py-1 text-xs font-medium text-white hover:bg-primary-800 disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:text-surface-muted"
                            >
                              {t('commerce.confirmDraft')}
                            </button>
                          )}
                          {canHandleOrder && canCancelFromList(row.status) && (
                            <button
                              type="button"
                              onClick={() => cancelOrderFromList(row)}
                              disabled={ordersActionBusy}
                              className="min-h-[32px] rounded-md border border-status-error-border px-2.5 py-1 text-xs font-medium text-status-error hover:bg-status-error-bg disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:text-surface-muted"
                            >
                              {t('commerce.cancelOrder')}
                            </button>
                          )}
                          <button
                            type="button"
                            onClick={() => navigate(`/oc/orders/${row.id}`)}
                            className="min-h-[32px] rounded-md border border-surface-border px-2.5 py-1 text-xs font-medium text-status-info hover:underline"
                          >
                            {t('commerce.openOrderCenter')}
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-surface-muted">
              <span>{t('commerce.ordersCount', { total: salesOrdersTotal })}</span>
              <div className="flex items-center gap-2">
                <span>{t('commerce.pageIndicator', { page: ordersPage + 1, pages: Math.max(1, Math.ceil(salesOrdersTotal / ordersPageSize)) })}</span>
                <button
                  type="button"
                  onClick={() => setOrdersPage((p) => Math.max(0, p - 1))}
                  disabled={ordersPage <= 0 || ordersQuery.isFetching}
                  className="min-h-[32px] rounded-md border border-surface-border px-2.5 py-1 font-medium text-surface-ink disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:text-surface-muted"
                >
                  {t('common.previous')}
                </button>
                <button
                  type="button"
                  onClick={() => setOrdersPage((p) => p + 1)}
                  disabled={(ordersPage + 1) * ordersPageSize >= salesOrdersTotal || ordersQuery.isFetching}
                  className="min-h-[32px] rounded-md border border-surface-border px-2.5 py-1 font-medium text-surface-ink disabled:cursor-not-allowed disabled:bg-surface-subtle disabled:text-surface-muted"
                >
                  {t('common.next')}
                </button>
              </div>
            </div>
          </>
        )}
      </section>

      <section data-testid="basket-section" className={`rounded-md border bg-surface-card p-5 space-y-4 ${activeFlowSection === 'basket' ? 'border-primary-700/70' : 'border-surface-border'}`}>
        <div className="flex items-center gap-2">
          <span className={`flex h-6 w-6 items-center justify-center rounded-full text-xs font-semibold ${master ? 'bg-status-success text-white' : 'bg-primary-700 text-white'}`}>{master ? <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" /> : 1}</span>
          <UserRound className="h-4 w-4 text-status-info" aria-hidden="true" />
          <h2 className="text-[15px] font-semibold text-surface-ink">{t('commerce.basketSection')}</h2>
          <span className="ml-auto">{master ? <Tag>{t('commerce.stepCompleted')}</Tag> : <Tag tone="gold">{t('commerce.stepCurrent')}</Tag>}</span>
        </div>
        <p className="text-xs text-surface-muted">{t('commerce.basketHint')}</p>
        {referenceError && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error flex flex-wrap items-center justify-between gap-2">
            <span>{referenceError}</span>
            <button type="button" onClick={() => setReferenceReloadToken((prev) => prev + 1)} className="min-h-[32px] px-2.5 py-1 rounded-md border border-status-error-border font-medium">
              {t('common.retry')}
            </button>
          </div>
        )}
        {referenceLoading && <div role="status" className="text-xs text-surface-muted">{t('common.loading')}</div>}
        {reference && (
          <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-3 items-end">
            <div>
              <label htmlFor="sales-customer" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.customer')}</label>
              <NativeSelect
                id="sales-customer"
                value={selection.customerId}
                onChange={(e) => setSelection((prev) => ({ ...prev, customerId: e.target.value }))}
                disabled={Boolean(master) || readOnly}
                className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle disabled:text-surface-muted"
              >
                {reference.identities.map((identity) => (
                  <option key={identity.customerId} value={identity.customerId}>
                    {identity.displayName} · {identity.type} · {identity.customerId}
                  </option>
                ))}
                <option value="__guest__">{t('commerce.guestCustomer')}</option>
              </NativeSelect>
            </div>
            <div>
              <label htmlFor="sales-channel" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.channel')}</label>
              <NativeSelect
                id="sales-channel"
                value={selection.channel}
                onChange={(e) => handleChannelChange(e.target.value)}
                disabled={Boolean(master) || readOnly}
                className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle disabled:text-surface-muted"
              >
                <option value="web">{t('policy.channels.web')}</option>
                <option value="crc">{t('policy.channels.crc')}</option>
                <option value="retail">{t('policy.channels.retail')}</option>
              </NativeSelect>
            </div>
            <div>
              <label htmlFor="sales-store" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.store')}</label>
              <NativeSelect
                id="sales-store"
                value={selection.storeId}
                onChange={(e) => setSelection((prev) => ({ ...prev, storeId: e.target.value }))}
                disabled={Boolean(master) || readOnly}
                className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle disabled:text-surface-muted"
              >
                {storeOptions.filter((s) => s.channel === selection.channel).map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.name} · {s.code} · {s.id}
                  </option>
                ))}
                {storeOptions.filter((s) => s.channel === selection.channel).length === 0 && (
                  <option value="">{t('common.noData')}</option>
                )}
              </NativeSelect>
            </div>
            <div>
              <label htmlFor="sales-sku" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.product')}</label>
              <NativeSelect
                id="sales-sku"
                value={sku}
                onChange={(e) => setSku(e.target.value)}
                className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
              >
                {productOptions.length === 0 && <option value="">{t('common.noData')}</option>}
                {productOptions.map((item: any) => (
                  <option key={item.sku} value={item.sku}>
                    {item.sku} · {item.productName || item.name} · {formatMoney(item.unitPrice, item.currency)}
                  </option>
                ))}
              </NativeSelect>
            </div>
            <div>
              <label htmlFor="sales-qty" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.quantity')}</label>
              <input
                id="sales-qty"
                type="number"
                min={1}
                value={quantity}
                onChange={(e) => setQuantity(Math.max(1, parseInt(e.target.value) || 1))}
                className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </div>
            <div>
              <label htmlFor="sales-line-services" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.lineServices')}</label>
              <input
                id="sales-line-services"
                type="text"
                value={lineServices}
                onChange={(e) => setLineServices(e.target.value)}
                placeholder="GIFT_WRAP"
                className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
              />
            </div>
            <div className="flex flex-wrap gap-2 items-center md:col-span-2 xl:col-span-3">
              <button
                type="button"
                id="sales-create-basket"
                onClick={() => void handleCreateBasket()}
                disabled={readOnly || basketBusy || !selectedStore}
                title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
                className="min-h-[40px] px-3 py-2 rounded-md bg-primary-700 text-white text-xs font-medium hover:bg-primary-800 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
              >
                {basketBusy ? t('common.processing') : t('commerce.createBasket')}
              </button>
              <button
                type="button"
                id="sales-add-line"
                onClick={(e) => void handleAddLine(e)}
                disabled={readOnly || basketBusy || !master || !sku}
                title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
                className="min-h-[40px] px-3 py-2 rounded-md border border-surface-border text-xs font-medium text-surface-ink disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
              >
                {t('commerce.addToBasket')}
              </button>
              <span className="text-xs text-surface-muted">
                {t('commerce.merchantRoutingHint', { defaultValue: 'Merchant routing is resolved by Payment Runtime when the intent is created.' })}
              </span>
            </div>
          </div>
        )}
        {basketError && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error">{basketError}</div>
        )}
        {basketNotice && (
          <div className="rounded-md border border-status-success-border bg-status-success-bg px-3 py-2 text-xs text-status-success flex items-center gap-1.5">
            <CheckCircle2 className="w-3.5 h-3.5" /> {basketNotice}
          </div>
        )}
        {master && (
          <div className="space-y-3 text-xs" data-testid="basket-detail">
            <div className="flex flex-wrap items-center gap-3 rounded-md border border-surface-border bg-surface-page p-3">
              <span className="font-medium">{t('commerce.basketId')}:</span>
              <span data-testid="basket-id" className="font-mono font-semibold text-surface-ink ">{master.cartNo}</span>
              <CopyButton value={master.cartNo || ''} />
              <span className="text-surface-muted">{t('commerce.status')}: {master.cartStatus}</span>
              <span className="text-surface-muted">{t('commerce.store')}: {master.store || selectedStore?.name || '-'}</span>
              <span className="text-surface-muted">{t('commerce.sellingEntity')}: {selectedStore?.sellingEntityId || '-'}</span>
            </div>
            {masterItems.length > 0 ? (
              <div className="overflow-x-auto">
                <table className="w-full text-xs bg-surface-card rounded-md border border-surface-border overflow-hidden">
                  <thead className="bg-surface-page ">
                    <tr>
                      <th className="px-2 py-2 text-left">{t('commerce.selectLine')}</th>
                      <th className="px-2 py-2 text-left">Line ID</th>
                      <th className="px-2 py-2 text-left">{t('commerce.sku')}</th>
                      <th className="px-2 py-2 text-right">{t('commerce.mainBasketQty', { defaultValue: 'Basket qty' })}</th>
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
                      const draftQty = lineQtyDraft[line.lineId] ?? String(line.qty ?? 1)
                      return (
                        <tr key={line.lineId} className="border-t border-surface-border" data-testid={`basket-line-${line.lineId}`}>
                          <td className="px-2 py-1.5">
                            <input
                              type="checkbox"
                              aria-label={`${t('commerce.selectLine')} ${line.lineId}`}
                              checked={Boolean(sel.selected)}
                              disabled={readOnly}
                              onChange={(e) => setLineSelection((prev) => ({
                                ...prev,
                                [line.lineId]: { selected: e.target.checked, qty: prev[line.lineId]?.qty || line.qty || 1 },
                              }))}
                            />
                          </td>
                          <td className="px-2 py-1.5 font-mono">{line.lineId}</td>
                          <td className="px-2 py-1.5 font-mono">{line.skuId}</td>
                          <td className="px-2 py-1.5 text-right">
                            <input
                              type="number"
                              min={0}
                              aria-label={`${t('commerce.mainBasketQty', { defaultValue: 'Basket qty' })} ${line.lineId}`}
                              data-testid={`basket-qty-${line.lineId}`}
                              value={draftQty}
                              disabled={basketBusy || readOnly}
                              onChange={(e) => setLineQtyDraft((prev) => ({ ...prev, [line.lineId]: e.target.value }))}
                              className="w-16 min-h-[32px] rounded border border-surface-border-strong bg-surface-card px-1.5 py-1 text-right"
                            />
                            <button
                              type="button"
                              aria-label={`${t('commerce.updateBasketQty', { defaultValue: 'Update basket quantity' })} ${line.lineId}`}
                              onClick={() => void handleUpdateLineQty(line, Number.parseInt(draftQty, 10) || 0)}
                              disabled={basketBusy || readOnly}
                              className="ml-1 min-h-[32px] px-2 py-1 rounded border border-surface-border disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
                            >{t('common.confirm')}</button>
                          </td>
                          <td className="px-2 py-1.5 text-right">
                            <input
                              type="number"
                              min={1}
                              max={line.qty}
                              aria-label={`${t('commerce.checkoutQty')} ${line.lineId}`}
                              data-testid={`checkout-qty-${line.lineId}`}
                              value={sel.qty}
                              disabled={readOnly}
                              onChange={(e) => {
                                const value = Math.min(Math.max(1, parseInt(e.target.value, 10) || 1), line.qty || 1)
                                setLineSelection((prev) => ({
                                  ...prev,
                                  [line.lineId]: { selected: prev[line.lineId]?.selected ?? true, qty: value },
                                }))
                              }}
                              className="w-16 min-h-[32px] rounded border border-surface-border-strong bg-surface-card px-1.5 py-1 text-right"
                            />
                            <div className="text-xs text-surface-muted mt-0.5">
                              {t('commerce.remainingQty', { count: Math.max(0, (line.qty || 0) - (sel.qty || 0)), defaultValue: 'Remaining {{count}}' })}
                            </div>
                          </td>
                          <td className="px-2 py-1.5 text-right tabular-nums">{formatMoney(line.unitPriceAmount, line.unitPriceCurrency || transactionCurrency)}</td>
                          <td className="px-2 py-1.5">{line.vasServices || '—'}</td>
                          <td className="px-2 py-1.5 font-mono">{line.checkoutCartLineId || '—'}</td>
                          <td className="px-2 py-1.5 text-right">
                            <button
                              type="button"
                              aria-label={`${t('common.delete')} ${line.lineId}`}
                              onClick={() => requestRemoveLine(line)}
                              disabled={basketBusy || readOnly}
                              className="inline-flex h-8 w-8 items-center justify-center rounded-md text-status-error hover:bg-status-error-bg disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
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
                disabled={readOnly || basketBusy || masterItems.length === 0}
                title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
                className="min-h-[40px] px-3 py-2 rounded-md bg-primary-700 text-white text-xs font-medium hover:bg-primary-800 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
              >
                {basketBusy ? t('common.processing') : t('commerce.splitCheckout')}
              </button>
              <span className="text-surface-muted">{t('commerce.splitHint')}</span>
            </div>
          </div>
        )}
        {checkout && (
          <div className="space-y-3 text-xs rounded-md border border-status-success-border bg-status-success-bg p-3" data-testid="checkout-detail">
            <div className="flex flex-wrap items-center gap-3">
              <span className="font-medium">{t('commerce.checkoutId')}:</span>
              <span data-testid="checkout-id" className="font-mono font-semibold text-surface-ink ">{checkout.cartNo}</span>
              <CopyButton value={checkout.cartNo || ''} />
              <span className="text-surface-muted">{t('commerce.total')}: {formatMoney(checkout.totalAmount || '0', checkout.currency || 'CNY')}</span>
              <span className="text-surface-muted">{t('commerce.basketReference')}: {checkout.masterCartId || master?.cartNo || '-'}</span>
            </div>
            <div>
              <div className="font-medium text-surface-muted mb-1">{t('commerce.checkoutLines')} ({checkoutItems.length})</div>
              <div className="flex flex-wrap gap-2">
                {checkoutItems.map((line) => (
                  <span key={line.lineId} className="px-2 py-1 rounded bg-surface-card border border-status-success-border font-mono">
                    {line.skuId} × {line.qty} · {line.lineId} · {t('commerce.masterLine')}: {line.masterCartLineId || '-'}
                  </span>
                ))}
              </div>
            </div>
            {lineLinksForDisplay.length > 0 && (
              <div>
                <div className="font-medium text-surface-muted mb-1 flex items-center gap-1"><Link2 className="w-3 h-3" /> {t('commerce.lineLinks')}</div>
                <div className="overflow-x-auto">
                  <table className="w-full text-xs bg-surface-card rounded border border-surface-border overflow-hidden" data-testid="line-links-table">
                    <thead className="bg-surface-page ">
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

      <section className={`rounded-md border bg-surface-card p-5 space-y-4 ${activeFlowSection === 'quote' ? 'border-primary-700/70' : 'border-surface-border'}`}>
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <span className={`flex h-6 w-6 items-center justify-center rounded-full text-xs font-semibold ${order ? 'bg-status-success text-white' : quote && !quoteStale ? 'bg-primary-700 text-white' : 'border border-surface-border bg-surface-subtle text-surface-muted'}`}>{order ? <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" /> : 2}</span>
            <ShoppingBag className="h-4 w-4 text-status-info" aria-hidden="true" />
            <h2 className="text-[15px] font-semibold text-surface-ink">{t('commerce.quoteSection')}</h2>
            <span>{order ? <Tag>{t('commerce.stepCompleted')}</Tag> : quote && !quoteStale ? <Tag tone="gold">{t('commerce.stepCurrent')}</Tag> : null}</span>
          </div>
        </div>
        {priceError && (
          <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
            <span>{priceError}</span>
            <button type="button" onClick={() => setReferenceReloadToken((prev) => prev + 1)} className="underline">{t('common.retry')}</button>
          </div>
        )}
        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={(e) => void handleCreateQuote(e)}
            disabled={quoteLoading || !canQuote}
            title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
            className="min-h-[40px] px-4 py-2 rounded-md bg-primary-700 text-white text-sm font-medium hover:bg-primary-800 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
          >
            {quoteLoading ? t('common.processing') : (quote ? t('commerce.requote') : t('commerce.createQuote'))}
          </button>
          {!canQuote && (
            <p role="status" className="flex items-start gap-1.5 text-[13px] leading-relaxed text-surface-muted">
              <Info className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              {t('commerce.quoteNeedsBasket')}
            </p>
          )}
        </div>
        {quoteError && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error">{quoteError}</div>
        )}
        {quote && (
          <div className="rounded-md border border-surface-border bg-surface-subtle p-4 space-y-3 text-xs" data-testid="quote-result">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-mono font-semibold text-surface-ink">{quote.quoteNo}</span>
              <CopyButton value={quote.quoteNo} />
              <StatusBadge tone={statusTone(quote.status)} label={statusLabel(quote.status, 'commerce.quoteStatuses')} size="sm" />
              <span className="text-surface-muted">{t('commerce.expiresAt')}: {formatDateTime(quote.expiresAt)}</span>
              <span className="text-surface-muted">{t('commerce.policyRelease')}: {quote.policyReleaseId || '—'}</span>
              <span className="text-surface-muted">{t('commerce.basketId')}: <span className="font-mono">{quote.cartId || master?.cartNo || '—'}</span></span>
              <span className="text-surface-muted">{t('commerce.checkoutId')}: <span className="font-mono">{quote.checkoutCartId || checkout?.cartNo || '—'}</span></span>
              <span className="text-surface-muted">{t('commerce.priceSource')}: {quote.priceSource || quote.source || '—'}{quote.priceSourceVersion ? ` · ${quote.priceSourceVersion}` : ''} {quote.roundingMode || ''}</span>
              <button
                type="button"
                onClick={() => quote?.quoteNo && void quoteApi.get(quote.quoteNo, { headers: currentHeaders }).then(setQuote).catch(() => undefined)}
                className="inline-flex items-center gap-1 underline text-surface-muted"
              ><RefreshCw className="w-3.5 h-3.5" aria-hidden="true" /> {t('commerce.requeryQuote')}</button>
            </div>
            <div className="overflow-x-auto rounded-md border border-surface-border">
              <table className="w-full text-xs min-w-[640px] bg-surface-card">
                <caption className="sr-only">{t('commerce.quoteSection')}</caption>
                <thead className="bg-surface-subtle">
                  <tr>
                    <th scope="col" className="px-3 py-2 text-left">{t('commerce.sku')}</th>
                    <th scope="col" className="px-3 py-2 text-left">{t('commerce.product')}</th>
                    <th scope="col" className="px-3 py-2 text-left">{t('commerce.checkoutLine')}</th>
                    <th scope="col" className="px-3 py-2 text-right">{t('commerce.quantity')}</th>
                    <th scope="col" className="px-3 py-2 text-right">{t('commerce.unitPrice')}</th>
                    <th scope="col" className="px-3 py-2 text-right">{t('commerce.lineTotal')}</th>
                  </tr>
                </thead>
                <tbody>
                  {(quote.lines || []).map((line: any) => (
                    <tr key={line.lineId} className="border-t border-surface-border">
                      <td className="px-3 py-2 font-mono">{line.sku}</td>
                      <td className="px-3 py-2">{line.productName}</td>
                      <td className="px-3 py-2 font-mono">{line.checkoutLineId || '—'}</td>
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
            </div>
            <div className="flex flex-wrap items-center gap-2 pt-1">
              <button
                type="button"
                onClick={() => void handleCreateOrder()}
                disabled={orderLoading || quote.status !== 'ACTIVE' || quoteStale || !canHandleOrder}
                title={!canHandleOrder ? t('errors.permissionDenied') : quoteStale ? t('commerce.quoteStale') : undefined}
                className="min-h-[36px] px-3 py-1.5 rounded-md bg-primary-700 text-white font-medium hover:bg-primary-800 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
              >
                {orderLoading ? t('common.processing') : t('commerce.createOrder')}
              </button>
              <span className="text-surface-muted">
                {t('commerce.idempotencyKey')}: <span className="font-mono">ord-{quote.quoteNo}</span>
              </span>
            </div>
            {orderError && (
              <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-status-error">
                <span>{orderError}</span>{' '}
                <button type="button" onClick={() => void handleCreateOrder()} className="underline">{t('common.retry')}</button>
              </div>
            )}
            {quote.status !== 'ACTIVE' && (
              <div className="text-surface-muted flex items-center gap-1.5">
                <Info className="w-3.5 h-3.5" aria-hidden="true" /> {t('commerce.quoteConsumedHint')}
              </div>
            )}
          </div>
        )}

        {order && (
          <div className={`rounded-md border p-4 text-xs space-y-2 ${orderCardClass(String(order.status || ''))}`} data-testid="order-result">
            <div className="flex flex-wrap items-center gap-2">
              {orderResultTone(String(order.status || '')) === 'success'
                ? <CheckCircle2 className="w-4 h-4 text-status-success" aria-hidden="true" />
                : orderResultTone(String(order.status || '')) === 'danger'
                  ? <AlertTriangle className="w-4 h-4 text-status-error" aria-hidden="true" />
                  : <Clock className="w-4 h-4 text-status-warning" aria-hidden="true" />}
              <span className={`font-semibold ${
                orderResultTone(String(order.status || '')) === 'danger' ? 'text-status-error'
                  : orderResultTone(String(order.status || '')) === 'warning' ? 'text-status-warning'
                    : 'text-status-success'
              }`}>
                {order.status === 'REJECTED' ? t('commerce.orderRejected') : order.status === 'PENDING_REVIEW' || order.status === 'RISK_UNAVAILABLE' ? t('commerce.orderRiskPending') : t('commerce.orderCreated')}
              </span>
              <span className="font-mono text-surface-ink">{order.orderNo}</span>
              <CopyButton value={order.orderNo} />
              <StatusBadge tone={statusTone(String(order.status || ''))} label={statusLabel(order.status, 'commerce.orderStatuses')} size="sm" />
              <span className="tabular-nums font-medium text-surface-ink">{formatMoney(order.totalAmount, order.currency)}</span>
              {order.riskDecision && (
                <Badge tone={order.riskDecision === 'PASS' ? 'success' : order.riskDecision === 'REJECT' ? 'danger' : 'warning'} size="sm">
                  {t('commerce.orderRisk')}: {statusLabel(order.riskDecision, 'commerce.riskDecisions')}{order.riskSimulated ? ` · ${t('integration.simulated')}` : ''}
                </Badge>
              )}
            </div>
            <div className="text-surface-secondary break-words">
              {t('commerce.quoteNo')}: <span className="font-mono">{order.quoteNo || quote?.quoteNo}</span> · {t('commerce.basketId')}: <span className="font-mono">{order.cartId || quote?.cartId || master?.cartNo || '—'}</span> · {t('commerce.checkoutId')}: <span className="font-mono">{order.checkoutCartId || quote?.checkoutCartId || checkout?.cartNo || '—'}</span> · {t('commerce.policyRelease')}: <span className="font-mono">{order.policyReleaseId || quote?.policyReleaseId || '—'}</span>
            </div>
            {orderNotice && (
              <div className={`rounded border px-3 py-2 ${
                orderResultTone(String(order.status || '')) === 'danger'
                  ? 'border-status-error-border bg-status-error-bg text-status-error'
                  : 'border-status-warning-border bg-status-warning-bg text-status-warning'
              }`}>{orderNotice}</div>
            )}
            {(order.items || []).length > 0 && (
              <div className="flex flex-wrap gap-2">
                {order.items.map((item: any, idx: number) => (
                  <span key={idx} className="px-2 py-0.5 rounded bg-surface-card border border-surface-border">
                    {item.sku} × {item.quantity}{item.checkoutLineId ? ` · ${item.checkoutLineId}` : ''}
                  </span>
                ))}
              </div>
            )}
          </div>
        )}
      </section>

      <section id="order-readback-section" className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <span className="flex h-6 w-6 items-center justify-center rounded-full border border-surface-border bg-surface-subtle text-xs font-semibold text-surface-muted">3</span>
            <ReceiptText className="h-4 w-4 text-surface-muted" aria-hidden="true" />
            <h2 className="text-[15px] font-semibold text-surface-ink">{t('commerce.orderReadback')}</h2>
            <Tag>{t('commerce.auxiliaryTool')}</Tag>
          </div>
          <button
            onClick={() => void lookupOrder(savedOrderNo || order?.orderNo || '')}
            disabled={orderLoading || !(savedOrderNo || order?.orderNo)}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md border border-surface-border text-xs font-medium text-surface-ink disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${orderLoading ? 'animate-spin' : ''}`} />
            {t('commerce.requeryOrder')}
          </button>
        </div>
        <p className="text-xs text-surface-muted">
          {t('commerce.lastOrder')}: <span className="font-mono">{savedOrderNo || '-'}</span>
        </p>
        {orderLookupError && (
          <div role="alert" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
            {orderLookupError}
          </div>
        )}
      </section>

      <section className={`rounded-md border bg-surface-card p-5 space-y-4 ${activeFlowSection === 'payment' ? 'border-primary-700/70' : 'border-surface-border'}`}>
        <div className="flex items-center gap-2">
          <span className={`flex h-6 w-6 items-center justify-center rounded-full text-xs font-semibold ${intent ? 'bg-status-success text-white' : 'border border-surface-border bg-surface-subtle text-surface-muted'}`}>{intent ? <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" /> : 4}</span>
          <CreditCard className="h-4 w-4 text-status-info" aria-hidden="true" />
          <h2 className="text-[15px] font-semibold text-surface-ink">{t('commerce.paymentSection')}</h2>
          <span className="ml-auto">{intent ? <Tag>{t('commerce.stepCompleted')}</Tag> : activeFlowSection === 'payment' ? <Tag tone="gold">{t('commerce.stepCurrent')}</Tag> : null}</span>
        </div>
        {!intent && (
          <div className="space-y-3">
            <div className="flex flex-wrap items-end gap-3">
              <div className="min-w-[180px]">
                <label htmlFor="sales-payment-method" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.paymentMethod')}</label>
                <NativeSelect
                  id="sales-payment-method"
                  value={paymentMethod}
                  disabled={readOnly || !canHandlePayment}
                  onChange={(e) => setPaymentMethod(e.target.value)}
                  className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle disabled:text-surface-muted"
                >
                  {paymentMethods.map((method: string) => (
                    <option key={method} value={method}>{t(`policy.methods.${method}`, { defaultValue: method })}</option>
                  ))}
                </NativeSelect>
              </div>
              <button
                type="button"
                onClick={() => void handleCreateIntent()}
                disabled={intentLoading || !canCreateIntent}
                title={!canHandlePayment ? t('errors.permissionDenied') : undefined}
                className="min-h-[40px] px-3 py-2 rounded-md bg-primary-700 text-white text-xs font-medium hover:bg-primary-800 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
              >
                {intentLoading ? t('common.processing') : t('commerce.createIntent')}
              </button>
            </div>
            <p className="flex items-start gap-1.5 text-[13px] leading-relaxed text-surface-muted">
              <Info className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              {t('commerce.paymentHint')}
            </p>
            {!canCreateIntent && (
              <p role="status" className="flex items-start gap-1.5 text-[13px] leading-relaxed text-surface-muted">
                <Info className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
                {t('commerce.paymentRequiresContext')}
              </p>
            )}
          </div>
        )}
        {intentError && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{intentError}</div>
        )}
        {intent && (
          <div data-testid="intent-result" className="rounded-md border border-surface-border bg-surface-subtle p-4 space-y-4 text-xs">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-mono font-semibold text-surface-ink">{intent.intentNo}</span>
              <CopyButton value={intent.intentNo} />
              <StatusBadge tone={statusTone(String(intent.status || ''))} label={statusLabel(intent.status, 'commerce.intentStatuses')} size="sm" />
              <span className="text-surface-muted">{t('commerce.merchant')}: {intent.merchantId || '—'}</span>
              <span className="text-surface-muted">{t('commerce.paymentMethod')}: {t(`policy.methods.${intent.paymentMethod || paymentMethod}`, { defaultValue: intent.paymentMethod || paymentMethod })}</span>
              <span className="text-surface-muted">{t('commerce.amount')}: {formatMoney(intent.amount, intent.currency)}</span>
              {intent.paymentNo && <span className="font-mono text-surface-muted">{intent.paymentNo}</span>}
              {intent.simulated && <Badge tone="warning" size="sm">{t('integration.simulated')}</Badge>}
            </div>

            {(intent.policyReleaseId || intent.policyVersion || intent.policySource) && (
              <div className="flex flex-wrap items-center gap-2 text-surface-muted">
                <span>{t('commerce.policyRelease')}:</span>
                {intent.policyReleaseId && <span className="font-mono text-surface-secondary">{intent.policyReleaseId}</span>}
                {intent.policyVersion && <span className="font-mono text-surface-secondary">{intent.policyVersion}</span>}
                {intent.policySource && <Badge tone="info" size="sm">{intent.policySource}</Badge>}
                {intent.policyExpiresAt && <span>{formatDateTime(intent.policyExpiresAt)}</span>}
              </div>
            )}

            <div className="flex flex-wrap items-center gap-2">
              <span className="text-surface-muted">{t('commerce.allowedActions')}:</span>
              {intent.allowedActions?.length
                ? intent.allowedActions.map((action: string) => (
                    <span key={action} className="px-2 py-0.5 rounded-full bg-surface-card border border-surface-border">
                      {actionLabel(action)}
                    </span>
                  ))
                : <span className="text-surface-muted">—</span>}
            </div>

            {(intent.allowedActions || []).includes('CREATE_PENDING_CONFIRMATION') && (
              <div className="flex flex-wrap items-center gap-2 rounded-md border border-status-warning-border bg-status-warning-bg p-3">
                <span className="text-status-warning">{t('commerce.pendingAvailableHint', { defaultValue: 'This payment outcome is unknown; you can create a pending confirmation request linked to the original order/quote.' })}</span>
                <button
                  type="button"
                  onClick={() => {
                    setFailureType('UNKNOWN')
                    setContinuityDecision(null)
                    document.getElementById('continuity')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
                  }}
                  className="min-h-[32px] px-2.5 py-1 rounded-md border border-status-warning-border bg-surface-card text-status-warning font-medium"
                >
                  {t('commerce.createPending')}
                </button>
              </div>
            )}

            {(intent.attempts || []).length > 0 && (
              <div className="overflow-x-auto rounded-md border border-surface-border">
                <table className="w-full text-xs min-w-[720px] bg-surface-card">
                  <caption className="sr-only">{t('commerce.attempts', { defaultValue: 'Payment attempts' })}</caption>
                  <thead className="bg-surface-subtle">
                    <tr>
                      <th scope="col" className="px-3 py-1.5 text-left">{t('commerce.attemptNo')}</th>
                      <th scope="col" className="px-3 py-1.5 text-left">{t('commerce.provider')}</th>
                      <th scope="col" className="px-3 py-1.5 text-left">{t('commerce.originalReference', { defaultValue: 'Provider reference' })}</th>
                      <th scope="col" className="px-3 py-1.5 text-left">{t('commerce.status')}</th>
                      <th scope="col" className="px-3 py-1.5 text-left">{t('commerce.responseCode', { defaultValue: 'Response code' })}</th>
                      <th scope="col" className="px-3 py-1.5 text-left">{t('commerce.message')}</th>
                      <th scope="col" className="px-3 py-1.5 text-left">{t('commerce.createdAt', { defaultValue: 'Created at' })}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {intent.attempts.map((attempt: any) => (
                      <tr key={attempt.attemptNo} className="border-t border-surface-border">
                        <td className="px-3 py-1.5 font-mono">{attempt.attemptNo}</td>
                        <td className="px-3 py-1.5">
                          {attempt.provider}{attempt.simulated ? ` · ${t('integration.simulated')}` : ''}
                        </td>
                        <td className="px-3 py-1.5 font-mono">{attempt.providerReference || '—'}</td>
                        <td className="px-3 py-1.5">
                          <StatusBadge tone={statusTone(String(attempt.status || ''))} label={statusLabel(attempt.status, 'commerce.attemptStatuses')} size="sm" />
                        </td>
                        <td className="px-3 py-1.5 font-mono">{attempt.responseCode || '—'}</td>
                        <td className="px-3 py-1.5 text-surface-muted break-words">{attempt.responseMessage || '—'}</td>
                        <td className="px-3 py-1.5 text-surface-muted">{formatDateTime(attempt.createdAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}

            {intent.status === 'UNKNOWN' && (
              <div className="rounded-md border border-status-warning-border bg-status-warning-bg p-3 space-y-2">
                <div className="text-status-warning font-medium flex items-center gap-1.5">
                  <Info className="w-3.5 h-3.5" aria-hidden="true" /> {t('commerce.unknownHint')}
                </div>
                {simulatorEnabled && canHandlePayment ? (
                  <div className="flex flex-wrap gap-2">
                    <button
                      type="button"
                      onClick={() => void handleQueryIntent('success')}
                      disabled={intentLoading}
                      className="min-h-[36px] px-3 py-1.5 rounded-md bg-primary-700 text-white font-medium hover:bg-primary-800 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
                    >{t('commerce.queryResultSuccess', { defaultValue: 'Query original reference: succeeded' })}</button>
                    <button
                      type="button"
                      onClick={() => void handleQueryIntent('declined')}
                      disabled={intentLoading}
                      className="min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card font-medium disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
                    >{t('commerce.queryResultDeclined', { defaultValue: 'Query original reference: declined' })}</button>
                    <button
                      type="button"
                      onClick={() => void handleQueryIntent('unknown')}
                      disabled={intentLoading}
                      className="min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card font-medium disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
                    >{t('commerce.queryStillUnknown')}</button>
                  </div>
                ) : (
                  <p className="text-surface-secondary">{t('commerce.queryExternalOnly', { defaultValue: 'Query the original PSP reference through the signed reconciliation flow; do not create another attempt.' })}</p>
                )}
              </div>
            )}

            {simulatorEnabled ? (
              <div className="border-t border-surface-border pt-3 space-y-2">
                <div className="flex items-center gap-1.5 text-surface-muted font-medium">
                  <FlaskConical className="w-3.5 h-3.5" aria-hidden="true" /> {t('commerce.simulatorTitle')}
                </div>
                <p className="text-surface-muted">{t('commerce.simulatorHint')}</p>
                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    onClick={() => void handleAttempt('success')}
                    disabled={!canHandlePayment || intentLoading || !['CREATED', 'FAILED'].includes(String(intent.status))}
                    className="min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card font-medium disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
                  >{t('commerce.simulateSuccess')}</button>
                  <button
                    type="button"
                    onClick={() => void handleAttempt('declined')}
                    disabled={!canHandlePayment || intentLoading || !['CREATED', 'FAILED'].includes(String(intent.status))}
                    className="min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card font-medium disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
                  >{t('commerce.simulateDeclined')}</button>
                  <button
                    type="button"
                    onClick={() => void handleAttempt('unknown')}
                    disabled={!canHandlePayment || intentLoading || !['CREATED', 'FAILED'].includes(String(intent.status))}
                    className="min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card font-medium disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
                  >{t('commerce.simulateUnknown')}</button>
                  <button
                    type="button"
                    onClick={() => void handleAttempt('timeout')}
                    disabled={!canHandlePayment || intentLoading || !['CREATED', 'FAILED'].includes(String(intent.status))}
                    className="min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card font-medium disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
                  >{t('commerce.simulateTimeout')}</button>
                </div>
              </div>
            ) : (
              <div className="rounded-md border border-surface-border bg-surface-card px-3 py-2 text-surface-muted">
                {t('commerce.simulatorUnavailable', { defaultValue: 'Payment simulator is disabled in this environment. Payment outcomes are driven only by signed PSP callbacks and reconciliation.' })}
              </div>
            )}

            <div className="flex items-center gap-1.5 text-surface-muted pt-1 border-t border-surface-border" title={intent.refund?.reason || undefined}>
              <ShieldAlert className="w-3.5 h-3.5" aria-hidden="true" />
              <span>{intent.refund?.allowed ? t('commerce.refundAvailableViaRma') : t('commerce.refundViaRmaHint')}</span>
            </div>
          </div>
        )}
      </section>

      <section id="continuity" className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5 space-y-4">
        <div className="flex items-center gap-2">
          <span className="flex h-6 w-6 items-center justify-center rounded-full border border-surface-border bg-surface-subtle text-xs font-semibold text-surface-muted">5</span>
          <Clock className="h-4 w-4 text-status-muted" aria-hidden="true" />
          <h2 className="text-[15px] font-semibold text-surface-ink">{t('commerce.continuitySection')}</h2>
          <Tag>{t('commerce.exceptionHandling')}</Tag>
        </div>
        <div className="flex flex-wrap items-end gap-2">
          <div>
            <label htmlFor="continuity-failure" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.failureType')}</label>
            <NativeSelect
              id="continuity-failure"
              value={failureType}
              disabled={readOnly}
              onChange={(e) => {
                setFailureType(e.target.value)
                setContinuityDecision(null)
                setContinuityError(null)
              }}
              className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle disabled:text-surface-muted"
            >
              {['OUT_OF_STOCK', 'TIMEOUT', 'UNAVAILABLE', 'UNKNOWN', 'AUTH_ERROR', 'CONFIG_ERROR', 'NORMAL'].map((type) => (
                <option key={type} value={type}>{t(`commerce.failures.${type}`)}</option>
              ))}
            </NativeSelect>
          </div>
          <button
            type="button"
            onClick={() => void handleEvaluateContinuity()}
            disabled={!canHandleOrder || continuityBusy}
            title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
            className="min-h-[40px] px-3 py-2 rounded-md border border-surface-border text-xs font-medium text-surface-ink disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
          >{t('commerce.evaluateContinuity')}</button>
          <Button
            type="button"
            onClick={() => void handleCreatePending()}
            disabled={!canCreatePending || continuityBusy}
            loading={continuityBusy}
          >{t('commerce.createPending')}</Button>
          {!canCreatePending && (
            <p role="status" className="flex w-full items-start gap-1.5 text-[13px] leading-relaxed text-surface-muted">
              <Info className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              {continuityDecision?.failureType !== failureType
                ? t('commerce.evaluateBeforePending', { defaultValue: 'Evaluate the current failure type before creating a pending confirmation request.' })
                : t('commerce.contextRequiredForPending', { defaultValue: 'A quote or order reference is required.' })}
            </p>
          )}
        </div>
        {continuityError && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{continuityError}</div>
        )}
        {continuityDecision && (() => {
          const mode = continuityDecision.decisionMode
          const tone = mode === 'ALLOW' ? 'success' : mode === 'DENY' ? 'danger' : 'warning'
          const cardClass = tone === 'success'
            ? 'border-status-success-border bg-status-success-bg'
            : tone === 'danger'
              ? 'border-status-error-border bg-status-error-bg'
              : 'border-status-warning-border bg-status-warning-bg'
          const textClass = tone === 'success' ? 'text-status-success' : tone === 'danger' ? 'text-status-error' : 'text-status-warning'
          const messageKey = `commerce.continuityMessages.${continuityDecision.failureType || failureType}`
          const localMessage = t(messageKey, { defaultValue: continuityDecision.message || '—' })
          return (
            <div data-testid="continuity-result" className={`rounded-md border p-3 text-xs space-y-1 ${cardClass}`}>
              <div className={`font-medium flex flex-wrap items-center gap-2 ${textClass}`}>
                <span>{statusLabel(continuityDecision.decision, 'commerce.decisions')}</span>
                {continuityDecision.decisionMode && <span className="text-surface-muted">({continuityDecision.decisionMode})</span>}
                {continuityDecision.policyReleaseId && <Badge tone="info" size="sm">{continuityDecision.policyReleaseId}</Badge>}
                {continuityDecision.policySource && <Badge tone="default" size="sm">{continuityDecision.policySource}</Badge>}
              </div>
              <div className="text-surface-ink break-words">{localMessage}</div>
              <div className="text-surface-secondary break-words">
                {t('commerce.allowedActions')}: {(continuityDecision.allowedActions || []).map(actionLabel).join(' / ') || '—'}
                {' · '}{t('commerce.inventoryPromise')}: {continuityDecision.inventoryPromise ? t('common.yes') : t('common.no')}
              </div>
            </div>
          )
        })()}
        <div className="overflow-hidden rounded-md border border-surface-border">
          <div className="border-b border-surface-border px-4 py-3">
            <div className="text-[13px] font-semibold text-surface-secondary">{t('commerce.pendingList')} ({pendingRequests.length})</div>
          </div>
          {pendingError && (
            <div role="alert" className="flex items-center justify-between gap-2 border-b border-surface-border bg-status-error-bg px-4 py-3 text-xs text-status-error">
              <span>{pendingError}</span>
              <button type="button" onClick={() => void loadPending()} className="underline">{t('common.retry')}</button>
            </div>
          )}
          {pendingLoading && pendingRequests.length === 0 ? (
            <div role="status" className="p-4"><div className="h-10 animate-pulse rounded bg-surface-subtle" /></div>
          ) : !pendingLoading && !pendingError && pendingRequests.length === 0 ? (
            <div className="p-5 text-center text-[13px] text-surface-muted">{t('commerce.pendingEmpty')}</div>
          ) : pendingRequests.length > 0 ? (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[860px] text-left text-sm">
                <thead className="bg-surface-subtle/60 text-xs font-semibold tracking-[0.04em] text-surface-muted">
                  <tr>
                    <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('commerce.pendingRequestNo')}</th>
                    <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('commerce.status')}</th>
                    <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('commerce.failureType')}</th>
                    <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('commerce.pendingReference')}</th>
                    <th scope="col" className="border-b border-surface-border px-4 py-3 font-semibold">{t('commerce.pendingCreatedAt')}</th>
                    <th scope="col" className="border-b border-surface-border px-4 py-3 text-right font-semibold">{t('commerce.pendingActions')}</th>
                  </tr>
                </thead>
                <tbody>
                  {pendingRequests.map((req) => (
                    <tr key={req.requestNo} className="border-b border-surface-border/60 last:border-b-0 hover:bg-surface-subtle/40">
                      <td className="px-4 py-3 font-mono text-xs text-surface-ink">{req.requestNo}</td>
                      <td className="px-4 py-3"><StatusInline tone={statusTone(String(req.status || ''))} label={statusLabel(req.status, 'commerce.pendingStatuses')} /></td>
                      <td className="px-4 py-3 text-[13px] text-surface-secondary">{t(`commerce.failures.${req.failureType}`, { defaultValue: req.failureType })}</td>
                      <td className="px-4 py-3 font-mono text-xs text-surface-secondary">{req.quoteNo || req.orderNo || '—'}</td>
                      <td className="px-4 py-3 text-xs tabular-nums text-surface-muted">{req.createdAt ? formatDateTime(req.createdAt) : '—'}</td>
                      <td className="px-4 py-3 text-right">
                        {req.status === 'PENDING_CONFIRMATION' ? (
                          <div className="flex flex-wrap justify-end gap-1.5">
                            <Button
                              size="sm"
                              variant="secondary"
                              disabled={continuityBusy || readOnly}
                              loading={continuityBusy}
                              title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
                              onClick={() => handleResolvePending(req.requestNo, 'RECOVERED')}
                            >
                              {t('commerce.markRecovered')}
                            </Button>
                            <Button
                              size="sm"
                              variant="secondary"
                              disabled={continuityBusy || readOnly}
                              title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
                              onClick={() => handleResolvePending(req.requestNo, 'CANCELLED')}
                              className="border-status-error-border text-status-error hover:bg-status-error-bg"
                            >
                              {t('commerce.cancelPending', { defaultValue: 'Cancel request' })}
                            </Button>
                          </div>
                        ) : <span className="text-xs text-surface-muted">—</span>}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : null}
        </div>
      </section>
      <ConfirmDialog
        open={!!confirmState}
        title={confirmState?.title || ''}
        message={confirmState?.message || ''}
        danger={confirmState?.danger}
        busy={basketBusy || continuityBusy || ordersActionBusy}
        onCancel={() => setConfirmState(null)}
        onConfirm={() => {
          const action = confirmState?.onConfirm
          if (!action) return
          void (async () => {
            await action()
            setConfirmState(null)
          })()
        }}
      />
    </div>
  )
}
