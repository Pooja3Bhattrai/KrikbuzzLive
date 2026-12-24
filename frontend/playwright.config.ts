import { defineConfig } from '@playwright/test';

// Started by ./dev.sh e2e, which provides the backend on 8090.
export default defineConfig({
  testDir: 'e2e',
  timeout: 45_000,
  expect: { timeout: 10_000 },
  workers: 2,
  use: { baseURL: 'http://localhost:5174', channel: 'chrome', trace: 'retain-on-failure' },
  projects: [
    { name: 'desktop', use: { viewport: { width: 1280, height: 900 } } },
    { name: 'phone', use: { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true } },
  ],
  // The production build, not the dev server: Vite allows only one dev server per project, and yours may be open.
  webServer: { command: 'npm run build && npx vite preview --port 5174', url: 'http://localhost:5174' },
});
