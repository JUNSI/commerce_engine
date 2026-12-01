const { test } = require('node:test')
const assert = require('node:assert/strict')
const { spawnSync } = require('node:child_process')
const { mkdtempSync, writeFileSync, rmSync } = require('node:fs')
const { join, resolve } = require('node:path')
const { tmpdir } = require('node:os')

const root = resolve(__dirname, '../..')
const cli = process.env.SPECTRAL_CLI || join(root, '.cache/spectral/node_modules/.bin/spectral')
const methods = ['get', 'put', 'post', 'delete', 'options', 'head', 'patch', 'trace']
const moneyRef = { $ref: '#/components/schemas/Money' }
const parameter = (name, location = 'query') => ({ name, in: location, description: 'Synthetic lint control',
  schema: { type: name === 'page' || name === 'size' ? 'integer' : 'string' } })
const paging = () => ['page', 'size', 'sort'].map(name => parameter(name))
const response = schema => ({ description: 'Synthetic response, not business data', content: { 'application/json': { schema } } })

function document(method = 'get') {
  const parameters = [parameter('X-Channel', 'header')]
  if (['post', 'put', 'patch', 'delete'].includes(method)) parameters.push(parameter('Idempotency-Key', 'header'))
  return {
    openapi: '3.0.3', info: { title: 'Synthetic Spectral controls', version: '1.0.0',
      description: 'Local rule regression fixture only', contact: { name: 'CI fixture', url: 'https://example.invalid' } },
    servers: [{ url: 'https://example.invalid' }], tags: [{ name: 'fixture', description: 'Synthetic lint controls' }],
    paths: { '/fixture': { [method]: { operationId: `${method}Fixture`, description: 'Synthetic operation for local lint controls',
      tags: ['fixture'], parameters, responses: { 200: response(moneyRef),
        400: { description: 'Bad fixture request' }, 409: { description: 'Fixture conflict' }, 422: { description: 'Invalid fixture' } } } } },
    components: { schemas: { Money: { type: 'object', required: ['currency', 'amount'],
      properties: { currency: { type: 'string', example: 'XXX' }, amount: { type: 'string', example: '0.00' } },
      example: { currency: 'XXX', amount: '0.00' } } } },
  }
}
const operation = (doc, method = 'get') => doc.paths['/fixture'][method]
function listDocument(shape = 'envelope') {
  const doc = document()
  const schema = shape === 'array' ? { type: 'array', items: moneyRef }
    : { type: 'object', required: ['data'], properties: { data: { type: 'array', items: moneyRef } } }
  operation(doc).responses[200] = response(schema)
  operation(doc).parameters.push(...paging())
  return doc
}

function lint(doc) {
  const directory = mkdtempSync(join(tmpdir(), 'ce-spectral-control-'))
  try {
    const path = join(directory, 'synthetic.json')
    writeFileSync(path, JSON.stringify(doc))
    const result = spawnSync(cli, ['lint', '--ruleset', join(root, '.spectral.yaml'), '--fail-severity', 'warn',
      '--format', 'json', '--quiet', path], { cwd: root, encoding: 'utf8', timeout: 30000 })
    assert.ifError(result.error)
    assert.equal(result.signal, null)
    assert.ok([0, 1].includes(result.status), `CLI/tool failure: ${result.stderr}`)
    const findings = JSON.parse(result.stdout)
    assert.ok(Array.isArray(findings))
    return { status: result.status, findings }
  } finally { rmSync(directory, { recursive: true, force: true }) }
}
function valid(doc) {
  const result = lint(doc)
  assert.equal(result.status, 0, JSON.stringify(result.findings))
  assert.deepEqual(result.findings, []) // No other rule is disabled for fixtures.
}
function invalid(doc, rule) {
  const result = lint(doc)
  assert.equal(result.status, 1, 'Warning-level violations must fail the actual CLI gate')
  const selected = result.findings.filter(finding => finding.code === rule)
  assert.ok(selected.length > 0, `Expected ${rule}; got ${JSON.stringify(result.findings)}`)
  assert.ok(selected.every(finding => finding.severity === 1), 'Existing warning severity must remain unchanged')
}

