import { test } from 'node:test'
import assert from 'node:assert/strict'
import { accessSync, constants, cpSync, existsSync, mkdtempSync, readFileSync, realpathSync, rmSync, symlinkSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, relative, sep } from 'node:path'
import { fileURLToPath } from 'node:url'
import { randomUUID } from 'node:crypto'
import { spawnSync } from 'node:child_process'

const project = fileURLToPath(new URL('../', import.meta.url))

test('build:prod fails on a real included TypeScript assignment error', t => {
  const packageJson = JSON.parse(readFileSync(join(project, 'package.json'), 'utf8'))
  assert.equal(typeof packageJson.scripts['build:prod'], 'string', 'The real build entrypoint must exist')
  // An absent local compiler is a failed control, not evidence of type checking.
  accessSync(join(project, 'node_modules/.bin/tsc'), constants.X_OK)
  const sandbox = mkdtempSync(join(tmpdir(), 'ce-frontend-type-gate-'))
  const fixtureProject = join(sandbox, 'admin-console')
  const ignored = new Set(['node_modules', '.cache', 'dist', 'test-results', 'e2e-report', 'playwright-report'])
  try {
    cpSync(project, fixtureProject, { recursive: true,
      filter: source => !ignored.has(relative(project, source).split(sep)[0]) })
    symlinkSync(realpathSync(join(project, 'node_modules')), join(fixtureProject, 'node_modules'), 'junction')
    const fixtureName = `__ci_type_error_${randomUUID().replaceAll('-', '')}.ts`
    writeFileSync(join(fixtureProject, 'src', fixtureName), 'export const syntheticTypeGateValue: number = "synthetic type error control"\n')
    const result = spawnSync('npm', ['run', 'build:prod'], {
      cwd: fixtureProject, encoding: 'utf8', timeout: 120000, maxBuffer: 20 * 1024 * 1024,
    })
    assert.ifError(result.error)
    assert.equal(result.signal, null, 'The build must finish rather than be terminated')
    assert.ok(Number.isInteger(result.status) && result.status !== 0, 'The actual production build must reject a type error')
    const output = `${result.stdout}\n${result.stderr}`
    const diagnostic = output.split('\n').find(line => line.includes(`src/${fixtureName}`)
      && line.includes('error TS2322:') && line.includes("Type 'string' is not assignable to type 'number'"))
    assert.ok(diagnostic, `Expected fixture-specific TypeScript diagnostic, not an unrelated tool/build failure:\n${output}`)
    t.diagnostic(`Actual npm run build:prod (${packageJson.scripts['build:prod']}) exited ${result.status}`)
    t.diagnostic(diagnostic)
  } finally {
    rmSync(sandbox, { recursive: true, force: true })
  }
  assert.equal(existsSync(sandbox), false, 'The disposable project must be removed')
})
