<script setup lang="ts">
import { ref, computed, watch, onMounted } from 'vue'
import apiClient from '@/api/client'
import type { AssetCollectionItem } from '@/api/collections'
import {
  fetchCanvasSeriesSummary,
  type CanvasSeriesDetail,
  type CanvasSeriesSummary,
  type CanvasSet
} from '@/api/assetAdmin'
import { showToast } from '@/utils/toast'
import { showConfirm } from '@/composables/useConfirm'
import { useZipExportImport } from '@/composables/useZipExportImport'
import { useCollectionDrilldown } from '@/composables/useCollectionDrilldown'
import { useAssetAdminLoader } from '@/composables/useAssetAdminLoader'
import { getCanvasImageVersionKey } from '@/utils/canvasRatios'
import AssetSeriesHeader from '@/components/common/AssetSeriesHeader.vue'
import CollectionFolderGrid from '@/components/common/CollectionFolderGrid.vue'
import CollectionBreadcrumbBar from '@/components/common/CollectionBreadcrumbBar.vue'
import MoveToCollectionModal from '@/components/common/MoveToCollectionModal.vue'
import SeriesEditModal, { type EditableSeriesItem } from '@/components/common/SeriesEditModal.vue'
import UploadTransferOverlay from '@/components/common/UploadTransferOverlay.vue'
import CanvasSeriesCard from './components/CanvasSeriesCard.vue'
import CanvasDetailModal from './components/CanvasDetailModal.vue'
import CanvasImportModal from './components/CanvasImportModal.vue'
import CanvasUploadCropModal, { type CanvasUploadedPayload } from './components/CanvasUploadCropModal.vue'
import CanvasSetModal from './components/CanvasSetModal.vue'
import CanvasSeriesModal from './components/CanvasSeriesModal.vue'

const collections = ref<AssetCollectionItem[]>([])
const activeSeriesList = ref<CanvasSeriesSummary[]>([])
const searchKeyword = ref('')
const currentDetailSeries = ref<CanvasSeriesDetail | null>(null)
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
  collections.value.filter((col) => (col.canvas_series_count || 0) > 0)
)
let resolveViewMode = (): 'SEARCH' | 'SERIES' | 'COLLECTIONS' => 'COLLECTIONS'
let resolveVisibleSeries = (): CanvasSeriesSummary[] => activeSeriesList.value

const {
  isExportMode,
  selectedExportSeriesIds,
  selectedExportCollectionIds,
  importZipInputRef,
  isImportPreviewModalOpen,
  importTempToken,
  importZipFileName,
  importSeriesList,
  importSpecVersion,
  importPackCollections,
  transferOpen,
  transferMode,
  transferTitle,
  transferSubtitle,
  transferProgress,
  transferLoadedBytes,
  transferTotalBytes,
  toggleExportMode,
  toggleExportSelect,
  toggleExportCollection,
  toggleSelectAllExport,
  handleExportSubmit,
  triggerImportZipFile,
  handleImportZipFileSelect
} = useZipExportImport<CanvasSeriesSummary, any>({
  assetKind: 'canvas',
  getVisibleSeries: () => resolveVisibleSeries(),
  getVisibleCollectionIds: () => visibleCollections.value.map((c) => c.id),
  isCollectionLayer: () => resolveViewMode() === 'COLLECTIONS',
  exportPrepareUrl: '/api/canvases/admin/export/prepare',
  importPreviewUrl: '/api/canvases/admin/import/preview',
  emptyExportTip: '请至少选择一个需要导出的主题合集或系列！',
  exportSuccessTip: '画布包已成功生成，已开始浏览器下载！',
  parsingTip: '正在上传并解析画布包...'
})