test('Money field schemas and unrelated primitives are not treated as payload objects', () => {
  const doc = document()
  doc.components.schemas.Label = { type: 'string', example: 'synthetic-label' }
  operation(doc).responses[200] = response({ type: 'object', properties: { money: moneyRef,
    label: { $ref: '#/components/schemas/Label' }, count: { type: 'integer' }, enabled: { type: 'boolean' } } })
  valid(doc)
})
test('example payload keys named Money are not schema components', () => {
  const doc = document()
  operation(doc).responses[200].content['application/json'].example = { currency: 'XXX', amount: '0.00', Money: { note: 'Synthetic data key' } }
  doc.components.schemas.Money.example = { currency: 'XXX', amount: '0.00', Money: { note: 'Synthetic data key' } }
  valid(doc)
})
test('resolved Money references retain a valid required/string shape', () => {
  const doc = document()
  doc.components.schemas.MoneyAlias = moneyRef
  operation(doc).responses[200] = response({ $ref: '#/components/schemas/MoneyAlias' })
  valid(doc)
})
for (const name of ['currency', 'amount']) {
  test(`Money missing ${name} fails`, () => {
    const doc = document(); delete doc.components.schemas.Money.properties[name]
    invalid(doc, 'money-schema')
  })
  test(`Money ${name} with a non-string type fails`, () => {
    const doc = document(); doc.components.schemas.Money.properties[name] = { type: 'integer', example: 0 }
    doc.components.schemas.Money.example[name] = 0
    invalid(doc, 'money-schema')
  })
}
test('Money must require both fields rather than merely declare optional properties', () => {
  const doc = document(); doc.components.schemas.Money.required = ['currency']; invalid(doc, 'money-schema')
})
test('inline currency/amount shape with a numeric amount also fails', () => {
  const doc = document()
  doc.components.schemas.Record = { type: 'object', properties: { total: { type: 'object', required: ['currency', 'amount'],
    properties: { currency: { type: 'string' }, amount: { type: 'number' } }, example: { currency: 'XXX', amount: 0 } } } }
  operation(doc).responses[200] = response({ type: 'object', properties: { record: { $ref: '#/components/schemas/Record' }, money: moneyRef } })
  invalid(doc, 'money-schema')
})
test('non-list detail GET does not require paging parameters', () => valid(document()))
test('GET without a JSON response schema does not vacuously become a list', () => {
  const doc = document(); operation(doc).responses = { 204: { description: 'No content' } }; delete doc.components; valid(doc)
})
test('valid envelope list declares all paging query parameters', () => valid(listDocument()))
test('bare array list with all paging parameters has no paging violation', () => {
  const result = lint(listDocument('array'))
  // Other rules may reject bare responses; this control covers pagination only.
  assert.deepEqual(result.findings.filter(finding => finding.code === 'paging-params'), [])
})
test('component-referenced list response is resolved before checking pagination', () => {
  const doc = listDocument()
  doc.components.schemas.Page = operation(doc).responses[200].content['application/json'].schema
  doc.components.schemas.Page.properties.data.example = [{ currency: 'XXX', amount: '0.00' }]
  operation(doc).responses[200] = response({ $ref: '#/components/schemas/Page' })
  valid(doc)
})
for (const name of ['page', 'size', 'sort']) test(`list missing ${name} fails despite having the other paging names`, () => {
  const doc = listDocument(); operation(doc).parameters = operation(doc).parameters.filter(p => p.name !== name)
  invalid(doc, 'paging-params')
})
test('a paging name in a header is not a paging query parameter', () => {
  const doc = listDocument(); operation(doc).parameters.find(p => p.name === 'page').in = 'header'; invalid(doc, 'paging-params')
})
test('bare list cannot evade pagination requirements', () => {
  const doc = listDocument('array'); operation(doc).parameters = operation(doc).parameters.filter(p => p.in === 'header'); invalid(doc, 'paging-params')
})
test('path metadata and path-level parameter arrays are not operations', () => {
  const doc = document(); const item = doc.paths['/fixture']
  Object.assign(item, { summary: 'Synthetic path summary', description: 'Synthetic path description',
    parameters: [parameter('scope')], 'x-fixture-note': { purpose: 'This metadata object is not an operation' } })
  for (const method of methods) item[method] = operation(document(method), method)
  valid(doc)
})
test('resolved X-Channel header references are accepted', () => {
  const doc = document(); doc.components.parameters = { Channel: parameter('X-Channel', 'header') }
  operation(doc).parameters = [{ $ref: '#/components/parameters/Channel' }]; valid(doc)
})
test('X-Channel query parameter does not satisfy the header contract', () => {
  const doc = document(); operation(doc).parameters[0].in = 'query'; invalid(doc, 'x-channel-required')
})
for (const method of methods) {
  test(`${method.toUpperCase()} missing X-Channel still fails`, () => {
    const doc = document(method); operation(doc, method).parameters = operation(doc, method).parameters.filter(p => p.name !== 'X-Channel')
    invalid(doc, 'x-channel-required')
  })
  test(`${method.toUpperCase()} missing operationId still fails`, () => {
    const doc = document(method); delete operation(doc, method).operationId; invalid(doc, 'operation-id')
  })
}
