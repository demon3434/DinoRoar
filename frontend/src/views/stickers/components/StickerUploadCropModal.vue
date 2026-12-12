<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import apiClient from '@/api/client'
import { showToast } from '@/utils/toast'
import { formatFileSizeMB } from '@/utils/format'
import BaseModal from '@/components/common/BaseModal.vue'
import CropperDropzone from '@/components/common/CropperDropzone.vue'
import StickerAnimatedFramesUploader from './StickerAnimatedFramesUploader.vue'

type UploadMode = 'crop' | 'direct' | 'frames'

export interface StickerEditTarget {
  id: number
  name: string
  image_url: string
  exchange_price?: number
  sort_order?: number
  description?: string | null
}

const props = withDefaults(
  defineProps<{
    open: boolean
    seriesId: number | null
    seriesName?: string
    defaultSortOrder?: number
    editingSticker?: StickerEditTarget | null
  }>(),
  {
    defaultSortOrder: 1,
    editingSticker: null
  }
)

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'created'): void
  (e: 'saved'): void
}>()

const uploadMode = ref<UploadMode>('crop')
const newStickerName = ref('')
const newStickerPrice = ref(10)
const newStickerSort = ref(props.defaultSortOrder || 1)
const submitting = ref(false)

const cropperRef = ref<InstanceType<typeof CropperDropzone> | null>(null)
const framesUploaderRef = ref<InstanceType<typeof StickerAnimatedFramesUploader> | null>(null)

const directInputRef = ref<HTMLInputElement | null>(null)
const directFile = ref<File | null>(null)
const directPreviewUrl = ref('')
const directDragHover = ref(false)

const isEditMode = computed(() => Boolean(props.editingSticker))

function resetMediaInputs() {
  clearDirectFile()
  cropperRef.value?.resetCropper()
  framesUploaderRef.value?.reset()
}

function initModalState() {
  resetMediaInputs()
  if (props.editingSticker) {
    const stk = props.editingSticker
    newStickerName.value = stk.name || ''
    newStickerPrice.value = stk.exchange_price ?? 10
    newStickerSort.value = stk.sort_order ?? 1
    const lowerUrl = (stk.image_url || '').toLowerCase()
    uploadMode.value = lowerUrl.endsWith('.webp') || lowerUrl.endsWith('.gif') ? 'direct' : 'crop'
  } else {
    uploadMode.value = 'crop'
    newStickerName.value = ''
    newStickerPrice.value = 10
    newStickerSort.value = props.defaultSortOrder ?? 1
  }
  nextTick(() => {
    resetMediaInputs()
  })
}

watch(
  [() => props.open, () => props.editingSticker],
  ([isOpen]) => {
    if (isOpen) {
      initModalState()
    }
  },
  { immediate: true }
)

function fillNameFromFile(file: File) {
  if (!newStickerName.value) {
    const baseName = file.name.substring(0, file.name.lastIndexOf('.')) || file.name
    newStickerName.value = baseName.slice(0, 6)
  }
}

function clearDirectFile() {
  if (directPreviewUrl.value) {
    URL.revokeObjectURL(directPreviewUrl.value)
    directPreviewUrl.value = ''
  }
  directFile.value = null
}

function setDirectFile(file: File) {
  const lower = file.name.toLowerCase()
  if (!lower.endsWith('.webp') && !lower.endsWith('.gif') && !file.type.includes('webp') && !file.type.includes('gif')) {
    showToast('动图直传仅支持 .webp 或 .gif 动图文件！', 'warning')
    return
  }
  clearDirectFile()
  directFile.value = file
  directPreviewUrl.value = URL.createObjectURL(file)
  fillNameFromFile(file)
}

function handleDirectSelect(e: Event) {
  const input = e.target as HTMLInputElement
  if (input.files && input.files[0]) {
    setDirectFile(input.files[0])
  }
  input.value = ''
}

function handleDirectDrop(e: DragEvent) {
  directDragHover.value = false
  if (e.dataTransfer?.files && e.dataTransfer.files[0]) {
    setDirectFile(e.dataTransfer.files[0])
  }
}

function handleClose() {
  uploadMode.value = 'crop'
  newStickerName.value = ''
  newStickerPrice.value = 10
  newStickerSort.value = props.defaultSortOrder ?? 1
  resetMediaInputs()
  emit('update:open', false)
}

