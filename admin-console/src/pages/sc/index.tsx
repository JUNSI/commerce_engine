import NativeSelect from '@/components/ui/NativeSelect'
import ApprovalChainViewer, { type ApprovalStep } from '@/components/ApprovalChainViewer'
import { Fragment, useEffect, useMemo, useState } from 'react'
import { Link, Navigate, useLocation } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  CheckCircle,
  Download,
  History,
  Lock,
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
import { downloadCSVText } from '@/utils/export'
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
import Select from '@/components/ui/Select'
import Input from '@/components/ui/Input'
import ServiceRegistryTab from './ServiceRegistryTab'
import RuntimeFeatureFlagsCard from './RuntimeFeatureFlagsCard'
import { useDebouncedValue } from './service-registry/useDebouncedValue'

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

function formatMaybeDate(value: any): string {
  if (!value) return '—'
  return formatDateTime(value)
}

function ConfigManagementTab() {
  const { t } = useTranslation()
  const { state } = useConsole()
  const roles = useRoles()
  const isGroup = state.currentWorkspace?.type === 'group'
  const canViewPolicy = hasPermission(roles, 'dc:dashboard:view')
  const workspace = state.currentWorkspace
  const tenantId = workspace?.tenantId || ''
  const maisonId = workspace?.maisonId || workspace?.tenantId || ''

  const [defSearch, setDefSearch] = useState('')
  const [defPage, setDefPage] = useState(0)
  const [defSize, setDefSize] = useState(10)
  const [channelType, setChannelType] = useState('web')
  const [channelInstance, setChannelInstance] = useState('')
  const [boutiqueCode, setBoutiqueCode] = useState('')
  const [effectiveSearch, setEffectiveSearch] = useState('')
  const [effectivePage, setEffectivePage] = useState(0)
  const [effectiveSize, setEffectiveSize] = useState(10)

  const scopeParams = isGroup
    ? { tenantId, maisonId }
    : {
        tenantId,
        maisonId,
        channelType: channelType || undefined,
        channelInstance: channelInstance.trim() || undefined,
        boutiqueCode: boutiqueCode.trim() || undefined,
      }

  const definitionsQuery = useQuery({
    queryKey: ['config-definitions'],
    queryFn: () => configApi.definitions(),
  })
  const effectiveQuery = useQuery({
    queryKey: ['sc-config-effective', workspace?.id, scopeParams],
    queryFn: () => configApi.detailed(scopeParams),
    enabled: Boolean(workspace),
  })

  const allDefinitions = Array.isArray(definitionsQuery.data) ? definitionsQuery.data : []
  const definitions = useMemo(() => {
    const q = defSearch.trim().toLowerCase()
    if (!q) return allDefinitions
    return allDefinitions.filter((row: any) =>
      [row.key, row.description, row.ownerLevel, row.type, row.allowedValues, row.defaultValue]
        .some((value) => String(value || '').toLowerCase().includes(q)),
    )
  }, [allDefinitions, defSearch])
  const pagedDefinitions = definitions.slice(defPage * defSize, (defPage + 1) * defSize)

  const allEffectiveItems = Array.isArray(effectiveQuery.data) ? effectiveQuery.data : []
  const effectiveItems = useMemo(() => {
    const q = effectiveSearch.trim().toLowerCase()
    if (!q) return allEffectiveItems
    return allEffectiveItems.filter((row: any) =>
      [row.key, row.value, row.scope, row.source, row.status]
        .some((value) => String(value || '').toLowerCase().includes(q)),
    )
  }, [allEffectiveItems, effectiveSearch])
  const pagedEffective = effectiveItems.slice(
    effectivePage * effectiveSize,
    (effectivePage + 1) * effectiveSize,
  )

  useEffect(() => {
    setDefPage(0)
  }, [defSearch, defSize])
  useEffect(() => {
    setEffectivePage(0)
  }, [effectiveSearch, effectiveSize, channelType, channelInstance, boutiqueCode])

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
      title: t('sc.configSource', { defaultValue: 'Source' }),
      dataIndex: 'source',
      key: 'source',
      render: (v: string, row: any) => {
        const source = v || row?.scope || '—'
        return (
          <span className="inline-flex flex-wrap items-center gap-1.5 text-xs text-surface-secondary">
            <Tag>{source}</Tag>
            {row?.inherited && <Tag tone="navy">{t('workspace.inherited')}</Tag>}
          </span>
        )
      },
    },
    {
      title: t('workspace.configStatus'),
      dataIndex: 'status',
      key: 'status',
      render: (v: string, row: any) => {
        const status = row?.resolution || v || (row?.locked ? 'LOCKED' : 'SET')
        const tone = status === 'LOCKED' ? 'warning' : status === 'EXTERNAL_READONLY' || status === 'INHERITED' ? 'info' : status === 'MISSING' || status === 'DISABLED' ? 'default' : 'success'
        return <StatusInline tone={tone} label={t(`workspace.configStatuses.${status}`, { defaultValue: status })} />
      },
    },
    { title: t('workspace.configVersion'), dataIndex: 'version', key: 'version', render: (v: any) => v !== null && v !== undefined ? `v${v}` : '—' },
    { title: t('sc.updatedAt', { defaultValue: 'Updated at' }), dataIndex: 'updatedAt', key: 'updatedAt', render: (v: any) => <span className="text-xs text-surface-muted whitespace-nowrap">{formatMaybeDate(v)}</span> },
  ]

  return (
    <div className="space-y-4">
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info">
        {t('sc.governedConfigNotice', { defaultValue: 'Configuration is read-only here. Use Business Policies / Policy Release for governed draft → validate → independent approval → prepare → activate → rollback workflows; external master data is always read-only.' })}
        <div className="flex flex-wrap gap-3 mt-2">
          {isGroup ? (
            canViewPolicy && <Link to="/capabilities" className="underline font-medium">{t('menu.platformCapabilities')}</Link>
          ) : (
            <>
              {canViewPolicy && <Link to="/workspace" className="underline font-medium">{t('workspace.effectiveConfig')}</Link>}
              {canViewPolicy && <Link to="/policy" className="underline font-medium">{t('policy.title')}</Link>}
            </>
          )}
        </div>
      </div>

      {!isGroup && (
        <Card title={t('sc.configScopeTitle', { defaultValue: 'Resolution scope' })}>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <Select
              label={t('workspace.channel')}
              value={channelType}
              onChange={setChannelType}
              options={[
                { value: 'web', label: t('sc.channelWeb', { defaultValue: 'Web' }) },
                { value: 'crc', label: t('sc.channelCrc', { defaultValue: 'CRC' }) },
                { value: 'retail', label: t('sc.channelRetail', { defaultValue: 'Retail' }) },
              ]}
            />
            <Input
              label={t('sc.channelInstance', { defaultValue: 'Channel instance' })}
              value={channelInstance}
              onChange={(event) => setChannelInstance(event.target.value)}
              placeholder={t('sc.channelInstancePlaceholder', { defaultValue: 'Optional, e.g. web-cn' })}
            />
            <Input
              label={t('sc.boutiqueCode', { defaultValue: 'Boutique code' })}
              value={boutiqueCode}
              onChange={(event) => setBoutiqueCode(event.target.value)}
              placeholder={t('sc.boutiqueCodePlaceholder', { defaultValue: 'Optional, e.g. SH001' })}
            />
          </div>
          <p className="mt-2 text-xs text-surface-muted">
            {t('sc.configScopeHint', { defaultValue: 'Effective values resolve Boutique → Channel → Maison → Group. Change scope to inspect the real inherited or locked value.' })}
          </p>
        </Card>
      )}

      <Card
        title={t('sc.configDefinitionsTitle', { defaultValue: 'Authoritative configuration definitions' })}
        bodyClassName="p-0"
        extra={(
          <div className="relative w-full sm:w-64">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
            <Input
              type="search"
              aria-label={t('sc.searchDefinitions', { defaultValue: 'Search definitions' })}
              value={defSearch}
              onChange={(event) => setDefSearch(event.target.value)}
              placeholder={t('sc.searchDefinitions', { defaultValue: 'Search definitions' })}
              className="pl-9"
            />
          </div>
        )}
      >
        {definitionsQuery.isLoading ? (
          <PageState state="loading" compact />
        ) : definitionsQuery.isError ? (
          <EmptyState variant="error" description={apiErrorMessage(definitionsQuery.error, t, 'sc.loadFailed')} onRetry={() => void definitionsQuery.refetch()} />
        ) : definitions.length === 0 ? (
          <EmptyState variant="empty" compact />
        ) : (
          <DataTable
            embedded
            columns={definitionColumns}
            dataSource={pagedDefinitions}
            rowKey="key"
            loading={definitionsQuery.isFetching}
            empty={<EmptyState variant="empty" compact />}
            pagination={{
              current: defPage + 1,
              pageSize: defSize,
              total: definitions.length,
              onChange: (nextPage) => setDefPage(nextPage - 1),
              onPageSizeChange: (nextSize) => setDefSize(nextSize),
            }}
          />
        )}
      </Card>

      <Card
        title={t('sc.effectiveConfigTitle', { defaultValue: 'Effective configuration (read-only)' })}
        bodyClassName="p-0"
        extra={(
          <div className="relative w-full sm:w-64">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
            <Input
              type="search"
              aria-label={t('sc.searchEffective', { defaultValue: 'Search effective config' })}
              value={effectiveSearch}
              onChange={(event) => setEffectiveSearch(event.target.value)}
              placeholder={t('sc.searchEffective', { defaultValue: 'Search effective config' })}
              className="pl-9"
            />
          </div>
        )}
      >
        {effectiveQuery.isLoading ? (
          <PageState state="loading" compact />
        ) : effectiveQuery.isError ? (
          <EmptyState variant="error" description={apiErrorMessage(effectiveQuery.error, t, 'workspace.configLoadFailed')} onRetry={() => void effectiveQuery.refetch()} />
        ) : effectiveItems.length === 0 ? (
          <EmptyState variant="empty" compact />
        ) : (
          <DataTable
            embedded
            columns={effectiveColumns}
            dataSource={pagedEffective}
            rowKey="key"
            loading={effectiveQuery.isFetching}
            caption={t('workspace.effectiveConfig')}
            pagination={{
              current: effectivePage + 1,
              pageSize: effectiveSize,
              total: effectiveItems.length,
              onChange: (nextPage) => setEffectivePage(nextPage - 1),
              onPageSizeChange: (nextSize) => setEffectiveSize(nextSize),
            }}
          />
        )}
      </Card>

      <RuntimeFeatureFlagsCard isGroup={isGroup} />
    </div>
  )
}