const {
  activeCollectionId,
  activeCollection,
  viewMode,
  searching,
  displayedSeries,
  isBatchMoveMode,
  selectedMoveSeriesIds,
  isMoveModalOpen,
  movingSeriesIds,
  enterCollection,
  exitToCollections,
  ensureValidActiveCollection,
  rerunSearch,
  toggleBatchMoveMode,
  toggleMoveSelect,
  openMoveModalFor,
  seriesDrag
} = useCollectionDrilldown<CanvasSeriesSummary>({
  collections: visibleCollections,
  activeSeriesList,
  searchKeyword,
  isExportMode,
  onSearchRemote: (kw) => fetchCanvasSeriesSummary({ q: kw }),
  onSeriesReorder: async (orderedIds) => {
    await apiClient.post('/api/canvases/admin/series/reorder', { ordered_ids: orderedIds })
    if (activeCollectionId.value !== null) {
      cache.setSeriesSummaryCache('CANVAS_SET', activeCollectionId.value, activeSeriesList.value)
    }
    showToast('合集内画布系列排序更新成功！', 'success')
  }
})
resolveViewMode = () => viewMode.value
resolveVisibleSeries = () => displayedSeries.value

const {
  cache,
  loadingCollections,
  loadingSeries,
  loadingDetail,
  loadCollections,
  loadActiveCollectionSeries,
  refreshSeriesDetail,
  refreshAffectedAfterItemChange,
  invalidateAndReloadAll
} = useAssetAdminLoader<CanvasSeriesSummary, CanvasSeriesDetail>({
  kind: 'CANVAS_SET',
  getActiveCollectionId: () => activeCollectionId.value,
  isDetailModalOpen: () => isDetailModalOpen.value,
  ensureValidActiveCollection,
  currentDetailSeries,
  collections,
  activeSeriesList
})

const collectionDefaultSeriesSort = computed(() => {
  if (activeCollectionId.value !== null && activeSeriesList.value.length > 0) {
    return activeSeriesList.value.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0) + 1
  }
  return (activeCollection.value?.canvas_series_count || 0) + 1
})
const selectedExportCount = computed(() =>
  viewMode.value === 'COLLECTIONS'
    ? selectedExportCollectionIds.value.length
    : selectedExportSeriesIds.value.length
)
const allVisibleExportSelected = computed(() =>
  viewMode.value === 'COLLECTIONS'
    ? visibleCollections.value.length > 0 &&
      visibleCollections.value.every((c) => selectedExportCollectionIds.value.includes(c.id))
    : displayedSeries.value.length > 0 &&
      displayedSeries.value.every((s) => selectedExportSeriesIds.value.includes(s.id))
)
const defaultCanvasSort = computed(() => {
  const sets = currentDetailSeries.value?.sets || []
  return sets.length === 0 ? 1 : sets.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0) + 1
})

watch(activeCollectionId, (colId) => {
  if (colId !== null) loadActiveCollectionSeries(colId)
  else activeSeriesList.value = []
})

function openDetailModal(series: CanvasSeriesSummary) {
  if (isExportMode.value) return toggleExportSelect(series.id)
  currentDetailSeries.value = {
    id: series.id,
    collection_id: series.collection_id,
    collection_name: series.collection_name,
    name: series.name,
    sort_order: series.sort_order,
    is_active: series.is_active,
    sets: []
  }
  isDetailModalOpen.value = true
  refreshSeriesDetail(series.id)
}

function openEditSeriesModal(series: CanvasSeriesSummary) {
  editingSeriesTarget.value = {
    id: series.id,
    collection_id: series.collection_id,
    name: series.name,
    sort_order: series.sort_order,
    is_active: series.is_active
  }
  isEditSeriesModalOpen.value = true
}

async function handleSeriesEdited(info: {
  moved: boolean
  oldCollectionId: number | null
  targetCollectionId: number
  seriesId: number
}) {
  const invalidCols = [info.targetCollectionId]
  if (info.oldCollectionId != null) invalidCols.push(info.oldCollectionId)
  cache.invalidateCollectionSeries('CANVAS_SET', invalidCols)
  cache.invalidateSeriesDetail('CANVAS_SET', info.seriesId)
  cache.invalidateCollections()
  await loadCollections(true)
  if (activeCollectionId.value !== null) await loadActiveCollectionSeries(activeCollectionId.value, true)
  if (viewMode.value === 'SEARCH') await rerunSearch()
}

async function handleSeriesCreated(collectionId: number) {
  cache.invalidateCollectionSeries('CANVAS_SET', collectionId)
  cache.invalidateCollections()
  await loadCollections(true)
  enterCollection(collectionId)
  await loadActiveCollectionSeries(collectionId, true)
}

