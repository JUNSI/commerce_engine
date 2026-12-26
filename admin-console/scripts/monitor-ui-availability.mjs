#!/usr/bin/env node
/**
 * Web E2E functional availability monitor for the Admin Console.
 *
 * Uses a real Chromium browser against the running web app (default Vite dev server
 * http://127.0.0.1:5173, which proxies to the real local runtimes/admin-bff):
 *  - logs in through the UI and verifies workspace session exchange;
 *  - visits every major Maison and Group route, asserting page content, required API 2xx,
 *    no unexpected HTTP 4xx/5xx, and no console/page errors;
 *  - distinguishes intentionally gated modules (module flag off -> explicit "not enabled"
 *    state) from failures; never treats an error/blank page as available;
 *  - exercises key read/write-safe interactions through the UI (policy simulation, sales
 *    reference pickers, order search, invoice query validation, OMS interface inventory,
 *    group service catalog search).
 *
 * Usage:
 *   node scripts/monitor-ui-availability.mjs [--base-url http://127.0.0.1:5173]
 *     [--username admin] [--password local-dev] [--report /tmp/ce-ui-availability-report.json]
 *     [--interval 60] [--iterations 1]
 * Use --iterations 0 for continuous monitoring (default interval 60s).
 * Exit code 0 when all checks are OK/GATED; 1 when any check FAILs.
 */
import fs from 'node:fs'
import path from 'node:path'
import { chromium } from '@playwright/test'

const args = process.argv.slice(2)
function argValue(name, fallback) {
  const idx = args.indexOf(name)
  return idx >= 0 && args[idx + 1] ? args[idx + 1] : fallback
}
const base = (argValue('--base-url', process.env.CE_UI_BASE_URL || 'http://127.0.0.1:5173')).replace(/\/+$/, '')
const username = argValue('--username', process.env.CE_MONITOR_USERNAME || 'admin')
const password = argValue('--password', process.env.CE_MONITOR_PASSWORD || 'local-dev')
const reportPath = argValue('--report', process.env.CE_UI_MONITOR_REPORT || '/tmp/ce-ui-availability-report.json')
const intervalSeconds = Number(argValue('--interval', process.env.CE_UI_MONITOR_INTERVAL_SECONDS || '0'))
const maxIterations = Number(argValue('--iterations', process.env.CE_UI_MONITOR_ITERATIONS || '1'))
const chromePath = process.env.CHROME_PATH || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
const nowIso = () => new Date().toISOString()

function apiPath(url) {
  try {
    const u = new URL(url)
    return `${u.pathname}${u.search}`
  } catch {
    return url
  }
}
function isApiUrl(url) {
  return url.includes('/api/v1/') || url.includes('/admin/api/') || url.includes('/actuator/')
}

