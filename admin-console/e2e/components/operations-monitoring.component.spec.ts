import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Operations monitoring: list + service detail pages', () => {
  test.beforeEach(async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
  })

  test('monitoring list shows real metric chips and drills into a service detail with back navigation', async ({ page }) => {
    await page.goto('/dc/services')
    await expect(page.getByRole('heading', { name: 'Business Services', level: 1 })).toBeVisible()

    const commerceCard = page
      .locator('div.rounded-md')
      .filter({ has: page.locator('a[href="/dc/services/commerce-runtime"]') })
      .first()
    await expect(commerceCard.getByText('Commerce Runtime', { exact: true })).toBeVisible()
    await expect(commerceCard.getByText('CPU usage 31.0%')).toBeVisible()
    await expect(commerceCard.getByText('Total requests 1,542')).toBeVisible()
    await expect(commerceCard.getByText('Error logs 4')).toBeVisible()
    await expect(commerceCard.getByText('Unresolved DLQ 1')).toBeVisible()

    // Unreachable runtime keeps the probe status card but shows no fabricated metric chips.
    const paymentCard = page
      .locator('div.rounded-md')
      .filter({ has: page.locator('a[href="/dc/services/payment-runtime"]') })
      .first()
    await expect(paymentCard.getByText('Payment Runtime', { exact: true })).toBeVisible()
    await expect(paymentCard.getByText(/CPU usage/)).toHaveCount(0)

    await commerceCard.getByRole('link', { name: 'View monitor' }).click()
    await expect(page).toHaveURL(/\/dc\/services\/commerce-runtime$/)
    await expect(page.getByRole('heading', { name: 'Commerce Runtime', level: 1 })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Health probe', level: 2 })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Resources', level: 2 })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Traffic & errors', level: 2 })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Database pool', level: 2 })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Messaging & failures', level: 2 })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Business volume & failures', level: 2 })).toBeVisible()

    await expect(page.getByText('31.0%', { exact: true })).toBeVisible()
    await expect(page.getByText('1,542', { exact: true })).toBeVisible()
    await expect(page.getByText('2.9 ms', { exact: true })).toBeVisible()
    await expect(page.getByText('Total orders')).toBeVisible()
    await expect(page.getByText('Unavailable: HTTP_403')).toBeVisible()

    await page.getByRole('button', { name: 'Back to list' }).click()
    await expect(page).toHaveURL(/\/dc\/services$/)
    await expect(page.getByRole('heading', { name: 'Business Services', level: 1 })).toBeVisible()
  })

  test('unreachable runtime detail reports the failure reason; infra probe detail explains metric scope', async ({ page }) => {
    await page.goto('/dc/services/payment-runtime')
    await expect(page.getByRole('heading', { name: 'Payment Runtime', level: 1 })).toBeVisible()
    await expect(page.getByText('Runtime metrics unavailable: CONNECTION_REFUSED')).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Resources', level: 2 })).toHaveCount(0)

    await page.goto('/dc/infra')
    await expect(page.getByRole('heading', { name: 'Infrastructure', level: 1 })).toBeVisible()
    await page.locator('a[href="/dc/infra/database"]').first().click()
    await expect(page).toHaveURL(/\/dc\/infra\/database$/)
    await expect(page.getByRole('heading', { name: 'Database', level: 1 })).toBeVisible()
    await expect(page.getByText('Connected').first()).toBeVisible()
    await expect(page.getByText(/infrastructure dependency probe/)).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Resources', level: 2 })).toHaveCount(0)

    await page.getByRole('button', { name: 'Back to list' }).click()
    await expect(page).toHaveURL(/\/dc\/infra$/)
  })

  test('connector monitor page shows probe/operation history, failures and host runtime metrics with back to runtime', async ({ page }) => {
    await page.route(/\/api\/v1\/integrations\/health\/checks/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: [
            { id: 11, connectorId: 'oms-baison', instanceId: 'oms-baison-nonprod', environment: 'non-prod', status: 'unhealthy', source: 'LIVE', reason: 'TIMEOUT', detail: 'Probe timed out', latencyMs: 1500, traceId: 't1', checkedAt: '2026-12-23T09:30:00Z' },
            { id: 12, connectorId: 'oms-baison', instanceId: 'oms-baison-nonprod', environment: 'non-prod', status: 'healthy', source: 'LIVE', reason: 'PROBE_OK', detail: 'OK', latencyMs: 42, traceId: 't2', checkedAt: '2026-12-23T09:00:00Z' },
          ],
        }),
      })
    })
    await page.route(/\/api\/v1\/integrations\/operations/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: [
            { id: 21, connectorId: 'oms-baison', connectorType: 'oms', action: 'probe', status: 'FAILED', operationStatus: 'FAILED', success: false, message: 'Probe failed: connection refused', actor: 'admin', traceId: 't3', operatedAt: '2026-12-23T09:30:00Z' },
            { id: 22, connectorId: 'oms-baison', connectorType: 'oms', action: 'availability', status: 'COMPLETED', success: true, message: 'Confirmed available', actor: 'admin', traceId: 't4', operatedAt: '2026-12-23T09:10:00Z' },
          ],
        }),
      })
    })

    await page.goto('/ic/landscape?tab=runtime')
    const row = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baison', exact: true }) })
      .first()
    await expect(row).toBeVisible()
    await row.getByRole('link', { name: 'Monitor' }).click()
    await expect(page).toHaveURL(/\/ic\/connectors\/oms-baison$/)
    await expect(page.getByRole('heading', { name: 'OMS-Baison', level: 1 })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Failures', level: 2 })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Live probe history', level: 2 })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Connector operation history', level: 2 })).toBeVisible()
    await expect(page.getByRole('heading', { name: /Host runtime/ })).toBeVisible()
    await expect(page.getByText('TIMEOUT', { exact: true }).first()).toBeVisible()
    await expect(page.getByText('Probe failed: connection refused', { exact: true }).first()).toBeVisible()
    await expect(page.getByText('42 ms', { exact: true }).first()).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Resources', level: 3 })).toBeVisible()
    await expect(page.getByText('5.0%', { exact: true }).first()).toBeVisible()

    await page.getByRole('button', { name: 'Back to Runtime & Governance' }).click()
    await expect(page).toHaveURL(/\/ic\/landscape\?tab=runtime$/)
    await expect(page.getByRole('heading', { name: 'Runtime & Governance', level: 1 })).toBeVisible()
  })
})
