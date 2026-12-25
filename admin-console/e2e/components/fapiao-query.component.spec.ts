import { test, expect, type Page } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

async function openNavSection(page: Page, name: string) {
  const nav = page.locator('nav[aria-label="Navigation"]')
  const trigger = nav.getByRole('button', { name, exact: true })
  if (await trigger.count()) {
    if ((await trigger.first().getAttribute('aria-expanded')) !== 'true') {
      await trigger.first().click()
    }
  }
}

test.describe('Fapiao read-only query page', () => {
  test.beforeEach(async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
  })

  test('invoice query sits under Transaction Management and queries by order/invoice number read-only', async ({ page }) => {
    await page.goto('/commerce?tab=fapiao')
    const nav = page.locator('nav[aria-label="Navigation"]')
    const trigger = nav.getByRole('button', { name: 'Transaction Management', exact: true })
    if ((await trigger.getAttribute('aria-expanded')) !== 'true') await trigger.click()
    const menuLink = nav.getByRole('link', { name: 'Invoice Query', exact: true })
    await expect(menuLink).toBeVisible()
    await expect(menuLink).toHaveAttribute('href', '/commerce?tab=fapiao')
    await expect(menuLink).toHaveAttribute('aria-current', 'page')
    await expect(page).toHaveURL(/\/commerce\?tab=fapiao/)
    await expect(page.getByRole('heading', { name: 'Invoice Query', level: 1 })).toBeVisible()
    // Horizontal form controls and action buttons share one 40px control height.
    const controlHeights = await page
      .locator('#fapiao-order-no, #fapiao-no, form button')
      .evaluateAll((elements) => [...new Set(elements.map((el) => Math.round(el.getBoundingClientRect().height)))])
    expect(controlHeights).toEqual([40])
    await expect(page.getByText('Invoice apply/issue/red-flush requests are passed through to OMS.', { exact: false }).first()).toBeVisible()
    await expect(page.getByText('Query invoices').first()).toBeVisible()

    // At least one lookup key is required.
    await page.getByRole('button', { name: 'Query', exact: true }).click()
    await expect(page.getByRole('alert')).toContainText('Enter an order number or invoice number')
    await expect(page.getByText('Query invoices').first()).toBeVisible()

    // Query by order number returns local records; invoice opens PDF and order link.
    await page.getByLabel('Order number').fill('ORD-20261224-001')
    await page.getByRole('button', { name: 'Query', exact: true }).click()
    await expect(page.getByText('Order number: ORD-20261224-001')).toBeVisible()
    const table = page.locator('table')
    await expect(table.getByText('FAP-20261224-001')).toBeVisible()
    await expect(table.getByText('Issued', { exact: true })).toBeVisible()
    await expect(table.getByText('Cartier Shanghai Co., Ltd.')).toBeVisible()
    await expect(table.getByRole('link', { name: 'Open PDF' })).toHaveAttribute('href', 'https://fapiao.example.test/FP-20261224-001.pdf')
    await expect(table.getByRole('button', { name: 'ORD-20261224-001' })).toBeVisible()

    // Query by invoice number uses exact lookup and shows the pending record.
    await page.getByLabel('Invoice number').fill('FAP-20261224-002')
    await page.getByRole('button', { name: 'Query', exact: true }).click()
    await expect(page.getByText('Invoice number: FAP-20261224-002')).toBeVisible()
    await expect(page.locator('tbody tr')).toHaveCount(1)
    await expect(table.getByText('FAP-20261224-002')).toBeVisible()
    await expect(table.getByText('Pending', { exact: true })).toBeVisible()
    await expect(table.getByText('Li Wei')).toBeVisible()
    await expect(table.getByRole('link', { name: 'Open PDF' })).toHaveCount(0)

    // Reset returns to the initial empty state without fabricated rows.
    await page.getByRole('button', { name: 'Reset', exact: true }).click()
    await expect(page.getByLabel('Invoice number')).toHaveValue('')
    await expect(page.getByLabel('Order number')).toHaveValue('')
    await expect(page.getByText('Query invoices').first()).toBeVisible()
    await expect(page.locator('table')).toHaveCount(0)
  })

  test('fails closed when fapiao service is unavailable and never fabricates invoice rows', async ({ page }) => {
    await page.route(/\/admin\/api\/v1\/fapiao(?:\?.*)?$/, async (route) => {
      await route.fulfill({
        status: 503,
        contentType: 'application/json',
        body: JSON.stringify({ code: 'SERVICE_UNAVAILABLE', message: 'Fapiao service unavailable', traceId: 'test-trace' }),
      })
    })
    await page.goto('/commerce?tab=fapiao')
    await expect(page.getByRole('heading', { name: 'Invoice Query', level: 1 })).toBeVisible()
    await page.getByLabel('Order number').fill('ORD-20261224-001')
    await page.getByRole('button', { name: 'Query', exact: true }).click()
    await expect(page.getByRole('alert')).toContainText('Invoice service is temporarily unavailable')
    await expect(page.getByText('FAP-20261224-001')).toHaveCount(0)
    await expect(page.locator('tbody tr')).toHaveCount(1)
  })
})
