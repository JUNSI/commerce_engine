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
const forbiddenUrls = []
page.on('response', (res) => { if (res.status() === 403) forbiddenUrls.push(res.url()) })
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

const navLink = (name) =>
  page.locator('nav[aria-label="导航"]').getByRole('link', { name, exact: true })

const openNavSection = async (name) => {
  const trigger = page.locator('nav[aria-label="导航"] button', { hasText: name }).first()
  if (await trigger.count()) {
    const expanded = await trigger.getAttribute('aria-expanded')
    if (expanded !== 'true') await trigger.click()
  }
}

const selectReferenceOption = async (id, query, optionText) => {
  await page.locator(`#${id}`).click()
  const search = page.locator(`#${id}-search`)
  await search.waitFor({ timeout: 10000 })
  await search.fill(query)
  const option = page.getByRole('option').filter({ hasText: optionText }).first()
  await option.waitFor({ timeout: 10000 })
  await option.click()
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
  await page.getByText('生效配置').first().waitFor({ timeout: 10000 })
  await page.getByText('payment.allowed_methods').first().waitFor({ timeout: 10000 })
  await page.getByText(/订单创建|Order Creation/).first().waitFor({ timeout: 10000 })
})

await step('policy simulator real evaluate + draft create + self-approval blocked', async () => {
  await page.goto(`${base}/policy`)
  await page.getByRole('heading', { name: /政策模拟/ }).first().waitFor({ timeout: 10000 })
  await page.locator('#policy-tier').selectOption('gold')
  await page.locator('#policy-sku').fill('RING-001')
  await page.locator('#policy-price').fill('30000')
  await page.getByRole('button', { name: '模拟计算' }).click()
  await page.getByText(/符合资格|会员折扣|标准定价|政策版本/).first().waitFor({ timeout: 10000 })
  const resultText = await page.locator('text=政策版本').first().isVisible().catch(() => false)
  await page.getByRole('tab', { name: '草稿编辑' }).click()
  await page.getByRole('button', { name: '高级 JSON 编辑' }).click()
  const textarea = page.locator('#policy-content')
  const current = await textarea.inputValue()
  await textarea.fill(current.replace('"maxAmount": 100000', '"maxAmount": 200000'))
  await page.getByRole('button', { name: '创建草稿' }).click()
  const createdNotice = page.getByText(/已创建草稿/).first()
  await createdNotice.waitFor({ timeout: 10000 })
  const releaseMatch = (await createdNotice.innerText()).match(/REL[A-Z0-9]+/)
  if (!releaseMatch) throw new Error('created draft release number missing in notice')
  const releaseNo = releaseMatch[0]
  await page.getByRole('tab', { name: '版本与发布' }).click()
  const draftRow = page.locator('tbody tr', { hasText: releaseNo }).first()
  await draftRow.waitFor({ timeout: 10000 })
  // Drafts must be validated before independent approval is available.
  await draftRow.getByRole('button', { name: '校验' }).click()
  const validatedRow = page.locator('tbody tr', { hasText: releaseNo }).first()
  await validatedRow.getByText(/已校验|VALIDATED/).first().waitFor({ timeout: 10000 })
  const approveBtn = validatedRow.getByRole('button', { name: '审批' })
  if (!(await approveBtn.isDisabled())) throw new Error('creator should not be able to approve own policy draft')
  const approveReason = (await approveBtn.getAttribute('title')) || ''
  if (!/职责分离|创建人/.test(approveReason)) throw new Error('self-approval disabled reason not localized: ' + approveReason)
  log('policy result visible hint:', resultText)
})