const MAISON_ROUTES = [
  { id: 'maison-dashboard', path: '/dashboard', texts: ['快捷入口', '常用功能'], apis: [/\/api\/v1\/workspaces$/] },
  { id: 'maison-workspace', path: '/workspace', texts: ['当前工作空间', '渠道能力矩阵', '生效配置'] },
  { id: 'maison-sales', path: '/commerce?tab=sales', texts: ['当前交易进度', '客户、门店与购物篮', '报价和下单'], apis: [/\/api\/v1\/reference\/sales-context/] },
  { id: 'maison-orders', path: '/commerce?tab=orders', texts: ['订单管理'], apis: [/\/admin\/api\/v1\/orders\?page=0&size=10/] },
  { id: 'maison-payments', path: '/commerce?tab=payments', texts: ['支付意图'], apis: [/\/api\/v1\/payment-intents\/page/] },
  { id: 'maison-fapiao', path: '/commerce?tab=fapiao', texts: ['发票查询', '平台仅保留只读查询', '查询发票'] },
  { id: 'maison-aftersales', path: '/commerce?tab=aftersales', texts: ['售后'], apis: [/\/admin\/api\/v1\/after-sales/] },
  { id: 'maison-returns', path: '/commerce?tab=aftersales&sub=returns', texts: ['退货与退款'], apis: [/\/admin\/api\/v1\/returns/] },
  { id: 'maison-risk-review', path: '/commerce?tab=risk-review', texts: ['风控复核工作台'], apis: [/\/admin\/api\/v1\/orders\/risk-review/] },
  { id: 'maison-continuity', path: '/commerce?tab=continuity', texts: ['待确认申请'], apis: [/\/api\/v1\/continuity\/pending-requests/] },
  { id: 'maison-products', path: '/oc/products', texts: ['商品与库存管理'], apis: [/\/admin\/api\/v1\/products/] },
  { id: 'maison-customers', path: '/oc/customers', texts: ['客户管理'], apis: [/\/admin\/api\/v1\/customers/] },
  { id: 'maison-campaigns', path: '/oc/campaigns', texts: ['活动管理'], apis: [/\/admin\/api\/v1\/campaigns/] },
  { id: 'maison-stores', path: '/oc/stores', texts: ['门店管理'], apis: [/\/admin\/api\/v1\/stores/] },
  { id: 'maison-policy', path: '/policy', texts: ['当前生效版本', '模拟验证', '版本与发布'], apis: [/\/api\/v1\/policy-releases/] },
  { id: 'maison-trace', path: '/trace', texts: ['交易追踪'] },
  { id: 'maison-devportal-apis', path: '/devportal/apis', texts: ['API 目录'], apis: [/\/api\/v1\/integrations\/adapter-interfaces\/catalog/] },
  { id: 'maison-devportal-events', path: '/devportal/events', texts: ['事件'] },
  { id: 'maison-devportal-grpc', path: '/devportal/grpc', texts: ['gRPC 服务', 'OrderService'] },
  { id: 'maison-devportal-playground', path: '/devportal/playground', texts: ['调试台'] },
  { id: 'maison-oms-adapters', path: '/ic/landscape?tab=oms', texts: ['OMS', '对接 API 清单', '实时可售查询'], apis: [/\/api\/v1\/integrations\/adapters\/oms\/effective/, /\/api\/v1\/integrations\/landscape/] },
  { id: 'maison-payment-adapters', path: '/ic/landscape?tab=adapters&type=payment', texts: ['支付', '对接 API 清单', 'PSP 回调通知'], apis: [/\/api\/v1\/integrations\/adapters\/payment\/effective/] },
  { id: 'maison-runtime-governance', path: '/ic/landscape?tab=runtime', texts: ['运行健康摘要', '适配器健康', '接入就绪'], apis: [/\/api\/v1\/integrations\/landscape/, /\/api\/v1\/integrations\/spokes$/] },
  { id: 'maison-readiness', path: '/dc/readiness', texts: ['外部接入就绪与遥测', '外部同步检查点', '模块开关与就绪', '当前有效权限与 Step-up'], apis: [/\/admin\/api\/v1\/platform\/transformation-readiness/, /\/admin\/api\/v1\/permissions\/effective/] },
  { id: 'maison-audit', path: '/sc/audit', texts: ['审计日志'], apis: [/\/admin\/api\/v1\/audit-logs/] },
  { id: 'maison-config', path: '/sc/configmgmt', texts: ['系统配置'], apis: [/\/api\/v1\/config\/definitions/, /\/api\/v1\/config\/effective-detailed/] },
  { id: 'maison-approvals-gated', path: '/sc/approvals', gated: true },
  { id: 'maison-referentials-gated', path: '/sc/referentials', gated: true },
]

