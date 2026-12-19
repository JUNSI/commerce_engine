import { chromium } from '@playwright/test'

const base = 'http://127.0.0.1:5173'
const chromePath = process.env.CHROME_PATH || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
const browser = await chromium.launch({
  headless: true,
  executablePath: chromePath,
})
const context = await browser.newContext({ locale: 'zh-CN', viewport: { width: 1440, height: 900 } })
const page = await context.newPage()
const consoleErrors = []
page.on('console', (msg) => { if (msg.type() === 'error') consoleErrors.push(msg.text()) })
page.on('pageerror', (err) => consoleErrors.push(String(err)))
page.on('dialog', (d) => d.accept())

const log = (...args) => console.log('[ui]', ...args)
const step = async (name, fn) => {
  try {
    await fn()
    log('PASS', name)
  } catch (err) {
    log('FAIL', name, err?.message || err)
    throw err
  }
}

await step('login and workspace switch to maison', async () => {
  await page.goto(`${base}/login`)
  await page.locator('input').nth(0).fill('admin')
  await page.locator('input').nth(1).fill('local-dev')
  await page.locator('button[type="submit"]').click()
  await page.waitForURL(/dashboard/, { timeout: 15000 })
  await page.locator('#workspace-switcher').selectOption('maison-cartier')
  await page.getByText('业务政策').first().waitFor({ timeout: 10000 })
  const tokenInfo = await page.evaluate(() => {
    const p = JSON.parse(atob(localStorage.getItem('access_token').split('.')[1].replace(/-/g, '+').replace(/_/g, '/')))
    return { tenant: p.tenant, ws: localStorage.getItem('current_workspace_id'), wsClaim: p.workspaceId }
  })
  if (tokenInfo.tenant !== 'maison-a' || tokenInfo.ws !== 'maison-cartier') throw new Error('workspace session not server-backed: ' + JSON.stringify(tokenInfo))
})

await step('workspace capability matrix and effective config', async () => {
  await page.goto(`${base}/workspace`)
  await page.getByText('生效配置').waitFor({ timeout: 10000 })
  await page.getByText('payment.allowed_methods').first().waitFor({ timeout: 10000 })
  await page.getByText('Order Creation').first().waitFor({ timeout: 10000 })
})

await step('policy simulator real evaluate + draft create + self-approval blocked', async () => {
  await page.goto(`${base}/policy`)
  await page.getByText('政策版本生命周期').waitFor({ timeout: 10000 })
  await page.locator('#policy-tier').selectOption('gold')
  await page.locator('#policy-price').fill('30000')
  await page.getByRole('button', { name: '模拟计算' }).click()
  await page.getByText(/会员折扣|政策|标准定价/).first().waitFor({ timeout: 10000 })
  const resultText = await page.locator('text=政策版本').first().isVisible().catch(() => false)
  await page.getByRole('button', { name: '高级 JSON 编辑' }).click()
  const textarea = page.locator('#policy-content')
  const current = await textarea.inputValue()
  await textarea.fill(current.replace('"maxAmount": 100000', '"maxAmount": 200000'))
  await page.getByRole('button', { name: '创建草稿' }).click()
  await page.getByText(/已创建草稿/).waitFor({ timeout: 10000 })
  const draftRow = page.locator('tbody tr').filter({ hasText: /草稿|DRAFT/ }).first()
  await draftRow.getByRole('button', { name: '审批' }).click()
  await page.getByText(/Separation of duties|自批|审批.*拒绝|分离/).first().waitFor({ timeout: 10000 }).catch(async () => {
    // backend message is English: Separation of duties violation
    await page.getByText('Separation of duties violation: policy creator cannot approve their own release').waitFor({ timeout: 10000 })
  })
  log('policy result visible hint:', resultText)
})

