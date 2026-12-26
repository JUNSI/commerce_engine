import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

const envelope = (data: any) => JSON.stringify({ code: '200', message: 'success', traceId: 'test-trace', data })

test.describe('Access governance & privacy console coverage', () => {
  test('access governance covers PDP, delegations, access reviews, sessions and SCIM reconciliation', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/access-reviews\/items\/\d+\/revoke$/, (route) => route.fulfill({
      status: 200, contentType: 'application/json', body: envelope({ id: 1, status: 'REVOKED', sessionsRevoked: 1 }),
    }))
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/sc/access')
    await expect(page.getByRole('heading', { name: 'Access & Identity Governance', level: 1 })).toBeVisible()

    await page.getByRole('button', { name: 'Evaluate' }).click()
    await expect(page.getByText('Allowed', { exact: true })).toBeVisible()
    await expect(page.getByText('phone: CLEAR')).toBeVisible()

    await page.getByRole('tab', { name: 'Delegations' }).click()
    await page.getByLabel('Delegatee').fill('ops_lead')
    await page.getByRole('button', { name: 'Create delegation' }).click()
    await expect(page.getByText('DEL-MOCK-1').first()).toBeVisible()

    await page.getByRole('tab', { name: 'Access Reviews' }).click()
    await page.getByRole('button', { name: 'ARC-MOCK-1' }).click()
    await expect(page.getByRole('button', { name: 'Certify' })).toBeVisible()
    await page.getByRole('button', { name: 'Revoke' }).first().click()
    await expect(page.getByText('Access review item updated')).toBeVisible()

    await page.getByRole('tab', { name: 'Admin Sessions' }).click()
    await expect(page.getByText('jti-mock-1')).toBeVisible()
    await page.getByRole('button', { name: 'Revoke' }).click()
    await expect(page.getByText('Session revoked')).toBeVisible()

    await page.getByRole('tab', { name: 'MyAccess SCIM' }).click()
    await expect(page.getByText('readyForSync')).toBeVisible()
    await page.getByRole('button', { name: 'Run SCIM reconciliation' }).click()
    await expect(page.getByText('reconciled')).toBeVisible()
  })

  test('privacy console covers legal hold, consent propagation and CIAM customer sessions', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/sc/privacy?customerId=1')
    await expect(page.getByRole('heading', { name: 'Privacy & Consent', level: 1 })).toBeVisible()
    await expect(page.getByText('Litigation hold')).toBeVisible()
    await page.getByRole('button', { name: 'Release' }).click()
    await expect(page.getByText('Legal hold released')).toBeVisible()

    await page.getByRole('tab', { name: 'Consent Ledger' }).click()
    await expect(page.getByText('user@example.invalid').first()).toBeVisible()
    await expect(page.getByText('ENFORCED_BLOCK')).toBeVisible()

    await page.getByRole('tab', { name: 'Customer Sessions' }).click()
    await expect(page.getByText('CSES-MOCK-1')).toBeVisible()
    await page.getByRole('button', { name: 'Revoke' }).click()
    await expect(page.getByText('Customer session revoked')).toBeVisible()
  })

  test('channel identity covers clients, devices and partner lifecycle', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/sc/channel-identity')
    await expect(page.getByRole('heading', { name: 'Channel & Partner Identity', level: 1 })).toBeVisible()
    await expect(page.getByText('CHC-MOCK-1')).toBeVisible()
    await page.getByRole('button', { name: 'Create client' }).click()
    await expect(page.getByText('Client secret (shown once):')).toBeVisible()
    await expect(page.getByText(/ccs_mock_secret/)).toBeVisible()

    await page.getByRole('tab', { name: 'Device Bindings' }).click()
    await expect(page.getByText('DEV-MOCK-1')).toBeVisible()
    await page.getByLabel('Device ID').fill('DEV-NEW-1')
    await page.getByLabel('Store code').fill('SH002')
    await page.getByLabel('Certificate fingerprint').fill('aa:bb:cc:dd')
    await page.getByRole('button', { name: 'Bind device' }).click()
    await expect(page.getByText('Device bound')).toBeVisible()

    await page.getByRole('tab', { name: 'Partners' }).click()
    await expect(page.getByText('PTR-MOCK-1')).toBeVisible()
    await page.getByRole('button', { name: 'Approve' }).click()
    await expect(page.getByText('Partner updated')).toBeVisible()
    await page.getByRole('button', { name: 'Offboard' }).click()
    await expect(page.getByText('Partner updated').last()).toBeVisible()
  })

  test('high-risk approvals page shows anomalies, allows decision and expiry sweep', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/high-risk-approvals\/anomalies$/, (route) => route.fulfill({
      status: 200, contentType: 'application/json',
      body: envelope({ total: 1, enforcementEnabled: true, anomalies: [{ rule: 'BREAK_GLASS_ACTIVE', severity: 'HIGH', requestNo: 'HRBG-1', detail: 'break glass used', detectedAt: '2026-12-25T10:00:00' }] }),
    }))
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/sc/high-risk-approvals')
    await expect(page.getByRole('heading', { name: 'High-Risk Approvals', level: 1 })).toBeVisible()
    await expect(page.getByText('BREAK_GLASS_ACTIVE')).toBeVisible()
    await expect(page.getByText('HRA-MOCK-1')).toBeVisible()
    await page.getByRole('button', { name: 'Approve' }).click()
    await expect(page.getByText('Approval decision recorded')).toBeVisible()
    await page.getByRole('button', { name: 'Expire due requests' }).click()
    await expect(page.getByText('Expired 0 request(s)')).toBeVisible()
  })
})

