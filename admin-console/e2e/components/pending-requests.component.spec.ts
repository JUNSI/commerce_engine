import { test, expect, type Page, type Route } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

async function fulfill(route: Route, data: unknown) {
  await route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ code: '200', message: 'success', data, traceId: 'pending-test' }),
  })
}

async function installPendingRequests(page: Page) {
  let rows = [
    { requestNo: 'PND-ACTIVE-1', status: 'PENDING_CONFIRMATION', failureType: 'TIMEOUT', quoteNo: 'QTE-1', maisonId: 'maison-a', createdAt: '2026-12-21T10:00:00' },
    { requestNo: 'PND-ACTIVE-2', status: 'PENDING_CONFIRMATION', failureType: 'UNKNOWN', orderNo: 'ORD-1', maisonId: 'maison-a', createdAt: '2026-12-21T11:00:00' },
    { requestNo: 'PND-RECOVERED-3', status: 'RECOVERED', failureType: 'TIMEOUT', quoteNo: 'QTE-3', maisonId: 'maison-a', createdAt: '2026-12-20T10:00:00' },
    { requestNo: 'PND-OTHER-MAISON-4', status: 'PENDING_CONFIRMATION', failureType: 'TIMEOUT', quoteNo: 'QTE-4', maisonId: 'maison-b', createdAt: '2026-12-21T09:00:00' },
  ]
  await page.route(/\/api\/v1\/continuity\/pending-requests\/[^/]+\/resolve$/, async (route) => {
    if (route.request().method() !== 'POST') return route.fallback()
    const requestNo = route.request().url().split('/pending-requests/')[1]?.split('/')[0] || ''
    const status = String(route.request().postDataJSON()?.status || 'RECOVERED')
    rows = rows.map((row) => row.requestNo === requestNo ? { ...row, status } : row)
    await fulfill(route, rows.find((row) => row.requestNo === requestNo))
  })
  await page.route(/\/api\/v1\/continuity\/pending-requests$/, async (route) => {
    if (route.request().method() !== 'GET') return route.fallback()
    await fulfill(route, rows)
  })
}

test.describe('Pending confirmation requests queue', () => {
  test('dedicated menu entry shows pending items first, filters history and resolves requests', async ({ page }) => {
    await installMockPlatform(page)
    await installPendingRequests(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })

    const nav = page.getByTestId('side-nav').getByRole('navigation', { name: 'Navigation' })
    await nav.getByRole('button', { name: 'Transaction Management' }).click()
    const pendingLink = nav.getByRole('link', { name: 'Pending Requests' })
    await expect(pendingLink).toBeVisible()
    await pendingLink.click()
    await expect(page).toHaveURL(/\/commerce\?tab=continuity$/)
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Pending Requests')

    const table = page.locator('main table')
    await expect(table.locator('tbody tr', { hasText: 'PND-ACTIVE-1' })).toBeVisible()
    await expect(table.locator('tbody tr', { hasText: 'PND-ACTIVE-2' })).toBeVisible()
    await expect(table.locator('tbody tr', { hasText: 'PND-RECOVERED-3' })).toHaveCount(0)
    await expect(table.locator('tbody tr', { hasText: 'PND-OTHER-MAISON-4' })).toHaveCount(0)
    await expect(page.getByText('2 results', { exact: true })).toBeVisible()

    // History filter reveals resolved records.
    await page.getByRole('button', { name: 'Status' }).click()
    await page.getByRole('option', { name: 'Recovered' }).click()
    await expect(table.locator('tbody tr', { hasText: 'PND-RECOVERED-3' })).toBeVisible()
    await expect(table.locator('tbody tr', { hasText: 'PND-ACTIVE-1' })).toHaveCount(0)

    await page.getByRole('button', { name: 'Status' }).click()
    await page.getByRole('option', { name: 'Pending confirmation' }).click()
    const activeRow = table.locator('tbody tr', { hasText: 'PND-ACTIVE-1' })
    await activeRow.getByRole('button', { name: 'Mark recovered' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toContainText('PND-ACTIVE-1')
    await dialog.getByRole('button', { name: 'Mark recovered' }).click()
    await expect(table.locator('tbody tr', { hasText: 'PND-ACTIVE-1' })).toHaveCount(0)
    await expect(page.getByText('Pending request marked as recovered.').first()).toBeVisible()
  })
})
