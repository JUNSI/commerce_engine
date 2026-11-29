// Repository annotations carry documentation only. Keep Ajv's standard schema,
// type, required-property and format validation strict.
module.exports = function addEventAnnotations(ajv) {
  ajv.addKeyword({ keyword: 'ce_type', schemaType: 'string', valid: true })
  ajv.addKeyword({ keyword: 'status', schemaType: 'string', valid: true })
  ajv.addKeyword({ keyword: 'example', valid: true })
}
