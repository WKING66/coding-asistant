import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import 'highlight.js/styles/github-dark.css'
import './styles/app.css'
import './styles/theme.css'

// 首版统一跟随操作系统主题，避免在各页面重复维护主题状态。
const colorScheme = window.matchMedia('(prefers-color-scheme: dark)')
const syncColorScheme = () => document.documentElement.classList.toggle('dark', colorScheme.matches)
syncColorScheme()
colorScheme.addEventListener('change', syncColorScheme)

createApp(App)
  .use(createPinia())
  .use(router)
  .mount('#app')
