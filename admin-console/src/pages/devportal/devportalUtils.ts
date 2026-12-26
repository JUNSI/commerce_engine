import type {
  ApiEndpoint,
  ApiGroup,
  ApiParam,
  ApiResponse,
  ApiSchemaField,
  EventSchema,
  EventSchemaField,
  ProtoMessage,
  ProtoService,
} from '@/data/apiData'
import { apiGroups as staticApiGroups } from '@/data/apiData'
import { getToken, getUserId, parseToken } from '@/services/auth'
import { apiErrorMessage } from '@/utils/errors'

export const PROXY_SERVICES = [
  'order',
  'payment',
  'inventory',
  'cart',
  'catalog',
  'customer',
  'saga-orchestrator',
] as const

export const PROXY_SERVICE_SET = new Set<string>(PROXY_SERVICES)

export const PROXY_ENDPOINT = '/admin/api/v1/proxy'

export function isProxyService(serviceId?: string | null): boolean {
  return !!serviceId && PROXY_SERVICE_SET.has(serviceId)
}

// ───────────────────────────────────────────────
// OpenAPI helpers (best-effort $ref/schema resolution)
// ───────────────────────────────────────────────

function decodePointerSegment(segment: string): string {
  return segment.replace(/~1/g, '/').replace(/~0/g, '~')
}

export function resolveOpenApiRef(doc: any, ref: string, seen: Set<string> = new Set()): any {
  if (!ref || !ref.startsWith('#/')) return undefined
  if (seen.has(ref)) return undefined
  seen.add(ref)
  const path = ref.slice(2).split('/').map(decodePointerSegment)
  let current: any = doc
  for (const segment of path) {
    if (current == null || typeof current !== 'object') return undefined
    current = current[segment]
  }
  return current
}

function deref(doc: any, value: any, seen: Set<string> = new Set()): any {
  if (!value || typeof value !== 'object') return value
  if (typeof value.$ref === 'string') {
    const resolved = resolveOpenApiRef(doc, value.$ref, new Set(seen))
    if (resolved === undefined) return value
    const nextSeen = new Set(seen)
    nextSeen.add(value.$ref)
    return deref(doc, resolved, nextSeen)
  }
  return value
}

function mergeSchema(doc: any, schema: any, seen: Set<string> = new Set()): any {
  const resolved = deref(doc, schema || {}, seen)
  if (!resolved || typeof resolved !== 'object') return {}
  if (Array.isArray(resolved.allOf)) {
    const merged: any = { ...resolved }
    delete merged.allOf
    merged.properties = { ...(merged.properties || {}) }
    merged.required = Array.isArray(merged.required) ? [...merged.required] : []
    for (const part of resolved.allOf) {
      const sub = mergeSchema(doc, part, new Set(seen))
      if (sub.properties && typeof sub.properties === 'object') {
        Object.assign(merged.properties, sub.properties)
      }
      if (Array.isArray(sub.required)) {
        merged.required = Array.from(new Set([...merged.required, ...sub.required]))
      }
      if (!merged.type && sub.type) merged.type = sub.type
      if (!merged.description && sub.description) merged.description = sub.description
    }
    return merged
  }
  if (Array.isArray(resolved.oneOf) && resolved.oneOf.length > 0 && !resolved.type && !resolved.properties) {
    return { ...resolved, ...mergeSchema(doc, resolved.oneOf[0], new Set(seen)) }
  }
  if (Array.isArray(resolved.anyOf) && resolved.anyOf.length > 0 && !resolved.type && !resolved.properties) {
    return { ...resolved, ...mergeSchema(doc, resolved.anyOf[0], new Set(seen)) }
  }
  return resolved
}

function schemaTypeLabel(schema: any): string {
  if (!schema) return 'string'
  if (schema.type) return schema.type
  if (schema.properties) return 'object'
  if (schema.items) return 'array'
  if (schema.enum) return 'enum'
  return 'string'
}

