<script setup lang="ts">
import { computed } from 'vue'
import { Trash2 } from 'lucide-vue-next'
import type { AssetCollectionItem } from '@/api/collections'

const props = defineProps<{
  collection: AssetCollectionItem
}>()

const emit = defineEmits<{
  (e: 'edit', col: AssetCollectionItem): void
  (e: 'toggle-active', col: AssetCollectionItem): void
  (e: 'delete', col: AssetCollectionItem): void
  (e: 'jump-stickers', col: AssetCollectionItem): void
  (e: 'jump-canvases', col: AssetCollectionItem): void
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
</script>

<template>
  <div
    class="collection-card draggable-card"
    :class="{ 'grayscale-active': !collection.is_active }"
    draggable="true"
    @dragstart="emit('dragstart', $event)"
    @dragover="emit('dragover', $event)"
    @dragenter="emit('dragenter', $event)"
    @dragleave="emit('dragleave', $event)"
    @drop="emit('drop', $event)"
    @dragend="emit('dragend')"
  >
    <div class="collection-cover-wrap">
      <img
        :src="collection.cover_image_url || '/static/images/default_collections/col_8001_dino_park.webp'"
        :alt="collection.name"
        class="collection-cover-img"
        onerror="this.src='/static/images/default_canvases/canvas_fallback_4_3.jpg'"
      />
      <span class="collection-cover-badge">#{{ collection.id }} · 排序 {{ collection.sort_order }}</span>
      <span v-if="!collection.is_active" class="collection-status-pill">🚫 已停用</span>
    </div>

    <div class="collection-card-body">
      <h3 class="collection-card-title" :title="collection.name">{{ collection.name }}</h3>
      <div class="collection-card-desc" :title="collection.description || ''">
        {{ collection.description || '暂无主题合集简介' }}
      </div>

      <div class="collection-stats-row">
        <button
          type="button"
          class="collection-stat-chip"
          :disabled="collection.sticker_series_count === 0"
          :style="collection.sticker_series_count === 0 ? { opacity: 0.48, cursor: 'not-allowed' } : undefined"
          :title="
            collection.sticker_series_count === 0
              ? '该合集下暂无贴纸系列，请前往「贴纸管理」点击「+ 新建系列」选择此合集'
              : '进入该合集的贴纸系列管理'
          "
          @click.stop="emit('jump-stickers', collection)"
        >
          🦄 贴纸 {{ collection.sticker_series_count }} 系列 ({{ collection.sticker_count }}枚)
        </button>
        <button
          type="button"
          class="collection-stat-chip"
          :disabled="collection.canvas_series_count === 0"
          :style="collection.canvas_series_count === 0 ? { opacity: 0.48, cursor: 'not-allowed' } : undefined"
          :title="
            collection.canvas_series_count === 0
              ? '该合集下暂无画布系列，请前往「画布管理」点击「+ 新建系列」选择此合集'
              : '进入该合集的画布系列管理'
          "
          @click.stop="emit('jump-canvases', collection)"
        >
          🖼️ 画布 {{ collection.canvas_series_count }} 系列 ({{ collection.canvas_set_count }}套)
        </button>
      </div>

      <div class="folder-btn-bar series-action-bar" style="margin-top: auto; padding-top: 6px;" @click.stop>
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

