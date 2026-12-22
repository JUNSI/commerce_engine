import { serviceRegistryApi } from '@/services/api'

export interface ServiceHealth {
  status?: string
  detail?: string
  responseTimeMs?: number
  [key: string]: any
}

export interface ServiceKubernetesInfo {
  serviceName?: string | null
  deploymentName?: string | null
  namespace?: string | null
  desiredReplicas?: number
  readyReplicas?: number
  availableReplicas?: number
  updatedReplicas?: number
  image?: string | null
  version?: string | null
  clusterIP?: string | null
  servicePorts?: number[]
  endpointReady?: number
  endpointServing?: number
  endpointTotal?: number
  deploymentAvailable?: boolean
  conditions?: string[]
  labels?: Record<string, string>
  [key: string]: any
}

export interface ServiceItem {
  name: string
  displayName?: string
  category?: string
  ownerTeam?: string
  version?: string
  docsUrl?: string
  description?: string
  lifecycle?: string
  runtime?: string
  embeddedIn?: string
  k8sService?: string
  deploymentStatus?: string
  discoverySource?: string
  discoveryAvailable?: boolean
  namespace?: string | null
  expectedDeployment?: boolean
  registryMissing?: boolean
  metadataMissing?: boolean
  readyReplicas?: number
  desiredReplicas?: number
  kubernetes?: ServiceKubernetesInfo | null
  health?: ServiceHealth
  meta?: Record<string, any>
  [key: string]: any
}

export interface DepItem {
  caller?: string
  callee?: string
  subscriber?: string
  event?: string
  type?: string
  interface?: string
  timeout?: string
  compensation?: string
  callerDisplayName?: string
  calleeDisplayName?: string
  subscriberDisplayName?: string
  eventDisplayName?: string
  [key: string]: any
}

export interface PageData<T> {
  data: T[]
  total: number
  page: number
  size: number
  truncated?: boolean
}

/**
 * Normalizes both backend PageResult ({ data, total }) and Spring Page
 * ({ content, totalElements, number, size }) responses.
 */
export function normalizePage<T>(res: any, fallbackPage = 0, fallbackSize = 20): PageData<T> {
  if (Array.isArray(res)) {
    return { data: res as T[], total: res.length, page: fallbackPage, size: fallbackSize }
  }
  const data = Array.isArray(res?.data)
    ? res.data
    : Array.isArray(res?.content)
      ? res.content
      : Array.isArray(res?.items)
        ? res.items
        : []
  const totalCandidate = res?.total ?? res?.totalElements ?? res?.totalCount
  const total = typeof totalCandidate === 'number' && Number.isFinite(totalCandidate)
    ? totalCandidate
    : data.length
  const page = typeof res?.page === 'number'
    ? res.page
    : typeof res?.number === 'number'
      ? res.number
      : fallbackPage
  const size = typeof res?.size === 'number' && res.size > 0 ? res.size : fallbackSize
  return { data: data as T[], total, page, size }
}

export function unwrapList<T>(res: any): T[] {
  if (Array.isArray(res)) return res as T[]
  if (Array.isArray(res?.data)) return res.data as T[]
  if (Array.isArray(res?.content)) return res.content as T[]
  if (Array.isArray(res?.items)) return res.items as T[]
  return []
}

const ALL_PAGE_SIZE = 500
const MAX_ALL_PAGES = 40

async function fetchAllPages<T>(
  fetcher: (page: number, size: number) => Promise<any>,
  keyFn: (item: T) => string,
): Promise<{ data: T[]; total: number; truncated: boolean }> {
  const first = normalizePage<T>(await fetcher(0, ALL_PAGE_SIZE), 0, ALL_PAGE_SIZE)
  const collected: T[] = [...first.data]
  const targetTotal = Math.max(first.total, first.data.length)
  let page = 1
  let guard = 0
  while (collected.length < targetTotal && guard < MAX_ALL_PAGES) {
    guard += 1
    const next = normalizePage<T>(await fetcher(page, ALL_PAGE_SIZE), page, ALL_PAGE_SIZE)
    if (next.data.length === 0) break
    collected.push(...next.data)
    page += 1
  }
  const seen = new Set<string>()
  const unique = collected.filter((item) => {
    if (item === null || item === undefined) return false
    const key = keyFn(item)
    if (seen.has(key)) return false
    seen.add(key)
    return true
  })
  return { data: unique, total: unique.length, truncated: unique.length < targetTotal }
}

