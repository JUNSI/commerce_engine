import { test, expect, type Page, type Route } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

async function fulfillResult(route: Route, data: unknown) {
  await route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ code: '200', message: 'success', data, traceId: 'portal-test' }),
  })
}

async function installPortalData(page: Page) {
  await page.route(/\/admin\/api\/v1\/orders(\?|$)/, async (route) => {
    if (route.request().method() !== 'GET') return route.fallback()
    await fulfillResult(route, {
      data: [
        { id: 101, orderNo: 'ORD-PORTAL-001', status: 'DRAFT', totalAmount: 128000, currency: 'CNY', createdAt: '2026-12-19T10:00:00Z', storeCode: 'WEB-CARTIER' },
        { id: 102, orderNo: 'ORD-PORTAL-002', status: 'CONFIRMED', totalAmount: 56000, currency: 'CNY', createdAt: '2026-12-19T09:00:00Z', storeCode: 'SH001' },
      ],
      total: 2, page: 0, size: 5, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/orders\/risk-review/, async (route) => {
    await fulfillResult(route, {
      data: [{ id: 201, orderNo: 'ORD-RISK-001', status: 'PENDING_REVIEW', totalAmount: 32000, currency: 'CNY' }],
      total: 3, page: 0, size: 1, hasNext: true,
    })
  })
  await page.route(/\/api\/v1\/continuity\/pending-requests$/, async (route) => {
    await fulfillResult(route, [
      { requestNo: 'PND-001', status: 'PENDING_CONFIRMATION', failureType: 'TIMEOUT' },
      { requestNo: 'PND-002', status: 'PENDING_CONFIRMATION', failureType: 'UNKNOWN' },
    ])
  })
  await page.route(/\/admin\/api\/v1\/approvals(\?|$)/, async (route) => {
    await fulfillResult(route, {
      data: [
        { id: 301, approvalNo: 'APR-001', status: 'PENDING' },
        { id: 302, approvalNo: 'APR-002', status: 'OPS_REVIEW' },
        { id: 303, approvalNo: 'APR-003', status: 'APPROVED' },
      ],
      total: 3, page: 0, size: 200, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/care-tickets(\?|$)/, async (route) => {
    await fulfillResult(route, {
      data: [{ id: 401, ticketNo: 'CARE-001', status: 'Open' }],
      total: 1, page: 0, size: 1, hasNext: false,
    })
  })
}

test.describe('Commerce Hub portal home', () => {
  test('maison portal renders welcome, real task counts, quick links, topics and persisted favourites', async ({ page }) => {
    await installMockPlatform(page)
    await installPortalData(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/dashboard')

    await expect(page.getByRole('heading', { level: 1 })).toContainText('Welcome back, sys_admin')
    await expect(page.locator('#workspace-switcher')).toHaveValue('maison-cartier')
    await expect(page.getByText('Quick links', { exact: true })).toBeVisible()
    await expect(page.getByText('Popular topics', { exact: true })).toBeVisible()
    await expect(page.getByText('My items', { exact: true })).toBeVisible()
    await expect(page.getByText('My favourites', { exact: true }).first()).toBeVisible()

    // Real counts in My items
    const myItems = page.locator('#my-items')
    await expect(myItems.locator('li', { hasText: 'Pending risk reviews' })).toContainText('3')
    const pendingLink = myItems.locator('li', { hasText: 'Pending confirmations' }).getByRole('link')
    await expect(pendingLink).toContainText('2')
    await expect(pendingLink).toHaveAttribute('href', '/commerce?tab=continuity')
    await expect(myItems.locator('li', { hasText: 'Pending approvals' })).toContainText('2')
    await expect(myItems.locator('li', { hasText: 'After-sales tickets' })).toContainText('1')

    // Quick link navigates to the workspace
    await expect(page.getByRole('link', { name: /Sales Workspace/ }).first()).toBeVisible()

    // Favourite a topic and verify it appears in My favourites, then persists after reload
    await page.getByRole('button', { name: 'Add Order Management to favourites' }).click()
    const favourites = page.locator('#my-favourites')
    await expect(favourites.getByRole('link', { name: 'Order Management' })).toBeVisible()
    const favoriteKey = 'ce:favorites:maison-a:maison-cartier:sys_admin'
    expect(await page.evaluate((key) => localStorage.getItem(key), favoriteKey)).toContain('orders')
    await page.reload()
    await expect(page.locator('#my-favourites').getByRole('link', { name: 'Order Management' })).toBeVisible()

    // Hero search opens the global search dialog and Escape closes it
    await page.getByRole('button', { name: /Search orders, quotes, customers, policies, APIs/ }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(dialog).toHaveCount(0)

    // Cmd/Ctrl+K opens exactly one search dialog (nav and hero triggers share no duplicate shortcut)
    await page.keyboard.press(process.platform === 'darwin' ? 'Meta+k' : 'Control+k')
    await expect(page.getByRole('dialog')).toHaveCount(1)
    await page.keyboard.press('Escape')
    await expect(page.getByRole('dialog')).toHaveCount(0)

    // Recent orders from real API are shown in Recommended for you
    await expect(page.getByText('ORD-PORTAL-001').first()).toBeVisible()

    // Logout clears persisted favourites
    await page.getByTestId('user-menu-button').click()
    await page.getByRole('menuitem', { name: 'Logout' }).click()
    await page.waitForURL(/\/login/)
    expect(await page.evaluate(() => Object.keys(localStorage).filter((key) => key.startsWith('ce:favorites:')))).toEqual([])
  })

  test('group portal is governance-only with group tasks and no commercial API calls', async ({ page }) => {
    const requests: string[] = []
    page.on('request', (req) => requests.push(req.url()))
    await installMockPlatform(page)
    await installPortalData(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/dashboard')

    await expect(page.getByRole('heading', { level: 1 })).toContainText('Welcome back, sys_admin')
    await expect(page.getByText('Group technical constraints').first()).toBeVisible()
    await expect(page.getByRole('link', { name: /Service Registry/ }).first()).toBeVisible()
    await expect(page.getByRole('link', { name: /Platform Capabilities/ }).first()).toBeVisible()

    const myItems = page.locator('#my-items')
    await expect(myItems.locator('li', { hasText: 'Maisons' })).toContainText('1')
    await expect(myItems.locator('li', { hasText: 'Pending approvals' })).toContainText('2')

    await page.getByRole('button', { name: /Search orders, quotes, customers, policies, APIs/ }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toBeVisible()
    await dialog.locator('input[role="combobox"]').fill('ORD-001')
    await expect(dialog.getByText('Global commercial search is not available in Group workspace. Use the navigation to open governance modules.')).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(dialog).toHaveCount(0)

    expect(requests.some((url) => /\/api\/v1\/orders|\/api\/v1\/continuity|\/api\/v1\/payment|\/search\/global/.test(url))).toBe(false)
  })

  test('mobile navigation opens from the top bar and switches workspace from the drawer', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 })
    await installMockPlatform(page)
    await installPortalData(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/dashboard')
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Welcome back')
    await page.getByTestId('mobile-menu-button').click()
    const drawer = page.getByRole('dialog', { name: 'Mobile navigation' })
    await expect(drawer).toBeVisible()
    await expect(drawer.getByRole('button', { name: 'Close' })).toBeFocused()
    await expect(drawer.getByText('Business Operations', { exact: true })).toBeVisible()
    await expect(drawer.getByRole('link', { name: 'Sales Workspace' })).toBeVisible()
    await expect(drawer.getByRole('link', { name: 'Overview', exact: true })).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(drawer).toHaveCount(0)
    await expect(page.getByTestId('mobile-menu-button')).toBeFocused()

    await page.getByTestId('mobile-menu-button').click()
    await expect(drawer).toBeVisible()
    await drawer.locator('select').selectOption('group-richemont')
    await expect(drawer).toHaveCount(0)
    await expect(page.locator('#workspace-switcher')).toHaveValue('group-richemont')
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Welcome back')
  })

  test('failed queries show explicit retry instead of fake zero counts while other cards still render', async ({ page }) => {
    let fail = true
    await installMockPlatform(page)
    await installPortalData(page)
    await page.route(/\/admin\/api\/v1\/orders(\?|$)/, async (route) => {
      if (route.request().method() !== 'GET') return route.fallback()
      if (fail) {
        await route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: '500', message: 'boom' }) })
        return
      }
      await route.fallback()
    })
    await page.route(/\/admin\/api\/v1\/orders\/risk-review/, async (route) => {
      if (fail) {
        await route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ code: '500', message: 'boom' }) })
        return
      }
      await route.fallback()
    })
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/dashboard')

    // Other independent cards still render
    await expect(page.getByText('Quick links', { exact: true })).toBeVisible()
    await expect(page.getByText('Popular topics', { exact: true })).toBeVisible()

    const riskRow = page.locator('#my-items li', { hasText: 'Pending risk reviews' })
    await expect(riskRow).toContainText('—')
    await expect(riskRow.getByRole('button', { name: 'Retry: Pending risk reviews' })).toBeVisible()
    await expect(page.getByRole('alert').first()).toBeVisible()

    fail = false
    await riskRow.getByRole('button', { name: 'Retry: Pending risk reviews' }).click()
    await expect(riskRow).toContainText('3')
    await page.getByRole('button', { name: 'Retry', exact: true }).first().click()
    await expect(page.getByText('ORD-PORTAL-001').first()).toBeVisible()
  })
})
