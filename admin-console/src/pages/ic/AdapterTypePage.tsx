import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { useParams } from 'react-router-dom'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import {
  Settings, RefreshCw, CheckCircle, XCircle, Edit2, Save,
  Activity, ShieldCheck, Database, Plus, Pencil, Trash2
} from 'lucide-react'
import { adapterApi, fieldMappingApi, callLogApi, crmApi } from '@/services/api'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Input from '@/components/ui/Input'
import Switch from '@/components/ui/Switch'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'

/* ─── 类型配置 ─── */
const TYPE_CONFIG: Record<string, { icon: string; color: string }> = {
  PAY: { icon: '💳', color: 'bg-amber-50 border-amber-200' },
  LOGI: { icon: '🚚', color: 'bg-sky-50 border-sky-200' },
  SAP: { icon: '🏢', color: 'bg-indigo-50 border-indigo-200' },
  CHANNEL: { icon: '🌐', color: 'bg-violet-50 border-violet-200' },
  CAPABILITY: { icon: '⚡', color: 'bg-emerald-50 border-emerald-200' },
  CRM: { icon: '🤝', color: 'bg-rose-50 border-rose-200' },
}

/* ─── 状态Badge ─── */
function HealthBadge({ status }: { status: string }) {
  const { t } = useTranslation()
  const tone = status === 'UP' ? 'success' : status === 'DEGRADED' ? 'warning' : status === 'DISABLED' ? 'default' : 'danger'
  const label = status === 'UP' ? t('ic.statusUp') : status === 'DEGRADED' ? t('ic.statusDegraded') : status === 'DISABLED' ? t('ic.statusDisabled') : status === 'DOWN' ? t('ic.statusDown') : status
  return <Badge tone={tone}>{label}</Badge>
}

function StatusBadge({ status }: { status: string }) {
  const { t } = useTranslation()
  const tone = status === 'SUCCESS' || status === 'ACTIVE' || status === 'PASS' ? 'success' : status === 'FAILED' || status === 'DOWN' ? 'danger' : 'warning'
  const label = status === 'SUCCESS' ? t('ic.statusSuccess') : status === 'FAILED' ? t('ic.statusFailed') : status === 'ACTIVE' ? t('ic.statusActive') : status === 'PASS' ? t('ic.statusSuccess') : status
  return <Badge tone={tone}>{label}</Badge>
}

/* ─── 健康趋势迷你图 ─── */
function HealthTrend({ vendor }: { vendor: string }) {
  const { data: healthHistory } = useQuery({
    queryKey: ['adapterHealthHistory', vendor],
    queryFn: () => adapterApi.listHealthHistory(vendor),
    enabled: !!vendor,
  })
  const items = (healthHistory?.data || []).slice(0, 15).reverse()
  if (items.length === 0) return <span className="text-xs text-slate-300">-</span>
  return (
    <div className="flex items-center gap-0.5">
      {items.map((h: any, idx: number) => (
        <div key={idx} className={`w-1.5 h-3 rounded-sm ${h.result === 'PASS' ? 'bg-emerald-400' : 'bg-red-400'}`} title={`${h.result}: ${h.resultDetail} (${h.responseTimeMs}ms)`} />
      ))}
    </div>
  )
}