const GROUP_ROUTES = [
  { id: 'group-dashboard', path: '/dashboard', texts: ['快捷入口', '常用功能'], apis: [/\/api\/v1\/workspaces$/] },
  { id: 'group-maisons', path: '/maisons', texts: ['可切换工作空间'] },
  { id: 'group-capabilities', path: '/capabilities', texts: ['平台能力'] },
  { id: 'group-integration-runtime', path: '/ic/landscape', texts: ['运行健康摘要', '适配器健康', '接入就绪'], apis: [/\/api\/v1\/integrations\/landscape/, /\/api\/v1\/integrations\/spokes$/] },
  { id: 'group-infra', path: '/dc/infra', texts: ['基础设施'], apis: [/\/admin\/api\/v1\/health\/infrastructure/] },
  { id: 'group-services', path: '/dc/services', texts: ['BFF', '核心服务'], apis: [/\/admin\/api\/v1\/health\/infrastructure/] },
  { id: 'group-readiness', path: '/dc/readiness', texts: ['外部接入就绪与遥测', '外部同步检查点', '事件一致性与消息健康', '当前有效权限与 Step-up'], apis: [/\/admin\/api\/v1\/platform\/transformation-readiness/, /\/admin\/api\/v1\/permissions\/effective/] },
  { id: 'group-service-catalog', path: '/sc/services', texts: ['运行服务', '业务服务与模块', '历史归档'], apis: [/\/admin\/api\/v1\/services/] },
  { id: 'group-config', path: '/sc/configmgmt', texts: ['系统配置'], apis: [/\/api\/v1\/config\/definitions/] },
  { id: 'group-audit', path: '/sc/audit', texts: ['审计日志'], apis: [/\/admin\/api\/v1\/audit-logs/] },
  { id: 'group-permissions', path: '/sc/permissions', texts: ['当前有效权限', 'MFA 已验证', 'sys_admin'], apis: [/\/admin\/api\/v1\/roles/, /\/admin\/api\/v1\/permissions/, /\/admin\/api\/v1\/permissions\/effective/] },
  { id: 'group-devportal-apis', path: '/devportal/apis', texts: ['API 目录'], apis: [/\/api\/v1\/integrations\/adapter-interfaces\/catalog/] },
  { id: 'group-devportal-events', path: '/devportal/events', texts: ['事件'] },
  { id: 'group-devportal-grpc', path: '/devportal/grpc', texts: ['gRPC 服务'] },
  { id: 'group-devportal-playground', path: '/devportal/playground', texts: ['调试台'] },
  { id: 'group-compliance-gated', path: '/sc/compliance', gated: true },
  { id: 'group-referentials-gated', path: '/sc/referentials', gated: true },
  { id: 'group-approvals-gated', path: '/sc/approvals', gated: true },
  { id: 'group-saga-gated', path: '/sc/saga-management', gated: true },
]

