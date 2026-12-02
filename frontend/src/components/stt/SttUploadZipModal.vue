<script setup lang="ts">
import { ref, watch, onMounted, onUnmounted } from 'vue'
import type { AdminSttModelItem } from '@/api/sttModels'
import { uploadAdminSttModelZip } from '@/api/sttModels'
import { showToast } from '@/utils/toast'

const props = defineProps<{
  modelValue: boolean
  targetModel: AdminSttModelItem | null
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', val: boolean): void
  (e: 'uploaded'): void
}>()

const selectedFile = ref<File | null>(null)
const uploading = ref(false)
const progress = ref(0)
let mouseDownOnBackdrop = false

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      selectedFile.value = null
      progress.value = 0
    }
  }
)

function close() {
  if (uploading.value) return
  emit('update:modelValue', false)
}

function onBackdropMouseDown(e: MouseEvent) {
  mouseDownOnBackdrop = e.target === e.currentTarget
}

function onBackdropClick(e: MouseEvent) {
  if (e.target === e.currentTarget && mouseDownOnBackdrop) close()
  mouseDownOnBackdrop = false
}

function onKeyDown(e: KeyboardEvent) {
  if (e.key === 'Escape' && props.modelValue) {
    e.stopPropagation()
    close()
  }
}

onMounted(() => window.addEventListener('keydown', onKeyDown))
onUnmounted(() => window.removeEventListener('keydown', onKeyDown))

function onFileChange(e: Event) {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0] || null
  if (f && !f.name.toLowerCase().endsWith('.zip')) {
    showToast('仅支持选择 .zip 格式的模型压缩包', 'warning')
    input.value = ''
    selectedFile.value = null
    return
  }
  selectedFile.value = f
}

async function handleUpload() {
  if (!props.targetModel || !selectedFile.value || uploading.value) return
  uploading.value = true
  progress.value = 1
  try {
    const res = await uploadAdminSttModelZip(props.targetModel.id, selectedFile.value, (pct) => {
      progress.value = pct
    })
    progress.value = 100
    showToast(res?.message || '上传并校验生效成功', 'success')
    emit('uploaded')
    emit('update:modelValue', false)
  } catch (err: any) {
    showToast(err?.response?.data?.detail || '上传校验失败', 'error')
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <div
      v-if="modelValue && targetModel"
      class="upload-backdrop"
      @mousedown="onBackdropMouseDown"
      @click="onBackdropClick"
    >
      <div class="upload-card">
        <div class="upload-header">
          <h3>📦 手动上传模型 ZIP：{{ targetModel.name }}</h3>
          <button type="button" class="close-btn" @click="close">✕</button>
        </div>

        <div class="upload-body">
          <p class="hint">
            当公网镜像站不可用或需替换自制权重时，可直接上传包含以下必需文件的 <code>.zip</code> 压缩包（支持根目录或单层子目录）：
          </p>
          <div class="req-files">
            <code v-for="fn in targetModel.required_files" :key="fn">{{ fn }}</code>
          </div>

          <input type="file" accept=".zip" :disabled="uploading" @change="onFileChange" />

          <div v-if="selectedFile" class="file-meta">
            已选择：<strong>{{ selectedFile.name }}</strong>（{{ (selectedFile.size / 1024 / 1024).toFixed(1) }} MB）
          </div>

          <div v-if="uploading" class="progress-wrap">
            <div class="progress-bar" :style="{ width: `${progress}%` }" />
            <span>{{ progress < 99 ? `正在流式上传 ${progress}%` : '服务端正在校验完整性并原子重打包...' }}</span>
          </div>
        </div>

        <div class="upload-footer">
          <button type="button" class="btn-outline-purple" style="height: 38px; padding: 0 16px; margin: 0;" @click="close" :disabled="uploading">取消</button>
          <button
            type="button"
            class="btn btn-primary-purple"
            style="height: 38px; padding: 0 18px; margin: 0;"
            :disabled="!selectedFile || uploading"
            @click="handleUpload"
          >
            {{ uploading ? '上传处理中...' : '开始上传并生效' }}
          </button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.upload-backdrop {
  position: fixed;
  inset: 0;
  background: rgba(10, 14, 24, 0.72);
  backdrop-filter: blur(4px);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1200;
  padding: 16px;
}
.upload-card {
  width: 100%;
  max-width: 520px;
  background: var(--card-bg, #1b2234);
  border: 1px solid var(--card-border, rgba(255, 255, 255, 0.1));
  border-radius: 16px;
  overflow: hidden;
}
.upload-header,
.upload-footer {
  padding: 15px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  border-bottom: 1px solid var(--card-border, rgba(255, 255, 255, 0.08));
}
.upload-footer {
  border-bottom: none;
  border-top: 1px solid var(--card-border, rgba(255, 255, 255, 0.08));
  justify-content: flex-end;
  gap: 10px;
}
.upload-header h3 {
  margin: 0;
  font-size: 1rem;
}
.close-btn {
  background: transparent;
  border: none;
  color: var(--text-muted);
  font-size: 1.1rem;
  cursor: pointer;
}
.upload-body {
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.hint {
  margin: 0;
  font-size: 0.84rem;
  color: var(--text-muted);
  line-height: 1.5;
}
.req-files {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.req-files code {
  padding: 3px 8px;
  border-radius: 6px;
  background: rgba(139, 92, 246, 0.16);
  color: #c4b5fd;
  font-size: 0.8rem;
}
.file-meta {
  font-size: 0.84rem;
}
.progress-wrap {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 0.8rem;
  color: var(--text-muted);
}
.progress-bar {
  height: 8px;
  border-radius: 99px;
  background: linear-gradient(90deg, #8b5cf6, #22c55e);
  transition: width 0.2s ease;
}
</style>

