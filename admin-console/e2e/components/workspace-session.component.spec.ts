import { test, expect } from '@playwright/test'

async function loginAs(page: any, role: string, workspaceId?: string) {
  await page.goto('/login')
  await page.evaluate((r: string) => {
    const token = btoa(JSON.stringify({ sub: r, roles: [r], iat: Date.now() }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify([r]))
    localStorage.setItem('user_id', r)
  }, role)
  if (workspaceId) {
    await page.evaluate((w: string) => {
      localStorage.setItem('current_workspace_id', w)
    }, workspaceId)
  }
}

async function mockValidate(page: any, handler: () => { valid: boolean; workspaceId?: string }) {
  await page.route('/admin/api/v1/auth/validate', async (route) => {
    const body = handler()
    await route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) })
  })
}

async function mockValidateOnce(page: any, response: { valid: boolean; workspaceId?: string }, status = 200) {
  await page.route('/admin/api/v1/auth/validate', async (route) => {
    await route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(response) })
  })
}

test.describe('Workspace Session & Cache Isolation', () => {
  test('switching workspace clears previous workspace state', async ({ page }) => {
    await loginAs(page, 'sys_admin', 'maison-1')
    await mockValidateOnce(page, { valid: true, workspaceId: 'maison-1' })
    await page.goto('/workspace')
    await page.waitForSelector('text=Cartier Maison')

    // Select workspace A
    await page.locator('button:has-text("Cartier Maison")').click()
    await page.waitForTimeout(300)
    await expect(page.locator('text=Cartier').first()).toBeVisible()

    // Switch to workspace B
    await mockValidateOnce(page, { valid: true, workspaceId: 'maison-2' })
    await page.locator('button:has-text("Van Cleef & Arpels")').click()
    await page.waitForTimeout(300)

    // Workspace B brand visible in BrandList table, workspace A brand gone
    await expect(page.locator('table tbody tr td:has-text("Van Cleef & Arpels")')).toBeVisible()
    await expect(page.locator('table tbody tr td:has-text("Cartier")')).not.toBeVisible()

    // localStorage updated
    const ws = await page.evaluate(() => localStorage.getItem('current_workspace_id'))
    expect(ws).toBe('maison-2')
  })

  test('logout clears auth and workspace state', async ({ page }) => {
    await loginAs(page, 'sys_admin', 'maison-1')
    await mockValidateOnce(page, { valid: true, workspaceId: 'maison-1' })
    await page.goto('/workspace')
    await page.waitForSelector('text=Cartier Maison')

    // Expand user menu and click logout
    await page.locator('button:has-text("sys_admin")').first().click()
    await page.locator('text=Logout').click()
    await page.waitForURL('/login')

    // Auth and workspace should be cleared
    const token = await page.evaluate(() => localStorage.getItem('access_token'))
    const workspace = await page.evaluate(() => localStorage.getItem('current_workspace_id'))
    const userId = await page.evaluate(() => localStorage.getItem('user_id'))
    expect(token).toBeNull()
    expect(workspace).toBeNull()
    expect(userId).toBeNull()
  })

  test('unauthenticated user is redirected to login', async ({ page }) => {
    await page.goto('/dashboard')
    await page.waitForURL('/login')
    await expect(page.locator('input[placeholder="Enter username"]')).toBeVisible()
  })

  test('workspace A → B → denied → A recovery', async ({ page }) => {
    let currentWorkspace = 'maison-1'
    await loginAs(page, 'sys_admin', 'maison-1')
    await mockValidate(page, () => {
      if (currentWorkspace === 'unauthorized') {
        return { valid: false, workspaceId: 'unauthorized' }
      }
      return { valid: true, workspaceId: currentWorkspace }
    })
    await page.goto('/workspace')
    await page.waitForSelector('text=Cartier Maison')

    // A: select maison-1 (Cartier)
    await page.locator('button:has-text("Cartier Maison")').click()
    await page.waitForTimeout(300)
    await expect(page.locator('text=Cartier').first()).toBeVisible()

    // B: switch to maison-2 (Van Cleef)
    currentWorkspace = 'maison-2'
    await page.locator('button:has-text("Van Cleef & Arpels")').click()
    await page.waitForTimeout(300)
    await expect(page.locator('text=Van Cleef & Arpels').first()).toBeVisible()

    // Unauthorized: switch to unauthorized workspace
    currentWorkspace = 'unauthorized'
    await page.evaluate(() => localStorage.setItem('current_workspace_id', 'unauthorized'))
    await page.goto('/workspace')
    await page.waitForTimeout(500)
    // Should show Workspace Access Denied
    await expect(page.locator('text=Workspace Access Denied')).toBeVisible()

    // Recovery: switch back to A
    currentWorkspace = 'maison-1'
    await page.evaluate(() => localStorage.setItem('current_workspace_id', 'maison-1'))
    await page.goto('/workspace')
    await page.waitForTimeout(500)
    await expect(page.locator('text=Cartier Maison').first()).toBeVisible()
    await expect(page.locator('text=Workspace Access Denied')).not.toBeVisible()
  })

  test('401 response clears auth and redirects to login', async ({ page }) => {
    await loginAs(page, 'sys_admin', 'maison-1')
    await page.route('/admin/api/v1/auth/validate', async (route) => {
      await route.fulfill({ status: 401, contentType: 'application/json', body: JSON.stringify({ valid: false }) })
    })
    await page.goto('/workspace')
    await page.waitForURL('/login')
    const token = await page.evaluate(() => localStorage.getItem('access_token'))
    expect(token).toBeNull()
  })

  test('503 response shows workspace denied without crashing', async ({ page }) => {
    await loginAs(page, 'sys_admin', 'maison-1')
    await page.route('/admin/api/v1/auth/validate', async (route) => {
      await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ valid: false }) })
    })
    await page.goto('/workspace')
    await page.waitForTimeout(500)
    await expect(page.locator('text=Workspace Access Denied')).toBeVisible()
  })

  test('old identity does not leak into new session', async ({ page }) => {
    // First session: ops_lead A with workspace
    await loginAs(page, 'ops_lead', 'maison-1')
    await mockValidateOnce(page, { valid: true, workspaceId: 'maison-1' })
    await page.goto('/workspace')
    await page.waitForSelector('text=Cartier Maison')
    await page.locator('button:has-text("Cartier Maison")').click()
    await page.waitForTimeout(300)

    // Logout
    await page.locator('button:has-text("ops_lead")').first().click()
    await page.locator('text=Logout').click()
    await page.waitForURL('/login')

    // Verify old data cleared
    let oldToken = await page.evaluate(() => localStorage.getItem('access_token'))
    let oldWorkspace = await page.evaluate(() => localStorage.getItem('current_workspace_id'))
    expect(oldToken).toBeNull()
    expect(oldWorkspace).toBeNull()

    // New session: ops_lead B with different workspace
    await loginAs(page, 'ops_lead', 'maison-2')
    await mockValidateOnce(page, { valid: true, workspaceId: 'maison-2' })
    await page.goto('/workspace')
    await page.waitForSelector('text=Van Cleef & Arpels')

    // Should not see old workspace data
    const newWorkspace = await page.evaluate(() => localStorage.getItem('current_workspace_id'))
    expect(newWorkspace).not.toBe('maison-1')
    expect(newWorkspace).toBe('maison-2')
  })
})