async function handleToggleSeriesActive(e: Event, series: CanvasSeriesSummary) {
  e.stopPropagation()
  try {
    const res: any = await apiClient.post(`/api/canvases/admin/series/${series.id}/toggle-active`, {
      is_active: !series.is_active
    })
    series.is_active = res.is_active
    cache.invalidateSeriesDetail('CANVAS_SET', series.id)
    if (series.collection_id != null) cache.invalidateCollectionSeries('CANVAS_SET', series.collection_id)
    showToast(series.is_active ? `已启用「${series.name}」` : `已停用「${series.name}」`, 'info')
  } catch {}
}

async function handleToggleSetActive(e: Event, set: CanvasSet) {
  e.stopPropagation()
  try {
    const res: any = await apiClient.post(`/api/canvases/admin/sets/${set.id}/toggle-active`, {
      is_active: !set.is_active
    })
    set.is_active = res.is_active
    if (currentDetailSeries.value) {
      cache.invalidateSeriesDetail('CANVAS_SET', currentDetailSeries.value.id)
      if (currentDetailSeries.value.collection_id != null) {
        cache.invalidateCollectionSeries('CANVAS_SET', currentDetailSeries.value.collection_id)
      }
    }
    showToast(set.is_active ? `已启用「${set.name}」` : `已停用「${set.name}」`, 'info')
  } catch {}
}

async function promptDeleteSeries(e: Event, series: CanvasSeriesSummary) {
  e.stopPropagation()
  if (series.name === '恐龙世界' || series.id === 1 || series.has_builtin_set) {
    return showToast('系统内置画布系列不可删除，但可以停用', 'warning')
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
    cache.invalidateSeriesDetail('CANVAS_SET', series.id)
    if (series.collection_id != null) cache.invalidateCollectionSeries('CANVAS_SET', series.collection_id)
    cache.invalidateCollections()
    await loadCollections(true)
    if (activeCollectionId.value !== null) await loadActiveCollectionSeries(activeCollectionId.value, true)
    if (viewMode.value === 'SEARCH') await rerunSearch()
  } catch {}
}

async function promptDeleteSet(e: Event, set: CanvasSet) {
  e.stopPropagation()
  if (set.id === 3001 || set.name === '森林家园') {
    return showToast('系统内置画布（森林家园）不可删除，但可以停用', 'warning')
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
    if (currentDetailSeries.value) {
      await refreshAffectedAfterItemChange(
        currentDetailSeries.value.id,
        currentDetailSeries.value.collection_id
      )
    }
  } catch {}
}

async function handleCanvasUploaded(payload: CanvasUploadedPayload) {
  const versionKey = getCanvasImageVersionKey(payload.setId, payload.aspectRatio)
  imageVersionMap.value = { ...imageVersionMap.value, [versionKey]: payload.uploadedAt }
  if (currentDetailSeries.value) {
    await refreshAffectedAfterItemChange(
      currentDetailSeries.value.id,
      currentDetailSeries.value.collection_id
    )
  }
  uploadRefreshSeq += 1
  lastUploadedTarget.value = { setId: payload.setId, aspectRatio: payload.aspectRatio, seq: uploadRefreshSeq }
}

async function handleMovedCollections() {
  isBatchMoveMode.value = false
  selectedMoveSeriesIds.value = []
  await invalidateAndReloadAll()
  if (viewMode.value === 'SEARCH') await rerunSearch()
}

onMounted(async () => {
  await loadCollections()
  if (activeCollectionId.value !== null) loadActiveCollectionSeries(activeCollectionId.value)
})
</script>

