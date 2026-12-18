<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import apiClient from '@/api/client'
import { showToast } from '@/utils/toast'
import {
  STANDARD_CANVAS_RATIOS,
  type StandardCanvasRatio,
  appendImageVersion,
  findValidCanvasInstance,
  getCanvasImageVersionKey,
  resolveEffectiveCanvasRatio
} from '@/utils/canvasRatios'
import BaseModal from '@/components/common/BaseModal.vue'
import CropperDropzone from '@/components/common/CropperDropzone.vue'

interface CanvasInstance {
  id: number
  set_id: number
  aspect_ratio: string
  image_url: string
  is_deleted?: boolean
}

interface CanvasSet {
  id: number
  series_id: number
  name: string
  description?: string
  exchange_price: number
  sort_order: number
  is_active: boolean
  instances: CanvasInstance[]
}

export interface CanvasUploadedPayload {
  setId: number
  aspectRatio: string
  uploadedAt: number
}

const props = defineProps<{
  open: boolean
  targetSet: CanvasSet | null
  initialRatio?: string
  imageVersionMap?: Record<string, number>
}>()

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'uploaded', payload: CanvasUploadedPayload): void
}>()

const RATIO_META_MAP: Record<StandardCanvasRatio, { value: number; desc: string }> = {
  '16:9': { value: 16 / 9, desc: '横向宽屏' },
  '4:3': { value: 4 / 3, desc: '小横屏' },
  '1:1': { value: 1.0, desc: '正方形' },
  '2:1': { value: 2.0, desc: '超宽横幅' }
}

const selectedRatio = ref<StandardCanvasRatio>('16:9')
const cropperRef = ref<InstanceType<typeof CropperDropzone> | null>(null)
const cropperPlaceholder = ref(true)
const isUploading = ref(false)

const currentAspectRatio = computed(() => RATIO_META_MAP[selectedRatio.value]?.value || 16 / 9)

function isStandardRatio(ratio?: string): ratio is StandardCanvasRatio {
  return Boolean(ratio && ratio in RATIO_META_MAP)
}

const ratioOptions = computed(() =>
  STANDARD_CANVAS_RATIOS.map((ratio) => {
    const existingInst = findValidCanvasInstance(props.targetSet?.instances, ratio)
    const hasImage = Boolean(existingInst?.image_url)
    const version = props.targetSet
      ? props.imageVersionMap?.[getCanvasImageVersionKey(props.targetSet.id, ratio)]
      : undefined
    return {
      value: ratio,
      desc: RATIO_META_MAP[ratio].desc,
      hasImage,
      existingUrl: hasImage ? appendImageVersion(existingInst?.image_url, version) : '',
      label: `${ratio} 比例 (${RATIO_META_MAP[ratio].desc} · ${hasImage ? '已上传，将覆盖' : '未上传'})`
    }
  })
)

const currentRatioOption = computed(
  () => ratioOptions.value.find((item) => item.value === selectedRatio.value) || ratioOptions.value[0]
)

const currentRatioHasExisting = computed(() => Boolean(currentRatioOption.value?.hasImage))
const currentRatioExistingUrl = computed(() => currentRatioOption.value?.existingUrl || '')

watch(
  () => props.open,
  (isOpen) => {
    if (isOpen) {
      const preferred = isStandardRatio(props.initialRatio) ? props.initialRatio : null
      const fallback = resolveEffectiveCanvasRatio(props.targetSet?.instances, preferred)
      selectedRatio.value = preferred || (isStandardRatio(fallback || undefined) ? (fallback as StandardCanvasRatio) : '16:9')
      cropperPlaceholder.value = true
      isUploading.value = false
    } else {
      cropperRef.value?.resetCropper()
      cropperPlaceholder.value = true
      isUploading.value = false
    }
  }
)

function handleClose() {
  cropperPlaceholder.value = true
  isUploading.value = false
  cropperRef.value?.resetCropper()
  emit('update:open', false)
}

