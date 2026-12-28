<script setup lang="ts">
import {
  STANDARD_CANVAS_RATIOS,
  findValidCanvasInstance,
  hasValidCanvasRatio,
  resolveEffectiveCanvasRatio
} from '@/utils/canvasRatios'

export interface ImportCanvasInstance {
  aspect_ratio: string
  image_b64?: string
  file_path?: string
  width?: number
  height?: number
}

export interface ImportCanvasSet {
  name: string
  description?: string
  exchange_price: number
  sort_order?: number
  instances: ImportCanvasInstance[]
  activeRatio?: string
}

export interface ImportCanvasSeries {
  series_name: string
  dir_name?: string
  collection_name?: string
  source_collection_name?: string
  set_count: number
  is_name_conflict: boolean
  canvas_sets: ImportCanvasSet[]
  isExpanded?: boolean
}

const FALLBACK_CANVAS_IMAGE = '/static/images/canvases/canvas_fallback_16_9.jpg'

const props = withDefaults(
  defineProps<{
    series: ImportCanvasSeries
    tempToken: string
    selectedSetNames: string[]
    previewFileBaseUrl?: string
  }>(),
  {
    previewFileBaseUrl: '/api/canvases/admin/import/preview-file'
  }
)

const emit = defineEmits<{
  (e: 'toggle-expand'): void
  (e: 'toggle-series-all'): void
  (e: 'toggle-set', setName: string): void
  (e: 'open-lightbox', url: string, title: string): void
}>()

function isSetSelected(setName: string): boolean {
  return props.selectedSetNames.includes(setName)
}

function isSeriesAllSelected(): boolean {
  const total = props.series.canvas_sets?.length || 0
  return total > 0 && props.selectedSetNames.length === total
}

function isSeriesIndeterminate(): boolean {
  const total = props.series.canvas_sets?.length || 0
  return props.selectedSetNames.length > 0 && props.selectedSetNames.length < total
}

/**
 * 仅当实例真实存在非空缩略图或文件路径时，才视为该长宽比有效可用。
 */
function getRatioInstance(cs: ImportCanvasSet, ratio: string): ImportCanvasInstance | undefined {
  return findValidCanvasInstance(cs.instances, ratio)
}

function hasRatioInstance(cs: ImportCanvasSet, ratio: string): boolean {
  return hasValidCanvasRatio(cs.instances, ratio)
}

function resolveEffectiveRatio(cs: ImportCanvasSet): string {
  return resolveEffectiveCanvasRatio(cs.instances, cs.activeRatio) || '16:9'
}

function selectRatio(cs: ImportCanvasSet, ratio: string): void {
  if (!hasRatioInstance(cs, ratio)) return
  cs.activeRatio = ratio
}

function getPreviewImage(cs: ImportCanvasSet): string {
  const ratio = resolveEffectiveRatio(cs)
  const inst = getRatioInstance(cs, ratio)
  return inst?.image_b64 || FALLBACK_CANVAS_IMAGE
}

function getPreviewFilePath(cs: ImportCanvasSet): string {
  const ratio = resolveEffectiveRatio(cs)
  const inst = getRatioInstance(cs, ratio)
  return inst?.file_path || ''
}

function handlePreviewClick(cs: ImportCanvasSet) {
  const effectiveRatio = resolveEffectiveRatio(cs)
  const filePath = getPreviewFilePath(cs)
  const url = filePath
    ? `${props.previewFileBaseUrl}?temp_token=${encodeURIComponent(props.tempToken)}&file_path=${encodeURIComponent(filePath)}`
    : getPreviewImage(cs)
  emit('open-lightbox', url, `${props.series.series_name} - ${cs.name} (${effectiveRatio})`)
}
</script>

