import { createApp } from 'vue'
import App from './App.vue'
import ConfigProvider from 'ant-design-vue/es/config-provider'
import { installPages } from './pages'
import { createRouter, createWebHashHistory } from 'vue-router'
import 'ant-design-vue/dist/reset.css'
import './assets/theme.css'
import './style.css'
import './assets/select.css'
import './assets/management.css'

const router = createRouter({ history: createWebHashHistory(), routes: [] })
const app = createApp(App).use(ConfigProvider).use(router)
installPages(app)
app.mount('#app')
