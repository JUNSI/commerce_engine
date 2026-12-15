import { test, expect } from '@playwright/test'
const BASE_URL = 'http://localhost:5173'
import { threeStepPending, rejectedChain, sodBlockedChain, escalatedChain, switchedChain } from '../fixtures/approval-chain.fixture'

async function loginAndSetProps(page: any, props: any) {
  await page.goto(`${BASE_URL}/login`)
  await page.evaluate((p: any) => {
    const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
    localStorage.setItem('user_id', 'ops')
    localStorage.setItem('__test_approval_chain_props__', JSON.stringify(p))
  }, props)
}

test.describe('ApprovalChainViewer component', () => {
  test('renders pending chain with correct current step and ARIA', async ({ page }) => {
    await loginAndSetProps(page, threeStepPending)
    await page.goto(`${BASE_URL}/test/approval-chain`)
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

    // Step 1 is approved (actor Alice visible); Step 2 is current and pending (Awaiting badge)
    await expect(page.locator('text=Alice').first()).toBeVisible()
    await expect(page.locator('text=Awaiting').first()).toBeVisible()
  })

  test('rejected step shows rejection reason and Rejected badge', async ({ page }) => {
    await loginAndSetProps(page, rejectedChain)
    await page.goto(`${BASE_URL}/test/approval-chain`)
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

  test('SoD blocked reason only appears on blocked step', async ({ page }) => {
    await loginAndSetProps(page, sodBlockedChain)
    await page.goto(`${BASE_URL}/test/approval-chain`)
    await page.waitForTimeout(800)

    // SoD reason visible on blocked step
    await expect(page.locator('text=Same person cannot review their own change')).toBeVisible()

    // Only one SoD blocked label
    await expect(page.locator('text=SoD blocked')).toHaveCount(1)

    // Other steps do not show SoD blocked
    const items = page.locator('[role="listitem"]')
    await expect(items).toHaveCount(3)
  })

  test('old state disappears when switching input props', async ({ page }) => {
    await loginAndSetProps(page, threeStepPending)
    await page.goto(`${BASE_URL}/test/approval-chain`)
    await page.waitForTimeout(800)

    // Verify initial state
    await expect(page.locator('text=Alice').first()).toBeVisible()

    // Switch to rejected chain via localStorage and reload
    await page.evaluate((props) => {
      localStorage.setItem('__test_approval_chain_props__', JSON.stringify(props))
    }, switchedChain)
    await page.reload()
    await page.waitForTimeout(800)

    // Old state (Alice from initial chain) should be gone
    // Note: first chain had Alice in step 1; switched chain has Carol in step 1
    await expect(page.locator('text=Alice')).not.toBeVisible()
    await expect(page.locator('text=Carol')).toBeVisible()
    await expect(page.locator('text=Bob').first()).toBeVisible()
    await expect(page.locator('text=Rejected').first()).toBeVisible()
  })

  test('escalated status renders correctly', async ({ page }) => {
    await loginAndSetProps(page, escalatedChain)
    await page.goto(`${BASE_URL}/test/approval-chain`)
    await page.waitForTimeout(800)

    const items = page.locator('[role="listitem"]')
    await expect(items).toHaveCount(3)

    // Escalated step has correct aria-label
    const escalatedItem = items.nth(1)
    const ariaLabel = await escalatedItem.getAttribute('aria-label')
    expect(ariaLabel).toMatch(/escalated/)
  })
})