async function appendActiveModeMedia(
  formData: FormData,
  cleanName: string,
  requireMedia: boolean
): Promise<boolean> {
  if (uploadMode.value === 'crop') {
    if (!cropperRef.value?.hasCropper()) {
      if (requireMedia) {
        showToast('请先选择或粘贴贴纸图片！', 'warning')
        return false
      }
      return true
    }
    const blob = await cropperRef.value.getCroppedBlob({
      maxWidth: 512,
      maxHeight: 512,
      fillColor: 'transparent'
    })
    if (!blob) {
      showToast('图片裁剪生成失败，请重试！', 'error')
      return false
    }
    formData.append('file', blob, `${cleanName}.png`)
    return true
  }

  if (uploadMode.value === 'direct') {
    if (!directFile.value) {
      if (requireMedia) {
        showToast('请先选择 .webp 或 .gif 动图文件！', 'warning')
        return false
      }
      return true
    }
    formData.append('file', directFile.value, directFile.value.name)
    if (requireMedia) {
      formData.append('remove_background', 'false')
    }
    return true
  }

  const payload = framesUploaderRef.value?.getPayload()
  if (!payload || payload.files.length === 0) {
    if (requireMedia) {
      showToast('请先添加至少 1 张序列帧图片！', 'warning')
      return false
    }
    return true
  }
  payload.files.forEach((f) => formData.append('files', f, f.name))
  formData.append('fps', String(payload.fps))
  formData.append('pixel_upscale', String(payload.pixelUpscale))
  formData.append('remove_black_glow', String(payload.removeBlackGlow))
  formData.append('auto_crop', String(payload.autoCrop))
  return true
}

async function handleSubmitSticker() {
  if (!isEditMode.value && !props.seriesId) {
    showToast('未指定目标贴纸系列！', 'warning')
    return
  }
  const cleanName = newStickerName.value.trim()
  if (!cleanName) {
    showToast('请输入贴纸名称！', 'warning')
    return
  }
  if (cleanName.length > 6) {
    showToast('贴纸名称最多限制 6 个汉字/字符！', 'warning')
    return
  }

  submitting.value = true
  try {
    const formData = new FormData()
    formData.append('name', cleanName)
    formData.append('exchange_price', String(newStickerPrice.value))
    formData.append('sort_order', String(newStickerSort.value))

    const mediaReady = await appendActiveModeMedia(formData, cleanName, !isEditMode.value)
    if (!mediaReady) return

    if (isEditMode.value && props.editingSticker) {
      await apiClient.put(`/api/stickers/admin/stickers/${props.editingSticker.id}`, formData, {
        headers: { 'Content-Type': 'multipart/form-data' }
      })
      showToast('贴纸修改成功！', 'success')
    } else {
      formData.append('series_id', String(props.seriesId))
      const endpoint = uploadMode.value === 'frames' ? '/api/stickers/admin/upload-animated' : '/api/stickers/admin/upload'
      await apiClient.post(endpoint, formData, {
        headers: { 'Content-Type': 'multipart/form-data' }
      })
      showToast('贴纸上传成功！', 'success')
    }

    handleClose()
    emit('saved')
    emit('created')
  } catch {
    // 错误已由 apiClient 全局拦截器统一提示
  } finally {
    submitting.value = false
  }
}

onBeforeUnmount(() => {
  clearDirectFile()
})
</script>

