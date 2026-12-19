<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import type { AdminAppRelease } from '@/api/appUpdate'
import {
  deleteAdminAppRelease,
  fetchAdminAppRelease,
  updateAdminAppReleaseNotes,
  uploadAdminAppApk
} from '@/api/appUpdate'
import QrCodeBox from '@/components/common/QrCodeBox.vue'
import { showConfirm } from '@/composables/useConfirm'
import { formatDateTime, formatFileSize } from '@/utils/format'
import { showToast } from '@/utils/toast'

const loading = ref(false)
const release = ref<AdminAppRelease | null>(null)
const editingNotes = ref('')
const savingNotes = ref(false)
const deleting = ref(false)

// 上传表单状态
const selectedFile = ref<File | null>(null)
const uploadNotes = ref('')
const isDragging = ref(false)
const uploading = ref(false)
const uploadProgress = ref(0)
const fileInputRef = ref<HTMLInputElement | null>(null)

// 扫码域名基址配置
const originInput = ref(window.location.origin)

const normalizedOrigin = computed(() => {
  const raw = (originInput.value || '').trim().replace(/\/+$/, '')
  if (!raw) return window.location.origin
  return raw
})

const downloadPageUrl = computed(() => `${normalizedOrigin.value}/app/download`)
const directApkUrl = computed(() => `${normalizedOrigin.value}/api/app-update/download`)

const hasChangesToNotes = computed(() => {
  if (!release.value?.has_release) return false
  return editingNotes.value.trim() !== (release.value.release_notes || '').trim()
})

async function loadCurrent() {
  loading.value = true
  try {
    const res = await fetchAdminAppRelease()
    release.value = res
    editingNotes.value = res.release_notes || ''
  } catch {
    // 拦截器已统一提示
  } finally {
    loading.value = false
  }
}

function resetOrigin() {
  originInput.value = window.location.origin
}

function handleFileSelect(evt: Event) {
  const input = evt.target as HTMLInputElement
  const file = input.files?.[0] || null
  applyPickedFile(file)
}

function handleDrop(evt: DragEvent) {
  isDragging.value = false
  const file = evt.dataTransfer?.files?.[0] || null
  applyPickedFile(file)
}

function applyPickedFile(file: File | null) {
  if (!file) return
  if (!file.name.toLowerCase().endsWith('.apk')) {
    showToast('仅支持选择 .apk 格式的 Android 安装包', 'warning')
    return
  }
  selectedFile.value = file
  if (!uploadNotes.value.trim() && release.value?.has_release) {
    uploadNotes.value = ''
  }
}

function clearPickedFile() {
  selectedFile.value = null
  if (fileInputRef.value) fileInputRef.value.value = ''
}

async function copyText(text: string, tip: string) {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
    } else {
      const textarea = document.createElement('textarea')
      textarea.value = text
      textarea.style.position = 'fixed'
      textarea.style.opacity = '0'
      document.body.appendChild(textarea)
      textarea.select()
      document.execCommand('copy')
      document.body.removeChild(textarea)
    }
    showToast(tip, 'success')
  } catch {
    showToast('复制失败，请手动复制', 'warning')
  }
}

async function performUpload(allowDowngrade: boolean) {
  if (!selectedFile.value || uploading.value) return
  uploading.value = true
  uploadProgress.value = 0

  try {
    const res = await uploadAdminAppApk(
      selectedFile.value,
      uploadNotes.value.trim(),
      allowDowngrade,
      (pct) => {
        uploadProgress.value = pct
      }
    )
    release.value = res
    editingNotes.value = res.release_notes || ''
    uploadNotes.value = ''
    clearPickedFile()
    showToast(`已成功发布 v${res.version_name} (Build ${res.version_code})`, 'success')
  } catch (err: any) {
    const status = err?.response?.status
    const detail = err?.response?.data?.detail
    if (status === 409 && detail?.code === 'VERSION_NOT_HIGHER' && !allowDowngrade) {
      uploading.value = false
      const confirmed = await showConfirm({
        title: '确认覆盖现有版本？',
        message: `待上传包 v${detail.incoming_version_name} (Build ${detail.incoming_version_code}) 不高于当前线上版本 v${detail.current_version_name} (Build ${detail.current_version_code})。确定要强制覆盖替换吗？`,
        confirmText: '确认覆盖',
        cancelText: '取消上传',
        type: 'warning'
      })
      if (confirmed) {
        await performUpload(true)
      }
      return
    }
    const msg = typeof detail === 'string' ? detail : detail?.message || '上传失败，请检查 APK 文件后重试'
    showToast(msg, 'error')
  } finally {
    uploading.value = false
    uploadProgress.value = 0
  }
}

