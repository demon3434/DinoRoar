<script setup lang="ts">
import { computed } from 'vue'
import type { CollectionBundleEstimateResponse } from '@/api/assetIo'
import { formatFileSize } from '@/utils/format'

const props = defineProps<{
  includeStickers: boolean
  includeCanvases: boolean
  selectedCount: number
  selectableCount: number
  allSelected: boolean
  estimate: CollectionBundleEstimateResponse | null
  estimating: boolean
  estimateSlow: boolean
}>()

const emit = defineEmits<{
  (e: 'toggle-stickers'): void
  (e: 'toggle-canvases'): void
  (e: 'toggle-select-all'): void
  (e: 'submit-export'): void
  (e: 'exit-export'): void
}>()

const modeBadge = computed(() => {
  if (props.includeStickers && props.includeCanvases) return '主题综合包 (2.0)'
  if (props.includeStickers) return '标准贴纸包 (2.0)'
  return '标准画布包 (2.0)'
})

const limitLabel = computed(() => {
  if (!props.estimate) return ''
  return props.estimate.limit_mb === 0 ? '不限制' : `${props.estimate.limit_mb} MB`
})
</script>

<template>
  <div class="col-export-bar">
    <div class="col-export-left">
      <span class="export-label">导出包含品类：</span>
      <label class="export-chip-check" :class="{ active: includeStickers }">
        <input
          type="checkbox"
          :checked="includeStickers"
          @change.prevent="emit('toggle-stickers')"
        />
        🦄 贴纸
      </label>
      <label class="export-chip-check" :class="{ active: includeCanvases }">
        <input
          type="checkbox"
          :checked="includeCanvases"
          @change.prevent="emit('toggle-canvases')"
        />
        🖼️ 画布
      </label>

      <span class="mode-pill">产物：{{ modeBadge }}</span>

      <span
        v-if="selectedCount > 0 && estimate"
        class="estimate-pill"
        :class="{ over: estimate.exceeds_limit }"
      >
        预计约 {{ formatFileSize(estimate.estimated_bytes) }} / 上限 {{ limitLabel }}
        <span v-if="estimate.exceeds_limit">（已超限）</span>
      </span>
      <span v-else-if="selectedCount > 0 && estimating && estimateSlow" class="estimate-pill muted">
        体积估算较慢，可直接点击确认导出
      </span>
      <span v-else-if="selectedCount > 0 && estimating" class="estimate-pill muted">
        正在估算体积...
      </span>
    </div>

    <div class="col-export-right">
      <label class="export-select-all" :class="{ disabled: selectableCount === 0 }">
        <input
          type="checkbox"
          :checked="allSelected && selectableCount > 0"
          :disabled="selectableCount === 0"
          @change="emit('toggle-select-all')"
        />
        全选可导出 ({{ selectableCount }})
      </label>
      <button type="button" class="btn btn-primary-purple toolbar-btn" @click="emit('submit-export')">
        🚀 确认导出 ({{ selectedCount }})
      </button>
      <button type="button" class="logout-btn toolbar-btn" @click="emit('exit-export')">
        退出导出
      </button>
    </div>
  </div>
</template>

<style scoped>
.col-export-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  padding: 12px 16px;
  margin-bottom: 18px;
  border-radius: 14px;
  background: var(--surface-subtle);
  border: 1.5px solid rgba(139, 92, 246, 0.35);
}

.col-export-left,
.col-export-right {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.export-label {
  font-size: 0.82rem;
  font-weight: 800;
  color: var(--text-main);
}

.export-chip-check {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 0.82rem;
  font-weight: 700;
  color: var(--text-muted);
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid var(--card-border);
  background: transparent;
  cursor: pointer;
  user-select: none;
}

.export-chip-check input {
  accent-color: #7c3aed;
  cursor: pointer;
}

.export-chip-check.active {
  color: var(--text-main);
  border-color: #8b5cf6;
  background: rgba(139, 92, 246, 0.14);
}

.mode-pill {
  font-size: 0.74rem;
  font-weight: 700;
  color: #a78bfa;
  background: rgba(139, 92, 246, 0.12);
  padding: 3px 9px;
  border-radius: 999px;
}

.estimate-pill {
  font-size: 0.75rem;
  font-weight: 800;
  padding: 3px 10px;
  border-radius: 999px;
  background: rgba(34, 197, 94, 0.14);
  color: #22c55e;
  border: 1px solid rgba(34, 197, 94, 0.3);
}

.estimate-pill.over {
  background: rgba(239, 68, 68, 0.14);
  color: #ef4444;
  border-color: rgba(239, 68, 68, 0.38);
}

.estimate-pill.muted {
  background: rgba(148, 163, 184, 0.14);
  color: var(--text-muted);
  border-color: var(--card-border);
}

.export-select-all {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 0.82rem;
  font-weight: 800;
  color: #7c3aed;
  cursor: pointer;
  user-select: none;
}

.export-select-all.disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.export-select-all input {
  accent-color: #7c3aed;
  width: 16px;
  height: 16px;
}

.toolbar-btn {
  margin: 0;
  height: 36px;
  padding: 0 14px;
  white-space: nowrap;
}
</style>

