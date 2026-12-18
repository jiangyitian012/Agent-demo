import { createApp } from 'vue'
import App from './App.vue'
import Antd from 'ant-design-vue'
import { createRouter, createWebHashHistory } from 'vue-router'
import 'ant-design-vue/dist/reset.css'
import './assets/theme.css'
import './style.css'

const router = createRouter({ history: createWebHashHistory(), routes: [] })
createApp(App).use(Antd).use(router).mount('#app')
