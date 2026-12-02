<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted } from 'vue'
import type { AdminSttModelItem, EngineTypeOption } from '@/api/sttModels'
import {
  clearAdminSttModelCache,
  deleteAdminSttModel,
  fetchAdminSttModels,
  redownloadAdminSttModel,
  resetDefaultSttModels
} from '@/api/sttModels'
import ConfirmModal from '@/components/common/ConfirmModal.vue'
import SttModelFormModal from '@/components/stt/SttModelFormModal.vue'
import SttManifestUpdateModal from '@/components/stt/SttManifestUpdateModal.vue'
import SttUploadZipModal from '@/components/stt/SttUploadZipModal.vue'
import { showToast } from '@/utils/toast'

const loading = ref(false)
const models = ref<AdminSttModelItem[]>([])
const manifestUrls = ref<string[]>([])
const engineTypes = ref<EngineTypeOption[]>([])

const isFormOpen = ref(false)
const editingModel = ref<AdminSttModelItem | null>(null)
const isManifestOpen = ref(false)
const isUploadOpen = ref(false)
const uploadTarget = ref<AdminSttModelItem | null>(null)

const confirmOpen = ref(false)
const confirmTitle = ref('')
const confirmMsg = ref('')
const confirmType = ref<'warning' | 'danger' | 'primary'>('warning')
let confirmAction: (() => Promise<void>) | null = null

let pollTimer: number | null = null

const readyCount = computed(() => models.value.filter((m) => m.available_on_server).length)
const downloadingCount = computed(() => models.value.filter((m) => m.status === 'downloading').length)

