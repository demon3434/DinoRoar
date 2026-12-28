<script setup lang="ts">
import { ref, watch } from 'vue'
import { Trash2 } from 'lucide-vue-next'
import apiClient from '@/api/client'
import { showToast } from '@/utils/toast'
import { showConfirm } from '@/composables/useConfirm'
import { useBatchSelection } from '@/composables/useBatchSelection'
import { useDragReorder } from '@/composables/useDragReorder'
import BaseModal from '@/components/common/BaseModal.vue'
import { hasValidCanvasRatio, resolveEffectiveCanvasRatio } from '@/utils/canvasRatios'
import CanvasLightboxModal from './CanvasLightboxModal.vue'
import CanvasSetDetailCard from './CanvasSetDetailCard.vue'

interface CanvasInstance {
  id: number
  set_id?: number
  canvas_set_id?: number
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
  name: string
  sort_order: number
  is_active: boolean
  sets: CanvasSet[]
}

const props = defineProps<{
  open: boolean
  series: CanvasSeries | null
  loading?: boolean
  imageVersionMap?: Record<string, number>
  lastUploadedTarget?: { setId: number; aspectRatio: string; seq: number } | null
}>()

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'open-add-set'): void
  (e: 'open-edit-set', set: CanvasSet): void
  (e: 'open-upload-instance', set: CanvasSet, ratio: string): void
  (e: 'toggle-set-active', ev: Event, set: CanvasSet): void
  (e: 'delete-set', ev: Event, set: CanvasSet): void
  (e: 'reorder-success'): void
  (e: 'batch-delete-success'): void
}>()

const {
  isBatchMode: isBatchDeleteMode,
  selectedIds: selectedDeleteSetIds,
  isAllSelected: isAllDeletableSelected,
  enterBatchMode,
  exitBatchMode,
  toggleSelect: toggleDeleteSetSelect,
  toggleSelectAll: toggleSelectAllDetailSets
} = useBatchSelection<CanvasSet>({
  getItems: () => props.series?.sets || [],
  isSelectable: (s) => s.id !== 3001
})

watch(
  () => props.open,
  (isOpen) => {
    if (!isOpen) {
      exitBatchMode()
    }
  }
)

