const assert = require('node:assert/strict');
const { mkdtempSync, writeFileSync, readFileSync, rmSync } = require('node:fs');
const { join } = require('node:path');
const { spawnSync } = require('node:child_process');
const { prepare } = require('../spectral/prepare.cjs');

const base = mkdtempSync('ce-components-');
const out = join(base, 'compiled');
const common = '_common.yaml';
const info = { title: 'Fixture', version: '1' };
const text = { type: 'string' };
const schema = { type: 'object', properties: { data: text } };
const service = tag => ({
  openapi: '3.0.3', info,
  paths: { ['/' + tag]: { get: { operationId: tag, responses: {
    200: { description: 'OK', content: { 'application/json': { schema: { $ref: '#/components/schemas/Response' } } } },
  } } } },
  components: { schemas: {
    Response: { $ref: '_common.yaml#/components/schemas/Used' },
    Orphan: schema,
  } },
});
function write(name, data) { writeFileSync(join(base, name), JSON.stringify(data)); }
try {
  write(common, { openapi: '3.0.3', info, paths: {}, components: { schemas: { Used: schema, Unused: schema } } });
  for (const id of ['one', 'two']) write(id + '.yaml', service(id));
  prepare(base, out);
  for (const id of ['one', 'two']) {
    const path = id + '.yaml';
    assert.deepEqual(readFileSync(join(base, path)), readFileSync(join(out, path)));
  }
  const output = join(base, 'diagnostics.json');
  const cli = process.argv[2];
  const args = ['lint', join(out, common).replaceAll('\\', '/'), '--ruleset', '.spectral.yaml', '--fail-severity=warn', '-f', 'json', '-o', output];
  const result = spawnSync(cli ? process.execPath : 'spectral', cli ? [cli, ...args] : args);
  assert.equal(result.status, 1, String(result.stderr));
  const issues = JSON.parse(readFileSync(output, 'utf8'));
  assert.deepEqual(issues.filter(i => i.code === 'oas3-unused-component' && i.severity <= 1)
    .map(i => i.path.at(-1)).sort(), ['Unused', 'one.Orphan', 'two.Orphan']);
  write('two.yaml', service('one'));
  assert.throws(() => prepare(base, join(base, 'duplicate')), /Duplicate contract key/);
  writeFileSync(join(base, 'two.yaml'), 'paths: {}\npaths: {}\n');
  assert.throws(() => prepare(base, join(base, 'invalid')), /duplicate key/);
  console.log('Cross-document Spectral checks passed');
} finally {
  rmSync(base, { recursive: true, force: true });
}
