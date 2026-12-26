import { useCallback } from 'react'
import { useTranslation } from 'react-i18next'
import StatusInline from '@/components/ui/StatusInline'
import type { BadgeTone } from '@/components/ui/Badge'
import { isMarketplaceOrder, isPaidOrder } from './orderSource'

export type StatusCategory =
  | 'order'
  | 'risk'
  | 'payment'
  | 'intent'
  | 'attempt'
  | 'return'
  | 'care'
  | 'saga'

export interface StatusMeta {
  tone: BadgeTone
  key?: string
}

export const ORDER_STATUS_META: Record<string, StatusMeta> = {
  DRAFT: { tone: 'info', key: 'oc.orderStateDraft' },
  PENDING_REVIEW: { tone: 'warning', key: 'oc.orderStates.PENDING_REVIEW' },
  RISK_REVIEW: { tone: 'warning', key: 'oc.orderStateRiskReview' },
  RISK_UNAVAILABLE: { tone: 'danger', key: 'oc.orderStates.RISK_UNAVAILABLE' },
  REJECTED: { tone: 'danger', key: 'oc.orderStates.REJECTED' },
  CONFIRMED: { tone: 'info', key: 'oc.orderStateConfirmed' },
  PENDING_PAYMENT: { tone: 'warning', key: 'oc.orderStatePendingPayment' },
  WAITING_CALLBACK: { tone: 'warning', key: 'oc.orderStates.WAITING_CALLBACK' },
  PAID: { tone: 'success', key: 'oc.orderStatePaid' },
  ALLOCATED: { tone: 'info', key: 'oc.orderStates.ALLOCATED' },
  PARTIAL_SHIPPED: { tone: 'info', key: 'oc.orderStates.PARTIAL_SHIPPED' },
  SHIPPED: { tone: 'info', key: 'oc.orderStateShipped' },
  DELIVERED: { tone: 'success', key: 'oc.orderStateDelivered' },
  COMPLETED: { tone: 'success', key: 'oc.orderStateCompleted' },
  FULFILLED: { tone: 'success', key: 'oc.orderStates.FULFILLED' },
  RETURNING: { tone: 'warning', key: 'oc.orderStates.RETURNING' },
  RETURNED: { tone: 'warning', key: 'oc.orderStateReturned' },
  EXCHANGING: { tone: 'warning', key: 'oc.orderStates.EXCHANGING' },
  CANCELLED: { tone: 'danger', key: 'oc.orderStateCancelled' },
}

export const RISK_DECISION_META: Record<string, StatusMeta> = {
  PASS: { tone: 'success', key: 'oc.riskDecisions.PASS' },
  APPROVED: { tone: 'success', key: 'oc.riskDecisions.APPROVED' },
  REVIEW_APPROVED: { tone: 'success', key: 'oc.riskDecisions.REVIEW_APPROVED' },
  REVIEW_REJECTED: { tone: 'danger', key: 'oc.riskDecisions.REVIEW_REJECTED' },
  APPROVE: { tone: 'success', key: 'oc.riskDecisions.APPROVE' },
  MANUALACCEPT: { tone: 'success', key: 'oc.riskDecisions.MANUALACCEPT' },
  MANUAL_ACCEPT: { tone: 'success', key: 'oc.riskDecisions.MANUALACCEPT' },
  ACCEPT: { tone: 'success', key: 'oc.riskDecisions.MANUALACCEPT' },
  REVIEW: { tone: 'warning', key: 'oc.riskDecisions.REVIEW' },
  MANUALREVIEW: { tone: 'warning', key: 'oc.riskDecisions.MANUALREVIEW' },
  RISK_REVIEW: { tone: 'warning', key: 'oc.riskDecisions.REVIEW' },
  REJECT: { tone: 'danger', key: 'oc.riskDecisions.REJECT' },
  REJECTED: { tone: 'danger', key: 'oc.riskDecisions.REJECTED' },
  MANUALREJECT: { tone: 'danger', key: 'oc.riskDecisions.MANUALREJECT' },
  MANUAL_REJECT: { tone: 'danger', key: 'oc.riskDecisions.MANUALREJECT' },
  RPC_ERROR: { tone: 'warning', key: 'oc.riskDecisions.RPC_ERROR' },
  RISK_UNAVAILABLE: { tone: 'danger', key: 'oc.riskDecisions.RPC_ERROR' },
}