function buildSchemaExample(doc: any, schema: any, seen: Set<string> = new Set(), depth = 0): any {
  const resolved = mergeSchema(doc, schema, seen)
  if (!resolved || typeof resolved !== 'object') return undefined
  if (resolved.example !== undefined) return resolved.example
  if (resolved.default !== undefined) return resolved.default
  if (Array.isArray(resolved.examples) && resolved.examples.length > 0) return resolved.examples[0]
  if (Array.isArray(resolved.enum) && resolved.enum.length > 0) return resolved.enum[0]
  if (depth > 5) return undefined
  const type = schemaTypeLabel(resolved)
  if (type === 'object' || resolved.properties) {
    const result: Record<string, any> = {}
    const properties = resolved.properties && typeof resolved.properties === 'object' ? resolved.properties : {}
    Object.entries(properties).forEach(([key, prop]) => {
      const value = buildSchemaExample(doc, prop, new Set(seen), depth + 1)
      if (value !== undefined) result[key] = value
    })
    return result
  }
  if (type === 'array') {
    const item = buildSchemaExample(doc, resolved.items || {}, new Set(seen), depth + 1)
    return item === undefined ? [] : [item]
  }
  if (type === 'integer') return resolved.minimum ?? 0
  if (type === 'number') return resolved.minimum ?? 0
  if (type === 'boolean') return true
  if (type === 'string') {
    if (resolved.format === 'date-time') return '2026-01-01T00:00:00Z'
    if (resolved.format === 'date') return '2026-01-01'
    return resolved.minLength ? 'x'.repeat(Math.min(Number(resolved.minLength) || 1, 8)) : 'string'
  }
  return undefined
}

function buildSchemaFields(doc: any, schema: any, prefix = '', depth = 0, out: ApiSchemaField[] = []): ApiSchemaField[] {
  if (depth > 2 || out.length >= 80) return out
  const resolved = mergeSchema(doc, schema)
  if (!resolved || typeof resolved !== 'object') return out
  if (!resolved.properties && resolved.type === 'array' && resolved.items) {
    return buildSchemaFields(doc, resolved.items, prefix ? `${prefix}[]` : '[]', depth + 1, out)
  }
  const properties = resolved.properties && typeof resolved.properties === 'object' ? resolved.properties : null
  if (properties) {
    const required = new Set<string>(Array.isArray(resolved.required) ? resolved.required : [])
    Object.entries(properties).forEach(([name, rawProp]) => {
      if (out.length >= 80) return
      const prop = mergeSchema(doc, rawProp)
      const fieldName = prefix ? `${prefix}.${name}` : name
      const example = buildSchemaExample(doc, prop)
      const type = schemaTypeLabel(prop) === 'array' && prop.items
        ? `array<${schemaTypeLabel(mergeSchema(doc, prop.items))}>`
        : schemaTypeLabel(prop)
      out.push({
        name: fieldName,
        type,
        required: required.has(name) || undefined,
        description: typeof prop.description === 'string' ? prop.description : undefined,
        example: example === undefined ? undefined : typeof example === 'string' ? example : JSON.stringify(example),
      })
      if (prop.properties || (prop.type === 'array' && mergeSchema(doc, prop.items).properties)) {
        const nested = prop.properties ? prop : mergeSchema(doc, prop.items)
        buildSchemaFields(doc, nested, fieldName + (prop.properties ? '' : '[]'), depth + 1, out)
      }
    })
  }
  return out
}

function formatExample(value: any): string {
  if (value === undefined || value === null) return ''
  if (typeof value === 'string') return value
  try {
    return JSON.stringify(value, null, 2)
  } catch {
    return String(value)
  }
}

function deriveGroupStatus(openApi: any): ApiGroup['status'] {
  const explicit = String(openApi?.['x-status'] || openApi?.info?.['x-status'] || '').toLowerCase()
  if (explicit === 'stable' || explicit === 'beta' || explicit === 'draft') return explicit
  const version = String(openApi?.info?.version || '').toLowerCase()
  if (/alpha|draft|dev/.test(version)) return 'draft'
  if (/beta|rc|snapshot/.test(version)) return 'beta'
  return 'unknown'
}

// Build a lookup map from static data for fast description fallback
const staticEndpointMap = new Map<string, ApiEndpoint>()
staticApiGroups.forEach((group) => {
  group.endpoints.forEach((ep) => {
    const key = `${group.id}::${ep.method.toUpperCase()} ${ep.path}`
    staticEndpointMap.set(key, ep)
    const normalizedPath = ep.path.replace(/\/([a-z]+)s(?=\/|$)/g, '/$1')
    if (normalizedPath !== ep.path) {
      staticEndpointMap.set(`${group.id}::${ep.method.toUpperCase()} ${normalizedPath}`, ep)
    }
  })
})

