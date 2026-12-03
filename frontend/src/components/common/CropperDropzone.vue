<script setup lang="ts">
import { watch } from 'vue'
import type Cropper from 'cropperjs'
import { useImageCropper, type CroppedBlobOptions } from '@/composables/useImageCropper'

const props = withDefaults(
  defineProps<{
    open: boolean
    aspectRatio: number
    fileLabel: string
    placeholderIcon?: string
    placeholderText?: string
    dropzoneHeight?: string
    inputClass?: string
    showZoomControls?: boolean
    cropToolbarLabel?: string
    bottomTip?: string
    clipboardFilename?: string
    pasteSuccessTip?: string
    clipboardSuccessTip?: string
    cropperExtraOptions?: Cropper.Options
  }>(),
  {
    placeholderIcon: '🖼️',
    placeholderText: '拖拽/粘贴图片或点击上方选择文件',
    dropzoneHeight: '300px',
    inputClass: 'form-control',
    showZoomControls: false,
    cropToolbarLabel: '',
    bottomTip: '',
    clipboardFilename: 'clipboard_image.png',
    pasteSuccessTip: '已粘贴图片！',
    clipboardSuccessTip: '已从剪贴板读取图片！',
    cropperExtraOptions: undefined
  }
)

const emit = defineEmits<{
  (e: 'file-loaded', file: File): void
  (e: 'placeholder-change', empty: boolean): void
}>()

const {
  imageRef,
  fileInputRef,
  hasPlaceholder,
  hasCropper,
  resetCropper,
  setAspectRatio,
  zoomIn,
  zoomOut,
  resetCropBox,
  handleFileSelect,
  handleDragOver,
  handleDrop,
  pasteFromClipboard,
  getCroppedBlob
} = useImageCropper({
  isOpen: () => props.open,
  getAspectRatio: () => props.aspectRatio,
  clipboardFilename: props.clipboardFilename,
  pasteSuccessTip: props.pasteSuccessTip,
  clipboardSuccessTip: props.clipboardSuccessTip,
  cropperExtraOptions: props.cropperExtraOptions,
  onFileLoaded: (file) => emit('file-loaded', file)
})

watch(hasPlaceholder, (val) => {
  emit('placeholder-change', val)
})

watch(
  () => props.aspectRatio,
  (nextRatio) => {
    setAspectRatio(nextRatio)
  }
)

defineExpose({
  resetCropper,
  getCroppedBlob: (blobOpts: CroppedBlobOptions) => getCroppedBlob(blobOpts),
  hasCropper,
  hasPlaceholder
})
</script>

<template>
  <div class="cropper-panel">
    <div class="form-group" style="margin: 0;">
      <div class="cropper-label-row">
        <div class="cropper-label-left">
          <label class="form-label" style="margin: 0;">{{ fileLabel }}</label>
          <span
            class="clipboard-tip-icon"
            title="由于浏览器安全策略限制，直接点击按钮读取剪贴板仅在 HTTPS 或 localhost 环境下可用。但您依然可以直接在此弹窗内通过键盘 Ctrl + V 粘贴图片！"
          >❓</span>
        </div>
        <button
          type="button"
          class="btn-outline-purple paste-btn"
          @click="pasteFromClipboard"
        >
          📋 剪贴板粘贴
        </button>
      </div>
      <input
        ref="fileInputRef"
        type="file"
        accept="image/*"
        :class="inputClass"
        style="margin-top: 6px; width: 100%; box-sizing: border-box;"
        @change="handleFileSelect"
      />
    </div>

    <div>
      <div v-if="showZoomControls" class="zoom-toolbar">
        <label class="form-label" style="margin: 0;">{{ cropToolbarLabel }}</label>
        <div v-if="!hasPlaceholder" class="zoom-btn-group">
          <button type="button" class="btn-tool" title="放大" @click="zoomIn">🔍+</button>
          <button type="button" class="btn-tool" title="缩小" @click="zoomOut">🔍-</button>
          <button type="button" class="btn-tool" title="重置" @click="resetCropBox">🔄</button>
        </div>
      </div>

      <div
        class="cropper-dropzone"
        :style="{ height: dropzoneHeight }"
        @dragover="handleDragOver"
        @drop="handleDrop"
      >
        <div v-if="hasPlaceholder" class="dropzone-placeholder">
          <span class="placeholder-icon">{{ placeholderIcon }}</span>
          <span class="placeholder-text">{{ placeholderText }}</span>
        </div>
        <img ref="imageRef" src="" style="display: none; max-height: 100%; max-width: 100%;" />
      </div>

      <div v-if="bottomTip && !hasPlaceholder" class="bottom-tip">
        {{ bottomTip }}
      </div>
    </div>
  </div>
</template>

<style scoped>
.cropper-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.cropper-label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.cropper-label-left {
  display: flex;
  align-items: center;
  gap: 6px;
}

.clipboard-tip-icon {
  cursor: help;
  font-size: 0.85rem;
  color: var(--text-muted);
}

.paste-btn {
  padding: 2px 10px;
  font-size: 0.74rem;
  height: 26px;
  border-radius: 6px;
  margin: 0;
  border: 1px solid rgba(139, 92, 246, 0.4);
  cursor: pointer;
}

.zoom-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;
}

.zoom-btn-group {
  display: flex;
  gap: 6px;
}

.cropper-dropzone {
  width: 100%;
  box-sizing: border-box;
  border: 2px dashed var(--card-border, rgba(255, 255, 255, 0.12));
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--bg-surface, rgba(255, 255, 255, 0.01));
  position: relative;
  overflow: hidden;
}

.dropzone-placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  color: var(--text-muted);
  text-align: center;
  pointer-events: none;
}

.placeholder-icon {
  font-size: 2.2rem;
  opacity: 0.5;
}

.placeholder-text {
  font-size: 0.8rem;
  font-weight: 500;
}

.bottom-tip {
  font-size: 0.72rem;
  color: var(--text-muted);
  margin-top: 4px;
  text-align: center;
}

.btn-tool {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 2px 8px;
  font-size: 0.75rem;
  font-weight: 600;
  background: var(--bg-surface, #f3f4f6);
  border: 1px solid var(--card-border, #e5e7eb);
  border-radius: 6px;
  color: var(--text-main, #374151);
  cursor: pointer;
  transition: all 0.2s ease;
}

.btn-tool:hover {
  background: var(--accent-purple-light, rgba(124, 58, 237, 0.1));
  color: var(--accent-purple, #7c3aed);
  border-color: var(--accent-purple, #7c3aed);
}
</style>