test.describe('Existing page backend feature wiring', () => {
  test('system configuration exposes runtime feature flags, evaluation, drift and rollback', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/sc/configmgmt')
    await expect(page.getByText('Runtime Feature Flags & Rollout')).toBeVisible()
    await expect(page.getByText('CE_ORDER_ORCHESTRATION_ENABLED').first()).toBeVisible()
    await page.getByRole('button', { name: 'Evaluate', exact: true }).click()
    await expect(page.getByText('No override for scope; default OFF')).toBeVisible()
    await expect(page.getByText('Runtime config defaults false')).toBeVisible()
    await page.getByRole('button', { name: 'Save override' }).click()
    await expect(page.getByText('Runtime feature flag saved')).toBeVisible()
  })

  test('audit logs verify hash chain integrity from the console', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/sc/audit')
    await expect(page.getByRole('heading', { name: 'Audit Logs', level: 1 })).toBeVisible()
    await page.getByRole('button', { name: 'Verify audit integrity' }).click()
    await expect(page.getByText(/Audit hash chain valid \(1 rows verified\)/).first()).toBeVisible()
  })

  test('fapiao page surfaces lifecycle apply/retry/red-flush/reissue/download', async ({ page }) => {
    await installMockPlatform(page)
    const rows = [
      { requestNo: 'FPREQ-ISSUED', orderNo: 'ORD-100', title: 'Cartier Shanghai', amount: 1000, currency: 'CNY', status: 'ISSUED', providerFapiaoNo: 'FP-100' },
      { requestNo: 'FPREQ-FAILED', orderNo: 'ORD-101', title: 'Cartier Beijing', amount: 2000, currency: 'CNY', status: 'ISSUE_FAILED', lastError: 'provider down' },
    ]
    await page.route(/\/api\/v1\/integrations\/fapiao\/requests(?:\?.*)?$/, (route) => {
      if (route.request().method() === 'POST') {
        return route.fulfill({ status: 200, contentType: 'application/json', body: envelope({ requestNo: 'FPREQ-NEW', status: 'ISSUED' }) })
      }
      return route.fulfill({ status: 200, contentType: 'application/json', body: envelope(rows) })
    })
    await page.route(/\/api\/v1\/integrations\/fapiao\/requests\/[^/]+\/(retry|red-flush|reissue|download)$/, (route) => {
      const action = route.request().url().match(/\/(retry|red-flush|reissue|download)$/)?.[1]
      return route.fulfill({ status: 200, contentType: 'application/json', body: envelope({ requestNo: 'FPREQ-ISSUED', status: action === 'red-flush' ? 'RED_FLUSHED' : action === 'reissue' ? 'REISSUED' : 'ISSUED', downloadAvailable: action === 'download', watermark: action === 'download' ? 'CE-watermark' : undefined }) })
    })
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/commerce?tab=fapiao')
    await expect(page.getByText('Fapiao request lifecycle')).toBeVisible()
    await expect(page.getByText('FPREQ-ISSUED')).toBeVisible()
    await expect(page.getByText('provider down')).toBeVisible()
    await page.getByRole('button', { name: 'Retry' }).click()
    await expect(page.getByText('Fapiao action completed')).toBeVisible()
    await page.getByRole('button', { name: 'Red-flush' }).click()
    await expect(page.getByText('"status": "RED_FLUSHED"')).toBeVisible()
    await page.getByRole('button', { name: 'Download' }).click()
    await expect(page.getByText('CE-watermark')).toBeVisible()
    await page.locator('#fapiao-apply-order-no').fill('ORD-200')
    await page.getByTestId('fapiao-lifecycle').getByLabel('Title').fill('Cartier New')
    await page.getByTestId('fapiao-lifecycle').getByLabel('Amount').fill('3000')
    await page.getByRole('button', { name: 'Apply fapiao' }).click()
    await expect(page.getByText('Fapiao request submitted')).toBeVisible()
  })

  test('risk review page shows SLA summary and breached state', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/orders\/risk-review\/sla$/, (route) => route.fulfill({
      status: 200, contentType: 'application/json',
      body: envelope({ slaHours: 24, total: 2, breached: 1, items: [{ orderNo: 'ORD-1', slaHours: 24, slaBreached: true, slaDeadline: '2026-12-25T09:00:00' }], checkedAt: '2026-12-25T10:00:00' }),
    }))
    await page.route(/\/admin\/api\/v1\/orders\/risk-review\?/, (route) => route.fulfill({
      status: 200, contentType: 'application/json',
      body: envelope({ data: [{ id: 1, orderNo: 'ORD-1', status: 'PENDING_REVIEW', totalAmount: 1000, currency: 'CNY', createdAt: '2026-12-24T08:00:00' }], total: 1, page: 0, size: 10, hasNext: false }),
    }))
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/commerce?tab=risk-review')
    await expect(page.getByText('Review SLA')).toBeVisible()
    await expect(page.getByText('Breached: 1')).toBeVisible()
    await expect(page.getByText('BREACHED', { exact: true })).toBeVisible()
  })

  test('customer drawer shows CRM 360 projection and propagates consent', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/customers\?/, (route) => route.fulfill({
      status: 200, contentType: 'application/json',
      body: envelope({ data: [{ id: 1, customerNo: 'CUST-001', name: 'Mock Customer', phone: '13800000000', email: 'm@example.invalid', tier: 'VIP', status: 'ACTIVE' }], total: 1, page: 0, size: 10, hasNext: false }),
    }))
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/oc/customers')
    await page.getByText('Mock Customer').click()
    await expect(page.getByTestId('crm-customer-360')).toBeVisible()
    await expect(page.getByText('Mock CRM Customer')).toBeVisible()
    await expect(page.getByText('m***@example.invalid')).toBeVisible()
    await page.getByRole('button', { name: 'Sync consent to CRM' }).click()
    await expect(page.getByText('Propagated to CRM', { exact: true })).toBeVisible()
  })

  test('policy draft carries channel and store scope', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/policy')
    await page.getByRole('tab', { name: 'Draft editor' }).click()
    await page.locator('#policy-release-channel').fill('retail')
    await page.locator('#policy-release-store-code').fill('SH001')
    const reqPromise = page.waitForRequest((req) => req.url().endsWith('/api/v1/policy-releases') && req.method() === 'POST')
    await page.getByRole('button', { name: 'Create Draft' }).click()
    const req = await reqPromise
    const body = req.postDataJSON()
    expect(body.channel).toBe('retail')
    expect(body.storeCode).toBe('SH001')
  })

  test('exception center notification tab manages templates with maker-checker actions', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/exceptions\/summary$/, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: envelope({ total: 0, byType: {}, sources: {} }) }))
    await page.route(/\/admin\/api\/v1\/exceptions\?/, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: envelope({ data: [], total: 0, page: 0, size: 100, sources: {} }) }))
    await page.route(/\/api\/v1\/notifications\/ops\/summary$/, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: envelope({ failedCount: 0, sentCount: 0, pendingCount: 0, preferenceCount: 0, failed: [] }) }))
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/sc/exceptions')
    await page.getByRole('tab', { name: 'Notification Operations' }).click()
    await expect(page.getByText('Notification templates (maker-checker)')).toBeVisible()
    await expect(page.getByText('ORDER_SHIPPED v1')).toBeVisible()
    await page.getByRole('button', { name: 'Approve' }).click()
    await expect(page.getByText('Action completed')).toBeVisible()
  })

  test('carrier and marketplace connector monitors surface tracking anomalies and read-only mirror', async ({ page }) => {
    await installMockPlatform(page, { includeAllAdapterTypes: true })
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/ic/connectors/logi-sf')
    await expect(page.getByText('Carrier tracking callbacks & anomalies')).toBeVisible()
    await expect(page.getByText('SF123').first()).toBeVisible()
    await expect(page.getByText('Carrier reported EXCEPTION')).toBeVisible()

    await page.goto('/ic/connectors/channel-tmall')
    await expect(page.getByText('Marketplace read-only mirror')).toBeVisible()
    await expect(page.getByText('MKT-1')).toBeVisible()
    await expect(page.getByText('Settlement discrepancies: 1')).toBeVisible()
    await page.getByRole('button', { name: 'Sync mirror' }).click()
    await expect(page.getByText(/Marketplace mirror synced/)).toBeVisible()
  })

  test('reservation console expires/reconciles and product customization preview-confirms-compensates', async ({ page }) => {
    await installMockPlatform(page, { moduleOverrides: { customization: true } })
    await page.route(/\/admin\/api\/v1\/products\?/, (route) => route.fulfill({
      status: 200, contentType: 'application/json',
      body: envelope({ data: [{ id: 1, sku: 'RING-001', name: 'Love Ring', price: 30000, status: 'ACTIVE', category: 'Rings' }], total: 1, page: 0, size: 10, hasNext: false }),
    }))
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/oc/reservations')
    await expect(page.getByText('RES-MOCK-1')).toBeVisible()
    await page.getByRole('button', { name: 'Sweep expired reservations' }).click()
    await expect(page.getByText('Reservation operation completed')).toBeVisible()

    await page.goto('/oc/products')
    await page.getByText('Love Ring').click()
    await page.getByRole('button', { name: 'Customization' }).click()
    await expect(page.getByTestId('product-customization')).toBeVisible()
    await page.locator('#custom-size').selectOption('52')
    await page.locator('#custom-engraving').fill('A&B')
    await page.getByRole('button', { name: 'Validate & preview' }).click()
    await expect(page.getByText('CUST-MOCK-1')).toBeVisible()
    await page.getByRole('button', { name: 'Confirm selection' }).click()
    await expect(page.getByText('CONFIRMED')).toBeVisible()
    await page.getByRole('button', { name: 'Compensate' }).click()
    await expect(page.getByText('COMPENSATED')).toBeVisible()
  })
})


