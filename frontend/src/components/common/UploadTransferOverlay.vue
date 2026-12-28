<script setup lang="ts">
import { computed } from 'vue'
import BaseModal from './BaseModal.vue'
import { formatFileSize } from '@/utils/format'

const props = withDefaults(
  defineProps<{
    open: boolean
    mode: 'upload' | 'pack'
    title?: string
    subtitle?: string
    progress?: number
    loadedBytes?: number
    totalBytes?: number
  }>(),
  {
    title: '',
    subtitle: '',
    progress: 0,
    loadedBytes: 0,
    totalBytes: 0
  }
)

const displayTitle = computed(() => {
  if (props.title) return props.title
  return props.mode === 'upload' ? '📤 正在上传并解析资源包...' : '📦 正在服务端准备导出压缩包...'
})

const displaySubtitle = computed(() => {
  if (props.subtitle) return props.subtitle
  if (props.mode === 'upload') {
    if (props.progress < 100) {
      if (props.totalBytes > 0) {
        return `已上传 ${formatFileSize(props.loadedBytes)} / ${formatFileSize(props.totalBytes)}（${props.progress}%）`
      }
      return `正在上传 ${props.progress}%`
    }
    return '上传完成，服务端正在流式解压与安全校验，请勿关闭页面...'
  }
  return '正在按原文件直存打包，大体积资源可能需要数十秒，请耐心等待...'
})

const isIndeterminate = computed(() => props.mode === 'pack' || props.progress >= 100)
</script>

<template>
  <BaseModal
    :open="open"
    :z-index="1400"
    :close-on-backdrop="false"
    :close-on-esc="false"
    dialog-style="max-width: 440px; width: 92%; padding: 24px 26px; border-radius: 16px;"
  >
    <div class="transfer-wrap">
      <div class="transfer-title">{{ displayTitle }}</div>
      <div class="transfer-bar-track">
        <div
          class="transfer-bar-fill"
          :class="{ indeterminate: isIndeterminate }"
          :style="isIndeterminate ? undefined : { width: `${Math.max(4, Math.min(100, progress))}%` }"
        />
      </div>
      <div class="transfer-sub">{{ displaySubtitle }}</div>
    </div>
  </BaseModal>
</template>

<style scoped>
.transfer-wrap {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.transfer-title {
  font-size: 1rem;
  font-weight: 800;
  color: var(--text-main);
}

.transfer-bar-track {
  width: 100%;
  height: 10px;
  border-radius: 999px;
  background: rgba(148, 163, 184, 0.2);
  overflow: hidden;
  position: relative;
}

.transfer-bar-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #7c3aed, #22c55e);
  transition: width 0.18s ease;
}

.transfer-bar-fill.indeterminate {
  width: 42%;
  position: absolute;
  animation: transfer-slide 1.2s ease-in-out infinite;
}

@keyframes transfer-slide {
  0% { left: -42%; }
  100% { left: 100%; }
}

.transfer-sub {
  font-size: 0.82rem;
  color: var(--text-muted);
  line-height: 1.5;
}
</style>

