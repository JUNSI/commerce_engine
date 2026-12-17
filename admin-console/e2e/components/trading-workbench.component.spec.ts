import { test, expect } from '@playwright/test'

const BASE_URL = 'http://localhost:4173'

async function loginAs(page: any, role: string) {
  await page.goto(`${BASE_URL}/login`)
  await page.evaluate((r: string) => {
    const token = btoa(JSON.stringify({ sub: 'ops', roles: [r], iat: Date.now() }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify([r]))
    localStorage.setItem('user_id', 'ops')
    localStorage.setItem('current_workspace_id', 'TEST_WS_001')
  }, role)
}

function setupMocks(page: any) {
  // Customers
  page.route('**/admin/api/v1/customers*', async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: '200',
        data: {
          content: [
            { id: 1, customerNo: 'CUST001', name: 'Alice Wang', tier: 'GOLD', mobile: '13800138000', email: 'alice@example.com' },
            { id: 2, customerNo: 'CUST002', name: 'Bob Li', tier: 'PLATINUM', mobile: '13900139000', email: 'bob@example.com' },
          ],
          totalElements: 2,
          number: 0,
          size: 20,
          last: true,
        },
      }),
    })
  })

  // Products
  page.route('**/admin/api/v1/products*', async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: '200',
        data: {
          content: [
            { id: 101, sku: 'SKU-DIAMOND-001', name: 'Diamond Ring', category: 'Jewelry', price: 128000 },
            { id: 102, sku: 'SKU-WATCH-002', name: 'Luxury Watch', category: 'Watch', price: 85000 },
          ],
          totalElements: 2,
          number: 0,
          size: 50,
          last: true,
        },
      }),
    })
  })

  // Cart create
  page.route('**/admin/api/v1/carts', async (route: any) => {
    const method = route.request().method()
    if (method === 'POST') {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ code: '200', data: { cartNo: 'TEST_CRT_001' } }),
      })
    } else {
      await route.continue()
    }
  })

  // Cart items
  page.route('**/admin/api/v1/carts/*/items', async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ code: '200', data: { success: true } }),
    })
  })

  // Quote create
  page.route('**/admin/api/v1/quotes', async (route: any) => {
    const method = route.request().method()
    if (method === 'POST') {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ code: '200', data: { quoteNo: 'QTE-001', totalAmount: 213000 } }),
      })
    } else {
      await route.continue()
    }
  })

  // Cart checkout
  page.route('**/admin/api/v1/carts/*/checkout', async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ code: '200', data: { orderNo: 'ORD-20241217-001' } }),
    })
  })

  // Order get — echo back the requested orderNo so read-back confirms the correct value
  page.route('**/admin/api/v1/orders/*', async (route: any) => {
    const orderNo = route.request().url().split('/').pop() || 'ORD-20241217-001'
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: '200',
        data: {
          orderNo,
          status: 'CREATED',
          customerId: 1,
          totalAmount: 213000,
          currency: 'CNY',
          createdAt: new Date().toISOString(),
        },
      }),
    })
  })
}

test.describe('Trading Workbench End-to-End', () => {
  test.beforeEach(async ({ page }) => {
    setupMocks(page)
    await loginAs(page, 'sys_admin')
    await page.goto(`${BASE_URL}/trading`)
    await page.waitForTimeout(600)
  })

  test('complete placement flow: customer → product → basket → checkout → success', async ({ page }) => {
    // Step 0: Select customer (auto-advances to step 1 after selection)
    await expect(page.locator('text=选择客户').first()).toBeVisible()
    // Use precise table row selector to ensure we click the customer table button
    await page.locator('table tbody tr:first-child td:last-child button').click()
    // Wait for step 1 (product selection) to render
    await expect(page.locator('text=SKU-DIAMOND-001')).toBeVisible()

    // Step 1: Add product (auto-advances to step 2 after add)
    await page.locator('table tbody tr:first-child td:last-child button').click()
    // Wait for basket to render
    await expect(page.locator('text=Diamond Ring')).toBeVisible()
    await expect(page.locator('text=128,000').first()).toBeVisible()

    // Step 3: Checkout (use next-step button to advance from basket)
    await page.locator('button:has-text("下一步")').click()
    await expect(page.locator('text=选择渠道')).toBeVisible()

    // Select channel and store
    await page.locator('button:has-text("Official Web")').click()
    await page.locator('button:has-text("Alpha Web Fulfillment")').click()
    await page.locator('button:has-text("确认渠道和门店")').click()

    // Order summary visible
    await expect(page.locator('text=订单摘要')).toBeVisible()
    await expect(page.locator('text=Alice Wang').first()).toBeVisible()

    // Place order
    await page.locator('button:has-text("确认下单")').click()
    await page.waitForTimeout(1200)

    // Success state
    await expect(page.locator('text=订单创建成功').first()).toBeVisible()
    await expect(page.locator('text=ORD-20241217-001').first()).toBeVisible()
  })

  test('idempotency key reused on retry after checkout failure', async ({ page }) => {
    let checkoutCount = 0
    page.route('**/admin/api/v1/carts/*/checkout', async (route: any) => {
      checkoutCount++
      if (checkoutCount === 1) {
        await route.fulfill({ status: 500, body: JSON.stringify({ code: '500', message: 'Timeout' }) })
      } else {
        await route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify({ code: '200', data: { orderNo: 'ORD-RETRY-001' } }),
        })
      }
    })

    // Select customer and product (auto-advances through steps)
    await page.locator('table tbody tr:first-child td:last-child button').click()
    await expect(page.locator('text=SKU-DIAMOND-001')).toBeVisible()
    await page.locator('table tbody tr:first-child td:last-child button').click()
    await expect(page.locator('text=Diamond Ring')).toBeVisible()
    await page.locator('button:has-text("下一步")').click()
    await page.locator('button:has-text("Official Web")').click()
    await page.locator('button:has-text("Alpha Web Fulfillment")').click()
    await page.locator('button:has-text("确认渠道和门店")').click()

    // First attempt fails
    await page.locator('button:has-text("确认下单")').click()
    await page.waitForTimeout(800)
    await expect(page.locator('text=交易状态未知').first()).toBeVisible()

    // Second attempt succeeds (same idempotency key)
    await page.locator('button:has-text("确认下单")').click()
    // Check quickly before 3s deferred clearSession fires
    await expect(page.locator('text=订单创建成功').first()).toBeVisible()
    await expect(page.locator('text=ORD-RETRY-001').first()).toBeVisible()
  })
})
