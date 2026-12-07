import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import App from './App.vue'
import router from './router'
import {
  AUTH_EXPIRED_EVENT,
  AUTH_REFRESHED_EVENT,
  TOKEN_STORAGE_KEY,
  getStoredToken,
  scheduleTokenRefresh,
} from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import type { TokenResponse } from '@/types/api'
import './assets/styles/main.scss'

document.documentElement.classList.add('dark')

const pinia = createPinia()
createApp(App).use(pinia).use(ElementPlus).use(router).mount('#app')

window.addEventListener(AUTH_REFRESHED_EVENT, (event) => {
  const result = (event as CustomEvent<TokenResponse>).detail
  useAuthStore(pinia).applySession(result)
})

window.addEventListener(AUTH_EXPIRED_EVENT, () => {
  useAuthStore(pinia).clearSession()
  const currentRoute = router.currentRoute.value
  if (!currentRoute.meta.public) {
    void router.replace({ name: 'login', query: { redirect: currentRoute.fullPath } })
  }
})

window.addEventListener('storage', (event) => {
  if (event.key !== TOKEN_STORAGE_KEY && event.key !== null) return
  const auth = useAuthStore(pinia)
  const token = getStoredToken()
  if (token) auth.token = token
  else auth.clearSession()
  scheduleTokenRefresh()
})
