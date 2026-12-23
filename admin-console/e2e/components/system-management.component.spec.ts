import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('System management remediation', () => {
  test('service catalog groups by lifecycle and filters client-side from one full fetch', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    const serviceRequests: string[] = []
    page.on('request', (req) => {
      if (/\/admin\/api\/v1\/services(\?|$)/.test(req.url())) serviceRequests.push(req.url())
    })
    await page.goto('/sc/services')
    await expect(page.getByRole('heading', { name: 'Service Catalog', level: 1 })).toBeVisible()
    await expect(page.getByText('2 total · 1 up · 1 down · 0 unknown')).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Running services', level: 2 })).toBeVisible()
    await expect(page.getByText('Order Service').first()).toBeVisible()
    await expect(page.getByText('42ms').first()).toBeVisible()
    await expect.poll(() => serviceRequests.some((url) => /[?&]includeLegacy=true/.test(url) && /[?&]size=200/.test(url))).toBe(true)

    const search = page.getByRole('searchbox', { name: 'Search' }).first()
    await search.fill('payment')
    await expect(page.getByText('Payment Service').first()).toBeVisible()
    await expect(page.getByText('Order Service')).toHaveCount(0)
    // Filtering is client-side over the single full fetch: no per-keystroke server query.
    expect(serviceRequests.some((url) => /[?&]search=/.test(url))).toBe(false)
  })

  test('disabled optional module is hidden from navigation and renders a polished unavailable state', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/platform\/module-availability$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: { modules: { approvals: false, compliance: false, referentials: false, saga: false } },
        }),
      })
    })
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/dashboard')
    await page.waitForLoadState('networkidle')
    const nav = page.locator('nav[aria-label="Navigation"]')
    await expect(nav.locator('a[href="/sc/approvals"]')).toHaveCount(0)
    await expect(nav.locator('a[href="/sc/compliance"]')).toHaveCount(0)
    await expect(nav.locator('a[href="/sc/referentials"]')).toHaveCount(0)
    await page.goto('/sc/approvals')
    await expect(page.getByText('This governance module is not enabled in this deployment')).toBeVisible()
    await expect(page.getByText('CE_ADMIN_MODULES_APPROVALS_ENABLED')).toBeVisible()
    await expect(page.getByText(/503|Service Unavailable/)).toHaveCount(0)
    for (const width of [1440, 768, 390]) {
      await page.setViewportSize({ width, height: 844 })
      await page.waitForTimeout(120)
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
      expect(overflow).toBeLessThanOrEqual(4)
    }
  })

  test('service catalog shows kubernetes workload states and detail evidence', async ({ page }) => {
    await installMockPlatform(page)
    const workload = (name: string, desired: number, ready: number) => ({
      serviceName: name, deploymentName: name, namespace: 'commerce-engine-prod',
      desiredReplicas: desired, readyReplicas: ready, availableReplicas: ready, updatedReplicas: desired,
      image: `deepcommerce/${name}:0.1.0`, version: '0.1.0', clusterIP: '10.0.0.10', servicePorts: [8080],
      endpointReady: ready, endpointServing: ready, endpointTotal: desired, deploymentAvailable: ready > 0,
      conditions: ['Available=True(MinimumReplicasAvailable)'], labels: { app: name },
    })
    await page.route(/\/admin\/api\/v1\/services\/summary$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: {
            total: 5, up: 1, down: 1, degraded: 1, unknown: 0, deployed: 3, notDeployed: 1,
            notMonitored: 0, embedded: 1, retired: 0, unregisteredWorkloads: 1, readyReplicas: 3,
            desiredReplicas: 5, discoverySource: 'kubernetes', discoveryAvailable: true,
            namespace: 'commerce-engine-prod', generatedAt: '2026-12-22T10:00:00Z',
          },
        }),
      })
    })
    await page.route(/\/admin\/api\/v1\/services\/drift$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: {
            discoverySource: 'kubernetes', discoveryAvailable: true, namespace: 'commerce-engine-prod',
            driftApplicable: true, matched: ['commerce-runtime'], missingInKubernetes: [],
            unregisteredWorkloads: ['orphan-workload'], embeddedCount: 1, retiredCount: 0, driftDetected: true,
          },
        }),
      })
    })
    await page.route(/\/admin\/api\/v1\/services\/commerce-runtime$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: {
            serviceName: 'commerce-runtime', displayName: 'Commerce Runtime', category: 'core',
            ownerTeam: 'order-domain', version: '0.1.0', lifecycle: 'active', deploymentStatus: 'DEPLOYED',
            discoverySource: 'kubernetes', discoveryAvailable: true, namespace: 'commerce-engine-prod',
            k8sService: 'commerce-runtime-api', readyReplicas: 2, desiredReplicas: 2,
            kubernetes: workload('commerce-runtime-api', 2, 2),
            health: { status: 'UP', source: 'kubernetes', reason: 'READY', checkedAt: '2026-12-22T10:00:00Z' },
            incomingDependencies: 0, outgoingDependencies: 0, dependencies: [], calls: [],
            interfaces: [], events: [], callTypes: [],
            meta: { name: 'commerce-runtime', displayName: 'Commerce Runtime', lifecycle: 'active', k8sService: 'commerce-runtime-api' },
          },
        }),
      })
    })
    await page.route(/\/admin\/api\/v1\/services(?:\?.*)?$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: {
            data: [
              { name: 'commerce-runtime', displayName: 'Commerce Runtime', category: 'core', lifecycle: 'active', deploymentStatus: 'DEPLOYED', discoverySource: 'kubernetes', namespace: 'commerce-engine-prod', readyReplicas: 2, desiredReplicas: 2, kubernetes: workload('commerce-runtime-api', 2, 2), health: { status: 'UP', reason: 'READY' } },
              { name: 'payment-runtime', displayName: 'Payment Runtime', category: 'core', lifecycle: 'active', deploymentStatus: 'DEPLOYED', discoverySource: 'kubernetes', namespace: 'commerce-engine-prod', readyReplicas: 1, desiredReplicas: 2, kubernetes: workload('payment-runtime-api', 2, 1), health: { status: 'DEGRADED', reason: 'PARTIAL_READY_REPLICAS' } },
              { name: 'admin-bff', displayName: 'Admin BFF', category: 'bff', lifecycle: 'active', deploymentStatus: 'DEPLOYED', discoverySource: 'kubernetes', namespace: 'commerce-engine-prod', readyReplicas: 0, desiredReplicas: 2, kubernetes: workload('admin-bff-service', 2, 0), health: { status: 'DOWN', reason: 'NO_READY_REPLICAS' } },
              { name: 'compliance', displayName: 'Compliance', category: 'core', lifecycle: 'conditional', deploymentStatus: 'NOT_DEPLOYED', discoverySource: 'kubernetes', namespace: 'commerce-engine-prod', health: { status: 'NOT_DEPLOYED', reason: 'NO_KUBERNETES_WORKLOAD' } },
              { name: 'order', displayName: 'Order', category: 'core', lifecycle: 'embedded', embeddedIn: 'commerce-runtime', deploymentStatus: 'EMBEDDED', discoverySource: 'kubernetes', namespace: 'commerce-engine-prod', health: { status: 'EMBEDDED', reason: 'EMBEDDED_IN_RUNTIME', runtimeStatus: 'UP' } },
            ],
            total: 5, page: 0, size: 20, hasNext: false,
          },
        }),
      })
    })
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/sc/services')
    await expect(page.getByRole('heading', { name: 'Service Catalog', level: 1 })).toBeVisible()
    await expect(page.getByText('2/2 ready').first()).toBeVisible()
    await expect(page.locator('[data-testid="service-block"]').getByText('DEGRADED', { exact: true }).first()).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Business services & modules', level: 2 })).toBeVisible()
    await expect(page.locator('[data-testid="service-block"]').getByText('Not monitored · fail-closed', { exact: true }).first()).toBeVisible()
    await expect(page.getByRole('button', { name: /Host: commerce-runtime/ })).toBeVisible()
    await expect(page.getByText('commerce-engine-prod').first()).toBeVisible()
    await page.getByRole('button', { name: 'View service details for Commerce Runtime' }).first().click()
    const drawer = page.getByRole('dialog')
    await expect(drawer.getByText('Kubernetes workload')).toBeVisible()
    await expect(drawer.getByText('commerce-runtime-api').first()).toBeVisible()
    await expect(drawer.getByText('2/2 ready · 2 available · 2 updated')).toBeVisible()
    await expect(drawer.getByText('deepcommerce/commerce-runtime-api:0.1.0')).toBeVisible()
    // Embedded-module reverse lookup keeps embedded units (incl. adapter libraries) reachable via host.
    await expect(drawer.getByText('Embedded modules')).toBeVisible()
    await expect(drawer.getByRole('button', { name: /Order/ }).first()).toBeVisible()
  })

  test('service catalog shows static fallback banner when kubernetes discovery is unavailable', async ({ page }) => {
    await installMockPlatform(page)
    await page.route(/\/admin\/api\/v1\/services\/summary$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: {
            total: 2, up: 1, down: 1, degraded: 0, unknown: 0, deployed: 2,
            healthSnapshotAvailable: true, discoverySource: 'static-fallback', discoveryAvailable: false,
            discoveryReason: 'HTTP 403 Forbidden', generatedAt: '2026-12-22T10:00:00Z',
          },
        }),
      })
    })
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/sc/services')
    await expect(page.getByText(/Kubernetes discovery is unavailable \(HTTP 403 Forbidden\)/)).toBeVisible()
    await expect(page.getByText('Static fallback').first()).toBeVisible()
  })

  test('service catalog hides legacy archive by default and exposes it only through an explicit toggle', async ({ page }) => {
    await installMockPlatform(page)
    const serviceRequests: string[] = []
    page.on('request', (req) => {
      if (/\/admin\/api\/v1\/services(\?|$)/.test(req.url())) serviceRequests.push(req.url())
    })
    await page.route(/\/admin\/api\/v1\/services\/summary$/, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          code: '200', message: 'success', traceId: 'test',
          data: {
            total: 1, registryTotal: 2, archived: 1, up: 1, down: 0, degraded: 0, unknown: 0,
            deployed: 1, notDeployed: 0, notMonitored: 0, embedded: 0, retired: 1,
            unregisteredWorkloads: 0, discoverySource: 'kubernetes', discoveryAvailable: true,
            namespace: 'commerce-engine-dev', generatedAt: '2026-12-22T10:00:00Z',
          },
        }),
      })
    })
    await page.route(/\/admin\/api\/v1\/services(?:\?.*)?$/, async (route) => {
      const includeLegacy = route.request().url().includes('includeLegacy=true')
      const rows = [
        { name: 'commerce-runtime', displayName: 'Commerce Runtime', category: 'core', lifecycle: 'active', deploymentStatus: 'DEPLOYED', discoverySource: 'kubernetes', namespace: 'commerce-engine-dev', readyReplicas: 2, desiredReplicas: 2, health: { status: 'UP', reason: 'READY' } },
        ...(includeLegacy ? [{ name: 'legacy-inventory', displayName: 'Legacy Inventory', category: 'core', lifecycle: 'legacy-retired', deploymentStatus: 'RETIRED', discoverySource: 'kubernetes', health: { status: 'RETIRED', reason: 'LEGACY_RETIRED' } }] : []),
      ]
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ code: '200', message: 'success', traceId: 'test', data: { data: rows, total: rows.length, page: 0, size: 20, hasNext: false } }),
      })
    })
    await loginAsMock(page, 'sys_admin', 'group-richemont')
    await page.goto('/sc/services')
    await expect(page.getByText('Commerce Runtime').first()).toBeVisible()
    await expect(page.getByText('Legacy Inventory')).toHaveCount(0)
    await expect(page.getByRole('tablist')).toHaveCount(0)
    // Archive is a collapsed section: fetched once with includeLegacy=true, revealed explicitly.
    await expect.poll(() => serviceRequests.some((url) => /[?&]includeLegacy=true/.test(url))).toBe(true)
    const toggle = page.getByRole('button', { name: /Retired archive/ })
    await expect(toggle).toHaveAttribute('aria-expanded', 'false')
    await toggle.click()
    await expect(toggle).toHaveAttribute('aria-expanded', 'true')
    await expect(page.getByText('Legacy Inventory')).toBeVisible()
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
