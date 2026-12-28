<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import apiClient from '@/api/client'
import type { AssetCollectionItem } from '@/api/collections'
import { showToast } from '@/utils/toast'
import BaseModal from './BaseModal.vue'
import CollectionSearchSelect from './CollectionSearchSelect.vue'

export interface EditableSeriesItem {
  id: number
  collection_id?: number | null
  name: string
  sort_order: number
  is_active: boolean
}

const props = defineProps<{
  open: boolean
  assetType: 'STICKER' | 'CANVAS_SET'
  series: EditableSeriesItem | null
  collections: AssetCollectionItem[]
}>()

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (
    e: 'saved',
    info: {
      moved: boolean
      oldCollectionId: number | null
      targetCollectionId: number
      seriesId: number
    }
  ): void
}>()

const seriesName = ref('')
const selectedCollectionId = ref<number | null>(null)
const sortOrder = ref(1)
const saving = ref(false)

const originalCollectionId = computed(() => props.series?.collection_id ?? null)
const isCollectionChanged = computed(
  () =>
    selectedCollectionId.value !== null &&
    originalCollectionId.value !== null &&
    selectedCollectionId.value !== originalCollectionId.value
)
const targetCollection = computed(
  () => props.collections.find((c) => c.id === selectedCollectionId.value) || null
)

watch(
  [() => props.open, () => props.series],
  ([isOpen, ser]) => {
    if (!isOpen || !ser) return
    seriesName.value = ser.name
    selectedCollectionId.value = ser.collection_id ?? props.collections[0]?.id ?? null
    sortOrder.value = Number(ser.sort_order) || 1
  },
  { immediate: true }
)

function handleCollectionPicked(col: AssetCollectionItem) {
  if (!props.series) return
  if (col.id === originalCollectionId.value) {
    sortOrder.value = Number(props.series.sort_order) || 1
    return
  }
  const colSeriesCount =
    props.assetType === 'STICKER' ? col.sticker_series_count : col.canvas_series_count
  sortOrder.value = (Number(colSeriesCount) || 0) + 1
}

function handleClose() {
  if (saving.value) return
  emit('update:open', false)
}

async function handleSubmit() {
  if (!props.series) return
  const cleanName = seriesName.value.trim()
  if (!cleanName) {
    showToast('系列名称不能为空！', 'warning')
    return
  }
  if (!selectedCollectionId.value) {
    showToast('请选择所属主题合集！', 'warning')
    return
  }

  saving.value = true
  try {
    const endpoint =
      props.assetType === 'STICKER'
        ? `/api/stickers/admin/series/${props.series.id}`
        : `/api/canvases/admin/series/${props.series.id}`
    const targetSort = Math.max(1, Number(sortOrder.value) || 1)
    await apiClient.put(endpoint, {
      name: cleanName,
      collection_id: selectedCollectionId.value,
      sort_order: targetSort
    })
    const moved = originalCollectionId.value !== selectedCollectionId.value
    showToast(
      moved
        ? `已将系列「${cleanName}」更新并移动至「${targetCollection.value?.name || ''}」`
        : `系列「${cleanName}」信息已更新！`,
      'success'
    )
    emit('update:open', false)
    emit('saved', {
      moved,
      oldCollectionId: originalCollectionId.value,
      targetCollectionId: selectedCollectionId.value,
      seriesId: props.series.id
    })
  } catch {
    // 错误已由全局拦截器统一提示（含同合集重名拦截）
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <BaseModal
    :open="open"
    :z-index="1300"
    dialog-style="max-width: 540px; width: 94%; max-height: 90vh; display: flex; flex-direction: column; overflow: hidden; padding: 0;"
    @close="handleClose"
  >
    <div
      class="modal-header"
      style="flex-shrink: 0; padding: 16px 22px 12px; border-bottom: 1px solid var(--card-border); margin: 0;"
    >
      <span style="font-weight: 800; font-size: 1.08rem; color: var(--text-main);">
        ✏️ 编辑{{ assetType === 'STICKER' ? '贴纸' : '画布' }}系列
      </span>
      <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
    </div>

    <form style="display: flex; flex-direction: column; flex: 1; min-height: 0; overflow: hidden;" @submit.prevent="handleSubmit">
      <div style="flex: 1; min-height: 0; overflow-y: auto; padding: 16px 22px; display: flex; flex-direction: column; gap: 14px;">
        <div style="display: grid; grid-template-columns: 1fr 120px; gap: 12px;">
          <div class="form-group" style="margin: 0;">
            <label class="form-label">系列名称 <span style="color: #ef4444;">*</span></label>
            <input
              v-model="seriesName"
              type="text"
              class="form-control"
              placeholder="输入系列名称（跨合集如有重名可同步修改）"
              required
            />
          </div>

          <div class="form-group" style="margin: 0;">
            <label class="form-label">合集内顺位</label>
            <input v-model.number="sortOrder" type="number" class="form-control" min="1" required />
          </div>
        </div>

        <div class="form-group" style="margin: 0;">
          <label class="form-label">
            所属主题合集 <span style="color: #ef4444;">*</span>
            <span v-if="isCollectionChanged" style="color: #8b5cf6; font-size: 0.74rem; margin-left: 6px;">
              （已切换合集，顺位默认预填至目标末尾）
            </span>
          </label>
          <CollectionSearchSelect
            v-model="selectedCollectionId"
            :collections="collections"
            :asset-type="assetType"
            :current-collection-id="originalCollectionId"
            modal-title="📚 选择系列归属的主题合集"
            placeholder="🔍 搜索目标主题合集（支持 0 系列合集）..."
            @select="handleCollectionPicked"
          />
        </div>

        <div
          v-if="targetCollection && !targetCollection.is_active"
          style="padding: 8px 12px; border-radius: 8px; background: rgba(239, 68, 68, 0.12); border: 1px solid rgba(239, 68, 68, 0.35); color: #f87171; font-size: 0.78rem; font-weight: 700;"
        >
          ⚠️ 目标合集「{{ targetCollection.name }}」当前已停用，保存移入后该系列下属在售商品将联动从商城下架（已购用户仍保留历史使用权）。
        </div>
      </div>

      <div
        style="flex-shrink: 0; display: flex; justify-content: flex-end; gap: 10px; padding: 12px 22px 16px; border-top: 1px solid var(--card-border);"
      >
        <button type="button" class="btn btn-secondary" :disabled="saving" @click="handleClose">取消</button>
        <button type="submit" class="btn btn-primary-purple" :disabled="saving">
          {{ saving ? '保存中...' : '保存修改' }}
        </button>
      </div>
    </form>
  </BaseModal>
</template>

