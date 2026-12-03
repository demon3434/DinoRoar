<script setup lang="ts">
import { ref, watch } from 'vue'
import apiClient from '@/api/client'
import { showToast } from '@/utils/toast'
import BaseModal from '@/components/common/BaseModal.vue'
import CropperDropzone from '@/components/common/CropperDropzone.vue'

const props = withDefaults(
  defineProps<{
    open: boolean
    seriesId: number | null
    seriesName?: string
    defaultSortOrder?: number
  }>(),
  {
    defaultSortOrder: 1
  }
)

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'created'): void
}>()

const newStickerName = ref('')
const newStickerPrice = ref(10)
const newStickerSort = ref(props.defaultSortOrder || 1)
const cropperRef = ref<InstanceType<typeof CropperDropzone> | null>(null)

watch(
  () => props.open,
  (isOpen) => {
    if (isOpen) {
      newStickerSort.value = props.defaultSortOrder ?? 1
    }
  },
  { immediate: true }
)

function handleFileLoaded(file: File) {
  if (!newStickerName.value) {
    const baseName = file.name.substring(0, file.name.lastIndexOf('.')) || file.name
    newStickerName.value = baseName.substring(0, 12)
  }
}

function handleClose() {
  newStickerName.value = ''
  newStickerPrice.value = 10
  newStickerSort.value = props.defaultSortOrder ?? 1
  cropperRef.value?.resetCropper()
  emit('update:open', false)
}

async function handleCreateSticker() {
  if (!props.seriesId) {
    showToast('未指定目标贴纸系列！', 'warning')
    return
  }
  if (!newStickerName.value.trim()) {
    showToast('请输入贴纸名称！', 'warning')
    return
  }
  if (!cropperRef.value?.hasCropper()) {
    showToast('请先选择或粘贴贴纸图片！', 'warning')
    return
  }

  const blob = await cropperRef.value.getCroppedBlob({
    width: 256,
    height: 256,
    fillColor: 'transparent'
  })
  if (!blob) {
    showToast('图片裁剪生成失败，请重试！', 'error')
    return
  }

  const formData = new FormData()
  formData.append('file', blob, `${newStickerName.value.trim()}.png`)
  formData.append('series_id', String(props.seriesId))
  formData.append('name', newStickerName.value.trim())
  formData.append('exchange_price', String(newStickerPrice.value))
  formData.append('sort_order', String(newStickerSort.value))

  try {
    await apiClient.post('/api/stickers/admin/upload', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    showToast('贴纸上传成功！', 'success')
    handleClose()
    emit('created')
  } catch {
    // 错误已由 apiClient 全局拦截器统一提示
  }
}
</script>

<template>
  <BaseModal
    :open="open"
    :z-index="1200"
    dialog-style="max-width: 760px; width: 95%; max-height: 90vh; overflow-y: auto; padding: 22px 28px;"
    @close="handleClose"
  >
    <div class="modal-header">
      <span style="font-weight: 800; font-size: 1.15rem; color: var(--text-main);">新增贴纸 {{ seriesName ? `(${seriesName})` : '' }}</span>
      <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
    </div>

    <form style="display: flex; gap: 24px; flex-wrap: wrap;" @submit.prevent="handleCreateSticker">
      <div style="flex: 1.1; min-width: 280px;">
        <CropperDropzone
          ref="cropperRef"
          :open="open"
          :aspect-ratio="1"
          file-label="选择贴纸原始图片"
          placeholder-icon="🎨"
          placeholder-text="拖拽/粘贴图片或选择本地文件"
          dropzone-height="250px"
          input-class="form-control"
          :show-zoom-controls="true"
          crop-toolbar-label="裁剪控制 (1:1 正方形)"
          bottom-tip="💡 滚轮或按键可缩放图像，拖拽可移动位置，确保完整画面纳于选框中"
          clipboard-filename="clipboard_image.png"
          paste-success-tip="已粘贴贴纸图片！"
          clipboard-success-tip="已从剪贴板读取贴纸图片！"
          :cropper-extra-options="{ background: true, responsive: true, checkCrossOrigin: false }"
          @file-loaded="handleFileLoaded"
        />
      </div>

      <div style="flex: 1; min-width: 260px; display: flex; flex-direction: column; gap: 14px; justify-content: space-between;">
        <div style="display: flex; flex-direction: column; gap: 14px;">
          <div class="form-group" style="margin: 0;">
            <label class="form-label">贴纸名称</label>
            <input v-model="newStickerName" type="text" class="form-control" placeholder="例如：水果恐龙" maxlength="12" required />
          </div>

          <div class="form-group" style="margin: 0;">
            <label class="form-label">所需蛋能量</label>
            <input v-model="newStickerPrice" type="number" class="form-control" min="0" required />
          </div>

          <div class="form-group" style="margin: 0;">
            <label class="form-label">内部排序</label>
            <input v-model="newStickerSort" type="number" class="form-control" min="0" required />
          </div>
        </div>

        <div style="display: flex; justify-content: flex-end; gap: 10px; margin-top: 15px;">
          <button type="button" class="btn btn-secondary" @click="handleClose">取消</button>
          <button type="submit" class="btn btn-primary-purple">确定上传</button>
        </div>
      </div>
    </form>
  </BaseModal>
</template>