function formatSize(bytes: number): string {
  if (!bytes) return '-'
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

function engineLabel(val: string): string {
  return engineTypes.value.find((e) => e.value === val)?.label || val
}

async function loadModels(silent = false) {
  if (!silent) loading.value = true
  try {
    const res = await fetchAdminSttModels()
    models.value = res.models || []
    manifestUrls.value = res.manifest_urls || []
    engineTypes.value = res.supported_engine_types || []
    schedulePolling()
  } catch (err: any) {
    if (!silent) showToast(err?.response?.data?.detail || '加载语音模型列表失败', 'error')
  } finally {
    if (!silent) loading.value = false
  }
}

function schedulePolling() {
  if (pollTimer) {
    window.clearTimeout(pollTimer)
    pollTimer = null
  }
  if (downloadingCount.value > 0) {
    pollTimer = window.setTimeout(() => loadModels(true), 2500)
  }
}

function openCreate() {
  editingModel.value = null
  isFormOpen.value = true
}

function openEdit(m: AdminSttModelItem) {
  editingModel.value = m
  isFormOpen.value = true
}

function openUpload(m: AdminSttModelItem) {
  uploadTarget.value = m
  isUploadOpen.value = true
}

function askConfirm(
  title: string,
  msg: string,
  type: 'warning' | 'danger' | 'primary',
  action: () => Promise<void>
) {
  confirmTitle.value = title
  confirmMsg.value = msg
  confirmType.value = type
  confirmAction = action
  confirmOpen.value = true
}

async function runConfirmAction() {
  if (!confirmAction) return
  try {
    await confirmAction()
  } finally {
    confirmAction = null
  }
}

async function handleRedownload(m: AdminSttModelItem) {
  try {
    const res = await redownloadAdminSttModel(m.id)
    showToast(res?.message || '已触发后台重新拉取', 'info')
    await loadModels(true)
  } catch (err: any) {
    showToast(err?.response?.data?.detail || '触发拉取失败', 'error')
  }
}

function handleClearCache(m: AdminSttModelItem) {
  askConfirm(
    '清理本地模型缓存',
    `确定要删除服务器硬盘中「${m.name}」的缓存压缩包吗？（配置条目保留，后续可随时重新拉取）`,
    'warning',
    async () => {
      const res = await clearAdminSttModelCache(m.id)
      showToast(res?.message || '缓存已清理', 'success')
      await loadModels(true)
    }
  )
}

function handleDeleteModel(m: AdminSttModelItem) {
  askConfirm(
    '删除语音模型配置',
    `确定要删除模型「${m.name} (${m.id})」及其服务器缓存压缩包吗？删除后手机端将不再展示该模型。`,
    'danger',
    async () => {
      const res = await deleteAdminSttModel(m.id, true)
      showToast(res?.message || '已删除', 'success')
      await loadModels(true)
    }
  )
}

function handleResetDefaults() {
  askConfirm(
    '恢复默认模型清单',
    '确定要将模型配置与远端清单订阅地址恢复为内置默认值吗？（已下载就绪的模型文件不会被删除）',
    'warning',
    async () => {
      const res = await resetDefaultSttModels()
      showToast(res?.message || '已恢复默认清单', 'success')
      await loadModels(false)
    }
  )
}

onMounted(() => loadModels(false))
onUnmounted(() => {
  if (pollTimer) window.clearTimeout(pollTimer)
})
</script>

<template>
  <div class="stt-models-view">
    <header class="page-header">
      <div>
        <h2>🎙️ 端侧语音模型管理</h2>
        <p class="subtitle">
          纯 UI 动态管理手机端离线语音模型目录、多级国内镜像源、远端清单订阅与本地 ZIP 上传兜底，无需改代码重打包。
        </p>
      </div>
      <div class="header-actions">
        <button type="button" class="btn-outline-purple toolbar-btn" @click="loadModels(false)" :disabled="loading">
          🔄 刷新状态
        </button>
        <button type="button" class="btn-outline-purple toolbar-btn" @click="isManifestOpen = true">
          📡 检查远端清单
        </button>
        <button type="button" class="btn-outline-purple toolbar-btn" @click="handleResetDefaults">
          ↩️ 恢复默认
        </button>
        <button type="button" class="btn btn-primary-purple toolbar-primary-btn" @click="openCreate">
          + 新增模型
        </button>
      </div>
    </header>

    <div class="stats-bar">
      <div class="stat-pill">已配置模型：<strong>{{ models.length }}</strong></div>
      <div class="stat-pill ok">服务端已就绪：<strong>{{ readyCount }}</strong></div>
      <div class="stat-pill warn" v-if="downloadingCount > 0">后台拉取中：<strong>{{ downloadingCount }}</strong></div>
    </div>

    <div v-if="loading && !models.length" class="empty-box">正在加载模型清单...</div>

    <div v-else class="models-grid">
      <div v-for="m in models" :key="m.id" class="model-card">
        <div class="card-top">
          <div class="title-area">
            <div class="title-line">
              <h3>{{ m.name }}</h3>
              <span v-if="m.recommended" class="pill rec">推荐</span>
              <span v-if="m.badge" class="pill badge">{{ m.badge }}</span>
            </div>
            <div class="id-line">
              <code>{{ m.id }}</code>
              <span>· 版本 {{ m.version || '-' }}</span>
              <span>· {{ engineLabel(m.engine_type) }}</span>
            </div>
          </div>
          <span class="status-tag" :class="m.status">
            {{
              m.status === 'ready'
                ? '已就绪'
                : m.status === 'downloading'
                  ? `拉取中 ${m.download_progress}%`
                  : m.status === 'failed'
                    ? '拉取失败'
                    : '未缓存'
            }}
          </span>
        </div>

        <p v-if="m.description" class="desc">{{ m.description }}</p>

        <div v-if="m.status === 'downloading'" class="dl-progress">
          <div class="dl-bar" :style="{ width: `${Math.max(5, m.download_progress)}%` }" />
        </div>

        <div v-if="m.error_message" class="err-banner">⚠️ {{ m.error_message }}</div>

        <div class="meta-grid">
          <div><span>缓存体积：</span><strong>{{ formatSize(m.size_bytes) }}</strong>（预估 {{ m.approx_size_mb }} MB）</div>
          <div><span>必需文件：</span><code>{{ m.required_files.join(', ') }}</code></div>
          <div><span>镜像源数：</span>单文件 {{ m.file_mirror_bases.length }} 条 / 归档 {{ m.fallback_tar_bz2_urls.length }} 条</div>
          <div v-if="m.sha256"><span>SHA256：</span><code>{{ m.sha256.slice(0, 16) }}…</code>（{{ m.file_updated_at }}）</div>
        </div>

        <div class="card-actions">
          <button type="button" class="btn-sm" @click="openEdit(m)">✏️ 编辑配置</button>
          <button type="button" class="btn-sm btn-sm-primary" @click="handleRedownload(m)" :disabled="m.status === 'downloading'">
            ↻ 强制重拉
          </button>
          <button type="button" class="btn-sm" @click="openUpload(m)">📦 上传 ZIP</button>
          <button v-if="m.available_on_server" type="button" class="btn-sm btn-sm-warning" @click="handleClearCache(m)">
            🧹 清缓存
          </button>
          <button type="button" class="btn-sm btn-sm-danger" @click="handleDeleteModel(m)">🗑️ 删除</button>
        </div>
      </div>
    </div>

    <SttModelFormModal
      v-model="isFormOpen"
      :editing-model="editingModel"
      :engine-types="engineTypes"
      @saved="loadModels(true)"
    />
    <SttManifestUpdateModal
      v-model="isManifestOpen"
      :manifest-urls="manifestUrls"
      @applied="loadModels(true)"
    />
    <SttUploadZipModal
      v-model="isUploadOpen"
      :target-model="uploadTarget"
      @uploaded="loadModels(true)"
    />
    <ConfirmModal
      v-model="confirmOpen"
      :title="confirmTitle"
      :message="confirmMsg"
      :type="confirmType"
      @confirm="runConfirmAction"
    />
  </div>
</template>

<style scoped>
.stt-models-view {
  display: flex;
  flex-direction: column;
  gap: 18px;
  width: 100%;
}
.page-header {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: flex-start;
  gap: 14px;
}
.page-header h2 {
  margin: 0;
  font-size: 1.4rem;
  font-weight: 800;
}
.subtitle {
  margin: 4px 0 0;
  font-size: 0.84rem;
  color: var(--text-muted);
}
.header-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}
.toolbar-btn {
  margin: 0;
  white-space: nowrap;
  height: 38px;
  padding: 0 14px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.toolbar-primary-btn {
  margin: 0;
  white-space: nowrap;
  height: 38px;
  padding: 0 16px;
}
.stats-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.stat-pill {
  padding: 6px 12px;
  border-radius: 99px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid var(--card-border);
  font-size: 0.84rem;
}
.stat-pill.ok strong {
  color: #4ade80;
}
.stat-pill.warn strong {
  color: #fbbf24;
}
.models-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(460px, 1fr));
  gap: 16px;
}
.model-card {
  background: var(--card-bg, rgba(255, 255, 255, 0.03));
  border: 1px solid var(--card-border);
  border-radius: 14px;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.card-top {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
}
.title-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.title-line h3 {
  margin: 0;
  font-size: 1.02rem;
}
.id-line {
  font-size: 0.78rem;
  color: var(--text-muted);
  margin-top: 4px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.pill {
  font-size: 0.7rem;
  padding: 2px 7px;
  border-radius: 99px;
  font-weight: 700;
}
.pill.rec {
  background: rgba(139, 92, 246, 0.25);
  color: #c4b5fd;
}
.pill.badge {
  background: rgba(56, 189, 248, 0.16);
  color: #7dd3fc;
}
.status-tag {
  font-size: 0.76rem;
  padding: 4px 10px;
  border-radius: 99px;
  font-weight: 700;
  white-space: nowrap;
}
.status-tag.ready {
  background: rgba(34, 197, 94, 0.18);
  color: #4ade80;
}
.status-tag.downloading {
  background: rgba(245, 158, 11, 0.2);
  color: #fbbf24;
}
.status-tag.failed {
  background: rgba(239, 68, 68, 0.2);
  color: #f87171;
}
.status-tag.missing {
  background: rgba(148, 163, 184, 0.2);
  color: #cbd5e1;
}
.desc {
  margin: 0;
  font-size: 0.84rem;
  color: var(--text-muted);
  line-height: 1.5;
}
.dl-progress {
  height: 6px;
  border-radius: 99px;
  background: rgba(255, 255, 255, 0.08);
  overflow: hidden;
}
.dl-bar {
  height: 100%;
  background: linear-gradient(90deg, #8b5cf6, #22c55e);
  transition: width 0.3s ease;
}
.err-banner {
  padding: 8px 10px;
  border-radius: 8px;
  background: rgba(239, 68, 68, 0.12);
  color: #fca5a5;
  font-size: 0.8rem;
  word-break: break-word;
}
.meta-grid {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 0.8rem;
  color: var(--text-muted);
}
.meta-grid code {
  color: var(--text-main);
}
.card-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding-top: 6px;
}
.empty-box {
  padding: 40px;
  text-align: center;
  color: var(--text-muted);
}
</style>
