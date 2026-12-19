import { readFileSync, readdirSync, mkdirSync, writeFileSync } from 'node:fs'
import { dirname, extname, join, relative, resolve, sep } from 'node:path'
import { fileURLToPath } from 'node:url'
import * as yaml from 'js-yaml'

const here = dirname(fileURLToPath(import.meta.url))
export const contractsRoot = resolve(here, '../../contracts')
export const outputFile = resolve(here, '../src/generated/apiData.ts')
const methods = new Set(['get', 'post', 'put', 'patch', 'delete', 'head', 'options', 'trace'])
const json = value => JSON.stringify(value, null, 2)
const own = (value, key) => Object.hasOwn(value, key)

function files(root, extension) {
  return readdirSync(root, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name, 'en')).flatMap(entry => {
    const path = join(root, entry.name)
    return entry.isDirectory() ? files(path, extension) : extname(path) === extension ? [path] : []
  })
}

// This deliberately supports the simple proto3 subset used by the checked-in
// contracts. Unsupported syntax fails the build rather than dropping fields.
export function parseProto(source, file = 'proto') {
  let text = source.replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g, '').trim()
  const take = pattern => {
    const match = text.match(pattern)
    if (!match) throw new Error(`${file}: unsupported protobuf syntax near ${text.slice(0, 80)}`)
    text = text.slice(match[0].length).trimStart()
    return match
  }
  take(/^syntax\s*=\s*"proto3"\s*;/)
  const packageName = take(/^package\s+([\w.]+)\s*;/)[1]
  const messages = [], services = []
  while (text) {
    if (text.startsWith('option ')) {
      take(/^option\s+\w+\s*=\s*(?:"(?:[^"\\]|\\.)*"|\w+)\s*;/)
    } else if (text.startsWith('message ')) {
      const name = take(/^message\s+(\w+)\s*\{/)[1]
      const fields = []
      while (!text.startsWith('}')) {
        const field = take(/^(?:(repeated|optional)\s+)?([\w.]+)\s+(\w+)\s*=\s*(\d+)\s*;/)
        fields.push({ name: field[3], type: `${field[1] ? field[1] + ' ' : ''}${field[2]}`, number: Number(field[4]) })
      }
      take(/^\}/)
      messages.push({ name, fields })
    } else {
      const name = take(/^service\s+(\w+)\s*\{/)[1]
      const methods = []
      while (!text.startsWith('}')) {
        const method = take(/^rpc\s+(\w+)\s*\(\s*([\w.]+)\s*\)\s*returns\s*\(\s*([\w.]+)\s*\)\s*;/)
        methods.push({ name: method[1], request: method[2], response: method[3] })
      }
      take(/^\}/)
      services.push({ name, package: packageName, methods, messages })
    }
  }
  // Services can precede messages in a source file. Attach the complete list.
  return services.map(service => ({ ...service, messages }))
}

