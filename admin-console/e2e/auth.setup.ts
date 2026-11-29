import { mkdirSync } from 'node:fs'
import { dirname } from 'node:path'
import { test as setup, DEMO_ROLES, authState, demoLogin } from './support/ui-fixture'

// Saved state belongs only to the product's built-in demo login UI. It is not
// a backend/Keycloak authentication fixture and contains no real credentials.
for (const role of DEMO_ROLES) {
  setup(`demo UI login as ${role}`, async ({ page }) => {
    await demoLogin(page, role)
    mkdirSync(dirname(authState(role)), { recursive: true })
    await page.context().storageState({ path: authState(role) })
  })
}
