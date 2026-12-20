import NativeSelect from '@/components/ui/NativeSelect'
import ApprovalChainViewer, { type ApprovalStep } from '@/components/ApprovalChainViewer'
import { useMemo, useState } from 'react'
import { Link, Navigate, useLocation } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  CheckCircle,
  Download,
  History,
  Lock,
  RefreshCw,
  Search,
  Send,
  XCircle,
} from 'lucide-react'
import { usePermission } from '@/hooks/usePermission'
import { useRoles } from '@/hooks/useRoles'
import { hasPermission } from '@/services/permissions'
import { useConsole } from '@/contexts/ConsoleContext'
import { useToast } from '@/contexts/ToastContext'
import {
  approvalApi,
  auditApi,
  complianceRuleApi,
  configApi,
  permissionApi,
  referentialApi,
  roleApi,
} from '@/services/api'
import { downloadCSV } from '@/utils/export'
import { formatDateTime } from '@/utils/format'
import { apiErrorMessage } from '@/utils/errors'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import Card from '@/components/ui/Card'
import StatusInline from '@/components/ui/StatusInline'
import Tag from '@/components/ui/Tag'
import DataTable from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import TextArea from '@/components/ui/TextArea'
import Modal from '@/components/ui/Modal'
import Drawer from '@/components/ui/Drawer'
import ServiceRegistryTab from './ServiceRegistryTab'

function unwrapRows(res: any): any[] {
  if (Array.isArray(res)) return res
  if (Array.isArray(res?.data)) return res.data
  if (Array.isArray(res?.content)) return res.content
  return []
}

function unwrapTotal(res: any): number {
  if (typeof res?.total === 'number') return res.total
  if (typeof res?.totalElements === 'number') return res.totalElements
  return unwrapRows(res).length
}

function prettyJson(value: any): string {
  if (value === null || value === undefined || value === '') return '—'
  if (typeof value === 'string') {
    try {
      return JSON.stringify(JSON.parse(value), null, 2)
    } catch {
      return value
    }
  }
  try {
    return JSON.stringify(value, null, 2)
  } catch {
    return String(value)
  }
}

