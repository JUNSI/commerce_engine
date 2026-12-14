import { test, expect } from '@playwright/test'

const BASE_URL = 'http://localhost:5173'

function setupAuth(page: any) {
  page.context().addInitScript(() => {
    const token = btoa(JSON.stringify({ sub: 'sys_admin', roles: ['sys_admin'], iat: Date.now(), exp: Date.now() + 3600000 }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
    localStorage.setItem('user_id', 'sys_admin')
    localStorage.setItem('last_activity', String(Date.now()))
  })
}

test.describe('TraceTimeline Viewport Tests', () => {
  test('desktop (1200px) shows full timeline with details', async ({ page }) => {
    setupAuth(page)
    await page.setViewportSize({ width: 1200, height: 800 })
    await page.goto(`${BASE_URL}/trace`)
    await page.waitForTimeout(1200)

    // Timeline line visible on desktop
    const timelineLine = page.locator('.hidden.sm\\:block').first()
    await expect(timelineLine).toBeVisible()

    // Details visible on desktop
    const details = page.locator('text=sku:').first()
    await expect(details).toBeVisible()

    // All events rendered
    const events = page.locator('[role="listitem"]')
    await expect(events).toHaveCount(4)
  })

  test('mobile (480px) collapses to compact cards', async ({ page }) => {
    setupAuth(page)
    await page.setViewportSize({ width: 480, height: 800 })
    await page.goto(`${BASE_URL}/trace`)
    await page.waitForTimeout(1200)

    // Timeline line hidden on mobile
    const timelineLine = page.locator('.hidden.sm\\:block').first()
    await expect(timelineLine).toBeHidden()

    // Details hidden on mobile
    const details = page.locator('text=sku:').first()
    await expect(details).toBeHidden()

    // Events still rendered
    const events = page.locator('[role="listitem"]')
    await expect(events).toHaveCount(4)
  })

  test('aria-current="step" for current event, "false" for others', async ({ page }) => {
    setupAuth(page)
    await page.setViewportSize({ width: 1200, height: 800 })
    await page.goto(`${BASE_URL}/trace`)
    await page.waitForTimeout(1200)

    const events = page.locator('[role="listitem"]')
    await expect(events).toHaveCount(4)

    // Current event (evt-3) has aria-current="step"
    const currentEvent = events.nth(2)
    await expect(currentEvent).toHaveAttribute('aria-current', 'step')

    // Other events have aria-current="false"
    const firstEvent = events.nth(0)
    await expect(firstEvent).toHaveAttribute('aria-current', 'false')
  })

  test('bilingual evidence links present', async ({ page }) => {
    setupAuth(page)
    await page.setViewportSize({ width: 1200, height: 800 })
    await page.goto(`${BASE_URL}/trace`)
    await page.waitForTimeout(1200)

    const enLink = page.locator('[data-testid="lang-link-en"]')
    await expect(enLink).toBeVisible()
    await expect(enLink).toHaveAttribute('href', '/trace?lang=en')

    const zhLink = page.locator('[data-testid="lang-link-zh"]')
    await expect(zhLink).toBeVisible()
    await expect(zhLink).toHaveAttribute('href', '/trace?lang=zh')
  })

  test('list role and aria-label on timeline container', async ({ page }) => {
    setupAuth(page)
    await page.setViewportSize({ width: 1200, height: 800 })
    await page.goto(`${BASE_URL}/trace`)
    await page.waitForTimeout(1200)

    const timeline = page.locator('[role="list"]')
    await expect(timeline).toHaveCount(1)
    await expect(timeline).toHaveAttribute('aria-label', 'Timeline')
  })
})
