<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import type { AdminAppRelease } from '@/api/appUpdate'
import {
  deleteAdminAppRelease,
  fetchAdminAppRelease,
  updateAdminAppReleaseNotes,
  uploadAdminAppApk
} from '@/api/appUpdate'
import { showConfirm } from '@/composables/useConfirm'
import { formatDateTime, formatFileSize } from '@/utils/format'
import { parseApkManifest, type ParsedApkManifest } from '@/utils/apkManifest'
import { showToast } from '@/utils/toast'
import AppQrDownloadCard from './components/AppQrDownloadCard.vue'
import AppReleaseNotesModal from './components/AppReleaseNotesModal.vue'

const EXPECTED_PACKAGE_NAME = 'com.example.dinoroar'

const loading = ref(false)
const release = ref<AdminAppRelease | null>(null)
const notesModalOpen = ref(false)
const savingNotes = ref(false)
const deleting = ref(false)

// 唯一发版表单状态
const selectedFile = ref<File | null>(null)
const parsedApk = ref<ParsedApkManifest | null>(null)
const parsingApk = ref(false)
const parseFailed = ref(false)
let parseSeq = 0
const uploadNotes = ref('')
const isDragging = ref(false)
const uploading = ref(false)
const uploadProgress = ref(0)
const fileInputRef = ref<HTMLInputElement | null>(null)

const isPackageMismatch = computed(
  () => !!parsedApk.value && parsedApk.value.packageName !== EXPECTED_PACKAGE_NAME
)

const isNotHigherThanCurrent = computed(() => {
  if (!parsedApk.value || isPackageMismatch.value || !release.value?.has_release) return false
  return parsedApk.value.versionCode <= Number(release.value.version_code || 0)
})

const publishButtonText = computed(() => {
  if (uploading.value) return '上传发布中...'
  if (!selectedFile.value) return '请先选择 .apk 安装包'
  return release.value?.has_release ? '🚀 上传并覆盖发布新版' : '🚀 上传并发布首版'
})

async function loadCurrent() {
  loading.value = true
  try {
    release.value = await fetchAdminAppRelease()
  } catch {
    // 拦截器已统一提示
  } finally {
    loading.value = false
  }
}

function handleFileSelect(evt: Event) {
  const input = evt.target as HTMLInputElement
  applyPickedFile(input.files?.[0] || null)
}

function handleDrop(evt: DragEvent) {
  isDragging.value = false
  applyPickedFile(evt.dataTransfer?.files?.[0] || null)
}

async function applyPickedFile(file: File | null) {
  if (!file) return
  if (!file.name.toLowerCase().endsWith('.apk')) {
    showToast('仅支持选择 .apk 格式的 Android 安装包', 'warning')
    return
  }
  const currentSeq = ++parseSeq
  selectedFile.value = file
  parsedApk.value = null
  parseFailed.value = false
  parsingApk.value = true
  try {
    const info = await parseApkManifest(file)
    if (currentSeq !== parseSeq) return
    parsedApk.value = info
  } catch {
    if (currentSeq !== parseSeq) return
    parseFailed.value = true
  } finally {
    if (currentSeq === parseSeq) {
      parsingApk.value = false
    }
  }
}

