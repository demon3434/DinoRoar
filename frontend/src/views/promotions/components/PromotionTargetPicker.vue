<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'
import type { AssetCollectionItem } from '@/api/collections'
import { buildCanvasThumbUrl, handleCanvasThumbError } from '@/utils/canvasRatios'

const props = withDefaults(
  defineProps<{
    open: boolean
    mode?: 'SERIES' | 'COLLECTION'
    initialType?: 'STICKER' | 'CANVAS_SET'
    currentSelectedId?: number | null
    collections: AssetCollectionItem[]
    stickerSeries: any[]
    canvasSeries: any[]
  }>(),
  {
    mode: 'SERIES',
    initialType: 'STICKER',
    currentSelectedId: null
  }
)

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'select', targetId: number, targetType: 'STICKER' | 'CANVAS_SET' | 'ALL'): void
}>()

const pickerType = ref<'STICKER' | 'CANVAS_SET'>('STICKER')
const pickerKeyword = ref('')
const filterCollectionId = ref<number | null>(null)
const selectedTargetId = ref<number | null>(null)

watch(
  () => props.open,
  (val) => {
    if (val) {
      pickerType.value = props.initialType === 'CANVAS_SET' ? 'CANVAS_SET' : 'STICKER'
      selectedTargetId.value = props.currentSelectedId || null
      pickerKeyword.value = ''
      filterCollectionId.value = null
    }
  }
)

function handleClose() {
  emit('update:open', false)
}

function confirmPickerSelect() {
  if (selectedTargetId.value) {
    emit('select', selectedTargetId.value, props.mode === 'COLLECTION' ? 'ALL' : pickerType.value)
  }
  handleClose()
}

const currentSeriesList = computed(() => {
  return pickerType.value === 'STICKER' ? props.stickerSeries : props.canvasSeries
})

const filteredSeriesList = computed(() => {
  const kw = pickerKeyword.value.trim().toLowerCase()
  return currentSeriesList.value.filter((s: any) => {
    if (filterCollectionId.value !== null && s.collection_id !== filterCollectionId.value) {
      return false
    }
    if (!kw) return true
    return (
      s.name?.toLowerCase().includes(kw) ||
      (s.collection_name || '').toLowerCase().includes(kw)
    )
  })
})

const filteredCollectionsList = computed(() => {
  const kw = pickerKeyword.value.trim().toLowerCase()
  if (!kw) return props.collections
  return props.collections.filter(
    (c) => c.name.toLowerCase().includes(kw) || (c.description || '').toLowerCase().includes(kw)
  )
})
</script>

