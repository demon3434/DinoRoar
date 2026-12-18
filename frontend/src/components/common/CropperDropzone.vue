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
    stageMaxWidth?: string
    inputClass?: string
    showZoomControls?: boolean
    cropToolbarLabel?: string
    bottomTip?: string
    clipboardFilename?: string
    pasteSuccessTip?: string
    clipboardSuccessTip?: string
    cropperExtraOptions?: Cropper.Options
    existingImageUrl?: string
    existingImageTip?: string
  }>(),
  {
    placeholderIcon: '🖼️',
    placeholderText: '拖拽/粘贴图片或点击上方选择文件',
    dropzoneHeight: '300px',
    stageMaxWidth: '100%',
    inputClass: 'form-control',
    showZoomControls: false,
    cropToolbarLabel: '',
    bottomTip: '',
    clipboardFilename: 'clipboard_image.png',
    pasteSuccessTip: '已粘贴图片！',
    clipboardSuccessTip: '已从剪贴板读取图片！',
    cropperExtraOptions: undefined,
    existingImageUrl: '',
    existingImageTip: ''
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
        class="cropper-dropzone media-upload-stage"
        :class="{
          'has-media': hasPlaceholder && Boolean(existingImageUrl),
          'clickable-stage': hasPlaceholder
        }"
        :style="{
          height: dropzoneHeight,
          maxWidth: stageMaxWidth,
          margin: stageMaxWidth && stageMaxWidth !== '100%' ? '0 auto' : undefined
        }"
        @dragover="handleDragOver"
        @drop="handleDrop"
        @click="hasPlaceholder ? fileInputRef?.click() : null"
      >
        <template v-if="hasPlaceholder && existingImageUrl">
          <img :src="existingImageUrl" alt="当前图片预览" class="existing-preview-img" />
          <span class="existing-preview-pill">{{ existingImageTip || '当前图片 · 选图/拖拽/粘贴可替换' }}</span>
        </template>
        <div v-else-if="hasPlaceholder" class="dropzone-placeholder">
          <span class="placeholder-icon">{{ placeholderIcon }}</span>
          <span class="placeholder-text">{{ placeholderText }}</span>
        </div>
        <img ref="imageRef" src="" style="display: none; max-height: 100%; max-width: 100%;" />
      </div>

      <div v-if="bottomTip" class="bottom-tip" :class="{ 'is-hidden': hasPlaceholder }">
        {{ bottomTip }}
      </div>
    </div>
  </div>
</template>

<style scoped>
.cropper-panel {
  height: 100%;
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
  min-height: 26px;
  margin-bottom: 6px;
}

.zoom-btn-group {
  display: flex;
  gap: 6px;
}

.cropper-dropzone {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
}

.clickable-stage {
  cursor: pointer;
}

.existing-preview-img {
  max-width: calc(100% - 24px);
  max-height: calc(100% - 40px);
  object-fit: contain;
  pointer-events: none;
}

.existing-preview-pill {
  position: absolute;
  bottom: 8px;
  right: 8px;
  background: rgba(15, 23, 42, 0.8);
  color: #e2e8f0;
  font-size: 0.72rem;
  padding: 2px 8px;
  border-radius: 10px;
  pointer-events: none;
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
  min-height: 18px;
  line-height: 18px;
  color: var(--text-muted);
  margin-top: 6px;
  text-align: center;
}

.bottom-tip.is-hidden {
  visibility: hidden;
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

