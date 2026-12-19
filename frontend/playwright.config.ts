import { defineConfig } from '@playwright/test';

// Runs against a started stack: docker compose up (see docs/development/local-setup.md).
export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  expect: { timeout: 20_000 },
  use: { baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:3000', trace: 'retain-on-failure' },
});
