import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import type { Plugin } from 'vite'
import { defineConfig } from 'vitest/config'

// Single-origin deployment (ADR 0003): the admin SPA is served under /admin, and in development
// it proxies API and actuator requests to the backend so the browser sees one origin.
// The member claim page lives at /claim/... and the partner validation page at /v (outside the /admin base). In development serve the same SPA entry there.
// In production the hosting layer must do the same (docs/operations/deployment.md).
const claimFallback = (): Plugin => ({
  name: 'membiq-claim-fallback',
  configureServer(server) {
    server.middlewares.use((req, _res, next) => {
      const path = req.url?.split('?')[0]
      // /v is matched exactly: a prefix match would capture /v3/api-docs.
      if (req.url?.startsWith('/claim/') || path === '/v' || path === '/v/') req.url = '/admin/index.html'
      next()
    })
  },
})

export default defineConfig({
  base: '/admin/',
  plugins: [react(), tailwindcss(), claimFallback()],
  server: {
    proxy: {
      '/api': 'http://localhost:8080',
      '/actuator': 'http://localhost:8080',
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test-setup.ts'],
    globals: false,
  },
})
