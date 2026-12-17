import { useState, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import {
  User, Package, ShoppingCart, CreditCard, CheckCircle, Search, Plus, Minus, Trash2,
  Store, Globe, Crown, Sparkles, Gift, Diamond, ArrowRight, RotateCcw,
  ChevronRight, ChevronLeft, Loader2, AlertTriangle
} from 'lucide-react'
import { useTradingSession } from './hooks/useTradingSession'
import { customerApi, productApi, cartApi, orderApi, quoteApi } from '@/services/api'
import Card from '@/components/ui/Card'
import Input from '@/components/ui/Input'
import Button from '@/components/ui/Button'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import { toast } from '@/utils/toast'

const STEPS = [
  { key: 0, label: '选择客户', icon: User },
  { key: 1, label: '挑选商品', icon: Package },
  { key: 2, label: '购物篮', icon: ShoppingCart },
  { key: 3, label: '确认结账', icon: CreditCard },
]

const CHANNELS = [
  { code: 'WEB', label: 'Official Web', icon: Globe },
  { code: 'CRC', label: 'Client Relations', icon: Crown },
  { code: 'RETAIL', label: 'Retail Boutique', icon: Store },
]

const STORES: Record<string, { code: string; label: string; boutiqueCode: string }[]> = {
  WEB: [
    { code: 'TEST_ALPHA_WEB', label: 'Alpha Web Fulfillment', boutiqueCode: 'TEST_ALPHA_WEB' },
    { code: 'TEST_BETA_WEB', label: 'Beta Web Fulfillment', boutiqueCode: 'TEST_BETA_WEB' },
  ],
  CRC: [
    { code: 'TEST_ALPHA_CRC', label: 'Alpha CRC Center', boutiqueCode: 'TEST_ALPHA_CRC' },
    { code: 'TEST_BETA_CRC', label: 'Beta CRC Center', boutiqueCode: 'TEST_BETA_CRC' },
  ],
  RETAIL: [
    { code: 'TEST_ALPHA_RETAIL', label: 'Alpha Plaza 66', boutiqueCode: 'TEST_ALPHA_RETAIL' },
    { code: 'TEST_BETA_RETAIL', label: 'Beta HKRI Taikoo Hui', boutiqueCode: 'TEST_BETA_RETAIL' },
  ],
}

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

export default function TradingWorkbench() {
  const { t } = useTranslation()
  void t // used for future i18n labels
  const {
    session, setStep, setCustomer, addItem, updateQty, removeItem,
    setChannelAndStore, startPlacement, markPlaced, markPlacedAndClear, markFailed, markUnknown,
    clearSession, totalAmount, itemCount,
  } = useTradingSession()

  const [customerSearch, setCustomerSearch] = useState('')
  const [productSearch, setProductSearch] = useState('')
  const [productStatus, setProductStatus] = useState('')
  const [selectedChannel, setSelectedChannel] = useState(session.channel || '')
  const [selectedStore, setSelectedStore] = useState(session.storeCode || '')

  const { data: customerData, isLoading: customersLoading } = useQuery({
    queryKey: ['trading-customers', customerSearch],
    queryFn: () => customerApi.list({ page: 0, size: 20, search: customerSearch || undefined }),
  })

  const { data: productData, isLoading: productsLoading } = useQuery({
    queryKey: ['trading-products', productSearch, productStatus],
    queryFn: () => productApi.list({ page: 0, size: 50, search: productSearch || undefined, status: productStatus || undefined }),
  })

  const customers = (customerData as any)?.content || []
  const products = (productData as any)?.content || []
  const currentStep = session.step
  const placing = session.placementStatus === 'placing'

  // Backend readiness flag: cart backend (VS-06) is now complete.
  const backendReady = true

  function handleSelectCustomer(c: any) {
    setCustomer({
      customerId: c.id,
      customerName: c.name || c.customerNo,
      customerTier: c.tier,
      customerExternalId: c.customerNo,
    })
  }

  function handleAddProduct(p: any) {
    addItem({
      sku: p.sku,
      name: p.name,
      price: Number(p.price) || 0,
      currency: 'CNY',
      qty: 1,
      category: p.category,
    })
    toast.success(`已添加 ${p.name}`)
  }

  function handleConfirmChannel() {
    if (!selectedChannel || !selectedStore) {
      toast.error('请选择渠道和门店')
      return
    }
    const store = Object.values(STORES).flat().find(s => s.code === selectedStore)
    setChannelAndStore(selectedChannel, selectedStore, store?.boutiqueCode || selectedStore, 'CNY')
  }

  async function handlePlaceOrder() {
    if (session.items.length === 0) {
      toast.error('购物篮为空')
      return
    }
    if (!backendReady) {
      toast.error('交易后端尚未就绪')
      return
    }

    const idempotencyKey = startPlacement()
    try {
      // 1. Create cart with authorization context
      const cart = await cartApi.create({
        customerId: session.customerId,
        customerExternalId: session.customerExternalId,
        channel: session.channel,
        storeCode: session.storeCode,
        boutiqueCode: session.boutiqueCode,
        currency: session.currency || 'CNY',
      })
      const cartNo = cart.cartNo

      // 2. Add items
      for (const item of session.items) {
        await cartApi.addItem(cartNo, {
          sku: item.sku,
          qty: item.qty,
          unitPrice: item.price,
        })
      }

      // 3. Obtain server-side trusted quote (do not trust client price)
      let trustedTotal = totalAmount
      try {
        const quote = await quoteApi.create({ cartNo, items: session.items })
        if (quote?.totalAmount != null) {
          trustedTotal = quote.totalAmount
        }
      } catch {
        // Quote service optional: fall back to cart checkout price validation
      }

      // 4. Checkout -> order (with idempotency key)
      const result = await cartApi.checkout(cartNo, { idempotencyKey, expectedTotal: trustedTotal })
      if (result?.orderNo) {
        // 5. Read back order to confirm persistence before clearing session
        try {
          const confirmed = await orderApi.get(result.orderNo)
          if (confirmed?.orderNo) {
            markPlacedAndClear(confirmed.orderNo)
            toast.success(`订单创建成功: ${confirmed.orderNo}`)
            return
          }
        } catch {
          // Fall through to mark placed without clearing
        }
        markPlaced(result.orderNo)
        toast.success(`订单创建成功: ${result.orderNo}`)
      } else {
        markUnknown('结算未返回订单号')
        toast.warning('结算结果不明确，请稍后查看订单列表')
      }
    } catch (err: any) {
      const msg = err?.response?.data?.message || err?.message || '下单失败'
      if (err?.code === 'ECONNABORTED' || err?.response?.status >= 500) {
        markUnknown(msg)
        toast.error('请求超时或服务异常，交易状态未知，请稍后查看订单列表')
      } else {
        markFailed(msg)
        toast.error(msg)
      }
    }
  }

  const customerColumns = useMemo(() => [
    { title: '客户编号', key: 'customerNo', dataIndex: 'customerNo', render: (v: string) => <span className="font-mono text-xs">{v}</span> },
    { title: '姓名', key: 'name', dataIndex: 'name', render: (v: string, r: any) => (
      <div className="flex items-center gap-2">
        {tierIcon(r.tier)}
        <span className="font-medium">{v || r.customerNo}</span>
      </div>
    )},
    { title: '等级', key: 'tier', dataIndex: 'tier', render: (v: string) => tierBadge(v) },
    { title: '手机', key: 'mobile', dataIndex: 'mobile', render: (v?: string) => <span className="text-xs text-slate-500">{v || '—'}</span> },
    { title: '邮箱', key: 'email', dataIndex: 'email', render: (v?: string) => <span className="text-xs text-slate-500">{v || '—'}</span> },
    { title: '操作', key: 'actions', render: (_: any, r: any) => (
      <Button size="sm" variant={session.customerId === r.id ? 'primary' : 'ghost'} onClick={() => handleSelectCustomer(r)}>
        {session.customerId === r.id ? <CheckCircle className="w-3.5 h-3.5 mr-1" /> : <ArrowRight className="w-3.5 h-3.5 mr-1" />}
        {session.customerId === r.id ? '已选' : '选择'}
      </Button>
    )},
  ], [session.customerId])

  const productColumns = useMemo(() => [
    { title: 'SKU', key: 'sku', dataIndex: 'sku', render: (v: string) => <span className="font-mono text-xs">{v}</span> },
    { title: '名称', key: 'name', dataIndex: 'name', render: (v: string) => <span className="font-medium">{v}</span> },
    { title: '分类', key: 'category', dataIndex: 'category', render: (v?: string) => <Badge tone="info">{v || '—'}</Badge> },
    { title: '价格', key: 'price', dataIndex: 'price', render: (v: number) => <span className="font-medium">¥{Number(v).toLocaleString()}</span> },
    { title: '操作', key: 'actions', render: (_: any, r: any) => (
      <Button size="sm" variant="ghost" onClick={() => handleAddProduct(r)}>
        <Plus className="w-3.5 h-3.5 mr-1" />添加
      </Button>
    )},
  ], [])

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
                  <span className="hidden sm:inline">{s.label}</span>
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
              {itemCount} 件商品 / ¥{totalAmount.toLocaleString()}
            </Badge>
          )}
          {session.placementStatus === 'placed' && session.orderNo && (
            <Badge tone="success" className="flex items-center gap-1">
              <CheckCircle className="w-3 h-3" />
              订单 {session.orderNo}
            </Badge>
          )}
          {session.placementStatus === 'failed' && (
            <Badge tone="danger" className="flex items-center gap-1">
              <AlertTriangle className="w-3 h-3" />
              下单失败
            </Badge>
          )}
          {session.placementStatus === 'unknown' && (
            <Badge tone="warning" className="flex items-center gap-1">
              <AlertTriangle className="w-3 h-3" />
              状态未知
            </Badge>
          )}
          <button onClick={clearSession} className="text-xs text-rose-500 hover:text-rose-600 underline ml-auto">
            <RotateCcw className="w-3 h-3 inline mr-0.5" />重置交易
          </button>
        </div>
      )}

      {/* Placement result / error display */}
      {session.placementStatus === 'failed' && session.errorMessage && (
        <Card className="p-4 border-l-4 border-l-rose-500 bg-rose-50 dark:bg-rose-900/20">
          <div className="text-sm text-rose-700 dark:text-rose-300 font-medium">下单失败</div>
          <div className="text-xs text-rose-600 dark:text-rose-400 mt-1">{session.errorMessage}</div>
          <div className="text-xs text-slate-500 mt-2">您可以修改购物篮后重试，当前会话已保留。</div>
        </Card>
      )}
      {session.placementStatus === 'unknown' && (
        <Card className="p-4 border-l-4 border-l-amber-500 bg-amber-50 dark:bg-amber-900/20">
          <div className="text-sm text-amber-700 dark:text-amber-300 font-medium">交易状态未知</div>
          <div className="text-xs text-amber-600 dark:text-amber-400 mt-1">
            {session.errorMessage || '请求超时或服务异常，无法确认订单是否已生成。'}
          </div>
          <div className="text-xs text-slate-500 mt-2">
            请勿重复提交。请前往订单列表确认结果，或联系管理员核实。
          </div>
        </Card>
      )}
      {session.placementStatus === 'placed' && session.orderNo && (
        <Card className="p-4 border-l-4 border-l-emerald-500 bg-emerald-50 dark:bg-emerald-900/20">
          <div className="text-sm text-emerald-700 dark:text-emerald-300 font-medium">订单创建成功</div>
          <div className="text-xs text-emerald-600 dark:text-emerald-400 mt-1">订单号: {session.orderNo}</div>
        </Card>
      )}

      {/* Step 0: Customer Selection */}
      {currentStep === 0 && (
        <div className="space-y-4">
          <div className="flex items-center gap-3">
            <Search className="w-4 h-4 text-slate-400" />
            <Input
              placeholder="搜索客户编号、姓名或手机..."
              value={customerSearch}
              onChange={e => setCustomerSearch(e.target.value)}
              className="w-80"
            />
          </div>
          <DataTable
            columns={customerColumns}
            dataSource={customers}
            rowKey="id"
            loading={customersLoading}
          />
        </div>
      )}

      {/* Step 1: Product Selection */}
      {currentStep === 1 && (
        <div className="space-y-4">
          <div className="flex items-center gap-3">
            <Search className="w-4 h-4 text-slate-400" />
            <Input
              placeholder="搜索 SKU 或商品名称..."
              value={productSearch}
              onChange={e => setProductSearch(e.target.value)}
              className="w-64"
            />
            <select
              value={productStatus}
              onChange={e => setProductStatus(e.target.value)}
              className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700"
            >
              <option value="">全部状态</option>
              <option value="ACTIVE">上架</option>
              <option value="INACTIVE">下架</option>
            </select>
          </div>
          <DataTable
            columns={productColumns}
            dataSource={products}
            rowKey="id"
            loading={productsLoading}
          />
        </div>
      )}

      {/* Step 2: Basket */}
      {currentStep === 2 && (
        <div className="space-y-4">
          {session.items.length === 0 ? (
            <Card className="p-8 text-center text-slate-500">
              <ShoppingCart className="w-10 h-10 mx-auto mb-3 text-slate-300" />
              <p>购物篮为空，请先挑选商品</p>
              <Button className="mt-4" onClick={() => setStep(1)}>去选商品</Button>
            </Card>
          ) : (
            <div className="space-y-3">
              {session.items.map(item => (
                <Card key={item.sku} className="p-4 flex items-center gap-4">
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
                    title="移除"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </Card>
              ))}
              <div className="flex justify-between items-center pt-4 border-t border-slate-200 dark:border-slate-700">
                <div className="text-sm text-slate-500">共 {itemCount} 件商品</div>
                <div className="text-xl font-bold">合计 ¥{totalAmount.toLocaleString()}</div>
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
                <span className="font-medium">交易后端暂不可用</span>
              </div>
              <div className="text-xs text-slate-500 mt-1">
                购物篮后端（VS-06）正在开发中。您可以浏览客户和商品、编辑购物篮，但暂无法提交订单。
              </div>
            </Card>
          )}

          {!session.channel ? (
            <div className="space-y-4">
              <h3 className="text-sm font-medium text-slate-700 dark:text-slate-300">选择渠道</h3>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                {CHANNELS.map(ch => {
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
                  <h3 className="text-sm font-medium text-slate-700 dark:text-slate-300 mt-4">选择门店 / 仓库</h3>
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                    {STORES[selectedChannel].map(st => {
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
                          <div className={`font-medium ${active ? 'text-primary-700' : 'text-slate-700 dark:text-slate-200'}`}>{st.label}</div>
                          <div className="text-xs text-slate-500 font-mono">{st.code}</div>
                        </button>
                      )
                    })}
                  </div>
                </>
              )}

              <div className="flex justify-end pt-4">
                <Button onClick={handleConfirmChannel} disabled={!selectedChannel || !selectedStore}>
                  确认渠道和门店 <ArrowRight className="w-4 h-4 ml-1" />
                </Button>
              </div>
            </div>
          ) : (
            <div className="space-y-4">
              <Card className="p-4 space-y-3">
                <h3 className="font-medium text-slate-800 dark:text-slate-100">订单摘要</h3>
                <div className="grid grid-cols-2 gap-2 text-sm">
                  <div className="text-slate-500">客户</div>
                  <div>{session.customerName} ({session.customerExternalId})</div>
                  <div className="text-slate-500">渠道</div>
                  <div>{session.channel}</div>
                  <div className="text-slate-500">门店</div>
                  <div>{session.storeCode}</div>
                  <div className="text-slate-500">商品件数</div>
                  <div>{itemCount}</div>
                </div>
                <div className="border-t border-slate-200 dark:border-slate-700 pt-3 flex justify-between items-center">
                  <span className="text-slate-500">合计</span>
                  <span className="text-2xl font-bold text-primary-600">¥{totalAmount.toLocaleString()}</span>
                </div>
              </Card>

              <div className="flex justify-between">
                <Button variant="ghost" onClick={() => { setSelectedChannel(''); setSelectedStore(''); setChannelAndStore('', '', '', '') }}>
                  <ChevronLeft className="w-4 h-4 mr-1" />重新选择渠道
                </Button>
                <Button
                  onClick={handlePlaceOrder}
                  disabled={placing || session.items.length === 0 || !backendReady || session.placementStatus === 'placed'}
                >
                  {placing ? <Loader2 className="w-4 h-4 mr-1 animate-spin" /> : <CreditCard className="w-4 h-4 mr-1" />}
                  {session.placementStatus === 'placed' ? '已下单' : '确认下单'}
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
          <ChevronLeft className="w-4 h-4 mr-1" />上一步
        </Button>
        <Button
          onClick={() => setStep(Math.min(STEPS.length - 1, currentStep + 1))}
          disabled={currentStep >= STEPS.length - 1}
        >
          下一步<ChevronRight className="w-4 h-4 ml-1" />
        </Button>
      </div>
    </div>
  )
}
