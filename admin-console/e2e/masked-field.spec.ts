import { test, expect, authState } from './support/ui-fixture'

test.use({ storageState: authState('ops') })

test('MaskedField component renders on customer page', async ({ page }) => {
  await page.goto('/oc/customers')
  await page.waitForTimeout(1000)
  // Verify page title and masked data pattern
  await expect(page.getByRole('heading', { name: 'Order Center (OC)' })).toBeVisible()
  await expect(page.locator('text=***').first()).toBeVisible()
})
