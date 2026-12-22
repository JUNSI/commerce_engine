import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('System management remediation', () => {
  test('service registry uses server-side filters and cached summary', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    const serviceRequests: string[] = []
    page.on('request', (req) => {
      if (/\/admin\/api\/v1\/services(\?|$)/.test(req.url())) serviceRequests.push(req.url())
    })
    await page.goto('/sc/services')
    await expect(page.getByRole('heading', { name: 'Service Registry', level: 1 })).toBeVisible()
    await expect(page.getByText('2 total · 1 up · 1 down · 0 unknown')).toBeVisible()
    await expect(page.getByText('Order Service').first()).toBeVisible()
    await expect(page.getByText('42ms').first()).toBeVisible()

    const search = page.getByRole('searchbox', { name: 'Search' }).first()
    await search.fill('payment')
    await expect.poll(() => serviceRequests.some((url) => /[?&]search=payment/.test(url))).toBe(true)
    await expect.poll(() => serviceRequests.some((url) => /[?&]size=20/.test(url))).toBe(true)
  })

  test('dependency YAML submits a governed proposal instead of overwriting', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/sc/services?tab=yaml')
    const editor = page.getByRole('textbox', { name: 'Registry YAML content' })
    await expect(editor).toBeVisible()
    const current = await editor.inputValue()
    await editor.fill(current + '# add note\n')
    await page.getByRole('button', { name: 'Validate', exact: true }).click()
    await expect(page.getByText('Validation passed. You can save now.')).toBeVisible()
    await page.getByRole('button', { name: 'Submit proposal' }).first().click()
    const dialog = page.getByRole('dialog')
    await expect(dialog).toBeVisible()
    await dialog.getByRole('textbox', { name: 'Change reason' }).fill('Add health dependency documentation')
    await dialog.getByRole('button', { name: 'Submit proposal' }).click()
    await expect(page.getByText('Registry change submitted for independent approval').first()).toBeVisible({ timeout: 10000 })
    await expect(page.getByText('Registry change proposals')).toBeVisible()
  })

  test('approval queue blocks self review in the UI and uses server pagination', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/sc/approvals')
    await expect(page.getByText('AP-1001').first()).toBeVisible()
    const selfRow = page.locator('tr', { hasText: 'AP-1002' }).first()
    const financePass = selfRow.getByRole('button', { name: 'Finance Pass' })
    await expect(financePass).toBeDisabled()
    await expect(financePass).toHaveAttribute('title', /Separation of duties/)
    const otherRow = page.locator('tr', { hasText: 'AP-1001' }).first()
    await expect(otherRow.getByRole('button', { name: 'Ops Pass' })).toBeEnabled()
  })

  test('audit filters and role comparison are usable', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    const auditRequests: string[] = []
    page.on('request', (req) => {
      if (req.url().includes('/admin/api/v1/audit-logs?')) auditRequests.push(req.url())
    })
    await page.goto('/sc/audit')
    await expect(page.getByText('SERVICE_REGISTRY:registry').first()).toBeVisible()
    await page.getByRole('textbox', { name: 'Action' }).fill('UPDATE')
    await page.getByRole('button', { name: 'Search', exact: true }).click()
    await expect.poll(() => auditRequests.some((url) => /[?&]action=UPDATE/.test(url))).toBe(true)
    await page.getByRole('button', { name: 'View' }).first().click()
    await expect(page.getByText('/admin/api/v1/services/dependencies/proposals/1/publish')).toBeVisible()

    await page.goto('/sc/permissions')
    await expect(page.getByText('sys_admin').first()).toBeVisible()
    await page.getByRole('checkbox', { name: 'Compare role ops_lead' }).check()
    await page.getByRole('checkbox', { name: 'Compare role integrator' }).check()
    await page.getByRole('button', { name: /Compare \(2\)/ }).click()
    const drawer = page.getByRole('dialog')
    await expect(drawer.getByText('Role permission comparison')).toBeVisible()
    await expect(drawer.getByText('sc:approval:handle').first()).toBeVisible()
    await expect(drawer.getByText('sc:config:edit').first()).toBeVisible()
  })

  test('security role root /sc routes to an accessible page instead of 403', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'security', 'group-richemont')
    await page.goto('/sc')
    await expect(page).toHaveURL(/\/sc\/audit$/)
    await expect(page.getByRole('heading', { name: 'Audit Logs', level: 1 })).toBeVisible()
  })
})
