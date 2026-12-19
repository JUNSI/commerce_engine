import { orderApi, commerceOrderApi } from '@/services/api'

export interface OrderLookupResult {
  orderId: number
  orderNo: string
  customerId: string
  currency: string
  totalAmount: number
  status?: string
}

/**
 * Resolves the real order primary key / customer / currency / refundable amount for a return or
 * exchange request. Never uses a care-ticket id as an order id.
 */
export async function lookupOrderForReturn(orderNo: string, fallbackCustomerId?: string): Promise<OrderLookupResult> {
  const normalized = orderNo.trim()
  if (!normalized) {
    throw new Error('Order number is required')
  }

  try {
    const page = await orderApi.list({ page: 0, size: 100, search: normalized })
    const match = (page?.data || []).find(
      (o: any) => String(o?.orderNo || '').toLowerCase() === normalized.toLowerCase(),
    )
    if (match && match.id != null) {
      return {
        orderId: Number(match.id),
        orderNo: String(match.orderNo),
        customerId: match.customerId != null ? String(match.customerId) : (fallbackCustomerId || ''),
        currency: match.currency || 'CNY',
        totalAmount: Number(match.totalAmount ?? 0),
        status: match.status,
      }
    }
  } catch {
    // fall through to the commerce runtime order read
  }

  const runtime = await commerceOrderApi.get(normalized)
  const runtimeOrderId = runtime?.orderId ?? runtime?.id
  if (runtimeOrderId == null) {
    throw new Error('Order not found')
  }

  let detail: any = null
  try {
    detail = await orderApi.get(Number(runtimeOrderId))
  } catch {
    detail = null
  }

  const customerId = detail?.customerId != null
    ? String(detail.customerId)
    : (fallbackCustomerId || '')
  if (!customerId) {
    throw new Error('Order customer is unavailable; cannot register return without customerId')
  }

  return {
    orderId: Number(runtimeOrderId),
    orderNo: String(runtime.orderNo || normalized),
    customerId,
    currency: String(detail?.currency || runtime.currency || 'CNY'),
    totalAmount: Number(detail?.totalAmount ?? runtime.totalAmount ?? runtime.itemsTotal ?? 0),
    status: detail?.status || runtime.status,
  }
}