function ConfigManagementTab() {
  const { t } = useTranslation()
  const { state } = useConsole()
  const roles = useRoles()
  const canViewPolicy = hasPermission(roles, 'dc:dashboard:view')
  const workspace = state.currentWorkspace
  const tenantId = workspace?.tenantId || ''
  const maisonId = workspace?.maisonId || workspace?.tenantId || ''

  const definitionsQuery = useQuery({
    queryKey: ['config-definitions'],
    queryFn: () => configApi.definitions(),
  })
  const effectiveQuery = useQuery({
    queryKey: ['sc-config-effective', workspace?.id, tenantId, maisonId],
    queryFn: () => configApi.detailed({ tenantId, maisonId, channelType: 'web' }),
    enabled: Boolean(workspace),
  })

  const definitions = Array.isArray(definitionsQuery.data) ? definitionsQuery.data : []
  const effectiveItems = Array.isArray(effectiveQuery.data) ? effectiveQuery.data : []

  const configDescription = (key: string, raw?: string) => {
    const translationKey = `workspace.configDescriptions.${String(key || '').replace(/\./g, '_')}`
    const translated = t(translationKey, { defaultValue: '' })
    return translated || raw || '—'
  }

  const definitionColumns = [
    { title: t('sc.configKey'), dataIndex: 'key', key: 'key', width: 200, render: (v: string) => <span className="font-mono text-xs break-all">{v}</span> },
    { title: t('workspace.configScope'), dataIndex: 'ownerLevel', key: 'ownerLevel', render: (v: string) => <Tag>{v || '—'}</Tag> },
    { title: t('dc.type'), dataIndex: 'type', key: 'type', render: (v?: string) => <span className="font-mono text-xs text-surface-secondary">{v || '—'}</span> },
    {
      title: t('common.description'),
      dataIndex: 'description',
      key: 'description',
      width: 260,
      render: (v: string, row: any) => (
        <span className="block min-w-[220px] max-w-[320px] whitespace-normal text-[13px] leading-relaxed text-surface-secondary">
          {configDescription(row?.key, v)}
        </span>
      ),
    },
    {
      title: t('workspace.hardConstraint', { defaultValue: 'Hard constraint' }),
      dataIndex: 'groupHardConstraint',
      key: 'groupHardConstraint',
      render: (v: boolean) => v ? <Tag tone="gold">{t('common.yes')}</Tag> : <span className="text-surface-muted">—</span>,
    },
    {
      title: t('workspace.externalReadOnly', { defaultValue: 'External read-only' }),
      dataIndex: 'externalReadOnly',
      key: 'externalReadOnly',
      render: (v: boolean, row: any) => {
        const external = v || String(row?.ownerLevel || '').toUpperCase() === 'EXTERNAL' || String(row?.type || '').toUpperCase() === 'EXTERNAL'
        return external ? <Tag>{t('workspace.configExternal')}</Tag> : <span className="text-surface-muted">—</span>
      },
    },
    {
      title: t('sc.allowedValues', { defaultValue: 'Allowed values / range' }),
      key: 'constraints',
      render: (_: any, row: any) => {
        const parts = [
          row?.allowedValues || '',
          row?.min !== undefined || row?.max !== undefined ? `${row?.min ?? '—'} ~ ${row?.max ?? '—'}` : '',
        ].filter(Boolean)
        return <span className="text-xs text-surface-muted">{parts.join(' · ') || '—'}</span>
      },
    },
    { title: t('sc.defaultValue', { defaultValue: 'Default' }), dataIndex: 'defaultValue', key: 'defaultValue', render: (v: any) => v !== undefined && v !== null && v !== '' ? String(v) : '—' },
  ]

  const effectiveColumns = [
    { title: t('sc.configKey'), dataIndex: 'key', key: 'key', width: 220, render: (v: string) => <span className="font-mono text-xs break-all">{v}</span> },
    { title: t('sc.configValue'), dataIndex: 'value', key: 'value', width: 180, render: (v: any) => <span className="font-mono text-xs break-all text-surface-ink">{v === null || v === undefined || v === '' ? '—' : typeof v === 'object' ? JSON.stringify(v) : String(v)}</span> },
    { title: t('workspace.configScope'), dataIndex: 'scope', key: 'scope', render: (v: string) => <Tag>{v || '—'}</Tag> },
    {
      title: t('workspace.configStatus'),
      dataIndex: 'status',
      key: 'status',
      render: (v: string, row: any) => {
        const status = v || (row?.locked ? 'LOCKED' : 'SET')
        const tone = status === 'LOCKED' ? 'warning' : status === 'EXTERNAL_READONLY' || status === 'INHERITED' ? 'info' : status === 'MISSING' || status === 'DISABLED' ? 'default' : 'success'
        return <StatusInline tone={tone} label={t(`workspace.configStatuses.${status}`, { defaultValue: status })} />
      },
    },
    { title: t('workspace.configVersion'), dataIndex: 'version', key: 'version', render: (v: any) => v !== null && v !== undefined ? `v${v}` : '—' },
  ]

  return (
    <div className="space-y-4">
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info">
        {t('sc.governedConfigNotice', { defaultValue: 'Configuration is read-only here. Use Business Policies / Policy Release for governed draft → validate → independent approval → prepare → activate → rollback workflows; external master data is always read-only.' })}
        <div className="flex flex-wrap gap-3 mt-2">
          {canViewPolicy && <Link to="/workspace" className="underline font-medium">{t('workspace.effectiveConfig')}</Link>}
          {canViewPolicy && <Link to="/policy" className="underline font-medium">{t('policy.title')}</Link>}
        </div>
      </div>

      <Card title={t('sc.configDefinitionsTitle', { defaultValue: 'Authoritative configuration definitions' })} bodyClassName="p-0">
        {definitionsQuery.isLoading ? (
          <PageState state="loading" compact />
        ) : definitionsQuery.isError ? (
          <EmptyState variant="error" description={apiErrorMessage(definitionsQuery.error, t, 'sc.loadFailed')} onRetry={() => void definitionsQuery.refetch()} />
        ) : definitions.length === 0 ? (
          <EmptyState variant="empty" />
        ) : (
          <DataTable
            embedded
            columns={definitionColumns}
            dataSource={definitions}
            rowKey="key"
            loading={definitionsQuery.isFetching}
            empty={<EmptyState variant="empty" compact />}
          />
        )}
      </Card>

      <Card
        title={t('sc.effectiveConfigTitle', { defaultValue: 'Effective configuration (read-only)' })}
        extra={<Button variant="secondary" size="sm" loading={effectiveQuery.isFetching} onClick={() => void effectiveQuery.refetch()}><RefreshCw className="w-3.5 h-3.5" aria-hidden="true" /> {t('common.refresh')}</Button>}
        bodyClassName="p-0"
      >
        {effectiveQuery.isLoading ? (
          <PageState state="loading" compact />
        ) : effectiveQuery.isError ? (
          <EmptyState variant="error" description={apiErrorMessage(effectiveQuery.error, t, 'workspace.configLoadFailed')} onRetry={() => void effectiveQuery.refetch()} />
        ) : effectiveItems.length === 0 ? (
          <EmptyState variant="empty" />
        ) : (
          <DataTable
            embedded
            columns={effectiveColumns}
            dataSource={effectiveItems}
            rowKey="key"
            loading={effectiveQuery.isFetching}
            caption={t('workspace.effectiveConfig')}
          />
        )}
      </Card>
    </div>
  )
}

function ComplianceTab() {
  const { t } = useTranslation()
  const [page, setPage] = useState(0)
  const [size] = useState(20)
  const [search, setSearch] = useState('')
  const query = useQuery({
    queryKey: ['complianceRules', page, size],
    queryFn: () => complianceRuleApi.list({ page, size }),
  })
  const rows = unwrapRows(query.data).filter((row: any) => {
    const q = search.trim().toLowerCase()
    if (!q) return true
    return [row.name, row.ruleType, row.conditionExpr, row.action].some((v) => String(v || '').toLowerCase().includes(q))
  })

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('sc.ruleType'), dataIndex: 'ruleType', key: 'ruleType' },
    { title: t('sc.name'), dataIndex: 'name', key: 'name' },
    { title: t('sc.condition'), dataIndex: 'conditionExpr', key: 'conditionExpr', render: (v: string) => <span className="font-mono text-xs break-all">{v || '—'}</span> },
    {
      title: t('sc.action'), dataIndex: 'action', key: 'action',
      render: (v: string) => <Tag>{v || '—'}</Tag>,
    },
    {
      title: t('sc.active'), dataIndex: 'active', key: 'active',
      render: (v: boolean) => <StatusInline tone={v ? 'success' : 'default'} label={v ? t('common.yes') : t('common.no')} />,
    },
    {
      title: t('sc.grayScale'), dataIndex: 'grayScale', key: 'grayScale',
      render: (v: boolean) => <StatusInline tone={v ? 'warning' : 'default'} label={v ? t('common.yes') : t('common.no')} />,
    },
  ]

  return (
    <div className="space-y-4">
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info">
        {t('sc.complianceReadOnlyNotice', { defaultValue: 'Compliance rules are read-only in this view. Policy and compliance changes must go through the governed draft → validate → independent approval → release workflow.' })}
      </div>
      <Card
        title={t('sc.complianceRulesTitle')}
        extra={
          <Button variant="secondary" size="sm" loading={query.isFetching} onClick={() => void query.refetch()}>
            <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" /> {t('common.refresh')}
          </Button>
        }
        bodyClassName="p-0"
      >
        <div className="border-b border-surface-border px-5 py-4">
          <div className="relative max-w-sm">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
            <input
              type="search"
              aria-label={t('common.search')}
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={t('sc.searchRules', { defaultValue: 'Search rules...' })}
              className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card py-2 pl-9 pr-3 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
            />
          </div>
        </div>
        {query.isLoading ? (
          <PageState state="loading" compact />
        ) : query.isError ? (
          <EmptyState variant="error" description={apiErrorMessage(query.error, t, 'sc.loadFailed')} onRetry={() => void query.refetch()} />
        ) : (
          <DataTable
            embedded
            columns={columns}
            dataSource={rows}
            rowKey="id"
            loading={query.isFetching}
            empty={<EmptyState variant="empty" compact />}
            pagination={{
              current: page + 1,
              pageSize: size,
              total: unwrapTotal(query.data),
              onChange: (p) => setPage(p - 1),
            }}
          />
        )}
      </Card>
    </div>
  )
}

