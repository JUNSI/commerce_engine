import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Policy Simulator', () => {
  test.beforeEach(async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
  })

  test('simulates policy via API and renders structured result', async ({ page }) => {
    await page.goto('/policy')
    await expect(page.getByRole('heading', { name: 'Policy Simulator', level: 1 })).toBeVisible()
    await expect(page.getByText('REL-ACTIVE-001').first()).toBeVisible()

    await page.locator('#policy-tier').selectOption('gold')
    await page.locator('#policy-price').fill('30000')
    await page.getByRole('button', { name: 'Simulate' }).click()

    await expect(page.getByText('Eligible').first()).toBeVisible()
    await expect(page.getByText('Gold Member Discount').first()).toBeVisible()
    await expect(page.getByText('Channel comparison (preview release)')).toBeVisible()
  })

  test('identifies stale result after input change', async ({ page }) => {
    await page.goto('/policy')
    await page.locator('#policy-tier').selectOption('gold')
    await page.locator('#policy-price').fill('30000')
    await page.getByRole('button', { name: 'Simulate' }).click()
    await expect(page.getByText('Eligible').first()).toBeVisible()

    await page.locator('#policy-tier').selectOption('platinum')
    await expect(page.getByText('Input has changed. Please re-simulate.')).toBeVisible()
  })

  test('draft creation and self-approval rejection are surfaced in localized copy', async ({ page }) => {
    await page.goto('/policy')
    await expect(page.getByText('REL-ACTIVE-001').first()).toBeVisible()
    await page.getByRole('button', { name: 'Create Draft' }).click()
    await expect(page.getByText(/Draft created/)).toBeVisible()

    const draftRow = page.locator('tbody tr').filter({ hasText: 'Draft' }).first()
    await draftRow.getByRole('button', { name: 'Approve' }).click()
    await expect(page.getByText(/Separation of duties: the creator cannot approve/)).toBeVisible()
  })
})
