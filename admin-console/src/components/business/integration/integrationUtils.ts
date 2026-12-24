import {
  AlertTriangle,
  Archive,
  ArrowRightLeft,
  Ban,
  CheckCircle2,
  Clock,
  CreditCard,
  Database,
  FlaskConical,
  Globe,
  HelpCircle,
  Server,
  ShieldAlert,
  Truck,
  Users,
  XCircle,
} from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import type { BadgeTone } from '@/components/ui/Badge'

type TranslateFn = (...args: any[]) => any

export interface IntegrationOperation {
  action: string
  timestamp: string
  success: boolean
  operationStatus?: string | null
  availabilityStatus?: string | null
  message?: string | null
  actor?: string | null
  traceId?: string | null
}

export interface IntegrationConnector {
  id: string
  name: string
  type: string
  status: string
  storedStatus?: string
  probed?: boolean
  healthSource?: string | null
  lastCheckedAt?: string | null
  healthDetail?: string | null
  responseTimeMs?: number | null
  probeReason?: string | null
  version: string
  simulated?: boolean
  source?: string | null
  owner?: string
  description?: string
  authorized?: boolean
  authorizationSource?: string | null
  authorizationApplicable?: boolean
  bound?: boolean
  readOnly?: boolean
  readOnlyReason?: string | null
  switchable?: boolean
  healthGate?: string | null
  requiresHealthAck?: boolean
  scopeRestricted?: boolean
  instanceId?: string | null
  environment?: string | null
  instanceConfigured?: boolean
  instanceVersion?: string | null
  provider?: string | null
  mappingProfile?: string | null
  authMode?: string | null
  credentialConfigured?: boolean
  healthPath?: string | null
  endpoint?: string | null
  timeoutMs?: number | null
  configSource?: string | null
  configVersion?: string | null
  lastOperation?: IntegrationOperation
  enabled?: boolean
  retired?: boolean
  lifecycleChangedAt?: string | null
  lifecycleChangedBy?: string | null
  retiredAt?: string | null
  retiredBy?: string | null
}

export type SourceKind = 'simulated' | 'live' | 'unverified'

export interface HealthView {
  tone: BadgeTone
  label: string
  icon: LucideIcon
  probed: boolean
  healthSource: string
  isHealthy: boolean
}

