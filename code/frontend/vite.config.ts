/// <reference types="vitest/config" />
import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    // "@/lib/http" means "src/lib/http" — no ../../.. chains
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  server: {
    port: 5173,
    // The browser only ever talks to :5173. Vite forwards /api to the gateway, so for the browser
    // everything is the same origin: the SameSite=Strict refresh cookie works and no CORS is needed.
    // Every /api call goes to the Traefik gateway, which picks the service (compose/traefik/dynamic.yml).
    proxy: { '/api': 'http://localhost:8088' },
  },
  test: {
    include: ['src/**/*.test.{ts,tsx}'], // e2e/ is Playwright's (npm run test:e2e)
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
  },
})
