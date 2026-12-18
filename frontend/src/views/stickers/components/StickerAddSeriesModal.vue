<script setup lang="ts">
import { ref, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'
import CollectionSearchSelect from '@/components/common/CollectionSearchSelect.vue'
import type { AssetCollectionItem } from '@/api/collections'
import { showToast } from '@/utils/toast'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    collections: AssetCollectionItem[]
    allSeries?: Array<{ collection_id?: number | null; sort_order: number }>
    defaultCollectionId?: number | null
    defaultSortOrder?: number
  }>(),
  {
    allSeries: () => [],
    defaultCollectionId: null,
    defaultSortOrder: 1
  }
)

const emit = defineEmits<{
  (e: 'update:modelValue', val: boolean): void
  (e: 'confirm', data: { collection_id: number; name: string; sort_order: number }): void
}>()

const collectionId = ref<number | null>(null)
const name = ref('')
const sortOrder = ref(props.defaultSortOrder || 1)

function handleClose() {
  emit('update:modelValue', false)
}

function calcCollectionEndSort(cid: number | null): number {
  if (!cid) return 1
  const list = props.allSeries.filter((s) => s.collection_id === cid)
  if (list.length === 0) return 1
  return list.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0) + 1
}

watch(
  () => props.modelValue,
  (val) => {
    if (val) {
      const initColId = props.defaultCollectionId ?? props.collections[0]?.id ?? null
      collectionId.value = initColId
      name.value = ''
      sortOrder.value = props.defaultCollectionId ? props.defaultSortOrder ?? 1 : calcCollectionEndSort(initColId)
    }
  }
)

function handleSelectCollection(col: AssetCollectionItem) {
  sortOrder.value = calcCollectionEndSort(col.id)
}

function handleSubmit() {
  if (!collectionId.value) {
    showToast('请先选择所属主题合集！', 'warning')
    return
  }
  if (!name.value.trim()) return
  emit('confirm', {
    collection_id: collectionId.value,
    name: name.value.trim(),
    sort_order: Number(sortOrder.value) || 1
  })
  handleClose()
}
</script>

<template>
  <BaseModal
    :open="modelValue"
    :z-index="1000"
    dialog-style="max-width: 500px; width: 94%; max-height: 90vh; display: flex; flex-direction: column; overflow: hidden; padding: 0;"
    @close="handleClose"
  >
    <div
      class="modal-header"
      style="flex-shrink: 0; padding: 16px 22px 12px; border-bottom: 1px solid var(--card-border); margin: 0;"
    >
      <span style="font-weight: 800; font-size: 1.12rem; color: var(--text-main);">新建贴纸系列</span>
      <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
    </div>

    <form style="display: flex; flex-direction: column; flex: 1; min-height: 0; overflow: hidden;" @submit.prevent="handleSubmit">
      <div style="flex: 1; min-height: 0; overflow-y: auto; padding: 16px 22px; display: flex; flex-direction: column; gap: 14px;">
        <div class="form-group" style="margin: 0;">
          <label class="form-label">所属主题合集 <span style="color: #ef4444;">*</span></label>
          <CollectionSearchSelect
            v-model="collectionId"
            :collections="collections"
            asset-type="STICKER"
            placeholder="🔍 搜索定位主题合集（支持新建至 0 系列合集）..."
            @select="handleSelectCollection"
          />
        </div>

        <div style="display: grid; grid-template-columns: 1fr 120px; gap: 12px;">
          <div class="form-group" style="margin: 0;">
            <label class="form-label">系列名称 <span style="color: #ef4444;">*</span></label>
            <input v-model="name" type="text" class="form-control" placeholder="例如：太空柯基、水果派对" required />
          </div>
          <div class="form-group" style="margin: 0;">
            <label class="form-label">排序顺位</label>
            <input v-model="sortOrder" type="number" class="form-control" min="1" />
          </div>
        </div>
      </div>

      <div
        style="flex-shrink: 0; display: flex; justify-content: flex-end; gap: 10px; padding: 12px 22px 16px; border-top: 1px solid var(--card-border);"
      >
        <button type="button" class="btn btn-secondary" @click="handleClose">取消</button>
        <button type="submit" class="btn btn-primary-purple">确定创建</button>
      </div>
    </form>
  </BaseModal>
</template>