<template>
  <BaseModal
    :open="open"
    :z-index="1100"
    dialog-class="modal-dialog-custom"
    dialog-style="max-width: 960px; width: 95%; height: 84vh; max-height: 840px; display: flex; flex-direction: column; overflow: hidden; padding: 18px 24px; box-sizing: border-box; border-radius: 18px;"
    @close="handleClose"
  >
    <div class="modal-header" style="display: flex; justify-content: space-between; align-items: center; width: 100%; flex-shrink: 0; margin-bottom: 12px; padding-bottom: 10px; border-bottom: 1px solid var(--card-border); gap: 12px;">
      <div style="display: flex; align-items: center; gap: 14px; flex: 1; min-width: 0;">
        <span style="font-weight: 800; font-size: 1.15rem; color: var(--text-main); white-space: nowrap;">
          {{ mode === 'COLLECTION' ? '📚 选择优惠主题合集' : '📁 选择优惠系列' }}
        </span>
        <div style="font-size: 0.85rem; color: var(--text-muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap;">
          {{ selectedTargetId ? `已选 ID: ${selectedTargetId}` : '尚未选择' }}
        </div>
      </div>

      <div style="display: flex; align-items: center; gap: 14px; flex-shrink: 0;">
        <button
          type="button"
          class="btn btn-primary-purple"
          style="height: 32px; padding: 0 16px; font-size: 0.82rem; font-weight: 700; border-radius: 8px;"
          @click="confirmPickerSelect"
        >
          ✓ 确认选择
        </button>
        <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
      </div>
    </div>

    <!-- 筛选与搜索 -->
    <div style="display: flex; flex-direction: column; gap: 8px; margin-bottom: 10px; border-bottom: 1px solid var(--card-border); padding-bottom: 8px; flex-shrink: 0;">
      <div style="display: flex; justify-content: space-between; align-items: center; gap: 10px;">
        <div v-if="mode === 'SERIES'" style="display: flex; gap: 8px;">
          <button type="button" class="series-pill" :class="{ active: pickerType === 'STICKER' }" @click="pickerType = 'STICKER'">
            🎨 贴纸系列
          </button>
          <button type="button" class="series-pill" :class="{ active: pickerType === 'CANVAS_SET' }" @click="pickerType = 'CANVAS_SET'">
            🖼️ 画布系列
          </button>
        </div>
        <span v-else style="font-size: 0.82rem; font-weight: 700; color: var(--text-muted);">
          点击任意主题合集作为促销作用域
        </span>

        <input
          v-model="pickerKeyword"
          type="text"
          class="form-control"
          :placeholder="mode === 'COLLECTION' ? '🔍 搜索主题合集名称...' : '🔍 搜索系列或合集名称...'"
          style="width: 240px; height: 32px; font-size: 0.8rem; padding: 4px 10px;"
        />
      </div>

      <!-- 系列模式下顶部合集过滤胶囊 -->
      <div v-if="mode === 'SERIES'" style="display: flex; gap: 6px; overflow-x: auto; padding-bottom: 2px;">
        <button
          type="button"
          class="series-pill"
          :class="{ active: filterCollectionId === null }"
          @click="filterCollectionId = null"
        >
          全部合集
        </button>
        <button
          v-for="col in collections"
          :key="col.id"
          type="button"
          class="series-pill"
          :class="{ active: filterCollectionId === col.id }"
          @click="filterCollectionId = col.id"
        >
          📚 {{ col.name }}
        </button>
      </div>
    </div>

    <!-- 网格选择区 -->
    <div v-if="mode === 'COLLECTION'" class="collection-picker-grid" style="flex: 1; overflow-y: auto; padding: 6px 4px;">
      <div
        v-for="col in filteredCollectionsList"
        :key="col.id"
        class="picker-item-card"
        :class="{ selected: selectedTargetId === col.id }"
        @click="selectedTargetId = col.id"
      >
        <div class="picker-check-badge">✓</div>
        <div class="picker-cover-box" style="aspect-ratio: 4 / 3;">
          <img
            :src="col.cover_image_url || '/static/images/default_collections/col_8001_dino_park.webp'"
            class="picker-cover-img"
            style="object-fit: cover;"
            onerror="this.src='/static/images/default_canvases/canvas_fallback_4_3.jpg'"
          />
        </div>
        <div class="picker-item-name" :title="col.name">{{ col.name }}</div>
        <div style="font-size: 0.7rem; color: var(--text-muted); margin-top: 2px;">
          贴纸 {{ col.sticker_series_count }} 系列 · 画布 {{ col.canvas_series_count }} 系列
          <span v-if="!col.is_active" style="color: #ef4444;"> · 已停用</span>
        </div>
      </div>
    </div>

    <div v-else class="picker-grid" style="flex: 1; overflow-y: auto; padding: 6px 4px;">
      <div
        v-for="ser in filteredSeriesList"
        :key="ser.id"
        class="picker-item-card"
        :class="{ selected: selectedTargetId === ser.id }"
        @click="selectedTargetId = ser.id"
      >
        <div class="picker-count-badge">{{ ser.item_count ?? ser.stickers?.length ?? ser.sets?.length ?? 0 }}</div>
        <div class="picker-check-badge">✓</div>

        <div class="picker-cover-box" :class="pickerType === 'STICKER' ? 'sticker-cover' : 'canvas-cover'">
          <img
            v-if="pickerType === 'STICKER'"
            :src="ser.previews?.[0]?.image_url || ser.stickers?.[0]?.image_url || '/static/images/ic_launcher.png'"
            class="picker-cover-img"
            loading="lazy"
            decoding="async"
          />
          <img
            v-else
            :src="ser.previews?.[0]?.instance_id ? buildCanvasThumbUrl(ser.previews[0].instance_id, 360) : (ser.previews?.[0]?.image_url || ser.sets?.[0]?.instances?.[0]?.image_url || '/static/images/default_canvases/default_canvas_16_9.png')"
            class="picker-cover-img"
            loading="lazy"
            decoding="async"
            @error="handleCanvasThumbError($event, ser.previews?.[0]?.image_url || ser.sets?.[0]?.instances?.[0]?.image_url || '/static/images/default_canvases/default_canvas_16_9.png')"
          />
        </div>
        <div class="picker-item-name" :title="ser.name">{{ ser.name }}</div>
        <div v-if="ser.collection_name" style="font-size: 0.68rem; color: #a78bfa; margin-top: 2px; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;">
          📚 {{ ser.collection_name }}
        </div>
      </div>
    </div>
  </BaseModal>
