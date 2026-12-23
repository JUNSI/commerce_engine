import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Trace Page & Timeline', () => {
  test.beforeEach(async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
  })

  test('desktop shows full timeline and technical details can be expanded', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 900 })
    await page.goto('/trace?reference=ORD-20261219001')
    await expect(page.getByRole('heading', { name: 'Transaction Trace', level: 1 })).toBeVisible()
    await expect(page.getByText('Order accepted from trusted quote').first()).toBeVisible()

    // Details are collapsed by default; expand for this workspace user.
    await expect(page.locator('text=sku:').first()).toBeHidden()
    await page.getByRole('button', { name: 'Show technical details' }).click()
    await expect(page.locator('text=sku:').first()).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Technical Details' })).toBeVisible()

    const events = page.locator('[role="listitem"]')
    await expect(events).toHaveCount(4)
  })

  test('mobile can expand full technical details without hidden detail rows', async ({ page }) => {
    await page.setViewportSize({ width: 480, height: 800 })
    await page.goto('/trace?reference=ORD-20261219001')
    await expect(page.getByText('Order accepted from trusted quote').first()).toBeVisible()
    await expect(page.locator('text=sku:').first()).toBeHidden()
    await page.getByRole('button', { name: 'Show technical details' }).click()
    const details = page.locator('text=sku:').first()
    await expect(details).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Technical Details' })).toBeVisible()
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

  test('localized outcome and identifier links render without legacy language test links', async ({ page }) => {
    await page.goto('/trace?reference=ORD-20261219001')
    await expect(page.getByText('Pending Confirmation').first()).toBeVisible()
    await expect(page.getByRole('link', { name: 'ORD-20261219001' })).toHaveAttribute('href', '/oc/orders?search=ORD-20261219001')
    await expect(page.getByTestId('lang-link-en')).toHaveCount(0)
    await expect(page.getByTestId('lang-link-zh')).toHaveCount(0)
  })

test('not-found reference shows a single honest empty state, not a pending outcome', async ({ page }) => {
  await page.route(/\/api\/v1\/traces\?/, async (route) => {
    const ref = new URL(route.request().url()).searchParams.get('reference') || ''
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: '200',
        message: 'success',
        traceId: 'trace-mock-empty',
        data: {
          reference: ref,
          tenantId: 'maison-a',
          traceId: 'trace-mock-empty',
          found: false,
          events: [],
          outcome: { type: 'unknown', message: 'No trace events found for reference', allowedActions: [], found: false },
          details: {},
        },
      }),
    })
  })
  await page.goto('/trace?reference=65a4ab6ac0864803a88fd9b93154543a')
  await expect(page.getByText('Reference not found')).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Outcome' })).toHaveCount(0)
  await expect(page.getByText('Pending', { exact: true })).toHaveCount(0)
  await expect(page.getByText('This looks like a traceId.')).toBeVisible()
})
})