function ReferentialTab() {
  const { t } = useTranslation()
  const [category, setCategory] = useState('')
  const [page, setPage] = useState(0)
  const [size] = useState(20)
  const query = useQuery({
    queryKey: ['referentials', category, page, size],
    queryFn: () => referentialApi.list({ category: category || undefined, page, size }),
  })
  const rows = unwrapRows(query.data)

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('sc.category'), dataIndex: 'category', key: 'category', render: (v: string) => <Tag>{v || '—'}</Tag> },
    { title: t('sc.code'), dataIndex: 'code', key: 'code', render: (v: string) => <span className="font-mono text-xs">{v || '—'}</span> },
    { title: t('sc.value'), dataIndex: 'value', key: 'value' },
    { title: t('sc.locale'), dataIndex: 'locale', key: 'locale' },
    { title: t('sc.sort'), dataIndex: 'sortOrder', key: 'sortOrder' },
    { title: t('sc.active'), dataIndex: 'active', key: 'active', render: (v: boolean) => <StatusInline tone={v ? 'success' : 'default'} label={v ? t('common.yes') : t('common.no')} /> },
  ]

  return (
    <div className="space-y-4">
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info">
        {t('sc.referentialReadOnlyNotice', { defaultValue: 'External master data and referential tables are read-only in CE; edits are rejected server-side.' })}
      </div>
      <Card
        title={t('sc.referentialDataTitle')}
        bodyClassName="p-0"
        extra={
          <div className="flex flex-wrap items-center gap-2">
            <NativeSelect
              aria-label={t('sc.category')}
              value={category}
              onChange={(e) => { setCategory(e.target.value); setPage(0) }}
              className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
            >
              <option value="">{t('common.all')}</option>
              {['COUNTRY', 'CURRENCY', 'ORDER_STATUS', 'PAYMENT_METHOD', 'SHIPPING_METHOD', 'CUSTOMER_TIER', 'LANGUAGE'].map((cat) => (
                <option key={cat} value={cat}>{cat}</option>
              ))}
            </NativeSelect>
            <Button variant="secondary" size="sm" loading={query.isFetching} onClick={() => void query.refetch()}>
              <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" /> {t('common.refresh')}
            </Button>
          </div>
        }
      >
        {query.isLoading ? (
          <PageState state="loading" compact />
        ) : query.isError ? (
          <EmptyState variant="error" description={apiErrorMessage(query.error, t, 'sc.loadFailed')} onRetry={() => void query.refetch()} />
        ) : (
          <DataTable
            embedded
            columns={columns}
            dataSource={rows}
            rowKey="id"
            loading={query.isFetching}
            empty={<EmptyState variant="empty" compact />}
            pagination={{
              current: page + 1,
              pageSize: size,
              total: unwrapTotal(query.data),
              onChange: (p) => setPage(p - 1),
            }}
          />
        )}
      </Card>
    </div>
  )
}

