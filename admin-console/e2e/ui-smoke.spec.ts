import { test, expect, demoLogin } from './support/ui-fixture'

// These are genuine browser assertions against the local app. All API calls are
// unavailable by fixture, so these checks establish no backend security result.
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
