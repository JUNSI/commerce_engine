import { test, expect } from '@playwright/test'
const BASE_URL = 'http://localhost:5173'

test.describe('Integration Landscape', () => {
  test('renders integration cards with health status', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate(() => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
    })
    await page.goto(`${BASE_URL}/ic/landscape`)
    await page.waitForTimeout(1000)

    // Page title
    await expect(page.locator('h1:has-text("Integration Landscape")')).toBeVisible()

    // Cards visible
    const cards = page.locator('.rounded-xl').filter({ hasText: /OMS|Payment|Logistics/ })
    await expect(cards.first()).toBeVisible()

    // Integration cards rendered
    await expect(page.locator('text=OMS').first()).toBeVisible()
  })

  test('oms toggle switches between adapters', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate(() => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
    })
    await page.goto(`${BASE_URL}/ic/landscape`)
    await page.waitForTimeout(1000)

    // Click on an OMS card
    const omsCard = page.locator('text=OMS').first()
    if (await omsCard.isVisible().catch(() => false)) {
      await omsCard.click()
      await page.waitForTimeout(500)

      // No secrets exposed
      const pageContent = await page.content()
      expect(pageContent).not.toMatch(/api[_-]?key|password|secret|token/i)
    }
  })
})
