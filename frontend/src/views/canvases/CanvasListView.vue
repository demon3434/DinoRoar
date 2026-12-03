<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import apiClient from '@/api/client'
import { showToast } from '@/utils/toast'
import { showConfirm } from '@/composables/useConfirm'
import { useDragReorder } from '@/composables/useDragReorder'
import { useZipExportImport } from '@/composables/useZipExportImport'
import { useAssetSeriesList } from '@/composables/useAssetSeriesList'
import AssetSeriesHeader from '@/components/common/AssetSeriesHeader.vue'
import CanvasSeriesCard from './components/CanvasSeriesCard.vue'
import CanvasDetailModal from './components/CanvasDetailModal.vue'
import CanvasImportModal from './components/CanvasImportModal.vue'
import CanvasUploadCropModal from './components/CanvasUploadCropModal.vue'
import CanvasSetModal from './components/CanvasSetModal.vue'
import CanvasSeriesModal from './components/CanvasSeriesModal.vue'

interface CanvasInstance {
  id: number
  set_id: number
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

const seriesList = ref<CanvasSeries[]>([])
const loading = ref(false)
const currentDetailSeries = ref<CanvasSeries | null>(null)
const isDetailModalOpen = ref(false)
const isAddSeriesModalOpen = ref(false)
const isSetModalOpen = ref(false)
const editingSet = ref<CanvasSet | null>(null)
const isUploadModalOpen = ref(false)
const targetUploadSet = ref<CanvasSet | null>(null)
const selectedUploadRatio = ref('16:9')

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
  getChildNames: (s) => (s.sets || []).map((st) => st.name),
  onRename: async (target, newName) => {
    await apiClient.put(`/api/canvases/admin/series/${target.id}`, {
      name: newName,
      sort_order: target.sort_order
    })
  }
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
  exportUrl: '/api/canvases/admin/export',
  importPreviewUrl: '/api/canvases/admin/import/preview',
  exportFilePrefix: 'dinoroar_canvases_export',
  emptyExportTip: '请至少选择一个需要导出的系列！',
  exportSuccessTip: '画布包已成功生成并下载！',
  parsingTip: '正在解析画布包，请稍候...'
})

const {
  handleDragStart: handleSeriesDragStart,
  handleDragOver: handleSeriesDragOver,
  handleDragEnter: handleSeriesDragEnter,
  handleDragLeave: handleSeriesDragLeave,
  handleDrop: handleSeriesDrop,
  handleDragEnd: handleSeriesDragEnd
} = useDragReorder<CanvasSeries>({
  getList: () => seriesList.value,
  setList: (next) => {
    seriesList.value = next
  },
  itemSelector: '.folder-card',
  isDisabled: () => isExportMode.value,
  onReorder: async (orderedIds) => {
    await apiClient.post('/api/canvases/admin/series/reorder', { ordered_ids: orderedIds })
    showToast('系列排序更新成功！', 'success')
  }
})

const defaultCanvasSort = computed(() => {
  const sets = currentDetailSeries.value?.sets || []
  if (sets.length === 0) return 1
  const maxSort = sets.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0)
  return maxSort + 1
})

