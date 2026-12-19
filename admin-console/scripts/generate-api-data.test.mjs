import { test } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, mkdirSync, readFileSync, writeFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import * as yaml from 'js-yaml'
import { buildCatalog, contractsRoot, outputFile, parseProto, renderCatalog } from './generate-api-data.mjs'

function fixture(t, operation = {}) {
  const root = mkdtempSync(join(tmpdir(), 'ce-api-catalog-'))
  t.after(() => rmSync(root, { recursive: true, force: true }))
  for (const name of ['openapi', 'events', 'proto']) mkdirSync(join(root, name))
  const write = (path, value) => writeFileSync(join(root, path), typeof value === 'string' ? value : JSON.stringify(value))
  write('events/example.json', { title: 'test.event', ce_type: 'test.event', type: 'object' })
  write('proto/example.proto', 'syntax="proto3"; package test.v1; service Example { rpc Get(Request) returns (Response); } message Request { string id = 1; } message Response { repeated string ids = 1; }')
  const doc = { openapi: '3.0.3', info: { title: 'Example', version: '0.1.0' }, paths: { '/items': { parameters: [{ name: 'X-Channel', in: 'header', required: true, schema: { type: 'string' } }], post: { summary: 'Create', responses: { 201: { description: 'Created' } }, ...operation } } } }
  write('openapi/example.yaml', doc)
  return { root, write, doc }
}

test('repository catalog is deterministic, current, and preserves both cart operations', () => {
  const first = buildCatalog()
  assert.equal(renderCatalog(first), renderCatalog(buildCatalog()))
  assert.equal(readFileSync(outputFile, 'utf8'), renderCatalog(first))
  assert.equal(first.apiGroups.length, 32)
  assert.equal(first.grpcServices.length, 25)
  assert.equal(first.eventSchemas.length, 64)
  const cart = first.apiGroups.find(group => group.id === 'cart')
  assert.deepEqual(cart.endpoints.filter(ep => ep.path === '/api/v1/carts').map(ep => ep.method).sort(), ['GET', 'POST'])
  for (const endpoint of cart.endpoints) {
    const names = [...endpoint.path.matchAll(/\{([^}]+)\}/g)].map(match => match[1]).sort()
    const pathParams = endpoint.parameters.filter(param => param.in === 'path')
    assert.deepEqual(pathParams.map(param => param.name).sort(), names, endpoint.path)
    assert.ok(pathParams.every(param => param.required && param.type === 'string'), endpoint.path)
  }
  const originalCart = yaml.load(readFileSync(join(contractsRoot, 'openapi/cart.yaml'), 'utf8'))
  assert.equal(originalCart.paths['/api/v1/carts'].post.operationId, 'createCart')
  assert.equal(originalCart.paths['/api/v1/carts'].get.operationId, 'searchCarts')
  const confirm = first.apiGroups.find(group => group.id === 'order').endpoints.find(ep => ep.path.endsWith('/{id}/confirm'))
  assert.deepEqual(confirm.parameters.find(p => p.name === 'Idempotency-Key'), { name: 'Idempotency-Key', in: 'header', required: true, type: 'string', description: '幂等键（UUIDv7），写操作必填' })
  assert.ok(confirm.responses.find(response => response.code === '401').description)
  assert.equal(first.grpcServices.find(service => service.name === 'OrderService').messages.find(message => message.name === 'OrderResponse').fields.find(field => field.name === 'items').type, 'repeated OrderItem')
  assert.deepEqual(JSON.parse(first.eventSchemas.find(event => event.name === 'order.created').schema), JSON.parse(readFileSync(join(contractsRoot, 'events/order.created.v1.json'), 'utf8')))
})