function findStaticEndpoint(serviceId: string, method: string, path: string): ApiEndpoint | undefined {
  const exact = staticEndpointMap.get(`${serviceId}::${method.toUpperCase()} ${path}`)
  if (exact) return exact
  const normalizedPath = path.replace(/\/([a-z]+)s(?=\/|$)/g, '/$1')
  if (normalizedPath !== path) {
    return staticEndpointMap.get(`${serviceId}::${method.toUpperCase()} ${normalizedPath}`)
  }
  return undefined
}

export interface DiscoveryServiceMeta {
  name?: string
  version?: string
  description?: string
  openapiUrl?: string
  swaggerUiUrl?: string
}

export function convertOpenApiToGroup(
  serviceId: string,
  serviceName: string,
  openApi: any,
  meta?: DiscoveryServiceMeta,
): ApiGroup {
  const doc = openApi && typeof openApi === 'object' ? openApi : {}
  const paths = doc.paths && typeof doc.paths === 'object' ? doc.paths : {}
  const endpoints: ApiEndpoint[] = []

  Object.entries(paths).forEach(([path, rawPathItem]: [string, any]) => {
    const pathItem = deref(doc, rawPathItem)
    if (!pathItem || typeof pathItem !== 'object') return
    const pathParams = Array.isArray(pathItem.parameters) ? pathItem.parameters : []
    Object.entries(pathItem).forEach(([method, rawSpec]: [string, any]) => {
      if (!['get', 'post', 'put', 'delete', 'patch'].includes(method)) return
      const spec = deref(doc, rawSpec)
      if (!spec || typeof spec !== 'object') return

      const rawParams = [...pathParams, ...(Array.isArray(spec.parameters) ? spec.parameters : [])]
      const parameters: ApiParam[] = []
      rawParams.forEach((rawParam) => {
        const p = deref(doc, rawParam)
        if (!p || typeof p !== 'object' || typeof p.name !== 'string') return
        if (!['path', 'query', 'header'].includes(p.in)) return
        const schema = mergeSchema(doc, p.schema || { type: 'string' })
        parameters.push({
          name: p.name,
          in: p.in,
          required: Boolean(p.required || p.in === 'path'),
          type: schemaTypeLabel(schema),
          description: typeof p.description === 'string' ? p.description : undefined,
          enum: Array.isArray(schema.enum) ? schema.enum.map((v: any) => String(v)) : undefined,
          default: schema.default !== undefined ? schema.default : p.default,
        })
      })

      let requestBody: ApiEndpoint['requestBody']
      if (spec.requestBody) {
        const rb = deref(doc, spec.requestBody)
        const content = rb && typeof rb === 'object' && rb.content && typeof rb.content === 'object' ? rb.content : {}
        const contentType = content['application/json']
          ? 'application/json'
          : Object.keys(content)[0]
        const media = contentType ? content[contentType] : undefined
        if (media && typeof media === 'object') {
          const schema = mergeSchema(doc, media.schema || {})
          let exampleValue = media.example
          if (exampleValue === undefined && media.examples && typeof media.examples === 'object') {
            const firstExample = Object.values(media.examples)[0] as any
            exampleValue = deref(doc, firstExample)?.value
          }
          if (exampleValue === undefined) exampleValue = buildSchemaExample(doc, schema)
          requestBody = {
            contentType,
            example: formatExample(exampleValue),
            required: Boolean(rb.required),
            fields: buildSchemaFields(doc, schema),
          }
        }
      }

      const responses: ApiResponse[] = Object.entries(
        spec.responses && typeof spec.responses === 'object' ? spec.responses : {},
      ).map(([code, rawResponse]: [string, any]) => {
        const response = deref(doc, rawResponse)
        const content = response && typeof response === 'object' && response.content && typeof response.content === 'object'
          ? response.content
          : {}
        const media = content['application/json'] || content[Object.keys(content)[0]]
        let example: string | undefined
        let fields: ApiSchemaField[] | undefined
        if (media && typeof media === 'object') {
          const schema = mergeSchema(doc, media.schema || {})
          let exampleValue = media.example
          if (exampleValue === undefined && media.examples && typeof media.examples === 'object') {
            const firstExample = Object.values(media.examples)[0] as any
            exampleValue = deref(doc, firstExample)?.value
          }
          if (exampleValue === undefined) exampleValue = buildSchemaExample(doc, schema)
          if (exampleValue !== undefined) example = formatExample(exampleValue)
          fields = buildSchemaFields(doc, schema)
          if (fields.length === 0) fields = undefined
        }
        return {
          code,
          description: typeof response?.description === 'string' ? response.description : '',
          example,
          fields,
        }
      })

      const upperMethod = method.toUpperCase() as ApiEndpoint['method']
      const staticEp = findStaticEndpoint(serviceId, upperMethod, path)
      const description = (typeof spec.description === 'string' && spec.description) || staticEp?.description

      endpoints.push({
        method: upperMethod,
        path,
        summary: spec.summary || spec.operationId || `${upperMethod} ${path}`,
        description,
        parameters: parameters.length > 0 ? parameters : staticEp?.parameters ?? [],
        requestBody: requestBody || staticEp?.requestBody,
        responses: responses.length > 0 ? responses : staticEp?.responses ?? [],
        sagaType: staticEp?.sagaType,
        serviceId,
        source: 'dynamic',
      })
    })
  })

  const serverUrl = Array.isArray(doc.servers) && typeof doc.servers[0]?.url === 'string' ? doc.servers[0].url : ''

  return {
    id: serviceId,
    name: serviceName || meta?.name || serviceId,
    description: doc.info?.description || meta?.description || `${serviceName || serviceId} API`,
    version: doc.info?.version || meta?.version || 'v1',
    status: deriveGroupStatus(doc),
    serviceUrl: serverUrl,
    endpoints,
    serviceId,
    source: 'dynamic',
  }
}

