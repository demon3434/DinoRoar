import { createRouter, createWebHistory } from 'vue-router'
import AdminLayout from '@/components/layout/AdminLayout.vue'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'
import {
  getAuthToken,
  getCachedUser,
  hasVerifiedInCurrentPage,
  verifySessionFromServer
} from '@/utils/authSession'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'Login',
      component: () => import('@/views/login/LoginView.vue')
    },
    {
      path: '/',
      redirect: '/admin/dashboard'
    },
    {
      path: '/admin',
      component: AdminLayout,
      redirect: '/admin/dashboard',
      children: [
        {
          path: 'dashboard',
          name: 'Dashboard',
          component: () => import('@/views/dashboard/DashboardView.vue')
        },
        {
          path: 'users',
          name: 'Users',
          component: () => import('@/views/users/UserListView.vue')
        },
        {
          path: 'collections',
          name: 'Collections',
          component: () => import('@/views/collections/CollectionListView.vue')
        },
        {
          path: 'stickers',
          name: 'Stickers',
          component: () => import('@/views/stickers/StickerListView.vue')
        },
        {
          path: 'canvases',
          name: 'Canvases',
          component: () => import('@/views/canvases/CanvasListView.vue')
        },
        {
          path: 'promotions',
          name: 'Promotions',
          component: () => import('@/views/promotions/PromotionListView.vue')
        },
        {
          path: 'energy-boosts',
          name: 'EnergyBoosts',
          component: () => import('@/views/energyBoosts/EnergyBoostListView.vue')
        },
        {
          path: 'checkin',
          name: 'Checkin',
          component: () => import('@/views/settings/CheckinConfigView.vue')
        },
        {
          path: 'energy/ledger',
          name: 'EnergyLedger',
          component: () => import('@/views/energy/EnergyLedgerView.vue')
        },
        {
          path: 'ai',
          name: 'AiAssistant',
          component: () => import('@/views/ai/AiAssistantView.vue')
        },
        {
          path: 'maintenance',
          name: 'Maintenance',
          component: () => import('@/views/settings/MaintenanceView.vue')
        },
        {
          path: 'stt-models',
          name: 'SttModels',
          component: () => import('@/views/settings/SttModelsView.vue')
        },
        {
          path: 'app-update',
          name: 'AppUpdate',
          component: () => import('@/views/settings/AppUpdateView.vue')
        },
        {
          path: 'password',
          name: 'Password',
          component: () => import('@/views/settings/PasswordView.vue')
        },
        {
          path: 'theme',
          name: 'Theme',
          component: () => import('@/views/settings/ThemeView.vue')
        }
      ]
    },
    {
      path: '/:pathMatch(.*)*',
      redirect: '/admin/dashboard'
    }
  ]
})

function redirectToChildDashboard(): false {
  window.location.replace('/dashboard')
  return false
}

router.beforeEach(async (to) => {
  const token = getAuthToken()
  const authStore = useAuthStore()
  const themeStore = useThemeStore()

  // 1. 访问登录页：若本地已存在有效 Token，经服务端单飞探活后自动分流至对应端首页
  if (to.path === '/login') {
    if (!token) return true
    const verifyRes = await verifySessionFromServer()
    if (verifyRes.status === 'valid') {
      authStore.setAuth(token, verifyRes.user)
      if (verifyRes.user.theme) themeStore.applyTheme(verifyRes.user.theme)
      return verifyRes.user.is_admin ? '/admin/dashboard' : redirectToChildDashboard()
    }
    if (verifyRes.status === 'invalid') {
      authStore.logout(true)
      return true
    }
    // 网络抖动或 5xx 临时故障：保留本地凭据不误删，若缓存可识别则分流
    if (verifyRes.cachedUser) {
      return verifyRes.cachedUser.is_admin ? '/admin/dashboard' : redirectToChildDashboard()
    }
    return true
  }

  // 2. 访问管理端路由：确保有合法管理员身份，缺失角色或首屏访问自动探活校验
  if (to.path.startsWith('/admin')) {
    if (!token) {
      return '/login'
    }

    const cachedUser = getCachedUser()
    if (!hasVerifiedInCurrentPage() || !cachedUser) {
      const verifyRes = await verifySessionFromServer()
      if (verifyRes.status === 'valid') {
        authStore.setAuth(token, verifyRes.user)
        if (verifyRes.user.theme) themeStore.applyTheme(verifyRes.user.theme)
        return verifyRes.user.is_admin ? true : redirectToChildDashboard()
      }
      if (verifyRes.status === 'invalid') {
        authStore.logout(true)
        return '/login'
      }
      if (verifyRes.cachedUser) {
        return verifyRes.cachedUser.is_admin ? true : redirectToChildDashboard()
      }
      return '/login'
    }

    if (!cachedUser.is_admin) {
      return redirectToChildDashboard()
    }
  }

  return true
})

export default router
