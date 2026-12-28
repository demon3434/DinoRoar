<script setup lang="ts">
import { computed } from 'vue'
import type { CanvasSeriesSummary } from '@/api/assetAdmin'
import {
  appendImageVersion,
  buildCanvasThumbUrl,
  getCanvasImageVersionKey,
  handleCanvasThumbError
} from '@/utils/canvasRatios'
import AssetSeriesActionBar from '@/components/common/AssetSeriesActionBar.vue'

const props = defineProps<{
  series: CanvasSeriesSummary
  isExportMode: boolean
  isSelectedForExport: boolean
  imageVersionMap?: Record<string, number>
  isBatchMoveMode?: boolean
  isSelectedForMove?: boolean
  collectionBadgeName?: string | null
}>()

const emit = defineEmits<{
  (e: 'click'): void
  (e: 'toggle-export'): void
  (e: 'toggle-move-select'): void
  (e: 'move-collection', ev: Event): void
  (e: 'edit-series', series: CanvasSeriesSummary): void
  (e: 'toggle-active', ev: Event): void
  (e: 'delete', ev: Event): void
  (e: 'dragstart', ev: DragEvent): void
  (e: 'dragover', ev: DragEvent): void
  (e: 'dragenter', ev: DragEvent): void
  (e: 'dragleave', ev: DragEvent): void
  (e: 'drop', ev: DragEvent): void
  (e: 'dragend'): void
}>()

const isBuiltinSeries = computed(
  () => props.series.name === '恐龙世界' || props.series.id === 1 || Boolean(props.series.has_builtin_set)
)

function getPreviewThumb(index: number): { src: string; fallback: string } | null {
  const preview = props.series.previews?.[index]
  if (!preview?.image_url) return null
  const version = props.imageVersionMap?.[getCanvasImageVersionKey(preview.set_id, preview.aspect_ratio)]
  const fallback = appendImageVersion(preview.image_url, version)
  const src = preview.instance_id ? buildCanvasThumbUrl(preview.instance_id, 360, version) : fallback
  return { src, fallback }
}
</script>

<template>
  <div
    class="folder-card"
    :class="{
      'grayscale-active': !series.is_active,
      'export-mode-active': isExportMode,
      'export-selected': isExportMode && isSelectedForExport
    }"
    :draggable="!isExportMode && !isBatchMoveMode && !collectionBadgeName"
    @click="isBatchMoveMode ? emit('toggle-move-select') : emit('click')"
    @dragstart="emit('dragstart', $event)"
    @dragover="emit('dragover', $event)"
    @dragenter="emit('dragenter', $event)"
    @dragleave="emit('dragleave', $event)"
    @drop="emit('drop', $event)"
    @dragend="emit('dragend')"
  >
    <div class="folder-count-badge">{{ series.item_count || 0 }}</div>

    <input
      v-if="isExportMode"
      type="checkbox"
      class="card-export-checkbox"
      :checked="isSelectedForExport"
      @click.stop="emit('toggle-export')"
    />
    <input
      v-else-if="isBatchMoveMode"
      type="checkbox"
      class="batch-move-checkbox"
      :checked="Boolean(isSelectedForMove)"
      @click.stop="emit('toggle-move-select')"
    />
    <span
      v-else-if="collectionBadgeName"
      class="series-collection-pill"
      style="position: absolute; top: 4px; right: 4px; z-index: 9;"
      :title="`所属主题合集：${collectionBadgeName}`"
    >
      📚 {{ collectionBadgeName }}
    </span>

    <div class="folder-title-box">
      <div class="folder-name-text" :title="series.name">
        {{ series.name }}
      </div>
    </div>

    <div class="folder-icon-wrapper">
      <div class="tianzi-grid">
        <div v-for="i in 4" :key="i" class="tianzi-cell">
          <img
            v-if="getPreviewThumb(i - 1)"
            :src="getPreviewThumb(i - 1)!.src"
            alt="preview"
            loading="lazy"
            decoding="async"
            @error="handleCanvasThumbError($event, getPreviewThumb(i - 1)!.fallback)"
          />
        </div>
      </div>
      <div v-if="!series.is_active" class="folder-ban-badge" title="该系列已停用">
        🚫
      </div>
    </div>

    <AssetSeriesActionBar
      :is-active="series.is_active"
      :is-builtin="isBuiltinSeries"
      :show-move-collection="true"
      asset-noun="画布系列"
      @toggle-active="emit('toggle-active', $event)"
      @edit-series="emit('edit-series', series)"
      @move-collection="emit('move-collection', $event)"
      @delete="emit('delete', $event)"
    />
  </div>
</template>