await step('integration landscape real data + OMS switch', async () => {
  await page.goto(`${base}/ic/landscape`)
  await page.getByText('OMS-Baison').first().waitFor({ timeout: 10000 })
  if (await page.getByTestId('connector-block').getByRole('button', { name: '切换', exact: true }).count()) {
    throw new Error('monitoring page (runtime & governance) exposed an OMS switch action')
  }
  await openNavSection('集成')
  await navLink('OMS适配器').click()
  const omsCard = (name) =>
    page.locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name, exact: true }) })
      .first()
  // OMS-Baozun is bound to another Maison in the synthetic seed; cross-Maison switch must not be offered.
  const otherOmsCard = omsCard('OMS-Baozun')
  await otherOmsCard.waitFor({ timeout: 10000 })
  if (await otherOmsCard.getByRole('button', { name: '切换', exact: true }).count()) {
    throw new Error('cross-Maison/unauthorized OMS connector exposed a switch action')
  }
  // Normalize binding to primary so the switch loop is idempotent across interrupted runs.
  const primaryCard = omsCard('OMS-Baison')
  await primaryCard.waitFor({ timeout: 10000 })
  if (await primaryCard.getByRole('button', { name: '切换', exact: true }).count()) {
    await primaryCard.getByRole('button', { name: '切换', exact: true }).click()
    const normalizeDialog = page.getByRole('dialog')
    await normalizeDialog.waitFor({ timeout: 5000 })
    await normalizeDialog.locator('#oms-switch-ack').check()
    await normalizeDialog.locator('#oms-switch-reason').fill('normalize binding to primary')
    await normalizeDialog.getByRole('button', { name: '切换', exact: true }).click()
    await page.getByText(/OMS 已切换为 OMS-Baison/).waitFor({ timeout: 15000 })
  }
  const effectivePanel = page.getByTestId('adapter-inventory-panel')
  await effectivePanel.getByRole('heading', { name: '对接 API 清单', level: 2 }).waitFor({ timeout: 10000 })
  await effectivePanel.getByText('实时可售查询').first().waitFor({ timeout: 10000 })
  const effectiveText = await effectivePanel.innerText()
  if (!/基于当前生效 OMS：OMS-Baison/.test(effectiveText) || !/实时可售查询/.test(effectiveText) || !/OMS 推送/.test(effectiveText)) {
    throw new Error('interface inventory missing effective context or grouped interfaces: ' + effectiveText.replace(/\n+/g, ' | ').slice(0, 400))
  }
  if ((await page.locator('[data-testid="connector-block"][aria-current="true"]').count()) !== 1) {
    throw new Error('current effective OMS card is not highlighted exactly once')
  }
  const devCenterHref = await effectivePanel
    .locator('[data-testid="adapter-interface-availability"] a')
    .first()
    .getAttribute('href')
  if (!devCenterHref || !devCenterHref.startsWith('/devportal/apis?query=')) {
    throw new Error('adapter interface row is not linked to Developer Center: ' + devCenterHref)
  }
  // The non-production availability query tool was retired from the console.
  if (await page.locator('#availability-sku').count()) throw new Error('retired availability query tool still rendered')
  // OMS adapter cards are fused into the OMS binding submenu with a locked type view.
  const firstOmsCard = page.locator('[data-testid="connector-block"]').first()
  await firstOmsCard.waitFor({ timeout: 10000 })
  if (await page.locator('#adapter-type-filter').count()) throw new Error('merged OMS view should lock the type filter')
  // Expanded connector metadata exposes interface configuration sourced from Integration Runtime.
  const omsExpandToggle = firstOmsCard.locator('button[aria-expanded]').first()
  if ((await omsExpandToggle.getAttribute('aria-expanded')) !== 'true') await omsExpandToggle.click()
  const omsCardText = await firstOmsCard.innerText()
  if (!/接口端点/.test(omsCardText) || !/sim:\/\//.test(omsCardText)) {
    throw new Error('OMS adapter card did not expose interface endpoint configuration: ' + omsCardText.replace(/\n+/g, ' | '))
  }
  // Declarative connector configuration: the local stack enables apply, so validate → apply works end to end.
  if (!(await page.getByRole('button', { name: '新建适配器' }).count())) throw new Error('new connector action missing while config apply flag is on')
  if (!(await page.locator('[data-testid="connector-block"]').first().getByRole('button', { name: '配置', exact: true }).count())) throw new Error('card-level configure action missing')
  await page.locator('[data-testid="connector-block"]').first().getByRole('button', { name: '查看详情' }).click()
  await page.getByRole('dialog').getByRole('button', { name: '配置', exact: true }).click()
  const configEditor = page.getByRole('dialog').filter({ hasText: '声明式适配器配置' })
  await configEditor.waitFor({ timeout: 10000 })
  const configEndpoint = await configEditor.getByLabel('端点').inputValue()
  if (!/^(https?:\/\/|sim:\/\/)/.test(configEndpoint)) throw new Error('connector config endpoint not prefilled: ' + configEndpoint)
  await configEditor.getByRole('button', { name: '校验', exact: true }).click()
  await configEditor.getByText(/校验通过/).waitFor({ timeout: 15000 })
  const applyConfigBtn = configEditor.getByRole('button', { name: '应用', exact: true })
  if (await applyConfigBtn.isDisabled()) throw new Error('apply should be enabled when config apply flag is on')
  await applyConfigBtn.click()
  await page.getByRole('dialog').filter({ hasText: '应用适配器配置' }).getByRole('button', { name: '确认应用', exact: true }).click()
  await page.getByText('适配器配置已应用并写入审计').waitFor({ timeout: 15000 })
  const switchTo = async (name, reason) => {
    const card = omsCard(name)
    await card.waitFor({ timeout: 10000 })
    await card.getByRole('button', { name: '切换', exact: true }).click()
    const dialog = page.getByRole('dialog')
    await dialog.waitFor({ timeout: 5000 })
    await dialog.locator('#oms-switch-ack').check()
    await dialog.locator('#oms-switch-reason').fill(reason)
    await dialog.getByRole('button', { name: '切换', exact: true }).click()
    await page.getByText(new RegExp('OMS 已切换为 ' + name)).waitFor({ timeout: 15000 })
  }
  await switchTo('OMS-Baison Canary', 'Local H2 smoke switch to canary')
  await page.getByText('OMS-Baison Canary').first().waitFor({ timeout: 10000 })
  const omsHistoryToggle = page.getByRole('button', { name: /OMS 切换历史/ })
  if ((await omsHistoryToggle.getAttribute('aria-expanded')) !== 'true') await omsHistoryToggle.click()
  await page.getByText('Local H2 smoke switch to canary').first().waitFor({ timeout: 10000 })
  await switchTo('OMS-Baison', 'Local H2 smoke switch back to primary')
  await openNavSection('运维监控')
  await navLink('运行与治理').click()
  await page.getByRole('button', { name: '最近动态' }).click()
  await page.getByText('作用域操作时间线').waitFor({ timeout: 10000 })
  await page.getByText(/Local H2 smoke switch back to primary/).first().waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: '探测全部实时适配器' }).click()
  await page.getByText(/探测完成/).first().waitFor({ timeout: 15000 })
  const probeText = await page.getByText(/探测完成/).first().innerText()
  if (!/0 个健康/.test(probeText) || !/模拟跳过/.test(probeText)) throw new Error('simulated probes were not honestly skipped: ' + probeText)
  await openNavSection('集成')
  await navLink('支付适配器').click()
  await page.getByText('Alipay (Payment Runtime)').first().waitFor({ timeout: 10000 })
  if (await page.locator('#adapter-type-filter').count()) throw new Error('per-type adapter submenu should lock the type filter')
  const paymentPanel = page.getByTestId('adapter-inventory-panel')
  await paymentPanel.getByRole('heading', { name: '对接 API 清单', level: 2 }).waitFor({ timeout: 10000 })
  await paymentPanel.getByText('PSP 回调通知').first().waitFor({ timeout: 10000 })
  const paymentText = await paymentPanel.innerText()
  if (!/基于当前生效 支付：.*Alipay \(Payment Runtime\)/.test(paymentText) || !/PSP 回调通知/.test(paymentText)) {
    throw new Error('payment adapter page missing effective context or interface inventory: ' + paymentText.replace(/\n+/g, ' | ').slice(0, 400))
  }
  if ((await page.locator('[data-testid="connector-block"][aria-current="true"]').count()) < 1) {
    throw new Error('payment effective adapter cards are not highlighted')
  }
})

