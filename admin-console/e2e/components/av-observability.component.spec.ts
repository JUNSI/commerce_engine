import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

async function json(page: any, pattern: RegExp, data: unknown) {
  await page.route(pattern, async (route: any) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ code: '200', message: 'success', data, traceId: 'mock-trace' }),
    })
  })
}

const RECENT_EVENTS = [
  {
    id: 'evt-1', traceId: 'trace-real-1', referenceId: 'ORD-1001', source: 'commerce-runtime',
    stage: 'Order', stageKey: 'order', status: 'success', message: 'Order accepted from trusted quote',
    timestamp: '2026-12-21T10:00:00',
  },
  {
    id: 'evt-2', traceId: 'trace-real-1', referenceId: 'ORD-1001', source: 'payment-runtime',
    stage: 'Payment', stageKey: 'payment-attempt', status: 'unknown',
    message: 'PSP response was lost; outcome is UNKNOWN', timestamp: '2026-12-21T10:00:01',
  },
  {
    id: 'evt-3', traceId: 'trace-real-1', referenceId: 'ORD-1001', source: 'payment-runtime',
    stage: 'Payment', stageKey: 'payment-query', status: 'success', message: 'Payment succeeded',
    timestamp: '2026-12-21T10:00:02',
  },
]

const RECON_RECORDS = {
  content: [
    {
      id: 7, reconciliationNo: 'REC-RUNTIME-001', channel: 'alipay', adapterVendor: 'alipay',
      orderNo: 'ORD-1001', paymentNo: 'PAY-1001', currency: 'CNY', statementRef: 'STMT-1',
      matchType: 'PAYMENT', platformAmount: 100.0, channelAmount: 90.0, diffAmount: -10.0,
      status: 'DISCREPANCY', remark: 'Channel amount differs from platform amount',
      createdAt: '2026-12-21T10:05:00',
    },
    {
      id: 8, reconciliationNo: 'REC-RUNTIME-002', channel: 'wechat', adapterVendor: 'wechat',
      orderNo: 'ORD-1002', paymentNo: 'PAY-1002', currency: 'CNY', platformAmount: 50.0,
      channelAmount: 50.0, diffAmount: 0.0, status: 'UNMATCHED', remark: 'No matching payment/refund fact',
      createdAt: '2026-12-21T10:06:00',
    },
  ],
  total: 2, page: 0, size: 20, hasNext: false, source: 'PAYMENT_RUNTIME', enabled: true,
}

