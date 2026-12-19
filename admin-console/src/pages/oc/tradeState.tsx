import { useCallback } from 'react'
import { useTranslation } from 'react-i18next'
import StatusBadge from '@/components/ui/StatusBadge'
import type { BadgeTone } from '@/components/ui/Badge'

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
  zh: string
  en: string
}

export const ORDER_STATUS_META: Record<string, StatusMeta> = {
  DRAFT: { tone: 'info', key: 'oc.orderStateDraft', zh: '草稿', en: 'Draft' },
  PENDING_REVIEW: { tone: 'warning', key: 'oc.orderStates.PENDING_REVIEW', zh: '待风控复核', en: 'Pending risk review' },
  RISK_REVIEW: { tone: 'warning', key: 'oc.orderStateRiskReview', zh: '风控复核', en: 'Risk review' },
  RISK_UNAVAILABLE: { tone: 'danger', key: 'oc.orderStates.RISK_UNAVAILABLE', zh: '风控不可用', en: 'Risk service unavailable' },
  REJECTED: { tone: 'danger', key: 'oc.orderStates.REJECTED', zh: '已拒绝', en: 'Rejected' },
  CONFIRMED: { tone: 'info', key: 'oc.orderStateConfirmed', zh: '已确认', en: 'Confirmed' },
  PENDING_PAYMENT: { tone: 'warning', key: 'oc.orderStatePendingPayment', zh: '待支付', en: 'Pending payment' },
  WAITING_CALLBACK: { tone: 'warning', key: 'oc.orderStates.WAITING_CALLBACK', zh: '等待支付回调', en: 'Waiting for payment callback' },
  PAID: { tone: 'success', key: 'oc.orderStatePaid', zh: '已支付', en: 'Paid' },
  ALLOCATED: { tone: 'info', key: 'oc.orderStates.ALLOCATED', zh: '已配货', en: 'Allocated' },
  PARTIAL_SHIPPED: { tone: 'info', key: 'oc.orderStates.PARTIAL_SHIPPED', zh: '部分发货', en: 'Partially shipped' },
  SHIPPED: { tone: 'info', key: 'oc.orderStateShipped', zh: '已发货', en: 'Shipped' },
  DELIVERED: { tone: 'success', key: 'oc.orderStateDelivered', zh: '已送达', en: 'Delivered' },
  COMPLETED: { tone: 'success', key: 'oc.orderStateCompleted', zh: '已完成', en: 'Completed' },
  FULFILLED: { tone: 'success', key: 'oc.orderStates.FULFILLED', zh: '已履约', en: 'Fulfilled' },
  RETURNING: { tone: 'warning', key: 'oc.orderStates.RETURNING', zh: '退货中', en: 'Returning' },
  RETURNED: { tone: 'warning', key: 'oc.orderStateReturned', zh: '已退货', en: 'Returned' },
  EXCHANGING: { tone: 'warning', key: 'oc.orderStates.EXCHANGING', zh: '换货中', en: 'Exchanging' },
  CANCELLED: { tone: 'danger', key: 'oc.orderStateCancelled', zh: '已取消', en: 'Cancelled' },
}

export const RISK_DECISION_META: Record<string, StatusMeta> = {
  PASS: { tone: 'success', key: 'oc.riskDecisions.PASS', zh: '通过', en: 'Pass' },
  APPROVED: { tone: 'success', key: 'oc.riskDecisions.APPROVED', zh: '已通过', en: 'Approved' },
  REVIEW_APPROVED: { tone: 'success', key: 'oc.riskDecisions.REVIEW_APPROVED', zh: '复核通过', en: 'Review approved' },
  REVIEW_REJECTED: { tone: 'danger', key: 'oc.riskDecisions.REVIEW_REJECTED', zh: '复核拒绝', en: 'Review rejected' },
  APPROVE: { tone: 'success', key: 'oc.riskDecisions.APPROVE', zh: '通过', en: 'Approve' },
  MANUALACCEPT: { tone: 'success', key: 'oc.riskDecisions.MANUALACCEPT', zh: '人工通过', en: 'Manual accept' },
  MANUAL_ACCEPT: { tone: 'success', key: 'oc.riskDecisions.MANUALACCEPT', zh: '人工通过', en: 'Manual accept' },
  ACCEPT: { tone: 'success', key: 'oc.riskDecisions.MANUALACCEPT', zh: '人工通过', en: 'Manual accept' },
  REVIEW: { tone: 'warning', key: 'oc.riskDecisions.REVIEW', zh: '需复核', en: 'Review' },
  MANUALREVIEW: { tone: 'warning', key: 'oc.riskDecisions.MANUALREVIEW', zh: '人工复核', en: 'Manual review' },
  RISK_REVIEW: { tone: 'warning', key: 'oc.riskDecisions.REVIEW', zh: '需复核', en: 'Review' },
  REJECT: { tone: 'danger', key: 'oc.riskDecisions.REJECT', zh: '拒绝', en: 'Reject' },
  REJECTED: { tone: 'danger', key: 'oc.riskDecisions.REJECTED', zh: '已驳回', en: 'Rejected' },
  MANUALREJECT: { tone: 'danger', key: 'oc.riskDecisions.MANUALREJECT', zh: '人工驳回', en: 'Manual reject' },
  MANUAL_REJECT: { tone: 'danger', key: 'oc.riskDecisions.MANUALREJECT', zh: '人工驳回', en: 'Manual reject' },
  RPC_ERROR: { tone: 'warning', key: 'oc.riskDecisions.RPC_ERROR', zh: '风控服务不可用（待人工处置）', en: 'Risk service unavailable (manual fallback)' },
  RISK_UNAVAILABLE: { tone: 'danger', key: 'oc.riskDecisions.RPC_ERROR', zh: '风控服务不可用（待人工处置）', en: 'Risk service unavailable (manual fallback)' },
}

