import { test, expect } from '@playwright/test'
const BASE_URL = 'http://localhost:5173'
import { threeStepPending, rejectedChain, sodBlockedChain, escalatedChain } from '../fixtures/approval-chain.fixture'

test.describe('ApprovalChainViewer component', () => {
  test.skip('renders pending chain with correct current step and ARIA', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate((props) => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
      // Expose fixture data for component rendering
      ;(window as any).__APPROVAL_CHAIN_PROPS__ = props
    }, threeStepPending)
    await page.goto(`${BASE_URL}/sc/approvals`)
    await page.waitForTimeout(800)

    // ARIA: region role and list structure
    const region = page.locator('[role="region"][aria-label*="Approval chain"]')
    await expect(region).toBeVisible()
    const list = region.locator('[role="list"]')
    await expect(list).toBeVisible()

    // ARIA: listitem count matches steps
    const items = list.locator('[role="listitem"]')
    await expect(items).toHaveCount(3)

    // ARIA: current step has aria-current="step"
    const currentItem = items.nth(1)
    await expect(currentItem).toHaveAttribute('aria-current', 'step')

    // Status labels
    await expect(page.locator('text=Approved')).toBeVisible()
    await expect(page.locator('text=Awaiting').nth(0)).toBeVisible()
  })

  test.skip('rejected step shows rejection reason and Rejected badge', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate((props) => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
      ;(window as any).__APPROVAL_CHAIN_PROPS__ = props
    }, rejectedChain)
    await page.goto(`${BASE_URL}/sc/approvals`)
    await page.waitForTimeout(800)

    // Rejected badge visible
    await expect(page.locator('text=Rejected').first()).toBeVisible()

    // Rejection reason displayed with correct ID linkage
    const reasonText = page.locator('text=Missing encryption at rest')
    await expect(reasonText).toBeVisible()

    // ARIA: aria-describedby points to rejection reason
    const rejectedItem = page.locator('[role="listitem"]').nth(1)
    const describedBy = await rejectedItem.getAttribute('aria-describedby')
    expect(describedBy).toMatch(/^rejection-/)
  })

  test.skip('SoD blocked reason only appears on blocked step', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate((props) => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
      ;(window as any).__APPROVAL_CHAIN_PROPS__ = props
    }, sodBlockedChain)
    await page.goto(`${BASE_URL}/sc/approvals`)
    await page.waitForTimeout(800)

    // SoD reason visible on blocked step
    await expect(page.locator('text=Same person cannot review their own change')).toBeVisible()

    // Only one SoD blocked label
    await expect(page.locator('text=SoD blocked')).toHaveCount(1)

    // Other steps do not show SoD blocked
    const items = page.locator('[role="listitem"]')
    await expect(items).toHaveCount(3)
  })

  test.skip('old state disappears when switching input props', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate((props) => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
      ;(window as any).__APPROVAL_CHAIN_PROPS__ = props
    }, threeStepPending)
    await page.goto(`${BASE_URL}/sc/approvals`)
    await page.waitForTimeout(800)

    // Verify initial state
    await expect(page.locator('text=Alice')).toBeVisible()

    // Switch to rejected chain
    await page.evaluate((props) => {
      ;(window as any).__APPROVAL_CHAIN_PROPS__ = props
    }, rejectedChain)
    await page.reload()
    await page.waitForTimeout(800)

    // Old state (Alice) should be gone, new state (Bob/Carol) present
    await expect(page.locator('text=Alice')).not.toBeVisible()
    await expect(page.locator('text=Bob')).toBeVisible()
    await expect(page.locator('text=Carol')).toBeVisible()
    await expect(page.locator('text=Rejected').first()).toBeVisible()
  })

  test.skip('escalated status renders correctly', async ({ page }) => {
    await page.goto(`${BASE_URL}/login`)
    await page.evaluate((props) => {
      const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
      localStorage.setItem('access_token', token)
      localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
      localStorage.setItem('user_id', 'ops')
      ;(window as any).__APPROVAL_CHAIN_PROPS__ = props
    }, escalatedChain)
    await page.goto(`${BASE_URL}/sc/approvals`)
    await page.waitForTimeout(800)

    const items = page.locator('[role="listitem"]')
    await expect(items.nth(1)).toHaveAttribute('aria-label', /escalated/)
  })
})
