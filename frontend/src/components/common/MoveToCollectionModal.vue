<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { moveAssetSeriesToCollection, type AssetCollectionItem } from '@/api/collections'
import { showToast } from '@/utils/toast'
import CollectionPickerModal from './CollectionPickerModal.vue'

const props = defineProps<{
  open: boolean
  assetType: 'STICKER' | 'CANVAS_SET'
  seriesIds: number[]
  collections: AssetCollectionItem[]
  currentCollectionId?: number | null
}>()

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'moved'): void
}>()

const targetCollectionId = ref<number | null>(null)
const submitting = ref(false)

const modalTitle = computed(
  () => `⇄ 移动 ${props.seriesIds.length} 个${props.assetType === 'STICKER' ? '贴纸' : '画布'}系列到目标主题合集`
)

watch(
  () => props.open,
  (val) => {
    if (!val) return
    const alt = props.collections.find((c) => c.id !== props.currentCollectionId)
    targetCollectionId.value = alt ? alt.id : null
  }
)

async function handleConfirm(col: AssetCollectionItem) {
  if (props.currentCollectionId && col.id === props.currentCollectionId) {
    showToast('目标主题合集与当前所在合集相同', 'info')
    return
  }
  submitting.value = true
  try {
    await moveAssetSeriesToCollection(props.assetType, props.seriesIds, col.id)
    showToast(`已成功将 ${props.seriesIds.length} 个系列移动至「${col.name}」`, 'success')
    emit('update:open', false)
    emit('moved')
  } catch {
    // 错误已由全局拦截器统一提示
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <CollectionPickerModal
    :open="open"
    :collections="collections"
    :selected-id="targetCollectionId"
    :current-collection-id="currentCollectionId ?? null"
    :disable-collection-id="currentCollectionId ?? null"
    :asset-type="assetType"
    :title="modalTitle"
    :submitting="submitting"
    :z-index="1300"
    confirm-mode
    confirm-text="确认移动"
    placeholder="🔍 搜索目标主题合集名称、简介或 #ID..."
    @update:open="(val) => emit('update:open', val)"
    @confirm="handleConfirm"
  />
</template>

