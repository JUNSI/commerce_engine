import { useQuery } from '@tanstack/react-query'
import { dcApi } from '@/services/api'
export { useRuntimeMetrics, useDomainSummary } from '@/components/business/monitoring/useMonitoringQueries'

export interface HealthEntry {
  status: string
  detail?: string
  responseTimeMs?: number
  checkedAt?: string
  source?: string
  healthSource?: string
  reasonCode?: string
  category?: string
}

export type HealthResponse = Record<string, HealthEntry>

export function normalizeResponse(raw: any): { entries: HealthResponse; checkedAt?: string; source?: string; partial?: boolean } {
  if (!raw || typeof raw !== 'object') return { entries: {} }
  const container = raw.services || raw.entries || raw.data || raw
  const entries: HealthResponse = {}
  if (container && typeof container === 'object' && !Array.isArray(container)) {
    for (const [key, value] of Object.entries(container as Record<string, any>)) {
      if (value && typeof value === 'object') {
        entries[key] = {
          status: String(value.status || 'UNKNOWN'),
          detail: value.detail ?? value.message,
          responseTimeMs: value.responseTimeMs ?? value.latencyMs,
          checkedAt: value.checkedAt,
          source: value.source || value.healthSource,
          healthSource: value.healthSource,
          reasonCode: value.reasonCode || value.reason,
          category: value.category,
        }
      }
    }
  }
  return {
    entries,
    checkedAt: raw.checkedAt,
    source: raw.source || raw.healthSource,
    partial: raw.partial,
  }
}

export function categorizeService(name: string, entry?: HealthEntry): 'infra' | 'core' | 'adapter' | 'bff' {
  const cat = String(entry?.category || '').toLowerCase()
  if (['infra', 'core', 'adapter', 'bff'].includes(cat)) return cat as any
  const n = name.toLowerCase()
  if (/(^|[-_])(database|mysql|redis|rabbitmq|elasticsearch|mongodb|minio|vault|keycloak|prometheus|grafana)([-_]|$)/.test(n)) return 'infra'
  if (n.startsWith('bff-') || n === 'admin-bff-service' || n === 'auth-forwarder-service') return 'bff'
  if (n.includes('-adapter') || /^(oms|pay|logi|fapiao|addr|map|sap|rwf|swse|tmall|crm)-/.test(n)) return 'adapter'
  return 'core'
}

export function getStatusType(status: string, detail = ''): 'up' | 'down' | 'disabled' | 'unknown' {
  const upper = String(status || '').toUpperCase()
  if (upper.startsWith('UP')) return 'up'
  if (upper.startsWith('DOWN')) {
    if (detail.includes('Failed to resolve')) return 'down'
    return 'down'
  }
  if (upper.startsWith('DISABLED')) return 'disabled'
  return 'unknown'
}

export function healthTone(type: 'up' | 'down' | 'disabled' | 'unknown') {
  if (type === 'up') return 'success' as const
  if (type === 'down') return 'danger' as const
  if (type === 'disabled') return 'default' as const
  return 'warning' as const
}

export function healthLabelKey(type: 'up' | 'down' | 'disabled' | 'unknown') {
  if (type === 'up') return 'dc.healthUp'
  if (type === 'down') return 'dc.healthDown'
  if (type === 'disabled') return 'dc.healthDisabled'
  return 'dc.healthUnknown'
}

export function humanizeDetail(detail?: string): string {
  if (!detail) return '—'
  if (detail.includes('Failed to resolve')) return '—'
  return detail
}

export function formatServiceName(key: string): string {
  return key.replace(/-service$/, '').replace(/-adapter$/, '').split('-').map((w) => w.charAt(0).toUpperCase() + w.slice(1)).join(' ')
}

export function useInfrastructureHealth() {
  return useQuery({
    queryKey: ['dc', 'infrastructure'],
    queryFn: () => dcApi.infrastructure(),
    refetchInterval: 30000,
    refetchIntervalInBackground: false,
    staleTime: 10000,
    retry: 1,
  })
}
