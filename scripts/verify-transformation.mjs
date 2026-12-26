#!/usr/bin/env node
/**
 * End-to-end transformation verification against the local H2 stack + mock external APIs.
 * Starts scripts/mock-external-services.mjs on port 19000 (or --mock-port), then verifies:
 * permissions/step-up, external spoke transport (OMS/CRM/Carrier), sync (OCP/Marketplace read-only),
 * DTC ingress -> quote -> order -> payment (PSP HTTP), refund/reconciliation, notification provider,
 * MyAccess SCIM/webhook/revocation, social login, and readiness aggregate.
 *
 * Prerequisites (or use scripts/run-transformation-verify.sh):
 *   - local stack started via scripts/run-local-h2-verify.sh with transformation flags enabled
 *     and endpoints pointing at http://127.0.0.1:19000/<spoke> (see run-transformation-verify.sh)
 */
import { spawn } from 'node:child_process'
import crypto from 'node:crypto'
import { fileURLToPath } from 'node:url'
import path from 'node:path'

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const ADMIN = process.env.CE_ADMIN_URL || 'http://127.0.0.1:8104'
const COMMERCE = process.env.CE_COMMERCE_URL || 'http://127.0.0.1:8110'
const PAYMENT = process.env.CE_PAYMENT_URL || 'http://127.0.0.1:8111'
const INTEGRATION = process.env.CE_INTEGRATION_URL || 'http://127.0.0.1:8112'
const MANAGEMENT = process.env.CE_MANAGEMENT_URL || 'http://127.0.0.1:8113'
const MOCK_PORT = Number(process.env.MOCK_EXTERNAL_PORT || '19000')
const MOCK = process.env.CE_MOCK_URL || `http://127.0.0.1:${MOCK_PORT}`

