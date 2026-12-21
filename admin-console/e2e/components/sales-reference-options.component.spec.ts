import { test, expect, type Page, type Route } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

const CUSTOMERS = Array.from({ length: 45 }, (_, index) => {
  const n = String(index + 1).padStart(3, '0')
  return {
    customerId: `CUST-${n}`,
    displayName: `Client ${n}`,
    type: index % 3 === 0 ? 'vic' : 'registered',
    tier: index % 2 === 0 ? 'gold' : 'standard',
  }
})

const STORES = [
  { id: 'STORE-SH-001', code: 'SH001', name: 'Cartier Shanghai', channel: 'retail', sellingEntityId: 'SE-CARTIER-CN', marketId: 'cn', currency: 'CNY' },
  { id: 'STORE-WEB-001', code: 'WEB-001', name: 'Cartier Online', channel: 'web', sellingEntityId: 'SE-CARTIER-CN', marketId: 'cn', currency: 'CNY' },
  { id: 'STORE-WEB-002', code: 'WEB-002', name: 'Cartier Web Two', channel: 'web', sellingEntityId: 'SE-CARTIER-CN', marketId: 'cn', currency: 'CNY' },
]

const PRODUCTS = [
  { sku: 'RING-001', productName: 'Ring', unitPrice: '128000.00', currency: 'CNY' },
  { sku: 'BAG-001', productName: 'Leather Bag', unitPrice: '25000.00', currency: 'CNY' },
  { sku: 'NECK-001', productName: 'Necklace', unitPrice: '52000.00', currency: 'CNY' },
  ...Array.from({ length: 42 }, (_, index) => {
    const n = String(index + 1).padStart(3, '0')
    return { sku: `SKU-${n}`, productName: `Catalog Item ${n}`, unitPrice: '1000.00', currency: 'CNY' }
  }),
]

async function fulfill(route: Route, data: unknown) {
  await route.fulfill({
    status: 200,
    contentType: 'application/json',
    body: JSON.stringify({ code: '200', message: 'success', data, traceId: 'reference-options-test' }),
  })
}

async function fulfillError(route: Route) {
  await route.fulfill({
    status: 503,
    contentType: 'application/json',
    body: JSON.stringify({ code: 'SERVICE_UNAVAILABLE', message: 'Reference options unavailable', traceId: 'reference-options-test' }),
  })
}

function parseDomain(pathname: string): 'customers' | 'stores' | 'products' {
  const tail = pathname.split('/').pop()
  if (tail === 'stores') return 'stores'
  if (tail === 'products') return 'products'
  return 'customers'
}

async function installReferenceOptions(
  page: Page,
  requests: URL[],
  control: { failCustomers?: boolean } = {},
) {
  await page.route(/\/api\/v1\/reference\/options\/(customers|products|stores)(?:\?.*)?$/, async (route) => {
    const url = new URL(route.request().url())
    requests.push(url)
    const domain = parseDomain(url.pathname)
    if (domain === 'customers' && control.failCustomers) {
      await fulfillError(route)
      return
    }
    const q = (url.searchParams.get('q') || '').toLowerCase()
    const channel = url.searchParams.get('channel')
    const pageNumber = Math.max(Number(url.searchParams.get('page') || 0), 0)
    const size = Math.min(Math.max(Number(url.searchParams.get('size') || 20), 1), 50)
    let source: any[] = domain === 'customers' ? CUSTOMERS : domain === 'stores' ? STORES : PRODUCTS
    if (domain === 'stores' && channel) source = source.filter((item) => item.channel === channel)
    if (q) source = source.filter((item) => JSON.stringify(item).toLowerCase().includes(q))
    const start = pageNumber * size
    const items = source.slice(start, start + size)
    await fulfill(route, {
      domain,
      items,
      total: source.length,
      page: pageNumber,
      size,
      hasNext: start + size < source.length,
      source: 'INTEGRATION_PROJECTION',
    })
  })
}

async function loginMock(page: Page) {
  await installMockPlatform(page)
  await page.route(/\/api\/v1\/quotes\/price-book$/, async (route) => {
    await fulfill(route, [])
  })
  await page.route(/\/api\/v1\/carts$/, async (route) => {
    if (route.request().method() !== 'POST') return route.fallback()
    await fulfill(route, {
      id: 9001,
      cartNo: 'CRT-REF-9001',
      cartStatus: 'InPreparation',
      version: 1,
      store: 'WEB-001',
    })
  })
  await loginAsMock(page, 'sys_admin', 'maison-cartier')
  await page.waitForURL(/\/dashboard/, { timeout: 10000 })
}

