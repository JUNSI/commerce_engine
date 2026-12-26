import fs from 'fs'
import path from 'path'
import { fileURLToPath } from 'url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const localesDir = path.resolve(__dirname, '../src/i18n/locales')
const zh = JSON.parse(fs.readFileSync(path.join(localesDir, 'zh.json'), 'utf8'))
const en = JSON.parse(fs.readFileSync(path.join(localesDir, 'en.json'), 'utf8'))

function flatten(obj, prefix = '') {
  const out = {}
  for (const [k, v] of Object.entries(obj)) {
    const key = prefix ? `${prefix}.${k}` : k
    if (v && typeof v === 'object' && !Array.isArray(v)) Object.assign(out, flatten(v, key))
    else out[key] = v
  }
  return out
}

const z = flatten(zh)
const e = flatten(en)
const missingEn = Object.keys(z).filter((k) => !(k in e))
const missingZh = Object.keys(e).filter((k) => !(k in z))
if (missingEn.length || missingZh.length) {
  console.error(`i18n parity failed: missing in en=${missingEn.length}, missing in zh=${missingZh.length}`)
  if (missingEn.length) console.error('missing in en:', missingEn.slice(0, 20))
  if (missingZh.length) console.error('missing in zh:', missingZh.slice(0, 20))
  process.exit(1)
}
console.log(`i18n parity OK (${Object.keys(z).length} keys)`)