export const PAYMENT_STATUS_META: Record<string, StatusMeta> = {
  UNPAID: { tone: 'default', key: 'oc.paymentStatuses.UNPAID', zh: '未支付', en: 'Unpaid' },
  CREATED: { tone: 'info', key: 'oc.paymentStatuses.CREATED', zh: '已创建', en: 'Created' },
  PENDING: { tone: 'warning', key: 'oc.paymentStatuses.PENDING', zh: '处理中', en: 'Pending' },
  PAYING: { tone: 'warning', key: 'oc.paymentStatuses.PAYING', zh: '支付中', en: 'Paying' },
  PROCESSING: { tone: 'warning', key: 'oc.paymentStatuses.PROCESSING', zh: '处理中', en: 'Processing' },
  PAID: { tone: 'success', key: 'oc.paymentStatuses.PAID', zh: '已支付', en: 'Paid' },
  SUCCESS: { tone: 'success', key: 'oc.paymentStatuses.SUCCESS', zh: '支付成功', en: 'Succeeded' },
  FAILED: { tone: 'danger', key: 'oc.paymentStatuses.FAILED', zh: '失败', en: 'Failed' },
  UNKNOWN: { tone: 'warning', key: 'oc.paymentStatuses.UNKNOWN', zh: '结果未知', en: 'Unknown' },
  REFUNDED: { tone: 'default', key: 'oc.paymentStatuses.REFUNDED', zh: '已退款', en: 'Refunded' },
  CLOSED: { tone: 'default', key: 'oc.paymentStatuses.CLOSED', zh: '已关闭', en: 'Closed' },
}

export const INTENT_STATUS_META: Record<string, StatusMeta> = {
  CREATED: { tone: 'info', key: 'commerce.intentStatuses.CREATED', zh: '已创建', en: 'Created' },
  PROCESSING: { tone: 'warning', key: 'commerce.intentStatuses.PROCESSING', zh: '处理中', en: 'Processing' },
  SUCCEEDED: { tone: 'success', key: 'commerce.intentStatuses.SUCCEEDED', zh: '支付成功', en: 'Succeeded' },
  FAILED: { tone: 'danger', key: 'commerce.intentStatuses.FAILED', zh: '支付失败', en: 'Failed' },
  UNKNOWN: { tone: 'warning', key: 'commerce.intentStatuses.UNKNOWN', zh: '结果未知', en: 'Unknown' },
  CLOSED: { tone: 'default', key: 'commerce.intentStatuses.CLOSED', zh: '已关闭', en: 'Closed' },
}

export const ATTEMPT_STATUS_META: Record<string, StatusMeta> = {
  SUCCESS: { tone: 'success', key: 'commerce.attemptStatuses.SUCCESS', zh: '成功', en: 'Succeeded' },
  FAILED: { tone: 'danger', key: 'commerce.attemptStatuses.FAILED', zh: '拒绝', en: 'Declined' },
  PENDING: { tone: 'warning', key: 'commerce.attemptStatuses.PENDING', zh: '处理中', en: 'Pending' },
  TIMEOUT: { tone: 'warning', key: 'commerce.attemptStatuses.TIMEOUT', zh: '超时', en: 'Timeout' },
  UNKNOWN: { tone: 'warning', key: 'commerce.attemptStatuses.UNKNOWN', zh: '未知', en: 'Unknown' },
}

export const RETURN_STATUS_META: Record<string, StatusMeta> = {
  PENDING: { tone: 'warning', key: 'oc.returnStatuses.PENDING', zh: '待处理', en: 'Pending' },
  APPROVED: { tone: 'info', key: 'oc.returnStatuses.APPROVED', zh: '已审批', en: 'Approved' },
  PICKUP_SCHEDULED: { tone: 'warning', key: 'oc.returnStatuses.PICKUP_SCHEDULED', zh: '已预约取件', en: 'Pickup scheduled' },
  RECEIVED: { tone: 'info', key: 'oc.returnStatuses.RECEIVED', zh: '已收货', en: 'Received' },
  INSPECTED: { tone: 'info', key: 'oc.returnStatuses.INSPECTED', zh: '已质检', en: 'Inspected' },
  REFUNDED: { tone: 'success', key: 'oc.returnStatuses.REFUNDED', zh: '已退款', en: 'Refunded' },
  CLOSED: { tone: 'default', key: 'oc.returnStatuses.CLOSED', zh: '已关闭', en: 'Closed' },
}

