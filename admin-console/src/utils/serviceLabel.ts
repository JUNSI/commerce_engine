type TranslateFn = (...args: any[]) => any

const SERVICE_DOMAIN_KEYS: Array<[RegExp, string]> = [
  [/^commerce-runtime/, 'commerce'],
  [/^payment-runtime/, 'payment'],
  [/^integration-runtime/, 'integration'],
  [/^management-runtime/, 'management'],
  [/^(admin-bff-service|auth-forwarder-service|bff-)/, 'gateway'],
  [/^configuration-service/, 'configuration'],
  [/^catalog-service/, 'catalog'],
  [/^inventory-service/, 'inventory'],
  [/^mysql/, 'mysql'],
  [/^rabbitmq/, 'rabbitmq'],
  [/^redis/, 'redis'],
  [/^management$/, 'management'],
  [/^configuration$/, 'configuration'],
  [/^commerce$/, 'commerce'],
  [/^payment$/, 'payment'],
  [/^integration$/, 'integration'],
  [/^payment_runtime$/, 'payment'],
  [/^commerce_runtime$/, 'commerce'],
  [/^integration_runtime$/, 'integration'],
]

/**
 * Human-readable domain label for a raw service/runtime identifier.
 * Business-facing surfaces show the domain name; the raw identifier stays available
 * via tooltips/titles for operators who need the exact service id.
 */
export function serviceDomainLabel(raw: string | null | undefined, t: TranslateFn): string {
  const value = String(raw || '').trim()
  if (!value) return '—'
  const normalized = value.toLowerCase()
  for (const [pattern, key] of SERVICE_DOMAIN_KEYS) {
    if (pattern.test(normalized)) {
      return t(`serviceDomains.${key}`, { defaultValue: value })
    }
  }
  return value
}
