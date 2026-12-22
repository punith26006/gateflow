import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './tests',
  outputDir: process.env.GATEFLOW_TEST_OUTPUT ?? 'test-results',
  workers: 1,
  timeout: 115_000,
  use: {
    baseURL: process.env.GATEFLOW_DASHBOARD_URL ?? 'http://127.0.0.1:3001',
    channel: process.env.PLAYWRIGHT_CHANNEL || undefined,
    viewport: { width: 1366, height: 860 },
    trace: 'off',
    video: process.env.GATEFLOW_VIDEO === '1' ? 'on' : 'off',
  },
})
