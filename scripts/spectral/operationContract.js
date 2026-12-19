// OpenAPI allOf contributes properties to the same object, including inherited envelope fields.
function properties(schema, seen = new Set()) {
  if (!schema || seen.has(schema)) return {};
  seen.add(schema);
  const parts = Array.isArray(schema.allOf) ? schema.allOf : [];
  return Object.assign(Object.create(null), ...parts.map(part => properties(part, seen)), schema.properties);
}

function isList(schema) {
  const root = properties(schema);
  if (schema?.type === 'array' || root.data?.type === 'array') return true;
  // An entity such as a cart also has items. Only treat a collection container as a list.
  const metadata = new Set(['page', 'size', 'cursor', 'nextCursor', 'totalElements', 'totalPages',
    'hasNext', 'offset', 'limit', 'total', 'sort', 'traceId', 'code', 'message', 'timestamp']);
  return [root, properties(root.data)].some(fields =>
    ['items', 'content'].some(key => fields[key]?.type === 'array' &&
      Object.keys(fields).every(name => name === key || metadata.has(name))));
}

function parameter(operation, inherited, location, name) {
  const match = p => p?.in === location && (location === 'header'
    ? String(p.name).toLowerCase() === name.toLowerCase() : p.name === name);
  // A parameter on the operation overrides a path parameter with the same (name, in).
  const find = params => Array.isArray(params) ? params.find(match) : undefined;
  return find(operation.parameters) ?? find(inherited);
}

export default function operationContract(operation, options, context) {
  const [root, route, method] = context.path;
  const inherited = context.documentInventory.resolved[root][route]?.parameters;
  if (options.header) {
    const header = parameter(operation, inherited, 'header', options.header);
    return header?.required === true ? [] : [{ message: 'Missing required header ' + options.header }];
  }

  const responses = operation.responses ?? {};
  if (options.pagination) {
    const schema = responses['200']?.content?.['application/json']?.schema;
    if (!isList(schema)) return [];
    const missing = ['page', 'size', 'sort'].filter(name => !parameter(operation, inherited, 'query', name));
    return missing.length ? [{ message: 'Missing pagination query parameters ' + missing.join(', ') }] : [];
  }

  const errors = [];
  for (const status of ['200', '201']) {
    if (!(status in responses)) continue;
    const schema = responses[status]?.content?.['application/json']?.schema;
    const fields = properties(schema);
    if (!['code', 'data', 'page'].some(key => Object.hasOwn(fields, key))) {
      errors.push({
        path: [root, route, method, 'responses', status],
        message: 'Expected a JSON Result, PageResult or Envelope schema for ' + status,
      });
    }
  }
  return errors;
}
