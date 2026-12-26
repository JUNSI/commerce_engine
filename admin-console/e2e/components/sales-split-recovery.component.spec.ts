import { test, expect, type Page, type Route } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

async function fulfill(route: Route, data: unknown, status = 200) {
  await route.fulfill({
    status,
    contentType: 'application/json',
    body: JSON.stringify({ code: status === 200 || status === 201 ? '200' : 'ERROR', message: 'success', data, traceId: 'split-recovery-test' }),
  })
}

async function fulfillError(route: Route, status: number, message: string) {
  await route.fulfill({
    status,
    contentType: 'application/json',
    body: JSON.stringify({ code: status === 403 ? 'FORBIDDEN' : status === 401 ? 'UNAUTHORIZED' : 'INVALID_REQUEST', message, traceId: 'split-recovery-test' }),
  })
}

const CHECKOUT_ORDER_CHANNELS = new Set(['WEB', 'WECHAT', 'PHONE', 'RETAIL', 'TMALL', 'CCP', 'CRC'])
const CHECKOUT_ORDER_FIELDS = new Set(['cartId', 'shippingAddress', 'draft', 'posId', 'invoice', 'corporateFields'])
const CHECKOUT_ADDRESS_FIELDS = new Set(['name', 'phone', 'city', 'detail', 'boutiqueCode', 'pickupLocationRef', 'latitude', 'longitude', 'district', 'regionCode'])

function strictCheckoutOrderErrors(body: any, channel: string): string[] {
  const errors: string[] = []
  if (!CHECKOUT_ORDER_CHANNELS.has(channel)) errors.push(`channel:${channel}`)
  if (!body || typeof body !== 'object' || Array.isArray(body)) {
    errors.push('body')
    return errors
  }
  for (const key of Object.keys(body)) {
    if (!CHECKOUT_ORDER_FIELDS.has(key)) errors.push(`field:${key}`)
  }
  if (body.cartId !== 'CRT-C-1') errors.push(`cartId:${String(body.cartId)}`)
  if (!body.shippingAddress || typeof body.shippingAddress !== 'object' || Array.isArray(body.shippingAddress)) {
    errors.push('shippingAddress')
  } else {
    for (const key of Object.keys(body.shippingAddress)) {
      if (!CHECKOUT_ADDRESS_FIELDS.has(key)) errors.push(`address:${key}`)
    }
  }
  if (body.draft !== undefined && typeof body.draft !== 'boolean') errors.push('draft')
  return errors
}

