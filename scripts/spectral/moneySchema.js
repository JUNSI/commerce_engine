const riskPath = ['paths', '/api/v1/detection/evaluate', 'post', 'requestBody', 'content', 'application/json', 'schema'];

function canonical(schema) {
  return schema?.type === 'object' && ['currency', 'amount'].every(field =>
    schema.properties?.[field]?.type === 'string' && Array.isArray(schema.required) && schema.required.includes(field));
}

export default function moneySchema(schema, _options, { path }) {
  if (riskPath.length === path.length && riskPath.every((part, index) => part === path[index])) {
    const [current, legacy] = schema?.oneOf ?? [];
    const fields = legacy?.properties;
    const valid = schema?.oneOf?.length === 2 && canonical(current)
      && legacy?.type === 'object' && legacy.deprecated === true
      && legacy.required?.includes('amount') && !legacy.required.includes('currency')
      && fields?.amount?.type === 'number' && fields.amount.multipleOf === 0.01
      && fields?.currency?.type === 'string' && fields.currency.default === 'CNY';
    return valid ? [] : [{ message: 'Risk v1 requires string Money and its deprecated numeric CNY-default alternative.' }];
  }
  const variants = [schema, ...(schema?.oneOf ?? []), ...(schema?.anyOf ?? [])];
  const namedMoney = /money$/i.test(String(path.at(-1)));
  const invalid = variants.some((item, i) =>
    (i === 0 && namedMoney || item?.properties?.currency && item?.properties?.amount) && !canonical(item));
  return invalid ? [{ message: 'Money must require string currency and amount fields.' }] : [];
}
