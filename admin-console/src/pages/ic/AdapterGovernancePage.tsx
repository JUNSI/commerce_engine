import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import {
  Settings, RefreshCw, CheckCircle, XCircle, Edit2, Save, Search, Activity, Plus, Pencil, Trash2
} from 'lucide-react'
import { adapterApi, fieldMappingApi, callLogApi } from '@/services/api'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Input from '@/components/ui/Input'
import Switch from '@/components/ui/Switch'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'

/* ─── 状态Badge ─── */
function HealthBadge({ status }: { status: string }) {
  const { t } = useTranslation()
  const tone = status === 'UP' ? 'success' : status === 'DEGRADED' ? 'warning' : status === 'DISABLED' ? 'default' : 'danger'
  const label = status === 'UP' ? t('ic.statusUp') : status === 'DEGRADED' ? t('ic.statusDegraded') : status === 'DISABLED' ? t('ic.statusDisabled') : status === 'DOWN' ? t('ic.statusDown') : status
  return <Badge tone={tone}>{label}</Badge>
}

function StatusBadge({ status }: { status: string }) {
  const { t } = useTranslation()
  const tone = status === 'SUCCESS' || status === 'ACTIVE' ? 'success' : status === 'FAILED' ? 'danger' : 'warning'
  const label = status === 'SUCCESS' ? t('ic.statusSuccess') : status === 'FAILED' ? t('ic.statusFailed') : status
  return <Badge tone={tone}>{label}</Badge>
}

/* ─── 健康趋势迷你图 ─── */
function HealthTrend({ vendor }: { vendor: string }) {
  const { data: healthHistory } = useQuery({
    queryKey: ['adapterHealthHistory', vendor],
    queryFn: () => adapterApi.listHealthHistory(vendor),
    enabled: !!vendor,
  })

  const items = (healthHistory?.data || []).slice(0, 20).reverse()
  if (items.length === 0) return <span className="text-xs text-slate-300">-</span>

  return (
    <div className="flex items-center gap-0.5">
      {items.map((h: any, idx: number) => (
        <div
          key={idx}
          className={`w-1.5 h-3 rounded-sm ${
            h.result === 'PASS' ? 'bg-emerald-400' : 'bg-red-400'
          }`}
          title={`${h.result}: ${h.resultDetail} (${h.responseTimeMs}ms)`}
        />
      ))}
    </div>
  )
}

/* ═══════════════════════════════════════
   适配器详情抽屉（配置 + 字段映射 + 日志 + 健康趋势）
   ═══════════════════════════════════════ */