export function buildCatalog(root = contractsRoot) {
  const documents = new Map()
  function read(file) {
    const rel = relative(root, file)
    if (rel.startsWith('..' + sep) || rel === '..' || rel.startsWith(sep)) throw new Error(`Reference outside contracts: ${file}`)
    if (!documents.has(file)) documents.set(file, yaml.load(readFileSync(file, 'utf8')))
    return documents.get(file)
  }
  function dereference(value, file, seen = new Set()) {
    if (!value?.$ref) return { value, file }
    const reference = value.$ref
    if (/^[a-z]+:/i.test(reference)) throw new Error(`Remote reference is unsupported: ${reference}`)
    const [path, fragment = ''] = reference.split('#')
    const targetFile = path ? resolve(dirname(file), path) : file
    const key = `${targetFile}#${fragment}`
    if (seen.has(key)) throw new Error(`Circular reference: ${key}`)
    seen.add(key)
    let target = read(targetFile)
    if (fragment && !fragment.startsWith('/')) throw new Error(`Unsupported reference: ${reference}`)
    for (const token of fragment ? fragment.slice(1).split('/') : []) {
      const property = decodeURIComponent(token).replace(/~1/g, '/').replace(/~0/g, '~')
      if (!target || !own(target, property)) throw new Error(`Unresolved reference: ${key}`)
      target = target[property]
    }
    return dereference(target, targetFile, seen)
  }
  function content(value, file) {
    const resolved = dereference(value, file)
    const [contentType, media] = Object.entries(resolved.value?.content ?? {})[0] ?? []
    if (!media) return undefined
    const schema = media.schema ? dereference(media.schema, resolved.file).value : undefined
    // Never synthesize a payload from field-level samples/defaults: it may omit
    // required fields or invent business values. Only whole-body examples qualify.
    let example
    if (own(media, 'example')) example = media.example
    else if (schema && own(schema, 'example')) example = schema.example
    else {
      for (const item of Object.values(media.examples ?? {})) {
        const declared = dereference(item, resolved.file).value
        if (own(declared, 'value')) { example = declared.value; break }
      }
    }
    return { contentType, ...(schema ? { schema: json(media.schema) } : {}), ...(example !== undefined ? { example: typeof example === 'string' ? example : json(example) } : {}) }
  }
  const apiGroups = files(join(root, 'openapi'), '.yaml').flatMap(file => {
    const doc = read(file)
    const endpoints = Object.entries(doc.paths ?? {}).flatMap(([path, pathValue]) => {
      const item = dereference(pathValue, file)
      return Object.entries(item.value).filter(([method]) => methods.has(method)).map(([method, operation]) => {
        const parameters = new Map()
        for (const entry of [...(item.value.parameters ?? []), ...(operation.parameters ?? [])]) {
          const parameter = dereference(entry, item.file)
          const p = parameter.value
          const schema = dereference(p.schema ?? {}, parameter.file).value
          parameters.set(`${p.in}:${p.name}`, { name: p.name, in: p.in, required: p.required ?? false, type: schema.type ?? p.schema?.$ref ?? '', ...(p.description ? { description: p.description } : {}), ...(schema.enum ? { enum: schema.enum.map(String) } : {}), ...(own(schema, 'default') ? { default: schema.default } : {}) })
        }
        return {
          method: method.toUpperCase(), path, summary: operation.summary ?? operation.operationId ?? path,
          ...(operation.description ? { description: operation.description } : {}), parameters: [...parameters.values()],
          ...(operation.requestBody ? { requestBody: content(operation.requestBody, item.file) } : {}),
          responses: Object.entries(operation.responses ?? {}).map(([code, entry]) => {
            const response = dereference(entry, item.file)
            return { code, description: response.value.description ?? '', ...content(entry, item.file) }
          }),
        }
      })
    })
    if (!endpoints.length) return []
    return [{ id: file.slice(file.lastIndexOf(sep) + 1, -5), name: doc.info.title, version: String(doc.info.version), status: doc['x-status'] ?? doc.info['x-status'] ?? 'unspecified', serviceUrl: doc.servers?.[0]?.url ?? '', endpoints }]
  })
  const eventSchemas = files(join(root, 'events'), '.json').map(file => {
    const schema = JSON.parse(readFileSync(file, 'utf8'))
    return { name: schema.title, ceType: schema.ce_type, status: schema.status ?? 'unspecified', description: schema.description ?? '', schema: json(schema) }
  })
  const grpcServices = files(join(root, 'proto'), '.proto').flatMap(file => parseProto(readFileSync(file, 'utf8'), file))
  if (!apiGroups.length || !eventSchemas.length || !grpcServices.length) throw new Error('Contract catalog must include APIs, events and gRPC services')
  return { apiGroups, eventSchemas, grpcServices }
}

const types = `// Generated by npm run generate:api-data from ../contracts. Do not edit.
export interface ApiContent { contentType: string; schema?: string; example?: string }
export interface ApiEndpoint {
  method: string; path: string; summary: string; description?: string; sagaType?: string; serviceId?: string;
  parameters: Array<{ name: string; in: string; required: boolean; type: string; description?: string; enum?: string[]; default?: unknown }>;
  requestBody?: ApiContent;
  responses: Array<{ code: string; description: string; contentType?: string; schema?: string; example?: string }>;
}
export type ApiParam = ApiEndpoint['parameters'][number]
export type ApiResponse = ApiEndpoint['responses'][number]
export interface ApiGroup { id: string; description?: string; serviceId?: string; name: string; version: string; status: string; serviceUrl: string; endpoints: ApiEndpoint[] }
export interface EventSchema { name: string; ceType: string; status: string; description: string; schema: string }
export interface GrpcService {
  name: string; package: string;
  methods: Array<{ name: string; request: string; response: string; description?: string }>;
  messages: Array<{ name: string; fields: Array<{ name: string; type: string; number: number }> }>;
}
`
export function renderCatalog(catalog) {
  return types + Object.entries(catalog).map(([name, value]) => `export const ${name}: ${name === 'apiGroups' ? 'ApiGroup' : name === 'eventSchemas' ? 'EventSchema' : 'GrpcService'}[] = ${JSON.stringify(value)}\n`).join('')
}
if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const catalog = buildCatalog()
  const result = renderCatalog(catalog)
  if (process.argv.includes('--check')) {
    if (readFileSync(outputFile, 'utf8') !== result) throw new Error('Generated API catalog is stale; run npm run generate:api-data')
  } else {
    mkdirSync(dirname(outputFile), { recursive: true })
    writeFileSync(outputFile, result)
  }
  console.log(`Contract catalog: ${catalog.apiGroups.length} API groups, ${catalog.apiGroups.reduce((n, g) => n + g.endpoints.length, 0)} operations, ${catalog.eventSchemas.length} events, ${catalog.grpcServices.length} gRPC services`)
}
