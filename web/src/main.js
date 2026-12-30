import { createApp } from 'vue'
import App from './App.vue'
import router from './router'
import { bootstrap } from './store'
import './styles.css'
import './palette.css'
import './workspace.css'
import './workbench.css'
import installUI from './ui-kit'
import './material.css'
import './components/modals/workspace-dialogs.css'

// 先确定会话状态，再挂载，避免登录页与工作台闪烁
bootstrap().finally(() => {
  const app = createApp(App)
  app.use(installUI)
  app.use(router).mount('#app')
})
