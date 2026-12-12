<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import apiClient from '@/api/client'
import { showToast } from '@/utils/toast'
import { showConfirm } from '@/composables/useConfirm'
import { useDragReorder } from '@/composables/useDragReorder'
import { useZipExportImport } from '@/composables/useZipExportImport'
import { useAssetSeriesList } from '@/composables/useAssetSeriesList'
import AssetSeriesHeader from '@/components/common/AssetSeriesHeader.vue'
import StickerImportModal from './components/StickerImportModal.vue'
import StickerUploadCropModal from './components/StickerUploadCropModal.vue'
import StickerDetailModal from './components/StickerDetailModal.vue'
import StickerSeriesCard from './components/StickerSeriesCard.vue'
import StickerAddSeriesModal from './components/StickerAddSeriesModal.vue'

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

const seriesList = ref<StickerSeries[]>([])
const loading = ref(false)
const currentDetailSeries = ref<StickerSeries | null>(null)
const isDetailModalOpen = ref(false)
const isAddSeriesModalOpen = ref(false)
const isAddStickerModalOpen = ref(false)
const editingSticker = ref<StickerItem | null>(null)

const {
  searchKeyword,
  editingSeriesId,
  filteredSeries,
  defaultSeriesSort,
  startRenameSeries,
  cancelRenameSeries,
  handleSaveSeriesRename
} = useAssetSeriesList({
  seriesList,
  getChildNames: (s) => (s.stickers || []).map((stk) => stk.name),
  onRename: async (target, newName) => {
    await apiClient.put(`/api/stickers/admin/series/${target.id}`, { name: newName })
  },
  renameSuccessText: (newName) => `系列已重命名为「${newName}」`
})

const {
  isExportMode,
  selectedExportSeriesIds,
  importZipInputRef,
  isImportPreviewModalOpen,
  importTempToken,
  importZipFileName,
  importSeriesList,
  toggleExportMode,
  toggleExportSelect,
  toggleSelectAllExport,
  handleExportSubmit,
  triggerImportZipFile,
  handleImportZipFileSelect
} = useZipExportImport({
  getVisibleSeries: () => filteredSeries.value,
  exportUrl: '/api/stickers/admin/export',
  importPreviewUrl: '/api/stickers/admin/import/preview',
  exportFilePrefix: 'dinoroar_stickers_export',
  emptyExportTip: '请至少选择一个需要导出的系列！',
  exportSuccessTip: '贴纸包已成功生成并下载！',
  parsingTip: '正在解析贴纸包，请稍候...'
})

const {
  handleDragStart: handleSeriesDragStart,
  handleDragOver: handleSeriesDragOver,
  handleDragEnter: handleSeriesDragEnter,
  handleDragLeave: handleSeriesDragLeave,
  handleDrop: handleSeriesDrop,
  handleDragEnd: handleSeriesDragEnd
} = useDragReorder<StickerSeries>({
  getList: () => seriesList.value,
  setList: (next) => {
    seriesList.value = next
  },
  itemSelector: '.folder-card',
  isDisabled: () => isExportMode.value,
  onReorder: async (orderedIds) => {
    await apiClient.post('/api/stickers/admin/series/reorder', { ordered_ids: orderedIds })
    showToast('系列排序更新成功！', 'success')
  }
})

const defaultStickerSort = computed(() => {
  const stickers = currentDetailSeries.value?.stickers || []
  if (stickers.length === 0) return 1
  const maxSort = stickers.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0)
  return maxSort + 1
})

async function loadData() {
  loading.value = true
  try {
    const res: any = await apiClient.get('/api/stickers/config?for_admin=true')
    seriesList.value = res || []
    if (currentDetailSeries.value) {
      const refreshed = seriesList.value.find((s) => s.id === currentDetailSeries.value!.id)
      if (refreshed) currentDetailSeries.value = refreshed
    }
  } catch {
    // 全局拦截器统一处理提示
  } finally {
    loading.value = false
  }
}

function openDetailModal(series: StickerSeries) {
  if (editingSeriesId.value === series.id) return
  if (isExportMode.value) {
    toggleExportSelect(series.id)
    return
  }
  currentDetailSeries.value = series
  isDetailModalOpen.value = true
}

function openAddStickerModal() {
  editingSticker.value = null
  isAddStickerModalOpen.value = true
}

function openEditStickerModal(sticker: StickerItem) {
  editingSticker.value = sticker
  isAddStickerModalOpen.value = true
}

async function handleToggleSeriesActive(e: Event, series: StickerSeries) {
  e.stopPropagation()
  try {
    const res: any = await apiClient.post(`/api/stickers/admin/series/${series.id}/toggle-active`, {
      is_active: !series.is_active
    })
    series.is_active = res.is_active
    showToast(series.is_active ? `已启用「${series.name}」` : `已停用「${series.name}」`, 'info')
  } catch {
    // 全局拦截器统一处理提示
  }
}

