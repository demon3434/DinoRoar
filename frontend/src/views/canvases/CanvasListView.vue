<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import apiClient from '@/api/client'
import { fetchAdminCollections, type AssetCollectionItem } from '@/api/collections'
import { showToast } from '@/utils/toast'
import { showConfirm } from '@/composables/useConfirm'
import { useZipExportImport } from '@/composables/useZipExportImport'
import { useCollectionDrilldown } from '@/composables/useCollectionDrilldown'
import { getCanvasImageVersionKey } from '@/utils/canvasRatios'
import AssetSeriesHeader from '@/components/common/AssetSeriesHeader.vue'
import CollectionFolderGrid from '@/components/common/CollectionFolderGrid.vue'
import CollectionBreadcrumbBar from '@/components/common/CollectionBreadcrumbBar.vue'
import MoveToCollectionModal from '@/components/common/MoveToCollectionModal.vue'
import SeriesEditModal, { type EditableSeriesItem } from '@/components/common/SeriesEditModal.vue'
import CanvasSeriesCard from './components/CanvasSeriesCard.vue'
import CanvasDetailModal from './components/CanvasDetailModal.vue'
import CanvasImportModal from './components/CanvasImportModal.vue'
import CanvasUploadCropModal, { type CanvasUploadedPayload } from './components/CanvasUploadCropModal.vue'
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
  collection_id?: number | null
  collection_name?: string | null
  name: string
  sort_order: number
  is_active: boolean
  sets: CanvasSet[]
}

const collections = ref<AssetCollectionItem[]>([])
const seriesList = ref<CanvasSeries[]>([])
const loading = ref(false)
const searchKeyword = ref('')
const currentDetailSeries = ref<CanvasSeries | null>(null)
const isDetailModalOpen = ref(false)
const isAddSeriesModalOpen = ref(false)
const isSetModalOpen = ref(false)
const editingSet = ref<CanvasSet | null>(null)
const isUploadModalOpen = ref(false)
const targetUploadSet = ref<CanvasSet | null>(null)
const selectedUploadRatio = ref('16:9')
const imageVersionMap = ref<Record<string, number>>({})
const lastUploadedTarget = ref<{ setId: number; aspectRatio: string; seq: number } | null>(null)
const isEditSeriesModalOpen = ref(false)
const editingSeriesTarget = ref<EditableSeriesItem | null>(null)
let uploadRefreshSeq = 0

const visibleCollections = computed(() =>
  collections.value.filter((col) => seriesList.value.some((s) => s.collection_id === col.id))
)

let resolveVisibleSeries = (): CanvasSeries[] => seriesList.value

const {
  isExportMode,
  selectedExportSeriesIds,
  importZipInputRef,
  isImportPreviewModalOpen,
  importTempToken,
  importZipFileName,
  importSeriesList,
  importSpecVersion,
  importPackCollections,
  toggleExportMode,
  toggleExportSelect,
  toggleExportSelectBatch,
  toggleSelectAllExport,
  handleExportSubmit,
  triggerImportZipFile,
  handleImportZipFileSelect
} = useZipExportImport<CanvasSeries, any>({
  getVisibleSeries: () => resolveVisibleSeries(),
  exportUrl: '/api/canvases/admin/export',
  importPreviewUrl: '/api/canvases/admin/import/preview',
  exportFilePrefix: 'dinoroar_canvases_export',
  emptyExportTip: '请至少选择一个需要导出的系列！',
  exportSuccessTip: '画布包已成功生成并下载！',
  parsingTip: '正在解析画布包，请稍候...'
})

const {
  activeCollectionId,
  activeCollection,
  viewMode,
  displayedSeries,
  isBatchMoveMode,
  selectedMoveSeriesIds,
  isMoveModalOpen,
  movingSeriesIds,
  enterCollection,
  exitToCollections,
  ensureValidActiveCollection,
  toggleBatchMoveMode,
  toggleMoveSelect,
  openMoveModalFor,
  seriesDrag
} = useCollectionDrilldown<CanvasSeries>({
  collections: visibleCollections,
  seriesList,
  searchKeyword,
  isExportMode,
  getChildNames: (s) => (s.sets || []).map((st) => st.name),
  onSeriesReorder: async (orderedIds) => {
    await apiClient.post('/api/canvases/admin/series/reorder', { ordered_ids: orderedIds })
    showToast('合集内画布系列排序更新成功！', 'success')
  }
})
resolveVisibleSeries = () => displayedSeries.value