function AdapterDetailDrawer({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [isEditing, setIsEditing] = useState(false)

  const { data, isLoading } = useQuery({
    queryKey: ['adapterDetail', vendor],
    queryFn: () => adapterApi.get(vendor),
    enabled: !!vendor,
  })

  const [fmPage, setFmPage] = useState(0)
  const [fmSize] = useState(10)
  const { data: fieldMappings } = useQuery({
    queryKey: ['fieldMappings', vendor, fmPage, fmSize],
    queryFn: () => fieldMappingApi.list({ vendor, page: fmPage, size: fmSize }),
    enabled: !!vendor,
  })

  const [logsPage, setLogsPage] = useState(0)
  const [logsSize] = useState(10)
  const { data: adapterLogs } = useQuery({
    queryKey: ['callLogs', vendor, logsPage, logsSize],
    queryFn: () => callLogApi.listByVendor(vendor, { page: logsPage, size: logsSize }),
    enabled: !!vendor,
  })

  const [hhPage, setHhPage] = useState(0)
  const [hhSize] = useState(10)
  const { data: healthHistory } = useQuery({
    queryKey: ['adapterHealthHistory', vendor, hhPage, hhSize],
    queryFn: () => adapterApi.listHealthHistory(vendor, { page: hhPage, size: hhSize }),
    enabled: !!vendor,
  })

  const [form, setForm] = useState<any>({})
  useEffect(() => { if (data) setForm({ ...data }) }, [data])

  const updateMut = useMutation({
    mutationFn: (body: any) => adapterApi.update(vendor, body),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['adapterDetail', vendor] })
      qc.invalidateQueries({ queryKey: ['adapters'] })
      setIsEditing(false)
    },
  })

  const toggleFieldMut = useMutation({
    mutationFn: ({ id, active }: any) => fieldMappingApi.update(id, { active }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['fieldMappings', vendor] }),
  })

  const [fmModalOpen, setFmModalOpen] = useState(false)
  const [editingFm, setEditingFm] = useState<any>(null)
  const [fmForm, setFmForm] = useState<any>({})

  const saveFmMut = useMutation({
    mutationFn: (body: any) => fieldMappingApi.save(body),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['fieldMappings', vendor] }); setFmModalOpen(false); setEditingFm(null); setFmForm({}); toast.success(t('common.fieldMappingSaved')) },
  })

  const deleteFmMut = useMutation({
    mutationFn: (id: number) => fieldMappingApi.delete(id),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['fieldMappings', vendor] }); toast.success(t('common.fieldMappingDeleted')) },
  })

  const openFmCreate = () => { setEditingFm(null); setFmForm({ vendor, adapterType: data?.type || '', status: 'ACTIVE', active: true, sortOrder: 0 }); setFmModalOpen(true) }
  const openFmEdit = (row: any) => { setEditingFm(row); setFmForm({ ...row }); setFmModalOpen(true) }
  const handleFmSave = () => { saveFmMut.mutate(fmForm) }

  const handleSave = () => {
    const payload: any = {}
    const fields = ['endpointUrl', 'timeoutMs', 'retryPolicy', 'authType', 'authConfigHint', 'circuitBreakerEnabled', 'circuitBreakerConfig', 'rateLimitQps', 'slaMs']
    fields.forEach(f => { if (form[f] !== undefined && form[f] !== data?.[f]) payload[f] = form[f] })
    if (Object.keys(payload).length > 0) updateMut.mutate(payload)
    else setIsEditing(false)
  }

  const heartbeatMut = useMutation({
    mutationFn: () => adapterApi.heartbeat(vendor),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['adapterDetail', vendor] }),
  })

  const toggleMut = useMutation({
    mutationFn: ({ active }: any) => adapterApi.update(vendor, { active, healthStatus: active ? 'UP' : 'DOWN' }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['adapters'] }),
  })

  const InfoRow = ({ label, field, type = 'text' }: any) => (
    <div className="flex justify-between py-2 border-b border-slate-100 text-sm items-center">
      <span className="text-slate-500 w-32 shrink-0">{label}</span>
      {isEditing ? (
        type === 'switch' ? (
          <Switch checked={!!form[field]} onChange={(v) => setForm((prev: any) => ({ ...prev, [field]: v }))} />
        ) : type === 'number' ? (
          <Input type="number" value={form[field] || ''} onChange={(e) => setForm((prev: any) => ({ ...prev, [field]: parseInt(e.target.value) || 0 }))} className="w-48" />
        ) : (
          <Input value={form[field] || ''} onChange={(e) => setForm((prev: any) => ({ ...prev, [field]: e.target.value }))} className="w-64" />
        )
      ) : (
        <span className="text-slate-800 font-medium">{field === 'circuitBreakerEnabled' ? (form[field] ? t('ic.enabled') : t('ic.disabled')) : (form[field] ?? '-')}</span>
      )}
    </div>
  )

  if (isLoading) return <div className="text-center py-8 text-slate-400">{t('common.loading')}</div>

  return (
    <div className="space-y-6">
      {/* 头部操作 */}
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-3">
          <HealthBadge status={data?.healthStatus} />
          <span className="text-sm text-slate-500">{data?.version} | {data?.protocol}</span>
          <div className="ml-2">
            <HealthTrend vendor={vendor} />
          </div>
        </div>
        <div className="flex items-center gap-2">
          <Button size="sm" variant="secondary" onClick={() => heartbeatMut.mutate()} disabled={heartbeatMut.isPending}>
            <RefreshCw className="w-3.5 h-3.5 mr-1" />{t('ic.testConnection')}
          </Button>
          <Button size="sm" variant={data?.active ? 'danger' : 'primary'} onClick={() => toggleMut.mutate({ active: !data?.active })} disabled={toggleMut.isPending}>
            {data?.active ? t('ic.deactivate') : t('ic.activate')}
          </Button>
          <Button size="sm" variant={isEditing ? 'primary' : 'secondary'} onClick={() => isEditing ? handleSave() : setIsEditing(true)} disabled={updateMut.isPending}>
            {isEditing ? <><Save className="w-3.5 h-3.5 mr-1" />{t('common.save')}</> : <><Edit2 className="w-3.5 h-3.5 mr-1" />{t('common.edit')}</>}
          </Button>
        </div>
      </div>

      {/* 连接配置 */}
      <div>
        <h4 className="text-sm font-semibold text-slate-700 mb-2">{t('ic.connectionConfig')}</h4>
        <div className="space-y-1">
          <InfoRow label={t('ic.endpointUrl')} field="endpointUrl" />
          <InfoRow label={t('ic.timeout')} field="timeoutMs" type="number" />
          <InfoRow label={t('ic.retryPolicy')} field="retryPolicy" />
          <InfoRow label={t('ic.authType')} field="authType" />
          <InfoRow label={t('ic.rateLimit')} field="rateLimitQps" type="number" />
          <InfoRow label={t('ic.slaTarget')} field="slaMs" type="number" />
          <InfoRow label={t('ic.circuitBreaker')} field="circuitBreakerEnabled" type="switch" />
        </div>
      </div>

      {/* 字段映射（可编辑） */}
      <div>
        <div className="flex items-center justify-between mb-2">
          <h4 className="text-sm font-semibold text-slate-700">{t('ic.fieldMappingsTitle')}</h4>
          <Button size="sm" onClick={openFmCreate}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')}</Button>
        </div>
        {fieldMappings?.data && fieldMappings.data.length > 0 ? (
          <DataTable
            columns={[
              { title: t('ic.sourceField'), dataIndex: 'sourceField', key: 'sourceField' },
              { title: t('ic.targetField'), dataIndex: 'targetField', key: 'targetField' },
              { title: t('ic.transform'), dataIndex: 'transformRule', key: 'transformRule', render: (v: string) => v || '-' },
              { title: t('ic.active'), dataIndex: 'active', key: 'active', render: (a: boolean, row: any) => (
                <Switch checked={a} disabled={toggleFieldMut.isPending} onChange={(checked) => toggleFieldMut.mutate({ id: row.id, active: checked })} />
              )},
              { title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => (
                <div className="flex items-center gap-2">
                  <Button size="sm" variant="ghost" onClick={() => openFmEdit(row)}><Pencil className="w-3.5 h-3.5" /></Button>
                  <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: 'Delete', content: t('common.confirmDelete'), onOk: () => deleteFmMut.mutate(row.id), okButtonProps: { danger: true } })}><Trash2 className="w-3.5 h-3.5" /></Button>
                </div>
              )},
            ]}
            dataSource={fieldMappings?.data || []}
            rowKey="id"
            loading={false}
            pagination={{ current: fmPage + 1, pageSize: fmSize, total: fieldMappings?.total || 0, onChange: (p) => setFmPage(p - 1) }}
          />
        ) : (
          <p className="text-sm text-slate-400">{t('common.noData')}</p>
        )}

        <Modal open={fmModalOpen} title={editingFm ? t('common.edit') : t('common.add')} onClose={() => setFmModalOpen(false)} footer={
          <div className="flex justify-end gap-2">
            <Button size="sm" variant="secondary" onClick={() => setFmModalOpen(false)}>{t('common.cancel')}</Button>
            <Button size="sm" onClick={handleFmSave} disabled={saveFmMut.isPending}>{t('common.save')}</Button>
          </div>
        }>
          <div className="space-y-3">
            <Input label={t('ic.sourceField')} value={fmForm.sourceField || ''} onChange={e => setFmForm({ ...fmForm, sourceField: e.target.value })} />
            <Input label={t('ic.targetField')} value={fmForm.targetField || ''} onChange={e => setFmForm({ ...fmForm, targetField: e.target.value })} />
            <Input label={t('ic.transform')} value={fmForm.transformRule || ''} onChange={e => setFmForm({ ...fmForm, transformRule: e.target.value })} placeholder="e.g. UPPER, JSON_PARSE" />
            <div className="flex items-center gap-3"><Switch checked={!!fmForm.active} onChange={v => setFmForm({ ...fmForm, active: v })} /><span className="text-sm text-slate-700">{t('ic.active')}</span></div>
          </div>
        </Modal>
      </div>

      {/* 最近调用日志 */}
      <div>
        <h4 className="text-sm font-semibold text-slate-700 mb-2">{t('menu.callLogs')}</h4>
        {(adapterLogs?.data || []).length === 0 ? (
          <p className="text-sm text-slate-400">{t('common.noData')}</p>
        ) : (
          <DataTable
            columns={[
              { title: t('ic.method'), dataIndex: 'method', key: 'method' },
              { title: t('ic.status'), dataIndex: 'status', key: 'status', render: (v: string) => <StatusBadge status={v} /> },
              { title: t('ic.duration'), dataIndex: 'durationMs', key: 'durationMs', render: (v: number) => `${v}ms` },
              { title: t('ic.time'), dataIndex: 'createdAt', key: 'createdAt', render: (v: string) => v ? new Date(v).toLocaleString() : '-' },
            ]}
            dataSource={adapterLogs?.data || []}
            rowKey="id"
            loading={false}
            pagination={{ current: logsPage + 1, pageSize: logsSize, total: adapterLogs?.total || 0, onChange: (p) => setLogsPage(p - 1) }}
          />
        )}
      </div>

      {/* 健康检查历史 */}
      <div>
        <h4 className="text-sm font-semibold text-slate-700 mb-2 flex items-center gap-2">
          <Activity className="w-4 h-4" />{t('ic.healthHistory')}
        </h4>
        {(healthHistory?.data || []).length === 0 ? (
          <p className="text-sm text-slate-400">{t('common.noData')}</p>
        ) : (
          <DataTable
            columns={[
              { title: t('ic.probeType'), dataIndex: 'probeType', key: 'probeType' },
              { title: t('ic.result'), dataIndex: 'result', key: 'result', render: (v: string) => <StatusBadge status={v} /> },
              { title: t('ic.detail'), dataIndex: 'resultDetail', key: 'resultDetail' },
              { title: t('ic.duration'), dataIndex: 'responseTimeMs', key: 'responseTimeMs', render: (v: number) => `${v}ms` },
              { title: t('ic.time'), dataIndex: 'checkedAt', key: 'checkedAt', render: (v: string) => v ? new Date(v).toLocaleString() : '-' },
            ]}
            dataSource={healthHistory?.data || []}
            rowKey="id"
            loading={false}
            pagination={{ current: hhPage + 1, pageSize: hhSize, total: healthHistory?.total || 0, onChange: (p) => setHhPage(p - 1) }}
          />
        )}
      </div>
    </div>
  )
}

