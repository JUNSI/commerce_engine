import { test, expect, type Page, type Route } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'
import { expectNoHorizontalOverflow } from '../support/a11y'

async function fulfill(route: Route, data: unknown, status = 200) {
  await route.fulfill({
    status,
    contentType: 'application/json',
    body: JSON.stringify({
      code: status === 200 || status === 201 ? '200' : 'ERROR',
      message: 'success',
      data,
      traceId: 'sales-availability-test',
    }),
  })
}

async function fulfillError(route: Route, status: number, code: string, message: string) {
  await route.fulfill({
    status,
    contentType: 'application/json',
    body: JSON.stringify({ code, message, traceId: 'sales-availability-test' }),
  })
}

interface AvailabilityState {
  availability: any
  cache: any
  availabilityBodies: any[]
  cacheRequests: number
  cacheMode: 'ok' | '404'
}

async function installAvailabilityBackend(page: Page): Promise<AvailabilityState> {
  const state: AvailabilityState = {
    availability: {
      tenantId: 'maison-a', maisonId: 'maison-a', marketId: 'cn', sellingEntityId: 'SE-CARTIER-CN',
      nodeCode: 'SH001', channel: 'retail', sku: 'RING-001',
      connectorId: 'oms-baison', connectorName: 'OMS-Baison', version: '2.1.0',
      instanceId: 'oms-baison-nonprod', simulated: true, status: 'AVAILABLE',
      operationStatus: 'COMPLETED', operationSucceeded: true, available: true, quantity: 1,
      retryable: false, explicitReject: false, cacheable: true, inventoryPromise: false,
      allocationImplemented: false, message: 'Availability returned by OMS-Baison (no exclusive allocation promise)',
      observedAt: '2026-12-26T20:21:49', expiresAt: '2026-12-26T20:26:49',
      source: 'OMS_SIMULATOR:oms-baison', mappedFrom: 'BAISON_V1', projectionId: 1,
    },
    cache: {
      projectionId: 1, tenantId: 'maison-a', maisonId: 'maison-a', marketId: 'cn',
      sellingEntityId: 'SE-CARTIER-CN', connectorId: 'oms-baison', nodeCode: 'SH001',
      channel: 'retail', sku: 'RING-001', status: 'AVAILABLE', operationStatus: 'COMPLETED',
      operationSucceeded: true, available: true, quantity: 1,
      source: 'OMS_SIMULATOR:oms-baison', mappedFrom: 'BAISON_V1', version: '2.1.0',
      observedAt: '2026-12-26T20:21:49', expiresAt: '2026-12-26T20:26:49',
      simulated: true, message: 'Availability returned by OMS-Baison (no exclusive allocation promise)',
      retryable: false, explicitReject: false, cacheable: true, inventoryPromise: false, allocationImplemented: false,
    },
    availabilityBodies: [],
    cacheRequests: 0,
    cacheMode: 'ok',
  }
  await page.route(/\/api\/v1\/quotes\/price-book$/, async (route) => {
    await fulfill(route, [{
      sku: 'RING-001', productName: 'Ring', unitPrice: '128000.00',
      currency: 'CNY', priceVersion: 'synthetic-v1', source: 'SYNTHETIC_PRICE_BOOK',
    }])
  })
  await page.route(/\/api\/v1\/carts$/, async (route) => {
    if (route.request().method() !== 'POST') return route.fallback()
    await fulfill(route, {
      id: 101, cartNo: 'CRT-AVAIL-1', type: 'OnlineSales', channel: 'retail', store: 'SH001',
      customerId: 'SYN-CUST-REG-1001', guest: false, version: 1, cartStatus: 'InPreparation',
      currency: 'CNY', totalAmount: '0.00',
    })
  })
  await page.route(/\/api\/v1\/inventory\/availability$/, async (route) => {
    if (route.request().method() !== 'POST') return route.fallback()
    state.availabilityBodies.push(route.request().postDataJSON() || {})
    await fulfill(route, state.availability)
  })
  await page.route(/\/api\/v1\/inventory\/sellable(?:\?.*)?$/, async (route) => {
    state.cacheRequests += 1
    if (state.cacheMode === '404') {
      await fulfillError(route, 404, 'NOT_FOUND', 'No sellable projection')
      return
    }
    await fulfill(route, state.cache)
  })
  return state
}

async function openSalesBasket(page: Page) {
  await installMockPlatform(page)
  const state = await installAvailabilityBackend(page)
  await loginAsMock(page, 'sys_admin', 'maison-cartier')
  await page.waitForURL(/\/dashboard/, { timeout: 10000 })
  await page.goto('/commerce')
  await page.locator('#sales-create-basket').click()
  await expect(page.getByTestId('basket-id')).toContainText('CRT-AVAIL-1')
  await expect(page.getByTestId('inventory-availability-panel')).toBeVisible()
  return state
}