export function parseIntegration(row: any): IntegrationConnector {
  const source = row?.source != null ? String(row.source) : null
  const rawType = row?.type != null ? String(row.type) : 'unknown'
  const last = row?.lastOperation
  const lastOperation: IntegrationOperation | undefined =
    last && typeof last === 'object' && last.action != null
      ? {
          action: String(last.action),
          timestamp: last.timestamp != null ? String(last.timestamp) : '',
          success: Boolean(last.success),
          operationStatus: last.operationStatus != null ? String(last.operationStatus) : null,
          availabilityStatus: last.availabilityStatus != null ? String(last.availabilityStatus) : null,
          message: last.message != null ? String(last.message) : null,
          actor: last.actor != null ? String(last.actor) : null,
          traceId: last.traceId != null ? String(last.traceId) : null,
        }
      : undefined

  return {
    id: String(row?.connectorId || row?.id || ''),
    name: row?.name != null ? String(row.name) : String(row?.connectorId || row?.id || ''),
    type: rawType.toLowerCase(),
    status: String(row?.status || row?.storedStatus || 'unknown').toLowerCase(),
    storedStatus: row?.storedStatus != null ? String(row.storedStatus).toLowerCase() : undefined,
    probed: typeof row?.probed === 'boolean' ? row.probed : undefined,
    healthSource: row?.healthSource != null ? String(row.healthSource) : null,
    lastCheckedAt: row?.lastCheckedAt != null ? String(row.lastCheckedAt) : null,
    healthDetail: row?.healthDetail != null ? String(row.healthDetail) : null,
    responseTimeMs: typeof row?.responseTimeMs === 'number' ? row.responseTimeMs : null,
    probeReason: row?.probeReason != null ? String(row.probeReason) : null,
    version: row?.version != null ? String(row.version) : 'unknown',
    simulated: typeof row?.simulated === 'boolean' ? row.simulated : undefined,
    source,
    owner: row?.owner != null ? String(row.owner) : undefined,
    description: row?.description != null ? String(row.description) : undefined,
    authorized: typeof row?.authorized === 'boolean' ? row.authorized : undefined,
    authorizationSource: row?.authorizationSource != null ? String(row.authorizationSource) : null,
    authorizationApplicable: typeof row?.authorizationApplicable === 'boolean' ? row.authorizationApplicable : undefined,
    bound: row?.bound === true,
    readOnly: row?.readOnly === true,
    readOnlyReason: row?.readOnlyReason != null ? String(row.readOnlyReason) : null,
    switchable: typeof row?.switchable === 'boolean' ? row.switchable : undefined,
    healthGate: row?.healthGate != null ? String(row.healthGate) : null,
    requiresHealthAck: typeof row?.requiresHealthAck === 'boolean' ? row.requiresHealthAck : undefined,
    scopeRestricted: row?.scopeRestricted === true,
    enabled: typeof row?.enabled === 'boolean' ? row.enabled : undefined,
    retired: row?.retired === true,
    lifecycleChangedAt: row?.lifecycleChangedAt != null ? String(row.lifecycleChangedAt) : null,
    lifecycleChangedBy: row?.lifecycleChangedBy != null ? String(row.lifecycleChangedBy) : null,
    retiredAt: row?.retiredAt != null ? String(row.retiredAt) : null,
    retiredBy: row?.retiredBy != null ? String(row.retiredBy) : null,
    instanceId: row?.instanceId != null ? String(row.instanceId) : null,
    environment: row?.environment != null ? String(row.environment) : null,
    instanceConfigured: typeof row?.instanceConfigured === 'boolean' ? row.instanceConfigured : undefined,
    instanceVersion: row?.instanceVersion != null ? String(row.instanceVersion) : null,
    provider: row?.provider != null ? String(row.provider) : null,
    mappingProfile: row?.mappingProfile != null ? String(row.mappingProfile) : null,
    authMode: row?.authMode != null ? String(row.authMode) : null,
    credentialConfigured: typeof row?.credentialConfigured === 'boolean' ? row.credentialConfigured : undefined,
    healthPath: row?.healthPath != null ? String(row.healthPath) : null,
    endpoint: row?.endpoint != null ? String(row.endpoint) : null,
    timeoutMs: typeof row?.timeoutMs === 'number' ? row.timeoutMs : null,
    configSource: row?.configSource != null ? String(row.configSource) : null,
    configVersion: row?.configVersion != null ? String(row.configVersion) : null,
    lastOperation,
  }
}

export function isPaymentOwned(item: Pick<IntegrationConnector, 'type' | 'owner'>): boolean {
  const type = String(item.type || '').toLowerCase()
  const owner = String(item.owner || '').toUpperCase()
  return type === 'payment' || type === 'pay' || owner === 'PAYMENT'
}

export function sourceKind(item: Pick<IntegrationConnector, 'source' | 'simulated'>): SourceKind {
  const source = String(item.source || '').trim().toUpperCase()
  const simulated = item.simulated === true
  if (source.startsWith('OMS_SIMULATOR') || source.startsWith('SIMULATOR')) {
    return 'simulated'
  }
  if (source.startsWith('OMS_HTTP:') || source.startsWith('HTTP:')) {
    return simulated ? 'simulated' : 'live'
  }
  if (simulated) return 'simulated'
  if (source === 'UNKNOWN' || source.includes('UNKNOWN')) return 'unverified'
  return 'unverified'
}

export function sourceLabel(item: Pick<IntegrationConnector, 'source' | 'simulated'>, t: TranslateFn): string {
  const kind = sourceKind(item)
  if (kind === 'simulated') return t('integration.simulated')
  if (kind === 'live') return t('integration.live')
  return t('integration.sourceUnverified', { defaultValue: 'Unverified' })
}