test.describe('AV observability views', () => {
  test('waterfall uses real trace events and reconciliations load Payment Runtime records', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await json(page, /\/api\/v1\/traces\/recent(?:\?.*)?$/, { events: RECENT_EVENTS })
    await json(page, /\/admin\/api\/v1\/av\/reconciliation\/summary$/, {
      total: 2, counts: { MATCHED: 0, DISCREPANCY: 1, UNMATCHED: 1 }, source: 'PAYMENT_RUNTIME', enabled: true,
    })
    await json(page, /\/admin\/api\/v1\/av\/reconciliation(?:\?.*)?$/, RECON_RECORDS)

    await page.goto('/av/waterfall')
    await expect(page.getByRole('heading', { name: 'Trace Waterfall' })).toBeVisible()
    await expect(page.getByText('3 events', { exact: true })).toBeVisible()
    await expect(page.getByRole('link', { name: /View transaction details/ })).toBeVisible()
    await page.getByRole('button', { name: /Payment Attempt, Payments/ }).first().click()
    await expect(page.getByRole('link', { name: 'ORD-1001' })).toBeVisible()

    await page.goto('/av/reconciliation')
    await expect(page.getByRole('heading', { name: 'Reconciliation Dashboard' })).toBeVisible()
    await expect(page.getByText('REC-RUNTIME-001')).toBeVisible()
    await expect(page.getByText('REC-RUNTIME-002')).toBeVisible()
    await expect(page.getByText('Unmatched').first()).toBeVisible()
    await page.getByRole('button', { name: 'Details' }).first().click()
    await expect(page.getByText('Channel amount differs from platform amount')).toBeVisible()
    await expect(page.getByRole('link', { name: /Open order/ })).toHaveAttribute('href', '/oc/orders?search=ORD-1001')
  })

  test('adapter observability redirects to runtime governance and keeps legacy probes folded', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await json(page, /\/api\/v1\/integrations\/landscape$/, [
      {
        id: 'oms-baison', connectorId: 'oms-baison', name: 'OMS-Baison', type: 'oms', status: 'unknown',
        probed: false, healthSource: 'SEED', healthDetail: 'Simulated connector not probed yet',
        version: '2.1.0', simulated: true, source: 'OMS_SIMULATOR:oms-baison', owner: 'INTEGRATION', environment: 'non-prod',
      },
    ])
    await json(page, /\/admin\/api\/v1\/av\/adapters$/, [
      {
        id: 'AD-001', name: 'oms-sap-adapter', type: 'OMS', status: 'disconnected', rawStatus: 'DOWN',
        probeLatencyMs: 812, lastPingAt: '2026-12-21T10:00:00Z', healthSource: 'http-actuator',
        healthReason: 'CONNECTION_REFUSED', healthDetail: 'Health probe failed',
      },
    ])
    await page.goto('/av/adapters')
    await expect(page).toHaveURL(/\/ic\/landscape\?tab=runtime/)
    await expect(page.getByRole('heading', { name: 'Integration Service Connectors' })).toHaveCount(0)
    await expect(page.getByText('OMS-Baison').first()).toBeVisible()
    const legacyToggle = page.getByRole('button', { name: /Legacy adapter service probes/ })
    await expect(legacyToggle).toHaveAttribute('aria-expanded', 'false')
    await legacyToggle.click()
    await expect(legacyToggle).toHaveAttribute('aria-expanded', 'true')
    await expect(page.getByText('CONNECTION_REFUSED')).toBeVisible()
    await expect(page.getByText('812 ms')).toBeVisible()
  })

  test('topology renders metadata, warnings and filters without overlapping SVG nodes', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await json(page, /\/admin\/api\/v1\/av\/topology$/, {
      nodes: [
        {
          id: 'commerce-runtime', label: 'Commerce Runtime', type: 'runtime', rawType: 'runtime', category: 'runtime',
          status: 'healthy', rawStatus: 'UP', responseTimeMs: 12, ownerTeam: 'order-domain', version: '0.1.0',
          probeSource: 'http-actuator', detail: 'Actuator reported UP', checkedAt: '2026-12-21T10:00:00Z',
        },
        {
          id: 'inventory-service', label: 'Inventory', type: 'service', rawType: 'core', category: 'core',
          status: 'unknown', rawStatus: 'UNKNOWN', responseTimeMs: 0, ownerTeam: 'inventory-domain',
          reason: 'NOT_IN_REGISTRY',
        },
      ],
      edges: [{ from: 'commerce-runtime', to: 'inventory-service', label: 'sync-query' }],
      warnings: ['Service registry dependencies are unavailable'],
      generatedAt: '2026-12-21T10:00:00Z',
    })
    await page.goto('/av/graph')
    await expect(page.getByText('Service registry dependencies are unavailable')).toBeVisible()
    await page.getByRole('button', { name: /Commerce Runtime/ }).click()
    await expect(page.getByText('order-domain', { exact: true })).toBeVisible()
    await expect(page.locator('button[aria-pressed]').filter({ hasText: 'Inventory' })).toBeVisible()
    await page.getByLabel('Search services, owners or types…').fill('inventory')
    await expect(page.getByRole('button', { name: /Commerce Runtime/ })).toHaveCount(0)
    await expect(page.locator('button[aria-pressed]').filter({ hasText: 'Inventory' })).toBeVisible()
  })

  test('replay is renamed and gates sections by permission', async ({ page }) => {
    await installMockPlatform(page)
    await loginAsMock(page, 'ops', 'maison-cartier')
    await page.goto('/av/replay')
    await expect(page.getByRole('heading', { name: 'Approval & Audit Review' })).toBeVisible()
    await expect(page.getByText('Approval view permission required')).toBeVisible()
    await expect(page.getByText('Audit view permission required')).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Transaction Event Replay' })).toHaveCount(0)
    await expect(page.getByText('Transaction event replay is available in Transaction Trace')).toHaveCount(0)
  })
})
