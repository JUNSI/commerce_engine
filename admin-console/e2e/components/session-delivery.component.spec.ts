import { test, expect } from '@playwright/test'
import { installMockPlatform } from '../support/mockApi'

test.use({ storageState: { cookies: [], origins: [] } })

function mockJwt(sub: string, roles: string[]) {
  return btoa(JSON.stringify({ sub, roles, iat: Date.now() / 1000, exp: Math.floor(Date.now() / 1000) + 3600 }))
}

test.describe('P0-1 real login & workspace session delivery', () => {
  test('login uses server workspace discovery, switches workspace with a fresh scoped token and clears state on logout', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/auth\/login$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'login-test',
          data: { success: true, token: mockJwt('admin', ['sys_admin']), userId: 'admin', roles: ['sys_admin'], expiresIn: 3600 },
        }),
      })
    })
    const sessionRequests: string[] = []
    page.on('request', (req) => {
      if (/\/api\/v1\/workspaces\/[^/]+\/session$/.test(req.url())) sessionRequests.push(req.url())
    })

    await page.goto('/login')
    await page.getByLabel('Username').fill('admin')
    await page.getByRole('textbox', { name: 'Password' }).fill('local-dev')
    await page.getByRole('button', { name: 'Sign In' }).click()
    await expect(page).toHaveURL(/\/dashboard/)
    await expect(page.locator('#workspace-switcher')).toHaveValue('group-richemont')
    expect(sessionRequests.some((url) => url.endsWith('/workspaces/group-richemont/session'))).toBeTruthy()

    // Switch from Group to Maison: server session returns a workspace-scoped token.
    const trigger = page.locator('#workspace-switcher').locator('xpath=preceding-sibling::button')
    await trigger.click()
    await page.getByRole('listbox').getByRole('option', { name: 'Cartier Maison' }).click()
    await expect(page.locator('#workspace-switcher')).toHaveValue('maison-cartier')
    expect(sessionRequests.some((url) => url.endsWith('/workspaces/maison-cartier/session'))).toBeTruthy()
    const tokenPayload = await page.evaluate(() => {
      const raw = localStorage.getItem('access_token') || ''
      const payload = raw.split('.').length === 3 ? raw.split('.')[1] : raw
      return JSON.parse(atob(payload.replace(/-/g, '+').replace(/_/g, '/')))
    })
    expect(tokenPayload.workspaceId).toBe('maison-cartier')
    expect(tokenPayload.tenant).toBe('maison-a')

    // Seed workspace-scoped drafts/session values, then logout and verify complete cleanup.
    await page.evaluate(() => {
      localStorage.setItem('ce:sales:state:maison-cartier', JSON.stringify({ masterId: 99 }))
      localStorage.setItem('ce:draft:policy', '{"draft":true}')
      sessionStorage.setItem('ce_oidc_refresh_token', 'secret-refresh')
      sessionStorage.setItem('ce_oidc_state', 'state-1')
    })
    await page.getByTestId('user-menu-button').click()
    await page.getByRole('menuitem', { name: 'Logout' }).click()
    await expect(page).toHaveURL(/\/login/)
    const cleared = await page.evaluate(() => ({
      token: localStorage.getItem('access_token'),
      roles: localStorage.getItem('user_roles'),
      userId: localStorage.getItem('user_id'),
      workspace: localStorage.getItem('current_workspace_id'),
      draft: localStorage.getItem('ce:draft:policy'),
      sales: localStorage.getItem('ce:sales:state:maison-cartier'),
      refresh: sessionStorage.getItem('ce_oidc_refresh_token'),
      state: sessionStorage.getItem('ce_oidc_state'),
    }))
    expect(cleared).toEqual({ token: null, roles: null, userId: null, workspace: null, draft: null, sales: null, refresh: null, state: null })

    // Refresh after logout keeps the login screen and never restores a token.
    await page.reload()
    await expect(page).toHaveURL(/\/login/)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()
  })

  test('failed login and failed workspace bootstrap never fall back to a local token', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/auth\/login$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'login-fail',
          data: { success: false, message: 'Invalid username or password' },
        }),
      })
    })
    await page.goto('/login')
    await page.getByLabel('Username').fill('admin')
    await page.getByRole('textbox', { name: 'Password' }).fill('wrong-password')
    await page.getByRole('button', { name: 'Sign In' }).click()
    await expect(page.getByRole('alert')).toBeVisible()
    await expect(page).toHaveURL(/\/login/)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()
    await page.reload()
    await expect(page).toHaveURL(/\/login/)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()

    // Valid credentials but workspace discovery unavailable: clear the issued token, stay logged out.
    await page.route(/\/admin\/api\/v1\/auth\/login$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'login-ok',
          data: { success: true, token: mockJwt('admin', ['sys_admin']), userId: 'admin', roles: ['sys_admin'], expiresIn: 3600 },
        }),
      })
    })
    await page.route(/\/api\/v1\/workspaces$/, async (route) => {
      await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ code: 'DEPENDENCY_UNAVAILABLE', message: 'workspace service unavailable' }) })
    })
    await page.getByLabel('Username').fill('admin')
    await page.getByRole('textbox', { name: 'Password' }).fill('local-dev')
    await page.getByRole('button', { name: 'Sign In' }).click()
    await expect(page.getByRole('alert')).toBeVisible()
    await expect(page).toHaveURL(/\/login/)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()
    await page.reload()
    await expect(page).toHaveURL(/\/login/)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()
  })

  test('401 clears auth and redirects while 403 stays on page without clearing session', async ({ page }) => {
    await installMockPlatform(page)
    await page.goto('/login')
    await page.evaluate(() => {
      const now = Date.now()
      const token = btoa(JSON.stringify({
        sub: 'sys_admin', roles: ['sys_admin'], iat: now, exp: now + 3600_000,
        tenant: 'maison-a', maison: 'maison-a', workspaceId: 'maison-cartier', workspaceType: 'maison',
      }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'sys_admin')
      localStorage.setItem('current_workspace_id', 'maison-cartier')
      localStorage.setItem('i18nextLng', 'en')
    })
    await page.route(/\/api\/v1\/config\/effective/, async (route) => {
      await route.fulfill({ status: 403, contentType: 'application/json', body: JSON.stringify({ code: 'FORBIDDEN', message: 'Permission denied' }) })
    })
    await page.goto('/workspace')
    await expect(page).toHaveURL(/\/workspace/)
    await expect(page.locator('#workspace-switcher')).toHaveValue('maison-cartier')
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).not.toBeNull()

    await page.route(/\/api\/v1\/workspaces\/[^/]+\/session$/, async (route) => {
      await route.fulfill({ status: 401, contentType: 'application/json', body: JSON.stringify({ code: 'UNAUTHORIZED', message: 'expired' }) })
    })
    const trigger = page.locator('#workspace-switcher').locator('xpath=preceding-sibling::button')
    await trigger.click()
    await page.getByRole('listbox').getByRole('option', { name: 'Richemont Group' }).click()
    await expect(page).toHaveURL(/\/login/)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()
  })

  test('workspace session response without a token is rejected and never enters the console', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/auth\/login$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'missing-token-login',
          data: { success: true, token: mockJwt('admin', ['sys_admin']), userId: 'admin', roles: ['sys_admin'], expiresIn: 3600 },
        }),
      })
    })
    await page.route(/\/api\/v1\/workspaces\/[^/]+\/session$/, async (route) => {
      const id = decodeURIComponent(route.request().url().match(/workspaces\/([^/]+)\/session/)?.[1] || 'group-richemont')
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'missing-session-token',
          data: {
            workspace: {
              id, name: id.startsWith('group') ? 'Richemont Group' : 'Cartier Maison',
              type: id.startsWith('group') ? 'group' : 'maison',
              tenantId: id.startsWith('group') ? 'group' : 'maison-a',
            },
            capabilities: [],
            brands: [],
          },
        }),
      })
    })

    await page.goto('/login')
    await page.getByLabel('Username').fill('admin')
    await page.getByRole('textbox', { name: 'Password' }).fill('local-dev')
    await page.getByRole('button', { name: 'Sign In' }).click()
    await expect(page.getByRole('alert')).toBeVisible()
    await expect(page).toHaveURL(/\/login/)
    await expect(page.locator('#workspace-switcher')).toHaveCount(0)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()
    await page.reload()
    await expect(page).toHaveURL(/\/login/)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()
  })

  test('existing token bootstrap with an incomplete workspace session clears auth and redirects to login', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/api\/v1\/workspaces\/[^/]+\/session$/, async (route) => {
      const id = decodeURIComponent(route.request().url().match(/workspaces\/([^/]+)\/session/)?.[1] || 'maison-cartier')
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'missing-session-token-bootstrap',
          data: {
            workspace: {
              id, name: 'Cartier Maison', type: id.startsWith('group') ? 'group' : 'maison',
              tenantId: id.startsWith('group') ? 'group' : 'maison-a',
            },
            capabilities: [],
            brands: [],
          },
        }),
      })
    })
    await page.goto('/login')
    await page.evaluate(() => {
      localStorage.setItem('access_token', btoa(JSON.stringify({
        sub: 'admin', roles: ['sys_admin'], iat: Date.now(), exp: Date.now() + 3600_000,
        tenant: 'maison-a', maison: 'maison-a', workspaceId: 'maison-cartier',
      })))
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'admin')
      localStorage.setItem('current_workspace_id', 'maison-cartier')
    })
    await page.goto('/commerce')
    await expect(page).toHaveURL(/\/login/)
    expect(await page.evaluate(() => localStorage.getItem('access_token'))).toBeNull()
    await expect(page.locator('#workspace-switcher')).toHaveCount(0)
  })
})