async function handleSaveNotes() {
  if (!release.value?.has_release || savingNotes.value) return
  savingNotes.value = true
  try {
    const res = await updateAdminAppReleaseNotes(editingNotes.value.trim())
    release.value = res
    editingNotes.value = res.release_notes || ''
    showToast('更新说明已保存', 'success')
  } catch {
    // 拦截器已统一提示
  } finally {
    savingNotes.value = false
  }
}

async function handleDeleteRelease() {
  if (!release.value?.has_release || deleting.value) return
  const confirmed = await showConfirm({
    title: '下架客户端安装包',
    message: `确定要下架并永久删除线上版本 v${release.value.version_name} (Build ${release.value.version_code}) 吗？删除后手机端将无法检查或扫码下载。`,
    confirmText: '确认下架删除',
    type: 'danger'
  })
  if (!confirmed) return

  deleting.value = true
  try {
    const res = await deleteAdminAppRelease()
    showToast(res.message || '已下架安装包', 'success')
    await loadCurrent()
  } catch {
    // 拦截器已统一提示
  } finally {
    deleting.value = false
  }
}

onMounted(loadCurrent)
</script>

<template>
  <div class="app-update-view">
    <header class="page-header">
      <div>
        <h2>📱 客户端版本更新管理</h2>
        <p class="page-desc">上传托管最新签名 Release APK，支持手机端启动自动检测更新与扫码落地页直下（仅保留最新 1 版）</p>
      </div>
      <button type="button" class="btn btn-outline" :disabled="loading" @click="loadCurrent">
        🔄 刷新状态
      </button>
    </header>

    <div class="grid-layout">
      <!-- 左侧：当前线上版本 + 上传新版 -->
      <div class="left-col">
        <section class="card panel">
          <div class="panel-head">
            <span class="card-title">📦 当前线上版本</span>
            <span v-if="release?.has_release" class="status-pill online">已发布</span>
            <span v-else class="status-pill empty">暂未发布</span>
          </div>

          <div v-if="loading" class="empty-tip">正在读取服务端版本信息...</div>

          <div v-else-if="release?.has_release" class="release-body">
            <div class="version-banner">
              <div class="ver-title">
                v{{ release.version_name }}
                <span class="ver-build">Build {{ release.version_code }}</span>
              </div>
              <button
                type="button"
                class="btn btn-danger-outline btn-sm"
                :disabled="deleting"
                @click="handleDeleteRelease"
              >
                {{ deleting ? '删除中...' : '🗑️ 下架删除' }}
              </button>
            </div>

            <div class="meta-grid">
              <div class="meta-item">
                <span class="meta-label">包名</span>
                <code class="meta-value">{{ release.package_name }}</code>
              </div>
              <div class="meta-item">
                <span class="meta-label">文件体积</span>
                <span class="meta-value">{{ formatFileSize(release.file_size) }}</span>
              </div>
              <div class="meta-item">
                <span class="meta-label">ABI 架构</span>
                <span class="meta-value">{{ release.abi_list?.length ? release.abi_list.join(', ') : '通用 / 未包含 .so' }}</span>
              </div>
              <div class="meta-item">
                <span class="meta-label">上传时间</span>
                <span class="meta-value">{{ release.uploaded_at ? formatDateTime(release.uploaded_at) : '-' }}</span>
              </div>
            </div>

            <div class="hash-row" @click="release.sha256 && copyText(release.sha256, '已复制 SHA-256 校验值')">
              <span class="meta-label">SHA-256（点击复制）</span>
              <code class="hash-code">{{ release.sha256 }}</code>
            </div>

            <div
              v-if="release.cert_sha256"
              class="hash-row"
              @click="copyText(release.cert_sha256, '已复制签名证书指纹')"
            >
              <span class="meta-label">签名证书 SHA-256（v1 摘要，点击复制）</span>
              <code class="hash-code">{{ release.cert_sha256 }}</code>
            </div>

            <div class="notes-editor">
              <label class="form-label" for="editingNotes">更新说明（可单独修改，无需重传 APK）</label>
              <textarea
                id="editingNotes"
                v-model="editingNotes"
                rows="4"
                class="form-textarea"
                placeholder="填写本次版本的更新亮点与修复内容..."
              />
              <div class="notes-actions">
                <button
                  type="button"
                  class="btn btn-primary-purple btn-sm"
                  :disabled="savingNotes || !hasChangesToNotes"
                  @click="handleSaveNotes"
                >
                  {{ savingNotes ? '保存中...' : '💾 保存更新说明' }}
                </button>
              </div>
            </div>
          </div>

          <div v-else class="empty-tip">
            当前服务端还没有发布任何 Android 安装包，请先在下方上传签名后的 Release APK。
          </div>
        </section>

        <section class="card panel">
          <div class="panel-head">
            <span class="card-title">⬆️ 上传发布新版本</span>
            <span class="hint-text">请统一上传 Release 签名包</span>
          </div>

          <div
            class="dropzone"
            :class="{ dragging: isDragging, 'has-file': !!selectedFile }"
            @dragover.prevent="isDragging = true"
            @dragleave.prevent="isDragging = false"
            @drop.prevent="handleDrop"
            @click="fileInputRef?.click()"
          >
            <input
              ref="fileInputRef"
              type="file"
              accept=".apk"
              class="hidden-input"
              @change="handleFileSelect"
            />
            <template v-if="selectedFile">
              <div class="picked-name">📄 {{ selectedFile.name }}</div>
              <div class="picked-meta">{{ formatFileSize(selectedFile.size) }} · 点击可重新选择</div>
            </template>
            <template v-else>
              <div class="drop-icon">📲</div>
              <div class="drop-title">拖拽 .apk 文件到此处，或点击浏览选择</div>
              <div class="drop-sub">服务端将自动校验包名 com.example.dinoroar 并提取版本号与 SHA-256</div>
            </template>
          </div>

          <div class="upload-notes">
            <label class="form-label" for="uploadNotes">新版本更新说明（可选）</label>
            <textarea
              id="uploadNotes"
              v-model="uploadNotes"
              rows="3"
              class="form-textarea"
              placeholder="例如：1. 优化贴纸缩放体验；2. 修复若干已知问题"
            />
          </div>

          <div v-if="uploading" class="progress-wrap">
            <div class="progress-bar">
              <div class="progress-fill" :style="{ width: `${uploadProgress}%` }" />
            </div>
            <div class="progress-text">
              {{ uploadProgress < 100 ? `正在上传安装包 ${uploadProgress}%` : '正在服务端校验 APK 清单与签名...' }}
            </div>
          </div>

          <div class="upload-actions">
            <button
              type="button"
              class="btn btn-outline"
              :disabled="uploading || !selectedFile"
              @click="clearPickedFile"
            >
              清空选择
            </button>
            <button
              type="button"
              class="btn btn-primary-purple"
              :disabled="uploading || !selectedFile"
              @click="performUpload(false)"
            >
              {{ uploading ? '上传发布中...' : '🚀 上传并发布新版' }}
            </button>
          </div>

          <p class="sign-tip">
            ⚠️ 提示：Android 覆盖安装要求新旧包签名一致。请使用 <code>scripts/build_apk.bat release</code> 生成的签名 Release 包，切勿混传 Debug 包。
          </p>
        </section>
      </div>

      <!-- 右侧：扫码下载卡片 -->
      <aside class="right-col">
        <section class="card panel qr-panel">
          <div class="panel-head">
            <span class="card-title">📲 手机扫码下载</span>
          </div>
          <p class="qr-desc">
            二维码指向轻量落地页 <code>/app/download</code>，微信/QQ 扫码将自动提示在默认浏览器中打开。
          </p>

          <QrCodeBox
            :url="downloadPageUrl"
            :size="208"
            :download-filename="`DinoRoar-${release?.version_name || 'latest'}-qr.png`"
          />

          <div class="origin-config">
            <label class="form-label" for="originInput">二维码访问域名 / 地址前缀</label>
            <div class="origin-row">
              <input
                id="originInput"
                v-model="originInput"
                type="text"
                class="form-input"
                placeholder="例如：https://dino.example.com"
              />
              <button type="button" class="btn btn-outline btn-sm" @click="resetOrigin">恢复当前</button>
            </div>
            <p class="origin-hint">在内网打开后台时，可临时改为外网域名生成二维码发送给家人。</p>
          </div>

          <div class="quick-links">
            <a :href="downloadPageUrl" target="_blank" rel="noopener" class="btn btn-outline link-btn">
              🔗 打开下载落地页
            </a>
            <button
              type="button"
              class="btn btn-outline link-btn"
              @click="copyText(directApkUrl, '已复制 APK 直链')"
            >
              📎 复制 APK 直链
            </button>
          </div>
        </section>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.app-update-view { display: flex; flex-direction: column; gap: 20px; width: 100%; }