function AuditLogTab() {
  const { t } = useTranslation()
  const canExport = usePermission('sc:audit:export')
  const [filters, setFilters] = useState({ entityType: '', entityId: '', operator: '', startDate: '', endDate: '' })
  const [applied, setApplied] = useState(filters)
  const [page, setPage] = useState(0)
  const [size] = useState(20)
  const [selected, setSelected] = useState<any | null>(null)
  const [exporting, setExporting] = useState(false)

  const query = useQuery({
    queryKey: ['auditLogs', applied, page, size],
    queryFn: () => auditApi.list({
      entityType: applied.entityType || undefined,
      entityId: applied.entityId || undefined,
      operator: applied.operator || undefined,
      startDate: applied.startDate || undefined,
      endDate: applied.endDate || undefined,
      page,
      size,
    }),
  })
  const rows = unwrapRows(query.data)
  const total = unwrapTotal(query.data)

  const applySearch = () => {
    setPage(0)
    setApplied({ ...filters })
  }
  const resetSearch = () => {
    const empty = { entityType: '', entityId: '', operator: '', startDate: '', endDate: '' }
    setFilters(empty)
    setApplied(empty)
    setPage(0)
  }
  const exportAudit = async () => {
    setExporting(true)
    try {
      const res = await auditApi.list({
        entityType: applied.entityType || undefined,
        entityId: applied.entityId || undefined,
        operator: applied.operator || undefined,
        startDate: applied.startDate || undefined,
        endDate: applied.endDate || undefined,
        page: 0,
        size: 1000,
      })
      const exportRows = unwrapRows(res)
      downloadCSV('audit-logs.csv', exportRows, [
        { key: 'createdAt', label: t('sc.timestamp') },
        { key: 'operator', label: t('sc.actor') },
        { key: 'action', label: t('sc.action') },
        { key: 'entityType', label: t('sc.entityType') },
        { key: 'entityId', label: t('sc.entityId') },
        { key: 'result', label: t('sc.result') },
      ])
    } finally {
      setExporting(false)
    }
  }

  const columns = [
    { title: t('sc.timestamp'), dataIndex: 'createdAt', key: 'createdAt', render: (v: string) => formatDateTime(v) },
    { title: t('sc.actor'), dataIndex: 'operator', key: 'operator' },
    { title: t('sc.action'), dataIndex: 'action', key: 'action', render: (v: string) => <Tag>{v || '—'}</Tag> },
    { title: t('sc.target'), dataIndex: 'entityType', key: 'entityType', render: (v: string, row: any) => <span className="font-mono text-xs">{v || '—'}:{row.entityId || '—'}</span> },
    { title: t('sc.result'), dataIndex: 'result', key: 'result', render: (v: string) => <StatusInline tone={v === 'SUCCESS' ? 'success' : 'danger'} label={v || '—'} /> },
    {
      title: t('sc.detail'), key: 'detail',
      render: (_: any, row: any) => (
        <button type="button" onClick={() => setSelected(row)} className="min-h-[32px] px-2.5 py-1 rounded-md border border-surface-border text-xs hover:bg-surface-subtle">
          {t('common.view')}
        </button>
      ),
    },
  ]

  return (
    <div className="space-y-4">
      <Card>
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-3 items-end">
          <div>
            <label className="text-xs text-surface-muted mb-1 block" htmlFor="audit-entity-type">{t('sc.entityType')}</label>
            <NativeSelect
              id="audit-entity-type"
              value={filters.entityType}
              onChange={(e) => setFilters({ ...filters, entityType: e.target.value })}
              className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
            >
              <option value="">{t('common.all')}</option>
              {['FEATURE_FLAG', 'CONFIG_ENTRY', 'COMPLIANCE_RULE', 'REFERENTIAL', 'ROLE', 'PERMISSION', 'ROLE_PERMISSION', 'ADAPTER', 'WORK_ITEM', 'APPROVAL', 'ORDER', 'PAYMENT', 'INVENTORY', 'POLICY_RELEASE'].map((type) => (
                <option key={type} value={type}>{type}</option>
              ))}
            </NativeSelect>
          </div>
          <div>
            <label className="text-xs text-surface-muted mb-1 block" htmlFor="audit-entity-id">{t('sc.entityId')}</label>
            <input id="audit-entity-id" value={filters.entityId} onChange={(e) => setFilters({ ...filters, entityId: e.target.value })} placeholder={t('sc.searchIdOrNumber')} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30" />
          </div>
          <div>
            <label className="text-xs text-surface-muted mb-1 block" htmlFor="audit-operator">{t('sc.operator')}</label>
            <input id="audit-operator" value={filters.operator} onChange={(e) => setFilters({ ...filters, operator: e.target.value })} placeholder={t('sc.searchUserId')} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30" />
          </div>
          <div>
            <label className="text-xs text-surface-muted mb-1 block" htmlFor="audit-start">{t('sc.startDate', { defaultValue: 'Start date' })}</label>
            <input id="audit-start" type="date" value={filters.startDate} onChange={(e) => setFilters({ ...filters, startDate: e.target.value })} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30" />
          </div>
          <div>
            <label className="text-xs text-surface-muted mb-1 block" htmlFor="audit-end">{t('sc.endDate', { defaultValue: 'End date' })}</label>
            <input id="audit-end" type="date" value={filters.endDate} onChange={(e) => setFilters({ ...filters, endDate: e.target.value })} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30" />
          </div>
        </div>
        <div className="flex flex-wrap gap-2 mt-3">
          <Button size="sm" onClick={applySearch}>{t('common.search')}</Button>
          <Button size="sm" variant="secondary" onClick={resetSearch}>{t('common.reset')}</Button>
          {canExport && (
            <Button size="sm" variant="secondary" loading={exporting} onClick={() => void exportAudit()}>
              <Download className="w-3.5 h-3.5" aria-hidden="true" /> {t('common.export')}
            </Button>
          )}
        </div>
      </Card>
      <Card title={t('sc.auditLogsTitle')} bodyClassName="p-0" extra={<Button variant="secondary" size="sm" loading={query.isFetching} onClick={() => void query.refetch()}><RefreshCw className="w-3.5 h-3.5" aria-hidden="true" /> {t('common.refresh')}</Button>}>
        {query.isLoading ? (
          <PageState state="loading" compact />
        ) : query.isError ? (
          <EmptyState variant="error" description={apiErrorMessage(query.error, t, 'sc.loadFailed')} onRetry={() => void query.refetch()} />
        ) : (
          <DataTable
            embedded
            columns={columns}
            dataSource={rows}
            rowKey={(row: any) => row.id ?? `${row.entityType}-${row.createdAt}-${row.action}`}
            loading={query.isFetching}
            empty={<EmptyState variant="empty" compact />}
            pagination={{ current: page + 1, pageSize: size, total, onChange: (p) => setPage(p - 1) }}
          />
        )}
      </Card>
      <Drawer open={!!selected} onClose={() => setSelected(null)} title={t('sc.auditDetailTitle', { defaultValue: 'Audit detail' })} width={640}>
        {selected && (
          <div className="space-y-4 text-sm">
            <dl className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
              <div><dt className="text-surface-muted">{t('sc.timestamp')}</dt><dd className="mt-0.5">{formatDateTime(selected.createdAt)}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.actor')}</dt><dd className="mt-0.5">{selected.operator || '—'}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.action')}</dt><dd className="mt-0.5 font-mono">{selected.action || '—'}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.target')}</dt><dd className="mt-0.5 font-mono break-all">{selected.entityType}:{selected.entityId}</dd></div>
            </dl>
            <div>
              <div className="text-xs font-medium text-surface-secondary mb-1">{t('sc.beforeSnapshot', { defaultValue: 'Before snapshot' })}</div>
              <pre className="rounded-md bg-surface-subtle border border-surface-border p-3 text-xs overflow-auto max-h-52 whitespace-pre-wrap break-all">{prettyJson(selected.beforeSnapshot)}</pre>
            </div>
            <div>
              <div className="text-xs font-medium text-surface-secondary mb-1">{t('sc.afterSnapshot', { defaultValue: 'After snapshot' })}</div>
              <pre className="rounded-md bg-surface-subtle border border-surface-border p-3 text-xs overflow-auto max-h-52 whitespace-pre-wrap break-all">{prettyJson(selected.afterSnapshot)}</pre>
            </div>
          </div>
        )}
      </Drawer>
    </div>
  )
}

