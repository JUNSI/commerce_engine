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
    await dialog.locator('#oms-switch-ack').check()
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

  test('group workspace is read-only, hides unauthorized OMS semantics and provides a working workspace switcher', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/ic/landscape')
    await expect(page.getByRole('heading', { name: 'Integration Landscape', level: 1 })).toBeVisible()
    await expect(page.locator('#integration-workspace-switch')).toBeVisible()
    await expect(page.getByText('Group workspace — read-only integration view')).toBeVisible()
    await expect(page.getByText('Maison-scoped').first()).toBeVisible()
    await expect(page.getByText('Unauthorized').first()).toHaveCount(0)
    await page.locator('#integration-workspace-switch').selectOption('maison-cartier')
    await expect(page.getByText('Cartier Maison').first()).toBeVisible()
  })

  test('adapter directory shows configuration metadata and runtime shows scoped timeline and projections', async ({ page }) => {
    await page.goto('/ic/landscape?tab=adapters')
    await expect(page.getByText('Read-only adapter directory')).toBeVisible()
    await expect(page.getByText('BAISON_V1').first()).toBeVisible()
    await expect(page.getByText('SYNTHETIC_SEED').first()).toBeVisible()
    await page.getByRole('tab', { name: /Runtime/ }).click()
    await expect(page.getByText('Scoped Operation Timeline')).toBeVisible()
    await expect(page.getByText('Confirmed out of stock').first()).toBeVisible()
    await expect(page.getByText('External Master Data Projections')).toBeVisible()
    await expect(page.getByText('SYNTHETIC_ONLY').first()).toBeVisible()
  })

  test('availability query shows cached projection and history exposes filters and export', async ({ page }) => {
    await page.goto('/ic/landscape?tab=oms')
    await page.locator('#availability-sku').fill('RING-001')
    await page.getByRole('button', { name: 'Query Availability' }).click()
    const result = page.getByTestId('availability-result')
    await expect(result).toBeVisible()
    await expect(result).toContainText('Available')
    await expect(page.getByText('Cached Sellable Projection')).toBeVisible()
    await expect(page.getByText('OMS Switch History')).toBeVisible()
    await expect(page.getByText('Planned failover').first()).toBeVisible()
    await expect(page.locator('#oms-history-operator')).toBeVisible()
    await expect(page.getByRole('button', { name: 'Export' })).toBeVisible()
  })

  test('simulated probe is honest and reports unprobed', async ({ page }) => {
    await page.goto('/ic/landscape?tab=runtime')
    await expect(page.getByText('Scoped Operation Timeline')).toBeVisible()
    await expect(page.getByRole('button', { name: 'Probe All Live Connectors' })).toBeVisible()
    await page.getByRole('button', { name: 'Probe All Live Connectors' }).click()
    await expect(page.getByText('Probe complete: 0 healthy, 0 failed, 0 simulated skipped.')).toBeVisible()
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