const results = []
let failed = 0
function logPass(name, detail) {
  results.push({ name, ok: true })
  console.log(`[verify] PASS ${name}${detail ? ` (${detail})` : ''}`)
}
function logFail(name, err) {
  results.push({ name, ok: false, error: String(err?.message || err) })
  failed++
  console.log(`[verify] FAIL ${name}: ${err?.message || err}`)
}
async function step(name, fn) {
  try {
    const detail = await fn()
    logPass(name, detail)
  } catch (err) {
    logFail(name, err)
  }
}
function assert(condition, message) {
  if (!condition) throw new Error(message)
}
function assertEq(actual, expected, message) {
  if (actual !== expected) throw new Error(`${message}: expected=${expected}, actual=${actual}`)
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
async function waitUrl(url, timeoutMs = 45000) {
  const start = Date.now()
  while (Date.now() - start < timeoutMs) {
    try {
      const r = await fetch(url)
      if (r.ok) return
    } catch { /* retry */ }
    await sleep(400)
  }
  throw new Error(`Timed out waiting for ${url}`)
}

async function http(method, base, pathname, options = {}) {
  const { token, headers = {}, body, form } = options
  const finalHeaders = { Accept: 'application/json', ...headers }
  if (token) finalHeaders.Authorization = `Bearer ${token}`
  let payload
  if (form) {
    finalHeaders['Content-Type'] = 'application/x-www-form-urlencoded'
    payload = new URLSearchParams(form).toString()
  } else if (body !== undefined) {
    finalHeaders['Content-Type'] = 'application/json'
    payload = typeof body === 'string' ? body : JSON.stringify(body)
  }
  const res = await fetch(`${base}${pathname}`, { method, headers: finalHeaders, body: payload })
  const text = await res.text()
  let json = null
  try { json = text ? JSON.parse(text) : null } catch { /* keep text */ }
  return { status: res.status, json, text, headers: res.headers }
}
function dataOf(response) {
  if (response.json && Object.prototype.hasOwnProperty.call(response.json, 'data')) return response.json.data
  return response.json
}
function scopeHeaders(extra = {}) {
  return {
    'X-CE-Tenant-Id': 'maison-a',
    'X-CE-Maison-Id': 'maison-a',
    'X-CE-Market-Id': 'cn',
    'X-CE-Selling-Entity-Id': 'SE-CARTIER-CN',
    'X-CE-Workspace-Id': 'maison-cartier',
    'X-CE-Workspace-Type': 'maison',
    'X-CE-Customer-Id': 'SYN-CUST-VIC-1001',
    'X-CE-Session-Id': 'dtc-session-mock-1',
    ...extra,
  }
}
function signJwt(claims, secret) {
  const header = Buffer.from(JSON.stringify({ alg: 'HS256', typ: 'JWT' })).toString('base64url')
  const payload = Buffer.from(JSON.stringify(claims)).toString('base64url')
  const sig = crypto.createHmac('sha256', secret).update(`${header}.${payload}`).digest('base64url')
  return `${header}.${payload}.${sig}`
}
function hmacHex(secret, value) {
  return crypto.createHmac('sha256', secret).update(value).digest('hex')
}

async function main() {
  const mockSecret = process.env.CE_AUTH_HMAC_SECRET || 'local-dev-hmac-secret-change-me-32bytes'
  const internalToken = process.env.CE_INTERNAL_SERVICE_TOKEN || 'local-dev-internal-service-token-change-me'
  const webhookSecret = process.env.CE_MYACCESS_WEBHOOK_SECRET || 'local-dev-myaccess-webhook-secret'
  const integrationCallbackSecret = process.env.CE_INTEGRATION_CALLBACK_SECRET || 'local-dev-integration-callback-secret-change-me'

  const mock = spawn(process.execPath, [path.join(ROOT, 'scripts/mock-external-services.mjs'), '--port', String(MOCK_PORT)], {
    cwd: ROOT, stdio: ['ignore', 'pipe', 'pipe'],
  })
  mock.stdout.on('data', (chunk) => process.env.CE_VERIFY_MOCK_LOG ? process.stdout.write(String(chunk)) : null)
  mock.stderr.on('data', (chunk) => process.stderr.write(String(chunk)))

  try {
    await waitUrl(`${MOCK}/health`, 10000)
    await waitUrl(`${ADMIN}/admin/api/v1/health`, 45000)
    await waitUrl(`${COMMERCE}/actuator/health`, 45000)
    await waitUrl(`${PAYMENT}/actuator/health`, 45000)
    await waitUrl(`${INTEGRATION}/actuator/health`, 45000)
    await waitUrl(`${MANAGEMENT}/actuator/health`, 45000)

    const login = await http('POST', ADMIN, '/admin/api/v1/auth/login', {
      body: { username: 'admin', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
    })
    const adminToken = dataOf(login)?.token
    assert(adminToken, `admin login failed: ${login.status} ${login.text.slice(0, 200)}`)
    const authHeaders = scopeHeaders({
      'X-CE-Workspace-Id': 'group-richemont', 'X-CE-Workspace-Type': 'group',
    })
    const maisonHeaders = scopeHeaders()
    const defaultWebClient = dataOf(await http('POST', MANAGEMENT, '/api/v1/identity/access/clients', {
      token: adminToken, headers: maisonHeaders,
      body: { channel: 'WEB', scopes: 'order:read,order:write' },
    }))
    assert(defaultWebClient.clientId && defaultWebClient.clientSecret,
      `default DTC web client create failed: ${JSON.stringify(defaultWebClient)}`)
    const dtcHeaders = (extra = {}) => scopeHeaders({
      'X-CE-Channel-Client-Id': defaultWebClient.clientId,
      'X-CE-Channel-Client-Secret': defaultWebClient.clientSecret,
      ...extra,
    })

    await step('permission effective view exposes roles, MFA and step-up permissions', async () => {
      const eff = await http('GET', ADMIN, '/admin/api/v1/permissions/effective', { token: adminToken, headers: authHeaders })
      assertEq(eff.status, 200, `effective status ${eff.text.slice(0, 120)}`)
      const data = dataOf(eff)
      assert(Array.isArray(data.effectivePermissions) && data.effectivePermissions.includes('oc:payment:refund'), 'effective permissions missing refund')
      assert(data.mfaAuthenticated === true, 'mfaAuthenticated should be true for dev token')
      assert(data.stepUpPermissions.some((p) => p.permCode === 'oc:payment:refund'), 'step-up list missing refund')
      const perms = await http('GET', ADMIN, '/admin/api/v1/permissions?page=0&size=300', { token: adminToken, headers: authHeaders })
      const refund = dataOf(perms).data.find((p) => p.permCode === 'oc:payment:refund')
      assert(refund && refund.risk === 'HIGH' && refund.stepUpRequired === true, 'permission metadata missing HIGH/stepUp for refund')
      return `${data.effectivePermissions.length} effective, ${data.stepUpPermissions.length} step-up`
    })

    await step('step-up negative: non-MFA token rejected on high-risk integration operation', async () => {
      const nowSec = Math.floor(Date.now() / 1000)
      const noMfa = signJwt({
        sub: 'integrator-1', preferred_username: 'integrator', kind: 'SERVICE',
        roles: ['integrator'], realm_access: { roles: ['integrator'] },
        iss: 'ce-local-dev', aud: ['integration-api'], tenant: 'maison-a',
        scope: 'admin', iat: nowSec, exp: nowSec + 300,
        jti: crypto.randomUUID(),
      }, mockSecret)
      const res = await http('POST', INTEGRATION, '/api/v1/integrations/connectors/config/validate', {
        token: noMfa, headers: maisonHeaders, body: { connectors: [] },
      })
      assertEq(res.status, 403, `expected 403 STEP_UP_REQUIRED, got ${res.status} ${res.text.slice(0, 160)}`)
      assert(res.text.includes('STEP_UP_REQUIRED'), `response missing STEP_UP_REQUIRED: ${res.text.slice(0, 200)}`)
      const mfaAdmin = await http('POST', INTEGRATION, '/api/v1/integrations/connectors/config/validate', {
        token: adminToken, headers: maisonHeaders, body: { connectors: [] },
      })
      assert(mfaAdmin.status === 200 || mfaAdmin.status === 400, `mfa admin token should pass step-up gate, got ${mfaAdmin.status}`)
      return 'non-MFA=403 STEP_UP_REQUIRED'
    })

    const runId = Date.now().toString(36).toUpperCase()
    let omsOrderNo = `DTC-${runId}`

    await step('spoke readiness + telemetry show live external integrations', async () => {
      const spokes = await http('GET', INTEGRATION, '/api/v1/integrations/spokes', { token: adminToken, headers: maisonHeaders })
      assertEq(spokes.status, 200, 'spokes status')
      const rows = dataOf(spokes).spokes
      for (const key of ['oms', 'crm', 'ocp', 'carrier', 'marketplace2', 'antifraud']) {
        const row = rows.find((r) => r.key === key)
        assert(row && row.mode === 'live' && !row.failClosed, `spoke ${key} not live/ready: ${JSON.stringify(row)}`)
      }
      return rows.map((r) => `${r.key}:${r.mode}`).join(',')
    })

    await step('Adapter mapping version governance: draft validation, maker-checker, activation and rollback', async () => {
      const integratorLogin = await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: 'integrator', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })
      const integratorToken = dataOf(integratorLogin)?.token
      assert(integratorToken, `integrator login failed: ${integratorLogin.status}`)
      const draft = await http('POST', INTEGRATION, '/api/v1/integrations/mappings', {
        token: integratorToken, headers: maisonHeaders,
        body: { provider: 'OMS', direction: 'REQUEST', mappingKey: `order.handoff.${runId}`, mapping: { orderNo: 'externalOrderNo', 'items[].sku': 'lines[].skuCode' } },
      })
      assertEq(draft.status, 201, `mapping draft ${draft.text.slice(0, 220)}`)
      const v1 = dataOf(draft)
      assertEq(v1.status, 'DRAFT', 'mapping draft status')
      assert(v1.id && v1.versionNo === 1 && v1.checksum, `bad mapping draft: ${JSON.stringify(v1)}`)
      const selfApprove = await http('POST', INTEGRATION, `/api/v1/integrations/mappings/${v1.id}/approve`, {
        token: integratorToken, headers: maisonHeaders, body: {},
      })
      assertEq(selfApprove.status, 403, `creator self-approval must be 403, got ${selfApprove.status}`)
      const approve1 = await http('POST', INTEGRATION, `/api/v1/integrations/mappings/${v1.id}/approve`, {
        token: adminToken, headers: maisonHeaders, body: {},
      })
      assertEq(approve1.status, 200, `mapping approve ${approve1.text.slice(0, 200)}`)
      assertEq(dataOf(approve1).status, 'APPROVED', 'mapping approved status')
      const activate1 = await http('POST', INTEGRATION, `/api/v1/integrations/mappings/${v1.id}/activate`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(activate1.status, 200, `mapping activate ${activate1.text.slice(0, 200)}`)
      assertEq(dataOf(activate1).status, 'ACTIVE', 'mapping v1 active')
      const active = await http('GET', INTEGRATION, `/api/v1/integrations/mappings/active?provider=OMS&direction=REQUEST&mappingKey=${encodeURIComponent(`order.handoff.${runId}`)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(active.status, 200, `mapping active lookup ${active.text.slice(0, 200)}`)
      assertEq(dataOf(active).versionNo, 1, 'active mapping version')

      const draft2 = await http('POST', INTEGRATION, '/api/v1/integrations/mappings', {
        token: integratorToken, headers: maisonHeaders,
        body: { provider: 'OMS', direction: 'REQUEST', mappingKey: `order.handoff.${runId}`, mapping: { orderNo: 'externalOrderNumber' } },
      })
      assertEq(draft2.status, 201, `mapping draft2 ${draft2.text.slice(0, 200)}`)
      const v2 = dataOf(draft2)
      assertEq(v2.versionNo, 2, 'mapping version increments')
      await http('POST', INTEGRATION, `/api/v1/integrations/mappings/${v2.id}/approve`, { token: adminToken, headers: maisonHeaders, body: {} })
      const activate2 = await http('POST', INTEGRATION, `/api/v1/integrations/mappings/${v2.id}/activate`, { token: adminToken, headers: maisonHeaders })
      assertEq(activate2.status, 200, `mapping activate2 ${activate2.text.slice(0, 200)}`)
      const history = await http('GET', INTEGRATION, `/api/v1/integrations/mappings?provider=OMS&mappingKey=${encodeURIComponent(`order.handoff.${runId}`)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(history.status, 200, 'mapping history')
      const versions = dataOf(history)
      assert(versions.find((v) => v.versionNo === 1).status === 'RETIRED', 'v1 should be retired after v2 activation')
      assert(versions.find((v) => v.versionNo === 2).status === 'ACTIVE', 'v2 should be active')
      const rollback = await http('POST', INTEGRATION, `/api/v1/integrations/mappings/${v1.id}/activate`, { token: adminToken, headers: maisonHeaders })
      assertEq(rollback.status, 200, `mapping rollback ${rollback.text.slice(0, 200)}`)
      assertEq(dataOf(rollback).status, 'ACTIVE', 'rollback reactivates v1')
      const invalid = await http('POST', INTEGRATION, '/api/v1/integrations/mappings', {
        token: integratorToken, headers: maisonHeaders,
        body: { provider: 'OMS', direction: 'REQUEST', mappingKey: `invalid.${runId}`, mapping: {} },
      })
      assertEq(invalid.status, 400, `empty mapping must be 400, got ${invalid.status}`)
      return `mapping=${v1.mappingKey} v1/v2 lifecycle + rollback ok`
    })

    await step('High-risk approval center: threshold, maker-checker, step-up and break-glass gate', async () => {
      const opsLeadLogin = await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: 'ops_lead', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })
      const opsLeadToken = dataOf(opsLeadLogin)?.token
      assert(opsLeadToken, `ops_lead login failed: ${opsLeadLogin.status}`)
      const request = await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals', {
        token: adminToken, headers: maisonHeaders,
        body: { actionType: 'REFUND', targetType: 'RETURN', targetId: `RMA-${runId}`, amount: 5000, currency: 'CNY', reason: 'mock high value refund' },
      })
      assertEq(request.status, 200, `approval request ${request.text.slice(0, 220)}`)
      const a = dataOf(request)
      assert(a.id && a.status === 'PENDING' && a.requester === 'admin', `bad approval: ${JSON.stringify(a)}`)
      const selfApprove = await http('POST', ADMIN, `/admin/api/v1/high-risk-approvals/${a.id}/approve`, {
        token: adminToken, headers: maisonHeaders, body: { comment: 'self' },
      })
      assertEq(selfApprove.status, 403, `self approval must be 403, got ${selfApprove.status}`)
      const approve = await http('POST', ADMIN, `/admin/api/v1/high-risk-approvals/${a.id}/approve`, {
        token: opsLeadToken, headers: maisonHeaders, body: { comment: 'independent review' },
      })
      assertEq(approve.status, 200, `approval approve ${approve.text.slice(0, 220)}`)
      const approved = dataOf(approve)
      assertEq(approved.status, 'APPROVED', 'approval approved status')
      assertEq(approved.approver, 'ops_lead', 'approval approver')
      const below = await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals', {
        token: adminToken, headers: maisonHeaders,
        body: { actionType: 'REFUND', targetType: 'RETURN', targetId: `RMA-LOW-${runId}`, amount: 500, currency: 'CNY', reason: 'below threshold' },
      })
      assertEq(below.status, 200, `threshold check ${below.text.slice(0, 200)}`)
      assertEq(dataOf(below).status, 'NOT_REQUIRED', 'below-threshold request should not require approval')
      const bg = await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals/break-glass', {
        token: adminToken, headers: maisonHeaders,
        body: { actionType: 'REFUND', targetType: 'RETURN', targetId: `RMA-BG-${runId}`, reason: 'emergency break glass drill' },
      })
      assertEq(bg.status, 403, `break-glass disabled should be 403, got ${bg.status}`)
      const notPending = await http('POST', ADMIN, `/admin/api/v1/high-risk-approvals/${a.id}/reject`, {
        token: opsLeadToken, headers: maisonHeaders, body: { comment: 'x' },
      })
      assertEq(notPending.status, 409, `already approved request cannot be rejected, got ${notPending.status}`)
      return `request=${a.requestNo} approvedBy=ops_lead belowThreshold=NOT_REQUIRED breakGlass=403`
    })

    await step('OMS full chain operations call mock external API with scope/idempotency/customization', async () => {
      const handoffBody = {
        orderNo: omsOrderNo, currency: 'CNY', storeCode: 'STORE-WEB-001',
        items: [{ sku: 'RING-001', quantity: 1, unitPrice: 128000 }],
        customization: { engraving: 'A&B', size: '52' },
      }
      const handoff = await http('POST', INTEGRATION, '/api/v1/integrations/oms/handoff', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `handoff-${runId}` }, body: handoffBody,
      })
      assertEq(handoff.status, 200, `handoff ${handoff.text.slice(0, 200)}`)
      const h = dataOf(handoff)
      assert(h.status === 'ACCEPTED' && h.simulated === false && h.source === 'SPOKE_HTTP:oms', `unexpected handoff: ${JSON.stringify(h)}`)
      assert(h.omsOrderNo === `OMS-${omsOrderNo}`, `omsOrderNo mismatch: ${h.omsOrderNo}`)
      const replay = await http('POST', INTEGRATION, '/api/v1/integrations/oms/handoff', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `handoff-${runId}` }, body: handoffBody,
      })
      assertEq(dataOf(replay).omsOrderNo, h.omsOrderNo, 'idempotency replay changed omsOrderNo')

      const cancel = await http('POST', INTEGRATION, `/api/v1/integrations/oms/orders/${encodeURIComponent(omsOrderNo)}/cancel`, {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `cancel-${runId}` }, body: { reason: 'mock cancel' },
      })
      assertEq(cancel.status, 200, `cancel ${cancel.text.slice(0, 160)}`)
      assertEq(dataOf(cancel).status, 'CANCELLED', 'cancel status')

      const modify = await http('POST', INTEGRATION, `/api/v1/integrations/oms/orders/${encodeURIComponent(omsOrderNo)}/modify`, {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `modify-${runId}` }, body: { changes: { shippingAddress: 'Mock Rd 1' } },
      })
      assertEq(dataOf(modify).status, 'UPDATED', 'modify status')

      const status = await http('GET', INTEGRATION, `/api/v1/integrations/oms/orders/${encodeURIComponent(omsOrderNo)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(dataOf(status).status, 'ALLOCATED', 'oms order status')

      const inv = await http('POST', INTEGRATION, '/api/v1/integrations/oms/inventory/sync', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `inv-${runId}` }, body: { sku: 'RING-001', quantity: 12, nodeCode: 'SH001' },
      })
      assertEq(dataOf(inv).status, 'SYNCED', 'inventory sync status')

      const pre = await http('POST', INTEGRATION, '/api/v1/integrations/oms/preorder', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `pre-${runId}` }, body: { sku: 'RING-001', quantity: 1 },
      })
      assertEq(dataOf(pre).status, 'RESERVED', 'preorder status')

      const fapiao = await http('POST', INTEGRATION, '/api/v1/integrations/oms/fapiao', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `fp-${runId}` }, body: { orderNo: omsOrderNo, title: 'Mock Client' },
      })
      assertEq(dataOf(fapiao).status, 'ISSUED', 'oms fapiao passthrough status')

      const logged = await http('GET', MOCK, '/admin/requests?path=/oms/orders/handoff')
      const handoffReq = logged.json.requests.find((r) => r.body && r.body.customization && r.body.customization.engraving === 'A&B')
      assert(handoffReq, 'mock OMS did not receive customization attribute')
      assert(handoffReq.body.customizationContentHash && handoffReq.body.customizationContentHash.length === 64,
        `mock OMS handoff missing customizationContentHash: ${JSON.stringify(handoffReq.body)}`)
      return `order=${omsOrderNo}`
    })

    await step('CRM identity, Carrier operations and failure fail-closed', async () => {
      const crm = await http('POST', INTEGRATION, '/api/v1/integrations/crm/identity-verify', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `crm-${runId}` }, body: { customerId: 'SYN-CUST-VIC-1001' },
      })
      assertEq(crm.status, 200, `crm ${crm.text.slice(0, 160)}`)
      assertEq(dataOf(crm).verified, true, 'crm verified')
      const unverified = await http('POST', INTEGRATION, '/api/v1/integrations/crm/identity-verify', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `crm-u-${runId}` }, body: { customerId: 'UNVERIFIED-1' },
      })
      assertEq(dataOf(unverified).verified, false, 'crm unverified should not be true')

      const addr = await http('POST', INTEGRATION, '/api/v1/integrations/carrier/address/validate', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `addr-${runId}` }, body: { address: '1 Mock Road, Shanghai' },
      })
      assertEq(dataOf(addr).valid, true, 'carrier address validation')
      const pickup = await http('POST', INTEGRATION, '/api/v1/integrations/carrier/pickups', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `pickup-${runId}` }, body: { orderNo: omsOrderNo, address: '1 Mock Road' },
      })
      assertEq(dataOf(pickup).status, 'BOOKED', 'carrier pickup booking')
      const tracking = await http('GET', INTEGRATION, '/api/v1/integrations/carrier/tracking/SF-MOCK-1', {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(dataOf(tracking).status, 'IN_TRANSIT', 'carrier tracking')
      const rates = await http('POST', INTEGRATION, '/api/v1/integrations/carrier/rates', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `rates-${runId}` },
        body: { address: '1 Mock Road, Shanghai', weight: 1.2 },
      })
      assertEq(rates.status, 200, `carrier rates ${rates.text.slice(0, 200)}`)
      assert(Array.isArray(dataOf(rates).quotes) && dataOf(rates).quotes.length >= 2, 'carrier rate quotes missing')
      const label = await http('POST', INTEGRATION, '/api/v1/integrations/carrier/labels', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `label-${runId}` },
        body: { orderNo: omsOrderNo, address: '1 Mock Road, Shanghai' },
      })
      assertEq(label.status, 200, `carrier label ${label.text.slice(0, 200)}`)
      assertEq(dataOf(label).status, 'CREATED', 'carrier label created')
      assert(dataOf(label).labelNo && dataOf(label).trackingNo, 'carrier label references missing')
      const pickupCancel = await http('POST', INTEGRATION, `/api/v1/integrations/carrier/pickups/${encodeURIComponent(dataOf(pickup).bookingNo)}/cancel`, {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `pickup-cancel-${runId}` },
        body: { reason: 'mock cancel' },
      })
      assertEq(pickupCancel.status, 200, `carrier pickup cancel ${pickupCancel.text.slice(0, 200)}`)
      assertEq(dataOf(pickupCancel).status, 'CANCELLED', 'carrier pickup cancelled')

      await http('POST', MOCK, '/admin/scenario', { body: { path: '/crm/identity/verify', status: 500, body: { error: 'mock unavailable' } } })
      const failed = await http('POST', INTEGRATION, '/api/v1/integrations/crm/identity-verify', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `crm-fail-${runId}` }, body: { customerId: 'SYN-CUST-VIC-1001' },
      })
      assertEq(failed.status, 503, `CRM failure should fail closed 503, got ${failed.status}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })

      const telemetry = await http('GET', INTEGRATION, '/api/v1/integrations/spokes/telemetry', { token: adminToken, headers: maisonHeaders })
      const omsTel = dataOf(telemetry).spokes.find((r) => r.key === 'oms')
      assert(omsTel && omsTel.totalRequests > 0 && omsTel.successCount > 0, `telemetry not recorded: ${JSON.stringify(omsTel)}`)
      return `crm/carrier ok; oms telemetry total=${omsTel.totalRequests}`
    })

    await step('OCP/BTQ incremental sync idempotent projection + checkpoint', async () => {
      const first = await http('POST', INTEGRATION, '/api/v1/integrations/sync/ocp/run', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `ocp-${runId}` }, body: {},
      })
      assertEq(first.status, 200, `ocp sync ${first.text.slice(0, 200)}`)
      const r1 = dataOf(first)
      assertEq(r1.status, 'SUCCESS', 'ocp sync status')
      assertEq(r1.sourceSystem, 'OCP_BTQ', 'ocp sourceSystem')
      assert(r1.itemsSynced >= 8, `expected >=8 OCP items synced (including stock), got ${r1.itemsSynced}`)
      const domain1 = await http('GET', INTEGRATION, '/api/v1/integrations/master-data/product?size=100', { token: adminToken, headers: maisonHeaders })
      const items1 = dataOf(domain1).items.filter((i) => i.sourceSystem === 'OCP_BTQ')
      assert(items1.length === 3, `expected 3 OCP products, got ${items1.length}`)
      assert(items1.some((i) => i.sourceId === 'OCP-SKU-1001' && i.version === 'v3'), 'OCP product version/upsert missing')
      const stockDomain = await http('GET', INTEGRATION, '/api/v1/integrations/master-data/stock?size=100', {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(stockDomain.status, 200, `OCP stock projection read ${stockDomain.text.slice(0, 200)}`)
      const stockItems = dataOf(stockDomain).items.filter((i) => i.sourceSystem === 'OCP_BTQ')
      assert(stockItems.length >= 1 && stockItems.every((i) => i.sourceId && i.version),
        `OCP stock projection should be readable: ${JSON.stringify(stockItems)}`)
      const customOptions = await http('GET', COMMERCE, '/api/v1/customization/options?sku=RING-001', {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(customOptions.status, 200, `customization options ${customOptions.text.slice(0, 200)}`)
      assert(Array.isArray(dataOf(customOptions).options) && dataOf(customOptions).options.length >= 2,
        `customization options missing: ${JSON.stringify(dataOf(customOptions))}`)
      const second = await http('POST', INTEGRATION, '/api/v1/integrations/sync/ocp/run', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `ocp2-${runId}` }, body: {},
      })
      assertEq(dataOf(second).status, 'SUCCESS', 'second OCP sync')
      const domain2 = await http('GET', INTEGRATION, '/api/v1/integrations/master-data/product?size=100', { token: adminToken, headers: maisonHeaders })
      const items2 = dataOf(domain2).items.filter((i) => i.sourceSystem === 'OCP_BTQ')
      assertEq(items2.length, 3, 'OCP sync duplicated projection rows')
      const status = await http('GET', INTEGRATION, '/api/v1/integrations/sync/status', { token: adminToken, headers: maisonHeaders })
      const cp = dataOf(status).checkpoints.find((c) => c.syncKey === 'ocp')
      assert(cp && cp.status === 'SUCCESS' && cp.lastSyncedAt, `OCP checkpoint missing: ${JSON.stringify(cp)}`)
      assert(typeof cp.lagSeconds === 'number', `sync lagSeconds missing: ${JSON.stringify(cp)}`)

      await http('POST', MOCK, '/admin/scenario', { body: { path: '/ocp/feed', body: { items: [{ version: 'v1', payload: { name: 'Broken' } }] } } })
      const invalidFeed = await http('POST', INTEGRATION, '/api/v1/integrations/sync/ocp/run', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `ocp-invalid-${runId}` }, body: { domains: ['product'] },
      })
      assertEq(invalidFeed.status, 503, `invalid OCP feed must fail closed 503, got ${invalidFeed.status}`)
      const afterInvalid = await http('GET', INTEGRATION, '/api/v1/integrations/sync/status', { token: adminToken, headers: maisonHeaders })
      const invalidCp = dataOf(afterInvalid).checkpoints.find((c) => c.syncKey === 'ocp')
      assert(invalidCp && invalidCp.status === 'FAILED' && /sourceId/i.test(invalidCp.lastError || ''), `invalid feed checkpoint wrong: ${JSON.stringify(invalidCp)}`)
      const preserved = await http('GET', INTEGRATION, '/api/v1/integrations/master-data/product?size=100', { token: adminToken, headers: maisonHeaders })
      const preservedProduct = dataOf(preserved).items.find((i) => i.sourceId === 'OCP-SKU-1001')
      assert(preservedProduct && preservedProduct.version === 'v3', `invalid feed overwrote last valid projection: ${JSON.stringify(preservedProduct)}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })

      await http('POST', MOCK, '/admin/scenario', { body: { path: '/ocp/feed', body: { items: [
        { sourceId: 'OCP-SKU-1001', version: 'v1', payload: { sku: 'OCP-SKU-1001', name: 'Stale Overwrite Attempt' } },
      ] } } })
      const conflictRun = await http('POST', INTEGRATION, '/api/v1/integrations/sync/ocp/run', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `ocp-conflict-${runId}` }, body: { domains: ['product'], mode: 'replay' },
      })
      assertEq(conflictRun.status, 200, `conflict run ${conflictRun.text.slice(0, 200)}`)
      assert(dataOf(conflictRun).conflicts >= 1, `expected conflict count >=1: ${JSON.stringify(dataOf(conflictRun))}`)
      const afterConflict = await http('GET', INTEGRATION, '/api/v1/integrations/master-data/product?size=100', { token: adminToken, headers: maisonHeaders })
      const kept = dataOf(afterConflict).items.find((i) => i.sourceId === 'OCP-SKU-1001')
      assert(kept && kept.version === 'v3' && kept.payload?.name === 'OCP Synced Ring', `stale version overwrote projection: ${JSON.stringify(kept)}`)
      const conflicts = await http('GET', INTEGRATION, '/api/v1/integrations/sync/conflicts', { token: adminToken, headers: maisonHeaders })
      assertEq(conflicts.status, 200, 'sync conflicts endpoint')
      assert(dataOf(conflicts).data.some((c) => c.sourceId === 'OCP-SKU-1001' && c.resolution === 'KEPT_EXISTING_OLDER_INCOMING'), 'sync conflict not recorded')
      await http('POST', MOCK, '/admin/reset', { body: {} })

      const resetCp = await http('POST', INTEGRATION, '/api/v1/integrations/sync/ocp/checkpoint/reset', { token: adminToken, headers: maisonHeaders })
      assertEq(resetCp.status, 200, `checkpoint reset ${resetCp.text.slice(0, 200)}`)
      assertEq(dataOf(resetCp).cursor, null, 'checkpoint reset must clear cursor')
      const backfill = await http('POST', INTEGRATION, '/api/v1/integrations/sync/ocp/run', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `ocp-backfill-${runId}` }, body: { mode: 'backfill', domains: ['product'] },
      })
      assertEq(backfill.status, 200, `backfill run ${backfill.text.slice(0, 200)}`)
      assertEq(dataOf(backfill).mode, 'backfill', 'backfill mode echoed')
      return `items=${r1.itemsSynced} stock=${stockItems.length} cursor=${r1.cursor} conflicts=${dataOf(conflictRun).conflicts} backfill=ok`
    })

    await step('Marketplace read-only order sync + idempotency + failure checkpoint', async () => {
      const first = await http('POST', INTEGRATION, '/api/v1/integrations/sync/marketplace2/run', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `mkt-${runId}` }, body: {},
      })
      assertEq(first.status, 200, `marketplace sync ${first.text.slice(0, 200)}`)
      const r1 = dataOf(first)
      assertEq(r1.status, 'SUCCESS', 'marketplace sync status')
      assertEq(r1.readOnly, true, 'marketplace sync readOnly flag')
      const firstCreated = r1.created ?? 0
      const firstIdempotent = r1.idempotent ?? 0
      assert(firstCreated === 2 || (firstCreated === 0 && firstIdempotent === 2),
        `expected 2 created on fresh run or 2 idempotent on rerun, got ${JSON.stringify(r1)}`)
      const list = await http('GET', ADMIN, '/admin/api/v1/orders?search=TMALL-MOCK-001', { token: adminToken, headers: maisonHeaders })
      assertEq(list.status, 200, 'admin order list')
      const order = dataOf(list).data.find((o) => o.orderNo === 'TMALL-MOCK-001')
      assert(order && order.readOnly === true && order.channelGroup === 'MARKETPLACE' && order.sourceSystem === 'MARKETPLACE_SYNC',
        `marketplace order not read-only/projected: ${JSON.stringify(order)}`)
      const confirm = await http('POST', COMMERCE, `/api/v1/orders/${order.id}/confirm`, { token: adminToken, headers: maisonHeaders })
      assertEq(confirm.status, 403, `marketplace confirm must be 403, got ${confirm.status}`)
      const second = await http('POST', INTEGRATION, '/api/v1/integrations/sync/marketplace2/run', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `mkt2-${runId}` }, body: {},
      })
      const r2 = dataOf(second)
      assertEq(r2.created, 0, 'second marketplace sync created duplicates')
      assertEq(r2.idempotent, 2, `second marketplace sync idempotent expected 2: ${JSON.stringify(r2)}`)
      const after = await http('GET', ADMIN, '/admin/api/v1/orders?search=TMALL-MOCK-001', { token: adminToken, headers: maisonHeaders })
      assertEq(dataOf(after).data.filter((o) => o.orderNo === 'TMALL-MOCK-001').length, 1, 'duplicate marketplace order rows')

      await http('POST', MOCK, '/admin/scenario', { body: { path: '/marketplace2/orders', status: 500, body: { error: 'mock marketplace down' } } })
      const failedRun = await http('POST', INTEGRATION, '/api/v1/integrations/sync/marketplace2/run', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `mkt-fail-${runId}` }, body: {},
      })
      assertEq(failedRun.status, 503, `marketplace failure should 503, got ${failedRun.status}`)
      const status = await http('GET', INTEGRATION, '/api/v1/integrations/sync/status', { token: adminToken, headers: maisonHeaders })
      const cp = dataOf(status).checkpoints.find((c) => c.syncKey === 'marketplace2')
      assert(cp && cp.status === 'FAILED' && cp.lastError && cp.stale === true, `failed checkpoint stale missing: ${JSON.stringify(cp)}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })
      return `orders=2 idempotentReplay=2`
    })

    await step('Marketplace read-only mirror: after-sales/settlement sync, stale failure and discrepancy detection', async () => {
      const first = await http('POST', INTEGRATION, '/api/v1/integrations/marketplace2/mirror/sync', { token: adminToken, headers: maisonHeaders })
      assertEq(first.status, 200, `mirror sync ${first.text.slice(0, 220)}`)
      const m1 = dataOf(first)
      assertEq(m1.readOnly, true, 'marketplace mirror readOnly')
      assert(m1.afterSalesSynced >= 2 && m1.settlementsSynced >= 2, `mirror counts wrong: ${JSON.stringify(m1)}`)
      assert(m1.discrepancyCount >= 1, `settlement discrepancy not detected: ${JSON.stringify(m1)}`)
      const list = await http('GET', INTEGRATION, '/api/v1/integrations/marketplace2/mirror?recordType=SETTLEMENT', { token: adminToken, headers: maisonHeaders })
      assertEq(list.status, 200, `mirror list ${list.text.slice(0, 200)}`)
      assertEq(dataOf(list).readOnly, true, 'mirror list readOnly')
      assert(dataOf(list).data.length >= 2, 'mirror settlement rows missing')
      const discrepancies = await http('GET', INTEGRATION, '/api/v1/integrations/marketplace2/mirror/discrepancies', { token: adminToken, headers: maisonHeaders })
      assert(dataOf(discrepancies).data.some((d) => d.externalId === 'SETTLE-002' && d.discrepancyType === 'SETTLEMENT_AMOUNT_MISMATCH'),
        'settlement discrepancy record missing')
      const second = await http('POST', INTEGRATION, '/api/v1/integrations/marketplace2/mirror/sync', { token: adminToken, headers: maisonHeaders })
      assertEq(dataOf(second).skippedOlderVersions, 4, 'repeat mirror sync should skip same/older versions')
      await http('POST', MOCK, '/admin/scenario', { body: { path: '/marketplace2/after-sales', status: 500, body: { error: 'mirror down' } } })
      const failed = await http('POST', INTEGRATION, '/api/v1/integrations/marketplace2/mirror/sync', { token: adminToken, headers: maisonHeaders })
      assertEq(failed.status, 503, `mirror failure must be 503, got ${failed.status}`)
      const stale = await http('GET', INTEGRATION, '/api/v1/integrations/marketplace2/mirror?staleOnly=true', { token: adminToken, headers: maisonHeaders })
      assert(dataOf(stale).data.length >= 1 && dataOf(stale).data.every((r) => r.stale === true), 'mirror rows not marked stale on failure')
      await http('POST', MOCK, '/admin/reset', { body: {} })
      const recovered = await http('POST', INTEGRATION, '/api/v1/integrations/marketplace2/mirror/sync', { token: adminToken, headers: maisonHeaders })
      assertEq(recovered.status, 200, `mirror recovery ${recovered.text.slice(0, 200)}`)
      return `afterSales=${m1.afterSalesSynced} settlements=${m1.settlementsSynced} discrepancies=${m1.discrepancyCount}`
    })

    let dtcOrderNo = null
    let dtcPaymentIntent = null
    let failOrderRef = null
    await step('DTC unified ingress basket->checkout->quote->order->payment intent + failure gates', async () => {
      const webClient = dataOf(await http('POST', MANAGEMENT, '/api/v1/identity/access/clients', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'WEB', scopes: 'order:read,order:write', storeScope: 'STORE-WEB-001' },
      }))
      assert(webClient.clientId && webClient.clientSecret, `web channel client create failed: ${JSON.stringify(webClient)}`)
      const miniClient = dataOf(await http('POST', MANAGEMENT, '/api/v1/identity/access/clients', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'MINI_PROGRAM', scopes: 'order:read,order:write' },
      }))
      assert(miniClient.clientId && miniClient.clientSecret, `mini channel client create failed: ${JSON.stringify(miniClient)}`)
      const custHeaders = scopeHeaders({
        'X-CE-Channel-Client-Id': webClient.clientId,
        'X-CE-Channel-Client-Secret': webClient.clientSecret,
      })
      const basket = await http('POST', COMMERCE, '/api/v1/dtc/web/baskets', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-basket-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [{ sku: 'RING-001', quantity: 1 }] },
      })
      assertEq(basket.status, 201, `dtc basket ${basket.text.slice(0, 200)}`)
      const b = dataOf(basket)
      assert(b.cartNo && b.items.length === 1 && b.channel === 'WEB', `bad basket: ${JSON.stringify(b)}`)
      const replay = await http('POST', COMMERCE, '/api/v1/dtc/web/baskets', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-basket-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [{ sku: 'RING-001', quantity: 1 }] },
      })
      assertEq(dataOf(replay).cartNo, b.cartNo, 'DTC basket idempotent replay returned a different cart')

      // extended channel enabled in this verification stack
      const mini = await http('POST', COMMERCE, '/api/v1/dtc/mini_program/baskets', {
        token: adminToken, headers: {
          'X-CE-Tenant-Id': 'maison-a', 'X-CE-Maison-Id': 'maison-a', 'X-CE-Market-Id': 'cn',
          'X-CE-Selling-Entity-Id': 'SE-CARTIER-CN', 'X-CE-Session-Id': 'mini-session-1',
          'X-CE-Channel-Client-Id': miniClient.clientId, 'X-CE-Channel-Client-Secret': miniClient.clientSecret,
          'Idempotency-Key': `dtc-mini-${runId}`,
        },
        body: { currency: 'CNY', items: [] },
      })
      assertEq(mini.status, 201, `mini_program basket ${mini.text.slice(0, 160)}`)
      assertEq(dataOf(mini).channel, 'MINI_PROGRAM', 'mini_program channel label')
      const marketplace = await http('POST', COMMERCE, '/api/v1/dtc/tmall/baskets', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-tmall-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', currency: 'CNY', items: [] },
      })
      assertEq(marketplace.status, 403, `DTC marketplace channel must be rejected 403, got ${marketplace.status}`)

      const checkout = await http('POST', COMMERCE, `/api/v1/dtc/web/baskets/${b.cartNo}/checkout`, {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-co-${runId}` }, body: {},
      })
      assertEq(checkout.status, 201, `dtc checkout ${checkout.text.slice(0, 200)}`)
      const co = dataOf(checkout)
      assert(co.cartNo && co.type === 'Checkout' && co.items.length === 1, `bad checkout: ${JSON.stringify(co)}`)

      const quote = await http('POST', COMMERCE, '/api/v1/dtc/web/quotes', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-quote-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', currency: 'CNY', cartId: b.cartNo, checkoutCartId: co.cartNo, storeCode: 'STORE-WEB-001' },
      })
      assertEq(quote.status, 201, `dtc quote ${quote.text.slice(0, 300)}`)
      const q = dataOf(quote)
      assert(q.quoteNo && q.totalAmount, `bad quote: ${JSON.stringify(q)}`)

      // risk live gate: REVIEW must not become an accepted draft
      await http('POST', MOCK, '/admin/scenario', { body: { path: '/risk/evaluate', body: { decision: 'REVIEW', reason: 'mock risk review' } } })
      const reviewOrder = await http('POST', COMMERCE, '/api/v1/dtc/web/orders', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-order-review-${runId}` },
        body: { quoteNo: q.quoteNo, currency: 'CNY', customerId: 'SYN-CUST-VIC-1001', cartId: b.cartNo, checkoutCartId: co.cartNo },
      })
      assert(reviewOrder.status === 202 || reviewOrder.status === 409 || reviewOrder.status === 422,
        `risk REVIEW order should be pending/rejected, got ${reviewOrder.status} ${reviewOrder.text.slice(0, 200)}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })

      // Create a fresh quote/order for the happy path because prior quote may be consumed/pending.
      const basket2 = await http('POST', COMMERCE, '/api/v1/dtc/web/baskets', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-basket2-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [{ sku: 'NECK-001', quantity: 1 }] },
      })
      const b2 = dataOf(basket2)
      const co2 = dataOf(await http('POST', COMMERCE, `/api/v1/dtc/web/baskets/${b2.cartNo}/checkout`, {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-co2-${runId}` }, body: {},
      }))
      const q2 = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/quotes', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-quote2-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', currency: 'CNY', cartId: b2.cartNo, checkoutCartId: co2.cartNo, storeCode: 'STORE-WEB-001' },
      }))
      const order = await http('POST', COMMERCE, '/api/v1/dtc/web/orders', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-order2-${runId}` },
        body: {
          quoteNo: q2.quoteNo, currency: 'CNY', customerId: 'SYN-CUST-VIC-1001',
          cartId: b2.cartNo, checkoutCartId: co2.cartNo,
          shippingAddress: { line1: '1 Nanjing Road', city: 'Shanghai', country: 'CN', postalCode: '200000' },
          notificationChannel: 'EMAIL', notificationRecipient: 'dtc.customer@example.invalid', notificationLocale: 'zh-CN',
        },
      })
      assertEq(order.status, 201, `dtc order ${order.text.slice(0, 240)}`)
      const o = dataOf(order)
      dtcOrderNo = o.orderNo
      assert(o.orderNo && o.quoteNo === q2.quoteNo && o.status === 'DRAFT', `bad DTC order: ${JSON.stringify(o)}`)
      assertEq(o.crmIdentityVerified, true, `CRM identity verification should be wired on order acceptance: ${JSON.stringify(o)}`)

      // CRM identity rejection must fail closed before order creation (UNVERIFIED* returns verified=false from mock CRM)
      const b3 = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/baskets', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-basket3-${runId}` },
        body: { customerId: 'UNVERIFIED-CUST-1', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [{ sku: 'NECK-001', quantity: 1 }] },
      }))
      const co3 = dataOf(await http('POST', COMMERCE, `/api/v1/dtc/web/baskets/${b3.cartNo}/checkout`, {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-co3-${runId}` }, body: {},
      }))
      const q3 = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/quotes', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-quote3-${runId}` },
        body: { customerId: 'UNVERIFIED-CUST-1', currency: 'CNY', cartId: b3.cartNo, checkoutCartId: co3.cartNo, storeCode: 'STORE-WEB-001' },
      }))
      const rejectedIdentity = await http('POST', COMMERCE, '/api/v1/dtc/web/orders', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-order3-${runId}` },
        body: { quoteNo: q3.quoteNo, currency: 'CNY', customerId: 'UNVERIFIED-CUST-1', cartId: b3.cartNo, checkoutCartId: co3.cartNo },
      })
      assertEq(rejectedIdentity.status, 422, `CRM unverified customer must fail closed 422, got ${rejectedIdentity.status} ${rejectedIdentity.text.slice(0, 200)}`)
      assert(rejectedIdentity.text.includes('DETECTION_RISK_REJECT'), `CRM rejection must surface DETECTION_RISK_REJECT: ${rejectedIdentity.text.slice(0, 200)}`)

      // automatic post-commit notification from order event (recipient supplied by checkout request)
      let autoNotification = null
      for (let i = 0; i < 15; i++) {
        const notifications = await http('GET', MANAGEMENT, '/api/v1/notifications?page=0&size=100', { token: adminToken, headers: maisonHeaders })
        const rows = dataOf(notifications)?.data || []
        autoNotification = rows.find((row) => row.referenceNo === dtcOrderNo && row.templateCode === 'ORDER_ACCEPTED')
        if (autoNotification) break
        await sleep(200)
      }
      assert(autoNotification && autoNotification.channel === 'EMAIL' && autoNotification.recipient === 'dtc.customer@example.invalid',
        `automatic order notification not found: ${JSON.stringify(autoNotification)}`)
      assert(autoNotification.status === 'SENT' && autoNotification.providerReference, `automatic notification should be SENT via provider: ${JSON.stringify(autoNotification)}`)

      const intent = await http('POST', COMMERCE, '/api/v1/dtc/web/payment-intents', {
        token: adminToken, headers: { ...custHeaders, 'Idempotency-Key': `dtc-pay-${runId}` },
        body: { orderNo: dtcOrderNo, quoteNo: q2.quoteNo, currency: 'CNY', paymentMethod: 'ALIPAY' },
      })
      assertEq(intent.status, 201, `dtc payment intent ${intent.text.slice(0, 300)}`)
      const pi = dataOf(intent)
      assert(pi.intentNo && pi.paymentNo, `bad payment intent: ${JSON.stringify(pi)}`)
      dtcPaymentIntent = pi
      return `order=${dtcOrderNo} intent=${pi.intentNo}`
    })

    await step('DTC ingress channel/device identity enforcement: scope, tamper, revocation and quota', async () => {
      const retailClient = dataOf(await http('POST', MANAGEMENT, '/api/v1/identity/access/clients', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'RETAIL', scopes: 'order:read,order:write', storeScope: 'STORE-R-1' },
      }))
      assert(retailClient.clientId && retailClient.clientSecret, `retail client create failed: ${JSON.stringify(retailClient)}`)
      const deviceId = `DTC-RETAIL-${runId}`
      const bind = await http('POST', MANAGEMENT, '/api/v1/identity/access/devices', {
        token: adminToken, headers: maisonHeaders,
        body: { deviceId, storeCode: 'STORE-R-1', channel: 'RETAIL', certificateFingerprint: 'FP-RETAIL-1' },
      })
      assertEq(bind.status, 200, `retail device bind ${bind.text.slice(0, 200)}`)

      const retailHeaders = (idempotency, fingerprint = 'FP-RETAIL-1') => scopeHeaders({
        'X-CE-Channel-Client-Id': retailClient.clientId,
        'X-CE-Channel-Client-Secret': retailClient.clientSecret,
        'X-CE-Device-Id': deviceId,
        'X-CE-Device-Fingerprint': fingerprint,
        'Idempotency-Key': idempotency,
      })
      const valid = await http('POST', COMMERCE, '/api/v1/dtc/retail/baskets', {
        token: adminToken, headers: retailHeaders(`dtc-retail-ok-${runId}`),
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-R-1', currency: 'CNY', items: [{ sku: 'RING-001', quantity: 1 }] },
      })
      assertEq(valid.status, 201, `retail ingress with valid client+device ${valid.text.slice(0, 220)}`)

      const noClient = await http('POST', COMMERCE, '/api/v1/dtc/web/baskets', {
        token: adminToken, headers: { ...scopeHeaders(), 'Idempotency-Key': `dtc-noclient-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [] },
      })
      assertEq(noClient.status, 403, `DTC ingress without channel client headers must be 403, got ${noClient.status}`)

      const crossStore = await http('POST', COMMERCE, '/api/v1/dtc/retail/baskets', {
        token: adminToken, headers: retailHeaders(`dtc-retail-cross-${runId}`),
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-R-2', currency: 'CNY', items: [] },
      })
      assertEq(crossStore.status, 403, `cross-store DTC channel client must be 403, got ${crossStore.status}`)

      const noDevice = await http('POST', COMMERCE, '/api/v1/dtc/retail/baskets', {
        token: adminToken,
        headers: scopeHeaders({
          'X-CE-Channel-Client-Id': retailClient.clientId,
          'X-CE-Channel-Client-Secret': retailClient.clientSecret,
          'Idempotency-Key': `dtc-retail-nodevice-${runId}`,
        }),
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-R-1', currency: 'CNY', items: [] },
      })
      assertEq(noDevice.status, 403, `DTC retail ingress without device headers must be 403, got ${noDevice.status}`)

      const tampered = await http('POST', COMMERCE, '/api/v1/dtc/retail/baskets', {
        token: adminToken, headers: retailHeaders(`dtc-retail-tampered-${runId}`, 'FP-TAMPERED'),
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-R-1', currency: 'CNY', items: [] },
      })
      assertEq(tampered.status, 403, `tampered device fingerprint at DTC ingress must be 403, got ${tampered.status}`)

      const revoke = await http('POST', MANAGEMENT, `/api/v1/identity/access/clients/${encodeURIComponent(retailClient.clientId)}/revoke`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(revoke.status, 200, `revoke retail channel client ${revoke.text.slice(0, 200)}`)
      const revoked = await http('POST', COMMERCE, '/api/v1/dtc/retail/baskets', {
        token: adminToken, headers: retailHeaders(`dtc-retail-revoked-${runId}`),
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-R-1', currency: 'CNY', items: [] },
      })
      assertEq(revoked.status, 403, `revoked channel client at DTC ingress must be 403, got ${revoked.status}`)

      const quotaClient = dataOf(await http('POST', MANAGEMENT, '/api/v1/identity/access/clients', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'WEB', scopes: 'order:read,order:write', quotaPerMinute: 1 },
      }))
      const quotaHeaders = (idempotency) => scopeHeaders({
        'X-CE-Channel-Client-Id': quotaClient.clientId,
        'X-CE-Channel-Client-Secret': quotaClient.clientSecret,
        'Idempotency-Key': idempotency,
      })
      const quotaFirst = await http('POST', COMMERCE, '/api/v1/dtc/web/baskets', {
        token: adminToken, headers: quotaHeaders(`dtc-quota1-${runId}`),
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [] },
      })
      assertEq(quotaFirst.status, 201, `quota first request ${quotaFirst.text.slice(0, 180)}`)
      const quotaSecond = await http('POST', COMMERCE, '/api/v1/dtc/web/baskets', {
        token: adminToken, headers: quotaHeaders(`dtc-quota2-${runId}`),
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [] },
      })
      assertEq(quotaSecond.status, 429, `channel client quota at DTC ingress must be 429, got ${quotaSecond.status}`)

      const marketClient = await http('POST', COMMERCE, '/api/v1/dtc/tmall/baskets', {
        token: adminToken, headers: quotaHeaders(`dtc-market-${runId}`),
        body: { customerId: 'SYN-CUST-VIC-1001', currency: 'CNY', items: [] },
      })
      assertEq(marketClient.status, 403, `marketplace DTC write must remain 403, got ${marketClient.status}`)
      return `retailClient=${retailClient.clientId} device=${deviceId} noClient=403 crossStore=403 tamper=403 revoked=403 quota=429`
    })

    await step('PSP live HTTP transport: attempt unknown->query success, order PAID, refund, reconciliation', async () => {
      assert(dtcPaymentIntent, 'DTC payment intent not created')
      await http('POST', MOCK, '/admin/scenario', {
        body: { path: '/psp/payments', body: { status: 'UNKNOWN', providerReference: `PSP-UNK-${runId}`, message: 'mock PSP lost response' } },
      })
      const attempt = await http('POST', PAYMENT, `/api/v1/payment-intents/${dtcPaymentIntent.intentNo}/attempts`, {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `pay-attempt-${runId}` }, body: {},
      })
      assertEq(attempt.status, 200, `psp attempt ${attempt.text.slice(0, 240)}`)
      assertEq(dataOf(attempt).status, 'UNKNOWN', `attempt should stay UNKNOWN, got ${JSON.stringify(dataOf(attempt))}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })

      const query = await http('POST', PAYMENT, `/api/v1/payment-intents/${dtcPaymentIntent.intentNo}/query`, {
        token: adminToken, headers: maisonHeaders, body: {},
      })
      assertEq(query.status, 200, `psp query ${query.text.slice(0, 240)}`)
      assertEq(dataOf(query).status, 'SUCCEEDED', 'psp query should resolve SUCCEEDED')
      assertEq(dataOf(query).simulated, false, 'psp live query must not be simulated')

      // order should be synced PAID by payment-runtime after commit
      let orderStatus = null
      for (let i = 0; i < 15; i++) {
        const ord = await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(dtcOrderNo)}`, { token: adminToken, headers: maisonHeaders })
        if (ord.status === 200) {
          orderStatus = dataOf(ord).status
          if (orderStatus === 'PAID') break
        }
        await sleep(300)
      }
      assertEq(orderStatus, 'PAID', `order should become PAID after PSP success, got ${orderStatus}`)

      const refundBlocked = await http('POST', PAYMENT, '/api/v1/refunds', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `refund-blocked-${runId}` },
        body: { orderNo: dtcOrderNo, amount: 1000, currency: 'CNY', reason: 'unapproved refund', provider: 'psp-http' },
      })
      assertEq(refundBlocked.status, 403, `unapproved high-risk refund must be 403, got ${refundBlocked.status} ${refundBlocked.text.slice(0, 160)}`)
      assert(refundBlocked.text.includes('APPROVAL_REQUIRED') || refundBlocked.text.includes('FORBIDDEN'),
        `refund gate message unexpected: ${refundBlocked.text.slice(0, 200)}`)
      const pspOpsLogin = await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: 'ops_lead', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })
      const pspOpsToken = dataOf(pspOpsLogin).token
      const refundApprovalReq = await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals', {
        token: adminToken, headers: maisonHeaders,
        body: { actionType: 'REFUND', targetType: 'ORDER', targetId: dtcOrderNo, amount: 5000, currency: 'CNY', reason: 'high value refund review' },
      })
      assertEq(refundApprovalReq.status, 200, `refund approval request ${refundApprovalReq.text.slice(0, 200)}`)
      const refundApprovalId = dataOf(refundApprovalReq).id
      const refundApprovalOk = await http('POST', ADMIN, `/admin/api/v1/high-risk-approvals/${refundApprovalId}/approve`, {
        token: pspOpsToken, headers: maisonHeaders, body: { comment: 'independent refund approval' },
      })
      assertEq(refundApprovalOk.status, 200, `refund approval approve ${refundApprovalOk.text.slice(0, 200)}`)
      const refund = await http('POST', PAYMENT, '/api/v1/refunds', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `refund-${runId}` },
        body: { orderNo: dtcOrderNo, amount: 1000, currency: 'CNY', reason: 'mock return partial', provider: 'psp-http' },
      })
      assertEq(refund.status, 200, `refund ${refund.text.slice(0, 240)}`)
      const rf = dataOf(refund)
      assert(rf.refundNo && rf.status === 'SUCCEEDED' && rf.simulated === false && rf.providerReference, `bad live refund: ${JSON.stringify(rf)}`)
      const rfQuery = await http('POST', PAYMENT, `/api/v1/refunds/${rf.refundNo}/query`, {
        token: adminToken, headers: maisonHeaders, body: {},
      })
      assertEq(dataOf(rfQuery).status, 'SUCCEEDED', 'refund query status')

      const statement = await http('POST', PAYMENT, '/api/v1/reconciliation/statements', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `recon-${runId}` },
        body: { statementRef: `STMT-${runId}`, channel: 'alipay', orderNo: dtcOrderNo, amount: 52000, currency: 'CNY', occurredAt: new Date().toISOString() },
      })
      assertEq(statement.status, 200, `reconciliation ${statement.text.slice(0, 200)}`)
      assertEq(dataOf(statement).status, 'MATCHED', `reconciliation statement should MATCHED: ${JSON.stringify(dataOf(statement))}`)

      const tel = await http('GET', INTEGRATION, '/api/v1/integrations/spokes/telemetry', { token: adminToken, headers: maisonHeaders })
      assertEq(tel.status, 200, 'telemetry status')
      return `intent=${dtcPaymentIntent.intentNo} refund=${rf.refundNo}`
    })

    await step('Fulfillment orchestration: inventory reserve/convert, OMS handoff, callbacks, modify, reconcile and cancel', async () => {
      let proc = null
      for (let i = 0; i < 20; i++) {
        const res = await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(dtcOrderNo)}/fulfillment`, {
          token: adminToken, headers: maisonHeaders,
        })
        if (res.status === 200) {
          proc = dataOf(res)
          if (['OMS_HANDOFF_ACCEPTED', 'FULFILLMENT_IN_PROGRESS', 'FULFILLMENT_COMPLETED'].includes(proc.status)) break
        }
        await sleep(300)
      }
      assert(proc && proc.status === 'OMS_HANDOFF_ACCEPTED', `fulfillment process should await fulfillment after paid: ${JSON.stringify(proc)}`)
      assert(proc.omsOrderNo && proc.reservationNo, `process missing external refs: ${JSON.stringify(proc)}`)
      assertEq(proc.carrierStatus, 'BOOKED', `carrier fulfillment should be booked after OMS handoff: ${JSON.stringify(proc)}`)
      assert(proc.carrierBookingNo && proc.carrierLabelNo && proc.carrierTrackingNo,
        `carrier booking/label/tracking missing: ${JSON.stringify(proc)}`)
      const carrierStatus = await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(dtcOrderNo)}/fulfillment/carrier-status`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(carrierStatus.status, 200, `carrier status ${carrierStatus.text.slice(0, 200)}`)
      assertEq(dataOf(carrierStatus).liveTracking?.status, 'IN_TRANSIT', `carrier live tracking mismatch: ${carrierStatus.text.slice(0, 200)}`)
      const carrierCalls = await http('GET', MOCK, '/admin/requests?path=/carrier/')
      const carrierPaths = new Set(carrierCalls.json.requests.map((r) => r.path))
      for (const expectedPath of ['/carrier/address/validate', '/carrier/rates/quote', '/carrier/labels', '/carrier/pickups']) {
        assert(carrierPaths.has(expectedPath), `carrier fulfillment did not call ${expectedPath}: ${[...carrierPaths].join(',')}`)
      }
      const omsStatus = await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(dtcOrderNo)}/fulfillment/oms-status`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(omsStatus.status, 200, `oms status ${omsStatus.text.slice(0, 200)}`)
      assertEq(dataOf(omsStatus).omsStatus, 'ALLOCATED', `OMS status query mismatch: ${omsStatus.text.slice(0, 200)}`)
      assertEq(dataOf(omsStatus).mappedStatus, 'FULFILLMENT_IN_PROGRESS', 'OMS status mapped mismatch')

      const reservations = await http('GET', COMMERCE, `/api/v1/inventory/reservations?orderNo=${encodeURIComponent(dtcOrderNo)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(reservations.status, 200, `reservations ${reservations.text.slice(0, 160)}`)
      const resRows = dataOf(reservations).data
      assert(resRows.length >= 1 && resRows.every((r) => r.status === 'CONVERTED'), `reservations not converted: ${JSON.stringify(resRows)}`)

      const actions = await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(dtcOrderNo)}/fulfillment/actions`, {
        token: adminToken, headers: maisonHeaders,
      })
      const actionTypes = new Set(dataOf(actions).data.filter((a) => a.status === 'SUCCESS').map((a) => a.actionType))
      for (const expected of ['INVENTORY_RESERVE', 'INVENTORY_CONVERT', 'OMS_HANDOFF']) {
        assert(actionTypes.has(expected), `missing successful ledger action ${expected}: ${[...actionTypes].join(',')}`)
      }
      const handoffs = await http('GET', MOCK, '/admin/requests?path=/oms/orders/handoff')
      assert(handoffs.json.requests.some((r) => r.body && r.body.orderNo === dtcOrderNo), 'mock OMS did not receive DTC order handoff')

      const modify = await http('POST', COMMERCE, `/api/v1/orders/${encodeURIComponent(dtcOrderNo)}/fulfillment/modify`, {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `fulfill-modify-${runId}` },
        body: { changes: { storeCode: 'STORE-WEB-002' } },
      })
      assertEq(modify.status, 200, `fulfillment modify ${modify.text.slice(0, 200)}`)
      const omsMods = await http('GET', MOCK, '/admin/requests?path=/oms/orders/')
      assert(omsMods.json.requests.some((r) => r.path.endsWith('/modify') && r.body && r.body.changes && r.body.changes.storeCode === 'STORE-WEB-002'),
        'mock OMS did not receive modify request')

      const callbackBodies = new Map()
      const sendCallback = async (eventId, status, sign = true, mutateBody = false) => {
        const ts = String(Math.floor(Date.now() / 1000))
        const cacheKey = `${eventId}:${status}`
        let raw = mutateBody ? null : callbackBodies.get(cacheKey)
        if (!raw) {
          raw = JSON.stringify({
            eventId, tenantId: 'maison-a', maisonId: 'maison-a', orderNo: dtcOrderNo,
            omsOrderNo: proc.omsOrderNo, status, occurredAt: new Date().toISOString(),
          })
          callbackBodies.set(cacheKey, raw)
        }
        const headers = {
          'Content-Type': 'application/json',
          'X-OMS-Timestamp': ts,
          'X-OMS-Signature': sign ? `sha256=${hmacHex(integrationCallbackSecret, `${ts}\n${raw}`)}` : 'deadbeef',
        }
        return http('POST', INTEGRATION, '/callbacks/oms/mock', { headers, body: raw })
      }

      const allocated = await sendCallback(`evt-alloc-${runId}`, 'ALLOCATED')
      assertEq(allocated.status, 200, `allocated callback ${allocated.text.slice(0, 220)}`)
      assertEq(dataOf(allocated).matched, true, 'callback matched process')
      assertEq(dataOf(allocated).mappedStatus, 'FULFILLMENT_IN_PROGRESS', 'allocated mapped status')
      assertEq(dataOf(allocated).applied, true, 'allocated applied')
      const duplicate = await sendCallback(`evt-alloc-${runId}`, 'ALLOCATED')
      assertEq(duplicate.status, 200, `duplicate callback ${duplicate.text.slice(0, 220)}`)
      assertEq(dataOf(duplicate).duplicate, true, 'duplicate callback should be reported')
      const conflict = await sendCallback(`evt-alloc-${runId}`, 'ALLOCATED', true, true)
      assertEq(conflict.status, 409, `reused callback eventId with different payload must be 409, got ${conflict.status}`)
      const badSig = await sendCallback(`evt-bad-${runId}`, 'SHIPPED', false)
      assert(badSig.status === 401 || badSig.status === 403, `bad callback signature must fail closed, got ${badSig.status}`)
      const unknown = await sendCallback(`evt-unknown-${runId}`, 'MYSTERY_STATUS')
      assertEq(unknown.status, 200, `unknown status callback ${unknown.text.slice(0, 200)}`)
      assertEq(dataOf(unknown).unknownStatus, true, 'unknown callback status must be flagged')
      const delivered = await sendCallback(`evt-delivered-${runId}`, 'DELIVERED')
      assertEq(delivered.status, 200, `delivered callback ${delivered.text.slice(0, 200)}`)
      assertEq(dataOf(delivered).mappedStatus, 'FULFILLMENT_COMPLETED', 'delivered mapped status')
      const stale = await sendCallback(`evt-old-${runId}`, 'ALLOCATED')
      assertEq(stale.status, 200, 'stale callback accepted idempotently')
      assertEq(dataOf(stale).applied, false, 'older callback must not downgrade terminal fulfillment')
      const finalProc = dataOf(await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(dtcOrderNo)}/fulfillment`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(finalProc.status, 'FULFILLMENT_COMPLETED', 'process should complete after DELIVERED callback')
      const finalOrder = dataOf(await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(dtcOrderNo)}`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(finalOrder.status, 'DELIVERED', 'order status should reflect DELIVERED callback')

      // inventory failure -> retry reuses failed row and records ledger failure; reconcile detects mismatch
      const failOrder = `INV-FAIL-${runId}`
      failOrderRef = failOrder
      await http('POST', MOCK, '/admin/scenario', { body: { path: '/oms/inventory/reserve', status: 500, body: { error: 'mock reserve down' } } })
      const failedReserve = await http('POST', COMMERCE, '/api/v1/inventory/reservations/reserve', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `inv-fail-${runId}` },
        body: { orderNo: failOrder, sku: 'RING-001', quantity: 1, storeCode: 'STORE-WEB-001', channel: 'WEB' },
      })
      assertEq(failedReserve.status, 503, `reserve failure should fail closed 503, got ${failedReserve.status}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })
      const retriedReserve = await http('POST', COMMERCE, '/api/v1/inventory/reservations/reserve', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `inv-fail-retry-${runId}` },
        body: { orderNo: failOrder, sku: 'RING-001', quantity: 1, storeCode: 'STORE-WEB-001', channel: 'WEB' },
      })
      assertEq(retriedReserve.status, 201, `reserve retry ${retriedReserve.text.slice(0, 220)}`)
      const reservedRow = dataOf(retriedReserve).data[0]
      assertEq(reservedRow.status, 'RESERVED', 'reserve retry status')
      await http('POST', MOCK, '/admin/scenario', {
        body: { path: `/oms/inventory/reservations/${reservedRow.reservationNo}`, body: { status: 'RELEASED' } },
      })
      const recon = await http('POST', COMMERCE, '/api/v1/inventory/reservations/reconcile', {
        token: adminToken, headers: maisonHeaders, body: { orderNo: failOrder },
      })
      assertEq(recon.status, 200, `reconcile ${recon.text.slice(0, 200)}`)
      assert(dataOf(recon).discrepancyCount >= 1, `reconcile should detect mismatch: ${JSON.stringify(dataOf(recon))}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })
      const released = await http('POST', COMMERCE, '/api/v1/inventory/reservations/release', {
        token: adminToken, headers: maisonHeaders, body: { orderNo: failOrder, reason: 'test cleanup' },
      })
      assertEq(dataOf(released).data[0].status, 'RELEASED', 'reservation release status')

      // cancel before payment releases inventory and cancels order without calling OMS cancel
      const basket2 = await http('POST', COMMERCE, '/api/v1/dtc/web/baskets', {
        token: adminToken, headers: { ...dtcHeaders(), 'Idempotency-Key': `cancel-basket-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [{ sku: 'NECK-001', quantity: 2 }] },
      })
      const cb = dataOf(basket2)
      const cco = dataOf(await http('POST', COMMERCE, `/api/v1/dtc/web/baskets/${cb.cartNo}/checkout`, {
        token: adminToken, headers: { ...dtcHeaders(), 'Idempotency-Key': `cancel-co-${runId}` }, body: {},
      }))
      const cq = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/quotes', {
        token: adminToken, headers: { ...dtcHeaders(), 'Idempotency-Key': `cancel-quote-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', currency: 'CNY', cartId: cb.cartNo, checkoutCartId: cco.cartNo, storeCode: 'STORE-WEB-001' },
      }))
      const cancelOrder = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/orders', {
        token: adminToken, headers: { ...dtcHeaders(), 'Idempotency-Key': `cancel-order-${runId}` },
        body: { quoteNo: cq.quoteNo, currency: 'CNY', customerId: 'SYN-CUST-VIC-1001', cartId: cb.cartNo, checkoutCartId: cco.cartNo },
      }))
      const cancelProc = dataOf(await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(cancelOrder.orderNo)}/fulfillment`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(cancelProc.status, 'PAYMENT_PENDING', 'new order process should wait for payment')
      const preorder = await http('POST', COMMERCE, `/api/v1/orders/${encodeURIComponent(cancelOrder.orderNo)}/fulfillment/preorder`, {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `pre-${runId}` },
        body: { sku: 'NECK-001', quantity: 1, expiresInSeconds: 3600 },
      })
      assertEq(preorder.status, 200, `preorder ${preorder.text.slice(0, 220)}`)
      const preRes = dataOf(preorder)
      assert(preRes.preorderNo && preRes.preorderStatus === 'RESERVED', `bad preorder: ${JSON.stringify(preRes)}`)
      const convertPre = await http('POST', COMMERCE, `/api/v1/orders/${encodeURIComponent(cancelOrder.orderNo)}/fulfillment/preorder/convert`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(convertPre.status, 200, `preorder convert ${convertPre.text.slice(0, 220)}`)
      assertEq(dataOf(convertPre).preorderStatus, 'CONVERTED', 'preorder should be converted')
      const partial = await http('POST', COMMERCE, `/api/v1/orders/${encodeURIComponent(cancelOrder.orderNo)}/fulfillment/partial-cancel`, {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `partial-${runId}` },
        body: { sku: 'NECK-001', quantity: 1, reason: 'partial cancel test' },
      })
      assertEq(partial.status, 200, `partial cancel ${partial.text.slice(0, 240)}`)
      assertEq(dataOf(partial).remainingItemQuantity, 1, 'partial cancel remaining item quantity')
      const cancelRes = await http('POST', COMMERCE, `/api/v1/orders/${encodeURIComponent(cancelOrder.orderNo)}/fulfillment/cancel`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'customer cancelled' },
      })
      assertEq(cancelRes.status, 200, `fulfillment cancel ${cancelRes.text.slice(0, 200)}`)
      assertEq(dataOf(cancelRes).status, 'CANCELLED', 'process cancelled')
      const cancelReservations = dataOf(await http('GET', COMMERCE, `/api/v1/inventory/reservations?orderNo=${encodeURIComponent(cancelOrder.orderNo)}`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assert(cancelReservations.data.every((r) => r.status === 'RELEASED'), `cancel should release reservation: ${JSON.stringify(cancelReservations.data)}`)
      const cancelledOrder = dataOf(await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(cancelOrder.orderNo)}`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(cancelledOrder.status, 'CANCELLED', 'order cancelled')

      // preorder expiry path on a separate order
      const eb = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/baskets', {
        token: adminToken, headers: { ...dtcHeaders(), 'Idempotency-Key': `exp-basket-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [{ sku: 'NECK-001', quantity: 1 }] },
      }))
      const eco = dataOf(await http('POST', COMMERCE, `/api/v1/dtc/web/baskets/${eb.cartNo}/checkout`, {
        token: adminToken, headers: { ...dtcHeaders(), 'Idempotency-Key': `exp-co-${runId}` }, body: {},
      }))
      const eq = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/quotes', {
        token: adminToken, headers: { ...dtcHeaders(), 'Idempotency-Key': `exp-quote-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', currency: 'CNY', cartId: eb.cartNo, checkoutCartId: eco.cartNo, storeCode: 'STORE-WEB-001' },
      }))
      const expOrder = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/orders', {
        token: adminToken, headers: { ...dtcHeaders(), 'Idempotency-Key': `exp-order-${runId}` },
        body: { quoteNo: eq.quoteNo, currency: 'CNY', customerId: 'SYN-CUST-VIC-1001', cartId: eb.cartNo, checkoutCartId: eco.cartNo },
      }))
      const expPre = await http('POST', COMMERCE, `/api/v1/orders/${encodeURIComponent(expOrder.orderNo)}/fulfillment/preorder`, {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `exp-pre-${runId}` },
        body: { sku: 'NECK-001', quantity: 1, expiresInSeconds: 0 },
      })
      assertEq(expPre.status, 200, `expiry preorder ${expPre.text.slice(0, 200)}`)
      const expired = await http('POST', COMMERCE, `/api/v1/orders/${encodeURIComponent(expOrder.orderNo)}/fulfillment/preorder/expire`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(expired.status, 200, `preorder expire ${expired.text.slice(0, 220)}`)
      assertEq(dataOf(expired).preorderStatus, 'EXPIRED', 'preorder expired status')
      assertEq(dataOf(expired).status, 'CANCELLED', 'expired preorder process cancelled')
      const expiredOrder = dataOf(await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(expOrder.orderNo)}`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(expiredOrder.status, 'CANCELLED', 'expired preorder order cancelled')
      return `process=${proc.processNo} actions=${[...actionTypes].join(',')} callbacks=ok reserveFailRetry=ok preorder=ok`
    })

    await step('RMA external closure: OMS return, carrier pickup, payment refund, restock, retry and close', async () => {
      const create = await http('POST', COMMERCE, '/api/v1/returns', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `rma-${runId}` },
        body: { orderNo: dtcOrderNo, returnType: 'RETURN', reason: 'size issue', refundAmount: 500, currency: 'CNY' },
      })
      assertEq(create.status, 200, `rma create ${create.text.slice(0, 220)}`)
      const rma = dataOf(create)
      assert(rma.id && rma.returnNo && rma.status === 'PENDING', `bad rma: ${JSON.stringify(rma)}`)
      const approve = await http('POST', COMMERCE, `/api/v1/returns/${rma.id}/approve`, { token: adminToken, headers: maisonHeaders })
      assertEq(approve.status, 200, `rma approve ${approve.text.slice(0, 220)}`)
      const approved = dataOf(approve)
      assert(approved.omsReturnNo, `OMS return reference missing: ${JSON.stringify(approved)}`)
      assertEq(approved.omsStatus, 'ACCEPTED', 'OMS return status')
      const pickup = await http('POST', COMMERCE, `/api/v1/returns/${rma.id}/schedule-pickup`, {
        token: adminToken, headers: maisonHeaders, body: { trackingNo: `SF-RMA-${runId}` },
      })
      assertEq(pickup.status, 200, `rma pickup ${pickup.text.slice(0, 220)}`)
      assert(dataOf(pickup).carrierBookingNo, 'carrier booking reference missing')
      const receive = await http('POST', COMMERCE, `/api/v1/returns/${rma.id}/receive`, { token: adminToken, headers: maisonHeaders })
      assertEq(receive.status, 200, `rma receive ${receive.text.slice(0, 200)}`)
      const inspect = await http('POST', COMMERCE, `/api/v1/returns/${rma.id}/inspect`, {
        token: adminToken, headers: maisonHeaders, body: { result: 'PASS', note: 'ok' },
      })
      assertEq(inspect.status, 200, `rma inspect ${inspect.text.slice(0, 200)}`)
      const refund = await http('POST', COMMERCE, `/api/v1/returns/${rma.id}/refund`, {
        token: adminToken, headers: maisonHeaders, body: {},
      })
      assertEq(refund.status, 200, `rma refund ${refund.text.slice(0, 240)}`)
      const refunded = dataOf(refund)
      assertEq(refunded.status, 'REFUNDED', `rma should be REFUNDED: ${JSON.stringify(refunded)}`)
      assert(refunded.refundNo && refunded.refundStatus === 'SUCCEEDED', `rma refund details missing: ${JSON.stringify(refunded)}`)
      assertEq(refunded.restockStatus, 'RESTOCKED', `rma restock should complete: ${JSON.stringify(refunded)}`)
      const close = await http('POST', COMMERCE, `/api/v1/returns/${rma.id}/close`, { token: adminToken, headers: maisonHeaders })
      assertEq(close.status, 200, `rma close ${close.text.slice(0, 200)}`)
      assertEq(dataOf(close).status, 'CLOSED', 'rma closed')
      const reqs = await http('GET', MOCK, '/admin/requests')
      const paths = reqs.json.requests.map((r) => r.path)
      assert(paths.some((p) => p.endsWith(`/oms/orders/${dtcOrderNo}/return`)), 'OMS return not called')
      assert(paths.some((p) => p === '/carrier/pickups'), 'carrier pickup not called')
      assert(paths.some((p) => p === '/oms/inventory/restock'), 'OMS restock not called')
      assert(paths.some((p) => p === '/psp/refunds'), 'PSP refund not called')

      const exchangeCreate = await http('POST', COMMERCE, '/api/v1/returns', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `rma-ex-${runId}` },
        body: { orderNo: dtcOrderNo, returnType: 'EXCHANGE', reason: 'exchange size', refundAmount: 500, currency: 'CNY' },
      })
      assertEq(exchangeCreate.status, 200, `rma exchange create ${exchangeCreate.text.slice(0, 220)}`)
      const exRma = dataOf(exchangeCreate)
      const exApprove = await http('POST', COMMERCE, `/api/v1/returns/${exRma.id}/approve`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(exApprove.status, 200, `rma exchange approve ${exApprove.text.slice(0, 240)}`)
      const exApproved = dataOf(exApprove)
      assert(exApproved.omsExchangeNo && exApproved.replacementOrderNo,
        `exchange references missing: ${JSON.stringify(exApproved)}`)
      const replacement = await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(exApproved.replacementOrderNo)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(replacement.status, 200, `replacement order ${replacement.text.slice(0, 200)}`)
      assertEq(dataOf(replacement).orderNo, exApproved.replacementOrderNo, 'replacement order number')
      const replFulfill = await http('GET', COMMERCE, `/api/v1/orders/${encodeURIComponent(exApproved.replacementOrderNo)}/fulfillment`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(replFulfill.status, 200, `replacement fulfillment ${replFulfill.text.slice(0, 200)}`)
      assertEq(dataOf(replFulfill).status, 'PAYMENT_PENDING', 'replacement order should reserve inventory')
      const reqs2 = await http('GET', MOCK, '/admin/requests')
      assert(reqs2.json.requests.some((r) => r.path.endsWith(`/oms/orders/${dtcOrderNo}/exchange`)), 'OMS exchange not called')
      return `rma=${rma.returnNo} oms=${refunded.omsReturnNo} booking=${refunded.carrierBookingNo} exchange=${exApproved.replacementOrderNo}`
    })

    await step('Notification provider transport: consent, template render, SENT, failure retry', async () => {
      const pref = await http('PUT', MANAGEMENT, '/api/v1/notifications/preferences', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'email', recipient: 'optedout@example.invalid', optedIn: false, reason: 'mock opt out' },
      })
      assertEq(pref.status, 200, `pref ${pref.text.slice(0, 160)}`)
      const blocked = await http('POST', MANAGEMENT, '/api/v1/notifications/send', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'email', recipient: 'optedout@example.invalid', subject: 'x', content: 'x' },
      })
      assertEq(blocked.status, 403, `opted-out send must be 403, got ${blocked.status}`)
      const sent = await http('POST', MANAGEMENT, '/api/v1/notifications/send', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'email', recipient: 'client@example.invalid', subject: 'Order {{orderNo}} ready', content: 'Hello {{name}}', templateCode: 'ORDER_READY', referenceNo: dtcOrderNo, variables: { orderNo: dtcOrderNo, name: 'Mock Client' } },
      })
      assertEq(sent.status, 200, `notification send ${sent.text.slice(0, 200)}`)
      const n = dataOf(sent)
      assertEq(n.status, 'SENT', `notification should be SENT: ${JSON.stringify(n)}`)
      assert(String(n.providerReference).startsWith('NTF-PROV-'), `provider reference missing: ${n.providerReference}`)
      assertEq(n.subject, `Order ${dtcOrderNo} ready`, 'template subject not rendered')

      await http('POST', MOCK, '/admin/scenario', { body: { path: '/notification/send', status: 500, body: { error: 'provider down' } } })
      const failed = await http('POST', MANAGEMENT, '/api/v1/notifications/send', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'sms', recipient: '13800001234', subject: 'Alert', content: 'Order ready', variables: {} },
      })
      assertEq(failed.status, 200, 'failed send response')
      assertEq(dataOf(failed).status, 'FAILED', `failed delivery should be FAILED: ${JSON.stringify(dataOf(failed))}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })
      const retried = await http('POST', MANAGEMENT, `/api/v1/notifications/${dataOf(failed).notificationNo}/retry`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(dataOf(retried).status, 'SENT', 'notification retry should succeed after provider recovers')
      const status = await http('GET', MANAGEMENT, '/api/v1/notifications/status', { token: adminToken, headers: maisonHeaders })
      assertEq(dataOf(status).readyForDelivery, true, 'notification status should be ready')

      // Template governance: creator (integrator) cannot approve own template; admin approves/activates.
      const tplCreator = dataOf(await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: 'integrator', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })).token
      const templateCode = `ORDER_READY_${runId.replace(/[^A-Za-z0-9]/g, '').slice(-12)}`
      const tplDraft = await http('POST', MANAGEMENT, '/api/v1/notifications/templates', {
        token: tplCreator, headers: maisonHeaders,
        body: { templateCode, channel: 'EMAIL', locale: 'zh-CN', subjectTemplate: '订单 {{orderNo}} 已发货', contentTemplate: '您好 {{name}}', },
      })
      assertEq(tplDraft.status, 200, `template draft ${tplDraft.text.slice(0, 220)}`)
      const tpl = dataOf(tplDraft)
      assertEq(tpl.status, 'DRAFT', 'template draft status')
      const tplSelfApprove = await http('POST', MANAGEMENT, `/api/v1/notifications/templates/${tpl.id}/approve`, {
        token: tplCreator, headers: maisonHeaders,
      })
      assertEq(tplSelfApprove.status, 403, `template creator self-approval must be 403, got ${tplSelfApprove.status}`)
      const tplApprove = await http('POST', MANAGEMENT, `/api/v1/notifications/templates/${tpl.id}/approve`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(tplApprove.status, 200, `template approve ${tplApprove.text.slice(0, 220)}`)
      const tplActivate = await http('POST', MANAGEMENT, `/api/v1/notifications/templates/${tpl.id}/activate`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(tplActivate.status, 200, `template activate ${tplActivate.text.slice(0, 220)}`)
      assertEq(dataOf(tplActivate).status, 'ACTIVE', 'template active status')
      const templated = await http('POST', MANAGEMENT, '/api/v1/notifications/send', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'email', recipient: `template-${runId.toLowerCase()}@example.invalid`, templateCode,
          referenceNo: dtcOrderNo, variables: { orderNo: dtcOrderNo, name: 'Mock Client' } },
      })
      assertEq(templated.status, 200, `templated send ${templated.text.slice(0, 220)}`)
      const tn = dataOf(templated)
      assertEq(tn.status, 'SENT', 'templated notification sent')
      assertEq(tn.subject, `订单 ${dtcOrderNo} 已发货`, 'template subject rendered')
      const receiptRaw = JSON.stringify({ notificationNo: tn.notificationNo, providerStatus: 'DELIVERED', detail: 'mock receipt', eventId: `rcpt-${runId}` })
      const receiptTs = String(Math.floor(Date.now() / 1000))
      const notificationSecret = process.env.CE_MOCK_NOTIFICATION_TOKEN || 'mock-notification-token'
      const receipt = await http('POST', MANAGEMENT, '/callbacks/notifications/mock', {
        headers: { 'Content-Type': 'application/json', 'X-Notification-Timestamp': receiptTs,
          'X-Notification-Signature': `sha256=${hmacHex(notificationSecret, `${receiptTs}\n${receiptRaw}`)}` },
        body: receiptRaw,
      })
      assertEq(receipt.status, 200, `notification receipt ${receipt.text.slice(0, 220)}`)
      assertEq(dataOf(receipt).providerStatus, 'DELIVERED', 'receipt provider status')
      assert(dataOf(receipt).deliveredAt, 'receipt deliveredAt missing')
      const badReceipt = await http('POST', MANAGEMENT, '/callbacks/notifications/mock', {
        headers: { 'Content-Type': 'application/json', 'X-Notification-Timestamp': receiptTs, 'X-Notification-Signature': 'deadbeef' },
        body: receiptRaw,
      })
      assert(badReceipt.status === 401 || badReceipt.status === 403, `bad receipt signature must fail closed, got ${badReceipt.status}`)

      const complaintRecipient = `complaint-${runId.toLowerCase()}@example.invalid`
      const complaintSend = await http('POST', MANAGEMENT, '/api/v1/notifications/send', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'email', recipient: complaintRecipient, subject: 'Complaint target', content: 'Hello' },
      })
      assertEq(dataOf(complaintSend).status, 'SENT', 'complaint target notification should send')
      const complaintRaw = JSON.stringify({ notificationNo: dataOf(complaintSend).notificationNo, providerStatus: 'COMPLAINED',
        channel: 'EMAIL', recipient: complaintRecipient, detail: 'user complained', eventId: `complaint-${runId}` })
      const complaintTs = String(Math.floor(Date.now() / 1000))
      const complaintCb = await http('POST', MANAGEMENT, '/callbacks/notifications/mock', {
        headers: { 'Content-Type': 'application/json', 'X-Notification-Timestamp': complaintTs,
          'X-Notification-Signature': `sha256=${hmacHex(notificationSecret, `${complaintTs}\n${complaintRaw}`)}` },
        body: complaintRaw,
      })
      assertEq(complaintCb.status, 200, `complaint callback ${complaintCb.text.slice(0, 220)}`)
      assertEq(dataOf(complaintCb).consentWithdrawn, true, 'complaint must withdraw consent')
      const blockedAfterComplaint = await http('POST', MANAGEMENT, '/api/v1/notifications/send', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'email', recipient: complaintRecipient, subject: 'Blocked', content: 'Should block' },
      })
      assertEq(blockedAfterComplaint.status, 403, `send after complaint must be 403, got ${blockedAfterComplaint.status}`)

      await http('POST', MOCK, '/admin/scenario', { body: { path: '/notification/send', status: 500, body: { error: 'provider down again' } } })
      const failedAgain = await http('POST', MANAGEMENT, '/api/v1/notifications/send', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'sms', recipient: '13900001234', subject: 'Ops failure', content: 'Will fail' },
      })
      assertEq(dataOf(failedAgain).status, 'FAILED', 'ops failure notification should be FAILED')
      await http('POST', MOCK, '/admin/reset', { body: {} })
      const failedList = await http('GET', MANAGEMENT, '/api/v1/notifications/ops/failed', { token: adminToken, headers: maisonHeaders })
      assertEq(failedList.status, 200, `ops failed list ${failedList.text.slice(0, 200)}`)
      assert(dataOf(failedList).some((r) => r.notificationNo === dataOf(failedAgain).notificationNo), 'ops failed list missing failed notification')
      const opsSummary = await http('GET', MANAGEMENT, '/api/v1/notifications/ops/summary', { token: adminToken, headers: maisonHeaders })
      assertEq(opsSummary.status, 200, `ops summary ${opsSummary.text.slice(0, 200)}`)
      assert(dataOf(opsSummary).failedCount >= 1 && typeof dataOf(opsSummary).preferenceCount === 'number', `ops summary invalid: ${JSON.stringify(dataOf(opsSummary))}`)
      const opsRetry = await http('POST', MANAGEMENT, `/api/v1/notifications/ops/retry/${encodeURIComponent(dataOf(failedAgain).notificationNo)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(opsRetry.status, 200, `ops retry ${opsRetry.text.slice(0, 200)}`)
      assertEq(dataOf(opsRetry).status, 'SENT', 'ops retry should succeed')
      return `sent=${n.notificationNo} retried=${dataOf(failed).notificationNo} template=${templateCode} complaintBlocked=${blockedAfterComplaint.status}`
    })

    await step('Consent ledger withdrawal blocks notification and grant restores delivery', async () => {
      const recipient = `consent-${runId.toLowerCase()}@example.invalid`
      const withdraw = await http('POST', MANAGEMENT, '/api/v1/consent/withdraw', {
        token: adminToken, headers: maisonHeaders,
        body: { subject: `CUST-${runId}`, channel: 'email', recipient, purpose: 'NOTIFICATION', policyVersion: 'v1', evidence: 'mock withdraw' },
      })
      assertEq(withdraw.status, 200, `consent withdraw ${withdraw.text.slice(0, 200)}`)
      assertEq(dataOf(withdraw).status, 'WITHDRAWN', 'consent withdraw status')
      const check = await http('GET', MANAGEMENT, `/api/v1/consent/check?channel=email&recipient=${encodeURIComponent(recipient)}&purpose=NOTIFICATION`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(check.status, 200, `consent check ${check.text.slice(0, 160)}`)
      assertEq(dataOf(check).allowed, false, 'withdrawn consent must report not allowed')
      const blocked = await http('POST', MANAGEMENT, '/api/v1/notifications/send', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'email', recipient, subject: 'Consent test', content: 'Should be blocked' },
      })
      assertEq(blocked.status, 403, `withdrawn consent send must be 403, got ${blocked.status}`)
      const grant = await http('POST', MANAGEMENT, '/api/v1/consent/records', {
        token: adminToken, headers: maisonHeaders,
        body: { subject: `CUST-${runId}`, channel: 'email', recipient, purpose: 'NOTIFICATION', status: 'GRANTED', policyVersion: 'v1' },
      })
      assertEq(grant.status, 200, `consent grant ${grant.text.slice(0, 160)}`)
      assertEq(dataOf(grant).status, 'GRANTED', 'consent grant status')
      const sent = await http('POST', MANAGEMENT, '/api/v1/notifications/send', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'email', recipient, subject: 'Consent restored', content: 'Hello' },
      })
      assertEq(sent.status, 200, `consent restored send ${sent.text.slice(0, 160)}`)
      assertEq(dataOf(sent).status, 'SENT', 'consent restored notification should be SENT')
      const propagation = await http('GET', MANAGEMENT, `/api/v1/consent/propagation?subject=${encodeURIComponent(`CUST-${runId}`)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(propagation.status, 200, `consent propagation ${propagation.text.slice(0, 200)}`)
      const propRows = dataOf(propagation)
      assert(['NOTIFICATION', 'CRM', 'SOCIAL'].every((t) => propRows.some((r) => r.target === t)), `consent propagation targets missing: ${JSON.stringify(propRows)}`)
      assert(propRows.some((r) => r.consentStatus === 'WITHDRAWN' && r.target === 'NOTIFICATION' && String(r.outcome).startsWith('ENFORCED')), 'withdraw enforcement not recorded')
      return `recipient=${recipient} propagation=${propRows.length}`
    })

    await step('Admin session endpoint and logout revoke token immediately', async () => {
      const sessionUser = `session_${runId.toLowerCase()}`
      const login = await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: sessionUser, password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })
      const token = dataOf(login).token
      assert(token, `session login failed: ${login.status}`)
      const session = await http('GET', ADMIN, '/admin/api/v1/auth/session', { token, headers: maisonHeaders })
      assertEq(session.status, 200, `session ${session.text.slice(0, 160)}`)
      assert(dataOf(session).sessions && dataOf(session).jti, 'session payload missing jti/sessions')
      const logout = await http('POST', ADMIN, '/admin/api/v1/auth/logout', {
        token, headers: maisonHeaders, body: { reason: 'verify logout' },
      })
      assertEq(logout.status, 200, `logout ${logout.text.slice(0, 160)}`)
      assertEq(dataOf(logout).revoked, true, 'logout should revoke session')
      const after = await http('GET', ADMIN, '/admin/api/v1/platform/module-availability', {
        token, headers: authHeaders,
      })
      assertEq(after.status, 401, `logged-out token should be 401, got ${after.status}`)
      return `subject=${dataOf(session).subject} after=${after.status}`
    })

    await step('MyAccess SCIM, signed webhook, offboarding revocation and immediate auth rejection', async () => {
      const victimName = `revoke_${runId.toLowerCase()}`
      const victimLogin = await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: victimName, password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })
      const victimToken = dataOf(victimLogin).token
      const before = await http('GET', ADMIN, '/admin/api/v1/platform/module-availability', {
        token: victimToken, headers: authHeaders,
      })
      assertEq(before.status, 200, `pre-revocation victim call should be 200, got ${before.status}`)
      const beforeCommerce = await http('GET', COMMERCE, '/api/v1/orders?page=0&size=1', {
        token: victimToken, headers: maisonHeaders,
      })
      assertEq(beforeCommerce.status, 200, `pre-revocation commerce call should be 200, got ${beforeCommerce.status}`)

      const scimCreate = await http('POST', MANAGEMENT, '/scim/v2/Users', {
        token: adminToken, headers: maisonHeaders,
        body: { id: `MA-REVOKE-${runId}`, userName: victimName, active: true, roles: [{ value: 'viewer' }] },
      })
      assertEq(scimCreate.status, 201, `scim create ${scimCreate.text.slice(0, 200)}`)
      const scimList = await http('GET', MANAGEMENT, `/scim/v2/Users?filter=userName%20eq%20%22${encodeURIComponent(victimName)}%22`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(scimList.status, 200, 'scim list')
      assert(dataOf(scimList).Resources.some((u) => u.id === `MA-REVOKE-${runId}` && u.active === true), 'scim user missing')

      const webhookTs = String(Math.floor(Date.now() / 1000))
      const webhookBody = JSON.stringify({ event: 'staff.updated', staff: { externalId: `MA-WEBHOOK-${runId}`, username: 'webhook_user', active: true, roles: ['ops'] } })
      const signature = hmacHex(webhookSecret, `${webhookTs}\n${webhookBody}`)
      const webhook = await http('POST', MANAGEMENT, '/api/v1/identity/myaccess/webhook', {
        token: adminToken, headers: { ...maisonHeaders, 'X-MyAccess-Signature': `sha256=${signature}`, 'X-MyAccess-Timestamp': webhookTs },
        body: webhookBody,
      })
      assertEq(webhook.status, 200, `signed webhook ${webhook.text.slice(0, 200)}`)
      assertEq(dataOf(webhook).outcome, 'CREATED', 'webhook staff sync outcome')
      const badHook = await http('POST', MANAGEMENT, '/api/v1/identity/myaccess/webhook', {
        token: adminToken, headers: { ...maisonHeaders, 'X-MyAccess-Signature': 'deadbeef', 'X-MyAccess-Timestamp': webhookTs },
        body: webhookBody,
      })
      assert(badHook.status === 403 || badHook.status === 401, `bad webhook signature must fail closed, got ${badHook.status}`)

      const removed = await http('DELETE', MANAGEMENT, `/scim/v2/Users/MA-REVOKE-${runId}`, { token: adminToken, headers: maisonHeaders })
      assertEq(removed.status, 200, `scim delete ${removed.text.slice(0, 200)}`)
      const after = await http('GET', ADMIN, '/admin/api/v1/platform/module-availability', {
        token: victimToken, headers: authHeaders,
      })
      assert(after.status === 401 || after.status === 403, `revoked user should be rejected, got ${after.status} ${after.text.slice(0, 160)}`)
      assert(after.text.includes('revoked') || after.status === 401, `revocation rejection message unexpected: ${after.text.slice(0, 160)}`)
      const commerceAfter = await http('GET', COMMERCE, '/api/v1/orders?page=0&size=1', {
        token: victimToken, headers: maisonHeaders,
      })
      assertEq(commerceAfter.status, 401, `revoked user should also be rejected by commerce runtime, got ${commerceAfter.status}`)
      const paymentAfter = await http('GET', PAYMENT, '/api/v1/payment-intents/page?page=0&size=1', { token: victimToken, headers: maisonHeaders })
      assertEq(paymentAfter.status, 401, `revoked user should be rejected by payment runtime, got ${paymentAfter.status}`)
      const integrationAfter = await http('GET', INTEGRATION, '/api/v1/integrations/spokes', { token: victimToken, headers: maisonHeaders })
      assertEq(integrationAfter.status, 401, `revoked user should be rejected by integration runtime, got ${integrationAfter.status}`)
      const managementAfter = await http('GET', MANAGEMENT, '/api/v1/notifications/status', { token: victimToken, headers: maisonHeaders })
      assertEq(managementAfter.status, 401, `revoked user should be rejected by management runtime, got ${managementAfter.status}`)
      return `scim/webhook/revocation ok (admin=${after.status}, commerce=${commerceAfter.status}, payment=${paymentAfter.status}, integration=${integrationAfter.status}, management=${managementAfter.status})`
    })

    await step('Social login OIDC authorize/callback validates state/PKCE/userinfo and replay', async () => {
      const status = await http('GET', MANAGEMENT, '/api/v1/identity/social-login/status', { token: adminToken, headers: maisonHeaders })
      assertEq(dataOf(status).ready, true, `social login status not ready: ${status.text}`)
      const authorize = await http('POST', MANAGEMENT, '/api/v1/identity/social-login/authorize', {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(authorize.status, 200, `social authorize ${authorize.text.slice(0, 220)}`)
      const a = dataOf(authorize)
      assert(a.authorizationUrl.includes('code_challenge=') && a.authorizationUrl.includes('state='), 'authorization URL missing PKCE/state')
      const callback = await http('POST', MANAGEMENT, '/api/v1/identity/social-login/callback', {
        token: adminToken, headers: maisonHeaders, body: { code: 'mock-code', state: a.state },
      })
      assertEq(callback.status, 200, `social callback ${callback.text.slice(0, 240)}`)
      const c = dataOf(callback)
      assertEq(c.authenticated, true, 'social callback authenticated')
      assertEq(c.subject, 'social-user-1', 'social callback subject')
      const replay = await http('POST', MANAGEMENT, '/api/v1/identity/social-login/callback', {
        token: adminToken, headers: maisonHeaders, body: { code: 'mock-code', state: a.state },
      })
      assertEq(replay.status, 403, `social state replay must be 403, got ${replay.status}`)
      const socialCustomer = `CUST-SOCIAL-${runId}`
      const bind = await http('POST', MANAGEMENT, '/api/v1/identity/social-login/bindings/bind', {
        token: adminToken, headers: maisonHeaders,
        body: { customerId: socialCustomer, provider: 'keycloak', providerSubject: 'social-user-1',
          openid: `oid-${runId}`, unionid: `uid-${runId}`, email: 'social@example.invalid',
          displayName: 'Social Client', profileConsent: true },
      })
      assertEq(bind.status, 200, `social bind ${bind.text.slice(0, 220)}`)
      assertEq(dataOf(bind).status, 'ACTIVE', 'social binding active')
      const takeover = await http('POST', MANAGEMENT, '/api/v1/identity/social-login/bindings/bind', {
        token: adminToken, headers: maisonHeaders,
        body: { customerId: `OTHER-${runId}`, provider: 'keycloak', providerSubject: 'social-user-1' },
      })
      assertEq(takeover.status, 409, `binding same social subject to another customer must be 409, got ${takeover.status}`)
      const profile = await http('GET', MANAGEMENT, `/api/v1/identity/social-login/bindings/profile?customerId=${encodeURIComponent(socialCustomer)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(profile.status, 200, `social profile ${profile.text.slice(0, 200)}`)
      assertEq(dataOf(profile).profileSyncAllowed, true, 'social profile sync allowed')
      const consentOff = await http('PUT', MANAGEMENT, '/api/v1/identity/social-login/bindings/consent', {
        token: adminToken, headers: maisonHeaders,
        body: { customerId: socialCustomer, provider: 'keycloak', profileConsent: false },
      })
      assertEq(consentOff.status, 200, `social consent off ${consentOff.text.slice(0, 200)}`)
      assertEq(dataOf(consentOff).profileConsent, false, 'social consent revoked')
      const unbind = await http('POST', MANAGEMENT, '/api/v1/identity/social-login/bindings/unbind', {
        token: adminToken, headers: maisonHeaders,
        body: { customerId: socialCustomer, provider: 'keycloak' },
      })
      assertEq(unbind.status, 200, `social unbind ${unbind.text.slice(0, 200)}`)
      assertEq(dataOf(unbind).status, 'UNBOUND', 'social binding unbound')

      const autoCustomer = `CUST-SOCIAL-AUTO-${runId}`
      const authorizeAuto = await http('POST', MANAGEMENT, '/api/v1/identity/social-login/authorize', {
        token: adminToken, headers: maisonHeaders,
      })
      const autoCallback = await http('POST', MANAGEMENT, '/api/v1/identity/social-login/callback', {
        token: adminToken, headers: maisonHeaders,
        body: { code: 'mock-code', state: dataOf(authorizeAuto).state, customerId: autoCustomer },
      })
      assertEq(autoCallback.status, 200, `social auto bind callback ${autoCallback.text.slice(0, 240)}`)
      assertEq(dataOf(autoCallback).autoBound, true, 'social callback should auto-bind when customerId provided')
      assertEq(dataOf(autoCallback).binding.customerId, autoCustomer, 'auto-bound customer mismatch')
      const autoProfile = await http('GET', MANAGEMENT, `/api/v1/identity/social-login/bindings/profile?customerId=${encodeURIComponent(autoCustomer)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(dataOf(autoProfile).profileSyncAllowed, true, 'auto-bound profile sync should be allowed')
      return `subject=${c.subject} binding=${socialCustomer}=>UNBOUND autoBound=${autoCustomer}`
    })

    await step('A-02 inventory ATP fail-closed and scheduled reservation expiry sweep', async () => {
      await http('POST', MOCK, '/admin/scenario', { body: { path: '/oms/inventory/availability', body: { available: false, availableQty: 0 } } })
      const cust = dtcHeaders()
      const basket = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/baskets', {
        token: adminToken, headers: { ...cust, 'Idempotency-Key': `atp-basket-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [{ sku: 'RING-001', quantity: 1 }] },
      }))
      const checkout = dataOf(await http('POST', COMMERCE, `/api/v1/dtc/web/baskets/${basket.cartNo}/checkout`, {
        token: adminToken, headers: { ...cust, 'Idempotency-Key': `atp-co-${runId}` }, body: {},
      }))
      const quote = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/quotes', {
        token: adminToken, headers: { ...cust, 'Idempotency-Key': `atp-quote-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', currency: 'CNY', cartId: basket.cartNo, checkoutCartId: checkout.cartNo, storeCode: 'STORE-WEB-001' },
      }))
      const rejected = await http('POST', COMMERCE, '/api/v1/dtc/web/orders', {
        token: adminToken, headers: { ...cust, 'Idempotency-Key': `atp-order-${runId}` },
        body: { quoteNo: quote.quoteNo, currency: 'CNY', customerId: 'SYN-CUST-VIC-1001', cartId: basket.cartNo, checkoutCartId: checkout.cartNo },
      })
      assert([409, 422, 400].includes(rejected.status), `ATP insufficient order must be rejected, got ${rejected.status} ${rejected.text.slice(0, 200)}`)
      assert(/INVENTORY|ATP|available/i.test(rejected.text), `ATP rejection message unexpected: ${rejected.text.slice(0, 200)}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })

      const sweepOrder = `SWEEP-${runId}`
      const reserved = await http('POST', COMMERCE, '/api/v1/inventory/reservations/reserve', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `sweep-reserve-${runId}` },
        body: { orderNo: sweepOrder, sku: 'RING-001', quantity: 1, storeCode: 'STORE-WEB-001', channel: 'WEB', expiresInSeconds: 0 },
      })
      assertEq(reserved.status, 201, `sweep reservation ${reserved.text.slice(0, 200)}`)
      let sweepRow = dataOf(reserved).data[0]
      assertEq(sweepRow.status, 'RESERVED', 'sweep reservation initial status')
      for (let i = 0; i < 15; i++) {
        await sleep(300)
        const list = dataOf(await http('GET', COMMERCE, `/api/v1/inventory/reservations?orderNo=${encodeURIComponent(sweepOrder)}`, {
          token: adminToken, headers: maisonHeaders,
        })).data
        sweepRow = list.find((r) => r.reservationNo === sweepRow.reservationNo) || sweepRow
        if (sweepRow.status === 'EXPIRED') break
      }
      assertEq(sweepRow.status, 'EXPIRED', `scheduled expiry sweep did not release reservation: ${JSON.stringify(sweepRow)}`)
      return `atpRejected=${rejected.status} scheduledSweep=EXPIRED`
    })

    await step('Dynamic feature flags: tenant/Maison rollback, kill switch, whitelist, history and drift', async () => {
      const flagKey = `ce.demo.flag-${runId}`
      const create = await http('POST', MANAGEMENT, '/api/v1/feature-flags', {
        token: adminToken, headers: maisonHeaders,
        body: { flagKey, enabled: true, rolloutPercentage: 100, maisonId: 'maison-a', channel: 'web' },
      })
      assertEq(create.status, 200, `flag create ${create.text.slice(0, 220)}`)
      const v1 = dataOf(create)
      assertEq(v1.version, 1, 'flag initial version')
      const evalOn = await http('GET', MANAGEMENT, `/api/v1/feature-flags/evaluate?flagKey=${encodeURIComponent(flagKey)}&channel=web`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(evalOn.status, 200, `flag evaluate ${evalOn.text.slice(0, 200)}`)
      assertEq(dataOf(evalOn).enabled, true, 'flag should be enabled for maison-a')
      const evalOther = await http('GET', MANAGEMENT, `/api/v1/feature-flags/evaluate?flagKey=${encodeURIComponent(flagKey)}&channel=web`, {
        token: adminToken, headers: { ...maisonHeaders, 'X-CE-Maison-Id': 'maison-b' },
      })
      assertEq(evalOther.status, 200, `flag evaluate other maison ${evalOther.text.slice(0, 200)}`)
      assertEq(dataOf(evalOther).enabled, false, 'flag must be isolated from maison-b')
      assertEq(dataOf(evalOther).source, 'DEFAULT_OFF', 'unscoped maison should default OFF')

      const v2 = dataOf(await http('POST', MANAGEMENT, '/api/v1/feature-flags', {
        token: adminToken, headers: maisonHeaders,
        body: { flagKey, enabled: true, rolloutPercentage: 0, whitelist: ['vip-user'], maisonId: 'maison-a', channel: 'web' },
      }))
      assertEq(v2.version, 2, 'flag version increments')
      const evalVip = dataOf(await http('GET', MANAGEMENT, `/api/v1/feature-flags/evaluate?flagKey=${encodeURIComponent(flagKey)}&channel=web&userId=vip-user`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(evalVip.enabled, true, 'whitelisted user should be enabled even at 0% rollout')
      const evalOtherUser = dataOf(await http('GET', MANAGEMENT, `/api/v1/feature-flags/evaluate?flagKey=${encodeURIComponent(flagKey)}&channel=web&userId=other-user`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(evalOtherUser.enabled, false, 'non-whitelisted user should be disabled at 0% rollout')

      const kill = dataOf(await http('POST', MANAGEMENT, '/api/v1/feature-flags', {
        token: adminToken, headers: maisonHeaders,
        body: { flagKey, enabled: true, killSwitch: true, rolloutPercentage: 100, maisonId: 'maison-a', channel: 'web' },
      }))
      assertEq(kill.killSwitch, true, 'kill switch persisted')
      const evalKilled = dataOf(await http('GET', MANAGEMENT, `/api/v1/feature-flags/evaluate?flagKey=${encodeURIComponent(flagKey)}&channel=web&userId=vip-user`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(evalKilled.enabled, false, 'kill switch must force OFF immediately')
      assertEq(evalKilled.killSwitch, true, 'kill switch flag reported')

      const rollback = await http('POST', MANAGEMENT, '/api/v1/feature-flags/rollback', {
        token: adminToken, headers: maisonHeaders,
        body: { flagKey, versionNo: 1, channel: 'web', maisonId: 'maison-a' },
      })
      assertEq(rollback.status, 200, `flag rollback ${rollback.text.slice(0, 200)}`)
      assertEq(dataOf(rollback).version, 4, 'rollback creates a new version')
      const evalAfterRollback = dataOf(await http('GET', MANAGEMENT, `/api/v1/feature-flags/evaluate?flagKey=${encodeURIComponent(flagKey)}&channel=web&userId=vip-user`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(evalAfterRollback.enabled, true, 'rollback to v1 restores 100% rollout')
      assertEq(evalAfterRollback.killSwitch, false, 'rollback clears kill switch')
      const history = await http('GET', MANAGEMENT, `/api/v1/feature-flags/history?flagKey=${encodeURIComponent(flagKey)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(history.status, 200, 'flag history')
      assert(dataOf(history).length >= 4 && dataOf(history).some((h) => String(h.action).startsWith('ROLLBACK')), 'flag history rollback record missing')
      const drift = await http('GET', MANAGEMENT, '/api/v1/feature-flags/drift', { token: adminToken, headers: maisonHeaders })
      assertEq(drift.status, 200, `flag drift ${drift.text.slice(0, 200)}`)
      assertEq(dataOf(drift).drifted, false, `high-risk flag drift detected: ${JSON.stringify(dataOf(drift))}`)
      return `flag=${flagKey} versions=4 killSwitch=ok rollback=ok drift=ok`
    })

    await step('Admin OIDC mock IdP login, PKCE state, refresh rotation/reuse and JWT negative cases', async () => {
      const status = await http('GET', ADMIN, '/admin/api/v1/auth/oidc/status')
      assertEq(status.status, 200, `oidc status ${status.text.slice(0, 200)}`)
      assertEq(dataOf(status).ready, true, `OIDC not ready: ${status.text}`)
      const badState = await http('POST', ADMIN, '/admin/api/v1/auth/oidc/callback', {
        body: { code: 'admin-mock-code', state: 'unknown-state' },
      })
      assertEq(badState.status, 403, `unknown OIDC state must be 403, got ${badState.status}`)

      const auth = dataOf(await http('POST', ADMIN, '/admin/api/v1/auth/oidc/authorize'))
      assert(auth.authorizationUrl && auth.authorizationUrl.includes('code_challenge=') && auth.state, `bad authorize: ${JSON.stringify(auth)}`)
      const callback = await http('POST', ADMIN, '/admin/api/v1/auth/oidc/callback', {
        body: { code: 'admin-mock-code', state: auth.state },
      })
      assertEq(callback.status, 200, `oidc callback ${callback.text.slice(0, 240)}`)
      const login = dataOf(callback)
      assert(login.token && login.refreshToken && login.username === 'oidc_admin' && login.roles.includes('sys_admin'), `bad oidc login: ${JSON.stringify(login)}`)
      const replayState = await http('POST', ADMIN, '/admin/api/v1/auth/oidc/callback', {
        body: { code: 'admin-mock-code', state: auth.state },
      })
      assertEq(replayState.status, 403, `OIDC state replay must be 403, got ${replayState.status}`)

      const sessions = await http('GET', ADMIN, '/admin/api/v1/auth/sessions', { token: login.token, headers: maisonHeaders })
      assertEq(sessions.status, 200, `oidc sessions ${sessions.text.slice(0, 200)}`)
      assert(dataOf(sessions).sessions.some((s) => s.jti === login.jti), 'oidc session not registered')

      const refreshed = await http('POST', ADMIN, '/admin/api/v1/auth/oidc/refresh', {
        body: { refreshToken: login.refreshToken },
      })
      assertEq(refreshed.status, 200, `oidc refresh ${refreshed.text.slice(0, 220)}`)
      const r1 = dataOf(refreshed)
      assert(r1.token && r1.refreshToken && r1.refreshToken !== login.refreshToken, 'refresh token was not rotated')
      const reuse = await http('POST', ADMIN, '/admin/api/v1/auth/oidc/refresh', {
        body: { refreshToken: login.refreshToken },
      })
      assertEq(reuse.status, 401, `refresh reuse must be 401, got ${reuse.status}`)
      assert(/reuse|revoked/i.test(reuse.text), `refresh reuse response unexpected: ${reuse.text.slice(0, 200)}`)
      const afterReuse = await http('POST', ADMIN, '/admin/api/v1/auth/oidc/refresh', {
        body: { refreshToken: r1.refreshToken },
      })
      assertEq(afterReuse.status, 401, 'rotated refresh token family should be revoked after reuse detection')

      const nowSec = Math.floor(Date.now() / 1000)
      const baseClaims = {
        sub: 'neg-user', preferred_username: 'neg', kind: 'SERVICE', roles: ['sys_admin'],
        realm_access: { roles: ['sys_admin'] }, iss: 'ce-local-dev', aud: ['admin-bff'],
        tenant: 'maison-a', acr: 'mfa', amr: ['pwd', 'mfa'], auth_time: nowSec,
        iat: nowSec, exp: nowSec + 300, jti: crypto.randomUUID(),
      }
      const wrongIssuer = signJwt({ ...baseClaims, iss: 'evil-issuer', jti: crypto.randomUUID() }, mockSecret)
      const wrongAudience = signJwt({ ...baseClaims, aud: ['other-api'], jti: crypto.randomUUID() }, mockSecret)
      const expired = signJwt({ ...baseClaims, iat: nowSec - 1200, auth_time: nowSec - 1200, exp: nowSec - 300, jti: crypto.randomUUID() }, mockSecret)
      for (const [name, token] of [['wrongIssuer', wrongIssuer], ['wrongAudience', wrongAudience], ['expired', expired]]) {
        const res = await http('GET', ADMIN, '/admin/api/v1/auth/sessions', { token, headers: maisonHeaders })
        assertEq(res.status, 401, `${name} token must be rejected 401, got ${res.status}`)
      }
      await http('POST', MOCK, '/admin/scenario', { body: { path: '/idp/admin/token', status: 500, body: { error: 'idp down' } } })
      const authFail = dataOf(await http('POST', ADMIN, '/admin/api/v1/auth/oidc/authorize'))
      const callbackFail = await http('POST', ADMIN, '/admin/api/v1/auth/oidc/callback', {
        body: { code: 'admin-mock-code', state: authFail.state },
      })
      assertEq(callbackFail.status, 503, `IdP outage must fail closed 503, got ${callbackFail.status}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })
      return `oidc=${login.username} refreshRotation=ok reuseDetected=401 negatives=401/401/401 idpDown=503`
    })

    await step('Unified PDP, delegated admin scope containment and access review revoke', async () => {
      const nowSec = Math.floor(Date.now() / 1000)
      const storeToken = signJwt({
        sub: 'store-mgr-1', preferred_username: 'store_mgr', kind: 'SERVICE', roles: ['store_manager'],
        realm_access: { roles: ['store_manager'] }, iss: 'ce-local-dev', aud: ['admin-bff'],
        tenant: 'maison-a', store_scope: ['STORE-A'], field_scope: ['phone'], acr: 'mfa',
        amr: ['pwd', 'mfa'], auth_time: nowSec, iat: nowSec, exp: nowSec + 300, jti: crypto.randomUUID(),
      }, mockSecret)
      const pdpAllowed = await http('POST', ADMIN, '/admin/api/v1/pdp/evaluate', {
        token: storeToken, headers: maisonHeaders,
        body: { permission: 'oc:order:view', storeCode: 'STORE-A', fields: ['phone', 'email'] },
      })
      assertEq(pdpAllowed.status, 200, `pdp evaluate ${pdpAllowed.text.slice(0, 220)}`)
      assertEq(dataOf(pdpAllowed).allowed, true, 'store manager should access own store')
      const phoneDecision = dataOf(pdpAllowed).fieldDecisions.find((f) => f.field === 'phone')
      const emailDecision = dataOf(pdpAllowed).fieldDecisions.find((f) => f.field === 'email')
      assertEq(phoneDecision.allowed, true, 'field scope should allow phone')
      assertEq(emailDecision.allowed, false, 'field scope should mask email')
      const pdpDenied = dataOf(await http('POST', ADMIN, '/admin/api/v1/pdp/evaluate', {
        token: storeToken, headers: maisonHeaders,
        body: { permission: 'oc:order:view', storeCode: 'STORE-B' },
      }))
      assertEq(pdpDenied.allowed, false, 'cross-store PDP must deny')
      assert(pdpDenied.reasons.includes('STORE_SCOPE_DENIED'), `store denial reason missing: ${JSON.stringify(pdpDenied)}`)

      const securityToken = dataOf(await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: 'security', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })).token
      const overDelegation = await http('POST', ADMIN, '/admin/api/v1/pdp/delegations', {
        token: securityToken, headers: maisonHeaders,
        body: { delegatee: 'ops_delegate', permissions: ['oc:payment:refund'], scope: { stores: ['STORE-A'] } },
      })
      assertEq(overDelegation.status, 403, `delegating unheld permission must be 403, got ${overDelegation.status}`)
      const delegation = await http('POST', ADMIN, '/admin/api/v1/pdp/delegations', {
        token: securityToken, headers: maisonHeaders,
        body: { delegatee: 'ops_delegate', permissions: ['sc:audit:view'], scope: {} },
      })
      assertEq(delegation.status, 200, `delegation create ${delegation.text.slice(0, 220)}`)
      const delegationNo = dataOf(delegation).delegationNo
      assertEq(dataOf(delegation).status, 'ACTIVE', 'delegation active')
      const revokeDelegation = await http('POST', ADMIN, `/admin/api/v1/pdp/delegations/${delegationNo}/revoke`, {
        token: securityToken, headers: maisonHeaders,
      })
      assertEq(revokeDelegation.status, 200, `delegation revoke ${revokeDelegation.text.slice(0, 200)}`)
      assertEq(dataOf(revokeDelegation).status, 'REVOKED', 'delegation revoked')

      const victimName = `review_${runId.toLowerCase()}`
      const victimToken = dataOf(await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: victimName, password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })).token
      const campaign = await http('POST', ADMIN, '/admin/api/v1/access-reviews', {
        token: adminToken, headers: maisonHeaders,
        body: { name: `Quarterly access review ${runId}`, items: [
          { subject: `cert_${runId}`, username: `cert_${runId}`, roles: ['viewer'] },
          { subject: victimName, username: victimName, roles: ['viewer'] },
        ] },
      })
      assertEq(campaign.status, 200, `access review create ${campaign.text.slice(0, 220)}`)
      const c = dataOf(campaign)
      assert(c.campaignNo && c.items.length === 2 && c.status === 'OPEN', `bad campaign: ${JSON.stringify(c)}`)
      const certify = await http('POST', ADMIN, `/admin/api/v1/access-reviews/items/${c.items[0].id}/certify`, {
        token: adminToken, headers: maisonHeaders, body: { note: 'confirmed still required' },
      })
      assertEq(certify.status, 200, `access review certify ${certify.text.slice(0, 200)}`)
      assertEq(dataOf(certify).status, 'CERTIFIED', 'item certified')
      const revoke = await http('POST', ADMIN, `/admin/api/v1/access-reviews/items/${c.items[1].id}/revoke`, {
        token: adminToken, headers: maisonHeaders, body: { note: 'role no longer needed' },
      })
      assertEq(revoke.status, 200, `access review revoke ${revoke.text.slice(0, 220)}`)
      assertEq(dataOf(revoke).status, 'REVOKED', 'item revoked')
      assert(dataOf(revoke).sessionsRevoked >= 1 && dataOf(revoke).identityRevoked === true, 'access review should revoke session/identity')
      const victimAfter = await http('GET', ADMIN, '/admin/api/v1/platform/module-availability', {
        token: victimToken, headers: { ...scopeHeaders(), 'X-CE-Workspace-Id': 'group-richemont', 'X-CE-Workspace-Type': 'group' },
      })
      assertEq(victimAfter.status, 401, `access review revoked user token must be 401, got ${victimAfter.status}`)
      const campaignAfter = await http('GET', ADMIN, `/admin/api/v1/access-reviews/${c.campaignNo}`, { token: adminToken, headers: maisonHeaders })
      assertEq(dataOf(campaignAfter).status, 'COMPLETED', 'all-decided campaign should be COMPLETED')
      return `pdpScope=ok delegationRevoked=ok campaign=${c.campaignNo} revokedSessions=${dataOf(revoke).sessionsRevoked}`
    })

    await step('Fapiao lifecycle: provider issue/failure retry, signed callback, red-flush, reissue and audited download', async () => {
      const orderNo = `FP-ORDER-${runId}`
      await http('POST', MOCK, '/admin/scenario', { body: { path: '/fapiao/issue', status: 500, body: { error: 'fapiao provider down' } } })
      const failedApply = await http('POST', INTEGRATION, '/api/v1/integrations/fapiao/requests', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `fp-${runId}` },
        body: { orderNo, amount: 1280, currency: 'CNY', title: 'Mock Client', taxNo: '91310000MA1K123456' },
      })
      assertEq(failedApply.status, 503, `fapiao provider failure must be 503, got ${failedApply.status} ${failedApply.text.slice(0, 160)}`)
      const failedList = await http('GET', INTEGRATION, `/api/v1/integrations/fapiao/requests?orderNo=${encodeURIComponent(orderNo)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(failedList.status, 200, `fapiao list ${failedList.text.slice(0, 200)}`)
      const failedReq = dataOf(failedList).find((r) => r.orderNo === orderNo)
      assert(failedReq && failedReq.status === 'ISSUE_FAILED' && failedReq.taxNoMasked && !String(failedReq.taxNoMasked).includes('MA1K123456'),
        `failed fapiao state wrong: ${JSON.stringify(failedReq)}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })
      const retried = await http('POST', INTEGRATION, `/api/v1/integrations/fapiao/requests/${failedReq.requestNo}/retry`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(retried.status, 200, `fapiao retry ${retried.text.slice(0, 220)}`)
      const issued = dataOf(retried)
      assertEq(issued.status, 'ISSUED', `fapiao retry should be ISSUED: ${JSON.stringify(issued)}`)
      assert(issued.providerFapiaoNo && issued.providerReference, 'fapiao provider refs missing')
      const duplicateApply = await http('POST', INTEGRATION, '/api/v1/integrations/fapiao/requests', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `fp-dup-${runId}` },
        body: { orderNo, amount: 1280, currency: 'CNY', title: 'Duplicate Attempt' },
      })
      assertEq(duplicateApply.status, 409, `duplicate active fapiao must be 409, got ${duplicateApply.status}`)

      const download = await http('GET', INTEGRATION, `/api/v1/integrations/fapiao/requests/${failedReq.requestNo}/download`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(download.status, 200, `fapiao download ${download.text.slice(0, 200)}`)
      assert(dataOf(download).watermark && dataOf(download).downloadCount >= 1 && dataOf(download).pdfUrl, 'fapiao download metadata missing')

      // Active-runtime admin query (no legacy fapiao-service dependency)
      const adminFapiao = await http('GET', ADMIN, `/admin/api/v1/fapiao?orderNo=${encodeURIComponent(orderNo)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(adminFapiao.status, 200, `admin fapiao query ${adminFapiao.text.slice(0, 220)}`)
      const adminRows = dataOf(adminFapiao)
      assert(Array.isArray(adminRows) && adminRows.some((r) => r.fapiaoNo === issued.providerFapiaoNo && r.status === 'ISSUED'),
        `admin fapiao query should read active integration-runtime store: ${JSON.stringify(adminRows)}`)
      const adminByNo = await http('GET', ADMIN, `/admin/api/v1/fapiao?fapiaoNo=${encodeURIComponent(issued.providerFapiaoNo)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(adminByNo.status, 200, `admin fapiao query by fapiaoNo ${adminByNo.text.slice(0, 200)}`)
      assert(dataOf(adminByNo).some((r) => r.fapiaoNo === issued.providerFapiaoNo), 'admin fapiao query by number failed')

      // callback path: provider returns PENDING -> request stays failed until signed callback confirms ISSUED
      await http('POST', MOCK, '/admin/scenario', { body: { path: '/fapiao/issue', body: { status: 'PENDING' } } })
      const orderCb = `FP-CB-${runId}`
      const pendingApply = await http('POST', INTEGRATION, '/api/v1/integrations/fapiao/requests', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `fp-cb-${runId}` },
        body: { orderNo: orderCb, amount: 520, currency: 'CNY', title: 'Callback Client' },
      })
      assertEq(pendingApply.status, 503, `PENDING provider response must not mark ISSUED (503), got ${pendingApply.status}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })
      const pendingList = dataOf(await http('GET', INTEGRATION, `/api/v1/integrations/fapiao/requests?orderNo=${encodeURIComponent(orderCb)}`, {
        token: adminToken, headers: maisonHeaders,
      }))
      const cbReq = pendingList[0]
      assertEq(cbReq.status, 'ISSUE_FAILED', 'pending provider response should persist ISSUE_FAILED')
      const cbRaw = JSON.stringify({ tenantId: 'maison-a', requestNo: cbReq.requestNo, status: 'ISSUED', fapiaoNo: `CB-FP-${runId}`, eventId: `fp-cb-evt-${runId}` })
      const cbTs = String(Math.floor(Date.now() / 1000))
      const cbRes = await http('POST', INTEGRATION, '/callbacks/fapiao/mock', {
        headers: { 'Content-Type': 'application/json', 'X-Fapiao-Timestamp': cbTs,
          'X-Fapiao-Signature': `sha256=${hmacHex(integrationCallbackSecret, `${cbTs}\n${cbRaw}`)}` },
        body: cbRaw,
      })
      assertEq(cbRes.status, 200, `fapiao callback ${cbRes.text.slice(0, 220)}`)
      assertEq(dataOf(cbRes).applied, true, 'fapiao callback should apply ISSUED')
      assertEq(dataOf(cbRes).status, 'ISSUED', 'fapiao callback status ISSUED')
      const cbDup = await http('POST', INTEGRATION, '/callbacks/fapiao/mock', {
        headers: { 'Content-Type': 'application/json', 'X-Fapiao-Timestamp': cbTs,
          'X-Fapiao-Signature': `sha256=${hmacHex(integrationCallbackSecret, `${cbTs}\n${cbRaw}`)}` },
        body: cbRaw,
      })
      assertEq(cbDup.status, 200, `fapiao duplicate callback ${cbDup.text.slice(0, 220)}`)
      assertEq(dataOf(cbDup).duplicate, true, 'duplicate fapiao callback flagged')
      const cbBad = await http('POST', INTEGRATION, '/callbacks/fapiao/mock', {
        headers: { 'Content-Type': 'application/json', 'X-Fapiao-Timestamp': cbTs, 'X-Fapiao-Signature': 'deadbeef' },
        body: cbRaw,
      })
      assert(cbBad.status === 401 || cbBad.status === 403, `bad fapiao callback signature must fail closed, got ${cbBad.status}`)

      // red flush + reissue gated by high-risk approval
      const opsLogin = await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: 'ops_lead', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })
      const opsToken = dataOf(opsLogin).token
      const redBlocked = await http('POST', INTEGRATION, `/api/v1/integrations/fapiao/requests/${failedReq.requestNo}/red-flush`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'customer request' },
      })
      assertEq(redBlocked.status, 403, `unapproved fapiao red-flush must be 403, got ${redBlocked.status}`)
      const approval = dataOf(await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals', {
        token: adminToken, headers: maisonHeaders,
        body: { actionType: 'INVOICE_RED_FLUSH', targetType: 'FAPIAO', targetId: failedReq.requestNo, reason: 'red flush test' },
      }))
      const approve = await http('POST', ADMIN, `/admin/api/v1/high-risk-approvals/${approval.id}/approve`, {
        token: opsToken, headers: maisonHeaders, body: { comment: 'approved red flush' },
      })
      assertEq(approve.status, 200, `red flush approval ${approve.text.slice(0, 200)}`)
      const red = await http('POST', INTEGRATION, `/api/v1/integrations/fapiao/requests/${failedReq.requestNo}/red-flush`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'customer request' },
      })
      assertEq(red.status, 200, `fapiao red flush ${red.text.slice(0, 220)}`)
      assertEq(dataOf(red).status, 'RED_FLUSHED', 'fapiao red flushed')
      const reissue = await http('POST', INTEGRATION, `/api/v1/integrations/fapiao/requests/${failedReq.requestNo}/reissue`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(reissue.status, 200, `fapiao reissue ${reissue.text.slice(0, 220)}`)
      assertEq(dataOf(reissue).status, 'REISSUED', 'fapiao reissued')
      assertEq(dataOf(reissue).originalFapiaoNo, issued.providerFapiaoNo, 'reissue should reference original fapiao')
      assert(dataOf(reissue).providerFapiaoNo !== issued.providerFapiaoNo, 'reissue should produce a new fapiao number')
      return `request=${failedReq.requestNo} callback=${cbReq.requestNo} redFlush=ok reissue=ok`
    })

    await step('Documents & certificates: issue, list, verify, audited download, void and invalid type rejection', async () => {
      const orderNo = `DOC-ORDER-${runId}`
      const issuedRes = await http('POST', INTEGRATION, '/api/v1/integrations/documents', {
        token: adminToken, headers: maisonHeaders,
        body: { orderNo, documentType: 'AUTHENTICITY_CERTIFICATE', customerId: 'CUST-DOC-1', storeCode: 'SH001', title: 'Authenticity Certificate', content: { sku: 'RING-001', serial: 'SN-1' } },
      })
      assertEq(issuedRes.status, 201, `issue document ${issuedRes.text.slice(0, 220)}`)
      const doc = dataOf(issuedRes)
      assert(doc.documentNo && doc.verifyCode && doc.contentHash && doc.status === 'ISSUED', `bad issued document: ${JSON.stringify(doc)}`)
      const listed = await http('GET', INTEGRATION, `/api/v1/integrations/documents?orderNo=${encodeURIComponent(orderNo)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(listed.status, 200, `list documents ${listed.text.slice(0, 200)}`)
      assert(dataOf(listed).some((d) => d.documentNo === doc.documentNo), 'issued document not listed')
      const verified = await http('GET', INTEGRATION, `/api/v1/integrations/documents/${doc.documentNo}/verify`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(verified.status, 200, `verify document ${verified.text.slice(0, 200)}`)
      assertEq(dataOf(verified).valid, true, 'issued document should verify valid')
      const downloaded = await http('POST', INTEGRATION, `/api/v1/integrations/documents/${doc.documentNo}/download`, {
        token: adminToken, headers: maisonHeaders, body: {},
      })
      assertEq(downloaded.status, 200, `download document ${downloaded.text.slice(0, 200)}`)
      assert(dataOf(downloaded).downloadAvailable && dataOf(downloaded).watermark, 'document download metadata missing')
      const voided = await http('POST', INTEGRATION, `/api/v1/integrations/documents/${doc.documentNo}/void`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'damaged certificate' },
      })
      assertEq(voided.status, 200, `void document ${voided.text.slice(0, 200)}`)
      assertEq(dataOf(voided).status, 'VOIDED', 'document should be voided')
      const verifyVoided = await http('GET', INTEGRATION, `/api/v1/integrations/documents/${doc.documentNo}/verify`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(dataOf(verifyVoided).valid, false, 'voided document must verify valid=false')
      const invalidType = await http('POST', INTEGRATION, '/api/v1/integrations/documents', {
        token: adminToken, headers: maisonHeaders, body: { orderNo, documentType: 'NOT_A_TYPE' },
      })
      assertEq(invalidType.status, 400, `invalid document type must be 400, got ${invalidType.status}`)
      return `document=${doc.documentNo} hash=${doc.contentHash.slice(0, 12)} verify=ok void=ok`
    })

    await step('OMS inventory feed sync projects sellable snapshots into active inventory projection', async () => {
      const run = await http('POST', INTEGRATION, '/api/v1/integrations/sync/oms-inventory/run', {
        token: adminToken, headers: maisonHeaders, body: {},
      })
      assertEq(run.status, 200, `oms inventory sync ${run.text.slice(0, 240)}`)
      assertEq(dataOf(run).syncKey, 'oms-inventory', 'oms inventory sync key')
      assert(dataOf(run).itemsSynced >= 2, `oms inventory sync items: ${JSON.stringify(dataOf(run))}`)
      const cached = await http('GET', INTEGRATION, '/api/v1/inventory/sellable?sku=RING-001&nodeCode=SH001&channel=web', {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(cached.status, 200, `sellable projection ${cached.text.slice(0, 220)}`)
      assertEq(dataOf(cached).source, 'OMS_FEED', 'sellable projection source should be OMS_FEED')
      assertEq(dataOf(cached).available, true, 'sellable projection should be available')
      assertEq(dataOf(cached).quantity, 12, 'sellable projection quantity mismatch')
      const status = await http('GET', INTEGRATION, '/api/v1/integrations/sync/status', { token: adminToken, headers: maisonHeaders })
      assertEq(status.status, 200, `sync status ${status.text.slice(0, 200)}`)
      assertEq(dataOf(status).omsInventoryEnabled, true, 'sync status should expose omsInventoryEnabled')
      return `items=${dataOf(run).itemsSynced} cursor=${dataOf(run).cursor}`
    })

    await step('Carrier tracking callback: signature, replay/conflict, monotonic status and anomaly queue', async () => {
      const sendCarrier = async (eventId, status, sign = true, trackingNo = `TRK-${runId}`) => {
        const raw = JSON.stringify({ tenantId: 'maison-a', trackingNo, orderNo: dtcOrderNo, status, eventId })
        const ts = String(Math.floor(Date.now() / 1000))
        return http('POST', INTEGRATION, '/callbacks/carrier/mock', {
          headers: { 'Content-Type': 'application/json', 'X-Carrier-Timestamp': ts,
            'X-Carrier-Signature': sign ? `sha256=${hmacHex(integrationCallbackSecret, `${ts}\n${raw}`)}` : 'deadbeef' },
          body: raw,
        })
      }
      const inTransit = await sendCarrier(`car-evt-1-${runId}`, 'IN_TRANSIT')
      assertEq(inTransit.status, 200, `carrier callback ${inTransit.text.slice(0, 200)}`)
      assertEq(dataOf(inTransit).duplicate, false, 'first carrier callback not duplicate')
      const dup = await sendCarrier(`car-evt-1-${runId}`, 'IN_TRANSIT')
      assertEq(dataOf(dup).duplicate, true, 'carrier duplicate callback flagged')
      const conflict = await sendCarrier(`car-evt-1-${runId}`, 'DELIVERED')
      assertEq(conflict.status, 409, `same carrier eventId with different payload must be 409, got ${conflict.status}`)
      const badSig = await sendCarrier(`car-evt-bad-${runId}`, 'DELIVERED', false)
      assert(badSig.status === 401 || badSig.status === 403, `bad carrier signature must fail closed, got ${badSig.status}`)
      const delivered = await sendCarrier(`car-evt-2-${runId}`, 'DELIVERED')
      assertEq(dataOf(delivered).latestStatus, 'DELIVERED', 'carrier delivered status')
      const late = await sendCarrier(`car-evt-3-${runId}`, 'IN_TRANSIT')
      assertEq(dataOf(late).latestStatus, 'DELIVERED', 'terminal delivered status must not be downgraded by later in-transit event')
      const anomaly = await sendCarrier(`car-evt-4-${runId}`, 'DAMAGED')
      assertEq(dataOf(anomaly).anomaly, true, 'damaged event classified as anomaly')
      const anomalies = await http('GET', INTEGRATION, '/api/v1/integrations/carrier/anomalies', { token: adminToken, headers: maisonHeaders })
      assertEq(anomalies.status, 200, `carrier anomalies ${anomalies.text.slice(0, 200)}`)
      assert(dataOf(anomalies).data.some((a) => a.trackingNo === `TRK-${runId}` && a.anomaly === true), 'carrier anomaly row missing')
      return `tracking=TRK-${runId} duplicate=ok conflict=409 anomaly=ok`
    })

    await step('CRM customer 360 projection, stale preservation and consent sync to CRM', async () => {
      const customerId = `CUST-360-${runId}`
      const refresh = await http('POST', INTEGRATION, `/api/v1/integrations/crm/customers/${encodeURIComponent(customerId)}/refresh`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(refresh.status, 200, `crm refresh ${refresh.text.slice(0, 220)}`)
      const p1 = dataOf(refresh)
      assertEq(p1.customerId, customerId, 'crm projection customerId')
      assertEq(p1.stale, false, 'fresh projection stale=false')
      assert(p1.sourceSystem === 'CRM' && p1.version && p1.phoneMasked && p1.emailMasked, `crm projection fields missing: ${JSON.stringify(p1)}`)
      assert(!String(p1.phoneMasked).includes('13800001234') && !String(p1.emailMasked).includes('crm.client'), 'crm projection leaked raw PII')

      await http('POST', MOCK, '/admin/scenario', { body: { path: `/crm/customers/${customerId}`, status: 500, body: { error: 'crm down' } } })
      const failedRefresh = await http('GET', INTEGRATION, `/api/v1/integrations/crm/customers/${encodeURIComponent(customerId)}/360?refresh=true`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(failedRefresh.status, 503, `crm outage must fail closed 503, got ${failedRefresh.status}`)
      const stale = await http('GET', INTEGRATION, `/api/v1/integrations/crm/customers/${encodeURIComponent(customerId)}/360`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(dataOf(stale).stale, true, 'failed CRM refresh must mark existing projection stale')
      assert(dataOf(stale).lastError, 'stale projection should carry lastError')
      await http('POST', MOCK, '/admin/reset', { body: {} })

      const consent = await http('POST', INTEGRATION, `/api/v1/integrations/crm/customers/${encodeURIComponent(customerId)}/consent`, {
        token: adminToken, headers: maisonHeaders,
        body: { status: 'WITHDRAWN', purpose: 'NOTIFICATION', channel: 'EMAIL', policyVersion: 'v2', evidence: 'customer request' },
      })
      assertEq(consent.status, 200, `crm consent sync ${consent.text.slice(0, 220)}`)
      assertEq(dataOf(consent).propagatedTo, 'CRM', 'consent should propagate to CRM')
      assertEq(dataOf(consent).consentStatus, 'WITHDRAWN', 'consent status')
      const requests = await http('GET', MOCK, `/admin/requests?path=/crm/customers/${customerId}/consent`)
      assert(requests.json.requests.length >= 1 && requests.json.requests[0].body.status === 'WITHDRAWN', 'CRM did not receive consent withdrawal')
      const refreshed = await http('GET', INTEGRATION, `/api/v1/integrations/crm/customers/${encodeURIComponent(customerId)}/360?refresh=true`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(dataOf(refreshed).consentStatus, 'WITHDRAWN', 'CRM projection should reflect withdrawn consent')
      const sla = await http('GET', ADMIN, '/admin/api/v1/orders/risk-review/sla', { token: adminToken, headers: maisonHeaders })
      assertEq(sla.status, 200, `risk review SLA ${sla.text.slice(0, 200)}`)
      assert(typeof dataOf(sla).breached === 'number' && Array.isArray(dataOf(sla).items), `risk review SLA payload invalid: ${JSON.stringify(dataOf(sla))}`)
      return `customer=${customerId} stalePreserved=ok consentPropagated=ok riskSla=${dataOf(sla).total}`
    })

    await step('Product customization: options validation, attachments, preview hash, tamper reject, confirm and compensation', async () => {
      const valid = await http('POST', COMMERCE, '/api/v1/customization/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { sku: 'RING-001', customization: { engraving: 'A&B', size: '52' },
          attachments: [{ fileName: 'design.png', contentType: 'image/png', size: 1024, checksum: 'abc123def456' }] },
      })
      assertEq(valid.status, 200, `customization validate ${valid.text.slice(0, 240)}`)
      const v = dataOf(valid)
      assertEq(v.valid, true, 'customization preview valid')
      assert(v.contentHash && v.contentHash.length === 64 && v.attachments.length === 1 && v.leadTimeDays >= 3, `customization preview incomplete: ${JSON.stringify(v)}`)
      const badValue = await http('POST', COMMERCE, '/api/v1/customization/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { sku: 'RING-001', customization: { engraving: 'A&B', size: '99' } },
      })
      assertEq(badValue.status, 400, `invalid allowedValues must be rejected 400, got ${badValue.status}`)
      const badAttachment = await http('POST', COMMERCE, '/api/v1/customization/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { sku: 'RING-001', customization: { size: '52' },
          attachments: [{ fileName: '../evil.exe', contentType: 'application/octet-stream', size: 10, checksum: 'x' }] },
      })
      assertEq(badAttachment.status, 400, `invalid attachment must be rejected 400, got ${badAttachment.status}`)
      const tamper = await http('POST', COMMERCE, '/api/v1/customization/confirm', {
        token: adminToken, headers: maisonHeaders,
        body: { requestNo: v.requestNo, contentHash: '0'.repeat(64) },
      })
      assertEq(tamper.status, 409, `tampered customization contentHash must be 409, got ${tamper.status}`)
      const confirm = await http('POST', COMMERCE, '/api/v1/customization/confirm', {
        token: adminToken, headers: maisonHeaders,
        body: { requestNo: v.requestNo, contentHash: v.contentHash },
      })
      assertEq(confirm.status, 200, `customization confirm ${confirm.text.slice(0, 220)}`)
      assertEq(dataOf(confirm).status, 'CONFIRMED', 'customization confirmed')
      const comp = await http('POST', COMMERCE, `/api/v1/customization/requests/${v.requestNo}/compensate`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'OMS_REJECTED' },
      })
      assertEq(comp.status, 200, `customization compensate ${comp.text.slice(0, 200)}`)
      assertEq(dataOf(comp).status, 'COMPENSATED', 'customization compensated')
      return `request=${v.requestNo} hash=${v.contentHash.slice(0, 12)} confirm=tamper409+ok compensate=ok`
    })

    await step('Customer CIAM: SMS OTP request/verify/rate-limit, sessions, OTP step-up social bind and account delete', async () => {
      const phone = '13800009999'
      const customerId = `CUST-CIAM-${runId}`
      const requested = await http('POST', MANAGEMENT, '/api/v1/identity/ciam/otp/request', {
        token: adminToken, headers: maisonHeaders,
        body: { phone, purpose: 'LOGIN', customerId },
      })
      assertEq(requested.status, 200, `otp request ${requested.text.slice(0, 220)}`)
      const challenge = dataOf(requested)
      assert(challenge.challengeId && challenge.expiresAt && challenge.providerStatus === 'SENT', `bad otp challenge: ${JSON.stringify(challenge)}`)
      const smsLogs = await http('GET', MOCK, '/admin/requests?path=/sms/send')
      const lastSms = smsLogs.json.requests.filter((r) => r.path === '/sms/send').slice(-1)[0]
      assert(lastSms && lastSms.body.phone === phone && /^[0-9]{6}$/.test(String(lastSms.body.code)), 'SMS mock did not receive OTP code')
      const otpCode = String(lastSms.body.code)
      const wrong = await http('POST', MANAGEMENT, '/api/v1/identity/ciam/otp/verify', {
        token: adminToken, headers: maisonHeaders, body: { challengeId: challenge.challengeId, code: '000000' === otpCode ? '111111' : '000000' },
      })
      assertEq(wrong.status, 401, `wrong OTP must be 401, got ${wrong.status}`)
      const verified = await http('POST', MANAGEMENT, '/api/v1/identity/ciam/otp/verify', {
        token: adminToken, headers: maisonHeaders,
        body: { challengeId: challenge.challengeId, code: otpCode, createSession: true, channel: 'WEB', deviceId: `dev-${runId}` },
      })
      assertEq(verified.status, 200, `otp verify ${verified.text.slice(0, 240)}`)
      const v = dataOf(verified)
      assert(v.verified === true && v.stepUpToken && v.sessionId && v.customerId === customerId, `bad otp verify: ${JSON.stringify(v)}`)
      const stepUp = await http('POST', MANAGEMENT, '/api/v1/identity/ciam/otp/step-up/verify', {
        token: adminToken, headers: maisonHeaders, body: { stepUpToken: v.stepUpToken },
      })
      assertEq(stepUp.status, 200, `step-up verify ${stepUp.text.slice(0, 200)}`)
      assertEq(dataOf(stepUp).valid, true, 'OTP step-up token valid')

      const autoBind = await http('POST', MANAGEMENT, '/api/v1/identity/ciam/social/auto-bind', {
        token: adminToken, headers: maisonHeaders,
        body: { stepUpToken: v.stepUpToken, provider: 'keycloak', providerSubject: `otp-social-${runId}`,
          email: `otp-social-${runId.toLowerCase()}@example.invalid`, displayName: 'OTP Social', profileConsent: true },
      })
      assertEq(autoBind.status, 200, `otp social auto-bind ${autoBind.text.slice(0, 240)}`)
      assertEq(dataOf(autoBind).autoBound, true, 'OTP step-up auto-bind should succeed')
      assertEq(dataOf(autoBind).binding.customerId, customerId, 'auto-bound customer mismatch')

      const sessions = await http('GET', MANAGEMENT, `/api/v1/identity/ciam/sessions?customerId=${encodeURIComponent(customerId)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(sessions.status, 200, `ciam sessions ${sessions.text.slice(0, 200)}`)
      assert(dataOf(sessions).some((s) => s.sessionId === v.sessionId && s.status === 'ACTIVE'), 'customer session missing')
      const checkActive = dataOf(await http('GET', MANAGEMENT, `/api/v1/identity/ciam/sessions/${v.sessionId}/check`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(checkActive.active, true, 'customer session should be active')
      const revokeSession = await http('POST', MANAGEMENT, `/api/v1/identity/ciam/sessions/${v.sessionId}/revoke`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'customer logout' },
      })
      assertEq(revokeSession.status, 200, `revoke session ${revokeSession.text.slice(0, 200)}`)
      assertEq(dataOf(revokeSession).status, 'REVOKED', 'session revoked')
      const checkRevoked = dataOf(await http('GET', MANAGEMENT, `/api/v1/identity/ciam/sessions/${v.sessionId}/check`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(checkRevoked.active, false, 'revoked session must be inactive')

      let rateLimited = null
      for (let i = 0; i < 5; i++) {
        const res = await http('POST', MANAGEMENT, '/api/v1/identity/ciam/otp/request', {
          token: adminToken, headers: maisonHeaders, body: { phone, purpose: 'LOGIN' },
        })
        if (res.status === 429) { rateLimited = res; break }
      }
      assert(rateLimited, 'OTP rate limit was not enforced within window')
      const deleted = await http('POST', MANAGEMENT, `/api/v1/identity/ciam/customers/${encodeURIComponent(customerId)}/delete`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(deleted.status, 200, `ciam delete ${deleted.text.slice(0, 200)}`)
      assertEq(dataOf(deleted).deleted, true, 'customer deleted')
      return `challenge=${challenge.challengeId} sessions=revoked socialAutoBind=ok otpRateLimit=429 delete=ok`
    })

    await step('Channel/partner/device identity: scope, read-only marketplace, quota, device binding and partner offboarding', async () => {
      const client = await http('POST', MANAGEMENT, '/api/v1/identity/access/clients', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'POS', scopes: 'order:read,order:write', storeScope: 'STORE-A', quotaPerMinute: 2 },
      })
      assertEq(client.status, 200, `channel client create ${client.text.slice(0, 220)}`)
      const c = dataOf(client)
      assert(c.clientId && c.clientSecret && c.readOnly === false, `bad channel client: ${JSON.stringify(c)}`)
      const ok1 = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: c.clientId, clientSecret: c.clientSecret, tenantId: 'maison-a', channel: 'POS', storeCode: 'STORE-A', requiredScope: 'order:write' },
      })
      assertEq(ok1.status, 200, `client validate ${ok1.text.slice(0, 200)}`)
      assertEq(dataOf(ok1).allowed, true, 'POS client allowed own store')
      const crossStore = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: c.clientId, clientSecret: c.clientSecret, tenantId: 'maison-a', channel: 'POS', storeCode: 'STORE-B', requiredScope: 'order:read' },
      })
      assertEq(crossStore.status, 403, `cross-store channel client must be 403, got ${crossStore.status}`)
      const crossChannel = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: c.clientId, clientSecret: c.clientSecret, tenantId: 'maison-a', channel: 'CR' + 'C', storeCode: 'STORE-A', requiredScope: 'order:read' },
      })
      assertEq(crossChannel.status, 403, `cross-channel channel client must be 403, got ${crossChannel.status}`)
      const noScope = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: c.clientId, clientSecret: c.clientSecret, tenantId: 'maison-a', channel: 'POS', storeCode: 'STORE-A', requiredScope: 'payment:write' },
      })
      assertEq(noScope.status, 403, `missing scope must be 403, got ${noScope.status}`)
      const ok2 = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: c.clientId, clientSecret: c.clientSecret, tenantId: 'maison-a', channel: 'POS', storeCode: 'STORE-A', requiredScope: 'order:read' },
      })
      assertEq(ok2.status, 200, `client second validated call ${ok2.text.slice(0, 200)}`)
      const quotaHit = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: c.clientId, clientSecret: c.clientSecret, tenantId: 'maison-a', channel: 'POS', storeCode: 'STORE-A', requiredScope: 'order:read' },
      })
      assertEq(quotaHit.status, 429, `channel client quota must be 429, got ${quotaHit.status}`)
      const revokeClient = await http('POST', MANAGEMENT, `/api/v1/identity/access/clients/${c.clientId}/revoke`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(revokeClient.status, 200, `revoke channel client ${revokeClient.text.slice(0, 200)}`)
      assertEq(dataOf(revokeClient).status, 'REVOKED', 'channel client revoked')
      const afterRevoke = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: c.clientId, clientSecret: c.clientSecret, tenantId: 'maison-a', channel: 'POS', storeCode: 'STORE-A', requiredScope: 'order:read' },
      })
      assertEq(afterRevoke.status, 403, `revoked channel client must be 403, got ${afterRevoke.status}`)

      const marketClient = dataOf(await http('POST', MANAGEMENT, '/api/v1/identity/access/clients', {
        token: adminToken, headers: maisonHeaders, body: { channel: 'MARKETPLACE' },
      }))
      const marketWrite = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: marketClient.clientId, clientSecret: marketClient.clientSecret, tenantId: 'maison-a', channel: 'MARKETPLACE', requiredScope: 'order:write' },
      })
      assertEq(marketWrite.status, 403, `marketplace read-only client must not write, got ${marketWrite.status}`)
      const marketRead = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: marketClient.clientId, clientSecret: marketClient.clientSecret, tenantId: 'maison-a', channel: 'MARKETPLACE', requiredScope: 'marketplace:read' },
      })
      assertEq(marketRead.status, 200, `marketplace read validation ${marketRead.text.slice(0, 200)}`)
      assertEq(dataOf(marketRead).readOnly, true, 'marketplace client marked readOnly')

      const deviceId = `POS-${runId}`
      const bind = await http('POST', MANAGEMENT, '/api/v1/identity/access/devices', {
        token: adminToken, headers: maisonHeaders,
        body: { deviceId, storeCode: 'STORE-A', channel: 'POS', certificateFingerprint: 'FP-ABC-123' },
      })
      assertEq(bind.status, 200, `device bind ${bind.text.slice(0, 220)}`)
      assertEq(dataOf(bind).status, 'ACTIVE', 'device active')
      const devOk = await http('POST', MANAGEMENT, '/api/v1/identity/access/devices/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { deviceId, storeCode: 'STORE-A', channel: 'POS', certificateFingerprint: 'FP-ABC-123' },
      })
      assertEq(devOk.status, 200, `device validate ${devOk.text.slice(0, 200)}`)
      const devWrongStore = await http('POST', MANAGEMENT, '/api/v1/identity/access/devices/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { deviceId, storeCode: 'STORE-B', channel: 'POS', certificateFingerprint: 'FP-ABC-123' },
      })
      assertEq(devWrongStore.status, 403, `cross-store device must be 403, got ${devWrongStore.status}`)
      const devTampered = await http('POST', MANAGEMENT, '/api/v1/identity/access/devices/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { deviceId, storeCode: 'STORE-A', channel: 'POS', certificateFingerprint: 'FP-TAMPERED' },
      })
      assertEq(devTampered.status, 403, `tampered device fingerprint must be 403, got ${devTampered.status}`)
      const devRevoke = await http('POST', MANAGEMENT, `/api/v1/identity/access/devices/${encodeURIComponent(deviceId)}/revoke`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(devRevoke.status, 200, `device revoke ${devRevoke.text.slice(0, 200)}`)
      assertEq(dataOf(devRevoke).status, 'REVOKED', 'device revoked')
      const devAfterRevoke = await http('POST', MANAGEMENT, '/api/v1/identity/access/devices/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { deviceId, storeCode: 'STORE-A', channel: 'POS', certificateFingerprint: 'FP-ABC-123' },
      })
      assertEq(devAfterRevoke.status, 403, `revoked device must be 403, got ${devAfterRevoke.status}`)

      const partner = dataOf(await http('POST', MANAGEMENT, '/api/v1/identity/access/partners', {
        token: adminToken, headers: maisonHeaders,
        body: { name: `Partner ${runId}`, scopes: 'order:read' },
      }))
      assert(partner.partnerId && partner.status === 'PENDING', `bad partner: ${JSON.stringify(partner)}`)
      const partnerClient = dataOf(await http('POST', MANAGEMENT, '/api/v1/identity/access/clients', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'PARTNER', partnerId: partner.partnerId, scopes: 'order:read' },
      }))
      const beforeApprove = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: partnerClient.clientId, clientSecret: partnerClient.clientSecret, tenantId: 'maison-a', channel: 'PARTNER', requiredScope: 'order:read' },
      })
      assertEq(beforeApprove.status, 403, `unapproved partner client must be 403, got ${beforeApprove.status}`)
      const approve = await http('POST', MANAGEMENT, `/api/v1/identity/access/partners/${partner.partnerId}/approve`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(approve.status, 200, `partner approve ${approve.text.slice(0, 200)}`)
      assertEq(dataOf(approve).status, 'ACTIVE', 'partner active')
      const afterApprove = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: partnerClient.clientId, clientSecret: partnerClient.clientSecret, tenantId: 'maison-a', channel: 'PARTNER', requiredScope: 'order:read' },
      })
      assertEq(afterApprove.status, 200, `approved partner client ${afterApprove.text.slice(0, 200)}`)
      const offboard = await http('POST', MANAGEMENT, `/api/v1/identity/access/partners/${partner.partnerId}/offboard`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(offboard.status, 200, `partner offboard ${offboard.text.slice(0, 200)}`)
      assert(dataOf(offboard).revokedClients >= 1, 'partner offboarding must revoke clients')
      const afterOffboard = await http('POST', MANAGEMENT, '/api/v1/identity/access/validate', {
        token: adminToken, headers: maisonHeaders,
        body: { clientId: partnerClient.clientId, clientSecret: partnerClient.clientSecret, tenantId: 'maison-a', channel: 'PARTNER', requiredScope: 'order:read' },
      })
      assertEq(afterOffboard.status, 403, `offboarded partner client must be 403, got ${afterOffboard.status}`)
      return `clientQuota=429 storeScope=403 deviceScope=ok marketplaceReadOnly=ok partnerOffboard=ok`
    })

    await step('MyAccess SCIM periodic reconciliation: repair missing/role drift and reject illegal role mappings', async () => {
      const recExternal = `MA-REC-${runId}`
      const badExternal = `MA-BAD-${runId}`
      const rec = await http('POST', MANAGEMENT, '/api/v1/identity/myaccess/reconcile', {
        token: adminToken, headers: maisonHeaders,
        body: { apply: true, users: [
          { externalId: recExternal, username: `recon_${runId.toLowerCase()}`, active: true, roles: ['ops'] },
          { externalId: badExternal, username: `bad_${runId.toLowerCase()}`, active: true, roles: ['ghost_role'] },
        ] },
      })
      assertEq(rec.status, 200, `scim reconcile ${rec.text.slice(0, 240)}`)
      const r1 = dataOf(rec)
      assert(r1.applied === true && r1.repaired >= 1 && r1.created >= 1, `reconcile expected repairs: ${JSON.stringify(r1)}`)
      assert(Array.isArray(r1.rejected) && r1.rejected.some((x) => x.externalId === badExternal && /role/i.test(x.reason)), `illegal role not rejected: ${JSON.stringify(r1.rejected)}`)
      const list = await http('GET', MANAGEMENT, `/scim/v2/Users?filter=userName%20eq%20%22recon_${runId.toLowerCase()}%22`, {
        token: adminToken, headers: maisonHeaders,
      })
      const roleValues = (u) => (u.roles || []).map((r) => (r && typeof r === 'object') ? r.value : r)
      assert(dataOf(list).Resources.some((u) => u.externalId === recExternal && u.active === true && roleValues(u).includes('ops')), 'reconciled SCIM user missing')
      const drift = await http('POST', MANAGEMENT, '/api/v1/identity/myaccess/reconcile', {
        token: adminToken, headers: maisonHeaders,
        body: { apply: true, users: [
          { externalId: recExternal, username: `recon_${runId.toLowerCase()}`, active: true, roles: ['cs', 'viewer'] },
        ] },
      })
      assertEq(drift.status, 200, `scim reconcile drift ${drift.text.slice(0, 220)}`)
      const r2 = dataOf(drift)
      assert(r2.repaired >= 1 && (r2.updated >= 1 || r2.deactivated >= 1), `reconcile drift not repaired: ${JSON.stringify(r2)}`)
      const list2 = await http('GET', MANAGEMENT, `/scim/v2/Users?filter=userName%20eq%20%22recon_${runId.toLowerCase()}%22`, {
        token: adminToken, headers: maisonHeaders,
      })
      assert(dataOf(list2).Resources.some((u) => u.externalId === recExternal && roleValues(u).includes('cs') && !roleValues(u).includes('ops')), 'role drift not reconciled')
      return `repaired=${r1.repaired} rejected=${r1.rejected.length} driftRepaired=${r2.repaired} deactivated=${r2.deactivated}`
    })

    await step('Privacy lifecycle: PII vault subject, legal hold blocks erasure, anonymization and audit trail', async () => {
      const subject = await http('POST', ADMIN, '/admin/api/v1/privacy/subjects', {
        token: adminToken, headers: maisonHeaders,
        body: { name: 'Privacy Client', phone: '13800001111', email: 'privacy@example.invalid' },
      })
      assertEq(subject.status, 200, `privacy subject create ${subject.text.slice(0, 220)}`)
      const s = dataOf(subject)
      assert(s.customerNo && s.piiEncryptionActive === true && s.phoneMasked.includes('****'), `bad privacy subject: ${JSON.stringify(s)}`)
      const hold = await http('POST', ADMIN, `/admin/api/v1/privacy/subjects/${encodeURIComponent(s.customerNo)}/legal-hold`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'litigation hold drill' },
      })
      assertEq(hold.status, 200, `legal hold ${hold.text.slice(0, 220)}`)
      const holdId = dataOf(hold).id
      const blocked = await http('POST', ADMIN, `/admin/api/v1/privacy/subjects/${encodeURIComponent(s.customerNo)}/erase`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'customer deletion request' },
      })
      assertEq(blocked.status, 409, `erasure under legal hold must be 409, got ${blocked.status}`)
      const statusHold = await http('GET', ADMIN, `/admin/api/v1/privacy/status?customerId=${encodeURIComponent(s.customerNo)}`, {
        token: adminToken, headers: maisonHeaders,
      })
      assert(dataOf(statusHold).activeLegalHolds >= 1 && dataOf(statusHold).erasures.some((e) => e.status === 'BLOCKED_LEGAL_HOLD'),
        `legal hold status wrong: ${JSON.stringify(dataOf(statusHold))}`)
      const release = await http('POST', ADMIN, `/admin/api/v1/privacy/legal-holds/${holdId}/release`, {
        token: adminToken, headers: maisonHeaders, body: { note: 'hold released' },
      })
      assertEq(release.status, 200, `release hold ${release.text.slice(0, 200)}`)
      assertEq(dataOf(release).status, 'RELEASED', 'legal hold released')
      const erased = await http('POST', ADMIN, `/admin/api/v1/privacy/subjects/${encodeURIComponent(s.customerNo)}/erase`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'customer deletion request' },
      })
      assertEq(erased.status, 200, `privacy erase ${erased.text.slice(0, 220)}`)
      const e = dataOf(erased)
      assert(e.status === 'EXECUTED' && e.anonymized === true && e.verification?.name === 'ANONYMIZED'
        && e.verification?.phonePresent === false && e.verification?.emailPresent === false, `erasure not verified: ${JSON.stringify(e)}`)
      return `subject=${s.customerNo} legalHoldBlocked=409 erasure=EXECUTED`
    })

    await step('Policy channel/store granular scope: signed activation with approval, scoped decision and impact', async () => {
      const opsToken = dataOf(await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: 'ops_lead', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })).token
      const finToken = dataOf(await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: 'fin', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })).token
      const content = {
        payment: { allowedMethods: ['ALIPAY', 'WECHAT_PAY', 'UNIONPAY'], maxAmount: 100000, currency: 'CNY',
          channels: { web: true, crc: true, retail: false } },
        discount: { tiers: { gold: 0.1 }, channels: ['web'], maxRate: 0.2, retailAllowed: false },
      }
      const draft = await http('POST', MANAGEMENT, '/api/v1/policy-releases', {
        token: adminToken, headers: maisonHeaders,
        body: { tenantId: 'maison-a', maisonId: 'maison-a', channel: 'web', storeCode: 'STORE-A', content },
      })
      assertEq(draft.status, 200, `policy draft ${draft.text.slice(0, 240)}`)
      const releaseNo = dataOf(draft).releaseNo
      assertEq(dataOf(draft).channel, 'WEB', 'policy channel normalized')
      assertEq(dataOf(draft).storeCode, 'STORE-A', 'policy storeCode persisted')
      const validate = await http('POST', MANAGEMENT, `/api/v1/policy-releases/${releaseNo}/validate`, {
        token: adminToken, headers: maisonHeaders, body: {},
      })
      assertEq(validate.status, 200, `policy validate ${validate.text.slice(0, 200)}`)
      const approve1 = await http('POST', MANAGEMENT, `/api/v1/policy-releases/${releaseNo}/approve`, {
        token: opsToken, headers: maisonHeaders, body: { comment: 'ops review' },
      })
      assertEq(approve1.status, 200, `policy approve1 ${approve1.text.slice(0, 200)}`)
      const approve2 = await http('POST', MANAGEMENT, `/api/v1/policy-releases/${releaseNo}/approve`, {
        token: finToken, headers: maisonHeaders, body: { comment: 'finance review' },
      })
      assertEq(approve2.status, 200, `policy approve2 ${approve2.text.slice(0, 200)}`)
      assertEq(dataOf(approve2).status, 'APPROVED', 'policy approved by two reviewers')
      const prepare = await http('POST', MANAGEMENT, `/api/v1/policy-releases/${releaseNo}/prepare`, {
        token: opsToken, headers: maisonHeaders, body: {},
      })
      assertEq(prepare.status, 200, `policy prepare ${prepare.text.slice(0, 200)}`)
      const activateBlocked = await http('POST', MANAGEMENT, `/api/v1/policy-releases/${releaseNo}/activate`, {
        token: opsToken, headers: maisonHeaders, body: {},
      })
      assertEq(activateBlocked.status, 403, `unapproved policy activation must be 403, got ${activateBlocked.status}`)
      const hra = dataOf(await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals', {
        token: adminToken, headers: maisonHeaders,
        body: { actionType: 'POLICY_ACTIVATE', targetType: 'POLICY', targetId: releaseNo, reason: 'policy activation drill' },
      }))
      const hraApprove = await http('POST', ADMIN, `/admin/api/v1/high-risk-approvals/${hra.id}/approve`, {
        token: opsToken, headers: maisonHeaders, body: { comment: 'policy change approved' },
      })
      assertEq(hraApprove.status, 200, `policy activation approval ${hraApprove.text.slice(0, 200)}`)
      const activate = await http('POST', MANAGEMENT, `/api/v1/policy-releases/${releaseNo}/activate`, {
        token: opsToken, headers: maisonHeaders, body: {},
      })
      assertEq(activate.status, 200, `policy activate ${activate.text.slice(0, 240)}`)
      assertEq(dataOf(activate).status, 'ACTIVE', 'policy active')
      const decisionA = await http('POST', MANAGEMENT, '/api/v1/policy-decisions/evaluate', {
        token: adminToken, headers: maisonHeaders,
        body: { tenantId: 'maison-a', maisonId: 'maison-a', channel: 'web', storeCode: 'STORE-A',
          paymentMethod: 'ALIPAY', price: 100, quantity: 1, currency: 'CNY', customerTier: 'gold' },
      })
      assertEq(decisionA.status, 200, `policy decision STORE-A ${decisionA.text.slice(0, 220)}`)
      assertEq(dataOf(decisionA).policyReleaseId, releaseNo, 'STORE-A decision should use scoped release')
      const decisionB = await http('POST', MANAGEMENT, '/api/v1/policy-decisions/evaluate', {
        token: adminToken, headers: maisonHeaders,
        body: { tenantId: 'maison-a', maisonId: 'maison-a', channel: 'web', storeCode: 'STORE-B',
          paymentMethod: 'ALIPAY', price: 100, quantity: 1, currency: 'CNY' },
      })
      assertEq(decisionB.status, 404, `STORE-B has no scoped policy and must fail closed 404, got ${decisionB.status}`)
      const impact = await http('GET', MANAGEMENT, `/api/v1/policy-releases/${releaseNo}/impact`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(impact.status, 200, `policy impact ${impact.text.slice(0, 200)}`)
      return `release=${releaseNo} scope=web/STORE-A approve2=ok activateApproval=ok decisionFallback=404`
    })

    await step('A-07 unified reconciliation center: cross-domain run, dedupe, work item lifecycle and export', async () => {
      // create a failing fapiao request for fapiao reconciliation
      await http('POST', MOCK, '/admin/scenario', { body: { path: '/fapiao/issue', status: 500, body: { error: 'fapiao failure for reconcile' } } })
      const failedFp = await http('POST', INTEGRATION, '/api/v1/integrations/fapiao/requests', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `fp-rec-${runId}` },
        body: { orderNo: `FP-REC-${runId}`, amount: 300, currency: 'CNY', title: 'Reconcile Client' },
      })
      assertEq(failedFp.status, 503, `fapiao reconcile failure setup ${failedFp.status}`)
      await http('POST', MOCK, '/admin/reset', { body: {} })

      const discStatement = await http('POST', PAYMENT, '/api/v1/reconciliation/statements', {
        token: adminToken, headers: { ...maisonHeaders, 'Idempotency-Key': `recon-disc-${runId}` },
        body: { statementRef: `STMT-DISC-${runId}`, channel: 'alipay', orderNo: dtcOrderNo, amount: 99999, currency: 'CNY', occurredAt: new Date().toISOString() },
      })
      assertEq(discStatement.status, 200, `discrepancy statement ${discStatement.text.slice(0, 200)}`)
      assertEq(dataOf(discStatement).status, 'DISCREPANCY', 'payment discrepancy statement status')

      const invRun = await http('POST', ADMIN, '/admin/api/v1/reconciliation/run/inventory', {
        token: adminToken, headers: maisonHeaders, body: { orderNo: failOrderRef },
      })
      assertEq(invRun.status, 200, `reconcile inventory ${invRun.text.slice(0, 220)}`)
      assert(dataOf(invRun).created >= 1, `inventory reconciliation should create work item: ${JSON.stringify(dataOf(invRun))}`)
      const payRun = await http('POST', ADMIN, '/admin/api/v1/reconciliation/run/payment', { token: adminToken, headers: maisonHeaders, body: {} })
      assertEq(payRun.status, 200, `reconcile payment ${payRun.text.slice(0, 220)}`)
      assert(dataOf(payRun).created >= 1, `payment reconciliation should create work item: ${JSON.stringify(dataOf(payRun))}`)
      const mktRun = await http('POST', ADMIN, '/admin/api/v1/reconciliation/run/marketplace', { token: adminToken, headers: maisonHeaders, body: {} })
      assertEq(mktRun.status, 200, `reconcile marketplace ${mktRun.text.slice(0, 220)}`)
      assert(dataOf(mktRun).created >= 1, `marketplace reconciliation should create work item: ${JSON.stringify(dataOf(mktRun))}`)
      const fpRun = await http('POST', ADMIN, '/admin/api/v1/reconciliation/run/fapiao', { token: adminToken, headers: maisonHeaders, body: {} })
      assertEq(fpRun.status, 200, `reconcile fapiao ${fpRun.text.slice(0, 220)}`)
      assert(dataOf(fpRun).created >= 1, `fapiao reconciliation should create work item: ${JSON.stringify(dataOf(fpRun))}`)
      const syncRun = await http('POST', ADMIN, '/admin/api/v1/reconciliation/run/sync', { token: adminToken, headers: maisonHeaders, body: {} })
      assertEq(syncRun.status, 200, `reconcile sync ${syncRun.text.slice(0, 220)}`)
      assert(dataOf(syncRun).syncConflicts >= 1 && dataOf(syncRun).created >= 1, `sync conflict work item not created: ${JSON.stringify(dataOf(syncRun))}`)
      const invRunAgain = await http('POST', ADMIN, '/admin/api/v1/reconciliation/run/inventory', {
        token: adminToken, headers: maisonHeaders, body: { orderNo: failOrderRef },
      })
      assertEq(dataOf(invRunAgain).created, 0, 'repeat reconciliation must not duplicate work items')
      assert(dataOf(invRunAgain).existing >= 1, 'repeat reconciliation should report existing work items')

      const paymentItems = dataOf(await http('GET', ADMIN, '/admin/api/v1/reconciliation/work-items?domain=PAYMENT&size=50', {
        token: adminToken, headers: maisonHeaders,
      })).data
      assert(paymentItems.length >= 1 && paymentItems[0].status === 'OPEN', 'payment work item missing/open')
      const paymentItem = paymentItems[0]
      const ignoreMissing = await http('POST', ADMIN, `/admin/api/v1/reconciliation/work-items/${paymentItem.id}/ignore`, {
        token: adminToken, headers: maisonHeaders, body: {},
      })
      assertEq(ignoreMissing.status, 400, `ignore without reason must be 400, got ${ignoreMissing.status}`)
      const ignored = await http('POST', ADMIN, `/admin/api/v1/reconciliation/work-items/${paymentItem.id}/ignore`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'confirmed duplicate statement test' },
      })
      assertEq(ignored.status, 200, `ignore work item ${ignored.text.slice(0, 200)}`)
      assertEq(dataOf(ignored).status, 'IGNORED', 'work item ignored')

      const mktItem = dataOf(await http('GET', ADMIN, '/admin/api/v1/reconciliation/work-items?domain=MARKETPLACE&size=50', {
        token: adminToken, headers: maisonHeaders,
      })).data[0]
      const closed = await http('POST', ADMIN, `/admin/api/v1/reconciliation/work-items/${mktItem.id}/close`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'settlement adjusted offline' },
      })
      assertEq(dataOf(closed).status, 'CLOSED', 'work item closed')

      const fpItem = dataOf(await http('GET', ADMIN, '/admin/api/v1/reconciliation/work-items?domain=FAPIAO&size=50', {
        token: adminToken, headers: maisonHeaders,
      })).data[0]
      const retried = await http('POST', ADMIN, `/admin/api/v1/reconciliation/work-items/${fpItem.id}/retry`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(retried.status, 200, `retry work item ${retried.text.slice(0, 220)}`)
      assert(dataOf(retried).rerun && typeof dataOf(retried).rerun.created === 'number', 'retry should rerun domain reconciliation')

      const summary = await http('GET', ADMIN, '/admin/api/v1/reconciliation/summary', { token: adminToken, headers: maisonHeaders })
      assertEq(summary.status, 200, 'reconciliation summary')
      assert(dataOf(summary).total >= 4 && dataOf(summary).byDomain.INVENTORY >= 1, `reconciliation summary wrong: ${JSON.stringify(dataOf(summary))}`)
      const exported = await http('GET', ADMIN, '/admin/api/v1/reconciliation/work-items/export', { token: adminToken, headers: maisonHeaders })
      assertEq(exported.status, 200, 'reconciliation export')
      assert(String(dataOf(exported).csv).startsWith('workItemNo,domain,') && String(dataOf(exported).csv).includes('INVENTORY'), 'reconciliation csv invalid')
      return `inventory=${dataOf(invRun).created} payment=${dataOf(payRun).created} marketplace=${dataOf(mktRun).created} fapiao=${dataOf(fpRun).created} sync=${dataOf(syncRun).created} dedupe=ok lifecycle=ok`
    })

    await step('DLQ operations and high-risk approval enforcement on inventory adjust, audit export, expiry and anomaly scan', async () => {
      const ingest = async (suffix) => {
        const res = await http('POST', ADMIN, '/admin/api/v1/internal/dlq/events', {
          headers: { 'X-CE-Internal-Token': internalToken },
          body: { eventId: `evt-dlq-${runId}-${suffix}`, eventType: 'order.sync.failed.v1',
            payload: JSON.stringify({ orderNo: dtcOrderNo, suffix }), errorMessage: 'mock consumer failure' },
        })
        assertEq(res.status, 200, `dlq ingest ${res.text.slice(0, 200)}`)
        return dataOf(res)
      }
      const ev1 = await ingest('1')
      const ev2 = await ingest('2')
      const list = await http('GET', ADMIN, '/admin/api/v1/dlq?status=OPEN&size=50', { token: adminToken, headers: maisonHeaders })
      assertEq(list.status, 200, `dlq list ${list.text.slice(0, 200)}`)
      assert(dataOf(list).data.some((d) => d.id === ev1.id) && dataOf(list).data.some((d) => d.id === ev2.id), 'ingested DLQ events missing from list')
      const skipNoReason = await http('POST', ADMIN, `/admin/api/v1/dlq/${ev1.id}/skip`, {
        token: adminToken, headers: maisonHeaders, body: {},
      })
      assertEq(skipNoReason.status, 400, `skip without reason must be 400, got ${skipNoReason.status}`)
      const skipped = await http('POST', ADMIN, `/admin/api/v1/dlq/${ev1.id}/skip`, {
        token: adminToken, headers: maisonHeaders, body: { reason: 'obsolete poison message' },
      })
      assertEq(skipped.status, 200, `dlq skip ${skipped.text.slice(0, 220)}`)
      assertEq(dataOf(skipped).status, 'SKIPPED', 'dlq event skipped')

      const opsToken = dataOf(await http('POST', ADMIN, '/admin/api/v1/auth/login', {
        body: { username: 'ops_lead', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
      })).token
      const dlqApproval = dataOf(await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals', {
        token: adminToken, headers: maisonHeaders,
        body: { actionType: 'DLQ_REPLAY', targetType: 'DLQ', targetId: String(ev2.id), reason: 'replay after fix' },
      }))
      const dlqApprove = await http('POST', ADMIN, `/admin/api/v1/high-risk-approvals/${dlqApproval.id}/approve`, {
        token: opsToken, headers: maisonHeaders, body: { comment: 'replay approved' },
      })
      assertEq(dlqApprove.status, 200, `dlq approval ${dlqApprove.text.slice(0, 200)}`)
      const replayed = await http('POST', ADMIN, `/admin/api/v1/dlq/${ev2.id}/replay`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(replayed.status, 200, `dlq replay ${replayed.text.slice(0, 220)}`)
      assertEq(dataOf(replayed).status, 'REPLAYED', 'dlq status replayed')
      assertEq(dataOf(replayed).retryCount, 1, 'dlq retry count increments')
      const mockReplay = await http('GET', MOCK, '/admin/requests?path=/dlq/replay')
      assert(mockReplay.json.requests.some((r) => r.body.eventId === `evt-dlq-${runId}-2`), 'DLQ replay endpoint not called')
      const replayResolved = await http('POST', ADMIN, `/admin/api/v1/dlq/${ev1.id}/replay`, {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(replayResolved.status, 409, `resolved DLQ replay must be 409, got ${replayResolved.status}`)

      // inventory adjust high-risk gate
      const adjustBlocked = await http('POST', COMMERCE, '/api/v1/inventory/reservations/adjust', {
        token: adminToken, headers: maisonHeaders,
        body: { sku: 'RING-001', quantity: 1, nodeCode: 'SH001', reason: 'cycle count' },
      })
      assertEq(adjustBlocked.status, 403, `unapproved inventory adjustment must be 403, got ${adjustBlocked.status}`)
      const invApproval = dataOf(await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals', {
        token: adminToken, headers: maisonHeaders,
        body: { actionType: 'INVENTORY_ADJUST', targetType: 'INVENTORY', targetId: 'RING-001', reason: 'cycle count adjustment' },
      }))
      await http('POST', ADMIN, `/admin/api/v1/high-risk-approvals/${invApproval.id}/approve`, {
        token: opsToken, headers: maisonHeaders, body: { comment: 'stock count verified' },
      })
      const adjust = await http('POST', COMMERCE, '/api/v1/inventory/reservations/adjust', {
        token: adminToken, headers: maisonHeaders,
        body: { sku: 'RING-001', quantity: 1, nodeCode: 'SH001', reason: 'cycle count' },
      })
      assertEq(adjust.status, 200, `approved inventory adjust ${adjust.text.slice(0, 220)}`)
      assertEq(dataOf(adjust).status, 'SYNCED', 'inventory adjust synced')
      const adjustMock = await http('GET', MOCK, '/admin/requests?path=/oms/inventory/sync')
      assert(adjustMock.json.requests.some((r) => r.body && r.body.adjustment === true && r.body.sku === 'RING-001'), 'OMS inventory adjust call missing')

      // audit export gate + watermark + hash chain
      const exportBlocked = await http('GET', ADMIN, '/admin/api/v1/audit-logs/export', { token: adminToken, headers: maisonHeaders })
      assertEq(exportBlocked.status, 403, `unapproved audit export must be 403, got ${exportBlocked.status}`)
      const exportApproval = dataOf(await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals', {
        token: adminToken, headers: maisonHeaders,
        body: { actionType: 'AUDIT_EXPORT', targetType: 'TENANT', targetId: 'maison-a', reason: 'quarterly audit export' },
      }))
      await http('POST', ADMIN, `/admin/api/v1/high-risk-approvals/${exportApproval.id}/approve`, {
        token: opsToken, headers: maisonHeaders, body: { comment: 'export approved' },
      })
      const exported = await http('GET', ADMIN, '/admin/api/v1/audit-logs/export', { token: adminToken, headers: maisonHeaders })
      assertEq(exported.status, 200, `audit export ${exported.text.slice(0, 220)}`)
      assert(String(dataOf(exported).watermark).includes('CE-AUDIT-EXPORT') && String(dataOf(exported).csv).startsWith('id,createdAt,'), 'audit export watermark/csv missing')
      const integrity = await http('GET', ADMIN, '/admin/api/v1/audit-logs/integrity/verify', { token: adminToken, headers: maisonHeaders })
      assertEq(integrity.status, 200, `audit integrity ${integrity.text.slice(0, 220)}`)
      assertEq(dataOf(integrity).valid, true, `audit hash chain broken: ${JSON.stringify(dataOf(integrity))}`)
      assert(dataOf(integrity).checked >= 1, 'audit hash chain checked 0 rows')

      // approval expiry
      const expiring = dataOf(await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals', {
        token: adminToken, headers: maisonHeaders,
        body: { actionType: 'REFUND', targetType: 'RETURN', targetId: `EXP-${runId}`, amount: 5000, currency: 'CNY',
          reason: 'expiry drill', expiresInSeconds: 1 },
      }))
      await sleep(1500)
      const expireRes = await http('POST', ADMIN, '/admin/api/v1/high-risk-approvals/expire', { token: adminToken, headers: maisonHeaders })
      assertEq(expireRes.status, 200, `approval expire ${expireRes.text.slice(0, 200)}`)
      assert(dataOf(expireRes).expired >= 1, 'no expired approval swept')
      const expiredApproval = dataOf(await http('GET', ADMIN, `/admin/api/v1/high-risk-approvals/${expiring.id}`, {
        token: adminToken, headers: maisonHeaders,
      }))
      assertEq(expiredApproval.status, 'EXPIRED', 'expired approval status')
      const anomalies = await http('GET', ADMIN, '/admin/api/v1/high-risk-approvals/anomalies', { token: adminToken, headers: maisonHeaders })
      assertEq(anomalies.status, 200, `approval anomalies ${anomalies.text.slice(0, 200)}`)
      assert(Array.isArray(dataOf(anomalies).anomalies), 'anomaly list missing')
      return `dlqReplay=ok skip=ok inventoryAdjustGate=ok auditExportGate=watermark integrity=valid expiry=ok`
    })

    await step('D-05 exception operations workbench aggregate, remediation action and source truthfulness', async () => {
      const list = await http('GET', ADMIN, '/admin/api/v1/exceptions?size=100', { token: adminToken, headers: maisonHeaders })
      assertEq(list.status, 200, `exception list ${list.text.slice(0, 240)}`)
      const l = dataOf(list)
      assert(Array.isArray(l.data) && l.data.some((i) => i.type === 'RECONCILIATION'), `reconciliation exceptions missing: ${JSON.stringify(l.data?.map((x) => x.type))}`)
      assert(l.sources && l.sources.dlq?.available === true && l.sources.sync?.available === true
        && l.sources.notifications?.available === true, `exception sources unavailable: ${JSON.stringify(l.sources)}`)
      const summary = await http('GET', ADMIN, '/admin/api/v1/exceptions/summary', { token: adminToken, headers: maisonHeaders })
      assertEq(summary.status, 200, `exception summary ${summary.text.slice(0, 200)}`)
      assert(dataOf(summary).total >= 1 && dataOf(summary).byType.RECONCILIATION >= 1, `exception summary wrong: ${JSON.stringify(dataOf(summary))}`)

      // create a failed notification and remediate through the exception center
      await http('POST', MOCK, '/admin/scenario', { body: { path: '/notification/send', status: 500, body: { error: 'exception center provider down' } } })
      const failed = dataOf(await http('POST', MANAGEMENT, '/api/v1/notifications/send', {
        token: adminToken, headers: maisonHeaders,
        body: { channel: 'sms', recipient: '13700001234', subject: 'Exception center failure', content: 'Will fail' },
      }))
      assertEq(failed.status, 'FAILED', 'exception center test notification should fail')
      await http('POST', MOCK, '/admin/reset', { body: {} })
      const failedList = await http('GET', ADMIN, '/admin/api/v1/exceptions?type=NOTIFICATION_FAILED&size=50', {
        token: adminToken, headers: maisonHeaders,
      })
      assert(dataOf(failedList).data.some((i) => i.id === failed.notificationNo), 'failed notification missing from exception center')
      const retryAction = await http('POST', ADMIN, '/admin/api/v1/exceptions/actions', {
        token: adminToken, headers: maisonHeaders,
        body: { type: 'NOTIFICATION_FAILED', id: failed.notificationNo, action: 'retry_notification', reason: 'provider recovered' },
      })
      assertEq(retryAction.status, 200, `exception notification retry ${retryAction.text.slice(0, 240)}`)
      assert(dataOf(retryAction).action === 'retry_notification', 'exception action echoed')
      const checkNotifRaw = dataOf(await http('GET', MANAGEMENT, `/api/v1/notifications?page=0&size=50`, { token: adminToken, headers: maisonHeaders }))
      const rows = Array.isArray(checkNotifRaw) ? checkNotifRaw : (checkNotifRaw?.data || checkNotifRaw?.content || [])
      assert(rows.some((n) => n.notificationNo === failed.notificationNo && n.status === 'SENT'), `notification retry via exception center not SENT: ${JSON.stringify(rows.find((n) => n.notificationNo === failed.notificationNo))}`)

      // reconciliation work item action via exception center
      const reconItems = dataOf(await http('GET', ADMIN, '/admin/api/v1/reconciliation/work-items?status=OPEN&size=50', {
        token: adminToken, headers: maisonHeaders,
      })).data
      assert(reconItems.length >= 1, 'no open reconciliation work item for exception action')
      const target = reconItems[0]
      const closeAction = await http('POST', ADMIN, '/admin/api/v1/exceptions/actions', {
        token: adminToken, headers: maisonHeaders,
        body: { type: 'RECONCILIATION', id: target.workItemNo, action: 'close', reason: 'closed via exception workbench' },
      })
      assertEq(closeAction.status, 200, `exception work item close ${closeAction.text.slice(0, 240)}`)
      const closed = dataOf(await http('GET', ADMIN, `/admin/api/v1/reconciliation/work-items?domain=${target.domain}&size=50`, {
        token: adminToken, headers: maisonHeaders,
      })).data.find((i) => i.id === target.id)
      assertEq(closed.status, 'CLOSED', 'work item closed via exception center')
      return `types=${[...new Set(l.data.map((x) => x.type))].join(',')} notificationRetry=ok workItemClose=ok`
    })

    await step('D-03 business SLO metrics and runtime observability expose real counters', async () => {
      const commerceMetrics = await http('GET', COMMERCE, '/actuator/prometheus', { headers: { Accept: 'text/plain' } })
      assertEq(commerceMetrics.status, 200, `commerce metrics ${commerceMetrics.status}`)
      assert(String(commerceMetrics.text).includes('ce_business_events_total'), 'commerce business metric missing')
      assert(/ce_business_events_total\{[^}]*domain="order"[^}]*outcome="accepted"/.test(String(commerceMetrics.text)),
        'order accepted business metric missing')
      const integrationMetrics = await http('GET', INTEGRATION, '/actuator/prometheus', { headers: { Accept: 'text/plain' } })
      assertEq(integrationMetrics.status, 200, `integration metrics ${integrationMetrics.status}`)
      assert(/ce_business_events_total\{[^}]*domain="fapiao"/.test(String(integrationMetrics.text)), 'fapiao business metric missing')
      assert(/ce_business_events_total\{[^}]*domain="spoke_oms_handoff"/.test(String(integrationMetrics.text)), 'spoke OMS handoff metric missing')
      const managementMetrics = await http('GET', MANAGEMENT, '/actuator/prometheus', { headers: { Accept: 'text/plain' } })
      assertEq(managementMetrics.status, 200, `management metrics ${managementMetrics.status}`)
      assert(/ce_business_events_total\{[^}]*domain="notification"/.test(String(managementMetrics.text)), 'notification business metric missing')
      assert(String(managementMetrics.text).includes('http_server_requests_seconds_bucket'), 'HTTP histogram missing')
      return 'order/spoke/fapiao/notification business metrics + HTTP histogram present'
    })

    await step('Platform readiness aggregate reflects real spokes/sync/modules/events/permissions', async () => {
      const readiness = await http('GET', ADMIN, '/admin/api/v1/platform/transformation-readiness', {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(readiness.status, 200, `readiness ${readiness.text.slice(0, 240)}`)
      const r = dataOf(readiness)
      assert(r.spokes && r.spokes.available === true, 'readiness spokes unavailable')
      assert(Array.isArray(r.spokes.readiness.data.spokes) && r.spokes.readiness.data.spokes.length === 7, 'readiness spoke rows missing')
      assert(r.sync && r.sync.available === true && r.sync.data.checkpoints.length >= 1, 'readiness sync checkpoints missing')
      const cpOcp = r.sync.data.checkpoints.find((c) => c.syncKey === 'ocp')
      assert(cpOcp && cpOcp.status === 'SUCCESS', 'readiness OCP checkpoint not success')
      assert(r.modules && r.modules.channelsExtended === true && r.modules.notification === true && r.modules.myaccess === true && r.modules.socialLogin === true,
        `readiness modules unexpected: ${JSON.stringify(r.modules)}`)
      assert(r.notificationStatus?.data?.readyForDelivery === true, 'readiness notification not ready')
      assert(r.myaccessStatus?.data?.readyForSync === true, 'readiness myaccess not ready')
      assert(r.socialLoginStatus?.data?.ready === true, 'readiness social login not ready')
      assert(r.events && Array.isArray(r.events.runtimes) && r.events.runtimes.length >= 5, 'readiness events runtime list missing')
      assert(Array.isArray(r.permissions.highRiskPermissions) && r.permissions.highRiskPermissions.includes('oc:payment:refund'), 'readiness permission catalog missing')
      const pending = await http('GET', ADMIN, '/admin/api/v1/pending-events/summary', { token: adminToken, headers: maisonHeaders })
      assertEq(pending.status, 200, 'pending-events summary')
      const metrics = await http('GET', ADMIN, '/admin/api/v1/monitoring/runtime-metrics', { token: adminToken, headers: authHeaders })
      assertEq(metrics.status, 200, 'runtime metrics status')
      return `spokes=7 checkpoints=${r.sync.data.checkpoints.length} runtimes=${r.events.runtimes.length}`
    })
  } finally {
    try { mock.kill('SIGTERM') } catch { /* ignore */ }
  }

  const passed = results.filter((r) => r.ok).length
  console.log(`\n[verify] ${passed}/${results.length} transformation checks PASSED`)
  if (failed > 0) {
    console.error(`[verify] ${failed} check(s) FAILED`)
    process.exit(1)
  }
}

main().catch((err) => {
  console.error('[verify] fatal:', err)
  process.exit(1)
})
