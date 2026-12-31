import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.e2e.ts',
  workers: 1,
  timeout: 150000,
  expect: { timeout: 30000 },
  use: {
    baseURL: process.env.TEST_WEB_URL ?? 'http://127.0.0.1:4178',
    launchOptions: { executablePath: process.env.CHROMIUM_PATH },
    viewport: { width: 1440, height: 1000 },
  },
  webServer: process.env.TEST_WEB_URL ? undefined : {
    command: 'npm run dev -- --host 127.0.0.1 --port 4178 --strictPort --bypass-lock',
    url: 'http://127.0.0.1:4178',
    reuseExistingServer: false,
  },
})
