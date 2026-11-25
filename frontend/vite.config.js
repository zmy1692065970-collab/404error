// 构建/开发服务配置：开发端口 5173 并监听 0.0.0.0（便于手机同网段访问）；生产构建不产出 sourcemap。
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: { port: 5173, host: '0.0.0.0' },
  build: { sourcemap: false }
})