test.describe('Admin OIDC login console flow', () => {
  test('shows SSO button when IdP is ready and completes authorization-code callback login', async ({ browser }) => {
    const context = await browser.newContext({ baseURL: 'http://localhost:4173', storageState: { cookies: [], origins: [] } })
    const page = await context.newPage()
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/auth\/oidc\/status$/, (route) => route.fulfill({
      status: 200, contentType: 'application/json',
      body: envelope({ enabled: true, ready: true, missing: [], clientId: 'commerce-admin-oidc', pkce: 'S256', refreshRotation: true }),
    }))
    await page.route(/\/admin\/api\/v1\/auth\/oidc\/authorize$/, (route) => route.fulfill({
      status: 200, contentType: 'application/json',
      body: envelope({ authorizationUrl: '/login?code=mock-oidc-code&state=mock-oidc-state', state: 'mock-oidc-state', pkce: 'S256' }),
    }))
    await page.route(/\/admin\/api\/v1\/auth\/oidc\/callback$/, (route) => route.fulfill({
      status: 200, contentType: 'application/json',
      body: envelope({ token: btoa(JSON.stringify({ sub: 'oidc_admin', roles: ['sys_admin'], iat: Date.now(), exp: Date.now() + 3600_000 })), refreshToken: 'adref_mock', userId: 'oidc_admin', username: 'oidc_admin', roles: ['sys_admin'] }),
    }))
    await page.goto('/login')
    const sso = page.getByRole('button', { name: 'Sign in with SSO (OIDC)' })
    await expect(sso).toBeVisible()
    await sso.click()
    await page.waitForURL(/\/dashboard/, { timeout: 15000 })
    await expect(page.getByText(/Welcome back, oidc_admin/)).toBeVisible()
    await context.close()
  })
})


