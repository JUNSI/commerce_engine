import NativeSelect from '@/components/ui/NativeSelect'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useState, useEffect, useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate, useSearchParams, Navigate } from 'react-router-dom'
import { CheckCircle, Loader2, Download, Eye, Wrench, Lock, Package, Calendar, Tag, Hash, FileText, Layers, AlertCircle, CheckCircle2, Clock, User, ShieldAlert, Users, Crown, Sparkles, Gift, Diamond, BarChart3, Target, RefreshCw, ImageIcon, Link, Share2, ArrowUpDown, Phone, Mail, Store } from 'lucide-react'
import { usePermission } from '@/hooks/usePermission'
import { customerApi, productApi, campaignApi, storeApi, reservationApi, inventoryApi, reconciliationApi, adapterApi, crmApi, integrationApi, inventoryReservationAdminApi, customizationApi } from '@/services/api'
import { useModuleAvailability } from '@/hooks/useModuleAvailability'
import OrderDetail from './OrderDetail'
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
import EmptyState from '@/components/EmptyState'

function ProductTab() {
  const { t } = useTranslation()
  const tx = (key: string, _fallback?: string) => t(key)
  const txd = useTx()
  const canSyncProduct = usePermission('ic:adapter:config')
  const qc = useQueryClient()
  const [statusFilter, setStatusFilter] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [modalOpen, setModalOpen] = useState(false)
  const [selectedProduct, setSelectedProduct] = useState<any>(null)
  const [detailTab, setDetailTab] = useState<'info' | 'inventory' | 'reservations' | 'customization'>('info')
  const [customValues, setCustomValues] = useState<Record<string, string>>({})
  const [customResult, setCustomResult] = useState<any>(null)
  const [customError, setCustomError] = useState<string | null>(null)
  const pageSize = 10
  const { data: moduleAvailability } = useModuleAvailability()
  const customizationEnabled = moduleAvailability?.customization === true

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
  const customOptionsQuery = useQuery({
    queryKey: ['customization-options', selectedProduct?.sku],
    queryFn: () => customizationApi.options(selectedProduct!.sku),
    enabled: modalOpen && detailTab === 'customization' && customizationEnabled && Boolean(selectedProduct?.sku),
    retry: false,
  })
  const customActionMut = useMutation({
    mutationFn: (action: 'validate' | 'confirm' | 'compensate') => {
      if (action === 'validate') {
        return customizationApi.validate({ sku: selectedProduct?.sku, customization: customValues, attachments: [] })
      }
      if (action === 'confirm') {
        return customizationApi.confirm({ requestNo: customResult?.requestNo, contentHash: customResult?.contentHash })
      }
      return customizationApi.compensate(customResult?.requestNo, { reason: 'OMS_REJECTED' })
    },
    onSuccess: (data) => {
      setCustomResult(data)
      setCustomError(null)
      toast.success(t('oc.customizationActionDone', { defaultValue: 'Customization action completed' }))
    },
    onError: (err: any) => {
      const message = apiErrorMessage(err, t, 'oc.customizationActionFailed')
      setCustomError(message)
      toast.error(message)
    },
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
    if (available === 0 && reserved === 0) return { label: t('oc.outOfStock'), tone: 'danger' as const, cls: 'text-status-error' }
    if (available <= 2) return { label: t('oc.lowStock'), tone: 'warning' as const, cls: 'text-status-warning' }
    if (available < reserved) return { label: t('oc.overReserved'), tone: 'danger' as const, cls: 'text-status-error' }
    return { label: t('oc.inStock'), tone: 'success' as const, cls: 'text-status-success' }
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

  const columns = [
    { title: 'SKU', key: 'sku', dataIndex: 'sku', render: (v: string) => <span className="font-medium text-surface-ink text-xs font-mono">{v}</span> },
    { title: t('oc.name'), key: 'name', dataIndex: 'name', render: (v: string) => <span className="text-sm">{v}</span> },
    { title: t('oc.category'), key: 'category', dataIndex: 'category', render: (v?: string) => v || '—' },
    { title: t('oc.price'), key: 'price', dataIndex: 'price', render: (v: number) => <span className="font-medium">{formatMoney(v)}</span> },
    { title: t('oc.status'), key: 'status', dataIndex: 'status', render: (v: string) => statusBadge(v) },
    { title: t('oc.skuInventory'), key: 'inventory', render: (_: any, r: any) => {
      const s = getInvSummaryFromProduct(r)
      const h = getHealth(r)
      if (s.count === 0) return <span className="text-xs text-surface-muted">—</span>
      return (
        <div className="text-xs">
          <div className="flex gap-2">
            <span className="text-status-success">{t('oc.availableQty')}: {s.available}</span>
            <span className="text-status-warning">{t('oc.reservedQty')}: {s.reserved}</span>
          </div>
          <span className={`font-medium ${h.cls}`}>{h.label}</span>
        </div>
      )
    }},
  ]

  const openDetail = (p: any) => { setSelectedProduct(p); setDetailTab('info'); setModalOpen(true); setCustomValues({}); setCustomResult(null); setCustomError(null) }

  const getBrandColor = (brand?: string) => {
    if (!brand) return 'bg-surface-border'
    const colors = ['bg-status-error-bg text-status-error','bg-status-warning-bg text-status-warning','bg-status-warning-bg text-status-warning','bg-status-success-bg text-status-success','bg-status-success-bg text-status-success','bg-status-info-bg text-status-info','bg-status-info-bg text-status-info','bg-status-info-bg text-status-info','bg-status-info-bg text-status-info','bg-status-info-bg text-status-info','bg-status-info-bg text-status-info','bg-status-error-bg text-status-error']
    let hash = 0; for (let i = 0; i < brand.length; i++) hash = brand.charCodeAt(i) + ((hash << 5) - hash)
    return colors[Math.abs(hash) % colors.length]
  }

  const syncStatusConfig = (p: any) => {
    const s = getSyncStatus(p)
    if (s === 'SYNCED') return { icon: <CheckCircle2 className="w-5 h-5" />, tone: 'text-status-success bg-status-success-bg border-status-success-border', title: tx('oc.synced'), desc: tx('oc.syncedDesc') }
    if (s === 'PENDING') return { icon: <Clock className="w-5 h-5" />, tone: 'text-status-warning bg-status-warning-bg border-status-warning-border', title: tx('oc.pendingSync'), desc: tx('oc.pendingDesc') }
    return { icon: <AlertCircle className="w-5 h-5" />, tone: 'text-status-error bg-status-error-bg border-status-error-border', title: tx('oc.diffDetected'), desc: tx('oc.diffDesc') }
  }

  const invItemsForSku = selectedProduct ? (invBySku[selectedProduct.sku] || []) : []
  const resItemsForSku = selectedProduct ? (resBySku[selectedProduct.sku] || []) : []

  return (
    <div className="space-y-6">
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
        {txd('oc.productReadOnlySource')}
      </div>
      <div className="flex flex-wrap items-end gap-3">
        <div className="w-full sm:w-44">
          <NativeSelect aria-label={t('oc.status')} value={statusFilter} onChange={e => { setStatusFilter(e.target.value); setPage(1) }} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
            <option value="">{t('oc.allStatus')}</option><option value="ACTIVE">{t('oc.active')}</option><option value="INACTIVE">{t('oc.inactive')}</option>
          </NativeSelect>
        </div>
        <div className="w-full sm:w-72">
          <Input aria-label={t('oc.searchProducts')} placeholder={t('oc.searchProducts')} value={search} onChange={e => setSearch(e.target.value)} />
        </div>
        {search !== debouncedSearch && (<span className="text-xs text-surface-muted flex items-center gap-1"><Loader2 className="w-3 h-3 animate-spin" />{t('common.searching')}</span>)}
      </div>

      <DataTable columns={columns} dataSource={products} rowKey="id" loading={isLoading}
        error={isError ? apiErrorMessage(error, t, txd('oc.productsLoadFailed')) : null}
        onRetry={() => refetch()}
        empty={<EmptyState variant="empty" compact title={txd('oc.noProducts')} description={txd('oc.noProductsDesc')} />}
        pagination={{ current: page, pageSize, total, onChange: setPage }} onRowClick={openDetail} />

      <Drawer open={modalOpen} onClose={() => setModalOpen(false)} title={selectedProduct?.name || t('oc.productDetail')} width={720}>
        {selectedProduct ? (
          <div className="space-y-4">
            {/* Tabs */}
            <div className="flex border-b border-surface-border">
              {[{k:'info',l:t('oc.tabProductInfo')},{k:'inventory',l:t('oc.tabInventory')},{k:'reservations',l:t('oc.tabReservations')},{k:'customization',l:t('oc.tabCustomization',{defaultValue:'Customization'})}].map(tab => (
                <button key={tab.k} type="button" aria-pressed={detailTab === tab.k} onClick={() => setDetailTab(tab.k as any)} className={`min-h-[40px] px-4 py-2 text-sm font-medium border-b-2 transition-colors ${detailTab===tab.k?'border-primary-600 text-status-info':'border-transparent text-surface-secondary hover:text-surface-ink'}`}>{tab.l}</button>
              ))}
            </div>

            {/* Info Tab */}
            {detailTab === 'info' && (
              <div className="space-y-5">
                <div className="flex gap-4">
                  <div className="w-28 h-28 rounded-md bg-surface-subtle border border-surface-border flex items-center justify-center flex-shrink-0">
                    {selectedProduct.imageUrl ? <img src={selectedProduct.imageUrl} alt={selectedProduct.name} className="w-full h-full object-cover rounded-md" /> : <div className="flex flex-col items-center gap-1 text-surface-muted"><Package className="w-8 h-8" /><span className="text-xs">{tx('oc.noImage')}</span></div>}
                  </div>
                  <div className="flex-1 min-w-0 space-y-2">
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className="text-xs font-mono text-surface-muted bg-surface-subtle px-2 py-0.5 rounded">{selectedProduct.sku}</span>
                      {selectedProduct.brand && <span className={`text-xs font-medium px-2 py-0.5 rounded ${getBrandColor(selectedProduct.brand)}`}>{selectedProduct.brand}</span>}
                      {statusBadge(selectedProduct.status)}{syncBadge(getSyncStatus(selectedProduct))}
                    </div>
                    <h4 className="text-base font-semibold text-surface-ink truncate">{selectedProduct.name}</h4>
                    <p className="text-xl font-bold text-surface-ink">{formatMoney(selectedProduct.price)}</p>
                  </div>
                </div>
                {(() => { const cfg = syncStatusConfig(selectedProduct); return <div className={`flex items-start gap-3 p-3 rounded-md border ${cfg.tone}`}>{cfg.icon}<div><p className="text-sm font-semibold">{cfg.title}</p><p className="text-xs opacity-80 mt-0.5">{cfg.desc}</p></div></div> })()}
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label="SPU ID" value={selectedProduct.spuId} mono />
                  <DetailItem icon={<Layers className="w-3.5 h-3.5" />} label={t('oc.category')} value={selectedProduct.category} />
                  <DetailItem icon={<Tag className="w-3.5 h-3.5" />} label={t('oc.tags')} value={selectedProduct.tags} />
                  <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label={t('oc.description')} value={selectedProduct.description} />
                  <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label={t('oc.attributes')} value={selectedProduct.attributes} mono />
                  <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.createdAt')} value={formatDateTime(selectedProduct.createdAt)} />
                  <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.updatedAt')} value={formatDateTime(selectedProduct.updatedAt)} />
                </div>

                {/* Luxury Features */}
                {selectedProduct.serialNumber && (
                  <div className="border border-surface-border rounded-md p-3">
                    <p className="text-sm font-semibold text-surface-ink mb-2">{t('oc.luxuryFeatures')}</p>
                    <div className="grid grid-cols-2 gap-2 text-xs">
                      <div className="p-2 rounded bg-surface-subtle">
                        <div className="text-xs text-surface-muted">{t('oc.serialNumber')}</div>
                        <div className="font-mono text-surface-secondary">{selectedProduct.serialNumber}</div>
                      </div>
                      <div className="p-2 rounded bg-surface-subtle">
                        <div className="text-xs text-surface-muted">{t('oc.vipReserved')}</div>
                        <div className={`font-medium ${selectedProduct.vipReserved ? 'text-status-warning' : 'text-surface-secondary'}`}>{selectedProduct.vipReserved ? (t('oc.yes')) : (t('oc.no'))}</div>
                      </div>
                      <div className="p-2 rounded bg-surface-subtle">
                        <div className="text-xs text-surface-muted">{t('oc.trialLocked')}</div>
                        <div className={`font-medium ${selectedProduct.trialLocked ? 'text-status-error' : 'text-surface-secondary'}`}>{selectedProduct.trialLocked ? (t('oc.locked')) : (t('oc.unlocked'))}</div>
                      </div>
                    </div>
                  </div>
                )}
                {crmVendor && (
                  <div className="flex items-center justify-between p-3 rounded-md bg-surface-subtle border border-surface-border">
                    <div className="flex items-center gap-2">
                      <RefreshCw className="w-4 h-4 text-surface-muted" />
                      <span className="text-xs font-medium text-surface-secondary">{tx('oc.crmSyncAction')}</span>
                      <span className="text-xs text-surface-muted">({crmVendor})</span>
                    </div>
                    <div className="flex flex-col items-end gap-1">
                      <button
                        type="button"
                        onClick={() => syncProductMut.mutate()}
                        disabled={syncProductMut.isPending || !canSyncProduct}
                        title={!canSyncProduct ? txd('oc.crmSyncPermissionHint') : undefined}
                        className="text-xs min-h-[36px] px-3 py-1.5 rounded-md bg-primary-700 text-white hover:bg-primary-800 disabled:cursor-not-allowed disabled:border-surface-border disabled:bg-surface-subtle disabled:text-surface-muted disabled:opacity-100 disabled:cursor-not-allowed flex items-center gap-1"
                      >
                        {syncProductMut.isPending ? <Loader2 className="w-3 h-3 animate-spin" /> : <RefreshCw className="w-3 h-3" />}
                        {tx('oc.triggerSync')}
                      </button>
                      {!canSyncProduct && <span className="text-xs text-surface-muted">{txd('oc.crmSyncPermissionHint')}</span>}
                    </div>
                  </div>
                )}

                {productSyncRecords.length > 0 && (
                  <div className="space-y-2">
                    <p className="text-xs font-semibold text-surface-secondary">{t('oc.syncHistory')}</p>
                    <div className="border border-surface-border rounded-md overflow-hidden">
                      <table className="w-full text-xs">
                        <thead className="bg-surface-subtle text-surface-secondary font-semibold">
                          <tr>
                            <th className="px-2 py-1.5 text-left">{t('oc.syncType')}</th>
                            <th className="px-2 py-1.5 text-left">{t('oc.status')}</th>
                            <th className="px-2 py-1.5 text-left">{t('oc.direction')}</th>
                            <th className="px-2 py-1.5 text-right">{t('oc.retryCount')}</th>
                            <th className="px-2 py-1.5 text-left">{t('oc.createdAt')}</th>
                          </tr>
                        </thead>
                        <tbody>
                          {productSyncRecords.map((r: any) => (
                            <tr key={r.id} className="border-t border-surface-border">
                              <td className="px-2 py-1.5">{r.syncType || '—'}</td>
                              <td className="px-2 py-1.5">
                                <Badge tone={r.status==='SUCCESS'?'success':r.status==='FAILED'?'danger':'warning'} className="text-xs">{r.status}</Badge>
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
                  <div className="p-3 rounded-md bg-status-error-bg border border-status-error-border">
                    <p className="text-xs font-semibold text-status-error mb-1">{t('oc.diffFields')}</p>
                    <p className="text-xs text-status-error">{t('oc.diffFieldsDesc')}</p>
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
                            { label: t('oc.totalWarehouses'), value: s.count, color: 'text-surface-secondary' },
                            { label: t('oc.availableQty'), value: s.available, color: 'text-status-success' },
                            { label: t('oc.reservedQty'), value: s.reserved, color: 'text-status-warning' },
                            { label: t('oc.lockedQty'), value: s.locked, color: 'text-status-error' },
                          ].map(c => (
                            <Card key={c.label} className="p-3"><div className={`text-lg font-bold ${c.color}`}>{c.value}</div><div className="text-xs text-surface-muted">{c.label}</div></Card>
                          ))}
                        </div>
                      )}
                      {invItemsForSku.length === 0 ? (
                        <div className="flex flex-col items-center justify-center py-8 text-surface-muted border border-dashed border-surface-border rounded-md">
                          <Package className="w-6 h-6 mb-2" />
                          <span className="text-sm">{t('oc.noInventoryDetail')}</span>
                          <span className="text-xs text-surface-muted mt-1">{t('oc.noInventoryDetailDesc')}</span>
                        </div>
                      ) : (
                        <div className="border border-surface-border rounded-md overflow-hidden">
                          <table className="w-full text-sm">
                            <thead className="bg-surface-subtle text-surface-secondary font-semibold text-xs">
                              <tr><th className="px-3 py-2 text-left">{t('oc.warehouse')}</th><th className="px-3 py-2 text-right">{t('oc.availableQty')}</th><th className="px-3 py-2 text-right">{t('oc.reservedQty')}</th><th className="px-3 py-2 text-right">{t('oc.lockedQty')}</th><th className="px-3 py-2 text-right">{t('oc.totalQty')}</th></tr>
                            </thead>
                            <tbody>
                              {invItemsForSku.map((item: any) => (
                                <tr key={item.id} className="border-t border-surface-border">
                                  <td className="px-3 py-2 font-medium">{item.warehouseCode}</td>
                                  <td className="px-3 py-2 text-right text-status-success">{item.available ?? item.availableQty ?? 0}</td>
                                  <td className="px-3 py-2 text-right text-status-warning">{item.reserved ?? item.reservedQty ?? 0}</td>
                                  <td className="px-3 py-2 text-right text-status-error">{item.confirmed ?? item.lockedQty ?? 0}</td>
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
                  <div className="flex flex-col items-center justify-center py-12 text-surface-muted">
                    <Lock className="w-8 h-8 mb-2" />
                    <span className="text-sm">{t('oc.noReservations')}</span>
                  </div>
                ) : (
                  <div className="border border-surface-border rounded-md overflow-hidden">
                    <table className="w-full text-sm">
                      <thead className="bg-surface-subtle text-surface-secondary font-semibold text-xs">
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
                          <tr key={r.id} className="border-t border-surface-border">
                            <td className="px-3 py-2 font-mono text-xs">{r.reservationNo}</td>
                            <td className="px-3 py-2 text-xs">{r.orderNo || '—'}</td>
                            <td className="px-3 py-2 text-right">{r.qty}</td>
                            <td className="px-3 py-2"><Badge tone={r.status==='RESERVED'?'info':r.status==='RELEASED'?'success':'warning'} className="text-xs">{t(`oc.reservationStatuses.${r.status}`, { defaultValue: r.status })}</Badge></td>
                            <td className="px-3 py-2 text-xs text-surface-muted">{formatDateTime(r.expiredAt)}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            )}

            {detailTab === 'customization' && (
              <div className="space-y-4" data-testid="product-customization">
                {!customizationEnabled ? (
                  <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
                    {t('oc.customizationDisabled', { defaultValue: 'Customization module is disabled (ce.customization.enabled=false).' })}
                  </div>
                ) : (
                  <>
                    <p className="text-xs text-surface-muted">{t('oc.customizationHint', { defaultValue: 'External options from OMS are validated server-side; preview generates a contentHash required for confirmation.' })}</p>
                    {customOptionsQuery.isLoading ? (
                      <PageState state="loading" compact />
                    ) : customOptionsQuery.isError ? (
                      <EmptyState variant="error" compact description={apiErrorMessage(customOptionsQuery.error, t, 'oc.customizationLoadFailed')} onRetry={() => void customOptionsQuery.refetch()} />
                    ) : (
                      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                        {(customOptionsQuery.data?.options || []).map((option: any) => {
                          const code = String(option.code)
                          const allowed = Array.isArray(option.allowedValues) ? option.allowedValues : []
                          const value = customValues[code] ?? ''
                          const onChange = (v: string) => setCustomValues((prev) => ({ ...prev, [code]: v }))
                          return allowed.length > 0 ? (
                            <div key={code}>
                              <label className="mb-1 block text-xs font-medium text-surface-secondary" htmlFor={`custom-${code}`}>
                                {option.label || code}{option.required ? ' *' : ''}
                              </label>
                              <NativeSelect id={`custom-${code}`} value={value} onChange={(e) => onChange(e.target.value)} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
                                <option value="">—</option>
                                {allowed.map((v: any) => <option key={String(v)} value={String(v)}>{String(v)}</option>)}
                              </NativeSelect>
                            </div>
                          ) : (
                            <Input
                              id={`custom-${code}`}
                              label={`${option.label || code}${option.required ? ' *' : ''}`}
                              value={value}
                              maxLength={option.maxLength || 512}
                              onChange={(e) => onChange(e.target.value)}
                              hint={option.price != null ? `+${option.price} ${option.currency || 'CNY'} · ${option.leadTimeDays ?? 0}d` : undefined}
                            />
                          )
                        })}
                      </div>
                    )}
                    {customError && <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{customError}</div>}
                    <div className="flex flex-wrap gap-2">
                      <Button size="sm" variant="secondary" loading={customActionMut.isPending} onClick={() => customActionMut.mutate('validate')}>
                        {t('oc.customizationValidate', { defaultValue: 'Validate & preview' })}
                      </Button>
                      <Button size="sm" disabled={!customResult?.requestNo || !customResult?.contentHash} loading={customActionMut.isPending} onClick={() => customActionMut.mutate('confirm')}>
                        {t('oc.customizationConfirm', { defaultValue: 'Confirm selection' })}
                      </Button>
                      <Button size="sm" variant="danger" disabled={!customResult?.requestNo} loading={customActionMut.isPending} onClick={() => customActionMut.mutate('compensate')}>
                        {t('oc.customizationCompensate', { defaultValue: 'Compensate' })}
                      </Button>
                    </div>
                    {customResult && (
                      <div role="status" className="space-y-1 rounded-md border border-surface-border bg-surface-subtle p-3 text-xs">
                        <div className="flex flex-wrap gap-2">
                          <span>{t('oc.customizationRequestNo', { defaultValue: 'Request' })}: <b className="font-mono">{customResult.requestNo || '—'}</b></span>
                          <span>{t('oc.status')}: <b>{customResult.status || '—'}</b></span>
                          {customResult.leadTimeDays != null && <span>{t('oc.customizationLeadTime', { defaultValue: 'Lead time' })}: <b>{customResult.leadTimeDays}d</b></span>}
                          {customResult.optionTotal != null && <span>{t('oc.customizationPrice', { defaultValue: 'Option price' })}: <b>{customResult.optionTotal} {customResult.currency || 'CNY'}</b></span>}
                        </div>
                        {customResult.contentHash && <div className="font-mono break-all text-surface-muted">hash={customResult.contentHash}</div>}
                      </div>
                    )}
                  </>
                )}
              </div>
            )}

          </div>
        ) : (
          <div className="flex items-center justify-center py-12 text-surface-muted"><Loader2 className="w-5 h-5 animate-spin mr-2" />{t('common.loading')}</div>
        )}
      </Drawer>
    </div>
  )
}

function DetailItem({ icon, label, value, mono }: { icon: React.ReactNode; label: string; value?: React.ReactNode; mono?: boolean }) {
  return (
    <div className="flex items-start gap-2 p-2.5 rounded-md bg-surface-subtle border border-surface-border">
      <span className="text-surface-muted mt-0.5 shrink-0">{icon}</span>
      <div className="min-w-0">
        <p className="text-xs text-surface-muted mb-0.5">{label}</p>
        <p className={`text-xs text-surface-ink ${mono ? 'font-mono' : 'font-medium'} break-all`}>{value || '—'}</p>
      </div>
    </div>
  )
}

function CustomerTab() {
  const { t } = useTranslation()
  const txd = useTx()
  const qc = useQueryClient()
  const canViewCrm360 = usePermission('ic:adapter:view')
  const canOperateCrm = usePermission('ic:adapter:operate')
  const [statusFilter, setStatusFilter] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [drawerOpen, setDrawerOpen] = useState(false)
  const [selectedCustomer, setSelectedCustomer] = useState<any>(null)
  const [crmConsentStatus, setCrmConsentStatus] = useState<'GRANTED' | 'WITHDRAWN'>('GRANTED')
  const [crmActionResult, setCrmActionResult] = useState<any>(null)
  const pageSize = 10
  const crmCustomerId = selectedCustomer ? String(selectedCustomer.customerNo ?? selectedCustomer.id ?? '') : ''

  const { data: customerData, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['customers', page, pageSize, statusFilter, search],
    queryFn: () => customerApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined, search: search || undefined }),
    retry: false,
  })

  const customers = customerData?.data || []
  const total = customerData?.total || 0

  const crm360Query = useQuery({
    queryKey: ['crm-customer-360', crmCustomerId],
    queryFn: () => integrationApi.crmCustomer360(crmCustomerId),
    enabled: drawerOpen && Boolean(crmCustomerId) && canViewCrm360,
    retry: false,
  })
  const crmRefreshMut = useMutation({
    mutationFn: () => integrationApi.crmCustomer360(crmCustomerId, true),
    onSuccess: (data) => {
      setCrmActionResult(data)
      toast.success(t('oc.crm360Refreshed', { defaultValue: 'CRM customer 360 refreshed' }))
      void qc.invalidateQueries({ queryKey: ['crm-customer-360', crmCustomerId] })
    },
    onError: (err: any) => toast.error(apiErrorMessage(err, t, 'oc.crm360RefreshFailed')),
  })
  const crmConsentMut = useMutation({
    mutationFn: () => integrationApi.crmSyncConsent(crmCustomerId, {
      status: crmConsentStatus,
      purpose: 'NOTIFICATION',
      evidence: 'admin-console',
    }),
    onSuccess: (data) => {
      setCrmActionResult(data)
      toast.success(t('oc.crmConsentSynced', { defaultValue: 'Consent propagated to CRM' }))
      void qc.invalidateQueries({ queryKey: ['crm-customer-360', crmCustomerId] })
    },
    onError: (err: any) => toast.error(apiErrorMessage(err, t, 'oc.crmConsentSyncFailed')),
  })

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
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
        {txd('oc.customerReadOnlySource')}
      </div>
      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-surface-muted">
        <span role="status">{txd('oc.customerTotalServer').replace('{{total}}', String(total))}</span>
      </div>

      <div className="flex flex-wrap items-end gap-3">
        <div className="w-full sm:w-44">
          <NativeSelect aria-label={t('oc.status')} value={statusFilter} onChange={e => { setStatusFilter(e.target.value); setPage(1) }} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
            <option value="">{t('oc.allStatus')}</option>
            <option value="ACTIVE">{t('oc.active')}</option>
            <option value="INACTIVE">{t('oc.inactive')}</option>
          </NativeSelect>
        </div>
        <div className="w-full sm:w-72">
          <Input
            aria-label={t('oc.searchCustomers')}
            placeholder={t('oc.searchCustomers')}
            value={search}
            onChange={e => { setSearch(e.target.value); setPage(1) }}
          />
        </div>
      </div>

      <DataTable
        columns={columns}
        dataSource={customers}
        rowKey="id"
        loading={isLoading}
        error={isError ? apiErrorMessage(error, t, txd('oc.customersLoadFailed')) : null}
        onRetry={() => refetch()}
        empty={<EmptyState variant="empty" compact title={txd('oc.noCustomers')} description={txd('oc.noCustomersDesc')} />}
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
              <div className="w-14 h-14 rounded-full bg-status-info-bg flex items-center justify-center text-status-info">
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

            {canViewCrm360 && crmCustomerId && (
              <div className="space-y-2 rounded-md border border-surface-border p-3" data-testid="crm-customer-360">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h4 className="text-sm font-medium text-surface-ink">{t('oc.crm360Title', { defaultValue: 'CRM Customer 360' })}</h4>
                  <div className="flex flex-wrap gap-2">
                    <Button size="sm" variant="secondary" disabled={!canOperateCrm} loading={crmRefreshMut.isPending} onClick={() => crmRefreshMut.mutate()}>
                      {t('oc.crm360Refresh', { defaultValue: 'Refresh from CRM' })}
                    </Button>
                  </div>
                </div>
                {crm360Query.isLoading ? (
                  <PageState state="loading" compact />
                ) : crm360Query.isError ? (
                  <div role="alert" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
                    {apiErrorMessage(crm360Query.error, t, 'oc.crm360LoadFailed')}
                  </div>
                ) : crm360Query.data ? (
                  <div className="space-y-2 text-xs">
                    <div className="flex flex-wrap gap-2">
                      <Badge tone={crm360Query.data.stale ? 'warning' : 'success'} size="sm">{crm360Query.data.stale ? t('oc.crmStale', { defaultValue: 'STALE' }) : t('oc.crmFresh', { defaultValue: 'FRESH' })}</Badge>
                      <span>{t('oc.crmSource', { defaultValue: 'Source' })}: <b>{crm360Query.data.sourceSystem || '—'}</b></span>
                      <span>{t('oc.crmVersion', { defaultValue: 'Version' })}: <b>{crm360Query.data.version || '—'}</b></span>
                      <span>{t('oc.crmSyncedAt', { defaultValue: 'Synced at' })}: <b>{crm360Query.data.syncedAt ? formatDateTime(crm360Query.data.syncedAt) : '—'}</b></span>
                    </div>
                    {crm360Query.data.lastError && <div className="text-status-warning break-words">{crm360Query.data.lastError}</div>}
                    <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                      <div>{t('oc.crmDisplayName', { defaultValue: 'Display name' })}: {crm360Query.data.displayName || '—'}</div>
                      <div>{t('oc.tier')}: {crm360Query.data.tier || '—'}</div>
                      <div>{t('oc.phone')}: {crm360Query.data.phoneMasked || '—'}</div>
                      <div>{t('oc.email')}: {crm360Query.data.emailMasked || '—'}</div>
                      <div>{t('oc.crmConsentStatus', { defaultValue: 'Consent status' })}: {crm360Query.data.consentStatus || '—'}</div>
                      <div>{t('oc.crmIdentity', { defaultValue: 'CRM identity' })}: {crm360Query.data.crmIdentityId || '—'}</div>
                    </div>
                  </div>
                ) : null}
                <div className="flex flex-wrap items-end gap-2 border-t border-surface-border pt-2">
                  <div>
                    <label className="mb-1 block text-xs font-medium text-surface-secondary" htmlFor="crm-consent-status">{t('oc.crmConsentStatus', { defaultValue: 'Consent status' })}</label>
                    <NativeSelect id="crm-consent-status" value={crmConsentStatus} onChange={(e) => setCrmConsentStatus(e.target.value as 'GRANTED' | 'WITHDRAWN')} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm">
                      <option value="GRANTED">GRANTED</option>
                      <option value="WITHDRAWN">WITHDRAWN</option>
                    </NativeSelect>
                  </div>
                  <Button size="sm" variant="secondary" disabled={!canOperateCrm} loading={crmConsentMut.isPending} onClick={() => crmConsentMut.mutate()}>
                    {t('oc.crmSyncConsent', { defaultValue: 'Sync consent to CRM' })}
                  </Button>
                </div>
                {crmActionResult && (
                  <div role="status" className="text-xs text-status-success break-words">
                    {crmActionResult.propagatedTo ? `${t('oc.crmSyncedTo', { defaultValue: 'Propagated to' })} ${crmActionResult.propagatedTo}` : t('oc.crm360Refreshed', { defaultValue: 'CRM customer 360 refreshed' })}
                  </div>
                )}
              </div>
            )}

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
  const campaignWritesEnabled = (import.meta as any).env.VITE_CAMPAIGN_WRITES_ENABLED === 'true'
  const canEditCampaign = usePermission('oc:order:edit') && campaignWritesEnabled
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

  const { data: campaignData, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['campaigns', page, pageSize, search, typeFilter, accessFilter, approvalFilter],
    queryFn: () => campaignApi.list({
      page: page - 1,
      size: pageSize,
      search: search || undefined,
      campaignType: typeFilter || undefined,
      accessType: accessFilter || undefined,
      approvalStage: approvalFilter || undefined,
    }),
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

  const campaigns = campaignData?.data || []
  const total = campaignData?.total || 0

  const [detailCampaign, setDetailCampaign] = useState<any>(null)
  const [detailOpen, setDetailOpen] = useState(false)

  // --- Helpers ---
  const fmtMoney = (v?: number | null) => v == null ? '—' : formatMoney(v)
  const fmtNumber = (v?: number | null) => v == null ? '—' : v.toLocaleString()
  const fmtPercent = (v?: number | null) => v == null ? '—' : `${(v * 100).toFixed(1)}%`

  const campaignTypeIcon = (ct: string) => {
    switch (ct) {
      case 'PRIVATE_SALON': return <Crown className="w-3.5 h-3.5 text-status-warning" />
      case 'PREVIEW': return <Eye className="w-3.5 h-3.5 text-status-info" />
      case 'LIMITED_DROP': return <Diamond className="w-3.5 h-3.5 text-status-info" />
      case 'FLASH_SALE': return <Sparkles className="w-3.5 h-3.5 text-status-error" />
      case 'BESPOKE': return <Wrench className="w-3.5 h-3.5 text-surface-muted" />
      case 'MEMBER_EXCLUSIVE': return <Users className="w-3.5 h-3.5 text-status-info" />
      case 'CROSS_BRAND': return <Gift className="w-3.5 h-3.5 text-status-success" />
      case 'PRE_SALE': return <Clock className="w-3.5 h-3.5 text-status-warning" />
      default: return <Tag className="w-3.5 h-3.5 text-surface-muted" />
    }
  }
  const accessTypeBadge = (at: string) => {
    const toneMap: Record<string, any> = { PUBLIC: 'default', MEMBER: 'info', VIP: 'warning', VIC: 'danger', INVITED: 'success', EARLY_ACCESS: 'info' }
    return at ? <Badge tone={toneMap[at] || 'default'} className="text-xs">{t(`oc.${at}`, { defaultValue: at })}</Badge> : <span className="text-xs text-surface-muted">—</span>
  }
  const approvalStageBadge = (stage: string) => {
    const toneMap: Record<string, any> = { DRAFT: 'default', BRAND_REVIEW: 'info', LEGAL_REVIEW: 'warning', REGION_APPROVAL: 'info', APPROVED: 'success', PUBLISHED: 'success' }
    return stage ? <Badge tone={toneMap[stage] || 'default'} className="text-xs">{t(`oc.${stage}`, { defaultValue: stage })}</Badge> : <span className="text-xs text-surface-muted">—</span>
  }

  const budgetUsage = (c: any) => {
    if (!c.budget || c.budget <= 0) return null
    return Math.min(100, Math.round(((c.actualCost || 0) / c.budget) * 100))
  }

  const columns = [
    { title: t('oc.code'), key: 'code', dataIndex: 'code', render: (v: string) => <span className="font-medium text-surface-ink text-xs font-mono">{v}</span> },
    { title: t('oc.name'), key: 'name', dataIndex: 'name', render: (v: string) => <span className="text-sm font-medium">{v}</span> },
    { title: t('oc.campaignType'), key: 'campaignType', render: (_: any, r: any) => (
      <div className="flex items-center gap-1.5">
        {campaignTypeIcon(r.campaignType)}
        <span className="text-xs font-medium text-surface-secondary">{r.campaignType ? t(`oc.${r.campaignType}`, { defaultValue: r.campaignType }) : '—'}</span>
      </div>
    )},
    { title: t('oc.accessType'), key: 'accessType', render: (_: any, r: any) => accessTypeBadge(r.accessType) },
    { title: t('oc.approvalStage'), key: 'approvalStage', render: (_: any, r: any) => approvalStageBadge(r.approvalStage) },
    { title: 'GMV', key: 'gmv', render: (_: any, r: any) => <span className="text-xs font-medium text-surface-secondary">{fmtMoney(r.gmv)}</span> },
    { title: t('oc.appointmentCount'), key: 'appointment', render: (_: any, r: any) => (
      <span className="text-xs text-surface-secondary">{fmtNumber(r.appointmentCount)} / {fmtNumber(r.checkInCount)}</span>
    )},
    { title: 'ROI', key: 'roi', render: (_: any, r: any) => <span className={`text-xs font-medium ${(r.roi || 0) >= 3 ? 'text-status-success' : (r.roi || 0) >= 1.5 ? 'text-status-info' : 'text-status-warning'}`}>{r.roi != null ? `${r.roi}x` : '—'}</span> },
    { title: t('common.actions'), key: 'actions', render: (_: any, r: any) => (
      <div className="flex gap-1" onClick={e => e.stopPropagation()}>
        {canEditCampaign && r.approvalStage === 'DRAFT' && (
          <Button size="sm" variant="secondary" onClick={(e) => { e.stopPropagation(); publishMut.mutate(r.id) }} disabled={publishMut.isPending}>{t('oc.publish')}</Button>
        )}
        {canEditCampaign ? (
          <Button size="sm" variant="ghost" onClick={(e) => { e.stopPropagation(); setFormError(null); setDetailOpen(false); setEditing(r); setModalOpen(true) }}>{t('common.edit')}</Button>
        ) : (
          <span className="text-xs text-surface-muted px-2">{txd('oc.readOnly')}</span>
        )}
      </div>
    )},
  ]

  const [featured, setFeatured] = useState(false)
  useEffect(() => { setFeatured(editing?.featured || false) }, [editing])

  const handleSave = (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    if (!canEditCampaign) {
      setFormError(txd('oc.campaignEditDenied'))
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
    if (!code) validationErrors.push(txd('oc.campaignCodeRequired'))
    if (!name) validationErrors.push(txd('oc.campaignNameRequired'))
    if (!Number.isFinite(discountValue) || discountValue < 0) validationErrors.push(txd('oc.campaignValueInvalid'))
    if (discountType === 'PERCENTAGE' && discountValue > 100) validationErrors.push(txd('oc.campaignPercentRange'))
    if (!startAt || !endAt) validationErrors.push(txd('oc.campaignTimeRequired'))
    if (startAt && endAt && new Date(endAt).getTime() <= new Date(startAt).getTime()) validationErrors.push(txd('oc.campaignTimeRange'))
    if (preSale) {
      const dv = fd.get('depositValue') ? Number(fd.get('depositValue')) : NaN
      if (!Number.isFinite(dv) || dv < 0) validationErrors.push(txd('oc.campaignDepositInvalid'))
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
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
        {txd('oc.campaignExternalSource')}
      </div>
      {!canEditCampaign && (
        <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          {txd('oc.campaignReadOnlyHint')}
        </div>
      )}
      {publishError && (
        <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error flex items-center justify-between gap-2">
          <span>{publishError}</span>
          <button type="button" className="underline" onClick={() => setPublishError(null)}>{t('common.close')}</button>
        </div>
      )}

      {/* Filters */}
      <div className="flex items-end gap-3 flex-wrap">
        <div className="w-full sm:w-44">
          <NativeSelect aria-label={txd('oc.campaignType')} value={typeFilter} onChange={e => { setTypeFilter(e.target.value); setPage(1) }} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
            <option value="">{t('oc.allTypes')}</option>
            {['PRIVATE_SALON','PREVIEW','LIMITED_DROP','FLASH_SALE','BESPOKE','MEMBER_EXCLUSIVE','CROSS_BRAND','PRE_SALE'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
          </NativeSelect>
        </div>
        <div className="w-full sm:w-40">
          <NativeSelect aria-label={t('oc.accessType')} value={accessFilter} onChange={e => { setAccessFilter(e.target.value); setPage(1) }} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
            <option value="">{t('oc.allAccess')}</option>
            {['PUBLIC','MEMBER','VIP','VIC','INVITED','EARLY_ACCESS'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
          </NativeSelect>
        </div>
        <div className="w-full sm:w-44">
          <NativeSelect aria-label={t('oc.approvalStage')} value={approvalFilter} onChange={e => { setApprovalFilter(e.target.value); setPage(1) }} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
            <option value="">{t('oc.allApproval')}</option>
            {['DRAFT','BRAND_REVIEW','LEGAL_REVIEW','REGION_APPROVAL','APPROVED','PUBLISHED'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
          </NativeSelect>
        </div>
        <div className="w-full sm:w-64">
          <Input aria-label={t('oc.searchCampaigns')} placeholder={t('oc.searchCampaigns')} value={search} onChange={e => { setSearch(e.target.value); setPage(1) }} />
        </div>
        {canEditCampaign && (
          <Button onClick={() => { setFormError(null); setDetailOpen(false); setEditing(null); setModalOpen(true) }}>{t('common.add')}</Button>
        )}
      </div>

      <DataTable columns={columns} dataSource={campaigns} rowKey="id" loading={isLoading}
        error={isError ? apiErrorMessage(error, t, txd('oc.campaignsLoadFailed')) : null}
        onRetry={() => refetch()}
        empty={<EmptyState variant="empty" compact title={txd('oc.noCampaigns')} description={txd('oc.noCampaignsDesc')} />}
        pagination={{ current: page, pageSize, total, onChange: setPage }} onRowClick={openDetail} />

      {/* Edit / Add Modal */}
      <Modal open={modalOpen} onClose={() => !createMut.isPending && !updateMut.isPending && setModalOpen(false)} title={editing ? t('common.edit') + ' ' + t('oc.campaignMgmtTitle') : t('common.add') + ' ' + t('oc.campaignMgmtTitle')} size="xl" busy={createMut.isPending || updateMut.isPending}>
        <form onSubmit={handleSave} className="space-y-5 w-full">
          {formError && (
            <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{formError}</div>
          )}
          {/* Basic Info */}
          <div className="space-y-3">
            <h4 className="text-sm font-semibold text-surface-ink flex items-center gap-2"><span className="w-1 h-4 bg-primary-500 rounded-full" />{txd('oc.basicInfo')}</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.code')}</label><Input name="code" defaultValue={editing?.code || ''} required className="text-sm" /></div>
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.name')}</label><Input name="name" defaultValue={editing?.name || ''} required className="text-sm" /></div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.campaignType')}</label>
                <NativeSelect aria-label={t('oc.campaignType')} name="campaignType" defaultValue={editing?.campaignType || 'FLASH_SALE'} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
                  {['PRIVATE_SALON','PREVIEW','LIMITED_DROP','FLASH_SALE','BESPOKE','MEMBER_EXCLUSIVE','CROSS_BRAND','PRE_SALE'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
                </NativeSelect>
              </div>
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.accessType')}</label>
                <NativeSelect aria-label={t('oc.accessType')} name="accessType" defaultValue={editing?.accessType || 'PUBLIC'} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
                  {['PUBLIC','MEMBER','VIP','VIC','INVITED','EARLY_ACCESS'].map(v => <option key={v} value={v}>{t(`oc.${v}`)}</option>)}
                </NativeSelect>
              </div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.campaignManager')}</label><Input name="campaignManager" defaultValue={editing?.campaignManager || ''} className="text-sm" /></div>
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.brandDirector')}</label><Input name="brandDirector" defaultValue={editing?.brandDirector || ''} className="text-sm" /></div>
            </div>
          </div>

          {/* Discount Rule */}
          <div className="space-y-3">
            <h4 className="text-sm font-semibold text-surface-ink flex items-center gap-2"><span className="w-1 h-4 bg-status-success rounded-full" />{txd('oc.discountRule')}</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.type')}</label>
                <NativeSelect aria-label={t('oc.type')} name="type" defaultValue={editing?.type || 'PERCENTAGE'} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
                  <option value="PERCENTAGE">{t('oc.percentage')}</option><option value="FIXED_AMOUNT">{t('oc.fixedAmount')}</option>
                </NativeSelect>
              </div>
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.value')}</label><Input name="value" type="number" defaultValue={editing?.value || 0} required className="text-sm" /></div>
            </div>
            <div>
              <label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.status')}</label>
              <div className="flex gap-3">
                <label className="flex items-center gap-2 px-4 py-2 rounded-md border border-surface-border bg-surface-card cursor-pointer hover:bg-surface-subtle transition-colors">
                  <input type="radio" name="status" value="ACTIVE" defaultChecked={!editing || editing.status === 'ACTIVE'} className="text-status-info" /><span className="text-sm text-surface-secondary">{t('oc.active')}</span>
                </label>
                <label className="flex items-center gap-2 px-4 py-2 rounded-md border border-surface-border bg-surface-card cursor-pointer hover:bg-surface-subtle transition-colors">
                  <input type="radio" name="status" value="INACTIVE" defaultChecked={editing?.status === 'INACTIVE'} className="text-status-info" /><span className="text-sm text-surface-secondary">{t('oc.inactive')}</span>
                </label>
              </div>
            </div>
          </div>

          {/* Time Range */}
          <div className="space-y-3">
            <h4 className="text-sm font-semibold text-surface-ink flex items-center gap-2"><span className="w-1 h-4 bg-status-warning rounded-full" />{txd('oc.campaignTime')}</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.startAt')}</label><Input name="startAt" type="datetime-local" defaultValue={editing?.startAt ? editing.startAt.slice(0, 16) : ''} required className="text-sm" /></div>
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.endAt')}</label><Input name="endAt" type="datetime-local" defaultValue={editing?.endAt ? editing.endAt.slice(0, 16) : ''} required className="text-sm" /></div>
            </div>
          </div>

          {/* Pre-sale */}
          <div className={`rounded-md border transition-colors ${preSale ? 'border-status-warning-border bg-status-warning-bg' : 'border-surface-border bg-surface-subtle'}`}>
            <div className="p-4">
              <div className="flex items-center justify-between mb-3">
                <h4 className="text-sm font-semibold text-surface-ink flex items-center gap-2"><span className={`w-1 h-4 rounded-full ${preSale ? 'bg-status-warning' : 'bg-surface-border-strong'}`} />{txd('oc.preSaleSettings')}<span className="text-xs font-normal text-surface-muted">({t('common.optional')})</span></h4>
                <Switch checked={preSale} onChange={setPreSale} aria-label={txd('oc.preSaleSettings')} />
              </div>
              {preSale && (
                <div className="space-y-3 pt-2 border-t border-status-warning-border">
                  <div className="grid grid-cols-3 gap-3">
                    <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.depositType')}</label>
                      <NativeSelect aria-label={t('oc.depositType')} name="depositType" defaultValue={editing?.depositType || 'PERCENTAGE'} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
                        <option value="PERCENTAGE">{t('oc.percentage')}</option><option value="FIXED_AMOUNT">{t('oc.fixedAmount')}</option>
                      </NativeSelect>
                    </div>
                    <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.depositValue')}</label><Input name="depositValue" type="number" step="0.01" defaultValue={editing?.depositValue || ''} className="text-sm" /></div>
                    <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.depositDueDays')}</label><Input name="depositDueDays" type="number" defaultValue={editing?.depositDueDays || ''} className="text-sm" /></div>
                  </div>
                  <div className="grid grid-cols-2 gap-3">
                    <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.finalPaymentDueDays')}</label><Input name="finalPaymentDueDays" type="number" defaultValue={editing?.finalPaymentDueDays || ''} className="text-sm" /></div>
                    <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.applicableBoutiques')}</label><Input name="applicableBoutiques" placeholder="B001,B002" defaultValue={editing?.applicableBoutiques || ''} className="text-sm" /></div>
                  </div>
                </div>
              )}
            </div>
          </div>

          {/* CMS Display Settings */}
          <div className="space-y-3">
            <h4 className="text-sm font-semibold text-surface-ink flex items-center gap-2"><span className="w-1 h-4 bg-status-info rounded-full" />{t('oc.displaySettings')}</h4>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.coverImage')}</label><Input name="coverImage" defaultValue={editing?.coverImage || ''} placeholder="https://cdn..." className="text-sm" /></div>
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.cmsPageUrl')}</label><Input name="cmsPageUrl" defaultValue={editing?.cmsPageUrl || ''} placeholder="https://..." className="text-sm" /></div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.shareTitle')}</label><Input name="shareTitle" defaultValue={editing?.shareTitle || ''} className="text-sm" /></div>
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.shareImage')}</label><Input name="shareImage" defaultValue={editing?.shareImage || ''} className="text-sm" /></div>
            </div>
            <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.shareDesc')}</label><Input name="shareDesc" defaultValue={editing?.shareDesc || ''} className="text-sm" /></div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.tags')}</label><Input name="tags" defaultValue={editing?.tags || ''} placeholder="新品首发, 限时" className="text-sm" /></div>
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.sortOrder')}</label><Input name="sortOrder" type="number" defaultValue={editing?.sortOrder ?? 0} className="text-sm" /></div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.displayStatus')}</label>
                <NativeSelect aria-label={t('oc.displayStatus')} name="displayStatus" defaultValue={editing?.displayStatus || 'VISIBLE'} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
                  <option value="VISIBLE">{t('oc.visible')}</option>
                  <option value="HIDDEN">{t('oc.hidden')}</option>
                  <option value="SCHEDULED">{t('oc.scheduled')}</option>
                </NativeSelect>
              </div>
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.enrollmentType')}</label>
                <NativeSelect aria-label={t('oc.enrollmentType')} name="enrollmentType" defaultValue={editing?.enrollmentType || 'NONE'} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
                  <option value="NONE">{t('oc.none')}</option>
                  <option value="REGISTER">{t('oc.register')}</option>
                  <option value="RESERVE">{t('oc.reserve')}</option>
                  <option value="CLAIM">{t('oc.claim')}</option>
                </NativeSelect>
              </div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.enrollmentStartAt')}</label><Input name="enrollmentStartAt" type="datetime-local" defaultValue={editing?.enrollmentStartAt ? editing.enrollmentStartAt.slice(0, 16) : ''} className="text-sm" /></div>
              <div><label className="text-xs font-medium text-surface-muted uppercase tracking-wide block mb-1.5">{t('oc.enrollmentEndAt')}</label><Input name="enrollmentEndAt" type="datetime-local" defaultValue={editing?.enrollmentEndAt ? editing.enrollmentEndAt.slice(0, 16) : ''} className="text-sm" /></div>
            </div>
            <div className="flex items-center gap-3 pt-1">
              <Switch checked={featured} onChange={setFeatured} aria-label={t('oc.featured')} />
              <span className="text-sm text-surface-secondary">{t('oc.featured')}</span>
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
              <div className="flex items-center gap-1 text-xs text-surface-muted ml-auto">
                <User className="w-3 h-3" />{detailCampaign.campaignManager || '—'}
                <span className="mx-1">·</span>
                <Crown className="w-3 h-3" />{detailCampaign.brandDirector || '—'}
              </div>
            </div>

            {/* Luxury Performance Metrics */}
            <div>
              <h4 className="text-sm font-semibold text-surface-ink mb-3 flex items-center gap-2"><BarChart3 className="w-4 h-4 text-primary-500" />{t('oc.luxuryMetrics')}</h4>
              <div className="grid grid-cols-3 gap-3">
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">{txd('oc.campaignGmv')}</div><div className="text-lg font-bold text-status-success">{fmtMoney(detailCampaign.gmv)}</div></Card>
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">{t('oc.avgOrderValue')}</div><div className="text-lg font-bold text-status-info">{fmtMoney(detailCampaign.orderCount ? (detailCampaign.gmv || 0) / detailCampaign.orderCount : 0)}</div></Card>
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">ROI</div><div className="text-lg font-bold text-surface-ink">{detailCampaign.roi != null ? `${detailCampaign.roi}x` : '—'}</div></Card>
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">{t('oc.newCustomerCount')}</div><div className="text-lg font-bold text-status-warning">{fmtNumber(detailCampaign.newCustomerCount)}</div></Card>
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">{t('oc.vipRepurchaseRate')}</div><div className="text-lg font-bold text-status-success">{fmtPercent(detailCampaign.vipRepurchaseRate)}</div></Card>
                <Card className="p-3"><div className="text-xs text-surface-muted mb-1">{t('oc.attachRate')}</div><div className="text-lg font-bold text-status-info">{detailCampaign.attachRate != null ? `${detailCampaign.attachRate}x` : '—'}</div></Card>
              </div>
            </div>

            {/* Appointment & Check-in */}
            <div className="grid grid-cols-2 gap-4">
              <div className="p-3 rounded-md bg-surface-subtle border border-surface-border">
                <div className="flex items-center justify-between mb-2">
                  <span className="text-sm font-medium text-surface-secondary flex items-center gap-1.5"><Calendar className="w-3.5 h-3.5" />{t('oc.appointmentCount')} / {t('oc.checkInCount')}</span>
                  <span className="text-xs text-surface-muted">{fmtNumber(detailCampaign.appointmentCount)} / {fmtNumber(detailCampaign.checkInCount)}</span>
                </div>
                <div className="w-full bg-surface-border rounded-full h-2">
                  <div className="h-2 rounded-full bg-status-info transition-all" style={{ width: `${Math.min(100, (detailCampaign.checkInCount || 0) / Math.max(1, detailCampaign.appointmentCount || 1) * 100)}%` }} />
                </div>
                <div className="text-right text-xs text-surface-muted mt-1">{t('oc.appointmentRate')}: {fmtPercent((detailCampaign.checkInCount || 0) / Math.max(1, detailCampaign.appointmentCount || 1))}</div>
              </div>
              <div className="p-3 rounded-md bg-surface-subtle border border-surface-border">
                <div className="flex items-center justify-between mb-2">
                  <span className="text-sm font-medium text-surface-secondary flex items-center gap-1.5"><Package className="w-3.5 h-3.5" />{t('oc.inventoryReservation')}</span>
                  <span className="text-xs text-surface-muted">{fmtNumber(detailCampaign.inventoryLocked)} SKU</span>
                </div>
                <div className="text-xs text-surface-muted">{txd('oc.inventoryReservationDesc')}</div>
              </div>
            </div>

            {/* Budget */}
            {detailCampaign.budget != null && (
              <div className="p-3 rounded-md bg-surface-subtle border border-surface-border">
                <div className="flex items-center justify-between mb-2">
                  <span className="text-sm font-medium text-surface-secondary">{txd('oc.budgetUsage')}</span>
                  <span className="text-xs text-surface-muted">{fmtMoney(detailCampaign.actualCost)} / {fmtMoney(detailCampaign.budget)}</span>
                </div>
                <div className="w-full bg-surface-border rounded-full h-2">
                  <div className={`h-2 rounded-full transition-all ${(budgetUsage(detailCampaign) || 0) > 90 ? 'bg-status-error' : (budgetUsage(detailCampaign) || 0) > 70 ? 'bg-status-warning' : 'bg-status-success'}`} style={{ width: `${Math.min(100, budgetUsage(detailCampaign) || 0)}%` }} />
                </div>
                <div className="text-right text-xs text-surface-muted mt-1">{budgetUsage(detailCampaign)}%</div>
              </div>
            )}

            {/* Info Grid */}
            <div className="grid grid-cols-2 gap-3">
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label={t('oc.code')} value={detailCampaign.code} mono />
              <DetailItem icon={campaignTypeIcon(detailCampaign.campaignType)} label={t('oc.campaignType')} value={detailCampaign.campaignType ? t(`oc.${detailCampaign.campaignType}`, { defaultValue: detailCampaign.campaignType }) : '—'} />
              <DetailItem icon={<Tag className="w-3.5 h-3.5" />} label={txd('oc.discountStrength')} value={detailCampaign.type === 'PERCENTAGE' ? `${detailCampaign.value}% OFF` : formatMoney(detailCampaign.value)} />
              <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.startAt')} value={formatDateTime(detailCampaign.startAt)} />
              <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.endAt')} value={formatDateTime(detailCampaign.endAt)} />
              <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label={t('oc.applicableBoutiques')} value={detailCampaign.applicableBoutiques || txd('oc.allStores')} />
            </div>

            {/* Audience */}
            <div className="p-3 rounded-md bg-surface-subtle border border-surface-border">
              <p className="text-sm font-medium text-surface-secondary mb-2 flex items-center gap-1.5"><Target className="w-3.5 h-3.5" />{t('oc.audienceTargeting')}</p>
              <div className="flex flex-wrap gap-2">
                {detailCampaign.accessType ? <Badge tone={detailCampaign.accessType === 'PUBLIC' ? 'default' : detailCampaign.accessType === 'VIP' ? 'warning' : detailCampaign.accessType === 'VIC' ? 'danger' : 'info'} className="text-xs">{t(`oc.${detailCampaign.accessType}`, { defaultValue: detailCampaign.accessType })}</Badge> : <span className="text-xs text-surface-muted">—</span>}
                {(detailCampaign.targetAudience || txd('oc.defaultAudience')).split(',').map((tag: string) => (
                  <span key={tag.trim()} className="text-xs px-2 py-1 rounded-full bg-surface-card border border-surface-border text-surface-secondary">{tag.trim()}</span>
                ))}
              </div>
            </div>

            {/* Pre-sale */}
            {detailCampaign.preSale && (
              <div className="p-3 rounded-md bg-status-warning-bg border border-status-warning-border">
                <p className="text-sm font-semibold text-status-warning mb-2">{txd('oc.preSaleRules')}</p>
                <div className="grid grid-cols-2 gap-2 text-xs">
                  <DetailItem icon={<FileText className="w-3 h-3" />} label={t('oc.depositType')} value={detailCampaign.depositType === 'PERCENTAGE' ? t('oc.percentage') : t('oc.fixedAmount')} />
                  <DetailItem icon={<Tag className="w-3 h-3" />} label={t('oc.depositValue')} value={detailCampaign.depositType === 'PERCENTAGE' ? `${detailCampaign.depositValue}%` : formatMoney(detailCampaign.depositValue)} />
                  <DetailItem icon={<Clock className="w-3 h-3" />} label={t('oc.depositDueDays')} value={detailCampaign.depositDueDays != null ? `${detailCampaign.depositDueDays} ${txd('oc.days')}` : undefined} />
                  <DetailItem icon={<Clock className="w-3 h-3" />} label={t('oc.finalPaymentDueDays')} value={detailCampaign.finalPaymentDueDays != null ? `${detailCampaign.finalPaymentDueDays} ${txd('oc.days')}` : undefined} />
                </div>
              </div>
            )}

            {detailCampaign.description && (
              <div className="p-3 rounded-md bg-surface-subtle border border-surface-border">
                <p className="text-sm font-medium text-surface-secondary mb-1">{txd('oc.campaignDescription')}</p>
                <p className="text-xs text-surface-secondary">{detailCampaign.description}</p>
              </div>
            )}

            {/* CMS Display Info */}
            <div className="p-3 rounded-md bg-surface-subtle border border-surface-border">
              <p className="text-sm font-semibold text-surface-ink mb-2">{t('oc.displaySettings')}</p>
              <div className="grid grid-cols-2 gap-2 text-xs">
                <DetailItem icon={<ImageIcon className="w-3 h-3" />} label={t('oc.coverImage')} value={detailCampaign.coverImage ? <a href={detailCampaign.coverImage} target="_blank" rel="noreferrer" className="text-status-info underline">{txd('oc.view')}</a> : '—'} />
                <DetailItem icon={<Link className="w-3 h-3" />} label={t('oc.cmsPageUrl')} value={detailCampaign.cmsPageUrl ? <a href={detailCampaign.cmsPageUrl} target="_blank" rel="noreferrer" className="text-status-info underline">{txd('oc.open')}</a> : '—'} />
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
  const [statusFilter, setStatusFilter] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [drawerOpen, setDrawerOpen] = useState(false)
  const [selectedStore, setSelectedStore] = useState<any>(null)
  const pageSize = 10
  const { data, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['stores'],
    queryFn: () => storeApi.list({ page: 0, size: 1000 }),
    retry: false,
  })
  const allStores = data?.data || []
  const keyword = search.trim().toLowerCase()
  const filteredStores = allStores.filter((s: any) => {
    const activeStatus = s.active ? 'ACTIVE' : 'INACTIVE'
    if (statusFilter && activeStatus !== statusFilter) return false
    if (!keyword) return true
    return [s.boutiqueCode, s.semCode, s.crmCode, s.name, s.city, s.country, s.address]
      .filter(Boolean)
      .some((value) => String(value).toLowerCase().includes(keyword))
  })
  const total = filteredStores.length
  const stores = filteredStores.slice((page - 1) * pageSize, page * pageSize)

  const statusBadge = (active: boolean) => (
    <Badge tone={active ? 'success' : 'default'} size="sm">{active ? t('oc.active') : t('oc.inactive')}</Badge>
  )
  const syncBadge = (active: boolean) => (
    <Badge tone={active ? 'info' : 'default'} size="sm">{active ? t('oc.sapSynced') : t('oc.sapPending')}</Badge>
  )
  const yesNo = (value: boolean) => value ? t('common.yes') : t('common.no')

  const columns = [
    { title: t('oc.boutiqueCode'), key: 'boutiqueCode', dataIndex: 'boutiqueCode', render: (v: string) => <span className="font-medium text-surface-ink text-xs font-mono">{v || '—'}</span> },
    { title: t('oc.name'), key: 'name', dataIndex: 'name', render: (v?: string) => <span className="text-sm">{v || '—'}</span> },
    { title: t('oc.status'), key: 'status', dataIndex: 'active', render: (v: boolean) => statusBadge(Boolean(v)) },
    {
      title: t('oc.storeLocation'),
      key: 'location',
      render: (_: any, r: any) => (
        <span className="text-xs text-surface-secondary whitespace-nowrap">
          {[r.city, r.country].filter(Boolean).join(', ') || '—'}
        </span>
      ),
    },
    { title: t('oc.leadTime'), key: 'leadTime', dataIndex: 'leadTime', render: (v?: number) => <span className="text-xs tabular-nums">{v != null ? `${v}d` : '—'}</span> },
    { title: t('oc.pickup'), key: 'pickup', dataIndex: 'pickup', render: (v?: boolean) => <span className="text-xs">{v != null ? yesNo(Boolean(v)) : '—'}</span> },
    { title: t('oc.bsaod'), key: 'bsaod', dataIndex: 'bsaod', render: (v?: boolean) => <span className="text-xs">{v != null ? yesNo(Boolean(v)) : '—'}</span> },
    { title: t('oc.syncStatus'), key: 'sync', dataIndex: 'active', render: (v: boolean) => syncBadge(Boolean(v)) },
  ]

  const openDetail = (store: any) => { setSelectedStore(store); setDrawerOpen(true) }

  return (
    <div className="space-y-4">
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
        {txd('oc.storeReadOnlySource')}
      </div>
      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-surface-muted">
        <span role="status">{txd('oc.storeTotalServer').replace('{{total}}', String(total))}</span>
      </div>

      <div className="flex flex-wrap items-end gap-3">
        <div className="w-full sm:w-44">
          <NativeSelect
            aria-label={t('oc.status')}
            value={statusFilter}
            onChange={e => { setStatusFilter(e.target.value); setPage(1) }}
            className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
          >
            <option value="">{t('oc.allStatus')}</option>
            <option value="ACTIVE">{t('oc.active')}</option>
            <option value="INACTIVE">{t('oc.inactive')}</option>
          </NativeSelect>
        </div>
        <div className="w-full sm:w-72">
          <Input
            aria-label={t('oc.searchStores')}
            placeholder={t('oc.searchStores')}
            value={search}
            onChange={e => { setSearch(e.target.value); setPage(1) }}
          />
        </div>
      </div>

      <DataTable
        columns={columns}
        dataSource={stores}
        rowKey="id"
        loading={isLoading}
        error={isError ? apiErrorMessage(error, t, txd('oc.storesLoadFailed')) : null}
        onRetry={() => refetch()}
        empty={<EmptyState variant="empty" compact title={txd('oc.noStores')} description={txd('oc.noStoresDesc')} />}
        pagination={{
          current: page,
          pageSize,
          total,
          onChange: setPage,
        }}
        onRowClick={openDetail}
        rowLabel={(store: any) => store?.name || store?.boutiqueCode || ''}
      />

      <Drawer open={drawerOpen} onClose={() => setDrawerOpen(false)} title={selectedStore?.name || t('oc.storeDetail')} width={560}>
        {selectedStore ? (
          <div className="space-y-5">
            <div className="flex items-center gap-3">
              <div className="w-14 h-14 rounded-full bg-status-info-bg flex items-center justify-center text-status-info">
                <Store className="w-7 h-7" aria-hidden="true" />
              </div>
              <div>
                <h4 className="text-base font-semibold text-surface-ink">{selectedStore.name}</h4>
                <div className="flex items-center gap-2 mt-1 flex-wrap">
                  <span className="text-xs font-mono text-surface-secondary bg-surface-subtle px-2 py-0.5 rounded">{selectedStore.boutiqueCode}</span>
                  {statusBadge(Boolean(selectedStore.active))}
                  {syncBadge(Boolean(selectedStore.active))}
                </div>
              </div>
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label={t('oc.boutiqueCode')} value={selectedStore.boutiqueCode} mono />
              <DetailItem icon={<Store className="w-3.5 h-3.5" />} label={t('oc.name')} value={selectedStore.name} />
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label={t('oc.semCode')} value={selectedStore.semCode} mono />
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label={t('oc.crmCode')} value={selectedStore.crmCode} mono />
              <DetailItem
                icon={<Store className="w-3.5 h-3.5" />}
                label={t('oc.address')}
                value={[selectedStore.address, selectedStore.city, selectedStore.country].filter(Boolean).join(', ')}
              />
              <DetailItem icon={<Clock className="w-3.5 h-3.5" />} label={t('oc.leadTime')} value={selectedStore.leadTime != null ? `${selectedStore.leadTime}d` : undefined} />
              <DetailItem icon={<Package className="w-3.5 h-3.5" />} label={t('oc.pickup')} value={yesNo(Boolean(selectedStore.pickup))} />
              <DetailItem icon={<Package className="w-3.5 h-3.5" />} label={t('oc.bsaod')} value={yesNo(Boolean(selectedStore.bsaod))} />
              <DetailItem icon={<Layers className="w-3.5 h-3.5" />} label={t('oc.storeServices')} value={selectedStore.services} />
              <DetailItem icon={<Layers className="w-3.5 h-3.5" />} label={t('oc.storeAssortments')} value={selectedStore.assortments} />
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label={t('oc.syncStatus')} value={selectedStore.active ? t('oc.sapSynced') : t('oc.sapPending')} />
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label="ID" value={selectedStore.id} mono />
            </div>
          </div>
        ) : (
          <div className="flex items-center justify-center py-12 text-surface-muted"><Loader2 className="w-5 h-5 animate-spin mr-2" aria-hidden="true" />{t('common.loading')}</div>
        )}
      </Drawer>
    </div>
  )
}

function ReservationTab() {
  const { t } = useTranslation()
  const txd = useTx()
  const qc = useQueryClient()
  const canAdjust = usePermission('oc:inventory:adjust')
  const canOperate = usePermission('oc:order:handle') || canAdjust
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const [adjustSku, setAdjustSku] = useState('')
  const [adjustQty, setAdjustQty] = useState('')
  const [adjustNode, setAdjustNode] = useState('DEFAULT')
  const [adjustReason, setAdjustReason] = useState('MANUAL_ADJUSTMENT')
  const [adjustTarget, setAdjustTarget] = useState('')
  const [opResult, setOpResult] = useState<any>(null)
  const { data, isLoading, isError, error, refetch } = useQuery({
    queryKey: ['reservations', page, size],
    queryFn: () => inventoryReservationAdminApi.list(),
    retry: false,
  })
  const allRows = Array.isArray(data?.data) ? data.data : Array.isArray(data) ? data : []
  const rows = allRows.slice(page * size, (page + 1) * size)
  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('oc.reservationNo'), dataIndex: 'reservationNo', key: 'reservationNo' },
    { title: t('oc.sku'), dataIndex: 'sku', key: 'sku' },
    { title: t('oc.warehouse'), dataIndex: 'warehouseCode', key: 'warehouseCode', render: (_: any, r: any) => r.storeCode || r.warehouseCode || '—' },
    { title: t('oc.qty'), dataIndex: 'quantity', key: 'quantity', render: (_: any, r: any) => r.quantity ?? r.qty ?? 0 },
    { title: t('oc.orderNo'), dataIndex: 'orderNo', key: 'orderNo' },
    { title: t('oc.status'), dataIndex: 'status', key: 'status', render: (s: string) => {
      const statusMap: Record<string, string> = { RESERVED: t('oc.reserved'), RELEASED: t('oc.released'), CONVERTED: t('oc.confirmed'), EXPIRED: 'EXPIRED' }
      return <Badge tone={s === 'RESERVED' ? 'info' : s === 'RELEASED' || s === 'CONVERTED' ? 'success' : s === 'EXPIRED' ? 'warning' : 'default'} size="sm">{statusMap[s] || s}</Badge>
    } },
    { title: t('oc.expires'), dataIndex: 'expireAt', key: 'expireAt', render: (_: any, r: any) => r.expiresAt ? formatDateTime(r.expiresAt) : '—' },
  ]
  const opMut = useMutation({
    mutationFn: (action: 'expire' | 'reconcile' | 'adjust') => {
      if (action === 'expire') return inventoryReservationAdminApi.expire()
      if (action === 'reconcile') return inventoryReservationAdminApi.reconcile({})
      return inventoryReservationAdminApi.adjust({
        sku: adjustSku.trim(),
        quantity: Number(adjustQty),
        nodeCode: adjustNode.trim() || 'DEFAULT',
        reason: adjustReason.trim() || 'MANUAL_ADJUSTMENT',
        targetId: adjustTarget.trim() || undefined,
      })
    },
    onSuccess: (res) => {
      setOpResult(res)
      toast.success(t('oc.reservationOpDone', { defaultValue: 'Reservation operation completed' }))
      void qc.invalidateQueries({ queryKey: ['reservations'] })
    },
    onError: (err: any) => toast.error(apiErrorMessage(err, t, 'oc.reservationOpFailed')),
  })
  return (
    <div className="space-y-4">
      <Card className="p-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 className="text-sm font-semibold text-surface-ink">{t('oc.reservationOpsTitle', { defaultValue: 'Reservation lifecycle operations' })}</h3>
          <div className="flex flex-wrap gap-2">
            <Button size="sm" variant="secondary" disabled={!canOperate} loading={opMut.isPending} onClick={() => opMut.mutate('expire')}>
              {t('oc.expireReservations', { defaultValue: 'Sweep expired reservations' })}
            </Button>
            <Button size="sm" variant="secondary" disabled={!canOperate} loading={opMut.isPending} onClick={() => opMut.mutate('reconcile')}>
              {t('oc.reconcileReservations', { defaultValue: 'Reconcile with OMS' })}
            </Button>
          </div>
        </div>
        <div className="mt-3 grid grid-cols-1 gap-3 md:grid-cols-5">
          <Input label={t('oc.sku')} value={adjustSku} onChange={(e) => setAdjustSku(e.target.value)} />
          <Input label={t('oc.qty')} value={adjustQty} onChange={(e) => setAdjustQty(e.target.value)} />
          <Input label={t('oc.inventoryNode', { defaultValue: 'Node code' })} value={adjustNode} onChange={(e) => setAdjustNode(e.target.value)} />
          <Input label={t('oc.adjustReason', { defaultValue: 'Reason' })} value={adjustReason} onChange={(e) => setAdjustReason(e.target.value)} />
          <Input label={t('oc.adjustTargetId', { defaultValue: 'Approval target ID' })} value={adjustTarget} onChange={(e) => setAdjustTarget(e.target.value)} />
        </div>
        <div className="mt-2 flex flex-wrap items-center gap-2">
          <Button
            size="sm"
            variant="secondary"
            disabled={!canAdjust || !adjustSku.trim() || !adjustQty.trim()}
            loading={opMut.isPending}
            onClick={() => opMut.mutate('adjust')}
          >
            {t('oc.adjustInventory', { defaultValue: 'Adjust inventory (approval-gated)' })}
          </Button>
          <span className="text-xs text-surface-muted">{t('oc.adjustApprovalHint', { defaultValue: 'Requires an approved INVENTORY_ADJUST high-risk request for the target ID.' })}</span>
        </div>
        {opResult && (
          <pre role="status" className="mt-3 max-h-40 overflow-auto rounded-md border border-surface-border bg-surface-subtle p-2 text-xs whitespace-pre-wrap break-all">{JSON.stringify(opResult, null, 2)}</pre>
        )}
      </Card>
      <DataTable
        columns={columns}
        dataSource={rows}
        rowKey="id"
        loading={isLoading}
        error={isError ? apiErrorMessage(error, t, txd('oc.reservationsLoadFailed')) : null}
        onRetry={() => refetch()}
        empty={<div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noReservations')}</div>}
        pagination={{ current: page + 1, pageSize: size, total: allRows.length, onChange: (p) => setPage(p - 1) }}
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

  return (
    <div className="space-y-4">
      <Card className="p-5">
        <div className="mb-4">
          <h3 className="text-sm font-semibold text-surface-ink">{t('oc.inventorySyncOrchestration')}</h3>
        </div>
        {isError ? (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error flex flex-wrap items-center justify-between gap-2">
            <span>{apiErrorMessage(error, t, txd('oc.inventoryLoadFailed'))}</span>
            <Button size="sm" variant="secondary" onClick={() => refetch()}>{t('common.retry')}</Button>
          </div>
        ) : invLoading ? (
          <div className="flex items-center justify-center py-8 text-surface-muted"><Loader2 className="w-6 h-6 animate-spin mr-2" aria-hidden="true" />{t('common.loading')}</div>
        ) : inventory.length === 0 ? (
          <div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noInventory')}</div>
        ) : (
          <div className="space-y-3">
            {inventory.map((item: any) => (
              <div key={item.id} className="flex flex-wrap items-center gap-4 p-3 border border-surface-border rounded-md hover:bg-surface-subtle/60">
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
                <Badge tone="info" size="sm">{txd('oc.inventoryServiceData')}</Badge>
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
  const legacyFinanceWritesEnabled = (import.meta as any).env.VITE_LEGACY_FINANCE_WRITES === 'true'
  const canHandle = usePermission('oc:payment:handle') && legacyFinanceWritesEnabled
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
    if (!canHandle) return <span className="text-xs text-surface-muted">{txd('oc.readOnly')}</span>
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
    { title: t('ic.adapter'), dataIndex: 'adapterVendor', key: 'adapterVendor', render: (v: string) => v ? <a href={`/ic/landscape?tab=adapters&detail=${v}`} className="text-status-info hover:underline text-sm break-all">{v}</a> : '-' },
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
        {!legacyFinanceWritesEnabled ? (
          <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
            {txd('oc.financeWritesRetiredBanner')}
          </div>
        ) : !canHandle && (
          <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
            {txd('oc.financeReadOnlyHint')}
          </div>
        )}
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div className="w-full sm:w-64">
            <Input label={t('oc.status')} aria-label={t('oc.filterByStatus')} placeholder={t('oc.filterByStatus')} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0) }} />
          </div>
          <div className="flex items-center gap-2">
            <button type="button" onClick={() => downloadCSV('reconciliation.csv', data?.data || [], [
              { key: 'id', label: t('oc.id') }, { key: 'reconciliationNo', label: t('oc.reconciliationNo') }, { key: 'status', label: t('oc.status') },
              { key: 'channel', label: t('oc.channel') }, { key: 'amount', label: t('oc.amount') }, { key: 'difference', label: t('oc.difference') }, { key: 'createdAt', label: t('oc.createdAt') }
            ])} className="text-xs min-h-[40px] text-surface-secondary hover:text-surface-ink font-medium flex items-center gap-1 border border-surface-border rounded-md px-3 py-2 hover:bg-surface-subtle">
              <Download className="w-3 h-3" aria-hidden="true" />{t('oc.export')}
            </button>
          </div>
        </div>
        <DataTable
          columns={columns}
          dataSource={data?.data || []}
          rowKey="id"
          loading={isLoading}
          error={isError ? apiErrorMessage(error, t, txd('oc.reconciliationLoadFailed')) : null}
          onRetry={() => refetch()}
          empty={<div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noReconciliation')}</div>}
          pagination={data ? { current: page + 1, pageSize: size, total: data.total, onChange: (p) => setPage(p - 1) } : undefined}
        />
      </div>
      <Modal open={!!actionModal?.open} title={actionTitle()} onClose={() => { if (!busy) { setActionModal(null); setRemark(''); setActionError(null) } }} size="md" busy={busy} footer={
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={() => { setActionModal(null); setRemark(''); setActionError(null) }} disabled={busy}>{t('common.cancel')}</Button>
          <Button onClick={handleAction} loading={busy}>{t('common.submit')}</Button>
        </div>
      }>
        <div className="space-y-3">
          {actionError && (
            <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{actionError}</div>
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
  const legacyFinanceWritesEnabled = (import.meta as any).env.VITE_LEGACY_FINANCE_WRITES === 'true'
  const canHandle = usePermission('oc:payment:handle') && legacyFinanceWritesEnabled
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
      {!legacyFinanceWritesEnabled ? (
        <div role="status" className="mb-3 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
          {txd('oc.financeWritesRetiredBanner')}
        </div>
      ) : !canHandle && (
        <div role="status" className="mb-3 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          {txd('oc.financeReadOnlyHint')}
        </div>
      )}
      <DataTable
        columns={[
          { title: t('ic.reconciliationNo'), dataIndex: 'reconciliationNo', key: 'reconciliationNo' },
          { title: t('ic.channel'), dataIndex: 'channel', key: 'channel' },
          { title: t('ic.adapter'), dataIndex: 'adapterVendor', key: 'adapterVendor', render: (v: string) => v ? <a href={`/ic/landscape?tab=adapters&detail=${v}`} className="text-status-info hover:underline text-sm break-all">{v}</a> : '-' },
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
        error={isError ? apiErrorMessage(error, t, txd('oc.discrepancyLoadFailed')) : null}
        onRetry={() => refetch()}
        empty={<div className="py-8 text-center text-sm text-surface-muted">{txd('oc.noDiscrepancy')}</div>}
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
            <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{actionError}</div>
          )}
          <p className="text-sm text-surface-secondary">{t('oc.confirmDiffDesc')}</p>
          {confirmModal?.row?.adapterVendor && (
            <div className="flex items-center gap-3 p-3 bg-status-warning-bg rounded-md border border-status-warning-border">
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

export default function OCPage() {
  const { t } = useTranslation()
  const tx = useTx()
  const location = useLocation()
  const navigate = useNavigate()
  const [searchParams] = useSearchParams()
  const segments = location.pathname.split('/').filter(Boolean)
  const activeTab = segments[1] || 'orders'

  if (segments[0] !== 'oc' || segments.length <= 1) {
    return <Navigate to="/commerce" replace />
  }
  if (activeTab === 'orders' && segments.length >= 3) {
    return <OrderDetail />
  }
  const redirectWithTab = (tab: string, subTab?: string | null) => {
    const next = new URLSearchParams()
    next.set('tab', tab)
    if (subTab) next.set('sub', subTab)
    searchParams.forEach((value, key) => {
      if (key !== 'tab' && key !== 'sub') next.append(key, value)
    })
    return <Navigate to={`/commerce?${next.toString()}`} replace />
  }
  if (activeTab === 'orders') {
    const legacyTab = searchParams.get('tab')
    if (legacyTab === 'payments') return redirectWithTab('payments')
    if (legacyTab === 'risk-review') return redirectWithTab('risk-review')
    return redirectWithTab('orders')
  }
  if (activeTab === 'payments') return redirectWithTab('payments')
  if (activeTab === 'risk-review') return redirectWithTab('risk-review')
  if (activeTab === 'aftersales' || activeTab === 'returns') {
    const sub = activeTab === 'returns' ? 'returns' : (searchParams.get('tab') === 'returns' ? 'returns' : null)
    return redirectWithTab('aftersales', sub)
  }

  const headerConfig: Record<string, { title: string; permission: string }> = {
    products: {
      title: t('menu.productMgmt'),
      permission: 'oc:order:view',
    },
    customers: {
      title: t('menu.customerMgmt'),
      permission: 'oc:customer:view',
    },
    campaigns: {
      title: t('menu.campaignMgmt'),
      permission: 'oc:order:view',
    },
    stores: {
      title: t('menu.storeMgmt'),
      permission: 'oc:order:view',
    },
    reservations: {
      title: t('oc.reservationTitle'),
      permission: 'oc:inventory:view',
    },
    inventory: {
      title: t('oc.inventorySyncTitle'),
      permission: 'oc:inventory:view',
    },
    reconciliation: {
      title: t('oc.reconciliationTitle'),
      permission: 'oc:payment:view',
    },
    discrepancy: {
      title: t('oc.discrepancyTitle'),
      permission: 'oc:payment:view',
    },
  }

  const config = headerConfig[activeTab]
  if (!config) {
    return (
      <div className="space-y-4">
        <PageState
          state="empty"
          title={tx('oc.notFoundTitle')}
          description={tx('oc.notFoundDesc')}
        />
        <div className="flex justify-center">
          <Button size="sm" variant="secondary" onClick={() => navigate('/commerce?tab=orders', { replace: true })}>
            {tx('oc.backToOrders')}
          </Button>
        </div>
      </div>
    )
  }

  return (
    <div className="space-y-5">
      <PageHeader
        eyebrow={t('menu.commerce')}
        title={config.title}
      />
      <PermissionGuard permission={config.permission}>
        {activeTab === 'products' && <ProductTab />}
        {activeTab === 'customers' && <CustomerTab />}
        {activeTab === 'campaigns' && <CampaignTab />}
        {activeTab === 'stores' && <StoreTab />}
        {activeTab === 'reservations' && <ReservationTab />}
        {activeTab === 'inventory' && <InventoryTab />}
        {activeTab === 'reconciliation' && <ReconciliationTab />}
        {activeTab === 'discrepancy' && <DiscrepancyTab />}
      </PermissionGuard>
    </div>
  )
}
