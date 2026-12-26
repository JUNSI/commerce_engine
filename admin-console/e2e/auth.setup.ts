import { test as setup, expect } from '@playwright/test'

const ROLES = [
  'ops', 'ops_lead', 'cs', 'cs_ext', 'fin',
  'ecom_mgr', 'risk_rev', 'integrator', 'sys_admin', 'security', 'auditor',
]

for (const role of ROLES) {
  setup(`authenticate as ${role}`, async ({ page }) => {
    await page.goto('/login')
    await page.locator('input').nth(0).fill(role)
    await page.locator('input').nth(1).fill('local-dev')
    await page.locator('button[type="submit"]').click()

    await expect(page).toHaveURL(/\/(dashboard|commerce)/, { timeout: 15000 })
    await expect(page.locator('#workspace-switcher')).toBeVisible({ timeout: 15000 })
    await page.context().storageState({ path: `e2e/.auth/${role}.json` })
  })
}
