import { test, expect, type Page, type Route } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

async function fulfillResult(route: Route, data: unknown) {
  await route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ code: '200', message: 'success', data, traceId: 'sales-orders-test' }),
  })
}

async function installSalesOrders(page: Page) {
  let orders = [
    {
      id: 71,
      orderNo: 'ORD-DRAFT-71',
      status: 'DRAFT',
      riskDecision: 'PASS',
      paymentStatus: 'UNPAID',
      channel: 'web',
      storeCode: 'WEB-CARTIER',
      totalAmount: 128000,
      currency: 'CNY',
      createdAt: '2026-12-21T08:00:00Z',
    },
    {
      id: 72,
      orderNo: 'ORD-CONF-72',
      status: 'CONFIRMED',
      riskDecision: 'PASS',
      paymentStatus: 'UNPAID',
      channel: 'web',
      storeCode: 'WEB-CARTIER',
      totalAmount: 52000,
      currency: 'CNY',
      createdAt: '2026-12-20T08:00:00Z',
    },
    {
      id: 73,
      orderNo: 'ORD-DRAFT-73',
      status: 'DRAFT',
      riskDecision: 'PASS',
      paymentStatus: 'UNPAID',
      channel: 'mini_program',
      storeCode: 'MP-CARTIER',
      totalAmount: 88000,
      currency: 'CNY',
      createdAt: '2026-12-19T08:00:00Z',
    },
    {
      id: 74,
      orderNo: 'ORD-DONE-74',
      status: 'COMPLETED',
      riskDecision: 'PASS',
      paymentStatus: 'PAID',
      channel: 'web',
      storeCode: 'WEB-CARTIER',
      totalAmount: 66000,
      currency: 'CNY',
      createdAt: '2026-12-18T08:00:00Z',
    },
    {
      id: 75,
      orderNo: 'ORD-PAID-75',
      status: 'PAID',
      riskDecision: 'PASS',
      paymentStatus: 'PAID',
      channel: 'web',
      storeCode: 'WEB-CARTIER',
      totalAmount: 77000,
      currency: 'CNY',
      createdAt: '2026-12-17T08:00:00Z',
      readOnly: false,
      channelGroup: 'DTC',
    },
    {
      id: 76,
      orderNo: 'ORD-TMALL-76',
      status: 'SHIPPED',
      riskDecision: 'PASS',
      paymentStatus: 'PAID',
      channel: 'tmall',
      sourceSystem: 'TMALL_BQHUB',
      storeCode: 'TMALL-FLAGSHIP',
      totalAmount: 99000,
      currency: 'CNY',
      createdAt: '2026-12-16T08:00:00Z',
      readOnly: true,
      channelGroup: 'MARKETPLACE',
    },
    {
      id: 77,
      orderNo: 'ORD-LEGACY-PAID-77',
      status: 'DRAFT',
      riskDecision: 'PASS',
      paymentStatus: 'PAID',
      channel: 'web',
      storeCode: 'WEB-CARTIER',
      totalAmount: 77000,
      currency: 'CNY',
      createdAt: '2026-12-15T08:00:00Z',
      readOnly: false,
      channelGroup: 'DTC',
    },
  ]
  const orderPage = (url: string) => {
    const parsed = new URL(url)
    const status = parsed.searchParams.get('status')
    const search = parsed.searchParams.get('search')?.toLowerCase() || ''
    const filtered = orders.filter((o) => (!status || o.status === status)
      && (!search || o.orderNo.toLowerCase().includes(search)))
    return { data: filtered, total: filtered.length, page: 0, size: 5, hasNext: false }
  }
  await page.route(/\/admin\/api\/v1\/orders(?:\?.*)?$/, async (route) => {
    if (route.request().method() !== 'GET') return route.fallback()
    await fulfillResult(route, orderPage(route.request().url()))
  })
  await page.route(/\/admin\/api\/v1\/orders\/71\/confirm$/, async (route) => {
    orders = orders.map((o) => o.id === 71 ? { ...o, status: 'CONFIRMED' } : o)
    await fulfillResult(route, { ...orders[0], status: 'CONFIRMED' })
  })
  await page.route(/\/admin\/api\/v1\/orders\/batch-confirm$/, async (route) => {
    const ids = (route.request().postDataJSON() as number[]).map(Number)
    orders = orders.map((o) => ids.includes(o.id) && o.status === 'DRAFT' && o.riskDecision === 'PASS'
      && o.paymentStatus !== 'PAID' && !o.readOnly
      ? { ...o, status: 'CONFIRMED' }
      : o)
    await fulfillResult(route, orders.filter((o) => ids.includes(o.id)))
  })
  await page.route(/\/admin\/api\/v1\/orders\/batch-cancel$/, async (route) => {
    const body = route.request().postDataJSON() as { ids: number[]; reason?: string }
    const ids = (body.ids || []).map(Number)
    const cancellable = ['DRAFT', 'PENDING_PAYMENT', 'CONFIRMED', 'RISK_REVIEW']
    orders = orders.map((o) => ids.includes(o.id) && cancellable.includes(o.status)
      && o.paymentStatus !== 'PAID' && !o.readOnly
      ? { ...o, status: 'CANCELLED' }
      : o)
    await fulfillResult(route, orders.filter((o) => ids.includes(o.id)))
  })
  await page.route(/\/api\/v1\/quotes\/price-book$/, async (route) => {
    await fulfillResult(route, [])
  })
  await page.route(/\/api\/v1\/orders\/ORD-DRAFT-71$/, async (route) => {
    await fulfillResult(route, {
      orderId: 71,
      orderNo: 'ORD-DRAFT-71',
      status: 'DRAFT',
      totalAmount: 128000,
      currency: 'CNY',
      riskDecision: 'PASS',
      items: [{ sku: 'RING-001', quantity: 1, unitPrice: 128000, lineTotal: 128000, currency: 'CNY' }],
    })
  })
}