test.describe('Documents & certificates console wiring', () => {
  test('fapiao page lists, issues, verifies, downloads and voids retail certificates', async ({ page }) => {
    await installMockPlatform(page)
    const docs = [
      { id: 1, documentNo: 'RDOC-UI-1', documentType: 'CERTIFICATE', orderNo: 'ORD-DOC-1', title: 'Authenticity Certificate', status: 'ISSUED', verifyCode: 'VC-1' },
    ]
    await page.route(/\/api\/v1\/integrations\/documents(?:\?.*)?$/, (route) => {
      if (route.request().method() === 'POST') {
        return route.fulfill({ status: 201, contentType: 'application/json', body: envelope({ documentNo: 'RDOC-NEW-1', documentType: 'AUTHENTICITY_CERTIFICATE', orderNo: 'ORD-DOC-2', title: 'New Certificate', status: 'ISSUED', verifyCode: 'VC-NEW' }) })
      }
      return route.fulfill({ status: 200, contentType: 'application/json', body: envelope(docs) })
    })
    await page.route(/\/api\/v1\/integrations\/documents\/[^/]+\/(verify|void|download)$/, (route) => {
      const action = route.request().url().match(/\/(verify|void|download)$/)?.[1]
      return route.fulfill({ status: 200, contentType: 'application/json', body: envelope(action === 'verify' ? { valid: true, status: 'ISSUED' } : action === 'download' ? { watermark: 'CE-doc-watermark', downloadAvailable: true } : { status: 'VOIDED' }) })
    })
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/commerce?tab=fapiao')
    const section = page.getByTestId('retail-documents')
    await expect(section.getByText('RDOC-UI-1')).toBeVisible()
    await section.getByRole('button', { name: 'Verify' }).first().click()
    await expect(section.getByText('"valid": true')).toBeVisible()
    await section.getByRole('button', { name: 'Download' }).first().click()
    await expect(section.getByText('CE-doc-watermark')).toBeVisible()
    await section.getByRole('button', { name: 'Void' }).first().click()
    await expect(section.getByText('"status": "VOIDED"')).toBeVisible()
    await section.locator('#documents-issue-order').fill('ORD-DOC-2')
    await section.locator('#documents-title').fill('New Certificate')
    await section.getByRole('button', { name: 'Issue document' }).click()
    await expect(page.getByText('Document action completed').first()).toBeVisible()
  })
})