export function sanitizeDescription(description?: string): string {
  if (!description) return ''
  return description
    .replace(/\s*实现：[^。]*(。|$)/g, ' ')
    .replace(/\s*key 结构：[^。]*(。|$)/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
}

// ───────────────────────────────────────────────
// Schema/example helpers
// ───────────────────────────────────────────────

export function flattenJsonFields(value: any, prefix = '', depth = 0, out: ApiSchemaField[] = []): ApiSchemaField[] {
  if (out.length >= 80 || depth > 3) return out
  if (value === null || value === undefined) {
    if (prefix) out.push({ name: prefix, type: 'null', example: 'null' })
    return out
  }
  if (Array.isArray(value)) {
    if (prefix) {
      const preview = value.length > 0 ? JSON.stringify(value.slice(0, 2)) : '[]'
      out.push({
        name: prefix,
        type: `array[${value.length}]`,
        example: preview.length > 120 ? `${preview.slice(0, 117)}...` : preview,
      })
    }
    return out
  }
  if (typeof value === 'object') {
    if (prefix) {
      const preview = JSON.stringify(value)
      out.push({
        name: prefix,
        type: 'object',
        example: preview.length > 120 ? `${preview.slice(0, 117)}...` : preview,
      })
    }
    if (depth >= 2) return out
    Object.entries(value).forEach(([key, child]) => {
      const nextPrefix = prefix ? `${prefix}.${key}` : key
      if (child !== null && typeof child === 'object') {
        flattenJsonFields(child, nextPrefix, depth + 1, out)
      } else {
        out.push({
          name: nextPrefix,
          type: child === null ? 'null' : typeof child,
          example: typeof child === 'string' ? child : String(child),
        })
      }
    })
    return out
  }
  if (prefix) out.push({ name: prefix, type: typeof value, example: String(value) })
  return out
}

export function schemaFieldsFromExample(example?: string): ApiSchemaField[] {
  if (!example) return []
  try {
    return flattenJsonFields(JSON.parse(example))
  } catch {
    return []
  }
}

// ───────────────────────────────────────────────
// Playground request helpers
// ───────────────────────────────────────────────

export function extractPathTokens(path: string): string[] {
  const tokens: string[] = []
  const regex = /\{([^}/]+)\}/g
  let match: RegExpExecArray | null
  while ((match = regex.exec(path)) !== null) {
    if (!tokens.includes(match[1])) tokens.push(match[1])
  }
  return tokens
}

export function paramKey(p: Pick<ApiParam, 'in' | 'name'>): string {
  return `${p.in}:${p.name}`
}

