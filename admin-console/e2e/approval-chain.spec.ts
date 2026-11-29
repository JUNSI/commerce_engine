import { test, expect, authState } from './support/ui-fixture'

test.use({ storageState: authState('ops_lead') })

// Page-shell coverage only: no approval request is submitted or mocked as success.
test('Approval page loads for ops_lead [UI only]', async ({ page }) => {
  await page.goto('/sc/approvals')
  await expect(page.getByText('Approval Tickets')).toBeVisible()
})