.page-header { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; flex-wrap: wrap; }
.page-header h2 { font-size: 1.4rem; font-weight: 800; }
.page-desc { font-size: 0.82rem; color: var(--text-muted); margin-top: 4px; }
.grid-layout { display: grid; grid-template-columns: minmax(0, 1.55fr) minmax(290px, 0.85fr); gap: 20px; align-items: start; }
.left-col { display: flex; flex-direction: column; gap: 20px; }
.panel { border: 1px solid var(--card-border); padding: 20px; display: flex; flex-direction: column; gap: 16px; }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.status-pill { font-size: 0.75rem; font-weight: 700; padding: 3px 10px; border-radius: 999px; }
.status-pill.online { background: rgba(34, 197, 94, 0.16); color: #22c55e; border: 1px solid rgba(34, 197, 94, 0.35); }
.status-pill.empty { background: rgba(148, 163, 184, 0.15); color: var(--text-muted); border: 1px solid var(--card-border); }
.hint-text { font-size: 0.78rem; color: var(--text-muted); }
.version-banner { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.ver-title { font-size: 1.35rem; font-weight: 800; display: flex; align-items: center; gap: 10px; }
.ver-build { font-size: 0.8rem; font-weight: 700; padding: 3px 9px; border-radius: 8px; background: var(--accent-soft, rgba(56, 189, 248, 0.14)); color: var(--primary, #38bdf8); }
.meta-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; margin-top: 10px; }
.meta-item { background: var(--surface-subtle, rgba(255, 255, 255, 0.03)); border: 1px solid var(--card-border); border-radius: 10px; padding: 10px 12px; display: flex; flex-direction: column; gap: 4px; }
.meta-label { font-size: 0.74rem; color: var(--text-muted); }
.meta-value { font-size: 0.86rem; font-weight: 600; word-break: break-all; }
.hash-row { margin-top: 10px; padding: 10px 12px; border-radius: 10px; border: 1px dashed var(--card-border); cursor: pointer; display: flex; flex-direction: column; gap: 4px; }
.hash-row:hover { border-color: var(--primary, #38bdf8); }
.hash-code { font-size: 0.74rem; word-break: break-all; opacity: 0.88; }
.notes-editor, .upload-notes { display: flex; flex-direction: column; gap: 8px; margin-top: 12px; }
.form-label { font-size: 0.8rem; font-weight: 600; color: var(--text-muted); }
.form-textarea, .form-input { width: 100%; border-radius: 10px; border: 1px solid var(--card-border); background: var(--surface-subtle, rgba(0, 0, 0, 0.16)); color: var(--text-main); padding: 10px 12px; font-size: 0.86rem; box-sizing: border-box; font-family: inherit; }
.notes-actions, .upload-actions { display: flex; justify-content: flex-end; gap: 10px; }
.dropzone { border: 2px dashed var(--card-border); border-radius: 14px; padding: 26px 18px; text-align: center; cursor: pointer; transition: all 0.2s ease; background: var(--surface-subtle, rgba(255, 255, 255, 0.02)); }
.dropzone:hover, .dropzone.dragging { border-color: var(--primary, #38bdf8); background: var(--accent-soft, rgba(56, 189, 248, 0.08)); }
.dropzone.has-file { border-style: solid; border-color: #22c55e; }
.hidden-input { display: none; }
.drop-icon { font-size: 2rem; margin-bottom: 6px; }
.drop-title { font-weight: 700; font-size: 0.94rem; }
.drop-sub, .picked-meta { font-size: 0.78rem; color: var(--text-muted); margin-top: 6px; }
.picked-name { font-weight: 700; color: #22c55e; word-break: break-all; }
.progress-wrap { display: flex; flex-direction: column; gap: 6px; }
.progress-bar { height: 8px; border-radius: 999px; background: rgba(148, 163, 184, 0.2); overflow: hidden; }
.progress-fill { height: 100%; background: linear-gradient(90deg, #0ea5e9, #22c55e); transition: width 0.2s ease; }
.progress-text { font-size: 0.78rem; color: var(--text-muted); text-align: right; }
.sign-tip { font-size: 0.78rem; color: var(--text-muted); line-height: 1.5; margin: 0; }
.qr-panel { align-items: stretch; }
.qr-desc { font-size: 0.82rem; color: var(--text-muted); line-height: 1.55; margin: 0; }
.origin-config { display: flex; flex-direction: column; gap: 6px; }
.origin-row { display: flex; gap: 8px; }
.origin-hint { font-size: 0.74rem; color: var(--text-muted); margin: 0; }
.quick-links { display: flex; flex-direction: column; gap: 8px; }
.link-btn { text-align: center; text-decoration: none; justify-content: center; }
.empty-tip { font-size: 0.88rem; color: var(--text-muted); padding: 14px 0; line-height: 1.6; }
.btn-sm { padding: 6px 12px; font-size: 0.8rem; }
.btn-danger-outline { background: transparent; border: 1px solid rgba(239, 68, 68, 0.55); color: #ef4444; border-radius: 8px; cursor: pointer; font-weight: 600; }
.btn-danger-outline:hover:not(:disabled) { background: rgba(239, 68, 68, 0.14); }
@media (max-width: 960px) { .grid-layout { grid-template-columns: 1fr; } }
</style>

