import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Saga governance UI', () => {
  test.beforeEach(async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
  })

  test('lists definitions with server pagination/search and opens version history', async ({ page }) => {
    const requested: string[] = []
    page.on('request', (req) => {
      if (req.url().includes('/admin/api/v1/sagas/definitions')) requested.push(req.url())
    })
    await page.goto('/sc/saga-management')
    await expect(page.getByRole('heading', { name: 'Saga Orchestration Management', level: 1 })).toBeVisible()
    await expect(page.getByText('Place Order').first()).toBeVisible()
    await expect(page.getByText('Payment').first()).toBeVisible()
    await expect(page.getByRole('columnheader', { name: 'Active instances' })).toBeVisible()
    await expect(page.getByText('Trusted quote order flow').first()).toBeVisible()

    const search = page.getByRole('textbox', { name: 'Search by type, name or description...' })
    await search.fill('place')
    await expect.poll(() => requested.some((url) => /[?&]search=place/.test(url))).toBe(true)

    const row = page.locator('tr', { hasText: 'place-order' }).first()
    await row.getByRole('button', { name: 'Version history' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toBeVisible()
    await expect(dialog.getByText('Version history: Place Order')).toBeVisible()
    await expect(dialog.getByText('ACTIVE').first()).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(dialog).toHaveCount(0)
  })

  test('designer opens a definition with governance lifecycle actions', async ({ page }) => {
    await page.goto('/sc/saga-designer?type=place-order')
    await expect(page.getByRole('heading', { name: 'Saga Designer', level: 1 })).toBeVisible()
    await expect(page.getByRole('button', { name: 'Validate', exact: true })).toBeVisible()
    await expect(page.getByRole('button', { name: 'Dry-run', exact: true })).toBeVisible()
    await expect(page.getByRole('button', { name: 'Rollback', exact: true })).toBeVisible()
    await expect(page.getByRole('textbox', { name: 'Saga Name' })).toHaveValue('Place Order')
    await expect(page.getByText(/YAML error/)).toHaveCount(0)
  })
})
