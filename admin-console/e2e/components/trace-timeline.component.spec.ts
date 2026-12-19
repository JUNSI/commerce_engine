import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Trace Page & Timeline', () => {
  test.beforeEach(async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
  })

  test('desktop shows full timeline and technical details can be expanded by permission', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 900 })
    await page.goto('/trace?reference=ORD-20261219001')
    await expect(page.getByRole('heading', { name: 'Transaction Trace', level: 1 })).toBeVisible()
    await expect(page.getByText('Order accepted from trusted quote').first()).toBeVisible()
    await expect(page.getByText('Order accepted from trusted quote').first()).toBeVisible()

    const timelineLine = page.locator('.hidden.sm\\:block').first()
    await expect(timelineLine).toBeVisible()

    // Details are collapsed by default; expand with permission.
    await expect(page.locator('text=sku:').first()).toBeHidden()
    await page.getByRole('button', { name: 'Show technical details' }).click()
    await expect(page.locator('text=sku:').first()).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Technical Details' })).toBeVisible()

    const events = page.locator('[role="listitem"]')
    await expect(events).toHaveCount(4)
  })

  test('mobile keeps compact cards and hides detail rows', async ({ page }) => {
    await page.setViewportSize({ width: 480, height: 800 })
    await page.goto('/trace?reference=ORD-20261219001')
    await expect(page.getByText('Order accepted from trusted quote').first()).toBeVisible()
    await page.getByRole('button', { name: 'Show technical details' }).click()
    const details = page.locator('text=sku:').first()
    await expect(details).toBeHidden()
    await expect(page.locator('[role="listitem"]')).toHaveCount(4)
  })

  test('last event is aria-current step and timeline exposes list label', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 900 })
    await page.goto('/trace?reference=ORD-20261219001')
    await expect(page.getByText('Order accepted from trusted quote').first()).toBeVisible()
    const events = page.locator('[role="listitem"]')
    await expect(events).toHaveCount(4)
    await expect(events.nth(3)).toHaveAttribute('aria-current', 'step')
    await expect(events.nth(0)).toHaveAttribute('aria-current', 'false')
    const timeline = page.locator('[role="list"]')
    await expect(timeline).toHaveCount(1)
    await expect(timeline).toHaveAttribute('aria-label', 'Timeline')
  })

  test('localized outcome and bilingual evidence links render', async ({ page }) => {
    await page.goto('/trace?reference=ORD-20261219001')
    await expect(page.getByText('Pending Confirmation').first()).toBeVisible()
    await expect(page.getByTestId('lang-link-en')).toHaveAttribute('href', '/trace?lang=en')
    await expect(page.getByTestId('lang-link-zh')).toHaveAttribute('href', '/trace?lang=zh')
  })
})