</template>

<style scoped>
.series-pill {
  padding: 5px 12px;
  border-radius: 20px;
  font-size: 0.8rem;
  font-weight: 600;
  background: rgba(255, 255, 255, 0.05);
  color: var(--text-muted);
  cursor: pointer;
  white-space: nowrap;
  border: 1px solid transparent;
  transition: all 0.2s;
}
.series-pill:hover { background: rgba(139, 92, 246, 0.1); color: #8b5cf6; }
.series-pill.active { background: #8b5cf6; color: white; border-color: #8b5cf6; }
.picker-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(118px, 1fr));
  gap: 12px;
  align-content: start;
}
.collection-picker-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(190px, 1fr));
  gap: 14px;
  align-content: start;
}
.picker-item-card {
  background: rgba(255, 255, 255, 0.03);
  border: 2px solid transparent;
  border-radius: 12px;
  padding: 6px 6px 8px 6px;
  text-align: center;
  cursor: pointer;
  transition: all 0.2s ease;
  display: flex;
  flex-direction: column;
  align-items: center;
  position: relative;
  user-select: none;
}
.picker-item-card:hover { transform: translateY(-2px); background: rgba(139, 92, 246, 0.05); border-color: rgba(139, 92, 246, 0.3); }
.picker-item-card.selected { background: rgba(139, 92, 246, 0.12); border-color: #8b5cf6; box-shadow: 0 0 0 2px rgba(139, 92, 246, 0.25); }
.picker-count-badge {
  position: absolute; top: 5px; left: 5px; background: #ef4444; color: #ffffff;
  font-size: 0.68rem; font-weight: 800; line-height: 1; padding: 2px 6px; border-radius: 10px;
  box-shadow: 0 1px 4px rgba(239, 68, 68, 0.4); z-index: 2;
}
.picker-check-badge {
  display: none; position: absolute; top: 5px; right: 5px; background: #8b5cf6; color: #ffffff;
  width: 18px; height: 18px; border-radius: 50%; font-size: 0.65rem; font-weight: 800;
  align-items: center; justify-content: center; box-shadow: 0 2px 4px rgba(139, 92, 246, 0.4); z-index: 2;
}
.picker-item-card.selected .picker-check-badge { display: flex; }
.picker-cover-box {
  width: 100%; display: flex; align-items: center; justify-content: center;
  background: rgba(0, 0, 0, 0.2); border-radius: 8px; overflow: hidden; margin-bottom: 6px; position: relative;
}
.picker-cover-box.sticker-cover { aspect-ratio: 1 / 1; padding: 4px; box-sizing: border-box; }
.picker-cover-box.canvas-cover { aspect-ratio: 16 / 10; }
.picker-cover-img { width: 100%; height: 100%; object-fit: contain; transition: transform 0.2s ease; }
.picker-cover-box.canvas-cover .picker-cover-img { object-fit: cover; }
.picker-item-card:hover .picker-cover-img { transform: scale(1.05); }
.picker-item-name { font-size: 0.82rem; font-weight: 700; color: var(--text-main); max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; padding: 0 2px; }
</style>
