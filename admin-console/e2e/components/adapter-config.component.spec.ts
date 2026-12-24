import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Adapter connector configuration editor', () => {
  test('edit flow validates declarative changes and applies them with confirmation', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    const applyBodies: any[] = []
    const validateBodies: any[] = []
    page.on('request', (req) => {
      if (req.method() === 'POST' && /\/integrations\/connectors\/config\/validate$/.test(req.url())) {
        validateBodies.push(req.postDataJSON())
      }
      if (req.method() === 'POST' && /\/integrations\/connectors\/config\/apply$/.test(req.url())) {
        applyBodies.push(req.postDataJSON())
      }
    })

    await page.goto('/ic/landscape?tab=adapters&type=oms')
    const card = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baison', exact: true }) })
      .first()
    await expect(card.getByRole('button', { name: 'Configure' })).toBeVisible()
    await card.getByRole('button', { name: 'Configure' }).click()

    await expect(page.getByText('Configure OMS-Baison')).toBeVisible()
    await expect(page.getByLabel('Connector ID')).toHaveValue('oms-baison')
    await expect(page.getByLabel('Connector ID')).toBeDisabled()
    await expect(page.getByLabel('Endpoint')).toHaveValue('sim://oms-baison')
    await expect(page.getByLabel('Instance ID')).toBeDisabled()

    // Invalid endpoint surfaces backend validation errors without writing.
    await page.getByLabel('Endpoint').fill('ftp://invalid')
    await page.getByRole('button', { name: 'Validate' }).click()
    await expect(page.getByText('Validation failed')).toBeVisible()
    await expect(page.getByText(/endpoint must be http\(s\):\/\/ or sim:\/\//)).toBeVisible()
    await expect(page.getByRole('button', { name: 'Apply', exact: true })).toBeDisabled()

    await page.getByLabel('Endpoint').fill('https://oms.example.test')
    await page.getByRole('button', { name: 'Validate' }).click()
    await expect(page.getByText(/Validation passed/)).toBeVisible()
    const applyButton = page.getByRole('button', { name: 'Apply', exact: true })
    await expect(applyButton).toBeEnabled()
    await applyButton.click()

    await expect(page.getByText('Apply connector configuration?')).toBeVisible()
    await page.getByRole('button', { name: 'Apply configuration' }).click()
    await expect(page.getByText('Connector configuration applied and audited')).toBeVisible()

    expect(validateBodies.length).toBeGreaterThanOrEqual(2)
    expect(applyBodies).toHaveLength(1)
    const instance = applyBodies[0].connectors[0].instances[0]
    expect(applyBodies[0].connectors[0].id).toBe('oms-baison')
    expect(instance.endpoint).toBe('https://oms.example.test')
    expect(instance.provider).toBe('BAISON')
    expect(instance.mappingProfile).toBe('BAISON_V1')
    expect(instance.credentialRef).toBeUndefined()
  })

  test('feature flag disables apply and creation while keeping validate; payment connectors stay read-only', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/api\/v1\/integrations\/capabilities$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: { probeEnabled: true, simulatorAllowed: true, configApplyEnabled: false, defaultEnvironment: 'non-prod' },
        }),
      })
    })
    await loginAsMock(page, 'sys_admin', 'maison-cartier')

    await page.goto('/ic/landscape?tab=adapters&type=oms')
    await expect(page.getByRole('button', { name: 'New connector' })).toHaveCount(0)
    const card = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baison', exact: true }) })
      .first()
    await card.getByRole('button', { name: 'View Details' }).click()
    await page.getByRole('dialog').getByRole('button', { name: 'Configure' }).click()
    await expect(page.getByText(/CE_INTEGRATION_CONFIG_APPLY_ENABLED/)).toBeVisible()
    await page.getByRole('button', { name: 'Validate' }).click()
    await expect(page.getByText(/Validation passed/)).toBeVisible()
    await expect(page.getByRole('button', { name: 'Apply', exact: true })).toBeDisabled()
    await page.getByRole('button', { name: 'Cancel' }).click()

    await page.goto('/ic/landscape?tab=adapters&type=payment')
    await expect(page.getByRole('button', { name: 'New connector' })).toHaveCount(0)
    const paymentCard = page
      .locator('[data-testid="connector-block"]')
      .filter({ hasText: 'Alipay (Payment Runtime)' })
      .first()
    await paymentCard.getByRole('button', { name: 'View Details' }).click()
    const drawer = page.getByRole('dialog')
    await expect(drawer).toBeVisible()
    await expect(drawer.getByRole('button', { name: 'Configure' })).toHaveCount(0)
  })

  test('create flow defaults to the submenu type and applies through the declarative path', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/ic/landscape?tab=oms')
    await page.getByRole('button', { name: 'New connector' }).click()
    await expect(page.getByText('New connector configuration')).toBeVisible()
    await expect(page.getByLabel('Type', { exact: true })).toHaveValue('oms')
    await expect(page.getByLabel('Type', { exact: true })).toBeDisabled()

    await page.getByLabel('Connector ID').fill('oms-live')
    await page.getByLabel('Name', { exact: true }).fill('OMS Live')
    await page.getByLabel('Instance ID').fill('oms-live-nonprod')
    await page.getByLabel('Endpoint').fill('https://oms.example.test')
    const editor = page.getByRole('dialog')
    await editor.getByRole('button', { name: 'Validate' }).click()
    await expect(editor.getByText(/Validation passed/)).toBeVisible()
    await editor.getByRole('button', { name: 'Apply', exact: true }).click()
    await page.getByRole('button', { name: 'Apply configuration' }).click()
    await expect(page.getByText('Connector configuration applied and audited')).toBeVisible()
  })

  test('configure and create actions are hidden without config permission and in the read-only group workspace', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'auditor', 'maison-cartier')
    await page.goto('/ic/landscape?tab=adapters&type=oms')
    await expect(page.locator('[data-testid="connector-block"]').first()).toBeVisible()
    await expect(page.getByRole('button', { name: 'New connector' })).toHaveCount(0)
    const card = page
      .locator('[data-testid="connector-block"]')
      .filter({ has: page.getByRole('heading', { name: 'OMS-Baison', exact: true }) })
      .first()
    await card.getByRole('button', { name: 'View Details' }).click()
    const drawer = page.getByRole('dialog')
    await expect(drawer).toBeVisible()
    await expect(drawer.getByRole('button', { name: 'Configure' })).toHaveCount(0)
  })

  test('group workspace keeps connector configuration read-only', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/ic/landscape?tab=adapters&type=oms')
    await expect(page.locator('[data-testid="connector-block"]').first()).toBeVisible()
    await expect(page.getByRole('button', { name: 'New connector' })).toHaveCount(0)
    // Non-operable actions are hidden entirely in the read-only group workspace.
    await expect(page.getByRole('button', { name: 'Configure' })).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Disable', exact: true })).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Retire', exact: true })).toHaveCount(0)
    const card = page
      .locator('[data-testid="connector-block"]')
      .filter({ hasText: 'OMS-Baison' })
      .first()
    await card.getByRole('button', { name: 'View Details' }).click()
    const drawer = page.getByRole('dialog')
    await expect(drawer).toBeVisible()
    await expect(drawer.getByRole('button', { name: 'Configure' })).toHaveCount(0)
  })
})
