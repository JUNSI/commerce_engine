#!/usr/bin/env node
/**
 * Local mock external API server for Commerce Engine transformation verification.
 * Covers OMS, CRM, OCP/BTQ, Carrier, Fapiao, Marketplace2, PSP, Notification,
 * Social IdP and Anti-fraud endpoints. No external network access required.
 *
 * Usage:
 *   node scripts/mock-external-services.mjs --port 19000
 * Control:
 *   POST /admin/scenario {path, status?, delayMs?, body?}
 *   POST /admin/reset
 *   GET  /admin/requests?path=...
 *   GET  /health
 */
import http from 'node:http'
import { URL } from 'node:url'

const args = process.argv.slice(2)
const argValue = (name, fallback) => {
  const idx = args.indexOf(name)
  return idx >= 0 && args[idx + 1] ? args[idx + 1] : fallback
}
const host = argValue('--host', '127.0.0.1')
const port = Number(argValue('--port', process.env.MOCK_EXTERNAL_PORT || '19000'))

const requests = []
const scenarios = new Map()
const idempotency = new Map()
const consentStatuses = new Map()

function json(res, status, body) {
  const payload = JSON.stringify(body)
  res.writeHead(status, {
    'Content-Type': 'application/json',
    'Content-Length': Buffer.byteLength(payload),
  })
  res.end(payload)
}

function readBody(req) {
  return new Promise((resolve) => {
    const chunks = []
    req.on('data', (c) => chunks.push(c))
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')))
  })
}

function parseJson(text) {
  if (!text) return {}
  try { return JSON.parse(text) } catch { return { _raw: text } }
}

function scenarioFor(path) {
  return scenarios.get(path) || null
}

function nowIso() {
  return new Date().toISOString()
}

function deterministicId(prefix, value) {
  return `${prefix}-${String(value || 'unknown').replace(/[^A-Za-z0-9_-]/g, '').toUpperCase().slice(0, 24)}`
}

function sendScenarioOr(res, path, fallback) {
  const scenario = scenarioFor(path)
  if (scenario) {
    const status = scenario.status ?? 200
    const body = scenario.body !== undefined ? scenario.body : {}
    return json(res, status, body)
  }
  const [status, body] = fallback()
  return json(res, status, body)
}

const OCP_DATA = {
  product: [
    { sourceId: 'OCP-SKU-1001', version: 'v3', payload: { sku: 'OCP-SKU-1001', name: 'OCP Synced Ring', price: 9900, status: 'ACTIVE' } },
    { sourceId: 'OCP-SKU-1002', version: 'v2', payload: { sku: 'OCP-SKU-1002', name: 'OCP Synced Necklace', price: 8800, status: 'ACTIVE' } },
    { sourceId: 'OCP-SKU-1003', version: 'v1', payload: { sku: 'OCP-SKU-1003', name: 'OCP Synced Watch', price: 19900, status: 'ACTIVE' } },
  ],
  store: [
    { sourceId: 'OCP-STORE-SH001', version: 'v2', payload: { id: 'OCP-STORE-SH001', code: 'SH001', name: 'OCP Plaza 66', city: 'Shanghai', channel: 'retail' } },
  ],
  customer: [
    { sourceId: 'OCP-CUST-1001', version: 'v2', payload: { customerId: 'OCP-CUST-1001', displayName: 'OCP Client', tier: 'gold' } },
  ],
  selling_entity: [
    { sourceId: 'OCP-SE-CN', version: 'v1', payload: { id: 'OCP-SE-CN', legalName: 'OCP Trading Entity', currency: 'CNY' } },
  ],
  merchant: [
    { sourceId: 'OCP-MERCH-ALIPAY', version: 'v1', payload: { id: 'OCP-MERCH-ALIPAY', provider: 'ALIPAY', paymentMethod: 'ALIPAY' } },
  ],
  stock: [
    { sourceId: 'OCP-STOCK-RING-001-SH001', version: 'v2', payload: { sku: 'RING-001', nodeCode: 'SH001', availableQty: 12, reservedQty: 2, status: 'ACTIVE' } },
  ],
}

