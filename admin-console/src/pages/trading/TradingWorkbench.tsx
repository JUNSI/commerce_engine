import { useState, useMemo, useCallback } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import {
  User, Package, ShoppingCart, CreditCard, CheckCircle, Search, Plus, Minus, Trash2,
  Store, Globe, Crown, Sparkles, Gift, Diamond, ArrowRight, RotateCcw,
  ChevronRight, ChevronLeft, Loader2, AlertTriangle, Eye, TrendingUp,
  Calendar, MapPin, Truck, Wallet, Tag, FileText, ImageIcon,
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
import { toast } from '@/utils/toast'

const STEPS = [
  { key: 0, labelKey: 'trading.stepSelectCustomer', icon: User },
  { key: 1, labelKey: 'trading.stepSelectProduct', icon: Package },
  { key: 2, labelKey: 'trading.stepBasket', icon: ShoppingCart },
  { key: 3, labelKey: 'trading.stepCheckout', icon: CreditCard },
]

const PAYMENT_METHODS = [
  { code: 'ALIPAY', labelKey: 'trading.alipay', icon: Wallet },
  { code: 'WECHAT_PAY', labelKey: 'trading.wechatPay', icon: Wallet },
  { code: 'UNIONPAY', labelKey: 'trading.unionPay', icon: CreditCard },
  { code: 'CREDIT_CARD', labelKey: 'trading.creditCard', icon: CreditCard },
]

const DELIVERY_METHODS = [
  { code: 'EXPRESS', labelKey: 'trading.express', icon: Truck },
  { code: 'PICKUP', labelKey: 'trading.pickup', icon: MapPin },
  { code: 'SAME_DAY', labelKey: 'trading.sameDay', icon: TrendingUp },
]

const APPROVAL_THRESHOLD = 100000

function tierIcon(tier?: string) {
  if (tier === 'VIC') return <Diamond className="w-4 h-4 text-violet-500" />
  if (tier === 'PLATINUM') return <Sparkles className="w-4 h-4 text-sky-500" />
  if (tier === 'GOLD') return <Gift className="w-4 h-4 text-amber-500" />
  return <Crown className="w-4 h-4 text-slate-400" />
}

function tierBadge(tier?: string) {
  const map: Record<string, any> = {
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

  const currentStep = session.step
  const placing = session.placementStatus === 'placing'
  const backendReady = true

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
      <div className="flex items-center gap-2">
        {r.imageUrl || r.coverImage ? (
          <img src={r.imageUrl || r.coverImage} alt={v} className="w-8 h-8 rounded object-cover" />
        ) : (
          <div className="w-8 h-8 rounded bg-slate-100 dark:bg-slate-800 flex items-center justify-center"><ImageIcon className="w-4 h-4 text-slate-400" /></div>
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
      {/* Stepper */}
      <Card className="p-4">
        <div className="flex items-center gap-2">
          {STEPS.map((s, idx) => {
            const Icon = s.icon
            const isActive = currentStep === s.key
            const isDone = currentStep > s.key
            const isClickable = currentStep >= s.key
            return (
              <div key={s.key} className="flex items-center gap-2 flex-1">
                <button
                  onClick={() => isClickable && setStep(s.key)}
                  className={`flex items-center gap-2 px-3 py-2 rounded-lg text-sm font-medium transition-colors ${
                    isActive ? 'bg-primary-50 text-primary-700 dark:bg-primary-900/30 dark:text-primary-400'
                    : isDone ? 'text-emerald-600 dark:text-emerald-400'
                    : 'text-slate-400 dark:text-slate-500'
                  } ${isClickable ? 'cursor-pointer hover:bg-slate-50 dark:hover:bg-slate-800' : 'cursor-not-allowed'}`}
                >
                  <div className={`w-6 h-6 rounded-full flex items-center justify-center text-xs ${
                    isActive ? 'bg-primary-500 text-white'
                    : isDone ? 'bg-emerald-500 text-white'
                    : 'bg-slate-200 text-slate-500 dark:bg-slate-700 dark:text-slate-400'
                  }`}>
                    {isDone ? <CheckCircle className="w-3.5 h-3.5" /> : <Icon className="w-3.5 h-3.5" />}
                  </div>
                  <span className="hidden sm:inline">{t(s.labelKey)}</span>
                </button>
                {idx < STEPS.length - 1 && (
                  <ChevronRight className={`w-4 h-4 flex-shrink-0 ${isDone ? 'text-emerald-400' : 'text-slate-300 dark:text-slate-600'}`} />
                )}
              </div>
            )
          })}
        </div>
      </Card>

      {/* Session Summary Bar */}
      {session.customerId && (
        <div className="flex flex-wrap items-center gap-3 text-sm">
          <Badge tone="info" className="flex items-center gap-1">
            <User className="w-3 h-3" />
            {session.customerName} ({session.customerExternalId}) {tierBadge(session.customerTier)}
          </Badge>
          {session.channel && (
            <Badge tone="success" className="flex items-center gap-1">
              <Store className="w-3 h-3" />
              {session.channel} / {session.storeCode}
            </Badge>
          )}
          {itemCount > 0 && (
            <Badge tone="warning" className="flex items-center gap-1">
              <ShoppingCart className="w-3 h-3" />
              {itemCount} {t('trading.itemCount')} / ¥{totalAmount.toLocaleString()}
            </Badge>
          )}
          {session.appliedCampaign && (
            <Badge tone="info" className="flex items-center gap-1">
              <Tag className="w-3 h-3" />
              {session.appliedCampaign.name}
            </Badge>
          )}
          {session.placementStatus === 'placed' && session.orderNo && (
            <Badge tone="success" className="flex items-center gap-1">
              <CheckCircle className="w-3 h-3" />
              {session.orderNo}
            </Badge>
          )}
          {session.placementStatus === 'failed' && (
            <Badge tone="danger" className="flex items-center gap-1">
              <AlertTriangle className="w-3 h-3" />
              {t('trading.orderFailed')}
            </Badge>
          )}
          {session.placementStatus === 'unknown' && (
            <Badge tone="warning" className="flex items-center gap-1">
              <AlertTriangle className="w-3 h-3" />
              {t('trading.orderUnknown')}
            </Badge>
          )}
          <button onClick={clearSession} className="text-xs text-rose-500 hover:text-rose-600 underline ml-auto">
            <RotateCcw className="w-3 h-3 inline mr-0.5" />{t('trading.reset')}
          </button>
        </div>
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
        <div className="space-y-4">
          <div className="flex items-center gap-3">
            <Search className="w-4 h-4 text-slate-400" />
            <Input
              placeholder={t('trading.searchCustomer')}
              value={customerSearch}
              onChange={e => { setCustomerSearch(e.target.value); setCustomerPage(1) }}
              className="w-80"
            />
          </div>
          <DataTable
            columns={customerColumns}
            dataSource={customers}
            rowKey="id"
            loading={customersLoading}
          />
          {customers.length === 0 && !customersLoading && (
            <Card className="p-8 text-center text-slate-500">
              <User className="w-10 h-10 mx-auto mb-3 text-slate-300" />
              <p>{t('trading.noCustomers')}</p>
              <p className="text-xs mt-1">{t('trading.addCustomerHint')}</p>
            </Card>
          )}
          <Pagination current={customerPage} pageSize={CUSTOMER_PAGE_SIZE} total={customerTotal} onChange={setCustomerPage} />
        </div>
      )}

      {/* Step 1: Product Selection */}
      {currentStep === 1 && (
        <div className="space-y-4">
          <div className="flex items-center gap-3">
            <Search className="w-4 h-4 text-slate-400" />
            <Input
              placeholder={t('trading.searchProduct')}
              value={productSearch}
              onChange={e => { setProductSearch(e.target.value); setProductPage(1) }}
              className="w-64"
            />
            <select
              value={productStatus}
              onChange={e => { setProductStatus(e.target.value); setProductPage(1) }}
              className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700"
            >
              <option value="">{t('trading.allStatus')}</option>
              <option value="ACTIVE">{t('trading.active')}</option>
              <option value="INACTIVE">{t('trading.inactive')}</option>
            </select>
          </div>
          <DataTable
            columns={productColumns}
            dataSource={products}
            rowKey="id"
            loading={productsLoading}
          />
          {products.length === 0 && !productsLoading && (
            <Card className="p-8 text-center text-slate-500">
              <Package className="w-10 h-10 mx-auto mb-3 text-slate-300" />
              <p>{t('trading.noProducts')}</p>
              <p className="text-xs mt-1">{t('trading.addProductHint')}</p>
            </Card>
          )}
          <Pagination current={productPage} pageSize={PRODUCT_PAGE_SIZE} total={productTotal} onChange={setProductPage} />
        </div>
      )}

      {/* Step 2: Basket */}
      {currentStep === 2 && (
        <div className="space-y-4">
          {session.items.length === 0 ? (
            <Card className="p-8 text-center text-slate-500">
              <ShoppingCart className="w-10 h-10 mx-auto mb-3 text-slate-300" />
              <p>{t('trading.emptyBasket')}</p>
              <Button className="mt-4" onClick={() => setStep(1)}>{t('trading.goSelectProduct')}</Button>
            </Card>
          ) : (
            <div className="space-y-3">
              {session.items.map(item => (
                <Card key={item.sku} className="p-4 flex items-center gap-4">
                  {item.imageUrl ? (
                    <img src={item.imageUrl} alt={item.name} className="w-12 h-12 rounded object-cover" />
                  ) : (
                    <div className="w-12 h-12 rounded bg-slate-100 dark:bg-slate-800 flex items-center justify-center"><ImageIcon className="w-5 h-5 text-slate-400" /></div>
                  )}
                  <div className="flex-1">
                    <div className="font-medium">{item.name}</div>
                    <div className="text-xs text-slate-500">{item.sku} · {item.category}</div>
                  </div>
                  <div className="text-right min-w-[100px]">
                    <div className="font-medium">¥{item.price.toLocaleString()}</div>
                    <div className="text-xs text-slate-500">{item.currency}</div>
                  </div>
                  <div className="flex items-center gap-2">
                    <button
                      onClick={() => updateQty(item.sku, item.qty - 1)}
                      className="w-7 h-7 rounded-md border border-slate-200 flex items-center justify-center hover:bg-slate-50 dark:border-slate-700 dark:hover:bg-slate-800"
                    >
                      <Minus className="w-3 h-3" />
                    </button>
                    <span className="w-8 text-center text-sm font-medium">{item.qty}</span>
                    <button
                      onClick={() => updateQty(item.sku, item.qty + 1)}
                      className="w-7 h-7 rounded-md border border-slate-200 flex items-center justify-center hover:bg-slate-50 dark:border-slate-700 dark:hover:bg-slate-800"
                    >
                      <Plus className="w-3 h-3" />
                    </button>
                  </div>
                  <div className="min-w-[100px] text-right font-bold">
                    ¥{(item.price * item.qty).toLocaleString()}
                  </div>
                  <button
                    onClick={() => removeItem(item.sku)}
                    className="p-2 text-slate-400 hover:text-rose-500 transition-colors"
                    title={t('trading.remove')}
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </Card>
              ))}
              <div className="flex justify-between items-center pt-4 border-t border-slate-200 dark:border-slate-700">
                <div className="text-sm text-slate-500">{t('trading.qty')}: {itemCount} {t('trading.itemCount')}</div>
                <div className="text-right">
                  {session.discountAmount > 0 && (
                    <div className="text-sm text-emerald-600">-{t('trading.discount')}: ¥{session.discountAmount.toLocaleString()}</div>
                  )}
                  <div className="text-xl font-bold">{t('trading.total')} ¥{totalAmount.toLocaleString()}</div>
                </div>
              </div>
            </div>
          )}
        </div>
      )}

      {/* Step 3: Checkout */}
      {currentStep === 3 && (
        <div className="space-y-4">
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
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                {channels.map(ch => {
                  const Icon = ch.icon
                  const active = selectedChannel === ch.code
                  return (
                    <button
                      key={ch.code}
                      onClick={() => { setSelectedChannel(ch.code); setSelectedStore('') }}
                      className={`p-4 rounded-lg border text-left transition-colors ${
                        active
                          ? 'border-primary-500 bg-primary-50 dark:bg-primary-900/20'
                          : 'border-slate-200 dark:border-slate-700 hover:bg-slate-50 dark:hover:bg-slate-800'
                      }`}
                    >
                      <div className="flex items-center gap-2 mb-1">
                        <Icon className={`w-4 h-4 ${active ? 'text-primary-600' : 'text-slate-500'}`} />
                        <span className={`font-medium ${active ? 'text-primary-700' : 'text-slate-700 dark:text-slate-200'}`}>{ch.label}</span>
                      </div>
                      <div className="text-xs text-slate-500">{ch.code}</div>
                    </button>
                  )
                })}
              </div>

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
                          className={`p-4 rounded-lg border text-left transition-colors ${
                            active
                              ? 'border-primary-500 bg-primary-50 dark:bg-primary-900/20'
                              : 'border-slate-200 dark:border-slate-700 hover:bg-slate-50 dark:hover:bg-slate-800'
                          }`}
                        >
                          <div className={`font-medium ${active ? 'text-primary-700' : 'text-slate-700 dark:text-slate-200'}`}>{st.name || st.label || st.code}</div>
                          <div className="text-xs text-slate-500 font-mono">{st.code}</div>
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
                <h3 className="font-medium text-slate-800 dark:text-slate-100">{t('trading.orderSummary')}</h3>
                <div className="grid grid-cols-2 gap-2 text-sm">
                  <div className="text-slate-500">{t('trading.customer')}</div>
                  <div>{session.customerName} ({session.customerExternalId})</div>
                  <div className="text-slate-500">{t('trading.channel')}</div>
                  <div>{session.channel}</div>
                  <div className="text-slate-500">{t('trading.store')}</div>
                  <div>{session.storeCode}</div>
                  <div className="text-slate-500">{t('trading.qty')}</div>
                  <div>{itemCount} {t('trading.itemCount')}</div>
                </div>
                <div className="border-t border-slate-200 dark:border-slate-700 pt-3 space-y-1">
                  <div className="flex justify-between text-sm">
                    <span className="text-slate-500">{t('trading.subtotal')}</span>
                    <span>¥{subtotal.toLocaleString()}</span>
                  </div>
                  {session.discountAmount > 0 && (
                    <div className="flex justify-between text-sm text-emerald-600">
                      <span>{t('trading.discount')} ({session.appliedCampaign?.name})</span>
                      <span>-¥{session.discountAmount.toLocaleString()}</span>
                    </div>
                  )}
                  <div className="flex justify-between items-center pt-1">
                    <span className="text-slate-500">{t('trading.total')}</span>
                    <span className="text-2xl font-bold text-primary-600">¥{totalAmount.toLocaleString()}</span>
                  </div>
                </div>
              </Card>

              {/* Promotions */}
              {session.items.length > 0 && (
                <Card className="p-4">
                  <div className="flex items-center justify-between mb-2">
                    <h3 className="text-sm font-medium flex items-center gap-1"><Tag className="w-4 h-4" />{t('trading.promotion')}</h3>
                    {bestCampaign && (
                      <Button size="sm" variant="ghost" onClick={applyBestCampaign}>
                        {t('trading.apply') || '应用'}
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
                        className={`p-3 rounded-lg border text-center transition-colors ${
                          active ? 'border-primary-500 bg-primary-50 dark:bg-primary-900/20' : 'border-slate-200 dark:border-slate-700 hover:bg-slate-50'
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
                        className={`p-3 rounded-lg border text-left flex items-center gap-2 transition-colors ${
                          active ? 'border-primary-500 bg-primary-50 dark:bg-primary-900/20' : 'border-slate-200 dark:border-slate-700 hover:bg-slate-50'
                        }`}
                      >
                        <Icon className={`w-5 h-5 ${active ? 'text-primary-600' : 'text-slate-500'}`} />
                        <div className={`text-sm ${active ? 'text-primary-700 font-medium' : 'text-slate-600'}`}>{t(dm.labelKey)}</div>
                      </button>
                    )
                  })}
                </div>
              </Card>

              {/* Remark */}
              <Card className="p-4">
                <h3 className="text-sm font-medium mb-2 flex items-center gap-1"><FileText className="w-4 h-4" />{t('trading.orderRemark')}</h3>
                <textarea
                  value={session.remark || ''}
                  onChange={e => setRemark(e.target.value)}
                  placeholder={t('trading.remarkPlaceholder')}
                  className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700 resize-none"
                  rows={2}
                />
              </Card>

              <div className="flex justify-between">
                <Button variant="ghost" onClick={() => { setSelectedChannel(''); setSelectedStore(''); setChannelAndStore('', '', '', '') }}>
                  <ChevronLeft className="w-4 h-4 mr-1" />{t('trading.reset')}
                </Button>
                <Button
                  onClick={handlePlaceOrder}
                  disabled={placing || session.items.length === 0 || !backendReady || session.placementStatus === 'placed'}
                >
                  {placing ? <Loader2 className="w-4 h-4 mr-1 animate-spin" /> : <CreditCard className="w-4 h-4 mr-1" />}
                  {session.placementStatus === 'placed' ? t('trading.orderPlaced') : t('trading.confirmOrder')}
                </Button>
              </div>
            </div>
          )}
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
          onClick={() => setStep(Math.min(STEPS.length - 1, currentStep + 1))}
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
          <div className="space-y-4">
            <div className="flex items-center gap-3">
              <div className="w-12 h-12 rounded-full bg-primary-100 dark:bg-primary-900/30 flex items-center justify-center text-primary-600 font-bold text-lg">
                {(customer360Data.name || '?').charAt(0)}
              </div>
              <div>
                <div className="font-medium">{customer360Data.name || customer360Data.customerNo}</div>
                <div className="text-xs text-slate-500">{customer360Data.customerNo}</div>
              </div>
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
              <div className="flex items-center gap-2 text-sm text-slate-500">
                <Calendar className="w-4 h-4" />
                {t('trading.lastOrder')}: {new Date(customer360Data.lastOrderAt).toLocaleDateString()}
              </div>
            )}
            {customer360Data.tier && (
              <div className="flex items-center gap-2 text-sm">
                <span className="text-slate-500">{t('trading.tier')}:</span>
                {tierBadge(customer360Data.tier)}
              </div>
            )}
          </div>
        ) : (
          <div className="text-sm text-slate-500">{t('common.loading')}</div>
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
          <div className="space-y-4">
            <div className="flex gap-4">
              {modalProduct.imageUrl || modalProduct.coverImage ? (
                <img src={modalProduct.imageUrl || modalProduct.coverImage} alt={modalProduct.name} className="w-32 h-32 rounded-lg object-cover" />
              ) : (
                <div className="w-32 h-32 rounded-lg bg-slate-100 dark:bg-slate-800 flex items-center justify-center"><ImageIcon className="w-10 h-10 text-slate-400" /></div>
              )}
              <div className="flex-1">
                <h4 className="font-medium text-lg">{modalProduct.name}</h4>
                <div className="text-sm text-slate-500 mt-1">{modalProduct.sku}</div>
                <div className="flex items-center gap-2 mt-2">
                  <Badge tone="info">{modalProduct.category || '—'}</Badge>
                  {stockBadge(inventoryMap[modalProduct.sku] ?? 999, t)}
                </div>
                <div className="text-2xl font-bold text-primary-600 mt-3">¥{Number(modalProduct.price).toLocaleString()}</div>
              </div>
            </div>
            {modalProduct.description && (
              <div className="text-sm text-slate-600 dark:text-slate-300">{modalProduct.description}</div>
            )}
          </div>
        )}
      </Modal>
    </div>
  )
}
