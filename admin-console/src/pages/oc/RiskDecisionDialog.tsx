import { useEffect, useMemo, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { AlertTriangle, CreditCard, ShieldCheck, ShieldX } from 'lucide-react'
import Modal from '@/components/ui/Modal'
import Button from '@/components/ui/Button'
import TextArea from '@/components/ui/TextArea'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import Badge from '@/components/ui/Badge'
import { orderApi, riskReviewApi, commerceOrderApi, paymentIntentApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { formatDateTime, formatMoney } from '@/utils/format'
import { toast } from '@/utils/toast'
import { usePermission } from '@/hooks/usePermission'
import { StatusPill, isRiskActionable, useStatusLabel, useTx } from './tradeState'

interface RiskOrderRef {
  id: number
  orderNo: string
  status: string
  riskDecision?: string | null
  totalAmount?: number
  currency?: string
  customerId?: number | string
  createdAt?: string
}

type ConfirmKind = 'approve' | 'reject'

interface RiskDecisionDialogProps {
  open: boolean
  order: RiskOrderRef | null
  onClose: () => void
  onUpdated?: () => void
}

export default function RiskDecisionDialog({ open, order, onClose, onUpdated }: RiskDecisionDialogProps) {
  const { t } = useTranslation()
  const tx = useTx()
  const statusLabel = useStatusLabel()
  const qc = useQueryClient()
  const canRiskHandle = usePermission('oc:risk:handle')
  const [reason, setReason] = useState('')
  const [formError, setFormError] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [confirm, setConfirm] = useState<ConfirmKind | null>(null)

  useEffect(() => {
    if (!open) return
    setReason('')
    setFormError(null)
    setError(null)
    setConfirm(null)
  }, [open, order?.id])

  const orderId = order?.id
  const orderNo = order?.orderNo

  const detailQuery = useQuery({
    queryKey: ['order', orderId],
    queryFn: () => orderApi.get(Number(orderId)),
    enabled: open && orderId != null,
    retry: false,
  })

  const runtimeQuery = useQuery({
    queryKey: ['commerce-order', orderNo],
    queryFn: () => commerceOrderApi.get(String(orderNo)),
    enabled: open && !!orderNo,
    retry: false,
  })

  const intentsQuery = useQuery({
    queryKey: ['payment-intents', orderNo],
    queryFn: () => paymentIntentApi.list({ orderNo: String(orderNo) }),
    enabled: open && !!orderNo,
    retry: false,
  })

  const detail = detailQuery.data as any
  const runtime = runtimeQuery.data as any
  const items = detail?.items || runtime?.items || []
  const intents = Array.isArray(intentsQuery.data) ? intentsQuery.data : []
  const status = detail?.status || order?.status || ''
  const riskDecision = detail?.riskDecision || runtime?.riskDecision || order?.riskDecision
  const riskReason = detail?.riskReason || runtime?.riskReason
  const riskProvider = runtime?.riskProvider
  const riskSimulated = runtime?.riskSimulated
  const actionable = isRiskActionable(status)
  const isUnavailable = status === 'RISK_UNAVAILABLE'

  const history = useMemo(() => {
    const list = detail?.history || detail?.riskReviews || []
    return Array.isArray(list) ? list : []
  }, [detail])

  const riskMutation = useMutation({
    mutationFn: ({ decision }: { decision: string }) =>
      riskReviewApi.decision(Number(orderId), decision as any, reason.trim()),
    onSuccess: (_data, variables) => {
      qc.invalidateQueries({ queryKey: ['risk-review-orders'] })
      qc.invalidateQueries({ queryKey: ['orders'] })
      qc.invalidateQueries({ queryKey: ['order', orderId] })
      qc.invalidateQueries({ queryKey: ['order', String(orderId)] })
      qc.invalidateQueries({ queryKey: ['commerce-order', orderNo] })
      const approved = variables.decision !== 'MANUALREJECT' && variables.decision !== 'REJECT'
      toast.success(
        approved
          ? tx('oc.riskDecisionApproved')
          : tx('oc.riskDecisionRejected'),
      )
      setConfirm(null)
      onUpdated?.()
      onClose()
    },
    onError: (err: any) => {
      const message = apiErrorMessage(err, t, 'errors.unknown')
      setError(message)
      toast.error(message)
    },
  })

  const busy = riskMutation.isPending
  const handleRequestDecision = (kind: ConfirmKind) => {
    if (!reason.trim()) {
      setFormError(tx('oc.reviewReasonRequired'))
      return
    }
    setFormError(null)
    setError(null)
    setConfirm(kind)
  }

  // Backend contract accepts PASS / REJECT (and MANUAL* variants); PASS/REJECT keep the
  // persisted riskDecision compatible with payment-intent risk verification.
  const confirmDecision = confirm === 'approve' ? 'PASS' : 'REJECT'
  const confirmTitle =
    confirm === 'approve'
      ? tx('oc.riskApproveConfirmTitle')
      : tx('oc.riskRejectConfirmTitle')
  const confirmMessage =
    confirm === 'approve'
      ? tx('oc.riskApproveConfirmMessage')
      : tx('oc.riskRejectConfirmMessage')
  const confirmLabelText =
    confirm === 'approve'
      ? tx('oc.riskApproveAction')
      : tx('oc.riskRejectAction')

  if (!open || !order) return null

  const footer = actionable && canRiskHandle ? (
    <div className="flex w-full flex-wrap justify-end gap-2">
      <Button
        variant="danger"
        size="sm"
        disabled={busy}
        loading={busy && confirm === 'reject'}
        onClick={() => handleRequestDecision('reject')}
      >
        <ShieldX className="w-4 h-4" aria-hidden="true" />
        {isUnavailable
          ? tx('oc.manualRejectCancel')
          : tx('oc.riskRejectAction')}
      </Button>
      <Button
        size="sm"
        disabled={busy}
        loading={busy && confirm === 'approve'}
        onClick={() => handleRequestDecision('approve')}
      >
        <ShieldCheck className="w-4 h-4" aria-hidden="true" />
        {isUnavailable
          ? tx('oc.manualFallbackApprove')
          : tx('oc.riskApproveAction')}
      </Button>
    </div>
  ) : (
    <div className="flex w-full justify-end">
      <Button variant="secondary" size="sm" onClick={onClose} disabled={busy}>{t('common.close')}</Button>
    </div>
  )

  return (
    <>
      <Modal
        open={open}
        onClose={() => !busy && onClose()}
        title={tx('oc.riskReviewDialogTitle').replace('{{orderNo}}', order.orderNo)}
        size="2xl"
        busy={busy}
        footer={footer}
      >
        <div className="space-y-4">
          {detailQuery.isError && (
            <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error flex flex-wrap items-center justify-between gap-2">
              <span>{apiErrorMessage(detailQuery.error, t, tx('oc.orderDetailLoadFailed'))}</span>
              <Button size="sm" variant="secondary" onClick={() => detailQuery.refetch()}>{t('common.retry')}</Button>
            </div>
          )}
          {error && (
            <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-sm text-status-error">
              {error}
            </div>
          )}
          {!canRiskHandle && (
            <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
              {tx('oc.riskNoPermission')}
            </div>
          )}
          {isUnavailable && (
            <div role="status" className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning space-y-1">
              <div className="flex items-center gap-1.5 font-medium">
                <AlertTriangle className="w-4 h-4" aria-hidden="true" />
                {tx('oc.riskUnavailableHint')}
              </div>
              <p>
                {tx('oc.riskUnavailableNextStep')}
              </p>
            </div>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-sm">
            <div className="rounded-md border border-surface-border bg-surface-subtle p-3 space-y-2">
              <div className="flex items-center justify-between gap-2">
                <span className="text-surface-muted">{t('oc.orderNo')}</span>
                <span className="font-mono text-xs text-surface-ink break-all">{order.orderNo}</span>
              </div>
              <div className="flex items-center justify-between gap-2">
                <span className="text-surface-muted">{t('oc.status')}</span>
                <StatusPill category="order" status={status} size="sm" />
              </div>
              <div className="flex items-center justify-between gap-2">
                <span className="text-surface-muted">{t('oc.riskDecision')}</span>
                {riskDecision ? <StatusPill category="risk" status={riskDecision} size="sm" /> : <span className="text-xs text-surface-muted">—</span>}
              </div>
              <div className="flex items-center justify-between gap-2">
                <span className="text-surface-muted">{t('oc.totalAmount')}</span>
                <span className="font-medium">{formatMoney(detail?.totalAmount ?? order.totalAmount, detail?.currency || order.currency)}</span>
              </div>
            </div>
            <div className="rounded-md border border-surface-border bg-surface-subtle p-3 space-y-2">
              <div className="flex items-center justify-between gap-2">
                <span className="text-surface-muted">{t('oc.customerId')}</span>
                <span className="text-surface-ink">{detail?.customerId ?? order.customerId ?? '—'}</span>
              </div>
              <div className="flex items-center justify-between gap-2">
                <span className="text-surface-muted">{tx('oc.riskProvider')}</span>
                <span className="text-surface-ink break-all">{riskProvider || '—'}</span>
              </div>
              <div className="flex items-center justify-between gap-2">
                <span className="text-surface-muted">{tx('oc.riskSimulated')}</span>
                {riskSimulated == null ? <span className="text-xs text-surface-muted">—</span> : (
                  <Badge tone={riskSimulated ? 'warning' : 'default'} size="sm">
                    {riskSimulated ? t('integration.simulated') : tx('oc.no')}
                  </Badge>
                )}
              </div>
              <div className="flex items-center justify-between gap-2">
                <span className="text-surface-muted">{t('oc.createdAt')}</span>
                <span className="text-xs text-surface-ink">{formatDateTime(detail?.createdAt || order.createdAt)}</span>
              </div>
            </div>
          </div>

          <div className="rounded-md border border-surface-border p-3 space-y-2 text-sm">
            <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-muted">{tx('oc.riskContext')}</h3>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 text-xs">
              <div className="rounded-md bg-surface-subtle p-2">
                <div className="text-surface-muted mb-1">{t('oc.riskReason')}</div>
                <div className="text-surface-ink break-words">{riskReason || tx('oc.notProvided')}</div>
              </div>
              <div className="rounded-md bg-surface-subtle p-2">
                <div className="text-surface-muted mb-1">{t('oc.riskReviewer')}</div>
                <div className="text-surface-ink">{detail?.riskReviewer || '—'}</div>
              </div>
              <div className="rounded-md bg-surface-subtle p-2">
                <div className="text-surface-muted mb-1">{t('oc.riskReviewAt')}</div>
                <div className="text-surface-ink">{formatDateTime(detail?.riskReviewAt)}</div>
              </div>
              <div className="rounded-md bg-surface-subtle p-2">
                <div className="text-surface-muted mb-1">{tx('oc.quotepolicyRefs')}</div>
                <div className="font-mono text-surface-ink break-all space-y-0.5">
                  <div>{tx('oc.quoteNo')}: {runtime?.quoteNo || detail?.quoteNo || '—'}</div>
                  <div>{tx('oc.policyVersion')}: {runtime?.policyVersion || detail?.policyVersion || '—'}</div>
                  <div>{tx('oc.policyRelease')}: {runtime?.policyReleaseId || detail?.policyReleaseId || '—'}</div>
                </div>
              </div>
            </div>
          </div>

          <div>
            <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-muted mb-2">{t('oc.orderItems')}</h3>
            {detailQuery.isLoading ? (
              <div className="text-xs text-surface-muted py-2">{t('common.loading')}</div>
            ) : items.length === 0 ? (
              <div className="text-xs text-surface-muted py-2">{tx('oc.noItems')}</div>
            ) : (
              <div className="overflow-x-auto rounded-md border border-surface-border">
                <table className="w-full text-xs">
                  <thead className="bg-surface-subtle text-surface-secondary">
                    <tr>
                      <th scope="col" className="px-2 py-1.5 text-left">{t('oc.sku')}</th>
                      <th scope="col" className="px-2 py-1.5 text-left">{t('oc.name')}</th>
                      <th scope="col" className="px-2 py-1.5 text-right">{t('oc.qty')}</th>
                      <th scope="col" className="px-2 py-1.5 text-right">{t('oc.lineTotal')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {items.map((item: any, idx: number) => (
                      <tr key={item.id ?? item.lineId ?? idx} className="border-t border-surface-border">
                        <td className="px-2 py-1.5 font-mono">{item.sku || item.skuId || '—'}</td>
                        <td className="px-2 py-1.5">{item.name || item.productName || '—'}</td>
                        <td className="px-2 py-1.5 text-right">{item.quantity ?? item.qty ?? '—'}</td>
                        <td className="px-2 py-1.5 text-right">{formatMoney(item.lineTotal, item.currency || detail?.currency || order.currency)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>

          <div className="rounded-md border border-surface-border p-3 space-y-2">
            <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-muted flex items-center gap-1.5">
              <CreditCard className="w-3.5 h-3.5" aria-hidden="true" />
              {tx('oc.paymentIntentFacts')}
            </h3>
            {intentsQuery.isLoading ? (
              <div className="text-xs text-surface-muted">{t('common.loading')}</div>
            ) : intentsQuery.isError ? (
              <div className="flex items-center justify-between gap-2 text-xs text-status-error">
                <span>{apiErrorMessage(intentsQuery.error, t, tx('oc.paymentIntentLoadFailed'))}</span>
                <Button size="sm" variant="secondary" onClick={() => intentsQuery.refetch()}>{t('common.retry')}</Button>
              </div>
            ) : intents.length === 0 ? (
              <div className="text-xs text-surface-muted">{tx('oc.noPaymentIntents')}</div>
            ) : (
              <div className="space-y-2">
                {intents.map((intent: any) => (
                  <div key={intent.intentNo} className="rounded-md bg-surface-subtle p-2 text-xs space-y-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-mono">{intent.intentNo}</span>
                      <StatusPill category="intent" status={intent.status} size="sm" />
                      {intent.simulated && <Badge tone="warning" size="sm">{t('integration.simulated')}</Badge>}
                      <span className="ml-auto font-medium">{formatMoney(intent.amount, intent.currency)}</span>
                    </div>
                    <div className="text-surface-muted break-all">
                      {intent.merchantId ? `${tx('oc.merchant')}: ${intent.merchantId} · ` : ''}
                      {intent.paymentMethod ? `${tx('oc.method')}: ${intent.paymentMethod} · ` : ''}
                      {tx('oc.attemptCount')}: {intent.attemptCount ?? intent.attempts?.length ?? 0}
                    </div>
                    {Array.isArray(intent.attempts) && intent.attempts.length > 0 && (
                      <div className="text-surface-muted">
                        {intent.attempts.map((a: any) => `${a.attemptNo || a.provider || '—'}: ${statusLabel('attempt', a.status)}`).join(' · ')}
                      </div>
                    )}
                  </div>
                ))}
              </div>
            )}
          </div>

          <div className="rounded-md border border-surface-border p-3 space-y-1">
            <h3 className="text-xs font-semibold uppercase tracking-wide text-surface-muted">{tx('oc.reviewHistory')}</h3>
            {history.length === 0 ? (
              <div className="text-xs text-surface-muted">{tx('oc.noReviewHistory')}</div>
            ) : (
              <div className="space-y-1 text-xs">
                {history.map((h: any, idx: number) => (
                  <div key={h.id ?? idx} className="flex flex-wrap items-center gap-2 text-surface-secondary">
                    <span className="text-surface-muted">{formatDateTime(h.createdAt)}</span>
                    {h.fromStatus && <StatusPill category="order" status={h.fromStatus} size="sm" />}
                    {h.toStatus && <StatusPill category="order" status={h.toStatus} size="sm" />}
                    {h.changedBy && <span>{h.changedBy}</span>}
                    {h.reason && <span className="text-surface-muted">({h.reason})</span>}
                  </div>
                ))}
              </div>
            )}
          </div>

          {actionable && canRiskHandle && (
            <div className="space-y-2">
              <TextArea
                label={tx('oc.reviewReasonLabel')}
                value={reason}
                onChange={(e) => {
                  setReason(e.target.value)
                  if (formError) setFormError(null)
                  if (error) setError(null)
                }}
                rows={3}
                required
                error={formError || undefined}
                hint={tx('oc.reviewReasonHint')}
                placeholder={tx('oc.reviewReasonPlaceholder')}
                disabled={busy}
              />
            </div>
          )}

          {!actionable && statusLabel('order', status) && (
            <div className="text-xs text-surface-muted">
              {tx('oc.riskNotActionable')}
            </div>
          )}
        </div>
      </Modal>

      <ConfirmDialog
        open={!!confirm}
        title={(confirmTitle || '').replace('{{orderNo}}', order.orderNo)}
        message={confirmMessage}
        confirmLabel={confirmLabelText}
        danger={confirm === 'reject'}
        busy={busy}
        onCancel={() => { if (!busy) setConfirm(null) }}
        onConfirm={() => riskMutation.mutate({ decision: confirmDecision })}
      >
        {error && (
          <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
            {error}
          </div>
        )}
      </ConfirmDialog>
    </>
  )
}