<template>
  <div class="content-container">
    <input ref="importZipInputRef" type="file" accept=".zip" style="display: none;" @change="handleImportZipFileSelect" />
    <AssetSeriesHeader
      title="🖼️ 画布管理"
      import-label="📥 导入画布包"
      v-model:search-keyword="searchKeyword"
      :is-export-mode="isExportMode"
      :selected-export-count="selectedExportCount"
      :all-export-selected="allVisibleExportSelected"
      @trigger-import="triggerImportZipFile"
      @toggle-export-mode="toggleExportMode"
      @toggle-select-all-export="toggleSelectAllExport"
      @submit-export="handleExportSubmit"
      @create-series="isAddSeriesModalOpen = true"
    />

    <div v-if="loadingCollections" style="text-align: center; padding: 60px; color: var(--text-muted);">
      <div class="spinner" style="margin: 0 auto 12px;"></div>
      加载主题合集中...
    </div>

    <template v-else-if="viewMode === 'COLLECTIONS'">
      <CollectionFolderGrid
        v-if="visibleCollections.length > 0"
        :collections="visibleCollections"
        asset-type="CANVAS_SET"
        :is-export-mode="isExportMode"
        :selected-export-collection-ids="selectedExportCollectionIds"
        @enter="enterCollection"
        @toggle-collection-export="toggleExportCollection"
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
        {{ searching ? '🔍 正在穿透搜索画布系列...' : `🔍 穿透搜索命中 ${displayedSeries.length} 个画布系列（清空搜索词返回合集视角）` }}
      </div>

      <div v-if="loadingSeries || searching" style="text-align: center; padding: 60px; color: var(--text-muted);">
        <div class="spinner" style="margin: 0 auto 12px;"></div>
        {{ searching ? '搜索画布系列中...' : '加载该合集画布系列中...' }}
      </div>

      <div v-else-if="displayedSeries.length === 0" style="text-align: center; padding: 60px; color: var(--text-muted);">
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
      :loading="loadingDetail"
      :image-version-map="imageVersionMap"
      :last-uploaded-target="lastUploadedTarget"
      @open-add-set="editingSet = null; isSetModalOpen = true"
      @open-edit-set="(st) => { editingSet = st; isSetModalOpen = true }"
      @open-upload-instance="(st, r = '16:9') => { targetUploadSet = st; selectedUploadRatio = r; isUploadModalOpen = true }"
      @toggle-set-active="handleToggleSetActive"
      @delete-set="promptDeleteSet"
      @reorder-success="currentDetailSeries && refreshAffectedAfterItemChange(currentDetailSeries.id, currentDetailSeries.collection_id)"
      @batch-delete-success="currentDetailSeries && refreshAffectedAfterItemChange(currentDetailSeries.id, currentDetailSeries.collection_id)"
    />
    <CanvasSeriesModal v-model:open="isAddSeriesModalOpen" :collections="collections" :default-collection-id="activeCollectionId" :default-sort-order="collectionDefaultSeriesSort" @created="handleSeriesCreated" />
    <SeriesEditModal v-model:open="isEditSeriesModalOpen" asset-type="CANVAS_SET" :series="editingSeriesTarget" :collections="collections" @saved="handleSeriesEdited" />
    <CanvasSetModal v-model:open="isSetModalOpen" :series-id="currentDetailSeries?.id || 0" :set="editingSet" :default-sort-order="defaultCanvasSort" @saved="currentDetailSeries && refreshAffectedAfterItemChange(currentDetailSeries.id, currentDetailSeries.collection_id)" />
    <CanvasUploadCropModal v-model:open="isUploadModalOpen" :target-set="targetUploadSet" :initial-ratio="selectedUploadRatio" :image-version-map="imageVersionMap" @uploaded="handleCanvasUploaded" />
    <CanvasImportModal v-model:open="isImportPreviewModalOpen" :zip-file-name="importZipFileName" :temp-token="importTempToken" :series-list="importSeriesList" :spec-version="importSpecVersion" :pack-collections="importPackCollections" :existing-collections="collections" :default-collection-id="activeCollectionId" @import-success="invalidateAndReloadAll()" />
    <MoveToCollectionModal v-model:open="isMoveModalOpen" asset-type="CANVAS_SET" :series-ids="movingSeriesIds" :collections="collections" :current-collection-id="activeCollectionId" @moved="handleMovedCollections" />
    <UploadTransferOverlay :open="transferOpen" :mode="transferMode" :title="transferTitle" :subtitle="transferSubtitle" :progress="transferProgress" :loaded-bytes="transferLoadedBytes" :total-bytes="transferTotalBytes" />
  </div>
</template>