export function buildParameterDefs(endpoint: ApiEndpoint | null | undefined, pathTemplate: string): ApiParam[] {
  const defs: ApiParam[] = []
  const seen = new Set<string>()
  const add = (param: ApiParam) => {
    if (!param.name || !['path', 'query', 'header'].includes(param.in)) return
    const key = paramKey(param)
    if (seen.has(key)) return
    seen.add(key)
    defs.push({
      ...param,
      required: param.in === 'path' ? true : param.required,
    })
  }
  ;(endpoint?.parameters || []).forEach((param) => {
    if (param && typeof param.name === 'string' && typeof param.in === 'string') {
      add(param as ApiParam)
    }
  })
  extractPathTokens(pathTemplate).forEach((token) => {
    const key = `path:${token}`
    if (!seen.has(key)) {
      add({ name: token, in: 'path', required: true, type: 'string' })
    }
  })
  const order: Record<string, number> = { path: 0, query: 1, header: 2 }
  return defs.sort((a, b) => order[a.in] - order[b.in])
}

export function buildInitialParamValues(
  defs: ApiParam[],
  urlValues?: Record<string, string> | null,
): Record<string, string> {
  const values: Record<string, string> = {}
  if (urlValues) {
    Object.entries(urlValues).forEach(([key, value]) => {
      if (typeof value === 'string' && !/(token|secret|password|authorization|api[_-]?key)/i.test(key)) {
        values[key] = value
      }
    })
  }
  defs.forEach((param) => {
    const key = paramKey(param)
    if (values[key] !== undefined) return
    if (param.default !== undefined && param.default !== null && param.in !== 'path') {
      values[key] = String(param.default)
    } else {
      values[key] = ''
    }
  })
  return values
}

export function resolvePathTemplate(
  pathTemplate: string,
  paramValues: Record<string, string>,
): { path: string; unresolved: string[] } {
  const unresolved: string[] = []
  const path = pathTemplate.replace(/\{([^}/]+)\}/g, (full, token: string) => {
    const value = paramValues[`path:${token}`]
    if (value !== undefined && value.trim() !== '') {
      return encodeURIComponent(value.trim())
    }
    unresolved.push(token)
    return full
  })
  return { path, unresolved }
}

export function buildQueryString(defs: ApiParam[], paramValues: Record<string, string>): string {
  const search = new URLSearchParams()
  defs.forEach((param) => {
    if (param.in !== 'query') return
    const value = paramValues[paramKey(param)]
    if (value !== undefined && value.trim() !== '') {
      search.append(param.name, value.trim())
    }
  })
  const query = search.toString()
  return query ? `?${query}` : ''
}

export function buildRequestPath(
  pathTemplate: string,
  defs: ApiParam[],
  paramValues: Record<string, string>,
): { pathTemplate: string; resolvedPath: string; unresolved: string[] } {
  const { path, unresolved } = resolvePathTemplate(pathTemplate, paramValues)
  const query = buildQueryString(defs, paramValues)
  return { pathTemplate, resolvedPath: `${path}${query}`, unresolved }
}

export function parsePersistedParams(raw: string | null): Record<string, string> {
  if (!raw) return {}
  try {
    const parsed = JSON.parse(raw)
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {}
    const result: Record<string, string> = {}
    Object.entries(parsed).forEach(([key, value]) => {
      if (typeof value !== 'string') return
      if (!key.startsWith('path:') && !key.startsWith('query:')) return
      if (/(token|secret|password|authorization|api[_-]?key)/i.test(key)) return
      result[key] = value
    })
    return result
  } catch {
    return {}
  }
}

export function pickPersistableParams(paramValues: Record<string, string>): Record<string, string> {
  const result: Record<string, string> = {}
  Object.entries(paramValues).forEach(([key, value]) => {
    if (!key.startsWith('path:') && !key.startsWith('query:')) return
    if (!value || !value.trim()) return
    if (/(token|secret|password|authorization|api[_-]?key)/i.test(key)) return
    result[key] = value
  })
  return result
}

export function buildPlaygroundSearchParams(
  group: Pick<ApiGroup, 'id' | 'serviceId'> | null | undefined,
  endpoint: Pick<ApiEndpoint, 'method' | 'path'>,
  paramValues?: Record<string, string>,
): URLSearchParams {
  const params = new URLSearchParams()
  if (group) {
    params.set('group', group.id)
    params.set('service', group.serviceId || group.id)
  }
  params.set('method', endpoint.method.toUpperCase())
  params.set('path', endpoint.path)
  if (paramValues) {
    const persisted = pickPersistableParams(paramValues)
    if (Object.keys(persisted).length > 0) {
      params.set('params', JSON.stringify(persisted))
    }
  }
  return params
}