test('relative refs retain target-file context, path headers inherit and operation overrides', t => {
  const f = fixture(t, { parameters: [{ name: 'X-Channel', in: 'header', required: false, schema: { type: 'string', enum: ['WEB'] } }, { $ref: '_common.yaml#/parameters/identity' }], responses: { 401: { $ref: '_common.yaml#/responses/auth' } } })
  f.write('openapi/_common.yaml', { parameters: { identity: { $ref: 'nested.yaml#/parameters/id' } }, responses: { auth: { description: 'Unauthorized', content: { 'application/json': { schema: { $ref: 'nested.yaml#/schemas/error' } } } } } })
  f.write('openapi/nested.yaml', { parameters: { id: { name: 'X-Tenant', in: 'header', required: true, schema: { type: 'string' } } }, schemas: { error: { type: 'object', example: { code: 'UNAUTHORIZED' } } } })
  const ep = buildCatalog(f.root).apiGroups[0].endpoints[0]
  assert.equal(ep.parameters.length, 2)
  assert.equal(ep.parameters.find(p => p.name === 'X-Channel').required, false)
  assert.equal(ep.parameters.find(p => p.name === 'X-Tenant').required, true)
  assert.equal(ep.responses[0].description, 'Unauthorized')
  assert.deepEqual(JSON.parse(ep.responses[0].example), { code: 'UNAUTHORIZED' })
})

test('field samples and defaults never become fabricated request bodies or event payloads', t => {
  const schema = { type: 'object', required: ['money', 'consent'], properties: { money: { type: 'string', example: '100' }, consent: { type: 'boolean', default: false } } }
  const f = fixture(t, { requestBody: { content: { 'application/json': { schema } } } })
  const catalog = buildCatalog(f.root)
  assert.equal(catalog.apiGroups[0].serviceUrl, '')
  assert.equal(catalog.apiGroups[0].status, 'unspecified')
  assert.equal(catalog.apiGroups[0].endpoints[0].requestBody.example, undefined)
  assert.deepEqual(JSON.parse(catalog.apiGroups[0].endpoints[0].requestBody.schema), schema)
  assert.equal(catalog.eventSchemas[0].example, undefined)
  assert.equal(catalog.eventSchemas[0].status, 'unspecified')
})

test('explicit whole-body examples, including false and zero, remain intact', t => {
  const f = fixture(t, { requestBody: { content: { 'application/json': { example: false, schema: { type: 'boolean' } } } }, responses: { 200: { description: 'Result', content: { 'application/json': { examples: { value: { value: 0 } } } } } } })
  const ep = buildCatalog(f.root).apiGroups[0].endpoints[0]
  assert.equal(ep.requestBody.example, 'false')
  assert.equal(ep.responses[0].example, '0')
})

test('broken, remote, escaped-outside and cyclic refs fail generation', t => {
  const f = fixture(t)
  for (const reference of ['_missing.yaml#/value', '#/absent', 'https://example.org/spec.yaml#/value', '../../outside.yaml#/value', '#/components/loop']) {
    f.doc.paths['/items'].post.parameters = [{ $ref: reference }]
    f.doc.components = { loop: { $ref: '#/components/loop' } }
    f.write('openapi/example.yaml', f.doc)
    assert.throws(() => buildCatalog(f.root), /ENOENT|Unresolved reference|Remote reference|outside contracts|Circular reference/)
  }
})

test('duplicate YAML keys fail rather than silently dropping operations', t => {
  const f = fixture(t)
  f.write('openapi/broken.yaml', 'openapi: 3.0.3\npaths:\n  /items: {get: {}}\n  /items: {post: {}}\n')
  assert.throws(() => buildCatalog(f.root), /duplicated mapping key/)
})

test('protobuf parser preserves field labels, numbers and services defined before messages', () => {
  const [service] = parseProto('syntax = "proto3"; package test.v1; /* comment */ service S { rpc Get(Input) returns (Output); } message Input { optional string id = 9; } message Output { repeated Input entries = 4; }')
  assert.deepEqual(service.methods, [{ name: 'Get', request: 'Input', response: 'Output' }])
  assert.equal(service.messages[0].fields[0].number, 9)
  assert.equal(service.messages[0].fields[0].type, 'optional string')
  assert.equal(service.messages[1].fields[0].type, 'repeated Input')
})

test('unsupported protobuf shapes fail rather than presenting an incomplete service', () => {
  for (const shape of ['map<string,string> values = 1;', 'oneof value { string id = 1; }', 'message Nested { string id = 1; }']) {
    assert.throws(() => parseProto(`syntax="proto3"; package test; message M { ${shape} }`), /unsupported protobuf syntax/)
  }
})
