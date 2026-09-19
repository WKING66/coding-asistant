import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import 'element-plus/theme-chalk/dark/css-vars.css'
import 'highlight.js/styles/github-dark.css'
import './styles/app.css'
import './styles/theme.css'

createApp(App)
  .use(createPinia())
  .use(router)
  .mount('#app')