<template>
  <BaseModal
    :open="open"
    :z-index="1200"
    dialog-style="width: 780px; max-width: 95%; max-height: 90vh; overflow-y: auto; padding: 22px 28px;"
    @close="handleClose"
  >
    <div class="modal-header">
      <span style="font-weight: 800; font-size: 1.15rem; color: var(--text-main);">
        {{ isEditMode ? '修改贴纸' : '新增贴纸' }} {{ seriesName ? `(${seriesName})` : '' }}
      </span>
      <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
    </div>

    <div class="upload-mode-tabs">
      <button type="button" class="mode-tab-btn" :class="{ active: uploadMode === 'crop' }" @click="uploadMode = 'crop'">
        🖼️ 静态图裁切
      </button>
      <button type="button" class="mode-tab-btn" :class="{ active: uploadMode === 'direct' }" @click="uploadMode = 'direct'">
        ✨ 动图直传 (.webp/.gif)
      </button>
      <button type="button" class="mode-tab-btn" :class="{ active: uploadMode === 'frames' }" @click="uploadMode = 'frames'">
        🎞️ 多帧合成动图
      </button>
    </div>

    <form class="sticker-upload-form" @submit.prevent="handleSubmitSticker">
      <div class="upload-left-column">
        <CropperDropzone
          v-show="uploadMode === 'crop'"
          ref="cropperRef"
          :open="open && uploadMode === 'crop'"
          :aspect-ratio="1"
          file-label="选择贴纸原始图片"
          placeholder-icon="🎨"
          placeholder-text="拖拽/粘贴图片或选择本地文件"
          dropzone-height="274px"
          input-class="form-control"
          :show-zoom-controls="true"
          crop-toolbar-label="裁剪控制 (1:1 正方形)"
          bottom-tip="💡 滚轮或按键可缩放图像，拖拽可移动位置，确保完整画面纳于选框中"
          clipboard-filename="clipboard_image.png"
          paste-success-tip="已粘贴贴纸图片！"
          clipboard-success-tip="已从剪贴板读取贴纸图片！"
          :existing-image-url="isEditMode ? (editingSticker?.image_url || '') : ''"
          existing-image-tip="当前贴纸 · 选图/拖拽/粘贴新图可替换"
          :cropper-extra-options="{ background: true, responsive: true, checkCrossOrigin: false }"
          @file-loaded="fillNameFromFile"
        />

        <div v-show="uploadMode === 'direct'" class="direct-upload-panel">
          <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; flex-shrink: 0;">
            <label class="form-label" style="margin: 0;">选择动图原文件 (跳过静态裁剪)</label>
            <button type="button" class="btn-outline-purple" style="padding: 4px 10px; font-size: 0.78rem;" @click="directInputRef?.click()">
              选择动图
            </button>
            <input
              ref="directInputRef"
              type="file"
              accept="image/webp,image/gif,.webp,.gif"
              style="display: none;"
              @change="handleDirectSelect"
            />
          </div>
          <div
            class="direct-dropzone media-upload-stage"
            :class="{
              'drag-hover': directDragHover,
              'has-media': Boolean(directPreviewUrl || (isEditMode && editingSticker?.image_url))
            }"
            @dragover.prevent="directDragHover = true"
            @dragleave="directDragHover = false"
            @drop.prevent="handleDirectDrop"
            @click="directInputRef?.click()"
          >
            <template v-if="directFile && directPreviewUrl">
              <img :src="directPreviewUrl" alt="动图预览" class="direct-preview-img" />
              <div class="direct-meta">{{ directFile.name }} · {{ formatFileSizeMB(directFile.size) }}</div>
            </template>
            <template v-else-if="isEditMode && editingSticker?.image_url">
              <img :src="editingSticker.image_url" alt="当前贴纸预览" class="direct-preview-img" />
              <div class="direct-meta">当前贴纸 · 点击或拖入新动图可替换</div>
            </template>
            <div v-else class="direct-empty">
              <div class="direct-empty-icon">✨</div>
              <div>点击或拖入 Animated WebP / GIF 文件</div>
              <div style="font-size: 0.75rem; opacity: 0.7;">原样保留全部动画帧与透明通道</div>
            </div>
          </div>
        </div>

        <StickerAnimatedFramesUploader
          v-show="uploadMode === 'frames'"
          ref="framesUploaderRef"
          :open="open && uploadMode === 'frames'"
          :edit-mode="isEditMode"
          @first-file-loaded="fillNameFromFile"
        />
      </div>

      <div class="upload-right-column">
        <div style="display: flex; flex-direction: column; gap: 14px;">
          <div class="form-group" style="margin: 0;">
            <label class="form-label">贴纸名称 (最多 6 字)</label>
            <input v-model="newStickerName" type="text" class="form-control" placeholder="例如：赵灵儿正" maxlength="6" required />
          </div>

          <div class="form-group" style="margin: 0;">
            <label class="form-label">所需蛋能量</label>
            <input v-model.number="newStickerPrice" type="number" class="form-control" min="0" required />
          </div>

          <div class="form-group" style="margin: 0;">
            <label class="form-label">内部排序</label>
            <input v-model.number="newStickerSort" type="number" class="form-control" min="0" required />
          </div>
        </div>

        <div style="display: flex; justify-content: flex-end; gap: 10px; margin-top: 15px;">
          <button type="button" class="btn btn-secondary" @click="handleClose">取消</button>
          <button type="submit" class="btn btn-primary-purple" :disabled="submitting">
            {{ submitting ? (isEditMode ? '保存中...' : '上传中...') : (isEditMode ? '保存修改' : '确定上传') }}
          </button>
        </div>
      </div>
    </form>
  </BaseModal>
</template>

<style scoped>
.upload-mode-tabs { display: flex; gap: 8px; margin-bottom: 16px; flex-wrap: wrap; }
.mode-tab-btn {
  padding: 6px 14px; border-radius: 999px; font-size: 0.82rem; font-weight: 700;
  border: 1px solid var(--card-border); background: rgba(255, 255, 255, 0.04);
  color: var(--text-muted); cursor: pointer; transition: all 0.2s;
}
.mode-tab-btn.active {
  background: linear-gradient(135deg, #8b5cf6, #7c3aed); border-color: #8b5cf6; color: #fff;
}
.sticker-upload-form {
  display: flex;
  gap: 24px;
  flex-wrap: wrap;
  align-items: stretch;
}
.upload-left-column {
  flex: 1.15;
  min-width: 290px;
  height: 430px;
  display: flex;
  flex-direction: column;
}
.upload-right-column {
  flex: 0.95;
  min-width: 240px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  justify-content: space-between;
}
.direct-upload-panel {
  height: 100%;
  display: flex;
  flex-direction: column;
}
.direct-dropzone {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  cursor: pointer;
  padding: 12px;
}
.direct-preview-img {
  max-width: calc(100% - 24px);
  max-height: calc(100% - 40px);
  object-fit: contain;
}
.direct-meta {
  position: absolute;
  bottom: 8px;
  right: 8px;
  background: rgba(15, 23, 42, 0.8);
  color: #e2e8f0;
  font-size: 0.72rem;
  padding: 2px 8px;
  border-radius: 10px;
}
.direct-empty {
  text-align: center;
  color: var(--text-muted);
  font-size: 0.84rem;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.direct-empty-icon {
  font-size: 2.2rem;
  opacity: 0.5;
  line-height: 1.1;
}
@media (max-width: 640px) {
  .upload-left-column {
    height: auto;
    min-height: 410px;
  }
}
</style>
