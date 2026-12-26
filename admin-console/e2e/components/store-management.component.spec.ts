import { test, expect, type Page, type Route } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

const STORES = [
  { id: 1, boutiqueCode: 'CRC-CARTIER', semCode: 'SEM-CRC', crmCode: 'CRM-CRC', name: 'Synthetic Cartier Client Service', country: 'CN', city: 'Shanghai', address: 'Plaza 66', pickup: true, bsaod: false, leadTime: 2, active: true, services: 'Client care', assortments: 'Jewelry' },
  { id: 2, boutiqueCode: 'SH001', semCode: 'SEM-SH001', crmCode: 'CRM-SH001', name: 'Synthetic Cartier Plaza 66', country: 'CN', city: 'Shanghai', address: 'Plaza 66', pickup: true, bsaod: false, leadTime: 2, active: true, services: 'Sales, Pickup', assortments: 'Jewelry, Watches' },
  { id: 3, boutiqueCode: 'WEB-CARTIER', semCode: 'SEM-WEB', crmCode: 'CRM-WEB', name: 'Synthetic Cartier Online', country: 'CN', city: 'Online', address: 'Digital', pickup: false, bsaod: true, leadTime: 2, active: true, services: 'E-commerce', assortments: 'Jewelry, Watches' },
  { id: 4, boutiqueCode: 'SH002', semCode: 'SEM-SH002', crmCode: 'CRM-SH002', name: 'Synthetic VCA Shanghai IFC', country: 'CN', city: 'Shanghai', address: 'IFC', pickup: false, bsaod: true, leadTime: 3, active: false, services: 'Client care', assortments: 'Jewelry' },
  ...Array.from({ length: 8 }, (_, index) => {
    const n = String(index + 1).padStart(2, '0')
    const inactive = index === 7
    return {
      id: 5 + index,
      boutiqueCode: `STORE-${n}`,
      semCode: `SEM-${n}`,
      crmCode: `CRM-${n}`,
      name: `Synthetic Boutique ${n}`,
      country: index % 2 === 0 ? 'FR' : 'CN',
      city: index % 2 === 0 ? 'Paris' : 'Beijing',
      address: `Boutique address ${n}`,
      pickup: index % 2 === 0,
      bsaod: index % 2 !== 0,
      leadTime: 2 + (index % 3),
      active: !inactive,
      services: 'Sales',
      assortments: 'Jewelry',
    }
  }),
]

async function fulfill(route: Route, data: unknown) {
  await route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ code: '200', message: 'success', data, traceId: 'store-test' }),
  })
}

async function installStores(page: Page) {
  await page.route(/\/admin\/api\/v1\/stores(?:\?.*)?$/, async (route) => {
    if (route.request().method() !== 'GET') return route.fallback()
    await fulfill(route, { data: STORES, total: STORES.length, page: 0, size: 1000, hasNext: false })
  })
}

test.describe('Store management list page', () => {
  test('renders a standard filterable table with pagination, status filtering and detail drawer', async ({ page }) => {
    await installMockPlatform(page)
    await installStores(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/oc/stores')

    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Store Management')
    await expect(page.getByText('12 store(s) from server')).toBeVisible()
    const table = page.locator('main table')
    for (const header of ['Boutique Code', 'Name', 'Status', 'Location', 'Lead Time', 'Pickup', 'BSAOD', 'Sync Status']) {
      await expect(table.locator('thead')).toContainText(header)
    }
    await expect(table.locator('tbody tr')).toHaveCount(10)
    const shRow = table.locator('tbody tr', { hasText: 'SH001' })
    await expect(shRow).toContainText('Synthetic Cartier Plaza 66')
    await expect(shRow).toContainText('Active')
    await expect(shRow).toContainText('Shanghai, CN')
    await expect(shRow).toContainText('2d')
    await expect(shRow).toContainText('SAP → CE ✓')

    await page.getByRole('button', { name: 'Next' }).click()
    await expect(table.locator('tbody tr')).toHaveCount(2)
    await page.getByRole('button', { name: 'Previous' }).click()
    await expect(table.locator('tbody tr')).toHaveCount(10)

    const search = page.locator('input[aria-label="Search boutique code, name, city or country"]')
    await search.fill('VCA')
    await expect(table.locator('tbody tr')).toHaveCount(1)
    await expect(table.locator('tbody tr', { hasText: 'Synthetic VCA Shanghai IFC' })).toBeVisible()
    await expect(page.getByText('1 store(s) from server')).toBeVisible()
    await search.fill('')
    await expect(table.locator('tbody tr')).toHaveCount(10)

    await page.getByRole('button', { name: 'Status', exact: true }).click()
    await page.getByRole('option', { name: 'Inactive' }).click()
    await expect(table.locator('tbody tr')).toHaveCount(2)
    await expect(page.getByText('2 store(s) from server')).toBeVisible()
    await expect(table.locator('tbody tr', { hasText: 'SH001' })).toHaveCount(0)
    await page.getByRole('button', { name: 'Status', exact: true }).click()
    await page.getByRole('option', { name: 'All Status' }).click()
    await expect(table.locator('tbody tr')).toHaveCount(10)

    await table.locator('tbody tr', { hasText: 'SH001' }).click()
    await expect(page.getByText('SEM Code', { exact: true })).toBeVisible()
    await expect(page.getByText('SEM-SH001', { exact: true })).toBeVisible()
    await expect(page.getByText('Sales, Pickup', { exact: true })).toBeVisible()
  })
})
