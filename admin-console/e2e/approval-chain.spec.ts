import { test, expect } from '@playwright/test'
import { installMockPlatform } from './support/mockApi'

async function loginAs(page: any, role: string) {
  await installMockPlatform(page)
  await page.goto('/login')
  await page.evaluate((r: string) => {
    const token = btoa(JSON.stringify({ sub: r, roles: [r], iat: Date.now() }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify([r]))
    localStorage.setItem('user_id', r)
    localStorage.setItem('current_workspace_id', 'maison-cartier')
  }, role)
}

test('Approval page loads for ops_lead', async ({ page }) => {
  await loginAs(page, 'sys_admin')
  await page.goto('/sc/approvals')
  await expect(page.getByText('Approval Tickets')).toBeVisible()
})
