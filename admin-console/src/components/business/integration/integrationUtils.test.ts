import { describe, expect, it } from 'vitest'
import {
  availabilityPresentation,
  availabilityRetryable,
  deriveHealth,
  isPaymentOwned,
  isSwitchEligible,
  parseIntegration,
  sourceKind,
  type IntegrationConnector,
} from './integrationUtils'

const t = (key: string, options?: any) => options?.defaultValue ?? key

function connector(overrides: Partial<IntegrationConnector> = {}): IntegrationConnector {
  return {
    id: 'oms-baison',
    name: 'OMS-Baison',
    type: 'oms',
    status: 'unknown',
    version: '2.1.0',
    authorized: true,
    bound: false,
    ...overrides,
  }
}

describe('integrationUtils', () => {
  it('parses legacy mock rows without new health/switch metadata', () => {
    const parsed = parseIntegration({
      connectorId: 'oms-baozun',
      name: 'OMS-Baozun',
      type: 'OMS',
      status: 'healthy',
      simulated: true,
      authorized: true,
      bound: false,
    })
    expect(parsed.id).toBe('oms-baozun')
    expect(parsed.type).toBe('oms')
    expect(parsed.probed).toBeUndefined()
    expect(parsed.switchable).toBeUndefined()
    expect(parsed.readOnly).toBe(false)
  })

  it('never marks an unprobed simulated seed as green healthy', () => {
    const seed = parseIntegration({
      connectorId: 'oms-baison',
      name: 'OMS-Baison',
      type: 'oms',
      status: 'unknown',
      storedStatus: 'healthy',
      probed: false,
      healthSource: 'SEED',
      simulated: true,
    })
    const health = deriveHealth(seed, t)
    expect(health.isHealthy).toBe(false)
    expect(health.tone).toBe('info')
    expect(health.label).toBe('Sample · Unprobed')

    const legacyMock = parseIntegration({
      connectorId: 'oms-baozun',
      type: 'oms',
      status: 'healthy',
      simulated: true,
    })
    const mockHealth = deriveHealth(legacyMock, t)
    expect(mockHealth.isHealthy).toBe(false)
    expect(mockHealth.tone).not.toBe('success')
  })

  it('shows healthy only when a live probe reports healthy', () => {
    const probed = connector({ status: 'healthy', probed: true, healthSource: 'PROBE' })
    const health = deriveHealth(probed, t)
    expect(health.isHealthy).toBe(true)
    expect(health.tone).toBe('success')

    const degraded = connector({ status: 'degraded', probed: true, healthSource: 'PROBE' })
    expect(deriveHealth(degraded, t).tone).toBe('warning')
    expect(deriveHealth(degraded, t).isHealthy).toBe(false)

    const disabled = connector({ status: 'disabled' })
    expect(deriveHealth(disabled, t).tone).toBe('default')
  })

  it('uses backend source prefixes instead of only the simulated boolean', () => {
    expect(sourceKind({ source: 'OMS_SIMULATOR:oms-baison', simulated: false })).toBe('simulated')
    expect(sourceKind({ source: 'OMS_HTTP:oms-baison', simulated: false })).toBe('live')
    expect(sourceKind({ source: 'OMS_HTTP:oms-baison', simulated: true })).toBe('simulated')
    expect(sourceKind({ source: undefined, simulated: false })).toBe('unverified')
    expect(sourceKind({ source: 'UNKNOWN', simulated: false })).toBe('unverified')
  })

  it('guards OMS switch eligibility by permission, group, ownership, authorization and binding state', () => {
    expect(isSwitchEligible(connector({ switchable: true }), { canSwitchPermission: true })).toBe(true)
    expect(isSwitchEligible(connector({ switchable: true }), { canSwitchPermission: false })).toBe(false)
    expect(isSwitchEligible(connector({ switchable: true }), { isGroup: true, canSwitchPermission: true })).toBe(false)
    expect(
      isSwitchEligible(connector({ type: 'payment', owner: 'PAYMENT', switchable: true }), {
        canSwitchPermission: true,
      }),
    ).toBe(false)
    expect(isSwitchEligible(connector({ authorized: false, switchable: true }), { canSwitchPermission: true })).toBe(false)
    expect(isSwitchEligible(connector({ authorized: undefined }), { canSwitchPermission: true })).toBe(false)
    expect(isSwitchEligible(connector({ bound: true, switchable: true }), { canSwitchPermission: true })).toBe(false)
    expect(isSwitchEligible(connector({ readOnly: true, switchable: true }), { canSwitchPermission: true })).toBe(false)
    expect(isSwitchEligible(connector({ switchable: false }), { canSwitchPermission: true })).toBe(false)
    expect(isSwitchEligible(connector({ status: 'disabled' }), { canSwitchPermission: true })).toBe(false)
    expect(isPaymentOwned({ type: 'payment', owner: 'INTEGRATION' })).toBe(true)
    expect(isPaymentOwned({ type: 'oms', owner: 'PAYMENT' })).toBe(true)
  })

  it('maps all seven availability states with distinct tone/icon semantics', () => {
    expect(availabilityPresentation('AVAILABLE').tone).toBe('success')
    expect(availabilityPresentation('OUT_OF_STOCK').tone).toBe('default')
    expect(availabilityPresentation('TIMEOUT').tone).toBe('warning')
    expect(availabilityPresentation('UNAVAILABLE').tone).toBe('warning')
    expect(availabilityPresentation('UNKNOWN').tone).toBe('warning')
    expect(availabilityPresentation('AUTH_ERROR').tone).toBe('danger')
    expect(availabilityPresentation('CONFIG_ERROR').tone).toBe('danger')
    expect(availabilityPresentation('TIMEOUT').meaningKey).toBe('integration.availabilityMeaning.uncertain')
    expect(availabilityPresentation('OUT_OF_STOCK').meaningKey).toBe('integration.availabilityMeaning.outOfStock')
  })

  it('retries only when the result is retryable', () => {
    expect(availabilityRetryable({ status: 'TIMEOUT', retryable: true })).toBe(true)
    expect(availabilityRetryable({ status: 'AVAILABLE', retryable: false })).toBe(false)
    expect(availabilityRetryable({ status: 'OUT_OF_STOCK', retryable: false })).toBe(false)
    expect(availabilityRetryable({ status: 'TIMEOUT' })).toBe(true)
    expect(availabilityRetryable({ status: 'AVAILABLE' })).toBe(false)
  })
})

