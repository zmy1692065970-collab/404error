// 构建/开发服务配置：开发端口 5173 并监听 0.0.0.0（便于手机同网段访问）；生产构建不产出 sourcemap。
//
// S5 补充 dev 代理：前端 api/client.js 默认用相对路径 '/api'（见 VITE_API_BASE 的说明），
// 若开发时直接把请求打到 http://localhost:8080，浏览器会因缺少 CORS 响应头而拦截（实测后端未开启 CORS），
// 于是界面加载不出任何数据。这里把 '/api' 代理到后端，开发态与部署态都是「同源入口」，
// 与架构 §15.2「正式部署时优先同源入口」一致，也不需要给后端放宽跨域。
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    host: '0.0.0.0',
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true
      }
    }
  },
  build: { sourcemap: false }
})
