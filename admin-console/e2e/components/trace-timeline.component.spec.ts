import { test, expect } from '@playwright/test'

const BASE_URL = 'http://localhost:4173'

function setupAuth(page: any) {
  page.context().addInitScript(() => {
    const token = btoa(JSON.stringify({ sub: 'sys_admin', roles: ['sys_admin'], iat: Date.now(), exp: Date.now() + 3600000 }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
    localStorage.setItem('user_id', 'sys_admin')
    localStorage.setItem('last_activity', String(Date.now()))
    localStorage.setItem('i18nextLng', 'zh')
  })
}

test.describe('TraceTimeline Viewport Tests', () => {
  test.beforeEach(async ({ page }) => {
    setupAuth(page)
    await page.setViewportSize({ width: 1200, height: 800 })
    await page.goto(`${BASE_URL}/trace`)
    await page.waitForSelector('[data-testid="trace-timeline"]', { state: 'visible' })
  })

  test('desktop (1200px) shows full timeline with details', async ({ page }) => {
    // Timeline line visible on desktop
    const timelineLine = page.locator('.hidden.sm\\:block').first()
    await expect(timelineLine).toBeVisible()

    // Details visible on desktop
    const details = page.locator('text=SKU:').first()
    await expect(details).toBeVisible()

    // All events rendered
    const events = page.locator('[role="listitem"]')
    await expect(events).toHaveCount(4)

    // Outcome panel visible
    await expect(page.getByTestId('trace-outcome-panel')).toBeVisible()
  })

  test('mobile (480px) collapses to compact cards', async ({ page }) => {
    await page.setViewportSize({ width: 480, height: 800 })
    await page.reload()
    await page.waitForSelector('[data-testid="trace-timeline"]', { state: 'visible' })

    // Timeline line hidden on mobile
    const timelineLine = page.locator('.hidden.sm\\:block').first()
    await expect(timelineLine).toBeHidden()

    // Details hidden on mobile
    const details = page.locator('text=SKU:').first()
    await expect(details).toBeHidden()

    // Events still rendered
    const events = page.locator('[role="listitem"]')
    await expect(events).toHaveCount(4)
  })

  test('aria-current="step" for current event, "false" for others', async ({ page }) => {
    const events = page.locator('[role="listitem"]')
    await expect(events).toHaveCount(4)

    // Current event (evt-3 / connection / pending) has aria-current="step"
    const currentEvent = events.nth(2)
    await expect(currentEvent).toHaveAttribute('aria-current', 'step')

    // Other events have aria-current="false"
    const firstEvent = events.nth(0)
    await expect(firstEvent).toHaveAttribute('aria-current', 'false')
  })

  test('list role and aria-label on timeline container', async ({ page }) => {
    const timeline = page.locator('[data-testid="trace-timeline"]')
    await expect(timeline).toHaveCount(1)
    await expect(timeline).toHaveAttribute('aria-label', '时间线')
  })
})

test.describe('TraceTimeline Functional Tests', () => {
  test.beforeEach(async ({ page }) => {
    setupAuth(page)
    await page.setViewportSize({ width: 1200, height: 800 })
    await page.goto(`${BASE_URL}/trace`)
    await page.waitForSelector('[data-testid="trace-timeline"]', { state: 'visible' })
  })

  test('filters events by search query', async ({ page }) => {
    const searchInput = page.getByTestId('trace-search-input')

    // Search by event ID
    await searchInput.fill('evt-1')
    await expect(page.locator('[role="listitem"]')).toHaveCount(1)

    // Search by stage name
    await searchInput.fill('报价')
    await expect(page.locator('[role="listitem"]')).toHaveCount(1)

    // Clear search - all events back
    await searchInput.fill('')
    await expect(page.locator('[role="listitem"]')).toHaveCount(4)
  })

  test('shows empty state when no matches', async ({ page }) => {
    const searchInput = page.getByTestId('trace-search-input')
    await searchInput.fill('nonexistent-query-12345')

    // Timeline should show empty state
    await expect(page.getByTestId('trace-empty-state')).toBeVisible()
    await expect(page.locator('text=未找到匹配的追踪记录')).toBeVisible()

    // Outcome panel should also be hidden
    await expect(page.getByTestId('trace-outcome-panel')).not.toBeVisible()
  })

  test('allowed actions buttons are clickable', async ({ page }) => {
    const actionsContainer = page.getByTestId('trace-allowed-actions')
    await expect(actionsContainer).toBeVisible()

    // Wait for trace-action event
    const actionPromise = page.evaluate(() => {
      return new Promise<string>((resolve) => {
        window.addEventListener('trace-action', (e: any) => {
          resolve(e.detail.action)
        }, { once: true })
      })
    })

    // Click first action button
    const firstActionBtn = actionsContainer.locator('button').first()
    await firstActionBtn.click()

    // Verify event was dispatched
    const actionName = await actionPromise
    expect(actionName).toBeTruthy()
  })

})
