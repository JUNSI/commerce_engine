import { test, expect, type Page, type Route } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

async function fulfillResult(route: Route, data: unknown) {
  await route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ code: '200', message: 'success', data, traceId: 'premium-test' }),
  })
}

async function installOrders(page: Page) {
  await page.route(/\/admin\/api\/v1\/orders(\?|$)/, async (route) => {
    if (route.request().method() !== 'GET') return route.fallback()
    await fulfillResult(route, {
      data: [
        {
          id: 701,
          orderNo: 'ORD-UI-001',
          status: 'DRAFT',
          riskDecision: 'PASS',
          paymentStatus: 'UNPAID',
          channel: 'web',
          customerId: 313234638789078000,
          totalAmount: 12000,
          currency: 'CNY',
          createdAt: '2026-12-20T11:39:00Z',
          storeCode: 'WEB-CARTIER',
        },
      ],
      total: 1,
      page: 0,
      size: 10,
      hasNext: false,
    })
  })
}

test.describe('Premium quiet-luxury UI grammar', () => {
  test('workspace page follows unified panel, typography and progressive disclosure rules', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/workspace')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Channels & Boutiques')
    await expect(page.getByText('Workspace', { exact: true }).first()).toBeVisible()

    const styles = await page.evaluate(() => {
      const h1 = document.querySelector('header h1') as HTMLElement
      const panel = document.querySelector('#capabilities') as HTMLElement
      const panelTitle = panel?.querySelector('h2') as HTMLElement
      const current = document.querySelector('main article[aria-current="true"]') as HTMLElement
      return {
        h1Font: getComputedStyle(h1).fontFamily,
        h1Size: getComputedStyle(h1).fontSize,
        panelRadius: getComputedStyle(panel).borderTopLeftRadius,
        panelTitleFont: getComputedStyle(panelTitle).fontFamily,
        panelTitleSize: getComputedStyle(panelTitle).fontSize,
        panelTitleWeight: getComputedStyle(panelTitle).fontWeight,
        panelTitleColor: getComputedStyle(panelTitle).color,
        selectedRadius: getComputedStyle(current).borderTopLeftRadius,
        selectedBorder: getComputedStyle(current).borderTopColor,
      }
    })
    expect(styles.h1Font).toContain('Source Serif 4')
    expect(styles.h1Size).toBe('20px')
    expect(styles.panelRadius).toBe('6px')
    expect(styles.panelTitleFont).toContain('IBM Plex Sans')
    expect(styles.panelTitleSize).toBe('16px')
    expect(styles.panelTitleWeight).toBe('600')
    expect(styles.panelTitleColor).toBe('rgb(27, 40, 54)')
    expect(styles.selectedRadius).toBe('6px')
    expect(styles.selectedBorder).toBe('rgb(139, 120, 83)')
    expect(await page.locator('main .rounded-xl').count()).toBe(0)

    // Capability matrix uses info-button expansion instead of per-row link paragraphs and duplicated legend
    const capabilityPanel = page.locator('#capabilities')
    await expect(capabilityPanel.locator('details')).toHaveCount(0)
    const capabilityRow = capabilityPanel.locator('tbody tr', { hasText: 'Order Creation' }).first()
    const infoButton = capabilityRow.getByRole('button', { name: /Details & source/ })
    await expect(infoButton).toHaveAttribute('aria-expanded', 'false')
    await infoButton.click()
    await expect(infoButton).toHaveAttribute('aria-expanded', 'true')
    await expect(capabilityPanel.getByText('Retail assisted sale requires store scope').first()).toBeVisible()

    // Effective configuration collapses to 4 data columns (plus disclosure) with details on demand
    const configPanel = page.getByRole('heading', { name: 'Effective configuration' }).locator('xpath=ancestor::section[1]')
    const headers = await configPanel.locator('thead th').allTextContents()
    expect(headers).toEqual(['Details', 'Config key', 'Effective value', 'Scope', 'Status'])
    expect(headers.join(' ')).not.toContain('Locked')
    expect(headers.join(' ')).not.toContain('Version')
    const detailsButton = configPanel.getByRole('button', { name: 'Details security.require_mfa' })
    await detailsButton.click()
    const expanded = page.locator('#config-detail-security-require-mfa')
    await expect(expanded).toBeVisible()
    await expect(expanded).toContainText('v1')
    await expect(expanded).toContainText('GROUP')
    await expect(expanded).toContainText('Group security hard constraint: MFA is required')
  })

  test('orders page uses integrated panel toolbar/table/footer, inline status grammar and header CTA', async ({ page }) => {
    await installMockPlatform(page)
    await installOrders(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/oc/orders')

    await expect(page).toHaveURL(/\/commerce\?tab=orders$/)
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Orders & Drafts')
    await expect(page.getByRole('tab', { name: 'Orders & Drafts' })).toHaveAttribute('aria-selected', 'true')
    await expect(page.getByRole('button', { name: 'Create order in Sales Workspace' })).toHaveCount(1)
    await expect(page.getByRole('button', { name: 'Refresh' })).toHaveCount(0)

    const table = page.locator('main table')
    await expect(table.getByRole('rowheader').or(table.locator('thead th')).filter({ hasText: 'Payment status' }).first()).toBeVisible()
    await expect(table.locator('thead')).toContainText('Payment status')
    await expect(table.locator('thead')).not.toContainText('legacy')
    const row = table.locator('tbody tr', { hasText: 'ORD-UI-001' })
    await expect(row).toContainText('Web')
    await expect(row).toContainText('12,000')
    // Three status cells (order, risk, payment) all use the same dot + label inline grammar
    await expect(row.locator('.rounded-full')).toHaveCount(3)
    const amountHeader = table.locator('thead th', { hasText: 'Amount' })
    await expect(amountHeader).toHaveClass(/text-right/)
    const nav = page.getByRole('navigation', { name: 'Pagination' })
    await expect(nav).toBeVisible()
    const radius = await page.locator('main .overflow-hidden.rounded-md').first().evaluate((el) => getComputedStyle(el).borderTopLeftRadius)
    expect(radius).toBe('6px')
  })

  test('migrated legacy surfaces share 6px radii and single-surface payment/risk panels', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    for (const path of ['/policy', '/ic/landscape', '/oc/payments', '/sc/configmgmt']) {
      await page.goto(path)
      await page.waitForLoadState('networkidle')
      await expect(page.locator('main')).toBeVisible()
      expect(await page.locator('main .rounded-xl, main .rounded-lg, main .rounded-2xl').count(), path).toBe(0)
    }
    await page.goto('/oc/orders?tab=payments')
    await expect(page).toHaveURL(/\/commerce\?tab=payments$/)
    await expect(page.getByRole('heading', { name: 'Payment Management', level: 1 })).toBeVisible()
    await expect(page.getByRole('tab', { name: 'Payment Management' })).toHaveAttribute('aria-selected', 'true')
    await expect(page.getByText('Payment monitoring is read-only').first()).toBeVisible()
    await expect(page.getByRole('button', { name: 'Refresh' })).toHaveCount(0)
    await page.goto('/policy')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Policy Simulator')
    await expect(page.getByText('Business Policies', { exact: true }).first()).toBeVisible()
  })

  test('login page uses editorial Display Serif h1 and shared control styling', async ({ page }) => {
    await installMockPlatform(page)
    await page.goto('/login')
    await page.evaluate(() => localStorage.clear())
    await page.goto('/login')
    const h1 = page.getByRole('heading', { level: 1 })
    await expect(h1).toBeVisible()
    const style = await h1.evaluate((el) => {
      const computed = getComputedStyle(el)
      return { font: computed.fontFamily, size: computed.fontSize, weight: computed.fontWeight }
    })
    expect(style.font).toContain('Source Serif 4')
    expect(style.size).toBe('30px')
    expect(style.weight).toBe('600')
    await expect(page.locator('button[type="submit"]')).toBeVisible()
  })

  test('migrated navigation/tabs resolve localized labels across DC, SC registry and Developer Portal', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/dc/infra')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Infrastructure')
    await expect(page.getByText('Operations & Monitoring', { exact: true }).first()).toBeVisible()
    await page.goto('/dc/services')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Business Services')
    const nav = page.locator('nav[aria-label="Navigation"]')
    await expect(nav.getByText('Business Services', { exact: true }).first()).toBeVisible()
    const opsNav = page.getByRole('navigation', { name: 'Operations sections' })
    await expect(opsNav.getByRole('link', { name: 'Infrastructure' })).toBeVisible()
    await expect(opsNav.getByRole('link', { name: 'Business Services' })).toBeVisible()
    await page.goto('/sc/services')
    const registryTab = page.getByRole('tab', { name: /Services/ })
    await expect(registryTab).toHaveAttribute('aria-selected', 'true')
    const registryTablist = page.locator('[data-registry-tab]').first().locator('..')
    expect(await registryTablist.evaluate((el) => ({
      overflowY: getComputedStyle(el).overflowY,
      overflowX: getComputedStyle(el).overflowX,
      scrollHeight: el.scrollHeight,
      clientHeight: el.clientHeight,
    }))).toEqual(expect.objectContaining({
      overflowY: 'visible',
      overflowX: 'visible',
    }))
    expect(await registryTablist.evaluate((el) => el.scrollHeight <= el.clientHeight + 1)).toBe(true)
    await expect(page.locator('main').getByRole('link', { name: /Saga Orchestration/i })).toBeVisible()
    await page.goto('/devportal/apis')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Developer Portal')
    await expect(page.getByRole('link', { name: 'Event Catalog' })).toBeVisible()
    await expect(page.getByRole('link', { name: 'gRPC Catalog' })).toBeVisible()
  })

  test('custom dropdown renders unified listbox and stays in sync with the native select proxy', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/workspace')
    const native = page.locator('#brand-filter')
    await expect(native).toHaveCount(1)
    const trigger = native.locator('xpath=preceding-sibling::button')
    await expect(trigger).toBeVisible()
    await trigger.click()
    const listbox = page.getByRole('listbox')
    await expect(listbox).toBeVisible()
    await expect(listbox.getByRole('option', { name: 'All' })).toBeVisible()
    await listbox.getByRole('option', { name: 'Cartier' }).click()
    await expect(native).toHaveValue('cartier')
    await expect(trigger).toContainText('Cartier')
  })
})
