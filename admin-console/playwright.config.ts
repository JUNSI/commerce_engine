import { defineConfig, devices } from '@playwright/test'

const baseURL = 'http://127.0.0.1:5173'

export default defineConfig({
  timeout: 60000,
  testDir: './e2e',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 2 : 0,
  workers: process.env.CI ? 1 : 2,
  outputDir: '.cache/playwright-results',
  reporter: [['html', { outputFolder: '.cache/playwright-report', open: 'never' }], ['list']],
  metadata: { coverage: 'UI only: built-in demo login and explicitly unavailable backend fixture' },
  use: {
    baseURL,
    locale: 'en-US',
    // Optional standard Playwright channel for local hosts; CI defaults to the pinned managed Chromium.
    channel: process.env.PLAYWRIGHT_CHANNEL,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [
    { name: 'setup', testMatch: /.*\.setup\.ts/ },
    {
      name: 'chromium-ui',
      testMatch: /.*\.spec\.ts/,
      testIgnore: /.*\.component\.spec\.ts/,
      use: { ...devices['Desktop Chrome'] },
      dependencies: ['setup'],
    },
    {
      name: 'chromium-components',
      metadata: { coverage: 'Standalone ApprovalChainViewer component; synthetic data; no backend or IAM' },
      testMatch: /.*\.component\.spec\.ts/,
      use: { ...devices['Desktop Chrome'] },
    },
  ],
  webServer: {
    command: 'npm run dev -- --host 127.0.0.1 --port 5173',
    url: baseURL,
    reuseExistingServer: false,
    env: { VITE_API_BASE: baseURL },
  },
})
