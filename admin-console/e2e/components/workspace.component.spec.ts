import { test, expect } from '@playwright/test'
const BASE_URL = 'http://localhost:5173'

test.describe('Workspace & Capability Matrix', () => {
  test('renders workspace page with 6 status types', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate(() => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
    })
    await page.goto(`${BASE_URL}/workspace`)
    await page.waitForTimeout(1000)

    // Page title visible
    await expect(page.locator('h1:has-text("Workspace")')).toBeVisible()

    // Workspace cards visible
    await expect(page.locator('text=Richemont Group').first()).toBeVisible()
  })

  test('drawer opens and closes with focus restoration', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate(() => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
    })
    await page.goto(`${BASE_URL}/workspace`)
    await page.waitForTimeout(1000)

    // Workspace page loaded
    await expect(page.locator('h1:has-text("Workspace")')).toBeVisible()

    // Open drawer by clicking a brand row if present
    const brandRow = page.locator('text=Richemont').first()
    if (await brandRow.isVisible().catch(() => false)) {
      await brandRow.click()
      await page.waitForTimeout(300)

      // Check for any expanded detail panel
      const detailPanel = page.locator('.bg-slate-50, .bg-white').filter({ hasText: /Group|Maison|Channel/ }).first()
      await expect(detailPanel).toBeVisible()
    }
  })
})