export function fetchAllServices() {
  return fetchAllPages<ServiceItem>(
    (page, size) => serviceRegistryApi.listServices({ page, size }),
    (item) => (item.name ? String(item.name) : JSON.stringify(item)),
  )
}

export function fetchAllDependencies() {
  return fetchAllPages<DepItem>(
    (page, size) => serviceRegistryApi.listDependencies({ page, size }),
    (item) => JSON.stringify(item),
  )
}

export function basename(path?: string | null): string {
  if (!path) return ''
  const normalized = String(path).replace(/\\/g, '/').replace(/\/+$/, '')
  const idx = normalized.lastIndexOf('/')
  return idx >= 0 ? normalized.slice(idx + 1) : normalized
}

export function isAbsolutePath(path?: string | null): boolean {
  if (!path) return false
  const value = String(path)
  return value.startsWith('/') || /^[A-Za-z]:[\\/]/.test(value) || value.startsWith('\\\\')
}

/**
 * Never expose a host absolute path. Relative repository paths are safe to show.
 */
export function safeSourcePath(path?: string | null): string {
  if (!path) return 'dependencies.yaml'
  const value = String(path)
  if (isAbsolutePath(value)) return basename(value) || 'dependencies.yaml'
  return value
}

/**
 * Truncates text by approximate display width so CJK and ASCII labels fit SVG nodes.
 */
export function truncateLabel(text: string, maxUnits = 11): string {
  const source = String(text || '')
  let units = 0
  let out = ''
  for (const ch of Array.from(source)) {
    const weight = ch.charCodeAt(0) > 255 ? 1 : 0.56
    if (units + weight > maxUnits) return `${out}…`
    units += weight
    out += ch
  }
  return out
}

export function getDependencyType(dep: DepItem): string {
  return String(dep.type || 'sync-query')
}

export function getDependencySource(dep: DepItem): string {
  return String(dep.caller || dep.subscriber || '')
}

export function getDependencyTarget(dep: DepItem): string {
  return String(dep.callee || dep.event || '')
}

export function formatBytes(value: unknown): string {
  const amount = Number(value)
  if (!Number.isFinite(amount) || amount <= 0) return '—'
  if (amount < 1024) return `${amount} B`
  if (amount < 1024 * 1024) return `${(amount / 1024).toFixed(1)} KB`
  return `${(amount / (1024 * 1024)).toFixed(1)} MB`
}

export interface DiffLine {
  kind: 'same' | 'add' | 'remove'
  text: string
}

export interface LineDiff {
  lines: DiffLine[]
  added: number
  removed: number
}

export function computeLineDiff(before: string, after: string): LineDiff {
  const a = before ? before.split(/\r?\n/) : []
  const b = after ? after.split(/\r?\n/) : []
  if (a.length > 1500 || b.length > 1500) {
    const lines: DiffLine[] = [
      ...a.map((text) => ({ kind: 'remove' as const, text })),
      ...b.map((text) => ({ kind: 'add' as const, text })),
    ]
    return { lines, added: b.length, removed: a.length }
  }
  const dp: number[][] = Array.from({ length: a.length + 1 }, () => new Array<number>(b.length + 1).fill(0))
  for (let i = a.length - 1; i >= 0; i -= 1) {
    for (let j = b.length - 1; j >= 0; j -= 1) {
      dp[i][j] = a[i] === b[j] ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1])
    }
  }
  const lines: DiffLine[] = []
  let i = 0
  let j = 0
  let added = 0
  let removed = 0
  while (i < a.length && j < b.length) {
    if (a[i] === b[j]) {
      lines.push({ kind: 'same', text: a[i] })
      i += 1
      j += 1
    } else if (dp[i + 1][j] >= dp[i][j + 1]) {
      lines.push({ kind: 'remove', text: a[i] })
      i += 1
      removed += 1
    } else {
      lines.push({ kind: 'add', text: b[j] })
      j += 1
      added += 1
    }
  }
  while (i < a.length) {
    lines.push({ kind: 'remove', text: a[i] })
    i += 1
    removed += 1
  }
  while (j < b.length) {
    lines.push({ kind: 'add', text: b[j] })
    j += 1
    added += 1
  }
  return { lines, added, removed }
}
