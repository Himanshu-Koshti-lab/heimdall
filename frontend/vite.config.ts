import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// In dev the Spring Boot backend runs on :8096; Vite serves the UI on :5178 and proxies the API and every
// OAuth/OIDC endpoint. The Host header is kept (no changeOrigin), so Heimdall builds its redirects and issuer for
// :5178 and the whole sign-in round trip stays on one origin. Point elsewhere with API_TARGET.
const target = process.env.API_TARGET ?? 'http://localhost:8096'
const backend = { target, changeOrigin: false }

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5178,
    strictPort: true,
    proxy: {
      '/api': backend,
      '/oauth2': backend,
      '/.well-known': backend,
      '/userinfo': backend,
      '/connect': backend,
      '/actuator': backend,
    },
  },
})
