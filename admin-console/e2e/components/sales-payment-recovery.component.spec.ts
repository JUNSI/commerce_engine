import { test, expect, type Page, type Route } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

async function fulfill(route: Route, data: unknown, status = 200) {
  await route.fulfill({
    status,
    contentType: 'application/json',
    body: JSON.stringify({
      code: status === 200 || status === 201 ? '200' : 'ERROR',
      message: 'success',
      data,
      traceId: 'payment-recovery-test',
    }),
  })
}

async function fulfillError(route: Route, status: number, code: string, message: string) {
  await route.fulfill({
    status,
    contentType: 'application/json',
    body: JSON.stringify({ code, message, traceId: 'payment-recovery-test' }),
  })
}

interface PaymentState {
  listMode: 'ok' | '503' | '403'
  listRequests: number
  intents: any[]
  createRequests: Array<{ key: string; body: any }>
  loseNextResponse: boolean
}

async function installPaymentBackend(page: Page): Promise<PaymentState> {
  const state: PaymentState = {
    listMode: 'ok',
    listRequests: 0,
    intents: [],
    createRequests: [],
    loseNextResponse: false,
  }
  const quote = {
    quoteNo: 'QTE-PAY-1', status: 'ACTIVE', channel: 'retail', storeCode: 'SH001', boutiqueCode: 'SH001',
    currency: 'CNY', customerId: 'SYN-CUST-REG-1001', customerTier: 'gold',
    cartId: 'CRT-M-1', checkoutCartId: 'CRT-C-1', totalAmount: 25000,
    priceSource: 'SYNTHETIC_PRICE_BOOK', priceSourceVersion: 'synthetic-v1', roundingMode: 'HALF_UP',
    policyReleaseId: 'REL-1', policyVersion: 'v1', expiresAt: '2027-12-27T10:00:00Z',
    lines: [{
      lineId: 'L1', checkoutLineId: 'CL1', sku: 'RING-001', productName: 'Ring',
      quantity: 1, unitPrice: 25000, lineTotal: 25000, currency: 'CNY',
    }],
  }
  const order = {
    id: 301, orderNo: 'ORD-PAY-1', orderNumber: 'ORD-PAY-1', status: 'DRAFT', quoteNo: 'QTE-PAY-1',
    customerId: 'SYN-CUST-REG-1001', totalAmount: 25000, currency: 'CNY', channel: 'RETAIL',
    policyReleaseId: 'REL-1', policyVersion: 'v1',
    items: [{ sku: 'RING-001', quantity: 1, unitPrice: 25000, lineTotal: 25000, currency: 'CNY' }],
  }
  await page.route(/\/api\/v1\/quotes\/price-book$/, async (route) => {
    await fulfill(route, [{
      sku: 'RING-001', productName: 'Ring', unitPrice: '25000.00',
      currency: 'CNY', priceVersion: 'synthetic-v1', source: 'SYNTHETIC_PRICE_BOOK',
    }])
  })
  await page.route(/\/api\/v1\/quotes\/QTE-PAY-1$/, async (route) => {
    await fulfill(route, quote)
  })
  await page.route(/\/api\/v1\/orders\/(?:by-order-no\/)?ORD-PAY-1$/, async (route) => {
    await fulfill(route, order)
  })
  await page.route(/\/api\/v1\/payment-intents(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'GET') {
      state.listRequests += 1
      if (state.listMode === '503') {
        await fulfillError(route, 503, 'DEPENDENCY_UNAVAILABLE', 'Payment Runtime unavailable')
        return
      }
      if (state.listMode === '403') {
        await fulfillError(route, 403, 'FORBIDDEN', 'Permission denied')
        return
      }
      await fulfill(route, state.intents.slice())
      return
    }
    if (route.request().method() === 'POST') {
      const key = route.request().headers()['idempotency-key'] || ''
      const body = route.request().postDataJSON() || {}
      state.createRequests.push({ key, body })
      let existing = state.intents.find((item: any) => item.idempotencyKey === key)
      if (!existing) {
        existing = {
          intentNo: 'INT-PAY-1', idempotencyKey: key,
          orderNo: body.orderNo, quoteNo: body.quoteNo, status: 'CREATED',
          amount: body.amount, currency: body.currency,
          paymentMethod: body.paymentMethod, attempts: [],
        }
        state.intents.push(existing)
      }
      if (state.loseNextResponse) {
        // The server committed the intent, but the response was lost before reaching the page.
        state.loseNextResponse = false
        await route.abort('failed')
        return
      }
      await fulfill(route, existing)
      return
    }
    await route.fallback()
  })
  return state
}

async function openPaymentContext(page: Page) {
  await installMockPlatform(page)
  const state = await installPaymentBackend(page)
  await loginAsMock(page, 'sys_admin', 'maison-cartier')
  await page.waitForURL(/\/dashboard/, { timeout: 10000 })
  await page.goto('/commerce?quoteNo=QTE-PAY-1&orderNo=ORD-PAY-1')
  await expect(page.getByTestId('quote-result')).toContainText('QTE-PAY-1', { timeout: 10000 })
  await expect(page.getByTestId('order-result')).toContainText('ORD-PAY-1', { timeout: 10000 })
  await expect.poll(() => state.listRequests).toBeGreaterThan(0)
  return state
}