export const PAYMENT_STATUS_META: Record<string, StatusMeta> = {
  UNPAID: { tone: 'default', key: 'oc.paymentStatuses.UNPAID' },
  CREATED: { tone: 'info', key: 'oc.paymentStatuses.CREATED' },
  PENDING: { tone: 'warning', key: 'oc.paymentStatuses.PENDING' },
  PAYING: { tone: 'warning', key: 'oc.paymentStatuses.PAYING' },
  PROCESSING: { tone: 'warning', key: 'oc.paymentStatuses.PROCESSING' },
  PAID: { tone: 'success', key: 'oc.paymentStatuses.PAID' },
  SUCCESS: { tone: 'success', key: 'oc.paymentStatuses.SUCCESS' },
  FAILED: { tone: 'danger', key: 'oc.paymentStatuses.FAILED' },
  UNKNOWN: { tone: 'warning', key: 'oc.paymentStatuses.UNKNOWN' },
  REFUNDED: { tone: 'default', key: 'oc.paymentStatuses.REFUNDED' },
  CLOSED: { tone: 'default', key: 'oc.paymentStatuses.CLOSED' },
}

export const INTENT_STATUS_META: Record<string, StatusMeta> = {
  CREATED: { tone: 'info', key: 'commerce.intentStatuses.CREATED' },
  PROCESSING: { tone: 'warning', key: 'commerce.intentStatuses.PROCESSING' },
  SUCCEEDED: { tone: 'success', key: 'commerce.intentStatuses.SUCCEEDED' },
  FAILED: { tone: 'danger', key: 'commerce.intentStatuses.FAILED' },
  UNKNOWN: { tone: 'warning', key: 'commerce.intentStatuses.UNKNOWN' },
  CLOSED: { tone: 'default', key: 'commerce.intentStatuses.CLOSED' },
}

export const ATTEMPT_STATUS_META: Record<string, StatusMeta> = {
  SUCCESS: { tone: 'success', key: 'commerce.attemptStatuses.SUCCESS' },
  FAILED: { tone: 'danger', key: 'commerce.attemptStatuses.FAILED' },
  PENDING: { tone: 'warning', key: 'commerce.attemptStatuses.PENDING' },
  TIMEOUT: { tone: 'warning', key: 'commerce.attemptStatuses.TIMEOUT' },
  UNKNOWN: { tone: 'warning', key: 'commerce.attemptStatuses.UNKNOWN' },
}

export const RETURN_STATUS_META: Record<string, StatusMeta> = {
  PENDING: { tone: 'warning', key: 'oc.returnStatuses.PENDING' },
  APPROVED: { tone: 'info', key: 'oc.returnStatuses.APPROVED' },
  PICKUP_SCHEDULED: { tone: 'warning', key: 'oc.returnStatuses.PICKUP_SCHEDULED' },
  RECEIVED: { tone: 'info', key: 'oc.returnStatuses.RECEIVED' },
  INSPECTED: { tone: 'info', key: 'oc.returnStatuses.INSPECTED' },
  REFUND_PENDING: { tone: 'warning', key: 'oc.returnStatuses.REFUND_PENDING' },
  REFUNDED: { tone: 'success', key: 'oc.returnStatuses.REFUNDED' },
  REFUND_FAILED: { tone: 'danger', key: 'oc.returnStatuses.REFUND_FAILED' },
  REJECTED: { tone: 'danger', key: 'oc.returnStatuses.REJECTED' },
  CLOSED: { tone: 'default', key: 'oc.returnStatuses.CLOSED' },
}

export const CARE_STATUS_META: Record<string, StatusMeta> = {
  Open: { tone: 'default', key: 'oc.careStatuses.Open' },
  InProgress: { tone: 'warning', key: 'oc.careStatuses.InProgress' },
  Resolved: { tone: 'info', key: 'oc.careStatuses.Resolved' },
  Escalated: { tone: 'danger', key: 'oc.careStatuses.Escalated' },
  Reopened: { tone: 'warning', key: 'oc.careStatuses.Reopened' },
  Closed: { tone: 'success', key: 'oc.careStatuses.Closed' },
  Cancelled: { tone: 'danger', key: 'oc.careStatuses.Cancelled' },
}

