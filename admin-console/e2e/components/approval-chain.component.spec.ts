import { test, expect } from '@playwright/test'
import { installMockPlatform } from '../support/mockApi'

async function loginIfNeeded(page: any) {
  await page.goto('/login')
  await page.evaluate(() => {
    const token = btoa(JSON.stringify({ sub: 'ops', roles: ['sys_admin'], iat: Date.now() }))
    localStorage.setItem('access_token', token)
    localStorage.setItem('user_roles', JSON.stringify(['sys_admin']))
    localStorage.setItem('user_id', 'ops')
  })
}

async function gotoTestPage(page: any) {
  await installMockPlatform(page)
  await loginIfNeeded(page)
  await page.goto('/test/approval-chain')
  await page.waitForSelector('[data-testid="fixture-select"]')
}

async function selectFixture(page: any, key: string) {
  await page.locator('[data-testid="fixture-select"]').selectOption(key)
  // Allow React re-render to complete
  await page.waitForTimeout(300)
}

test.describe('ApprovalChainViewer component', () => {
  test('renders pending chain with correct current step and ARIA', async ({ page }) => {
    await gotoTestPage(page)
    await selectFixture(page, 'pending')

    const viewer = page.locator('[data-testid="primary-instance"]')

    // ARIA: region role and list structure
    const region = viewer.locator('[role="region"][aria-label*="Approval chain"]')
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
    await expect(viewer.locator('text=Alice').first()).toBeVisible()
    await expect(viewer.locator('text=Awaiting').first()).toBeVisible()
  })

  test('rejected step shows rejection reason and Rejected badge', async ({ page }) => {
    await gotoTestPage(page)
    await selectFixture(page, 'rejected')

    const viewer = page.locator('[data-testid="primary-instance"]')

    // Rejected badge visible
    await expect(viewer.locator('text=Rejected').first()).toBeVisible()

    // Rejection reason displayed with correct ID linkage
    const reasonText = viewer.locator('text=Missing encryption at rest')
    await expect(reasonText).toBeVisible()

    // ARIA: aria-describedby points to rejection reason
    const rejectedItem = viewer.locator('[role="listitem"]').nth(1)
    const describedBy = await rejectedItem.getAttribute('aria-describedby')
    expect(describedBy).toBeTruthy()

    // Verify the described element exists and contains the rejection text
    const reasonElement = page.locator(`[id="${describedBy}"]`)
    await expect(reasonElement).toContainText('Missing encryption at rest')
  })

  test('SoD blocked reason only appears on blocked step', async ({ page }) => {
    await gotoTestPage(page)
    await selectFixture(page, 'sod')

    const viewer = page.locator('[data-testid="primary-instance"]')

    // SoD reason visible on blocked step
    await expect(viewer.locator('text=Same person cannot review their own change')).toBeVisible()

    // Only one SoD blocked label inside the component
    await expect(viewer.locator('text=SoD blocked')).toHaveCount(1)

    // Other steps do not show SoD blocked
    const items = viewer.locator('[role="listitem"]')
    await expect(items).toHaveCount(3)
  })

  test('old state disappears when switching input props without reload', async ({ page }) => {
    await gotoTestPage(page)
    await selectFixture(page, 'pending')

    const viewer = page.locator('[data-testid="primary-instance"]')

    // Verify initial state
    await expect(viewer.locator('text=Alice').first()).toBeVisible()

    // Switch to rejected chain via select (no page reload)
    await selectFixture(page, 'switched')

    // Old state (Alice from initial chain) should be gone
    // Note: first chain had Alice in step 1; switched chain has Carol in step 1
    await expect(viewer.locator('text=Alice')).not.toBeVisible()
    await expect(viewer.locator('text=Carol')).toBeVisible()
    await expect(viewer.locator('text=Bob').first()).toBeVisible()
    await expect(viewer.locator('text=Rejected').first()).toBeVisible()
  })

  test('escalated status renders correctly', async ({ page }) => {
    await gotoTestPage(page)
    await selectFixture(page, 'escalated')

    const viewer = page.locator('[data-testid="primary-instance"]')
    const items = viewer.locator('[role="listitem"]')
    await expect(items).toHaveCount(3)

    // Escalated step has correct aria-label
    const escalatedItem = items.nth(1)
    const ariaLabel = await escalatedItem.getAttribute('aria-label')
    expect(ariaLabel).toMatch(/escalated/)
  })

  test('multiple instances with same chainId render independently', async ({ page }) => {
    await gotoTestPage(page)
    await selectFixture(page, 'duplicate')

    // Primary instance: Alice approved in step 1, Bob rejected in step 2
    const primary = page.locator('[data-testid="primary-instance"]')
    await expect(primary.locator('text=Alice').first()).toBeVisible()
    await expect(primary.locator('text=Bob').first()).toBeVisible()
    await expect(primary.locator('text=Rejected').first()).toBeVisible()

    // Secondary instance: same chainId, Carol approved in step 1, Dave rejected in step 2
    const secondary = page.locator('[data-testid="secondary-instance"]')
    await expect(secondary.locator('text=Carol').first()).toBeVisible()
    await expect(secondary.locator('text=Dave').first()).toBeVisible()
    await expect(secondary.locator('text=Rejected').first()).toBeVisible()
    await expect(secondary.locator('text=Second duplicate rejection').first()).toBeVisible()

    // Secondary should NOT have Bob (he is only in primary)
    await expect(secondary.locator('text=Bob')).not.toBeVisible()

    // Primary should NOT have Dave (he is only in secondary)
    await expect(primary.locator('text=Dave')).not.toBeVisible()

    // Verify rejection IDs are globally unique and point to correct instance text.
    // Both instances share chainId + step.id (CHAIN-DUP + s2), so without an
    // instance prefix the IDs would collide. React useId() guarantees uniqueness.
    const primaryRejectedItem = primary.locator('[role="listitem"]').nth(1)
    const primaryDescribedBy = await primaryRejectedItem.getAttribute('aria-describedby')
    expect(primaryDescribedBy).toMatch(/rejection-CHAIN-DUP-s2$/)
    const primaryReason = page.locator(`[id="${primaryDescribedBy}"]`)
    await expect(primaryReason).toHaveText('Reason: First duplicate rejection')

    const secondaryRejectedItem = secondary.locator('[role="listitem"]').nth(1)
    const secondaryDescribedBy = await secondaryRejectedItem.getAttribute('aria-describedby')
    expect(secondaryDescribedBy).toMatch(/rejection-CHAIN-DUP-s2$/)
    const secondaryReason = page.locator(`[id="${secondaryDescribedBy}"]`)
    await expect(secondaryReason).toHaveText('Reason: Second duplicate rejection')

    // Ensure the two rejection IDs are different (instance prefix makes them unique)
    expect(primaryDescribedBy).not.toBe(secondaryDescribedBy)
  })

  test('chinese content renders correctly', async ({ page }) => {
    await gotoTestPage(page)
    await selectFixture(page, 'chinese')

    const viewer = page.locator('[data-testid="primary-instance"]')

    // Chinese role names visible
    await expect(viewer.locator('text=初审').first()).toBeVisible()
    await expect(viewer.locator('text=合规检查').first()).toBeVisible()
    await expect(viewer.locator('text=最终审批').first()).toBeVisible()

    // Chinese actor names visible
    await expect(viewer.locator('text=张三').first()).toBeVisible()
    await expect(viewer.locator('text=李四').first()).toBeVisible()

    // Chinese rejection reason visible
    await expect(viewer.locator('text=缺少静态加密').first()).toBeVisible()

    // Rejected badge still present
    await expect(viewer.locator('text=Rejected').first()).toBeVisible()
  })
})