test.describe('Sales Workspace real inventory availability evidence', () => {
  test.use({ storageState: { cookies: [], origins: [] } })

  test('queries the bound OMS without a simulator override and shows source/version/cache truth across an OMS switch', async ({ page }) => {
    const state = await openSalesBasket(page)
    await page.locator('#sales-check-availability').click()
    const result = page.getByTestId('availability-result')
    await expect(result).toContainText('Available', { timeout: 10000 })
    await expect(result).toContainText('Simulated')
    await expect(result).toContainText('OMS-Baison v2.1.0')
    await expect(page.getByTestId('availability-source')).toContainText('OMS_SIMULATOR:oms-baison')
    await expect(page.getByTestId('availability-version')).toHaveText('2.1.0')
    await expect(result).toContainText('BAISON_V1')
    await expect(page.getByTestId('availability-cache-result')).toContainText('OMS_SIMULATOR:oms-baison')
    await expect(page.getByTestId('availability-cache-result')).toContainText('2.1.0')

    expect(state.availabilityBodies).toHaveLength(1)
    expect(state.availabilityBodies[0]).toMatchObject({
      sku: 'RING-001', quantity: 1, channel: 'retail', nodeCode: 'SH001', sellingEntityId: 'SE-CARTIER-CN',
    })
    expect(state.availabilityBodies[0].simulateResult).toBeUndefined()
    expect(state.cacheRequests).toBe(1)

    // Simulate the bound OMS switching to OMS-Baozun while the Platform cache still returns the old projection.
    state.availability = {
      ...state.availability,
      connectorId: 'oms-baozun', connectorName: 'OMS-Baozun', version: '1.8.3',
      instanceId: 'oms-baozun-nonprod', source: 'OMS_SIMULATOR:oms-baozun',
      mappedFrom: 'BAOZUN_V1', projectionId: 2,
      observedAt: '2026-12-26T20:22:10', expiresAt: '2026-12-26T20:27:10',
    }
    await page.locator('#sales-check-availability').click()
    await expect(result).toContainText('OMS-Baozun v1.8.3', { timeout: 10000 })
    await expect(page.getByTestId('availability-source')).toContainText('OMS_SIMULATOR:oms-baozun')
    await expect(page.getByTestId('availability-version')).toHaveText('1.8.3')
    await expect(result).toContainText('BAOZUN_V1')
    await expect(page.getByTestId('availability-cache-mismatch')).toBeVisible()
    await expect(page.getByTestId('availability-cache-mismatch')).toContainText('OMS_SIMULATOR:oms-baison')
    await expect(page.getByTestId('availability-cache-mismatch')).toContainText('OMS_SIMULATOR:oms-baozun')
    expect(state.availabilityBodies).toHaveLength(2)
    expect(state.availabilityBodies[1].simulateResult).toBeUndefined()

    // When the cache catches up, the warning clears and the new source/version is shown.
    state.cache = {
      ...state.cache,
      projectionId: 2, connectorId: 'oms-baozun', source: 'OMS_SIMULATOR:oms-baozun',
      mappedFrom: 'BAOZUN_V1', version: '1.8.3',
      observedAt: '2026-12-26T20:22:10', expiresAt: '2026-12-26T20:27:10',
    }
    await page.locator('#sales-read-cached-availability').click()
    await expect(page.getByTestId('availability-cache-mismatch')).toHaveCount(0)
    await expect(page.getByTestId('availability-cache-result')).toContainText('OMS_SIMULATOR:oms-baozun')
    await expect(page.getByTestId('availability-cache-result')).toContainText('1.8.3')
    for (const width of [1024, 1280, 1440]) {
      await page.setViewportSize({ width, height: 900 })
      await page.waitForTimeout(80)
      await expectNoHorizontalOverflow(page, `availability evidence @${width}`)
    }
  })

  test('explicit out-of-stock result is shown without caching success or inventing inventory promise', async ({ page }) => {
    const state = await openSalesBasket(page)
    state.availability = {
      ...state.availability,
      status: 'OUT_OF_STOCK', operationStatus: 'COMPLETED', operationSucceeded: true,
      available: false, quantity: 0, explicitReject: true, cacheable: false,
      projectionId: null, message: 'OMS explicitly rejected sellable request',
    }
    await page.locator('#sales-check-availability').click()
    const result = page.getByTestId('availability-result')
    await expect(result).toContainText('Out of Stock', { timeout: 10000 })
    await expect(result).toContainText(/explicitly rejected as out of stock/i)
    await expect(page.getByTestId('availability-cache')).toHaveCount(0)
    expect(state.cacheRequests).toBe(0)
    expect(state.availabilityBodies[0].simulateResult).toBeUndefined()
  })

  test('role without ic:adapter:availability sees no enabled query action and no request is sent', async ({ page }) => {
    await installMockPlatform(page)
    const state = await installAvailabilityBackend(page)
    await loginAsMock(page, 'ops', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/commerce')
    await page.locator('#sales-create-basket').click()
    await expect(page.getByTestId('basket-id')).toContainText('CRT-AVAIL-1')
    await expect(page.getByTestId('inventory-availability-panel')).toContainText('ic:adapter:availability')
    await expect(page.locator('#sales-check-availability')).toBeDisabled()
    expect(state.availabilityBodies).toHaveLength(0)
  })
})
