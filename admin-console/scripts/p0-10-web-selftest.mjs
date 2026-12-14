import { chromium } from 'playwright'
import { mkdirSync, readdirSync, unlinkSync } from 'fs'
import { join } from 'path'

const BASE = 'http://localhost:5173'
const OUT = '/Users/parker.chen/Documents/Deli/deep_commerce/snapshot/p0-10-selftest'
mkdirSync(OUT, { recursive: true })

// Clean up old screenshots
for (const f of readdirSync(OUT)) {
  if (f.endsWith('.png')) unlinkSync(join(OUT, f))
}

const browser = await chromium.launch({ headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 900 } })
const page = await context.newPage()

async function injectAuth() {
  await page.goto(`${BASE}/login`, { waitUntil: 'networkidle', timeout: 30000 })
  await page.evaluate(() => {
    const payload = {
      sub: 'admin',
      roles: ['sys_admin', 'integrator'],
      iat: Date.now(),
      exp: Date.now() + 30 * 60 * 1000
    }
    const token = btoa(JSON.stringify(payload))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify(['sys_admin', 'integrator']))
    localStorage.setItem('user_id', 'admin')
    localStorage.setItem('last_activity', String(Date.now()))
  })
}

async function gotoPath(path) {
  await page.goto(`${BASE}${path}`, { waitUntil: 'networkidle', timeout: 30000 })
  await page.waitForTimeout(2000)
  const url = page.url()
  if (url.includes('/login')) {
    console.log(`  ⚠️ Redirected to login at ${path}, re-injecting...`)
    await injectAuth()
    await page.goto(`${BASE}${path}`, { waitUntil: 'networkidle', timeout: 30000 })
    await page.waitForTimeout(2000)
  }
}

async function hardReload(path) {
  await page.goto(`${BASE}${path}`, { waitUntil: 'networkidle', timeout: 30000 })
  await page.evaluate(() => { location.reload(true) })
  await page.waitForTimeout(2500)
}

async function screenshot(name, waitMs = 3000) {
  await page.waitForTimeout(waitMs)
  const path = `${OUT}/${name}.png`
  await page.screenshot({ path, fullPage: false })
  console.log(`  ✓ ${name}.png`)
}

async function clickTab(labelRegex) {
  const tab = page.locator('button').filter({ hasText: labelRegex })
  const count = await tab.count()
  if (count > 0) {
    const visible = await tab.first().isVisible().catch(() => false)
    if (visible) {
      await tab.first().click()
      await page.waitForTimeout(1500)
      return true
    }
  }
  return false
}

console.log('=== P0-10 Web Self-Test: IC Integration Center ===\n')

await injectAuth()

// ═══════════════════════════════════════════════════
// IC OMS 主页 - 6个主Tab + Runtime/Governance子Tab
// ═══════════════════════════════════════════════════
console.log('[1/16] /ic/oms - Sync Monitor')
await gotoPath('/ic/oms')
await screenshot('01-ic-oms-sync')

console.log('[2/16] /ic/oms - Interface Contracts')
await clickTab(/Interface Contracts/)
await screenshot('02-ic-oms-interfaces')

console.log('[3/16] /ic/oms - Connection Config')
await clickTab(/Connection Config/)
await screenshot('03-ic-oms-config')

console.log('[4/16] /ic/oms - Runtime > Call Logs')
await clickTab(/Runtime/)
await screenshot('04-ic-oms-runtime-logs')

console.log('[5/16] /ic/oms - Runtime > Queue Monitor')
await clickTab(/Queue Monitor/)
await screenshot('05-ic-oms-runtime-queues')

console.log('[6/16] /ic/oms - Runtime > Dead Letter Queue')
await clickTab(/Dead Letter/)
await screenshot('06-ic-oms-runtime-dlq')

console.log('[7/16] /ic/oms - Governance > Switch History')
await clickTab(/Governance/)
await screenshot('07-ic-oms-governance-history')

console.log('[8/16] /ic/oms - Governance > Reconcile')
await clickTab(/Reconcile/)
await screenshot('08-ic-oms-governance-reconcile')

console.log('[9/16] /ic/oms - Pending Events')
await clickTab(/Pending/)
await hardReload('/ic/oms')
await clickTab(/Pending/)
await screenshot('09-ic-oms-pending-events')

// ═══════════════════════════════════════════════════
// 接入治理总页 + 各类型适配器
// ═══════════════════════════════════════════════════
console.log('[10/16] /ic/adapters - Adapter Governance')
await gotoPath('/ic/adapters')
await screenshot('10-ic-adapters-governance')

const adapters = [
  { path: '/ic/adapters/pay', name: '11-ic-adapters-pay', label: 'Pay' },
  { path: '/ic/adapters/logi', name: '12-ic-adapters-logi', label: 'Logistics' },
  { path: '/ic/adapters/sap', name: '13-ic-adapters-sap', label: 'SAP' },
  { path: '/ic/adapters/channel', name: '14-ic-adapters-channel', label: 'Channel' },
  { path: '/ic/adapters/capability', name: '15-ic-adapters-capability', label: 'Capability' },
  { path: '/ic/adapters/crm', name: '16-ic-adapters-crm', label: 'CRM' },
]

for (const a of adapters) {
  console.log(`[${a.name.split('-')[0]}/16] ${a.path} - ${a.label}`)
  await gotoPath(a.path)
  await screenshot(a.name)
}

await browser.close()
console.log(`\n=== All ${16} screenshots saved to ${OUT}/ ===`)