export const SAGA_STATUS_META: Record<string, StatusMeta> = {
  COMPLETED: { tone: 'success', key: 'oc.sagaStatuses.COMPLETED' },
  RUNNING: { tone: 'info', key: 'oc.sagaStatuses.RUNNING' },
  PENDING: { tone: 'warning', key: 'oc.sagaStatuses.PENDING' },
  PAUSED_REVIEW: { tone: 'warning', key: 'oc.sagaStatuses.PAUSED_REVIEW' },
  COMPENSATED: { tone: 'danger', key: 'oc.sagaStatuses.COMPENSATED' },
  COMPENSATING: { tone: 'warning', key: 'oc.sagaStatuses.COMPENSATING' },
  FAILED: { tone: 'danger', key: 'oc.sagaStatuses.FAILED' },
}

export const STATUS_META: Record<StatusCategory, Record<string, StatusMeta>> = {
  order: ORDER_STATUS_META,
  risk: RISK_DECISION_META,
  payment: PAYMENT_STATUS_META,
  intent: INTENT_STATUS_META,
  attempt: ATTEMPT_STATUS_META,
  return: RETURN_STATUS_META,
  care: CARE_STATUS_META,
  saga: SAGA_STATUS_META,
}

export function statusMeta(category: StatusCategory, code?: string | null): StatusMeta | undefined {
  if (!code) return undefined
  const map = STATUS_META[category] || {}
  return map[code] || map[code.toUpperCase()]
}

export function statusTone(category: StatusCategory, code?: string | null): BadgeTone {
  return statusMeta(category, code)?.tone || 'default'
}

export function useTx() {
  const { t } = useTranslation()
  return useCallback(
    (key: string, _zh?: string, _enText?: string) => t(key),
    [t],
  )
}

export function useStatusLabel() {
  const { t } = useTranslation()
  return useCallback(
    (category: StatusCategory, code?: string | null) => {
      if (!code) return '—'
      const meta = statusMeta(category, code)
      const key = meta?.key || `oc.statuses.${category}.${code}`
      return t(key, { defaultValue: code })
    },
    [t],
  )
}

export function StatusPill({
  category,
  status,
  className,
}: {
  category: StatusCategory
  status?: string | null
  size?: 'sm' | 'md'
  className?: string
}) {
  const label = useStatusLabel()
  if (!status) return <span className="text-xs text-surface-muted">—</span>
  return (
    <StatusInline
      tone={statusTone(category, status)}
      label={label(category, status)}
      className={className}
    />
  )
}

export const RISK_QUEUE_STATUSES = ['PENDING_REVIEW', 'RISK_REVIEW', 'RISK_UNAVAILABLE'] as const

export function isRiskActionable(status?: string | null): boolean {
  return !!status && (RISK_QUEUE_STATUSES as readonly string[]).includes(status)
}

export function canCancelOrder(order: {
  status?: string
  omsId?: string | null
  channel?: string | null
  sourceSystem?: string | null
  channelGroup?: string | null
  readOnly?: boolean | null
  paymentStatus?: string | null
  payments?: Array<{ status?: string | null }> | null
} | null | undefined): {
  allowed: boolean
  reasonKey?: string
} {
  if (!order) return { allowed: false }
  if (isMarketplaceOrder(order)) {
    return { allowed: false, reasonKey: 'oc.cancelReasons.synced' }
  }
  if (isPaidOrder(order)) {
    return { allowed: false, reasonKey: 'oc.cancelReasons.paid' }
  }
  const terminal = ['CANCELLED', 'DELIVERED', 'COMPLETED', 'FULFILLED', 'RETURNED', 'REJECTED']
  if (terminal.includes(order.status || '')) {
    return { allowed: false, reasonKey: 'oc.cancelReasons.terminal' }
  }
  if (['ALLOCATED', 'PARTIAL_SHIPPED', 'SHIPPED', 'RETURNING', 'EXCHANGING'].includes(order.status || '')) {
    return { allowed: false, reasonKey: 'oc.cancelReasons.fulfillment' }
  }
  if (order.omsId) {
    return { allowed: false, reasonKey: 'oc.cancelReasons.oms' }
  }
  return { allowed: true }
}