function ocpFeed(urlObj) {
  const domain = (urlObj.searchParams.get('domain') || 'product').toLowerCase()
  const cursor = urlObj.searchParams.get('cursor')
  const rows = OCP_DATA[domain] || []
  if (domain === 'product' && !cursor) {
    return {
      items: rows.slice(0, 2),
      nextCursor: 'ocp-product-2',
      hasMore: true,
      snapshotAt: '2026-12-25T09:00:00Z',
    }
  }
  if (domain === 'product' && cursor === 'ocp-product-2') {
    return {
      items: rows.slice(2),
      removedSourceIds: ['OLD-SKU-01'],
      nextCursor: 'ocp-product-2',
      hasMore: false,
      snapshotAt: '2026-12-25T09:00:00Z',
    }
  }
  return {
    items: cursor ? [] : rows,
    nextCursor: cursor || null,
    hasMore: false,
    snapshotAt: '2026-12-25T09:00:00Z',
  }
}

const MARKETPLACE_ORDERS = [
  {
    externalOrderId: 'TMALL-MOCK-001', orderNo: 'TMALL-MOCK-001', channel: 'tmall', status: 'PAID',
    totalAmount: 128000, currency: 'CNY', customerExternalId: 'TMALL-CUST-1', storeCode: 'WEB-CARTIER',
    version: 'mkt-v1', items: [{ sku: 'RING-001', name: 'RING Solitaire', quantity: 1, unitPrice: 128000 }],
  },
  {
    externalOrderId: 'MKT2-MOCK-002', orderNo: 'MKT2-MOCK-002', channel: 'marketplace2', status: 'SHIPPED',
    totalAmount: 52000, currency: 'CNY', customerExternalId: 'MKT2-CUST-2', storeCode: 'WEB-CARTIER',
    version: 'mkt-v1', items: [{ sku: 'NECK-001', name: 'Necklace Iconic', quantity: 1, unitPrice: 52000 }],
  },
]

function marketplaceFeed(urlObj) {
  const cursor = urlObj.searchParams.get('cursor')
  if (!cursor) {
    return { items: [MARKETPLACE_ORDERS[0]], nextCursor: 'mkt-page-2', hasMore: true }
  }
  if (cursor === 'mkt-page-2') {
    return { items: [MARKETPLACE_ORDERS[1]], nextCursor: 'mkt-page-2', hasMore: false }
  }
  return { items: [], nextCursor: cursor, hasMore: false }
}

