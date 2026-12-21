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
      paymentStatus: 'PAID',
      channel: 'web',
      storeCode: 'WEB-CARTIER',
      totalAmount: 52000,
      currency: 'CNY',
      createdAt: '2026-12-20T08:00:00Z',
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
  test('lists orders/drafts, loads an order back into the workspace, and confirms a draft', async ({ page }) => {
    await installMockPlatform(page)
    await installSalesOrders(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/commerce')

    await expect(page.getByRole('heading', { name: 'Orders & Drafts' })).toBeVisible()
    const draftRow = page.locator('tr', { hasText: 'ORD-DRAFT-71' })
    await expect(draftRow).toBeVisible()
    await expect(draftRow).toContainText('Draft')
    await expect(page.locator('tr', { hasText: 'ORD-CONF-72' })).toContainText('Confirmed')

    await draftRow.getByRole('button', { name: 'Load into workspace' }).click()
    await expect(page.getByTestId('order-result')).toContainText('ORD-DRAFT-71')
    await expect(page.getByText('Order ORD-DRAFT-71 loaded into the workspace.')).toBeVisible()

    await draftRow.getByRole('button', { name: 'Confirm draft' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toContainText('Confirm draft order ORD-DRAFT-71?')
    await dialog.getByRole('button', { name: 'Confirm' }).click()
    await expect(page.getByText('Order ORD-DRAFT-71 confirmed.')).toBeVisible()
    await expect(page.locator('tr', { hasText: 'ORD-DRAFT-71' })).toContainText('Confirmed')
    await expect(page.getByTestId('order-result')).toContainText('Confirmed')
  })
})
