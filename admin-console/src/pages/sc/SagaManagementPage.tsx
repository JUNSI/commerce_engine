import { useEffect, useMemo, useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { Plus, Pencil, Trash2, Search, RefreshCw, Eye, History } from 'lucide-react'
import { usePermission } from '@/hooks/usePermission'
import { sagaApi } from '@/services/api'
import type {
  SagaDefinitionListRow,
  SagaDefinitionVersionRow,
} from '@/types/saga'
import { formatDateTime } from '@/utils/format'
import PageHeader from '@/components/PageHeader'
import Card from '@/components/ui/Card'
import DataTable, { type Column } from '@/components/ui/DataTable'
import Button from '@/components/ui/Button'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import Badge from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'
import IconButton from '@/components/ui/IconButton'
import Drawer from '@/components/ui/Drawer'
import PageState from '@/components/PageState'
import SagaFlowViewer from '@/components/saga-designer/SagaFlowViewer'
import SagaVersionHistory from '@/components/saga-designer/SagaVersionHistory'
import { SagaDeactivateDialog } from '@/components/saga-designer/SagaGovernanceDialogs'
import {
  formatSagaError,
  sagaStatusLabel,
  sagaStatusTone,
} from '@/components/saga-designer/sagaMeta'

const STATUS_FILTERS = [
  'ACTIVE',
  'DRAFT',
  'VALIDATED',
  'APPROVED',
  'PREPARED',
  'SUPERSEDED',
  'INACTIVE',
  'ARCHIVED',
]

function readPageResult(result: unknown): { rows: SagaDefinitionListRow[]; total: number } {
  if (Array.isArray(result)) {
    return { rows: result as SagaDefinitionListRow[], total: result.length }
  }
  if (result && typeof result === 'object') {
    const record = result as { data?: unknown; total?: unknown }
    const rows = Array.isArray(record.data) ? (record.data as SagaDefinitionListRow[]) : []
    const total = typeof record.total === 'number' ? record.total : rows.length
    return { rows, total }
  }
  return { rows: [], total: 0 }
}

function instanceCountOf(row: SagaDefinitionListRow): number | undefined {
  if (typeof row.activeInstanceCount === 'number') return row.activeInstanceCount
  if (typeof row.instanceCount === 'number') return row.instanceCount
  if (typeof row.instances === 'number') return row.instances
  return undefined
}

function SagaDefinitionPreviewDrawer({
  target,
  canEdit,
  onClose,
  onEdit,
}: {
  target: SagaDefinitionListRow
  canEdit: boolean
  onClose: () => void
  onEdit: () => void
}) {
  const { t } = useTranslation()
  const detailQuery = useQuery({
    queryKey: ['saga-definition', target.sagaType],
    queryFn: () => sagaApi.definitionDetail(target.sagaType),
    retry: false,
  })
  const detail = (detailQuery.data || {}) as Record<string, unknown>
  const yaml =
    typeof detail.yamlContent === 'string'
      ? detail.yamlContent
      : typeof detail.activeYamlContent === 'string'
        ? detail.activeYamlContent
        : ''
  const status = typeof detail.status === 'string' ? detail.status : target.status
  const latestVersion =
    typeof detail.latestVersion === 'number'
      ? detail.latestVersion
      : typeof detail.version === 'number'
        ? detail.version
        : target.latestVersion ?? target.version
  const activeVersion = typeof detail.activeVersion === 'number' ? detail.activeVersion : target.activeVersion
  const description = typeof detail.description === 'string' ? detail.description : target.description
  const runtimeSource = typeof detail.runtimeSource === 'string' ? detail.runtimeSource : null
  const updatedBy = typeof detail.updatedBy === 'string' ? detail.updatedBy : target.updatedBy
  const updatedAt = typeof detail.updatedAt === 'string' ? detail.updatedAt : target.updatedAt

  return (
    <Drawer
      open
      onClose={onClose}
      title={t('sm.previewTitle', { name: target.sagaName || target.sagaType, defaultValue: 'Preview: {{name}}' })}
      description={target.sagaType}
      width={720}
      footer={
        canEdit ? (
          <Button size="sm" onClick={onEdit}>
            <Pencil className="w-3.5 h-3.5" aria-hidden="true" />
            {t('sm.edit')}
          </Button>
        ) : undefined
      }
    >
      <div className="space-y-4">
        <div className="flex flex-wrap items-center gap-2">
          {status && <StatusBadge tone={sagaStatusTone(status)} label={sagaStatusLabel(status, t)} />}
          {latestVersion != null && <Badge tone="default">v{latestVersion}</Badge>}
          {activeVersion != null && (
            <Badge tone="success">
              {t('sd.activeVersionBadge', { version: activeVersion, defaultValue: 'Active v{{version}}' })}
            </Badge>
          )}
          {target.active != null && (
            <Badge tone={target.active ? 'success' : 'default'}>
              {target.active ? t('sm.active') : t('sm.inactive')}
            </Badge>
          )}
        </div>

        {detailQuery.isLoading ? (
          <PageState state="loading" title={t('common.loadingTitle')} description={t('common.loadingDesc')} compact />
        ) : detailQuery.isError ? (
          <PageState
            state="error"
            title={t('sm.loadDetailFailed', { defaultValue: 'Failed to load Saga definition detail' })}
            description={formatSagaError(detailQuery.error, t, 'sm.loadFailed')}
            onRetry={() => void detailQuery.refetch()}
            compact
          />
        ) : (
          <>
            <dl className="grid grid-cols-1 sm:grid-cols-2 gap-3 rounded-md border border-surface-border bg-surface-subtle/50 p-3 text-xs">
              <div>
                <dt className="text-surface-muted">{t('sm.sagaName')}</dt>
                <dd className="mt-0.5 text-surface-ink font-medium break-words">{target.sagaName || '—'}</dd>
              </div>
              <div>
                <dt className="text-surface-muted">{t('sm.description')}</dt>
                <dd className="mt-0.5 text-surface-ink break-words">{description || '—'}</dd>
              </div>
              <div>
                <dt className="text-surface-muted">{t('sd.triggerEvents')}</dt>
                <dd className="mt-0.5 text-surface-ink break-words">
                  {typeof detail.triggerEvents === 'string' && detail.triggerEvents
                    ? detail.triggerEvents
                    : Array.isArray(detail.trigger)
                      ? (detail.trigger as string[]).join(', ') || '—'
                      : '—'}
                </dd>
              </div>
              <div>
                <dt className="text-surface-muted">{t('sd.keyField')}</dt>
                <dd className="mt-0.5 font-mono text-surface-ink break-all">
                  {(typeof detail.keyField === 'string' && detail.keyField) || (typeof detail.key === 'string' && detail.key) || '—'}
                </dd>
              </div>
              {runtimeSource && (
                <div>
                  <dt className="text-surface-muted">{t('sd.runtimeSource', { defaultValue: 'Runtime source' })}</dt>
                  <dd className="mt-0.5 font-mono text-surface-ink break-all">{runtimeSource}</dd>
                </div>
              )}
              <div>
                <dt className="text-surface-muted">{t('sm.updatedAt')}</dt>
                <dd className="mt-0.5 text-surface-ink">
                  {formatDateTime(updatedAt)}
                  {updatedBy ? ` · ${updatedBy}` : ''}
                </dd>
              </div>
            </dl>

            {yaml ? (
              <SagaFlowViewer yaml={yaml} height={360} />
            ) : (
              <PageState
                state="empty"
                title={t('sd.noDefinitionTitle', { defaultValue: 'No Saga definition available' })}
                description={t('sm.noYamlInDetail', { defaultValue: 'The backend returned no YAML content for this definition.' })}
                compact
              />
            )}
          </>
        )}
      </div>
    </Drawer>
  )
}

function SagaVersionsDrawer({
  target,
  onClose,
}: {
  target: SagaDefinitionListRow
  onClose: () => void
}) {
  const { t } = useTranslation()
  const [selected, setSelected] = useState<SagaDefinitionVersionRow | null>(null)

  useEffect(() => {
    setSelected(null)
  }, [target.sagaType])

  return (
    <Drawer
      open
      onClose={onClose}
      title={t('sm.versionsTitle', { name: target.sagaName || target.sagaType, defaultValue: 'Version history: {{name}}' })}
      description={target.sagaType}
      width={760}
    >
      <div className="space-y-4">
        <SagaVersionHistory
          sagaType={target.sagaType}
          activeVersion={target.activeVersion}
          selectedVersion={selected?.version ?? null}
          onSelectVersion={setSelected}
        />
        {selected && (
          <div className="space-y-3 rounded-md border border-surface-border bg-surface-card p-3">
            <div className="flex flex-wrap items-center gap-2">
              <span className="text-sm font-semibold text-surface-ink">v{selected.version}</span>
              <StatusBadge tone={sagaStatusTone(selected.status)} label={sagaStatusLabel(selected.status, t)} size="sm" />
              {selected.rollbackOfVersion != null && (
                <Badge tone="info" size="sm">
                  {t('sd.rollbackOf', { version: selected.rollbackOfVersion, defaultValue: 'rollback of v{{version}}' })}
                </Badge>
              )}
            </div>
            <SagaFlowViewer yaml={selected.yamlContent || undefined} height={280} />
            {selected.yamlContent && (
              <details className="rounded-md border border-surface-border bg-surface-subtle/50 p-3">
                <summary className="cursor-pointer text-xs font-medium text-surface-secondary">
                  {t('sm.viewVersionYaml', { defaultValue: 'View YAML snapshot' })}
                </summary>
                <pre className="mt-2 max-h-64 overflow-auto whitespace-pre-wrap break-all text-xs font-mono text-surface-secondary">
                  {selected.yamlContent}
                </pre>
              </details>
            )}
          </div>
        )}
      </div>
    </Drawer>
  )
}

export default function SagaManagementPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const location = useLocation()
  const canEdit = usePermission('sc:config:edit')
  const standalone = location.pathname === '/sc/saga-management'

  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const [searchInput, setSearchInput] = useState('')
  const [debouncedSearch, setDebouncedSearch] = useState('')
  const [statusFilter, setStatusFilter] = useState('')

  const [deleteTarget, setDeleteTarget] = useState<SagaDefinitionListRow | null>(null)
  const [previewTarget, setPreviewTarget] = useState<SagaDefinitionListRow | null>(null)
  const [versionsTarget, setVersionsTarget] = useState<SagaDefinitionListRow | null>(null)

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedSearch(searchInput.trim())
    }, 300)
    return () => window.clearTimeout(timer)
  }, [searchInput])

  useEffect(() => {
    setPage(0)
  }, [debouncedSearch, statusFilter, size])

  const listQuery = useQuery({
    queryKey: ['saga-definitions-list', page, size, debouncedSearch, statusFilter],
    queryFn: () =>
      sagaApi.definitions({
        page,
        size,
        search: debouncedSearch || undefined,
        status: statusFilter || undefined,
      }),
    retry: false,
  })

  const { rows, total } = useMemo(() => readPageResult(listQuery.data), [listQuery.data])
  const hasInstanceColumn = useMemo(() => rows.some((row) => instanceCountOf(row) !== undefined), [rows])

  useEffect(() => {
    if (!listQuery.isFetching && !listQuery.isError && rows.length === 0 && total > 0 && page > 0) {
      setPage(Math.max(0, Math.ceil(total / size) - 1))
    }
  }, [listQuery.isFetching, listQuery.isError, rows.length, total, page, size])

  const errorMessage = listQuery.isError ? formatSagaError(listQuery.error, t, 'sm.loadFailed') : null

  const openDesigner = (row: SagaDefinitionListRow) => {
    navigate(`/sc/saga-designer?type=${encodeURIComponent(row.sagaType)}`)
  }

  const handleRowClick = (row: SagaDefinitionListRow) => {
    if (canEdit) openDesigner(row)
    else setPreviewTarget(row)
  }

  const columns: Column<SagaDefinitionListRow>[] = [
    {
      title: t('sm.sagaType'),
      dataIndex: 'sagaType',
      key: 'sagaType',
      render: (value: string) => (
        <span className="font-mono text-xs text-surface-ink break-all">{value || '—'}</span>
      ),
    },
    {
      title: t('sm.sagaName'),
      dataIndex: 'sagaName',
      key: 'sagaName',
      render: (value: string, row) => (
        <span className="text-surface-ink font-medium break-words" title={value || row.sagaType}>
          {value || row.sagaType || '—'}
        </span>
      ),
    },
    {
      title: t('sm.status'),
      key: 'status',
      render: (_value, row) => {
        const latestStatus = row.status || (row.active ? 'ACTIVE' : 'INACTIVE')
        const showRuntimeBadge = !(latestStatus === 'ACTIVE' && row.active) && row.active != null
        return (
          <div className="flex flex-wrap items-center gap-1">
            <StatusBadge tone={sagaStatusTone(latestStatus)} label={sagaStatusLabel(latestStatus, t)} size="sm" />
            {showRuntimeBadge && (
              <Badge tone={row.active ? 'success' : 'default'} size="sm">
                {row.active ? t('sm.runtimeActive', { defaultValue: 'Runtime active' }) : t('sm.runtimeInactive', { defaultValue: 'Runtime inactive' })}
              </Badge>
            )}
          </div>
        )
      },
    },
    {
      title: t('sm.version'),
      key: 'version',
      render: (_value, row) => {
        const version = row.latestVersion ?? row.version
        return <span className="text-xs text-surface-secondary">{version != null ? `v${version}` : '—'}</span>
      },
    },
    {
      title: t('sm.activeVersion', { defaultValue: 'Active version' }),
      key: 'activeVersion',
      render: (_value, row) => (
        <span className="text-xs text-surface-secondary">{row.activeVersion != null ? `v${row.activeVersion}` : '—'}</span>
      ),
    },
    ...(hasInstanceColumn
      ? [
          {
            title: t('sm.instances', { defaultValue: 'Active instances' }),
            key: 'instances',
            render: (_value: unknown, row: SagaDefinitionListRow) => {
              const count = instanceCountOf(row)
              return <span className="text-xs text-surface-secondary">{count != null ? count : '—'}</span>
            },
          } as Column<SagaDefinitionListRow>,
        ]
      : []),
    {
      title: t('sm.description'),
      dataIndex: 'description',
      key: 'description',
      render: (value: string) => (
        <span
          className="text-surface-muted text-xs truncate max-w-[200px] inline-block align-middle"
          title={value || undefined}
        >
          {value || '—'}
        </span>
      ),
    },
    {
      title: t('sm.updatedAt'),
      dataIndex: 'updatedAt',
      key: 'updatedAt',
      render: (value: string, row) => (
        <div className="text-xs text-surface-muted whitespace-nowrap">
          <div>{formatDateTime(value)}</div>
          {row.updatedBy && <div className="text-xs text-surface-muted/80">{row.updatedBy}</div>}
        </div>
      ),
    },
    {
      title: t('sc.actions'),
      key: 'actions',
      render: (_value, row) => (
        <div
          className="flex items-center gap-1"
          onClick={(event) => event.stopPropagation()}
          onKeyDown={(event) => event.stopPropagation()}
        >
          <IconButton
            size="sm"
            label={t('sm.preview', { defaultValue: 'Preview definition' })}
            onClick={() => setPreviewTarget(row)}
          >
            <Eye className="w-3.5 h-3.5" aria-hidden="true" />
          </IconButton>
          <IconButton
            size="sm"
            label={t('sm.versions', { defaultValue: 'Version history' })}
            onClick={() => setVersionsTarget(row)}
          >
            <History className="w-3.5 h-3.5" aria-hidden="true" />
          </IconButton>
          {canEdit && (
            <>
              <IconButton
                size="sm"
                label={t('sm.edit')}
                onClick={() => openDesigner(row)}
              >
                <Pencil className="w-3.5 h-3.5" aria-hidden="true" />
              </IconButton>
              <IconButton
                size="sm"
                tone="danger"
                label={t('sm.delete')}
                onClick={() => setDeleteTarget(row)}
              >
                <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
              </IconButton>
            </>
          )}
        </div>
      ),
    },
  ]

  const actions = (
    <div className="flex flex-wrap items-center gap-2">
      <Button
        size="sm"
        variant="secondary"
        onClick={() => void listQuery.refetch()}
        loading={listQuery.isFetching && !listQuery.isLoading}
      >
        <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
        {t('common.refresh')}
      </Button>
      {canEdit && (
        <Button size="sm" onClick={() => navigate('/sc/saga-designer')}>
          <Plus className="w-3.5 h-3.5" aria-hidden="true" />
          {t('sm.addSaga')}
        </Button>
      )}
    </div>
  )

  const content = (
    <>
      <div className="flex flex-col gap-3 border-b border-surface-border px-5 py-4 sm:flex-row">
        <div className="relative flex-1 min-w-0">
          <Search className="absolute left-3 top-1/2 -translate-y-1/2 w-4 h-4 text-surface-muted" aria-hidden="true" />
          <Input
            value={searchInput}
            onChange={(event) => {
              setSearchInput(event.target.value)
              setPage(0)
            }}
            placeholder={t('sm.searchPlaceholder')}
            className="pl-9"
            aria-label={t('sm.searchPlaceholder')}
          />
        </div>
        <Select
          value={statusFilter}
          onChange={setStatusFilter}
          options={[
            { value: '', label: t('sm.allStatus') },
            ...STATUS_FILTERS.map((status) => ({
              value: status,
              label: sagaStatusLabel(status, t),
            })),
          ]}
          className="w-full sm:w-48"
          aria-label={t('sm.status')}
        />
      </div>

      <DataTable
        embedded
        columns={columns}
        dataSource={rows}
        rowKey={(record) => record.sagaType}
        loading={listQuery.isLoading}
        error={errorMessage}
        onRetry={() => void listQuery.refetch()}
        pagination={{
          current: page + 1,
          pageSize: size,
          total,
          onChange: (nextPage) => setPage(Math.max(0, nextPage - 1)),
          onPageSizeChange: (nextSize) => {
            setSize(nextSize)
            setPage(0)
          },
        }}
        onRowClick={handleRowClick}
        rowLabel={(record) => `${record.sagaName || record.sagaType} (${record.sagaType})`}
        caption={t('sm.title')}
      />
    </>
  )

  return (
    <div className={standalone ? 'space-y-6 min-w-0' : 'min-w-0'}>
      {standalone ? (
        <>
          <PageHeader title={t('sm.title')} subtitle={t('sm.subtitle', { defaultValue: 'Versioned Saga definitions with draft, validation, approval and activation governance.' })} actions={actions} />
          <Card bodyClassName="p-0">{content}</Card>
        </>
      ) : (
        <Card title={t('sm.title')} extra={actions} bodyClassName="p-0">
          {content}
        </Card>
      )}

      {previewTarget && (
        <SagaDefinitionPreviewDrawer
          target={previewTarget}
          canEdit={canEdit}
          onClose={() => setPreviewTarget(null)}
          onEdit={() => {
            const type = previewTarget.sagaType
            setPreviewTarget(null)
            navigate(`/sc/saga-designer?type=${encodeURIComponent(type)}`)
          }}
        />
      )}

      {versionsTarget && (
        <SagaVersionsDrawer target={versionsTarget} onClose={() => setVersionsTarget(null)} />
      )}

      <SagaDeactivateDialog
        open={Boolean(deleteTarget)}
        sagaType={deleteTarget?.sagaType || ''}
        sagaName={deleteTarget?.sagaName || deleteTarget?.sagaType}
        onClose={() => setDeleteTarget(null)}
        onDeactivated={() => setDeleteTarget(null)}
      />
    </div>
  )
}
