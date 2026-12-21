import { useEffect, useMemo, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { RefreshCw } from 'lucide-react'
import { continuityApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { useConsole } from '@/contexts/ConsoleContext'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime } from '@/utils/format'
import { toast } from '@/utils/toast'
import FilterBar from '@/components/ui/FilterBar'
import DataTable from '@/components/ui/DataTable'
import Select from '@/components/ui/Select'
import Input from '@/components/ui/Input'
import Button from '@/components/ui/Button'
import StatusInline from '@/components/ui/StatusInline'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import EmptyState from '@/components/EmptyState'
import { useTx } from './tradeState'

type PendingStatusFilter = 'PENDING_CONFIRMATION' | 'RECOVERED' | 'CANCELLED' | 'ALL'
type ResolveStatus = 'RECOVERED' | 'CANCELLED'

function statusTone(status?: string): 'success' | 'warning' | 'danger' | 'default' {
  if (status === 'RECOVERED') return 'success'
  if (status === 'CANCELLED') return 'danger'
  if (status === 'PENDING_CONFIRMATION') return 'warning'
  return 'default'
}

export default function PendingRequestsTab() {
  const { t } = useTranslation()
  const tx = useTx()
  const qc = useQueryClient()
  const { state } = useConsole()
  const canHandle = usePermission('oc:order:handle')
  const workspaceId = state.currentWorkspace?.id || ''
  const workspaceMaisonId = state.currentWorkspace?.maisonId || state.currentWorkspace?.tenantId || ''
  const [statusFilter, setStatusFilter] = useState<PendingStatusFilter>('PENDING_CONFIRMATION')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(1)
  const [pendingAction, setPendingAction] = useState<{ row: any; status: ResolveStatus } | null>(null)
  const [actionBusy, setActionBusy] = useState(false)
  const [actionError, setActionError] = useState<string | null>(null)
  const pageSize = 10

  const { data, isLoading, isError, error, isFetching, refetch } = useQuery({
    queryKey: ['continuity-pending-requests', workspaceId],
    queryFn: () => continuityApi.list(),
    retry: false,
  })

  const requests = useMemo(() => {
    const rows = Array.isArray(data) ? data : []
    return rows.filter((row: any) => !workspaceMaisonId || !row.maisonId || row.maisonId === workspaceMaisonId)
  }, [data, workspaceMaisonId])

  const filtered = useMemo(() => {
    const keyword = search.trim().toLowerCase()
    return requests.filter((row: any) => {
      if (statusFilter !== 'ALL' && String(row.status || '') !== statusFilter) return false
      if (!keyword) return true
      return [row.requestNo, row.quoteNo, row.orderNo, row.failureType]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(keyword))
    })
  }, [requests, statusFilter, search])

  useEffect(() => {
    setPage(1)
  }, [statusFilter, search])

  const total = filtered.length
  const pageRows = filtered.slice((page - 1) * pageSize, page * pageSize)

  const statusLabel = (code?: string) => code ? t(`commerce.pendingStatuses.${code}`, { defaultValue: code }) : '—'
  const failureLabel = (code?: string) => code ? t(`commerce.failures.${code}`, { defaultValue: code }) : '—'

  const performResolve = async () => {
    if (!pendingAction?.row?.requestNo || !canHandle) return
    setActionBusy(true)
    setActionError(null)
    try {
      await continuityApi.resolve(pendingAction.row.requestNo, pendingAction.status)
      toast.success(t(pendingAction.status === 'RECOVERED' ? 'commerce.pendingRecovered' : 'commerce.pendingCancelled'))
      setPendingAction(null)
      await Promise.all([
        qc.invalidateQueries({ queryKey: ['continuity-pending-requests'] }),
        qc.invalidateQueries({ queryKey: ['portal', 'continuity'] }),
      ])
    } catch (err: any) {
      const msg = apiErrorMessage(err, t, 'commerce.pendingFailed')
      setActionError(msg)
      toast.error(msg)
    } finally {
      setActionBusy(false)
    }
  }

  const columns: import('@/components/ui/DataTable').Column<any>[] = [
    {
      title: t('commerce.pendingRequestNo'),
      key: 'requestNo',
      dataIndex: 'requestNo',
      render: (v: string) => <span className="font-mono text-xs font-medium text-surface-ink break-all">{v}</span>,
    },
    {
      title: t('oc.status'),
      key: 'status',
      dataIndex: 'status',
      render: (v: string) => <StatusInline tone={statusTone(v)} label={statusLabel(v)} />,
    },
    {
      title: t('commerce.failureType'),
      key: 'failureType',
      dataIndex: 'failureType',
      render: (v: string) => <span className="text-xs text-surface-secondary">{failureLabel(v)}</span>,
    },
    {
      title: t('commerce.pendingReference'),
      key: 'reference',
      render: (_: any, r: any) => (
        <div className="space-y-0.5 font-mono text-xs text-surface-secondary">
          {r.orderNo && <div>{r.orderNo}</div>}
          {r.quoteNo && <div>{r.quoteNo}</div>}
          {!r.orderNo && !r.quoteNo && <span>—</span>}
        </div>
      ),
    },
    {
      title: t('commerce.pendingCreatedAt'),
      key: 'createdAt',
      dataIndex: 'createdAt',
      render: (v?: string) => <span className="whitespace-nowrap text-xs tabular-nums text-surface-muted">{v ? formatDateTime(v) : '—'}</span>,
    },
    {
      title: t('commerce.pendingActions'),
      key: 'actions',
      align: 'right',
      render: (_: any, r: any) => {
        if (r.status !== 'PENDING_CONFIRMATION') return <span className="text-xs text-surface-muted">—</span>
        if (!canHandle) return <span className="text-xs text-surface-muted">{t('oc.readOnly')}</span>
        return (
          <div className="flex flex-wrap justify-end gap-1.5">
            <Button
              size="sm"
              variant="secondary"
              disabled={actionBusy}
              loading={actionBusy && pendingAction?.row?.requestNo === r.requestNo}
              onClick={() => { setActionError(null); setPendingAction({ row: r, status: 'RECOVERED' }) }}
            >
              {t('commerce.markRecovered')}
            </Button>
            <Button
              size="sm"
              variant="secondary"
              disabled={actionBusy}
              onClick={() => { setActionError(null); setPendingAction({ row: r, status: 'CANCELLED' }) }}
              className="border-status-error-border text-status-error hover:bg-status-error-bg"
            >
              {t('commerce.cancelPending', { defaultValue: 'Cancel request' })}
            </Button>
          </div>
        )
      },
    },
  ]

  const statusOptions = [
    { value: 'PENDING_CONFIRMATION', label: t('commerce.pendingStatuses.PENDING_CONFIRMATION') },
    { value: 'RECOVERED', label: t('commerce.pendingStatuses.RECOVERED') },
    { value: 'CANCELLED', label: t('commerce.pendingStatuses.CANCELLED') },
    { value: 'ALL', label: t('oc.pendingQueueAll') },
  ]

  return (
    <div className="space-y-3">
      <p className="text-xs text-surface-muted">{t('oc.pendingQueueHint')}</p>
      <div className="overflow-hidden rounded-md border border-surface-border bg-surface-card">
        {actionError && (
          <div role="alert" className="m-4 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{actionError}</div>
        )}
        <FilterBar
          left={(
            <>
              <div className="w-full sm:w-48">
                <Select
                  label={t('oc.status')}
                  value={statusFilter}
                  onChange={(value) => setStatusFilter((value || 'PENDING_CONFIRMATION') as PendingStatusFilter)}
                  options={statusOptions}
                />
              </div>
              <div className="w-full sm:max-w-[360px] sm:flex-1">
                <Input
                  label={t('common.search')}
                  aria-label={t('oc.pendingQueueSearch')}
                  placeholder={t('oc.pendingQueueSearch')}
                  value={search}
                  onChange={(event) => setSearch(event.target.value)}
                  className="min-w-0"
                />
              </div>
            </>
          )}
          right={(
            <>
              <p className="text-xs text-surface-muted" role="status">
                {tx('oc.serverResultCount').replace('{{total}}', String(total))}
              </p>
              <Button size="sm" variant="secondary" loading={isFetching} onClick={() => void refetch()}>
                <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                {t('common.refresh', { defaultValue: 'Refresh' })}
              </Button>
            </>
          )}
        />
        <DataTable
          embedded
          columns={columns}
          dataSource={pageRows}
          rowKey="requestNo"
          loading={isLoading}
          error={isError ? apiErrorMessage(error, t, 'commerce.pendingLoadFailed') : null}
          onRetry={() => refetch()}
          caption={t('menu.pendingRequests')}
          empty={(
            <EmptyState
              variant="empty"
              compact
              title={t('oc.pendingQueueEmptyTitle')}
              description={t('oc.pendingQueueEmptyDesc')}
            />
          )}
          pagination={{
            current: page,
            pageSize,
            total,
            onChange: setPage,
          }}
        />
        <ConfirmDialog
          open={!!pendingAction}
          title={pendingAction?.status === 'RECOVERED' ? t('commerce.markRecoveredTitle') : t('commerce.cancelPendingTitle')}
          message={t(pendingAction?.status === 'RECOVERED' ? 'commerce.markRecoveredConfirm' : 'commerce.cancelPendingConfirm', {
            requestNo: pendingAction?.row?.requestNo || '',
          })}
          confirmLabel={pendingAction?.status === 'RECOVERED' ? t('commerce.markRecovered') : t('commerce.cancelPending', { defaultValue: 'Cancel request' })}
          danger={pendingAction?.status === 'CANCELLED'}
          busy={actionBusy}
          onCancel={() => { if (!actionBusy) setPendingAction(null) }}
          onConfirm={() => { void performResolve() }}
        />
      </div>
    </div>
  )
}
