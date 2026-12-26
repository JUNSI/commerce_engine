import { test, expect, type Page, type Route } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

async function fulfill(route: Route, data: unknown) {
  await route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ code: '200', message: 'success', data, traceId: 'basket-flow-test' }),
  })
}

async function installBasketFlowMocks(page: Page) {
  const created: any[] = []
  await page.route(/\/api\/v1\/quotes\/price-book$/, async (route) => {
    await fulfill(route, [])
  })
  await page.route(/\/api\/v1\/carts$/, async (route) => {
    if (route.request().method() !== 'POST') return route.fallback()
    const nextId = 9100 + created.length
    const cart = {
      id: nextId,
      cartNo: `CRT-BASKET-${nextId}`,
      cartStatus: 'InPreparation',
      version: 1,
      store: 'WEB-001',
    }
    created.push(cart)
    await fulfill(route, cart)
  })
  return created
}

test.describe('Sales Workspace basket flow', () => {
  test('separates basket creation from adding basket lines and moves new-basket action after creation', async ({ page }) => {
    await installMockPlatform(page)
    const created = await installBasketFlowMocks(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/commerce')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Sales Workspace')

    // Before a basket exists: only the context + create-basket step is shown.
    const contextStep = page.getByTestId('basket-context-step')
    await expect(contextStep).toBeVisible()
    await expect(contextStep.getByRole('button', { name: 'Create basket' })).toBeEnabled()
    await expect(page.getByTestId('basket-lines-step')).toHaveCount(0)
    await expect(page.locator('#sales-add-line')).toHaveCount(0)
    await expect(page.locator('#sales-sku')).toHaveCount(0)

    await page.locator('#sales-create-basket').click()
    await expect(page.getByTestId('basket-context-summary')).toBeVisible()
    await expect(page.getByTestId('basket-context-step')).toHaveCount(0)
    await expect(page.getByTestId('basket-lines-step')).toBeVisible()
    await expect(page.getByTestId('basket-id')).toHaveText('CRT-BASKET-9100')
    await expect(page.locator('#sales-add-line')).toBeEnabled()
    await expect(page.locator('#sales-add-line').locator('xpath=ancestor::*[@data-testid="basket-lines-step"]')).toHaveCount(1)
    await expect(page.locator('#sales-new-basket')).toBeVisible()

    // New basket is a separate secondary action with confirmation, not adjacent to Add to basket.
    await page.locator('#sales-new-basket').click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toContainText('Create a new basket?')
    await dialog.getByRole('button', { name: 'Confirm' }).click()
    await expect(page.getByTestId('basket-id')).toHaveText('CRT-BASKET-9101')
    expect(created).toHaveLength(2)
  })
})
