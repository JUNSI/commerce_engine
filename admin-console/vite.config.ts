import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import path from 'path'

const proxy = {
  '/admin/api': 'http://localhost:8104',
  '/api/v1/workspaces': 'http://localhost:8113',
  '/api/v1/capabilities': 'http://localhost:8113',
  '/api/v1/config': 'http://localhost:8113',
  '/api/v1/policy-decisions': 'http://localhost:8113',
  '/api/v1/policy-releases': 'http://localhost:8113',
  '/api/v1/carts': 'http://localhost:8110',
  '/api/v1/quotes': 'http://localhost:8110',
  '/api/v1/synthetic': 'http://localhost:8113',
  '/api/v1/price-book': 'http://localhost:8110',
  '/api/v1/orders': 'http://localhost:8110',
  '/api/v1/returns': 'http://localhost:8110',
  '/api/v1/reference': 'http://localhost:8110',
  '/api/v1/continuity': 'http://localhost:8110',
  '/api/v1/traces': 'http://localhost:8110',
  '/api/v1/integrations': 'http://localhost:8112',
  '/api/v1/inventory/reservations': 'http://localhost:8110',
  '/api/v1/inventory': 'http://localhost:8112',
  '/api/v1/feature-flags': 'http://localhost:8113',
  '/api/v1/identity': 'http://localhost:8113',
  '/api/v1/consent': 'http://localhost:8113',
  '/api/v1/notifications': 'http://localhost:8113',
  '/api/v1/customization': 'http://localhost:8110',
  '/api/v1/payment-intents': 'http://localhost:8111',
  '/api/v1/payments': 'http://localhost:8111',
  '/api/v1/refunds': 'http://localhost:8111',
  '/api/v1/reconciliation': 'http://localhost:8111',
}

export default defineConfig({
  base: '/',
  plugins: [react()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
    dedupe: ['react', 'react-dom'],
  },
  server: {
    port: 5173,
    strictPort: true,
    proxy,
    headers: {
      'Cache-Control': 'no-store',
    },
  },
  preview: {
    port: 5173,
    strictPort: true,
    proxy,
  },
})
