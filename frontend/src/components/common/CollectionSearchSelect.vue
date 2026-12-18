<script setup lang="ts">
import { computed, ref } from 'vue'
import type { AssetCollectionItem } from '@/api/collections'
import CollectionPickerModal from './CollectionPickerModal.vue'

const props = withDefaults(
  defineProps<{
    modelValue: number | null
    collections: AssetCollectionItem[]
    assetType: 'STICKER' | 'CANVAS_SET'
    excludeCollectionId?: number | null
    currentCollectionId?: number | null
    placeholder?: string
    modalTitle?: string
  }>(),
  {
    excludeCollectionId: null,
    currentCollectionId: null,
    placeholder: '🔍 输入主题名称、简介或 #ID 实时定位（按回车快速选中首项）...',
    modalTitle: '📚 选择主题合集'
  }
)

const emit = defineEmits<{
  (e: 'update:modelValue', val: number | null): void
  (e: 'select', col: AssetCollectionItem): void
}>()

const pickerOpen = ref(false)

const selectedCollection = computed(
  () => props.collections.find((c) => c.id === props.modelValue) || null
)

function getSeriesCount(col: AssetCollectionItem): number {
  return props.assetType === 'STICKER' ? col.sticker_series_count || 0 : col.canvas_series_count || 0
}

function handlePick(col: AssetCollectionItem) {
  emit('update:modelValue', col.id)
  emit('select', col)
}
</script>

<template>
  <div class="col-search-select">
    <button
      type="button"
      class="col-picker-trigger"
      :class="{ empty: !selectedCollection }"
      @click="pickerOpen = true"
    >
      <img
        v-if="selectedCollection"
        :src="selectedCollection.cover_image_url || '/static/images/default_collections/col_8001_dino_park.webp'"
        class="col-trigger-thumb"
        onerror="this.src='/static/images/default_canvases/canvas_fallback_4_3.jpg'"
      />
      <div v-else class="col-trigger-empty-icon">📚</div>

      <div style="flex: 1; min-width: 0; text-align: left;">
        <div
          v-if="selectedCollection"
          style="display: flex; align-items: center; gap: 6px; min-width: 0;"
        >
          <span
            style="font-size: 0.88rem; font-weight: 800; color: var(--text-main); overflow: hidden; text-overflow: ellipsis; white-space: nowrap;"
          >
            {{ selectedCollection.name }}
          </span>
          <span v-if="!selectedCollection.is_active" class="col-tag-off">🚫 已停用</span>
        </div>
        <div v-else style="font-size: 0.84rem; font-weight: 700; color: var(--text-muted);">
          点击选择所属主题合集...
        </div>

        <div v-if="selectedCollection" style="font-size: 0.72rem; color: var(--text-muted); margin-top: 2px;">
          #{{ selectedCollection.id }} · {{ assetType === 'STICKER' ? '贴纸' : '画布' }}
          {{ getSeriesCount(selectedCollection) }} 系列
        </div>
      </div>

      <span class="col-trigger-action">{{ selectedCollection ? '更换合集 ▾' : '选择合集 ▾' }}</span>
    </button>

    <CollectionPickerModal
      v-model:open="pickerOpen"
      :collections="collections"
      :selected-id="modelValue"
      :current-collection-id="currentCollectionId"
      :exclude-collection-id="excludeCollectionId"
      :asset-type="assetType"
      :title="modalTitle"
      :placeholder="placeholder"
      @select="handlePick"
    />
  </div>
</template>

<style scoped>
.col-picker-trigger {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 10px;
  border: 1px solid rgba(139, 92, 246, 0.35);
  background: var(--surface-subtle);
  cursor: pointer;
  transition: all 0.15s ease;
}

.col-picker-trigger:hover {
  border-color: rgba(139, 92, 246, 0.7);
  background: rgba(139, 92, 246, 0.08);
}

.col-picker-trigger.empty {
  border-style: dashed;
}

.col-trigger-thumb {
  width: 44px;
  height: 33px;
  object-fit: cover;
  border-radius: 6px;
  flex-shrink: 0;
}

.col-trigger-empty-icon {
  width: 44px;
  height: 33px;
  border-radius: 6px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(139, 92, 246, 0.12);
  font-size: 1rem;
  flex-shrink: 0;
}

.col-trigger-action {
  font-size: 0.76rem;
  font-weight: 800;
  color: #8b5cf6;
  background: rgba(139, 92, 246, 0.12);
  padding: 4px 10px;
  border-radius: 999px;
  white-space: nowrap;
  flex-shrink: 0;
}

.col-tag-off {
  font-size: 0.68rem;
  font-weight: 800;
  color: #f87171;
  background: rgba(239, 68, 68, 0.14);
  padding: 1px 6px;
  border-radius: 5px;
  white-space: nowrap;
  flex-shrink: 0;
}
</style>