export function parseHeaderLines(text: string): {
  headers: Record<string, string>
  errors: string[]
  duplicates: string[]
} {
  const headers: Record<string, string> = {}
  const errors: string[] = []
  const duplicates: string[] = []
  const seen = new Set<string>()
  text.split('\n').forEach((rawLine, index) => {
    const line = rawLine.trim()
    if (!line || line.startsWith('#')) return
    const colon = line.indexOf(':')
    if (colon <= 0) {
      errors.push(`line ${index + 1}`)
      return
    }
    const key = line.slice(0, colon).trim()
    const value = line.slice(colon + 1).trim()
    if (!key) {
      errors.push(`line ${index + 1}`)
      return
    }
    const lower = key.toLowerCase()
    if (seen.has(lower)) duplicates.push(key)
    seen.add(lower)
    headers[key] = value
  })
  return { headers, errors, duplicates }
}

export function isSensitiveHeaderName(name: string): boolean {
  return /authorization|cookie|token|secret|api[-_]?key|password|session/i.test(name)
}

export function sanitizeHeadersForHistory(headers: Record<string, string>): Record<string, string> {
  const result: Record<string, string> = {}
  Object.entries(headers).forEach(([key, value]) => {
    if (!isSensitiveHeaderName(key)) result[key] = value
  })
  return result
}

export type ParsedBody =
  | { kind: 'empty'; isJson: boolean }
  | { kind: 'json'; isJson: true; value: any }
  | { kind: 'text'; isJson: false; value: string }
  | { kind: 'invalid'; isJson: boolean; error: string }

export function parseRequestBody(body: string, contentType: string): ParsedBody {
  const trimmed = body.trim()
  const jsonContentType = contentType.toLowerCase().includes('json')
  if (!trimmed) return { kind: 'empty', isJson: jsonContentType }
  const looksJson = trimmed.startsWith('{') || trimmed.startsWith('[')
  if (jsonContentType || looksJson) {
    try {
      return { kind: 'json', isJson: true, value: JSON.parse(trimmed) }
    } catch (error: any) {
      return {
        kind: 'invalid',
        isJson: true,
        error: error?.message ? String(error.message) : 'Invalid JSON',
      }
    }
  }
  return { kind: 'text', isJson: false, value: body }
}

export function httpStatusText(status: number): string {
  const map: Record<number, string> = {
    200: 'OK',
    201: 'Created',
    202: 'Accepted',
    204: 'No Content',
    301: 'Moved Permanently',
    302: 'Found',
    304: 'Not Modified',
    400: 'Bad Request',
    401: 'Unauthorized',
    403: 'Forbidden',
    404: 'Not Found',
    405: 'Method Not Allowed',
    408: 'Request Timeout',
    409: 'Conflict',
    422: 'Unprocessable Entity',
    429: 'Too Many Requests',
    500: 'Internal Server Error',
    502: 'Bad Gateway',
    503: 'Service Unavailable',
    504: 'Gateway Timeout',
  }
  return map[status] || ''
}

export function statusTone(status?: number | null): 'success' | 'info' | 'warning' | 'danger' | 'default' {
  if (!status) return 'default'
  if (status >= 200 && status < 300) return 'success'
  if (status >= 300 && status < 400) return 'info'
  if (status >= 400 && status < 500) return 'warning'
  if (status >= 500) return 'danger'
  return 'info'
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes < 0) return '0 B'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
}

