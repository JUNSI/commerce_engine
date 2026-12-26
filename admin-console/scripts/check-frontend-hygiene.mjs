import fs from 'fs'
import path from 'path'
import { fileURLToPath } from 'url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(__dirname, '../src')
const localesDir = path.join(root, 'i18n/locales')

function walk(dir, out = []) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name)
    if (entry.isDirectory()) {
      // Generated OpenAPI contract artifacts are derived from contracts/openapi and checked by check:contracts.
      if (entry.name === 'generated') continue
      walk(full, out)
    } else if (/\.(ts|tsx)$/.test(entry.name)) out.push(full)
  }
  return out
}

function flatten(obj, prefix = '', out = {}) {
  for (const [k, v] of Object.entries(obj)) {
    const key = prefix ? `${prefix}.${k}` : k
    if (v && typeof v === 'object' && !Array.isArray(v)) flatten(v, key, out)
    else out[key] = v
  }
  return out
}

const zh = flatten(JSON.parse(fs.readFileSync(path.join(localesDir, 'zh.json'), 'utf8')))
const en = flatten(JSON.parse(fs.readFileSync(path.join(localesDir, 'en.json'), 'utf8')))
const failures = []
const rel = (f) => path.relative(root, f)

const rules = [
  { name: 'antd static import', re: /from\s+['"]antd(?:\/[^'"]*)?['"]/ },
  { name: 'Modal.confirm / message static call', re: /\b(?:Modal\.confirm|message\.(?:success|error|warning|info))\s*\(/ },
  { name: '@ts-nocheck', re: /@ts-nocheck/ },
  { name: 'legacy slate palette', re: /\bslate-\d{2,3}\b/ },
  { name: 'legacy bg-white surface', re: /\bbg-white(?!\/)/ },
  { name: 'raw hex color in class', re: /className\s*=\s*[^>\n]*#[0-9a-fA-F]{3,6}/ },
  { name: 'text below 12px', re: /text-\[(?:10|11|[0-9])px\]/ },
  { name: 'unlocalized t() || fallback', re: /\bt\(\s*['"][^'"]+['"]\s*\)\s*\|\|/ },
  { name: 'legacy ic:adp permission key', re: /ic:adp:/ },
]

const cjkAllow = [
  'pages/test/',
  'i18n/locales/',
  'data/apiData.ts',
  'pages/devportal/devportalUtils.ts',
]

for (const file of walk(root)) {
  const r = rel(file)
  const text = fs.readFileSync(file, 'utf8')
  const lines = text.split('\n')
  lines.forEach((line, idx) => {
    for (const rule of rules) {
      if (rule.re.test(line)) failures.push(`${r}:${idx + 1} ${rule.name}`)
    }
    const cjk = /[\u4e00-\u9fff]/.test(line)
    if (cjk && !cjkAllow.some((p) => r.includes(p))) {
      const trimmed = line.trim()
      const comment = trimmed.startsWith('//') || trimmed.startsWith('*') || trimmed.startsWith('/*')
      const hasDefault = line.includes('defaultValue') || line.includes('labelKey') || line.includes('titleKey')
      if (!comment && !hasDefault) failures.push(`${r}:${idx + 1} hardcoded CJK string outside locale/defaultValue`)
    }
    // static t('key') must resolve in both locales
    for (const m of line.matchAll(/\bt\(\s*['"]([^'"]+)['"]/g)) {
      const key = m[1]
      if (!(key in zh) || !(key in en)) failures.push(`${r}:${idx + 1} missing i18n key "${key}"`)
    }
  })
}

if (failures.length) {
  console.error(`frontend hygiene failed (${failures.length}):`)
  for (const f of failures.slice(0, 80)) console.error(' - ' + f)
  process.exit(1)
}
console.log('frontend hygiene OK')