async function promptDeleteSeries(e: Event, series: StickerSeries) {
  e.stopPropagation()
  if (series.name === '3D恐龙' || series.id === 1) {
    showToast('系统内置贴纸系列不可删除，但可以停用', 'warning')
    return
  }
  const confirmed = await showConfirm({
    title: '删除贴纸系列确认',
    message: `确定要删除系列「${series.name}」吗？系列下的所有贴纸将被彻底清除！`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!confirmed) return
  try {
    await apiClient.delete(`/api/stickers/admin/series/${series.id}`)
    showToast(`已删除系列「${series.name}」`, 'success')
    await loadData()
  } catch {
    // 全局拦截器统一处理提示
  }
}

async function promptDeleteSingleSticker(sticker: StickerItem) {
  if (currentDetailSeries.value?.name === '3D恐龙' || currentDetailSeries.value?.id === 1) {
    showToast('系统内置贴纸不可删除，但可以停用', 'warning')
    return
  }
  const confirmed = await showConfirm({
    title: '删除贴纸确认',
    message: `确定要删除贴纸「${sticker.name}」吗？`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!confirmed) return
  try {
    await apiClient.delete(`/api/stickers/admin/stickers/${sticker.id}`)
    showToast(`已删除贴纸「${sticker.name}」`, 'success')
    await loadData()
  } catch {
    // 全局拦截器统一处理提示
  }
}

async function handleCreateSeries(data: { name: string; sort_order: number }) {
  try {
    await apiClient.post('/api/stickers/admin/series', data)
    showToast('贴纸系列创建成功！', 'success')
    isAddSeriesModalOpen.value = false
    await loadData()
  } catch {
    // 全局拦截器统一处理提示
  }
}

onMounted(() => {
  loadData()
})
</script>

<template>
  <div class="content-container">
    <input
      ref="importZipInputRef"
      type="file"
      accept=".zip"
      style="display: none;"
      @change="handleImportZipFileSelect"
    />

    <AssetSeriesHeader
      title="🎨 贴纸管理"
      import-label="📥 导入贴纸包"
      v-model:search-keyword="searchKeyword"
      :is-export-mode="isExportMode"
      :selected-export-count="selectedExportSeriesIds.length"
      :all-export-selected="selectedExportSeriesIds.length === filteredSeries.length && filteredSeries.length > 0"
      @trigger-import="triggerImportZipFile"
      @toggle-export-mode="toggleExportMode"
      @toggle-select-all-export="toggleSelectAllExport"
      @submit-export="handleExportSubmit"
      @create-series="isAddSeriesModalOpen = true"
    />

    <div v-if="loading" style="text-align: center; padding: 60px; color: var(--text-muted);">
      <div class="spinner" style="margin: 0 auto 12px;"></div>
      加载贴纸系列中...
    </div>

    <div v-else-if="filteredSeries.length === 0" style="text-align: center; padding: 60px; color: var(--text-muted);">
      <span style="font-size: 2.5rem; display: block; margin-bottom: 12px; opacity: 0.6;">📂</span>
      未找到任何贴纸系列
    </div>

    <div v-else class="folder-grid">
      <StickerSeriesCard
        v-for="series in filteredSeries"
        :key="series.id"
        :series="series"
        :is-export-mode="isExportMode"
        :is-selected-for-export="selectedExportSeriesIds.includes(series.id)"
        :editing-series-id="editingSeriesId"
        @click="openDetailModal(series)"
        @toggle-active="handleToggleSeriesActive($event, series)"
        @delete="promptDeleteSeries($event, series)"
        @start-rename="startRenameSeries"
        @submit-rename="handleSaveSeriesRename"
        @cancel-rename="cancelRenameSeries"
        @toggle-export="toggleExportSelect(series.id)"
        @dragstart="handleSeriesDragStart($event, series)"
        @dragover="handleSeriesDragOver"
        @dragenter="handleSeriesDragEnter"
        @dragleave="handleSeriesDragLeave"
        @drop="handleSeriesDrop($event, series)"
        @dragend="handleSeriesDragEnd"
      />
    </div>

    <StickerDetailModal
      v-model:open="isDetailModalOpen"
      :series="currentDetailSeries"
      @open-add-sticker="openAddStickerModal"
      @open-edit-sticker="openEditStickerModal"
      @prompt-delete-single="promptDeleteSingleSticker"
      @reorder-success="loadData"
      @batch-delete-success="loadData"
    />

    <StickerAddSeriesModal
      v-model="isAddSeriesModalOpen"
      :default-sort-order="defaultSeriesSort"
      @confirm="handleCreateSeries"
    />

    <StickerUploadCropModal
      :open="isAddStickerModalOpen"
      :series-id="currentDetailSeries?.id || null"
      :series-name="currentDetailSeries?.name"
      :default-sort-order="defaultStickerSort"
      :editing-sticker="editingSticker"
      @update:open="(val) => { isAddStickerModalOpen = val; if (!val) editingSticker = null }"
      @saved="loadData"
    />

    <StickerImportModal
      v-model:open="isImportPreviewModalOpen"
      :zip-file-name="importZipFileName"
      :temp-token="importTempToken"
      :series-list="importSeriesList"
      @import-success="loadData"
    />
  </div>
</template>
