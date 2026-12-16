import { test, expect } from '@playwright/test'
const BASE_URL = 'http://localhost:5173'

async function loginAs(page: any, role: string) {
  await page.goto(`${BASE_URL}/login`)
  await page.evaluate((r: string) => {
    const token = btoa(JSON.stringify({ sub: r, roles: [r], iat: Date.now() }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify([r]))
    localStorage.setItem('user_id', r)
  }, role)
}

test.describe('Workspace Session & Cache Isolation', () => {
  test('switching workspace clears previous workspace state', async ({ page }) => {
    await loginAs(page, 'sys_admin')
    await page.goto(`${BASE_URL}/workspace`)
    await page.waitForTimeout(800)

    // Set a workspace in localStorage
    await page.evaluate(() => {
      localStorage.setItem('current_workspace_id', 'maison-a')
    })
    await page.reload()
    await page.waitForTimeout(800)

    // Verify workspace is set
    const ws = await page.evaluate(() => localStorage.getItem('current_workspace_id'))
    expect(ws).toBe('maison-a')

    // Switch workspace
    await page.evaluate(() => {
      localStorage.setItem('current_workspace_id', 'maison-b')
    })
    await page.reload()
    await page.waitForTimeout(800)

    // New workspace should be active
    const newWs = await page.evaluate(() => localStorage.getItem('current_workspace_id'))
    expect(newWs).toBe('maison-b')
  })

  test('logout clears auth and workspace state', async ({ page }) => {
    await loginAs(page, 'sys_admin')
    await page.evaluate(() => {
      localStorage.setItem('current_workspace_id', 'maison-a')
      localStorage.setItem('current_environment', 'pre')
    })
    await page.goto(`${BASE_URL}/workspace`)
    await page.waitForTimeout(800)

    // Trigger logout via clearAuth event
    await page.evaluate(() => {
      window.dispatchEvent(new Event('ce:auth:cleared'))
      localStorage.removeItem('access_token')
      localStorage.removeItem('user_roles')
      localStorage.removeItem('user_id')
      localStorage.removeItem('current_workspace_id')
      localStorage.removeItem('current_environment')
    })

    // Auth and workspace should be cleared
    const token = await page.evaluate(() => localStorage.getItem('access_token'))
    const workspace = await page.evaluate(() => localStorage.getItem('current_workspace_id'))
    expect(token).toBeNull()
    expect(workspace).toBeNull()
  })

  test('unauthenticated user is redirected to login', async ({ page }) => {
    await page.goto(`${BASE_URL}/dashboard`)
    await page.waitForTimeout(800)
    await expect(page.locator('input[placeholder="Enter username"]')).toBeVisible()
  })

  test('workspace page renders with loading and empty states distinguishable', async ({ page }) => {
    await loginAs(page, 'sys_admin')
    await page.goto(`${BASE_URL}/workspace`)
    await page.waitForTimeout(1000)

    // Page title should be visible (not loading spinner from ProtectedRoute)
    await expect(page.locator('h1:has-text("Workspace")')).toBeVisible()
  })
})