async function loadData() {
  loading.value = true
  try {
    const res: any = await apiClient.get('/api/canvases/config?for_admin=true')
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

function openDetailModal(series: CanvasSeries) {
  if (editingSeriesId.value === series.id) return
  if (isExportMode.value) {
    toggleExportSelect(series.id)
    return
  }
  currentDetailSeries.value = series
  isDetailModalOpen.value = true
}

async function handleToggleSeriesActive(e: Event, series: CanvasSeries) {
  e.stopPropagation()
  try {
    const res: any = await apiClient.post(`/api/canvases/admin/series/${series.id}/toggle-active`, {
      is_active: !series.is_active
    })
    series.is_active = res.is_active
    showToast(series.is_active ? `已启用「${series.name}」` : `已停用「${series.name}」`, 'info')
  } catch {
    // 全局拦截器统一处理提示
  }
}

async function handleToggleSetActive(e: Event, set: CanvasSet) {
  e.stopPropagation()
  try {
    const res: any = await apiClient.post(`/api/canvases/admin/sets/${set.id}/toggle-active`, {
      is_active: !set.is_active
    })
    set.is_active = res.is_active
    showToast(set.is_active ? `已启用「${set.name}」` : `已停用「${set.name}」`, 'info')
  } catch {
    // 全局拦截器统一处理提示
  }
}

async function promptDeleteSeries(e: Event, series: CanvasSeries) {
  e.stopPropagation()
  if (series.name === '恐龙世界' || series.id === 1 || series.sets?.some((s) => s.id === 3001)) {
    showToast('系统内置画布系列不可删除，但可以停用', 'warning')
    return
  }
  const confirmed = await showConfirm({
    title: '删除画布系列确认',
    message: `确定要删除系列「${series.name}」吗？系列下的所有画布套件将被彻底清除！`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!confirmed) return
  try {
    await apiClient.delete(`/api/canvases/admin/series/${series.id}`)
    showToast(`已删除系列「${series.name}」`, 'success')
    await loadData()
  } catch {
    // 全局拦截器统一处理提示
  }
}

async function promptDeleteSet(e: Event, set: CanvasSet) {
  e.stopPropagation()
  if (set.id === 3001 || set.name === '森林家园') {
    showToast('系统内置画布（森林家园）不可删除，但可以停用', 'warning')
    return
  }
  const confirmed = await showConfirm({
    title: '删除画布套件确认',
    message: `确定要删除画布套件「${set.name}」吗？`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!confirmed) return
  try {
    await apiClient.delete(`/api/canvases/admin/sets/${set.id}`)
    showToast(`已删除画布套件「${set.name}」`, 'success')
    await loadData()
  } catch {
    // 全局拦截器统一处理提示
  }
}

function openAddSetModal() {
  editingSet.value = null
  isSetModalOpen.value = true
}

function openEditSetModal(set: CanvasSet) {
  editingSet.value = set
  isSetModalOpen.value = true
}

function openUploadModal(set: CanvasSet, ratio = '16:9') {
  targetUploadSet.value = set
  selectedUploadRatio.value = ratio
  isUploadModalOpen.value = true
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
      title="🖼️ 画布管理"
      import-label="📥 导入画布包"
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
      加载画布系列中...
    </div>

    <div v-else-if="filteredSeries.length === 0" style="text-align: center; padding: 60px; color: var(--text-muted);">
      <span style="font-size: 2.5rem; display: block; margin-bottom: 12px; opacity: 0.6;">🖼️</span>
      未找到任何画布系列
    </div>

    <div v-else class="folder-grid">
      <CanvasSeriesCard
        v-for="series in filteredSeries"
        :key="series.id"
        :series="series"
        :is-export-mode="isExportMode"
        :is-selected-for-export="selectedExportSeriesIds.includes(series.id)"
        :editing-series-id="editingSeriesId"
        @click="openDetailModal(series)"
        @toggle-export="toggleExportSelect(series.id)"
        @start-rename="startRenameSeries"
        @submit-rename="handleSaveSeriesRename"
        @cancel-rename="cancelRenameSeries"
        @toggle-active="handleToggleSeriesActive($event, series)"
        @delete="promptDeleteSeries($event, series)"
        @dragstart="handleSeriesDragStart($event, series)"
        @dragover="handleSeriesDragOver"
        @dragenter="handleSeriesDragEnter"
        @dragleave="handleSeriesDragLeave"
        @drop="handleSeriesDrop($event, series)"
        @dragend="handleSeriesDragEnd"
      />
    </div>

    <CanvasDetailModal
      v-model:open="isDetailModalOpen"
      :series="currentDetailSeries"
      @open-add-set="openAddSetModal"
      @open-edit-set="openEditSetModal"
      @open-upload-instance="openUploadModal"
      @toggle-set-active="handleToggleSetActive"
      @delete-set="promptDeleteSet"
      @reorder-success="loadData"
      @batch-delete-success="loadData"
    />

    <CanvasSeriesModal
      v-model:open="isAddSeriesModalOpen"
      :default-sort-order="defaultSeriesSort"
      @created="loadData"
    />

    <CanvasSetModal
      v-model:open="isSetModalOpen"
      :series-id="currentDetailSeries?.id || 0"
      :set="editingSet"
      :default-sort-order="defaultCanvasSort"
      @saved="loadData"
    />

    <CanvasUploadCropModal
      v-model:open="isUploadModalOpen"
      :target-set="targetUploadSet"
      :initial-ratio="selectedUploadRatio"
      @uploaded="loadData"
    />

    <CanvasImportModal
      v-model:open="isImportPreviewModalOpen"
      :zip-file-name="importZipFileName"
      :temp-token="importTempToken"
      :series-list="importSeriesList"
      @import-success="loadData"
    />
  </div>
</template>
