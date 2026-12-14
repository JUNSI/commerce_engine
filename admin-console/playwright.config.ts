import { defineConfig, devices } from '@playwright/test'

export default defineConfig({
  timeout: 60000,
  testDir: './e2e',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 2 : 0,
  workers: process.env.CI ? 1 : undefined,
  reporter: [['html', { outputFolder: 'e2e-report' }], ['list']],
  use: {
    baseURL: 'http://localhost:4173',
    trace: 'on-first-retry',
    screenshot: 'only-on-failure',
    launchOptions: {
      executablePath: '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
    },
  },
  projects: [
    { name: 'setup', testMatch: /.*\.setup\.ts/ },
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'], storageState: 'e2e/.auth/ops.json' },
      dependencies: ['setup'],
    },
    {
      name: 'chromium-components',
      metadata: { coverage: 'Standalone component tests; synthetic data; no backend or IAM' },
      testMatch: /.*\.component\.spec\.ts/,
      use: { ...devices['Desktop Chrome'] },
    },
  ],
  // webServer is started manually for local testing
  // webServer: {
  //   command: 'npm run preview',
  //   url: 'http://localhost:4173',
  //   reuseExistingServer: !process.env.CI,
  // },
})