/* ─── 连接配置Tab ─── */
function ConfigTab({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [isEditing, setIsEditing] = useState(false)
  const { data, isLoading } = useQuery({ queryKey: ['adapterDetail', vendor], queryFn: () => adapterApi.get(vendor), enabled: !!vendor })
  const [form, setForm] = useState<any>({})
  useEffect(() => { if (data) setForm({ ...data }) }, [data])

  const updateMut = useMutation({
    mutationFn: (body: any) => adapterApi.update(vendor, body),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['adapterDetail', vendor] }); qc.invalidateQueries({ queryKey: ['adapters'] }); setIsEditing(false) },
  })

  const heartbeatMut = useMutation({
    mutationFn: () => adapterApi.heartbeat(vendor),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['adapterDetail', vendor] }),
  })

  const toggleMut = useMutation({
    mutationFn: ({ active }: any) => adapterApi.update(vendor, { active, healthStatus: active ? 'UP' : 'DOWN' }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['adapters'] }),
  })

  const handleSave = () => {
    const payload: any = {}
    const fields = ['endpointUrl', 'timeoutMs', 'retryPolicy', 'authType', 'authConfigHint', 'circuitBreakerEnabled', 'circuitBreakerConfig', 'rateLimitQps', 'slaMs']
    fields.forEach(f => { if (form[f] !== undefined && form[f] !== data?.[f]) payload[f] = form[f] })
    if (Object.keys(payload).length > 0) updateMut.mutate(payload)
    else setIsEditing(false)
  }

  const InfoRow = ({ label, field, type = 'text' }: any) => (
    <div className="flex justify-between py-2 border-b border-slate-100 text-sm items-center">
      <span className="text-slate-500 w-40 shrink-0">{label}</span>
      {isEditing ? (
        type === 'switch' ? <Switch checked={!!form[field]} onChange={(v) => setForm((prev: any) => ({ ...prev, [field]: v }))} /> :
        type === 'number' ? <Input type="number" value={form[field] || ''} onChange={(e) => setForm((prev: any) => ({ ...prev, [field]: parseInt(e.target.value) || 0 }))} className="w-48" /> :
        <Input value={form[field] || ''} onChange={(e) => setForm((prev: any) => ({ ...prev, [field]: e.target.value }))} className="w-64" />
      ) : (
        <span className="text-slate-800 font-medium">{field === 'circuitBreakerEnabled' ? (form[field] ? t('ic.enabled') : t('ic.disabled')) : (form[field] ?? '-')}</span>
      )}
    </div>
  )

  if (isLoading) return <div className="text-center py-8 text-slate-400">{t('common.loading')}</div>

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-3">
          <HealthBadge status={data?.healthStatus} />
          <span className="text-sm text-slate-500">{data?.version} | {data?.protocol}</span>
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
      <Card>
        <div className="space-y-1">
          <InfoRow label={t('ic.endpointUrl')} field="endpointUrl" />
          <InfoRow label={t('ic.timeout')} field="timeoutMs" type="number" />
          <InfoRow label={t('ic.retryPolicy')} field="retryPolicy" />
          <InfoRow label={t('ic.authType')} field="authType" />
          <InfoRow label={t('ic.rateLimit')} field="rateLimitQps" type="number" />
          <InfoRow label={t('ic.slaTarget')} field="slaMs" type="number" />
          <InfoRow label={t('ic.circuitBreaker')} field="circuitBreakerEnabled" type="switch" />
        </div>
      </Card>
    </div>
  )
}

/* ─── 字段映射Tab ─── */
function MappingTab({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data: fieldMappings } = useQuery({ queryKey: ['fieldMappings', vendor, page, size], queryFn: () => fieldMappingApi.list({ vendor, page, size }), enabled: !!vendor })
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

  const openFmCreate = () => { setEditingFm(null); setFmForm({ vendor, adapterType: '', status: 'ACTIVE', active: true, sortOrder: 0 }); setFmModalOpen(true) }
  const openFmEdit = (row: any) => { setEditingFm(row); setFmForm({ ...row }); setFmModalOpen(true) }
  const handleFmSave = () => { saveFmMut.mutate(fmForm) }

  return (
    <div className="space-y-4">
      <div className="flex justify-end">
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
          pagination={{ current: page + 1, pageSize: size, total: fieldMappings?.total || 0, onChange: (p) => setPage(p - 1) }}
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
  )
}

/* ─── 运行时监控Tab ─── */
function RuntimeTab({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const { data: metrics } = useQuery({ queryKey: ['adapterMetrics', vendor], queryFn: () => adapterApi.listMetrics(vendor), enabled: !!vendor })
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data: healthHistory } = useQuery({ queryKey: ['adapterHealthHistory', vendor, page, size], queryFn: () => adapterApi.listHealthHistory(vendor, { page, size }), enabled: !!vendor })

  const latest = (metrics?.data || [])[0] || {}

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-4 gap-4">
        <Card><div className="text-2xl font-bold text-slate-800">{latest.requestCount ?? '-'}</div><div className="text-xs text-slate-500">{t('ic.requestCount')}</div></Card>
        <Card><div className="text-2xl font-bold text-slate-800">{latest.avgLatencyMs ?? '-'}<span className="text-sm font-normal text-slate-400">ms</span></div><div className="text-xs text-slate-500">{t('ic.avgLatency')}</div></Card>
        <Card><div className="text-2xl font-bold text-emerald-600">{latest.successRate != null ? `${(latest.successRate * 100).toFixed(1)}%` : '-'}</div><div className="text-xs text-slate-500">{t('ic.successRate')}</div></Card>
        <Card><div className="text-2xl font-bold text-slate-800">{latest.errorCount ?? '-'}</div><div className="text-xs text-slate-500">{t('ic.errorCount')}</div></Card>
      </div>

      <Card title={t('ic.healthHistory')}>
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
            pagination={{ current: page + 1, pageSize: size, total: healthHistory?.total || 0, onChange: (p) => setPage(p - 1) }}
          />
        )}
      </Card>
    </div>
  )
}

