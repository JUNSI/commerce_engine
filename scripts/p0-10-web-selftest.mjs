import { chromium } from 'playwright'
import { mkdirSync } from 'fs'

const BASE = 'http://localhost:5173'
const OUT = '/Users/parker.chen/Documents/Deli/deep_commerce/snapshot/p0-10-selftest'
mkdirSync(OUT, { recursive: true })

const token = Buffer.from(JSON.stringify({
  sub: 'admin',
  roles: ['ADMIN', 'OPERATOR'],
  user_id: 1,
  iat: Date.now(),
  exp: Date.now() + 30 * 60 * 1000
})).toString('base64')

const browser = await chromium.launch({ headless: true })
const page = await browser.newPage({ viewport: { width: 1440, height: 900 } })

await page.evaluateOnNewDocument((tok) => {
  localStorage.setItem('access_token', tok)
  localStorage.setItem('user_roles', JSON.stringify(["ADMIN","OPERATOR"]))
  localStorage.setItem('user_id', '1')
  localStorage.setItem('last_activity', String(Date.now()))
}, token)

async function screenshot(name, waitMs = 3000) {
  await page.waitForTimeout(waitMs)
  await page.screenshot({ path: `${OUT}/${name}.png`, fullPage: false })
  console.log(`✓ ${name}`)
}

async function clickTab(label) {
  const tab = page.locator('button[role="tab"]').filter({ hasText: new RegExp(label, 'i') })
  if (await tab.isVisible().catch(() => false)) {
    await tab.click()
    await page.waitForTimeout(1500)
  }
}

console.log('=== P0-10 Web Self-Test: IC Integration Center ===')

// 1. 访问 IC 主页
await page.goto(`${BASE}/ic/oms`, { waitUntil: 'networkidle', timeout: 30000 })
await screenshot('01-ic-home')

// 2. 同步监控
await clickTab('同步')
await screenshot('02-ic-sync')

// 3. 接口契约
await clickTab('接口')
await screenshot('03-ic-interfaces')

// 4. 连接配置
await clickTab('配置')
await screenshot('04-ic-config')

// 5. 运行时指标
await clickTab('运行时')
await screenshot('05-ic-runtime')

// 6. 接入治理
await clickTab('治理')
await screenshot('06-ic-governance')

// 7. 待处理事件
await clickTab('待处理')
await screenshot('07-ic-pending-events')

// 8. 死信队列 (可能在 runtime 或 sync 下的子标签)
// 先回到 runtime 查看是否有 DLQ 子标签
await clickTab('运行时')
await page.waitForTimeout(1000)
const dlqTab = page.locator('button').filter({ hasText: /死信|DLQ/i })
if (await dlqTab.isVisible().catch(() => false)) {
  await dlqTab.click()
  await screenshot('08-ic-dlq')
} else {
  console.log('  DLQ tab not found in current view, skipping')
}

await browser.close()
console.log(`\nAll screenshots saved to ${OUT}/`)
