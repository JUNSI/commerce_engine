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
    await page.getByRole('tab', { name: 'Draft editor' }).click()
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
    await page.getByRole('tab', { name: 'Draft editor' }).click()
    await page.getByRole('button', { name: 'Create Draft' }).click()
    await expect(page.getByText(/Draft created/)).toBeVisible()

    await page.getByRole('tab', { name: 'Releases & publishing' }).click()
    const draftRow = page.locator('tbody tr').filter({ hasText: 'REL-NEW-001' }).first()
    // A DRAFT cannot be approved until it has been validated.
    await expect(draftRow.getByRole('button', { name: 'Approve' })).toHaveCount(0)
    await draftRow.getByRole('button', { name: 'Validate' }).click()
    const validatedDraftRow = page.locator('tbody tr').filter({ hasText: 'REL-NEW-001' }).first()
    await expect(validatedDraftRow.getByRole('button', { name: 'Approve' })).toBeVisible()

    await validatedDraftRow.getByRole('button', { name: 'Approve' }).click()
    const dialog = page.getByRole('dialog')
    await dialog.locator('#approval-comment').fill('Reviewed by independent approver')
    await dialog.getByRole('button', { name: 'Approve' }).click()
    await expect(dialog.getByRole('alert')).toContainText(/Separation of duties: the creator cannot approve/)
  })

  test('simulates unsaved editor draft and confirms before resetting editor to active', async ({ page }) => {
    await page.goto('/policy')
    await page.getByRole('tab', { name: 'Draft editor' }).click()
    await page.locator('#policy-gold-rate').fill('12')
    await expect(page.locator('#policy-panel-edit').getByText('Unsaved draft', { exact: true }).first()).toBeVisible()
    await page.getByRole('button', { name: 'Go to simulation' }).click()
    await expect(page.getByRole('tab', { name: 'Simulation' })).toHaveAttribute('aria-selected', 'true')
    await expect(page.locator('#preview-release')).toHaveValue('__EDITOR__')
    await expect(page.getByText('Evaluating current editor content without creating or changing any release.')).toBeVisible()

    await page.locator('#policy-tier').selectOption('gold')
    await page.locator('#policy-sku').fill('RING-001')
    await page.locator('#policy-price').fill('30000')
    await page.getByRole('button', { name: 'Simulate' }).click()
    await expect(page.getByText('UNSAVED_DRAFT').first()).toBeVisible()
    await expect(page.getByText(/INLINE_PREVIEW/).first()).toBeVisible()

    await page.getByRole('tab', { name: 'Draft editor' }).click()
    await page.getByRole('button', { name: 'Reset to active' }).click()
    const resetDialog = page.getByRole('dialog')
    await expect(resetDialog).toContainText('Reset editor to active release?')
    await resetDialog.getByRole('button', { name: 'Cancel' }).click()
    await expect(page.locator('#policy-gold-rate')).toHaveValue('12')
    await page.getByRole('button', { name: 'Reset to active' }).click()
    await page.getByRole('dialog').getByRole('button', { name: 'Confirm' }).click()
    await expect(page.locator('#policy-gold-rate')).toHaveValue('10')
    await expect(page.locator('#preview-release')).toHaveValue('')
  })

  test('approval dialog shows change diff and records multi-level approval progress', async ({ page }) => {
    await page.goto('/policy')
    await page.getByRole('tab', { name: 'Releases & publishing' }).click()
    const row = page.locator('tbody tr', { hasText: 'REL-REVIEW-001' }).first()
    await expect(row).toContainText('Approvals 0/2')
    await row.getByRole('button', { name: 'Approve' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toContainText('Changes vs active release')
    await expect(dialog).toContainText('discount.tiers.gold')
    await expect(dialog).toContainText('Approvals 0/2')
    await dialog.locator('#approval-comment').fill('First independent approval')
    await dialog.getByRole('button', { name: 'Approve' }).click()
    await expect(page.getByText(/Approval recorded for REL-REVIEW-001 \(1\/2\)/)).toBeVisible()
    await expect(row).toContainText('Approvals 1/2')
  })

  test('reject requires a reason, records rejection and allows discarding a release', async ({ page }) => {
    await page.goto('/policy')
    await page.getByRole('tab', { name: 'Releases & publishing' }).click()
    const row = page.locator('tbody tr', { hasText: 'REL-REVIEW-001' }).first()
    await row.getByRole('button', { name: 'Approve' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog.getByRole('button', { name: 'Reject' })).toBeDisabled()
    await dialog.locator('#approval-comment').fill('Discount exceeds approved commercial plan')
    await dialog.getByRole('button', { name: 'Reject' }).click()
    await expect(page.getByText(/Rejected REL-REVIEW-001/)).toBeVisible()
    await expect(row).toContainText('Rejected')
    await expect(row).toContainText('Rejected by sys_admin')

    await row.getByRole('button', { name: 'Details' }).click()
    const drawer = page.getByRole('dialog').filter({ hasText: 'Release REL-REVIEW-001' })
    await expect(drawer).toContainText('Discount exceeds approved commercial plan')
    await expect(drawer).toContainText('Changes vs active release')
    await drawer.getByRole('button', { name: 'Close' }).last().click()

    await row.getByRole('button', { name: 'Discard' }).click()
    const confirm = page.getByRole('dialog')
    await expect(confirm).toContainText('Discard release REL-REVIEW-001?')
    await confirm.getByRole('button', { name: 'Confirm' }).click()
    await expect(row).toContainText('Discarded')
  })
})
