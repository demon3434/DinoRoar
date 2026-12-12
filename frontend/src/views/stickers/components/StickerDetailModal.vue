<script setup lang="ts">
import { watch } from 'vue'
import apiClient from '@/api/client'
import { showToast } from '@/utils/toast'
import { showConfirm } from '@/composables/useConfirm'
import { useBatchSelection } from '@/composables/useBatchSelection'
import { useDragReorder } from '@/composables/useDragReorder'
import BaseModal from '@/components/common/BaseModal.vue'

interface StickerItem {
  id: number
  name: string
  image_url: string
  exchange_price?: number
  sort_order?: number
  is_active?: boolean
}

interface StickerSeries {
  id: number
  name: string
  sort_order: number
  is_active: boolean
  stickers: StickerItem[]
}

const props = defineProps<{
  open: boolean
  series: StickerSeries | null
}>()

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'open-add-sticker'): void
  (e: 'open-edit-sticker', sticker: StickerItem): void
  (e: 'prompt-delete-single', sticker: StickerItem): void
  (e: 'reorder-success'): void
  (e: 'batch-delete-success'): void
}>()

const {
  isBatchMode: isBatchDeleteMode,
  selectedIds: selectedDeleteStickerIds,
  enterBatchMode,
  exitBatchMode,
  toggleSelect: toggleDeleteStickerSelect,
  toggleSelectAll: toggleSelectAllDetailStickers
} = useBatchSelection<StickerItem>({
  getItems: () => props.series?.stickers || []
})

watch(
  () => props.open,
  (isOpen) => {
    if (!isOpen) {
      exitBatchMode()
    }
  }
)

const {
  handleDragStart: handleStickerDragStart,
  handleDragOver: handleStickerDragOver,
  handleDragEnter: handleStickerDragEnter,
  handleDragLeave: handleStickerDragLeave,
  handleDrop: handleStickerDrop,
  handleDragEnd: handleStickerDragEnd
} = useDragReorder<StickerItem>({
  getList: () => props.series?.stickers || [],
  setList: (next) => {
    if (props.series) props.series.stickers = next
  },
  itemSelector: '.sticker-item',
  isDisabled: () => isBatchDeleteMode.value || !props.series,
  onReorder: async (orderedIds) => {
    if (!props.series) return
    await apiClient.post(`/api/stickers/admin/series/${props.series.id}/stickers/reorder`, {
      ordered_ids: orderedIds
    })
    showToast('贴纸排序更新成功！', 'success')
    emit('reorder-success')
  }
})

