import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useState, useEffect, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate } from 'react-router-dom'
import { CheckCircle, Loader2, Download, Eye, Wrench, Lock, ArrowRight, Package, Calendar, Tag, Hash, FileText, Layers, AlertCircle, CheckCircle2, Clock, ChevronDown, MoreHorizontal, User, ShieldAlert, Users, Crown, Sparkles, Gift, Diamond, BarChart3, Target, RefreshCw, ImageIcon, Link, Share2, ArrowUpDown, Phone, Mail, Store } from 'lucide-react'
import { usePermission } from '@/hooks/usePermission'
import api, { customerApi, productApi, campaignApi, afterSalesApi, storeApi, reservationApi, paymentApi, inventoryApi, reconciliationApi, adapterApi, orderApi, returnApi, crmApi } from '@/services/api'
import OrderDetail from './OrderDetail'
import RiskReviewTab from './RiskReviewTab'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'
import { downloadCSV } from '@/utils/export'
import Card from '@/components/ui/Card'
import Input from '@/components/ui/Input'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'
import Drawer from '@/components/ui/Drawer'
import Switch from '@/components/ui/Switch'
import Pagination from '@/components/ui/Pagination'

function OrderTab() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [statusFilter, setStatusFilter] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const pageSize = 10

  const { data: orderData, isLoading } = useQuery({
    queryKey: ['orders', page, pageSize, statusFilter, search],
    queryFn: () => orderApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined, search: search || undefined }),
  })

  const orders = orderData?.data || []
  const total = orderData?.total || 0

  const stats = {
    total: total,
    pendingPayment: orders.filter((o: any) => o.status === 'PENDING_PAYMENT').length,
    riskReview: orders.filter((o: any) => o.status === 'RISK_REVIEW').length,
    paid: orders.filter((o: any) => o.status === 'PAID').length,
    completed: orders.filter((o: any) => o.status === 'DELIVERED' || o.status === 'COMPLETED').length,
    cancelled: orders.filter((o: any) => o.status === 'CANCELLED').length,
  }

  const orderStatusBadge = (status: string) => {
    const map: Record<string, { tone: any; label: string }> = {
      DRAFT: { tone: 'default', label: t('oc.orderStateDraft') },
      CONFIRMED: { tone: 'info', label: t('oc.orderStateConfirmed') },
      PENDING_PAYMENT: { tone: 'warning', label: t('oc.orderStatePendingPayment') },
      PAID: { tone: 'success', label: t('oc.orderStatePaid') },
      SHIPPED: { tone: 'info', label: t('oc.orderStateShipped') },
      DELIVERED: { tone: 'success', label: t('oc.orderStateDelivered') },
      COMPLETED: { tone: 'success', label: t('oc.orderStateCompleted') || '已完成' },
      RETURNED: { tone: 'warning', label: t('oc.orderStateReturned') || '已退货' },
      CANCELLED: { tone: 'danger', label: t('oc.orderStateCancelled') },
      RISK_REVIEW: { tone: 'warning', label: t('oc.orderStateRiskReview') },
    }
    const cfg = map[status] || { tone: 'default', label: status }
    return <Badge tone={cfg.tone as any}>{cfg.label}</Badge>
  }

  const riskBadge = (decision?: string) => {
    if (!decision) return <span className="text-slate-400 text-xs">—</span>
    const labelMap: Record<string, string> = {
      REVIEW: t('oc.riskReview') || '风控复核',
      manualReview: t('oc.manualReview') || '人工复核',
      APPROVED: t('oc.approved') || '已通过',
      REJECTED: t('oc.rejected') || '已驳回',
      PASS: t('oc.pass') || '通过',
    }
    const label = labelMap[decision] || decision
    if (decision.includes('APPROVED') || decision === 'PASS') return <Badge tone="success">{label}</Badge>
    if (decision.includes('REJECT')) return <Badge tone="danger">{label}</Badge>
    return <Badge tone="warning">{label}</Badge>
  }

  const paymentStatusBadge = (status?: string) => {
    if (!status) return <span className="text-slate-400 text-xs">—</span>
    const map: Record<string, { tone: any; label: string }> = {
      PAID: { tone: 'success', label: t('oc.orderStatePaid') || '已支付' },
      UNPAID: { tone: 'default', label: t('oc.orderStatePendingPayment') || '待支付' },
      PENDING: { tone: 'warning', label: t('oc.statusPending') || '处理中' },
      FAILED: { tone: 'danger', label: t('oc.statusFailed') || '失败' },
      PROCESSING: { tone: 'info', label: t('oc.statusPaying') || '支付中' },
    }
    const cfg = map[status] || { tone: 'default', label: status }
    return <Badge tone={cfg.tone as any}>{cfg.label}</Badge>
  }

  const columns = [
    { title: t('oc.orderNo'), key: 'orderNo', dataIndex: 'orderNo', render: (v: string) => <span className="font-medium text-slate-800">{v}</span> },
    { title: t('oc.status'), key: 'status', dataIndex: 'status', render: (v: string) => orderStatusBadge(v) },
    { title: t('oc.channel'), key: 'channel', dataIndex: 'channel', render: (v?: string) => v || '—' },
    { title: t('oc.customerId'), key: 'customerId', dataIndex: 'customerId', render: (v?: number) => v || '—' },
    { title: t('oc.customerExternalId'), key: 'customerExternalId', dataIndex: 'customerExternalId', render: (v?: string) => <span className="text-xs">{v || '—'}</span> },
    { title: t('oc.storeCode'), key: 'storeCode', dataIndex: 'storeCode', render: (v?: string) => <span className="text-xs font-mono">{v || '—'}</span> },
    { title: t('oc.boutiqueCode'), key: 'boutiqueCode', dataIndex: 'boutiqueCode', render: (v?: string) => <span className="text-xs font-mono">{v || '—'}</span> },
    { title: t('oc.amount'), key: 'totalAmount', dataIndex: 'totalAmount', render: (v: number, r: any) => <span className="font-medium">{v} {r.currency}</span> },
    { title: t('oc.riskDecision'), key: 'riskDecision', dataIndex: 'riskDecision', render: (v?: string) => riskBadge(v) },
    { title: t('oc.paymentStatus'), key: 'paymentStatus', dataIndex: 'paymentStatus', render: (v?: string) => paymentStatusBadge(v) },
    { title: t('oc.createdAt'), key: 'createdAt', dataIndex: 'createdAt', render: (v?: string) => v ? v.replace('T', ' ').substring(0, 19) : '—' },
    { title: t('common.actions'), key: 'actions', render: (_: any, r: any) => (
      <Button size="sm" variant="ghost" onClick={() => navigate(`/oc/orders/${r.id}`)} className="whitespace-nowrap">
        <Eye className="w-3.5 h-3.5 mr-1" />{t('oc.details')}
      </Button>
    )},
  ]

  return (
    <div className="space-y-6">
      {/* Stats cards */}
      <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-6 gap-4">
        <Card className="p-0"><div className="text-xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalOrders')}</div></Card>
        <Card className="p-0 border-l-4 border-l-amber-400"><div className="text-xl font-bold text-amber-700">{stats.pendingPayment}</div><div className="text-xs text-slate-500">{t('oc.orderStatePendingPayment')}</div></Card>
        <Card className="p-0 border-l-4 border-l-orange-400"><div className="text-xl font-bold text-orange-700">{stats.riskReview}</div><div className="text-xs text-slate-500">{t('oc.orderStateRiskReview')}</div></Card>
        <Card className="p-0 border-l-4 border-l-emerald-400"><div className="text-xl font-bold text-emerald-700">{stats.paid}</div><div className="text-xs text-slate-500">{t('oc.orderStatePaid')}</div></Card>
        <Card className="p-0 border-l-4 border-l-blue-400"><div className="text-xl font-bold text-blue-700">{stats.completed}</div><div className="text-xs text-slate-500">{t('oc.orderStateDelivered')}</div></Card>
        <Card className="p-0 border-l-4 border-l-red-400"><div className="text-xl font-bold text-red-700">{stats.cancelled}</div><div className="text-xs text-slate-500">{t('oc.orderStateCancelled')}</div></Card>
      </div>

      {/* Filter */}
      <div className="flex items-center gap-3">
        <select value={statusFilter} onChange={e => { setStatusFilter(e.target.value); setPage(1) }} className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700">
          <option value="">{t('oc.allStatus')}</option>
          <option value="DRAFT">{t('oc.orderStateDraft')}</option>
          <option value="CONFIRMED">{t('oc.orderStateConfirmed')}</option>
          <option value="PENDING_PAYMENT">{t('oc.orderStatePendingPayment')}</option>
          <option value="PAID">{t('oc.orderStatePaid')}</option>
          <option value="SHIPPED">{t('oc.orderStateShipped')}</option>
          <option value="DELIVERED">{t('oc.orderStateDelivered')}</option>
          <option value="CANCELLED">{t('oc.orderStateCancelled')}</option>
          <option value="RISK_REVIEW">{t('oc.orderStateRiskReview')}</option>
        </select>
        <Input
          placeholder={t('oc.searchOrders') || '搜索订单...'}
          value={search}
          onChange={e => { setSearch(e.target.value); setPage(1) }}
          className="w-64"
        />
      </div>

      {/* Order table */}
      <DataTable
        columns={columns}
        dataSource={orders}
        rowKey="id"
        loading={isLoading}
        pagination={{
          current: page,
          pageSize,
          total,
          onChange: setPage,
        }}
      />
    </div>
  )
}

