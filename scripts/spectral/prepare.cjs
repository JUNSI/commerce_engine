// Spectral computes component usage per root document. Give the pathless
// library its real consumers while linting each service file unchanged.
const { readFileSync, writeFileSync, readdirSync, copyFileSync, mkdirSync } = require('node:fs');
const { join } = require('node:path');
const { parseWithPointers } = require('@stoplight/yaml');

function read(path) {
  const { data, diagnostics } = parseWithPointers(readFileSync(path, 'utf8'));
  if (diagnostics.length) throw new Error(path + ': ' + JSON.stringify(diagnostics));
  return data;
}

function localize(value, prefix) {
  if (Array.isArray(value)) return value.map(item => localize(item, prefix));
  if (value === null || typeof value !== 'object') return value;
  const result = Object.fromEntries(Object.entries(value).map(([k, v]) => [k, localize(v, prefix)]));
  const ref = result.$ref;
  if (typeof ref === 'string') {
    if (ref.startsWith('_common.yaml#/')) result.$ref = ref.slice('_common.yaml'.length);
    else if (ref.startsWith('#/components/')) {
      result.$ref = ref.replace(/^(#\/components\/[^/]+\/)/, (_, base) => base + prefix);
    } else throw new Error('Unsupported reference in ' + prefix + ': ' + ref);
  }
  return result;
}

function merge(target, source, name) {
  if (Object.hasOwn(target, name)) throw new Error('Duplicate contract key: ' + name);
  Object.defineProperty(target, name, { value: source, enumerable: true });
}

function prepare(input, output) {
  const files = readdirSync(input).filter(name => name.endsWith('.yaml')).sort();
  const library = read(join(input, '_common.yaml'));
  if (Object.keys(library.paths).length) throw new Error('Expected a pathless component library');
  const tags = new Map((library.tags ?? []).map(t => [t.name, t]));
  mkdirSync(output);
  for (const file of files) {
    if (file === '_common.yaml') continue;
    const prefix = file.slice(0, -5) + '.';
    const api = localize(read(join(input, file)), prefix);
    for (const tag of api.tags ?? []) tags.set(tag.name, tag);
    for (const [route, item] of Object.entries(api.paths)) merge(library.paths, item, route);
    for (const [group, entries] of Object.entries(api.components ?? {})) {
      const target = library.components[group] ??= {};
      for (const [name, item] of Object.entries(entries)) merge(target, item, prefix + name);
    }
    copyFileSync(join(input, file), join(output, file));
  }
  library.tags = Array.from(tags.values());
  writeFileSync(join(output, '_common.yaml'), JSON.stringify(library, null, 2) + '\n');
  console.log('OpenAPI library checked with ' + Object.keys(library.paths).length + ' paths');
}

if (require.main === module) prepare(process.argv[2], process.argv[3]);
module.exports = { prepare };
