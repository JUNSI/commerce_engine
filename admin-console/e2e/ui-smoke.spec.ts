import { test, expect, demoLogin } from './support/ui-fixture'

// Browser-only checks against synthetic responses and the local application.
test('anonymous protected route redirects to the login UI', async ({ page }) => {
  await page.goto('/dashboard')
  await expect(page).toHaveURL(/\/login$/)
  await expect(page.getByRole('button', { name: 'Sign In', exact: true })).toBeVisible()
})

test('demo operator login renders its shell despite unavailable backend', async ({ page, browser }) => {
  await demoLogin(page, 'ops')
  console.log(`UI-only local browser: ${browser.version()}`)
  await expect(page.getByRole('heading', { name: 'Work Queue', exact: true })).toBeVisible()
  await expect(page.getByText('Some data sources unavailable', { exact: true })).toBeVisible()
  await expect(page.locator('nav').getByText('ops', { exact: true }).first()).toBeVisible()
  await expect(page.locator('nav').getByRole('button', { name: /Operations/ })).toBeVisible()
})

test('demo logout clears browser credentials and returns to login', async ({ page }) => {
  await demoLogin(page, 'ops')
  await page.locator('nav').getByRole('button', { name: /ops/ }).click()
  await page.getByRole('button', { name: /Logout|Sign Out/i }).click()
  await expect(page).toHaveURL(/\/login$/)
  expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()
  expect(await page.evaluate(() => localStorage.getItem('user_roles'))).toBeNull()
})

test('a credential change in another tab replaces cached work and ignores a late denial', async ({ page, context }) => {
  const nextToken = 'fixture-active-scope-b'
  const oldWork = 'Work for original scope'
  const newWork = 'Work for replacement scope'
  let releaseDenial!: () => void
  const heldDenial = new Promise<void>(resolve => { releaseDenial = resolve })
  let releaseWork!: () => void
  const heldWork = new Promise<void>(resolve => { releaseWork = resolve })
  let oldRequestStarted = false
  const isReplacement = (headers: Record<string, string>) => headers.authorization === `Bearer ${nextToken}`

  await page.route('**/admin/api/v1/works?*', async route => {
    const replacement = isReplacement(route.request().headers())
    if (replacement) await heldWork
    await route.fulfill({ json: { data: [{
      id: 1, type: 'ORDER', status: 'pending', priority: 'P1',
      title: replacement ? newWork : oldWork,
    }], total: 1, page: 0, size: 10 } })
  })
  await page.route('**/admin/api/v1/dashboard/kpi', async route => {
    if (isReplacement(route.request().headers())) {
      await route.fulfill({ json: {} })
      return
    }
    oldRequestStarted = true
    await heldDenial
    await route.fulfill({ status: 401, json: { code: '401' } })
  })

  try {
    await demoLogin(page, 'ops')
    await expect(page.getByText(oldWork, { exact: true })).toBeVisible()
    await expect.poll(() => oldRequestStarted).toBe(true)

    const otherTab = await context.newPage()
    await otherTab.goto('/login')
    await otherTab.evaluate(token => localStorage.setItem('access_token', token), nextToken)
    await expect(page.getByText(oldWork, { exact: true })).toHaveCount(0)
    await expect(page.getByText(newWork, { exact: true })).toHaveCount(0)

    const lateDenial = page.waitForResponse(response =>
      response.url().endsWith('/admin/api/v1/dashboard/kpi') && response.status() === 401)
    releaseDenial()
    await lateDenial
    releaseWork()
    await expect(page.getByText(newWork, { exact: true })).toBeVisible()
    await expect(page.getByText(oldWork, { exact: true })).toHaveCount(0)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBe(nextToken)

    await otherTab.evaluate(() => localStorage.removeItem('access_token'))
    await expect(page).toHaveURL(/\/login$/)
    await expect(page.getByText(newWork, { exact: true })).toHaveCount(0)
  } finally {
    releaseDenial()
    releaseWork()
  }
})

test('a request keeps the session identity captured with its bearer', async ({ page }) => {
  const firstToken = btoa(JSON.stringify({
    sub: 'fixture-operator', roles: ['ops'], iat: Date.now(), exp: Date.now() + 30 * 60 * 1000,
  }))
  let sentAuthorization: string | undefined
  await page.route('**/admin/api/v1/session-overlap-fixture', async route => {
    sentAuthorization = route.request().headers().authorization
    await route.fulfill({ json: { scope: 'fixture-first-session' } })
  })
  await page.goto('/login')

  const result = await page.evaluate(async firstBearer => {
    const path = '/src/services/api.ts'
    const { default: api } = await import(path)
    localStorage.setItem('access_token', firstBearer)
    localStorage.setItem('user_roles', '["ops"]')
    localStorage.setItem('user_id', 'fixture-operator')
    const getItem = Storage.prototype.getItem
    Storage.prototype.getItem = function(key: string) {
      const value = getItem.call(this, key)
      // Apply the replacement after the bearer has been read and before dispatch.
      if (this === localStorage && key === 'user_roles') {
        Storage.prototype.getItem = getItem
        localStorage.setItem('access_token', 'fixture-replacement-session')
      }
      return value
    }
    try {
      await api.get('/admin/api/v1/session-overlap-fixture')
      return { outcome: 'success', token: localStorage.getItem('access_token') }
    } catch (failure: unknown) {
      const outcome = failure instanceof Error ? failure.name : 'unknown'
      return { outcome, token: localStorage.getItem('access_token') }
    } finally {
      Storage.prototype.getItem = getItem
    }
  }, firstToken)
  expect(sentAuthorization).toBe(`Bearer ${firstToken}`)
  expect(result).toEqual({ outcome: 'CanceledError', token: 'fixture-replacement-session' })
})

test('order list and detail requests identify the admin channel', async ({ page }) => {
  const channels: (string | undefined)[] = []
  await page.route('**/admin/api/v1/orders**', async route => {
    const channel = route.request().headers()['x-channel']
    channels.push(channel)
    const status = channel === 'ADMIN' ? 200 : 400
    await route.fulfill({ status, json: { code: String(status), data: {} } })
  })
  await demoLogin(page, 'ops')

  await page.evaluate(async () => {
    const path = '/src/services/api.ts'
    const { orderApi } = await import(path)
    await orderApi.list({ page: 0, size: 10 })
    await orderApi.get(123)
  })
  expect(channels).toEqual(['ADMIN', 'ADMIN'])
})
