import { test as base, expect, type Page } from '@playwright/test'
import { fileURLToPath } from 'node:url'

export const DEMO_ROLES = [
  'ops', 'ops_lead', 'cs', 'cs_ext', 'fin',
  'ecom_mgr', 'risk_rev', 'integrator', 'sys_admin', 'security', 'auditor',
]
export const authState = (role: string) => fileURLToPath(new URL(`../../.cache/playwright-auth/${role}.json`, import.meta.url))

// This fixture deliberately models an unavailable backend. It exercises the
// browser UI and existing demo login only; it cannot prove server authorization,
// MFA verification, masking on the server, or an actual approval transition.
export const test = base.extend<{ uiOnlyBackend: void }>({
  uiOnlyBackend: [async ({ context }, use, testInfo) => {
    testInfo.annotations.push({ type: 'coverage', description: 'UI only; built-in demo login; backend requests receive synthetic 503 responses' })
    await context.addInitScript(() => localStorage.setItem('i18nextLng', 'en'))
    const mutations: string[] = []
    await context.route('**/admin/api/**', async route => {
      if (!['GET', 'HEAD', 'OPTIONS'].includes(route.request().method())) mutations.push(route.request().method())
      await route.fulfill({ status: 503, contentType: 'application/json', body: JSON.stringify({ code: '503', message: 'UI-only fixture: backend unavailable' }) })
    })
    await use()
    expect(mutations, 'UI-only fixture must not pretend to perform backend mutations').toEqual([])
  }, { auto: true }],
})
export { expect }

export async function demoLogin(page: Page, role: string) {
  await page.goto('/login')
  await page.getByPlaceholder('Enter username', { exact: true }).fill(role)
  await page.getByPlaceholder('Enter password', { exact: true }).fill('ui-fixture-password')
  await page.getByRole('button', { name: 'Sign In', exact: true }).click()
  if (role === 'sys_admin' || role === 'security') {
    await expect(page.getByText('MFA verification required', { exact: false })).toBeVisible()
    await page.getByPlaceholder('Enter 6-digit code', { exact: true }).fill('123456')
    await page.getByRole('button', { name: 'Verify', exact: true }).click()
  }
  await expect(page).toHaveURL(/\/dashboard$/)
  await expect(page.locator('nav')).toBeVisible()
}
