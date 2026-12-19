import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useState, useEffect, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate, useSearchParams, Navigate } from 'react-router-dom'
import { CheckCircle, Loader2, Download, Eye, Wrench, Lock, Package, Calendar, Tag, Hash, FileText, Layers, AlertCircle, CheckCircle2, Clock, User, ShieldAlert, Users, Crown, Sparkles, Gift, Diamond, BarChart3, Target, RefreshCw, ImageIcon, Link, Share2, ArrowUpDown, Phone, Mail, Store } from 'lucide-react'
import { usePermission } from '@/hooks/usePermission'
import { customerApi, productApi, campaignApi, storeApi, reservationApi, inventoryApi, reconciliationApi, adapterApi, crmApi } from '@/services/api'
import OrderDetail from './OrderDetail'
import RiskReviewTab from './RiskReviewTab'
import OrderTab from './OrderTab'
import PaymentTab from './PaymentTab'
import ReturnRefundTab from './ReturnRefundTab'
import AfterSalesTab from './AfterSalesTab'
import { useTx } from './tradeState'
import { toast } from '@/utils/toast'
import { downloadCSV } from '@/utils/export'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import Card from '@/components/ui/Card'
import Input from '@/components/ui/Input'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'
import Drawer from '@/components/ui/Drawer'
import Switch from '@/components/ui/Switch'
import Pagination from '@/components/ui/Pagination'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import PermissionGuard from '@/components/PermissionGuard'

