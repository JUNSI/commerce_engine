import { test, expect, type Page } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'
import { expectNoA11yIssues, expectNoHorizontalOverflow } from '../support/a11y'


async function openNavSection(page: Page, name: string) {
  const nav = page.locator('nav[aria-label="Navigation"]')
  const trigger = nav.getByRole('button', { name, exact: true })
  if (await trigger.count()) {
    if ((await trigger.first().getAttribute('aria-expanded')) !== 'true') {
      await trigger.first().click()
    }
  }
}

test.describe('Integration Landscape', () => {
  test.beforeEach(async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
  })

  test('default landing is runtime governance with unified connector rows', async ({ page }) => {
    await page.goto('/ic/landscape')
    await expect(page).toHaveURL(/tab=runtime/)
    await expect(page.getByRole('heading', { name: 'Runtime & Governance', level: 1 })).toBeVisible()
    await expect(page.getByText('OMS-Baison').first()).toBeVisible()
    await expect(page.getByText('Alipay (Payment Runtime)').first()).toBeVisible()
    await expect(page.getByText('Simulated').first()).toBeVisible()
    // Monitoring page is read-only for OMS switching; switching lives in OMS Adapters.
    await expect(page.getByRole('button', { name: 'Switch Over' })).toHaveCount(0)
  })

  test('OMS switch uses confirmation dialog and retired availability tool stays absent', async ({ page }) => {
    await page.goto('/ic/landscape?tab=oms')
    const targetCard = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baozun', exact: true }) })
      .first()
    await expect(targetCard).toBeVisible()
    await expect(targetCard.getByRole('button', { name: 'Switch Over' })).toBeVisible()
    await targetCard.getByRole('button', { name: 'Switch Over' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toBeVisible()
    await dialog.locator('#oms-switch-reason').fill('Planned OMS migration in mock test')
    await dialog.locator('#oms-switch-ack').check()
    await dialog.getByRole('button', { name: 'Switch Over' }).click()
    await expect(page.getByText(/OMS switched to OMS-Baozun/)).toBeVisible()
    const effective = page.getByTestId('adapter-inventory-panel')
    await expect(effective.getByText('OMS-Baozun').first()).toBeVisible()
    await expect(effective.locator('[data-testid="adapter-interface-availability"]')).toContainText('POST /api/inventory/query')
    await expect(effective.locator('[data-testid="adapter-interface-push-baison-status"]')).toContainText('Not wired')

    const nav = page.locator('nav[aria-label="Navigation"]')
    await openNavSection(page, 'Integration')
    await nav.getByRole('link', { name: 'OMS Adapters', exact: true }).click()
    await expect(page).toHaveURL(/tab=oms/)
    await expect(page.locator('#availability-sku')).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Query Availability' })).toHaveCount(0)
  })

  test('integration sidebar has one submenu per adapter type, OMS merges adapters with binding, runtime sits under ops monitoring', async ({ page }) => {
    await page.goto('/ic/landscape')
    const nav = page.locator('nav[aria-label="Navigation"]')
    await expect(nav.getByRole('link', { name: 'Integration Overview', exact: true })).toHaveCount(0)
    await expect(page.getByRole('tablist')).toHaveCount(0)

    await openNavSection(page, 'Integration')
    for (const label of ['OMS Adapters', 'Payment Adapters', 'Channel Adapters', 'Logistics Adapters', 'SAP Adapters', 'CRM Adapters']) {
      await expect(nav.getByRole('link', { name: label, exact: true })).toBeVisible()
    }
    await expect(nav.getByRole('link', { name: 'Adapter Directory', exact: true })).toHaveCount(0)

    await nav.getByRole('link', { name: 'Payment Adapters', exact: true }).click()
    await expect(page).toHaveURL(/tab=adapters&type=payment/)
    await expect(nav.getByRole('link', { name: 'Payment Adapters', exact: true })).toHaveAttribute('aria-current', 'page')
    await expect(page.getByRole('heading', { name: 'Payment Adapters', level: 1 })).toBeVisible()
    await expect(page.getByText('Alipay (Payment Runtime)').first()).toBeVisible()
    await expect(page.getByText('OMS-Baison')).toHaveCount(0)
    await expect(page.locator('#adapter-type-filter')).toHaveCount(0)

    await nav.getByRole('link', { name: 'OMS Adapters', exact: true }).click()
    await expect(page).toHaveURL(/tab=oms/)
    await expect(nav.getByRole('link', { name: 'OMS Adapters', exact: true })).toHaveAttribute('aria-current', 'page')
    await expect(page.getByRole('heading', { name: 'OMS Adapters', level: 1 })).toBeVisible()
    await expect(page.getByText('OMS-Baison').first()).toBeVisible()
    const omsCard = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baison', exact: true }) })
      .first()
    // Card details are collapsed by default and expand on demand.
    await expect(omsCard.getByText('BAISON_V1')).toHaveCount(0)
    const expandToggle = omsCard.locator('button[aria-expanded]').first()
    await expect(expandToggle).toHaveAttribute('aria-expanded', 'false')
    await expandToggle.click()
    await expect(expandToggle).toHaveAttribute('aria-expanded', 'true')
    await expect(page.getByText('BAISON_V1').first()).toBeVisible()
    await expect(page.getByText('sim://oms-baison').first()).toBeVisible()
    await expect(page.getByText('1500 ms').first()).toBeVisible()
    await expect(page.locator('#adapter-type-filter')).toHaveCount(0)

    await openNavSection(page, 'Operations & Monitoring')
    await nav.getByRole('link', { name: 'Runtime & Governance', exact: true }).click()
    await expect(page).toHaveURL(/tab=runtime/)
    await expect(nav.getByRole('link', { name: 'Runtime & Governance', exact: true })).toHaveAttribute('aria-current', 'page')

    await page.goto('/ic/landscape?tab=overview')
    await expect(page).toHaveURL(/tab=runtime/)
  })

  test('group workspace is read-only and page data source switches only this page', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/ic/landscape')
    await expect(page.getByRole('heading', { name: 'Runtime & Governance', level: 1 })).toBeVisible()
    await expect(page.locator('#integration-workspace-switch')).toBeVisible()
    const groupHint = page.getByRole('button', { name: 'Group workspace — read-only integration view' })
    await expect(groupHint).toBeVisible()
    await groupHint.click()
    await expect(page.getByRole('dialog', { name: 'Group workspace — read-only integration view' })).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(page.getByRole('dialog', { name: 'Group workspace — read-only integration view' })).toHaveCount(0)
    await expect(page.getByText('Maison-scoped').first()).toBeVisible()
    await expect(page.getByText('Unauthorized').first()).toHaveCount(0)
    await expect(page.locator('#workspace-switcher')).toHaveValue('group-richemont')
    const platformToken = await page.evaluate(() => localStorage.getItem('access_token'))

    await page.locator('#integration-workspace-switch').selectOption('maison-cartier')
    await expect(page.getByText('This page only', { exact: true })).toBeVisible()
    await expect(
      page.getByText('Showing Cartier Maison data on this page only. The platform workspace remains Richemont Group.'),
    ).toBeVisible()
    await expect(page.locator('#integration-workspace-switch')).toHaveValue('maison-cartier')
    await expect(groupHint).toHaveCount(0)
    await expect(
      page.getByTestId('connector-block').filter({ hasText: 'OMS-Baozun' }).first(),
    ).toBeVisible()
    await expect(page.getByRole('button', { name: 'Switch Over' })).toHaveCount(0)
    // Page-local data source must not switch the platform workspace session.
    await expect(page.locator('#workspace-switcher')).toHaveValue('group-richemont')
    expect(await page.evaluate(() => localStorage.getItem('current_workspace_id'))).toBe('group-richemont')
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBe(platformToken)

    await page.locator('#integration-workspace-switch').selectOption('__platform__')
    await expect(groupHint).toBeVisible()
    await expect(page.locator('#workspace-switcher')).toHaveValue('group-richemont')

    // Group runtime view is a concise governance summary: no Maison-only empty sections or probe actions.
    const nav = page.locator('nav[aria-label="Navigation"]')
    await nav.getByRole('link', { name: 'Runtime & Governance', exact: true }).click()
    await expect(page).toHaveURL(/tab=runtime/)
    await expect(page.getByText('Group governance overview')).toBeVisible()
    await expect(page.getByText('Needs attention')).toHaveCount(0)
    await expect(page.getByText('Scoped Operation Timeline')).toHaveCount(0)
    await expect(page.getByText('Recent Live Probe Results')).toHaveCount(0)
    await expect(page.getByText('External Master Data Projections')).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Probe All Live Adapters' })).toHaveCount(0)
    await expect(page.locator('#runtime-connector-health article')).toHaveCount(3)

    await page.goto('/ic/landscape?tab=oms')
    await expect(page.getByTestId('adapter-inventory-panel')).toContainText('Group workspace is read-only')
    await expect(page.getByRole('button', { name: 'Switch Over' })).toHaveCount(0)
  })

  test('adapter directory shows configuration metadata and runtime shows scoped timeline and projections', async ({ page }) => {
    await page.goto('/ic/landscape?tab=adapters')
    const dirHint = page.getByRole('button', { name: 'Read-only adapter directory' })
    await expect(dirHint).toBeVisible()
    await dirHint.click()
    await expect(page.getByRole('dialog', { name: 'Read-only adapter directory' })).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(page.getByText('BAISON_V1')).toHaveCount(0)
    const firstCard = page.locator('[data-testid="connector-block"]').first()
    await firstCard.locator('button[aria-expanded]').first().click()
    await expect(page.getByText('BAISON_V1').first()).toBeVisible()
    await expect(page.getByText('sim://oms-baison').first()).toBeVisible()
    await expect(page.getByText('SYNTHETIC_SEED').first()).toBeVisible()
    const nav = page.locator('nav[aria-label="Navigation"]')
    await openNavSection(page, 'Operations & Monitoring')
    await nav.getByRole('link', { name: 'Runtime & Governance', exact: true }).click()
    await expect(page).toHaveURL(/tab=runtime/)
    await expect(page.getByText('Runtime health summary')).toBeVisible()
    await expect(page.getByText('Adapter health')).toBeVisible()
    await expect(page.locator('#runtime-connector-health article')).toHaveCount(3)
    await expect(page.locator('#runtime-connector-health article').filter({ hasText: 'OMS-Baison' }).first()).toBeVisible()
    await expect(page.locator('#runtime-connector-health article').filter({ hasText: 'Alipay (Payment Runtime)' }).first()).toBeVisible()
    await expect(page.getByText('SIMULATED_UNPROBED')).toHaveCount(0)
    await page.getByRole('button', { name: /Recent activity/ }).click()
    await expect(page.getByText('Scoped Operation Timeline')).toBeVisible()
    await expect(page.getByText('Confirmed out of stock').first()).toBeVisible()
    const masterDataToggle = page.getByRole('button', { name: /External Master Data Projections/ })
    await expect(masterDataToggle).toHaveAttribute('aria-expanded', 'false')
    await expect(page.getByText('SYNTHETIC_ONLY').first()).toBeVisible()
    await masterDataToggle.click()
    await expect(masterDataToggle).toHaveAttribute('aria-expanded', 'true')
    await expect(page.getByText('product', { exact: true })).toBeVisible()

    const runtimeCard = page.locator('#runtime-connector-health article').filter({ hasText: 'OMS-Baison' }).first()
    await runtimeCard.getByRole('button', { name: 'View Details' }).click()
    const drawer = page.getByRole('dialog')
    await expect(drawer).toBeVisible()
    await expect(drawer.getByText('SIMULATED_UNPROBED').first()).toBeVisible()
    await expect(drawer.getByText('sim://oms-baison').first()).toBeVisible()
    await expect(drawer.getByText('1500 ms').first()).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(drawer).toHaveCount(0)
  })

  test('current effective OMS panel, interface inventory and switch history surface real configuration', async ({ page }) => {
    await page.goto('/ic/landscape?tab=oms')
    await expect(page.locator('#availability-sku')).toHaveCount(0)
    await expect(page.getByText('Cached Sellable Projection')).toHaveCount(0)
    // Switch lives on the OMS cards; the old binding table is gone.
    await expect(page.getByRole('heading', { name: 'OMS Binding & Switching', level: 2 })).toHaveCount(0)
    const boundCard = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baison', exact: true }) })
      .first()
    await expect(boundCard).toHaveAttribute('aria-current', 'true')
    await expect(boundCard).toHaveClass(/bg-status-info-bg/)
    await expect(boundCard.getByRole('button', { name: 'Switch Over' })).toHaveCount(0)
    const targetCard = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baozun', exact: true }) })
      .first()
    await expect(targetCard.getByRole('button', { name: 'Switch Over' })).toBeVisible()

    const effective = page.getByTestId('adapter-inventory-panel')
    await expect(page.getByRole('heading', { name: 'Current Effective OMS' })).toHaveCount(0)
    await expect(effective.getByRole('heading', { name: 'Integration API inventory', level: 2 })).toBeVisible()
    await expect(effective).toContainText('Based on the current effective OMS: OMS-Baison · BAISON / BAISON_V1')
    await expect(effective.locator('[data-testid="adapter-interface-availability"]')).toContainText('Passthrough')
    await expect(effective.locator('[data-testid="adapter-interface-availability"]')).toContainText('POST /api/inventory/stock')
    await expect(effective.locator('[data-testid="adapter-interface-health-probe"]')).toContainText('Active request')
    await expect(effective.locator('[data-testid="adapter-interface-order-handoff"]')).toContainText('Legacy compat')
    await expect(effective.locator('[data-testid="adapter-interface-push-baison-status"]')).toContainText('OMS push')
    await expect(effective.locator('[data-testid="adapter-interface-push-baison-status"]')).toContainText('Wired')
    await expect(effective.locator('[data-testid="adapter-interface-push-handoff-accepted"]')).toContainText('Contract only')
    await expect(effective.locator('[data-testid="adapter-interface-sellable-projection"]')).toContainText('Local projection')
    await expect(effective.locator('[data-testid="adapter-interface-fapiao-passthrough"]')).toContainText('Fapiao service passthrough to OMS')
    await expect(effective.locator('[data-testid="adapter-interface-fapiao-passthrough"]')).toContainText('Not wired')
    await expect(effective.locator('[data-testid="adapter-interface-fapiao-query"]')).toContainText('Platform invoice query (read-only)')
    await expect(effective.locator('[data-testid="adapter-interface-fapiao-query"]')).toContainText('Contract only')

    await effective.getByRole('button', { name: /OMS push/ }).click()
    await expect(effective.locator('[data-category="push"]')).toHaveCount(4)
    await expect(effective.locator('[data-category="passthrough"]')).toHaveCount(0)
    await effective.getByRole('button', { name: /^All/ }).click()
    await expect(effective.locator('[data-category="passthrough"]')).toHaveCount(2)

    // Switch history is collapsed by default and expands on demand.
    const historyToggle = page.getByRole('button', { name: /OMS Switch History/ })
    await expect(historyToggle).toHaveAttribute('aria-expanded', 'false')
    await historyToggle.click()
    await expect(historyToggle).toHaveAttribute('aria-expanded', 'true')
    await expect(page.getByText('Planned failover').first()).toBeVisible()
    await expect(page.locator('#oms-history-operator')).toBeVisible()
    await expect(page.getByRole('button', { name: 'Export' })).toBeVisible()
  })

  test('adapter interface rows link to Developer Center API and Event catalogs with deep search', async ({ page }) => {
    await page.goto('/ic/landscape?tab=oms')
    const panel = page.getByTestId('adapter-inventory-panel')
    await expect(panel.getByRole('heading', { name: 'Integration API inventory', level: 2 })).toBeVisible()
    const apiRow = panel.locator('[data-testid="adapter-interface-availability"]')
    const apiLink = apiRow.getByRole('link', { name: /Open Real-time availability query in Developer Center/ })
    await expect(apiLink).toHaveAttribute('href', /\/devportal\/apis\?query=%2Fapi%2Fv1%2Finventory%2Favailability/)
    const eventRow = panel.locator('[data-testid="adapter-interface-push-handoff-accepted"]')
    const eventLink = eventRow.getByRole('link', { name: /Open Handoff accepted event in Developer Center/ })
    await expect(eventLink).toHaveAttribute('href', /\/devportal\/events\?query=oms\.handoff\.accepted/)

    await apiLink.click()
    await expect(page).toHaveURL(/\/devportal\/apis\?query=%2Fapi%2Fv1%2Finventory%2Favailability/)
    await expect(page.getByText('Integration Adapter APIs').first()).toBeVisible()
    await expect(page.getByText('Real-time availability query · OMS').first()).toBeVisible()

    await page.goto('/ic/landscape?tab=oms')
    const returns = page.getByTestId('adapter-inventory-panel')
    await returns.locator('[data-testid="adapter-interface-push-handoff-accepted"]')
      .getByRole('link', { name: /Open Handoff accepted event in Developer Center/ }).click()
    await expect(page).toHaveURL(/\/devportal\/events\?query=oms\.handoff\.accepted/)
    await expect(page.getByText('oms.handoff.accepted').first()).toBeVisible()
  })

  test('other adapter type pages expose effective highlighting and truthful interface inventories', async ({ page }) => {
    await installMockPlatform(page, { includeAllAdapterTypes: true })
    await loginAsMock(page, 'sys_admin', 'maison-cartier')

    const cases: Array<{
      type: string
      heading: string
      highlighted: boolean
      count: number
      context: string
      rowId: string
      rowText: string
    }> = [
      { type: 'payment', heading: 'Alipay (Payment Runtime)', highlighted: true, count: 4, context: 'Based on the current effective Payment: Alipay (Payment Runtime)', rowId: 'payment-attempt', rowText: 'CE → External' },
      { type: 'channel', heading: 'Tmall', highlighted: true, count: 7, context: 'Based on the current effective Channel: Tmall', rowId: 'channel-order-handoff', rowText: 'Capability only (not wired)' },
      { type: 'logistics', heading: 'SF Express', highlighted: true, count: 5, context: 'Based on the current effective Logistics: SF Express', rowId: 'logi-route-callback', rowText: 'Not wired' },
      { type: 'sap', heading: 'SAP-PO', highlighted: true, count: 6, context: 'Based on the current effective SAP: SAP-PO', rowId: 'sap-master-sales-context', rowText: 'Local projection' },
      { type: 'crm', heading: 'Webpower', highlighted: false, count: 7, context: 'Based on the current effective CRM: No enabled adapter', rowId: 'crm-contact-sync', rowText: 'Inactive' },
    ]
    for (const item of cases) {
      await page.goto(`/ic/landscape?tab=adapters&type=${item.type}`)
      const card = page
        .locator('[data-testid="connector-block"]')
        .filter({ has: page.getByRole('heading', { name: item.heading, exact: true }) })
        .first()
      await expect(card).toBeVisible()
      if (item.highlighted) {
        await expect(card).toHaveAttribute('aria-current', 'true')
        await expect(card).toHaveClass(/bg-status-info-bg/)
      } else {
        await expect(card).not.toHaveAttribute('aria-current', 'true')
      }
      const panel = page.getByTestId('adapter-inventory-panel')
      await expect(panel.getByRole('heading', { name: 'Integration API inventory', level: 2 })).toBeVisible()
      await expect(panel).toContainText(item.context)
      await expect(panel.locator('tbody tr')).toHaveCount(item.count)
      await expect(panel.locator(`[data-testid="adapter-interface-${item.rowId}"]`)).toContainText(item.rowText)
    }
  })

  test('simulated probe is honest and reports unprobed', async ({ page }) => {
    await page.goto('/ic/landscape?tab=runtime')
    await page.getByRole('button', { name: /Recent activity/ }).click()
    await expect(page.getByText('Scoped Operation Timeline')).toBeVisible()
    await expect(page.getByRole('button', { name: 'Probe All Live Adapters' })).toBeVisible()
    await page.getByRole('button', { name: 'Probe All Live Adapters' }).click()
    await expect(page.getByText('Probe complete: 0 healthy, 0 failed, 0 simulated skipped.')).toBeVisible()
  })

  test('connector detail drawer closes with Escape and restores focus', async ({ page }) => {
    await page.goto('/ic/landscape')
    const card = page.locator('#runtime-connector-health article').filter({ hasText: 'OMS-Baison' }).first()
    await card.getByRole('button', { name: 'View Details' }).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toBeVisible()
    await expect(dialog.getByText('OMS-Baison').first()).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(dialog).toHaveCount(0)
  })

  test('runtime tab shows spoke readiness with mode badges and fail-closed warning', async ({ page }) => {
    await page.goto('/ic/landscape?tab=runtime')
    const toggle = page.getByRole('button', { name: /Spoke readiness/ })
    await expect(toggle).toBeVisible()
    await expect(toggle).toHaveAttribute('aria-expanded', 'false')
    await expect(toggle).toContainText('Fail-closed 1')
    await toggle.click()
    await expect(toggle).toHaveAttribute('aria-expanded', 'true')
    const panel = page.locator('#runtime-spoke-readiness-panel')
    await expect(panel).toBeVisible()
    // All six contract spokes are rendered from the API payload.
    for (const key of ['oms', 'crm', 'ocp', 'carrier', 'fapiao', 'marketplace2']) {
      await expect(panel.locator(`[data-testid="spoke-row-${key}"]`)).toBeVisible()
    }
    await expect(panel.locator('[data-testid="spoke-row-oms"]')).toContainText('Simulated')
    await expect(panel.locator('[data-testid="spoke-row-crm"]')).toContainText('Disabled')
    const ocpRow = panel.locator('[data-testid="spoke-row-ocp"]')
    await expect(ocpRow).toContainText('Live')
    await expect(ocpRow).toContainText('Not configured')
    await expect(ocpRow).toContainText('Live not configured — fail-closed')
    await expect(panel.locator('[data-testid="spoke-row-marketplace2"]')).toContainText('Configured')
    // Module flag chips come from module-availability and default to closed.
    await expect(panel.getByText('Notifications · Off')).toBeVisible()
    await expect(panel.getByText('Extended channels · Off')).toBeVisible()
    await expect(panel.getByText('PSP live · Off')).toBeVisible()
    await expect(panel.getByText('Social login · Off')).toBeVisible()
  })

  test('spoke readiness failure shows error and retry without fabricated rows', async ({ page }) => {
    let spokesDown = true
    await page.route(/\/api\/v1\/integrations\/spokes$/, async (route) => {
      if (spokesDown) {
        await route.fulfill({
          status: 500,
          contentType: 'application/json',
          body: JSON.stringify({ code: 'IC-500', message: 'spoke readiness unavailable' }),
        })
      } else {
        await route.fallback()
      }
    })
    await page.goto('/ic/landscape?tab=runtime')
    await page.getByRole('button', { name: /Spoke readiness/ }).click()
    const panel = page.locator('#runtime-spoke-readiness-panel')
    await expect(panel.getByRole('alert')).toBeVisible()
    await expect(panel.locator('table')).toHaveCount(0)
    spokesDown = false
    await panel.getByRole('button', { name: 'Retry' }).click()
    await expect(panel.locator('[data-testid="spoke-row-ocp"]')).toBeVisible()
    await expect(panel.getByRole('alert')).toHaveCount(0)
  })

  test('module flag chips reflect enabled platform modules', async ({ page }) => {
    await installMockPlatform(page, { moduleOverrides: { notification: true, channelsExtended: true, pspLive: true } })
    await page.goto('/ic/landscape?tab=runtime')
    await page.getByRole('button', { name: /Spoke readiness/ }).click()
    const panel = page.locator('#runtime-spoke-readiness-panel')
    await expect(panel.getByText('Notifications · On')).toBeVisible()
    await expect(panel.getByText('Extended channels · On')).toBeVisible()
    await expect(panel.getByText('PSP live · On')).toBeVisible()
    await expect(panel.getByText('Social login · Off')).toBeVisible()
  })

  test('spoke readiness panel is accessible and does not overflow on mobile', async ({ page }) => {
    await page.goto('/ic/landscape?tab=runtime')
    await page.getByRole('button', { name: /Spoke readiness/ }).click()
    await expect(page.locator('#runtime-spoke-readiness-panel table')).toBeVisible()
    await expectNoA11yIssues(page, 'runtime spoke readiness')
    for (const width of [360, 390, 768, 1280]) {
      await page.setViewportSize({ width, height: 900 })
      await page.waitForTimeout(80)
      await expectNoHorizontalOverflow(page, `runtime spoke readiness @${width}`)
    }
  })

  test('directory and runtime share one connector row grammar and status label', async ({ page }) => {
    await page.goto('/ic/landscape?tab=adapters')
    const dirBlock = page.locator('article').filter({ hasText: 'OMS-Baison' }).first()
    await expect(dirBlock).toBeVisible()
    const dirStatus = await dirBlock.locator('span').filter({ hasText: 'Sample · Unprobed' }).first().innerText()
    await page.goto('/ic/landscape?tab=runtime')
    const runBlock = page.locator('#runtime-connector-health article').filter({ hasText: 'OMS-Baison' }).first()
    await expect(runBlock).toBeVisible()
    const runStatus = await runBlock.locator('span').filter({ hasText: 'Sample · Unprobed' }).first().innerText()
    expect(runStatus).toBe(dirStatus)
    await expect(page.getByRole('button', { name: /Legacy adapter service probes/ })).toBeVisible()
  })
})
