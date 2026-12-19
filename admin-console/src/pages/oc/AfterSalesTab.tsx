import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useLocation, useNavigate } from 'react-router-dom'
import { Calendar, FileText, Hash, Plus, Search, ShieldAlert, User } from 'lucide-react'
import { afterSalesApi, returnApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import { toast } from '@/utils/toast'
import Button from '@/components/ui/Button'
import DataTable from '@/components/ui/DataTable'
import Modal from '@/components/ui/Modal'
import Drawer from '@/components/ui/Drawer'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import TextArea from '@/components/ui/TextArea'
import Badge from '@/components/ui/Badge'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import EmptyState from '@/components/EmptyState'
import { StatusPill, useStatusLabel, useTx } from './tradeState'
import { lookupOrderForReturn } from './orderLookup'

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

function DetailItem({ icon, label, value, mono }: { icon: React.ReactNode; label: string; value?: React.ReactNode; mono?: boolean }) {
  return (
    <div className="flex items-start gap-2 p-2.5 rounded-lg bg-surface-subtle border border-surface-border">
      <span className="text-surface-muted mt-0.5 shrink-0">{icon}</span>
      <div className="min-w-0">
        <p className="text-[11px] text-surface-muted mb-0.5">{label}</p>
        <p className={`text-xs text-surface-ink break-all ${mono ? 'font-mono' : 'font-medium'}`}>{value || '—'}</p>
      </div>
    </div>
  )
}

function Customer360Card({ ticketId }: { ticketId?: number }) {
  const { t } = useTranslation()
  const tx = useTx()
  const { data, isLoading, error, refetch } = useQuery({
    queryKey: ['customer360', ticketId],
    queryFn: () => afterSalesApi.getCustomer360(ticketId!),
    enabled: !!ticketId,
    retry: false,
  })
  const customer = (data as any)?.customer
  const orderStats = (data as any)?.orderStats

  if (isLoading) {
    return (
      <div className="border border-surface-border rounded-lg p-3">
        <p className="text-sm font-semibold text-surface-ink mb-2">{tx('oc.customer360', '客户 360°', 'Customer 360°')}</p>
        <div className="space-y-2">
          <div className="flex items-center gap-3">
            <div className="w-10 h-10 rounded-full bg-surface-subtle animate-pulse" />
            <div className="flex-1 space-y-1">
              <div className="h-4 bg-surface-subtle rounded w-24 animate-pulse" />
              <div className="h-3 bg-surface-subtle rounded w-16 animate-pulse" />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-2">
            <div className="h-12 bg-surface-subtle rounded animate-pulse" />
            <div className="h-12 bg-surface-subtle rounded animate-pulse" />
            <div className="h-12 bg-surface-subtle rounded animate-pulse" />
            <div className="h-12 bg-surface-subtle rounded animate-pulse" />
          </div>
        </div>
      </div>
    )
  }

  if (error || !customer) {
    return (
      <div className="border border-surface-border rounded-lg p-3">
        <p className="text-sm font-semibold text-surface-ink mb-2">{tx('oc.customer360', '客户 360°', 'Customer 360°')}</p>
        <div className="p-3 rounded bg-status-error-bg border border-status-error-border text-xs text-status-error flex items-center justify-between gap-2">
          <span>{tx('oc.customer360Error', '客户数据加载失败', 'Failed to load customer data')}</span>
          <button type="button" onClick={() => refetch()} className="underline min-h-[32px] px-2">{t('common.retry')}</button>
        </div>
      </div>
    )
  }

  const initials = customer.name ? customer.name.charAt(0).toUpperCase() : (customer.customerNo ? customer.customerNo.charAt(0) : '?')
  const recentOrders = (data as any)?.recentOrders || []

  return (
    <div className="border border-surface-border rounded-lg p-3">
      <p className="text-sm font-semibold text-surface-ink mb-2">{tx('oc.customer360', '客户 360°', 'Customer 360°')}</p>
      <div className="flex items-center gap-3 mb-3">
        <div className="w-10 h-10 rounded-full bg-primary-100 dark:bg-primary-800 text-primary-700 dark:text-primary-100 flex items-center justify-center text-sm font-bold">
          {initials}
        </div>
        <div className="flex-1 min-w-0">
          <div className="flex items-center gap-2 flex-wrap">
            <span className="text-sm font-medium text-surface-ink truncate">{customer.name || customer.customerNo}</span>
            {customer.tier && <Badge tone="info" size="sm">{customer.tier}</Badge>}
          </div>
          <div className="text-xs text-surface-muted">{customer.phone || customer.email || '—'}</div>
        </div>
      </div>
      <div className="grid grid-cols-2 gap-2 text-xs">
        <div className="p-2 rounded bg-surface-subtle">
          <div className="text-[10px] text-surface-muted">{tx('oc.orderCount', '订单数', 'Orders')}</div>
          <div className="font-medium text-surface-ink">{orderStats?.count ?? 0}</div>
        </div>
        <div className="p-2 rounded bg-surface-subtle">
          <div className="text-[10px] text-surface-muted">{tx('oc.lifetimeValue', '累计消费', 'Lifetime value')}</div>
          <div className="font-medium text-surface-ink">{formatMoney(orderStats?.totalSpent ?? 0, 'CNY')}</div>
        </div>
        <div className="p-2 rounded bg-surface-subtle">
          <div className="text-[10px] text-surface-muted">{tx('oc.lastOrderAt', '最近订单', 'Last order')}</div>
          <div className="font-medium text-surface-ink">{formatDateTime(orderStats?.lastOrderAt)}</div>
        </div>
        <div className="p-2 rounded bg-surface-subtle">
          <div className="text-[10px] text-surface-muted">{tx('oc.lastOrderStatus', '订单状态', 'Last order status')}</div>
          <div className="font-medium text-surface-ink">{orderStats?.lastOrderStatus ? <StatusPill category="order" status={orderStats.lastOrderStatus} size="sm" /> : '—'}</div>
        </div>
      </div>
      {recentOrders.length > 0 && (
        <div className="mt-2 pt-2 border-t border-surface-border">
          <p className="text-[10px] text-surface-muted mb-1">{tx('oc.recentOrders', '近期订单', 'Recent orders')}</p>
          <div className="space-y-1">
            {recentOrders.map((o: any, idx: number) => (
              <div key={o.orderNo ?? idx} className="flex items-center justify-between gap-2 text-xs">
                <span className="text-surface-secondary font-mono truncate">{o.orderNo}</span>
                <StatusPill category="order" status={o.status} size="sm" />
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  )
}

type TransitionState = { ticket: any; targetStatus: string; fromDrawer: boolean }
type LinkedDocState = { type: 'RETURN' | 'EXCHANGE' }
type CreateErrors = Record<string, string>

export default function AfterSalesTab() {
  const { t } = useTranslation()
  const tx = useTx()
  const statusLabel = useStatusLabel()
  const qc = useQueryClient()
  const navigate = useNavigate()
  const location = useLocation()
  const canHandle = usePermission('oc:care:handle')
  const [page, setPage] = useState(1)
  const [selectedIds, setSelectedIds] = useState<Set<number>>(new Set())
  const [detailTicket, setDetailTicket] = useState<any>(null)
  const [statusFilter, setStatusFilter] = useState('')
  const [searchInput, setSearchInput] = useState('')
  const [searchQuery, setSearchQuery] = useState('')
  const [createOpen, setCreateOpen] = useState(false)
  const [createErrors, setCreateErrors] = useState<CreateErrors>({})
  const [commentText, setCommentText] = useState('')
  const [batchAssignOpen, setBatchAssignOpen] = useState(false)
  const [assignName, setAssignName] = useState('')
  const [assignError, setAssignError] = useState<string | null>(null)
  const [transitionState, setTransitionState] = useState<TransitionState | null>(null)
  const [transitionReason, setTransitionReason] = useState('')
  const [transitionError, setTransitionError] = useState<string | null>(null)
  const [batchBusy, setBatchBusy] = useState(false)
  const [linkedDoc, setLinkedDoc] = useState<LinkedDocState | null>(null)
  const [linkedDocError, setLinkedDocError] = useState<string | null>(null)
  const pageSize = 10

  const ticketsQuery = useQuery({
    queryKey: ['careTickets', page, pageSize, statusFilter, searchQuery],
    queryFn: () => afterSalesApi.list({ page: page - 1, size: pageSize, status: statusFilter || undefined, search: searchQuery || undefined }),
    retry: false,
  })
  const tickets = ticketsQuery.data?.data || []
  const total = ticketsQuery.data?.total || 0

  useEffect(() => {
    const params = new URLSearchParams(location.search)
    const detailId = params.get('detailId')
    if (detailId && tickets.length > 0) {
      const tk = tickets.find((item: any) => String(item.id) === detailId)
      if (tk) setDetailTicket(tk)
    }
  }, [location.search, tickets])

  // SLA estimate is explicitly a frontend rule, not server SLA metadata.
  const getSlaDeadline = (tk: any) => {
    const created = tk.createdAt ? new Date(tk.createdAt).getTime() : Date.now()
    const hours = tk.priority === 'P0' ? 4 : tk.priority === 'P1' ? 24 : 72
    return created + hours * 3600 * 1000
  }
  const isOverdue = (tk: any) => {
    if (['Closed', 'Resolved', 'Cancelled'].includes(tk.status)) return false
    return Date.now() > getSlaDeadline(tk)
  }
  const isNearOverdue = (tk: any) => {
    if (['Closed', 'Resolved', 'Cancelled'].includes(tk.status)) return false
    const remaining = getSlaDeadline(tk) - Date.now()
    return remaining > 0 && remaining < 2 * 3600 * 1000
  }

  const transitionMut = useMutation({
    mutationFn: async ({ ticket, targetStatus, reason }: { ticket: any; targetStatus: string; reason?: string; fromDrawer?: boolean }) => {
      const result = await afterSalesApi.batchUpdateStatus([ticket.id], targetStatus)
      if (targetStatus === 'Closed' && reason?.trim()) {
        try {
          await afterSalesApi.addComment(ticket.id, { content: `[${tx('oc.closeReason', '关闭原因', 'Close reason')}] ${reason.trim()}` })
        } catch {
          // status transition already succeeded; comment persistence failure should not hide that
        }
      }
      return result
    },
    onSuccess: (_data, variables) => {
      qc.invalidateQueries({ queryKey: ['careTickets'] })
      toast.success(t('oc.statusUpdated'))
      if (variables.targetStatus === 'Closed') qc.invalidateQueries({ queryKey: ['careTicketComments'] })
      setTransitionState(null)
      setTransitionReason('')
      setTransitionError(null)
      if (variables.fromDrawer) setDetailTicket(null)
    },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'common.updateFailed')
      setTransitionError(msg)
      toast.error(msg)
    },
  })

  const assignMut = useMutation({
    mutationFn: ({ ids, assignedTo }: { ids: number[]; assignedTo: string }) =>
      Promise.all(ids.map((id) => afterSalesApi.update(id, { assignedTo }))),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['careTickets'] })
      toast.success(tx('oc.assignedUpdated', '指派已更新', 'Assignment updated'))
      setSelectedIds(new Set())
      setBatchAssignOpen(false)
      setAssignName('')
      setAssignError(null)
    },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'common.updateFailed')
      setAssignError(msg)
      toast.error(msg)
    },
  })

  const linkedOrderQuery = useQuery({
    queryKey: ['linked-order-lookup', detailTicket?.orderNo, detailTicket?.customerId, linkedDoc?.type],
    queryFn: () => lookupOrderForReturn(String(detailTicket.orderNo), detailTicket.customerId != null ? String(detailTicket.customerId) : undefined),
    enabled: !!linkedDoc && !!detailTicket?.orderNo,
    retry: false,
  })

  const createLinkedDocMut = useMutation({
    mutationFn: (body: any) => returnApi.create(body),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['returns'] })
      qc.invalidateQueries({ queryKey: ['returnSummary'] })
      toast.success(t('oc.linkedDocCreated'))
      setLinkedDoc(null)
      setLinkedDocError(null)
    },
    onError: (err: any) => {
      const msg = apiErrorMessage(err, t, 'oc.linkedDocCreateFailed')
      setLinkedDocError(msg)
      toast.error(msg)
    },
  })

  const createTicketMut = useMutation({
    mutationFn: (body: any) => afterSalesApi.create(body),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['careTickets'] })
      toast.success(t('oc.ticketCreated'))
      setCreateOpen(false)
      setCreateErrors({})
    },
    onError: (err: any) => {
      toast.error(apiErrorMessage(err, t, 'oc.ticketCreateFailed'))
    },
  })

  const commentsQuery = useQuery({
    queryKey: ['careTicketComments', detailTicket?.id],
    queryFn: () => afterSalesApi.listComments(detailTicket.id),
    enabled: !!detailTicket?.id,
    retry: false,
  })
  const comments = commentsQuery.data || []

  const addCommentMut = useMutation({
    mutationFn: ({ id, content }: { id: number; content: string }) => afterSalesApi.addComment(id, { content }),
    onSuccess: () => {
      setCommentText('')
      commentsQuery.refetch()
      toast.success(t('oc.commentAdded'))
    },
    onError: (err: any) => {
      toast.error(apiErrorMessage(err, t, 'oc.commentAddFailed'))
    },
  })

  const toggleSelect = (id: number) => {
    const next = new Set(selectedIds)
    if (next.has(id)) next.delete(id)
    else next.add(id)
    setSelectedIds(next)
  }

  const toggleSelectAll = () => {
    if (selectedIds.size === tickets.length) setSelectedIds(new Set())
    else setSelectedIds(new Set(tickets.map((tk: any) => tk.id)))
  }

  const openTransition = (ticket: any, targetStatus: string, fromDrawer: boolean) => {
    if (!canHandle) return
    const allowed = ALLOWED_TRANSITIONS[ticket.status] || []
    if (!allowed.includes(targetStatus)) {
      toast.error(t('oc.invalidTransition'))
      return
    }
    setTransitionReason('')
    setTransitionError(null)
    setTransitionState({ ticket, targetStatus, fromDrawer })
  }

  const confirmTransition = () => {
    if (!transitionState) return
    if (transitionState.targetStatus === 'Closed' && !transitionReason.trim()) {
      setTransitionError(tx('oc.closeReasonRequired', '关闭原因必填', 'Close reason is required'))
      return
    }
    transitionMut.mutate({
      ticket: transitionState.ticket,
      targetStatus: transitionState.targetStatus,
      reason: transitionState.targetStatus === 'Closed' ? transitionReason.trim() : undefined,
      fromDrawer: transitionState.fromDrawer,
    } as any)
  }

  const handleBatchTransition = (targetStatus: string) => {
    if (!canHandle || selectedIds.size === 0 || !targetStatus) return
    const ids = Array.from(selectedIds)
    const firstTicket = tickets.find((tk: any) => ids.includes(tk.id))
    if (!firstTicket) return
    // Reuse the controlled transition confirmation flow for the first selected ticket while submitting the batch.
    setTransitionReason('')
    setTransitionError(null)
    setTransitionState({ ticket: { ...firstTicket, __batchIds: ids, __batchCount: ids.length }, targetStatus, fromDrawer: false })
  }

  const submitBatchTransition = async () => {
    if (!transitionState?.ticket?.__batchIds) return
    const ids: number[] = transitionState.ticket.__batchIds
    if (transitionState.targetStatus === 'Closed' && !transitionReason.trim()) {
      setTransitionError(tx('oc.closeReasonRequired', '关闭原因必填', 'Close reason is required'))
      return
    }
    setBatchBusy(true)
    try {
      await afterSalesApi.batchUpdateStatus(ids, transitionState.targetStatus)
      if (transitionState.targetStatus === 'Closed' && transitionReason.trim()) {
        const note = `[${tx('oc.closeReason', '关闭原因', 'Close reason')}] ${transitionReason.trim()}`
        await Promise.all(ids.map((id) => afterSalesApi.addComment(id, { content: note }).catch(() => undefined)))
        qc.invalidateQueries({ queryKey: ['careTicketComments'] })
      }
      qc.invalidateQueries({ queryKey: ['careTickets'] })
      toast.success(t('oc.statusUpdated'))
      setSelectedIds(new Set())
      setTransitionState(null)
      setTransitionReason('')
      setTransitionError(null)
    } catch (err: any) {
      const msg = apiErrorMessage(err, t, 'common.updateFailed')
      setTransitionError(msg)
      toast.error(msg)
    } finally {
      setBatchBusy(false)
    }
  }

  const transitionBusy = transitionMut.isPending || batchBusy
  const isBatchTransition = Array.isArray(transitionState?.ticket?.__batchIds)

  const openDetail = (r: any) => {
    setDetailTicket(r)
    setLinkedDoc(null)
    setLinkedDocError(null)
  }

  const orderSearchLink = (orderNo: string) => {
    navigate(`/oc/orders/${encodeURIComponent(orderNo)}`, {
      state: { from: location.pathname + location.search },
    })
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-surface-border bg-surface-card px-3 py-2 text-xs">
        <span className="text-surface-secondary" role="status">
          {tx('oc.careServerTotalPrefix', '当前筛选共', 'Filtered total:')} <strong className="text-surface-ink">{total}</strong> {tx('oc.careServerTotalSuffix', '个工单（服务端总数，不随分页变化）', 'ticket(s) (server total, stable across pages)')}
        </span>
        <span className="text-surface-muted">
          {tx('oc.slaEstimateNote', 'SLA 列为前端按优先级估算（P0 4h / P1 24h / P2 72h），非服务端 SLA 截止时间。', 'SLA column is a frontend estimate by priority (P0 4h / P1 24h / P2 72h), not a server SLA deadline.')}
        </span>
      </div>

      {!canHandle && (
        <div role="status" className="rounded-lg border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
          {tx('oc.careReadOnlyHint', '当前角色只读：需要 oc:care:handle 才能审批、预约取件、收货或质检。', 'Read-only: oc:care:handle is required to approve, schedule pickup, receive or inspect.')}
        </div>
      )}

      <div className="flex flex-col gap-2 lg:flex-row lg:items-end lg:justify-between">
        <div className="flex flex-wrap items-end gap-2">
          <div className="w-full sm:w-44">
            <Select
              label={t('oc.status')}
              aria-label={tx('oc.filterByStatus', '按状态筛选', 'Filter by status')}
              value={statusFilter}
              onChange={(value) => { setStatusFilter(value); setPage(1) }}
              options={[
                { value: '', label: t('oc.allStatus') },
                ...ALL_STATUSES.map((s) => ({ value: s, label: statusLabel('care', s) })),
              ]}
            />
          </div>
          <div className="w-full sm:w-72">
            <Input
              label={t('common.search')}
              aria-label={tx('oc.searchTicketsAria', '搜索工单号、订单号或主题', 'Search ticket, order or subject')}
              value={searchInput}
              onChange={(e) => setSearchInput(e.target.value)}
              onKeyDown={(e) => { if (e.key === 'Enter') { setSearchQuery(searchInput.trim()); setPage(1) } }}
              placeholder={t('oc.searchPlaceholder')}
            />
          </div>
          <Button size="sm" variant="secondary" onClick={() => { setSearchQuery(searchInput.trim()); setPage(1) }}>
            <Search className="w-3.5 h-3.5" aria-hidden="true" />
            {t('common.search')}
          </Button>
          {searchInput && (
            <Button size="sm" variant="ghost" onClick={() => { setSearchInput(''); setSearchQuery(''); setPage(1) }}>{t('common.clear')}</Button>
          )}
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {canHandle && (
            <Button size="sm" onClick={() => { setCreateErrors({}); setCreateOpen(true) }}>
              <Plus className="w-3.5 h-3.5" aria-hidden="true" />
              {t('common.add')}
            </Button>
          )}
          <Button size="sm" variant="ghost" onClick={() => ticketsQuery.refetch()} loading={ticketsQuery.isFetching}>
            {t('common.refresh')}
          </Button>
        </div>
      </div>

      {selectedIds.size > 0 && canHandle && (
        <div className="flex flex-wrap items-center gap-3 rounded-lg border border-primary-200 dark:border-primary-700 bg-primary-50 dark:bg-primary-900/30 px-3 py-2">
          <span className="text-sm font-medium text-primary-800 dark:text-primary-100">
            {tx('oc.selectedCountPrefix', '已选择', 'Selected')} {selectedIds.size} {tx('oc.selectedCountSuffix', '项', 'item(s)')}
          </span>
          <div className="w-48">
            <select
              aria-label={t('oc.batchTransition')}
              className="w-full min-h-[36px] text-sm border border-surface-border rounded-lg px-2 py-1 bg-surface-card text-surface-ink"
              defaultValue=""
              onChange={(e) => { if (e.target.value) { handleBatchTransition(e.target.value); e.target.value = '' } }}
            >
              <option value="">{t('oc.batchTransition')}</option>
              {ALL_STATUSES.map((s) => <option key={s} value={s}>{statusLabel('care', s)}</option>)}
            </select>
          </div>
          <Button size="sm" variant="secondary" onClick={() => { setAssignName(''); setAssignError(null); setBatchAssignOpen(true) }}>
            {tx('oc.batchAssign', '批量指派', 'Batch assign')}
          </Button>
          <Button size="sm" variant="ghost" className="ml-auto" onClick={() => setSelectedIds(new Set())}>
            {t('oc.clearSelection')}
          </Button>
        </div>
      )}

      <DataTable
        columns={[
          {
            title: (
              <input
                type="checkbox"
                aria-label={t('oc.selectAll')}
                checked={selectedIds.size === tickets.length && tickets.length > 0}
                onChange={toggleSelectAll}
                onClick={(e) => e.stopPropagation()}
                className="w-4 h-4 rounded border-surface-border-strong"
              />
            ),
            key: 'checkbox',
            width: 40,
            render: (_: any, r: any) => (
              <input
                type="checkbox"
                aria-label={`${tx('oc.selectTicket', '选择工单', 'Select ticket')} ${r.ticketNo}`}
                checked={selectedIds.has(r.id)}
                onChange={() => toggleSelect(r.id)}
                onClick={(e) => e.stopPropagation()}
                className="w-4 h-4 rounded border-surface-border-strong"
              />
            ),
          },
          { title: t('oc.ticketNo'), key: 'ticketNo', dataIndex: 'ticketNo', render: (v: string) => <span className="font-mono text-xs font-medium text-surface-ink break-all">{v}</span> },
          {
            title: t('oc.orderNo'),
            key: 'orderNo',
            dataIndex: 'orderNo',
            render: (v: string) =>
              v ? (
                <button
                  type="button"
                  className="text-primary-700 dark:text-status-info hover:underline text-xs font-mono break-all text-left"
                  onClick={(e) => { e.stopPropagation(); orderSearchLink(v) }}
                >
                  {v}
                </button>
              ) : '—',
          },
          { title: t('oc.customerId'), key: 'customerId', dataIndex: 'customerId', render: (v: string) => <span className="text-xs break-all">{v || '—'}</span> },
          { title: t('oc.type'), key: 'type', dataIndex: 'type', render: (v: string) => <span className="text-xs text-surface-secondary">{t(`oc.${v}`, { defaultValue: v })}</span> },
          { title: t('oc.priority'), key: 'priority', dataIndex: 'priority', render: (v: string) => <Badge tone={v === 'P0' ? 'danger' : v === 'P1' ? 'warning' : 'default'} size="sm">{v}</Badge> },
          { title: t('oc.status'), key: 'status', dataIndex: 'status', render: (v: string) => <StatusPill category="care" status={v} size="sm" /> },
          {
            title: tx('oc.slaEstimatedColumn', 'SLA（前端估算）', 'SLA (frontend estimate)'),
            key: 'sla',
            render: (_: any, r: any) => {
              if (isOverdue(r)) return <Badge tone="danger" size="sm">{tx('oc.slaOverdueEstimated', '已超时（估算）', 'Overdue (est.)')}</Badge>
              if (isNearOverdue(r)) return <Badge tone="warning" size="sm">{tx('oc.slaNearOverdueEstimated', '即将超时（估算）', 'Near due (est.)')}</Badge>
              return <span className="text-xs text-surface-muted">—</span>
            },
          },
          { title: t('oc.assignedTo'), key: 'assignedTo', dataIndex: 'assignedTo', render: (v?: string) => <span className="text-xs text-surface-secondary break-all">{v || t('oc.unassigned')}</span> },
          {
            title: t('common.actions'),
            key: 'actions',
            render: (_: any, r: any) => {
              const allowedTargets = ALLOWED_TRANSITIONS[r.status] || []
              if (!canHandle || allowedTargets.length === 0) return <span className="text-xs text-surface-muted">—</span>
              return (
                <select
                  aria-label={`${t('oc.transitionTo')} ${r.ticketNo}`}
                  value=""
                  onClick={(e) => e.stopPropagation()}
                  onChange={(e) => {
                    e.stopPropagation()
                    const target = e.target.value
                    e.target.value = ''
                    if (target) openTransition(r, target, false)
                  }}
                  className="max-w-[150px] min-h-[36px] text-xs border border-surface-border rounded-lg px-2 py-1 bg-surface-card text-surface-ink"
                >
                  <option value="">{t('oc.transitionTo')}</option>
                  {allowedTargets.map((target) => (
                    <option key={target} value={target}>{statusLabel('care', target)}</option>
                  ))}
                </select>
              )
            },
          },
        ]}
        dataSource={tickets}
        rowKey="id"
        loading={ticketsQuery.isLoading}
        error={ticketsQuery.isError ? apiErrorMessage(ticketsQuery.error, t, tx('oc.ticketsLoadFailed', '售后工单加载失败', 'Failed to load care tickets')) : null}
        onRetry={() => ticketsQuery.refetch()}
        onRowClick={openDetail}
        rowLabel={(r: any) => `${t('oc.ticketDetail')} ${r.ticketNo || ''}`}
        rowClassName={(r: any) => (isOverdue(r) ? 'bg-status-error-bg/40' : isNearOverdue(r) ? 'bg-status-warning-bg/40' : '')}
        empty={
          <EmptyState
            variant="empty"
            compact
            title={t('oc.noTickets')}
            description={t('oc.createFirstTicketHint')}
          />
        }
        pagination={{ current: page, pageSize, total, onChange: setPage }}
      />

      <Drawer
        open={!!detailTicket}
        onClose={() => setDetailTicket(null)}
        title={detailTicket?.ticketNo || t('oc.ticketDetail')}
        width={720}
      >
        {detailTicket && (
          <div className="space-y-5">
            <div className="flex items-start gap-4">
              <div className="flex-1 min-w-0">
                <div className="flex items-center gap-2 flex-wrap mb-2">
                  <StatusPill category="care" status={detailTicket.status} size="sm" />
                  <Badge tone={detailTicket.priority === 'P0' ? 'danger' : detailTicket.priority === 'P1' ? 'warning' : 'default'} size="sm">{detailTicket.priority}</Badge>
                  <span className="text-xs text-surface-muted">{t(`oc.${detailTicket.type}`, { defaultValue: detailTicket.type })}</span>
                  {detailTicket.syncState && <Badge tone={detailTicket.syncState === 'SYNCED' ? 'success' : detailTicket.syncState === 'DIFF' ? 'danger' : detailTicket.syncState === 'FAILED' ? 'danger' : 'warning'} size="sm">{detailTicket.syncState}</Badge>}
                </div>
                <h4 className="text-base font-semibold text-surface-ink break-words">{detailTicket.subject}</h4>
                <p className="text-xs text-surface-muted mt-1 break-words">{detailTicket.description}</p>
              </div>
            </div>

            {canHandle && (
              <div className="flex items-center gap-2 flex-wrap">
                <span className="text-xs text-surface-muted mr-1">{t('oc.quickActions')}:</span>
                {(ALLOWED_TRANSITIONS[detailTicket.status] || []).map((target) => (
                  <Button
                    key={target}
                    size="sm"
                    variant="secondary"
                    onClick={() => openTransition(detailTicket, target, true)}
                    disabled={transitionBusy}
                  >
                    {statusLabel('care', target)}
                  </Button>
                ))}
              </div>
            )}

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <DetailItem icon={<Hash className="w-3.5 h-3.5" />} label={t('oc.order')} value={
                detailTicket.orderNo ? (
                  <button type="button" className="text-primary-700 dark:text-status-info hover:underline text-xs font-mono break-all text-left" onClick={() => orderSearchLink(detailTicket.orderNo)}>{detailTicket.orderNo}</button>
                ) : undefined
              } />
              <DetailItem icon={<User className="w-3.5 h-3.5" />} label={t('oc.assigned')} value={detailTicket.assignedTo || t('oc.unassigned')} />
              <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.createdAt')} value={formatDateTime(detailTicket.createdAt)} />
              <DetailItem icon={<Calendar className="w-3.5 h-3.5" />} label={t('oc.updatedAt')} value={formatDateTime(detailTicket.updatedAt)} />
              <DetailItem icon={<FileText className="w-3.5 h-3.5" />} label={t('oc.returnReason')} value={detailTicket.returnReason} />
              <DetailItem icon={<ShieldAlert className="w-3.5 h-3.5" />} label={t('oc.refundStatus')} value={detailTicket.refundStatus || tx('oc.notProvidedShort', '—', '—')} />
            </div>

            {detailTicket.syncDiffs && detailTicket.syncDiffs.length > 0 && (
              <div>
                <p className="text-sm font-semibold text-surface-ink mb-2">
                  {t('oc.syncDiffs')} <span className="text-xs font-normal text-surface-muted ml-1">{t('oc.diffFieldCount', { count: detailTicket.syncDiffs.length })}</span>
                </p>
                <div className="space-y-2">
                  {detailTicket.syncDiffs.map((diff: any, idx: number) => (
                    <div key={idx} className={`border rounded-lg p-3 ${diff.severity === 'HIGH' ? 'border-status-error-border bg-status-error-bg/40' : diff.severity === 'MEDIUM' ? 'border-status-warning-border bg-status-warning-bg/40' : 'border-surface-border bg-surface-subtle'}`}>
                      <div className="flex items-center justify-between gap-2 mb-2">
                        <span className="text-xs font-semibold text-surface-ink px-1.5 py-0.5 bg-surface-card border border-surface-border rounded">{diff.field}</span>
                        <Badge tone={diff.severity === 'HIGH' ? 'danger' : diff.severity === 'MEDIUM' ? 'warning' : 'default'} size="sm">{diff.severity}</Badge>
                      </div>
                      <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 text-xs">
                        <div className="p-2 rounded bg-surface-card border border-surface-border">
                          <div className="text-[10px] text-surface-muted mb-1">{t('oc.crmValue')}</div>
                          <div className="text-surface-secondary line-through decoration-status-error">{diff.crmValue || '—'}</div>
                        </div>
                        <div className="p-2 rounded bg-surface-card border border-surface-border">
                          <div className="text-[10px] text-surface-muted mb-1">{t('oc.ceValue')}</div>
                          <div className="text-status-success font-medium">{diff.ceValue || '—'}</div>
                        </div>
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            )}

            {detailTicket.syncState === 'DIFF' && (!detailTicket.syncDiffs || detailTicket.syncDiffs.length === 0) && (
              <div className="p-3 rounded-lg bg-status-warning-bg border border-status-warning-border text-xs text-status-warning">
                <p className="font-semibold mb-1">{t('oc.diffDetected')}</p>
                <p>{t('oc.diffNoDetail')}</p>
              </div>
            )}

            <Customer360Card ticketId={detailTicket.id} />

            <div className="border border-surface-border rounded-lg p-3">
              <p className="text-sm font-semibold text-surface-ink mb-2">{t('oc.comments')} <span className="text-xs font-normal text-surface-muted">({comments.length})</span></p>
              {commentsQuery.isError ? (
                <div role="alert" className="text-xs text-status-error flex items-center justify-between gap-2 mb-2">
                  <span>{apiErrorMessage(commentsQuery.error, t, tx('oc.commentsLoadFailed', '评论加载失败', 'Failed to load comments'))}</span>
                  <Button size="sm" variant="secondary" onClick={() => commentsQuery.refetch()}>{t('common.retry')}</Button>
                </div>
              ) : (
                <div className="space-y-2 max-h-48 overflow-y-auto mb-3">
                  {commentsQuery.isLoading && <p className="text-xs text-surface-muted">{t('common.loading')}</p>}
                  {!commentsQuery.isLoading && comments.length === 0 && <p className="text-xs text-surface-muted">{t('oc.noComments')}</p>}
                  {comments.map((c: any) => (
                    <div key={c.id} className="bg-surface-subtle rounded p-2 text-xs">
                      <div className="flex items-center gap-2 mb-1">
                        <span className="font-medium text-surface-secondary">{c.author || '—'}</span>
                        <span className="text-surface-muted">{formatDateTime(c.createdAt)}</span>
                      </div>
                      <div className="text-surface-secondary break-words">{c.content}</div>
                    </div>
                  ))}
                </div>
              )}
              {canHandle && (
                <div className="flex items-center gap-2">
                  <Input
                    aria-label={t('oc.commentPlaceholder')}
                    value={commentText}
                    onChange={(e) => setCommentText(e.target.value)}
                    onKeyDown={(e) => { if (e.key === 'Enter' && commentText.trim()) addCommentMut.mutate({ id: detailTicket.id, content: commentText.trim() }) }}
                    placeholder={t('oc.commentPlaceholder')}
                    className="flex-1"
                    disabled={addCommentMut.isPending}
                  />
                  <Button
                    size="sm"
                    disabled={!commentText.trim()}
                    loading={addCommentMut.isPending}
                    onClick={() => addCommentMut.mutate({ id: detailTicket.id, content: commentText.trim() })}
                  >
                    {t('common.send')}
                  </Button>
                </div>
              )}
            </div>

            {canHandle && (
              <div className="border border-surface-border rounded-lg p-3">
                <div className="flex flex-wrap items-center justify-between gap-2 mb-2">
                  <p className="text-sm font-semibold text-surface-ink">{t('oc.linkedDocuments')}</p>
                  <Button size="sm" variant="ghost" onClick={() => navigate('/oc/aftersales?tab=returns')}>
                    {tx('oc.viewReturns', '查看退换货列表', 'View returns')}
                  </Button>
                </div>
                <p className="text-xs text-surface-muted mb-2">
                  {tx('oc.linkedDocHonestHint', '此处仅登记退货/换货申请，不触发 Saga、不执行退款；将按订单号查询真实订单。', 'This only registers a return/exchange request; it does not trigger a saga or refund and looks up the real order by order number.')}
                </p>
                <div className="flex items-center gap-2 flex-wrap">
                  <Button size="sm" variant="secondary" onClick={() => { setLinkedDocError(null); setLinkedDoc({ type: 'RETURN' }) }}>
                    {t('oc.createReturn')}
                  </Button>
                  <Button size="sm" variant="secondary" onClick={() => { setLinkedDocError(null); setLinkedDoc({ type: 'EXCHANGE' }) }}>
                    {t('oc.createExchange')}
                  </Button>
                </div>
              </div>
            )}
          </div>
        )}
      </Drawer>

      {/* Linked doc confirm modal */}
      <Modal
        open={!!linkedDoc && !!detailTicket}
        onClose={() => !createLinkedDocMut.isPending && setLinkedDoc(null)}
        title={linkedDoc?.type === 'RETURN' ? t('oc.confirmCreateReturn') : t('oc.confirmCreateExchange')}
        size="md"
        busy={createLinkedDocMut.isPending}
      >
        {detailTicket && linkedDoc && (
          <div className="space-y-3">
            {linkedDocError && (
              <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{linkedDocError}</div>
            )}
            <div className="rounded-lg border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info">
              {tx('oc.linkedDocNoSagaHint', '仅登记退货/换货申请，不触发退换货 Saga，也不执行退款。', 'This only registers the return/exchange request; it does not trigger a return saga or execute a refund.')}
            </div>
            <div className="space-y-1 text-sm">
              <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.ticketNo')}</span><span className="font-mono text-xs">{detailTicket.ticketNo}</span></div>
              <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.orderNo')}</span><span className="font-mono text-xs">{detailTicket.orderNo}</span></div>
              <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.customerId')}</span><span className="text-xs">{detailTicket.customerId || '—'}</span></div>
              <div className="flex justify-between gap-3"><span className="text-surface-muted">{t('oc.type')}</span><span className="text-xs">{linkedDoc.type === 'RETURN' ? t('oc.return') : t('oc.exchange')}</span></div>
            </div>
            {linkedOrderQuery.isLoading ? (
              <p className="text-xs text-surface-muted">{t('common.loading')}</p>
            ) : linkedOrderQuery.isError ? (
              <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
                {tx('oc.orderLookupFailedForReturn', '无法查询到真实订单，已阻止使用工单 ID 创建退货单。', 'Could not resolve the real order; creating a return with the ticket id is blocked.')}
              </div>
            ) : linkedOrderQuery.data ? (
              <div className="rounded-lg border border-surface-border bg-surface-subtle p-3 grid grid-cols-2 gap-2 text-xs">
                <div><div className="text-surface-muted">{t('oc.orderId')}</div><div className="font-mono text-surface-ink break-all">{linkedOrderQuery.data.orderId}</div></div>
                <div><div className="text-surface-muted">{t('oc.customerId')}</div><div className="text-surface-ink break-all">{linkedOrderQuery.data.customerId}</div></div>
                <div><div className="text-surface-muted">{tx('oc.currency', '币种', 'Currency')}</div><div className="text-surface-ink">{linkedOrderQuery.data.currency}</div></div>
                <div><div className="text-surface-muted">{tx('oc.refundableAmount', '可退金额', 'Refundable amount')}</div><div className="font-medium text-surface-ink">{formatMoney(linkedOrderQuery.data.totalAmount, linkedOrderQuery.data.currency)}</div></div>
              </div>
            ) : null}
            <div className="flex justify-end gap-2 pt-2">
              <Button size="sm" variant="ghost" onClick={() => setLinkedDoc(null)} disabled={createLinkedDocMut.isPending}>{t('common.cancel')}</Button>
              <Button
                size="sm"
                loading={createLinkedDocMut.isPending}
                disabled={!linkedOrderQuery.data || linkedOrderQuery.isLoading}
                onClick={() => {
                  const order = linkedOrderQuery.data
                  if (!order) return
                  setLinkedDocError(null)
                  createLinkedDocMut.mutate({
                    orderNo: order.orderNo,
                    orderId: order.orderId,
                    customerId: order.customerId,
                    returnType: linkedDoc.type,
                    reason: detailTicket.subject || tx('oc.afterSalesLinkedDocReason', '售后创建退换货申请', 'after-sales return/exchange request'),
                    refundAmount: order.totalAmount,
                  })
                }}
              >
                {tx('oc.registerReturn', '登记退货/换货申请', 'Register return/exchange')}
              </Button>
            </div>
          </div>
        )}
      </Modal>

      {/* Batch assign modal: controlled submit, no per-keystroke mutation */}
      <Modal
        open={batchAssignOpen}
        onClose={() => !assignMut.isPending && setBatchAssignOpen(false)}
        title={t('oc.batchAssign')}
        size="sm"
        busy={assignMut.isPending}
      >
        <div className="space-y-3">
          {assignError && (
            <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{assignError}</div>
          )}
          <p className="text-xs text-surface-muted">
            {t('oc.batchAssignDesc', { count: selectedIds.size })}
          </p>
          <Input
            label={t('oc.assignedTo')}
            value={assignName}
            onChange={(e) => { setAssignName(e.target.value); setAssignError(null) }}
            placeholder={t('oc.assigneePlaceholder')}
            required
            disabled={assignMut.isPending}
            hint={tx('oc.batchAssignHint', '将把完整姓名一次提交给所有选中工单。', 'The complete assignee name is submitted once for all selected tickets.')}
          />
          <div className="flex justify-end gap-2">
            <Button variant="ghost" onClick={() => setBatchAssignOpen(false)} disabled={assignMut.isPending}>{t('common.cancel')}</Button>
            <Button
              loading={assignMut.isPending}
              disabled={!assignName.trim()}
              onClick={() => {
                const name = assignName.trim()
                if (!name) {
                  setAssignError(tx('oc.assigneeRequired', '请输入指派对象姓名', 'Assignee name is required'))
                  return
                }
                assignMut.mutate({ ids: Array.from(selectedIds), assignedTo: name })
              }}
            >
              {t('common.confirm')}
            </Button>
          </div>
        </div>
      </Modal>

      {/* Create ticket modal */}
      <Modal
        open={createOpen}
        onClose={() => { if (!createTicketMut.isPending) { setCreateOpen(false); setCreateErrors({}) } }}
        title={t('oc.createTicket')}
        size="md"
        busy={createTicketMut.isPending}
      >
        <form
          onSubmit={(e) => {
            e.preventDefault()
            const fd = new FormData(e.currentTarget)
            const orderNo = String(fd.get('orderNo') || '')
            const customerId = String(fd.get('customerId') || '')
            const subject = String(fd.get('subject') || '')
            const errors: CreateErrors = {}
            if (!orderNo.trim()) errors.orderNo = t('oc.orderNoRequired')
            if (!customerId.trim()) errors.customerId = t('oc.customerIdRequired')
            if (!subject.trim()) errors.subject = t('oc.subjectRequired')
            if (subject.length > 100) errors.subject = t('oc.subjectTooLong')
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
              assignedTo: String(fd.get('assignedTo') || '').trim(),
              status: 'Open',
            })
          }}
          className="space-y-4"
        >
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <Input
              name="orderNo"
              label={t('oc.orderNo')}
              required
              error={createErrors.orderNo}
              onChange={() => setCreateErrors((prev) => ({ ...prev, orderNo: '' }))}
              disabled={createTicketMut.isPending}
            />
            <Input
              name="customerId"
              label={t('oc.customerId')}
              required
              error={createErrors.customerId}
              onChange={() => setCreateErrors((prev) => ({ ...prev, customerId: '' }))}
              disabled={createTicketMut.isPending}
            />
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <Select
              name="type"
              label={t('oc.type')}
              defaultValue="RETURN"
              options={[
                { value: 'RETURN', label: t('oc.return') },
                { value: 'EXCHANGE', label: t('oc.exchange') },
                { value: 'REFUND', label: t('oc.refund') },
                { value: 'COMPLAINT', label: t('oc.complaint') },
              ]}
              disabled={createTicketMut.isPending}
            />
            <Select
              name="priority"
              label={t('oc.priority')}
              defaultValue="P2"
              options={[
                { value: 'P0', label: `P0 - ${t('oc.urgent')}` },
                { value: 'P1', label: `P1 - ${t('oc.high')}` },
                { value: 'P2', label: `P2 - ${t('oc.normal')}` },
              ]}
              disabled={createTicketMut.isPending}
            />
          </div>
          <Input
            name="subject"
            label={t('oc.subject')}
            required
            maxLength={100}
            error={createErrors.subject}
            onChange={() => setCreateErrors((prev) => ({ ...prev, subject: '' }))}
            disabled={createTicketMut.isPending}
          />
          <TextArea name="description" label={t('oc.description')} rows={3} disabled={createTicketMut.isPending} />
          <Input name="assignedTo" label={t('oc.assignedTo')} placeholder={t('oc.assigneePlaceholder')} disabled={createTicketMut.isPending} />
          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="ghost" onClick={() => { setCreateOpen(false); setCreateErrors({}) }} disabled={createTicketMut.isPending}>{t('common.cancel')}</Button>
            <Button type="submit" loading={createTicketMut.isPending}>{t('common.save')}</Button>
          </div>
        </form>
      </Modal>

      <ConfirmDialog
        open={!!transitionState}
        title={
          isBatchTransition
            ? t('oc.batchUpdateStatusTitle')
            : t('oc.confirmUpdateStatusTitle')
        }
        message={
          isBatchTransition
            ? t('oc.batchUpdateStatusContent', { count: transitionState?.ticket?.__batchCount || 0, status: transitionState ? statusLabel('care', transitionState.targetStatus) : '' })
            : transitionState
              ? t('oc.transitionDesc', { from: statusLabel('care', transitionState.ticket.status), to: statusLabel('care', transitionState.targetStatus) })
              : ''
        }
        confirmLabel={t('common.confirm')}
        danger={transitionState?.targetStatus === 'Cancelled' || transitionState?.targetStatus === 'Escalated'}
        busy={transitionBusy}
        onCancel={() => {
          if (transitionBusy) return
          setTransitionState(null)
          setTransitionError(null)
          setTransitionReason('')
        }}
        onConfirm={() => {
          if (isBatchTransition) void submitBatchTransition()
          else confirmTransition()
        }}
      >
        {transitionError && (
          <div role="alert" className="rounded-lg border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">{transitionError}</div>
        )}
        {transitionState?.targetStatus === 'Closed' && (
          <TextArea
            label={t('oc.closeReason')}
            value={transitionReason}
            onChange={(e) => { setTransitionReason(e.target.value); if (transitionError) setTransitionError(null) }}
            rows={3}
            required
            placeholder={t('oc.closeReasonPlaceholder')}
            disabled={transitionBusy}
          />
        )}
        {transitionState?.targetStatus === 'Closed' && (
          <p className="text-xs text-surface-muted mt-2">
            {tx('oc.closeReasonRecordedAsComment', '关闭原因会作为工单备注记录。', 'The close reason is recorded as a ticket comment.')}
          </p>
        )}
      </ConfirmDialog>
    </div>
  )
}