async function installSplitAndOrderBackend(page: Page, options: { loseSplitResponse?: boolean; loseOrderResponse?: boolean } = {}) {
  const loseSplitResponse = options.loseSplitResponse ?? true
  const loseOrderResponse = options.loseOrderResponse ?? true
  let nextLineNo = 1
  const state = {
    masterCart: { id: 101, cartNo: 'CRT-M-1', type: 'OnlineSales', channel: 'retail', store: 'SH001', customerId: 'SYN-CUST-REG-1001', guest: false, version: 0, cartStatus: 'InPreparation', currency: 'CNY', totalAmount: '0.00' },
    masterItems: [] as any[],
    checkoutCart: null as any,
    checkoutItems: [] as any[],
    links: [] as any[],
    splitRequests: [] as Array<{ key: string; lines: any[] }>,
    splitMutations: 0,
    splitResponses: new Map<string, any>(),
    orderRequests: [] as Array<{ key: string; body: any; channel: string }>,
    orderMutations: 0,
    orderResponses: new Map<string, any>(),
    orderValidationErrors: [] as string[][],
    quote: null as any,
  }
  await page.route(/\/api\/v1\/quotes\/price-book$/, async (route) => {
    await fulfill(route, [{ sku: 'RING-001', productName: 'Ring', unitPrice: '25000.00', currency: 'CNY', priceVersion: 'synthetic-v1', source: 'SYNTHETIC_PRICE_BOOK' }])
  })
  await page.route(/\/api\/v1\/carts$/, async (route) => {
    if (route.request().method() !== 'POST') return route.fallback()
    state.masterCart.version = 1
    await fulfill(route, { ...state.masterCart, items: state.masterItems })
  })
  await page.route(/\/api\/v1\/carts\/101(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON() || {}
      for (const action of body.actions || []) {
        if (action.action === 'addLineItem') {
          state.masterItems.push({
            id: 1000 + nextLineNo, cartId: 101, lineId: `L${nextLineNo}`, skuId: action.skuId, qty: Number(action.qty || 1),
            lineStatus: 'Open', version: 0, transactionType: action.lineServices || null,
            unitPriceAmount: action.unitPriceAmount || '25000.00', unitPriceCurrency: action.unitPriceCurrency || 'CNY',
          })
          nextLineNo += 1
        }
      }
      state.masterCart.version += 1
      await fulfill(route, { ...state.masterCart, items: state.masterItems })
      return
    }
    await fulfill(route, { ...state.masterCart, items: state.masterItems })
  })
  await page.route(/\/api\/v1\/carts\/101\/items$/, async (route) => fulfill(route, state.masterItems))
  await page.route(/\/api\/v1\/carts\/CRT-M-1\/items\/L\d+$/, async (route) => {
    if (route.request().method() === 'PUT') {
      const lineId = route.request().url().split('/').pop() || ''
      const body = route.request().postDataJSON() || {}
      const item = state.masterItems.find((line: any) => line.lineId === lineId)
      if (item) {
        item.qty = Number(body.qty || 0)
        item.version = (item.version || 0) + 1
      }
      await fulfill(route, { ...state.masterCart, items: state.masterItems })
      return
    }
    await route.fallback()
  })
  await page.route(/\/api\/v1\/carts\/101\/line-links$/, async (route) => fulfill(route, state.links))
  await page.route(/\/api\/v1\/carts\/101\/split-checkout$/, async (route) => {
    const key = route.request().headers()['idempotency-key'] || ''
    const body = route.request().postDataJSON() || {}
    const lines = body.lines || []
    state.splitRequests.push({ key, lines })
    const cached = state.splitResponses.get(key)
    if (cached) {
      await fulfill(route, cached)
      return
    }
    if (!state.masterItems.length) {
      await route.fulfill({ status: 400, contentType: 'application/json', body: JSON.stringify({ code: 'INVALID_REQUEST', message: 'no lines' }) })
      return
    }
    const splitQty = Number(lines[0]?.quantity || 1)
    state.masterItems[0].qty = Math.max(0, state.masterItems[0].qty - splitQty)
    state.masterItems[0].version = (state.masterItems[0].version || 0) + 1
    state.splitMutations += 1
    state.checkoutCart = { id: 202, cartNo: 'CRT-C-1', type: 'Checkout', masterCartId: 'CRT-M-1', channel: 'retail', store: 'SH001', customerId: 'SYN-CUST-REG-1001', guest: false, version: 1, cartStatus: 'InPreparation', currency: 'CNY', totalAmount: '25000.00' }
    state.checkoutItems = [{ id: 2001, cartId: 202, lineId: 'CL1', masterCartLineId: 'L1', skuId: 'RING-001', qty: splitQty, lineStatus: 'Open', version: 0, unitPriceAmount: '25000.00', unitPriceCurrency: 'CNY' }]
    state.links = [{ id: 1, masterCartId: 'CRT-M-1', masterLineId: 'L1', checkoutCartId: 'CRT-C-1', checkoutLineId: 'CL1', qty: splitQty, checkoutCartDbId: 202 }]
    state.splitResponses.set(key, state.checkoutCart)
    if (loseSplitResponse && state.splitMutations === 1) {
      // Simulate a committed split whose HTTP response is lost.
      await route.abort('failed')
      return
    }
    await fulfill(route, state.checkoutCart)
  })
  await page.route(/\/api\/v1\/carts\/202(?:\?.*)?$/, async (route) => fulfill(route, state.checkoutCart))
  await page.route(/\/api\/v1\/carts\/202\/items$/, async (route) => fulfill(route, state.checkoutItems))
  await page.route(/\/api\/v1\/carts\/202\/line-links$/, async (route) => fulfill(route, state.links))
  await page.route(/\/api\/v1\/quotes$/, async (route) => {
    if (route.request().method() !== 'POST') return route.fallback()
    state.quote = {
      quoteNo: 'QTE-REC-1', status: 'ACTIVE', channel: 'retail', storeCode: 'SH001', currency: 'CNY',
      customerId: 'SYN-CUST-REG-1001', customerTier: 'gold', cartId: 'CRT-M-1', checkoutCartId: 'CRT-C-1',
      totalAmount: 25000, priceSource: 'SYNTHETIC_PRICE_BOOK', priceVersion: 'synthetic-v1', roundingMode: 'HALF_UP',
      policyReleaseId: 'REL-1', policyVersion: 'v1', expiresAt: '2026-12-27T10:00:00Z',
      lines: [{ sku: 'RING-001', quantity: 1, unitPrice: 25000, lineTotal: 25000, currency: 'CNY', lineId: 'CL1' }],
    }
    await fulfill(route, state.quote)
  })
  await page.route(/\/api\/v1\/quotes\/QTE-REC-1$/, async (route) => fulfill(route, state.quote))
  await page.route(/\/api\/v1\/orders$/, async (route) => {
    if (route.request().method() !== 'POST') return route.fallback()
    const key = route.request().headers()['idempotency-key'] || ''
    const channel = route.request().headers()['x-channel'] || ''
    const body = route.request().postDataJSON() || {}
    const validationErrors = strictCheckoutOrderErrors(body, channel)
    if (validationErrors.length > 0) {
      state.orderValidationErrors.push(validationErrors)
      await fulfillError(route, 400, `checkout body rejected: ${validationErrors.join(',')}`)
      return
    }
    state.orderRequests.push({ key, body, channel })
    const cached = state.orderResponses.get(key)
    if (cached) {
      await fulfill(route, cached, 201)
      return
    }
    state.orderMutations += 1
    const order = {
      orderId: 301, orderNumber: 'ORD-REC-1', status: 'DRAFT',
      totalAmount: 25000, currency: 'CNY', channel: 'RETAIL', quoteNo: 'QTE-REC-1',
    }
    state.orderResponses.set(key, order)
    if (loseOrderResponse && state.orderMutations === 1) {
      await route.abort('failed')
      return
    }
    await fulfill(route, order, 201)
  })
  await page.route(/\/api\/v1\/orders\/(?:by-order-no\/)?ORD-REC-1$/, async (route) => {
    await fulfill(route, { orderNo: 'ORD-REC-1', orderNumber: 'ORD-REC-1', status: 'DRAFT', totalAmount: 25000, currency: 'CNY', quoteNo: 'QTE-REC-1' })
  })
  return state
}

