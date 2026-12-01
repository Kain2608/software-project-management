import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig(({ mode }) => ({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': ['local-demo', 'employee-oidc-lab', 'storefront-lab', 'returns-lab'].includes(mode)
        ? 'http://127.0.0.1:8080' : 'http://localhost:8080'
    }
  }
}))
