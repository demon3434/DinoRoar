import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import './styles/main.css'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'
import {
  AUTH_CLEARED_EVENT,
  AUTH_STORAGE_KEYS,
  getAuthToken,
  verifySessionFromServer
} from '@/utils/authSession'

const app = createApp(App)
const pinia = createPinia()

app.use(pinia)
app.use(router)

/**
 * 监听同源跨标签页登录/登出与当前标签页 401 清理事件，保持状态与路由同步。
 */
function initCrossTabAuthSync(): void {
  const authStore = useAuthStore(pinia)
  const themeStore = useThemeStore(pinia)

  window.addEventListener(AUTH_CLEARED_EVENT, () => {
    authStore.syncFromStorage()
  })

  window.addEventListener('storage', async (event: StorageEvent) => {
    const relevantKeys: Array<string | null> = [
      null,
      AUTH_STORAGE_KEYS.PRIMARY_TOKEN,
      AUTH_STORAGE_KEYS.LEGACY_TOKEN,
      AUTH_STORAGE_KEYS.USER,
      AUTH_STORAGE_KEYS.THEME
    ]
    if (!relevantKeys.includes(event.key)) return

    if (event.key === AUTH_STORAGE_KEYS.THEME && event.newValue) {
      themeStore.applyTheme(event.newValue)
    }

    authStore.syncFromStorage()
    const currentPath = router.currentRoute.value.path
    const latestToken = getAuthToken()

    if (!latestToken && currentPath.startsWith('/admin')) {
      await router.replace('/login')
      return
    }

    if (latestToken && currentPath === '/login') {
      const verifyRes = await verifySessionFromServer({ force: true })
      if (verifyRes.status === 'valid') {
        authStore.setAuth(latestToken, verifyRes.user)
        if (verifyRes.user.theme) themeStore.applyTheme(verifyRes.user.theme)
        if (verifyRes.user.is_admin) {
          await router.replace('/admin/dashboard')
        } else {
          window.location.replace('/dashboard')
        }
      }
    }
  })
}

initCrossTabAuthSync()
app.mount('#app')