test.describe('Sales Workspace server-backed reference pickers', () => {
  test('customers, stores and products search server-side, paginate and retain the selected option', async ({ page }) => {
    await loginMock(page)
    const requests: URL[] = []
    await installReferenceOptions(page, requests)
    await page.goto('/commerce')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Sales Workspace')
    await expect(page.getByTestId('sales-reference-provenance')).toContainText('INTEGRATION_PROJECTION')
    await expect(page.getByTestId('sales-reference-provenance')).toContainText('SYNCED')
    await expect(page.getByTestId('sales-reference-provenance')).toContainText('Read-only projection')

    await expect.poll(() => requests.some((url) => url.pathname.endsWith('/options/customers'))).toBe(true)
    const initialCustomerRequest = requests.find((url) => url.pathname.endsWith('/options/customers'))
    expect(initialCustomerRequest?.searchParams.get('size')).toBe('20')
    expect(initialCustomerRequest?.searchParams.get('page')).toBe('0')

    await page.locator('#sales-customer').click()
    const customerSearch = page.locator('#sales-customer-search')
    await expect(customerSearch).toBeFocused()
    const customerList = page.locator('#sales-customer-listbox')
    const customerOptions = customerList.getByRole('option', { name: /CUST-\d{3}/ })
    await expect(customerOptions).toHaveCount(20)

    await page.getByTestId('sales-customer-load-more').click()
    await expect(customerOptions).toHaveCount(40)
    expect(requests.some((url) => url.pathname.endsWith('/options/customers') && url.searchParams.get('page') === '1')).toBe(true)

    await customerSearch.fill('CUST-045')
    await expect(customerOptions).toHaveCount(1)
    await expect(customerOptions.first()).toContainText('Client 045')
    expect(requests.some((url) => url.pathname.endsWith('/options/customers') && url.searchParams.get('q') === 'CUST-045')).toBe(true)
    await customerOptions.first().click()
    await expect(page.locator('#sales-customer')).toContainText('CUST-045')

    // A later search and close must not clear the currently selected customer label.
    await page.locator('#sales-customer').click()
    await page.locator('#sales-customer-search').fill('CUST-001')
    await expect(customerList.getByRole('option', { name: /CUST-001/ })).toHaveCount(1)
    await page.keyboard.press('Escape')
    await expect(page.locator('#sales-customer-search')).toHaveCount(0)
    await expect(page.locator('#sales-customer')).toContainText('CUST-045')

    await page.locator('#sales-customer').click()
    await page.locator('#sales-customer-search').fill('NO-SUCH-CUSTOMER')
    await expect(customerList).toContainText('No matching results')
    await page.keyboard.press('Escape')

    // Keyboard selection: Enter picks the active option.
    await page.locator('#sales-customer').click()
    await page.locator('#sales-customer-search').fill('CUST-002')
    await expect(customerList.getByRole('option', { name: /CUST-002/ })).toHaveCount(1)
    await page.locator('#sales-customer-search').press('Enter')
    await expect(page.locator('#sales-customer')).toContainText('CUST-002')

    // Store picker is filtered by the selected channel and searches on the server.
    await page.locator('#sales-channel').selectOption('web')
    await expect.poll(() => requests.some((url) => url.pathname.endsWith('/options/stores') && url.searchParams.get('channel') === 'web')).toBe(true)
    await expect(page.locator('#sales-store')).toContainText('STORE-WEB-001')
    await page.locator('#sales-store').click()
    const storeSearch = page.locator('#sales-store-search')
    await storeSearch.fill('WEB-002')
    const storeList = page.locator('#sales-store-listbox')
    const storeOptions = storeList.getByRole('option')
    await expect(storeOptions).toHaveCount(1)
    await expect(storeOptions.first()).toContainText('STORE-WEB-002')
    await storeOptions.first().click()
    await expect(page.locator('#sales-store')).toContainText('STORE-WEB-002')

    // Adding product lines belongs to the post-basket step.
    await page.locator('#sales-create-basket').click()
    await expect(page.getByTestId('basket-context-summary')).toBeVisible()
    await expect(page.getByTestId('basket-lines-step')).toBeVisible()

    // Product picker searches server-side instead of rendering the whole catalog.
    await page.locator('#sales-sku').click()
    await page.locator('#sales-sku-search').fill('BAG-001')
    const productList = page.locator('#sales-sku-listbox')
    const productOptions = productList.getByRole('option')
    await expect(productOptions).toHaveCount(1)
    await expect(productOptions.first()).toContainText('BAG-001')
    expect(requests.some((url) => url.pathname.endsWith('/options/products') && url.searchParams.get('q') === 'BAG-001')).toBe(true)
    await productOptions.first().click()
    await expect(page.locator('#sales-sku')).toContainText('BAG-001')
  })

  test('shows error state when option lookup fails and retries successfully', async ({ page }) => {
    await loginMock(page)
    const requests: URL[] = []
    const control = { failCustomers: true }
    await installReferenceOptions(page, requests, control)
    await page.goto('/commerce')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Sales Workspace')

    await page.locator('#sales-customer').click()
    const customerList = page.locator('#sales-customer-listbox')
    await expect(customerList.getByRole('alert')).toContainText('temporarily unavailable')
    const retry = customerList.getByRole('button', { name: 'Retry' })
    await expect(retry).toBeVisible()
    control.failCustomers = false
    await retry.click()
    await expect(customerList.getByRole('option', { name: /CUST-001/ })).toHaveCount(1)
  })
})