/* ─── 治理Tab ─── */
function GovernanceTab({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const [logsPage, setLogsPage] = useState(0)
  const [logsSize] = useState(10)
  const { data: adapterLogs } = useQuery({ queryKey: ['callLogs', vendor, logsPage, logsSize], queryFn: () => callLogApi.listByVendor(vendor, { page: logsPage, size: logsSize }), enabled: !!vendor })
  const [cfgPage, setCfgPage] = useState(0)
  const [cfgSize] = useState(10)
  const { data: configHistory } = useQuery({ queryKey: ['adapterConfigHistory', vendor, cfgPage, cfgSize], queryFn: () => adapterApi.listConfigHistory(vendor, { page: cfgPage, size: cfgSize }), enabled: !!vendor })

  return (
    <div className="space-y-6">
      <Card title={t('menu.callLogs')}>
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
      </Card>

      <Card title={t('ic.configHistory')}>
        {(configHistory?.data || []).length === 0 ? (
          <p className="text-sm text-slate-400">{t('common.noData')}</p>
        ) : (
          <DataTable
            columns={[
              { title: t('ic.field'), dataIndex: 'field', key: 'field' },
              { title: t('ic.oldValue'), dataIndex: 'oldValue', key: 'oldValue', render: (v: string) => v || '-' },
              { title: t('ic.newValue'), dataIndex: 'newValue', key: 'newValue', render: (v: string) => v || '-' },
              { title: t('ic.operator'), dataIndex: 'changedBy', key: 'changedBy' },
              { title: t('ic.time'), dataIndex: 'changedAt', key: 'changedAt', render: (v: string) => v ? new Date(v).toLocaleString() : '-' },
            ]}
            dataSource={configHistory?.data || []}
            rowKey="id"
            loading={false}
            pagination={{ current: cfgPage + 1, pageSize: cfgSize, total: configHistory?.total || 0, onChange: (p) => setCfgPage(p - 1) }}
          />
        )}
      </Card>
    </div>
  )
}

/* ─── CRM 同步记录Tab ─── */
function CrmSyncTab({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data: syncRecords } = useQuery({ queryKey: ['crmSyncRecords', vendor, page, size], queryFn: () => crmApi.listSyncRecords(vendor, { page, size }), enabled: !!vendor })
  const { data: summary } = useQuery({ queryKey: ['crmSyncSummary', vendor], queryFn: () => crmApi.syncSummary(vendor), enabled: !!vendor })

  const retryMut = useMutation({
    mutationFn: (id: number) => crmApi.retrySync(vendor, id),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['crmSyncRecords', vendor] }),
  })

  const s = summary?.data || {}

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-5 gap-4">
        <Card><div className="text-2xl font-bold text-slate-800">{s.total ?? '-'}</div><div className="text-xs text-slate-500">{t('ic.total')}</div></Card>
        <Card><div className="text-2xl font-bold text-emerald-600">{s.success ?? '-'}</div><div className="text-xs text-slate-500">{t('ic.statusSuccess')}</div></Card>
        <Card><div className="text-2xl font-bold text-amber-500">{s.pending ?? '-'}</div><div className="text-xs text-slate-500">{t('ic.statusPending')}</div></Card>
        <Card><div className="text-2xl font-bold text-red-500">{s.failed ?? '-'}</div><div className="text-xs text-slate-500">{t('ic.statusFailed')}</div></Card>
        <Card><div className="text-2xl font-bold text-blue-500">{s.retrying ?? '-'}</div><div className="text-xs text-slate-500">{t('ic.statusRetrying')}</div></Card>
      </div>
      <Card title={t('ic.syncRecords')}>
        {(syncRecords?.data || []).length === 0 ? (
          <p className="text-sm text-slate-400">{t('common.noData')}</p>
        ) : (
          <DataTable
            columns={[
              { title: t('ic.customerId'), dataIndex: 'customerId', key: 'customerId' },
              { title: t('ic.syncType'), dataIndex: 'syncType', key: 'syncType' },
              { title: t('ic.direction'), dataIndex: 'direction', key: 'direction' },
              { title: t('ic.status'), dataIndex: 'status', key: 'status', render: (v: string) => <StatusBadge status={v} /> },
              { title: t('ic.retryCount'), dataIndex: 'retryCount', key: 'retryCount' },
              { title: t('ic.time'), dataIndex: 'createdAt', key: 'createdAt', render: (v: string) => v ? new Date(v).toLocaleString() : '-' },
              { title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => (
                row.status === 'FAILED' || row.status === 'PENDING' ? (
                  <Button size="sm" variant="secondary" onClick={() => retryMut.mutate(row.id)} disabled={retryMut.isPending}><RefreshCw className="w-3 h-3 mr-1" />{t('ic.retry')}</Button>
                ) : null
              )},
            ]}
            dataSource={syncRecords?.data || []}
            rowKey="id"
            loading={false}
            pagination={{ current: page + 1, pageSize: size, total: syncRecords?.total || 0, onChange: (p) => setPage(p - 1) }}
          />
        )}
      </Card>
    </div>
  )
}