function ComplianceTab() {
  const { t } = useTranslation()
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const [searchInput, setSearchInput] = useState('')
  const search = useDebouncedValue(searchInput, 300).trim()
  const [activeFilter, setActiveFilter] = useState('')
  const [selected, setSelected] = useState<any | null>(null)

  useEffect(() => {
    setPage(0)
  }, [search, activeFilter, size])

  const query = useQuery({
    queryKey: ['complianceRules', page, size, search, activeFilter],
    queryFn: () => complianceRuleApi.list({
      page,
      size,
      search: search || undefined,
      active: activeFilter === '' ? undefined : activeFilter === 'true',
    }),
  })
  const rows = unwrapRows(query.data)
  const total = unwrapTotal(query.data)

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('sc.ruleType'), dataIndex: 'ruleType', key: 'ruleType', render: (v: string) => <Tag>{v || '—'}</Tag> },
    { title: t('sc.name'), dataIndex: 'name', key: 'name' },
    { title: t('sc.condition'), dataIndex: 'conditionExpr', key: 'conditionExpr', render: (v: string) => <span className="font-mono text-xs break-all">{v || '—'}</span> },
    { title: t('sc.action'), dataIndex: 'action', key: 'action', render: (v: string) => <Tag>{v || '—'}</Tag> },
    {
      title: t('sc.active'), dataIndex: 'active', key: 'active',
      render: (v: boolean) => <StatusInline tone={v ? 'success' : 'default'} label={v ? t('common.yes') : t('common.no')} />,
    },
    {
      title: t('sc.grayScale'), dataIndex: 'grayScale', key: 'grayScale',
      render: (v: boolean) => <StatusInline tone={v ? 'warning' : 'default'} label={v ? t('common.yes') : t('common.no')} />,
    },
    {
      title: t('sc.updatedAt', { defaultValue: 'Updated at' }),
      dataIndex: 'updatedAt',
      key: 'updatedAt',
      render: (v: string) => <span className="text-xs text-surface-muted whitespace-nowrap">{formatMaybeDate(v)}</span>,
    },
    {
      title: t('sc.detail'), key: 'detail',
      render: (_: any, row: any) => (
        <Button size="sm" variant="secondary" onClick={() => setSelected(row)}>{t('common.view')}</Button>
      ),
    },
  ]

  return (
    <div className="space-y-4">
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info">
        {t('sc.complianceReadOnlyNotice', { defaultValue: 'Compliance rules are read-only in this view. Policy and compliance changes must go through the governed draft → validate → independent approval → release workflow.' })}
      </div>
      <Card title={t('sc.complianceRulesTitle')} bodyClassName="p-0">
        <div className="flex flex-col gap-3 border-b border-surface-border px-5 py-4 sm:flex-row sm:items-end">
          <div className="relative w-full sm:max-w-sm">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
            <Input
              type="search"
              aria-label={t('common.search')}
              value={searchInput}
              onChange={(e) => setSearchInput(e.target.value)}
              placeholder={t('sc.searchRules', { defaultValue: 'Search rules...' })}
              className="pl-9"
            />
          </div>
          <div className="w-full sm:w-40">
            <Select
              aria-label={t('sc.active')}
              value={activeFilter}
              onChange={setActiveFilter}
              options={[
                { value: '', label: t('common.all') },
                { value: 'true', label: t('sc.activeOnly', { defaultValue: 'Active only' }) },
                { value: 'false', label: t('sc.inactiveOnly', { defaultValue: 'Inactive only' }) },
              ]}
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
              total,
              onChange: (p) => setPage(p - 1),
              onPageSizeChange: (nextSize) => { setSize(nextSize); setPage(0) },
            }}
          />
        )}
      </Card>
      <Drawer
        open={Boolean(selected)}
        onClose={() => setSelected(null)}
        title={t('sc.complianceDetailTitle', { defaultValue: 'Compliance rule detail' })}
        width={560}
        footer={<Button size="sm" variant="secondary" onClick={() => setSelected(null)}>{t('common.close')}</Button>}
      >
        {selected && (
          <dl className="grid grid-cols-1 gap-3 text-xs">
            <div><dt className="text-surface-muted">{t('oc.id')}</dt><dd className="mt-0.5 font-mono">{selected.id ?? '—'}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.ruleType')}</dt><dd className="mt-0.5">{selected.ruleType || '—'}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.name')}</dt><dd className="mt-0.5">{selected.name || '—'}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.condition')}</dt><dd className="mt-0.5 font-mono break-all">{selected.conditionExpr || '—'}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.action')}</dt><dd className="mt-0.5">{selected.action || '—'}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.createdAt', { defaultValue: 'Created at' })}</dt><dd className="mt-0.5">{formatMaybeDate(selected.createdAt)}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.updatedAt', { defaultValue: 'Updated at' })}</dt><dd className="mt-0.5">{formatMaybeDate(selected.updatedAt)}</dd></div>
            <div className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-status-info">
              {t('sc.complianceSourceNote', { defaultValue: 'Source: compliance-service read-only projection. Changes are rejected in this view.' })}
            </div>
          </dl>
        )}
      </Drawer>
    </div>
  )
}