async function promptBatchDeleteStickers() {
  if (selectedDeleteStickerIds.value.length === 0) {
    showToast('请先勾选需要批量删除的贴纸！', 'warning')
    return
  }
  const confirmed = await showConfirm({
    title: '批量删除贴纸确认',
    message: `确定要批量删除选中的 ${selectedDeleteStickerIds.value.length} 张贴纸吗？删除后将彻底从该系列中移除！`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!confirmed) return
  try {
    const res: any = await apiClient.post('/api/stickers/admin/batch-delete', {
      sticker_ids: selectedDeleteStickerIds.value
    })
    showToast(res?.message || '批量删除贴纸成功！', 'success')
    exitBatchMode()
    emit('batch-delete-success')
  } catch {
    // 全局拦截器统一处理提示
  }
}

function handleClose() {
  emit('update:open', false)
}

function handleEscClose() {
  if (isBatchDeleteMode.value) {
    exitBatchMode()
  } else {
    handleClose()
  }
}
</script>

<template>
  <BaseModal
    :open="open && !!series"
    :z-index="1000"
    :on-escape="handleEscClose"
    dialog-class="modal-content"
    dialog-style="max-width: 960px; width: 95%; max-height: 90vh; display: flex; flex-direction: column; overflow: hidden; padding: 18px 24px; box-sizing: border-box;"
    @close="handleClose"
  >
    <template v-if="series">
      <div class="modal-header" style="display: flex; justify-content: space-between; align-items: center; width: 100%; flex-shrink: 0; margin-bottom: 8px; padding-bottom: 10px; border-bottom: 1px solid var(--card-border);">
        <span style="font-weight: 800; font-size: 1.15rem;">📁 文件夹贴纸详情 ({{ series.name }})</span>

        <div style="display: flex; gap: 10px; align-items: center;">
          <div v-if="!isBatchDeleteMode" style="display: flex; gap: 10px; align-items: center;">
            <button class="btn-outline-purple" style="margin: 0; font-size: 0.8rem; padding: 4px 12px; height: 32px;" @click="enterBatchMode">
              🗑 批量删除
            </button>
            <button class="btn btn-primary-purple" style="margin: 0; font-size: 0.8rem; padding: 4px 12px; height: 32px;" @click="emit('open-add-sticker')">
              + 新增贴纸
            </button>
          </div>
          <div v-else style="display: flex; gap: 10px; align-items: center;">
            <label style="font-size: 0.8rem; cursor: pointer; color: #ef4444; font-weight: 800; display: inline-flex; align-items: center; gap: 4px;">
              <input type="checkbox" style="accent-color: #ef4444; width: 15px; height: 15px; cursor: pointer;" @change="toggleSelectAllDetailStickers" /> 全选
            </label>
            <button class="btn" style="margin: 0; background: #ef4444; border-color: #ef4444; color: #fff; font-size: 0.8rem; padding: 4px 12px; height: 32px; font-weight: 800;" @click="promptBatchDeleteStickers">
              🔥 确认删除 ({{ selectedDeleteStickerIds.length }})
            </button>
            <button class="logout-btn" style="margin: 0; font-size: 0.8rem; padding: 4px 12px; height: 32px;" @click="exitBatchMode">
              退出批量删除
            </button>
          </div>
          <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
        </div>
      </div>

      <div class="sticker-list-grid" style="flex: 1; overflow-y: auto; min-height: 0; margin-top: 6px;">
        <div
          v-for="stk in series.stickers"
          :key="stk.id"
          class="sticker-item"
          :class="{
            'batch-delete-active': isBatchDeleteMode,
            'batch-delete-selected': isBatchDeleteMode && selectedDeleteStickerIds.includes(stk.id)
          }"
          :draggable="!isBatchDeleteMode"
          @click="isBatchDeleteMode ? toggleDeleteStickerSelect(stk.id) : null"
          @dragstart="handleStickerDragStart($event, stk)"
          @dragover="handleStickerDragOver"
          @dragenter="handleStickerDragEnter"
          @dragleave="handleStickerDragLeave"
          @drop="handleStickerDrop($event, stk)"
          @dragend="handleStickerDragEnd"
        >
          <input
            v-if="isBatchDeleteMode"
            type="checkbox"
            class="sticker-batch-checkbox"
            :checked="selectedDeleteStickerIds.includes(stk.id)"
            @click.stop
            @change="toggleDeleteStickerSelect(stk.id)"
          />
          <span
            v-else
            class="sticker-delete-trigger"
            title="删除贴纸"
            @click.stop="emit('prompt-delete-single', stk)"
          >✕</span>

          <span
            v-if="!isBatchDeleteMode"
            class="sticker-edit-trigger"
            title="修改贴纸"
            draggable="false"
            @mousedown.stop
            @click.stop="emit('open-edit-sticker', stk)"
          >✏️</span>

          <img :src="stk.image_url" :alt="stk.name" loading="lazy" />
          <span class="sticker-item-name" :title="stk.name">{{ stk.name }}</span>
          <span class="sticker-item-price">🥚 {{ stk.exchange_price ?? 10 }}</span>
        </div>
      </div>
    </template>
  </BaseModal>
</template>

<style scoped>
.sticker-item.over {
  border: 2px dashed #8b5cf6 !important;
  transform: scale(1.03);
}
</style>