export function sourceBadgeTone(kind: SourceKind): BadgeTone {
  if (kind === 'simulated') return 'warning'
  if (kind === 'live') return 'info'
  return 'default'
}

export function deriveHealth(item: IntegrationConnector, t: TranslateFn): HealthView {
  const status = String(item.status || '').toLowerCase()
  const stored = String(item.storedStatus || '').toLowerCase()
  const probed = item.probed === true
  const healthSource = String(item.healthSource || (item.simulated === true ? 'SIMULATED_UNPROBED' : 'UNPROBED')).toUpperCase()

  if (item.retired === true || status === 'retired') {
    return {
      tone: 'default',
      label: t('integration.retired', { defaultValue: 'Retired' }),
      icon: Archive,
      probed,
      healthSource,
      isHealthy: false,
    }
  }

  if (status === 'disabled' || stored === 'disabled' || item.enabled === false) {
    return {
      tone: 'default',
      label: t('integration.disabled'),
      icon: Ban,
      probed,
      healthSource,
      isHealthy: false,
    }
  }

  if (!probed) {
    if (
      healthSource === 'SEED' ||
      healthSource === 'SIMULATED_UNPROBED' ||
      (item.simulated === true && !item.healthSource)
    ) {
      return {
        tone: 'info',
        label: t('integration.healthSampleUnprobed', { defaultValue: 'Sample · Unprobed' }),
        icon: FlaskConical,
        probed,
        healthSource,
        isHealthy: false,
      }
    }
    return {
      tone: 'warning',
      label: t('integration.healthUnprobed', { defaultValue: 'Unprobed' }),
      icon: HelpCircle,
      probed,
      healthSource,
      isHealthy: false,
    }
  }

  if (status === 'healthy') {
    return {
      tone: 'success',
      label: t('integration.healthy'),
      icon: CheckCircle2,
      probed,
      healthSource,
      isHealthy: true,
    }
  }
  if (status === 'degraded') {
    return {
      tone: 'warning',
      label: t('integration.degraded'),
      icon: AlertTriangle,
      probed,
      healthSource,
      isHealthy: false,
    }
  }
  if (status === 'unhealthy' || status === 'down' || status === 'error') {
    return {
      tone: 'danger',
      label: t('integration.unhealthy'),
      icon: XCircle,
      probed,
      healthSource,
      isHealthy: false,
    }
  }
  return {
    tone: 'warning',
    label: t('integration.healthUnknown', { defaultValue: 'Unknown' }),
    icon: HelpCircle,
    probed,
    healthSource,
    isHealthy: false,
  }
}

export function isSwitchEligible(
  item: IntegrationConnector,
  options: { isGroup?: boolean; canSwitchPermission?: boolean } = {},
): boolean {
  if (options.isGroup) return false
  if (options.canSwitchPermission === false) return false
  if (isPaymentOwned(item)) return false
  if (item.type !== 'oms') return false
  if (item.readOnly === true) return false
  if (isRetired(item) || item.enabled === false) return false
  if (item.authorized !== true) return false
  if (item.bound === true) return false
  const status = String(item.status || '').toLowerCase()
  const stored = String(item.storedStatus || '').toLowerCase()
  if (status === 'disabled' || stored === 'disabled') return false
  if (item.scopeRestricted === true) return false
  if (item.instanceConfigured === false) return false
  if (typeof item.switchable === 'boolean') return item.switchable
  // Older landscape payloads may not include switchable/readOnly; fall back to
  // the same authorization/ownership guards rather than enabling write actions.
  return true
}

export function isRetired(item: IntegrationConnector): boolean {
  return item.retired === true || String(item.status || '').toLowerCase() === 'retired'
}

export function isLifecycleEnabled(item: IntegrationConnector): boolean {
  return item.enabled !== false && !isRetired(item)
}

export function isAuthorizationApplicable(item: IntegrationConnector): boolean {
  return item.authorizationApplicable !== false
}