function ReferentialTab() {
  const { t } = useTranslation()
  const [category, setCategory] = useState('')
  const [searchInput, setSearchInput] = useState('')
  const search = useDebouncedValue(searchInput, 300).trim()
  const [activeFilter, setActiveFilter] = useState('')
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const [selected, setSelected] = useState<any | null>(null)

  useEffect(() => {
    setPage(0)
  }, [category, search, activeFilter, size])

  const query = useQuery({
    queryKey: ['referentials', category, search, activeFilter, page, size],
    queryFn: () => referentialApi.list({
      category: category || undefined,
      search: search || undefined,
      active: activeFilter === '' ? undefined : activeFilter === 'true',
      page,
      size,
    }),
  })
  const categoriesQuery = useQuery({
    queryKey: ['referential-categories'],
    queryFn: () => referentialApi.categories(),
    retry: false,
  })
  const rows = unwrapRows(query.data)
  const categories = Array.isArray(categoriesQuery.data) ? categoriesQuery.data : []
  const categoryOptions = useMemo(() => {
    const merged = new Set<string>(categories)
    rows.forEach((row: any) => { if (row?.category) merged.add(String(row.category)) })
    return Array.from(merged).sort()
  }, [categories, rows])

  const columns = [
    { title: t('oc.id'), dataIndex: 'id', key: 'id' },
    { title: t('sc.category'), dataIndex: 'category', key: 'category', render: (v: string) => <Tag>{v || '—'}</Tag> },
    { title: t('sc.code'), dataIndex: 'code', key: 'code', render: (v: string, row: any) => (
      <button type="button" className="font-mono text-xs text-status-info hover:underline" onClick={() => setSelected(row)}>{v || '—'}</button>
    ) },
    { title: t('sc.value'), dataIndex: 'value', key: 'value' },
    { title: t('sc.locale'), dataIndex: 'locale', key: 'locale' },
    { title: t('sc.sort'), dataIndex: 'sortOrder', key: 'sortOrder' },
    { title: t('sc.active'), dataIndex: 'active', key: 'active', render: (v: boolean) => <StatusInline tone={v ? 'success' : 'default'} label={v ? t('common.yes') : t('common.no')} /> },
    { title: t('sc.updatedAt', { defaultValue: 'Updated at' }), dataIndex: 'updatedAt', key: 'updatedAt', render: (v: string) => <span className="text-xs text-surface-muted whitespace-nowrap">{formatMaybeDate(v)}</span> },
  ]

  return (
    <div className="space-y-4">
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info">
        {t('sc.referentialReadOnlyNotice', { defaultValue: 'External master data and referential tables are read-only in CE; edits are rejected server-side.' })}
      </div>
      <Card title={t('sc.referentialDataTitle')} bodyClassName="p-0">
        <div className="flex flex-col gap-3 border-b border-surface-border px-5 py-4 sm:flex-row sm:items-end">
          <div className="relative w-full sm:max-w-sm">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
            <Input
              type="search"
              aria-label={t('common.search')}
              value={searchInput}
              onChange={(e) => setSearchInput(e.target.value)}
              placeholder={t('sc.searchReferentials', { defaultValue: 'Search code, value or locale...' })}
              className="pl-9"
            />
          </div>
          <div className="w-full sm:w-48">
            <NativeSelect
              aria-label={t('sc.category')}
              value={category}
              onChange={(e) => setCategory(e.target.value)}
              className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
            >
              <option value="">{t('common.all')}</option>
              {categoryOptions.map((cat) => (
                <option key={cat} value={cat}>{cat}</option>
              ))}
            </NativeSelect>
          </div>
          <div className="w-full sm:w-40">
            <Select
              aria-label={t('sc.active')}
              value={activeFilter}
              onChange={setActiveFilter}
              options={[
                { value: '', label: t('common.all') },
                { value: 'true', label: t('sc.activeOnly', { defaultValue: 'Active only' }) },
                { value: 'false', label: t('sc.inactiveOnly', { defaultValue: 'Inactive only' }) },
              ]}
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
              onPageSizeChange: (nextSize) => { setSize(nextSize); setPage(0) },
            }}
          />
        )}
      </Card>
      <Drawer
        open={Boolean(selected)}
        onClose={() => setSelected(null)}
        title={t('sc.referentialDetailTitle', { defaultValue: 'Referential entry detail' })}
        width={520}
        footer={<Button size="sm" variant="secondary" onClick={() => setSelected(null)}>{t('common.close')}</Button>}
      >
        {selected && (
          <dl className="grid grid-cols-1 gap-3 text-xs">
            <div><dt className="text-surface-muted">{t('sc.category')}</dt><dd className="mt-0.5">{selected.category || '—'}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.code')}</dt><dd className="mt-0.5 font-mono">{selected.code || '—'}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.value')}</dt><dd className="mt-0.5">{selected.value || '—'}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.locale')}</dt><dd className="mt-0.5">{selected.locale || '—'}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.sort')}</dt><dd className="mt-0.5">{selected.sortOrder ?? '—'}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.createdAt', { defaultValue: 'Created at' })}</dt><dd className="mt-0.5">{formatMaybeDate(selected.createdAt)}</dd></div>
            <div><dt className="text-surface-muted">{t('sc.updatedAt', { defaultValue: 'Updated at' })}</dt><dd className="mt-0.5">{formatMaybeDate(selected.updatedAt)}</dd></div>
          </dl>
        )}
      </Drawer>
    </div>
  )
}

