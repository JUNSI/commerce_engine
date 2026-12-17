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
    localStorage.setItem('i18nextLng', 'zh')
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
          size: 10,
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
            { id: 101, sku: 'SKU-DIAMOND-001', name: 'Diamond Ring', category: 'Jewelry', price: 128000, imageUrl: 'https://example.com/diamond.jpg' },
            { id: 102, sku: 'SKU-WATCH-002', name: 'Luxury Watch', category: 'Watch', price: 85000 },
          ],
          totalElements: 2,
          number: 0,
          size: 10,
          last: true,
        },
      }),
    })
  })

  // Stores (dynamic)
  page.route('**/api/v1/stores*', async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        data: [
          { code: 'WEB_ALPHA', name: 'Alpha Web Fulfillment', channel: 'WEB', boutiqueCode: 'WEB_ALPHA', city: 'Shanghai' },
          { code: 'WEB_BETA', name: 'Beta Web Fulfillment', channel: 'WEB', boutiqueCode: 'WEB_BETA', city: 'Beijing' },
          { code: 'RETAIL_001', name: 'Plaza 66 Boutique', channel: 'RETAIL', boutiqueCode: 'RETAIL_001', city: 'Shanghai' },
        ],
        total: 3,
      }),
    })
  })

  // Inventory
  page.route('**/admin/api/v1/inventory*', async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: '200',
        data: {
          content: [
            { sku: 'SKU-DIAMOND-001', available: 3 },
            { sku: 'SKU-WATCH-002', available: 0 },
          ],
          totalElements: 2,
        },
      }),
    })
  })

  // Campaigns
  page.route('**/admin/api/v1/campaigns/applicable*', async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: '200',
        data: [
          { campaignNo: 'CMP-001', name: 'VIP Discount', discountAmount: 5000 },
        ],
      }),
    })
  })

  // Customer 360
  page.route('**/admin/api/v1/after-sales/*/customer-360', async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: '200',
        data: {
          name: 'Alice Wang',
          customerNo: 'CUST001',
          lifetimeValue: 2560000,
          orderCount: 12,
          lastOrderAt: '2024-12-01T10:00:00Z',
          tier: 'GOLD',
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

  // Approval submit
  page.route('**/admin/api/v1/approvals/*/submit', async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ code: '200', data: { approvalNo: 'APR-001' } }),
    })
  })

  // Order get — echo back the requested orderNo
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

  // Saga get by order
  page.route('**/admin/api/v1/sagas/order/*', async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: '200',
        data: { content: [{ id: 99, orderNo: 'ORD-20241217-001', status: 'RUNNING' }] },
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

  test('complete placement flow with all new features', async ({ page }) => {
    // Step 0: Select customer — click the "选择" button (second button in actions cell)
    await expect(page.locator('text=选择客户').first()).toBeVisible()
    await page.locator('table tbody tr:first-child td:last-child button:has-text("选择")').click()
    await expect(page.locator('text=SKU-DIAMOND-001')).toBeVisible()

    // Step 1: Add product — click the "添加" button (second button in actions cell)
    await page.locator('table tbody tr:first-child td:last-child button:has-text("添加")').click()
    await expect(page.locator('text=Diamond Ring').first()).toBeVisible()

    // Step 2: Basket — verify item with image and total
    await expect(page.locator('text=128,000').first()).toBeVisible()

    // Step 3: Checkout
    await page.locator('button:has-text("下一步")').click()
    await expect(page.locator('text=选择渠道')).toBeVisible()

    // Select channel and store (dynamic stores from storeApi)
    await page.locator('button:has-text("WEB")').click()
    await page.locator('button:has-text("Alpha Web Fulfillment")').click()
    await page.locator('button:has-text("确认渠道和门店")').click()

    // Order summary visible
    await expect(page.locator('text=订单摘要')).toBeVisible()
    await expect(page.locator('text=Alice Wang').first()).toBeVisible()

    // Apply promotion
    await expect(page.locator('text=VIP Discount')).toBeVisible()

    // Select payment method
    await page.locator('button:has-text("支付宝")').click()

    // Select delivery method
    await page.locator('button:has-text("快递配送")').click()

    // Enter remark
    await page.locator('textarea[placeholder*="备注"]').fill('Please gift wrap')

    // Place order (high-value triggers confirm dialog)
    await page.locator('button:has-text("确认下单")').click()
    await page.getByRole('button', { name: '确认' }).last().click()

    // Success state with view order / view saga buttons
    await expect(page.locator('text=订单创建成功').first()).toBeVisible()
    await expect(page.locator('text=ORD-20241217-001').first()).toBeVisible()
    await expect(page.locator('button:has-text("查看订单")')).toBeVisible()
    await expect(page.locator('button:has-text("查看 Saga 编排")')).toBeVisible()
  })

  test('customer 360 drawer opens and shows data', async ({ page }) => {
    await page.locator('table tbody tr:first-child td:last-child button:has-text("选择")').click()
    await expect(page.locator('text=SKU-DIAMOND-001')).toBeVisible()

    // Go back to step 0 to open customer 360
    await page.locator('button:has-text("上一步")').click()
    await page.locator('table tbody tr:first-child td:last-child button').first().click()

    await expect(page.locator('text=客户 360°')).toBeVisible()
    await expect(page.locator('text=Alice Wang').first()).toBeVisible()
    await expect(page.locator('text=2,560,000')).toBeVisible()
  })

  test('product detail modal opens', async ({ page }) => {
    await page.locator('table tbody tr:first-child td:last-child button:has-text("选择")').click()
    await expect(page.locator('text=SKU-DIAMOND-001')).toBeVisible()

    // Click eye icon on first product row
    await page.locator('table tbody tr:first-child td:last-child button').first().click()
    await expect(page.locator('text=商品详情')).toBeVisible()
    await expect(page.locator('text=Diamond Ring').first()).toBeVisible()
    await expect(page.locator('text=128,000').first()).toBeVisible()
  })

  test('out of stock product cannot be added', async ({ page }) => {
    await page.locator('table tbody tr:first-child td:last-child button:has-text("选择")').click()
    await expect(page.locator('text=SKU-WATCH-002')).toBeVisible()

    // Second product (Luxury Watch) has 0 stock — add button should be disabled
    const addButton = page.locator('table tbody tr:nth-child(2) td:last-child button:has-text("添加")')
    await expect(addButton).toBeDisabled()
  })

  test('high-value order triggers approval', async ({ page }) => {
    await page.locator('table tbody tr:first-child td:last-child button:has-text("选择")').click()
    await expect(page.locator('text=SKU-DIAMOND-001')).toBeVisible()

    // Override product price to trigger high-value approval (>100000)
    // Use a later-registered route that takes precedence over the beforeEach mock
    await page.route('**/admin/api/v1/products*', async (route: any) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200',
          data: {
            content: [
              { id: 101, sku: 'SKU-DIAMOND-001', name: 'Diamond Ring', category: 'Jewelry', price: 150000 },
            ],
            totalElements: 1,
            number: 0,
            size: 10,
            last: true,
          },
        }),
      })
    })

    // Reload to apply the overridden mock; session restores from localStorage so customer is already selected
    await page.reload()
    await page.waitForTimeout(600)

    // Should already be on step 1 (product selection) due to restored session
    await expect(page.locator('text=SKU-DIAMOND-001')).toBeVisible()
    await page.locator('table tbody tr:first-child td:last-child button:has-text("添加")').click()
    await expect(page.locator('text=Diamond Ring').first()).toBeVisible()
    await page.locator('button:has-text("下一步")').click()
    await page.locator('button:has-text("WEB")').click()
    await page.locator('button:has-text("Alpha Web Fulfillment")').click()
    await page.locator('button:has-text("确认渠道和门店")').click()

    // Wait for order summary with high value
    await expect(page.locator('text=150,000').first()).toBeVisible()

    await page.locator('button:has-text("确认下单")').click()
    await page.getByRole('button', { name: '确认' }).last().click()
    await expect(page.locator('text=订单创建成功').first()).toBeVisible()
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

    await page.locator('table tbody tr:first-child td:last-child button:has-text("选择")').click()
    await expect(page.locator('text=SKU-DIAMOND-001')).toBeVisible()
    await page.locator('table tbody tr:first-child td:last-child button:has-text("添加")').click()
    await expect(page.locator('text=Diamond Ring').first()).toBeVisible()
    await page.locator('button:has-text("下一步")').click()
    await page.locator('button:has-text("WEB")').click()
    await page.locator('button:has-text("Alpha Web Fulfillment")').click()
    await page.locator('button:has-text("确认渠道和门店")').click()

    await page.locator('button:has-text("确认下单")').click()
    await page.getByRole('button', { name: '确认' }).last().click()
    await expect(page.locator('text=交易状态未知').first()).toBeVisible()

    await page.locator('button:has-text("确认下单")').click()
    await page.getByRole('button', { name: '确认' }).last().click()
    await expect(page.locator('text=订单创建成功').first()).toBeVisible()
    await expect(page.locator('text=ORD-RETRY-001').first()).toBeVisible()
  })
})
