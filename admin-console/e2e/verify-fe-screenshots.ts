import { chromium } from '@playwright/test'

async function setAuth(page: any) {
  await page.evaluate(() => {
    const token = btoa(JSON.stringify({ sub: 'test-admin', roles: ['sys_admin'], iat: Date.now(), exp: Date.now() + 3600000 }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
    localStorage.setItem('user_id', 'test-admin')
    localStorage.setItem('last_activity', String(Date.now()))
  })
}

async function captureScreenshots() {
  const browser = await chromium.launch()
  const context = await browser.newContext({ viewport: { width: 1440, height: 900 } })
  const page = await context.newPage()

  // Login via UI
  await page.goto('http://localhost:5177/login')
  await page.waitForLoadState('networkidle')
  await page.getByPlaceholder('Enter username').fill('ops')
  await page.getByPlaceholder('Enter password').fill('any')
  await page.getByRole('button', { name: 'Sign In' }).click()
  await page.waitForURL(/^(?!.*login).*$/, { timeout: 10000 })
  console.log('After login, URL:', page.url())

  const screenshots: { name: string; path: string }[] = []

  // Dashboard with new menu items
  await setAuth(page)
  await page.goto('http://localhost:5177/dashboard')
  await page.waitForTimeout(2500)
  console.log('Dashboard URL:', page.url(), 'title:', await page.title())
  await page.screenshot({ path: 'e2e/screenshots/fe-dashboard-menu.png', fullPage: false })
  screenshots.push({ name: 'Dashboard (Menu)', path: 'e2e/screenshots/fe-dashboard-menu.png' })

  // Workspace page
  await setAuth(page)
  await page.goto('http://localhost:5177/workspace')
  await page.waitForTimeout(2500)
  console.log('Workspace URL:', page.url())
  await page.screenshot({ path: 'e2e/screenshots/fe-workspace.png', fullPage: true })
  screenshots.push({ name: 'Workspace', path: 'e2e/screenshots/fe-workspace.png' })

  // Policy page
  await setAuth(page)
  await page.goto('http://localhost:5177/policy')
  await page.waitForTimeout(2500)
  console.log('Policy URL:', page.url())
  await page.screenshot({ path: 'e2e/screenshots/fe-policy.png', fullPage: true })
  screenshots.push({ name: 'Policy Simulator', path: 'e2e/screenshots/fe-policy.png' })

  // Trace page
  await setAuth(page)
  await page.goto('http://localhost:5177/trace')
  await page.waitForTimeout(2500)
  console.log('Trace URL:', page.url())
  await page.screenshot({ path: 'e2e/screenshots/fe-trace.png', fullPage: true })
  screenshots.push({ name: 'Transaction Trace', path: 'e2e/screenshots/fe-trace.png' })

  // Integration Landscape (FE-04)
  await setAuth(page)
  await page.goto('http://localhost:5177/ic/landscape')
  await page.waitForTimeout(2500)
  console.log('Landscape URL:', page.url())
  await page.screenshot({ path: 'e2e/screenshots/fe-landscape.png', fullPage: true })
  screenshots.push({ name: 'Integration Landscape', path: 'e2e/screenshots/fe-landscape.png' })

  await browser.close()

  console.log('Screenshots captured:')
  screenshots.forEach((s) => console.log(`  - ${s.name}: ${s.path}`))
}

captureScreenshots().catch(console.error)
