import { test, expect } from '@playwright/test'

const BASE_URL = 'http://localhost:4173'

test.describe('Policy Simulator', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate(() => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
      localStorage.setItem('i18nextLng', 'zh')
    })
    await page.goto(`${BASE_URL}/policy`)
    await page.waitForSelector('h1', { state: 'visible' })
  })

  test('simulates policy and shows result with comparison', async ({ page }) => {
    // Page title
    await expect(page.locator('h1:has-text("政策模拟")')).toBeVisible()

    // Fill form: gold tier + web channel + price
    await page.locator('select').first().selectOption('gold')
    await page.getByTestId('policy-price-input').fill('128000')
    await page.getByTestId('policy-simulate-btn').click()

    // Result visible
    await expect(page.getByTestId('policy-result-section')).toBeVisible()
    await expect(page.locator('text=符合').first()).toBeVisible()

    // Change tier to trigger comparison
    await page.locator('select').first().selectOption('platinum')
    await page.getByTestId('policy-simulate-btn').click()

    // Comparison section appears after meaningful change
    await expect(page.getByTestId('policy-comparison-section')).toBeVisible()
  })

  test('identifies stale result after input change', async ({ page }) => {
    // Simulate first result
    await page.locator('select').first().selectOption('gold')
    await page.getByTestId('policy-price-input').fill('128000')
    await page.getByTestId('policy-simulate-btn').click()
    await expect(page.getByTestId('policy-result-section')).toBeVisible()

    // Change input without re-simulating
    await page.locator('select').first().selectOption('platinum')

    // Stale indicator should appear
    await expect(page.locator('text=输入已变更').first()).toBeVisible()
  })

  test('shows ineligible result for retail channel', async ({ page }) => {
    // Retail channel has no online discounts
    await page.locator('select').nth(2).selectOption('retail')
    await page.getByTestId('policy-price-input').fill('50000')
    await page.getByTestId('policy-simulate-btn').click()

    await expect(page.getByTestId('policy-result-section')).toBeVisible()
    await expect(page.locator('text=不符合').first()).toBeVisible()
  })

  test('validates price must be positive', async ({ page }) => {
    // Leave price at 0 and submit
    await page.getByTestId('policy-price-input').fill('0')
    await page.getByTestId('policy-simulate-btn').click()

    // Error message should appear
    await expect(page.getByTestId('policy-price-error')).toBeVisible()
    await expect(page.getByTestId('policy-price-error')).toHaveText('价格必须大于 0')

    // Result should NOT appear
    await expect(page.getByTestId('policy-result-section')).not.toBeVisible()
  })

  test('resets form and clears result', async ({ page }) => {
    // First simulate to get a result
    await page.locator('select').first().selectOption('gold')
    await page.getByTestId('policy-price-input').fill('128000')
    await page.getByTestId('policy-simulate-btn').click()
    await expect(page.getByTestId('policy-result-section')).toBeVisible()

    // Click reset
    await page.getByTestId('policy-reset-btn').click()

    // Result should disappear
    await expect(page.getByTestId('policy-result-section')).not.toBeVisible()

    // Form should be reset to defaults
    await expect(page.locator('select').first()).toHaveValue('standard')
    await expect(page.getByTestId('policy-price-input')).toHaveValue('')
  })
})
