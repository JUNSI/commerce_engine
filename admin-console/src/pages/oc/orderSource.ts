/**
 * Order source classification aligned with the target architecture:
 * - DTC touchpoints (website, mini program, CRC, retail, pop-up/family) are owned by Commerce Engine.
 * - Marketplace channels (Tmall, New marketplace, ...) keep their own order system; orders are synced read-only.
 */
const MARKETPLACE_CHANNELS = new Set([
  'tmall',
  'taobao',
  'marketplace',
  'marketplace2',
  'jd',
  'douyin',
  'pdd',
])

const PAID_OR_LATER_STATUSES = new Set([
  'PAID',
  'ALLOCATED',
  'HANDOFF',
  'SHIPPED',
  'PARTIAL_SHIPPED',
  'DELIVERED',
  'COMPLETED',
  'FULFILLED',
  'RETURNING',
  'RETURNED',
])

export interface OrderSourceLike {
  channel?: string | null
  sourceSystem?: string | null
  channelGroup?: string | null
  readOnly?: boolean | null
  status?: string | null
  paymentStatus?: string | null
  payments?: Array<{ status?: string | null }> | null
}

export function isMarketplaceOrder(order?: OrderSourceLike | null): boolean {
  if (!order) return false
  if (order.readOnly === true || String(order.channelGroup || '').toUpperCase() === 'MARKETPLACE') {
    return true
  }
  const channel = String(order.channel || '').trim().toLowerCase()
  if (MARKETPLACE_CHANNELS.has(channel)) return true
  const source = String(order.sourceSystem || '').trim().toUpperCase()
  return source.startsWith('TMALL')
    || source.startsWith('MARKETPLACE')
    || source.includes('MARKETPLACE_SYNC')
    || source.startsWith('EXTERNAL_MARKET')
}

export function isPaidOrder(order?: OrderSourceLike | null): boolean {
  if (!order) return false
  const paymentStatus = String(order.paymentStatus || '').trim().toUpperCase()
  if (paymentStatus === 'PAID' || paymentStatus === 'SUCCESS') return true
  if (Array.isArray(order.payments)
    && order.payments.some((payment) => ['PAID', 'SUCCESS'].includes(String(payment?.status || '').toUpperCase()))) {
    return true
  }
  return PAID_OR_LATER_STATUSES.has(String(order.status || '').trim().toUpperCase())
}