export function healthGateLabel(item: IntegrationConnector, t: TranslateFn): string {
  switch (String(item.healthGate || '').toUpperCase()) {
    case 'HEALTHY':
      return t('integration.healthGateHealthy', { defaultValue: 'Live probe healthy' })
    case 'UNPROBED_ACK_REQUIRED':
      return t('integration.healthGateUnprobed', { defaultValue: 'Unprobed — explicit acknowledgement required' })
    case 'UNHEALTHY':
      return t('integration.healthGateUnhealthy', { defaultValue: 'Probe failed — switch blocked' })
    case 'DISABLED':
      return t('integration.disabled')
    case 'RETIRED':
      return t('integration.retired', { defaultValue: 'Retired' })
    case 'NO_INSTANCE':
      return t('integration.healthGateNoInstance', { defaultValue: 'No instance configured' })
    default:
      return '-'
  }
}

/** Declarative connector configuration applies to integration-owned connector types only (never Payment Runtime). */
export function isConnectorConfigurable(item: IntegrationConnector): boolean {
  const type = String(item.type || '').toLowerCase()
  if (type === 'payment' || isPaymentOwned(item) || isRetired(item)) return false
  return ['oms', 'logistics', 'sap', 'crm', 'channel'].includes(type)
}

export function isConnectorReadOnly(
  item: IntegrationConnector,
  options: { isGroup?: boolean } = {},
): boolean {
  return Boolean(
    options.isGroup ||
      item.readOnly === true ||
      isPaymentOwned(item) ||
      (options.isGroup && item.type === 'oms'),
  )
}

export function availabilityRetryable(result: any): boolean {
  if (typeof result?.retryable === 'boolean') return result.retryable
  const status = String(result?.status || '').toUpperCase()
  return status === 'TIMEOUT' || status === 'UNAVAILABLE' || status === 'UNKNOWN'
}

export interface AvailabilityPresentation {
  tone: BadgeTone
  icon: LucideIcon
  statusKey: string
  meaningKey: string
  meaningDefault: string
}

export function availabilityPresentation(statusRaw: unknown): AvailabilityPresentation {
  const status = String(statusRaw || 'UNKNOWN').toUpperCase()
  switch (status) {
    case 'AVAILABLE':
      return {
        tone: 'success',
        icon: CheckCircle2,
        statusKey: 'integration.availabilityStatus.AVAILABLE',
        meaningKey: 'integration.availabilityMeaning.available',
        meaningDefault: 'Available — returned by bound OMS (no exclusive inventory promise)',
      }
    case 'OUT_OF_STOCK':
      return {
        tone: 'default',
        icon: Ban,
        statusKey: 'integration.availabilityStatus.OUT_OF_STOCK',
        meaningKey: 'integration.availabilityMeaning.outOfStock',
        meaningDefault: 'Unavailable — explicitly rejected as out of stock',
      }
    case 'TIMEOUT':
      return {
        tone: 'warning',
        icon: Clock,
        statusKey: 'integration.availabilityStatus.TIMEOUT',
        meaningKey: 'integration.availabilityMeaning.uncertain',
        meaningDefault: 'Unknown — result uncertain; retry is allowed',
      }
    case 'UNAVAILABLE':
      return {
        tone: 'warning',
        icon: AlertTriangle,
        statusKey: 'integration.availabilityStatus.UNAVAILABLE',
        meaningKey: 'integration.availabilityMeaning.uncertain',
        meaningDefault: 'Unknown — result uncertain; retry is allowed',
      }
    case 'UNKNOWN':
      return {
        tone: 'warning',
        icon: HelpCircle,
        statusKey: 'integration.availabilityStatus.UNKNOWN',
        meaningKey: 'integration.availabilityMeaning.uncertain',
        meaningDefault: 'Unknown — result uncertain; retry is allowed',
      }
    case 'AUTH_ERROR':
      return {
        tone: 'danger',
        icon: ShieldAlert,
        statusKey: 'integration.availabilityStatus.AUTH_ERROR',
        meaningKey: 'integration.availabilityMeaning.authError',
        meaningDefault: 'Undetermined — OMS authentication/authorization failed; check credentials',
      }
    case 'CONFIG_ERROR':
      return {
        tone: 'danger',
        icon: XCircle,
        statusKey: 'integration.availabilityStatus.CONFIG_ERROR',
        meaningKey: 'integration.availabilityMeaning.configError',
        meaningDefault: 'Undetermined — OMS connector configuration is invalid; check mapping/fields',
      }
    default:
      return {
        tone: 'warning',
        icon: HelpCircle,
        statusKey: `integration.availabilityStatus.${status}`,
        meaningKey: 'integration.availabilityMeaning.unknown',
        meaningDefault: 'Unknown — result could not be determined',
      }
  }
}

