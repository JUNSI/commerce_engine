import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'
import { collectLowContrast, expectNoA11yIssues, expectNoHorizontalOverflow } from '../support/a11y'

const MAISON_ROUTES = [
  '/dashboard',
  '/workspace',
  '/policy',
  '/commerce',
  '/commerce?tab=continuity',
  '/ic/landscape',
  '/oc/orders',
  '/oc/payments',
  '/oc/customers',
  '/oc/stores',
  '/trace?reference=ORD-20261219001',
  '/av/waterfall',
  '/devportal/apis',
  '/sc/approvals',
]

const GROUP_ROUTES = [
  '/dashboard',
  '/maisons',
  '/capabilities',
  '/ic/landscape',
  '/sc/services',
  '/sc/compliance',
  '/sc/permissions',
  '/sc/audit',
  '/dc/infra',
  '/dc/services/commerce-runtime',
  '/ic/connectors/oms-baison',
  '/devportal/apis',
]

for (const route of MAISON_ROUTES) {
  test(`maison route ${route} has one h1, named controls and no page overflow across viewports`, async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto(route)
    await page.waitForLoadState('networkidle')
    await expect(page.locator('main')).toBeVisible()
    await expectNoA11yIssues(page, route)
    for (const width of [360, 390, 768, 1024, 1280, 1440]) {
      await page.setViewportSize({ width, height: 900 })
      await page.waitForTimeout(80)
      await expectNoHorizontalOverflow(page, `${route} @${width}`)
    }
  })
}

for (const route of GROUP_ROUTES) {
  test(`group route ${route} has one h1, named controls and no page overflow across viewports`, async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto(route)
    await page.waitForLoadState('networkidle')
    await expect(page.locator('main')).toBeVisible()
    await expectNoA11yIssues(page, route)
    for (const width of [360, 390, 768, 1024, 1280, 1440]) {
      await page.setViewportSize({ width, height: 900 })
      await page.waitForTimeout(80)
      await expectNoHorizontalOverflow(page, `${route} @${width}`)
    }
  })
}

test('login page renders accessible dark theme without low-contrast text', async ({ page }) => {
  await installMockPlatform(page)
  await page.addInitScript(() => {
    localStorage.removeItem('access_token')
    localStorage.removeItem('user_roles')
    localStorage.removeItem('user_id')
    localStorage.removeItem('current_workspace_id')
    localStorage.setItem('theme', 'dark')
  })
  await page.goto('/login')
  await page.waitForLoadState('networkidle')
  await expect(page.locator('button[type="submit"]')).toBeVisible()
  await expect(page.locator('html')).toHaveClass(/dark/)
  await expectNoA11yIssues(page, '/login dark')
  await expectNoHorizontalOverflow(page, '/login @390')
  await page.setViewportSize({ width: 390, height: 844 })
  await expectNoHorizontalOverflow(page, '/login @390')
  const low = await collectLowContrast(page)
  expect(low, `login dark low contrast: ${JSON.stringify(low.slice(0, 5))}`).toEqual([])
})

test('key console pages have no low-contrast text in light theme', async ({ page }) => {
  await installMockPlatform(page)
  await loginAsMock(page, 'sys_admin', 'maison-cartier')
  await page.addInitScript(() => localStorage.setItem('theme', 'light'))
  for (const route of ['/dashboard', '/workspace', '/policy', '/commerce', '/ic/landscape', '/oc/orders']) {
    await page.goto(route)
    await page.waitForLoadState('networkidle')
    await expect(page.locator('html')).not.toHaveClass(/dark/)
    const low = await collectLowContrast(page)
    expect(low, `${route} light low contrast: ${JSON.stringify(low.slice(0, 5))}`).toEqual([])
  }
})

test('key console pages have no low-contrast text in dark theme', async ({ page }) => {
  await installMockPlatform(page)
  await loginAsMock(page, 'sys_admin', 'maison-cartier')
  await page.addInitScript(() => localStorage.setItem('theme', 'dark'))
  for (const route of ['/dashboard', '/workspace', '/policy', '/ic/landscape', '/commerce', '/trace?reference=ORD-20261219001', '/av/waterfall', '/devportal/apis', '/sc/approvals']) {
    await page.goto(route)
    await page.waitForLoadState('networkidle')
    await expect(page.locator('html')).toHaveClass(/dark/)
    const low = await collectLowContrast(page)
    expect(low, `${route} dark low contrast: ${JSON.stringify(low.slice(0, 5))}`).toEqual([])
  }
})
