const { test } = require('node:test')
const assert = require('node:assert/strict')
const { spawnSync } = require('node:child_process')
const { readdirSync, readFileSync, mkdtempSync, writeFileSync, rmSync } = require('node:fs')
const { join, resolve } = require('node:path')
const { tmpdir } = require('node:os')

const root = resolve(__dirname, '../..')
const cli = join(root, '.cache/event-schema-tools/node_modules/ajv-cli/dist/index.js')
const schema = 'contracts/events/order.created.v1.json'
const fixtures = 'scripts/tests/fixtures/events'
const options = ['--spec=draft2020', '--strict=true', '--all-errors',
  '-c', './scripts/event-schema-keywords.cjs', '-c', './.cache/event-schema-tools/node_modules/ajv-formats']

// Execute the same pinned Ajv CLI used by the CI gate. An absent/broken tool,
// invalid schema, or missing fixture cannot masquerade as a rejected event.
function ajv(command, ...args) {
  const result = spawnSync(process.execPath, [cli, command, ...options, ...(command === 'validate' ? ['--errors=json'] : []), ...args], { cwd: root, encoding: 'utf8' })
  assert.ifError(result.error)
  assert.equal(result.signal, null, `${result.stdout}\n${result.stderr}`)
  return result
}
function output(result) { return `${result.stdout}\n${result.stderr}` }
function validate(file) { return ajv('validate', '-s', schema, '-d', file) }

// Schema compilation and instance validation are separate checks: {} is not a
// sample of a valid event and must never be used to waive compilation failures.
test('all checked-in Draft 2020-12 event schemas strictly compile', () => {
  const files = readdirSync(join(root, 'contracts/events')).filter(name => name.endsWith('.json')).sort()
  assert.ok(files.length > 0, 'No event schemas discovered')
  for (const file of files) {
    const value = JSON.parse(readFileSync(join(root, 'contracts/events', file), 'utf8'))
    assert.equal(value.$schema, 'https://json-schema.org/draft/2020-12/schema', file)
  }
  const result = ajv('compile', '-s', 'contracts/events/*.json')
  assert.equal(result.status, 0, output(result))
  for (const file of files) assert.ok(result.stdout.includes(`contracts/events/${file} is valid`), `Not compiled: ${file}\n${output(result)}`)
  console.log(`Compiled ${files.length} event schemas with strict validation`)
})

test('synthetic order.created positive fixture validates through the CLI', () => {
  const result = validate(`${fixtures}/order.created.valid.json`)
  assert.equal(result.status, 0, output(result))
  assert.match(result.stdout, /order\.created\.valid\.json valid/)
})

for (const [name, keyword] of [
  ['missing-envelope-field', 'required'],
  ['wrong-event-type', 'const'],
  ['missing-business-field', 'required'],
  ['wrong-quantity-type', 'type'],
  ['invalid-time', 'format'],
]) {
  test(`invalid order.created ${name} makes the validation command fail`, () => {
    const result = validate(`${fixtures}/order.created.${name}.invalid.json`)
    assert.equal(result.status, 1, output(result))
    assert.match(output(result), /\.invalid\.json invalid/)
    assert.match(result.stderr, new RegExp(`"keyword": "${keyword}"`))
  })
}

test('empty event is rejected by required-field validation', () => {
  const directory = mkdtempSync(join(tmpdir(), 'ce-empty-event-'))
  try {
    const file = join(directory, 'empty.json')
    writeFileSync(file, '{}\n')
    const result = validate(file)
    assert.equal(result.status, 1, output(result))
    assert.match(result.stderr, /"keyword": "required"/)
  } finally { rmSync(directory, { recursive: true, force: true }) }
})

for (const [name, mutation, error] of [
  ['unknown keyword', value => { value.propertiez = {} }, /unknown keyword.*propertiez/],
  ['malformed standard type', value => { value.type = 'typo' }, /schema is invalid|schema must be/],
  ['undeclared required property', value => { value.required.push('missingSchemaProperty') }, /required property.*missingSchemaProperty/],
  ['malformed annotation', value => { value.ce_type = 7 }, /ce_type value must be \["string"\]/],
]) {
  test(`${name} makes strict schema compilation fail`, () => {
    const directory = mkdtempSync(join(tmpdir(), 'ce-invalid-schema-'))
    try {
      const value = JSON.parse(readFileSync(join(root, schema), 'utf8'))
      mutation(value)
      const file = join(directory, 'invalid.schema.json')
      writeFileSync(file, JSON.stringify(value))
      const result = ajv('compile', '-s', file)
      assert.equal(result.status, 1, output(result))
      assert.match(output(result), error)
    } finally { rmSync(directory, { recursive: true, force: true }) }
  })
}