async function handleUploadCroppedCanvas() {
  if (!props.targetSet) return
  if (!cropperRef.value?.hasCropper()) {
    showToast('请先选择并裁剪图片', 'info')
    return
  }

  const rVal = currentAspectRatio.value
  const targetWidth = 1440
  const targetHeight = Math.round(targetWidth / rVal)

  isUploading.value = true
  const blob = await cropperRef.value.getCroppedBlob({
    width: targetWidth,
    height: targetHeight
  })
  if (!blob) {
    showToast('裁剪处理失败', 'error')
    isUploading.value = false
    return
  }

  const targetSetId = props.targetSet.id
  const targetRatio = selectedRatio.value
  const formData = new FormData()
  formData.append('set_id', String(targetSetId))
  formData.append('canvas_set_id', String(targetSetId))
  formData.append('aspect_ratio', targetRatio)
  formData.append('file', blob, `canvas_${targetSetId}_${targetRatio.replace(':', '_')}.png`)

  try {
    await apiClient.post('/api/canvases/admin/upload', formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    const payload: CanvasUploadedPayload = {
      setId: targetSetId,
      aspectRatio: targetRatio,
      uploadedAt: Date.now()
    }
    showToast('画布图片上传成功！', 'success')
    handleClose()
    emit('uploaded', payload)
  } catch {
    // 错误已由 apiClient 全局拦截器统一提示
  } finally {
    isUploading.value = false
  }
}
</script>

<template>
  <BaseModal
    :open="open && !!targetSet"
    :z-index="1200"
    overlay-class="modal admin-modal"
    dialog-class="modal-content modal-dialog-custom"
    dialog-style="width: 860px; max-width: 95%; max-height: 90vh; overflow-y: auto; padding: 22px 28px;"
    @close="handleClose"
  >
    <template v-if="targetSet">
      <div class="modal-header">
        <h3 class="modal-title" style="font-weight: 800; font-size: 1.15rem; color: var(--text-main); margin: 0;">
          上传并裁剪画布图片 · {{ targetSet.name }}
        </h3>
        <span class="modal-close-icon" title="关闭" style="cursor: pointer; font-size: 1.5rem;" @click="handleClose">✕</span>
      </div>

      <div style="display: flex; gap: 25px; align-items: stretch; margin-top: 10px; flex-wrap: wrap;">
        <div style="flex: 1.2; min-width: 320px; text-align: left;">
          <CropperDropzone
            ref="cropperRef"
            :open="open"
            :aspect-ratio="currentAspectRatio"
            :existing-image-url="currentRatioExistingUrl"
            :existing-image-tip="`当前 ${selectedRatio} 底图 · 选图/拖拽/粘贴可替换`"
            file-label="选择本地底图"
            placeholder-icon="🖼️"
            placeholder-text="拖拽/粘贴图片或点击上方选择文件"
            dropzone-height="320px"
            input-class="form-control-input"
            clipboard-filename="clipboard_canvas.png"
            paste-success-tip="已粘贴底图！"
            clipboard-success-tip="已从剪贴板读取底图！"
            :cropper-extra-options="{ viewMode: 1, guides: true, center: true, highlight: false, cropBoxMovable: true, cropBoxResizable: true }"
            @placeholder-change="cropperPlaceholder = $event"
          />
        </div>

        <div style="flex: 0.8; min-width: 260px; display: flex; flex-direction: column; gap: 15px; justify-content: space-between; text-align: left;">
          <div>
            <div class="form-group">
              <label style="font-weight: 700; color: var(--text-muted); font-size: 0.82rem; margin-bottom: 6px; display: block;">选择目标宽高比</label>
              <select
                v-model="selectedRatio"
                class="form-control-input"
                style="padding: 0 8px; width: 100%; height: 38px; box-sizing: border-box;"
              >
                <option v-for="opt in ratioOptions" :key="opt.value" :value="opt.value">
                  {{ opt.label }}
                </option>
              </select>
              <div class="ratio-status-pill" :class="{ 'is-overwrite': currentRatioHasExisting }">
                <span v-if="currentRatioHasExisting">🔄 当前 {{ selectedRatio }} 已有底图，确认上传将直接覆盖</span>
                <span v-else>✨ 当前 {{ selectedRatio }} 尚未上传，确认后将补传该比例</span>
              </div>
            </div>
            <div class="crop-guide-card">
              💡 <b>提示说明：</b><br />
              您可以在左侧框内拖动/缩放选框进行裁剪，选框已限制在原图物理边界内，避免产生黑边。图片将统一物理重采样为宽度 <b>1440px</b> 格式化存储，杜绝拉伸变形。
            </div>
          </div>

          <div style="display: flex; gap: 10px; justify-content: flex-end; margin-top: 20px;">
            <button type="button" class="btn btn-secondary" style="padding: 8px 16px; font-size: 0.82rem;" @click="handleClose">取消</button>
            <button
              type="button"
              class="btn btn-primary"
              :disabled="cropperPlaceholder || isUploading"
              style="padding: 8px 20px; font-size: 0.82rem;"
              @click="handleUploadCroppedCanvas"
            >
              {{ isUploading ? '正在上传...' : '裁剪并上传' }}
            </button>
          </div>
        </div>
      </div>
    </template>
  </BaseModal>
</template>

<style scoped>
.modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 15px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--card-border);
}

:deep(.form-control-input) {
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  border-radius: 10px;
  color: var(--text-main);
  padding: 8px 12px;
  font-size: 0.85rem;
  outline: none;
  transition: border-color 0.2s;
}

:deep(.form-control-input:focus) {
  border-color: var(--primary);
}

.ratio-status-pill {
  margin-top: 8px;
  padding: 6px 10px;
  border-radius: 8px;
  font-size: 0.74rem;
  font-weight: 600;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  color: var(--text-muted);
}

.ratio-status-pill.is-overwrite {
  background: var(--accent-soft);
  border-color: var(--accent-border);
  color: var(--text-main);
}

.crop-guide-card {
  font-size: 0.78rem;
  color: var(--text-muted);
  line-height: 1.5;
  margin-top: 10px;
  background: var(--surface-subtle);
  padding: 12px;
  border-radius: 8px;
  border: 1px solid var(--card-border);
}

.btn-primary {
  background: linear-gradient(135deg, var(--primary), var(--primary-hover));
  border: none;
  color: white;
  padding: 8px 20px;
  border-radius: 8px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.2s;
}

.btn-primary:hover:not(:disabled) {
  transform: translateY(-2px);
  box-shadow: 0 5px 15px var(--accent-soft);
}

.btn-primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.btn-secondary {
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  color: var(--text-main);
  padding: 8px 16px;
  border-radius: 8px;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.2s;
}

.btn-secondary:hover {
  background: var(--surface-hover);
}

.modal-close-icon {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(239, 68, 68, 0.1);
  border: 1px solid rgba(239, 68, 68, 0.25);
  color: #ef4444;
  font-size: 1.1rem;
  font-weight: 800;
  transition: all 0.2s ease;
}

.modal-close-icon:hover {
  background: #ef4444 !important;
  border-color: #ef4444 !important;
  color: #ffffff !important;
  transform: scale(1.1);
  box-shadow: 0 2px 8px rgba(239, 68, 68, 0.35);
}
</style>
