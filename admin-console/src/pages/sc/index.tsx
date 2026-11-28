import { useEffect, useState } from 'react'
import { useLocation } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { Plus, Pencil, Trash2, CheckCircle, XCircle, Send, History, ArrowRight, User, Clock, Download, Lock } from 'lucide-react'
import { usePermission } from '@/hooks/usePermission'
import { getUserRoles } from '@/services/permissions'
import {
  featureFlagApi, configEntryApi, complianceRuleApi, referentialApi, approvalApi, auditApi, roleApi, permissionApi, importExportApi
} from '@/services/api'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'
import { downloadCSV } from '@/utils/export'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import DataTable from '@/components/ui/DataTable'
import Switch from '@/components/ui/Switch'
import Button from '@/components/ui/Button'
import Modal from '@/components/ui/Modal'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import TextArea from '@/components/ui/TextArea'
import ServiceRegistryTab from './ServiceRegistryTab'

function FeatureFlagTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({ queryKey: ['featureFlags', page, size], queryFn: () => featureFlagApi.list({ page, size }) })
  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<any>(null)
  const [form, setForm] = useState<any>({})

  const createMut = useMutation({ mutationFn: featureFlagApi.create, onSuccess: () => { qc.invalidateQueries({ queryKey: ['featureFlags'] }); setModalOpen(false); toast.success(t('common.created')) } })
  const updateMut = useMutation({ mutationFn: ({ id, body }: any) => featureFlagApi.update(id, body), onSuccess: () => { qc.invalidateQueries({ queryKey: ['featureFlags'] }); setModalOpen(false); toast.success(t('common.updated')) } })
  const deleteMut = useMutation({ mutationFn: featureFlagApi.delete, onSuccess: () => { qc.invalidateQueries({ queryKey: ['featureFlags'] }); toast.success(t('common.deleted')) } })

  const openCreate = () => { setEditing(null); setForm({ enabled: false, grayScalePercent: 0, whiteList: '' }); setModalOpen(true) }
  const openEdit = (row: any) => { setEditing(row); setForm({ ...row }); setModalOpen(true) }
  const handleSave = () => {
    const body = { ...form, grayScalePercent: Number(form.grayScalePercent || 0) }
    if (editing) updateMut.mutate({ id: editing.id, body })
    else createMut.mutate(body)
  }

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('sc.key'), dataIndex: 'flagKey', key: 'flagKey' },
    { title: t('sc.name'), dataIndex: 'name', key: 'name' },
    { title: t('sc.enabled'), dataIndex: 'enabled', key: 'enabled', render: (v: boolean) => <Switch checked={v} disabled onChange={() => {}} /> },
    { title: t('sc.grayPercent'), dataIndex: 'grayScalePercent', key: 'grayScalePercent', render: (v: number) => `${v}%` },
    { title: t('sc.whiteList'), dataIndex: 'whiteList', key: 'whiteList' },
    { title: t('sc.description'), dataIndex: 'description', key: 'description' },
    { title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => (
      canEdit ? <div className="flex items-center gap-2">
        <Button size="sm" variant="ghost" onClick={() => openEdit(row)}><Pencil className="w-3.5 h-3.5" /></Button>
        <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: t('common.deleteConfirmTitle'), content: t('common.confirmDelete'), onOk: () => deleteMut.mutate(row.id), okButtonProps: { danger: true } })}><Trash2 className="w-3.5 h-3.5" /></Button>
      </div> : null
    )},
  ]
  return (
    <>
      <Card title={t('sc.featureFlagsTitle')} extra={canEdit ? <Button size="sm" onClick={openCreate}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')}</Button> : undefined}>
        <DataTable columns={columns} dataSource={data?.data || []} rowKey="id" loading={isLoading} pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }} />
      </Card>
      <Modal open={modalOpen} title={editing ? t('common.edit') : t('common.add')} onClose={() => setModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleSave} disabled={createMut.isPending || updateMut.isPending}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={t('sc.key')} value={form.flagKey || ''} onChange={e => setForm({ ...form, flagKey: e.target.value })} />
          <Input label={t('sc.name')} value={form.name || ''} onChange={e => setForm({ ...form, name: e.target.value })} />
          <div className="flex items-center gap-3"><Switch checked={!!form.enabled} onChange={v => setForm({ ...form, enabled: v })} /><span className="text-sm text-slate-700">{t('sc.enabled')}</span></div>
          <Input label={t('sc.grayPercent')} type="number" min={0} max={100} value={form.grayScalePercent ?? 0} onChange={e => setForm({ ...form, grayScalePercent: e.target.value })} />
          <Input label={t('sc.whiteList')} value={form.whiteList || ''} onChange={e => setForm({ ...form, whiteList: e.target.value })} placeholder={t('sc.commaSeparatedUserIds')} />
          <TextArea label={t('sc.description')} value={form.description || ''} onChange={e => setForm({ ...form, description: e.target.value })} rows={3} />
        </div>
      </Modal>
    </>
  )
}

function ConfigCenterTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({ queryKey: ['configEntries', page, size], queryFn: () => configEntryApi.list({ page, size }) })
  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<any>(null)
  const [form, setForm] = useState<any>({})

  const createMut = useMutation({ mutationFn: configEntryApi.create, onSuccess: () => { qc.invalidateQueries({ queryKey: ['configEntries'] }); setModalOpen(false); toast.success(t('common.created')) } })
  const updateMut = useMutation({ mutationFn: ({ id, body }: any) => configEntryApi.update(id, body), onSuccess: () => { qc.invalidateQueries({ queryKey: ['configEntries'] }); setModalOpen(false); toast.success(t('common.updated')) } })
  const deleteMut = useMutation({ mutationFn: configEntryApi.delete, onSuccess: () => { qc.invalidateQueries({ queryKey: ['configEntries'] }); toast.success(t('common.deleted')) } })

  const openCreate = () => { setEditing(null); setForm({ scope: 'GLOBAL', version: 1 }); setModalOpen(true) }
  const openEdit = (row: any) => { setEditing(row); setForm({ ...row }); setModalOpen(true) }
  const handleSave = () => {
    const body = { ...form, version: Number(form.version || 1) }
    if (editing) updateMut.mutate({ id: editing.id, body })
    else createMut.mutate(body)
  }

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('sc.configKey'), dataIndex: 'configKey', key: 'configKey' },
    { title: t('sc.configValue'), dataIndex: 'configValue', key: 'configValue' },
    { title: t('sc.scope'), dataIndex: 'scope', key: 'scope', render: (s: string) => <Badge tone={s === 'GLOBAL' ? 'info' : 'warning'}>{s}</Badge> },
    { title: t('sc.version'), dataIndex: 'version', key: 'version' },
    { title: t('sc.description'), dataIndex: 'description', key: 'description' },
    { title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => (
      canEdit ? <div className="flex items-center gap-2">
        <Button size="sm" variant="ghost" onClick={() => openEdit(row)}><Pencil className="w-3.5 h-3.5" /></Button>
        <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: t('common.deleteConfirmTitle'), content: t('common.confirmDelete'), onOk: () => deleteMut.mutate(row.id), okButtonProps: { danger: true } })}><Trash2 className="w-3.5 h-3.5" /></Button>
      </div> : null
    )},
  ]
  return (
    <>
      <Card title={t('sc.configEntriesTitle')} extra={canEdit ? <Button size="sm" onClick={openCreate}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')}</Button> : undefined}>
        <DataTable columns={columns} dataSource={data?.data || []} rowKey="id" loading={isLoading} pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }} />
      </Card>
      <Modal open={modalOpen} title={editing ? t('common.edit') : t('common.add')} onClose={() => setModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleSave} disabled={createMut.isPending || updateMut.isPending}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={t('sc.configKey')} value={form.configKey || ''} onChange={e => setForm({ ...form, configKey: e.target.value })} placeholder={t('sc.jobNamePlaceholder')} />
          <Input label={t('sc.configValue')} value={form.configValue || ''} onChange={e => setForm({ ...form, configValue: e.target.value })} />
          <Select label={t('sc.scope')} value={form.scope || ''} onChange={v => setForm({ ...form, scope: v })} options={[
            { value: '', label: '-- Select Scope --' },
            { value: 'GLOBAL', label: 'Global' },
            { value: 'STORE', label: 'Store' },
            { value: 'CHANNEL', label: 'Channel' },
            { value: 'REGION', label: 'Region' },
          ]} />
          <Input label={t('sc.version')} type="number" value={form.version ?? 1} onChange={e => setForm({ ...form, version: e.target.value })} />
          <TextArea label={t('sc.description')} value={form.description || ''} onChange={e => setForm({ ...form, description: e.target.value })} rows={3} />
        </div>
      </Modal>
    </>
  )
}

function ComplianceTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({ queryKey: ['complianceRules', page, size], queryFn: () => complianceRuleApi.list({ page, size }) })
  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<any>(null)
  const [form, setForm] = useState<any>({})

  const createMut = useMutation({ mutationFn: complianceRuleApi.create, onSuccess: () => { qc.invalidateQueries({ queryKey: ['complianceRules'] }); setModalOpen(false); toast.success(t('common.created')) } })
  const updateMut = useMutation({ mutationFn: ({ id, body }: any) => complianceRuleApi.update(id, body), onSuccess: () => { qc.invalidateQueries({ queryKey: ['complianceRules'] }); setModalOpen(false); toast.success(t('common.updated')) } })
  const deleteMut = useMutation({ mutationFn: complianceRuleApi.delete, onSuccess: () => { qc.invalidateQueries({ queryKey: ['complianceRules'] }); toast.success(t('common.deleted')) } })

  const openCreate = () => { setEditing(null); setForm({ active: true, grayScale: false, action: 'REVIEW' }); setModalOpen(true) }
  const openEdit = (row: any) => { setEditing(row); setForm({ ...row }); setModalOpen(true) }
  const handleSave = () => {
    if (editing) updateMut.mutate({ id: editing.id, body: form })
    else createMut.mutate(form)
  }

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('sc.ruleType'), dataIndex: 'ruleType', key: 'ruleType' },
    { title: t('sc.name'), dataIndex: 'name', key: 'name' },
    { title: t('sc.condition'), dataIndex: 'conditionExpr', key: 'conditionExpr' },
    { title: t('sc.action'), dataIndex: 'action', key: 'action', render: (a: string) => <Badge tone={a === 'BLOCK' ? 'danger' : a === 'REVIEW' ? 'warning' : 'info'}>{a}</Badge> },
    { title: t('sc.active'), dataIndex: 'active', key: 'active', render: (v: boolean) => <Switch checked={v} disabled onChange={() => {}} /> },
    { title: t('sc.grayScale'), dataIndex: 'grayScale', key: 'grayScale', render: (v: boolean) => <Badge tone={v ? 'warning' : 'default'}>{v ? t('common.yes') : t('common.no')}</Badge> },
    { title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => (
      canEdit ? <div className="flex items-center gap-2">
        <Button size="sm" variant="ghost" onClick={() => openEdit(row)}><Pencil className="w-3.5 h-3.5" /></Button>
        <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: t('common.deleteConfirmTitle'), content: t('common.confirmDelete'), onOk: () => deleteMut.mutate(row.id), okButtonProps: { danger: true } })}><Trash2 className="w-3.5 h-3.5" /></Button>
      </div> : null
    )},
  ]
  return (
    <>
      <Card title={t('sc.complianceRulesTitle')} extra={canEdit ? <Button size="sm" onClick={openCreate}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')}</Button> : undefined}>
        <DataTable columns={columns} dataSource={data?.data || []} rowKey="id" loading={isLoading} pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }} />
      </Card>
      <Modal open={modalOpen} title={editing ? t('common.edit') : t('common.add')} onClose={() => setModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleSave} disabled={createMut.isPending || updateMut.isPending}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Select label={t('sc.ruleType')} value={form.ruleType || ''} onChange={v => setForm({ ...form, ruleType: v })} options={[
            { value: '', label: '-- Select Rule Type --' },
            { value: 'AMOUNT_THRESHOLD', label: 'Amount Threshold' },
            { value: 'VELOCITY', label: 'Velocity Check' },
            { value: 'BLACKLIST', label: 'Blacklist' },
            { value: 'WHITELIST', label: 'Whitelist' },
            { value: 'GEO_BLOCK', label: 'Geo Block' },
            { value: 'TIME_WINDOW', label: 'Time Window' },
          ]} />
          <Input label={t('sc.name')} value={form.name || ''} onChange={e => setForm({ ...form, name: e.target.value })} />
          <TextArea label={t('sc.condition')} value={form.conditionExpr || ''} onChange={e => setForm({ ...form, conditionExpr: e.target.value })} rows={3} placeholder={t('sc.jobNamePlaceholder')} />
          <Select label={t('sc.action')} value={form.action || ''} onChange={v => setForm({ ...form, action: v })} options={[
            { value: '', label: '-- Select Action --' },
            { value: 'BLOCK', label: 'Block' },
            { value: 'REVIEW', label: 'Review' },
            { value: 'LOG', label: 'Log Only' },
            { value: 'NOTIFY', label: 'Notify' },
          ]} />
          <div className="flex items-center gap-3"><Switch checked={!!form.active} onChange={v => setForm({ ...form, active: v })} /><span className="text-sm text-slate-700">{t('sc.active')}</span></div>
          <div className="flex items-center gap-3"><Switch checked={!!form.grayScale} onChange={v => setForm({ ...form, grayScale: v })} /><span className="text-sm text-slate-700">{t('sc.grayScale')}</span></div>
        </div>
      </Modal>
    </>
  )
}

function ReferentialTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')
  const [category] = useState('')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({ queryKey: ['referentials', category, page, size], queryFn: () => referentialApi.list({ category: category || undefined, page, size }) })
  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<any>(null)
  const [form, setForm] = useState<any>({})

  const createMut = useMutation({ mutationFn: referentialApi.create, onSuccess: () => { qc.invalidateQueries({ queryKey: ['referentials'] }); setModalOpen(false); toast.success(t('common.created')) } })
  const updateMut = useMutation({ mutationFn: ({ id, body }: any) => referentialApi.update(id, body), onSuccess: () => { qc.invalidateQueries({ queryKey: ['referentials'] }); setModalOpen(false); toast.success(t('common.updated')) } })
  const deleteMut = useMutation({ mutationFn: referentialApi.delete, onSuccess: () => { qc.invalidateQueries({ queryKey: ['referentials'] }); toast.success(t('common.deleted')) } })

  const openCreate = () => { setEditing(null); setForm({ locale: 'en', sortOrder: 1, active: true }); setModalOpen(true) }
  const openEdit = (row: any) => { setEditing(row); setForm({ ...row }); setModalOpen(true) }
  const handleSave = () => {
    const body = { ...form, sortOrder: Number(form.sortOrder || 1) }
    if (editing) updateMut.mutate({ id: editing.id, body })
    else createMut.mutate(body)
  }

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('sc.category'), dataIndex: 'category', key: 'category' },
    { title: t('sc.code'), dataIndex: 'code', key: 'code' },
    { title: t('sc.value'), dataIndex: 'value', key: 'value' },
    { title: t('sc.locale'), dataIndex: 'locale', key: 'locale' },
    { title: t('sc.sort'), dataIndex: 'sortOrder', key: 'sortOrder' },
    { title: t('sc.active'), dataIndex: 'active', key: 'active', render: (v: boolean) => <Badge tone={v ? 'success' : 'danger'}>{v ? t('common.yes') : t('common.no')}</Badge> },
    { title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => (
      canEdit ? <div className="flex items-center gap-2">
        <Button size="sm" variant="ghost" onClick={() => openEdit(row)}><Pencil className="w-3.5 h-3.5" /></Button>
        <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: t('common.deleteConfirmTitle'), content: t('common.confirmDelete'), onOk: () => deleteMut.mutate(row.id), okButtonProps: { danger: true } })}><Trash2 className="w-3.5 h-3.5" /></Button>
      </div> : null
    )},
  ]
  return (
    <>
      <Card title={t('sc.referentialDataTitle')} extra={canEdit ? <Button size="sm" onClick={openCreate}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')}</Button> : undefined}>
        <DataTable columns={columns} dataSource={data?.data || []} rowKey="id" loading={isLoading} pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }} />
      </Card>
      <Modal open={modalOpen} title={editing ? t('common.edit') : t('common.add')} onClose={() => setModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleSave} disabled={createMut.isPending || updateMut.isPending}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Select label={t('sc.category')} value={form.category || ''} onChange={v => setForm({ ...form, category: v })} options={[
            { value: '', label: '-- Select Category --' },
            { value: 'COUNTRY', label: 'Country' },
            { value: 'CURRENCY', label: 'Currency' },
            { value: 'ORDER_STATUS', label: 'Order Status' },
            { value: 'PAYMENT_METHOD', label: 'Payment Method' },
            { value: 'SHIPPING_METHOD', label: 'Shipping Method' },
            { value: 'CUSTOMER_TIER', label: 'Customer Tier' },
            { value: 'LANGUAGE', label: 'Language' },
          ]} />
          <Input label={t('sc.code')} value={form.code || ''} onChange={e => setForm({ ...form, code: e.target.value })} />
          <Input label={t('sc.value')} value={form.value || ''} onChange={e => setForm({ ...form, value: e.target.value })} />
          <Select label={t('sc.locale')} value={form.locale || ''} onChange={v => setForm({ ...form, locale: v })} options={[
            { value: '', label: '-- Select Locale --' },
            { value: 'en', label: 'English' },
            { value: 'zh', label: 'Chinese' },
            { value: 'fr', label: 'French' },
            { value: 'ja', label: 'Japanese' },
            { value: 'de', label: 'German' },
          ]} />
          <Input label={t('sc.sort')} type="number" value={form.sortOrder ?? 1} onChange={e => setForm({ ...form, sortOrder: e.target.value })} />
          <div className="flex items-center gap-3"><Switch checked={!!form.active} onChange={v => setForm({ ...form, active: v })} /><span className="text-sm text-slate-700">{t('sc.active')}</span></div>
        </div>
      </Modal>
    </>
  )
}

