import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test('platform readiness page renders real aggregate sections and effective access', async ({ page }) => {
  await installMockPlatform(page)
  await loginAsMock(page, 'sys_admin', 'group-richemont')
  await page.goto('/dc/readiness')
  await expect(page.getByRole('heading', { name: 'Platform Readiness', level: 1 })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'External integration readiness & telemetry', level: 2 })).toBeVisible()
  await expect(page.getByText('oms', { exact: true }).first()).toBeVisible()
  await expect(page.getByText('Success 4 · failure 1 · retries 1')).toBeVisible()
  await expect(page.getByText('cursor-ocp-2')).toBeVisible()
  await expect(page.getByText('Commerce sync HTTP 503')).toBeVisible()
  await expect(page.getByText('Stale', { exact: true }).first()).toBeVisible()
  await expect(page.getByText('Notification provider')).toBeVisible()
  await expect(page.getByText('MyAccess staff sync')).toBeVisible()
  await expect(page.getByText('payment-runtime').first()).toBeVisible()

  const effective = page.getByRole('region', { name: 'Current effective access & step-up' })
  await expect(effective.getByText('sys_admin').first()).toBeVisible()
  await expect(effective.getByText('oc:payment:refund').first()).toBeVisible()
  await expect(effective.getByText('7')).toBeVisible()
})

test('platform readiness page handles unavailable integration dependency without fabricating data', async ({ page }) => {
  await installMockPlatform(page)
  await page.route(/\/admin\/api\/v1\/platform\/transformation-readiness$/, async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: '200',
        message: 'success',
        traceId: 'test-trace',
        data: {
          generatedAt: '2026-12-25T10:00:00Z',
          spokes: { available: false, readiness: { available: false, error: 'TIMEOUT' }, telemetry: { available: false, error: 'TIMEOUT' } },
          sync: { available: false, status: 503, error: 'HTTP 503' },
          modules: {},
          events: { runtimes: [], pendingEvents: { pending: 0, failed: 0 } },
          permissions: { highRiskPermissions: [], stepUpPolicy: 'MFA required' },
        },
      }),
    })
  })
  await loginAsMock(page, 'sys_admin', 'group-richemont')
  await page.goto('/dc/readiness')
  await expect(page.getByText('Dependency unavailable').first()).toBeVisible()
  await expect(page.getByText(/Sync status unavailable in this workspace/)).toBeVisible()
  await expect(page.getByText('No spoke readiness data')).toBeVisible()
})

test('permissions page shows effective access panel and risk/step-up metadata', async ({ page }) => {
  await installMockPlatform(page)
  await loginAsMock(page, 'sys_admin', 'group-richemont')
  await page.goto('/sc/permissions')
  const panel = page.getByTestId('effective-access-panel')
  await expect(panel).toBeVisible()
  await expect(panel.getByText('sys_admin').first()).toBeVisible()
  await expect(panel.getByText('MFA verified')).toBeVisible()
  await expect(panel.getByText('oc:payment:refund')).toBeVisible()

  const opsLeadRow = page.locator('tr', { hasText: 'ops_lead' }).first()
  await opsLeadRow.getByRole('button', { name: 'View permissions' }).click()
  const drawer = page.getByRole('dialog')
  await expect(drawer).toBeVisible()
  await expect(drawer.getByText('MFA / step-up').first()).toBeVisible()
  await expect(drawer.getByText('oc:payment:refund').first()).toBeVisible()
})
