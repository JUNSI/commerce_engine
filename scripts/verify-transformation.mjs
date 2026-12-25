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
      for (const key of ['oms', 'crm', 'ocp', 'carrier', 'marketplace2']) {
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
      assert(logged.json.requests.some((r) => r.body && r.body.customization && r.body.customization.engraving === 'A&B'),
        'mock OMS did not receive customization attribute')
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
      return `items=${r1.itemsSynced} cursor=${r1.cursor}`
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

    let dtcOrderNo = null
    let dtcPaymentIntent = null
    await step('DTC unified ingress basket->checkout->quote->order->payment intent + failure gates', async () => {
      const custHeaders = scopeHeaders()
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
        token: adminToken, headers: { 'X-CE-Tenant-Id': 'maison-a', 'X-CE-Maison-Id': 'maison-a', 'X-CE-Market-Id': 'cn', 'X-CE-Selling-Entity-Id': 'SE-CARTIER-CN', 'X-CE-Session-Id': 'mini-session-1', 'Idempotency-Key': `dtc-mini-${runId}` },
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
        body: { quoteNo: q2.quoteNo, currency: 'CNY', customerId: 'SYN-CUST-VIC-1001', cartId: b2.cartNo, checkoutCartId: co2.cartNo },
      })
      assertEq(order.status, 201, `dtc order ${order.text.slice(0, 240)}`)
      const o = dataOf(order)
      dtcOrderNo = o.orderNo
      assert(o.orderNo && o.quoteNo === q2.quoteNo && o.status === 'DRAFT', `bad DTC order: ${JSON.stringify(o)}`)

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
        token: adminToken, headers: { ...scopeHeaders(), 'Idempotency-Key': `cancel-basket-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [{ sku: 'NECK-001', quantity: 2 }] },
      })
      const cb = dataOf(basket2)
      const cco = dataOf(await http('POST', COMMERCE, `/api/v1/dtc/web/baskets/${cb.cartNo}/checkout`, {
        token: adminToken, headers: { ...scopeHeaders(), 'Idempotency-Key': `cancel-co-${runId}` }, body: {},
      }))
      const cq = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/quotes', {
        token: adminToken, headers: { ...scopeHeaders(), 'Idempotency-Key': `cancel-quote-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', currency: 'CNY', cartId: cb.cartNo, checkoutCartId: cco.cartNo, storeCode: 'STORE-WEB-001' },
      }))
      const cancelOrder = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/orders', {
        token: adminToken, headers: { ...scopeHeaders(), 'Idempotency-Key': `cancel-order-${runId}` },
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
        token: adminToken, headers: { ...scopeHeaders(), 'Idempotency-Key': `exp-basket-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', storeCode: 'STORE-WEB-001', currency: 'CNY', items: [{ sku: 'NECK-001', quantity: 1 }] },
      }))
      const eco = dataOf(await http('POST', COMMERCE, `/api/v1/dtc/web/baskets/${eb.cartNo}/checkout`, {
        token: adminToken, headers: { ...scopeHeaders(), 'Idempotency-Key': `exp-co-${runId}` }, body: {},
      }))
      const eq = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/quotes', {
        token: adminToken, headers: { ...scopeHeaders(), 'Idempotency-Key': `exp-quote-${runId}` },
        body: { customerId: 'SYN-CUST-VIC-1001', currency: 'CNY', cartId: eb.cartNo, checkoutCartId: eco.cartNo, storeCode: 'STORE-WEB-001' },
      }))
      const expOrder = dataOf(await http('POST', COMMERCE, '/api/v1/dtc/web/orders', {
        token: adminToken, headers: { ...scopeHeaders(), 'Idempotency-Key': `exp-order-${runId}` },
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
      return `sent=${n.notificationNo} retried=${dataOf(failed).notificationNo} template=${templateCode}`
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
      return `recipient=${recipient}`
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
      return `scim/webhook/revocation ok (admin=${after.status}, commerce=${commerceAfter.status})`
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
      return `subject=${c.subject} binding=${socialCustomer}=>UNBOUND`
    })

    await step('Platform readiness aggregate reflects real spokes/sync/modules/events/permissions', async () => {
      const readiness = await http('GET', ADMIN, '/admin/api/v1/platform/transformation-readiness', {
        token: adminToken, headers: maisonHeaders,
      })
      assertEq(readiness.status, 200, `readiness ${readiness.text.slice(0, 240)}`)
      const r = dataOf(readiness)
      assert(r.spokes && r.spokes.available === true, 'readiness spokes unavailable')
      assert(Array.isArray(r.spokes.readiness.data.spokes) && r.spokes.readiness.data.spokes.length === 6, 'readiness spoke rows missing')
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
      return `spokes=6 checkpoints=${r.sync.data.checkpoints.length} runtimes=${r.events.runtimes.length}`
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
