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
    await page.locator('#policy-sku').fill('RING-001')
    await page.locator('#policy-price').fill('30000')
    await page.getByRole('button', { name: 'Simulate' }).click()

    await expect(page.getByText('Eligible').first()).toBeVisible()
    await expect(page.getByText('Gold Member Discount').first()).toBeVisible()
    await expect(page.getByText('Channel comparison (preview release)')).toBeVisible()
  })

  test('identifies stale result after input change', async ({ page }) => {
    await page.goto('/policy')
    await page.locator('#policy-tier').selectOption('gold')
    await page.locator('#policy-sku').fill('RING-001')
    await page.locator('#policy-price').fill('30000')
    await page.getByRole('button', { name: 'Simulate' }).click()
    await expect(page.getByText('Eligible').first()).toBeVisible()

    await page.locator('#policy-tier').selectOption('platinum')
    await expect(page.getByText('Input has changed. Please re-simulate.')).toBeVisible()
  })

  test('form edits preserve unknown JSON sections such as continuity', async ({ page }) => {
    await page.goto('/policy')
    await expect(page.getByText('REL-ACTIVE-001').first()).toBeVisible()
    await page.getByRole('button', { name: 'Advanced JSON' }).click()
    const json = page.locator('#policy-content')
    await expect(json).toHaveValue(/"continuity"/)
    await page.locator('#policy-max-amount').fill('200000')
    await expect(json).toHaveValue(/"continuity"/)
    await expect(json).toHaveValue(/"maxAmount": 200000/)
    await page.locator('#policy-max-amount').fill('')
    await expect(page.getByText(/Enter a valid amount|Must not exceed Group hard constraint/).first()).toBeVisible()
    await expect(page.getByRole('button', { name: 'Create Draft' })).toBeDisabled()
  })

  test('draft creation, validation and self-approval rejection are surfaced in localized copy', async ({ page }) => {
    await page.goto('/policy')
    await expect(page.getByText('REL-ACTIVE-001').first()).toBeVisible()
    await page.getByRole('button', { name: 'Create Draft' }).click()
    await expect(page.getByText(/Draft created/)).toBeVisible()

    const draftRow = page.locator('tbody tr').filter({ hasText: 'Draft' }).first()
    // A DRAFT cannot be approved until it has been validated.
    await expect(draftRow.getByRole('button', { name: 'Approve' })).toHaveCount(0)
    await draftRow.getByRole('button', { name: 'Validate' }).click()
    const validatedDraftRow = page.locator('tbody tr').filter({ hasText: 'Validated' }).first()
    await expect(validatedDraftRow.getByRole('button', { name: 'Approve' })).toBeVisible()

    await validatedDraftRow.getByRole('button', { name: 'Approve' }).click()
    const dialog = page.getByRole('dialog')
    await dialog.locator('#approval-comment').fill('Reviewed by independent approver')
    await dialog.getByRole('button', { name: 'Approve' }).click()
    await expect(dialog.getByRole('alert')).toContainText(/Separation of duties: the creator cannot approve/)
  })
})