/* ═══════════════════════════════════════
   适配器治理主页面
   ═══════════════════════════════════════ */
export default function AdapterGovernancePage() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [filterType, setFilterType] = useState<string>('ALL')
  const [searchQuery, setSearchQuery] = useState('')
  const [selectedVendor, setSelectedVendor] = useState<string | null>(null)
  const [createModalOpen, setCreateModalOpen] = useState(false)
  const [createForm, setCreateForm] = useState<any>({ type: 'PAY', protocol: 'HTTP', active: true })

  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data: adaptersRes } = useQuery({ queryKey: ['adapters'], queryFn: () => adapterApi.list(undefined, { page: 0, size: 1000 }) })

  const createMut = useMutation({
    mutationFn: adapterApi.create,
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['adapters'] }); setCreateModalOpen(false); setCreateForm({ type: 'PAY', protocol: 'HTTP', active: true }); toast.success(t('common.adapterCreated')) },
  })

  const deleteMut = useMutation({
    mutationFn: (vendor: string) => adapterApi.delete(vendor),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['adapters'] }); toast.success(t('common.adapterDeleted')) },
  })
  const adapters = adaptersRes?.data || []

  const typeLabels: Record<string, string> = {
    ALL: t('ic.allTypes'),
    PAY: t('ic.payAdapters'),
    LOGI: t('ic.logiAdapters'),
    CRM: t('ic.crmAdapters'),
    SAP: t('ic.sapAdapters'),
    CHANNEL: t('ic.channelAdapters'),
    CAPABILITY: t('ic.capabilityAdapters'),
    OMS: t('ic.omsAdapters') || 'OMS',
  }

  const types = ['ALL', ...Array.from(new Set(adapters.map((a: any) => a.type))).sort()]

  const filtered = adapters
    .filter((a: any) => filterType === 'ALL' || a.type === filterType)
    .filter((a: any) => {
      if (!searchQuery) return true
      const q = searchQuery.toLowerCase()
      return (a.displayName || '').toLowerCase().includes(q) || (a.vendor || '').toLowerCase().includes(q)
    })

  return (
    <div className="space-y-6">
      {/* 页面标题 */}
      <div className="flex items-start justify-between">
        <div>
          <h1 className="text-2xl font-bold text-slate-800">{t('menu.adapterGovernance')}</h1>
          <p className="text-sm text-slate-500 mt-1">{t('ic.subtitle')}</p>
        </div>
        <Button size="sm" onClick={() => setCreateModalOpen(true)}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')} Adapter</Button>
      </div>

      {/* 类型过滤 + 搜索 */}
      <div className="flex items-center gap-3 flex-wrap">
        <div className="flex items-center gap-2 flex-wrap">
          {types.map((type) => (
            <button
              key={type}
              onClick={() => setFilterType(type)}
              className={`px-3 py-1.5 rounded-lg text-sm font-medium transition-colors ${
                filterType === type
                  ? 'bg-primary-50 text-primary-700 border border-primary-200'
                  : 'bg-white text-slate-600 border border-slate-200 hover:bg-slate-50'
              }`}
            >
              {typeLabels[type] || type}
              <span className="ml-1.5 text-xs opacity-60">
                {type === 'ALL' ? adapters.length : adapters.filter((a: any) => a.type === type).length}
              </span>
            </button>
          ))}
        </div>
        <div className="flex-1 min-w-[200px]">
          <div className="relative">
            <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-slate-400" />
            <Input
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder={t('common.search')}
              className="pl-9 w-full"
            />
          </div>
        </div>
      </div>

      {/* 适配器表格 */}
      <Card>
        <DataTable
          columns={[
            { title: t('ic.name'), dataIndex: 'displayName', key: 'displayName' },
            { title: t('ic.type'), dataIndex: 'type', key: 'type', render: (v: string) => typeLabels[v] || v },
            { title: t('ic.version'), dataIndex: 'version', key: 'version' },
            { title: t('ic.protocol'), dataIndex: 'protocol', key: 'protocol' },
            { title: t('ic.status'), dataIndex: 'healthStatus', key: 'healthStatus', render: (v: string) => <HealthBadge status={v} /> },
            { title: t('ic.healthTrend'), key: 'healthTrend', render: (_: any, row: any) => <HealthTrend vendor={row.vendor} /> },
            { title: t('ic.active'), dataIndex: 'active', key: 'active', render: (v: boolean) => v ? <CheckCircle className="w-4 h-4 text-emerald-500" /> : <XCircle className="w-4 h-4 text-slate-300" /> },
            {
              title: t('common.actions'),
              key: 'actions',
              render: (_: any, row: any) => (
                <div className="flex items-center gap-2">
                  <Button size="sm" variant="secondary" onClick={() => setSelectedVendor(row.vendor)}>
                    <Settings className="w-3.5 h-3.5 mr-1" />{t('common.edit')}
                  </Button>
                  <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: 'Delete', content: t('common.confirmDelete'), onOk: () => deleteMut.mutate(row.vendor), okButtonProps: { danger: true } })}>
                    <Trash2 className="w-3.5 h-3.5" />
                  </Button>
                </div>
              ),
            },
          ]}
          dataSource={filtered.slice(page * size, (page + 1) * size)}
          rowKey="vendor"
          loading={false}
          pagination={{ current: page + 1, pageSize: size, total: filtered.length, onChange: (p) => setPage(p - 1) }}
        />
      </Card>

      {/* 新增适配器Modal */}
      <Modal open={createModalOpen} title={t('ic.createAdapter')} onClose={() => setCreateModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setCreateModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={() => createMut.mutate(createForm)} disabled={createMut.isPending || !createForm.vendor}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={t('ic.vendorCode')} value={createForm.vendor || ''} onChange={e => setCreateForm({ ...createForm, vendor: e.target.value })} placeholder={t('ic.vendorCodePlaceholder')} />
          <Input label={t('ic.displayName')} value={createForm.displayName || ''} onChange={e => setCreateForm({ ...createForm, displayName: e.target.value })} placeholder={t('ic.displayNamePlaceholder')} />
          <Input label={t('ic.type')} value={createForm.type || ''} onChange={e => setCreateForm({ ...createForm, type: e.target.value })} placeholder={t('ic.typePlaceholder')} />
          <Input label={t('ic.protocol')} value={createForm.protocol || ''} onChange={e => setCreateForm({ ...createForm, protocol: e.target.value })} placeholder={t('ic.protocolPlaceholder')} />
          <Input label={t('ic.version')} value={createForm.version || ''} onChange={e => setCreateForm({ ...createForm, version: e.target.value })} placeholder={t('ic.versionPlaceholder')} />
          <Input label={t('ic.endpointUrl')} value={createForm.endpointUrl || ''} onChange={e => setCreateForm({ ...createForm, endpointUrl: e.target.value })} placeholder={t('ic.endpointPlaceholder')} />
          <Input label={t('ic.description')} value={createForm.description || ''} onChange={e => setCreateForm({ ...createForm, description: e.target.value })} />
          <div className="flex items-center gap-3"><Switch checked={!!createForm.active} onChange={v => setCreateForm({ ...createForm, active: v })} /><span className="text-sm text-slate-700">{t('ic.active')}</span></div>
        </div>
      </Modal>

      {/* 详情抽屉Modal */}
      {selectedVendor && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40">
          <div className="bg-white rounded-xl shadow-xl w-full max-w-3xl max-h-[85vh] overflow-y-auto p-6 mx-4">
            <div className="flex items-center justify-between mb-4">
              <h3 className="text-lg font-bold text-slate-800">{selectedVendor}</h3>
              <Button size="sm" variant="secondary" onClick={() => setSelectedVendor(null)}>
                {t('common.close')}
              </Button>
            </div>
            <AdapterDetailDrawer vendor={selectedVendor} />
          </div>
        </div>
      )}
    </div>
  )
}
