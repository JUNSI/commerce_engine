import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Operations list pages keep only meaningful summaries', () => {
  test('current-page KPI card strips are removed from campaigns, products, stores and inventory', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })

    const pages: Array<{ route: string; removedLabels: string[] }> = [
      { route: '/oc/campaigns', removedLabels: ['Total Campaigns', 'Campaign GMV', 'Avg check-in rate'] },
      { route: '/oc/products', removedLabels: ['Total Products', 'Stockout SKUs', 'Low stock SKUs'] },
      { route: '/oc/stores', removedLabels: ['Total Stores', 'Pickup enabled'] },
      { route: '/oc/inventory', removedLabels: ['Total SKUs'] },
    ]

    for (const item of pages) {
      await page.goto(item.route)
      await page.waitForLoadState('networkidle')
      await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
      await expect(page.locator('main').getByText(/current page/i)).toHaveCount(0)
      for (const label of item.removedLabels) {
        await expect(page.locator('main').getByText(label, { exact: true })).toHaveCount(0)
      }
    }
  })
})
