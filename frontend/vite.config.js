// 构建/开发服务配置：开发端口 5173；生产构建不产出 sourcemap。
//
// 后台默认 8081（可用 VITE_API_BASE 覆盖）：前端 api/client.js 默认走相对路径 '/api'，
// 由这里的 dev 代理转发到后端，开发态与部署态都是「同源入口」（架构 §15.2），
// 也不需要为了开发给后端放宽跨域（后端未开启 CORS，直连 8080 会被浏览器拦掉）。
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => ({
  plugins: [vue()],
  server: {
    port: 5173,
    host: '127.0.0.1',
    // 编辑器/工具常用「临时文件 + 改名」做原子写；Windows 上 Vite 监听到这些中间文件会以
    // EBUSY 崩溃（保存一次组件就把 dev server 带掉），这里直接忽略点目录与 *.tmp。
    watch: { ignored: ['**/.*/**', '**/*.tmp'] },
    proxy: {
      '/api': {
        target: new URL(loadEnv(mode, process.cwd(), 'CAMPUS_DEV_PROXY').CAMPUS_DEV_PROXY || process.env.VITE_API_BASE || '/api', 'http://127.0.0.1:8081').origin,
        changeOrigin: true
      }
    }
  },
  build: { sourcemap: false }
}))