async function sweep(iteration) {
  const startedAt = Date.now()
  const checks = []
  const browser = await chromium.launch({ headless: true, executablePath: chromePath })
  const context = await browser.newContext({ locale: 'zh-CN', viewport: { width: 1440, height: 900 } })
  const page = await context.newPage()
  page.setDefaultTimeout(12000)

  const capture = {
    consoleErrors: [],
    pageErrors: [],
    httpErrors: [],
    responses: [],
  }
  let active = false
  const resetCapture = () => {
    capture.consoleErrors.length = 0
    capture.pageErrors.length = 0
    capture.httpErrors.length = 0
    capture.responses.length = 0
  }
  page.on('console', (msg) => {
    if (active && msg.type() === 'error') capture.consoleErrors.push(msg.text())
  })
  page.on('pageerror', (err) => {
    if (active) capture.pageErrors.push(String(err?.message || err))
  })
  page.on('response', (res) => {
    if (!active) return
    const url = res.url()
    if (!isApiUrl(url)) return
    const row = { status: res.status(), method: res.request().method(), path: apiPath(url) }
    capture.responses.push(row)
    if (row.status >= 400) capture.httpErrors.push(`${row.status} ${row.method} ${row.path}`)
  })

  const record = (check) => {
    checks.push({ ...check, durationMs: check.durationMs ?? 0 })
    const suffix = check.detail ? ` — ${check.detail}` : ''
    const icon = check.status === 'OK' ? 'OK  ' : check.status === 'GATED' ? 'GATE' : 'FAIL'
    console.log(`[monitor] ${icon} ${check.workspace ? `[${check.workspace}] ` : ''}${check.id}: ${check.name}${suffix}`)
  }
  const runCheck = async ({ id, name, workspace = null, fn }) => {
    resetCapture()
    active = true
    const t0 = Date.now()
    try {
      const result = await fn()
      const status = result?.gated ? 'GATED' : 'OK'
      record({
        id, name, workspace, status,
        detail: result?.detail || (result?.gated ? 'module gated by configuration (explicit unavailable state shown)' : 'available'),
        apis: result?.apis || [],
        durationMs: Date.now() - t0,
      })
    } catch (err) {
      const httpErrors = [...new Set(capture.httpErrors)].slice(0, 6)
      const consoleErrors = [...new Set([...capture.consoleErrors, ...capture.pageErrors])].slice(0, 4)
      const detail = [
        String(err?.message || err),
        httpErrors.length ? `http=[${httpErrors.join('; ')}]` : '',
        consoleErrors.length ? `console=[${consoleErrors.join('; ')}]` : '',
      ].filter(Boolean).join(' | ')
      record({
        id, name, workspace, status: 'FAIL',
        detail: detail.slice(0, 600),
        httpErrors, consoleErrors,
        durationMs: Date.now() - t0,
      })
    } finally {
      active = false
    }
  }

  const assertNoPageErrors = () => {
    const httpErrors = [...new Set(capture.httpErrors)]
    if (httpErrors.length) throw new Error(`unexpected API HTTP errors: ${httpErrors.slice(0, 5).join('; ')}`)
    const consoleErrors = [...new Set([...capture.consoleErrors, ...capture.pageErrors])]
    if (consoleErrors.length) throw new Error(`browser console/page errors: ${consoleErrors.slice(0, 3).join('; ')}`)
  }

  const switchWorkspace = async (workspaceId, expectedType) => {
    await page.goto(`${base}/dashboard`, { waitUntil: 'domcontentloaded' })
    await page.locator('#workspace-switcher').waitFor({ timeout: 15000 })
    const current = await page.evaluate(() => localStorage.getItem('current_workspace_id') || '')
    if (current !== workspaceId) {
      const session = page.waitForResponse(
        (res) => res.url().includes(`/workspaces/${encodeURIComponent(workspaceId)}/session`) && res.status() === 200,
        { timeout: 15000 },
      ).catch(() => null)
      await page.locator('#workspace-switcher').selectOption(workspaceId)
      await session
      await page.waitForFunction((id) => localStorage.getItem('current_workspace_id') === id, workspaceId, { timeout: 12000 })
    }
    await page.waitForTimeout(250)
    const info = await page.evaluate(() => {
      const token = localStorage.getItem('access_token')
      let payload = {}
      try {
        payload = JSON.parse(atob((token || '').split('.')[1].replace(/-/g, '+').replace(/_/g, '/')))
      } catch { /* keep empty */ }
      return {
        workspaceId: localStorage.getItem('current_workspace_id'),
        tenant: payload.tenant,
        wsClaim: payload.workspaceId,
        workspaceType: payload.workspaceType || '',
      }
    })
    if (info.workspaceId !== workspaceId || info.wsClaim !== workspaceId) {
      throw new Error(`workspace session mismatch: ${JSON.stringify(info)}`)
    }
    if (expectedType === 'maison' && info.tenant !== 'maison-a') {
      throw new Error(`maison tenant mismatch: ${JSON.stringify(info)}`)
    }
    if (expectedType === 'group' && info.tenant !== 'group') {
      throw new Error(`group tenant mismatch: ${JSON.stringify(info)}`)
    }
    return info
  }

  try {
    // 1) Login through the real login page
    await runCheck({
      id: 'auth-login',
      name: 'login through web UI',
      fn: async () => {
        await page.goto(`${base}/login`, { waitUntil: 'domcontentloaded' })
        await page.locator('input').nth(0).fill(username)
        await page.locator('input').nth(1).fill(password)
        const loginResp = page.waitForResponse(
          (res) => res.url().includes('/admin/api/v1/auth/login') && res.request().method() === 'POST',
          { timeout: 15000 },
        )
        await page.locator('button[type="submit"]').click()
        const res = await loginResp
        if (res.status() !== 200) throw new Error(`login HTTP ${res.status()}`)
        await page.waitForURL(/dashboard/, { timeout: 15000 })
        const sessionRes = await page.waitForResponse(
          (r) => r.url().includes('/session') && r.request().method() === 'POST' && r.status() === 200,
          { timeout: 12000 },
        ).catch(() => null)
        await page.locator('#workspace-switcher').waitFor({ timeout: 12000 })
        assertNoPageErrors()
        return { detail: `authenticated as ${username}${sessionRes ? ', workspace session created' : ''}` }
      },
    })

    // 2) Workspace switch + token-backed scope
    await runCheck({
      id: 'workspace-switch-maison',
      name: 'switch to Maison workspace with server-backed session',
      fn: async () => {
        const info = await switchWorkspace('maison-cartier', 'maison')
        await page.getByText('业务政策').first().waitFor({ timeout: 10000 })
        assertNoPageErrors()
        return { detail: `tenant=${info.tenant} workspace=${info.workspaceId}` }
      },
    })

    const visitRoute = (spec, workspace) => runCheck({
      id: spec.id,
      name: `route ${spec.path}${spec.gated ? ' (gated module)' : ''}`,
      workspace,
      fn: async () => {
        const waits = (spec.apis || []).map((pattern) =>
          page.waitForResponse((res) => pattern.test(res.url()), { timeout: 12000 })
            .then((res) => ({ pattern: String(pattern), status: res.status(), path: apiPath(res.url()).slice(0, 160) }))
            .catch((err) => ({ pattern: String(pattern), error: err?.message || 'timeout' })),
        )
        await page.goto(`${base}${spec.path}`, { waitUntil: 'domcontentloaded' })
        await page.waitForLoadState('networkidle', { timeout: 12000 }).catch(() => {})
        const apiResults = await Promise.all(waits)
        await page.waitForTimeout(250)
        if (page.url().includes('/login')) throw new Error('redirected to login')
        if (spec.gated) {
          await page.getByText('当前部署未启用该治理模块').first().waitFor({ timeout: 6000 }).catch(() => {})
        } else {
          await Promise.all((spec.texts || []).map((text) =>
            page.getByText(text, { exact: false }).first().waitFor({ timeout: 6000 }).catch(() => {}),
          ))
        }
        const bodyText = (await page.locator('body').innerText()).replace(/\s+/g, ' ')
        if (spec.gated) {
          if (!bodyText.includes('当前部署未启用该治理模块')) {
            throw new Error('gated module did not render explicit disabled state')
          }
          assertNoPageErrors()
          return { gated: true, apis: apiResults.map((r) => `${r.status ?? r.error} ${r.path || r.pattern}`) }
        }
        const missing = (spec.texts || []).filter((text) => !bodyText.includes(text))
        if (missing.length) throw new Error(`missing expected UI text: ${missing.join(', ')}`)
        const failedApis = apiResults.filter((r) => r.status !== undefined && (r.status < 200 || r.status >= 300))
        const timedOutApis = apiResults.filter((r) => r.error)
        if (failedApis.length) throw new Error(`expected API non-2xx: ${failedApis.map((r) => `${r.status} ${r.path}`).join('; ')}`)
        if (timedOutApis.length) throw new Error(`expected API not observed: ${timedOutApis.map((r) => r.pattern).join('; ')}`)
        assertNoPageErrors()
        return {
          detail: `texts=${(spec.texts || []).length} api=${apiResults.filter((r) => r.status).length} httpErrors=0`,
          apis: apiResults.map((r) => `${r.status} ${r.path}`),
        }
      },
    })

    const runInteractions = async (workspace) => {
      if (workspace === 'group') {
        await runCheck({
          id: 'group-service-catalog-search',
          name: 'service catalog real search interaction',
          workspace,
          fn: async () => {
            await page.goto(`${base}/sc/services`, { waitUntil: 'domcontentloaded' })
            await page.getByRole('heading', { name: '服务目录', level: 1 }).waitFor({ timeout: 10000 })
            await page.locator('[data-testid="service-block"]').first().waitFor({ timeout: 12000 })
            const searchInput = page.locator('input[type="search"]').first()
            await searchInput.fill('order')
            await page.getByText('订单服务').first().waitFor({ timeout: 12000 })
            assertNoPageErrors()
            return { detail: 'search filtered to 订单服务' }
          },
        })
        return
      }
      await runCheck({
        id: `${workspace}-policy-simulate`,
        name: 'policy simulator evaluate via UI',
        workspace,
        fn: async () => {
          await page.goto(`${base}/policy`, { waitUntil: 'domcontentloaded' })
          await page.locator('#policy-tier').waitFor({ timeout: 10000 })
          await page.locator('#policy-tier').selectOption('gold')
          await page.locator('#policy-sku').fill('RING-001')
          await page.locator('#policy-price').fill('30000')
          const evalResp = page.waitForResponse(
            (res) => /\/api\/v1\/policy-decisions\/evaluate/.test(res.url()) && res.status() === 200,
            { timeout: 12000 },
          )
          await page.getByRole('button', { name: '模拟计算' }).click()
          await evalResp
          await page.getByText(/符合资格|会员折扣|标准定价|政策版本/).first().waitFor({ timeout: 10000 })
          await page.getByRole('tab', { name: '版本与发布' }).click()
          await page.getByText('政策版本生命周期').first().waitFor({ timeout: 10000 })
          assertNoPageErrors()
          return { detail: 'policy-decisions/evaluate 200 + result rendered + releases tab visible' }
        },
      })

      await runCheck({
        id: `${workspace}-sales-reference-picker`,
        name: 'sales workspace real reference options load',
        workspace,
        fn: async () => {
          await page.goto(`${base}/commerce?tab=sales`, { waitUntil: 'domcontentloaded' })
          await page.getByText('当前交易进度').first().waitFor({ timeout: 10000 })
          const customerResp = page.waitForResponse(
            (res) => /\/api\/v1\/reference\/options\/customers/.test(res.url()) && res.status() === 200,
            { timeout: 12000 },
          ).catch(() => null)
          await page.locator('#sales-customer').click()
          const search = page.locator('#sales-customer-search')
          await search.waitFor({ timeout: 10000 })
          await search.fill('SYN-CUST-VIC-1001')
          await page.getByRole('option').filter({ hasText: 'SYN-CUST-VIC-1001' }).first().waitFor({ timeout: 10000 })
          await page.keyboard.press('Escape')
          await customerResp

          const storeResp = page.waitForResponse(
            (res) => /\/api\/v1\/reference\/options\/stores/.test(res.url()) && res.status() === 200,
            { timeout: 12000 },
          ).catch(() => null)
          await page.locator('#sales-store').click()
          const storeSearch = page.locator('#sales-store-search')
          await storeSearch.waitFor({ timeout: 10000 })
          await storeSearch.fill('STORE-WEB-001')
          await page.getByRole('option').filter({ hasText: 'STORE-WEB-001' }).first().waitFor({ timeout: 10000 })
          await page.keyboard.press('Escape')
          await storeResp
          assertNoPageErrors()
          return { detail: 'customer/store reference options loaded from real API' }
        },
      })

      await runCheck({
        id: `${workspace}-orders-search`,
        name: 'orders list + search through UI',
        workspace,
        fn: async () => {
          await page.goto(`${base}/commerce?tab=orders`, { waitUntil: 'domcontentloaded' })
          await page.locator('input[aria-label="按订单号搜索订单"]').waitFor({ timeout: 10000 })
          const searchResp = page.waitForResponse(
            (res) => /\/admin\/api\/v1\/orders\?/.test(res.url()) && res.url().includes('search=ORD') && res.status() === 200,
            { timeout: 12000 },
          )
          await page.locator('input[aria-label="按订单号搜索订单"]').fill('ORD')
          await searchResp
          await page.waitForTimeout(300)
          assertNoPageErrors()
          return { detail: 'orders search request 200 + list re-rendered' }
        },
      })

      await runCheck({
        id: `${workspace}-fapiao-query-validation`,
        name: 'invoice query form validation',
        workspace,
        fn: async () => {
          await page.goto(`${base}/commerce?tab=fapiao`, { waitUntil: 'domcontentloaded' })
          await page.locator('#fapiao-order-no').waitFor({ timeout: 10000 })
          await page.locator('form button[type="submit"]').click()
          await page.getByText('请输入订单号或发票号后再查询。').waitFor({ timeout: 10000 })
          assertNoPageErrors()
          return { detail: 'empty-query validation rendered without backend call' }
        },
      })

      await runCheck({
        id: `${workspace}-oms-effective`,
        name: 'OMS effective binding + interface inventory render',
        workspace,
        fn: async () => {
          const effResp = page.waitForResponse(
            (res) => /\/api\/v1\/integrations\/adapters\/oms\/effective/.test(res.url()) && res.status() === 200,
            { timeout: 12000 },
          )
          await page.goto(`${base}/ic/landscape?tab=oms`, { waitUntil: 'domcontentloaded' })
          await effResp
          await page.getByText('对接 API 清单').first().waitFor({ timeout: 10000 })
          await page.getByText('实时可售查询').first().waitFor({ timeout: 10000 })
          assertNoPageErrors()
          return { detail: 'effective API 200 + interface inventory visible' }
        },
      })

    }

    for (const spec of MAISON_ROUTES) {
      await visitRoute(spec, 'maison')
    }
    await runInteractions('maison')

    await runCheck({
      id: 'workspace-switch-group',
      name: 'switch to Group workspace with server-backed session',
      fn: async () => {
        const info = await switchWorkspace('group-richemont', 'group')
        await page.getByText('系统管理').first().waitFor({ timeout: 10000 })
        assertNoPageErrors()
        return { detail: `tenant=${info.tenant} workspace=${info.workspaceId}` }
      },
    })
    for (const spec of GROUP_ROUTES) {
      await visitRoute(spec, 'group')
    }
    await runInteractions('group')
  } catch (err) {
    record({
      id: 'monitor-fatal',
      name: 'monitor setup/teardown',
      status: 'FAIL',
      detail: String(err?.message || err).slice(0, 500),
      durationMs: 0,
    })
  } finally {
    await browser.close().catch(() => {})
  }

  const summary = {
    total: checks.length,
    ok: checks.filter((c) => c.status === 'OK').length,
    gated: checks.filter((c) => c.status === 'GATED').length,
    failed: checks.filter((c) => c.status === 'FAIL').length,
  }
  const report = {
    generatedAt: nowIso(),
    iteration,
    baseUrl: base,
    durationMs: Date.now() - startedAt,
    summary,
    checks,
  }
  fs.mkdirSync(path.dirname(reportPath), { recursive: true })
  fs.writeFileSync(reportPath, JSON.stringify(report, null, 2))
  console.log(`[monitor] SUMMARY iter=${iteration} total=${summary.total} ok=${summary.ok} gated=${summary.gated} failed=${summary.failed} duration=${report.durationMs}ms report=${reportPath}`)
  return report
}

const continuous = maxIterations <= 0
const intervalMs = (intervalSeconds > 0 ? intervalSeconds : (continuous ? 60 : 0)) * 1000
let stopping = false
process.on('SIGINT', () => { stopping = true })
process.on('SIGTERM', () => { stopping = true })

let iteration = 0
let lastReport = null
while (!stopping && (continuous || iteration < maxIterations)) {
  iteration++
  console.log(`[monitor] sweep=${iteration} base=${base} at=${nowIso()}`)
  lastReport = await sweep(iteration)
  if (lastReport.summary.failed > 0) process.exitCode = 1
  if (stopping || iteration >= maxIterations && !continuous) break
  if (intervalMs > 0) {
    const deadline = Date.now() + intervalMs
    while (!stopping && Date.now() < deadline) {
      await sleep(Math.min(1000, deadline - Date.now()))
    }
  }
}
process.exit(process.exitCode || 0)