function ApprovalTab() {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const roles = useRoles()
  const { showToast } = useToast()
  const canHandle = hasPermission(roles, 'sc:approval:handle')
  const canExport = hasPermission(roles, 'sc:audit:export') || hasPermission(roles, 'oc:order:export')
  const isSysAdmin = roles.includes('sys_admin')
  const isOpsLead = roles.includes('ops_lead') || isSysAdmin
  const isFin = roles.includes('fin') || isSysAdmin

  const [typeFilter, setTypeFilter] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [page, setPage] = useState(0)
  const [size] = useState(10)
  const [actionModal, setActionModal] = useState<{ open: boolean; type: 'submit' | 'opsPass' | 'opsReject' | 'finPass' | 'finReject'; row: any } | null>(null)
  const [historyModal, setHistoryModal] = useState<{ open: boolean; row: any; history: any[] } | null>(null)
  const [comment, setComment] = useState('')
  const [modalError, setModalError] = useState<string | null>(null)

  const query = useQuery({
    queryKey: ['approvals', statusFilter],
    queryFn: () => approvalApi.list({ page: 0, size: 500, status: statusFilter || undefined }),
  })

  const submitMut = useMutation({
    mutationFn: ({ id, comment: value }: { id: number; comment?: string }) => approvalApi.submit(id, value),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ['approvals'] }); setActionModal(null); setComment(''); showToast(t('sc.approvalSubmitted', { defaultValue: 'Approval submitted' }), 'success') },
    onError: (e: any) => setModalError(apiErrorMessage(e, t, 'sc.actionFailed')),
  })
  const reviewMut = useMutation({
    mutationFn: ({ id, action, comment: value }: { id: number; action: 'pass' | 'reject'; comment?: string }) => approvalApi.review(id, action, value),
    onSuccess: () => { void qc.invalidateQueries({ queryKey: ['approvals'] }); setActionModal(null); setComment(''); showToast(t('sc.reviewCompleted', { defaultValue: 'Review completed' }), 'success') },
    onError: (e: any) => setModalError(apiErrorMessage(e, t, 'sc.actionFailed')),
  })
  const historyMut = useMutation({
    mutationFn: (id: number) => approvalApi.history(id, { page: 0, size: 200 }),
    onSuccess: (history, id) => {
      const row = allApprovals.find((a: any) => a.id === id)
      setHistoryModal({ open: true, row, history: unwrapRows(history) })
    },
    onError: (e: any) => showToast(apiErrorMessage(e, t, 'sc.actionFailed'), 'error'),
  })

  const allApprovals = useMemo(() => unwrapRows(query.data).filter((a: any) => !typeFilter || a.type === typeFilter), [query.data, typeFilter])
  const pagedApprovals = allApprovals.slice(page * size, (page + 1) * size)

  const openAction = (row: any, type: 'submit' | 'opsPass' | 'opsReject' | 'finPass' | 'finReject') => {
    setActionModal({ open: true, type, row })
    setComment('')
    setModalError(null)
  }

  const handleAction = () => {
    if (!actionModal?.row) return
    const { row, type } = actionModal
    if (type.endsWith('Reject') && !comment.trim()) {
      setModalError(t('sc.rejectReasonRequired', { defaultValue: 'A rejection reason is required.' }))
      return
    }
    setModalError(null)
    if (type === 'submit') submitMut.mutate({ id: row.id, comment: comment.trim() || undefined })
    else if (type === 'opsPass') reviewMut.mutate({ id: row.id, action: 'pass', comment: comment.trim() || undefined })
    else if (type === 'opsReject') reviewMut.mutate({ id: row.id, action: 'reject', comment: comment.trim() })
    else if (type === 'finPass') reviewMut.mutate({ id: row.id, action: 'pass', comment: comment.trim() || undefined })
    else if (type === 'finReject') reviewMut.mutate({ id: row.id, action: 'reject', comment: comment.trim() })
  }

  const statusTone = (status: string): 'success' | 'danger' | 'warning' | 'info' | 'default' => {
    switch (status) {
      case 'APPROVED': return 'success'
      case 'REJECTED': return 'danger'
      case 'FIN_REVIEW': return 'info'
      case 'OPS_REVIEW': return 'warning'
      default: return 'default'
    }
  }
  const statusLabel = (status: string) => {
    switch (status) {
      case 'PENDING': return t('sc.statusPending')
      case 'OPS_REVIEW': return t('sc.statusOpsReview')
      case 'FIN_REVIEW': return t('sc.statusFinReview')
      case 'APPROVED': return t('sc.statusApproved')
      case 'REJECTED': return t('sc.statusRejected')
      default: return status
    }
  }

  const renderActions = (row: any) => {
    const buttons: React.ReactNode[] = []
    if (row.status === 'PENDING' && canHandle) {
      buttons.push(<Button key="submit" size="sm" variant="secondary" onClick={() => openAction(row, 'submit')} disabled={submitMut.isPending}><Send className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.submitReview')}</Button>)
    }
    if (row.status === 'OPS_REVIEW' && isOpsLead && canHandle) {
      buttons.push(
        <Button key="opsPass" size="sm" variant="secondary" onClick={() => openAction(row, 'opsPass')} disabled={reviewMut.isPending}><CheckCircle className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.opsPass')}</Button>,
        <Button key="opsReject" size="sm" variant="ghost" className="text-status-error" onClick={() => openAction(row, 'opsReject')} disabled={reviewMut.isPending}><XCircle className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.opsReject')}</Button>,
      )
    }
    if (row.status === 'FIN_REVIEW' && isFin && canHandle) {
      buttons.push(
        <Button key="finPass" size="sm" variant="secondary" onClick={() => openAction(row, 'finPass')} disabled={reviewMut.isPending}><CheckCircle className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.finPass')}</Button>,
        <Button key="finReject" size="sm" variant="ghost" className="text-status-error" onClick={() => openAction(row, 'finReject')} disabled={reviewMut.isPending}><XCircle className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.finReject')}</Button>,
      )
    }
    buttons.push(
      <Button key="history" size="sm" variant="ghost" onClick={() => historyMut.mutate(row.id)} disabled={historyMut.isPending}><History className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.history')}</Button>,
    )
    return <div className="flex items-center gap-2 flex-wrap">{buttons}</div>
  }

  const columns = [
    { title: t('sc.approvalNo'), dataIndex: 'approvalNo', key: 'approvalNo', render: (v: string) => <span className="font-mono text-xs">{v || '—'}</span> },
    { title: t('sc.type'), dataIndex: 'type', key: 'type', render: (v: string) => <Tag>{v || '—'}</Tag> },
    { title: t('sc.target'), dataIndex: 'targetNo', key: 'targetNo' },
    { title: t('sc.requester'), dataIndex: 'requester', key: 'requester' },
    { title: t('sc.approver'), dataIndex: 'approver', key: 'approver', render: (v: string) => v || '—' },
    { title: t('sc.status'), dataIndex: 'status', key: 'status', render: (s: string) => <StatusInline tone={statusTone(s)} label={statusLabel(s)} /> },
    { title: t('sc.requestedAt'), dataIndex: 'requestedAt', key: 'requestedAt', render: (v: string) => formatDateTime(v) },
    { title: t('sc.comment'), dataIndex: 'comment', key: 'comment', render: (v: string) => <span className="text-xs text-surface-muted break-words">{v || '—'}</span> },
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

  const exportApprovals = async () => {
    try {
      const res = await approvalApi.list({ page: 0, size: 1000, status: statusFilter || undefined })
      const rows = unwrapRows(res).filter((a: any) => !typeFilter || a.type === typeFilter)
      downloadCSV('approvals.csv', rows, [
        { key: 'approvalNo', label: t('sc.approvalNo') },
        { key: 'status', label: t('sc.status') },
        { key: 'type', label: t('sc.type') },
        { key: 'requester', label: t('sc.requester') },
        { key: 'requestedAt', label: t('sc.requestedAt') },
      ])
    } catch (e: any) {
      showToast(apiErrorMessage(e, t, 'sc.actionFailed'), 'error')
    }
  }

  return (
    <>
      <Card
        title={t('sc.approvalMgmtTitle')}
        bodyClassName="p-0"
        extra={
          <div className="flex flex-wrap items-center gap-2">
            <NativeSelect aria-label={t('sc.type')} value={typeFilter} onChange={(e) => { setTypeFilter(e.target.value); setPage(0) }} className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-[13px] text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
              <option value="">{t('sc.allTypes')}</option>
              <option value="ORDER_INTERCEPT">{t('sc.orderIntercept')}</option>
              <option value="CONFIG_CHANGE">{t('sc.configChange')}</option>
            </NativeSelect>
            <NativeSelect aria-label={t('sc.status')} value={statusFilter} onChange={(e) => { setStatusFilter(e.target.value); setPage(0) }} className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-[13px] text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
              <option value="">{t('common.all')}</option>
              {['PENDING', 'OPS_REVIEW', 'FIN_REVIEW', 'APPROVED', 'REJECTED'].map((s) => <option key={s} value={s}>{statusLabel(s)}</option>)}
            </NativeSelect>
            {canExport && <Button size="sm" variant="secondary" onClick={() => void exportApprovals()}><Download className="w-3.5 h-3.5" aria-hidden="true" />{t('common.export')}</Button>}
          </div>
        }
      >
        {query.isLoading ? (
          <PageState state="loading" compact />
        ) : query.isError ? (
          <EmptyState variant="error" description={apiErrorMessage(query.error, t, 'sc.loadFailed')} onRetry={() => void query.refetch()} />
        ) : (
          <DataTable
            embedded
            columns={columns}
            dataSource={pagedApprovals}
            rowKey="id"
            loading={query.isFetching}
            empty={<EmptyState variant="empty" compact />}
            pagination={{ current: page + 1, pageSize: size, total: allApprovals.length, onChange: (p) => setPage(p - 1) }}
          />
        )}
      </Card>

      <Modal
        open={Boolean(actionModal?.open)}
        title={actionModalTitle()}
        onClose={() => { setActionModal(null); setComment(''); setModalError(null) }}
        busy={submitMut.isPending || reviewMut.isPending}
        footer={
          <>
            <Button size="sm" variant="secondary" disabled={submitMut.isPending || reviewMut.isPending} onClick={() => { setActionModal(null); setComment(''); setModalError(null) }}>{t('common.cancel')}</Button>
            <Button size="sm" loading={submitMut.isPending || reviewMut.isPending} onClick={handleAction}>{t('common.submit')}</Button>
          </>
        }
      >
        <div className="space-y-3">
          {actionModal && (
            <div className="rounded-md bg-surface-subtle px-3 py-2 text-xs text-surface-secondary">
              {t('sc.approvalSoDHint', { defaultValue: 'Reviews are recorded with the current user and must satisfy separation of duties; the requester cannot review their own request.' })}
            </div>
          )}
          <TextArea
            label={t('sc.comment')}
            value={comment}
            onChange={(e) => { setComment(e.target.value); if (modalError) setModalError(null) }}
            placeholder={t('sc.commentPlaceholder')}
            rows={4}
            error={modalError || undefined}
          />
        </div>
      </Modal>

      <Modal
        open={Boolean(historyModal?.open)}
        title={`${t('sc.approvalHistory')} - #${historyModal?.row?.approvalNo || ''}`}
        onClose={() => setHistoryModal(null)}
        footer={<Button size="sm" variant="secondary" onClick={() => setHistoryModal(null)}>{t('common.close')}</Button>}
      >
        <div className="space-y-4 max-h-[480px] overflow-y-auto pr-2">
          {(historyModal?.history?.length || 0) === 0 ? (
            <EmptyState variant="empty" compact description={t('sc.noHistory')} />
          ) : (
            <ApprovalChainViewer
              chainId={historyModal?.row?.approvalNo || String(historyModal?.row?.id || '')}
              steps={(historyModal?.history || []).map((h: any, index: number): ApprovalStep => {
                const rejected = String(h.toStatus || '').toUpperCase() === 'REJECTED'
                return {
                  id: String(h.id ?? `${h.fromStatus}-${h.toStatus}-${index}`),
                  role: `${statusLabel(h.fromStatus)} → ${statusLabel(h.toStatus)}`,
                  actor: h.operator ? `${h.operator}${h.operatorRole ? ` (${h.operatorRole})` : ''}` : undefined,
                  status: rejected ? 'rejected' : 'approved',
                  timestamp: h.createdAt ? formatDateTime(h.createdAt) : undefined,
                  rejectionReason: rejected ? (h.comment || undefined) : undefined,
                  note: !rejected ? (h.comment || undefined) : undefined,
                }
              })}
              currentStepIndex={Math.max(0, (historyModal?.history?.length || 1) - 1)}
            />
          )}
        </div>
      </Modal>
    </>
  )
}

function PermissionTab() {
  const { t } = useTranslation()
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(0)
  const [size] = useState(20)
  const [selectedRole, setSelectedRole] = useState<any | null>(null)
  const [rolePerms, setRolePerms] = useState<any[]>([])
  const [permsLoading, setPermsLoading] = useState(false)
  const [permsError, setPermsError] = useState<string | null>(null)

  const rolesQuery = useQuery({
    queryKey: ['roles', 'all'],
    queryFn: () => roleApi.list({ page: 0, size: 200 }),
  })
  const permissionsQuery = useQuery({
    queryKey: ['permissions', 'all'],
    queryFn: () => permissionApi.list(undefined, { page: 0, size: 300 }),
  })

  const allRoles = unwrapRows(rolesQuery.data).filter((r: any) => {
    const q = search.trim().toLowerCase()
    return !q || [r.roleCode, r.roleName, r.description].some((v) => String(v || '').toLowerCase().includes(q))
  })
  const pagedRoles = allRoles.slice(page * size, (page + 1) * size)
  const allPermissions = unwrapRows(permissionsQuery.data)

  const openRole = async (role: any) => {
    setSelectedRole(role)
    setPermsError(null)
    setPermsLoading(true)
    try {
      const codes: string[] = Array.isArray(role.permissions) ? role.permissions : []
      if (codes.length > 0) {
        setRolePerms(codes.map((code) => {
          const perm = allPermissions.find((p: any) => (p.permCode || p.code) === code)
          return { permCode: code, permName: perm?.permName || perm?.name || code }
        }))
      } else if (role.id) {
        const res = await roleApi.getPermissions(role.id, { page: 0, size: 500 })
        const ids = unwrapRows(res)
        setRolePerms(ids.map((id: any) => {
          const perm = allPermissions.find((p: any) => p.id === id)
          return { permCode: perm?.permCode || String(id), permName: perm?.permName || perm?.name || String(id) }
        }))
      } else {
        setRolePerms([])
      }
    } catch (e: any) {
      setPermsError(apiErrorMessage(e, t, 'sc.loadFailed'))
    } finally {
      setPermsLoading(false)
    }
  }

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id', render: (v: any) => v ?? '—' },
    { title: t('sc.roleCode'), dataIndex: 'roleCode', key: 'roleCode', render: (v: string) => <Tag>{v || '—'}</Tag> },
    { title: t('sc.roleName'), dataIndex: 'roleName', key: 'roleName', render: (v: string) => v || '—' },
    { title: t('sc.permissions'), dataIndex: 'permissions', key: 'permissions', render: (v: any) => <span className="text-xs text-surface-secondary break-all">{Array.isArray(v) ? v.join(', ') : (v || '—')}</span> },
    { title: t('common.description'), dataIndex: 'description', key: 'description', render: (v: string) => v || '—' },
    {
      title: t('sc.actions'), key: 'actions',
      render: (_: any, row: any) => (
        <Button size="sm" variant="secondary" onClick={() => void openRole(row)}><Lock className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.viewPermissions', { defaultValue: 'View permissions' })}</Button>
      ),
    },
  ]

  const rolePermCodes = new Set(rolePerms.map((p: any) => p.permCode || p.code || String(p)))

  return (
    <>
      <div role="status" className="mb-4 rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info">
        {t('sc.permissionsReadOnlyNotice', { defaultValue: 'Permissions are derived from the backend Role definitions and are read-only here. Changing database rows does not grant permissions; use a controlled deployment/role change process.' })}
      </div>
      <Card title={t('sc.permissionMgmtTitle')} bodyClassName="p-0">
        <div className="border-b border-surface-border px-5 py-4">
          <div className="relative max-w-sm">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
            <input
              type="search"
              aria-label={t('common.search')}
              value={search}
              onChange={(e) => { setSearch(e.target.value); setPage(0) }}
              placeholder={t('sc.searchRoles', { defaultValue: 'Search roles...' })}
              className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card py-2 pl-9 pr-3 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
            />
          </div>
        </div>
        {rolesQuery.isLoading ? (
          <PageState state="loading" compact />
        ) : rolesQuery.isError ? (
          <EmptyState variant="error" description={apiErrorMessage(rolesQuery.error, t, 'sc.loadFailed')} onRetry={() => void rolesQuery.refetch()} />
        ) : (
          <DataTable
            embedded
            columns={columns}
            dataSource={pagedRoles}
            rowKey={(row: any) => row.id ?? row.roleCode}
            loading={rolesQuery.isFetching}
            empty={<EmptyState variant="empty" compact />}
            pagination={{ current: page + 1, pageSize: size, total: allRoles.length, onChange: (p) => setPage(p - 1) }}
          />
        )}
      </Card>

      <Drawer open={Boolean(selectedRole)} onClose={() => setSelectedRole(null)} title={`${t('sc.permissions')} - ${selectedRole?.roleCode || ''}`} width={560}>
        {permsLoading ? (
          <PageState state="loading" compact />
        ) : permsError ? (
          <EmptyState variant="error" description={permsError} onRetry={() => selectedRole && void openRole(selectedRole)} />
        ) : (
          <div className="space-y-4">
            <div className="rounded-md bg-surface-subtle p-3 text-xs text-surface-secondary">
              {selectedRole?.roleName || selectedRole?.roleCode}
              {selectedRole?.description ? ` · ${selectedRole.description}` : ''}
            </div>
            {rolePerms.length > 0 ? (
              <div className="space-y-1.5">
                {rolePerms.map((p: any, idx: number) => (
                  <div key={`${p.permCode || p.code || idx}`} className="flex items-center gap-2 rounded-md border border-surface-border px-3 py-2 text-sm">
                    <CheckCircle className="w-4 h-4 text-status-success" aria-hidden="true" />
                    <span className="font-mono text-xs break-all">{p.permCode || p.code || String(p)}</span>
                    {p.permName || p.name ? <span className="text-xs text-surface-muted ml-auto">{p.permName || p.name}</span> : null}
                  </div>
                ))}
              </div>
            ) : (
              <div className="space-y-1.5">
                <p className="text-xs text-surface-muted">{t('sc.rolePermissionsFromDefinitions', { defaultValue: 'Authoritative permissions for this role:' })}</p>
                {Array.from(new Set(allPermissions.map((p: any) => p.permCode || p.code).filter(Boolean))).slice(0, 200).map((code: any) => (
                  <div key={code} className="flex items-center gap-2 rounded-md border border-surface-border px-3 py-2 text-sm">
                    <span className="font-mono text-xs">{code}</span>
                    {rolePermCodes.has(code) && <CheckCircle className="w-4 h-4 text-status-success ml-auto" aria-hidden="true" />}
                  </div>
                ))}
                {allPermissions.length === 0 && <EmptyState variant="empty" compact description={t('sc.noPermissionsDefined', { defaultValue: 'No permissions returned by the backend.' })} />}
              </div>
            )}
          </div>
        )}
      </Drawer>
    </>
  )
}

