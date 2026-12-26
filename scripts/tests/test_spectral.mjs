import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

// Run the installed CLI with the repository ruleset, including its JSON pointer resolution.
const string = { type: 'string' };
const object = properties => ({ type: 'object', properties });
const money = { ...object({ currency: string, amount: string }), required: ['currency', 'amount'] };
const list = { type: 'array', items: string };
const envelope = data => object({ data, traceId: string });
const ref = name => ({ $ref: '#/components/schemas/' + name });
const param = (name, location = 'query') => ({ name, in: location, required: true, schema: string });
const paging = ['page', 'size', 'sort'].map(name => param(name));
const channel = param('X-Channel', 'header');
const key = param('Idempotency-Key', 'header');
const response = schema => ({ description: 'OK', content: { 'application/json': { schema } } });
const get = (schema, parameters = []) => ({
  get: { parameters: [channel, ...parameters], responses: { 200: response(schema) } },
});
const write = parameters => ({
  post: { parameters, responses: { 201: response(envelope(string)) } },
});
const doc = {
  openapi: '3.0.3',
  info: { title: 'Regression', version: '1' },
  components: { schemas: {
    Money: money,
    Item: object({ label: string, total: ref('Money') }),
    BrokenMoney: object({ currency: string }),
    NumericPrice: { ...money, properties: { currency: string, amount: { type: 'number' } } },
    OptionalPrice: object(money.properties),
    Page: envelope(list),
  } },
  paths: {
    '/detail': get(envelope(ref('Item'))),
    '/cart': get(envelope(object({ cartId: string, items: list }))),
    '/page': get(ref('Page'), paging),
    '/cursor-list': get(envelope(object({ items: list, cursor: string }))),
    '/inherited-page': { parameters: paging, ...get(ref('Page')) },
    '/composed': get({ allOf: [ref('Page'), object({ source: string })] }),
    '/created-bare': { post: { parameters: [channel, key], responses: { 201: response(ref('Item')) } } },
    '/missing-sort': get(ref('Page'), paging.slice(0, 2)),
    '/wrong-location': get(envelope(list), [...paging.slice(0, 2), param('sort', 'header')]),
    '/nested': get(envelope(object({ items: list }))),
    '/bare': get(list),
    '/unwrapped': get(ref('Item')),
    '/missing-body': { get: { parameters: [channel], responses: { 200: { description: 'OK' } } } },
    '/valid-write': { post: { parameters: [channel, key], responses: {
      201: response(envelope(ref('Money'))),
      400: { description: 'Bad request' }, 409: { description: 'Conflict' }, 422: { description: 'Invalid' },
    } } },
    '/write': write([channel, key]),
    '/wrong-header': write([param('X-Channel'), param('Idempotency-Key')]),
    '/optional-header': write([channel, { ...key, required: false }]),
    '/inherited': { parameters: [channel, key], ...write([]) },
    '/override': { parameters: [channel, key], ...write([{ ...key, required: false }]) },
  },
};
const dir = mkdtempSync(join(tmpdir(), 'ce-spectral-'));
try {
  const input = join(dir, 'fixture.json');
  const output = join(dir, 'result.json');
  const file = (id, media, schema = { type: 'string', format: 'binary' }) => ({
    get: { operationId: id, parameters: [channel], responses: {
      200: { description: 'Download', content: { [media]: { schema } } },
    } },
  });
  // Use real paths so the negative cases exercise the file contract itself.
  Object.assign(doc.paths, {
    '/api/v1/fapiao/{id}/download': file('downloadInvoice', 'application/pdf'),
    '/api/v1/imports/{id}/errors': file('downloadImportErrors', 'application/pdf'),
    '/api/v1/exports/{id}/download': file('downloadExport', 'application/octet-stream', string),
    '/api/v1/import-templates/{type}': file('downloadImportTemplate', 'application/json', envelope(string)),
    '/api/v1/documents/{id}/print': file('other', 'application/pdf'),
    '/api/v1/sf/labels/{waybillNo}': file('getSfLabel', 'application/pdf'),
    '/unregistered-file': file('downloadInvoice', 'application/pdf'),
  });
  doc.paths['/api/v1/sf/labels/{waybillNo}'].get.responses[200].content['application/json'] = { schema: string };
  const risk = '/api/v1/detection/evaluate';
  doc.paths[risk] = write([channel, key]);
  doc.paths[risk].post.requestBody = { content: { 'application/json': { schema: {
    oneOf: [money, { ...money, deprecated: true, required: ['amount'], properties: {
      amount: { type: 'number', multipleOf: 0.01 }, currency: { type: 'string', default: 'USD' },
    } }],
  } } } };
  doc.components.schemas.HiddenNumeric = { oneOf: [money, doc.components.schemas.NumericPrice] };
  writeFileSync(input, JSON.stringify(doc));
  const args = ['lint', input, '--ruleset', '.spectral.yaml', '--fail-severity=warn', '-f', 'json', '-o', output];
  const command = process.argv[2];
  const result = spawnSync(command ? process.execPath : 'spectral', command ? [command, ...args] : args,
    { encoding: 'utf8' });
  assert.equal(result.status, 1, result.stderr || String(result.error));
  const results = JSON.parse(readFileSync(output, 'utf8'));
  function check(code, expected) {
    const matches = results.filter(item => item.code === code);
    assert.ok(matches.every(item => item.severity <= 1), code + ' must fail the warning gate');
    const actual = matches
      .map(item => item.path[0] === 'paths' ? item.path[1] : item.path[2]);
    assert.deepEqual([...new Set(actual)].sort(), expected.sort(), code);
  }
  check('money-schema', ['BrokenMoney', 'NumericPrice', 'OptionalPrice', 'HiddenNumeric', risk]);
  check('paging-params', ['/cursor-list', '/composed', '/bare', '/missing-sort', '/wrong-location', '/nested']);
  check('no-bare-response', ['/created-bare', '/bare', '/unwrapped', '/missing-body',
    '/api/v1/imports/{id}/errors', '/api/v1/exports/{id}/download', '/api/v1/import-templates/{type}',
    '/api/v1/documents/{id}/print', '/api/v1/sf/labels/{waybillNo}', '/unregistered-file']);
  check('x-channel-required', ['/wrong-header']);
  check('idempotency-key-required', ['/wrong-header', '/optional-header', '/override']);
  check('error-responses', [risk, '/created-bare', '/write', '/wrong-header', '/optional-header', '/inherited', '/override']);
  console.log('Spectral regression checks passed');
} finally {
  rmSync(dir, { recursive: true, force: true });
}
