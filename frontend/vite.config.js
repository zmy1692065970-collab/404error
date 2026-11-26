import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    host: '127.0.0.1',
    proxy: {
      '/api': {
        target: new URL(process.env.VITE_API_BASE || '/api', 'http://127.0.0.1:8081').origin,
        changeOrigin: true
      }
    }
  },
  build: { sourcemap: false }
})
