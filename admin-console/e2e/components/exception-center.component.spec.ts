import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

const envelope = (data: any) => JSON.stringify({ code: '200', message: 'success', traceId: 'test-trace', data })

test('exception operations workbench lists exceptions, reconciliation work items and notification failures', async ({ page }) => {
  await installMockPlatform(page)
  await page.route(/\/admin\/api\/v1\/exceptions\/summary$/, (route) => route.fulfill({
    status: 200, contentType: 'application/json',
    body: envelope({ total: 3, byType: { DLQ: 1, RECONCILIATION: 1, SYNC_FAILURE: 1 }, bySeverity: { HIGH: 2 }, sources: { dlq: { available: true, count: 1 } } }),
  }))
  await page.route(/\/admin\/api\/v1\/exceptions\?/, (route) => route.fulfill({
    status: 200, contentType: 'application/json',
    body: envelope({
      data: [
        { id: 'DLQ-1', type: 'DLQ', status: 'OPEN', severity: 'HIGH', title: 'Dead-letter event order.sync.failed.v1', externalRef: 'evt-1', orderNo: 'ORD-1', detail: 'mock failure', availableActions: ['replay', 'skip', 'manual'] },
        { id: 'RECW-1', type: 'RECONCILIATION', status: 'OPEN', severity: 'HIGH', title: 'INVENTORY STATUS_MISMATCH', externalRef: 'IR-1', orderNo: 'ORD-2', detail: 'local vs OMS mismatch', availableActions: ['retry', 'ignore', 'close'] },
      ],
      total: 2, page: 0, size: 100,
      sources: { dlq: { available: true, count: 1 }, sync: { available: true, count: 1 }, notifications: { available: true, count: 1 } },
    }),
  }))
  await page.route(/\/admin\/api\/v1\/exceptions\/actions$/, (route) => route.fulfill({
    status: 200, contentType: 'application/json', body: envelope({ type: 'DLQ', id: 'DLQ-1', action: 'skip', result: {} }),
  }))
  await page.route(/\/admin\/api\/v1\/reconciliation\/work-items\?/, (route) => route.fulfill({
    status: 200, contentType: 'application/json',
    body: envelope({
      data: [{ id: 11, workItemNo: 'RECW-ABC123', domain: 'INVENTORY', discrepancyType: 'STATUS_MISMATCH', status: 'OPEN', externalRef: 'IR-1', orderNo: 'ORD-2', reason: 'Detected by inventory-reconcile', severity: 'HIGH' }],
      total: 1, page: 0, size: 100,
    }),
  }))
  await page.route(/\/admin\/api\/v1\/reconciliation\/summary$/, (route) => route.fulfill({
    status: 200, contentType: 'application/json', body: envelope({ total: 1, open: 1, byStatus: { OPEN: 1 }, byDomain: { INVENTORY: 1 } }),
  }))
  await page.route(/\/admin\/api\/v1\/reconciliation\/work-items\/\d+\/close$/, (route) => route.fulfill({
    status: 200, contentType: 'application/json', body: envelope({ id: 11, workItemNo: 'RECW-ABC123', status: 'CLOSED' }),
  }))
  await page.route(/\/api\/v1\/notifications\/ops\/summary$/, (route) => route.fulfill({
    status: 200, contentType: 'application/json',
    body: envelope({
      failedCount: 1, sentCount: 3, pendingCount: 0, preferenceCount: 2,
      failed: [{ notificationNo: 'NTF-1', channel: 'email', recipientMasked: 'c***@example.invalid', status: 'FAILED', failureReason: 'provider down' }],
      generatedAt: '2026-12-25T10:00:00Z',
    }),
  }))

  await loginAsMock(page, 'sys_admin', 'group-richemont')
  await page.goto('/sc/exceptions')
  await expect(page.getByRole('heading', { name: 'Exception Operations Center', level: 1 })).toBeVisible()
  await expect(page.getByText('Dead-letter event order.sync.failed.v1')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Skip' })).toBeVisible()

  await page.getByRole('tab', { name: 'Reconciliation Work Items' }).click()
  await expect(page.getByText('RECW-ABC123')).toBeVisible()
  await expect(page.getByText('Run reconciliation:')).toBeVisible()
  await page.getByRole('button', { name: 'Close' }).click()

  await page.getByRole('tab', { name: 'Notification Operations' }).click()
  await expect(page.getByText('NTF-1')).toBeVisible()
  await expect(page.getByText('Failed deliveries')).toBeVisible()
})

test('exception center reports unavailable sources without fabricating data', async ({ page }) => {
  await installMockPlatform(page)
  await page.route(/\/admin\/api\/v1\/exceptions\/summary$/, (route) => route.fulfill({
    status: 200, contentType: 'application/json', body: envelope({ total: 0, byType: {}, sources: {} }),
  }))
  await page.route(/\/admin\/api\/v1\/exceptions\?/, (route) => route.fulfill({
    status: 200, contentType: 'application/json',
    body: envelope({ data: [], total: 0, page: 0, size: 100, sources: { sync: { available: false, error: 'TIMEOUT' }, notifications: { available: false, error: 'HTTP 503' } } }),
  }))
  await loginAsMock(page, 'sys_admin', 'group-richemont')
  await page.goto('/sc/exceptions')
  await expect(page.getByText('No open exceptions')).toBeVisible()
  await expect(page.getByText('sync: unavailable')).toBeVisible()
  await expect(page.getByText('notifications: unavailable')).toBeVisible()
})
