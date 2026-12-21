import { defineConfig } from 'vite'

export default defineConfig({
  server: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: {
      '/manifest.webmanifest': 'http://127.0.0.1:8098',
      '/api': 'http://127.0.0.1:8098',
      '/ws': { target: 'ws://127.0.0.1:8098', ws: true },
    },
  },

  build: { target: 'es2022', assetsInlineLimit: 0 },
})
