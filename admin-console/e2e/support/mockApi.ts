import type { Page, Route } from '@playwright/test'

export interface MockPlatformOptions {
  policyEligible?: boolean
  traceEvents?: any[]
  legacyAdminMock?: boolean
  /**
   * Overrides for GET /admin/api/v1/platform/module-availability.
   * New roadmap modules default to false (feature gates closed); pass e.g.
   * { channelsExtended: true } to exercise the enabled scenario.
   */
  moduleOverrides?: Record<string, boolean>
  /** Include channel/logistics/SAP/CRM fixtures for adapter-type page tests. */
  includeAllAdapterTypes?: boolean
}

const GROUP_WORKSPACE = {
  id: 'group-richemont',
  name: 'Richemont Group',
  type: 'group',
  tenantId: 'group',
  maisonId: null,
  description: 'Group governance workspace — technical and resource boundaries only',
  synthetic: true,
  brands: [
    { id: 'cartier', name: 'Cartier' },
    { id: 'van-cleef', name: 'Van Cleef & Arpels' },
  ],
}

const MAISON_WORKSPACE = {
  id: 'maison-cartier',
  name: 'Cartier Maison',
  type: 'maison',
  tenantId: 'maison-a',
  maisonId: 'maison-a',
  description: 'Cartier commercial workspace',
  synthetic: true,
  brands: [{ id: 'cartier', name: 'Cartier' }],
}

const CAPABILITIES = [
  { featureKey: 'order-create', feature: 'Order Creation', channels: { web: 'enabled', crc: 'enabled', retail: 'restricted' }, reasons: { web: 'Synthetic seed', crc: 'Synthetic seed', retail: 'Retail assisted sale requires store scope' } },
  { featureKey: 'payment', feature: 'Payment Processing', channels: { web: 'enabled', crc: 'enabled', retail: 'disabled' }, reasons: {} },
  { featureKey: 'campaign', feature: 'Campaign Discount', channels: { web: 'enabled', crc: 'disabled', retail: 'unavailable' }, reasons: {} },
]

// R2.1: extended channel columns only carry data when channelsExtended is enabled.
const CAPABILITIES_EXTENDED = CAPABILITIES.map((row) => ({
  ...row,
  channels: { ...row.channels, mini_program: 'enabled', popup: 'restricted', family: 'disabled' },
}))

// R0.2: GET /api/v1/integrations/spokes contract shape. Includes one live spoke
// that is fail-closed because endpoint/credential are not configured.
const SPOKES = [
  { key: 'oms', mode: 'simulated', enabled: true, endpointConfigured: true, credentialConfigured: true, failClosed: false },
  { key: 'crm', mode: 'disabled', enabled: false, endpointConfigured: false, credentialConfigured: false, failClosed: false },
  { key: 'ocp', mode: 'live', enabled: true, endpointConfigured: false, credentialConfigured: false, failClosed: true },
  { key: 'carrier', mode: 'simulated', enabled: true, endpointConfigured: true, credentialConfigured: false, failClosed: false },
  { key: 'fapiao', mode: 'disabled', enabled: false, endpointConfigured: false, credentialConfigured: false, failClosed: false },
  { key: 'marketplace2', mode: 'live', enabled: true, endpointConfigured: true, credentialConfigured: true, failClosed: false },
]

const FAPIAO_RECORDS = [
  {
    id: 1, fapiaoNo: 'FAP-20261224-001', orderNo: 'ORD-20261224-001', type: 'company',
    title: 'Cartier Shanghai Co., Ltd.', amount: 30000, status: 'ISSUED',
    issuedAt: '2026-12-24T10:15:00', externalSerialNo: 'XF-20261224-0001',
    externalPdfUrl: 'https://fapiao.example.test/FP-20261224-001.pdf', provider: 'XFORCE',
  },
  {
    id: 2, fapiaoNo: 'FAP-20261224-002', orderNo: 'ORD-20261224-002', type: 'personal',
    title: 'Li Wei', amount: 12800, status: 'PENDING',
    issuedAt: null, externalSerialNo: null, externalPdfUrl: null, provider: 'XFORCE',
  },
  {
    id: 3, fapiaoNo: 'FAP-20261224-003', orderNo: 'ORD-20261224-003', type: 'company',
    title: 'Richemont Retail', amount: 5600, status: 'RED_FLUSHED',
    issuedAt: '2026-12-20T09:00:00', externalSerialNo: 'XF-20261220-0003',
    externalPdfUrl: null, provider: 'XFORCE',
  },
]

const BRANDS = [
  {
    id: 'cartier',
    name: 'Cartier',
    authorized: true,
    channels: [
      { channel: 'web', status: 'active' },
      { channel: 'crc', status: 'active' },
      { channel: 'retail', status: 'restricted' },
    ],
  },
]

const CONFIG_ITEMS = [
  { key: 'security.require_mfa', value: 'true', scope: 'GROUP', source: 'GROUP', locked: true, version: 1 },
  { key: 'payment.currency', value: 'CNY', scope: 'MAISON', source: 'MAISON', locked: true, version: 1 },
  { key: 'payment.enabled', value: 'true', scope: 'CHANNEL', source: 'CHANNEL', locked: false, version: 1 },
]

const ACTIVE_POLICY_CONTENT = {
  payment: {
    allowedMethods: ['ALIPAY', 'WECHAT_PAY', 'UNIONPAY'],
    maxAmount: 100000,
    currency: 'CNY',
    channels: { web: true, crc: true, retail: false },
  },
  discount: {
    tiers: { gold: 0.1, platinum: 0.15 },
    channels: ['web', 'crc'],
    maxRate: 0.2,
    retailAllowed: false,
  },
  continuity: {
    decisions: {
      OUT_OF_STOCK: 'EXPLICIT_REJECTION',
      TIMEOUT: 'TECHNICAL_TIMEOUT',
      UNKNOWN: 'UNKNOWN_OUTCOME',
      UNAVAILABLE: 'DEPENDENCY_UNAVAILABLE',
      AUTH_ERROR: 'AUTH_OR_CONFIG_ERROR',
    },
    allowedActions: ['SAVE_BASKET', 'QUERY_ORIGINAL_REFERENCE', 'CREATE_PENDING_CONFIRMATION'],
    inventoryPromise: false,
  },
}

const RELEASES = [
  {
    releaseNo: 'REL-ACTIVE-001',
    status: 'ACTIVE',
    tenantId: 'maison-a',
    maisonId: 'maison-a',
    contentJson: JSON.stringify(ACTIVE_POLICY_CONTENT, null, 2),
    contentHash: 'a'.repeat(64),
    createdBy: 'admin',
    approvedBy: 'reviewer',
    createdAt: '2026-12-19T10:00:00',
    expiresAt: '2026-12-20T10:00:00',
  },
  {
    releaseNo: 'REL-DRAFT-001',
    status: 'DRAFT',
    tenantId: 'maison-a',
    maisonId: 'maison-a',
    contentJson: JSON.stringify(ACTIVE_POLICY_CONTENT, null, 2),
    contentHash: 'b'.repeat(64),
    createdBy: 'admin',
    createdAt: '2026-12-19T11:00:00',
  },
  {
    releaseNo: 'REL-REVIEW-001',
    status: 'VALIDATED',
    tenantId: 'maison-a',
    maisonId: 'maison-a',
    marketId: 'CN',
    sellingEntityId: 'SE-CARTIER-CN',
    contentJson: JSON.stringify({
      ...ACTIVE_POLICY_CONTENT,
      discount: { ...ACTIVE_POLICY_CONTENT.discount, tiers: { gold: 0.15, platinum: 0.2 } },
    }, null, 2),
    contentHash: 'c'.repeat(64),
    createdBy: 'alice',
    validatedBy: 'validator',
    baselineReleaseNo: 'REL-ACTIVE-001',
    createdAt: '2026-12-19T12:00:00',
    requiredApprovals: 2,
    approvalCount: 0,
    approvals: [],
  },
  {
    releaseNo: 'REL-REJECTED-001',
    status: 'REJECTED',
    tenantId: 'maison-a',
    maisonId: 'maison-a',
    contentJson: JSON.stringify(ACTIVE_POLICY_CONTENT, null, 2),
    contentHash: 'd'.repeat(64),
    createdBy: 'alice',
    rejectedBy: 'reviewer',
    rejectionReason: 'Exceeds approved discount plan',
    createdAt: '2026-12-18T09:00:00',
    requiredApprovals: 2,
    approvalCount: 0,
    approvals: [],
  },
]

const INTEGRATIONS = [
  {
    connectorId: 'oms-baison', name: 'OMS-Baison', type: 'oms', status: 'unknown', storedStatus: 'healthy',
    probed: false, healthSource: 'SIMULATED_UNPROBED',
    healthDetail: 'Simulated connector status has not been verified by a live health probe',
    version: '2.1.0', simulated: true, source: 'OMS_SIMULATOR:oms-baison', owner: 'INTEGRATION',
    authorized: true, authorizationSource: 'BINDING', authorizationApplicable: true, bound: true,
    readOnly: false, switchable: false, healthGate: 'HEALTHY', requiresHealthAck: false,
    scopeRestricted: false, instanceId: 'oms-baison-nonprod', environment: 'non-prod',
    instanceConfigured: true, instanceVersion: '2.1.0', provider: 'BAISON', mappingProfile: 'BAISON_V1',
    authMode: 'NONE', credentialConfigured: true, healthPath: '/health', endpoint: 'sim://oms-baison',
    timeoutMs: 1500, configSource: 'SYNTHETIC_SEED',
    configVersion: 'seed-v1',
    lastOperation: { action: 'binding', timestamp: '2026-12-19T10:00:00', success: true, operationStatus: 'COMPLETED' },
  },
  {
    connectorId: 'oms-baozun', name: 'OMS-Baozun', type: 'oms', status: 'unknown', storedStatus: 'healthy',
    probed: false, healthSource: 'SIMULATED_UNPROBED',
    healthDetail: 'Simulated connector status has not been verified by a live health probe',
    version: '1.8.3', simulated: true, source: 'OMS_SIMULATOR:oms-baozun', owner: 'INTEGRATION',
    authorized: true, authorizationSource: 'ADMIN', authorizationApplicable: true, bound: false,
    readOnly: false, switchable: true, healthGate: 'UNPROBED_ACK_REQUIRED', requiresHealthAck: true,
    scopeRestricted: false, instanceId: 'oms-baozun-nonprod', environment: 'non-prod',
    instanceConfigured: true, instanceVersion: '1.8.3', provider: 'BAOZUN', mappingProfile: 'BAOZUN_V1',
    authMode: 'NONE', credentialConfigured: true, healthPath: '/health', endpoint: 'sim://oms-baozun',
    timeoutMs: 1500, configSource: 'SYNTHETIC_SEED',
    configVersion: 'seed-v1',
  },
  {
    connectorId: 'payment-alipay', name: 'Alipay (Payment Runtime)', type: 'payment', status: 'unknown',
    storedStatus: 'healthy', probed: false, healthSource: 'SIMULATED_UNPROBED',
    healthDetail: 'Simulated connector status has not been verified by a live health probe',
    version: '3.0.1', simulated: true, source: 'SIMULATOR:payment-alipay', owner: 'PAYMENT',
    authorized: true, authorizationSource: 'NOT_REQUIRED', authorizationApplicable: false, bound: false,
    readOnly: true, readOnlyReason: 'Managed by Payment Runtime; read-only in Integration landscape',
    switchable: false, healthGate: 'NOT_APPLICABLE', requiresHealthAck: false, scopeRestricted: false,
    provider: 'GENERIC', mappingProfile: 'GENERIC_V1', authMode: 'NONE', credentialConfigured: true,
    healthPath: '/health', endpoint: 'sim://payment-alipay', timeoutMs: 1500,
    configSource: 'SYNTHETIC_SEED', configVersion: 'seed-v1',
  },
]

const EXTRA_INTEGRATIONS = [
  {
    connectorId: 'channel-tmall', name: 'Tmall', type: 'channel', status: 'unknown', storedStatus: 'healthy',
    probed: false, healthSource: 'SIMULATED_UNPROBED',
    healthDetail: 'Simulated connector status has not been verified by a live health probe',
    version: '2.0.0', simulated: true, source: 'SIMULATOR:channel-tmall', owner: 'INTEGRATION',
    authorized: true, authorizationSource: 'NOT_REQUIRED', authorizationApplicable: false, bound: false,
    readOnly: false, switchable: false, healthGate: 'NOT_APPLICABLE', requiresHealthAck: false,
    scopeRestricted: false, instanceId: 'channel-tmall-nonprod', environment: 'non-prod',
    instanceConfigured: true, instanceVersion: '2.0.0', provider: 'GENERIC', mappingProfile: 'GENERIC_V1',
    authMode: 'NONE', credentialConfigured: true, healthPath: '/health', endpoint: 'sim://channel-tmall',
    timeoutMs: 1500, configSource: 'SYNTHETIC_SEED', configVersion: 'seed-v1',
  },
  {
    connectorId: 'logi-sf', name: 'SF Express', type: 'logistics', status: 'unknown', storedStatus: 'healthy',
    probed: false, healthSource: 'SIMULATED_UNPROBED',
    healthDetail: 'Simulated connector status has not been verified by a live health probe',
    version: '1.2.0', simulated: true, source: 'SIMULATOR:logi-sf', owner: 'INTEGRATION',
    authorized: true, authorizationSource: 'NOT_REQUIRED', authorizationApplicable: false, bound: false,
    readOnly: false, switchable: false, healthGate: 'NOT_APPLICABLE', requiresHealthAck: false,
    scopeRestricted: false, instanceId: 'logi-sf-nonprod', environment: 'non-prod',
    instanceConfigured: true, instanceVersion: '1.2.0', provider: 'GENERIC', mappingProfile: 'GENERIC_V1',
    authMode: 'NONE', credentialConfigured: true, healthPath: '/health', endpoint: 'sim://logi-sf',
    timeoutMs: 1500, configSource: 'SYNTHETIC_SEED', configVersion: 'seed-v1',
  },
  {
    connectorId: 'sap-po', name: 'SAP-PO', type: 'sap', status: 'unknown', storedStatus: 'healthy',
    probed: false, healthSource: 'SIMULATED_UNPROBED',
    healthDetail: 'Simulated connector status has not been verified by a live health probe',
    version: '4.0.0', simulated: true, source: 'SIMULATOR:sap-po', owner: 'INTEGRATION',
    authorized: true, authorizationSource: 'NOT_REQUIRED', authorizationApplicable: false, bound: false,
    readOnly: false, switchable: false, healthGate: 'NOT_APPLICABLE', requiresHealthAck: false,
    scopeRestricted: false, instanceId: 'sap-po-nonprod', environment: 'non-prod',
    instanceConfigured: true, instanceVersion: '4.0.0', provider: 'GENERIC', mappingProfile: 'GENERIC_V1',
    authMode: 'NONE', credentialConfigured: true, healthPath: '/health', endpoint: 'sim://sap-po',
    timeoutMs: 1500, configSource: 'SYNTHETIC_SEED', configVersion: 'seed-v1',
  },
  {
    connectorId: 'crm-webpower', name: 'Webpower', type: 'crm', status: 'disabled', storedStatus: 'disabled',
    probed: false, healthSource: 'SIMULATED_UNPROBED',
    healthDetail: 'Adapter is disabled in configuration',
    version: '1.0.0', simulated: true, source: 'SIMULATOR:crm-webpower', owner: 'INTEGRATION',
    authorized: true, authorizationSource: 'NOT_REQUIRED', authorizationApplicable: false, bound: false,
    readOnly: false, switchable: false, healthGate: 'NOT_APPLICABLE', requiresHealthAck: false,
    scopeRestricted: false, instanceId: 'crm-webpower-nonprod', environment: 'non-prod',
    instanceConfigured: true, instanceVersion: '1.0.0', provider: 'GENERIC', mappingProfile: 'GENERIC_V1',
    authMode: 'NONE', credentialConfigured: true, healthPath: '/health', endpoint: 'sim://crm-webpower',
    timeoutMs: 1500, configSource: 'SYNTHETIC_SEED', configVersion: 'seed-v1',
  },
]