export function operationActionLabel(action: string, t: TranslateFn): string {
  return t(`integration.action.${action}`, { defaultValue: action })
}

export function healthDetailLabel(item: IntegrationConnector, t: TranslateFn): string {
  const detail = item.healthDetail ? String(item.healthDetail).trim() : ''
  if (detail && /simulated|not been verified/i.test(detail)) {
    return t('integration.healthDetailSample', {
      defaultValue: 'Simulated connector status has not been verified by a live health probe.',
    })
  }
  if (detail && /no health probe recorded/i.test(detail)) {
    return t('integration.healthDetailMissing', {
      defaultValue: 'No live health probe has been recorded for this connector.',
    })
  }
  if (item.probed === true) return detail || '-'
  if (!detail) {
    const source = String(
      item.healthSource || (item.simulated === true ? 'SIMULATED_UNPROBED' : 'UNPROBED'),
    ).toUpperCase()
    return source === 'SEED' || source === 'SIMULATED_UNPROBED'
      ? t('integration.healthDetailSample', {
          defaultValue: 'Simulated connector status has not been verified by a live health probe.',
        })
      : t('integration.healthDetailMissing', {
          defaultValue: 'No live health probe has been recorded for this connector.',
        })
  }
  return detail
}

export function readOnlyReasonLabel(
  item: IntegrationConnector,
  t: TranslateFn,
  options: { isGroup?: boolean } = {},
): string {
  const reason = item.readOnlyReason ? String(item.readOnlyReason).trim() : ''
  if (isPaymentOwned(item) || /payment runtime/i.test(reason)) {
    return t('integration.paymentReadOnlyNotice')
  }
  if (options.isGroup || /group workspace is read-only/i.test(reason)) {
    return t('integration.groupReadOnlyShort', {
      defaultValue: 'Group workspace is read-only; switch to a Maison workspace to change bindings.',
    })
  }
  return reason
}

const CONNECTOR_DESCRIPTION_KEYS: Record<string, string> = {
  'oms-baison': 'integration.connectorDescriptions.omsBaison',
  'oms-baozun': 'integration.connectorDescriptions.omsBaozun',
  'sap-po': 'integration.connectorDescriptions.sapPo',
  'crm-webpower': 'integration.connectorDescriptions.crmWebpower',
  'logi-sf': 'integration.connectorDescriptions.logiSf',
  'channel-tmall': 'integration.connectorDescriptions.channelTmall',
  'payment-alipay': 'integration.connectorDescriptions.paymentAlipay',
  'payment-wechat': 'integration.connectorDescriptions.paymentWechat',
}

export function connectorDescription(item: Pick<IntegrationConnector, 'id' | 'description' | 'simulated'>, t: TranslateFn): string {
  const key = CONNECTOR_DESCRIPTION_KEYS[item.id || '']
  if (key && item.simulated) {
    return t(key, { defaultValue: item.description || '' })
  }
  return item.description || ''
}

/** Shared connector type icon so every connector list renders the same visual grammar. */
const CONNECTOR_TYPE_ICONS: Record<string, LucideIcon> = {
  oms: ArrowRightLeft,
  payment: CreditCard,
  channel: Globe,
  logistics: Truck,
  sap: Database,
  crm: Users,
}

export function connectorTypeIcon(type: string): LucideIcon {
  return CONNECTOR_TYPE_ICONS[String(type || '').toLowerCase()] || Server
}