<template>
  <div class="import-series-accordion-card">
    <div class="accordion-header" @click="emit('toggle-expand')">
      <div style="display: flex; align-items: center; gap: 10px;">
        <input
          type="checkbox"
          :checked="isSeriesAllSelected()"
          :indeterminate="isSeriesIndeterminate()"
          style="width: 16px; height: 16px; accent-color: var(--primary); cursor: pointer;"
          @click.stop
          @change="emit('toggle-series-all')"
        />
        <span style="font-weight: 800; font-size: 0.95rem; color: var(--text-main);">📁 {{ series.series_name }}</span>
        <span
          v-if="series.is_name_conflict"
          style="background: #f59e0b; color: #000; font-size: 0.72rem; padding: 2px 7px; border-radius: 6px; font-weight: 700;"
        >
          ⚠️ 本地已存在同名系列
        </span>
      </div>
      <div style="display: flex; align-items: center; gap: 12px;">
        <span style="font-size: 0.8rem; color: var(--text-muted);">
          已选 {{ selectedSetNames.length }} / {{ series.canvas_sets?.length || 0 }} 套
        </span>
        <span
          class="accordion-arrow"
          :style="{ transform: series.isExpanded ? 'rotate(180deg)' : 'rotate(0deg)' }"
        >
          ▼
        </span>
      </div>
    </div>

    <div v-show="series.isExpanded" class="accordion-content">
      <div class="cards-grid">
        <div
          v-for="cs in series.canvas_sets"
          :key="cs.name"
          class="import-set-card"
          :class="{ selected: isSetSelected(cs.name) }"
          @click="emit('toggle-set', cs.name)"
        >
          <div style="display: flex; justify-content: space-between; align-items: center; gap: 4px;" @click.stop>
            <label style="display: inline-flex; align-items: center; gap: 6px; font-size: 0.82rem; font-weight: 700; color: var(--text-main); cursor: pointer; flex: 1; min-width: 0;">
              <input
                type="checkbox"
                :checked="isSetSelected(cs.name)"
                style="width: 15px; height: 15px; accent-color: var(--primary); cursor: pointer; flex-shrink: 0;"
                @change="emit('toggle-set', cs.name)"
              />
              <span style="overflow: hidden; text-overflow: ellipsis; white-space: nowrap;" :title="cs.name">{{ cs.name }}</span>
            </label>
            <span style="font-size: 0.75rem; color: var(--primary); font-weight: 700; flex-shrink: 0;">🥚 {{ cs.exchange_price || 50 }}</span>
          </div>

          <div
            class="card-preview-container"
            title="点击放大预览"
            @click.stop="handlePreviewClick(cs)"
          >
            <img :src="getPreviewImage(cs)" class="card-preview-image" alt="canvas preview" />
            <div class="zoom-badge">🔍 放大</div>
          </div>

          <div class="ratio-button-group" @click.stop>
            <button
              v-for="r in STANDARD_CANVAS_RATIOS"
              :key="r"
              type="button"
              class="small-ratio-btn"
              :disabled="!hasRatioInstance(cs, r)"
              :class="{
                active: hasRatioInstance(cs, r) && resolveEffectiveRatio(cs) === r,
                'is-disabled': !hasRatioInstance(cs, r)
              }"
              :title="hasRatioInstance(cs, r) ? `切换预览 ${r} 比例` : `该画布未包含 ${r} 比例`"
              @click="selectRatio(cs, r)"
            >
              {{ r }}
            </button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
/* 关键：flex-shrink: 0 防止在纵向 Flex 滚动容器内叠加 overflow: hidden 时被压缩截断导致无滚动条 */
.import-series-accordion-card {
  flex-shrink: 0;
  background: var(--surface-subtle);
  border: 1.5px solid var(--card-border);
  border-radius: 12px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.accordion-header {
  padding: 10px 16px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  cursor: pointer;
  background: var(--surface-subtle);
  user-select: none;
  transition: background 0.2s;
}

.accordion-header:hover {
  background: var(--surface-hover);
}

.accordion-arrow {
  font-size: 0.85rem;
  color: var(--text-muted);
  transition: transform 0.2s;
}

.accordion-content {
  padding: 12px 14px;
  border-top: 1px solid var(--card-border);
}

.cards-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
  gap: 10px;
}

.import-set-card {
  background: var(--surface-subtle);
  border: 1.5px solid var(--card-border);
  border-radius: 10px;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: all 0.2s;
  cursor: pointer;
}

.import-set-card:hover {
  border-color: var(--accent-border);
  transform: translateY(-2px);
}

.import-set-card.selected {
  border-color: var(--primary) !important;
  background: var(--accent-soft) !important;
  box-shadow: 0 0 10px var(--accent-soft);
}

.card-preview-container {
  width: 100%;
  aspect-ratio: 16 / 9;
  border-radius: 6px;
  overflow: hidden;
  background: #18181b;
  cursor: zoom-in;
  position: relative;
  border: 1px solid var(--card-border);
}

.card-preview-image {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.zoom-badge {
  position: absolute;
  bottom: 3px;
  right: 3px;
  background: rgba(0, 0, 0, 0.65);
  color: #fff;
  font-size: 0.65rem;
  padding: 1px 5px;
  border-radius: 4px;
  font-weight: 600;
}

.ratio-button-group {
  display: flex;
  gap: 3px;
  width: 100%;
}

.small-ratio-btn {
  flex: 1;
  padding: 3px 0;
  font-size: 0.68rem;
  font-weight: 600;
  border-radius: 4px;
  border: 1px solid var(--card-border);
  cursor: pointer;
  background: var(--surface-subtle);
  color: var(--text-main);
  transition: all 0.15s;
}

.small-ratio-btn:hover:not(:disabled) {
  border-color: var(--accent-border);
  background: var(--surface-hover);
}

.small-ratio-btn.active {
  background: var(--primary) !important;
  color: #fff !important;
  border-color: var(--primary) !important;
}

.small-ratio-btn.is-disabled,
.small-ratio-btn:disabled {
  opacity: 0.36;
  filter: grayscale(1);
  cursor: not-allowed;
  background: var(--surface-subtle);
  color: var(--text-muted);
  border-color: var(--card-border);
  pointer-events: auto;
}
</style>