function AuditLogTab() {
  const { t } = useTranslation()
  const [data, setData] = useState<any[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(true)
  const [filters, setFilters] = useState({ entityType: '', entityId: '', operator: '' })
  const [page, setPage] = useState(0)
  const [size] = useState(10)

  const fetch = async () => {
    setLoading(true)
    try {
      const res = await auditApi.list({
        entityType: filters.entityType || undefined,
        entityId: filters.entityId || undefined,
        operator: filters.operator || undefined,
        page,
        size,
      })
      setData(res.data || [])
      setTotal(res.total || 0)
    } catch (e) {
      console.error(e)
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    fetch()
  }, [page, size])

  return (
    <div className="space-y-4">
      <Card>
        <div className="flex flex-wrap items-end gap-3">
          <div className="flex-1 min-w-[160px]">
            <label className="text-xs text-slate-500 mb-1 block">{t('sc.entityType')}</label>
            <Select
              value={filters.entityType}
              onChange={(v) => setFilters({ ...filters, entityType: v })}
              options={[
                { value: '', label: 'All Types' },
                { value: 'FEATURE_FLAG', label: 'Feature Flag' },
                { value: 'CONFIG_ENTRY', label: 'Config Entry' },
                { value: 'COMPLIANCE_RULE', label: 'Compliance Rule' },
                { value: 'REFERENTIAL', label: 'Referential' },
                { value: 'ROLE', label: 'Role' },
                { value: 'PERMISSION', label: 'Permission' },
                { value: 'ROLE_PERMISSION', label: 'Role Permission' },
                { value: 'ADAPTER', label: 'Adapter' },
                { value: 'WORK_ITEM', label: 'Work Item' },
                { value: 'APPROVAL', label: 'Approval' },
                { value: 'ORDER', label: 'Order' },
                { value: 'PAYMENT', label: 'Payment' },
                { value: 'INVENTORY', label: 'Inventory' },
              ]}
            />
          </div>
          <div className="flex-1 min-w-[160px]">
            <label className="text-xs text-slate-500 mb-1 block">{t('sc.entityId')}</label>
            <input
              className="w-full px-3 py-2 text-sm border border-slate-200 rounded-lg focus:outline-none focus:ring-2 focus:ring-primary-200"
              value={filters.entityId}
              onChange={(e) => setFilters({ ...filters, entityId: e.target.value })}
              placeholder={t('sc.searchIdOrNumber')}
            />
          </div>
          <div className="flex-1 min-w-[160px]">
            <label className="text-xs text-slate-500 mb-1 block">{t('sc.operator')}</label>
            <input
              className="w-full px-3 py-2 text-sm border border-slate-200 rounded-lg focus:outline-none focus:ring-2 focus:ring-primary-200"
              value={filters.operator}
              onChange={(e) => setFilters({ ...filters, operator: e.target.value })}
              placeholder={t('sc.searchUserId')}
            />
          </div>
          <button
            onClick={fetch}
            className="px-4 py-2 bg-primary-500 text-white text-sm font-medium rounded-lg hover:bg-primary-600 transition"
          >
            {t('common.search')}
          </button>
        </div>
      </Card>
      <Card title={t('sc.auditLogsTitle')}>
        <DataTable
          columns={[
            { title: t('sc.timestamp'), dataIndex: 'createdAt', key: 'createdAt', render: (v: string) => v ? new Date(v).toLocaleString() : '-' },
            { title: t('sc.actor'), dataIndex: 'operator', key: 'operator' },
            { title: t('sc.action'), dataIndex: 'action', key: 'action', render: (v: string) => <Badge tone="info">{v}</Badge> },
            { title: t('sc.target'), dataIndex: 'entityType', key: 'entityType', render: (v: string, r: any) => `${v}:${r.entityId}` },
            { title: t('sc.result'), dataIndex: 'result', key: 'result', render: (r: string) => <Badge tone={r === 'SUCCESS' ? 'success' : 'danger'}>{r}</Badge> },
            { title: t('sc.detail'), dataIndex: 'afterSnapshot', key: 'afterSnapshot', render: (v: string) => <span className="text-xs text-slate-500 truncate max-w-[200px] block" title={v}>{v || '-'}</span> },
          ]}
          dataSource={data}
          rowKey="id"
          loading={loading}
          pagination={{ current: page + 1, pageSize: size, total, onChange: (p) => setPage(p - 1) }}
        />
      </Card>
    </div>
  )
}

function ImportExportTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')
  const [jobTypeFilter, setJobTypeFilter] = useState('')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({ queryKey: ['importExportJobs', jobTypeFilter, page, size], queryFn: () => importExportApi.list(jobTypeFilter || undefined, { page, size }) })

  const [importModal, setImportModal] = useState(false)
  const [exportModal, setExportModal] = useState(false)
  const [importForm, setImportForm] = useState({ entityType: 'PRODUCT', name: '' })
  const [exportForm, setExportForm] = useState({ entityType: 'PRODUCT', name: '', recordCount: 0 })
  const [uploadJobId, setUploadJobId] = useState<number | null>(null)
  const [file, setFile] = useState<File | null>(null)

  const createImportMut = useMutation({ mutationFn: importExportApi.createImport, onSuccess: (res) => { setUploadJobId(res.id); toast.success(t('common.importJobCreated')) } })
  const uploadMut = useMutation({ mutationFn: ({ id, file }: { id: number; file: File }) => importExportApi.uploadFile(id, file), onSuccess: () => { qc.invalidateQueries({ queryKey: ['importExportJobs'] }); setUploadJobId(null); setFile(null); setImportModal(false); toast.success(t('common.fileUploaded')) } })
  const createExportMut = useMutation({ mutationFn: importExportApi.createExport, onSuccess: () => { qc.invalidateQueries({ queryKey: ['importExportJobs'] }); setExportModal(false); toast.success(t('common.exportJobCreated')) } })
  const deleteMut = useMutation({ mutationFn: importExportApi.delete, onSuccess: () => qc.invalidateQueries({ queryKey: ['importExportJobs'] }) })

  const downloadTemplate = async (entityType: string) => {
    const csv = await importExportApi.getTemplate(entityType)
    const blob = new Blob([csv], { type: 'text/csv' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `${entityType.toLowerCase()}_template.csv`
    a.click()
    URL.revokeObjectURL(url)
  }

  const handleImport = () => {
    if (!importForm.name) return
    createImportMut.mutate(importForm)
  }

  const handleUpload = () => {
    if (!uploadJobId || !file) return
    uploadMut.mutate({ id: uploadJobId, file })
  }

  const handleExport = () => {
    if (!exportForm.name) return
    createExportMut.mutate(exportForm)
  }

  const jobs = data?.data || []

  return (
    <>
      <Card title={t('sc.importExportJobsTitle')} extra={
        canEdit ? <div className="flex items-center gap-2">
          <Button size="sm" variant="secondary" onClick={() => setImportModal(true)}><Download className="w-3.5 h-3.5 mr-1" />Import</Button>
          <Button size="sm" variant="secondary" onClick={() => setExportModal(true)}><Download className="w-3.5 h-3.5 mr-1" />Export</Button>
        </div> : undefined
      }>
        <div className="mb-4">
          <Select value={jobTypeFilter} onChange={v => setJobTypeFilter(v)} options={[
            { value: '', label: 'All Types' },
            { value: 'IMPORT', label: 'Import' },
            { value: 'EXPORT', label: 'Export' },
          ]} />
        </div>
        <DataTable
          columns={[
            { title: t('oc.id'), dataIndex: 'id', key: 'id' },
            { title: t('sc.type'), dataIndex: 'jobType', key: 'jobType', render: (t: string) => <Badge tone={t === 'IMPORT' ? 'info' : 'success'}>{t}</Badge> },
            { title: t('sc.name'), dataIndex: 'name', key: 'name' },
            { title: 'Entity', dataIndex: 'entityType', key: 'entityType', render: (v: string) => <Badge tone="default">{v}</Badge> },
            { title: t('sc.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone={s === 'COMPLETED' ? 'success' : s === 'RUNNING' ? 'info' : s === 'PENDING' ? 'warning' : 'danger'}>{s}</Badge> },
            { title: 'Total', dataIndex: 'totalRecords', key: 'totalRecords' },
            { title: 'Success', dataIndex: 'successRecords', key: 'successRecords', render: (v: number) => <span className="text-emerald-600">{v}</span> },
            { title: 'Fail', dataIndex: 'failRecords', key: 'failRecords', render: (v: number) => v > 0 ? <span className="text-red-600">{v}</span> : <span>0</span> },
            { title: t('sc.created'), dataIndex: 'createdAt', key: 'createdAt', render: (v: string) => v ? new Date(v).toLocaleString() : '-' },
            { title: t('sc.completed'), dataIndex: 'completedAt', key: 'completedAt', render: (v: string) => v ? new Date(v).toLocaleString() : '-' },
            {
              title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => canEdit ? (
                <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: t('common.deleteConfirmTitle'), content: t('common.confirmDelete'), onOk: () => deleteMut.mutate(row.id), okButtonProps: { danger: true } })}><Trash2 className="w-3.5 h-3.5" /></Button>
              ) : null
            },
          ]}
          dataSource={jobs}
          rowKey="id"
          loading={isLoading}
          pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }}
        />
      </Card>

      {/* Import Modal */}
      <Modal open={importModal} title={t('sc.createImportJob')} onClose={() => { setImportModal(false); setUploadJobId(null); setFile(null) }} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => { setImportModal(false); setUploadJobId(null); setFile(null) }}>{t('common.cancel')}</Button>
          {!uploadJobId ? (
            <Button size="sm" onClick={handleImport} disabled={createImportMut.isPending}>{t('common.next')}</Button>
          ) : (
            <Button size="sm" onClick={handleUpload} disabled={!file || uploadMut.isPending}>{uploadMut.isPending ? t('common.loading') : t('common.submit')}</Button>
          )}
        </div>
      }>
        <div className="space-y-3">
          {!uploadJobId ? (
            <>
              <Select label={t('sc.entityType')} value={importForm.entityType} onChange={v => setImportForm({ ...importForm, entityType: v })} options={[
                { value: 'PRODUCT', label: 'Product' },
                { value: 'STORE', label: 'Store' },
                { value: 'CUSTOMER', label: 'Customer' },
                { value: 'REFERENTIAL', label: 'Referential' },
              ]} />
              <Input label={t('sc.jobName')} value={importForm.name} onChange={e => setImportForm({ ...importForm, name: e.target.value })} placeholder={t('sc.jobNamePlaceholder')} />
              <button onClick={() => downloadTemplate(importForm.entityType)} className="text-xs text-primary-600 hover:text-primary-700 font-medium flex items-center gap-1">
                <Download className="w-3 h-3" />{t('common.download')} CSV Template
              </button>
            </>
          ) : (
            <>
              <p className="text-sm text-slate-600">{t('common.uploadCsvFile')}</p>
              <input
                type="file"
                accept=".csv"
                onChange={(e) => setFile(e.target.files?.[0] || null)}
                className="block w-full text-sm text-slate-600 file:mr-4 file:py-2 file:px-4 file:rounded-lg file:border-0 file:text-sm file:font-medium file:bg-primary-50 file:text-primary-700 hover:file:bg-primary-100"
              />
              {file && <p className="text-xs text-slate-500">{t('common.selected')}: {file.name} ({(file.size / 1024).toFixed(1)} KB)</p>}
            </>
          )}
        </div>
      </Modal>

      {/* Export Modal */}
      <Modal open={exportModal} title={t('sc.createExportJob')} onClose={() => setExportModal(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setExportModal(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleExport} disabled={createExportMut.isPending}>{t('common.submit')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Select label={t('sc.entityType')} value={exportForm.entityType} onChange={v => setExportForm({ ...exportForm, entityType: v })} options={[
            { value: 'PRODUCT', label: 'Product' },
            { value: 'STORE', label: 'Store' },
            { value: 'CUSTOMER', label: 'Customer' },
            { value: 'ORDER', label: 'Order' },
            { value: 'PAYMENT', label: 'Payment' },
          ]} />
          <Input label={t('sc.jobName')} value={exportForm.name} onChange={e => setExportForm({ ...exportForm, name: e.target.value })} />
          <Input label={t('sc.expectedRecordCount')} type="number" value={exportForm.recordCount || ''} onChange={e => setExportForm({ ...exportForm, recordCount: Number(e.target.value) })} />
        </div>
      </Modal>
    </>
  )
}

function ApprovalTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const userRoles = getUserRoles()
  const isSysAdmin = userRoles.includes('sys_admin')
  const isOpsLead = userRoles.includes('ops_lead') || isSysAdmin
  const isFin = userRoles.includes('fin') || isSysAdmin
  const canHandle = usePermission('oc:order:handle')

  const [typeFilter, setTypeFilter] = useState('')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data, isLoading } = useQuery({ queryKey: ['approvals', page, size], queryFn: () => approvalApi.list({ page, size }) })
  const [actionModal, setActionModal] = useState<{ open: boolean; type: 'submit' | 'opsPass' | 'opsReject' | 'finPass' | 'finReject'; row: any } | null>(null)
  const [historyModal, setHistoryModal] = useState<{ open: boolean; row: any; history: any[] } | null>(null)
  const [comment, setComment] = useState('')

  const submitMut = useMutation({
    mutationFn: ({ id, comment }: { id: number; comment?: string }) => approvalApi.submit(id, comment),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['approvals'] }); setActionModal(null); setComment(''); toast.success('Approval submitted') },
  })
  const reviewMut = useMutation({
    mutationFn: ({ id, action, comment }: { id: number; action: 'pass' | 'reject'; comment?: string }) => approvalApi.review(id, action, comment),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['approvals'] }); setActionModal(null); setComment(''); toast.success('Review completed') },
  })
  const historyMut = useMutation({
    mutationFn: (id: number) => approvalApi.history(id),
    onSuccess: (history, id) => {
      const row = approvals.find((a: any) => a.id === id)
      setHistoryModal({ open: true, row, history: history?.data || [] })
    },
  })

  const approvals = (data?.data || []).filter((a: any) => !typeFilter || a.type === typeFilter)

  const openAction = (row: any, type: 'submit' | 'opsPass' | 'opsReject' | 'finPass' | 'finReject') => {
    setActionModal({ open: true, type, row })
    setComment('')
  }

  const handleAction = () => {
    if (!actionModal?.row) return
    const { row, type } = actionModal
    if (type === 'submit') {
      submitMut.mutate({ id: row.id, comment })
    } else if (type === 'opsPass') {
      reviewMut.mutate({ id: row.id, action: 'pass', comment })
    } else if (type === 'opsReject') {
      reviewMut.mutate({ id: row.id, action: 'reject', comment })
    } else if (type === 'finPass') {
      reviewMut.mutate({ id: row.id, action: 'pass', comment })
    } else if (type === 'finReject') {
      reviewMut.mutate({ id: row.id, action: 'reject', comment })
    }
  }

  const statusTone = (s: string) => {
    switch (s) {
      case 'APPROVED': return 'success'
      case 'REJECTED': return 'danger'
      case 'FIN_REVIEW': return 'info'
      case 'OPS_REVIEW': return 'warning'
      default: return 'default'
    }
  }

  const statusLabel = (s: string) => {
    switch (s) {
      case 'PENDING': return t('sc.statusPending')
      case 'OPS_REVIEW': return t('sc.statusOpsReview')
      case 'FIN_REVIEW': return t('sc.statusFinReview')
      case 'APPROVED': return t('sc.statusApproved')
      case 'REJECTED': return t('sc.statusRejected')
      default: return s
    }
  }

  const renderActions = (row: any) => {
    const btns: React.ReactNode[] = []
    // CONFIG_CHANGE auto-approved, no manual action needed
    if (row.type === 'CONFIG_CHANGE') {
      btns.push(
        <Button key="history" size="sm" variant="ghost" onClick={() => historyMut.mutate(row.id)} disabled={historyMut.isPending}>
          <History className="w-3.5 h-3.5 mr-1" />{t('sc.history')}
        </Button>
      )
      return <div className="flex items-center gap-2 flex-wrap">{btns}</div>
    }
    if (row.status === 'PENDING' && canHandle) {
      btns.push(
        <Button key="submit" size="sm" variant="secondary" onClick={() => openAction(row, 'submit')} disabled={submitMut.isPending}>
          <Send className="w-3.5 h-3.5 mr-1" />{t('sc.submitReview')}
        </Button>
      )
    }
    if (row.status === 'OPS_REVIEW' && isOpsLead) {
      btns.push(
        <Button key="opsPass" size="sm" variant="secondary" onClick={() => openAction(row, 'opsPass')} disabled={reviewMut.isPending}>
          <CheckCircle className="w-3.5 h-3.5 mr-1" />{t('sc.opsPass')}
        </Button>,
        <Button key="opsReject" size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => openAction(row, 'opsReject')} disabled={reviewMut.isPending}>
          <XCircle className="w-3.5 h-3.5 mr-1" />{t('sc.opsReject')}
        </Button>
      )
    }
    if (row.status === 'FIN_REVIEW' && isFin) {
      btns.push(
        <Button key="finPass" size="sm" variant="secondary" onClick={() => openAction(row, 'finPass')} disabled={reviewMut.isPending}>
          <CheckCircle className="w-3.5 h-3.5 mr-1" />{t('sc.finPass')}
        </Button>,
        <Button key="finReject" size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => openAction(row, 'finReject')} disabled={reviewMut.isPending}>
          <XCircle className="w-3.5 h-3.5 mr-1" />{t('sc.finReject')}
        </Button>
      )
    }
    btns.push(
      <Button key="history" size="sm" variant="ghost" onClick={() => historyMut.mutate(row.id)} disabled={historyMut.isPending}>
        <History className="w-3.5 h-3.5 mr-1" />{t('sc.history')}
      </Button>
    )
    return <div className="flex items-center gap-2 flex-wrap">{btns}</div>
  }

  const columns = [
    { title: t('sc.approvalNo'), dataIndex: 'approvalNo', key: 'approvalNo' },
    { title: t('sc.type'), dataIndex: 'type', key: 'type', render: (v: string) => <Badge tone="info">{v}</Badge> },
    { title: t('sc.target'), dataIndex: 'targetNo', key: 'targetNo' },
    { title: t('sc.requester'), dataIndex: 'requester', key: 'requester' },
    { title: t('sc.approver'), dataIndex: 'approver', key: 'approver' },
    { title: t('sc.status'), dataIndex: 'status', key: 'status', render: (s: string) => <Badge tone={statusTone(s)}>{statusLabel(s)}</Badge> },
    { title: t('sc.requestedAt'), dataIndex: 'requestedAt', key: 'requestedAt' },
    { title: t('sc.comment'), dataIndex: 'comment', key: 'comment' },
    { title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => renderActions(row) },
  ]

  const actionModalTitle = () => {
    if (!actionModal) return ''
    const map: Record<string, string> = {
      submit: t('sc.submitReview'),
      opsPass: t('sc.opsPass'),
      opsReject: t('sc.opsReject'),
      finPass: t('sc.finPass'),
      finReject: t('sc.finReject'),
    }
    return `${map[actionModal.type]} - #${actionModal.row?.approvalNo || ''}`
  }

  return (
    <>
      <Card title={t('sc.approvalMgmtTitle')} extra={
        <div className="flex items-center gap-3">
          <Select value={typeFilter} onChange={v => setTypeFilter(v)} options={[
            { value: '', label: t('sc.allTypes') },
            { value: 'ORDER_INTERCEPT', label: t('sc.orderIntercept') },
            { value: 'CONFIG_CHANGE', label: t('sc.configChange') },
          ]} />
          <button onClick={() => downloadCSV('approvals.csv', approvals, [
            { key: 'id', label: 'ID' }, { key: 'approvalNo', label: 'Approval No' }, { key: 'status', label: 'Status' },
            { key: 'type', label: 'Type' }, { key: 'requester', label: 'Requester' }, { key: 'requestedAt', label: 'Requested At' }
          ])} className="text-xs text-slate-600 hover:text-slate-800 font-medium flex items-center gap-1 border border-slate-200 rounded-md px-3 py-1.5 hover:bg-slate-50">
            <Download className="w-3 h-3" />Export
          </button>
        </div>
      }>
        <DataTable columns={columns} dataSource={approvals} rowKey="id" loading={isLoading} pagination={{ current: page + 1, pageSize: size, total: data?.total || 0, onChange: (p) => setPage(p - 1) }} />
      </Card>

      {/* Action Modal */}
      <Modal
        open={!!actionModal?.open}
        title={actionModalTitle()}
        onClose={() => { setActionModal(null); setComment('') }}
        footer={
          <div className="flex justify-end gap-2">
            <Button size="sm" variant="secondary" onClick={() => { setActionModal(null); setComment('') }}>{t('common.cancel')}</Button>
            <Button size="sm" onClick={handleAction} disabled={submitMut.isPending || reviewMut.isPending}>{t('common.submit')}</Button>
          </div>
        }
      >
        <div className="space-y-3">
          <Input
            label={t('sc.comment')}
            value={comment}
            onChange={e => setComment(e.target.value)}
            placeholder={t('sc.commentPlaceholder')}
          />
        </div>
      </Modal>

      {/* History Timeline Modal */}
      <Modal
        open={!!historyModal?.open}
        title={`${t('sc.approvalHistory')} - #${historyModal?.row?.approvalNo || ''}`}
        onClose={() => setHistoryModal(null)}
        footer={
          <div className="flex justify-end">
            <Button size="sm" variant="secondary" onClick={() => setHistoryModal(null)}>{t('common.close')}</Button>
          </div>
        }
      >
        <div className="space-y-4 max-h-[400px] overflow-y-auto pr-2">
          {(historyModal?.history?.length || 0) === 0 ? (
            <p className="text-sm text-slate-500 text-center py-4">{t('sc.noHistory')}</p>
          ) : (
            historyModal?.history?.map((h: any) => (
              <div key={h.id} className="relative pl-6 pb-4 border-l-2 border-slate-200 last:border-0">
                <div className="absolute -left-[9px] top-0 w-4 h-4 rounded-full bg-primary-500 border-2 border-white shadow-sm" />
                <div className="space-y-1">
                  <div className="flex items-center gap-2 text-sm">
                    <Badge tone={statusTone(h.toStatus)} size="sm">{statusLabel(h.toStatus)}</Badge>
                    <ArrowRight className="w-3 h-3 text-slate-400" />
                    <span className="text-slate-500 text-xs">{statusLabel(h.fromStatus)}</span>
                  </div>
                  <div className="flex items-center gap-3 text-xs text-slate-500">
                    <span className="flex items-center gap-1"><User className="w-3 h-3" />{h.operator} ({h.operatorRole})</span>
                    <span className="flex items-center gap-1"><Clock className="w-3 h-3" />{h.createdAt}</span>
                  </div>
                  {h.comment && <p className="text-sm text-slate-600 bg-slate-50 rounded-md px-2 py-1">{h.comment}</p>}
                </div>
              </div>
            ))
          )}
        </div>
      </Modal>
    </>
  )
}

function PermissionTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:role:edit')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const { data: roles, isLoading: rolesLoading } = useQuery({ queryKey: ['roles', page, size], queryFn: () => roleApi.list({ page, size }) })
  const { data: permissions } = useQuery({ queryKey: ['permissions'], queryFn: () => permissionApi.list() })

  const [modalOpen, setModalOpen] = useState(false)
  const [editing, setEditing] = useState<any>(null)
  const [form, setForm] = useState<any>({})
  const [permModal, setPermModal] = useState<{ open: boolean; role: any } | null>(null)
  const [rolePermIds, setRolePermIds] = useState<number[]>([])

  const createMut = useMutation({ mutationFn: roleApi.create, onSuccess: () => { qc.invalidateQueries({ queryKey: ['roles'] }); setModalOpen(false); toast.success(t('common.roleCreated')) } })
  const updateMut = useMutation({ mutationFn: ({ id, body }: any) => roleApi.update(id, body), onSuccess: () => { qc.invalidateQueries({ queryKey: ['roles'] }); setModalOpen(false); toast.success(t('common.roleUpdated')) } })
  const deleteMut = useMutation({ mutationFn: roleApi.delete, onSuccess: () => qc.invalidateQueries({ queryKey: ['roles'] }) })
  const assignMut = useMutation({ mutationFn: ({ roleId, permissionId }: any) => roleApi.assignPermission(roleId, permissionId), onSuccess: () => { qc.invalidateQueries({ queryKey: ['rolePermissions'] }); loadRolePerms(permModal?.role?.id) } })
  const revokeMut = useMutation({ mutationFn: ({ roleId, permissionId }: any) => roleApi.revokePermission(roleId, permissionId), onSuccess: () => { qc.invalidateQueries({ queryKey: ['rolePermissions'] }); loadRolePerms(permModal?.role?.id) } })

  const openCreate = () => { setEditing(null); setForm({}); setModalOpen(true) }
  const openEdit = (row: any) => { setEditing(row); setForm({ ...row }); setModalOpen(true) }
  const handleSave = () => {
    if (editing) updateMut.mutate({ id: editing.id, body: form })
    else createMut.mutate(form)
  }

  const openPermModal = async (role: any) => {
    setPermModal({ open: true, role })
    await loadRolePerms(role.id)
  }

  const loadRolePerms = async (roleId?: number) => {
    if (!roleId) return
    try {
      const res = await roleApi.getPermissions(roleId)
      setRolePermIds(res?.data || [])
    } catch (e) {
      setRolePermIds([])
    }
  }

  const togglePerm = (permId: number, roleId: number) => {
    if (rolePermIds.includes(permId)) {
      revokeMut.mutate({ roleId, permissionId: permId })
      setRolePermIds(prev => prev.filter(id => id !== permId))
    } else {
      assignMut.mutate({ roleId, permissionId: permId })
      setRolePermIds(prev => [...prev, permId])
    }
  }

  const allPerms = permissions?.data || []
  const permModules = Array.from(new Set(allPerms.map((p: any) => p.module || 'General')))

  return (
    <>
      <Card title={t('sc.permissionMgmtTitle')} extra={canEdit ? <Button size="sm" onClick={openCreate}><Plus className="w-3.5 h-3.5 mr-1" />{t('common.add')}</Button> : undefined}>
        <DataTable
          columns={[
            { title: t('oc.id'), dataIndex: 'id', key: 'id' },
            { title: t('sc.roleCode'), dataIndex: 'roleCode', key: 'roleCode', render: (v: string) => <Badge tone="info">{v}</Badge> },
            { title: t('sc.roleName'), dataIndex: 'roleName', key: 'roleName' },
            { title: t('sc.permissions'), dataIndex: 'permissions', key: 'permissions', render: (v: string[]) => (v || []).join(', ') || '-' },
            { title: t('sc.description'), dataIndex: 'description', key: 'description', render: (v: string) => v || '-' },
            {
              title: t('sc.actions'), key: 'actions', render: (_: any, row: any) => (
                canEdit ? <div className="flex items-center gap-2">
                  <Button size="sm" variant="ghost" onClick={() => openEdit(row)}><Pencil className="w-3.5 h-3.5" /></Button>
                  <Button size="sm" variant="secondary" onClick={() => openPermModal(row)}><Lock className="w-3.5 h-3.5 mr-1" />{t('sc.permissions')}</Button>
                  <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={() => confirmDialog({ title: t('common.deleteConfirmTitle'), content: t('common.confirmDelete'), onOk: () => deleteMut.mutate(row.id), okButtonProps: { danger: true } })}><Trash2 className="w-3.5 h-3.5" /></Button>
                </div> : null
              ),
            },
          ]}
          dataSource={roles?.data || []}
          rowKey="id"
          loading={rolesLoading}
          pagination={{ current: page + 1, pageSize: size, total: roles?.total || 0, onChange: (p) => setPage(p - 1) }}
        />
      </Card>

      <Modal open={modalOpen} title={editing ? t('common.edit') : t('common.add')} onClose={() => setModalOpen(false)} footer={
        <div className="flex justify-end gap-2">
          <Button size="sm" variant="secondary" onClick={() => setModalOpen(false)}>{t('common.cancel')}</Button>
          <Button size="sm" onClick={handleSave} disabled={createMut.isPending || updateMut.isPending}>{t('common.save')}</Button>
        </div>
      }>
        <div className="space-y-3">
          <Input label={t('sc.roleCode')} value={form.roleCode || ''} onChange={e => setForm({ ...form, roleCode: e.target.value })} placeholder="e.g. STORE_MANAGER" />
          <Input label={t('sc.roleName')} value={form.roleName || ''} onChange={e => setForm({ ...form, roleName: e.target.value })} />
          <TextArea label={t('sc.description')} value={form.description || ''} onChange={e => setForm({ ...form, description: e.target.value })} rows={3} />
        </div>
      </Modal>

      <Modal open={!!permModal?.open} title={`${t('sc.permissions')} - ${permModal?.role?.roleCode || ''}`} onClose={() => setPermModal(null)} footer={
        <div className="flex justify-end">
          <Button size="sm" variant="secondary" onClick={() => setPermModal(null)}>{t('common.close')}</Button>
        </div>
      }>
        <div className="space-y-4 max-h-[400px] overflow-y-auto pr-1">
          {permModules.map((mod: string) => (
            <div key={mod}>
              <h4 className="text-xs font-semibold text-slate-500 uppercase tracking-wider mb-2">{mod}</h4>
              <div className="space-y-1.5">
                {allPerms.filter((p: any) => (p.module || 'General') === mod).map((p: any) => (
                  <label key={p.id} className="flex items-center gap-2 p-2 rounded-lg hover:bg-slate-50 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={rolePermIds.includes(p.id)}
                      onChange={() => togglePerm(p.id, permModal!.role.id)}
                      className="w-4 h-4 rounded border-slate-300 text-primary-600"
                    />
                    <span className="text-sm text-slate-700">{p.permName}</span>
                    <span className="text-xs text-slate-400 font-mono">{p.permCode}</span>
                  </label>
                ))}
              </div>
            </div>
          ))}
          {allPerms.length === 0 && <p className="text-sm text-slate-400 text-center py-4">No permissions defined yet. Create permissions first.</p>}
        </div>
      </Modal>
    </>
  )
}

