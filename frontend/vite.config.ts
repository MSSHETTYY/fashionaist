import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// The browser only talks to Spring. In dev, Vite proxies /api to it, so no CORS is needed.
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api': 'http://localhost:8080',
    },
  },
})
