import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from './support/mockApi'

const MAISON_LABELS = [
  'Overview',
  'Transaction Management',
  'Business Operations',
  'Business Policies',
  'Integration',
  'Operations & Trace',
  'System Governance',
]

const EXPECTED_BY_ROLE: Record<string, string[]> = {
  ops: ['Overview', 'Transaction Management', 'Business Operations', 'Operations & Trace'],
  ops_lead: ['Overview', 'Transaction Management', 'Business Operations', 'Business Policies', 'Operations & Trace', 'System Governance'],
  cs: ['Overview', 'Transaction Management', 'Business Operations'],
  cs_ext: ['Overview', 'Transaction Management', 'Business Operations'],
  fin: ['Overview', 'Transaction Management', 'Business Operations', 'Operations & Trace', 'System Governance'],
  ecom_mgr: ['Overview', 'Transaction Management', 'Business Operations', 'Business Policies'],
  risk_rev: ['Overview', 'Transaction Management', 'Business Operations'],
  integrator: ['Overview', 'Integration', 'Operations & Trace', 'System Governance'],
  sys_admin: MAISON_LABELS,
  security: ['Overview', 'Operations & Trace', 'System Governance'],
  auditor: MAISON_LABELS,
  sa: ['Transaction Management'],
}

for (const [role, expected] of Object.entries(EXPECTED_BY_ROLE)) {
  test.describe(`Role: ${role}`, () => {
    test.beforeEach(async ({ page }) => {
      await installMockPlatform(page)
      await loginAsMock(page, role, role === 'sa' ? 'maison-cartier' : 'maison-cartier')
    })

    test('shows only authorized two-space navigation entries', async ({ page }) => {
      await page.goto('/dashboard')
      await expect(page.locator('#workspace-switcher')).toBeVisible()
      const nav = page.locator('nav[aria-label="Navigation"]')
      for (const label of MAISON_LABELS) {
        const item = nav.getByText(label, { exact: true }).first()
        if (expected.includes(label)) {
          await expect(item).toBeVisible()
        } else {
          await expect(item).toHaveCount(0)
        }
      }
      if (role === 'sa') {
        const tradeButton = nav.getByRole('button', { name: 'Transaction Management' })
        await expect(tradeButton).toBeVisible()
        await tradeButton.click()
        await expect(nav.getByRole('link', { name: 'Sales Workspace' })).toBeVisible()
        await expect(nav.getByRole('link', { name: 'Order Management' })).toBeVisible()
        await expect(nav.getByRole('link', { name: 'Payment Management' })).toHaveCount(0)
        await expect(nav.getByRole('link', { name: 'Pending Requests' })).toHaveCount(0)
        await expect(nav.getByText('Business Operations', { exact: true })).toHaveCount(0)
        await expect(nav.getByText('Business Policies', { exact: true })).toHaveCount(0)
      }
      await expect(page.getByRole('heading', { level: 1 })).toContainText('Welcome back')
    })
  })
}

test.describe('Group workspace governance overview', () => {
  test('group navigation is governance-only and overview has no commercial KPIs', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/dashboard')
    const nav = page.locator('nav[aria-label="Navigation"]')
    for (const label of ['Group Overview', 'Maisons', 'Platform Capabilities', 'Integration Hub', 'Operations & Monitoring', 'System Administration']) {
      await expect(nav.getByText(label, { exact: true }).first()).toBeVisible()
    }
    await expect(nav.getByText('Business Operations', { exact: true })).toHaveCount(0)
    await expect(nav.getByText('Transaction Management', { exact: true })).toHaveCount(0)
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Welcome back')
    await expect(page.getByText('Group technical constraints').first()).toBeVisible()
    const body = await page.locator('body').innerText()
    expect(body).not.toContain('Total Orders')
    expect(body).not.toContain('Pending Payment')
    expect(body).not.toContain('Open Tickets')
  })

  test('group direct route to commerce shows restriction instead of Maison data', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/commerce')
    await expect(page.getByText(/Group workspace does not include Maison/)).toBeVisible()
  })

  test('sa role in group workspace keeps group governance menu only', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sa', 'group-richemont')
    await page.goto('/dashboard')
    const nav = page.locator('nav[aria-label="Navigation"]')
    await expect(nav.getByText('Group Overview', { exact: true }).first()).toBeVisible()
    await expect(nav.getByText('Sales Workspace', { exact: true })).toHaveCount(0)
    await expect(nav.getByText('Order Management', { exact: true })).toHaveCount(0)
    await expect(nav.getByText('Transaction Management', { exact: true })).toHaveCount(0)
  })
})