function clearPickedFile() {
  parseSeq++
  selectedFile.value = null
  parsedApk.value = null
  parsingApk.value = false
  parseFailed.value = false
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

async function handleSaveCurrentNotes(nextNotes: string) {
  if (!release.value?.has_release || savingNotes.value) return
  savingNotes.value = true
  try {
    const res = await updateAdminAppReleaseNotes(nextNotes)
    release.value = res
    notesModalOpen.value = false
    showToast('当前版本说明已更新（未替换 APK）', 'success')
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
        <p class="page-desc">上传托管最新签名 Release APK，支持手机端启动自动检测更新与扫码直下（仅保留最新 1 版）</p>
      </div>
      <button type="button" class="btn btn-outline" :disabled="loading" @click="loadCurrent">
        🔄 刷新状态
      </button>
    </header>

    <div class="grid-layout">
      <div class="left-col">
        <!-- 1. 紧凑只读现状卡片：清晰展示当前线上包，辅以「仅改当前说明」弹窗与下架按钮 -->
        <section class="card panel current-panel">
          <div class="panel-head">
            <div class="head-title-group">
              <span class="card-title">📦 当前线上版本</span>
              <span v-if="release?.has_release" class="status-pill online">已发布</span>
              <span v-else class="status-pill empty">暂未发布</span>
            </div>
            <div v-if="release?.has_release" class="head-actions">
              <button type="button" class="btn btn-outline btn-sm" @click="notesModalOpen = true">
                ✏️ 仅改当前说明
              </button>
              <button
                type="button"
                class="btn btn-danger-outline btn-sm"
                :disabled="deleting"
                @click="handleDeleteRelease"
              >
                {{ deleting ? '删除中...' : '🗑️ 下架删除' }}
              </button>
            </div>
          </div>

          <div v-if="loading" class="empty-tip">正在读取服务端版本信息...</div>

          <div v-else-if="release?.has_release" class="release-body">
            <div class="version-inline">
              <span class="ver-title">v{{ release.version_name }}</span>
              <span class="ver-build">Build {{ release.version_code }}</span>
              <span class="ver-meta">{{ formatFileSize(release.file_size) }}</span>
              <span class="ver-meta">{{ release.abi_list?.length ? release.abi_list.join(', ') : '通用 / 无 .so' }}</span>
              <span class="ver-meta">{{ release.uploaded_at ? formatDateTime(release.uploaded_at) : '-' }}</span>
            </div>

            <div class="meta-compact-row">
              <span class="compact-chip" title="应用包名">包名：<code>{{ release.package_name }}</code></span>
              <button
                type="button"
                class="compact-chip clickable"
                title="点击复制完整 SHA-256"
                @click="release.sha256 && copyText(release.sha256, '已复制 SHA-256 校验值')"
              >
                SHA-256：<code>{{ (release.sha256 || '').slice(0, 14) }}…</code>
              </button>
              <button
                v-if="release.cert_sha256"
                type="button"
                class="compact-chip clickable"
                title="点击复制完整签名证书 SHA-256"
                @click="copyText(release.cert_sha256, '已复制签名证书指纹')"
              >
                证书：<code>{{ release.cert_sha256.slice(0, 12) }}…</code>
              </button>
            </div>

            <div class="readonly-notes">
              <span class="meta-label">当前版本说明：</span>
              <span :class="{ 'notes-empty': !release.release_notes }">{{ release.release_notes || '暂无更新说明' }}</span>
            </div>
          </div>

          <div v-else class="empty-tip">
            当前服务端尚未发布任何 Android 安装包，请直接在下方发布首版。
          </div>
        </section>

        <!-- 2. 首屏核心发版区：页面唯一常驻表单与唯一主发布按钮 -->
        <section class="card panel publish-panel">
          <div class="panel-head">
            <span class="card-title">⬆️ 发布新版本</span>
            <span class="publish-guide-pill">
              {{ release?.has_release ? '无需先下架旧包，直接上传即自动覆盖' : '上传签名 Release APK 发布首版' }}
            </span>
          </div>

          <div class="step-block">
            <div class="step-label">1. 选择签名 Release APK 安装包</div>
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
                <div v-if="parsingApk" class="replace-hint">正在读取新包版本信息...</div>
                <div v-else-if="isPackageMismatch && parsedApk" class="replace-hint is-danger">
                  ⚠️ 包名不匹配：检测到 {{ parsedApk.packageName }}（期望 {{ EXPECTED_PACKAGE_NAME }}）
                </div>
                <div v-else-if="isNotHigherThanCurrent && parsedApk" class="replace-hint is-warning">
                  待发布版本 v{{ parsedApk.versionName }} (Build {{ parsedApk.versionCode }})（不高于当前线上版本，上传时将弹出确认）
                </div>
                <div v-else-if="parsedApk" class="replace-hint">
                  已就绪 · 待发布新版本 v{{ parsedApk.versionName }} (Build {{ parsedApk.versionCode }})<template v-if="parsedApk.abiList.length"> · {{ parsedApk.abiList.join(', ') }}</template>
                </div>
                <div v-else-if="parseFailed" class="replace-hint">
                  已就绪 · 点击下方按钮上传并由服务端自动识别版本号
                </div>
              </template>
              <template v-else>
                <div class="drop-icon">📲</div>
                <div class="drop-title">拖拽 .apk 文件到此处，或点击浏览选择</div>
                <div class="drop-sub">服务端自动校验包名 com.example.dinoroar 并提取版本号与 SHA-256</div>
              </template>
            </div>
          </div>

          <div class="step-block">
            <label class="step-label" for="uploadNotes">2. 新版本更新说明（可选）</label>
            <textarea
              id="uploadNotes"
              v-model="uploadNotes"
              rows="3"
              class="form-textarea"
              placeholder="例如：1. 支持断点续传与锁屏保活；2. 优化素材淘金体验"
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
              class="btn btn-primary-purple publish-main-btn"
              :disabled="uploading || !selectedFile"
              @click="performUpload(false)"
            >
              {{ publishButtonText }}
            </button>
          </div>

          <p class="sign-tip">
            ⚠️ Android 覆盖安装要求新旧包签名一致，请使用 <code>scripts/build_apk.bat release</code> 生成的签名包。
          </p>
        </section>
      </div>

      <!-- 右侧：扫码下载卡片 -->
      <AppQrDownloadCard
        :version-name="release?.version_name || ''"
        @copy="copyText"
      />
    </div>

    <AppReleaseNotesModal
      v-if="release?.has_release"
      :open="notesModalOpen"
      :version-name="release.version_name || ''"
      :version-code="Number(release.version_code || 0)"
      :initial-notes="release.release_notes || ''"
      :saving="savingNotes"
      @close="notesModalOpen = false"
      @save="handleSaveCurrentNotes"
    />
  </div>
</template>

<style scoped>
.app-update-view { display: flex; flex-direction: column; gap: 16px; width: 100%; }
.page-header { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; flex-wrap: wrap; }
.page-header h2 { font-size: 1.4rem; font-weight: 800; }
.page-desc { font-size: 0.82rem; color: var(--text-muted); margin-top: 4px; }
.grid-layout { display: grid; grid-template-columns: minmax(0, 1.55fr) minmax(290px, 0.85fr); gap: 18px; align-items: start; }
.left-col { display: flex; flex-direction: column; gap: 16px; }
.panel { border: 1px solid var(--card-border); padding: 18px 20px; display: flex; flex-direction: column; gap: 13px; }
.publish-panel { border-color: rgba(56, 189, 248, 0.35); }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
.head-title-group, .head-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.status-pill { font-size: 0.74rem; font-weight: 700; padding: 2px 9px; border-radius: 999px; }
.status-pill.online { background: rgba(34, 197, 94, 0.16); color: #22c55e; border: 1px solid rgba(34, 197, 94, 0.35); }
.status-pill.empty { background: rgba(148, 163, 184, 0.15); color: var(--text-muted); border: 1px solid var(--card-border); }
.publish-guide-pill { font-size: 0.76rem; font-weight: 600; color: #22c55e; background: rgba(34, 197, 94, 0.1); border: 1px solid rgba(34, 197, 94, 0.28); padding: 3px 10px; border-radius: 999px; }
.release-body { display: flex; flex-direction: column; gap: 10px; }
.version-inline { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.ver-title { font-size: 1.3rem; font-weight: 800; }
.ver-build { font-size: 0.78rem; font-weight: 700; padding: 2px 8px; border-radius: 7px; background: var(--accent-soft, rgba(56, 189, 248, 0.14)); color: var(--primary, #38bdf8); }
.ver-meta { font-size: 0.8rem; color: var(--text-muted); }
.meta-compact-row { display: flex; flex-wrap: wrap; gap: 8px; }
.compact-chip {
  font-size: 0.74rem; color: var(--text-muted); background: var(--surface-subtle, rgba(255, 255, 255, 0.04));
  border: 1px solid var(--card-border); border-radius: 8px; padding: 4px 8px; font-family: inherit;
}
.compact-chip.clickable { cursor: pointer; }
.compact-chip.clickable:hover { border-color: var(--primary, #38bdf8); color: var(--text-main); }
.readonly-notes {
  font-size: 0.83rem; line-height: 1.55; color: var(--text-main); white-space: pre-wrap;
  background: var(--surface-subtle, rgba(255, 255, 255, 0.03)); border: 1px solid var(--card-border);
  border-radius: 9px; padding: 8px 11px;
}
.meta-label { font-size: 0.76rem; color: var(--text-muted); font-weight: 600; }
.notes-empty { color: var(--text-muted); }
.step-block { display: flex; flex-direction: column; gap: 7px; }
.step-label, .form-label { font-size: 0.82rem; font-weight: 700; color: var(--text-main); }
.form-textarea, .form-input { width: 100%; border-radius: 10px; border: 1px solid var(--card-border); background: var(--surface-subtle, rgba(0, 0, 0, 0.16)); color: var(--text-main); padding: 10px 12px; font-size: 0.86rem; box-sizing: border-box; font-family: inherit; }
.dropzone { border: 2px dashed var(--card-border); border-radius: 13px; padding: 20px 16px; text-align: center; cursor: pointer; transition: all 0.2s ease; background: var(--surface-subtle, rgba(255, 255, 255, 0.02)); }
.dropzone:hover, .dropzone.dragging { border-color: var(--primary, #38bdf8); background: var(--accent-soft, rgba(56, 189, 248, 0.08)); }
.dropzone.has-file { border-style: solid; border-color: #22c55e; background: rgba(34, 197, 94, 0.06); }
.hidden-input { display: none; }
.drop-icon { font-size: 1.8rem; margin-bottom: 4px; }
.drop-title { font-weight: 700; font-size: 0.92rem; }
.drop-sub, .picked-meta { font-size: 0.77rem; color: var(--text-muted); margin-top: 5px; }
.picked-name { font-weight: 700; color: #22c55e; word-break: break-all; }
.replace-hint { margin-top: 8px; font-size: 0.78rem; font-weight: 700; color: var(--primary, #38bdf8); }
.replace-hint.is-warning { color: #d97706; }
.replace-hint.is-danger { color: #ef4444; }
.progress-wrap { display: flex; flex-direction: column; gap: 6px; }
.progress-bar { height: 8px; border-radius: 999px; background: rgba(148, 163, 184, 0.2); overflow: hidden; }
.progress-fill { height: 100%; background: linear-gradient(90deg, #0ea5e9, #22c55e); transition: width 0.2s ease; }
.progress-text { font-size: 0.78rem; color: var(--text-muted); text-align: right; }
.upload-actions { display: flex; justify-content: flex-end; align-items: center; gap: 10px; flex-wrap: wrap; }
.publish-main-btn { min-width: 196px; font-weight: 800; }
.sign-tip { font-size: 0.76rem; color: var(--text-muted); line-height: 1.5; margin: 0; }
.empty-tip { font-size: 0.86rem; color: var(--text-muted); padding: 8px 0; line-height: 1.6; }
.btn-sm { padding: 5px 11px; font-size: 0.78rem; }
.btn-danger-outline { background: transparent; border: 1px solid rgba(239, 68, 68, 0.55); color: #ef4444; border-radius: 8px; cursor: pointer; font-weight: 600; }
.btn-danger-outline:hover:not(:disabled) { background: rgba(239, 68, 68, 0.14); }
@media (max-width: 960px) { .grid-layout { grid-template-columns: 1fr; } }
</style>
