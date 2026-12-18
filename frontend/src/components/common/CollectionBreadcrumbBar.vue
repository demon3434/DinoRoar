<script setup lang="ts">
import { ref } from 'vue'
import type { AssetCollectionItem } from '@/api/collections'
import CollectionPickerModal from './CollectionPickerModal.vue'

withDefaults(
  defineProps<{
    collections: AssetCollectionItem[]
    activeCollection: AssetCollectionItem | null
    seriesCount: number
    isBatchMoveMode: boolean
    selectedMoveCount: number
    isExportMode: boolean
    assetType?: 'STICKER' | 'CANVAS_SET' | 'ALL'
  }>(),
  {
    assetType: 'ALL'
  }
)

const emit = defineEmits<{
  (e: 'back'): void
  (e: 'switch-collection', collectionId: number): void
  (e: 'toggle-batch-move'): void
  (e: 'open-batch-move'): void
}>()

const switcherOpen = ref(false)

function handleSwitch(col: AssetCollectionItem) {
  emit('switch-collection', col.id)
}
</script>

<template>
  <div class="collection-breadcrumb-bar">
    <div class="collection-breadcrumb-left">
      <button type="button" class="btn-outline-purple" style="height: 32px; padding: 0 12px; font-size: 0.82rem;" @click="emit('back')">
        ← 全部主题合集
      </button>
      <span style="color: var(--text-muted); font-weight: 700;">/</span>
      <button
        type="button"
        class="collection-switch-trigger"
        title="点击搜索并快速切换主题合集"
        @click="switcherOpen = true"
      >
        <img
          v-if="activeCollection"
          :src="activeCollection.cover_image_url || '/static/images/default_collections/col_8001_dino_park.webp'"
          class="collection-switch-thumb"
          onerror="this.src='/static/images/default_canvases/canvas_fallback_4_3.jpg'"
        />
        <span style="max-width: 180px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;">
          {{ activeCollection?.name || '切换主题合集' }}{{ activeCollection && !activeCollection.is_active ? '（已停用）' : '' }}
        </span>
        <span style="color: var(--text-muted); font-size: 0.72rem;">▾</span>
      </button>
      <span style="font-size: 0.8rem; color: var(--text-muted); font-weight: 700;">
        共 {{ seriesCount }} 个系列（合集内可拖拽调整排序）
      </span>
      <span
        v-if="activeCollection && !activeCollection.is_active"
        style="font-size: 0.74rem; padding: 2px 8px; border-radius: 6px; background: rgba(239, 68, 68, 0.14); color: #f87171; font-weight: 800;"
      >
        🚫 当前合集已停用，下属系列已联动从商城下架
      </span>
    </div>

    <div v-if="!isExportMode" class="collection-breadcrumb-right">
      <button
        v-if="!isBatchMoveMode"
        type="button"
        class="btn-outline-purple"
        style="height: 32px; padding: 0 12px; font-size: 0.8rem;"
        @click="emit('toggle-batch-move')"
      >
        ⇄ 批量移动合集
      </button>
      <template v-else>
        <button
          type="button"
          class="btn btn-primary-purple"
          style="height: 32px; padding: 0 12px; font-size: 0.8rem;"
          @click="emit('open-batch-move')"
        >
          移动已选 ({{ selectedMoveCount }})
        </button>
        <button
          type="button"
          class="btn btn-secondary"
          style="height: 32px; padding: 0 12px; font-size: 0.8rem;"
          @click="emit('toggle-batch-move')"
        >
          取消
        </button>
      </template>
    </div>

    <CollectionPickerModal
      v-model:open="switcherOpen"
      :collections="collections"
      :selected-id="activeCollection?.id ?? null"
      :current-collection-id="activeCollection?.id ?? null"
      :asset-type="assetType"
      title="📚 快速切换主题合集"
      :z-index="1300"
      placeholder="🔍 搜索主题合集名称、简介或 #ID 秒切..."
      @select="handleSwitch"
    />
  </div>
</template>

<style scoped>
.collection-switch-trigger {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 32px;
  padding: 2px 10px 2px 6px;
  border-radius: 8px;
  border: 1px solid var(--card-border);
  background: var(--surface-subtle);
  color: var(--text-main);
  font-size: 0.84rem;
  font-weight: 800;
  cursor: pointer;
  transition: all 0.15s ease;
}

.collection-switch-trigger:hover {
  border-color: rgba(139, 92, 246, 0.55);
  background: rgba(139, 92, 246, 0.08);
}

.collection-switch-thumb {
  width: 28px;
  height: 21px;
  object-fit: cover;
  border-radius: 4px;
  flex-shrink: 0;
}
</style>