test.describe('P0-2 Retail split checkout and idempotency recovery', () => {
  test.use({ storageState: { cookies: [], origins: [] } })

  test('3-line partial checkout of 1 leaves 2, and a committed split with lost response recovers on refresh without splitting again', async ({ page }) => {
    await installMockPlatform(page)
    const state = await installSplitAndOrderBackend(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/commerce')
    await expect(page.getByRole('heading', { name: 'Sales Workspace', level: 1 })).toBeVisible()
    await expect(page.locator('#sales-channel')).toHaveValue('retail')
    await page.locator('#sales-create-basket').click()
    await expect(page.getByTestId('basket-id')).toContainText('CRT-M-1')

    await page.locator('#sales-qty').fill('3')
    await page.locator('#sales-add-line').click()
    const lineRow = page.locator('tr', { hasText: 'RING-001' }).first()
    await expect(lineRow.locator('input[type="number"]').first()).toHaveValue('3')
    await lineRow.getByRole('checkbox').check()
    await lineRow.locator('[data-testid^="checkout-qty-"]').fill('1')
    await expect(lineRow).toContainText('Remaining 2')
    await page.getByTestId('split-checkout-button').click()

    // First request committed on the server but its response was lost.
    await expect(page.getByRole('alert').filter({ hasText: /Network request failed|Partial checkout failed/ }).first()).toBeVisible({ timeout: 10000 })
    const pendingBeforeReload = await page.evaluate(() => localStorage.getItem('ce:sales:split-key:maison-cartier'))
    expect(pendingBeforeReload).toContain('"key"')
    expect(state.splitMutations).toBe(1)
    expect(state.masterItems[0].qty).toBe(2)

    // Refresh must replay the same key and recover the original checkout reference.
    await page.reload()
    await expect(page.getByTestId('basket-id')).toContainText('CRT-M-1')
    await expect(page.getByTestId('checkout-id')).toContainText('CRT-C-1', { timeout: 10000 })
    await expect(page.locator('tr', { hasText: 'RING-001' }).first().locator('input[type="number"]').first()).toHaveValue('2')
    await expect(page.getByTestId('line-links-table')).toContainText('L1')
    await expect(page.getByTestId('line-links-table')).toContainText('CL1')
    expect(state.splitMutations).toBe(1)
    expect(state.masterItems[0].qty).toBe(2)
    expect(state.splitRequests).toHaveLength(2)
    expect(state.splitRequests[0].key).toBeTruthy()
    expect(state.splitRequests[1].key).toBe(state.splitRequests[0].key)
    expect(JSON.stringify(state.splitRequests[1].lines)).toBe(JSON.stringify(state.splitRequests[0].lines))
    expect(await page.evaluate(() => localStorage.getItem('ce:sales:split-key:maison-cartier'))).toBeNull()
  })

  test('duplicate order submit after lost response reuses the same UUIDv7 key and creates one order', async ({ page }) => {
    await installMockPlatform(page)
    const state = await installSplitAndOrderBackend(page)

    // Fast-path setup: seed an already-split master/checkout via UI baseline data.
    state.masterItems = [{ id: 1001, cartId: 101, lineId: 'L1', skuId: 'RING-001', qty: 2, lineStatus: 'Open', version: 1, unitPriceAmount: '25000.00', unitPriceCurrency: 'CNY' }]
    state.checkoutCart = { id: 202, cartNo: 'CRT-C-1', type: 'Checkout', masterCartId: 'CRT-M-1', channel: 'retail', store: 'SH001', customerId: 'SYN-CUST-REG-1001', guest: false, version: 1, cartStatus: 'InPreparation', currency: 'CNY', totalAmount: '25000.00' }
    state.checkoutItems = [{ id: 2001, cartId: 202, lineId: 'CL1', masterCartLineId: 'L1', skuId: 'RING-001', qty: 1, lineStatus: 'Open', version: 0, unitPriceAmount: '25000.00', unitPriceCurrency: 'CNY' }]
    state.links = [{ id: 1, masterCartId: 'CRT-M-1', masterLineId: 'L1', checkoutCartId: 'CRT-C-1', checkoutLineId: 'CL1', qty: 1, checkoutCartDbId: 202 }]
    state.quote = {
      quoteNo: 'QTE-REC-1', status: 'ACTIVE', channel: 'retail', storeCode: 'SH001', currency: 'CNY',
      customerId: 'SYN-CUST-REG-1001', customerTier: 'gold', cartId: 'CRT-M-1', checkoutCartId: 'CRT-C-1',
      totalAmount: 25000, priceSource: 'SYNTHETIC_PRICE_BOOK', priceVersion: 'synthetic-v1', roundingMode: 'HALF_UP',
      policyReleaseId: 'REL-1', policyVersion: 'v1', expiresAt: '2026-12-27T10:00:00Z',
      lines: [{ sku: 'RING-001', quantity: 1, unitPrice: 25000, lineTotal: 25000, currency: 'CNY', lineId: 'CL1' }],
    }
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/commerce?quoteNo=QTE-REC-1')
    await expect(page.getByTestId('quote-result')).toContainText('QTE-REC-1', { timeout: 10000 })
    await page.locator('#sales-shipping-name').fill('Li Wei')
    await page.locator('#sales-shipping-phone').fill('13800000000')
    await page.locator('#sales-shipping-city').fill('Shanghai')
    await page.locator('#sales-shipping-detail').fill('1 Bund')
    const createOrder = page.getByTestId('quote-result').getByRole('button', { name: 'Create Order' })
    await createOrder.click()
    await expect(page.getByRole('alert').filter({ hasText: /Network request failed|Failed to create order/ }).first()).toBeVisible({ timeout: 10000 })
    expect(state.orderMutations).toBe(1)

    await page.reload()
    await expect(page.getByTestId('quote-result')).toContainText('QTE-REC-1', { timeout: 10000 })
    await page.getByTestId('quote-result').getByRole('button', { name: 'Create Order' }).click()
    await expect(page.getByTestId('order-result')).toContainText('ORD-REC-1', { timeout: 10000 })
    expect(state.orderMutations).toBe(1)
    expect(state.orderRequests).toHaveLength(2)
    const first = state.orderRequests[0]
    const second = state.orderRequests[1]
    expect(second.key).toBe(first.key)
    expect(second.channel).toBe('RETAIL')
    expect(JSON.stringify(second.body)).toBe(JSON.stringify(first.body))
    expect(first.key).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i)
    expect(state.orderValidationErrors).toEqual([])
    expect(Object.keys(first.body).sort()).toEqual(['cartId', 'draft', 'shippingAddress'])
    expect(first.body.cartId).toBe('CRT-C-1')
    expect(first.body.draft).toBe(true)
    expect(first.body.shippingAddress).toMatchObject({
      name: 'Li Wei', phone: '13800000000', city: 'Shanghai', detail: '1 Bund',
    })
    expect(Object.keys(first.body.shippingAddress).every((key) => CHECKOUT_ADDRESS_FIELDS.has(key))).toBe(true)
    expect(JSON.stringify(first.body)).not.toMatch(/quoteId|checkoutCartId|totalAmount|customerId|"items"/)
  })

  test('wrong order number readback cannot overwrite the created order or pair another order with the quote for payment', async ({ page }) => {
    await installMockPlatform(page)
    const state = await installSplitAndOrderBackend(page, { loseSplitResponse: false, loseOrderResponse: false })
    state.masterItems = [{ id: 1001, cartId: 101, lineId: 'L1', skuId: 'RING-001', qty: 2, lineStatus: 'Open', version: 1, unitPriceAmount: '25000.00', unitPriceCurrency: 'CNY' }]
    state.checkoutCart = { id: 202, cartNo: 'CRT-C-1', type: 'Checkout', masterCartId: 'CRT-M-1', channel: 'retail', store: 'SH001', customerId: 'SYN-CUST-REG-1001', guest: false, version: 1, cartStatus: 'InPreparation', currency: 'CNY', totalAmount: '25000.00' }
    state.checkoutItems = [{ id: 2001, cartId: 202, lineId: 'CL1', masterCartLineId: 'L1', skuId: 'RING-001', qty: 1, lineStatus: 'Open', version: 0, unitPriceAmount: '25000.00', unitPriceCurrency: 'CNY' }]
    state.links = [{ id: 1, masterCartId: 'CRT-M-1', masterLineId: 'L1', checkoutCartId: 'CRT-C-1', checkoutLineId: 'CL1', qty: 1, checkoutCartDbId: 202 }]
    state.quote = {
      quoteNo: 'QTE-REC-1', status: 'ACTIVE', channel: 'retail', storeCode: 'SH001', currency: 'CNY',
      customerId: 'SYN-CUST-REG-1001', customerTier: 'gold', cartId: 'CRT-M-1', checkoutCartId: 'CRT-C-1',
      totalAmount: 25000, priceSource: 'SYNTHETIC_PRICE_BOOK', priceVersion: 'synthetic-v1', roundingMode: 'HALF_UP',
      policyReleaseId: 'REL-1', policyVersion: 'v1', expiresAt: '2026-12-27T10:00:00Z',
      lines: [{ sku: 'RING-001', quantity: 1, unitPrice: 25000, lineTotal: 25000, currency: 'CNY', lineId: 'CL1' }],
    }
    // Every order readback (create readback and manual requery) returns a different order reference.
    await page.route(/\/api\/v1\/orders\/(?:by-order-no\/)?ORD-REC-1$/, async (route) => {
      await fulfill(route, {
        orderNo: 'ORD-OTHER', orderNumber: 'ORD-OTHER', quoteNo: 'QTE-OTHER',
        status: 'DRAFT', totalAmount: 999999, currency: 'CNY',
      })
    })
    const intentRequests: Array<{ key: string; body: any }> = []
    await page.route(/\/api\/v1\/payment-intents(?:\?.*)?$/, async (route) => {
      if (route.request().method() === 'GET') {
        await fulfill(route, [])
        return
      }
      intentRequests.push({
        key: route.request().headers()['idempotency-key'] || '',
        body: route.request().postDataJSON() || {},
      })
      await fulfill(route, {
        intentNo: 'INT-REC-1', orderNo: 'ORD-REC-1', quoteNo: 'QTE-REC-1',
        status: 'CREATED', amount: 25000, currency: 'CNY',
      })
    })

    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/commerce?quoteNo=QTE-REC-1')
    await expect(page.getByTestId('quote-result')).toContainText('QTE-REC-1', { timeout: 10000 })
    await page.getByTestId('quote-result').getByRole('button', { name: 'Create Order' }).click()
    await expect(page.getByTestId('order-result')).toContainText('ORD-REC-1', { timeout: 10000 })
    await expect(page.getByTestId('order-result')).not.toContainText('ORD-OTHER')

    // Wrong-number requery must keep the validated order and surface the lookup error.
    await page.getByRole('button', { name: 'Re-query original order' }).click()
    await expect(page.getByRole('alert').filter({ hasText: /Failed to read original order/ }).first()).toBeVisible({ timeout: 10000 })
    await expect(page.getByTestId('order-result')).toContainText('ORD-REC-1')
    await expect(page.getByTestId('order-result')).not.toContainText('ORD-OTHER')

    await page.getByRole('button', { name: 'Create Payment Intent' }).click()
    await expect(page.getByTestId('intent-result')).toContainText('INT-REC-1', { timeout: 10000 })
    expect(intentRequests).toHaveLength(1)
    expect(intentRequests[0].body.orderNo).toBe('ORD-REC-1')
    expect(intentRequests[0].body.quoteNo).toBe('QTE-REC-1')
    expect(JSON.stringify(intentRequests[0].body)).not.toContain('ORD-OTHER')
    expect(JSON.stringify(intentRequests[0].body)).not.toContain('QTE-OTHER')
    expect(intentRequests[0].key).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i)
  })


  test('normal split success keeps un-split lines intact and syncs the split line draft before direct quantity confirm', async ({ page }) => {
    await installMockPlatform(page)
    const state = await installSplitAndOrderBackend(page, { loseSplitResponse: false, loseOrderResponse: false })
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.goto('/commerce')
    await expect(page.locator('#sales-channel')).toHaveValue('retail')
    await page.locator('#sales-create-basket').click()
    await expect(page.getByTestId('basket-id')).toContainText('CRT-M-1')

    // Add split candidate RING-001 x3
    await page.locator('#sales-qty').fill('3')
    await page.locator('#sales-add-line').click()
    const ringRow = page.locator('tr', { hasText: 'RING-001' }).first()
    await expect(ringRow.locator('input[type="number"]').first()).toHaveValue('3')

    // Add unaffected line BAG-001 x4
    await page.locator('#sales-sku').click()
    await page.locator('#sales-sku-search').fill('BAG-001')
    const bagOption = page.locator('#sales-sku-listbox').getByRole('option', { name: /BAG-001/ }).first()
    await expect(bagOption).toBeVisible({ timeout: 10000 })
    await bagOption.click()
    await expect(page.locator('#sales-sku')).toContainText('BAG-001')
    await page.locator('#sales-qty').fill('4')
    await page.locator('#sales-add-line').click()
    const bagRow = page.locator('tr', { hasText: 'BAG-001' }).first()
    await expect(bagRow.locator('input[type="number"]').first()).toHaveValue('4')

    // Select only RING-001 x1 for partial checkout.
    await bagRow.getByRole('checkbox').uncheck()
    await ringRow.getByRole('checkbox').check()
    await ringRow.locator('[data-testid^="checkout-qty-"]').fill('1')
    await expect(ringRow).toContainText('Remaining 2')
    await page.getByTestId('split-checkout-button').click()
    await expect(page.getByTestId('checkout-id')).toContainText('CRT-C-1', { timeout: 10000 })
    await expect(ringRow.locator('input[type="number"]').first()).toHaveValue('2')
    await expect(bagRow.locator('input[type="number"]').first()).toHaveValue('4')
    expect(state.splitMutations).toBe(1)
    expect(state.masterItems.find((i: any) => i.skuId === 'RING-001').qty).toBe(2)
    expect(state.masterItems.find((i: any) => i.skuId === 'BAG-001').qty).toBe(4)

    // Directly confirm RING-001 quantity without editing: must send 2, not stale 3.
    const updateRequests: any[] = []
    page.on('request', (req) => {
      if (req.method() === 'PUT' && /\/api\/v1\/carts\/CRT-M-1\/items\/L1$/.test(req.url())) updateRequests.push(req.postDataJSON())
    })
    await ringRow.getByRole('button', { name: 'Update basket quantity L1' }).click()
    await expect.poll(() => updateRequests.length).toBe(1)
    expect(Number(updateRequests[0].qty)).toBe(2)
    await expect.poll(() => state.masterItems.find((i: any) => i.skuId === 'RING-001').version).toBeGreaterThan(1)
    expect(state.masterItems.find((i: any) => i.skuId === 'RING-001').qty).toBe(2)
    await expect(ringRow.locator('input[type="number"]').first()).toHaveValue('2')
    await expect(bagRow.locator('input[type="number"]').first()).toHaveValue('4')
    expect(state.masterItems.find((i: any) => i.skuId === 'BAG-001').qty).toBe(4)
  })

  test('a 403 reading the original basket stops pending split recovery without replaying the key', async ({ page }) => {
    await installMockPlatform(page)
    const state = await installSplitAndOrderBackend(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.waitForURL(/\/dashboard/, { timeout: 10000 })
    await page.evaluate(() => {
      localStorage.setItem('i18nextLng', 'en')
      localStorage.setItem('ce:sales:state:maison-cartier', JSON.stringify({
        masterId: 101, checkoutId: null, quoteNo: null, orderNo: null, intentNo: null, intentKey: null,
        _ceOwner: 'sys_admin',
      }))
      localStorage.setItem('ce:sales:split-key:maison-cartier', JSON.stringify({
        masterId: 101,
        key: '01940838-e40a-7111-8222-89abcdef0456',
        lines: [{ lineId: 'L1', quantity: 1, version: 0 }],
        hash: '',
        _ceOwner: 'sys_admin',
      }))
    })
    await page.route(/\/api\/v1\/carts\/101(?:\?.*)?$/, async (route) => {
      if (route.request().method() === 'GET') {
        await fulfillError(route, 403, 'basket is outside the current authorization scope')
        return
      }
      await route.fallback()
    })
    await page.goto('/commerce')
    await expect(page.getByRole('status').filter({ hasText: /Original Order Readback|Basket|basket/i }).first()).toBeVisible({ timeout: 10000 })
    expect(state.splitRequests).toHaveLength(0)
    expect(state.splitMutations).toBe(0)
    expect(await page.evaluate(() => localStorage.getItem('ce:sales:split-key:maison-cartier'))).toContain('01940838-e40a-7111-8222-89abcdef0456')
  })

  test('account A pending split is never visible or replayed by account B in the same Maison, and A still recovers its original key', async ({ page }) => {
    await installMockPlatform(page)
    const state = await installSplitAndOrderBackend(page)
    await page.route(/\/admin\/api\/v1\/auth\/login$/, async (route) => {
      const body = route.request().postDataJSON() || {}
      const username = String(body.username || 'admin')
      const token = btoa(JSON.stringify({
        sub: username, roles: ['sys_admin'], iat: Date.now(), exp: Date.now() + 3600_000,
        tenant: 'maison-a', maison: 'maison-a', workspaceId: 'maison-cartier',
      }))
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'account-isolation-login',
          data: { success: true, token, userId: username, roles: ['sys_admin'], expiresIn: 3600 },
        }),
      })
    })
    await page.addInitScript(() => {
      localStorage.setItem('current_workspace_id', 'maison-cartier')
      localStorage.setItem('i18nextLng', 'en')
    })
    let basketReadMode: 'ok' | '401' | '403' = 'ok'
    let basketGets = 0
    await page.route(/\/api\/v1\/carts\/101(?:\?.*)?$/, async (route) => {
      if (route.request().method() !== 'GET') {
        await route.fallback()
        return
      }
      basketGets += 1
      if (basketReadMode === '401') {
        await fulfillError(route, 401, 'session expired')
        return
      }
      if (basketReadMode === '403') {
        await fulfillError(route, 403, 'basket forbidden for this account')
        return
      }
      await route.fallback()
    })

    const login = async (username: string) => {
      await page.goto('/login')
      await page.getByLabel('Username').fill(username)
      await page.getByRole('textbox', { name: 'Password' }).fill('local-dev')
      await page.getByRole('button', { name: 'Sign In' }).click()
      await expect(page).toHaveURL(/\/dashboard/, { timeout: 10000 })
    }

    // Account A creates a 3-qty line and sends a partial split whose response is lost.
    await login('user-a')
    await page.goto('/commerce')
    await expect(page.locator('#sales-channel')).toHaveValue('retail')
    await page.locator('#sales-create-basket').click()
    await expect(page.getByTestId('basket-id')).toContainText('CRT-M-1')
    await page.locator('#sales-qty').fill('3')
    await page.locator('#sales-add-line').click()
    const lineRow = page.locator('tr', { hasText: 'RING-001' }).first()
    await expect(lineRow.locator('input[type="number"]').first()).toHaveValue('3')
    await lineRow.locator('[data-testid^="checkout-qty-"]').fill('1')
    await page.getByTestId('split-checkout-button').click()
    await expect(page.getByRole('alert').filter({ hasText: /Network request failed|Partial checkout failed/ }).first()).toBeVisible({ timeout: 10000 })
    expect(state.splitRequests).toHaveLength(1)
    expect(state.splitMutations).toBe(1)
    const originalKey = state.splitRequests[0].key
    expect(originalKey).toBeTruthy()
    expect(await page.evaluate(() => {
      const raw = localStorage.getItem('ce:sales:split-key:maison-cartier')
      return raw ? JSON.parse(raw)._ceOwner : null
    })).toBe('user-a')

    // A's session expires (401) while the split is still pending.
    basketReadMode = '401'
    await page.reload()
    await expect(page).toHaveURL(/\/login/)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()
    expect(state.splitRequests).toHaveLength(1)
    const readsBeforeB = basketGets
    expect(readsBeforeB).toBeGreaterThan(0)

    // Account B logs into the same Maison. Reading A's basket would be 403, but B must
    // neither read it nor replay A's pending split key/body under B's identity.
    await login('user-b')
    basketReadMode = '403'
    await page.goto('/commerce')
    await expect(page.getByTestId('basket-context-step')).toBeVisible({ timeout: 10000 })
    await expect(page.getByTestId('basket-id')).toHaveCount(0)
    expect(basketGets).toBe(readsBeforeB)
    expect(state.splitRequests).toHaveLength(1)
    expect(state.splitMutations).toBe(1)

    // Return to account A without logout wiping drafts: A still recovers the original key once.
    await page.evaluate(() => {
      localStorage.removeItem('access_token')
      localStorage.removeItem('user_roles')
      localStorage.removeItem('user_id')
      localStorage.removeItem('current_workspace_id')
    })
    basketReadMode = 'ok'
    await login('user-a')
    await page.goto('/commerce')
    await expect(page.getByTestId('basket-id')).toContainText('CRT-M-1', { timeout: 10000 })
    await expect(page.getByTestId('checkout-id')).toContainText('CRT-C-1', { timeout: 10000 })
    expect(state.splitRequests).toHaveLength(2)
    expect(state.splitRequests[0].key).toBe(originalKey)
    expect(state.splitRequests[1].key).toBe(originalKey)
    expect(JSON.stringify(state.splitRequests[1].lines)).toBe(JSON.stringify(state.splitRequests[0].lines))
    expect(state.splitMutations).toBe(1)
    expect(await page.evaluate(() => localStorage.getItem('ce:sales:split-key:maison-cartier'))).toBeNull()
  })
})
