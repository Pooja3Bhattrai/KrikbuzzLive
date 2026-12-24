import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

const backend = process.env.API_TARGET ?? 'http://localhost:8080';

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: Number(process.env.WEB_PORT ?? 5173),
    strictPort: true,
    // The browser talks to one address only, so there are no cross-origin requests to configure.
    proxy: { '/api': backend, '/ws': { target: backend, ws: true } },
  },
  test: { include: ['src/**/*.test.ts'] },
});
