import { useState, useMemo, useCallback, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import {
  User, Package, ShoppingCart, CreditCard, CheckCircle, Search, Plus, Minus, Trash2,
  Store, Globe, Crown, Sparkles, Gift, Diamond, ArrowRight, RotateCcw,
  ChevronRight, ChevronLeft, Loader2, AlertTriangle, Eye,
  Calendar, MapPin, Truck, Wallet, Tag, ImageIcon,
  QrCode, Banknote, ShieldAlert, Clock, Zap, Building2, ScrollText,
  History, SlidersHorizontal, ShoppingBag, Fingerprint,
} from 'lucide-react'
import { useTradingSession } from './hooks/useTradingSession'
import {
  customerApi, productApi, cartApi, orderApi, quoteApi,
  storeApi, inventoryApi, campaignApi, afterSalesApi, approvalApi, sagaApi,
} from '@/services/api'
import Card from '@/components/ui/Card'
import Input from '@/components/ui/Input'
import Button from '@/components/ui/Button'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Pagination from '@/components/ui/Pagination'
import Drawer from '@/components/ui/Drawer'
import Modal from '@/components/ui/Modal'
import Select from '@/components/ui/Select'
import TextArea from '@/components/ui/TextArea'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'

const STEPS = [
  { key: 0, labelKey: 'trading.stepSelectCustomer', icon: User },
  { key: 1, labelKey: 'trading.stepSelectProduct', icon: Package },
  { key: 2, labelKey: 'trading.stepBasket', icon: ShoppingCart },
  { key: 3, labelKey: 'trading.stepCheckout', icon: CreditCard },
]

const PAYMENT_METHODS = [
  { code: 'ALIPAY', labelKey: 'trading.alipay', icon: QrCode },
  { code: 'WECHAT_PAY', labelKey: 'trading.wechatPay', icon: Wallet },
  { code: 'UNIONPAY', labelKey: 'trading.unionPay', icon: Banknote },
  { code: 'CREDIT_CARD', labelKey: 'trading.creditCard', icon: CreditCard },
]

const DELIVERY_METHODS = [
  { code: 'EXPRESS', labelKey: 'trading.express', icon: Truck, est: '1-3 days', fee: 15 },
  { code: 'PICKUP', labelKey: 'trading.pickup', icon: MapPin, est: 'Same day', fee: 0 },
  { code: 'SAME_DAY', labelKey: 'trading.sameDay', icon: Zap, est: '2-4 hours', fee: 30 },
]

const APPROVAL_THRESHOLD = 100000

function tierIcon(tier?: string) {
  if (tier === 'VIC') return <Diamond className="w-4 h-4 text-violet-500" />
  if (tier === 'PLATINUM') return <Sparkles className="w-4 h-4 text-sky-500" />
  if (tier === 'GOLD') return <Gift className="w-4 h-4 text-amber-500" />
  return <Crown className="w-4 h-4 text-slate-400" />
}

function tierBadge(tier?: string) {
  const map: Record<string, 'danger' | 'info' | 'warning' | 'default'> = {
    VIC: 'danger', PLATINUM: 'info', GOLD: 'warning', STANDARD: 'default',
  }
  return <Badge tone={map[tier || ''] || 'default'}>{tier || 'STANDARD'}</Badge>
}

function stockBadge(qty: number, t: any) {
  if (qty <= 0) return <Badge tone="danger" size="sm">{t('trading.outOfStock')}</Badge>
  if (qty < 5) return <Badge tone="warning" size="sm">{t('trading.lowStock')}</Badge>
  return <Badge tone="success" size="sm">{t('trading.inStock')}</Badge>
}

export default function TradingWorkbench() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const {
    session, setStep, setCustomer, addItem, updateQty, removeItem,
    setChannelAndStore, setRemark, setPaymentMethod, setDeliveryMethod, setDiscount,
    startPlacement, markPlaced, markPlacedAndClear, markFailed, markUnknown,
    clearSession, totalAmount, itemCount,
  } = useTradingSession()

  const [customerSearch, setCustomerSearch] = useState('')
  const [productSearch, setProductSearch] = useState('')
  const [productStatus, setProductStatus] = useState('')
  const [selectedChannel, setSelectedChannel] = useState(session.channel || '')
  const [selectedStore, setSelectedStore] = useState(session.storeCode || '')

  const [customerPage, setCustomerPage] = useState(1)
  const [productPage, setProductPage] = useState(1)
  const CUSTOMER_PAGE_SIZE = 10
  const PRODUCT_PAGE_SIZE = 10

  const [drawerCustomerId, setDrawerCustomerId] = useState<number | null>(null)
  const [modalProduct, setModalProduct] = useState<any>(null)
  const [confirmOpen, setConfirmOpen] = useState(false)
  const [draftSavedAt, setDraftSavedAt] = useState<number | null>(null)

  const currentStep = session.step
  const placing = session.placementStatus === 'placing'
  const backendReady = true

  // Auto-save draft indicator
  useEffect(() => {
    if (session.customerId || session.items.length > 0) {
      setDraftSavedAt(Date.now())
    }
  }, [session.customerId, session.items.length, session.channel, session.remark, session.paymentMethod, session.deliveryMethod])

  const { data: customerData, isLoading: customersLoading } = useQuery({
    queryKey: ['trading-customers', customerSearch, customerPage],
    queryFn: () => customerApi.list({ page: customerPage - 1, size: CUSTOMER_PAGE_SIZE, search: customerSearch || undefined }),
  })

  const { data: productData, isLoading: productsLoading } = useQuery({
    queryKey: ['trading-products', productSearch, productStatus, productPage],
    queryFn: () => productApi.list({ page: productPage - 1, size: PRODUCT_PAGE_SIZE, search: productSearch || undefined, status: productStatus || undefined }),
  })

  const { data: storeData } = useQuery({
    queryKey: ['trading-stores'],
    queryFn: () => storeApi.list({ page: 0, size: 100 }),
  })

  const { data: inventoryData } = useQuery({
    queryKey: ['trading-inventory'],
    queryFn: () => inventoryApi.list({ page: 0, size: 1000 }),
    staleTime: 30000,
  })

  const { data: campaignData, refetch: refetchCampaigns } = useQuery({
    queryKey: ['trading-campaigns', session.channel, session.boutiqueCode, session.customerTier, session.items.map(i => i.sku).join(',')],
    queryFn: () => campaignApi.applicable({
      channel: session.channel,
      boutiqueCode: session.boutiqueCode,
      customerSegment: session.customerTier,
      skus: session.items.map(i => i.sku),
    }),
    enabled: session.items.length > 0 && !!session.channel && !!session.boutiqueCode,
  })

  const { data: customer360Data } = useQuery({
    queryKey: ['trading-customer360', drawerCustomerId],
    queryFn: () => afterSalesApi.getCustomer360(drawerCustomerId!),
    enabled: !!drawerCustomerId,
  })

  const customers = (customerData as any)?.data || (customerData as any)?.content || []
  const customerTotal = (customerData as any)?.total ?? 0
  const products = (productData as any)?.data || (productData as any)?.content || []
  const productTotal = (productData as any)?.total ?? 0

  const stores = (storeData as any)?.data || (storeData as any)?.content || []

  const inventoryMap = useMemo(() => {
    const map: Record<string, number> = {}
    const rows = (inventoryData as any)?.data || (inventoryData as any)?.content || []
    rows.forEach((row: any) => {
      if (row.sku) {
        map[row.sku] = (map[row.sku] || 0) + (row.available ?? row.availableQty ?? 0)
      }
    })
    return map
  }, [inventoryData])

  const channelStores = useMemo(() => {
    const groups: Record<string, any[]> = {}
    stores.forEach((s: any) => {
      const ch = s.channel || s.type || 'OTHER'
      if (!groups[ch]) groups[ch] = []
      groups[ch].push(s)
    })
    return groups
  }, [stores])

  const channels = useMemo(() => {
    return Object.keys(channelStores).map(code => {
      const labelMap: Record<string, string> = { WEB: 'Official Web', CRC: 'Client Relations', RETAIL: 'Retail Boutique', OTHER: 'Other' }
      return { code, label: labelMap[code] || code, icon: code === 'WEB' ? Globe : code === 'CRC' ? Crown : Store }
    })
  }, [channelStores])

  const handleSelectCustomer = useCallback((c: any) => {
    setCustomer({
      customerId: c.id,
      customerName: c.name || c.customerNo,
      customerTier: c.tier,
      customerExternalId: c.customerNo,
    })
  }, [setCustomer])

  const handleAddProduct = useCallback((p: any) => {
    const stock = inventoryMap[p.sku] ?? 999
    if (stock <= 0) {
      toast.error(`${p.name} ${t('trading.outOfStock')}`)
      return
    }
    addItem({
      sku: p.sku,
      name: p.name,
      price: Number(p.price) || 0,
      currency: 'CNY',
      qty: 1,
      category: p.category,
      imageUrl: p.imageUrl || p.coverImage,
    })
    toast.success(`${t('trading.add')} ${p.name}`)
  }, [addItem, inventoryMap, t])

  const handleConfirmChannel = useCallback(() => {
    if (!selectedChannel || !selectedStore) {
      toast.error(t('trading.selectChannel'))
      return
    }
    const store = stores.find((s: any) => s.code === selectedStore)
    setChannelAndStore(selectedChannel, selectedStore, store?.boutiqueCode || selectedStore, 'CNY')
    // Auto-match campaigns after channel/store confirmed
    setTimeout(() => refetchCampaigns(), 0)
  }, [selectedChannel, selectedStore, stores, setChannelAndStore, refetchCampaigns, t])

  const appliedCampaigns = useMemo(() => {
    const list = (campaignData as any)?.data || (campaignData as any) || []
    return Array.isArray(list) ? list : []
  }, [campaignData])

  const bestCampaign = useMemo(() => {
    if (appliedCampaigns.length === 0) return null
    // Simple strategy: pick the one with highest discountAmount
    return appliedCampaigns.reduce((best: any, c: any) => {
      const d = c.discountAmount || c.discount || 0
      return d > (best?.discountAmount || 0) ? { ...c, discountAmount: d } : best
    }, null)
  }, [appliedCampaigns])

  const subtotal = session.items.reduce((sum, i) => sum + i.price * i.qty, 0)

  const applyBestCampaign = useCallback(() => {
    if (bestCampaign) {
      setDiscount(bestCampaign.discountAmount || 0, {
        campaignNo: bestCampaign.campaignNo || bestCampaign.id,
        name: bestCampaign.name,
        discountAmount: bestCampaign.discountAmount || 0,
      })
      toast.success(`${t('trading.promotion')}: ${bestCampaign.name}`)
    }
  }, [bestCampaign, setDiscount, t])

  const handlePlaceOrder = useCallback(async () => {
    if (session.items.length === 0) {
      toast.error(t('trading.emptyBasket'))
      return
    }
    if (!backendReady) {
      toast.error(t('trading.backendNotReady'))
      return
    }

    const idempotencyKey = startPlacement()
    try {
      const cart = await cartApi.create({
        customerId: session.customerId,
        customerExternalId: session.customerExternalId,
        channel: session.channel,
        storeCode: session.storeCode,
        boutiqueCode: session.boutiqueCode,
        currency: session.currency || 'CNY',
        remark: session.remark,
        paymentMethod: session.paymentMethod,
        deliveryMethod: session.deliveryMethod,
      })
      const cartNo = cart.cartNo

      for (const item of session.items) {
        await cartApi.addItem(cartNo, {
          sku: item.sku,
          qty: item.qty,
          unitPrice: item.price,
        })
      }

      let trustedTotal = totalAmount
      try {
        const quote = await quoteApi.create({ cartNo, items: session.items })
        if (quote?.totalAmount != null) {
          trustedTotal = quote.totalAmount
        }
      } catch { /* quote optional */ }

      const result = await cartApi.checkout(cartNo, { idempotencyKey, expectedTotal: trustedTotal })
      if (result?.orderNo) {
        // High-value order approval
        if (trustedTotal >= APPROVAL_THRESHOLD) {
          try {
            await approvalApi.submit(result.orderNo, `High-value order: ¥${trustedTotal}`)
            toast.info(t('trading.needApproval'))
          } catch { /* ignore approval error */ }
        }

        try {
          const confirmed = await orderApi.get(result.orderNo)
          if (confirmed?.orderNo) {
            markPlacedAndClear(confirmed.orderNo)
            toast.success(`${t('trading.orderSuccess')}: ${confirmed.orderNo}`)
            return
          }
        } catch { /* fall through */ }
        markPlaced(result.orderNo)
        toast.success(`${t('trading.orderSuccess')}: ${result.orderNo}`)
      } else {
        markUnknown(t('trading.orderUnknown'))
        toast.warning(t('trading.unknownHint'))
      }
    } catch (err: any) {
      const msg = err?.response?.data?.message || err?.message || t('trading.orderFailed')
      if (err?.code === 'ECONNABORTED' || err?.response?.status >= 500) {
        markUnknown(msg)
        toast.error(t('trading.orderUnknown'))
      } else {
        markFailed(msg)
        toast.error(msg)
      }
    }
  }, [session, backendReady, startPlacement, totalAmount, markPlacedAndClear, markPlaced, markUnknown, markFailed, t])

  const handleViewOrder = useCallback(() => {
    if (session.orderNo) {
      navigate(`/orders?search=${session.orderNo}`)
    }
  }, [session.orderNo, navigate])

  const handleViewSaga = useCallback(async () => {
    if (session.orderNo) {
      try {
        const sagas = await sagaApi.getByOrder(session.orderNo)
        const saga = (sagas as any)?.data?.[0] || (sagas as any)?.content?.[0]
        if (saga?.id) {
          navigate(`/saga-management?highlight=${saga.id}`)
        } else {
          navigate('/saga-management')
        }
      } catch {
        navigate('/saga-management')
      }
    }
  }, [session.orderNo, navigate])

  const customerColumns = useMemo(() => [
    { title: t('trading.customerNo'), key: 'customerNo', dataIndex: 'customerNo', render: (v: string) => <span className="font-mono text-xs">{v}</span> },
    { title: t('trading.customerName'), key: 'name', dataIndex: 'name', render: (v: string, r: any) => (
      <div className="flex items-center gap-2">
        {tierIcon(r.tier)}
        <span className="font-medium">{v || r.customerNo}</span>
      </div>
    )},
    { title: t('trading.tier'), key: 'tier', dataIndex: 'tier', render: (v: string) => tierBadge(v) },
    { title: t('trading.mobile'), key: 'mobile', dataIndex: 'mobile', render: (v?: string) => <span className="text-xs text-slate-500">{v || '—'}</span> },
    { title: t('trading.email'), key: 'email', dataIndex: 'email', render: (v?: string) => <span className="text-xs text-slate-500">{v || '—'}</span> },
    { title: t('trading.actions'), key: 'actions', render: (_: any, r: any) => (
      <div className="flex items-center gap-1">
        <Button size="sm" variant="ghost" onClick={() => setDrawerCustomerId(r.id)} title={t('trading.customer360')}>
          <Eye className="w-3.5 h-3.5" />
        </Button>
        <Button size="sm" variant={session.customerId === r.id ? 'primary' : 'ghost'} onClick={() => handleSelectCustomer(r)}>
          {session.customerId === r.id ? <CheckCircle className="w-3.5 h-3.5 mr-1" /> : <ArrowRight className="w-3.5 h-3.5 mr-1" />}
          {session.customerId === r.id ? t('trading.alreadySelected') : t('trading.select')}
        </Button>
      </div>
    )},
  ], [session.customerId, handleSelectCustomer, t])

  const productColumns = useMemo(() => [
    { title: t('trading.sku'), key: 'sku', dataIndex: 'sku', render: (v: string) => <span className="font-mono text-xs">{v}</span> },
    { title: t('trading.productName'), key: 'name', dataIndex: 'name', render: (v: string, r: any) => (
      <div className="flex items-center gap-3">
        {r.imageUrl || r.coverImage ? (
          <img src={r.imageUrl || r.coverImage} alt={v} className="w-10 h-10 rounded-lg object-cover" />
        ) : (
          <div className="w-10 h-10 rounded-lg bg-slate-100 dark:bg-slate-800 flex items-center justify-center"><ImageIcon className="w-5 h-5 text-slate-400" /></div>
        )}
        <span className="font-medium">{v}</span>
      </div>
    )},
    { title: t('trading.category'), key: 'category', dataIndex: 'category', render: (v?: string) => <Badge tone="info">{v || '—'}</Badge> },
    { title: t('trading.price'), key: 'price', dataIndex: 'price', render: (v: number) => <span className="font-medium">¥{Number(v).toLocaleString()}</span> },
    { title: t('trading.stockStatus'), key: 'stock', dataIndex: 'sku', render: (_v: string, r: any) => stockBadge(inventoryMap[r.sku] ?? 999, t) },
    { title: t('trading.actions'), key: 'actions', render: (_: any, r: any) => (
      <div className="flex items-center gap-1">
        <Button size="sm" variant="ghost" onClick={() => setModalProduct(r)} title={t('trading.productDetail')}>
          <Eye className="w-3.5 h-3.5" />
        </Button>
        <Button size="sm" variant="ghost" onClick={() => handleAddProduct(r)} disabled={(inventoryMap[r.sku] ?? 999) <= 0}>
          <Plus className="w-3.5 h-3.5 mr-1" />{t('trading.add')}
        </Button>
      </div>
    )},
  ], [inventoryMap, handleAddProduct, t])

  return (
    <div className="space-y-6">
      {/* Page Header */}
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-bold text-slate-800 dark:text-slate-100">{t('trading.title')}</h1>
          <p className="text-xs text-slate-500 mt-0.5">{t('menu.trading')}</p>
        </div>
        {draftSavedAt && (
          <span className="text-[10px] text-slate-400 flex items-center gap-1">
            <CheckCircle className="w-3 h-3" />
            {t('trading.draftSaved')}
          </span>
        )}
      </div>

      {/* Stepper */}
      <Card className="p-4">
        <div className="flex items-center">
          {STEPS.map((s, idx) => {
            const isActive = currentStep === s.key
            const isDone = currentStep > s.key
            const isClickable = currentStep >= s.key
            const isLast = idx === STEPS.length - 1
            return (
              <div key={s.key} className="flex items-center flex-1">
                <button
                  onClick={() => isClickable && setStep(s.key)}
                  className={`flex items-center gap-2.5 px-3 py-2 rounded-lg text-sm font-medium transition-all ${
                    isActive ? 'bg-primary-50 text-primary-700 dark:bg-primary-900/30 dark:text-primary-400 ring-1 ring-primary-200 dark:ring-primary-800'
                    : isDone ? 'text-emerald-600 dark:text-emerald-400'
                    : 'text-slate-400 dark:text-slate-500'
                  } ${isClickable ? 'cursor-pointer hover:bg-slate-50 dark:hover:bg-slate-800' : 'cursor-not-allowed opacity-60'}`}
                >
                  <div className={`w-7 h-7 rounded-full flex items-center justify-center text-xs font-bold ${
                    isActive ? 'bg-primary-500 text-white shadow-sm shadow-primary-200'
                    : isDone ? 'bg-emerald-500 text-white'
                    : 'bg-slate-200 text-slate-500 dark:bg-slate-700 dark:text-slate-400'
                  }`}>
                    {isDone ? <CheckCircle className="w-4 h-4" /> : <span>{idx + 1}</span>}
                  </div>
                  <span className="hidden sm:inline">{t(s.labelKey)}</span>
                </button>
                {!isLast && (
                  <div className={`flex-1 h-0.5 mx-2 ${isDone ? 'bg-emerald-400' : 'bg-slate-200 dark:bg-slate-700'}`} />
                )}
              </div>
            )
          })}
        </div>
      </Card>

      {/* Session Summary Bar */}
      {session.customerId && (
        <Card className="p-3">
          <div className="flex flex-wrap items-center gap-2">
            <div className="flex items-center gap-2 px-2.5 py-1.5 rounded-md bg-slate-50 dark:bg-slate-800/50 text-sm">
              <User className="w-3.5 h-3.5 text-slate-400" />
              <span className="font-medium text-slate-700 dark:text-slate-200">{session.customerName}</span>
              <span className="text-xs text-slate-400">({session.customerExternalId})</span>
              {tierBadge(session.customerTier)}
            </div>
            {session.channel && (
              <div className="flex items-center gap-2 px-2.5 py-1.5 rounded-md bg-slate-50 dark:bg-slate-800/50 text-sm">
                <Store className="w-3.5 h-3.5 text-slate-400" />
                <span className="text-slate-600 dark:text-slate-300">{session.channel}</span>
                <span className="text-slate-300">/</span>
                <span className="font-medium text-slate-700 dark:text-slate-200">{session.storeCode}</span>
              </div>
            )}
            {itemCount > 0 && (
              <div className="flex items-center gap-2 px-2.5 py-1.5 rounded-md bg-slate-50 dark:bg-slate-800/50 text-sm">
                <ShoppingCart className="w-3.5 h-3.5 text-slate-400" />
                <span className="text-slate-600 dark:text-slate-300">{itemCount} {t('trading.itemCount')}</span>
                <span className="font-semibold text-primary-600">¥{totalAmount.toLocaleString()}</span>
              </div>
            )}
            {session.appliedCampaign && (
              <div className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-md bg-emerald-50 dark:bg-emerald-900/20 text-sm">
                <Tag className="w-3.5 h-3.5 text-emerald-500" />
                <span className="text-emerald-700 dark:text-emerald-400 text-xs font-medium">{session.appliedCampaign.name}</span>
              </div>
            )}
            {session.placementStatus === 'placed' && session.orderNo && (
              <div className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-md bg-emerald-50 dark:bg-emerald-900/20 text-sm">
                <CheckCircle className="w-3.5 h-3.5 text-emerald-500" />
                <span className="text-emerald-700 dark:text-emerald-400 text-xs font-medium">{session.orderNo}</span>
              </div>
            )}
            {session.placementStatus === 'failed' && (
              <div className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-md bg-rose-50 dark:bg-rose-900/20 text-sm">
                <AlertTriangle className="w-3.5 h-3.5 text-rose-500" />
                <span className="text-rose-700 dark:text-rose-400 text-xs font-medium">{t('trading.orderFailed')}</span>
              </div>
            )}
            {session.placementStatus === 'unknown' && (
              <div className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-md bg-amber-50 dark:bg-amber-900/20 text-sm">
                <AlertTriangle className="w-3.5 h-3.5 text-amber-500" />
                <span className="text-amber-700 dark:text-amber-400 text-xs font-medium">{t('trading.orderUnknown')}</span>
              </div>
            )}
            <button onClick={clearSession} className="ml-auto text-xs text-rose-500 hover:text-rose-600 hover:bg-rose-50 dark:hover:bg-rose-900/20 px-2 py-1 rounded-md transition-colors flex items-center gap-1">
              <RotateCcw className="w-3 h-3" />{t('trading.reset')}
            </button>
          </div>
        </Card>
      )}

      {/* Placement result / error display */}
      {session.placementStatus === 'failed' && session.errorMessage && (
        <Card className="p-4 border-l-4 border-l-rose-500 bg-rose-50 dark:bg-rose-900/20">
          <div className="text-sm text-rose-700 dark:text-rose-300 font-medium">{t('trading.orderFailed')}</div>
          <div className="text-xs text-rose-600 dark:text-rose-400 mt-1">{session.errorMessage}</div>
          <div className="text-xs text-slate-500 mt-2">{t('trading.retryHint')}</div>
        </Card>
      )}
      {session.placementStatus === 'unknown' && (
        <Card className="p-4 border-l-4 border-l-amber-500 bg-amber-50 dark:bg-amber-900/20">
          <div className="text-sm text-amber-700 dark:text-amber-300 font-medium">{t('trading.orderUnknown')}</div>
          <div className="text-xs text-amber-600 dark:text-amber-400 mt-1">
            {session.errorMessage || t('trading.unknownHint')}
          </div>
          <div className="text-xs text-slate-500 mt-2">{t('trading.unknownHint')}</div>
        </Card>
      )}
      {session.placementStatus === 'placed' && session.orderNo && (
        <Card className="p-4 border-l-4 border-l-emerald-500 bg-emerald-50 dark:bg-emerald-900/20">
          <div className="text-sm text-emerald-700 dark:text-emerald-300 font-medium">{t('trading.orderSuccess')}</div>
          <div className="text-xs text-emerald-600 dark:text-emerald-400 mt-1">{t('common.orderNoLabel')}: {session.orderNo}</div>
          <div className="flex gap-2 mt-3">
            <Button size="sm" onClick={handleViewOrder}>{t('trading.viewOrder')}</Button>
            <Button size="sm" variant="ghost" onClick={handleViewSaga}>{t('trading.viewSaga')}</Button>
          </div>
        </Card>
      )}

      {/* Step 0: Customer Selection */}
      {currentStep === 0 && (
        <div className="space-y-4 animate-in fade-in duration-300">
          <div className="flex items-center gap-3">
            <div className="relative flex-1 max-w-sm">
              <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
              <Input
                placeholder={t('trading.searchCustomer')}
                value={customerSearch}
                onChange={e => { setCustomerSearch(e.target.value); setCustomerPage(1) }}
                className="pl-9 w-full"
              />
            </div>
          </div>
          <DataTable
            columns={customerColumns}
            dataSource={customers}
            rowKey="id"
            loading={customersLoading}
          />
          {customers.length === 0 && !customersLoading && (
            <Card className="p-10 text-center">
              <div className="w-16 h-16 rounded-full bg-slate-50 dark:bg-slate-800 flex items-center justify-center mx-auto mb-4">
                <User className="w-8 h-8 text-slate-300" />
              </div>
              <p className="text-slate-600 dark:text-slate-300 font-medium">{t('trading.noCustomers')}</p>
              <p className="text-xs text-slate-400 mt-1">{t('trading.addCustomerHint')}</p>
            </Card>
          )}
          <Pagination current={customerPage} pageSize={CUSTOMER_PAGE_SIZE} total={customerTotal} onChange={setCustomerPage} />
        </div>
      )}

      {/* Step 1: Product Selection */}
      {currentStep === 1 && (
        <div className="space-y-4 animate-in fade-in duration-300">
          <div className="flex items-center gap-3">
            <div className="relative flex-1 max-w-sm">
              <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
              <Input
                placeholder={t('trading.searchProduct')}
                value={productSearch}
                onChange={e => { setProductSearch(e.target.value); setProductPage(1) }}
                className="pl-9 w-full"
              />
            </div>
            <Select
              value={productStatus}
              onChange={v => { setProductStatus(v); setProductPage(1) }}
              options={[
                { value: '', label: t('trading.allStatus') },
                { value: 'ACTIVE', label: t('trading.active') },
                { value: 'INACTIVE', label: t('trading.inactive') },
              ]}
              className="w-36"
            />
          </div>
          <DataTable
            columns={productColumns}
            dataSource={products}
            rowKey="id"
            loading={productsLoading}
          />
          {products.length === 0 && !productsLoading && (
            <Card className="p-10 text-center">
              <div className="w-16 h-16 rounded-full bg-slate-50 dark:bg-slate-800 flex items-center justify-center mx-auto mb-4">
                <Package className="w-8 h-8 text-slate-300" />
              </div>
              <p className="text-slate-600 dark:text-slate-300 font-medium">{t('trading.noProducts')}</p>
              <p className="text-xs text-slate-400 mt-1">{t('trading.addProductHint')}</p>
            </Card>
          )}
          <Pagination current={productPage} pageSize={PRODUCT_PAGE_SIZE} total={productTotal} onChange={setProductPage} />
        </div>
      )}

      {/* Step 2: Basket */}
      {currentStep === 2 && (
        <div className="space-y-4 animate-in fade-in duration-300">
          {session.items.length === 0 ? (
            <Card className="p-10 text-center">
              <div className="w-16 h-16 rounded-full bg-slate-50 dark:bg-slate-800 flex items-center justify-center mx-auto mb-4">
                <ShoppingBag className="w-8 h-8 text-slate-300" />
              </div>
              <p className="text-slate-600 dark:text-slate-300 font-medium">{t('trading.emptyBasketTitle')}</p>
              <p className="text-xs text-slate-400 mt-1 mb-4">{t('trading.emptyBasket')}</p>
              <Button onClick={() => setStep(1)}>{t('trading.goSelectProduct')}</Button>
            </Card>
          ) : (
            <div className="space-y-3">
              <div className="flex justify-between items-center">
                <h3 className="text-sm font-medium text-slate-700 dark:text-slate-300">{t('trading.stepBasket')} ({itemCount} {t('trading.itemCount')})</h3>
                <Button size="sm" variant="ghost" className="text-rose-500 hover:text-rose-600" onClick={() => {
                  confirmDialog({
                    title: t('trading.clearBasket'),
                    content: t('trading.clearBasket'),
                    okText: t('common.confirm'),
                    cancelText: t('common.cancel'),
                    okButtonProps: { danger: true },
                    onOk: () => { session.items.forEach(i => removeItem(i.sku)) },
                  })
                }}>
                  <Trash2 className="w-3.5 h-3.5 mr-1" />{t('trading.clearBasket')}
                </Button>
              </div>
              {session.items.map(item => (
                <Card key={item.sku} className="p-4 flex items-center gap-4 group">
                  {item.imageUrl ? (
                    <img src={item.imageUrl} alt={item.name} className="w-14 h-14 rounded-lg object-cover" />
                  ) : (
                    <div className="w-14 h-14 rounded-lg bg-slate-100 dark:bg-slate-800 flex items-center justify-center"><ImageIcon className="w-6 h-6 text-slate-400" /></div>
                  )}
                  <div className="flex-1 min-w-0">
                    <div className="font-medium truncate">{item.name}</div>
                    <div className="text-xs text-slate-500">{item.sku} · {item.category}</div>
                  </div>
                  <div className="text-right min-w-[80px]">
                    <div className="font-medium">¥{item.price.toLocaleString()}</div>
                    <div className="text-[10px] text-slate-400">{item.currency}</div>
                  </div>
                  <div className="flex items-center gap-1.5">
                    <Button size="sm" variant="ghost" className="w-7 h-7 p-0 min-w-0" onClick={() => updateQty(item.sku, item.qty - 1)} disabled={item.qty <= 1}>
                      <Minus className="w-3 h-3" />
                    </Button>
                    <span className="w-8 text-center text-sm font-medium tabular-nums">{item.qty}</span>
                    <Button size="sm" variant="ghost" className="w-7 h-7 p-0 min-w-0" onClick={() => updateQty(item.sku, item.qty + 1)}>
                      <Plus className="w-3 h-3" />
                    </Button>
                  </div>
                  <div className="min-w-[80px] text-right font-bold text-slate-800 dark:text-slate-100">
                    ¥{(item.price * item.qty).toLocaleString()}
                  </div>
                  <Button size="sm" variant="ghost" className="text-slate-400 hover:text-rose-500 p-1 h-auto" onClick={() => removeItem(item.sku)} title={t('trading.remove')}>
                    <Trash2 className="w-4 h-4" />
                  </Button>
                </Card>
              ))}
              <Card className="p-4 bg-slate-50 dark:bg-slate-800/30">
                <div className="space-y-2">
                  <div className="flex justify-between text-sm">
                    <span className="text-slate-500">{t('trading.subtotal')}</span>
                    <span className="text-slate-700 dark:text-slate-200">¥{subtotal.toLocaleString()}</span>
                  </div>
                  {session.discountAmount > 0 && (
                    <div className="flex justify-between text-sm text-emerald-600">
                      <span>{t('trading.discount')} ({session.appliedCampaign?.name})</span>
                      <span>-¥{session.discountAmount.toLocaleString()}</span>
                    </div>
                  )}
                  <div className="border-t border-slate-200 dark:border-slate-700 pt-2 flex justify-between items-center">
                    <span className="text-slate-500 font-medium">{t('trading.total')}</span>
                    <span className="text-2xl font-bold text-primary-600">¥{totalAmount.toLocaleString()}</span>
                  </div>
                </div>
              </Card>
            </div>
          )}
        </div>
      )}

      {/* Step 3: Checkout */}
      {currentStep === 3 && (
        <div className="space-y-4 animate-in fade-in duration-300">
          {!backendReady && (
            <Card className="p-4 border-l-4 border-l-slate-400 bg-slate-50 dark:bg-slate-800">
              <div className="flex items-center gap-2 text-sm text-slate-600 dark:text-slate-300">
                <AlertTriangle className="w-4 h-4" />
                <span className="font-medium">{t('trading.backendNotReady')}</span>
              </div>
              <div className="text-xs text-slate-500 mt-1">{t('trading.backendNotReadyDesc')}</div>
            </Card>
          )}

          {!session.channel ? (
            <div className="space-y-4">
              <h3 className="text-sm font-medium text-slate-700 dark:text-slate-300">{t('trading.selectChannel')}</h3>
              {channels.length === 0 ? (
                <Card className="p-8 text-center">
                  <Building2 className="w-10 h-10 mx-auto mb-3 text-slate-300" />
                  <p className="text-slate-500">{t('trading.noStoreData')}</p>
                  <p className="text-xs text-slate-400 mt-1">{t('trading.noStoreHint')}</p>
                </Card>
              ) : (
                <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                  {channels.map(ch => {
                    const Icon = ch.icon
                    const active = selectedChannel === ch.code
                    return (
                      <button
                        key={ch.code}
                        onClick={() => { setSelectedChannel(ch.code); setSelectedStore('') }}
                        className={`p-4 rounded-lg border text-left transition-all ${
                          active
                            ? 'border-primary-500 bg-primary-50 dark:bg-primary-900/20 ring-1 ring-primary-200'
                            : 'border-slate-200 dark:border-slate-700 hover:bg-slate-50 dark:hover:bg-slate-800'
                        }`}
                      >
                        <div className="flex items-center gap-2 mb-1">
                          <Icon className={`w-5 h-5 ${active ? 'text-primary-600' : 'text-slate-500'}`} />
                          <span className={`font-medium ${active ? 'text-primary-700' : 'text-slate-700 dark:text-slate-200'}`}>{ch.label}</span>
                        </div>
                        <div className="text-xs text-slate-500">{ch.code}</div>
                      </button>
                    )
                  })}
                </div>
              )}

              {selectedChannel && (
                <>
                  <h3 className="text-sm font-medium text-slate-700 dark:text-slate-300 mt-4">{t('trading.selectStore')}</h3>
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                    {(channelStores[selectedChannel] || []).map((st: any) => {
                      const active = selectedStore === st.code
                      return (
                        <button
                          key={st.code}
                          onClick={() => setSelectedStore(st.code)}
                          className={`p-4 rounded-lg border text-left transition-all ${
                            active
                              ? 'border-primary-500 bg-primary-50 dark:bg-primary-900/20 ring-1 ring-primary-200'
                              : 'border-slate-200 dark:border-slate-700 hover:bg-slate-50 dark:hover:bg-slate-800'
                          }`}
                        >
                          <div className="flex items-center gap-2">
                            <Store className={`w-4 h-4 ${active ? 'text-primary-500' : 'text-slate-400'}`} />
                            <div className={`font-medium ${active ? 'text-primary-700' : 'text-slate-700 dark:text-slate-200'}`}>{st.name || st.label || st.code}</div>
                          </div>
                          <div className="text-xs text-slate-500 font-mono mt-0.5">{st.code}</div>
                          {st.city && <div className="text-xs text-slate-400 mt-1">{st.city}</div>}
                        </button>
                      )
                    })}
                  </div>
                </>
              )}

              <div className="flex justify-end pt-4">
                <Button onClick={handleConfirmChannel} disabled={!selectedChannel || !selectedStore}>
                  {t('trading.confirmChannel')} <ArrowRight className="w-4 h-4 ml-1" />
                </Button>
              </div>
            </div>
          ) : (
            <div className="space-y-4">
              {/* Order Summary */}
              <Card className="p-4 space-y-3">
                <h3 className="font-medium text-slate-800 dark:text-slate-100 flex items-center gap-1.5">
                  <ScrollText className="w-4 h-4 text-primary-500" />{t('trading.orderSummary')}
                </h3>
                <div className="space-y-2">
                  <div className="flex justify-between items-center text-sm py-1.5 border-b border-slate-100 dark:border-slate-800">
                    <span className="text-slate-500 flex items-center gap-1.5"><User className="w-3.5 h-3.5" />{t('trading.customer')}</span>
                    <span className="font-medium">{session.customerName} <span className="text-slate-400">({session.customerExternalId})</span></span>
                  </div>
                  <div className="flex justify-between items-center text-sm py-1.5 border-b border-slate-100 dark:border-slate-800">
                    <span className="text-slate-500 flex items-center gap-1.5"><Globe className="w-3.5 h-3.5" />{t('trading.channel')}</span>
                    <Badge tone="info" size="sm">{session.channel}</Badge>
                  </div>
                  <div className="flex justify-between items-center text-sm py-1.5 border-b border-slate-100 dark:border-slate-800">
                    <span className="text-slate-500 flex items-center gap-1.5"><Store className="w-3.5 h-3.5" />{t('trading.store')}</span>
                    <span className="font-mono text-xs">{session.storeCode}</span>
                  </div>
                  <div className="flex justify-between items-center text-sm py-1.5">
                    <span className="text-slate-500 flex items-center gap-1.5"><Package className="w-3.5 h-3.5" />{t('trading.qty')}</span>
                    <span>{itemCount} {t('trading.itemCount')}</span>
                  </div>
                </div>
                <div className="border-t border-slate-200 dark:border-slate-700 pt-3 space-y-2">
                  <div className="flex justify-between text-sm">
                    <span className="text-slate-500">{t('trading.subtotal')}</span>
                    <span className="text-slate-700 dark:text-slate-200">¥{subtotal.toLocaleString()}</span>
                  </div>
                  {session.discountAmount > 0 && (
                    <div className="flex justify-between text-sm text-emerald-600">
                      <span>{t('trading.discount')} ({session.appliedCampaign?.name})</span>
                      <span>-¥{session.discountAmount.toLocaleString()}</span>
                    </div>
                  )}
                  <div className="flex justify-between items-center pt-2 border-t border-dashed border-slate-200 dark:border-slate-700">
                    <span className="text-slate-700 dark:text-slate-200 font-medium">{t('trading.total')}</span>
                    <span className="text-2xl font-bold text-primary-600">¥{totalAmount.toLocaleString()}</span>
                  </div>
                </div>
              </Card>

              {/* High-value warning */}
              {totalAmount >= APPROVAL_THRESHOLD && (
                <Card className="p-4 border-l-4 border-l-amber-500 bg-amber-50 dark:bg-amber-900/20">
                  <div className="flex items-start gap-2">
                    <ShieldAlert className="w-5 h-5 text-amber-500 flex-shrink-0 mt-0.5" />
                    <div>
                      <div className="text-sm font-medium text-amber-700 dark:text-amber-300">{t('trading.highValueWarning')}</div>
                      <div className="text-xs text-amber-600 dark:text-amber-400 mt-0.5">{t('trading.highValueDesc', { amount: APPROVAL_THRESHOLD.toLocaleString() })}</div>
                    </div>
                  </div>
                </Card>
              )}

              {/* Promotions */}
              {session.items.length > 0 && (
                <Card className="p-4">
                  <div className="flex items-center justify-between mb-2">
                    <h3 className="text-sm font-medium flex items-center gap-1"><Tag className="w-4 h-4" />{t('trading.promotion')}</h3>
                    {bestCampaign && (
                      <Button size="sm" variant="ghost" onClick={applyBestCampaign}>
                        {t('trading.apply')}
                      </Button>
                    )}
                  </div>
                  {appliedCampaigns.length === 0 ? (
                    <div className="text-xs text-slate-500">{t('trading.noPromotion')}</div>
                  ) : (
                    <div className="space-y-2">
                      {appliedCampaigns.map((c: any) => (
                        <div key={c.campaignNo || c.id} className="flex items-center justify-between text-sm p-2 rounded bg-slate-50 dark:bg-slate-800">
                          <span>{c.name}</span>
                          <Badge tone="success" size="sm">-¥{(c.discountAmount || c.discount || 0).toLocaleString()}</Badge>
                        </div>
                      ))}
                    </div>
                  )}
                </Card>
              )}

              {/* Payment Method */}
              <Card className="p-4">
                <h3 className="text-sm font-medium mb-3 flex items-center gap-1"><Wallet className="w-4 h-4" />{t('trading.paymentMethod')}</h3>
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                  {PAYMENT_METHODS.map(pm => {
                    const Icon = pm.icon
                    const active = session.paymentMethod === pm.code
                    return (
                      <button
                        key={pm.code}
                        onClick={() => setPaymentMethod(pm.code)}
                        className={`p-3 rounded-lg border text-center transition-all ${
                          active ? 'border-primary-500 bg-primary-50 dark:bg-primary-900/20 ring-1 ring-primary-200' : 'border-slate-200 dark:border-slate-700 hover:bg-slate-50'
                        }`}
                      >
                        <Icon className={`w-5 h-5 mx-auto mb-1 ${active ? 'text-primary-600' : 'text-slate-500'}`} />
                        <div className={`text-xs ${active ? 'text-primary-700 font-medium' : 'text-slate-600'}`}>{t(pm.labelKey)}</div>
                      </button>
                    )
                  })}
                </div>
              </Card>

              {/* Delivery Method */}
              <Card className="p-4">
                <h3 className="text-sm font-medium mb-3 flex items-center gap-1"><Truck className="w-4 h-4" />{t('trading.deliveryMethod')}</h3>
                <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
                  {DELIVERY_METHODS.map(dm => {
                    const Icon = dm.icon
                    const active = session.deliveryMethod === dm.code
                    return (
                      <button
                        key={dm.code}
                        onClick={() => setDeliveryMethod(dm.code)}
                        className={`p-3 rounded-lg border text-left flex items-center gap-3 transition-all ${
                          active ? 'border-primary-500 bg-primary-50 dark:bg-primary-900/20 ring-1 ring-primary-200' : 'border-slate-200 dark:border-slate-700 hover:bg-slate-50'
                        }`}
                      >
                        <Icon className={`w-5 h-5 ${active ? 'text-primary-600' : 'text-slate-500'}`} />
                        <div className="flex-1">
                          <div className={`text-sm ${active ? 'text-primary-700 font-medium' : 'text-slate-600'}`}>{t(dm.labelKey)}</div>
                          <div className="text-[10px] text-slate-400 flex items-center gap-1.5 mt-0.5">
                            <Clock className="w-3 h-3" />{dm.est}
                            <span>·</span>
                            <span>{dm.fee === 0 ? t('trading.free') : `¥${dm.fee}`}</span>
                          </div>
                        </div>
                      </button>
                    )
                  })}
                </div>
              </Card>

              {/* Remark */}
              <Card className="p-4">
                <TextArea
                  label={t('trading.orderRemark')}
                  value={session.remark || ''}
                  onChange={e => setRemark(e.target.value)}
                  placeholder={t('trading.remarkPlaceholder')}
                  rows={2}
                />
              </Card>

              <div className="flex justify-between">
                <Button variant="ghost" onClick={() => { setSelectedChannel(''); setSelectedStore(''); setChannelAndStore('', '', '', '') }}>
                  <ChevronLeft className="w-4 h-4 mr-1" />{t('trading.reset')}
                </Button>
                <Button
                  onClick={() => {
                    if (totalAmount >= APPROVAL_THRESHOLD) {
                      setConfirmOpen(true)
                    } else {
                      handlePlaceOrder()
                    }
                  }}
                  disabled={placing || session.items.length === 0 || !backendReady || session.placementStatus === 'placed'}
                >
                  {placing ? <Loader2 className="w-4 h-4 mr-1 animate-spin" /> : <CreditCard className="w-4 h-4 mr-1" />}
                  {session.placementStatus === 'placed' ? t('trading.orderPlaced') : t('trading.confirmOrder')}
                </Button>
              </div>
            </div>
          )}

          {/* Confirm Dialog for high-value orders */}
          <Modal
            open={confirmOpen}
            title={t('trading.placeOrderConfirmTitle')}
            onClose={() => setConfirmOpen(false)}
            size="md"
          >
            <div className="space-y-4">
              <div className="flex items-start gap-3 p-3 rounded-lg bg-amber-50 dark:bg-amber-900/20">
                <ShieldAlert className="w-5 h-5 text-amber-500 flex-shrink-0 mt-0.5" />
                <div>
                  <div className="text-sm font-medium text-amber-700 dark:text-amber-300">{t('trading.highValueWarning')}</div>
                  <div className="text-xs text-amber-600 dark:text-amber-400 mt-0.5">{t('trading.highValueDesc', { amount: APPROVAL_THRESHOLD.toLocaleString() })}</div>
                </div>
              </div>
              <div className="flex justify-between text-sm py-2 border-t border-slate-100 dark:border-slate-800">
                <span className="text-slate-500">{t('trading.total')}</span>
                <span className="font-bold text-primary-600">¥{totalAmount.toLocaleString()}</span>
              </div>
              <div className="flex justify-end gap-2">
                <Button variant="ghost" onClick={() => setConfirmOpen(false)}>{t('common.cancel')}</Button>
                <Button onClick={() => { setConfirmOpen(false); handlePlaceOrder() }}>{t('trading.confirmPlaceOrder')}</Button>
              </div>
            </div>
          </Modal>
        </div>
      )}

      {/* Navigation between steps */}
      <div className="flex justify-between pt-4 border-t border-slate-200 dark:border-slate-700">
        <Button
          variant="ghost"
          onClick={() => setStep(Math.max(0, currentStep - 1))}
          disabled={currentStep === 0}
        >
          <ChevronLeft className="w-4 h-4 mr-1" />{t('trading.previous')}
        </Button>
        <Button
          onClick={() => {
            if (currentStep === 0 && !session.customerId) { toast.error(t('trading.selectCustomer')); return }
            if (currentStep === 2 && session.items.length === 0) { toast.error(t('trading.emptyBasket')); return }
            setStep(Math.min(STEPS.length - 1, currentStep + 1))
          }}
          disabled={currentStep >= STEPS.length - 1}
        >
          {t('trading.next')}<ChevronRight className="w-4 h-4 ml-1" />
        </Button>
      </div>

      {/* Customer 360° Drawer */}
      <Drawer
        open={!!drawerCustomerId}
        onClose={() => setDrawerCustomerId(null)}
        title={t('trading.customer360')}
        width="480px"
      >
        {customer360Data ? (
          <div className="space-y-5">
            <div className="flex items-center gap-3">
              <div className="w-14 h-14 rounded-full bg-primary-100 dark:bg-primary-900/30 flex items-center justify-center text-primary-600 font-bold text-xl">
                {(customer360Data.name || '?').charAt(0)}
              </div>
              <div>
                <div className="font-medium text-base">{customer360Data.name || customer360Data.customerNo}</div>
                <div className="text-xs text-slate-500">{customer360Data.customerNo}</div>
              </div>
              {customer360Data.tier && tierBadge(customer360Data.tier)}
            </div>
            <div className="grid grid-cols-2 gap-3">
              <Card className="p-3 text-center">
                <div className="text-lg font-bold text-primary-600">¥{(customer360Data.lifetimeValue || 0).toLocaleString()}</div>
                <div className="text-xs text-slate-500">{t('trading.lifetimeValue')}</div>
              </Card>
              <Card className="p-3 text-center">
                <div className="text-lg font-bold">{customer360Data.orderCount || 0}</div>
                <div className="text-xs text-slate-500">{t('trading.orderCount')}</div>
              </Card>
            </div>
            {customer360Data.lastOrderAt && (
              <div className="flex items-center gap-2 text-sm text-slate-500 px-1">
                <Calendar className="w-4 h-4" />
                {t('trading.lastOrder')}: {new Date(customer360Data.lastOrderAt).toLocaleDateString()}
              </div>
            )}
            {/* Recent Orders */}
            {customer360Data.recentOrders && customer360Data.recentOrders.length > 0 && (
              <div className="space-y-2">
                <h4 className="text-xs font-semibold text-slate-500 uppercase tracking-wider flex items-center gap-1">
                  <History className="w-3.5 h-3.5" />{t('trading.recentOrders')}
                </h4>
                <div className="space-y-2">
                  {customer360Data.recentOrders.slice(0, 5).map((order: any, idx: number) => (
                    <div key={idx} className="flex items-center justify-between text-sm p-2 rounded bg-slate-50 dark:bg-slate-800">
                      <span className="font-mono text-xs text-slate-500">{order.orderNo}</span>
                      <span className="font-medium">¥{(order.amount || 0).toLocaleString()}</span>
                      <Badge size="sm" tone={order.status === 'PLACED' ? 'success' : 'default'}>{order.status}</Badge>
                    </div>
                  ))}
                </div>
              </div>
            )}
            {/* Preferences */}
            {customer360Data.preferences && customer360Data.preferences.length > 0 && (
              <div className="space-y-2">
                <h4 className="text-xs font-semibold text-slate-500 uppercase tracking-wider flex items-center gap-1">
                  <SlidersHorizontal className="w-3.5 h-3.5" />{t('trading.customerPreferences')}
                </h4>
                <div className="flex flex-wrap gap-1.5">
                  {customer360Data.preferences.map((pref: string, idx: number) => (
                    <Badge key={idx} tone="info" size="sm">{pref}</Badge>
                  ))}
                </div>
              </div>
            )}
          </div>
        ) : (
          <div className="flex items-center justify-center gap-2 py-12 text-sm text-slate-400">
            <Loader2 className="w-4 h-4 animate-spin" />
            {t('common.loading')}
          </div>
        )}
      </Drawer>

      {/* Product Detail Modal */}
      <Modal
        open={!!modalProduct}
        title={t('trading.productDetail')}
        onClose={() => setModalProduct(null)}
        size="lg"
      >
        {modalProduct && (
          <div className="space-y-5">
            <div className="flex gap-5">
              {modalProduct.imageUrl || modalProduct.coverImage ? (
                <img src={modalProduct.imageUrl || modalProduct.coverImage} alt={modalProduct.name} className="w-36 h-36 rounded-xl object-cover" />
              ) : (
                <div className="w-36 h-36 rounded-xl bg-slate-100 dark:bg-slate-800 flex items-center justify-center"><ImageIcon className="w-12 h-12 text-slate-400" /></div>
              )}
              <div className="flex-1 min-w-0">
                <h4 className="font-medium text-lg">{modalProduct.name}</h4>
                <div className="text-sm text-slate-500 mt-1 font-mono">{modalProduct.sku}</div>
                <div className="flex items-center gap-2 mt-2">
                  <Badge tone="info">{modalProduct.category || '—'}</Badge>
                  {stockBadge(inventoryMap[modalProduct.sku] ?? 999, t)}
                </div>
                <div className="text-2xl font-bold text-primary-600 mt-3">¥{Number(modalProduct.price).toLocaleString()}</div>
              </div>
            </div>
            {/* Specifications */}
            {modalProduct.specifications && Object.keys(modalProduct.specifications).length > 0 && (
              <div className="space-y-2">
                <h4 className="text-xs font-semibold text-slate-500 uppercase tracking-wider flex items-center gap-1">
                  <Fingerprint className="w-3.5 h-3.5" />{t('trading.specifications')}
                </h4>
                <div className="grid grid-cols-2 gap-2">
                  {Object.entries(modalProduct.specifications).map(([key, val]: [string, any]) => (
                    <div key={key} className="flex justify-between text-sm p-2 rounded bg-slate-50 dark:bg-slate-800">
                      <span className="text-slate-500">{key}</span>
                      <span className="font-medium">{String(val)}</span>
                    </div>
                  ))}
                </div>
              </div>
            )}
            {modalProduct.description && (
              <div className="space-y-1">
                <h4 className="text-xs font-semibold text-slate-500 uppercase tracking-wider">{t('trading.productDetail')}</h4>
                <div className="text-sm text-slate-600 dark:text-slate-300 leading-relaxed">{modalProduct.description}</div>
              </div>
            )}
          </div>
        )}
      </Modal>
    </div>
  )
}