/* ─── CRM 分群管理Tab ─── */
function CrmSegmentTab({ vendor }: { vendor: string }) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data: segments } = useQuery({ queryKey: ['crmSegments', vendor, page, size], queryFn: () => crmApi.listSegments(vendor, { page, size }), enabled: !!vendor })

  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<any>(null)
  const [form, setForm] = useState<any>({})

  const saveMut = useMutation({
    mutationFn: (body: any) => editing ? crmApi.updateSegment(vendor, editing.id, body) : crmApi.createSegment(vendor, body),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['crmSegments', vendor] }); setModalOpen(false); setEditing(null); setForm({}); toast.success(t('common.saved')) },
  })

  const deleteMut = useMutation({
    mutationFn: (id: number) => crmApi.deleteSegment(vendor, id),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['crmSegments', vendor] }); toast.success(t('common.deleted')) },
  })

  const openCreate = () => { setEditing(null); setForm({ vendor, segmentType: 'TAG', active: true, memberCount: 0 }); setModalOpen(true) }
  const openEdit = (row: any) => { setEditing(row); setForm({ ...row }); setModalOpen(true) }
  const handleSave = () => { saveMut.mutate(form) }

  return (
    <div className="space-y-4">
      <div className="flex justify-end">
        <Button size="sm" onClick={openCreate}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')}</Button>
      </div>
      {(segments?.data || []).length === 0 ? (
        <p className="text-sm text-slate-400">{t('common.noData')}</p>
      ) : (
        <DataTable
          columns={[
            { title: t('ic.segmentId'), dataIndex: 'segmentId', key: 'segmentId' },
            { title: t('ic.name'), dataIndex: 'name', key: 'name' },
            { title: t('ic.type'), dataIndex: 'segmentType', key: 'segmentType' },
            { title: t('ic.memberCount'), dataIndex: 'memberCount', key: 'memberCount' },
            { title: t('ic.active'), dataIndex: 'active', key: 'active', render: (a: boolean) => <Badge tone={a ? 'success' : 'default'}>{a ? t('ic.yes') : t('ic.no')}</Badge> },
            { title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => (
              <div className="flex items-center gap-2">
                <Button size="sm" variant="ghost" onClick={() => openEdit(row)}><Pencil className="w-3.5 h-3.5" /></Button>
                <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: t('common.delete'), content: t('common.confirmDelete'), onOk: () => deleteMut.mutate(row.id), okButtonProps: { danger: true } })}><Trash2 className="w-3.5 h-3.5" /></Button>
              </div>
            )},
          ]}
          dataSource={segments?.data || []}
          rowKey="id"
          loading={false}
          pagination={{ current: page + 1, pageSize: size, total: segments?.total || 0, onChange: (p) => setPage(p - 1) }}
        />
      )}
      <Modal open={modalOpen} title={editing ? t('common.edit') : t('common.add')} onClose={() => setModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleSave} disabled={saveMut.isPending}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={t('ic.segmentId')} value={form.segmentId || ''} onChange={e => setForm({ ...form, segmentId: e.target.value })} />
          <Input label={t('ic.name')} value={form.name || ''} onChange={e => setForm({ ...form, name: e.target.value })} />
          <Input label={t('ic.description')} value={form.description || ''} onChange={e => setForm({ ...form, description: e.target.value })} />
          <Input label={t('ic.type')} value={form.segmentType || ''} onChange={e => setForm({ ...form, segmentType: e.target.value })} placeholder="TAG / SEGMENT / LIST / GROUP" />
          <Input label={t('ic.criteria')} value={form.criteria || ''} onChange={e => setForm({ ...form, criteria: e.target.value })} />
          <Input label={t('ic.memberCount')} type="number" value={form.memberCount || 0} onChange={e => setForm({ ...form, memberCount: parseInt(e.target.value) || 0 })} />
          <div className="flex items-center gap-3"><Switch checked={!!form.active} onChange={v => setForm({ ...form, active: v })} /><span className="text-sm text-slate-700">{t('ic.active')}</span></div>
        </div>
      </Modal>
    </div>
  )
}

