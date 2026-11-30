import { test, expect } from '@playwright/test'

const fixture = '/e2e/fixtures/masked-field.html'
const syntheticValue = 'UI-FIXTURE-12345'
const maskedValue = 'UI************45'

// Import the real production component, not a reimplementation of its mask.
// These checks establish only DOM/interaction behavior. The synthetic fixture
// callback is not a server audit event, permission check or customer integration.
test.beforeEach(async ({ page }, testInfo) => {
  testInfo.annotations.push({ type: 'coverage', description: 'Standalone real MaskedField component; synthetic data; no backend or IAM' })
  await page.route('**/admin/api/**', route => route.abort())
})

test('default and short values are masked before any confirmation', async ({ page }) => {
  await page.goto(fixture)
  await expect(page.getByRole('region', { name: 'Default field', exact: true }).getByText(maskedValue, { exact: true })).toBeVisible()
  await expect(page.getByRole('region', { name: 'Short field', exact: true }).getByText('****', { exact: true })).toBeVisible()
  await expect(page.getByText(syntheticValue, { exact: true })).not.toBeVisible()
  await expect(page.getByLabel('Local reveal callbacks')).toHaveText('0')
})

test('opening and cancelling confirmation never reveals the value', async ({ page }) => {
  await page.goto(fixture)
  await page.getByRole('region', { name: 'Default field', exact: true }).getByTitle('Reveal', { exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Reveal Sensitive Data', exact: true })).toBeVisible()
  await expect(page.getByText(syntheticValue, { exact: true })).not.toBeVisible()
  await page.getByRole('button', { name: 'Cancel', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Reveal Sensitive Data', exact: true })).not.toBeVisible()
  await expect(page.getByRole('region', { name: 'Default field', exact: true }).getByText(maskedValue, { exact: true })).toBeVisible()
  await expect(page.getByLabel('Local reveal callbacks')).toHaveText('0')
})

test('confirmed reveal and manual masking update only local component state', async ({ page }) => {
  await page.goto(fixture)
  const field = page.getByRole('region', { name: 'Default field', exact: true })
  await field.getByTitle('Reveal', { exact: true }).click()
  await page.getByRole('button', { name: 'Confirm', exact: true }).click()
  await expect(field.getByText(syntheticValue, { exact: true })).toBeVisible()
  await expect(field.getByText('5:00', { exact: true })).toBeVisible()
  await expect(page.getByLabel('Local reveal callbacks')).toHaveText('1')
  await field.getByTitle('Mask', { exact: true }).click()
  await expect(field.getByText(maskedValue, { exact: true })).toBeVisible()
  await expect(page.getByText(syntheticValue, { exact: true })).not.toBeVisible()
  await expect(page.getByLabel('Local reveal callbacks')).toHaveText('1')
})

test('default five-minute reveal automatically returns to the mask', async ({ page }) => {
  await page.clock.install()
  await page.goto(fixture)
  const field = page.getByRole('region', { name: 'Default field', exact: true })
  await field.getByTitle('Reveal', { exact: true }).click()
  await page.getByRole('button', { name: 'Confirm', exact: true }).click()
  await expect(field.getByText(syntheticValue, { exact: true })).toBeVisible()
  await page.clock.runFor(300_000)
  await expect(field.getByText(maskedValue, { exact: true })).toBeVisible()
  await expect(page.getByText(syntheticValue, { exact: true })).not.toBeVisible()
  await expect(page.getByLabel('Local reveal callbacks')).toHaveText('1')
})

test('disabled field has no enabled reveal action', async ({ page }) => {
  await page.goto(fixture)
  const field = page.getByRole('region', { name: 'Disabled field', exact: true })
  await expect(field.getByText(maskedValue, { exact: true })).toBeVisible()
  await expect(field.getByTitle('Reveal', { exact: true })).toBeDisabled()
  await expect(page.getByRole('heading', { name: 'Reveal Sensitive Data', exact: true })).not.toBeVisible()
  await expect(page.getByLabel('Local reveal callbacks')).toHaveText('0')
})
