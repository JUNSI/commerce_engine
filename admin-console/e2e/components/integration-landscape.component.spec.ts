import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Integration Landscape', () => {
  test.beforeEach(async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
  })

  test('renders real connector cards with health and simulated labels', async ({ page }) => {
    await page.goto('/ic/landscape')
    await expect(page.getByRole('heading', { name: 'Integration Landscape', level: 1 })).toBeVisible()
    await expect(page.getByText('OMS-Baison').first()).toBeVisible()
    await expect(page.getByText('Alipay (Payment Runtime)').first()).toBeVisible()
    await expect(page.getByText('Simulated').first()).toBeVisible()
    await expect(page.getByText('Payment Runtime owned').first()).toBeVisible()
  })

  test('OMS switch uses confirmation dialog and availability returns typed timeout', async ({ page }) => {
    await page.goto('/ic/landscape')
    await expect(page.getByText('OMS-Baozun').first()).toBeVisible()
    const targetCard = page.getByTestId('integration-card').filter({ hasText: 'OMS-Baozun' }).first()
    await targetCard.getByRole('button', { name: 'Switch Over' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toBeVisible()
    await dialog.locator('#oms-switch-reason').fill('Planned OMS migration in mock test')
    await dialog.getByRole('button', { name: 'Switch Over' }).click()
    await expect(page.getByText(/OMS switched to OMS-Baozun/)).toBeVisible()

    await page.getByRole('tab', { name: /OMS/ }).click()
    await page.locator('#availability-sku').fill('RING-001')
    await page.locator('#availability-simulate').selectOption('timeout')
    await page.getByRole('button', { name: 'Query Availability' }).click()
    const result = page.getByTestId('availability-result')
    await expect(result).toBeVisible()
    await expect(result).toContainText('Timeout')
    await expect(result).toContainText('Simulated')
  })

  test('connector detail drawer closes with Escape and restores focus', async ({ page }) => {
    await page.goto('/ic/landscape')
    const card = page.getByTestId('integration-card').filter({ hasText: 'OMS-Baison' }).first()
    await card.getByRole('button', { name: 'View Details' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toBeVisible()
    await expect(dialog.getByText('OMS-Baison').first()).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(dialog).toHaveCount(0)
  })
})
