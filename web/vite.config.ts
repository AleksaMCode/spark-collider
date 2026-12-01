import { fileURLToPath } from 'node:url'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// Where the server listens while the web interface is being worked on. "make run" and
// "make up-all" both put it there.
const api = process.env.COLLIDER_API ?? 'http://localhost:8080'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  server: {
    port: 5173,
    // The browser asks this development server for /api, and it asks the real server. To the
    // browser everything comes from one place, so the server needs no settings for requests from
    // other origins. Event streams pass through as they are.
    proxy: {
      '/api': { target: api, changeOrigin: true },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    // Only the tests of the code itself: the end-to-end tests in e2e are Playwright's.
    include: ['src/**/*.test.{ts,tsx}'],
    // Generated code is not ours to test.
    coverage: { exclude: ['src/api/generated/**'] },
  },
})
