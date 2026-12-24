import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Adapter lifecycle management (enable/disable/retire/restore/bulk)', () => {
  test('disable then enable updates state, requires reason and unhealthy ack', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/ic/landscape?tab=adapters&type=oms')
    const card = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baison', exact: true }) })
      .first()
    await expect(card.getByRole('button', { name: 'Disable', exact: true })).toBeVisible()

    await card.getByRole('button', { name: 'Disable', exact: true }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog.getByText('Disable OMS-Baison')).toBeVisible()
    const confirm = dialog.getByRole('button', { name: 'Disable', exact: true })
    await expect(confirm).toBeDisabled()
    await dialog.getByLabel('Reason (required)').fill('maintenance window')
    await expect(confirm).toBeEnabled()
    await confirm.click()
    await expect(page.getByText('Connector lifecycle updated and audited')).toBeVisible()
    await expect(card.getByRole('button', { name: 'Enable', exact: true })).toBeVisible()

    await card.getByRole('button', { name: 'Enable', exact: true }).click()
    const enableDialog = page.getByRole('dialog')
    const enableConfirm = enableDialog.getByRole('button', { name: 'Enable', exact: true })
    await enableDialog.getByLabel('Reason (required)').fill('back online')
    await expect(enableConfirm).toBeDisabled() // unhealthy ack required
    await enableDialog.getByRole('checkbox').check()
    await expect(enableConfirm).toBeEnabled()
    await enableConfirm.click()
    await expect(card.getByRole('button', { name: 'Disable', exact: true })).toBeVisible()
  })

  test('retire makes connector read-only and restore brings it back', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/ic/landscape?tab=adapters&type=oms')
    const card = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baison', exact: true }) })
      .first()
    await card.getByRole('button', { name: 'Retire', exact: true }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByLabel('Reason (required)').fill('decommission')
    await dialog.getByRole('button', { name: 'Retire', exact: true }).click()
    await expect(card.getByText('Retired', { exact: true }).first()).toBeVisible()
    await expect(card.getByRole('button', { name: 'Configure', exact: true })).toHaveCount(0)
    await expect(card.getByRole('button', { name: 'Restore', exact: true })).toBeVisible()

    await card.getByRole('button', { name: 'Restore', exact: true }).click()
    const restoreDialog = page.getByRole('dialog')
    await restoreDialog.getByLabel('Reason (required)').fill('bring back')
    await restoreDialog.getByRole('button', { name: 'Restore', exact: true }).click()
    await expect(card.getByRole('button', { name: 'Configure', exact: true })).toBeVisible()
  })

  test('bulk disable applies to the filtered set and reports per-connector results', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/ic/landscape?tab=adapters&type=oms')
    await page.getByRole('button', { name: 'Disable filtered' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog.getByText(/Applies to 2 connectors/)).toBeVisible()
    await dialog.getByLabel('Reason (required)').fill('batch maintenance')
    await dialog.getByRole('button', { name: 'Disable', exact: true }).click()
    await expect(page.getByText('Bulk lifecycle: 2 succeeded, 0 failed')).toBeVisible()
  })

  test('lifecycle actions are hidden when flag is off and absent for payment', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/api\/v1\/integrations\/capabilities$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: { probeEnabled: true, simulatorAllowed: true, configApplyEnabled: true, lifecycleEnabled: false, defaultEnvironment: 'non-prod' },
        }),
      })
    })
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/ic/landscape?tab=adapters&type=oms')
    await expect(page.getByRole('button', { name: 'Disable filtered' })).toHaveCount(0)
    const card = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baison', exact: true }) })
      .first()
    await expect(card.getByRole('button', { name: 'Disable', exact: true })).toHaveCount(0)
    await expect(card.getByRole('button', { name: 'Retire', exact: true })).toHaveCount(0)

    await page.goto('/ic/landscape?tab=adapters&type=payment')
    const paymentCard = page.locator('[data-testid="connector-block"]').filter({ hasText: 'Alipay (Payment Runtime)' }).first()
    await expect(paymentCard.getByRole('button', { name: 'Disable', exact: true })).toHaveCount(0)
    await expect(paymentCard.getByRole('button', { name: 'Enable', exact: true })).toHaveCount(0)
  })

  test('group workspace hides lifecycle actions entirely', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/ic/landscape?tab=adapters&type=oms')
    const card = page.locator('[data-testid="connector-block"]').filter({ hasText: 'OMS-Baison' }).first()
    await expect(card.getByRole('button', { name: 'Disable', exact: true })).toHaveCount(0)
    await expect(card.getByRole('button', { name: 'Retire', exact: true })).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Disable filtered' })).toHaveCount(0)
    // Read-only explanation remains reachable via the hint popover; View Details stays available.
    await expect(page.getByRole('button', { name: 'Group workspace — read-only integration view' })).toBeVisible()
    await expect(card.getByRole('button', { name: 'View Details', exact: true })).toBeVisible()
  })

  test('connector monitor page shows lifecycle history', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/ic/landscape?tab=runtime')
    await page.locator('[data-testid="connector-block"] a[href^="/ic/connectors/"]').first().click()
    await expect(page.getByRole('heading', { name: 'Lifecycle history', level: 2 })).toBeVisible()
    await expect(page.getByText('maintenance window')).toBeVisible()
    await expect(page.getByText('back online')).toBeVisible()
  })
})
