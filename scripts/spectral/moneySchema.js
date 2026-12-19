export default function moneySchema(schema, _options, { path }) {
  const fields = schema?.properties;
  const name = String(path[path.length - 1]);
  const namedMoney = /money$/i.test(name);
  if (!namedMoney && !(fields?.currency && fields?.amount)) return [];

  const valid = schema?.type === 'object' && ['currency', 'amount'].every(field =>
    fields?.[field]?.type === 'string' && Array.isArray(schema.required) && schema.required.includes(field));
  return valid ? [] : [{ message: 'Money must require string currency and amount fields.' }];
}
