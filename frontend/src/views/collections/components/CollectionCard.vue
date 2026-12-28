<script setup lang="ts">
import { computed } from 'vue'
import { Trash2 } from 'lucide-vue-next'
import type { AssetCollectionItem } from '@/api/collections'

const props = withDefaults(
  defineProps<{
    collection: AssetCollectionItem
    isExportMode?: boolean
    isSelectedForExport?: boolean
    exportSelectable?: boolean
    exportDisabledReason?: string
  }>(),
  {
    isExportMode: false,
    isSelectedForExport: false,
    exportSelectable: true,
    exportDisabledReason: '0 系列合集不可导出'
  }
)

const emit = defineEmits<{
  (e: 'edit', col: AssetCollectionItem): void
  (e: 'toggle-active', col: AssetCollectionItem): void
  (e: 'delete', col: AssetCollectionItem): void
  (e: 'jump-stickers', col: AssetCollectionItem): void
  (e: 'jump-canvases', col: AssetCollectionItem): void
  (e: 'toggle-export', col: AssetCollectionItem): void
  (e: 'dragstart', ev: DragEvent): void
  (e: 'dragover', ev: DragEvent): void
  (e: 'dragenter', ev: DragEvent): void
  (e: 'dragleave', ev: DragEvent): void
  (e: 'drop', ev: DragEvent): void
  (e: 'dragend'): void
}>()

const totalSeriesCount = computed(
  () => (props.collection.sticker_series_count || 0) + (props.collection.canvas_series_count || 0)
)

const deleteTooltip = computed(() => {
  if (totalSeriesCount.value > 0) {
    return `合集下仍有 ${totalSeriesCount.value} 个系列，请先迁移或删除后再删除合集`
  }
  return '删除空主题合集'
})

function handleCardClick() {
  if (!props.isExportMode) return
  if (props.exportSelectable) {
    emit('toggle-export', props.collection)
  }
}
</script>

<template>
  <div
    class="collection-card"
    :class="{
      'draggable-card': !isExportMode,
      'grayscale-active': !collection.is_active || (isExportMode && !exportSelectable),
      'export-selected': isExportMode && isSelectedForExport
    }"
    :style="isExportMode ? { cursor: exportSelectable ? 'pointer' : 'not-allowed' } : undefined"
    :title="isExportMode && !exportSelectable ? exportDisabledReason : undefined"
    :draggable="!isExportMode"
    @click="handleCardClick"
    @dragstart="!isExportMode && emit('dragstart', $event)"
    @dragover="!isExportMode && emit('dragover', $event)"
    @dragenter="!isExportMode && emit('dragenter', $event)"
    @dragleave="!isExportMode && emit('dragleave', $event)"
    @drop="!isExportMode && emit('drop', $event)"
    @dragend="!isExportMode && emit('dragend')"
  >
    <div class="collection-cover-wrap">
      <img
        :src="collection.cover_image_url || '/static/images/default_collections/col_8001_dino_park.webp'"
        :alt="collection.name"
        class="collection-cover-img"
        onerror="this.src='/static/images/default_canvases/canvas_fallback_4_3.jpg'"
      />
      <span class="collection-cover-badge">#{{ collection.id }} · 排序 {{ collection.sort_order }}</span>
      <span v-if="!collection.is_active && !isExportMode" class="collection-status-pill">🚫 已停用</span>

      <template v-if="isExportMode">
        <input
          v-if="exportSelectable"
          type="checkbox"
          class="batch-move-checkbox"
          :checked="isSelectedForExport"
          title="勾选/取消导出此主题合集"
          @click.stop="emit('toggle-export', collection)"
        />
        <span v-else class="export-disabled-pill">{{ exportDisabledReason }}</span>
      </template>
    </div>

    <div class="collection-card-body">
      <div style="display: flex; justify-content: space-between; align-items: center; gap: 8px;">
        <h3 class="collection-card-title" :title="collection.name">{{ collection.name }}</h3>
        <span
          v-if="isExportMode && isSelectedForExport"
          style="font-size: 0.72rem; font-weight: 800; color: #8b5cf6; white-space: nowrap;"
        >
          已选导出
        </span>
      </div>

      <div class="collection-card-desc" :title="collection.description || ''">
        {{ collection.description || '暂无主题合集简介' }}
      </div>

      <div class="collection-stats-row">
        <button
          type="button"
          class="collection-stat-chip"
          :disabled="isExportMode || collection.sticker_series_count === 0"
          :style="collection.sticker_series_count === 0 || isExportMode ? { opacity: 0.6, cursor: isExportMode ? 'inherit' : 'not-allowed' } : undefined"
          :title="
            isExportMode
              ? '导出模式下点击卡片可勾选/取消'
              : collection.sticker_series_count === 0
                ? '该合集下暂无贴纸系列，请前往「贴纸管理」点击「+ 新建系列」选择此合集'
                : '进入该合集的贴纸系列管理'
          "
          @click.stop="!isExportMode && emit('jump-stickers', collection)"
        >
          🦄 贴纸 {{ collection.sticker_series_count }} 系列 ({{ collection.sticker_count }}枚)
        </button>
        <button
          type="button"
          class="collection-stat-chip"
          :disabled="isExportMode || collection.canvas_series_count === 0"
          :style="collection.canvas_series_count === 0 || isExportMode ? { opacity: 0.6, cursor: isExportMode ? 'inherit' : 'not-allowed' } : undefined"
          :title="
            isExportMode
              ? '导出模式下点击卡片可勾选/取消'
              : collection.canvas_series_count === 0
                ? '该合集下暂无画布系列，请前往「画布管理」点击「+ 新建系列」选择此合集'
                : '进入该合集的画布系列管理'
          "
          @click.stop="!isExportMode && emit('jump-canvases', collection)"
        >
          🖼️ 画布 {{ collection.canvas_series_count }} 系列 ({{ collection.canvas_set_count }}套)
        </button>
      </div>

      <div v-if="!isExportMode" class="folder-btn-bar series-action-bar" style="margin-top: auto; padding-top: 6px;" @click.stop>
        <button
          type="button"
          class="series-action-btn btn-status-toggle"
          :class="{ 'btn-enable': !collection.is_active }"
          :title="collection.is_active ? '停用此主题合集（联动下架全部在售资产）' : '启用此主题合集'"
          @click="emit('toggle-active', collection)"
        >
          <span v-if="collection.is_active" aria-hidden="true">🚫</span>
          <svg
            v-else
            width="14"
            height="14"
            viewBox="0 0 24 24"
            fill="none"
            stroke="#10b981"
            stroke-width="2.5"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path d="M3 12a9 9 0 1 0 3-6.7L3 8" />
            <path d="M3 3v5h5" />
          </svg>
        </button>

        <button
          type="button"
          class="series-action-btn edit-btn"
          title="编辑主题合集及 4:3 封面"
          @click="emit('edit', collection)"
        >
          ✏️
        </button>

        <button
          type="button"
          class="series-action-btn del-btn"
          :class="{ disabled: totalSeriesCount > 0 }"
          :disabled="totalSeriesCount > 0"
          :title="deleteTooltip"
          @click="emit('delete', collection)"
        >
          <Trash2 :size="15" :stroke-width="2.2" aria-hidden="true" />
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.export-disabled-pill {
  position: absolute;
  top: 10px;
  right: 10px;
  background: rgba(15, 23, 42, 0.85);
  color: #cbd5e1;
  font-size: 0.7rem;
  font-weight: 700;
  padding: 3px 8px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.16);
}
</style>