const collectionDefaultSeriesSort = computed(() => {
  const list = activeCollectionId.value !== null ? displayedSeries.value : seriesList.value
  if (list.length === 0) return 1
  return list.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0) + 1
})

const allVisibleExportSelected = computed(
  () =>
    displayedSeries.value.length > 0 &&
    displayedSeries.value.every((s) => selectedExportSeriesIds.value.includes(s.id))
)

const defaultCanvasSort = computed(() => {
  const sets = currentDetailSeries.value?.sets || []
  if (sets.length === 0) return 1
  return sets.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0) + 1
})

async function loadData() {
  loading.value = true
  try {
    const [colRes, serRes]: any[] = await Promise.all([
      fetchAdminCollections(),
      apiClient.get('/api/canvases/config?for_admin=true')
    ])
    collections.value = colRes || []
    seriesList.value = serRes || []
    ensureValidActiveCollection()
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
  if (isExportMode.value) {
    toggleExportSelect(series.id)
    return
  }
  currentDetailSeries.value = series
  isDetailModalOpen.value = true
}

function openEditSeriesModal(series: CanvasSeries) {
  editingSeriesTarget.value = {
    id: series.id,
    collection_id: series.collection_id,
    name: series.name,
    sort_order: series.sort_order,
    is_active: series.is_active
  }
  isEditSeriesModalOpen.value = true
}

async function handleSeriesCreated(collectionId: number) {
  await loadData()
  enterCollection(collectionId)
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

async function handleCanvasUploaded(payload: CanvasUploadedPayload) {
  const versionKey = getCanvasImageVersionKey(payload.setId, payload.aspectRatio)
  imageVersionMap.value = {
    ...imageVersionMap.value,
    [versionKey]: payload.uploadedAt
  }
  await loadData()
  uploadRefreshSeq += 1
  lastUploadedTarget.value = {
    setId: payload.setId,
    aspectRatio: payload.aspectRatio,
    seq: uploadRefreshSeq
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
      title="🖼️ 画布管理"
      import-label="📥 导入画布包"
      v-model:search-keyword="searchKeyword"
      :is-export-mode="isExportMode"
      :selected-export-count="selectedExportSeriesIds.length"
      :all-export-selected="allVisibleExportSelected"
      @trigger-import="triggerImportZipFile"
      @toggle-export-mode="toggleExportMode"
      @toggle-select-all-export="toggleSelectAllExport"
      @submit-export="handleExportSubmit"
      @create-series="isAddSeriesModalOpen = true"
    />

    <div v-if="loading" style="text-align: center; padding: 60px; color: var(--text-muted);">
      <div class="spinner" style="margin: 0 auto 12px;"></div>
      加载主题合集与画布系列中...
    </div>

    <template v-else-if="viewMode === 'COLLECTIONS'">
      <CollectionFolderGrid
        v-if="visibleCollections.length > 0"
        :collections="visibleCollections"
        :all-series="seriesList"
        asset-type="CANVAS_SET"
        :is-export-mode="isExportMode"
        :selected-export-series-ids="selectedExportSeriesIds"
        @enter="enterCollection"
        @toggle-collection-export="toggleExportSelectBatch"
      />
      <div v-else style="text-align: center; padding: 60px; color: var(--text-muted);">
        当前尚无包含画布系列的主题合集，可点击右上角「+ 新建系列」选择归属合集创建
      </div>
    </template>

    <template v-else>
      <CollectionBreadcrumbBar
        v-if="viewMode === 'SERIES'"
        :collections="visibleCollections"
        :active-collection="activeCollection"
        :series-count="displayedSeries.length"
        :is-batch-move-mode="isBatchMoveMode"
        :selected-move-count="selectedMoveSeriesIds.length"
        :is-export-mode="isExportMode"
        asset-type="CANVAS_SET"
        @back="exitToCollections"
        @switch-collection="enterCollection"
        @toggle-batch-move="toggleBatchMoveMode"
        @open-batch-move="openMoveModalFor(selectedMoveSeriesIds)"
      />
      <div v-else style="margin-bottom: 14px; font-size: 0.85rem; color: var(--text-muted); font-weight: 700;">
        🔍 穿透搜索命中 {{ displayedSeries.length }} 个画布系列（清空搜索词返回合集视角）
      </div>

      <div v-if="displayedSeries.length === 0" style="text-align: center; padding: 60px; color: var(--text-muted);">
        <span style="font-size: 2.5rem; display: block; margin-bottom: 12px; opacity: 0.6;">🖼️</span>
        {{ viewMode === 'SERIES' ? '该主题合集下暂无画布系列，可点击右上角新建或导入' : '未搜索到匹配的画布系列' }}
      </div>

      <div v-else class="folder-grid">
        <CanvasSeriesCard
          v-for="series in displayedSeries"
          :key="series.id"
          :series="series"
          :is-export-mode="isExportMode"
          :is-selected-for-export="selectedExportSeriesIds.includes(series.id)"
          :is-batch-move-mode="isBatchMoveMode"
          :is-selected-for-move="selectedMoveSeriesIds.includes(series.id)"
          :collection-badge-name="viewMode === 'SEARCH' ? (series.collection_name || `#${series.collection_id}`) : null"
          :image-version-map="imageVersionMap"
          @click="openDetailModal(series)"
          @toggle-export="toggleExportSelect(series.id)"
          @move-collection="openMoveModalFor([series.id])"
          @toggle-move-select="toggleMoveSelect(series.id)"
          @edit-series="openEditSeriesModal"
          @toggle-active="handleToggleSeriesActive($event, series)"
          @delete="promptDeleteSeries($event, series)"
          @dragstart="seriesDrag.handleDragStart($event, series)"
          @dragover="seriesDrag.handleDragOver"
          @dragenter="seriesDrag.handleDragEnter"
          @dragleave="seriesDrag.handleDragLeave"
          @drop="seriesDrag.handleDrop($event, series)"
          @dragend="seriesDrag.handleDragEnd"
        />
      </div>
    </template>

    <CanvasDetailModal
      v-model:open="isDetailModalOpen"
      :series="currentDetailSeries"
      :image-version-map="imageVersionMap"
      :last-uploaded-target="lastUploadedTarget"
      @open-add-set="editingSet = null; isSetModalOpen = true"
      @open-edit-set="(st) => { editingSet = st; isSetModalOpen = true }"
      @open-upload-instance="(st, r = '16:9') => { targetUploadSet = st; selectedUploadRatio = r; isUploadModalOpen = true }"
      @toggle-set-active="handleToggleSetActive"
      @delete-set="promptDeleteSet"
      @reorder-success="loadData"
      @batch-delete-success="loadData"
    />

    <CanvasSeriesModal
      v-model:open="isAddSeriesModalOpen"
      :collections="collections"
      :all-series="seriesList"
      :default-collection-id="activeCollectionId"
      :default-sort-order="collectionDefaultSeriesSort"
      @created="handleSeriesCreated"
    />

    <SeriesEditModal
      v-model:open="isEditSeriesModalOpen"
      asset-type="CANVAS_SET"
      :series="editingSeriesTarget"
      :collections="collections"
      :all-series="seriesList"
      @saved="loadData"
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
      :image-version-map="imageVersionMap"
      @uploaded="handleCanvasUploaded"
    />

    <CanvasImportModal
      v-model:open="isImportPreviewModalOpen"
      :zip-file-name="importZipFileName"
      :temp-token="importTempToken"
      :series-list="importSeriesList"
      :spec-version="importSpecVersion"
      :pack-collections="importPackCollections"
      :existing-collections="collections"
      :default-collection-id="activeCollectionId"
      @import-success="loadData"
    />

    <MoveToCollectionModal
      v-model:open="isMoveModalOpen"
      asset-type="CANVAS_SET"
      :series-ids="movingSeriesIds"
      :collections="collections"
      :current-collection-id="activeCollectionId"
      @moved="isBatchMoveMode = false; selectedMoveSeriesIds = []; loadData()"
    />
  </div>
</template>