await step('operations monitoring detail pages + back navigation', async () => {
  await page.locator('#workspace-switcher').selectOption('group-richemont')
  await page.waitForFunction(() => localStorage.getItem('current_workspace_id') === 'group-richemont', null, { timeout: 10000 })
  await page.goto(`${base}/dc/services`)
  await page.getByRole('heading', { name: '业务服务', level: 1 }).waitFor({ timeout: 10000 })
  await page.getByText('Commerce Runtime').first().waitFor({ timeout: 15000 })
  await page.locator('a[href="/dc/services/commerce-runtime"]').first().click()
  await page.getByRole('heading', { name: 'Commerce Runtime', level: 1 }).waitFor({ timeout: 10000 })
  await page.getByRole('heading', { name: '资源', level: 2 }).waitFor({ timeout: 10000 })
  await page.getByRole('heading', { name: '流量与错误', level: 2 }).waitFor({ timeout: 10000 })
  await page.getByRole('heading', { name: '数据库连接池', level: 2 }).waitFor({ timeout: 10000 })
  await page.getByRole('heading', { name: '消息积压与失败', level: 2 }).waitFor({ timeout: 10000 })
  await page.getByRole('heading', { name: '业务量与失败情况', level: 2 }).waitFor({ timeout: 20000 })
  await page.getByRole('button', { name: '返回列表' }).click()
  await page.getByRole('heading', { name: '业务服务', level: 1 }).waitFor({ timeout: 10000 })
  await page.goto(`${base}/ic/landscape?tab=runtime`)
  await page.locator('[data-testid="connector-block"] a[href^="/ic/connectors/"]').first().waitFor({ timeout: 15000 })
  await page.locator('[data-testid="connector-block"] a[href^="/ic/connectors/"]').first().click()
  await page.getByRole('heading', { name: '实时探测历史', level: 2 }).waitFor({ timeout: 10000 })
  await page.getByRole('heading', { name: '适配器操作历史', level: 2 }).waitFor({ timeout: 10000 })
  await page.getByRole('heading', { name: /宿主 Runtime/ }).waitFor({ timeout: 15000 })
  await page.getByRole('button', { name: '返回运行与治理' }).click()
  await page.getByRole('heading', { name: '运行与治理', level: 1 }).waitFor({ timeout: 10000 })
  await page.locator('#workspace-switcher').selectOption('maison-cartier')
  await page.waitForFunction(() => localStorage.getItem('current_workspace_id') === 'maison-cartier', null, { timeout: 10000 })
  await page.getByText('交易管理').first().waitFor({ timeout: 10000 })
  await openNavSection('交易管理')
  await navLink('发票查询').click()
  await page.getByRole('heading', { name: '发票查询', level: 1 }).waitFor({ timeout: 10000 })
  await page.getByText(/平台仅保留只读查询/).first().waitFor({ timeout: 10000 })
  await page.getByText('查询发票').first().waitFor({ timeout: 10000 })
})