function ProductTab() {
  const { t } = useTranslation()
  const tx = (key: string, fallback: string) => { const v = t(key); return v === key ? fallback : v }
  const txd = useTx()
  const canSyncProduct = usePermission('ic:adapter:config')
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

  const { data: productData, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['products', page, pageSize, statusFilter, debouncedSearch],
    queryFn: () => productApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined, search: debouncedSearch || undefined }),
    retry: false,
  })
  const { data: invData } = useQuery({ queryKey: ['inventory-all'], queryFn: () => inventoryApi.list({ page: 0, size: 1000 }), retry: false })
  const { data: resData } = useQuery({ queryKey: ['reservations-all'], queryFn: () => reservationApi.list({ page: 0, size: 1000 }), retry: false })
  const { data: adapterData } = useQuery({ queryKey: ['crm-adapters'], queryFn: () => adapterApi.list('CRM', { page: 0, size: 10 }), retry: false })
  const crmVendor = (adapterData?.data || []).find((a: any) => a.active)?.vendor || ''

  const { data: productSyncData } = useQuery({
    queryKey: ['crm-product-sync', crmVendor, selectedProduct?.sku],
    queryFn: () => crmApi.listProductSyncRecords(crmVendor, selectedProduct!.sku),
    enabled: !!crmVendor && !!selectedProduct?.sku && canSyncProduct,
    retry: false,
  })
  const productSyncRecords = Array.isArray(productSyncData) ? productSyncData : (productSyncData?.data || [])

  const syncProductMut = useMutation({
    mutationFn: () => crmApi.syncProduct(crmVendor, {
      sku: selectedProduct!.sku,
      name: selectedProduct!.name,
      price: selectedProduct!.price,
      category: selectedProduct!.category,
      status: selectedProduct!.status,
    }),
    onSuccess: () => {
      toast.success(t('oc.syncProductSuccess'))
      qc.invalidateQueries({ queryKey: ['crm-product-sync'] })
    },
    onError: (err: any) => toast.error(apiErrorMessage(err, t, 'oc.syncProductFailed')),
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
    { title: t('oc.price'), key: 'price', dataIndex: 'price', render: (v: number) => <span className="font-medium">{formatMoney(v)}</span> },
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
      <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-3">
        <Card className="p-3"><div className="text-xl font-bold text-surface-ink">{stats.total}</div><div className="text-xs text-surface-muted">{t('oc.totalProducts')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-success">{stats.synced}</div><div className="text-xs text-surface-muted">{t('oc.synced')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-warning">{stats.pending}</div><div className="text-xs text-surface-muted">{t('oc.pending')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-error">{stats.diff}</div><div className="text-xs text-surface-muted">{t('oc.diffDetected')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-error">{stats.stockout}</div><div className="text-xs text-surface-muted">{t('oc.stockoutSkus')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-warning">{stats.lowStock}</div><div className="text-xs text-surface-muted">{t('oc.lowStockSkus')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
      </div>

      <div className="flex flex-wrap items-end gap-3">
        <div className="w-full sm:w-44">
          <select aria-label={t('oc.status')} value={statusFilter} onChange={e => { setStatusFilter(e.target.value); setPage(1) }} className="w-full min-h-[40px] text-sm border border-surface-border rounded-lg px-3 py-2 bg-surface-card text-surface-ink">
            <option value="">{t('oc.allStatus')}</option><option value="ACTIVE">{t('oc.active')}</option><option value="INACTIVE">{t('oc.inactive')}</option>
          </select>
        </div>
        <div className="w-full sm:w-72">
          <Input aria-label={t('oc.searchProducts')} placeholder={t('oc.searchProducts')} value={search} onChange={e => setSearch(e.target.value)} />
        </div>
        <Button size="sm" variant="secondary" onClick={() => refetch()} loading={isLoading}>{t('common.refresh')}</Button>
        {search !== debouncedSearch && (<span className="text-xs text-surface-muted flex items-center gap-1"><Loader2 className="w-3 h-3 animate-spin" />{t('common.searching')}</span>)}
      </div>

      <DataTable columns={columns} dataSource={products} rowKey="id" loading={isLoading}
        error={isError ? apiErrorMessage(error, t, txd('oc.productsLoadFailed', '商品列表加载失败', 'Failed to load products')) : null}
        onRetry={() => refetch()}
        empty={<div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noProducts', '暂无商品数据', 'No products')}</div>}
        pagination={{ current: page, pageSize, total, onChange: setPage }} onRowClick={openDetail} />

      <Drawer open={modalOpen} onClose={() => setModalOpen(false)} title={selectedProduct?.name || t('oc.productDetail')} width={720}>
        {selectedProduct ? (
          <div className="space-y-4">
            {/* Tabs */}
            <div className="flex border-b border-slate-200">
              {[{k:'info',l:t('oc.tabProductInfo')||'商品信息'},{k:'inventory',l:t('oc.tabInventory')||'库存分布'},{k:'reservations',l:t('oc.tabReservations')||'预留记录'}].map(tab => (
                <button key={tab.k} type="button" aria-pressed={detailTab === tab.k} onClick={() => setDetailTab(tab.k as any)} className={`min-h-[40px] px-4 py-2 text-sm font-medium border-b-2 transition-colors ${detailTab===tab.k?'border-primary-600 text-primary-700 dark:text-status-info':'border-transparent text-surface-secondary hover:text-surface-ink'}`}>{tab.l}</button>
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
                    <p className="text-xl font-bold text-surface-ink">{formatMoney(selectedProduct.price)}</p>
                  </div>
                </div>
                {(() => { const cfg = syncStatusConfig(selectedProduct); return <div className={`flex items-start gap-3 p-3 rounded-lg border ${cfg.tone}`}>{cfg.icon}<div><p className="text-sm font-semibold">{cfg.title}</p><p className="text-xs opacity-80 mt-0.5">{cfg.desc}</p></div></div> })()}
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label="SPU ID" value={selectedProduct.spuId} mono />
                  <DetailItem icon={<Layers className="w-3.5 h-3.5" />} label={t('oc.category')||'分类'} value={selectedProduct.category} />
                  <DetailItem icon={<Tag className="w-3.5 h-3.5" />} label={t('oc.tags')||'标签'} value={selectedProduct.tags} />
                  <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label={t('oc.description')||'描述'} value={selectedProduct.description} />
                  <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label={t('oc.attributes')||'属性'} value={selectedProduct.attributes} mono />
                  <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.createdAt')||'创建时间'} value={formatDateTime(selectedProduct.createdAt)} />
                  <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.updatedAt')||'更新时间'} value={formatDateTime(selectedProduct.updatedAt)} />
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
                    <div className="flex flex-col items-end gap-1">
                      <button
                        type="button"
                        onClick={() => syncProductMut.mutate()}
                        disabled={syncProductMut.isPending || !canSyncProduct}
                        title={!canSyncProduct ? txd('oc.crmSyncPermissionHint', '需要 ic:adapter:config 权限', 'Requires ic:adapter:config permission') : undefined}
                        className="text-xs min-h-[36px] px-3 py-1.5 rounded-md bg-primary-600 text-white hover:bg-primary-700 disabled:opacity-50 disabled:cursor-not-allowed flex items-center gap-1"
                      >
                        {syncProductMut.isPending ? <Loader2 className="w-3 h-3 animate-spin" /> : <RefreshCw className="w-3 h-3" />}
                        {tx('oc.triggerSync', '触发同步')}
                      </button>
                      {!canSyncProduct && <span className="text-[10px] text-surface-muted">{txd('oc.crmSyncPermissionHint', '需要 ic:adapter:config 权限', 'Requires ic:adapter:config permission')}</span>}
                    </div>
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
                              <td className="px-2 py-1.5 text-surface-muted">{formatDateTime(r.createdAt)}</td>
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
                            <td className="px-3 py-2 text-xs text-surface-muted">{formatDateTime(r.expiredAt)}</td>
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
    <div className="flex items-start gap-2 p-2.5 rounded-lg bg-surface-subtle border border-surface-border">
      <span className="text-surface-muted mt-0.5 shrink-0">{icon}</span>
      <div className="min-w-0">
        <p className="text-[11px] text-surface-muted mb-0.5">{label}</p>
        <p className={`text-xs text-surface-ink ${mono ? 'font-mono' : 'font-medium'} break-all`}>{value || '—'}</p>
      </div>
    </div>
  )
}

function CustomerTab() {
  const { t } = useTranslation()
  const txd = useTx()
  const [statusFilter, setStatusFilter] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [drawerOpen, setDrawerOpen] = useState(false)
  const [selectedCustomer, setSelectedCustomer] = useState<any>(null)
  const pageSize = 10

  const { data: customerData, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ['customers', page, pageSize, statusFilter, search],
    queryFn: () => customerApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined, search: search || undefined }),
    retry: false,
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

  const columns = [
    { title: t('oc.customerNo'), key: 'customerNo', dataIndex: 'customerNo', render: (v: string) => <span className="font-medium text-surface-ink text-xs font-mono">{v}</span> },
    { title: t('oc.name'), key: 'name', dataIndex: 'name', render: (v: string) => <span className="text-sm">{v}</span> },
    { title: t('oc.phone'), key: 'phone', dataIndex: 'phone', render: (v?: string) => v || '—' },
    { title: t('oc.email'), key: 'email', dataIndex: 'email', render: (v?: string) => <span className="text-xs">{v || '—'}</span> },
    { title: t('oc.tier'), key: 'tier', dataIndex: 'tier', render: (v: string) => tierBadge(v) },
    { title: t('oc.status'), key: 'status', dataIndex: 'status', render: (v: string) => statusBadge(v) },
  ]

  const openDetail = (c: any) => { setSelectedCustomer(c); setDrawerOpen(true) }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-surface-muted">
        <span role="status">{txd('oc.customerTotalServer', '服务端共有 {{total}} 位客户', '{{total}} customer(s) from server').replace('{{total}}', String(total))}</span>
      </div>

      <div className="flex flex-wrap items-end gap-3">
        <div className="w-full sm:w-44">
          <select aria-label={t('oc.status')} value={statusFilter} onChange={e => { setStatusFilter(e.target.value); setPage(1) }} className="w-full min-h-[40px] text-sm border border-surface-border rounded-lg px-3 py-2 bg-surface-card text-surface-ink">
            <option value="">{t('oc.allStatus')}</option>
            <option value="ACTIVE">{t('oc.active')}</option>
            <option value="INACTIVE">{t('oc.inactive')}</option>
          </select>
        </div>
        <div className="w-full sm:w-72">
          <Input
            aria-label={t('oc.searchCustomers')}
            placeholder={t('oc.searchCustomers')}
            value={search}
            onChange={e => { setSearch(e.target.value); setPage(1) }}
          />
        </div>
        <Button size="sm" variant="secondary" onClick={() => refetch()} loading={isFetching}>{t('common.refresh')}</Button>
      </div>

      <DataTable
        columns={columns}
        dataSource={customers}
        rowKey="id"
        loading={isLoading}
        error={isError ? apiErrorMessage(error, t, txd('oc.customersLoadFailed', '客户列表加载失败', 'Failed to load customers')) : null}
        onRetry={() => refetch()}
        empty={<div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noCustomers', '暂无客户数据', 'No customers')}</div>}
        pagination={{
          current: page,
          pageSize,
          total,
          onChange: setPage,
        }}
        onRowClick={openDetail}
      />

      <Drawer open={drawerOpen} onClose={() => setDrawerOpen(false)} title={selectedCustomer?.name || t('oc.customerDetail')} width={560}>
        {selectedCustomer ? (
          <div className="space-y-5">
            <div className="flex items-center gap-3">
              <div className="w-14 h-14 rounded-full bg-primary-100 dark:bg-primary-800 flex items-center justify-center text-primary-600 dark:text-primary-100">
                <User className="w-7 h-7" aria-hidden="true" />
              </div>
              <div>
                <h4 className="text-base font-semibold text-surface-ink">{selectedCustomer.name}</h4>
                <div className="flex items-center gap-2 mt-1 flex-wrap">
                  <span className="text-xs font-mono text-surface-secondary bg-surface-subtle px-2 py-0.5 rounded">{selectedCustomer.customerNo}</span>
                  {tierBadge(selectedCustomer.tier)}{statusBadge(selectedCustomer.status)}
                </div>
              </div>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label={t('oc.customerNo')} value={selectedCustomer.customerNo} mono />
              <DetailItem icon={<User className="w-3.5 h-3.5" />} label={t('oc.name')} value={selectedCustomer.name} />
              <DetailItem icon={<Phone className="w-3.5 h-3.5" />} label={t('oc.phone')} value={selectedCustomer.phone} />
              <DetailItem icon={<Mail className="w-3.5 h-3.5" />} label={t('oc.email')} value={selectedCustomer.email} />
              <DetailItem icon={<Crown className="w-3.5 h-3.5" />} label={t('oc.tier')} value={selectedCustomer.tier} />
              <DetailItem icon={<Store className="w-3.5 h-3.5" />} label={t('oc.storeCode')} value={selectedCustomer.storeCode} mono />
              <DetailItem icon={<ShieldAlert className="w-3.5 h-3.5" />} label={t('oc.status')} value={selectedCustomer.status} />
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label="ID" value={selectedCustomer.id} mono />
            </div>
          </div>
        ) : (
          <div className="flex items-center justify-center py-12 text-surface-muted"><Loader2 className="w-5 h-5 animate-spin mr-2" aria-hidden="true" />{t('common.loading')}</div>
        )}
      </Drawer>
    </div>
  )
}

function CampaignTab() {
  const { t } = useTranslation()
  const txd = useTx()
  const canEditCampaign = usePermission('oc:order:edit')
  const qc = useQueryClient()
  const [typeFilter, setTypeFilter] = useState('')
  const [accessFilter, setAccessFilter] = useState('')
  const [approvalFilter, setApprovalFilter] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<any>(null)
  const [preSale, setPreSale] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const [publishError, setPublishError] = useState<string | null>(null)
  const pageSize = 10

  useEffect(() => { setPreSale(editing?.preSale || false) }, [editing])

  const { data: campaignData, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ['campaigns', page, pageSize, search],
    queryFn: () => campaignApi.list({ page: page - 1, size: pageSize, search: search || undefined }),
    retry: false,
  })

  const createMut = useMutation({
    mutationFn: (body: any) => campaignApi.create(body),
    onSuccess: () => { toast.success(t('common.createSuccess')); setModalOpen(false); setFormError(null); qc.invalidateQueries({ queryKey: ['campaigns'] }) },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'errors.unknown')
      setFormError(msg)
      toast.error(msg)
    },
  })
  const updateMut = useMutation({
    mutationFn: ({ id, body }: { id: number; body: any }) => campaignApi.update(id, body),
    onSuccess: () => { toast.success(t('common.updateSuccess')); setModalOpen(false); setFormError(null); qc.invalidateQueries({ queryKey: ['campaigns'] }) },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'errors.unknown')
      setFormError(msg)
      toast.error(msg)
    },
  })
  const publishMut = useMutation({
    mutationFn: (id: number) => campaignApi.publish(id),
    onSuccess: () => { toast.success(t('oc.campaignPublished')); setPublishError(null); qc.invalidateQueries({ queryKey: ['campaigns'] }) },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'errors.unknown')
      setPublishError(msg)
      toast.error(msg)
    },
  })

  const allCampaigns = campaignData?.data || []
  const total = campaignData?.total || 0
  const campaigns = allCampaigns.filter((c: any) =>
    (!typeFilter || c.campaignType === typeFilter) &&
    (!accessFilter || c.accessType === accessFilter) &&
    (!approvalFilter || c.approvalStage === approvalFilter)
  )

  const [detailCampaign, setDetailCampaign] = useState<any>(null)
  const [detailOpen, setDetailOpen] = useState(false)

  // --- Helpers ---
  const fmtMoney = (v?: number) => v == null ? '—' : formatMoney(v)
  const fmtNumber = (v?: number) => v == null ? '—' : v.toLocaleString()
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
        {canEditCampaign && r.approvalStage === 'DRAFT' && (
          <Button size="sm" variant="secondary" onClick={(e) => { e.stopPropagation(); publishMut.mutate(r.id) }} disabled={publishMut.isPending}>{t('oc.publish')}</Button>
        )}
        {canEditCampaign ? (
          <Button size="sm" variant="ghost" onClick={(e) => { e.stopPropagation(); setFormError(null); setDetailOpen(false); setEditing(r); setModalOpen(true) }}>{t('common.edit')}</Button>
        ) : (
          <span className="text-xs text-surface-muted px-2">{txd('oc.readOnly', '只读', 'Read-only')}</span>
        )}
      </div>
    )},
  ]

  const [featured, setFeatured] = useState(false)
  useEffect(() => { setFeatured(editing?.featured || false) }, [editing])

  const handleSave = (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    if (!canEditCampaign) {
      setFormError(txd('oc.campaignEditDenied', '当前角色没有活动编辑权限（oc:order:edit）', 'Missing permission oc:order:edit for campaign changes'))
      return
    }
    const fd = new FormData(e.currentTarget)
    const code = String(fd.get('code') || '').trim()
    const name = String(fd.get('name') || '').trim()
    const startAt = String(fd.get('startAt') || '')
    const endAt = String(fd.get('endAt') || '')
    const discountType = String(fd.get('type') || '')
    const discountValue = Number(fd.get('value'))
    const validationErrors: string[] = []
    if (!code) validationErrors.push(txd('oc.campaignCodeRequired', '活动编码必填', 'Campaign code is required'))
    if (!name) validationErrors.push(txd('oc.campaignNameRequired', '活动名称必填', 'Campaign name is required'))
    if (!Number.isFinite(discountValue) || discountValue < 0) validationErrors.push(txd('oc.campaignValueInvalid', '优惠值必须为非负数字', 'Discount value must be a non-negative number'))
    if (discountType === 'PERCENTAGE' && discountValue > 100) validationErrors.push(txd('oc.campaignPercentRange', '百分比优惠不能超过 100%', 'Percentage discount cannot exceed 100%'))
    if (!startAt || !endAt) validationErrors.push(txd('oc.campaignTimeRequired', '开始和结束时间必填', 'Start and end time are required'))
    if (startAt && endAt && new Date(endAt).getTime() <= new Date(startAt).getTime()) validationErrors.push(txd('oc.campaignTimeRange', '结束时间必须晚于开始时间', 'End time must be after start time'))
    if (preSale) {
      const dv = fd.get('depositValue') ? Number(fd.get('depositValue')) : NaN
      if (!Number.isFinite(dv) || dv < 0) validationErrors.push(txd('oc.campaignDepositInvalid', '预售定金数额无效', 'Invalid pre-sale deposit value'))
    }
    if (validationErrors.length > 0) {
      setFormError(validationErrors.join('；'))
      return
    }
    setFormError(null)
    const body: any = {
      code,
      name,
      campaignType: fd.get('campaignType') as string,
      accessType: fd.get('accessType') as string,
      type: discountType,
      value: discountValue,
      status: fd.get('status') as string,
      startAt,
      endAt,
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
      {/* Stats: only total is server-side; other cards are explicitly current-page estimates */}
      <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-5 gap-3">
        <Card className="p-3"><div className="text-xl font-bold text-surface-ink">{stats.total}</div><div className="text-xs text-surface-muted">{t('oc.totalCampaigns')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-success">{stats.running}</div><div className="text-xs text-surface-muted">{txd('oc.running', '进行中', 'Running')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-surface-ink">{fmtNumber(stats.totalAppointments)}</div><div className="text-xs text-surface-muted">{txd('oc.totalAppointments', '累计预约', 'Appointments')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-warning">{fmtPercent(stats.avgCheckInRate)}</div><div className="text-xs text-surface-muted">{txd('oc.avgCheckInRate', '平均到店率', 'Avg check-in rate')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-info">{fmtMoney(campaigns.reduce((sum: number, c: any) => sum + (c.gmv || 0), 0))}</div><div className="text-xs text-surface-muted">{txd('oc.totalCampaignGmv', '累计活动 GMV', 'Campaign GMV')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
      </div>
      <p className="text-xs text-surface-muted">
        {txd('oc.campaignFilterScopeNote', '类型/准入/审批筛选与上述分布指标均基于当前页数据；总数来自服务端。', 'Type/access/approval filters and distribution stats apply to the current page only; total comes from the server.')}
      </p>
      {!canEditCampaign && (
        <div role="status" className="rounded-lg border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          {txd('oc.campaignReadOnlyHint', '当前角色只读：需要 oc:order:edit 才能新增、编辑或发布活动。', 'Read-only: oc:order:edit is required to create, edit or publish campaigns.')}
        </div>
      )}
      {publishError && (
        <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error flex items-center justify-between gap-2">
          <span>{publishError}</span>
          <button type="button" className="underline" onClick={() => setPublishError(null)}>{t('common.close')}</button>
        </div>
      )}

      {/* Filters */}
      <div className="flex items-end gap-3 flex-wrap">
        <div className="w-full sm:w-44">
          <select aria-label={txd('oc.campaignType', '活动形式', 'Campaign type')} value={typeFilter} onChange={e => { setTypeFilter(e.target.value); setPage(1) }} className="w-full min-h-[40px] text-sm border border-surface-border rounded-lg px-3 py-2 bg-surface-card text-surface-ink">
            <option value="">{t('oc.allTypes')}</option>
            {['PRIVATE_SALON','PREVIEW','LIMITED_DROP','FLASH_SALE','BESPOKE','MEMBER_EXCLUSIVE','CROSS_BRAND','PRE_SALE'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
          </select>
        </div>
        <div className="w-full sm:w-40">
          <select aria-label={t('oc.accessType')} value={accessFilter} onChange={e => { setAccessFilter(e.target.value); setPage(1) }} className="w-full min-h-[40px] text-sm border border-surface-border rounded-lg px-3 py-2 bg-surface-card text-surface-ink">
            <option value="">{t('oc.allAccess')}</option>
            {['PUBLIC','MEMBER','VIP','VIC','INVITED','EARLY_ACCESS'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
          </select>
        </div>
        <div className="w-full sm:w-44">
          <select aria-label={t('oc.approvalStage')} value={approvalFilter} onChange={e => { setApprovalFilter(e.target.value); setPage(1) }} className="w-full min-h-[40px] text-sm border border-surface-border rounded-lg px-3 py-2 bg-surface-card text-surface-ink">
            <option value="">{t('oc.allApproval')}</option>
            {['DRAFT','BRAND_REVIEW','LEGAL_REVIEW','REGION_APPROVAL','APPROVED','PUBLISHED'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
          </select>
        </div>
        <div className="w-full sm:w-64">
          <Input aria-label={t('oc.searchCampaigns')} placeholder={t('oc.searchCampaigns')} value={search} onChange={e => { setSearch(e.target.value); setPage(1) }} />
        </div>
        <Button size="sm" variant="secondary" onClick={() => refetch()} loading={isFetching}>{t('common.refresh')}</Button>
        {canEditCampaign && (
          <Button size="sm" onClick={() => { setFormError(null); setDetailOpen(false); setEditing(null); setModalOpen(true) }}>{t('common.add')}</Button>
        )}
      </div>

      <DataTable columns={columns} dataSource={campaigns} rowKey="id" loading={isLoading}
        error={isError ? apiErrorMessage(error, t, txd('oc.campaignsLoadFailed', '活动列表加载失败', 'Failed to load campaigns')) : null}
        onRetry={() => refetch()}
        empty={<div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noCampaigns', '暂无活动数据', 'No campaigns')}</div>}
        pagination={{ current: page, pageSize, total, onChange: setPage }} onRowClick={openDetail} />

      {/* Edit / Add Modal */}
      <Modal open={modalOpen} onClose={() => !createMut.isPending && !updateMut.isPending && setModalOpen(false)} title={editing ? t('common.edit') + ' ' + t('oc.campaignMgmtTitle') : t('common.add') + ' ' + t('oc.campaignMgmtTitle')} size="xl" busy={createMut.isPending || updateMut.isPending}>
        <form onSubmit={handleSave} className="space-y-5 w-full">
          {formError && (
            <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{formError}</div>
          )}
          {/* Basic Info */}
          <div className="space-y-3">
            <h4 className="text-sm font-semibold text-surface-ink flex items-center gap-2"><span className="w-1 h-4 bg-primary-500 rounded-full" />{txd('oc.basicInfo', '基本信息', 'Basic information')}</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.code')}</label><Input name="code" defaultValue={editing?.code || ''} required className="text-sm" /></div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.name')}</label><Input name="name" defaultValue={editing?.name || ''} required className="text-sm" /></div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.campaignType')}</label>
                <select aria-label={t('oc.campaignType')} name="campaignType" defaultValue={editing?.campaignType || 'FLASH_SALE'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
                  {['PRIVATE_SALON','PREVIEW','LIMITED_DROP','FLASH_SALE','BESPOKE','MEMBER_EXCLUSIVE','CROSS_BRAND','PRE_SALE'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
                </select>
              </div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.accessType')}</label>
                <select aria-label={t('oc.accessType')} name="accessType" defaultValue={editing?.accessType || 'PUBLIC'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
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
            <h4 className="text-sm font-semibold text-surface-ink flex items-center gap-2"><span className="w-1 h-4 bg-emerald-500 rounded-full" />{txd('oc.discountRule', '优惠规则', 'Discount rule')}</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.type')}</label>
                <select aria-label={t('oc.type')} name="type" defaultValue={editing?.type || 'PERCENTAGE'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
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
            <h4 className="text-sm font-semibold text-surface-ink flex items-center gap-2"><span className="w-1 h-4 bg-amber-500 rounded-full" />{txd('oc.campaignTime', '活动时间', 'Campaign period')}</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.startAt')}</label><Input name="startAt" type="datetime-local" defaultValue={editing?.startAt ? editing.startAt.slice(0, 16) : ''} required className="text-sm" /></div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.endAt')}</label><Input name="endAt" type="datetime-local" defaultValue={editing?.endAt ? editing.endAt.slice(0, 16) : ''} required className="text-sm" /></div>
            </div>
          </div>

          {/* Pre-sale */}
          <div className={`rounded-xl border transition-colors ${preSale ? 'border-status-warning-border bg-status-warning-bg' : 'border-surface-border bg-surface-subtle'}`}>
            <div className="p-4">
              <div className="flex items-center justify-between mb-3">
                <h4 className="text-sm font-semibold text-surface-ink flex items-center gap-2"><span className={`w-1 h-4 rounded-full ${preSale ? 'bg-amber-500' : 'bg-slate-300'}`} />{txd('oc.preSaleSettings', '预售设置', 'Pre-sale settings')}<span className="text-xs font-normal text-surface-muted">({t('common.optional')})</span></h4>
                <Switch checked={preSale} onChange={setPreSale} aria-label={txd('oc.preSaleSettings', '预售设置', 'Pre-sale settings')} />
              </div>
              {preSale && (
                <div className="space-y-3 pt-2 border-t border-amber-100">
                  <div className="grid grid-cols-3 gap-3">
                    <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.depositType')}</label>
                      <select aria-label={t('oc.depositType')} name="depositType" defaultValue={editing?.depositType || 'PERCENTAGE'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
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
            <h4 className="text-sm font-semibold text-surface-ink flex items-center gap-2"><span className="w-1 h-4 bg-pink-500 rounded-full" />{t('oc.displaySettings')}</h4>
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
                <select aria-label={t('oc.displayStatus')} name="displayStatus" defaultValue={editing?.displayStatus || 'VISIBLE'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
                  <option value="VISIBLE">{t('oc.visible') || '展示'}</option>
                  <option value="HIDDEN">{t('oc.hidden') || '隐藏'}</option>
                  <option value="SCHEDULED">{t('oc.scheduled') || '定时'}</option>
                </select>
              </div>
              <div><label className="text-xs font-medium text-slate-500 uppercase tracking-wide block mb-1.5">{t('oc.enrollmentType') || '报名方式'}</label>
                <select aria-label={t('oc.enrollmentType')} name="enrollmentType" defaultValue={editing?.enrollmentType || 'NONE'} className="w-full text-sm border border-slate-200 rounded-lg px-3 py-2 bg-white outline-none">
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
              <Switch checked={featured} onChange={setFeatured} aria-label={t('oc.featured')} />
              <span className="text-sm text-slate-700">{t('oc.featured') || '首页推荐'}</span>
            </div>
          </div>

          <div className="flex justify-end gap-3 pt-2 border-t border-surface-border">
            <Button type="button" variant="ghost" onClick={() => setModalOpen(false)} loading={createMut.isPending || updateMut.isPending} className="px-5">{t('common.cancel')}</Button>
            <Button type="submit" loading={createMut.isPending || updateMut.isPending} disabled={!canEditCampaign} className="px-5">{t('common.save')}</Button>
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
              {detailCampaign.preSale && <Badge tone="warning" className="text-xs">{t('oc.preSale')}</Badge>}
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
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">{txd('oc.campaignGmv', '活动 GMV', 'Campaign GMV')}</div><div className="text-lg font-bold text-status-success">{fmtMoney(detailCampaign.gmv)}</div></Card>
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">{t('oc.avgOrderValue')}</div><div className="text-lg font-bold text-status-info">{fmtMoney(detailCampaign.orderCount ? (detailCampaign.gmv || 0) / detailCampaign.orderCount : 0)}</div></Card>
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">ROI</div><div className="text-lg font-bold text-surface-ink">{detailCampaign.roi != null ? `${detailCampaign.roi}x` : '—'}</div></Card>
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">{t('oc.newCustomerCount')}</div><div className="text-lg font-bold text-status-warning">{fmtNumber(detailCampaign.newCustomerCount)}</div></Card>
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">{t('oc.vipRepurchaseRate')}</div><div className="text-lg font-bold text-status-success">{fmtPercent(detailCampaign.vipRepurchaseRate)}</div></Card>
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">{t('oc.attachRate')}</div><div className="text-lg font-bold text-status-info">{detailCampaign.attachRate != null ? `${detailCampaign.attachRate}x` : '—'}</div></Card>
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
                <div className="text-xs text-surface-muted">{txd('oc.inventoryReservationDesc', '为该活动预留的库存数量，防止超卖', 'Inventory qty reserved for this campaign to prevent overselling')}</div>
              </div>
            </div>

            {/* Budget */}
            {detailCampaign.budget != null && (
              <div className="p-3 rounded-lg bg-slate-50 border border-slate-200">
                <div className="flex items-center justify-between mb-2">
                  <span className="text-sm font-medium text-surface-secondary">{txd('oc.budgetUsage', '预算消耗', 'Budget usage')}</span>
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
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label={t('oc.code')} value={detailCampaign.code} mono />
              <DetailItem icon={campaignTypeIcon(detailCampaign.campaignType)} label={t('oc.campaignType')} value={t(`oc.${detailCampaign.campaignType}`) || detailCampaign.campaignType} />
              <DetailItem icon={<Tag className="w-3.5 h-3.5" />} label={txd('oc.discountStrength', '优惠力度', 'Discount')} value={detailCampaign.type === 'PERCENTAGE' ? `${detailCampaign.value}% OFF` : formatMoney(detailCampaign.value)} />
              <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.startAt')} value={formatDateTime(detailCampaign.startAt)} />
              <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.endAt')} value={formatDateTime(detailCampaign.endAt)} />
              <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label={t('oc.applicableBoutiques')} value={detailCampaign.applicableBoutiques || txd('oc.allStores', '全部门店', 'All boutiques')} />
            </div>

            {/* Audience */}
            <div className="p-3 rounded-lg bg-slate-50 border border-slate-200">
              <p className="text-sm font-medium text-slate-700 mb-2 flex items-center gap-1.5"><Target className="w-3.5 h-3.5" />{t('oc.audienceTargeting')}</p>
              <div className="flex flex-wrap gap-2">
                <Badge tone={detailCampaign.accessType === 'PUBLIC' ? 'default' : detailCampaign.accessType === 'VIP' ? 'warning' : detailCampaign.accessType === 'VIC' ? 'danger' : 'info'} className="text-xs">{t(`oc.${detailCampaign.accessType}`) || detailCampaign.accessType}</Badge>
                {(detailCampaign.targetAudience || txd('oc.defaultAudience', '新客, 老客, VIP', 'New, Existing, VIP')).split(',').map((tag: string) => (
                  <span key={tag.trim()} className="text-xs px-2 py-1 rounded-full bg-white border border-slate-200 text-slate-600">{tag.trim()}</span>
                ))}
              </div>
            </div>

            {/* Pre-sale */}
            {detailCampaign.preSale && (
              <div className="p-3 rounded-lg bg-amber-50 border border-amber-200">
                <p className="text-sm font-semibold text-status-warning mb-2">{txd('oc.preSaleRules', '预售规则', 'Pre-sale rules')}</p>
                <div className="grid grid-cols-2 gap-2 text-xs">
                  <DetailItem icon={<FileText className="w-3 h-3" />} label={t('oc.depositType')} value={detailCampaign.depositType === 'PERCENTAGE' ? t('oc.percentage') : t('oc.fixedAmount')} />
                  <DetailItem icon={<Tag className="w-3 h-3" />} label={t('oc.depositValue')} value={detailCampaign.depositType === 'PERCENTAGE' ? `${detailCampaign.depositValue}%` : formatMoney(detailCampaign.depositValue)} />
                  <DetailItem icon={<Clock className="w-3 h-3" />} label={t('oc.depositDueDays')} value={detailCampaign.depositDueDays != null ? `${detailCampaign.depositDueDays} ${txd('oc.days', '天', 'days')}` : undefined} />
                  <DetailItem icon={<Clock className="w-3 h-3" />} label={t('oc.finalPaymentDueDays')} value={detailCampaign.finalPaymentDueDays != null ? `${detailCampaign.finalPaymentDueDays} ${txd('oc.days', '天', 'days')}` : undefined} />
                </div>
              </div>
            )}

            {detailCampaign.description && (
              <div className="p-3 rounded-lg bg-slate-50 border border-slate-200">
                <p className="text-sm font-medium text-surface-secondary mb-1">{txd('oc.campaignDescription', '活动说明', 'Campaign description')}</p>
                <p className="text-xs text-surface-secondary">{detailCampaign.description}</p>
              </div>
            )}

            {/* CMS Display Info */}
            <div className="p-3 rounded-lg bg-surface-subtle border border-surface-border">
              <p className="text-sm font-semibold text-surface-ink mb-2">{t('oc.displaySettings')}</p>
              <div className="grid grid-cols-2 gap-2 text-xs">
                <DetailItem icon={<ImageIcon className="w-3 h-3" />} label={t('oc.coverImage')} value={detailCampaign.coverImage ? <a href={detailCampaign.coverImage} target="_blank" rel="noreferrer" className="text-primary-700 dark:text-status-info underline">{txd('oc.view', '查看', 'View')}</a> : '—'} />
                <DetailItem icon={<Link className="w-3 h-3" />} label={t('oc.cmsPageUrl')} value={detailCampaign.cmsPageUrl ? <a href={detailCampaign.cmsPageUrl} target="_blank" rel="noreferrer" className="text-primary-700 dark:text-status-info underline">{txd('oc.open', '打开', 'Open')}</a> : '—'} />
                <DetailItem icon={<Share2 className="w-3 h-3" />} label={t('oc.shareTitle')} value={detailCampaign.shareTitle || '—'} />
                <DetailItem icon={<Tag className="w-3 h-3" />} label={t('oc.tags')} value={detailCampaign.tags || '—'} />
                <DetailItem icon={<ArrowUpDown className="w-3 h-3" />} label={t('oc.sortOrder')} value={detailCampaign.sortOrder != null ? String(detailCampaign.sortOrder) : '—'} />
                <DetailItem icon={<Eye className="w-3 h-3" />} label={t('oc.displayStatus')} value={detailCampaign.displayStatus || 'VISIBLE'} />
                <DetailItem icon={<Users className="w-3 h-3" />} label={t('oc.viewCount')} value={fmtNumber(detailCampaign.viewCount)} />
                <DetailItem icon={<Users className="w-3 h-3" />} label={t('oc.enrollCount')} value={fmtNumber(detailCampaign.enrollCount)} />
              </div>
              {detailCampaign.featured && <Badge tone="warning" className="text-xs mt-2">{t('oc.featured')}</Badge>}
            </div>
          </div>
        )}
      </Modal>
    </div>
  )
}


function StoreTab() {
  const { t } = useTranslation()
  const txd = useTx()
  const [page, setPage] = useState(1)
  const pageSize = 10
  const { data, isLoading, isError, error, refetch, isFetching } = useQuery({
    queryKey: ['stores', page, pageSize],
    queryFn: () => storeApi.list({ page: page - 1, size: pageSize }),
    retry: false,
  })
  const allStores = data?.data || []
  const total = data?.total || allStores.length
  const stores = allStores.slice((page - 1) * pageSize, page * pageSize)

  const stats = {
    total,
    active: stores.filter((s: any) => s.active).length,
    inactive: stores.filter((s: any) => !s.active).length,
    pickup: stores.filter((s: any) => s.pickup).length,
  }

  return (
    <div className="space-y-4">
      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
        <Card className="p-3"><div className="text-xl font-bold text-surface-ink">{stats.total}</div><div className="text-xs text-surface-muted">{t('oc.totalStores')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-success">{stats.active}</div><div className="text-xs text-surface-muted">{t('oc.active')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-surface-muted">{stats.inactive}</div><div className="text-xs text-surface-muted">{t('oc.inactive')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-info">{stats.pickup}</div><div className="text-xs text-surface-muted">{t('oc.pickupEnabled')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
      </div>

      <div className="flex justify-end">
        <Button size="sm" variant="secondary" onClick={() => refetch()} loading={isFetching}>{t('common.refresh')}</Button>
      </div>

      {isError ? (
        <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-3 text-sm text-status-error flex flex-wrap items-center justify-between gap-2">
          <span>{apiErrorMessage(error, t, txd('oc.storesLoadFailed', '门店列表加载失败', 'Failed to load stores'))}</span>
          <Button size="sm" variant="secondary" onClick={() => refetch()}>{t('common.retry')}</Button>
        </div>
      ) : isLoading ? (
        <div className="flex items-center justify-center py-8 text-surface-muted"><Loader2 className="w-6 h-6 animate-spin mr-2" aria-hidden="true" />{t('common.loading')}</div>
      ) : (
        <div className="space-y-3">
          {stores.map((s: any) => (
            <div key={s.id} className="flex flex-wrap items-center gap-4 p-3 border border-surface-border rounded-lg hover:bg-surface-subtle/60">
              <div className="flex-1 min-w-0">
                <div className="flex items-center gap-2 flex-wrap">
                  <span className="font-medium text-sm text-surface-ink">{s.boutiqueCode}</span>
                  <Badge tone={s.active ? 'success' : 'danger'} size="sm">{s.active ? t('oc.active') : t('oc.inactive')}</Badge>
                  <span className="text-xs text-surface-muted">{s.name}</span>
                </div>
                <div className="text-xs text-surface-secondary mt-1">
                  {s.city}, {s.country} · {t('oc.leadTime')}: {s.leadTime}d · {t('oc.pickup')}: {s.pickup ? t('common.yes') : t('common.no')} · {t('oc.bsaod')}: {s.bsaod ? t('common.yes') : t('common.no')}
                </div>
              </div>
              <div className="text-xs">
                <Badge tone={s.active ? 'info' : 'default'} size="sm">{s.active ? t('oc.sapSynced') : t('oc.sapPending')}</Badge>
              </div>
            </div>
          ))}
          {stores.length === 0 && (
            <div className="flex flex-col items-center justify-center py-12 text-surface-muted">
              <span className="text-sm">{txd('oc.noStores', '暂无门店数据', 'No stores')}</span>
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
  const txd = useTx()
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['reservations', page, size],
    queryFn: () => reservationApi.list({ page, size }),
    retry: false,
  })
  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('oc.reservationNo'), dataIndex: 'reservationNo', key: 'reservationNo' },
    { title: t('oc.sku'), dataIndex: 'sku', key: 'sku' },
    { title: t('oc.warehouse'), dataIndex: 'warehouseCode', key: 'warehouseCode' },
    { title: t('oc.qty'), dataIndex: 'qty', key: 'qty' },
    { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
    { title: t('oc.status'), dataIndex: 'status', key: 'status', render: (s: string) => {
      const statusMap: Record<string, string> = { RESERVED: t('oc.reserved'), RELEASED: t('oc.released'), CONFIRMED: t('oc.confirmed') }
      return <Badge tone={s === 'RESERVED' ? 'info' : s === 'RELEASED' ? 'success' : 'warning'} size="sm">{statusMap[s] || s}</Badge>
    } },
    { title: t('oc.expires'), dataIndex: 'expiredAt', key: 'expiredAt', render: (v?: string) => formatDateTime(v) },
  ]
  return (
    <div className="space-y-4">
      <DataTable
        columns={columns}
        dataSource={data?.data || []}
        rowKey="id"
        loading={isLoading}
        error={isError ? apiErrorMessage(error, t, txd('oc.reservationsLoadFailed', '预留记录加载失败', 'Failed to load reservations')) : null}
        onRetry={() => refetch()}
        empty={<div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noReservations', '暂无预留记录', 'No reservations')}</div>}
        pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }}
      />
    </div>
  )
}

function InventoryTab() {
  const { t } = useTranslation()
  const txd = useTx()
  const [page, setPage] = useState(1)
  const pageSize = 10
  const { data: invData, isLoading: invLoading, isError, error, refetch } = useQuery({
    queryKey: ['inventory', page, pageSize],
    queryFn: () => inventoryApi.list({ page: page - 1, size: pageSize }),
    retry: false,
  })
  const { data: resData } = useQuery({ queryKey: ['reservations'], queryFn: () => reservationApi.list(), retry: false })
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
    <div className="space-y-4">
      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
        <Card className="p-3"><div className="text-xl font-bold text-surface-ink">{stats.totalSkus}</div><div className="text-xs text-surface-muted">{t('oc.totalSkus')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-success">{stats.totalAvailable}</div><div className="text-xs text-surface-muted">{t('oc.available')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-warning">{stats.totalReserved}</div><div className="text-xs text-surface-muted">{t('oc.reserved')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
        <Card className="p-3"><div className="text-xl font-bold text-status-error">{stats.totalLocked}</div><div className="text-xs text-surface-muted">{t('oc.locked')} · {txd('oc.currentPageOnly', '当前页', 'current page')}</div></Card>
      </div>

      <Card className="p-5">
        <div className="flex flex-wrap items-center justify-between gap-2 mb-4">
          <h3 className="text-sm font-semibold text-surface-ink">{t('oc.inventorySyncOrchestration')}</h3>
          <Button size="sm" variant="secondary" onClick={() => refetch()} loading={invLoading}>{t('common.refresh')}</Button>
        </div>
        {isError ? (
          <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error flex flex-wrap items-center justify-between gap-2">
            <span>{apiErrorMessage(error, t, txd('oc.inventoryLoadFailed', '库存列表加载失败', 'Failed to load inventory'))}</span>
            <Button size="sm" variant="secondary" onClick={() => refetch()}>{t('common.retry')}</Button>
          </div>
        ) : invLoading ? (
          <div className="flex items-center justify-center py-8 text-surface-muted"><Loader2 className="w-6 h-6 animate-spin mr-2" aria-hidden="true" />{t('common.loading')}</div>
        ) : inventory.length === 0 ? (
          <div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noInventory', '暂无库存记录', 'No inventory records')}</div>
        ) : (
          <div className="space-y-3">
            {inventory.map((item: any) => (
              <div key={item.id} className="flex flex-wrap items-center gap-4 p-3 border border-surface-border rounded-lg hover:bg-surface-subtle/60">
                <div className="flex-1 min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-medium text-sm text-surface-ink">{item.sku}</span>
                    <span className="text-xs text-surface-muted">{item.warehouseCode}</span>
                  </div>
                  <div className="text-xs text-surface-secondary mt-1">
                    {t('oc.available')}: <span className="font-medium text-status-success">{item.availableQty}</span>
                    {' · '}{t('oc.reserved')}: <span className="font-medium text-status-warning">{item.reservedQty}</span>
                    {' · '}{t('oc.locked')}: <span className="font-medium text-status-error">{item.lockedQty}</span>
                    {' · '}{t('oc.total')}: <span className="font-medium">{(item.availableQty || 0) + (item.reservedQty || 0) + (item.lockedQty || 0)}</span>
                  </div>
                </div>
                <Badge tone="info" size="sm">{txd('oc.inventoryServiceData', '库存服务数据', 'Inventory service data')}</Badge>
              </div>
            ))}
          </div>
        )}
        <Pagination current={page} pageSize={pageSize} total={total} onChange={setPage} />
      </Card>

      {reservations.length > 0 && (
        <Card className="p-5">
          <h3 className="text-sm font-semibold text-surface-ink mb-4">{t('oc.reservationRecords')}</h3>
          <div className="space-y-2">
            {reservations.slice(0, 5).map((r: any) => (
              <div key={r.id} className="flex flex-wrap items-center gap-3 text-sm p-2 border border-surface-border rounded">
                <Badge tone={r.status === 'RESERVED' ? 'info' : r.status === 'RELEASED' ? 'success' : 'default'} size="sm">
                  {r.status === 'RESERVED' ? t('oc.reserved') : r.status === 'RELEASED' ? t('oc.released') : r.status === 'CONFIRMED' ? t('oc.confirmed') : r.status}
                </Badge>
                <span className="font-mono text-xs">{r.reservationNo}</span>
                <span className="text-surface-secondary">{r.sku} x{r.qty}</span>
                <span className="text-xs text-surface-muted ml-auto">{r.orderNo}</span>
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
  const txd = useTx()
  const qc = useQueryClient()
  const canHandle = usePermission('oc:payment:handle')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const [status, setStatus] = useState('')
  const [actionModal, setActionModal] = useState<{ open: boolean; type: 'confirm' | 'adjust' | 'close'; row: any } | null>(null)
  const [remark, setRemark] = useState('')
  const [actionError, setActionError] = useState<string | null>(null)

  const { data, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['reconciliation', page, size, status],
    queryFn: () => reconciliationApi.list({ page, size, status: status || undefined }),
    retry: false,
  })

  const onActionError = (err: any) => {
    const msg = apiErrorMessage(err, t, 'errors.unknown')
    setActionError(msg)
    toast.error(msg)
  }
  const confirmMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.confirm(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliation'] }); setActionModal(null); setRemark(''); setActionError(null); toast.success(t('oc.discrepancyConfirmed')) }, onError: onActionError })
  const adjustMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.adjust(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliation'] }); setActionModal(null); setRemark(''); setActionError(null); toast.success(t('oc.recordAdjusted')) }, onError: onActionError })
  const closeMut = useMutation({ mutationFn: ({ id, remark }: any) => reconciliationApi.close(id, remark), onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliation'] }); setActionModal(null); setRemark(''); setActionError(null); toast.success(t('oc.recordClosed')) }, onError: onActionError })

  const busy = confirmMut.isPending || adjustMut.isPending || closeMut.isPending

  const openAction = (row: any, type: 'confirm' | 'adjust' | 'close') => {
    setActionModal({ open: true, type, row })
    setRemark('')
    setActionError(null)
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
    if (!canHandle) return <span className="text-xs text-surface-muted">{txd('oc.readOnly', '只读', 'Read-only')}</span>
    const btns: React.ReactNode[] = []
    if (row.status === 'DISCREPANCY') {
      btns.push(<Button key="confirm" size="sm" variant="secondary" onClick={() => openAction(row, 'confirm')} disabled={busy}><CheckCircle className="w-3.5 h-3.5 mr-1" aria-hidden="true" />{t('oc.confirmDiff')}</Button>)
    }
    if (row.status === 'CONFIRMED') {
      btns.push(<Button key="adjust" size="sm" variant="secondary" onClick={() => openAction(row, 'adjust')} disabled={busy}><Wrench className="w-3.5 h-3.5 mr-1" aria-hidden="true" />{t('oc.adjustAccount')}</Button>)
    }
    if (row.status === 'ADJUSTED' || row.status === 'MATCHED') {
      btns.push(<Button key="close" size="sm" variant="secondary" onClick={() => openAction(row, 'close')} disabled={busy}><Lock className="w-3.5 h-3.5 mr-1" aria-hidden="true" />{t('oc.closeAccount')}</Button>)
    }
    return <div className="flex items-center gap-2 flex-wrap">{btns}</div>
  }

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('ic.reconciliationNo'), dataIndex: 'reconciliationNo', key: 'reconciliationNo' },
    { title: t('ic.channel'), dataIndex: 'channel', key: 'channel' },
    { title: t('ic.adapter'), dataIndex: 'adapterVendor', key: 'adapterVendor', render: (v: string) => v ? <a href={`/ic/landscape?tab=adapters&detail=${v}`} className="text-primary-700 dark:text-status-info hover:underline text-sm break-all">{v}</a> : '-' },
    { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
    { title: t('ic.platform'), dataIndex: 'platformAmount', key: 'platformAmount', render: (v: number) => formatMoney(v) },
    { title: t('ic.channelAmt'), dataIndex: 'channelAmount', key: 'channelAmount', render: (v: number) => formatMoney(v) },
    { title: t('ic.diff'), dataIndex: 'diffAmount', key: 'diffAmount', render: (v: number) => <span className={v !== 0 ? 'text-status-error font-medium' : ''}>{formatMoney(v)}</span> },
    { title: t('ic.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone={statusTone(s) as any} size="sm">{s}</Badge> },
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
      <div className="space-y-3">
        {!canHandle && (
          <div role="status" className="rounded-lg border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
            {txd('oc.financeReadOnlyHint', '当前角色只读：需要 oc:payment:handle 才能确认、调账或关账。', 'Read-only: oc:payment:handle is required to confirm, adjust or close records.')}
          </div>
        )}
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div className="w-full sm:w-64">
            <Input label={t('oc.status')} aria-label={t('oc.filterByStatus')} placeholder={t('oc.filterByStatus')} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0) }} />
          </div>
          <div className="flex items-center gap-2">
            <Button size="sm" variant="secondary" onClick={() => refetch()} loading={isLoading}>{t('common.refresh')}</Button>
            <button type="button" onClick={() => downloadCSV('reconciliation.csv', data?.data || [], [
              { key: 'id', label: t('oc.id') }, { key: 'reconciliationNo', label: t('oc.reconciliationNo') }, { key: 'status', label: t('oc.status') },
              { key: 'channel', label: t('oc.channel') }, { key: 'amount', label: t('oc.amount') }, { key: 'difference', label: t('oc.difference') }, { key: 'createdAt', label: t('oc.createdAt') }
            ])} className="text-xs min-h-[36px] text-surface-secondary hover:text-surface-ink font-medium flex items-center gap-1 border border-surface-border rounded-lg px-3 py-1.5 hover:bg-surface-subtle">
              <Download className="w-3 h-3" aria-hidden="true" />{t('oc.export')}
            </button>
          </div>
        </div>
        <DataTable
          columns={columns}
          dataSource={data?.data || []}
          rowKey="id"
          loading={isLoading}
          error={isError ? apiErrorMessage(error, t, txd('oc.reconciliationLoadFailed', '对账记录加载失败', 'Failed to load reconciliation records')) : null}
          onRetry={() => refetch()}
          empty={<div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noReconciliation', '暂无对账记录', 'No reconciliation records')}</div>}
          pagination={data ? { current: page + 1, pageSize: size, total: data.total, onChange: (p) => setPage(p - 1) } : undefined}
        />
      </div>
      <Modal open={!!actionModal?.open} title={actionTitle()} onClose={() => { if (!busy) { setActionModal(null); setRemark(''); setActionError(null) } }} size="md" busy={busy} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => { setActionModal(null); setRemark(''); setActionError(null) }} disabled={busy}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleAction} loading={busy}>{t('common.submit')}</Button>
        </div>
      }>
        <div className="space-y-3">
          {actionError && (
            <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{actionError}</div>
          )}
          <Input label={t('oc.remark')} value={remark} onChange={e => setRemark(e.target.value)} placeholder={t('oc.remarkPlaceholder')} disabled={busy} />
        </div>
      </Modal>
    </>
  )
}

function DiscrepancyTab() {
  const { t } = useTranslation()
  const txd = useTx()
  const qc = useQueryClient()
  const canHandle = usePermission('oc:payment:handle')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['reconciliationDiscrepancy', page, size],
    queryFn: () => reconciliationApi.list({ page, size, status: 'DISCREPANCY' }),
    retry: false,
  })
  const [confirmModal, setConfirmModal] = useState<{ open: boolean; row: any } | null>(null)
  const [disableAdapter, setDisableAdapter] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)

  const confirmMut = useMutation({
    mutationFn: ({ id, remark }: any) => reconciliationApi.confirm(id, remark),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['reconciliationDiscrepancy'] }); toast.success(t('oc.discrepancyConfirmed')) },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'errors.unknown')
      setActionError(msg)
      toast.error(msg)
    },
  })
  const disableAdapterMut = useMutation({
    mutationFn: ({ vendor }: any) => adapterApi.update(vendor, { active: false, healthStatus: 'DOWN' }),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['adapters'] }); qc.invalidateQueries({ queryKey: ['adaptersDash'] }) },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'errors.unknown')
      setActionError(msg)
      toast.error(msg)
    },
  })
  const discrepancies = data?.data || []
  const busy = confirmMut.isPending || disableAdapterMut.isPending

  const handleConfirm = () => {
    if (!confirmModal?.row) return
    const row = confirmModal.row
    setActionError(null)
    confirmMut.mutate({ id: row.id, remark: '' }, {
      onSuccess: () => {
        if (disableAdapter && row.adapterVendor) {
          disableAdapterMut.mutate({ vendor: row.adapterVendor })
        }
        setConfirmModal(null)
        setDisableAdapter(false)
      },
    })
  }

  return (
    <>
      {!canHandle && (
        <div role="status" className="mb-3 rounded-lg border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          {txd('oc.financeReadOnlyHint', '当前角色只读：需要 oc:payment:handle 才能确认差异。', 'Read-only: oc:payment:handle is required to confirm discrepancies.')}
        </div>
      )}
      <DataTable
        columns={[
          { title: t('ic.reconciliationNo'), dataIndex: 'reconciliationNo', key: 'reconciliationNo' },
          { title: t('ic.channel'), dataIndex: 'channel', key: 'channel' },
          { title: t('ic.adapter'), dataIndex: 'adapterVendor', key: 'adapterVendor', render: (v: string) => v ? <a href={`/ic/landscape?tab=adapters&detail=${v}`} className="text-primary-700 dark:text-status-info hover:underline text-sm break-all">{v}</a> : '-' },
          { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
          { title: t('ic.diff'), dataIndex: 'diffAmount', key: 'diffAmount', render: (v: number) => <span className="text-status-error font-medium">{formatMoney(v)}</span> },
          { title: t('ic.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone="danger" size="sm">{s}</Badge> },
          { title: t('ic.time'), dataIndex: 'createdAt', key: 'createdAt', render: (v?: string) => formatDateTime(v) },
          {
            title: t('sc.actions'),
            key: 'actions',
            render: (_: any, row: any) => canHandle ? (
              <Button size="sm" variant="secondary" onClick={() => { setConfirmModal({ open: true, row }); setDisableAdapter(false); setActionError(null) }} disabled={busy}>
                <CheckCircle className="w-3.5 h-3.5 mr-1" aria-hidden="true" />{t('oc.confirmDiff')}
              </Button>
            ) : null,
          },
        ]}
        dataSource={discrepancies}
        rowKey="id"
        loading={isLoading}
        error={isError ? apiErrorMessage(error, t, txd('oc.discrepancyLoadFailed', '差异工单加载失败', 'Failed to load discrepancies')) : null}
        onRetry={() => refetch()}
        empty={<div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noDiscrepancy', '暂无差异工单', 'No discrepancies')}</div>}
        pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }}
      />
      <Modal
        open={!!confirmModal?.open}
        title={`${t('oc.confirmDiff')} - #${confirmModal?.row?.reconciliationNo || ''}`}
        onClose={() => { if (!busy) { setConfirmModal(null); setDisableAdapter(false); setActionError(null) } }}
        size="md"
        busy={busy}
        footer={
          <div className="flex justify-end gap-2">
            <Button size="sm" variant="secondary" onClick={() => { setConfirmModal(null); setDisableAdapter(false); setActionError(null) }} disabled={busy}>{t('common.cancel')}</Button>
            <Button size="sm" onClick={handleConfirm} loading={busy}>{t('common.confirm')}</Button>
          </div>
        }
      >
        <div className="space-y-4">
          {actionError && (
            <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{actionError}</div>
          )}
          <p className="text-sm text-surface-secondary">{t('oc.confirmDiffDesc')}</p>
          {confirmModal?.row?.adapterVendor && (
            <div className="flex items-center gap-3 p-3 bg-status-warning-bg rounded-lg border border-status-warning-border">
              <Switch checked={disableAdapter} onChange={setDisableAdapter} disabled={busy} aria-label={t('oc.disableAdapter')} />
              <div>
                <p className="text-sm font-medium text-surface-ink">{t('oc.disableAdapter')}</p>
                <p className="text-xs text-surface-muted break-all">{confirmModal.row.adapterVendor} {t('oc.disableAdapterDesc')}</p>
              </div>
            </div>
          )}
        </div>
      </Modal>
    </>
  )
}

function AfterSalesDomainTab() {
  const { t } = useTranslation()
  const [searchParams, setSearchParams] = useSearchParams()
  const tabParam = searchParams.get('tab')
  const subTab: 'tickets' | 'returns' = tabParam === 'returns' ? 'returns' : 'tickets'
  const setSubTab = (key: 'tickets' | 'returns') => {
    const next = new URLSearchParams(searchParams)
    if (key === 'tickets') next.delete('tab')
    else next.set('tab', key)
    setSearchParams(next, { replace: true })
  }
  const tabs = [
    { key: 'tickets' as const, label: t('oc.tabAfterSalesTickets') },
    { key: 'returns' as const, label: t('oc.tabReturnRefund') },
  ]
  return (
    <div className="space-y-4">
      <div role="tablist" aria-label={t('oc.title')} className="flex flex-wrap border-b border-surface-border">
        {tabs.map(tab => (
          <button
            key={tab.key}
            type="button"
            role="tab"
            aria-selected={subTab === tab.key}
            onClick={() => setSubTab(tab.key)}
            className={`min-h-[40px] px-4 py-2 text-sm font-medium border-b-2 transition-colors ${
              subTab === tab.key ? 'border-primary-600 text-primary-700 dark:text-status-info' : 'border-transparent text-surface-secondary hover:text-surface-ink'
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

function TradingDomainTab() {
  const { t } = useTranslation()
  const [searchParams, setSearchParams] = useSearchParams()
  const tabParam = searchParams.get('tab')
  const subTab: 'orders' | 'payments' | 'risk-review' =
    tabParam === 'payments' || tabParam === 'risk-review' ? tabParam : 'orders'
  const setSubTab = (key: 'orders' | 'payments' | 'risk-review') => {
    const next = new URLSearchParams(searchParams)
    if (key === 'orders') next.delete('tab')
    else next.set('tab', key)
    setSearchParams(next, { replace: true })
  }
  const tabs = [
    { key: 'orders' as const, label: t('oc.tabOrders') },
    { key: 'payments' as const, label: t('oc.tabPayments') },
    { key: 'risk-review' as const, label: t('oc.tabRiskReview') },
  ]
  return (
    <div className="space-y-4">
      <div role="tablist" aria-label={t('oc.tradingDomainTitle')} className="flex flex-wrap border-b border-surface-border">
        {tabs.map(tab => (
          <button
            key={tab.key}
            type="button"
            role="tab"
            aria-selected={subTab === tab.key}
            onClick={() => setSubTab(tab.key)}
            className={`min-h-[40px] px-4 py-2 text-sm font-medium border-b-2 transition-colors ${
              subTab === tab.key ? 'border-primary-600 text-primary-700 dark:text-status-info' : 'border-transparent text-surface-secondary hover:text-surface-ink'
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>
      {subTab === 'orders' && <OrderTab />}
      {subTab === 'payments' && <PermissionGuard permission="oc:payment:view"><PaymentTab /></PermissionGuard>}
      {subTab === 'risk-review' && <RiskReviewTab />}
    </div>
  )
}

function FinanceDomainTab() {
  const { t } = useTranslation()
  const [searchParams, setSearchParams] = useSearchParams()
  const tabParam = searchParams.get('tab')
  const subTab: 'reconciliation' | 'discrepancy' = tabParam === 'discrepancy' ? 'discrepancy' : 'reconciliation'
  const setSubTab = (key: 'reconciliation' | 'discrepancy') => {
    const next = new URLSearchParams(searchParams)
    if (key === 'reconciliation') next.delete('tab')
    else next.set('tab', key)
    setSearchParams(next, { replace: true })
  }
  const tabs = [
    { key: 'reconciliation' as const, label: t('oc.tabReconciliation') },
    { key: 'discrepancy' as const, label: t('oc.tabDiscrepancy') },
  ]
  return (
    <div className="space-y-4">
      <div role="tablist" aria-label={t('oc.financeDomainTitle')} className="flex flex-wrap border-b border-surface-border">
        {tabs.map(tab => (
          <button
            key={tab.key}
            type="button"
            role="tab"
            aria-selected={subTab === tab.key}
            onClick={() => setSubTab(tab.key)}
            className={`min-h-[40px] px-4 py-2 text-sm font-medium border-b-2 transition-colors ${
              subTab === tab.key ? 'border-primary-600 text-primary-700 dark:text-status-info' : 'border-transparent text-surface-secondary hover:text-surface-ink'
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

export default function OCPage() {
  const { t } = useTranslation()
  const tx = useTx()
  const location = useLocation()
  const navigate = useNavigate()
  const segments = location.pathname.split('/').filter(Boolean)
  const activeTab = segments[1] || 'orders'

  if (segments[0] !== 'oc' || segments.length === 0) {
    return <Navigate to="/oc/orders" replace />
  }
  if (segments.length === 1) {
    return <Navigate to="/oc/orders" replace />
  }
  if (activeTab === 'orders' && segments.length >= 3) {
    return <OrderDetail />
  }

  const headerConfig: Record<string, { title: string; subtitle: string; permission: string }> = {
    orders: {
      title: t('menu.orderMgmt'),
      subtitle: tx('oc.tradingDomainSubtitle', '管理订单全生命周期、支付状态及风控复核', 'Manage order lifecycle, payment status and risk review'),
      permission: 'oc:order:view',
    },
    'risk-review': {
      title: t('menu.riskReview'),
      subtitle: tx('oc.riskReviewUnifiedSubtitle', '统一风控待办：PENDING_REVIEW / RISK_REVIEW / RISK_UNAVAILABLE', 'Unified risk queue: PENDING_REVIEW / RISK_REVIEW / RISK_UNAVAILABLE'),
      permission: 'oc:order:view',
    },
    products: {
      title: t('menu.productMgmt'),
      subtitle: t('oc.productInventorySubtitle'),
      permission: 'oc:order:view',
    },
    customers: {
      title: t('menu.customerMgmt'),
      subtitle: tx('oc.customerMgmtSubtitle', '查看客户主数据、会员等级与同步状态', 'View customer master data, tiers and sync status'),
      permission: 'oc:customer:view',
    },
    campaigns: {
      title: t('menu.campaignMgmt'),
      subtitle: t('oc.campaignRuleSubtitle'),
      permission: 'oc:order:view',
    },
    aftersales: {
      title: t('menu.afterSalesMgmt'),
      subtitle: t('oc.afterSalesDomainSubtitle'),
      permission: 'oc:care:view',
    },
    returns: {
      title: t('oc.returnRefundTitle'),
      subtitle: t('oc.returnRefundSubtitle'),
      permission: 'oc:care:view',
    },
    stores: {
      title: t('menu.storeMgmt'),
      subtitle: t('oc.storeSyncSubtitle'),
      permission: 'oc:order:view',
    },
    reservations: {
      title: t('oc.reservationTitle'),
      subtitle: t('oc.reservationSubtitle'),
      permission: 'oc:inventory:view',
    },
    payments: {
      title: t('menu.paymentMgmt'),
      subtitle: t('oc.financeDomainSubtitle'),
      permission: 'oc:payment:view',
    },
    inventory: {
      title: t('oc.inventorySyncTitle'),
      subtitle: t('oc.inventorySyncSubtitle'),
      permission: 'oc:inventory:view',
    },
    reconciliation: {
      title: t('oc.reconciliationTitle'),
      subtitle: t('oc.reconciliationSubtitle'),
      permission: 'oc:payment:view',
    },
    discrepancy: {
      title: t('oc.discrepancyTitle'),
      subtitle: t('oc.discrepancySubtitle'),
      permission: 'oc:payment:view',
    },
  }

  const config = headerConfig[activeTab]
  if (!config) {
    return (
      <div className="space-y-4">
        <PageState
          state="empty"
          title={tx('oc.notFoundTitle', '页面不存在', 'Page not found')}
          description={tx('oc.notFoundDesc', '该 OC 子页面不存在或已迁移，请从菜单进入。', 'This OC sub-page does not exist or has moved; use the navigation menu.')}
        />
        <div className="flex justify-center">
          <Button size="sm" variant="secondary" onClick={() => navigate('/oc/orders', { replace: true })}>
            {tx('oc.backToOrders', '返回订单列表', 'Back to orders')}
          </Button>
        </div>
      </div>
    )
  }

  return (
    <div className="space-y-4">
      <PageHeader title={config.title} subtitle={config.subtitle} breadcrumb={t('menu.commerce')} />
      <Card>
        <PermissionGuard permission={config.permission}>
          {activeTab === 'orders' && <TradingDomainTab />}
          {activeTab === 'risk-review' && <RiskReviewTab />}
          {activeTab === 'products' && <ProductTab />}
          {activeTab === 'customers' && <CustomerTab />}
          {activeTab === 'campaigns' && <CampaignTab />}
          {activeTab === 'aftersales' && <AfterSalesDomainTab />}
          {activeTab === 'returns' && <ReturnRefundTab />}
          {activeTab === 'stores' && <StoreTab />}
          {activeTab === 'reservations' && <ReservationTab />}
          {activeTab === 'payments' && <FinanceDomainTab />}
          {activeTab === 'inventory' && <InventoryTab />}
          {activeTab === 'reconciliation' && <ReconciliationTab />}
          {activeTab === 'discrepancy' && <DiscrepancyTab />}
        </PermissionGuard>
      </Card>
    </div>
  )
}