function ProductTab() {
  const { t } = useTranslation()
  const tx = (key: string, fallback: string) => { const v = t(key); return v === key ? fallback : v }
  const qc = useQueryClient()
  const [statusFilter, setStatusFilter] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [modalOpen, setModalOpen] = useState(false)
  const [selectedProduct, setSelectedProduct] = useState<any>(null)
  const [detailTab, setDetailTab] = useState<'info' | 'inventory' | 'reservations'>('info')
  const pageSize = 10

  const [debouncedSearch, setDebouncedSearch] = useState(search)
  useEffect(() => { const timer = setTimeout(() => setDebouncedSearch(search), 300); return () => clearTimeout(timer) }, [search])

  const { data: productData, isLoading } = useQuery({
    queryKey: ['products', page, pageSize, statusFilter, debouncedSearch],
    queryFn: () => productApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined, search: debouncedSearch || undefined }),
  })
  const { data: invData } = useQuery({ queryKey: ['inventory-all'], queryFn: () => inventoryApi.list({ page: 0, size: 1000 }) })
  const { data: resData } = useQuery({ queryKey: ['reservations-all'], queryFn: () => reservationApi.list({ page: 0, size: 1000 }) })
  const { data: adapterData } = useQuery({ queryKey: ['crm-adapters'], queryFn: () => adapterApi.list('CRM', { page: 0, size: 10 }) })
  const crmVendor = (adapterData?.data || []).find((a: any) => a.active)?.vendor || ''

  const { data: productSyncData } = useQuery({
    queryKey: ['crm-product-sync', crmVendor, selectedProduct?.sku],
    queryFn: () => crmApi.listProductSyncRecords(crmVendor, selectedProduct!.sku),
    enabled: !!crmVendor && !!selectedProduct?.sku,
  })
  const productSyncRecords = productSyncData?.data || []

  const syncProductMut = useMutation({
    mutationFn: () => crmApi.syncProduct(crmVendor, {
      sku: selectedProduct!.sku,
      name: selectedProduct!.name,
      price: selectedProduct!.price,
      category: selectedProduct!.category,
      status: selectedProduct!.status,
    }),
    onSuccess: () => {
      toast.success(t('oc.syncProductSuccess') || '商品同步已触发')
      qc.invalidateQueries({ queryKey: ['crm-product-sync'] })
    },
    onError: () => toast.error(t('oc.syncProductFailed') || '商品同步失败'),
  })

  const products = productData?.data || []
  const total = productData?.total || 0
  const inventory = invData?.data || []
  const reservations = resData?.data || []

  const invBySku = useMemo(() => {
    const map: Record<string, any[]> = {}
    for (const item of inventory) { const key = item.skuId || item.sku; if (key) { if (!map[key]) map[key] = []; map[key].push(item) } }
    return map
  }, [inventory])

  const resBySku = useMemo(() => {
    const map: Record<string, any[]> = {}
    for (const r of reservations) { if (!map[r.sku]) map[r.sku] = []; map[r.sku].push(r) }
    return map
  }, [reservations])

  const getInvSummaryFromProduct = (p: any) => {
    const available = p.availableQty ?? 0
    const reserved = p.reservedQty ?? 0
    const locked = p.lockedQty ?? 0
    return { available, reserved, locked, total: available + reserved + locked, count: p.warehouseCount ?? 0 }
  }

  const getHealth = (p: any) => {
    const { available, reserved } = getInvSummaryFromProduct(p)
    if (available === 0 && reserved === 0) return { label: t('oc.outOfStock') || '缺货', tone: 'danger' as const, cls: 'text-red-600' }
    if (available <= 2) return { label: t('oc.lowStock') || '低库存', tone: 'warning' as const, cls: 'text-orange-600' }
    if (available < reserved) return { label: t('oc.overReserved') || '超预留', tone: 'danger' as const, cls: 'text-red-600' }
    return { label: t('oc.inStock') || '有货', tone: 'success' as const, cls: 'text-emerald-600' }
  }

  const statusBadge = (status: string) => {
    const map: Record<string, { tone: any; label: string }> = { ACTIVE: { tone: 'success', label: t('oc.active') }, INACTIVE: { tone: 'default', label: t('oc.inactive') } }
    const cfg = map[status] || { tone: 'default', label: status }
    return <Badge tone={cfg.tone as any}>{cfg.label}</Badge>
  }

  const getSyncStatus = (p: any) => { if (p.status === 'ACTIVE') return 'SYNCED'; if (p.status === 'INACTIVE') return 'PENDING'; return 'DIFF' }

  const syncBadge = (status: string) => {
    if (status === 'SYNCED') return <Badge tone="success">{t('oc.synced')}</Badge>
    if (status === 'PENDING') return <Badge tone="warning">{t('oc.pendingSync')}</Badge>
    if (status === 'DIFF') return <Badge tone="danger">{t('oc.diffDetected')}</Badge>
    return <Badge tone="info">—</Badge>
  }

  const stats = {
    total, synced: products.filter((p: any) => getSyncStatus(p) === 'SYNCED').length,
    pending: products.filter((p: any) => getSyncStatus(p) === 'PENDING').length,
    diff: products.filter((p: any) => getSyncStatus(p) === 'DIFF').length,
    stockout: products.filter((p: any) => getHealth(p).tone === 'danger' && getInvSummaryFromProduct(p).total === 0).length,
    lowStock: products.filter((p: any) => getHealth(p).tone === 'warning').length,
  }

  const columns = [
    { title: 'SKU', key: 'sku', dataIndex: 'sku', render: (v: string) => <span className="font-medium text-slate-800 text-xs font-mono">{v}</span> },
    { title: t('oc.name'), key: 'name', dataIndex: 'name', render: (v: string) => <span className="text-sm">{v}</span> },
    { title: t('oc.category'), key: 'category', dataIndex: 'category', render: (v?: string) => v || '—' },
    { title: t('oc.price'), key: 'price', dataIndex: 'price', render: (v: number) => <span className="font-medium">¥{v?.toLocaleString()}</span> },
    { title: t('oc.status'), key: 'status', dataIndex: 'status', render: (v: string) => statusBadge(v) },
    { title: t('oc.skuInventory'), key: 'inventory', render: (_: any, r: any) => {
      const s = getInvSummaryFromProduct(r)
      const h = getHealth(r)
      if (s.count === 0) return <span className="text-xs text-slate-400">—</span>
      return (
        <div className="text-xs">
          <div className="flex gap-2">
            <span className="text-emerald-600">{t('oc.availableQty')}: {s.available}</span>
            <span className="text-amber-600">{t('oc.reservedQty')}: {s.reserved}</span>
          </div>
          <span className={`font-medium ${h.cls}`}>{h.label}</span>
        </div>
      )
    }},
  ]

  const openDetail = (p: any) => { setSelectedProduct(p); setDetailTab('info'); setModalOpen(true) }

  const getBrandColor = (brand?: string) => {
    if (!brand) return 'bg-slate-200'
    const colors = ['bg-red-100 text-red-700','bg-orange-100 text-orange-700','bg-amber-100 text-amber-700','bg-emerald-100 text-emerald-700','bg-teal-100 text-teal-700','bg-cyan-100 text-cyan-700','bg-blue-100 text-blue-700','bg-indigo-100 text-indigo-700','bg-violet-100 text-violet-700','bg-purple-100 text-purple-700','bg-fuchsia-100 text-fuchsia-700','bg-rose-100 text-rose-700']
    let hash = 0; for (let i = 0; i < brand.length; i++) hash = brand.charCodeAt(i) + ((hash << 5) - hash)
    return colors[Math.abs(hash) % colors.length]
  }

  const syncStatusConfig = (p: any) => {
    const s = getSyncStatus(p)
    if (s === 'SYNCED') return { icon: <CheckCircle2 className="w-5 h-5" />, tone: 'text-emerald-700 bg-emerald-50 border-emerald-200', title: tx('oc.synced', '已同步'), desc: tx('oc.syncedDesc', 'CRM 与 CE 数据完全一致') }
    if (s === 'PENDING') return { icon: <Clock className="w-5 h-5" />, tone: 'text-amber-700 bg-amber-50 border-amber-200', title: tx('oc.pendingSync', '待同步'), desc: tx('oc.pendingDesc', '等待同步至 CE') }
    return { icon: <AlertCircle className="w-5 h-5" />, tone: 'text-red-700 bg-red-50 border-red-200', title: tx('oc.diffDetected', '发现差异'), desc: tx('oc.diffDesc', '字段存在不一致') }
  }

  const invItemsForSku = selectedProduct ? (invBySku[selectedProduct.sku] || []) : []
  const resItemsForSku = selectedProduct ? (resBySku[selectedProduct.sku] || []) : []

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-6 gap-4">
        <Card className="p-0"><div className="text-xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalProducts')}</div></Card>
        <Card className="p-0 border-l-4 border-l-emerald-400"><div className="text-xl font-bold text-emerald-700">{stats.synced}</div><div className="text-xs text-slate-500">{t('oc.synced')}</div></Card>
        <Card className="p-0 border-l-4 border-l-amber-400"><div className="text-xl font-bold text-amber-700">{stats.pending}</div><div className="text-xs text-slate-500">{t('oc.pending')}</div></Card>
        <Card className="p-0 border-l-4 border-l-red-400"><div className="text-xl font-bold text-red-700">{stats.diff}</div><div className="text-xs text-slate-500">{t('oc.diffDetected')}</div></Card>
        <Card className="p-0 border-l-4 border-l-rose-400"><div className="text-xl font-bold text-rose-700">{stats.stockout}</div><div className="text-xs text-slate-500">{t('oc.stockoutSkus')}</div></Card>
        <Card className="p-0 border-l-4 border-l-orange-400"><div className="text-xl font-bold text-orange-700">{stats.lowStock}</div><div className="text-xs text-slate-500">{t('oc.lowStockSkus')}</div></Card>
      </div>

      <div className="flex items-center gap-3">
        <select value={statusFilter} onChange={e => { setStatusFilter(e.target.value); setPage(1) }} className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700">
          <option value="">{t('oc.allStatus')}</option><option value="ACTIVE">{t('oc.active')}</option><option value="INACTIVE">{t('oc.inactive')}</option>
        </select>
        <Input placeholder={t('oc.searchProducts') || '搜索 SKU 或名称...'} value={search} onChange={e => setSearch(e.target.value)} className="w-64" />
        {search !== debouncedSearch && (<span className="text-xs text-slate-400 flex items-center gap-1"><Loader2 className="w-3 h-3 animate-spin" />{t('common.searching') || '搜索中...'}</span>)}
      </div>

      <DataTable columns={columns} dataSource={products} rowKey="id" loading={isLoading}
        pagination={{ current: page, pageSize, total, onChange: setPage }} onRowClick={openDetail} />

      <Drawer open={modalOpen} onClose={() => setModalOpen(false)} title={selectedProduct?.name || t('oc.productDetail') || '商品详情'} width="w-[720px]">
        {selectedProduct ? (
          <div className="space-y-4">
            {/* Tabs */}
            <div className="flex border-b border-slate-200">
              {[{k:'info',l:t('oc.tabProductInfo')||'商品信息'},{k:'inventory',l:t('oc.tabInventory')||'库存分布'},{k:'reservations',l:t('oc.tabReservations')||'预留记录'}].map(tab => (
                <button key={tab.k} onClick={() => setDetailTab(tab.k as any)} className={`px-4 py-2 text-sm font-medium border-b-2 transition-colors ${detailTab===tab.k?'border-primary-500 text-primary-700':'border-transparent text-slate-500 hover:text-slate-700'}`}>{tab.l}</button>
              ))}
            </div>

            {/* Info Tab */}
            {detailTab === 'info' && (
              <div className="space-y-5">
                <div className="flex gap-4">
                  <div className="w-28 h-28 rounded-xl bg-slate-100 border border-slate-200 flex items-center justify-center flex-shrink-0">
                    {selectedProduct.imageUrl ? <img src={selectedProduct.imageUrl} alt={selectedProduct.name} className="w-full h-full object-cover rounded-xl" /> : <div className="flex flex-col items-center gap-1 text-slate-400"><Package className="w-8 h-8" /><span className="text-[10px]">{tx('oc.noImage','暂无图片')}</span></div>}
                  </div>
                  <div className="flex-1 min-w-0 space-y-2">
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className="text-xs font-mono text-slate-500 bg-slate-100 px-2 py-0.5 rounded">{selectedProduct.sku}</span>
                      {selectedProduct.brand && <span className={`text-xs font-medium px-2 py-0.5 rounded ${getBrandColor(selectedProduct.brand)}`}>{selectedProduct.brand}</span>}
                      {statusBadge(selectedProduct.status)}{syncBadge(getSyncStatus(selectedProduct))}
                    </div>
                    <h4 className="text-base font-semibold text-slate-800 truncate">{selectedProduct.name}</h4>
                    <p className="text-xl font-bold text-slate-900">¥{selectedProduct.price?.toLocaleString()}</p>
                  </div>
                </div>
                {(() => { const cfg = syncStatusConfig(selectedProduct); return <div className={`flex items-start gap-3 p-3 rounded-lg border ${cfg.tone}`}>{cfg.icon}<div><p className="text-sm font-semibold">{cfg.title}</p><p className="text-xs opacity-80 mt-0.5">{cfg.desc}</p></div></div> })()}
                <div className="grid grid-cols-2 gap-3">
                  <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label="SPU ID" value={selectedProduct.spuId} mono />
                  <DetailItem icon={<Layers className="w-3.5 h-3.5" />} label={t('oc.category')||'分类'} value={selectedProduct.category} />
                  <DetailItem icon={<Tag className="w-3.5 h-3.5" />} label={t('oc.tags')||'标签'} value={selectedProduct.tags} />
                  <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label={t('oc.description')||'描述'} value={selectedProduct.description} />
                  <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label={t('oc.attributes')||'属性'} value={selectedProduct.attributes} mono />
                  <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.createdAt')||'创建时间'} value={selectedProduct.createdAt?selectedProduct.createdAt.replace('T',' ').substring(0,19):undefined} />
                  <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.updatedAt')||'更新时间'} value={selectedProduct.updatedAt?selectedProduct.updatedAt.replace('T',' ').substring(0,19):undefined} />
                </div>

                {/* Luxury Features */}
                {selectedProduct.serialNumber && (
                  <div className="border border-slate-200 rounded-lg p-3">
                    <p className="text-sm font-semibold text-slate-800 mb-2">{t('oc.luxuryFeatures') || '奢侈品特性'}</p>
                    <div className="grid grid-cols-2 gap-2 text-xs">
                      <div className="p-2 rounded bg-slate-50">
                        <div className="text-[10px] text-slate-400">{t('oc.serialNumber') || '序列号'}</div>
                        <div className="font-mono text-slate-700">{selectedProduct.serialNumber}</div>
                      </div>
                      <div className="p-2 rounded bg-slate-50">
                        <div className="text-[10px] text-slate-400">{t('oc.vipReserved') || 'VIP预留'}</div>
                        <div className={`font-medium ${selectedProduct.vipReserved ? 'text-amber-700' : 'text-slate-600'}`}>{selectedProduct.vipReserved ? (t('oc.yes') || '是') : (t('oc.no') || '否')}</div>
                      </div>
                      <div className="p-2 rounded bg-slate-50">
                        <div className="text-[10px] text-slate-400">{t('oc.trialLocked') || '试戴锁定'}</div>
                        <div className={`font-medium ${selectedProduct.trialLocked ? 'text-red-700' : 'text-slate-600'}`}>{selectedProduct.trialLocked ? (t('oc.locked') || '锁定中') : (t('oc.unlocked') || '未锁定')}</div>
                      </div>
                    </div>
                  </div>
                )}
                {crmVendor && (
                  <div className="flex items-center justify-between p-3 rounded-lg bg-slate-50 border border-slate-200">
                    <div className="flex items-center gap-2">
                      <RefreshCw className="w-4 h-4 text-slate-500" />
                      <span className="text-xs font-medium text-slate-700">{tx('oc.crmSyncAction', 'CRM 同步')}</span>
                      <span className="text-[10px] text-slate-400">({crmVendor})</span>
                    </div>
                    <button
                      onClick={() => syncProductMut.mutate()}
                      disabled={syncProductMut.isPending}
                      className="text-xs px-3 py-1.5 rounded-md bg-primary-600 text-white hover:bg-primary-700 disabled:opacity-50 disabled:cursor-not-allowed flex items-center gap-1"
                    >
                      {syncProductMut.isPending ? <Loader2 className="w-3 h-3 animate-spin" /> : <RefreshCw className="w-3 h-3" />}
                      {tx('oc.triggerSync', '触发同步')}
                    </button>
                  </div>
                )}

                {productSyncRecords.length > 0 && (
                  <div className="space-y-2">
                    <p className="text-xs font-semibold text-slate-700">{t('oc.syncHistory') || '同步历史'}</p>
                    <div className="border border-slate-200 rounded-lg overflow-hidden">
                      <table className="w-full text-xs">
                        <thead className="bg-slate-50 text-slate-600 font-semibold">
                          <tr>
                            <th className="px-2 py-1.5 text-left">{t('oc.syncType') || '类型'}</th>
                            <th className="px-2 py-1.5 text-left">{t('oc.status')}</th>
                            <th className="px-2 py-1.5 text-left">{t('oc.direction') || '方向'}</th>
                            <th className="px-2 py-1.5 text-right">{t('oc.retryCount') || '重试'}</th>
                            <th className="px-2 py-1.5 text-left">{t('oc.createdAt')}</th>
                          </tr>
                        </thead>
                        <tbody>
                          {productSyncRecords.map((r: any) => (
                            <tr key={r.id} className="border-t border-slate-100">
                              <td className="px-2 py-1.5">{r.syncType || '—'}</td>
                              <td className="px-2 py-1.5">
                                <Badge tone={r.status==='SUCCESS'?'success':r.status==='FAILED'?'danger':'warning'} className="text-[10px]">{r.status}</Badge>
                              </td>
                              <td className="px-2 py-1.5">{r.direction || '—'}</td>
                              <td className="px-2 py-1.5 text-right">{r.retryCount ?? 0}</td>
                              <td className="px-2 py-1.5 text-slate-500">{r.createdAt ? r.createdAt.replace('T',' ').substring(0,19) : '—'}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  </div>
                )}

                {getSyncStatus(selectedProduct)==='DIFF' && (
                  <div className="p-3 rounded-lg bg-red-50 border border-red-200">
                    <p className="text-xs font-semibold text-red-700 mb-1">{t('oc.diffFields')||'差异字段'}</p>
                    <p className="text-xs text-red-600">{t('oc.diffFieldsDesc')||'该商品在 CRM 源系统中的状态与 CE 平台不一致。可能差异包括：价格、库存、描述或分类变更尚未同步。建议触发手动同步或检查接入配置。'}</p>
                  </div>
                )}
              </div>
            )}

            {/* Inventory Tab */}
            {detailTab === 'inventory' && (
              <div className="space-y-4">
                {(() => {
                  const s = getInvSummaryFromProduct(selectedProduct)
                  const showSummary = invItemsForSku.length !== 1
                  return (
                    <>
                      {showSummary && (
                        <div className="grid grid-cols-4 gap-3">
                          {[
                            { label: t('oc.totalWarehouses')||'覆盖仓/店', value: s.count, color: 'text-slate-700' },
                            { label: t('oc.availableQty')||'可用', value: s.available, color: 'text-emerald-700' },
                            { label: t('oc.reservedQty')||'预留', value: s.reserved, color: 'text-amber-700' },
                            { label: t('oc.lockedQty')||'锁定', value: s.locked, color: 'text-red-700' },
                          ].map(c => (
                            <Card key={c.label} className="p-3"><div className={`text-lg font-bold ${c.color}`}>{c.value}</div><div className="text-xs text-slate-500">{c.label}</div></Card>
                          ))}
                        </div>
                      )}
                      {invItemsForSku.length === 0 ? (
                        <div className="flex flex-col items-center justify-center py-8 text-slate-400 border border-dashed border-slate-200 rounded-lg">
                          <Package className="w-6 h-6 mb-2" />
                          <span className="text-sm">{t('oc.noInventoryDetail') || '暂无详细仓库分布记录'}</span>
                          <span className="text-xs text-slate-400 mt-1">{t('oc.noInventoryDetailDesc') || '数据来自汇总接口，详细仓库分布暂未同步'}</span>
                        </div>
                      ) : (
                        <div className="border border-slate-200 rounded-lg overflow-hidden">
                          <table className="w-full text-sm">
                            <thead className="bg-slate-50 text-slate-600 font-semibold text-xs">
                              <tr><th className="px-3 py-2 text-left">{t('oc.warehouse')||'仓库/门店'}</th><th className="px-3 py-2 text-right">{t('oc.availableQty')}</th><th className="px-3 py-2 text-right">{t('oc.reservedQty')}</th><th className="px-3 py-2 text-right">{t('oc.lockedQty')}</th><th className="px-3 py-2 text-right">{t('oc.totalQty')}</th></tr>
                            </thead>
                            <tbody>
                              {invItemsForSku.map((item: any) => (
                                <tr key={item.id} className="border-t border-slate-100">
                                  <td className="px-3 py-2 font-medium">{item.warehouseCode}</td>
                                  <td className="px-3 py-2 text-right text-emerald-600">{item.available ?? item.availableQty ?? 0}</td>
                                  <td className="px-3 py-2 text-right text-amber-600">{item.reserved ?? item.reservedQty ?? 0}</td>
                                  <td className="px-3 py-2 text-right text-red-600">{item.confirmed ?? item.lockedQty ?? 0}</td>
                                  <td className="px-3 py-2 text-right font-medium">{(item.available ?? item.availableQty ?? 0)+(item.reserved ?? item.reservedQty ?? 0)+(item.confirmed ?? item.lockedQty ?? 0)}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      )}
                    </>
                  )
                })()}
              </div>
            )}

            {/* Reservations Tab */}
            {detailTab === 'reservations' && (
              <div className="space-y-4">
                {resItemsForSku.length === 0 ? (
                  <div className="flex flex-col items-center justify-center py-12 text-slate-400">
                    <Lock className="w-8 h-8 mb-2" />
                    <span className="text-sm">{t('oc.noReservations') || '暂无预留记录'}</span>
                  </div>
                ) : (
                  <div className="border border-slate-200 rounded-lg overflow-hidden">
                    <table className="w-full text-sm">
                      <thead className="bg-slate-50 text-slate-600 font-semibold text-xs">
                        <tr>
                          <th className="px-3 py-2 text-left">{t('oc.reservationNo')}</th>
                          <th className="px-3 py-2 text-left">{t('oc.orderNo')}</th>
                          <th className="px-3 py-2 text-right">{t('oc.qty')}</th>
                          <th className="px-3 py-2 text-left">{t('oc.status')}</th>
                          <th className="px-3 py-2 text-left">{t('oc.expires')}</th>
                        </tr>
                      </thead>
                      <tbody>
                        {resItemsForSku.map((r: any) => (
                          <tr key={r.id} className="border-t border-slate-100">
                            <td className="px-3 py-2 font-mono text-xs">{r.reservationNo}</td>
                            <td className="px-3 py-2 text-xs">{r.orderNo || '—'}</td>
                            <td className="px-3 py-2 text-right">{r.qty}</td>
                            <td className="px-3 py-2"><Badge tone={r.status==='RESERVED'?'info':r.status==='RELEASED'?'success':'warning'} className="text-[10px]">{(()=>{const tr=t(`oc.${r.status}`); const map:Record<string,string>={RESERVED:'已预留',CONFIRMED:'已确认',RELEASED:'已释放'}; return tr!==`oc.${r.status}`?tr:(map[r.status]||r.status)})()}</Badge></td>
                            <td className="px-3 py-2 text-xs text-slate-500">{r.expiredAt?new Date(r.expiredAt).toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'}):'—'}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            )}
          </div>
        ) : (
          <div className="flex items-center justify-center py-12 text-slate-400"><Loader2 className="w-5 h-5 animate-spin mr-2" />{t('common.loading')||'加载中...'}</div>
        )}
      </Drawer>
    </div>
  )
}

function DetailItem({ icon, label, value, mono }: { icon: React.ReactNode; label: string; value?: React.ReactNode; mono?: boolean }) {
  return (
    <div className="flex items-start gap-2 p-2.5 rounded-lg bg-slate-50 border border-slate-100">
      <span className="text-slate-400 mt-0.5">{icon}</span>
      <div className="min-w-0">
        <p className="text-[11px] text-slate-500 mb-0.5">{label}</p>
        <p className={`text-xs text-slate-700 ${mono ? 'font-mono' : 'font-medium'} break-all`}>{value || '—'}</p>
      </div>
    </div>
  )
}

function CustomerTab() {
  const { t } = useTranslation()
  const [statusFilter, setStatusFilter] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [drawerOpen, setDrawerOpen] = useState(false)
  const [selectedCustomer, setSelectedCustomer] = useState<any>(null)
  const pageSize = 10

  const { data: customerData, isLoading } = useQuery({
    queryKey: ['customers', page, pageSize, statusFilter, search],
    queryFn: () => customerApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined, search: search || undefined }),
  })

  const customers = customerData?.data || []
  const total = customerData?.total || 0

  const tierBadge = (tier: string) => {
    const tone = tier === 'VIP' ? 'danger' : tier === 'GOLD' ? 'warning' : 'info'
    return <Badge tone={tone as any}>{tier}</Badge>
  }

  const statusBadge = (status: string) => {
    const map: Record<string, { tone: any; label: string }> = {
      ACTIVE: { tone: 'success', label: t('oc.active') },
      INACTIVE: { tone: 'default', label: t('oc.inactive') },
    }
    const cfg = map[status] || { tone: 'default', label: status }
    return <Badge tone={cfg.tone as any}>{cfg.label}</Badge>
  }

  const getSyncStatus = (c: any) => {
    if (c.status === 'ACTIVE' && c.tier === 'VIP') return 'DIFF'
    if (c.status === 'ACTIVE') return 'SYNCED'
    return 'PENDING'
  }

  const syncBadge = (status: string) => {
    if (status === 'SYNCED') return <Badge tone="success">{t('oc.synced')}</Badge>
    if (status === 'PENDING') return <Badge tone="warning">{t('oc.pendingSync')}</Badge>
    if (status === 'DIFF') return <Badge tone="danger">{t('oc.diffDetected')}</Badge>
    return <Badge tone="info">—</Badge>
  }

  const stats = {
    total,
    synced: customers.filter((c: any) => getSyncStatus(c) === 'SYNCED').length,
    pending: customers.filter((c: any) => getSyncStatus(c) === 'PENDING').length,
    diff: customers.filter((c: any) => getSyncStatus(c) === 'DIFF').length,
  }

  const columns = [
    { title: t('oc.customerNo'), key: 'customerNo', dataIndex: 'customerNo', render: (v: string) => <span className="font-medium text-slate-800 text-xs font-mono">{v}</span> },
    { title: t('oc.name'), key: 'name', dataIndex: 'name', render: (v: string) => <span className="text-sm">{v}</span> },
    { title: t('oc.phone'), key: 'phone', dataIndex: 'phone', render: (v?: string) => v || '—' },
    { title: t('oc.email'), key: 'email', dataIndex: 'email', render: (v?: string) => <span className="text-xs">{v || '—'}</span> },
    { title: t('oc.tier'), key: 'tier', dataIndex: 'tier', render: (v: string) => tierBadge(v) },
    { title: t('oc.status'), key: 'status', dataIndex: 'status', render: (v: string) => statusBadge(v) },
    { title: t('oc.syncStatus'), key: 'sync', render: (_: any, r: any) => syncBadge(getSyncStatus(r)) },
  ]

  const openDetail = (c: any) => { setSelectedCustomer(c); setDrawerOpen(true) }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card className="p-0"><div className="text-xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalCustomers')}</div></Card>
        <Card className="p-0 border-l-4 border-l-emerald-400"><div className="text-xl font-bold text-emerald-700">{stats.synced}</div><div className="text-xs text-slate-500">{t('oc.synced')}</div></Card>
        <Card className="p-0 border-l-4 border-l-amber-400"><div className="text-xl font-bold text-amber-700">{stats.pending}</div><div className="text-xs text-slate-500">{t('oc.pending')}</div></Card>
        <Card className="p-0 border-l-4 border-l-red-400"><div className="text-xl font-bold text-red-700">{stats.diff}</div><div className="text-xs text-slate-500">{t('oc.tierMismatch')}</div></Card>
      </div>

      <div className="flex items-center gap-3">
        <select value={statusFilter} onChange={e => { setStatusFilter(e.target.value); setPage(1) }} className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700">
          <option value="">{t('oc.allStatus')}</option>
          <option value="ACTIVE">{t('oc.active')}</option>
          <option value="INACTIVE">{t('oc.inactive')}</option>
        </select>
        <Input
          placeholder={t('oc.searchCustomers') || '搜索客户号或名称...'}
          value={search}
          onChange={e => { setSearch(e.target.value); setPage(1) }}
          className="w-64"
        />
      </div>

      <DataTable
        columns={columns}
        dataSource={customers}
        rowKey="id"
        loading={isLoading}
        pagination={{
          current: page,
          pageSize,
          total,
          onChange: setPage,
        }}
        onRowClick={openDetail}
      />

      <Drawer open={drawerOpen} onClose={() => setDrawerOpen(false)} title={selectedCustomer?.name || t('oc.customerDetail') || '客户详情'} width="w-[560px]">
        {selectedCustomer ? (
          <div className="space-y-5">
            <div className="flex items-center gap-3">
              <div className="w-14 h-14 rounded-full bg-primary-100 flex items-center justify-center text-primary-600">
                <User className="w-7 h-7" />
              </div>
              <div>
                <h4 className="text-base font-semibold text-slate-800">{selectedCustomer.name}</h4>
                <div className="flex items-center gap-2 mt-1">
                  <span className="text-xs font-mono text-slate-500 bg-slate-100 px-2 py-0.5 rounded">{selectedCustomer.customerNo}</span>
                  {tierBadge(selectedCustomer.tier)}{statusBadge(selectedCustomer.status)}{syncBadge(getSyncStatus(selectedCustomer))}
                </div>
              </div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label={t('oc.customerNo')||'客户号'} value={selectedCustomer.customerNo} mono />
              <DetailItem icon={<User className="w-3.5 h-3.5" />} label={t('oc.name')||'名称'} value={selectedCustomer.name} />
              <DetailItem icon={<Phone className="w-3.5 h-3.5" />} label={t('oc.phone')||'电话'} value={selectedCustomer.phone} />
              <DetailItem icon={<Mail className="w-3.5 h-3.5" />} label={t('oc.email')||'邮箱'} value={selectedCustomer.email} />
              <DetailItem icon={<Crown className="w-3.5 h-3.5" />} label={t('oc.tier')||'等级'} value={selectedCustomer.tier} />
              <DetailItem icon={<Store className="w-3.5 h-3.5" />} label={t('oc.storeCode')||'门店'} value={selectedCustomer.storeCode} mono />
              <DetailItem icon={<ShieldAlert className="w-3.5 h-3.5" />} label={t('oc.status')||'状态'} value={selectedCustomer.status} />
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label="ID" value={selectedCustomer.id} mono />
            </div>
          </div>
        ) : (
          <div className="flex items-center justify-center py-12 text-slate-400"><Loader2 className="w-5 h-5 animate-spin mr-2" />{t('common.loading')||'加载中...'}</div>
        )}
      </Drawer>
    </div>
  )
}

function CampaignTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [typeFilter, setTypeFilter] = useState('')
  const [accessFilter, setAccessFilter] = useState('')
  const [approvalFilter, setApprovalFilter] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<any>(null)
  const [preSale, setPreSale] = useState(false)
  const pageSize = 10

  useEffect(() => { setPreSale(editing?.preSale || false) }, [editing])

  const { data: campaignData, isLoading } = useQuery({
    queryKey: ['campaigns', page, pageSize, typeFilter, accessFilter, approvalFilter, search],
    queryFn: () => campaignApi.list({ page: page - 1, size: pageSize, search: search || undefined }),
  })

  const createMut = useMutation({
    mutationFn: (body: any) => campaignApi.create(body),
    onSuccess: () => { toast.success(t('common.createSuccess')); setModalOpen(false); qc.invalidateQueries({ queryKey: ['campaigns'] }) }
  })
  const updateMut = useMutation({
    mutationFn: ({ id, body }: { id: number; body: any }) => campaignApi.update(id, body),
    onSuccess: () => { toast.success(t('common.updateSuccess')); setModalOpen(false); qc.invalidateQueries({ queryKey: ['campaigns'] }) }
  })
  const publishMut = useMutation({
    mutationFn: (id: number) => campaignApi.publish(id),
    onSuccess: () => { toast.success(t('oc.campaignPublished')); qc.invalidateQueries({ queryKey: ['campaigns'] }) }
  })

  const campaigns = campaignData?.data || []
  const total = campaignData?.total || 0

  const [detailCampaign, setDetailCampaign] = useState<any>(null)
  const [detailOpen, setDetailOpen] = useState(false)

  // --- Helpers ---
  const fmtMoney = (v?: number) => v == null ? '—' : `¥${v.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
  const fmtNumber = (v?: number) => v == null ? '—' : v.toLocaleString('zh-CN')
  const fmtPercent = (v?: number) => v == null ? '—' : `${(v * 100).toFixed(1)}%`

  const campaignTypeIcon = (ct: string) => {
    switch (ct) {
      case 'PRIVATE_SALON': return <Crown className="w-3.5 h-3.5 text-amber-500" />
      case 'PREVIEW': return <Eye className="w-3.5 h-3.5 text-violet-500" />
      case 'LIMITED_DROP': return <Diamond className="w-3.5 h-3.5 text-cyan-500" />
      case 'FLASH_SALE': return <Sparkles className="w-3.5 h-3.5 text-rose-500" />
      case 'BESPOKE': return <Wrench className="w-3.5 h-3.5 text-slate-500" />
      case 'MEMBER_EXCLUSIVE': return <Users className="w-3.5 h-3.5 text-blue-500" />
      case 'CROSS_BRAND': return <Gift className="w-3.5 h-3.5 text-emerald-500" />
      case 'PRE_SALE': return <Clock className="w-3.5 h-3.5 text-amber-500" />
      default: return <Tag className="w-3.5 h-3.5 text-slate-400" />
    }
  }
  const accessTypeBadge = (at: string) => {
    const toneMap: Record<string, any> = { PUBLIC: 'default', MEMBER: 'info', VIP: 'warning', VIC: 'danger', INVITED: 'success', EARLY_ACCESS: 'info' }
    return <Badge tone={toneMap[at] || 'default'} className="text-xs">{t(`oc.${at}`) || at}</Badge>
  }
  const approvalStageBadge = (stage: string) => {
    const toneMap: Record<string, any> = { DRAFT: 'default', BRAND_REVIEW: 'info', LEGAL_REVIEW: 'warning', REGION_APPROVAL: 'info', APPROVED: 'success', PUBLISHED: 'success' }
    return <Badge tone={toneMap[stage] || 'default'} className="text-xs">{t(`oc.${stage}`) || stage}</Badge>
  }

  const stats = {
    total,
    running: campaigns.filter((c: any) => c.approvalStage === 'PUBLISHED' && c.status === 'ACTIVE').length,
    totalAppointments: campaigns.reduce((sum: number, c: any) => sum + (c.appointmentCount || 0), 0),
    avgCheckInRate: campaigns.length > 0
      ? campaigns.reduce((sum: number, c: any) => sum + ((c.checkInCount || 0) / Math.max(1, c.appointmentCount || 1)), 0) / campaigns.length
      : 0,
  }

  const budgetUsage = (c: any) => {
    if (!c.budget || c.budget <= 0) return null
    return Math.min(100, Math.round(((c.actualCost || 0) / c.budget) * 100))
  }

  const columns = [
    { title: t('oc.code'), key: 'code', dataIndex: 'code', render: (v: string) => <span className="font-medium text-slate-800 text-xs font-mono">{v}</span> },
    { title: t('oc.name'), key: 'name', dataIndex: 'name', render: (v: string) => <span className="text-sm font-medium">{v}</span> },
    { title: t('oc.campaignType'), key: 'campaignType', render: (_: any, r: any) => (
      <div className="flex items-center gap-1.5">
        {campaignTypeIcon(r.campaignType)}
        <span className="text-xs font-medium text-slate-700">{t(`oc.${r.campaignType}`) || r.campaignType}</span>
      </div>
    )},
    { title: t('oc.accessType'), key: 'accessType', render: (_: any, r: any) => accessTypeBadge(r.accessType) },
    { title: t('oc.approvalStage'), key: 'approvalStage', render: (_: any, r: any) => approvalStageBadge(r.approvalStage) },
    { title: 'GMV', key: 'gmv', render: (_: any, r: any) => <span className="text-xs font-medium text-slate-700">{fmtMoney(r.gmv)}</span> },
    { title: t('oc.appointmentCount'), key: 'appointment', render: (_: any, r: any) => (
      <span className="text-xs text-slate-600">{fmtNumber(r.appointmentCount)} / {fmtNumber(r.checkInCount)}</span>
    )},
    { title: 'ROI', key: 'roi', render: (_: any, r: any) => <span className={`text-xs font-medium ${(r.roi || 0) >= 3 ? 'text-emerald-600' : (r.roi || 0) >= 1.5 ? 'text-blue-600' : 'text-amber-600'}`}>{r.roi != null ? `${r.roi}x` : '—'}</span> },
    { title: t('common.actions'), key: 'actions', render: (_: any, r: any) => (
      <div className="flex gap-1" onClick={e => e.stopPropagation()}>
        {r.approvalStage === 'DRAFT' && (
          <Button size="sm" variant="secondary" onClick={(e) => { e.stopPropagation(); publishMut.mutate(r.id) }} disabled={publishMut.isPending}>{t('oc.publish')}</Button>
        )}
        <Button size="sm" variant="ghost" onClick={(e) => { e.stopPropagation(); setDetailOpen(false); setEditing(r); setModalOpen(true) }}>{t('common.edit')}</Button>
      </div>
    )},
  ]

  const [featured, setFeatured] = useState(false)
  useEffect(() => { setFeatured(editing?.featured || false) }, [editing])

  const handleSave = (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const fd = new FormData(e.currentTarget)
    const body: any = {
      code: fd.get('code') as string,
      name: fd.get('name') as string,
      campaignType: fd.get('campaignType') as string,
      accessType: fd.get('accessType') as string,
      type: fd.get('type') as string,
      value: Number(fd.get('value')),
      status: fd.get('status') as string,
      startAt: fd.get('startAt') as string,
      endAt: fd.get('endAt') as string,
      campaignManager: fd.get('campaignManager') as string || null,
      brandDirector: fd.get('brandDirector') as string || null,
      preSale,
      depositType: fd.get('depositType') as string || null,
      depositValue: fd.get('depositValue') ? Number(fd.get('depositValue')) : null,
      depositDueDays: fd.get('depositDueDays') ? Number(fd.get('depositDueDays')) : null,
      finalPaymentDueDays: fd.get('finalPaymentDueDays') ? Number(fd.get('finalPaymentDueDays')) : null,
      applicableBoutiques: fd.get('applicableBoutiques') as string || null,
      reviewStatus: editing ? editing.reviewStatus : 'DRAFT',
      approvalStage: editing ? editing.approvalStage : 'DRAFT',
      // CMS fields
      coverImage: fd.get('coverImage') as string || null,
      shareTitle: fd.get('shareTitle') as string || null,
      shareImage: fd.get('shareImage') as string || null,
      shareDesc: fd.get('shareDesc') as string || null,
      tags: fd.get('tags') as string || null,
      sortOrder: fd.get('sortOrder') ? Number(fd.get('sortOrder')) : 0,
      featured,
      displayStatus: fd.get('displayStatus') as string || 'VISIBLE',
      enrollmentType: fd.get('enrollmentType') as string || 'NONE',
      enrollmentStartAt: fd.get('enrollmentStartAt') as string || null,
      enrollmentEndAt: fd.get('enrollmentEndAt') as string || null,
      cmsPageUrl: fd.get('cmsPageUrl') as string || null,
    }
    if (editing) { updateMut.mutate({ id: editing.id, body }) }
    else { createMut.mutate(body) }
  }

  const openDetail = (c: any) => { setDetailCampaign(c); setModalOpen(false); setDetailOpen(true) }

  return (
    <div className="space-y-6">
      {/* Stats */}
      <div className="grid grid-cols-5 gap-4">
        <Card className="p-0"><div className="text-xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalCampaigns')}</div></Card>
        <Card className="p-0 border-l-4 border-l-emerald-400"><div className="text-xl font-bold text-emerald-700">{stats.running}</div><div className="text-xs text-slate-500">进行中</div></Card>
        <Card className="p-0 border-l-4 border-l-violet-400"><div className="text-xl font-bold text-violet-700">{fmtNumber(stats.totalAppointments)}</div><div className="text-xs text-slate-500">累计预约</div></Card>
        <Card className="p-0 border-l-4 border-l-amber-400"><div className="text-xl font-bold text-amber-700">{fmtPercent(stats.avgCheckInRate)}</div><div className="text-xs text-slate-500">平均到店率</div></Card>
        <Card className="p-0 border-l-4 border-l-blue-400"><div className="text-xl font-bold text-blue-700">{fmtMoney(campaigns.reduce((sum: number, c: any) => sum + (c.gmv || 0), 0))}</div><div className="text-xs text-slate-500">累计活动 GMV</div></Card>
      </div>

      {/* Filters */}
      <div className="flex items-center gap-3 flex-wrap">
        <select value={typeFilter} onChange={e => { setTypeFilter(e.target.value); setPage(1) }} className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700">
          <option value="">{t('oc.allTypes')}</option>
          {['PRIVATE_SALON','PREVIEW','LIMITED_DROP','FLASH_SALE','BESPOKE','MEMBER_EXCLUSIVE','CROSS_BRAND','PRE_SALE'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
        </select>
        <select value={accessFilter} onChange={e => { setAccessFilter(e.target.value); setPage(1) }} className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700">
          <option value="">{t('oc.allAccess')}</option>
          {['PUBLIC','MEMBER','VIP','VIC','INVITED','EARLY_ACCESS'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
        </select>
        <select value={approvalFilter} onChange={e => { setApprovalFilter(e.target.value); setPage(1) }} className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700">
          <option value="">{t('oc.allApproval')}</option>
          {['DRAFT','BRAND_REVIEW','LEGAL_REVIEW','REGION_APPROVAL','APPROVED','PUBLISHED'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
        </select>
        <Input placeholder={t('oc.searchCampaigns') || '搜索活动编码或名称...'} value={search} onChange={e => { setSearch(e.target.value); setPage(1) }} className="w-64" />
        <Button size="sm" onClick={() => { setDetailOpen(false); setEditing(null); setModalOpen(true) }}>{t('common.add')}</Button>
      </div>

      <DataTable columns={columns} dataSource={campaigns} rowKey="id" loading={isLoading}
        pagination={{ current: page, pageSize, total, onChange: setPage }} onRowClick={openDetail} />

      {/* Edit / Add Modal */}
      <Modal open={modalOpen} onClose={() => setModalOpen(false)} title={editing ? t('common.edit') + ' ' + t('oc.campaignMgmtTitle') : t('common.add') + ' ' + t('oc.campaignMgmtTitle')} size="xl">
        <form onSubmit={handleSave} className="space-y-5 w-[560px]">
          {/* Basic Info */}
          <div className="space-y-3">
            <h4 className="text-sm font-semibold text-slate-800 flex items-center gap-2"><span className="w-1 h-4 bg-primary-500 rounded-full" />基本信息</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.code')}</label><Input name="code" defaultValue={editing?.code || ''} required className="text-sm" /></div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.name')}</label><Input name="name" defaultValue={editing?.name || ''} required className="text-sm" /></div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.campaignType')}</label>
                <select name="campaignType" defaultValue={editing?.campaignType || 'FLASH_SALE'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
                  {['PRIVATE_SALON','PREVIEW','LIMITED_DROP','FLASH_SALE','BESPOKE','MEMBER_EXCLUSIVE','CROSS_BRAND','PRE_SALE'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
                </select>
              </div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.accessType')}</label>
                <select name="accessType" defaultValue={editing?.accessType || 'PUBLIC'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
                  {['PUBLIC','MEMBER','VIP','VIC','INVITED','EARLY_ACCESS'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
                </select>
              </div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.campaignManager')}</label><Input name="campaignManager" defaultValue={editing?.campaignManager || ''} className="text-sm" /></div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.brandDirector')}</label><Input name="brandDirector" defaultValue={editing?.brandDirector || ''} className="text-sm" /></div>
            </div>
          </div>

          {/* Discount Rule */}
          <div className="space-y-3">
            <h4 className="text-sm font-semibold text-slate-800 flex items-center gap-2"><span className="w-1 h-4 bg-emerald-500 rounded-full" />优惠规则</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.type')}</label>
                <select name="type" defaultValue={editing?.type || 'PERCENTAGE'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
                  <option value="PERCENTAGE">{t('oc.percentage')}</option><option value="FIXED_AMOUNT">{t('oc.fixedAmount')}</option>
                </select>
              </div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.value')}</label><Input name="value" type="number" defaultValue={editing?.value || 0} required className="text-sm" /></div>
            </div>
            <div>
              <label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.status')}</label>
              <div className="flex gap-3">
                <label className="flex items-center gap-2 px-4 py-2 rounded-lg border border-slate-200 bg-white cursor-pointer hover:bg-slate-50 transition-colors">
                  <input type="radio" name="status" value="ACTIVE" defaultChecked={!editing || editing.status === 'ACTIVE'} className="text-primary-600" /><span className="text-sm text-slate-700">{t('oc.active')}</span>
                </label>
                <label className="flex items-center gap-2 px-4 py-2 rounded-lg border border-slate-200 bg-white cursor-pointer hover:bg-slate-50 transition-colors">
                  <input type="radio" name="status" value="INACTIVE" defaultChecked={editing?.status === 'INACTIVE'} className="text-primary-600" /><span className="text-sm text-slate-700">{t('oc.inactive')}</span>
                </label>
              </div>
            </div>
          </div>

          {/* Time Range */}
          <div className="space-y-3">
            <h4 className="text-sm font-semibold text-slate-800 flex items-center gap-2"><span className="w-1 h-4 bg-amber-500 rounded-full" />活动时间</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.startAt')}</label><Input name="startAt" type="datetime-local" defaultValue={editing?.startAt ? editing.startAt.slice(0, 16) : ''} required className="text-sm" /></div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.endAt')}</label><Input name="endAt" type="datetime-local" defaultValue={editing?.endAt ? editing.endAt.slice(0, 16) : ''} required className="text-sm" /></div>
            </div>
          </div>

          {/* Pre-sale */}
          <div className={`rounded-xl border transition-colors ${preSale ? 'border-amber-200 bg-amber-50/50' : 'border-slate-200 bg-slate-50/50'}`}>
            <div className="p-4">
              <div className="flex items-center justify-between mb-3">
                <h4 className="text-sm font-semibold text-slate-800 flex items-center gap-2"><span className={`w-1 h-4 rounded-full ${preSale ? 'bg-amber-500' : 'bg-slate-300'}`} />预售设置<span className="text-xs font-normal text-slate-400">(可选)</span></h4>
                <Switch checked={preSale} onChange={setPreSale} />
              </div>
              {preSale && (
                <div className="space-y-3 pt-2 border-t border-amber-100">
                  <div className="grid grid-cols-3 gap-3">
                    <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.depositType')}</label>
                      <select name="depositType" defaultValue={editing?.depositType || 'PERCENTAGE'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
                        <option value="PERCENTAGE">{t('oc.percentage')}</option><option value="FIXED_AMOUNT">{t('oc.fixedAmount')}</option>
                      </select>
                    </div>
                    <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.depositValue')}</label><Input name="depositValue" type="number" step="0.01" defaultValue={editing?.depositValue || ''} className="text-sm" /></div>
                    <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.depositDueDays')}</label><Input name="depositDueDays" type="number" defaultValue={editing?.depositDueDays || ''} className="text-sm" /></div>
                  </div>
                  <div className="grid grid-cols-2 gap-3">
                    <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.finalPaymentDueDays')}</label><Input name="finalPaymentDueDays" type="number" defaultValue={editing?.finalPaymentDueDays || ''} className="text-sm" /></div>
                    <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.applicableBoutiques')}</label><Input name="applicableBoutiques" placeholder="B001,B002" defaultValue={editing?.applicableBoutiques || ''} className="text-sm" /></div>
                  </div>
                </div>
              )}
            </div>
          </div>

          {/* CMS Display Settings */}
          <div className="space-y-3">
            <h4 className="text-sm font-semibold text-slate-800 flex items-center gap-2"><span className="w-1 h-4 bg-pink-500 rounded-full" />{t('oc.displaySettings') || '展示设置'}</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.coverImage') || '封面图 URL'}</label><Input name="coverImage" defaultValue={editing?.coverImage || ''} placeholder="https://cdn..." className="text-sm" /></div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.cmsPageUrl') || 'CMS 页面链接'}</label><Input name="cmsPageUrl" defaultValue={editing?.cmsPageUrl || ''} placeholder="https://..." className="text-sm" /></div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.shareTitle') || '分享标题'}</label><Input name="shareTitle" defaultValue={editing?.shareTitle || ''} className="text-sm" /></div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.shareImage') || '分享图 URL'}</label><Input name="shareImage" defaultValue={editing?.shareImage || ''} className="text-sm" /></div>
            </div>
            <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.shareDesc') || '分享描述'}</label><Input name="shareDesc" defaultValue={editing?.shareDesc || ''} className="text-sm" /></div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.tags') || '展示标签'}</label><Input name="tags" defaultValue={editing?.tags || ''} placeholder="新品首发, 限时" className="text-sm" /></div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.sortOrder') || '排序权重'}</label><Input name="sortOrder" type="number" defaultValue={editing?.sortOrder ?? 0} className="text-sm" /></div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.displayStatus') || '展示状态'}</label>
                <select name="displayStatus" defaultValue={editing?.displayStatus || 'VISIBLE'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
                  <option value="VISIBLE">{t('oc.visible') || '展示'}</option>
                  <option value="HIDDEN">{t('oc.hidden') || '隐藏'}</option>
                  <option value="SCHEDULED">{t('oc.scheduled') || '定时'}</option>
                </select>
              </div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.enrollmentType') || '报名方式'}</label>
                <select name="enrollmentType" defaultValue={editing?.enrollmentType || 'NONE'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
                  <option value="NONE">{t('oc.none') || '无需报名'}</option>
                  <option value="REGISTER">{t('oc.register') || '注册登记'}</option>
                  <option value="RESERVE">{t('oc.reserve') || '预约'}</option>
                  <option value="CLAIM">{t('oc.claim') || '领取'}</option>
                </select>
              </div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.enrollmentStartAt') || '报名开始'}</label><Input name="enrollmentStartAt" type="datetime-local" defaultValue={editing?.enrollmentStartAt ? editing.enrollmentStartAt.slice(0, 16) : ''} className="text-sm" /></div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.enrollmentEndAt') || '报名截止'}</label><Input name="enrollmentEndAt" type="datetime-local" defaultValue={editing?.enrollmentEndAt ? editing.enrollmentEndAt.slice(0, 16) : ''} className="text-sm" /></div>
            </div>
            <div className="flex items-center gap-3 pt-1">
              <Switch checked={featured} onChange={setFeatured} />
              <span className="text-sm text-slate-700">{t('oc.featured') || '首页推荐'}</span>
            </div>
          </div>

          <div className="flex justify-end gap-3 pt-2 border-t border-slate-100">
            <Button type="button" variant="ghost" onClick={() => setModalOpen(false)} className="px-5">{t('common.cancel')}</Button>
            <Button type="submit" disabled={createMut.isPending || updateMut.isPending} className="px-5">{t('common.save')}</Button>
          </div>
        </form>
      </Modal>

      {/* Detail Modal */}
      <Modal open={detailOpen} onClose={() => setDetailOpen(false)} title={detailCampaign?.name || t('oc.campaignRuleTitle')} size="2xl">
        {detailCampaign && (
          <div className="space-y-5">
            {/* Header badges */}
            <div className="flex items-center gap-2 flex-wrap">
              {approvalStageBadge(detailCampaign.approvalStage)}
              {accessTypeBadge(detailCampaign.accessType)}
              {detailCampaign.preSale && <Badge tone="warning" className="text-xs">预售</Badge>}
              <div className="flex items-center gap-1 text-xs text-slate-500 ml-auto">
                <User className="w-3 h-3" />{detailCampaign.campaignManager || '—'}
                <span className="mx-1">·</span>
                <Crown className="w-3 h-3" />{detailCampaign.brandDirector || '—'}
              </div>
            </div>

            {/* Luxury Performance Metrics */}
            <div>
              <h4 className="text-sm font-semibold text-slate-800 mb-3 flex items-center gap-2"><BarChart3 className="w-4 h-4 text-primary-500" />{t('oc.luxuryMetrics')}</h4>
              <div className="grid grid-cols-3 gap-3">
                <Card className="p-3 bg-emerald-50 border-emerald-100"><div className="text-xs text-emerald-600 mb-1">活动 GMV</div><div className="text-lg font-bold text-emerald-800">{fmtMoney(detailCampaign.gmv)}</div></Card>
                <Card className="p-3 bg-blue-50 border-blue-100"><div className="text-xs text-blue-600 mb-1">{t('oc.avgOrderValue')}</div><div className="text-lg font-bold text-blue-800">{fmtMoney(detailCampaign.orderCount ? (detailCampaign.gmv || 0) / detailCampaign.orderCount : 0)}</div></Card>
                <Card className="p-3 bg-purple-50 border-purple-100"><div className="text-xs text-purple-600 mb-1">ROI</div><div className="text-lg font-bold text-purple-800">{detailCampaign.roi != null ? `${detailCampaign.roi}x` : '—'}</div></Card>
                <Card className="p-3 bg-amber-50 border-amber-100"><div className="text-xs text-amber-600 mb-1">{t('oc.newCustomerCount')}</div><div className="text-lg font-bold text-amber-800">{fmtNumber(detailCampaign.newCustomerCount)}</div></Card>
                <Card className="p-3 bg-rose-50 border-rose-100"><div className="text-xs text-rose-600 mb-1">{t('oc.vipRepurchaseRate')}</div><div className="text-lg font-bold text-rose-800">{fmtPercent(detailCampaign.vipRepurchaseRate)}</div></Card>
                <Card className="p-3 bg-cyan-50 border-cyan-100"><div className="text-xs text-cyan-600 mb-1">{t('oc.attachRate')}</div><div className="text-lg font-bold text-cyan-800">{detailCampaign.attachRate != null ? `${detailCampaign.attachRate}x` : '—'}</div></Card>
              </div>
            </div>

            {/* Appointment & Check-in */}
            <div className="grid grid-cols-2 gap-4">
              <div className="p-3 rounded-lg bg-slate-50 border border-slate-200">
                <div className="flex items-center justify-between mb-2">
                  <span className="text-sm font-medium text-slate-700 flex items-center gap-1.5"><Calendar className="w-3.5 h-3.5" />{t('oc.appointmentCount')} / {t('oc.checkInCount')}</span>
                  <span className="text-xs text-slate-500">{fmtNumber(detailCampaign.appointmentCount)} / {fmtNumber(detailCampaign.checkInCount)}</span>
                </div>
                <div className="w-full bg-slate-200 rounded-full h-2">
                  <div className="h-2 rounded-full bg-violet-500 transition-all" style={{ width: `${Math.min(100, (detailCampaign.checkInCount || 0) / Math.max(1, detailCampaign.appointmentCount || 1) * 100)}%` }} />
                </div>
                <div className="text-right text-xs text-slate-500 mt-1">{t('oc.appointmentRate')}: {fmtPercent((detailCampaign.checkInCount || 0) / Math.max(1, detailCampaign.appointmentCount || 1))}</div>
              </div>
              <div className="p-3 rounded-lg bg-slate-50 border border-slate-200">
                <div className="flex items-center justify-between mb-2">
                  <span className="text-sm font-medium text-slate-700 flex items-center gap-1.5"><Package className="w-3.5 h-3.5" />{t('oc.inventoryReservation')}</span>
                  <span className="text-xs text-slate-500">{fmtNumber(detailCampaign.inventoryLocked)} SKU</span>
                </div>
                <div className="text-xs text-slate-500">为该活动预留的库存数量，防止超卖</div>
              </div>
            </div>

            {/* Budget */}
            {detailCampaign.budget != null && (
              <div className="p-3 rounded-lg bg-slate-50 border border-slate-200">
                <div className="flex items-center justify-between mb-2">
                  <span className="text-sm font-medium text-slate-700">预算消耗</span>
                  <span className="text-xs text-slate-500">{fmtMoney(detailCampaign.actualCost)} / {fmtMoney(detailCampaign.budget)}</span>
                </div>
                <div className="w-full bg-slate-200 rounded-full h-2">
                  <div className={`h-2 rounded-full transition-all ${(budgetUsage(detailCampaign) || 0) > 90 ? 'bg-red-500' : (budgetUsage(detailCampaign) || 0) > 70 ? 'bg-amber-500' : 'bg-emerald-500'}`} style={{ width: `${Math.min(100, budgetUsage(detailCampaign) || 0)}%` }} />
                </div>
                <div className="text-right text-xs text-slate-500 mt-1">{budgetUsage(detailCampaign)}%</div>
              </div>
            )}

            {/* Info Grid */}
            <div className="grid grid-cols-2 gap-3">
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label="活动编码" value={detailCampaign.code} mono />
              <DetailItem icon={campaignTypeIcon(detailCampaign.campaignType)} label="活动形式" value={t(`oc.${detailCampaign.campaignType}`) || detailCampaign.campaignType} />
              <DetailItem icon={<Tag className="w-3.5 h-3.5" />} label="优惠力度" value={detailCampaign.type === 'PERCENTAGE' ? `${detailCampaign.value}% OFF` : `¥${detailCampaign.value} OFF`} />
              <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label="开始时间" value={detailCampaign.startAt ? detailCampaign.startAt.replace('T', ' ').substring(0, 19) : undefined} />
              <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label="结束时间" value={detailCampaign.endAt ? detailCampaign.endAt.replace('T', ' ').substring(0, 19) : undefined} />
              <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label="适用门店" value={detailCampaign.applicableBoutiques || '全部门店'} />
            </div>

            {/* Audience */}
            <div className="p-3 rounded-lg bg-slate-50 border border-slate-200">
              <p className="text-sm font-medium text-slate-700 mb-2 flex items-center gap-1.5"><Target className="w-3.5 h-3.5" />{t('oc.audienceTargeting')}</p>
              <div className="flex flex-wrap gap-2">
                <Badge tone={detailCampaign.accessType === 'PUBLIC' ? 'default' : detailCampaign.accessType === 'VIP' ? 'warning' : detailCampaign.accessType === 'VIC' ? 'danger' : 'info'} className="text-xs">{t(`oc.${detailCampaign.accessType}`) || detailCampaign.accessType}</Badge>
                {(detailCampaign.targetAudience || '新客, 老客, VIP').split(',').map((tag: string) => (
                  <span key={tag.trim()} className="text-xs px-2 py-1 rounded-full bg-white border border-slate-200 text-slate-600">{tag.trim()}</span>
                ))}
              </div>
            </div>

            {/* Pre-sale */}
            {detailCampaign.preSale && (
              <div className="p-3 rounded-lg bg-amber-50 border border-amber-200">
                <p className="text-sm font-semibold text-amber-800 mb-2">预售规则</p>
                <div className="grid grid-cols-2 gap-2 text-xs">
                  <DetailItem icon={<FileText className="w-3 h-3" />} label="定金类型" value={detailCampaign.depositType === 'PERCENTAGE' ? '百分比' : '固定金额'} />
                  <DetailItem icon={<Tag className="w-3 h-3" />} label="定金数额" value={detailCampaign.depositType === 'PERCENTAGE' ? `${detailCampaign.depositValue}%` : `¥${detailCampaign.depositValue}`} />
                  <DetailItem icon={<Clock className="w-3 h-3" />} label="定金截止" value={detailCampaign.depositDueDays != null ? `${detailCampaign.depositDueDays} 天` : undefined} />
                  <DetailItem icon={<Clock className="w-3 h-3" />} label="尾款截止" value={detailCampaign.finalPaymentDueDays != null ? `${detailCampaign.finalPaymentDueDays} 天` : undefined} />
                </div>
              </div>
            )}

            {detailCampaign.description && (
              <div className="p-3 rounded-lg bg-slate-50 border border-slate-200">
                <p className="text-sm font-medium text-slate-700 mb-1">活动说明</p>
                <p className="text-xs text-slate-600">{detailCampaign.description}</p>
              </div>
            )}

            {/* CMS Display Info */}
            <div className="p-3 rounded-lg bg-pink-50 border border-pink-200">
              <p className="text-sm font-semibold text-pink-800 mb-2">{t('oc.displaySettings') || '展示设置'}</p>
              <div className="grid grid-cols-2 gap-2 text-xs">
                <DetailItem icon={<ImageIcon className="w-3 h-3" />} label={t('oc.coverImage') || '封面图'} value={detailCampaign.coverImage ? <a href={detailCampaign.coverImage} target="_blank" rel="noreferrer" className="text-blue-600 underline">查看</a> : '—'} />
                <DetailItem icon={<Link className="w-3 h-3" />} label={t('oc.cmsPageUrl') || 'CMS链接'} value={detailCampaign.cmsPageUrl ? <a href={detailCampaign.cmsPageUrl} target="_blank" rel="noreferrer" className="text-blue-600 underline">打开</a> : '—'} />
                <DetailItem icon={<Share2 className="w-3 h-3" />} label={t('oc.shareTitle') || '分享标题'} value={detailCampaign.shareTitle || '—'} />
                <DetailItem icon={<Tag className="w-3 h-3" />} label={t('oc.tags') || '标签'} value={detailCampaign.tags || '—'} />
                <DetailItem icon={<ArrowUpDown className="w-3 h-3" />} label={t('oc.sortOrder') || '排序'} value={detailCampaign.sortOrder != null ? String(detailCampaign.sortOrder) : '—'} />
                <DetailItem icon={<Eye className="w-3 h-3" />} label={t('oc.displayStatus') || '展示状态'} value={detailCampaign.displayStatus || 'VISIBLE'} />
                <DetailItem icon={<Users className="w-3 h-3" />} label={t('oc.viewCount') || '浏览量'} value={fmtNumber(detailCampaign.viewCount)} />
                <DetailItem icon={<Users className="w-3 h-3" />} label={t('oc.enrollCount') || '报名人数'} value={fmtNumber(detailCampaign.enrollCount)} />
              </div>
              {detailCampaign.featured && <Badge tone="warning" className="text-xs mt-2">{t('oc.featured') || '首页推荐'}</Badge>}
            </div>
          </div>
        )}
      </Modal>
    </div>
  )
}

// Allowed transitions aligned with backend CareTicketService
const ALLOWED_TRANSITIONS: Record<string, string[]> = {
  Open: ['InProgress', 'Cancelled'],
  InProgress: ['Resolved', 'Escalated', 'Cancelled'],
  Resolved: ['Closed', 'Reopened'],
  Escalated: ['Resolved', 'Closed'],
  Reopened: ['InProgress', 'Resolved', 'Cancelled'],
  Closed: ['Reopened'],
  Cancelled: [],
}

const ALL_STATUSES = ['Open', 'InProgress', 'Resolved', 'Escalated', 'Reopened', 'Closed', 'Cancelled']

function Customer360Card({ ticketId }: { ticketId?: number }) {
  const { t } = useTranslation()
  const { data, isLoading, error, refetch } = useQuery({
    queryKey: ['customer360', ticketId],
    queryFn: () => afterSalesApi.getCustomer360(ticketId!),
    enabled: !!ticketId,
  })
  const customer = data?.customer
  const orderStats = data?.orderStats

  if (isLoading) {
    return (
      <div className="border border-slate-200 rounded-lg p-3">
        <p className="text-sm font-semibold text-slate-800 mb-2">{t('oc.customer360') || '客户 360°'}</p>
        <div className="space-y-2">
          <div className="flex items-center gap-3">
            <div className="w-10 h-10 rounded-full bg-slate-200 animate-pulse" />
            <div className="flex-1 space-y-1">
              <div className="h-4 bg-slate-200 rounded w-24 animate-pulse" />
              <div className="h-3 bg-slate-200 rounded w-16 animate-pulse" />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-2">
            <div className="h-12 bg-slate-200 rounded animate-pulse" />
            <div className="h-12 bg-slate-200 rounded animate-pulse" />
            <div className="h-12 bg-slate-200 rounded animate-pulse" />
            <div className="h-12 bg-slate-200 rounded animate-pulse" />
          </div>
        </div>
      </div>
    )
  }

  if (error || !customer) {
    return (
      <div className="border border-slate-200 rounded-lg p-3">
        <p className="text-sm font-semibold text-slate-800 mb-2">{t('oc.customer360') || '客户 360°'}</p>
        <div className="p-3 rounded bg-red-50 border border-red-100 text-xs text-red-700 flex items-center justify-between">
          <span>{t('oc.customer360Error') || '客户数据加载失败'}</span>
          <button onClick={() => refetch()} className="text-red-700 underline hover:text-red-900">{t('common.retry') || '重试'}</button>
        </div>
      </div>
    )
  }

  const initials = customer.name ? customer.name.charAt(0).toUpperCase() : (customer.customerNo ? customer.customerNo.charAt(0) : '?')
  const tierColors: Record<string, string> = {
    GOLD: 'bg-amber-100 text-amber-700 border-amber-200',
    SILVER: 'bg-slate-100 text-slate-700 border-slate-200',
    PLATINUM: 'bg-indigo-100 text-indigo-700 border-indigo-200',
    DIAMOND: 'bg-emerald-100 text-emerald-700 border-emerald-200',
    BRONZE: 'bg-orange-100 text-orange-700 border-orange-200',
  }
  const tierClass = tierColors[customer.tier] || 'bg-slate-100 text-slate-700 border-slate-200'

  return (
    <div className="border border-slate-200 rounded-lg p-3">
      <p className="text-sm font-semibold text-slate-800 mb-2">{t('oc.customer360') || '客户 360°'}</p>
      <div className="flex items-center gap-3 mb-3">
        <div className="w-10 h-10 rounded-full bg-primary-100 text-primary-700 flex items-center justify-center text-sm font-bold">
          {initials}
        </div>
        <div className="flex-1 min-w-0">
          <div className="flex items-center gap-2">
            <span className="text-sm font-medium text-slate-800 truncate">{customer.name || customer.customerNo}</span>
            {customer.tier && (
              <span className={`text-[10px] px-1.5 py-0.5 rounded border font-medium ${tierClass}`}>{customer.tier}</span>
            )}
          </div>
          <div className="text-xs text-slate-500">{customer.phone || customer.email || '—'}</div>
        </div>
      </div>
      <div className="grid grid-cols-2 gap-2 text-xs">
        <div className="p-2 rounded bg-slate-50">
          <div className="text-[10px] text-slate-400">{t('oc.orderCount') || '订单数'}</div>
          <div className="font-medium text-slate-700">{orderStats?.count ?? 0}</div>
        </div>
        <div className="p-2 rounded bg-slate-50">
          <div className="text-[10px] text-slate-400">{t('oc.lifetimeValue') || '累计消费'}</div>
          <div className="font-medium text-slate-700">¥{(orderStats?.totalSpent ?? 0).toLocaleString()}</div>
        </div>
        <div className="p-2 rounded bg-slate-50">
          <div className="text-[10px] text-slate-400">{t('oc.lastOrderAt') || '最近订单'}</div>
          <div className="font-medium text-slate-700">{orderStats?.lastOrderAt ? orderStats.lastOrderAt.replace('T', ' ').substring(0, 10) : '—'}</div>
        </div>
        <div className="p-2 rounded bg-slate-50">
          <div className="text-[10px] text-slate-400">{t('oc.lastOrderStatus') || '订单状态'}</div>
          <div className="font-medium text-slate-700">{orderStats?.lastOrderStatus || '—'}</div>
        </div>
      </div>
      {data?.recentOrders && data.recentOrders.length > 0 && (
        <div className="mt-2 pt-2 border-t border-slate-100">
          <p className="text-[10px] text-slate-400 mb-1">{t('oc.recentOrders') || '近期订单'}</p>
          <div className="space-y-1">
            {data.recentOrders.map((o: any, idx: number) => (
              <div key={idx} className="flex items-center justify-between text-xs">
                <span className="text-slate-600 truncate">{o.orderNo}</span>
                <span className="text-slate-400">{o.status}</span>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  )
}

function AfterSalesTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const navigate = useNavigate()
  const location = useLocation()
  const canHandle = usePermission('oc:care:handle')
  const [page, setPage] = useState(1)
  const [selectedIds, setSelectedIds] = useState<Set<number>>(new Set())
  const [detailTicket, setDetailTicket] = useState<any>(null)
  const [batchActionOpen, setBatchActionOpen] = useState(false)
  const [statusFilter, setStatusFilter] = useState('')
  const [searchQuery, setSearchQuery] = useState('')
  const [createOpen, setCreateOpen] = useState(false)
  const [commentText, setCommentText] = useState('')
  const [createErrors, setCreateErrors] = useState<Record<string, string>>({})
  const [linkedDocConfirm, setLinkedDocConfirm] = useState<{ open: boolean; type: string } | null>(null)
  const pageSize = 10

  const { data, isLoading } = useQuery({
    queryKey: ['careTickets', page, pageSize, statusFilter, searchQuery],
    queryFn: () => afterSalesApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined, search: searchQuery || undefined }),
  })
  const tickets = data?.data || []
  const total = data?.total || 0

  // URL param support: /oc/aftersales?tickets&detailId=123
  useEffect(() => {
    const params = new URLSearchParams(location.search)
    const detailId = params.get('detailId')
    if (detailId && tickets.length > 0) {
      const tk = tickets.find((t: any) => String(t.id) === detailId)
      if (tk) setDetailTicket(tk)
    }
  }, [location.search, tickets])

  const statusTone = (s: string) => {
    switch (s) {
      case 'Closed': return 'success'
      case 'Resolved': return 'info'
      case 'InProgress': return 'warning'
      case 'Open': return 'default'
      case 'Cancelled': return 'danger'
      case 'Escalated': return 'danger'
      case 'Reopened': return 'warning'
      default: return 'default'
    }
  }

  const syncTone = (s?: string) => {
    switch (s) {
      case 'SYNCED': return 'success'
      case 'PENDING': return 'warning'
      case 'DIFF': return 'danger'
      case 'FAILED': return 'danger'
      default: return 'default'
    }
  }

  const getSlaDeadline = (t: any) => {
    const created = t.createdAt ? new Date(t.createdAt).getTime() : Date.now()
    const hours = t.priority === 'P0' ? 4 : t.priority === 'P1' ? 24 : 72
    return created + hours * 3600 * 1000
  }
  const isOverdue = (t: any) => {
    if (t.status === 'Closed' || t.status === 'Resolved' || t.status === 'Cancelled') return false
    return Date.now() > getSlaDeadline(t)
  }
  const isNearOverdue = (t: any) => {
    if (t.status === 'Closed' || t.status === 'Resolved' || t.status === 'Cancelled') return false
    const remaining = getSlaDeadline(t) - Date.now()
    return remaining > 0 && remaining < 2 * 3600 * 1000
  }
  const stats = {
    total: total,
    open: tickets.filter((t: any) => t.status === 'Open').length,
    inProgress: tickets.filter((t: any) => t.status === 'InProgress').length,
    resolved: tickets.filter((t: any) => t.status === 'Resolved').length,
    closed: tickets.filter((t: any) => t.status === 'Closed').length,
    escalated: tickets.filter((t: any) => t.status === 'Escalated').length,
    reopened: tickets.filter((t: any) => t.status === 'Reopened').length,
    overdue: tickets.filter(isOverdue).length,
    nearOverdue: tickets.filter(isNearOverdue).length,
  }

  const flowSteps = ['Open', 'InProgress', 'Resolved', 'Closed']

  const updateStatusMut = useMutation({
    mutationFn: ({ ids, status }: { ids: number[]; status: string }) => afterSalesApi.batchUpdateStatus(ids, status),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['careTickets'] })
      toast.success(t('oc.statusUpdated'))
      setSelectedIds(new Set())
    },
    onError: (e: any) => {
      toast.error(e.response?.data?.message || t('common.updateFailed'))
    },
  })

  const assignMut = useMutation({
    mutationFn: ({ ids, assignedTo }: { ids: number[]; assignedTo: string }) =>
      Promise.all(ids.map(id => afterSalesApi.update(id, { assignedTo }))),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['careTickets'] })
      toast.success(t('oc.assignedUpdated') || '指派已更新')
      setSelectedIds(new Set())
    },
    onError: (e: any) => {
      toast.error(e.response?.data?.message || t('common.updateFailed'))
    },
  })

  const createLinkedDocMut = useMutation({
    mutationFn: (body: any) => returnApi.create(body),
    onSuccess: () => {
      toast.success(t('oc.linkedDocCreated') || '关联单据创建成功')
    },
    onError: (e: any) => {
      toast.error(e.response?.data?.message || t('oc.linkedDocCreateFailed') || '关联单据创建失败')
    },
  })

  const createTicketMut = useMutation({
    mutationFn: (body: any) => afterSalesApi.create(body),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['careTickets'] })
      toast.success(t('oc.ticketCreated') || '工单创建成功')
      setCreateOpen(false)
    },
    onError: (e: any) => {
      toast.error(e.response?.data?.message || t('oc.ticketCreateFailed') || '工单创建失败')
    },
  })

  const { data: commentsData, refetch: refetchComments } = useQuery({
    queryKey: ['careTicketComments', detailTicket?.id],
    queryFn: () => afterSalesApi.listComments(detailTicket.id),
    enabled: !!detailTicket?.id,
  })
  const comments = commentsData || []

  const addCommentMut = useMutation({
    mutationFn: ({ id, content }: { id: number; content: string }) => afterSalesApi.addComment(id, { content }),
    onSuccess: () => {
      setCommentText('')
      refetchComments()
      toast.success(t('oc.commentAdded') || '评论已添加')
    },
    onError: (e: any) => {
      toast.error(e.response?.data?.message || t('oc.commentAddFailed') || '评论添加失败')
    },
  })

  const toggleSelect = (id: number) => {
    const next = new Set(selectedIds)
    if (next.has(id)) next.delete(id)
    else next.add(id)
    setSelectedIds(next)
  }

  const toggleSelectAll = () => {
    if (selectedIds.size === tickets.length) {
      setSelectedIds(new Set())
    } else {
      setSelectedIds(new Set(tickets.map((t: any) => t.id)))
    }
  }

  const handleTransition = (tk: any, targetStatus: string) => {
    if (!canHandle) return
    if (updateStatusMut.isPending) return
    const allowed = ALLOWED_TRANSITIONS[tk.status] || []
    if (!allowed.includes(targetStatus)) {
      toast.error(t('oc.invalidTransition') || '不允许的状态流转')
      return
    }
    const isDangerous = targetStatus === 'Cancelled' || targetStatus === 'Escalated'
    const isTerminal = targetStatus === 'Closed' || targetStatus === 'Cancelled'
    const transitionDesc = t('oc.transitionDesc', { from: t(`oc.${tk.status}`) || tk.status, to: t(`oc.${targetStatus}`) || targetStatus }) || `此操作将把工单从 '${t(`oc.${tk.status}`) || tk.status}' 流转到 '${t(`oc.${targetStatus}`) || targetStatus}'${isTerminal ? '，操作后不可恢复。' : '。'}`
    confirmDialog({
      title: t('oc.confirmUpdateStatusTitle') || '更新工单状态',
      content: (
        <div className="space-y-3">
          {isDangerous && (
            <div className="flex items-center gap-2 text-red-600">
              <ShieldAlert className="w-5 h-5" />
              <span className="text-sm font-medium">{t('oc.dangerousAction') || '高危操作'}</span>
            </div>
          )}
          <p className="text-sm text-slate-600">{transitionDesc}</p>
          {targetStatus === 'Closed' && (
            <div>
              <label className="text-sm text-slate-600 block mb-1">{t('oc.closeReason') || '关闭原因'} *</label>
              <input
                id="close-reason-input"
                type="text"
                className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 bg-white focus:ring-2 focus:ring-primary-200 focus:border-primary-400 outline-none"
                placeholder={t('oc.closeReasonPlaceholder') || '请填写关闭原因...'}
              />
            </div>
          )}
        </div>
      ),
      onOk: () => {
        if (targetStatus === 'Closed') {
          const reason = (document.getElementById('close-reason-input') as HTMLInputElement)?.value
          if (!reason || !reason.trim()) {
            toast.error(t('oc.closeReasonRequired') || '关闭原因必填')
            return false
          }
        }
        updateStatusMut.mutate({ ids: [tk.id], status: targetStatus })
      },
    })
  }

  const handleBatchTransition = (targetStatus: string) => {
    if (!canHandle || selectedIds.size === 0) return
    const isTerminal = targetStatus === 'Closed' || targetStatus === 'Cancelled'
    const previewTickets = tickets.filter((t: any) => selectedIds.has(t.id)).slice(0, 3)
    const previewNames = previewTickets.map((t: any) => t.ticketNo).join(', ')
    const totalSelected = selectedIds.size
    confirmDialog({
      title: t('oc.batchUpdateStatusTitle') || '批量更新状态',
      content: (
        <div className="space-y-3">
          {isTerminal && (
            <div className="flex items-center gap-2 text-red-600 bg-red-50 p-2 rounded border border-red-100">
              <ShieldAlert className="w-5 h-5" />
              <span className="text-sm font-medium">{t('oc.terminalStateWarning') || '警告：目标状态为终态，操作后不可恢复'}</span>
            </div>
          )}
          <p className="text-sm text-slate-600">
            {t('oc.batchUpdateStatusContent', { count: totalSelected, status: t(`oc.${targetStatus}`) || targetStatus }) || `确认将 ${totalSelected} 个工单状态更新为 "${t(`oc.${targetStatus}`) || targetStatus}"？`}
          </p>
          <div className="text-xs text-slate-500 bg-slate-50 p-2 rounded border border-slate-100">
            <span className="font-medium">{t('oc.affectedTickets') || '涉及工单'}:</span> {previewNames}{totalSelected > 3 ? ` ${t('oc.andMore', { count: totalSelected - 3 }) || `等共 ${totalSelected} 个`}` : ''}
          </div>
        </div>
      ),
      onOk: () => updateStatusMut.mutate({ ids: Array.from(selectedIds), status: targetStatus }),
    })
  }

  const currentFlowIdx = (status: string) => flowSteps.indexOf(status)

  return (
    <div className="space-y-6">
      {/* Stats */}
      <div className="grid grid-cols-5 gap-3">
        <Card className="p-2"><div className="text-base font-bold text-slate-800">{stats.total}</div><div className="text-[10px] text-slate-500">{t('oc.totalTickets')}</div></Card>
        <Card className="p-2 border-l-4 border-l-slate-400"><div className="text-base font-bold text-slate-700">{stats.open + stats.reopened}</div><div className="text-[10px] text-slate-500">{t('oc.pending') || '待处理'}</div></Card>
        <Card className="p-2 border-l-4 border-l-amber-400"><div className="text-base font-bold text-amber-700">{stats.inProgress + stats.escalated}</div><div className="text-[10px] text-slate-500">{t('oc.inProgress') || '进行中'}</div></Card>
        <Card className="p-2 border-l-4 border-l-red-400"><div className="text-base font-bold text-red-700">{stats.overdue}</div><div className="text-[10px] text-slate-500">{t('oc.overdue') || '已超时'}</div></Card>
        <Card className="p-2 border-l-4 border-l-emerald-400"><div className="text-base font-bold text-emerald-700">{stats.resolved + stats.closed}</div><div className="text-[10px] text-slate-500">{t('oc.closedResolved') || '已关闭'}</div></Card>
      </div>

      {/* Filter & Search bar */}
      <div className="flex items-center gap-2 h-9">
        <select
          value={statusFilter}
          onChange={e => { setStatusFilter(e.target.value); setPage(1) }}
          className="text-sm border border-slate-200 rounded-md px-2.5 h-9 bg-white dark:bg-slate-800 dark:border-slate-700 focus:ring-2 focus:ring-primary-200 focus:border-primary-400 outline-none"
        >
          <option value="">{t('oc.allStatus') || '全部状态'}</option>
          {ALL_STATUSES.map(s => <option key={s} value={s}>{t(`oc.${s}`) || s}</option>)}
        </select>
        <div className="flex items-center gap-2 flex-1 min-w-[200px]">
          <input
            type="text"
            value={searchQuery}
            onChange={e => setSearchQuery(e.target.value)}
            onKeyDown={e => { if (e.key === 'Enter') { setPage(1) } }}
            placeholder={t('oc.searchPlaceholder') || '搜索工单号、订单号或主题...'}
            className="flex-1 text-sm border border-slate-200 rounded-md px-3 h-9 bg-white dark:bg-slate-800 dark:border-slate-700 focus:ring-2 focus:ring-primary-200 focus:border-primary-400 outline-none"
          />
          <Button size="sm" variant="secondary" className="h-9" onClick={() => setPage(1)}>{t('common.search') || '搜索'}</Button>
          {searchQuery && (
            <Button size="sm" variant="ghost" className="h-9" onClick={() => { setSearchQuery(''); setPage(1) }}>{t('common.clear') || '清除'}</Button>
          )}
        </div>
        {canHandle && (
          <Button size="sm" className="h-9" onClick={() => setCreateOpen(true)}>{t('common.add') || '新建'}</Button>
        )}
        <Button
          size="sm"
          variant="ghost"
          className="h-9"
          onClick={() => {
            const headers = ['工单号', '订单号', '客户ID', '类型', '状态', '优先级', '主题', '指派给', '创建时间']
            const rows = tickets.map((t: any) => [
              t.ticketNo, t.orderNo, t.customerId, t.type, t.status, t.priority, t.subject, t.assignedTo || '', t.createdAt || ''
            ])
            const csv = [headers.join(','), ...rows.map((r: string[]) => r.map(v => `"${String(v).replace(/"/g, '""')}"`).join(','))].join('\n')
            const blob = new Blob(['\uFEFF' + csv], { type: 'text/csv;charset=utf-8;' })
            const link = document.createElement('a')
            link.href = URL.createObjectURL(blob)
            link.download = `售后工单_${new Date().toISOString().slice(0, 10)}.csv`
            link.click()
            URL.revokeObjectURL(link.href)
          }}
        >
          {t('common.export') || '导出'}
        </Button>
      </div>

      {/* Batch action bar */}
      {selectedIds.size > 0 && (
        <div className="flex items-center gap-3 p-3 rounded-lg bg-primary-50 border border-primary-200">
          <span className="text-sm font-medium text-primary-800">{t('oc.selectedCount', { count: selectedIds.size }) || `已选择 ${selectedIds.size} 项`}</span>
          <div className="h-4 w-px bg-primary-300" />
          <select
            className="text-sm border border-primary-300 rounded-md px-2 py-1 bg-white text-primary-800"
            defaultValue=""
            onChange={e => { if (e.target.value) { handleBatchTransition(e.target.value); e.target.value = '' } }}
          >
            <option value="">{t('oc.batchTransition') || '批量流转到...'}</option>
            {ALL_STATUSES.map(s => <option key={s} value={s}>{t(`oc.${s}`) || s}</option>)}
          </select>
          <button
            onClick={() => setBatchActionOpen(true)}
            className="text-sm text-primary-700 hover:text-primary-900 underline"
          >
            {t('oc.batchAssign') || '批量指派'}
          </button>
          <button
            onClick={() => {
              const candidates = ['客服-Amy', '客服-Bob', '客服-Cathy', '客服-David']
              const load: Record<string, number> = {}
              candidates.forEach(c => load[c] = 0)
              tickets.forEach((t: any) => { if (t.assignedTo && load[t.assignedTo] !== undefined) load[t.assignedTo]++ })
              const minLoad = Math.min(...candidates.map(c => load[c]))
              const best = candidates.find(c => load[c] === minLoad) || candidates[0]
              assignMut.mutate({ ids: Array.from(selectedIds), assignedTo: best })
            }}
            className="text-sm text-emerald-700 hover:text-emerald-900 underline"
            disabled={assignMut.isPending}
          >
            {t('oc.smartAssign') || '智能指派'}
          </button>
          <button
            onClick={() => setSelectedIds(new Set())}
            className="text-sm text-slate-500 hover:text-slate-700 ml-auto"
          >
            {t('oc.clearSelection') || '清除选择'}
          </button>
        </div>
      )}

      {/* Ticket DataTable */}
      <DataTable
        columns={[
          {
            title: <input type="checkbox" checked={selectedIds.size === tickets.length && tickets.length > 0} onChange={toggleSelectAll} className="w-4 h-4 rounded border-slate-300 text-primary-600 focus:ring-primary-500" />,
            key: 'checkbox',
            width: 40,
            render: (_: any, r: any) => (
              <input type="checkbox" checked={selectedIds.has(r.id)} onChange={() => toggleSelect(r.id)} className="w-4 h-4 rounded border-slate-300 text-primary-600 focus:ring-primary-500" onClick={e => e.stopPropagation()} />
            ),
          },
          { title: t('oc.ticketNo') || '工单号', key: 'ticketNo', dataIndex: 'ticketNo', render: (v: string) => <span className="font-medium text-sm text-slate-800">{v}</span> },
          { title: t('oc.orderNo') || '订单号', key: 'orderNo', dataIndex: 'orderNo', render: (v: string) => (
            <button className="text-primary-600 hover:text-primary-800 hover:underline text-sm" onClick={(e) => { e.stopPropagation(); navigate(`/oc/orders?search=${encodeURIComponent(v)}`) }}>{v}</button>
          )},
          { title: t('oc.customerId') || '客户', key: 'customerId', dataIndex: 'customerId', render: (v: string) => (
            <span className="text-sm text-slate-600">{v}</span>
          )},
          { title: t('oc.type') || '类型', key: 'type', dataIndex: 'type', render: (v: string) => <span className="text-xs text-slate-500">{t(`oc.${v}`) || v}</span> },
          { title: t('oc.priority') || '优先级', key: 'priority', dataIndex: 'priority', render: (v: string) => (
            <Badge tone={v === 'P0' ? 'danger' : v === 'P1' ? 'warning' : 'default'} className="text-[10px]">{v}</Badge>
          )},
          { title: t('oc.status') || '状态', key: 'status', dataIndex: 'status', render: (v: string) => {
            const flowIdx = currentFlowIdx(v)
            return (
              <div className="flex items-center gap-1.5">
                <Badge tone={statusTone(v)} className="text-[10px]">{t(`oc.${v}`) || v}</Badge>
                <div className="flex items-center gap-0.5">
                  {flowSteps.map((step, idx) => (
                    <div key={step} className={`w-1.5 h-1.5 rounded-full ${
                      flowIdx > idx ? 'bg-emerald-400' : flowIdx === idx ? 'bg-blue-400' : 'bg-slate-200'
                    }`} />
                  ))}
                </div>
              </div>
            )
          }},
          { title: 'SLA', key: 'sla', render: (_: any, r: any) => {
            const overdue = isOverdue(r)
            const nearOverdue = isNearOverdue(r)
            if (overdue) return <Badge tone="danger" className="text-[10px]">{t('oc.slaOverdue') || '已超时'}</Badge>
            if (nearOverdue) return <Badge tone="warning" className="text-[10px]">{t('oc.slaNearOverdue') || '即将超时'}</Badge>
            return <span className="text-xs text-slate-400">—</span>
          }},
          { title: t('oc.assignedTo') || '指派给', key: 'assignedTo', dataIndex: 'assignedTo', render: (v?: string) => <span className="text-xs text-slate-500">{v || t('oc.unassigned')}</span> },
          { title: t('common.actions') || '操作', key: 'actions', render: (_: any, r: any) => {
            const allowedTargets = ALLOWED_TRANSITIONS[r.status] || []
            return (
              <div className="flex items-center gap-1">
                {allowedTargets.length > 0 && canHandle && (
                  <div className="relative group">
                    <button className="flex items-center gap-1 text-xs px-2 py-1 rounded border border-slate-200 bg-white hover:bg-slate-50 text-slate-600">
                      <MoreHorizontal className="w-3.5 h-3.5" />
                      <ChevronDown className="w-3 h-3" />
                    </button>
                    <div className="absolute right-0 top-full mt-1 w-40 bg-white border border-slate-200 rounded-lg shadow-lg opacity-0 invisible group-hover:opacity-100 group-hover:visible transition-all z-10">
                      {allowedTargets.map(target => (
                        <button key={target} onClick={() => handleTransition(r, target)} disabled={updateStatusMut.isPending} className="w-full text-left px-3 py-2 text-xs hover:bg-slate-50 first:rounded-t-lg last:rounded-b-lg disabled:opacity-40">
                          {t('oc.transitionTo') || '流转到'} {t(`oc.${target}`) || target}
                        </button>
                      ))}
                    </div>
                  </div>
                )}
              </div>
            )
          }},
        ]}
        dataSource={tickets}
        rowKey="id"
        loading={isLoading}
        onRowClick={(r: any) => setDetailTicket(r)}
        rowClassName={(r: any) => {
          const overdue = isOverdue(r)
          const nearOverdue = isNearOverdue(r)
          return overdue ? 'bg-red-50/50' : nearOverdue ? 'bg-orange-50/50' : ''
        }}
        empty={(
          <div className="flex flex-col items-center justify-center py-12 text-slate-400">
            <Package className="w-10 h-10 mb-3 text-slate-300" />
            <p className="text-sm">{t('oc.noTickets') || '暂无售后工单'}</p>
            <p className="text-xs mt-1">{t('oc.createFirstTicketHint') || '点击"新建"创建第一个工单'}</p>
          </div>
        )}
        pagination={{ current: page, pageSize, total, onChange: setPage }}
      />

      {/* Detail Drawer */}
      <Drawer
        open={!!detailTicket}
        onClose={() => setDetailTicket(null)}
        title={detailTicket?.ticketNo || t('oc.ticketDetail') || '工单详情'}
        width="w-[720px]"
      >
        {detailTicket && (
          <div className="space-y-5">
            {/* Header info */}
            <div className="flex items-start gap-4">
              <div className="flex-1">
                <div className="flex items-center gap-2 flex-wrap mb-2">
                  <Badge tone={statusTone(detailTicket.status)}>{t(`oc.${detailTicket.status}`) || detailTicket.status}</Badge>
                  <Badge tone={detailTicket.priority === 'P0' ? 'danger' : detailTicket.priority === 'P1' ? 'warning' : 'default'}>{detailTicket.priority}</Badge>
                  <span className="text-xs text-slate-500">{t(`oc.${detailTicket.type}`) || detailTicket.type}</span>
                  {detailTicket.syncState && (
                    <Badge tone={syncTone(detailTicket.syncState)}>
                      {t(`oc.${detailTicket.syncState}`) || detailTicket.syncState}
                    </Badge>
                  )}
                </div>
                <h4 className="text-base font-semibold text-slate-800">{detailTicket.subject}</h4>
                <p className="text-xs text-slate-500 mt-1">{detailTicket.description}</p>
              </div>
            </div>

            {/* Quick actions */}
            {canHandle && (
              <div className="flex items-center gap-2 flex-wrap">
                <span className="text-xs text-slate-500 mr-1">{t('oc.quickActions') || '快捷操作'}:</span>
                {(ALLOWED_TRANSITIONS[detailTicket.status] || []).map(target => (
                  <button
                    key={target}
                    onClick={() => { handleTransition(detailTicket, target); setDetailTicket(null) }}
                    disabled={updateStatusMut.isPending}
                    className="text-xs px-2 py-1 rounded border border-slate-200 bg-white hover:bg-slate-50 text-slate-700 disabled:opacity-40"
                  >
                    {t(`oc.${target}`) || target}
                  </button>
                ))}
              </div>
            )}

            {/* Detail grid */}
            <div className="grid grid-cols-2 gap-3">
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label={t('oc.order') || '订单'} value={
                <button className="text-primary-600 hover:text-primary-800 hover:underline text-sm" onClick={() => navigate(`/oc/orders?search=${encodeURIComponent(detailTicket.orderNo)}`)}>{detailTicket.orderNo}</button>
              } />
              <DetailItem icon={<User className="w-3.5 h-3.5" />} label={t('oc.assigned') || '指派给'} value={detailTicket.assignedTo} />
              <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.createdAt') || '创建时间'} value={detailTicket.createdAt ? detailTicket.createdAt.replace('T', ' ').substring(0, 19) : undefined} />
              <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.updatedAt') || '更新时间'} value={detailTicket.updatedAt ? detailTicket.updatedAt.replace('T', ' ').substring(0, 19) : undefined} />
              <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label={t('oc.returnReason') || '退货原因'} value={detailTicket.returnReason} />
              <DetailItem icon={<ShieldAlert className="w-3.5 h-3.5" />} label={t('oc.refundStatus') || '退款状态'} value={detailTicket.refundStatus} />
            </div>

            {/* Sync diffs */}
            {detailTicket.syncDiffs && detailTicket.syncDiffs.length > 0 && (
              <div>
                <p className="text-sm font-semibold text-slate-800 mb-2">{t('oc.syncDiffs') || '同步差异'} <span className="text-xs font-normal text-slate-400 ml-1">{t('oc.diffFieldCount', { count: detailTicket.syncDiffs.length }) || `${detailTicket.syncDiffs.length} 个字段存在差异`}</span></p>
                <div className="space-y-2">
                  {detailTicket.syncDiffs.map((diff: any, idx: number) => (
                    <div key={idx} className={`border rounded-lg p-3 ${diff.severity === 'HIGH' ? 'border-red-200 bg-red-50/30' : diff.severity === 'MEDIUM' ? 'border-amber-200 bg-amber-50/30' : 'border-slate-200 bg-slate-50/30'}`}>
                      <div className="flex items-center justify-between mb-2">
                        <span className="text-xs font-semibold text-slate-700 px-1.5 py-0.5 bg-white border border-slate-200 rounded">{diff.field}</span>
                        <Badge tone={diff.severity === 'HIGH' ? 'danger' : diff.severity === 'MEDIUM' ? 'warning' : 'default'} className="text-[10px]">{t(`oc.${diff.severity}`) || diff.severity}</Badge>
                      </div>
                      <div className="grid grid-cols-2 gap-2 text-xs">
                        <div className="p-2 rounded bg-white border border-slate-100">
                          <div className="text-[10px] text-slate-400 mb-1">{t('oc.crmValue') || 'CRM 值'}</div>
                          <div className="text-slate-600 line-through decoration-red-400">{diff.crmValue || '—'}</div>
                        </div>
                        <div className="p-2 rounded bg-white border border-slate-100">
                          <div className="text-[10px] text-slate-400 mb-1">{t('oc.ceValue') || 'CE 值'}</div>
                          <div className="text-emerald-700 font-medium">{diff.ceValue || '—'}</div>
                        </div>
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            )}

            {/* Sync state explanation */}
            {detailTicket.syncState === 'DIFF' && (!detailTicket.syncDiffs || detailTicket.syncDiffs.length === 0) && (
              <div className="p-3 rounded-lg bg-amber-50 border border-amber-200 text-xs text-amber-700">
                <p className="font-semibold mb-1">{t('oc.diffDetected') || '发现差异'}</p>
                <p>{t('oc.diffNoDetail') || '该工单同步状态标记为差异，但具体差异字段尚未记录。建议检查适配器日志或手动核对 CRM 与 CE 数据。'}</p>
              </div>
            )}

            {/* Customer 360° Card */}
            <Customer360Card ticketId={detailTicket.id} />

            {/* Comments */}
            <div className="border border-slate-200 rounded-lg p-3">
              <p className="text-sm font-semibold text-slate-800 mb-2">{t('oc.comments') || '评论/备注'} <span className="text-xs font-normal text-slate-400">({comments.length})</span></p>
              <div className="space-y-2 max-h-48 overflow-y-auto mb-3">
                {comments.length === 0 && (
                  <p className="text-xs text-slate-400">{t('oc.noComments') || '暂无评论，添加第一条备注。'}</p>
                )}
                {comments.map((c: any) => (
                  <div key={c.id} className="bg-slate-50 rounded p-2 text-xs">
                    <div className="flex items-center gap-2 mb-1">
                      <span className="font-medium text-slate-700">{c.author || '—'}</span>
                      <span className="text-slate-400">{c.createdAt ? c.createdAt.replace('T', ' ').substring(0, 19) : ''}</span>
                    </div>
                    <div className="text-slate-600">{c.content}</div>
                  </div>
                ))}
              </div>
              {canHandle && (
                <div className="flex items-center gap-2">
                  <input
                    type="text"
                    value={commentText}
                    onChange={e => setCommentText(e.target.value)}
                    onKeyDown={e => { if (e.key === 'Enter' && commentText.trim()) { addCommentMut.mutate({ id: detailTicket.id, content: commentText.trim() }) } }}
                    placeholder={t('oc.commentPlaceholder') || '输入评论...'}
                    className="flex-1 text-sm border border-slate-200 rounded-md px-3 py-1.5 bg-white dark:bg-slate-800 dark:border-slate-700"
                  />
                  <Button
                    size="sm"
                    disabled={!commentText.trim() || addCommentMut.isPending}
                    onClick={() => addCommentMut.mutate({ id: detailTicket.id, content: commentText.trim() })}
                  >
                    {t('common.send') || '发送'}
                  </Button>
                </div>
              )}
            </div>

            {/* Linked Documents */}
            {canHandle && (
              <div className="border border-slate-200 rounded-lg p-3">
                <p className="text-sm font-semibold text-slate-800 mb-2">{t('oc.linkedDocuments') || '关联单据'}</p>
                <div className="flex items-center gap-2 flex-wrap">
                  <button
                    onClick={() => setLinkedDocConfirm({ open: true, type: 'RETURN' })}
                    disabled={createLinkedDocMut.isPending}
                    className="text-xs px-3 py-1.5 rounded border border-slate-200 bg-white hover:bg-slate-50 text-slate-700 disabled:opacity-40"
                  >
                    {t('oc.createReturn') || '创建退货单'}
                  </button>
                  <button
                    onClick={() => setLinkedDocConfirm({ open: true, type: 'EXCHANGE' })}
                    disabled={createLinkedDocMut.isPending}
                    className="text-xs px-3 py-1.5 rounded border border-slate-200 bg-white hover:bg-slate-50 text-slate-700 disabled:opacity-40"
                  >
                    {t('oc.createExchange') || '创建换货单'}
                  </button>
                </div>
              </div>
            )}
          </div>
        )}
      </Drawer>

      {/* Linked doc confirm modal */}
      {linkedDocConfirm?.open && detailTicket && (
        <Modal
          open={true}
          onClose={() => setLinkedDocConfirm(null)}
          title={linkedDocConfirm.type === 'RETURN' ? (t('oc.confirmCreateReturn') || '确认创建退货单') : (t('oc.confirmCreateExchange') || '确认创建换货单')}
          size="sm"
        >
          <div className="space-y-3">
            <p className="text-sm text-slate-600">
              {t('oc.linkedDocConfirmDesc', { orderNo: detailTicket.orderNo, type: linkedDocConfirm.type === 'RETURN' ? (t('oc.returnDoc') || '退货单') : (t('oc.exchangeDoc') || '换货单') }) || `将为订单 ${detailTicket.orderNo} 创建${linkedDocConfirm.type === 'RETURN' ? '退货单' : '换货单'}。`}
            </p>
            <div className="p-2 rounded bg-amber-50 border border-amber-100 text-xs text-amber-700">
              {t('oc.linkedDocSagaWarning') || '创建后将触发退换货 Saga 流程，请确认。'}
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <Button size="sm" variant="ghost" onClick={() => setLinkedDocConfirm(null)}>{t('common.cancel')}</Button>
              <Button size="sm" onClick={() => {
                createLinkedDocMut.mutate({
                  orderNo: detailTicket.orderNo,
                  orderId: detailTicket.id,
                  customerId: detailTicket.customerId,
                  returnType: linkedDocConfirm.type,
                  reason: detailTicket.subject || `售后创建${linkedDocConfirm.type === 'RETURN' ? '退货单' : '换货单'}`,
                })
                setLinkedDocConfirm(null)
              }}>{t('common.confirm')}</Button>
            </div>
          </div>
        </Modal>
      )}

      {/* Batch assign modal */}
      <Modal
        open={batchActionOpen}
        onClose={() => setBatchActionOpen(false)}
        title={t('oc.batchAssign') || '批量指派'}
        size="sm"
      >
        <div className="space-y-3">
          <p className="text-xs text-slate-500">{t('oc.batchAssignDesc', { count: selectedIds.size }) || `将 ${selectedIds.size} 个工单指派给:`}</p>
          <Input
            placeholder={t('oc.assigneePlaceholder') || '输入客服姓名...'}
            onChange={e => {
              const val = e.target.value.trim()
              if (val) {
                assignMut.mutate({ ids: Array.from(selectedIds), assignedTo: val })
                setBatchActionOpen(false)
              }
            }}
          />
        </div>
      </Modal>

      {/* Create ticket modal */}
      <Modal
        open={createOpen}
        onClose={() => { setCreateOpen(false); setCreateErrors({}) }}
        title={t('oc.createTicket') || '创建售后工单'}
        size="md"
      >
        <form
          onSubmit={(e) => {
            e.preventDefault()
            const fd = new FormData(e.currentTarget)
            const orderNo = fd.get('orderNo') as string
            const customerId = fd.get('customerId') as string
            const subject = fd.get('subject') as string
            const errors: Record<string, string> = {}
            if (!orderNo || !orderNo.trim()) errors.orderNo = t('oc.orderNoRequired') || '订单号必填'
            if (!customerId || !customerId.trim()) errors.customerId = t('oc.customerIdRequired') || '客户ID必填'
            if (!subject || !subject.trim()) errors.subject = t('oc.subjectRequired') || '主题必填'
            if (subject && subject.length > 100) errors.subject = t('oc.subjectTooLong') || '主题最多100字符'
            if (Object.keys(errors).length > 0) {
              setCreateErrors(errors)
              return
            }
            setCreateErrors({})
            createTicketMut.mutate({
              orderNo: orderNo.trim(),
              customerId: customerId.trim(),
              type: fd.get('type') as string,
              priority: fd.get('priority') as string,
              subject: subject.trim(),
              description: fd.get('description') as string,
              assignedTo: fd.get('assignedTo') as string,
              status: 'Open',
            })
          }}
          className="space-y-4"
        >
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="text-sm text-slate-600 block mb-1">{t('oc.orderNo') || '订单号'} *</label>
              <Input name="orderNo" required onChange={() => setCreateErrors(prev => ({ ...prev, orderNo: '' }))} />
              {createErrors.orderNo && <p className="text-xs text-red-500 mt-1">{createErrors.orderNo}</p>}
            </div>
            <div>
              <label className="text-sm text-slate-600 block mb-1">{t('oc.customerId') || '客户ID'} *</label>
              <Input name="customerId" required onChange={() => setCreateErrors(prev => ({ ...prev, customerId: '' }))} />
              {createErrors.customerId && <p className="text-xs text-red-500 mt-1">{createErrors.customerId}</p>}
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="text-sm text-slate-600 block mb-1">{t('oc.type') || '类型'}</label>
              <select name="type" defaultValue="RETURN" className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 bg-white">
                <option value="RETURN">{t('oc.return') || '退货'}</option>
                <option value="EXCHANGE">{t('oc.exchange') || '换货'}</option>
                <option value="REFUND">{t('oc.refund') || '退款'}</option>
                <option value="COMPLAINT">{t('oc.complaint') || '投诉'}</option>
              </select>
            </div>
            <div>
              <label className="text-sm text-slate-600 block mb-1">{t('oc.priority') || '优先级'}</label>
              <select name="priority" defaultValue="P2" className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 bg-white">
                <option value="P0">P0 - {t('oc.urgent') || '紧急'}</option>
                <option value="P1">P1 - {t('oc.high') || '高'}</option>
                <option value="P2">P2 - {t('oc.normal') || '普通'}</option>
              </select>
            </div>
          </div>
          <div>
            <label className="text-sm text-slate-600 block mb-1">{t('oc.subject') || '主题'} *</label>
            <Input name="subject" required maxLength={100} onChange={() => setCreateErrors(prev => ({ ...prev, subject: '' }))} />
            {createErrors.subject && <p className="text-xs text-red-500 mt-1">{createErrors.subject}</p>}
          </div>
          <div>
            <label className="text-sm text-slate-600 block mb-1">{t('oc.description') || '描述'}</label>
            <textarea name="description" rows={3} className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700" />
          </div>
          <div>
            <label className="text-sm text-slate-600 block mb-1">{t('oc.assignedTo') || '指派给'}</label>
            <Input name="assignedTo" placeholder={t('oc.assigneePlaceholder') || '输入客服姓名...'} />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="ghost" onClick={() => { setCreateOpen(false); setCreateErrors({}) }}>{t('common.cancel')}</Button>
            <Button type="submit" disabled={createTicketMut.isPending}>{t('common.save')}</Button>
          </div>
        </form>
      </Modal>
    </div>
  )
}

function ReturnRefundTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [page, setPage] = useState(1)
  const [statusFilter, setStatusFilter] = useState('')
  const [modalOpen, setModalOpen] = useState(false)
  const [inspectModalOpen, setInspectModalOpen] = useState(false)
  const [inspectTarget, setInspectTarget] = useState<any>(null)
  const pageSize = 10

  const { data: summaryData } = useQuery({ queryKey: ['returnSummary'], queryFn: () => returnApi.summary() })
  const { data: returnData, isLoading } = useQuery({
    queryKey: ['returns', page, statusFilter],
    queryFn: () => returnApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined }),
  })

  const createMut = useMutation({ mutationFn: (body: any) => returnApi.create(body), onSuccess: () => { qc.invalidateQueries({ queryKey: ['returns'] }); qc.invalidateQueries({ queryKey: ['returnSummary'] }); toast.success(t('common.createSuccess')); setModalOpen(false) } })
  const approveMut = useMutation({ mutationFn: (id: number) => returnApi.approve(id), onSuccess: () => { qc.invalidateQueries({ queryKey: ['returns'] }); qc.invalidateQueries({ queryKey: ['returnSummary'] }); toast.success(t('oc.returnApproved')) } })
  const receiveMut = useMutation({ mutationFn: (id: number) => returnApi.receive(id), onSuccess: () => { qc.invalidateQueries({ queryKey: ['returns'] }); qc.invalidateQueries({ queryKey: ['returnSummary'] }); toast.success(t('oc.returnReceived')) } })
  const inspectMut = useMutation({ mutationFn: ({ id, result }: { id: number; result: string }) => returnApi.inspect(id, { result }), onSuccess: () => { qc.invalidateQueries({ queryKey: ['returns'] }); qc.invalidateQueries({ queryKey: ['returnSummary'] }); toast.success(t('oc.returnInspected') || '质检完成'); setInspectModalOpen(false) } })
  const refundMut = useMutation({ mutationFn: (id: number) => returnApi.refund(id), onSuccess: () => { qc.invalidateQueries({ queryKey: ['returns'] }); qc.invalidateQueries({ queryKey: ['returnSummary'] }); toast.success(t('oc.returnRefunded')) } })
  const closeMut = useMutation({ mutationFn: (id: number) => returnApi.close(id), onSuccess: () => { qc.invalidateQueries({ queryKey: ['returns'] }); qc.invalidateQueries({ queryKey: ['returnSummary'] }); toast.success(t('oc.returnClosed')) } })

  const handleSave = (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const fd = new FormData(e.currentTarget)
    const body: any = {
      orderNo: fd.get('orderNo') as string,
      orderId: Number(fd.get('orderId')),
      customerId: fd.get('customerId') as string,
      returnType: fd.get('returnType') as string,
      reason: fd.get('reason') as string,
      refundAmount: fd.get('refundAmount') ? Number(fd.get('refundAmount')) : null,
    }
    createMut.mutate(body)
  }

  const returns = returnData?.data || []
  const total = returnData?.total || 0
  const summary = summaryData?.data || {}

  const statusTone = (s: string) => {
    switch (s) {
      case 'REFUNDED': return 'success'
      case 'CLOSED': return 'success'
      case 'APPROVED': return 'info'
      case 'PICKUP_SCHEDULED': return 'warning'
      case 'RECEIVED': return 'info'
      case 'INSPECTED': return 'info'
      case 'PENDING': return 'warning'
      default: return 'default'
    }
  }

  const flowSteps = ['PENDING', 'APPROVED', 'PICKUP_SCHEDULED', 'RECEIVED', 'INSPECTED', 'REFUNDED', 'CLOSED']
    const flowStepLabel = (s: string) => {
      const map: Record<string, string> = {
        PENDING: t('oc.pending') || '待处理',
        APPROVED: t('oc.approved') || '已审批',
        PICKUP_SCHEDULED: t('oc.pickupScheduled') || '已预约取件',
        RECEIVED: t('oc.received') || '已收货',
        INSPECTED: t('oc.inspected') || '已质检',
        REFUNDED: t('oc.refunded') || '已退款',
        CLOSED: t('oc.closed') || '已关闭',
      }
      return map[s] || s
    }

  const renderActions = (r: any) => {
    const btns: React.ReactNode[] = []
    if (r.status === 'PENDING') btns.push(<Button key="approve" size="sm" variant="secondary" onClick={() => approveMut.mutate(r.id)} disabled={approveMut.isPending}>{t('oc.approve')}</Button>)
    if (r.status === 'APPROVED') btns.push(<Button key="receive" size="sm" variant="secondary" onClick={() => receiveMut.mutate(r.id)} disabled={receiveMut.isPending}>{t('oc.receive')}</Button>)
    if (r.status === 'RECEIVED') btns.push(<Button key="inspect" size="sm" variant="secondary" onClick={() => { setInspectTarget(r); setInspectModalOpen(true) }}>{t('oc.inspect')}</Button>)
    if (r.status === 'INSPECTED') btns.push(<Button key="refund" size="sm" variant="secondary" onClick={() => refundMut.mutate(r.id)} disabled={refundMut.isPending}>{t('oc.refund')}</Button>)
    if (r.status === 'REFUNDED') btns.push(<Button key="close" size="sm" variant="ghost" onClick={() => closeMut.mutate(r.id)} disabled={closeMut.isPending}>{t('oc.close')}</Button>)
    return <div className="flex items-center gap-1 flex-wrap">{btns}</div>
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-2 sm:grid-cols-4 md:grid-cols-7 gap-3">
        <Card className="p-3"><div className="text-xl font-bold text-slate-800">{summary.pending || 0}</div><div className="text-[10px] text-slate-500">{t('oc.pending')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-blue-700">{summary.approved || 0}</div><div className="text-[10px] text-slate-500">{t('oc.approved')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-amber-700">{summary.pickupScheduled || 0}</div><div className="text-[10px] text-slate-500">{t('oc.pickupScheduled')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-indigo-700">{summary.received || 0}</div><div className="text-[10px] text-slate-500">{t('oc.received')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-purple-700">{summary.inspected || 0}</div><div className="text-[10px] text-slate-500">{t('oc.inspected')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-emerald-700">{summary.refunded || 0}</div><div className="text-[10px] text-slate-500">{t('oc.refunded')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-slate-600">{summary.closed || 0}</div><div className="text-[10px] text-slate-500">{t('oc.closed')}</div></Card>
      </div>

      <div className="flex items-center gap-3">
        <select value={statusFilter} onChange={e => { setStatusFilter(e.target.value); setPage(1) }} className="text-sm border border-slate-200 rounded-md px-3 py-2 bg-white dark:bg-slate-800 dark:border-slate-700">
          <option value="">{t('oc.allStatus')}</option>
          {flowSteps.map(s => <option key={s} value={s}>{flowStepLabel(s)}</option>)}
        </select>
        <Button size="sm" onClick={() => setModalOpen(true)}>{t('common.add')}</Button>
      </div>

      <DataTable
        columns={[
          { title: t('oc.returnNo'), key: 'returnNo', dataIndex: 'returnNo', render: (v: string) => <span className="font-mono text-xs">{v}</span> },
          { title: t('oc.orderNo'), key: 'orderNo', dataIndex: 'orderNo', render: (v: string) => <span className="text-xs">{v}</span> },
          { title: t('oc.returnType'), key: 'returnType', dataIndex: 'returnType', render: (v: string) => <Badge tone="info" className="text-xs">{v === 'RETURN' ? t('oc.return') || '退货' : v === 'EXCHANGE' ? t('oc.exchange') || '换货' : v}</Badge> },
          { title: t('oc.status'), key: 'status', dataIndex: 'status', render: (v: string) => <Badge tone={statusTone(v)} className="text-xs">{flowStepLabel(v)}</Badge> },
          { title: t('oc.reason'), key: 'reason', dataIndex: 'reason', render: (v: string) => <span className="text-xs text-slate-600 max-w-[120px] truncate">{v}</span> },
          { title: t('oc.refundAmount'), key: 'refundAmount', dataIndex: 'refundAmount', render: (v: number) => <span className="text-xs font-medium">{v != null ? `¥${v}` : '—'}</span> },
          { title: t('oc.refundStatus'), key: 'refundStatus', dataIndex: 'refundStatus', render: (v: string) => v ? <Badge tone={v === 'SUCCESS' ? 'success' : 'warning'} className="text-xs">{v === 'SUCCESS' ? t('oc.success') || '成功' : v}</Badge> : '—' },
          { title: t('common.actions'), key: 'actions', render: (_: any, r: any) => renderActions(r) },
        ]}
        dataSource={returns}
        rowKey="id"
        loading={isLoading}
        pagination={{ current: page, pageSize, total, onChange: setPage }}
      />

      <Modal open={modalOpen} onClose={() => setModalOpen(false)} title={t('common.add') + ' ' + t('menu.returnRefundMgmt')}>
        <form onSubmit={handleSave} className="space-y-4 w-[400px]">
          <div>
            <label className="text-sm text-slate-600 block mb-1">{t('oc.orderNo')}</label>
            <Input name="orderNo" required />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="text-sm text-slate-600 block mb-1">{t('oc.orderId') || '订单ID'}</label>
              <Input name="orderId" type="number" required />
            </div>
            <div>
              <label className="text-sm text-slate-600 block mb-1">{t('oc.customerId') || '客户ID'}</label>
              <Input name="customerId" required />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="text-sm text-slate-600 block mb-1">{t('oc.returnType') || '退货类型'}</label>
              <select name="returnType" defaultValue="RETURN" className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 bg-white">
                <option value="RETURN">{t('oc.return') || '退货'}</option>
                <option value="EXCHANGE">{t('oc.exchange') || '换货'}</option>
              </select>
            </div>
            <div>
              <label className="text-sm text-slate-600 block mb-1">{t('oc.refundAmount')}</label>
              <Input name="refundAmount" type="number" step="0.01" />
            </div>
          </div>
          <div>
            <label className="text-sm text-slate-600 block mb-1">{t('oc.reason')}</label>
            <Input name="reason" required />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="ghost" onClick={() => setModalOpen(false)}>{t('common.cancel')}</Button>
            <Button type="submit" disabled={createMut.isPending}>{t('common.save')}</Button>
          </div>
        </form>
      </Modal>

      {/* Inspect modal */}
      <Modal
        open={inspectModalOpen}
        onClose={() => setInspectModalOpen(false)}
        title={t('oc.inspectTitle') || '质检确认'}
        size="sm"
      >
        <div className="space-y-4 w-[400px]">
          <p className="text-sm text-slate-600">
            {t('oc.inspectDesc') || '请确认退货商品质检结果:'}
            <span className="font-mono text-xs block mt-1">{inspectTarget?.returnNo}</span>
          </p>
          <div className="space-y-2">
            <Button
              size="sm"
              className="w-full justify-center"
              onClick={() => inspectMut.mutate({ id: inspectTarget?.id, result: 'PASS' })}
              disabled={inspectMut.isPending}
            >
              {t('oc.inspectPass') || '质检通过'}
            </Button>
            <Button
              size="sm"
              variant="secondary"
              className="w-full justify-center"
              onClick={() => inspectMut.mutate({ id: inspectTarget?.id, result: 'PARTIAL' })}
              disabled={inspectMut.isPending}
            >
              {t('oc.inspectPartial') || '部分通过'}
            </Button>
            <Button
              size="sm"
              variant="ghost"
              className="w-full justify-center"
              onClick={() => inspectMut.mutate({ id: inspectTarget?.id, result: 'REJECT' })}
              disabled={inspectMut.isPending}
            >
              {t('oc.inspectReject') || '质检不通过'}
            </Button>
          </div>
        </div>
      </Modal>
    </div>
  )
}

function AfterSalesDomainTab() {
  const { t } = useTranslation()
  const [subTab, setSubTab] = useState<'tickets' | 'returns'>('tickets')
  return (
    <div className="space-y-4">
      <div className="flex border-b border-slate-200">
        {[
          { key: 'tickets', label: t('oc.tabAfterSalesTickets') || '售后工单' },
          { key: 'returns', label: t('oc.tabReturnRefund') || '退换货' },
        ].map(tab => (
          <button
            key={tab.key}
            onClick={() => setSubTab(tab.key as any)}
            className={`px-4 py-2 text-sm font-medium border-b-2 transition-colors ${
              subTab === tab.key ? 'border-primary-500 text-primary-700' : 'border-transparent text-slate-500 hover:text-slate-700'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>
      {subTab === 'tickets' && <AfterSalesTab />}
      {subTab === 'returns' && <ReturnRefundTab />}
    </div>
  )
}

function StoreTab() {
  const { t } = useTranslation()
  void t
  const [page, setPage] = useState(1)
  const pageSize = 10
  const { data, isLoading } = useQuery({ queryKey: ['stores', page, pageSize], queryFn: () => storeApi.list({ page: page - 1, size: pageSize }) })
  const stores = data?.data || []
  const total = data?.total || 0

  const stats = {
    total: total,
    active: stores.filter((s: any) => s.active).length,
    inactive: stores.filter((s: any) => !s.active).length,
    pickup: stores.filter((s: any) => s.pickup).length,
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card className="p-0"><div className="text-xl font-bold text-slate-800">{stats.total}</div><div className="text-xs text-slate-500">{t('oc.totalStores')}</div></Card>
        <Card className="p-0 border-l-4 border-l-emerald-400"><div className="text-xl font-bold text-emerald-700">{stats.active}</div><div className="text-xs text-slate-500">{t('oc.active')}</div></Card>
        <Card className="p-0 border-l-4 border-l-slate-400"><div className="text-xl font-bold text-slate-700">{stats.inactive}</div><div className="text-xs text-slate-500">{t('oc.inactive')}</div></Card>
        <Card className="p-0 border-l-4 border-l-blue-400"><div className="text-xl font-bold text-blue-700">{stats.pickup}</div><div className="text-xs text-slate-500">{t('oc.pickupEnabled')}</div></Card>
      </div>

      {isLoading ? (
        <div className="flex items-center justify-center py-8"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
      ) : (
        <div className="space-y-3">
          {stores.map((s: any) => (
            <div key={s.id} className="flex items-center gap-4 p-3 border border-slate-200 rounded-lg hover:bg-slate-50">
              <div className="flex-1 min-w-0">
                <div className="flex items-center gap-2">
                  <span className="font-medium text-sm">{s.boutiqueCode}</span>
                  <Badge tone={s.active ? 'success' : 'danger'}>{s.active ? t('oc.active') : t('oc.inactive')}</Badge>
                  <span className="text-xs text-slate-400">{s.name}</span>
                </div>
                <div className="text-xs text-slate-500 mt-1">
                  {s.city}, {s.country} · {t('oc.leadTime')}: {s.leadTime}d · {t('oc.pickup')}: {s.pickup ? t('common.yes') : t('common.no')} · {t('oc.bsaod')}: {s.bsaod ? t('common.yes') : t('common.no')}
                </div>
              </div>
              <div className="text-xs">
                <span className={`px-2 py-0.5 rounded ${s.active ? 'bg-emerald-100 text-emerald-700' : 'bg-slate-100 text-slate-500'}`}>
                  {s.active ? t('oc.sapSynced') : t('oc.sapPending')}
                </span>
              </div>
            </div>
          ))}
          {stores.length === 0 && (
            <div className="flex flex-col items-center justify-center py-12 text-slate-400">
              <span className="text-sm">{t('common.noData')}</span>
            </div>
          )}
        </div>
      )}
      <Pagination current={page} pageSize={pageSize} total={total} onChange={setPage} />
    </div>
  )
}

function ReservationTab() {
  const { t } = useTranslation()
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({ queryKey: ['reservations', page, size], queryFn: () => reservationApi.list({ page, size }) })
  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('oc.reservationNo'), dataIndex: 'reservationNo', key: 'reservationNo' },
    { title: t('oc.sku'), dataIndex: 'sku', key: 'sku' },
    { title: t('oc.warehouse'), dataIndex: 'warehouseCode', key: 'warehouseCode' },
    { title: t('oc.qty'), dataIndex: 'qty', key: 'qty' },
    { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
    { title: t('oc.status'), dataIndex: 'status', key: 'status', render: (s: string) => {
      const statusMap: Record<string, string> = { RESERVED: t('oc.reserved') || '预留', RELEASED: t('oc.released') || '已释放', CONFIRMED: t('oc.confirmed') || '已确认' }
      return <Badge tone={s === 'RESERVED' ? 'info' : s === 'RELEASED' ? 'success' : 'warning'}>{statusMap[s] || s}</Badge>
    } },
    { title: t('oc.expires'), dataIndex: 'expiredAt', key: 'expiredAt', render: (v?: string) => v ? new Date(v).toLocaleString('zh-CN', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' }) : '—' },
  ]
  return (
    <div className="space-y-4">
      <DataTable columns={columns} dataSource={data?.data || []} rowKey="id" loading={isLoading} pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }} />
    </div>
  )
}

function PaymentTab() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const qc = useQueryClient()
  void t; void qc // orchestration perspective
  const [statusFilter, setStatusFilter] = useState('')
  const [detailPayment, setDetailPayment] = useState<any>(null)
  const [createModal, setCreateModal] = useState(false)
  const [newPay, setNewPay] = useState({ orderNo: '', amount: 0, currency: 'CNY', paymentMethod: 'ALIPAY' })
  const [page, setPage] = useState(1)
  const pageSize = 10
  const { data, isLoading } = useQuery({ queryKey: ['payments', statusFilter], queryFn: () => paymentApi.list({ status: statusFilter || undefined, size: 100 }) })
  const { data: txnData } = useQuery({ queryKey: ['payment-transactions'], queryFn: () => api.get('/admin/api/v1/payments/transactions') })

  const createPayMut = useMutation({
    mutationFn: paymentApi.create,
    onSuccess: () => { toast.success('createSuccess'); qc.invalidateQueries({ queryKey: ['payments'] }); setCreateModal(false); },
    onError: () => toast.error('createError'),
  })
  const initiateMut = useMutation({
    mutationFn: ({ id, provider }: { id: number; provider: string }) => paymentApi.initiate(id, provider),
    onSuccess: () => { toast.success('initiateSuccess'); qc.invalidateQueries({ queryKey: ['payments'] }); },
    onError: () => toast.error('initiateError'),
  })
  const refundMut = useMutation({
    mutationFn: ({ id, amount, reason }: { id: number; amount: number; reason: string }) => paymentApi.refund(id, amount, reason),
    onSuccess: () => { toast.success('refundSuccess'); qc.invalidateQueries({ queryKey: ['payments'] }); },
    onError: () => toast.error('refundError'),
  })
  const markPaidMut = useMutation({
    mutationFn: (id: number) => paymentApi.markPaid(id),
    onSuccess: () => { toast.success('markPaidSuccess'); qc.invalidateQueries({ queryKey: ['payments'] }); },
    onError: () => toast.error('markPaidError'),
  })

  const payments = data?.data || []
  const txns = txnData?.data || []

  // Channel orchestration stats
  const channelStats = [
    { channel: 'pay-alipay', label: t('oc.alipay'), count: payments.filter((p: any) => p.paymentMethod?.toLowerCase().includes('alipay')).length, successRate: 92 },
    { channel: 'pay-wechat', label: t('oc.wechatPay'), count: payments.filter((p: any) => p.paymentMethod?.toLowerCase().includes('wechat')).length, successRate: 88 },
    { channel: 'pay-unionpay', label: t('oc.unionPay'), count: payments.filter((p: any) => p.paymentMethod?.toLowerCase().includes('unionpay')).length, successRate: 95 },
  ]

  const statusStats = {
    total: data?.total || payments.length,
    success: payments.filter((p: any) => p.status === 'SUCCESS').length,
    pending: payments.filter((p: any) => p.status === 'PENDING').length,
    paying: payments.filter((p: any) => p.status === 'PAYING').length,
    failed: payments.filter((p: any) => p.status === 'FAILED').length,
    refunded: payments.filter((p: any) => p.status === 'REFUNDED').length,
  }

  const paymentBadge = (s: string) => {
    const map: Record<string, any> = {
      SUCCESS: { tone: 'success', label: t('oc.statusSuccess') },
      PENDING: { tone: 'info', label: t('oc.statusPending') },
      PAYING: { tone: 'warning', label: t('oc.statusPaying') },
      FAILED: { tone: 'danger', label: t('oc.statusFailed') },
      REFUNDED: { tone: 'default', label: t('oc.statusRefunded') },
    }
    const cfg = map[s] || { tone: 'default', label: s }
    return <Badge tone={cfg.tone}>{cfg.label}</Badge>
  }

  return (
    <div className="space-y-6">
      {/* Orchestration stats */}
      <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-6 gap-4">
        <Card className="p-0"><div className="text-xl font-bold text-slate-800">{statusStats.total}</div><div className="text-xs text-slate-500">{t('oc.totalTransactions')}</div></Card>
        <Card className="p-0 border-l-4 border-l-emerald-400"><div className="text-xl font-bold text-emerald-700">{statusStats.success}</div><div className="text-xs text-slate-500">{t('oc.success')}</div></Card>
        <Card className="p-0 border-l-4 border-l-blue-400"><div className="text-xl font-bold text-blue-700">{statusStats.paying}</div><div className="text-xs text-slate-500">{t('oc.inProgress')}</div></Card>
        <Card className="p-0 border-l-4 border-l-amber-400"><div className="text-xl font-bold text-amber-700">{statusStats.pending}</div><div className="text-xs text-slate-500">{t('oc.pending')}</div></Card>
        <Card className="p-0 border-l-4 border-l-red-400"><div className="text-xl font-bold text-red-700">{statusStats.failed}</div><div className="text-xs text-slate-500">{t('oc.failed')}</div></Card>
        <Card className="p-0 border-l-4 border-l-slate-400"><div className="text-xl font-bold text-slate-700">{statusStats.refunded}</div><div className="text-xs text-slate-500">{t('oc.refunded')}</div></Card>
      </div>

      {/* Channel distribution */}
      <div className="space-y-4">
        <h3 className="text-sm font-semibold text-slate-700">{t('oc.channelDistribution')}</h3>
        <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-3 gap-4">
          {channelStats.map(ch => (
            <div key={ch.channel} className="border border-slate-200 rounded-lg p-4">
              <div className="flex items-center justify-between mb-2">
                <span className="font-medium text-sm">{ch.label}</span>
                <Badge tone={ch.successRate >= 90 ? 'success' : 'warning'}>{ch.successRate}% {t('oc.successRate')}</Badge>
              </div>
              <div className="text-xl font-bold text-slate-800">{ch.count}</div>
              <div className="text-xs text-slate-500">{t('oc.transactions')}</div>
              <div className="mt-2 w-full bg-slate-100 rounded-full h-2">
                <div className="bg-emerald-400 h-2 rounded-full" style={{ width: `${ch.successRate}%` }} />
              </div>
            </div>
          ))}
        </div>
      </div>

      {/* Payment transactions with orchestration view */}
      <div className="space-y-4">
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-semibold text-slate-700">{t('oc.paymentOrchestrationFlow')}</h3>
          <div className="flex items-center gap-2">
            <Button size="sm" onClick={() => setCreateModal(true)}>+ {t('oc.createPayment')}</Button>
            <select value={statusFilter} onChange={e => { setStatusFilter(e.target.value); setPage(1) }} className="text-sm border border-slate-200 rounded-md px-3 py-1.5">
              <option value="">{t('oc.allStatus')}</option>
              <option value="SUCCESS">{t('oc.statusSuccess')}</option>
              <option value="PENDING">{t('oc.statusPending')}</option>
              <option value="PAYING">{t('oc.statusPaying')}</option>
              <option value="FAILED">{t('oc.statusFailed')}</option>
              <option value="REFUNDED">{t('oc.statusRefunded')}</option>
            </select>
          </div>
        </div>
        {isLoading ? (
          <div className="flex items-center justify-center py-8"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
        ) : (
          <div className="space-y-3">
            {payments.slice((page - 1) * pageSize, page * pageSize).map((p: any) => (
              <div key={p.id} className="flex items-center gap-4 p-3 border border-slate-200 rounded-lg hover:bg-slate-50">
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-medium text-sm">{p.paymentNo}</span>
                    {paymentBadge(p.status)}
                    <button
                      className="text-xs text-primary-600 hover:text-primary-700 hover:underline"
                      onClick={(e) => { e.stopPropagation(); navigate(`/oc/orders?search=${p.orderNo}`) }}
                    >
                      {p.orderNo}
                    </button>
                  </div>
                  <div className="text-xs text-slate-500 mt-1">
                    {t('oc.amount')}: <span className="font-medium">{p.amount} {p.currency}</span>
                    {p.paymentMethod && <> · {t('oc.channel')}: <span className="font-medium">{p.paymentMethod}</span></>}
                  </div>
                </div>
                {/* Orchestration steps mini-flow */}
                <div className="flex items-center gap-1 text-xs">
                  {['CREATE', 'INITIATE', 'CALLBACK'].map((step, idx) => {
                    const isDone = p.status === 'SUCCESS' || p.status === 'REFUNDED' || (p.status === 'PAYING' && idx < 2) || (p.status === 'FAILED' && idx < 2)
                    const isCurrent = p.status === 'PAYING' && idx === 2
                    const isFailed = p.status === 'FAILED' && idx === 2
                    return (
                      <div key={step} className="flex items-center gap-1">
                        <span className={`px-2 py-0.5 rounded ${isFailed ? 'bg-red-100 text-red-700' : isCurrent ? 'bg-blue-100 text-blue-700 ring-1 ring-blue-300' : isDone ? 'bg-emerald-100 text-emerald-700' : 'bg-slate-100 text-slate-400'}`}>
                          {step}
                        </span>
                        {idx < 2 && <ArrowRight className="w-3 h-3 text-slate-300" />}
                      </div>
                    )
                  })}
                </div>
                <div className="flex items-center gap-1">
                  {p.status === 'CREATED' && (
                    <Button size="sm" variant="ghost" aria-label={t('oc.initiate')} onClick={() => {
                      const method = (p.paymentMethod || 'ALIPAY').toLowerCase()
                      const provider = method === 'wechat_pay' || method === 'wechatpay' ? 'wechat-pay' : method === 'unionpay' ? 'unionpay' : 'alipay'
                      initiateMut.mutate({ id: p.id, provider })
                    }} disabled={initiateMut.isPending}>
                      <ArrowRight className="w-3.5 h-3.5" />
                    </Button>
                  )}
                  {p.status === 'PAYING' && (
                    <Button size="sm" variant="ghost" aria-label={t('oc.markPaid')} onClick={() => markPaidMut.mutate(p.id)} disabled={markPaidMut.isPending}>
                      <CheckCircle className="w-3.5 h-3.5" />
                    </Button>
                  )}
                  {p.status === 'SUCCESS' && (
                    <Button size="sm" variant="ghost" aria-label={t('oc.refund')} onClick={() => refundMut.mutate({ id: p.id, amount: p.amount, reason: 'Customer refund' })} disabled={refundMut.isPending}>
                      <Wrench className="w-3.5 h-3.5" />
                    </Button>
                  )}
                  <Button size="sm" variant="ghost" aria-label={t('oc.viewDetail')} onClick={() => setDetailPayment(p)}><Eye className="w-3.5 h-3.5" /></Button>
                </div>
              </div>
            ))}
          </div>
        )}
        <Pagination current={page} pageSize={pageSize} total={payments.length} onChange={setPage} />
      </div>

      {/* Transaction logs */}
      {txns.length > 0 && (
        <div className="space-y-4">
          <h3 className="text-sm font-semibold text-slate-700">{t('oc.transactionLogs')}</h3>
          <div className="space-y-2">
            {txns.slice(0, 5).map((txn: any) => (
              <div key={txn.id} className="flex items-center gap-3 text-sm p-2 border border-slate-100 rounded">
                <Badge tone={txn.status === 'SUCCESS' ? 'success' : txn.status === 'FAILED' ? 'danger' : 'info'} className="text-xs">{txn.status}</Badge>
                <span className="font-mono text-xs text-slate-600">{txn.transactionNo}</span>
                <span className="text-slate-500">{txn.type}</span>
                <span className="text-xs text-slate-400 ml-auto">{txn.createdAt}</span>
              </div>
            ))}
          </div>
        </div>
      )}

      {detailPayment && (
        <Modal open={true} title={`Payment ${detailPayment.paymentNo}`} onClose={() => setDetailPayment(null)}>
          <div className="space-y-3 text-sm">
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.orderNo')}</span><span>{detailPayment.orderNo}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.amount')}</span><span className="font-medium">{detailPayment.amount} {detailPayment.currency}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.status')}</span>{paymentBadge(detailPayment.status)}</div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.method')}</span><span>{detailPayment.paymentMethod || '-'}</span></div>
            <div className="flex justify-between"><span className="text-slate-500">{t('oc.paidAt')}</span><span>{detailPayment.paidAt || '-'}</span></div>
            {detailPayment.channel && <div className="flex justify-between"><span className="text-slate-500">Channel</span><Badge tone="info" size="sm">{detailPayment.channel}</Badge></div>}
            {detailPayment.source && <div className="flex justify-between"><span className="text-slate-500">Source</span><Badge tone={detailPayment.source === 'mock' ? 'success' : 'default'} size="sm">{detailPayment.source}</Badge></div>}
          </div>
        </Modal>
      )}

      {createModal && (
        <Modal open={true} title={t('oc.createPayment')} onClose={() => setCreateModal(false)}>
          <div className="space-y-3">
            <Input label="Order No" value={newPay.orderNo} onChange={e => setNewPay({ ...newPay, orderNo: e.target.value })} placeholder="ORD20241120001" />
            <Input label="Amount" type="number" min="0.01" step="0.01" value={newPay.amount || ''} onChange={e => setNewPay({ ...newPay, amount: Number(e.target.value) })} />
            <div>
              <label className="text-sm font-medium text-slate-700">Currency</label>
              <select value={newPay.currency} onChange={e => setNewPay({ ...newPay, currency: e.target.value })} className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 mt-1">
                <option value="CNY">CNY</option>
                <option value="USD">USD</option>
                <option value="EUR">EUR</option>
              </select>
            </div>
            <div>
              <label className="text-sm font-medium text-slate-700">Payment Method</label>
              <select value={newPay.paymentMethod} onChange={e => setNewPay({ ...newPay, paymentMethod: e.target.value })} className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 mt-1">
                <option value="ALIPAY">Alipay</option>
                <option value="WECHAT_PAY">WeChat Pay</option>
                <option value="UNIONPAY">UnionPay</option>
                <option value="COD">Cash on Delivery</option>
              </select>
            </div>
            <Button onClick={() => createPayMut.mutate(newPay)} disabled={createPayMut.isPending || !newPay.orderNo || !newPay.amount || newPay.amount <= 0} className="w-full">{t('oc.create')}</Button>
          </div>
        </Modal>
      )}
    </div>
  )
}

function InventoryTab() {
  const { t } = useTranslation()
  void t
  const [page, setPage] = useState(1)
  const pageSize = 10
  const { data: invData, isLoading: invLoading } = useQuery({ queryKey: ['inventory', page, pageSize], queryFn: () => inventoryApi.list({ page: page - 1, size: pageSize }) })
  const { data: resData } = useQuery({ queryKey: ['reservations'], queryFn: () => reservationApi.list() })
  const inventory = invData?.data || []
  const total = invData?.total || 0
  const reservations = resData?.data || []

  const stats = {
    totalSkus: total,
    totalAvailable: inventory.reduce((sum: number, i: any) => sum + (i.availableQty || 0), 0),
    totalReserved: inventory.reduce((sum: number, i: any) => sum + (i.reservedQty || 0), 0),
    totalLocked: inventory.reduce((sum: number, i: any) => sum + (i.lockedQty || 0), 0),
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card className="p-0"><div className="text-xl font-bold text-slate-800">{stats.totalSkus}</div><div className="text-xs text-slate-500">{t('oc.totalSkus')}</div></Card>
        <Card className="p-0 border-l-4 border-l-emerald-400"><div className="text-xl font-bold text-emerald-700">{stats.totalAvailable}</div><div className="text-xs text-slate-500">{t('oc.available')}</div></Card>
        <Card className="p-0 border-l-4 border-l-amber-400"><div className="text-xl font-bold text-amber-700">{stats.totalReserved}</div><div className="text-xs text-slate-500">{t('oc.reserved')}</div></Card>
        <Card className="p-0 border-l-4 border-l-red-400"><div className="text-xl font-bold text-red-700">{stats.totalLocked}</div><div className="text-xs text-slate-500">{t('oc.locked')}</div></Card>
      </div>

      <Card className="p-5">
        <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.inventorySyncOrchestration')}</h3>
        {invLoading ? (
          <div className="flex items-center justify-center py-8"><Loader2 className="w-6 h-6 animate-spin text-slate-400" /></div>
        ) : (
          <div className="space-y-3">
            {inventory.map((item: any) => (
              <div key={item.id} className="flex items-center gap-4 p-3 border border-slate-200 rounded-lg hover:bg-slate-50">
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-medium text-sm">{item.sku}</span>
                    <span className="text-xs text-slate-400">{item.warehouseCode}</span>
                  </div>
                  <div className="text-xs text-slate-500 mt-1">
                    {t('oc.available')}: <span className="font-medium text-emerald-600">{item.availableQty}</span>
                    {' · '}{t('oc.reserved')}: <span className="font-medium text-amber-600">{item.reservedQty}</span>
                    {' · '}{t('oc.locked')}: <span className="font-medium text-red-600">{item.lockedQty}</span>
                    {' · '}{t('oc.total')}: <span className="font-medium">{(item.availableQty || 0) + (item.reservedQty || 0) + (item.lockedQty || 0)}</span>
                  </div>
                </div>
                <div className="text-xs">
                  <span className="px-2 py-0.5 rounded bg-emerald-100 text-emerald-700">{t('oc.omsSynced')}</span>
                </div>
              </div>
            ))}
          </div>
        )}
        <Pagination current={page} pageSize={pageSize} total={total} onChange={setPage} />
      </Card>

      {reservations.length > 0 && (
        <Card className="p-5">
          <h3 className="text-sm font-semibold text-slate-700 mb-4">{t('oc.reservationRecords')}</h3>
          <div className="space-y-2">
            {reservations.slice(0, 5).map((r: any) => (
              <div key={r.id} className="flex items-center gap-3 text-sm p-2 border border-slate-100 rounded">
                <Badge tone={r.status === 'RESERVED' ? 'info' : 'success'} className="text-xs">{r.status === 'RESERVED' ? t('oc.reserved') || '预留' : r.status === 'RELEASED' ? t('oc.released') || '已释放' : r.status === 'CONFIRMED' ? t('oc.confirmed') || '已确认' : r.status}</Badge>
                <span className="font-mono text-xs">{r.reservationNo}</span>
                <span className="text-slate-500">{r.sku} x{r.qty}</span>
                <span className="text-xs text-slate-400 ml-auto">{r.orderNo}</span>
              </div>
            ))}
          </div>
        </Card>
      )}
    </div>
  )
}

function ReconciliationTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canHandle = usePermission('oc:payment:handle')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const [status, setStatus] = useState('')
  const [actionModal, setActionModal] = useState<{ open: boolean; type: 'confirm' | 'adjust' | 'close'; row: any } | null>(null)
  const [remark, setRemark] = useState('')

  const { data, isLoading } = useQuery({ queryKey: ['reconciliation', page, size, status], queryFn: () => reconciliationApi.list({ page, size, status: status || undefined }) })

  const confirmMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.confirm(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliation'] }); setActionModal(null); setRemark(''); toast.success(t('oc.discrepancyConfirmed')) } })
  const adjustMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.adjust(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliation'] }); setActionModal(null); setRemark(''); toast.success(t('oc.recordAdjusted')) } })
  const closeMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.close(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliation'] }); setActionModal(null); setRemark(''); toast.success(t('oc.recordClosed')) } })

  const openAction = (row: any, type: 'confirm' | 'adjust' | 'close') => {
    setActionModal({ open: true, type, row })
    setRemark('')
  }

  const handleAction = () => {
    if (!actionModal?.row) return
    const { row, type } = actionModal
    if (type === 'confirm') confirmMut.mutate({ id: row.id, remark })
    else if (type === 'adjust') adjustMut.mutate({ id: row.id, remark })
    else if (type === 'close') closeMut.mutate({ id: row.id, remark })
  }

  const statusTone = (s: string) => {
    switch (s) {
      case 'CLOSED': return 'success'
      case 'ADJUSTED': return 'info'
      case 'CONFIRMED': return 'warning'
      case 'DISCREPANCY': return 'danger'
      case 'MATCHED': return 'success'
      default: return 'default'
    }
  }

  const renderActions = (row: any) => {
    if (!canHandle) return null
    const btns: React.ReactNode[] = []
    if (row.status === 'DISCREPANCY') {
      btns.push(<Button key="confirm" size="sm" variant="secondary" onClick={() => openAction(row, 'confirm')} disabled={confirmMut.isPending}><CheckCircle className="w-3.5 h-3.5 mr-1" />{t('oc.confirmDiff')}</Button>)
    }
    if (row.status === 'CONFIRMED') {
      btns.push(<Button key="adjust" size="sm" variant="secondary" onClick={() => openAction(row, 'adjust')} disabled={adjustMut.isPending}><Wrench className="w-3.5 h-3.5 mr-1" />{t('oc.adjustAccount')}</Button>)
    }
    if (row.status === 'ADJUSTED' || row.status === 'MATCHED') {
      btns.push(<Button key="close" size="sm" variant="secondary" onClick={() => openAction(row, 'close')} disabled={closeMut.isPending}><Lock className="w-3.5 h-3.5 mr-1" />{t('oc.closeAccount')}</Button>)
    }
    return <div className="flex items-center gap-2 flex-wrap">{btns}</div>
  }

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('ic.reconciliationNo'), dataIndex: 'reconciliationNo', key: 'reconciliationNo' },
    { title: t('ic.channel'), dataIndex: 'channel', key: 'channel' },
    { title: t('ic.adapter'), dataIndex: 'adapterVendor', key: 'adapterVendor', render: (v: string) => v ? <a href={`/ic/adapters?detail=${v}`} className="text-primary-600 hover:underline text-sm">{v}</a> : '-' },
    { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
    { title: t('ic.platform'), dataIndex: 'platformAmount', key: 'platformAmount', render: (v: number) => `¥${Number(v).toFixed(2)}` },
    { title: t('ic.channelAmt'), dataIndex: 'channelAmount', key: 'channelAmount', render: (v: number) => `¥${Number(v).toFixed(2)}` },
    { title: t('ic.diff'), dataIndex: 'diffAmount', key: 'diffAmount', render: (v: number) => <span className={v !== 0 ? 'text-red-600 font-medium' : ''}>¥{Number(v).toFixed(2)}</span> },
    { title: t('ic.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone={statusTone(s)}>{s}</Badge> },
    { title: t('oc.confirmedBy'), dataIndex: 'confirmedBy', key: 'confirmedBy' },
    { title: t('oc.adjustedBy'), dataIndex: 'adjustedBy', key: 'adjustedBy' },
    { title: t('oc.closedBy'), dataIndex: 'closedBy', key: 'closedBy' },
    { title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => renderActions(row) },
  ]

  const actionTitle = () => {
    if (!actionModal) return ''
    const map = { confirm: t('oc.confirmDiff'), adjust: t('oc.adjustAccount'), close: t('oc.closeAccount') }
    return `${map[actionModal.type]} - #${actionModal.row?.reconciliationNo || ''}`
  }

  return (
    <>
      <div className="flex items-center justify-between gap-3">
        <Input placeholder={t('oc.filterByStatus')} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }} className="w-64" />
        <button onClick={() => downloadCSV('reconciliation.csv', data?.data || [], [
          { key: 'id', label: t('oc.id') }, { key: 'reconciliationNo', label: t('oc.reconciliationNo') }, { key: 'status', label: t('oc.status') },
          { key: 'channel', label: t('oc.channel') }, { key: 'amount', label: t('oc.amount') }, { key: 'difference', label: t('oc.difference') }, { key: 'createdAt', label: t('oc.createdAt') }
        ])} className="text-xs text-slate-600 hover:text-slate-800 font-medium flex items-center gap-1 border border-slate-200 rounded-md px-3 py-1.5 hover:bg-slate-50">
          <Download className="w-3 h-3" />{t('oc.export')}
        </button>
      </div>
      <DataTable columns={columns} dataSource={data?.data || []} rowKey="id" loading={isLoading} pagination={data ? { current: page + 1, pageSize: size, total: data.total, onChange: (p) => setPage(p - 1) } : undefined} />
      <Modal open={!!actionModal?.open} title={actionTitle()} onClose={() => { setActionModal(null); setRemark('') }} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => { setActionModal(null); setRemark('') }}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleAction} disabled={confirmMut.isPending || adjustMut.isPending || closeMut.isPending}>{t('common.submit')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={t('oc.remark')} value={remark} onChange={e => setRemark(e.target.value)} placeholder={t('oc.remarkPlaceholder')} />
        </div>
      </Modal>
    </>
  )
}

function DiscrepancyTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canHandle = usePermission('oc:payment:handle')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({ queryKey: ['reconciliationDiscrepancy', page, size], queryFn: () => reconciliationApi.list({ page, size, status: 'DISCREPANCY' }) })
  const confirmMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.confirm(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliationDiscrepancy'] }); toast.success(t('oc.discrepancyConfirmed')) } })
  const disableAdapterMut = useMutation({ mutationFn: ({ vendor }: any) => adapterApi.update(vendor, { active: false, healthStatus: 'DOWN' }), onSuccess: () => { qc.invalidateQueries({ queryKey: ['adapters'] }); qc.invalidateQueries({ queryKey: ['adaptersDash'] }) } })
  const discrepancies = data?.data || []
  const [confirmModal, setConfirmModal] = useState<{ open: boolean; row: any } | null>(null)
  const [disableAdapter, setDisableAdapter] = useState(false)

  const handleConfirm = () => {
    if (!confirmModal?.row) return
    const row = confirmModal.row
    confirmMut.mutate({ id: row.id, remark: '' }, {
      onSuccess: () => {
        if (disableAdapter && row.adapterVendor) {
          disableAdapterMut.mutate({ vendor: row.adapterVendor })
        }
        setConfirmModal(null)
        setDisableAdapter(false)
      }
    })
  }

  return (
    <>
      <DataTable
        columns={[
          { title: t('ic.reconciliationNo'), dataIndex: 'reconciliationNo', key: 'reconciliationNo' },
          { title: t('ic.channel'), dataIndex: 'channel', key: 'channel' },
          { title: t('ic.adapter'), dataIndex: 'adapterVendor', key: 'adapterVendor', render: (v: string) => v ? <a href={`/ic/adapters?detail=${v}`} className="text-primary-600 hover:underline text-sm">{v}</a> : '-' },
          { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
          { title: t('ic.diff'), dataIndex: 'diffAmount', key: 'diffAmount', render: (v: number) => <span className="text-red-600 font-medium">¥{Number(v).toFixed(2)}</span> },
          { title: t('ic.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone="danger">{s}</Badge> },
          { title: t('ic.time'), dataIndex: 'createdAt', key: 'createdAt' },
          {
            title: t('sc.actions'),
            key: 'actions',
            render: (_: any, row: any) => canHandle ? (
              <Button size="sm" variant="secondary" onClick={() => { setConfirmModal({ open: true, row }); setDisableAdapter(false) }} disabled={confirmMut.isPending}>
                <CheckCircle className="w-3.5 h-3.5 mr-1" />{t('oc.confirmDiff')}
              </Button>
            ) : null
          },
        ]}
        dataSource={discrepancies}
        rowKey="id"
        loading={isLoading}
        pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }}
      />
      <Modal open={!!confirmModal?.open} title={`${t('oc.confirmDiff')} - #${confirmModal?.row?.reconciliationNo || ''}`} onClose={() => { setConfirmModal(null); setDisableAdapter(false) }} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => { setConfirmModal(null); setDisableAdapter(false) }}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleConfirm} disabled={confirmMut.isPending}>{t('common.confirm')}</Button>
        </div>
      }>
        <div className="space-y-4">
          <p className="text-sm text-slate-600">{t('oc.confirmDiffDesc')}</p>
          {confirmModal?.row?.adapterVendor && (
            <div className="flex items-center gap-3 p-3 bg-amber-50 rounded-lg">
              <Switch checked={disableAdapter} onChange={setDisableAdapter} />
              <div>
                <p className="text-sm font-medium text-slate-700">{t('oc.disableAdapter')}</p>
                <p className="text-xs text-slate-500">{confirmModal.row.adapterVendor} {t('oc.disableAdapterDesc')}</p>
              </div>
            </div>
          )}
        </div>
      </Modal>
    </>
  )
}

function TradingDomainTab() {
  const { t } = useTranslation()
  const [subTab, setSubTab] = useState<'orders' | 'payments' | 'risk-review'>('orders')
  return (
    <div className="space-y-4">
      <div className="flex border-b border-slate-200">
        {[
          { key: 'orders', label: t('oc.tabOrders') || '订单编排' },
          { key: 'payments', label: t('oc.tabPayments') || '支付监控' },
          { key: 'risk-review', label: t('oc.tabRiskReview') || '风控复核' },
        ].map(tab => (
          <button
            key={tab.key}
            onClick={() => setSubTab(tab.key as any)}
            className={`px-4 py-2 text-sm font-medium border-b-2 transition-colors ${
              subTab === tab.key ? 'border-primary-500 text-primary-700' : 'border-transparent text-slate-500 hover:text-slate-700'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>
      {subTab === 'orders' && <OrderTab />}
      {subTab === 'payments' && <PaymentTab />}
      {subTab === 'risk-review' && <RiskReviewTab />}
    </div>
  )
}

function FinanceDomainTab() {
  const { t } = useTranslation()
  const [subTab, setSubTab] = useState<'reconciliation' | 'discrepancy'>('reconciliation')
  return (
    <div className="space-y-4">
      <div className="flex border-b border-slate-200">
        {[
          { key: 'reconciliation', label: t('oc.tabReconciliation') || '渠道对账' },
          { key: 'discrepancy', label: t('oc.tabDiscrepancy') || '差异工单' },
        ].map(tab => (
          <button
            key={tab.key}
            onClick={() => setSubTab(tab.key as any)}
            className={`px-4 py-2 text-sm font-medium border-b-2 transition-colors ${
              subTab === tab.key ? 'border-primary-500 text-primary-700' : 'border-transparent text-slate-500 hover:text-slate-700'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>
      {subTab === 'reconciliation' && <ReconciliationTab />}
      {subTab === 'discrepancy' && <DiscrepancyTab />}
    </div>
  )
}

// PaymentDomainTab replaced by TradingDomainTab + FinanceDomainTab
// function PaymentDomainTab() {
//   const { t } = useTranslation()
//   const [subTab, setSubTab] = useState<'payment' | 'reconciliation' | 'discrepancy'>('payment')
//   return (
//     <div className="space-y-4">
//       <div className="flex border-b border-slate-200">
//         {[
//           { key: 'payment', label: t('oc.tabPayment') || '支付编排' },
//           { key: 'reconciliation', label: t('oc.tabReconciliation') || '渠道对账' },
//           { key: 'discrepancy', label: t('oc.tabDiscrepancy') || '差异工单' },
//         ].map(tab => (
//           <button
//             key={tab.key}
//             onClick={() => setSubTab(tab.key as any)}
//             className={`px-4 py-2 text-sm font-medium border-b-2 transition-colors ${
//               subTab === tab.key ? 'border-primary-500 text-primary-700' : 'border-transparent text-slate-500 hover:text-slate-700'
//             }`}
//           >
//             {tab.label}
//           </button>
//         ))}
//       </div>
//       {subTab === 'payment' && <PaymentTab />}
//       {subTab === 'reconciliation' && <ReconciliationTab />}
//       {subTab === 'discrepancy' && <DiscrepancyTab />}
//     </div>
//   )
// }

export default function OCPage() {
  const location = useLocation()
  const pathParts = location.pathname.split('/')
  const activeTab = pathParts.pop() || 'orders'
  const parentTab = pathParts.pop()

  // Detail view for orders
  if (parentTab === 'orders' && activeTab && activeTab !== 'orders') {
    return <OrderDetail />
  }

  return (
    <div className="space-y-6">
      <Card>
        {activeTab === 'orders' && <TradingDomainTab />}
        {activeTab === 'products' && <ProductTab />}
        {activeTab === 'customers' && <CustomerTab />}
        {activeTab === 'campaigns' && <CampaignTab />}
        {activeTab === 'aftersales' && <AfterSalesDomainTab />}
        {/* returns merged into aftersales domain */}
        {/* {activeTab === 'returns' && <ReturnRefundTab />} */}
        {activeTab === 'stores' && <StoreTab />}
        {activeTab === 'reservations' && <ReservationTab />}
        {activeTab === 'payments' && <FinanceDomainTab />}
        {activeTab === 'inventory' && <InventoryTab />}
        {/* risk-review merged into trading domain */}
        {/* {activeTab === 'risk-review' && <RiskReviewTab />} */}
        {/* reconciliation & discrepancy merged into payment domain */}
        {/* {activeTab === 'reconciliation' && <ReconciliationTab />} */}
        {/* {activeTab === 'discrepancy' && <DiscrepancyTab />} */}
      </Card>
    </div>
  )
}