async function promptBatchDelete() {
  if (selectedDeleteSetIds.value.length === 0) {
    showToast('请先勾选需要批量删除的画布套件！', 'warning')
    return
  }
  const confirmed = await showConfirm({
    title: '批量删除画布套件确认',
    message: `确定要批量删除选中的 ${selectedDeleteSetIds.value.length} 套画布套件吗？其下属所有尺寸裁剪底图将一并软删除！`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!confirmed) return
  try {
    const res: any = await apiClient.post('/api/canvases/admin/sets/batch-delete', {
      set_ids: selectedDeleteSetIds.value
    })
    showToast(res?.message || '批量删除画布套件成功！', 'success')
    exitBatchMode()
    emit('batch-delete-success')
  } catch {
    // 全局拦截器统一处理提示
  }
}

const currentActiveRatios = ref<Record<number, string>>({})
const isLightboxOpen = ref(false)
const lightboxImageUrl = ref('')
const lightboxTitle = ref('')

watch(
  () => props.lastUploadedTarget,
  (target) => {
    if (target) {
      currentActiveRatios.value[target.setId] = target.aspectRatio
    }
  }
)

const {
  handleDragStart: handleSetDragStart,
  handleDragOver: handleSetDragOver,
  handleDragEnter: handleSetDragEnter,
  handleDragLeave: handleSetDragLeave,
  handleDrop: handleSetDrop,
  handleDragEnd: handleSetDragEnd
} = useDragReorder<CanvasSet>({
  getList: () => props.series?.sets || [],
  setList: (next) => {
    if (props.series) props.series.sets = next
  },
  itemSelector: '.set-detail-card',
  isDisabled: () => isBatchDeleteMode.value || !props.series,
  onReorder: async (orderedIds) => {
    if (!props.series) return
    await apiClient.put('/api/canvases/admin/sets/sort', {
      series_id: props.series.id,
      ordered_ids: orderedIds
    })
    showToast('画布排序更新成功！', 'success')
    emit('reorder-success')
  }
})

function getActiveRatio(set: CanvasSet): string | null {
  return resolveEffectiveCanvasRatio(set.instances, currentActiveRatios.value[set.id])
}

function selectRatio(set: CanvasSet, ratio: string) {
  if (!hasValidCanvasRatio(set.instances, ratio)) return
  currentActiveRatios.value[set.id] = ratio
}

function openLightbox(imageUrl: string, title: string) {
  lightboxImageUrl.value = imageUrl
  lightboxTitle.value = title
  isLightboxOpen.value = true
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
    :open="open"
    :z-index="1000"
    :on-escape="handleEscClose"
    dialog-style="max-width: 1180px; width: 95%; max-height: 90vh; height: 86vh; display: flex; flex-direction: column; overflow: hidden; padding: 18px 24px; box-sizing: border-box;"
    @close="handleClose"
  >
    <div class="modal-header" style="display: flex; justify-content: space-between; align-items: center; width: 100%; flex-shrink: 0; margin-bottom: 8px; padding-bottom: 10px; border-bottom: 1px solid var(--card-border);">
      <span style="font-weight: 800; font-size: 1.15rem; color: var(--text-main);">
        🖼️ 「{{ series?.name || '未知系列' }}」画布详情 (共 {{ series?.sets?.length || 0 }} 套)
      </span>

      <div style="display: flex; gap: 12px; align-items: center;">
        <div v-if="!isBatchDeleteMode" style="display: flex; gap: 10px; align-items: center;">
          <button
            type="button"
            class="btn-outline-danger"
            style="margin: 0; font-size: 0.8rem; padding: 4px 12px; height: 32px;"
            :disabled="!series?.sets || series.sets.length === 0"
            @click="enterBatchMode"
          >
            <Trash2 :size="14" :stroke-width="2.2" aria-hidden="true" />
            <span>批量删除</span>
          </button>
          <button
            type="button"
            class="btn btn-primary-purple"
            style="margin: 0; font-size: 0.8rem; padding: 4px 14px; height: 32px; font-weight: 700;"
            @click="emit('open-add-set')"
          >
            + 新增画布
          </button>
        </div>

        <div v-else style="display: flex; gap: 10px; align-items: center;">
          <label style="font-size: 0.8rem; cursor: pointer; color: #ef4444; font-weight: 800; display: inline-flex; align-items: center; gap: 4px;">
            <input
              type="checkbox"
              :checked="isAllDeletableSelected"
              style="accent-color: #ef4444; width: 15px; height: 15px; cursor: pointer;"
              @change="toggleSelectAllDetailSets"
            /> 全选
          </label>
          <button
            type="button"
            class="btn"
            style="margin: 0; background: #ef4444; border: 1px solid #ef4444; color: #fff; font-size: 0.78rem; padding: 4px 12px; height: 32px; font-weight: 800; border-radius: 8px;"
            :disabled="selectedDeleteSetIds.length === 0"
            @click="promptBatchDelete"
          >
            🔥 确认删除 ({{ selectedDeleteSetIds.length }})
          </button>
          <button
            type="button"
            class="btn-outline-purple"
            style="margin: 0; font-size: 0.78rem; padding: 4px 12px; height: 32px;"
            @click="exitBatchMode"
          >
            退出批量删除
          </button>
        </div>

        <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
      </div>
    </div>

    <div style="flex: 1; overflow-y: auto; min-height: 0; margin-top: 4px; padding-right: 4px;">
      <div v-if="loading" style="text-align: center; padding: 80px 20px; color: var(--text-muted);">
        <div class="spinner" style="margin: 0 auto 12px;"></div>
        加载画布套件明细中...
      </div>

      <div v-else-if="!series?.sets || series.sets.length === 0" style="text-align: center; padding: 80px 20px; color: var(--text-muted);">
        <div style="font-size: 2.5rem; margin-bottom: 8px; opacity: 0.6;">🖼️</div>
        该系列下暂无画布套件，点击右上角「+ 新增画布」添加
      </div>

      <div v-else class="sets-list-grid">
        <CanvasSetDetailCard
          v-for="set in series.sets"
          :key="set.id"
          :set="set"
          :active-ratio="getActiveRatio(set)"
          :image-version-map="imageVersionMap"
          :is-batch-delete-mode="isBatchDeleteMode"
          :is-selected-for-delete="selectedDeleteSetIds.includes(set.id)"
          @select-ratio="selectRatio(set, $event)"
          @toggle-delete="toggleDeleteSetSelect(set.id)"
          @open-lightbox="openLightbox"
          @open-edit="emit('open-edit-set', $event)"
          @open-upload="(s, r) => emit('open-upload-instance', s, r)"
          @toggle-active="(ev, s) => emit('toggle-set-active', ev, s)"
          @delete="(ev, s) => emit('delete-set', ev, s)"
          @dragstart="handleSetDragStart($event, set)"
          @dragover="handleSetDragOver"
          @dragenter="handleSetDragEnter"
          @dragleave="handleSetDragLeave"
          @drop="handleSetDrop($event, set)"
          @dragend="handleSetDragEnd"
        />
      </div>
    </div>
  </BaseModal>

  <CanvasLightboxModal
    v-model="isLightboxOpen"
    :image-url="lightboxImageUrl"
    :title="lightboxTitle"
  />
</template>

<style scoped>
.sets-list-grid {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 12px;
  padding: 6px 8px;
}
</style>
