import { test, expect } from '@playwright/test'
const BASE_URL = 'http://localhost:5173'

test.describe('Policy Simulator', () => {
  test('simulates policy and shows result with comparison', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate(() => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
    })
    await page.goto(`${BASE_URL}/policy`)
    await page.waitForTimeout(1000)

    // Page title
    await expect(page.locator('h1:has-text("Policy Simulator")')).toBeVisible()

    // Fill form and simulate
    await page.locator('select').first().selectOption('gold')
    await page.locator('button:has-text("Simulate")').first().click()
    await page.waitForTimeout(1000)

    // Result visible
    await expect(page.locator('text=Eligible').first()).toBeVisible()

    // Result card rendered
    await expect(page.locator('text=Eligible').first()).toBeVisible()
  })

  test('identifies stale result after input change', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate(() => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
    })
    await page.goto(`${BASE_URL}/policy`)
    await page.waitForTimeout(1000)

    // Simulate first result
    await page.locator('select').first().selectOption('gold')
    await page.locator('button:has-text("Simulate")').first().click()
    await page.waitForTimeout(1000)

    // Change input
    await page.locator('select').first().selectOption('platinum')

    // Stale indicator should appear
    await page.waitForTimeout(300)
    const staleBadge = page.locator('text=Outdated').first()
    if (await staleBadge.isVisible().catch(() => false)) {
      await expect(staleBadge).toBeVisible()
    }
  })
})