await step('integration landscape real data + availability timeout + OMS switch', async () => {
  await page.goto(`${base}/ic/landscape`)
  await page.getByText('OMS-Baison').first().waitFor({ timeout: 10000 })
  await page.locator('#availability-simulate').selectOption('timeout')
  await page.getByRole('button', { name: '查询可售' }).click()
  const avail = page.getByTestId('availability-result')
  await avail.waitFor({ timeout: 10000 })
  const availText = await avail.innerText()
  if (!/TIMEOUT/.test(availText) && !/技术超时/.test(availText)) throw new Error('availability not typed timeout: ' + availText)
  if (!/模拟来源/.test(availText)) throw new Error('simulated source not labeled: ' + availText)
  const targetCard = page.locator('div.cursor-pointer').filter({ has: page.getByRole('button', { name: '切换' }) }).first()
  const targetName = (await targetCard.locator('h3').innerText()).trim()
  await targetCard.getByRole('button', { name: '切换' }).click()
  const dialog = page.getByRole('dialog')
  await dialog.waitFor({ timeout: 5000 })
  await dialog.getByRole('button', { name: '切换' }).click()
  await page.getByText(new RegExp(`OMS 已切换为 ${targetName}`)).waitFor({ timeout: 10000 })
})

let orderNo = ''
await step('sales basket partial checkout -> quote -> order -> payment unknown -> query -> continuity pending', async () => {
  await page.goto(`${base}/commerce`)
  await page.getByText('客户、门店与购物篮').waitFor({ timeout: 10000 })
  await page.locator('#sales-customer').selectOption('SYN-CUST-VIC-1001')
  await page.locator('#sales-channel').selectOption('web')
  await page.locator('#sales-store').selectOption('STORE-WEB-001')
  await page.locator('#sales-create-basket').click()
  const basketId = await page.getByTestId('basket-id').innerText({ timeout: 10000 })
  if (!/^CRT/.test(basketId.trim())) throw new Error('basket id missing: ' + basketId)
  await page.locator('#sales-sku').selectOption('BAG-001')
  await page.locator('#sales-qty').fill('2')
  await page.locator('#sales-line-services').fill('GIFT_WRAP')
  await page.locator('#sales-add-line').click()
  await page.getByTestId('basket-line-').first().waitFor({ timeout: 10000 }).catch(() => {})
  await page.locator('tr', { hasText: 'BAG-001' }).first().waitFor({ timeout: 10000 })
  await page.locator('#sales-sku').selectOption('NECK-001')
  await page.locator('#sales-qty').fill('1')
  await page.locator('#sales-line-services').fill('')
  await page.locator('#sales-add-line').click()
  await page.locator('tr', { hasText: 'NECK-001' }).first().waitFor({ timeout: 10000 })
  const ringRow = page.locator('tr', { hasText: 'BAG-001' }).first()
  await ringRow.locator('input[type="number"]').fill('1')
  await page.getByTestId('split-checkout-button').click()
  const checkoutId = await page.getByTestId('checkout-id').innerText({ timeout: 10000 })
  if (!/^CRT/.test(checkoutId.trim()) || checkoutId.trim() === basketId.trim()) throw new Error('checkout id missing: ' + checkoutId)
  await page.getByTestId('line-links-table').waitFor({ timeout: 10000 })
  const linkText = await page.getByTestId('line-links-table').innerText()
  if (!/LINE|LI[A-Z0-9]+/.test(linkText)) throw new Error('line lineage missing: ' + linkText)
  await page.getByRole('button', { name: '生成可信报价' }).click()
  const quoteBox = page.getByTestId('quote-result')
  await quoteBox.waitFor({ timeout: 10000 })
  const quoteText = await quoteBox.innerText()
  if (!/QTE-/.test(quoteText)) throw new Error('quote number missing: ' + quoteText)
  if (!quoteText.includes(basketId.trim()) || !quoteText.includes(checkoutId.trim())) throw new Error('quote missing real basket/checkout ids: ' + quoteText)
  await quoteBox.getByRole('button', { name: '创建订单' }).click()
  const orderBox = page.getByTestId('order-result')
  await orderBox.waitFor({ timeout: 10000 })
  const orderText = await orderBox.innerText()
  const m = orderText.match(/ORD-[A-Z0-9]+/)
  if (!m) throw new Error('order number missing: ' + orderText)
  orderNo = m[0]
  if (!orderText.includes(basketId.trim()) || !orderText.includes(checkoutId.trim())) throw new Error('order missing real refs: ' + orderText)
  const orderNoBeforeReload = orderNo
  await page.reload()
  await page.getByText('已恢复上次购物篮与订单进度').first().waitFor({ timeout: 10000 })
  await page.getByTestId('order-result').waitFor({ timeout: 10000 })
  const restoredOrderText = await page.getByTestId('order-result').innerText()
  if (!restoredOrderText.includes(orderNoBeforeReload)) throw new Error('order not restored after reload: ' + restoredOrderText)
  const restoredBasketId = await page.getByTestId('basket-id').innerText()
  if (restoredBasketId.trim() !== basketId.trim()) throw new Error('basket input not retained after reload')
  if (await page.locator('#sales-customer').inputValue() !== 'SYN-CUST-VIC-1001') throw new Error('customer selection not retained')
  await page.getByRole('button', { name: '创建支付意图' }).click()
  await page.getByText(/PINT-/).first().waitFor({ timeout: 10000 })
  const intentBox = page.getByTestId('intent-result')
  await page.getByRole('button', { name: '模拟未知' }).click()
  await intentBox.getByText('结果未知', { exact: true }).waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: '按原引用查询' }).click()
  await intentBox.getByText('支付成功', { exact: true }).waitFor({ timeout: 10000 })
  await page.locator('#continuity-failure').selectOption('OUT_OF_STOCK')
  await page.getByRole('button', { name: '评估连续性决策' }).click()
  const contBox = page.getByTestId('continuity-result')
  await contBox.waitFor({ timeout: 10000 })
  const contText = await contBox.innerText()
  if (!/明确拒绝/.test(contText)) throw new Error('continuity decision not localized: ' + contText)
  await page.locator('#continuity-failure').selectOption('TIMEOUT')
  await page.getByRole('button', { name: '创建待确认申请' }).click()
  await page.getByText(/PND-/).first().waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: '标记已恢复' }).first().click()
  await page.waitForTimeout(700)
})