export function generateProxyCurl(payload: {
  service: string
  method: string
  path: string
  headers?: Record<string, string>
  body?: unknown
}): string {
  const quote = (value: string) => `'${value.replace(/'/g, `'\\''`)}'`
  const body = JSON.stringify(payload, null, 2)
  return [
    `curl -X POST "$CE_BASE_URL${PROXY_ENDPOINT}" \\`,
    `  -H 'Content-Type: application/json' \\`,
    `  -H 'Authorization: Bearer $CE_TOKEN' \\`,
    `  --data ${quote(body)}`,
  ].join('\n')
}

export async function copyToClipboard(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
      await navigator.clipboard.writeText(text)
      return true
    }
  } catch {
    // fall through to execCommand fallback
  }
  try {
    const textarea = document.createElement('textarea')
    textarea.value = text
    textarea.setAttribute('readonly', '')
    textarea.style.position = 'fixed'
    textarea.style.opacity = '0'
    document.body.appendChild(textarea)
    textarea.select()
    const ok = document.execCommand('copy')
    document.body.removeChild(textarea)
    return ok
  } catch {
    return false
  }
}

// ───────────────────────────────────────────────
// Playground history (per user + tenant/workspace)
// ───────────────────────────────────────────────

export interface PlaygroundHistoryEntry {
  id: string
  timestamp: number
  groupId?: string
  service: string
  method: string
  path: string
  requestPath: string
  paramValues: Record<string, string>
  headersText: string
  body: string
  status?: number
  durationMs?: number
  error?: string
}

const HISTORY_LIMIT = 20

export function getPlaygroundHistoryKey(): string {
  let userId = 'anonymous'
  let workspaceId = 'default'
  let tenant = 'default'
  try {
    const token = getToken()
    const payload = parseToken(token)
    userId = getUserId() || payload?.sub || 'anonymous'
    workspaceId = localStorage.getItem('current_workspace_id') || payload?.workspaceId || 'default'
    tenant = payload?.tenant || 'default'
  } catch {
    // ignore storage/token issues and use anonymous scope
  }
  return `ce:devportal:playground:history:${tenant}:${workspaceId}:${userId}`
}

export function readPlaygroundHistory(): PlaygroundHistoryEntry[] {
  try {
    const raw = localStorage.getItem(getPlaygroundHistoryKey())
    if (!raw) return []
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) return []
    return parsed.filter((entry) => entry && typeof entry === 'object' && typeof entry.service === 'string')
  } catch {
    return []
  }
}

export function writePlaygroundHistory(entries: PlaygroundHistoryEntry[]): void {
  try {
    localStorage.setItem(getPlaygroundHistoryKey(), JSON.stringify(entries.slice(0, HISTORY_LIMIT)))
  } catch {
    // ignore storage quota/access errors
  }
}

export function sanitizeHistoryHeadersText(text: string): string {
  const { headers } = parseHeaderLines(text)
  const safe = sanitizeHeadersForHistory(headers)
  return Object.entries(safe).map(([key, value]) => `${key}: ${value}`).join('\n')
}

export function sanitizeBodyForHistory(body: string): string {
  if (!body.trim()) return ''
  const redact = (value: any): any => {
    if (Array.isArray(value)) return value.map(redact)
    if (value && typeof value === 'object') {
      const next: Record<string, any> = {}
      Object.entries(value).forEach(([key, child]) => {
        if (/(token|secret|password|authorization|api[_-]?key|cookie)/i.test(key)) {
          next[key] = '***'
        } else {
          next[key] = redact(child)
        }
      })
      return next
    }
    return value
  }
  try {
    return JSON.stringify(redact(JSON.parse(body)), null, 2)
  } catch {
    return body.replace(
      /((?:token|secret|password|authorization|api[_-]?key)\s*[:=]\s*)[^\s,&]+/gi,
      '$1***',
    )
  }
}

// ───────────────────────────────────────────────
// Catalog source normalization
// ───────────────────────────────────────────────

export function isRegistrySource(source?: string): boolean {
  return !!source && /registry|live|runtime/i.test(source)
}

export function formatApiErrorWithDetail(error: any, t: any): string {
  const localized = String(apiErrorMessage(error, t))
  const detailRaw =
    error?.response?.data?.message ||
    error?.response?.data?.error ||
    (typeof error?.message === 'string' ? error.message : '')
  const detail = detailRaw ? String(detailRaw).trim() : ''
  if (!detail) return localized
  if (localized.includes(detail)) return localized
  return `${localized} (${detail})`
}

export function normalizeEventSchemas(raw: any): {
  items: EventSchema[]
  source?: string
  valid: boolean
} {
  const container = Array.isArray(raw)
    ? { items: raw, source: undefined }
    : raw && typeof raw === 'object' && Array.isArray(raw.items)
      ? { items: raw.items, source: typeof raw.source === 'string' ? raw.source : undefined }
      : null
  if (!container) return { items: [], valid: false }
  const items: EventSchema[] = []
  container.items.forEach((item: any) => {
    if (!item || typeof item !== 'object') return
    const name = typeof item.name === 'string' ? item.name.trim() : ''
    if (!name) return
    let example = ''
    if (typeof item.example === 'string') example = item.example
    else if (item.example !== undefined) {
      try {
        example = JSON.stringify(item.example, null, 2)
      } catch {
        example = ''
      }
    }
    const fields: EventSchemaField[] | undefined = Array.isArray(item.fields)
      ? item.fields
          .filter((f: any) => f && typeof f === 'object' && typeof f.name === 'string')
          .map((f: any) => ({
            name: f.name,
            type: typeof f.type === 'string' ? f.type : undefined,
            required: typeof f.required === 'boolean' ? f.required : undefined,
            description: typeof f.description === 'string' ? f.description : undefined,
            example: f.example === undefined ? undefined : typeof f.example === 'string' ? f.example : JSON.stringify(f.example),
          }))
      : undefined
    items.push({
      name,
      ceType: typeof item.ceType === 'string' ? item.ceType : '',
      status: typeof item.status === 'string' ? item.status : 'unknown',
      description: typeof item.description === 'string' ? item.description : '',
      example,
      fields: fields && fields.length > 0 ? fields : undefined,
      version: typeof item.version === 'string' ? item.version : typeof item.schemaVersion === 'string' ? item.schemaVersion : undefined,
      changelog: typeof item.changelog === 'string' ? item.changelog : typeof item.versionChange === 'string' ? item.versionChange : undefined,
      source: typeof item.source === 'string' ? item.source : undefined,
    })
  })
  const valid = container.items.length === 0 || items.length > 0
  const itemSource = items.find((item) => item.source)?.source
  return { items, source: container.source || itemSource, valid }
}

export function normalizeGrpcServices(raw: any): {
  items: ProtoService[]
  source?: string
  valid: boolean
} {
  const container = Array.isArray(raw)
    ? { items: raw, source: undefined }
    : raw && typeof raw === 'object' && Array.isArray(raw.items)
      ? { items: raw.items, source: typeof raw.source === 'string' ? raw.source : undefined }
      : null
  if (!container) return { items: [], valid: false }
  const items: ProtoService[] = []
  container.items.forEach((item: any) => {
    if (!item || typeof item !== 'object') return
    const name = typeof item.name === 'string' ? item.name.trim() : ''
    if (!name) return
    const methods = (Array.isArray(item.methods) ? item.methods : [])
      .filter((m: any) => m && typeof m === 'object' && typeof m.name === 'string')
      .map((m: any) => ({
        name: m.name,
        request: typeof m.request === 'string' ? m.request : '',
        response: typeof m.response === 'string' ? m.response : '',
        description: typeof m.description === 'string' ? m.description : undefined,
      }))
    const messages: ProtoMessage[] = (Array.isArray(item.messages) ? item.messages : [])
      .filter((msg: any) => msg && typeof msg === 'object' && typeof msg.name === 'string')
      .map((msg: any) => ({
        name: msg.name,
        fields: (Array.isArray(msg.fields) ? msg.fields : [])
          .filter((f: any) => f && typeof f === 'object' && typeof f.name === 'string')
          .map((f: any) => ({
            name: f.name,
            type: typeof f.type === 'string' ? f.type : 'string',
            number: Number.isFinite(Number(f.number)) ? Number(f.number) : 0,
            required: typeof f.required === 'boolean' ? f.required : undefined,
            description: typeof f.description === 'string' ? f.description : undefined,
          })),
      }))
    items.push({
      name,
      package: typeof item.package === 'string' ? item.package : '',
      methods,
      messages,
      source: typeof item.source === 'string' ? item.source : undefined,
    })
  })
  const valid = container.items.length === 0 || items.length > 0
  const itemSource = items.find((item) => item.source)?.source
  return { items, source: container.source || itemSource, valid }
}

export function buildProtoText(service: ProtoService, message: ProtoMessage): string {
  const pkg = service.package ? `package ${service.package};\n\n` : ''
  const lines = message.fields.map((f) => `  ${f.type || 'string'} ${f.name} = ${f.number};`)
  return `${pkg}message ${message.name} {\n${lines.join('\n')}\n}\n`
}

export function findStaticEndpointByKey(service: string | null, method: string | null, path: string | null): {
  group: ApiGroup
  endpoint: ApiEndpoint
} | null {
  if (!path) return null
  for (const group of staticApiGroups) {
    const matchesService = !service || group.id === service || group.serviceId === service
    if (!matchesService) continue
    const endpoint = group.endpoints.find((ep) => ep.path === path && (!method || ep.method === method.toUpperCase()))
    if (endpoint) return { group, endpoint }
  }
  for (const group of staticApiGroups) {
    const matchesService = !service || group.id === service || group.serviceId === service
    if (!matchesService) continue
    const endpoint = group.endpoints.find((ep) => ep.path === path)
    if (endpoint) return { group, endpoint }
  }
  return null
}
