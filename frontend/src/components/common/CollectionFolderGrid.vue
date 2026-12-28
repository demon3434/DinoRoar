<script setup lang="ts">
import type { AssetCollectionItem } from '@/api/collections'

const props = defineProps<{
  collections: AssetCollectionItem[]
  assetType: 'STICKER' | 'CANVAS_SET'
  isExportMode: boolean
  selectedExportCollectionIds: number[]
}>()

const emit = defineEmits<{
  (e: 'enter', collectionId: number): void
  (e: 'toggle-collection-export', collectionId: number): void
}>()

function getCollectionSeriesCount(col: AssetCollectionItem): number {
  return props.assetType === 'STICKER' ? col.sticker_series_count : col.canvas_series_count
}

function getCollectionItemSummary(col: AssetCollectionItem): string {
  const sCount = getCollectionSeriesCount(col)
  const unitLabel =
    props.assetType === 'STICKER'
      ? `${col.sticker_count || 0} 枚贴纸`
      : `${col.canvas_set_count || 0} 套画布`
  return `${sCount} 系列 · ${unitLabel}`
}

function isCollectionExportChecked(colId: number): boolean {
  return props.selectedExportCollectionIds.includes(colId)
}

function handleCardClick(col: AssetCollectionItem) {
  if (props.isExportMode) {
    if (getCollectionSeriesCount(col) > 0) {
      emit('toggle-collection-export', col.id)
    }
    return
  }
  emit('enter', col.id)
}
</script>

<template>
  <div class="collections-grid">
    <div
      v-for="col in collections"
      :key="col.id"
      class="collection-card"
      :class="{
        'grayscale-active': !col.is_active,
        'export-selected': isExportMode && isCollectionExportChecked(col.id)
      }"
      style="cursor: pointer;"
      @click="handleCardClick(col)"
    >
      <div class="collection-cover-wrap">
        <img
          :src="col.cover_image_url || '/static/images/default_collections/col_8001_dino_park.webp'"
          :alt="col.name"
          class="collection-cover-img"
          loading="lazy"
          decoding="async"
          onerror="this.src='/static/images/default_canvases/canvas_fallback_4_3.jpg'"
        />
        <span class="collection-cover-badge">{{ getCollectionItemSummary(col) }}</span>
        <span v-if="!col.is_active" class="collection-status-pill">🚫 已停用</span>

        <input
          v-if="isExportMode && getCollectionSeriesCount(col) > 0"
          type="checkbox"
          class="batch-move-checkbox"
          :checked="isCollectionExportChecked(col.id)"
          title="勾选/取消整合集导出"
          @click.stop="emit('toggle-collection-export', col.id)"
        />
      </div>

      <div class="collection-card-body">
        <div style="display: flex; justify-content: space-between; align-items: center; gap: 8px;">
          <h3 class="collection-card-title" :title="col.name">📁 {{ col.name }}</h3>
          <span
            v-if="isExportMode && isCollectionExportChecked(col.id)"
            style="font-size: 0.72rem; font-weight: 800; color: #8b5cf6; white-space: nowrap;"
          >
            已选整合集
          </span>
        </div>

        <div class="collection-card-desc">
          {{
            getCollectionSeriesCount(col) === 0
              ? '暂无下属系列，点击进入即可新建或导入'
              : col.description || '点击进入查看合集下属系列'
          }}
        </div>
      </div>
    </div>
  </div>
</template>