function AuditLogTab() {
  const { t } = useTranslation()
  const canExport = usePermission('sc:audit:export')
  const emptyFilters = { entityType: '', entityId: '', operator: '', action: '', result: '', startDate: '', endDate: '' }
  const [filters, setFilters] = useState(emptyFilters)
  const [applied, setApplied] = useState(emptyFilters)
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const [selected, setSelected] = useState<any | null>(null)
  const [exporting, setExporting] = useState(false)
  const [verifyingIntegrity, setVerifyingIntegrity] = useState(false)
  const [integrityResult, setIntegrityResult] = useState<any | null>(null)
  const { showToast } = useToast()

  const query = useQuery({
    queryKey: ['auditLogs', applied, page, size],
    queryFn: () => auditApi.list({
      entityType: applied.entityType || undefined,
      entityId: applied.entityId || undefined,
      operator: applied.operator || undefined,
      action: applied.action || undefined,
      result: applied.result || undefined,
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
    setFilters(emptyFilters)
    setApplied(emptyFilters)
    setPage(0)
  }
  const exportAudit = async () => {
    setExporting(true)
    try {
      const res = await auditApi.export({
        entityType: applied.entityType || undefined,
        entityId: applied.entityId || undefined,
        operator: applied.operator || undefined,
        action: applied.action || undefined,
        result: applied.result || undefined,
        startDate: applied.startDate || undefined,
        endDate: applied.endDate || undefined,
      })
      downloadCSVText(res?.filename || 'audit-logs.csv', res?.csv || '')
      showToast(t('sc.auditExported', { count: res?.total ?? 0, defaultValue: 'Exported {{count}} audit row(s)' }), 'success')
    } catch (e: any) {
      showToast(apiErrorMessage(e, t, 'sc.actionFailed'), 'error')
    } finally {
      setExporting(false)
    }
  }

  const verifyIntegrity = async () => {
    setVerifyingIntegrity(true)
    try {
      const res = await auditApi.verifyIntegrity()
      setIntegrityResult(res)
      showToast(
        res?.valid
          ? t('sc.auditIntegrityOk', { checked: res?.checked ?? 0, defaultValue: 'Audit hash chain valid ({{checked}} rows verified)' })
          : t('sc.auditIntegrityBroken', { defaultValue: 'Audit hash chain verification failed' }),
        res?.valid ? 'success' : 'error',
      )
    } catch (e: any) {
      showToast(apiErrorMessage(e, t, 'sc.actionFailed'), 'error')
    } finally {
      setVerifyingIntegrity(false)
    }
  }

  const columns = [
    { title: t('sc.timestamp'), dataIndex: 'createdAt', key: 'createdAt', render: (v: string) => formatMaybeDate(v) },
    { title: t('sc.actor'), dataIndex: 'operator', key: 'operator' },
    { title: t('sc.action'), dataIndex: 'action', key: 'action', render: (v: string) => <Tag>{v || '—'}</Tag> },
    { title: t('sc.target'), dataIndex: 'entityType', key: 'entityType', render: (v: string, row: any) => <span className="font-mono text-xs">{v || '—'}:{row.entityId || '—'}</span> },
    { title: t('sc.result'), dataIndex: 'result', key: 'result', render: (v: string) => <StatusInline tone={v === 'SUCCESS' ? 'success' : v ? 'danger' : 'default'} label={v || '—'} /> },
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
      <div role="status" className="rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info">
        {t('sc.auditScopeNote', { defaultValue: 'Audit log entries are append-only, redacted server-side, and scoped to the current tenant/workspace. Governance writes from Admin BFF and integrated services are recorded with trace and request context.' })}
      </div>
      <Card>
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 items-end">
          <div>
            <label className="text-xs text-surface-muted mb-1 block" htmlFor="audit-entity-type">{t('sc.entityType')}</label>
            <NativeSelect
              id="audit-entity-type"
              value={filters.entityType}
              onChange={(e) => setFilters({ ...filters, entityType: e.target.value })}
              className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
            >
              <option value="">{t('common.all')}</option>
              {['FEATURE_FLAG', 'CONFIG_ENTRY', 'COMPLIANCE_RULE', 'REFERENTIAL', 'ROLE', 'PERMISSION', 'ROLE_PERMISSION', 'ADAPTER', 'WORK_ITEM', 'APPROVAL', 'ORDER', 'PAYMENT', 'INVENTORY', 'POLICY_RELEASE', 'SERVICE_REGISTRY', 'SAGA_DEFINITION', 'AUDIT_LOG', 'GOVERNANCE_WRITE'].map((type) => (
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
            <label className="text-xs text-surface-muted mb-1 block" htmlFor="audit-action">{t('sc.action')}</label>
            <input id="audit-action" value={filters.action} onChange={(e) => setFilters({ ...filters, action: e.target.value })} placeholder={t('sc.actionPlaceholder', { defaultValue: 'e.g. UPDATE, APPROVE, EXPORT' })} className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30" />
          </div>
          <div>
            <label className="text-xs text-surface-muted mb-1 block" htmlFor="audit-result">{t('sc.result')}</label>
            <NativeSelect
              id="audit-result"
              value={filters.result}
              onChange={(e) => setFilters({ ...filters, result: e.target.value })}
              className="min-h-[40px] w-full rounded-md border border-surface-border bg-surface-card px-3 py-2 text-sm text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30"
            >
              <option value="">{t('common.all')}</option>
              <option value="SUCCESS">{t('sc.resultSuccess', { defaultValue: 'Success' })}</option>
              <option value="FAIL">{t('sc.resultFail', { defaultValue: 'Fail' })}</option>
              <option value="REJECTED">{t('sc.resultRejected', { defaultValue: 'Rejected' })}</option>
            </NativeSelect>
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
          <Button onClick={applySearch}>{t('common.search')}</Button>
          <Button variant="secondary" onClick={resetSearch}>{t('common.reset')}</Button>
          {canExport && (
            <Button variant="secondary" loading={exporting} onClick={() => void exportAudit()}>
              <Download className="w-3.5 h-3.5" aria-hidden="true" /> {t('common.export')}
            </Button>
          )}
          <Button variant="secondary" loading={verifyingIntegrity} onClick={() => void verifyIntegrity()}>
            <Lock className="w-3.5 h-3.5" aria-hidden="true" /> {t('sc.verifyIntegrity', { defaultValue: 'Verify audit integrity' })}
          </Button>
        </div>
        {integrityResult && (
          <div role="status" className={`mt-3 rounded-md border px-3 py-2 text-xs ${integrityResult.valid ? 'border-status-success-border bg-status-success-bg text-status-success' : 'border-status-error-border bg-status-error-bg text-status-error'}`}>
            {integrityResult.valid
              ? t('sc.auditIntegrityOk', { checked: integrityResult.checked ?? 0, defaultValue: 'Audit hash chain valid ({{checked}} rows verified)' })
              : `${t('sc.auditIntegrityBroken', { defaultValue: 'Audit hash chain verification failed' })}: ${integrityResult.reason || ''} (id=${integrityResult.brokenAtId ?? '—'})`}
            {integrityResult.algorithm ? ` · ${integrityResult.algorithm}` : ''}
            {integrityResult.tailHash ? ` · tail=${String(integrityResult.tailHash).slice(0, 12)}…` : ''}
          </div>
        )}
      </Card>
      <Card title={t('sc.auditLogsTitle')} bodyClassName="p-0">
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
            empty={<EmptyState variant="empty" compact description={t('sc.auditEmptyDesc', { defaultValue: 'No audit entries match the current filters. Governance writes appear here once performed.' })} />}
            pagination={{ current: page + 1, pageSize: size, total, onChange: (p) => setPage(p - 1), onPageSizeChange: (nextSize) => { setSize(nextSize); setPage(0) } }}
          />
        )}
      </Card>
      <Drawer open={!!selected} onClose={() => setSelected(null)} title={t('sc.auditDetailTitle', { defaultValue: 'Audit detail' })} width={680}>
        {selected && (
          <div className="space-y-4 text-sm">
            <dl className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
              <div><dt className="text-surface-muted">{t('sc.timestamp')}</dt><dd className="mt-0.5">{formatMaybeDate(selected.createdAt)}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.actor')}</dt><dd className="mt-0.5">{selected.operator || '—'}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.operatorId', { defaultValue: 'Operator ID' })}</dt><dd className="mt-0.5 font-mono break-all">{selected.operatorId || '—'}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.result')}</dt><dd className="mt-0.5">{selected.result || '—'}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.action')}</dt><dd className="mt-0.5 font-mono">{selected.action || '—'}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.target')}</dt><dd className="mt-0.5 font-mono break-all">{selected.entityType}:{selected.entityId}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.traceId', { defaultValue: 'Trace ID' })}</dt><dd className="mt-0.5 font-mono break-all">{selected.traceId || '—'}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.requestPath', { defaultValue: 'Request path' })}</dt><dd className="mt-0.5 font-mono break-all">{selected.requestPath || '—'}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.ipAddress', { defaultValue: 'IP address' })}</dt><dd className="mt-0.5 font-mono">{selected.ipAddress || '—'}</dd></div>
              <div><dt className="text-surface-muted">{t('sc.tenantWorkspace', { defaultValue: 'Tenant / Workspace' })}</dt><dd className="mt-0.5 font-mono break-all">{selected.tenantId || '—'} / {selected.workspaceId || '—'}</dd></div>
              <div className="sm:col-span-2"><dt className="text-surface-muted">{t('sc.userAgent', { defaultValue: 'User agent' })}</dt><dd className="mt-0.5 break-all">{selected.userAgent || '—'}</dd></div>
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
  const currentUser = (localStorage.getItem('user_id') || '').toLowerCase()

  const [typeFilter, setTypeFilter] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [searchInput, setSearchInput] = useState('')
  const search = useDebouncedValue(searchInput, 300).trim()
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(10)
  const [actionModal, setActionModal] = useState<{ open: boolean; type: 'submit' | 'opsPass' | 'opsReject' | 'finPass' | 'finReject'; row: any } | null>(null)
  const [historyModal, setHistoryModal] = useState<{ open: boolean; row: any; history: any[] } | null>(null)
  const [comment, setComment] = useState('')
  const [modalError, setModalError] = useState<string | null>(null)

  useEffect(() => {
    setPage(0)
  }, [statusFilter, typeFilter, search, size])

  const query = useQuery({
    queryKey: ['approvals', statusFilter, typeFilter, search, page, size],
    queryFn: () => approvalApi.list({
      page,
      size,
      status: statusFilter || undefined,
      type: typeFilter || undefined,
      search: search || undefined,
    }),
  })
  const rows = unwrapRows(query.data)
  const total = unwrapTotal(query.data)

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
    mutationFn: ({ id }: { id: number }) => approvalApi.history(id, { page: 0, size: 200 }),
    onSuccess: (history, variables) => {
      const row = rows.find((a: any) => a.id === variables.id)
      setHistoryModal({ open: true, row, history: unwrapRows(history) })
    },
    onError: (e: any) => showToast(apiErrorMessage(e, t, 'sc.actionFailed'), 'error'),
  })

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

  const isSelfRequest = (row: any) => {
    const requester = String(row?.requester || '').trim().toLowerCase()
    return Boolean(currentUser && requester && requester === currentUser)
  }

  const renderActions = (row: any) => {
    const buttons: React.ReactNode[] = []
    const selfBlocked = isSelfRequest(row)
    const selfTitle = selfBlocked ? t('sc.selfApprovalBlocked', { defaultValue: 'Separation of duties: requester cannot review their own approval' }) : undefined
    if (row.status === 'PENDING' && canHandle && !selfBlocked) {
      buttons.push(<Button key="submit" size="sm" variant="secondary" onClick={() => openAction(row, 'submit')} disabled={submitMut.isPending}><Send className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.submitReview')}</Button>)
    }
    if (row.status === 'OPS_REVIEW' && isOpsLead && canHandle) {
      buttons.push(
        <Button key="opsPass" size="sm" variant="secondary" onClick={() => openAction(row, 'opsPass')} disabled={reviewMut.isPending || selfBlocked} title={selfTitle}><CheckCircle className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.opsPass')}</Button>,
        <Button key="opsReject" size="sm" variant="ghost" className="text-status-error" onClick={() => openAction(row, 'opsReject')} disabled={reviewMut.isPending || selfBlocked} title={selfTitle}><XCircle className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.opsReject')}</Button>,
      )
    }
    if (row.status === 'FIN_REVIEW' && isFin && canHandle) {
      buttons.push(
        <Button key="finPass" size="sm" variant="secondary" onClick={() => openAction(row, 'finPass')} disabled={reviewMut.isPending || selfBlocked} title={selfTitle}><CheckCircle className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.finPass')}</Button>,
        <Button key="finReject" size="sm" variant="ghost" className="text-status-error" onClick={() => openAction(row, 'finReject')} disabled={reviewMut.isPending || selfBlocked} title={selfTitle}><XCircle className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.finReject')}</Button>,
      )
    }
    buttons.push(
      <Button key="history" size="sm" variant="ghost" onClick={() => historyMut.mutate({ id: row.id })} disabled={historyMut.isPending}><History className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.history')}</Button>,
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
    { title: t('sc.requestedAt'), dataIndex: 'requestedAt', key: 'requestedAt', render: (v: string) => formatMaybeDate(v) },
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
      const res = await approvalApi.export({
        status: statusFilter || undefined,
        type: typeFilter || undefined,
        search: search || undefined,
      })
      downloadCSVText(res?.filename || 'approvals.csv', res?.csv || '')
      showToast(t('sc.approvalsExported', { count: res?.total ?? 0, defaultValue: 'Exported {{count}} approval row(s)' }), 'success')
    } catch (e: any) {
      showToast(apiErrorMessage(e, t, 'sc.actionFailed'), 'error')
    }
  }

  const stageHint = () => {
    if (!actionModal) return ''
    if (actionModal.type === 'submit') return t('sc.approvalStageSubmit', { defaultValue: 'Submitting moves the ticket from PENDING to OPS_REVIEW; an ops lead must independently review it.' })
    if (actionModal.row?.status === 'OPS_REVIEW') return t('sc.approvalStageOps', { defaultValue: 'OPS_REVIEW requires an ops_lead or sys_admin reviewer distinct from the requester; pass moves to FIN_REVIEW, reject closes the ticket.' })
    return t('sc.approvalStageFin', { defaultValue: 'FIN_REVIEW requires a fin or sys_admin reviewer distinct from the requester; pass approves the ticket, reject closes it.' })
  }

  return (
    <>
      <Card
        title={t('sc.approvalMgmtTitle')}
        bodyClassName="p-0"
        extra={(
          <div className="flex flex-wrap items-center gap-2">
            <div className="relative w-full sm:w-56">
              <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
              <Input
                type="search"
                aria-label={t('common.search')}
                value={searchInput}
                onChange={(e) => setSearchInput(e.target.value)}
                placeholder={t('sc.searchApprovals', { defaultValue: 'Search approval no, target, requester...' })}
                className="pl-9"
              />
            </div>
            <NativeSelect aria-label={t('sc.type')} value={typeFilter} onChange={(e) => setTypeFilter(e.target.value)} className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-[13px] text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
              <option value="">{t('sc.allTypes')}</option>
              <option value="ORDER_INTERCEPT">{t('sc.orderIntercept')}</option>
              <option value="CONFIG_CHANGE">{t('sc.configChange')}</option>
            </NativeSelect>
            <NativeSelect aria-label={t('sc.status')} value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)} className="min-h-[40px] rounded-md border border-surface-border bg-surface-card px-3 py-2 text-[13px] text-surface-ink focus:border-status-info focus:outline-none focus:ring-2 focus:ring-status-info/30">
              <option value="">{t('common.all')}</option>
              {['PENDING', 'OPS_REVIEW', 'FIN_REVIEW', 'APPROVED', 'REJECTED'].map((s) => <option key={s} value={s}>{statusLabel(s)}</option>)}
            </NativeSelect>
            {canExport && <Button variant="secondary" onClick={() => void exportApprovals()}><Download className="w-3.5 h-3.5" aria-hidden="true" />{t('common.export')}</Button>}
          </div>
        )}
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
            empty={<EmptyState variant="empty" compact description={t('sc.approvalEmptyDesc', { defaultValue: 'No approval tickets match the current filters.' })} />}
            pagination={{
              current: page + 1,
              pageSize: size,
              total,
              onChange: (p) => setPage(p - 1),
              onPageSizeChange: (nextSize) => { setSize(nextSize); setPage(0) },
            }}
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
            <>
              <div className="rounded-md bg-surface-subtle px-3 py-2 text-xs text-surface-secondary">
                {t('sc.approvalSoDHint', { defaultValue: 'Reviews are recorded with the current user and must satisfy separation of duties; the requester cannot review their own request.' })}
              </div>
              <div className="rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
                {stageHint()}
              </div>
            </>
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
  const { showToast } = useToast()
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const [selectedRole, setSelectedRole] = useState<any | null>(null)
  const [roleSearch, setRoleSearch] = useState('')
  const [compareCodes, setCompareCodes] = useState<string[]>([])
  const [compareOpen, setCompareOpen] = useState(false)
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
  const effectiveQuery = useQuery({
    queryKey: ['permissions-effective'],
    queryFn: () => permissionApi.effective(),
  })
  const effectiveAccess = effectiveQuery.data || {}
  const effectiveStepUp = Array.isArray(effectiveAccess.stepUpPermissions) ? effectiveAccess.stepUpPermissions : []

  const allRoles = unwrapRows(rolesQuery.data)
  const allPermissions = unwrapRows(permissionsQuery.data)
  const filteredRoles = allRoles.filter((r: any) => {
    const q = search.trim().toLowerCase()
    return !q || [r.roleCode, r.roleName, r.description, t(`roles.${r.roleCode}`, { defaultValue: '' })]
      .some((v) => String(v || '').toLowerCase().includes(q))
  })
  const pagedRoles = filteredRoles.slice(page * size, (page + 1) * size)

  const roleLabel = (role: any) => t(`roles.${role?.roleCode}`, { defaultValue: role?.roleName || role?.roleCode || '' })
  const roleDescription = (role: any) =>
    t(`sc.roleDescriptions.${role?.roleCode}`, {
      defaultValue: role?.description || t('sc.roleDescriptionReadOnly', { defaultValue: 'Canonical role defined in platform Role.java (read-only)' }),
    })

  const moduleOf = (code: string) => code.split(':')[0] || 'other'
  const moduleLabel = (mod: string) => t(`sc.permissionModules.${mod}`, { defaultValue: mod.toUpperCase() })
  const permissionName = (code: string) =>
    t(`sc.permissionNames.${code.replace(/[^a-zA-Z0-9]/g, '_')}`, { defaultValue: code })

  const groupByModule = (codes: string[]) => {
    const groups = new Map<string, string[]>()
    codes.forEach((code) => {
      const mod = moduleOf(code)
      if (!groups.has(mod)) groups.set(mod, [])
      groups.get(mod)!.push(code)
    })
    return Array.from(groups.entries()).sort(([a], [b]) => a.localeCompare(b))
  }

  const openRole = async (role: any) => {
    setSelectedRole(role)
    setRoleSearch('')
    setPermsError(null)
    setPermsLoading(true)
    try {
      const codes: string[] = Array.isArray(role.permissions) ? role.permissions : []
      if (codes.length > 0) {
        setSelectedRole({ ...role, resolvedPermissions: codes })
      } else if (role.id) {
        const res = await roleApi.getPermissions(role.id, { page: 0, size: 500 })
        const ids = unwrapRows(res)
        setSelectedRole({
          ...role,
          resolvedPermissions: ids.map((id: any) => {
            const perm = allPermissions.find((p: any) => p.id === id)
            return perm?.permCode || String(id)
          }),
        })
      } else {
        setSelectedRole({ ...role, resolvedPermissions: [] })
      }
    } catch (e: any) {
      setPermsError(apiErrorMessage(e, t, 'sc.loadFailed'))
    } finally {
      setPermsLoading(false)
    }
  }

  const selectedCompareRoles = useMemo(
    () => allRoles.filter((r: any) => compareCodes.includes(String(r.roleCode))),
    [allRoles, compareCodes],
  )

  const toggleCompare = (code: string) => {
    setCompareCodes((prev) => {
      if (prev.includes(code)) return prev.filter((c) => c !== code)
      if (prev.length >= 4) {
        showToast(t('sc.compareLimit', { defaultValue: 'You can compare up to 4 roles at a time.' }), 'info')
        return prev
      }
      return [...prev, code]
    })
  }

  const exportMatrix = () => {
    const roles = selectedCompareRoles.length > 0 ? selectedCompareRoles : allRoles
    const permissionSet = new Set<string>()
    roles.forEach((role: any) => (role.permissions || []).forEach((code: string) => permissionSet.add(code)))
    const permissions = Array.from(permissionSet).sort()
    const escape = (value: any) => {
      const str = String(value ?? '')
      return /[",\n]/.test(str) ? `"${str.replace(/"/g, '""')}"` : str
    }
    const lines = [
      ['permission', ...roles.map((r: any) => r.roleCode)].map(escape).join(','),
      ...permissions.map((code) => [code, ...roles.map((r: any) => ((r.permissions || []).includes(code) ? 'Y' : ''))].map(escape).join(',')),
    ]
    downloadCSVText('role-permission-matrix.csv', lines.join('\n'))
    showToast(t('sc.matrixExported', { defaultValue: 'Role permission matrix exported' }), 'success')
  }

  const columns = [
    {
      title: t('sc.compare', { defaultValue: 'Compare' }),
      key: 'compare',
      render: (_: any, row: any) => (
        <input
          type="checkbox"
          aria-label={t('sc.compareRole', { role: row.roleCode, defaultValue: 'Compare role {{role}}' })}
          checked={compareCodes.includes(String(row.roleCode))}
          onChange={() => toggleCompare(String(row.roleCode))}
          className="h-4 w-4 rounded border-surface-border-strong text-primary-700 focus:ring-status-info"
        />
      ),
    },
    { title: t('oc.id'), dataIndex: 'id', key: 'id', render: (v: any) => v ?? '—' },
    { title: t('sc.roleCode'), dataIndex: 'roleCode', key: 'roleCode', render: (v: string) => <Tag>{v || '—'}</Tag> },
    { title: t('sc.roleName'), dataIndex: 'roleName', key: 'roleName', render: (_: any, row: any) => roleLabel(row) },
    {
      title: t('sc.permissions'),
      dataIndex: 'permissions',
      key: 'permissions',
      render: (v: any) => {
        const codes: string[] = Array.isArray(v) ? v : []
        return (
          <div className="flex flex-wrap gap-1 max-w-[360px]">
            {codes.slice(0, 4).map((code) => <Tag key={code} className="font-mono">{code}</Tag>)}
            {codes.length > 4 && <Tag tone="navy">{t('sc.morePermissions', { count: codes.length - 4, defaultValue: '+{{count}} more' })}</Tag>}
            {codes.length === 0 && <span className="text-surface-muted">—</span>}
          </div>
        )
      },
    },
    { title: t('common.description'), dataIndex: 'description', key: 'description', render: (_: any, row: any) => <span className="text-xs text-surface-secondary">{roleDescription(row)}</span> },
    {
      title: t('sc.actions'), key: 'actions',
      render: (_: any, row: any) => (
        <Button size="sm" variant="secondary" onClick={() => void openRole(row)}><Lock className="w-3.5 h-3.5" aria-hidden="true" />{t('sc.viewPermissions', { defaultValue: 'View permissions' })}</Button>
      ),
    },
  ]

  const resolvedPermissions: string[] = Array.isArray(selectedRole?.resolvedPermissions)
    ? selectedRole.resolvedPermissions
    : Array.isArray(selectedRole?.permissions) ? selectedRole.permissions : []
  const filteredRolePermissions = resolvedPermissions.filter((code) => {
    const q = roleSearch.trim().toLowerCase()
    if (!q) return true
    return code.toLowerCase().includes(q) || permissionName(code).toLowerCase().includes(q)
  })
  const groupedRolePermissions = groupByModule(filteredRolePermissions)
  const comparePermissionCodes = Array.from(new Set<string>(
    selectedCompareRoles.flatMap((role: any) => (Array.isArray(role.permissions) ? role.permissions : [])),
  )).sort()
  const groupedComparePermissions = groupByModule(comparePermissionCodes)

  return (
    <>
      <div role="status" className="mb-4 rounded-md border border-status-info-border bg-status-info-bg px-4 py-3 text-xs text-status-info">
        {t('sc.permissionsReadOnlyNotice', { defaultValue: 'Permissions are derived from the backend Role definitions and are read-only here. Changing database rows does not grant permissions; use a controlled deployment/role change process.' })}
      </div>
      <div data-testid="effective-access-panel" className="mb-4 rounded-md border border-surface-border bg-surface-card p-4 text-xs">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="font-semibold text-surface-ink">{t('sc.effectiveAccess', { defaultValue: 'Your effective access' })}</div>
          <div className="flex flex-wrap items-center gap-2 text-surface-secondary">
            {(effectiveAccess.roles || []).map((role: string) => <Tag key={role}>{role}</Tag>)}
            <Tag tone={effectiveAccess.mfaAuthenticated ? 'gold' : 'navy'}>
              {effectiveAccess.mfaAuthenticated
                ? t('sc.mfaAuthenticated', { defaultValue: 'MFA verified' })
                : t('sc.mfaNotVerified', { defaultValue: 'MFA not verified' })}
            </Tag>
            <span>{t('sc.effectivePermissionCount', { count: (effectiveAccess.effectivePermissions || []).length, defaultValue: '{{count}} effective permission(s)' })}</span>
          </div>
        </div>
        {effectiveStepUp.length > 0 && (
          <div className="mt-2 flex flex-wrap items-center gap-1.5">
            <span className="text-surface-muted">{t('sc.stepUpPermissions', { defaultValue: 'Step-up (MFA) permissions' })}:</span>
            {effectiveStepUp.slice(0, 8).map((row: any) => (
              <Tag key={row.permCode} tone="gold" className="font-mono">{row.permCode}</Tag>
            ))}
          </div>
        )}
      </div>
      <Card
        title={t('sc.permissionMgmtTitle')}
        bodyClassName="p-0"
        extra={(
          <div className="flex flex-wrap items-center gap-2">
            <div className="relative w-full sm:w-64">
              <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
              <Input
                type="search"
                aria-label={t('common.search')}
                value={search}
                onChange={(e) => { setSearch(e.target.value); setPage(0) }}
                placeholder={t('sc.searchRoles', { defaultValue: 'Search roles...' })}
                className="pl-9"
              />
            </div>
            <Button variant="secondary" disabled={selectedCompareRoles.length < 2} onClick={() => setCompareOpen(true)}>
              {t('sc.compareRoles', { count: selectedCompareRoles.length, defaultValue: 'Compare ({{count}})' })}
            </Button>
            <Button variant="secondary" onClick={exportMatrix}>
              <Download className="w-3.5 h-3.5" aria-hidden="true" />
              {t('common.export')}
            </Button>
          </div>
        )}
      >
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
            pagination={{ current: page + 1, pageSize: size, total: filteredRoles.length, onChange: (p) => setPage(p - 1), onPageSizeChange: (nextSize) => { setSize(nextSize); setPage(0) } }}
          />
        )}
      </Card>

      <Drawer open={Boolean(selectedRole)} onClose={() => setSelectedRole(null)} title={`${t('sc.permissions')} - ${selectedRole?.roleCode || ''}`} width={620}>
        {permsLoading ? (
          <PageState state="loading" compact />
        ) : permsError ? (
          <EmptyState variant="error" description={permsError} onRetry={() => selectedRole && void openRole(selectedRole)} />
        ) : (
          <div className="space-y-4">
            <div className="rounded-md bg-surface-subtle p-3 text-xs text-surface-secondary space-y-1">
              <div className="font-medium text-surface-ink">{roleLabel(selectedRole)} <span className="font-mono ml-1">{selectedRole?.roleCode}</span></div>
              <div>{roleDescription(selectedRole)}</div>
              <div>{t('sc.permissionCount', { count: resolvedPermissions.length, defaultValue: '{{count}} effective permission(s)' })}</div>
            </div>
            <div className="relative">
              <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-surface-muted" aria-hidden="true" />
              <Input
                type="search"
                aria-label={t('sc.searchPermissions', { defaultValue: 'Search permissions' })}
                value={roleSearch}
                onChange={(e) => setRoleSearch(e.target.value)}
                placeholder={t('sc.searchPermissions', { defaultValue: 'Search permissions' })}
                className="pl-9"
              />
            </div>
            {resolvedPermissions.length === 0 ? (
              <EmptyState variant="empty" compact description={t('sc.noPermissionsDefined', { defaultValue: 'No permissions returned by the backend.' })} />
            ) : filteredRolePermissions.length === 0 ? (
              <EmptyState variant="empty" compact description={t('sc.noMatchingPermissions', { defaultValue: 'No permissions match this search.' })} />
            ) : (
              <div className="space-y-4">
                {groupedRolePermissions.map(([mod, codes]) => (
                  <section key={mod}>
                    <h3 className="mb-1.5 text-xs font-semibold uppercase tracking-[0.06em] text-surface-muted">{moduleLabel(mod)}</h3>
                    <div className="space-y-1.5">
                      {codes.map((code) => {
                        const meta = allPermissions.find((p: any) => p.permCode === code)
                        return (
                          <div key={code} className="flex items-center gap-2 rounded-md border border-surface-border px-3 py-2 text-sm">
                            <CheckCircle className="w-4 h-4 text-status-success shrink-0" aria-hidden="true" />
                            <div className="min-w-0 flex-1">
                              <div className="font-mono text-xs break-all text-surface-ink">{code}</div>
                              <div className="text-xs text-surface-muted break-words">{permissionName(code)}</div>
                            </div>
                            {meta?.stepUpRequired && (
                              <Tag tone="gold" className="shrink-0">{t('sc.stepUpTag', { defaultValue: 'MFA / step-up' })}</Tag>
                            )}
                            {meta?.risk === 'HIGH' && (
                              <Tag tone="gold" className="shrink-0">{t('sc.riskHigh', { defaultValue: 'High risk' })}</Tag>
                            )}
                          </div>
                        )
                      })}
                    </div>
                  </section>
                ))}
              </div>
            )}
          </div>
        )}
      </Drawer>

      <Drawer
        open={compareOpen}
        onClose={() => setCompareOpen(false)}
        title={t('sc.roleCompareTitle', { defaultValue: 'Role permission comparison' })}
        description={t('sc.roleCompareDesc', { defaultValue: 'Read-only comparison of effective permissions from platform Role.java.' })}
        width={820}
        footer={<Button size="sm" variant="secondary" onClick={() => setCompareOpen(false)}>{t('common.close')}</Button>}
      >
        {selectedCompareRoles.length < 2 ? (
          <EmptyState variant="empty" compact description={t('sc.roleCompareEmpty', { defaultValue: 'Select at least two roles to compare.' })} />
        ) : (
          <div className="space-y-4">
            <div className="flex flex-wrap gap-2">
              {selectedCompareRoles.map((role: any) => (
                <Tag key={role.roleCode} tone="navy">{roleLabel(role)} ({role.roleCode})</Tag>
              ))}
            </div>
            <div className="overflow-x-auto rounded-md border border-surface-border">
              <table className="w-full text-left text-xs">
                <thead className="bg-surface-subtle/70 text-surface-muted">
                  <tr>
                    <th scope="col" className="px-3 py-2 font-semibold">{t('sc.permission')}</th>
                    {selectedCompareRoles.map((role: any) => (
                      <th key={role.roleCode} scope="col" className="px-3 py-2 font-semibold whitespace-nowrap">{roleLabel(role)}</th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {groupedComparePermissions.map(([mod, codes]) => (
                    <Fragment key={mod}>
                      <tr className="bg-surface-subtle/40">
                        <th scope="colgroup" colSpan={selectedCompareRoles.length + 1} className="px-3 py-1.5 text-xs font-semibold uppercase tracking-[0.06em] text-surface-muted">
                          {moduleLabel(mod)}
                        </th>
                      </tr>
                      {codes.map((code) => (
                        <tr key={code} className="border-t border-surface-border/60">
                          <td className="px-3 py-2">
                            <div className="font-mono break-all">{code}</div>
                            <div className="text-surface-muted">{permissionName(code)}</div>
                          </td>
                          {selectedCompareRoles.map((role: any) => {
                            const has = (role.permissions || []).includes(code)
                            return (
                              <td key={role.roleCode} className="px-3 py-2">
                                {has
                                  ? <CheckCircle className="w-4 h-4 text-status-success" aria-label={t('common.yes')} />
                                  : <span className="text-surface-muted" aria-label={t('common.no')}>—</span>}
                              </td>
                            )
                          })}
                        </tr>
                      ))}
                    </Fragment>
                  ))}
                </tbody>
              </table>
            </div>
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
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.configMgmt')} />
        <ConfigManagementTab />
      </div>
    )
  }
  if (activeTab === 'compliance') {
    if (!isGroup) return <Navigate to="/sc/approvals" replace />
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.complianceRules')} />
        <ComplianceTab />
      </div>
    )
  }
  if (activeTab === 'referentials') {
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.referentialMgmt')} />
        <ReferentialTab />
      </div>
    )
  }
  if (activeTab === 'audit') {
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.auditLogs')} />
        <AuditLogTab />
      </div>
    )
  }
  if (activeTab === 'approvals') {
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.approvalMgmt')} />
        <ApprovalTab />
      </div>
    )
  }
  if (activeTab === 'permissions') {
    if (!isGroup) return <Navigate to="/sc/approvals" replace />
    return (
      <div className="space-y-6">
        <PageHeader eyebrow={isGroup ? t('menu.administration') : t('menu.governance')} title={t('menu.permissionMgmt')} />
        <PermissionTab />
      </div>
    )
  }
  if (activeTab === 'services') {
    return (
      <div className="space-y-6">
        <PageHeader
          eyebrow={isGroup ? t('menu.administration') : t('menu.governance')}
          title={t('menu.serviceRegistry')}
        />
        <ServiceRegistryTab />
      </div>
    )
  }
  return <Navigate to={isGroup ? '/sc/services' : '/sc/approvals'} replace />
}
