import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Workspace & Capability Matrix', () => {
  test.beforeEach(async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
  })

  test('renders workspace governance page with real API-backed cards and capability matrix', async ({ page }) => {
    await page.goto('/workspace')
    await expect(page.getByRole('heading', { name: 'Workspace', level: 1 })).toBeVisible()
    await expect(page.locator('main').getByText('Richemont Group').first()).toBeVisible()
    await expect(page.locator('main').getByText('Cartier Maison').first()).toBeVisible()
    await expect(page.getByText('Synthetic').first()).toBeVisible()

    // Capability matrix with localized reason mapping
    await expect(page.getByText('Order Creation').first()).toBeVisible()
    await expect(page.getByText('Retail assisted sale requires store scope').first()).toBeVisible()

    // Effective configuration with lock state and source
    await expect(page.getByText('payment.currency').first()).toBeVisible()
    await expect(page.getByText(/Group manages technical/).first()).toBeVisible()
  })

  test('brand filter reloads capabilities and effective config stays readable', async ({ page }) => {
    await page.goto('/workspace')
    await expect(page.getByRole('heading', { name: 'Workspace', level: 1 })).toBeVisible()
    const brandFilter = page.locator('#brand-filter')
    await expect(brandFilter).toBeVisible()
    await brandFilter.selectOption('cartier')
    await expect(page.getByText('Order Creation').first()).toBeVisible()
    const configChannel = page.locator('#config-channel')
    await configChannel.selectOption('retail')
    await expect(page.getByText('security.require_mfa').first()).toBeVisible()
  })
})
