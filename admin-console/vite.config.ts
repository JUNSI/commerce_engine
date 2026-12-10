import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import path from 'path'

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
    proxy: {
      '/admin/api': 'http://localhost:8104'
    },
    headers: {
      'Cache-Control': 'no-store',
    },
  },
  preview: {
    port: 5173,
    strictPort: true,
  }
})