export const CARE_STATUS_META: Record<string, StatusMeta> = {
  Open: { tone: 'default', key: 'oc.careStatuses.Open', zh: '待处理', en: 'Open' },
  InProgress: { tone: 'warning', key: 'oc.careStatuses.InProgress', zh: '处理中', en: 'In progress' },
  Resolved: { tone: 'info', key: 'oc.careStatuses.Resolved', zh: '已解决', en: 'Resolved' },
  Escalated: { tone: 'danger', key: 'oc.careStatuses.Escalated', zh: '已升级', en: 'Escalated' },
  Reopened: { tone: 'warning', key: 'oc.careStatuses.Reopened', zh: '已重开', en: 'Reopened' },
  Closed: { tone: 'success', key: 'oc.careStatuses.Closed', zh: '已关闭', en: 'Closed' },
  Cancelled: { tone: 'danger', key: 'oc.careStatuses.Cancelled', zh: '已取消', en: 'Cancelled' },
}

export const SAGA_STATUS_META: Record<string, StatusMeta> = {
  COMPLETED: { tone: 'success', key: 'oc.sagaStatuses.COMPLETED', zh: '已完成', en: 'Completed' },
  RUNNING: { tone: 'info', key: 'oc.sagaStatuses.RUNNING', zh: '运行中', en: 'Running' },
  PENDING: { tone: 'warning', key: 'oc.sagaStatuses.PENDING', zh: '待处理', en: 'Pending' },
  PAUSED_REVIEW: { tone: 'warning', key: 'oc.sagaStatuses.PAUSED_REVIEW', zh: '暂停待审核', en: 'Paused for review' },
  COMPENSATED: { tone: 'danger', key: 'oc.sagaStatuses.COMPENSATED', zh: '已补偿', en: 'Compensated' },
  COMPENSATING: { tone: 'warning', key: 'oc.sagaStatuses.COMPENSATING', zh: '补偿中', en: 'Compensating' },
  FAILED: { tone: 'danger', key: 'oc.sagaStatuses.FAILED', zh: '失败', en: 'Failed' },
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
  const { t, i18n } = useTranslation()
  const en = (i18n.resolvedLanguage || i18n.language || 'zh').toLowerCase().startsWith('en')
  return useCallback(
    (key: string, zh: string, enText: string) => {
      const translated = t(key)
      return translated === key ? (en ? enText : zh) : translated
    },
    [t, en],
  )
}

export function useStatusLabel() {
  const { t, i18n } = useTranslation()
  const en = (i18n.resolvedLanguage || i18n.language || 'zh').toLowerCase().startsWith('en')
  return useCallback(
    (category: StatusCategory, code?: string | null) => {
      if (!code) return '—'
      const meta = statusMeta(category, code)
      const key = meta?.key || `oc.statuses.${category}.${code}`
      const translated = t(key)
      if (translated !== key) return translated
      if (meta) return en ? meta.en : meta.zh
      return en ? `Unknown status (${code})` : `未知状态（${code}）`
    },
    [t, en],
  )
}

export function StatusPill({
  category,
  status,
  size = 'md',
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
    <StatusBadge
      tone={statusTone(category, status)}
      label={label(category, status)}
      size={size}
      className={className}
    />
  )
}

export const RISK_QUEUE_STATUSES = ['PENDING_REVIEW', 'RISK_REVIEW', 'RISK_UNAVAILABLE'] as const

export function isRiskActionable(status?: string | null): boolean {
  return !!status && (RISK_QUEUE_STATUSES as readonly string[]).includes(status)
}

export function canCancelOrder(order: { status?: string; omsId?: string | null } | null | undefined): {
  allowed: boolean
  reasonZh?: string
  reasonEn?: string
} {
  if (!order) return { allowed: false }
  const terminal = ['CANCELLED', 'DELIVERED', 'COMPLETED', 'FULFILLED', 'RETURNED', 'REJECTED']
  if (terminal.includes(order.status || '')) {
    return { allowed: false, reasonZh: '当前订单为终态，不可取消', reasonEn: 'Terminal orders cannot be cancelled' }
  }
  if (['ALLOCATED', 'PARTIAL_SHIPPED', 'SHIPPED', 'RETURNING', 'EXCHANGING'].includes(order.status || '')) {
    return { allowed: false, reasonZh: '订单已进入履约，需先由 OMS 确认取消', reasonEn: 'Order is in fulfilment; OMS cancellation confirmation is required first' }
  }
  if (order.omsId) {
    return { allowed: false, reasonZh: 'OMS 已接手订单，需先在 OMS 取消并同步', reasonEn: 'OMS has taken over this order; cancel in OMS first' }
  }
  return { allowed: true }
}
