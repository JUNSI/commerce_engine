import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(__dirname, '..')
const nginx = fs.readFileSync(path.join(root, 'nginx.conf'), 'utf8')
const vite = fs.readFileSync(path.join(root, 'vite.config.ts'), 'utf8')

const failures = []
const require = (condition, message) => { if (!condition) failures.push(message) }

require(!/192\.168\.\d+\.\d+/.test(nginx), 'nginx.conf must not hardcode legacy host IPs')
require(/location\s+\/admin\/api\/\s*\{[\s\S]*?proxy_pass\s+http:\/\/admin_bff_upstream;/.test(nginx),
  'nginx.conf: /admin/api/ must proxy to admin_bff_upstream (admin-bff-service:8104)')
require(/server\s+admin-bff-service:8104;/.test(nginx), 'nginx.conf: missing admin-bff-service upstream')
require(/server\s+management-runtime:8080;/.test(nginx), 'nginx.conf: missing management-runtime upstream')
require(/server\s+commerce-runtime:8080;/.test(nginx), 'nginx.conf: missing commerce-runtime upstream')
require(/server\s+payment-runtime:8080;/.test(nginx), 'nginx.conf: missing payment-runtime upstream')
require(/server\s+integration-runtime:8080;/.test(nginx), 'nginx.conf: missing integration-runtime upstream')

const expected = {
  '/api/v1/workspaces': 'management_runtime_upstream',
  '/api/v1/config': 'management_runtime_upstream',
  '/api/v1/policy-decisions': 'management_runtime_upstream',
  '/api/v1/policy-releases': 'management_runtime_upstream',
  '/api/v1/feature-flags': 'management_runtime_upstream',
  '/api/v1/identity': 'management_runtime_upstream',
  '/api/v1/consent': 'management_runtime_upstream',
  '/api/v1/notifications': 'management_runtime_upstream',
  '/api/v1/carts': 'commerce_runtime_upstream',
  '/api/v1/quotes': 'commerce_runtime_upstream',
  '/api/v1/price-book': 'commerce_runtime_upstream',
  '/api/v1/orders': 'commerce_runtime_upstream',
  '/api/v1/reference': 'commerce_runtime_upstream',
  '/api/v1/continuity': 'commerce_runtime_upstream',
  '/api/v1/traces': 'commerce_runtime_upstream',
  '/api/v1/returns': 'commerce_runtime_upstream',
  '/api/v1/customization': 'commerce_runtime_upstream',
  '/api/v1/inventory/reservations': 'commerce_runtime_upstream',
  '/api/v1/payment-intents': 'payment_runtime_upstream',
  '/api/v1/payments': 'payment_runtime_upstream',
  '/api/v1/refunds': 'payment_runtime_upstream',
  '/api/v1/reconciliation': 'payment_runtime_upstream',
  '/api/v1/integrations': 'integration_runtime_upstream',
  '/api/v1/inventory': 'integration_runtime_upstream',
}

for (const [prefix, upstream] of Object.entries(expected)) {
  const escaped = prefix.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  const re = new RegExp(`location\\s+\\^~\\s+${escaped}\\s*\\{[^}]*proxy_pass\\s+http://${upstream};`, 's')
  require(re.test(nginx), `nginx.conf: missing proxy rule ${prefix} -> ${upstream}`)
  require(vite.includes(`'${prefix}'`), `vite.config.ts: missing dev proxy for ${prefix}`)
}

require(/location\s+\/api\/\s*\{[\s\S]*?return\s+404;/.test(nginx),
  'nginx.conf: unknown /api/ paths must return 404 instead of SPA index.html')

if (failures.length) {
  console.error(`proxy config check failed (${failures.length}):`)
  failures.forEach((f) => console.error(` - ${f}`))
  process.exit(1)
}
console.log(`proxy config OK (${Object.keys(expected).length} API prefixes + admin BFF)`)
