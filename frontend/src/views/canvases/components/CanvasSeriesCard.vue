<script setup lang="ts">
import { computed } from 'vue'
import {
  appendImageVersion,
  findValidCanvasInstance,
  getCanvasImageVersionKey,
  resolveEffectiveCanvasRatio
} from '@/utils/canvasRatios'
import AssetSeriesActionBar from '@/components/common/AssetSeriesActionBar.vue'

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

interface CanvasSeries {
  id: number
  collection_id?: number | null
  collection_name?: string | null
  name: string
  sort_order: number
  is_active: boolean
  sets: CanvasSet[]
}

const props = defineProps<{
  series: CanvasSeries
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
  (e: 'edit-series', series: CanvasSeries): void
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
  () => props.series.name === '恐龙世界' || props.series.id === 1 || props.series.sets?.some((s) => s.id === 3001)
)

function getSeriesSetThumbnail(series: CanvasSeries, index: number): string | null {
  const set = series.sets?.[index]
  if (!set || !set.instances || set.instances.length === 0) return null
  const ratio = resolveEffectiveCanvasRatio(set.instances)
  if (!ratio) return null
  const inst = findValidCanvasInstance(set.instances, ratio)
  if (!inst?.image_url) return null
  const version = props.imageVersionMap?.[getCanvasImageVersionKey(set.id, ratio)]
  return appendImageVersion(inst.image_url, version)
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
    <!-- 左上角贴边红底白字数量胶囊 -->
    <div class="folder-count-badge">{{ series.sets?.length || 0 }}</div>

    <!-- 右上角在导出或批量移动模式展示复选框，否则穿透搜索时显示合集角标 -->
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

    <!-- 分类标题（与顶部角标上下错开，不再遮挡长名称） -->
    <div class="folder-title-box">
      <div class="folder-name-text" :title="series.name">
        {{ series.name }}
      </div>
    </div>

    <!-- 四宫格缩略图 -->
    <div class="folder-icon-wrapper">
      <div class="tianzi-grid">
        <div v-for="i in 4" :key="i" class="tianzi-cell">
          <img
            v-if="getSeriesSetThumbnail(series, i - 1)"
            :src="getSeriesSetThumbnail(series, i - 1)!"
            alt="preview"
          />
        </div>
      </div>
      <!-- 停用状态禁止图标角标 -->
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
