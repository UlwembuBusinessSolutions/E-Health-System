import { defineConfig, loadEnv } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { VitePWA } from 'vite-plugin-pwa'
import path from 'node:path'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const apiTarget = env.VITE_API_BASE_URL || 'http://localhost:8081'

  return {
    plugins: [
      react(),
      tailwindcss(),
      // Precaches the built app shell so the app loads with no network.
      // API calls are never cached. Only active in a production build.
      VitePWA({
        registerType: 'autoUpdate',
        manifest: false,
        workbox: {
          globPatterns: ['**/*.{js,css,html,svg,png,jpg,woff2}'],
          maximumFileSizeToCacheInBytes: 6 * 1024 * 1024, // login-background.jpg is large
          navigateFallback: '/index.html',
          // /platform/login and the rest of the platform console are client
          // routes. Keep them eligible for the app-shell fallback; the API
          // endpoints below are still explicitly proxied to Spring Boot.
          navigateFallbackDenylist: [/^\/api\//, /^\/actuator\//],
        },
      }),
    ],
    resolve: {
      alias: {
        '@': path.resolve(import.meta.dirname, './src'),
      },
    },
    server: {
      port: 5173,
      // The frontend defaults to same-origin API paths. Forward them in local
      // development so they reach Spring Boot instead of Vite's SPA fallback.
      // /platform/login is a React Router page. Proxy only backend namespaces
      // so navigating to that route loads the frontend instead of returning
      // a backend 404/502.
      proxy: Object.fromEntries(['/api', '/platform/auth', '/platform/organizations', '/platform/operators', '/platform/audit', '/actuator'].map((prefix) => [prefix, {
        target: apiTarget,
        changeOrigin: true,
      }])),
    },
  }
})
