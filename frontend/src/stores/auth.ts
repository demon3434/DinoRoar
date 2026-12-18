import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import type { UserInfo } from '@/types/auth'
import {
  getAuthToken,
  getCachedUser,
  saveAuthSession,
  clearAllAuthSession,
  resetVerificationCache
} from '@/utils/authSession'

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(getAuthToken())
  const user = ref<UserInfo | null>(getCachedUser())

  const isAuthenticated = computed(() => !!token.value)

  function setAuth(newToken: string, userInfo?: UserInfo | null) {
    token.value = newToken
    if (userInfo) {
      user.value = userInfo
    }
    saveAuthSession(newToken, userInfo)
  }

  /**
   * 跨标签页存储变更后从 localStorage 同步响应式内存态。
   */
  function syncFromStorage() {
    resetVerificationCache()
    token.value = getAuthToken()
    user.value = getCachedUser()
  }

  function logout(clearTheme = true) {
    token.value = null
    user.value = null
    clearAllAuthSession({ clearTheme, notify: false })
  }

  return {
    token,
    user,
    isAuthenticated,
    setAuth,
    syncFromStorage,
    logout
  }
})
