import { defineConfig, devices } from '@playwright/test'

// The end-to-end tests: the web interface in a real browser, against a real server. The global
// setup starts the server, the database, the storage and the web interface in Docker, and makes
// a few simulations every test can look at; see e2e/global-setup.ts. Run them with "pnpm e2e".
//
// This file is read again by every worker after the global setup, so the address that set up
// in E2E_BASE_URL is the one the tests go to.

export default defineConfig({
  testDir: './e2e',
  globalSetup: './e2e/global-setup.ts',
  // A test may wait for a simulation to run.
  timeout: 90_000,
  expect: { timeout: 10_000 },
  fullyParallel: true,
  // The server runs a few simulations at the same time, not more.
  workers: 2,
  forbidOnly: Boolean(process.env.CI),
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: process.env.E2E_BASE_URL,
    // Numbers and times are written in the browser's language, which the tests expect to be this.
    locale: 'en-US',
    trace: 'retain-on-failure',
  },
  projects: [
    {
      name: 'chromium',
      testIgnore: /restart\.spec\.ts$/,
      use: { ...devices['Desktop Chrome'] },
    },
    // Stops the server while a page is open, which no other test may see: on its own, after all
    // the others are done.
    {
      name: 'restart',
      testMatch: /restart\.spec\.ts$/,
      dependencies: ['chromium'],
      use: { ...devices['Desktop Chrome'] },
    },
  ],
})
