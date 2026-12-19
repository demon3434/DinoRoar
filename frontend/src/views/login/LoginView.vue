<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { fetchPublicLatestApp, type PublicAppRelease } from '@/api/appUpdate'
import apiClient from '@/api/client'
import BaseModal from '@/components/common/BaseModal.vue'
import QrCodeBox from '@/components/common/QrCodeBox.vue'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'
import { formatFileSize } from '@/utils/format'
import { showToast } from '@/utils/toast'

const router = useRouter()
const authStore = useAuthStore()
const themeStore = useThemeStore()

const username = ref('')
const password = ref('')
const loading = ref(false)
const errorMessage = ref('')

// 客户端下载入口与弹窗
const latestApp = ref<PublicAppRelease | null>(null)
const showAppDownloadModal = ref(false)
const appDownloadPageUrl = computed(() => `${window.location.origin}/app/download`)

onMounted(async () => {
  try {
    const res = await fetchPublicLatestApp()
    if (res?.has_release) {
      latestApp.value = res
    }
  } catch {
    // 登录页静默探测失败不打扰用户
  }
})

async function handleLogin() {
  if (!username.value.trim() || !password.value.trim()) {
    errorMessage.value = '请输入账号名称与安全密码'
    return
  }

  loading.value = true
  errorMessage.value = ''

  try {
    const formData = new FormData()
    formData.append('username', username.value.trim())
    formData.append('password', password.value.trim())

    const res: any = await apiClient.post('/api/auth/login', formData, {
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      silentError: true
    })

    if (res.access_token) {
      // 先落双键 Token 以便随后的 /api/auth/me 请求自动携带授权头
      authStore.setAuth(res.access_token)
      // 获取当前用户完整身份并原子写入双键与角色信息
      const meRes: any = await apiClient.get('/api/auth/me')
      authStore.setAuth(res.access_token, meRes)

      if (meRes.theme) {
        themeStore.applyTheme(meRes.theme)
      }

      showToast('登录成功，欢迎进入树洞！', 'success')
      if (meRes.is_admin) {
        router.push('/admin/dashboard')
      } else {
        window.location.href = '/dashboard'
      }
    }
  } catch (err: any) {
    errorMessage.value = err?.response?.data?.detail || '用户名或密码错误'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-wrapper">
    <div class="blob blob-1" />
    <div class="blob blob-2" />

    <div class="container">
      <div class="login-card">
        <div class="logo-area">
          <h1 class="logo-text">DinoRoar</h1>
          <p class="logo-desc">🦖 恐龙风暴 · 私密树洞守护舱 🦕</p>
        </div>

        <form id="loginForm" @submit.prevent="handleLogin">
          <div class="input-group">
            <label class="input-label" for="username">账号名称</label>
            <input
              id="username"
              v-model="username"
              class="input-field"
              type="text"
              required
              placeholder="输入账号名称"
              autocomplete="username"
            />
          </div>
          <div class="input-group">
            <label class="input-label" for="password">安全密码</label>
            <input
              id="password"
              v-model="password"
              class="input-field"
              type="password"
              required
              placeholder="输入密码"
              autocomplete="current-password"
            />
          </div>
          <button class="login-btn" type="submit" :disabled="loading">
            {{ loading ? '正在验证...' : '进入树洞' }}
          </button>
        </form>

        <div v-if="errorMessage" class="error-msg">
          {{ errorMessage }}
        </div>

        <button
          v-if="latestApp?.has_release"
          type="button"
          class="app-download-entry"
          @click="showAppDownloadModal = true"
        >
          <span>📱 下载 Android 客户端</span>
          <span class="app-ver-pill">v{{ latestApp.version_name }}</span>
        </button>
      </div>
    </div>

    <BaseModal
      :open="showAppDownloadModal"
      dialog-class="login-app-modal"
      @close="showAppDownloadModal = false"
    >
      <div class="app-modal-body">
        <div class="app-modal-head">
          <h3>📱 下载 DinoRoar Android 客户端</h3>
          <button type="button" class="app-modal-close" aria-label="关闭" @click="showAppDownloadModal = false">✕</button>
        </div>
        <p v-if="latestApp?.has_release" class="app-modal-meta">
          最新版本 <strong>v{{ latestApp.version_name }}</strong>
          （Build {{ latestApp.version_code }} · {{ formatFileSize(latestApp.file_size) }}）
        </p>
        <div v-if="latestApp?.release_notes" class="app-modal-notes">{{ latestApp.release_notes }}</div>
        <QrCodeBox
          :url="appDownloadPageUrl"
          :size="188"
          :download-filename="`DinoRoar-${latestApp?.version_name || 'latest'}-qr.png`"
        />
        <div class="app-modal-actions">
          <a
            href="/api/app-update/download"
            class="login-btn app-dl-btn"
            :download="latestApp?.file_name || 'DinoRoar.apk'"
          >
            ⬇️ 直接下载 APK
          </a>
          <a :href="appDownloadPageUrl" target="_blank" rel="noopener" class="app-page-link">
            打开下载页 ↗
          </a>
        </div>
      </div>
    </BaseModal>
  </div>
</template>

<style scoped>
.login-wrapper {
  min-height: 100vh;
  width: 100vw;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #0f172a 0%, #1e1b4b 50%, #311042 100%);
  color: #f8fafc;
  overflow: hidden;
  position: relative;
  font-family: 'Outfit', 'Noto Sans SC', sans-serif;
}

.blob {
  position: absolute;
  width: 400px;
  height: 400px;
  background: radial-gradient(circle, rgba(168, 85, 247, 0.15) 0%, rgba(0, 0, 0, 0) 70%);
  border-radius: 50%;
  z-index: 0;
  filter: blur(50px);
}
.blob-1 {
  top: -10%;
  left: -10%;
}
.blob-2 {
  bottom: -10%;
  right: -10%;
}

.container {
  z-index: 10;
  width: 100%;
  max-width: 420px;
  padding: 20px;
}

.login-card {
  background: rgba(30, 27, 75, 0.45);
  backdrop-filter: blur(20px);
  -webkit-backdrop-filter: blur(20px);
  border: 1px solid rgba(168, 85, 247, 0.25);
  border-radius: 24px;
  padding: 40px 30px;
  box-shadow: 0 20px 40px rgba(0, 0, 0, 0.4);
  text-align: center;
  animation: fadeInUp 0.8s ease-out;
}

.logo-area {
  margin-bottom: 30px;
}

.logo-text {
  font-size: 2.2rem;
  font-weight: 800;
  background: linear-gradient(to right, #a855f7, #ec4899);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  letter-spacing: 1px;
  margin-bottom: 8px;
}

.logo-desc {
  font-size: 0.9rem;
  color: #94a3b8;
}

.input-group {
  margin-bottom: 20px;
  text-align: left;
}

.input-label {
  display: block;
  font-size: 0.85rem;
  color: #94a3b8;
  margin-bottom: 8px;
  font-weight: 600;
}

.input-field {
  width: 100%;
  padding: 14px 20px;
  background: rgba(15, 23, 42, 0.6);
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-radius: 12px;
  color: #f8fafc;
  font-size: 1rem;
  transition: all 0.3s ease;
  outline: none;
  box-sizing: border-box;
}

.input-field:focus {
  border-color: #a855f7;
  box-shadow: 0 0 10px rgba(168, 85, 247, 0.3);
  background: rgba(15, 23, 42, 0.8);
}

.login-btn {
  width: 100%;
  padding: 14px;
  background: linear-gradient(135deg, #a855f7 0%, #7c3aed 100%);
  border: none;
  border-radius: 12px;
  color: white;
  font-size: 1.05rem;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.3s ease;
  margin-top: 15px;
  box-shadow: 0 4px 15px rgba(168, 85, 247, 0.4);
}

.login-btn:hover {
  transform: translateY(-2px);
  box-shadow: 0 6px 20px rgba(168, 85, 247, 0.6);
}

.login-btn:active {
  transform: translateY(1px) scale(0.96);
  filter: brightness(0.9);
}

.error-msg {
  color: #ef4444;
  font-size: 0.85rem;
  margin-top: 15px;
  text-align: center;
  background: rgba(239, 68, 68, 0.15);
  padding: 10px;
  border-radius: 8px;
  border: 1px solid rgba(239, 68, 68, 0.2);
}

.app-download-entry {
  margin-top: 18px;
  width: 100%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 10px 14px;
  border-radius: 12px;
  border: 1px solid rgba(56, 189, 248, 0.35);
  background: rgba(15, 23, 42, 0.5);
  color: #bae6fd;
  font-size: 0.86rem;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.2s ease;
}
.app-download-entry:hover {
  background: rgba(56, 189, 248, 0.15);
  border-color: rgba(56, 189, 248, 0.65);
}
.app-ver-pill {
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(56, 189, 248, 0.2);
  font-size: 0.75rem;
  font-weight: 700;
}
:global(.login-app-modal) {
  max-width: 400px;
  width: 92vw;
  background: #0f172a;
  color: #f1f5f9;
  border: 1px solid rgba(148, 163, 184, 0.28);
  border-radius: 20px;
  padding: 22px;
}
.app-modal-body { display: flex; flex-direction: column; align-items: center; gap: 14px; text-align: center; }
.app-modal-head { width: 100%; display: flex; align-items: center; justify-content: space-between; }
.app-modal-head h3 { font-size: 1rem; font-weight: 800; margin: 0; }
.app-modal-close { border: none; background: transparent; color: #94a3b8; font-size: 1.1rem; cursor: pointer; }
.app-modal-meta { font-size: 0.84rem; color: #cbd5e1; margin: 0; }
.app-modal-notes {
  width: 100%;
  box-sizing: border-box;
  max-height: 110px;
  overflow-y: auto;
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.05);
  color: #e2e8f0;
  font-size: 0.82rem;
  line-height: 1.5;
  text-align: left;
  white-space: pre-wrap;
}
.app-modal-actions { width: 100%; display: flex; flex-direction: column; gap: 8px; align-items: center; }
.app-dl-btn { margin-top: 2px; text-decoration: none; display: inline-flex; justify-content: center; box-sizing: border-box; }
.app-page-link { color: #7dd3fc; font-size: 0.82rem; text-decoration: none; }
.app-page-link:hover { text-decoration: underline; }

@keyframes fadeInUp {
  from {
    opacity: 0;
    transform: translateY(30px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}
</style>
