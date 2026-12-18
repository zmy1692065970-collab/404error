import { createApp } from 'vue'
import ElementPlus from 'element-plus'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import 'element-plus/dist/index.css'
import './styles.css'
import { createRouter, createWebHashHistory, RouterView } from 'vue-router'
import App from './App.vue'

// Hash 路由可在 Vite、本地静态页面和 Spring Boot 部署中直接刷新。
const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/', name: 'home', component: App },
    { path: '/members/:id', name: 'member', component: App },
    { path: '/items/:id', name: 'detail', component: App },
    ...['orders', 'mine', 'publish', 'favorites', 'messages', 'profile', 'admin', 'todos', 'wanted'].map(name => ({
      path: '/' + name, name, component: App,
    })),
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})
const app = createApp(RouterView)
for (const [key, component] of Object.entries(ElementPlusIconsVue)) app.component(key, component)
app.use(ElementPlus).use(router)
router.isReady().then(() => app.mount('#app'))
