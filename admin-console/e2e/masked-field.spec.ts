import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from './support/mockApi'

test('Customer page renders masked PII returned by backend', async ({ page }) => {
  await installMockPlatform(page, { legacyAdminMock: false })
  await loginAsMock(page, 'ops', 'maison-cartier')
  await page.route('**/admin/api/v1/customers*', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: '200',
        message: 'success',
        traceId: 'test-trace',
        data: {
          data: [
            {
              id: 1,
              customerNo: 'CUST-001',
              name: 'Test Client',
              phone: '138****0000',
              email: 't***@example.com',
              tier: 'VIP',
              status: 'ACTIVE',
            },
          ],
          total: 1,
          page: 0,
          size: 10,
          hasNext: false,
        },
      }),
    })
  })

  await page.goto('/oc/customers')
  await expect(page.getByText('Test Client').first()).toBeVisible()
  await expect(page.getByText('138****0000').first()).toBeVisible()
  const body = await page.locator('body').innerText()
  expect(body).not.toContain('13800000000')
})
