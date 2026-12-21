import { test, expect } from '@playwright/test'
import { installMockPlatform, loginAsMock } from '../support/mockApi'

test.describe('Standard admin sidebar shell and typography', () => {
  test('renders left navigation, breadcrumb top bar, serious font stacks and local-only font assets', async ({ page }) => {
    const fontRequests: string[] = []
    page.on('request', (request) => {
      if (request.url().includes('/fonts/') || request.url().includes('fonts.googleapis') || request.url().includes('fonts.gstatic')) {
        fontRequests.push(request.url())
      }
    })

    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/dashboard')
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Welcome back')

    const sidebar = page.getByTestId('side-nav')
    await expect(sidebar).toBeVisible()
    await expect(sidebar.locator('nav[aria-label="Navigation"]')).toBeVisible()
    await expect(page.locator('header nav[aria-label="Breadcrumb"]')).toContainText('Cartier Maison')
    await expect(page.locator('header nav[aria-label="Breadcrumb"]')).toContainText('Overview')
    await expect(page.locator('header nav[aria-label="Navigation"]')).toHaveCount(0)
    await expect(page.locator('header').getByRole('link', { name: 'Get support' })).toBeVisible()
    await expect(page.getByTestId('side-nav').getByRole('link', { name: 'Get support' })).toHaveCount(0)
    await expect(page.locator('header').getByRole('link', { name: 'My tasks' })).toHaveCount(0)
    await expect(page.locator('header').getByRole('link', { name: 'My favourites' })).toHaveCount(0)

    const metrics = await page.evaluate(async () => {
      await Promise.all([
        document.fonts.load('400 14px "IBM Plex Sans"', 'Commerce Engine'),
        document.fonts.load('600 14px "IBM Plex Sans"', 'Commerce Engine'),
        document.fonts.load('600 36px "Source Serif 4"', 'Welcome back'),
      ])
      await document.fonts.ready
      const aside = document.querySelector('[data-testid="side-nav"]') as HTMLElement
      const header = document.querySelector('header') as HTMLElement
      const h1 = document.querySelector('main h1') as HTMLElement
      const panelTitle = document.querySelector('main h2') as HTMLElement
      const loadedFonts = Array.from(document.fonts)
        .filter((font) => font.status === 'loaded')
        .map((font) => `${font.family}:${font.weight}`)
      return {
        sidebarWidth: aside.getBoundingClientRect().width,
        topbarHeight: header.getBoundingClientRect().height,
        bodyFont: getComputedStyle(document.body).fontFamily,
        h1Font: h1 ? getComputedStyle(h1).fontFamily : '',
        h1Weight: h1 ? getComputedStyle(h1).fontWeight : '',
        panelTitleFont: panelTitle ? getComputedStyle(panelTitle).fontFamily : '',
        panelTitleColor: panelTitle ? getComputedStyle(panelTitle).color : '',
        loadedFonts,
      }
    })

    expect(metrics.sidebarWidth).toBeGreaterThanOrEqual(244)
    expect(metrics.sidebarWidth).toBeLessThanOrEqual(252)
    expect(metrics.topbarHeight).toBe(64)
    expect(metrics.bodyFont).toContain('IBM Plex Sans')
    expect(metrics.bodyFont).not.toContain('Iowan Old Style')
    expect(metrics.bodyFont).not.toContain('Baskerville')
    expect(metrics.h1Font).toContain('Source Serif 4')
    expect(metrics.h1Weight).toBe('600')
    expect(metrics.panelTitleFont).toContain('IBM Plex Sans')
    expect(metrics.panelTitleColor).toBe('rgb(27, 40, 54)')
    expect(metrics.loadedFonts).toEqual(expect.arrayContaining(['Source Serif 4:600']))
    expect(metrics.loadedFonts.some((font) => font.startsWith('IBM Plex Sans:'))).toBe(true)

    expect(fontRequests.length).toBeGreaterThan(0)
    expect(fontRequests.every((url) => url.startsWith('http://localhost:4173/fonts/'))).toBe(true)

    // Transaction Management expands in the left sidebar (no duplicate in-page tab bar)
    const nav = sidebar.locator('nav[aria-label="Navigation"]')
    await expect(nav).toHaveClass(/no-scrollbar/)
    const tradeButton = nav.getByRole('button', { name: 'Transaction Management' })
    await expect(tradeButton).toHaveAttribute('aria-expanded', 'false')
    await tradeButton.click()
    await expect(tradeButton).toHaveAttribute('aria-expanded', 'true')
    await expect(nav.getByRole('link', { name: 'Sales Workspace' })).toBeVisible()
    await expect(nav.getByRole('link', { name: 'Order Management' })).toBeVisible()
    await expect(nav.getByRole('link', { name: 'Pending Requests' })).toBeVisible()
    await expect(sidebar.locator('#nav-section-commerce')).toHaveClass(/bg-sidebar-alt\/75/)
  })

  test('sidebar collapse persists, switches to icon rail and rail flyout navigates', async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 })
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/dashboard')

    const sidebar = page.getByTestId('side-nav')
    await expect(sidebar).toBeVisible()
    await expect(page.locator('header').getByRole('button', { name: 'Collapse navigation' })).toBeVisible()
    await expect(sidebar.getByRole('button', { name: 'Collapse navigation' })).toHaveCount(0)
    await page.getByRole('button', { name: 'Collapse navigation' }).click()
    await expect(page.getByRole('button', { name: 'Expand navigation' })).toBeVisible()
    expect(await page.evaluate(() => localStorage.getItem('ce:ui.sidebar.collapsed'))).toBe('true')
    await expect.poll(async () => sidebar.evaluate((el) => Math.round(el.getBoundingClientRect().width))).toBeLessThanOrEqual(76)
    // Desktop workspace switcher stays in the DOM for state sync while the rail shows an icon popover trigger
    await expect(page.locator('#workspace-switcher')).toHaveCount(1)
    await expect(sidebar.getByRole('button', { name: 'Select Workspace' })).toBeVisible()

    await page.reload()
    await expect(page.getByTestId('side-nav')).toBeVisible()
    await expect.poll(async () => page.getByTestId('side-nav').evaluate((el) => Math.round(el.getBoundingClientRect().width))).toBeLessThanOrEqual(76)

    const nav = page.getByTestId('side-nav').locator('nav[aria-label="Navigation"]')
    await nav.getByRole('button', { name: 'Transaction Management' }).click()
    const flyout = page.getByRole('menu', { name: 'Transaction Management' })
    await expect(flyout).toBeVisible()
    await flyout.getByRole('menuitem', { name: 'Order Management' }).click()
    await expect(page).toHaveURL(/\/commerce\?tab=orders/)
    await expect(page.getByRole('menu', { name: 'Transaction Management' })).toHaveCount(0)

    await page.getByRole('button', { name: 'Expand navigation' }).click()
    await expect(page.locator('#workspace-switcher')).toBeVisible()
    await expect.poll(async () => page.getByTestId('side-nav').evaluate((el) => Math.round(el.getBoundingClientRect().width))).toBeGreaterThanOrEqual(244)
  })

  test('mobile hides the desktop sidebar and exposes the drawer with focus restoration', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 })
    await installMockPlatform(page)
    await loginAsMock(page, 'sys_admin', 'maison-cartier')
    await page.goto('/dashboard')

    await expect(page.getByTestId('side-nav')).toBeHidden()
    await page.getByTestId('mobile-menu-button').click()
    const drawer = page.getByRole('dialog', { name: 'Mobile navigation' })
    await expect(drawer).toBeVisible()
    await expect(drawer.getByRole('button', { name: 'Close' })).toBeFocused()
    await expect(drawer.getByRole('link', { name: 'Sales Workspace' })).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(drawer).toHaveCount(0)
    await expect(page.getByTestId('mobile-menu-button')).toBeFocused()
  })
})