export default function SCPage() {
  const { t } = useTranslation()
  const location = useLocation()
  const activeTab = location.pathname.split('/').pop() || 'services'

  const tabTitleMap: Record<string, { title: string; subtitle: string }> = {
    services: { title: t('sc.serviceRegistryTitle'), subtitle: t('sc.serviceRegistrySubtitle') },
    flags: { title: t('sc.featureFlagsTitle'), subtitle: t('sc.featureFlagsSubtitle') },
    configs: { title: t('sc.configEntriesTitle'), subtitle: t('sc.configEntriesSubtitle') },
    compliance: { title: t('sc.complianceRulesTitle'), subtitle: t('sc.complianceRulesSubtitle') },
    referentials: { title: t('sc.referentialDataTitle'), subtitle: t('sc.referentialDataSubtitle') },
    audit: { title: t('sc.auditLogsTitle'), subtitle: t('sc.auditLogsSubtitle') },
    importexport: { title: t('sc.importExportJobsTitle'), subtitle: t('sc.importExportJobsSubtitle') },
    approvals: { title: t('sc.approvalMgmtTitle'), subtitle: t('sc.approvalMgmtSubtitle') },
    permissions: { title: t('sc.permissionMgmtTitle'), subtitle: t('sc.permissionMgmtSubtitle') },
  }
  const currentTitle = tabTitleMap[activeTab] || tabTitleMap.services

  return (
    <div className="space-y-6">
      <div className="flex items-start justify-between">
        <div>
          <h1 className="text-2xl font-bold text-slate-800">{currentTitle.title}</h1>
          <p className="text-sm text-slate-500 mt-1">{currentTitle.subtitle}</p>
        </div>
      </div>
      {activeTab === 'services' && <ServiceRegistryTab />}
      {activeTab === 'flags' && <FeatureFlagTab />}
      {activeTab === 'configs' && <ConfigCenterTab />}
      {activeTab === 'compliance' && <ComplianceTab />}
      {activeTab === 'referentials' && <ReferentialTab />}
      {activeTab === 'audit' && <AuditLogTab />}
      {activeTab === 'importexport' && <ImportExportTab />}
      {activeTab === 'approvals' && <ApprovalTab />}
      {activeTab === 'permissions' && <PermissionTab />}
    </div>
  )
}
