import { test, expect } from '@playwright/test'

const ROLES = [
  'ops', 'ops_lead', 'cs', 'cs_ext', 'fin',
  'ecom_mgr', 'risk_rev', 'integrator', 'sys_admin', 'security', 'auditor',
]

// Expected visibility aligned with frontend canAccess() logic
const MENU_GROUPS: Record<string, string[]> = {
  'Order Center (OC)': ['ops', 'ops_lead', 'cs', 'cs_ext', 'fin', 'ecom_mgr', 'risk_rev', 'sys_admin', 'auditor'],
  'Integration Center (IC)': ['integrator', 'sys_admin', 'auditor'],
  'System Center (SC)': ['integrator', 'sys_admin', 'auditor'], // integrator has sc:config:
  'Data Center (DC)': ['ops_lead', 'ecom_mgr', 'sys_admin', 'auditor'], // fin's dc:report: does not match dc:dashboard:
  'DevPortal': ['integrator', 'sys_admin'],
}

const SUBMENU_BY_GROUP: Record<string, Record<string, string[]>> = {
  'Order Center (OC)': {
    'Order Management': ['ops', 'ops_lead', 'cs', 'cs_ext', 'fin', 'ecom_mgr', 'risk_rev', 'sys_admin', 'auditor'],
    'Customer Management': ['ops', 'ops_lead', 'cs', 'cs_ext', 'fin', 'ecom_mgr', 'risk_rev', 'sys_admin', 'auditor'],
    'Payment Management': ['ops', 'ops_lead', 'fin', 'ecom_mgr', 'sys_admin', 'auditor'],
    'Inventory Management': ['ops', 'ops_lead', 'ecom_mgr', 'integrator', 'sys_admin', 'auditor'],
    'After-Sales Management': ['ops', 'ops_lead', 'cs', 'cs_ext', 'sys_admin', 'auditor'],
  },
  'Integration Center (IC)': {
    'Adapter Registry': ['integrator', 'sys_admin', 'auditor'],
  },
  'System Center (SC)': {
    'Audit Logs': ['sys_admin', 'auditor'],
    'Approval Management': ['ops_lead', 'sys_admin'],
    'Permission Management': ['sys_admin', 'auditor'],
  },
}

async function loginAs(page: any, role: string) {
  await page.goto('/login')
  await page.evaluate((r: string) => {
    const token = btoa(JSON.stringify({ sub: r, roles: [r], iat: Date.now() }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify([r]))
    localStorage.setItem('user_id', r)
  }, role)
  await page.goto('/dashboard')
  await page.waitForSelector('nav', { timeout: 10000 })
}

for (const role of ROLES) {
  test.describe(`Role: ${role}`, () => {
    test.beforeEach(async ({ page }) => {
      await loginAs(page, role)
    })

    test('role badge is visible', async ({ page }) => {
      const badge = page.locator('nav').getByText(role, { exact: false }).first()
      await expect(badge).toBeVisible()
    })

    test('dashboard heading is visible', async ({ page }) => {
      await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible()
    })

    for (const [menu, allowedRoles] of Object.entries(MENU_GROUPS)) {
      const shouldSee = allowedRoles.includes(role)
      test(`${shouldSee ? 'can' : 'cannot'} see "${menu}" menu group`, async ({ page }) => {
        const menuItem = page.locator('nav').getByText(menu, { exact: false })
        if (shouldSee) {
          await expect(menuItem).toBeVisible()
        } else {
          await expect(menuItem).not.toBeVisible()
        }
      })
    }

    for (const [group, submenus] of Object.entries(SUBMENU_BY_GROUP)) {
      const groupAllowed = (MENU_GROUPS[group] || []).includes(role)
      if (!groupAllowed) continue

      test.describe(`group "${group}"`, () => {
        test.beforeEach(async ({ page }) => {
          const groupBtn = page.locator('nav').locator(`button:has-text("${group}")`)
          if (await groupBtn.isVisible().catch(() => false)) {
            await groupBtn.click()
            await page.waitForTimeout(200)
          }
        })

        for (const [submenu, allowedRoles] of Object.entries(submenus)) {
          const shouldSee = allowedRoles.includes(role)
          test(`${shouldSee ? 'can' : 'cannot'} see "${submenu}" submenu`, async ({ page }) => {
            const submenuItem = page.locator('nav').getByText(submenu, { exact: false })
            if (shouldSee) {
              await expect(submenuItem).toBeVisible()
            } else {
              await expect(submenuItem).not.toBeVisible()
            }
          })
        }
      })
    }
  })
}
