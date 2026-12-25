#!/usr/bin/env node
// Local DR backup/restore drill helper for D-07 (uses file-backed H2 management DB).
const ADMIN = process.env.CE_DR_ADMIN_URL || 'http://127.0.0.1:8204'
const MANAGEMENT = process.env.CE_DR_MANAGEMENT_URL || 'http://127.0.0.1:8213'
const COMMERCE = process.env.CE_DR_COMMERCE_URL || 'http://127.0.0.1:8210'
const PAYMENT = process.env.CE_DR_PAYMENT_URL || 'http://127.0.0.1:8211'
const INTEGRATION = process.env.CE_DR_INTEGRATION_URL || 'http://127.0.0.1:8212'
const mode = process.argv[2]

async function http(method, base, path, options = {}) {
  const headers = { Accept: 'application/json', ...(options.headers || {}) }
  if (options.token) headers.Authorization = `Bearer ${options.token}`
  let body
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(options.body)
  }
  const res = await fetch(base + path, { method, headers, body })
  const text = await res.text()
  let json = null
  try { json = text ? JSON.parse(text) : null } catch { /* ignore */ }
  return { status: res.status, json, text }
}
const dataOf = (r) => r.json && Object.prototype.hasOwnProperty.call(r.json, 'data') ? r.json.data : r.json
function assert(cond, msg) { if (!cond) throw new Error(msg) }
async function login() {
  const res = await http('POST', ADMIN, '/admin/api/v1/auth/login', {
    body: { username: 'admin', password: process.env.CE_ADMIN_DEV_PASSWORD || 'local-dev' },
  })
  const token = dataOf(res)?.token
  assert(token, `admin login failed: ${res.status} ${res.text.slice(0, 200)}`)
  return token
}
const headers = { 'X-CE-Tenant-Id': 'maison-a', 'X-CE-Maison-Id': 'maison-a', 'X-CE-Market-Id': 'cn', 'X-CE-Workspace-Id': 'maison-cartier', 'X-CE-Workspace-Type': 'maison' }

async function seed() {
  const token = await login()
  const flag = await http('POST', MANAGEMENT, '/api/v1/feature-flags', {
    token, headers,
    body: { flagKey: 'ce.dr.drill', enabled: true, rolloutPercentage: 100, maisonId: 'maison-a', channel: 'web' },
  })
  assert(flag.status === 200, `seed feature flag failed: ${flag.status} ${flag.text.slice(0, 200)}`)
  const consent = await http('POST', MANAGEMENT, '/api/v1/consent/records', {
    token, headers,
    body: { subject: 'DR-SUBJECT-1', channel: 'email', recipient: 'drill@example.invalid',
      purpose: 'NOTIFICATION', status: 'GRANTED', policyVersion: 'dr-v1', evidence: 'DR drill seed' },
  })
  assert(consent.status === 200, `seed consent failed: ${consent.status} ${consent.text.slice(0, 200)}`)
  console.log('[dr] seed ok: consent + feature flag written to file-backed H2 management DB')
}

async function verify() {
  const token = await login()
  const flag = await http('GET', MANAGEMENT, '/api/v1/feature-flags/evaluate?flagKey=ce.dr.drill&channel=web&userId=dr-user', {
    token, headers,
  })
  assert(flag.status === 200 && dataOf(flag).enabled === true, `restored feature flag missing: ${flag.status} ${flag.text.slice(0, 200)}`)
  const consent = await http('GET', MANAGEMENT, '/api/v1/consent/records?recipient=drill%40example.invalid', { token, headers })
  const rows = dataOf(consent) || []
  assert(consent.status === 200 && rows.some((r) => r.subject === 'DR-SUBJECT-1' && r.status === 'GRANTED'),
    `restored consent missing: ${consent.status} ${consent.text.slice(0, 200)}`)
  const health = {}
  for (const [name, base] of [['commerce', COMMERCE], ['payment', PAYMENT], ['integration', INTEGRATION], ['management', MANAGEMENT]]) {
    const h = await http('GET', base, '/actuator/health')
    assert(h.status === 200, `${name} health failed after restore: ${h.status}`)
    health[name] = dataOf(h)?.status || h.json?.status || 'UP'
  }
  console.log(JSON.stringify({
    status: 'PASS', verifiedAt: new Date().toISOString(),
    restored: { featureFlagEnabled: true, consentSubject: 'DR-SUBJECT-1', consentStatus: 'GRANTED' },
    runtimes: health,
    rpoNote: 'backup taken after clean shutdown; restore from copied H2 files',
    rtoSeconds: Number(process.env.CE_DR_RTO_SECONDS || 0),
  }))
}

if (mode === 'seed') await seed()
else if (mode === 'verify') await verify()
else { console.error('Usage: node scripts/dr-drill-local.mjs seed|verify'); process.exit(2) }
