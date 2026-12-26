import NativeSelect from '@/components/ui/NativeSelect'
import SearchableSelect from '@/components/ui/SearchableSelect'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useInfiniteQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useNavigate, useSearchParams } from 'react-router-dom'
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
  Plus,
} from 'lucide-react'
import { useConsole } from '@/contexts/ConsoleContext'
import { useModuleAvailability } from '@/hooks/useModuleAvailability'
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
import { currentPrincipal, readSalesRecord, removeSalesRecord, writeSalesRecord } from '@/utils/salesStorage'
import { useRoles } from '@/hooks/useRoles'
import { hasPermission } from '@/services/permissions'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import InventoryAvailabilityEvidence from '@/components/business/integration/InventoryAvailabilityEvidence'
import StatusBadge from '@/components/ui/StatusBadge'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'
import Tag from '@/components/ui/Tag'
import PageHeader from '@/components/PageHeader'

type Tone = 'success' | 'warning' | 'danger' | 'info' | 'default'

// R2.1 extended channels; only exposed when platform module channelsExtended is enabled.
const EXTENDED_CHANNELS = ['mini_program', 'popup', 'family']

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

function useDebouncedValue<T>(value: T, delay = 300): T {
  const [debounced, setDebounced] = useState(value)
  useEffect(() => {
    const timer = window.setTimeout(() => setDebounced(value), delay)
    return () => window.clearTimeout(timer)
  }, [value, delay])
  return debounced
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

function newUuidV7(): string {
  const ts = Date.now().toString(16).padStart(12, '0')
  const rand = Array.from({ length: 19 }, () => Math.floor(Math.random() * 16).toString(16)).join('')
  const variant = (0x8 + Math.floor(Math.random() * 4)).toString(16)
  return `${ts.slice(0, 8)}-${ts.slice(8, 12)}-7${rand.slice(0, 3)}-${variant}${rand.slice(3, 6)}-${rand.slice(6, 18)}`
}

function newKey(): string {
  return newUuidV7()
}

interface PendingSplit {
  masterId: string | number
  key: string
  lines: Array<{ lineId: string; quantity: number; version?: number }>
  hash: string
}

interface PendingIntentRecord {
  key: string
  signature: string
  orderNo?: string
  quoteNo?: string
  createdAt?: number
}

interface ShippingAddressForm {
  name: string
  phone: string
  city: string
  detail: string
}

interface PaymentIntentContext {
  orderNo: string
  quoteNo: string
  amount: string
  currency: string
  channel: string
  paymentMethod: string
  signature: string
}

function trimText(value: unknown): string {
  return typeof value === 'string' ? value.trim() : ''
}

function parsePendingSplit(raw: unknown): PendingSplit | null {
  if (!raw) return null
  let parsed: any = raw
  if (typeof raw === 'string') {
    try { parsed = JSON.parse(raw) } catch { return null }
  }
  if (parsed && typeof parsed === 'object' && parsed.key && Array.isArray(parsed.lines) && parsed.masterId !== undefined) {
    return {
      masterId: parsed.masterId,
      key: String(parsed.key),
      lines: parsed.lines,
      hash: typeof parsed.hash === 'string' ? parsed.hash : '',
    }
  }
  return null
}

function orderReferenceFromRecord(record: any): string {
  const orderNo = trimText(record?.orderNo)
  const orderNumber = trimText(record?.orderNumber)
  if (orderNo && orderNumber && orderNo !== orderNumber) return ''
  return orderNo || orderNumber
}

function normalizeOrderRecord(record: any, expectedNo: string, expectedQuoteNo?: string): any | null {
  if (!record || typeof record !== 'object') return null
  const expected = trimText(expectedNo)
  if (!expected) return null
  const orderNo = trimText(record.orderNo)
  const orderNumber = trimText(record.orderNumber)
  if (!orderNo && !orderNumber) return null
  if ((orderNo && orderNo !== expected) || (orderNumber && orderNumber !== expected)) return null
  const quoteNo = trimText(expectedQuoteNo)
  const returnedQuoteNo = trimText(record.quoteNo)
  if (quoteNo && returnedQuoteNo && returnedQuoteNo !== quoteNo) return null
  return { ...record, orderNo: expected, orderNumber: expected }
}

function normalizeOrderChannel(channel: unknown): string {
  const raw = String(channel || 'web').trim().toLowerCase().replace(/-/g, '_')
  const aliases: Record<string, string> = {
    web: 'WEB',
    wechat: 'WECHAT',
    mini_program: 'WECHAT',
    miniprogram: 'WECHAT',
    phone: 'PHONE',
    retail: 'RETAIL',
    popup: 'RETAIL',
    family: 'RETAIL',
    tmall: 'TMALL',
    ccp: 'CCP',
    crc: 'CRC',
  }
  return aliases[raw] || raw.toUpperCase()
}

function paymentIntentContext(
  order: any,
  quote: any,
  fallbackChannel: string,
  fallbackCurrency: string,
  paymentMethod: string,
): PaymentIntentContext | null {
  const orderNo = trimText(order?.orderNo)
  const quoteNo = trimText(quote?.quoteNo)
  const orderQuoteNo = trimText(order?.quoteNo)
  // An order may outlive a newer quote on the page. Never pair an order with an unrelated quote.
  const effectiveQuoteNo = orderNo ? orderQuoteNo : quoteNo
  if (!orderNo && !effectiveQuoteNo) return null
  const amountValue = order?.totalAmount ?? quote?.totalAmount
  const currency = String(order?.currency ?? quote?.currency ?? fallbackCurrency ?? '').trim().toUpperCase()
  const channel = String(order?.channel || quote?.channel || fallbackChannel || 'web').trim()
  const signature = JSON.stringify([
    orderNo,
    effectiveQuoteNo,
    amountValue === null || amountValue === undefined ? '' : String(amountValue),
    currency,
    channel,
    paymentMethod,
  ])
  return {
    orderNo,
    quoteNo: effectiveQuoteNo,
    amount: amountValue === null || amountValue === undefined ? '' : String(amountValue),
    currency,
    channel,
    paymentMethod,
    signature,
  }
}

function isRecoveryDenied(error: any): boolean {
  const status = error?.response?.status
  return status === 401 || status === 403
}

function compactId(value?: string | null): string {
  if (!value) return ''
  return value.length > 20 ? `${value.slice(0, 10)}…${value.slice(-6)}` : value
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
  bounded?: boolean
  maison: any
  identities: any[]
  stores: any[]
  products: any[]
  sellingEntities: any[]
  merchants: any[]
  sync?: {
    status?: string
    stale?: boolean
    itemCount?: number
    sources?: string[]
    lastSyncedAt?: string
  }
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

export default function SalesWorkspacePage({ embedded = false }: { embedded?: boolean } = {}) {
  const { t } = useTranslation()
  const { state } = useConsole()
  const qc = useQueryClient()
  const navigate = useNavigate()
  const workspace = state.currentWorkspace
  const isGroup = workspace?.type === 'group'
  const [searchParams] = useSearchParams()
  const deepLinkQuoteNo = (searchParams.get('quoteNo') || '').trim()
  const deepLinkOrderNo = (searchParams.get('orderNo') || '').trim()
  const deepLinkIntentNo = (searchParams.get('intentNo') || '').trim()
  const deepLinkKey = `${deepLinkQuoteNo}|${deepLinkOrderNo}|${deepLinkIntentNo}`
  const workspaceKey = workspace?.id || ''
  const generation = state.generation

  const principal = currentPrincipal()
  const selectionKey = workspaceKey ? `ce:sales:selection:${workspaceKey}` : ''
  const stateKey = workspaceKey ? `ce:sales:state:${workspaceKey}` : ''
  const linesKey = workspaceKey ? `ce:sales:lines:${workspaceKey}` : ''
  const splitKey = workspaceKey ? `ce:sales:split-key:${workspaceKey}` : ''
  const lastOrderKey = workspaceKey ? `ce:sales:last-order:${workspaceKey}` : ''
  const shippingKey = workspaceKey ? `ce:sales:shipping:${workspaceKey}` : ''
  const intentPendingKey = workspaceKey ? `ce:sales:intent-pending:${workspaceKey}` : ''

  const [reference, setReference] = useState<ReferenceState | null>(null)
  const [referenceLoading, setReferenceLoading] = useState(false)
  const [referenceError, setReferenceError] = useState<string | null>(null)
  const [referenceReloadToken, setReferenceReloadToken] = useState(0)
  const [selection, setSelection] = useState<SalesSelection>({
    customerId: '', storeId: '', channel: 'web', sessionId: newKey(),
  })

  const { data: moduleAvailability } = useModuleAvailability()
  const channelsExtended = moduleAvailability?.channelsExtended === true

  // If the gate closes while an extended channel is selected, fall back to the base default.
  useEffect(() => {
    if (!channelsExtended && EXTENDED_CHANNELS.includes(selection.channel)) {
      setSelection((prev) => ({ ...prev, channel: 'web' }))
    }
  }, [channelsExtended, selection.channel])

  const [priceBook, setPriceBook] = useState<any[]>([])
  const [priceError, setPriceError] = useState<string | null>(null)
  const [sku, setSku] = useState('')
  const [quantity, setQuantity] = useState(1)
  const [lineServices, setLineServices] = useState('')
  const [shippingAddress, setShippingAddress] = useState<ShippingAddressForm>({ name: '', phone: '', city: '', detail: '' })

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


  const [intent, setIntent] = useState<any | null>(null)
  const [intentKey, setIntentKey] = useState<string | null>(null)
  const [intentLoading, setIntentLoading] = useState(false)
  const [intentError, setIntentError] = useState<string | null>(null)
  const [paymentMethod, setPaymentMethod] = useState('ALIPAY')

  const [failureType, setFailureType] = useState('TIMEOUT')
  const [continuityDecision, setContinuityDecision] = useState<any | null>(null)
  const [continuityError, setContinuityError] = useState<string | null>(null)
  const [continuityBusy, setContinuityBusy] = useState(false)
  const [continuityOpen, setContinuityOpen] = useState(false)
  const [createdPendingNo, setCreatedPendingNo] = useState<string | null>(null)
  const [basketExpanded, setBasketExpanded] = useState(false)
  const [quoteExpanded, setQuoteExpanded] = useState(false)

  const [selectedIdentityExtra, setSelectedIdentityExtra] = useState<any | null>(null)
  const [selectedStoreExtra, setSelectedStoreExtra] = useState<any | null>(null)
  const [selectedProductExtra, setSelectedProductExtra] = useState<any | null>(null)
  const [customerQuery, setCustomerQuery] = useState('')
  const [storeQuery, setStoreQuery] = useState('')
  const [productQuery, setProductQuery] = useState('')
  const debouncedCustomerQuery = useDebouncedValue(customerQuery, 300)
  const debouncedStoreQuery = useDebouncedValue(storeQuery, 300)
  const debouncedProductQuery = useDebouncedValue(productQuery, 300)

  const hydratedRef = useRef(false)
  const roles = useRoles()
  const canHandleOrder = hasPermission(roles, 'oc:order:handle')
  const canHandlePayment = hasPermission(roles, 'oc:payment:handle')
  const readOnly = !canHandleOrder
  const simulatorEnabled = Boolean((import.meta as any).env?.DEV) || (import.meta as any).env?.VITE_USE_MOCKS === 'true' || (import.meta as any).env?.VITE_PAYMENT_SIMULATOR === 'true'
  const intentStatus = String(intent?.status || '').toUpperCase()
  const paymentNeedsException = Boolean(intent && (intentStatus === 'UNKNOWN' || (intent.allowedActions || []).includes('CREATE_PENDING_CONFIRMATION')))

  const selectedIdentity = useMemo(
    () => reference?.identities.find((i: any) => i.customerId === selection.customerId)
      || (selectedIdentityExtra && selectedIdentityExtra.customerId === selection.customerId ? selectedIdentityExtra : null),
    [reference, selection.customerId, selectedIdentityExtra],
  )
  const selectedStore = useMemo(
    () => reference?.stores.find((s: any) => s.id === selection.storeId)
      || (selectedStoreExtra && selectedStoreExtra.id === selection.storeId ? selectedStoreExtra : null),
    [reference, selection.storeId, selectedStoreExtra],
  )
  const currentHeaders = useMemo(
    () => (workspace ? scopeHeaders(workspace, selectedStore, selection.customerId, selection.sessionId, selectedIdentity) : {}),
    [workspace, selectedStore, selectedIdentity, selection.customerId, selection.sessionId],
  )
  const selectedProduct = useMemo(
    () => (reference?.products || []).find((item) => item.sku === sku)
      || priceBook.find((item) => item.sku === sku)
      || (selectedProductExtra && selectedProductExtra.sku === sku ? selectedProductExtra : null),
    [reference, priceBook, sku, selectedProductExtra],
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

  useEffect(() => {
    if (paymentNeedsException) setContinuityOpen(true)
  }, [paymentNeedsException])

  useEffect(() => {
    if (!simulatorEnabled && paymentNeedsException && !continuityDecision) {
      setFailureType(intentStatus === 'UNKNOWN' ? 'UNKNOWN' : 'UNAVAILABLE')
    }
  }, [simulatorEnabled, paymentNeedsException, intentStatus, continuityDecision])

  const nextPageParam = (lastPage: { page?: number; hasNext?: boolean }) => {
    if (!lastPage?.hasNext) return undefined
    return (typeof lastPage.page === 'number' ? lastPage.page : 0) + 1
  }
  const customerOptionsQuery = useInfiniteQuery({
    queryKey: ['ref-options-customers', workspaceKey, debouncedCustomerQuery],
    queryFn: ({ pageParam }) => referenceApi.options('customers', {
      q: debouncedCustomerQuery.trim() || undefined,
      page: pageParam,
      size: 20,
    }),
    initialPageParam: 0,
    getNextPageParam: nextPageParam,
    enabled: Boolean(reference && !isGroup),
    retry: false,
  })
  const storeOptionsQuery = useInfiniteQuery({
    queryKey: ['ref-options-stores', workspaceKey, selection.channel, debouncedStoreQuery],
    queryFn: ({ pageParam }) => referenceApi.options('stores', {
      q: debouncedStoreQuery.trim() || undefined,
      channel: selection.channel || undefined,
      page: pageParam,
      size: 20,
    }),
    initialPageParam: 0,
    getNextPageParam: nextPageParam,
    enabled: Boolean(reference && !isGroup && selection.channel),
    retry: false,
  })
  const productOptionsQuery = useInfiniteQuery({
    queryKey: ['ref-options-products', workspaceKey, debouncedProductQuery],
    queryFn: ({ pageParam }) => referenceApi.options('products', {
      q: debouncedProductQuery.trim() || undefined,
      page: pageParam,
      size: 20,
    }),
    initialPageParam: 0,
    getNextPageParam: nextPageParam,
    enabled: Boolean(reference && !isGroup),
    retry: false,
  })

  const refreshBasket = useCallback(async (masterId: number | string, headers: Record<string, string>, options: { syncDrafts?: boolean } = {}) => {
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
        next[item.lineId] = options.syncDrafts
          ? String(item.qty ?? 1)
          : (prev[item.lineId] ?? String(item.qty ?? 1))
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
    setContinuityOpen(false)
    setCreatedPendingNo(null)
    setBasketExpanded(false)
    setQuoteExpanded(false)
    setOrderLookupError(null)
    setSelectedIdentityExtra(null)
    setSelectedStoreExtra(null)
    setSelectedProductExtra(null)
    setCustomerQuery('')
    setStoreQuery('')
    setProductQuery('')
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
    setShippingAddress({ name: '', phone: '', city: '', detail: '' })

    const run = async () => {
      const owner = currentPrincipal()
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
          bounded: Boolean(refPayload?.bounded),
          maison,
          identities,
          stores,
          products,
          sellingEntities: maison?.sellingEntities || [],
          merchants: maison?.merchants || [],
          sync: refPayload?.sync || undefined,
        }
        setReference(nextRef)
        if (!sku && products.length > 0) setSku(products[0].sku)
        else if (!sku && priceRows.length > 0) setSku(priceRows[0].sku)

        const savedSel = readSalesRecord<Partial<SalesSelection>>(selectionKey, owner) || {}
        let restoredIdentity = identities.find((i: any) => i.customerId === savedSel.customerId) || null
        if (!restoredIdentity && savedSel.customerId && savedSel.customerId !== '__guest__') {
          try {
            const resolved: any = await referenceApi.options('customers', { q: savedSel.customerId, size: 5 })
            restoredIdentity = (resolved?.items || []).find((i: any) => i.customerId === savedSel.customerId) || null
          } catch { /* fall back to initial option */ }
        }
        if (cancelled) return
        let restoredStore = stores.find((s: any) => s.id === savedSel.storeId) || null
        if (!restoredStore && savedSel.storeId) {
          try {
            const resolved: any = await referenceApi.options('stores', {
              q: savedSel.storeId,
              channel: savedSel.channel || undefined,
              size: 5,
            })
            restoredStore = (resolved?.items || []).find((s: any) => s.id === savedSel.storeId) || null
          } catch { /* fall back to first store of channel */ }
        }
        if (cancelled) return
        const savedCustomerValid = savedSel.customerId === '__guest__' || Boolean(restoredIdentity)
        let customerId = savedSel.customerId && savedCustomerValid
          ? savedSel.customerId
          : (identities[0]?.customerId || '__guest__')
        if (customerId !== '__guest__' && !restoredIdentity) {
          restoredIdentity = identities.find((i: any) => i.customerId === customerId) || null
        }
        const persistedSessionId = savedSel.sessionId || newKey()
        let channel = savedSel.channel || 'web'
        const store = restoredStore || stores.find((s: any) => s.channel === channel) || stores[0] || null
        if (store) channel = store.channel || channel
        const nextSel: SalesSelection = {
          customerId,
          storeId: store?.id || '',
          channel,
          sessionId: persistedSessionId,
        }
        setSelection(nextSel)
        setSelectedIdentityExtra(restoredIdentity)
        setSelectedStoreExtra(restoredStore || store)
        writeSalesRecord(selectionKey, nextSel, owner)
        const savedShipping = readSalesRecord<Partial<ShippingAddressForm>>(shippingKey, owner)
        if (savedShipping) {
          setShippingAddress({
            name: trimText(savedShipping.name),
            phone: trimText(savedShipping.phone),
            city: trimText(savedShipping.city),
            detail: trimText(savedShipping.detail),
          })
        }

        const headers = workspace ? scopeHeaders(workspace, store, customerId, persistedSessionId, restoredIdentity) : {}
        let savedState: any = readSalesRecord<any>(stateKey, owner) || {}
        const hasDeepLink = Boolean(deepLinkQuoteNo || deepLinkOrderNo || deepLinkIntentNo)
        if (hasDeepLink) {
          savedState = {}
          if (deepLinkQuoteNo) savedState.quoteNo = deepLinkQuoteNo
          if (deepLinkOrderNo) savedState.orderNo = deepLinkOrderNo
          if (deepLinkIntentNo) savedState.intentNo = deepLinkIntentNo
        }
        const lastOrderRecord = readSalesRecord<any>(lastOrderKey, owner)
        const lastOrder = hasDeepLink ? '' : (
          typeof lastOrderRecord === 'string'
            ? lastOrderRecord
            : (trimText(lastOrderRecord?.orderNo) || trimText(lastOrderRecord?.value))
        )
        const restoredOrderNo = savedState.orderNo || lastOrder || ''
        const restoredParts: string[] = []
        const restoreFailures: string[] = []
        let recoveryStopped = false
        let masterRead = false

        if (savedState.masterId) {
          try {
            const cart = await cartApi.get(savedState.masterId, headers)
            const items = await cartApi.items(savedState.masterId, headers)
            if (!cancelled) {
              setMaster(cart)
              setMasterItems(items || [])
              const savedLines = readSalesRecord<Record<string, LineSelection>>(linesKey, owner) || {}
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
              restoredParts.push(t('commerce.basketSection'))
            }
            masterRead = true
            try {
              const linkRows = await cartApi.lineLinks(savedState.masterId, headers)
              if (!cancelled) setLinks(linkRows || [])
            } catch (linkErr: any) {
              if (isRecoveryDenied(linkErr)) recoveryStopped = true
            }
          } catch (err: any) {
            if (isRecoveryDenied(err)) recoveryStopped = true
            if (!cancelled && !isStaleError(err)) restoreFailures.push(t('commerce.basketSection'))
          }
        }
        // Recover an already-sent partial checkout with its original Idempotency-Key and body.
        // This covers a committed split whose response was lost before the page saved checkoutId.
        const pendingSplit = parsePendingSplit(readSalesRecord<Record<string, any>>(splitKey, owner))
        if (!recoveryStopped && masterRead && pendingSplit && savedState.masterId
            && String(pendingSplit.masterId) === String(savedState.masterId)) {
          try {
            const recoveredCheckout = await cartApi.splitCheckout(savedState.masterId, pendingSplit.lines, headers, pendingSplit.key)
            removeSalesRecord(splitKey, owner)
            if (!cancelled) {
              setCheckout(recoveredCheckout)
              const recoveredItems = await cartApi.items(recoveredCheckout.id, headers)
              if (!cancelled) setCheckoutItems(recoveredItems || [])
              try {
                const recoveredLinks = await cartApi.lineLinks(recoveredCheckout.id, headers)
                if (!cancelled) setLinks(recoveredLinks || [])
              } catch (linkErr: any) {
                if (isRecoveryDenied(linkErr)) recoveryStopped = true
              }
              const refreshedMaster = await cartApi.get(savedState.masterId, headers)
              if (!cancelled) setMaster(refreshedMaster)
              const refreshedItems = await cartApi.items(savedState.masterId, headers)
              if (!cancelled) {
                setMasterItems(refreshedItems || [])
                setLineSelection((prev) => {
                  const next: Record<string, LineSelection> = {}
                  for (const item of refreshedItems || []) {
                    const existing = prev[item.lineId]
                    next[item.lineId] = existing
                      ? { selected: existing.selected, qty: Math.min(Math.max(existing.qty, 1), item.qty || 1) }
                      : { selected: true, qty: item.qty || 1 }
                  }
                  return next
                })
                setLineQtyDraft(() => {
                  const next: Record<string, string> = {}
                  for (const item of refreshedItems || []) next[item.lineId] = String(item.qty ?? 1)
                  return next
                })
                restoredParts.push(t('commerce.checkoutId'))
                setBasketNotice(t('commerce.splitSuccess') + ': ' + recoveredCheckout.cartNo)
              }
            }
          } catch (err: any) {
            if (isRecoveryDenied(err)) recoveryStopped = true
            if (!cancelled && !isStaleError(err)) {
              restoreFailures.push(t('commerce.checkoutId'))
              setBasketError(apiErrorMessage(err, t, 'commerce.splitFailed'))
            }
          }
        }
        if (!recoveryStopped && savedState.checkoutId) {
          try {
            const cart = await cartApi.get(savedState.checkoutId, headers)
            if (!cancelled) {
              setCheckout(cart)
              const items = await cartApi.items(savedState.checkoutId, headers)
              if (!cancelled) setCheckoutItems(items || [])
              try {
                const linkRows = await cartApi.lineLinks(savedState.checkoutId, headers)
                if (!cancelled) setLinks(linkRows || [])
              } catch (linkErr: any) {
                if (isRecoveryDenied(linkErr)) recoveryStopped = true
              }
              restoredParts.push(t('commerce.checkoutId'))
            }
          } catch (err: any) {
            if (isRecoveryDenied(err)) recoveryStopped = true
            if (!cancelled) restoreFailures.push(t('commerce.checkoutId'))
          }
        }
        if (!recoveryStopped && savedState.quoteNo) {
          try {
            const restoredQuote = await quoteApi.get(savedState.quoteNo, { headers })
            if (!cancelled) {
              setQuote(restoredQuote)
              restoredParts.push(t('commerce.quoteSection'))
            }
          } catch (err: any) {
            if (isRecoveryDenied(err)) recoveryStopped = true
            if (!cancelled) {
              setQuote(null)
              restoreFailures.push(t('commerce.quoteSection'))
            }
          }
        }
        if (!recoveryStopped && restoredOrderNo) {
          setSavedOrderNo(restoredOrderNo)
          try {
            const restoredOrder = await commerceOrderApi.get(restoredOrderNo, { headers })
            const acceptedOrder = normalizeOrderRecord(restoredOrder, restoredOrderNo, savedState.quoteNo)
            if (!acceptedOrder) throw new Error('ORDER_REFERENCE_MISMATCH')
            if (!cancelled) {
              setOrder(acceptedOrder)
              restoredParts.push(t('commerce.orderReadback'))
            }
          } catch (err: any) {
            if (isRecoveryDenied(err)) recoveryStopped = true
            if (!cancelled) restoreFailures.push(t('commerce.orderReadback'))
          }
        }
        // Restore payment intent by saved intentNo first, then by original order/quote reference.
        if (!recoveryStopped && !cancelled) {
          try {
            let restoredIntent: any = null
            if (savedState.intentNo) {
              try {
                restoredIntent = await paymentIntentApi.get(savedState.intentNo)
              } catch (err: any) {
                if (isRecoveryDenied(err)) throw err
                restoredIntent = null
              }
            }
            if (restoredIntent && (
              (restoredOrderNo && trimText(restoredIntent.orderNo) && trimText(restoredIntent.orderNo) !== restoredOrderNo)
              || (!restoredOrderNo && savedState.quoteNo && trimText(restoredIntent.quoteNo) && trimText(restoredIntent.quoteNo) !== savedState.quoteNo)
            )) {
              restoredIntent = null
            }
            if (!restoredIntent && (restoredOrderNo || savedState.quoteNo)) {
              const intents = await paymentIntentApi.list({
                orderNo: restoredOrderNo || undefined,
                quoteNo: restoredOrderNo ? undefined : (savedState.quoteNo || undefined),
              })
              restoredIntent = (intents || []).find((item: any) => {
                if (String(item.status) === 'CLOSED') return false
                if (restoredOrderNo && trimText(item.orderNo) && trimText(item.orderNo) !== restoredOrderNo) return false
                if (!restoredOrderNo && savedState.quoteNo && trimText(item.quoteNo)
                    && trimText(item.quoteNo) !== savedState.quoteNo) return false
                return true
              }) || null
            }
            if (restoredIntent && !cancelled) {
              setIntent(restoredIntent)
              const pendingIntent = readSalesRecord<PendingIntentRecord>(intentPendingKey, owner)
              setIntentKey(savedState.intentKey || pendingIntent?.key || null)
              restoredParts.push(t('commerce.paymentSection'))
              if (!savedState.orderNo && restoredIntent.orderNo) {
                try {
                  const relatedOrder = await commerceOrderApi.get(restoredIntent.orderNo, { headers })
                  const acceptedRelated = normalizeOrderRecord(relatedOrder, restoredIntent.orderNo, restoredIntent.quoteNo)
                  if (!cancelled && acceptedRelated) {
                    setOrder(acceptedRelated)
                    setSavedOrderNo(trimText(restoredIntent.orderNo))
                    restoredParts.push(t('commerce.orderReadback'))
                  }
                } catch (relatedErr: any) {
                  if (isRecoveryDenied(relatedErr)) recoveryStopped = true
                }
              }
              if (!savedState.quoteNo && restoredIntent.quoteNo) {
                try {
                  const relatedQuote = await quoteApi.get(restoredIntent.quoteNo, { headers })
                  if (!cancelled) {
                    setQuote(relatedQuote)
                    restoredParts.push(t('commerce.quoteSection'))
                  }
                } catch (relatedErr: any) {
                  if (isRecoveryDenied(relatedErr)) recoveryStopped = true
                }
              }
            }
          } catch (err: any) {
            if (isRecoveryDenied(err)) recoveryStopped = true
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
    return () => { cancelled = true }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [workspaceKey, isGroup, generation, referenceReloadToken, deepLinkKey])

  useEffect(() => {
    if (!workspaceKey || (!selection.customerId && !selection.storeId)) return
    writeSalesRecord(selectionKey, selection, principal)
  }, [workspaceKey, selectionKey, selection, principal])

  useEffect(() => {
    if (!workspaceKey || !hydratedRef.current) return
    writeSalesRecord(linesKey, lineSelection, principal)
  }, [workspaceKey, linesKey, lineSelection, principal])

  useEffect(() => {
    if (!workspaceKey || !hydratedRef.current) return
    writeSalesRecord(shippingKey, shippingAddress, principal)
  }, [workspaceKey, shippingKey, shippingAddress, principal])

  useEffect(() => {
    if (!workspaceKey || !hydratedRef.current) return
    writeSalesRecord(stateKey, {
      masterId: master?.id || null,
      checkoutId: checkout?.id || null,
      quoteNo: quote?.quoteNo || null,
      orderNo: order?.orderNo || savedOrderNo || null,
      intentNo: intent?.intentNo || null,
      intentKey: intentKey || null,
    }, principal)
  }, [workspaceKey, stateKey, master, checkout, quote, order, savedOrderNo, intent, intentKey, principal])

  const lookupOrder = useCallback(async (orderNo: string, headers?: Record<string, string>) => {
    const expectedNo = trimText(orderNo)
    if (!expectedNo) return
    setOrderLoading(true)
    setOrderLookupError(null)
    try {
      const found = await commerceOrderApi.get(expectedNo, { headers: headers || currentHeaders })
      const accepted = normalizeOrderRecord(found, expectedNo)
      if (!accepted) throw new Error('ORDER_REFERENCE_MISMATCH')
      setOrder(accepted)
      setSavedOrderNo(accepted.orderNo)
      writeSalesRecord(lastOrderKey, { orderNo: accepted.orderNo }, currentPrincipal())
      try {
        const intents = await paymentIntentApi.list({ orderNo: accepted.orderNo })
        const latest = (intents || []).find((item: any) =>
          String(item.status) !== 'CLOSED'
          && (!trimText(item.orderNo) || trimText(item.orderNo) === accepted.orderNo)
        ) || null
        setIntent(latest)
        const pendingIntent = readSalesRecord<PendingIntentRecord>(intentPendingKey, currentPrincipal())
        setIntentKey(latest ? (pendingIntent?.key || null) : null)
      } catch { /* payment intent readback is optional */ }
    } catch (err: any) {
      if (!isStaleError(err)) {
        setOrderLookupError(apiErrorMessage(err, t, 'commerce.orderLookupFailed'))
      }
    } finally {
      setOrderLoading(false)
    }
  }, [t, currentHeaders, lastOrderKey, intentPendingKey])

  const handleChannelChange = (channel: string) => {
    const localStore = (reference?.stores || []).find((s: any) => s.channel === channel) || null
    if (localStore) {
      setSelectedStoreExtra(localStore)
      setSelection((prev) => ({ ...prev, channel, storeId: localStore.id || prev.storeId }))
      return
    }
    setSelectedStoreExtra(null)
    setSelection((prev) => ({ ...prev, channel }))
    setStoreQuery('')
    void referenceApi.options('stores', { channel, size: 20 }).then((res) => {
      const first = (res?.items || [])[0]
      if (!first?.id) return
      setSelectedStoreExtra(first)
      setSelection((prev) => (prev.channel === channel ? { ...prev, storeId: first.id } : prev))
    }).catch(() => undefined)
  }

  const performNewOrder = () => {
    setSelection((prev) => ({ ...prev, sessionId: newKey() }))
    setMaster(null)
    setMasterItems([])
    setLineSelection({})
    setLineQtyDraft({})
    setLinks([])
    setCheckout(null)
    setCheckoutItems([])
    setQuote(null)
    setQuoteStale(false)
    setOrder(null)
    setSavedOrderNo('')
    setIntent(null)
    setIntentKey(null)
    setContinuityDecision(null)
    setQuantity(1)
    setLineServices('')
    setBasketError(null)
    setBasketNotice(t('commerce.newOrderStarted'))
    setRestoreWarning(null)
    setQuoteError(null)
    setOrderError(null)
    setOrderNotice(null)
    setOrderLookupError(null)
    setIntentError(null)
    setContinuityError(null)
    setContinuityOpen(false)
    setCreatedPendingNo(null)
    setBasketExpanded(false)
    setQuoteExpanded(false)
    const owner = currentPrincipal()
    removeSalesRecord(stateKey, owner)
    removeSalesRecord(linesKey, owner)
    removeSalesRecord(splitKey, owner)
    removeSalesRecord(lastOrderKey, owner)
    removeSalesRecord(intentPendingKey, owner)
  }

  const handleNewOrder = () => {
    if (!canHandleOrder) return
    const hasActiveFlow = Boolean(master || checkout || quote || order || intent || savedOrderNo || continuityDecision || continuityOpen)
    if (!hasActiveFlow) {
      performNewOrder()
      return
    }
    setConfirmState({
      title: t('commerce.newOrderConfirmTitle'),
      message: t('commerce.newOrderConfirmMessage'),
      danger: false,
      onConfirm: performNewOrder,
    })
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
      const owner = currentPrincipal()
      removeSalesRecord(stateKey, owner)
      removeSalesRecord(splitKey, owner)
      removeSalesRecord(intentPendingKey, owner)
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

  const performSplitCheckout = async (lines: any[], pending?: PendingSplit | null) => {
    if (!master || !canHandleOrder) return
    setBasketBusy(true)
    setBasketError(null)
    setBasketNotice(null)
    const owner = currentPrincipal()
    try {
      const stored = pending || parsePendingSplit(readSalesRecord<Record<string, any>>(splitKey, owner))
      const reusable = stored && String(stored.masterId) === String(master.id) ? stored : null
      const payloadLines = reusable ? reusable.lines : lines
      const contentHash = JSON.stringify(payloadLines)
      let key = reusable ? reusable.key : null
      if (!key) {
        key = newKey()
        const pendingRecord: PendingSplit = {
          masterId: master.id,
          key,
          lines: payloadLines,
          hash: contentHash,
        }
        writeSalesRecord(splitKey, pendingRecord, owner)
      }
      const createdCheckout = await cartApi.splitCheckout(master.id, payloadLines, currentHeaders, key)
      await refreshBasket(master.id, currentHeaders, { syncDrafts: true })
      await refreshCheckout(createdCheckout.id, currentHeaders)
      removeSalesRecord(splitKey, owner)
      setCheckout(createdCheckout)
      setQuote(null)
      setQuoteStale(false)
      setLineSelection({})
      setBasketNotice(t('commerce.splitSuccess') + ': ' + createdCheckout.cartNo)
    } catch (err: any) {
      if (!isStaleError(err)) {
        setBasketError(apiErrorMessage(err, t, 'commerce.splitFailed'))
        await refreshBasket(master.id, currentHeaders, { syncDrafts: true }).catch(() => undefined)
      }
    } finally {
      setBasketBusy(false)
    }
  }

  const handleSplitCheckout = async () => {
    if (!master || !canHandleOrder) return
    const pending = parsePendingSplit(readSalesRecord<Record<string, any>>(splitKey, currentPrincipal()))
    if (pending && String(pending.masterId) === String(master.id)) {
      await performSplitCheckout([], pending)
      return
    }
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
      const refreshedNo = trimText(refreshed?.quoteNo)
      if (refreshedNo && refreshedNo !== quote.quoteNo) return
      setQuote(refreshed)
    } catch { /* keep last known quote view */ }
  }

  const handleCreateOrder = async () => {
    if (!quote || quoteStale || !canHandleOrder) return
    setOrderLoading(true)
    setOrderError(null)
    setOrderNotice(null)
    try {
      const orderCartNo = trimText(quote.checkoutCartId) || trimText(checkout?.cartNo)
      if (!orderCartNo) throw new Error('ORDER_CONTEXT_MISSING')
      const owner = currentPrincipal()
      const keyStore = `ce:sales:order-key:${workspaceKey}:${quote.quoteNo}`
      const existingKeyRecord = readSalesRecord<{ key?: string; value?: string }>(keyStore, owner)
      const idempotencyKey = trimText(existingKeyRecord?.key) || trimText(existingKeyRecord?.value) || newKey()
      writeSalesRecord(keyStore, { key: idempotencyKey }, owner)
      const orderChannel = normalizeOrderChannel(quote.channel || selection.channel || 'web')

      // Platform #39 checkout contract: only cartId, shippingAddress (allowed address fields)
      // and optional draft/posId/invoice/corporateFields are accepted by the strict binder.
      const shippingPayload: Record<string, string> = {}
      const shippingName = trimText(shippingAddress.name)
        || trimText(selectedIdentity?.displayName)
        || trimText(selectedIdentity?.customerId)
      if (shippingName) shippingPayload.name = shippingName
      const shippingPhone = trimText(shippingAddress.phone)
      if (shippingPhone) shippingPayload.phone = shippingPhone
      const shippingCity = trimText(shippingAddress.city)
      if (shippingCity) shippingPayload.city = shippingCity
      const shippingDetail = trimText(shippingAddress.detail)
      if (shippingDetail) shippingPayload.detail = shippingDetail
      const boutiqueCode = trimText(selectedStore?.code) || trimText(quote.boutiqueCode) || trimText(quote.storeCode)
      if (boutiqueCode) shippingPayload.boutiqueCode = boutiqueCode

      const payload = {
        cartId: orderCartNo,
        shippingAddress: shippingPayload,
        draft: true,
      }
      const created = await commerceOrderApi.create(payload, idempotencyKey, {
        headers: { ...currentHeaders, 'X-Channel': orderChannel },
      })
      const createdNo = orderReferenceFromRecord(created)
      if (!createdNo) {
        throw new Error('ORDER_REFERENCE_MISSING')
      }
      const normalizedCreated = normalizeOrderRecord(created, createdNo, quote.quoteNo)
      if (!normalizedCreated) {
        throw new Error('ORDER_REFERENCE_MISMATCH')
      }
      const enriched = {
        ...normalizedCreated,
        orderNo: createdNo,
        orderNumber: createdNo,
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
      setSavedOrderNo(createdNo)
      writeSalesRecord(lastOrderKey, { orderNo: createdNo }, owner)
      if (normalizedCreated.status === 'REJECTED') {
        setOrderNotice(t('commerce.orderRejected'))
      } else if (normalizedCreated.status === 'PENDING_REVIEW' || normalizedCreated.status === 'RISK_UNAVAILABLE') {
        setOrderNotice(t('commerce.orderRiskPending'))
      }
      try {
        const full = await commerceOrderApi.get(createdNo, { headers: currentHeaders })
        const acceptedFull = normalizeOrderRecord(full, createdNo, quote.quoteNo)
        if (acceptedFull) {
          // Wrong-number or wrong-quote readback never overwrites the validated create receipt.
          setOrder({
            ...enriched,
            ...acceptedFull,
            orderNo: createdNo,
            orderNumber: createdNo,
            quoteNo: quote.quoteNo,
            cartId: enriched.cartId,
            checkoutCartId: enriched.checkoutCartId,
          })
        }
      } catch { /* fall back to the validated create receipt */ }
      await handleCreateQuoteAfterOrder()
    } catch (err: any) {
      if (isStaleError(err)) return
      if (['ORDER_REFERENCE_MISSING', 'ORDER_REFERENCE_MISMATCH', 'ORDER_CONTEXT_MISSING'].includes(String(err?.message))) {
        setOrderError(t('commerce.orderFailed'))
        return
      }
      const data = err?.response?.data
      const responseOrderNo = orderReferenceFromRecord(data)
      const acceptedErrorOrder = responseOrderNo
        ? normalizeOrderRecord(data, responseOrderNo, quote.quoteNo)
        : null
      if (acceptedErrorOrder) {
        const owner = currentPrincipal()
        const acceptedNo = acceptedErrorOrder.orderNo
        setOrder({
          ...acceptedErrorOrder,
          quoteNo: quote.quoteNo,
          cartId: quote.cartId || master?.cartNo,
          checkoutCartId: quote.checkoutCartId || checkout?.cartNo,
          totalAmount: acceptedErrorOrder.totalAmount ?? quote.totalAmount,
          currency: acceptedErrorOrder.currency ?? quote.currency,
          items: (quote.lines || []).map((line: any) => ({
            sku: line.sku, quantity: line.quantity, unitPrice: line.unitPrice,
            lineTotal: line.lineTotal, currency: line.currency,
          })),
        })
        setIntent(null)
        setIntentKey(null)
        setSavedOrderNo(acceptedNo)
        writeSalesRecord(lastOrderKey, { orderNo: acceptedNo }, owner)
        setOrderNotice(acceptedErrorOrder.status === 'REJECTED' ? t('commerce.orderRejected') : t('commerce.orderRiskPending'))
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
    if (order && !trimText(order.orderNo)) {
      setIntentError(t('commerce.paymentRequiresContext'))
      return
    }
    const context = paymentIntentContext(order, quote, selection.channel, transactionCurrency, paymentMethod)
    if (!context) {
      setIntentError(t('commerce.paymentRequiresContext'))
      return
    }
    setIntentLoading(true)
    setIntentError(null)
    const owner = currentPrincipal()
    const pendingIntent = readSalesRecord<PendingIntentRecord>(intentPendingKey, owner)
    const stableKey = (pendingIntent && pendingIntent.signature === context.signature && trimText(pendingIntent.key))
      || newKey()
    // Persist the idempotency key before any network call so lost responses, query failures
    // and refreshes keep using the same logical payment command key.
    writeSalesRecord(intentPendingKey, {
      key: stableKey,
      signature: context.signature,
      orderNo: context.orderNo || undefined,
      quoteNo: context.quoteNo || undefined,
      createdAt: pendingIntent?.signature === context.signature && pendingIntent.createdAt
        ? pendingIntent.createdAt
        : Date.now(),
    }, owner)
    setIntentKey(stableKey)
    try {
      // Recover an existing active intent first so refresh/expired quote cannot create a duplicate payment.
      if (context.orderNo || context.quoteNo) {
        try {
          const existing = await paymentIntentApi.list({
            orderNo: context.orderNo || undefined,
            quoteNo: context.quoteNo || undefined,
          })
          const reusable = (existing || []).find((item: any) => {
            if (String(item.status) === 'CLOSED') return false
            if (context.orderNo && trimText(item.orderNo) && trimText(item.orderNo) !== context.orderNo) return false
            if (context.quoteNo && trimText(item.quoteNo) && trimText(item.quoteNo) !== context.quoteNo) return false
            return true
          })
          if (reusable) {
            setIntent(reusable)
            return
          }
        } catch (err: any) {
          if (isStaleError(err)) return
          if (isRecoveryDenied(err)) {
            // Permission denial is not an uncertain outcome: stop without attempting a new write.
            setIntentError(apiErrorMessage(err, t, 'commerce.intentFailed'))
            return
          }
          // Network/5xx query failure is uncertain; continue with the persisted key so the
          // create endpoint can replay the original committed intent idempotently.
        }
      }
      const body: Record<string, any> = {
        amount: context.amount,
        currency: context.currency,
        channel: context.channel,
        paymentMethod: context.paymentMethod,
        policyReleaseId: order?.policyReleaseId ?? quote?.policyReleaseId,
        policyVersion: order?.policyVersion ?? quote?.policyVersion,
      }
      if (context.orderNo) body.orderNo = context.orderNo
      if (context.quoteNo) body.quoteNo = context.quoteNo
      const created = await paymentIntentApi.create(body, stableKey)
      if (!created || typeof created !== 'object') throw new Error('PAYMENT_INTENT_EMPTY')
      const returnedOrderNo = trimText(created.orderNo)
      const returnedQuoteNo = trimText(created.quoteNo)
      if ((context.orderNo && returnedOrderNo && returnedOrderNo !== context.orderNo)
          || (context.quoteNo && returnedQuoteNo && returnedQuoteNo !== context.quoteNo)) {
        throw new Error('PAYMENT_INTENT_MISMATCH')
      }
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
    setCreatedPendingNo(null)
    try {
      const orderNo = trimText(order?.orderNo)
      const quoteNo = orderNo ? trimText(order?.quoteNo) : trimText(quote?.quoteNo)
      const decision = await continuityApi.evaluate({
        failureType,
        quoteNo: quoteNo || undefined,
        orderNo: orderNo || undefined,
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
    const pendingOrderNo = trimText(order?.orderNo)
    const pendingQuoteNo = pendingOrderNo ? trimText(order?.quoteNo) : trimText(quote?.quoteNo)
    if (!pendingQuoteNo && !pendingOrderNo) {
      setContinuityError(t('commerce.contextRequiredForPending', { defaultValue: 'A quote or order reference is required before creating a pending confirmation request.' }))
      return
    }
    if (!continuityDecision.requiresPendingConfirmation) {
      setContinuityError(t('commerce.pendingNotAllowed'))
      return
    }
    setContinuityBusy(true)
    setContinuityError(null)
    setCreatedPendingNo(null)
    try {
      const created = await continuityApi.create({
        failureType,
        quoteNo: pendingQuoteNo || undefined,
        orderNo: pendingOrderNo || undefined,
        message: continuityDecision?.message,
      }, `pnd-${workspaceKey}-${pendingQuoteNo || pendingOrderNo}-${failureType}`)
      setContinuityDecision(created.decision || continuityDecision)
      setCreatedPendingNo(created.requestNo || null)
      await Promise.all([
        qc.invalidateQueries({ queryKey: ['continuity-pending-requests'] }),
        qc.invalidateQueries({ queryKey: ['portal', 'continuity'] }),
      ])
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
        {!embedded && <PageHeader eyebrow={t('menu.tradeManagement')} title={t('commerce.title')} />}
        <div className="rounded-md border border-status-warning-border bg-status-warning-bg p-5 text-sm text-status-warning flex gap-2">
          <AlertTriangle className="w-5 h-5 flex-shrink-0" />
          <span>{t('commerce.groupRestricted')}</span>
        </div>
      </div>
    )
  }

  const customerPages = customerOptionsQuery.data?.pages || []
  const customerBase = customerOptionsQuery.data
    ? customerPages.flatMap((page) => page.items || [])
    : (debouncedCustomerQuery.trim() ? [] : (reference?.identities || []))
  const customerMap = new Map<string, any>()
  if (!debouncedCustomerQuery.trim() && selectedIdentity) customerMap.set(selectedIdentity.customerId, selectedIdentity)
  for (const item of customerBase) {
    if (item?.customerId) customerMap.set(item.customerId, item)
  }
  const customerOptionItems = Array.from(customerMap.values())
  const customerSelectOptions: Array<{ value: string; label: string; hint?: string }> = customerOptionItems.map((identity: any) => ({
    value: identity.customerId,
    label: identity.displayName || identity.customerId,
    hint: `${identity.type || 'customer'} · ${identity.customerId}`,
  }))
  if (!debouncedCustomerQuery.trim() && !customerOptionItems.some((identity: any) => identity.customerId === '__guest__')) {
    customerSelectOptions.push({ value: '__guest__', label: t('commerce.guestCustomer') })
  }
  const selectedCustomerLabel = selection.customerId === '__guest__'
    ? t('commerce.guestCustomer')
    : selectedIdentity
      ? `${selectedIdentity.displayName || selectedIdentity.customerId} · ${selectedIdentity.type || 'customer'} · ${selectedIdentity.customerId}`
      : selection.customerId
  const customerTotal = customerPages[0]?.total
  const customerHasNext = Boolean(customerPages[customerPages.length - 1]?.hasNext)

  const storePages = storeOptionsQuery.data?.pages || []
  const storeBase = (storeOptionsQuery.data
    ? storePages.flatMap((page) => page.items || [])
    : (debouncedStoreQuery.trim() ? [] : (reference?.stores || []).filter((s: any) => s.channel === selection.channel)))
    .filter((s: any) => !selection.channel || s.channel === selection.channel)
  const storeMap = new Map<string, any>()
  if (!debouncedStoreQuery.trim() && selectedStore) storeMap.set(selectedStore.id, selectedStore)
  for (const item of storeBase) {
    if (item?.id) storeMap.set(item.id, item)
  }
  const storeOptionItems = Array.from(storeMap.values())
  const storeSelectOptions = storeOptionItems.map((store: any) => ({
    value: store.id,
    label: store.name || store.id,
    hint: `${store.code || ''} · ${store.id}`.trim(),
  }))
  const selectedStoreLabel = selectedStore
    ? `${selectedStore.name || selectedStore.id} · ${selectedStore.code || ''} · ${selectedStore.id}`.replace(/ ·  · /g, ' · ')
    : selection.storeId
  const storeTotal = storePages[0]?.total
  const storeHasNext = Boolean(storePages[storePages.length - 1]?.hasNext)

  const productPages = productOptionsQuery.data?.pages || []
  const productBase = productOptionsQuery.data
    ? productPages.flatMap((page) => page.items || [])
    : (debouncedProductQuery.trim() ? [] : (reference?.products?.length ? reference.products : priceBook.slice(0, 20)))
  const productMap = new Map<string, any>()
  if (!debouncedProductQuery.trim() && selectedProduct) productMap.set(selectedProduct.sku, selectedProduct)
  for (const item of productBase) {
    if (item?.sku) productMap.set(item.sku, item)
  }
  const productOptionItems = Array.from(productMap.values())
  const productSelectOptions = productOptionItems.map((item: any) => ({
    value: item.sku,
    label: `${item.sku} · ${item.productName || item.name || ''}`,
    hint: formatMoney(item.unitPrice, item.currency),
  }))
  const selectedProductLabel = selectedProduct
    ? `${selectedProduct.sku} · ${selectedProduct.productName || selectedProduct.name || ''} · ${formatMoney(selectedProduct.unitPrice, selectedProduct.currency)}`
    : sku
  const productTotal = productPages[0]?.total
  const productHasNext = Boolean(productPages[productPages.length - 1]?.hasNext)
  const lineLinksForDisplay = links || []
  const canQuote = Boolean(master && checkout && canHandleOrder && !quoteStale)
  const canCreateIntent = Boolean(canHandlePayment && (quote || order) && !['REJECTED', 'PENDING_REVIEW', 'RISK_UNAVAILABLE'].includes(String(order?.status || '')))
  const orderKeyRecord = quote?.quoteNo
    ? readSalesRecord<{ key?: string; value?: string }>(`ce:sales:order-key:${workspaceKey}:${quote.quoteNo}`, principal)
    : null
  const displayedOrderKey = trimText(orderKeyRecord?.key) || trimText(orderKeyRecord?.value) || '—'
  const hasOrderContext = Boolean(quote?.quoteNo || order?.orderNo)
  const decisionMatches = Boolean(continuityDecision && continuityDecision.failureType === failureType)
  const canCreatePending = Boolean(canHandleOrder && decisionMatches && continuityDecision?.requiresPendingConfirmation && hasOrderContext)
  const exceptionVisible = Boolean(hasOrderContext && (paymentNeedsException || (simulatorEnabled && continuityOpen)))
  const basketCollapsed = Boolean(intent) && !basketExpanded && !basketError
  const quoteCollapsed = Boolean(intent) && !quoteExpanded && !quoteError && !orderError
  const guidanceStepKey = !master
    ? 'basket'
    : !checkout
      ? 'checkout'
      : (!quote || quoteStale)
        ? 'quote'
        : !order
          ? 'order'
          : 'payment'
  const paymentHint = !intent
    ? t('commerce.nextPayment')
    : paymentNeedsException
      ? t('commerce.nextContinuity')
      : ['CREATED', 'PROCESSING'].includes(intentStatus)
        ? t('commerce.nextPaymentPending')
        : t('commerce.nextAllDone')
  const flowSteps = [
    { key: 'basket', label: t('commerce.stepBasket'), done: Boolean(master), current: !master, detail: compactId(master?.cartNo), hint: t('commerce.nextBasket') },
    { key: 'checkout', label: t('commerce.stepCheckout'), done: Boolean(checkout), current: Boolean(master) && !checkout, detail: compactId(checkout?.cartNo), hint: t('commerce.nextCheckout') },
    { key: 'quote', label: t('commerce.stepQuote'), done: Boolean(quote && !quoteStale), current: Boolean(checkout) && (!quote || quoteStale), detail: quote ? `${compactId(quote.quoteNo)}${quoteStale ? ` · ${t('commerce.quoteStale')}` : ''}` : '', hint: t('commerce.nextQuote') },
    { key: 'order', label: t('commerce.stepOrder'), done: Boolean(order), current: Boolean(quote && quote.status === 'ACTIVE' && !order), detail: order ? compactId(order.orderNo) : '', hint: t('commerce.nextOrder') },
    { key: 'payment', label: t('commerce.stepPayment'), done: Boolean(intent), current: Boolean(order || quote) && !intent, detail: intent ? `${compactId(intent.intentNo)}${intent.status ? ` · ${statusLabel(intent.status, 'commerce.intentStatuses')}` : ''}` : '', hint: paymentHint },
  ].map((step) => ({ ...step, hintActive: step.key === guidanceStepKey }))
  const activeFlowSection = !master || !checkout ? 'basket' : ((!quote || quoteStale) || !order) ? 'quote' : !intent ? 'payment' : 'completed'

  return (
    <div className="space-y-4">
      {!embedded && (
        <PageHeader
          eyebrow={t('menu.tradeManagement')}
          title={t('commerce.title')}
        />
      )}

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
          <div className="flex flex-wrap items-center gap-2">
            <Button
              id="sales-new-order"
              size="sm"
              variant="primary"
              onClick={handleNewOrder}
              disabled={!canHandleOrder || basketBusy || quoteLoading || orderLoading || intentLoading || continuityBusy}
              title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
            >
              <Plus className="h-3.5 w-3.5" aria-hidden="true" />
              {t('commerce.newOrder')}
            </Button>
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
                    ? <span className="text-xs text-surface-muted">{t('commerce.stepCompleted')}</span>
                    : step.current
                      ? <Tag tone="gold">{t('commerce.stepCurrent')}</Tag>
                      : <span className="text-xs text-surface-muted">{t('commerce.stepPending')}</span>}
                </span>
              </div>
              {step.detail ? (
                <div className="mt-1.5 truncate pl-8 font-mono text-xs text-surface-muted" title={String(step.detail)}>{step.detail}</div>
              ) : null}
              {(!step.done || step.key === 'payment') && step.hint && (
                <div className={`mt-1.5 flex min-w-0 items-start gap-1.5 pl-8 text-xs leading-relaxed ${step.hintActive ? 'text-surface-secondary' : 'text-surface-muted'}`}>
                  <ArrowRight className={`mt-[3px] h-3 w-3 shrink-0 ${step.hintActive ? 'text-gold-700' : 'text-surface-muted'}`} aria-hidden="true" />
                  <span className="min-w-0 break-words">{step.hint}</span>
                </div>
              )}
            </li>
          ))}
        </ol>
      </section>

      <section data-testid="basket-section" className={`rounded-md border bg-surface-card p-5 space-y-4 ${activeFlowSection === 'basket' ? 'border-primary-700/70' : 'border-surface-border'}`}>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <span className={`flex h-6 w-6 items-center justify-center rounded-full text-xs font-semibold ${master ? 'bg-status-success text-white' : 'bg-primary-700 text-white'}`}>{master ? <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" /> : 1}</span>
            <UserRound className="h-4 w-4 text-status-info" aria-hidden="true" />
            <h2 className="text-[15px] font-semibold text-surface-ink">{t('commerce.basketSection')}</h2>
            {!master && <Tag tone="gold">{t('commerce.stepCurrent')}</Tag>}
            {master && <span className="text-xs text-surface-muted">{t('commerce.stepCompleted')}</span>}
          </div>
          {intent && (
            <div className="flex min-w-0 flex-wrap items-center gap-2">
              {basketCollapsed && (
                <span className="max-w-full truncate text-xs text-surface-muted">
                  {t('commerce.basketId')}: <span className="font-mono text-surface-secondary">{compactId(master?.cartNo)}</span>
                  {checkout && <> · {t('commerce.checkoutId')}: <span className="font-mono text-surface-secondary">{compactId(checkout.cartNo)}</span></>}
                </span>
              )}
              <Button size="sm" variant="ghost" aria-expanded={!basketCollapsed} onClick={() => setBasketExpanded((value) => !value)}>
                {basketCollapsed ? t('common.expand') : t('common.collapse')}
              </Button>
            </div>
          )}
        </div>
        <div className={basketCollapsed ? 'hidden' : 'space-y-4'}>
        <p className="text-xs text-surface-muted">{t('commerce.basketHint')}</p>
        {reference && (
          <div data-testid="sales-reference-provenance" className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
            <span>{t('commerce.referenceSource')}:</span>
            <Badge tone={String(reference.source || '').includes('SYNTHETIC') ? 'warning' : 'info'} size="sm">
              {reference.source || '—'}
            </Badge>
            <span>{t('commerce.referenceSyncStatus')}: <span className="font-medium text-surface-secondary">{reference.sync?.status || '—'}</span></span>
            {reference.sync?.lastSyncedAt && (
              <span>{t('commerce.referenceLastSynced')}: {formatDateTime(reference.sync.lastSyncedAt)}</span>
            )}
            <Badge tone="default" size="sm">{t('commerce.referenceReadOnly')}</Badge>
          </div>
        )}
        {referenceError && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error flex flex-wrap items-center justify-between gap-2">
            <span>{referenceError}</span>
            <button type="button" onClick={() => setReferenceReloadToken((prev) => prev + 1)} className="min-h-[32px] px-2.5 py-1 rounded-md border border-status-error-border font-medium">
              {t('common.retry')}
            </button>
          </div>
        )}
        {referenceLoading && <div role="status" className="text-xs text-surface-muted">{t('common.loading')}</div>}
        {reference && !master && (
          <div data-testid="basket-context-step" className="rounded-md bg-surface-subtle/50 p-4 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="text-[13px] font-semibold text-surface-ink">{t('commerce.contextStepTitle')}</h3>
              <span className="text-xs text-surface-muted">{t('commerce.contextStepHint')}</span>
            </div>
            <div className="grid grid-cols-1 md:grid-cols-3 gap-3 items-end">
              <div>
                <label htmlFor="sales-customer" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.customer')}</label>
                <SearchableSelect
                  id="sales-customer"
                  ariaLabel={t('commerce.customer')}
                  value={selection.customerId}
                  selectedLabel={selectedCustomerLabel}
                  options={customerSelectOptions}
                  loading={customerOptionsQuery.isFetching && !customerOptionsQuery.data}
                  loadingMore={customerOptionsQuery.isFetchingNextPage}
                  hasNext={customerHasNext}
                  error={customerOptionsQuery.isError ? apiErrorMessage(customerOptionsQuery.error, t, 'commerce.referenceOptionsError') : null}
                  total={customerTotal}
                  onQueryChange={setCustomerQuery}
                  onLoadMore={() => void customerOptionsQuery.fetchNextPage()}
                  onRetry={() => void customerOptionsQuery.refetch()}
                  onChange={(value) => {
                    const identity = customerMap.get(value) || null
                    setSelection((prev) => ({ ...prev, customerId: value }))
                    setSelectedIdentityExtra(value === '__guest__' ? null : identity)
                    setCustomerQuery('')
                  }}
                  disabled={readOnly}
                  placeholder={t('commerce.selectOption')}
                  searchPlaceholder={t('commerce.customerSearchPlaceholder')}
                  emptyText={t('commerce.referenceOptionsEmpty')}
                />
              </div>
              <div>
                <label htmlFor="sales-channel" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.channel')}</label>
                <NativeSelect
                  id="sales-channel"
                  value={selection.channel}
                  onChange={(e) => handleChannelChange(e.target.value)}
                  disabled={readOnly}
                  className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle disabled:text-surface-muted"
                >
                  <option value="web">{t('policy.channels.web')}</option>
                  <option value="crc">{t('policy.channels.crc')}</option>
                  <option value="retail">{t('policy.channels.retail')}</option>
                  {channelsExtended && EXTENDED_CHANNELS.map((ch) => (
                    <option key={ch} value={ch}>{t(`policy.channels.${ch}`)}</option>
                  ))}
                </NativeSelect>
              </div>
              <div>
                <label htmlFor="sales-store" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.store')}</label>
                <SearchableSelect
                  id="sales-store"
                  ariaLabel={t('commerce.store')}
                  value={selection.storeId}
                  selectedLabel={selectedStoreLabel}
                  options={storeSelectOptions}
                  loading={storeOptionsQuery.isFetching && !storeOptionsQuery.data}
                  loadingMore={storeOptionsQuery.isFetchingNextPage}
                  hasNext={storeHasNext}
                  error={storeOptionsQuery.isError ? apiErrorMessage(storeOptionsQuery.error, t, 'commerce.referenceOptionsError') : null}
                  total={storeTotal}
                  onQueryChange={setStoreQuery}
                  onLoadMore={() => void storeOptionsQuery.fetchNextPage()}
                  onRetry={() => void storeOptionsQuery.refetch()}
                  onChange={(value) => {
                    const nextStore = storeMap.get(value) || null
                    setSelection((prev) => ({ ...prev, storeId: value }))
                    setSelectedStoreExtra(nextStore)
                    setStoreQuery('')
                  }}
                  disabled={readOnly}
                  placeholder={t('commerce.selectOption')}
                  searchPlaceholder={t('commerce.storeSearchPlaceholder')}
                  emptyText={t('commerce.referenceOptionsEmpty')}
                />
              </div>
            </div>
            <div className="flex flex-wrap items-center gap-2">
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
              <span className="text-xs text-surface-muted">
                {t('commerce.merchantRoutingHint', { defaultValue: 'Merchant routing is resolved by Payment Runtime when the intent is created.' })}
              </span>
            </div>
          </div>
        )}
        {reference && master && (
          <div data-testid="basket-context-summary" className="rounded-md bg-surface-subtle/50 p-4 space-y-2">
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div className="min-w-0 space-y-1">
                <h3 className="text-[13px] font-semibold text-surface-ink">{t('commerce.contextSummaryTitle')}</h3>
                <div className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-surface-secondary">
                  <span><span className="text-surface-muted">{t('commerce.customer')}:</span> {selectedCustomerLabel}</span>
                  <span><span className="text-surface-muted">{t('commerce.channel')}:</span> {t(`policy.channels.${selection.channel}`, { defaultValue: selection.channel })}</span>
                  <span><span className="text-surface-muted">{t('commerce.store')}:</span> {selectedStoreLabel}</span>
                </div>
              </div>
              <button
                type="button"
                id="sales-new-basket"
                onClick={() => void handleCreateBasket()}
                disabled={readOnly || basketBusy || !selectedStore}
                title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
                className="min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100"
              >
                {basketBusy ? t('common.processing') : t('commerce.newBasket')}
              </button>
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
          <div data-testid="basket-lines-step" className="rounded-md bg-surface-subtle/50 p-4 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="text-[13px] font-semibold text-surface-ink">{t('commerce.linesStepTitle')}</h3>
              <span className="text-xs text-surface-muted">{t('commerce.linesStepHint')}</span>
            </div>
            <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-3 items-end">
              <div>
                <label htmlFor="sales-sku" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.product')}</label>
                <SearchableSelect
                  id="sales-sku"
                  ariaLabel={t('commerce.product')}
                  value={sku}
                  selectedLabel={selectedProductLabel}
                  options={productSelectOptions}
                  loading={productOptionsQuery.isFetching && !productOptionsQuery.data}
                  loadingMore={productOptionsQuery.isFetchingNextPage}
                  hasNext={productHasNext}
                  error={productOptionsQuery.isError ? apiErrorMessage(productOptionsQuery.error, t, 'commerce.referenceOptionsError') : null}
                  total={productTotal}
                  onQueryChange={setProductQuery}
                  onLoadMore={() => void productOptionsQuery.fetchNextPage()}
                  onRetry={() => void productOptionsQuery.refetch()}
                  onChange={(value) => {
                    const nextProduct = productMap.get(value) || null
                    setSku(value)
                    setSelectedProductExtra(nextProduct)
                    setProductQuery('')
                  }}
                  disabled={readOnly}
                  placeholder={t('commerce.selectOption')}
                  searchPlaceholder={t('commerce.productSearchPlaceholder')}
                  emptyText={t('commerce.referenceOptionsEmpty')}
                />
              </div>
              <div>
                <label htmlFor="sales-qty" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.quantity')}</label>
                <input
                  id="sales-qty"
                  type="number"
                  min={1}
                  value={quantity}
                  disabled={readOnly}
                  onChange={(e) => setQuantity(Math.max(1, parseInt(e.target.value) || 1))}
                  className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle disabled:text-surface-muted"
                />
              </div>
              <div>
                <label htmlFor="sales-line-services" className="mb-1 block text-[13px] font-medium text-surface-secondary">{t('commerce.lineServices')}</label>
                <input
                  id="sales-line-services"
                  type="text"
                  value={lineServices}
                  disabled={readOnly}
                  onChange={(e) => setLineServices(e.target.value)}
                  placeholder="GIFT_WRAP"
                  className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle disabled:text-surface-muted"
                />
              </div>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Button
                type="button"
                id="sales-add-line"
                size="md"
                variant={activeFlowSection === 'basket' && !checkout ? 'primary' : 'secondary'}
                onClick={(e: any) => void handleAddLine(e)}
                disabled={readOnly || basketBusy || !master || !sku}
                title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
              >
                {t('commerce.addToBasket')}
              </Button>
              <span className="text-xs text-surface-muted">
                {t('commerce.basketLineHint', { defaultValue: 'Added lines appear below; select lines and quantities for partial checkout.' })}
              </span>
            </div>
            <InventoryAvailabilityEvidence
              sku={sku}
              quantity={quantity}
              channel={selection.channel}
              nodeCode={selectedStore?.code || selectedStore?.boutiqueCode || selectedStore?.id || 'DEFAULT'}
              sellingEntityId={selectedStore?.sellingEntityId}
              resetKey={`${workspaceKey}|${sku}|${quantity}|${selection.channel}|${selectedStore?.code || ''}|${selectedStore?.sellingEntityId || ''}`}
            />
          </div>
        )}
        {master && (
          <div className="space-y-3 text-xs" data-testid="basket-detail">
            <div className="flex flex-wrap items-center gap-3 rounded-md bg-surface-subtle/50 p-3">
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
              <Button
                type="button"
                data-testid="split-checkout-button"
                size="md"
                variant={checkout ? 'secondary' : 'primary'}
                onClick={() => void handleSplitCheckout()}
                disabled={readOnly || basketBusy || masterItems.length === 0}
                title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
              >
                {basketBusy ? t('common.processing') : t('commerce.splitCheckout')}
              </Button>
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
        </div>
      </section>

      <section data-testid="quote-section" className={`rounded-md border bg-surface-card p-5 space-y-4 ${activeFlowSection === 'quote' ? 'border-primary-700/70' : 'border-surface-border'}`}>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <span className={`flex h-6 w-6 items-center justify-center rounded-full text-xs font-semibold ${order ? 'bg-status-success text-white' : quote && !quoteStale ? 'bg-primary-700 text-white' : 'border border-surface-border bg-surface-subtle text-surface-muted'}`}>{order ? <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" /> : 2}</span>
            <ShoppingBag className="h-4 w-4 text-status-info" aria-hidden="true" />
            <h2 className="text-[15px] font-semibold text-surface-ink">{t('commerce.quoteSection')}</h2>
            {order && <span className="text-xs text-surface-muted">{t('commerce.stepCompleted')}</span>}
            {!order && quote && !quoteStale && <Tag tone="gold">{t('commerce.stepCurrent')}</Tag>}
          </div>
          {(order || intent) && (
            <div className="flex min-w-0 flex-wrap items-center gap-2">
              {quoteCollapsed && order && (
                <span className="max-w-full truncate text-xs text-surface-muted">
                  {t('commerce.orderReference')}: <span className="font-mono text-surface-secondary">{compactId(order.orderNo)}</span>
                  {' · '}{statusLabel(order.status, 'commerce.orderStatuses')}
                  {' · '}{formatMoney(order.totalAmount, order.currency)}
                </span>
              )}
              <Button size="sm" variant="ghost" aria-expanded={!quoteCollapsed} onClick={() => setQuoteExpanded((value) => !value)}>
                {quoteCollapsed ? t('common.expand') : t('common.collapse')}
              </Button>
            </div>
          )}
        </div>
        <div className={quoteCollapsed ? 'hidden' : 'space-y-4'}>
        {priceError && (
          <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
            <span>{priceError}</span>
            <button type="button" onClick={() => setReferenceReloadToken((prev) => prev + 1)} className="underline">{t('common.retry')}</button>
          </div>
        )}
        <div className="flex flex-wrap items-center gap-2">
          <Button
            type="button"
            size="md"
            variant={order ? 'secondary' : 'primary'}
            onClick={(e) => void handleCreateQuote(e)}
            disabled={quoteLoading || !canQuote}
            title={!canHandleOrder ? t('errors.permissionDenied') : undefined}
          >
            {quoteLoading ? t('common.processing') : (quote ? t('commerce.requote') : t('commerce.createQuote'))}
          </Button>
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
          <div className="rounded-md bg-surface-subtle/50 p-4 space-y-3 text-xs" data-testid="quote-result">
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
                onClick={() => quote?.quoteNo && void quoteApi.get(quote.quoteNo, { headers: currentHeaders }).then((refreshed) => {
                  const refreshedNo = trimText(refreshed?.quoteNo)
                  if (!refreshedNo || refreshedNo === quote.quoteNo) setQuote(refreshed)
                }).catch(() => undefined)}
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
            {!order && (
              <div className="rounded-md border border-surface-border bg-surface-card p-3 space-y-2" data-testid="shipping-address-form">
                <div className="font-medium text-surface-secondary">{t('commerce.shippingAddress')}</div>
                <div className="grid grid-cols-1 gap-2 sm:grid-cols-2 lg:grid-cols-4">
                  <div>
                    <label htmlFor="sales-shipping-name" className="mb-1 block text-[12px] font-medium text-surface-secondary">{t('commerce.shippingName')}</label>
                    <input
                      id="sales-shipping-name"
                      type="text"
                      value={shippingAddress.name}
                      disabled={readOnly || orderLoading}
                      onChange={(e) => setShippingAddress((prev) => ({ ...prev, name: e.target.value }))}
                      className="min-h-[36px] w-full rounded-md border border-surface-border bg-surface-card px-2.5 py-1.5 text-xs text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle"
                    />
                  </div>
                  <div>
                    <label htmlFor="sales-shipping-phone" className="mb-1 block text-[12px] font-medium text-surface-secondary">{t('commerce.shippingPhone')}</label>
                    <input
                      id="sales-shipping-phone"
                      type="text"
                      value={shippingAddress.phone}
                      disabled={readOnly || orderLoading}
                      onChange={(e) => setShippingAddress((prev) => ({ ...prev, phone: e.target.value }))}
                      className="min-h-[36px] w-full rounded-md border border-surface-border bg-surface-card px-2.5 py-1.5 text-xs text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle"
                    />
                  </div>
                  <div>
                    <label htmlFor="sales-shipping-city" className="mb-1 block text-[12px] font-medium text-surface-secondary">{t('commerce.shippingCity')}</label>
                    <input
                      id="sales-shipping-city"
                      type="text"
                      value={shippingAddress.city}
                      disabled={readOnly || orderLoading}
                      onChange={(e) => setShippingAddress((prev) => ({ ...prev, city: e.target.value }))}
                      className="min-h-[36px] w-full rounded-md border border-surface-border bg-surface-card px-2.5 py-1.5 text-xs text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle"
                    />
                  </div>
                  <div>
                    <label htmlFor="sales-shipping-detail" className="mb-1 block text-[12px] font-medium text-surface-secondary">{t('commerce.shippingDetail')}</label>
                    <input
                      id="sales-shipping-detail"
                      type="text"
                      value={shippingAddress.detail}
                      disabled={readOnly || orderLoading}
                      onChange={(e) => setShippingAddress((prev) => ({ ...prev, detail: e.target.value }))}
                      className="min-h-[36px] w-full rounded-md border border-surface-border bg-surface-card px-2.5 py-1.5 text-xs text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle"
                    />
                  </div>
                </div>
              </div>
            )}
            {!order && (
              <div className="flex flex-wrap items-center gap-2 pt-1">
                <Button
                  type="button"
                  size="md"
                  variant="primary"
                  onClick={() => void handleCreateOrder()}
                  disabled={orderLoading || quote.status !== 'ACTIVE' || quoteStale || !canHandleOrder}
                  title={!canHandleOrder ? t('errors.permissionDenied') : quoteStale ? t('commerce.quoteStale') : undefined}
                >
                  {orderLoading ? t('common.processing') : t('commerce.createOrder')}
                </Button>
                <span className="text-surface-muted">
                  {t('commerce.idempotencyKey')}: <span className="font-mono">{displayedOrderKey}</span>
                </span>
              </div>
            )}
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
        </div>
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
          <span className="ml-auto flex flex-wrap items-center gap-2">
            {hasOrderContext && simulatorEnabled && !paymentNeedsException && (
              <Button
                id="sales-toggle-exception"
                size="sm"
                variant="secondary"
                onClick={() => setContinuityOpen((prev) => !prev)}
              >
                <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" />
                {continuityOpen ? t('commerce.hideExceptionHandling') : t('commerce.openExceptionHandling')}
              </Button>
            )}
            {intent ? <span className="text-xs text-surface-muted">{t('commerce.stepCompleted')}</span> : activeFlowSection === 'payment' ? <Tag tone="gold">{t('commerce.stepCurrent')}</Tag> : null}
          </span>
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
          <div data-testid="intent-result" className="rounded-md bg-surface-subtle/50 p-4 space-y-4 text-xs">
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

            {((intent.policyReleaseId || intent.policyVersion || intent.policySource) || (intent.allowedActions || []).length > 0) && (
              <details className="text-xs">
                <summary className="inline-flex cursor-pointer select-none items-center gap-1 text-surface-muted">
                  {t('commerce.technicalDetails')}
                </summary>
                <div className="mt-2 space-y-2 rounded-md bg-surface-card/70 px-3 py-2">
                  {(intent.policyReleaseId || intent.policyVersion || intent.policySource) && (
                    <div className="flex flex-wrap items-center gap-2 text-surface-muted">
                      <span>{t('commerce.policyRelease')}:</span>
                      {intent.policyReleaseId && <span className="font-mono text-surface-secondary">{intent.policyReleaseId}</span>}
                      {intent.policyVersion && <span className="font-mono break-all text-surface-secondary">{intent.policyVersion}</span>}
                      {intent.policySource && <Badge tone="info" size="sm">{intent.policySource}</Badge>}
                      {intent.policyExpiresAt && <span>{formatDateTime(intent.policyExpiresAt)}</span>}
                    </div>
                  )}
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-surface-muted">{t('commerce.allowedActions')}:</span>
                    {intent.allowedActions?.length
                      ? intent.allowedActions.map((action: string) => (
                          <span key={action} className="rounded-full border border-surface-border bg-surface-card px-2 py-0.5">
                            {actionLabel(action)}
                          </span>
                        ))
                      : <span className="text-surface-muted">—</span>}
                  </div>
                </div>
              </details>
            )}

            {(intent.allowedActions || []).includes('CREATE_PENDING_CONFIRMATION') && (
              <div className="flex flex-wrap items-center gap-2 rounded-md border border-status-warning-border bg-status-warning-bg p-3">
                <span className="text-status-warning">{t('commerce.pendingAvailableHint', { defaultValue: 'This payment outcome is unknown; you can create a pending confirmation request linked to the original order/quote.' })}</span>
                <button
                  type="button"
                  onClick={() => {
                    setFailureType('UNKNOWN')
                    setContinuityDecision(null)
                    setContinuityOpen(true)
                    window.setTimeout(() => document.getElementById('continuity')?.scrollIntoView({ behavior: 'smooth', block: 'start' }), 0)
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

      {exceptionVisible && (
        <section id="continuity" data-testid="continuity-panel" className="rounded-md border border-surface-border bg-surface-card p-4 sm:p-5 space-y-4">
          <div className="flex flex-wrap items-center gap-2">
            <AlertTriangle className="h-4 w-4 text-status-warning" aria-hidden="true" />
            <h2 className="text-[15px] font-semibold text-surface-ink">{t('commerce.continuitySection')}</h2>
            <Tag>{t('commerce.continuityTag')}</Tag>
            {simulatorEnabled && <Tag tone="gold">{t('integration.simulated')}</Tag>}
          </div>
          <p className="text-xs leading-relaxed text-surface-muted">{t('commerce.continuityPanelHint')}</p>
          <div className="flex flex-wrap items-end gap-2">
            {simulatorEnabled ? (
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
                    setCreatedPendingNo(null)
                  }}
                  className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30 disabled:bg-surface-subtle disabled:text-surface-muted"
                >
                  {['OUT_OF_STOCK', 'TIMEOUT', 'UNAVAILABLE', 'UNKNOWN', 'AUTH_ERROR', 'CONFIG_ERROR', 'NORMAL'].map((type) => (
                    <option key={type} value={type}>{t(`commerce.failures.${type}`)}</option>
                  ))}
                </NativeSelect>
              </div>
            ) : (
              <div>
                <div className="mb-1 text-[13px] font-medium text-surface-secondary">{t('commerce.failureType')}</div>
                <div className="flex min-h-[40px] items-center rounded-md border border-surface-border bg-surface-subtle px-3 py-2 text-sm text-surface-ink">
                  {t(`commerce.failures.${failureType}`, { defaultValue: failureType })}
                </div>
              </div>
            )}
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
                {!decisionMatches
                  ? t('commerce.evaluateBeforePending', { defaultValue: 'Evaluate the current failure type before creating a pending confirmation request.' })
                  : !continuityDecision?.requiresPendingConfirmation
                    ? t('commerce.pendingNotAllowed')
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
          {createdPendingNo && (
            <div role="status" data-testid="pending-created-notice" className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-status-success-border bg-status-success-bg px-3 py-2 text-xs text-status-success">
              <span>{t('commerce.pendingCreatedNotice', { requestNo: createdPendingNo })}</span>
              <Button size="sm" variant="secondary" onClick={() => navigate('/commerce?tab=continuity')}>
                {t('commerce.viewPendingRequests')}
              </Button>
            </div>
          )}
        </section>
      )}
      <ConfirmDialog
        open={!!confirmState}
        title={confirmState?.title || ''}
        message={confirmState?.message || ''}
        danger={confirmState?.danger}
        busy={basketBusy || continuityBusy}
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
