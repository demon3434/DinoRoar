<script setup lang="ts">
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
  set_count: number
  is_name_conflict: boolean
  canvas_sets: ImportCanvasSet[]
  isExpanded?: boolean
}

const props = defineProps<{
  series: ImportCanvasSeries
  tempToken: string
  selectedSetNames: string[]
}>()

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

function getPreviewImage(cs: ImportCanvasSet): string {
  const ratio = cs.activeRatio || '16:9'
  const inst = cs.instances?.find((i) => i.aspect_ratio === ratio) || cs.instances?.[0]
  return inst?.image_b64 || '/static/images/default_canvases/default_canvas_16_9.png'
}

function getPreviewFilePath(cs: ImportCanvasSet): string {
  const ratio = cs.activeRatio || '16:9'
  const inst = cs.instances?.find((i) => i.aspect_ratio === ratio) || cs.instances?.[0]
  return inst?.file_path || ''
}

function handlePreviewClick(cs: ImportCanvasSet) {
  const filePath = getPreviewFilePath(cs)
  const url = filePath
    ? `/api/canvases/admin/import/preview-file?temp_token=${encodeURIComponent(props.tempToken)}&file_path=${encodeURIComponent(filePath)}`
    : getPreviewImage(cs)
  emit('open-lightbox', url, `${props.series.series_name} - ${cs.name} (${cs.activeRatio || '16:9'})`)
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
          style="width: 16px; height: 16px; accent-color: #7c3aed; cursor: pointer;"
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
                style="width: 15px; height: 15px; accent-color: #7c3aed; cursor: pointer; flex-shrink: 0;"
                @change="emit('toggle-set', cs.name)"
              />
              <span style="overflow: hidden; text-overflow: ellipsis; white-space: nowrap;" :title="cs.name">{{ cs.name }}</span>
            </label>
            <span style="font-size: 0.75rem; color: #8b5cf6; font-weight: 700; flex-shrink: 0;">🥚 {{ cs.exchange_price || 50 }}</span>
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
              v-for="r in ['16:9', '4:3', '1:1', '3:4']"
              :key="r"
              type="button"
              class="small-ratio-btn"
              :class="{ active: (cs.activeRatio || '16:9') === r }"
              @click="cs.activeRatio = r"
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
.import-series-accordion-card {
  background: rgba(255, 255, 255, 0.02);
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
  background: rgba(255, 255, 255, 0.03);
  user-select: none;
  transition: background 0.2s;
}

.accordion-header:hover {
  background: rgba(255, 255, 255, 0.05);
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
  background: rgba(0, 0, 0, 0.2);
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
  border-color: rgba(139, 92, 246, 0.5);
  transform: translateY(-2px);
}

.import-set-card.selected {
  border-color: #8b5cf6 !important;
  background: rgba(139, 92, 246, 0.08) !important;
  box-shadow: 0 0 10px rgba(139, 92, 246, 0.15);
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
  background: rgba(255, 255, 255, 0.04);
  color: var(--text-muted);
  transition: all 0.15s;
}

.small-ratio-btn:hover {
  color: var(--text-main);
  border-color: rgba(139, 92, 246, 0.4);
}

.small-ratio-btn.active {
  background: #8b5cf6 !important;
  color: #fff !important;
  border-color: #8b5cf6 !important;
}
</style>

