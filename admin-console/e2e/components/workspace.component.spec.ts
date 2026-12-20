import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Workspace & Capability Matrix', () => {
  test('group workspace page is governance-only and exposes no Maison commercial matrix or pricing config', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/workspace')
    await expect(page.getByRole('heading', { name: 'Channels & Boutiques', level: 1 })).toBeVisible()
    await expect(page.locator('main').getByText('Richemont Group').first()).toBeVisible()
    await expect(page.locator('main').getByText('Cartier Maison').first()).toBeVisible()
    await expect(page.getByText('Synthetic').first()).toBeVisible()
    await expect(page.getByText(/Group workspace only displays technical governance/).first()).toBeVisible()
    await expect(page.getByText('Order Creation').first()).toHaveCount(0)
    await expect(page.getByText('payment.currency').first()).toHaveCount(0)
    await expect(page.locator('#brand-filter')).toHaveCount(0)
  })

  test('maison capability matrix keeps localized reasons and effective config after brand/channel changes', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/workspace')
    await expect(page.getByRole('heading', { name: 'Channels & Boutiques', level: 1 })).toBeVisible()
    await expect(page.getByText('Order Creation').first()).toBeVisible()
    const capabilityRow = page.locator('tr', { hasText: 'Order Creation' }).first()
    await capabilityRow.getByRole('button', { name: /Details & source/ }).click()
    await expect(page.getByText('Retail assisted sale requires store scope').first()).toBeVisible()
    await expect(page.getByText('payment.currency').first()).toBeVisible()
    const brandFilter = page.locator('#brand-filter')
    await expect(brandFilter).toBeVisible()
    await brandFilter.selectOption('cartier')
    await expect(page.getByText('Order Creation').first()).toBeVisible()
    const configChannel = page.locator('#config-channel')
    await configChannel.selectOption('retail')
    await expect(page.getByText('security.require_mfa').first()).toBeVisible()
  })
})
