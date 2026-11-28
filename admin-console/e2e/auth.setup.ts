import { test as setup, expect } from '@playwright/test'

const ROLES = [
  'ops', 'ops_lead', 'cs', 'cs_ext', 'fin',
  'ecom_mgr', 'risk_rev', 'integrator', 'sys_admin', 'security', 'auditor',
]

for (const role of ROLES) {
  setup(`authenticate as ${role}`, async ({ page }) => {
    await page.goto('/login')
    await page.waitForSelector('input[placeholder="Enter username"]', { timeout: 10000 })
    await page.fill('input[placeholder="Enter username"]', role)
    await page.fill('input[placeholder="Enter password"]', 'any')
    await page.click('button:has-text("Sign In")')

    // Handle MFA for sensitive roles
    if (role === 'sys_admin' || role === 'security') {
      await page.waitForSelector('text=MFA verification required', { timeout: 10000 })
      await page.fill('input[placeholder="Enter 6-digit code"]', '123456')
      await page.click('button:has-text("Verify")')
    }

    await expect(page).toHaveURL(/dashboard/, { timeout: 15000 })
    await page.context().storageState({ path: `e2e/.auth/${role}.json` })
  })
}