test.describe('Sales Workspace orders and drafts', () => {
  test('sales tab stays focused on order creation and draft management lives in the orders sidebar page', async ({ page }) => {
    await installMockPlatform(page)
    await installSalesOrders(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/commerce')

    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Sales Workspace')
    await expect(page.getByRole('tab')).toHaveCount(0)
    await expect(page.locator('#continuity')).toHaveCount(0)
    await expect(page.getByTestId('continuity-panel')).toHaveCount(0)
    await expect(page.getByRole('heading', { name: 'Recent Orders' })).toHaveCount(0)
    await expect(page.locator('tr', { hasText: 'ORD-DRAFT-71' })).toHaveCount(0)

    await page.getByTestId('side-nav').getByRole('link', { name: 'Order Management' }).click()
    await expect(page).toHaveURL(/\/commerce\?tab=orders$/)
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Order Management')
    await expect(page.getByRole('tab')).toHaveCount(0)
    const ordersTabRow = page.locator('tr', { hasText: 'ORD-DRAFT-71' })
    await expect(ordersTabRow).toBeVisible()
    await ordersTabRow.getByRole('button', { name: 'Confirm Order' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toContainText('Confirm order ORD-DRAFT-71?')
    await dialog.getByRole('button', { name: 'Confirm' }).click()
    await expect(page.locator('tr', { hasText: 'ORD-DRAFT-71' })).toContainText('Confirmed')
  })

  test('legacy order and payment routes redirect into the unified trade page tabs', async ({ page }) => {
    await installMockPlatform(page)
    await installSalesOrders(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })

    await page.goto('/oc/orders?search=ORD-DRAFT-71&status=DRAFT')
    await expect(page).toHaveURL(/\/commerce\?tab=orders&search=ORD-DRAFT-71&status=DRAFT/)
    await expect(page.getByRole('heading', { name: 'Order Management', level: 1 })).toBeVisible()
    await expect(page.locator('tbody tr', { hasText: 'ORD-DRAFT-71' })).toBeVisible()

    await page.goto('/oc/orders?tab=payments')
    await expect(page).toHaveURL(/\/commerce\?tab=payments$/)
    await expect(page.getByRole('heading', { name: 'Payment Management', level: 1 })).toBeVisible()

    await page.goto('/oc/aftersales?tab=returns')
    await expect(page).toHaveURL(/\/commerce\?tab=aftersales&sub=returns/)
    await expect(page.getByRole('heading', { name: 'Returns & Refunds', level: 1 })).toBeVisible()
    await expect(page.getByRole('tab')).toHaveCount(0)
  })
  test('new order button directly starts a fresh order and clears local in-progress keys', async ({ page }) => {
    await installMockPlatform(page)
    await installSalesOrders(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/commerce')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Sales Workspace')
    const newOrder = page.locator('#sales-new-order')
    await expect(newOrder).toBeVisible()
    await expect(newOrder).toHaveText('New order')

    await page.evaluate(() => {
      localStorage.setItem('ce:sales:state:maison-cartier', JSON.stringify({ masterId: 42, orderNo: 'ORD-OLD-1' }))
      localStorage.setItem('ce:sales:lines:maison-cartier', JSON.stringify({ line1: { selected: true, qty: 1 } }))
      localStorage.setItem('ce:sales:last-order:maison-cartier', 'ORD-OLD-1')
    })
    await newOrder.click()
    await expect(page.getByText('Started a new order.')).toBeVisible()
    const stored = await page.evaluate(() => ({
      state: localStorage.getItem('ce:sales:state:maison-cartier'),
      lines: localStorage.getItem('ce:sales:lines:maison-cartier'),
      lastOrder: localStorage.getItem('ce:sales:last-order:maison-cartier'),
    }))
    expect(stored.state || '').not.toContain('ORD-OLD-1')
    expect(stored.lines || '').not.toContain('line1')
    expect(stored.lastOrder).toBeNull()
  })

  test('paid orders and marketplace-synced Tmall orders stay read-only with no confirm/cancel actions', async ({ page }) => {
    await installMockPlatform(page)
    await installSalesOrders(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/commerce?tab=orders')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Order Management')

    // Paid order (even legacy DRAFT + PAID data) never exposes confirm/cancel actions.
    for (const orderNo of ['ORD-PAID-75', 'ORD-LEGACY-PAID-77']) {
      const row = page.locator('tr', { hasText: orderNo })
      await expect(row).toBeVisible()
      await expect(row.getByRole('button', { name: 'Confirm Order' })).toHaveCount(0)
      await expect(row.getByRole('button', { name: 'Cancel Order' })).toHaveCount(0)
      await expect(row.getByRole('button', { name: `Details ${orderNo}` })).toBeVisible()
      await expect(row.getByRole('checkbox')).toBeDisabled()
    }

    // DTC mini-program order is native to Commerce Engine and shows its channel.
    const miniProgramRow = page.locator('tr', { hasText: 'ORD-DRAFT-73' })
    await expect(miniProgramRow).toContainText('WeChat Mini Program')
    await expect(miniProgramRow.getByRole('button', { name: 'Confirm Order' })).toBeVisible()

    // Tmall belongs to an external marketplace system: synced read-only for display only.
    const tmallRow = page.locator('tr', { hasText: 'ORD-TMALL-76' })
    await expect(tmallRow).toContainText('Tmall (synced)')
    await expect(tmallRow).toContainText('Synced · Read-only')
    await expect(tmallRow.getByRole('button', { name: 'Confirm Order' })).toHaveCount(0)
    await expect(tmallRow.getByRole('button', { name: 'Cancel Order' })).toHaveCount(0)
    await expect(tmallRow.getByRole('button', { name: 'Details ORD-TMALL-76' })).toBeVisible()
    await expect(tmallRow.getByRole('checkbox')).toBeDisabled()
  })

  test('order list supports bulk confirm and bulk cancel with actionable-row selection', async ({ page }) => {
    await installMockPlatform(page)
    await installSalesOrders(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/oc/orders')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Order Management')

    const toolbar = page.getByTestId('orders-bulk-toolbar')
    const batchConfirm = page.getByTestId('orders-batch-confirm')
    const batchCancel = page.getByTestId('orders-batch-cancel')
    await expect(toolbar).toBeVisible()
    await expect(toolbar).toContainText('Select orders to run bulk actions')
    await expect(batchConfirm).toBeDisabled()
    await expect(batchCancel).toBeDisabled()
    await expect(page.getByRole('checkbox', { name: 'Select order ORD-DONE-74' })).toBeDisabled()

    await page.getByRole('checkbox', { name: 'Select order ORD-DRAFT-71' }).check()
    await page.getByRole('checkbox', { name: 'Select order ORD-DRAFT-73' }).check()
    await expect(toolbar).toContainText('2 selected')
    await expect(batchConfirm).toBeEnabled()
    await expect(batchConfirm).toContainText('(2)')
    await batchConfirm.click()
    let dialog = page.getByRole('dialog')
    await expect(dialog).toContainText('Confirm 2 orders?')
    await dialog.getByRole('button', { name: 'Batch confirm' }).click()
    await expect(page.locator('tr', { hasText: 'ORD-DRAFT-71' })).toContainText('Confirmed')
    await expect(page.locator('tr', { hasText: 'ORD-DRAFT-73' })).toContainText('Confirmed')
    await expect(toolbar).toContainText('Select orders to run bulk actions')

    await page.getByRole('checkbox', { name: 'Select order ORD-CONF-72' }).check()
    await page.getByRole('checkbox', { name: 'Select order ORD-DRAFT-71' }).check()
    await expect(batchCancel).toContainText('(2)')
    await batchCancel.click()
    dialog = page.getByRole('dialog')
    await expect(dialog).toContainText('Cancel 2 orders?')
    await dialog.getByRole('button', { name: 'Batch cancel' }).click()
    await expect(page.locator('tr', { hasText: 'ORD-CONF-72' })).toContainText('Cancelled')
    await expect(page.locator('tr', { hasText: 'ORD-DRAFT-71' })).toContainText('Cancelled')
    await expect(toolbar).toContainText('Select orders to run bulk actions')
  })
})