/* ═══════════════════════════════════════
   适配器类型管理主页面
   ═══════════════════════════════════════ */
export default function AdapterTypePage() {
  const { type } = useParams<{ type: string }>()
  const { t } = useTranslation()
  const qc = useQueryClient()
  const [selectedVendor, setSelectedVendor] = useState<string | null>(null)
  const [activeTab, setActiveTab] = useState<string>('config')

  const adapterType = type?.toUpperCase() || ''
  const { data: adaptersRes } = useQuery({
    queryKey: ['adapters', adapterType],
    queryFn: () => adapterApi.list(adapterType),
    enabled: !!adapterType,
  })
  const adapters = adaptersRes?.data || []

  const typeLabels: Record<string, string> = {
    PAY: t('ic.payAdapters'),
    LOGI: t('ic.logiAdapters'),
    SAP: t('ic.sapAdapters'),
    CHANNEL: t('ic.channelAdapters'),
    CAPABILITY: t('ic.capabilityAdapters'),
    CRM: t('ic.crmAdapters'),
  }

  const typeSubtitles: Record<string, string> = {
    PAY: t('ic.paySubtitle'),
    LOGI: t('ic.logiSubtitle'),
    SAP: t('ic.sapSubtitle'),
    CHANNEL: t('ic.channelSubtitle'),
    CAPABILITY: t('ic.capabilitySubtitle'),
    CRM: t('ic.crmSubtitle'),
  }

  const baseTabs = [
    { key: 'config', label: t('ic.tabConnectionConfig'), icon: Settings },
    { key: 'mapping', label: t('ic.tabFieldMapping'), icon: Database },
    { key: 'runtime', label: t('ic.tabRuntime'), icon: Activity },
    { key: 'governance', label: t('ic.tabGovernance'), icon: ShieldCheck },
  ]
  const crmTabs = adapterType === 'CRM' ? [
    { key: 'crmSync', label: t('ic.crmSyncRecords') || 'CRM 同步', icon: RefreshCw },
    { key: 'crmSegments', label: t('ic.crmSegments') || '分群管理', icon: Database },
  ] : []
  const tabs = [...baseTabs, ...crmTabs]

  const typeConfig = TYPE_CONFIG[adapterType] || { icon: '🔌', color: 'bg-slate-50 border-slate-200' }

  const [createModalOpen, setCreateModalOpen] = useState(false)
  const [createForm, setCreateForm] = useState<any>({ type: adapterType, protocol: 'REST', active: true })
  const createMut = useMutation({
    mutationFn: (body: any) => adapterApi.create(body),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['adapters', adapterType] }); setCreateModalOpen(false); setCreateForm({ type: adapterType, protocol: 'REST', active: true }); toast.success(t('common.saved')) },
  })

  return (
    <div className="space-y-6">
      {/* 页面标题 */}
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-slate-800">{typeLabels[adapterType] || adapterType}</h1>
          <p className="text-sm text-slate-500 mt-1">{typeSubtitles[adapterType] || ''}</p>
        </div>
        <Button size="sm" onClick={() => setCreateModalOpen(true)}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')}</Button>
      </div>

      {/* 适配器卡片网格 */}
      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-4">
        {adapters.map((adapter: any) => (
          <button
            key={adapter.vendor}
            onClick={() => { setSelectedVendor(adapter.vendor); setActiveTab('config') }}
            className={`text-left rounded-xl border p-4 transition-all hover:shadow-md ${
              selectedVendor === adapter.vendor
                ? 'border-primary-400 ring-2 ring-primary-100 shadow-md'
                : 'border-slate-200 hover:border-slate-300'
            } ${typeConfig.color}`}
          >
            <div className="flex items-start justify-between">
              <div className="flex items-center gap-2">
                <span className="text-xl">{typeConfig.icon}</span>
                <div>
                  <div className="font-semibold text-slate-800">{adapter.displayName || adapter.vendor}</div>
                  <div className="text-xs text-slate-500">{adapter.vendor}</div>
                </div>
              </div>
              <div className="flex items-center gap-1">
                {adapter.active ? <CheckCircle className="w-4 h-4 text-emerald-500" /> : <XCircle className="w-4 h-4 text-slate-300" />}
              </div>
            </div>
            <div className="flex items-center gap-2 mt-3">
              <HealthBadge status={adapter.healthStatus} />
              <span className="text-xs text-slate-400">{adapter.version}</span>
              <span className="text-xs text-slate-400">{adapter.protocol}</span>
            </div>
            <div className="mt-2">
              <HealthTrend vendor={adapter.vendor} />
            </div>
          </button>
        ))}
      </div>

      {/* 选中适配器后的Tab详情区 */}
      {selectedVendor && (
        <div className="space-y-4">
          <div className="flex items-center gap-2 border-b border-slate-200">
            {tabs.map((tab) => {
              const Icon = tab.icon
              return (
                <button
                  key={tab.key}
                  onClick={() => setActiveTab(tab.key)}
                  className={`flex items-center gap-1.5 px-4 py-2.5 text-sm font-medium border-b-2 transition-colors ${
                    activeTab === tab.key
                      ? 'border-primary-600 text-primary-700'
                      : 'border-transparent text-slate-500 hover:text-slate-700'
                  }`}
                >
                  <Icon className="w-4 h-4" />
                  {tab.label}
                </button>
              )
            })}
          </div>

          <div>
            {activeTab === 'config' && <ConfigTab vendor={selectedVendor} />}
            {activeTab === 'mapping' && <MappingTab vendor={selectedVendor} />}
            {activeTab === 'runtime' && <RuntimeTab vendor={selectedVendor} />}
            {activeTab === 'governance' && <GovernanceTab vendor={selectedVendor} />}
            {activeTab === 'crmSync' && <CrmSyncTab vendor={selectedVendor} />}
            {activeTab === 'crmSegments' && <CrmSegmentTab vendor={selectedVendor} />}
          </div>
        </div>
      )}

      {/* 新增适配器 Modal */}
      <Modal open={createModalOpen} title={t('common.add')} onClose={() => setCreateModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setCreateModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={() => createMut.mutate(createForm)} disabled={createMut.isPending || !createForm.vendor}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={t('ic.vendor')} value={createForm.vendor || ''} onChange={e => setCreateForm({ ...createForm, vendor: e.target.value })} placeholder="e.g. crm-salesforce" />
          <Input label={t('ic.displayName')} value={createForm.displayName || ''} onChange={e => setCreateForm({ ...createForm, displayName: e.target.value })} placeholder="e.g. Salesforce CRM" />
          <Input label={t('ic.endpointUrl')} value={createForm.endpointUrl || ''} onChange={e => setCreateForm({ ...createForm, endpointUrl: e.target.value })} placeholder="https://api.example.com" />
          <Input label={t('ic.version')} value={createForm.version || ''} onChange={e => setCreateForm({ ...createForm, version: e.target.value })} placeholder="1.0.0" />
          <Input label={t('ic.protocol')} value={createForm.protocol || ''} onChange={e => setCreateForm({ ...createForm, protocol: e.target.value })} placeholder="REST / SOAP / OData" />
          <div className="flex items-center gap-3"><Switch checked={!!createForm.active} onChange={v => setCreateForm({ ...createForm, active: v })} /><span className="text-sm text-slate-700">{t('ic.active')}</span></div>
        </div>
      </Modal>
    </div>
  )
}