await step('trace real query by original order and technical details expand', async () => {
  await page.goto(`${base}/trace?reference=${orderNo}`)
  await page.getByText('订单已基于可信报价创建').first().waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: '展开技术详情' }).click()
  await page.getByRole('heading', { name: '技术详情' }).waitFor({ timeout: 10000 })
  await page.getByText('支付意图已创建并绑定报价').waitFor({ timeout: 10000 })
})

await step('403 permission error does not log out', async () => {
  await page.route('**/api/v1/integrations/landscape', async (route) => {
    await route.fulfill({ status: 403, contentType: 'application/json', body: JSON.stringify({ code: 'FORBIDDEN', message: 'Permission denied' }) })
  })
  await page.goto(`${base}/ic/landscape`)
  await page.getByText(/当前账号或租户无权|Permission denied/).first().waitFor({ timeout: 10000 })
  const stillLoggedIn = await page.evaluate(() => ({ token: !!localStorage.getItem('access_token'), path: location.pathname }))
  if (!stillLoggedIn.token || stillLoggedIn.path === '/login') throw new Error('403 caused logout: ' + JSON.stringify(stillLoggedIn))
  await page.unroute('**/api/v1/integrations/landscape')
})

await step('language switch EN and zh keys render', async () => {
  await page.goto(`${base}/workspace`)
  await page.getByText('生效配置').waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: '切换语言' }).click()
  await page.getByText('Effective configuration').waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: 'Switch language' }).click()
  await page.getByText('生效配置').waitFor({ timeout: 10000 })
})

await step('responsive viewports render two-space navigation', async () => {
  for (const width of [1440, 1366, 1280, 1024]) {
    await page.setViewportSize({ width, height: 900 })
    await page.goto(`${base}/workspace`)
    await page.locator('#workspace-switcher').waitFor({ timeout: 10000 })
    await page.getByText('业务政策').first().waitFor({ timeout: 10000 })
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
    if (overflow > 4) throw new Error(`horizontal overflow ${overflow}px at ${width}`)
  }
})

await step('logout', async () => {
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.goto(`${base}/commerce`)
  await page.getByTestId('user-menu-button').click()
  await page.getByRole('menuitem', { name: '退出登录' }).click()
  await page.waitForURL(/login/, { timeout: 10000 })
  const token = await page.evaluate(() => localStorage.getItem('access_token'))
  if (token) throw new Error('token not cleared on logout')
})

if (consoleErrors.length) {
  log('CONSOLE ERRORS:', JSON.stringify(consoleErrors.slice(0, 10)))
} else {
  log('NO CONSOLE ERRORS')
}
await browser.close()
log('ALL UI FLOW CHECKS PASSED')