async function handle(req, res) {
  const urlObj = new URL(req.url, `http://${host}:${port}`)
  const path = urlObj.pathname
  const method = req.method.toUpperCase()
  const rawBody = ['POST', 'PUT', 'PATCH', 'DELETE'].includes(method) ? await readBody(req) : ''
  const body = parseJson(rawBody)

  // ---- control plane ----
  if (path === '/health') {
    return json(res, 200, {
      status: 'UP', service: 'mock-external-services', port,
      endpoints: ['oms', 'crm', 'ocp', 'carrier', 'fapiao', 'marketplace2', 'psp', 'notification', 'idp', 'risk'],
      scenarios: scenarios.size, requests: requests.length,
    })
  }
  if (path === '/admin/reset' && method === 'POST') {
    requests.length = 0
    scenarios.clear()
    idempotency.clear()
    return json(res, 200, { reset: true })
  }
  if (path === '/admin/scenario' && method === 'POST') {
    if (!body.path) return json(res, 400, { code: 'INVALID_REQUEST', message: 'path is required' })
    scenarios.set(body.path, {
      status: body.status ?? 200,
      delayMs: body.delayMs ?? 0,
      body: body.body,
    })
    return json(res, 200, { configured: true, path: body.path })
  }
  if (path === '/admin/requests' && method === 'GET') {
    const prefix = urlObj.searchParams.get('path') || ''
    const matched = requests.filter((row) => !prefix || row.path.startsWith(prefix))
    return json(res, 200, { total: matched.length, requests: matched })
  }

  // record inbound request after control endpoints (never persist secrets)
  const entry = {
    method, path, query: urlObj.search, body,
    idempotencyKey: req.headers['idempotency-key'] || null,
    hasAuth: Boolean(req.headers.authorization),
    receivedAt: nowIso(),
  }
  requests.push(entry)

  const scenario = scenarioFor(path)
  if (scenario && scenario.delayMs > 0) {
    await new Promise((resolve) => setTimeout(resolve, scenario.delayMs))
  }

  // ---- OMS ----
  if (path === '/oms/health' && method === 'GET') {
    return sendScenarioOr(res, path, () => [200, { status: 'UP', provider: 'MOCK_OMS' }])
  }
  if (path === '/oms/orders/handoff' && method === 'POST') {
    return sendScenarioOr(res, path, () => {
      const idemKey = req.headers['idempotency-key'] || body.orderNo || deterministicId('ORD', Date.now())
      const cacheKey = `oms-handoff:${idemKey}`
      if (idempotency.has(cacheKey)) return [200, idempotency.get(cacheKey)]
      const response = {
        status: 'ACCEPTED',
        omsOrderNo: deterministicId('OMS', body.orderNo || idemKey),
        externalOrderReference: body.orderNo || null,
        receivedItems: Array.isArray(body.items) ? body.items.length : 0,
        customization: body.customization || null,
        idempotentReplay: false,
        receivedAt: nowIso(),
      }
      idempotency.set(cacheKey, response)
      return [200, response]
    })
  }
  const omsCancel = path.match(/^\/oms\/orders\/([^/]+)\/cancel$/)
  if (omsCancel && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'CANCELLED', omsOrderNo: deterministicId('OMS', decodeURIComponent(omsCancel[1])),
      orderNo: decodeURIComponent(omsCancel[1]), reason: body.reason || null, cancelledAt: nowIso(),
    }])
  }
  const omsModify = path.match(/^\/oms\/orders\/([^/]+)\/modify$/)
  if (omsModify && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'UPDATED', orderNo: decodeURIComponent(omsModify[1]),
      changes: Object.keys(body).filter((k) => !['tenantId', 'maisonId', 'marketId', 'sellingEntityId'].includes(k)),
      updatedAt: nowIso(),
    }])
  }
  const omsGet = path.match(/^\/oms\/orders\/([^/]+)$/)
  if (omsGet && method === 'GET') {
    return sendScenarioOr(res, path, () => [200, {
      orderNo: decodeURIComponent(omsGet[1]), status: 'ALLOCATED',
      allocatedNodeCode: 'SH001', fulfillmentUpdatedAt: nowIso(),
    }])
  }
  if (path === '/oms/inventory/sync' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'SYNCED', sku: body.sku || null, quantity: body.quantity ?? null,
      nodeCode: body.nodeCode || 'DEFAULT', syncedAt: nowIso(),
    }])
  }
  if (path === '/oms/inventory/availability' && method === 'GET') {
    return sendScenarioOr(res, path, () => [200, {
      sku: urlObj.searchParams.get('sku') || null,
      nodeCode: urlObj.searchParams.get('nodeCode') || 'DEFAULT',
      available: true, availableQty: 12, reservedQty: 2, source: 'OMS_MOCK', checkedAt: nowIso(),
    }])
  }
  if (path === '/oms/inventory/feed' && method === 'GET') {
    return sendScenarioOr(res, path, () => [200, {
      items: [
        { sku: 'RING-001', nodeCode: 'SH001', availableQty: 12, reservedQty: 2, version: 'v2', updatedAt: nowIso() },
        { sku: 'NECK-001', nodeCode: 'SH001', availableQty: 8, reservedQty: 0, version: 'v1', updatedAt: nowIso() },
      ],
      snapshotAt: nowIso(),
    }])
  }
  if (path === '/oms/inventory/reserve' && method === 'POST') {
    return sendScenarioOr(res, path, () => {
      const reservationNo = body.reservationNo || deterministicId('RES', body.orderNo || body.sku || Date.now())
      return [200, {
        status: 'RESERVED', reservationNo, orderNo: body.orderNo || null,
        sku: body.sku || null, quantity: body.quantity ?? null,
        nodeCode: body.nodeCode || body.storeCode || 'DEFAULT', expiresAt: nowIso(),
      }]
    })
  }
  if (path === '/oms/inventory/release' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'RELEASED', reservationNo: body.reservationNo || null, orderNo: body.orderNo || null,
      reason: body.reason || null, releasedAt: nowIso(),
    }])
  }
  if (path === '/oms/inventory/convert' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'CONVERTED', reservationNo: body.reservationNo || null, orderNo: body.orderNo || null,
      convertedAt: nowIso(),
    }])
  }
  if (path === '/oms/inventory/restock' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'RESTOCKED', orderNo: body.orderNo || null, sku: body.sku || null,
      quantity: body.quantity ?? null, restockedAt: nowIso(),
    }])
  }
  const omsReservation = path.match(/^\/oms\/inventory\/reservations\/([^/]+)$/)
  if (omsReservation && method === 'GET') {
    return sendScenarioOr(res, path, () => [200, {
      reservationNo: decodeURIComponent(omsReservation[1]), status: 'RESERVED',
      checkedAt: nowIso(),
    }])
  }
  const omsReturn = path.match(/^\/oms\/orders\/([^/]+)\/return$/)
  if (omsReturn && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'ACCEPTED', orderNo: decodeURIComponent(omsReturn[1]),
      omsReturnNo: body.returnNo || deterministicId('ORET', decodeURIComponent(omsReturn[1])),
      returnType: body.returnType || 'RETURN', acceptedAt: nowIso(),
    }])
  }
  const omsExchange = path.match(/^\/oms\/orders\/([^/]+)\/exchange$/)
  if (omsExchange && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'ACCEPTED', orderNo: decodeURIComponent(omsExchange[1]),
      omsExchangeNo: body.returnNo || deterministicId('OEX', decodeURIComponent(omsExchange[1])),
      replacementOrderNo: deterministicId('REP', decodeURIComponent(omsExchange[1])),
      acceptedAt: nowIso(),
    }])
  }
  if (path === '/oms/preorder' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'RESERVED', preorderNo: deterministicId('PRE', body.sku || Date.now()),
      sku: body.sku || null, quantity: body.quantity ?? null, reservedAt: nowIso(),
    }])
  }
  const omsPreorderCancel = path.match(/^\/oms\/preorder\/([^/]+)\/cancel$/)
  if (omsPreorderCancel && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'CANCELLED', preorderNo: decodeURIComponent(omsPreorderCancel[1]),
      reason: body.reason || null, cancelledAt: nowIso(),
    }])
  }
  if (path === '/oms/customization/options' && method === 'GET') {
    return sendScenarioOr(res, path, () => [200, {
      sku: urlObj.searchParams.get('sku') || null,
      options: [
        { code: 'engraving', label: 'Engraving', required: false, maxLength: 16, price: 0, currency: 'CNY', leadTimeDays: 3, available: true },
        { code: 'size', label: 'Size', required: true, allowedValues: ['50', '52', '54'], price: 0, currency: 'CNY', leadTimeDays: 0, available: true },
      ],
      fetchedAt: nowIso(),
    }])
  }
  if (path === '/oms/fapiao' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'ISSUED', fapiaoNo: deterministicId('FP', body.orderNo || Date.now()),
      orderNo: body.orderNo || null, providerReference: deterministicId('OMS-FP', body.orderNo || Date.now()),
      issuedAt: nowIso(),
    }])
  }

  // ---- CRM ----
  if (path === '/crm/identity/verify' && method === 'POST') {
    return sendScenarioOr(res, path, () => {
      const customerId = String(body.customerId || '')
      if (customerId.startsWith('UNVERIFIED')) {
        return [200, { verified: false, identityId: null, reason: 'Customer identity not found in CRM' }]
      }
      return [200, { verified: true, identityId: deterministicId('CRM', customerId), level: 'REGISTERED', checkedAt: nowIso() }]
    })
  }

  const crmCustomer = path.match(/^\/crm\/customers\/([^/]+)$/)
  if (crmCustomer && method === 'GET') {
    const customerId = decodeURIComponent(crmCustomer[1])
    return sendScenarioOr(res, path, () => [200, {
      customerId, identityId: deterministicId('CRM', customerId), displayName: 'CRM Client',
      tier: 'gold', phone: '13800001234', email: 'crm.client@example.invalid',
      consentStatus: consentStatuses.get(customerId) || 'GRANTED',
      consent: { notification: consentStatuses.get(customerId) || 'GRANTED', marketing: consentStatuses.get(customerId) || 'GRANTED' },
      sourceSystem: 'CRM', version: 'crm-v1', checkedAt: nowIso(),
    }])
  }
  const crmCustomerConsent = path.match(/^\/crm\/customers\/([^/]+)\/consent$/)
  if (crmCustomerConsent && method === 'POST') {
    const customerId = decodeURIComponent(crmCustomerConsent[1])
    return sendScenarioOr(res, path, () => {
      consentStatuses.set(customerId, String(body.status || 'GRANTED').toUpperCase())
      return [200, {
        acknowledged: true, customerId, status: consentStatuses.get(customerId),
        purpose: body.purpose || 'NOTIFICATION', syncedAt: nowIso(),
      }]
    })
  }

  // ---- OCP/BTQ master data feed ----
  if (path === '/ocp/feed' && method === 'GET') {
    return sendScenarioOr(res, path, () => [200, ocpFeed(urlObj)])
  }

  // ---- Carrier ----
  if (path === '/carrier/address/validate' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      valid: true, normalizedAddress: String(body.address || '').trim(),
      country: 'CN', city: body.city || 'Shanghai', checkedAt: nowIso(),
    }])
  }
  if (path === '/carrier/pickups' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'BOOKED', bookingNo: deterministicId('PKG', body.orderNo || Date.now()),
      orderNo: body.orderNo || null, pickupWindow: '2026-12-26 10:00-12:00', bookedAt: nowIso(),
    }])
  }
  if (path === '/carrier/rates/quote' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      quotes: [
        { carrier: 'SF', service: 'SF-EXPRESS', amount: 38, currency: 'CNY', etaDays: 2 },
        { carrier: 'SF', service: 'SF-ECONOMY', amount: 22, currency: 'CNY', etaDays: 4 },
      ],
      address: body.address || null, quotedAt: nowIso(),
    }])
  }
  if (path === '/carrier/labels' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'CREATED', labelNo: deterministicId('LBL', body.orderNo || Date.now()),
      orderNo: body.orderNo || null, trackingNo: deterministicId('TRK', body.orderNo || Date.now()),
      pdfUrl: `/labels/${deterministicId('LBL', body.orderNo || Date.now())}.pdf`, createdAt: nowIso(),
    }])
  }
  const carrierPickupCancel = path.match(/^\/carrier\/pickups\/([^/]+)\/cancel$/)
  if (carrierPickupCancel && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'CANCELLED', bookingNo: decodeURIComponent(carrierPickupCancel[1]),
      reason: body.reason || null, cancelledAt: nowIso(),
    }])
  }
  const carrierTracking = path.match(/^\/carrier\/tracking\/([^/]+)$/)
  if (carrierTracking && method === 'GET') {
    const trackingNo = decodeURIComponent(carrierTracking[1])
    return sendScenarioOr(res, path, () => [200, {
      trackingNo, status: 'IN_TRANSIT', carrier: 'SF',
      events: [{ status: 'PICKED_UP', at: nowIso(), location: 'Shanghai' }],
    }])
  }

  // ---- Fapiao provider ----
  if (path === '/fapiao/issue' && method === 'POST') {
    return sendScenarioOr(res, path, () => {
      const cacheKey = `fapiao-issue:${req.headers['idempotency-key'] || body.requestNo || body.orderNo || Date.now()}`
      if (idempotency.has(cacheKey)) return [200, idempotency.get(cacheKey)]
      const fapiaoNo = deterministicId('FP', body.reissueFrom ? `${body.orderNo}-R` : (body.orderNo || Date.now()))
      const response = {
        status: 'ISSUED', fapiaoNo,
        serialNo: deterministicId('XFS', Date.now()),
        providerReference: deterministicId('OMS-FP', fapiaoNo),
        pdfUrl: `/fapiao/files/${fapiaoNo}.pdf`,
      }
      idempotency.set(cacheKey, response)
      return [200, response]
    })
  }
  if (path === '/fapiao/red-flush' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'RED_FLUSHED', fapiaoNo: body.fapiaoNo || null,
      redFlushNo: deterministicId('RED', body.fapiaoNo || Date.now()), reason: body.reason || null, redFlushedAt: nowIso(),
    }])
  }

  // ---- Marketplace2 read-only feed ----
  if (path === '/marketplace2/orders' && method === 'GET') {
    return sendScenarioOr(res, path, () => [200, marketplaceFeed(urlObj)])
  }

  if (path === '/marketplace2/after-sales' && method === 'GET') {
    return sendScenarioOr(res, path, () => [200, {
      items: [
        { externalId: 'TMALL-AS-001', orderNo: 'TMALL-MOCK-001', channel: 'tmall', type: 'RETURN_REFUND', status: 'APPROVED', refundAmount: 52000, currency: 'CNY', version: 'v1', updatedAt: nowIso() },
        { externalId: 'MKT2-AS-002', orderNo: 'MKT2-MOCK-002', channel: 'marketplace2', type: 'CANCEL', status: 'CLOSED', version: 'v1', updatedAt: nowIso() },
      ],
      hasMore: false, snapshotAt: nowIso(),
    }])
  }
  if (path === '/marketplace2/settlements' && method === 'GET') {
    return sendScenarioOr(res, path, () => [200, {
      items: [
        { externalId: 'SETTLE-001', orderNo: 'TMALL-MOCK-001', channel: 'tmall', status: 'SETTLED', commissionAmount: 6400, expectedSettlementAmount: 121600, actualSettlementAmount: 121600, currency: 'CNY', version: 'v1', updatedAt: nowIso() },
        { externalId: 'SETTLE-002', orderNo: 'MKT2-MOCK-002', channel: 'marketplace2', status: 'PENDING', commissionAmount: 2600, expectedSettlementAmount: 49400, actualSettlementAmount: 47400, currency: 'CNY', version: 'v1', updatedAt: nowIso() },
      ],
      hasMore: false, snapshotAt: nowIso(),
    }])
  }

  // ---- PSP ----
  if (path === '/psp/payments' && method === 'POST') {
    return sendScenarioOr(res, path, () => {
      const attemptNo = body.attemptNo || body.intentNo || deterministicId('ATT', Date.now())
      const cacheKey = `psp-pay:${attemptNo}`
      if (idempotency.has(cacheKey)) return [200, idempotency.get(cacheKey)]
      const response = {
        status: 'SUCCESS', providerReference: deterministicId('PSP', attemptNo),
        code: '0000', message: 'mock PSP payment succeeded', amount: body.amount, currency: body.currency,
      }
      idempotency.set(cacheKey, response)
      return [200, response]
    })
  }
  const pspPaymentGet = path.match(/^\/psp\/payments\/([^/]+)$/)
  if (pspPaymentGet && method === 'GET') {
    const ref = decodeURIComponent(pspPaymentGet[1])
    return sendScenarioOr(res, path, () => [200, {
      status: 'SUCCESS', providerReference: ref, code: '0000', message: 'mock PSP query resolved SUCCESS',
    }])
  }
  if (path === '/psp/refunds' && method === 'POST') {
    return sendScenarioOr(res, path, () => {
      const refundNo = body.refundNo || deterministicId('REF', Date.now())
      const cacheKey = `psp-refund:${refundNo}`
      if (idempotency.has(cacheKey)) return [200, idempotency.get(cacheKey)]
      const response = {
        status: 'SUCCEEDED', providerReference: deterministicId('PSP-REFUND', refundNo),
        providerRefundId: deterministicId('PRF', refundNo), amount: body.amount, currency: body.currency,
        message: 'mock PSP refund succeeded',
      }
      idempotency.set(cacheKey, response)
      return [200, response]
    })
  }
  const pspRefundGet = path.match(/^\/psp\/refunds\/([^/]+)$/)
  if (pspRefundGet && method === 'GET') {
    const ref = decodeURIComponent(pspRefundGet[1])
    return sendScenarioOr(res, path, () => [200, {
      status: 'SUCCEEDED', providerReference: ref, providerRefundId: deterministicId('PRF', ref),
      message: 'mock PSP refund query resolved SUCCEEDED',
    }])
  }

  // ---- Notification provider ----
  if (path === '/notification/send' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'accepted', providerReference: deterministicId('NTF-PROV', body.notificationNo || Date.now()),
      channel: body.channel, recipient: body.recipient, acceptedAt: nowIso(),
    }])
  }

  // ---- Social IdP ----
  if (path === '/idp/token' && method === 'POST') {
    const form = new URLSearchParams(rawBody)
    const valid = form.get('grant_type') === 'authorization_code'
      && form.get('code') && form.get('client_secret') === 'social-client-secret'
      && form.get('code_verifier')
    if (!valid) return json(res, 400, { error: 'invalid_grant' })
    return json(res, 200, {
      access_token: 'mock-access-token', token_type: 'Bearer', expires_in: 3600,
      id_token: 'mock-id-token', scope: form.get('scope') || 'openid profile email',
    })
  }
  if (path === '/idp/userinfo' && method === 'GET') {
    if (req.headers.authorization !== 'Bearer mock-access-token') {
      return json(res, 401, { error: 'invalid_token' })
    }
    return json(res, 200, {
      sub: 'social-user-1', preferred_username: 'alice', name: 'Alice Social',
      email: 'alice.social@example.invalid',
    })
  }

  // ---- Admin OIDC IdP (mock) ----
  if (path === '/idp/admin/token' && method === 'POST') {
    return sendScenarioOr(res, path, () => {
      const form = new URLSearchParams(rawBody)
      const grant = form.get('grant_type')
      const validClient = form.get('client_id') === 'commerce-admin-oidc'
        && form.get('client_secret') === 'admin-oidc-secret'
      if (!validClient) return [400, { error: 'invalid_client' }]
      if (grant === 'authorization_code') {
        if (form.get('code') !== 'admin-mock-code' || !form.get('code_verifier')) {
          return [400, { error: 'invalid_grant' }]
        }
        return [200, {
          access_token: 'admin-access-token', token_type: 'Bearer', expires_in: 900,
          refresh_token: 'admin-refresh-token-1', id_token: 'mock-admin-id-token', scope: 'openid profile email',
        }]
      }
      if (grant === 'refresh_token') {
        return [200, {
          access_token: 'admin-access-token-refreshed', token_type: 'Bearer', expires_in: 900,
          refresh_token: `admin-refresh-token-${Date.now()}`, id_token: 'mock-admin-id-token', scope: 'openid profile email',
        }]
      }
      return [400, { error: 'unsupported_grant_type' }]
    })
  }
  if (path === '/idp/admin/userinfo' && method === 'GET') {
    if (!String(req.headers.authorization || '').startsWith('Bearer admin-access-token')) {
      return json(res, 401, { error: 'invalid_token' })
    }
    return json(res, 200, {
      sub: 'oidc-admin-1', preferred_username: 'oidc_admin', name: 'OIDC Admin',
      email: 'oidc.admin@example.invalid', roles: ['sys_admin'], realm_access: { roles: ['sys_admin'] },
    })
  }
  // ---- SMS provider (mock) ----
  if (path === '/sms/send' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'SENT', messageId: deterministicId('SMS', body.challengeId || Date.now()),
      providerReference: deterministicId('SMS-PROV', body.phone || 'unknown'), acceptedAt: nowIso(),
    }])
  }
  // ---- DLQ replay endpoint (mock) ----
  if (path === '/dlq/replay' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      status: 'REPLAYED', eventId: body.eventId || null, eventType: body.eventType || null, replayedAt: nowIso(),
    }])
  }

  // ---- Anti-fraud / risk ----
  if (path === '/risk/evaluate' && method === 'POST') {
    return sendScenarioOr(res, path, () => [200, {
      decision: 'PASS', reason: 'mock risk provider approved', provider: 'MOCK_RISK', evaluatedAt: nowIso(),
    }])
  }

  return json(res, 404, { code: 'NOT_FOUND', message: `No mock route for ${method} ${path}` })
}

const server = http.createServer((req, res) => {
  handle(req, res).catch((err) => {
    console.error('[mock-external] handler error', err)
    if (!res.headersSent) json(res, 500, { code: 'MOCK_ERROR', message: err.message })
  })
})
server.listen(port, host, () => {
  console.log(`[mock-external] listening on http://${host}:${port} (OMS/CRM/OCP/Carrier/Fapiao/Marketplace2/PSP/Notification/IdP/Risk)`)
})

process.on('SIGTERM', () => server.close(() => process.exit(0)))
process.on('SIGINT', () => server.close(() => process.exit(0)))