describe('integrationUtils hardening metadata', () => {
  it('parses provider, config, health gate and operation metadata', () => {
    const parsed = parseIntegration({
      connectorId: 'oms-x',
      type: 'oms',
      status: 'unknown',
      probed: false,
      healthSource: 'SIMULATED_UNPROBED',
      provider: 'BAOZUN',
      mappingProfile: 'BAOZUN_V1',
      authMode: 'BEARER',
      credentialConfigured: true,
      healthPath: '/healthz',
      configSource: 'DECLARATIVE_API',
      configVersion: 'v2',
      instanceConfigured: true,
      scopeRestricted: false,
      healthGate: 'UNPROBED_ACK_REQUIRED',
      requiresHealthAck: true,
      authorizationApplicable: true,
      switchable: true,
      lastOperation: {
        action: 'availability',
        timestamp: '2026-12-22T11:00:00',
        success: true,
        operationStatus: 'COMPLETED',
        availabilityStatus: 'OUT_OF_STOCK',
        message: 'Confirmed out of stock',
      },
    })
    expect(parsed.provider).toBe('BAOZUN')
    expect(parsed.mappingProfile).toBe('BAOZUN_V1')
    expect(parsed.authMode).toBe('BEARER')
    expect(parsed.credentialConfigured).toBe(true)
    expect(parsed.healthPath).toBe('/healthz')
    expect(parsed.healthGate).toBe('UNPROBED_ACK_REQUIRED')
    expect(parsed.requiresHealthAck).toBe(true)
    expect(parsed.lastOperation?.operationStatus).toBe('COMPLETED')
    expect(parsed.lastOperation?.availabilityStatus).toBe('OUT_OF_STOCK')
    const health = deriveHealth(parsed, t)
    expect(health.isHealthy).toBe(false)
    expect(health.tone).toBe('info')
  })

  it('does not offer switches for group-scoped or instance-less connectors', () => {
    expect(isSwitchEligible(connector({ switchable: true, scopeRestricted: true }), { canSwitchPermission: true })).toBe(false)
    expect(isSwitchEligible(connector({ switchable: true, instanceConfigured: false }), { canSwitchPermission: true })).toBe(false)
    expect(isSwitchEligible(connector({ switchable: true, instanceConfigured: true }), { canSwitchPermission: true })).toBe(true)
  })
})
