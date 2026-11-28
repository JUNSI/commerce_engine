import { test, expect } from '@playwright/test'

async function loginAs(page: any, role: string) {
  await page.goto('/login')
  await page.evaluate((r: string) => {
    const token = btoa(JSON.stringify({ sub: r, roles: [r], iat: Date.now() }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify([r]))
    localStorage.setItem('user_id', r)
  }, role)
}

test('MaskedField component renders on customer page', async ({ page }) => {
  await loginAs(page, 'ops')
  await page.goto('/oc/customers')
  await page.waitForTimeout(1000)
  // Verify page title and masked data pattern
  await expect(page.getByRole('heading', { name: 'Order Center (OC)' })).toBeVisible()
  await expect(page.locator('text=***').first()).toBeVisible()
})