export default function SCPage() {
  const { t } = useTranslation()
  const location = useLocation()
  const { state } = useConsole()
  const activeTab = location.pathname.split('/').pop() || 'services'
  const isGroup = state.currentWorkspace?.type === 'group'

  if (activeTab === 'configmgmt' || activeTab === 'flags' || activeTab === 'configs') {
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.configMgmt')} subtitle={t('sc.configReadOnlySubtitle', { defaultValue: 'Read-only governed configuration definitions and effective values.' })} />
        <ConfigManagementTab />
      </div>
    )
  }
  if (activeTab === 'compliance') {
    if (!isGroup) return <Navigate to="/sc/approvals" replace />
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.complianceRules')} subtitle={t('sc.complianceSubtitle', { defaultValue: 'Read-only compliance rule catalog.' })} />
        <ComplianceTab />
      </div>
    )
  }
  if (activeTab === 'referentials') {
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.referentialMgmt')} subtitle={t('sc.referentialSubtitle', { defaultValue: 'External master data is read-only.' })} />
        <ReferentialTab />
      </div>
    )
  }
  if (activeTab === 'audit') {
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.auditLogs')} subtitle={t('sc.auditSubtitle', { defaultValue: 'Redacted audit trail with filters, export and detail snapshots.' })} />
        <AuditLogTab />
      </div>
    )
  }
  if (activeTab === 'approvals') {
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.approvalMgmt')} subtitle={t('sc.approvalsSubtitle', { defaultValue: 'Independent review queue with separation of duties.' })} />
        <ApprovalTab />
      </div>
    )
  }
  if (activeTab === 'permissions') {
    if (!isGroup) return <Navigate to="/sc/approvals" replace />
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.permissionMgmt')} subtitle={t('sc.permissionsSubtitle', { defaultValue: 'Read-only view of authoritative role permissions.' })} />
        <PermissionTab />
      </div>
    )
  }
  if (activeTab === 'services') {
    return (
      <div className="space-y-6">
        <PageHeader
          eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.serviceRegistry')}
          subtitle={t('sc.servicesSubtitle', { defaultValue: 'Service registry, dependencies, topology and dependency registry YAML for the Group workspace.' })}
        />
        <ServiceRegistryTab />
      </div>
    )
  }
  return <Navigate to={isGroup ? '/sc/services' : '/sc/approvals'} replace />
}