let orderNo = ''
await step('sales basket partial checkout -> quote -> order -> payment unknown -> query -> continuity pending', async () => {
  await page.goto(`${base}/commerce`)
  await page.getByText('客户、门店与购物篮').waitFor({ timeout: 10000 })
  await selectReferenceOption('sales-customer', 'SYN-CUST-VIC-1001', 'SYN-CUST-VIC-1001')
  await page.locator('#sales-channel').selectOption('web')
  await selectReferenceOption('sales-store', 'STORE-WEB-001', 'STORE-WEB-001')
  await page.locator('#sales-create-basket').click()
  const basketId = await page.getByTestId('basket-id').innerText({ timeout: 10000 })
  if (!/^CRT/.test(basketId.trim())) throw new Error('basket id missing: ' + basketId)
  await selectReferenceOption('sales-sku', 'BAG-001', 'BAG-001')
  await page.locator('#sales-qty').fill('2')
  await page.locator('#sales-line-services').fill('GIFT_WRAP')
  await page.locator('#sales-add-line').click()
  await page.getByTestId('basket-line-').first().waitFor({ timeout: 10000 }).catch(() => {})
  await page.locator('tr', { hasText: 'BAG-001' }).first().waitFor({ timeout: 10000 })
  await selectReferenceOption('sales-sku', 'NECK-001', 'NECK-001')
  await page.locator('#sales-qty').fill('1')
  await page.locator('#sales-line-services').fill('')
  await page.locator('#sales-add-line').click()
  await page.locator('tr', { hasText: 'NECK-001' }).first().waitFor({ timeout: 10000 })
  const ringRow = page.locator('tr', { hasText: 'BAG-001' }).first()
  await ringRow.getByRole('checkbox').check()
  await ringRow.locator('[data-testid^="checkout-qty-"]').fill('1')
  await page.getByTestId('split-checkout-button').click()
  const checkoutId = await page.getByTestId('checkout-id').innerText({ timeout: 10000 })
  if (!/^CRT/.test(checkoutId.trim()) || checkoutId.trim() === basketId.trim()) throw new Error('checkout id missing: ' + checkoutId)
  await page.getByTestId('line-links-table').waitFor({ timeout: 10000 })
  const linkText = await page.getByTestId('line-links-table').innerText()
  if (!/LINE|LI[A-Z0-9]+/.test(linkText)) throw new Error('line lineage missing: ' + linkText)
  await page.getByRole('button', { name: '生成报价' }).click()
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
  const restoredCustomerText = await page.getByTestId('basket-context-summary').innerText()
  if (!restoredCustomerText.includes('SYN-CUST-VIC-1001')) throw new Error('customer selection not retained: ' + restoredCustomerText)
  await page.getByRole('button', { name: '创建支付意图' }).click()
  await page.getByText(/PINT-/).first().waitFor({ timeout: 10000 })
  const intentBox = page.getByTestId('intent-result')
  await page.getByRole('button', { name: '模拟未知' }).click()
  await intentBox.getByText('结果未知', { exact: true }).waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: '按原引用查询：成功' }).click()
  await intentBox.getByText('支付成功', { exact: true }).waitFor({ timeout: 10000 })
  await page.locator('#continuity-failure').selectOption('OUT_OF_STOCK')
  await page.getByRole('button', { name: '评估连续性决策' }).click()
  const contBox = page.getByTestId('continuity-result')
  await contBox.waitFor({ timeout: 10000 })
  const contText = await contBox.innerText()
  if (!/明确拒绝/.test(contText)) throw new Error('continuity decision not localized: ' + contText)
  await page.locator('#continuity-failure').selectOption('TIMEOUT')
  await page.getByRole('button', { name: '评估连续性决策' }).click()
  await contBox.getByText(/技术超时/).first().waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: '创建待确认申请' }).click()
  const pendingNotice = page.getByTestId('pending-created-notice')
  await pendingNotice.waitFor({ timeout: 10000 })
  const pendingMatch = (await pendingNotice.innerText()).match(/PND-[A-Z0-9]+/)
  if (!pendingMatch) throw new Error('pending request number missing in notice')
  const pendingNo = pendingMatch[0]
  await page.locator('#sales-new-order').click()
  const newOrderDialog = page.getByRole('dialog')
  await newOrderDialog.waitFor({ timeout: 5000 })
  await newOrderDialog.getByRole('button', { name: '确认' }).click()
  await page.getByTestId('order-result').waitFor({ state: 'detached', timeout: 10000 })
  await page.getByText(/已开始新建订单/).first().waitFor({ timeout: 10000 })
  const storedAfterNewOrder = await page.evaluate(() => localStorage.getItem('ce:sales:state:maison-cartier') || '')
  if (storedAfterNewOrder.includes(orderNo)) throw new Error('new order did not clear saved order state: ' + storedAfterNewOrder)
  const customerAfterNewOrder = await page.locator('#sales-customer').innerText()
  if (!customerAfterNewOrder.includes('SYN-CUST-VIC-1001')) throw new Error('new order did not retain customer context: ' + customerAfterNewOrder)

  await page.goto(`${base}/commerce?tab=continuity`)
  await page.getByRole('heading', { name: '待确认申请', level: 1 }).waitFor({ timeout: 10000 })
  const pendingRow = page.locator('tbody tr', { hasText: pendingNo }).first()
  await pendingRow.waitFor({ timeout: 10000 })
  await pendingRow.getByRole('button', { name: '标记已恢复' }).click()
  const confirmDialog = page.getByRole('dialog')
  await confirmDialog.waitFor({ timeout: 5000 })
  await confirmDialog.getByRole('button', { name: '标记已恢复' }).click()
  await page.getByText(/待确认申请已标记为恢复/).first().waitFor({ timeout: 10000 })
})

