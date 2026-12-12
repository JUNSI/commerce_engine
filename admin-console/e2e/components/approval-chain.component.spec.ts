import { test, expect } from '@playwright/test'

const fixture = '/e2e/fixtures/approval-chain.html'

// Import the real production component via a dev-server fixture.
// These checks establish only DOM/interaction/ARIA behavior. The synthetic fixture
// is not a server audit event, permission check or customer integration.
test.beforeEach(async ({ page }, testInfo) => {
  testInfo.annotations.push({ type: 'coverage', description: 'Standalone real ApprovalChainViewer component; synthetic data; no backend or IAM' })
  await page.route('**/admin/api/**', route => route.abort())
})

test('renders all steps with correct status icons and ARIA labels', async ({ page }) => {
  await page.goto(fixture)
  const list = page.getByRole('list', { name: 'Approval chain steps', exact: true })
  await expect(list).toBeVisible()

  const items = list.getByRole('listitem')
  await expect(items).toHaveCount(3)

  // Step 1: approved
  const step1 = items.nth(0)
  await expect(step1.getByLabel('Approved', { exact: true })).toBeVisible()
  await expect(step1.getByText('Step 1: CS Lead', { exact: false })).toBeVisible()
  await expect(step1.getByText('Alice', { exact: true })).toBeVisible()

  // Step 2: pending + SoD blocked
  const step2 = items.nth(1)
  await expect(step2.getByLabel('Pending', { exact: true })).toBeVisible()
  await expect(step2.getByText('Step 2: Ops Manager', { exact: false })).toBeVisible()
  await expect(step2.getByText('SoD blocked', { exact: true })).toBeVisible()
  await expect(step2.getByText('Requester cannot approve own request', { exact: true })).toBeVisible()

  // Step 3: escalated
  const step3 = items.nth(2)
  await expect(step3.getByLabel('Escalated', { exact: true })).toBeVisible()
  await expect(step3.getByText('Step 3: Finance Director', { exact: false })).toBeVisible()
})

test('SoD blocked reason appears only on correct step', async ({ page }) => {
  await page.goto(fixture)
  const items = page.getByRole('listitem')

  await expect(items.nth(0).getByText('SoD blocked', { exact: true })).not.toBeVisible()
  await expect(items.nth(1).getByText('SoD blocked', { exact: true })).toBeVisible()
  await expect(items.nth(1).getByText('Requester cannot approve own request', { exact: true })).toBeVisible()
  await expect(items.nth(2).getByText('SoD blocked', { exact: true })).not.toBeVisible()
})

test('current step is visually distinguished and has aria-current', async ({ page }) => {
  await page.goto(fixture)
  const items = page.getByRole('listitem')

  // Default current step is index 1 (Step 2)
  const step2 = items.nth(1)
  await expect(step2).toHaveAttribute('aria-current', 'step')
  await expect(step2.getByText('Awaiting', { exact: true })).toBeVisible()

  // Step 1 (approved) should not have aria-current=step
  await expect(items.nth(0)).not.toHaveAttribute('aria-current', 'step')
  // Step 3 (future) should not have aria-current=step
  await expect(items.nth(2)).not.toHaveAttribute('aria-current', 'step')
})

test('approved step does not show as actively effective', async ({ page }) => {
  await page.goto(fixture)
  const step1 = page.getByRole('listitem').nth(0)
  // Approved step should not contain "已生效" or "effective" wording
  await expect(step1.getByText(/已生效|effective|active/i)).not.toBeVisible()
  // It should show the approved status label
  await expect(step1.getByLabel('Approved', { exact: true })).toBeVisible()
})

test('old state disappears when props change', async ({ page }) => {
  await page.goto(fixture)
  const list = page.getByRole('list', { name: 'Approval chain steps', exact: true })
  const items = list.getByRole('listitem')

  // Initial: current step is index 1 (Step 2)
  await expect(items).toHaveCount(3)
  await expect(items.nth(1)).toHaveAttribute('aria-current', 'step')
  await expect(items.nth(1).getByText('Awaiting', { exact: true })).toBeVisible()
  await expect(items.nth(0)).not.toHaveAttribute('aria-current', 'step')

  // Click "Step 1" to change currentStepIndex prop from 1 to 0
  await page.locator('button:has-text("Step 1")').click()

  // After prop change: Step 1 becomes current, old state on Step 2 disappears
  await expect(items.nth(0)).toHaveAttribute('aria-current', 'step')
  await expect(items.nth(1)).not.toHaveAttribute('aria-current', 'step')
  await expect(items.nth(1).getByText('Awaiting', { exact: true })).not.toBeVisible()
})

test('ARIA list structure is correct', async ({ page }) => {
  await page.goto(fixture)
  const list = page.getByRole('list', { name: 'Approval chain steps', exact: true })
  await expect(list).toBeVisible()

  const items = list.getByRole('listitem')
  await expect(items).toHaveCount(3)

  // Each step should have a status icon with aria-label
  await expect(items.nth(0).getByLabel('Approved')).toBeVisible()
  await expect(items.nth(1).getByLabel('Pending')).toBeVisible()
  await expect(items.nth(2).getByLabel('Escalated')).toBeVisible()
})