test.describe('P0-2/VS-16 payment pending-key recovery', () => {
  test.use({ storageState: { cookies: [], origins: [] } })

  test('lost create response followed by a 503 list query retries with the same persisted key and creates one intent', async ({ page }) => {
    const state = await openPaymentContext(page)
    const createButton = page.getByRole('button', { name: 'Create Payment Intent' })
    await expect(createButton).toBeEnabled()
    state.loseNextResponse = true
    await createButton.click()
    await expect(page.getByRole('alert').filter({ hasText: /Failed to create payment intent|Network/ }).first()).toBeVisible({ timeout: 10000 })
    expect(state.createRequests).toHaveLength(1)
    expect(state.intents).toHaveLength(1)
    const firstKey = state.createRequests[0].key
    expect(firstKey).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i)

    state.listMode = '503'
    const listBefore = state.listRequests
    await createButton.click()
    await expect(page.getByTestId('intent-result')).toContainText('INT-PAY-1', { timeout: 10000 })
    expect(state.listRequests).toBeGreaterThan(listBefore)
    expect(state.createRequests).toHaveLength(2)
    expect(state.createRequests[1].key).toBe(firstKey)
    expect(JSON.stringify(state.createRequests[1].body)).toBe(JSON.stringify(state.createRequests[0].body))
    expect(state.intents).toHaveLength(1)
    expect(state.createRequests[0].body.orderNo).toBe('ORD-PAY-1')
    expect(state.createRequests[0].body.quoteNo).toBe('QTE-PAY-1')
  })

  test('reload during a lost response keeps the pending key even when the recovery list query returns 503', async ({ page }) => {
    const state = await openPaymentContext(page)
    const createButton = page.getByRole('button', { name: 'Create Payment Intent' })
    await expect(createButton).toBeEnabled()
    state.loseNextResponse = true
    await createButton.click()
    await expect(page.getByRole('alert').filter({ hasText: /Failed to create payment intent|Network/ }).first()).toBeVisible({ timeout: 10000 })
    expect(state.createRequests).toHaveLength(1)
    const firstKey = state.createRequests[0].key
    expect(state.intents).toHaveLength(1)

    state.listMode = '503'
    await page.reload()
    await expect(page.getByTestId('quote-result')).toContainText('QTE-PAY-1', { timeout: 10000 })
    await expect(page.getByTestId('order-result')).toContainText('ORD-PAY-1', { timeout: 10000 })
    const reloadedButton = page.getByRole('button', { name: 'Create Payment Intent' })
    await expect(reloadedButton).toBeEnabled()
    await reloadedButton.click()
    await expect(page.getByTestId('intent-result')).toContainText('INT-PAY-1', { timeout: 10000 })
    expect(state.createRequests).toHaveLength(2)
    expect(state.createRequests[1].key).toBe(firstKey)
    expect(JSON.stringify(state.createRequests[1].body)).toBe(JSON.stringify(state.createRequests[0].body))
    expect(state.intents).toHaveLength(1)
  })

  test('403 on the recovery list query stops without creating another intent; a later query recovers the original intent', async ({ page }) => {
    const state = await openPaymentContext(page)
    const createButton = page.getByRole('button', { name: 'Create Payment Intent' })
    await expect(createButton).toBeEnabled()
    state.loseNextResponse = true
    await createButton.click()
    await expect(page.getByRole('alert').filter({ hasText: /Failed to create payment intent|Network/ }).first()).toBeVisible({ timeout: 10000 })
    expect(state.createRequests).toHaveLength(1)
    const firstKey = state.createRequests[0].key

    state.listMode = '403'
    const listBefore = state.listRequests
    await createButton.click()
    await expect.poll(() => state.listRequests).toBeGreaterThan(listBefore)
    await expect(createButton).toBeEnabled()
    expect(state.createRequests).toHaveLength(1)
    expect(state.intents).toHaveLength(1)
    await expect(page.getByRole('alert')).toContainText(/permission/i)

    state.listMode = 'ok'
    await createButton.click()
    await expect(page.getByTestId('intent-result')).toContainText('INT-PAY-1', { timeout: 10000 })
    expect(state.createRequests).toHaveLength(1)
    expect(state.createRequests[0].key).toBe(firstKey)
    expect(state.intents).toHaveLength(1)
  })

  test('an existing UNKNOWN intent is recovered by querying and never creates a new intent', async ({ page }) => {
    const state = await openPaymentContext(page)
    state.intents.push({
      intentNo: 'INT-UNK-1', idempotencyKey: 'prior-key',
      orderNo: 'ORD-PAY-1', quoteNo: 'QTE-PAY-1', status: 'UNKNOWN',
      amount: 25000, currency: 'CNY', paymentMethod: 'ALIPAY', attempts: [],
    })
    const createButton = page.getByRole('button', { name: 'Create Payment Intent' })
    await expect(createButton).toBeEnabled()
    await createButton.click()
    await expect(page.getByTestId('intent-result')).toContainText('INT-UNK-1', { timeout: 10000 })
    expect(state.createRequests).toHaveLength(0)
    expect(state.intents).toHaveLength(1)
    await expect(page.getByRole('button', { name: 'Create Payment Intent' })).toHaveCount(0)
  })
})