const DEFAULT_TRACE_EVENTS = [
  { id: 'evt-1', stage: '报价', stageKey: 'quote', status: 'success', timestamp: '2026-12-19T10:23:15Z', message: 'Trusted quote generated', details: { sku: 'RING-001', qty: '1' } },
  { id: 'evt-2', stage: '政策', stageKey: 'policy', status: 'success', timestamp: '2026-12-19T10:23:16Z', message: 'Gold member discount applied', details: { discountRate: '0.10' } },
  { id: 'evt-3', stage: '连续', stageKey: 'continuity', status: 'pending', timestamp: '2026-12-19T10:23:17Z', message: 'OMS timeout', details: { allowedActions: 'SAVE_BASKET,QUERY_ORIGINAL_REFERENCE' } },
  { id: 'evt-4', stage: '订单', stageKey: 'order', status: 'success', timestamp: '2026-12-19T10:23:45Z', message: 'Order accepted from trusted quote', details: { orderNo: 'ORD-20261219001' } },
]

function wrap(data: any) {
  return JSON.stringify({ code: '200', message: 'success', data, traceId: 'test-trace' })
}

async function fulfill(route: Route, data: any, status = 200) {
  await route.fulfill({ status, contentType: 'application/json', body: wrap(data) })
}

export async function installMockPlatform(page: Page, options: MockPlatformOptions = {}) {
  const traceEvents = options.traceEvents || DEFAULT_TRACE_EVENTS
  const policyEligible = options.policyEligible ?? true
  const modules = {
    approvals: true,
    compliance: true,
    referentials: true,
    saga: true,
    // Roadmap module gates default to closed.
    channelsExtended: false,
    notification: false,
    myaccess: false,
    socialLogin: false,
    customization: false,
    pspLive: false,
    riskLive: false,
    ...(options.moduleOverrides || {}),
  }
  const capabilities = modules.channelsExtended ? CAPABILITIES_EXTENDED : CAPABILITIES
  let policyReleases = RELEASES.map((release: any) => ({
    ...release,
    requiredApprovals: release.requiredApprovals ?? 2,
    approvalCount: release.approvalCount ?? (release.status === 'ACTIVE' ? 2 : 0),
    approvals: release.approvals ?? (release.status === 'ACTIVE'
      ? [{ actor: 'reviewer-1', comment: 'Approved', createdAt: '2026-12-19T09:30:00' }, { actor: 'reviewer-2', comment: 'Approved', createdAt: '2026-12-19T09:45:00' }]
      : []),
  }))

  await page.route(/\/admin\/api\/v1\/platform\/module-availability$/, async (route) => {
    await fulfill(route, { modules, ...modules })
  })
  await page.route(/\/api\/v1\/workspaces$/, async (route) => {
    if (route.request().method() === 'GET') {
      await fulfill(route, [GROUP_WORKSPACE, MAISON_WORKSPACE])
    } else {
      await route.fulfill({ status: 404, body: '{}' })
    }
  })
  await page.route(/\/api\/v1\/workspaces\/logout$/, async (route) => {
    await fulfill(route, { loggedOut: true })
  })
  await page.route(/\/api\/v1\/workspaces\/[^/]+\/session$/, async (route) => {
    const match = route.request().url().match(/workspaces\/([^/]+)\/session/)
    const id = decodeURIComponent(match?.[1] || 'maison-cartier')
    const isGroup = id.startsWith('group')
    const workspace = isGroup ? GROUP_WORKSPACE : { ...MAISON_WORKSPACE, id, name: id === 'maison-vca' ? 'Van Cleef & Arpels' : MAISON_WORKSPACE.name }
    let identity: any = { sub: 'admin', roles: ['sys_admin'] }
    try {
      const bearer = (route.request().headers()['authorization'] || '').replace(/^Bearer\s+/i, '')
      if (bearer) identity = JSON.parse(atob(bearer))
    } catch {
      // Keep the default mock identity for tests that do not seed a bearer token.
    }
    const token = btoa(JSON.stringify({
      sub: identity.sub || 'admin',
      roles: Array.isArray(identity.roles) ? identity.roles : ['sys_admin'],
      iat: Date.now(),
      exp: Date.now() + 3600_000,
      tenant: workspace.tenantId,
      maison: workspace.maisonId || '',
      workspaceId: workspace.id,
      workspaceType: workspace.type,
    }))
    await fulfill(route, {
      token,
      workspace,
      capabilities,
      brands: isGroup ? BRANDS : BRANDS,
    })
  })
  await page.route(/\/api\/v1\/workspaces\/[^/]+\/capabilities/, async (route) => {
    await fulfill(route, capabilities)
  })
  await page.route(/\/api\/v1\/workspaces\/[^/]+\/brands/, async (route) => {
    await fulfill(route, BRANDS)
  })
  await page.route(/\/api\/v1\/config\/effective/, async (route) => {
    await fulfill(route, CONFIG_ITEMS)
  })
  await page.route(/\/api\/v1\/config\/definitions/, async (route) => {
    await fulfill(route, [
      { key: 'security.require_mfa', ownerLevel: 'GROUP', type: 'BOOLEAN', description: 'MFA required', groupHardConstraint: true, allowedValues: 'true,false', defaultValue: 'true' },
      { key: 'payment.allowed_methods', ownerLevel: 'GROUP', type: 'CSV', description: 'Allowed payment methods', groupHardConstraint: true, allowedValues: 'ALIPAY,WECHAT_PAY,UNIONPAY', defaultValue: 'ALIPAY,WECHAT_PAY,UNIONPAY' },
      { key: 'discount.max_rate', ownerLevel: 'GROUP', type: 'DECIMAL', description: 'Maximum discount rate', groupHardConstraint: true, min: 0, max: 0.2, defaultValue: '0.20' },
      { key: 'payment.currency', ownerLevel: 'MAISON', type: 'STRING', description: 'Currency', allowedValues: 'CNY,USD,EUR,HKD', defaultValue: 'CNY' },
    ])
  })
  await page.route(/\/api\/v1\/policy-releases\?/, async (route) => {
    await fulfill(route, policyReleases)
  })
  await page.route(/\/api\/v1\/policy-releases$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON?.() || {}
      const created = {
        releaseNo: 'REL-NEW-001',
        status: 'DRAFT',
        tenantId: 'maison-a',
        maisonId: 'maison-a',
        contentJson: body.contentJson || JSON.stringify(ACTIVE_POLICY_CONTENT),
        contentHash: 'e'.repeat(64),
        createdBy: 'admin',
        createdAt: '2026-12-21T10:00:00',
        requiredApprovals: 2,
        approvalCount: 0,
        approvals: [],
      }
      policyReleases = [created, ...policyReleases.filter((r: any) => r.releaseNo !== created.releaseNo)]
      await fulfill(route, created)
      return
    }
    await fulfill(route, policyReleases)
  })
  await page.route(/\/api\/v1\/policy-releases\/[^/]+\/(validate|approve|reject|discard|prepare|activate|revoke|verify)/, async (route) => {
    const url = route.request().url()
    const releaseNo = url.match(/policy-releases\/([^/]+)\//)?.[1] || 'REL-DRAFT-001'
    const existing = policyReleases.find((r: any) => r.releaseNo === releaseNo)
    const body = route.request().postDataJSON?.() || {}
    if (url.includes('/verify')) {
      await fulfill(route, { releaseNo, valid: true, signatureValid: true, hashValid: true, expired: false })
      return
    }
    if (url.includes('/approve') && (releaseNo === 'REL-DRAFT-001' || releaseNo === 'REL-NEW-001')) {
      await route.fulfill({
        status: 403,
        contentType: 'application/json',
        body: JSON.stringify({ code: 'DC-AUTH-002', message: 'Separation of duties violation: policy creator cannot approve their own release' }),
      })
      return
    }
    if (!existing) {
      await route.fulfill({ status: 404, contentType: 'application/json', body: JSON.stringify({ code: 'NOT_FOUND', message: 'Release not found' }) })
      return
    }
    let updated: any = { ...existing }
    if (url.includes('/validate')) {
      updated = { ...updated, status: 'VALIDATED', validatedBy: 'sys_admin', approvalCount: 0, requiredApprovals: updated.requiredApprovals || 2, approvals: [] }
    } else if (url.includes('/approve')) {
      const actor = 'sys_admin'
      const approvals = [...(updated.approvals || [])]
      if (!approvals.some((item: any) => item.actor === actor)) {
        approvals.push({ actor, comment: body.comment || '', createdAt: '2026-12-21T10:05:00' })
      }
      const required = updated.requiredApprovals || 2
      updated = {
        ...updated,
        approvals,
        approvalCount: approvals.length,
        requiredApprovals: required,
        approvedBy: approvals.map((item: any) => item.actor).join(', '),
        status: approvals.length >= required ? 'APPROVED' : 'VALIDATED',
      }
    } else if (url.includes('/reject')) {
      updated = {
        ...updated,
        status: 'REJECTED',
        rejectedBy: 'sys_admin',
        rejectionReason: body.reason || body.comment || '',
      }
    } else if (url.includes('/discard')) {
      updated = { ...updated, status: 'DISCARDED' }
    } else if (url.includes('/prepare')) {
      updated = { ...updated, status: 'PREPARED' }
    } else if (url.includes('/activate')) {
      updated = { ...updated, status: 'ACTIVE', activatedAt: '2026-12-21T10:10:00', expiresAt: '2027-01-20T10:10:00', manifestSignature: 'mock-signature' }
      policyReleases = policyReleases.map((r: any) => r.releaseNo !== releaseNo && r.status === 'ACTIVE' ? { ...r, status: 'EXPIRED' } : r)
    } else if (url.includes('/revoke')) {
      updated = { ...updated, status: 'REVOKED' }
    }
    policyReleases = policyReleases.map((r: any) => r.releaseNo === releaseNo ? updated : r)
    await fulfill(route, updated)
  })
  await page.route(/\/api\/v1\/policy-decisions\/evaluate$/, async (route) => {
    const body = route.request().postDataJSON?.() || {}
    const price = Number(body.price || 0) * Number(body.quantity || 1)
    const channel = body.channel || 'web'
    let inline: any = null
    try { inline = body.previewContentJson ? JSON.parse(body.previewContentJson) : null } catch { inline = null }
    const inlineRate = inline ? Number(inline?.discount?.tiers?.gold ?? 0.12) : null
    const eligible = policyEligible && body.customerTier === 'gold' && channel !== 'retail'
    const rate = inline ? inlineRate : eligible ? 0.1 : 0
    await fulfill(route, {
      eligible: inline ? rate > 0 && channel !== 'retail' : eligible,
      policyId: inline ? `DISC-INLINE-${body.customerTier || 'standard'}` : eligible ? 'DISC-GOLD-REL-ACTIVE-001' : 'BASE-REL-ACTIVE-001',
      policyName: inline ? 'Gold Member Discount' : eligible ? 'Gold Member Discount' : 'Base Pricing Policy',
      policyReleaseId: inline ? 'UNSAVED_DRAFT' : (body.previewReleaseNo || 'REL-ACTIVE-001'),
      policyVersion: 'hash',
      source: inline ? 'INLINE_PREVIEW' : 'RELEASE',
      simulation: Boolean(body.previewReleaseNo || inline),
      evaluatedAt: '2026-12-19T12:00:00Z',
      reason: eligible ? 'Gold member qualifies for 10% discount on web channel' : 'Standard pricing applies — no promotional discount matched',
      restriction: eligible ? 'Not applicable to limited edition items' : 'Minimum order amount ¥500 for free shipping',
      channelConflict: false,
      matchedChannels: ['web', 'crc'],
      discountRate: rate,
      basePrice: price,
      finalPrice: price * (1 - rate),
      currency: 'CNY',
    })
  })
  await page.route(/\/api\/v1\/policy-decisions\/compare$/, async (route) => {
    const body = route.request().postDataJSON?.() || {}
    const price = Number(body.price || 0) * Number(body.quantity || 1)
    let inline: any = null
    try { inline = body.previewContentJson ? JSON.parse(body.previewContentJson) : null } catch { inline = null }
    const inlineRate = inline ? Number(inline?.discount?.tiers?.gold ?? 0.12) : null
    const draftRate = inline ? inlineRate : 0.15
    const draftPolicyReleaseId = inline ? 'UNSAVED_DRAFT' : (body.previewReleaseNo || 'REL-DRAFT-001')
    await fulfill(route, {
      baseline: { eligible: true, policyName: 'Gold Member Discount', policyReleaseId: 'REL-ACTIVE-001', finalPrice: price * 0.9, discountRate: 0.1, currency: 'CNY', eligibleResult: true },
      draft: {
        eligible: true,
        policyName: 'Gold Member Discount',
        policyReleaseId: draftPolicyReleaseId,
        source: inline ? 'INLINE_PREVIEW' : 'RELEASE',
        simulation: true,
        finalPrice: price * (1 - draftRate),
        discountRate: draftRate,
        currency: 'CNY',
      },
      differences: [{ field: 'finalPrice', changed: true }, { field: 'discountRate', baseline: 0.1, draft: draftRate, changed: true }],
      sideEffects: 'NONE',
      simulation: true,
    })
  })
  await page.route(/\/api\/v1\/integrations\/capabilities$/, async (route) => {
    await fulfill(route, { probeEnabled: true, simulatorAllowed: true, configApplyEnabled: true, lifecycleEnabled: true, defaultEnvironment: 'non-prod' })
  })
  await page.route(/\/api\/v1\/integrations\/spokes$/, async (route) => {
    await fulfill(route, { spokes: SPOKES })
  })
  const allIntegrations = options.includeAllAdapterTypes
    ? INTEGRATIONS.concat(EXTRA_INTEGRATIONS)
    : INTEGRATIONS
  const lifecycleEnabledState = new Map<string, boolean>()
  const lifecycleRetiredState = new Map<string, boolean>()
  let mockBoundOmsId = 'oms-baison'
  let mockLastSwitch: any = null
  const withLifecycle = (row: any) => ({
    ...row,
    enabled: lifecycleEnabledState.get(row.connectorId) ?? true,
    retired: lifecycleRetiredState.get(row.connectorId) ?? false,
  })
  const buildIntegrationRow = (row: any) => {
    const withLc = withLifecycle(row)
    const bound = row.connectorId === mockBoundOmsId
    return {
      ...withLc,
      bound,
      switchable: row.type === 'oms' && !bound && row.authorized === true
        && withLc.enabled !== false && withLc.retired !== true,
    }
  }
  const mockOmsInterfaces = (row: any) => {
    const provider = String(row.provider || '').toUpperCase()
    const operable = row.enabled !== false && row.retired !== true
    const simulated = row.simulated === true
    const runtimeState = !operable ? 'INACTIVE' : simulated ? 'SIMULATED' : 'ACTIVE'
    const target = provider === 'BAOZUN' ? '/api/inventory/query' : '/api/inventory/stock'
    const pushState = provider === 'BAISON' ? 'ACTIVE' : 'NOT_WIRED'
    const interfaces = [
      { id: 'availability', category: 'passthrough', direction: 'CE_TO_OMS', entry: 'POST /api/v1/inventory/availability', target: `POST ${target}`, protocol: 'HTTP/JSON', auth: 'NONE', state: runtimeState },
      { id: 'fapiao-passthrough', category: 'passthrough', direction: 'CE_TO_OMS', entry: 'POST /api/v1/fapiao', target: 'OMS fapiao passthrough endpoint', protocol: 'HTTP/JSON', auth: 'NONE', state: 'NOT_WIRED' },
      { id: 'health-probe', category: 'active', direction: 'CE_TO_OMS', entry: 'POST /api/v1/integrations/connectors/{connectorId}/probe', target: 'GET /health', protocol: 'HTTP', auth: 'NONE', state: runtimeState },
      { id: 'order-handoff', category: 'active', direction: 'CE_TO_OMS', entry: 'POST /admin/api/v1/adapters/{vendor}/handoff', target: 'POST /orders/handoff', protocol: 'HTTP/JSON', auth: 'Legacy adapter auth', state: operable ? 'LEGACY_COMPAT' : 'INACTIVE' },
      { id: 'order-cancel', category: 'active', direction: 'CE_TO_OMS', entry: 'POST /admin/api/v1/adapters/{vendor}/cancel', target: 'POST /orders/cancel', protocol: 'HTTP/JSON', auth: 'Legacy adapter auth', state: operable ? 'LEGACY_COMPAT' : 'INACTIVE' },
      { id: 'push-baison-status', category: 'push', direction: 'OMS_TO_CE', entry: 'POST /callbacks/baison/status', target: 'Outbox -> integration.baison.oms.order.status.updated', protocol: 'HTTP webhook', auth: provider === 'BAISON' ? 'HMAC-SHA256 + tenant header' : 'Baison only', state: pushState },
      { id: 'push-handoff-accepted', category: 'push', direction: 'OMS_TO_CE', entry: 'oms.handoff.accepted', target: 'com.deepcommerce.oms.handoff.accepted', protocol: 'CloudEvents / RabbitMQ', auth: 'Contract frozen-v0.1', state: 'CONTRACT_ONLY' },
      { id: 'push-oms-allocated', category: 'push', direction: 'OMS_TO_CE', entry: 'oms.allocated', target: 'com.deepcommerce.oms.allocated', protocol: 'CloudEvents / RabbitMQ', auth: 'Event contract', state: 'CONTRACT_ONLY' },
      { id: 'push-oms-shipped', category: 'push', direction: 'OMS_TO_CE', entry: 'oms.shipped', target: 'com.deepcommerce.oms.shipped', protocol: 'CloudEvents / RabbitMQ', auth: 'Event contract', state: 'CONTRACT_ONLY' },
      { id: 'sellable-projection', category: 'local', direction: 'LOCAL', entry: 'GET /api/v1/inventory/sellable', target: 'inventory_sellable_projections', protocol: 'Local projection', auth: 'Session scope', state: operable ? 'LOCAL' : 'INACTIVE' },
      { id: 'fapiao-query', category: 'local', direction: 'LOCAL', entry: 'GET /admin/api/v1/fapiao', target: 'fapiaos (platform read-only query page)', protocol: 'Local query', auth: 'Session scope', state: 'CONTRACT_ONLY' },
    ]
    return interfaces
  }
  const countInterfaces = (interfaces: any[]) => {
    const counts: Record<string, number> = { total: interfaces.length, active: 0, passthrough: 0, push: 0, local: 0 }
    for (const item of interfaces) counts[item.category] = (counts[item.category] || 0) + 1
    return counts
  }
  const mockTypeInterfaces = (type: string, operable: boolean) => {
    const capState = operable ? 'CAPABILITY_ONLY' : 'INACTIVE'
    if (type === 'payment') {
      return [
        { id: 'payment-attempt', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'POST /api/v1/payment-intents/{intentNo}/attempts', target: 'Payment Runtime -> PSP payment attempt', protocol: 'HTTP/JSON', auth: 'Payment Runtime (PSP credentials)', state: 'EXTERNAL_OWNED' },
        { id: 'payment-query', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'POST /api/v1/payment-intents/{intentNo}/query', target: 'Payment Runtime -> PSP result query', protocol: 'HTTP/JSON', auth: 'Payment Runtime (PSP credentials)', state: 'EXTERNAL_OWNED' },
        { id: 'payment-refund-query', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'POST /api/v1/refunds/{refundNo}/query', target: 'Payment Runtime -> PSP refund query', protocol: 'HTTP/JSON', auth: 'Payment Runtime (PSP credentials)', state: 'EXTERNAL_OWNED' },
        { id: 'psp-callback', category: 'push', direction: 'EXTERNAL_TO_CE', entry: 'POST /api/v1/payments/{provider}/callback', target: 'callback receipt + payment state transition', protocol: 'HTTP callback', auth: 'WeChat Pay v3 / Alipay RSA2 signature', state: 'EXTERNAL_OWNED' },
      ]
    }
    if (type === 'channel') {
      return [
        { id: 'channel-order-handoff', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'OmsAdapter.handoff (TmallAdapter)', target: 'POST /router/rest', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'channel-order-cancel', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'OmsAdapter.cancel (TmallAdapter)', target: 'POST /router/rest (taobao.trade.close)', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'channel-order-status', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'OmsAdapter.queryStatus (TmallAdapter)', target: 'GET /router/rest (taobao.trade.fullinfo.get)', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'channel-allocate', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'OmsAdapter.allocate (TmallAdapter)', target: 'POST /router/rest (taobao.wlb.order.consign)', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'channel-ship', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'OmsAdapter.ship (TmallAdapter)', target: 'POST /router/rest (taobao.logistics.online.send)', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'channel-refund-query', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'OmsAdapter.returnOrder (TmallAdapter)', target: 'POST /router/rest (taobao.refund.get)', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'channel-bqhub-contract', category: 'push', direction: 'EXTERNAL_TO_CE', entry: 'contracts/integrations/tmall-bqhub.yaml', target: 'Tmall BQ Hub order/inventory/refund sync', protocol: 'Contract skeleton', auth: 'TBD', state: 'CONTRACT_ONLY' },
      ]
    }
    if (type === 'logistics') {
      return [
        { id: 'logi-waybill-create', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'POST /api/v1/adapters/logi/{provider}/waybill', target: 'POST /api/waybill/create', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'logi-tracking-query', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'LogiAdapter.queryTracking', target: 'GET /api/waybill/query', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'logi-waybill-cancel', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'LogiAdapter.cancelWaybill', target: 'POST /api/waybill/cancel', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'logi-route-callback', category: 'push', direction: 'EXTERNAL_TO_CE', entry: 'POST /callbacks/sf/route', target: 'message_audit (IN)', protocol: 'HTTP webhook', auth: 'X-SF-Sign (verify TODO)', state: 'NOT_WIRED' },
        { id: 'logi-delivered-event', category: 'push', direction: 'EXTERNAL_TO_CE', entry: 'logistics.delivered', target: 'com.deepcommerce.logistics.delivered', protocol: 'CloudEvents / RabbitMQ', auth: 'Event contract', state: 'CONTRACT_ONLY' },
      ]
    }
    if (type === 'sap') {
      return [
        { id: 'sap-master-sales-context', category: 'local', direction: 'LOCAL', entry: 'GET /api/v1/integrations/master-data/sales-context', target: 'master_data_projections', protocol: 'Local projection', auth: 'Session scope', state: 'LOCAL' },
        { id: 'sap-master-domain', category: 'local', direction: 'LOCAL', entry: 'GET /api/v1/integrations/master-data/{domain}', target: 'master_data_projections', protocol: 'Local projection', auth: 'Session scope', state: 'LOCAL' },
        { id: 'sap-master-status', category: 'local', direction: 'LOCAL', entry: 'GET /api/v1/integrations/master-data/status', target: 'master_data_projections', protocol: 'Local projection', auth: 'Session scope', state: 'LOCAL' },
        { id: 'sap-po-create', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'SapPoAdapter.createPo', target: 'POST /api/po/create', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'sap-po-query', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'SapPoAdapter.queryPo', target: 'GET /api/po/query', protocol: 'HTTP/JSON', auth: 'Adapter auth', state: capState },
        { id: 'sap-master-sync-event', category: 'push', direction: 'EXTERNAL_TO_CE', entry: 'store.updated', target: 'com.deepcommerce.store.updated', protocol: 'CloudEvents / RabbitMQ', auth: 'Event contract', state: 'CONTRACT_ONLY' },
      ]
    }
    if (type === 'crm') {
      const state = operable ? 'LEGACY_COMPAT' : 'INACTIVE'
      return [
        { id: 'crm-contact-sync', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'POST /admin/api/v1/crm/{vendor}/sync-contact', target: 'POST /rest/contacts/{customerId}', protocol: 'HTTP/JSON', auth: 'ic:adapter:config', state },
        { id: 'crm-tags-add', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'POST /admin/api/v1/crm/{vendor}/contacts/{customerId}/tags', target: 'POST /rest/contacts/{customerId}/tags', protocol: 'HTTP/JSON', auth: 'ic:adapter:config', state },
        { id: 'crm-tags-query', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'GET /admin/api/v1/crm/{vendor}/contacts/{customerId}/tags', target: 'GET /rest/contacts/{customerId}/tags', protocol: 'HTTP/JSON', auth: 'ic:adapter:view', state },
        { id: 'crm-campaign-send', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'POST /admin/api/v1/crm/{vendor}/campaigns/{campaignId}/send', target: 'POST /rest/campaigns/{campaignId}/send', protocol: 'HTTP/JSON', auth: 'ic:adapter:config', state },
        { id: 'crm-track-event', category: 'active', direction: 'CE_TO_EXTERNAL', entry: 'POST /admin/api/v1/crm/{vendor}/track-event', target: 'POST /rest/events', protocol: 'HTTP/JSON', auth: 'ic:adapter:config', state },
        { id: 'crm-webhook', category: 'push', direction: 'EXTERNAL_TO_CE', entry: 'POST /admin/api/v1/crm/webhook/{vendor}', target: 'crm_sync_records (CRM_TO_CE)', protocol: 'HTTP webhook', auth: 'ic:adapter:config (no signature verification)', state },
        { id: 'crm-sync-records', category: 'local', direction: 'LOCAL', entry: 'GET /admin/api/v1/crm/{vendor}/sync-records', target: 'crm_sync_records', protocol: 'Local projection', auth: 'ic:adapter:view', state: 'LOCAL' },
      ]
    }
    return []
  }
  await page.route(/\/api\/v1\/integrations\/landscape$/, async (route) => {
    const isGroup = route.request().headers()['x-ce-tenant-id'] === 'group'
    await fulfill(route, isGroup
      ? allIntegrations.map((row) => ({
          ...buildIntegrationRow(row),
          bound: false,
          switchable: false,
          scopeRestricted: true,
          readOnly: true,
          readOnlyReason: 'Group workspace is read-only; switch to a Maison workspace to change OMS binding or query availability',
          ...(row.type === 'oms'
            ? {
                authorized: false,
                authorizationSource: 'GROUP_READ_ONLY',
                authorizationApplicable: false,
                healthGate: 'NOT_APPLICABLE',
                requiresHealthAck: false,
              }
            : {}),
        }))
      : allIntegrations.map(buildIntegrationRow))
  })
  const handleEffective = async (route: Route, type: string) => {
    const isGroup = route.request().headers()['x-ce-tenant-id'] === 'group'
    const flags = {
      simulatorAllowed: true, healthProbeEnabled: true, configApplyEnabled: true, lifecycleEnabled: true,
      callbackVerifyEnabled: true, callbackSecretConfigured: true, callbackTenantEnforce: true,
    }
    const spoke = {
      mode: 'simulated', failClosed: false, endpointConfigured: true, credentialConfigured: true, transportWired: false,
    }
    if (isGroup) {
      await fulfill(route, {
        type, tenantId: 'group', maisonId: 'group', groupReadOnly: true, bound: false, connector: null,
        highlightedConnectorIds: [], bindingUpdatedAt: null, lastSwitch: null, flags, spoke, interfaces: [],
        counts: { total: 0, active: 0, passthrough: 0, push: 0, local: 0 },
      })
      return
    }
    if (type === 'oms') {
      const bound = allIntegrations.find((row) => row.connectorId === mockBoundOmsId) || allIntegrations[0]
      const connector = { ...buildIntegrationRow(bound), bound: true, switchable: false }
      const interfaces = mockOmsInterfaces(connector)
      await fulfill(route, {
        type: 'oms', tenantId: 'maison-a', maisonId: 'maison-a', groupReadOnly: false, bound: true, connector,
        highlightedConnectorIds: [bound.connectorId],
        bindingUpdatedAt: '2026-12-19T10:00:00', lastSwitch: mockLastSwitch, flags, spoke,
        interfaces, counts: countInterfaces(interfaces),
      })
      return
    }
    const rows = allIntegrations
      .filter((row) => row.type === type)
      .map((row) => buildIntegrationRow(row))
    const highlighted = rows
      .filter((row) => row.enabled !== false && row.retired !== true
        && String(row.status || '').toLowerCase() !== 'disabled'
        && String(row.storedStatus || '').toLowerCase() !== 'disabled')
      .map((row) => String(row.connectorId))
    const interfaces = mockTypeInterfaces(type, highlighted.length > 0)
    await fulfill(route, {
      type, tenantId: 'maison-a', maisonId: 'maison-a', groupReadOnly: false, bound: false, connector: null,
      highlightedConnectorIds: highlighted, bindingUpdatedAt: null, lastSwitch: null, flags, spoke,
      interfaces, counts: countInterfaces(interfaces),
    })
  }
  await page.route(/\/api\/v1\/integrations\/oms\/effective$/, async (route) => {
    await handleEffective(route, 'oms')
  })
  await page.route(/\/api\/v1\/integrations\/adapters\/([^/]+)\/effective$/, async (route) => {
    const type = decodeURIComponent(route.request().url().split('/adapters/')[1].split('/effective')[0])
    await handleEffective(route, type)
  })
  await page.route(/\/api\/v1\/integrations\/adapter-interfaces\/catalog$/, async (route) => {
    const oms = mockOmsInterfaces({ provider: 'BAISON', simulated: true, enabled: true, retired: false })
      .map((item) => ({ ...item, adapterType: 'oms' }))
    const rest = ['payment', 'channel', 'logistics', 'sap', 'crm'].flatMap((type) =>
      mockTypeInterfaces(type, true).map((item) => ({ ...item, adapterType: type })))
    await fulfill(route, [...oms, ...rest])
  })
  await page.route(/\/admin\/api\/v1\/event-schemas$/, async (route) => {
    await fulfill(route, [
      { name: 'oms.handoff.accepted', ceType: 'com.deepcommerce.oms.handoff.accepted', status: 'frozen-v0.1', description: 'OMS handoff accepted', example: '{"orderId":"ord-001"}' },
      { name: 'oms.allocated', ceType: 'com.deepcommerce.oms.allocated', status: 'frozen-v0.1', description: 'OMS allocated', example: '{"orderId":"ord-001"}' },
      { name: 'oms.shipped', ceType: 'com.deepcommerce.oms.shipped', status: 'skeleton', description: 'OMS shipped', example: '{"shipmentId":"SF001"}' },
      { name: 'store.updated', ceType: 'com.deepcommerce.store.updated', status: 'skeleton', description: 'Store updated', example: '{"storeId":"store-001"}' },
      { name: 'logistics.delivered', ceType: 'com.deepcommerce.logistics.delivered', status: 'frozen-v0.1', description: 'Logistics delivered', example: '{"shipmentId":"SF001"}' },
    ])
  })
  await page.route(/\/api\/v1\/integrations\/connectors\/[^/]+\/lifecycle$/, async (route) => {
    const id = decodeURIComponent(route.request().url().split('/connectors/')[1].split('/lifecycle')[0])
    const body = route.request().postDataJSON() || {}
    const enabled = body.action === 'enable'
    lifecycleEnabledState.set(id, enabled)
    await fulfill(route, { connectorId: id, enabled, retired: lifecycleRetiredState.get(id) ?? false, idempotent: false, operatedBy: 'admin', operatedAt: '2026-12-23T10:00:00Z' })
  })
  await page.route(/\/api\/v1\/integrations\/connectors\/[^/]+\/retire$/, async (route) => {
    const id = decodeURIComponent(route.request().url().split('/connectors/')[1].split('/retire')[0])
    lifecycleRetiredState.set(id, true)
    await fulfill(route, { connectorId: id, retired: true, idempotent: false })
  })
  await page.route(/\/api\/v1\/integrations\/connectors\/[^/]+\/restore$/, async (route) => {
    const id = decodeURIComponent(route.request().url().split('/connectors/')[1].split('/restore')[0])
    lifecycleRetiredState.set(id, false)
    await fulfill(route, { connectorId: id, retired: false, idempotent: false })
  })
  await page.route(/\/api\/v1\/integrations\/connectors\/lifecycle\/bulk$/, async (route) => {
    const body = route.request().postDataJSON() || {}
    const ids = Array.isArray(body.connectorIds) ? body.connectorIds : []
    const enabled = body.action === 'enable'
    for (const id of ids) lifecycleEnabledState.set(id, enabled)
    await fulfill(route, { action: body.action, total: ids.length, succeeded: ids.length, failed: 0, results: ids.map((id: string) => ({ connectorId: id, ok: true, enabled })) })
  })
  await page.route(/\/api\/v1\/integrations\/connectors\/[^/]+\/lifecycle\/history(\?.*)?$/, async (route) => {
    await fulfill(route, [
      { id: 1, connectorId: 'oms-baison', action: 'disable', success: true, message: 'maintenance window', actor: 'admin', traceId: 't-lc-1', operatedAt: '2026-12-23T09:00:00Z' },
      { id: 2, connectorId: 'oms-baison', action: 'enable', success: true, message: 'back online', actor: 'admin', traceId: 't-lc-2', operatedAt: '2026-12-23T09:30:00Z' },
    ])
  })
  await page.route(/\/api\/v1\/integrations\/oms\/switch$/, async (route) => {
    const body = route.request().postDataJSON?.() || {}
    const targetId = String(body.connectorId || 'oms-baozun')
    const fromId = mockBoundOmsId
    mockBoundOmsId = targetId
    mockLastSwitch = {
      id: 99, fromConnectorId: fromId, toConnectorId: targetId,
      reason: body.reason || 'mock switch', operatedBy: 'admin', operatedAt: '2026-12-19T10:00:00',
      traceId: 'trace-mock-switch', idempotent: false,
    }
    await fulfill(route, {
      connectorId: targetId, authorized: true, fromConnectorId: fromId,
      operatedBy: 'admin', maisonId: 'maison-a', updatedAt: '2026-12-19T10:00:00', idempotent: false,
    })
  })
  await page.route(/\/api\/v1\/integrations\/oms\/history\/page/, async (route) => {
    await fulfill(route, {
      items: [{
        id: 1, fromConnectorId: 'oms-baison', toConnectorId: 'oms-baozun',
        reason: 'Planned failover', operatedBy: 'admin', operatedAt: '2026-12-19T10:00:00',
        traceId: 'trace-mock-001', idempotent: false,
      }],
      total: 1, page: 0, size: 10, hasNext: false,
    })
  })
  await page.route(/\/api\/v1\/integrations\/oms\/history\/export/, async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'text/csv',
      body: 'id,operatedAt,fromConnectorId,toConnectorId,reason,operatedBy,traceId,idempotent\n1,2026-12-19T10:00:00,oms-baison,oms-baozun,Planned failover,admin,trace-mock-001,false\n',
    })
  })
  await page.route(/\/api\/v1\/integrations\/oms\/history$/, async (route) => {
    await fulfill(route, [])
  })
  await page.route(/\/api\/v1\/integrations\/operations/, async (route) => {
    await fulfill(route, [{
      id: 1, connectorId: 'oms-baison', connectorType: 'oms', action: 'availability',
      status: 'COMPLETED', availabilityStatus: 'OUT_OF_STOCK', success: true,
      message: 'Confirmed out of stock', actor: 'admin', traceId: 'trace-mock-001',
      operatedAt: '2026-12-19T10:00:00',
    }])
  })
  await page.route(/\/api\/v1\/integrations\/health\/checks/, async (route) => {
    await fulfill(route, [])
  })
  await page.route(/\/api\/v1\/integrations\/connectors\/[^/]+\/config$/, async (route) => {
    const url = route.request().url()
    const id = decodeURIComponent(url.split('/connectors/')[1].split('/config')[0])
    const isBaozun = id.includes('baozun')
    await fulfill(route, {
      id, name: id === 'oms-baison' ? 'OMS-Baison' : id, type: 'oms', version: '2.1.0', status: 'unknown',
      owner: 'INTEGRATION', simulated: true, description: 'Synthetic OMS connector',
      instances: [{
        id: `${id}-nonprod`, environment: 'non-prod', endpoint: `sim://${id}`, authMode: 'NONE', credentialRef: null,
        provider: isBaozun ? 'BAOZUN' : 'BAISON', mappingProfile: isBaozun ? 'BAOZUN_V1' : 'BAISON_V1',
        healthPath: '/health', timeoutMs: 1500, status: 'unknown', version: '2.1.0', simulated: true,
        configSource: 'SYNTHETIC_SEED', configVersion: 'seed-v1',
      }],
    })
  })
  await page.route(/\/api\/v1\/integrations\/connectors\/config\/validate$/, async (route) => {
    const body = route.request().postDataJSON() || {}
    const connectors = Array.isArray(body.connectors) ? body.connectors : []
    const errors: string[] = []
    const changes: string[] = []
    for (const c of connectors) {
      if (!c || typeof c !== 'object') continue
      if (!c.id || !/^[a-z0-9][a-z0-9._-]{1,63}$/.test(String(c.id))) errors.push(`connector[${c.id || ''}].id must match ^[a-z0-9][a-z0-9._-]{1,63}$`)
      if (!c.name) errors.push(`connector[${c.id || ''}].name is required`)
      if (c.type === 'payment') errors.push(`adapter[${c.id || ''}].type must be one of [oms, logistics, sap, crm, channel] (Payment adapters are owned by Payment Runtime)`)
      for (const i of (c.instances || [])) {
        if (!/^(https?:\/\/|sim:\/\/)/.test(String(i.endpoint || ''))) errors.push(`adapter[${c.id}].instance[${i.id}].endpoint must be http(s):// or sim://`)
        if (i.authMode && i.authMode !== 'NONE' && !/^(env:|config:|secret:)/.test(String(i.credentialRef || ''))) errors.push(`adapter[${c.id}].instance[${i.id}].credentialRef must be a non-secret reference (env:/config:/secret:)`)
      }
      if (!errors.length) changes.push(`UPDATE adapter ${c.id}`)
    }
    await fulfill(route, errors.length
      ? { valid: false, dryRun: true, errors }
      : { valid: true, dryRun: true, connectorCount: connectors.length, instanceCount: connectors.reduce((n: number, c: any) => n + ((c.instances || []).length), 0), changes })
  })
  await page.route(/\/api\/v1\/integrations\/connectors\/config\/apply$/, async (route) => {
    const body = route.request().postDataJSON() || {}
    const connectors = Array.isArray(body.connectors) ? body.connectors : []
    await fulfill(route, {
      valid: true, dryRun: false, applied: true,
      connectorCount: connectors.length,
      instanceCount: connectors.reduce((n: number, c: any) => n + ((c.instances || []).length), 0),
      changes: connectors.map((c: any) => `UPDATE adapter ${c.id}`),
    })
  })
  await page.route(/\/api\/v1\/integrations\/master-data\/status/, async (route) => {
    await fulfill(route, {
      status: 'SYNTHETIC_ONLY', totalRecords: 8, sources: ['SYNTHETIC_SEED'],
      lastSyncedAt: '2026-12-19T09:00:00',
      domains: [{
        domain: 'product', itemCount: 2, status: 'SYNCED', sources: ['SYNTHETIC_SEED'],
        lastSyncedAt: '2026-12-19T09:00:00', synthetic: true,
      }],
    })
  })
  await page.route(/\/api\/v1\/integrations\/connectors\/probe$/, async (route) => {
    await fulfill(route, { total: 0, healthy: 0, unhealthy: 0, skipped: 0, results: [] })
  })
  await page.route(/\/api\/v1\/integrations\/connectors\/[^/]+\/probe$/, async (route) => {
    await fulfill(route, {
      connectorId: 'oms-baozun', instanceId: 'oms-baozun-nonprod', environment: 'non-prod',
      status: 'unknown', probed: false, healthSource: 'SIMULATED_UNPROBED',
      healthDetail: 'Simulated connector status has not been verified by a live health probe',
      reason: 'SIMULATED_UNPROBED', lastCheckedAt: null, latencyMs: null,
      source: 'OMS_SIMULATOR:oms-baozun', skipped: true,
    })
  })
  await page.route(/\/api\/v1\/inventory\/sellable/, async (route) => {
    const sku = new URL(route.request().url()).searchParams.get('sku') || 'RING-001'
    await fulfill(route, {
      projectionId: 1, status: 'AVAILABLE', available: true, quantity: 1, sku,
      source: 'OMS_SIMULATOR:oms-baison', mappedFrom: 'BAISON_V1', version: '2.1.0',
      expiresAt: '2026-12-19T12:05:00Z', simulated: true,
    })
  })
  await page.route(/\/api\/v1\/inventory\/availability$/, async (route) => {
    const body = route.request().postDataJSON?.() || {}
    const timeout = body.simulateResult === 'timeout'
    const outOfStock = ['out_of_stock', 'stockout'].includes(body.simulateResult)
    const available = !timeout && !outOfStock
    await fulfill(route, {
      status: timeout ? 'TIMEOUT' : outOfStock ? 'OUT_OF_STOCK' : 'AVAILABLE',
      available,
      operationStatus: timeout ? 'FAILED' : 'COMPLETED',
      operationSucceeded: !timeout,
      simulated: true,
      source: 'OMS_SIMULATOR:oms-baison',
      mappedFrom: 'BAISON_V1',
      sku: body.sku || 'RING-001',
      quantity: available ? Number(body.quantity || 1) : 0,
      connectorId: 'oms-baison',
      connectorName: 'OMS-Baison',
      version: '2.1.0',
      instanceId: 'oms-baison-nonprod',
      tenantId: 'maison-a',
      maisonId: 'maison-a',
      marketId: 'cn',
      sellingEntityId: body.sellingEntityId || 'SE-CARTIER-CN',
      nodeCode: body.nodeCode || 'DEFAULT',
      channel: body.channel || 'web',
      retryable: timeout,
      explicitReject: outOfStock,
      cacheable: available,
      inventoryPromise: false,
      allocationImplemented: false,
      projectionId: available ? 1 : null,
      message: timeout
        ? 'OMS dependency timed out; outcome unknown'
        : outOfStock
          ? 'Confirmed out of stock from OMS-Baison'
          : 'Availability returned by bound OMS',
      observedAt: '2026-12-19T12:00:00Z',
      expiresAt: '2026-12-19T12:05:00Z',
    })
  })
  await page.route(/\/api\/v1\/traces\/recent(?:\?.*)?$/, async (route) => {
    await fulfill(route, {
      events: traceEvents.map((ev: any, index: number) => ({
        ...ev,
        id: ev.id || `evt-mock-${index}`,
        traceId: ev.traceId || 'trace-mock-001',
        referenceId: ev.referenceId || 'ORD-20261219001',
        source: ev.source || 'commerce-runtime',
        timestamp: ev.timestamp || `2026-12-19T10:23:${20 + index}Z`,
      })),
    })
  })
  await page.route(/\/api\/v1\/traces\?/, async (route) => {
    const ref = new URL(route.request().url()).searchParams.get('reference') || 'ORD-123'
    await fulfill(route, {
      reference: ref,
      tenantId: 'maison-a',
      traceId: 'trace-mock-001',
      events: traceEvents,
      outcome: {
        type: 'pendingConfirmation',
        message: 'OMS timeout',
        allowedActions: ['SAVE_BASKET', 'CREATE_PENDING_CONFIRMATION', 'QUERY_ORIGINAL_REFERENCE'],
        orderNo: 'ORD-20261219001',
        quoteNo: 'QTE-MOCK-001',
        paymentNo: 'PAY-MOCK-001',
        traceId: 'trace-mock-001',
        totalAmount: 128000,
        currency: 'CNY',
        createdAt: '2026-12-19T10:23:45Z',
      },
      details: { orderNo: 'ORD-20261219001', quoteNo: 'QTE-MOCK-001', paymentNo: 'PAY-MOCK-001', sku: 'RING-001' },
    })
  })
  await page.route(/\/api\/v1\/reference\/sales-context$/, async (route) => {
    await fulfill(route, {
      seedVersion: 'projection-v1',
      source: 'INTEGRATION_PROJECTION',
      products: [{ sku: 'RING-001', productName: 'Ring', unitPrice: '128000.00', currency: 'CNY' }],
      maisons: [{
        tenantId: 'maison-a',
        maisonId: 'maison-a',
        brandId: 'cartier',
        brandName: 'Cartier Maison',
        identities: [{ customerId: 'SYN-CUST-REG-1001', displayName: 'Client A', type: 'registered', tier: 'gold', currency: 'CNY' }],
        stores: [{ id: 'STORE-SH-001', code: 'SH001', name: 'Cartier Shanghai', channel: 'retail', sellingEntityId: 'SE-CARTIER-CN', marketId: 'cn', currency: 'CNY' }],
        products: [{ sku: 'RING-001', productName: 'Ring', unitPrice: '128000.00', currency: 'CNY' }],
        sellingEntities: [{ id: 'SE-CARTIER-CN', currency: 'CNY' }],
        merchants: [{ id: 'MERCH-1', paymentMethod: 'ALIPAY' }],
      }],
      sync: { status: 'SYNCED', stale: false, itemCount: 5, sources: ['SAP', 'CRM'] },
    })
  })
  await page.route(/\/api\/v1\/reference\/options\/(customers|products|stores)(?:\?.*)?$/, async (route) => {
    const url = new URL(route.request().url())
    const match = url.pathname.match(/\/reference\/options\/(customers|products|stores)$/)
    const domain = match?.[1] || 'customers'
    const q = (url.searchParams.get('q') || '').toLowerCase()
    const channel = url.searchParams.get('channel')
    const customers = [
      { customerId: 'SYN-CUST-REG-1001', displayName: 'Client A', type: 'registered', tier: 'gold' },
      { customerId: 'SYN-CUST-VIC-1001', displayName: 'Client VIC', type: 'vic', tier: 'vic' },
    ]
    const stores = [
      { id: 'STORE-SH-001', code: 'SH001', name: 'Cartier Shanghai', channel: 'retail', sellingEntityId: 'SE-CARTIER-CN', marketId: 'cn', currency: 'CNY' },
      { id: 'STORE-WEB-001', code: 'WEB-CARTIER', name: 'Cartier Online', channel: 'web', sellingEntityId: 'SE-CARTIER-CN', marketId: 'cn', currency: 'CNY' },
    ]
    const products = [
      { sku: 'RING-001', productName: 'Ring', unitPrice: '128000.00', currency: 'CNY' },
      { sku: 'BAG-001', productName: 'Leather Bag', unitPrice: '25000.00', currency: 'CNY' },
    ]
    const source = domain === 'customers' ? customers : domain === 'stores' ? stores : products
    const filtered = source.filter((item: any) => {
      if (domain === 'stores' && channel && item.channel !== channel) return false
      if (!q) return true
      return JSON.stringify(item).toLowerCase().includes(q)
    })
    await fulfill(route, {
      domain,
      items: filtered,
      total: filtered.length,
      page: 0,
      size: 20,
      hasNext: false,
      source: 'INTEGRATION_PROJECTION',
    })
  })
  await page.route(/\/api\/v1\/payment-intents(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'GET') {
      await fulfill(route, [])
    } else {
      await fulfill(route, {})
    }
  })
  await page.route(/\/api\/v1\/payment-intents\/summary$/, async (route) => {
    await fulfill(route, { total: 0, succeeded: 0, processing: 0, unknown: 0, failed: 0, source: 'PAYMENT_RUNTIME' })
  })
  await page.route(/\/api\/v1\/payment-intents\/page(?:\?.*)?$/, async (route) => {
    await fulfill(route, { content: [], total: 0, page: 0, size: 10, hasNext: false })
  })
  await page.route(/\/api\/v1\/continuity\/pending-requests$/, async (route) => {
    await fulfill(route, [])
  })
  if (options.legacyAdminMock !== false) {
    // Legacy admin endpoints used by unrelated legacy pages: return empty data instead of 401.
    await page.route(/\/admin\/api\//, async (route) => {
      if (route.request().url().includes('/auth/login')) {
        await fulfill(route, { success: true, token: 'mock', userId: 'admin', roles: ['sys_admin'], expiresIn: 3600 })
        return
      }
      // Defer to the dedicated module-availability route (registered earlier) so module
      // gates, including moduleOverrides, are honored instead of being shadowed.
      if (route.request().url().includes('/platform/module-availability')) {
        await route.fallback()
        return
      }
      await fulfill(route, { data: [], total: 0, page: 0, size: 10, hasNext: false })
    })
  }
  await page.route(/\/admin\/api\/v1\/fapiao(?:\?.*)?$/, async (route) => {
    const url = new URL(route.request().url())
    const fapiaoNo = url.searchParams.get('fapiaoNo')
    const orderNo = url.searchParams.get('orderNo')
    if (!fapiaoNo && !orderNo) {
      await route.fulfill({
        status: 400,
        contentType: 'application/json',
        body: JSON.stringify({ code: 'INVALID_REQUEST', message: 'orderNo or fapiaoNo is required', traceId: 'test-trace' }),
      })
      return
    }
    const rows = fapiaoNo
      ? FAPIAO_RECORDS.filter((row) => row.fapiaoNo.toLowerCase() === fapiaoNo.toLowerCase())
      : FAPIAO_RECORDS.filter((row) => row.orderNo === orderNo)
    await fulfill(route, rows)
  })
  await page.route(/\/admin\/api\/v1\/health\/infrastructure$/, async (route) => {
    await fulfill(route, {
      'admin-bff-service': { status: 'UP', reason: 'ACTUATOR_UP', detail: 'Actuator reported UP', responseTimeMs: 2, latencyMs: 2, source: 'http-actuator', checkedAt: '2026-12-23T10:00:00Z' },
      'commerce-runtime': { status: 'UP', reason: 'ACTUATOR_UP', detail: 'Actuator reported UP', responseTimeMs: 3, latencyMs: 3, source: 'http-actuator', checkedAt: '2026-12-23T10:00:00Z' },
      'payment-runtime': { status: 'UP', reason: 'ACTUATOR_UP', detail: 'Actuator reported UP', responseTimeMs: 4, latencyMs: 4, source: 'http-actuator', checkedAt: '2026-12-23T10:00:00Z' },
      'integration-runtime': { status: 'UP', reason: 'ACTUATOR_UP', detail: 'Actuator reported UP', responseTimeMs: 2, latencyMs: 2, source: 'http-actuator', checkedAt: '2026-12-23T10:00:00Z' },
      'management-runtime': { status: 'DOWN', reason: 'CONNECTION_REFUSED', detail: 'Health probe failed', responseTimeMs: 800, latencyMs: 800, source: 'http-actuator', checkedAt: '2026-12-23T10:00:00Z' },
      database: { status: 'UP', reason: 'CONNECTED', detail: 'Connected', responseTimeMs: 0, latencyMs: 0, source: 'jdbc', checkedAt: '2026-12-23T10:00:00Z' },
      rabbitmq: { status: 'UP', reason: 'AMQP_OPEN', detail: 'RabbitMQ healthy', responseTimeMs: 1, latencyMs: 1, source: 'amqp', checkedAt: '2026-12-23T10:00:00Z' },
      redis: { status: 'UP', reason: 'PONG', detail: 'PONG', responseTimeMs: 0, latencyMs: 0, source: 'redis', checkedAt: '2026-12-23T10:00:00Z' },
    })
  })
  await page.route(/\/admin\/api\/v1\/monitoring\/runtime-metrics$/, async (route) => {
    await fulfill(route, {
      generatedAt: '2026-12-23T10:00:00Z',
      targets: [
        {
          service: 'admin-bff-service', available: true, partial: false, error: null, fetchedAt: '2026-12-23T10:00:00Z',
          resources: { cpuUsage: 0.08, systemCpuUsage: 0.21, heapUsedBytes: 220200960, heapMaxBytes: 1073741824, heapUsageRatio: 0.205, threadsLive: 38, uptimeSeconds: 7260, diskFreeBytes: 60000000000, diskTotalBytes: 100000000000 },
          traffic: { totalRequests: 1200, successCount: 1150, clientErrorCount: 45, serverErrorCount: 5, activeRequests: 1, avgLatencyMs: 18.4, maxLatencyMs: 412, serverErrorRate: 0.00417 },
          database: { active: 2, idle: 8, pending: 0, max: 10, timeoutCount: 0 },
          messaging: { inboxPending: 0, inboxOldestAgeSeconds: 0, outboxPending: 1, outboxOldestAgeSeconds: 12, dlqUnresolved: 0 },
          logs: { errorCount: 2, warnCount: 7 },
        },
        {
          service: 'commerce-runtime', available: true, partial: false, error: null, fetchedAt: '2026-12-23T10:00:00Z',
          resources: { cpuUsage: 0.31, systemCpuUsage: 0.55, heapUsedBytes: 536870912, heapMaxBytes: 1073741824, heapUsageRatio: 0.5, threadsLive: 64, uptimeSeconds: 86400, diskFreeBytes: 50000000000, diskTotalBytes: 100000000000 },
          traffic: { totalRequests: 1542, successCount: 1403, clientErrorCount: 139, serverErrorCount: 0, activeRequests: 2, avgLatencyMs: 2.9, maxLatencyMs: 12.6, serverErrorRate: 0 },
          database: { active: 4, idle: 6, pending: 1, max: 10, timeoutCount: 0 },
          messaging: { inboxPending: 3, inboxOldestAgeSeconds: 25, outboxPending: 2, outboxOldestAgeSeconds: 48, dlqUnresolved: 1 },
          logs: { errorCount: 4, warnCount: 11 },
        },
        {
          service: 'payment-runtime', available: false, error: 'CONNECTION_REFUSED', fetchedAt: '2026-12-23T10:00:00Z',
          resources: null, traffic: null, database: null, messaging: null, logs: null,
        },
        {
          service: 'integration-runtime', available: true, partial: false, error: null, fetchedAt: '2026-12-23T10:00:00Z',
          resources: { cpuUsage: 0.05, systemCpuUsage: 0.3, heapUsedBytes: 268435456, heapMaxBytes: 1073741824, heapUsageRatio: 0.25, threadsLive: 44, uptimeSeconds: 43200, diskFreeBytes: 70000000000, diskTotalBytes: 100000000000 },
          traffic: { totalRequests: 640, successCount: 610, clientErrorCount: 25, serverErrorCount: 5, activeRequests: 0, avgLatencyMs: 12.5, maxLatencyMs: 220, serverErrorRate: 0.0078 },
          database: { active: 1, idle: 9, pending: 0, max: 10, timeoutCount: 0 },
          messaging: { inboxPending: null, inboxOldestAgeSeconds: null, outboxPending: 0, outboxOldestAgeSeconds: 0, dlqUnresolved: 0 },
          logs: { errorCount: 0, warnCount: 3 },
        },
        {
          service: 'management-runtime', available: false, error: 'ACTUATOR_HTTP_404', fetchedAt: '2026-12-23T10:00:00Z',
          resources: null, traffic: null, database: null, messaging: null, logs: null,
        },
      ],
    })
  })
  await page.route(/\/admin\/api\/v1\/monitoring\/domain-summary$/, async (route) => {
    await fulfill(route, {
      generatedAt: '2026-12-23T10:00:00Z',
      orders: { available: true, data: { totalOrders: 12, pendingPaymentOrders: 2, highRiskOrders: 1 } },
      payments: { available: true, data: { total: 9, created: 1, processing: 2, succeeded: 5, unknown: 1, failed: 2, succeededAmount: 5000 } },
      reconciliation: { available: false, error: 'HTTP_403' },
      returns: { available: true, data: { pending: 1, refundPending: 1, refundFailed: 2, refunded: 3 } },
      pendingEvents: { available: true, data: { pending: 3, retrying: 1, failed: 2, cancelled: 0 } },
    })
  })
  await page.route(/\/admin\/api\/v1\/sagas\/definitions\?/, async (route) => {
    await fulfill(route, {
      data: [
        { sagaType: 'place-order', sagaName: 'Place Order', status: 'ACTIVE', active: true, latestVersion: 2, activeVersion: 2, description: 'Trusted quote order flow', updatedAt: '2026-12-19T10:00:00', updatedBy: 'admin', activeInstanceCount: 0 },
        { sagaType: 'payment', sagaName: 'Payment', status: 'DRAFT', active: false, latestVersion: 1, activeVersion: 1, description: 'Payment intent flow', updatedAt: '2026-12-19T11:00:00', updatedBy: 'admin' },
      ],
      total: 2, page: 0, size: 20, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/sagas\/definitions\/place-order\/impact$/, async (route) => {
    await fulfill(route, { sagaType: 'place-order', activeInstances: 0, safeToChange: true, byStatus: {} })
  })
  await page.route(/\/admin\/api\/v1\/sagas\/definitions\/place-order\/versions$/, async (route) => {
    await fulfill(route, [
      { version: 2, status: 'ACTIVE', sagaType: 'place-order', sagaName: 'Place Order', createdBy: 'admin', createdAt: '2026-12-19T10:00:00', yamlContent: 'type: place-order\nname: Place Order\ndescription: Trusted quote order flow\nsteps:\n  - id: compliance-check\n    name: compliance-check\n    type: sync\n    service: compliance-service\n    action: complianceCheck\n    compensateAction: rollbackCompliance' },
      { version: 1, status: 'SUPERSEDED', sagaType: 'place-order', sagaName: 'Place Order', createdBy: 'admin', createdAt: '2026-12-18T10:00:00', yamlContent: 'type: place-order\nname: Place Order\ndescription: Trusted quote order flow\nsteps:\n  - id: compliance-check\n    name: compliance-check\n    type: sync\n    service: compliance-service\n    action: complianceCheck\n    compensateAction: rollbackCompliance' },
    ])
  })
  await page.route(/\/admin\/api\/v1\/sagas\/definitions\/place-order$/, async (route) => {
    if (route.request().method() === 'GET') {
      await fulfill(route, { sagaType: 'place-order', sagaName: 'Place Order', status: 'ACTIVE', active: true, latestVersion: 2, activeVersion: 2, description: 'Trusted quote order flow', updatedBy: 'admin', updatedAt: '2026-12-19T10:00:00', yamlContent: 'type: place-order\nname: Place Order\ndescription: Trusted quote order flow\nsteps:\n  - id: compliance-check\n    name: compliance-check\n    type: sync\n    service: compliance-service\n    action: complianceCheck\n    compensateAction: rollbackCompliance' })
    } else {
      await fulfill(route, { sagaType: 'place-order', status: 'DRAFT', version: 3 })
    }
  })
  await page.route(/\/admin\/api\/v1\/services\/summary$/, async (route) => {
    await fulfill(route, {
      total: 2, registryTotal: 2, archived: 0, up: 1, down: 1, degraded: 0, unknown: 0, deployed: 2, notDeployed: 0, notMonitored: 0,
      embedded: 0, retired: 0, unregisteredWorkloads: 0, readyReplicas: 1, desiredReplicas: 2,
      healthSnapshotAvailable: true, discoverySource: 'kubernetes', discoveryAvailable: true,
      discoveryReason: null, namespace: 'commerce-engine-dev', generatedAt: '2026-12-22T10:00:00Z',
    })
  })
  await page.route(/\/admin\/api\/v1\/services\/drift$/, async (route) => {
    await fulfill(route, {
      discoverySource: 'kubernetes', discoveryAvailable: true, discoveryReason: null,
      namespace: 'commerce-engine-dev', checkedAt: '2026-12-22T10:00:00Z', source: 'kubernetes:commerce-engine-dev',
      driftApplicable: true, matched: ['order-service', 'payment-service'], missingInKubernetes: [],
      unregisteredWorkloads: [], embeddedCount: 0, retiredCount: 0, driftDetected: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/services\/meta\/list$/, async (route) => {
    await fulfill(route, [
      { name: 'order', displayName: 'Order Service', category: 'core', ownerTeam: 'order-domain', version: '0.1.0' },
      { name: 'payment', displayName: 'Payment Service', category: 'core', ownerTeam: 'payment-domain', version: '0.1.0' },
      { name: 'compliance-service', displayName: 'Compliance Service', category: 'core', ownerTeam: 'compliance-domain', version: '0.1.0' },
    ])
  })
  const MOCK_REGISTRY_YAML = 'services:\n  - {name: order, displayName: Order Service, category: core}\ndependencies:\n  - {type: sync-query, caller: bff-web, callee: order, interface: GET /orders}\n'
  let mockProposals: any[] = [
    { id: 10, status: 'PENDING_APPROVAL', reason: 'Add health endpoint dependency', yaml: MOCK_REGISTRY_YAML + '  # proposed\n', createdBy: 'alice', createdAt: '2026-12-22T08:00:00Z', contentHash: 'abc', baseHash: 'def' },
  ]
  await page.route(/\/admin\/api\/v1\/services\/dependencies$/, async (route) => {
    if (route.request().method() === 'GET') {
      await fulfill(route, { yaml: MOCK_REGISTRY_YAML, path: 'contracts/dependencies.yaml', contentHash: 'def', modifiedAt: Date.now() })
    } else {
      await fulfill(route, { status: 'saved' })
    }
  })
  await page.route(/\/admin\/api\/v1\/services\/dependencies\/validate$/, async (route) => {
    await fulfill(route, { valid: true, message: 'YAML is valid', errors: [] })
  })
  await page.route(/\/admin\/api\/v1\/services\/backups$/, async (route) => {
    await fulfill(route, [{ fileName: 'dependencies.yaml.backup.1700000000000', timestamp: '1700000000000', size: 2048, modifiedAt: 1700000000000 }])
  })
  await page.route(/\/admin\/api\/v1\/services\/backups\/restore-proposal$/, async (route) => {
    await fulfill(route, { id: 12, status: 'PENDING_APPROVAL' })
  })
  await page.route(/\/admin\/api\/v1\/services\/dependencies\/proposals$/, async (route) => {
    if (route.request().method() === 'GET') {
      await fulfill(route, mockProposals)
      return
    }
    const body = route.request().postDataJSON?.() || {}
    const created = { id: 11, status: 'PENDING_APPROVAL', reason: body.reason || '', yaml: body.yaml || '', createdBy: 'sys_admin', createdAt: '2026-12-22T10:00:00Z', contentHash: 'new', baseHash: 'def' }
    mockProposals = [created, ...mockProposals]
    await fulfill(route, created)
  })
  await page.route(/\/admin\/api\/v1\/services\/dependencies\/proposals\/(\d+)\/(approve|reject|publish|discard)$/, async (route) => {
    const url = route.request().url()
    const id = Number(url.match(/proposals\/(\d+)\//)?.[1] || 0)
    const action = url.match(/\/(approve|reject|publish|discard)$/)?.[1] || 'approve'
    const status = action === 'approve' ? 'APPROVED' : action === 'reject' ? 'REJECTED' : action === 'publish' ? 'PUBLISHED' : 'DISCARDED'
    mockProposals = mockProposals.map((p) => p.id === id ? { ...p, status, reviewedBy: 'sys_admin', reviewedAt: '2026-12-22T10:05:00Z' } : p)
    await fulfill(route, mockProposals.find((p) => p.id === id) || { id, status })
  })
  const mockKubernetesWorkload = (name: string, desired = 1, ready = 1) => ({
    serviceName: name, deploymentName: name, namespace: 'commerce-engine-dev',
    desiredReplicas: desired, readyReplicas: ready, availableReplicas: ready, updatedReplicas: desired,
    image: `deepcommerce/${name}:0.1.0`, version: '0.1.0', clusterIP: '10.0.0.10', servicePorts: [8080],
    endpointReady: ready, endpointServing: ready, endpointTotal: desired, deploymentAvailable: ready > 0,
    conditions: ready > 0 ? ['Available=True(MinimumReplicasAvailable)'] : ['Available=False(MinimumReplicasUnavailable)'],
    labels: { app: name },
  })
  await page.route(/\/admin\/api\/v1\/services\/(order-service|payment-service)$/, async (route) => {
    const name = route.request().url().split('/').pop() || 'order-service'
    const isOrder = name === 'order-service'
    await fulfill(route, {
      serviceName: name, canonicalName: name, displayName: isOrder ? 'Order Service' : 'Payment Service',
      category: 'core', ownerTeam: isOrder ? 'order-domain' : 'payment-domain', version: '0.1.0',
      description: isOrder ? 'Order lifecycle' : 'Payment processing', lifecycle: 'active',
      deploymentStatus: isOrder ? 'DEPLOYED' : 'DEGRADED', discoverySource: 'kubernetes', discoveryAvailable: true,
      namespace: 'commerce-engine-dev', k8sService: name, readyReplicas: isOrder ? 1 : 0, desiredReplicas: 1,
      kubernetes: mockKubernetesWorkload(name, 1, isOrder ? 1 : 0),
      health: isOrder
        ? { status: 'UP', responseTimeMs: 42, source: 'kubernetes', reason: 'READY', checkedAt: '2026-12-22T10:00:00Z' }
        : { status: 'DEGRADED', responseTimeMs: null, source: 'kubernetes', reason: 'PARTIAL_READY_REPLICAS', checkedAt: '2026-12-22T10:00:00Z' },
      incomingDependencies: 1, outgoingDependencies: 0, dependencies: [], calls: [], interfaces: [], events: [], callTypes: [],
      meta: { name, displayName: isOrder ? 'Order Service' : 'Payment Service', lifecycle: 'active', k8sService: name },
    })
  })
  await page.route(/\/admin\/api\/v1\/services(?:\?.*)?$/, async (route) => {
    await fulfill(route, {
      data: [
        { name: 'order-service', displayName: 'Order Service', category: 'core', ownerTeam: 'order-domain', version: '0.1.0', description: 'Order lifecycle', lifecycle: 'active', deploymentStatus: 'DEPLOYED', discoverySource: 'kubernetes', namespace: 'commerce-engine-dev', readyReplicas: 1, desiredReplicas: 1, kubernetes: mockKubernetesWorkload('order-service', 1, 1), health: { status: 'UP', responseTimeMs: 42, source: 'kubernetes', reason: 'READY', checkedAt: '2026-12-22T10:00:00Z' } },
        { name: 'payment-service', displayName: 'Payment Service', category: 'core', ownerTeam: 'payment-domain', version: '0.1.0', description: 'Payment processing', lifecycle: 'active', deploymentStatus: 'DEGRADED', discoverySource: 'kubernetes', namespace: 'commerce-engine-dev', readyReplicas: 0, desiredReplicas: 1, kubernetes: mockKubernetesWorkload('payment-service', 1, 0), health: { status: 'DOWN', responseTimeMs: null, source: 'kubernetes', reason: 'NO_READY_REPLICAS', checkedAt: '2026-12-22T10:00:00Z' } },
      ],
      total: 2, page: 0, size: 20, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/services\/dependencies\/list(?:\?.*)?$/, async (route) => {
    await fulfill(route, {
      data: [
        { caller: 'bff-web', callerDisplayName: 'Web BFF', callee: 'order', calleeDisplayName: 'Order Service', type: 'sync-query', interface: 'GET /orders', timeout: '300ms' },
      ],
      total: 1, page: 0, size: 20, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/compliance-rules(?:\?.*)?$/, async (route) => {
    await fulfill(route, {
      data: [
        { id: 1, ruleType: 'AGE', name: 'AgeCheck', conditionExpr: 'age >= 18', action: 'BLOCK', active: true, grayScale: false, createdAt: '2026-12-18T10:00:00Z', updatedAt: '2026-12-20T10:00:00Z' },
      ],
      total: 1, page: 0, size: 20, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/referentials\/categories$/, async (route) => {
    await fulfill(route, ['COUNTRY', 'CURRENCY'])
  })
  await page.route(/\/admin\/api\/v1\/referentials(?:\?.*)?$/, async (route) => {
    await fulfill(route, {
      data: [{ id: 1, category: 'COUNTRY', code: 'CN', value: 'China', locale: 'en', sortOrder: 1, active: true, createdAt: '2026-12-18T10:00:00Z', updatedAt: '2026-12-20T10:00:00Z' }],
      total: 1, page: 0, size: 20, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/approvals\/summary$/, async (route) => {
    await fulfill(route, { PENDING: 1, OPS_REVIEW: 1, FIN_REVIEW: 0, APPROVED: 2, REJECTED: 0, total: 4, pendingTotal: 2 })
  })
  await page.route(/\/admin\/api\/v1\/approvals\/export$/, async (route) => {
    await fulfill(route, { filename: 'approvals.csv', contentType: 'text/csv', total: 1, csv: 'approvalNo,status\nAP-1,PENDING\n' })
  })
  await page.route(/\/admin\/api\/v1\/approvals(?:\?.*)?$/, async (route) => {
    await fulfill(route, {
      data: [
        { id: 1, approvalNo: 'AP-1001', type: 'ORDER_INTERCEPT', targetType: 'ORDER', targetNo: 'ORD-1001', requester: 'alice', approver: '', status: 'OPS_REVIEW', requestedAt: '2026-12-21T09:00:00', comment: '' },
        { id: 2, approvalNo: 'AP-1002', type: 'CONFIG_CHANGE', targetType: 'CONFIG', targetNo: 'payment.allowed_methods', requester: 'sys_admin', approver: '', status: 'FIN_REVIEW', requestedAt: '2026-12-21T10:00:00', comment: '' },
      ],
      total: 2, page: 0, size: 10, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/audit-logs\/export$/, async (route) => {
    await fulfill(route, { filename: 'audit-logs.csv', contentType: 'text/csv', total: 1, csv: 'id,action\n1,UPDATE\n' })
  })
  await page.route(/\/admin\/api\/v1\/audit-logs(?:\?.*)?$/, async (route) => {
    await fulfill(route, {
      data: [
        { id: 1, createdAt: '2026-12-21T10:00:00', operator: 'admin', operatorId: 'admin', action: 'UPDATE', entityType: 'SERVICE_REGISTRY', entityId: 'registry', result: 'SUCCESS', traceId: 'trace-mock-001', requestPath: '/admin/api/v1/services/dependencies/proposals/1/publish', ipAddress: '127.0.0.1', userAgent: 'Mozilla/5.0', tenantId: 'group', workspaceId: 'group-richemont' },
      ],
      total: 1, page: 0, size: 20, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/roles(?:\?.*)?$/, async (route) => {
    await fulfill(route, {
      data: [
        { id: 1, roleCode: 'sys_admin', roleName: 'System Admin', description: 'Canonical role defined in platform Role.java (read-only)', permissions: ['*'] },
        { id: 2, roleCode: 'ops_lead', roleName: 'OC Team Lead', description: 'Canonical role defined in platform Role.java (read-only)', permissions: ['oc:order:view', 'oc:order:handle', 'oc:payment:refund', 'sc:approval:view', 'sc:approval:handle', 'dc:dashboard:view'] },
        { id: 3, roleCode: 'integrator', roleName: 'Integrator', description: 'Canonical role defined in platform Role.java (read-only)', permissions: ['sc:config:view', 'sc:config:edit', 'sc:saga:view', 'sc:saga:edit', 'ic:adapter:view'] },
        { id: 4, roleCode: 'auditor', roleName: 'Auditor', description: 'Canonical role defined in platform Role.java (read-only)', permissions: ['sc:config:view', 'sc:saga:view', 'sc:audit:view', 'sc:audit:export', 'sc:approval:view'] },
      ],
      total: 4, page: 0, size: 200, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/permissions(?:\?.*)?$/, async (route) => {
    await fulfill(route, {
      data: [
        { id: 1, permCode: 'oc:order:view', permName: 'View orders', module: 'oc', risk: 'LOW', stepUpRequired: false },
        { id: 2, permCode: 'sc:approval:view', permName: 'View approvals', module: 'sc', risk: 'LOW', stepUpRequired: false },
        { id: 3, permCode: 'sc:config:view', permName: 'View config', module: 'sc', risk: 'LOW', stepUpRequired: false },
        { id: 4, permCode: 'sc:saga:view', permName: 'View saga definitions', module: 'sc', risk: 'LOW', stepUpRequired: false },
        { id: 5, permCode: 'sc:audit:view', permName: 'View audit', module: 'sc', risk: 'LOW', stepUpRequired: false },
        { id: 6, permCode: 'sc:audit:export', permName: 'Export audit', module: 'sc', risk: 'HIGH', stepUpRequired: true },
        { id: 7, permCode: 'oc:payment:refund', permName: 'Refund payment', module: 'oc', risk: 'HIGH', stepUpRequired: true },
      ],
      total: 7, page: 0, size: 300, hasNext: false,
    })
  })
  await page.route(/\/admin\/api\/v1\/permissions\/effective$/, async (route) => {
    await fulfill(route, {
      userId: 'admin', username: 'admin', roles: ['sys_admin'],
      effectivePermissions: ['oc:order:view', 'oc:payment:refund', 'ic:adapter:view', 'sc:config:view', 'sc:config:edit', 'sc:role:view', 'sc:audit:export'],
      workspaceId: 'group-richemont', workspaceType: 'group', tenantId: 'group', maisonId: null,
      storeScope: [], channelScope: [], brandScope: [], mfaAuthenticated: true,
      stepUpPermissions: [
        { permCode: 'oc:payment:refund', risk: 'HIGH', stepUpRequired: true },
        { permCode: 'sc:audit:export', risk: 'HIGH', stepUpRequired: true },
      ],
    })
  })
  await page.route(/\/admin\/api\/v1\/platform\/transformation-readiness$/, async (route) => {
    const readiness = [
      { key: 'oms', mode: 'live', enabled: true, endpointConfigured: true, credentialConfigured: true, failClosed: false },
      { key: 'crm', mode: 'simulated', enabled: true, endpointConfigured: false, credentialConfigured: false, failClosed: false },
      { key: 'ocp', mode: 'live', enabled: true, endpointConfigured: true, credentialConfigured: true, failClosed: false },
      { key: 'carrier', mode: 'live', enabled: true, endpointConfigured: true, credentialConfigured: true, failClosed: false },
      { key: 'fapiao', mode: 'disabled', enabled: false, endpointConfigured: false, credentialConfigured: false, failClosed: false },
      { key: 'marketplace2', mode: 'live', enabled: true, endpointConfigured: true, credentialConfigured: true, failClosed: false },
    ]
    const telemetry = [
      { key: 'oms', totalRequests: 5, successCount: 4, failureCount: 1, retryCount: 1, circuitOpen: false, lastStatus: 200, lastLatencyMs: 120, maxLatencyMs: 240, lastError: null, observed: true },
      { key: 'ocp', totalRequests: 3, successCount: 3, failureCount: 0, retryCount: 0, circuitOpen: false, lastStatus: 200, lastLatencyMs: 80, maxLatencyMs: 110, lastError: null, observed: true },
      { key: 'marketplace2', totalRequests: 2, successCount: 2, failureCount: 0, retryCount: 0, circuitOpen: false, lastStatus: 200, lastLatencyMs: 60, maxLatencyMs: 70, lastError: null, observed: true },
    ]
    await fulfill(route, {
      generatedAt: '2026-12-25T10:00:00Z',
      spokes: {
        available: true,
        readiness: { available: true, data: { spokes: readiness } },
        telemetry: { available: true, data: { spokes: telemetry } },
      },
      sync: {
        available: true,
        data: {
          ocpEnabled: true,
          marketplace2Enabled: true,
          schedulerEnabled: false,
          checkpoints: [
            { syncKey: 'ocp', status: 'SUCCESS', cursor: 'cursor-ocp-2', lastError: null, itemsSynced: 18, staleBefore: '2026-12-25T09:00:00Z', lastSyncedAt: '2026-12-25T09:30:00', stale: false },
            { syncKey: 'marketplace2', status: 'FAILED', cursor: 'cursor-mkt-1', lastError: 'Commerce sync HTTP 503', itemsSynced: 2, lastSyncedAt: '2026-12-24T08:00:00', stale: true },
          ],
        },
      },
      modules: { channelsExtended: true, notification: true, myaccess: true, socialLogin: false, customization: true, pspLive: true, riskLive: true, identityRevocation: true, internalSignedServiceAuth: true },
      notificationStatus: { available: true, data: { enabled: true, endpointConfigured: true, transportWired: true, credentialConfigured: true, readyForDelivery: true } },
      myaccessStatus: { available: true, data: { enabled: true, webhookConfigured: true, revocationEnabled: true, adminBffConfigured: true, readyForSync: true } },
      socialLoginStatus: { available: true, data: { enabled: false, provider: 'keycloak', ready: false, missing: [], secretConfigured: false } },
      events: {
        runtimes: [
          { service: 'commerce-runtime', available: true, messaging: { outboxPending: 2, inboxPending: 0, dlqUnresolved: 0 } },
          { service: 'payment-runtime', available: true, messaging: { outboxPending: 0, inboxPending: 1, dlqUnresolved: 0 } },
          { service: 'integration-runtime', available: false, error: 'TIMEOUT', messaging: null },
        ],
        pendingEvents: { pending: 2, retrying: 1, failed: 1 },
      },
      permissions: {
        highRiskPermissions: ['oc:payment:refund', 'ic:adapter:config', 'sc:audit:export', 'sc:role:edit'],
        stepUpPolicy: 'MFA required (acr=mfa / amr contains mfa/otp) for HIGH-risk permissions',
      },
    })
  })
  await page.route(/\/admin\/api\/v1\/sagas\/definitions\/[^/]+\/discard$/, async (route) => {
    await fulfill(route, { discarded: true, status: 'ARCHIVED' })
  })

  // ---- Final gap-closure admin UI endpoints (defaults; tests may override) ----
  await page.route(/\/admin\/api\/v1\/auth\/oidc\/status$/, async (route) => {
    await fulfill(route, { enabled: false, ready: false, missing: ['authorization-endpoint'], pkce: 'S256', refreshRotation: true })
  })
  await page.route(/\/admin\/api\/v1\/orders\/risk-review\/sla$/, async (route) => {
    await fulfill(route, { slaHours: 24, total: 1, breached: 0, items: [{ orderNo: 'ORD-1001', slaHours: 24, slaBreached: false, slaDeadline: '2026-12-26T10:00:00' }], checkedAt: '2026-12-25T10:00:00' })
  })
  await page.route(/\/admin\/api\/v1\/audit-logs\/integrity\/verify$/, async (route) => {
    await fulfill(route, { valid: true, checked: 1, totalRows: 1, tailHash: 'a'.repeat(64), algorithm: 'SHA-256 chain' })
  })
  await page.route(/\/admin\/api\/v1\/high-risk-approvals\/anomalies$/, async (route) => {
    await fulfill(route, { total: 0, anomalies: [], enforcementEnabled: false, scannedAt: '2026-12-25T10:00:00' })
  })
  await page.route(/\/admin\/api\/v1\/high-risk-approvals\/expire$/, async (route) => {
    await fulfill(route, { expired: 0 })
  })
  await page.route(/\/admin\/api\/v1\/high-risk-approvals(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON?.() || {}
      await fulfill(route, { id: 1, requestNo: 'HRA-MOCK-1', status: 'PENDING', required: true, ...body })
      return
    }
    await fulfill(route, { data: [{ id: 1, requestNo: 'HRA-MOCK-1', actionType: 'REFUND', targetType: 'ORDER', targetId: 'ORD-1', amount: 5000, currency: 'CNY', requester: 'ops', status: 'PENDING', expiresAt: '2026-12-26T10:00:00' }], total: 1, page: 0, size: 100, hasNext: false })
  })
  await page.route(/\/admin\/api\/v1\/high-risk-approvals\/\d+\/(approve|reject)$/, async (route) => {
    const id = Number(route.request().url().match(/approvals\/(\d+)\//)?.[1] || 1)
    const status = route.request().url().includes('/approve') ? 'APPROVED' : 'REJECTED'
    await fulfill(route, { id, requestNo: 'HRA-MOCK-1', status })
  })
  await page.route(/\/admin\/api\/v1\/pdp\/evaluate$/, async (route) => {
    const body = route.request().postDataJSON?.() || {}
    await fulfill(route, { allowed: true, permission: body.permission || 'oc:order:view', risk: 'LOW', stepUpRequired: false, subject: 'sys_admin', reasons: [], fieldDecisions: (body.fields || []).map((field: string) => ({ field, allowed: true, display: 'CLEAR' })) })
  })
  await page.route(/\/admin\/api\/v1\/pdp\/delegations(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      await fulfill(route, { delegationNo: 'DEL-MOCK-1', delegatee: 'ops_lead', permissions: 'oc:order:view', scope: {}, status: 'ACTIVE' })
      return
    }
    await fulfill(route, [{ delegationNo: 'DEL-MOCK-1', delegator: 'sys_admin', delegatee: 'ops_lead', permissions: 'oc:order:view', scope: {}, status: 'ACTIVE', expiresAt: '2026-12-26T10:00:00' }])
  })
  await page.route(/\/admin\/api\/v1\/pdp\/delegations\/[^/]+\/revoke$/, async (route) => {
    await fulfill(route, { delegationNo: 'DEL-MOCK-1', status: 'REVOKED' })
  })
  await page.route(/\/admin\/api\/v1\/access-reviews(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      await fulfill(route, { campaignNo: 'ARC-MOCK-1', name: 'Mock review', status: 'OPEN', items: [{ id: 1, subject: 'sys_admin', username: 'sys_admin', roles: 'sys_admin', status: 'PENDING' }], pendingCount: 1, certifiedCount: 0, revokedCount: 0 })
      return
    }
    await fulfill(route, [{ campaignNo: 'ARC-MOCK-1', name: 'Mock review', status: 'OPEN', items: [{ id: 1, subject: 'sys_admin', username: 'sys_admin', roles: 'sys_admin', status: 'PENDING' }], pendingCount: 1, certifiedCount: 0, revokedCount: 0 }])
  })
  await page.route(/\/admin\/api\/v1\/access-reviews\/[^/]+$/, async (route) => {
    await fulfill(route, { campaignNo: 'ARC-MOCK-1', name: 'Mock review', status: 'OPEN', items: [{ id: 1, subject: 'sys_admin', username: 'sys_admin', roles: 'sys_admin', status: 'PENDING' }], pendingCount: 1, certifiedCount: 0, revokedCount: 0 })
  })
  await page.route(/\/admin\/api\/v1\/access-reviews\/items\/\d+\/(certify|revoke)$/, async (route) => {
    const id = Number(route.request().url().match(/items\/(\d+)\//)?.[1] || 1)
    await fulfill(route, { id, status: route.request().url().includes('/certify') ? 'CERTIFIED' : 'REVOKED' })
  })
  await page.route(/\/admin\/api\/v1\/auth\/sessions(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') { await fulfill(route, { revoked: true }); return }
    await fulfill(route, { subject: 'sys_admin', username: 'sys_admin', sessions: [{ jti: 'jti-mock-1', subject: 'sys_admin', username: 'sys_admin', expiresAt: '2026-12-26T10:00:00' }], total: 1 })
  })
  await page.route(/\/admin\/api\/v1\/auth\/sessions\/[^/]+\/revoke$/, async (route) => {
    await fulfill(route, { jti: 'jti-mock-1', revoked: true, sessionRevoked: true, refreshTokensRevoked: 1 })
  })
  await page.route(/\/api\/v1\/identity\/myaccess\/status$/, async (route) => {
    await fulfill(route, { enabled: true, readyForSync: true, revocationEnabled: true })
  })
  await page.route(/\/api\/v1\/identity\/myaccess\/reconcile$/, async (route) => {
    await fulfill(route, { reconciled: true, fixedMissing: 0, fixedDrift: 0, rejectedInvalid: 0, disabled: 0 })
  })
  await page.route(/\/api\/v1\/feature-flags(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON?.() || {}
      await fulfill(route, { id: 1, version: 1, outcome: 'UPDATED', ...body })
      return
    }
    await fulfill(route, [{ id: 1, tenantId: 'maison-a', maisonId: 'maison-a', channel: 'web', flagKey: 'CE_ORDER_ORCHESTRATION_ENABLED', enabled: false, killSwitch: false, rolloutPercentage: 0, whitelist: [], version: 1, updatedAt: '2026-12-25T10:00:00' }])
  })
  await page.route(/\/api\/v1\/feature-flags\/evaluate(?:\?.*)?$/, async (route) => {
    await fulfill(route, { flagKey: 'CE_ORDER_ORCHESTRATION_ENABLED', enabled: false, killSwitch: false, source: 'DEFAULT_OFF', matchedOverride: 'DEFAULT_OFF', version: null, reason: 'No override for scope; default OFF' })
  })
  await page.route(/\/api\/v1\/feature-flags\/history(?:\?.*)?$/, async (route) => {
    await fulfill(route, [{ id: 1, flagKey: 'CE_ORDER_ORCHESTRATION_ENABLED', channel: 'web', versionNo: 1, action: 'UPSERT', actor: 'sys_admin', snapshot: { enabled: false, killSwitch: false, rolloutPercentage: 0 }, createdAt: '2026-12-25T10:00:00' }])
  })
  await page.route(/\/api\/v1\/feature-flags\/rollback$/, async (route) => {
    await fulfill(route, { id: 1, flagKey: 'CE_ORDER_ORCHESTRATION_ENABLED', version: 2, rolledBackToVersion: 1 })
  })
  await page.route(/\/api\/v1\/feature-flags\/drift$/, async (route) => {
    await fulfill(route, { drifted: false, checked: 1, checks: [{ flag: 'CE_ORDER_ORCHESTRATION_ENABLED', status: 'OK', detail: 'Runtime config defaults false' }], checkedAt: '2026-12-25T10:00:00' })
  })
  await page.route(/\/api\/v1\/notifications\/templates(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON?.() || {}
      await fulfill(route, { id: 1, templateCode: body.templateCode || 'ORDER_SHIPPED', channel: body.channel || 'EMAIL', locale: body.locale || 'zh-CN', versionNo: 1, status: 'DRAFT', subjectTemplate: body.subjectTemplate, contentTemplate: body.contentTemplate })
      return
    }
    await fulfill(route, [{ id: 1, templateCode: 'ORDER_SHIPPED', channel: 'EMAIL', locale: 'zh-CN', versionNo: 1, status: 'DRAFT', subjectTemplate: 'Mock subject', contentTemplate: 'Mock content' }])
  })
  await page.route(/\/api\/v1\/notifications\/templates\/\d+\/(approve|activate)$/, async (route) => {
    const id = Number(route.request().url().match(/templates\/(\d+)\//)?.[1] || 1)
    await fulfill(route, { id, templateCode: 'ORDER_SHIPPED', channel: 'EMAIL', locale: 'zh-CN', versionNo: 1, status: route.request().url().includes('/approve') ? 'APPROVED' : 'ACTIVE' })
  })
  await page.route(/\/admin\/api\/v1\/privacy\/status(?:\?.*)?$/, async (route) => {
    await fulfill(route, { tenantId: 'maison-a', customerId: '1', activeLegalHolds: 1, legalHolds: [{ id: 7, customerId: '1', reason: 'Litigation hold', status: 'ACTIVE', createdAt: '2026-12-25T09:00:00' }], erasures: [] })
  })
  await page.route(/\/admin\/api\/v1\/privacy\/subjects(?:\?.*)?$/, async (route) => {
    await fulfill(route, { id: 2, customerNo: 'PV-MOCK-1', name: 'Mock Subject', status: 'ACTIVE', piiEncryptionActive: true })
  })
  await page.route(/\/admin\/api\/v1\/privacy\/subjects\/[^/]+\/(legal-hold|erase)$/, async (route) => {
    if (route.request().url().includes('/legal-hold')) {
      await fulfill(route, { id: 8, customerId: '1', reason: 'Litigation hold', status: 'ACTIVE' })
    } else {
      await fulfill(route, { erasureNo: 'ERA-MOCK-1', customerId: '1', status: 'EXECUTED', anonymized: true })
    }
  })
  await page.route(/\/admin\/api\/v1\/privacy\/legal-holds\/\d+\/release$/, async (route) => {
    await fulfill(route, { id: 7, status: 'RELEASED' })
  })
  await page.route(/\/api\/v1\/consent\/records(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON?.() || {}
      await fulfill(route, { id: 1, subject: body.subject || '1', channel: body.channel || 'EMAIL', recipient: body.recipient || 'user@example.invalid', purpose: body.purpose || 'NOTIFICATION', status: body.status || 'GRANTED', outcome: 'UPDATED' })
      return
    }
    await fulfill(route, [{ id: 1, subject: '1', channel: 'EMAIL', recipient: 'user@example.invalid', purpose: 'NOTIFICATION', status: 'WITHDRAWN', updatedAt: '2026-12-25T10:00:00' }])
  })
  await page.route(/\/api\/v1\/consent\/withdraw$/, async (route) => {
    const body = route.request().postDataJSON?.() || {}
    await fulfill(route, { id: 1, subject: body.subject || '1', status: 'WITHDRAWN', outcome: 'UPDATED' })
  })
  await page.route(/\/api\/v1\/consent\/propagation(?:\?.*)?$/, async (route) => {
    await fulfill(route, [{ id: 1, subject: '1', target: 'NOTIFICATION', consentStatus: 'WITHDRAWN', outcome: 'ENFORCED_BLOCK', detail: 'Blocked', createdAt: '2026-12-25T10:00:00' }])
  })
  await page.route(/\/api\/v1\/identity\/ciam\/sessions(?:\?.*)?$/, async (route) => {
    await fulfill(route, [{ sessionId: 'CSES-MOCK-1', customerId: '1', channel: 'WEB', status: 'ACTIVE', expiresAt: '2026-12-26T10:00:00' }])
  })
  await page.route(/\/api\/v1\/identity\/ciam\/sessions\/[^/]+\/revoke$/, async (route) => {
    await fulfill(route, { sessionId: 'CSES-MOCK-1', status: 'REVOKED' })
  })
  await page.route(/\/api\/v1\/identity\/ciam\/customers\/[^/]+\/delete$/, async (route) => {
    await fulfill(route, { customerId: '1', deleted: true, sessionsRevoked: 1 })
  })
  await page.route(/\/api\/v1\/identity\/access\/clients(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON?.() || {}
      await fulfill(route, { clientId: body.clientId || 'CHC-MOCK-1', channel: body.channel || 'WEB', scopes: body.scopes || 'order:read', status: 'ACTIVE', readOnly: false, clientSecret: 'ccs_mock_secret_shown_once', secretShownOnce: true })
      return
    }
    await fulfill(route, [{ clientId: 'CHC-MOCK-1', channel: 'WEB', scopes: 'order:read,order:write', storeScope: 'SH001', status: 'ACTIVE', readOnly: false }])
  })
  await page.route(/\/api\/v1\/identity\/access\/clients\/[^/]+\/revoke$/, async (route) => {
    await fulfill(route, { clientId: 'CHC-MOCK-1', status: 'REVOKED' })
  })
  await page.route(/\/api\/v1\/identity\/access\/devices(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON?.() || {}
      await fulfill(route, { deviceId: body.deviceId || 'DEV-MOCK-1', storeCode: body.storeCode || 'SH001', channel: body.channel || 'POS', certificateFingerprint: body.certificateFingerprint || 'fp', status: 'ACTIVE' })
      return
    }
    await fulfill(route, [{ deviceId: 'DEV-MOCK-1', storeCode: 'SH001', channel: 'POS', certificateFingerprint: 'aa:bb:cc', status: 'ACTIVE' }])
  })
  await page.route(/\/api\/v1\/identity\/access\/devices\/[^/]+\/revoke$/, async (route) => {
    await fulfill(route, { deviceId: 'DEV-MOCK-1', status: 'REVOKED' })
  })
  await page.route(/\/api\/v1\/identity\/access\/partners(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON?.() || {}
      await fulfill(route, { partnerId: 'PTR-MOCK-1', name: body.name || 'Mock Partner', scopes: body.scopes || 'order:read', status: 'PENDING' })
      return
    }
    await fulfill(route, [{ partnerId: 'PTR-MOCK-1', name: 'Mock Partner', scopes: 'order:read', status: 'PENDING', updatedAt: '2026-12-25T10:00:00' }])
  })
  await page.route(/\/api\/v1\/identity\/access\/partners\/[^/]+\/(approve|suspend|offboard)$/, async (route) => {
    const action = route.request().url().match(/\/(approve|suspend|offboard)$/)?.[1]
    const status = action === 'approve' ? 'ACTIVE' : action === 'suspend' ? 'SUSPENDED' : 'OFFBOARDED'
    await fulfill(route, { partnerId: 'PTR-MOCK-1', status })
  })
  await page.route(/\/api\/v1\/integrations\/documents(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON?.() || {}
      await fulfill(route, { id: 1, documentNo: 'RDOC-MOCK-1', documentType: body.documentType || 'CERTIFICATE', orderNo: body.orderNo, title: body.title || 'Certificate', status: 'ISSUED', verifyCode: 'VC-MOCK-1', contentHash: 'c'.repeat(64) })
      return
    }
    await fulfill(route, [])
  })
  await page.route(/\/api\/v1\/integrations\/documents\/[^/]+\/(verify|void|download)$/, async (route) => {
    const action = route.request().url().match(/\/(verify|void|download)$/)?.[1]
    if (action === 'verify') await fulfill(route, { valid: true, documentNo: 'RDOC-MOCK-1', status: 'ISSUED', contentHash: 'c'.repeat(64) })
    else if (action === 'download') await fulfill(route, { documentNo: 'RDOC-MOCK-1', status: 'ISSUED', downloadAvailable: true, watermark: 'CE-mock-doc-watermark' })
    else await fulfill(route, { documentNo: 'RDOC-MOCK-1', status: 'VOIDED', voidReason: 'VOIDED_FROM_CONSOLE' })
  })
  await page.route(/\/api\/v1\/integrations\/fapiao\/requests(?:\?.*)?$/, async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON?.() || {}
      await fulfill(route, { requestNo: 'FPREQ-MOCK-1', orderNo: body.orderNo, title: body.title, amount: body.amount, currency: body.currency || 'CNY', status: 'ISSUED', providerFapiaoNo: 'FP-MOCK-1' })
      return
    }
    await fulfill(route, [])
  })
  await page.route(/\/api\/v1\/integrations\/fapiao\/requests\/[^/]+\/(retry|red-flush|reissue|download)$/, async (route) => {
    const action = route.request().url().match(/\/(retry|red-flush|reissue|download)$/)?.[1]
    const status = action === 'red-flush' ? 'RED_FLUSHED' : action === 'reissue' ? 'REISSUED' : action === 'download' ? 'ISSUED' : 'ISSUED'
    await fulfill(route, { requestNo: 'FPREQ-MOCK-1', status, downloadAvailable: action === 'download', watermark: action === 'download' ? 'CE-mock-watermark' : undefined })
  })
  await page.route(/\/api\/v1\/integrations\/crm\/customers\/[^/]+\/360(?:\?.*)?$/, async (route) => {
    await fulfill(route, { customerId: 'CUST-001', crmIdentityId: 'CRM-ID-1', displayName: 'Mock CRM Customer', tier: 'VIP', phoneMasked: '138****0000', emailMasked: 'm***@example.invalid', consentStatus: 'GRANTED', sourceSystem: 'CRM', version: 'v3', syncedAt: '2026-12-25T10:00:00', stale: false, lastError: null, projectionSource: 'PROJECTION' })
  })
  await page.route(/\/api\/v1\/integrations\/crm\/customers\/[^/]+\/consent$/, async (route) => {
    const body = route.request().postDataJSON?.() || {}
    await fulfill(route, { customerId: 'CUST-001', consentStatus: body.status || 'GRANTED', purpose: body.purpose || 'NOTIFICATION', propagatedTo: 'CRM', acknowledged: true, syncedAt: '2026-12-25T10:00:00' })
  })
  await page.route(/\/api\/v1\/integrations\/carrier\/tracking-events(?:\?.*)?$/, async (route) => {
    await fulfill(route, { data: [{ id: 1, provider: 'SF', trackingNo: 'SF123', orderNo: 'ORD-1', status: 'IN_TRANSIT', anomaly: false, receivedAt: '2026-12-25T10:00:00' }], total: 1 })
  })
  await page.route(/\/api\/v1\/integrations\/carrier\/anomalies$/, async (route) => {
    await fulfill(route, { data: [{ id: 2, provider: 'SF', trackingNo: 'SF123', status: 'EXCEPTION', anomaly: true, anomalyReason: 'Carrier reported EXCEPTION', receivedAt: '2026-12-25T11:00:00' }], total: 1 })
  })
  await page.route(/\/api\/v1\/integrations\/marketplace2\/mirror(?:\?.*)?$/, async (route) => {
    await fulfill(route, { readOnly: true, data: [{ recordType: 'SETTLEMENT', externalId: 'MKT-1', orderNo: 'ORD-1', status: 'SETTLED', stale: false, syncedAt: '2026-12-25T10:00:00' }], total: 1 })
  })
  await page.route(/\/api\/v1\/integrations\/marketplace2\/mirror\/discrepancies$/, async (route) => {
    await fulfill(route, { data: [{ recordType: 'SETTLEMENT', externalId: 'MKT-1', discrepancyType: 'SETTLEMENT_AMOUNT_MISMATCH', expectedSettlementAmount: 100, actualSettlementAmount: 90 }] })
  })
  await page.route(/\/api\/v1\/integrations\/marketplace2\/mirror\/sync$/, async (route) => {
    await fulfill(route, { status: 'SUCCESS', readOnly: true, afterSalesSynced: 1, settlementsSynced: 1, skippedOlderVersions: 0, total: 2, discrepancyCount: 1 })
  })
  await page.route(/\/api\/v1\/inventory\/reservations(?:\?.*)?$/, async (route) => {
    await fulfill(route, { data: [{ id: 1, reservationNo: 'RES-MOCK-1', orderNo: 'ORD-1', sku: 'RING-001', quantity: 1, storeCode: 'SH001', status: 'RESERVED', expiresAt: '2026-12-25T12:00:00' }], total: 1 })
  })
  await page.route(/\/api\/v1\/inventory\/reservations\/(expire|reconcile|adjust)$/, async (route) => {
    const action = route.request().url().match(/\/(expire|reconcile|adjust)$/)?.[1]
    if (action === 'expire') await fulfill(route, { expired: 1 })
    else if (action === 'reconcile') await fulfill(route, { checked: 1, matched: 1, discrepancies: [] })
    else await fulfill(route, { sku: 'RING-001', delta: 2, nodeCode: 'DEFAULT', status: 'SYNCED' })
  })
  await page.route(/\/api\/v1\/customization\/options(?:\?.*)?$/, async (route) => {
    await fulfill(route, { sku: 'RING-001', source: 'OMS_SPOKE', options: [
      { code: 'engraving', label: 'Engraving', required: false, maxLength: 16, available: true, price: 200, currency: 'CNY', leadTimeDays: 3 },
      { code: 'size', label: 'Size', required: true, allowedValues: ['50', '52', '54'], available: true, price: 0, leadTimeDays: 0 },
    ] })
  })
  await page.route(/\/api\/v1\/customization\/validate$/, async (route) => {
    const body = route.request().postDataJSON?.() || {}
    await fulfill(route, { valid: true, requestNo: 'CUST-MOCK-1', contentHash: 'b'.repeat(64), attachments: [], leadTimeDays: 3, optionTotal: 200, currency: 'CNY', customization: body.customization || {}, status: 'VALIDATED' })
  })
  await page.route(/\/api\/v1\/customization\/confirm$/, async (route) => {
    await fulfill(route, { requestNo: 'CUST-MOCK-1', status: 'CONFIRMED', confirmed: true, contentHash: 'b'.repeat(64) })
  })
  await page.route(/\/api\/v1\/customization\/requests\/[^/]+\/compensate$/, async (route) => {
    await fulfill(route, { requestNo: 'CUST-MOCK-1', status: 'COMPENSATED', compensated: true })
  })
}

export async function loginAsMock(page: Page, role = 'sys_admin', workspaceId = 'maison-cartier') {
  await page.addInitScript(({ role, workspaceId }) => {
    const isMaison = !workspaceId.startsWith('group')
    const token = btoa(JSON.stringify({
      sub: role,
      roles: [role],
      iat: Date.now(),
      exp: Date.now() + 3600_000,
      tenant: isMaison ? 'maison-a' : 'group',
      maison: isMaison ? 'maison-a' : '',
      workspaceId,
    }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify([role]))
    localStorage.setItem('user_id', role)
    localStorage.setItem('current_workspace_id', workspaceId)
    localStorage.setItem('i18nextLng', 'en')
  }, { role, workspaceId })
  await page.goto('/login')
}