await step('trace real query by original order and technical details expand', async () => {
  await page.goto(`${base}/trace?reference=${orderNo}`)
  await page.getByText('订单已基于报价创建').first().waitFor({ timeout: 10000 })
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
  await page.getByRole('heading', { name: '生效配置' }).waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: '切换语言' }).click()
  await page.getByRole('heading', { name: 'Effective configuration' }).waitFor({ timeout: 10000 })
  await page.getByRole('button', { name: 'Switch language' }).click()
  await page.getByRole('heading', { name: '生效配置' }).waitFor({ timeout: 10000 })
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

await step('system administration real pages and dependency states', async () => {
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.goto(`${base}/dashboard`)
  await page.locator('#workspace-switcher').selectOption('group-richemont')
  await page.waitForFunction(() => localStorage.getItem('current_workspace_id') === 'group-richemont', null, { timeout: 10000 })
  await page.reload()
  await page.locator('#workspace-switcher').waitFor({ timeout: 10000 })
  await page.waitForFunction(() => localStorage.getItem('current_workspace_id') === 'group-richemont', null, { timeout: 10000 })
  await page.getByText('系统管理').first().waitFor({ timeout: 10000 })
  await page.goto(`${base}/sc/services`)
  await page.getByRole('heading', { name: '服务目录', level: 1 }).waitFor({ timeout: 10000 })
  await page.getByText(/共 \d+ 个/).first().waitFor({ timeout: 15000 })
  await page.locator('[data-testid="service-block"]').first().waitFor({ timeout: 15000 })
  const serviceSearch = page.locator('input[type="search"]').first()
  await serviceSearch.fill('order')
  await page.getByText('订单服务').first().waitFor({ timeout: 15000 })
  await page.goto(`${base}/sc/configmgmt`)
  await page.getByText('security.require_mfa').first().waitFor({ timeout: 10000 })
  await page.goto(`${base}/sc/permissions`)
  await page.getByText('sys_admin').first().waitFor({ timeout: 10000 })
  await page.getByTestId('effective-access-panel').waitFor({ timeout: 10000 })
  const effectivePanelText = await page.getByTestId('effective-access-panel').innerText()
  if (!/MFA 已验证/.test(effectivePanelText) || !/项有效权限/.test(effectivePanelText)) throw new Error('effective access panel missing MFA/effective summary: ' + effectivePanelText.slice(0, 200))
  await page.goto(`${base}/dc/readiness`)
  await page.getByRole('heading', { name: '改造验收', level: 1 }).waitFor({ timeout: 10000 })
  await page.getByRole('heading', { name: '外部接入就绪与遥测', level: 2 }).waitFor({ timeout: 15000 })
  await page.getByRole('heading', { name: '外部同步检查点', level: 2 }).waitFor({ timeout: 15000 })
  const readinessText = await page.locator('main').innerText()
  if (!/oms/.test(readinessText) || !/当前有效权限与 Step-up/.test(readinessText)) {
    throw new Error('platform readiness page did not render spoke/effective sections')
  }
  await page.goto(`${base}/sc/audit`)
  await page.getByRole('heading', { level: 1 }).waitFor({ timeout: 10000 })
  await page.goto(`${base}/sc/approvals`)
  await page.getByRole('heading', { level: 1 }).waitFor({ timeout: 10000 })
  const approvalText = await page.locator('main').innerText()
  if (/审批工单[\s\S]*\b0\b/.test(approvalText) && /暂无|empty/i.test(approvalText)) {
    throw new Error('approval service outage was rendered as a fake empty approval list')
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

if (forbiddenUrls.length) {
  log('403 URLS:', JSON.stringify([...new Set(forbiddenUrls)]))
}
if (consoleErrors.length) {
  log('CONSOLE ERRORS:', JSON.stringify(consoleErrors.slice(0, 10)))
} else {
  log('NO CONSOLE ERRORS')
}
await browser.close()
log('ALL UI FLOW CHECKS PASSED')
